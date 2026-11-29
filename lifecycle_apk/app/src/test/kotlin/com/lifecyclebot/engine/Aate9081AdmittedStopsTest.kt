package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9081 — every admitted coin not bought names the step it stopped at, and every safety refusal keeps its finding
 * with the check's numbers for the runner ledger.
 */
class Aate9081AdmittedStopsTest {
    private val d = DecisionEpisode8535
    private val t0 = 1_800_000_000_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theStepAnAdmittedCoinStoppedAt() {
        assertNull("bought", d.stop9081("ALLOW", listOf("OWNER", "INTENT", "TICKET", "EXEC")))
        assertEquals("NO_FINAL_GATE_READ", d.stop9081("", emptyList()))
        assertEquals("FDG_BLOCK:NO_PLAN_WAIT_7739", d.stop9081("BLOCK:NO_PLAN_WAIT_7739:CURRENT_STAGE_PULLBACK", emptyList()))
        assertEquals("FDG_ALLOW_NO_OWNER", d.stop9081("ALLOW", emptyList()))
        assertEquals("OWNER_NO_INTENT", d.stop9081("ALLOW", listOf("OWNER")))
        assertEquals("INTENT_NO_TICKET", d.stop9081("ALLOW", listOf("OWNER", "INTENT")))
        assertEquals("TICKET_NOT_EXECUTED", d.stop9081("ALLOW", listOf("OWNER", "INTENT", "TICKET")))
    }

    @Test fun oneCoinOnceAtItsLatestEpisodeAndTheSafetyFindingKept() {
        d.clearForTest8535()
        try {
            d.noteAdmission8535("SHITCOIN", "MintA", 1L, "ADMIT", "ok", null, emptyList(), t0)
            d.noteFdg8535("SHITCOIN", "MintA", 1L, false, "NO_PLAN_WAIT_7739:X", t0)
            d.noteAdmission8535("SHITCOIN", "MintA", 2L, "ADMIT", "ok", null, emptyList(), t0 + 1_000L)
            d.noteFdg8535("SHITCOIN", "MintA", 2L, true, null, t0 + 1_000L)
            d.noteAdmission8535("MOONSHOT", "MintB", 1L, "ADMIT", "ok", null, emptyList(), t0)
            d.noteAdmission8535("MOONSHOT", "MintC", 1L, "REFUSE", "SAFETY_REFUSED_8136", null,
                listOf("x", "safety=HARD_BLOCK:LP only 12% locked (needs 70%)"), t0)
            assertEquals(mapOf("FDG_ALLOW_NO_OWNER" to 1, "NO_FINAL_GATE_READ" to 1), d.stops9081(t0 + 120_000L))
            assertTrue("not settled yet", d.stops9081(t0 + 30_000L).isEmpty())
            assertEquals("HARD_BLOCK:LP only 12% locked (needs 70%)", d.safetyFinding9081("MintC"))
        } finally { d.clearForTest8535() }
        assertTrue(src("engine/TradePath9074.kt").contains("DecisionEpisode8535.stops9081(nowMs)"))
        assertTrue(src("engine/truth/RunnerCapture8017.kt").contains("runnerSafety9081[\$safety9081]"))
    }
}
