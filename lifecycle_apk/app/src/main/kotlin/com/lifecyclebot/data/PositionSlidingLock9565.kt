package com.lifecyclebot.data

import org.json.JSONObject
import kotlin.math.abs

/** Same-lot, LIVE-only checkpoint. Deliberately has no queued trigger, lease, or signature. */
data class PositionSlidingLock9565(
    val mint: String,
    val positionId: String,
    val entryTimeMs: Long,
    val lane: String,
    val forecastSlide: Boolean,
    val floorPct: Double = Double.NaN,
    val floorMarkAtMs: Long = 0L,
    val unitCost: Double = Double.NaN,
) {
    fun matches(m: String, pid: String, entry: Long, entryLane: String): Boolean =
        m.isNotBlank() && pid.isNotBlank() && entry > 0 && entryLane.isNotBlank() &&
            mint == m && positionId == pid && entryTimeMs == entry && lane == entryLane

    private fun hasFloor(): Boolean = floorPct.isFinite() && floorPct > 0.0 &&
        floorMarkAtMs >= entryTimeMs && unitCost.isFinite() && unitCost > 0.0

    fun sameFloorBasis(denominator: Double, peak: Double): Boolean = hasFloor() &&
        denominator.isFinite() && denominator > 0.0 &&
        abs(unitCost - denominator) <= maxOf(unitCost, denominator) * 1e-9 &&
        peak.isFinite() && floorPct < peak

    fun floorForNewMark(at: Long, denominator: Double, peak: Double): Double? =
        floorPct.takeIf { at > floorMarkAtMs && sameFloorBasis(denominator, peak) }

    fun toJson9565(): JSONObject? =
        if (!matches(mint, positionId, entryTimeMs, lane) || (!forecastSlide && !hasFloor())) null
        else JSONObject().apply {
            put("schema", 1); put("mint", mint); put("positionId", positionId); put("entryTimeMs", entryTimeMs)
            put("lane", lane); put("forecastSlide", forecastSlide)
            if (hasFloor()) { put("floorPct", floorPct); put("floorMarkAtMs", floorMarkAtMs); put("unitCost", unitCost) }
        }

    companion object {
        fun fromJson9565(j: JSONObject?): PositionSlidingLock9565? {
            if (j == null || j.optInt("schema", 0) != 1) return null
            val row = PositionSlidingLock9565(j.optString("mint"), j.optString("positionId"), j.optLong("entryTimeMs"),
                j.optString("lane"), j.optBoolean("forecastSlide"), j.optDouble("floorPct", Double.NaN),
                j.optLong("floorMarkAtMs"), j.optDouble("unitCost", Double.NaN))
            return row.takeIf { it.matches(it.mint, it.positionId, it.entryTimeMs, it.lane) && (it.forecastSlide || it.hasFloor()) }
        }
    }
}
