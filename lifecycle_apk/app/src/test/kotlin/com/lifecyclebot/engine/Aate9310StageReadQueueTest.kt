package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.StageReadQueue9310
import com.lifecyclebot.engine.truth.StageReadQueue9310.Declined
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class Aate9310StageReadQueueTest {
    private fun CountDownLatch.arrives() = assertTrue("worker completed", await(5, TimeUnit.SECONDS))

    @Test fun fullQueueReleasesRejectedClaimAndAcceptsItsRetryAfterWorkAdvances() {
        val active = CountDownLatch(1)
        val release = CountDownLatch(1)
        val next = CountDownLatch(1)
        val retried = CountDownLatch(1)
        val calls = AtomicInteger()
        val releasedClaims = AtomicInteger()
        StageReadQueue9310(capacity = 1).use { queue ->
            try {
                assertTrue(queue.offer({ true }, { fail("first task should run") }) {
                    active.countDown(); release.await(5, TimeUnit.SECONDS); calls.incrementAndGet(); true
                })
                active.arrives()
                assertTrue(queue.offer({ true }, { fail("queued task should run") }) {
                    calls.incrementAndGet(); next.countDown(); true
                })
                assertEquals(1, queue.pendingCount())
                assertFalse(queue.offer({ true }, {
                    assertEquals(Declined.FULL, it); releasedClaims.incrementAndGet()
                }) { fail("full queue must not run discarded work inline"); true })
                assertEquals(1, releasedClaims.get())
                assertEquals(1L, queue.declinedCount(Declined.FULL))
                release.countDown()
                next.arrives()
                assertTrue(queue.offer({ true }, { fail("released claim can retry") }) {
                    calls.incrementAndGet(); retried.countDown(); true
                })
                retried.arrives()
                assertEquals(3, calls.get())
                assertEquals(1, releasedClaims.get())
            } finally { release.countDown() }
        }
    }

    @Test fun expiredWaitingWorkReleasesItsClaimWithoutCallingProvider() {
        val clock = AtomicLong(1_000_000L)
        val active = CountDownLatch(1)
        val release = CountDownLatch(1)
        val expired = CountDownLatch(1)
        val done = CountDownLatch(1)
        val calls = AtomicInteger()
        StageReadQueue9310(capacity = 2, maxQueueAgeMs = 8_000L, clockNs = clock::get).use { queue ->
            try {
                queue.offer({ true }, { fail("active task started on time") }) {
                    active.countDown(); release.await(5, TimeUnit.SECONDS); true
                }
                active.arrives()
                queue.offer({ true }, { assertEquals(Declined.EXPIRED, it); expired.countDown() }) {
                    calls.incrementAndGet(); true
                }
                clock.addAndGet(8_000_000_000L)
                release.countDown()
                expired.arrives()
                assertEquals(0, calls.get())
                assertEquals(1L, queue.declinedCount(Declined.EXPIRED))
                assertTrue(queue.offer({ true }, { fail("fresh retry is timely") }) {
                    calls.incrementAndGet(); done.countDown(); true
                })
                done.arrives()
                assertEquals(1, calls.get())
            } finally { release.countDown() }
        }
    }

    @Test fun oldGenerationWaitingWorkCannotStartOnAReplacementRuntime() {
        val generation = AtomicLong(7L)
        val active = CountDownLatch(1)
        val release = CountDownLatch(1)
        val stale = CountDownLatch(1)
        val fresh = CountDownLatch(1)
        StageReadQueue9310(capacity = 2).use { queue ->
            try {
                queue.offer({ generation.get() == 7L }, { fail("first task already started") }) {
                    active.countDown(); release.await(5, TimeUnit.SECONDS); true
                }
                active.arrives()
                queue.offer({ generation.get() == 7L }, { assertEquals(Declined.STALE, it); stale.countDown() }) {
                    fail("retired generation cannot dispatch provider work"); true
                }
                generation.set(8L)
                release.countDown()
                stale.arrives()
                assertTrue(queue.offer({ generation.get() == 8L }, { fail("new runtime can request") }) {
                    fresh.countDown(); true
                })
                fresh.arrives()
            } finally { release.countDown() }
        }
    }

    @Test fun providerRefusalAndExceptionEachReleaseExactlyOneClaim() {
        val refused = CountDownLatch(1)
        val failed = CountDownLatch(1)
        val released = AtomicInteger()
        StageReadQueue9310(capacity = 2).use { queue ->
            queue.offer({ true }, {
                assertEquals(Declined.NOT_SCHEDULED, it); released.incrementAndGet(); refused.countDown()
            }) { false }
            refused.arrives()
            queue.offer({ true }, {
                assertEquals(Declined.FAILED, it); released.incrementAndGet(); failed.countDown()
            }) { throw IllegalStateException("provider admission unavailable") }
            failed.arrives()
            assertEquals(2, released.get())
            assertEquals(1L, queue.declinedCount(Declined.NOT_SCHEDULED))
            assertEquals(1L, queue.declinedCount(Declined.FAILED))
        }
    }

}
