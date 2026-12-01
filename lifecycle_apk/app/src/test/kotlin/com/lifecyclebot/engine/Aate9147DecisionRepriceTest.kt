package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainConfirm8950
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9147 — a decision-path coin's chain price is re-read inside the 5-second buy window. */
class Aate9147DecisionRepriceTest {
    @Test fun reread_inside_the_decision_window() {
        assertTrue(ChainConfirm8950.PRICE_GAP_MS_8986 < DecisionWindow9145.WINDOW_MS_9145)
        assertTrue(ChainConfirm8950.PRICE_GAP_MS_8986 >= 1_000L)
    }
}
