package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** V5.0.9386 — an advisory sheet build never holds up the trading worker: it builds only when the coin's monitor is free. */
class Aate9386AdvisoryStandsAsideTest {
    @Test fun anAdvisoryBuildIsSkippedWhileTheMonitorIsHeld() {
        val mint = "Mint9386AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val held = CountDownLatch(1); val release = CountDownLatch(1)
        val t = Thread { SpecialistBuild8522.local8522(mint) { held.countDown(); release.await(5, TimeUnit.SECONDS) } }
        t.start()
        assertTrue(held.await(5, TimeUnit.SECONDS))
        val before = SpecialistBuild8522.advisorySkips9386()
        assertNull(SpecialistBuild8522.localIfFree9386(mint) { 1 })
        assertEquals(before + 1, SpecialistBuild8522.advisorySkips9386())
        release.countDown(); t.join(5_000)
        assertEquals(7, SpecialistBuild8522.localIfFree9386(mint) { 7 })
        assertEquals("the guard is released", 0, SpecialistBuild8522.activeMints8522())
    }

    @Test fun aCoinTheWorkerCyclesIsLeftToTheWorker() {
        assertTrue(ToolkitSignalSheet.workerCycling9386(1_000L, 1_000L + ToolkitSignalSheet.WORKER_RECENT_MS_9386))
        assertFalse(ToolkitSignalSheet.workerCycling9386(1_000L, 1_001L + ToolkitSignalSheet.WORKER_RECENT_MS_9386))
        assertFalse(ToolkitSignalSheet.workerCycling9386(null, 5L))
        val t = File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
        assertTrue(t.contains("val built = advisoryBuild9386(ts, classification) ?: return@launch"))
        assertTrue(t.contains("noteWorker9386(ts.mint)   // V5.0.9386"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9386."))
    }
}
