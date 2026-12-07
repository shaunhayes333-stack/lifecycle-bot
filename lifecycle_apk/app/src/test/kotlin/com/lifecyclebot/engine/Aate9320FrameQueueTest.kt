package com.lifecyclebot.engine

import com.lifecyclebot.network.LatestFrameQueue9320
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9320FrameQueueTest {
    @Test fun existing_oldest_overload_policy_keeps_newest_frames_in_order_and_counts_exactly() {
        val dropped = AtomicInteger()
        val q = LatestFrameQueue9320<Int>(3) { dropped.incrementAndGet() }
        repeat(10) { q.offer(it) }
        assertEquals(3, q.size); assertEquals(7, dropped.get())
        assertEquals(listOf(7,8,9), List(3) { q.take() })
    }
    @Test fun concurrent_producers_cannot_exceed_the_existing_capacity_or_fabricate_drops() {
        val dropped = AtomicInteger()
        val q = LatestFrameQueue9320<Int>(4096) { dropped.incrementAndGet() }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val jobs = (0 until 8).map { producer -> pool.submit {
                check(start.await(5, TimeUnit.SECONDS))
                repeat(2048) { n -> q.offer(producer * 2048 + n) }
            } }
            start.countDown(); jobs.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(4096, q.size); assertEquals(8 * 2048 - 4096, dropped.get())
            assertEquals(4096, List(4096) { q.take() }.toSet().size)
        } finally { pool.shutdownNow(); check(pool.awaitTermination(5, TimeUnit.SECONDS)) }
    }
    @Test fun consuming_available_frames_does_not_count_an_eviction() {
        val dropped = AtomicInteger()
        val q = LatestFrameQueue9320<Int>(1) { dropped.incrementAndGet() }
        repeat(100) { q.offer(it); assertEquals(it, q.take()) }
        assertEquals(0, q.size); assertEquals(0, dropped.get())
    }
}
