package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.market.EntryFlow8506
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class Aate9325LaneReclaimReadTest {
    private val now = 1_800_000L
    private fun bar(price: Double, at: Long = now, synthetic: Boolean = false) =
        Candle(at, price, 50_000.0, 100.0, 1_000.0, synthetic = synthetic)

    private fun token(vararg prices: Double) = TokenState("A".repeat(40)).apply {
        history.addAll(prices.map { bar(it) })
        lastPriceChange5m = 1.0
        priceChangeObservedAtMs8084 = now
    }

    private fun snapshot(stage: TokenMetricStageRouter.Stage, drawdown: Double = 30.0,
                         bp: Double = 56.0, sp: Double = 50.0) = TokenMetricStageRouter.Snapshot(
        stage, 30.0, 0.7, drawdown, 20.0, bp, sp, 20_000.0, 80_000.0, 4.0, 4.0, "fixture")

    private fun fit(ts: TokenState, stage: TokenMetricStageRouter.Stage, lane: String = "DIP_HUNTER",
                    drawdown: Double = 30.0, bp: Double = 56.0, sp: Double = 50.0,
                    flow: EntryFlow8506? = null) =
        TokenMetricStageRouter.laneFit(ts, lane, now, flow, snapshot(stage, drawdown, bp, sp)).allowed

    @Test fun trailingReadMatchesOriginalAcrossInvalidSparseAndOutOfOrderRows() {
        val random = Random(9325L)
        repeat(600) {
            val history = List(random.nextInt(1501)) { index ->
                val price = when (random.nextInt(12)) {
                    0 -> Double.NaN; 1 -> Double.POSITIVE_INFINITY; 2 -> 0.0; 3 -> -1.0
                    else -> 1.0 + random.nextDouble() * 10_000.0
                }
                bar(price, now + (index % 7 - 3) * 100_000L, index % 2 == 0)
            }
            val original = history.toList().map { it.priceUsd }.filter { it.isFinite() && it > 0.0 }.takeLast(5)
            assertEquals(original.map { it.toBits() }, StageHistory9311.reclaimPrices9325(history).map { it.toBits() })
        }
    }

    @Test fun readStopsAfterFiveValidPricesAndUsesTheHistoryMonitor() {
        val history = object : AbstractList<Candle>() {
            var reads = 0
            override val size = 10_000
            override fun get(index: Int): Candle {
                assertTrue(Thread.holdsLock(this))
                reads++
                return bar(index + 1.0)
            }
        }
        assertEquals(listOf(9996.0, 9997.0, 9998.0, 9999.0, 10000.0), StageHistory9311.reclaimPrices9325(history))
        assertEquals(5, history.reads)
    }

    @Test fun historyAndReturnedPricesRetainIndependentOwnership() {
        val history = mutableListOf(bar(1.0), bar(2.0), bar(3.0, now + 1000L, true))
        val before = history.toList()
        val prices = StageHistory9311.reclaimPrices9325(history)
        assertEquals(before, history)
        history.add(bar(4.0))
        assertEquals(listOf(1.0, 2.0, 3.0), prices)
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0), StageHistory9311.reclaimPrices9325(history))
    }

    @Test fun realReclaimStillRequiresDrawdownAndTheCorrectLane() {
        val ts = token(100.0, 99.0, 100.0, 104.0, 110.0)
        assertTrue(fit(ts, TokenMetricStageRouter.Stage.PEAK_EXHAUSTION, drawdown = 12.0))
        assertTrue(fit(ts, TokenMetricStageRouter.Stage.PEAK_EXHAUSTION, "QUALITY", 12.0))
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.PEAK_EXHAUSTION, drawdown = 11.999))
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.PEAK_EXHAUSTION, "CORE"))
        assertTrue(fit(ts, TokenMetricStageRouter.Stage.DUMPING, drawdown = 25.0))
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.DUMPING, drawdown = 24.999))
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.DUMPING, "QUALITY"))
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.RUG_PRONE))
    }

    @Test fun aBrokenLastThreeSlopeAndInsufficientHistoryRemainRefusals() {
        assertFalse(fit(token(100.0, 99.0, 110.0, 99.0, 110.0), TokenMetricStageRouter.Stage.DUMPING))
        assertFalse(fit(token(100.0, 110.0), TokenMetricStageRouter.Stage.DUMPING))
        assertFalse(fit(token(Double.NaN, 100.0, 105.0, Double.POSITIVE_INFINITY), TokenMetricStageRouter.Stage.DUMPING))
        assertTrue(fit(token(Double.NaN, 99.0, 100.0, 110.0, Double.POSITIVE_INFINITY), TokenMetricStageRouter.Stage.DUMPING))
    }

    @Test fun currentFlowPriceClockAndPressureThresholdsRemainBinding() {
        val ts = token(100.0, 99.0, 100.0, 104.0, 110.0)
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.DUMPING, bp = 55.999))
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.DUMPING, sp = 50.001))
        ts.priceChangeObservedAtMs8084 = now - 300_001L
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.DUMPING))
        ts.priceChangeObservedAtMs8084 = now - 300_000L
        assertTrue(fit(ts, TokenMetricStageRouter.Stage.DUMPING))
        ts.priceChangeObservedAtMs8084 = now + 1L
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.DUMPING))
        assertTrue(fit(ts, TokenMetricStageRouter.Stage.DUMPING, flow = EntryFlow8506(now, 6, 4, 100.0, 1.0)))
        assertFalse(fit(ts, TokenMetricStageRouter.Stage.DUMPING, flow = EntryFlow8506(now, 6, 4, 100.0, 0.0)))
    }

    @Test fun nonReclaimStagesRetainTheirOriginalLaneSheet() {
        val lanes = listOf("SHITCOIN", "PROJECT_SNIPER", "EXPRESS", "MOONSHOT", "QUALITY", "BLUECHIP", "TREASURY", "DIP_HUNTER", "STANDARD", "CORE", "V3")
        val ts = token()
        for ((stage, allowed) in TokenMetricStageRouter.LANE_STAGE_SHEET_7928) for (lane in lanes)
            assertEquals("$stage/$lane", lane in allowed, fit(ts, stage, lane))
        for (lane in lanes) assertFalse(fit(ts, TokenMetricStageRouter.Stage.NO_SETUP, lane))
    }
}
