package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.FirstSight8026
import com.lifecyclebot.engine.truth.AccountingCorrection9865
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class FirstSightCorrectionIntegrationTest {
    @Suppress("UNCHECKED_CAST")
    private fun granted(): ConcurrentHashMap<String, Long> =
        FirstSight8026::class.java.getDeclaredField("granted").let {
            it.isAccessible = true
            it.get(FirstSight8026) as ConcurrentHashMap<String, Long>
        }

    private fun recordAndLoss(): String = FirstSight8026.statusLine().substringAfter("record=").substringBefore(" caps[")

    @Test fun correctionIsNotTrainingEvidenceButReleasesClosedProbe() {
        val before = recordAndLoss()
        for ((index, pair) in listOf(
            "JOURNAL_REBUILT_FROM_CANONICAL_8585" to "normal-id",
            "STOP" to "REBUILT7360:receipt",
            "CLOSED_BALANCE_ZERO_UNATTRIBUTED" to "normal-id"
        ).withIndex()) {
            val (reason, id) = pair
            val mint = "correction-host-$index"
            granted()[mint] = 1L
            try {
                FirstSight8026.onClose8026(CanonicalFinalizedTradeBus6464.Envelope(
                    true, "live", mint, -100.0, -1.0, reason, id))
                assertEquals(before, recordAndLoss())
                assertFalse(granted().containsKey(mint))
            } finally { granted().remove(mint) }
        }
    }

    @Test fun actualProtectiveExitIsNotClassifiedAsCorrection() {
        assertFalse(AccountingCorrection9865.isCorrection("PROTECTIVE_EXIT_STOP_LOSS", "CHAIN_SELL_8422|mint|signature"))
        assertFalse(AccountingCorrection9865.isCorrection("PROFIT_LOCK_GREEN_FLOOR", "CHAIN_SELL_8422|mint|signature"))
        assertTrue(AccountingCorrection9865.isCorrection("STOP", "PAPER6619:ORPHAN_REFUND:lot"))
    }
}
