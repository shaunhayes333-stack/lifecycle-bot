package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import com.lifecyclebot.engine.truth.LiveRiskPolicy7807.CostVerdict
import com.lifecyclebot.engine.truth.SizingNetEdge8153
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9359 — the band gap (an expected loss beyond the stop) was doubled with the fee trip in the cost test: a thin-pool
 * EXPRESS trade (6.71 % trip + 20-point gap) had to clear ~54 % to pass; now 2 x 6.71 + 20 = ~33 %.
 */
class Aate9359GapCountedOnceTest {
    @Test fun theGapIsCountedOnce() {
        // EXPRESS mandate 30 % (no plan) / LAUNCH_EARLY full target 100 %; trip 6.71, gap 20 → cost 26.71
        assertEquals(CostVerdict.PASS, LiveRiskPolicy7807.costVerdict(50.0, 26.71))            // before: refused
        assertEquals(CostVerdict.OK, LiveRiskPolicy7807.costVerdictOnce9359(50.0, 26.71, 20.0)) // 30 vs 6.71
        assertEquals(CostVerdict.PASS, LiveRiskPolicy7807.costVerdictOnce9359(30.0, 26.71, 20.0)) // 10 <= 13.42: still refused
    }

    @Test fun noGapIsJudgedExactlyAsBefore() {
        for (t in listOf(5.0, 13.0, 20.0, 40.0)) assertEquals(LiveRiskPolicy7807.costVerdict(t, 6.71), LiveRiskPolicy7807.costVerdictOnce9359(t, 6.71, 0.0))
        assertEquals(LiveRiskPolicy7807.costVerdict(30.0, 6.71), LiveRiskPolicy7807.costVerdictOnce9359(30.0, 6.71, Double.NaN))
    }

    @Test fun theRouteMinimumReadsTheSameTest() {
        assertEquals("ROUTE_MIN_COST_CONSUMES_MOVE_8153", SizingNetEdge8153.promotionRefusal8153(0.05, 1.0, 1.0, 50.0, 26.71, Double.NaN))
        assertNull(SizingNetEdge8153.promotionRefusal8153(0.05, 1.0, 1.0, 50.0, 26.71, Double.NaN, 20.0))
    }

    @Test fun allThreeSitesCarryTheRule() {
        val l = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveRiskPolicy7807.kt").readText()
        assertTrue(l.contains("val costMult = when (costVerdictOnce9359(heldMove9354, cost0, i.gapPct9359)) {"))
        assertTrue(l.contains("executableFloor8269, tradeable8153, laneRoom8153, heldMove9354, minCost7840, gross8606, i.gapPct9359)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/SizingQuoteRecheck8153.kt").readText()
            .contains("costVerdictOnce9359(seal.firstTargetPct - drift, effectiveCost, seal.gapPct9359)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/NetEdge8030.kt").readText().contains("RunnerHunter9230.earnedFire9727(mint, nowMs)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9359. The cost test counts the dump gap once"))
    }
}
