package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TradePlan7739 as Plan
import com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450 as Scheduler
import org.junit.Assert.*
import org.junit.Test

class Aate9554CurrentSweepAndStopTest {
    private val riskClockStop = "PROTECTIVE_EXIT_STOP_LOSS_6450_RISKCLOCK"

    @Test fun aSpentPumpCannotManufactureRewardForTheCurrentReclaim() {
        val bars = listOf(Plan.Bar(1000L, 1.05, 5.0, 1.0, 1.08)) +
            (0..11).map { Plan.Bar(2000L + it * 1000, 1.04, 1.08, 1.0, 1.06) } +
            listOf(
                Plan.Bar(14000L, 1.05, 1.08, 0.95, 0.98),
                Plan.Bar(15000L, 0.98, 1.01, 0.96, 1.0),
                Plan.Bar(16000L, 1.0, 1.04, 0.99, 1.03),
            )
        val tier = Plan.Tier(30.0, 25.0, 25.0)
        val stale = Plan.sweepReclaim(bars,tier)
        assertEquals("SWEEP_STALE_RANGE_REWARD_9554", stale.why)
        assertEquals(stale.why, Plan.analyze(bars,tier,false,5,0).why)
        assertEquals(stale.why, Plan.currentStageWait8849(stale,bars,tier,5,17_000L))
        assertNull(Plan.currentStageWait8849(stale,bars,tier,5,200_000L))
        // Same token with actionable resistance inside this setup still qualifies.
        val localRoom = bars.toMutableList().apply { this[6] = this[6].copy(high = 1.30) }
        val valid = Plan.sweepReclaim(localRoom, tier)
        assertEquals(Plan.Setup.SWEEP_RECLAIM, valid.setup)
        assertTrue(valid.r >= 2.0)
        assertTrue(valid.targetPct < 30.0)
    }

    @Test fun stoppedPositionDoesNotNeedTheOtherExitToTriggerAgain() {
        // Snapshot relative timing: the scheduler fired, then CoinExit owned
        // the lot for another minute. It is still this lot's recorded stop.
        val latch = Scheduler.Latch("open-lot", 62_166L, Scheduler.TriggerKind.STOP_LOSS,
            0.89, 62_166L, 300L, 0.91)
        fun passes(l: Scheduler.Latch? = latch, reason: String = riskClockStop, pid: String = "open-lot",
                   entered: Long = 1L, now: Long = 124_792L) =
            CoinExit9452.matchingStopLatch(reason, pid, entered, now, l)

        assertTrue(passes())
        assertFalse(passes(null))
        assertFalse(passes(pid = "replacement-lot"))
        assertFalse(passes(entered = 70_000L))
        assertFalse(passes(now = 60_000L))
        assertFalse(passes(reason = "STRUCTURE_STOP_7739_BASE_BREAKOUT_-9PCT"))
        assertFalse(passes(latch.copy(kind = Scheduler.TriggerKind.TRAILING_STOP)))
        assertFalse(passes(latch.copy(thresholdPrice8521 = null)))
        assertFalse(passes(latch.copy(quoteAge = 60_001L)))
    }
}
