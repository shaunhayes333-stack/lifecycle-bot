package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9512 — the price path of every refused or skipped coin, coin by coin.
 *
 * Why: the 14 Dec reports (13:51 and 20:49) printed gate tallies but no coin's price after it was refused, so the gates
 * could not be backtested coin by coin (184 runners read by hand, none with a forward price). ForwardReturnLabeler7731
 * already follows every refused observation's marks for an hour; this records, per coin, its first refusal (reason,
 * lane, time) and the move from the decision price at the first mark past 1, 5, 15 and 60 minutes, plus its peak and
 * when it came. The report prints a summary by refusal reason and the latest paths, so any report can grade any gate
 * on the coins it turned away. Read-only: nothing admits, refuses or sizes from it.
 */
object RefusedPath9512 {
    /** Minutes after the refusal at which the move is read. */
    private val CHECKPOINTS_MIN_9512 = intArrayOf(1, 5, 15, 60)
    /** A checkpoint read later than this past its minute is not that minute's move. */
    internal const val CHECKPOINT_GRACE_MS_9512 = 3L * 60_000L
    internal const val MAX_COINS_9512 = 2_000
    private const val RUN_PCT_9512 = 100.0

    private class Path9512(val mint: String, val lane: String, val reason: String, val atMs: Long) {
        val at = DoubleArray(CHECKPOINTS_MIN_9512.size) { Double.NaN }
        var peakPct = 0.0
        var peakAtMs = 0L
        var lastMs = 0L
    }

    private val paths = ConcurrentHashMap<String, Path9512>()

    /** Pure: the checkpoint index a mark at [ageMs] fills, or -1. */
    internal fun slot9512(ageMs: Long, filled: (Int) -> Boolean): Int {
        for (i in CHECKPOINTS_MIN_9512.indices) {
            val due = CHECKPOINTS_MIN_9512[i] * 60_000L
            if (ageMs >= due && ageMs <= due + CHECKPOINT_GRACE_MS_9512 && !filled(i)) return i
        }
        return -1
    }

    /** ForwardReturnLabeler7731, on each accepted mark of a refused observation: [grossPct] from the decision price. */
    fun note9512(mint: String, lane: String, reason: String, decidedAtMs: Long, markAtMs: Long, grossPct: Double) {
        if (mint.isBlank() || !grossPct.isFinite() || markAtMs < decidedAtMs) return
        val p = paths[mint] ?: run {
            if (paths.size >= MAX_COINS_9512) evict9512()
            paths.putIfAbsent(mint, Path9512(mint, lane, reason.ifBlank { "UNNAMED" }.take(48), decidedAtMs))
            paths[mint] ?: return
        }
        if (p.atMs != decidedAtMs) return   // the coin's first refusal owns its path
        synchronized(p) {
            val i = slot9512(markAtMs - p.atMs) { !p.at[it].isNaN() }
            if (i >= 0) p.at[i] = grossPct
            if (grossPct > p.peakPct) { p.peakPct = grossPct; p.peakAtMs = markAtMs }
            p.lastMs = markAtMs
        }
    }

    private fun evict9512() {
        paths.entries.sortedBy { it.value.atMs }.take(MAX_COINS_9512 / 10).forEach { paths.remove(it.key, it.value) }
    }

    private fun pct(v: Double) = if (v.isFinite()) "%+.0f".format(v) else "?"

    /** Pure: the summary of [ps] by refusal reason, largest first. */
    private fun summary9512(ps: List<Path9512>, max: Int = 12): String =
        ps.groupBy { it.reason }.entries.sortedByDescending { it.value.size }.take(max).joinToString(" · ") { (reason, g) ->
            val cps = CHECKPOINTS_MIN_9512.indices.joinToString("/") { i ->
                g.map { it.at[i] }.filter { it.isFinite() }.let { if (it.isEmpty()) "?" else pct(it.average()) }
            }
            "$reason n${g.size} mean@1/5/15/60m=$cps peak=${pct(g.map { it.peakPct }.average())} ran${RUN_PCT_9512.toInt()}+=${g.count { it.peakPct >= RUN_PCT_9512 }}"
        }

    /** The report's block: counts, the summary by reason, and the latest [rows] paths whose hour has passed. */
    fun report9512(nowMs: Long = System.currentTimeMillis(), rows: Int = 30): String {
        val all = paths.values.toList()
        val done = all.filter { nowMs - it.atMs >= 61L * 60_000L }
        val sb = StringBuilder(4096)
        sb.append("refusedPath9512{coins=${all.size} hourDone=${done.size} ran${RUN_PCT_9512.toInt()}+=${all.count { it.peakPct >= RUN_PCT_9512 }}} by reason: ")
            .append(if (all.isEmpty()) "none yet" else summary9512(all))
        done.sortedByDescending { it.atMs }.take(rows).forEach { p ->
            sb.append("\n    ").append(p.mint.take(8)).append(' ').append(p.lane.take(10)).append(' ').append(p.reason)
                .append(" 1/5/15/60m=").append(p.at.joinToString("/") { pct(it) })
                .append(" peak=").append(pct(p.peakPct)).append(" at+").append(if (p.peakAtMs > 0L) "${(p.peakAtMs - p.atMs) / 60_000L}m" else "?")
        }
        return sb.toString()
    }

    internal fun clear9512() = paths.clear()
}
