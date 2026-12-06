package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchpadMigration8911
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Actual migration-owner boundaries: overload must retain retryability without manufacturing a migration proof. */
class Aate9311MigrationReadLifecycleTest {
    private val owner = LaunchpadMigration8911
    private val at = 1_000_000L
    private val reread = LaunchpadMigration8911.REREAD_MS_8911

    @Before fun reset() = owner.resetForTest8911()
    @After fun cleanup() = owner.resetForTest8911()

    @Test fun saturatedProductionExecutorReturnsThePoolForRetry() {
        val executor = owner.newReadExecutor9311()
        val running = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(17)
        val reads = Collections.synchronizedList(mutableListOf<String>())
        val read: (String, String) -> Unit = { mint, pool ->
            try {
                if (pool == "pool0") {
                    running.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
                reads.add("$mint|$pool")
            } finally { finished.countDown() }
        }
        try {
            assertTrue(owner.enqueueRead9311("mint0", "pool0", at, executor::execute, read) { at })
            assertTrue(running.await(5, TimeUnit.SECONDS))
            for (i in 1..16) assertTrue(owner.enqueueRead9311("mint$i", "pool$i", at, executor::execute, read) { at })
            assertEquals(16, executor.queue.size)
            repeat(2) {
                assertFalse("a rejected retry neither reads nor owns the pool", owner.enqueueRead9311(
                    "fullMintForMigration", "saturatedPool", at, executor::execute, read) { at })
            }
            assertEquals(16, executor.queue.size)
            assertTrue(owner.statusLine8911().contains("pending9311=17 queueRejected9311=2"))
            assertTrue("queue admission is never a migration proof", owner.statusLine8911().contains("known=0 "))
            release.countDown()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            val retryFinished = CountDownLatch(1)
            assertTrue("the rejected mint retries immediately once capacity is available", owner.enqueueRead9311(
                "fullMintForMigration", "saturatedPool", at + 1, executor::execute,
                { mint, pool -> reads.add("$mint|$pool"); retryFinished.countDown() }) { at + 1 })
            assertTrue(retryFinished.await(5, TimeUnit.SECONDS))
            assertEquals(1, reads.count { it == "fullMintForMigration|saturatedPool" })
            assertFalse("the completed RPC now owns its normal cooldown", owner.enqueueRead9311(
                "fullMintForMigration", "saturatedPool", at + 2, executor::execute, read) { at + 2 })
        } finally {
            release.countDown()
            executor.shutdown()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun queuedDuplicateAndCooldownTrackTheActualRead() {
        val pending = mutableListOf<Runnable>()
        val reads = AtomicInteger()
        val submit: (Runnable) -> Unit = { pending.add(it) }
        val read: (String, String) -> Unit = { _, _ -> reads.incrementAndGet() }
        assertTrue(owner.enqueueRead9311("mint", "pool", at, submit, read) { at + 20_000L })
        assertFalse(owner.enqueueRead9311("mint", "pool", at + 1, submit, read) { at + 1 })
        assertEquals(1, pending.size)
        assertEquals(0, reads.get())
        pending.single().run()
        assertEquals(1, reads.get())
        assertFalse("enqueue time cannot spend part of the provider cooldown", owner.enqueueRead9311(
            "mint", "pool", at + reread, submit, read) { at + reread })
        assertTrue(owner.enqueueRead9311("mint", "pool", at + 20_000L + reread, submit, read) { at + 20_000L + reread })
        pending.last().run()
        assertEquals(2, reads.get())
    }

    @Test fun failedProviderReleasesTheClaimButKeepsNormalCooldown() {
        val reads = AtomicInteger()
        val runNow: (Runnable) -> Unit = { it.run() }
        val failing: (String, String) -> Unit = { _, _ -> reads.incrementAndGet(); error("provider unavailable") }
        assertTrue(owner.enqueueRead9311("mint", "pool", at, runNow, failing) { at })
        assertTrue(owner.statusLine8911().contains("pending9311=0"))
        repeat(10) {
            assertFalse(owner.enqueueRead9311("mint", "pool", at + it + 1, runNow, failing) { at + it + 1 })
        }
        assertEquals(1, reads.get())
        assertTrue(owner.enqueueRead9311("mint", "pool", at + reread, runNow, failing) { at + reread })
        assertEquals(2, reads.get())
        assertTrue("failure cannot declare the asset graduated", owner.statusLine8911().contains("known=0 "))
    }

    @Test fun rejectedOldSubmissionCannotClearANewerClaim() {
        val pending = mutableListOf<Runnable>()
        val reads = mutableListOf<String>()
        val read: (String, String) -> Unit = { mint, _ -> reads.add(mint) }
        assertFalse(owner.enqueueRead9311("oldMint", "pool", at, {
            owner.resetForTest8911() // a new owner replaces the obsolete queued generation
            assertTrue(owner.enqueueRead9311("newMint", "pool", at + 1, { pending.add(it) }, read) { at + 1 })
            throw RejectedExecutionException("old dispatcher rejected")
        }, read) { at })
        assertFalse("rejection must not release the newer claim", owner.enqueueRead9311(
            "thirdMint", "pool", at + 2, { pending.add(it) }, read) { at + 2 })
        pending.single().run()
        assertEquals(listOf("newMint"), reads)
        assertTrue(owner.statusLine8911().contains("pending9311=0"))
    }

    @Test fun obsoleteQueuedTaskCannotReadOrReleaseNewerOwner() {
        val old = mutableListOf<Runnable>()
        val current = mutableListOf<Runnable>()
        val reads = mutableListOf<String>()
        val read: (String, String) -> Unit = { mint, _ -> reads.add(mint) }
        assertTrue(owner.enqueueRead9311("oldMint", "pool", at, { old.add(it) }, read) { at })
        owner.resetForTest8911()
        assertTrue(owner.enqueueRead9311("newMint", "pool", at + 1, { current.add(it) }, read) { at + 1 })
        old.single().run()
        assertTrue(reads.isEmpty())
        assertFalse(owner.enqueueRead9311("thirdMint", "pool", at + 2, { current.add(it) }, read) { at + 2 })
        current.single().run()
        assertEquals(listOf("newMint"), reads)
    }

    @Test fun simultaneousSamePoolRequestsReserveOneRead() {
        val threads = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val pending = Collections.synchronizedList(mutableListOf<Runnable>())
        val reads = AtomicInteger()
        try {
            val calls = (1..32).map {
                threads.submit<Boolean> {
                    check(start.await(5, TimeUnit.SECONDS))
                    owner.enqueueRead9311("mint", "pool", at, { task -> pending.add(task) }, { _, _ -> reads.incrementAndGet() }) { at }
                }
            }
            start.countDown()
            assertEquals(1, calls.count { it.get(5, TimeUnit.SECONDS) })
            assertEquals(1, pending.size)
            pending.single().run()
            assertEquals(1, reads.get())
        } finally {
            start.countDown()
            threads.shutdownNow()
            assertTrue(threads.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun queuedTaskWhoseSubmitThrowsCannotRunOrClearItsReplacement() {
        val orphan = mutableListOf<Runnable>()
        val pending = mutableListOf<Runnable>()
        val reads = mutableListOf<String>()
        val read: (String, String) -> Unit = { mint, _ -> reads.add(mint) }
        assertFalse(owner.enqueueRead9311("oldMint", "pool", at, {
            orphan.add(it)
            throw IllegalStateException("worker start failed after queue insertion")
        }, read) { at })
        assertTrue(owner.enqueueRead9311("newMint", "pool", at + 1, { pending.add(it) }, read) { at + 1 })
        orphan.single().run()
        assertTrue(reads.isEmpty())
        assertFalse("the cancelled orphan cannot release the accepted owner", owner.enqueueRead9311(
            "thirdMint", "pool", at + 2, { pending.add(it) }, read) { at + 2 })
        pending.single().run()
        assertEquals(listOf("newMint"), reads)
    }

    @Test fun submitFailureAfterWorkerStartsLeavesThatWorkerInControl() {
        val running = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val reads = AtomicInteger()
        var worker: Thread? = null
        try {
            assertTrue("a task already started is accepted even if dispatch subsequently throws", owner.enqueueRead9311(
                "mint", "pool", at, { task ->
                    worker = Thread { try { task.run() } finally { finished.countDown() } }.apply { start() }
                    check(running.await(5, TimeUnit.SECONDS))
                    throw IllegalStateException("worker start failed after another worker dequeued")
                }, { _, _ -> reads.incrementAndGet() }) {
                // Pause after the pending -> running handoff, before the provider cooldown has been recorded.
                running.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                at
            })
            assertTrue(owner.statusLine8911().contains("pending9311=1 queueRejected9311=0"))
            assertFalse("submission cleanup cannot release a running owner's claim", owner.enqueueRead9311(
                "duplicate", "pool", at + 1, { it.run() }, { _, _ -> reads.incrementAndGet() }) { at + 1 })
            release.countDown()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(1, reads.get())
            assertTrue(owner.statusLine8911().contains("pending9311=0"))
            assertFalse(owner.enqueueRead9311("mint", "pool", at + 2, { it.run() }, { _, _ -> reads.incrementAndGet() }) { at + 2 })
        } finally {
            release.countDown()
            worker?.join(5_000L)
            assertFalse(worker?.isAlive == true)
        }
    }
}
