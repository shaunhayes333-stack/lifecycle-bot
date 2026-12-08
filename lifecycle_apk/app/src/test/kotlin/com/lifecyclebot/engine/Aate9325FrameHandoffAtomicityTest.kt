package com.lifecyclebot.engine

import com.lifecyclebot.network.LatestFrameQueue9320
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class Aate9325FrameHandoffAtomicityTest {
    @Test fun capacityDecisionEvictionAndReplacementFormOneQueueWrite() {
        val evictionStarted = CountDownLatch(1)
        val releaseEviction = CountDownLatch(1)
        val consumerStarted = CountDownLatch(1)
        val dropped = AtomicInteger()
        val queue = LatestFrameQueue9320<Int>(2) {
            dropped.incrementAndGet(); evictionStarted.countDown()
            check(releaseEviction.await(3, TimeUnit.SECONDS))
        }
        queue.offer(1); queue.offer(2)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val writer = pool.submit { queue.offer(3) }
            assertTrue(evictionStarted.await(3, TimeUnit.SECONDS))
            val reader = pool.submit<Int> { consumerStarted.countDown(); queue.take() }
            assertTrue(consumerStarted.await(3, TimeUnit.SECONDS))
            assertThrows(TimeoutException::class.java) { reader.get(100, TimeUnit.MILLISECONDS) }
            releaseEviction.countDown()
            writer.get(3, TimeUnit.SECONDS)
            assertEquals(2, reader.get(3, TimeUnit.SECONDS).toInt())
            assertEquals(3, queue.take())
            assertEquals(1, dropped.get())
        } finally {
            releaseEviction.countDown(); pool.shutdownNow()
            assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS))
        }
    }

    @Test fun aConsumerThatAlreadyFreedCapacityKeepsTheNextValidFrame() {
        val dropped = AtomicInteger()
        val queue = LatestFrameQueue9320<Int>(2) { dropped.incrementAndGet() }
        repeat(1000) { index ->
            queue.offer(index * 3); queue.offer(index * 3 + 1)
            assertEquals(index * 3, queue.take())
            queue.offer(index * 3 + 2)
            assertEquals(index * 3 + 1, queue.take())
            assertEquals(index * 3 + 2, queue.take())
        }
        assertEquals(0, dropped.get())
    }

    @Test fun blockedTakeIsInterruptibleAndDoesNotConsumeTheFollowingFrame() {
        val queue = LatestFrameQueue9320<Int>(2) { fail("empty queue cannot evict") }
        val started = CountDownLatch(1)
        val result = AtomicReference<Throwable?>()
        val reader = Thread {
            started.countDown()
            try { queue.take(); result.set(AssertionError("empty read unexpectedly completed")) }
            catch (failure: Throwable) { result.set(failure) }
        }
        reader.start()
        try {
            assertTrue(started.await(3, TimeUnit.SECONDS))
            reader.interrupt(); reader.join(3000)
            assertFalse(reader.isAlive)
            assertTrue(result.get() is InterruptedException)
            queue.offer(7)
            assertEquals(7, queue.take())
        } finally { reader.interrupt(); reader.join(3000) }
    }

    @Test fun waitingTakeWakesForTheOriginalPayloadAndArrivalClock() {
        val queue = LatestFrameQueue9320<Pair<String, Long>>(4096) { fail("queue is below capacity") }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val reader = pool.submit<Pair<String, Long>> { queue.take() }
            assertThrows(TimeoutException::class.java) { reader.get(100, TimeUnit.MILLISECONDS) }
            queue.offer("original-frame" to 1_796_651_980_877L)
            assertEquals("original-frame" to 1_796_651_980_877L, reader.get(3, TimeUnit.SECONDS))
            assertEquals(0, queue.size)
        } finally { pool.shutdownNow(); assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS)) }
    }

    @Test fun invalidCapacityRemainsRejected() {
        assertThrows(IllegalArgumentException::class.java) { LatestFrameQueue9320<Int>(0) {} }
        assertThrows(IllegalArgumentException::class.java) { LatestFrameQueue9320<Int>(-1) {} }
    }

    @Test fun nullFrameCannotEvictAValidFrameOrChangeTheCounter() {
        val dropped = AtomicInteger()
        val queue = LatestFrameQueue9320<Int?>(1) { dropped.incrementAndGet() }
        queue.offer(17)
        assertThrows(NullPointerException::class.java) { queue.offer(null) }
        assertEquals(0, dropped.get())
        assertEquals(1, queue.size)
        assertEquals(17, queue.take())
    }
}
