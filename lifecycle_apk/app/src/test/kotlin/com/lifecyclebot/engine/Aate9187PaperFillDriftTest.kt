package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9187 — a paper buy pays the measured live fill drift (owner, 2 Dec: paper must trade like live). */
class Aate9187PaperFillDriftTest {
    @Test fun theDriftIsTheMeasuredLiveFill() {
        assertEquals(15.84, ExecTrace9087.drift9187(5.8477831e-5, 6.7738555e-5)!!, 0.01)   // BUFFETT
        assertEquals(8.06, ExecTrace9087.drift9187(4.375081e-6, 4.727732e-6)!!, 0.01)      // Warren
        assertEquals(100.0, ExecTrace9087.drift9187(1.0, 9.0)!!, 0.0)
        assertNull(ExecTrace9087.drift9187(0.0, 1.0))
        val rows = (1..7).map { "MOONSHOT" to 4.0 } + (1..3).map { "SHITCOIN" to -2.0 }
        val m = ExecTrace9087.laneMeans9187(rows)
        assertFalse("a lane under 8 buys has no mean of its own", m.containsKey("MOONSHOT"))
        assertEquals((7 * 4.0 + 3 * -2.0) / 10.0, m["*"]!!, 1e-9)
        val m2 = ExecTrace9087.laneMeans9187(rows + ("MOONSHOT" to 12.0))
        assertEquals((7 * 4.0 + 12.0) / 8.0, m2["MOONSHOT"]!!, 1e-9)
        assertTrue(ExecTrace9087.laneMeans9187(emptyList()).isEmpty())
    }

    @Test fun wired() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        // superseded by V5.0.9189 — the drift prices a paper buy only without a quote; was "val effectivePrice = price * slippageMultiplier * (1.0 + liveDrift9187 / 100.0)"
        assertTrue(ex.contains("?: (price * slippageMultiplier * (1.0 + liveDrift9187 / 100.0))"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecTrace9087.kt").readText().contains("try { line9187() } catch"))
    }
}
