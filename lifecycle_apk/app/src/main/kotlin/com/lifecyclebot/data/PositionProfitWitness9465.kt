package com.lifecyclebot.data

import org.json.JSONObject

/** Optional checkpoint evidence written by the existing verified peak ratchet, never by a display or exit reader.
 * This is a typed comparison window, not a replacement for historical peakGainPct or the actual raw price high.
 * A restored record is inert until a fresh exact-lot canonical view proves its denominator again. */
data class PositionProfitWitness9465(
    val mint: String,
    val positionId: String,
    val entryTimeMs: Long,
    val returnBasis: String,
    val denominator: Double,
    val peakPct: Double,
    val markAtMs: Long,
    /** Actual raw USD values witnessed by the accepted mark; never reconstructed from economic return. */
    val rawEntryUsd: Double = Double.NaN,
    val rawHighUsd: Double = Double.NaN,
) {
    fun valid9465(): Boolean = mint.isNotBlank() && positionId.isNotBlank() && entryTimeMs > 0L &&
        (returnBasis == "NET_SOL_ON_COST" || returnBasis == "TOKEN_PRICE_RETURN") && denominator.isFinite() && denominator > 0.0 &&
        peakPct.isFinite() && markAtMs >= entryTimeMs

    fun hasRawPrice9465(): Boolean = rawEntryUsd.isFinite() && rawEntryUsd > 0.0 && rawHighUsd.isFinite() && rawHighUsd > 0.0

    fun toJson9465(): JSONObject? = if (!valid9465()) null else JSONObject().apply {
        put("schema", 1); put("mint", mint); put("positionId", positionId); put("entryTimeMs", entryTimeMs)
        put("returnBasis", returnBasis); put("denominator", denominator); put("peakPct", peakPct); put("markAtMs", markAtMs)
        if (hasRawPrice9465()) { put("rawEntryUsd", rawEntryUsd); put("rawHighUsd", rawHighUsd) }
    }

    companion object {
        fun fromJson9465(json: JSONObject?): PositionProfitWitness9465? {
            if (json == null || json.optInt("schema", 0) != 1) return null
            return PositionProfitWitness9465(json.optString("mint", ""), json.optString("positionId", ""),
                json.optLong("entryTimeMs", 0L), json.optString("returnBasis", ""),
                json.optDouble("denominator", Double.NaN), json.optDouble("peakPct", Double.NaN),
                json.optLong("markAtMs", 0L), json.optDouble("rawEntryUsd", Double.NaN),
                json.optDouble("rawHighUsd", Double.NaN)).takeIf { it.valid9465() }
        }
    }
}
