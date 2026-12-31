package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.StageTrail9806
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9806 (R267, R268, R269). */
class Aate9806StageAndGroupTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()

    @Test fun anUnreadStageWaitsUnlessALaunchPhaseIsRead() {
        assertTrue(LaneAuthority8577.stageRefuses9806("UNKNOWN", null))
        assertTrue(LaneAuthority8577.stageRefuses9806(null, "UNKNOWN"))
        assertFalse(LaneAuthority8577.stageRefuses9806("UNKNOWN", "PRE_IGNITION"))
        assertFalse(LaneAuthority8577.stageRefuses9806("BASE_START", null))
        val la = src("truth/LaneAuthority8577.kt")
        assertTrue("no advisory stands it aside", la.indexOf("if (highRefusal8582 == LIVE_STAGE_UNREAD_8711 && c.live) {") <
            la.indexOf("val certifiedHigh = PerCoinTruth9256.certified9325(highRefusal8582"))
        assertTrue(src("truth/PaperMirror8757.kt").contains("\"LIVE_STAGE_UNREAD_8711\","))
    }

    @Test fun theSellRowCarriesTheStageAtTheBuyTheHoldAndTheSell() {
        assertEquals(" stage9806{buy=BASE_START hold=EXPANDING(2x) sell=DUMPING setup=HIGHER_LOW_PULLBACK}",
            StageTrail9806.line9806("BASE_START", "HIGHER_LOW_PULLBACK", "EXPANDING", 2, "DUMPING"))
        assertEquals("a sell with no buy seen adds nothing", "", StageTrail9806.atSell("never-bought-9806"))
        assertTrue(src("CoinExit9452.kt").contains("StageTrail9806.hold(ts.mint, nowMs)"))
        assertTrue(src("truth/WinnerMemory9987.kt").contains("StageTrail9806.noteBuy(ts.mint, lane, setup, nowMs)"))
    }

    @Test fun aGroupsVerdictNeverRefusesALiveCoin() {
        assertTrue(com.lifecyclebot.engine.truth.PerCoinTruth9256.groupVerdict9727("LIVE_UNPROVEN_EDGE_8536"))
        assertTrue(src("truth/LiveEdgeGate7877.kt").contains("proof8536?.takeUnless { PerCoinTruth9256.groupVerdict9727(it) &&"))
    }

    @Test fun theGovernorAppliesBaselineWhateverThePooledRecordSays() {
        assertEquals(LiveEntrySafetyHold.GovernorState.BASELINE, LiveEntrySafetyHold.evaluateConfidenceGovernor())
        assertEquals(LiveEntrySafetyHold.GovernorState.BASELINE, LiveEntrySafetyHold.currentGovernorState())
        assertTrue(src("LiveEntrySafetyHold.kt").contains("wouldState9806 = requested\n        val state = GovernorState.BASELINE"))
    }
}
