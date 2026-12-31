package com.lifecyclebot.engine

import com.lifecyclebot.network.CachedDns9157
import com.lifecyclebot.util.ClockText9975
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

/** V5.0.9975 — the next heap and CPU churn on 5.0.9973: DNS refreshes, the log feed's clock text, INFO rows the table drops. */
class Aate9975HeapChurnTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun eachHostIsAskedEveryTenMinutesAndAnOlderAnswerIsStillServed() {
        assertEquals(600_000L, CachedDns9157.TTL_MS_9157)
        assertTrue(CachedDns9157.serveStale9182(0L, CachedDns9157.TTL_MS_9157))   // expired: served at once, refreshed behind
        assertTrue(CachedDns9157.STALE_MS_9157 > CachedDns9157.TTL_MS_9157)
    }

    @Test fun theLogClockIsTheSameTextWithoutAFormatter() {
        val zones = listOf("UTC", "Australia/Brisbane", "America/New_York", "Asia/Kolkata")
        val times = listOf(0L, 1_798_725_385_505L, 1_709_208_000_999L, 86_399_999L)
        for (z in zones) for (t in times) {
            val tz = TimeZone.getTimeZone(z)
            val f = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).apply { timeZone = tz }
            assertEquals("$z $t", f.format(java.util.Date(t)), ClockText9975.hms(t, tz))
        }
        assertTrue(src("engine/BotService.kt").contains("val ts   = com.lifecyclebot.util.ClockText9975.hms(System.currentTimeMillis())"))
    }

    @Test fun infoRowsWaitAndOnlyTheNewestTheTableKeepsAreWritten() {
        val log = src("engine/ErrorLogger.kt")
        assertTrue(log.contains("private const val INFO_WRITE_MS_9975 = 10_000L"))
        assertTrue(log.contains("if (infoHold9975.size >= MAX_LOGS) { infoHold9975.pollFirst(); infoNotWritten9975.incrementAndGet() }"))
        assertTrue(log.contains("if (infoHold9975.isNotEmpty() && (urgent || nowMs - infoWrittenAt9975 >= INFO_WRITE_MS_9975)) {"))
        assertTrue("the advisor's tuner rows are written at once", log.contains("private val INFO_NOW_9975 = setOf(\"LlmTuner\")"))
        assertTrue(src("engine/AdvisorKeyAuthority8353.kt").contains("private const val TUNER_COMPONENT_8353 = \"LlmTuner\""))
        val flush = log.substringAfter("private fun flush8818(").substringBefore("private fun holdInfo9975(")
        assertTrue("every row reaches logcat before any wait", flush.indexOf("android.util.Log.i(tag, p.msg)") < flush.indexOf("holdInfo9975(batch, now9975)"))
    }
}
