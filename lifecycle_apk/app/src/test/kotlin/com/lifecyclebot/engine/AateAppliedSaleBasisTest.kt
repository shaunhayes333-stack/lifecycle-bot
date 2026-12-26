package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.RealizedPnLCalculator
import com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527 as Receipt
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as P
import java.io.File
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class AateAppliedSaleBasisTest {
    private fun qty(n: Long) = BigInteger.valueOf(n)
    @Test fun twoPartialsThenCloseConsumeTheSettledCostOnce() {
        val original = P.Position("pid", "live", "mint", "symbol", "MOONSHOT", "r", 1000L,
            .050, qty(10), qty(10), 0.0, 0.0, 0.0, 0.0, 6, 6, P.Lifecycle.OPEN, 1000L, "")
        val settled = original.copy(entryCostSol = .048)
        var pos = settled
        var net = 0.0
        for (amount in listOf(2L, 3L, 5L)) {
            val sold = qty(amount)
            val left = pos.remainingQtyRaw - sold
            val basis = ReceiptBooking8418.soldBasisSol8418(pos.entryCostSol, pos.soldCostBasisSol,
                pos.remainingQtyRaw, sold)
            val after = pos.copy(remainingQtyRaw = left, soldCostBasisSol = pos.soldCostBasisSol + basis,
                realizedProceedsSol = pos.realizedProceedsSol + .020, realizedPnlSol = pos.realizedPnlSol + .020 - .001 - basis,
                feesSol = pos.feesSol + .001, lifecycle = if (left.signum() == 0) P.Lifecycle.CLOSED else P.Lifecycle.PARTIALLY_CLOSED)
            val receipt = checkNotNull(Receipt.fromApplied8527(true, pos, after, "slice-$amount", sold, left))
            assertNull(Receipt.fromApplied8527(true, original, after, "wrong", sold, left))
            assertNull(Receipt.fromApplied8527(false, pos, after, "dup", sold, left))
            val pnl = RealizedPnLCalculator.calculate(receipt.soldCostSol, receipt.consumedRaw, receipt.consumedRaw,
                receipt.grossProceedsSol, receipt.feesSol)
            assertEquals(receipt.realizedPnlSol, pnl.realizedPnlSol, 1e-10)
            net += pnl.realizedPnlSol
            pos = after
        }
        assertEquals(.048, pos.soldCostBasisSol, 1e-10)
        assertEquals(.009, net, 1e-10)
    }

    @Test fun coordinatorBindsThePricedRowAndReportsOnlyAppliedAmounts() {
        val dir = File("src/main/kotlin/com/lifecyclebot/engine/sell")
        val code = File(dir, "SellFinalizationCoordinator.kt").readText()
        val priced = code.indexOf("val bookedBasis =")
        assertTrue(code.indexOf("settleCostToReceipt9728(positionId)") in 0 until priced)
        val capture = code.indexOf("capture8527.expectedBefore8418 = canonicalPosition6522")
        assertTrue(capture > priced && code.indexOf("soldCostBasisSol = bookedBasis,") > capture)
        assertTrue(code.contains("applied.grossProceedsSol, applied.feesSol,"))
        assertTrue(File(dir,"SellForensicsWriter.kt").readText().contains("accounting=AWAITING_APPLIED_RECEIPT"))
    }
}
