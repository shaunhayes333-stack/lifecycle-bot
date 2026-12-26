package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SellProof9115 as proof
import com.lifecyclebot.network.SwapQuote
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.util.concurrent.*

class SellProofRaceTest {
    private val tick = 1800000000000L
    private val old = SwapQuote(JSONObject(), 77L, 0.0, inAmount = 100L)
    private val current = old.copy(outAmount = 99L)

    @Before fun before() = proof.resetForTest9115()
    @After fun after() = proof.resetForTest9115()

    @Test fun rollbackDoesNotRenewThePrefetch() {
        proof.start9115("A", 100, { old }, tick)
        assertNull(proof.take9115("A", 100, tick - 1))
        proof.start9115("B", 100, { old }, tick)
        assertSame(current, proof.takeOrQuote9738("B", 100, { current }, tick - 1))
    }

    @Test fun timeSpentWaitingIsPartOfProofAge() {
        val gate = CountDownLatch(1)
        try {
            proof.start9115("A", 100, { gate.await(2, TimeUnit.SECONDS); old }, tick)
            assertSame(current, proof.takeOrQuote9738("A", 100, {
                Thread.sleep(25)
                gate.countDown()
                Thread.sleep(120)
                current
            }, tick + 7990L))
        } finally { gate.countDown() }
    }

    @Test fun noLateProofAtExpiredDeadline() {
        val ready = CompletableFuture.completedFuture<SwapQuote?>(old)
        assertNull(proof.first9738(ready, ready, 100, 100, 0))
    }

    @Test fun stopLosingWorkWithoutReusingItsResult() {
        val waiting = FutureTask<SwapQuote?> { old }
        val done = CompletableFuture.completedFuture<SwapQuote?>(current)
        assertSame(current, proof.first9738(waiting, done, 100, 100, 500))
        assertTrue(waiting.isCancelled)
        val second = FutureTask<SwapQuote?> { old }
        assertSame(current, proof.first9738(done, second, 100, 100, 500))
        assertTrue(second.isCancelled)
    }

    @Test fun exhaustedOrInterruptedRaceHasNoAnswer() {
        val a = FutureTask<SwapQuote?> { old }
        val b = FutureTask<SwapQuote?> { current }
        try {
            Thread.currentThread().interrupt()
            assertNull(proof.first9738(a, b, 100, 100, 500))
            assertTrue(Thread.currentThread().isInterrupted)
            assertTrue(a.isCancelled && b.isCancelled)
        } finally { Thread.interrupted() }
    }

    @Test fun saturatedPrefetchNeverBlocksOrForgesSuccess() {
        val gate = CountDownLatch(1)
        val caller = Thread.currentThread()
        val onCaller = java.util.concurrent.atomic.AtomicBoolean()
        try {
            repeat(512) { n ->
                proof.start9115("M$n", 100, {
                    if (Thread.currentThread() === caller) onCaller.set(true)
                    gate.await(5, TimeUnit.SECONDS)
                    old
                }, tick)
            }
            assertFalse(onCaller.get())
            val started = Regex("started=([0-9]+)").find(proof.statusLine9115())!!.groupValues[1].toInt()
            assertTrue("started=$started", started in 1..64)
            var fullQuoteCalls = 0
            assertSame(current, proof.takeOrQuote9738("M511", 100, { fullQuoteCalls++; current }, tick))
            assertEquals(1, fullQuoteCalls)
        } finally { gate.countDown() }
    }
}
