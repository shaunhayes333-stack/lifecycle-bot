package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9636 §THE_STAKE_FOLLOWS_THE_SETUP_S_OWN_LIVE_RECORD (R190). Owner, 19 December 2026, choosing "Yes, grow and shrink,
 * capped": "its meant to be a self improving Autonomous super trader ... entries should get bigger and loses should reduce".
 * The 9631 report: every live buy sealed at SmallStake9517's wall because no LANE grows the balance at mean - 1 SE, so a setup
 * that pays inside a losing lane was bought at the same 0.0151 SOL as one that loses.
 *
 * The coin's own selected setup (LanePlaybook7907.selectedSetup8094) is looked up in its lane's realised LIVE closes
 * (Cortex7885.setupSeries9636, each close read through RobustLabelRead8185's plausibility cap):
 *   n < 10                           no opinion (x1.00)
 *   mean - 1.645 SE > 0 (95 % one-sided lower bound, realised after costs):
 *                                    x(1 + min(LCB / 25, 2) x n/(n+10)), at most x3.00
 *   mean + 1.645 SE < 0              x(1 + max(mean / 50, -0.65) x n/(n+10)), at least x0.35
 *   otherwise                        x1.00
 * The multiplier never decides whether a coin is bought (FDG admission already did); a grown stake never exceeds the risk
 * sizer's safe size (loss at the stop, lane cap, depth, tradeable cash) and a shrunk one never goes under the sealed minimum.
 */
object SetupStake9636 {
    internal const val MIN_CLOSES_9636 = 10
    const val MAX_MULT_9636 = 3.0
    const val MIN_MULT_9636 = 0.35
    private const val Z_9636 = 1.645
    private const val GROW_PER_LCB_PCT_9636 = 25.0
    private const val SHRINK_PER_MEAN_PCT_9636 = 50.0

    internal class Read9636(val n: Int, val mean: Double, val lcb: Double, val ucb: Double, val mult: Double)

    private val grown = AtomicLong(0)
    private val shrunk = AtomicLong(0)
    private val neutral = AtomicLong(0)
    @Volatile private var last9636 = "-"

    /** Pure: the stake multiplier from one setup's realised live closes ([returnsPct], net % after costs). */
    internal fun read9636(returnsPct: DoubleArray?): Read9636 {
        val r = returnsPct?.filter { it.isFinite() }?.map { RobustLabelRead8185.clampLabel8187(it).coerceAtLeast(-100.0) }
        val n = r?.size ?: 0
        if (r == null || n < MIN_CLOSES_9636) return Read9636(n, Double.NaN, Double.NaN, Double.NaN, 1.0)
        val mean = r.average()
        val se = kotlin.math.sqrt(r.sumOf { (it - mean) * (it - mean) } / (n - 1) / n)
        val lcb = mean - Z_9636 * se
        val ucb = mean + Z_9636 * se
        val w = n / (n + 10.0)
        val mult = when {
            lcb > 0.0 -> 1.0 + minOf(lcb / GROW_PER_LCB_PCT_9636, MAX_MULT_9636 - 1.0) * w
            ucb < 0.0 -> 1.0 + maxOf(mean / SHRINK_PER_MEAN_PCT_9636, MIN_MULT_9636 - 1.0) * w
            else -> 1.0
        }.coerceIn(MIN_MULT_9636, MAX_MULT_9636)
        return Read9636(n, mean, lcb, ucb, mult)
    }

    /** Pure: the sealed stake [stakeSol] times [mult], never above [riskSol] and never under [floorSol]. */
    fun applied9636(stakeSol: Double, mult: Double, riskSol: Double, floorSol: Double): Double {
        if (!stakeSol.isFinite() || stakeSol <= 0.0 || !mult.isFinite() || mult == 1.0) return stakeSol
        val out = stakeSol * mult.coerceIn(MIN_MULT_9636, MAX_MULT_9636)
        val hi = if (riskSol.isFinite() && riskSol > 0.0) maxOf(riskSol, stakeSol) else stakeSol
        val lo = if (floorSol.isFinite() && floorSol > 0.0) minOf(floorSol, stakeSol) else 0.0
        return out.coerceIn(lo, hi)
    }

    /** FinalDecisionGate's live seal: [stakeSol] (SmallStake9517's) re-sized by the coin's setup record in [lane]. */
    fun seal9636(lane: String, setup: String?, stakeSol: Double, riskSol: Double, floorSol: Double): Double {
        val read = try {
            if (setup.isNullOrBlank()) null else {
                read9636(com.lifecyclebot.engine.cortex.Cortex7885.setupSeries9636(lane, setup))
            }
        } catch (_: Throwable) { null }
        val mult = read?.mult ?: 1.0
        val out = applied9636(stakeSol, mult, riskSol, floorSol)
        when {
            out > stakeSol + 1e-12 -> grown.incrementAndGet()
            out < stakeSol - 1e-12 -> shrunk.incrementAndGet()
            else -> neutral.incrementAndGet()
        }
        if (read != null && read.n >= MIN_CLOSES_9636) last9636 = "$lane|$setup n${read.n} mean${"%+.1f".format(java.util.Locale.US, read.mean)} " +
            "lcb${"%+.1f".format(java.util.Locale.US, read.lcb)} x${"%.2f".format(java.util.Locale.US, mult)}"
        return out
    }

    fun line9636(): String = "setupStake9636{recordOnly9725 grown=${grown.get()} shrunk=${shrunk.get()} neutral=${neutral.get()} " +
        "cap=x${MAX_MULT_9636} floor=x${MIN_MULT_9636} minCloses=$MIN_CLOSES_9636 last=$last9636}"
}
