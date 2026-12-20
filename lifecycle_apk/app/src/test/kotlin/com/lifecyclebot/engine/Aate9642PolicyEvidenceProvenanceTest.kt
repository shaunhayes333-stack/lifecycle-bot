package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AateBrainContribution6512
import com.lifecyclebot.engine.truth.AatePolicyEvidence9642
import com.lifecyclebot.engine.truth.AateStrategyContext6512
import com.lifecyclebot.engine.truth.PolicySynthesizer6512
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9642PolicyEvidenceProvenanceTest {
    private fun source(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test fun uncalibrated_desks_can_only_preserve_or_reduce_resolved_size() {
        assertEquals(1.0, AatePolicyEvidence9642.nonUpliftingDeskSizeMultiplier(emptyList()), 0.0)
        assertEquals(1.0, AatePolicyEvidence9642.nonUpliftingDeskSizeMultiplier(listOf(
            AateBrainContribution6512("desk-zero", "MEME_SPECIALIST_DESK", 0.0, 0.0, sizeMultiplier = 0.1),
        )), 0.0)
        val uplift = listOf(
            AateBrainContribution6512("desk-a", "MEME_SPECIALIST_DESK", 1.0, 0.0, sizeMultiplier = 1.25),
            AateBrainContribution6512("desk-b", "MEME_SPECIALIST_DESK", 0.5, 0.0, sizeMultiplier = 1.10),
        )
        assertEquals(1.0, AatePolicyEvidence9642.nonUpliftingDeskSizeMultiplier(uplift), 0.0)
        val conservative = listOf(
            AateBrainContribution6512("desk-a", "MEME_SPECIALIST_DESK", 1.0, 0.0, sizeMultiplier = 0.70),
            AateBrainContribution6512("desk-b", "MEME_SPECIALIST_DESK", 1.0, 0.0, sizeMultiplier = 0.90),
        )
        assertEquals(0.80, AatePolicyEvidence9642.nonUpliftingDeskSizeMultiplier(conservative), 1e-9)
    }

    @Test fun absent_calibrated_outcomes_remain_absent_and_effect_is_neutral() {
        val contribution = AateBrainContribution6512(
            "MemeDesk:MOONSHOT:IGNITION", "MEME_SPECIALIST_DESK", 0.9, 0.0,
            pWin = null, expectedPnlPct = null, moonshotP = null, sizeMultiplier = 1.20,
        )
        val envelope = PolicySynthesizer6512.synthesize(
            AateStrategyContext6512("mint:1", 1L, "PAPER", "mint", "TEST", 1L, "MOONSHOT", "TEST", "NORMAL"),
            "BUY", 80.0, 80.0, 0.05, 0.05, "IGNITION", emptyList(), listOf(contribution), "TEST",
        )
        assertNull(envelope.pWin)
        assertNull(envelope.expectedPnlPct)
        assertNull(envelope.moonshotP)
        assertEquals(0.0, envelope.contributors.single().effect, 0.0)
    }

    @Test fun production_does_not_turn_conviction_or_fdg_boolean_into_probability() {
        val fdg = source("engine/FinalDecisionGate.kt")
        val open = source("engine/ExecutableOpenGate.kt")
        val desk = fdg.substringAfter("val specialistDeskContributions6512")
            .substringBefore("val cooperativeDeskSizeMult6599")
        assertTrue(desk.contains("effect = 0.0") && desk.contains("pWin = null") && desk.contains("moonshotP = null"))
        assertFalse(desk.contains("pWin = (h.conviction"))
        val fallback = open.substringBefore("learningState = \"FDG_FALLBACK_ENVELOPE\"").takeLast(1_500)
        assertTrue(open.contains("AATE_UNCALIBRATED_FDG_BOOLEAN_SUPPRESSED_9642"))
        assertFalse(open.contains("pWin = if (winner.fdgCan == true) 0.65 else 0.35"))
        assertTrue(fallback.contains("effect = 0.0") && fallback.contains("pWin = null"))
    }

    @Test fun late_hydration_cannot_launch_expedited_work_outside_original_strict_clock() {
        val bot = source("engine/BotService.kt")
        val clock = source("engine/truth/HeardClock9075.kt")
        val handoff = bot.substringAfter("fun handoffEntryHydration9641")
            .substringBefore("scope.launch(entryHydrationDispatcher8418")
        assertTrue(clock.contains("fun strictBudgetRemaining9642"))
        assertTrue(clock.contains("return TARGET_MS_9508 -"))
        assertTrue(handoff.contains("strictBudgetRemaining9642 == null"))
        assertTrue(handoff.contains("strictBudgetRemaining9642 <= 0L"))
        assertTrue(handoff.contains("noteStrictDeadlinePassed9642"))
        assertTrue(handoff.contains("fastLaneEvaluate7277"))
    }

    @Test fun hot_exit_snapshot_copies_only_canonical_inventory_keys() {
        val bot = source("engine/BotService.kt")
        val snapshot = bot.substringAfter("private fun canonicalExitTokenSnapshot6512")
            .substringBefore("private fun sweepUniversalExits")
        assertFalse(snapshot.contains("status.tokens.values.associateBy"))
        assertTrue(snapshot.contains("HashMap<String, com.lifecyclebot.data.TokenState>(canonical.size)"))
        assertTrue(snapshot.contains("status.tokens[cp.mint]"))
    }
}
