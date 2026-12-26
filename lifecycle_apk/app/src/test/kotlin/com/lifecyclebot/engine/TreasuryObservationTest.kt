package com.lifecyclebot.engine

import com.lifecyclebot.data.StrategyMeta
import com.lifecyclebot.data.TokenState
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TreasuryObservationTest {
    private fun token(momentum: Double = 50.0, pressure: Double = 43.0) =
        TokenState(mint = "treasury-observation-test").apply {
            meta = StrategyMeta(momScore = momentum, pressScore = pressure, velocityScore = 1.0)
            lastLiquidityUsd = 150_000.0
            lastPriceChange5m = 3.0
            lastBuyPressurePct = 71.0
        }

    @Test fun neutralMomentumAndBalancedBookNeedBothCurrentAlternatives() {
        val ts = token()
        val qualified = TreasuryBrain.evaluate(ts, 1.5, 55.0)
        assertEquals("PROBE_SCALP", qualified.category)
        assertEquals(53.0, qualified.score, 0.0)
        for ((change, pressure) in listOf(null to 55.0, 1.5 to null, null to null,
            Double.POSITIVE_INFINITY to 55.0, 1.5 to 101.0)) {
            val pending = TreasuryBrain.evaluate(ts, change, pressure)
            assertEquals("SKIP", pending.category)
            assertEquals(qualified.score, pending.score, 0.0)
            assertTrue(pending.reasons.any { "_DEFER" in it })
        }
    }

    @Test fun noOldPositiveOrOldNegativeCanReplaceTheCurrentRead() {
        val ts = token()
        val moveFailed = TreasuryBrain.evaluate(ts, 1.49, null)
        val flowFailed = TreasuryBrain.evaluate(ts, null, 54.99)
        for (refusal in listOf(moveFailed, flowFailed)) {
            assertEquals("SKIP", refusal.category)
            assertFalse(refusal.reasons.any { "_DEFER" in it })
        }
        ts.lastBuyPressurePct = 1.0
        ts.lastPriceChange5m = -25.0
        assertEquals("PROBE_SCALP", TreasuryBrain.evaluate(ts, 1.5, 55.0).category)
    }

    @Test fun independentCompositesStillQualifyWithoutFallbacks() {
        val both = token(momentum = 62.0, pressure = 58.0)
        both.meta = both.meta.copy(velocityScore = 100.0)
        val strong = TreasuryBrain.evaluate(both, null, null)
        assertEquals("STANDARD_SCALP", strong.category)
        assertEquals(77.0, strong.score, 0.0)
        assertEquals(strong, TreasuryBrain.evaluate(both, -5.0, 1.0))
        val one = token(pressure = 71.0)
        assertEquals("STANDARD_SCALP", TreasuryBrain.evaluate(one, 1.5, null).category)
        assertEquals("SKIP", TreasuryBrain.evaluate(one, null, 80.0).category)
    }

    @Test fun independentRefusalsAreNeverRetiredAsMissingInputs() {
        val ts = token(65.0, 65.0)
        val initial = ts.meta
        for (blocked in listOf(initial.copy(exhaustion = true), initial.copy(spikeDetected = true),
                initial.copy(velocityScore = 0.0))) {
            ts.meta = blocked
            val refusal = TreasuryBrain.evaluate(ts, null, null)
            assertEquals("SKIP", refusal.category)
            assertFalse(refusal.reasons.any { "_DEFER" in it })
        }
        ts.meta = initial
        ts.lastLiquidityUsd = 9_999.0
        assertEquals("SKIP", TreasuryBrain.evaluate(ts, 8.0, 75.0).category)
    }

    @Test fun cycleUsesDatedInputsAndAnExpiredReadingCannotReuseTheSameCacheKey() {
        val now = 2_000_000L
        assertTrue(LaneInputTruth8236.fresh8491(now - 300_000, now))
        assertFalse(LaneInputTruth8236.fresh8491(now - 300_001, now))
        assertFalse(LaneInputTruth8236.fresh8491(now + 1, now))
        val bridge = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        assertTrue(bridge.contains("TreasuryBrain.evaluate(ts, observedChange8491, observedBp8491)"))
        assertTrue(bridge.contains("LaneInputTruth8236.fresh8491(ts.priceChangeObservedAtMs8084, nowMs)"))
        assertTrue(bridge.contains("LaneInputTruth8236.fresh8491(ts.buyPressureObservedAtMs8084, nowMs)"))
        assertTrue(bridge.contains("val floor8031=treasuryFloorOk8031(ts)"))
    }
}
