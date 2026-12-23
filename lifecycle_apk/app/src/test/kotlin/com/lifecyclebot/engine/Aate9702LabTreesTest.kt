package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeModel8537
import com.lifecyclebot.engine.truth.FieldManual7715
import com.lifecyclebot.engine.truth.TreeRanker8737
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** V5.0.9702 — the tree ranker's fit made in the lab process reads back as itself, on the stops the trading process holds. */
class Aate9702LabTreesTest {
    @get:Rule val tmp = TemporaryFolder()
    @After fun clear() { FieldManual7715.labStops9702 = null }

    @Test fun theFitReadsBackBitForBit() {
        val rnd = java.util.Random(9702L)
        val xs = List(2_100) { DoubleArray(TreeRanker8737.FEATURES.size) { k -> if (k % 5 == 4) Double.NaN else rnd.nextDouble() } }
        val m = TreeRanker8737.train8737(xs, xs.map { it[0] * 30 - it[1] * 20 }, xs.map { 0.5 }, 1_800_000_000_000L, trees = 20, rowFrac = 0.5, colFrac = 0.5)
        val f = tmp.newFile("trees.bin")
        TreeRanker8737.writeTrained9702(TreeRanker8737.Trained9702(2_100, m, 42L), f)
        val r = TreeRanker8737.readTrained9702(f); val back = requireNotNull(r.model)
        assertEquals(listOf<Any>(2_100, 42L, m.rows, m.atMs, m.trees.size), listOf<Any>(r.rows, r.ms, back.rows, back.atMs, back.trees.size))
        for (x in xs) assertEquals(m.predict(x).toRawBits(), back.predict(x).toRawBits())
        TreeRanker8737.writeTrained9702(TreeRanker8737.Trained9702(7, null, 0L), f)
        assertNull("too few rows is an answer, not a failure", TreeRanker8737.readTrained9702(f).model)
        assertEquals(7, TreeRanker8737.readTrained9702(f).rows)
    }

    @Test fun aRowWithoutAFrozenTargetReadsTheHandedOverStop() {
        assertNull("the trading process never holds the lab's table", FieldManual7715.labStops9702)
        val stops = EdgeModel8537.LANES.associateWith { FieldManual7715.laneStopPct8392(it) }
        // past the stop and its cost, short of twice that: a loss the stop fills (a deeper one is a pulled pool and counts as printed)
        val net = -1.5 * (stops.getValue("SHITCOIN") + 3.0)
        val row = org.json.JSONObject().put("lane", "SHITCOIN").put("net", net).put("cost", 3)
        val own = EdgeModel8537.trainingTarget9043(row)
        FieldManual7715.labStops9702 = stops
        assertEquals(own.toRawBits(), EdgeModel8537.trainingTarget9043(row).toRawBits())
        FieldManual7715.labStops9702 = stops + ("SHITCOIN" to stops.getValue("SHITCOIN") + 7.0)
        assertNotEquals("another stop is another target", own, EdgeModel8537.trainingTarget9043(row), 1e-9)
    }
}
