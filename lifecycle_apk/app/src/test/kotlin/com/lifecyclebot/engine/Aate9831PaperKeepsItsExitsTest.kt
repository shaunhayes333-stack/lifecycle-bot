package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9831 (R279 amended, reverses 9820) — a PAPER meme position is not owned by the per-coin exit: its sliding profit lock,
 * peak capture trail, give-back lock and take-profit slices sell it as before 9820. A LIVE one is owned as under R100.
 */
class Aate9831PaperKeepsItsExitsTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()

    @Test fun paperIsNotOwned() {
        val owns = src("CoinExit9452.kt").substringAfter("private fun owns9452(ts: TokenState): Boolean {").substringBefore("    // ── the sell doors ──")
        assertTrue(owns.contains("if (!pos.isOpen || pos.isPaperPosition || pos.entryTime <= 0L || !(pos.entryPrice > 0.0)) return false"))
    }

    @Test fun liveStaysOwnedAndSafetyPasses() {
        val ex = src("Executor.kt")
        assertTrue(ex.substringAfter("private fun requestSellCore7948(").contains("CoinExit9452.defer9452(ts, reason)"))
        assertTrue(CoinExit9452.passes9452("DEEP_CATASTROPHE_NET"))
    }
}
