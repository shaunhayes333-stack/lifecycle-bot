package com.lifecyclebot.engine.cortex

import org.json.JSONObject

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
    private val reviews = LinkedHashMap<Review,Long>()
    fun review(mode: String, mint: String, lane: String, setup: String, at: Long, grade: String) = synchronized(reviews) {
        reviews.entries.removeAll { at - it.value > 15_000L }
        val k = Review(mode,mint,lane,setup)
        if (grade == "CONFIRMED_LIVE_WIN") {
            reviews[k] = at
            if (reviews.size > 256) reviews.remove(reviews.keys.first())
        } else reviews.remove(k)
        Unit
    }
    fun reviewMints(mode: String, now: Long): Set<String> = synchronized(reviews) {
        reviews.entries.filter { it.key.mode == mode && now - it.value in 0L..15_000L }.mapTo(mutableSetOf()) { it.key.mint }
    }

    fun read(p: JSONObject): String {
        if (p.optString("assetId").isBlank() || p.optString("lane").isBlank() || p.optLong("atMs") <= 0L) return "UNKNOWN"
        val native = p.optJSONObject("sc9121") ?: return "NATIVE_UNKNOWN"
        if (!native.has("native.eligible")) return "NATIVE_UNKNOWN"
        return grade(native.optInt("native.eligible") == 1, p.optDouble("pred"), null, false)
    }

    fun statusLine9122() = "cortex9122{permanent full-mint decisions; V3/V4 and native signals; graph=" +
        Cortex7885.graphMode8684(System.getProperty("aate.cortexVoterGraph8623")) + "}"
}
