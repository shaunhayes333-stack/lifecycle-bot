package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9610 — a lane's role pick waits for the coin's own green chart. In 130 s of 5.0.9609 MOONSHOT and EXPRESS role picks
 * were admitted past "stalled at its own high" 109 times because they read the armed fire's advisory list.
 */
class Aate9610RolePickChartTest {
    @Test fun aRolePickWaitsOnTheChartAndAnArmedFireStillDoesNot() {
        for (reason in listOf(ChartDirection9607.RED_REASON_9607, ChartDirection9607.HIGH_REASON_9607,
                "CANDIDATE_ADMISSION_8136_" + ChartDirection9607.HIGH_REASON_9607)) {
            assertFalse("a role pick waits: $reason", LaneAuthority8577.roleAdvisory9610(reason))
            // superseded by V5.0.9727 — a falling chart binds on a fire too; the stall at the high stays advisory for it (R20)
            assertTrue("a fire: $reason", LaneAuthority8577.fireAdvisory9025(reason) == reason.endsWith(ChartDirection9607.HIGH_REASON_9607))
        }
        // everything else a role pick passed before, it still passes; the never-list still binds
        assertTrue(LaneAuthority8577.roleAdvisory9610("EDGE_MODEL_NEGATIVE_8537"))
        assertTrue(LaneAuthority8577.roleAdvisory9610("NO_PLAN_WAIT_7739"))
        assertFalse(LaneAuthority8577.roleAdvisory9610("SAFETY_REFUSED_8136"))
        assertFalse(LaneAuthority8577.roleAdvisory9610("LIFE_SPENT_9603"))
        assertFalse(LaneAuthority8577.roleAdvisory9610(null))
        val auth = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
        assertTrue(auth.contains("            roleAdvisory9610(d.reason) -> {"))
        assertTrue(auth.contains("        val pass = roleAdvisory9610(reason)"))
        // V5.0.9611 — the two other places a role pick was carried past the chart: the final gate and the entry-state check
        val high = ChartDirection9607.HIGH_REASON_9607
        assertFalse("final gate, role pick", LaneAuthority8577.fireWindowAnswers9074(high, true, listOf("rolePick9221 X")))
        assertTrue(auth.contains("(admission.trace.any { it.startsWith(ROLE_TRACE_9221) } && roleAdvisory9610(reason)))"))
        assertTrue(auth.contains("(if (fire) fireAdvisory9025(reason) else roleAdvisory9610(reason))"))
    }
}
