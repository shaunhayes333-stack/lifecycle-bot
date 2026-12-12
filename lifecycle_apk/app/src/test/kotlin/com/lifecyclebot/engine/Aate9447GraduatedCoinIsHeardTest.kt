package com.lifecyclebot.engine

import com.lifecyclebot.network.GradStream9447
import com.lifecyclebot.ui.ChartVolume9447 as C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9447 — a graduated coin under decision or held streams outside the data budget; the card reads volume, holders and pressure as they are. */
class Aate9447GraduatedCoinIsHeardTest {
    @Test fun graduatedDecisionOrHeldIsExempt() {
        assertTrue(GradStream9447.exempt9447(graduated = true, decisionOrHeld = true))
        assertFalse(GradStream9447.exempt9447(graduated = true, decisionOrHeld = false))
        assertFalse(GradStream9447.exempt9447(graduated = false, decisionOrHeld = true))
    }

    @Test fun fiveMinuteVolumeIsTheCoinsOwn() {
        val now = 1_000_000L
        assertEquals(222.0, C.fiveMinuteUsd9447(222.0, emptyList(), now)!!, 0.0)
        // the old sum of each candle's one-hour volume is gone: interval volumes of the last five minutes only
        assertEquals(30.0, C.fiveMinuteUsd9447(null, listOf((now - 400_000L) to 99.0, (now - 200_000L) to 10.0, (now - 60_000L) to 20.0), now)!!, 0.0)
        assertNull("no candle carried an observed volume: unknown, not \$0", C.fiveMinuteUsd9447(null, listOf((now - 60_000L) to null), now))
        assertNull(C.fiveMinuteUsd9447(Double.NaN, emptyList(), now))
    }

    @Test fun holdersAndPressure() {
        assertEquals(985, C.lastHolders9447(listOf(900, 985, 0, 0)))
        assertEquals(0, C.lastHolders9447(listOf(0, 0)))
        assertEquals("—", C.pressureText9447(50.0, null, 0L))
        assertEquals("20% 1h", C.pressureText9447(20.0, "DEX_PAIR_POLL_H1", 5L))
        assertEquals("50%", C.pressureText9447(50.0, "DEX_PAIR_POLL_M5", 5L))
    }

    @Test fun theWiring() {
        val ws = File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText()
        assertTrue(ws.contains("val exempt9447 = GradStream9447.exempt9447(grad9447, decisionEvidence8397 || decisionAsk9448 || mint in pinnedMints7807())"))
        val ui = File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        assertTrue(ui.contains("ChartVolume9447.fiveMinuteUsd9447(ts.tokenMap.volume5mUsd,"))
        assertFalse(ui.contains("sumOf { it.volumeH1 }"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/network/DataBudget9369.kt").readText().contains("GradStream9447.statusLine()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9447."))
    }
}
