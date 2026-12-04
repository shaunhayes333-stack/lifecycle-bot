package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusCurveTape8354
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9247 — 4 Dec 15:48 report (5.0.9246): the program tape on logs, prints 20-60 s behind the chain for 1,024 of 1,794,
 * the Enhanced socket fell 7 of 8 opens on its ping (mean open 40 s). A logs frame goes from the socket reader to one ordered
 * tape thread; the hand-off wait is measured; the Enhanced ping is 30 s.
 */
class Aate9247ReaderOnlyReadsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theReaderHandsTheFrameOver() {
        val t = src("network/HeliusCurveTape8354.kt")
        val i = t.indexOf("noteBytes8354(text.length, viaLogs = true)")
        assertTrue(i > 0 && t.indexOf("enqueueLogs9247(text, System.currentTimeMillis())") in i until i + 120)
        assertTrue("one ordered tape thread", t.contains("}, \"curve-tape-9247\").apply { isDaemon = true; start() }"))
        assertTrue("the oldest frame is dropped past the cap", t.contains("if (logsQueue9247.size >= LOGS_QUEUE_CAP_9247) { logsQueue9247.pollFirst(); logsDropped9247.incrementAndGet() }"))
        assertEquals(4_096, HeliusCurveTape8354.LOGS_QUEUE_CAP_9247)
    }

    @Test fun theWaitIsBucketed() {
        assertEquals(0, HeliusCurveTape8354.waitBucket9247(5L))
        assertEquals(2, HeliusCurveTape8354.waitBucket9247(500L))
        assertEquals(6, HeliusCurveTape8354.waitBucket9247(60_000L))
        assertTrue(HeliusCurveTape8354.handoffLine9247().startsWith("logsHandoff9247{queued=0 dropped=0"))
        assertTrue(src("engine/TradePath9074.kt").contains("{ com.lifecyclebot.network.HeliusCurveTape8354.handoffLine9247() },"))
    }

    @Test fun theEnhancedPingIsThirtySeconds() {
        assertTrue(src("network/HeliusEnhancedWS.kt").contains(".pingInterval(30, TimeUnit.SECONDS)"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 352. The socket reader only reads (9247)"))
    }
}
