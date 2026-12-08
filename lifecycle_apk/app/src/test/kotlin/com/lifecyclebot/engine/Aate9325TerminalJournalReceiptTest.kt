package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.WholePositionEconomics7835
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

class Aate9325TerminalJournalReceiptTest {
    private val mint = "synthetic-terminal-9325"
    private val pid = "LIVE:$mint:old-lot"
    private val signature = "synthetic-terminal-signature-9325"
    private val original = BigInteger("10000000")
    private val finalRaw = BigInteger("3750000")

    private fun before() = CanonicalPositionAuthority6441.Position(
        positionId = pid, mode = "live", mint = mint, symbol = "SYNTHETIC", lane = "EXPRESS",
        runId = "fixture", openedAtMs = 1_000L, entryCostSol = 0.08,
        remainingQtyRaw = finalRaw, originalQtyRaw = original, soldCostBasisSol = 0.05,
        realizedPnlSol = 0.02298, realizedProceedsSol = 0.073, feesSol = 0.00042,
        tokenDecimals = 6, lifecycle = CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED,
        lastMutationMs = 2_000L, quarantineReason = "", entryPriceUsd = 0.8,
        entryPriceSource = "CONFIRMED_FILL", entryPoolAddress = "original-pool",
    )

    private fun after(p: CanonicalPositionAuthority6441.Position = before()) = p.copy(
        remainingQtyRaw = BigInteger.ZERO, soldCostBasisSol = p.entryCostSol,
        realizedProceedsSol = p.realizedProceedsSol + 0.039,
        realizedPnlSol = p.realizedPnlSol + 0.039 - (p.entryCostSol - p.soldCostBasisSol) - 0.00061,
        feesSol = p.feesSol + 0.00061,
        lifecycle = CanonicalPositionAuthority6441.Lifecycle.CLOSED, lastMutationMs = 3_000L,
    )

    private fun capture(
        p: CanonicalPositionAuthority6441.Position = before(),
        q: CanonicalPositionAuthority6441.Position = after(p),
        operationId: String = "SELL:$pid:$signature",
    ) = CanonicalPartialReceipt8527.Capture8527().apply { recordApplied8527(p, q, operationId) }

    private fun native() = Position(
        positionId = pid, isPaperPosition = false, entryTime = 1_025L,
        qtyToken = 3.75, costSol = 0.03, entryPrice = 0.8,
        tradingMode = "MOONSHOT", tradingModeEmoji = "fixture",
    )

    private fun create(
        c: CanonicalPartialReceipt8527.Capture8527 = capture(),
        p: Position = native(),
    ) = LiveTerminalJournal9325.create(
        mint, p, 0.039, 1.04, 3_050L, "SYNTHETIC_RUNNER_TRAIL", 0.009, 30.0,
        signature, 0.00001, 0.00899, c,
    )

    private fun fallback() = create(CanonicalPartialReceipt8527.Capture8527())

    @Test fun terminalAfterTwoPartialsConservesOriginalRawAndSliceBasis() {
        val t = create()
        assertEquals(original, t.entryRawQty)
        assertEquals(finalRaw, t.canonicalConsumedRaw)
        assertEquals(BigInteger.ZERO, t.remainingRawQty)
        assertEquals(original, BigInteger("2500000") + BigInteger("3750000") + t.canonicalConsumedRaw)
        assertEquals(10.0, t.entryQtyToken, 0.0)
        assertEquals(3.75, t.soldQtyToken, 0.0)
        assertEquals(0.0, t.remainingQtyToken, 0.0)
        assertEquals(0.03, t.entryCostSol, 1e-12)
        assertEquals(0.03, t.soldCostBasisSol, 1e-12)
        assertEquals(0.039, t.grossProceedsSol, 0.0)
        assertEquals(0.009, t.pnlSol, 1e-12)
        assertEquals(30.0, t.pnlPct, 1e-9)
        assertEquals(0.032, 0.026 + 0.047 + t.sol - 0.08, 1e-12)
    }

    @Test fun journalKeepsOriginalOwnerAndExactEntryClockAcrossNativePromotion() {
        val t = create()
        assertEquals("EXPRESS", t.tradingMode)
        assertEquals(1_000L, t.entryTsMs)
        assertEquals(0.8, t.entryPriceSnapshot, 0.0)
        assertEquals("original-pool", t.entryPoolAddress)
        assertEquals("CONFIRMED_FILL", t.entryPriceSource)
        assertEquals(pid, t.positionId)
        assertEquals(signature, t.sig)
        assertEquals("SELL:$pid:$signature", t.operationId)
        assertEquals("CHAIN_SELL_8422|$mint|$signature", t.economicEventId)
        assertEquals("LIVE_FINALIZED", t.proofState)
    }

    @Test fun terminalKeepsExactIntegerUnitsBeyondDoublePrecision() {
        val raw = BigInteger("12345678901234567")
        val p = before().copy(originalQtyRaw = raw, remainingQtyRaw = raw, soldCostBasisSol = 0.0,
            quantityScale = 9, tokenDecimals = 9)
        val t = create(capture(p))
        assertEquals(raw, t.entryRawQty)
        assertEquals(raw, t.canonicalConsumedRaw)
        assertEquals(9, t.tokenDecimals)
        assertEquals(0.08, t.soldCostBasisSol, 0.0)
    }

    @Test fun saleFeeIsNotBookkeptAgainAndWholeReturnIncludesPriorPartialFees() {
        val t = create()
        assertEquals(0.00001, t.feeSol, 0.0)
        assertEquals(0.00899, t.netPnlSol, 1e-12)
        // Executor.recordTrade's existing 0.0006 performance-fee handoff then applies once.
        assertEquals(capture().receipt!!.realizedPnlSol, t.netPnlSol - 0.0006, 1e-12)
        val whole = WholePositionEconomics7835.from(after())
        assertEquals(0.032, whole.grossSol, 1e-12)
        assertEquals(0.03097, whole.netSol, 1e-12)
        assertEquals(38.7125, whole.returnPct, 1e-9)
    }

    @Test fun staleNativeCostAndQuantityDoNotOverwriteSettledSlice() {
        val t = create(p = native().copy(costSol = 0.08, qtyToken = 10.0))
        assertEquals(0.03, t.entryCostSol, 1e-12)
        assertEquals(3.75, t.soldQtyToken, 0.0)
        assertEquals(0.009, t.pnlSol, 1e-12)
        assertEquals(30.0, t.pnlPct, 1e-9)
    }

    @Test fun unknownCanonicalEntryPriceDoesNotDiscardVerifiedRawReceipt() {
        val p = before().copy(entryPriceUsd = 0.0, entryPriceSource = "")
        val t = create(capture(p))
        assertEquals(finalRaw, t.canonicalConsumedRaw)
        assertEquals(0.0, t.entryPriceSnapshot, 0.0)
        assertEquals("", t.entryPriceSource)
        assertTrue(LiveTerminalJournal9325.hasAppliedTerminalWitness(t))
    }

    @Test fun noAppliedReceiptPreservesLegacyFallbackWithoutInventingRaw() {
        val t = fallback()
        assertEquals(BigInteger.ZERO, t.entryRawQty)
        assertEquals(BigInteger.ZERO, t.canonicalConsumedRaw)
        assertEquals(-1, t.tokenDecimals)
        assertEquals("", t.operationId)
        assertEquals(0.0, t.grossProceedsSol, 0.0)
        assertEquals("MOONSHOT", t.tradingMode)
        assertEquals(0.00899, t.netPnlSol, 0.0)
        assertFalse(LiveTerminalJournal9325.hasAppliedTerminalWitness(t))
    }

    @Test fun wrongSignatureOrBlankIdentityCannotBorrowAnotherReceipt() {
        val c = capture()
        for (t in listOf(fallback().copy(sig = "other"), fallback().copy(sig = ""),
            fallback().copy(positionId = ""), fallback().copy(mint = ""))) {
            assertNull(LiveTerminalJournal9325.project(t, c.receipt, c.afterPosition))
        }
        assertNull(LiveTerminalJournal9325.project(fallback(),
            capture(operationId = "SELL:$pid:other").receipt, after()))
    }

    @Test fun sameMintReplacementOrWrongMintCannotStealOldLotsReceipt() {
        val c = capture()
        assertNull(LiveTerminalJournal9325.project(fallback().copy(positionId = "LIVE:$mint:new-lot"), c.receipt, c.afterPosition))
        assertNull(LiveTerminalJournal9325.project(fallback().copy(mint = "different-mint"), c.receipt, c.afterPosition))
        assertNull(LiveTerminalJournal9325.project(fallback(), c.receipt, after().copy(positionId = "LIVE:$mint:new-lot")))
        assertNull(LiveTerminalJournal9325.project(fallback(), c.receipt, after().copy(openedAtMs = 4_000L)))
    }

    @Test fun paperAndPartialTransitionsCannotBecomeTerminalLiveProof() {
        val p = before().copy(mode = "paper")
        assertNull(LiveTerminalJournal9325.project(fallback(), capture(p).receipt, after(p)))
        val b = before()
        val partial = b.copy(remainingQtyRaw = BigInteger("1000000"), soldCostBasisSol = 0.072,
            lifecycle = CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)
        assertNull(LiveTerminalJournal9325.project(fallback(), capture(b, partial).receipt, partial))
        assertEquals(BigInteger.ZERO, create(p = native().copy(isPaperPosition = true)).canonicalConsumedRaw)
    }

    @Test fun invalidCostsOrScaleCannotCreateRawJournalAuthority() {
        val c = capture()
        for (t in listOf(fallback().copy(sol = Double.NaN), fallback().copy(sol = -1.0),
            fallback().copy(feeSol = Double.POSITIVE_INFINITY), fallback().copy(feeSol = -0.1))) {
            assertNull(LiveTerminalJournal9325.project(t, c.receipt, c.afterPosition))
        }
        val p = before().copy(quantityScale = -1)
        assertNull(LiveTerminalJournal9325.project(fallback(), capture(p).receipt, after(p)))
        assertNull(LiveTerminalJournal9325.project(fallback(), c.receipt, after().copy(soldCostBasisSol = 0.07)))
    }

    @Test fun signedZeroProceedsIsRetainedAsAnActualLoss() {
        val p = before()
        val q = after(p).copy(realizedProceedsSol = p.realizedProceedsSol,
            realizedPnlSol = p.realizedPnlSol - 0.03 - 0.00061)
        val c = capture(p, q)
        val t = requireNotNull(LiveTerminalJournal9325.project(fallback().copy(sol = 0.0), c.receipt, c.afterPosition))
        assertEquals(0.0, t.grossProceedsSol, 0.0)
        assertEquals(-0.03, t.pnlSol, 1e-12)
        assertEquals(-100.0, t.pnlPct, 1e-9)
    }

    @Test fun cashMustBelongToTheSameAppliedTerminalTransition() {
        val c = capture()
        assertNull(LiveTerminalJournal9325.project(fallback().copy(sol = 0.39), c.receipt, c.afterPosition))
        val badCash = after().copy(realizedProceedsSol = Double.NaN)
        assertNull(LiveTerminalJournal9325.project(fallback(), capture(q = badCash).receipt, badCash))
        val badPnl = after().copy(realizedPnlSol = 999.0)
        assertNull(LiveTerminalJournal9325.project(fallback(), capture(q = badPnl).receipt, badPnl))
        assertNull(LiveTerminalJournal9325.project(fallback().copy(feeSol = 0.1), c.receipt, c.afterPosition))
    }

    @Test fun laterMintBuyCannotOverwriteAppliedOldLotEntry() {
        val fill = CanonicalBuyFillRegistry.CanonicalBuyFill(mint, 999.0, 9, 1.0, 100.0,
            999.0, 9_000L, "", 0, "CORE")
        CanonicalBuyFillRegistry.record(fill)
        try {
            assertNull(LiveTerminalJournal9325.legacyMintFill(create()))
            assertEquals(fill, LiveTerminalJournal9325.legacyMintFill(fallback()))
        } finally { CanonicalBuyFillRegistry.clear(mint, "9325-test-complete") }
    }

    @Test fun repeatedProjectionKeepsTheOneChainEconomicIdentity() {
        val first = create()
        val again = create()
        assertEquals(first, again)
        assertEquals(TradeHistoryStore.liveSellKey8422(first), TradeHistoryStore.liveSellKey8422(again))
        assertEquals("CHAIN_SELL_8422|$mint|$signature", TradeHistoryStore.liveSellKey8422(first))
    }

    @Test fun actualExecutorHandsTheAppliedCaptureToItsTerminalFallback() {
        val source = sequenceOf("src/main/kotlin/com/lifecyclebot/engine/Executor.kt",
            "app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt",
            "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt")
            .map(::File).first { it.isFile }.readText()
        val start = source.indexOf("val trade = LiveTerminalJournal9325.create(")
        assertTrue(start >= 0)
        val terminal = source.substring(start, source.indexOf("recordTrade(ts, trade)", start))
        assertTrue(terminal.contains("capture = nativeCompletion8527"))
        assertTrue(terminal.contains("position = pos"))
        assertTrue(terminal.contains("proceedsSol = solBack"))
        assertTrue(terminal.contains("signature = sig"))
        assertTrue(source.contains("val fill6320 = LiveTerminalJournal9325.legacyMintFill(tradeWithMint)"))
    }
}
