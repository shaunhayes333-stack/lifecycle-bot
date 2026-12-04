package com.lifecyclebot.engine.truth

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

    /** Pure: the columns for a decision at [atMs] on [prints] (time, SOL price), or "" when there is no fillable path. */
    internal fun columns9264(prints: List<Pair<Long, Double>>?, atMs: Long): String {
        if (prints.isNullOrEmpty()) return ""
        val net = EdgeTruth9248.managedNet9248(prints, atMs) ?: return ""
        val after = prints.filter { it.first >= atMs && it.first <= atMs + SPAN_MS_9264 && it.second.isFinite() && it.second > 0.0 }
        val entry = after.firstOrNull { it.first >= atMs + 5_000L }?.second ?: return ""
        val peak = (after.maxOf { it.second } / entry - 1.0) * 100.0
        val low = (after.minOf { it.second } / entry - 1.0) * 100.0
        fun n(v: Double) = "%.6g".format(java.util.Locale.US, v)
        return ",\"tpNet9264\":${n(net)},\"tpPeak9264\":${n(peak)},\"tpLow9264\":${n(low)},\"tpPrints9264\":${after.size}"
    }

    /** The columns for [mint]'s decision at [atMs] from the phone's record (IO thread only). */
    fun columnsFor9264(mint: String, atMs: Long): String {
        val prints = try { LaunchHour8628.prints9248(mint, atMs, atMs + SPAN_MS_9264) } catch (_: Throwable) { null }
        val c = columns9264(prints, atMs)
        if (c.isEmpty()) noTape.incrementAndGet() else written.incrementAndGet()
        return c
    }

    /** Pure: [line] (a JSON object) with [columns] inserted before its closing brace. */
    internal fun withColumns9264(line: String, columns: String): String =
        if (columns.isEmpty() || !line.endsWith("}")) line else line.dropLast(1) + columns + "}"

    fun statusLine9264(): String = "truePathLabel9264{rows=${written.get()} noTape=${noTape.get()} rule=each edge-dataset row also " +
        "carries its coin's real path from the decision (phone's print record): managed net (stop 15, trail 15 from +25, 30 min, " +
        "3 % cost), 60-min peak and low, print count; the old label is unchanged}"
}
