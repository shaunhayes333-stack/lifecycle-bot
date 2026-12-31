package com.lifecyclebot.engine.truth

import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9385 §ONE_READ_OF_THE_RESEARCH_FILES — owner, 10 Dec 22:10: "fix all 3 now. properly. not some weak ass patch".
 *
 * The 21:59 report (build 9378, up 25.6 min): heard -> first decision p50 93.6 s (prints 529 s), threads blocked on garbage
 * collection 66-77 % of the wall clock, 3.5 GB allocated a minute. jobCost8813 named the startup loads: four pockets each
 * streamed the shipped research seed and the device's research file on their own and parsed every matching row into its own
 * JSONObject — agreementLoad9367 own 2,074 MB, basePocketLoad9367 885 MB, lanePocketLoad9367 318 MB, filterLedgerLoad9367
 * (8.5 GB process-wide while lanePocket ran) — after every restart, while the lanes were trying to decide the newest coins.
 *
 * Now one scan reads the seed and the file once for every pocket that is not yet loaded: each line is offered to each
 * consumer's own cheap text test, parsed at most once (shared, read-only) when any consumer wants it, and handed to each
 * consumer's own row reader — the same rows, in the same order (seed first, then the device's file), that each pocket read
 * before. A pocket that asks while a scan runs is served by the next pass. A scan deferred by the batch turn (JobCost8813)
 * leaves every consumer unloaded and is asked again by the next request, as each load was before.
 */
object ResearchScan9385 {
    /** One pocket's part in the scan. [wants] = not loaded yet; [line] = its row reader; [done] = the scan finished (true) or was deferred. */
    class Consumer(
        val name: String,
        val seed: Boolean,
        val wants: () -> Boolean,
        val line: (String, () -> JSONObject?, Boolean) -> Unit,
        val done: (Boolean) -> Unit,
        /** Runs on the scan thread after the seed and before the device's file (the lane pocket's retained grades). */
        val beforeFile: ((java.io.File) -> Unit)? = null,
        /** Runs on the scan thread when a pass that serves this consumer starts. */
        val start: (() -> Unit)? = null,
    )

    private val consumers = java.util.concurrent.CopyOnWriteArrayList<Consumer>()
    private val running = AtomicBoolean(false)
    @Volatile private var again = false
    private val passes = AtomicLong(); private val linesRead = AtomicLong(); private val parsed = AtomicLong(); private val deferred = AtomicLong()
    @Volatile private var lastServed = "-"

    private val io: java.util.concurrent.ExecutorService = com.lifecyclebot.util.AppDispatchers.lowPriorityResearch

    /** A pocket registers once (idempotent by name). */
    fun register9385(c: Consumer) { if (consumers.none { it.name == c.name }) consumers.add(c) }

    /** A pocket that is not loaded asks for a scan; one runs at a time, a request during it runs one more pass after. */
    fun request9385() {
        if (!running.compareAndSet(false, true)) { again = true; return }
        try { io.execute { runPasses() } } catch (_: Throwable) { running.set(false) }
    }

    // ── V5.0.9449 §EVERY_POCKET_JOINS_THE_FIRST_READ — owner 12 Dec 14:58 "bro fix it wtf" (14:57 report, 5.0.9448, 26 min up):
    //    researchScan9385[passes=1 linesRead=349,932 parsedOnce=349,931 consumers=lane,base(waiting),agreement(waiting),
    //    filterLedger(waiting) lastServed=lane] — the lane pocket asked at start and its pass ran alone (3,870 MB of its own
    //    thread's allocation, 83 s); the other three pockets ask lazily, on their first use, so they missed that pass and
    //    queued a second whole read of the same 350k lines behind the batch turn (batchTurns9033 turnWaitS=1,688). 26 min in,
    //    basePocket8904 loaded=false, research8929{loading}: three pockets the decision reads still empty, and a second
    //    multi-GB read still to come into a heap already blocking on collection 65-87 % of the time.
    //    Now the first run asks every pocket to register before its first pass (each pocket's own load trigger, on this
    //    scan's thread), so one read serves all four: the lines each pocket filed before, in the same order (seed first, then
    //    the device's file), with the parse each line already gets for the lane pocket shared read-only by the others. A
    //    request that lands after a run's last check and before its flag falls (it set `again` with nobody left to read it)
    //    now starts the next run instead of being lost. Nothing a pocket files changes; only the number of reads does.
    private val joined9449 = AtomicBoolean(false)
    private val recovered9449 = AtomicLong()
    @Volatile internal var joinersForTest9449: List<() -> Unit>? = null

    /** Each research pocket's own load trigger (each registers its consumer and asks; asked from inside a run it only registers). */
    private fun joinAll9449() {
        joinersForTest9449?.let { js -> js.forEach { j -> try { j() } catch (_: Throwable) {} }; return }
        // V5.0.9955 (R955): the lane, base and agreement pockets no longer load (pooled records; 215,791 rows and 1.44 GB of
        //    this thread's allocation at every start on 5.0.9951); the filter ledger is the one reader left
        try { FilterLedger9078.join9449() } catch (_: Throwable) {}
    }

    private fun runPasses() {
        try {
            if (joined9449.compareAndSet(false, true)) joinAll9449()   // V5.0.9449 — before the first pass: one read for every pocket
            do { again = false; pass() } while (again && consumers.any { it.wants() })
        } finally { running.set(false) }
        // V5.0.9449 — a request that came after the loop's last check was left in `again` with no run to read it
        if (rerun9449(again, consumers.any { it.wants() })) { recovered9449.incrementAndGet(); request9385() }
    }

    /** Pure (V5.0.9449): a request left in `again` after the run's loop ended starts the next run while a pocket still waits. */
    internal fun rerun9449(again: Boolean, anyWaiting: Boolean): Boolean = again && anyWaiting

    /** Pure-ish: offer one [l] to [cs] with a parse shared by all of them (at most once). */
    internal fun offer9385(l: String, cs: List<Consumer>, seed: Boolean) {
        if ((linesRead.get() and 31L) == 0L) com.lifecyclebot.engine.JobCost8813.cooperate9043()
        var tried = false
        var o: JSONObject? = null
        val get = { if (!tried) { tried = true; o = try { ResearchRow9729.of(l).also { parsed.incrementAndGet() } } catch (_: Throwable) { null } }; o }
        for (c in cs) if (!seed || c.seed) try { c.line(l, get, seed) } catch (_: Throwable) {}
    }

    private fun pass() {
        val cs = consumers.filter { it.wants() }
        if (cs.isEmpty()) return
        try {
            com.lifecyclebot.engine.JobCost8813.measureBackground8817("researchScan9385") {
                for (c in cs) try { c.start?.invoke() } catch (_: Throwable) {}
                if (cs.any { it.seed }) ResearchRows8877.forEachSeedLine8990 { l -> linesRead.incrementAndGet(); offer9385(l, cs, true) }
                ResearchRows8877.file8877()?.takeIf { it.isFile }?.also { f ->
                    // V5.0.9955 — the one-time import of retained coin grades rode the lane pocket's hook; the scan runs it itself
                    try { CoinGrades9286.importRetained(f) } catch (_: Throwable) {}
                    for (c in cs) try { c.beforeFile?.invoke(f) } catch (_: Throwable) {}
                }?.useLines { lines ->
                    lines.forEach { l -> if (l.isNotBlank()) { linesRead.incrementAndGet(); offer9385(l, cs, false) } }
                }
            }
            if (Thread.currentThread().isInterrupted) throw InterruptedException("research scan cancelled")
            passes.incrementAndGet()
            lastServed = cs.joinToString(",") { it.name }
            for (c in cs) try { c.done(true) } catch (_: Throwable) {}
        } catch (_: com.lifecyclebot.engine.JobCost8813.BatchDeferred9043) {
            deferred.incrementAndGet()
            for (c in cs) try { c.done(false) } catch (_: Throwable) {}
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            for (c in cs) try { c.done(false) } catch (_: Throwable) {}
        } catch (_: Throwable) {
            for (c in cs) try { c.done(false) } catch (_: Throwable) {}
        }
    }

    fun statusLine9385(): String = "researchScan9385[passes=${passes.get()} deferred=${deferred.get()} linesRead=${linesRead.get()} " +
        "parsedOnce=${parsed.get()} consumers=${consumers.joinToString(",") { it.name + (if (it.wants()) "(waiting)" else "") }} lastServed=$lastServed " +
        "joinedAtFirstRead9449=${joined9449.get()} lostRequestsRecovered9449=${recovered9449.get()} " +
        "rule=one read of the research seed and file serves every pocket not yet loaded; each line is parsed at most once and offered " +
        "to each pocket's own test and reader, seed first then the device's file]"

    internal fun resetForTest9385() { consumers.clear(); running.set(false); again = false; joined9449.set(false); recovered9449.set(0L); joinersForTest9449 = null }

    /** Test seam (V5.0.9449): run what a request's worker runs, on the caller's thread. */
    internal fun runPassesForTest9449() { running.set(true); runPasses() }
}
