package com.lifecyclebot.engine.cortex

import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Worker admission uses elapsed time; an old decision or wall-clock correction cannot reopen its budget. */
internal class CortexSampleBudget8871(
    intervalMs: Long,
    private val clockNanos: () -> Long = { System.nanoTime() },
) {
    enum class Claim { GRANTED, WAIT, CONTENDED }

    private val intervalNanos = TimeUnit.MILLISECONDS.toNanos(intervalMs)
    private class Grant(val at: Long)
    private val lastGrant = AtomicReference<Grant?>(null)

    init { require(intervalMs > 0L) }

    fun claim(): Claim = claim(null)

    /** A cancelled queue handoff may restore only its own grant. The identity
     * must be unique even if nanoTime returns the same value on the retry. */
    fun claim(onGrant: ((() -> Unit) -> Unit)?): Claim {
        val now = clockNanos()
        repeat(8) {
            val before = lastGrant.get()
            if (before != null && now - before.at < intervalNanos) return Claim.WAIT
            val grant = Grant(now)
            if (lastGrant.compareAndSet(before, grant)) {
                onGrant?.invoke { lastGrant.compareAndSet(grant, before) }
                return Claim.GRANTED
            }
        }
        return Claim.CONTENDED
    }
}
