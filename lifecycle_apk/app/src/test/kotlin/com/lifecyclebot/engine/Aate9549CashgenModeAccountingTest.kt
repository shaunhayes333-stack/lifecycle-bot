package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9549CashgenModeAccountingTest {
    private fun source() = File("src/main/kotlin/com/lifecyclebot/v3/scoring/CashGenerationAI.kt").readText()

    @Test fun modeSwitchDoesNotWriteDailyResults() {
        val source = source()
        val switch = source.substringAfter("fun setTradingMode(").substringBefore("fun updateWalletBalance(")
        assertTrue(switch.contains("isPaperMode = isPaper"))
        assertFalse(source.contains("transferPaperLearningToLive("))
        assertFalse(switch.contains("DailyPnlSolBps.set("))
    }

    @Test fun settledCloseRoutesResultsByReceiptMode() {
        val source = source()
        val close = source.substringAfter("fun closePosition(").substringBefore("private fun recordSettledDeskCounters(")
        assertTrue(close.indexOf("SpecialistCloseProjection7858.settledOutcome(") in 0 until close.indexOf("recordSettledDeskCounters(isPaper, pnlSol)"))
        assertFalse(close.contains("dailyPnlSolBps.addAndGet("))
        val counters = source.substringAfter("private fun recordSettledDeskCounters(").substringBefore("fun getCurrentMode(")
        assertTrue(counters.contains("if (isPaper) paperDailyPnlSolBps else liveDailyPnlSolBps"))
        assertTrue(counters.contains("if (isPaper) paperDailyWins else liveDailyWins"))
        assertTrue(counters.contains("if (isPaper) paperDailyLosses else liveDailyLosses"))
        assertTrue(counters.contains("if (isPaper) paperWinStreak else liveWinStreak"))
        assertFalse(counters.contains("isPaperMode"))
    }
    @Test fun openingCountAndLogFollowTheRegisteredMode() {
        val open = source().substringAfter("fun openPosition(").substringBefore("fun hasPosition(")
        assertTrue(open.contains("(if (isPaper) paperDailyTradeCount else liveDailyTradeCount).incrementAndGet()"))
        assertFalse(open.contains("dailyTradeCount.incrementAndGet()"))
        assertFalse(open.contains("if (isPaperMode)"))
    }
}
