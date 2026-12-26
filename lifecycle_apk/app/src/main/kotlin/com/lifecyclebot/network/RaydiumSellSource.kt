package com.lifecyclebot.network

import org.json.JSONObject
import java.io.IOException
import java.math.BigInteger

/** No unsigned swap can be built yet. This says nothing about whether the venue supports the mint. */
internal class SellSourceUnavailable : IOException("Raydium sell source unverified")

/** The builder accepts one exact input account. A response for an empty or different account cannot win the read. */
internal object RaydiumSellSource {
    private const val BUDGET_MS = 4_000L

    internal fun resolve(owner: String, mint: String, rawAmount: Long, count: Int,
                         start: (Int, (JSONObject?) -> Unit) -> TxRead9742.Started): String {
        if (owner.isBlank() || mint.isBlank() || rawAmount <= 0L || count <= 0) throw SellSourceUnavailable()
        return try {
            TxRead9742.first<String>(count, TxRead9742.HEDGE_MS_9742, BUDGET_MS) { index, done ->
                try {
                    start(index) { result -> done(result?.let { matchingAccount(it, owner, mint, rawAmount) }) }
                } catch (e: InterruptedException) {
                    throw e
                } catch (_: Exception) {
                    done(null)
                    TxRead9742.Started {}
                }
            } ?: throw SellSourceUnavailable()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw SellSourceUnavailable()
        }
    }

    private fun matchingAccount(result: JSONObject, owner: String, mint: String, rawAmount: Long): String? {
        val accounts = result.optJSONArray("value") ?: return null
        var bestRaw = BigInteger.valueOf(rawAmount)
        var best: String? = null
        for (i in 0 until accounts.length()) {
            val account = accounts.optJSONObject(i) ?: continue
            val address = account.optString("pubkey").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val info = account.optJSONObject("account")?.optJSONObject("data")
                ?.optJSONObject("parsed")?.optJSONObject("info") ?: continue
            if (info.optString("owner") != owner || info.optString("mint") != mint ||
                info.optString("state") != "initialized") continue
            val raw = info.optJSONObject("tokenAmount")?.optString("amount")
                ?.takeIf { it.length in 1..20 && it.all { c -> c in '0'..'9' } }?.toBigIntegerOrNull() ?: continue
            if (raw.bitLength() > 64 || raw < bestRaw || (raw == bestRaw && best != null)) continue
            bestRaw = raw
            best = address
        }
        return best
    }
}
