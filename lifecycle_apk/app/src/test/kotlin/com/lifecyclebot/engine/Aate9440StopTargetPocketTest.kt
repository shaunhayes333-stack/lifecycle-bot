package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.StopTargetPocket9440 as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9440 — each coin is replayed on the owner's exit (stop -12 % net at the observed crossing, take +T % net). */
class Aate9440StopTargetPocketTest {
    private val t = intArrayOf(30, 50, 100)
    @Test fun replayPerCoin() {
        assertEquals(100.0, P.replay9440(100, t, longArrayOf(5, 9, 20), 0L, Double.NaN, 3.0, -40.0), 0.0)
        assertEquals("target before the stop", 50.0, P.replay9440(50, t, longArrayOf(5, 9, 0), 30L, -20.0, 3.0, -40.0), 0.0)
        assertEquals("stop at the observed crossing less cost", -23.0, P.replay9440(100, t, longArrayOf(5, 9, 0), 30L, -20.0, 3.0, -40.0), 1e-9)
        assertTrue("a crossing without its mark is unknown", P.replay9440(100, t, longArrayOf(0, 0, 0), 30L, Double.NaN, 3.0, -40.0).isNaN())
        assertEquals("neither: the endpoint", -7.5, P.replay9440(100, t, longArrayOf(0, 0, 0), 0L, Double.NaN, 3.0, -7.5), 0.0)
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LanePocket8934.kt").readText()
        assertTrue(s.contains("try { StopTargetPocket9440.learn(o, lane, ResearchAsset9085.identity(o)"))
        assertTrue(s.contains("SetupBand9342.statusLine() + \" \" + StopTargetPocket9440.statusLine()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9440."))
    }
}
