package com.lifecyclebot.engine

import com.lifecyclebot.engine.TokenMetricStageRouter.Stage
import com.lifecyclebot.engine.truth.TapeStage8316
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** V5.0.9727 — a coin whose trades are on the tape is read from them while its stored price rows are too few. */
class Aate9727TapeShapeTest {
    private val now = 1_800_000_000_000L
    private fun tape(gapMs: Long, vararg px: Double) = px.mapIndexed { i, p ->
        TradeTape8100.Print8128(now - (px.size - 1 - i) * gapMs, p, 0.2, true) }
    private fun stage(prints: List<TradeTape8100.Print8128>, ageMin: Double): Stage? =
        TapeStage8316.shape9727(prints, now, FlatChart8027.FLAT_WINDOW_MS)?.let {
            TokenMetricStageRouter.chartStage8473(it.prints, true, ageMin, it.vsPeak, it.runupPct, it.ddPct, 62.0, 38.0, 2.0, 9_000.0) }

    @Test fun `an early breakout and a tight base are named from the coin's own trades`() {
        assertEquals(Stage.CONTROLLED_MARKUP, stage(tape(20_000L, 1.0, 1.01, 1.05, 1.12, 1.2, 1.27, 1.3), 8.0))
        assertEquals(Stage.BASE_START, stage(tape(20_000L, 1.0, 1.02, 1.01, 1.03, 1.0, 1.04, 1.05), 40.0))
    }

    @Test fun `too little tape, a coin past its move and one odd print name nothing`() {
        assertNull("five trades", TapeStage8316.shape9727(tape(20_000L, 1.0, 1.1, 1.2, 1.25, 1.3), now, FlatChart8027.FLAT_WINDOW_MS))
        assertNull("one burst", TapeStage8316.shape9727(tape(2_000L, 1.0, 1.01, 1.05, 1.12, 1.2, 1.27, 1.3), now, FlatChart8027.FLAT_WINDOW_MS))
        assertNull("+130 % is a chase, not an early breakout", stage(tape(20_000L, 1.0, 1.0, 1.3, 1.6, 1.9, 2.2, 2.3), 8.0))
        assertNull("off its high", stage(tape(20_000L, 1.0, 1.0, 1.4, 1.5, 1.5, 1.2, 1.1), 40.0))
        val odd = TapeStage8316.shape9727(tape(20_000L, 1.0, 1.0, 1.02, 9.0, 1.01, 1.02, 1.03), now, FlatChart8027.FLAT_WINDOW_MS)!!
        assertEquals("one print at nine times the price is not the high", 0.0, odd.ddPct, 1e-9)
    }

    @Test fun `the shape does not depend on the unit the tape is priced in`() {
        val a = TapeStage8316.shape9727(tape(20_000L, 1.0, 1.1, 1.3, 1.2, 1.25, 1.28), now, FlatChart8027.FLAT_WINDOW_MS)!!
        val b = TapeStage8316.shape9727(tape(20_000L, 1e-8, 1.1e-8, 1.3e-8, 1.2e-8, 1.25e-8, 1.28e-8), now, FlatChart8027.FLAT_WINDOW_MS)!!
        assertEquals(a.runupPct, b.runupPct, 1e-6); assertEquals(a.vsPeak, b.vsPeak, 1e-9)
    }
}
