package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.network.SwapQuote
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9115 §THE_SELL_PROOF_RUNS_BESIDE_THE_BUILD — a Jupiter buy proves its tokens sell back (BuyRouteSafety8522
 * .requireSellable8736: the round trip returns at least half) with one more quote at the final sign, AFTER the quote,
 * the build and the simulation, so that quote's 0.4-3.3 s (17:08 report: QUOTE_TRY->QUOTE_OK avg 1427 ms, max 3320) sat
 * inside the owner's 5-second decision-to-chain budget on its own. The sell-back quote now starts the moment the buy
 * quote is known and runs while the transaction is built and simulated; the final sign takes it (scaled to the final
 * token amount when a refreshed quote moved it by at most 10 %) and only quotes again when it is missing, stale or
 * failed. The proof and its threshold are unchanged.
 */
object SellProof9115 {
    internal const val FRESH_MS_9115 = 8_000L
    private const val NEAR_9115 = 0.10
    private const val WAIT_MS_9115 = 1_500L

    private class Pending(val raw: Long, val atMs: Long, val f: Future<SwapQuote?>)

    private val pool by lazy { Executors.newFixedThreadPool(2) { r -> Thread(r, "sell-proof-9115").apply { isDaemon = true } } }
    private val pending = ConcurrentHashMap<String, Pending>()
    private val counts = ConcurrentHashMap<String, AtomicLong>()
    private fun inc(k: String) { counts.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }

    /** Executor.prepareJupiterBuy8090 at QUOTE_OK: start [mint]'s sell-back quote of [raw] tokens with [quote]. */
    fun start9115(mint: String, raw: Long, quote: (Long) -> SwapQuote, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || raw <= 0L) return
        try {
            pending[mint] = Pending(raw, nowMs, pool.submit(Callable { try { quote(raw) } catch (_: Exception) { null } }))
            if (pending.size > 64) pending.entries.removeIf { nowMs - it.value.atMs > FRESH_MS_9115 }
            inc("started")
        } catch (_: Throwable) { inc("startFailed") }
    }

    /**
     * The final sign: the prefetched sell-back for [raw] tokens (scaled to [raw]), or null — then the caller quotes now.
     * Waits at most [WAIT_MS_9115] for a quote still in flight (it started seconds earlier, so it is nearly done).
     */
    fun take9115(mint: String, raw: Long, nowMs: Long = System.currentTimeMillis()): SwapQuote? {
        val p = pending.remove(mint) ?: run { inc("none"); return null }
        if (nowMs - p.atMs > FRESH_MS_9115) { inc("stale"); return null }
        if (!near9115(p.raw, raw)) { inc("amountMoved"); return null }
        val q = try { p.f.get(WAIT_MS_9115, TimeUnit.MILLISECONDS) } catch (_: Throwable) { null } ?: run { inc("failed"); return null }
        inc("used")
        try { PipelineHealthCollector.labelInc("BUY_SELL_PROOF_PREFETCH_USED_9115") } catch (_: Throwable) {}
        return scaled9115(q, p.raw, raw)
    }

    // ── V5.0.9738 §THE_FINAL_SIGN_DOES_NOT_WAIT_AND_THEN_ASK_AGAIN — 26 Dec report (5.0.9736), the three Jupiter buys with a
    //    full path: PQC, Christmas and PIE each spent 3.1 to 3.3 s between TX_SUBMIT_START and SELL_PROOF_DONE_9604, with the
    //    transaction already built and simulated. [take9115] waits up to 1.5 s on the quote in flight and, when that has not
    //    answered, the caller starts a second quote from nothing. The second quote now starts the moment the first is found
    //    unanswered and the first of the two to answer is the proof. The proof, its threshold and its refusals are unchanged. ──
    private const val HEDGE_WAIT_MS_9738 = 3_000L
    private val hedgePool9738 by lazy { Executors.newCachedThreadPool { r -> Thread(r, "sell-proof-hedge-9738").apply { isDaemon = true } } }

    /** The final sign's sell-back quote of [raw] tokens: the prefetched one when it has answered, else the first of it and a new [quote]. */
    fun takeOrQuote9738(mint: String, raw: Long, quote: (Long) -> SwapQuote, nowMs: Long = System.currentTimeMillis()): SwapQuote {
        val p = pending.remove(mint)
        if (p == null) { inc("none"); return quote(raw) }
        if (nowMs - p.atMs > FRESH_MS_9115) { inc("stale"); return quote(raw) }
        if (!near9115(p.raw, raw)) { inc("amountMoved"); return quote(raw) }
        if (p.f.isDone) {
            val q = try { p.f.get() } catch (_: Throwable) { null }
            if (q != null) { inc("used"); try { PipelineHealthCollector.labelInc("BUY_SELL_PROOF_PREFETCH_USED_9115") } catch (_: Throwable) {}; return scaled9115(q, p.raw, raw) }
            inc("failed"); return quote(raw)
        }
        inc("hedged9738")
        val second: Future<SwapQuote?> = try { hedgePool9738.submit(Callable { try { quote(raw) } catch (_: Exception) { null } }) }
            catch (_: Throwable) { return quote(raw) }
        return first9738(p.f, second, p.raw, raw, HEDGE_WAIT_MS_9738) ?: throw IllegalStateException("sell-back quote unanswered")
    }

    /** The first of [prefetched] (scaled from [fromRaw]) and [second] to answer with a quote within [waitMs]; null when neither does. */
    internal fun first9738(prefetched: Future<SwapQuote?>, second: Future<SwapQuote?>, fromRaw: Long, toRaw: Long, waitMs: Long): SwapQuote? {
        val end = System.nanoTime() + waitMs * 1_000_000L
        var aDead = false; var bDead = false
        while (true) {
            if (!aDead && prefetched.isDone) { val q = try { prefetched.get() } catch (_: Throwable) { null }; if (q != null) { inc("used"); return scaled9115(q, fromRaw, toRaw) }; aDead = true }
            if (!bDead && second.isDone) { val q = try { second.get() } catch (_: Throwable) { null }; if (q != null) { inc("hedgeWon9738"); return q }; bDead = true }
            if ((aDead && bDead) || System.nanoTime() >= end) { inc("failed"); return null }
            try { Thread.sleep(10L) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return null }
        }
    }

    /** Pure: [b] within 10 % of [a] (both positive). */
    internal fun near9115(a: Long, b: Long): Boolean = a > 0L && b > 0L && kotlin.math.abs(a - b).toDouble() / a.toDouble() <= NEAR_9115

    /** Pure: the sell-back [q] of [fromRaw] tokens, scaled to [toRaw] tokens (the round-trip ratio is what is checked). */
    internal fun scaled9115(q: SwapQuote, fromRaw: Long, toRaw: Long): SwapQuote =
        if (fromRaw == toRaw || fromRaw <= 0L) q else q.copy(outAmount = (q.outAmount.toDouble() * toRaw.toDouble() / fromRaw.toDouble()).toLong(), inAmount = toRaw)

    fun statusLine9115(): String = "sellProof9115{" + listOf("started", "used", "none", "stale", "amountMoved", "failed", "startFailed", "hedged9738", "hedgeWon9738")
        .joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } + " rule=the buy's sell-back quote runs beside the build; the final sign uses it when fresh (8 s) and within 10 % of the final amount}"

    internal fun resetForTest9115() { pending.clear(); counts.clear() }
}
