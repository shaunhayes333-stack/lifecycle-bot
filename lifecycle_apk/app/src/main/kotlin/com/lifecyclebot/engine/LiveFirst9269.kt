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

    internal fun pressureNow9269(): String = pressure9269()

    private fun pressure9269(): String {
        val heap = try { MemoryGuard7977.pressure8144().name } catch (_: Throwable) { "NORMAL" }
        val gc = gcPressure.read(System.nanoTime() / 1_000_000L) {
            try { android.os.Debug.getRuntimeStat("art.gc.blocking-gc-time")?.toLongOrNull() ?: -1L }
            catch (_: Throwable) { -1L }
        }
        return when {
            heap == "CRITICAL" || heap == "HARD" -> heap
            gc == "HARD" || heap == "NORMAL" -> gc
            else -> heap
        }
    }

    /** May the non-trading [job] (own period [baseMs]) run now? Counts the run or the hold. */
    fun mayRun9269(job: String, baseMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = lastRun[job] ?: 0L
        val ok = nowMs - last >= gapMs9269(pressure9269(), baseMs)
        if (ok) lastRun[job] = nowMs
        (if (ok) ran else held).computeIfAbsent(job) { AtomicLong(0L) }.incrementAndGet()
        return ok
    }

    fun statusLine9269(): String = "liveFirst9269[pressure=${pressure9269()} " +
        (ran.keys + held.keys).toSortedSet().joinToString(" ") { "$it{ran=${ran[it]?.get() ?: 0} held=${held[it]?.get() ?: 0}}" } +
        " rule=pressure includes the last 15 s or longer of blocking GC. Work that decides no live trade runs every tick at NORMAL pressure, at most once per six periods at SOFT, once per " +
        "5 min at HARD; paper mode's own books are not held]"
}
