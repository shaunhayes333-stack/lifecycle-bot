
package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate7650ExistingIntelligenceIntegrationTest {
    @Test fun specialistBridgeIsReadFromCacheNotReevaluated() {
        val a = File("src/main/kotlin/com/lifecyclebot/engine/ExistingIntelligenceContext7650.kt").readText()
        val s = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        assertTrue(a.contains("SpecialistBrainBridge7542.cachedSnapshot7650(mint)"))
        assertTrue(!a.contains("SpecialistBrainBridge7542.evaluate("))
        val start = s.indexOf("fun cachedSnapshot7650(")
        val end = s.indexOf("\n    }", start)
        assertTrue(start >= 0 && end > start)
        val reader = s.substring(start, end)
        assertTrue(reader.contains("val c=cache[mint]?:return null"))
        assertTrue(reader.contains("return if(completedCacheReadable9638(c.completedAtMs9638,nowMs))c.snapshot else null"))
        assertTrue("the cache reader invokes no evaluator", !reader.contains("evaluate("))
        assertTrue(SpecialistBrainBridge7542.completedCacheReadable9638(100L, 100L))
        assertTrue(!SpecialistBrainBridge7542.completedCacheReadable9638(101L, 100L))
        assertTrue(!SpecialistBrainBridge7542.completedCacheReadable9638(100L, Long.MAX_VALUE))
        assertTrue(!SpecialistBrainBridge7542.completedCacheReadable9638(0L, 100L))
    }

    @Test fun existingBrainsAndLearningStacksFeedPlanner() {
        val a = File("src/main/kotlin/com/lifecyclebot/engine/ExistingIntelligenceContext7650.kt").readText()
        listOf(
            "UltimateEdgeEngine.cached",
            "BrainConsensusBridge6329.consult",
            "StrategyHypothesisEngine.peekSizeBias",
            "AsyncStrategyLab.reviewedSizeBias",
            "CounterfactualReplayEngine.mctsExitPolicyHint",
        ).forEach { assertTrue(a.contains(it)) }
    }

    @Test fun treeConsumesExistingStackAsBoundedPrior() {
        val t = File("src/main/kotlin/com/lifecyclebot/engine/SuperPolicyTree7638.kt").readText()
        val o = File("src/main/kotlin/com/lifecyclebot/engine/truth/PredictiveEntryOracle6915.kt").readText()
        assertTrue(t.contains("existing: ExistingIntelligenceContext7650.Snapshot? = null"))
        assertTrue(t.contains("existing?.policyPrior(b.policy, world.latentState) ?: 0.0"))
        assertTrue(o.contains("ExistingIntelligenceContext7650.read("))
        assertTrue(o.contains("contributions += existing7650.contributionTag()"))
    }
}
