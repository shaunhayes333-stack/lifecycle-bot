package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardLabelRecipe9043
import com.lifecyclebot.engine.truth.OrderedEdge9472
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9472OrderedEdgeTest {
    private val play = ForwardLabelRecipe9043.Play(20.0, listOf(25.0 to 0.5))
    private val r = ForwardLabelRecipe9043(1000L, play, play, play, true, true, 2000L, 0L, 5.0, 20.0, 0.5)
    private fun path() = OrderedEdge9472(1000, 91000, 1.0)
    private fun runPath(vararg prices: Double) = path().apply {
        prices.forEachIndexed { i, px -> observe(2000L + 1000 * i, px, r, true) }
    }

    @Test fun earlierTrailIsNotOverwrittenByCrash() {
        assertEquals(-23.0, r.edgeNet9043(-50.0, -50.0, 100.0, 3.0, -53.0), 0.0)
        val p = runPath(2.0, 2.0, 1.45, 1.40, 1.38, 0.50).state()
        assertEquals("TRAIL", p.getString("signal"))
        assertEquals(5000L, p.getLong("trigger"))
        assertEquals(7000L, p.getLong("delayedMark"))
        assertEquals(0.5, p.getDouble("delayedPx"), 0.0)
        assertTrue(OrderedEdge9472.conflict(p, true, true))
        assertTrue(OrderedEdge9472.conflict(p, false, true))
        assertFalse(p.has("fill"))
    }
    @Test fun stopFirstStaysStopped() {
        val p = runPath(0.75, 0.70, 2.0, 2.0, 1.40, 1.39).state()
        assertEquals("STOP", p.getString("signal"))
        assertEquals(2000L, p.getLong("trigger"))
        assertFalse(OrderedEdge9472.conflict(p, true, true))
    }
    @Test fun noInventedPairAcrossGapOrCacheRead() {
        val p = runPath(2.0, 2.0, 1.45)
        p.observe(4000, 1.40, r, true)
        p.observe(34001, 1.40, r, true)
        assertEquals("NONE", p.signal)
        p.observe(92000, 0.3, r, true)
        assertEquals("NONE", p.signal)
    }
    @Test fun secondHighSetsBoundAndBothBreachesMustCrossIt() {
        val p = runPath(3.0, 2.0, 1.6, 1.4)
        assertEquals("NONE", p.signal)
        p.observe(6000, 1.41, r, true)
        assertEquals("TRAIL", p.signal)
        assertEquals(1.5, p.state().getDouble("line"), 0.0)
        assertEquals(0L, p.state().getLong("delayedMark"))
    }
    @Test fun restorePreservesPairAndRefusesDifferentEntry() {
        val saved = JSONObject(runPath(2.0, 2.0, 1.45).state().toString())
        val p = OrderedEdge9472.restore(saved, 1000, 91000, 1.0)!!
        assertNull(OrderedEdge9472.restore(saved, 1000, 91000, 2.0))
        assertNull(OrderedEdge9472.restore(saved, 1000, 92000, 1.0))
        p.observe(5000, 1.4, r, true)
        assertEquals("TRAIL", p.signal)
        assertNull(OrderedEdge9472.restore(saved.put("v", 9), 1000, 91000, 1.0))
    }
    @Test fun missingOrderCannotCertifyConflictingStop() {
        assertTrue(OrderedEdge9472.conflict(null, true, true))
        assertFalse(OrderedEdge9472.conflict(null, true, false))
        val p = runPath(1.1, 1.1)
        p.observe(2500, 2.0, r, true)
        p.observe(4000, 0.7, r, true)
        assertTrue(OrderedEdge9472.conflict(p.state(), true, true))
    }
}
