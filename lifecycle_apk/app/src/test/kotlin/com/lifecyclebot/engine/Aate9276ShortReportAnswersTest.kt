package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchEdge9275
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9276 — owner, 5 Dec 19:55: "unsure if it did what we wanted". The short (fallback) report carries the buy funnel, the
 * newest status lines inside a time budget and the buy-path labels; the launch edge names the door that stopped each coin it
 * would have passed.
 */
class Aate9276ShortReportAnswersTest {
    @Test fun theStatusLinesAreReadLazily() {
        val lazy = TradePath9074.newestLazy9276()
        assertEquals(lazy.size, TradePath9074.newest9245().size)
        assertTrue(lazy.size >= 20)
    }

    @Test fun theLaunchEdgeNamesWhatStoppedItsCoins() {
        LaunchEdge9275.resetForTest9275()
        assertTrue(LaunchEdge9275.statusLine9275().contains("passStoppedBefore9276{-}"))
    }

    @Test fun wired() {
        val ui = File("src/main/kotlin/com/lifecyclebot/ui/PipelineHealthActivity.kt").readText()
        assertTrue(ui.contains("appendLine(emergencyBuyPath9276(snap.labelCounts))"))
        assertTrue(ui.contains("com.lifecyclebot.engine.ToolkitSignalSheet.specialistCausalFunnel6600()"))
        assertTrue(ui.contains("com.lifecyclebot.engine.TradePath9074.newestLazy9276()"))
        val le = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchEdge9275.kt").readText()
        // superseded by V5.0.9277 — a passing launch is admitted past a learned refusal first; the rest are still counted
        assertTrue(le.contains("noteUpstream9276(ts.mint, c, d, nowMs); return d"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 382. The short report answers where the buys stopped (9276)"))
    }
}
