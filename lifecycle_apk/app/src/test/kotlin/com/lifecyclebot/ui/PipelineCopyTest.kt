package com.lifecyclebot.ui

import java.util.concurrent.CountDownLatch
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.*
import org.junit.Test

class PipelineCopyTest {
    @Test fun oneBuilderThroughWatchdogRetryAndActivityRecreation() {
        val copy = PipelineCopy()
        val deliveries = mutableListOf<String>()
        val first = copy.attach { _, _ -> fail("old target") }
        assertTrue(copy.awaiting(first))
        val second = copy.attach { text, error -> deliveries.add(text + error) }
        assertTrue(first.startsBuilder)
        assertFalse(second.startsBuilder)
        assertFalse(copy.awaiting(first))
        assertTrue(copy.awaiting(second))
        copy.finish(second, "non-owner", "")
        assertTrue(copy.awaiting(second))
        copy.finish(first, "complete", "")
        assertFalse(copy.awaiting(second))
        assertTrue(copy.latest(second))
        val fresh = copy.attach { _, error -> deliveries.add(error) }
        assertTrue(fresh.startsBuilder)
        copy.finish(first, "stale", "")
        assertTrue(copy.awaiting(fresh))
        copy.finish(fresh, "", "worker_start_failed")
        assertEquals(listOf("complete", "worker_start_failed"), deliveries)
    }

    @Test fun concurrentRequestsStartExactlyOneSnapshotAndNeverHoldLockDuringDelivery() {
        val copy = PipelineCopy()
        val gate = CountDownLatch(1)
        val requests = ConcurrentLinkedQueue<PipelineCopy.Request>()
        val results = mutableListOf<String>()
        val threads = List(16) {
            Thread {
                gate.await()
                repeat(100) {
                    requests.add(copy.attach { text, _ ->
                        assertFalse(Thread.holdsLock(copy))
                        results.add(text)
                    })
                }
            }.apply { start() }
        }
        gate.countDown()
        threads.forEach { it.join() }
        assertEquals(1600, requests.size)
        assertEquals(1, requests.count { copy.awaiting(it) })
        copy.finish(requests.single { it.startsBuilder }, "full", "")
        assertEquals(listOf("full"), results)
    }

    @Test fun startupFailureReleasesOwnershipWithoutDroppingTheWatchdog() {
        val copy = PipelineCopy()
        val first = copy.attach { _, _ -> fail() }
        copy.abort(first)
        assertTrue(copy.latest(first))
        val second = copy.attach { _, _ -> }
        copy.abort(first)
        assertTrue(second.startsBuilder)
        assertTrue(copy.awaiting(second))
        assertFalse(copy.latest(first))
    }

    @Test fun callbackFailureDoesNotStrandTheNextRequest() {
        val copy = PipelineCopy()
        val owner = copy.attach { _, _ -> error("consumer failed") }
        assertTrue(runCatching { copy.finish(owner, "report", "") }.isFailure)
        assertTrue(copy.attach { _, _ -> }.startsBuilder)
    }
}
