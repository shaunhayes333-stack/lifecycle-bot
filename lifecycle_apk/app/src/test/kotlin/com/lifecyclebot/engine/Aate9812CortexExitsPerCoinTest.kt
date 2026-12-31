package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9812 (R273) — Cortex's exit hold, its forecast sell and the lane stop learners decide nothing from pooled records. */
class Aate9812CortexExitsPerCoinTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()

    @Test fun theHoldIsTheCoinsOwnBuyers() {
        val ex = src("cortex/CortexExit7897.kt")
        assertTrue(ex.contains("val held9812 = com.lifecyclebot.engine.truth.RunnerHold9807.holds(ts.mint, ts.position.positionId, (px / entry - 1.0) * 100.0, nowMs)"))
        assertFalse(ex.contains("if (r.bucket != Bucket.HOLD_STRONG) return false"))
        assertFalse(ex.contains("private fun proven(lane: String, bucket: Bucket)"))
    }

    @Test fun aPooledForecastSellsNoCoin() {
        assertTrue(src("cortex/CortexExit7897.kt").contains("?.let { inc(\"SHADOW_SELL_9812_\${it.lane}\") } } catch (_: Throwable) {}\n        return null"))
        assertTrue(com.lifecyclebot.engine.cortex.CortexExit7897.sellReason(com.lifecyclebot.data.TokenState(mint = "M9812", symbol = "M")) == null)
    }

    @Test fun theStopKeepsItsPlanAndFloorsWithoutOtherMints() {
        val sa = src("cortex/StopAuthority7887.kt")
        assertFalse(sa.contains("StopLearner8040.learnedStop8040("))
        assertFalse(sa.contains("LaneExitTuner.getSlMult("))
        assertFalse(sa.contains("ExitProfile7955.learnedStopMag7962("))
        assertFalse(sa.contains("WinnerMemory9987."))
        assertTrue(sa.contains("val composed0 = compose(plan?.stopPnlPct, base, mult, runner)"))
        assertTrue(sa.contains("val chosen = if (plan == null) com.lifecyclebot.engine.ExitDoctrine8169.doctrineFloored8169(lane, composed0) else composed0"))
        assertTrue(sa.contains("noiseCostFloored8169(ts, lane, chosen)"))
    }
}
