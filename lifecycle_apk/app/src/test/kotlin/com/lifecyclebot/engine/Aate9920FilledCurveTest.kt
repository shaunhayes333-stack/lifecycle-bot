package com.lifecyclebot.network

import com.lifecyclebot.network.PumpRoute9118.Hop9118
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9920 (R506) — UXK6kw (5.0.9902 live, bought on its curve): the curve filled about 1,047 s after the buy and the floor's
 * sale landed through the PumpSwap pool at 1,077 s, -2.1 %. A kept curve route is not built once its curve has filled.
 */
class Aate9920FilledCurveTest {
    private val sol = PumpLocalTx9117.WSOL_9117
    // a standard pump curve at the buy: 1,073,000,000 virtual / 793,100,000 real tokens (6 decimals)
    private val bought = PumpLocalTx9117.Curve9117(1_073_000_000_000_000L, 30_000_000_000L, 793_100_000_000_000L, false,
        false, false, sol, 30L, 0L)

    @Test fun aRowAtTheCurvesFixedFloorIsAFilledCurve() {
        assertTrue(PumpRoute9118.curveFilled9920(bought, 279_900_000.0))
        assertTrue(PumpRoute9118.curveFilled9920(bought, 279_899_999.0))
        assertFalse(PumpRoute9118.curveFilled9920(bought, 300_000_000.0))
        assertFalse(PumpRoute9118.curveFilled9920(bought, Double.NaN))
    }

    @Test fun theTokensLeftMoveWithTheReserves() {
        val hop = Hop9118.Curve("UXK6kwmzfMHE7h3x1wurKYKPhGaqEhosmgac3rspump", sol, bought, PumpLocalTx9117.TOKEN_PROGRAM_9117, 0L,
            PumpRoute9118.Global9118(15_000_000L, 0L))
        val now = PumpRoute9118.withReserves9730(hop, 60.0, 500_000_000.0) as Hop9118.Curve
        assertEquals(500_000_000_000_000L - 279_900_000_000_000L, now.curve.realTokens)
    }

    @Test fun theKeptCurveRouteAsksTheFilledTest() {
        val r = listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/com/lifecyclebot/network/PumpRoute9118.kt") }.first { it.isFile }.readText()
        assertTrue(r.contains("?.takeIf { obs -> !curveFilled9920(k.hop.curve, obs.virtualTokens)"))
    }
}
