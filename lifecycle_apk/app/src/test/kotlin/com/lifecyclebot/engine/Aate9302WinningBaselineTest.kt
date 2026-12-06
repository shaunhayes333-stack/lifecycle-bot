package com.lifecyclebot.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Normalized cases from retained successful positions protect return accounting; private identities/amounts stay in the private baseline. */
class Aate9302WinningBaselineTest {
    private fun positions(): List<JSONObject> {
        val input = javaClass.classLoader!!.getResourceAsStream("aate9302/winning_positions.json")
            ?: error("Missing successful-position regression corpus")
        val rows = input.bufferedReader().use { JSONObject(it.readText()) }.getJSONArray("positions")
        return (0 until rows.length()).map(rows::getJSONObject)
    }

    @Test fun retainedWinsKeepTheirNormalizedSignAndReturn() {
        val rows = positions()
        assertTrue(rows.isNotEmpty())
        assertEquals("distinct source positions retain distinct synthetic case IDs", rows.size, rows.map { it.getString("positionId") }.toSet().size)
        for (p in rows) {
            val id = p.getString("positionId")
            val cost = p.getDouble("fixtureEntryCostSol")
            val net = p.getDouble("fixtureRealizedNetSol")
            assertTrue(id, p.getBoolean("identityIsSynthetic"))
            assertTrue(id, cost > 0.0 && net > 0.0)
            val actual = RealizedReturn8163.percent(net, Double.NaN, cost, Double.NaN)!!
            assertEquals(id, p.getDouble("retainedReturnPct"), actual, 1e-8)
            assertTrue(id, id.startsWith("LIVE:${p.getString("mint")}:"))
            assertTrue(id, p.getLong("firstAdmissionAtMs") <= p.getLong("lastAdmissionAtMs"))
            assertTrue(id, p.getLong("lastAdmissionAtMs") <= p.getLong("filledAtMs"))
            assertTrue(id, p.getLong("filledAtMs") < p.getLong("finalizedAtMs"))
        }
    }

    @Test fun laterForwardLabelsDoNotOverwriteRealizedPositionReturns() {
        var compared = 0
        for (p in positions()) {
            val labels = p.getJSONArray("laterLabels")
            for (i in 0 until labels.length()) {
                val label = labels.getJSONObject(i)
                assertTrue(label.getLong("observedAtMs") > p.getLong("filledAtMs"))
                val actual = RealizedReturn8163.percent(p.getDouble("fixtureRealizedNetSol"),
                    p.getDouble("fixtureEntryCostSol"), Double.NaN, label.getDouble("labelNetPct"))!!
                assertEquals(p.getString("positionId"), p.getDouble("retainedReturnPct"), actual, 1e-8)
                compared++
            }
            val snapshots = p.getJSONArray("preFillSnapshots")
            for (i in 0 until snapshots.length()) {
                val s = snapshots.getJSONObject(i)
                assertEquals(p.getString("mint"), s.getString("mint"))
                assertEquals(p.getString("lane"), s.getString("lane"))
                assertTrue(s.getLong("atMs") <= p.getLong("filledAtMs"))
                assertFalse("the recovered earlier row is not a complete entry replay", s.getBoolean("entryProofInputsComplete"))
            }
        }
        assertTrue("exercise recovered labels, not an empty fixture", compared > 0)
    }

    @Test fun historicalWinningPercentagesCannotRepairMissingOrNegativeSolEvidence() {
        for (p in positions()) {
            val net = p.getDouble("fixtureRealizedNetSol")
            val cost = p.getDouble("fixtureEntryCostSol")
            val historicalPct = p.getDouble("retainedReturnPct")
            assertNull(RealizedReturn8163.percent(net, Double.NaN, 0.0, historicalPct))
            assertNull(RealizedReturn8163.percent(Double.NaN, cost, cost, historicalPct))
            assertEquals(-historicalPct, RealizedReturn8163.percent(-net, cost, cost, historicalPct)!!, 1e-8)
        }
    }
}
