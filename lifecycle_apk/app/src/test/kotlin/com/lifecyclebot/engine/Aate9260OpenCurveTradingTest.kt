package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OnChainDepth8038
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9260 — an active pump.fun curve still at its opening (under 0.5 real SOL) with 3+ prints in the last minute answers
 * the curve amount and the opening-cap proxy (launch tape, one decision per coin: n18,627 +3.71 % +- 0.80, 12 of 13 days);
 * a quiet empty curve (-2.55 %, 0 of 13) and the 0.5-3 SOL band (-1.11 %) are refused as before.
 */
class Aate9260OpenCurveTradingTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun anOpenCurveTradingNowIsAMarket() {
        val d = OnChainDepth8038
        assertTrue(d.openCurveTrading9260(0.0, 3))
        assertTrue(d.openCurveTrading9260(0.49, 10))
        assertFalse("quiet", d.openCurveTrading9260(0.2, 2))
        assertFalse("the 0.5-3 SOL band is not answered", d.openCurveTrading9260(0.5, 50))
        assertFalse(d.openCurveTrading9260(2.0, 50))
        assertFalse("unknown never passes", d.openCurveTrading9260(null, 50))
        assertFalse(d.openCurveTrading9260(Double.NaN, 50))
        assertFalse(d.openCurveTrading9260(-0.1, 50))
    }

    @Test fun aQuietCoinWithNoPrintsIsNotAnswered() {
        assertFalse(OnChainDepth8038.amountAnswered9260("Quiet9260AAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump", System.currentTimeMillis(), 0.2))
    }

    @Test fun wired() {
        val depth = src("engine/truth/OnChainDepth8038.kt")
        assertTrue(depth.contains("val fire9010 = amountAnswered9260(ts.mint, nowMs, curveReal8046)"))
        assertTrue(depth.contains("if (amountAnswered9260(ts.mint, nowMs, real))"))
        val lp = src("engine/LiquidityOwnership8522.kt")
        assertTrue(lp.split("OnChainDepth8038.amountAnswered9260(mint, nowMs, real)").size == 3)
        assertTrue(src("engine/LaneAgeLiquidityTruth8140.kt").contains("OnChainDepth8038.amountAnswered9260(mint, nowMs, real))"))
        assertTrue(src("network/HeliusCurveTape8354.kt").contains("fun recentPrints9260(mint: String, nowMs: Long, windowMs: Long): Int"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 365. An open curve trading now is a market (9260)"))
    }
}
