package com.lifecyclebot.engine

/**
 * V5.0.9979 (R629) §THE_REPORT_NEVER_COMPETES_WITH_THE_BOT — owner, 1 Jan 2027 (Brisbane): "definitely chokes out still. the
 * report generation kills the bot completely move it to rust".
 *
 * The full report (PipelineHealthCollector.dumpText: 86 sections from about as many producers, 1.9 MB on 5.0.9973) was built
 * at the priority of whichever thread asked for it: the Copy worker inherits the screen's priority, and the unified report
 * ran on the shared IO pool, both level with the trading loops, while every section allocates its own text. Its builder
 * buffer also started at 16 K and doubled its way to 1.9 M characters, copying itself about seven times.
 *
 *  - [begin] puts the building thread at background priority for the build ([end] gives its own priority back), so the
 *    trading, entry and exit threads always run first;
 *  - [capacity] sizes the buffer to the last report plus a tenth, so it is allocated once;
 *  - while it builds, a sampler notes the buffer's length every [SAMPLE_MS] ms; [end] gives each section the time spent
 *    while its text was being written, so [line] (printed under the report's first lines, from the previous build) names the
 *    sections that cost the time: the next ones to keep as rows in Rust and stream instead of rebuilding.
 *
 * Text and every field in it are unchanged; this measures and schedules only.
 */
object ReportBuild9979 {
    private const val SAMPLE_MS = 20L
    private const val MAX_SAMPLES = 8192
    @Volatile private var lastChars = 0
    @Volatile private var lastLine = "reportBuild9979[none yet this run]"
    private val builds = java.util.concurrent.atomic.AtomicLong()

    private class Build(val sb: StringBuilder, val tid: Int, val priorPriority: Int, val startNs: Long, val bytes0: Long, val epoch0: Long) {
        val atNs = LongArray(MAX_SAMPLES); val len = IntArray(MAX_SAMPLES)
        @Volatile var n = 0
        @Volatile var running = true
    }
    private val current = ThreadLocal<Build?>()

    /** The buffer size for the next build: the last report's length plus a tenth, at least 64 K characters. */
    fun capacity(): Int = maxOf(64 * 1024, lastChars + lastChars / 10)

    /** The building thread drops to background priority; a sampler notes [sb]'s length every [SAMPLE_MS] ms. */
    fun begin(sb: StringBuilder) {
        val tid = android.os.Process.myTid()
        val prior = try { android.os.Process.getThreadPriority(tid) } catch (_: Throwable) { Int.MIN_VALUE }
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) } catch (_: Throwable) {}
        val e0 = AllocMeter9261.epoch9366()
        val b = Build(sb, tid, prior, System.nanoTime(), if (e0 >= 0L) AllocMeter9261.threadBytes9261() else -1L, e0)
        current.set(b)
        try {
            Thread({
                while (b.running && b.n < MAX_SAMPLES) {   // a build that never ends stops its sampler after MAX_SAMPLES
                    val i = b.n
                    if (i < MAX_SAMPLES) { b.atNs[i] = System.nanoTime(); b.len[i] = b.sb.length; b.n = i + 1 }
                    try { Thread.sleep(SAMPLE_MS) } catch (_: InterruptedException) { return@Thread }
                }
            }, "report-build-9979").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        } catch (_: Throwable) {}
    }

    /** The report text; the build's own measures kept for the next report; the thread's priority given back. */
    fun end(sb: StringBuilder): String {
        val b = current.get()
        current.set(null)
        val text = sb.toString()
        if (b != null && b.sb === sb) {
            b.running = false
            val ms = (System.nanoTime() - b.startNs) / 1_000_000L
            val e1 = AllocMeter9261.epoch9366()
            val alloc = if (b.bytes0 >= 0L && e1 == b.epoch0 && e1 >= 0L) AllocMeter9261.wrapDelta9366(b.bytes0, AllocMeter9261.threadBytes9261()) else -1L
            lastLine = line9979(text, b.atNs, b.len, b.n, b.startNs, System.nanoTime(), ms, alloc, builds.incrementAndGet())
            if (b.priorPriority != Int.MIN_VALUE) try { android.os.Process.setThreadPriority(b.priorPriority) } catch (_: Throwable) {}
        }
        lastChars = text.length
        return text
    }

    /** The previous build's measures, one line. */
    fun line(): String = lastLine

    /**
     * Pure: each section's share of the build. The time between two samples belongs to the section whose header ("=====")
     * precedes the length at the later sample (the text then being written); [endNs] closes the last interval.
     */
    internal fun line9979(text: String, atNs: LongArray, len: IntArray, n: Int, startNs: Long, endNs: Long, ms: Long, allocBytes: Long, build: Long): String {
        val heads = ArrayList<Int>(); val names = ArrayList<String>()
        var at = text.indexOf("=====")
        while (at >= 0) {
            val lineEnd = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            heads.add(at); names.add(text.substring(at, lineEnd).trim('=', ' ').take(48))
            at = text.indexOf("\n=====", lineEnd).let { if (it < 0) -1 else it + 1 }
        }
        val spent = LongArray(heads.size + 1)
        var prevNs = startNs
        fun owner(pos: Int): Int { var lo = 0; var hi = heads.size - 1; var r = -1
            while (lo <= hi) { val mid = (lo + hi) ushr 1; if (heads[mid] <= pos) { r = mid; lo = mid + 1 } else hi = mid - 1 }
            return r + 1 }
        for (i in 0 until n) { spent[owner(maxOf(0, len[i] - 1))] += atNs[i] - prevNs; prevNs = atNs[i] }
        spent[owner(text.length - 1)] += maxOf(0L, endNs - prevNs)
        val top = spent.indices.filter { spent[it] > 0L }.sortedByDescending { spent[it] }.take(8)
            .joinToString(" · ") { i -> (if (i == 0) "head" else names[i - 1]) + "=" + spent[i] / 1_000_000L + "ms" }
        return "reportBuild9979[build=$build ms=$ms chars=${text.length} sections=${heads.size} allocMB=${if (allocBytes >= 0L) allocBytes / 1_048_576L else "-"} " +
            "priority=BACKGROUND slowest{$top}]"
    }
}
