package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FrozenEdgeTarget9043
import com.lifecyclebot.engine.truth.PathGrade9613
import com.lifecyclebot.engine.truth.PocketSignal9613
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9613 (R180): a path-aware uncapped grade beside the frozen endpoint receipt, and one clean pocket signal for the FDG. */
class Aate9613PocketSignalAndGradeTest {
    private val off = "So11Pocket9613OffPumpMintAAAAAAAAAAAAAAAAAA"

    @Test fun aRunnerThatEndsLowIsStillARunnerInThePathGrade() {
        // ran +300 %, ended +5 %, low -10 %: the frozen endpoint receipt calls it a +2 % coin.
        val g = PathGrade9613.grade9613(300.0, -10.0, 5.0, 2.9)!!
        assertEquals(0.5 * 50.0 + 0.5 * 5.0 - 2.9, g.pessimistic, 1e-9)
        assertEquals(0.5 * 50.0 + 0.5 * 5.0 - 2.9, g.optimistic, 1e-9)
        assertFalse(g.stopHit)
    }

    @Test fun aWinIsNotCappedAtFourHundred() {
        val frozen = FrozenEdgeTarget9043.compute(900.0, 8.0, 2.9)
        assertEquals(400.0, frozen, 1e-9)
        val g = PathGrade9613.grade9613(1100.0, -5.0, 900.0, 2.9)!!
        assertTrue("path grade carries the run", g.pessimistic > 400.0)
    }

    @Test fun theStopFirstOrderIsTheConservativeBound() {
        val g = PathGrade9613.grade9613(200.0, -20.0, 30.0, 2.9)!!
        assertTrue(g.stopHit)
        assertEquals(-15.0 - 2.9, g.pessimistic, 1e-9)
        assertTrue(g.optimistic > g.pessimistic)
    }

    @Test fun unreadInputsGradeNothing() {
        assertNull(PathGrade9613.grade9613(Double.NaN, -5.0, 1.0, 2.9))
        assertNull(PathGrade9613.grade9613(10.0, -5.0, 1.0, Double.NaN))
    }

    @Test fun theSignalNamesThePocketAndItsTiming() {
        val ok = PocketSignal9613.read9613(off, 18_000.0, 24_000.0, null, null, null, priceFresh = true, factsRead = true)
        assertEquals(PocketSignal9613.OFF_PUMP_POCKET, ok.pocket)
        assertTrue(ok.ready)
        assertEquals(PocketSignal9613.TIMING_OK, ok.timing)
        assertTrue(ok.fdgLine9613().contains("ready=true"))
        val late = PocketSignal9613.read9613(off, 18_000.0, 24_000.0, "CHART_NOT_GREEN_9607_RED", null, null, true, true)
        assertEquals(PocketSignal9613.OFF_PUMP_POCKET, late.pocket)
        assertFalse(late.ready)
        assertTrue(late.fdgLine9613().contains("chart:CHART_NOT_GREEN_9607_RED"))
    }

    @Test fun nothingOutsideThePocketIsAffected() {
        val pump = PocketSignal9613.read9613("AbcPocket9613pump", 18_000.0, 24_000.0, null, null, null, true, true)
        assertNull(pump.pocket); assertFalse(pump.ready)
        assertNotNull(PocketSignal9613.read9613(off, 9_000.0, 24_000.0, null, null, null, true, true).timing)
        assertNull(PocketSignal9613.read9613(off, 9_000.0, 24_000.0, null, null, null, true, true).pocket)
        assertFalse(PocketSignal9613.read9613(off, 18_000.0, 24_000.0, null, null, null, priceFresh = false, factsRead = true).ready)
        assertFalse(PocketSignal9613.read9613(off, 18_000.0, 24_000.0, null, null, null, priceFresh = true, factsRead = false).ready)
    }

    @Test fun aRunMeasuredFromAStaleDecisionPriceIsListedNotCounted() {
        assertTrue("window never came back to the decision price", PathGrade9613.isStaleReference9613(2814.0, 3863.0))
        assertTrue("decision cap unread", PathGrade9613.isStaleReference9613(-3.0, 0.0))
        assertTrue(PathGrade9613.isStaleReference9613(Double.NaN, 3863.0))
        assertFalse(PathGrade9613.isStaleReference9613(-3.0, 3863.0))
        assertFalse(PathGrade9613.isStaleReference9613(0.0, 3863.0))
    }
}
