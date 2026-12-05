package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.LaunchWindow9292
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9292LaunchWindowTest {
    private fun row(sig: String, t: Long, err: Any = JSONObject.NULL) =
        JSONObject().put("signature", sig).put("blockTime", t).put("err", err)

    @Test fun aLostLaunchNeedsBothEndsAndEverySignatureInOrder() {
        val create = row("create", 100)
        val after = row("after", 103)
        val buy = row("buy", 102)
        val failed = row("failed", 101, JSONObject())
        assertEquals(listOf("create" to 100L, "buy" to 102L), LaunchWindow9292.bracket(JSONArray().put(after).put(buy).put(failed).put(create), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(buy).put(create), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(after).put(buy), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(after).put(buy).put(row("hole", 0)).put(create), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(buy).put(after).put(create), "create", 100))
    }
}
