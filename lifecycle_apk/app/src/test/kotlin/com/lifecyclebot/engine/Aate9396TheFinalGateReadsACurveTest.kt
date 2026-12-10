package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9396 — the final gate's three $500 floors stand aside for a coin on a live, exit-safe pump.fun curve, as the buy door does. */
class Aate9396TheFinalGateReadsACurveTest {
    @Test fun theRule() {
        assertTrue("a live curve that pays its own exits", LaneAgeLiquidityTruth8140.curveFloorExempt9396(false, true))
        assertFalse("a graduated coin keeps the floor", LaneAgeLiquidityTruth8140.curveFloorExempt9396(true, true))
        assertFalse("an unread or stale curve keeps the floor", LaneAgeLiquidityTruth8140.curveFloorExempt9396(false, false))
        assertFalse("an unknown mint is not exempt", LaneAgeLiquidityTruth8140.fdgCurveFloorExempt9396("", false, "T"))
        assertEquals(0.5, LaneAgeLiquidityTruth8140.CURVE_EXIT_MIN_REAL_SOL_8319, 0.0)
    }

    @Test fun theWiring() {
        val f = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(f.contains("ts.lastLiquidityUsd < WATCHLIST_FLOOR && !LaneAgeLiquidityTruth8140.fdgCurveFloorExempt9396(ts.mint, ts.tokenMap.migratedOrGraduated, \"WATCH\")"))
        assertTrue(f.contains("exitCapacityUsd < EXECUTION_FLOOR && !LaneAgeLiquidityTruth8140.fdgCurveFloorExempt9396(ts.mint, ts.tokenMap.migratedOrGraduated, \"EXEC\")"))
        assertTrue(f.contains("liveLiq in 0.000001..500.0 && !LaneAgeLiquidityTruth8140.fdgCurveFloorExempt9396(ts.mint, ts.tokenMap.migratedOrGraduated, \"LIVE500\")"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("LaneAgeLiquidityTruth8140.curveFloorLine9396()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9396."))
    }
}
