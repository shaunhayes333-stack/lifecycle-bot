package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerCapture8017
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9417 — LP waits are counted in the admission probe too; a held runner's entry falls back to its live fill price. */
class Aate9417LpWaitAndRunnerEntryTest {
    @Test fun theFillPrice() {
        assertEquals(0.5 / 1_000_000.0 * 200.0, RunnerCapture8017.fillPxUsd9417(0.5, 1_000_000.0, 200.0), 1e-15)
        assertTrue(RunnerCapture8017.fillPxUsd9417(0.0, 1.0, 200.0).isNaN())
        assertTrue(RunnerCapture8017.fillPxUsd9417(0.5, 1.0, 0.0).isNaN())
    }

    @Test fun theWiring() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        assertTrue(!g.contains("if (!probing8705()) try { com.lifecyclebot.engine.truth.LpStateRecord8725.noteLpWait9355"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradeVerifier.kt").readText().contains("RunnerCapture8017.noteFill9417(mint, solSpent / 1e9, ui,"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerCapture8017.kt").readText().contains("entryVsStart8017(entryPx9417(r, nowMs), r.startPx)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9417."))
    }
}
