package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PositionExcursion8082 as X
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9426 — the hold excursion's save runs after the map's bin lock is released, on its own writer
 * (14:40 report: the open-position tick loop BLOCKED 31 s in ConcurrentHashMap.compute < PositionExcursion8082.observe on BADGER).
 */
class Aate9426NoWriteUnderTickLockTest {
    @Test fun theExcursionIsStillExact() {
        X.clearForTest()
        X.observe("p9426", 10.0, "T", 1_000L)
        X.observe("p9426", 24.1, "PEAK", 7_000L)
        X.observe("p9426", -5.3, "T", 14_000L)
        val e = X.forClose("p9426")!!
        assertEquals(24.1, e.mfePct, 1e-9)
        assertEquals(-5.3, e.maePct, 1e-9)
        assertEquals("PEAK", e.source)
        assertEquals(3, e.samples)
        assertTrue(X.line9426().startsWith("excursionWriter9426{"))
        X.clearForTest()
    }

    @Test fun noDatabaseWriteInsideCompute() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/PositionExcursion8082.kt").readText()
        val compute = s.substringAfter("book.compute(positionId) { _, prev ->").substringBefore("toSave9426?.let { persistLater9426(positionId, it) }")
        assertFalse("no save inside the bin lock", compute.contains("LearningPersistence"))
        assertTrue(compute.contains("toSave9426 = next"))
        assertTrue(s.contains("writeInOrder9426 { LearningPersistence.save(key(positionId), \"\") }"))
        assertTrue(s.contains("writeInOrder9426 { LearningPersistence.save(ARCHIVE_KEY_9397, text) }"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/ExitSweepTiming7264.kt").readText().contains("PositionExcursion8082.line9426()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9426."))
    }
}
