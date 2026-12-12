package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CostLedger7962
import com.lifecyclebot.engine.truth.CostSides8169
import com.lifecyclebot.engine.truth.NetEdge8030
import com.lifecyclebot.engine.truth.TradeCostMeasurement8090
import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

/** Own executable costs stay authoritative; another token's older-mark movement is not a fee. */
class Aate9465CostBasisTest {
    private val lane = "COST_BASIS_CONTROL_9465"

    @Suppress("UNCHECKED_CAST")
    private fun withLaneMarks(markPct: Double, block: () -> Unit) = synchronized(CostLedger7962) {
        val field = CostLedger7962::class.java.getDeclaredField("byLane").apply { isAccessible = true }
        val loaded = CostLedger7962::class.java.getDeclaredField("loaded").apply { isAccessible = true }
        val rows = field.get(null) as MutableMap<String, ArrayDeque<DoubleArray>>
        val previous = rows[lane]
        val wasLoaded = loaded.getBoolean(null)
        loaded.setBoolean(null, true)
        rows[lane] = ArrayDeque(List(8) { doubleArrayOf(markPct, 1.0, markPct / 2.0, markPct / 2.0, 0.0) })
        try { block() } finally {
            if (previous == null) rows.remove(lane) else rows[lane] = previous
            loaded.setBoolean(null, wasLoaded)
        }
    }

    @Test fun identicalReceiptsWithDifferentEarlierMarksCannotChangeTheCandidatesCost() {
        val q = BigInteger.valueOf(1000L)
        val contemporaneous = CostSides8169.sides8169(1.0, 0.0, q, 0, 0.001, 1.0,
            listOf(TradeCostMeasurement8090.Sale(q, 0.98, 0.001, 1.0)))
        val oldMarks = CostSides8169.sides8169(1.0, 0.0, q, 0, 0.00096, 1.0,
            listOf(TradeCostMeasurement8090.Sale(q, 0.98, 0.00102, 1.0)))
        assertEquals(CostSides8169.Verdict8169.MEASURED, oldMarks.verdict)
        assertEquals(2.0, contemporaneous.costPct, 1e-9)
        assertEquals(8.0, oldMarks.costPct, 1e-9)
        assertNull(RoundTrip8418.markLift8418(oldMarks.costPct, false))
        assertNull(RoundTrip8418.markLift8418(oldMarks.costPct, true))
        // The discrepancy remains in the diagnostic, not erased or reclassified as a signed fee receipt.
        assertEquals(6.0, oldMarks.costPct - contemporaneous.costPct, 1e-9)
    }

    @Test fun actualPreTradeOwnerDoesNotImportAnotherTokensMarkMedian() {
        // No curve exemption is involved: this exercises the non-curve reader that had reinstated mark friction.
        val mint = "non-curve-cost-control-9465"
        val own = NetEdge8030.costPct8030(lane, 1.0, 1_000_000.0, mint, 1_000_000.0)
        assertTrue(own.isFinite() && own > 0.0)
        withLaneMarks(own + 8.0) {
            assertEquals(own + 8.0, CostLedger7962.measuredMedianPct8329(lane, 2)!!, 1e-9)
            assertEquals(own, NetEdge8030.preTradeCostPct8329(lane, 1.0, 1_000_000.0, mint, 1_000_000.0), 1e-9)
            assertEquals(own + 8.0, CostLedger7962.measuredMedianPct8329(lane, 2)!!, 1e-9)
        }
    }

    @Test fun ownCostStillSetsTheExistingEconomicBoundary() {
        for (cost in listOf(2.0, 4.0, 14.8)) {
            assertTrue(NetEdge8030.entryClears8030(cost * NetEdge8030.EDGE_MULT, cost))
            assertFalse(NetEdge8030.entryClears8030(cost * NetEdge8030.EDGE_MULT - 0.01, cost))
        }
    }

    @Test fun bothLiveReadersRespectTheExistingCostBasisOwner() {
        fun src(name: String) = File("src/main/kotlin/com/lifecyclebot/engine/$name").readText()
        val pre = src("truth/NetEdge8030.kt").substringAfter("fun preTradeCostPct8329(").substringBefore("private val gapCharged8823")
        val direct = src("truth/CostLedger7962.kt").substringAfter("fun liveRefusal7962(").substringBefore("// ── persistence")
        assertTrue(pre.contains("RoundTrip8418.markLift8418(mark9465,"))
        assertTrue(direct.contains("RoundTrip8418.markLift8418(mark9465,"))
        assertTrue(pre.contains("?: return model + gap"))
        assertTrue(src("truth/EntryEconomics8329.kt").contains("NetEdge8030.preTradeCostPct8329(lane, sizeSol, liq, ts.mint, ts.lastMcap)"))
    }
}
