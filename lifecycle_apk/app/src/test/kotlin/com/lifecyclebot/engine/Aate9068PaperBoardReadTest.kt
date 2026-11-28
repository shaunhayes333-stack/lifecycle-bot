package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class Aate9068PaperBoardReadTest {
    @Test fun concurrentReadersShareOnlyTheSameLimitAndRevision() {
        val reads = PaperBoardReads9067<Int>()
        val count = AtomicInteger()
        val pool = Executors.newFixedThreadPool(3)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val first = pool.submit<Int> {
                reads.read(1500, 2) {
                    count.incrementAndGet()
                    entered.countDown()
                    check(release.await(3, TimeUnit.SECONDS))
                    17
                }
            }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val waiting = java.util.concurrent.atomic.AtomicReference<Thread>()
            val second = pool.submit<Int> {
                waiting.set(Thread.currentThread())
                reads.read(1500, 2) { count.incrementAndGet(); 18 }
            }
            assertEquals(20, reads.read(2500, 2) { 20 })
            assertEquals(21, reads.read(1500, 3) { 21 })
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (waiting.get()?.state != Thread.State.TIMED_WAITING && System.nanoTime() < end) Thread.yield()
            release.countDown()
            assertEquals(17, first.get(3, TimeUnit.SECONDS))
            assertEquals(17, second.get(3, TimeUnit.SECONDS))
            assertEquals(1, count.get())
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }
}
