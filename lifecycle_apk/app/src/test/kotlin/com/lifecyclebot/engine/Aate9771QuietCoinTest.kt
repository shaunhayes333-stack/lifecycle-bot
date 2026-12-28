package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.v3.scoring.EducationSubLayerAI
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9771 — a coin hardly anyone trades waits for buyers; a pretend trade grades no layer a live score reads. */
class Aate9771QuietCoinTest {
    private val cd = ChartDirection9607
    private val now = 1_798_390_000_000L
    private val older = now - 900_000L
    /** Trades in [n] different minutes just before the buy, and one from before the window. */
    private fun minutes(n: Int) = (0 until n).map { now - 5_000L - it * 60_000L } + older

    @Test fun theMinutesACoinTradedAreItsOwn() {
        assertEquals("rushTu", 2, cd.tradedMinutes9771(3, minutes(2), false, now))
        assertEquals("FKw3bY", 5, cd.tradedMinutes9771(6, minutes(5), false, now))
        assertEquals("HBo4vh", 8, cd.tradedMinutes9771(9, minutes(8), false, now))
        assertEquals("nobody traded it", 0, cd.tradedMinutes9771(0, emptyList(), false, now))
    }

    @Test fun aPageThatCannotSayIsUnknownNotQuiet() {
        assertEquals("rows, no trade", -1, cd.tradedMinutes9771(4, emptyList(), false, now))
        assertEquals("a busy coin's full page covers a minute", -1, cd.tradedMinutes9771(100, List(100) { now - it * 500L }, true, now))
        assertEquals("nothing older than the window", -1, cd.tradedMinutes9771(2, listOf(now - 1_000L, now - 70_000L), false, now))
    }

    @Test fun onlyTheCoinReadQuietWaitsAndItsBuyersCanWakeIt() {
        val quiet = "Quiet9771aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"; val busy = "Busy9771aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        cd.noteTraded9771(quiet, 6, minutes(5), false, now); cd.noteTraded9771(busy, 7, minutes(6), false, now)
        assertEquals(cd.QUIET_REASON_9771, cd.quietOf9771(TokenState(mint = quiet, symbol = "Q"), now + 1_000L))
        assertNull(cd.quietOf9771(TokenState(mint = busy, symbol = "B"), now + 1_000L))
        assertNull("not read: as before", cd.quietOf9771(TokenState(mint = "Unread9771aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", symbol = "U"), now))
        // V5.0.9805 (R243 amended) — the refusal holds until the coin's own trades change (E9TE8T signed 81 s after it lapsed)
        assertEquals("an older read still holds", cd.QUIET_REASON_9771, cd.quietOf9771(TokenState(mint = quiet, symbol = "Q"), now + 60_000L))
        assertTrue(ChartTurn9727.answerable(cd.QUIET_REASON_9771))
    }

    @Test fun aPretendTradeMovesNoLayerALiveScoreReads() {
        val layers = listOf("HoldTimeOptimizerAI", "MomentumPredictorAI", "MoonshotTraderAI", "LiquidityDepthAI", "FluidLearningAI")
        val before = layers.map { EducationSubLayerAI.getLayerAccuracyRaw(it) to EducationSubLayerAI.getLayerAccuracy(it, "MEME") }
        repeat(8) {
            EducationSubLayerAI.recordTradeOutcomeAcrossAllLayers(EducationSubLayerAI.TradeOutcomeData(
                mint = "Shadow9771$it", symbol = "S", tokenName = "S", pnlPct = -60.0, holdTimeMinutes = 5.0, exitReason = "shadow_long",
                entryPhase = "", tradingMode = "MOONSHOT", discoverySource = "ShadowLearningEngine", setupQuality = "B", entryMcapUsd = 0.0,
                exitMcapUsd = 0.0, tokenAgeMinutes = 0.0, buyRatioPct = 0.0, volumeUsd = 0.0, liquidityUsd = 0.0, holderCount = 0,
                topHolderPct = 0.0, holderGrowthRate = 0.0, devWalletPct = 0.0, bondingCurveProgress = 0.0, rugcheckScore = 0.0,
                emaFanState = "UNKNOWN", entryScore = 50.0, priceFromAth = 0.0, maxGainPct = 0.0, maxDrawdownPct = -60.0,
                timeToPeakMins = 5.0, isShadowTrade = true))
        }
        assertEquals(before, layers.map { EducationSubLayerAI.getLayerAccuracyRaw(it) to EducationSubLayerAI.getLayerAccuracy(it, "MEME") })
    }

    @Test fun anUnreadOlderCoinIsAskedForOnceAndTheAnswerIsHeardBeforeSigning() {
        val asked = mutableListOf<String>()
        val mint = "Asked9771aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"; val ts = TokenState(mint = mint, symbol = "A"); val at = System.currentTimeMillis()
        cd.askBuying9769 = { asked += it; cd.noteTraded9771(it, 3, listOf(at - 5_000L, at - 65_000L, at - 900_000L), false, at); true }
        try {
            assertTrue(cd.seeQuiet9771(ts, at)); assertEquals(cd.QUIET_REASON_9771, cd.quietOf9771(ts, at + 5L))
            assertFalse("one read a minute", cd.seeQuiet9771(ts, at + 10L)); assertEquals(listOf(mint), asked)
        } finally { cd.askBuying9769 = null }
    }
}
