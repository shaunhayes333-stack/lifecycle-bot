package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9593 — the position screen never shows a loss beyond the position's cost; the engine's own figures are untouched. */
class Aate9593DisplayFloorTest {
    @Test fun theScreenPercentageStopsAtMinusOneHundredAndTheEngineValueIsUnchanged() {
        val ui = File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        assertTrue(ui.contains("gainPct = if (basisTrusted) (view8078?.executablePnlPct ?: 0.0).coerceAtLeast(-100.0) else 0.0"))
        val engine = File("src/main/kotlin/com/lifecyclebot/engine/truth/PositionDisplayTruth8078.kt").readText()
        assertTrue("exits keep the exact executable figure", engine.contains("executablePnlPct = exitPnl?.let { it / costSol * 100.0 }"))
    }
}
