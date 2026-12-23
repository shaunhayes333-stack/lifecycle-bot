package com.lifecyclebot.engine.truth

/**
 * R135's research objective is exact log account growth after costs. V9528 repairs the diagnostic math:
 * a truncated Taylor series gives a +10,000% runner negative growth, and clipping losses manufactures
 * surviving capital. Only individual, explicitly costed outcomes can answer the fixed-fraction scenario.
 * Nothing here sizes, admits, refuses or closes a trade. A scenario is not an account-growth forecast.
 */
object GrowthObjective9512 {
    // V5.0.9578 — the start and the goal are GrowthLadder9578's (R162): one copy.
    private const val START_USD_9512 = GrowthLadder9578.START_USD_9578
    private const val GOAL_USD_9512 = GrowthLadder9578.GOAL_USD_9578
    private const val MIN_STAKE_PCT_9512 = 0.5

    /** [principalSol] is an observed return denominator, when supplied. Never infer a balance from it. */
    data class Close9512(val atMs: Long, val sol: Double, val pct: Double, val principalSol: Double = Double.NaN)

    data class Growth9512(val n: Int, val meanLog: Double, val se: Double,
        val missing: Int = 0, val ruined: Int = 0) {
        val complete: Boolean get() = missing == 0 && n > 0
        /** Arithmetic repeat-of-sample scenario, not a forecast, and unavailable for an incomplete population. */
        val perDoubling: Double get() = if (complete && meanLog.isFinite() && meanLog > 0.0)
            kotlin.math.ln(2.0) / meanLog else Double.POSITIVE_INFINITY
        val toGoal: Double get() = if (complete && meanLog.isFinite() && meanLog > 0.0)
            kotlin.math.ln(GOAL_USD_9512 / START_USD_9512) / meanLog else Double.POSITIVE_INFINITY
    }

    /** Unknown observations remain in the denominator. Negative infinity is an observed ruin, never a missing row. */
    internal fun stats9512(xs: List<Double>): Growth9512 {
        val missing = xs.count { it.isNaN() || it == Double.POSITIVE_INFINITY }
        val ruined = xs.count { it == Double.NEGATIVE_INFINITY }
        val n = xs.size - missing
        if (ruined > 0) return Growth9512(n, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, missing, ruined)
        if (missing > 0 || n == 0) return Growth9512(n, Double.NaN, Double.POSITIVE_INFINITY, missing)
        val m = xs.average()
        val se = if (n > 1) kotlin.math.sqrt(xs.sumOf { (it - m) * (it - m) } / (n - 1) / n)
            else Double.POSITIVE_INFINITY
        return Growth9512(n, m, se)
    }

    /**
     * Realised-only reconstruction. It does not remove transfers, open inventory or valuation changes and cannot
     * establish actual equity growth. Keep every impossible/missing earlier step visible instead of truncating it.
     */
    fun observed9512(closes: List<Close9512>, equityNowSol: Double): Growth9512 {
        if (!equityNowSol.isFinite() || equityNowSol <= 0.0)
            return stats9512(List(closes.size) { Double.NaN })
        val sorted = closes.sortedByDescending { it.atMs }
        var after = equityNowSol
        var readable = true
        val out = ArrayList<Double>(sorted.size)
        for (c in sorted) {
            val before = after - c.sol
            if (!readable || !c.sol.isFinite() || !before.isFinite() || before <= 0.0) {
                readable = false
                out.add(Double.NaN)
            } else {
                out.add(kotlin.math.ln(after) - kotlin.math.ln(before))
                after = before
            }
        }
        return stats9512(out)
    }

    /** Observed denominators first; legacy inference requires consistent signs, never an absolute-value repair. */
    fun medianStake9512(closes: List<Close9512>): Double {
        val s = closes.mapNotNull { c ->
            if (c.principalSol.isFinite() && c.principalSol > 0.0) c.principalSol
            else if (c.sol.isFinite() && c.pct.isFinite() && kotlin.math.abs(c.pct) >= MIN_STAKE_PCT_9512)
                (c.sol / (c.pct / 100.0)).takeIf { it.isFinite() && it > 0.0 }
            else null
        }.sorted()
        if (s.isEmpty()) return Double.NaN
        return if (s.size % 2 == 1) s[s.size / 2] else s[s.size / 2 - 1] / 2.0 + s[s.size / 2] / 2.0
    }

    /** A ticket larger than $25 is an unavailable unlevered scenario, not a silent resize to 100%. */
    fun fractionAt25_9512(stakeSol: Double, solUsd: Double): Double {
        if (!stakeSol.isFinite() || stakeSol <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0) return Double.NaN
        val fraction = stakeSol * solUsd / START_USD_9512
        return fraction.takeIf { it.isFinite() && it > 0.0 && it <= 1.0 } ?: Double.NaN
    }

    /** Exact log(1 + f*r). Include recorded costs below -100%; no return or gain clipping. */
    fun logGrowth9528(netReturnPct: Double, f: Double): Double {
        if (!netReturnPct.isFinite() || !f.isFinite() || f <= 0.0 || f > 1.0) return Double.NaN
        val contribution = f * (netReturnPct / 100.0)
        return if (contribution <= -1.0) Double.NEGATIVE_INFINITY else kotlin.math.ln1p(contribution)
    }

    fun atFraction9512(closes: List<Close9512>, f: Double): Growth9512 =
        stats9512(closes.map { logGrowth9528(it.pct, f) })

    /** The first two return moments do not identify mean log growth. Retained API explicitly returns unknown. */
    @Suppress("UNUSED_PARAMETER")
    fun doorGrowth9512(n: Double, sumPct: Double, sumSqPct: Double, f: Double): Double = Double.NaN

    private fun g(v: Double) = if (v.isFinite()) "%+.4f".format(java.util.Locale.US, v) else "unknown"
    private fun trades(v: Double) = if (v.isFinite()) "%.0f".format(java.util.Locale.US, v) else "unavailable"

    internal fun line9512(label: String, x: Growth9512): String {
        val state = when {
            x.ruined > 0 -> "RUIN"
            !x.complete -> "UNKNOWN"
            x.meanLog > 0.0 -> "POSITIVE_SAMPLE"
            x.meanLog == 0.0 -> "FLAT_SAMPLE"
            else -> "NEGATIVE_SAMPLE"
        }
        return "$label observed=${x.n} unknown=${x.missing} ruin=${x.ruined} state=$state " +
            "logGrowth/trade=${g(x.meanLog)} se=${g(x.se)} " +
            "repeatSampleTradesPerDoubling=${trades(x.perDoubling)} repeatSampleTradesTo\$1M=${trades(x.toGoal)}"
    }

    /** The caller must label the cost/attribution population. This block alone never proves realised account growth. */
    fun block9512(closes: List<Close9512>, equityNowSol: Double, solUsd: Double): String {
        val stake = medianStake9512(closes)
        val f = fractionAt25_9512(stake, solUsd)
        return "growth9512 R135 exact ln(1 + f*r); research scenario, not a forecast | " +
            line9512("realisedOnlyReconstruction (flows/open marks not removed)", observed9512(closes, equityNowSol)) + " | " +
            line9512("fixedFractionAt\$25 (return basis ${if (stake.isFinite()) "%.4f".format(java.util.Locale.US, stake) else "unknown"} SOL, " +
                "f=${if (f.isFinite()) "%.3f".format(java.util.Locale.US, f) else "unknown"}; fixed costs/size changes not replayed)", atFraction9512(closes, f))
    }

    /** Legacy pooled moments cannot rank a gate's growth. New exact per-decision receipts have their own provenance. */
    fun doorLine9512(doors: List<Pair<String, GateOutcome8418.Stat8418>>, f: Double, max: Int = 14): String {
        val legacyN = doors.filter { it.first != GateOutcome8418.ADMIT_GATE_8418 }.sumOf { it.second.n }
        return "doorGrowth9512 legacyMomentObservations=$legacyN exactGrowth=UNKNOWN (individual returns required); " +
            GrowthReplayEvidence9528.report9528(f, max)
    }
}
