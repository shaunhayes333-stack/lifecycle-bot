package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.sell.HeldLotOwner9703
import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Authority
import com.lifecyclebot.engine.truth.PositionStateLedger6454
import com.lifecyclebot.engine.truth.IdempotencyKeyStore6437
import com.lifecyclebot.network.SignedTxLedger8085 as Ledger
import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

/** FKw3bY, 23 Dec (5.0.9700): a row rebuilt from the wallet had no id, so the stop was refused and the fill never proven. */
class Aate9703HeldLotOwnerTest {
    private val run = System.nanoTime().toString()
    private fun held(raw: Long, dec: Int = 6) = CanonicalTokenAmount(BigInteger.valueOf(raw), dec)
    private fun row(id: String, raw: Long, life: Authority.Lifecycle, mode: String = "live", mint: String = "m") = Authority.Position(
        positionId = id, mode = mode, mint = mint, symbol = "X", lane = "EXPRESS", runId = "t", openedAtMs = 100L,
        entryCostSol = .01, remainingQtyRaw = BigInteger.valueOf(raw), originalQtyRaw = BigInteger.valueOf(raw),
        soldCostBasisSol = 0.0, realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 6,
        lifecycle = life, lastMutationMs = 105L, quarantineReason = "", quantityScale = 6)

    @Test fun onlyOneUnambiguousOwnerIsEverNamed() {
        val open = row("a", 10, Authority.Lifecycle.OPEN)
        val pending = row("p", 0, Authority.Lifecycle.PENDING_ENTRY)
        fun id(h: CanonicalTokenAmount, funded: List<Authority.Position>, wait: List<Authority.Position>, ok: Boolean) =
            HeldLotOwner9703.choose("m", h, funded, wait, ok)?.positionId
        assertEquals("a", id(held(10), listOf(open), emptyList(), false))
        assertEquals("p", id(held(10), emptyList(), listOf(pending), true))
        assertNull("an unconfirmed buy owns nothing", id(held(10), emptyList(), listOf(pending), false))
        assertNull("another quantity is not this lot", id(held(11), listOf(open), listOf(pending), true))
        assertNull("another scale is not this lot", id(held(10, 9), listOf(open), emptyList(), true))
        assertNull(id(held(10), listOf(open, open.copy(positionId = "b")), emptyList(), true))
        assertNull(id(held(10), emptyList(), listOf(pending, pending.copy(positionId = "q")), true))
        assertNull(id(held(10), listOf(open.copy(mode = "paper")), emptyList(), true))
        assertNull(id(held(10), listOf(open.copy(mint = "other")), emptyList(), true))
    }

    @Test fun aHistoricalBuyCannotNameTheNextReservation() {
        val pending = row("new", 0, Authority.Lifecycle.PENDING_ENTRY)
        fun binds(id: String, intent: String, attempt: String? = "buy-2", side: String = "BUY",
                  mint: String = "m", state: Ledger.State = Ledger.State.CONFIRMED): Boolean =
            HeldLotOwner9703.confirms9747(pending, attempt,
                Ledger.Entry("sig", "", "", mint, side, 0L, id, intent, "TEST", 105L, state, 120L))
        assertFalse(binds("old", "buy-1"))
        assertFalse(binds("old", "buy-2"))
        assertFalse(binds("new", "buy-1"))
        assertFalse(binds("", "buy-1"))
        assertFalse(binds("", "buy-2", null))
        assertFalse(binds("", ""))
        assertFalse(binds("new", "buy-2", side = "SELL"))
        assertFalse(binds("new", "buy-2", mint = "other"))
        assertFalse(binds("new", "buy-2", state = Ledger.State.ACCEPTED))
        assertTrue(binds("new", "buy-2"))
        assertTrue(binds("new", "", null))
        assertTrue(binds("", "buy-2"))
        assertTrue(binds("", "buy-2", IdempotencyKeyStore6437.attemptNote9747("buy_attempt:buy-2")))
        assertNull(IdempotencyKeyStore6437.attemptNote9747("buy_attempt:"))
        assertNull(IdempotencyKeyStore6437.attemptNote9747("other:buy-2"))
    }

    @Test fun aStalePendingSnapshotCannotCreateOrTransferProtection() {
        val mint = "stale9747$run"
        val pid = "LIVE:$mint:1"
        assertEquals(Authority.MutateResult.APPLIED, Authority.openPosition(
            idempotencyKey = "O:$pid", positionId = pid, mint = mint, symbol = "X", lane = "EXPRESS", runId = run,
            entryCostSol = .011, openedQtyRaw = BigInteger.ZERO, tokenDecimals = 6, feesSol = 0.0, paperMode = false,
            modeOverride = "live", entryPriceUsd = 4.5e-5, entryPriceSource = "TEST_9747"))
        val owner = Authority.getPosition(pid)!!
        fun bind(p: Authority.Position) = Authority.ensureProtectiveLiveOwnership7807(pid, mint, "X", "EXPRESS",
            BigInteger.valueOf(13_498L), 6, .011, 4.5e-5, "", "WALLET_REHYDRATE_9703", expectedPending9747 = p)
        assertEquals(Authority.ProtectiveOwnership7807.REFUSED, bind(owner.copy()))
        assertSame(owner, Authority.getPosition(pid))
        assertEquals(Authority.ProtectiveOwnership7807.ATTACHED_TO_EXISTING_ROW, bind(owner))
        assertEquals(Authority.ProtectiveOwnership7807.REFUSED, bind(owner))
        assertEquals(BigInteger.valueOf(13_498L), Authority.getPosition(pid)!!.remainingQtyRaw)
    }

    @Test fun aGuardedReservationCanBeSoldAndTheBuyProofStillCompletesIt() {
        val mint = "HeldLot9703$run"; val pid = "LIVE:$mint:1"
        assertEquals(Authority.MutateResult.APPLIED, Authority.openPosition(
            idempotencyKey = "O:$pid", positionId = pid, mint = mint, symbol = "X", lane = "EXPRESS", runId = run,
            entryCostSol = .011, openedQtyRaw = BigInteger.ZERO, tokenDecimals = 6, feesSol = 0.0, paperMode = false,
            modeOverride = "live", entryPriceUsd = 4.5e-5, entryPriceSource = "TEST_9703"))
        Authority.ensureProtectiveLiveOwnership7807(pid, mint, "X", "EXPRESS", BigInteger.valueOf(13_498L), 6, .011, 4.5e-5, "",
            "WALLET_REHYDRATE_9703")
        val guarded = Authority.getPosition(pid)!!
        assertEquals(Authority.Lifecycle.QUARANTINED, guarded.lifecycle)

        val rebuilt = Position(positionId = pid, qtyToken = .013498, entryPrice = 4.5e-5, entryTime = guarded.openedAtMs, costSol = .011,
            isPaperPosition = false)
        val token = TokenState(mint = mint, symbol = "X").apply { position = rebuilt }
        val captured = VerifiedEntryHandoff9508.installProvisional(token, rebuilt, rebuilt.copy(entryScore = 55.0), pid, "attempt", 1L)
        assertNotNull("the buy's own proof may still complete a guarded reservation", captured)
        assertSame("the guarded row is not replaced by a draft", rebuilt, token.position)

        assertEquals("the stop is no longer refused for a blank id", PositionStateLedger6454.ReserveResult.RESERVED,
            PositionStateLedger6454.reserveTerminalSell(pid, "EXPRESS_TRAILING_STOP"))
    }

    @Test fun theSaleRebuiltFromTheWalletCarriesTheLot() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val body = ex.substringAfter("private fun rehydratePositionFromWallet(").substringBefore("private fun rehydratePositionFromSubTraders(")
        val claim = body.indexOf("HeldLotOwner9703.claim(mint, ts.symbol, entry)")
        assertTrue(claim in 0 until body.indexOf("positionId     = owner9703?.positionId ?: ts.position.positionId"))
        assertTrue(body.contains("entryTime      = owner9703?.openedAtMs"))
    }
}
