package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9409 §A_LANDED_PROOF_RUNS_THE_COIN_AGAIN — owner, 11 Dec 04:14: "address all of this now properly". Report 'Decision
 * path repairs and past winners' (decision-to-fill section), trade by trade over 77 live buys: on 71 the biggest segment was the
 * watch from the first lane decision to the ticket (5 min or more on 34), and the most common hold just before the ticket was a
 * proof wait (DATA_INCOMPLETE_DEFER_8136, 20 buys). 4EGLtq4bt had four lanes READY at $20.1k, was held by a proof wait and then
 * MEME_BUYS_THE_HIGH, and was bought 51 min later at $79.8k (-16.6 %). When a proof landed (a safety-report refresh, a pump.fun
 * origin read, a holder read) only TicketRetry8327.onProofLanded8330 ran — it resumes HELD TICKETS, not a coin whose buy
 * deferred before its ticket — so the coin waited for its next scheduled pass (157-393 s between native reads were measured).
 * Now a landed proof runs the coin's own full pass at once through the fast lane, for a coin whose buy deferred on a proof in
 * the last 120 s (SafetyProofPriority8310), bounded by [MAX_RERUNS_9423] per five minutes. Every gate still runs; nothing bypasses.
 */
object ProofLanded9409 {
    internal const val SLOT_MS_9409 = 10_000L
    /** BotService wires this to fastLaneEvaluate7277 (mint, slot). */
    @Volatile var rerun9409: ((String, Long) -> Unit)? = null
    private val landed = AtomicLong(0L)
    private val rerun = AtomicLong(0L)
    internal const val MAX_RERUNS_9423 = 3L
    internal const val WINDOW_MS_9423 = 300_000L
    private class Budget(val start: Long) {
        var used = 0L
        var last = Long.MIN_VALUE
        var awaiting = false
    }
    private val window9423 = java.util.concurrent.ConcurrentHashMap<String, Budget>()
    private val capped9423 = AtomicLong(0L)
    private val holderWait = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Reserve one of the three existing reviews while the live door is waiting on holder proof.
     * A safety refresh, origin response or tape backfill cannot spend that final turn. */
    internal fun awaitingHolders(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        if (holderWait.size >= 4_000) holderWait.entries.removeIf { nowMs - it.value > 120_000L }
        if (holderWait.size < 4_000 || holderWait.containsKey(mint)) holderWait[mint] = nowMs
    }

    internal fun stillWaiting(mint: String, nowMs: Long): Boolean {
        val t = holderWait[mint] ?: return false
        if (nowMs < t) return true
        if (nowMs - t <= 120_000L && OnChainHolderConcentration7379.peek8522(mint, 120_000L, nowMs) == null) return true
        holderWait.remove(mint, t)
        return false
    }

    /** Pure: does a proof landing at [nowMs] re-run a coin whose buy deferred [sinceDeferredMs] ago? */
    internal fun wanted9409(sinceDeferredMs: Long?): Boolean = sinceDeferredMs != null && sinceDeferredMs in 0L..120_000L

    fun landed9409(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        landed.incrementAndGet()
        val since = try { com.lifecyclebot.engine.SafetyProofPriority8310.sinceDeferred9409(mint, nowMs) } catch (_: Throwable) { null }
        if (!wanted9409(since)) return
        val f = rerun9409 ?: return
        // V5.0.9423 — at most [MAX_RERUNS_9423] proof re-runs per coin inside [WINDOW_MS_9423] (a periodic safety refresh landing
        // while the coin keeps deferring on another proof would otherwise re-run it on every landing)
        val w = window9423.compute(mint) { _, old ->
            if (old == null || nowMs - old.start > WINDOW_MS_9423) Budget(nowMs) else old
        }!!
        // The previous three callbacks could be charged to the same onceKey. Retain the cap,
        // serialize competing callbacks, and give each accepted answer its own key.
        val key = synchronized(w) {
            val reserved = stillWaiting(mint, nowMs)
            val answered = w.awaiting && !reserved
            if (nowMs < w.start || nowMs < w.last || (nowMs == w.last && !answered)) return
            if (w.used >= MAX_RERUNS_9423 - (if (reserved) 1 else 0)) { capped9423.incrementAndGet(); return }
            w.used++
            w.last = nowMs
            w.awaiting = reserved
            // A holder answer and another proof can land in the same millisecond.
            nowMs * 2L + if (answered) 1L else 0L
        }
        if (window9423.size > 4_000) window9423.entries.removeIf { nowMs - it.value.start > WINDOW_MS_9423 }
        try { f(mint, key); rerun.incrementAndGet() } catch (_: Throwable) {
            synchronized(w) { w.used--; if (w.last == nowMs) w.last = Long.MIN_VALUE }
        }
    }

    fun line9409(): String = "proofLanded9409{landed=${landed.get()} rerunDeferredCoin=${rerun.get()} capped9423=${capped9423.get()}}"
}
