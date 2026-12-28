package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.GreenExitReturn9738
import com.lifecyclebot.engine.truth.RunnerFunnel8297
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import org.junit.Assert.*
import org.junit.Test

class Aate9865CorrectionConsumersTest {
    @Test fun sameEconomicsCorrectionCannotBecomeRunnerWin() {
        val e = CanonicalFinalizedTradeBus6464.Envelope(
            "receipt", 1L, 0.01, 41.0, "mint", "MOONSHOT", "lot", "LIVE", "LIVE_FINALIZED",
            exitReason = "RUNNER_DOCTRINE_TRAIL_8630")
        assertTrue(RunnerFunnel8297.automatic9499(e))
        assertFalse(RunnerFunnel8297.automatic9499(e.copy(economicEventId = "REBUILT7360:proof")))
    }
    @Test fun aCorrectionRetiresGreenReturnWithoutCreatingANewOpportunity() {
        GreenExitReturn9738.resetForTest9738()
        GreenExitReturn9738.noteClose9738("m", "LIVE", .01, 41.0, "PROFIT_LOCK")
        assertTrue(GreenExitReturn9738.lastCloseGreen9738("m", "LIVE"))
        GreenExitReturn9738.noteClose9738("m", "LIVE", .01, 41.0, "PROFIT_LOCK", correction9865 = true)
        assertFalse(GreenExitReturn9738.lastCloseGreen9738("m", "LIVE"))
        assertFalse(GreenExitReturn9738.claimReturn9738("m", "LIVE"))
        GreenExitReturn9738.noteClose9738("m", "LIVE", .01, 41.0, "PROFIT_LOCK")
        assertTrue(GreenExitReturn9738.claimReturn9738("m", "LIVE"))
        GreenExitReturn9738.resetForTest9738()
    }
}
