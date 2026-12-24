package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.StrategyElection8243
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9727 — the lane election and the pre-gate question judge a coin on the score its own lane gave it. */
class Aate9727LaneScoreTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theLanesOwnScoreStandsWhenItClearsAndBeatsTheGenericOne() {
        assertEquals(80.0, CandidateAdmission8136.ownScore9727(80.0, -16.0, 15.0), 1e-9)   // JAAA, BLUECHIP
        assertEquals(40.0, CandidateAdmission8136.ownScore9727(20.0, 40.0, 15.0), 1e-9)
        assertEquals(30.0, CandidateAdmission8136.ownScore9727(30.0, Double.NaN, 15.0), 1e-9)
    }

    @Test fun aLaneScoreUnderTheBarDoesNotReplaceTheGenericOne() {
        assertEquals(-16.0, CandidateAdmission8136.ownScore9727(10.0, -16.0, 15.0), 1e-9)
    }

    @Test fun nothingIsGuessedWhenNoScoreWasRead() {
        assertTrue(CandidateAdmission8136.ownScore9727(Double.NaN, Double.NaN, 15.0).isNaN())
        assertTrue(CandidateAdmission8136.ownScore9727(10.0, Double.NaN, 15.0).isNaN())
        assertTrue(CandidateAdmission8136.ownScore9727(80.0, Double.NaN, Double.NaN).isNaN())
    }

    @Test fun aNativeAdmitNowRanksAheadOfAnUnjudgedLane() {
        val admit = StrategyElection8243.Verdict8243("EXPRESS", CandidateAdmission8136.Terminal8136.ADMIT, false, 12.0, "VOLUME_CONTINUATION", "NATIVE_QUALIFIED_ADMIT_8259")
        val none = StrategyElection8243.Verdict8243("MOONSHOT", CandidateAdmission8136.Terminal8136.REFUSE, false, Double.NaN, null, "NO_SUPPORTED_EDGE_8136")
        assertEquals("EXPRESS", StrategyElection8243.ownerOrder8243(mapOf("EXPRESS" to 40.0, "MOONSHOT" to 90.0), mapOf("EXPRESS" to admit, "MOONSHOT" to none)))
    }

    @Test fun everyCallerBeforeTheFinalGatePassesTheLaneScoreAndKeepsNoPrior() {
        assertTrue(src("engine/truth/StrategyElection8243.kt").contains("CandidateAdmission8136.assessOnLaneScore9727(ts, l, laneScore, nowMs, candidateVersion)"))
        val c = src("engine/LaneExecutionCoordinator.kt")
        assertTrue(c.contains("scores = qualifiedScores9727 + readyScores9727)"))
        assertTrue(c.contains("scores = q + ready)"))
        assertTrue(src("engine/BotService.kt").contains("assessOnLaneScore9727(it, lane, laneBase.entryScore)"))
        assertTrue(src("engine/truth/CandidateAdmission8136.kt").contains("genericScore = score, genericFloor = floor, keepsPrior9727 = false)"))
    }

    @Test fun noLaneRecordRaisesTheBarBeforeTheFinalGate() {
        val b = src("engine/BotService.kt")
        assertFalse(b.contains("scoreFloorDeltaFor6488"))
        assertFalse(b.contains("qualityWrRaise6044"))
        assertTrue(b.contains("entryFloorTunerVerdict7111.delta.coerceAtMost(0.0)"))
        assertTrue(src("engine/RegimeDetector.kt").contains("return if (regimeDelta > 0 && current().ownTightened7266) 0 else regimeDelta"))
    }
}
