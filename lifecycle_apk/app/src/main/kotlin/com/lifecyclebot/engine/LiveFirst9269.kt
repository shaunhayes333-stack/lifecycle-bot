package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9269 §LIVE_FIRST — owner, 5 Dec 12:52: "theres processes running in the main memory loop that dont need to be tho".
 *
 * 5.0.9265 at 12:03 (34 min up): GC blocking 1,213 s of 2,068 s, 5-12 GB allocated a minute, heap 88 % (98 % at the heap
 * log), memory pressure SOFT. Jobs in the trading process that decide no live trade (their own headers say so):
 *  - the shadow evidence tick, every 5 s bot loop: the paper meme families (MemeStrategies8546, open PAPER only), the
 *    evidence and explore shadow books (EvidenceShadow8344, ExploreShadow8347), the meme paper book (MemePaperTrader8544,
 *    "OFF in LIVE: opens nothing") — 3.7 MB allocated a run, 2.4 % of the running stacks;
 *  - VaultFollow9076 ("Measurement only: nothing here decides a trade"): up to 4,000 decided coins followed on chain for
 *    24 h every 10 s, 10.7 s of CPU a minute on its own thread.
 * They keep running (nothing is killed); in LIVE they run at full cadence only while the heap has room: memory pressure
 * NORMAL every tick, SOFT at most once per six base periods, HARD / CRITICAL at most once per 5 min. In PAPER the shadow
 * books are the paper trader's own work and are not throttled.
 */
object LiveFirst9269 {
    internal const val HARD_GAP_MS_9269 = 5L * 60_000L
    private val lastRun = ConcurrentHashMap<String, Long>()
    private val ran = ConcurrentHashMap<String, AtomicLong>()
    private val held = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: the least gap between runs of a job whose own period is [baseMs] at memory [pressure]. */
    internal fun gapMs9269(pressure: String, baseMs: Long): Long = when (pressure.uppercase()) {
        "NORMAL" -> 0L
        "SOFT" -> baseMs * 6L
        else -> HARD_GAP_MS_9269
    }

    internal class BlockingGcPressure {
        private var lastAt = -1L
        private var lastBlocked = -1L
        private var level = "NORMAL"

        @Synchronized fun read(now: Long, blockedMs: () -> Long): String {
            val elapsed = now - lastAt
            if (lastAt >= 0 && elapsed in 0L until 15_000L) return level
            val total = blockedMs()
            level = if (lastAt < 0 || elapsed <= 0 || lastBlocked < 0 || total < lastBlocked) "NORMAL"
                else {
                    val share = (total - lastBlocked).toDouble() / elapsed
                    when {
                        share >= 0.5 -> "HARD"
                        share >= 0.2 -> "SOFT"
                        else -> "NORMAL"
                    }
                }
            lastAt = now
            lastBlocked = total
            return level
        }
    }

    private val gcPressure = BlockingGcPressure()

    internal fun gcPressureLevel9650(): RetentionPolicy8136.Pressure {
        val raw = gcPressure.read(System.nanoTime() / 1_000_000L) {
            try { android.os.Debug.getRuntimeStat("art.gc.blocking-gc-time")?.toLongOrNull() ?: -1L }
            catch (_: Throwable) { -1L }
        }
        return when (raw) {
            "CRITICAL" -> RetentionPolicy8136.Pressure.CRITICAL
            "HARD" -> RetentionPolicy8136.Pressure.HARD
            "SOFT" -> RetentionPolicy8136.Pressure.SOFT
            else -> RetentionPolicy8136.Pressure.NORMAL
        }
    }

    internal fun pressureNow9269(): String = pressure9269()

    private fun pressure9269(): String {
        val gc = gcPressureLevel9650()
        return try { MemoryGuard7977.unifiedPressureSnapshot9650(gcLevelOverride = gc).level.name }
        catch (_: Throwable) { gc.name }
    }

    /** May the non-trading [job] (own period [baseMs]) run now? Counts the run or the hold. */
    fun mayRun9269(job: String, baseMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = lastRun[job] ?: 0L
        val ok = nowMs - last >= gapMs9269(pressure9269(), baseMs)
        if (ok) lastRun[job] = nowMs
        (if (ok) ran else held).computeIfAbsent(job) { AtomicLong(0L) }.incrementAndGet()
        return ok
    }

    // ── V5.0.9453 §TRADING_FIRST — owner, 12 Dec 20:28: "its not trading at all this is dumb as fuck"; asked whether AATE may
    //    pause its learning, shadow-grading and research work while live and short on memory so buying and selling get the
    //    phone first (it resumes when memory frees up; nothing is deleted), he chose "Yes, trading first".
    //    The 20:27 report (5.0.9452, 16.6 min up, LIVE): threads blocked on collection 78 % since start and 84 % of the last
    //    72 s, 1,883 MB allocated a minute; heard 694 coins, decided 288; 281 of the 376 coins heard from their pump.fun
    //    prints never decided; heard -> decision p50 540 s; liveFirst9269 already held the shadow evidence books (ran 11, held
    //    47) and the vault follow (ran 6, held 66) at HARD. The running stacks still carried the learning ticks (shadow
    //    proof, the forward labels, the exit regret: dispatchLearningTicks8020 2.6 %, the label clock's thread 2.4 s of CPU a
    //    minute, 14:57 report 11 s and ~28 MB a labeler tick), the chart library's download and live learner
    //    (ChartLibraryBuilder7950 1.5 %) and the two advisors (SelfHealingAdvisor 1.5 %, AutoPipelineAdvisor6462 0.9 %).
    //    In LIVE they now hold at the same pressure as the shadow books. Work that follows prices along a path (the labels,
    //    the shadow proof, the exit regret) is held at most 30 s at a time (PATH_GAP_MS_9453), so a path is never sampled
    //    coarser than 30 s; the rest runs on the 9269 gaps (every tick at NORMAL, once per six periods at SOFT, once per
    //    5 min at HARD). Paper is unchanged. Nothing is cleared: a held tick's work waits for the next run.
    internal const val PATH_GAP_MS_9453 = 30_000L

    /** Pure: the least gap for a job that follows prices along a path: the 9269 gap, but never more than 30 s (or its period). */
    internal fun pathGapMs9453(pressure: String, baseMs: Long): Long = minOf(gapMs9269(pressure, baseMs), maxOf(baseMs, PATH_GAP_MS_9453))

    @Volatile internal var liveForTest9453: Boolean? = null
    private fun live9453(): Boolean = liveForTest9453 ?: try { RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }

    /** May the [path] job (own period [baseMs]) run now on the path gap? Counts the run or the hold. */
    fun mayRunPath9453(job: String, baseMs: Long, nowMs: Long = System.currentTimeMillis(), pressure: String = pressure9269()): Boolean {
        val last = lastRun[job] ?: 0L
        val ok = nowMs - last >= pathGapMs9453(pressure, baseMs)
        if (ok) lastRun[job] = nowMs
        (if (ok) ran else held).computeIfAbsent(job) { AtomicLong(0L) }.incrementAndGet()
        return ok
    }

    /**
     * V5.0.9453 — does trading come first for the learning [job] right now? In LIVE, true while the heap is short (the 9269
     * gaps; [path] work at most 30 s apart); always false in PAPER (the paper books are the paper trader's own work).
     */
    fun holds9453(job: String, baseMs: Long, path: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!live9453()) return false
        return !(if (path) mayRunPath9453(job, baseMs, nowMs) else mayRun9269(job, baseMs, nowMs))
    }

    internal fun resetForTest9453() { lastRun.clear(); ran.clear(); held.clear(); liveForTest9453 = null }

    fun statusLine9269(): String = "liveFirst9269[pressure=${pressure9269()} " +
        (ran.keys + held.keys).toSortedSet().joinToString(" ") { "$it{ran=${ran[it]?.get() ?: 0} held=${held[it]?.get() ?: 0}}" } +
        " rule=pressure includes the last 15 s or longer of blocking GC. Work that decides no live trade runs every tick at NORMAL pressure, at most once per six periods at SOFT, once per " +
        "5 min at HARD; paper mode's own books are not held. 9453 trading first: the learning ticks, the label clock, the chart library and the advisors hold too in LIVE; " +
        "path work (labels, shadow proof, exit regret) at most 30 s apart]"
}
