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

    private val io: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "research-scan-9385").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }

    /** A pocket registers once (idempotent by name). */
    fun register9385(c: Consumer) { if (consumers.none { it.name == c.name }) consumers.add(c) }

    /** A pocket that is not loaded asks for a scan; one runs at a time, a request during it runs one more pass after. */
    fun request9385() {
        if (!running.compareAndSet(false, true)) { again = true; return }
        try { io.execute { runPasses() } } catch (_: Throwable) { running.set(false) }
    }

    private fun runPasses() {
        try {
            do { again = false; pass() } while (again && consumers.any { it.wants() })
        } finally { running.set(false) }
    }

    /** Pure-ish: offer one [l] to [cs] with a parse shared by all of them (at most once). */
    internal fun offer9385(l: String, cs: List<Consumer>, seed: Boolean) {
        var tried = false
        var o: JSONObject? = null
        val get = { if (!tried) { tried = true; o = try { JSONObject(l).also { parsed.incrementAndGet() } } catch (_: Throwable) { null } }; o }
        for (c in cs) if (!seed || c.seed) try { c.line(l, get, seed) } catch (_: Throwable) {}
    }

    private fun pass() {
        val cs = consumers.filter { it.wants() }
        if (cs.isEmpty()) return
        try {
            com.lifecyclebot.engine.JobCost8813.measureBackground8817("researchScan9385") {
                for (c in cs) try { c.start?.invoke() } catch (_: Throwable) {}
                if (cs.any { it.seed }) ResearchRows8877.forEachSeedLine8990 { l -> linesRead.incrementAndGet(); offer9385(l, cs, true) }
                ResearchRows8877.file8877()?.takeIf { it.isFile }?.also { f -> for (c in cs) try { c.beforeFile?.invoke(f) } catch (_: Throwable) {} }?.useLines { lines ->
                    lines.forEach { l -> if (l.isNotBlank()) { linesRead.incrementAndGet(); offer9385(l, cs, false) } }
                }
            }
            passes.incrementAndGet()
            lastServed = cs.joinToString(",") { it.name }
            for (c in cs) try { c.done(true) } catch (_: Throwable) {}
        } catch (_: com.lifecyclebot.engine.JobCost8813.BatchDeferred9043) {
            deferred.incrementAndGet()
            for (c in cs) try { c.done(false) } catch (_: Throwable) {}
        } catch (_: Throwable) {
            for (c in cs) try { c.done(true) } catch (_: Throwable) {}
        }
    }

    fun statusLine9385(): String = "researchScan9385[passes=${passes.get()} deferred=${deferred.get()} linesRead=${linesRead.get()} " +
        "parsedOnce=${parsed.get()} consumers=${consumers.joinToString(",") { it.name + (if (it.wants()) "(waiting)" else "") }} lastServed=$lastServed " +
        "rule=one read of the research seed and file serves every pocket not yet loaded; each line is parsed at most once and offered " +
        "to each pocket's own test and reader, seed first then the device's file]"

    internal fun resetForTest9385() { consumers.clear(); running.set(false); again = false }
}
