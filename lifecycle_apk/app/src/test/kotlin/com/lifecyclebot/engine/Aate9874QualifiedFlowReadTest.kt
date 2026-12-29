package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.BuyTradeReads9760
import com.lifecyclebot.engine.truth.BuyTradeReads9760.Turn
import org.junit.Assert.*
import org.junit.Test

class Aate9874QualifiedFlowReadTest {
    @Test fun qualifiedMissingFlowUsesReservedTurnEvenWhenOrdinaryReadsAreFull() {
        val old = ChartDirection9607.askBuying9769
        val reads = BuyTradeReads9760(perMin = 1, workers = 1, buyingPerMin = 1)
        val missing = ChartDirection9607.Note(1000L, "unread", ChartDirection9607.NO_BUYERS_REASON_9735).apply {
            needsFlowRead9874 = true
        }
        try {
            assertEquals(Turn.START, reads.ask("ordinary", 1000L))
            assertEquals(Turn.FULL, reads.ask("qualified", 1000L))
            ChartDirection9607.askBuying9769 = { reads.ask(it, 1000L, buying = true) == Turn.START }
            assertTrue(ChartDirection9607.prioritizeFlowRead9874("qualified", missing, live = true, qualified = true))
            assertEquals(ChartDirection9607.NO_BUYERS_REASON_9735, missing.wait)
            assertFalse(ChartDirection9607.prioritizeFlowRead9874("repeat", missing, live = true, qualified = true))
        } finally { ChartDirection9607.askBuying9769 = old }
    }

    @Test fun observedWeakDemandAndPaperAndUnqualifiedCandidatesCannotUseReservedReads() {
        val old = ChartDirection9607.askBuying9769
        var asked = 0
        try {
            ChartDirection9607.askBuying9769 = { asked++; true }
            val weak = ChartDirection9607.Note(1000L, "thin", ChartDirection9607.NO_BUYERS_REASON_9735)
            val missing = ChartDirection9607.Note(1000L, "unread", ChartDirection9607.NO_BUYERS_REASON_9735).apply {
                needsFlowRead9874 = true
            }
            val red = ChartDirection9607.Note(1000L, "red", ChartDirection9607.RED_REASON_9607).apply {
                needsFlowRead9874 = true
            }
            assertFalse(ChartDirection9607.prioritizeFlowRead9874("weak", weak, true, true))
            assertFalse(ChartDirection9607.prioritizeFlowRead9874("paper", missing, false, true))
            assertFalse(ChartDirection9607.prioritizeFlowRead9874("unqualified", missing, true, false))
            assertFalse(ChartDirection9607.prioritizeFlowRead9874("red", red, true, true))
            assertEquals(0, asked)
        } finally { ChartDirection9607.askBuying9769 = old }
    }
}
