package com.lifecyclebot.perps

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AateA09PerpsManualBookParityTest {
    private val day = 100L
    private fun live(book: PerpsLiveDailyRisk9550, max: Int) =
        PerpsLiveDailyRisk9550.refusal(book.snapshot(day), 10_000L, max, 15.0)

    @Test fun sameLiveQuotaLossAndMigrationStateApplyAtSharedBoundary() {
        val book = PerpsLiveDailyRisk9550(PerpsLiveDailyRisk9550.Snapshot(day, opens = 29))
        val refuse = { PerpsEntryBookRiskA09.refusal(false, { fail("LIVE read PAPER occupancy"); 0 },
            { quota -> live(book, quota) }) }
        assertNull(refuse())
        book.closed(day, true, -5_000)
        assertNull(refuse())
        book.closed(day, false, -1_500)
        assertEquals("DAILY_LOSS_LIMIT", refuse())
        book.opened(day, false)
        assertEquals("DAILY_TRADE_LIMIT", refuse())
        val legacy = PerpsLiveDailyRisk9550(PerpsLiveDailyRisk9550.Snapshot(day, legacyUnattributed = true))
        assertEquals("LEGACY_DAILY_RISK_UNATTRIBUTED", PerpsEntryBookRiskA09.refusal(false, { 0 },
            { quota -> live(legacy, quota) }))
    }

    @Test fun paperUsesPaperOccupancyAndDoesNotReadLiveRisk() {
        for (n in listOf(0, 29, 30, 40)) {
            val refusal = PerpsEntryBookRiskA09.refusal(true, { n }) {
                fail("PAPER read LIVE daily risk")
                "wrong book"
            }
            assertEquals(if (n >= 30) "PAPER_POSITION_LIMIT" else null, refusal)
        }
    }

    @Test fun manualAndScannerShareBookLimitsBeforePriceAndAgainBeforeDispatch() {
        val src = File("src/main/kotlin/com/lifecyclebot/perps/PerpsExecutionEngine.kt").readText()
        val scanner = src.substringAfter("private fun shouldTakeTrade(").substringBefore("internal fun entryCandidate9320")
        val execution = src.substringAfter("private suspend fun executeSignal(").substringBefore("private suspend fun")
        val manual = src.substringAfter("suspend fun manualOpen(").substringBefore("suspend fun manualClose")
        val first = execution.indexOf("entryBookRiskRefusalA09(isPaper)")
        val second = execution.lastIndexOf("entryBookRiskRefusalA09(isPaper)")
        assertTrue(scanner.contains("entryBookRiskRefusalA09(isPaper)"))
        assertTrue(manual.contains("return executeSignal(signal, scanner = null, isPaper = isPaper"))
        assertTrue(first in 0 until execution.indexOf("PerpsMarketDataFetcher.getMarketData"))
        assertTrue(second > first && second < execution.indexOf("markAdapterDispatchFor6551"))
        assertTrue(execution.substring(second).contains("markFailed(sealedPerpIntent6570, reason)"))
    }
}
