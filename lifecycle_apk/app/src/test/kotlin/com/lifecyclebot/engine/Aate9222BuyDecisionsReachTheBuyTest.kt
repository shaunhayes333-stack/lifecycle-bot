package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BasePocket8904
import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9222 — 3 Dec 14:36 on 5.0.9220, 11.4 min: evidence coins 217 -> admitted 50 -> final gate allowed 1 -> ticket 1 ->
 * bought 0. 47 of the admits were base-pocket coins and the buy door refused off-pump thin pools 69 times
 * (PRETRADE_HARD_BLOCK_OFF_PUMP_THIN_LIQUIDITY_9127); the model's picks were admitted 172 times and the final gate's plan
 * wait (265) and score floor (23) asked only for a fire.
 */
class Aate9222BuyDecisionsReachTheBuyTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aModelPickIsAnsweredAtTheFinalGateAsAtTheAdmissionAndTheEdgeGate() {
        val pick = listOf("${LaneAuthority8577.PICK_TRACE_9022} pred=12.0")
        assertTrue(LaneAuthority8577.fireWindowAnswers9074("NO_PLAN_WAIT_7739:CURRENT_STAGE_PULLBACK", true, pick))
        assertTrue(LaneAuthority8577.fireWindowAnswers9074("CANONICAL_V3_SCORE_FLOOR_7243", true, pick))
        assertFalse("a danger stage binds", LaneAuthority8577.fireWindowAnswers9074("NO_PLAN_WAIT_7739:CURRENT_STAGE_DUMPING", true, pick))
        assertFalse("safety binds", LaneAuthority8577.fireWindowAnswers9074("SAFETY_REFUSED_8136", true, pick))
        assertFalse("not admitted", LaneAuthority8577.fireWindowAnswers9074("CANONICAL_V3_SCORE_FLOOR_7243", false, pick))
        assertFalse("no pick, fire or role", LaneAuthority8577.fireWindowAnswers9074("CANONICAL_V3_SCORE_FLOOR_7243", true, listOf("x")))
    }

    @Test fun aPocketCoinTheLiveDoorRefusesCarriesNoEvidence() {
        assertTrue("off pump.fun under the door's line, live", BasePocket8904.doorRefuses9222("OTHER", 5_200.0, live = true))
        assertTrue(BasePocket8904.doorRefuses9222("OTHER", 8_699.0, live = true))
        assertFalse("at the line", BasePocket8904.doorRefuses9222("OTHER", PreTradeHardGate.OFF_PUMP_MIN_LIQ_USD_9127, live = true))
        assertFalse("pump.fun coins are not this rule's", BasePocket8904.doorRefuses9222("PUMP", 5_200.0, live = true))
        assertFalse("paper still learns it", BasePocket8904.doorRefuses9222("OTHER", 5_200.0, live = false))
        assertTrue(BasePocket8904.doorRefusedCount9222() >= 0L)
        assertTrue(src("engine/truth/BasePocket8904.kt").contains("else if (liveDoorRefuses9222(origin, ts.lastLiquidityUsd)) { doorRefused9222.incrementAndGet(); null }"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 328. A buy decision reaches the buy (9222)"))
    }
}
