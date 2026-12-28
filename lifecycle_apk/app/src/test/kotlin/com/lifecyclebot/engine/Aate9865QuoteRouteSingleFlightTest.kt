package com.lifecyclebot.engine

import com.lifecyclebot.network.QuoteRouteRate9744
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** Real route worker, with only its provider read injected; no network is used. */
class Aate9865QuoteRouteSingleFlightTest {
    private val first = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
    private val second = "So11111111111111111111111111111111111111112"

    private fun await(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val until = System.nanoTime() + timeoutMs * 1_000_000L
        while (!condition() && System.nanoTime() < until) Thread.sleep(10)
        return condition()
    }

    @Test fun exactMintDemandDoesNotRepeatProviderReadWhileInFlight() {
        val q = QuoteRouteRate9744
        q.resetForTest9744()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = CopyOnWriteArrayList<List<String>>()
        try {
            q.readerForTest9744 = { batch ->
                calls.add(batch.toList())
                entered.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                batch.associateWith { 450.0 }
            }
            q.request9744(first, System.currentTimeMillis())
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(13_986) { q.request9744(first, System.currentTimeMillis()) }
            release.countDown()
            assertTrue(await(5_000) { q.statusLine9744().contains("priced=1") })
            // Baseline worker enqueues this exact mint again and calls it at its 2-second gap.
            Thread.sleep(2_300L)
            assertEquals(listOf(listOf(first)), calls.toList())
            assertTrue(q.statusLine9744().contains("coalesced9865=13986"))
            assertTrue(q.statusLine9744().contains("asks=1 batches=1"))
        } finally { release.countDown(); q.resetForTest9744() }
    }

    @Test fun unpricedAssetRetryDoesNotBlockIndependentFreshAssetOrFabricateRate() {
        val q = QuoteRouteRate9744
        q.resetForTest9744()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = CopyOnWriteArrayList<List<String>>()
        val observed = CopyOnWriteArrayList<Long>()
        try {
            q.readerForTest9744 = { batch ->
                calls.add(batch.toList())
                observed.add(System.nanoTime())
                if (calls.size == 1) {
                    entered.countDown()
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                    emptyMap()
                } else batch.associateWith { 250.0 }
            }
            q.request9744(first, System.currentTimeMillis())
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(100) { q.request9744(first, System.currentTimeMillis()) }
            q.request9744(second, System.currentTimeMillis())
            release.countDown()
            assertTrue(await(4_000) { q.statusLine9744().contains("unpriced=1") })
            assertTrue(q.rateSol9744(first, System.currentTimeMillis()).isNaN())
            assertTrue(await(4_500) { calls.size >= 2 })
            assertEquals(listOf(second), calls[1])
            assertTrue(await(8_000) { q.statusLine9744().contains("priced=2 unpriced=1") })
            assertEquals(listOf(listOf(first), listOf(second), listOf(first)), calls.toList())
            assertTrue("unpriced retry was paced", (observed[2] - observed[0]) / 1_000_000 >= 4_900L)
            assertTrue(q.statusLine9744().contains("retried9865=1"))
        } finally { release.countDown(); q.resetForTest9744() }
    }
}
