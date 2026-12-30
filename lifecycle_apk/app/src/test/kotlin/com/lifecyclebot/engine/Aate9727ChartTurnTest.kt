package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartTurn9727
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** V5.0.9727 — a coin its own chart refused is judged again on the trade that turns its chart green, not on the next pass. */
class Aate9727ChartTurnTest {
    private val woken = mutableListOf<String>()
    private val t0 = 1_000_000L
    private val green = { _: String, _: Long -> true }
    private val red = { _: String, _: Long -> false }

    @Before fun setUp() { ChartTurn9727.resetForTest(); woken.clear(); ChartTurn9727.dispatchGreen = { m, wake -> woken += "$m ${wake.key}"; wake.taken() } }
    @After fun tearDown() = ChartTurn9727.resetForTest()

    @Test fun theTradeThatTurnsTheChartWakesTheCoinOncePerRefusal() {
        ChartTurn9727.refused("A", "CHART_NOT_GREEN_9607_RED", t0)
        assertFalse(ChartTurn9727.onTrade("A", t0 + 2_000L, red))
        assertTrue(ChartTurn9727.onTrade("A", t0 + 3_000L, green))
        assertFalse("one refusal buys one wake", ChartTurn9727.onTrade("A", t0 + 4_000L, green))
        ChartTurn9727.refused("A", "CHART_NOT_GREEN_9607_STALLED_AT_HIGH", t0 + 5_000L)
        assertTrue(ChartTurn9727.onTrade("A", t0 + 7_000L, green))
        assertEquals(2, woken.toSet().size)
    }

    @Test fun aCoinNobodyRefusedOrThatWasAdmittedIsNeverWoken() {
        assertFalse(ChartTurn9727.onTrade("B", t0, green))
        ChartTurn9727.refused("B", "CHART_NOT_GREEN_9607_RED", t0)
        ChartTurn9727.admitted("B")
        assertFalse(ChartTurn9727.onTrade("B", t0 + 5_000L, green))
        assertTrue(woken.isEmpty())
    }

    @Test fun intermediateAdmissionCannotResetTheWakeBudget() {
        var t = t0
        repeat(ChartTurn9727.MAX_WAKES) {
            ChartTurn9727.refused("bounded", "LIFE_SPENT_9603", t)
            t += 2_000L
            assertTrue(ChartTurn9727.onTrade("bounded", t, green))
            ChartTurn9727.admitted("bounded")
            t += 2_000L
        }
        ChartTurn9727.refused("bounded", "LIFE_SPENT_9603", t)
        assertFalse(ChartTurn9727.onTrade("bounded", t + 2_000L, green))
    }

    @Test fun aSafetyRefusalIsNotAnsweredByAGreenChart() {
        for (r in listOf("SAFETY_REFUSED_8136", "STRUCTURAL_RISK_8136", "MAYHEM_MODE_7943", "DATA_INCOMPLETE_DEFER_8136", null, ""))
            assertFalse("$r", ChartTurn9727.answerable(r))
        for (r in listOf("CANDIDATE_ADMISSION_8136_CHART_NOT_GREEN_9607_RED", "LIFE_SPENT_9603_FRESH_TOP_FADING_9606", "MANDATE_MOVE_SPENT_9526"))
            assertTrue(r, ChartTurn9727.answerable(r))
    }

    @Test fun wakesAreCappedPerCoinAndAnOldRefusalLapses() {
        var t = t0
        var n = 0
        repeat(12) { ChartTurn9727.refused("C", "LIFE_SPENT_9603", t); t += 2_000L; if (ChartTurn9727.onTrade("C", t, green)) n++ }
        assertEquals(ChartTurn9727.MAX_WAKES, n)
        ChartTurn9727.refused("D", "LIFE_SPENT_9603", t0)
        assertFalse(ChartTurn9727.onTrade("D", t0 + ChartTurn9727.WINDOW_MS + 1L, green))
    }

    @Test fun aDensePrintStreamReadsTheTapeAtMostTwiceASecond() {
        ChartTurn9727.refused("E", "CHART_NOT_GREEN_9607_RED", t0)
        var reads = 0
        val counting = { _: String, _: Long -> reads++; false }
        for (i in 0 until 1_000) ChartTurn9727.onTrade("E", t0 + 1_000L + i, counting)
        assertEquals(2, reads)
    }
}

/** V5.0.9727 — a closed minute bar's "not turning up" yields to the coin's own newer trades; every other stage wait stands. */
class Aate9727StageTurnTest {
    @Test fun onlyTheWordsThatSayItHasNotTurnedYieldToATurn() {
        for (s in listOf("STILL_FALLING", "NOT_TURNING_UP", "NO_RECLAIM")) {
            assertTrue(s, com.lifecyclebot.engine.truth.TradePlan7739.turnAnswers9727(s, true))
            assertFalse(s, com.lifecyclebot.engine.truth.TradePlan7739.turnAnswers9727(s, false))
        }
        for (s in listOf("PULLBACK_TOO_DEEP", "CHASING_THE_HIGH", "EXTENDED_PAST_BASE", "UNRETRACED_IMPULSE", "SELL_DOMINANT_TAPE", null))
            assertFalse("$s", com.lifecyclebot.engine.truth.TradePlan7739.turnAnswers9727(s, true))
    }

    @Test fun aStageWaitIsJudgedAgainWhenTheCoinTurns() {
        assertTrue(ChartTurn9727.answerable("NO_PLAN_WAIT_7739:CURRENT_STAGE_NOT_TURNING_UP"))
        assertFalse("a coin with no plan for lack of bars waits for bars, not a turn", ChartTurn9727.answerable("NO_PLAN_WAIT_7739:TOO_FEW_BARS"))
    }
}
