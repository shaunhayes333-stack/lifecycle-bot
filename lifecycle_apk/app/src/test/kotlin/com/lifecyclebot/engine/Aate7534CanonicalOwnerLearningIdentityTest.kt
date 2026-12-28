package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate7534CanonicalOwnerLearningIdentityTest {
    @Test fun entry_time_learning_uses_canonical_execution_owner() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val block = s.substringAfter("private fun applyLearnedSizing(").substringBefore("    fun evaluate(")
        assertTrue(s.contains("applyLearnedSizing(finalSize, ts, candidate, canonicalPrimaryLane6658,"))
        assertTrue(block.contains("val learningOwnerLane7534 = canonicalPrimaryLane6658"))
        assertFalse(block.contains("mpLane"))
        assertTrue(block.contains("AutonomousMetaPolicy.conviction(learningOwnerLane7534"))
        assertTrue(block.contains("ForecastEntryCredit9553.Stamp(ts.mint, learningOwnerLane7534, mode.name, candidateVersion7623"))
        assertFalse(block.contains("AutonomousMetaPolicy.stampDecision("))
        assertFalse(block.contains("ForwardOutcomeModel.stamp("))
        assertTrue(block.contains("credit.copy(policySignals9866 = policyVector9866)"))
        assertTrue(block.contains("UnifiedPolicyHead.observeActualInputs9866(uphSignals)"))
        assertFalse(block.contains("UnifiedPolicyHead.stamp("))
        assertTrue(Regex("StrategyHypothesisEngine\\.getSizeBias\\(\\s*learningOwnerLane7534").containsMatchIn(block))
        assertTrue(block.contains("AgenticStyleRouter.decide(ts, cls7430, learningOwnerLane7534)"))
    }

    @Test fun aate_envelope_primary_strategy_is_canonical_owner() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val ctx = s.substringAfter("val context6512 = com.lifecyclebot.engine.truth.AateStrategyContext6512(")
            .substringBefore("com.lifecyclebot.engine.truth.AateDecisionFabric6512.record")
        assertTrue(ctx.contains("primaryStrategy = canonicalPrimaryLane6658"))
        assertFalse(ctx.contains("primaryStrategy = laneName"))
    }
}
