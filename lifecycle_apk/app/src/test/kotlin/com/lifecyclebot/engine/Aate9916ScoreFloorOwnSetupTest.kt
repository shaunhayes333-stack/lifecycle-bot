package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9916 (R406) — the generic score floor is answered by the coin's own admission, then by its own fired setup at a
 * positive net at its sized cost, in every lane. No other coins' record clears it.
 */
class Aate9916ScoreFloorOwnSetupTest {
    private val helper = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        .substringAfter("private fun playbookClearsFloor7937(").substringBefore("private fun floorNo9455(")

    @Test fun noOtherCoinsRecordClearsTheFloor() {
        for (pooled in listOf("ladderProven7932(", "laneProvenPositive7941(", "laneStatFor7737(", "nativeRetiredFor8112(",
                "asideAt9256(\"CANONICAL_V3_SCORE_FLOOR_7243\"", "playbookEdge8535(")) assertFalse(pooled, helper.contains(pooled))
        assertTrue(helper.contains("floorFromAdmission8136(ts, lane, waitFloor, candidateVersion, candidateAdmission)?.let { return it }"))
        // the last line of the helper: nothing after the coin's own setup can let it through
        assertTrue(helper.contains("return fdgOwnSetupClears(candidateAdmission).also { if (!it) floorNo9455(ts, lane, candidateAdmission) }\n    }\n"))
    }

    @Test fun theCoinsOwnSetupAtAPositiveSizedNetClearsItInAnyLane() {
        val own = Decision8136(Terminal8136.ADMIT, "TOKEN", true, "BREAKOUT_HOLD", 12.0, emptyList(), tokenNetAtSizedCost9553 = 2.0)
        assertTrue(fdgOwnSetupClears(own))
        // Claudius (35SDi6, +581 %, 31 Dec reports): admitted on the generic prior with no setup of its own; still held
        assertFalse(fdgOwnSetupClears(own.copy(chosenSetup = null)))
        assertFalse(fdgOwnSetupClears(own.copy(tokenNetAtSizedCost9553 = -0.5)))
        assertFalse(fdgOwnSetupClears(null))
    }
}
