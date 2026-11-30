package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.io.File

/**
 * V5.0.9128 — an off-pump.fun coin is not bought live under the measured $8.7k liquidity line, and the local Meteora DBC
 * buy proves its sell before it is signed (30 Nov: four off-pump buys never closed, 0.1735 SOL).
 */
class Aate9128OffPumpThinLiquidityTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun anOffPumpCoinUnderTheMeasuredLiquidityLineIsNotBoughtLive() {
        val g = PreTradeHardGate
        assertEquals(8_700.0, g.OFF_PUMP_MIN_LIQ_USD_9127, 0.0)
        assertTrue("ZEECASH at \$542", g.offPumpThinLiq9127(false, 542.0) != null)
        assertTrue("9fHHaQEX at \$1,070", g.offPumpThinLiq9127(false, 1_070.0) != null)
        assertEquals("at the line it may buy", null, g.offPumpThinLiq9127(false, 8_700.0))
        assertEquals("pump.fun coins keep their own rules", null, g.offPumpThinLiq9127(true, 542.0))
        assertEquals("an unread liquidity is left to the proof rules", null, g.offPumpThinLiq9127(false, -1.0))
        val gate = src("engine/PreTradeHardGate.kt")
        assertTrue(gate.contains("?.let { return block(ts, OFF_PUMP_THIN_LIQ_9127, it) }"))
        val ex = src("engine/Executor.kt")
        val allowed = ex.indexOf("listOf(custody.pool), \"METEORA_DBC_LOCAL_9119\"), \"METEORA_DBC_FINAL_SIGN\")")
        val sellable = ex.indexOf("{ raw -> jupiter.getQuote(ts.mint, JupiterApi.SOL_MINT, raw, 1_500) }, \"METEORA_DBC_FINAL_SIGN\")")
        val send = ex.indexOf("wallet.signSendAndConfirm(env?.txBase64 ?: fresh, false, 0L, senderCompatible = env != null)")
        assertTrue("the DBC buy proves its sell before it is signed", allowed in 0 until sellable && sellable < send)
    }


    private fun sellTx(owner: String, mint: String, solPre: Long, solPost: Long, tokPre: Long, tokPost: Long, usdcPre: Long? = null, usdcPost: Long? = null): JSONObject {
        fun bal(m: String, amt: Long, idx: Int) = JSONObject().put("accountIndex", idx).put("mint", m).put("owner", owner)
            .put("uiTokenAmount", JSONObject().put("amount", amt.toString()).put("decimals", 6))
        val pre = JSONArray().put(bal(mint, tokPre, 1)); val post = JSONArray().put(bal(mint, tokPost, 1))
        if (usdcPre != null) pre.put(bal("USDC9128", usdcPre, 2)); if (usdcPost != null) post.put(bal("USDC9128", usdcPost, 2))
        return JSONObject().put("meta", JSONObject().put("err", JSONObject.NULL).put("fee", 5_000L)
            .put("preBalances", JSONArray().put(solPre).put(2_039_280L).put(0L)).put("postBalances", JSONArray().put(solPost).put(2_039_280L).put(0L))
            .put("preTokenBalances", pre).put("postTokenBalances", post))
            .put("transaction", JSONObject().put("message", JSONObject().put("accountKeys", JSONArray().put(owner).put("ata").put("ata2"))))
    }

    @Test fun aConfirmedSaleForNothingIsBookedAsTheLossItWas() {
        com.lifecyclebot.engine.sell.ZeroProceedsSale9128.resetForTest9128()
        try {
            val owner = "Owner9128"; val mint = "Rugged9128"
            val rug = TradeVerifier.parseTransactionForOwner(sellTx(owner, mint, 100_000_000L, 99_995_000L, 1_000_000L, 0L), owner, mint)!!
            assertEquals(false, rug.otherTokenGain9128)
            val usdc = TradeVerifier.parseTransactionForOwner(sellTx(owner, mint, 100_000_000L, 99_995_000L, 1_000_000L, 0L, 0L, 3_000_000L), owner, mint)!!
            assertTrue("proceeds paid in another token are never a sale for nothing", usdc.otherTokenGain9128)
            val landed0 = TradeVerifier.SellResult(TradeVerifier.Outcome.LANDED, "sig9128", mint, BigInteger.valueOf(1_000_000L), 1.0, 6, 0L, false, null)
            assertEquals("unproven zero stays pending", null, Settlement8418.sellProceedsSol8418(landed0))
            com.lifecyclebot.engine.sell.ZeroProceedsSale9128.note9128("sig9128")
            assertEquals("a proven sale for nothing books 0 SOL back", 0.0, Settlement8418.sellProceedsSol8418(landed0)!!, 0.0)
            val fin = com.lifecyclebot.engine.sell.TxMetaSellFinalizer.finalize(mint, "sig9128", BigInteger.valueOf(1_000_000L),
                BigInteger.valueOf(1_000_000L), BigInteger.ZERO, BigInteger.ZERO, 0L, 123L)
            assertTrue("the finalizer settles it", fin.finality !is com.lifecyclebot.engine.sell.TxMetaSellFinalizer.SellFinalityResult.PendingRetry)
            val ver = src("engine/TradeVerifier.kt")
            assertTrue(ver.contains("if (zeroProceeds9128 && zeroSeen9128 == rawConsumed) {"))
        } finally { com.lifecyclebot.engine.sell.ZeroProceedsSale9128.resetForTest9128() }
    }
}
