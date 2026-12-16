package com.lifecyclebot.engine

import com.lifecyclebot.engine.chart.PathShape9574
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.0.9574 — the chart library reads a coin from its first seconds, against named coins, and what each then did.
 * These tests pin the read itself (pure): the bar grid, that a read sees only finished bars, the exit arithmetic, that a
 * coin is never its own neighbour and never read from the future, and the printed bar.
 */
class Aate9574ChartPathTest {
    /** A coin printing once a second: [step] is the price ratio per second up to [turn], [after] from there on. */
    private fun coin(mint: String, step: Double, turn: Int, after: Double, secs: Int = 120, sol: Double = 0.5, buys: Boolean = true, t0: Long = 0L): PathShape9574.Path {
        val t = LongArray(secs) { it * 1000L }
        var px = 1e-7
        val p = DoubleArray(secs) { i -> if (i > 0) px *= if (i < turn) step else after; px }
        return PathShape9574.fold9574(mint, mint.take(6), t0, true, t, p, BooleanArray(secs) { buys }, DoubleArray(secs) { sol + (mint.hashCode() and 7) * 0.01 })!!
    }

    @Test fun printsFoldOntoTheRecordersGrid() {
        val p = PathShape9574.fold9574("m", "s", 9L, true, longArrayOf(0L, 400L, 1_200L, 305_000L), doubleArrayOf(2.0, 3.0, 1.0, 4.0),
            booleanArrayOf(true, false, true, true), doubleArrayOf(0.1, 0.2, 0.3, 1.0))!!
        assertArrayEquals("one second bars to 300 s, ten second bars after", intArrayOf(0, 1, 300), p.sec)
        assertArrayEquals(intArrayOf(1, 1, 10), p.dur)
        assertEquals("prices are multiples of the first print", listOf(1.0, 1.5, 1.0, 1.5), listOf(p.o[0], p.h[0], p.l[0], p.c[0]))
        assertEquals(0.5, p.c[1], 1e-12); assertEquals(2.0, p.c[2], 1e-12)
        assertEquals(listOf(1, 1), listOf(p.buys[0], p.sells[0]))
        assertEquals(0.1, p.buySol[0], 1e-12); assertEquals(0.2, p.sellSol[0], 1e-12)
        assertEquals(310, p.endSec)
        assertTrue(p.hasSides)
        assertFalse("no buy flags: the split is unknown, not zero", PathShape9574.fold9574("m", "s", 0L, true, longArrayOf(0L, 1_000L), doubleArrayOf(1.0, 2.0), null, null)!!.hasSides)
        assertNull(PathShape9574.fold9574("m", "s", 0L, true, longArrayOf(0L), doubleArrayOf(0.0), null, null))
        assertEquals(listOf(5, 7, 10, 14, 20, 28, 40, 57, 80), PathShape9574.anchorSecs9574(80).toList())
        assertEquals("the recorder's grid: 1 s bars, then 10 s, 60 s, 300 s", listOf(1, 1, 10, 10, 60, 300), listOf(0, 299, 300, 3_599, 3_600, 21_600).map { PathShape9574.barWidth9574(it) })
    }

    @Test fun aReadSeesOnlyTheBarsFinishedByItsSecond() {
        val whole = coin("RISERaaaa", 1.03, 30, 1.10)
        val t = LongArray(120) { it * 1000L }; var px = 1e-7
        val p = DoubleArray(120) { i -> if (i > 0) px *= if (i < 30) 1.03 else 1.10; px }
        // the same coin, but everything from second 20 on is a different future
        val other = DoubleArray(120) { i -> if (i < 20) p[i] else p[19] * 0.5 }
        val sol = DoubleArray(120) { 0.5 + ("RISERaaaa".hashCode() and 7) * 0.01 }
        val changed = PathShape9574.fold9574("RISERaaaa", "RISERa", 0L, true, t, other, BooleanArray(120) { true }, sol)!!
        assertArrayEquals("what happens after second 20 cannot change the read at second 20", PathShape9574.encode9574(whole, 20), PathShape9574.encode9574(changed, 20))
        assertFalse(PathShape9574.encode9574(whole, 40)!!.contentEquals(PathShape9574.encode9574(changed, 40)!!))
        assertNull("one finished bar is not a shape", PathShape9574.encode9574(whole, 1))
        assertEquals(PathShape9574.DIM_9574, PathShape9574.encode9574(whole, 5)!!.size)
    }

    @Test fun aPathWithNoBuySellSplitLeavesThoseDimensionsMissing() {
        val t = LongArray(60) { it * 1000L }; val p = DoubleArray(60) { 1e-7 * (1.0 + it * 0.01) }
        val split = PathShape9574.fold9574("m", "s", 0L, true, t, p, BooleanArray(60) { it % 2 == 0 }, DoubleArray(60) { 0.2 })!!
        val none = PathShape9574.fold9574("m", "s", 0L, true, t, p, null, DoubleArray(60) { 0.2 })!!
        val a = PathShape9574.encode9574(split, 20)!!; val b = PathShape9574.encode9574(none, 20)!!
        val ctx = PathShape9574.SEGS_9574 * PathShape9574.PER_SEG_9574
        for (d in intArrayOf(2, 4, ctx + 5, ctx + 7)) {
            assertEquals("dimension $d", PathShape9574.MISSING_9574, b[d])
            assertFalse("dimension $d", a[d] == PathShape9574.MISSING_9574)
        }
        assertEquals("price dimensions are the same either way", a[0], b[0])
        // a coin first heard mid-life has no place on its curve
        val mid = PathShape9574.fold9574("m", "s", 0L, false, t, p, null, null)!!
        assertEquals(PathShape9574.MISSING_9574, PathShape9574.encode9574(mid, 20)!![ctx + 1])
    }

    private fun bars(vararg b: DoubleArray): PathShape9574.Path = PathShape9574.Path("m", "s", 0L, true, true,
        IntArray(b.size) { b[it][0].toInt() }, IntArray(b.size) { 1 }, DoubleArray(b.size) { b[it][1] }, DoubleArray(b.size) { b[it][2] },
        DoubleArray(b.size) { b[it][3] }, DoubleArray(b.size) { b[it][4] }, IntArray(b.size) { 1 }, IntArray(b.size) { 0 },
        DoubleArray(b.size) { 1.0 }, DoubleArray(b.size))

    @Test fun theOutcomeIsTheCoinsOwnLaterPathUnderEachGiveBackExit() {
        //            sec  open high low  close
        val p = bars(d(0, 1.0, 1.0, 1.0, 1.0), d(1, 1.0, 1.0, 1.0, 1.0), d(3, 1.2, 1.2, 1.2, 1.2), d(6, 1.2, 2.4, 1.2, 2.4), d(7, 2.4, 2.4, 1.5, 1.6), d(8, 1.6, 1.6, 1.0, 1.0))
        val o = PathShape9574.outcome9574(p, 2, 3, 0.0, 0.05)!!
        assertEquals("the fill is the highest price printed while the order was in flight", 1.2, o.entry, 1e-12)
        assertEquals(100f, o.bestPct, 1e-3f); assertEquals(0f, o.worstPct, 1e-3f); assertEquals(6, o.bestSec)
        assertEquals(-16.667f, o.heldPct, 1e-2f)
        // give back 15 / 25 / 35 / 50 / 65 % from the best price since the buy
        assertArrayEquals(floatArrayOf(70f, 50f, 30f, 0f, -16.667f), o.netPct, 1e-2f)
        assertFalse(o.thin)
        assertEquals("the round trip cost comes off every exit", 53f, PathShape9574.outcome9574(p, 2, 3, 10.0, 0.05)!!.netPct[0], 1e-2f)
        // a stake the coin's own flow could not take back (3 SOL traded after the buy, 1 SOL stake): no gain is counted, a loss is kept
        val thin = PathShape9574.outcome9574(p, 2, 3, 10.0, 1.0)!!
        assertTrue(thin.thin)
        assertEquals(-10f, thin.netPct[0], 1e-3f); assertEquals(-25f, thin.netPct[4], 1e-2f)
        // a bar that opens through the stop fills at its open, not at the stop
        val gap = bars(d(0, 1.0, 1.0, 1.0, 1.0), d(1, 1.0, 1.0, 1.0, 1.0), d(6, 1.0, 2.0, 1.0, 2.0), d(7, 1.0, 1.0, 1.0, 1.0))
        assertEquals(0f, PathShape9574.outcome9574(gap, 2, 3, 0.0, 0.05)!!.netPct[0], 1e-3f)
        assertNull(PathShape9574.outcome9574(p, 0, 3, 0.0, 0.05))
        assertEquals(2.4, PathShape9574.runMultiple9574(p), 1e-12)
    }
    private fun d(sec: Int, o: Double, h: Double, l: Double, c: Double) = doubleArrayOf(sec.toDouble(), o, h, l, c)

    private fun shelf(): PathShape9574.Shelf {
        val s = PathShape9574.Shelf(4_000)
        for (i in 0 until 9) {
            assertTrue(s.add(coin("RISER$i-mint", 1.03, 30, 1.10, t0 = i * 1_000_000L), i * 1_000_000L + 500_000L, 1f, 80, 3, 3.5, 0.05) > 0)
            assertTrue(s.add(coin("FALLR$i-mint", 0.97, 30, 0.90, buys = false, t0 = i * 1_000_000L), i * 1_000_000L + 500_000L, 1f, 80, 3, 3.5, 0.05) > 0)
        }
        s.fit()
        return s
    }

    @Test fun aCoinIsReadByNamedCoinsOfItsOwnShapeNeverItselfNeverTheFuture() {
        val s = shelf()
        assertEquals(18, s.coins)
        val me = coin("RISER4-mint", 1.03, 30, 1.10)
        val f = PathShape9574.encode9574(me, 20)!!
        val r = s.read(f, 20, 8, "RISER4-mint", 0L)!!
        assertEquals(8, r.neighbours.size)
        assertTrue("its neighbours are the coins that moved like it: ${r.neighbours.map { it.sym }}", r.neighbours.all { it.sym.startsWith("RISER") })
        assertFalse("a coin is never its own neighbour", r.neighbours.any { it.mint == "RISER4-mint" })
        val nearest: PathShape9574.Neighbour = r.neighbours.first()
        assertTrue("a neighbour is a named coin at a second of its own life", nearest.mint.endsWith("-mint") && nearest.atSec >= 5 && nearest.weight == 1f)
        assertEquals(17, r.coinsSearched)
        assertTrue("each neighbour carries what its own path did next", r.neighbours.all { it.bestPct > 300f })
        assertEquals(1.0, r.ranShare, 1e-9)
        assertTrue(PathShape9574.clearsBar9574(r))
        val row = PathShape9574.row9574(r)
        assertTrue(row, row.contains("at=20s nearest[RISER") && row.contains("coins=8/17") && row.contains("clearsBar=Y"))
        // forward: only coins whose record was complete by the read may be searched (coins 0..3 finished by 3,500,000 ms)
        val fwd = s.read(f, 20, 0, "RISER4-mint", 3_500_000L)!!
        assertEquals(8, fwd.coinsSearched)
        assertTrue(fwd.neighbours.all { it.mint.substring(5, 6).toInt() <= 3 })
        assertNull("nothing had finished yet", s.read(f, 20, 0, "RISER4-mint", 1L))
        // the coins that fell do not clear the bar, and too few neighbours never do
        val fall = s.read(PathShape9574.encode9574(coin("FALLR4-mint", 0.97, 30, 0.90, buys = false), 20)!!, 20, 8, "FALLR4-mint", 0L)!!
        assertTrue(fall.neighbours.all { it.sym.startsWith("FALLR") })
        assertFalse(PathShape9574.clearsBar9574(fall))
        assertFalse("under eight named coins is not a read to stand on", PathShape9574.clearsBar9574(s.read(f, 20, 7, "RISER4-mint", 0L)))
        assertFalse(PathShape9574.clearsBar9574(null))
        assertEquals(5, s.kFor(4)); assertEquals(10, s.kFor(100)); assertEquals(30, s.kFor(5_000))
    }

    @Test fun theRecordersSavedLineIsReadAsTheSamePath() {
        val line = """{"k":"RUNNER_CHART_9521","v":1,"m":"MintAAA","sym":"XRPUP","t0":1797179978000,"born":1797179977000,"p0":2.8e-8,"bars":[[0,1,1,1.03,1,1.03,2,0,1.0,0],[5,1,1.25,1.47,1.21,1.47,2,1,0.48,0.05],[300,10,2,2.5,1.9,2.2,4,3,1.5,0.7]]}"""
        val p = PathShape9574.parse9521(line)!!
        assertEquals("MintAAA", p.mint); assertEquals("XRPUP", p.sym); assertEquals(1797179978000L, p.t0Ms)
        assertTrue(p.bornKnown); assertTrue(p.hasSides)
        assertArrayEquals(intArrayOf(0, 5, 300), p.sec); assertArrayEquals(intArrayOf(1, 1, 10), p.dur)
        assertEquals(1.47, p.h[1], 1e-12); assertEquals(1.21, p.l[1], 1e-12); assertEquals(2.2, p.c[2], 1e-12)
        assertEquals(3, p.sells[2]); assertEquals(0.7, p.sellSol[2], 1e-12)
        assertFalse("a line made from minute candles has no split", PathShape9574.parse9521(line.replace("\"p0\"", "\"sides\":0,\"p0\""))!!.hasSides)
        assertFalse(PathShape9574.parse9521(line.replace("\"born\":1797179977000", "\"born\":0"))!!.bornKnown)
        assertNull(PathShape9574.parse9521("""{"k":"SOMETHING_ELSE","bars":[[0,1,1,1,1,1,0,0,0,0]]}"""))
        assertNotNull(PathShape9574.encode9574(p, 310))
    }
}
