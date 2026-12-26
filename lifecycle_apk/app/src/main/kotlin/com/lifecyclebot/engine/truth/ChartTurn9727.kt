package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9727 §A_COIN_THAT_TURNS_IS_JUDGED_THEN — repair order of 24 Dec, P1-02 "re-evaluate when market structure changes" and
 * P1-03 "identify recovery, reclaim". A LIVE coin refused on its own chart (falling, flat at its high, dumping, past its top, its
 * move spent) waited for its next scheduled pass, a median 45 s and often minutes later, so a coin that turned up was bought late
 * or not at all. Now the trade that turns its own tape GREEN (ChartDirection9607's one definition) runs its full pass at once.
 * Nothing is bought here and no refusal is lifted: the pass reads the coin afresh and every gate stands. Each refusal buys one
 * wake, at most [MAX_WAKES] per coin inside [WINDOW_MS], and a refusal older than the window has lapsed.
 */
object ChartTurn9727 {
    const val ORIGIN = "CHART_TURN_9727"
    internal const val WINDOW_MS = 30 * 60_000L
    internal const val MAX_WAKES = 6
    /** A tape is read again at most this often per waiting coin; a print stream is far denser. */
    internal const val READ_GAP_MS = 500L
    /** The coin's own refusal is this old before a print may wake it: the pass that refused it already saw this chart. */
    internal const val SETTLE_MS = 1_000L
    private const val CAP = 2_048

    /** History completion has its own once key. It does not consume a green-turn reservation. */
    @Volatile internal var rerun: ((String, String) -> Unit)? = null
    /** The dispatcher owns a reservation until rejection, a returned pass or a retained replay. */
    @Volatile internal var dispatchGreen: ((String, Wake) -> Unit)? = null

    internal class Wait(@Volatile var atMs: Long, @Volatile var armed: Boolean, val windowAtMs: Long, @Volatile var wakes: Int) {
        @Volatile var readAtMs = 0L
        var pending: Wake? = null
    }

    /** Only the exact reservation can spend a wake or put it back. Never reinsert a removed wait. */
    internal class Wake(private val mint: String, private val wait: Wait, val key: String) {
        @Volatile internal var rejected = false
            private set
        fun current(): Boolean = synchronized(wait) { wait.pending === this && waits[mint] === wait }
        fun retry() = synchronized(wait) {
            if (wait.pending !== this) return@synchronized
            wait.pending = null
            rejected = true
            wait.armed = true
        }
        fun taken() = synchronized(wait) {
            if (wait.pending !== this) return@synchronized
            wait.pending = null
            if (++wait.wakes == MAX_WAKES) capped.incrementAndGet()
            woken.incrementAndGet()
            // A fresh refusal issued inside the cycle owns its own arm and settle time.
        }
    }
    private val waits = ConcurrentHashMap<String, Wait>()
    private val parked = AtomicLong(0L)
    private val woken = AtomicLong(0L)
    private val capped = AtomicLong(0L)

    private val OWN_CHART_REASONS = listOf(ChartDirection9607.REASON_9607, CoinLife9603.REASON_9603, "LIVE_DUMPING_UNPROVEN_9678",
        "MANDATE_MOVE_SPENT_9526", "EXECUTION_ECONOMICS_8136", "NO_PLAN_WAIT_7739:CURRENT_STAGE_")

    /** Pure: is [reason] a refusal the coin's own chart can answer by turning? */
    fun answerable(reason: String?): Boolean = !reason.isNullOrBlank() && reason.uppercase().let { r -> OWN_CHART_REASONS.any { it in r } }

    /** A LIVE admission refused [mint] for [reason]: it waits for its chart to turn. */
    fun refused(mint: String, reason: String?, nowMs: Long) {
        if (mint.isBlank() || !answerable(reason)) return
        waits.compute(mint) { _, old ->
            if (old == null || nowMs - old.windowAtMs !in 0L..WINDOW_MS) { parked.incrementAndGet(); Wait(nowMs, true, nowMs, 0) }
            else old.also { synchronized(it) { if (!it.armed) { it.atMs = nowMs; it.armed = true } } }
        }
        if (waits.size > CAP) waits.entries.removeIf { nowMs - it.value.windowAtMs !in 0L..WINDOW_MS }
        if (waits.size > CAP) waits.entries.minByOrNull { it.value.atMs }?.let { waits.remove(it.key, it.value) }
    }

    /** An admitted coin waits for nothing. */
    fun admitted(mint: String) { waits.remove(mint) }

    /** Pure: may this print read the tape for [w]? */
    internal fun due(w: Wait, nowMs: Long): Boolean =
        w.armed && w.pending == null && w.wakes < MAX_WAKES && nowMs - w.atMs in SETTLE_MS..WINDOW_MS && nowMs - w.readAtMs >= READ_GAP_MS

    /** Every executed print passes here; a coin that is not waiting costs one map lookup. */
    fun onTrade(mint: String, nowMs: Long, greenNow: (String, Long) -> Boolean = ChartDirection9607::turnedOnTape9727): Boolean {
        val w = waits[mint] ?: return false
        val f = dispatchGreen ?: return false
        val wake = synchronized(w) {
            if (waits[mint] !== w || !due(w, nowMs)) return false
            w.readAtMs = nowMs
            if (!(try { greenNow(mint, nowMs) } catch (_: Throwable) { false })) return false
            w.armed = false
            Wake(mint, w, "$mint|9727|${w.windowAtMs}|${w.wakes + 1}").also { w.pending = it }
        }
        try { f(mint, wake) } catch (_: Throwable) { wake.retry(); return false }
        return !wake.rejected
    }

    fun line(): String = "chartTurn9727{waiting=${waits.values.count { it.armed }} parked=${parked.get()} wokenOnGreen=${woken.get()} capped=${capped.get()}}"

    internal fun resetForTest() { waits.clear(); parked.set(0L); woken.set(0L); capped.set(0L); rerun = null; dispatchGreen = null }
}
