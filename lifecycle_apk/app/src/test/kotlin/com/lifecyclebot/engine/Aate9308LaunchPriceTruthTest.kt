package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchPriceTruth9308
import org.junit.Assert.*
import org.junit.Test

class Aate9308LaunchPriceTruthTest {
    @Test fun absentPriceCannotManufactureAnAtPeakVote() {
        for (current in listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val ratio = LaunchPriceTruth9308.peakRatio(current, 12.0)
            assertNull(ratio)
            val legacyField = ratio ?: Double.NaN
            assertFalse(legacyField >= 0.88)
            assertFalse(legacyField >= 0.90)
            assertFalse(legacyField.isFinite() && legacyField > 0.0)
        }
    }

    @Test fun absentPeakIsUnknownAndFiniteObservedRatiosRemainUnchanged() {
        for (peak in listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(LaunchPriceTruth9308.peakRatio(12.0, peak))
        }
        assertEquals(1.0, LaunchPriceTruth9308.peakRatio(12.0, 12.0)!!, 0.0)
        assertEquals(0.7, LaunchPriceTruth9308.peakRatio(8.4, 12.0)!!, 1e-12)
    }

    @Test fun largeGainsAreNotClampedToAProfitCeiling() {
        // Entry is deliberately irrelevant: this field is current / observed peak, not realized return.
        assertEquals(1.0, LaunchPriceTruth9308.peakRatio(7.0, 7.0)!!, 0.0)
        assertEquals(1.0, LaunchPriceTruth9308.peakRatio(12.0, 12.0)!!, 0.0)
        assertEquals(0.75, LaunchPriceTruth9308.peakRatio(9.0, 12.0)!!, 0.0)
    }

    @Test fun unobservedChangeIsNotReportedAsZeroOrUsedAsFadeEvidence() {
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertNull(LaunchPriceTruth9308.finiteChange(value))
            assertFalse(LaunchPriceTruth9308.acuteCascade(value))
            assertFalse(LaunchPriceTruth9308.pumpedThenReversed(value, -10.0))
            assertFalse(LaunchPriceTruth9308.pumpedThenReversed(100.0, value))
        }
        assertEquals(0.0, LaunchPriceTruth9308.finiteChange(0.0)!!, 0.0)
        assertFalse(LaunchPriceTruth9308.acuteCascade(null))
        assertFalse(LaunchPriceTruth9308.pumpedThenReversed(null, -10.0))
    }

    @Test fun witnessedFadeThresholdsArePreserved() {
        assertFalse(LaunchPriceTruth9308.acuteCascade(-17.999))
        assertTrue(LaunchPriceTruth9308.acuteCascade(-18.0))
        assertTrue(LaunchPriceTruth9308.pumpedThenReversed(80.0, -8.0))
        assertFalse(LaunchPriceTruth9308.pumpedThenReversed(79.99, -8.0))
        assertFalse(LaunchPriceTruth9308.pumpedThenReversed(80.0, -7.99))
    }
}
