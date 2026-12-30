package com.lifecyclebot.engine

import com.lifecyclebot.data.StrategyMeta
import com.lifecyclebot.data.TokenState
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * V5.0.9894 (R903) — TREASURY reads the coin's own dated observations (5 m change, executed buy share, own price history,
 * measured liquidity), never the StrategyMeta composite defaults. Rewritten from the 7547 / 8491 test, which proved the
 * setup through momScore / pressScore / velocityScore.
 */
class TreasuryObservationTest {
    private fun obs(change: Double? = 1.5, pressure: Double? = 55.0, history: Double? = 0.5, liq: Double = 150_000.0,
                    exhaustion: Boolean = false, spike: Boolean = false) =
        TreasuryBrain.Observed9894(change, pressure, change, history, liq, exhaustion, spike)

    @Test fun theDefaultCompositeNoLongerDecides() {
        // Hn459m shape (29 Dec 04:46 report): a $506k pool; the token's meta still holds the 50 / 50 / 0 / FLAT defaults.
        val ts = TokenState(mint = "Hn459m-treasury-test").apply { meta = StrategyMeta() }
        val v = TreasuryBrain.evaluate9894(TreasuryBrain.observed9894(ts, 2.0, 62.0, 2.0, listOf(1.00, 1.01, 1.03), 506_321.0))
        assertEquals(50.0 + 10 + 6 + 8 + 8, v.score, 0.0)
        assertEquals("PREMIUM_SCALP", v.category)
    }

    @Test fun eachMissingReadWaitsAndNothingFailedIsCalledARefusal() {
        val qualified = TreasuryBrain.evaluate9894(obs())
        assertEquals("STANDARD_SCALP", qualified.category)
        assertEquals(50.0 + 10 + 6 + 8 + 3, qualified.score, 0.0)
        for (o in listOf(obs(change = null), obs(pressure = null), obs(history = null), obs(change = null, pressure = null, history = null),
                obs(pressure = 101.0), obs(change = Double.POSITIVE_INFINITY))) {
            val pending = TreasuryBrain.evaluate9894(o)
            assertEquals("SKIP", pending.category)
            assertTrue(pending.reasons.any { "_DEFER" in it })
        }
        assertTrue(TreasuryBrain.evaluate9894(obs(history = null)).reasons.contains(TreasuryBrain.HISTORY_DEFER_9894))
    }

    @Test fun anObservedFailureRefusesAndIsNeverAWait() {
        for (o in listOf(obs(change = 1.49, pressure = null), obs(change = null, pressure = 54.99), obs(history = -0.1, change = null),
                obs(history = 0.0), obs(liq = 9_999.0, change = null), obs(exhaustion = true, change = null), obs(spike = true))) {
            val refusal = TreasuryBrain.evaluate9894(o)
            assertEquals("SKIP", refusal.category)
            assertFalse(refusal.reasons.any { "_DEFER" in it })
        }
    }

    @Test fun strongObservedReadsRankUp() {
        val strong = TreasuryBrain.evaluate9894(obs(change = 3.5, pressure = 72.0, history = 2.0, liq = 300_000.0))
        assertEquals(50.0 + 18 + 12 + 8 + 8, strong.score, 0.0)
        assertEquals("PREMIUM_SCALP", strong.category)
        assertEquals("STANDARD_SCALP", TreasuryBrain.evaluate9894(obs(change = 1.5, pressure = 56.0, history = 1.0)).category)
    }

    @Test fun cycleUsesDatedInputsAndTheMeasuredLiquidity() {
        val now = 2_000_000L
        assertTrue(LaneInputTruth8236.fresh8491(now - 300_000, now))
        assertFalse(LaneInputTruth8236.fresh8491(now - 300_001, now))
        assertFalse(LaneInputTruth8236.fresh8491(now + 1, now))
        assertFalse(SpecialistBrainBridge7542.treasuryFloorOk8031(TreasuryScannerFeed.MIN_TREASURY_MCAP, TreasuryScannerFeed.MIN_TREASURY_LIQUIDITY - 1.0))
        assertTrue(SpecialistBrainBridge7542.treasuryFloorOk8031(TreasuryScannerFeed.MIN_TREASURY_MCAP, TreasuryScannerFeed.MIN_TREASURY_LIQUIDITY))
        val bridge = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        assertTrue(bridge.contains("TreasuryBrain.evaluate9894(TreasuryBrain.observed9894(ts, observedChange8491, observedBp8491, marketInputs8522.momentumPct, recentPrices, liquidity9467))"))
        assertTrue(bridge.contains("val floor8031=treasuryFloorOk8031(ts.lastMcap, liquidity9467)"))
        val brain = File("src/main/kotlin/com/lifecyclebot/engine/TreasuryBrain.kt").readText()
        for (composite in listOf("meta.momScore", "meta.pressScore", "meta.velocityScore", "meta.emafanAlignment"))
            assertFalse(composite, brain.contains(composite))
    }
}
