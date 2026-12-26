package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future

class AatePreBuyReadFailureTest {
    private val reads = PreBuyRead9163

    private fun unknown(read: Future<Double>) {
        val before = reads.await(read)
        assertTrue(before.isNaN())
        assertFalse("a prior holding is not a new buy", 110.0 - before > 0.0)
        assertEquals("unknown", reads.peek(read))
    }

    @Test fun failedCancelledAndInvalidReadsCannotProveTokensLanded() {
        unknown(reads.start { throw IllegalStateException("RPC unavailable") })
        unknown(CompletableFuture<Double>().apply { completeExceptionally(RuntimeException("RPC failed")) })
        unknown(CompletableFuture<Double>().apply { cancel(false) })
        for (invalid in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY))
            unknown(reads.start { invalid })
    }

    @Test fun timeoutAndInterruptAreUnknownAndInterruptionIsPreserved() {
        val pending = CompletableFuture<Double>()
        assertEquals("pending", reads.peek(pending))
        assertTrue(reads.await(pending, 0L).isNaN())
        try {
            Thread.currentThread().interrupt()
            assertTrue(reads.await(pending, 100L).isNaN())
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    @Test fun realZeroAndPriorHoldingRemainDistinct() {
        val zero = reads.start { 0.0 }
        assertEquals(0.0, reads.await(zero), 0.0)
        assertEquals("0.0000", reads.peek(zero))
        val previous = reads.start { 100.0 }
        assertEquals(10.0, 110.0 - reads.await(previous), 0.0)
        assertEquals("100.0000", reads.peek(previous))
    }
}
