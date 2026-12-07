package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForensicReconciliation6635
import com.lifecyclebot.engine.truth.JournalEconomicAuthority6616
import com.lifecyclebot.engine.truth.JournalEconomicReplay6619
import java.math.BigInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Real singleton publisher and forensic capture; only external reads/scheduling are controlled. */
class Aate9319JournalPublicationTest {
    private val authority = JournalEconomicAuthority6616

    private fun replay(
        revision: Long = 101L,
        cash: Double = 5.0,
        basis: Double = 2.0,
        realized: Double = 1.0,
        fees: Double = 0.25,
        starting: Double = 6.25,
    ) = JournalEconomicReplay6619.ReplayResult(
        cashSol = cash, realizedPnlSol = realized, openCostBasisSol = basis,
        feesSol = fees, equitySol = cash + basis, startingCashSol = starting,
        paperRows = 10, paperBuys = 6, paperSells = 3, paperPartialSells = 1,
        emittedAtMs = 1L, journalRevision8358 = revision,
    )

    private fun key(value: JournalEconomicReplay6619.ReplayResult) =
        "${value.journalRevision8358}|4|8|${value.cashSol}"

    private fun proof(
        value: JournalEconomicReplay6619.ReplayResult,
        capturedKey: String = key(value),
        currentKey: String = capturedKey,
        cashStatus: String = "RECONCILED",
        eventLine: String = "status=RECONCILED",
        cashDelta: Double = 0.0,
    ) = ForensicReconciliation6635.captureAccounting8397(
        ForensicReconciliation6635.CompletedAccounting8372(
            key = capturedKey, cashLedger = value.cashSol, cashJournal = value.cashSol,
            cashDelta = cashDelta, realizedLedger = value.realizedPnlSol,
            realizedJournal = value.realizedPnlSol, openCostLedger = value.openCostBasisSol,
            openCostJournal = value.openCostBasisSol, cashStatus = cashStatus,
            verifiedReplay9319 = value,
        ), capturedKey, currentKey, currentKey, eventLine,
    )

    private inner class Source(value: JournalEconomicReplay6619.ReplayResult = replay()) :
        JournalEconomicAuthority6616.PublicationSource9319 {
        var original: JournalEconomicReplay6619.ReplayResult? = value
        var observation: ForensicReconciliation6635.Deltas6647? = proof(value)
        var currentKey: String? = key(value)
        var current = true
        var treasury = 0.0
        var replayReads = 0
        var reconciles = 0
        var received: JournalEconomicReplay6619.ReplayResult? = null
        val requested = mutableListOf<String>()
        var onReplay: () -> Unit = {}
        var onReconcile: () -> Unit = {}
        var onProof: () -> Unit = {}
        var onTreasury: () -> Unit = {}
        var onCurrent: () -> Unit = {}
        var onRequest: () -> Unit = {}
        override fun replay(): JournalEconomicReplay6619.ReplayResult? {
            replayReads++
            onReplay()
            return original
        }
        override fun reconcile(replay: JournalEconomicReplay6619.ReplayResult?) {
            reconciles++
            received = replay
            onReconcile()
        }
        override fun proof(): ForensicReconciliation6635.Deltas6647? { onProof(); return observation }
        override fun isCurrent(proof: ForensicReconciliation6635.Deltas6647): Boolean {
            onCurrent()
            return current && observation === proof && currentKey == proof.accountingKey9319
        }
        override fun sourceKey() = currentKey
        override fun treasurySol(): Double { onTreasury(); return treasury }
        override fun requestContinuation(kind: String) { requested.add(kind); onRequest() }
    }

    private fun publish(source: Source, label: String = "TRADE_JOURNAL_REPLAY_6619", revision: Long = authority.revision()) =
        authority.publish9319("TEST_9319", revision, label, source)

    @Before fun reset() { authority.resetForTest() }

    @Test fun refreshed_replay_supplies_every_published_value_instead_of_the_callers_old_replay() {
        val old = replay(100L, cash = 9.0, basis = 4.0, realized = 8.0, fees = 0.5, starting = 5.5)
        val verified = replay()
        val source = Source(verified).apply { original = old; treasury = 1.0 }
        assertTrue(publish(source))
        val snapshot = requireNotNull(authority.currentSnapshot())
        assertSame(old, source.received)
        assertEquals(1, source.replayReads)
        assertEquals(1, source.reconciles)
        assertEquals(verified.cashSol - 1.0, snapshot.cashSol, 0.0)
        assertEquals(verified.openCostBasisSol, snapshot.openMarketValueSol, 0.0)
        assertEquals(verified.realizedPnlSol, snapshot.realizedPnlSol, 0.0)
        assertEquals(verified.feesSol, snapshot.feesSol, 0.0)
        assertEquals(verified.equitySol, snapshot.equitySol, 0.0)
        assertEquals(verified.startingCashSol, snapshot.startingCashSol, 0.0)
        assertEquals(101L, snapshot.journalRevision9319)
        assertEquals(0L, snapshot.revision)
        assertTrue(source.requested.isEmpty())
    }

    @Test fun same_journal_revision_with_changed_bankroll_or_quarantine_scope_uses_the_verified_object() {
        val oldScope = replay(cash = 9.0, basis = 4.0, starting = 12.25)
        val newScope = replay(cash = 5.0, basis = 2.0, starting = 6.25)
        assertEquals(oldScope.journalRevision8358, newScope.journalRevision8358)
        val source = Source(newScope).apply { original = oldScope }
        assertTrue(publish(source, "RESET_SCOPE"))
        val snapshot = requireNotNull(authority.currentSnapshot())
        assertEquals(newScope.cashSol, snapshot.cashSol, 0.0)
        assertEquals(newScope.startingCashSol, snapshot.startingCashSol, 0.0)
        assertEquals(newScope.openCostBasisSol, snapshot.openMarketValueSol, 0.0)
        assertEquals("RESET_SCOPE", snapshot.source)
    }

    @Test fun unchanged_complete_proof_publishes_without_a_second_replay_or_continuation() {
        val source = Source()
        assertTrue(publish(source))
        assertEquals(1, source.replayReads)
        assertEquals(1, source.reconciles)
        assertTrue(source.requested.isEmpty())
        assertEquals("TRADE_JOURNAL_REPLAY_6619", authority.currentSnapshot()!!.source)
    }

    @Test fun failed_original_read_cannot_borrow_an_unrelated_successful_proof() {
        val source = Source().apply { original = null }
        assertFalse(publish(source))
        assertNull(authority.currentSnapshot())
        assertTrue(source.requested.isEmpty())
    }

    @Test fun cold_five_field_or_unknown_proof_cannot_publish_finite_values() {
        for (observation in listOf(null, ForensicReconciliation6635.Deltas6647(
            0.0, 0.0, 0.0, BigInteger.ZERO, true,
        ))) {
            val source = Source().apply { this.observation = observation }
            assertFalse(publish(source))
            assertNull(authority.currentSnapshot())
            assertTrue(source.requested.isEmpty())
        }
    }

    @Test fun incomplete_economics_with_a_finite_current_shape_stays_unavailable_without_polling() {
        val incomplete = replay().copy(totalsComplete6899 = false, invariantFailures = listOf("MISSING_LEG"))
        val source = Source(incomplete)
        assertFalse(publish(source))
        assertNull(authority.currentSnapshot())
        assertTrue(source.requested.isEmpty())
    }

    @Test fun real_current_nonzero_delta_retains_the_prior_snapshot_and_does_not_self_retry() {
        assertTrue(publish(Source(), "PRIOR"))
        val prior = authority.currentSnapshot()
        val value = replay()
        val source = Source(value).apply { observation = proof(value, cashStatus = "FAILED", cashDelta = 1.0) }
        assertFalse(publish(source))
        assertSame(prior, authority.currentSnapshot())
        assertTrue(source.requested.isEmpty())
    }

    @Test fun missing_store_receipts_do_not_publish_even_when_cash_and_quantity_are_zero() {
        val value = replay()
        val source = Source(value).apply { observation = proof(value, eventLine = "openInFlight=1 status=FAILED") }
        assertFalse(publish(source))
        assertNull(authority.currentSnapshot())
        assertTrue(source.requested.isEmpty())
    }

    @Test fun unchanged_incomplete_pass_has_no_continuation_loop() {
        val source = Source().apply { observation = observation!!.copy(reconciled = false, accountingCurrent8397 = false) }
        assertFalse(publish(source))
        assertTrue(source.requested.isEmpty())
        assertNull(authority.currentSnapshot())
    }

    @Test fun unknown_or_mismatched_replay_revision_cannot_use_a_current_looking_proof() {
        for (value in listOf(replay(-1L), replay())) {
            val source = Source(value)
            if (value.journalRevision8358 >= 0L) source.observation = proof(value, capturedKey = "102|4|8|5.0")
            assertFalse(publish(source))
            assertNull(authority.currentSnapshot())
            assertTrue(source.requested.isEmpty())
        }
    }

    @Test fun nonfinite_verified_economics_never_become_a_published_balance() {
        val base = replay()
        for (value in listOf(
            base.copy(cashSol = Double.NaN), base.copy(openCostBasisSol = Double.POSITIVE_INFINITY),
            base.copy(realizedPnlSol = Double.NEGATIVE_INFINITY), base.copy(feesSol = Double.NaN),
            base.copy(equitySol = Double.NaN), base.copy(startingCashSol = Double.NaN),
        )) {
            val source = Source(value)
            assertFalse(publish(source))
            assertNull(authority.currentSnapshot())
            assertTrue(source.requested.isEmpty())
        }
    }

    @Test fun unavailable_or_invalid_treasury_does_not_change_the_cached_projection() {
        assertTrue(publish(Source(), "PRIOR"))
        val prior = authority.currentSnapshot()
        for (amount in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            val source = Source().apply { treasury = amount }
            assertFalse(publish(source))
            assertSame(prior, authority.currentSnapshot())
            assertTrue(source.requested.isEmpty())
        }
        val source = Source().apply { onTreasury = { error("unavailable treasury") } }
        assertFalse(publish(source))
        assertSame(prior, authority.currentSnapshot())
    }

    @Test fun mutation_during_treasury_read_cannot_receive_the_earlier_economic_revision() {
        assertTrue(publish(Source().apply { treasury = 1.0 }, "PRIOR"))
        val prior = authority.currentSnapshot()
        val source = Source().apply {
            onTreasury = { authority.advanceEconomicRevision9319(); treasury = 2.0; onTreasury = {} }
        }
        assertFalse(publish(source))
        assertSame(prior, authority.currentSnapshot())
        assertEquals(listOf("SUPERSEDED_9319"), source.requested)
        assertTrue(publish(source))
        assertEquals(1L, authority.currentSnapshot()!!.revision)
        assertEquals(3.0, authority.currentSnapshot()!!.cashSol, 0.0)
    }

    @Test fun mutation_inside_final_proof_check_invalidates_the_same_publication_cas() {
        val source = Source().apply {
            onCurrent = { authority.advanceEconomicRevision9319(); onCurrent = {} }
        }
        assertFalse(publish(source))
        assertNull(authority.currentSnapshot())
        assertEquals(1L, authority.revision())
        assertEquals(listOf("SUPERSEDED_9319"), source.requested)
    }

    @Test fun older_concurrent_completion_cannot_overwrite_a_newer_same_revision_publication() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val oldResult = AtomicReference<Boolean?>()
        val old = Source().apply {
            onCurrent = {
                entered.countDown()
                check(release.await(3, TimeUnit.SECONDS))
            }
        }
        val thread = Thread {
            try { oldResult.set(publish(old, "OLDER")) } catch (t: Throwable) { failure.set(t) }
        }
        thread.start()
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            assertTrue(publish(Source(), "NEWER"))
            assertEquals("NEWER", authority.currentSnapshot()!!.source)
        } finally {
            release.countDown()
            thread.join(3_000)
        }
        assertFalse(thread.isAlive)
        assertNull(failure.get())
        assertEquals(false, oldResult.get())
        assertEquals("NEWER", authority.currentSnapshot()!!.source)
        assertTrue(old.requested.isEmpty())
    }

    @Test fun newer_economic_publication_remains_after_an_older_work_item_finishes() {
        val oldRevision = authority.advanceEconomicRevision9319()
        val newRevision = authority.advanceEconomicRevision9319()
        assertTrue(publish(Source(), "NEWER", newRevision))
        val newest = authority.currentSnapshot()
        val old = Source()
        assertFalse(publish(old, "OLDER", oldRevision))
        assertSame(newest, authority.currentSnapshot())
        assertEquals(2L, newest!!.revision)
        assertTrue(old.requested.isEmpty())
    }

    @Test fun an_earlier_attempt_reaching_newer_durable_data_keeps_its_continuation_after_order_rejection() {
        val old = replay(100L)
        val fresh = replay(101L, cash = 4.0, basis = 3.0)
        val source = Source(old).apply {
            onReconcile = {
                assertTrue(publish(Source(old), "LATER_ATTEMPT"))
                currentKey = key(fresh)
                observation = proof(fresh)
            }
        }
        assertFalse(publish(source, "EARLIER_ATTEMPT"))
        assertEquals(100L, authority.currentSnapshot()!!.journalRevision9319)
        assertEquals(listOf("SUPERSEDED_9319"), source.requested)
        source.original = fresh
        source.onReconcile = {}
        assertTrue(publish(source, "CONTINUED"))
        assertEquals(101L, authority.currentSnapshot()!!.journalRevision9319)
        assertEquals(4.0, authority.currentSnapshot()!!.cashSol, 0.0)
        assertEquals(1, source.requested.size)
    }

    @Test fun known_source_movement_requests_one_existing_continuation_then_fresh_work_can_publish() {
        val value = replay()
        val source = Source(value).apply {
            onProof = { currentKey = "102|5|9|4.0"; observation = null; onProof = {} }
        }
        assertFalse(publish(source))
        assertEquals(listOf("SUPERSEDED_9319"), source.requested)
        assertNull(authority.currentSnapshot())
        val fresh = replay(102L, cash = 4.0, basis = 3.0)
        source.original = fresh
        source.observation = proof(fresh, capturedKey = source.currentKey!!)
        assertTrue(publish(source))
        assertEquals(4.0, authority.currentSnapshot()!!.cashSol, 0.0)
        assertEquals(1, source.requested.size)
    }

    @Test fun a_stale_input_without_a_verified_result_owes_a_fresh_known_revision() {
        val source = Source().apply { original = replay(100L); observation = null }
        assertFalse(publish(source))
        assertEquals(listOf("SUPERSEDED_9319"), source.requested)
        assertNull(authority.currentSnapshot())
    }

    @Test fun continuation_rejection_does_not_publish_or_start_an_inline_retry_loop() {
        val source = Source().apply {
            original = replay(100L)
            observation = null
            onRequest = { error("scheduler rejected") }
        }
        assertFalse(publish(source))
        assertEquals(1, source.replayReads)
        assertEquals(1, source.requested.size)
        assertNull(authority.currentSnapshot())
    }

    @Test fun forensic_capture_exposes_only_the_exact_current_fully_reconciled_replay() {
        val value = replay()
        assertSame(value, proof(value).verifiedReplay9319)
        assertNull(proof(value, currentKey = "102|4|8|5.0").verifiedReplay9319)
        assertNull(proof(value, cashStatus = "FAILED", cashDelta = 1.0).verifiedReplay9319)
        assertNull(proof(value, cashStatus = "UNKNOWN").verifiedReplay9319)
        assertNull(proof(value, eventLine = "status=FAILED").verifiedReplay9319)
    }
}
