package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.ProcessExits9030
import com.lifecyclebot.engine.truth.SetupSnapshot9497
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9602 — what the 18:22 report of 5.0.9601 showed on the phone: Android killed the app for CPU twice, the heap sat at 93 %,
 * 583 launches lost the prints they were born with because the buyer book was full, and every one of 1,762 admits rebuilt the
 * whole setup book. Nothing here admits, refuses, sizes or exits a trade.
 */
class Aate9602StabilityAndEarlyPrintsTest {

    @Test fun anExitRowNamesWhatAndroidSaidTheProcessWas() {
        val row = ProcessExits9030.row9030(9, 0, 1_000L, 1_000L + 99L * 60_000L, "com.lifecyclebot.aate", "excessive cpu 8160 limit=2", 0L, 229L * 1024L, 400)
        assertTrue(row, row.contains("imp=CACHED(400)"))
        assertTrue(row, row.contains("EXCESSIVE_RESOURCE_USAGE 99min ago"))
        val fg = ProcessExits9030.row9030(9, 0, 1_000L, 1_000L, "com.lifecyclebot.aate", null, 0L, 0L, 125)
        assertTrue(fg, fg.contains("imp=FOREGROUND_SERVICE(125)"))
    }

    @Test fun anExitRowWithoutImportanceIsTheOldRowExactly() {
        val old = ProcessExits9030.row9030(3, 0, 1_000_000L, 1_000_000L + 42L * 60_000L + 59_000L, "com.lifecyclebot.aate:lab", null, 0L, 0L)
        assertFalse(old, old.contains("imp="))
        assertEquals("", ProcessExits9030.importanceName9602(-1))
        assertEquals("CACHED", ProcessExits9030.importanceName9602(400))
        assertEquals("VISIBLE", ProcessExits9030.importanceName9602(200))
        assertEquals("GONE", ProcessExits9030.importanceName9602(1000))
    }

    private fun bigBooks(): Map<String, List<DoubleArray>> {
        val m = LinkedHashMap<String, List<DoubleArray>>()
        for (i in 0 until 2_000) m["LANE$i|setup-with-a-long-enough-name-to-matter-$i"] = (0 until 12).map { doubleArrayOf(1_797_000_000_000.0 + it * 977.0 + i, (i % 17) * 1.37 - 4.0) }
        return m
    }

    @Test fun aBookOverTheOldBoundIsEncodedOnceNotOnEveryAdmit() {
        val cache = SetupSnapshot9497()
        val books = bigBooks()
        cache.freeze(books, mapOf("a" to "X|x|0"))()
        val firstLen = cache.latest.get()!!.length
        assertTrue("the book must be over the old 256 KiB bound for this test to mean anything: $firstLen", firstLen > 262_144)
        repeat(200) { cache.freeze(books, mapOf("b" to "X|y|$it"))() }
        assertEquals(1L, cache.rebuilds)
        assertEquals(201L, cache.captures)
        assertTrue(cache.latest.get()!!.contains("X|y|199"))
    }

    @Test fun aClosedTradeStillRebuildsTheBook() {
        val cache = SetupSnapshot9497()
        val books = bigBooks()
        cache.freeze(books, emptyMap())()
        cache.invalidate()
        cache.freeze(books, emptyMap())()
        assertEquals(2L, cache.rebuilds)
    }

    @Test fun aBookOverTheNewBoundIsStillNotKept() {
        assertEquals(2 * 1024 * 1024, SetupSnapshot9497.CACHE_MAX_9602)
        val cache = SetupSnapshot9497()
        val huge = LinkedHashMap<String, List<DoubleArray>>()
        for (i in 0 until 40_000) huge["LANE$i|setup-with-a-long-enough-name-to-matter-$i"] = (0 until 12).map { doubleArrayOf(1_797_000_000_000.0 + it * 977.0 + i, i * 0.123) }
        cache.freeze(huge, emptyMap())()
        assertTrue(cache.latest.get()!!.length > SetupSnapshot9497.CACHE_MAX_9602)
        cache.freeze(huge, emptyMap())()
        assertEquals(2L, cache.rebuilds)
    }

    @Test fun theSamplerSleepsOnlyWhenTheAppIsDormantAndFailsOpen() {
        val src = src("engine/HotFrames9031.kt")
        assertTrue(src.contains("internal const val DORMANT_GAP_MS_9602 = 30_000L"))
        assertTrue(src.contains("if (dormant9602()) { dormantSkips9602++; gapMs = DORMANT_GAP_MS_9602; continue }"))
        assertTrue(src.contains("!BotService.isRuntimeActive() && !com.lifecyclebot.AATEApp.isAnyActivityVisible6487()"))
        assertTrue("a failed read must sample", src.contains("} catch (_: Throwable) { false }"))
        HotFrames9031.dormantForTest9602 = true
        try { assertTrue(HotFrames9031.dormant9602()) } finally { HotFrames9031.dormantForTest9602 = null }
        HotFrames9031.dormantForTest9602 = false
        try { assertFalse(HotFrames9031.dormant9602()) } finally { HotFrames9031.dormantForTest9602 = null }
    }

    @Test fun theChartWalkFollowsTheLiveLoopInLiveOnlyAndNeverSkipsPaper() {
        val src = src("engine/truth/RunnerChartStore9521.kt")
        assertTrue(src.contains("!com.lifecyclebot.engine.RuntimeModeAuthority.isLive() ||"))
        assertTrue(src.contains("com.lifecyclebot.engine.LiveFirst9269.mayRunPath9453(\"runnerCharts9521\", BUSY_SLEEP_MS)"))
        assertTrue("a failed read of the gate runs the pass", src.contains("} catch (_: Throwable) { true }"))
        assertTrue(src.contains("heldForLiveFirst9602="))
        // the path gap is at most 30 s, so the 48 h tape is still walked
        assertEquals(30_000L, LiveFirst9269.PATH_GAP_MS_9453)
    }

    private fun tracked(): Int = Regex("trackedMints=(\\d+)").find(BuyerFlow8666.statusLine8790())!!.groupValues[1].toInt()
    private fun counter(name: String): Long = Regex("$name=(\\d+)").find(BuyerFlow8666.statusLine8790())!!.groupValues[1].toLong()

    @Test fun aFullBookTakesAnEarlyPrintByRetiringOneExpiredMintAndNeverALiveOne() {
        BuyerFlow8666.clearForTest()
        val t = 1_797_500_000_000L
        try {
            // one mint whose newest print is 70 s old (outside the 60 s window), 511 with a print now
            BuyerFlow8666.note("OldMint1111111111111111111111111111111pump", "w0", 1.0, true, t - 70_000L, "s-old", t - 70_000L)
            for (i in 1 until 512) BuyerFlow8666.note("Live${i}Mint11111111111111111111111111pump", "w$i", 1.0, true, t, "s$i", t)
            assertEquals(512, tracked())
            BuyerFlow8666.noteBeforeWake9058("NewLaunch1111111111111111111111111111pump", "wn", 2.0, true, t, "s-new", t, t)
            assertEquals(512, tracked())
            assertEquals("the expired mint was retired for the new launch", 1L, counter("earlyRetiredExpired9602"))
            assertEquals(0L, counter("earlyCap9058"))
            // now every mint has a print inside the window: the next early print is dropped, exactly as before
            BuyerFlow8666.noteBeforeWake9058("NewLaunch2222222222222222222222222222pump", "wn", 2.0, true, t, "s-new2", t, t)
            assertEquals(512, tracked())
            assertEquals(1L, counter("earlyRetiredExpired9602"))
            assertEquals(1L, counter("earlyCap9058"))
        } finally { BuyerFlow8666.clearForTest() }
    }

    @Test fun aBookWithRoomIsUnchanged() {
        BuyerFlow8666.clearForTest()
        val t = 1_797_500_000_000L
        try {
            BuyerFlow8666.noteBeforeWake9058("NewLaunch1111111111111111111111111111pump", "wn", 2.0, true, t, "s-new", t, t)
            assertEquals(1, tracked())
            assertEquals(0L, counter("earlyRetiredExpired9602"))
        } finally { BuyerFlow8666.clearForTest() }
    }

    @Test fun anEarlyPrintRetiresOnlyAMintWithNoPrintInsideTheWindow() {
        val src = src("engine/market/BuyerFlow8666.kt")
        assertTrue(src.contains("if(!retireExpired9602(received)){earlyCap9058.incrementAndGet();return}"))
        assertTrue(src.contains("if (nowMs - last > WINDOW_MS && last < oldest) { oldest = last; victim = key }"))
        assertTrue("one mint per admission, never the whole book", src.contains("if (prints.remove(victim) == null) return false"))
        assertTrue(src.contains("earlyRetiredExpired9602="))
        assertTrue("the cap itself is unchanged", src.contains("private const val MAX_MINTS = 512"))
    }

    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
}
