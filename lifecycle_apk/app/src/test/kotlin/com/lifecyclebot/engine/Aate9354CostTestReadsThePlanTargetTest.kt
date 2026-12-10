package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9354 — 5.0.9352 LIVE, 6 min up: seven approved buys sized to zero as COST_CONSUMES_MOVE_7807. The cost test read
 * the plan's first partial target; it reads the move the position is held for.
 */
class Aate9354CostTestReadsThePlanTargetTest {
    @Test fun theLargerOfTheFirstAndFullTargetIsRead() {
        assertEquals(40.0, LiveRiskPolicy7807.costTarget9354(8.0, 40.0), 1e-9)
        assertEquals(30.0, LiveRiskPolicy7807.costTarget9354(30.0, 12.0), 1e-9)
        assertEquals(20.0, LiveRiskPolicy7807.costTarget9354(20.0, null), 1e-9)
        assertEquals(20.0, LiveRiskPolicy7807.costTarget9354(20.0, Double.NaN), 1e-9)
    }

    @Test fun aRoundTripStillRefusesAPlanWhoseFullTargetIsInsideTwiceTheCost() {
        assertEquals(LiveRiskPolicy7807.CostVerdict.PASS, LiveRiskPolicy7807.costVerdict(LiveRiskPolicy7807.costTarget9354(8.0, 12.0), 6.71))
        assertEquals(LiveRiskPolicy7807.CostVerdict.OK, LiveRiskPolicy7807.costVerdict(LiveRiskPolicy7807.costTarget9354(8.0, 40.0), 6.71))
    }

    @Test fun theSizerCarriesTheRule() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveRiskPolicy7807.kt").readText()
        // superseded by V5.0.9359 — the gap is counted once
        assertTrue(s.contains("val costMult = when (costVerdictOnce9359(heldMove9354, cost0, i.gapPct9359)) {"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9354. The cost test reads the move the trade is held for"))
    }
}
