package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TapeStage8316
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9727 (P0-02) — a coin check reads its tape and its stage once. A shared answer is always the answer a fresh read gives. */
class Aate9727SharedReadTest {
    private val t = TradeTape8100
    private val pools = listOf("", "", "poolA", "poolB")

    private fun add(q: TradeTape8100.TapeBuf9652, r: java.util.Random, at: Long) {
        val price = when (r.nextInt(12)) { 0 -> 0.0; 1 -> Double.NaN; else -> 1e-7 * (1 + r.nextInt(50)) }
        q.insertOrdered(at, price, r.nextInt(100) / 100.0, r.nextBoolean(), r.nextInt(4) == 0,
            com.lifecyclebot.engine.truth.MintInterner9650.intern("s${r.nextInt(3)}"),
            com.lifecyclebot.engine.truth.MintInterner9650.intern(pools[r.nextInt(pools.size)]), at, 1.0, false, true)
    }

    /** The unshared answer: the reader over a plain list of the same trades. */
    private fun fresh(q: TradeTape8100.TapeBuf9652, now: Long, w: Long): List<TradeTape8100.Print8128> =
        t.printsOf9211(ArrayDeque((0 until q.size).map { q.materialize(it) }), now, w)

    @Test fun laterPoolCannotHideCurrentDemandOrSurviveClockRewind() {
        val q = TradeTape8100.TapeBuf9652()
        val pools = com.lifecyclebot.engine.truth.MintInterner9650
        val a = pools.intern("curve-prefix"); val b = pools.intern("amm-after")
        for (at in 1000L..3000L step 1000L) q.insertOrdered(at,1.0,1.0,true,false,0,a,at,1.0,false,true)
        q.insertOrdered(4000L,2.0,5.0,false,false,0,b,4000L,1.0,false,true)
        for (now in listOf(3999L,4000L,3999L)) {
            val count = if (now < 4000L) 3 else 1
            assertEquals(count, t.printsOf9211(q,now,60000L).size)
            assertEquals(count, t.observedOf9211(q,now,60000L).size)
            assertEquals(count, t.executedCountOf9211(q,now,60000L))
            assertEquals(if (count == 3) 3.0 else 5.0, t.executedSolOf9352(q,now,60000L),0.0)
            val wave = com.lifecyclebot.engine.truth.ChartDirection9607.waveOf9735(q,now,60000L,0.75)
            assertEquals(if (count == 3) 3 else 0, wave.buys)
        }
    }

    @Test fun noForwardPriceInPlanOrRewoundCache() {
        val mark = com.lifecyclebot.engine.truth.MarkBars7948
        val mint = "causalClockFixture"
        mark.note7948(mint,1.0,120000L); mark.note7948(mint,2.0,180000L)
        assertEquals(1.0,mark.bars7948(mint,179999L,120000L).single().close,0.0)
        val pts = listOf(120000L,180000L).map { com.lifecyclebot.data.Candle(it,it/60000.0,0.0,0.0,0.0) }
        assertEquals(2.0,com.lifecyclebot.engine.truth.TradePlan7739.minuteBars9718(pts,179999L).single().close,0.0)
        DecisionAnswers9727.decide(mint) {
            fun ask(at: Long) = DecisionAnswers9727.of(DecisionAnswers9727.Metric.ENTRY_BARS,mint,atMs=at) { at }
            assertEquals(180000L,ask(180000L)); assertEquals(179999L,ask(179999L))
        }
    }

    @Test fun aSharedTapeReadIsAlwaysTheFreshReadAsTheTapeAndTheClockMove() {
        var compared = 0
        for (seed in 1L..25L) {
            val r = java.util.Random(seed)
            val q = TradeTape8100.TapeBuf9652(initialCap = 4, maxCap = 60)
            var clock = 5_000_000L
            repeat(220) {
                when (r.nextInt(4)) {
                    0 -> { clock += r.nextInt(4_000); add(q, r, clock) }
                    1 -> add(q, r, clock - r.nextInt(20_000))                     // a late print, filed in its place
                    2 -> if (r.nextInt(5) == 0) q.removeFirst()
                    else -> clock += r.nextInt(9_000)
                }
                // The same question again, the clock forward, the clock back, and another window.
                for (now in listOf(clock, clock, clock + 1L, clock + 7_000L, clock - 6_000L)) for (w in listOf(30_000L, 3_600_000L)) {
                    assertEquals(fresh(q, now, w), t.printsOf9211(q, now, w)); compared++
                    assertEquals("price-only marks, on their own answer",
                        t.observedOf9211(ArrayDeque((0 until q.size).map { q.materialize(it) }), now, w), t.observedOf9211(q, now, w))
                }
            }
        }
        assertEquals(25 * 220 * 5 * 2, compared)
    }

    @Test fun theSameQuestionIsAnsweredWithoutBuildingItAgain() {
        val q = TradeTape8100.TapeBuf9652()
        for (i in 0 until 50) q.insertOrdered(1_000_000L + i * 1_000L, 1e-7, 0.1, true, false, 0, 0, 0L, 1.0, false, true)
        val first = t.printsOf9211(q, 1_060_000L, 3_600_000L)
        assertSame(first, t.printsOf9211(q, 1_060_500L, 3_600_000L))
        q.insertOrdered(1_060_600L, 2e-7, 0.1, true, false, 0, 0, 0L, 1.0, false, true)
        assertEquals("a new trade is read at once", 51, t.printsOf9211(q, 1_061_000L, 3_600_000L).size)
    }

    @Test fun tradesInEnoughMinutesIsTheOldCountOfDifferentMinutes() {
        for (seed in 1L..60L) {
            val r = java.util.Random(seed * 7)
            val q = TradeTape8100.TapeBuf9652()
            var at = 9_000_000L
            repeat(r.nextInt(40)) { at += r.nextInt(120_000); add(q, r, at) }
            for (now in listOf(at, at + 600_000L, at - 90_000L)) for (need in 1..12) {
                val minutes = fresh(q, now, 3_600_000L).map { it.atMs / 60_000L }.distinct().size
                assertEquals(minutes >= need, t.tradesAcrossMinutesOf9727(q, now, 3_600_000L, need))
            }
        }
    }

    // What the stage read computed before 9727, from the same rules.
    private fun oldStage(prints: List<TradeTape8100.Print8128>, now: Long, age: Double): Triple<TokenMetricStageRouter.Stage, Double, Double>? {
        if (!age.isFinite() || age < 0.0 || age > TapeStage8316.MAX_AGE_MIN_8316) return null
        val exec = prints.filter { !it.priceOnly && it.priceSol.isFinite() && it.priceSol > 0.0 }
        if (exec.size < TapeStage8316.MIN_PRINTS_8316) return null
        val off = ((1.0 - exec.last().priceSol / exec.maxOf { it.priceSol }) * 100.0).coerceAtLeast(0.0)
        val from = (exec.last().priceSol / exec.first().priceSol - 1.0) * 100.0
        val flow = exec.filter { now - it.atMs in 0L..180_000L && it.sol.isFinite() && it.sol > 0.0 }
        if (flow.size < 3) return null
        val buy = flow.filter { it.isBuy }.sumOf { it.sol }; val sell = flow.filter { !it.isBuy }.sumOf { it.sol }
        if (!(buy + sell > 0.0)) return null
        val stage = TapeStage8316.stageOf8316(off, from, buy / (buy + sell) * 100.0, buy - sell, age) ?: return null
        return Triple(stage, buy - sell, off)
    }

    @Test fun theOnePassStageReadIsTheOldStageRead() {
        var named = 0
        for (seed in 1L..3_000L) {
            val r = java.util.Random(seed)
            val now = 10_000_000L
            var p = 1e-7
            val prints = (0 until r.nextInt(30)).map { i ->
                p *= 1.0 + (r.nextDouble() - 0.42) * 0.3
                TradeTape8100.Print8128(now - 300_000L + i * 10_000L, if (r.nextInt(15) == 0) Double.NaN else p,
                    if (r.nextInt(10) == 0) 0.0 else r.nextDouble(), r.nextInt(5) < 3, "s", "", r.nextInt(8) == 0)
            }
            val age = r.nextDouble() * 24.0
            val new = TapeStage8316.classify8316(prints, now, age)
            assertEquals("seed $seed", oldStage(prints, now, age), new?.let { Triple(it.stage, it.netSol, it.offPeakPct) })
            if (new != null) named++
        }
        assertTrue("the fixture names stages, $named", named > 300)
    }

    @Test fun aSharedStageEndsWhenItsInputsMoveOrItsSecondIsOver() {
        val ts = TokenState(mint = "Stage9727${System.nanoTime()}pump", symbol = "S")
        ts.lastPrice = 1e-6; ts.lastMcap = 9_000.0; ts.lastLiquidityUsd = 4_000.0
        val now = System.currentTimeMillis()
        val a = TokenMetricStageRouter.snapshot(ts, now)
        assertEquals("a caller with its own clock gets that clock's read", a.stage, TokenMetricStageRouter.snapshot(ts, now).stage)
        val shared = TokenMetricStageRouter.snapshot(ts)
        assertEquals(TokenMetricStageRouter.snapshot(ts, System.currentTimeMillis()).stage, shared.stage)
        ts.lastPrice = 5e-7
        val moved = TokenMetricStageRouter.snapshot(ts)
        assertNotSame("a new price is read again", shared, moved)
        assertEquals(TokenMetricStageRouter.snapshot(ts, System.currentTimeMillis()).stage, moved.stage)
        val other = TokenState(mint = ts.mint, symbol = "T"); other.lastPrice = 5e-7; other.lastMcap = 9_000.0; other.lastLiquidityUsd = 4_000.0
        assertNotSame("another object for the same mint is another read", moved, TokenMetricStageRouter.snapshot(other))
    }
}
