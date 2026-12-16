package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9592 (R170) — a buy ended by the 30 s / 2 % decision window sets no backoff: the coin is decided again on its current price. */
class Aate9592StaleDecisionTest {
    private val now = 1_797_440_000_000L

    @Test fun onlyTheDecisionWindowsOwnEndingsAreStaleDecisions() {
        assertTrue(ExecutionAttemptLease.staleDecisionEnding9592("BUY_TERMINAL_ENTRY_CONTINUITY_8418_" + DecisionWindow9145.LATE_9145))
        assertTrue(ExecutionAttemptLease.staleDecisionEnding9592("BUY_TERMINAL_ENTRY_CONTINUITY_8418_" + DecisionWindow9145.MOVED_9145))
        assertFalse("adverse control: a route failure keeps its backoff", ExecutionAttemptLease.staleDecisionEnding9592("BUY_TERMINAL_ROUTE_FAIL:QUOTE_REJECTED"))
        assertFalse(ExecutionAttemptLease.staleDecisionEnding9592("SAFETY_REFUSED_8136"))
        assertFalse(ExecutionAttemptLease.staleDecisionEnding9592("DEFERRED_DATA_SAFETY_PROOF_8270"))
    }

    @Test fun threeAMinutePerCoinThenTheOrdinaryBackoff() {
        assertTrue(ExecutionAttemptLease.staleRoomPure9592(now, 0, now))
        assertTrue(ExecutionAttemptLease.staleRoomPure9592(now - 30_000L, 2, now))
        assertFalse("the fourth inside a minute backs off as before", ExecutionAttemptLease.staleRoomPure9592(now - 30_000L, 3, now))
        assertTrue("a new minute", ExecutionAttemptLease.staleRoomPure9592(now - 60_001L, 3, now))
    }

    @Test fun theEndingClearsTheLeaseWithoutCountingAFailureAndSitsBeforeTheBackoff() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/ExecutionAttemptLease.kt").readText()
        val fn = s.substringAfter("fun terminalFail(key: String, side: String, mint: String, symbol: String, reason: String, processor: String) {").substringBefore("\n    }\n")
        val at = fn.indexOf("staleDecisionEnding9592(reason) && staleRoom9592(mint, n)")
        assertTrue(at > fn.indexOf("dataEnding9041(reason)"))
        assertTrue(at < fn.indexOf("val backoff = backoffFor(failures, side)"))
        val block = fn.substring(at).substringBefore("val backoff = backoffFor(failures, side)")
        assertTrue(block.contains("old.copy(activeUntilMs = 0L, lastReason = reason, symbol = symbol)"))
        assertFalse("no failure, no backoff written", block.contains("backoffUntilMs") || block.contains("failures = failures"))
        assertTrue("the chase anchor is still noted first", fn.indexOf("RefusalAnchor9131.note9131") in 0 until at)
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/DiagnosisBrief8438.kt").readText().contains("ExecutionAttemptLease.staleLine9592()"))
    }
}
