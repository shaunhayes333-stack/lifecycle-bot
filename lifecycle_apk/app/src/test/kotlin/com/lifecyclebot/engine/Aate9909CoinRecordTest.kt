package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinRecord9909
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9909 (R603) — the coin's own record: its life is folded in Rust (life.rs) from its own executed trades on the chain's
 * clock. A mark from another feed, a stored candle or the phone's clock never writes it.
 */
class Aate9909CoinRecordTest {
    private val t0 = 1_797_400_000_000L
    private val min = 60_000L

    @Before fun clean() { CoinRecord9909.resetForTest9909() }
    @After fun after() { CoinRecord9909.resetForTest9909() }

    @Test fun oneTradeOrOneBurstIsNotAPeakAndAClimbIsReadFromTheSlotUnderItsTop() {
        CoinRecord9909.trade9909("burst9909", 9.0, t0)
        CoinRecord9909.trade9909("burst9909", 8.5, t0 + 1_000L)
        CoinRecord9909.trade9909("burst9909", 8.0, t0 + 2_000L)
        val burst = CoinRecord9909.life9909("burst9909", t0 + min)!!
        assertFalse("three trades inside one 5 s slot: no second slot is invented", burst.hasPeak)
        assertTrue(burst.share.isNaN())
        assertEquals(8.0, burst.lastPx, 0.0)

        for (k in 0 until 20) CoinRecord9909.trade9909("spike9909", 10.0, t0 + k * 10_000L)
        CoinRecord9909.trade9909("spike9909", 100.0, t0 + 195_000L)                  // one trade, one slot
        CoinRecord9909.trade9909("spike9909", 10.0, t0 + 200_000L)
        val spike = CoinRecord9909.life9909("spike9909", t0 + 300_000L)!!
        assertEquals("the single spike is the top; the peak is the best other slot", 10.0, spike.peakPx, 0.0)
        assertEquals(1.0, spike.share, 1e-12)

        for (k in 1..100) CoinRecord9909.trade9909("climb9909", k.toDouble(), t0 + k * 1_000L)
        for (k in 1..30) CoinRecord9909.trade9909("climb9909", 10.0, t0 + 100_000L + k * 10_000L)
        val climb = CoinRecord9909.life9909("climb9909", t0 + 500_000L)!!
        assertTrue("the slot under the top, not the flat tail (${climb.peakPx})", climb.peakPx >= 94.0)
        assertEquals(10.0 / climb.peakPx, climb.share, 1e-12)
        assertEquals(130, climb.trades)
    }

    @Test fun theLifeDependsOnTheTradesNotTheOrderTheyArrive() {
        val rnd = java.util.Random(9909)
        repeat(200) { round ->
            val n = 5 + rnd.nextInt(80)
            val px = DoubleArray(n) { 1e-7 * (1 + rnd.nextInt(1000)) }
            val at = LongArray(n) { t0 + rnd.nextInt(3_600_000) }
            val a = "a$round"; val b = "b$round"
            for (i in 0 until n) CoinRecord9909.trade9909(a, px[i], at[i])
            for (i in n - 1 downTo 0) CoinRecord9909.trade9909(b, px[i], at[i])
            val now = t0 + 4_000_000L
            val la = CoinRecord9909.life9909(a, now)!!; val lb = CoinRecord9909.life9909(b, now)!!
            assertEquals(la.state, lb.state)
            assertEquals(la.peakPx.toRawBits(), lb.peakPx.toRawBits())
            assertEquals(la.peakAgeMin.toRawBits(), lb.peakAgeMin.toRawBits())
            assertEquals(la.lastPx.toRawBits(), lb.lastPx.toRawBits())
            // and the same answer as the rule written out: the top slot's high and the best other slot's high
            val bySlot = HashMap<Long, Pair<Double, Long>>()
            for (i in 0 until n) {
                val s = at[i] / 5_000L; val h = bySlot[s]
                if (h == null || px[i] > h.first || (px[i] == h.first && at[i] > h.second)) bySlot[s] = px[i] to at[i]
            }
            val best = bySlot.values.sortedWith(compareByDescending<Pair<Double, Long>> { it.first }.thenByDescending { it.second })
            if (best.size >= 2) {
                assertEquals(best[1].first, la.peakPx, 0.0)
                assertEquals((now - maxOf(best[0].second, best[1].second)) / 60_000.0, la.peakAgeMin, 1e-9)
                val newestAt = at.max()
                assertEquals((0 until n).filter { at[it] == newestAt }.maxOf { px[it] }, la.lastPx, 0.0)
            } else assertFalse(la.hasPeak)
        }
    }

    @Test fun aSeedFoldsTheSameLifeAsEveryTradeAndIsTakenOnce() {
        val prices = doubleArrayOf(3.2e-6, 3.1e-6, 1.0e-6, 2.0e-7)
        val times = longArrayOf(t0 + 60 * min, t0 + 61 * min, t0 + 700 * min - 10_000L, t0)
        assertFalse(CoinRecord9909.seeded9909("DMR9909"))
        assertEquals(4, CoinRecord9909.seed9909("DMR9909", prices, times, 4, t0 + 700 * min))
        assertTrue(CoinRecord9909.seeded9909("DMR9909"))
        val life = CoinRecord9909.life9909("DMR9909", t0 + 700 * min)!!
        assertEquals(1.0 / 3.1, life.share, 1e-9)
        assertEquals(639.0, life.peakAgeMin, 1e-9)
        assertEquals(t0 + 61 * min, CoinRecord9909.peakAt9909("DMR9909"))
        assertEquals(700.0, life.sinceFirstMin, 1e-9)
        // an empty seed is still a seed: the coin is not asked again
        assertEquals(0, CoinRecord9909.seed9909("none9909", DoubleArray(0), LongArray(0), 0, t0))
        assertTrue(CoinRecord9909.seeded9909("none9909"))
        assertNull("no record, no life", CoinRecord9909.life9909("never9909", t0))
    }

    @Test fun theBirthIsTheChainsAndTheEarliestOneWins() {
        CoinRecord9909.birth9909("born9909", t0 + 5 * min, 0)
        CoinRecord9909.birth9909("born9909", t0 + 3 * min, 1)
        CoinRecord9909.birth9909("born9909", t0 + 9 * min, 2)
        val life = CoinRecord9909.life9909("born9909", t0 + 13 * min)!!
        assertEquals(10.0, life.birthAgeMin, 1e-9)
        assertEquals(-1, life.state)
    }

    @Test fun aFullRecordGivesUpTheCoinThatTradedLongestAgo() {
        for (i in 0 until CoinRecord9909.CAP_9909) CoinRecord9909.trade9909("c$i", 1.0, t0 + i)
        CoinRecord9909.trade9909("new9909", 1.0, t0 + 10 * min)
        assertNull("the oldest coin gave its slot up", CoinRecord9909.life9909("c0", t0 + 11 * min))
        assertEquals(1.0, CoinRecord9909.life9909("new9909", t0 + 11 * min)!!.lastPx, 0.0)
        assertEquals(1.0, CoinRecord9909.life9909("c1", t0 + 11 * min)!!.lastPx, 0.0)
    }

    @Test fun badInputIsRefusedInRustWithoutReadingPastAnArray() {
        val d = DoubleArray(4); val l = LongArray(8); val out = DoubleArray(8)
        val core = com.lifecyclebot.engine.truth.NativeCore9765
        assertTrue(core.loaded())
        assertEquals(-1, core.lifeMark(d, l, 1, 1.0, t0))
        assertEquals(-1, core.lifeMark(d, l, -1, 1.0, t0))
        assertEquals(0, core.lifeMark(d, l, 0, Double.NaN, t0))
        assertEquals(0, core.lifeMark(d, l, 0, 1.0, 0L))
        assertEquals(-1, core.lifeFold(DoubleArray(2), LongArray(1), 2, d, l, 0))
        assertEquals(-2, core.lifeRead(d, l, 0, t0, DoubleArray(7)))
        assertEquals(-1, core.lifeRead(d, l, 0, t0, out))
    }

    @Test fun nothingButTheCoinsOwnTradesAndChainBirthWritesItsLife() {
        fun src(p: String) = sequenceOf("src/main/kotlin/com/lifecyclebot/$p", "app/src/main/kotlin/com/lifecyclebot/$p").map(::File).first { it.exists() }.readText()
        val life = src("engine/truth/CoinLife9603.kt")
        for (gone in listOf("class Peak9603", "fun tapePeakUsd9603", "fun markOnTape9896", "rec.peak.mark(current, nowMs)"))
            assertFalse("$gone is gone", life.contains(gone))
        assertFalse(src("engine/StageHistory9311.kt").contains("life.mark("))
        assertFalse(src("engine/truth/CoinLifeTape9603.kt").contains("topAt + CoinLife9603.CORROBORATE_MS_9603"))
        assertTrue(src("engine/TokenMetricStageRouter.kt").contains("CoinLife9603.observe9603(ts.mint, now)"))
        val tape = src("engine/truth/TradeTape8100.kt")
        assertEquals("the two witnessed routes that file a trade write the record", 2, Regex("CoinRecord9909\\.trade9909\\(mint, priceSol, eventMs, isBuy\\)").findAll(tape).count())
        val sums = src("engine/truth/NativeCore9765.kt")
        assertTrue(sums.contains("const val ABI = 99"))   // 9909 added the life calls; later builds raise it (9926: coinRead)
        assertTrue(sums.contains("external fun lifeRead("))
    }
}
