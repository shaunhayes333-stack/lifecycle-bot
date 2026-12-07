package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForensicReconciliation6635
import com.lifecyclebot.engine.truth.JournalEconomicReplay6619
import com.lifecyclebot.engine.truth.ReconciliationDiagnostics9324
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9324ForensicDiagnosticsTest {
    private val key = "101|201|301|5.000000000"
    private val replay = JournalEconomicReplay6619.ReplayResult(
        cashSol = 5.0, realizedPnlSol = 0.0, openCostBasisSol = 0.0, feesSol = 0.0,
        equitySol = 5.0, startingCashSol = 5.0, paperRows = 0, paperBuys = 0,
        paperSells = 0, paperPartialSells = 0, emittedAtMs = 1L, journalRevision8358 = 101L,
    )
    private val completed = ForensicReconciliation6635.CompletedAccounting8372(
        key = key, cashLedger = 5.0, cashJournal = 5.0, cashStatus = "RECONCILED", verifiedReplay9319 = replay,
    )
    private val pass = ReconciliationDiagnostics9324.Pass(
        startedNanos = 1_000_000L, finishedNanos = 4_000_000L, requestedKey = key,
        replayRevision = 101L, finishKey = key, coherent = true, published = true,
    )

    private fun capture(
        value: ForensicReconciliation6635.CompletedAccounting8372 = completed,
        before: String? = key,
        after: String? = before,
        diagnostic: ReconciliationDiagnostics9324.Pass? = pass,
    ) = ForensicReconciliation6635.captureAccounting8397(
        value, value.key, before, after, "openInFlight=0 status=RECONCILED", "none", diagnostic,
    )

    @Test fun currentDiagnosticPreservesAccountingAndAllExistingHealthTokens() {
        val value = capture()
        assertTrue(value.reconciled)
        assertTrue(value.accountingCurrent8397)
        assertSame(replay, value.verifiedReplay9319)
        assertEquals(0.0, value.cashSol, 0.0)
        assertEquals(BigInteger.ZERO, value.quantityRaw)
        assertTrue(value.healthLine8397.contains("accountingCurrent=true accountingStatus=RECONCILED"))
        assertTrue(value.healthLine8397.contains("recon9324[stale=none pass=published ms=3 "))
        for (token in listOf("cashLedger=5.000000", "cashJournal=5.000000", "cashDelta=0.000000",
            "realizedDelta=0.000000", "openCostDelta=0.000000", "quantityDeltaRaw=0")) {
            assertTrue("unchanged witness excerpt retains $token", value.healthLine8397.take(520).contains(token))
        }
        assertTrue(value.healthLine8397.contains("req=$key row=101 end=$key done=$key pub=$key now=$key"))
        assertTrue(value.healthLine8397.endsWith("status=RECONCILED"))
    }

    @Test fun eachStaleComponentAndCaptureMovementIsNamedWithoutCertifyingOldValues() {
        val cases = listOf(
            "102|201|301|5.000000000" to "journal",
            "101|202|301|5.000000000" to "position",
            "101|201|302|5.000000000" to "receipt",
            "101|201|301|4.000000000" to "cash",
        )
        for ((changed, field) in cases) {
            val value = capture(before = changed)
            assertFalse(value.accountingCurrent8397)
            assertFalse(value.reconciled)
            assertNull(value.verifiedReplay9319)
            assertEquals(0.0, value.cashSol, 0.0)
            assertTrue(value.healthLine8397.take(520).contains("stale=$field pass=published"))
            assertTrue(value.healthLine8397.contains("done=$key pub=$key now=$changed"))
            assertTrue(value.healthLine8397.endsWith("status=FAILED"))
        }
        val moved = capture(after = cases[2].first)
        assertFalse(moved.accountingCurrent8397)
        assertTrue(moved.healthLine8397.contains("stale=receipt+capture_moved"))
        assertTrue(moved.healthLine8397.contains("now=$key->${cases[2].first}"))
    }

    @Test fun incompleteAndSupersededPassFactsCannotPublishOrPromoteAnUnknownProof() {
        val unknown = ForensicReconciliation6635.CompletedAccounting8372()
        val incomplete = capture(unknown, diagnostic = pass.copy(coherent = false, published = false))
        assertFalse(incomplete.accountingCurrent8397)
        assertFalse(incomplete.reconciled)
        assertNull(incomplete.verifiedReplay9319)
        assertTrue(incomplete.healthLine8397.contains("stale=no_completed pass=incomplete"))
        val superseded = capture(unknown, diagnostic = pass.copy(finishKey = "102|201|301|5.000000000", published = false))
        assertFalse(superseded.accountingCurrent8397)
        assertFalse(superseded.reconciled)
        assertNull(superseded.verifiedReplay9319)
        assertTrue(superseded.healthLine8397.contains("stale=no_completed pass=superseded"))
        assertTrue(superseded.healthLine8397.contains("req=$key row=101 end=102|201|301|5.000000000 done=?"))
    }

    @Test fun aCurrentRealDiscrepancyRemainsFailedEvenWithAPublishedPassDiagnostic() {
        val value = capture(completed.copy(cashDelta = 0.25, cashStatus = "FAILED"))
        assertTrue(value.accountingCurrent8397)
        assertFalse(value.reconciled)
        assertFalse(value.cashSideReconciled8397)
        assertNull(value.verifiedReplay9319)
        assertEquals(0.25, value.cashSol, 0.0)
        assertTrue(value.healthLine8397.contains("stale=none pass=published"))
        assertTrue(value.healthLine8397.contains("accountingCurrent=true accountingStatus=FAILED"))
        assertTrue(value.healthLine8397.endsWith("status=FAILED"))
    }

    @Test fun aLateOlderOwnerCannotReplaceTheLaterDiagnosticFrame() {
        val records = ReconciliationDiagnostics9324()
        val later = pass.copy(startedNanos = 5_000_000L, finishedNanos = 9_000_000L)
        records.record(later)
        records.record(pass)
        assertSame(later, records.latest())
        val rendered = ReconciliationDiagnostics9324.render(later, key, key, key, key, true, 11_000_000L)
        assertTrue(rendered.summary.contains("ms=4 ageMs=2"))
        records.clear()
        assertNull(records.latest())
    }
}
