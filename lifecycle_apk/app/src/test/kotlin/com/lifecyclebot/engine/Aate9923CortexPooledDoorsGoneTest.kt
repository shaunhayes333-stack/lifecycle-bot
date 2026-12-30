package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9923 (R609) — owner, 31 Dec 2026: "the Cortex is garbage". Every say the Cortex still had read a lane's pooled
 * STRONG record, never the coin, and none of them fired on 5.0.9902. They are gone from the Cortex and its callers.
 */
class Aate9923CortexPooledDoorsGoneTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theCortexKeepsNoPooledDoor() {
        val cx = src("engine/cortex/Cortex7885.kt")
        for (gone in listOf("fun overrulesEdgeRefusal(", "fun fullAuthorityOverrules8078(", "fun strongCohortEvidence8200(",
                "fun paperChoice(", "fun softBlock(", "fun enrichmentWorth(", "fun convictionMult(", "fun cortexStake7893("))
            assertFalse(gone, cx.contains(gone))
        // the background read the rebuild is graded against stays
        assertTrue(cx.contains("fun entryRefusal("))
    }

    @Test fun noCallerAsksForThem() {
        for (f in listOf("engine/truth/LiveEdgeGate7877.kt", "engine/BotService.kt", "engine/FinalDecisionGate.kt",
                "engine/truth/CandidateAdmission8136.kt", "engine/truth/RunnerAdmission8180.kt", "engine/TokenSafetyChecker.kt",
                "engine/truth/TraderSizingBridge6444.kt")) {
            val s = src(f)
            for (call in listOf("overrulesEdgeRefusal", "fullAuthorityOverrules8078", "strongCohortEvidence8200", "cortexStrong8200",
                    "Cortex7885.paperChoice", "enrichmentWorth", "Cortex7885.convictionMult"))
                assertFalse("$f still names $call", s.contains(call))
        }
    }

    @Test fun theFirstBlockScanWaitsOnlyForTheCoinsOwnTape() {
        val safety = src("engine/TokenSafetyChecker.kt")
        assertTrue(safety.contains("val bundle7763 = try { BundleDetector.cachedFresh7763(mint) } catch (_: Throwable) { null }"))
        assertTrue(safety.contains("if (bundle7763 == null && ageMinutes <= BundleDetector.LAUNCH_VISIBLE_MINUTES_7881 && hard.isEmpty()) {"))
        assertTrue(src("engine/BundleDetector.kt").contains("return paid?.takeIf { it.bundleRisk != BundleRisk.UNKNOWN } ?: tape9826(mint) ?: paid"))
    }
}
