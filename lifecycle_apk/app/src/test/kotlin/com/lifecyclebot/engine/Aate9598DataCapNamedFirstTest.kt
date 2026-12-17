package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369 as B
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9598 — the 13:22 and 14:57 reports of 17 Dec (today=15216MB / 15755MB of 10000MB) put "RugCheck is not answering"
 * in the fix queue for a stall that was the data cap. The cap is named, first, with its own numbers and the way out.
 */
class Aate9598DataCapNamedFirstTest {
    @Test fun underTheCapThereIsNothingToSay() {
        assertNull(B.capFix9598(3_158_000_000L, 0L, 0L, 0L))
        assertNull(B.capFix9598(B.TRADING_CEILING_BYTES_9390 - 1L, 12L, 0L, 0L))
    }

    @Test fun pastTheCapTheSentenceCarriesItsOwnNumbersAndTheWayOut() {
        val t = B.capFix9598(15_755_000_000L, 67_850L, 41L, 0L)!!
        assertTrue(t, t.contains("15755 MB of 10000 MB"))
        assertTrue(t, t.contains("67850 read(s)"))
        assertTrue(t, t.contains("41 trading read(s)"))
        assertTrue(t, t.contains("this cap, not the provider"))
        assertTrue(t, t.contains("Stop then Start"))
    }

    @Test fun theFixQueueAsksTheBudgetBeforeItBlamesRugCheck() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText()
        val cap = src.indexOf("DataBudget9369.capFix9598(nowMs)")
        val rug = src.indexOf("RugCheck is not answering")
        assertTrue(cap in 1 until rug)
        assertTrue(src.contains("Fix8438(9_900.0, \"FAULT\", it)"))
    }
}
