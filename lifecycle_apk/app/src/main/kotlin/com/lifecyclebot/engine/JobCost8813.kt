package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8813 §WHAT_EACH_JOB_COSTS — 5.0.8809 on the device: an OutOfMemoryError after 2.5 hours, then 1.4 GB/min allocated
 * against a 512 MB heap, ~25 s of GC every two minutes, 330 MB the store census cannot name, a 4.9 s bot cycle and only 22 %
 * of forward labels priced. The heap log already shows WHICH THREADS burn CPU (tree-ranker 18 s/min, cortex-capture 18,
 * cortex-persist 14, AATE-Entry 22); it cannot show what one run of a heavy job costs, so each fix so far was aimed by
 * inference. This measures the bot's heavy batch jobs where they run:
 *  - wall time and the job thread's own CPU (Debug.threadCpuTimeNanos);
 *  - bytes the PROCESS allocated while the job ran (ART's art.gc.bytes-allocated before and after). Other threads allocate
 *    meanwhile, so this is an upper bound for one run; a job whose figure stays near the process rate x its wall time is
 *    not the allocator, one far above it is.
 * The report line lists jobs by total allocation, with runs, the last run and the largest run.
 */
object JobCost8813 {
    private const val MB = 1024.0 * 1024.0

    private class Acc {
        var runs = 0L; var wallMs = 0L; var cpuMs = 0L; var allocMb = 0.0
        var lastWallMs = 0L; var lastCpuMs = 0L; var lastAllocMb = 0.0; var maxAllocMb = 0.0; var maxWallMs = 0L
        var failed = 0L
        var ownMb = 0.0; var ownRuns = 0L; var ownMaxMb = 0.0   // V5.0.9366 — its own thread's bytes, on the runs metered
    }

    private val jobs = ConcurrentHashMap<String, Acc>()

    private fun allocBytes(): Long = try { android.os.Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull() ?: -1L } catch (_: Throwable) { -1L }
    private fun threadCpuNs(): Long = try { android.os.Debug.threadCpuTimeNanos() } catch (_: Throwable) { -1L }

    /** Pure: the delta of two counter readings, or -1 when either is unknown (a stubbed or missing runtime stat). */
    fun delta8813(before: Long, after: Long): Long = if (before >= 0L && after >= before) after - before else -1L

    /** Records one finished run of [name]. Pure apart from the shared table; [allocBytes] / [cpuNs] are -1 when unknown. */
    fun record8813(name: String, wallMs: Long, cpuNs: Long, allocBytes: Long, ok: Boolean = true) {
        val a = jobs.computeIfAbsent(name) { Acc() }
        synchronized(a) {
            a.runs++; a.wallMs += wallMs; a.lastWallMs = wallMs
            if (wallMs > a.maxWallMs) a.maxWallMs = wallMs
            if (cpuNs >= 0L) { val ms = cpuNs / 1_000_000; a.cpuMs += ms; a.lastCpuMs = ms }
            if (allocBytes >= 0L) {
                val mb = allocBytes / MB
                a.allocMb += mb; a.lastAllocMb = mb
                if (mb > a.maxAllocMb) a.maxAllocMb = mb
            }
            if (!ok) a.failed++
        }
    }

    /** V5.0.9366 — [bytes] [name]'s own thread allocated in one metered run (-1: not metered). Pure apart from the shared table. */
    fun recordOwn9366(name: String, bytes: Long) {
        if (bytes < 0L) return
        val a = jobs.computeIfAbsent(name) { Acc() }
        synchronized(a) { val mb = bytes / MB; a.ownMb += mb; a.ownRuns++; if (mb > a.ownMaxMb) a.ownMaxMb = mb }
    }

    /** Runs [block] as one measured run of [name]; a throw is recorded as a failed run and rethrown. */
    inline fun <T> measure8813(name: String, block: () -> T): T {
        val t0 = System.nanoTime(); val c0 = cpuNow8813(); val a0 = allocNow8813()
        val own9366: AllocMeter9261.Own9366? = AllocMeter9261.ownBegin9366(name)   // V5.0.9366 — its own thread's bytes (null: not metered this run)
        var ok = false
        try {
            val r = block()
            ok = true
            return r
        } finally {
            record8813(name, (System.nanoTime() - t0) / 1_000_000, delta8813(c0, cpuNow8813()), delta8813(a0, allocNow8813()), ok)
            recordOwn9366(name, AllocMeter9261.ownEnd9366(own9366))
        }
    }

    // ── V5.0.8817 §BATCH_JOBS_YIELD_TO_THE_SCREEN ──
    // CI runtime acceptance on 5.0.8813 and 5.0.8816: SplashActivity ANR, the main thread RUNNABLE in an ordinary draw with
    // 47 s of its schedstat spent waiting for a CPU (utm 10 s) while the startup dataset replays (pocket ledger, paying cell,
    // managed bands, tree parse / train, edge replay — 1-5 GB and 8-24 s of CPU each, measured by this meter) ran at the
    // default priority beside it. A batch replay is not time-critical; the screen and the trading loop are. Each runs at
    // Android's background priority for its duration and the thread's own priority is restored after.

    /** [measure8813] at Android's background thread priority for the job's duration (the previous priority restored). */
    inline fun <T> measureBackground8817(name: String, block: () -> T): T {
        val turn9033 = heavyEnter9033(name, waitsForHeadroom = true)   // V5.0.9033 — one batch job at a time, and not into a full heap
        try {
            val before = lowerPriority8817()
            try { return measure8813(name, block) } finally { restorePriority8817(before) }
        } finally { heavyExit9033(turn9033) }
    }

    // ── V5.0.9033 §THE_BATCH_JOBS_TAKE_TURNS — the 26 Nov 23:38 report (5.0.9031, 76 min up): heap 509/512 MB, the collector
    //    blocking for 3,643 s of 4,578 s, the bot cycle 16.7 s, 21 of 40 launch fires never judged and no buy landed. This
    //    meter's own rows: datasetSeed 532 s of wall for 27 s of its own CPU, treeParse 856 s / 24 s, treeTrain 750 s / 31 s,
    //    strategyLab 970 s / 28 s (failed, twice), authorityTable8887 265 s / 10 s. Their allocation rows sum to 71 of the
    //    109 GB the process allocated, but that column is an upper bound (everything the process allocated while the job
    //    ran) and these jobs ran over one another, so the rows count each other. What is measured: five jobs that need
    //    10 to 31 s of CPU each held their parsed rows (the dataset file is 108 MB, the research file 77 MB) for 4 to 16
    //    minutes, overlapping, in a 512 MB heap the trading loop shares. On the run before they took 7 to 29 s each.
    //    Nothing ordered them: each has its own thread and started when its own clock said so.
    //    Now the five jobs measured there ([GATED_9033]) take turns: one runs, the next waits ([heavyEnter9033]). A job
    //    nothing waits for (measureBackground8817) first waits, before it asks for its turn, while memory pressure is HARD
    //    or CRITICAL, up to [HEADROOM_WAIT_MAX_MS_9033]; a job the decision waits for (measureYielding8866: the tree's
    //    refit) takes its turn but does not wait for headroom, and waits for the turn at most [YIELDING_TURN_WAIT_MS_9033].
    //    V5.0.9043: no wait is unbounded; timeout defers the job instead of running it outside the exclusive turn. Not gated: the Cortex
    //    snapshot and close commit (durability), and the edge model's replay and conviction seed (they run inside the
    //    model's load lock, which every reader of the model waits on; neither ran in that report). A job started inside
    //    another on the same thread is part of that job's turn. ──
    internal val GATED_9033 = setOf("datasetSeed", "treeParse", "treeTrain", "strategyLab", "authorityTable8887", "launchReplay",   // launchReplay: V5.0.9035
        "catchHead9069",   // V5.0.9069 — the catch head reads the research file (~190 MB) and fits four tree models
        // V5.0.9371 — the four startup scans of the research file, measured by their own threads on 5.0.9370 (19:23 report, 6 min
        // up, heap 505/512 MB CRITICAL, GC blocking 83 %): filterLedgerLoad 3,565 MB, agreementLoad 1,972 MB, basePocketLoad
        // 839 MB, lanePocketLoad 27 MB, all at once beside the trading loop. They take the batch turn like the other scans.
        "filterLedgerLoad9367", "agreementLoad9367", "basePocketLoad9367", "lanePocketLoad9367",
        // V5.0.9385 — the four are one shared read now (ResearchScan9385); the old names stay for a build that still runs them
        "researchScan9385")
    internal const val TURN_WAIT_MAX_MS_9033 = 20L * 60_000L
    internal const val YIELDING_TURN_WAIT_MS_9033 = 3L * 60_000L
    internal const val HEADROOM_WAIT_MAX_MS_9033 = 10L * 60_000L
    internal const val HEADROOM_STEP_MS_9033 = 3_000L
    private val heavyTurn9033 = java.util.concurrent.Semaphore(1, true)
    private val heavyDepth9033 = ThreadLocal<Int>()
    private val turnWaits9033 = java.util.concurrent.atomic.AtomicLong(0L)
    private val turnWaitedMs9033 = java.util.concurrent.atomic.AtomicLong(0L)
    private val headroomWaitedMs9033 = java.util.concurrent.atomic.AtomicLong(0L)
    private val withoutTurn9033 = java.util.concurrent.atomic.AtomicLong(0L)
    private val deferredTurns9043 = java.util.concurrent.atomic.AtomicLong(0L)
    private val yielded9043 = java.util.concurrent.atomic.AtomicLong(0L)
    private val nextYield9043 = ThreadLocal<Long>()
    @Volatile internal var turnWaitForTest9043: Long? = null
    @Volatile internal var seedReadyForTest9043: (() -> Boolean)? = null

    /** A timed-out or interrupted batch never runs outside its memory/CPU permit. Its existing worker retries. */
    internal class BatchDeferred9043(name: String) : IllegalStateException("BATCH_TURN_DEFERRED_9043:$name")

    /** Bounded CPU slices without releasing the permit while the job still owns its parsed heap. */
    fun cooperate9043() {
        AllocMeter9261.ownSample9366()   // V5.0.9366 — a metered job's own bytes, slice by slice
        if ((heavyDepth9033.get() ?: 0) == 0) return
        if (Thread.currentThread().isInterrupted) throw InterruptedException("batch cancelled")
        val now = System.nanoTime()
        if (now < (nextYield9043.get() ?: 0L)) return
        val pressure = pressureName9033()
        val pause = pauseNanos9353(pressure, turnParkedMs9353.get() ?: 0L, turnDecisionInput9353.get() == true, heavyTurn9033.hasQueuedThreads())   // V5.0.9353
        val parkAt9353 = System.nanoTime()
        java.util.concurrent.locks.LockSupport.parkNanos(pause)
        if (Thread.currentThread().isInterrupted) throw InterruptedException("batch cancelled")
        yielded9043.incrementAndGet()
        if (pause >= SOFT_PARK_MS_9353 * 1_000_000L) {
            val ms = (System.nanoTime() - parkAt9353) / 1_000_000L
            turnParkedMs9353.set((turnParkedMs9353.get() ?: 0L) + ms)
            parkedMs9353.addAndGet(ms)
        }
        nextYield9043.set(System.nanoTime() + 8_000_000L)
    }

    // ── V5.0.9353 §A_BATCH_JOB_STOPS_ALLOCATING_WHILE_THE_COLLECTOR_BLOCKS_THE_TRADE — the 10 Dec 01:59 report (5.0.9349,
    //    LIVE, 626 s up): collector 517 s, blocking 298 s; 52.9 GB allocated; launchReplay alone ran once for 158 s and the
    //    process allocated 29.9 GB while it did; liveFirst9269 pressure=HARD, headroomWaitS=0, yielded9043=8260; a coin's pass
    //    through the pipeline p50 1.4 s, p90 20.9 s, max 72 s. A job takes its turn at NORMAL pressure and then makes the
    //    pressure itself; once inside, HARD slowed it by 32 ms in every 40 and SOFT by 1 ms in every 9. Now a research batch
    //    job that holds the turn parks [HARD_PARK_MS_9353] per slice at HARD / CRITICAL and [SOFT_PARK_MS_9353] at SOFT, so
    //    it stops allocating while the collector is blocking the trading threads, and resumes at full rate at NORMAL. At
    //    most [PARK_BUDGET_MS_9353] per turn, then the old slices (no wait is unbounded). A job the decision reads
    //    ([DECISION_INPUTS_9042]) keeps the old slices. Nothing is skipped: the same job runs to the same result. ──
    internal const val HARD_PARK_MS_9353 = 2_000L
    internal const val SOFT_PARK_MS_9353 = 100L
    internal const val PARK_BUDGET_MS_9353 = 5L * 60_000L
    private val parkedMs9353 = java.util.concurrent.atomic.AtomicLong(0L)
    private val turnParkedMs9353 = ThreadLocal<Long>()
    private val turnDecisionInput9353 = ThreadLocal<Boolean>()

    /** Pure (V5.0.9353): nanoseconds a batch job holding the turn pauses at [pressure], having parked [parkedMs] this turn. */
    fun pauseNanos9353(pressure: String, parkedMs: Long, decisionInput: Boolean, othersWaiting: Boolean = false): Long {
        val hard = pressure.equals("HARD", true) || pressure.equals("CRITICAL", true)
        // V5.0.9362 — a job parked under pressure still holds the one batch turn: with another job queued for it (the dataset
        //    seed the decision reads among them) it keeps the short slices, finishes and hands the turn on
        if (decisionInput || othersWaiting || parkedMs >= PARK_BUDGET_MS_9353) return if (hard) 32_000_000L else 1_000_000L
        return when {
            hard -> HARD_PARK_MS_9353 * 1_000_000L
            pressure.equals("SOFT", true) -> SOFT_PARK_MS_9353 * 1_000_000L
            else -> 1_000_000L
        }
    }

    /** Pure: does a job that waits for headroom keep waiting at this [pressure] after [waitedMs]? */
    fun headroomWaits9033(pressure: String, waitedMs: Long, waitsForHeadroom: Boolean): Boolean =
        waitsForHeadroom && waitedMs in 0L until HEADROOM_WAIT_MAX_MS_9033 && (pressure.equals("HARD", true) || pressure.equals("CRITICAL", true))

    /** Pure: how long [name] waits for its turn; 0 for a job that is not a gated batch job. */
    fun turnWaitMs9033(name: String, waitsForHeadroom: Boolean): Long =
        if (name !in GATED_9033) 0L else if (waitsForHeadroom) TURN_WAIT_MAX_MS_9033 else YIELDING_TURN_WAIT_MS_9033

    private val liveDeferred9437 = java.util.concurrent.atomic.AtomicLong(0L)
    /** Pure (V5.0.9437): a LIVE research batch job (one that waits for headroom) does not start under HARD / CRITICAL pressure. */
    fun deferUnderPressure9437(waitsForHeadroom: Boolean, live: Boolean, pressure: String): Boolean =
        waitsForHeadroom && live && (pressure.equals("HARD", true) || pressure.equals("CRITICAL", true))

    /** Test seam: the memory pressure this meter reads (null: the memory guard's own). */
    @Volatile internal var pressureForTest9033: String? = null
    private fun pressureName9033(): String = pressureForTest9033 ?: try { if (RuntimeModeAuthority.isPaper()) MemoryGuard7977.pressure8144().name else LiveFirst9269.pressureNow9269() } catch (_: Throwable) { "NORMAL" }

    /** Takes the batch turn for [name] (waiting as the rule above says). True when this call holds the turn and must release it. */
    /**
     * V5.0.9042 — jobs whose output the live decision reads, so they wait like the tree's refit (no headroom wait, the turn
     * for at most [YIELDING_TURN_WAIT_MS_9033]). The dataset seed fills the pocket ledger, the paying cells, the managed
     * bands, the agreement pocket and the analyst's bands: until it has run those return no evidence, and the young coins
     * the bot admits are admitted on that evidence. Under 9033 it could wait 10 min for headroom and 20 min for its turn
     * after every start, so for up to half an hour of each run that evidence was empty.
     */
    internal val DECISION_INPUTS_9042 = setOf("datasetSeed")

    /** Pure (V5.0.9042): does [name] wait for headroom? A job the decision reads never does. */
    fun waitsForHeadroom9042(name: String, waitsForHeadroom: Boolean): Boolean = waitsForHeadroom && name !in DECISION_INPUTS_9042

    @PublishedApi internal fun heavyEnter9033(name: String, waitsForHeadroom: Boolean): Boolean {
        val headroom9042 = waitsForHeadroom9042(name, waitsForHeadroom)   // V5.0.9042 — a job the decision reads does not wait for headroom
        val maxWait = turnWaitForTest9043 ?: turnWaitMs9033(name, headroom9042)
        if (name !in GATED_9033) return false
        val depth = heavyDepth9033.get() ?: 0
        if (depth > 0) { heavyDepth9033.set(depth + 1); return false }   // inside a job on this thread that already holds the turn
        // Decision evidence is restored/replayed before another batch allocates its training/research working set.
        // This is called only by the existing batch workers, never by the entry/exit evaluation path.
        if (name !in DECISION_INPUTS_9042) {
            val ready = seedReadyForTest9043?.invoke()
                ?: com.lifecyclebot.engine.truth.DatasetReplay8863.await8863()
            if (!ready) { deferredTurns9043.incrementAndGet(); throw BatchDeferred9043(name) }
        }
        // headroom first, and without the turn: a job asleep here holds nothing another job waits for
        var waited = 0L
        while (headroomWaits9033(pressureName9033(), waited, headroom9042)) {
            try { Thread.sleep(HEADROOM_STEP_MS_9033) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw e }
            waited += HEADROOM_STEP_MS_9033
        }
        if (waited > 0L) headroomWaitedMs9033.addAndGet(waited)
        // V5.0.9437 — owner, 11 Dec: "go ... reduce memory". 11 Dec 23:35 (5.0.9436, LIVE): GC blocking 548 s of ~1,340 s,
        //    heapHeld9350=3724; authorityTable8887 allocated 3,038 MB of its own, launchReplay 825 MB, catchHead9069 782 MB,
        //    each after its 10-minute headroom wait ran out with the heap still full. In LIVE a research batch job that still
        //    finds HARD / CRITICAL pressure after that wait is deferred (its worker retries) instead of run into the heap the
        //    trade is using. Paper is unchanged; a decision input (datasetSeed) never waits and is never deferred here.
        if (deferUnderPressure9437(headroom9042, try { RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }, pressureName9033())) {
            deferredTurns9043.incrementAndGet(); liveDeferred9437.incrementAndGet(); throw BatchDeferred9043(name)
        }
        val t0 = System.nanoTime()
        val got = try {
            if (heavyTurn9033.tryAcquire()) true
            else { turnWaits9033.incrementAndGet(); heavyTurn9033.tryAcquire(maxWait, java.util.concurrent.TimeUnit.MILLISECONDS) }
        } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw e }
        turnWaitedMs9033.addAndGet((System.nanoTime() - t0) / 1_000_000L)
        if (!got) { deferredTurns9043.incrementAndGet(); throw BatchDeferred9043(name) }
        // V5.0.9510 — the heap may have filled while this job waited behind another batch. The earlier
        // headroom check does not authorize starting into that newer LIVE pressure. No job has begun and
        // no thread-local ownership is installed yet: give the acquired turn back before the normal retry.
        if (deferUnderPressure9437(headroom9042, try { RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }, pressureName9033())) {
            heavyTurn9033.release()
            deferredTurns9043.incrementAndGet(); liveDeferred9437.incrementAndGet()
            throw BatchDeferred9043(name)
        }
        heavyDepth9033.set(1)
        nextYield9043.set(System.nanoTime() + 8_000_000L)
        turnParkedMs9353.set(0L); turnDecisionInput9353.set(name in DECISION_INPUTS_9042)   // V5.0.9353
        return true
    }

    /** Ends what [heavyEnter9033] began: releases the turn it took, or steps out of a job nested in one. */
    @PublishedApi internal fun heavyExit9033(heldTurn: Boolean) {
        if (heldTurn) { heavyDepth9033.remove(); nextYield9043.remove(); turnParkedMs9353.remove(); turnDecisionInput9353.remove(); heavyTurn9033.release(); return }
        val depth = heavyDepth9033.get() ?: 0
        if (depth > 1) heavyDepth9033.set(depth - 1)
    }

    fun turnsLine9033(): String = "batchTurns9033[waitedForTurn=${turnWaits9033.get()} turnWaitS=${turnWaitedMs9033.get() / 1000} headroomWaitS=${headroomWaitedMs9033.get() / 1000} " +
        "ranWithoutTurn=${withoutTurn9033.get()} deferred9043=${deferredTurns9043.get()} liveDeferred9437=${liveDeferred9437.get()} yielded9043=${yielded9043.get()} parkedForPressureS9353=${parkedMs9353.get() / 1000} " +
        "rule=decision seed first; batch jobs hold one exclusive turn, yield CPU in bounded slices and defer on timeout; " +
        "a research job first waits up to ${HEADROOM_WAIT_MAX_MS_9033 / 60_000} min for headroom; no wait is unbounded]"

    // ── V5.0.8866 §A_JOB_THE_DECISION_WAITS_FOR_YIELDS_WITHOUT_STARVING ──
    // Android puts a thread at nice >= 10 (THREAD_PRIORITY_BACKGROUND; Java priority below NORM) into the background CPU
    // group. 5.0.8864, the tree ranker's refit, run there: treeParse 12.5 s of CPU in 2,522 s of wall, treeTrain 11.7 s in
    // 1,533 s, and the forecast it feeds stayed flat (-10 %, nothing at zero or better) for the half hour after each start,
    // so live admitted nothing. A job the trading decision waits for runs at nice 5: below every default thread, and in
    // the process's own CPU group. Batch replays nothing waits for stay on [measureBackground8817].
    const val YIELDING_NICE_8866 = 5

    /** Pure: does Android schedule a thread at [nice] in the background CPU group? */
    fun backgroundGroup8866(nice: Int): Boolean = nice >= android.os.Process.THREAD_PRIORITY_BACKGROUND

    /** [measure8813] at nice [YIELDING_NICE_8866] for the job's duration (the previous priority restored). */
    inline fun <T> measureYielding8866(name: String, block: () -> T): T {
        val turn9033 = heavyEnter9033(name, waitsForHeadroom = false)   // V5.0.9033 — takes its turn; the decision waits for it, so no headroom wait
        try {
            val before = yieldingPriority8866()
            try { return measure8813(name, block) } finally { restorePriority8817(before) }
        } finally { heavyExit9033(turn9033) }
    }

    /** Sets the calling thread to [YIELDING_NICE_8866]; returns its previous priority (null when unknown). */
    @PublishedApi internal fun yieldingPriority8866(): Int? = try {
        val tid = android.os.Process.myTid()
        val was = android.os.Process.getThreadPriority(tid)
        if (was != YIELDING_NICE_8866) android.os.Process.setThreadPriority(tid, YIELDING_NICE_8866)
        yieldingRuns8866.incrementAndGet()
        was
    } catch (_: Throwable) { null }

    @PublishedApi internal val yieldingRuns8866 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Lowers the calling thread to THREAD_PRIORITY_BACKGROUND; returns its previous priority (null when unknown). */
    @PublishedApi internal fun lowerPriority8817(): Int? = try {
        val tid = android.os.Process.myTid()
        val was = android.os.Process.getThreadPriority(tid)
        if (was < android.os.Process.THREAD_PRIORITY_BACKGROUND) android.os.Process.setThreadPriority(tid, android.os.Process.THREAD_PRIORITY_BACKGROUND)
        backgroundRuns8817.incrementAndGet()
        was
    } catch (_: Throwable) { null }

    @PublishedApi internal fun restorePriority8817(was: Int?) {
        if (was == null) return
        try { android.os.Process.setThreadPriority(android.os.Process.myTid(), was) } catch (_: Throwable) {}
    }

    @PublishedApi internal val backgroundRuns8817 = java.util.concurrent.atomic.AtomicLong(0L)

    /** The calling thread's CPU time (ns), -1 when unknown. Public for [measure8813]'s inlined body. */
    @PublishedApi internal fun cpuNow8813(): Long = threadCpuNs()

    /** The process's bytes allocated so far, -1 when unknown. Public for [measure8813]'s inlined body. */
    @PublishedApi internal fun allocNow8813(): Long = allocBytes()

    fun statusLine8813(): String {
        val rows = jobs.entries.map { (k, a) -> synchronized(a) {
            Triple(k, a.allocMb, "$k:runs${a.runs}${if (a.failed > 0) " failed${a.failed}" else ""} allocMB=${"%.0f".format(a.allocMb)} " +
                "last=${"%.0f".format(a.lastAllocMb)}MB/${a.lastWallMs}ms/cpu${a.lastCpuMs}ms max=${"%.0f".format(a.maxAllocMb)}MB/${a.maxWallMs}ms " +
                "cpuTotal=${a.cpuMs / 1000}s" + ownCol9366(a.ownMb, a.ownRuns, a.ownMaxMb))
        } }.sortedByDescending { it.second }
        return "jobCost8813[backgroundRuns8817=${backgroundRuns8817.get()} yieldingRuns8866=${yieldingRuns8866.get()} " + (if (rows.isEmpty()) "no runs yet" else rows.joinToString(" | ") { it.third }) +
            " rule=per heavy job: process MB allocated while it ran (upper bound: other threads allocate too), wall ms, its own thread CPU; " +
            "own = MB its own thread allocated on the runs metered (9366: once per job per 30 min, exact)] " + turnsLine9033()
    }

    /** Pure (V5.0.9366): the own-thread column, blank until a run was metered. */
    internal fun ownCol9366(ownMb: Double, ownRuns: Long, ownMaxMb: Double): String =
        if (ownRuns <= 0L) "" else " own=${"%.0f".format(ownMb)}MB/runs$ownRuns max=${"%.0f".format(ownMaxMb)}MB"

    internal fun resetForTest8813() {
        jobs.clear(); turnWaitForTest9043 = null; seedReadyForTest9043 = null
        deferredTurns9043.set(0L); yielded9043.set(0L)
    }
}
