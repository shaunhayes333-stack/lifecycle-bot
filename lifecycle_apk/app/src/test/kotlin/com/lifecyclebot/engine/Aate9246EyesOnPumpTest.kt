package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusCurveTape8354
import com.lifecyclebot.network.HeliusCurveTape8354.Source8354
import com.lifecyclebot.network.HeliusCurveTape8354.Transport8354
import com.lifecyclebot.network.HeliusEnhancedWS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9246 — 4 Dec 14:15 report (5.0.9245, 33 min): the pump.fun program tape sat at transport=NONE (fallback=NO_TRANSPORT,
 * Enhanced socket DOWN after ~44 opens), 2.6 program frames a second against 22 on 3 Dec; launch-age scored 24 launches
 * (1,924 prints without a birth), the runner hunter picked 7. Logs carry a decoded trade in 2.3-5.7 kB against Enhanced's
 * 7.5-10.1 kB, so the tape takes logs first. The brief carries the tape, its reader and lag, the Enhanced socket's falls by
 * reason, and the GC share (threads blocked on collections 38 % of the run).
 */
class Aate9246EyesOnPumpTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theTapeTakesLogsFirst() {
        val d = HeliusCurveTape8354
        assertEquals(Source8354.HELIUS_PROGRAM to Transport8354.LOGS, d.decide8354(false, 0, false, true, enhancedOk = true, sharedUp = true))
        assertEquals("no shared socket: Enhanced carries it", Source8354.HELIUS_PROGRAM to Transport8354.ENHANCED, d.decide8354(false, 0, false, true, enhancedOk = true, sharedUp = false))
        assertEquals(Source8354.HELIUS_PER_MINT to Transport8354.NONE, d.decide8354(false, 0, false, true, enhancedOk = false, sharedUp = false))
        assertEquals("the hold still binds", Source8354.HELIUS_PER_MINT to Transport8354.NONE, d.decide8354(false, 0, true, true, enhancedOk = true, sharedUp = true))
    }

    @Test fun aSocketFallIsNamed() {
        assertEquals("FAILURE_SocketTimeoutException_PONG",
            HeliusEnhancedWS.downReason9246("FAILURE", 0, "SocketTimeoutException", "sent ping but didn't receive pong within 20000ms (after 3 successful ping/pongs)"))
        assertEquals("FAILURE_SocketTimeoutException_CONNECT", HeliusEnhancedWS.downReason9246("FAILURE", 0, "SocketTimeoutException", "failed to connect to x"))
        assertEquals("FAILURE_HTTP429_ProtocolException", HeliusEnhancedWS.downReason9246("FAILURE", 429, "ProtocolException", ""))
        assertTrue(HeliusEnhancedWS.socketLine9246().startsWith("enhancedSocket9246[state=NOT_RUNNING"))
        assertTrue(src("network/HeliusWebSocket.kt").contains("HeliusEnhancedWS.downReason9246(\"FAILURE\", httpCode8790, t.javaClass.simpleName, t.message.orEmpty())"))
    }

    @Test fun theBriefCarriesTheEyesAndTheGcShare() {
        assertEquals(38.0, HeapLog8618.blockedPct9246(755_439L, 2_005_000L), 0.5)
        assertTrue(HeapLog8618.blockedPct9246(-1L, 10L).isNaN())
        val tp = src("engine/TradePath9074.kt")
        assertTrue(tp.contains("{ com.lifecyclebot.network.HeliusCurveTape8354.statusLine8354() },"))
        assertTrue(tp.contains("{ com.lifecyclebot.network.HeliusEnhancedWS.socketLine9246() },"))
        assertTrue(tp.contains("{ HeapLog8618.gcLine9246() },"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 351. The bot's eyes on pump.fun (9246)"))
    }
}
