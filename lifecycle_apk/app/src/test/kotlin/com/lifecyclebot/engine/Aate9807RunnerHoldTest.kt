package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHold9807
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9807 (R270) — a running coin is held past its green exit while its own buyers arrive and it holds its higher low. */
class Aate9807RunnerHoldTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()

    @Test fun buyersArrivingHoldAndSellersAheadSell() {
        assertTrue("CBXQ4kVP-like: buyers ahead", RunnerHold9807.arriving9807(2.0, 60.0, 8, 3))
        assertFalse("Cx6gJ9-like: more sold than bought", RunnerHold9807.arriving9807(-0.4, 58.0, 9, 2))
        assertFalse("thin share", RunnerHold9807.arriving9807(1.0, 50.0, 8, 2))
        assertFalse("too few buyers", RunnerHold9807.arriving9807(1.0, 70.0, 2, 2))
        assertFalse("no buy in the last 15 s", RunnerHold9807.arriving9807(1.0, 70.0, 6, 0))
        assertFalse("unknown flow", RunnerHold9807.arriving9807(Double.NaN, 70.0, 6, 2))
    }

    @Test fun theHigherLowIsTheLastPullbackANewHighFollowed() {
        val path = listOf(0L to 0f, 1L to 10f, 2L to 6f, 3L to 18f, 4L to 12f, 5L to 25f, 6L to 21f)
        assertEquals(12.0, RunnerHold9807.higherLow9807(path), 1e-9)
        assertEquals("straight up has none", 0.0, RunnerHold9807.higherLow9807(listOf(0L to 0f, 1L to 5f, 2L to 9f)), 0.0)
        assertTrue(RunnerHold9807.holds9807(21.0, 12.0, true))
        assertFalse("under its higher low the structure broke", RunnerHold9807.holds9807(11.0, 12.0, true))
        assertFalse("sellers ahead", RunnerHold9807.holds9807(21.0, 12.0, false))
        assertFalse("never held at or under entry", RunnerHold9807.holds9807(0.0, -5.0, true))
    }

    @Test fun bothGreenExitsAskFirst() {
        assertTrue(src("LiveProfitLock9499.kt").contains("RunnerHold9807.holds(ts.mint, lot.positionId, p.pnlPct, now)) return"))
        assertTrue(src("CoinExit9452.kt").contains("RunnerHold9807.holds(ts.mint, pos.positionId, g, nowMs)) return true"))
        assertTrue("paper and live floor holds", src("Exits8363.kt").contains("return breached && !com.lifecyclebot.engine.truth.RunnerHold9807.holds(ts.mint, ts.position.positionId, current, System.currentTimeMillis())"))
        assertTrue("the doctrine rungs", src("CoinExit9452.kt").contains("return runnerHolds9809(ts)"))
    }

    @Test fun theWholeTrailChecksContinuationFirstAndPartialBanksStayIndependent() {
        assertTrue(CoinExit9452.wholeTrail9880("RUNNER_DOCTRINE_TRAIL_8630"))
        assertTrue(CoinExit9452.wholeTrail9880("RUNNER_HUNTER_TRAIL_9230"))
        for (r in listOf("QUICK_RUNNER_6X_BANK_95PCT", "SPIKE_CAPTURE_7943_T1_105PCT",
                "COINEXIT_9452_RUNNER_BANK_TAKE_PROFIT_9499_1234_3", "RAPID_CATASTROPHE_STOP", "MANUAL"))
            assertFalse(CoinExit9452.wholeTrail9880(r))
        val s = src("CoinExit9452.kt")
        val full = s.substringAfter("fun defer9452(").substringBefore("fun partialHeld9452(")
        val order = full.indexOf("if (wholeTrail9880(reason)")
        assertTrue(order > full.indexOf("if (hasOwnedProtectiveStop(") && order >= 0)
        assertTrue(order < full.indexOf("if (greenPasses9829("))
        // partialHeld9452's own body only: 5.0.9888 put ownLineHolds9887 / outsideTrail9887 right after it, and outsideTrail9887
        // reads wholeTrail9880 to leave the doctrine trails to their own check (R501), which is not partialHeld9452's.
        val partial = s.substringAfter("fun partialHeld9452(").substringBefore("\n    }\n")
        assertFalse(partial.contains("wholeTrail9880"))
        assertTrue(partial.indexOf("greenPasses9829") in 0 until partial.indexOf("runnerHolds9809"))
    }
}
