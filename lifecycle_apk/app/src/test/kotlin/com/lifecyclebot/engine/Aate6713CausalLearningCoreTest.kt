package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate6713CausalLearningCoreTest {
    @Test fun `canonical terminal owns finalize and learner mutation owns learn`() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/truth/FinalizedBusConsumerBridge6465.kt").readText()
        assertTrue(b.contains("latestUnfinalizedOpenKey6713"))
        assertTrue(b.contains("Stage.FINALIZE"))
        assertTrue(b.contains("latestFinalizedUnlearnedKey6713"))
        assertTrue(b.contains("if (learned6713)"))
        assertTrue(b.contains("Stage.LEARN"))
    }

    @Test fun `missing causal entry snapshot cannot be falsely acked`() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/EntryStrategySnapshot6450.kt").readText()
        val fn = s.substringAfter("fun record(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean")
            .substringBefore("private fun med")
        // V5.0.7164 added miss-kind diagnostics inside the same ?: run { } block.
        val miss = fn.substringAfter("CAUSAL_ENTRY_SNAPSHOT_MISSING_6568").substringBefore("val row = Row(")
        assertTrue(miss.contains("return false"))
        assertFalse(miss.contains("return true"))
    }

    private fun executable(s: String): String =
        s.replace(Regex("(?s)/\\*.*?\\*/"), "").lineSequence().map { it.substringBefore("//") }.joinToString("\n")

    private fun exactTerminalContract(fabric: String, challenger: String, bridge: String): Boolean {
        val fn = executable(fabric).substringAfter("fun onFinalized(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean")
            .substringBefore("private fun emitPolicy")
        val release = fn.indexOf("UnifiedPolicyHead.releasePosition7809(env.positionId)")
        val latch = fn.indexOf("rewardedPositions.add(env.positionId)")
        val feedback = fn.indexOf("CausalFeedbackAuthority6715.markLearned(env.positionId)")
        val learn = executable(challenger)
        val commit = learn.indexOf("LearningPersistence.commitOnce8090(receipt,mapOf(key to next.encode()))")
        val update = learn.indexOf("next.update(lane,vector,env.realizedReturnPct")
        val ack = learn.indexOf("Receipt(Delivery.APPLIED)")
        val dispatch = executable(bridge)
        val receive = dispatch.substringAfter("private fun deliverToExactPolicy9866(").substringBefore("private fun deliverToCortexOutcome7885")
        return release >= 0 && latch > release && feedback > latch &&
            fn.contains("AATE_POLICY_REWARD_SOFT_MISS_6717") && !fn.contains("UnifiedPolicyHead.recordOutcome6681(") &&
            update >= 0 && commit > update && ack > commit &&
            learn.contains("if(LearningPersistence.receiptCommitted8818(receipt)) return Receipt(Delivery.DUPLICATE)") &&
            learn.contains("val receipt=\"UNIFIED_POLICY_EXACT_RECEIPT_9866|\${env.tradeId}\"") &&
            dispatch.contains("ExactPolicyChallenger9866.CONSUMER -> deliverToExactPolicy9866(env)") &&
            receive.contains("Delivery.DUPLICATE -> true") && receive.contains("Delivery.RETRY -> false")
    }

    @Test fun `exact policy mutation is independently durable and causal reward release is idempotent`() {
        val fabric = File("src/main/kotlin/com/lifecyclebot/engine/truth/AateDecisionEnvelope6512.kt").readText()
        val challenger = File("src/main/kotlin/com/lifecyclebot/engine/ExactPolicyChallenger9866.kt").readText()
        val bridge = File("src/main/kotlin/com/lifecyclebot/engine/truth/FinalizedBusConsumerBridge6465.kt").readText()
        assertTrue(exactTerminalContract(fabric, challenger, bridge))
        // Negative controls: a removed original-release, skipped commit, or retry treated
        // as ACK would each invalidate this source contract.
        assertFalse(exactTerminalContract(fabric.replace("UnifiedPolicyHead.releasePosition7809(env.positionId)", ""), challenger, bridge))
        assertFalse(exactTerminalContract(fabric, challenger.replace("LearningPersistence.commitOnce8090(receipt,mapOf(key to next.encode()))", "unsafeWrite()"), bridge))
        assertFalse(exactTerminalContract(fabric, challenger, bridge.replace("Delivery.RETRY -> false", "Delivery.RETRY -> true")))
    }

    @Test fun `only the original pre-entry policy vector is eligible for terminal learning`() {
        val fabric = executable(File("src/main/kotlin/com/lifecyclebot/engine/truth/AateDecisionEnvelope6512.kt").readText())
        val gate = executable(File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText())
        val credit = executable(File("src/main/kotlin/com/lifecyclebot/engine/ForecastEntryCredit9553.kt").readText())
        val challenger = executable(File("src/main/kotlin/com/lifecyclebot/engine/ExactPolicyChallenger9866.kt").readText())
        val uph = File("src/main/kotlin/com/lifecyclebot/engine/UnifiedPolicyHead.kt").readText()
        assertFalse(fabric.contains("bindDecisionFallback6713("))
        assertFalse(fabric.contains("UnifiedPolicyHead.recordOutcome6681("))
        assertTrue(gate.contains("credit.copy(policySignals9866 = policyVector9866)"))
        assertTrue(credit.contains("bound.matches(env.positionId, env.mint, env.lane, env.mode, snap.candidateVersion8090, env.atMs)"))
        assertTrue(challenger.contains("val stamp=ForecastEntryCredit9553.fromTerminal(env)"))
        assertTrue(challenger.contains("val vector=stamp?.policySignals9866"))
        assertTrue(challenger.contains("if(vector==null)"))
        assertTrue(challenger.contains("EXACT_POLICY_ORIGINAL_VECTOR_UNAVAILABLE_9866"))
        assertFalse(uph.contains("source=POST_HOC_MARKET"))
    }

    // Preserve the baseline identities. The exact learner now owns its own durable latch.
    @Test fun `policy rewarded latch occurs after exact owner mutation`() {
        `exact policy mutation is independently durable and causal reward release is idempotent`()
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val policy = executable(root.resolve("ExactPolicyChallenger9866.kt").readText())
        val mutation = policy.indexOf("if(!next.update(lane,vector,env.realizedReturnPct")
        val commit = policy.indexOf("return when(LearningPersistence.commitOnce8090(receipt,mapOf(key to next.encode())))")
        assertTrue(mutation >= 0 && commit > mutation)
        val branches = policy.substring(commit)
        assertTrue(branches.substringAfter("Commit8090.COMMITTED -> {").substringBefore("Commit8090.ALREADY_COMMITTED").contains("Receipt(Delivery.APPLIED)"))
        assertEquals(1, branches.split("Receipt(Delivery.APPLIED)").size - 1)
        assertTrue(branches.contains("Commit8090.ALREADY_COMMITTED -> Receipt(Delivery.DUPLICATE)"))
        assertTrue(branches.contains("Commit8090.RETRY -> Receipt(Delivery.RETRY)"))
        val fabric = executable(root.resolve("truth/AateDecisionEnvelope6512.kt").readText()).substringAfter("fun onFinalized(")
        val latch = fabric.indexOf("rewardedPositions.add(env.positionId)")
        assertTrue(fabric.indexOf("UnifiedPolicyHead.releasePosition7809(env.positionId)") in 0 until latch)
        assertTrue(fabric.indexOf("CausalFeedbackAuthority6715.markLearned(env.positionId)") > latch)
        assertTrue(fabric.contains("AATE_POLICY_REWARD_SOFT_MISS_6717"))
    }

    @Test fun `sealed AATE decision is only fallback source for missing policy observation`() {
        `only the original pre-entry policy vector is eligible for terminal learning`()
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val legacy = executable(root.resolve("UnifiedPolicyHead.kt").readText())
        assertTrue(legacy.contains("fun bindDecisionFallback6713("))
        assertTrue(legacy.substringAfter("fun bindDecisionFallback6713(").contains("source=SEALED_AATE_DECISION"))
        assertFalse(legacy.contains("source=POST_HOC_MARKET"))
        // The current exact learner is stricter. Even the sealed legacy approximation cannot replace its vector.
        val exact = executable(root.resolve("ExactPolicyChallenger9866.kt").readText())
        assertFalse(exact.contains("bindDecisionFallback6713("))
        val missing = exact.substringAfter("if(vector==null) {").substringBefore("if(!LearningPersistence.ready()")
        assertTrue(missing.contains("EntryStrategySnapshot6450.snapshot(env.positionId)==null"))
        assertTrue(missing.contains("return Receipt(Delivery.RETRY)"))
        assertTrue(missing.contains("return Receipt(Delivery.EXCLUDED,\"EXACT_POLICY_ORIGINAL_VECTOR_UNAVAILABLE_9866\")"))
        assertFalse(missing.contains("next.update("))
    }
}
