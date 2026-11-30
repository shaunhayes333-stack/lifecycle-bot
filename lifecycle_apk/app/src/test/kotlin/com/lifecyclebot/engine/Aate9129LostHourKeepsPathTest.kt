package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchFollow8884
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9129 — a decision whose hour mark was lost keeps the path the labeler observed before it was lost. */
class Aate9129LostHourKeepsPathTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theObservedHourRidesTheLostRow() {
        val o = ResearchFollow8884.observed9129(42.0, -8.0, "{\"dip\":-8,\"tPeakS\":1500,\"gb5\":null}")!!
        assertEquals(42.0, o.peakPct, 0.0); assertEquals(-8.0, o.minPct, 0.0)
        assertTrue(o.path.contains("\"tPeakS\":1500"))
        assertNull("nothing observed, nothing carried", ResearchFollow8884.observed9129(Double.NaN, Double.NaN, ""))
        assertEquals("a malformed path is not written", "", ResearchFollow8884.observed9129(1.0, 0.0, "dip=1")!!.path)
        val w = ResearchFollow8884.Wait8884(1L, "M9129", "MOONSHOT", true, "S", "X", 0.0, 0.0, 1.0, 10_000.0, 5.0, 1.0, "LOSTMARK8983/R", 0, true)
        w.observedPath9129 = "{\"dip\":-8,\"tPeakS\":1500,\"gb5\":null}"
        val back = ResearchFollow8884.decode8884(ResearchFollow8884.encode8884(w))!!
        assertEquals("the path survives the wait's persistence", w.observedPath9129, back.observedPath9129)
        val lab = src("engine/truth/ForwardReturnLabeler7731.kt")
        assertTrue(lab.contains("observed9129 = if (o.lastAcceptedMark8395 == null && o.peakAtMs7955 <= o.atMs) null"))
        val f = src("engine/truth/ResearchFollow8884.kt")
        assertTrue(f.contains("path = if (w.hour8983) w.observedPath9129 else \"\","))
        assertTrue(f.contains("peakPct8973 = observed9129?.peakPct ?: Double.NaN, minPct8973 = observed9129?.minPct ?: Double.NaN, hour8983 = true,"))
    }
}
