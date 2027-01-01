package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9593 (R171) — after the last automatic live loss, the next position's profit floor is not below the level that repays it. */
class Aate9593LossRecoveryTest {
    @Test fun aLossSetsTheDebtAWinPaysItDownAndANewerLossReplacesIt() {
        assertEquals(0.0087, LossRecovery9593.debtAfter9593(0.0, -0.0087), 1e-12)
        assertEquals("the LAST loss, not the sum", 0.004, LossRecovery9593.debtAfter9593(0.0087, -0.004), 1e-12)
        assertEquals(0.0052, LossRecovery9593.debtAfter9593(0.0087, 0.0035), 1e-12)
        assertEquals(0.0, LossRecovery9593.debtAfter9593(0.0087, 0.02), 0.0)
        assertEquals(0.0087, LossRecovery9593.debtAfter9593(0.0087, Double.NaN), 0.0)
    }

    @Test fun theTargetIsTheDebtOnThisPositionsCostAndOnlyWhenWithinReach() {
        // the 17 Dec BdHTkB loss, -0.008717 SOL, on the next 0.0517 SOL position: 16.86 %
        assertEquals(16.86, LossRecovery9593.targetPct9593(0.008717, 0.0517), 0.01)
        assertTrue("no debt", LossRecovery9593.targetPct9593(0.0, 0.0517).isNaN())
        assertTrue("out of reach: over 40 % of cost", LossRecovery9593.targetPct9593(0.03, 0.0517).isNaN())
        assertTrue(LossRecovery9593.targetPct9593(0.008717, 0.0).isNaN())
    }

    @Test fun theFloorIsOnlyRaisedOnceThePeakIsClearAndNeverLowered() {
        val t = 16.86
        assertEquals("peak +18 is not clear of 16.86 + 4.2", 5.0, LossRecovery9593.floor9593(5.0, 18.0, t), 0.0)
        assertEquals(t, LossRecovery9593.floor9593(5.0, 21.1, t), 0.0)
        assertEquals("a higher floor stands: wins are not capped", 60.0, LossRecovery9593.floor9593(60.0, 90.0, t), 0.0)
        assertEquals(t, LossRecovery9593.floor9593(Double.NaN, 25.0, t), 0.0)
        assertTrue("no target, nothing changes", LossRecovery9593.floor9593(Double.NaN, 25.0, Double.NaN).isNaN())
        assertEquals("a small debt needs 3 points clear", 1.0, LossRecovery9593.floor9593(1.0, 4.9, 2.0), 0.0)
        assertEquals(2.0, LossRecovery9593.floor9593(1.0, 5.0, 2.0), 0.0)
    }

    @Test fun itOnlyFeedsTheExistingFloorAndReadsOnlyAutomaticLiveTerminalCloses() {
        fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()
        val lock = src("LiveProfitLock9499.kt")
        assertTrue(lock.contains("val candidate9593 = if (newPositiveMark) LossRecovery9593.floorFor9593(candidate, p.peakPct, lot.costSol) else candidate"))
        // V5.0.10006 (R518): the loss-recovery floor then passes the coin's own room check before the book sees it
        assertTrue(lock.contains("roomFloor10006(candidate9593, p.peakPct, fee,"))
        assertTrue(lock.contains("book.observe(key, p.markAtMs, now, p.pnlPct, p.peakPct, candidate10006, CoinExit9452.SELL_RETRY_MS_9452,"))
        assertTrue(lock.contains("heldQuote = p.heldQuote?.observedAtMs == p.markAtMs"))
        val m = src("LossRecovery9593.kt")
        assertTrue(m.contains("if (!env.terminal || !env.mode.equals(\"live\", true) || !env.realizedPnlSol.isFinite()) return"))
        assertTrue("a manual close is the owner's", m.contains("if (env.exitReason.contains(\"MANUAL\", true)) return"))
        assertFalse("no order, size or stop authority", m.contains("Executor") || m.contains("sizeSol") || m.contains("requestSell") || m.contains("stopLoss"))
        assertTrue(src("truth/CanonicalFinalizedTradeBus6464.kt").contains("LossRecovery9593.onClose9593(env)"))
        assertTrue(src("DiagnosisBrief8438.kt").contains("LossRecovery9593.line9593()"))
    }

    @Test fun aPriorUnrelatedLossNeverRaisesAnotherPositionsTrailingFloor9650() {
        LossRecovery9593.resetForTest()
        LossRecovery9593.onClose9593(
            com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope(
                tradeId = "loss-9650",
                atMs = 1_700_000_000_000L,
                realizedPnlSol = -0.008717,
                realizedReturnPct = -16.86,
                mint = "LossMint9650",
                lane = "MOONSHOT",
                mode = "live",
                terminal = true,
                exitReason = "HARD_STOP",
            ),
        )
        assertEquals(0.008717, LossRecovery9593.debtForTest(), 1e-12)
        // Another position's own trailing floor is +5.0% with peak +25.0% (would have been raised to 16.86% pre-9650).
        val actual = LossRecovery9593.floorFor9593(candidate = 5.0, peakPct = 25.0, costSol = 0.0517)
        assertEquals("unrelated loss must not alter this token's floor", 5.0, actual, 0.0)
        assertEquals(1L, LossRecovery9593.shadowWouldRaiseForTest9650())
        assertTrue("no live cross-token floor elevation", LossRecovery9593.line9593().contains("floorsRaised=0"))
    }
}
