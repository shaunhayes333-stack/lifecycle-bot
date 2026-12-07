package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicScorecard9037 as Scorecard
import org.junit.Assert.*
import org.junit.Test

class Aate9320EconomicSourceAvailabilityTest {
    private val open = Scorecard.Open9040("2030-01-01", 1.0, 0.0, 1000L)

    @Test fun unknown_external_flow_is_not_zero_trading_growth() {
        assertTrue(Scorecard.tradingGrowthPct9037(1.0, 1.1, Double.NaN).isNaN())
        assertTrue(Scorecard.tradingGrowthPct9037(1.0, 1.1, Double.POSITIVE_INFINITY).isNaN())
        assertEquals(10.0, Scorecard.tradingGrowthPct9037(1.0, 1.1, 0.0), 1e-9)
    }

    @Test fun unavailable_realised_unrealised_or_flow_sources_cannot_reconcile_as_zero() {
        val cases = listOf(
            Scorecard.observedSplit9320(open, 1.0, null, 0.0, 0.0),
            Scorecard.observedSplit9320(open, 1.0, 0.0, null, 0.0),
            Scorecard.observedSplit9320(open, 1.0, 0.0, 0.0, null),
        )
        for (split in cases) {
            assertFalse(Scorecard.reconciled9040(split, 1.0))
            assertFalse(Scorecard.splitLine9040(split, 1.0).contains("(reconciled)"))
        }
    }

    @Test fun an_observed_zero_balance_change_still_reconciles() {
        val split = Scorecard.observedSplit9320(open, 1.0, 0.0, 0.0, 0.0)
        assertEquals(0.0, split.unreconciledSol, 0.0)
        assertTrue(Scorecard.reconciled9040(split, 1.0))
    }

    @Test fun unknown_opening_unrealised_value_survives_persistence_without_a_zero_plug() {
        val decoded = Scorecard.decodeOpen9040("2030-01-01,1.0,NaN,1000")!!
        assertTrue(decoded.unrealisedSol.isNaN())
        val split = Scorecard.observedSplit9320(decoded, 1.0, 0.0, 0.0, 0.0)
        assertFalse(Scorecard.reconciled9040(split, 1.0))
        assertNull(Scorecard.decodeOpen9040("2030-01-01,1.0,Infinity,1000"))
    }

    @Test fun actual_observed_money_still_reconciles_without_changing_tolerance() {
        val split = Scorecard.observedSplit9320(open, 1.12, 0.10, 0.02, 0.0)
        assertTrue(Scorecard.reconciled9040(split, 1.0))
        assertEquals(0.12, split.tradingSol, 1e-9)
        val unexplained = Scorecard.observedSplit9320(open, 1.1328, -0.0303, 0.0, 0.0)
        assertEquals(0.1631, unexplained.unreconciledSol, 1e-9)
        assertFalse(Scorecard.reconciled9040(unexplained, 1.0))
    }
}
