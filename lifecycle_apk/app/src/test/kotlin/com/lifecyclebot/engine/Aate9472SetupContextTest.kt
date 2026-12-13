package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SetupContext9472
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9472SetupContextTest {
    private fun row() = JSONObject().put("mint", "Aa").put("setup", "IGNITION").put("t", 123L)
        .put("lane", "EXPRESS").put("horizonMs", 3_600_000L).put("mcap", 9000.0)
    @Test fun laterContextSurvivesAndUnknownIsNotFilled() {
        val r = row()
        val a = SetupContext9472.from(r, "Aa", false)!!
        val b = SetupContext9472.from(r.put("mcap", 10000.0).put("liq", 5001).put("age", 0)
            .put("mode9347", "breakout"), "Aa", true)!!
        assertFalse(a.getBoolean("managed"))
        assertFalse(a.getJSONObject("fields").has("liq"))
        assertEquals(1, a.getJSONObject("fields").getInt("cap"))
        val fields = b.getJSONObject("fields")
        assertEquals(2, fields.getInt("cap"))
        assertEquals(2, fields.getInt("liq"))
        assertEquals(0, fields.getInt("age"))
        assertEquals("BREAKOUT", fields.getString("style"))
        assertFalse(b.getBoolean("executed"))
    }
    @Test fun sameHashOrLaterClockCannotSupplyAge() {
        val p = JSONObject().put("v", 1).put("assetId", "BB").put("atMs", 123L).put("lane", "EXPRESS").put("age", 6)
        val r = row().put("precursor9049", p)
        fun fields() = SetupContext9472.from(r, "Aa", false)!!.getJSONObject("fields")
        assertFalse(fields().has("age"))
        p.put("assetId", "Aa").put("atMs", 124L)
        assertFalse(fields().has("age"))
        p.put("atMs", 123L)
        assertEquals(2, fields().getInt("age"))
    }
    @Test fun otherHorizonOrMissingSetupStaysSeparate() {
        assertNull(SetupContext9472.from(row().put("horizonMs", 900000L), "Aa", true))
        assertNull(SetupContext9472.from(row().put("setup", "NONE"), "Aa", false))
    }
}
