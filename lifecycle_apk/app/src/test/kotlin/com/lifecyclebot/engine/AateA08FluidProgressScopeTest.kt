package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AateA08FluidProgressScopeTest {
    /** V5.0.9790 (R254) replaced the per-book progress read: no book's trade count or win rate is read for progress at all. */
    @Test fun progressReadsNoBook() {
        val src = File("src/main/kotlin/com/lifecyclebot/v3/scoring/FluidLearningAI.kt").readText()
        assertTrue(src.contains("fun getLearningProgress(): Double = NO_AVERAGE_PROGRESS_9790"))
        assertFalse(src.contains("progressReadA08"))
        assertFalse(src.contains("earnedCeiling"))
    }
}
