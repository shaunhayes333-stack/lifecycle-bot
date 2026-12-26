package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.LanePocket8934
import com.lifecyclebot.engine.truth.MarketCohort8701
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.network.QuoteRouteRate9744
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9744 — a launch-hour coin is bought in its first wave or after its run has reset; a paired coin's quote asset is priced
 * by its route when it has no pool in hand, and a paired coin with no record of its own is read on pump.fun's.
 * The price paths are coins on the phone's saved 10-second tape of 20 December (runner_hunter_tape_9384), as multiples of
 * each coin's first price.
 */
class Aate9744FirstWaveAndPairedTest {
    private val cd = ChartDirection9607
    private val now = 1_797_787_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    /** One buy print per 10-second close of [path], the last one [lastAgoS] seconds before now. */
    private fun tape(path: List<Double>, lastAgoS: Long = 1L) = TradeTape8100.TapeBuf9652().also { q ->
        path.forEachIndexed { i, px ->
            val at = now - lastAgoS * 1_000L - (path.size - 1 - i) * 10_000L
            q.insertOrdered(at, px, 0.5, true, false, 0, 0, at, 0.0, false, false)
        }
    }
    /** The last close [lastAgoS] s ago; 15 s puts a five-close path's third buy 35 s back, past the first wave. */
    private fun run(path: List<Double>, lastAgoS: Long = 15L) = cd.runOf9744(tape(path, lastAgoS), now)

    @Test fun aSwingIsTenPercentAndOnlyCompletedHighsCount() {
        val z = ChartDirection9607.Swings9744()
        listOf(1.0, 1.05, 1.09).forEach { z.add(it) }
        assertEquals("under 10 % is not a swing", 0, z.highs)
        listOf(1.30, 1.25).forEach { z.add(it) }
        assertEquals("a 4 % dip does not complete the high", 0, z.highs)
        z.add(1.15)
        assertEquals("11.5 % off the high completes it", 1, z.highs); assertFalse(z.highsFalling)
        listOf(1.28, 1.10).forEach { z.add(it) }
        assertEquals(2, z.highs); assertTrue("1.28 under 1.30", z.highsFalling)
        listOf(1.45, 1.20).forEach { z.add(it) }
        assertEquals(3, z.highs); assertFalse("1.45 over 1.28: the run is making higher highs again", z.highsFalling)
        z.add(Double.NaN); z.add(0.0); z.add(-1.0)
        assertEquals("a bad price is not a swing", 3, z.highs)
    }

    @Test fun theFirstWaveIsBought() {
        // third buy 11 s ago: whatever the shape, this is the coin's first wave
        val r = cd.runOf9744(tape(listOf(1.0, 1.4, 1.2, 1.5)), now)
        assertEquals(now - 11_000L, r.thirdBuyAtMs)
        assertNull(cd.runWait9744(r, now))
        assertNull("no third buy on the tape: the buyers read above decides, not this", cd.runWait9744(ChartDirection9607.Run9744(0L, 1, false), now))
    }

    @Test fun theSameRunBoughtLateWaits() {
        // 98B8xB: x2.15 in 30 s, then 0.78. One completed high, nothing under it: the same run. Tape: -15 % stop.
        val broke = run(listOf(1.0, 1.069, 1.2842, 2.1474, 0.7836))
        assertEquals(1, broke.swingHighs); assertFalse(broke.reset)
        assertEquals(cd.SAME_RUN_REASON_9744, cd.runWait9744(broke, now))
        // 2hU3bG: flat, -18 %, back to 0.94 four minutes after its third buy. Tape: -15 % stop.
        val reclaim = run(listOf(1.0, 1.0, 0.9808, 0.8185, 0.8612, 0.9389))
        assertEquals(1, reclaim.swingHighs)
        assertEquals("a higher-low reclaim after the first wave is the same run", cd.SAME_RUN_REASON_9744, cd.runWait9744(reclaim, now))
        // a new high after a higher low (tape: n43, -16.6 %, 5 % won)
        val newHigh = run(listOf(1.0, 1.5, 1.3, 1.35, 1.7))
        assertEquals(1, newHigh.swingHighs)
        assertEquals(cd.SAME_RUN_REASON_9744, cd.runWait9744(newHigh, now))
        assertTrue(cd.SAME_RUN_REASON_9744.startsWith(cd.REASON_9607))   // ChartTurn9727 re-reads it when the chart turns
    }

    @Test fun aRunThatHasResetIsBoughtAgain() {
        // 4HPL1e: x1.32, down to 0.29, a lower high at 0.58. Tape: +70 %.
        val reset = run(listOf(1.0, 1.3235, 1.28, 0.739, 0.6129, 0.2882, 0.3588, 0.3727, 0.5803, 0.4673, 0.4161))
        assertEquals(2, reset.swingHighs); assertTrue(reset.highsFalling); assertTrue(reset.reset)
        assertNull(cd.runWait9744(reset, now))
        // FWjF4N: x5.57, 4.35, a lower high at 5.09. Tape: +161 %.
        val second = run(listOf(1.0, 2.9804, 3.4271, 3.4307, 5.5713, 5.3612, 5.0756, 4.3471, 4.9472, 5.0895, 4.2377))
        assertTrue(second.highsFalling); assertNull(cd.runWait9744(second, now))
        // a coin still on its first leg, minutes after its third buy: no swing high has completed
        val firstLeg = run(listOf(1.0, 1.0, 1.01, 1.0, 1.02, 1.2, 1.5))
        assertEquals(0, firstLeg.swingHighs); assertNull(cd.runWait9744(firstLeg, now))
    }

    @Test fun aStalledHighDoesNotStandInFrontOfALateRun() {
        assertEquals(cd.SAME_RUN_REASON_9744, cd.recheck9735(cd.HIGH_REASON_9607, cd.SAME_RUN_REASON_9744))
        assertEquals(cd.RED_REASON_9607, cd.recheck9735(cd.RED_REASON_9607, null))
        assertEquals(cd.SAME_RUN_REASON_9744, cd.recheck9735(null, cd.SAME_RUN_REASON_9744))
    }

    @Test fun openingTickIsNotAnExtraCloseInEitherDirection() {
        // 69 s and 61 s ago are in the same ten-second bar. Its close is 1.0.
        fun withOpeningTick(closes: List<Double>): ChartDirection9607.Run9744 {
            val q = tape(closes)
            val at = now - 69_000L
            q.insertOrdered(at, 1.50, 0.5, true, false, 0, 0, at, 0.0, false, false)
            return cd.runOf9744(q, now)
        }
        val rising = withOpeningTick(listOf(1.0, 1.01, 1.02, 1.03, 1.05, 1.12, 1.14))
        assertEquals(0, rising.swingHighs)
        assertEquals(now - 51_000L, rising.thirdBuyAtMs)
        assertNull(cd.runWait9744(rising, now))
        val unreset = withOpeningTick(listOf(1.0, 1.10, 1.30, 1.10, 1.12, 1.15, 1.18))
        assertEquals(1, unreset.swingHighs)
        assertFalse(unreset.highsFalling)
        assertEquals(cd.SAME_RUN_REASON_9744, cd.runWait9744(unreset, now))
    }

    @Test fun onlyRealPositiveBuySizeStartsTheFirstWaveClock() {
        val q = tape(listOf(1.0, 1.4, 1.2, 1.5))
        for ((i, sol) in listOf(0.0, Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.5).withIndex()) {
            val at = now - 55_000L + i
            q.insertOrdered(at, 1.0, sol, true, i == 4, 0, 0, at, 0.0, false, false)
        }
        assertEquals(4, cd.waveOf9735(q, now, cd.LAUNCH_FLOW_MS_9735, 1.0).buys)
        val r = cd.runOf9744(q, now)
        assertEquals(now - 11_000L, r.thirdBuyAtMs)
        assertNull(cd.runWait9744(r, now))
        assertNull(cd.runWait9744(r, r.thirdBuyAtMs + 29_999L))
        assertEquals(cd.SAME_RUN_REASON_9744, cd.runWait9744(r, r.thirdBuyAtMs + 30_000L))
    }

    @Test fun launchExceptionCannotMaskALateRunAtTheTop() {
        val q = tape(listOf(1.24, 1.0, 1.16, 1.12, 1.17, 1.25, 1.24))
        val share = 1.24 / 1.25
        val marks = TradeTape8100.chartMarksOf9609(q, now, 60_000L, 300_000L, 300_000L, 1_800_000L, 3_000L)
        val direction = cd.wait9607(requireNotNull(cd.tapeRead9609(marks, now)), share)
        assertEquals(cd.HIGH_REASON_9607, direction)
        val flow = cd.waveWait9735(cd.waveOf9735(q, now, cd.LAUNCH_FLOW_MS_9735, share), share)
        assertEquals(cd.TOP_REASON_9735, flow)
        val binding = cd.bindingFlowWait(direction, flow)
        assertNull(binding)
        val reason = cd.recheck9735(direction, binding ?: cd.runWait9744(cd.runOf9744(q, now), now))
        assertEquals(cd.SAME_RUN_REASON_9744, reason)
        assertFalse(com.lifecyclebot.engine.truth.LaneAuthority8577.fireAdvisory9025(reason!!))
        assertEquals(cd.TOP_REASON_9735, cd.bindingFlowWait(null, flow))
        assertEquals(cd.HIGH_REASON_9607, cd.recheck9735(direction, binding))
        for (r in listOf(cd.NO_BUYERS_REASON_9735, cd.SELLERS_REASON_9735))
            assertEquals(r, cd.recheck9735(direction, cd.bindingFlowWait(direction, r)))
    }

    @Test fun routeChecksUseCurrentExecutedFlowEvenWithoutAPriceChange() {
        // The same buy/sell observations must give the same demand answer
        // irrespective of the lane, cap or age of the sealed ticket.
        assertEquals(cd.NO_BUYERS_REASON_9735, cd.demandWait(null))
        assertNull(cd.demandWait(ChartDirection9607.Wave9735(12, 7.98, 3.83, 1.26, Double.NaN)))
        assertNull(cd.demandWait(ChartDirection9607.Wave9735(93, 34.75, 27.06, 0.89, Double.NaN)))
        val q = tape(listOf(1.0, 1.0, 1.0), 40)
        fun demand(at: Long, span: Long = cd.LAUNCH_FLOW_MS_9735) =
            cd.demandWait(cd.waveOf9735(q, at, span, Double.NaN, flowOnly = true))
        assertNull(demand(now))
        assertEquals(cd.NO_BUYERS_REASON_9735, demand(now + 1L))
        assertNull(demand(now + 1L, cd.OLDER_FLOW_MS_9735))
        q.insertOrdered(now, 1.0, 1.5, false, false, 0, 0, now, 0.0, false, false)
        assertEquals(cd.SELLERS_REASON_9735, demand(now))
        q.insertOrdered(now + 1L, 1.0, 0.5, true, false, 0, 0, now + 1L, 0.0, false, false)
        assertEquals(cd.SELLERS_REASON_9735, demand(now))
        assertNull(demand(now + 1L, cd.OLDER_FLOW_MS_9735))
        val route = src("engine/truth/TradePlan7739.kt").substringAfter("fun preBroadcastStageRefusal8850(")
        val check = route.indexOf("ChartDirection9607.demandBeforeSigning(ts, nowMs)")
        assertTrue(check >= 0 && check < route.indexOf("val moved = postDecisionMark8850"))
        assertTrue(route.substring(check, route.indexOf("val moved = postDecisionMark8850")).contains("return reason"))
    }

    @Test fun routedRateRespectsCanonicalUnitBounds() {
        val q = QuoteRouteRate9744
        assertEquals(2.0, q.rateOf9744(40.0, 20.0), 0.0)
        for (invalid in listOf(19.99, 1.0, -1.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY))
            assertTrue(q.rateOf9744(40.0, invalid).isNaN())
        for (invalid in listOf(-1.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY, Double.MIN_VALUE))
            assertTrue(q.rateOf9744(invalid, 100.0).isNaN())
    }

    @Test fun aQuoteAssetIsPricedByItsRouteOnlyFromARealPrice() {
        val q = QuoteRouteRate9744
        assertEquals(1.2, q.rateOf9744(180.0, 150.0), 1e-12)
        assertTrue(q.rateOf9744(Double.NaN, 150.0).isNaN()); assertTrue(q.rateOf9744(180.0, 0.0).isNaN()); assertTrue(q.rateOf9744(0.0, 150.0).isNaN())
        assertTrue(q.fresh9744(1_000L, 61_000L)); assertFalse(q.fresh9744(1_000L, 61_001L)); assertFalse(q.fresh9744(0L, 10L))
        q.resetForTest9744()
        try {
            val stock = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
            val dead = "Dead9744aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa1"
            q.accept9744(listOf(stock, dead), mapOf(stock to 450.0), 5_000L)
            assertTrue(q.statusLine9744().contains("priced=1 unpriced=1"))
            assertTrue("an asset the router does not price has no rate", q.rateSol9744(dead, 6_000L).isNaN())
            assertTrue("a price older than 60 s is not a rate", q.rateSol9744(stock, 5_000L + q.FRESH_MS_9744 + 1L).isNaN())
        } finally { q.resetForTest9744() }
    }

    @Test fun aPairedCoinWithNoRecordOfItsOwnIsReadOnPumpFuns() {
        val paired = setOf("origin=PUMP_PAIRED", "stage=BASE_START", "mcap=10-20k")
        assertEquals(setOf("origin=PUMP", "stage=BASE_START", "mcap=10-20k"), LanePocket8934.pairedParent9744(paired, 0))
        assertEquals(setOf("origin=PUMP", "stage=BASE_START", "mcap=10-20k"), LanePocket8934.pairedParent9744(paired, LanePocket8934.MIN_COINS_8934 - 1))
        assertNull("30 paired coins on record: only its own cells speak", LanePocket8934.pairedParent9744(paired, LanePocket8934.MIN_COINS_8934))
        assertNull("a SOL-curve coin is unchanged", LanePocket8934.pairedParent9744(setOf("origin=PUMP", "stage=BASE_START"), 0))
        assertNull(LanePocket8934.pairedParent9744(setOf("origin=OTHER"), 0))
        assertEquals("ORIGIN8701_PUMP_FRESH_POOL_5K_20K", MarketCohort8701.pairedParentCohort9744("ORIGIN8701_PUMP_PAIRED_FRESH_POOL_5K_20K", 0))
        assertEquals("ORIGIN8701_PUMP_POOL_LT5K", MarketCohort8701.pairedParentCohort9744("ORIGIN8701_PUMP_PAIRED_POOL_LT5K", 29))
        assertNull(MarketCohort8701.pairedParentCohort9744("ORIGIN8701_PUMP_PAIRED_POOL_LT5K", 30))
        assertNull(MarketCohort8701.pairedParentCohort9744("ORIGIN8701_PUMP_POOL_LT5K", 0))
        assertNull(MarketCohort8701.pairedParentCohort9744("ORIGIN8701_OTHER_POOL_LT5K", 0))
    }

    @Test fun wired() {
        val chart = src("engine/truth/ChartDirection9607.kt")
        assertTrue(chart.contains("bindingFlowWait(direction, waveWait9735(it, share))"))
        assertTrue(chart.contains("val run = if (wave != null && flowWait == null && launchHour9744(ts, nowMs))"))
        assertTrue(chart.contains("val waveWait = flowWait ?: runWait"))
        assertTrue(chart.contains("CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)?.let { it in 0L..LAUNCH_HOUR_MS_9744 } == true"))
        val swap = src("network/PumpSwapTape8307.kt")
        assertTrue(swap.contains("val routed = QuoteRouteRate9744.rateSol9744(quote, nowMs)"))
        assertTrue(swap.indexOf("val routed = QuoteRouteRate9744.rateSol9744(quote, nowMs)") > swap.indexOf("return rated9515(RATE_OWN_PRINT_9515, own)"))
        assertTrue("the routed rate is the last source, after every pool and curve", swap.contains("QuoteRouteRate9744.request9744(q, nowMs)"))
        assertTrue(src("engine/truth/LanePocket8934.kt").contains("pairedParent9744(feats,p.paired9744[lane]?:0)"))
        assertTrue(src("engine/truth/FilterLedger9078.kt").contains("if (l.endsWith(PAIRED_BOOK_9744) && (own == null || own.n < MIN_COINS_9078)) readOf(rule, l.removeSuffix(PAIRED_BOOK_9744)) else own"))
        assertTrue(src("engine/truth/MarketCohort8701.kt").contains("pairedParentCohort9744(cohort, stat?.n60 ?: 0)"))
    }
}
