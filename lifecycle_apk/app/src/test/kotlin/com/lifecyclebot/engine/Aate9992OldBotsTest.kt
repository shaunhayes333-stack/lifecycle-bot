package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainBackfill9991 as C
import com.lifecyclebot.engine.truth.ChainBackfill9991.Journal9992
import com.lifecyclebot.engine.truth.ChainBackfill9991.Leg9991
import com.lifecyclebot.engine.truth.ChainBackfill9991.Trade9991
import com.lifecyclebot.engine.truth.WinnerMemory9987 as M
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9992 (R412) — owner, 31 Dec 2026: "some of those trades are from old bots but we should be able to f8nd the trades from the
 * value tokens etc". The phone's whole journal, the old bots' own wallets, and each old buy's high and market cap.
 */
class Aate9992OldBotsTest {
    private fun j(side: String, mint: String, sol: Double, ts: Long, pos: String, pnl: Double = 0.0, mode: String = "live",
                  price: Double = 0.0, qty: Double = 0.0, cap: Double = 0.0, sig: String = "") =
        Journal9992(side, mode, sol, price, ts, mint, pos, 0L, 0.0, cap, qty, pnl, 0.0, sig, if (side == "SELL") "PROFIT_LOCK" else "")

    @Test fun theJournalGivesEveryClosedPositionWithItsOwnMoney() {
        val rows = listOf(
            j("BUY", "84CcPqAAAApump", 0.05, 1_000L, "P1", price = 0.0001, qty = 60_000.0, cap = 9_500.0, sig = "S1"),
            j("SELL", "84CcPqAAAApump", 0.10, 2_000L, "P1", pnl = 0.08),
            j("SELL", "84CcPqAAAApump", 0.10, 3_000L, "P1", pnl = 0.105857),
            j("BUY", "OPENpump", 0.02, 1_500L, "P2"),
            j("BUY", "PAPERpump", 0.02, 1_500L, "P3", mode = "paper"), j("SELL", "PAPERpump", 0.03, 1_600L, "P3", pnl = 0.01, mode = "paper"))
        val ps = C.journalPositions9992(rows)
        assertEquals(2, ps.size)
        val w = ps.first { it.positionId == "P1" }
        assertEquals(371.714, w.netPct, 1e-3); assertEquals(3_000L, w.closedAtMs); assertEquals("S1", w.buySig)
        assertEquals(9_500.0, w.mcapUsd, 0.0); assertTrue(w.live); assertTrue("84CcPq is on the owner's list", w.ownerList)
        assertFalse(ps.first { it.positionId == "P3" }.live)
        assertEquals(120.0, C.solUsdOf9992(rows[0]), 1e-9)
        assertEquals(120.0, C.solUsdNear9992(rows, 50_000_000L), 1e-9)
        assertTrue(C.solUsdNear9992(rows, 200_000_000L).isNaN())
    }

    @Test fun theTwentiethOfDecembersExpressTradeIsFoundByItsAmount() {
        assertTrue(C.ownerList9992("ANYMINTpump", 0.027147, 1_798_250_000_000L))
        assertFalse(C.ownerList9992("ANYMINTpump", 0.027147, 1_798_400_000_000L))
        assertFalse(C.ownerList9992("ANYMINTpump", 0.03, 1_798_250_000_000L))
    }

    @Test fun eachWalletKeepsItsOwnPositions() {
        val legs = listOf(Leg9991("A", "x1", 100, 1_000.0, -0.05, "OLD"), Leg9991("A", "y1", 110, 500.0, -0.02, "NEW"),
            Leg9991("A", "x2", 200, -1_000.0, 0.10, "OLD"), Leg9991("A", "y2", 210, -500.0, 0.01, "NEW"))
        val ps = C.positions9991(legs)
        assertEquals(2, ps.size)
        assertEquals(100.0, ps.first { it.wallet == "OLD" }.netPct, 1e-9)
        assertEquals(-50.0, ps.first { it.wallet == "NEW" }.netPct, 1e-9)
    }

    @Test fun anOldBuyKnowsItsHighAndItsMarketCap() {
        val buyAt = 10_000L
        val trades = listOf(Trade9991(buyAt - 900, true, 1.0, "a", 2.0), Trade9991(buyAt - 200, true, 1.0, "b", 1.0),
            Trade9991(buyAt - 30, true, 1.0, "c", 1.5))
        val f = C.facts9991(trades, buyAt, birthSec = buyAt - 1_000, highPrice = 2.5, supplyWhole = 1e9, solUsd = 100.0)
        assertTrue(f.chart, f.chart.contains(" high=0.60"))
        assertEquals(1.5 * 1e9 * 100.0, f.mcapUsd, 1e-3)
        val p = M.print9987(f.chart, mcapUsd = f.mcapUsd)
        assertEquals(-4.0, p.v[2], 1e-9); assertTrue(p.v[12].isFinite())
        val none = C.facts9991(trades, buyAt, birthSec = 0L)
        assertFalse(none.chart.contains("high=")); assertTrue(none.mcapUsd.isNaN())
    }

    @Test fun aSecondReadOfTheSameCloseOnlyAddsWhatWasMissing() {
        val held = M.Coin9987("A", "CORE", "BASE", 0L, M.print9987("GREEN 60s=+5.0% 5m=+9.0%"), "GREEN 60s=+5.0% 5m=+9.0%", "SEED_REPORT",
            closedAtMs = 1_000L, netPct = 40.0)
        val journal = M.Coin9987("A", "", "", 0L, M.print9987("", mcapUsd = 9_000.0), "", "JOURNAL+OWNER_LIST", closedAtMs = 1_100L, netPct = 39.0)
        val m = M.merged9992(held, journal)!!
        assertEquals(held.chart, m.chart); assertEquals(0.5, m.print.v[0], 1e-9); assertTrue(m.print.v[12].isFinite())
        assertTrue(m.source.endsWith("+OWNER_LIST"))
        assertNull("nothing new, nothing written", M.merged9992(m, journal))
    }

    @Test fun wired() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChainBackfill9991.kt").readText()
        assertTrue(src.contains("com.lifecyclebot.engine.TradeHistoryStore.getAllTradesFromDb()"))
        assertTrue(src.contains("val w = payer9992(j.sig) ?: continue"))
        assertTrue(src.contains("readWallet9992(d, state, w, ws, seen)"))
    }
}
