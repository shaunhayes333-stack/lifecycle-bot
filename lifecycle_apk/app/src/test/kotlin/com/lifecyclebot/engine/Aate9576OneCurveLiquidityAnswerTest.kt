package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9576 (R160) — one liquidity answer before the final gate, and it reads the curve. BotService's own $1,500 floor
 * and FatalRiskChecker's own $250 collapse bar had no curve reading; both now ask the owner that sits beside the curve
 * rule. A pool keeps both bars (money safety); a coin on an active, exit-safe pump.fun curve is judged by its curve.
 */
class Aate9576OneCurveLiquidityAnswerTest {
    private val t = LaneAgeLiquidityTruth8140
    private val v3 = IntakeUnknownTruth8418

    @Test fun aPoolUnderTheFloorIsThinAndACurveThatPaysItsExitsIsNot() {
        assertEquals(1_500.0, t.PRE_FDG_POOL_FLOOR_USD_9576, 0.0)
        // 3XVFew69 on 15 Dec (5.0.9546): $544 of read liquidity, MOONSHOT score 52, EXPRESS score 53
        assertTrue("a pool at \$544 is thin", t.preFdgThinPool9576(544.0, curveExempt = false))
        assertFalse("the same reading on an exit-safe curve is not", t.preFdgThinPool9576(544.0, curveExempt = true))
        assertTrue("just under the floor", t.preFdgThinPool9576(1_499.99, curveExempt = false))
        assertFalse("at the floor", t.preFdgThinPool9576(1_500.0, curveExempt = false))
        assertTrue("an empty pool", t.preFdgThinPool9576(0.0, curveExempt = false))
    }

    @Test fun notReadIsNotALiquidityRefusalAndNotANumberIsNotAnAnswer() {
        assertFalse("-1 = not read, as before", t.preFdgThinPool9576(-1.0, curveExempt = false))
        assertTrue("NaN stays thin, as before", t.preFdgThinPool9576(Double.NaN, curveExempt = false))
        assertFalse("-1 at runtime", t.preFdgThinPool9576("Mint9576", -1.0, "T"))
        assertFalse("above the floor at runtime reads no curve", t.preFdgThinPool9576("Mint9576", 51_297.0, "T"))
    }

    @Test fun aCoinWithNoCurveReadKeepsTheFloor() {
        // no curve has been read for these mints in a unit test: unread or stale curve = not exempt (R71)
        assertTrue(t.preFdgThinPool9576("Mint9576NoCurveRead", 544.0, "T"))
        assertTrue("a blank mint is never exempt", t.preFdgThinPool9576("", 544.0, "T"))
    }

    @Test fun theV3CollapseBarReadsTheSameCurve() {
        assertEquals(250.0, v3.V3_COLLAPSE_USD_9576, 0.0)
        assertTrue("a pool at \$250 has collapsed", v3.v3CollapseRefuses9576(250.0, activeCurveExitSafe = false))
        assertTrue("a pool at \$0 has collapsed", v3.v3CollapseRefuses9576(0.0, activeCurveExitSafe = false))
        assertFalse("an exit-safe curve has not", v3.v3CollapseRefuses9576(120.0, activeCurveExitSafe = true))
        assertFalse("above the bar", v3.v3CollapseRefuses9576(250.01, activeCurveExitSafe = false))
        assertTrue("no curve read: the bar stands", v3.v3CollapseRefuses9576("Mint9576NoCurveRead", 120.0))
        assertFalse("above the bar at runtime reads no curve", v3.v3CollapseRefuses9576("Mint9576NoCurveRead", 1_600.0))
        // the gate one step earlier and the fatal check agree on every curve reading under both bars
        for (liq in listOf(0.0, 120.0, 250.0)) for (curve in listOf(true, false)) {
            assertEquals("liq=$liq curve=$curve", v3.v3FloorRefuses8418(liq, 500.0, curve), v3.v3CollapseRefuses9576(liq, curve))
        }
    }

    @Test fun theOldComparisonsAreGoneAndBothSitesAskTheOwner() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertFalse("BotService keeps no liquidity floor of its own", bot.contains("LANE_PROBE_MIN_LIQ_USD"))
        assertTrue(bot.contains("val liqOk = !LaneAgeLiquidityTruth8140.preFdgThinPool9576(mintForProbe, liquidityUsd, \"PREFDG\")"))
        assertTrue(bot.contains("if (LaneAgeLiquidityTruth8140.preFdgThinPool9576(mint, liquidityUsd, \"CHARTBUY\")) return null"))
        assertTrue("the drop is filed under its own name", bot.contains("edgeSymbol4529, \"THIN_POOL_UNDER_PRE_FDG_FLOOR_9576\", laneBase.entryScore"))
        val fatal = File("src/main/kotlin/com/lifecyclebot/v3/risk/FatalRiskChecker.kt").readText()
        assertFalse("FatalRiskChecker keeps no raw collapse bar", fatal.contains("candidate.liquidityUsd <= 250.0"))
        assertTrue(fatal.contains("IntakeUnknownTruth8418.v3CollapseRefuses9576(candidate.mint, candidate.liquidityUsd)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## One liquidity answer before the final gate, and it reads the curve (9576)"))
    }
}
