package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607 as cd
import com.lifecyclebot.engine.truth.WinnerMemory9987 as wm
import org.junit.Assert.*
import org.junit.Test

/**
 * V5.0.10012 (R416) — owner 1 Jan: "the wait is what is making us money!!!!". SHITCOIN waits until the coin has lived the wait
 * learned from the lane's own closes (90 s to start). Each coin at its own age when it was bought.
 */
class Aate10012ShitcoinWaitTest {
    private fun s(sec: Int) = sec * 1_000L
    private fun shit(sec: Int, wait: Double = wm.SHIT_WAIT_START_S_10012) = cd.shitcoinYoungWait10012("SHITCOIN", s(sec), wait)

    @Test fun theEarlyLosersWaitAndTheWinnerBuys() {
        for ((name, sec) in listOf("AdAE71 -27.3 %" to 22, "Cq9yT3 -7.4 %" to 30, "FnyVCx -16.6 %" to 46, "AUuaD5 -24.8 %" to 47,
                "83Vvvw -24.9 %" to 52, "BcqP39 -10.1 %" to 0))
            assertEquals(name, cd.SHITCOIN_TOO_YOUNG_REASON_10012, shit(sec))
        assertNull("5697cV +41.1 %", shit(119))
        assertNull("at the wait it is bought", shit(90))
        assertEquals("the admission keeps it", cd.SHITCOIN_TOO_YOUNG_REASON_10012, cd.executionChartWait9882(cd.SHITCOIN_TOO_YOUNG_REASON_10012))
    }

    @Test fun onlyShitcoinAndOnlyAKnownBirth() {
        assertNull("MOONSHOT keeps its first-minute buys (Gd4z3p +56.1 %, 8LfGm2 +42.8 %)", cd.shitcoinYoungWait10012("MOONSHOT", s(5), 90.0))
        assertNull("birth unread", cd.shitcoinYoungWait10012("SHITCOIN", null, 90.0))
        assertEquals(cd.SHITCOIN_TOO_YOUNG_REASON_10012, cd.shitcoinYoungWait10012("shitcoin", s(10), 90.0))
    }

    @Test fun theWaitLearnsAndNeverHoldsARecordedWinner() {
        assertEquals(90.0, wm.learnedWait10012(emptyList()), 1e-9)
        assertEquals(90.0, wm.learnedWait10012(listOf(22.0 to false, 52.0 to false)), 1e-9)
        // the register's SHITCOIN closes: the youngest winner 119 s, the oldest loser under it 95 s
        val w = wm.learnedWait10012(listOf(22.0 to false, 30.0 to false, 46.0 to false, 47.0 to false, 52.0 to false, 95.0 to false,
            95.0 to false, 119.0 to true, 142.0 to false, 167.0 to false))
        assertEquals(107.0, w, 1e-9)
        assertNull("5697cV still buys", shit(119, w))
        assertEquals("7wz5sq -20.5 % at 95 s waits", cd.SHITCOIN_TOO_YOUNG_REASON_10012, shit(95, w))
        assertEquals("a winner under the start brings the wait to it", 60.0, wm.learnedWait10012(listOf(60.0 to true)), 1e-9)
        assertEquals(30.0, wm.learnedWait10012(listOf(5.0 to true)), 1e-9)
    }

    @Test fun theSamplesAreLiveShitcoinClosesWithTheirAge() {
        fun coin(lane: String, ageMin: Double, net: Double, source: String = "LIVE") = wm.Coin9987("M$lane$ageMin$net$source", lane, "", 1L,
            wm.print9987("", ageMin = ageMin), "", source, closedAtMs = 2L, netPct = net)
        val got = wm.shitSamples10012(listOf(coin("SHITCOIN", 2.0, 41.0), coin("SHITCOIN", 0.5, -20.0), coin("CORE", 0.5, -20.0),
            coin("SHITCOIN", 0.5, -20.0, "PAPER"), coin("SHITCOIN", Double.NaN, -5.0)))
        assertEquals(2, got.size)
        assertEquals(120.0, got[0].first, 1e-6); assertTrue(got[0].second)
        assertEquals(30.0, got[1].first, 1e-6); assertFalse(got[1].second)
    }
}
