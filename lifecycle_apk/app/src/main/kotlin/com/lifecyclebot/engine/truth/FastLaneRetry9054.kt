package com.lifecyclebot.engine.truth

import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

/**
 * Bounded suspended wait for the existing two-part evaluation lease. No admission authority.
 *
 * V5.0.9209 — [armedSlots]: slots only an armed fire (a proven launch rule, launch age, base breakout) may take, tried
 * before the shared ones. 2 Dec 12:06 (5.0.9181): of 97 armed launch-rule fires that asked for a slot, 51 found none
 * (fastLane8962 ran{LAUNCH_RULE_8949=46} noSlot{LAUNCH_RULE_8949=51}); the six shared slots were held by 624 chain-answer
 * re-runs and ~900 other pings, each a network-bound pass, and a fire's window is 30-40 s. Null = no reserve (as before).
 */
internal class FastLaneRetry9054(
    private val chainSlots: Semaphore,
    private val armedSlots: Semaphore? = null,
    private val monotonicNs: () -> Long = { System.nanoTime() },
    private val pauseMs: suspend (Long) -> Unit = { delay(it) },
) {
    /** V5.0.9350 — true when the shared slot just taken is one a pressured heap withholds (it is given straight back). */
    @Volatile internal var heapHolds9350: (Semaphore) -> Boolean = { false }
    companion object {
        /** Replays keep a chain answer's capacity limit, but never inherit an armed fire's reserve. */
        internal fun replaySlotOrigin9302(origin: String): String =
            if (origin == "CHAIN_ANSWER_8957") origin else com.lifecyclebot.engine.DecisionCycleQueue9302.REPLAY_ORIGIN
    }
    private val armedHeld9209 = AtomicLong()
    private val armedTaken9209 = AtomicLong()
    /** One reserved slot is given back if any armed fire holds one (permits are interchangeable: only the counts matter). */
    private fun giveBackArmed9209(): Boolean {
        while (true) {
            val v = armedHeld9209.get()
            if (v <= 0L) return false
            if (armedHeld9209.compareAndSet(v, v - 1L)) return true
        }
    }
    private val allWait = Semaphore(24)
    private val normalWait = Semaphore(16)
    private val chainWait = Semaphore(8)
    private val queued = AtomicLong()
    private val recovered = AtomicLong()
    private val expired = AtomicLong()
    private val full = AtomicLong()
    internal val heapHeld9728 = AtomicLong()
    private fun chain(origin: String) = origin == "CHAIN_ANSWER_8957"
    private fun launch(origin: String) = origin == "LAUNCH_RULE_8949" || origin == "BASE_BREAKOUT_8995" || origin == "LAUNCH_AGE_9073" ||
        origin == RunnerHunter9230.ORIGIN_9234   // V5.0.9234 — a runner pick takes the armed reserve and waits out its window
    private fun retryable(origin: String) = launch(origin) || chain(origin) ||
        origin == "HEARD_NUDGE_9079" || origin == "CHAIN_CURVE_READ_8951" || origin == com.lifecyclebot.engine.DecisionCycleQueue9302.REPLAY_ORIGIN ||
        origin == "EVIDENCE_WAIT_8948" || origin == "ONCHAIN_FLOW_8506" || origin == "COPY_SIGNAL" ||
        origin.startsWith("LAUNCH_PRINTS_8942") || origin == "PUMP_PORTAL_WS" || origin == "PUMP_BAND_ENTRY_8118" ||
        origin == "ZONE_CROSS_10K_9628" || origin == "ENTRY_HYDRATION_LANDED_9641" ||
        origin == "CHART_TURN_9727" ||   // ordinary waiting budget, no armed reserve
        origin == "PROOF_LANDED_9409"   // V5.0.9409 — a landed proof's re-run waits for a slot like an evidence wait

    private fun attempt(origin: String, slots: Semaphore, deadlineNs: Long, onHeap9728: () -> Unit, valid: () -> Boolean): Boolean {
        if (deadlineNs - monotonicNs() <= 0L || !valid()) return false
        val c = chain(origin)
        if (c && !chainSlots.tryAcquire()) return false
        // V5.0.9209 — an armed fire takes a reserved slot first; the shared six stay as its second chance
        if (armedSlots != null && launch(origin) && armedSlots.tryAcquire()) { armedHeld9209.incrementAndGet(); armedTaken9209.incrementAndGet() }
        else if (!slots.tryAcquire()) { if (c) chainSlots.release(); return false }
        else {
            var proceed = false
            try {
                if (heapHolds9350(slots)) { onHeap9728(); return false }
                proceed = true
            } finally {
                if (!proceed) { slots.release(); if (c) chainSlots.release() }
            }
        }   // V5.0.9350
        var keep = false
        try {
            keep = deadlineNs - monotonicNs() > 0L && valid()
            return keep
        } finally { if (!keep) release(origin, slots) }
    }

    suspend fun acquire(origin: String, slots: Semaphore, deadlineNs: Long, valid: () -> Boolean): Boolean {
        // V5.0.9728 — a request held by the heap is counted once, not at every look it takes while waiting
        var heapNoted9728 = false
        val onHeap9728 = { if (!heapNoted9728) { heapNoted9728 = true; heapHeld9728.incrementAndGet() }; Unit }
        if (attempt(origin, slots, deadlineNs, onHeap9728, valid)) return true
        if (!retryable(origin)) return false
        if (deadlineNs - monotonicNs() <= 0L || !valid()) { expired.incrementAndGet(); return false }
        if (!allWait.tryAcquire()) { full.incrementAndGet(); return false }
        var normal = false
        var c = false
        try {
            if (!launch(origin)) {
                if (!normalWait.tryAcquire()) { full.incrementAndGet(); return false }
                normal = true
            }
            if (chain(origin)) {
                if (!chainWait.tryAcquire()) { full.incrementAndGet(); return false }
                c = true
            }
            queued.incrementAndGet()
            var waitStep9683 = 75L
            while (deadlineNs - monotonicNs() > 0L && valid()) {
                pauseMs(waitStep9683)
                if (attempt(origin, slots, deadlineNs, onHeap9728, valid)) { recovered.incrementAndGet(); return true }
                waitStep9683 = minOf(250L, waitStep9683 * 2L)
            }
            expired.incrementAndGet()
            return false
        } finally {
            if (c) chainWait.release()
            if (normal) normalWait.release()
            allWait.release()
        }
    }

    fun release(origin: String, slots: Semaphore) {
        if (armedSlots != null && launch(origin) && giveBackArmed9209()) armedSlots.release() else slots.release()
        if (chain(origin)) chainSlots.release()
    }

    fun line(): String = "retry9054{waiting=${24-allWait.availablePermits()} queued=${queued.get()} recovered=${recovered.get()} expired=${expired.get()} full=${full.get()}}" +
        (if (armedSlots != null) " armedReserve9209{inUse=${armedHeld9209.get()} taken=${armedTaken9209.get()}}" else "")
}
