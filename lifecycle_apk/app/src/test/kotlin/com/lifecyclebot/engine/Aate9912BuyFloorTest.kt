package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinRecord9909
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9912 (R604) — a curve the coin's own buys have filled is not read at $0. Ck1sZx (Supertrump, +6,380 %) and 8w3PDT
 * (+376 %) reached the launch lanes at liq=$0 on a curve reading older on the chain than the buys after it (5.0.9902 report).
 */
class Aate9912BuyFloorTest {
    private val t0 = 1_798_572_206_000L
    @Before fun clean() { CoinRecord9909.resetForTest9909() }
    @After fun after() { CoinRecord9909.resetForTest9909() }

    /** pump.fun's invariant: a curve with [realSol] real SOL prices a token at (30 + real)^2 / (30 x 1.073e9) SOL. */
    private fun spot(realSol: Double) = (30.0 + realSol) * (30.0 + realSol) / (30.0 * 1.073e9)

    @Test fun aBuysOwnPriceIsAFloorUnderTheCurvesDepth() {
        val floor = CoinRecord9909.curveFloorOf9912(spot(9.0))
        assertTrue("under the true 9 SOL, by the fee only ($floor)", floor < 9.0 && floor > 8.7)
        // a buy's average price sits under the curve's price after it, so the floor never passes the true depth
        for (real in listOf(0.5, 2.0, 9.0, 30.0, 80.0)) assertTrue(CoinRecord9909.curveFloorOf9912(spot(real)) <= real)
        assertTrue("the curve's opening price is no depth", CoinRecord9909.curveFloorOf9912(spot(0.0)).isNaN())
        assertTrue("beyond a complete curve is not an active curve", CoinRecord9909.curveFloorOf9912(spot(90.0)).isNaN())
        assertTrue(CoinRecord9909.curveFloorOf9912(Double.NaN).isNaN())
    }

    @Test fun ck1sZxsBuysAfterTheReadingGiveItsDepthAndASellAfterThemDoesNot() {
        val m = "Ck1sZx9912"
        val pxSol = 3.06e-6 / 58.7                                            // the report's $3.06e-6 at SOL $58.7
        CoinRecord9909.trade9909(m, pxSol * 0.9, t0 + 400L, isBuy = true)
        CoinRecord9909.trade9909(m, pxSol, t0 + 900L, isBuy = true)
        val at = LongArray(1)
        val floor = CoinRecord9909.curveBuyFloorSol9912(m, readingAtMs = t0, atOut = at)
        assertTrue("about 10 SOL in the curve, not \$0 ($floor)", floor in 10.0..11.0)
        assertEquals(t0 + 900L, at[0])
        assertTrue("a reading newer than the buy stands", CoinRecord9909.curveBuyFloorSol9912(m, t0 + 900L).isNaN())
        CoinRecord9909.trade9909(m, pxSol * 0.95, t0 + 1_500L, isBuy = false)
        assertTrue("a sell after the buy takes the floor away", CoinRecord9909.curveBuyFloorSol9912(m, t0).isNaN())
        CoinRecord9909.trade9909(m, pxSol * 0.97, t0 + 1_200L, isBuy = true)    // an older buy arriving late changes nothing
        assertTrue(CoinRecord9909.curveBuyFloorSol9912(m, t0).isNaN())
        CoinRecord9909.trade9909(m, pxSol, t0 + 2_000L, isBuy = true)
        assertTrue(CoinRecord9909.curveBuyFloorSol9912(m, t0 + 1_000L) in 10.0..11.0)
        assertTrue("no record, no floor", CoinRecord9909.curveBuyFloorSol9912("never9912", 0L).isNaN())
    }

    @Test fun theLanesLiquidityReadTakesTheFloorOnlyForAnActiveSolCurve() {
        val src = sequenceOf("src/main/kotlin/com/lifecyclebot/engine/truth/LiquidityTruth8037.kt", "app/src/main/kotlin/com/lifecyclebot/engine/truth/LiquidityTruth8037.kt")
            .map(::File).first { it.exists() }.readText()
        val h = src.substringAfter("fun hydrate8037(ts: TokenState): Double {")
        assertTrue(h.indexOf("buyFloor9912(ts, curveReal, now)") in 0 until h.indexOf("OnChainDepth8038.chainDepthRead8551(ts.mint, now)"))
        val f = src.substringAfter("private fun buyFloor9912(").substringBefore("fun buyFloorLine9912")
        for (need in listOf("isGraduated7392(mint)) return", "solCurveKnown9865(mint)) return", "floor <= (curveReal ?: 0.0)) return", "TokenFacts.Rank.CHAIN, at[0], now"))
            assertTrue(need, f.contains(need))
    }
}
