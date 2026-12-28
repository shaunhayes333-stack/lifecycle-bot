package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TradeTape8100.Print8128
import com.lifecyclebot.v3.scoring.CoinTapeWindow9838
import com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI
import com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI
import com.lifecyclebot.v3.scoring.VolatilityRegimeAI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9838 (R295) — the volatility, order-flow and smart-money V3 layers read one window of the coin's own decoded
 * trades, and give the same answer however often they are asked inside one bar.
 */
class Aate9838CoinTapeLayersTest {
    private val bar = CoinTapeWindow9838.BAR_MS
    private val now = 1_800_000_000_000L - Math.floorMod(1_800_000_000_000L, bar) + 7_000L
    private val end = now - Math.floorMod(now, bar)
    private val start = end - CoinTapeWindow9838.BARS * bar

    /** One print per bar per (price, sol, isBuy) row, at the bar's middle; [rows] is oldest bar first, ending at the newest completed bar. */
    private fun tape(rows: List<List<Triple<Double, Double, Boolean>>>): List<Print8128> {
        val first = CoinTapeWindow9838.BARS - rows.size
        val out = ArrayList<Print8128>()
        rows.forEachIndexed { i, r -> r.forEachIndexed { j, (px, sol, buy) -> out += Print8128(start + (first + i) * bar + 1_000L + j, px, sol, buy) } }
        return out
    }

    @Test fun windowIsTheCoinsOwnBarsAlignedToTheClock() {
        val rows = List(10) { i -> listOf(Triple(1.0 + i * 0.1, 0.2, true), Triple(1.05 + i * 0.1, 0.1, false)) }
        val w = CoinTapeWindow9838.of(tape(rows) + Print8128(end + 2_000L, 9.0, 5.0, true), now)
        assertNotNull(w); w!!
        assertEquals(end, w.endMs)
        assertEquals("the bar still open is not in the window", 10, w.size)
        assertEquals(1.05 + 9 * 0.1, w.close.last(), 1e-12)
        assertEquals(0.2, w.buySol[0], 1e-12); assertEquals(0.1, w.sellSol[0], 1e-12)
        assertEquals(10, w.tradedBars)
    }

    @Test fun anEmptyBarCarriesTheLastCloseAndTooFewTradedBarsIsNoWindow() {
        val rows = List(8) { i -> if (i == 3) emptyList() else listOf(Triple(2.0 + i, 0.3, true)) }
        val w = CoinTapeWindow9838.of(tape(rows), now)!!
        assertEquals(w.close[2], w.close[3], 0.0); assertEquals(0.0, w.buySol[3], 0.0)
        assertEquals(7, w.tradedBars)
        assertNull(CoinTapeWindow9838.of(tape(List(4) { listOf(Triple(1.0, 0.1, true)) }), now))
        assertNull(CoinTapeWindow9838.of(emptyList(), now))
    }

    @Test fun whalePrintsAreTheCoinsOwnLargePrints() {
        val small = List(20) { Triple(1.0, 0.1, true) }
        val rows = List(9) { small.take(2) } + listOf(listOf(Triple(1.0, 3.0, true), Triple(1.0, 2.0, false)))
        val w = CoinTapeWindow9838.of(tape(rows), now)!!
        assertEquals(0.5, w.whaleMinSol, 1e-12)
        assertEquals(3.0, w.whaleBuySol.last(), 1e-12); assertEquals(2.0, w.whaleSellSol.last(), 1e-12)
        assertEquals(0.0, w.whaleBuySol.first(), 0.0)
    }

    @Test fun orderFlowGivesTheSameAnswerHoweverOftenItIsAsked() {
        val b = List(20) { 1.0 + it * 0.1 }; val s = List(20) { 0.5 }; val c = List(20) { 1.0 + it * 0.01 }
        val first = OrderFlowImbalanceAI.analyze("M9838a", "T", b, s, c)
        repeat(50) { OrderFlowImbalanceAI.analyze("M9838a", "T", b, s, c) }
        val again = OrderFlowImbalanceAI.analyze("M9838a", "T", b, s, c)
        assertEquals(first.cumulativeDelta, again.cumulativeDelta, 0.0)
        assertEquals(first.entryBoost, again.entryBoost)
        assertTrue(first.cumulativeDelta in -100.0..100.0)
        assertEquals(100.0 * (b.sum() - s.sum()) / (b.sum() + s.sum()), first.cumulativeDelta, 1e-9)
    }

    @Test fun buyersAbsorbedWhileThePriceFallsIsAbsorption() {
        val n = 12
        val buys = List(n) { 2.0 }; val sells = List(n) { 0.5 }; val closes = List(n) { 1.0 - it * 0.01 }
        val sig = OrderFlowImbalanceAI.analyze("M9838b", "T", buys, sells, closes)
        assertTrue("buyers led, price fell: ${sig.absorptionLevel}", sig.absorptionLevel > 60.0)
        assertTrue(OrderFlowImbalanceAI.absorbedRun9838(buys, sells, closes) >= 3)
        val rising = OrderFlowImbalanceAI.analyze("M9838c", "T", buys, sells, List(n) { 1.0 + it * 0.03 })
        assertEquals("buyers led and lifted the price: no absorption", 0.0, rising.absorptionLevel, 0.0)
        assertEquals(OrderFlowImbalanceAI.FlowState.STRONG_BUY_PRESSURE, rising.state)
        val sellers = OrderFlowImbalanceAI.analyze("M9838d", "T", sells, buys, closes)
        assertEquals("sellers led: no absorption", 0.0, sellers.absorptionLevel, 0.0)
    }

    @Test fun aSqueezeIsTheCoinsOwnBarsNarrowingNotRepeatedCalls() {
        val n = 30
        val closes = List(n) { 1.0 }
        val highs = List(n) { if (it < n - 5) 1.10 else 1.005 }; val lows = List(n) { if (it < n - 5) 0.90 else 0.995 }
        val sig = VolatilityRegimeAI.analyze("M9838e", "T", highs, lows, closes)
        assertEquals(VolatilityRegimeAI.VolatilityPattern.SQUEEZE, sig.pattern)
        repeat(20) { VolatilityRegimeAI.analyze("M9838e", "T", highs, lows, closes) }
        assertEquals(sig.squeezeScore, VolatilityRegimeAI.analyze("M9838e", "T", highs, lows, closes).squeezeScore, 0.0)
        val wide = VolatilityRegimeAI.analyze("M9838f", "T", List(n) { 1.10 }, List(n) { 0.90 }, closes)
        repeat(20) { VolatilityRegimeAI.analyze("M9838f", "T", List(n) { 1.10 }, List(n) { 0.90 }, closes) }
        assertFalse("steady wide bars never become a squeeze by being asked again", VolatilityRegimeAI.analyze("M9838f", "T", List(n) { 1.10 }, List(n) { 0.90 }, closes).pattern == VolatilityRegimeAI.VolatilityPattern.SQUEEZE)
        assertEquals(VolatilityRegimeAI.VolatilityRegime.EXTREME, wide.regime)
        assertEquals(5, VolatilityRegimeAI.squeezeRun9838(listOf(10.0, 10.0, 1.0, 1.0, 1.0, 1.0, 1.0), 8.0))
    }

    @Test fun largeBuysIntoAFallingPriceAreBullishDivergenceAndLargeSellsIntoARiseBearish() {
        val n = 15
        val fall = List(n) { 1.0 - it * 0.01 }; val rise = List(n) { 1.0 + it * 0.01 }
        val (wb, ws) = SmartMoneyDivergenceAI.whaleScores9838(DoubleArray(n) { 3.0 }, DoubleArray(n) { 0.2 })
        val bull = SmartMoneyDivergenceAI.compute9838("M9838g", "T", fall, wb, ws, 0.0, 0, "test", 15.0, 1.0)
        assertTrue(bull.divergenceType.name, bull.divergenceType == SmartMoneyDivergenceAI.DivergenceType.STRONG_BULLISH || bull.divergenceType == SmartMoneyDivergenceAI.DivergenceType.BULLISH)
        val bear = SmartMoneyDivergenceAI.compute9838("M9838h", "T", rise, ws, wb, 0.0, 0, "test", 1.0, 15.0)
        assertTrue(bear.divergenceType.name, bear.divergenceType == SmartMoneyDivergenceAI.DivergenceType.STRONG_BEARISH || bear.divergenceType == SmartMoneyDivergenceAI.DivergenceType.BEARISH)
        val none = SmartMoneyDivergenceAI.compute9838("M9838i", "T", fall, List(n) { 40.0 }, List(n) { 40.0 }, 0.0, 0, "test", 0.0, 0.0)
        assertEquals(SmartMoneyDivergenceAI.DivergenceType.NEUTRAL, none.divergenceType)
    }

    @Test fun nothingFeedsTheLayersFromCandlesAnyMore() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        val bot = src("engine/BotService.kt")
        for (k in listOf("OrderFlowImbalanceAI.analyze(", "SmartMoneyDivergenceAI.analyze(", "VolatilityRegimeAI.analyze(")) assertFalse(k, bot.contains(k))
        val adapter = src("v3/bridge/V3Adapter.kt")
        assertFalse(adapter.contains("extras[\"buyVolumes\"]")); assertFalse(adapter.contains("extras[\"recentCloses\"]"))
        assertTrue(adapter.contains("tapeVol9838 != null -> volatilityRegimeName9838(tapeVol9838)"))
        assertFalse(src("v3/scoring/VolatilityRegimeAI.kt").contains("extra[\"recentHighs\"]"))
        assertFalse(src("v3/scoring/OrderFlowImbalanceAI.kt").contains("extra[\"buyVolumes\"]"))
        assertFalse(src("v3/scoring/SmartMoneyDivergenceAI.kt").contains("extra[\"whaleRecommendation\"]"))
        assertTrue(src("engine/RegimeVolatilityExecutorBridge.kt").contains("VolatilityRegimeAI.forCoin9838(ts.mint, ts.symbol)"))
        assertTrue(src("engine/MemoryGuard7977.kt").contains("CoinTapeWindow9838.residueMap8309()"))
    }
}

/** V5.0.9838 (R295) — a coin's first-block supply share is a share of its supply, not the top three's share of the block. */
class Aate9838FirstBlockSupplyShareTest {
    @Test fun aPumpLaunchsFirstBlockIsAShareOfItsBillionTokens() {
        // the creator's 30M-token buy alone in the creation second: 3% of supply (the old top-three share read 100%)
        assertEquals(3.0, BundleDetector.supplySharePct9838(doubleArrayOf(3.0e7), 1.0e9, 100.0), 1e-9)
        assertEquals(45.0, BundleDetector.supplySharePct9838(doubleArrayOf(2.0e8, 1.5e8, 1.0e8), 1.0e9, 100.0), 1e-9)
        assertEquals("unknown supply keeps the old share", 77.0, BundleDetector.supplySharePct9838(doubleArrayOf(1.0), Double.NaN, 77.0), 0.0)
        assertEquals(100.0, BundleDetector.supplySharePct9838(doubleArrayOf(2.0e9), 1.0e9, 0.0), 0.0)
    }

    @Test fun bothProducersPassTheSupply() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/BundleDetector.kt").readText()
        assertTrue(b.contains("return classify9826(mint, symbol, fb9826, supplyTokens = pumpSupply9838(mint))"))
        assertTrue(b.contains("supplyTokens = com.lifecyclebot.engine.truth.LaunchFacts8840.SUPPLY_TOKENS)"))
        assertTrue("the classification keeps the top-three share it was built on", b.contains("val concentrationTop3Pct = top3SharePct"))
    }
}
