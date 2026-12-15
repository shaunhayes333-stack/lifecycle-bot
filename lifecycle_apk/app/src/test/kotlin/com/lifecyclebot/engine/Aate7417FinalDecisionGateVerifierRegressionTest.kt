package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate7417FinalDecisionGateVerifierRegressionTest {
    @Test fun preFanoutCacheLogicIsExtractedFromGiantEvaluateMethod() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        // The pre-fanout cache step and the in-FDG fanout governor call are gone;
        // evaluate() now does one cache lookup and the key/lookup logic stays in
        // helpers outside the giant evaluate method.
        val eval = s.substringAfter("fun evaluate(")
        assertTrue(eval.contains("cachedFdgVerdict(fdgCacheKey, ts.mint, fdgFeatureRevision9550)?.let { return it }"))
        assertFalse(eval.contains("fdgCacheLane7410"))
        assertFalse(eval.contains("fdgSide7410"))
        assertTrue(s.contains("internal fun fdgCacheKey("))
        assertTrue(s.contains("private fun cachedFdgVerdict(key: String, mint: String, pinnedRevision9550: Long): FinalDecision?"))
        assertTrue(s.indexOf("private fun cachedFdgVerdict(") < s.indexOf("fun evaluate("))
    }

    @Test fun evidenceAwareCacheKeepsThePinnedEvaluatorFrame() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val helper = s.substringAfter("private fun noteDegradedHelius9551(").substringBefore("private fun cachedFdgVerdict(")
        val evaluate = s.substringAfter("fun evaluate(")
        assertTrue(helper.contains("""mode == TradeMode.LIVE && !KeyValidator.isLive("helius")"""))
        assertTrue(helper.contains("""tags.add("helius_degraded_softshape")"""))
        assertTrue(helper.contains("helius_live_finality_degraded"))
        assertTrue(evaluate.contains("noteDegradedHelius9551(mode, ts, laneName, candidate, tags, checks)"))
        assertFalse(evaluate.contains("val fdgSide ="))
        assertTrue(evaluate.contains("sizingReceipt9320, fdgFeatureRevision9550, candidateAdmission8136"))
    }

}
