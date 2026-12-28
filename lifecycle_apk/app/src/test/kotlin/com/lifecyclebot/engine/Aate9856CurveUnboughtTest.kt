package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9856 (R401) — chill frog (+9,703 %) refused at 1 s on a fresh curve that had no buyers yet; it waits and is asked again. */
class Aate9856CurveUnboughtTest {
    private val below = "LANE_LIQ_BELOW_FLOOR_8140_MOONSHOT"

    @Test fun aFreshActiveCurveBelowTheBarWaitsInsteadOfRefusing() {
        assertTrue(LaneAgeLiquidityTruth8140.curveUnbought9856(below, curveLane = true, activeFreshCurve = true))
    }

    @Test fun poolsGraduatedOrStaleCurvesAndOtherLanesKeepTheRefusal() {
        assertFalse("not a fresh active curve", LaneAgeLiquidityTruth8140.curveUnbought9856(below, true, false))
        assertFalse("an established lane", LaneAgeLiquidityTruth8140.curveUnbought9856(below, false, true))
        assertFalse("another refusal", LaneAgeLiquidityTruth8140.curveUnbought9856("LANE_MCAP_TOO_LOW", true, true))
    }

    @Test fun theWaitIsTheUnhydratedDeferThatTheLanesAreAskedAgainOn() {
        assertTrue(HydrationReeval8343.unhydratedDefer8343("LANE_LIQ_UNHYDRATED_DEFER_8140_MOONSHOT"))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/LaneAgeLiquidityTruth8140.kt").readText()
        assertTrue(s.contains("count8140(\"LANE_LIQ_CURVE_UNBOUGHT_DEFER_9856_\$l\")\n            return \"LANE_LIQ_UNHYDRATED_DEFER_8140_\$l\""))
        assertTrue(s.contains("!com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint)"))
    }
}
