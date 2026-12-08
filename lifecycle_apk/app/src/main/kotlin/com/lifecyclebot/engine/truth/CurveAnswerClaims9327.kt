package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicInteger

/** Bounded ownership of a probation ask, its answer check and its actual pipeline completion. No admission authority. */
internal class CurveAnswerClaims9327(
    private val capacity: Int,
    private val wakeGapMs: Long,
    private val askWindowMs: Long,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    class Ask internal constructor(val mint: String, val atMs: Long, val generation: Long, val id: Long) {
        internal var promoted = false
        internal var check: Check? = null
        internal var dispatch: Dispatch? = null
    }
    data class Offered(val ask: Ask, val fresh: Boolean)
    class Check internal constructor(internal val ask: Ask) {
        private val state = AtomicInteger(0)
        fun start(): Boolean = state.compareAndSet(0, 1)
        fun cancelQueued(): Boolean = state.compareAndSet(0, 2)
    }
    class Dispatch internal constructor(private val owner: CurveAnswerClaims9327, internal val ask: Ask) {
        val mint: String get() = ask.mint
        val generation: Long get() = ask.generation
        val id: Long get() = ask.id
        fun current(): Boolean = owner.current(this)
        fun finish(completedPass: Boolean) = owner.finish(this, completedPass)
        /** V5.0.9333 — the protected intake answered and kept the coin in probation: the ask is spent and the wake gap applies. */
        fun intakeParked() = owner.intakeParked(this)
    }

    private val pending = LinkedHashMap<String, Ask>()
    private val woken = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > capacity
    }
    private var generation = Long.MIN_VALUE
    private var sequence = 0L
    private var delivered = 0L
    private var full = 0L

    init { require(capacity > 0 && wakeGapMs > 0L && askWindowMs > 0L) }

    @Synchronized fun offer(mint: String, atMs: Long, generation: Long): Offered? {
        if (generation < this.generation) return null
        if (generation != this.generation) {
            pending.clear(); woken.clear(); this.generation = generation
        }
        pending[mint]?.let { old ->
            if (old.dispatch != null || old.check != null || atMs - old.atMs in 0L until askWindowMs)
                return Offered(old, false)
            pending.remove(mint)
        }
        if (pending.size >= capacity) { full++; return null }
        val ask = Ask(mint, atMs, generation, ++sequence)
        pending[mint] = ask
        return Offered(ask, true)
    }

    @Synchronized fun get(mint: String): Ask? = pending[mint]
    @Synchronized fun current(ask: Ask): Boolean = pending[ask.mint] === ask
    @Synchronized private fun current(dispatch: Dispatch): Boolean =
        pending[dispatch.mint] === dispatch.ask && dispatch.ask.dispatch === dispatch

    @Synchronized fun claimCheck(ask: Ask): Check? {
        if (pending[ask.mint] !== ask || ask.check != null || ask.dispatch != null) return null
        return Check(ask).also { ask.check = it }
    }

    @Synchronized fun releaseCheck(check: Check) {
        if (check.ask.check === check) check.ask.check = null
    }

    @Synchronized fun expire(ask: Ask) {
        if (pending[ask.mint] === ask && ask.dispatch == null) pending.remove(ask.mint)
    }

    @Synchronized fun isPromoted(ask: Ask): Boolean = pending[ask.mint] === ask && ask.promoted
    @Synchronized fun markPromoted(ask: Ask): Boolean {
        if (pending[ask.mint] !== ask) return false
        ask.promoted = true
        return true
    }

    @Synchronized fun dispatch(ask: Ask): Dispatch? {
        if (pending[ask.mint] !== ask || !ask.promoted || ask.dispatch != null) return null
        val now = clockMs()
        val last = woken[ask.mint]
        if (last != null && now - last < wakeGapMs) return null
        return Dispatch(this, ask).also { ask.dispatch = it }
    }

    @Synchronized private fun finish(dispatch: Dispatch, completedPass: Boolean) {
        if (!current(dispatch)) return
        dispatch.ask.dispatch = null
        if (completedPass) {
            pending.remove(dispatch.mint)
            woken.remove(dispatch.mint)
            woken[dispatch.mint] = clockMs()
            delivered++
        }
    }

    // V5.0.9333 — 8 Dec 17:58 (5.0.9329, 20.5 min LIVE): CHAIN_CURVE_READ_8951_NO_WATCH_ROW_8958 2,723 and
    // INTAKE_PROBATION_ONLY 3,154, the same coin twice in 17 ms (B9pe6p, liq $484, cap $2,690). The intake keeps a cold
    // dust coin in probation by its own rule; that left the promotion "not completed", so the ask stayed pending and
    // promoted and every later curve frame ran the intake again. An intake that answered is an answer: the ask is
    // removed and the per-coin wake gap starts, so the coin is next run on a new ask after the gap. No intake rule changes.
    private var parked = 0L
    @Synchronized private fun intakeParked(dispatch: Dispatch) {
        if (!current(dispatch)) return
        dispatch.ask.dispatch = null
        pending.remove(dispatch.mint)
        woken.remove(dispatch.mint)
        woken[dispatch.mint] = clockMs()
        parked++
    }
    @Synchronized fun parkedByIntake(): Long = parked

    @Synchronized fun counts(): Triple<Int, Long, Long> = Triple(pending.size, delivered, full)
    @Synchronized fun clear() {
        pending.clear(); woken.clear(); generation = Long.MIN_VALUE; sequence = 0L; delivered = 0L; full = 0L; parked = 0L
    }
}
