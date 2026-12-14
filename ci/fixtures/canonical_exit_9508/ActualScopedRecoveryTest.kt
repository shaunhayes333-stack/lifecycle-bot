package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.Aate9508CanonicalExitProjectionTest
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.VerifiedEntryHandoff9508
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical

class ActualScopedRecoveryTest {
    private val mint = "fixture-mint"
    private val id = "reserved"
    @Before fun reset() {
        RecoveryProbe.reset(); Canonical.rows = emptyList(); Canonical.getHook = null
        Canonical.promotionHook9508 = null; Canonical.promoteResult = Canonical.MutateResult.APPLIED
        PipelineHealthCollector.committedHook = null
    }
    @After fun clearHook() { Canonical.promotionHook9508 = null; Canonical.getHook = null }
    private fun row(positionId: String = id, lifecycle: Canonical.Lifecycle = Canonical.Lifecycle.OPEN) =
        Aate9508CanonicalExitProjectionTest().row(id = positionId, lifecycle = lifecycle)
    private fun receipt(expected: String) = VerifiedEntryHandoff9508.Receipt(mint, false, "attempt-A", 11L, expected)
    private fun run(h: CurrentRecoveryMirrorHarness, r: VerifiedEntryHandoff9508.Receipt? = receipt(id)) =
        h.mirrorBuyFill(mint = mint, actualQtyRaw = BigInteger.valueOf(1_000_000_000L), actualCostSol = .05,
            actualFeesSol = .001, tokenDecimals = 6, paperMode = false, actualEntryPriceUsd = .002,
            actualEntryPriceSource = "EXACT_FILL", recoveryLane = "EXPRESS", recoverySymbol = "FIXTURE",
            candidateVersion7863 = 11L, committedReceipt9508 = r)
    private fun closeDuringPromotion() {
        val open = row(); Canonical.rows = listOf(open)
        Canonical.promotionHook9508 = { requested ->
            RecoveryProbe.promoted.add(requested)
            Canonical.rows = listOf(open.copy(lifecycle = Canonical.Lifecycle.CLOSED, remainingQtyRaw = BigInteger.ZERO))
            Canonical.MutateResult.LIFECYCLE_FORBIDDEN
        }
    }

    @Test fun exactRowClosingAfterMirrorPrecheckCannotFreshOpenFromOldProof() {
        closeDuringPromotion()
        val receipt = receipt(id)
        assertFalse(run(CurrentRecoveryMirrorHarness(), receipt))
        assertEquals(listOf(id), RecoveryProbe.promoted)
        assertTrue(RecoveryProbe.opened.isEmpty()); assertTrue(receipt.positionId.isBlank())
        assertEquals(Canonical.Lifecycle.CLOSED, Canonical.rows.single().lifecycle)
    }

    @Test fun fullFrozen9507NegativeControlReopensAfterThatExactCloseInterleaving() {
        closeDuringPromotion()
        val old = LegacyFullRecoveryMirrorHarness()
        assertTrue(old.mirrorBuyFill(mint = mint, actualQtyRaw = BigInteger.valueOf(1_000_000_000L),
            actualCostSol = .05, actualFeesSol = .001, tokenDecimals = 6, paperMode = false,
            actualEntryPriceUsd = .002, actualEntryPriceSource = "EXACT_FILL", recoveryLane = "EXPRESS",
            recoverySymbol = "FIXTURE", candidateVersion7863 = 11L))
        assertEquals(listOf(id), RecoveryProbe.promoted)
        assertEquals(1, RecoveryProbe.opened.size)
    }

    @Test fun missingReservationCanStillRecoverFreshWhenCanonicalAuthorityAllowsIt() {
        Canonical.promotionHook9508 = { RecoveryProbe.promoted.add(it); Canonical.MutateResult.UNKNOWN_POSITION }
        val receipt = receipt("")
        assertTrue(run(CurrentRecoveryMirrorHarness(), receipt))
        assertEquals(listOf(""), RecoveryProbe.promoted)
        assertEquals(RecoveryProbe.opened.single(), receipt.positionId)
    }

    @Test fun scopedRecoveryNeverPromotesForeignPendingReservation() {
        Canonical.rows = listOf(row("foreign-pending", Canonical.Lifecycle.PENDING_ENTRY))
        Canonical.promotionHook9508 = {
            RecoveryProbe.promoted.add(it)
            if (it == "foreign-pending") Canonical.MutateResult.APPLIED else Canonical.MutateResult.UNKNOWN_POSITION
        }
        // Real openPosition's same-mode/mint pending-owner guard returns DUPLICATE.
        RecoveryProbe.openResult = Canonical.MutateResult.DUPLICATE
        val receipt = receipt("")
        assertFalse(run(CurrentRecoveryMirrorHarness(), receipt))
        assertEquals(listOf(""), RecoveryProbe.promoted); assertTrue(receipt.positionId.isBlank())
    }

    @Test fun exactQuarantineRecoveryKeepsItsIdAndIgnoresLaterForeignQuarantine() {
        Canonical.rows = listOf(row(lifecycle = Canonical.Lifecycle.QUARANTINED)
            .copy(quarantineReason = "PENDING_ENTRY_TTL_CANCELLED_6461"),
            row("foreign-quarantine", Canonical.Lifecycle.QUARANTINED)
                .copy(quarantineReason = "PENDING_ENTRY_TTL_CANCELLED_6461", lastMutationMs = 999_999L))
        Canonical.promotionHook9508 = { Canonical.MutateResult.LIFECYCLE_FORBIDDEN }
        val receipt = receipt(id)
        assertTrue(run(CurrentRecoveryMirrorHarness(), receipt))
        assertEquals(listOf(id), RecoveryProbe.quarantines); assertEquals(id, receipt.positionId)
        assertTrue(RecoveryProbe.opened.isEmpty())
    }

    @Test fun legacyCallerKeepsItsExistingUnscopedPendingRecovery() {
        Canonical.rows = listOf(row("legacy-pending", Canonical.Lifecycle.PENDING_ENTRY))
        Canonical.promotionHook9508 = {
            RecoveryProbe.promoted.add(it)
            if (it == "legacy-pending") Canonical.MutateResult.APPLIED else Canonical.MutateResult.UNKNOWN_POSITION
        }
        assertTrue(run(CurrentRecoveryMirrorHarness(), null))
        assertEquals(listOf(id, "legacy-pending"), RecoveryProbe.promoted)
        assertTrue(RecoveryProbe.opened.isEmpty())
    }
}
