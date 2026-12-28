package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9727 (R194, P1-09) — a refusal resting on a group's record cannot earn back a veto through the mean of the coins it refused. */
class Aate9727GroupVerdictTest {
    @Test fun groupRecordsNeverBindAgain() {
        for (r in listOf("WATCH_FIRST_7994_CELL_NEGATIVE", "WATCH_FIRST_8019_BAND_NEGATIVE", "PICKED_SETUP_RECORD_NEGATIVE_8094",
            "LIVE_SOURCE_PROVEN_LOSING_8536", "PLAYBOOK_SETUP_EXPECTED_NEGATIVE_7948_QUALITY_LP_LOCKED_BASE", "LIVE_UNPROVEN_EDGE_8536",
            "LIVE_INTO_HIGH_UNPROVEN_8545", "LIVE_LAUNCH_UNPROVEN_8559", "LIVE_NATIVE_OPINION_UNPROVEN_8536"))   // V5.0.9810 (R271)
            assertTrue(r, PerCoinTruth9256.groupVerdict9727(r))
    }

    @Test fun theCoinsOwnFactsMayStillEarnTheirPlace() {
        for (r in listOf("CURVE_NOBODY_BOUGHT_8046", "NET_EDGE_COIN_TOO_SLOW_8035", "MANDATE_MOVE_SPENT_9526:MOONSHOT", "CHASING_SPIKE_8065"))
            assertFalse(r, PerCoinTruth9256.groupVerdict9727(r))
    }
}
