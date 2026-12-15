package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9557RunnerHunterDecisiveLossTest {

    @Test fun pureDecisiveLossNeedsThirtyGradesAndTwoStandardErrors() {
        assertTrue(RunnerHunter9230.decisiveLoss9557(36, -31.0, 7.5))
        assertFalse(RunnerHunter9230.decisiveLoss9557(29, -31.0, 7.5))
        assertFalse("within two SE of zero", RunnerHunter9230.decisiveLoss9557(40, -5.0, 3.0))
        assertFalse(RunnerHunter9230.decisiveLoss9557(40, 12.0, 3.0))
        assertFalse(RunnerHunter9230.decisiveLoss9557(40, Double.NaN, 3.0))
    }

    @Test fun the9555ForwardRecordDisarmsBeforeSixtyPicks() {
        RunnerHunter9230.resetForTest9230()
        try {
            repeat(RunnerHunter9230.DECISIVE_LOSS_N_9557 - 1) { RunnerHunter9230.gradeForTest9230(if (it % 2 == 0) -40.0 else -22.0, 0.1) }
            assertTrue("below the decisive count the shipped record still stands", RunnerHunter9230.armed9230())
            RunnerHunter9230.gradeForTest9230(-31.0, 0.1)
            assertFalse(RunnerHunter9230.armed9230())
            val mint = "Hunt9557AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
            RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(System.currentTimeMillis(), 1.0e-5, 30.0, 1, 120.0))
            assertNull("a decisively losing hunter serves no live pick", RunnerHunter9230.fireRecord9230(mint))
        } finally {
            RunnerHunter9230.resetForTest9230()
        }
    }

    @Test fun aWinningOrUndecidedRecordStaysArmed() {
        RunnerHunter9230.resetForTest9230()
        try {
            repeat(RunnerHunter9230.DECISIVE_LOSS_N_9557) { RunnerHunter9230.gradeForTest9230(if (it % 2 == 0) 40.0 else -15.0, 1.0) }
            assertTrue(RunnerHunter9230.armed9230())
            RunnerHunter9230.resetForTest9230()
            repeat(RunnerHunter9230.DECISIVE_LOSS_N_9557) { RunnerHunter9230.gradeForTest9230(if (it % 2 == 0) 20.0 else -26.0, 0.2) }
            assertTrue("a loss inside two SE is not decisive", RunnerHunter9230.armed9230())
        } finally {
            RunnerHunter9230.resetForTest9230()
        }
    }
}
