package com.lifecyclebot.engine

import com.lifecyclebot.network.HistoryHydrationScheduler9320
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.RejectedExecutionException
import org.junit.Assert.*
import org.junit.Test

class Aate9320HistoryHydrationTest {
    private val completed = ConcurrentHashMap<String, Long>()
    private val work = ArrayBlockingQueue<Runnable>(1)
    private val reads = mutableListOf<String>()
    private var failures = 0
    private var failRead = false
    private fun scheduler() = HistoryHydrationScheduler9320(completed,
        { last, now -> last == null || now - last >= 30L * 60_000L },
        { if (!work.offer(it)) throw RejectedExecutionException("full") },
        { mint, _ -> if (failRead) error("storage unavailable") else reads.add(mint) },
        { failures++ })

    @Test fun accepted_work_is_not_marked_completed_before_its_actual_read() {
        val owner = scheduler()
        assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintA", 100L))
        assertNull(completed["MintA"])
        work.remove().run()
        assertEquals(listOf("MintA"), reads)
        assertEquals(100L, completed["MintA"])
        assertEquals(HistoryHydrationScheduler9320.Admission.NOT_DUE, owner.request("MintA", 101L))
    }

    @Test fun full_queue_preserves_accepted_history_and_leaves_rejected_mint_due() {
        val owner = scheduler()
        owner.request("MintA", 100L)
        assertEquals(HistoryHydrationScheduler9320.Admission.DEFERRED, owner.request("MintB", 101L))
        assertNull(completed["MintB"])
        work.remove().run()
        assertEquals(listOf("MintA"), reads)
        assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintB", 102L))
        work.remove().run()
        assertEquals(listOf("MintA", "MintB"), reads)
    }

    @Test fun duplicate_asks_share_one_queued_or_running_read() {
        val owner = scheduler()
        owner.request("MintA", 100L)
        repeat(100) { assertEquals(HistoryHydrationScheduler9320.Admission.IN_FLIGHT, owner.request("MintA", 101L)) }
        assertEquals(1, work.size)
        work.remove().run()
        assertEquals(1, reads.size)
    }

    @Test fun failed_read_releases_claim_without_poisoning_success_cooldown() {
        val owner = scheduler()
        failRead = true
        owner.request("MintA", 100L)
        work.remove().run()
        assertEquals(1, failures)
        assertNull(completed["MintA"])
        failRead = false
        assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintA", 101L))
        work.remove().run()
        assertEquals(101L, completed["MintA"])
    }

    @Test fun successful_read_retains_the_existing_thirty_minute_cadence() {
        val owner = scheduler()
        owner.request("MintA", 100L); work.remove().run()
        assertEquals(HistoryHydrationScheduler9320.Admission.NOT_DUE, owner.request("MintA", 1_800_099L))
        assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintA", 1_800_100L))
    }

    @Test fun enqueue_then_throw_cancels_only_unstarted_work_and_preserves_its_replacement_claim() {
        val jobs = mutableListOf<Runnable>()
        var first = true
        val owner = HistoryHydrationScheduler9320(completed, { last, _ -> last == null },
            { job -> jobs.add(job); if (first) { first = false; throw RejectedExecutionException("queued before factory failure") } },
            { mint, _ -> reads.add(mint) }, { failures++ })
        assertEquals(HistoryHydrationScheduler9320.Admission.DEFERRED, owner.request("MintA", 100L))
        assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintA", 101L))
        jobs[0].run()
        assertTrue("the unaccepted orphan must never read", reads.isEmpty())
        assertNull(completed["MintA"])
        assertEquals(HistoryHydrationScheduler9320.Admission.IN_FLIGHT, owner.request("MintA", 102L))
        jobs[1].run()
        assertEquals(listOf("MintA"), reads); assertEquals(101L, completed["MintA"])
    }

    @Test fun running_then_throw_retains_the_running_owner_until_its_completion() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val n = AtomicInteger(); val failed = AtomicInteger()
        var worker: Thread? = null
        val owner = HistoryHydrationScheduler9320(completed, { last, _ -> last == null },
            { job -> worker = Thread(job).also { it.start() }; check(entered.await(5, TimeUnit.SECONDS));
                throw RejectedExecutionException("started before executor failure") },
            { _, _ -> n.incrementAndGet(); entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) },
            { failed.incrementAndGet() })
        try {
            assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintA", 100L))
            assertEquals(HistoryHydrationScheduler9320.Admission.IN_FLIGHT, owner.request("MintA", 101L))
            assertNull(completed["MintA"]); assertEquals(1, n.get())
        } finally { release.countDown(); worker?.join(5_000) }
        assertEquals(100L, completed["MintA"]); assertEquals(0, failed.get())
    }

    @Test fun completed_then_enqueue_throw_preserves_the_completed_acknowledgement() {
        val owner = HistoryHydrationScheduler9320(completed, { last, _ -> last == null },
            { job -> job.run(); throw RejectedExecutionException("completed before executor return") },
            { mint, _ -> reads.add(mint) }, { failures++ })
        assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintA", 100L))
        assertEquals(100L, completed["MintA"])
        assertEquals(HistoryHydrationScheduler9320.Admission.NOT_DUE, owner.request("MintA", 101L))
        assertEquals(1, reads.size)
    }

    @Test fun fatal_worker_start_error_releases_only_the_unstarted_claim_and_propagates() {
        var first = true
        val owner = HistoryHydrationScheduler9320(completed, { last, _ -> last == null },
            { job -> if (first) { first = false; throw AssertionError("worker factory error") } else work.add(job) },
            { mint, _ -> reads.add(mint) }, { failures++ })
        val thrown = try { owner.request("MintA", 100L); null } catch (error: AssertionError) { error }
        assertNotNull("start error must propagate", thrown)
        assertEquals("worker factory error", thrown!!.message)
        assertEquals(HistoryHydrationScheduler9320.Admission.ACCEPTED, owner.request("MintA", 101L))
        work.remove().run(); assertEquals(101L, completed["MintA"])
    }
}
