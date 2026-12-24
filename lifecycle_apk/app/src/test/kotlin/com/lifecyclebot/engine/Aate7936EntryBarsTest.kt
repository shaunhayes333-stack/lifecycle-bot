package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexLedger7885
import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.truth.CanonicalEntryFloor7266
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.7936, superseded in part by V5.0.9727 — no lane's closes raise the bar for a new coin; every lane has one WAIT margin. */
class Aate7936EntryBarsTest {
    @Test fun aLanesClosesNeverRaiseTheBarForANewCoin() {
        // Was: evidencedRaise7936(10.0, 15) = 10 and waitMargin7936(false, 0.6, 30) = 25 (EXPRESS and MOONSHOT at 50 / 75).
        assertEquals(15.0, CanonicalEntryFloor7266.ownBar9727(15.0, null), 1e-9)
        assertEquals(15.0, CanonicalEntryFloor7266.ownBar9727(15.0, 50.0), 1e-9)
        assertEquals(10.0, CanonicalEntryFloor7266.WAIT_MARGIN_9727, 1e-9)
    }

    @Test fun everyLaneWaitsOnTheSameMarginWhateverItsRecord() {
        // Was: waitMargin7936 = 10 for a cold lane, 25 for a lane that had lost, 12.5 when half matured.
        for (lane in listOf("SHITCOIN", "MOONSHOT", "EXPRESS", "QUALITY", "CORE", "MANIPULATED")) {
            val r = CanonicalEntryFloor7266.resolve(lane)
            assertEquals(lane, 10.0, r.waitFloor - r.floor, 1e-9)
        }
    }

    @Test fun aLaneThatEarnedLowerKeepsItsLowerBar() {
        assertEquals(0.0, CanonicalEntryFloor7266.ownBar9727(15.0, 0.0), 1e-9)
        assertEquals(10.0, CanonicalEntryFloor7266.ownBar9727(15.0, 10.0), 1e-9)
    }

    @Test fun noTriggerExploresUntilMeasured() {
        assertFalse(LanePlaybook7907.noTriggerMeasured7936(null))
        val thin = CortexLedger7885.Stat().apply { repeat(10) { add(-5.0, false) } }
        assertFalse(LanePlaybook7907.noTriggerMeasured7936(thin))
        val mature = CortexLedger7885.Stat().apply { repeat(45) { add(-5.0, false) } }
        assertTrue(LanePlaybook7907.noTriggerMeasured7936(mature))
    }
}

/** V5.0.7937 — scoring reflects the lane playbook. */
class Aate7937PlaybookScoreTest {
    @Test fun playbookScoreReadsExpectedReturnAndConfluence() {
        // superseded: 8535 §C05 — the display is a range-preserving shape (50 ± 50·tanh(x/8)), no longer 10 points per % clipped at ±5 %
        assertEquals(50.0, LanePlaybook7907.scoreOf7937(0.0, 0), 1e-9)
        assertEquals(50.0 + 50.0 * kotlin.math.tanh(1.0 / 8.0), LanePlaybook7907.scoreOf7937(1.0, 0), 1e-9)
        assertEquals(LanePlaybook7907.scoreOf7937(1.0, 0) + 6.0, LanePlaybook7907.scoreOf7937(1.0, 2), 1e-9)
        assertTrue(LanePlaybook7907.scoreOf7937(-9.0, 0) in 5.0..15.0)
        assertEquals(100.0, LanePlaybook7907.scoreOf7937(8.0, 5), 1e-9)   // confluence can still fill the display cap
    }
}
