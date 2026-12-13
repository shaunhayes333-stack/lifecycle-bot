package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.truth.EpisodeTrace8395.Basis
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Episode
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Event
import com.lifecyclebot.engine.truth.EpisodeTrace8395.Stage
import java.util.Locale
import kotlin.math.abs

/** Read-only check on merged episodes. A matching denominator cannot establish fee completeness. */
internal object EpisodeReturns9496 {
    internal class Window {
        var losses = 0
        var flat = 0
        var below25 = 0
        var target = 0
        var larger = 0
        var net = 0.0
        var drawdown = 0.0
        private var high = 0.0

        fun add(pct: Double, sol: Double) {
            when {
                pct < 0 -> losses++
                pct == 0.0 -> flat++
                pct < 25 -> below25++
                pct <= 200 -> target++
                else -> larger++
            }
            net += sol
            high = maxOf(high, net)
            drawdown = maxOf(drawdown, high - net)
        }

        override fun toString() = "loss=$losses flat=$flat winUnder25=$below25 win25to200=$target over200=$larger " +
            String.format(Locale.US, "netSol=%.6f closedDDSol=%.6f", net, drawdown)
    }

    internal class Report {
        val early = Window()
        val later = Window()
        var crossing = 0
        var missing = 0
        var conflicts = 0
        var conflictSol = 0.0
        override fun toString() = "episodeReturns9496 train[$early] valid[$later] crossing=$crossing " +
            "unverifiedOrAmbiguous=$missing fillBasisConflict=$conflicts conflictNetSol=" +
            String.format(Locale.US, "%.6f", conflictSol)
    }

    private data class Row(val election: Long, val close: Event, val pct: Double)

    fun check(history: List<Episode>, cutoff: Long, mode: String): Report {
        val proof = when (mode) {
            "LIVE" -> "LIVE_FINALIZED"
            "PAPER" -> "PAPER_SIMULATED"
            else -> return Report()
        }
        val result = Report()
        val rows = ArrayList<Row>()
        val ids = history.filter { it.mode == mode }.groupingBy { it.positionId }.eachCount()
        for (ep in history) {
            if (ep.mode != mode) continue
            val fill = ep.events.singleOrNull { it.stage == Stage.FILL && it.verdict == "CONFIRMED" }
            val close = ep.events.singleOrNull { it.stage == Stage.DISPOSITION && it.verdict == "TERMINAL" }
            val pct = ep.events.singleOrNull { it.stage == Stage.DISPOSITION && it.verdict == "RETURN_PCT" && it.atMs == close?.atMs }
            if (ep.mint.isBlank() || ep.lane.isBlank() || !ep.positionId.startsWith("$mode:${ep.mint}:") ||
                ids[ep.positionId] != 1 || fill == null || close == null || pct == null || close.reason != proof ||
                ep.electedAtMs !in 1L..fill.atMs || close.atMs < fill.atMs || fill.value <= 0 ||
                listOf(fill, close, pct).any { it.lane != ep.lane || it.basis != Basis.REALISED || !it.value.isFinite() }) {
                result.missing++
                continue
            }
            if (abs(fill.value * pct.value / 100.0 - close.value) > 1e-9 || pct.value.compareTo(0.0) != close.value.compareTo(0.0)) {
                result.conflicts++
                result.conflictSol += close.value
                continue
            }
            rows.add(Row(ep.electedAtMs, close, pct.value))
        }
        for (row in rows.sortedBy { it.close.atMs }) {
            when {
                row.close.atMs < cutoff -> result.early.add(row.pct, row.close.value)
                row.election >= cutoff -> result.later.add(row.pct, row.close.value)
                else -> result.crossing++
            }
        }
        return result
    }
}
