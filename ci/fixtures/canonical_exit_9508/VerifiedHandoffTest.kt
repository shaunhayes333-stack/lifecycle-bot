package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import com.lifecyclebot.engine.truth.LegacyMirrorHarness
import com.lifecyclebot.engine.truth.MirrorHarness
import java.math.BigInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class VerifiedHandoffTest {
    private val f = Aate9508CanonicalExitProjectionTest()
    private fun pending() = TokenState("fixture-mint", position = Position(
        positionId = "reserved", isPaperPosition = false, pendingVerify = true,
        qtyToken = 1_000.0, entryPrice = .001, entryTime = 1_500L, costSol = .05,
        entryMcap = 40_000.0, entryPolicySnapshot = "sealed-original-policy", entryTakeProfitPct = 77.0,
        entryScore = 89.0, entryLiquidityUsd = 8_000.0, tradingMode = "EXPRESS"))
    private fun capture(t: TokenState) = requireNotNull(VerifiedEntryHandoff9508.capture(t, "reserved", "attempt", 1L))
    private fun receipt(id: String = f.row().positionId) =
        VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 1L).also {
            it.recordCommitted(id, "fixture-mint", false, 1L)
        }
    private fun fill(m: MirrorHarness, r: VerifiedEntryHandoff9508.Receipt) = m.mirrorBuyFill(
        mint = "fixture-mint", actualQtyRaw = BigInteger.valueOf(1_000_000_000L), actualCostSol = .05,
        actualFeesSol = 0.0, tokenDecimals = 6, paperMode = false, actualEntryPriceUsd = .002,
        candidateVersion7863 = 1L, committedReceipt9508 = r)

    @Before fun reset() {
        Canonical.rows = emptyList()
        Canonical.getHook = null
        Canonical.scopeHook = null
        Canonical.promoteResult = Canonical.MutateResult.APPLIED
        PipelineHealthCollector.committedHook = null
        EntryStrategySnapshot6450.lookupHook = null
        EntryStrategySnapshot6450.profiles = emptyMap()
        RuntimeModeAuthority.paper = false
        TokenMapAuthority.cached = null
    }

    @Test fun actualMirrorReceiptKeepsTheCommittedIdWhenTheMintGetterAdvances() {
        val legacy = LegacyMirrorHarness().also { it.currentPositionId = "actual-commit" }
        PipelineHealthCollector.committedHook = { legacy.currentPositionId = "later-reentry" }
        assertTrue(legacy.mirrorBuyFill("fixture-mint", BigInteger.ONE, .05, 0.0, 6, false,
            candidateVersion7863 = 1L))
        assertEquals("later-reentry", legacy.positionIdOf("fixture-mint", false)) // parent negative control

        val current = MirrorHarness().also { it.currentPositionId = "actual-commit" }
        PipelineHealthCollector.committedHook = { current.currentPositionId = "later-reentry" }
        val r = VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 1L)
        assertTrue(fill(current, r))
        assertEquals("actual-commit", r.positionId)
        assertEquals("later-reentry", current.positionIdOf("fixture-mint", false))
    }

    @Test fun actualMirrorRecoveryReturnsTheRecoveredIdRatherThanTheReservation() {
        Canonical.promoteResult = Canonical.MutateResult.UNKNOWN_POSITION
        val mirror = MirrorHarness().also {
            it.currentPositionId = "stale-reservation"
            it.recovered = Canonical.MutateResult.APPLIED to "recovered-commit"
        }
        val r = VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 1L)
        assertTrue(fill(mirror, r))
        assertEquals("recovered-commit", r.positionId)
    }

    @Test fun receiptIsRecordedBeforeDiagnosticsAndCannotChangeEconomicSuccess() {
        val mirror = MirrorHarness().also { it.currentPositionId = "actual-commit" }
        val wrong = VerifiedEntryHandoff9508.Receipt("different-mint", false, "attempt", 1L)
        assertTrue(fill(mirror, wrong)) // a wrong observer never changes the Boolean commit result
        assertEquals("", wrong.positionId)
        val exact = VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 1L)
        PipelineHealthCollector.committedHook = { throw IllegalStateException("diagnostic fixture") }
        assertFalse(fill(mirror, exact)) // preserve the existing mirror's catch/Boolean behavior
        assertEquals("actual-commit", exact.positionId) // actual committed identity survives that diagnostic failure
    }

    @Test fun aFailureBeforeAppliedCannotAcquireACommittedReceipt() {
        val mirror = MirrorHarness().also { it.currentPositionId = "reserved" }
        Canonical.promoteResult = Canonical.MutateResult.INVARIANT_VIOLATION
        val r = VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 1L)
        assertFalse(fill(mirror, r))
        assertEquals("", r.positionId)
        assertFalse(r.positionId.isNotBlank()) // the verified caller's success condition
        val wrongVersion = VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 2L)
        Canonical.promoteResult = Canonical.MutateResult.APPLIED
        assertTrue(fill(mirror, wrongVersion))
        assertEquals("", wrongVersion.positionId)
    }

    @Test fun immutableCaptureKeepsPolicyWhileCanonicalFillOwnsTheBasis() {
        val t = pending()
        val captured = capture(t)
        t.position.entryPolicySnapshot = "later-runtime-value"
        t.position.entryTakeProfitPct = 99.0
        Canonical.rows = listOf(f.row())
        val seal = VerifiedEntryHandoff9508.forSeal(captured, receipt())
        assertEquals("sealed-original-policy", seal.entryPolicySnapshot)
        assertEquals(77.0, seal.entryTakeProfitPct, 0.0)
        assertEquals(.002, seal.entryPrice, 0.0)
        assertEquals(80_000.0, seal.entryMcap, 0.0)
        assertEquals("VERIFIED_FILL", seal.entryPriceSource)
    }

    @Test fun provisionalPublicationAndCaptureCannotLoseToAnInterleavedProjection() {
        val t = TokenState("fixture-mint")
        val before = t.position
        val draft = pending().position
        val c = f.row(id = draft.positionId)
        Canonical.rows = listOf(c)
        val snapshot = CurrentSnapshotHarness()
        snapshot.status.tokens[t.mint] = t
        snapshot.run()
        t.position.highestPrice = .003
        t.position.peakGainPct = 50.0
        t.position.catastropheStrike6904 = true
        val protected = t.position
        val captured = requireNotNull(VerifiedEntryHandoff9508.installProvisional(
            t, before, draft, draft.positionId, "attempt", 1L))
        assertSame(protected, t.position)
        val out = requireNotNull(VerifiedEntryHandoff9508.publish(t, captured, receipt(draft.positionId)))
        assertEquals("sealed-original-policy", out.entryPolicySnapshot)
        assertEquals(77.0, out.entryTakeProfitPct, 0.0)
        assertEquals(.003, out.highestPrice, 0.0)
        assertEquals(50.0, out.peakGainPct, 0.0)
        assertTrue(out.catastropheStrike6904)
    }

    @Test fun ordinaryProvisionalInstallPublishesAndFreezesThatExactDraft() {
        val t = TokenState("fixture-mint")
        val draft = pending().position
        val captured = requireNotNull(VerifiedEntryHandoff9508.installProvisional(
            t, t.position, draft, draft.positionId, "attempt", 1L))
        assertSame(draft, t.position)
        draft.entryPolicySnapshot = "changed-after-install"
        Canonical.rows = listOf(f.row())
        assertEquals("sealed-original-policy", VerifiedEntryHandoff9508.forSeal(captured, receipt()).entryPolicySnapshot)
    }

    @Test fun anAlreadyOpenReservedLotStillCapturesItsCallbackWithoutRevertingProtection() {
        val c = f.row(id = "reserved")
        Canonical.rows = listOf(c)
        val t = pending()
        t.position = requireNotNull(CanonicalExitProjection9508.project(t.mint, t.position, c))
        val previous = t.position
        val constructed = previous.copy(entryPolicySnapshot = "current-callback-policy")
        previous.peakGainPct = 70.0
        previous.catastropheStrike6904 = true
        val captured = requireNotNull(VerifiedEntryHandoff9508.installProvisional(
            t, previous, constructed, "reserved", "attempt", 1L))
        assertSame(previous, t.position)
        assertFalse(t.position.pendingVerify)
        val out = requireNotNull(VerifiedEntryHandoff9508.publish(t, captured, receipt("reserved")))
        assertEquals("current-callback-policy", out.entryPolicySnapshot)
        assertEquals(70.0, out.peakGainPct, 0.0)
        assertTrue(out.catastropheStrike6904)
    }

    @Test fun aFundedForeignLotPresentBeforeConstructionCannotBeOverwritten() {
        for (paper in listOf(false, true)) {
            val t = pending()
            val foreign = Position(positionId = "foreign-funded", qtyToken = 12.0, isPaperPosition = paper)
            t.position = foreign
            val draft = pending().position
            val captured = VerifiedEntryHandoff9508.installProvisional(t, foreign, draft, "reserved", "attempt", 1L)
            assertNotNull(captured)
            assertSame(foreign, t.position)
        }
    }

    @Test fun expectedReservationWinsOverALaterMintLookupAndClosedTargetCannotBeRecovered() {
        val mirror = MirrorHarness().also { it.currentPositionId = "later-reservation" }
        val own = f.row(id = "original-reservation").copy(lifecycle = Canonical.Lifecycle.PENDING_ENTRY)
        Canonical.rows = listOf(own)
        val r = VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 1L, own.positionId)
        assertTrue(fill(mirror, r))
        assertEquals(own.positionId, r.positionId)
        Canonical.rows = listOf(own.copy(lifecycle = Canonical.Lifecycle.CLOSED))
        val closed = VerifiedEntryHandoff9508.Receipt("fixture-mint", false, "attempt", 1L, own.positionId)
        assertFalse(fill(mirror, closed))
        assertEquals("", closed.positionId)
    }

    @Test fun anUncommittedProofCannotUseAForeignPendingOrProtectiveOwner() {
        val t = pending()
        val captured = capture(t)
        val r = VerifiedEntryHandoff9508.Receipt(t.mint, false, "attempt", 1L, "reserved")
        assertTrue(VerifiedEntryHandoff9508.mayProtectUncommitted(t, captured, r))
        Canonical.rows = listOf(f.row(id = "foreign-pending").copy(lifecycle = Canonical.Lifecycle.PENDING_ENTRY))
        assertFalse(VerifiedEntryHandoff9508.mayProtectUncommitted(t, captured, r))
        Canonical.rows = listOf(f.row(id = "foreign-open"))
        assertFalse(VerifiedEntryHandoff9508.mayProtectUncommitted(t, captured, r))
        Canonical.rows = listOf(f.row(id = "reserved").copy(lifecycle = Canonical.Lifecycle.CLOSED))
        assertFalse(VerifiedEntryHandoff9508.mayProtectUncommitted(t, captured, r))
    }

    @Test fun closedLotRetainsExactAccountingMetadataWithoutRuntimeResurrection() {
        val t = pending()
        val captured = capture(t)
        val closed = f.row().copy(lifecycle = Canonical.Lifecycle.CLOSED, remainingQtyRaw = BigInteger.ZERO)
        Canonical.rows = listOf(closed)
        val prior = t.position
        assertNull(VerifiedEntryHandoff9508.publish(t, captured, receipt()))
        assertSame(prior, t.position)
        val seal = VerifiedEntryHandoff9508.forSeal(captured, receipt())
        assertEquals(closed.positionId, seal.positionId)
        assertEquals(.002, seal.entryPrice, 0.0)
        assertEquals("sealed-original-policy", seal.entryPolicySnapshot)
        assertFalse(seal.isOpen)
    }

    @Test fun aLaterLotOrModeNeverReceivesTheCapturedEntry() {
        val t = pending()
        val captured = capture(t)
        Canonical.rows = listOf(f.row())
        for (other in listOf(Position(positionId = "later-reentry", qtyToken = 10.0,
            isPaperPosition = false, entryPolicySnapshot = "new-lot-policy"),
            Position(positionId = f.row().positionId, qtyToken = 10.0, isPaperPosition = true))) {
            t.position = other
            assertNull(VerifiedEntryHandoff9508.publish(t, captured, receipt()))
            assertSame(other, t.position)
        }
    }

    @Test fun wrongAttemptCandidateMintOrModeCannotUseCapturedFields() {
        val t = pending()
        val captured = capture(t)
        Canonical.rows = listOf(f.row())
        val otherReceipts = listOf(
            VerifiedEntryHandoff9508.Receipt(t.mint, false, "different-attempt", 1L),
            VerifiedEntryHandoff9508.Receipt(t.mint, false, "attempt", 2L),
            VerifiedEntryHandoff9508.Receipt("other-mint", false, "attempt", 1L),
            VerifiedEntryHandoff9508.Receipt(t.mint, true, "attempt", 1L))
        for (r in otherReceipts) {
            r.recordCommitted(f.row().positionId, r.mint, r.paper, r.candidateVersion)
            val old = t.position
            assertNull(VerifiedEntryHandoff9508.publish(t, captured, r))
            assertSame(old, t.position)
            assertEquals("", VerifiedEntryHandoff9508.forSeal(captured, r).entryPolicySnapshot)
        }
    }

    @Test fun lostReservationKeepsItsOwnedDraftButCannotBorrowAnotherBlankIdRow() {
        val t = pending()
        t.position = t.position.copy(positionId = "")
        val original = t.position
        val captured = requireNotNull(VerifiedEntryHandoff9508.capture(t, "", "attempt", 1L))
        Canonical.rows = listOf(f.row())
        val r = receipt()
        val owned = requireNotNull(VerifiedEntryHandoff9508.publish(t, captured, r))
        assertEquals("sealed-original-policy", owned.entryPolicySnapshot)
        assertEquals(f.row().positionId, owned.positionId)
        val unrelatedBlank = original.copy(entryPolicySnapshot = "different-pending-entry")
        t.position = unrelatedBlank
        assertNull(VerifiedEntryHandoff9508.publish(t, captured, r))
        assertSame(unrelatedBlank, t.position)
    }

    @Test fun handoffPreservesCurrentCanonicalPartialAndNewStopEvidence() {
        val t = pending()
        val captured = capture(t)
        val c = f.row(remaining = 250_000_000L, lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED)
            .copy(soldCostBasisSol = .0375)
        Canonical.rows = listOf(c)
        t.position = requireNotNull(CanonicalExitProjection9508.project(t.mint, t.position, c))
            .copy(peakGainPct = 42.0, catastropheStrike6904 = true, profitLocked = true, lockedProfitFloor = .01)
        val out = requireNotNull(VerifiedEntryHandoff9508.publish(t, captured, receipt()))
        assertEquals(250.0, out.qtyToken, 0.0)
        assertEquals(75.0, out.partialSoldPct, 0.0)
        assertEquals(.0125, out.costSol, 1e-12)
        assertEquals(42.0, out.peakGainPct, 0.0)
        assertTrue(out.catastropheStrike6904 && out.profitLocked)
        assertEquals(.01, out.lockedProfitFloor, 0.0)
        assertEquals(77.0, out.entryTakeProfitPct, 0.0)
    }

    @Test fun aCanonicalCloseAfterSnapshotSelectionCannotRepublishItsOldRow() {
        val c = f.row()
        Canonical.rows = listOf(c)
        Canonical.scopeHook = { Canonical.rows = listOf(c.copy(lifecycle = Canonical.Lifecycle.CLOSED,
            remainingQtyRaw = BigInteger.ZERO)) }
        val current = CurrentSnapshotHarness()
        val t = pending()
        val old = t.position
        current.status.tokens[t.mint] = t
        assertTrue(current.run().isEmpty())
        assertSame(old, t.position)
    }

    @Test fun aCanonicalPartialOrRuntimeReplacementDuringProjectionCannotBeOverwritten() {
        val c = f.row()
        for (replaceRuntime in listOf(false, true)) {
            Canonical.rows = listOf(c)
            val t = pending()
            val old = t.position
            val replacement = Position(positionId = "later-reentry", qtyToken = 12.0, isPaperPosition = false)
            EntryStrategySnapshot6450.lookupHook = {
                if (replaceRuntime) t.position = replacement
                else Canonical.rows = listOf(c.copy(remainingQtyRaw = BigInteger.valueOf(250_000_000L),
                    soldCostBasisSol = .0375, lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED))
            }
            val current = CurrentSnapshotHarness()
            current.status.tokens[t.mint] = t
            assertTrue(current.run().isEmpty())
            assertSame(if (replaceRuntime) replacement else old, t.position)
            EntryStrategySnapshot6450.lookupHook = null
        }
    }

    @Test fun projectionAndCallbackSerializeWithoutLosingTheNewPolicy() {
        val c = f.row()
        Canonical.rows = listOf(c)
        val t = pending()
        val captured = capture(t)
        val current = CurrentSnapshotHarness()
        current.status.tokens[t.mint] = t
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val done = CountDownLatch(1)
        val error = AtomicReference<Throwable>()
        EntryStrategySnapshot6450.lookupHook = { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) }
        val projector = Thread { try { current.run() } catch (e: Throwable) { error.set(e) } }
        val callback = Thread { try {
            check(entered.await(5, TimeUnit.SECONDS))
            requireNotNull(VerifiedEntryHandoff9508.publish(t, captured, receipt()))
        } catch (e: Throwable) { error.set(e) } finally { done.countDown() } }
        projector.start(); callback.start()
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(done.await(50, TimeUnit.MILLISECONDS)) // callback cannot publish across the projection monitor
        } finally { release.countDown() }
        projector.join(5_000L); callback.join(5_000L)
        assertFalse(projector.isAlive || callback.isAlive)
        error.get()?.let { throw AssertionError(it) }
        EntryStrategySnapshot6450.lookupHook = null
        assertEquals("sealed-original-policy", t.position.entryPolicySnapshot)
        assertEquals(77.0, t.position.entryTakeProfitPct, 0.0)
        assertSame(t.position, current.run().single().position)
    }
}
