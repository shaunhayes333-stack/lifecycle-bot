package com.lifecyclebot.engine.truth

/**
 * V5.0.9513 §EVERY_RUN_TOLD. The 22:01 report gives "runs that reached +20%: 33, median share banked 46%" and nothing per
 * run, so no floor change can be backtested against the bot's own trades (R130 needs that backtest). This prints each live
 * close of the window whose own best excursion reached +20 %: lane, coin, peak, banked, the share of the run kept, what sold
 * it and how long it was held; then the same closes grouped by what sold them. Report-only; it decides nothing.
 */
object RunCapture9513 {
    internal const val RUN_MIN_PCT_9513 = 20.0
    /** The tail LiveProfitLock9499 adds to a floor sale whose own trigger read red (F2). */
    const val RED_9513 = "_RED_9513"
    private const val ROWS_9513 = 40

    data class Run9513(val atMs: Long, val lane: String, val mint: String, val peakPct: Double, val bankedPct: Double,
                       val sol: Double, val reason: String, val holdMs: Long, val manual: Boolean)

    /** Pure: the exit's family, without its proof and epoch digits, so one rule reads as one row. */
    fun family9513(reason: String): String {
        val r = reason.substringAfter("COINEXIT_9452_", reason)
        val red = r.contains(RED_9513)
        val base = r.split('_').takeWhile { part -> part.none { it.isDigit() } }.joinToString("_").ifBlank { r.take(24) }.take(40)
        return if (red) base + "_RED" else base
    }

    /** Pure: the runs (peak >= +20 %) among [rows], newest first. */
    fun runs9513(rows: List<Run9513>): List<Run9513> =
        rows.filter { it.peakPct.isFinite() && it.peakPct >= RUN_MIN_PCT_9513 }.sortedByDescending { it.atMs }

    private fun pct(v: Double) = if (v.isFinite()) "%+.0f%%".format(v) else "-"

    /** Pure: the report block. */
    fun block9513(rows: List<Run9513>): String {
        val runs = runs9513(rows)
        if (runs.isEmpty()) return "runs9513 none reached +${RUN_MIN_PCT_9513.toInt()}% in the window"
        val sb = StringBuilder()
        val groups = runs.groupBy { if (it.manual) "MANUAL" else family9513(it.reason) }
        sb.append("runs9513 ${runs.size} closes reached +${RUN_MIN_PCT_9513.toInt()}% | by exit: ")
        sb.append(groups.entries.sortedByDescending { it.value.size }.joinToString(" ") { (k, v) ->
            val peak = v.map { it.peakPct }.average()
            val banked = v.mapNotNull { it.bankedPct.takeIf { b -> b.isFinite() } }.let { b -> if (b.isEmpty()) Double.NaN else b.average() }
            "$k{n=${v.size} peak=${pct(peak)} banked=${pct(banked)}}"
        })
        for (r in runs.take(ROWS_9513)) {
            val share = if (r.bankedPct.isFinite() && r.peakPct > 0.0) "%.0f%%".format(r.bankedPct / r.peakPct * 100.0) else "-"
            sb.append("\n                 run9513 ${r.lane} ${r.mint.take(6)} peak=${pct(r.peakPct)} banked=${pct(r.bankedPct)} kept=$share " +
                "sol=${if (r.sol.isFinite()) "%+.4f".format(r.sol) else "-"} hold=${r.holdMs / 60_000L}m exit=${if (r.manual) "MANUAL" else family9513(r.reason)}")
        }
        if (runs.size > ROWS_9513) sb.append("\n                 run9513 +${runs.size - ROWS_9513} older not shown")
        return sb.toString()
    }
}

