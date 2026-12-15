package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import org.junit.Assert.*
import org.junit.Test

class Aate9562GrossQualifiedKellyTest {
    @Test fun missingCurrentMintGrossCannotBorrowExposureFromUnrelatedLabels() {
        for (missing in listOf(Double.NaN, Double.POSITIVE_INFINITY, 0.0, -2.0)) {
            for (pooled in listOf(0.01, 0.20)) {
                assertEquals(0.0, LiveRiskPolicy7807.grossQualifiedKellyA29(missing) {
                    fail("unqualified mint read historical Kelly: $pooled")
                    pooled
                }, 0.0)
            }
        }
    }

    @Test fun currentMintEvidenceDoesNotInventOrIncreaseAHistoryShare() {
        assertEquals(0.20, LiveRiskPolicy7807.grossQualifiedKellyA29(22.0) { 0.20 }, 0.0)
        assertEquals(0.0, LiveRiskPolicy7807.grossQualifiedKellyA29(22.0) { Double.NaN }, 0.0)
        assertEquals(0.0, LiveRiskPolicy7807.grossQualifiedKellyA29(22.0) { -0.20 }, 0.0)
    }

    @Test fun productionInputAppliesSameMintGrossToBothPassedAndFallbackWeight() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveRiskPolicy7807.kt").readText()
        val runtime = src.substringAfter("fun runtimeInputs(").substringBefore("private fun edgeRecordFor8153(")
        val weight = runtime.substringAfter("edgeKellyFrac8057 = grossQualifiedKellyA29(gross8153) {")
            .substringBefore("compoundingCeilingSol8094 =")
        assertTrue(weight.contains("edgeKellyFracFromFdg8094"))
        assertTrue(weight.contains("edgeKellyFracFor8057"))
        assertTrue(runtime.contains("compoundingCeilingSol8094 = if (gross8153.isFinite() && gross8153 > 0.0)"))
        assertTrue(runtime.contains("setupExpectedGrossPct8153 = gross8153"))
    }
}
