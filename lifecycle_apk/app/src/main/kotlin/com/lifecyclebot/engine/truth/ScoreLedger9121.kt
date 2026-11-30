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
 * Measurement only: this is the record the Cortex rebuild weights scorers from (a scorer with flat or inverted rank gets
 * no weight). `statusLine9121` lists the best and worst scorers per horizon.
 */
object ScoreLedger9121 {
    private const val KEEP_COINS_9121 = 4_000
    private const val KEEP_PAIRS_9121 = 3_000
    internal const val MIN_N_9121 = 60
    private val latest = ConcurrentHashMap<String, Map<String, Double>>()
    /** "feature|horizonMs" -> ring of (value, net). */
    private val pairs = ConcurrentHashMap<String, ArrayDeque<DoubleArray>>()

    /** MetaCognitionAI.recordFromScoreCard: [mint]'s latest unified components (name -> value). */
    fun note9121(mint: String, components: Map<String, Double>) {
        if (mint.isBlank() || components.isEmpty()) return
        if (latest.size >= KEEP_COINS_9121 && !latest.containsKey(mint)) latest.keys.firstOrNull()?.let { latest.remove(it) }
        latest[mint] = components
    }

    /** ResearchRows8877.precursor9049: the decision's scorer snapshot, or null when nothing scored the coin. */
    fun snapshot9121(mint: String): JSONObject? {
        val o = JSONObject()
        latest[mint]?.forEach { (k, v) -> if (v.isFinite()) o.put("u." + k.take(40), v) }
        try { com.lifecyclebot.v4.meta.LiquidityFragilityAI.getFragilityScoreFor(mint, "").takeIf { it.isFinite() }?.let { o.put("v4.fragility", it) } } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.cortex.Cortex7885.cachedEdge9121(mint)?.let { o.put("cortex.edge", it) } } catch (_: Throwable) {}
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
    fun observe9121(precursor: String, horizonMs: Long, net: Double) {
        if (precursor.isBlank() || !net.isFinite()) return
        val o = try { JSONObject(precursor) } catch (_: Throwable) { return }
        for ((f, v) in features9121(o)) {
            val ring = pairs.computeIfAbsent("$f|$horizonMs") { ArrayDeque() }
            synchronized(ring) { ring.addLast(doubleArrayOf(v, net)); while (ring.size > KEEP_PAIRS_9121) ring.removeFirst() }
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

    /** Every graded scorer at every horizon (n >= [MIN_N_9121]). */
    internal fun skills9121(): List<Skill9121> = pairs.entries.mapNotNull { (k, ring) ->
        val f = k.substringBeforeLast('|'); val h = k.substringAfterLast('|').toLongOrNull() ?: return@mapNotNull null
        skillOf9121(f, h, synchronized(ring) { ring.toList() })
    }

    /** V5.0.9122 — the graded values of [feature] at [horizonMs] (the combiner ranks a new value against them). */
    fun valuesOf9122(feature: String, horizonMs: Long): DoubleArray =
        pairs["$feature|$horizonMs"]?.let { r -> synchronized(r) { DoubleArray(r.size) { i -> r[i][0] } } } ?: DoubleArray(0)

    /** V5.0.9122 — every feature graded (or being graded) at [horizonMs]. */
    fun featuresAt9122(horizonMs: Long): List<String> = pairs.keys.filter { it.endsWith("|$horizonMs") }.map { it.substringBeforeLast('|') }

    /** The Cortex rebuild's read: [feature]'s rank IC at [horizonMs], or null when not yet graded. */
    fun icOf9121(feature: String, horizonMs: Long): Double? = pairs["$feature|$horizonMs"]?.let { r ->
        skillOf9121(feature, horizonMs, synchronized(r) { r.toList() })?.ic }

    fun statusLine9121(): String {
        val s = skills9121()
        if (s.isEmpty()) return "scorers9121{graded=0 waiting=${pairs.size} rule=every unified component, V4, Cortex and the stack's numbers graded by rank IC against each decision's own net at 1 h / 4 h / 24 h; n>=$MIN_N_9121}"
        val byH = s.groupBy { it.horizonMs }.toSortedMap()
        fun f(k: Skill9121) = "${k.feature}:ic${"%+.2f".format(java.util.Locale.US, k.ic)}/top${"%+.0f".format(java.util.Locale.US, k.topNet)}%/bot${"%+.0f".format(java.util.Locale.US, k.botNet)}%/hit${"%.0f".format(java.util.Locale.US, k.topHit25 * 100)}vs${"%.0f".format(java.util.Locale.US, k.allHit25 * 100)}%(n${k.n})"
        return "scorers9121{" + byH.entries.joinToString(" | ") { (h, l) ->
            val sorted = l.sortedByDescending { it.ic }
            "${h / 60_000}m best[${sorted.take(6).joinToString(" ") { f(it) }}] worst[${sorted.takeLast(4).joinToString(" ") { f(it) }}] inverted=${l.count { it.ic < -0.05 }}/${l.size}"
        } + "}"
    }

    internal fun resetForTest9121() { latest.clear(); pairs.clear() }
}
