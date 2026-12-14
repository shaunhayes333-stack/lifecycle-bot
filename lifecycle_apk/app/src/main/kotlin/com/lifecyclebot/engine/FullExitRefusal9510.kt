package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Observation only: one fraction-1 exit's refusing door, bound to its original lot and worker. */
object FullExitRefusal9510 {
    data class Receipt(
        val attempt: Long, val mint: String, val positionId: String, val entryMs: Long, val paper: Boolean,
        val reason: String, val startedMs: Long, val refusedMs: Long, val returnedMs: Long,
        val door: String, val authorityResult: String, val detail: String,
    ) {
        fun line(): String = "attempt=$attempt mint=$mint pid=$positionId entryMs=$entryMs paper=$paper " +
            "startedMs=$startedMs refusedMs=$refusedMs returnedMs=$returnedMs authority=$authorityResult detail=$detail"
    }

    private data class Door(val name: String, val atMs: Long, val detail: String)

    class Attempt internal constructor(
        val id: Long, val mint: String, val positionId: String, val entryMs: Long, val paper: Boolean,
        val reason: String, val startedMs: Long,
    ) {
        private val refusal = AtomicReference<Door?>()

        internal fun matches(mint: String, lot: Position): Boolean = this.mint == mint && paper == lot.isPaperPosition &&
            if (positionId.isNotBlank()) positionId == lot.positionId else entryMs > 0L && entryMs == lot.entryTime

        internal fun note(name: String, detail: String, nowMs: Long) {
            // The most specific existing door records first; a caller's generic fallback cannot replace it.
            refusal.compareAndSet(null, Door(name, nowMs, detail.take(240)))
        }

        fun receipt(result: String, nowMs: Long = System.currentTimeMillis()): Receipt {
            val stop = refusal.get()
            return Receipt(id, mint, positionId, entryMs, paper, reason, startedMs, stop?.atMs ?: 0L, nowMs,
                stop?.name ?: "FULL_EXIT_DOOR_UNRECORDED_9510", result, stop?.detail.orEmpty())
        }
    }

    private val serial = AtomicLong()
    private val active = ThreadLocal<Attempt?>()

    fun begin(ts: TokenState, lot: Position, reason: String, nowMs: Long = System.currentTimeMillis()): Attempt =
        Attempt(serial.incrementAndGet(), ts.mint, lot.positionId, lot.entryTime, lot.isPaperPosition, reason, nowMs)

    fun current(): Attempt? = active.get()

    /** The captured attempt is explicitly carried to a supervisor worker; pool threads never retain it. */
    fun <T> within(attempt: Attempt?, action: () -> T): T {
        val prior = active.get()
        if (attempt == null) active.remove() else active.set(attempt)
        return try { action() } finally { if (prior == null) active.remove() else active.set(prior) }
    }

    fun note(ts: TokenState, door: String, detail: String = "", nowMs: Long = System.currentTimeMillis(),
             lot: Position = ts.position) {
        val attempt = active.get() ?: return
        if (attempt.matches(ts.mint, lot)) attempt.note(door, detail, nowMs)
    }

    /** Return the authority's original result unchanged, even if diagnostics fail. */
    fun <T> result(ts: TokenState, result: T, door: String, lot: Position = ts.position): T {
        try { note(ts, door, lot = lot) } catch (_: Throwable) {}
        return result
    }
}
