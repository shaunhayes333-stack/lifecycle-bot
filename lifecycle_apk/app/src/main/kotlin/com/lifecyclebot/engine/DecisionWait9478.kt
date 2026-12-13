package com.lifecyclebot.engine

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicReferenceArray

/** Diagnostic only. Keep full mint identity and monotonic intervals, never treat a slot or pass as a decision. */
internal object DecisionWait9478 {
    private data class Wait(val mint: String, val origin: String, val generation: Long, val paper: Boolean,
                            val dispatchAtMs: Long, val dispatchMs: Long, val slotMs: Long,
                            val heldMs: Long?, val result: String)
    private data class Monitor(val mint: String, val waitMs: Long, val gateStartedAdvisory: Boolean, val observedAtMs: Long)
    private val recent = AtomicReferenceArray<Wait>(8)
    private val next = AtomicLong()
    private val longestMonitor = AtomicReference<Monitor>()
    private val longestSlot = AtomicReference<Wait>()
    private val longestHeld = AtomicReference<Wait>()

    fun monitor(mint: String, waitMs: Long, advisoryFirst: Boolean) {
        while (true) {
            val old = longestMonitor.get()
            if (old != null && old.waitMs >= waitMs) return
            if (longestMonitor.compareAndSet(old, Monitor(mint, waitMs, advisoryFirst, System.currentTimeMillis()))) return
        }
    }

    private inline fun retain(ref: AtomicReference<Wait>, w: Wait, elapsed: (Wait) -> Long) {
        while (true) {
            val old = ref.get()
            if (old != null && elapsed(old) >= elapsed(w)) return
            if (ref.compareAndSet(old, w)) return
        }
    }

    fun record(mint: String, origin: String, generation: Long, paper: Boolean, dispatchAtMs: Long,
               queuedNs: Long, dispatchNs: Long, slotNs: Long, endNs: Long?, result: String) {
        val w = Wait(mint, origin.take(80), generation, paper, dispatchAtMs,
            (dispatchNs - queuedNs) / 1_000_000L, (slotNs - dispatchNs) / 1_000_000L,
            endNs?.let { (it - slotNs) / 1_000_000L }, result)
        recent.set((next.getAndIncrement() and 7L).toInt(), w)
        retain(longestSlot, w) { it.slotMs }
        if (endNs != null) retain(longestHeld, w) { it.heldMs ?: 0L }
    }

    fun lines(): String = buildString {
        append("  Decision waits 9478 (first slot only, session process, pass does not imply decision)")
        longestMonitor.get()?.let { append("\n  sheet9478 ").append(it) }
        longestSlot.get()?.let { append("\n  longestSlot9478 ").append(it) }
        longestHeld.get()?.let { append("\n  longestHold9478 ").append(it) }
        val head = next.get()
        for (i in 1L..8L) recent.get(((head - i) and 7L).toInt())?.let { append("\n  recent9478 ").append(it) }
    }
}
