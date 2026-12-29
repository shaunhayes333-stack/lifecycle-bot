package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BuyTradeReads9760
import com.lifecyclebot.engine.truth.BuyTradeReads9760.Turn
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9878LiveFlowTest {
    @Test fun qualifiedJoinRecoversOnlyTheFailedMintOnce() {
        val reads = BuyTradeReads9760()
        val recovered = mutableListOf<String>()
        for (count in listOf(-1,0,1)) {
            val mint = "token$count"
            assertEquals(Turn.START, reads.ask(mint, 1000))
            repeat(3) { assertEquals(Turn.WAITING, reads.ask(mint, 1001, true) { recovered.add(it) }) }
            reads.finish(mint, 1100, count)?.invoke(mint)
            assertNull(reads.finish(mint, 1101, -1))
        }
        assertEquals(listOf("token-1"), recovered)
    }

    @Test fun ordinaryReadsNeverClaimFallbackAndReservedRefundIsExact() {
        val r = BuyTradeReads9760(1,1,1)
        assertEquals(Turn.START, r.ask("A", 1000, false) { fail() })
        assertEquals(Turn.START, r.ask("B", 1000, true) { fail() })
        r.release("B")
        assertNull(r.finish("A", 1001, -1))
        assertEquals(Turn.FULL, r.ask("C", 1002))
        assertEquals(Turn.START, r.ask("C", 1002, true) {})
        assertNotNull(r.finish("C", 1003, -1))
    }

    @Test fun sparseTradesKeepTheOrdinaryLimitAndNeedAQualifiedWait() {
        for (wait in listOf(true,false)) for (qualified in listOf(true,false)) {
            assertEquals(wait && qualified, BuyTradeReads9760.shouldRequestPool9878("TOO_FEW",wait,qualified))
            assertTrue(BuyTradeReads9760.shouldRequestPool9878("NO_PRINTS",wait,qualified))
            assertTrue(BuyTradeReads9760.shouldRequestPool9878("STALE",wait,qualified))
        }
    }

    @Test fun backupUsesExistingBudgetAndOnlyRealTradesWakeARecheck() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val s = root.resolve("DataOrchestrator.kt").readText()
        assertTrue(s.contains("onUnanswered = ::retryMissingBuyFlow9878"))
        val ordinary = s.substringAfter("askTrades9757 = { mint ->").substringBefore("askBuying9769 =")
        assertFalse(ordinary.contains("qualified9878 = true"))
        assertTrue(s.substringAfter("askBuying9769 =").substringBefore("val c = cfg()").contains("qualified9878 = true"))
        assertTrue(s.substringAfter("private fun retryMissingBuyFlow9878(").substringBefore("private fun geckoTradesFallback8285(").contains("qualified9878 = true"))
        val worker = s.substringAfter("private fun wakePendingTrades()")
        val fetch = worker.indexOf("fetchPoolTrades8285(")
        assertTrue(worker.indexOf("tradesDue9757(") in 0 until fetch)
        assertTrue(worker.indexOf("read8100(m)?.bp != null") in 0 until fetch)
        assertTrue(worker.indexOf("if (taped > 0)") in fetch until worker.indexOf("ChartTurn9727.onTrade"))
        val h = root.resolve("truth/HeliusSwapCandles7819.kt").readText()
        assertTrue(h.contains("buyReads9760.ask(mint, nowMs, buying9769, onUnanswered)"))
        assertTrue(h.contains("if (fallback != null) try { fallback(mint) }"))
    }
}
