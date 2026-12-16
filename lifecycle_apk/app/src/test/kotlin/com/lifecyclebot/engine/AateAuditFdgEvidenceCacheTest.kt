package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AateAuditFdgEvidenceCacheTest {
    @Test fun sameGenerationAndMarkDoNotHideNewTapeOrAnAdmissionChange() {
        val defer = Decision8136(Terminal8136.DEFER_DATA, "MOVE_UNREAD", true, "BREAKOUT", Double.NaN, emptyList())
        val allow = defer.copy(terminal = Terminal8136.ADMIT, reason = "MINT_ECONOMICS", expectedNetPct = 14.0)
        val key = FinalDecisionGate::fdgEvidenceKey9550
        assertNotEquals(key(401, defer), key(402, defer))
        assertNotEquals(key(402, defer), key(402, allow))
        assertNotEquals(key(402, allow), key(402, allow.copy(chosenSetup = "PULLBACK")))
        assertNotEquals(key(402, allow), key(402, allow.copy(costPct = 6.0)))
        assertEquals(key(402, allow), key(402, allow.copy(trace = listOf("DIAGNOSTICS_ONLY"))))
        assertNotEquals(key(402, null), key(402, defer))
    }

    @Test fun evidenceRevisionIsCapturedBeforeAssessmentAndReadByVerdictLookup() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val stamp = s.indexOf("val fdgFeatureRevision9550 =")
        assertTrue(stamp >= 0 && stamp < s.indexOf("val candidateAdmission8136 = try"))
        assertTrue(s.substring(stamp).substringBefore("cachedFdgVerdict(fdgCacheKey, ts.mint, fdgFeatureRevision9550)?.let").contains(
            "sizingReceipt9320, fdgFeatureRevision9550, candidateAdmission8136"))
        val lookup = s.substringAfter("private fun cachedFdgVerdict(").substringBefore("private fun rememberFdgVerdict(")
        val reread = lookup.indexOf("FeatureRevision8283.revision8283(mint) != pinnedRevision9550")
        assertTrue(reread >= 0 && reread < lookup.indexOf("return e.verdict"))
    }
}
