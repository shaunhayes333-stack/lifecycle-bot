package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicScorecard9037 as Scorecard
import com.lifecyclebot.engine.truth.EconomicScorecard9037.Row9037
import org.junit.Assert.*
import org.junit.Test

/** Full outcome populations, current owner return bands and explicitly unavailable amounts. */
class Aate9325OutcomeDistributionTest {
    private fun row(sol: Double, pct: Double, mfe: Double = Double.NaN, proof: String = "LIVE_FINALIZED") =
        Row9037(1L, sol, pct, mfe, proof)

    @Test fun every_boundary_has_one_lower_inclusive_band() {
        val values = listOf(-0.01, 0.0, 24.999, 25.0, 49.999, 50.0, 99.999, 100.0, 199.999,
            200.0, 499.999, 500.0, 999.999, 1000.0, 50_000.0)
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7), values.map(Scorecard::band9037))
    }

    @Test fun nonfinite_returns_are_unknown_and_never_losses_or_runners() {
        val c = Scorecard.card9037(listOf(row(0.01, Double.NaN, 50.0), row(-0.02, Double.POSITIVE_INFINITY, 100.0),
            row(0.03, Double.NEGATIVE_INFINITY, 200.0)))
        assertEquals(3, c.n); assertEquals(3, c.bands[8]); assertEquals(0, c.bands[0])
        assertEquals(0, c.observedReturnN9325); assertTrue(c.meanPct.isNaN())
        assertEquals(0, c.runs20); assertTrue(c.medianShareOfRun.isNaN())
        assertEquals(0.02, c.netSol, 1e-12)
    }

    @Test fun an_unavailable_return_does_not_erase_known_money_or_inflate_the_mean_denominator() {
        val c = Scorecard.card9037(listOf(row(0.01, 25.0), row(0.02, Double.NaN)))
        assertEquals(2, c.n); assertEquals(1, c.observedReturnN9325)
        assertEquals(25.0, c.meanPct, 0.0); assertEquals(0.03, c.netSol, 1e-12)
        assertEquals(0.015, c.expectancySol, 1e-12)
        assertEquals(1, c.bands[2]); assertEquals(1, c.bands[8])
        val text = Scorecard.cardLine9037("all", c)
        assertTrue(text, text.contains("per observed return (n=1, unknownSol=0)"))
        assertTrue(text, text.contains("unknown:1"))
    }

    @Test fun missing_money_is_not_a_zero_profit_or_a_known_total() {
        val c = Scorecard.card9037(listOf(row(0.02, 30.0), row(Double.NaN, 100.0)))
        assertEquals(2, c.n); assertEquals(2, c.observedReturnN9325)
        assertEquals(1, c.unknownSolN9325); assertTrue(c.netSol.isNaN())
        assertTrue(c.finalizedNetSol9040.isNaN()); assertTrue(c.expectancySol.isNaN()); assertTrue(c.profitFactor.isNaN())
        val text = Scorecard.cardLine9037("all", c)
        assertTrue(text, text.contains("net=UNAVAILABLE SOL"))
        assertTrue(text, text.contains("expectancy=UNAVAILABLE SOL"))
    }

    @Test fun unproved_missing_money_does_not_erase_separately_known_finalized_money() {
        val c = Scorecard.card9037(listOf(row(0.02, 30.0), row(Double.NaN, 100.0, proof = "UNVERIFIED")))
        assertEquals(1, c.finalized); assertEquals(0.02, c.finalizedNetSol9040, 1e-12)
        assertTrue(c.netSol.isNaN())
    }

    @Test fun every_row_remains_in_one_band_including_losses_flats_and_large_winners() {
        val values = listOf(-100.0, -1.0, 0.0, 25.0, 50.0, 100.0, 200.0, 500.0, 1_000.0, 20_000.0, Double.NaN)
        val c = Scorecard.card9037(values.map { row(0.01, it) })
        assertEquals(values.size, c.n); assertEquals(c.n, c.bands.sum())
        assertEquals(2, c.bands[7]); assertEquals(2, c.bands[0]); assertEquals(1, c.bands[8])
        assertEquals(values.filter { it.isFinite() }.average(), c.meanPct, 1e-9)
    }

    @Test fun a_zero_return_is_a_measured_flat_and_not_missing() {
        val c = Scorecard.card9037(listOf(row(0.0, 0.0)))
        assertEquals(1, c.observedReturnN9325); assertEquals(1, c.bands[1]); assertEquals(0, c.bands[8])
        assertEquals(0.0, c.meanPct, 0.0); assertEquals(0.0, c.netSol, 0.0)
    }
}
