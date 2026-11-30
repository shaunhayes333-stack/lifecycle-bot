package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PocketFunnel9125
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9125 — each winning-pocket coin is followed from decision to execution and its first stop is named. */
class Aate9125PocketFunnelTest {
    private val f = PocketFunnel9125

    @Test fun thePocketIsTheMeasuredOne() {
        assertTrue(f.inPocket9125(8_700.0, 35.0, 2.1))
        assertFalse(f.inPocket9125(8_699.0, 35.0, 2.1)); assertFalse(f.inPocket9125(9_000.0, 34.9, 3.0)); assertFalse(f.inPocket9125(9_000.0, 40.0, Double.NaN))
    }

    @Test fun eachCoinIsCountedAtEveryStepItReachedAndItsFirstStopKept() {
        f.resetForTest9125()
        try {
            val t = System.currentTimeMillis()
            f.decision9125("A", 20_000.0, 50.0, 3.0, t); f.decision9125("B", 20_000.0, 50.0, 3.0, t); f.decision9125("C", 20_000.0, 50.0, 3.0, t)
            f.decision9125("OUT", 100.0, 50.0, 3.0, t)
            f.admission9125("A", "ADMIT", "OK"); f.fdg9125("A", true, null); f.stage9125("A", "TICKET"); f.stage9125("A", "EXEC")
            f.admission9125("B", "ADMIT", "OK"); f.fdg9125("B", false, "CORTEX_THIN:x"); f.fdg9125("B", false, "LATER")
            f.admission9125("C", "REFUSE", "SAFETY_REFUSED_8136")
            f.admission9125("OUT", "ADMIT", "OK")
            val line = f.statusLine9125(t)
            assertTrue(line, line.contains("seen 3 -> admitted 2 -> fdgAllowed 1 -> ticket 1 -> executed 1"))
            assertTrue(line.contains("FDG:CORTEX_THIN=1") && line.contains("ADMISSION:REFUSE:SAFETY_REFUSED_8136=1") && !line.contains("LATER"))
            assertEquals(listOf(3, 2, 1, 1, 1), f.funnel9125(listOf(4, 1, 0)).toList())
        } finally { f.resetForTest9125() }
    }

    @Test fun wired() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        assertTrue(src("engine/truth/ForwardReturnLabeler7731.kt").contains("PocketFunnel9125.decision9125(it.mint, e.raw.liq, e.raw.v3, e.pred, nowMs)"))
        val d = src("engine/DecisionEpisode8535.kt")
        assertTrue(d.contains("PocketFunnel9125.admission9125(mint, terminal, reason)") && d.contains("PocketFunnel9125.fdg9125(mint, allow, reason)") && d.contains("PocketFunnel9125.stage9125(mint, stage)"))
        assertTrue(src("engine/TradePath9074.kt").contains("PocketFunnel9125.statusLine9125()"))
    }
}
