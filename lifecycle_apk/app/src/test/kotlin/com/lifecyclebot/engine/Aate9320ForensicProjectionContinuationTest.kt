package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForensicReconciliation6635
import com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
import com.lifecyclebot.engine.truth.JournalEconomicReplay6619
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The same-key waiter belongs to the existing pass and existing coalesced projector. */
class Aate9320ForensicProjectionContinuationTest {
    @Before fun reset() { JournalEconomicAuthority6616.resetForTest() }

    @Test fun activePassCompletionWakesItsRegisteredProjectionExactlyOnce() {
        var busy = true
        var resumes = 0
        val wake = ForensicReconciliation6635.JournalProjectionWake9320({ busy }, { resumes++ })
        assertTrue(wake.awaitActivePass())
        assertEquals(0, resumes)
        busy = false
        wake.completed()
        wake.completed()
        assertEquals(1, resumes)
    }

    @Test fun completionBetweenBusyReadAndRegistrationCannotLoseTheWake() {
        var reads = 0
        var resumes = 0
        val wake = ForensicReconciliation6635.JournalProjectionWake9320({ reads++ == 0 }, { resumes++ })
        assertTrue(wake.awaitActivePass())
        assertEquals(1, resumes)
        wake.completed()
        assertEquals(1, resumes)
    }

    @Test fun absentOwnerAndUnregisteredCompletionsNeverCreateWork() {
        var resumes = 0
        val wake = ForensicReconciliation6635.JournalProjectionWake9320({ false }, { resumes++ })
        assertFalse(wake.awaitActivePass())
        wake.completed()
        assertEquals(0, resumes)
    }

    @Test fun multipleReadersShareOneCompletionWakeAndResetInvalidatesIt() {
        var resumes = 0
        val wake = ForensicReconciliation6635.JournalProjectionWake9320({ true }, { resumes++ })
        repeat(10) { assertTrue(wake.awaitActivePass()) }
        wake.completed()
        assertEquals(1, resumes)
        assertTrue(wake.awaitActivePass())
        wake.clear()
        wake.completed()
        assertEquals(1, resumes)
    }

    @Test fun aRejectedContinuationIsNotImmediatelyPolledOrReexecuted() {
        var attempts = 0
        val wake = ForensicReconciliation6635.JournalProjectionWake9320({ true }, {
            attempts++
            throw java.util.concurrent.RejectedExecutionException("controlled rejection")
        })
        assertTrue(wake.awaitActivePass())
        try { wake.completed(); fail("expected scheduling rejection") } catch (_: java.util.concurrent.RejectedExecutionException) {}
        wake.completed()
        assertEquals(1, attempts)
    }

    private class Source : JournalEconomicAuthority6616.PublicationSource9319 {
        val value = JournalEconomicReplay6619.ReplayResult(
            cashSol = 5.0, realizedPnlSol = 0.0, openCostBasisSol = 0.0, feesSol = 0.0,
            equitySol = 5.0, startingCashSol = 5.0, paperRows = 0, paperBuys = 0,
            paperSells = 0, paperPartialSells = 0, emittedAtMs = 1L, journalRevision8358 = 101L,
        )
        val key = "101|1|1|5.000000000"
        val current = ForensicReconciliation6635.captureAccounting8397(
            ForensicReconciliation6635.CompletedAccounting8372(key = key, cashLedger = 5.0,
                cashJournal = 5.0, cashStatus = "RECONCILED", verifiedReplay9319 = value),
            key, key, key, "status=RECONCILED",
        )
        val stale = ForensicReconciliation6635.Deltas6647(0.0, 0.0, 0.0, BigInteger.ZERO, false)
        var result: ForensicReconciliation6635.Deltas6647? = stale
        var original: JournalEconomicReplay6619.ReplayResult? = value
        var awaitCalls = 0
        var proofReads = 0
        var await: () -> Boolean = { false }
        val continuations = mutableListOf<String>()
        override fun sourceKey() = key
        override fun replay() = original
        override fun reconcile(replay: JournalEconomicReplay6619.ReplayResult?) {}
        override fun proof(): ForensicReconciliation6635.Deltas6647? { proofReads++; return result }
        override fun isCurrent(proof: ForensicReconciliation6635.Deltas6647) = proof === current
        override fun treasurySol() = 0.0
        override fun requestContinuation(kind: String) { continuations.add(kind) }
        override fun awaitActiveReconciliation(): Boolean { awaitCalls++; return await() }
        fun publish() = JournalEconomicAuthority6616.publish9319("TEST", 0L, "TEST", this)
    }

    @Test fun sameKeyBusyProofRegistersWithThePassWithoutTimerPolling() {
        val source = Source().apply { await = { true } }
        assertFalse(source.publish())
        assertEquals(1, source.awaitCalls)
        assertEquals(1, source.proofReads)
        assertTrue(source.continuations.isEmpty())
        assertNull(JournalEconomicAuthority6616.currentSnapshot())
    }

    @Test fun passFinishedBeforeRegistrationUsesItsCurrentProofToRequestOneContinuation() {
        val source = Source().apply { await = { result = current; false } }
        assertFalse(source.publish())
        assertEquals(listOf("RECONCILED_9320"), source.continuations)
        assertEquals(2, source.proofReads)
        assertNull(JournalEconomicAuthority6616.currentSnapshot())
        assertTrue(source.publish())
        assertEquals(5.0, JournalEconomicAuthority6616.currentSnapshot()!!.cashSol, 0.0)
        assertEquals(1, source.continuations.size)
    }

    @Test fun unchangedUnknownProofHasNoSelfRetryAfterTheSingleReadback() {
        val source = Source()
        assertFalse(source.publish())
        assertEquals(1, source.awaitCalls)
        assertEquals(2, source.proofReads)
        assertTrue(source.continuations.isEmpty())
    }

    @Test fun aCurrentRealDiscrepancyDoesNotRegisterAWaiterOrRequestNewWork() {
        val source = Source().apply { result = current.copy(reconciled = false, cashSideReconciled8397 = false) }
        assertFalse(source.publish())
        assertEquals(0, source.awaitCalls)
        assertEquals(1, source.proofReads)
        assertTrue(source.continuations.isEmpty())
    }

    @Test fun failedJournalReadCannotBorrowNewProofOrRegisterAProjectionWaiter() {
        val source = Source().apply { original = null; await = { result = current; false } }
        assertFalse(source.publish())
        assertEquals(0, source.awaitCalls)
        assertTrue(source.continuations.isEmpty())
        assertNull(JournalEconomicAuthority6616.currentSnapshot())
    }
}
