package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.EdgeModel8537
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.PerTokenRank9144
import org.junit.Assert.*
import org.junit.Test

/** Exercises production admission composition; no hypothetical profit is used to supply a missing entry fact. */
class Aate9302NativeAdmissionTest {
    private fun candidate() = Admission.Candidate8136(
        mint = "FirstEntry9302", lane = "EXPRESS", selectedSetup = "VOLUME_IGNITION_SCALP", live = true,
        nativeQualified8213 = true, nativeSetup8213 = "VOLUME_IGNITION_SCALP", genericScore = 65.0, genericFloor = 40.0,
        priceAgeMs = 500L, expectedGrossPct = 21.0, costPct = 6.0, costSizeSol = 0.031)

    private fun admit(trace: List<String> = listOf("nativeRecord9302 setup=VOLUME_IGNITION_SCALP modelCall=NONE")) =
        Admission.Decision8136(Admission.Terminal8136.ADMIT, "NATIVE_QUALIFIED_ADMIT_8259", false,
            "VOLUME_IGNITION_SCALP", 15.0, trace, costPct = 6.0, costSizeSol = 0.031)

    @Test fun firstEntryCanCarryItsCurrentNativeWitnessWithoutAnEarlierWinOrModel() {
        val c = candidate()
        assertNull(c.edge8537)
        assertTrue(Admission.nativeRecordFacts9302(c, true, false))
        assertTrue(LaneAuthority8577.entryRecordAdvisory9302(c, admit(), "LIVE_STAGE_LOSES_8626", true))
        assertTrue(PerTokenRank9144.passesAtGate9144("SETUP_RECORD_LOSING_8136", admit()))
        val advisoryLoss = c.copy(edge8537 = EdgeModel8537.Verdict(-12.0, false, "fixture", 500L, 50, -2.0, 1.0, -3.0))
        assertEquals(EdgeModel8537.Call.NONE, EdgeModel8537.callOf(advisoryLoss.edge8537))
        assertTrue(Admission.nativeRecordFacts9302(advisoryLoss, true, false))
        assertFalse("earned negative retains authority", Admission.nativeRecordFacts9302(advisoryLoss, true, true))
    }

    @Test fun nativeWitnessDoesNotInventPriceEconomicsSellabilityOrASignal() {
        val c = candidate()
        val absent = listOf(c.copy(priceAgeMs = Long.MAX_VALUE), c.copy(costPct = Double.NaN),
            c.copy(costPct = 0.0), c.copy(expectedGrossPct = 4.29, costPct = 7.01),
            c.copy(safetyRefusal = "LP_PENDING"), c.copy(structuralRisk = "RUG_PRONE"),
            c.copy(nativeQualified8213 = false), c.copy(nativeSetup8213 = "NONE"),
            c.copy(selectedSetup = "OTHER_SETUP"),
            c.copy(missingInputs = listOf("sellability:UNKNOWN")), c.copy(missingInputs = listOf("price:UNKNOWN")),
            c.copy(missingInputs = listOf("liquidity:UNKNOWN")), c.copy(entryWait8506 = "NO_RECLAIM"))
        for (bad in absent) assertFalse(bad.toString(), Admission.nativeRecordFacts9302(bad, true, false))
        assertFalse(Admission.nativeRecordFacts9302(c, false, false))
    }

    @Test fun newWitnessCannotTurnARefusalIntoAnAdmissionOrChangeSetup() {
        val c = candidate()
        assertFalse(LaneAuthority8577.entryRecordAdvisory9302(c, admit().copy(terminal = Admission.Terminal8136.REFUSE), "LIVE_STAGE_LOSES_8626", true))
        assertFalse(LaneAuthority8577.entryRecordAdvisory9302(c, admit().copy(chosenSetup = "OTHER_SETUP"), "LIVE_STAGE_LOSES_8626", true))
        assertFalse(LaneAuthority8577.entryRecordAdvisory9302(c, admit(), "LIVE_STAGE_LOSES_8626", false))
        assertFalse(LaneAuthority8577.entryRecordAdvisory9302(c.copy(live = false), admit(), "LIVE_STAGE_LOSES_8626", true))
    }

    @Test fun newNativeRouteNeverWaivesActualMoneySafetyOrLiveDisciplineRefusals() {
        val c = candidate()
        // superseded by V5.0.9461 — MEME_BUYS_THE_HIGH_8582 is a learned entry-timing door (PerCoinTruth9256.FLUID_TIMING_9461),
        // graded per coin under the target exit like every other record door; it is no longer in the never-waived list.
        assertTrue(LaneAuthority8577.entryRecordAdvisory9302(c, admit(), "MEME_BUYS_THE_HIGH_8582", true))
        for (hard in listOf("SAFETY_REFUSED_8136", "EXECUTION_ECONOMICS_8136",
            "LP_OWNERSHIP_PROOF_PENDING_8522", "DATA_INCOMPLETE_DEFER_8136", "LIVE_DOOR_PROVEN_LOSING_8985",
            "LANE_REALISED_LOSING_PROBE_OCCUPIED_8424", "EDGE_MODEL_NEGATIVE_8537", "BIG_LOSER_8130")) {
            assertFalse(hard, PerTokenRank9144.passesAtGate9144(hard, admit()))
            assertFalse(hard, LaneAuthority8577.entryRecordAdvisory9302(c, admit(), hard, true))
        }
        assertFalse(PerTokenRank9144.passesAtGate9144("SETUP_RECORD_LOSING_8136", admit().copy(terminal = Admission.Terminal8136.REFUSE)))
    }

    @Test fun existingPositiveForecastGradesRetainTheirEstablishedRoute() {
        for (grade in listOf("NATIVE_READY", "CONFIRMED_LIVE_WIN", "PRIOR_LIVE_LOSS")) {
            val d = admit(listOf("coinGrade9286 grade=$grade setup=VOLUME_IGNITION_SCALP"))
            assertTrue(grade, PerTokenRank9144.passesAtGate9144("SETUP_RECORD_LOSING_8136", d))
            assertTrue(grade, PerTokenRank9144.passesAtGate9144("LIVE_DOOR_PROVEN_LOSING_8985", d))
            assertFalse(grade, PerTokenRank9144.passesAtGate9144("SAFETY_REFUSED_8136", d))
        }
        for (grade in listOf("FORECAST_UNKNOWN", "NO_FORECAST_EDGE", "NATIVE_WAIT"))
            assertFalse(grade, PerTokenRank9144.passesAtGate9144("LIVE_DOOR_PROVEN_LOSING_8985",
                admit(listOf("coinGrade9286 grade=$grade setup=VOLUME_IGNITION_SCALP", "nativeRecord9302 setup=VOLUME_IGNITION_SCALP"))))
    }

    @Test fun actualGradeProducerPreservesOtherDesksWithoutAddingAV3Requirement() {
        val at = System.currentTimeMillis()
        for (lane in listOf("CASHGEN", "QUALITY", "BLUECHIP", "DIP_HUNTER", "TREASURY", "CYCLIC")) {
            val mint = "NativeGrade9302_$lane"
            val c = candidate().copy(mint = mint, lane = lane,
                edge8537 = EdgeModel8537.Verdict(12.0, false, "fixture", 500L, 50, 1.0, 1.0, 0.0))
            val ts = com.lifecyclebot.data.TokenState(mint = mint)
            val graded = PerTokenRank9144.gate9144(ts, c, admit(emptyList()), at)
            assertTrue(lane + graded.compact, PerTokenRank9144.nativeRead9286(graded.trace))
            assertTrue(lane, PerTokenRank9144.passesAtGate9144("SETUP_RECORD_LOSING_8136", graded))
            assertFalse("no fabricated new stack witness for $lane", graded.trace.any { it.startsWith("nativeRecord9302 ") })
        }
        val mint = "NativeGrade9302_EXPRESS_NO_STACK"
        val missingStack = candidate().copy(mint = mint,
            edge8537 = EdgeModel8537.Verdict(12.0, false, "fixture", 500L, 50, 1.0, 1.0, 0.0))
        assertFalse(PerTokenRank9144.nativeRead9286(PerTokenRank9144.gate9144(
            com.lifecyclebot.data.TokenState(mint = mint), missingStack, admit(emptyList()), at).trace))
    }
}
