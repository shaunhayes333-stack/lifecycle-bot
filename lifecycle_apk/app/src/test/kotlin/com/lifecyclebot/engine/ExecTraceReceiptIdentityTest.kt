package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464.Buy
import com.lifecyclebot.engine.truth.EconomicEventSchema6464.Sell
import com.lifecyclebot.engine.truth.ExecTrace9087
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class ExecTraceReceiptIdentityTest {
    private val mint = "MintA"
    private fun leg(side: String, sig: String = "AA", at: Long = 4000L) =
        ExecTrace9087.Leg9087(side, mint, "A", "test", 3000, 2.0, 0, 3000, 0).also {
            it.confirmMs = at
            it.confirmedSignature9278 = sig
        }
    private val b = Buy(1000L, "live", "lot", mint, "A", "buy_live_tx_BB", 0.04, 0.001, BigInteger.TEN, 0.25)
    private val p = Sell(4001L, "live", "lot", mint, "A", "receipt1", true, BigInteger.ONE, 0.004,
        0.005, 0.001, 0.004, 0.001, 25.0, BigInteger.valueOf(9), 0.036, confirmedSignature8422 = "AA")
    private val f = p.copy(atMs = 5000, idempotencyKey = "receipt2", confirmedSignature8422 = "AB",
        partial = false, soldQty = BigInteger.valueOf(9), remainingQty = BigInteger.ZERO, remainingCostBasisSol = 0.0,
        allocatedCostBasisSol = 0.036, grossProceedsSol = 0.05, netProceedsSol = 0.049)
    @Test fun unknownSaleCannotTakeANearbyPartialOrFinal() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL", "AAx"), listOf(b, p, f)))
    }
    @Test fun missingBuyCannotBorrowANearbyFill() {
        assertNull(ExecTrace9087.buyMoney9607(leg("BUY", "other"), listOf(b)))
    }
    @Test fun substringIsNotASignature() {
        assertNull(ExecTrace9087.buyMoney9607(leg("BUY", "B", 900000), listOf(b)))
    }
    @Test fun paperCannotOwnASignedLiveSale() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL"), listOf(b, p.copy(mode = "paper"))))
    }
    @Test fun disputedOwnershipHasNoWinnerInEitherOrder() {
        val rows = listOf(b, p, p.copy(positionId = "another"))
        for (order in listOf(rows, rows.reversed())) assertNull(ExecTrace9087.sellMoney9607(leg("SELL"), order))
    }
    @Test fun aBlankPositionCannotPoolOthers() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL"), listOf(b.copy(positionId = ""), p.copy(positionId = ""))))
    }
    @Test fun aBlankSignatureCannotProveASale() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL", ""), listOf(b, p)))
    }
    @Test fun anUnconfirmedSaleCannotShowConfirmedMoney() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL", at = 0), listOf(b, p)))
    }
    @Test fun repeatedPartialCannotDoubleAFinal() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL", "AB"), listOf(b, p, p.copy(idempotencyKey = "fork"), f)))
    }
    @Test fun concurrentFinalCannotConvertAPartialIntoAClosedPosition() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL"), listOf(b, p, f.copy(atMs = p.atMs))))
    }
    @Test fun invalidFeesAreNotFree() {
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL"), listOf(b, p.copy(exitFeesSol = -0.1))))
    }
    @Test fun mixedScaleEntryCannotBeWeightedByRawInteger() {
        val more = b.copy(idempotencyKey = "buy_live_tx_BC", atMs = 2000, quantityScale = 6)
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL"), listOf(b, more, p)))
    }
    @Test fun paperWithSameLotIdCannotChangeTotals() {
        val money = ExecTrace9087.sellMoney9607(leg("SELL"), listOf(b, b.copy(mode = "paper"), p))!!
        assertEquals(0.041, money.entryCostSol, 1e-10)
    }
    @Test fun distinctSigsWithSameReceiptKeyAreDisputed() {
        val newer = f.copy(positionId = "next", atMs = 4100L, confirmedSignature8422 = "CC")
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL", "AB"), listOf(newer, f.copy(atMs = 190000L), p, b)))
    }
    @Test fun foreignMintClaimStillDisputesSignature() {
        val foreign = p.copy(positionId = "otherLot", mint = "MintB", idempotencyKey = "receipt5")
        assertNull(ExecTrace9087.sellMoney9607(leg("SELL"), listOf(p, foreign)))
    }
    @Test fun aLegacyPriceCannotCarryCash() {
        val price = ExecTrace9087.buyMoney9607(leg("BUY", ""), listOf(b))!!
        assertEquals(b.fillPrice, price.entryPriceUsd, 1e-12)
        assertTrue(price.entryCostSol.isNaN())
        assertNull(ExecTrace9087.buyMoney9607(leg("BUY", ""), listOf(b, b.copy(positionId = "other"))))
    }
    @Test fun aDelayedSignatureWinsOverANearbyDifferentReentry() {
        val newer = f.copy(positionId = "next", atMs = 4100L, confirmedSignature8422 = "CC", idempotencyKey = "receipt3")
        val rows = listOf(newer, f.copy(atMs = 190000L), p, b)
        val sold = ExecTrace9087.sellMoney9607(leg("SELL", "AB"), rows)!!
        assertEquals(0.055, sold.realizedProceedsSol, 1e-10)
        assertEquals(0.003, sold.feesSol, 1e-10)
        assertTrue(sold.closed)
        assertFalse(ExecTrace9087.sellMoney9607(leg("SELL"), rows)!!.closed)
    }
    @Test fun aMissingBuyStaysUnknownEvenAfterReentry() {
        val sold = ExecTrace9087.sellMoney9607(leg("SELL"), listOf(b.copy(positionId = "prior"), p))!!
        assertTrue(sold.entryPriceUsd.isNaN())
        assertEquals(p.allocatedCostBasisSol, sold.entryCostSol, 1e-10)
    }
    @Test fun stageReportKeepsTheProposalSeparateFromTheClosedLotSetup() {
        val close = leg("SELL", "AB").apply {
            stage9806 = " stage9806{buy=CONTROLLED_MARKUP hold=CONTROLLED_MARKUP(0x) sell=CONTROLLED_MARKUP setup=NO_TRIGGER}"
        }
        val sold = ExecTrace9087.sellMoney9607(close, listOf(b, p, f))!!
        val exact = CanonicalFinalizedTradeBus6464.Envelope("lot", 5001, -.001, -6.58, mint, "MOONSHOT",
            mode = "live", proofState = "LIVE_FINALIZED", entrySetup = "DIAMOND_HANDS_RUNNER")
        val next = exact.copy(tradeId = "next", positionId = "next", entrySetup = "OTHER_SETUP")
        fun report(row: CanonicalFinalizedTradeBus6464.Envelope) =
            ExecTrace9087.saleStage9886(close, sold) { id, m ->
                CanonicalFinalizedTradeBus6464.reportEntrySetup9886(id, m, mapOf("lot" to row, "next" to next))
            }
        assertEquals(close.stage9806.replace(" setup=", " setup=DIAMOND_HANDS_RUNNER proposedSetup="), report(exact))
        for (invalid in listOf(next, exact.copy(positionId = "next"), exact.copy(tradeId = "next"),
            exact.copy(mint = "OtherMint"), exact.copy(mode = "paper"), exact.copy(proofState = "LIVE_SIG_CONFIRMED"),
            exact.copy(terminal = false), exact.copy(entrySetup = ""))) {
            assertTrue(report(invalid).contains(" setup=UNKNOWN proposedSetup=NO_TRIGGER"))
        }
        val partial = ExecTrace9087.sellMoney9607(leg("SELL", "AA"), listOf(b, p, f))!!
        for (receipt in listOf(null, partial)) {
            val stage = ExecTrace9087.saleStage9886(close, receipt) { _, _ -> error("unresolved and partial sales cannot claim a terminal setup") }
            assertTrue(stage.contains(" setup=UNKNOWN proposedSetup=NO_TRIGGER"))
        }
    }
}
