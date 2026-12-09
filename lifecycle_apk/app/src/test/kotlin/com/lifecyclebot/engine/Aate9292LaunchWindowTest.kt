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

    /** V5.0.9346 — a busy launch's create is past the newest page: the history is walked back and only the window kept. */
    @Test fun aBusyLaunchIsWalkedBackToItsCreate9346() {
        val newest = JSONArray(); for (k in 0 until 1000) newest.put(row("n$k", 5000L - k))
        val kept = JSONArray()
        assertTrue(LaunchWindow9292.keepWindow9346(newest, 100, kept))
        assertEquals("one row after the window is all a later page leaves", 1, kept.length())
        val older = JSONArray().put(row("after", 103)).put(row("buy", 102)).put(row("failed", 101, JSONObject())).put(row("create", 100))
        assertTrue(LaunchWindow9292.keepWindow9346(older, 100, kept))
        assertEquals(listOf("create" to 100L, "buy" to 102L), LaunchWindow9292.bracket(kept, "create", 100))
        assertFalse(LaunchWindow9292.keepWindow9346(JSONArray().put(row("hole", 0)), 100, JSONArray()))
        assertEquals(1000, LaunchWindow9292.PAGE_9346)
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchWindow9292.kt").readText()
        assertTrue(src.contains("while (pages9346++ < MAX_PAGES_9346)") && src.contains("opts.put(\"before\", before)"))
        // unread facts do not hold a live runner pick; read facts and a too-young launch still do
        val e = com.lifecyclebot.engine.truth.LaunchEdge9275
        assertTrue(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.UNSEEN, true))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.UNSEEN, false))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.REPEAT_CREATOR, true))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.SNIPERS, true))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.TOO_YOUNG, true))
    }

    @Test fun aPromotionSaysWhatItEndedOn9346() {
        val f = com.lifecyclebot.engine.truth.PromoteFate9346
        f.resetForTest9346()
        assertEquals("HARD_REJECT:INTAKE_SAFETY_HARD_REJECT_41", f.fateOf9346("INTAKE_SAFETY_HARD_REJECT_4199:x", 1.0, 5000.0, 9000.0))
        assertEquals("NO_PRICE", f.fateOf9346(null, 0.0, 0.0, 0.0))
        assertEquals("DUST_OR_UNREAD", f.fateOf9346(null, 1e-8, 0.0, Double.NaN))
        assertEquals("INTAKE_REFUSED_PRICED", f.fateOf9346(null, 1e-8, 4000.0, 6000.0))
        f.note9346("LAUNCH_PRINTS_8942", "NO_PRICE"); f.note9346("HEARD_NUDGE_9079", "FAST_LANE")
        assertTrue(f.line9346().contains("LAUNCH_PRINTS>NO_PRICE=1") && f.line9346().contains("HEARD_NUDGE_9079>FAST_LANE=1"))
        f.resetForTest9346()
    }
}
