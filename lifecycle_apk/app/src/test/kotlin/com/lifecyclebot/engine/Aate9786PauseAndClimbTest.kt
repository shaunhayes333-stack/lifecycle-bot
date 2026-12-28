package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9786 — 2egvfkeD (a time exit during a price pause, R249) and XPAY (no bank on the climb, R250), 5.0.9781 journal. */
class Aate9786PauseAndClimbTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theSubTradersTimeExitsAreTimeExits() {
        assertTrue(CoinExit9452.timeExit9786("FALLBACK_SHITCOIN_TIME_EXIT"))   // 2egvfkeD's sale
        assertTrue(CoinExit9452.timeExit9786("FALLBACK_MOONSHOT_TIMEOUT"))
        assertTrue(CoinExit9452.timeExit9786("FALLBACK_MOONSHOT_FLAT_EXIT"))
    }

    @Test fun stopsFloorsAndRugsAreNot() {
        for (r in listOf("FALLBACK_SHITCOIN_STOP_LOSS", "FALLBACK_SHITCOIN_RUG_DETECTED", "FALLBACK_SHITCOIN_TRAILING_STOP",
            "RAPID_CATASTROPHE_STOP", "COINEXIT_9452_HARD_STOP_R15_-17PCT", "RUNNER_GREEN_FLOOR_8363_16PK_-10PCT",
            "PROTECTIVE_EXIT_STOP_LOSS_6450_RISKCLOCK", "THIN_LIQ_EARLY_RUG_BACKSTOP_-10")) assertFalse(r, CoinExit9452.timeExit9786(r))
    }

    @Test fun aPauseHoldsTimeExitsOnly() {
        val ce = src("engine/CoinExit9452.kt")
        val defer = ce.substringAfter("fun defer9452(ts: TokenState, reason: String): String? {").substringBefore("    fun partialHeld9452")
        assertTrue(defer.indexOf("if (passes9452(reason)) return null") in 0 until defer.indexOf("pausedHolds9786(ts, reason)"))
        assertTrue(ce.contains("if (!timeExit9786(reason) || !owns9452(ts)) return false"))
    }

    @Test fun xpayBanksAtArmWhenNothingIsTaught() {
        assertEquals(RunnerBank9499.ARM, RunnerBank9499.climbTakeOf9786(null), 0.0)
        assertEquals(RunnerBank9499.ARM, RunnerBank9499.climbTakeOf9786(Double.NaN), 0.0)
        assertEquals(40.0, RunnerBank9499.climbTakeOf9786(40.0), 0.0)   // a proven taught level still leads
        val bank = src("engine/RunnerBank9499.kt")
        assertTrue(bank.contains("val take = climbTake9786(lane)"))
        assertFalse(bank.contains("operatorTakeFor9648(lane) ?: return"))
        // XPAY: net +25 % reached at about 5,900 s, long before -95.3 % at 14,921 s; the climb take is met there.
        assertTrue(25.0 >= RunnerBank9499.climbTakeOf9786(null))
    }
}
