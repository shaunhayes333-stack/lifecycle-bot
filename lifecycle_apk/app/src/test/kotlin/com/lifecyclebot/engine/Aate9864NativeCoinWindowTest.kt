package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MintInterner9650
import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.v3.scoring.CoinTapeWindow9838
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class Aate9864NativeCoinWindowTest {
    private val end = 1_800_000_000_000L
    private val window = CoinTapeWindow9838.BARS * CoinTapeWindow9838.BAR_MS
    private val start = end - window
    private val now = end + 5_000L
    private val a = MintInterner9650.intern("v3-window-pool-a")
    private val b = MintInterner9650.intern("v3-window-pool-b")
    private val tape = TradeTape8100

    private fun compare(q: TradeTape8100.TapeBuf9652, clock: Long) {
        val ver = q.version9727
        val old = tape.printsOf9211(q, clock, window)
        val packed = LongArray(800 * 4)
        val n = tape.copyCoinWindowOf9864(q, clock, window, packed, 0)
        assertEquals(old.size, n)
        for (i in old.indices) {
            assertEquals(old[i].atMs - (clock - window), packed[i * 4])
            assertEquals(old[i].priceSol.toRawBits(), packed[i * 4 + 1])
            assertEquals(old[i].sol.toRawBits(), packed[i * 4 + 2])
            assertEquals(if (old[i].isBuy) 1L else 0L, packed[i * 4 + 3])
        }
        val bytes = DoubleArray(212)
        val nBars = NativeCore9765.coinWindow(packed, n, DoubleArray(800), bytes)
        val original = CoinTapeWindow9838.of(old, clock)
        assertEquals(original?.size ?: 0, nBars)
        if (original != null) {
            listOf(original.high,original.low,original.close,original.buySol,original.sellSol,original.whaleBuySol,original.whaleSellSol)
                .forEachIndexed { i, col -> assertArrayEquals(col, bytes.copyOfRange(i * 30,i * 30 + nBars), 0.0) }
            assertEquals(original.tradedBars.toDouble(), bytes[210], 0.0)
            assertEquals(original.whaleMinSol, bytes[211], 0.0)
        }
        assertEquals(ver,q.version9727)
    }

    @Test fun ringCopyVenueClockTieAndWrappedHistoryRemainExact() {
        assertTrue(NativeCore9765.loaded())
        val r = Random(9864)
        for (cap in listOf(16,63,800)) {
            val q = TradeTape8100.TapeBuf9652(4,cap)
            repeat(cap * 3) { i ->
                val at = start + r.nextInt(31)*30_000L + (i % 5)
                q.insertOrdered(at, r.nextDouble()+0.001, if (i%23==0) Double.NaN else r.nextDouble(),
                    i%2==0,i%17==0,0,when (i%11) {0->b;1->0;else->a},at+50L,0.0,i%19==0,true)
                if(i%37==0) q.removeFirst()
                if(i%67==0) compare(q,end)
            }
            q.insertOrdered(end, 33.0,2.0,true,false,0,b,end,0.0,false,true)
            compare(q,end)
            compare(q,end-30_000L)
            if (tape.printsOf9211(q,end,window).isNotEmpty())
                assertEquals(-1,tape.copyCoinWindowOf9864(q,end,window,LongArray(1),0))
            assertEquals(-1,tape.copyCoinWindowOf9864(q,end,window,LongArray(3200),801))
        }
    }

    @Test fun rawJniParityAgainstUnchangedKotlinOracleAndFailureControls() {
        assertTrue(NativeCore9765.loaded())
        val r=Random(7635)
        repeat(1000) {
            val prints=List(r.nextInt(801)) {
                val at=start+r.nextInt(31)*30_000L+r.nextInt(4)
                TradeTape8100.Print8128(at,r.nextDouble()+0.0001,
                    when(r.nextInt(7)){0->Double.NaN; 1->-0.0;2->Double.MAX_VALUE;else->r.nextDouble()},
                    r.nextBoolean(),priceOnly=r.nextInt(9)==0)
            }.sortedBy{it.atMs}
            val ref=CoinTapeWindow9838.of(prints,now)
            val actual=CoinTapeWindow9838.packedFromPrints9864(prints,now)
            assertTrue(actual.valid)
            assertTrue(CoinTapeWindow9838.same9864(ref,actual.window))
        }
        val rows=(0 until 10).map { TradeTape8100.Print8128(start+it*30_000L,1.0,1.0,true) }
        assertFalse(CoinTapeWindow9838.packedFromPrints9864(rows.reversed(),now).valid)
        assertTrue(NativeCore9765.coinWindow(LongArray(7),2,DoubleArray(2),DoubleArray(212))<0)
        val alias=DoubleArray(212)
        assertTrue(NativeCore9765.coinWindow(LongArray(8),2,alias,alias)<0)
    }
}
