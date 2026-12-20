package com.lifecyclebot.engine.truth

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class FinalityReceiptFlushTest {
    @Test fun refusalAndExceptionRetryWithoutAnotherTradeAndLeaveSuccessfulConsumersAlone() {
        val jobs = java.util.ArrayDeque<() -> Unit>()
        val delays = ArrayList<Long>()
        val calls = ArrayList<String>()
        val queue = FinalityReceiptFlush({ delay, job -> delays.add(delay); jobs.add(job) }) { id ->
            calls.add(id)
            when {
                id == "A" -> true
                calls.size == 2 -> false
                calls.size == 3 -> error("transaction rolled back")
                else -> true
            }
        }
        queue.request("A")
        repeat(100) { queue.request("B") }
        assertEquals(1, jobs.size)
        repeat(3) { jobs.removeFirst().invoke() }
        assertEquals(listOf("A", "B", "B", "B"), calls)
        assertEquals(listOf(2_000L, 4_000L, 8_000L), delays)
        assertTrue(jobs.isEmpty())
        assertTrue(queue.status().contains("pendingConsumers=0 scheduled=false failedWrites=2"))
    }

    @Test fun aConcurrentReceiptForTheSameConsumerSurvivesTheOlderWrite() {
        val jobs = java.util.concurrent.LinkedBlockingQueue<() -> Unit>()
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        var captured = 0
        val queue = FinalityReceiptFlush({ _, job -> jobs.add(job) }) {
            captured++
            started.countDown()
            resume.await(5, TimeUnit.SECONDS)
        }
        queue.request("A")
        val worker = Thread { jobs.remove().invoke() }.apply { start() }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        repeat(50) { queue.request("A") }
        resume.countDown()
        worker.join(5_000L)
        assertFalse(worker.isAlive)
        assertEquals(1, jobs.size)
        jobs.remove().invoke()
        assertEquals(2, captured)
        assertTrue(jobs.isEmpty())
    }

    @Test fun permanentFailureHasBoundedBackoffAndIsStillPending() {
        var next: (() -> Unit)? = null
        var lastDelay = 0L
        val queue = FinalityReceiptFlush({ delay, job -> next = job; lastDelay = delay }) { false }
        queue.request("held")
        repeat(20) { next!!.invoke() }
        assertEquals(32_000L, lastDelay)
        assertTrue(queue.status().contains("pendingConsumers=1 scheduled=true failedWrites=20"))
    }
}
