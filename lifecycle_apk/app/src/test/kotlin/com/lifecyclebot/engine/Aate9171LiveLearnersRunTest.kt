package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.RunnerModel8861
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** V5.0.9171 — the launch-age and catch heads learn the live entry models by running, so they run unless memory is hard. */
class Aate9171LiveLearnersRunTest {
    @Before fun reset() { EngineBudget9133.resetForTests9133() }
    @After fun clean() { EngineBudget9133.resetForTests9133() }

    @Test fun aLiveLearnerRunsOnBatteryWhileNotArmed() {
        EngineBudget9133.chargingForTest9133 = false; EngineBudget9133.behindForTest9133 = false
        assertTrue(EngineBudget9133.mayRun9133("launchAge9073"))
        assertTrue(EngineBudget9133.mayRun9133("catchHead9069"))
        assertFalse("the lab still waits for the charger", EngineBudget9133.mayRun9133("strategyLab"))
        EngineBudget9133.behindForTest9133 = true
        assertFalse("memory pressure still holds it", EngineBudget9133.mayRun9133("launchAge9073"))
        assertTrue(EngineBudget9133.statusLine9133().contains("the live learners launchAge9073/catchHead9069/pathShelf9575/xsDesk/hlDesk/smartMoney8756 always run"))   // V5.0.9842 (R301) — the two desks too; V5.0.9855 (R600) — and the wallet grader
    }

    /** V5.0.9172 — the launch-age head may learn what its rows banked, as the runner model does (9166). */
    @Test fun theLaunchAgeHeadCanLearnWhatARowBanked() {
        // V5.0.9175 — names spelled out: an object's nested class and an enum class cannot be reached through a value alias
        val x = DoubleArray(LaunchAge9073.FEATURES_9073.size)
        val r = LaunchAge9073.Row9073("A", 1L, 20, x, booleanArrayOf(true, true), doubleArrayOf(-12.0, 900.0))
        assertTrue(LaunchAge9073.y9172(r, 0, RunnerModel8861.Target9167.DOUBLED) == 1.0)
        assertTrue(LaunchAge9073.y9172(r, 0, RunnerModel8861.Target9167.BANKED) == -0.12)
        assertTrue("clipped at +500 %", LaunchAge9073.y9172(r, 1, RunnerModel8861.Target9167.BANKED) == 5.0)
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchAge9073.kt").readText()
        assertTrue(src.contains("for (tg in RunnerModel8861.Target9167.values()) for (s in STOPS_9073.indices)"))
        assertTrue(src.contains("val m = fit(rows, s, atMs, tg) ?: return null"))
    }
}
