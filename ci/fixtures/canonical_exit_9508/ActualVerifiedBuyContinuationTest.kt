package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Canonical
import com.lifecyclebot.engine.truth.EntryReceipt8500
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Runs source-extracted Executor accounting, promotion and post-promotion continuation, with observable I/O sinks. */
class ActualVerifiedBuyContinuationTest {
    private val mint = "fixture-mint"
    private val first = "LIVE:fixture-mint:entry-A"
    private val second = "LIVE:fixture-mint:entry-B"
    private data class Fixture(val token: TokenState, val receipt: VerifiedEntryHandoff9508.Receipt,
        val captured: VerifiedEntryHandoff9508.Captured, val row: Canonical.Position)

    @Before fun reset() {
        ContinuationProbe.reset(); ContinuationJournal.reset()
        Canonical.rows = emptyList(); Canonical.getHook = null
        BotService.status.tokens.clear(); CanonicalBuyFillRegistry.fills.clear(); EntryReceipt8500.open.clear()
        HostWalletTokenTracker.opened = true
    }

    @Test fun failedVerificationCannotDiscardAnotherLotOrFundedInventory() {
        val pending = Aate9508CanonicalExitProjectionTest().row(id = first, original = 0L,
            lifecycle = Canonical.Lifecycle.PENDING_ENTRY)
        val draft = Position(positionId = first, pendingVerify = true, isPaperPosition = false)
        val token = TokenState(mint = mint, symbol = "FIXTURE", position = draft)
        val cap = requireNotNull(VerifiedEntryHandoff9508.capture(token, first, "A", 11L))
        fun preserve() {
            val before = token.position
            assertFalse(VerifiedBuyContinuation9508.clearFailedDraft(token, cap))
            assertSame(before, token.position)
        }
        preserve()
        for (row in listOf(pending.copy(mode="paper"), pending.copy(mint="other"),
            pending.copy(remainingQtyRaw=BigInteger.ONE), pending.copy(lifecycle=Canonical.Lifecycle.CLOSED),
            pending.copy(lifecycle=Canonical.Lifecycle.OPEN), pending.copy(lifecycle=Canonical.Lifecycle.QUARANTINED),
            pending.copy(lifecycle=Canonical.Lifecycle.PARTIALLY_CLOSED))) {
            Canonical.rows = listOf(row)
            preserve()
        }
        Canonical.rows = listOf(pending)
        token.position = draft.copy(positionId = second)
        preserve()
        token.position = draft.copy()
        preserve()
        token.position = draft
        BotService.status.tokens[mint] = token.copy()
        preserve()
        BotService.status.tokens[mint] = token
        assertTrue(VerifiedBuyContinuation9508.clearFailedDraft(token, cap))
        assertFalse(token.position.pendingVerify)
        preserve()
    }

    private fun fixture(guideQty: Double = 1000.0): Fixture {
        val row = Aate9508CanonicalExitProjectionTest().row(id = first)
        val token = TokenState(mint = mint, symbol = "FIXTURE", position = Position(positionId = first,
            qtyToken = guideQty, entryPrice = .001, entryTime = 1000L, costSol = .07,
            isPaperPosition = false, pendingVerify = true, tradingMode = "EXPRESS",
            entryPolicySnapshot = "exact-entry-A", entryMcap = 10_000.0, entryTakeProfitPct = 75.0))
        val capture = requireNotNull(VerifiedEntryHandoff9508.capture(token, first, "attempt-A", 11L))
        val receipt = VerifiedEntryHandoff9508.Receipt(mint, false, "attempt-A", 11L).also {
            it.recordCommitted(first, mint, false, 11L)
        }
        Canonical.rows = listOf(row)
        token.position = requireNotNull(CanonicalExitProjection9508.project(mint, token.position, row)).copy(
            highestPrice = .009, peakGainPct = 350.0, profitLocked = true, profitLockedSol = .01,
            catastropheStrike6904 = true, lastTickFloorBreach = true)
        BotService.status.tokens[mint] = token
        ContinuationProbe.monitored = token
        return Fixture(token, receipt, capture, row)
    }

    private fun close(f: Fixture) {
        Canonical.rows = listOf(f.row.copy(lifecycle = Canonical.Lifecycle.CLOSED,
            remainingQtyRaw = BigInteger.ZERO, soldCostBasisSol = f.row.entryCostSol))
        f.token.position = f.token.position.copy(qtyToken = 0.0, costSol = 0.0)
    }

    private fun reenter(f: Fixture): Position {
        val newRow = f.row.copy(positionId = second, openedAtMs = 9000L, entryPriceUsd = .9, entryCostSol = .8)
        Canonical.rows = listOf(f.row.copy(lifecycle = Canonical.Lifecycle.CLOSED, remainingQtyRaw = BigInteger.ZERO), newRow)
        val replacement = Position(positionId = second, qtyToken = 888.0, costSol = .8, entryPrice = .9,
            entryTime = 9000L, tradingMode = "MOONSHOT", entryPolicySnapshot = "different-entry-B",
            highestPrice = 4.0, profitLocked = true, isPaperPosition = false)
        f.token.position = replacement
        CanonicalBuyFillRegistry.fills[mint] = CanonicalBuyFillRegistry.CanonicalBuyFill(mint, 888.0, 6,
            .8 / 888.0, .9, .8, 9000L, "signature-B", 0, "MOONSHOT")
        return replacement
    }

    private fun currentCalls() = ContinuationProbe.calls.filter {
        it.endsWith("-current") || it == "attempt-monitoring" || it == "edge-entry" || it == "entry-learning" ||
            it == "liquidity-entry" || it == "lifecycle-executed" || it == "latest-fill-persist"
    }

    private fun assertAccounted(f: Fixture) {
        val trade = ContinuationProbe.trades.single()
        assertEquals(first, trade.positionId); assertEquals("exact-signature-A", trade.sig)
        assertEquals(f.row.entryPriceUsd, trade.price, 0.0); assertEquals(.05, trade.sol, 0.0)
        assertEquals(f.row.openedAtMs, trade.entryTsMs); assertEquals(1000.0, trade.entryQtyToken, 0.0)
        assertEquals(BigInteger.valueOf(1_000_000_000L), trade.entryRawQty)
        val journalPosition = ContinuationProbe.journalPositions.single()
        assertEquals("exact-entry-A", journalPosition.entryPolicySnapshot)
        assertEquals(first, journalPosition.positionId); assertEquals(1000.0, journalPosition.qtyToken, 0.0)
        assertEquals(.05, journalPosition.costSol, 0.0)
        assertTrue(ContinuationProbe.calls.contains("fee:$first:exact-signature-A:0.05"))
        assertTrue(ContinuationProbe.calls.contains("immutable6386:exact-signature-A"))
        assertTrue(ContinuationProbe.calls.contains("receipt:$first"))
        assertTrue(EntryReceipt8500.open.containsKey("pid:$first"))
        assertTrue(ContinuationProbe.calls.contains("event:2000:50000000"))
        assertTrue(ContinuationProbe.calls.contains("portfolio-event:2000:50000000"))
        assertEquals("exact-signature-A|0.05|1000.0|0.002|2000", ContinuationProbe.exactLots.single())
    }

    @Test fun sameLotContinuesTrackingAndKeepsMutableExitState() {
        val f = fixture(); val before = f.token.position
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f)
        assertTrue(currentCalls().containsAll(listOf("tracker-current", "native-current", "persist-current",
            "portfolio-current", "checkpoint-current", "quantity-current")))
        assertEquals(before.highestPrice, f.token.position.highestPrice, 0.0)
        assertEquals(before.peakGainPct, f.token.position.peakGainPct, 0.0)
        assertTrue(f.token.position.profitLocked && f.token.position.catastropheStrike6904 && f.token.position.lastTickFloorBreach)
    }

    @Test fun closedLotKeepsFillJournalFeeAndReceiptWithoutReopeningAnything() {
        val f = fixture(); close(f)
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f); assertTrue(currentCalls().toString(), currentCalls().isEmpty())
        assertEquals(0.0, f.token.position.qtyToken, 0.0)
        assertNull(CanonicalBuyFillRegistry.fills[mint])
    }

    @Test fun laterEntryKeepsItsPositionAndLatestFillWhileOldSignatureAccounts() {
        val f = fixture(); val replacement = reenter(f)
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f); assertSame(replacement, f.token.position)
        assertEquals("signature-B", CanonicalBuyFillRegistry.fills[mint]?.buySignature)
        assertTrue(currentCalls().toString(), currentCalls().isEmpty())
    }

    @Test fun closeDuringImmutableLedgerWriteStillRunsAccountingAndSkipsLaterCurrentSinks() {
        val f = fixture()
        ContinuationProbe.hook = { if (it == "fill-ledger") close(f) }
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f)
        val afterClose = ContinuationProbe.calls.dropWhile { it != "fill-ledger" }.drop(1)
        assertFalse(afterClose.any { it.endsWith("-current") })
        assertEquals(0.0, f.token.position.qtyToken, 0.0)
    }

    @Test fun reentryDuringFeeAccountingCannotRedirectRemainingCallbacks() {
        val f = fixture(); var replacement: Position? = null
        ContinuationProbe.hook = { if (it.startsWith("fee:")) replacement = reenter(f) }
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f); assertSame(replacement, f.token.position)
        val afterFee = ContinuationProbe.calls.dropWhile { !it.startsWith("fee:") }.drop(1)
        assertFalse(afterFee.any { it.endsWith("-current") })
        assertEquals("signature-B", CanonicalBuyFillRegistry.fills[mint]?.buySignature)
    }

    @Test fun reentryDuringReceiptDiskReadKeepsExactReceiptAndStopsLaterInventoryUpdates() {
        val f = fixture(); var replacement: Position? = null
        ContinuationProbe.hook = { if (it == "receipt-restore") replacement = reenter(f) }
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f); assertSame(replacement, f.token.position)
        val afterRead = ContinuationProbe.calls.dropWhile { it != "receipt-restore" }.drop(1)
        assertFalse(afterRead.any { it.endsWith("-current") })
    }

    @Test fun partialLotAccountsOriginalFillWithoutRestoringSoldQuantity() {
        val f = fixture()
        val partial = f.row.copy(lifecycle = Canonical.Lifecycle.PARTIALLY_CLOSED,
            remainingQtyRaw = BigInteger.valueOf(250_000_000L), soldCostBasisSol = .0375)
        Canonical.rows = listOf(partial)
        f.token.position = requireNotNull(CanonicalExitProjection9508.project(mint, f.token.position, partial))
        val peak = f.token.position.highestPrice
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f)
        assertEquals(250.0, f.token.position.qtyToken, 0.0); assertEquals(75.0, f.token.position.partialSoldPct, 0.0)
        assertEquals(peak, f.token.position.highestPrice, 0.0)
        assertFalse(ContinuationProbe.calls.any { it in setOf("tracker-current", "quantity-current", "portfolio-current", "checkpoint-current") })
    }

    @Test fun differentRegisteredTokenOwnerIsNotReplacedByTheOldCallback() {
        val f = fixture()
        val different = f.token.copy(position = f.token.position.copy(positionId = second))
        BotService.status.tokens[mint] = different
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f); assertSame(different, BotService.status.tokens[mint]); assertTrue(currentCalls().isEmpty())
    }

    @Test fun paperPositionWithSameTextualIdCannotReceiveLiveTracking() {
        val f = fixture(); f.token.position = f.token.position.copy(isPaperPosition = true)
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f); assertTrue(currentCalls().isEmpty()); assertTrue(f.token.position.isPaperPosition)
    }

    @Test fun frozenDraftNegativeControlLosesAccountingAndRunsStaleTrackerAfterClose() {
        val f = fixture(); close(f)
        assertTrue(DraftContinuationHarness(f.token, f.receipt, f.captured).run())
        assertTrue(ContinuationProbe.trades.isEmpty()); assertTrue(ContinuationProbe.exactLots.isEmpty())
        assertFalse(ContinuationProbe.calls.contains("draft-accounting"))
        assertTrue(ContinuationProbe.calls.contains("tracker-current"))
        assertTrue(ContinuationProbe.calls.contains("checkpoint-current"))
    }

    @Test fun latestCachePredicateIsReadAtTheWriteAndDoesNotCancelImmutableLot() {
        val f = fixture(); reenter(f)
        val incoming = CanonicalBuyFillRegistry.CanonicalBuyFill(mint, 1000.0, 6, .00005, .002, .05,
            2000L, "exact-signature-A", 0, "EXPRESS")
        var checked = 0
        CanonicalBuyFillRegistry.record(incoming) { checked++; false }
        assertEquals(1, checked); assertEquals("signature-B", CanonicalBuyFillRegistry.fills[mint]?.buySignature)
        assertTrue(ContinuationProbe.calls.contains("immutable6386:exact-signature-A"))
        assertFalse(ContinuationProbe.calls.contains("latest-fill-persist"))
    }

    @Test fun actualDirectGateStillCompletesAfterSameLotProjectionClearsPendingFlag() {
        val f = fixture(); assertFalse(f.token.position.pendingVerify)
        assertEquals(true, CurrentContinuationHarness(f.token, f.receipt, f.captured).runDirect())
        assertAccounted(f)
    }

    @Test fun actualDirectGateRejectsForeignReplacementAndUnprovenRecoveredId() {
        val f = fixture(); reenter(f)
        assertNull(CurrentContinuationHarness(f.token, f.receipt, f.captured).runDirect())
        assertTrue(ContinuationProbe.trades.isEmpty())
        f.token.position = f.token.position.copy(positionId = "unproven-recovered-ID", pendingVerify = false)
        assertFalse(VerifiedBuyContinuation9508.ownsProofCompletion(f.token, f.captured))
    }
    @Test fun originalGuideQuantityRepairsOnlyItsExactPriorJournalRowAfterProjection() {
        val f = fixture(guideQty = 10.0)
        val own = com.lifecyclebot.data.Trade(side = "BUY", mode = "live", sol = .05, price = .002,
            ts = 2000L, sig = "exact-signature-A", mint = mint, positionId = first,
            entryQtyToken = 10.0, remainingQtyToken = 5.0, entryDecimals = 4)
        val later = own.copy(ts = 9000L, sig = "signature-B", positionId = second, entryQtyToken = 888.0)
        ContinuationJournal.trades.addAll(listOf(own, later))
        assertEquals(1000.0, f.token.position.qtyToken, 0.0)
        assertTrue(CurrentContinuationHarness(f.token, f.receipt, f.captured).run())
        assertAccounted(f)
        assertEquals(1000.0, ContinuationJournal.trades[0].entryQtyToken, 0.0)
        assertEquals(500.0, ContinuationJournal.trades[0].remainingQtyToken, 0.0)
        assertEquals(6, ContinuationJournal.trades[0].entryDecimals)
        assertSame(later, ContinuationJournal.trades[1])
        assertEquals(1, ContinuationJournal.queued.size)
        assertTrue(ContinuationJournal.updates.isEmpty())
        ContinuationJournal.drain()
        val update = ContinuationJournal.updates.single()
        assertEquals("ts=? AND mint=? AND side='BUY' AND sig=? AND (position_id=? OR position_id='')", update.where)
        assertEquals(listOf("2000", mint, "exact-signature-A", first), update.arguments)
        assertEquals(1000.0, update.values["entry_qty_token"])
    }

    @Test fun exactBackfillRefusesConflictingPositionAndAllowsLegacyBlankIdOnlyWithExactSignature() {
        val conflicting = com.lifecyclebot.data.Trade(side = "BUY", mode = "live", sol = .05, price = .002,
            ts = 2000L, sig = "exact-signature-A", mint = mint, positionId = second, entryQtyToken = 10.0)
        ContinuationJournal.trades.add(conflicting)
        assertEquals(0, TradeHistoryStore.backfillLastBuyEntryQty6311(mint, 1000.0, 6,
            expectedSignature9508 = "exact-signature-A", expectedPositionId9508 = first))
        assertSame(conflicting, ContinuationJournal.trades.single()); assertTrue(ContinuationJournal.queued.isEmpty())
        val legacy = conflicting.copy(positionId = "")
        ContinuationJournal.trades[0] = legacy
        assertEquals(0, TradeHistoryStore.backfillLastBuyEntryQty6311(mint, 1000.0, 6,
            expectedPositionId9508 = first))
        assertEquals(0, TradeHistoryStore.backfillLastBuyEntryQty6311(mint, 1000.0, 6,
            expectedSignature9508 = "different-signature", expectedPositionId9508 = first))
        assertEquals(1, TradeHistoryStore.backfillLastBuyEntryQty6311(mint, 1000.0, 6,
            expectedSignature9508 = "exact-signature-A", expectedPositionId9508 = first))
        assertEquals(1000.0, ContinuationJournal.trades.single().entryQtyToken, 0.0)
    }

    @Test fun legacyUnscopedBackfillDefaultStillRepairsNewestMintRow() {
        val older = com.lifecyclebot.data.Trade(side = "BUY", mode = "live", sol = .05, price = .002,
            ts = 2000L, sig = "old", mint = mint, positionId = first, entryQtyToken = 10.0)
        val latest = older.copy(ts = 9000L, sig = "latest", positionId = second)
        ContinuationJournal.trades.addAll(listOf(older, latest))
        assertEquals(1, TradeHistoryStore.backfillLastBuyEntryQty6311(mint, 1000.0, 6))
        assertSame(older, ContinuationJournal.trades[0]); assertEquals(1000.0, ContinuationJournal.trades[1].entryQtyToken, 0.0)
        ContinuationJournal.drain()
        assertEquals("ts=? AND mint=? AND side='BUY'", ContinuationJournal.updates.single().where)
        assertEquals(listOf("9000", mint), ContinuationJournal.updates.single().arguments)
    }

    @Test fun accountingAdapterKeepsTypedObservedEvidenceWithoutMutatingRuntime() {
        val f = fixture()
        val runtimePosition = f.token.position
        val chart = com.lifecyclebot.engine.truth.DecisionCharts9097(mint, 100L, 100L, emptyMap())
        val supply = com.lifecyclebot.engine.truth.MintSupply8418.Supply8418(mint, BigInteger.valueOf(1234567L),
            6, 44L, 101L, com.lifecyclebot.engine.truth.MintSupply8418.Source8418.MINT_ACCOUNT)
        val field = com.lifecyclebot.engine.truth.TokenFacts.Field.LIQUIDITY_USD
        val fact = com.lifecyclebot.engine.truth.TokenFacts.Fact(7500.0, "exact-observation", 3, 102L)
        f.token.decisionCharts9097 = chart; f.token.mintSupply8418 = supply; f.token.facts8551[field] = fact
        f.token.buyPressureObservedAtMs8084 = 103L; f.token.priceChangeObservedAtMs8084 = 104L
        f.token.hourChangeObservedAtMs8506 = 105L
        val entry = VerifiedEntryHandoff9508.forSeal(f.captured, f.receipt)
        val copy = VerifiedBuyContinuation9508.accountingToken(f.token, entry, 1000.0, .05)
        assertNotSame(f.token, copy); assertSame(runtimePosition, f.token.position)
        assertSame(chart, copy.decisionCharts9097); assertSame(supply, copy.mintSupply8418)
        assertEquals(f.token.facts8551, copy.facts8551); assertNotSame(f.token.facts8551, copy.facts8551)
        assertEquals(103L, copy.buyPressureObservedAtMs8084); assertEquals(104L, copy.priceChangeObservedAtMs8084)
        assertEquals(105L, copy.hourChangeObservedAtMs8506)
        copy.facts8551.clear(); assertEquals(fact, f.token.facts8551[field])
        assertSame(f.token, BotService.status.tokens[mint])
    }

}
