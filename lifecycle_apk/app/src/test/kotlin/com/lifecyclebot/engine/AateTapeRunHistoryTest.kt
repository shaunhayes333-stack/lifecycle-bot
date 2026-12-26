package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.TradeTape8100.TapeBuf9652
import org.junit.Assert.*
import org.junit.Test

class AateTapeRunHistoryTest {
    private val cd = ChartDirection9607
    private val t = 1_797_787_000_000L
    private fun TapeBuf9652.tick(ms: Long, px: Double, pid: Int = 1, buy: Boolean = true,
                                 quote: Boolean = false, sizeSol: Double = 0.25) =
        insertOrdered(t + ms, px, sizeSol, buy, quote, 0, pid, t + ms, 1.0, false, true)

    @Test fun eightHundredRecentPrintsDoNotRestartTheThirdBuyClockOrEraseAHigh() {
        for (path in listOf(listOf(1.0, 2.0, 1.1), listOf(1.0, 2.0, 1.1, 1.6, 1.0))) {
            val ring = TapeBuf9652()
            val all = TapeBuf9652(16, 1_000)
            for (q in listOf(ring, all)) {
                path.forEachIndexed { i, px -> q.tick(i * 10_000L, px) }
                repeat(800) { q.tick(50_000L + it * 10L, 1.0) }
            }
            assertEquals(800, ring.size)
            assertEquals(t + 50_000L, ring.firstAtMs())
            val r = cd.runOf9744(ring, t + 58_000L)
            assertEquals(cd.runOf9744(all, t + 58_000L), r)
            assertEquals(t + 20_000L, r.thirdBuyAtMs)
            assertEquals(if (path.size == 3) 1 else 2, r.swingHighs)
            assertEquals(path.size == 5, r.highsFalling)
            assertEquals(if (path.size == 3) cd.SAME_RUN_REASON_9744 else null, cd.runWait9744(r, t + 58_000L))
        }
    }

    @Test fun partialBucketIsCarriedOnceAndOnlyPositiveExecutedBuysCount() {
        val q = TapeBuf9652(4, 4)
        q.tick(0L, 2.0, quote = true)
        q.tick(1L, 1.8, sizeSol = 0.0)
        q.tick(2L, 1.4, buy = false)
        q.tick(3L, 1.3)
        q.tick(4L, 1.0)
        q.tick(10_000L, 1.10)
        q.tick(20_000L, 1.2)
        q.tick(30_000L, 1.30)
        assertEquals(ChartDirection9607.Run9744(t + 10_000L, 0, false), cd.runOf9744(q, t + 31_000L))
        q.tick(40_000L, 1.05)
        repeat(3) { assertEquals(ChartDirection9607.Run9744(t + 10_000L, 1, false), cd.runOf9744(q, t + 41_000L)) }
        assertEquals(0, cd.runOf9744(q, t + 39_999L).swingHighs)
    }

    @Test fun pressureTrimAndSwitchingPoolsFollowEachVenuesUntrimmedHistory() {
        val ring = TapeBuf9652(8, 64)
        val all = TapeBuf9652(16, 2_000)
        val rng = java.util.Random(9745L)
        repeat(1_600) { i ->
            val pid = i % 4
            val ms = 300L * i
            val px = (1.0 + rng.nextDouble()) * (1 + pid)
            for (q in listOf(ring, all)) q.tick(ms, px, pid, i % 3 != 0, i % 7 == 0)
            if (i % 200 == 199) while (ring.size > 20) ring.removeFirst()
            assertEquals("print $i", cd.runOf9744(all, t + ms), cd.runOf9744(ring, t + ms))
        }
    }

    @Test fun aLateReceiptOrStalePrefixCannotCreateABindingRun() {
        val q = TapeBuf9652(4, 4)
        q.insertOrdered(t, 1.0, 0.25, true, false, 0, 1, t + 90_000L, 1.0, false, true)
        q.tick(10_000L, 2.0)
        q.tick(20_000L, 1.0)
        repeat(4) { q.tick(30_000L + it, 1.0) }
        assertEquals(0, cd.runOf9744(q, t + 60_000L).swingHighs)
        assertEquals(1, cd.runOf9744(q, t + 90_000L).swingHighs)
        assertEquals(0, cd.runOf9744(q, t + 3_600_001L).swingHighs)
        repeat(4) { q.tick(100_000L + it, 1.0, 1, quote = true) }
        assertEquals(0, cd.runOf9744(q, t + 110_000L).swingHighs)
    }

    @Test fun untrustedPrefixFallsBackToTheRetainedTape() {
        val q = TapeBuf9652(4, 4)
        for (i in 1..6) q.tick(i * 1_000L, 1.0)
        q.tick(500L, 1.0) // delayed event crosses the already folded cut
        assertEquals(t + 5_000L, cd.runOf9744(q, t + 6_000L).thirdBuyAtMs)
        q.tick(7_000L, 1.0)
        assertEquals(t + 6_000L, cd.runOf9744(q, t + 7_000L).thirdBuyAtMs)
        val crowded = TapeBuf9652(4, 4)
        for (i in 1..5) crowded.tick(i * 1_000L, 1.0, i)
        repeat(4) { crowded.tick(6_000L + it, 1.0, 5) }
        assertEquals(t + 6_002L, cd.runOf9744(crowded, t + 7_000L).thirdBuyAtMs)
    }
}
