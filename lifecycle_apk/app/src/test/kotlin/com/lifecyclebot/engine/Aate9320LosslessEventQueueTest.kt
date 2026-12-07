package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LosslessEventQueue9320
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class Aate9320LosslessEventQueueTest {
    private fun waitFor(message: String, block: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!block() && System.nanoTime() < until) Thread.sleep(5)
        assertTrue(message, block())
    }
    private fun finishProducer(queue: LosslessEventQueue9320<String>, producer: Thread) {
        // A completion latch may fire before its thread exits. The assertions can
        // already have drained every item, so cleanup must never wait for another.
        queue.drainTo(mutableListOf(), Int.MAX_VALUE)
        producer.join(5_000)
        assertFalse("producer terminates after cleanup releases queue capacity", producer.isAlive)
    }
    @Test fun saturation_retains_every_distinct_event_and_records_actual_wait() {
        val queue = LosslessEventQueue9320<String>(2)
        queue.put("first"); queue.put("second")
        val finished = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val producer = Thread { try { queue.put("third") } catch (t: Throwable) { failure.set(t) } finally { finished.countDown() } }
        producer.start()
        try {
            waitFor("third producer waits without discarding", { queue.status().contains("producerWaiting=1") })
            assertEquals(1L, finished.count)
            assertTrue(queue.status(), queue.status().contains("pending=2"))
            assertEquals("first", queue.take())
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertEquals("second", queue.take()); assertEquals("third", queue.take())
            assertTrue(queue.status(), queue.status().contains("producerWaits=1"))
            assertTrue(queue.status(), queue.status().contains("producerWaiting=0"))
        } finally { finishProducer(queue, producer) }
    }
    @Test fun interrupted_saturated_producer_keeps_event_then_restores_interrupt() {
        val queue = LosslessEventQueue9320<String>(1)
        queue.put("first")
        val restored = AtomicBoolean()
        val finished = CountDownLatch(1)
        val producer = Thread { queue.put("second"); restored.set(Thread.currentThread().isInterrupted); finished.countDown() }
        producer.start()
        try {
            waitFor("producer is waiting", { queue.status().contains("producerWaiting=1") })
            producer.interrupt()
            waitFor("interruption is accounted", { queue.status().contains("producerInterrupts=1") })
            assertEquals(1L, finished.count)
            assertEquals("first", queue.take())
            assertTrue(finished.await(5, TimeUnit.SECONDS)); assertTrue(restored.get())
            assertEquals("second", queue.take())
        } finally { finishProducer(queue, producer) }
    }
    @Test fun already_interrupted_fast_handoff_preserves_the_callers_flag() {
        val queue = LosslessEventQueue9320<String>(1)
        val restored = AtomicBoolean()
        val producer = Thread { Thread.currentThread().interrupt(); queue.put("accepted"); restored.set(Thread.currentThread().isInterrupted) }
        producer.start(); producer.join(5_000)
        assertFalse(producer.isAlive); assertTrue(restored.get()); assertEquals("accepted", queue.take())
        assertTrue(queue.status(), queue.status().contains("producerWaits=0"))
    }
    @Test fun fence_admission_timeout_never_discards_existing_records() {
        val queue = LosslessEventQueue9320<String>(1)
        queue.put("receipt")
        assertFalse(queue.offer("fence", 1, TimeUnit.MILLISECONDS))
        assertEquals("receipt", queue.take())
    }
}
