package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PoolReadOrder9527
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class Aate9527PoolReadOrderTest {
    @Test fun anOlderAnswerCannotReplaceANewerAcceptedReserve() {
        val order = PoolReadOrder9527()
        var at = Long.MIN_VALUE
        var value = 0
        fun publish(time: Long, amount: Int) = order.accept("full-mint-A", time, { at }, { false }) {
            at = time; value = amount; true
        }
        assertTrue(publish(2_000L, 60))
        assertFalse(publish(1_000L, 1))
        assertEquals(60, value)
        assertEquals(2_000L, at)
    }

    @Test fun invalidNewerDataCannotVetoAValidOlderObservation() {
        val order = PoolReadOrder9527()
        var at = Long.MIN_VALUE
        assertFalse(order.accept("full-mint-A", 2_000L, { at }, { false }) { false })
        assertTrue(order.accept("full-mint-A", 1_000L, { at }, { false }) { at = 1_000L; true })
        assertEquals(1_000L, at)
    }

    @Test fun simultaneousPublicationsOfTheSameMintCannotRaceTheFreshnessCheck() {
        val order = PoolReadOrder9527()
        val at = AtomicLong(Long.MIN_VALUE)
        val newerEntered = CountDownLatch(1)
        val releaseNewer = CountDownLatch(1)
        val olderTried = CountDownLatch(1)
        val olderDone = CountDownLatch(1)
        val newer = Thread {
            order.accept("same-full-mint", 2_000L, at::get, { false }) {
                newerEntered.countDown()
                check(releaseNewer.await(3, TimeUnit.SECONDS))
                at.set(2_000L); true
            }
        }
        val older = Thread {
            olderTried.countDown()
            order.accept("same-full-mint", 1_000L, at::get, { false }) { at.set(1_000L); true }
            olderDone.countDown()
        }
        try {
            newer.start()
            assertTrue(newerEntered.await(2, TimeUnit.SECONDS))
            older.start()
            assertTrue(olderTried.await(2, TimeUnit.SECONDS))
            assertFalse(olderDone.await(100, TimeUnit.MILLISECONDS))
        } finally {
            releaseNewer.countDown()
            newer.join(3_000L); older.join(3_000L)
        }
        assertFalse(newer.isAlive || older.isAlive)
        assertEquals(2_000L, at.get())
    }
}
