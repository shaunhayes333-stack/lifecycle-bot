package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.LiveExitCoverageGuard7701 as Coverage
import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

/** Reconciliation proof selection; no wallet RPC, adoption or transaction submission. */
class Aate9466InventoryCoverageEvidenceTest {
    private val owner = "coverage-owner-9466"
    private val mint = "synthetic-coverage-mint-9466"
    private val now = 1_000_000L
    private fun amount(raw: Long, decimals: Int = 6) = CanonicalTokenAmount(BigInteger.valueOf(raw), decimals)
    private fun evidence(age: Long = 100L, complete: Boolean = true, wallet: String = owner) =
        WalletAccountCache.Evidence(mapOf(mint to amount(100)), now - age, complete, wallet)

    @Test fun completenessTravelsWithTheSameOwnerBoundObservation() {
        val complete = evidence(complete = true)
        val partial = evidence(complete = false)
        assertSame(complete, Coverage.currentWalletEvidence9466(owner, complete, now))
        assertSame(partial, Coverage.currentWalletEvidence9466(owner, partial, now))
        assertTrue(Coverage.currentWalletEvidence9466(owner, complete, now)!!.complete)
        assertFalse(Coverage.currentWalletEvidence9466(owner, partial, now)!!.complete)
    }

    @Test fun wrongWalletAndBlankOwnerCannotProveAbsence() {
        assertNull(Coverage.currentWalletEvidence9466(owner, evidence(wallet = "different-owner"), now))
        assertNull(Coverage.currentWalletEvidence9466("", evidence(wallet = ""), now))
        assertNull(Coverage.currentWalletEvidence9466(owner, null, now))
    }

    @Test fun staleFutureAndMissingReadClocksCannotReplaceCurrentProof() {
        assertNotNull(Coverage.currentWalletEvidence9466(owner, evidence(age = 0), now))
        assertNotNull(Coverage.currentWalletEvidence9466(owner, evidence(age = 4_999), now))
        assertNull(Coverage.currentWalletEvidence9466(owner, evidence(age = 5_000), now))
        assertNull(Coverage.currentWalletEvidence9466(owner, evidence(age = -1), now))
        assertNull(Coverage.currentWalletEvidence9466(owner, evidence().copy(observedAtMs = 0), now))
    }

    @Test fun completeCurrentRawOutranksLargerHistoricalTrackerQuantity() {
        val q = Coverage.quantity9466("2000", 0.002, amount(1000), true)
        assertEquals(BigInteger.valueOf(1000), q.raw)
        assertFalse(q.unverifiedUi)
        assertEquals("COMPLETE_WALLET_RAW", q.source)
    }

    @Test fun completeZeroAndAbsenceAreNotResurrectedByUiMetadata() {
        val zero = Coverage.quantity9466("2000", 0.002, amount(0), true)
        val absent = Coverage.quantity9466("2000", 0.002, null, true)
        assertEquals(BigInteger.ZERO, zero.raw)
        assertEquals(BigInteger.ZERO, absent.raw)
        assertFalse(zero.unverifiedUi)
        assertFalse(absent.unverifiedUi)
        assertEquals("COMPLETE_WALLET_ABSENT", absent.source)
    }

    @Test fun partialZeroOrAbsenceNeverProvesWholeWalletZero() {
        for (lowerBound in listOf(null, amount(0))) {
            val q = Coverage.quantity9466("2000", 0.002, lowerBound, false)
            assertEquals(BigInteger.valueOf(2000), q.raw)
            assertFalse(q.unverifiedUi)
        }
    }

    @Test fun partialPositiveReadRetainsTheLargerKnownLiability() {
        assertEquals(BigInteger.valueOf(2000), Coverage.quantity9466("2000", 0.002, amount(1000), false).raw)
        assertEquals(BigInteger.valueOf(3000), Coverage.quantity9466("2000", 0.002, amount(3000), false).raw)
    }

    @Test fun existingOneAtomToleranceCannotBeReversedByDisplayUi() {
        val q = Coverage.quantity9466("1", 0.000001, null, false)
        assertEquals(BigInteger.ONE, q.raw)
        assertFalse(q.unverifiedUi)
        // This is the existing raw-quantity tolerance, not a claim about economic value.
        assertFalse(Coverage.quantity9466("1", 1.0, amount(1, 0), true).unverifiedUi)
    }

    @Test fun zeroMalformedAndMissingRawWithPositiveUiStayUnverified() {
        for (raw in listOf(null, "", "0", "bad-raw", "-5")) {
            val q = Coverage.quantity9466(raw, 0.01, null, false)
            assertEquals(BigInteger.ZERO, q.raw)
            assertTrue("raw=$raw must stay unresolved", q.unverifiedUi)
        }
    }

    @Test fun aPartialOneAtomReadCannotClearMissingTrackerRawUncertainty() {
        for (raw in listOf(null, "0", "bad-raw")) {
            val q = Coverage.quantity9466(raw, 100.0, amount(1), false)
            assertEquals(BigInteger.ONE, q.raw)
            assertTrue("A partial lower bound cannot settle unknown tracker raw=$raw", q.unverifiedUi)
        }
        assertFalse(Coverage.quantity9466("1", 0.000001, amount(1), false).unverifiedUi)
        assertFalse(Coverage.quantity9466("bad-raw", 100.0, amount(1), true).unverifiedUi)
    }

    @Test fun partialPositiveRawIsStillOnlyALowerBoundWhenTrackerQuantityIsUnknown() {
        val q = Coverage.quantity9466("0", 100.0, amount(1000), false)
        assertEquals(BigInteger.valueOf(1000), q.raw)
        assertTrue(q.unverifiedUi)
        assertFalse(Coverage.quantity9466("0", 100.0, amount(1000), true).unverifiedUi)
    }

    @Test fun nonfiniteDisplayValuesDoNotCreateRawOwnership() {
        for (ui in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -1.0)) {
            val q = Coverage.quantity9466(null, ui, null, false)
            assertEquals(BigInteger.ZERO, q.raw)
            assertFalse(q.unverifiedUi)
        }
    }

    @Test fun lowUiButSeveralRawAtomsRemainARealLiability() {
        val q = Coverage.quantity9466("10", 0.00000000001, amount(10, 12), true)
        assertEquals(BigInteger.TEN, q.raw)
        assertTrue(q.raw > BigInteger.ONE)
    }

    @Test fun largeRawQuantitiesRemainExactWithoutDoubleRounding() {
        val raw = BigInteger("18446744073709551615")
        assertEquals(raw, Coverage.quantity9466(raw.toString(), 1.0, null, false).raw)
        assertEquals(raw, Coverage.quantity9466("2", 1.0, CanonicalTokenAmount(raw, 12), true).raw)
    }

    @Test fun incompleteSnapshotKeepsUnseenMintsWhileCompleteUsesObservedSet() {
        assertEquals(setOf("old", "new"), Coverage.positiveWalletMints7712(setOf("old"), setOf("new"), false))
        assertEquals(setOf("new"), Coverage.positiveWalletMints7712(setOf("old"), setOf("new"), true))
    }

    @Test fun unresolvedMintRetainsItsCandidateAndCapacityReservations() {
        assertTrue(Coverage.shouldBlockCandidate7712("unmanaged", setOf("unmanaged"), setOf("open"), 20))
        assertTrue(Coverage.shouldBlockCandidate7712("new", setOf("unmanaged"), setOf("open"), 2))
        assertFalse(Coverage.shouldBlockCandidate7712("new", setOf("open"), setOf("open"), 2))
    }
}
