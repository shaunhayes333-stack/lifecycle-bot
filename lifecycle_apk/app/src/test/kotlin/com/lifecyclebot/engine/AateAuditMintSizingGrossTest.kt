package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AateAuditMintSizingGrossTest {
    @Test fun exactAdmissionIsKeptAndIndependentForecastIsQuotedAtTheIntendedSize() {
        val pick = LiveRiskPolicy7807::mintGrossForSizing9550
        assertEquals(11.0, pick(11.0, 0.03, 0.05, { error("must not reprice admission") }, { _, _ -> error("must not reprice admission") }), 0.0)
        assertEquals(4.3, pick(null, 0.03, 0.05, { size ->
            assertEquals(0.05, size, 0.0)
            4.5
        }, { size, cost -> assertEquals(0.05, size, 0.0); assertEquals(4.5, cost, 0.0); 4.3 }), 0.0)
        assertEquals(24.0, pick(null, 0.09, 0.05, { size ->
            assertEquals(0.09, size, 0.0)
            4.5
        }, { _, _ -> 24.0 }), 0.0)
    }

    @Test fun missingMintMoveOrCostIsNotAnInferredReturn() {
        val pick = LiveRiskPolicy7807::mintGrossForSizing9550
        assertTrue(pick(null, 0.03, 0.05, { 4.0 }, { _, _ -> Double.NaN }).isNaN())
        assertTrue(pick(null, 0.03, 0.05, { Double.NaN }, { _, _ -> error("unknown cost") }).isNaN())
        assertTrue(pick(null, 0.0, Double.NaN, { error("no ticket") }, { _, _ -> error("no ticket") }).isNaN())
    }
}
