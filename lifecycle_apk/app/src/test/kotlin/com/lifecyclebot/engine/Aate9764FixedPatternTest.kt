package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.FdgGate8365
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9764 — the names a refusal is filed under are the same text as before, without compiling a pattern each time. */
class Aate9764FixedPatternTest {
    private fun oldGate(reason: String): String {
        val r = reason.uppercase().trim()
        val body = if (r.startsWith("CANDIDATE_ADMISSION_8136_")) "ADMISSION8136_" + r.removePrefix("CANDIDATE_ADMISSION_8136_") else r
        val head = Regex("^(.*?_(?:1\\d{4}|\\d{4}))(?:_|$)").find(body)?.groupValues?.getOrNull(1) ?: body
        val key = if (body.startsWith("ADMISSION8136_"))
            Regex("^ADMISSION8136_(.*?_(?:1\\d{4}|\\d{4}))(?:_|$)").find(body)?.groupValues?.getOrNull(1)?.let { "ADMISSION8136_$it" } ?: head else head
        return key.replace(Regex("[^A-Z0-9_]"), "_").take(56)
    }
    private fun oldLedger(reason: String): String {
        val r = reason.substringBefore(':').substringBefore(' ').replace(Regex("_-?\\d+(\\.\\d+)?PCT.*\$"), "")
        val m = Regex("_(?:1\\d{4}|\\d{4})").findAll(r).firstOrNull { it.range.last >= 11 }
        return "S|REFUSE:${(if (m != null) r.substring(0, m.range.last + 1) else r).take(44)}"
    }
    private val real = listOf("", "X", "MANDATE_MOVE_SPENT_9526", "CANDIDATE_ADMISSION_8136_EXECUTION_ECONOMICS_8136:net=-4.1", "candidate_admission_8136_",
        "PLAYBOOK_SETUP_PROVEN_LOSING_7907_MOONSHOT_X", "SAFETY_PROOF_PENDING", "ROUTE_LOSS_-12.5PCT_OVER", "TOP_HOLDER_CONCENTRATION_88PCT",
        "A_1234", "_1234", "_12345", "CANDIDATE_ADMISSION_8136__9999", "NO_PLAN_WAIT_7739:CURRENT_STAGE_TOP", "live_early_waiting_9751 (watching)")

    @Test fun everyRefusalKeepsItsName() {
        val parts = listOf("GATE", "_", "8136", "_9526", "1", "PCT", "-4", ".5", ":", " ", "x", "CANDIDATE_ADMISSION_8136_", "_77", "WAIT", "%")
        val rnd = java.util.Random(9764)
        val all = real + List(8_000) { buildString { repeat(1 + rnd.nextInt(8)) { append(parts[rnd.nextInt(parts.size)]) } } }
        for (s in all) {
            assertEquals(s, oldGate(s), FdgGate8365.gateKey8392(s))
            assertEquals(s, oldLedger(s), CandidateAdmission8136.ledgerKey8136("S", CandidateAdmission8136.Terminal8136.REFUSE, s))
        }
    }

    @Test fun aSourceHasOneFamilyHoweverOftenItIsAsked() {
        for (s in listOf("PUMP_FUN_NEW,X", "SCANNER_DIRECT_dex trending", "", " , ", "SCANNER_HEAL_a-b", "__x__")) {
            assertEquals(ForwardReturnLabeler7731.sourceFamilyUncached9764(s), ForwardReturnLabeler7731.sourceFamily(s))
            assertEquals(ForwardReturnLabeler7731.sourceFamily(s), ForwardReturnLabeler7731.sourceFamily(s))
        }
    }

    @Test fun aPatternIsCompiledOnceAndKeepsItsOptions() {
        assertSame(Rx9764.of("a+b"), Rx9764.of("a+b"))
        assertSame(Rx9764.of("a+b", RegexOption.IGNORE_CASE), Rx9764.of("a+b", RegexOption.IGNORE_CASE))
        assertTrue(Rx9764.of("a+b", RegexOption.IGNORE_CASE).matches("AAB"))
        assertFalse(Rx9764.of("a+b").matches("AAB"))
    }
}
