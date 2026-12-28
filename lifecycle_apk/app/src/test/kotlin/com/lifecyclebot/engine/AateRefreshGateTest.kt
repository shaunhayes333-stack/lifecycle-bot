package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.FearGreedAI.Companion.RefreshGate9793
import org.junit.Assert.*
import org.junit.Test

class AateRefreshGateTest {
    @Test fun aCompletedReadCannotLeaveAnotherCallerWithAStalePermit() {
        val gate = RefreshGate9793()
        var other = false
        assertTrue(gate.claim {
            other = gate.claim { 101L }
            if (other) gate.finish()
            100L
        })
        assertFalse(other)
        assertFalse(gate.claim { error("busy worker must not sample time") })
        gate.finish()
        assertFalse(gate.claim { 300099L })
        assertTrue(gate.claim { 300100L })
        gate.finish()
    }

    @Test fun aBrokenClockReleasesThePermitAndRollbackCanRetry() {
        val gate = RefreshGate9793()
        assertTrue(runCatching { gate.claim { error("clock") } }.isFailure)
        assertTrue(gate.claim { 9000L })
        gate.finish()
        assertTrue(gate.claim { 8000L })
        gate.finish()
        assertFalse(gate.claim { 8001L })
    }
}
