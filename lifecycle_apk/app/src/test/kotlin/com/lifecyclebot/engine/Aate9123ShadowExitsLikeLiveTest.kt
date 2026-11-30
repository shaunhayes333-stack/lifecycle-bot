package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ShadowBookExit7948
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9123 — a doctrine lane's shadow position exits as that lane does live, not on the old 15-minute shadow rules. */
class Aate9123ShadowExitsLikeLiveTest {
    private val x = ShadowBookExit7948

    @Test fun aDoctrineLaneRidesLikeLive() {
        // the lane stop, not the config stop
        assertEquals("lane_stop_9123", x.liveExitReason9123("MOONSHOT", -21.0, 5.0, 3L, 10.0, 20.0, true))
        assertNull("inside the lane stop it holds", x.liveExitReason9123("MOONSHOT", -15.0, 5.0, 3L, 10.0, 20.0, true))
        // no +50 % take-profit cap: a +80 % position above its doctrine line rides
        assertNull(x.liveExitReason9123("MOONSHOT", 80.0, 85.0, 20L, 10.0, 20.0, true))
        // the doctrine line trails the peak
        val line = (RunnerDoctrine8584.lineWithStop8719(1.0 + 150.0 / 100.0, 20.0) - 1.0) * 100.0
        assertEquals("doctrine_trail_9123", x.liveExitReason9123("MOONSHOT", line - 1.0, 150.0, 30L, 10.0, 20.0, true))
        // the clock: a position that never reached +50 % times out at 60 min; one that did is held by the doctrine
        assertEquals("timeout_60min_9123", x.liveExitReason9123("MOONSHOT", 4.0, 12.0, 60L, 10.0, 20.0, true))
        assertNull(x.liveExitReason9123("MOONSHOT", 4.0, 12.0, 15L, 10.0, 20.0, true))
        assertNull(x.liveExitReason9123("MOONSHOT", 60.0, 70.0, 240L, 10.0, 20.0, true))
        // no mark: only the timeout (the caller books it on the last mark)
        assertEquals("timeout_60min_9123", x.liveExitReason9123("MOONSHOT", null, Double.NaN, 61L, 10.0, Double.NaN, true))
    }

    @Test fun otherLanesKeepTheOldRules() {
        assertEquals(x.exitReason7948(-12.0, 1L, 10.0), x.liveExitReason9123("CASHGEN", -12.0, 0.0, 1L, 10.0, 30.0, false))
        assertEquals(x.exitReason7948(3.0, 20L, 10.0), x.liveExitReason9123("CASHGEN", 3.0, 3.0, 20L, 10.0, 30.0, false))
    }

    @Test fun wired() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("val shouldExit = com.lifecyclebot.engine.truth.ShadowBookExit7948.liveExitReason9123("))
        assertTrue(ex.contains("lane9123 = try { RunnerDoctrine8584.entryLane8630(ts) } catch (_: Throwable) { \"\" },"))
    }
}
