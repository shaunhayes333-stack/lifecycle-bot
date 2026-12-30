package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinCortex9926
import com.lifecyclebot.engine.truth.CoinRecord9909
import com.lifecyclebot.engine.truth.CoinTrades9914
import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9926 (R610) — the Cortex's read of one coin from that coin's own trades, graded on what the same coin did next. */
class Aate9926CoinCortexTest {
    private class Tape(val t: LongArray, val p: DoubleArray, val sol: DoubleArray, val buy: ByteArray, val wid: IntArray) {
        val n get() = t.size
    }

    private fun tape(rows: List<Triple<Long, Double, Pair<Double, Pair<Boolean, Int>>>>) = Tape(
        LongArray(rows.size) { rows[it].first }, DoubleArray(rows.size) { rows[it].second },
        DoubleArray(rows.size) { rows[it].third.first }, ByteArray(rows.size) { if (rows[it].third.second.first) 1 else 0 },
        IntArray(rows.size) { rows[it].third.second.second })

    private fun row(t: Long, p: Double, sol: Double, buy: Boolean, w: Int) = Triple(t, p, sol to (buy to w))

    private fun kotlinRead(x: Tape, now: Long): Pair<Int, DoubleArray> {
        val out = DoubleArray(CoinCortex9926.OUT_9926)
        return CoinCortex9926.readKotlin9926(x.t, x.p, x.sol, x.buy, x.wid, x.n, now, out) to out
    }

    private val t0 = 1_798_000_000_000L

    /** A launch its own buyers carry: 30 wallets buying into a rising price over 4 minutes. */
    private fun building(): Tape = tape((0 until 60).map { i ->
        row(t0 + i * 4_000L, 1e-8 * (1.0 + i * 0.02), 0.5, buy = i % 5 != 4, w = if (i % 5 == 4) 1 else 100 + i)
    })

    /** The first buyers selling a falling chart. */
    private fun distributing(): Tape = tape(
        (0 until 20).map { i -> row(t0 + i * 1_000L, 1e-8 * (1.0 + i * 0.05), 1.0, true, 10 + i) } +
            (0 until 40).map { i -> row(t0 + 400_000L + i * 5_000L, 2e-8 * (1.0 - i * 0.01), 1.0, buy = i % 4 == 0, w = if (i % 4 == 0) 500 + i else 10 + (i % 20)) })

    @After fun reset() { CoinCortex9926.resetForTest9926(); CoinRecord9909.resetForTest9909(); com.lifecyclebot.engine.truth.CoinTrades9914.source9914 = null }

    @Test fun aCoinItsOwnBuyersCarryReadsBuilding() {
        val x = building()
        val (v, o) = kotlinRead(x, x.t.last() + 1_000L)
        assertEquals("BUILDING", CoinCortex9926.VERDICTS_9926[v])
        assertTrue(o[8] > 0.0)           // up over 2 min
        assertTrue(o[10] >= 0.55)        // buyers hold the minute
        assertTrue(o[13] >= 3.0)         // brand-new buyers
        assertTrue(CoinCortex9926.score9926(v, o) > 0.0)
        assertEquals(v, CoinCortex9926.verdict9926(o))   // the verdict is a pure rule on the read
    }

    @Test fun theFirstBuyersSellingAFallingChartReadsDistributing() {
        val x = distributing()
        val (v, o) = kotlinRead(x, x.t.last() + 1_000L)
        assertEquals("DISTRIBUTING", CoinCortex9926.VERDICTS_9926[v])
        assertTrue(o[11] < 0.40)
        assertTrue(o[14] >= 0.50)        // the first 20 wallets sold most of it
        assertTrue(CoinCortex9926.score9926(v, o) <= -0.5)
    }

    @Test fun farUnderAnOldHighReadsFadedAndATinyTapeReadsThin() {
        val faded = tape((0 until 10).map { row(t0 + it * 6_000L, 1e-8 * (1.0 + it), 0.2, true, 10 + it) } +
            (0 until 10).map { row(t0 + 1_200_000L + it * 6_000L, 4e-9, 0.2, it % 2 == 0, 40 + it) })
        assertEquals("FADED", CoinCortex9926.VERDICTS_9926[kotlinRead(faded, faded.t.last() + 1_000L).first])
        val thin = tape((0 until 5).map { row(t0 + it * 1_000L, 1e-8, 0.1, true, 10 + it) })
        assertEquals("THIN", CoinCortex9926.VERDICTS_9926[kotlinRead(thin, thin.t.last() + 1_000L).first])
    }

    @Test fun oneTradeOrOneBurstNeverSetsTheHigh() {
        // a single print at 10x in one 5 s slot, then trading at 1x: the high is the second slot's, not the spike
        val x = tape(listOf(row(t0, 1e-8, 0.1, true, 1), row(t0 + 1_000L, 1e-7, 0.1, true, 2), row(t0 + 2_000L, 1e-7, 0.1, true, 3)) +
            (1..20).map { row(t0 + it * 6_000L, 1e-8, 0.1, it % 2 == 0, 10 + it) })
        val (_, o) = kotlinRead(x, x.t.last() + 1_000L)
        assertEquals(1e-8, o[4], 1e-20)
        assertEquals(1.0, o[6], 1e-12)
    }

    @Test fun theRustReadIsTheKotlinReadToTheBit() {
        if (!NativeCore9765.loaded()) { System.err.println("coinRead9926: native library absent, Kotlin reference only"); return }
        val r = java.util.Random(9926)
        repeat(200) { k ->
            val n = 1 + r.nextInt(400)
            var t = t0 + r.nextInt(1_000_000)
            var p = 1e-8 * (1.0 + r.nextDouble())
            val rows = (0 until n).map {
                t += r.nextInt(8_000)
                p *= 1.0 + (r.nextDouble() - 0.48) * 0.06
                row(t, if (r.nextInt(50) == 0) Double.NaN else p, r.nextDouble() * 3.0, r.nextBoolean(), if (r.nextInt(10) == 0) 0 else 1 + r.nextInt(60))
            }
            val x = tape(rows)
            val now = x.t.last() + r.nextInt(400_000)
            val (vk, ok) = kotlinRead(x, now)
            val table = IntArray(2 * 4096) { Int.MIN_VALUE }
            val fb = ByteArray(4096)
            val on = DoubleArray(CoinCortex9926.OUT_9926)
            val vn = NativeCore9765.coinRead(x.t, x.p, x.sol, x.buy, x.wid, x.n, now, table, fb, on)
            assertEquals("coin $k verdict", vk, vn)
            for (i in ok.indices) assertEquals("coin $k value $i", java.lang.Double.doubleToLongBits(ok[i]), java.lang.Double.doubleToLongBits(on[i]))
        }
    }

    @Test fun eachReadIsGradedOnTheSameCoinsOwnTradesFifteenMinutesLater() {
        val x = building()
        val mint = "Cortex9926GradeMint"
        val later = x.t.last() + 16 * 60_000L
        // the coin doubles after the read and then gives half back
        val after = listOf(row(x.t.last() + 120_000L, x.p.last() * 2.0, 1.0, true, 900), row(x.t.last() + 600_000L, x.p.last() * 1.5, 1.0, false, 901))
        val all = tape((0 until x.n).map { row(x.t[it], x.p[it], x.sol[it], x.buy[it].toInt() == 1, x.wid[it]) } + after)
        CoinTrades9914.source9914 = { m, from, rows ->
            if (m != mint) 0 else {
                val idx = (0 until all.n).filter { all.t[it] >= from }.takeLast(rows.cap)
                idx.forEachIndexed { k, i ->
                    rows.t[k] = all.t[i]; rows.p[k] = all.p[i]; rows.sol[k] = all.sol[i]; rows.buy[k] = all.buy[i].toInt() == 1
                    rows.wallet[k] = "W${all.wid[i]}"
                }
                rows.n = idx.size
                idx.size
            }
        }
        val readAt = x.t.last() + 1_000L
        CoinCortex9926.oldForTest9926(mint, "SOME_RULE")          // what the old Cortex would have refused, kept with the read
        CoinCortex9926.runForTest9926(mint, readAt)
        assertEquals(1, CoinRecord9909.cortexRead9926(mint)?.first)   // BUILDING lands in the coin's record
        CoinCortex9926.runForTest9926("Other9926", later)    // the next read grades what is due
        val g: CoinRecord9909.Grade9926 = CoinRecord9909.gradeRead9926(mint)!!
        assertEquals("BUILDING", CoinCortex9926.VERDICTS_9926[g.verdict])
        assertEquals(100.0, g.maxPct, 1e-6)
        assertEquals(50.0, g.minPct, 1e-6)
        assertEquals(1, g.old)
        assertEquals(" cortex=BUILDING,graded:BUILDING+100%/+50%,oldCortex:refuse", CoinCortex9926.field9926(mint))
        assertEquals("", CoinCortex9926.field9926("NeverRead9926"))
    }

    @Test fun aYoungCoinIsReadOnEveryTradeAndAnOlderOneByItsOwnTapeSpeed() {
        val now = 1_798_000_000_000L
        assertEquals(1_000L, CoinCortex9926.gap9926(now - 60_000L, 0.0, now))           // first 5 min from birth
        assertEquals(1_000L, CoinCortex9926.gap9926(0L, 0.0, now))                      // birth unknown
        assertEquals(3_000L, CoinCortex9926.gap9926(now - 3_600_000L, 45.0, now))
        assertEquals(8_000L, CoinCortex9926.gap9926(now - 3_600_000L, 12.0, now))
        assertEquals(15_000L, CoinCortex9926.gap9926(now - 3_600_000L, 2.0, now))
        val rec = File("src/main/kotlin/com/lifecyclebot/engine/truth/CoinRecord9909.kt").readText()
        assertTrue(rec.contains("if (r == 1) CoinCortex9926.onTrade9926(mint)"))
    }

    @Test fun itIsAskedAtTheGateAndDecidesNothing() {
        val cx = File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        val gate = cx.substringAfter("fun entryRefusal(").substringBefore("fun strongSetupNegative8094(")
        assertTrue(gate.contains("com.lifecyclebot.engine.truth.CoinCortex9926.ask9926(ts.mint, rule)"))
        assertTrue(gate.contains("return null\n    }"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CoinCortex9926.kt").readText()
        assertFalse(src.contains("ForwardReturnLabeler7731") || src.contains("LanePlaybook7907") || src.contains("CortexScoreboard7885"))
        // no report section of its own: one field on the coin's runner row
        assertFalse(File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText().contains("CoinCortex9926"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerCapture8017.kt").readText().contains("CoinCortex9926.field9926(mint)"))
    }
}
