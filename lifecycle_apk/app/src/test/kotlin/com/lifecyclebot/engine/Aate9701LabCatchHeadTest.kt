package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CatchHead9069
import com.lifecyclebot.engine.truth.TreeRanker8737
import com.lifecyclebot.network.PumpMints9105
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** V5.0.9701 — the catch head's run made in the lab process reads back as the run this process makes, on the same coins. */
class Aate9701LabCatchHeadTest {
    @get:Rule val tmp = TemporaryFolder()
    private val h = CatchHead9069
    @After fun clear() { PumpMints9105.resetForTest9105() }

    private fun rows(n: Int): List<CatchHead9069.Row9069> {
        val rnd = java.util.Random(9701L)
        return (0 until n).map { i ->
            val signal = rnd.nextDouble()
            val x = DoubleArray(TreeRanker8737.FEATURES.size) { Double.NaN }.also { it[0] = signal; it[1] = rnd.nextDouble() }
            val p = if (signal > 0.6) CatchHead9069.Path9069(60.0, -5.0, -5.0, 30.0, 3.0) else CatchHead9069.Path9069(6.0, -35.0, -35.0, -35.0, 3.0)
            CatchHead9069.Row9069("M$i", 1_800_000_000_000L + i * 600_000L, x, p)
        }
    }

    private fun bits(r: CatchHead9069.Record9069) = listOf<Any>(r.n, r.sum.toRawBits(), r.sq.toRawBits(), r.best.toRawBits(), r.hits, r.runners)

    @Test fun theFitReadsBackBitForBit() {
        val all = rows(2_000)
        val f = requireNotNull(h.fit9069(all, 1_800_000_000_000L))
        val file = tmp.newFile("fit.bin")
        h.writeOutcome9701(CatchHead9069.Outcome9701(f, 2_000, 1_999), file)
        val o = h.readOutcome9701(file); val g = requireNotNull(o.fit)
        assertEquals(2_000 to 1_999, o.rows to o.coins)
        assertEquals(listOf<Any>(f.stop, f.q, f.theta.toRawBits(), f.armed, f.rows, f.atMs), listOf<Any>(g.stop, g.q, g.theta.toRawBits(), g.armed, g.rows, g.atMs))
        assertEquals(bits(f.test), bits(g.test)); assertEquals(bits(f.base), bits(g.base))
        for (r in all) assertEquals(f.model.predict(r.x).toRawBits(), g.model.predict(r.x).toRawBits())
        h.writeOutcome9701(CatchHead9069.Outcome9701(null, 7, 3), file)
        val unfit = h.readOutcome9701(file)
        assertNull(unfit.fit); assertEquals(7 to 3, unfit.rows to unfit.coins)
    }

    /** The registry decides which coins the head may learn from, so the lab must hold the trading process's own. */
    @Test fun theLabLearnsFromTheTradingProcesssCoins() {
        PumpMints9105.resetForTest9105()
        val launch = "8i2ssMZBaS3HShu5hoDEV4tVLf5RGXeNJnK3LNTHTH9e"; val other = "HzwqbKZw8HxMN6bF2yFZNrht3c2iXXzpKcFu7uBEDKtr"
        PumpMints9105.confirm9105(launch, "TEST_9701", 1_800_000_000_000L)
        val research = tmp.newFile("research.jsonl"); val dataset = tmp.newFile("dataset.jsonl"); val list = tmp.newFile("mints.txt")
        for (m in listOf(launch, other)) {
            research.appendText("{\"t\":1800000000000,\"horizonMs\":3600000,\"mint\":\"$m\",\"lane\":\"SHITCOIN\",\"cost\":3,\"gross\":40,\"peakPct\":60,\"minPct\":-3,\"reason\":\"NATIVE_READY\",\"path9013\":{\"dip\":-3,\"tPeakS\":60,\"gb5\":null}}\n")
            dataset.appendText("{\"t\":1800000000000,\"horizonMs\":900000,\"mint\":\"$m\",\"lane\":\"SHITCOIN\",\"modelEpoch\":8801,\"liq\":5000,\"mcap\":9000,\"age\":1.4,\"cost\":3,\"net\":-12}\n")
        }
        fun run() = h.outcomeOf9701(research, dataset, 0L, 1_800_100_000_000L).rows
        val here = run()
        assertEquals("only the coin pump.fun did not make", 1, here)
        PumpMints9105.exportFor9701(list)
        PumpMints9105.resetForTest9105()
        assertEquals("a process without the registry would learn from the launch too", 2, run())
        PumpMints9105.adoptInLab9701(list)
        assertEquals(here, run())
    }
}
