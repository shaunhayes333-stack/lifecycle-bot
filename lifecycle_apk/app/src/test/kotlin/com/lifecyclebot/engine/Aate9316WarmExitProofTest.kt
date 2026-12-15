package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.ProtectiveExitClass7807
import com.lifecyclebot.engine.sell.EmergencySellRoute8308
import com.lifecyclebot.engine.sell.SellAmountAuthority
import com.lifecyclebot.engine.sell.SellAmountAuthority.Resolution
import com.lifecyclebot.engine.sell.SellAmountAuthority.Source
import com.lifecyclebot.engine.sell.StopLatencyCore8153
import com.lifecyclebot.engine.sell.StopLatencyCore8153.HeldProof8153
import com.lifecyclebot.engine.sell.StopLatencyWiring8153
import com.lifecyclebot.engine.sell.StopSlip8327
import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import com.lifecyclebot.engine.truth.LaunchSniper8748
import com.lifecyclebot.engine.truth.WalletTokenAccountStateAuthority7253
import com.lifecyclebot.network.SignedTxLedger8085
import com.lifecyclebot.network.SolanaWallet
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*
import java.io.File
import java.math.BigInteger

/** The actual zero-check owner, with only the wallet transport replaced. No transaction is signed or sent. */
class Aate9316WarmExitProofTest {
    private val reason = "STALE_FLAT_CULL_7353"
    private var previousPersister: ((List<SignedTxLedger8085.Entry>) -> Unit)? = null
    private fun mint(tag: String) = "zero9316-$tag-${System.nanoTime()}"
    private fun raw(value: Long) = BigInteger.valueOf(value)
    private val owner = "wallet-9316-fixture"
    private fun wallet() = mock(SolanaWallet::class.java).also {
        `when`(it.publicKeyB58).thenReturn(owner)
    }

    @Before fun reset() {
        previousPersister = SignedTxLedger8085.persister
        SignedTxLedger8085.persister = null
        clearState()
    }

    private fun clearState() {
        StopLatencyCore8153.resetForTest8153()
        SignedTxLedger8085.resetForTest()
        WalletTokenAccountStateAuthority7253.resetForTests8185()
        // Ledger CONFIRMED callbacks update these owners even for an offline fixture.
        EmergencySellRoute8308.resetForTest8308()
        StopSlip8327.resetForTest8327()
        LaunchSniper8748.resetClocksForTest9025()
    }

    @After fun cleanup() {
        try { clearState() } finally { SignedTxLedger8085.persister = previousPersister }
    }

    private fun proof(mint: String, amount: Long = 100_000L, at: Long = System.currentTimeMillis() - 1L): HeldProof8153 =
        HeldProof8153(raw(amount), 6, "9316_TEST_WALLET_READ", at, owner, mint).also(StopLatencyCore8153::record8153)

    private fun answer(wallet: SolanaWallet, mint: String, amount: Long) {
        `when`(wallet.getTokenAccountsWithDecimalsBounded()).thenReturn(mapOf(mint to CanonicalTokenAmount(raw(amount), 6)))
    }

    private fun signed(mint: String, side: String, at: Long, terminal: Boolean = false): String {
        val signature = "9316-test-$mint-$side"
        SignedTxLedger8085.record(signature, "test-bytes-never-submitted", "test-blockhash",
            SignedTxLedger8085.Intent(mint, side, rawQty = 25_000L, positionId = "LIVE:$mint:test"), nowMs = at)
        if (terminal) SignedTxLedger8085.transition(signature, SignedTxLedger8085.State.CONFIRMED, nowMs = at)
        return signature
    }

    @Test fun currentHoldingDoesNotRepeatTheWalletReadOrConsumeTheHolding() {
        val m = mint("warm")
        val w = wallet()
        answer(w, m, 100_000L)
        val held = proof(m)
        assertFalse(ProtectiveExitClass7807.isEmergency(reason))
        assertEquals(held, StopLatencyWiring8153.provenHolding8153(m, owner = owner))

        assertFalse(SellAmountAuthority.isConfirmedZeroForExit(m, w))
        verify(w, never()).getTokenAccountsWithDecimalsBounded()
        assertSame(held, StopLatencyCore8153.proof8153(owner, m, System.currentTimeMillis()))
        val execution = SellAmountAuthority.resolveForExit(m, w, reason) as Resolution.Confirmed
        assertEquals(held.raw, execution.rawAmount)
        assertEquals(held.decimals, execution.decimals)
        verify(w, never()).getTokenAccountsWithDecimalsBounded()
    }

    @Test fun absentExpiredAndFutureProofsKeepTheOriginalConclusiveZeroRead() {
        for (state in listOf("absent", "expired", "future")) {
            val m = mint(state)
            val w = wallet()
            answer(w, m, 0L)
            when (state) {
                "expired" -> proof(m, at = System.currentTimeMillis() - StopLatencyCore8153.HOT_PROOF_TTL_MS_8153 - 1_000L)
                "future" -> proof(m, at = System.currentTimeMillis() + 60_000L)
            }
            assertNull(StopLatencyWiring8153.provenHolding8153(m, owner = owner))
            assertTrue("$state proof cannot suppress confirmed zero", SellAmountAuthority.isConfirmedZeroForExit(m, w))
            verify(w, times(1)).getTokenAccountsWithDecimalsBounded()
        }
    }

    @Test fun aProofSpentAfterTheEarlierGuardIsRecheckedAtInvocation() {
        val m = mint("spent-after-guard")
        val w = wallet()
        answer(w, m, 0L)
        proof(m, at = System.currentTimeMillis() - 1_000L)
        assertNotNull("earlier preSellGuard could use this proof", StopLatencyWiring8153.provenHolding8153(m, owner = owner))

        signed(m, "BUY", System.currentTimeMillis(), terminal = true)
        assertNull(StopLatencyWiring8153.provenHolding8153(m, owner = owner))
        assertTrue(SellAmountAuthority.isConfirmedZeroForExit(m, w))
        verify(w, times(1)).getTokenAccountsWithDecimalsBounded()
    }

    @Test fun unresolvedSellRejectsEvenANewerPositiveProof() {
        val m = mint("unresolved")
        val w = wallet()
        answer(w, m, 75_000L)
        signed(m, "SELL", System.currentTimeMillis() - 2_000L)
        proof(m, at = System.currentTimeMillis() - 1_000L)
        assertNull(StopLatencyWiring8153.provenHolding8153(m, owner = owner))

        assertFalse(SellAmountAuthority.isConfirmedZeroForExit(m, w))
        verify(w, times(1)).getTokenAccountsWithDecimalsBounded()
    }

    @Test fun aFreezeObservedAfterTheEarlierGuardCannotReuseItsWarmAnswer() {
        val m = mint("frozen")
        val w = wallet()
        answer(w, m, 100_000L)
        proof(m)
        assertNotNull(StopLatencyWiring8153.provenHolding8153(m, owner = owner))
        WalletTokenAccountStateAuthority7253.applyParsedSnapshot(setOf(m), setOf(m))

        assertFalse(SellAmountAuthority.isConfirmedZeroForExit(m, w))
        verify(w, times(1)).getTokenAccountsWithDecimalsBounded()
        // The full execution resolver must retain its pre-existing frozen-proof behavior too.
        assertEquals(Source.TOKEN_ACCOUNTS_BY_OWNER,
            (SellAmountAuthority.resolveForExit(m, w, reason) as Resolution.Confirmed).source)
        verify(w, times(2)).getTokenAccountsWithDecimalsBounded()
    }

    @Test fun failedEmptyAndMissingMintReadsNeverBecomeZeroOrConsumeReadyProof() {
        for (state in listOf("failed", "empty", "missing")) {
            val m = mint(state)
            val w = wallet()
            when (state) {
                "failed" -> `when`(w.getTokenAccountsWithDecimalsBounded()).thenThrow(IllegalStateException("injected offline read"))
                "empty" -> `when`(w.getTokenAccountsWithDecimalsBounded()).thenReturn(emptyMap())
                "missing" -> answer(w, "different-mint", 100_000L)
            }
            SellAmountAuthority.recordProofReady(m, raw(75_000L), 6, Source.TOKEN_ACCOUNTS_BY_OWNER)
            assertFalse("$state is unknown, not zero", SellAmountAuthority.isConfirmedZeroForExit(m, w))
            verify(w, times(1)).getTokenAccountsWithDecimalsBounded()

            val execution = SellAmountAuthority.resolveForExit(m, w, reason)
            assertTrue("the zero-only check must leave the execution owner's ready proof", execution is Resolution.Confirmed)
            assertEquals(raw(75_000L), (execution as Resolution.Confirmed).rawAmount)
            assertEquals(Source.BALANCE_PROOF_POLLER, execution.source)
            assertSame("the ready proof remains one-shot", Resolution.Unknown, SellAmountAuthority.resolveForExit(m, w, reason))
        }
    }

    @Test fun aFreshPostPartialProofKeepsOnlyTheRemainingQuantity() {
        val m = mint("partial")
        val w = wallet()
        answer(w, m, 75_000L)
        val now = System.currentTimeMillis()
        proof(m, 100_000L, now - 3_000L)
        signed(m, "SELL", now - 2_000L, terminal = true)
        assertNull(StopLatencyWiring8153.provenHolding8153(m, owner = owner))
        proof(m, 75_000L, now - 1_000L)

        assertFalse(SellAmountAuthority.isConfirmedZeroForExit(m, w))
        val execution = SellAmountAuthority.resolveForExit(m, w, reason) as Resolution.Confirmed
        assertEquals(raw(75_000L), execution.rawAmount)
        verify(w, never()).getTokenAccountsWithDecimalsBounded()
    }

    @Test fun emergencyResolutionStillConsumesItsReadyProofBeforeWarmHolding() {
        val m = mint("emergency-order")
        val w = wallet()
        proof(m, 100_000L)
        SellAmountAuthority.recordProofReady(m, raw(75_000L), 6, Source.TOKEN_ACCOUNTS_BY_OWNER)
        val emergency = "RAPID_CATASTROPHE_STOP"
        assertTrue(ProtectiveExitClass7807.isEmergency(emergency))
        assertEquals(raw(75_000L), (SellAmountAuthority.resolveForExit(m, w, emergency) as Resolution.Confirmed).rawAmount)
        assertEquals(raw(100_000L), (SellAmountAuthority.resolveForExit(m, w, reason) as Resolution.Confirmed).rawAmount)
        verify(w, never()).getTokenAccountsWithDecimalsBounded()
    }

    @Test fun aMissingWalletOrBlankMintCannotConcludeZero() {
        assertFalse(SellAmountAuthority.isConfirmedZeroForExit(mint("no-wallet"), null))
        assertFalse(SellAmountAuthority.isConfirmedZeroForExit("", null))
    }

    @Test fun executorRechecksInsideItsLeaseAndPreservesZeroReleaseAndEmergencyBypass() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val request = source.substringAfter("private fun requestSellCore7948(")
        val lease = request.indexOf("val lease = com.lifecyclebot.engine.sell.CloseLease.acquireForLot(")
        val check = request.indexOf("SellAmountAuthority.isConfirmedZeroForExit(ts.mint, wallet)")
        val execution = request.indexOf("val r = doSell(ts, canonicalReason")
        assertTrue("the real owner must recheck after lease acquisition", lease >= 0 && check > lease && execution > check)
        val guard = request.substring(lease, check)
        assertTrue(guard.contains("CloseLease.Lot(expectedLot.positionId, expectedLot.entryTime)"))
        val noLease = guard.substringAfter("if (lease == null) {", "").substringBefore("}")
        assertTrue(noLease.contains("return FullExitRefusal9510.result(ts, SellResult.FAILED_RETRYABLE, \"CLOSE_LEASE_UNAVAILABLE\")"))
        assertTrue(request.substring(execution).substringBefore("\n").contains("expectedLot = expectedLot"))
        assertTrue(guard.contains("if (!com.lifecyclebot.engine.sell.ProtectiveExitClass7807.isEmergency(reason))"))
        val zeroBranch = request.substring(check, execution)
        assertTrue(zeroBranch.contains("CloseLease.release(ts.mint, \"WALLET_CONFIRMED_ZERO\")"))
        assertTrue(zeroBranch.contains("return SellResult.ALREADY_CLOSED"))
    }
}
