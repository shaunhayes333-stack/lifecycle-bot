package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9979 (R629) — the report is built below the bot's threads, in one buffer, and names the sections that cost the time. */
class Aate9979ReportBuildTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun eachSectionIsGivenTheTimeSpentWritingIt() {
        val text = "===== A =====\n" + "a".repeat(100) + "\n===== B =====\n" + "b".repeat(100) + "\n===== C =====\nc\n"
        val bStart = text.indexOf("===== B"); val cStart = text.indexOf("===== C")
        // 10 ms writing A, then 70 ms while B grew, then 5 ms into C, then 15 ms more to the end
        val at = longArrayOf(10_000_000L, 80_000_000L, 85_000_000L)
        val len = intArrayOf(bStart - 5, cStart - 2, text.length)
        val line = ReportBuild9979.line9979(text, at, len, 3, 0L, 100_000_000L, 100L, -1L, 1L)
        assertTrue(line, line.contains("ms=100 chars=${text.length} sections=3 allocMB=-"))
        assertTrue(line, line.contains("slowest{B=70ms · C=20ms · A=10ms}"))
    }

    @Test fun theBuildIsSizedOnceAndRunsAtBackgroundPriority() {
        val phc = src("engine/PipelineHealthCollector.kt")
        val dump = phc.substringAfter("fun dumpText(): String {").substringBefore("private fun ")
        assertTrue(dump.contains("val sb = StringBuilder(ReportBuild9979.capacity())"))
        assertTrue(dump.contains("ReportBuild9979.begin(sb)"))
        assertTrue(phc.contains("return ReportBuild9979.end(sb)"))
        assertTrue(phc.contains("sb.append(\"  \").append(ReportBuild9979.line()).append(' ').append(ReportCopy9988.lastLine9988).append('\\n')"))
        val rb = src("engine/ReportBuild9979.kt")
        assertTrue(rb.contains("android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)"))
        assertTrue("the caller's priority is given back", rb.contains("android.os.Process.setThreadPriority(b.priorPriority)"))
        assertTrue(src("ui/PipelineHealthActivity.kt").contains(
            "// V5.0.9979 (R629) — the whole Copy (build, budget, clipboard text, sections, file) runs below the bot's threads"))
        assertEquals(64 * 1024, ReportBuild9979.capacity().coerceAtMost(64 * 1024))
    }
}
