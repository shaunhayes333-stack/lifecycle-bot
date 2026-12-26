package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.network.SwapQuote
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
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

    private const val MAX_PENDING = 64
    private fun workers(name: String, queue: BlockingQueue<Runnable>) =
        ThreadPoolExecutor(2, 2, 30L, TimeUnit.SECONDS, queue,
            { r -> Thread(r, name).apply { isDaemon = true } }, ThreadPoolExecutor.AbortPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

    private val pool by lazy { workers("sell-proof-9115", ArrayBlockingQueue(MAX_PENDING)) }
    // No backlog for a second quote. A busy hedge pool falls back to the required caller quote.
    private val hedgePool9738 by lazy { workers("sell-proof-hedge-9738", SynchronousQueue()) }
    private val pending = HashMap<String, Pending>()
    private fun claim(mint: String) = synchronized(pending) { pending.remove(mint) }
    private fun retire(f: Future<SwapQuote?>) {
        if (!f.isDone && f.cancel(true) && f is Runnable) pool.remove(f)
    }
    private fun valid(at: Long, now: Long) = at > 0L && now >= at && now - at <= FRESH_MS_9115
    private val counts = ConcurrentHashMap<String, AtomicLong>()
    private fun inc(k: String) { counts.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }

    /** Executor.prepareJupiterBuy8090 at QUOTE_OK: start [mint]'s sell-back quote of [raw] tokens with [quote]. */
    fun start9115(mint: String, raw: Long, quote: (Long) -> SwapQuote, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || raw <= 0L) return
        if (nowMs <= 0L) return
        synchronized(pending) {
            pending.remove(mint)?.let { retire(it.f) }
            if (pending.size >= MAX_PENDING) {
                val it = pending.values.iterator()
                while (it.hasNext()) {
                    val p = it.next()
                    if (nowMs >= p.atMs && !valid(p.atMs, nowMs)) {
                        it.remove()
                        retire(p.f)
                    }
                }
                if (pending.size >= MAX_PENDING) { inc("startFull"); return }
            }
            try {
                // AbortPolicy guarantees that the quote callback never executes on this caller.
                val task = pool.submit(Callable { try { quote(raw) } catch (_: Exception) { null } })
                pending[mint] = Pending(raw, nowMs, task)
                inc("started")
            } catch (_: RejectedExecutionException) { inc("startFailed") }
        }
    }

    /**
     * The final sign: the prefetched sell-back for [raw] tokens (scaled to [raw]), or null — then the caller quotes now.
     * Waits at most [WAIT_MS_9115] for a quote still in flight (it started seconds earlier, so it is nearly done).
     */
    fun take9115(mint: String, raw: Long, nowMs: Long = System.currentTimeMillis()): SwapQuote? {
        val begin = System.nanoTime()
        val p = claim(mint) ?: run { inc("none"); return null }
        if (!valid(p.atMs, nowMs)) { retire(p.f); inc("stale"); return null }
        if (!near9115(p.raw, raw)) { retire(p.f); inc("amountMoved"); return null }
        val remaining = FRESH_MS_9115 - (nowMs - p.atMs)
        val q = try { p.f.get(minOf(WAIT_MS_9115, remaining), TimeUnit.MILLISECONDS) }
            catch (_: InterruptedException) { Thread.currentThread().interrupt(); null }
            catch (_: Exception) { null }
            finally { retire(p.f) }
        if (q == null) { inc("failed"); return null }
        if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin) > remaining) { inc("stale"); return null }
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
    /** The final sign's sell-back quote of [raw] tokens: the prefetched one when it has answered, else the first of it and a new [quote]. */
    fun takeOrQuote9738(mint: String, raw: Long, quote: (Long) -> SwapQuote, nowMs: Long = System.currentTimeMillis()): SwapQuote {
        val begin = System.nanoTime()
        val p = claim(mint)
        if (p == null) { inc("none"); return quote(raw) }
        if (!valid(p.atMs, nowMs)) { retire(p.f); inc("stale"); return quote(raw) }
        if (!near9115(p.raw, raw)) { retire(p.f); inc("amountMoved"); return quote(raw) }
        val remaining = FRESH_MS_9115 - (nowMs - p.atMs)
        if (p.f.isDone) {
            val q = try { p.f.get() } catch (_: Throwable) { null }
            if (q != null && TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin) <= remaining) { inc("used"); try { PipelineHealthCollector.labelInc("BUY_SELL_PROOF_PREFETCH_USED_9115") } catch (_: Throwable) {}; return scaled9115(q, p.raw, raw) }
            inc("failed"); return quote(raw)
        }
        inc("hedged9738")
        val second: Future<SwapQuote?> = try { hedgePool9738.submit(Callable { try { quote(raw) } catch (_: Exception) { null } }) }
            catch (_: RejectedExecutionException) {
                inc("hedgeFull")
                retire(p.f)
                return quote(raw)
            }
        return first9738(p.f, second, p.raw, raw, HEDGE_WAIT_MS_9738, remaining, begin)
            ?: throw IllegalStateException("sell-back quote unanswered")
    }

    /** A still-fresh prefetch may win. Its remaining age budget never expires the newer quote. */
    internal fun first9738(prefetched: Future<SwapQuote?>, second: Future<SwapQuote?>, fromRaw: Long, toRaw: Long,
                           waitMs: Long, remainingMs: Long = FRESH_MS_9115, begin: Long = System.nanoTime()): SwapQuote? {
        val budget = TimeUnit.MILLISECONDS.toNanos(waitMs)
        fun elapsed() = System.nanoTime() - begin
        fun expired() = TimeUnit.NANOSECONDS.toMillis(elapsed()) > remainingMs
        var aDead = false
        var bDead = false
        try {
            while (elapsed() < budget && !Thread.currentThread().isInterrupted) {
                if (!aDead && expired()) {
                    inc("stale")
                    retire(prefetched)
                    aDead = true
                }
                if (!aDead && prefetched.isDone) {
                    val q = try { prefetched.get() } catch (_: ExecutionException) { null } catch (_: CancellationException) { null }
                    if (q != null && !expired() && elapsed() < budget) {
                        inc("used")
                        return scaled9115(q, fromRaw, toRaw)
                    }
                    aDead = true
                }
                if (!bDead && second.isDone) {
                    val q = try { second.get() } catch (_: ExecutionException) { null } catch (_: CancellationException) { null }
                    if (q != null && elapsed() < budget) { inc("hedgeWon9738"); return q }
                    bDead = true
                }
                if (aDead && bDead) break
                TimeUnit.NANOSECONDS.sleep(minOf(10_000_000L, budget - elapsed()))
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            retire(prefetched)
            if (!second.isDone) second.cancel(true)
        }
        inc("failed")
        return null
    }

    /** Pure: [b] within 10 % of [a] (both positive). */
    internal fun near9115(a: Long, b: Long): Boolean = a > 0L && b > 0L && kotlin.math.abs(a - b).toDouble() / a.toDouble() <= NEAR_9115

    /** Pure: the sell-back [q] of [fromRaw] tokens, scaled to [toRaw] tokens (the round-trip ratio is what is checked). */
    internal fun scaled9115(q: SwapQuote, fromRaw: Long, toRaw: Long): SwapQuote =
        if (fromRaw == toRaw || fromRaw <= 0L) q else q.copy(outAmount = (q.outAmount.toDouble() * toRaw.toDouble() / fromRaw.toDouble()).toLong(), inAmount = toRaw)

    fun statusLine9115(): String = "sellProof9115{" + listOf("started", "used", "none", "stale", "amountMoved", "failed", "startFailed", "startFull", "hedgeFull", "hedged9738", "hedgeWon9738")
        .joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } + " rule=the buy's sell-back quote runs beside the build; the final sign uses it when fresh (8 s) and within 10 % of the final amount}"

    internal fun resetForTest9115() { synchronized(pending) { pending.values.forEach { retire(it.f) }; pending.clear(); counts.clear() } }
}
