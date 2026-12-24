package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchSniper8748
import com.lifecyclebot.network.HeliusCurveTape8354
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9208 — owner, 3 Dec: "we have to narrow in onto how we are identifying tokens". On 27,503 launch paths over eleven
 * days a coin bought 10-20 s after birth paid on 9-11 of 11 days and the same coins lost by 40-60 s; the bot's own reports
 * put its print lag at a 12 s median (p90 60-240 s). Every program frame is parsed and fanned out on the websocket's one
 * reader thread. This measures how busy that thread is and prints every bucket of the lag. Measurement only.
 */
class Aate9208TapeReaderLoadTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theReadersBusyShareIsWorkOverWallTime() {
        val t = HeliusCurveTape8354
        assertEquals(0.0, t.busyPct9208(0L, 1_000L), 0.0)
        assertEquals(0.0, t.busyPct9208(5_000_000L, 0L), 0.0)
        assertEquals(50.0, t.busyPct9208(500_000_000L, 1_000L), 1e-9)
        assertEquals("never above the wall time", 100.0, t.busyPct9208(3_000_000_000L, 1_000L), 0.0)
        t.resetReaderForTest9208()
        try {
            t.noteFrameWork9208(1_000_000L, 10_000L)       // 1 ms
            t.noteFrameWork9208(40_000_000L, 10_500L)      // 40 ms: longer than a 29-a-second frame has
            t.noteFrameWork9208(700_000_000L, 11_000L)     // 700 ms
            val line = t.readerLine9208(12_000L)
            assertTrue(line, line.contains("programFrames=3") && line.contains("framesPerSec=1.5") && line.contains("readerBusy=12%"))   // V5.0.9728 — of three lanes
            assertTrue(line, line.contains("<2ms=1") && line.contains("<100ms=1") && line.contains(">=500ms=1") && line.contains("maxMs=700"))
        } finally { t.resetReaderForTest9208() }
    }

    @Test fun theLagIsPrintedBucketByBucket() {
        val line = LaunchSniper8748.lagHistLine9208()
        for (edge in listOf("<1s=", "<12s=", "<60s=", "<120s=", ">=120s=")) assertTrue(edge, line.contains(edge))
    }

    @Test fun wired() {
        val ws = src("network/HeliusEnhancedWS.kt")
        val start = ws.indexOf("val t9208 = System.nanoTime()")
        val call = ws.indexOf("HeliusCurveTape8354.onEnhancedTx8354(result)")
        val note = ws.indexOf("HeliusCurveTape8354.noteFrameWork9208(System.nanoTime() - t9208)")
        assertTrue("timed from the frame's arrival on the reader thread, through its parse, to the end of its fan-out", start in 0 until call && call < note)
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("HeliusCurveTape8354.readerLine9208() + \" \" + com.lifecyclebot.engine.truth.LaunchSniper8748.lagHistLine9208()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 314. When the bot buys is what separates; how late it hears (9208)"))
    }
}
