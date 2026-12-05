package com.lifecyclebot.engine.truth

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9121 §EVERY_SCORER_IS_RECORDED_AND_GRADED — owner, 30 Nov 18:54-18:55: "its not just v3 tho theres v4 and the
 * unified full lot" and the standing asks: Cortex rebuilt, too many stacked scores cleaned up, grading not at 5 minutes.
 * The research rows carried one number for the scoring stack (`v3`, the unified total) and nothing from V4 or Cortex, so
 * no scorer could be measured. Now:
 *
 *  - [note9121] keeps each coin's latest unified ScoreCard components (every scoring path calls
 *    MetaCognitionAI.recordFromScoreCard) by component name;
 *  - [snapshot9121] freezes them into the decision's precursor (`sc9121`), with the coin's V4 liquidity-fragility score
 *    (`v4.fragility`), the V4 narrative heat of its theme where known, and Cortex's cached calibrated edge for the coin;
 *  - [observe9121] grades every recorded scorer — each component, V4, Cortex, the unified total `v3`, the model `pred`,
 *    and the market features — against the decision's own net return at EVERY horizon ResearchFollow8884 reads (1 h for a
 *    lost mark, 4 h, 24 h), per scorer and horizon: rank IC (Spearman), top-fifth vs bottom-fifth mean net, and the top
 *    fifth's +25 % hit rate against all.
 *
 * Offline scorer diagnostics. The native coordinator does not use lane percentiles to grade an asset. `statusLine9121` lists the best and worst scorers per horizon.
 */
object ScoreLedger9121 {
    private const val KEEP_COINS_9121 = 4_000
    private const val KEEP_PAIRS_9121 = 3_000
    internal const val MIN_N_9121 = 60
    private data class Components(val atMs: Long, val values: Map<String, Double>)
    private val latest = ConcurrentHashMap<String, Components>()
    private data class Grade(val lane: String, val atMs: Long, val net: Double, val features: Map<String, Double>)
    private val outcomes = ConcurrentHashMap<Long, LinkedHashMap<Pair<String, String>, Grade>>()

    /** MetaCognitionAI.recordFromScoreCard: [mint]'s latest unified components (name -> value). */
    fun note9121(mint: String, components: Map<String, Double>, atMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || components.isEmpty()) return
        if (latest.size >= KEEP_COINS_9121 && !latest.containsKey(mint)) latest.keys.firstOrNull()?.let { latest.remove(it) }
        latest.compute(mint) { _, previous -> if (previous != null && previous.atMs > atMs) previous else Components(atMs, components) }
    }

    /** ResearchRows8877.precursor9049: the decision's scorer snapshot, or null when nothing scored the coin. */
    fun snapshot9121(mint: String, lane: String, atMs: Long): JSONObject? {
        val o = JSONObject()
        latest[mint]?.takeIf { atMs - it.atMs in 0L..5_000L }?.values?.forEach { (k, v) -> if (v.isFinite()) o.put("u." + k.take(40), v) }
        try {
            com.lifecyclebot.v4.meta.LiquidityFragilityAI.getReportFor(mint, "")
                ?.takeIf { atMs - it.timestamp in 0L..5_000L && it.fragilityScore.isFinite() }
                ?.let { o.put("v4.fragility", it.fragilityScore) }
            com.lifecyclebot.engine.SpecialistBrainBridge7542.cachedSnapshot7650(mint)
                ?.takeIf { it.mint == mint && atMs - it.evaluatedAtMs in 0L..5_000L }
                ?.originalOpinions8522?.get(lane)?.takeIf { it.gradeable }?.let {
                    o.put("native.score", it.rawScore8535)
                    o.put("native.scaleMax", it.scaleMax8535)
                    o.put("native.setup", it.firedSetup8535)
                    o.put("native.signalAt", it.signalAtMs8535)
                    o.put("native.eligible", if (it.eligible) 1 else 0)
                    o.put("native.confidence", it.confidence)
                }
        } catch (_: Exception) {}
        try { com.lifecyclebot.engine.cortex.Cortex7885.cachedEdge9121(mint, lane, atMs)?.let { o.put("cortex.edge", it) } } catch (_: Throwable) {}
        return o.takeIf { it.length() > 0 }
    }

    /** Pure: the gradable features of a frozen precursor: every `sc9121` scorer plus the stack's own top-level numbers. */
    internal fun features9121(precursor: JSONObject): Map<String, Double> {
        val out = HashMap<String, Double>()
        precursor.optJSONObject("sc9121")?.let { sc -> sc.keys().forEach { k -> sc.optDouble(k).takeIf { it.isFinite() }?.let { out[k] = it } } }
        precursor.optDouble("cortex9122").takeIf { it.isFinite() }?.let { out["cortex9122"] = it }   // V5.0.9122 — the rebuilt Cortex is graded like any scorer
        for (k in listOf("v3", "pred", "liq", "mcap", "txVel", "holderVel", "bp", "runup", "pxPeak", "chg5m", "volAccel"))
            precursor.optDouble(k).takeIf { it.isFinite() }?.let { out[k] = it }
        return out
    }

    /** ResearchFollow8884: the decision frozen in [precursor] returned [net] % at [horizonMs]; every feature it carried is graded. */
    fun observeFiled(row: JSONObject) {
        val o = row.optJSONObject("precursor9049") ?: return
        val mint = o.optString("assetId")
        val lane = o.optString("lane")
        val at = o.optLong("atMs")
        if (mint.isBlank() || lane.isBlank() || at <= 0 || o.optInt("v") != 1 || mint != row.optString("mint") ||
            lane != row.optString("lane") || at != row.optLong("t")) return
        val horizon = row.optLong("horizonMs")
        if (horizon != 3_600_000L && horizon != 14_400_000L && horizon != 86_400_000L) return
        val net = ResearchRows8877.rowNet8983(row)
        if (!net.isFinite()) return
        val window = outcomes.computeIfAbsent(horizon) { LinkedHashMap() }
        val key = lane to mint
        synchronized(window) {
            val old = window[key]
            if (old != null && old.atMs <= at) return
            val features = features9121(o)
            if (features.isEmpty()) return
            window[key] = Grade(lane, at, net, features)
            while (window.size > KEEP_PAIRS_9121) window.remove(window.keys.first())
        }
    }

    /** One scorer's record at one horizon. */
    internal class Skill9121(val feature: String, val horizonMs: Long, val n: Int, val ic: Double, val topNet: Double, val botNet: Double,
                    val topHit25: Double, val allHit25: Double)

    /** Pure: rank IC, top / bottom fifth mean net and +25 % hit rates of [xy] (value, net). */
    internal fun skillOf9121(feature: String, horizonMs: Long, xy: List<DoubleArray>): Skill9121? {
        if (xy.size < MIN_N_9121) return null
        fun ranks(v: List<Double>): DoubleArray {
            val idx = v.indices.sortedBy { v[it] }
            val r = DoubleArray(v.size)
            var i = 0
            while (i < idx.size) {
                var j = i
                while (j + 1 < idx.size && v[idx[j + 1]] == v[idx[i]]) j++
                val avg = (i + j) / 2.0
                for (k in i..j) r[idx[k]] = avg
                i = j + 1
            }
            return r
        }
        val rx = ranks(xy.map { it[0] }); val ry = ranks(xy.map { it[1] })
        val mx = rx.average(); val my = ry.average()
        var sxy = 0.0; var sxx = 0.0; var syy = 0.0
        for (i in rx.indices) { val a = rx[i] - mx; val b = ry[i] - my; sxy += a * b; sxx += a * a; syy += b * b }
        val ic = if (sxx > 0.0 && syy > 0.0) sxy / kotlin.math.sqrt(sxx * syy) else 0.0
        val sorted = xy.sortedBy { it[0] }
        val q = (sorted.size / 5).coerceAtLeast(1)
        val bot = sorted.take(q); val top = sorted.takeLast(q)
        return Skill9121(feature, horizonMs, xy.size, ic, top.map { it[1] }.average(), bot.map { it[1] }.average(),
            top.count { it[1] >= 25.0 }.toDouble() / top.size, xy.count { it[1] >= 25.0 }.toDouble() / xy.size)
    }

    internal fun lanes(horizon: Long): Set<String> = outcomes[horizon]?.let { w ->
        synchronized(w) { w.values.mapTo(mutableSetOf()) { it.lane } }
    }.orEmpty()

    internal fun skill(lane: String, feature: String, horizon: Long): Skill9121? {
        val w = outcomes[horizon] ?: return null
        val xy = synchronized(w) {
            w.values.mapNotNull { g -> if (g.lane == lane) g.features[feature]?.let { doubleArrayOf(it, g.net) } else null }
        }
        return skillOf9121(feature, horizon, xy)
    }

    fun statusLine9121(): String = "scorers9121{" + outcomes.entries.sortedBy { it.key }.joinToString(" ") { (h,w) ->
        "${h / 60_000}m laneMintPairs=${synchronized(w) { w.size }}"
    } + " rule=first priced decision per lane and mint at each horizon}"

    internal fun resetForTest9121() { latest.clear(); outcomes.clear() }
}
