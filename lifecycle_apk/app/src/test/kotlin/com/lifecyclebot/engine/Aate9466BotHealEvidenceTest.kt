package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import com.lifecyclebot.engine.truth.WalletHoldingFreshness8527
import com.lifecyclebot.engine.truth.WalletHoldingRead8527
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigInteger

/** Actual recovery diagnostic contracts: no network, balances or canonical mutation. */
class Aate9466BotHealEvidenceTest {
    private val mint = "WXMRyRZhSyntheticFullMintIdentity9466"
    private val owner = "owner9466"
    private val amount = CanonicalTokenAmount(BigInteger.valueOf(123_456L), 6)
    private val now = 100_000L
    private fun proof(at: Long = now - 1L) = WalletHoldingRead8527(mint, owner, amount, at)

    @Before fun before() { LiveCanonicalRecovery6686.resetHealEvidenceForTest9466() }
    @After fun after() { LiveCanonicalRecovery6686.resetHealEvidenceForTest9466() }

    @Test fun targetedReadNeedsTheExactMintOwnerQuantityScaleAndOriginalClock() {
        val read = proof()
        assertNull(LiveCanonicalRecovery6686.healProofProblem9466(mint, owner, read, now))
        assertEquals("PROOF_OWNER_MISMATCH", LiveCanonicalRecovery6686.healProofProblem9466(mint, owner, read.copy(owner = "other"), now))
        assertEquals("PROOF_MINT_MISMATCH", LiveCanonicalRecovery6686.healProofProblem9466(mint, owner, read.copy(mint = "other"), now))
        try {
            CanonicalTokenAmount(amount.raw, 19)
            fail("invalid scale must be rejected by the actual quantity constructor")
        } catch (_: IllegalArgumentException) { }
        assertEquals(now - 1L, read.observedAtMs)
    }

    @Test fun nullOrNonactionableTargetedReadNeverBecomesZeroProof() {
        assertEquals("NO_CURRENT_BALANCE_PROOF", LiveCanonicalRecovery6686.healProofProblem9466(mint, owner, null, now))
        for (raw in listOf(BigInteger.ZERO, BigInteger.ONE)) {
            assertEquals("PROOF_RAW_NOT_ACTIONABLE", LiveCanonicalRecovery6686.healProofProblem9466(mint, owner,
                proof().copy(amount = CanonicalTokenAmount(raw, 6)), now))
        }
        assertNull(LiveCanonicalRecovery6686.healProofProblem9466(mint, owner,
            proof().copy(amount = CanonicalTokenAmount(BigInteger.TWO, 6)), now))
        try {
            CanonicalTokenAmount(BigInteger.valueOf(-1L), 6)
            fail("negative raw must be rejected by the actual quantity constructor")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun futureZeroAndExpiredClocksAreNotRefreshedAtCallbackTime() {
        for (at in listOf(0L, now + 1L, now - 60_001L)) {
            assertEquals("PROOF_CLOCK_NOT_CURRENT", LiveCanonicalRecovery6686.healProofProblem9466(mint, owner, proof(at), now))
        }
        assertNull(LiveCanonicalRecovery6686.healProofProblem9466(mint, owner, proof(now - 60_000L), now))
    }

    @Test fun changedOrMissingWalletCannotAuthorizeTheQueuedHeal() {
        assertTrue(LiveCanonicalRecovery6686.healOwnerMatches9466(owner, owner))
        assertFalse(LiveCanonicalRecovery6686.healOwnerMatches9466(owner, "other"))
        assertFalse(LiveCanonicalRecovery6686.healOwnerMatches9466("", ""))
        assertEquals("OWNER_UNKNOWN", LiveCanonicalRecovery6686.healProofProblem9466(mint, "", proof(), now))
    }

    @Test fun ordinaryUnknownKeepsItsMinuteLeaseAndOnlyFreshSameOwnerBuyReleasesIt() {
        assertFalse(LiveCanonicalRecovery6686.releaseMissingHealLease9466(false, owner, owner))
        assertTrue(LiveCanonicalRecovery6686.releaseMissingHealLease9466(true, owner, owner))
        assertFalse(LiveCanonicalRecovery6686.releaseMissingHealLease9466(true, owner, "other"))
        assertFalse(LiveCanonicalRecovery6686.releaseMissingHealLease9466(true, "", ""))
    }

    @Test fun onlyAcceptedCompleteSnapshotCanDescribeAbsenceOrExactZero() {
        assertEquals("COMPLETE_WALLET_ABSENT", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(true, true, null, true))
        assertEquals("COMPLETE_WALLET_ZERO", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(true, true,
            CanonicalTokenAmount(BigInteger.ZERO, 6), true))
        assertEquals("COMPLETE_ATOMIC_REMAINDER", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(true, true,
            CanonicalTokenAmount(BigInteger.ONE, 6), true))
        assertEquals("NO_CURRENT_BALANCE_PROOF", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(false, true, null, false))
    }

    @Test fun partialZeroAndPartialOmissionKeepRiskUnresolved() {
        assertEquals("PARTIAL_NONACTIONABLE_RAW_UNPROVEN", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(true, false,
            CanonicalTokenAmount(BigInteger.ZERO, 6), false))
        assertEquals("PARTIAL_NONACTIONABLE_RAW_UNPROVEN", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(true, false,
            CanonicalTokenAmount(BigInteger.ONE, 6), true))
        assertEquals("NO_CURRENT_BALANCE_PROOF", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(true, false, null, false))
        assertEquals("HISTORICAL_TRACKER_REQUIRES_CURRENT_PROOF", LiveCanonicalRecovery6686.missingHealEvidenceReason9466(true, false, null, true))
    }

    @Test fun signedSellAndPreSaleReadRetainExistingRecoveryRefusals() {
        val soldAt = now - 10L
        val old = proof(soldAt)
        assertFalse(WalletHoldingFreshness8527.mayRecover(mint, amount, owner, old, soldAt, false, now))
        assertEquals("STALE_BALANCE_AFTER_SELL", LiveCanonicalRecovery6686.recoveryRejectionReason9466(mint, amount, owner, old, soldAt, false, now))
        assertFalse(WalletHoldingFreshness8527.mayRecover(mint, amount, owner, proof(), soldAt, true, now))
        assertEquals("SIGNED_SELL_PENDING", LiveCanonicalRecovery6686.recoveryRejectionReason9466(mint, amount, owner, proof(), soldAt, true, now))
        assertFalse(WalletHoldingFreshness8527.mayRecover(mint, amount, owner, null, soldAt, false, now))
        assertEquals("POST_SELL_BALANCE_UNPROVEN", LiveCanonicalRecovery6686.recoveryRejectionReason9466(mint, amount, owner, null, soldAt, false, now))
    }

    @Test fun newerResidualAndNeverSoldLiabilityKeepExistingEligibility() {
        assertTrue(WalletHoldingFreshness8527.mayRecover(mint, amount, owner, proof(), now - 10L, false, now))
        assertTrue(WalletHoldingFreshness8527.mayRecover(mint, amount, owner, null, 0L, false, now))
        val residual = CanonicalTokenAmount(BigInteger.valueOf(100L), 6)
        assertTrue(WalletHoldingFreshness8527.mayRecover(mint, residual, owner, proof().copy(amount = residual), now - 10L, false, now))
    }

    @Test fun wrongPostSaleProofIsExplainedWithoutChangingTheAuthority() {
        val soldAt = now - 10L
        val cases = listOf(
            proof().copy(owner = "other") to "POST_SELL_PROOF_OWNER_MISMATCH",
            proof().copy(mint = "other") to "POST_SELL_PROOF_MINT_MISMATCH",
            proof().copy(amount = CanonicalTokenAmount(BigInteger.TWO, 6)) to "POST_SELL_PROOF_AMOUNT_MISMATCH",
            proof().copy(amount = CanonicalTokenAmount(amount.raw, 9)) to "POST_SELL_PROOF_AMOUNT_MISMATCH",
            proof(now + 1L) to "POST_SELL_PROOF_CLOCK_NOT_CURRENT",
        )
        for ((read, reason) in cases) {
            assertFalse(WalletHoldingFreshness8527.mayRecover(mint, amount, owner, read, soldAt, false, now))
            assertEquals(reason, LiveCanonicalRecovery6686.recoveryRejectionReason9466(mint, amount, owner, read, soldAt, false, now))
        }
    }

    private fun row(m: String, outcome: String = "RECOVER_BASIS_MISSING|PROTECT_CREATED") =
        LiveCanonicalRecovery6686.HealEvidence9466(m, outcome, now, amount.raw.toString(), amount.decimals,
            "SINGLE_MINT", owner, now - 20L, "OPEN_TRACKING", "999999", 6, 0.999999, now - 50_000L)

    @Test fun perTargetEvidenceRetainsFullIdentityOriginalReadAndSeparateTrackerMetadata() {
        LiveCanonicalRecovery6686.recordHealEvidence9466(row(mint))
        LiveCanonicalRecovery6686.recordHealEvidence9466(row("otherMint", "SIGNED_SELL_PENDING"))
        val lines = LiveCanonicalRecovery6686.healEvidenceLines9466().lines()
        assertEquals(2, lines.size)
        val target = lines.single { it.contains("mint=$mint ") }
        assertTrue(target.contains("raw=123456 decimals=6 source=SINGLE_MINT proofOwner=$owner observedAtMs=99980"))
        assertTrue(target.contains("trackerRaw=999999"))
        assertTrue(target.contains("trackerBalanceAtMs=50000"))
        assertTrue(target.contains("outcome=RECOVER_BASIS_MISSING|PROTECT_CREATED"))
        assertTrue(target.contains("diagnosticOnly=true"))
        assertFalse(lines.single { it.contains("mint=otherMint ") }.contains("PROTECT_CREATED"))
    }

    @Test fun latestEvidenceIsBoundedAndUpdatingOneMintCannotDuplicateIt() {
        for (i in 0..19) LiveCanonicalRecovery6686.recordHealEvidence9466(row("$mint:$i"))
        LiveCanonicalRecovery6686.recordHealEvidence9466(row("$mint:10", "NO_CURRENT_BALANCE_PROOF"))
        val lines = LiveCanonicalRecovery6686.healEvidenceLines9466().lines()
        assertEquals(16, lines.size)
        for (i in 0..3) assertFalse(lines.any { it.contains("mint=$mint:$i ") })
        assertEquals(1, lines.count { it.contains("mint=$mint:10 ") })
        assertTrue(lines.last().contains("outcome=NO_CURRENT_BALANCE_PROOF"))
        // Recording a reason never invents a balance, receipt or successful adoption.
        LiveCanonicalRecovery6686.recordHealEvidence9466(row("unknown", "NO_CURRENT_BALANCE_PROOF").copy(
            raw = "unknown", decimals = null, source = "NO_CURRENT_PROOF", proofOwner = "", observedAtMs = 0L))
        assertTrue(LiveCanonicalRecovery6686.healEvidenceLines9466().lines().last().contains("raw=unknown decimals=unknown source=NO_CURRENT_PROOF proofOwner=unknown observedAtMs=0"))
    }
    @Test fun simultaneousRequestsReserveOneBatchAndOneLease() {
        val leases = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val start = java.util.concurrent.CountDownLatch(1)
        val total = java.util.concurrent.atomic.AtomicInteger(0)
        val threads = List(12) { Thread {
            start.await()
            total.addAndGet(LiveCanonicalRecovery6686.reserveHealTargets9466(listOf(mint, mint), leases, now, 60_000L).due.size)
        } }
        threads.forEach { it.start() }; start.countDown(); threads.forEach { it.join(5_000L) }
        assertTrue(threads.none { it.isAlive })
        assertEquals(1, total.get())
        assertEquals(mapOf(mint to now), leases)
        assertTrue(LiveCanonicalRecovery6686.reserveHealTargets9466(listOf(mint), leases, now + 59_999L, 60_000L).due.isEmpty())
        assertEquals(listOf(mint), LiveCanonicalRecovery6686.reserveHealTargets9466(listOf(mint), leases, now + 60_000L, 60_000L).due)
    }

    @Test fun fullLeaseBookDefersExplicitlyAndNeverDropsCurrentReservations() {
        val leases = java.util.concurrent.ConcurrentHashMap<String, Long>()
        for (i in 0..511) leases["held:$i"] = now
        val full = LiveCanonicalRecovery6686.reserveHealTargets9466(listOf(mint), leases, now + 1L, 60_000L)
        assertTrue(full.due.isEmpty())
        assertEquals(listOf(mint), full.capacityDeferred)
        assertEquals(512, leases.size)
        assertTrue(leases.containsKey("held:0"))
        val expired = LiveCanonicalRecovery6686.reserveHealTargets9466(listOf(mint), leases, now + 60_000L, 60_000L)
        assertEquals(listOf(mint), expired.due)
        assertTrue(expired.capacityDeferred.isEmpty())
        assertEquals(mapOf(mint to now + 60_000L), leases)
    }

    @Test fun oldMissingReadCallbackCannotReleaseANewerLease() {
        val leases = java.util.concurrent.ConcurrentHashMap<String, Long>()
        LiveCanonicalRecovery6686.reserveHealTargets9466(listOf(mint), leases, now, 60_000L)
        LiveCanonicalRecovery6686.reserveHealTargets9466(listOf(mint), leases, now + 60_000L, 60_000L)
        assertFalse(leases.remove(mint, now))
        assertEquals(now + 60_000L, leases[mint])
    }

}
