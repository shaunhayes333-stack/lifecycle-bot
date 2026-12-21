package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusCurveTape8354
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9420 — a logs frame with no "Program data: " line (no CreateEvent, no TradeEvent) is counted, never queued or parsed. */
class Aate9420EventlessFramesTest {
    @Test fun theFilter() {
        assertEquals("Program data: ", HeliusCurveTape8354.PROGRAM_DATA_9420)
        assertTrue(HeliusCurveTape8354.CREATE_LINE_PREFIX_8840.startsWith(HeliusCurveTape8354.PROGRAM_DATA_9420))
        val t = File("src/main/kotlin/com/lifecyclebot/network/HeliusCurveTape8354.kt").readText()
        val enqueue = t.substringAfter("private fun enqueueLogs9247(").substringBefore("@Synchronized private fun startLogsWorker9247(")
        assertTrue(enqueue.indexOf("if (!text.contains(PROGRAM_DATA_9420)) { noEventFrames9420.incrementAndGet(); return }") in 1 until enqueue.indexOf("logsQueue9247.offer(QueuedLogsFrame9654(text, arrivedMs))"))
        assertTrue(HeliusCurveTape8354.handoffLine9247().contains("noEventNotQueued9420="))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9420."))
    }
}
