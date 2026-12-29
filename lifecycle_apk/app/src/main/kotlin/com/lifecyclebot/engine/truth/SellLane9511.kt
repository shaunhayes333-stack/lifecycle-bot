package com.lifecyclebot.engine.truth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9511 — the threads a live exit sale starts on (LiveSellLane9511), and the decision instant it carries. Owns
 * nothing else: no exit rule, door, size, price or route. Pure parts are companion functions.
 */
class SellLane9511(private val threads: Int = THREADS_9511, name: String = "AATE-LiveSell-9511") {
    private val launched = AtomicLong()
    private val started = AtomicLong()
    private val notApplied = AtomicLong()
    private val waits = LongArray(WAITS_9511)
    private var waitCount = 0

    private val executor: ThreadPoolExecutor =
        ThreadPoolExecutor(threads, threads, 30L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>()) { r ->
            Thread(r, name).apply { isDaemon = true; priority = Thread.NORM_PRIORITY + 2 }
        }.apply { allowCoreThreadTimeOut(true) }
    private val dispatcher = executor.asCoroutineDispatcher()

    @Synchronized private fun noteWait(ms: Long) { waits[waitCount % WAITS_9511] = ms.coerceAtLeast(0L); waitCount++ }

    @Synchronized private fun recentWaits9511(): List<Long> = (0 until minOf(waitCount, WAITS_9511)).map { waits[it] }

    /**
     * Start [sale] now on this lane. [stamp] records the decision instant first; a sale that comes back not applied
     * calls [withdraw], so a later sale never inherits that decision (V5.0.9142).
     */
    fun launch(scope: CoroutineScope, reason: String, nowMs: Long, stamp: (Long) -> Unit, withdraw: () -> Unit,
               sale: suspend () -> Boolean) {
        try { stamp(decidedAt9511(reason, nowMs)) } catch (_: Throwable) {}
        launched.incrementAndGet()
        scope.launch(dispatcher) {
            started.incrementAndGet()
            noteWait(System.currentTimeMillis() - nowMs)
            val applied = sale()
            if (!applied) {
                notApplied.incrementAndGet()
                try { withdraw() } catch (_: Throwable) {}
            }
        }
    }

    fun statusLine9511(): String {
        val w = recentWaits9511()
        return "liveSellLane9511{launched=${launched.get()} started=${started.get()} notApplied=${notApplied.get()} " +
            "queueMs{p50=${quantile9511(w, 0.5) ?: "-"} p90=${quantile9511(w, 0.9) ?: "-"} max=${w.maxOrNull() ?: "-"}} threads=$threads " +
            "rule=a live exit sale starts on its own threads the moment its rule decides and stamps that decision; " +
            "decision -> landing target <= 5 s (owner, 14 Dec)}"
    }

    fun close9511() { try { executor.shutdownNow() } catch (_: Throwable) {} }

    companion object {
        const val THREADS_9511 = 8
        const val PROFIT_FLOOR_PREFIX_9511 = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_"
        private const val TRIGGER_MAX_AGE_MS_9511 = 60_000L
        private const val WAITS_9511 = 128

        /**
         * Pure: the instant [reason]'s rule decided, seen at [nowMs]. A profit-floor sale names its first breach mark
         * (LiveProfitLock9499: PREFIX + trigger + "_" + epoch); every other exit decides when it is offered.
         */
        fun decidedAt9511(reason: String, nowMs: Long): Long {
            val i = reason.indexOf(PROFIT_FLOOR_PREFIX_9511)
            if (i < 0) return nowMs
            val trigger = reason.substring(i + PROFIT_FLOOR_PREFIX_9511.length).takeWhile { it.isDigit() }.toLongOrNull()
                ?: return nowMs
            return if (nowMs - trigger in 0L..TRIGGER_MAX_AGE_MS_9511) trigger else nowMs
        }

        // Only the validated full-lock reason carries its own first crossing.
        // A fallback call timestamp is never evidence of an observed trigger.
        internal fun floorClock9879(reason: String, nowMs: Long): Long? {
            if (!reason.startsWith(PROFIT_FLOOR_PREFIX_9511)) return null
            val suffix = reason.removePrefix(PROFIT_FLOOR_PREFIX_9511).removeSuffix("_RED_9513")
            val epoch = suffix.substringAfter('_', "").toLongOrNull() ?: return null
            val at = suffix.substringBefore('_').toLongOrNull() ?: return null
            return at.takeIf { epoch > 0L && it > 0L && nowMs - it in 0L..TRIGGER_MAX_AGE_MS_9511 }
        }

        /** Pure: the p-th quantile (nearest rank) of [values], or null when empty. */
        fun quantile9511(values: List<Long>, p: Double): Long? {
            if (values.isEmpty()) return null
            val s = values.sorted()
            return s[kotlin.math.ceil((s.size - 1) * p).toInt().coerceIn(0, s.size - 1)]
        }
    }
}
