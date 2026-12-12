package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9453 §TRADING_FIRST — owner 12 Dec, "Yes, trading first": in LIVE, while the heap is short, the learning ticks, the
 * label clock, the chart library and the two advisors wait on LiveFirst9269's gaps; work that follows prices along a path is
 * held at most 30 s at a time; paper is unchanged.
 */
class Aate9453TradingFirstTest {
    @After fun reset() = LiveFirst9269.resetForTest9453()

    @Test fun pathWorkIsNeverHeldMoreThanThirtySeconds() {
        assertEquals(0L, LiveFirst9269.pathGapMs9453("NORMAL", 5_000L))
        assertEquals(30_000L, LiveFirst9269.pathGapMs9453("SOFT", 5_000L))
        assertEquals(30_000L, LiveFirst9269.pathGapMs9453("HARD", 5_000L))
        assertEquals(30_000L, LiveFirst9269.pathGapMs9453("CRITICAL", 5_000L))
        assertEquals("a slower job keeps its own period", 60_000L, LiveFirst9269.pathGapMs9453("HARD", 60_000L))
        // the 9269 gaps for the rest are unchanged
        assertEquals(LiveFirst9269.HARD_GAP_MS_9269, LiveFirst9269.gapMs9269("HARD", 60_000L))
    }

    @Test fun pathRunsAreCountedAndSpaced() {
        LiveFirst9269.resetForTest9453()
        assertTrue(LiveFirst9269.mayRunPath9453("P", 5_000L, nowMs = 1_000_000L, pressure = "HARD"))
        assertFalse(LiveFirst9269.mayRunPath9453("P", 5_000L, nowMs = 1_029_999L, pressure = "HARD"))
        assertTrue(LiveFirst9269.mayRunPath9453("P", 5_000L, nowMs = 1_030_000L, pressure = "HARD"))
        assertTrue(LiveFirst9269.mayRunPath9453("P", 5_000L, nowMs = 1_030_001L, pressure = "NORMAL"))
        assertTrue(LiveFirst9269.statusLine9269().contains("P{ran=3 held=1}"))
    }

    @Test fun paperIsNeverHeld() {
        LiveFirst9269.liveForTest9453 = false
        repeat(5) { assertFalse(LiveFirst9269.holds9453("ANY", 5_000L, path = true)) }
        repeat(5) { assertFalse(LiveFirst9269.holds9453("ANY", 5_000L, path = false)) }
    }

    @Test fun theWiring() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        val bs = src("engine/BotService.kt")
        val learning = bs.substringAfter("private fun dispatchLearningTicks8020(").substringBefore("if (learningTickInFlight8020.compareAndSet(false, true))")
        assertTrue(learning.contains("LabelClock8442.noteLoop8442(nowShadow7307)"))   // the label clock still hears the loop
        assertTrue(learning.contains("if (LiveFirst9269.holds9453(\"LEARNING_TICKS_8020\", 5_000L, path = true)) return"))
        assertTrue(bs.contains("if (loopCount % 12 == 0 && !prevCycleWasSlow6421 && !LiveFirst9269.holds9453(\"ADVISORS_6462\", 60_000L, path = false)) {"))
        val clock = src("engine/truth/LabelClock8442.kt").substringAfter("private fun beat8442()").substringBefore("ForwardReturnLabeler7731.tick(")
        assertTrue(clock.contains("holds9453(\"LABEL_CLOCK_8442\", PERIOD_MS_8442, path = true, nowMs = now)"))
        val chart = src("engine/chart/ChartLibraryBuilder7950.kt")
        assertTrue(chart.contains("holds9453(\"CHART_LIVE_LEARN_7954\", LIVE_LEARN_MS_7954, path = false)"))
        assertEquals(2, Regex("holds9453\\(\"CHART_LIBRARY_BUILD_7950\"").findAll(chart).count())
        // the unattributed allocation is metered where it runs
        for ((file, job) in listOf("network/HeliusWebSocket.kt" to "WS_HELIUS_9453", "network/HeliusEnhancedWS.kt" to "WS_HELIUS_ENHANCED_9453",
                "network/PumpFunWS.kt" to "WS_PUMPPORTAL_9453", "network/CurveTicks7968.kt" to "WS_CURVE_TICKS_9453",
                "network/ChainLaunchFeed8179.kt" to "WS_CHAIN_LAUNCH_9453", "network/GradTicks8018.kt" to "WS_GRAD_TICKS_9453",
                "network/DexScreenerWebSocket.kt" to "WS_DEXSCREENER_9453", "network/PumpFunWebSocket.kt" to "WS_PUMPFUN_9453",
                "engine/truth/LaunchHour8628.kt" to "LAUNCH_HOUR_WRITE_9453"))
            assertTrue(file, src(file).contains("AllocMeter9261.end9263(\"$job\", m9453)"))
        assertEquals(10L * 60_000L, AllocMeter9261.nextGapMs9453(0L))
        assertEquals(20L * 60_000L, AllocMeter9261.nextGapMs9453(1L))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9453."))
    }
}
