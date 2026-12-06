package com.lifecyclebot.engine.cortex

import org.json.JSONObject
import com.lifecyclebot.engine.truth.CoinGrades9286

/** Coordinates the native stack's observations of a single decision. All inputs must belong to this mint and time. */
object CortexCombiner9122 {
    internal fun grade(eligible: Boolean, forecast: Double?, priorNet: Double?, confirmedLive: Boolean): String = when {
        !eligible -> "NATIVE_WAIT"
        forecast == null || !forecast.isFinite() -> "FORECAST_UNKNOWN"
        forecast <= 0.0 -> "NO_FORECAST_EDGE"
        confirmedLive && priorNet != null && priorNet > 0.0 -> "CONFIRMED_LIVE_WIN"
        confirmedLive && priorNet != null && priorNet < 0.0 -> "PRIOR_LIVE_LOSS"
        else -> "NATIVE_READY"
    }

    internal fun comparable(entry: JSONObject, price: Double, liq: Double, cap: Double): Boolean {
        fun near(key: String, current: Double, factor: Double): Boolean {
            val old = entry.optDouble(key)
            return old.isFinite() && old > 0 && current.isFinite() && current > 0 && current / old in (1.0 / factor)..factor
        }
        return near("entryPrice",price,1.1) && near("entryLiq",liq,1.25) && near("entryMcap",cap,1.25)
    }

    private data class Review(val mode: String, val mint: String, val lane: String, val setup: String)
    private data class Ticket(val at: Long, val position: String)
    private val reviews = LinkedHashMap<Review,Ticket>()
    fun clearReview(mode: String, mint: String, lane: String, at: Long) = synchronized(reviews) {
        reviews.entries.removeAll { it.key.mode == mode && it.key.mint == mint && it.key.lane == lane && it.value.at <= at }
    }

    fun review(mode: String, mint: String, lane: String, setup: String, at: Long, grade: String, position: String = "") = synchronized(reviews) {
        reviews.entries.removeAll { at - it.value.at > 15_000L }
        val k = Review(mode,mint,lane,setup)
        if ((reviews[k]?.at ?: Long.MIN_VALUE) > at) return@synchronized
        if (grade == "CONFIRMED_LIVE_WIN") {
            reviews[k] = Ticket(at,position)
            if (reviews.size > 256) reviews.remove(reviews.keys.first())
        } else reviews.remove(k)
        Unit
    }
    fun reviewMints(mode: String, now: Long): Set<String> = synchronized(reviews) {
        reviews.entries.filter { it.key.mode == mode && now - it.value.at in 0L..15_000L }.mapTo(mutableSetOf()) { it.key.mint }
    }

    /** Persist scheduling attribution only when a coin actually moves. Native priority is computed once by the caller. */
    fun order(mode: String, at: Long, candidates: List<Pair<String,Double>>): List<String> {
        val active = synchronized(reviews) { reviews.filter { it.key.mode == mode && at - it.value.at in 0L..15_000L } }
        val baseline = candidates.sortedByDescending { it.second }.map { it.first }
        if (active.isEmpty()) return baseline
        val mints = active.keys.mapTo(HashSet()) { it.mint }
        val ordered = candidates.sortedByDescending { it.second + if (it.first in mints) 30.0 else 0.0 }.map { it.first }
        for ((key,ticket) in active) {
            val from = baseline.indexOf(key.mint)
            val to = ordered.indexOf(key.mint)
            if (from >= 0 && to >= 0 && from != to) {
                CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(key.mint,mode,key.lane,key.setup),ticket.at,
                    "QUEUE_CHANGED",at.toString(),at,JSONObject().put("priorPosition",ticket.position).put("scheduledAt",at)
                        .put("nativeRank",from + 1).put("scheduledRank",to + 1).toString()))
            }
        }
        return ordered
    }

    fun read(p: JSONObject): String {
        if (p.optString("assetId").isBlank() || p.optString("lane").isBlank() || p.optLong("atMs") <= 0L) return "UNKNOWN"
        val native = p.optJSONObject("sc9121") ?: return "NATIVE_UNKNOWN"
        if (!native.has("native.eligible")) return "NATIVE_UNKNOWN"
        return grade(native.optInt("native.eligible") == 1, p.optDouble("pred"), null, false)
    }

    fun statusLine9122() = "cortex9122{permanent full-mint decisions; V3/V4 and native signals; graph=" +
        Cortex7885.graphMode8684(System.getProperty("aate.cortexVoterGraph8623")) + "} " + CoinGrades9286.storeStatus()
}
