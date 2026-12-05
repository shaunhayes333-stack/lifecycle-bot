package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TruePathLabel9264
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9264 — each edge-dataset row also carries its coin's real path from the decision; the old label is unchanged. */
class Aate9264TruePathLabelTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theRealPathColumns() {
        val t0 = 1_800_000_000_000L
        val prints = listOf(t0 + 1000L to 1000.0, t0 + 2000L to 0.001, t0 + 6_000L to 1.0, t0 + 60_000L to 2.0, t0 + 120_000L to 1.6)
        val c = TruePathLabel9264.columns9264(prints, t0)
        val o = JSONObject("{\"net\":-4.0" + c + "}")
        assertEquals("the managed net: the print through the trail fills at +60 %, less 3 %", 57.0, o.getDouble("tpNet9264"), 1e-9)
        assertEquals(100.0, o.getDouble("tpPeak9264"), 1e-9)
        assertEquals(0.0, o.getDouble("tpLow9264"), 1e-9)
        assertEquals(3, o.getInt("tpPrints9264"))
        assertEquals("the old label is untouched", -4.0, o.getDouble("net"), 0.0)
    }

    @Test fun noPathNoColumns() {
        assertEquals("", TruePathLabel9264.columns9264(null, 1L))
        assertEquals("", TruePathLabel9264.columns9264(emptyList(), 1L))
        assertEquals("{\"a\":1}", TruePathLabel9264.withColumns9264("{\"a\":1}", ""))
        assertEquals("{\"a\":1,\"b\":2}", TruePathLabel9264.withColumns9264("{\"a\":1}", ",\"b\":2"))
    }

    @Test fun wired() {
        assertTrue(src("engine/truth/EdgeModel8537.kt").contains("TruePathLabel9264.withColumns9264(line, TruePathLabel9264.columnsFor9264(s.mint, s.atMs))"))
        assertTrue(src("engine/TradePath9074.kt").contains("TruePathLabel9264.statusLine9264()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 369. Every decision carries its real path (9264)"))
    }
}
