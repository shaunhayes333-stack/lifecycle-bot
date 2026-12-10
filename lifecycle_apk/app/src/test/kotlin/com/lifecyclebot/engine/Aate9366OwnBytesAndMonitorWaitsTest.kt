package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9366 — a job is charged its own thread's bytes, a label tick is split, and a fresh sheet is read without the monitor. */
class Aate9366OwnBytesAndMonitorWaitsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theThreadCounterIsReadAcrossOneWrap() {
        assertEquals(10L, AllocMeter9261.wrapDelta9366(5L, 15L))
        assertEquals(20L, AllocMeter9261.wrapDelta9366(0xffffffffL - 9L, 10L))
    }

    @Test fun aJobIsMeteredOncePerHalfHour() {
        assertTrue(AllocMeter9261.ownDue9366(null, 1_000L))
        assertTrue(!AllocMeter9261.ownDue9366(1_000L, 1_000L + 29L * 60_000L))
        assertTrue(AllocMeter9261.ownDue9366(1_000L, 1_000L + 30L * 60_000L))
    }

    @Test fun theOwnColumnStaysBlankUntilMetered() {
        assertEquals("", JobCost8813.ownCol9366(0.0, 0L, 0.0))
        assertEquals(" own=12MB/runs2 max=8MB", JobCost8813.ownCol9366(12.0, 2L, 8.0))
        JobCost8813.recordOwn9366("own9366", 5L * 1024 * 1024)
        assertTrue(JobCost8813.statusLine8813().contains("own=5MB/runs1"))
    }

    @Test fun theMonitorWaitBands() {
        assertEquals(0, SpecialistBuild8522.band9366(0L))
        assertEquals(1, SpecialistBuild8522.band9366(10L))
        assertEquals(3, SpecialistBuild8522.band9366(1_000L))
        assertEquals(5, SpecialistBuild8522.band9366(162_020L))
        assertEquals("independent", SpecialistBuild8522.local8522("m9366") { "independent" })
        assertTrue(SpecialistBuild8522.statusLine9366().startsWith("mintMonitorWait9366{<10ms="))
    }

    @Test fun theLockFreeReuseIsTheLockedPathsReuseTest() {
        val sheet = ToolkitSignalSheet.fallbackSheet(com.lifecyclebot.data.TokenState("m9366"))
        assertSame(sheet, ToolkitSignalSheet.reusable9366(sheet, 0L, true, true))
        assertNull(ToolkitSignalSheet.reusable9366(sheet, 2_501L, true, true))
        assertNull(ToolkitSignalSheet.reusable9366(sheet, 0L, false, true))
        assertNull(ToolkitSignalSheet.reusable9366(sheet, 0L, true, false))
        assertNull(ToolkitSignalSheet.reusable9366(sheet, -1L, true, true))
        val t = src("engine/ToolkitSignalSheet.kt")
        assertTrue(t.contains("lockFreeHit9366(ts, classification, advisory) ?: SpecialistBuild8522.local8522(ts.mint) {"))
        assertTrue(t.contains("cached?.takeIf { sameInputs && sameMode && ageMs in 0L..CACHE_TTL_MS }"))
    }

    @Test fun theWiring() {
        val j = src("engine/JobCost8813.kt")
        assertTrue(j.contains("val own9366: AllocMeter9261.Own9366? = AllocMeter9261.ownBegin9366(name)"))
        assertTrue(j.contains("recordOwn9366(name, AllocMeter9261.ownEnd9366(own9366))"))
        assertTrue(j.contains("AllocMeter9261.ownSample9366()   // V5.0.9366"))
        val a = src("engine/AllocMeter9261.kt")
        assertEquals("the counters start in one place", 2, a.split("android.os.Debug.startAllocCounting()").size)
        assertEquals("the counters stop in one place", 2, a.split("android.os.Debug.stopAllocCounting()").size)
        val l = src("engine/truth/ForwardReturnLabeler7731.kt")
        for (i in 0..3) assertEquals(2, l.split("sec9366(sec9366, $i)").size)
        assertTrue(l.contains("\${sectionsLine9366()}]"))
        assertTrue(src("engine/TradePath9074.kt").contains("ToolkitSignalSheet.lockFreeLine9366()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("A job is charged its own bytes; a fresh sheet waits for no monitor (9366)"))
    }
}
