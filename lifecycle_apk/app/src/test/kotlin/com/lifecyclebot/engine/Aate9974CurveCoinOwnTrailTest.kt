package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9974 (R512) — 1 Jan 03:13-03:17, 5.0.9973 live. 3d2rAL (MOONSHOT, pump.fun curve): peak +138.6 % at 212 s; the lifecycle
 * hold held every trail to half its peak gain (+69 %). Its own R from its 10 s closes was 15-19 % of price, so its own line sat
 * near +96 %: the coin ranged +112..136 % until the owner sold at +119 %, and fell 70 % below that in the hour after.
 */
class Aate9974CurveCoinOwnTrailTest {
    @Test fun theCoinsOwnLineSitsNearPlus96() {
        val line = CoinExit9452.coinTrail9974(138.6, 18.0)!!
        assertEquals(95.65, line, 0.01)                                   // 2.386 x 0.82 - 1
        assertFalse(LifecycleHold8065.coinTrailDue9974(112.1, line))      // its lowest mark before the owner sold
        assertTrue(LifecycleHold8065.coinTrailDue9974(95.0, line))
        assertNull(CoinExit9452.coinTrail9974(12.0, 18.0))                // not yet +R: no trail
    }

    @Test fun theHoldSellsOnTheLineAndTheDoctrineDoesNotHoldIt() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/LifecycleHold8065.kt").readText()
        assertTrue(src.contains("curveTrailCrossed9974(ts, g, nowMs) -> \"LIFECYCLE_COIN_STOP_FLOOR_TRAIL_8065_9974_"))
        assertTrue(src.contains("return coinTrailDue9974(g, line) && onCurve9974(ts.mint, nowMs)"))
        // STOP_FLOOR is in the doctrine's never-held list, so its line (+50 % at a 2.4x peak) does not hold this sale
        val doctrine = File("src/main/kotlin/com/lifecyclebot/engine/RunnerDoctrine8584.kt").readText()
        assertTrue(doctrine.contains("\"STOP_FLOOR\", \"RUNNER_GREEN_FLOOR\""))
    }
}
