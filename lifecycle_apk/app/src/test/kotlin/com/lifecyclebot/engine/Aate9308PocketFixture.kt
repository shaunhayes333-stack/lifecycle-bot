package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneGrade9077
import org.json.JSONObject

/** Complete synthetic witnessed paths, stamped by the production lane grader; no market peak becomes an exit. */
internal object Aate9308PocketFixture {
    fun stamp(row: JSONObject, markedNet: Double = row.optDouble("net", 30.0)): JSONObject {
        val design = LaneGrade9077.DESIGNS_9077[row.optString("lane").uppercase()] ?: return row
        val at = row.optLong("t")
        val cost = row.optDouble("cost", 3.0)
        row.put("cost", cost)
        val price = 1.0 + (markedNet + cost) / 100.0
        val points = ArrayList<Pair<Long, Double>>()
        points.add(at to 1.0)
        var elapsed = 30_000L
        while (elapsed < design.holdMs) { points.add(at + elapsed to price); elapsed += 30_000L }
        points.add(at + design.holdMs to price)
        return JSONObject(LaneGrade9077.stamp9077(row.toString()) { points })
    }
}
