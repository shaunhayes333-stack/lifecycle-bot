package com.lifecyclebot.network

import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9116 §THE_TRADE_QUOTE_IS_HEDGED — owner, 30 Nov: a cleared buy or sell is confirmed on chain within 5 s. A trade
 * quote asked its two Jupiter routes ONE AFTER THE OTHER: a buy tried the Ultra binding order twice (each GET with its own
 * retry, a 4.5 s call clock, 250 ms between) before the v6 quote; an exit tried v6 first, then Ultra. The 17:08 report:
 * jupiterLatency8489 n=12 fail=8 medianOkMs=386 and QUOTE_TRY->QUOTE_OK avg 1427 ms / max 3320 ms — a failing first route
 * spent seconds before the second was even asked. Now the preferred route is asked first and, when it has not answered
 * within [HEDGE_AFTER_MS_9116] (about twice the measured 386 ms median of a good quote) or it failed, the other route is
 * asked beside it; the first good answer is used and the whole quote is bounded by [DEADLINE_MS_9116]. Both routes were
 * already this quote's routes (the fallback order is unchanged when the preferred one answers in time).
 */
object QuoteHedge9116 {
    class DeadlineReached(ms: Long) : RuntimeException("quote hedge timeout after ${ms} ms (9116)")
    const val HEDGE_AFTER_MS_9116 = 800L
    const val DEADLINE_MS_9116 = 3_000L
    private const val POLL_MS_9116 = 15L

    private val pool: ExecutorService by lazy {
        java.util.concurrent.ThreadPoolExecutor(
            12, 12, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue<Runnable>(32),
            { r -> Thread(r, "quote-hedge-9116").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    }
    // V5.0.9676 — nested race9116 calls (JupiterApi v2 build + v6 quote inside outer primary) must not share `pool`:
    // 4 concurrent buys could otherwise occupy all 12 threads and immediately trigger AbortPolicy rejections.
    internal val nestedPool9676: ExecutorService by lazy {
        java.util.concurrent.ThreadPoolExecutor(
            8, 8, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue<Runnable>(32),
            { r -> Thread(r, "quote-hedge-inner-9676").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    }
    private val counts = ConcurrentHashMap<String, AtomicLong>()
    private fun inc(k: String) { counts.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }

    /** Which route answered: the [Won9116.value], whether it was the [Won9116.secondary], and the primary's failure if any. */
    internal class Won9116<T>(val value: T, val secondary: Boolean, val primaryError: Throwable?)

    /**
     * [primary] now; [secondary] beside it once [primary] failed or is [hedgeAfterMs] old; the first success wins, the
     * primary preferred when both are done. Throws the last failure when both fail, or a timeout past [deadlineMs].
     */
    internal fun <T> race9116(primary: () -> T, secondary: () -> T, hedgeAfterMs: Long = HEDGE_AFTER_MS_9116,
                     deadlineMs: Long = DEADLINE_MS_9116, exec: ExecutorService = pool): Won9116<T> {
        val t0 = System.currentTimeMillis()
        var pErr: Throwable? = null
        val p: Future<T>? = try {
            exec.submit(Callable { primary() })
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            pErr = e; inc("rejected"); null
        }
        var s: Future<T>? = null
        var sErr: Throwable? = null
        try {
            while (true) {
                val now = System.currentTimeMillis()
                if (p != null && p.isDone && pErr == null) {
                    try { return Won9116(p.get(), false, null).also { inc(if (s == null) "primaryInTime" else "primaryWonHedged") } }
                    catch (e: java.util.concurrent.ExecutionException) { pErr = e.cause ?: e }
                    catch (e: Throwable) { pErr = e }
                }
                val sf = s
                if (sf != null && sf.isDone && sErr == null) {
                    try { return Won9116(sf.get(), true, pErr).also { inc("secondaryWon") } }
                    catch (e: java.util.concurrent.ExecutionException) { sErr = e.cause ?: e }
                    catch (e: Throwable) { sErr = e }
                }
                if (s == null && sErr == null && (pErr != null || now - t0 >= hedgeAfterMs)) {
                    s = try {
                        exec.submit(Callable { secondary() }).also { inc("hedged") }
                    } catch (e: java.util.concurrent.RejectedExecutionException) {
                        sErr = e; inc("rejected"); null
                    }
                }
                if (pErr != null && sErr != null) { inc("bothFailed"); throw (sErr as? Exception ?: RuntimeException(sErr)) }
                if (now - t0 >= deadlineMs) { inc("deadline"); throw DeadlineReached(deadlineMs) }
                Thread.sleep(POLL_MS_9116)
            }
        } finally {
            p?.let { if (!it.isDone) it.cancel(true) }
            s?.let { if (!it.isDone) it.cancel(true) }
        }
    }

    fun statusLine9116(): String = "quoteHedge9116{" + listOf("primaryInTime", "hedged", "primaryWonHedged", "secondaryWon", "bothFailed", "deadline", "rejected")
        .joinToString(" ") { "$it=${counts[it]?.get() ?: 0}" } + " hedgeAfterMs=$HEDGE_AFTER_MS_9116 deadlineMs=$DEADLINE_MS_9116}"

    internal fun resetForTest9116() { counts.clear() }
}
