package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9179 — the audit's dead members are gone and the own-door rule is counted in the live-discipline line. */
class Aate9179AuditCleanupTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun deadMembersRemoved() {
        assertFalse("never read", src("engine/truth/CandidateAdmission8136.kt").contains("fun stdErr8136("))
        assertFalse("never read", src("engine/PreTradeHardGate.kt").contains("TOP10_HOLDER_FATAL_PCT"))
        val funnel = src("engine/truth/PocketFunnel9125.kt")
        // the declarations are gone (the 9177 doc still names them as removed)
        assertFalse(funnel.contains("internal fun inPocket9125(") || funnel.contains("const val V3_MIN_9125") || funnel.contains("const val PRED_MIN_9125"))
    }

    @Test fun theOwnDoorRuleIsCounted() {
        val d = src("engine/truth/LiveDiscipline8985.kt")
        assertTrue(d.contains("ownDoorOnly9177=\${ownDoor9177.get()}"))
        assertTrue(d.contains("fine.also { ownDoor9177.incrementAndGet() }"))
    }
}
