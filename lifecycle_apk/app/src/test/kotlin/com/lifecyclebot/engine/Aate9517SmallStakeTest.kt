package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SmallStake9517
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9517 — R142, owner "Small stake": the fee wall when the learnt stake says skip, the learnt stake when it says trade. */
class Aate9517SmallStakeTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()

    @Test fun the_wall_is_the_round_trip_at_five_percent() {
        assertEquals(0.01512, SmallStake9517.wallSol9517(0.000756), 1e-9)   // the measured fixed round trip
        assertTrue(SmallStake9517.wallSol9517(Double.NaN).isNaN())
        assertTrue(SmallStake9517.wallSol9517(0.0).isNaN())
    }

    @Test fun a_lane_that_says_skip_buys_at_the_wall() {
        // Fewer than 8 closes, or no stake that grows the balance: skip, so the wall.
        assertEquals(0.01512, SmallStake9517.stakeFor9517(null, 0.287, 0.000756), 1e-9)
        assertEquals(0.01512, SmallStake9517.stakeFor9517(DoubleArray(5) { 0.3 }, 0.287, 0.000756), 1e-9)
        val losing = DoubleArray(20) { if (it % 2 == 0) -0.30 else 0.10 }
        assertEquals(0.01512, SmallStake9517.stakeFor9517(losing, 0.287, 0.000756), 1e-9)
    }

    @Test fun a_lane_that_says_trade_buys_its_learnt_stake() {
        val winning = DoubleArray(40) { if (it % 4 == 0) -0.10 else 0.40 }
        val s = SmallStake9517.stakeFor9517(winning, 0.287, 0.000756)
        assertTrue("learnt $s", s > 0.01512 && s <= 0.287 * 0.30 + 1e-9)
    }

    @Test fun the_stake_never_exceeds_the_risk_size_nor_drops_below_the_seal_floor() {
        // The 22:01 buys: risk size 0.0515, wall 0.0151, seal floor wall + 3 % = 0.01557.
        assertEquals(0.01557, SmallStake9517.capped9517(0.0515, 0.01512, 0.01557), 1e-9)
        assertEquals(0.0300, SmallStake9517.capped9517(0.0300, 0.0600, 0.01557), 1e-9)
        assertEquals(0.0420, SmallStake9517.capped9517(0.0515, 0.0420, 0.01557), 1e-9)
        assertEquals(0.0515, SmallStake9517.capped9517(0.0515, Double.NaN, 0.01557), 1e-9)
    }

    @Test fun the_route_minimum_and_the_seal_use_the_small_stake() {
        assertTrue(src("v3/sizing/SmartSizerV3.kt").contains("val wall9517 = com.lifecyclebot.engine.truth.SmallStake9517.wallNow9517()"))
        // superseded by V5.0.9725 (R200, owner: "17% of balance") — the lane stake is recorded beside the order; it no longer sizes it.
        assertTrue(src("engine/FinalDecisionGate.kt").contains("val laneStake9725 = if (config.paperMode) riskSized else com.lifecyclebot.engine.truth.SmallStake9517.seal9517(lane, riskSized,"))
        assertTrue(src("engine/TradePath9074.kt").contains("SmallStake9517.line9517()"))
    }
}
