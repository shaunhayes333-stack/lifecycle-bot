package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136 as Admission
import com.lifecyclebot.engine.truth.LaneAuthority8577 as Authority
import org.junit.Assert.*
import org.junit.Test

/** Runs the downstream role caller after a native witness was composed, rather than testing a trace predicate alone. */
class Aate9302RoleContinuityTest {
    private val setup = "VOLUME_IGNITION_SCALP"
    private fun candidate() = Admission.Candidate8136(
        mint = "RoleContinuity9302", lane = "EXPRESS", selectedSetup = setup, live = true,
        nativeQualified8213 = true, nativeSetup8213 = setup, genericScore = 65.0, genericFloor = 40.0,
        priceAgeMs = 500L, expectedGrossPct = 21.0, costPct = 6.0, costSizeSol = 0.031)

    private fun admitted(reason: String? = "SETUP_RECORD_LOSING_8136", grade: String = "FORECAST_UNKNOWN",
                         witness: Boolean = true): Admission.Decision8136 {
        val role = if (reason == null) "grossFromRoleStage9223 stage=BASE gross=21.0"
            else "${Authority.ROLE_TRACE_9221} advisory=$reason"
        val trace = listOf(role, "coinGrade9286 grade=$grade setup=$setup") +
            if (witness) listOf("nativeRecord9302 setup=$setup modelCall=NONE") else emptyList()
        return Admission.Decision8136(Admission.Terminal8136.ADMIT, "NATIVE_QUALIFIED_ADMIT_8259", false,
            setup, 15.0, trace, costPct = 6.0, costSizeSol = 0.031)
    }

    @Test fun firstEntryNativeWitnessSurvivesTheActualDownstreamRoleCheck() {
        for (grade in listOf("FORECAST_UNKNOWN", "NO_FORECAST_EDGE")) {
            val before = admitted(grade = grade)
            assertTrue("the rank itself remains unknown", Authority.averageCarriedWithoutRank9225(before.trace))
            val after = Authority.rolePerCoin9225(candidate(), before)
            assertTrue(grade, after.admitted)
            assertEquals(before.chosenSetup, after.chosenSetup)
            assertEquals(before.expectedNetPct, after.expectedNetPct, 0.0)
            assertEquals(before.costPct, after.costPct, 0.0)
            assertTrue(after.trace.any { it.startsWith("nativeRecord9302 roleRecord=SETUP_RECORD_LOSING_8136") })
        }
        assertTrue(Authority.rolePerCoin9225(candidate(), admitted(reason = null)).admitted)
    }

    @Test fun roleStillRefusesWithoutThisSetupWitness() {
        assertFalse(Authority.rolePerCoin9225(candidate(), admitted(witness = false)).admitted)
        assertFalse(Authority.rolePerCoin9225(candidate(), admitted().copy(chosenSetup = "OTHER_SETUP")).admitted)
        val refused = admitted().copy(terminal = Admission.Terminal8136.REFUSE, reason = "SAFETY_REFUSED_8136")
        assertEquals(refused, Authority.rolePerCoin9225(candidate(), refused))
    }

    @Test fun newWitnessDoesNotRestoreAnActualMoneySafetyOrModelRefusal() {
        for (hard in listOf("EXECUTION_ECONOMICS_8136", "SAFETY_REFUSED_8136", "LP_OWNERSHIP_PROOF_PENDING_8522",
            "EDGE_MODEL_NEGATIVE_8537", "LIVE_DOOR_PROVEN_LOSING_8985", "LANE_REALISED_LOSING_PROBE_OCCUPIED_8424")) {
            val result = Authority.rolePerCoin9225(candidate(), admitted(reason = hard))
            assertFalse(hard, result.admitted)
            assertEquals(hard, result.reason)
        }
    }

    @Test fun establishedPositiveGradeKeepsItsRoleContinuity() {
        for (grade in listOf("NATIVE_READY", "CONFIRMED_LIVE_WIN", "PRIOR_LIVE_LOSS")) {
            val before = admitted(grade = grade, witness = false)
            assertEquals(before, Authority.rolePerCoin9225(candidate(), before))
        }
    }
}
