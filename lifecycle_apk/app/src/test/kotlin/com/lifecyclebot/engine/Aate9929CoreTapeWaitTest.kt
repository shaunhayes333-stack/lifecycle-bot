package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinRecord9909
import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.OwnTape9893
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9929 (R611) — CORE's own bar reads nothing on a tape that thin: it waits on the coin's own trades. */
class Aate9929CoreTapeWaitTest {
    @After fun reset() = CoinRecord9909.resetForTest9909()

    @Test fun aThinTapeIsUnderEightTradesOrTwentySecondsAndOnlyInItsFirstThreeMinutes() {
        assertTrue(RunnerGrabLane8343.tapeThin9929(5, 6.0))       // MIL at its first decision: 5 trades, 6 s
        assertTrue(RunnerGrabLane8343.tapeThin9929(30, 12.0))     // a busy first 12 s is still under 20 s
        assertFalse(RunnerGrabLane8343.tapeThin9929(30, 60.0))
        assertFalse(RunnerGrabLane8343.tapeThin9929(5, 200.0))    // 3 min of almost nothing is a read, not a wait
        assertFalse(RunnerGrabLane8343.tapeThin9929(5, Double.NaN))
    }

    @Test fun coreWaitsOnTheCoinsOwnTapeAndKeepsItsBarOnARealOne() {
        if (!NativeCore9765.loaded()) return
        val t0 = 1_798_608_146_000L
        val turnedAway = listOf(SpecialistBrainBridge7542.Opinion("SHITCOIN", false, 21, 50, 0.0, "THRESHOLD_FAIL:score=21", "NONE", "a", "b"))
        // MIL: five trades in its first 6 s
        for (i in 0 until 5) CoinRecord9909.trade9909("MIL9929", 1.65e-8 * (1.0 + i * 0.01), t0 + i * 1_200L, i == 0)
        val wait = RunnerGrabLane8343.coreYieldReason8343(true, turnedAway, "MIL9929", t0 + 6_000L)
        assertTrue(wait, OwnTape9893.tapeWait9893(wait))
        assertTrue(ContinuationRead8348.dataDefer8348(wait))
        // a coin with 40 trades over 2 min keeps CORE's own bar
        for (i in 0 until 40) CoinRecord9909.trade9909("REAL9929", 1e-8 * (1.0 + i * 0.01), t0 + i * 3_000L, i % 3 != 0)
        assertEquals(RunnerGrabLane8343.CORE_OWN_BAR_8343, RunnerGrabLane8343.coreYieldReason8343(true, turnedAway, "REAL9929", t0 + 121_000L))
        // without a mint (old callers) nothing changes
        assertEquals(RunnerGrabLane8343.CORE_OWN_BAR_8343, RunnerGrabLane8343.coreYieldReason8343(true, turnedAway))
    }

    @Test fun theBridgePassesTheCoin() {
        val b = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        assertTrue(b.contains("else -> RunnerGrabLane8343.coreYieldReason8343(s.isEmpty(), out.values, ts.mint, now) },"))
    }
}
