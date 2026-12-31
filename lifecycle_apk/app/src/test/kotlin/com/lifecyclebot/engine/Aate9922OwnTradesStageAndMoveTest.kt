package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NetEdge8030
import com.lifecyclebot.engine.truth.TapeStage8316
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9922 (R407) — the stage and the expected move read the coin's own trades at any age. 31 Dec 05:12 report (5.0.9902):
 * runners deferred as missing data while their own trades were on the tape (Adobmp +469 %, 416 trades, "shape,chg,bp" 2.5 h
 * in; CZ64Zh +5180 %, prGVMC +357 %; moves "HISTORY_SPARSE"). The rows below are built from those coins' report rows (their
 * whole-life buy and sell SOL); the trades at each decision are not in the report, so the replay on the chain tapes follows.
 */
class Aate9922OwnTradesStageAndMoveTest {
    private fun print(atMs: Long, px: Double, sol: Double, buy: Boolean) = TradeTape8100.Print8128(atMs, px, sol, buy)

    /** [n] trades over the last [spanMs], price [px] (a function of the index), the buy share of SOL [buyShare]. */
    private fun tape(now: Long, n: Int, spanMs: Long, buyShare: Double, px: (Int) -> Double): List<TradeTape8100.Print8128> =
        (0 until n).map { i -> val buy = (i % 100) < (buyShare * 100).toInt()
            print(now - spanMs + i * spanMs / n, px(i), 1.0, buy) }

    @Test fun anOlderCoinsOwnTradesNameItsStage() {
        val now = 100_000_000L
        // CZ64Zh at its first decision, 21.6 h old (1,296 min): 110 buys 69.87 SOL against 59 sells 46.32 SOL, a flat base
        val base = tape(now, 40, 14L * 60_000L, 0.62) { 1.0 + (it % 3) * 0.01 }
        val cz = TapeStage8316.classify8316(base, now, 1_296.0)
        assertNotNull("before 9922 a coin past 20 min read nothing here", cz)
        assertEquals(TokenMetricStageRouter.Stage.BASE_START, cz!!.stage)
        // the same coin sliding off its peak on sells is a dump at any age, so its age no longer hides a dump either
        val dump = tape(now, 40, 14L * 60_000L, 0.30) { if (it < 10) 1.0 + it * 0.1 else 1.9 - (it - 10) * 0.03 }
        assertEquals(TokenMetricStageRouter.Stage.DUMPING, TapeStage8316.classify8316(dump, now, 150.0)!!.stage)
        // prGVMC at its own high with more SOL out than in (60.26 in, 71.61 out): no stage is named, as at any age
        // V5.0.9970: 100 trades, so the helper's first 40 % are buys and its last three minutes are sells (with 40 trades every
        //   one was a buy, and since 5.0.9967 an all-buy run 78 % up near its high is rightly a markup)
        assertNull(TapeStage8316.classify8316(tape(now, 100, 14L * 60_000L, 0.40) { 1.0 + it * 0.008 }, now, 150.0))
        // too few trades is still nothing
        assertNull(TapeStage8316.classify8316(base.take(5), now, 150.0))
        // V5.0.9967: a coin its own buyers carry up past +60 % in the window, near its high, is a markup at any age (was UNKNOWN)
        val markup = TapeStage8316.classify8316(tape(now, 40, 14L * 60_000L, 0.70) { 1.0 + it * 0.03 }, now, 1_296.0)
        assertEquals(TokenMetricStageRouter.Stage.CONTROLLED_MARKUP, markup!!.stage)
        assertEquals(TokenMetricStageRouter.Stage.CONTROLLED_MARKUP, TapeStage8316.stageOf8316(5.0, 150.0, 65.0, 3.0, 300.0))
        // the same run 25 % off its high, or with sellers ahead, is not named a markup
        assertNull(TapeStage8316.stageOf8316(22.0, 150.0, 65.0, 3.0, 300.0))
        assertNull(TapeStage8316.stageOf8316(5.0, 150.0, 55.0, 1.0, 300.0))
        // the life read still outranks the tape: an old coin past its life peak is PAST_PEAK before this read is asked
        val r = File("src/main/kotlin/com/lifecyclebot/engine/TokenMetricStageRouter.kt").readText()
        assertTrue(r.indexOf("pastPeak9603 -> Stage.PAST_PEAK") in 0 until r.indexOf("else -> tape8316?.stage ?: Stage.UNKNOWN"))
        assertTrue(r.contains("val tape8316 = if (rugProne || pastPeak9603 ||"))
    }

    @Test fun theMoveReadsTheCoinsOwnTradesWhenItsStoredRowsAreFew() {
        val now = 100_000_000L
        // 30 trades over 30 min, from 1.0 up to 1.5 with one odd print at 9.0: the range is the coin's, the odd print is not
        val prints = tape(now, 30, 30L * 60_000L, 0.6) { if (it == 12) 9.0 else 1.0 + it * 0.5 / 29 }
        val h: NetEdge8030.OwnHour9922 = NetEdge8030.ownHour9922(prints, now)!!
        assertEquals(30, h.trades)
        assertTrue("range ${h.rangePct}", h.rangePct in 40.0..50.0)
        val (run, room) = h.position!!
        assertTrue("at its high: run $run room $room", run > 40.0 && room == 0.0)
        // the density bar the stored rows meet: under 6 trades, or under 15 min of trades, is not the coin's hour
        assertNull(NetEdge8030.ownHour9922(prints.takeLast(5), now))
        assertNull(NetEdge8030.ownHour9922(tape(now, 101, 25_000L, 0.57) { 1.0 + it * 0.001 }, now))   // 5J1jLq: 101 trades in 25 s
        // prints older than the hour do not count
        assertNull(NetEdge8030.ownHour9922(prints.map { it.copy(atMs = it.atMs - 3_700_000L) }, now))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/NetEdge8030.kt").readText()
        assertTrue(src.contains("val own9922 = if (StrategyMove8153.dense8153(bars.size, barSpanMs) || ts.mint.isBlank()) null"))
        assertTrue(src.contains("rangeDense = own9922 != null || StrategyMove8153.dense8153(bars.size, spanMs)"))
    }
}
