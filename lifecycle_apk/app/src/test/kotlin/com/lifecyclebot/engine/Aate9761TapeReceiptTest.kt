package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BuyTradeReads9760
import com.lifecyclebot.engine.truth.HeliusSwapCandles7819
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9761TapeReceiptTest {
    private fun source(file: String) = File("src/main/kotlin/com/lifecyclebot/engine/$file.kt").readText()

    @Test fun onlyNewTapeRowsCountAsHeard() {
        val h = HeliusSwapCandles7819
        assertEquals(0, h.tapeAnswer9761(0, 0))
        assertEquals(-1, h.tapeAnswer9761(1, 0))
        assertEquals(-1, h.tapeAnswer9761(1, 2))
        assertEquals(2, h.tapeAnswer9761(4, 2))
        val reads = BuyTradeReads9760()
        val at = 1_000_000L
        for (k in listOf("duplicate", "empty", "new")) {
            assertEquals(BuyTradeReads9760.Turn.START, reads.ask(k, at))
        }
        reads.finish("duplicate", at + 1, h.tapeAnswer9761(1, 0))
        reads.finish("empty", at + 1, h.tapeAnswer9761(0, 0))
        reads.finish("new", at + 1, h.tapeAnswer9761(4, 2))
        assertEquals(BuyTradeReads9760.Turn.FULL, reads.ask("duplicate", at + 2))
        assertEquals(BuyTradeReads9760.Turn.WAITING, reads.ask("empty", at + 2))
        assertEquals(BuyTradeReads9760.Turn.WAITING, reads.ask("new", at + 2))
        val handoff = source("truth/HeliusSwapCandles7819").substringAfter("private fun readTrades9760(").substringBefore("V5.0.8418")
        assertTrue(handoff.contains("val added = tapeBackfill8307(mint, prints, market)"))
        assertTrue(handoff.contains("return tapeAnswer9761(page.length(), added)"))
    }

    @Test fun aSecondBatchKeepsOriginalQueueTimeAndProviderIdentity() {
        val q = ProviderLanes8285
        val p = q.GECKO_8285
        val k = q.KIND_TRADES_8285
        val priority = ProviderLanes8285.Prio8285.BUY_WAITS
        q.resetForTests8285()
        try {
            q.enqueue8285(q.DEX_8285, q.KIND_PAIR_8285, "pair", priority, 1L)
            assertFalse(q.hasPendingTrades9761())
            repeat(17) { assertTrue(q.enqueue8285(p, k, "m$it", priority, 100L + it)) }
            assertEquals((0..15).map { "m$it" }, q.drain8285(p, k, 16))
            assertTrue(q.hasPendingTrades9761())
            assertFalse(q.enqueue8285(p, k, "m16", priority, 999L))
            assertEquals(116L, q.pendingAt8527(p, k, "m16")!!)
            assertEquals(listOf("m16"), q.drain8285(p, k, 1))
            assertFalse(q.hasPendingTrades9761())
            assertEquals(1, q.pendingTotal8289())
        } finally {
            q.resetForTests8285()
        }
        val worker = source("DataOrchestrator").substringAfter("private fun wakePendingTrades()").substringBefore("private val tradesLaneRunning8285")
        assertTrue(worker.contains("invokeOnCompletion") && worker.contains("wakePendingTrades()"))
        assertTrue(worker.indexOf("tradesShareWaitMs9757()") in 1 until worker.indexOf("cooling8285(provider)"))
        assertTrue(worker.indexOf("cooling8285(provider)") < worker.indexOf("drain8285("))
        assertTrue(worker.indexOf("read8100(m)?.bp") in 1 until worker.indexOf("fetchPoolTrades8285("))
    }

    @Test fun runnerCostIsReportedWithItsActualScope() {
        val report = source("BotImprovementReport8168")
        assertTrue(report.contains("laneDefaultTicketHistory="))
        assertTrue(report.contains("mintCostReceipt=UNKNOWN"))
    }

    @Test fun paperBoardKeepsIndependentCashAndPercentageTails() {
        val paper = source("StrategyTelemetry").substringAfter("private fun computeCleanPaperTerminalLeaderboardUncached7346(")
            .substringBefore("fun computePaperTerminalLeaderboard(")
        assertTrue(paper.contains("val weight = rowNotionalSol7184(trade)"))
        assertTrue(paper.contains("if (sol > 0.0) wins++ else if (sol < 0.0) losses++"))
        assertTrue(paper.contains("weighted += pct * weight"))
        assertTrue(paper.contains("if (pct >= 0.5)") && paper.contains("if (pct <= -2.0)"))
        assertFalse(paper.contains("trades.map { sanePct("))
    }
}
