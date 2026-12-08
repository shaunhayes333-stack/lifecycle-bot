package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForensicReconciliation6635
import com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** The actual completed-pass formatter feeds the whole cached account reader. No money owner is changed. */
class Aate9332UnifiedAccountStatusTest {
    private val key = "1|2|3|10.0"
    private val eventReconciled = "FORENSIC_ACCOUNTING_RECONCILIATION_6635 eventParity=true status=RECONCILED"
    private val eventFailed = "FORENSIC_ACCOUNTING_RECONCILIATION_6635 eventParity=false status=FAILED"

    private fun capture(
        cashStatus: String = "RECONCILED",
        completedKey: String? = key,
        publishedKey: String? = key,
        before: String? = key,
        after: String? = key,
        eventLine: String = eventReconciled,
    ): ForensicReconciliation6635.Deltas6647 = ForensicReconciliation6635.captureAccounting8397(
        ForensicReconciliation6635.CompletedAccounting8372(
            key = completedKey, cashLedger = 10.0, cashJournal = if (cashStatus == "FAILED") 11.0 else 10.0,
            cashDelta = if (cashStatus == "FAILED") 1.0 else 0.0,
            openCostLedger = 2.0, openCostJournal = 2.0, cashStatus = cashStatus,
        ), publishedKey, before, after, eventLine,
    )

    private fun field(name: String) = UnifiedAccountSnapshot6635::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun count(name: String) = field(name).get(null) as AtomicLong
    private fun flag(name: String) = field(name).get(null) as AtomicBoolean
    @Suppress("UNCHECKED_CAST")
    private fun lastRead() = field("lastRead").get(null) as AtomicReference<UnifiedAccountSnapshot6635.Snapshot>
    @Suppress("UNCHECKED_CAST")
    private fun lastGood() = field("lastReconciled").get(null) as MutableMap<String, UnifiedAccountSnapshot6635.Snapshot>

    private data class Saved(
        val reads: Long, val lastRead: UnifiedAccountSnapshot6635.Snapshot,
        val lastGood: Map<String, UnifiedAccountSnapshot6635.Snapshot>,
        val reconcileAt: Long, val reconcileBusy: Boolean,
        val healthLine: String, val healthAt: Long, val healthBusy: Boolean,
    )
    private fun saved() = Saved(
        count("reads").get(), lastRead().get(), lastGood().toMap(),
        count("lastReconcileMs7302").get(), flag("reconcileInFlight7302").get(),
        field("healthLine9126").get(null) as String, count("healthAtMs9126").get(), flag("healthInFlight9126").get(),
    )
    private fun restore(before: Saved) {
        count("reads").set(before.reads); lastRead().set(before.lastRead)
        lastGood().clear(); lastGood().putAll(before.lastGood)
        count("lastReconcileMs7302").set(before.reconcileAt)
        field("healthLine9126").set(null, before.healthLine); count("healthAtMs9126").set(before.healthAt)
        flag("healthInFlight9126").set(before.healthBusy); flag("reconcileInFlight7302").set(before.reconcileBusy)
    }
    private fun awaitPriorReaders() {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (flag("healthInFlight9126").get() || flag("reconcileInFlight7302").get()) {
            check(System.nanoTime() < deadline) { "A prior account observation did not finish before the isolated fixture" }
            Thread.sleep(1L)
        }
    }
    private fun <T> withCachedReader(body: () -> T): T = synchronized(UnifiedAccountSnapshot6635) {
        awaitPriorReaders()
        val before = saved()
        try {
            // Keep both existing asynchronous workers idle; never run a forensic scan under read's lock.
            flag("healthInFlight9126").set(true); flag("reconcileInFlight7302").set(true)
            count("healthAtMs9126").set(System.currentTimeMillis())
            count("lastReconcileMs7302").set(System.currentTimeMillis())
            lastGood().clear()
            body()
        } finally { restore(before) }
    }
    private fun read(line: String): UnifiedAccountSnapshot6635.Snapshot {
        field("healthLine9126").set(null, line)
        return UnifiedAccountSnapshot6635.read("test-9332", "paper")
    }
    private fun assertFailed(proof: ForensicReconciliation6635.Deltas6647) = withCachedReader {
        assertFalse(proof.reconciled)
        assertTrue(proof.healthLine8397.endsWith("status=FAILED"))
        assertEquals(UnifiedAccountSnapshot6635.Status.FAILED,
            UnifiedAccountSnapshot6635.statusFromHealthLine9332(proof.healthLine8397))
        val snapshot = read(proof.healthLine8397)
        assertEquals(UnifiedAccountSnapshot6635.Status.FAILED, snapshot.status)
        assertTrue("A failed observation must not create a reconciled cache entry", lastGood().isEmpty())
    }

    @Test fun currentCashFailureCannotBorrowTheReconciledEventStatus() {
        val proof = capture(cashStatus = "FAILED")
        assertTrue(proof.accountingCurrent8397)
        assertTrue(proof.healthLine8397.contains("status=RECONCILED"))
        assertFailed(proof)
    }
    @Test fun staleCompletedPassCannotBorrowTheReconciledEventStatus() {
        val proof = capture(before = "2|2|3|10.0", after = "2|2|3|10.0")
        assertFalse(proof.accountingCurrent8397)
        assertTrue(proof.healthLine8397.contains("stale=journal"))
        assertFailed(proof)
    }
    @Test fun receiptRevisionMovingDuringCaptureRemainsFailed() {
        val proof = capture(after = "1|2|4|10.0")
        assertFalse(proof.accountingCurrent8397)
        assertTrue(proof.healthLine8397.contains("capture_moved"))
        assertFailed(proof)
    }
    @Test fun missingCompletedPassRemainsFailed() {
        assertFailed(capture(completedKey = null, publishedKey = null))
    }
    @Test fun unknownCashStatusRemainsFailed() {
        assertFailed(capture(cashStatus = "UNKNOWN"))
    }
    @Test fun actualEventFailureRemainsFailed() {
        assertFailed(capture(eventLine = eventFailed))
    }
    @Test fun trulyCurrentReconciledCaptureStillPublishesTheSameSnapshot() = withCachedReader {
        val proof = capture()
        assertTrue(proof.reconciled); assertTrue(proof.accountingCurrent8397)
        assertTrue(proof.healthLine8397.endsWith("status=RECONCILED"))
        val snapshot = read(proof.healthLine8397)
        assertEquals(UnifiedAccountSnapshot6635.Status.RECONCILED, snapshot.status)
        assertSame(snapshot, lastGood()["paper"])
        assertSame(snapshot, UnifiedAccountSnapshot6635.lastSnapshot())
    }
    @Test fun aFailedCaptureCannotReplaceTheLastGoodSnapshot() = withCachedReader {
        val good = read(capture().healthLine8397)
        assertEquals(UnifiedAccountSnapshot6635.Status.RECONCILED, good.status)
        val failed = read(capture(cashStatus = "FAILED").healthLine8397)
        assertEquals(UnifiedAccountSnapshot6635.Status.FAILED, failed.status)
        assertSame("Retained money must still be the original good observation", good, lastGood()["paper"])
        val stale = read(capture(after = "1|2|4|10.0").healthLine8397)
        assertEquals(UnifiedAccountSnapshot6635.Status.FAILED, stale.status)
        assertSame(good, lastGood()["paper"])
    }
    @Test fun aFailedFirstReadCannotSeedLastReconciled() = withCachedReader {
        read(capture(cashStatus = "FAILED").healthLine8397)
        assertTrue(lastGood().isEmpty())
        read(capture(before = "2|2|3|10.0", after = "2|2|3|10.0").healthLine8397)
        assertTrue(lastGood().isEmpty())
    }
    @Test fun emptyOrUnknownTerminalStatusKeepsTheExistingWarmupSelection() {
        for (line in listOf("", "  \n\t", "status=UNKNOWN", "nested status=RECONCILED status=UNAVAILABLE")) {
            assertEquals(line, UnifiedAccountSnapshot6635.Status.WARMUP,
                UnifiedAccountSnapshot6635.statusFromHealthLine9332(line))
        }
    }
    @Test fun onlyTheExactFinalTokenSelectsTheOverallStatus() {
        assertEquals(UnifiedAccountSnapshot6635.Status.FAILED,
            UnifiedAccountSnapshot6635.statusFromHealthLine9332(capture(cashStatus = "FAILED").healthLine8397 + " \n\t"))
        assertEquals(UnifiedAccountSnapshot6635.Status.RECONCILED,
            UnifiedAccountSnapshot6635.statusFromHealthLine9332(capture().healthLine8397))
        assertEquals(UnifiedAccountSnapshot6635.Status.WARMUP,
            UnifiedAccountSnapshot6635.statusFromHealthLine9332("not_status=RECONCILED"))
    }
    @Test fun isolatedCacheFixtureRestoresEveryObservedFieldAfterThrowing() = synchronized(UnifiedAccountSnapshot6635) {
        awaitPriorReaders()
        val before = saved()
        val expected = IllegalStateException("fixture-body-control")
        try {
            withCachedReader {
                read(capture().healthLine8397)
                throw expected
            }
            fail("The deliberately throwing fixture body must escape")
        } catch (actual: IllegalStateException) { assertSame(expected, actual) }
        val after = saved()
        assertEquals(before.reads, after.reads); assertSame(before.lastRead, after.lastRead)
        assertEquals(before.lastGood.keys, after.lastGood.keys)
        before.lastGood.forEach { (mode, snapshot) -> assertSame(snapshot, after.lastGood[mode]) }
        assertEquals(before.reconcileAt, after.reconcileAt); assertEquals(before.reconcileBusy, after.reconcileBusy)
        assertSame(before.healthLine, after.healthLine); assertEquals(before.healthAt, after.healthAt)
        assertEquals(before.healthBusy, after.healthBusy)
    }
}
