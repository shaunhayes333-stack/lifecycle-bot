package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EvidenceShadow8344
import com.lifecyclebot.engine.truth.LearningEpoch8164
import com.lifecyclebot.engine.truth.ShadowPersist8355
import org.junit.Assert.*
import org.junit.Test

class Aate9327EvidenceShadowProofMaximumTest {
    private fun since() = maxOf(100L, LearningEpoch8164.epochMs8164())
    private fun row(net: Double, close: Long = since() + 10L, open: Long = since(),
                    contract: Double = ShadowPersist8355.TRADE_CONTRACT_8394.toDouble()) =
        doubleArrayOf(close.toDouble(), net, 0.0, contract, open.toDouble())

    @Test fun legacyTwoFieldExtremeCannotExplainTheCurrentProof() {
        val s = since()
        val result = EvidenceShadow8344.maxClose9326(listOf(doubleArrayOf((s + 20L).toDouble(), 9e12), row(25.0)), s)
        assertEquals(25.0, result!!.first, 0.0)
        assertEquals(s + 10L, result.second)
    }

    @Test fun differentContractAndEntryBeforeWindowAreExcludedDespiteRecentClose() {
        val s = since()
        val rows = listOf(row(90_000_000.0, contract = -1.0), row(80_000_000.0, open = s - 1L), row(15.0))
        assertEquals(15.0, EvidenceShadow8344.maxClose9326(rows, s)!!.first, 0.0)
    }

    @Test fun missingOrNonfiniteOpeningProofCannotBeUsedForTheMaximum() {
        val s = since()
        val malformed = listOf(doubleArrayOf(s.toDouble(), 1e9, 0.0, ShadowPersist8355.TRADE_CONTRACT_8394.toDouble()),
            row(2e9).also { it[4] = Double.NaN }, row(3e9).also { it[4] = Double.POSITIVE_INFINITY })
        assertNull(EvidenceShadow8344.maxClose9326(malformed, s))
    }

    @Test fun aValidEligibleLargeWinnerIsReadWholeWithoutACap() {
        val s = since()
        val result = EvidenceShadow8344.maxClose9326(listOf(row(88_000_000.0), row(999.0)), s)
        assertEquals(88_000_000.0, result!!.first, 0.0)
    }

    @Test fun noEligibleCloseStaysUnavailableAndDoesNotBecomeZeroReturn() {
        val s = since()
        assertNull(EvidenceShadow8344.maxClose9326(listOf(row(Double.NaN), row(99.0, close = s - 1L), row(50.0, contract = -1.0)), s))
        assertNull(EvidenceShadow8344.maxClose9326(emptyList(), s))
    }

    @Test fun anEligibleNegativeMaximumIsStillARealObservedLoss() {
        val s = since()
        assertEquals(-2.0, EvidenceShadow8344.maxClose9326(listOf(row(-5.0), row(-2.0)), s)!!.first, 0.0)
    }
}
