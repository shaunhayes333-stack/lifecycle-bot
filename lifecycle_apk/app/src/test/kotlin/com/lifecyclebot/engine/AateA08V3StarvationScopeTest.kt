package com.lifecyclebot.engine

import com.lifecyclebot.v3.decision.FinalDecisionEngine as Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class AateA08V3StarvationScopeTest {
    @Test fun reliefDoesNotCrossBooksAndStillExpiresOnItsOwnExecution() {
        try {
            Decision.recordExecute(isPaperMode = true)
            Decision.recordExecute(isPaperMode = false)
            repeat(49) { Decision.recordNonExecute(isPaperMode = true) }
            assertEquals(0, Decision.getStarvationRelief(isPaperMode = true))
            Decision.recordNonExecute(isPaperMode = true)
            assertEquals(2, Decision.getStarvationRelief(isPaperMode = true))
            assertEquals(0, Decision.getStarvationRelief(isPaperMode = false))
            repeat(101) { Decision.recordNonExecute(isPaperMode = false) }
            assertEquals(4, Decision.getStarvationRelief(isPaperMode = false))
            Decision.recordExecute(isPaperMode = true)
            assertEquals(0, Decision.getStarvationRelief(isPaperMode = true))
            assertEquals(4, Decision.getStarvationRelief(isPaperMode = false))
            Decision.recordExecute(isPaperMode = false)
            assertEquals(0, Decision.getStarvationRelief(isPaperMode = false))
        } finally {
            Decision.recordExecute(isPaperMode = true)
            Decision.recordExecute(isPaperMode = false)
        }
    }
}
