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

    /** Pure: [b] within 10 % of [a] (both positive). */
    internal fun near9115(a: Long, b: Long): Boolean = a > 0L && b > 0L && kotlin.math.abs(a - b).toDouble() / a.toDouble() <= NEAR_9115

    /** Pure: the sell-back [q] of [fromRaw] tokens, scaled to [toRaw] tokens (the round-trip ratio is what is checked). */
    internal fun scaled9115(q: SwapQuote, fromRaw: Long, toRaw: Long): SwapQuote =
        if (fromRaw == toRaw || fromRaw <= 0L) q else q.copy(outAmount = (q.outAmount.toDouble() * toRaw.toDouble() / fromRaw.toDouble()).toLong(), inAmount = toRaw)

    fun statusLine9115(): String = "sellProof9115{" + listOf("started", "used", "none", "stale", "amountMoved", "failed", "startFailed")
        .joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } + " rule=the buy's sell-back quote runs beside the build; the final sign uses it when fresh (8 s) and within 10 % of the final amount}"

    internal fun resetForTest9115() { pending.clear(); counts.clear() }
}
