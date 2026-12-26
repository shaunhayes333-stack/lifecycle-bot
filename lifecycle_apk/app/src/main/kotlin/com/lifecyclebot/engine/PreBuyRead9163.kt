package com.lifecyclebot.engine

import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9163 §THE_PRE_BUY_TOKEN_READ_RUNS_BESIDE_THE_BUY — owner, 2 Dec 02:57: "buys are meant to be landing within 5
 * secinds after a buy signal". 02:50 (5.0.9162) WEIRDCORE: LIVE BUY START at +0.1 s, the pump leg's first mark at +4.0 s.
 * Between them the leg read the wallet's whole token-account set (SolanaWallet.getTokenAccountsWithDecimalsBounded, up to
 * 5 s) only to know how many of this coin were held before the buy — a number used after the broadcast, to measure what
 * arrived (and 0 for a coin not held). The read now starts at the same point on its own thread and is sampled once without waiting
 * immediately before submission. A later result may already include the buy. A failed, cancelled or timed-out read is unknown. Substituting zero would count the
 * entire pre-existing holding as newly purchased.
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
            pool.submit(java.util.concurrent.Callable { quantityOrUnknown(read) })
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // V5.0.9676 — NaN means read failed/unavailable; never substitute 0.0 for an unknown pre-buy balance.
            java.util.concurrent.CompletableFuture.completedFuture(Double.NaN)
        }
    }

    private inline fun quantityOrUnknown(read: () -> Double): Double = try {
        read().takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        Double.NaN
    } catch (_: Exception) {
        Double.NaN
    }

    /** Unknown can never prove a positive wallet delta. An observed zero is a valid baseline. */
    fun await(f: Future<Double>, timeoutMs: Long = 5_000L): Double {
        val t0 = System.currentTimeMillis()
        return quantityOrUnknown { f.get(timeoutMs, TimeUnit.MILLISECONDS) }
            .also { awaited.incrementAndGet(); awaitedMs.addAndGet(System.currentTimeMillis() - t0) }
    }

    /** Freeze prior inventory before the submission boundary. A delayed job must never read its own fill. */
    fun beforeSend(f: Future<Double>): Double {
        if (f.isDone) return await(f, 0L)
        f.cancel(false)
        return Double.NaN
    }

    /** A diagnostic must not turn an unavailable balance into an observed zero. */
    fun peek(f: Future<Double>): String {
        if (!f.isDone) return "pending"
        val quantity = quantityOrUnknown { f.get() }
        return if (quantity.isFinite()) "%.4f".format(java.util.Locale.US, quantity) else "unknown"
    }

    fun statusLine9163(): String = "preBuyRead9163{started=${started.get()} awaited=${awaited.get()} waitAfterSendMs=${awaitedMs.get()} " +
        "rule=the pre-buy token read runs beside the buy and must finish before the send to establish prior inventory}"
}
