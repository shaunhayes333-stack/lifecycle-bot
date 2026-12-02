package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9188 — a paper position on a dead feed with no executable quote is a pulled pool: booked as the total loss live took. */
class Aate9188PaperPoolGoneTest {
    @Test fun aPulledPoolBooksItsLoss() {
        assertTrue(Executor.poolGone9188(executableFresh = false))
        assertFalse("a coin that still quotes keeps its last mark", Executor.poolGone9188(executableFresh = true))
        assertEquals(4.813458e-12, Executor.poolGonePrice9188(4.813458e-6), 1e-20)
        assertEquals(0.0, Executor.poolGonePrice9188(Double.NaN), 0.0)
        assertTrue("still a data-quality exit, excluded from learning as before", Executor.POOL_GONE_9188.startsWith("data_quality_"))
        val reason = Executor.POOL_GONE_9188 + "feedAge12m_held25m"
        assertTrue("not vetoed as a price-based exit on the dead mark",
            com.lifecyclebot.engine.truth.MissingMarkExitVeto6835.evaluate("m9188", 1.0, 0L, reason).allow)
    }

    @Test fun wired() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("val poolGone9188 = isPaperRT() && poolGone9188(executableFresh6651)"))
        assertTrue(ex.contains("val price = if (reason.startsWith(POOL_GONE_9188)) poolGonePrice9188(initialProjection7858.entryPrice)"))
    }
}
