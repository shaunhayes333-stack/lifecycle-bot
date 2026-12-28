package com.lifecyclebot.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.6748 — Trade-quality tuning batch part 2 (items #5, #6, #7
 * from the operator's 6746 diagnostic).
 *
 *   §5 CAUSAL_OWNER_ATTRIBUTION_REPAIR — when the AATE envelope is
 *      missing, fall back to LaneAttributionLedger6427 for the
 *      definitive owner-lane stamp and drive UnifiedPolicyHead
 *      bindDecisionFallback6713 so specialist learning still fires
 *      against the real owner.
 *   §6 EXIT_TUNER_RESOLVED_AUTHORITY — Neither pooled closed-loop state
 *      nor the retired summary-replay adapter may set serving TP/SL.
 *      The historical JUnit name is kept for the baseline inventory.
 *   §7 PER_CANDIDATE_LEARNING_COALESCE — a settled mint counts as
 *      exactly one hypothesis-engine sample; duplicate settlement
 *      events (recovery replay, terminal reconstruction) are deduped.
 */
class Aate6748CausalOwnerExitPolicyAndOutcomeDedupeTest {

    // ─── §5 CAUSAL_OWNER_ATTRIBUTION_REPAIR ─────────────────────────

    @Test
    fun `AateDecisionEnvelope onFinalized has ledger-fallback attribution`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/AateDecisionEnvelope6512.kt").readText()
        assertTrue(
            "onFinalized MUST consult LaneAttributionLedger6427 as fallback owner",
            src.contains("LaneAttributionLedger6427.getEntryLane(env.positionId)"),
        )
        assertTrue(
            "owner economics do not reconstruct a policy vector",
            !src.contains("UnifiedPolicyHead.bindDecisionFallback6713(") &&
                src.contains("action=owner_economics_only_no_policy_features"),
        )
        assertTrue(
            "onFinalized MUST emit a dedicated telemetry label so the fallback rate is observable",
            src.contains("CAUSAL_OWNER_ATTRIBUTION_LEDGER_FALLBACK_6747"),
        )
        // Ledger fallback MUST be guarded by env.lane match to prevent
        // cross-lane misattribution (the exact defect §5 is repairing).
        assertTrue(
            "ledger-fallback MUST require ledger lane == env.lane before binding",
            src.contains("ledgerLane6747.equals(env.lane, true)"),
        )
    }

    // ─── §6 EXIT_TUNER_RESOLVED_AUTHORITY ───────────────────────────

    @Test
    fun `LaneExitTuner resolves closed-loop OR replay bias, never both simultaneously`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/learning/LaneExitTuner.kt").readText()
        assertFalse("Summary replay must not re-enter the tuner", src.contains("replayBiasByLane"))
        val tuner = com.lifecyclebot.engine.learning.LaneExitTuner
        val saved = tuner.exportState()
        try {
            tuner.reset()
            val state = JSONObject()
            for (mode in listOf("LIVE", "PAPER")) {
                val window = JSONArray()
                repeat(12) { window.put(JSONObject().put("p", 20.0).put("k", 45.0).put("w", true).put("s", false)) }
                state.put("$mode|MOONSHOT",
                    JSONObject().put("v", 7835).put("tp", 1.23).put("sl", 0.85).put("life", 12).put("win", window))
            }
            tuner.importState(state.toString())
            val retained = JSONObject(tuner.exportState())
            for (mode in listOf("LIVE", "PAPER")) {
                val book = retained.getJSONObject("$mode|MOONSHOT")
                assertEquals(1.23, book.getDouble("tp"), 0.0)
                assertEquals(0.85, book.getDouble("sl"), 0.0)
                assertEquals(12, book.getJSONArray("win").length())
                LearningEnvironment7835.withMode(mode) {
                    for (lane in listOf("MOONSHOT", "EXPRESS", "CORE", "QUALITY")) {
                        assertEquals("$mode $lane", 1.0, tuner.getTpMult(lane), 0.0)
                        assertEquals("$mode $lane", 1.0, tuner.getSlMult(lane), 0.0)
                    }
                }
            }
        } finally {
            tuner.reset()
            tuner.importState(saved)
        }
    }

    // ─── §7 PER_CANDIDATE_LEARNING_COALESCE ─────────────────────────

    @Test
    fun `hypothesis engine settles each mint exactly once`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/StrategyHypothesisEngine.kt").readText()
        // V5.0.7428 — settlement is bound to the executed position, so the settle-once
        // guard is keyed by positionId (recordOutcomeForPosition7428), not by mint.
        assertTrue(
            "engine MUST define a per-position settle-once guard set",
            src.contains("settledPositions7428"),
        )
        assertTrue(
            "recordOutcomeForPosition7428 MUST short-circuit when the guard rejects a duplicate settle",
            src.contains("if (!settledPositions7428.add(positionId))"),
        )
        assertTrue(
            "duplicate-settle path MUST emit a dedicated dedup label",
            src.contains("HYPOTHESIS_POSITION_OUTCOME_DEDUPED_7428"),
        )
        assertTrue(
            "reset() MUST clear the guard so long-running sessions don't leak",
            src.contains("settledPositions7428.clear()"),
        )
    }
}
