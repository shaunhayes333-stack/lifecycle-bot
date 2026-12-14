package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeldExitQuote8189
import com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419
import com.lifecyclebot.engine.truth.PoolBatch8418
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 14 Dec 20:49 Brisbane (5.0.9510): held trust and BCAT paired exit marks 12,464 ms and 12,059 ms apart while the 500 ms
 * monitor re-read the same mark 175 and 665 times. Their reserve-first held mark asked for a new pool read only once the
 * last was 8 s old, and that read waited the pool batch's 2 s flush behind analytics reads. These checks pin the held
 * path: a read in flight from 1.5 s old, held reads first on a 250 ms flush, and the exit quote following each new read.
 */
class Aate9512HeldMarkFreshnessTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()

    @Test fun heldReserveIsToppedUpFromOneAndAHalfSeconds() {
        val now = 1797245339238L
        assertFalse(HeldHotMarkAuthority7419.topUpDue9512(now, now - 1_499L))
        assertTrue(HeldHotMarkAuthority7419.topUpDue9512(now, now - 1_500L))
        // The 9510 cadence: a read 8 s old was the first one asked for again.
        assertTrue(HeldHotMarkAuthority7419.topUpDue9512(now, now - 8_000L))
        assertEquals(1_500L, HeldHotMarkAuthority7419.HELD_RESERVE_TOPUP_MS_9512)
    }

    @Test fun exitQuoteFollowsEachNewReserveRead() {
        val now = 1797245339238L
        // a newer read than the cached quote: ask again before the 2.5 s debounce
        assertTrue(HeldExitQuote8189.reAsk9512(now - 600L, now, false, now - 3_000L, now - 200L))
        // not while one is in flight, not more often than 400 ms, not without a newer read
        assertFalse(HeldExitQuote8189.reAsk9512(now - 600L, now, true, now - 3_000L, now - 200L))
        assertFalse(HeldExitQuote8189.reAsk9512(now - 399L, now, false, now - 3_000L, now - 200L))
        assertFalse(HeldExitQuote8189.reAsk9512(now - 600L, now, false, now - 200L, now - 200L))
        assertFalse(HeldExitQuote8189.reAsk9512(now - 600L, now, false, now - 3_000L, 0L))
        // the Jupiter fallback keeps its own debounce
        assertFalse(HeldExitQuote8189.due8189(now - 1_000L, now, false))
    }

    @Test fun heldReadsDrainFirstOnTheirOwnFlush() {
        assertEquals(250L, PoolBatch8418.HELD_FLUSH_MS_9512)
        val batch = src("engine/truth/PoolBatch8418.kt")
        // 9527: a short timer on the analytics worker did not isolate held I/O. Behavioral queue tests and the
        // production latch witness now verify this binding under an actually blocked analytics request.
        assertTrue(batch.contains("scheduleHeld = { task, delay -> heldScheduler9527.schedule(task, delay, TimeUnit.MILLISECONDS); Unit }"))
        assertTrue(batch.contains("private const val FLUSH_MS = 2_000L"))   // analytics reads keep their flush
        val depth = src("engine/truth/OnChainDepth8038.kt")
        assertTrue(depth.contains("if (PoolBatch8418.enqueueHeld9512(m, ps.take(2)) || PoolBatch8418.enqueue8418(m, ps.take(2))) return"))
        val hot = src("engine/truth/HeldHotMarkAuthority7419.kt")
        assertTrue(hot.contains("reserveFirst8486(bare, rawQty, decimals, solUsd, observedAt, exactLive9499)?.let { return it }"))
        assertTrue(hot.contains("OnChainDepth8038.requestHeld9512(mint, HELD_RESERVE_TOPUP_MS_9512)"))
        // other callers keep the 8 s top-up
        assertTrue(hot.contains("} else if (nowMs - est.observedAtMs > RESERVE_TOPUP_MS_8486) {"))
    }
}
