package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9261 §WHO_ALLOCATES_THE_GIGABYTES — owner, 4 Dec 19:35: fix the memory crash too. 5.0.9244 crashed OutOfMemoryError
 * at 3.1 h (512 MB heap). Its report: allocation 3.0 - 13.6 GB/min, GC 6 - 24 s per sampled interval, live floor ~300 MB
 * (census 103 - 116 MB, the rest unattributed); the heap map at 508/512 MB (32 min) shows no single owner over 12 MB retained
 * and 182 MB of dropped garbage (LinkedHashSet bodies 30 MB, a copied map's iterator 25 MB, Strings 17 MB, map entries 13 MB,
 * StringBuilders 12 MB) — what exists at the dump, not who builds it. Nothing names the allocating code, so nothing can be
 * cut without guessing.
 *
 * This meters it: for [WINDOW_MS_9261] in every [PERIOD_MS_9261] the runtime's allocation counters are on
 * (android.os.Debug.startAllocCounting; off between windows, so the counting cost is bounded), every pipeline pass
 * (CycleClock9238) records the bytes its own thread allocated in each stage, and the window's global allocation is read
 * beside it — so the brief says which stage allocates how much, and what share of the app's allocation the passes are.
 * Measurement only. A runtime whose counters do not answer shows `counters=OFF`.
 */
object AllocMeter9261 {
    private const val WINDOW_MS_9261 = 120_000L
    private const val PERIOD_MS_9261 = 20 * 60_000L
    private const val FIRST_AFTER_MS_9261 = 3 * 60_000L
    private val startedAt = System.currentTimeMillis()
    @Volatile private var openUntil = 0L
    @Volatile private var nextAt = startedAt + FIRST_AFTER_MS_9261
    @Volatile private var countersAnswer = true
    @Volatile private var windowGlobalStart = 0L
    @Volatile private var windowStartMs = 0L
    private val globalBytes = AtomicLong(0L)
    private val globalMs = AtomicLong(0L)
    private val windows = AtomicLong(0L)
    private val passes = AtomicLong(0L)
    private val stageBytes = ConcurrentHashMap<String, AtomicLong>()
    private val stagePasses = ConcurrentHashMap<String, AtomicLong>()

    /** The runtime's cumulative bytes allocated (64-bit, no counting needed), or -1 where it does not answer. */
    internal fun runtimeAllocated9261(): Long = try { android.os.Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull() ?: -1L } catch (_: Throwable) { -1L }

    /** Is the meter's window open now? Opens / closes the runtime counters at the window's edges. */
    @Suppress("DEPRECATION")
    fun open9261(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!countersAnswer) return false
        if (nowMs < openUntil) return true
        synchronized(this) {
            if (nowMs < openUntil) return true
            if (openUntil > 0L) {   // a window just ended: read its global total, stop the counters
                try {
                    val g = runtimeAllocated9261()
                    if (g >= 0L && windowGlobalStart >= 0L && g >= windowGlobalStart) { globalBytes.addAndGet(g - windowGlobalStart); globalMs.addAndGet(nowMs - windowStartMs) }
                    android.os.Debug.stopAllocCounting()
                } catch (_: Throwable) {}
                openUntil = 0L
            }
            if (nowMs < nextAt) return false
            return try {
                android.os.Debug.startAllocCounting()
                windowGlobalStart = runtimeAllocated9261()
                windowStartMs = nowMs; openUntil = nowMs + WINDOW_MS_9261; nextAt = nowMs + PERIOD_MS_9261
                windows.incrementAndGet()
                true
            } catch (_: Throwable) { countersAnswer = false; false }
        }
    }

    /** Bytes the calling thread has allocated while the counters are on (unsigned 32-bit counter, widened). */
    @Suppress("DEPRECATION")
    fun threadBytes9261(): Long = try { android.os.Debug.getThreadAllocSize().toLong() and 0xffffffffL } catch (_: Throwable) { 0L }

    /** CycleClock9238.record9238: one metered pass's (stage, bytes). */
    fun notePass9261(stages: List<Pair<String, Long>>) {
        passes.incrementAndGet()
        for ((s, b) in stages) {
            stageBytes.computeIfAbsent(s) { AtomicLong(0L) }.addAndGet(b)
            stagePasses.computeIfAbsent(s) { AtomicLong(0L) }.incrementAndGet()
        }
    }

    // ── V5.0.9263 — the jobs outside the passes ──────────────────────────────────────────────────────────────────────
    // 9261's first window (owner's 23:06 report): passes 3,344 MB of the window's ~11 GB (global 5,494 MB/min) — about 30 %.
    // The CPU sample (hotFrames9031) names the other owners: supervisor workers 16.2 %, fast lane 9.3 %, the toolkit sheet
    // refresh 6.7 %, learning ticks 4.0 % (shadow proof, the labeler, exit regret), shadow evidence 1.3 %; library tops
    // regex, String building, upper-casing, Telegram HTML parsing, SQLite cursors. Each of those jobs is now metered by name
    // in the same windows (a job that hops threads mid-way is not counted).
    class Mark9263(val threadId: Long, val bytes: Long)
    private val jobBytes = ConcurrentHashMap<String, AtomicLong>()
    private val jobRuns = ConcurrentHashMap<String, AtomicLong>()

    /** Start metering a job on this thread; null while the window is closed. */
    fun begin9263(): Mark9263? = if (open9261()) Mark9263(Thread.currentThread().id, threadBytes9261()) else null

    /** End a job begun with [begin9263]; counted only on the same thread with a non-negative delta. */
    fun end9263(job: String, m: Mark9263?) {
        if (m == null || Thread.currentThread().id != m.threadId) return
        val d = threadBytes9261() - m.bytes
        if (d < 0L) return
        jobBytes.computeIfAbsent(job) { AtomicLong(0L) }.addAndGet(d)
        jobRuns.computeIfAbsent(job) { AtomicLong(0L) }.incrementAndGet()
    }

    /** Meter a non-suspending [block] as [job]. */
    fun <T> meter9263(job: String, block: () -> T): T {
        val m = begin9263()
        try { return block() } finally { end9263(job, m) }
    }

    fun statusLine9261(): String {
        val total = stageBytes.values.sumOf { it.get() }
        val minutes = globalMs.get() / 60_000.0
        val globalMbMin = if (minutes > 0.0) globalBytes.get() / 1_048_576.0 / minutes else Double.NaN
        val stages = stageBytes.entries.sortedByDescending { it.value.get() }.joinToString(" ") { (k, v) ->
            val n = stagePasses[k]?.get() ?: 1L
            "$k{${v.get() / 1_048_576}MB ${v.get() / n / 1024}KB/pass}"
        }.ifBlank { "-" }
        return "allocMeter9261[counters=${if (countersAnswer) "ON" else "OFF"} windows=${windows.get()} meteredPasses=${passes.get()} " +
            "passBytes=${total / 1_048_576}MB global=${if (globalMbMin.isFinite()) "%.0f".format(globalMbMin) else "-"}MB/min " +
            "stages{$stages} jobs{${jobBytes.entries.sortedByDescending { it.value.get() }.joinToString(" ") { (k, v) ->
                "$k{${v.get() / 1_048_576}MB ${v.get() / (jobRuns[k]?.get() ?: 1L) / 1024}KB/run}" }.ifBlank { "-" }}} rule=2 min in every 20 the runtime's allocation counters are on: the bytes each pipeline stage's own " +
            "thread allocates, beside the app's total in the same windows; measurement only]"
    }
}
