package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ConfirmedHold
import com.lifecyclebot.engine.truth.PositionExcursion8082.Excursion
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import org.junit.Assert.*
import org.junit.Test

class AateConfirmedHoldTest {
    private val held = Excursion(-23.58, -42.15, 2200L, 3702L, 46,
        "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", ExitReturnBasis9465.NET_SOL_ON_COST, 0.000000083)

    @Test fun delayedSettlementDoesNotExtendHoldingPeriod() {
        val result = ConfirmedHold.labels(held, 1000, 2400, 2700, 3000, 4753)
        assertEquals(held.mfePct, result.high, 0.0)
        assertTrue(result.low.isNaN())
        assertEquals(-42.15, held.maePct, 0.0)
        assertTrue(ConfirmedHold.labels(held.copy(maeAtMs=3000),1000,2400,2700,3000,4753).low.isNaN())
    }
    @Test fun inWindowExtremaSurviveIndependently() {
        val result = ConfirmedHold.labels(held.copy(mfeAtMs=999,maeAtMs=2999),1000,2400,2700,3000,4753)
        assertTrue(result.high.isNaN())
        assertEquals(held.maePct, result.low, 0.0)
        assertEquals(held.mfePct,ConfirmedHold.labels(held,1000,2400,2700,4000,4753).high,0.0)
    }
    @Test fun noClockNoBasisOrNoObservationStaysUnknown() {
        for (result in listOf(
            ConfirmedHold.labels(null,1000,2400,2700,3000,4753),
            ConfirmedHold.labels(held,1000,2400,0,3000,4753),
            ConfirmedHold.labels(held,1000,2400,2700,2300,4753),
            ConfirmedHold.labels(held,1000,2400,2700,3000,2900),
            ConfirmedHold.labels(held.copy(returnBasis9465=ExitReturnBasis9465.MIXED),1000,2400,2700,3000,4753),
            ConfirmedHold.labels(held.copy(denominator9465=Double.NaN),1000,2400,2700,3000,4753)))
            assertTrue(result.high.isNaN() && result.low.isNaN())
    }
}
