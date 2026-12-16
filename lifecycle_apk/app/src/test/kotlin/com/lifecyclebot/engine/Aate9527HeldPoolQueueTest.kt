package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PoolReadQueue9527
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.RejectedExecutionException

/** Exercises the production queue owner. Real PoolBatch workers and RPC waits are covered by the CI latch witness. */
class Aate9527HeldPoolQueueTest {
    private class Scheduler {
        val tasks = ArrayDeque<Pair<Runnable, Long>>()
        var reject = false
        fun schedule(task: Runnable, delay: Long) {
            if (reject) throw RejectedExecutionException("controlled rejection")
            tasks.addLast(task to delay)
        }
        fun runNext() { tasks.removeFirst().first.run() }
    }

    private class Fixture(heldCapacity: Int = 2, backgroundCapacity: Int = 3, batchSize: Int = 2) {
        val background = Scheduler()
        val held = Scheduler()
        val reads = mutableListOf<Pair<String, List<String>>>()
        val done = mutableListOf<String>()
        var duringRead: (List<Pair<String, List<String>>>) -> Unit = {}
        val queue = PoolReadQueue9527(background::schedule, held::schedule,
            read = { reads.addAll(it); duringRead(it) }, finished = { done.add(it) },
            heldCapacity = heldCapacity, backgroundCapacity = backgroundCapacity, backgroundBatchSize = batchSize)
        fun background(mint: String) = queue.enqueue(mint, listOf("pool-$mint"))
        fun held(mint: String) = queue.enqueue(mint, listOf("pool-$mint"), heldPriority = true)
    }

    @Test fun queuedPromotionMovesTheSameMintAndCompletesExactlyOnce() {
        val f = Fixture()
        assertTrue(f.background("mint-A"))
        assertEquals(PoolReadQueue9527.Promotion.PROMOTED, f.queue.promote("mint-A"))
        assertEquals(2_000L, f.background.tasks.single().second)
        assertEquals(250L, f.held.tasks.single().second)
        assertEquals(0, f.queue.snapshot().pending)
        f.held.runNext()
        f.background.runNext()
        assertEquals(listOf("mint-A" to listOf("pool-mint-A")), f.reads)
        assertEquals(listOf("mint-A"), f.done)
    }

    @Test fun aFullHeldQueueCannotDeleteAnAcceptedBackgroundRead() {
        val f = Fixture(heldCapacity = 1)
        assertTrue(f.held("held-A"))
        assertTrue(f.background("queued-B"))
        assertEquals(PoolReadQueue9527.Promotion.CAPACITY, f.queue.promote("queued-B"))
        assertFalse(f.held("queued-B"))
        assertEquals(1, f.queue.snapshot().pending)
        f.held.runNext(); f.background.runNext()
        assertEquals(listOf("held-A", "queued-B"), f.done)
        assertEquals(2, f.reads.size)
    }

    @Test fun rejectedHeldSchedulingPreservesTheBackgroundOwner() {
        val f = Fixture()
        assertTrue(f.background("queued-A"))
        f.held.reject = true
        assertEquals(PoolReadQueue9527.Promotion.SCHEDULER_REJECTED, f.queue.promote("queued-A"))
        assertEquals(1, f.queue.snapshot().pending)
        assertEquals(0, f.queue.snapshot().heldPending)
        f.background.runNext()
        assertEquals(listOf("queued-A"), f.done)
    }

    @Test fun anInitialSchedulingRejectionDoesNotTakeCompletionOwnership() {
        val f = Fixture()
        f.held.reject = true
        assertFalse(f.held("held-A"))
        assertEquals(0, f.queue.snapshot().heldPending)
        assertTrue(f.done.isEmpty())
        // The caller can use its existing analytics/per-mint fallback with the same in-flight ownership.
        assertTrue(f.background("held-A"))
        f.background.runNext()
        assertEquals(listOf("held-A"), f.done)
    }

    @Test fun anActiveReadIsJoinedInsteadOfDuplicatedOrRequeued() {
        val f = Fixture()
        assertTrue(f.background("active-A"))
        f.duringRead = {
            assertEquals(PoolReadQueue9527.Promotion.ACTIVE, f.queue.promote("active-A"))
            assertTrue(f.held("active-A"))
            assertTrue(f.held.tasks.isEmpty())
            assertEquals(0, f.queue.snapshot().heldPending)
            assertTrue(f.done.isEmpty())
        }
        f.background.runNext()
        assertEquals(listOf("active-A"), f.done)
        assertEquals(1, f.reads.size)
        assertEquals(PoolReadQueue9527.Promotion.NOT_QUEUED, f.queue.promote("active-A"))
    }

    @Test fun acceptedWorkIsReleasedIfSchedulingTheNextDrainFails() {
        val f = Fixture(batchSize = 1)
        assertTrue(f.background("first"))
        assertTrue(f.background("second"))
        f.duringRead = { f.background.reject = true }
        f.background.runNext()
        assertEquals(listOf("first", "second"), f.done)
        assertEquals(listOf("first"), f.reads.map { it.first })
        assertEquals(0, f.queue.snapshot().pending)
        f.background.reject = false; f.duringRead = {}
        assertTrue(f.background("second"))
        f.background.runNext()
        assertEquals(listOf("first", "second", "second"), f.done)
    }

    @Test fun aProviderFailureStillCompletesEveryMintInItsBatch() {
        val f = Fixture()
        assertTrue(f.held("one")); assertTrue(f.held("two"))
        f.duringRead = { throw IllegalStateException("controlled RPC failure") }
        f.held.runNext()
        assertEquals(listOf("one", "two"), f.done)
        assertEquals(0, f.queue.snapshot().heldPending)
        f.duringRead = {}
        assertTrue(f.held("one"))
        f.held.runNext()
        assertEquals(listOf("one", "two", "one"), f.done)
    }

    @Test fun queuesAreBoundedAndCoalescingPreservesTheFullMintAndPoolList() {
        val f = Fixture(heldCapacity = 1, backgroundCapacity = 1)
        assertTrue(f.background("same-prefix-full-A"))
        assertFalse(f.background("same-prefix-full-B"))
        assertTrue(f.held("same-prefix-full-B"))
        assertFalse(f.held("same-prefix-full-C"))
        assertTrue(f.queue.enqueue("same-prefix-full-B", listOf("new-pool", "second-pool")))
        assertEquals(PoolReadQueue9527.Promotion.ALREADY_HELD, f.queue.promote("same-prefix-full-B"))
        assertEquals(1, f.held.tasks.size)
        f.held.runNext(); f.background.runNext()
        assertEquals(listOf("same-prefix-full-B" to listOf("new-pool", "second-pool"),
            "same-prefix-full-A" to listOf("pool-same-prefix-full-A")), f.reads)
    }
}
