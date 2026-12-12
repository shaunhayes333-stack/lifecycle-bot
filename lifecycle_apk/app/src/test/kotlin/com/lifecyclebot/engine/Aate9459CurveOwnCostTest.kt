package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NetEdge8030
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9459 — a coin on an active SOL pump.fun curve is charged its own curve's trip, never the lane's venue-blind median. */
class Aate9459CurveOwnCostTest {
    @Test fun only_a_keyed_live_curve_takes_its_own_trip() {
        assertFalse(NetEdge8030.activeSolCurve9459(""))
        assertFalse(NetEdge8030.activeSolCurve9459("NoCurveKeyKnownHere1111111111111111111pump"))   // no curve key read: the lane rule
        assertTrue(NetEdge8030.curveOwnCostLine9459().startsWith("curveOwnCost9459[n="))
    }

    @Test fun wired_before_the_lane_median() {
        val ne = File("src/main/kotlin/com/lifecyclebot/engine/truth/NetEdge8030.kt").readText()
        val own = ne.indexOf("if (activeSolCurve9459(mint)) { curveOwnCost9459.incrementAndGet(); return model + gap }")
        assertTrue(own in 0 until ne.indexOf("val measured = (try { CostLedger7962.measuredMedianPct8329(lane, 2) } catch (_: Throwable) { null }) ?: return model"))
        // V5.0.9465 — the original curve exemption/order remains, and other venues also respect the mark/fee distinction.
        assertTrue(ne.contains("RoundTrip8418.markLift8418(mark9465,"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("NetEdge8030.curveOwnCostLine9459()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9459."))
    }
}
