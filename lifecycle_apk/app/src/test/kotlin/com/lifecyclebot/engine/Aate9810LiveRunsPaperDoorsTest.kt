package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9810 (R271) — live binds no door whose subject is a group's record, as paper binds none; the coin's own reads still refuse. */
class Aate9810LiveRunsPaperDoorsTest {
    private fun src(name: String) = File("src/main/kotlin/com/lifecyclebot/engine/truth/$name").readText()

    @Test fun theLiveOnlyStageAndOpinionDoorsAreGroupVerdicts() {
        for (d in listOf(CandidateAdmission8136.LIVE_INTO_HIGH_UNPROVEN_8545, CandidateAdmission8136.LIVE_LAUNCH_UNPROVEN_8559,
                CandidateAdmission8136.LIVE_NATIVE_OPINION_UNPROVEN_8536, "PLAYBOOK_SETUP_EXPECTED_NEGATIVE_7948_MOONSHOT_BASE",
                "PLAYBOOK_NO_TRIGGER_PROVEN_LOSING_7907", "STAGE_PROVEN_LOSING_7928_MOONSHOT"))
            assertTrue(d, PerCoinTruth9256.groupVerdict9727(d))
    }

    @Test fun theAdmissionAndTheEdgeGateBothStandThemAside() {
        assertTrue(src("CandidateAdmission8136.kt").contains("val perCoin = protected && (certified || !ownNative) && !PerCoinTruth9256.groupVerdict9727(d)"))
        assertTrue(src("LiveEdgeGate7877.kt").contains("if (PerCoinTruth9256.groupVerdict9727(prior)) continue"))
    }

    @Test fun theCoinsOwnReadsStillRefuse() {
        val la = src("LaneAuthority8577.kt")
        assertTrue("stage unread (R267)", la.contains("if (highRefusal8582 == LIVE_STAGE_UNREAD_8711 && c.live)"))
        // V5.0.9952 (R954): at its high a buy waits for a buyer in its wave (R265 as 9952 keeps it) and for the coin's own pace (R311)
        val chart = src("ChartDirection9607.kt")
        assertTrue("at its high (R265)", chart.contains("reason.startsWith(NO_BUYERS_REASON_9735) && !bought -> reason"))
        assertTrue("thin at its high (R311)", chart.contains("reason == THIN_AT_TOP_REASON_9852 -> reason"))
    }
}
