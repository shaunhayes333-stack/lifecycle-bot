package com.lifecyclebot.perps

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

/** The actual MajorTape submission owner with an explicit, never-network executor boundary. */
class Aate9325MajorTapeRefreshTest {
    private val asked = ConcurrentHashMap<String, Long>()
    private val active = ConcurrentHashMap<String, Any>()
    private val jobs = ConcurrentLinkedQueue<Runnable>()
    private val queue = Executor { jobs.add(it) }
    private val runs = AtomicInteger()
    private fun request(at: Long, symbol: String = "SOL", executor: Executor = queue, work: () -> Unit = { runs.incrementAndGet(); Unit }) =
        MajorTape8910.submitRefresh9325(symbol, at, 300_000L, asked, active, executor, work)

    @Test fun expired_ttl_does_not_duplicate_a_still_queued_request() {
        request(1_000L)
        request(301_000L)
        request(601_000L)
        assertEquals(1, jobs.size)
        assertEquals(1_000L, asked["SOL"])
        jobs.remove().run()
        assertEquals(1, runs.get())
        assertTrue(active.isEmpty())
    }

    @Test fun completion_allows_the_next_due_refresh() {
        request(1_000L); jobs.remove().run()
        request(301_000L)
        assertEquals(1, jobs.size)
        jobs.remove().run()
        assertEquals(2, runs.get())
    }

    @Test fun completed_refresh_keeps_the_original_cooldown() {
        request(1_000L); jobs.remove().run()
        request(1_000L); request(300_999L)
        assertTrue(jobs.isEmpty())
        assertEquals(1_000L, asked["SOL"])
        assertTrue(active.isEmpty())
    }

    @Test fun rejected_submission_releases_clock_and_claim_for_retry() {
        request(1_000L, executor = Executor { throw RejectedExecutionException("test") })
        assertTrue(active.isEmpty()); assertTrue(asked.isEmpty())
        request(1_000L)
        assertEquals(1, jobs.size)
    }

    @Test fun failing_work_releases_claim_but_keeps_attempt_cooldown() {
        request(1_000L, work = { throw IllegalStateException("test I/O failure") })
        try { jobs.remove().run(); fail("work failure must propagate to its executor") } catch (_: IllegalStateException) {}
        assertTrue(active.isEmpty()); assertEquals(1_000L, asked["SOL"])
        request(301_000L)
        assertEquals(1, jobs.size)
    }

    @Test fun different_symbols_and_source_families_keep_independent_requests() {
        request(1_000L, "SOL"); request(1_000L, "BTC")
        val derivativesAsked = ConcurrentHashMap<String, Long>()
        val derivativesActive = ConcurrentHashMap<String, Any>()
        MajorTape8910.submitRefresh9325("SOL", 1_000L, 900_000L, derivativesAsked, derivativesActive, queue) {}
        assertEquals(3, jobs.size)
        assertEquals(2, active.size); assertEquals(1, derivativesActive.size)
    }

    @Test fun simultaneous_readers_enqueue_only_one_refresh() {
        val ready = CountDownLatch(8)
        val start = CountDownLatch(1)
        val workers = (1..8).map { Thread { ready.countDown(); check(start.await(3, TimeUnit.SECONDS)); request(1_000L) }.apply { start() } }
        try { assertTrue(ready.await(3, TimeUnit.SECONDS)) } finally {
            start.countDown(); workers.forEach { it.join(3_000L) }
        }
        assertTrue(workers.none { it.isAlive })
        assertEquals(1, jobs.size)
        assertEquals(1, active.size)
    }
}
