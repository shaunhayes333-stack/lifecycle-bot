package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.AccountingCorrection9865
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.ResidualJournalProjection9865
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

class Aate9865AccountingCorrectionTest {
    private val mint = "mint-exact-9865"
    private val pid = "PAPER:9865:exact"
    private val qty = BigInteger.valueOf(1000L)
    private val closed = CanonicalPositionAuthority6441.Position(
        positionId = pid, mode = "paper", mint = mint, symbol = "TEST", lane = "MOONSHOT", runId = "9865",
        openedAtMs = 1000L, entryCostSol = 0.2, remainingQtyRaw = BigInteger.ZERO, originalQtyRaw = qty,
        soldCostBasisSol = 0.2, realizedPnlSol = 0.3, realizedProceedsSol = 0.5,
        feesSol = 0.006, tokenDecimals = 6, quantityScale = 6,
        lifecycle = CanonicalPositionAuthority6441.Lifecycle.CLOSED, lastMutationMs = 3000L,
        quarantineReason = "", entryPriceUsd = 1.0,
    )
    private val buy = Trade("BUY", "paper", 0.2, 1.0, 1000L, mint = mint, positionId = pid,
        feeSol = 0.001, economicEventId = "buy", entryRawQty = qty, tokenDecimals = 6, entryCostSol = 0.2)
    private val part = Trade("PARTIAL_SELL", "paper", 0.3, 2.0, 2000L, reason = "RUNNER_RUNG_T1",
        mint = mint, positionId = pid, feeSol = 0.003, economicEventId = "partial",
        canonicalConsumedRaw = BigInteger.valueOf(400L), soldCostBasisSol = 0.08,
        grossProceedsSol = 0.3, tokenDecimals = 6, partialSequence = 1L)
    private val correction = Trade("SELL", "paper", 0.2, 0.0, 3000L, reason = "JOURNAL_REBUILT_FROM_CANONICAL_8585",
        pnlSol = 0.078, pnlPct = 65.0, netPnlSol = 0.078, feeSol = 0.002,
        mint = mint, positionId = pid, entryPriceSnapshot = 1.0, entryCostSol = 0.12, soldCostBasisSol = 0.12,
        canonicalConsumedRaw = BigInteger.valueOf(600L), tokenDecimals = 6, grossProceedsSol = 0.2,
        economicEventId = "REBUILT7360CANON8585:$pid:r600:b120000000", proofState = AccountingCorrection9865.PAPER_PROOF)

    @Test fun canonicalTotalsDoNotCreditAlreadyJournalledPartialsOrChargeBuyFeeAgain() {
        val result = requireNotNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(600L), 0.12, listOf(buy), listOf(part)))
        assertEquals(0.2, result.gross, 1e-12)
        assertEquals(0.002, result.fees, 1e-12)
        // Exact retained cash path: debit entry, credit each exit once.
        assertEquals(0.294, -buy.sol - buy.feeSol + part.sol - part.feeSol + result.gross - result.fees, 1e-12)
    }

    @Test fun missingOrChangedLineageCannotBeInvented() {
        assertNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(600L), 0.12, emptyList(), listOf(part)))
        assertNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(600L), 0.12, listOf(buy.copy(entryRawQty = BigInteger.ONE)), listOf(part)))
        assertNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(600L), 0.12, listOf(buy), listOf(part.copy(positionId = "other"))))
        assertNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(600L), 0.12, listOf(buy), listOf(part.copy(tokenDecimals = 9))))
        assertNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(600L), 0.12, listOf(buy), listOf(part, part)))
        assertNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(599L), 0.12, listOf(buy), listOf(part)))
        assertNull(ResidualJournalProjection9865.remainder(closed, BigInteger.valueOf(600L), 0.12, listOf(buy), listOf(part.copy(grossProceedsSol = 0.51))))
    }

    @Test fun correctionKeepsCashArithmeticButHasNoStrategyFillOrCollateralMintExclusion() {
        assertTrue(AccountingCorrection9865.projectedPaperClose(correction))
        assertFalse(AccountingCorrection9865.projectedPaperClose(correction.copy(economicEventId = "actual-sale")))
        assertFalse(AccountingCorrection9865.projectedPaperClose(correction.copy(netPnlSol = 1.0)))
        assertFalse(AccountingCorrection9865.projectedPaperClose(correction.copy(price = 1.0)))
        assertFalse(LearningPnlSanitizer.inspectTrade(correction, emit = false).ok)
        assertTrue(LearningPnlSanitizer.inspectAccountingTrade8167(correction, emit = false).ok)
        val next = correction.copy(positionId = "PAPER:9865:new", reason = "RUNNER_STOP_LOSS",
            economicEventId = "actual-next-sale", price = 0.4, proofState = "PAPER_SIMULATED")
        val original = correction.copy(reason = "RUNNER_STOP_LOSS", economicEventId = "real-old-sale",
            proofState = "PAPER_SIMULATED", price = 0.4)
        assertEquals(listOf(next), AccountingCorrection9865.strategyRows(listOf(part, correction, original, next)))
        assertFalse(AccountingCorrection9865.isCorrection(next))
        assertTrue(AccountingCorrection9865.isCorrection("CLOSED_BALANCE_ZERO_UNATTRIBUTED", "unmatched"))
        assertTrue(AccountingCorrection9865.isCorrection("legacy", "PAPER6619:ORPHAN_REFUND:p"))
        assertTrue(AccountingCorrection9865.isCorrection("ORPHANED_LOT_WRITTEN_OFF_8765", "legacy"))
    }

    @Test fun correctionBoundaryWiringDoesNotPromoteNewOutcomes() {
        val store = File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val replay = File("src/main/kotlin/com/lifecyclebot/engine/truth/JournalEconomicReplay6619.kt").readText()
        assertTrue(replay.contains("ResidualJournalProjection9865.remainder(pos, openRaw, openBasis, positionBuys"))
        assertTrue(replay.contains("price = 0.0, // Canonical wallet economics"))
        assertTrue(store.contains("AccountingCorrection9865.isCorrection(trade)"))
        assertTrue(store.contains("AccountingCorrection9865.projectedPaperClose(trade)"))
        assertTrue(store.contains("if (!historicalProjection9528) CanonicalOutcomeBus.publishFromLegacyTrade(tradeToStore)"))
        assertTrue(store.contains("JOURNAL_ACCOUNTING_PROJECTION_DURABLE_9865"))
    }
}
