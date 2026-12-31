package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusCurveTape8354
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9964 (R623) — the chain launch feed reads a logsNotification in place, the same reader as the curve tape and 9962. */
class Aate9964ChainLaunchFastTest {
    @Test fun aLaunchFrameIsReadInPlaceAndCountedOnce() {
        val frame = """{"jsonrpc":"2.0","method":"logsNotification","params":{"result":{"context":{"slot":1},"value":""" +
            """{"signature":"Launch9964","err":null,"logs":["Program log: Instruction: Create","Program data: AAAA"]}},"subscription":77}}"""
        val f = HeliusCurveTape8354.parseLogsFrame9654(frame)!!
        assertEquals("Launch9964", f.sig)
        assertEquals(2, f.logs.size)
        assertEquals(77L, HeliusCurveTape8354.longAfter9962(frame, "\"subscription\":"))
        val feed = File("src/main/kotlin/com/lifecyclebot/network/ChainLaunchFeed8179.kt").readText()
        assertTrue(feed.contains("notification8179(sub.toInt(), f.sig, f.logs)"))
        // the counters and the stream governor run once per frame, on either path, before the lines are read
        val body = feed.substringAfter("private fun notification8179(").substringBefore("if (logs == null) return")
        assertTrue(body.contains("notifications.incrementAndGet()") && body.contains(".note8179(now)"))
    }
}
