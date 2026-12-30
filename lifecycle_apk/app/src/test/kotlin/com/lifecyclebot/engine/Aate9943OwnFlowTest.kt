package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinCortex9926
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9943 (R616) — when the lanes' trade tape holds no fresh read of a coin, its 5 minute change and buy pressure come from its
 * own record's read of its own trades: the move over the last 300 s, or since its first trade while it is younger and has
 * traded 3+ times.
 */
class Aate9943OwnFlowTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()
    private val now = 1_760_000_000_000L

    @Test fun theMoveIsOverThreeHundredSecondsOrSinceTheFirstTradeOfAYoungCoin() {
        val out = DoubleArray(CoinCortex9926.OUT_9926)
        CoinCortex9926.readKotlin9926(longArrayOf(now - 400_000, now - 350_000, now - 200_000, now - 1_000),
            doubleArrayOf(1.0, 1.1, 1.3, 1.5), DoubleArray(4) { 1.0 }, ByteArray(4) { 1 }, IntArray(4) { it + 1 }, 4, now, out)
        assertEquals(1.5 / 1.1 - 1.0, out[18], 1e-12)   // the last price at or before now - 300 s
        val young = DoubleArray(CoinCortex9926.OUT_9926)
        CoinCortex9926.readKotlin9926(longArrayOf(now - 100_000, now - 50_000, now - 1_000), doubleArrayOf(1.0, 1.2, 1.5),
            DoubleArray(3) { 1.0 }, ByteArray(3) { 1 }, IntArray(3) { it + 1 }, 3, now, young)
        assertEquals(0.5, young[18], 1e-12)
        val two = DoubleArray(CoinCortex9926.OUT_9926)
        CoinCortex9926.readKotlin9926(longArrayOf(now - 50_000, now - 1_000), doubleArrayOf(1.0, 1.5), DoubleArray(2) { 1.0 },
            ByteArray(2) { 1 }, IntArray(2) { it + 1 }, 2, now, two)
        assertTrue("two trades are not a move", two[18].isNaN())
    }

    @Test fun onlyAFreshReadOfAFreshCoinIsUsed() {
        val got = LaneInputTruth8236.own9943(0.25, 0.7, now - 10_000, now - 5_000, now)!!
        assertEquals(25.0, got.first!!, 1e-9); assertEquals(70.0, got.second!!, 1e-9)
        assertNull(LaneInputTruth8236.own9943(0.25, 0.7, now - 10_000, now - 61_000, now))   // the read is over a minute old
        assertNull(LaneInputTruth8236.own9943(0.25, 0.7, now - 301_000, now - 5_000, now))  // the coin has not traded in 5 min
        assertNull(LaneInputTruth8236.own9943(Double.NaN, Double.NaN, now - 10_000, now - 5_000, now))
        assertNull(LaneInputTruth8236.own9943(Double.NaN, 0.6, now - 10_000, now - 5_000, now)!!.first)
    }

    @Test fun theLanesReadsFallBackToTheRecordAndTheCortexWritesIt() {
        val lane = src("engine/LaneInputTruth8236.kt")
        val change = lane.substringAfter("internal fun change5m8491(").substringBefore("\n    }\n")
        assertTrue(change.contains("?: return ownFlow9943(ts.mint, nowMs)?.first"))
        val bp = lane.substringAfter("internal fun buyPressure8491(").substringBefore("\n    }\n")
        assertTrue(bp.contains("?: return provider ?: ownFlow9943(ts.mint, nowMs)?.second"))
        assertTrue(src("engine/truth/CoinCortex9926.kt").contains("CoinRecord9909.flow9943(mint, out[18], out[11],"))
    }
}
