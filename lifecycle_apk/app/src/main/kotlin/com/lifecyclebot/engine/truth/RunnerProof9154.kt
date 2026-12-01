package com.lifecyclebot.engine.truth

/**
 * V5.0.9154 §A_RUNNER_POCKET_IS_PROVEN_BY_ITS_RUNNERS — owner, 1 Dec ("do all of it"; the deep dive's proof-standard change).
 * The cell proofs graded a pocket on its mean WITHOUT ITS THREE BEST coins (AuthorityTable8887, LanePocket8934). That is the
 * test a runner pocket fails by construction: on the 1 Dec authority ledger, 178 of the 200 cells with a positive mean
 * (n >= 50) turned negative without their top three, and BASE_START — positive in every meme lane, in both halves (mean
 * +37..+57 %, n 380-569, t 3.6-4.0) — could never be proven.
 *
 * Second, alternative proof (the ex-top-3 one stands): the cell's RUNNER RATE (net >= [RUNNER_PCT_9154]) beats its lane's own
 * base rate by the same family-deflated margin [z] (one-sided binomial: (p - p0) / sqrt(p0 (1 - p0) / n) > z), with
 * [MIN_N_9154]+ decisions and BOTH halves' means positive. A pocket that only ever won through one lucky coin still fails it:
 * the margin is on how OFTEN it runs, not how far one coin ran.
 */
object RunnerProof9154 {
    const val RUNNER_PCT_9154 = 50.0
    const val MIN_N_9154 = 20

    /** Pure: [runners] of [n] against the lane base rate [baseRate] under margin [z], with both halves' means positive. */
    fun proves9154(runners: Int, n: Int, baseRate: Double, z: Double, half1Mean: Double, half2Mean: Double): Boolean {
        if (n < MIN_N_9154 || runners < 0 || runners > n) return false
        if (!(baseRate.isFinite() && baseRate > 0.0 && baseRate < 1.0) || !z.isFinite()) return false
        if (!(half1Mean.isFinite() && half1Mean > 0.0 && half2Mean.isFinite() && half2Mean > 0.0)) return false
        val p = runners.toDouble() / n
        val se = kotlin.math.sqrt(baseRate * (1.0 - baseRate) / n)
        return se > 0.0 && (p - baseRate) / se > z
    }

    /** Pure: the runners among [nets] (non-finite never counts). */
    fun runners9154(nets: List<Double>): Int = nets.count { it.isFinite() && it >= RUNNER_PCT_9154 }

    /** Pure: the runner rate of [nets] (every entry counts in the denominator). */
    fun rate9154(nets: List<Double>): Double = if (nets.isEmpty()) Double.NaN else runners9154(nets).toDouble() / nets.size
}
