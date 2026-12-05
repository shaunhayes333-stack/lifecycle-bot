package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TruePathLabel9264
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9266 — each decision's real path is read once its hour has passed (9264 read it at label time, 5-15 min in). */
class Aate9266TruePathFullHourTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val mint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"

    @Test fun aDecisionIsReadOnlyAfterItsHour() {
        TruePathLabel9264.resetForTest9266()
        try {
            val t0 = 1_800_000_000_000L
            TruePathLabel9264.queue9266(mint, t0)
            TruePathLabel9264.queue9266(mint, t0)   // the same decision from a second lane: one entry
            val prints = listOf(t0 + 6_000L to 1.0, t0 + 60_000L to 2.0, t0 + 120_000L to 1.6, t0 + 50 * 60_000L to 0.5)
            var asked = 0L
            val got = ArrayList<String>()
            TruePathLabel9264.drain9266(t0 + 30 * 60_000L, { _, _, to -> asked = to; prints }) { got.addAll(it) }
            assertTrue("not read before its hour", got.isEmpty())
            TruePathLabel9264.drain9266(t0 + 62 * 60_000L, { _, _, to -> asked = to; prints }) { got.addAll(it) }
            assertEquals(1, got.size)
            assertEquals("the read covers the full hour", t0 + 60 * 60_000L, asked)
            val o = JSONObject(got[0])
            assertEquals(mint, o.getString("mint"))
            assertEquals(t0, o.getLong("t"))
            assertEquals("the trail fills at +60 %, less 3 %", 57.0, o.getDouble("tpNet9266"), 1e-9)
            assertEquals("the low 50 min in is inside the hour", -50.0, o.getDouble("tpLow9266"), 1e-9)
            assertEquals(4, o.getInt("tpPrints9266"))
        } finally { TruePathLabel9264.resetForTest9266() }
    }

    @Test fun noPathNoLine() {
        assertEquals("", TruePathLabel9264.line9266(mint, 1L, ""))
        assertEquals("the inline columns keep their names", true, TruePathLabel9264.columns9264(
            listOf(6_000L to 1.0, 60_000L to 1.1), 0L).contains("tpNet9264"))
    }

    @Test fun wired() {
        assertTrue(src("engine/truth/EdgeModel8537.kt").contains("try { TruePathLabel9264.queue9266(s.mint, s.atMs) } catch (_: Throwable) {}"))
        assertTrue(src("ui/ReportCopyDialog8198.kt").contains("com.lifecyclebot.engine.truth.TruePathLabel9264.export9266(app.cacheDir)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 372. The real path is read after it happened (9266)"))
    }
}
