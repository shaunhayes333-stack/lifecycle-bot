package com.lifecyclebot.network

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * V5.0.7311 §A THIRD SELL BUILDER.
 *
 * The live exit had two transaction builders — PumpPortal (pool=auto) and
 * the Jupiter ladder. On 5.0.7309 one 503 from each left TTP's stop with
 * nothing to build a transaction, so no sender (Helius / Jito / RPC) was ever
 * reached. Raydium's trade API builds a swap independently of both.
 *
 * Flow (token -> SOL, exact-in):
 *   1. GET  transaction-v1.raydium.io/compute/swap-base-in   (route + quote)
 *   2. GET  api-v3.raydium.io/main/auto-fee                  (CU price)
 *   3. POST transaction-v1.raydium.io/transaction/swap-base-in (v0 tx(s))
 * The source token account comes from getTokenAccountsByOwner filtered by
 * mint. Every returned transaction carries a SetComputeUnitPrice, so the
 * caller can wrap it in the Helius Sender envelope and broadcast through
 * Helius Sender first, then Jito / RPC.
 *
 * Exit calls are made with allowDuringLockout = true: a host backoff must
 * never be the reason a stop cannot leave the wallet.
 */
object RaydiumSellRoute7311 {
    private const val HOST = "raydium_swap"
    private const val COMPUTE_URL = "https://transaction-v1.raydium.io/compute/swap-base-in"
    private const val BUILD_URL = "https://transaction-v1.raydium.io/transaction/swap-base-in"
    private const val FEE_URL = "https://api-v3.raydium.io/main/auto-fee"
    private const val FALLBACK_CU_PRICE = 200_000L
    private val JSON = "application/json".toMediaType()

    private val http by lazy {
        SharedHttpClient.builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    /** V5.0.9664 — auto-fee is optional (FALLBACK_CU_PRICE is built in), so never stall an urgent sell for 8s on it. */
    private val feeHttp by lazy {
        SharedHttpClient.builder()
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .callTimeout(2000, TimeUnit.MILLISECONDS)
            .build()
    }

    data class Built(val transactions: List<String>, val outLamports: Long, val cuPrice: Long,
                     val buyRoute8522: com.lifecyclebot.engine.BuyRouteSafety8522.Route? = null,
                     val buyInputAmountRaw8870: Long = 0L)

    private fun get(url: String, client: okhttp3.OkHttpClient = http): JSONObject {
        val req = Request.Builder().url(url).get().build()
        com.lifecyclebot.engine.HealthAwareHttp.execute(client, req, host = HOST, allowDuringLockout = true).use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw RuntimeException("Raydium GET ${resp.code}: ${body.take(200)}")
            return JSONObject(body)
        }
    }

    private fun post(url: String, payload: JSONObject): JSONObject {
        val req = Request.Builder().url(url).post(payload.toString().toRequestBody(JSON)).build()
        com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = HOST, allowDuringLockout = true).use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw RuntimeException("Raydium POST ${resp.code}: ${body.take(200)}")
            return JSONObject(body)
        }
    }

    /** Pure: the CU price to request, from Raydium's auto-fee response. */
    fun cuPriceFrom(feeJson: JSONObject?): Long {
        val h = feeJson?.optJSONObject("data")?.optJSONObject("default")?.optLong("h", 0L) ?: 0L
        return if (h > 0L) h else FALLBACK_CU_PRICE
    }

    /** Pure: base64 transactions from the build response, in send order. */
    private fun transactionsFrom(buildJson: JSONObject): List<String> {
        if (!buildJson.optBoolean("success", false)) return emptyList()
        val arr = buildJson.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.optString("transaction", "")?.takeIf { it.isNotBlank() }
        }
    }

    /** The owner's token account holding [mint], via hedged 4s getTokenAccountsByOwner (fallback rpcCall only if null). */
    private fun sourceTokenAccount(wallet: SolanaWallet, mint: String): String? {
        val params = JSONArray()
            .put(wallet.publicKeyB58)
            .put(JSONObject().put("mint", mint))
            .put(JSONObject().put("encoding", "jsonParsed").put("commitment", "confirmed"))
        // V5.0.9664 — bounded hedged read avoids unbounded stalls on slow/dead RPC ladder rungs during urgent exits.
        val res = wallet.boundedTradeRead9292("getTokenAccountsByOwner", params, 4_000L)
            ?: wallet.rpcCall("getTokenAccountsByOwner", params)
        val arr = res.optJSONObject("result")?.optJSONArray("value") ?: return null
        var best: String? = null
        var bestRaw = -1L
        for (i in 0 until arr.length()) {
            val acct = arr.optJSONObject(i) ?: continue
            val raw = acct.optJSONObject("account")?.optJSONObject("data")?.optJSONObject("parsed")
                ?.optJSONObject("info")?.optJSONObject("tokenAmount")?.optString("amount", "0")?.toLongOrNull() ?: 0L
            if (raw > bestRaw) { bestRaw = raw; best = acct.optString("pubkey", "").takeIf { it.isNotBlank() } }
        }
        return best
    }

    /** Build token -> SOL sell transaction(s). Throws with a named reason on any miss. */
    fun buildSell(wallet: SolanaWallet, mint: String, rawAmount: Long, slippageBps: Int): Built {
        require(rawAmount > 0L) { "raydium_sell_zero_amount" }
        val quote = get(
            "$COMPUTE_URL?inputMint=$mint&outputMint=${JupiterApi.SOL_MINT}" +
                "&amount=$rawAmount&slippageBps=${slippageBps.coerceIn(50, 5_000)}&txVersion=V0",
        )
        if (!quote.optBoolean("success", false)) {
            throw RuntimeException("Raydium no route: ${quote.optString("msg", quote.toString()).take(160)}")
        }
        val outLamports = quote.optJSONObject("data")?.optString("outputAmount", "0")?.toLongOrNull() ?: 0L
        val cuPrice = cuPriceFrom(try { get(FEE_URL, feeHttp) } catch (_: Throwable) { null })
        val inputAccount = sourceTokenAccount(wallet, mint)
            ?: throw RuntimeException("Raydium sell: no token account for ${mint.take(10)}")
        val built = post(
            BUILD_URL,
            JSONObject()
                .put("computeUnitPriceMicroLamports", cuPrice.toString())
                .put("swapResponse", quote)
                .put("txVersion", "V0")
                .put("wallet", wallet.publicKeyB58)
                .put("wrapSol", false)
                .put("unwrapSol", true)
                .put("inputAccount", inputAccount),
        )
        val txs = transactionsFrom(built)
        if (txs.isEmpty()) throw RuntimeException("Raydium build returned no transaction: ${built.toString().take(160)}")
        try {
            PipelineHealthCollector.labelInc("RAYDIUM_SELL_BUILT_7311")
            ForensicLogger.lifecycle(
                "RAYDIUM_SELL_BUILT_7311",
                "mint=${mint.take(10)} raw=$rawAmount outLamports=$outLamports txs=${txs.size} cuPrice=$cuPrice slipBps=$slippageBps",
            )
        } catch (_: Throwable) {}
        return Built(txs, outLamports, cuPrice)
    }

    /**
     * V5.0.7325 — the same builder for BUYS (SOL -> token, exact-in).
     *
     * Live meme buys tried PumpPortal then the Jupiter ladder and aborted as
     * QUOTE_EXHAUSTED; crypto-universe buys refused any token Jupiter could not
     * quote (ROUTE_DISCOVERY_FAILED). Raydium routes independently of both.
     * SOL is wrapped by the build (wrapSol=true); the output token account is
     * created by the transaction when it does not exist. [Built.outLamports]
     * is the quoted raw OUTPUT token amount here.
     */
    fun buildBuy(wallet: SolanaWallet, mint: String, lamports: Long, slippageBps: Int): Built {
        require(lamports > 0L) { "raydium_buy_zero_amount" }
        val quoteStarted8522 = System.currentTimeMillis()
        val quote = get(
            "$COMPUTE_URL?inputMint=${JupiterApi.SOL_MINT}&outputMint=$mint" +
                "&amount=$lamports&slippageBps=${slippageBps.coerceIn(50, 5_000)}&txVersion=V0",
        )
        if (!quote.optBoolean("success", false)) {
            throw RuntimeException("Raydium no buy route: ${quote.optString("msg", quote.toString()).take(160)}")
        }
        val outRaw = quote.optJSONObject("data")?.optString("outputAmount", "0")?.toLongOrNull() ?: 0L
        val cuPrice = cuPriceFrom(try { get(FEE_URL) } catch (_: Throwable) { null })
        val built = post(
            BUILD_URL,
            JSONObject()
                .put("computeUnitPriceMicroLamports", cuPrice.toString())
                .put("swapResponse", quote)
                .put("txVersion", "V0")
                .put("wallet", wallet.publicKeyB58)
                .put("wrapSol", true)
                .put("unwrapSol", false),
        )
        val txs = transactionsFrom(built)
        if (txs.isEmpty()) throw RuntimeException("Raydium buy build returned no transaction: ${built.toString().take(160)}")
        try {
            PipelineHealthCollector.labelInc("RAYDIUM_BUY_BUILT_7325")
            ForensicLogger.lifecycle(
                "RAYDIUM_BUY_BUILT_7325",
                "mint=${mint.take(10)} lamports=$lamports outRaw=$outRaw txs=${txs.size} cuPrice=$cuPrice slipBps=$slippageBps",
            )
        } catch (_: Throwable) {}
        return Built(txs, outRaw, cuPrice,
            com.lifecyclebot.engine.BuyRouteSafety8522.raydium(quote, mint, quoteStarted8522),
            quote.optJSONObject("data")?.optString("inputAmount", "")?.toLongOrNull() ?: 0L)
    }

    /**
     * V5.0.7325 — broadcast built Raydium transactions Helius Sender first
     * (tip + CU envelope), then Jito / RPC. Returns the last landed signature.
     */
    fun sendBuilt(wallet: SolanaWallet, built: Built, senderTipLamports: Long, jitoEnabled: Boolean, jitoTipLamports: Long,
                  intent8085: SignedTxLedger8085.Intent? = null,
                  sendObserver8397: ((() -> String) -> String)? = null): String? {
        var sig: String? = null
        for (tx in built.transactions) {
            val env = try {
                HeliusSenderEnvelope7250.build(tx, wallet.publicKeyB58, senderTipLamports)
            } catch (_: Throwable) { null }
            // V5.0.8085 — every signed tx of the build carries the caller's (mint, side) intent; a sent-but-unconfirmed
            // throw stops the build (no further tx is signed against an unverified quantity) and reaches the caller.
            val send = {
                // A freshness observer may defer without invoking send. Publish the thread-local intent only
                // when this transaction is about to consume it, so a pooled IO thread cannot inherit an old BUY.
                if (intent8085 != null) SignedTxLedger8085.intend(intent8085)
                wallet.signAndSend(
                    env?.txBase64 ?: tx,
                    useJito = jitoEnabled && env == null,
                    jitoTipLamports = jitoTipLamports,
                    senderCompatible = env != null,
                    awaitFinality = true,
                )
            }
            // An entry can contain an ATA/setup transaction before the swap. Account for each
            // completed send even if a later transaction is rejected before broadcast.
            sig = sendObserver8397?.invoke(send) ?: send()
        }
        return sig
    }
}
