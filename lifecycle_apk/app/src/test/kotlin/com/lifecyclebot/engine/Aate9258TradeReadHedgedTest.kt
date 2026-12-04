package com.lifecyclebot.engine

import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.network.TradeRead9258
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9258 — a live trade's account read (local pump build, its route, the paired build) is hedged across the first three
 * RPCs inside 2.5 s, not walked one endpoint at a time on 15 s timeouts (4 Dec AUjM: the build took 9.0 s).
 */
class Aate9258TradeReadHedgedTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aSoundAnswerHasAResultAndNoError() {
        assertTrue(TradeRead9258.sound9258(JSONObject("""{"jsonrpc":"2.0","result":{"value":[]},"id":1}""")))
        assertFalse(TradeRead9258.sound9258(JSONObject("""{"jsonrpc":"2.0","error":{"code":-32429,"message":"rate limited"},"id":1}""")))
        assertFalse(TradeRead9258.sound9258(JSONObject("""{"jsonrpc":"2.0","id":1}""")))
    }

    @Test fun theBudgetFitsTheFiveSecondRule() {
        assertEquals(2_500L, SolanaWallet.TRADE_BUDGET_MS_9258)
        assertEquals(500L, SolanaWallet.TRADE_HEDGE_MS_9258)
        assertEquals(0L, TradeRead9258.quantile9258(emptyList(), 0.5))
        assertEquals(300L, TradeRead9258.quantile9258(listOf(900L, 100L, 300L), 0.5))
    }

    @Test fun theTradeReadsUseIt() {
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("val read = wallet.tradeRead9258(\"getMultipleAccounts\", org.json.JSONArray().put(org.json.JSONArray().put(curveKey).put(ts.mint))"))
        assertTrue(ex.contains("fun accounts(keys: List<String>): org.json.JSONArray? = wallet.tradeRead9258(\"getMultipleAccounts\""))
        assertTrue(src("network/PumpRoute9118.kt").contains("val r = wallet.tradeRead9258(\"getMultipleAccounts\""))
        val w = src("network/SolanaWallet.kt")
        assertTrue("falls back to the full ladder", w.substringAfter("fun tradeRead9258(").substringBefore("private fun hedged9258(").contains("return rpc(method, params)"))
        assertTrue(src("engine/TradePath9074.kt").contains("TradeRead9258.statusLine9258()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 363. A live trade's account read is hedged (9258)"))
    }
}
