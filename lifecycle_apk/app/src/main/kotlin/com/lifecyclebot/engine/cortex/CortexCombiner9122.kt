package com.lifecyclebot.engine.cortex

import com.lifecyclebot.engine.truth.ScoreLedger9121
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9122 §CORTEX_REBUILT_AS_A_MEASURED_COMBINER — owner (standing, repeated): the Cortex needs a total restructure and
 * rethink; it read "completely backwards" (17:08, 30 Nov: rank IC flat or inverted on every lane; SHITCOIN top fifth
 * -12.9 % vs bottom fifth +11.3 %) and its ~400-voter graph was retired at 8623 for holding no power while filling the
 * heap. This is the rebuild, beside everything already there (nothing is removed): ONE number per decision, a weighted sum
 * of every recorded scorer's percentile rank, each weighted by how well that scorer has MEASURED at ranking winners
 * (ScoreLedger9121: rank IC of the scorer against the decision's own net at 4 h).
 *
 *  - A scorer of the stack (a unified component `u.*`, V4 `v4.*`, the old Cortex edge, v3, pred) whose measured rank is
 *    flat or inverted gets NO weight (weight = max(0, IC), nothing under [MIN_IC_9122]); it gets its say back the moment
 *    it measures positive. A market feature (liq, txVel, ...) may carry either sign.
 *  - Before a scorer has [ScoreLedger9121.MIN_N_9121] graded decisions it weighs its PRIOR, the 26-30 Nov edge dataset
 *    (7,800 coins, +25 % in 15 min: top fifth of liq 21.2 %, txVel 20.7 %, v3 27.9 %, pred 20.9 %, mcap 12-18 %, against
 *    8.8 % of all), so the combiner is educated from the first decision; measured IC replaces the prior as it accrues
 *    (shrunk: (n0 x prior + n x ic) / (n0 + n), n0 = 60).
 *  - The combined number rides the decision record as `cortex9122` and is graded by the same ledger at every horizon like
 *    any other scorer: the Cortex proves itself on the same record it reads. [proven9122] is its own measured IC at 4 h
 *    (>= [PROVEN_IC_9122] over >= [PROVEN_N_9122] decisions); authority anywhere is conditional on it.
 *
 * Light by construction: no voters, no pending book; it reads the ledger's rings (percentiles cached a minute).
 */
object CortexCombiner9122 {
    internal const val HORIZON_MS_9122 = 4L * 3_600_000L
    internal const val MIN_IC_9122 = 0.03
    internal const val PRIOR_N_9122 = 60.0
    internal const val PROVEN_IC_9122 = 0.10
    internal const val PROVEN_N_9122 = 200
    internal const val KEY_9122 = "cortex9122"

    /** Prior rank ICs from the 26-30 Nov edge dataset's quintile hit rates (signs and rough sizes; replaced by measurement). */
    internal val PRIOR_9122 = mapOf("liq" to 0.12, "txVel" to 0.10, "v3" to 0.10, "pred" to 0.10, "mcap" to 0.06, "holderVel" to 0.03)
    private val SIGNED_9122 = setOf("liq", "mcap", "txVel", "holderVel", "bp", "runup", "pxPeak", "chg5m", "volAccel")

    private class Cached(val atMs: Long, val sorted: DoubleArray, val ic: Double?, val n: Int)
    private val cache = ConcurrentHashMap<String, Cached>()

    /** Every value a feature showed at a decision (newest [SEEN_KEEP_9122]): what a new value is ranked against, from the first minutes. */
    private val seen = ConcurrentHashMap<String, ArrayDeque<Double>>()
    private const val SEEN_KEEP_9122 = 2_000

    private fun see(feature: String, v: Double) {
        val r = seen.computeIfAbsent(feature) { ArrayDeque() }
        synchronized(r) { r.addLast(v); while (r.size > SEEN_KEEP_9122) r.removeFirst() }
    }

    private fun cached(feature: String, nowMs: Long): Cached {
        cache[feature]?.takeIf { nowMs - it.atMs < 60_000L && it.sorted.size >= 20 }?.let { return it }
        val ref = seen[feature]?.let { r -> synchronized(r) { r.toDoubleArray() } } ?: DoubleArray(0)
        return Cached(nowMs, ref.sortedArray(), ScoreLedger9121.icOf9121(feature, HORIZON_MS_9122),
            ScoreLedger9121.valuesOf9122(feature, HORIZON_MS_9122).size).also { cache[feature] = it }
    }

    /** Pure: [feature]'s weight from its prior and its measured rank IC over [n] graded decisions (null = not graded). */
    internal fun weight9122(feature: String, ic: Double?, n: Int): Double {
        val prior = PRIOR_9122[feature] ?: 0.0
        val blended = if (ic == null) prior else (PRIOR_N_9122 * prior + n * ic) / (PRIOR_N_9122 + n)
        val w = if (feature in SIGNED_9122) blended else blended.coerceAtLeast(0.0)   // a scorer ranking backwards gets no say
        return if (kotlin.math.abs(w) < MIN_IC_9122) 0.0 else w
    }

    /** Pure: [value]'s percentile in [sorted] (0..1; 0.5 when there is nothing to rank against). */
    internal fun percentile9122(sorted: DoubleArray, value: Double): Double {
        if (sorted.size < 20) return 0.5
        var lo = 0; var hi = sorted.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (sorted[mid] < value) lo = mid + 1 else hi = mid }
        return lo.toDouble() / sorted.size
    }

    /** Pure: the combined read of [parts] (weight, percentile): weighted mean of (percentile - 0.5) x 2, in -1..1; null with no weight. */
    internal fun combine9122(parts: List<Pair<Double, Double>>): Double? {
        val total = parts.sumOf { kotlin.math.abs(it.first) }
        if (total <= 0.0) return null
        return parts.sumOf { it.first * (it.second - 0.5) * 2.0 } / total
    }

    /** ResearchRows8877.precursor9049: the rebuilt Cortex's read of the decision frozen in [precursor], or null. */
    fun score9122(precursor: JSONObject, nowMs: Long = System.currentTimeMillis()): Double? {
        val parts = ArrayList<Pair<Double, Double>>()
        for ((f, v) in ScoreLedger9121.features9121(precursor)) {
            if (f == KEY_9122) continue
            see(f, v)
            val c = cached(f, nowMs)
            val w = weight9122(f, c.ic, c.n)
            if (w != 0.0) parts += w to percentile9122(c.sorted, v)
        }
        return combine9122(parts)
    }

    /** Its own record: measured rank IC at 4 h, and whether that has earned it a say. */
    fun proven9122(): Boolean {
        val n = ScoreLedger9121.valuesOf9122(KEY_9122, HORIZON_MS_9122).size
        return n >= PROVEN_N_9122 && (ScoreLedger9121.icOf9121(KEY_9122, HORIZON_MS_9122) ?: 0.0) >= PROVEN_IC_9122
    }

    fun statusLine9122(nowMs: Long = System.currentTimeMillis()): String {
        val feats = ScoreLedger9121.featuresAt9122(HORIZON_MS_9122).filter { it != KEY_9122 }.toSet() + PRIOR_9122.keys
        val w = feats.map { f -> cached(f, nowMs).let { c -> Triple(f, weight9122(f, c.ic, c.n), c.ic) } }
        val on = w.filter { it.second != 0.0 }.sortedByDescending { kotlin.math.abs(it.second) }
        val silenced = w.count { it.second == 0.0 && it.third != null && it.third!! < 0.0 && it.first !in SIGNED_9122 }
        val own = ScoreLedger9121.icOf9121(KEY_9122, HORIZON_MS_9122)
        return "cortex9122{own4h=${own?.let { "ic%+.2f".format(java.util.Locale.US, it) } ?: "ungraded"} n=${ScoreLedger9121.valuesOf9122(KEY_9122, HORIZON_MS_9122).size} " +
            "proven=${proven9122()} weights[${on.take(10).joinToString(" ") { "${it.first}:${"%+.2f".format(java.util.Locale.US, it.second)}" }}] " +
            "silencedInverted=$silenced rule=each recorded scorer weighted by its measured 4 h rank IC (prior from the 26-30 Nov edge data until graded); a scorer ranking backwards gets no weight; its own read is graded on the same record}"
    }

    internal fun resetForTest9122() { cache.clear(); seen.clear() }
}
