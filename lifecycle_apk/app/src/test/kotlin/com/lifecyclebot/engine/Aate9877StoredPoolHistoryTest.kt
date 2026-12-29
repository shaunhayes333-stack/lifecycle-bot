package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.LaunchHour8628
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.network.HeliusCurveTape8354
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9877StoredPoolHistoryTest {
    private val mint = "M".repeat(32)
    private val pool = "P".repeat(32)
    private val other = "Q".repeat(32)
    @Before fun reset() { BuyerFlow8666.clearForTest(); TradeTape8100.resetForTest8100() }
    @After fun cleanup() = reset()

    private fun row(t: Long, venue: String, id: String, src: String = TradeTape8100.SRC_PUMPSWAP_8169,
                    recv: Long = t+50) = LaunchHour8628.Hist9257(t, .001, true, 1.0, recv, src, "A".repeat(32), id, venue)

    @Test fun existingPoolRowsReachTheirOwnTapeWithoutBlendingOrMarkingLive() {
        val now = System.currentTimeMillis()
        val rows = listOf(row(now-7000,pool,"old"), row(now-5000,other,"new"), row(now-3000,other,"newer"))
        assertTrue(rows.none { HeliusCurveTape8354.curveFeed9257(it.src) }) // frozen parent dropped all three
        var marks = 0
        TradeTape8100.setOnExecutedTrade { _,_ -> marks++ }
        assertEquals(3L,HeliusCurveTape8354.replayStoredTrades9877(mint,rows,now))
        assertEquals(0L,HeliusCurveTape8354.replayStoredTrades9877(mint,rows,now))
        assertEquals(0,marks)
        val prints = TradeTape8100.observedPrints8287(mint,now,60_000L)!!
        assertEquals(2, prints.size) // newest exact pool only, never blended with old venue
    }

    @Test fun qualifiedReadReusesLocalHistoryWithoutReplacingHelius() {
        val wired = File("src/main/kotlin/com/lifecyclebot/engine/DataOrchestrator.kt").readText()
            .substringAfter("ChartDirection9607.askBuying9769 = { mint ->").substringBefore("val c = cfg()")
        assertTrue(wired.contains("HeliusCurveTape8354.requestLocalHistory9877(mint, now)"))
        assertTrue(wired.contains("HeliusSwapCandles7819.requestTrades9760(it, now, buying9769 = true, onUnanswered = ::retryMissingBuyFlow9878)"))
        assertTrue(wired.contains("geckoTradesFallback8285"))
    }

    @Test fun neverAssignsAFalseVenueOrFutureReceipt() {
        val now = System.currentTimeMillis()
        assertEquals(TradeTape8100.VENUE_CURVE_8285,HeliusCurveTape8354.replayVenue9877(mint,TradeTape8100.SRC_CURVE_8169,""))
        assertNull(HeliusCurveTape8354.replayVenue9877(mint,TradeTape8100.SRC_PUMPSWAP_8169,""))
        assertNull(HeliusCurveTape8354.replayVenue9877(mint,TradeTape8100.SRC_PUMPSWAP_8169,mint))
        assertEquals(0L,HeliusCurveTape8354.replayStoredTrades9877(mint,listOf(
            row(now-5000,"","missing"),row(now-3000,pool,"futureReceipt",recv=now+100),
            row(now+5000,pool,"futureTrade"),row(now-5000,pool,"missingReceipt",recv=0)),now))
        assertNull(TradeTape8100.observedPrints8287(mint,now,60_000L))
    }
}
