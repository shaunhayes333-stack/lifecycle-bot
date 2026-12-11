package com.lifecyclebot.engine.truth

import org.json.JSONObject

/**
 * V5.0.9440 §POCKETS_GRADED_PER_COIN_ON_THE_OWNERS_EXIT — owner, 12 Dec 00:34/00:57: "expand how we interpret data internally
 * so we are hitting the right information the backtest needs"; "remember graded per coin not on aggregate data". Every
 * one-hour research row (one per coin per lane, first sight) is replayed on its own observed path with the owner's exit
 * shape: a stop at -[STOP_NET_PCT] % net and a take at +T % net, whichever mark comes first, else the row's endpoint. The
 * stop is filed at the observed crossing mark (RunnerTargetPath9049.stopGrossPct9439 less the row's cost), never at the
 * stop level (a best case) or the hold's low (a worst case); a crossing without that mark is counted unknown, not filed.
 * Cells: lane x cap zone x T. Pass: n >= 40 coins and mean - 1 SE > 0. Measurement only: no gate reads it.
 */
object StopTargetPocket9440 {
    private const val HORIZON_MS = 3_600_000L
    private const val STOP_NET_PCT = 12.0
    private val TARGETS = intArrayOf(50, 100)
    private const val MIN_N = 40
    private const val MAX_SEEN = 200_000

    private class Cell { var n = 0; var sum = 0.0; var sumSq = 0.0; var hit = 0; var stopped = 0 }
    private val cells = HashMap<String, Cell>()
    private val seen = HashSet<String>()
    private var filed = 0L; private var observedCrossings = 0L; private var unknownCrossings = 0L

    /** Pure: one coin's replayed net % for take [target], or NaN when the path cannot answer it. */
    internal fun replay9440(target: Int, targets: IntArray, firstTargetMs: LongArray, firstStopMs: Long,
                            stopGrossPct: Double, costPct: Double, endpointNet: Double): Double {
        val i = targets.indexOf(target)
        val tm = if (i >= 0 && i < firstTargetMs.size) firstTargetMs[i] else 0L
        return when {
            tm > 0L && (firstStopMs <= 0L || tm < firstStopMs) -> target.toDouble()
            firstStopMs > 0L -> if (stopGrossPct.isFinite() && costPct.isFinite()) stopGrossPct - costPct else Double.NaN
            else -> endpointNet
        }
    }

    @Synchronized fun learn(o: JSONObject, lane: String, mint: String, mcapUsd: Double, endpointNet: Double) {
        if (o.optLong("horizonMs", 0L) != HORIZON_MS || lane.isBlank() || mint.isBlank()) return
        val rp = o.optJSONObject("runnerPath9049") ?: return
        if (!seen.add("$lane|$mint")) return
        if (seen.size > MAX_SEEN) seen.clear()
        val tA = rp.optJSONArray("targetsNetPct") ?: return
        val fA = rp.optJSONArray("firstTargetMs") ?: return
        val targets = IntArray(tA.length()) { tA.optInt(it) }
        val first = LongArray(fA.length()) { if (fA.isNull(it)) 0L else fA.optLong(it) }
        val stopMs = if (rp.isNull("firstStopMs")) 0L else rp.optLong("firstStopMs", 0L)
        val stopGross = if (rp.isNull("stopGrossPct9439")) Double.NaN else rp.optDouble("stopGrossPct9439", Double.NaN)
        val cost = rp.optDouble("costPct", Double.NaN)
        if (stopMs > 0L) { if (stopGross.isFinite()) observedCrossings++ else unknownCrossings++ }
        val zone = SetupBand9342.zoneName(SetupBand9342.zone(mcapUsd))
        var any = false
        for (t in TARGETS) {
            val r = replay9440(t, targets, first, stopMs, stopGross, cost, endpointNet)
            if (!r.isFinite()) continue
            val c = cells.getOrPut("$lane|$zone|+$t") { Cell() }
            c.n++; c.sum += r; c.sumSq += r * r
            if (r == t.toDouble()) c.hit++
            if (stopMs > 0L && r != t.toDouble()) c.stopped++
            any = true
        }
        if (any) filed++
    }

    @Synchronized fun statusLine(): String {
        val rows = cells.entries.filter { it.value.n >= 15 }.map { (k, c) ->
            val mu = c.sum / c.n
            val se = kotlin.math.sqrt(maxOf(0.0, c.sumSq / c.n - mu * mu) / c.n)
            Triple(k, c, mu to se)
        }.sortedByDescending { it.third.first - it.third.second }
        val pass = rows.count { it.second.n >= MIN_N && it.third.first - it.third.second > 0.0 }
        val top = rows.take(8).joinToString(" ") { (k, c, ms) ->
            "$k{n=${c.n} ${"%+.1f".format(ms.first)}±${"%.1f".format(ms.second)} hit=${c.hit} stop=${c.stopped}${if (c.n >= MIN_N && ms.first - ms.second > 0.0) " PASS" else ""}}"
        }
        return "stopTargetPocket9440[coins=$filed cells=${cells.size} pass=$pass observedCrossings=$observedCrossings " +
            "unknownCrossings=$unknownCrossings top=$top rule=per coin (first sight per lane), stop -${STOP_NET_PCT.toInt()} % net filled " +
            "at the observed crossing mark, take +T % net, else the endpoint; pass n>=$MIN_N and mean-1SE>0; measurement only]"
    }

    @Synchronized internal fun resetForTest() { cells.clear(); seen.clear(); filed = 0; observedCrossings = 0; unknownCrossings = 0 }
}
