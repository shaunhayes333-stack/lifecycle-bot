package com.lifecyclebot.engine

import com.lifecyclebot.perps.PerpsLiveDailyRisk9550 as Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AateAuditPerpsDailyRiskTest {
    private fun refusal(book: Risk, day: Long = 100L) = Risk.refusal(book.snapshot(day), 10_000L, 30, 15.0)

    @Test fun paperCannotTriggerOrCancelTheLiveLimits() {
        val book = Risk(Risk.Snapshot(100))
        repeat(40) { book.opened(100, isPaper = true) }
        book.closed(100, true, -4_000)
        assertEquals(Risk.Snapshot(100), book.snapshot(100))
        assertNull(refusal(book))
        repeat(29) { book.opened(100, isPaper = false) }
        book.closed(100, false, -1_499)
        assertNull(refusal(book))
        book.closed(100, false, -1)
        assertEquals("DAILY_LOSS_LIMIT", refusal(book))
        book.closed(100, true, 5_000)
        assertEquals("DAILY_LOSS_LIMIT", refusal(book))
        book.opened(100, false)
        assertEquals("DAILY_TRADE_LIMIT", refusal(book))
        book.rolledBack(100, 100, true)
        assertEquals("DAILY_TRADE_LIMIT", refusal(book))
        book.rolledBack(100, 100, false)
        assertEquals("DAILY_LOSS_LIMIT", refusal(book))
    }

    @Test fun restorationAndDayRolloverKeepLiveQuotaAndLegacyUncertaintySeparate() {
        val old = Risk(Risk.Snapshot(100, legacyUnattributed = true))
        assertEquals("LEGACY_DAILY_RISK_UNATTRIBUTED", refusal(old))
        // Close bookkeeping stays available even when new live entries are blocked.
        assertEquals(-200L, old.closed(100, false, -200).realizedBps)
        assertNull(refusal(old, 101))
        old.opened(101, false)
        old.rolledBack(101, 100, false)
        assertEquals(1, Risk(old.snapshot(101)).snapshot(101).opens)
    }

    @Test fun riskBookIsWiredToEntryAndExactCloseButNotHistoryReset() {
        val brain = File("src/main/kotlin/com/lifecyclebot/perps/PerpsTraderAI.kt").readText()
        val executor = File("src/main/kotlin/com/lifecyclebot/perps/PerpsExecutionEngine.kt").readText()
        assertTrue(brain.contains("if (!isPaper) liveRiskRefusal9550()"))
        assertTrue(brain.contains("if (!position.isPaper) updateLiveRisk9550"))
        assertTrue(brain.contains("legacyUnattributed = savedDay == currentDay"))
        assertTrue(!brain.substringAfter("fun resetDaily()").substringBefore("fun generateSignal(").contains("liveRisk9550"))
        assertTrue(executor.contains("liveRiskRefusal9550(maxTrades = maxTrades)"))
        assertTrue(executor.contains("entryBookRiskRefusalA09(isPaper)"))
        assertTrue(executor.contains("paperRiskPositionCount9550()"))
    }
}
