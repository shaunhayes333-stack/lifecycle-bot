package com.lifecyclebot.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

class Aate9764CryptoBridgeReceiptTest {
    private val sol = "So11111111111111111111111111111111111111112"
    private val usdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val mint = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN"
    private val owner = "owner"
    private val sig = "fixture"

    private fun token(index: Int, asset: String, raw: String, decimals: Int = 6) = JSONObject()
        .put("accountIndex", index).put("owner", owner).put("mint", asset)
        .put("uiTokenAmount", JSONObject().put("amount", raw).put("decimals", decimals))

    private fun tx(pre: String = "7000000", post: String = "9250000", usdcPost: String = "12000000"): JSONObject {
        val meta = JSONObject().put("err", JSONObject.NULL).put("fee", 5000)
            .put("preBalances", JSONArray().put(100000000).put(2039280).put(2039280))
            .put("postBalances", JSONArray().put(89995000).put(2039280).put(2039280))
            .put("preTokenBalances", JSONArray().put(token(1, mint, pre)).put(token(2, usdc, "12000000")))
            .put("postTokenBalances", JSONArray().put(token(1, mint, post)).put(token(2, usdc, usdcPost)))
        return JSONObject().put("meta", meta).put("transaction", JSONObject().put("signatures", JSONArray().put(sig))
            .put("message", JSONObject().put("accountKeys", JSONArray().put(owner).put("target").put("stable"))))
    }

    private fun buy(json: JSONObject?, signer: String = owner, signature: String = sig) =
        CryptoBridgeReceipt9764.buy(json, signer, signature, mint, sol, 10000000L, sol)

    @Test fun directAndUsdcIntermediateRoutesRequireExactProviderAmountsAndFinalMint() {
        val quote = JSONObject().put("inputMint", sol).put("outputMint", mint)
            .put("inAmount", "10000000").put("outAmount", "2250000")
        fun matches() = CryptoBridgeReceipt9764.exactQuote(quote, sol, mint, 10000000L, 2250000L)
        assertTrue(matches())
        quote.put("routePlan", JSONArray().put(JSONObject().put("outputMint", usdc)).put(JSONObject().put("outputMint", mint)))
        assertTrue(matches())
        quote.put("outputMint", usdc)
        assertFalse(matches())
        quote.put("outputMint", mint).put("inAmount", "9999999")
        assertFalse(matches())
        quote.put("inAmount", "10000000").put("outAmount", "0")
        assertFalse(matches())
    }

    @Test fun receiptUsesOnlyNewTokensAndSeparatesNetworkFee() {
        val fill = requireNotNull(buy(tx()))
        assertEquals(2250000L, fill.raw)
        assertEquals(6, fill.decimals)
        assertEquals(2.25, fill.ui, 0.0)
        assertEquals(0.01, fill.principalSol, 0.0)
        assertEquals(0.000005, fill.feeSol, 0.0)
    }

    @Test fun newAccountRentDoesNotInflatePrincipal() {
        val json = tx()
        json.getJSONObject("meta").apply {
            getJSONArray("preTokenBalances").remove(0)
            getJSONArray("preBalances").put(1, 0)
            getJSONArray("postBalances").put(0, 89995000 - 2039280)
        }
        assertEquals(0.01, requireNotNull(buy(json)).principalSol, 0.0)
    }

    @Test fun dustCannotFundAFullTicketOrPassAsTargetProof() {
        assertNull(CryptoBridgeReceipt9764.fullUsdcRaw(2.5, BigInteger.valueOf(2499999L), 6))
        assertNull(CryptoBridgeReceipt9764.fullUsdcRaw(2.5, BigInteger.valueOf(2500000L), 9))
        assertEquals(2500000L, CryptoBridgeReceipt9764.fullUsdcRaw(2.5, BigInteger.valueOf(2500000L), 6))
        assertNull(buy(tx(post = "7000000", usdcPost = "15000000")))
        fun stable(post: String) = CryptoBridgeReceipt9764.buy(tx(usdcPost = post), owner, sig, mint, usdc, 2500000L, sol)
        assertNull(stable("12000000"))
        assertNull(stable("9500001"))
        assertEquals(2250000L, requireNotNull(stable("9500000")).raw)
    }

    @Test fun partialUsdcBalanceCannotFundItsOwnShortfall() {
        val usdt = "USDT-fixture"
        fun fund(shortfall: Double, solUi: Double, solValue: Double,
                 usdcUi: Double = 2.5, usdtUi: Double = 0.0) =
            CryptoBridgeReceipt9764.usdcFundingSource9865(shortfall, listOf(usdc, usdt, sol),
                mapOf(sol to solUi, usdc to usdcUi, usdt to usdtUi),
                mapOf(sol to solValue, usdc to usdcUi, usdt to usdtUi), sol, usdc)
        // 2.5 USDC is already owned; the remaining 2.5 USD must come from SOL.
        assertEquals(sol, fund(2.5, 0.10, 10.0))
        // A full existing stable source keeps priority, but dust cannot split the ticket.
        assertEquals(usdt, fund(2.5, 0.10, 10.0, usdtUi = 2.5))
        assertEquals(sol, fund(2.5, 0.10, 10.0, usdtUi = 2.49))
        assertNull(fund(2.5, 0.03, 3.0)) // 1.8 USD beyond the existing SOL reserve
        assertNull(fund(2.5, 0.011, 1.1, usdtUi = 5.0)) // no gas reserve
        assertNull(fund(2.5, 0.10, Double.NaN))
        assertNull(fund(Double.NaN, 0.10, 10.0))
    }

    @Test fun conversionAmountUsesTheObservedRawScaleAndWholeTicket() {
        fun raw(scale: Int?, available: Long, usd: Double = 2.5, price: Double = 0.5) =
            CryptoBridgeReceipt9764.fullFundingRaw9865(usd, price, BigInteger.valueOf(available), scale)
        assertEquals(5_000_000L, raw(6, 5_000_000L))
        assertEquals(500L, raw(2, 500L))
        assertEquals(5_000_000_000L, raw(9, 5_000_000_000L))
        assertNull(raw(6, 4_999_999L))
        assertNull(raw(null, 5_000_000_000L))
        assertNull(raw(19, Long.MAX_VALUE))
        assertNull(raw(6, Long.MAX_VALUE, Double.MAX_VALUE))
        assertNull(raw(6, 5_000_000L, price = Double.NaN))
        assertEquals(BigInteger.valueOf(18_000_000L), CryptoBridgeReceipt9764.spendableSolRaw9865(0.03))
        assertNull(CryptoBridgeReceipt9764.spendableSolRaw9865(0.011))
    }

    @Test fun flashFundsAndVerifiesExactlyTheSubmittedStableCollateral() {
        val market = File("src/main/kotlin/com/lifecyclebot/perps/MarketsLiveExecutor.kt").readText()
        val flash = market.substringAfter("private suspend fun executeFlashTradePerps(")
            .substringBefore("private fun armFlashOpenFailure7690(")
        assertTrue(flash.contains("collateralFundingSource9865(capacity, shortfallUsd9865)"))
        assertTrue(flash.contains("bridgeToUsdc(wallet, source9865, shortfallUsd9865)"))
        assertFalse(flash.contains("capacity.bestSourceMint"))
        assertTrue(flash.contains("fundedRow9865.raw < requestedRaw9865"))
        assertTrue(flash.contains("put(\"inputAmountUi\",      inputAmountUi9865)"))
        val f = File("src/main/kotlin/com/lifecyclebot/engine/UniversalBridgeEngine.kt").readText()
        val bridge = f.substringAfter("suspend fun bridgeToUsdc(").substringBefore("private data class VerifiedDelta6486")
        assertTrue(bridge.contains("fullFundingRaw9865("))
        assertFalse(bridge.contains("sourceAmount * 0.95"))
        assertFalse(bridge.contains("TOKEN_DECIMALS[sourceMint] ?: 9"))
    }

    @Test fun absentFailedUnrelatedOrMalformedMetadataRemainUnproved() {
        assertNull(buy(null))
        assertNull(buy(tx(), signer = "different"))
        assertNull(buy(tx(), signature = "different"))
        assertNull(buy(tx().apply { getJSONObject("meta").put("err", "failed") }))
        assertNull(buy(tx().apply { getJSONObject("meta").getJSONArray("postBalances").put(0, 89995001) }))
        assertNull(buy(tx().apply { getJSONObject("meta").remove("preTokenBalances") }))
        assertNull(buy(tx().apply { getJSONObject("meta").getJSONArray("preTokenBalances").remove(0) }))
        assertNull(buy(tx().apply { getJSONObject("meta").getJSONArray("postTokenBalances").put(0, token(1, mint, "9250000", 9)) }))
        assertNull(buy(tx(pre = "0", post = "9223372036854775808")))
    }

    @Test fun fullCloseRequiresTheExactCanonicalLotAndMatchingDecimals() {
        fun sale(after: String, decimals: Int = 6) = CryptoBridgeReceipt9764.fullSale(
            tx(pre = "9250000", post = after).apply {
                getJSONObject("meta").getJSONArray("postBalances").put(0, 110000000)
            }, owner, sig, mint, decimals, BigInteger.valueOf(2250000L))
        assertEquals(10000000L, requireNotNull(sale("7000000")).solDeltaLamports)
        assertNull(sale("7000001"))
        assertNull(sale("6999999"))
        assertNull(sale("7000000", 9))
        assertNull(sale("9250000"))
    }

    @Test fun closedAccountRentAloneIsNeverSaleProceeds() {
        val json = tx().apply {
            getJSONObject("meta").apply {
                getJSONArray("postTokenBalances").remove(0)
                getJSONArray("postBalances").put(1, 0).put(0, 102039280)
            }
        }
        fun close() = CryptoBridgeReceipt9764.fullSale(json, owner, sig, mint, 6, BigInteger.valueOf(7000000L))
        assertNull(close())
        json.getJSONObject("meta").getJSONArray("postBalances").put(0, 112039280)
        assertEquals(10000000L, requireNotNull(close()).solDeltaLamports)
    }

    @Test fun signedSpotSubmissionsWaitForTheirReceiptAndAreNotReplayed() {
        fun src(file: String) = File("src/main/kotlin/com/lifecyclebot/$file.kt").readText()
        val market = src("perps/MarketsLiveExecutor")
        assertFalse(market.contains("verifyBuyDelivered("))
        assertFalse(market.contains("verifySellExecuted("))
        assertTrue(market.contains("unbookedExit9764(pos.mint, positionId)"))
        assertTrue(market.contains("PendingReconcileQueue.registerSell("))
        assertTrue(market.contains("CryptoBridgeReceipt9764.fullSale("))
        val bridge = src("engine/UniversalBridgeEngine").substringAfter("private fun executeCryptoBuySwap8870(")
        val send = bridge.indexOf("wallet.signSendAndConfirm(")
        assertTrue(bridge.indexOf("BuyRouteSafety8522.sellableRefusal8736(") in 0 until send)
        assertTrue(bridge.indexOf("CryptoAltTrader.liveEntryRefusal9764()") in 0 until send)
        assertTrue(src("perps/crypto/CryptoUniverseExecutor").contains("bridge.proofState != CryptoBridgeReceipt9764.TARGET_PROOF"))
    }
}
