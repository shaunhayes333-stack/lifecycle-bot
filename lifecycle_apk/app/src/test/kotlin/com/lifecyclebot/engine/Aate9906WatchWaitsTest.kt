package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BuyPath9623
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9906 (R503, amends R187) — an admitted watch-only ticket waits for the coin's own trades before it is sent.
 * 5.0.9902 live: Genie, 20267 and PLAY were bought on the watch verdict at once and sold within 40 to 140 s.
 */
class Aate9906WatchWaitsTest {
    private val start = 1_000_000L

    private fun ready(rows: List<Triple<Long, Double, Pair<Double, Boolean>>>, startPx: Double = 1.0) =
        BuyPath9623.watchReady9906(rows.map { it.first }.toLongArray(), rows.map { it.second }.toDoubleArray(),
            rows.map { it.third.first }.toDoubleArray(), rows.map { it.third.second }.toBooleanArray(), rows.size, start, startPx)

    @Test fun threeOwnBarsHoldingThePriceWithBuyersSendIt() {
        assertTrue(ready(listOf(Triple(start + 2_000, 1.00, 0.5 to true), Triple(start + 12_000, 1.02, 0.4 to true),
            Triple(start + 25_000, 1.01, 0.2 to false), Triple(start + 33_000, 1.03, 0.3 to true))))
    }

    @Test fun aCoinFallingFromTheWatchWaits() {
        // Genie's shape: below the watch price at its latest bar
        assertFalse(ready(listOf(Triple(start + 5_000, 0.99, 0.2 to false), Triple(start + 15_000, 0.97, 0.3 to false),
            Triple(start + 35_000, 0.96, 0.1 to true))))
        // up at the last bar but more SOL sold than bought since the watch began
        assertFalse(ready(listOf(Triple(start + 5_000, 1.0, 1.0 to false), Triple(start + 15_000, 1.0, 0.2 to true),
            Triple(start + 25_000, 1.01, 0.2 to true))))
    }

    @Test fun theWaitIsTheCoinsOwnPaceAndTradesBeforeTheWatchDoNotCount() {
        // two traded bars only (a slow coin): it waits however much time passed
        assertFalse(ready(listOf(Triple(start + 1_000, 1.1, 1.0 to true), Triple(start + 300_000, 1.2, 1.0 to true))))
        // the coin's earlier trades are not its trades since the watch
        assertFalse(ready(listOf(Triple(start - 30_000, 1.1, 1.0 to true), Triple(start - 20_000, 1.1, 1.0 to true),
            Triple(start + 5_000, 1.1, 1.0 to true))))
        assertFalse(ready(emptyList(), startPx = 0.0))
    }

    @Test fun theSendAsksTheWaitBeforeTheAdvisoryShape() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val at = ex.indexOf("if (liveEntryDecision.mintWatchOnly) {")
        val wait = ex.indexOf("BuyPath9623.watchWaits9906(ts.mint)", at)
        val note = ex.indexOf("noteAdmittedWatch9623()", at)
        assertTrue(at > 0 && wait in at until note)
        assertTrue(ex.indexOf("_WATCH_WAITS_OWN_TRADES_9906\"", at) in wait until note)
    }
}
