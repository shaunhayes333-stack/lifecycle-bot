package com.lifecyclebot.engine.truth

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9264 §EVERY_DECISION_CARRIES_ITS_REAL_PATH
 *
 * Owner, 5 Dec 00:51: "what does the data say? is it collecting the right data? is it improving?" The edge dataset the
 * learners train on (5.0.9263 export, 80,248 rows 1-5 Dec): 78,378 rows (97.7 %) labelled from sampled marks; the 1,870
 * "witnessed" rows are those whose mark a synchronous curve read confirmed — a runner-peak check, so they are mostly runners.
 * Sampled labels: admitted -9.91 % +- 0.41 vs refused -13.25 % +- 0.13 (every lane negative); witnessed: admitted +177.7 %
 * +- 16.5 (n340) vs refused +231.9 % +- 16.0 (n1,530) — refused coins outran admitted ones, as on the true paths (section
 * 361). The labels' recipe scores a ladder exit (stop 25, tiers +100 / +400 / +900 ...), not the exit the bot trades.
 *
 * The phone holds the real path of every pump.fun coin it heard (LaunchHour8628, every witnessed print, 48 h). Each dataset
 * row now also carries that path, measured from the decision: the managed net under the per-coin grade's exit
 * (EdgeTruth9248.managedNet9248: entry 5 s+ after, stop 15 %, trail 15 % from +25 %, 30 min, 3 % cost), the peak and the
 * low over 60 min, and the print count — or nothing where the phone has no print of the coin. Additive columns; the old
 * label is unchanged and nothing trains or trades on these yet: they are what any retune is checked against.
 */
object TruePathLabel9264 {
    private const val SPAN_MS_9264 = 60L * 60_000L
    private val written = AtomicLong(0L)
    private val noTape = AtomicLong(0L)

    /**
     * Pure: the columns for a decision at [atMs] on [prints] (time, SOL price), or "" when there is no fillable path.
     * V5.0.9266 — [tag] names the columns ("9264" inline on the dataset row, "9266" in the full-hour file).
     */
    internal fun columns9264(prints: List<Pair<Long, Double>>?, atMs: Long, tag: String = "9264"): String {
        if (prints.isNullOrEmpty()) return ""
        val replay = EdgeTruth9248.replay9308(prints, atMs) ?: return ""
        (((prints as? QuietCarry9515)?.base9515 ?: prints) as? PerCoinTruth9256.ObservedPath9320)?.let {
            if (!PathCompletion9308.acceptsDelta(it.tapeState9320, it.denomination9320, replay.maxGapMs)) return ""
        }
        val after = prints.filter { it.first >= atMs + EdgeTruth9248.ENTRY_DELAY_MS_9248 && it.first <= atMs + SPAN_MS_9264 && it.second.isFinite() && it.second > 0.0 }
        if (after.isEmpty()) return ""
        val entry = replay.entryPrice
        val peak = entry?.let { (after.maxOf { it.second } / it - 1.0) * 100.0 }
        val low = entry?.let { (after.minOf { it.second } / it - 1.0) * 100.0 }
        // A future chart high is not a profit the modeled position could have
        // protected. Distinguish before/after without guessing the order of
        // prints sharing the exit timestamp. Open and ambiguous paths have
        // no exit boundary and cannot assert a before/after comparison.
        val exitAt = replay.quoteMs.takeIf { replay.completedNet?.isFinite() == true }
        data class PeakClock(val at: Long, val pct: Double)
        var beforeExit: PeakClock? = null
        var afterExit: PeakClock? = null
        if (exitAt != null && entry != null) for ((at, price) in after) {
            if (at < replay.entryMs || at == exitAt) continue
            val pct = (price / entry - 1.0) * 100.0
            if (!pct.isFinite()) continue
            if (at < exitAt && pct > (beforeExit?.pct ?: Double.NEGATIVE_INFINITY)) beforeExit = PeakClock(at, pct)
            if (at > exitAt && pct > (afterExit?.pct ?: Double.NEGATIVE_INFINITY)) afterExit = PeakClock(at, pct)
        }

        fun n(v: Double) = "%.6g".format(java.util.Locale.US, v)
        if (listOfNotNull(peak, low, replay.markedNet).any { !it.isFinite() }) return ""
        val source9320 = (((prints as? QuietCarry9515)?.base9515 ?: prints) as? PerCoinTruth9256.ObservedPath9320)?.let {
            ",\"tpSource9320\":\"${it.source9320}\",\"tpDenomination9320\":\"${it.denomination9320}\",\"tpTapeState9320\":\"${it.tapeState9320}\""
        }.orEmpty() + (if (prints is QuietCarry9515) ",\"tpEntry9515\":\"$QUIET_CARRY_9515\"" else "")   // V5.0.9515 — explicit, never silent
        val scopedPeak = ",\"tpPreExitPeakPct$tag\":${beforeExit?.pct?.let(::n) ?: "null"}" +
            ",\"tpPreExitPeakMs$tag\":${beforeExit?.at ?: "null"}" +
            ",\"tpPostExitPeakPct$tag\":${afterExit?.pct?.let(::n) ?: "null"}" +
            ",\"tpPostExitPeakMs$tag\":${afterExit?.at ?: "null"}"
        return ",\"tpBasis$tag\":\"FROM_FILL_9278\",\"tpPathBasis9308\":\"${EdgeTruth9248.PATH_BASIS_9308}\"," +
            "\"tpNet$tag\":${replay.completedNet?.let(::n) ?: "null"},\"tpMarkedNet9308\":${replay.markedNet?.let(::n) ?: "null"}," +
            "\"tpCompletion9308\":\"${replay.status}\",\"tpEntryMs9308\":${replay.entryMs},\"tpDeadlineMs9308\":${replay.deadlineMs}," +
            "\"tpQuoteMs9308\":${replay.quoteMs},\"tpWitnessMs9308\":${replay.witnessMs ?: "null"},\"tpMaxGapMs9308\":${replay.maxGapMs}," +
            "\"tpPeak$tag\":${peak?.let(::n) ?: "null"},\"tpLow$tag\":${low?.let(::n) ?: "null"},\"tpPrints$tag\":${after.size}$source9320$scopedPeak"
    }

    /** The columns for [mint]'s decision at [atMs] from the phone's record (IO thread only). */
    fun columnsFor9264(mint: String, atMs: Long, venueCode9515: Double = Double.NaN): String {
        val prints = try { PerCoinTruth9256.pathOf9273(mint, atMs, atMs + SPAN_MS_9264) } catch (_: Throwable) { null }
        val c = columns9264(withQuietCarry9515(mint, prints, atMs), atMs)
        if (c.isEmpty()) noTape.incrementAndGet() else written.incrementAndGet()
        if (c.isEmpty()) noteEmpty9515(mint, prints, atMs, venueCode9515)
        return c
    }

    // ── V5.0.9515 §WHY_A_ROW_HAS_NO_PATH ──
    // 14 Dec capture: truePathLabel9264 rows=335 noTape=703 (of 1,038), one counter for every cause. It is now split by cause
    // and by venue, and a quiet pump.fun curve (its price moves only on a trade) enters at its standing price: when the path
    // has no print 5-65 s after the decision, the coin's last print is at or before +5 s and nothing printed since, and
    // QuietCurve8750.mark8750 holds that price now (program stream without a gap since the print, the curve account read at
    // or after it agrees), the entry is that price at +5 s, marked tpEntry9515 = QUIET_CARRY_9515. Label definitions unchanged.
    internal const val QUIET_CARRY_9515 = "QUIET_CARRY_9515"
    private val noTapeCause9515 = ConcurrentHashMap<String, AtomicLong>()
    private val noTapeVenue9515 = ConcurrentHashMap<String, AtomicLong>()
    private val quietCarried9515 = AtomicLong(0L)

    /** A path whose entry is a quiet curve's standing price carried to +5 s ([base9515]: the path as read). */
    internal class QuietCarry9515(private val points: List<Pair<Long, Double>>, val base9515: List<Pair<Long, Double>>?) :
        List<Pair<Long, Double>> by points

    /**
     * Pure: [prints] with an entry at [atMs] + 5 s carried from the coin's last print [lastPrint] (SOL price, time), or null.
     * Only when the path (a SOL-per-token tape, or none) has no entry, every print is before +5 s and the last print is too,
     * and [standingSol] (QuietCurve8750.mark8750's price now) is that same print's price.
     */
    internal fun quietCarry9515(prints: List<Pair<Long, Double>>?, atMs: Long, lastPrint: Pair<Double, Long>?, standingSol: Double?): QuietCarry9515? {
        if (prints is PerCoinTruth9256.ObservedPath9320 && prints.denomination9320 != "SOL_PER_TOKEN") return null
        if (!prints.isNullOrEmpty() && EdgeTruth9248.replay9308(prints, atMs) != null) return null
        if (lastPrint == null || standingSol == null) return null
        val entryMs = atMs + EdgeTruth9248.ENTRY_DELAY_MS_9248
        val price = lastPrint.first
        if (!price.isFinite() || price <= 0.0 || standingSol != price || lastPrint.second <= 0L || lastPrint.second >= entryMs) return null
        val base = prints.orEmpty()
        if (base.any { it.first >= entryMs || it.first > lastPrint.second }) return null
        return QuietCarry9515(base + (entryMs to price), prints)
    }

    /** [prints], or the quiet-carried path when [quietCarry9515] proves it (mark8750 is asked only for a path with no entry). */
    private fun withQuietCarry9515(mint: String, prints: List<Pair<Long, Double>>?, atMs: Long): List<Pair<Long, Double>>? {
        if (!prints.isNullOrEmpty() && EdgeTruth9248.replay9308(prints, atMs) != null) return prints
        val last = try { TradeTape8100.lastPrint8360(mint) } catch (_: Throwable) { null } ?: return prints
        if (last.second >= atMs + EdgeTruth9248.ENTRY_DELAY_MS_9248) return prints
        val standing = try { QuietCurve8750.mark8750(mint, System.currentTimeMillis())?.first } catch (_: Throwable) { null }
        val carried = quietCarry9515(prints, atMs, last, standing) ?: return prints
        quietCarried9515.incrementAndGet()
        return carried
    }

    /** Pure: why a decision's row has no path, from the path read and the follow's points inside the hour (null: not followed). */
    internal fun emptyCause9515(path: List<Pair<Long, Double>>?, atMs: Long, followPointsInSpan: Int?): String = when {
        !path.isNullOrEmpty() -> if (EdgeTruth9248.replay9308(path, atMs) == null) "noEntry9515" else "unusable9515"
        followPointsInSpan == null -> "notFollowed9515"
        followPointsInSpan == 0 -> "noPrints9515"
        else -> "vaultSparse9515"
    }

    /** Pure: the venue name of a LearnerColumns8798 venue code, else from the mint (pump.fun curve, graduated, or unread). */
    internal fun venue9515(venueCode: Double, pumpMint: Boolean, graduated: Boolean): String = when {
        venueCode.isFinite() -> NetworkTier8873.venueName8873(venueCode)
        pumpMint && graduated -> "PUMPSWAP"
        pumpMint -> "PUMP_CURVE"
        else -> "UNREAD"
    }

    private fun noteEmpty9515(mint: String, prints: List<Pair<Long, Double>>?, atMs: Long, venueCode: Double) {
        val follow = try { VaultFollow9076.points9077(mint) } catch (_: Throwable) { null }
        val cause = emptyCause9515(prints, atMs, follow?.count { it.first in atMs..atMs + SPAN_MS_9264 })
        val pump = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false }
        val grad = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }
        noTapeCause9515.computeIfAbsent(cause) { AtomicLong(0L) }.incrementAndGet()
        noTapeVenue9515.computeIfAbsent(venue9515(venueCode, pump, grad)) { AtomicLong(0L) }.incrementAndGet()
    }

    private fun counts9515(m: ConcurrentHashMap<String, AtomicLong>): String =
        m.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifEmpty { "-" }

    /** Pure: [line] (a JSON object) with [columns] inserted before its closing brace. */
    internal fun withColumns9264(line: String, columns: String): String =
        if (columns.isEmpty() || !line.endsWith("}")) line else line.dropLast(1) + columns + "}"

    fun statusLine9264(): String {
        val sample = pendingStatus9318
        val count = sample.count
        val ageMs = (System.currentTimeMillis() - sample.startedAtMs).takeIf { sample.startedAtMs > 0L && it >= 0L }
        val state = when {
            count == null -> sample.state
            !CoinGrades9286.pendingPathSampleCurrent9318(count.revision) -> "DIRTY"
            ageMs == null || ageMs > 120_000L -> "STALE"
            else -> sample.state
        }
        val sampledCount = count?.let { (if (it.exact) "" else ">=") + it.observed } ?: "unknown"
        val pending = if (state == "EXACT" || state == "LOWER_BOUND") sampledCount else "unknown"
        return "truePathLabel9264{rows=${written.get()} noTape=${noTape.get()} noTape9515{${counts9515(noTapeCause9515)}} " +
        "noTapeVenue9515{${counts9515(noTapeVenue9515)}} quietCarry9515=${quietCarried9515.get()} hour9266{queued=${queued9266.get()} " +
        "pending=$pending pendingBasis=PATH_DUE_SNAPSHOT pendingState=$state pendingSampleCount=$sampledCount " +
        "pendingSampleStartMs=${sample.startedAtMs} pendingSampleEndMs=${sample.finishedAtMs} " +
        "pendingSampleAgeMs=${ageMs ?: "unknown"} " +
        "memoryPending=${pendingN9266.get()} counters=PROCESS_CALLBACKS " +
        "written=${written9266.get()} noTape=${noTape9266.get()} dropped=${dropped9266.get()}} rule=each " +
        "edge-dataset row carries its coin's real path from the decision to the label (5 or 15 min: tp*9264); the full hour " +
        "(managed net stop 15, trail 15 from +25, 30 min, 3 % cost; 60-min peak and low; print count) is written 61 min after " +
        "the decision to $FILE_9266 (tp*9266, joined by mint and t); tpNet is null unless a modeled exit is witnessed; " +
        "tpMarkedNet9308 and later peaks remain diagnostic; no wallet realization is implied; the old label is unchanged}"
    }

    // ── V5.0.9266 §THE_REAL_PATH_IS_READ_AFTER_IT_HAPPENED ──
    // 9264 read the path when the dataset row was written: the label's own horizon, 5 min (n151) or 15 min (n420) after the
    // decision (5.0.9265 export, 571 rows with columns) — so the "30-min managed net" and "60-min peak / low" saw only the
    // first 5-15 minutes. Each decision is now queued and read once its hour has passed, on its own thread, into a small file
    // of its own (one line per mint and decision time); the dataset row and its readers are unchanged.
    private const val FILE_9266 = "true_path_9266.jsonl"
    private const val PREV_9266 = "true_path_9266.prev.jsonl"
    private const val ROTATE_BYTES_9266 = 12L * 1024L * 1024L
    private const val CAP_9266 = 20_000
    private const val DUE_MS_9266 = SPAN_MS_9264 + 60_000L
    private class Due9266(val mint: String, val atMs: Long)
    private val pending9266 = ConcurrentLinkedQueue<Due9266>()
    private val pendingN9266 = AtomicInteger(0)
    private val keys9266 = ConcurrentHashMap<String, Long>()
    private val queued9266 = AtomicLong(0L)
    private val written9266 = AtomicLong(0L)
    private val noTape9266 = AtomicLong(0L)
    private val dropped9266 = AtomicLong(0L)
    @Volatile private var worker9266: Thread? = null

    private data class PendingStatus9318(val count: CoinGrades9286.PendingPathCount9318? = null,
        val state: String = "NOT_SAMPLED", val startedAtMs: Long = 0L, val finishedAtMs: Long = 0L)
    @Volatile private var pendingStatus9318 = PendingStatus9318()

    /** Called only by the existing IO worker. Reports remain nonblocking cache reads, even if SQLite is unavailable. */
    internal fun refreshPendingStatus9318() {
        val startedAtMs = System.currentTimeMillis()
        pendingStatus9318 = try {
            val count = CoinGrades9286.pendingPathCount9318()
            PendingStatus9318(count, if (count.exact) "EXACT" else "LOWER_BOUND", startedAtMs, System.currentTimeMillis())
        } catch (_: Exception) {
            PendingStatus9318(state = "UNAVAILABLE", startedAtMs = startedAtMs, finishedAtMs = System.currentTimeMillis())
        }
    }

    /** EdgeModel8537.appendDataset: [mint]'s decision at [atMs] is read 61 min later (one entry per mint and time). */
    fun queue9266(mint: String, atMs: Long) {
        if (mint.length !in 32..44 || atMs <= 0L) return
        if (dir9266() != null) {
            CoinGrades9286.owePath(mint, atMs)
            queued9266.incrementAndGet()
            start9266()
            return
        }
        if (keys9266.putIfAbsent("$mint|$atMs", atMs) != null) return
        if (keys9266.size > 8_000) keys9266.entries.removeIf { System.currentTimeMillis() - it.value > DUE_MS_9266 + 10 * 60_000L }   // a few MB at most
        if (pendingN9266.get() >= CAP_9266) { dropped9266.incrementAndGet(); return }
        pending9266.add(Due9266(mint, atMs)); pendingN9266.incrementAndGet(); queued9266.incrementAndGet()
        if (worker9266 == null) start9266()
    }

    @Synchronized internal fun start9266() {
        if (worker9266 != null || com.lifecyclebot.AATEApp.appContextOrNull() == null) return
        worker9266 = Thread({
            refreshPendingStatus9318()
            while (true) {
                try { Thread.sleep(60_000L) } catch (_: InterruptedException) {}
                // V5.0.9273 — off pump.fun's tape the coin's on-chain follow is its path (PerCoinTruth9256.pathOf9273)
                try {
                    val now = System.currentTimeMillis()
                    drain9266(now, { mint, a, b -> withQuietCarry9515(mint, PerCoinTruth9256.pathOf9273(mint, a, b), a) }, ::appendLines9266)
                    for ((mint, at) in CoinGrades9286.pendingPaths(now - DUE_MS_9266)) {
                        val path = withQuietCarry9515(mint, PerCoinTruth9256.pathOf9273(mint, at, at + SPAN_MS_9264), at)   // V5.0.9515
                        val line = line9266(mint, at, columns9264(path, at, "9266"))
                        CoinGrades9286.settlePath(mint, at, line)
                        (if (line.isEmpty()) noTape9266 else written9266).incrementAndGet()
                    }
                } catch (_: Exception) { dropped9266.incrementAndGet() }
                finally { refreshPendingStatus9318() }
            }
        }, "true-path-9266").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    /** Pure (V5.0.9266): one file line for [mint]'s decision at [atMs] with its full-hour [columns]; "" when there are none. */
    internal fun line9266(mint: String, atMs: Long, columns: String): String =
        if (columns.isEmpty()) "" else "{\"mint\":\"$mint\",\"t\":$atMs$columns}"

    /** Read every queued decision whose hour has passed ([prints] = mint, from, to); the lines go to [sink]. */
    internal fun drain9266(nowMs: Long, prints: (String, Long, Long) -> List<Pair<Long, Double>>?, sink: (List<String>) -> Unit) {
        val keep = ArrayList<Due9266>()
        val out = ArrayList<String>()
        while (true) {
            val d = pending9266.poll() ?: break
            pendingN9266.decrementAndGet()
            if (nowMs - d.atMs < DUE_MS_9266) { keep.add(d); continue }
            val p = try { prints(d.mint, d.atMs, d.atMs + SPAN_MS_9264) } catch (_: Throwable) { null }
            val l = line9266(d.mint, d.atMs, columns9264(p, d.atMs, "9266"))
            if (l.isEmpty()) noTape9266.incrementAndGet() else { out.add(l); written9266.incrementAndGet() }
        }
        keep.forEach { pending9266.add(it); pendingN9266.incrementAndGet() }
        if (out.isNotEmpty()) sink(out)
    }

    private fun dir9266(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir } catch (_: Throwable) { null }

    private fun appendLines9266(lines: List<String>) {
        val d = dir9266() ?: return
        try {
            val f = File(d, FILE_9266)
            if (f.length() > ROTATE_BYTES_9266) { File(d, PREV_9266).delete(); f.renameTo(File(d, PREV_9266)) }
            File(d, FILE_9266).appendText(lines.joinToString("\n", postfix = "\n"))
        } catch (_: Throwable) {}
    }

    /** The report export: the previous and current files as one temporary file in [cacheDir] (the caller deletes it), or null. */
    fun export9266(cacheDir: File): File? {
        val d = dir9266() ?: return null
        val parts = listOf(File(d, PREV_9266), File(d, FILE_9266)).filter { it.isFile && it.length() > 0L }
        return try {
            File.createTempFile("true_path_9266_", ".jsonl", cacheDir).let { out ->
                out.outputStream().use { stream ->
                    parts.forEach { p -> p.inputStream().use { it.copyTo(stream) } }
                    stream.bufferedWriter().use { CoinGrades9286.exportPaths(it) }
                }
                if (out.length() > 0L) out else { out.delete(); null }
            }
        } catch (_: Throwable) { null }
    }

    internal fun resetForTest9266() { pending9266.clear(); pendingN9266.set(0); keys9266.clear() }
}
