package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.WinnerMemory9987 as M
import com.lifecyclebot.engine.truth.WinnerMemory9987.Coin9987
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9989 (R410) — owner, 31 Dec 2026: "turn it on but the tokens still go to probation or the watchlist like normal to ensure
 * we actually buy into winners". A watched coin's look-alikes move it in the queue (order only), and no 6-hour lane or setup
 * average refuses or shrinks a coin any more.
 */
class Aate9989MemoryOrdersTheWatchlistTest {
    private fun coin(mint: String, ret: Double, mcap: Double) =
        Coin9987(mint, "CORE", "BASE", 0L, M.print9987("", mcapUsd = mcap), "", "LIVE", closedAtMs = 1_000L, netPct = ret)

    @Test fun pointsAreOrderOnly() {
        assertEquals(60.0, M.points9989(2), 0.0)
        assertEquals(30.0, M.points9989(1), 0.0)
        assertEquals(-30.0, M.points9989(3), 0.0)
        assertEquals(0.0, M.points9989(0), 0.0)
        assertEquals(0.0, M.rank9989(null), 0.0)
    }

    @Test fun twoWinningLookAlikesMoveTheCoinUp() {
        try {
            M.resetForTest9987()
            M.addForTest9987(coin("W1", 40.0, 7_000.0)); M.addForTest9987(coin("W2", 25.0, 7_100.0)); M.addForTest9987(coin("L1", -20.0, 900_000.0))
            val ts = com.lifecyclebot.data.TokenState(mint = "NEW_9989", symbol = "NEW").apply { lastMcap = 7_050.0 }
            assertEquals(60.0, M.rank9989(ts, 5_000L), 0.0)
            M.resetForTest9987()
            M.addForTest9987(coin("L1", -40.0, 7_000.0)); M.addForTest9987(coin("L2", -25.0, 7_100.0)); M.addForTest9987(coin("W1", 20.0, 900_000.0))
            assertEquals(-30.0, M.rank9989(ts, 5_000L), 0.0)
        } finally { M.resetForTest9987() }
    }

    @Test fun wired() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("score + (conf * 0.5) + liqPts + (affinity * 4.0) + memory9989"))
        val gate = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        assertFalse(gate.contains("LiveTruth8064.setupRefusal8083("))
        assertFalse(gate.contains("LiveTruth8064.lanePrior8083("))
        assertFalse(gate.contains("fun sizeFactor8083("))
        val fdg = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertFalse(fdg.contains("sizeFactor8083("))
        val book = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveTruth8064.kt").readText()
        assertFalse(book.contains("LOSING_LANE_SIZE_FACTOR_8083"))
    }
}
