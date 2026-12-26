package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as C
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import com.lifecyclebot.engine.truth.HeldExitQuote8189 as Q
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as P
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class RunnerEntryFeeFloorTest {
    private val raw = BigInteger.valueOf(100_000_000L)
    private val row = C.Position("live:fixture", "live", "mint", "X", "MOONSHOT", "run", 100L,
        0.05, raw, raw, 0.0, 0.0, 0.0, 0.00045, 6, 6, C.Lifecycle.OPEN, 100L, "")
    private val quote = Q.Quote8189(1.0, 200L, raw, 0.054, lotId9496 = row.positionId,
        openedAt9496 = row.openedAtMs, scale9496 = 6)

    private fun floor(peak: Double, fee: Double) = LiveProfitLock9499.runnerFloor(
        P.ProfitReturn9465(peak, peak, 200L, "window", ExitReturnBasis9465.NET_SOL_ON_COST,
            runnerEntryFeePct = fee))

    @Test fun aSeparateBuyFeeRaisesBreakEvenOnceTheExistingMarginClears() {
        val fee = P.runnerEntryFeePct(row, quote)
        assertEquals(0.9, fee, 1e-10)
        assertTrue(floor(6.49, fee).isNaN())
        assertEquals(0.5, floor(6.85, fee), 1e-10)
        assertEquals(1.4, floor(8.27, fee), 1e-10)
        val book = ProfitFloorBook9499()
        fun observe(at: Long, current: Double, peak: Double) =
            book.observe("window", at, at, current, peak, floor(peak, fee), 3_000L)
        assertNull(observe(200, 6.85, 6.85))
        assertNull(observe(201, 8.27, 8.27))
        assertNull(observe(201, 0.1, 8.27))
        assertNull(observe(202, 1.5, 8.27))
        assertEquals(203L, observe(203, 1.2, 8.27))
        assertTrue(book.stillDue("window", 203, 203, 203, 1.2))
        assertNull(observe(204, 1.5, 8.27))
        assertFalse(book.stillDue("window", 203, 204, 204, 1.5))
    }

    @Test fun noFeeFromMismatchedProofOrAnyPreviousSale() {
        for (bad in listOf(null, quote.copy(lotId9496 = "other"), quote.copy(openedAt9496 = 99L),
            quote.copy(rawQty = raw - BigInteger.ONE), quote.copy(scale9496 = 9),
            quote.copy(positionId8521 = "other", stopFeedback9743 = true))) {
            assertEquals(0.0, P.runnerEntryFeePct(row, bad), 0.0)
        }
        for (bad in listOf(null, row.copy(mode = "paper"), row.copy(lifecycle = C.Lifecycle.PARTIALLY_CLOSED),
            row.copy(originalQtyRaw = raw + BigInteger.ONE), row.copy(soldCostBasisSol = 0.001),
            row.copy(realizedProceedsSol = 0.001), row.copy(realizedPnlSol = -0.001),
            row.copy(feesSol = Double.NaN), row.copy(entryCostSol = 0.0), row.copy(feesSol = -0.1))) {
            assertEquals(0.0, P.runnerEntryFeePct(bad, quote), 0.0)
        }
    }

    @Test fun noEarlierArmNoWeakerFloorAndNoChangeToHigherRatchets() {
        for (peak in listOf(0.0, 6.49, 6.5, 7.5, 19.99, 20.0, 57.58, 100.0, 135.01, 300.0)) {
            val original = GreenFloor8363.floor8370(peak, 0.0)
            for (fee in listOf(Double.NaN, Double.POSITIVE_INFINITY, 0.0, -1.0, 0.9, 99.0)) {
                val covered = floor(peak, fee)
                if (original.isNaN()) assertTrue(covered.isNaN())
                else if (peak >= 20.0 || fee != 0.9) assertEquals(original, covered, 0.0)
                else assertTrue(covered >= original && covered < peak)
            }
        }
    }
}
