package com.lifecyclebot.engine

import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9163 §THE_PRE_BUY_TOKEN_READ_RUNS_BESIDE_THE_BUY — owner, 2 Dec 02:57: "buys are meant to be landing within 5
 * secinds after a buy signal". 02:50 (5.0.9162) WEIRDCORE: LIVE BUY START at +0.1 s, the pump leg's first mark at +4.0 s.
 * Between them the leg read the wallet's whole token-account set (SolanaWallet.getTokenAccountsWithDecimalsBounded, up to
 * 5 s) only to know how many of this coin were held before the buy — a number used after the broadcast, to measure what
 * arrived (and 0 for a coin not held). The read now starts at the same point on its own thread and is awaited where it is
 * used, after the send; the request leaves before the transaction is built, so it reads the pre-buy state. A failed or
 * timed-out read is 0.0, as before.
 */
object PreBuyRead9163 {
    private val pool = java.util.concurrent.ThreadPoolExecutor(
        4, 4, 30L, TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue<Runnable>(16),
        { r -> Thread(r, "preBuyRead9163").apply { isDaemon = true } },
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }
    private val started = AtomicLong(0L)
    private val awaitedMs = AtomicLong(0L)
    private val awaited = AtomicLong(0L)

    /** Start [read] now; the buy goes on. */
    fun start(read: () -> Double): Future<Double> {
        started.incrementAndGet()
        return try {
            pool.submit(java.util.concurrent.Callable { try { read() } catch (_: Throwable) { 0.0 } })
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // V5.0.9676 — NaN means read failed/unavailable; never substitute 0.0 for an unknown pre-buy balance.
            java.util.concurrent.CompletableFuture.completedFuture(Double.NaN)
        }
    }

    /** The value where it is used (after the send); 0.0 on failure or after [timeoutMs]. */
    fun await(f: Future<Double>, timeoutMs: Long = 5_000L): Double {
        val t0 = System.currentTimeMillis()
        return try { f.get(timeoutMs, TimeUnit.MILLISECONDS) } catch (_: Throwable) { 0.0 }
            .also { awaited.incrementAndGet(); awaitedMs.addAndGet(System.currentTimeMillis() - t0) }
    }

    /** For a log line: the value if read, else "pending". */
    fun peek(f: Future<Double>): String = if (f.isDone) "%.4f".format(java.util.Locale.US, try { f.get() } catch (_: Throwable) { 0.0 }) else "pending"

    fun statusLine9163(): String = "preBuyRead9163{started=${started.get()} awaited=${awaited.get()} waitAfterSendMs=${awaitedMs.get()} " +
        "rule=the pre-buy token read runs beside the buy and is awaited after the send}"
}
