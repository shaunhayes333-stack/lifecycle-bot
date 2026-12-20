package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Actual clock transitions under controlled terminal-publication contention; no timing thresholds are relaxed. */
class Aate9309HeardClockTest {
    private val clock = HeardClock9075
    private val t0 = 1_790_000_000_000L
    private val mint = "A".repeat(40)
    private val errors = AtomicReference<Throwable?>()

    @Before fun before() { clock.resetForTest9075(); errors.set(null) }
    @After fun after() { clock.resetForTest9075() }

    @Suppress("UNCHECKED_CAST")
    private fun <V> map(name: String): ConcurrentHashMap<String, V> = clock.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(clock) as ConcurrentHashMap<String, V>

    private fun worker(name: String, block: () -> Unit): Thread = thread(name = name, isDaemon = true) {
        try { block() } catch (t: Throwable) { errors.compareAndSet(null, t) }
    }

    private fun awaitBlocked(worker: Thread) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (worker.state != Thread.State.BLOCKED && worker.isAlive && System.nanoTime() < deadline) Thread.sleep(1)
        assertEquals("${worker.name} must reach the controlled map contention", Thread.State.BLOCKED, worker.state)
    }

    private fun awaitBlockedOrDone(worker: Thread) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (worker.state != Thread.State.BLOCKED && worker.isAlive && System.nanoTime() < deadline) Thread.sleep(1)
        assertTrue("${worker.name} did not reach the controlled boundary", worker.state == Thread.State.BLOCKED || !worker.isAlive)
    }

    private fun joinWorkers(workers: List<Thread>) {
        workers.forEach { it.join(2_000); assertFalse("${it.name} remained blocked", it.isAlive) }
        errors.get()?.let { throw AssertionError("clock worker failed", it) }
    }

    private fun withTerminalBlocked(body: (MutableList<Thread>) -> Unit) {
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = worker("hold-terminal-publication") {
            map<Long>("resolved").compute(mint) { _, prior ->
                locked.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                prior
            }
        }
        val workers = mutableListOf(holder)
        try {
            assertTrue(locked.await(2, TimeUnit.SECONDS))
            body(workers)
        } finally {
            release.countDown()
            joinWorkers(workers)
        }
    }

    @Test fun twoConcurrentDecisionsRecordOneFirstClockAndKeepItsOriginalPrint() {
        clock.heard9075(mint, t0, "PRINT")
        withTerminalBlocked { workers ->
            workers += worker("first-lane") { clock.decided9075(mint, t0 + 1_000, t0) }
            awaitBlocked(workers.last())
            workers += worker("second-lane") { clock.decided9075(mint, t0 + 2_000, t0) }
            awaitBlocked(workers.last())
        }
        assertEquals(1L, clock.decidedTotal9075())
        assertEquals(1L, clock.heardTotal9075())
        assertArrayEquals(longArrayOf(t0, t0 + 1_000), clock.timing9087(mint))
        assertTrue(map<Any>("open").isEmpty())
        assertFalse(clock.line9075(t0 + 3_000).contains("WATCHLIST{"))
    }

    @Test fun aFeedCannotReopenTheMintWhileItsFirstDecisionPublishes() {
        clock.heard9075(mint, t0, "PRINT")
        withTerminalBlocked { workers ->
            workers += worker("first-lane") { clock.decided9075(mint, t0 + 1_000, t0) }
            awaitBlocked(workers.last())
            workers += worker("late-create-frame") { clock.heard9075(mint, t0 + 2_000, "CREATE") }
            awaitBlockedOrDone(workers.last())
        }
        assertTrue("a resolved mint cannot also wait", map<Any>("open").isEmpty())
        assertEquals(1L, clock.heardTotal9075())
        assertEquals(1L, clock.decidedTotal9075())
        assertArrayEquals(longArrayOf(t0, t0 + 1_000), clock.timing9087(mint))
        clock.sweep9075(t0 + clock.EXPIRE_MS_9075 + 3_000, true)
        assertFalse(clock.line9075(t0 + clock.EXPIRE_MS_9075 + 3_001).contains("never=1"))
    }

    @Test fun anUntimedDecisionStillResolvesOnceWithoutAcceptingALaterFeed() {
        withTerminalBlocked { workers ->
            workers += worker("untimed-decision") { clock.decided9075(mint, t0 + 1_000, 0L) }
            awaitBlocked(workers.last())
            workers += worker("late-first-print") { clock.heard9075(mint, t0 + 2_000, "PRINT") }
            awaitBlockedOrDone(workers.last())
        }
        assertTrue(map<Any>("open").isEmpty())
        assertEquals(t0 + 1_000, map<Long>("resolved")[mint])
        assertNull(clock.timing9087(mint))
        assertEquals(0L, clock.decidedTotal9075())
        assertEquals(0L, clock.heardTotal9075())
    }

    @Test fun expiryAndFirstDecisionCannotBothOwnTheSameClock() {
        clock.heard9075(mint, t0, "PRINT")
        val expiry = t0 + clock.EXPIRE_MS_9075 + 1
        withTerminalBlocked { workers ->
            workers += worker("expiry-wins") { clock.sweep9075(expiry, true) }
            awaitBlocked(workers.last())
            workers += worker("late-lane") { clock.decided9075(mint, expiry + 1, t0) }
            awaitBlocked(workers.last())
        }
        assertEquals(0L, clock.decidedTotal9075())
        assertEquals(1L, clock.heardTotal9075())
        assertNull(clock.timing9087(mint))
        assertTrue(clock.line9075(expiry + 2).contains("PRINT{n=1 within5s=0% p50=never p90=never never=1"))
    }

    @Test fun aDecisionThatOwnsTheTransitionCannotLaterBeExpired() {
        clock.heard9075(mint, t0, "PRINT")
        val expiry = t0 + clock.EXPIRE_MS_9075 + 1
        withTerminalBlocked { workers ->
            workers += worker("decision-wins") { clock.decided9075(mint, t0 + 1_000, t0) }
            awaitBlocked(workers.last())
            workers += worker("expiry-loses") { clock.sweep9075(expiry, true) }
            awaitBlockedOrDone(workers.last())
        }
        assertEquals(1L, clock.decidedTotal9075())
        assertEquals(1L, clock.heardTotal9075())
        assertArrayEquals(longArrayOf(t0, t0 + 1_000), clock.timing9087(mint))
        assertTrue(clock.line9075(expiry + 2).contains("PRINT{n=1 within5s=100% p50=1.0s p90=1.0s never=0"))
    }

    @Test fun callbackFailureDoesNotRetryTheExistingOneNudgePolicy() {
        // Historical method identity retained. V9321 proves a failed delivery did not perform the one real pass.
        var calls = 0
        clock.nudge9079 = { calls++; throw IllegalStateException("controlled callback refusal") }
        clock.heard9075(mint, t0, "PRINT")
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals("an unchanged refusal is paced", 1, calls)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals("a refusal releases its handoff without consuming the actual-pass chance", 2, calls)
        assertEquals(0L, clock.decidedTotal9075())
        clock.decided9075(mint, t0 + 7_000, t0)
        assertArrayEquals(longArrayOf(t0, t0 + 7_000), clock.timing9087(mint))
    }

    @Test fun aLaterCallbackWithAnEarlierSourceTimeCannotReplaceTheFirstAcceptedClock() {
        clock.heard9075(mint, t0, "PRINT")
        clock.decided9075(mint, t0 + 3_000, t0)
        clock.decided9075(mint, t0 + 1_000, t0)
        assertArrayEquals(longArrayOf(t0, t0 + 3_000), clock.timing9087(mint))
        assertEquals(1L, clock.decidedTotal9075())
    }

    @Test fun aWaitingReadDoesNotSweepExpireOrNudgeEvenPastTheExpiryThreshold() {
        clock.heard9075(mint, t0, "PRINT")
        var nudges = 0
        clock.nudge9079 = { nudges++ }
        val at = t0 + clock.EXPIRE_MS_9075 + 1
        val snapshot = clock.waitingDiagnostics9309(256, Long.MAX_VALUE, { at }, { 0L })
        assertEquals(mint, snapshot.rows.single().mint)
        assertEquals(t0, snapshot.rows.single().heardAtMs)
        assertEquals("PRINT", snapshot.rows.single().source)
        assertEquals(clock.EXPIRE_MS_9075 + 1, snapshot.rows.single().ageAtSampleStartMs)
        assertFalse(snapshot.rows.single().nudgeMarkerPresent)
        assertEquals("ITERATION_END", snapshot.stopReason)
        assertEquals(1, snapshot.waitingPastTargetInInspected)
        assertEquals(1, map<Any>("open").size)
        assertTrue(map<Long>("resolved").isEmpty())
        assertEquals(0, nudges)
        assertEquals(0L, clock.decidedTotal9075())
    }

    @Test fun aWaitingNudgeMarkerDoesNotAssertCallbackSuccessOrADecision() {
        clock.heard9075(mint, t0, "PRINT")
        clock.nudge9079 = { throw IllegalStateException("controlled callback refusal") }
        clock.sweep9075(t0 + 1_000, true)
        val snapshot = clock.waitingDiagnostics9309(256, Long.MAX_VALUE, { t0 + 6_000 }, { 0L })
        assertTrue(snapshot.rows.single().nudgeMarkerPresent)
        assertEquals(0L, clock.decidedTotal9075())
        assertNull(clock.timing9087(mint))
    }

    @Test fun waitingRowsHaveAHardBoundAndUseTheExistingCaptureDeadline() {
        for (i in 0 until 300) clock.heard9075("B" + i.toString().padStart(39, '0'), t0, "PRINT")
        val bounded = clock.waitingDiagnostics9309(Int.MAX_VALUE, Long.MAX_VALUE, { t0 + 6_000 }, { 0L })
        assertEquals(256, bounded.rowLimit)
        assertEquals(256, bounded.rows.size)
        assertEquals(256, bounded.inspected)
        assertEquals("ROW_LIMIT", bounded.stopReason)
        assertEquals(300, map<Any>("open").size)
        val expiredBudget = clock.waitingDiagnostics9309(256, 100L, { t0 + 6_000 }, { 100L })
        assertEquals("TIME_BUDGET", expiredBudget.stopReason)
        assertEquals(0, expiredBudget.inspected)
        assertTrue(expiredBudget.rows.isEmpty())
        val zeroRows = clock.waitingDiagnostics9309(0, Long.MAX_VALUE, { t0 + 6_000 }, { 0L })
        assertEquals("ROW_LIMIT", zeroRows.stopReason)
        assertEquals(0, zeroRows.inspected)
    }

    @Test fun theWaitingReadHasItsOwnShortBudgetWithinTheCaptureDeadline() {
        for (i in 0 until 10) clock.heard9075("B" + i.toString().padStart(39, '0'), t0, "PRINT")
        var nowNs = -10_000_000L
        val snapshot = clock.waitingDiagnostics9309(256, Long.MAX_VALUE, { t0 + 6_000 },
            { nowNs += 10_000_000L; nowNs })
        assertEquals("TIME_BUDGET", snapshot.stopReason)
        assertEquals(2, snapshot.rows.size)
        assertEquals(2, snapshot.inspected)
        assertEquals(10, map<Any>("open").size)
    }

    @Test fun scanningYoungEntriesIsBoundedWithoutCopyingOrResolvingTheOpenMap() {
        clock.heard9075(mint, t0, "PRINT")
        val open = map<Any>("open")
        val heard = open[mint]!!
        // Simulate a weak concurrent-cap overshoot without invoking any persistence callback.
        for (i in 0 until 20_001) open["B" + i.toString().padStart(39, '0')] = heard
        val snapshot = clock.waitingDiagnostics9309(256, Long.MAX_VALUE, { t0 + 1_000 }, { 0L })
        assertEquals("SCAN_LIMIT", snapshot.stopReason)
        assertEquals(20_000, snapshot.inspected)
        assertEquals(0, snapshot.waitingPastTargetInInspected)
        assertTrue(snapshot.rows.isEmpty())
        assertEquals(20_002, open.size)
        assertTrue(map<Long>("resolved").isEmpty())
    }

    @Test fun aResolvedIteratorEntryIsOmittedWhenItsLiveIdentityNoLongerMatches() {
        clock.heard9075(mint, t0, "PRINT")
        var reads = 0
        val snapshot = clock.waitingDiagnostics9309(256, Long.MAX_VALUE, { t0 + 6_000 }, {
            reads++
            if (reads == 2) clock.decided9075(mint, t0 + 2_000, t0)
            0L
        })
        assertEquals(1, snapshot.inspected)
        assertEquals(1, snapshot.waitingPastTargetInInspected)
        assertEquals(1, snapshot.changedBeforeIdentityCheck)
        assertTrue(snapshot.rows.isEmpty())
        assertEquals("ITERATION_END", snapshot.stopReason)
        assertArrayEquals(longArrayOf(t0, t0 + 2_000), clock.timing9087(mint))
    }

    @Test fun aWaitingReadNeverWaitsForTheClockTransitionLock() {
        clock.heard9075(mint, t0, "PRINT")
        val snapshot = AtomicReference<HeardClock9075.WaitingSnapshot9309>()
        withTerminalBlocked { workers ->
            workers += worker("decision-held-at-publication") { clock.decided9075(mint, t0 + 1_000, t0) }
            awaitBlocked(workers.last())
            workers += worker("nonblocking-diagnostic-reader") {
                snapshot.set(clock.waitingDiagnostics9309(256, Long.MAX_VALUE, { t0 + 6_000 }, { 0L }))
            }
            workers.last().join(1_000)
            assertFalse("diagnostic read must not acquire an open-map bin lock", workers.last().isAlive)
        }
        assertNotNull(snapshot.get())
        assertEquals("ITERATION_END", snapshot.get().stopReason)
        assertEquals(1L, clock.decidedTotal9075())
    }

    @Test fun anExhaustedWeakIteratorCanStillMissAnInsertionDuringTheRead() {
        clock.heard9075(mint, t0, "PRINT")
        var reads = 0
        val snapshot = clock.waitingDiagnostics9309(256, Long.MAX_VALUE, { t0 + 6_000 }, {
            reads++
            if (reads == 3) clock.heard9075("B".repeat(40), t0, "PRINT")
            0L
        })
        assertEquals("ITERATION_END", snapshot.stopReason)
        assertEquals(1, snapshot.inspected)
        assertEquals(1, snapshot.rows.size)
        assertEquals(1, snapshot.openSizeBeforeApprox)
        assertEquals(2, snapshot.openSizeAfterApprox)
        assertEquals(2, map<Any>("open").size)
    }
}
