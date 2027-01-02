package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.PathCompletion9308
import com.lifecyclebot.engine.truth.RunnerHunter9230
import com.lifecyclebot.engine.truth.RunnerRouteQuotes8853
import com.lifecyclebot.engine.truth.RunnerStudy8852
import com.lifecyclebot.engine.truth.ScalpExit8351
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate10018FocusedOverhaulTest {
    private val chart = ChartDirection9607
    private val wait = ChartDirection9607.REASON_9607

    @Test fun firstPullbackIsExemptButTheSixtySecondCapBinds() {
        assertNull(chart.effectiveWait10018(wait, "FIRST_PULLBACK", 2.0, 0.5))
        assertNotNull(chart.effectiveWait10018(wait, "FIRST_PULLBACK", 2.0, 0.49))
        assertNotNull(chart.effectiveWait10018(wait, "FIRST_PULLBACK", -1.0, 0.9))
        assertNotNull(chart.effectiveWait10018(wait, "BREAKOUT", 2.0, 0.9))
        assertNull(chart.extensionWait10018(35.0, false, 60_000L))
        val cap = chart.extensionWait10018(35.1, false, 60_000L)
        assertEquals(ChartDirection9607.EXTENDED_REASON_10018, cap)
        assertEquals(cap, chart.effectiveWait10018(cap, "FIRST_PULLBACK", 2.0, 1.0))
    }

    @Test fun anArmedRunnerInsideFifteenSecondsEscapesTheCapOnly() {
        assertNull(chart.extensionWait10018(60.0, true, 15_000L))
        assertNotNull(chart.extensionWait10018(60.0, true, 15_001L))
        assertNotNull(chart.extensionWait10018(60.0, false, 1_000L))
    }

    @Test fun greenFloorArmsOnlyFromEightPercentNet() {
        assertTrue(LiveProfitLock9499.armed10018(1.5, 7.9).isNaN())
        assertEquals(1.5, LiveProfitLock9499.armed10018(1.5, 8.0), 1e-9)
        assertTrue(LiveProfitLock9499.armed10018(Double.NaN, 1.0).isNaN())
    }

    @Test fun moonbagTrailTiers() {
        assertTrue(LiveProfitLock9499.moonbagTrail10018(9.9).isNaN())
        assertEquals(0.12, LiveProfitLock9499.moonbagTrail10018(10.0), 0.0)
        assertEquals(0.12, LiveProfitLock9499.moonbagTrail10018(24.9), 0.0)
        assertEquals(0.18, LiveProfitLock9499.moonbagTrail10018(25.0), 0.0)
        assertEquals(0.25, LiveProfitLock9499.moonbagTrail10018(80.0), 0.0)
        assertEquals(((1.0 + 0.5) * 0.82 - 1.0) * 100.0, LiveProfitLock9499.moonbagFloor10018(50.0), 1e-9)
        assertEquals(0.5, LiveProfitLock9499.MOONBAG_SELL_FRACTION_10018, 0.0)
    }

    @Test fun scalpHardStopIsCappedAtEighteenPercent() {
        assertEquals("SCALP_HARD_STOP_8351", ScalpExit8351.decide8351(-18.0, 0.0, 1_000L, 0, 60.0, 2.5)?.second)
        assertNull(ScalpExit8351.decide8351(-17.0, 0.0, 1_000L, 0, 60.0, 2.5))
    }

    @Test fun runnerFastPathBypassesOnlyWhenArmedSafeAndSized() {
        val h = RunnerHunter9230
        assertTrue(h.fastPathBypass10018("COPY_WAIT_OWN_FACTS_9844", true, true, true))
        assertTrue(h.fastPathBypass10018("LIVE_STAGE_UNREAD_8711", true, true, true))
        assertFalse(h.fastPathBypass10018("COPY_WAIT_OWN_FACTS_9844", false, true, true))
        assertFalse(h.fastPathBypass10018("LIVE_STAGE_UNREAD_8711", true, false, true))
        assertFalse(h.fastPathBypass10018("LIVE_STAGE_UNREAD_8711", true, true, false))
        val weak = listOf("FORWARD_COMPONENT_NEGATIVE=pWin=0.2 E=-1 n=12")
        assertTrue(h.fastPathBypass10018("BRAIN_CONSENSUS_VETO", true, true, true, weak))
        assertFalse(h.fastPathBypass10018("BRAIN_CONSENSUS_VETO", true, true, true,
            listOf("FORWARD_COMPONENT_NEGATIVE=pWin=0.2 E=-1 n=30")))
        assertFalse(h.fastPathBypass10018("BRAIN_CONSENSUS_VETO", true, true, true, weak + "RUG_RISK"))
        assertFalse(h.fastPathBypass10018("BRAIN_CONSENSUS_VETO", true, true, true))
    }

    @Test fun runnerStudySkipsJupiterOnCurveAndCapsActive() {
        assertFalse(RunnerStudy8852.jupiterQuoteAllowed("pump.curve"))
        assertTrue(RunnerStudy8852.jupiterQuoteAllowed("raydium"))
        assertEquals(15, RunnerStudy8852.MAX_ACTIVE)
    }

    @Test fun quoteBreakerOpensAfterThreeFailuresForSixtySeconds() {
        RunnerRouteQuotes8853.resetForTest()
        assertEquals(3, RunnerRouteQuotes8853.BREAKER_FAILURES)
        RunnerRouteQuotes8853.recordOutcome(false, 1_000L)
        RunnerRouteQuotes8853.recordOutcome(false, 1_000L)
        assertFalse(RunnerRouteQuotes8853.breakerOpen(1_001L))
        RunnerRouteQuotes8853.recordOutcome(false, 1_000L)
        assertTrue(RunnerRouteQuotes8853.breakerOpen(60_999L))
        assertFalse(RunnerRouteQuotes8853.breakerOpen(61_000L))
        RunnerRouteQuotes8853.resetForTest()
    }

    @Test fun observedCompletionRejectsNoTapeWrongUnitAndWideGap() {
        val p = PathCompletion9308
        assertTrue(p.acceptsDelta("TAPE", "SOL_PER_TOKEN", 120_000L))
        assertFalse(p.acceptsDelta("NO_TAPE", "SOL_PER_TOKEN", 1_000L))
        assertFalse(p.acceptsDelta("TAPE", "SOL_PER_TOKEN", 120_001L))
        assertFalse(p.acceptsDelta("TAPE", "USD_PER_TOKEN", 1_000L))
        val usd = listOf(1L to 200.0, 2L to 400.0)
        assertEquals(listOf(1L to 2.0, 2L to 4.0), p.toSolPerToken(usd, "USD_PER_TOKEN", 100.0))
        assertNull(p.toSolPerToken(usd, "USD_PER_TOKEN", 0.0))
        assertNull(p.toSolPerToken(usd, "MYSTERY", 100.0))
    }

    @Test fun collapsedChainClocksAreRestampedFromReceiptsOnlyWithTenOrderedPrints() {
        val prints = (1..10).map { 5_000L to 1.0 + it / 100.0 }
        val receipts = (1..10).map { 10_000L + it * 100L }
        assertEquals(receipts, PathCompletion9308.restampFromReceipts(prints, receipts)?.map { it.first })
        assertNull(PathCompletion9308.restampFromReceipts(prints.take(9), receipts.take(9)))
    }
}
