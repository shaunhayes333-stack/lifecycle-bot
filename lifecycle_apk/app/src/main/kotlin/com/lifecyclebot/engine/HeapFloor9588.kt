package com.lifecyclebot.engine

/**
 * V5.0.9588 — HEAP PRESSURE IS JUDGED ON WHAT SURVIVES A COLLECTION, NOT ON GARBAGE WAITING FOR ONE.
 *
 * Owner, 17 Dec: "now fix the memory churn". 17 Dec 02:43 report (5.0.9582, 646 s up): 59,379 MB allocated and 58,971 MB
 * freed, 700 collections; MemoryGuard7977 read "heap=432/512MB (84%)" with censusMb=103 and unattributedMb=329, and the
 * heap log's own floor was 38 MB ("lowest heap used in the 37 samples"). The guard takes ONE reading of used heap every
 * 15 s, so at more than one collection a second it mostly reads garbage that the next collection frees. On that reading
 * it ran 5 soft and 4 hard trims (each hard trim a System.gc(), tapesFreed=760, pressurePruned=385) and published
 * SOFT / HARD pressure, on which the fast lane gives 6 of its 25 event slots (heapHeld9350=1867 held runs in that capture)
 * while heard -> decision was p50 189 s.
 *
 * Used heap is sampled once a second (two longs read, nothing allocated) and the guard judges the LOWEST of the last
 * [WINDOW_9588] samples: the level right after a collection. A heap that is really full reads high on every sample, so
 * its floor is high too and the guard acts exactly as before. An instantaneous reading at or over [INSTANT_FRAC_9588] of
 * the limit is taken as it is, and a failed allocation still runs MemoryGuard7977.emergencyTrim8305. This changes what
 * the guard believes, not how much the app allocates.
 */
object HeapFloor9588 {
    private const val WINDOW_9588 = 20
    private const val MIN_SAMPLES_9588 = 5
    private const val INSTANT_FRAC_9588 = 0.97
    private const val PERIOD_MS_9588 = 1_000L

    private val ring = LongArray(WINDOW_9588)
    @Volatile private var n = 0
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)
    private val judgedOnFloor = java.util.concurrent.atomic.AtomicLong(0L)
    private val judgedOnInstant = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var lastFloorMb = -1L

    /**
     * Pure: the used-heap figure the guard judges. [instant] when fewer than [MIN_SAMPLES_9588] samples exist or it is at or
     * over [INSTANT_FRAC_9588] of [max]; else the lowest of the first [count] entries of [samples], never above [instant].
     */
    fun judged9588(instant: Long, samples: LongArray, count: Int, max: Long): Long {
        val c = minOf(count, samples.size)
        if (c < MIN_SAMPLES_9588 || max <= 0L || instant >= (max * INSTANT_FRAC_9588).toLong()) return instant
        var lo = instant
        for (i in 0 until c) { val s = samples[i]; if (s in 1L until lo) lo = s }
        return lo
    }

    fun start9588() {
        if (!started.compareAndSet(false, true)) return
        Thread({
            val rt = Runtime.getRuntime()
            while (true) {
                try {
                    Thread.sleep(PERIOD_MS_9588)
                    val i = n
                    ring[i % WINDOW_9588] = rt.totalMemory() - rt.freeMemory()
                    n = i + 1
                } catch (_: InterruptedException) { return@Thread } catch (_: Throwable) {}
            }
        }, "heap-floor-9588").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** MemoryGuard7977.tick: the used heap to judge pressure and trims on. */
    fun judgedUsed9588(instant: Long, max: Long): Long {
        val j = judged9588(instant, ring, n, max)
        (if (j < instant) judgedOnFloor else judgedOnInstant).incrementAndGet()
        lastFloorMb = j / (1 shl 20)
        return j
    }

    fun line9588(): String = "heapFloor9588[judgedMb=$lastFloorMb onFloor=${judgedOnFloor.get()} onInstant=${judgedOnInstant.get()} samples=${minOf(n, WINDOW_9588)}]"
}
