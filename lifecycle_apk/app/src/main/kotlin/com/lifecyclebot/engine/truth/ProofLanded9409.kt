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
 * the last 120 s (SafetyProofPriority8310), at most once per coin per [SLOT_MS_9409]. Every gate still runs; nothing bypasses.
 */
object ProofLanded9409 {
    internal const val SLOT_MS_9409 = 10_000L
    /** BotService wires this to fastLaneEvaluate7277 (mint, slot). */
    @Volatile var rerun9409: ((String, Long) -> Unit)? = null
    private val landed = AtomicLong(0L)
    private val rerun = AtomicLong(0L)
    internal const val MAX_RERUNS_9423 = 3L
    internal const val WINDOW_MS_9423 = 300_000L
    private val window9423 = java.util.concurrent.ConcurrentHashMap<String, LongArray>()
    private val capped9423 = AtomicLong(0L)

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
        val w = window9423.compute(mint) { _, old -> if (old == null || nowMs - old[0] !in 0L..WINDOW_MS_9423) longArrayOf(nowMs, 0L) else old }!!
        if (w[1] >= MAX_RERUNS_9423) { capped9423.incrementAndGet(); return }
        w[1]++
        if (window9423.size > 4_000) window9423.entries.removeIf { nowMs - it.value[0] !in 0L..WINDOW_MS_9423 }
        rerun.incrementAndGet()
        try { f(mint, nowMs / SLOT_MS_9409) } catch (_: Throwable) {}
    }

    fun line9409(): String = "proofLanded9409{landed=${landed.get()} rerunDeferredCoin=${rerun.get()} capped9423=${capped9423.get()}}"
}
