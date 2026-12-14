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
    // V5.0.9453 — the second window opens 10 min after the first (then every 20 min): the 20:27 report (16.6 min up) held only
    //    the first window, taken in the startup restore (global 795 MB/min there against 1,883 MB/min for the run)
    internal const val SECOND_AFTER_MS_9453 = 10 * 60_000L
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

    /** Pure (V5.0.9453): the gap to the next window after [opened] windows (before this one): 10 min after the first, then 20. */
    internal fun nextGapMs9453(opened: Long): Long = if (opened == 0L) SECOND_AFTER_MS_9453 else PERIOD_MS_9261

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
                    releaseCounters9366()   // V5.0.9366 — the window lets go of the counters; a job metering its own thread keeps them on
                } catch (_: Throwable) {}
                openUntil = 0L
            }
            if (nowMs < nextAt) return false
            return try {
                holdCounters9366()   // V5.0.9366 — counted holders: the window and any job metering its own thread
                windowGlobalStart = runtimeAllocated9261()
                windowStartMs = nowMs; openUntil = nowMs + WINDOW_MS_9261; nextAt = nowMs + nextGapMs9453(windows.get())
                windows.incrementAndGet()
                true
            } catch (_: Throwable) { countersAnswer = false; false }
        }
    }

    // ── V5.0.9366 §A_JOB_IS_CHARGED_ONLY_WHAT_ITS_OWN_THREAD_ALLOCATES — owner, 10 Dec 16:21: "its still extremely choked".
    //    The 16:15 report (5.0.9364, 25 min up): GC blocking 62 % of the wall clock; jobCost8813 catchHead9069 47,006 MB,
    //    launchReplay 21,700 MB, treeParse 14,512 MB, cortexCloseCommit 11,262 MB, edgeSeenSeed 5,640 MB — about 100 GB against
    //    the ~98 GB the whole process allocated in those 25 minutes (gc9246 allocSinceStart 3,866 MB/min). Those columns are what
    //    the PROCESS allocated while each job ran (8813: "upper bound: other threads allocate too"), so they overlap and name no
    //    owner; inside the meter's two windows 72 % of the app's allocation had no metered owner at all. A job now holds the
    //    runtime's counters on for its own run and is charged its own thread's bytes, read at every cooperation slice (the
    //    32-bit thread counter cannot wrap between slices), once per name per [OWN_SAMPLE_GAP_MS_9366]. Measurement only. ──
    private const val OWN_SAMPLE_GAP_MS_9366 = 30L * 60_000L
    private val holders9366 = java.util.concurrent.atomic.AtomicInteger(0)
    private val holderLock9366 = Any()
    private val ownLastSample9366 = ConcurrentHashMap<String, Long>()

    /** The runtime's allocation counters go on with their first holder. */
    @Suppress("DEPRECATION")
    internal fun holdCounters9366() = synchronized(holderLock9366) {
        if (holders9366.get() == 0) { android.os.Debug.startAllocCounting(); epoch9366.incrementAndGet() }   // a throw leaves no holder counted
        holders9366.incrementAndGet()
    }

    /** ... and off with their last. */
    @Suppress("DEPRECATION")
    internal fun releaseCounters9366() = synchronized(holderLock9366) {
        if (holders9366.get() <= 0) return@synchronized
        if (holders9366.decrementAndGet() == 0) android.os.Debug.stopAllocCounting()
    }

    private val epoch9366 = AtomicLong(0L)
    /** The counters' current on-period (it changes each time they are switched on), or -1 while they are off. A thread's
     *  bytes between two reads in the same period are exact; across periods they are not. */
    fun epoch9366(): Long = if (holders9366.get() > 0) epoch9366.get() else -1L

    /** Pure: bytes between two reads of the unsigned 32-bit thread counter (one wrap at most between reads). */
    internal fun wrapDelta9366(before: Long, after: Long): Long = (after - before) and 0xffffffffL

    /** One job's own-thread metering, held on its thread. */
    class Own9366(val job: String) { var last = 0L; var bytes = 0L }
    private val own9366 = ThreadLocal<Own9366?>()

    /** Pure: may [job] be metered now, last metered at [lastMs] (null: never)? */
    internal fun ownDue9366(lastMs: Long?, nowMs: Long): Boolean = lastMs == null || nowMs - lastMs >= OWN_SAMPLE_GAP_MS_9366

    /** Start charging this thread's bytes to [job]; null when this thread already meters one, or [job] was metered recently. */
    fun ownBegin9366(job: String, nowMs: Long = System.currentTimeMillis()): Own9366? {
        if (!countersAnswer || own9366.get() != null) return null
        if (!ownDue9366(ownLastSample9366[job], nowMs)) return null
        ownLastSample9366[job] = nowMs
        return try {
            holdCounters9366()
            Own9366(job).also { it.last = threadBytes9261(); own9366.set(it) }
        } catch (_: Throwable) { null }
    }

    /** A cooperation slice of the running job: its bytes since the last slice. Cheap when no job is metered here. */
    fun ownSample9366() {
        val o = own9366.get() ?: return
        val now = threadBytes9261()
        o.bytes += wrapDelta9366(o.last, now); o.last = now
    }

    /** End [o]: its own bytes, or -1 when it was not metered. */
    fun ownEnd9366(o: Own9366?): Long {
        if (o == null || own9366.get() !== o) return -1L
        return try { ownSample9366(); o.bytes } finally { own9366.set(null); releaseCounters9366() }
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
    class Mark9263(val threadId: Long, val bytes: Long,
                   val allocationEnabled9508: Boolean = true,
                   val activePass9508: CycleClock9238.Pass9238? = null,
                   val startedNs9508: Long = 0L,
                   val wrappedStage9508: String? = null)
    private val jobBytes = ConcurrentHashMap<String, AtomicLong>()
    private val jobRuns = ConcurrentHashMap<String, AtomicLong>()

    /** Bytes keep their existing window. A bound pipeline pass also retains this child's wall time. */
    fun begin9263(): Mark9263? {
        val allocation = open9261()
        val pass = CycleClock9238.currentPass9508()
        if (!allocation && pass == null) return null
        return Mark9263(Thread.currentThread().id, if (allocation) threadBytes9261() else 0L,
            allocation, pass, if (pass == null) 0L else System.nanoTime(), pass?.timedStage9508)
    }

    /** End a job begun with [begin9263]; counted only on the same thread with a non-negative delta. */
    fun end9263(job: String, m: Mark9263?) {
        if (m == null || Thread.currentThread().id != m.threadId) return
        // part9367 already wraps its allocation meter in timed9238 with the same name.
        // Keep one child record there, while manual native/POST/SHEET_REST boundaries
        // gain timing even outside an allocation window. Never manufacture byte runs.
        if (m.activePass9508 != null && job != m.wrappedStage9508) {
            CycleClock9238.recordChild9508(m.activePass9508, job, (System.nanoTime() - m.startedNs9508) / 1_000_000L)
        }
        if (!m.allocationEnabled9508) return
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

    /**
     * V5.0.9449 — every metered job in full, on its own line. The 14:57 report's brief clipped [statusLine9261] at 900
     * characters (TradePath9074.clip9245) inside its jobs list, after POST_REGISTER_PRIME_9448: SHEET_REST_9448, the
     * POST_COMMON_SCALE / OPPORTUNITY / SNAPSHOT parts and LABELER_LOOP_MARK_9414 never reached the export. Measurement only.
     */
    fun jobsLine9449(): String = "allocJobs9449[" + jobBytes.entries.sortedByDescending { it.value.get() }.joinToString(" ") { (k, v) ->
        "$k{${v.get() / 1_048_576}MB ${v.get() / (jobRuns[k]?.get() ?: 1L) / 1024}KB/run n${jobRuns[k]?.get() ?: 0L}}" }.ifBlank { "-" } +
        " rule=every job the allocation counters metered, unclipped: MB in the metered windows, KB a run, runs]"
}
