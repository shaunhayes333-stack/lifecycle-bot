package com.lifecyclebot.engine.truth

import org.json.JSONObject

/** The parent permanent event owns full mint, execution mode, lane, setup, decision, horizon and observation.
 * Record each dimension independently. No process-wide firstSight hash or retained map. */
internal object SetupContext9472 {
    private val missing = setOf("", "NA", "NONE", "NO_TRIGGER", "NO_SETUP", "UNKNOWN")
    fun from(row: JSONObject, mint: String, managed: Boolean): JSONObject? {
        if (mint.isBlank() || row.optString("setup").trim().uppercase() in missing) return null
        val d = LaneGrade9077.DESIGNS_9077[row.optString("lane").uppercase()] ?: return null
        if (row.optLong("horizonMs") != LaneGrade9077.recordHorizonMs9077(d.holdMs)) return null
        val p = row.optJSONObject("precursor9049")?.takeIf { it.optInt("v") == 1 && it.optString("assetId") == mint &&
            it.optString("lane") == row.optString("lane") && it.optLong("atMs") == row.optLong("t") }
        val age = row.optDouble("age").takeIf { it.isFinite() } ?: p?.optDouble("age") ?: Double.NaN
        val fields = JSONObject()
        fun zone(name: String, index: Int) { if (index >= 0) fields.put(name, index) }
        zone("cap", SetupBand9342.zone(row.optDouble("mcap")))
        zone("liq", SetupBand9342.liqZone(row.optDouble("liq")))
        zone("age", SetupBand9342.ageZone(age))
        val mode = SetupBand9342.modeKey9347(row.optString("mode9347"))
        if (mode.isNotBlank() && mode !in missing && mode != "NULL") fields.put("style", mode)
        if (fields.length() == 0) return null
        return JSONObject().put("fields", fields).put("design", d.tag()).put("basis", PathCompletion9308.BASIS)
            .put("managed", managed).put("executed", false)
    }
}
