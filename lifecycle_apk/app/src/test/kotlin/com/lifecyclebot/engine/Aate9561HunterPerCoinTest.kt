package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9561 (R155) — a hunter pick stands on its own coin's evidence; pooled pick books report, never switch it. */
class Aate9561HunterPerCoinTest {
    private val mint = "Hunt9561AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"

    @Test fun aLosingPooledBookNoLongerSwitchesOffAnotherCoinsPick() {
        RunnerHunter9230.resetForTest9230()
        try {
            repeat(RunnerHunter9230.MIN_FORWARD_N_9230) { RunnerHunter9230.gradeForTest9230(if (it % 2 == 0) -40.0 else -22.0, 0.1) }
            assertFalse("the pooled book still prints its loss", RunnerHunter9230.armed9230())
            val now = System.currentTimeMillis()
            RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(now, 1.0e-5, 18.5, 1, 120.0))
            assertTrue(RunnerHunter9230.liveFire9230(mint, now))
            assertEquals("its own score", 18.5, RunnerHunter9230.fireRecord9230(mint, now)!!, 1e-9)
            assertEquals(18.5, RunnerHunter9230.evidence9230(mint, now)!!.meanPct, 1e-9)
        } finally { RunnerHunter9230.resetForTest9230() }
    }

    @Test fun aCoinWithoutItsOwnPositiveScoreCarriesNoPick() {
        RunnerHunter9230.resetForTest9230()
        try {
            val now = System.currentTimeMillis()
            RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(now, 1.0e-5, Double.NaN, 1, 120.0))
            assertFalse(RunnerHunter9230.liveFire9230(mint, now))
            assertNull(RunnerHunter9230.fireRecord9230(mint, now))
            RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(now, 1.0e-5, -3.0, 1, 120.0))
            assertNull(RunnerHunter9230.fireRecord9230(mint, now))
            assertFalse(RunnerHunter9230.ownScore9561(0.0))
            assertTrue(RunnerHunter9230.ownScore9561(12.8))
        } finally { RunnerHunter9230.resetForTest9230() }
    }

    @Test fun theKillSwitchAndWindowStillBind() {
        RunnerHunter9230.resetForTest9230()
        try {
            val now = System.currentTimeMillis()
            RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(now, 1.0e-5, 30.0, 1, 120.0))
            assertNull(RunnerHunter9230.fireRecord9230(mint, now + RunnerHunter9230.FIRE_WINDOW_MS_9230 + 1))
            RunnerHunter9230.enabled9230 = false
            assertNull(RunnerHunter9230.fireRecord9230(mint, now))
        } finally { RunnerHunter9230.enabled9230 = true; RunnerHunter9230.resetForTest9230() }
    }

    @Test fun thePooledOriginCohortNoLongerAnswersPriors() {
        val lane = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
        assertFalse(lane.contains("answersPriors9558"))
        assertFalse(File("src/main/kotlin/com/lifecyclebot/engine/truth/MarketCohort8701.kt").readText().contains("answersPriors9558"))
    }
}
