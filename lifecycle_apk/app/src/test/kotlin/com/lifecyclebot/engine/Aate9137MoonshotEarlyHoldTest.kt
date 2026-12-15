package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.MoonshotTraderAI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9137 — a MOONSHOT position's mode stop (-10 / -12) waits for the 12-minute runner hold to end. */
class Aate9137MoonshotEarlyHoldTest {
    private val moon = File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()

    @Test fun mode_stop_waits_for_the_twelve_minute_hold() {
        assertEquals(12L, MoonshotTraderAI.EARLY_HOLD_MINUTES_9137)
        assertFalse("1.4 to 3.3 minutes in: the runner stop owns the dip", MoonshotTraderAI.modeStopActive9137(2L))
        assertFalse(MoonshotTraderAI.modeStopActive9137(12L))
        assertTrue("past the hold the lane's own mode stop applies", MoonshotTraderAI.modeStopActive9137(13L))
    }

    @Test fun tick_stop_and_check_exit_share_the_rule() {
        assertTrue(moon.contains("if (modeStopActive9137(holdMinutes) && pos.stopLossPct < 0.0) stop = maxOf(stop, pos.stopLossPct)"))
        assertTrue(moon.contains("if (modeStopActive9137(holdMinutes) && pnlPct <= pos.stopLossPct) {"))
        assertFalse("the -10 breather that let -10..-12 mode stops through is gone", moon.contains("pos.stopLossPct > -10.0"))
        // The 8030 runner stop and the early hard floor stay.
        assertTrue(moon.contains("if (holdMinutes <= 12) stop = maxOf(stop, -com.lifecyclebot.engine.ExitDoctrine8169.earlyRunnerStopMag8169(ts, held))"))
        assertTrue(moon.contains("if (holdMinutes <= 12 && pnlPct <= HARD_FLOOR_STOP) {"))
    }
}
