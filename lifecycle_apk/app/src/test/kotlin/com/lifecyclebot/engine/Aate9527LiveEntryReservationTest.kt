package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442 as Mirror
import com.lifecyclebot.engine.truth.LiveEntryReservation9527
import com.lifecyclebot.engine.truth.LiveEntryReservation9527.Admission
import com.lifecyclebot.network.SolanaWallet
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Actual reservation, canonical mutation and send-observer behavior; no wallet/network submission. */
class Aate9527LiveEntryReservationTest {
    private val reservations = mutableListOf<LiveEntryReservation9527>()
    @Before fun reset() { Canonical.resetForTest() }
    @After fun finishInvocations() { reservations.forEach { Mirror.finishLiveAttempt9527(it, "TEST_INVOCATION_FINISHED") } }

    private fun intent(mint: String, lane: String, attempt: String = "$mint-$lane", version: Long = 7L) =
        ExecutableOpenGate.ExecutionIntent(attempt, "candidate-$mint", version, mint, "LIVE", lane,
            "BUY", true, 1L, 0.05, System.currentTimeMillis(), "TEST_9527")

    private fun reserve(mint: String, lane: String = "QUALITY", attempt: String = "$mint-$lane", version: Long = 7L) =
        (Mirror.reserveLiveAttempt9527(mint, "TEST", intent(mint, lane, attempt, version)) as Admission.Reserved)
            .reservation.also(reservations::add)

    private fun receipt(reservation: LiveEntryReservation9527) =
        BuySubmissionReceipt8397(reservation.owner.attemptId).also { it.bindReservation9527(reservation) }

    private fun fill(reservation: LiveEntryReservation9527): Canonical.Position {
        assertEquals(Canonical.MutateResult.APPLIED, Canonical.promotePendingToOpen(
            reservation.positionId, BigInteger("5779099364"), 0.052486, 0.0, 6, false,
            actualEntryPriceUsd = 0.00052484789, actualEntryPriceSource = "EXACT_FILL_TEST_9527",
            candidateVersion7863 = reservation.owner.candidateVersion))
        return requireNotNull(Canonical.getPosition(reservation.positionId))
    }

    @Test fun parkFailedQualityCannotOwnLaterMoonshotFill() {
        val mint = "7gKKy2p1SaMkRFPX7caF96YpfuMMpDj82ZpjaffuvaU5"
        val quality = reserve(mint)
        assertTrue(Mirror.finishLiveAttempt9527(quality, "ENTRY_CHASE_CONSUMED_8329_QUALITY"))
        assertNull(Canonical.getPosition(quality.positionId))
        val moonshot = reserve(mint, "MOONSHOT")
        assertNotEquals(quality.positionId, moonshot.positionId)
        assertEquals("MOONSHOT", moonshot.reservedPosition.lane)
        BuySubmissionReceipt8397.observe8397(receipt(moonshot)) { "moonshot-landed" }
        assertFalse(Mirror.finishLiveAttempt9527(moonshot, "RETURNED_WITH_SIGNATURE"))
        val open = fill(moonshot)
        assertEquals("MOONSHOT", open.lane)
        assertEquals(moonshot.positionId, open.positionId)
        assertEquals(moonshot.reservedPosition.openedAtMs, open.openedAtMs)
        assertEquals(BigInteger("5779099364"), open.remainingQtyRaw)
        assertNull(Canonical.getPosition(quality.positionId))
    }

    @Test fun unsignedResumeUsesSameTicketWithFreshPositionAndDoesNotBlockAnotherLane() {
        val first = reserve("resume9527", attempt = "same-ticket")
        assertTrue(Mirror.finishLiveAttempt9527(first, "UNSIGNED_DEFERRED"))
        val resumed = reserve("resume9527", attempt = "same-ticket")
        assertNotEquals(first.positionId, resumed.positionId)
        assertEquals(first.owner, resumed.owner)
        assertTrue(Mirror.finishLiveAttempt9527(resumed, "UNSIGNED_END"))
        assertEquals("MOONSHOT", reserve("resume9527", "MOONSHOT").owner.lane)
    }

    @Test fun identicalRunningAttemptIsBusyWithoutCreatingOrReleasingAnOwner() {
        val ticket = intent("in-flight9527", "QUALITY")
        val owner = (Mirror.reserveLiveAttempt9527(ticket.mint, "TEST", ticket) as Admission.Reserved)
            .reservation.also(reservations::add)
        assertSame(Admission.InFlight, Mirror.reserveLiveAttempt9527(ticket.mint, "TEST", ticket))
        assertSame(Admission.Unavailable, Mirror.reserveLiveAttempt9527(ticket.mint, "TEST",
            ticket.copy(candidateVersion = ticket.candidateVersion + 1)))
        assertSame(owner.reservedPosition, Canonical.getPosition(owner.positionId))
        assertTrue(Mirror.finishLiveAttempt9527(owner, "ORIGINAL_UNSIGNED_RETURN"))
        assertNotEquals(owner.positionId, (Mirror.reserveLiveAttempt9527(ticket.mint, "TEST", ticket) as Admission.Reserved)
            .reservation.also(reservations::add).positionId)
    }

    @Test fun foreignAttemptMintModeLaneVersionAndPositionCannotReleaseOwner() {
        val owner = reserve("foreign9527")
        val wrong = listOf(owner.owner.copy(attemptId = "other"), owner.owner.copy(mint = "other"),
            owner.owner.copy(mode = "paper"), owner.owner.copy(lane = "MOONSHOT"),
            owner.owner.copy(candidateVersion = owner.owner.candidateVersion + 1))
        for (identity in wrong) {
            assertNull(Canonical.entryReservation9527(identity, owner.positionId))
            assertFalse(Canonical.retireUnsentPending9527(LiveEntryReservation9527(identity, owner.reservedPosition), "FOREIGN"))
            assertSame(owner.reservedPosition, Canonical.getPosition(owner.positionId))
        }
        assertFalse(Canonical.retireUnsentPending9527(LiveEntryReservation9527(owner.owner,
            owner.reservedPosition.copy(positionId = "other-position")), "FOREIGN_POSITION"))
        assertFalse(Canonical.retireUnsentPending9527(LiveEntryReservation9527(owner.owner, owner.reservedPosition), "FORGED_HANDLE"))
        assertTrue(Mirror.finishLiveAttempt9527(owner, "REAL_OWNER"))
    }

    @Test fun restoredOrLegacyPendingHasNoUnsignedRetirementProof() {
        assertTrue(Mirror.mirrorBuyAttempt("legacy9527", "TEST", "QUALITY", 0.05, 0.0, false))
        val pending = Canonical.pendingEntryPositions6461().single()
        val fake = LiveEntryReservation9527(LiveEntryReservation9527.Owner("invented", pending.mint,
            pending.mode, pending.lane, 7L), pending)
        assertFalse(Mirror.finishLiveAttempt9527(fake, "NO_PROOF"))
        assertSame(pending, Canonical.getPosition(pending.positionId))
        assertSame(Admission.Unavailable, Mirror.reserveLiveAttempt9527(pending.mint, "TEST", intent(pending.mint, "MOONSHOT")))
    }

    @Test fun fundedOrChangedRowIsNeverErasedByUnsignedReturn() {
        val funded = reserve("funded9527")
        val open = fill(funded)
        assertFalse(Mirror.finishLiveAttempt9527(funded, "RACING_WALLET_PROMOTION"))
        assertSame(open, Canonical.getPosition(funded.positionId))
        val changed = reserve("changed9527")
        Canonical.quarantine(changed.positionId, "ANOTHER_OWNER_MUTATED_ROW")
        assertFalse(Mirror.finishLiveAttempt9527(changed, "OLD_HANDLE"))
        assertEquals(Canonical.Lifecycle.QUARANTINED, Canonical.getPosition(changed.positionId)?.lifecycle)
    }

    @Test fun externallyChangedPendingRowCannotEnterTheSigningCallback() {
        for (change in listOf("promoted", "quarantined", "removed")) {
            val owner = reserve("changed-before-sign9527-$change")
            val receipt = receipt(owner)
            when (change) {
                "promoted" -> fill(owner)
                "quarantined" -> Canonical.quarantine(owner.positionId, "EXTERNAL_CHANGE")
                "removed" -> assertTrue(Canonical.abortEntry6485(owner.positionId, false, "EXTERNAL_UNSIGNED_ABORT"))
            }
            val afterChange = Canonical.getPosition(owner.positionId)
            val calls = AtomicInteger()
            try { BuySubmissionReceipt8397.observe8397(receipt) { calls.incrementAndGet(); "must-not-sign" }; fail("changed owner must stop") }
            catch (expected: com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043) {
                assertEquals("LIVE_ENTRY_RESERVATION_CHANGED_9527", expected.reason)
            }
            assertEquals(0, calls.get())
            assertNull(receipt.signature)
            assertFalse(Mirror.finishLiveAttempt9527(owner, "CHANGED_BEFORE_SIGN"))
            assertSame(afterChange, Canonical.getPosition(owner.positionId))
        }
    }

    @Test fun everyWalletEnteredOutcomeRetainsLiabilityEvenWithoutReturnedSignature() {
        val outcomes = listOf<Throwable>(IllegalStateException("unknown wallet exception"),
            SolanaWallet.SentButUnconfirmed7733("unknown-signature", IllegalStateException("timeout")),
            SolanaWallet.TxExpiredProven8085("expired-signature", 90),
            SolanaWallet.SubmitRejected8085("definite rejection still entered signing"))
        outcomes.forEachIndexed { i, outcome ->
            val owner = reserve("outcome9527-$i")
            try { BuySubmissionReceipt8397.observe8397<String>(receipt(owner)) { throw outcome }; fail("must throw") }
            catch (observed: Throwable) { assertSame(outcome, observed) }
            assertFalse(Mirror.finishLiveAttempt9527(owner, "WALLET_RETURNED"))
            assertSame(owner.reservedPosition, Canonical.getPosition(owner.positionId))
            assertSame(Admission.Unavailable, Mirror.reserveLiveAttempt9527(owner.owner.mint, "TEST", intent(owner.owner.mint, "MOONSHOT")))
        }
    }

    // V5.0.9700 — J3oGBqq8, 23 Dec 20:18: the buy failed on chain (Custom 6004) and the coin then refused every retry.
    private fun failOnChain(receipt: BuySubmissionReceipt8397, signature: String) {
        try { BuySubmissionReceipt8397.observe8397<String>(receipt) { throw SolanaWallet.OnChainFailed8085(signature, "Custom 6004") }; fail("must throw") }
        catch (_: SolanaWallet.OnChainFailed8085) {}
    }

    @Test fun aConfirmedOnChainFailureFreesTheCoinForTheNextBuy() {
        val owner = reserve("failed9700"); val receipt = receipt(owner)
        failOnChain(receipt, "failed-signature")
        assertEquals("the attempt is still charged once", "failed-signature", receipt.signature)
        assertTrue(Mirror.finishLiveAttempt9527(owner, "FAILED_ON_CHAIN"))
        assertNull(Canonical.getPosition(owner.positionId))
        assertNotEquals(owner.positionId, reserve("failed9700", "MOONSHOT").positionId)
        // an outer route observer sees the same failure again: still one dead transaction
        val routed = reserve("routed9700"); val r = receipt(routed)
        try { BuySubmissionReceipt8397.observeRoute9527<String>(r) { BuySubmissionReceipt8397.observe8397(r) {
            throw SolanaWallet.OnChainFailed8085("routed-signature", "Custom 6004") } } } catch (_: SolanaWallet.OnChainFailed8085) {}
        assertTrue(Mirror.finishLiveAttempt9527(routed, "FAILED_ON_CHAIN"))
    }

    @Test fun oneConfirmedFailureCannotReleaseAnAttemptWithAnyOtherOutcome() {
        val others = listOf<() -> String>({ "landed-signature" }, { throw IllegalStateException("unknown wallet exception") },
            { throw SolanaWallet.SentButUnconfirmed7733("unknown-signature", IllegalStateException("timeout")) },
            { throw SolanaWallet.TxExpiredProven8085("expired-signature", 90) },
            { throw SolanaWallet.OnChainFailed8085("", "no identity") })
        for (failedFirst in listOf(true, false)) others.forEachIndexed { i, other ->
            val owner = reserve("mixed9700-$failedFirst-$i"); val receipt = receipt(owner)
            if (failedFirst) failOnChain(receipt, "failed-signature")
            try { BuySubmissionReceipt8397.observe8397(receipt, other) } catch (_: Throwable) {}
            if (!failedFirst) failOnChain(receipt, "failed-signature")
            assertFalse("mixed case $i", Mirror.finishLiveAttempt9527(owner, "MIXED"))
            assertSame(owner.reservedPosition, Canonical.getPosition(owner.positionId))
        }
    }

    @Test fun noTransactionRouteRemainsUnsentButAnObservedSignatureRetainsOwner() {
        val noTx = reserve("no-route9527")
        assertNull(BuySubmissionReceipt8397.observeRoute9527<String?>(receipt(noTx)) { null })
        assertTrue(Mirror.finishLiveAttempt9527(noTx, "NO_TRANSACTION"))
        val observed = reserve("route-signature9527")
        BuySubmissionReceipt8397.observeRoute9527(receipt(observed)) { "already-owned-signature" }
        assertFalse(Mirror.finishLiveAttempt9527(observed, "SIGNATURE_OBSERVED"))
        assertNotNull(Canonical.getPosition(observed.positionId))
    }

    @Test fun delayedUnknownFillKeepsExactLaneAndDoesNotAdoptLaterLane() {
        val owner = reserve("delayed9527", "MOONSHOT")
        val receipt = receipt(owner)
        try { BuySubmissionReceipt8397.observe8397<String>(receipt) {
            throw SolanaWallet.SentButUnconfirmed7733("delayed-signature", IllegalStateException("timeout"))
        } } catch (_: SolanaWallet.SentButUnconfirmed7733) {}
        assertFalse(Mirror.finishLiveAttempt9527(owner, "UNKNOWN_PENDING"))
        assertSame(Admission.Unavailable, Mirror.reserveLiveAttempt9527(owner.owner.mint, "TEST", intent(owner.owner.mint, "QUALITY")))
        val open = fill(owner)
        assertEquals("MOONSHOT", open.lane)
        assertEquals(owner.positionId, open.positionId)
        assertFalse(Mirror.finishLiveAttempt9527(owner, "LATE_DUPLICATE_FINISH"))
        assertSame(open, Canonical.getPosition(owner.positionId))
    }

    @Test fun signingAndRetirementRaceCannotDeleteAnInFlightBuy() {
        val owner = reserve("race9527")
        val receipt = receipt(owner)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val error = AtomicReference<Throwable?>()
        val worker = Thread {
            try { BuySubmissionReceipt8397.observe8397(receipt) {
                entered.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                "race-signature"
            } } catch (t: Throwable) { error.set(t) }
        }
        worker.start()
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(Mirror.finishLiveAttempt9527(owner, "CONCURRENT_FINISH"))
            assertSame(owner.reservedPosition, Canonical.getPosition(owner.positionId))
        } finally { release.countDown(); worker.join(5_000) }
        assertFalse(worker.isAlive)
        assertNull(error.get())
        assertEquals("race-signature", receipt.signature)
        assertEquals("QUALITY", fill(owner).lane)
    }

    @Test fun retirementWinningRacePreventsTheOldSigningCallback() {
        val owner = reserve("retired-race9527")
        val receipt = receipt(owner)
        assertTrue(Mirror.finishLiveAttempt9527(owner, "UNSIGNED_RETURN"))
        val calls = AtomicInteger()
        try { BuySubmissionReceipt8397.observe8397(receipt) { calls.incrementAndGet(); "must-not-send" }; fail("old signer must stop") }
        catch (expected: IllegalStateException) { assertEquals("LIVE_ENTRY_RESERVATION_ENDED_9527", expected.message) }
        assertEquals(0, calls.get())
        assertNull(Canonical.getPosition(owner.positionId))
    }

    @Test fun receiptFromAnotherAttemptCannotBindThisReservation() {
        val owner = reserve("receipt-owner9527")
        try { BuySubmissionReceipt8397("foreign-attempt").bindReservation9527(owner); fail("foreign binding must fail") }
        catch (_: IllegalStateException) {}
        assertTrue(Mirror.finishLiveAttempt9527(owner, "OWN_UNSIGNED_RETURN"))
    }
}
