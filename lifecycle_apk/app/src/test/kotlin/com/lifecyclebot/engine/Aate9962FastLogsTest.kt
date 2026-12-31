package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusCurveTape8354
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9962 (R622) — a Helius logsNotification frame is read without a JSON tree. */
class Aate9962FastLogsTest {
    private val frame = """{"jsonrpc":"2.0","method":"logsNotification","params":{"result":{"context":{"slot":398765432},""" +
        """"value":{"signature":"5h3kSig9962","err":null,"logs":["Program 6EF8 invoke [1]","Program data: vdt/AAAA","Program 6EF8 success"]}},"subscription":4127}}"""

    @Test fun theSignatureLinesSubscriptionAndSlotAreReadInPlace() {
        val f = HeliusCurveTape8354.parseLogsFrame9654(frame)!!
        assertEquals("5h3kSig9962", f.sig)
        assertEquals(listOf("Program 6EF8 invoke [1]", "Program data: vdt/AAAA", "Program 6EF8 success"), f.logs)
        assertEquals(4127L, HeliusCurveTape8354.longAfter9962(frame, "\"subscription\":"))
        assertEquals(398765432L, HeliusCurveTape8354.longAfter9962(frame, "\"slot\":"))
        assertNull(HeliusCurveTape8354.longAfter9962(frame, "\"missing\":"))
    }

    @Test fun anUnusualFrameStillGoesThroughTheTree() {
        assertNull(HeliusCurveTape8354.parseLogsFrame9654(frame.replace("\"err\":null", "\"err\":{\"x\":1}")))
        assertNull(HeliusCurveTape8354.parseLogsFrame9654(frame.replace("Program 6EF8 success", "say \\\"hi\\\"")))
        val ws = File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText()
        assertTrue(ws.contains("            if (fastLogs9962(text)) return\n"))
        assertTrue(ws.contains("parseLogs9962(f.sig, f.logs, false, mint8397, slot, text.length)"))
    }
}
