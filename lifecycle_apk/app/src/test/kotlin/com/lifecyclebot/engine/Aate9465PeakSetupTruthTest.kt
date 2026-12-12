package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907 as P
import com.lifecyclebot.engine.cortex.SetupAuthority8535
import com.lifecyclebot.engine.truth.CandidateAdmission8136 as A
import com.lifecyclebot.engine.truth.GateOutcome8418
import org.junit.Assert.*
import org.junit.Test

/**
 * Classification truth, not a promoted strategy. The source bank's 4tzy... observed a +100% barrier in its valid
 * prefix; 8fpi... stopped before +25%. Neither barrier receipt is a wallet fill or a complete delayed exit replay.
 * Both coins' current firing predicates must survive classification so the existing owners can assess them.
 */
class Aate9465PeakSetupTruthTest {
    private val runner = "4tzyR5mUjL87xe2oUWSfjBWEY9upzdv3gR2w9rthpump"
    private val loser = "8fpi6HJDVP8bZ4tb6pCdouz9czqVD7LYuVMRWVa3pump"
    private val sharedFires = setOf("FAST_CROWD", "ACCELERATING_TAPE", "FRESH_LAUNCH_MOMENTUM",
        "MICRO_CAP_IGNITION", "BREAKOUT_RUNNER", "TX_VELOCITY_BREAK", "BUYERS_DOMINATING", "NEW_HIGH_PUSH")

    // Dataset lines14664/20222, frozen decision1796969900360/1796991641573. Rounded serialized values are used verbatim.
    private fun frame(winner: Boolean): P.F = P.F(
        age = if (winner) 0.0641 else 0.137, runup = if (winner) 96.501 else 80.3047,
        pxPeak = if (winner) 0.990868 else 1.0, dd = if (winner) 0.913179 else -0.0,
        bp = if (winner) 95.2675 else 100.0, liq = if (winner) 963.595 else 590.877,
        mcap = if (winner) 3905.17 else 2899.16, top = if (winner) 27.0328 else 27.1513,
        chg5m = if (winner) 98.3119 else 80.3047, chg1h = 0.0, holderGrowth = 0.0,
        volAccel = Double.NaN, planSetup = "", launchPhase = "EXPANDING",
        tapeCrowd = if (winner) 11.0 else 18.0, tapeNetSol = if (winner) 4.6136 else 0.5055,
        tapeBuyersPerMin = if (winner) 52.0 else 76.0, tapeBuyShare = if (winner) 97.111 else 100.0,
        tapeLargest = if (winner) 21.38 else 11.263, tapeTop3 = if (winner) 51.304 else 33.243,
        tapeDevSold = 0.0, buyTx15s = if (winner) 13.0 else 20.0, buyTxPrev15s = 0.0,
        txVelocity = if (winner) 3.0 else 4.0, curve7978 = if (winner) 0.484941 else 0.345365,
    )

    private fun classified(f: P.F, lane: String = "SHITCOIN") =
        P.evaluate8084(lane, f, f.fingerprint8084(), 1796969900360L)

    @Test fun exactRunnerAndLosingControlRetainCurrentFiredIdentitiesAndPeakFact() {
        for (winner in listOf(true, false)) {
            val f = frame(winner)
            assertNull(P.envelope8383("SHITCOIN", f))
            assertEquals("PEAK", P.timingBand8094(f.runup, f.pxPeak))
            val beforeMasks = P.matches("SHITCOIN", f).orEmpty().map { it.id }.toSet()
            assertTrue(beforeMasks.containsAll(sharedFires))
            val c = classified(f)
            val keptByOtherRules = sharedFires.filterNot { P.retired8383("SHITCOIN", it) || P.retired8555("SHITCOIN", it) }
            assertTrue("a timing band cannot erase the actual fires", c.matched.containsAll(keptByOtherRules))
            assertFalse("the separate 8383 retirement was not changed", "ACCELERATING_TAPE" in c.matched)
            for (id in sharedFires) {
                assertTrue(P.namedSetupFires9325("SHITCOIN", id, f) == true)
                assertTrue(SetupAuthority8535.executable8535(id, f))
            }
        }
    }

    @Test fun coreReceivesItsExistingNamedPredicatesInsteadOfAnEmptyTimingMask() {
        // Same runner decision also has CORE research54676: NATIVE_CORE_NO_NAMED_SETUP. This restores available
        // names only; CORE's ensemble, evidence ranking and execution election remain their own decisions.
        val f = frame(true)
        val c = classified(f, "CORE")
        assertTrue(c.matched.contains("FAST_CROWD"))
        assertTrue(c.matched.contains("BREAKOUT_RUNNER"))
        assertTrue(SetupAuthority8535.requiresNamedSetup8535("CORE"))
    }

    @Test fun anObservedFadingTapeWithoutAFiringPredicateStillHasNoSetup() {
        val fade = P.F(age = 120.0, runup = 300.0, pxPeak = 0.99, dd = 1.0, bp = 50.0,
            liq = 1000.0, mcap = 5000.0, top = 60.0, chg5m = -20.0, chg1h = -20.0,
            holderGrowth = 0.0, volAccel = 0.0, planSetup = "", launchPhase = "POST_PUMP_FADE")
        fade.obs8084 = P.CORE_8084.associateWith { P.Obs8084.OBSERVED }
        assertEquals("PEAK", P.timingBand8094(fade.runup, fade.pxPeak))
        assertFalse(P.namedSetupFires9325("SHITCOIN", "BREAKOUT_RUNNER", fade) == true)
        assertTrue(classified(fade).matched.isEmpty())
        assertEquals(P.Outcome8084.NO_MATCH, classified(fade).outcome)
    }

    @Test fun missingCurrentBreakoutWitnessIsStillNotExecutable() {
        val f = P.F(age = 1.0, runup = 96.501, pxPeak = 0.990868, dd = 0.913179, bp = 65.0,
            liq = 1000.0, mcap = 5000.0, top = 50.0, chg5m = Double.NaN, chg1h = Double.NaN,
            holderGrowth = 0.0, volAccel = Double.NaN, planSetup = "", launchPhase = "EXPANDING")
        assertTrue(P.namedSetupFires9325("SHITCOIN", "BREAKOUT_RUNNER", f) == true)
        assertFalse("the current breakout witness is still required", SetupAuthority8535.executable8535("BREAKOUT_RUNNER", f))
    }

    @Test fun otherRetirementsAndEnvelopeAreUnchanged() {
        assertTrue(P.retired8555("PROJECT_SNIPER", "POST_MIGRATION_HOLD"))
        assertTrue(P.retired8555("DIP_HUNTER", "FIRST_DIP_BOUGHT"))
        assertTrue(P.retired8555("MOONSHOT", "BASE_BREAKOUT_FLOW"))
        val f = P.F(age = 1.0, runup = 96.501, pxPeak = 0.99, dd = 1.0, bp = 65.0,
            liq = 100.0, mcap = 5000.0, top = 50.0, chg5m = 10.0, chg1h = 10.0,
            holderGrowth = 0.0, volAccel = 100.0, planSetup = "", launchPhase = "EXPANDING")
        assertEquals("MCAP_LIQ_GT_25X", P.envelope8383("SHITCOIN", f))
        assertTrue(classified(f).matched.isEmpty())
    }

    private fun candidate(winner: Boolean): A.Candidate8136 {
        val fired = classified(frame(winner)).matched.toSet()
        // Explicit boundary fixture for the admission checks. These records/quotes are NOT claimed as the bank's
        // historical learned state or executable order; both observed-path outcomes receive identical test authority.
        return A.Candidate8136(if (winner) runner else loser, "SHITCOIN", "BREAKOUT_RUNNER",
            expectedGrossPct = 12.0, costPct = 3.0, genericScore = 60.0, genericFloor = 40.0,
            setups = listOf(A.Evidence8136(A.KIND_SETUP, "BREAKOUT_RUNNER", 40, 20.0, 2.0)),
            firedSetups8528 = fired, live = true, liveEdge8114 = "CHART_BUY")
    }

    @Test fun restoredNamesDoNotOverrideSafetyDepthRoutePriceOrEconomics() {
        for (winner in listOf(true, false)) {
            val c = candidate(winner)
            assertTrue(c.firedSetups8528.contains("BREAKOUT_RUNNER"))
            for (why in listOf("FREEZE_AUTHORITY", "UNSELLABLE", "EXIT_SAFE_DEPTH_FAILED"))
                assertEquals("SAFETY_REFUSED_8136", A.decide8136(c.copy(safetyRefusal = why)) { false }.reason)
            for (missing in listOf("depth:UNKNOWN", "route:UNKNOWN", "price:UNKNOWN"))
                assertEquals(A.Terminal8136.DEFER_DATA, A.decide8136(c.copy(missingInputs = listOf(missing))) { false }.terminal)
            assertEquals("EXECUTION_ECONOMICS_8136", A.decide8136(c.copy(expectedGrossPct = 1.0)) { false }.reason)
            assertEquals(A.Terminal8136.DEFER_DATA, A.decide8136(c.copy(priceAgeMs = Long.MAX_VALUE)) { false }.terminal)
        }
    }

    @Test fun ownStructuralStateAndBindingSetupRecordStillRejectBothCandidates() {
        GateOutcome8418.resetForTests8418()
        try {
            for (winner in listOf(true, false)) {
                val c = candidate(winner)
                assertEquals("STRUCTURAL_RISK_8136", A.decide8136(c.copy(structuralRisk = "RUG_PRONE")) { true }.reason)
                assertEquals("SHEET_AVOID_8323", A.decide8136(c.copy(sheet8323 = mapOf("BREAKOUT_RUNNER" to A.SHEET_AVOID_8323))) { true }.reason)
            }
        } finally { GateOutcome8418.resetForTests8418() }
    }
}
