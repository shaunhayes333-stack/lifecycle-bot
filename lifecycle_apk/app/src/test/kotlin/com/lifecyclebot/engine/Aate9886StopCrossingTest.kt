package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import org.junit.Assert.*
import org.junit.Test

class Aate9886StopCrossingTest {
    private val exit = CoinExit9452

    // The journal carries a truncated gross trigger and separate net estimates.
    // Test both possible paths through the observed trigger bucket. The export
    // does not contain the raw tick sequence needed to classify the actual sale.
    private fun paired(r: Double, gross: Double) {
        val armed = exit.R_DEFAULT_PCT_9452
        assertEquals(1.0, exit.decideLoss9456(gross, r)!!.second, 0.0)
        for (prior in listOf(gross, gross - 0.1)) {
            val line = exit.activeRisk(armed, r, prior, gross, gross)
            assertEquals(armed, line, 0.0)
            assertNull(exit.decideLoss9456(gross, line))
            assertNull(exit.decide9832(gross, gross, line, Double.NaN, false))
            val lower = gross - 0.01
            val next = exit.activeRisk(line, r, gross, lower, gross)
            assertEquals(r, next, 0.0)
            assertEquals(1.0, exit.decideLoss9456(lower, next)!!.second, 0.0)
        }
        // The same ending mark reached on a decline still sells immediately.
        val falling = exit.activeRisk(armed, r, gross + 0.1, gross, gross + 0.1)
        assertEquals(1.0, exit.decideLoss9456(gross, falling)!!.second, 0.0)
    }

    @Test fun qingGuiFeeFloorDoesNotBackdateACrossing() {
        val paid = 100.0 * 0.000289360505 / 0.016872101
        val r = exit.pricedRisk(0.3, paid, 3)
        assertEquals(1.7150235468599908, r, 1e-12)
        paired(r, -2.5)
    }

    @Test fun dittmannSwingIsIndependentOfTheNetLiquidationSeries() {
        val paid = 100.0 * 0.000103109865 / 0.019357573
        val r = exit.pricedRisk(1.4834346635806184, paid, 4)
        assertEquals(1.4834346635806184, r, 0.0)
        paired(r, -3.5)
    }

    @Test fun theExistingLineSeedCollapseAndPriorCrossingAlwaysProtect() {
        fun sell(armed: Double, target: Double, prior: Double, g: Double, peak: Double) {
            val line = exit.activeRisk(armed, target, prior, g, peak)
            assertEquals(1.0, exit.decideLoss9456(g, line)!!.second, 0.0)
        }
        sell(12.0, 2.0, Double.NaN, -3.0, -3.0)
        sell(2.0, 2.0, -3.0, -2.5, -2.5)
        sell(12.0, 2.0, -3.0, -30.0, -3.0)
        sell(12.0, 2.0, -3.0, -2.5, -1.0)
        sell(12.0, 2.0, -13.0, -12.5, -12.5)
        val reclaimed = exit.activeRisk(12.0, 2.0, -3.0, -1.0, -1.0)
        assertEquals(2.0, reclaimed, 0.0)
        sell(reclaimed, 2.0, -1.0, -2.0, -1.0)
        // V5.0.9915 (R504): the take is the early lock, +20 % for an R of 2 % (was +2R = +4 %)
        assertNull(exit.decide9832(4.0, 4.0, reclaimed, Double.NaN, false))
        assertEquals(0.5, exit.decide9832(20.0, 20.0, reclaimed, Double.NaN, false)!!.second, 0.0)
    }

    @Test fun rattleStyleFractionalRiskStaysVisibleAndTwoRStillSellsHalf() {
        // R0 in the old reason establishes the interval (0, 1). The exact
        // old risk is unknown. Use a fractional control inside that interval.
        val r = 0.475
        assertNull(exit.decide9832(0.949, 0.949, r, Double.NaN, false))
        // V5.0.9915 (R504): +2R (+0.95 %) is under the round trip; the lock waits for +20 % on so quiet a coin
        assertNull(exit.decide9832(7.0, 7.0, r, Double.NaN, false))
        val take = exit.decide9832(20.0, 20.0, r, Double.NaN, false)!!
        assertEquals("COINEXIT_9452_TAKE_PROFIT_LOCK_9915_R0.475_20PCT", take.first)
        assertEquals(0.5, take.second, 0.0)
        assertNull(exit.decide9832(7.0, 7.0, r, Double.NaN, true))
        assertEquals("COINEXIT_9452_STOP_FLOOR_TRAIL_R0.475_7PK_6PCT",
            exit.decide9832(6.0, 7.0, r, Double.NaN, true)!!.first)
        assertEquals("COINEXIT_9452_TAKE_PROFIT_LOCK_9915_R12_24PCT",
            exit.decide9832(24.0, 24.0, 12.0, Double.NaN, false)!!.first)
    }

    @Test fun liveBarRepricePreservesTheNextIntrabarStop() = barReprice(false)

    @Test fun confirmedPartialFreezesTheArmedLineAcrossLaterTicksAndBars() = barReprice(true)

    private fun barReprice(confirmedPartial: Boolean) {
        val mint = "stopCross${System.nanoTime()}"
        val t = 1_798_631_680_068L
        val ts = TokenState(mint, symbol = "TEST", position = Position(qtyToken = 100.0,
            entryPrice = 1.0, costSol = 1.0, entryTime = t, tradingMode = "MOONSHOT",
            isPaperPosition = false, positionId = "LIVE:$mint"))
        val sales = mutableListOf<String>()
        fun mark(offset: Long, px: Double) {
            ts.lastPrice = px
            ts.lastPriceUpdate = t + offset
            assertTrue(exit.onMark9452(ts, px, t + offset) { _, fraction, reason ->
                assertEquals(1.0, fraction, 0.0)
                sales.add(reason)
            })
        }
        mark(8_000L, 0.975)
        mark(18_000L, 0.978)
        mark(28_000L, 0.975)
        mark(31_000L, 0.975)
        mark(31_000L, 0.975)
        mark(31_100L, 0.976)
        assertTrue(sales.isEmpty())
        if (confirmedPartial) ts.position = ts.position.copy(partialSoldPct = 25.0)
        mark(31_101L, 0.975)
        if (confirmedPartial) {
            mark(48_000L, 0.960)
            assertTrue(sales.isEmpty())
            mark(48_001L, 0.870)
            assertTrue(sales.single().startsWith("COINEXIT_9452_HARD_STOP_R12_"))
        }
        assertTrue(sales.single().startsWith("COINEXIT_9452_HARD_STOP_"))
    }
}
