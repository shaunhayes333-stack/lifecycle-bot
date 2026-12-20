package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9643PaperPartialJournalBasisTest {
    private val noahSoldBasis = 0.09445333392000001
    private val noahNetPnl = 0.15415342113394692
    private val noahRecordedPct = 163.2059
    private val noahRemainingBasis = 0.012879999999999996

    @Test fun capturedNoahPartialUsesTheCanonicalSoldSliceAfterThePositionShrinks() {
        val exact = LearningPnlSanitizer.inspectPct(
            pnlPct = noahRecordedPct,
            context = "AATE9643_NOAH_EXACT_SLICE",
            sol = noahSoldBasis,
            pnlSol = noahNetPnl,
            emit = false,
        )
        assertTrue(exact.toString(), exact.ok)
        assertEquals(noahRecordedPct, exact.pnlPct, 0.0)

        val substitutedRemainder = LearningPnlSanitizer.inspectPct(
            pnlPct = noahRecordedPct,
            context = "AATE9643_NOAH_SHRUNK_REMAINDER",
            sol = noahRemainingBasis,
            pnlSol = noahNetPnl,
            emit = false,
        )
        assertFalse(substitutedRemainder.ok)
        assertEquals("PNL_PCT_SOL_BASIS_MISMATCH", substitutedRemainder.reason)
    }

    @Test fun journalResolutionPrefersTheCanonicalSoldSliceOverTheShrunkHostRemainder() {
        val row = Trade(
            side = "PARTIAL_SELL", mode = "paper", sol = 0.24860675505394693,
            price = 1.0, ts = 1L, pnlSol = noahNetPnl, pnlPct = noahRecordedPct,
            soldCostBasisSol = noahSoldBasis,
        )
        assertTrue(JournalEntryCostBasis9643.carriesExactSlice(row))
        assertEquals(noahSoldBasis, JournalEntryCostBasis9643.resolve(row, noahRemainingBasis), 0.0)

        val explicit = row.copy(entryCostSol = 0.08)
        assertEquals(0.08, JournalEntryCostBasis9643.resolve(explicit, noahRemainingBasis), 0.0)
        assertFalse(JournalEntryCostBasis9643.carriesExactSlice(row.copy(soldCostBasisSol = 0.0)))
    }
}
