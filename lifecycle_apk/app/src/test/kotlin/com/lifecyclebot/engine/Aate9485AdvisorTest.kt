package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope
import org.junit.Assert.*
import org.junit.Test

class Aate9485AdvisorTest {
    @Test fun manualProceedsCannotEvidenceAnAutomatedExit() {
        val trade = Envelope("id", 10L, 0.001, 2.7, "mint", "QUALITY", mode = "LIVE", exitReason = "MANUAL")
        val result = CanonicalFinalizedTradeBus6464.advisorCloses9482(1L, 20L, listOf(trade))
        assertTrue(result.contains("manual exit excluded"))
        assertFalse(result.contains("returnPct="))
        assertTrue(CanonicalFinalizedTradeBus6464.advisorCloses9482(1L, 20L,
            listOf(trade.copy(exitReason = "TRAIL"))).contains("returnPct=2.7"))
    }
}
