package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as cd
import org.junit.Assert.*
import org.junit.Test

/**
 * V5.0.10002 (R414) — a live buy reads its own trades first. 1 Jan 03:21 to 06:12, every live buy went in on an unread wave.
 * The minute before each, read from the chain: Axon 4KfeKM (SHITCOIN, -3.4 %) 1 buy 0.048 SOL; CQs48C (-3.9 %) 1 buy 0.052;
 * zCATS (+18.3 %) 9 buys 1.52; FGynw1 (+15.8 %) 2 buys 0.34; Axon (CORE, +6.1 %) 2 buys 0.15; FPmKgo (+1.8 %) 2 buys 0.24.
 */
class Aate10002ReadTradesFirstTest {
    private fun wave(buys: Int, buySol: Double, sellSol: Double) = cd.Wave9735(buys, buySol, sellSol, 0.9, Double.NaN)

    /** The verdict once the coin's trades are read: R954 as before. */
    private fun read(buys: Int, buySol: Double, sellSol: Double): String? {
        val w = wave(buys, buySol, sellSol)
        return cd.executionWait9884(cd.NO_BUYERS_REASON_9735, 0.9, cd.observed9884(w), cd.reclaims9816(w), cd.waveBought9952(w))
    }

    @Test fun anUnreadCoinWaitsWhileItsTradesAreFetched() {
        assertEquals(cd.UNREAD_REASON_10001, cd.executionWait9884(cd.NO_BUYERS_REASON_9735, 0.9, false, unreadHold = true))
        assertNull("past the grace it is bought unread, as before", cd.executionWait9884(cd.NO_BUYERS_REASON_9735, 0.9, false, unreadHold = false))
        assertNull("a reason that never binds is not held", cd.executionWait9884(cd.SELLERS_REASON_9735, 0.9, false, unreadHold = true))
        assertNull(cd.executionWait9884(null, 0.9, false, unreadHold = true))
        assertEquals("the admission keeps it", cd.UNREAD_REASON_10001, cd.executionChartWait9882(cd.UNREAD_REASON_10001))
        assertTrue(cd.inReadGrace10001(1_000L, 1_000L))
        assertTrue(cd.inReadGrace10001(1_000L, 1_000L + cd.READ_GRACE_MS_10001 - 1))
        assertFalse(cd.inReadGrace10001(1_000L, 1_000L + cd.READ_GRACE_MS_10001))
        assertFalse("a clock behind the ask is no grace", cd.inReadGrace10001(1_000L, 999L))
    }

    @Test fun onceReadTheTwoLosersWaitAndTheFourWinnersBuy() {
        assertEquals("Axon SHITCOIN -3.4 %", cd.NO_BUYERS_REASON_9735, read(1, 0.048, 1.023))
        assertEquals("CQs48C -3.9 %", cd.NO_BUYERS_REASON_9735, read(1, 0.052, 0.008))
        assertNull("FGynw1 +15.8 %", read(2, 0.344, 0.002))
        assertNull("Axon CORE +6.1 %", read(2, 0.151, 0.0))
        assertNull("FPmKgo +1.8 %", read(2, 0.238, 0.0))
        val z = wave(9, 1.517, 2.529)
        assertNull("zCATS +18.3 %", cd.executionWait9884(cd.SELLERS_REASON_9735, 0.85, cd.observed9884(z), cd.reclaims9816(z), cd.waveBought9952(z)))
    }

    @Test fun theHoldAsksOnceAnEpisodeAndEnds() {
        val asked = java.util.concurrent.atomic.AtomicInteger(0)
        val before = cd.askBuying9769
        cd.askBuying9769 = { asked.incrementAndGet(); true }
        try {
            val m = "Hold10002Mint${System.nanoTime()}"
            assertTrue(cd.holdUnread10001(m, 10_000L))
            assertTrue(cd.holdUnread10001(m, 10_000L + cd.READ_GRACE_MS_10001 - 1))
            assertEquals(1, asked.get())
            assertFalse("past the grace", cd.holdUnread10001(m, 10_000L + cd.READ_GRACE_MS_10001))
            assertFalse(cd.holdUnread10001(m, 10_000L + cd.EPISODE_MS_10001 - 1))
            assertTrue("a new episode asks again", cd.holdUnread10001(m, 10_000L + cd.EPISODE_MS_10001))
            assertEquals(2, asked.get())
        } finally { cd.askBuying9769 = before }
    }

    @Test fun bothDoorsUseTheHold() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertTrue(src.contains("val hold10001 = reason != null && !observed10001 && reason.startsWith(NO_BUYERS_REASON_9735) && holdUnread10001(ts.mint, nowMs)"))
        assertTrue(src.contains("val hold10001 = !seen9884 && wait?.startsWith(NO_BUYERS_REASON_9735) == true && holdUnread10001(ts.mint, nowMs)"))
    }
}
