package com.lifecyclebot.engine.truth

/**
 * V5.0.9512 — R135: one shared objective for every brain, layer and gate: the expected log-growth of the balance per
 * trade, after fees, at the stake fraction the bot actually trades, from a $25 start (R134).
 *
 * Why: the 14 Dec 20:49 report's "all kept" closes printed a +31.9 % mean return while the balance lost 5.05 SOL; the
 * 40 decision components inventoried for 9512 each optimise their own number (win rate, loss avoidance, cost, a mean %)
 * and none scores what the owner asked for, compounding $25 into $1,000,000. A mean return can be positive while the
 * balance shrinks; mean(ln(1 + f * r)) cannot. This file is the measure, printed on every report. Nothing sizes, admits
 * or refuses from it in 9512: a binding change to any locked gate needs a backtest and the owner's approval (R130/R134).
 */
object GrowthObjective9512 {
    /** R134's start: $25. */
    private const val START_USD_9512 = 25.0
    /** R134's goal: $1,000,000. ln(40,000) = 10.6 ≈ 15.3 doublings. */
    private const val GOAL_USD_9512 = 1_000_000.0
    /** A return is never read below a total loss. */
    private const val CLIP_9512 = -0.999
    /** A close moved less than this in % has no readable stake. */
    private const val MIN_STAKE_PCT_9512 = 0.5

    data class Close9512(val atMs: Long, val sol: Double, val pct: Double)

    data class Growth9512(val n: Int, val meanLog: Double, val se: Double) {
        /** Trades per doubling of the balance; infinite when the balance does not grow. */
        val perDoubling: Double get() = if (meanLog > 0.0) kotlin.math.ln(2.0) / meanLog else Double.POSITIVE_INFINITY
        /** Trades from $25 to $1,000,000. */
        val toGoal: Double get() = if (meanLog > 0.0) kotlin.math.ln(GOAL_USD_9512 / START_USD_9512) / meanLog else Double.POSITIVE_INFINITY
    }

    /** Pure: mean and standard error of [xs]; NaN mean for none. */
    internal fun stats9512(xs: List<Double>): Growth9512 {
        if (xs.isEmpty()) return Growth9512(0, Double.NaN, Double.POSITIVE_INFINITY)
        val m = xs.average()
        val se = if (xs.size > 1) kotlin.math.sqrt(xs.sumOf { (it - m) * (it - m) } / (xs.size - 1) / xs.size) else Double.POSITIVE_INFINITY
        return Growth9512(xs.size, m, se)
    }

    /**
     * Pure: the balance's own log-growth per close. Walks back from [equityNowSol] through each close's realised SOL, so
     * each close is read against the balance it was taken from. Flows and open positions are not removed (the money9040
     * line reconciles those); a walk that would pass zero stops there.
     */
    fun observed9512(closes: List<Close9512>, equityNowSol: Double): Growth9512 {
        if (!equityNowSol.isFinite() || equityNowSol <= 0.0) return stats9512(emptyList())
        val sorted = closes.filter { it.sol.isFinite() }.sortedByDescending { it.atMs }
        var after = equityNowSol
        val out = ArrayList<Double>(sorted.size)
        for (c in sorted) {
            val before = after - c.sol
            if (before <= 0.0) break
            out.add(kotlin.math.ln(after / before))
            after = before
        }
        return stats9512(out)
    }

    /** Pure: the typical stake in SOL, the median of |sol / (pct / 100)| over closes with a readable move. */
    fun medianStake9512(closes: List<Close9512>): Double {
        val s = closes.filter { it.sol.isFinite() && it.pct.isFinite() && kotlin.math.abs(it.pct) >= MIN_STAKE_PCT_9512 }
            .map { kotlin.math.abs(it.sol / (it.pct / 100.0)) }.filter { it.isFinite() && it > 0.0 }.sorted()
        if (s.isEmpty()) return Double.NaN
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    /** Pure: the stake fraction of a $25 balance, from the typical stake and the SOL price, capped at all of it. */
    fun fractionAt25_9512(stakeSol: Double, solUsd: Double): Double =
        if (!stakeSol.isFinite() || stakeSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0) Double.NaN
        else (stakeSol * solUsd / START_USD_9512).coerceAtMost(1.0)

    /** Pure: mean(ln(1 + f * r)) over the closes' realised % at stake fraction [f]. */
    fun atFraction9512(closes: List<Close9512>, f: Double): Growth9512 {
        if (!f.isFinite() || f <= 0.0) return stats9512(emptyList())
        return stats9512(closes.filter { it.pct.isFinite() }.map { kotlin.math.ln(1.0 + f * maxOf(it.pct / 100.0, CLIP_9512)) })
    }

    /**
     * Pure: a door's admit-growth at stake fraction [f] from its running sums of net % (n, sum, sumSq), to second order:
     * f * mean(r) - f² * mean(r²) / 2. Positive: the coins this door refused would have grown the balance.
     */
    fun doorGrowth9512(n: Double, sumPct: Double, sumSqPct: Double, f: Double): Double {
        if (n <= 0.0 || !f.isFinite() || f <= 0.0) return Double.NaN
        val m = sumPct / n / 100.0
        val m2 = sumSqPct / n / 10_000.0
        return f * m - f * f * m2 / 2.0
    }

    private fun g(v: Double) = if (v.isFinite()) "%+.4f".format(v) else "-"
    private fun trades(v: Double) = if (v.isFinite()) "%.0f".format(v) else "never (shrinks)"

    /** Pure: one growth reading as a report fragment. */
    private fun line9512(label: String, x: Growth9512): String =
        if (x.n == 0) "$label n=0" else "$label n=${x.n} logGrowth/trade=${g(x.meanLog)}±${g(x.se)} " +
            "tradesPerDoubling=${trades(x.perDoubling)} tradesTo\$1M=${trades(x.toGoal)}"

    /** Pure: the report's growth block over [closes]. */
    fun block9512(closes: List<Close9512>, equityNowSol: Double, solUsd: Double): String {
        val stake = medianStake9512(closes)
        val f = fractionAt25_9512(stake, solUsd)
        return "growth9512 R135 objective = mean ln(1 + f*r) per trade after fees | " +
            line9512("balance", observed9512(closes, equityNowSol)) + " | " +
            line9512("at \$25 (stake ${if (stake.isFinite()) "%.4f".format(stake) else "-"} SOL, f=${if (f.isFinite()) "%.3f".format(f) else "-"})", atFraction9512(closes, f))
    }

    /** Pure: every refusing door's admit-growth at [f], largest first, [max] doors. */
    fun doorLine9512(doors: List<Pair<String, GateOutcome8418.Stat8418>>, f: Double, max: Int = 14): String {
        if (!f.isFinite() || f <= 0.0) return "doorGrowth9512 f=- (no stake read yet)"
        val shown = doors.filter { it.first != GateOutcome8418.ADMIT_GATE_8418 && it.second.n >= 1.0 }.take(max)
        if (shown.isEmpty()) return "doorGrowth9512 f=${"%.3f".format(f)} none graded yet"
        return "doorGrowth9512 f=${"%.3f".format(f)} admit-growth/trade of each door's refused coins (+ refuses growth, - protects): " +
            shown.joinToString(" · ") { (k, st) -> "$k n${st.n.toInt()}/${g(doorGrowth9512(st.n, st.sum, st.sumSq, f))}" }
    }
}
