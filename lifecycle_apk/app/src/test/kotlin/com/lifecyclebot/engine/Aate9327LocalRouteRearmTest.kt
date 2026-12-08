package com.lifecyclebot.engine

import com.lifecyclebot.network.PumpLocalProof9117
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9327 — a failure run stored at the off switch does not keep the local route off across restarts. */
class Aate9327LocalRouteRearmTest {
    private val p = PumpLocalProof9117

    @Test fun aStoredOffRunStartsTheSessionOnWithBothProofsDropped() {
        try {
            p.resetForTest9117(); p.restore9248("5,7,3")
            assertTrue("the route is offered again", p.enabled9117())
            assertTrue("every buy simulates first", p.mustSimulate9117())
            assertTrue("every sell simulates first", p.mustSimulateSell9206())
            assertTrue(p.statusLine9117().contains("on=true rearmedAtStart9327=true"))
        } finally { p.resetForTest9117() }
    }

    @Test fun oneMoreFailureSwitchesItOffForTheSessionAndACleanOneRestoresIt() {
        try {
            p.resetForTest9117(); p.restore9248("0,0,9"); p.noteSim9117("Simulate failed: custom 6000")
            assertFalse(p.enabled9117())
            p.resetForTest9117(); p.restore9248("0,0,3"); p.noteSim9117(null)
            assertTrue(p.enabled9117())
            assertEquals("1,0,0", p.stored9248())
        } finally { p.resetForTest9117() }
    }

    @Test fun aStoredRunBelowTheSwitchIsRestoredAsItWas() {
        try {
            p.resetForTest9117(); p.restore9248("3,3,2")
            assertEquals("3,3,2", p.stored9248())
            assertFalse(p.mustSimulate9117()); assertFalse(p.mustSimulateSell9206())
            assertTrue(p.statusLine9117().contains("rearmedAtStart9327=false"))
        } finally { p.resetForTest9117() }
    }
}
