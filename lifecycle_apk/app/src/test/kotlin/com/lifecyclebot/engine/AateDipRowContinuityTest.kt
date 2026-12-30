package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.DipHistory8535 as Dip
import org.junit.Assert.*
import org.junit.Test

class AateDipRowContinuityTest {
    @Test fun aReboundAgainstADatedDrawdownRetainsItsOriginalHigh() {
        val key = "dip-rebound"
        Dip.noteRow(key, 0.7, -30.0, -20.0, 100L, "feed")
        val ref = Dip.ref(key, 101L)!!
        val prints = listOf(0.7, 0.69, 0.72, 0.75)
        assertEquals(Dip.State.ROW_REFERENCE, Dip.stateOf(prints.maxOrNull(), prints.size, ref, 0.75))
        assertEquals(1.0, Dip.entryHigh(key, 0.75, 0.74, 101L, ref, 102L), 1e-10)
        assertEquals(1.5, Dip.entryHigh(key, 0.75, 1.5, 101L, ref, 102L), 1e-10)
        assertEquals(Dip.State.OBSERVED_HIGH, Dip.stateOf(0.95, 4, ref, 0.75))
        assertEquals(Dip.State.OBSERVED_HIGH, Dip.stateOf(0.75, 4, null, 0.75))
        // V5.0.9893 (R905): the dated row's drawdown is read on three points; the bounce witness still needs four.
        assertEquals(Dip.State.ROW_REFERENCE, Dip.stateOf(0.75, 3, ref, 0.75))
        assertEquals(Dip.State.OBSERVED_HIGH, Dip.stateOf(0.95, 1, null, 0.75))
        assertEquals(Dip.State.WAIT, Dip.stateOf(0.75, 3, null, 0.75))
        assertEquals(Dip.State.WAIT, Dip.stateOf(null, 4, ref.copy(venue = ""), 0.75))
    }

    @Test fun staleReplacedForeignOrUnqualifiedRowsCannotChangeTheDoor() {
        val key = "dip-stale"
        Dip.noteRow(key, 0.7, -30.0, -20.0, 300L, "feed")
        val ref = Dip.ref(key, 301L)!!
        assertNull(Dip.ref(key, 299L))
        assertNull(Dip.ref(key, 300L + 1_800_001L))
        assertEquals(0.75, Dip.entryHigh("other", 0.75, 0.74, 301L, ref, 302L), 0.0)
        assertEquals(0.75, Dip.entryHigh(key, 0.75, 0.74, 301L, null, 302L), 0.0)
        assertEquals(0.75, Dip.entryHigh(key, 0.75, 0.74, 301L, ref, 5_302L), 0.0)
        assertEquals(0.75, Dip.entryHigh(key, 0.75, 0.74, 299L, ref, 301L), 0.0)
        Dip.noteRow(key, 0.7, -90.0, -10.0, 299L, "late")
        assertSame(ref, Dip.ref(key, 302L))
        Dip.noteRow(key, 0.8, -10.0, -10.0, 303L, "feed")
        assertEquals(0.75, Dip.entryHigh(key, 0.75, 0.74, 301L, ref, 304L), 0.0)
    }
}
