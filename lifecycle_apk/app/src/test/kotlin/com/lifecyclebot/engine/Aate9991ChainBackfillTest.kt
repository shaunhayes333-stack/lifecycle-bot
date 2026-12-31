package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainBackfill9991 as C
import com.lifecyclebot.engine.truth.ChainBackfill9991.Leg9991
import com.lifecyclebot.engine.truth.ChainBackfill9991.Trade9991
import com.lifecyclebot.engine.truth.WinnerMemory9987 as M
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9991 (R411) — owner, 31 Dec 2026: "bro every winner the bot ever made needs to go in the l8st"; "we have the sol rpc
 * connection we can check the historical trades surely". The wallet's own chain history, read once, into the winner memory.
 */
class Aate9991ChainBackfillTest {
    private val wallet = "WALLET9991"
    private val wsol = "So11111111111111111111111111111111111111112"

    private fun bal(mint: String, owner: String, ui: Double) = JSONObject().put("mint", mint).put("owner", owner)
        .put("uiTokenAmount", JSONObject().put("uiAmountString", ui.toString()))

    private fun tx(preLamports: Long, postLamports: Long, pre: List<JSONObject>, post: List<JSONObject>, err: Boolean = false, at: Long = 1_000L) =
        JSONObject().put("blockTime", at)
            .put("transaction", JSONObject().put("message", JSONObject().put("accountKeys", JSONArray().put(wallet).put("OTHER"))))
            .put("meta", JSONObject().put("err", if (err) JSONObject().put("x", 1) else JSONObject.NULL)
                .put("preBalances", JSONArray().put(preLamports).put(5)).put("postBalances", JSONArray().put(postLamports).put(5))
                .put("preTokenBalances", JSONArray(pre)).put("postTokenBalances", JSONArray(post)))

    @Test fun aBuyAndASaleAreReadFromTheWalletsOwnChange() {
        val buy = C.legs9991(tx(2_000_000_000L, 1_945_000_000L, emptyList(), listOf(bal("COINpump", wallet, 1_000_000.0))), wallet, "B")!!
        assertEquals("COINpump", buy.mint); assertEquals(1_000_000.0, buy.tokens, 0.0); assertEquals(-0.055, buy.sol, 1e-12)
        // a Jupiter sale paid in wrapped SOL counts the wrapped SOL as SOL
        val sale = C.legs9991(tx(1_945_000_000L, 1_944_990_000L, listOf(bal("COINpump", wallet, 1_000_000.0), bal(wsol, wallet, 0.0)),
            listOf(bal("COINpump", wallet, 0.0), bal(wsol, wallet, 0.11))), wallet, "S")!!
        assertEquals(-1_000_000.0, sale.tokens, 0.0); assertEquals(0.10999, sale.sol, 1e-9)
        assertNull("a failed transaction is no trade", C.legs9991(tx(2_000_000_000L, 1_999_995_000L, emptyList(), listOf(bal("COINpump", wallet, 5.0)), err = true), wallet, "F"))
        assertNull("another owner's balance is not the wallet's", C.legs9991(tx(2_000_000_000L, 1_999_995_000L, emptyList(), listOf(bal("COINpump", "SOMEONE", 5.0))), wallet, "O"))
        assertNull("two coins in one transaction are left out", C.legs9991(tx(2_000_000_000L, 1_990_000_000L, emptyList(),
            listOf(bal("Apump", wallet, 5.0), bal("Bpump", wallet, 6.0))), wallet, "T"))
    }

    @Test fun positionsOpenFromNothingAndCloseNearZero() {
        val legs = listOf(
            Leg9991("A", "a1", 100, 1_000.0, -0.05), Leg9991("A", "a2", 160, -250.0, 0.03), Leg9991("A", "a3", 220, -745.0, 0.09),
            Leg9991("A", "a4", 900, 500.0, -0.02),   // a second position, still open: not listed
            Leg9991("B", "b1", 300, 2_000.0, -0.1), Leg9991("B", "b2", 330, -2_000.0, 0.07),
            Leg9991("C", "c0", 50, -10.0, 0.001))    // a sale with no buy on record opens nothing
        val p = C.positions9991(legs)
        assertEquals(2, p.size)
        val a = p.first { it.mint == "A" }
        assertEquals("a1", a.firstBuySig); assertEquals(220L, a.closeAtSec); assertEquals(2, a.sales)
        assertEquals(140.0, a.netPct, 1e-9)
        assertEquals(-30.0, p.first { it.mint == "B" }.netPct, 1e-9)
    }

    @Test fun theFingerprintComesFromTheCurvesOwnTradesBeforeTheBuy() {
        val buyAt = 10_000L
        val trades = listOf(
            Trade9991(buyAt - 400, true, 0.5, "w0", 1.0),
            Trade9991(buyAt - 290, true, 0.5, "w1", 1.0),
            Trade9991(buyAt - 70, false, 0.2, "w2", 1.1),
            Trade9991(buyAt - 50, true, 1.0, "w3", 1.2),
            Trade9991(buyAt - 30, true, 2.0, "w4", 1.3),
            Trade9991(buyAt - 10, false, 0.5, "w3", 1.32),
            Trade9991(buyAt + 5, true, 9.0, "late", 2.0))   // after the buy: not read
        val f = C.facts9991(trades, buyAt, birthSec = buyAt - 400)
        assertEquals("CHAIN 60s=+20.0% 5m=+32.0% wave9735=2b/3.00/0.50SOL", f.chart)
        assertEquals(400 / 60.0, f.ageMin, 1e-9); assertEquals(2.0, f.buyers60s, 0.0); assertEquals(2.5, f.netSol60s, 1e-9)
        val p = M.print9987(f.chart, f.ageMin, f.buyers60s, f.netSol60s)
        assertEquals(2.0, p.v[0], 1e-9); assertTrue(p.v[2].isNaN())   // its share of its own high is not read from five minutes
        val unread = C.facts9991(trades, buyAt, birthSec = 0L, waveRead = false)
        assertFalse(unread.chart.contains("wave9735")); assertTrue(unread.ageMin.isNaN())
        assertEquals(600L, C.flowSec9991(61.0)); assertEquals(60L, C.flowSec9991(Double.NaN))
    }

    @Test fun aChainPositionJoinsTheMemoryOnceAndGivesAPrintToARowWithout() {
        try {
            M.resetForTest9987()
            val held = M.Coin9987("A", "CORE", "BASE", 0L, M.print9987(""), "", "JOURNAL", closedAtMs = 1_000_000L, netPct = 40.0)
            M.addForTest9987(held)
            val chain = M.Coin9987("A", "", "", 0L, M.print9987("CHAIN 60s=+5.0% 5m=+9.0%"), "CHAIN 60s=+5.0% 5m=+9.0%", "CHAIN",
                "CHAIN:a1", 1_000_000L + 120_000L, 41.0)
            assertTrue(M.addChain9991(chain))
            assertEquals(1, M.coins9987().size)
            assertEquals("CHAIN 60s=+5.0% 5m=+9.0%", M.coins9987().first().chart)
            assertFalse("the same close again is not a second row", M.addChain9991(chain))
            assertTrue(M.addChain9991(chain.copy(mint = "OLD84", closedAtMs = 5_000L)))
            assertEquals(2, M.coins9987().size)
        } finally { M.resetForTest9987() }
    }

    @Test fun wired() {
        val mem = File("src/main/kotlin/com/lifecyclebot/engine/truth/WinnerMemory9987.kt").readText()
        assertTrue(mem.contains("try { ChainBackfill9991.start9991() } catch (_: Throwable) {}"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChainBackfill9991.kt").readText()
        assertTrue(src.contains("return ChainGap9932.keyless9932(method, params)"))   // the free public nodes only
        assertTrue(src.contains("priority = Thread.MIN_PRIORITY"))
    }
}
