package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9591 (R169) — an ungraduated pump.fun coin is not refused as below the liquidity floor on a curve reading older than 30 s. */
class Aate9591StaleCurveReadTest {
    private val now = 1_797_440_000_000L

    @Test fun aCurveReadingOlderThanThirtySecondsOrAbsentIsNotACurrentReading() {
        assertTrue("the create frame, 40 minutes old", LaneAgeLiquidityTruth8140.staleCurveRead9591(true, false, now - 40L * 60_000L, now))
        assertTrue(LaneAgeLiquidityTruth8140.staleCurveRead9591(true, false, now - 30_001L, now))
        assertTrue("no curve reading at all", LaneAgeLiquidityTruth8140.staleCurveRead9591(true, false, null, now))
        assertTrue(LaneAgeLiquidityTruth8140.staleCurveRead9591(true, false, 0L, now))
        assertTrue("stamped in the future", LaneAgeLiquidityTruth8140.staleCurveRead9591(true, false, now + 1L, now))
    }

    @Test fun adverseControlsAFreshThinCurveAGraduatedCoinAndAnOffPumpCoinAreStillJudgedOnTheirReading() {
        assertFalse("a fresh reading is the coin's liquidity, however small", LaneAgeLiquidityTruth8140.staleCurveRead9591(true, false, now - 5_000L, now))
        assertFalse(LaneAgeLiquidityTruth8140.staleCurveRead9591(true, false, now - 30_000L, now))
        assertFalse("a graduated coin's liquidity is its pool", LaneAgeLiquidityTruth8140.staleCurveRead9591(true, true, null, now))
        assertFalse("not a pump.fun coin", LaneAgeLiquidityTruth8140.staleCurveRead9591(false, false, null, now))
    }

    @Test fun onlyABelowFloorRefusalBecomesAWaitAndTheExemptionStillComesFirst() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/LaneAgeLiquidityTruth8140.kt").readText()
        val fn = s.substringAfter("fun laneLiquidityRefusal8140(lane: String, liquidityUsd: Double, laneFloorUsd: Double, mint: String): String? {").substringBefore("\n    }\n")
        assertTrue(fn.indexOf("activeCurveExitSafe8319(mint)") in 0 until fn.indexOf("curveReadStale9591(mint"))
        assertTrue(fn.contains("refusal9591.startsWith(\"LANE_LIQ_BELOW_FLOOR_8140\") && curveReadStale9591(mint, System.currentTimeMillis())"))
        assertTrue(fn.contains("return \"LANE_LIQ_UNHYDRATED_DEFER_8140_\$l\""))
        assertTrue("every other verdict is returned as it was", fn.trimEnd().endsWith("return refusal9591"))
    }
}
