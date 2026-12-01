package com.lifecyclebot.engine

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
        assertTrue(EngineBudget9133.statusLine9133().contains("the live learners launchAge9073/catchHead9069 always run"))
    }
}
