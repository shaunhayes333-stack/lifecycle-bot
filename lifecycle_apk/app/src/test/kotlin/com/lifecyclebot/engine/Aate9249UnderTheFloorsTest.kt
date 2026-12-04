package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9249 — every first close of a pump.fun launch over 35-300 SOL of market cap pays +6.7 .. +11.3 % with no selection
 * (57,077 launches, 12 of 12 days at 45 / 60 / 80 SOL, filled up to 30 s late); the lanes' cap / liquidity floors sit above
 * that zone and stopped the runner hunter's picks there. A live pick's host floor no longer stops the grab lane.
 */
class Aate9249UnderTheFloorsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aFloorIsLookedPastOnlyForAPickAndNeverAWall() {
        val g = RunnerGrabLane8343
        assertTrue(g.pickAdapts9249("NATIVE_MCAP_TOO_LOW"))
        assertTrue(g.pickAdapts9249("NATIVE_LANE_LIQ_BELOW_FLOOR"))
        assertFalse("zero liquidity is a wall", g.pickAdapts9249("NATIVE_ZERO_LIQ"))
        assertFalse("safety binds", g.pickAdapts9249("NATIVE_RUG_RISK_MCAP"))
        assertFalse("missing data binds", g.pickAdapts9249("NATIVE_LANE_LIQ_UNHYDRATED_DEFER"))
        assertFalse("a score mandate is the 8343 rule's, not a floor", g.pickAdapts9249("NATIVE_THRESHOLD_FAIL_SCORE"))
        assertFalse("no live pick in a test process: the floor stands", g.pickMandate9249("NATIVE_MCAP_TOO_LOW", "x", 0L))
        assertTrue(g.pickMandate9249("NATIVE_THRESHOLD_FAIL_SCORE", "x", 0L) == g.mandateRefusal8343("NATIVE_THRESHOLD_FAIL_SCORE"))
    }

    @Test fun theHostAndTheDoorReadIt() {
        assertTrue(src("engine/RunnerGrabLane8343.kt").contains("!it.eligible && it.authoritative && pickMandate9249(it.reason, ts.mint, nowMs)"))
        val b = src("engine/BotService.kt")
        assertTrue(b.contains("val grabPick9249 = mint.isNotBlank() && RunnerGrabLane8343.pickMandate9249(reason, mint) && RunnerGrabLane8343.admitted8343(mint, lane)"))
        assertTrue(b.contains("val retired = runner8113 || grab8343 || grabPick9249 || edge8869 || "))
        assertTrue(RunnerGrabLane8343.floorsLine9249().startsWith("pickFloors9249["))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 354. The money is under the lanes' floors (9249)"))
    }
}
