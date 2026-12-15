package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Cpa
import com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527 as Receipt
import com.lifecyclebot.v3.scoring.ShitCoinExpress as Express
import java.math.BigInteger
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AateA24ExpressTerminalReceiptTest {
    private val mint = "express-receipt-a24"
    private val pid = "LIVE:$mint:first"
    private val qty = BigInteger.valueOf(100L)

    @Before fun reset() { Cpa.resetForTest(); Express.clearAllRides() }
    @After fun clear() = reset()

    private fun terminal(): Pair<Express.ExpressRide, Receipt> {
        assertEquals(Cpa.MutateResult.APPLIED, Cpa.openPosition("open:$pid", pid, mint, mint,
            "EXPRESS", "test", 1.0, qty, 0, 0.0, false, entryPriceUsd = 1.0, entryPriceSource = "LIVE_FINALIZED"))
        val entry = requireNotNull(Cpa.getPosition(pid))
        val capture = Receipt.Capture8527()
        assertEquals(Cpa.MutateResult.APPLIED, Cpa.partialSell("sell:$pid", pid,
            qty, 0.91, 1.0, 0.01, false, receiptCapture8527 = capture))
        return Express.ExpressRide(mint, mint, 1.0, 1.0, entry.openedAtMs, 5.0, 75.0, false,
            positionIdA24 = pid) to requireNotNull(capture.receipt)
    }

    @Test fun triggerPriceCannotRecordCashAndExactLandedLossIsBookedOnce() {
        val (ride, receipt) = terminal()
        Express.restoreRide(ride)
        val prior = Express.getDailyPnlSol()
        Express.exitRide(mint, 1.50, Express.ExitSignal.TAKE_PROFIT_30, isPaper = false)
        assertSame(ride, Express.activeRideA24(mint, false))
        assertEquals(prior, Express.getDailyPnlSol(), 0.0)
        repeat(2) { Express.exitRide(mint, 1.50, Express.ExitSignal.TAKE_PROFIT_30, canonicalSlice8527 = receipt) }
        assertNull(Express.activeRideA24(mint, false))
        assertEquals(prior - 0.10, Express.getDailyPnlSol(), 1e-12)
    }

    @Test fun sameModeReplacementWithSameEntryClockCannotInheritAnOlderReceipt() {
        val (old, receipt) = terminal()
        val replacement = old.copy(positionIdA24 = "LIVE:$mint:replacement")
        val paper = old.copy(positionIdA24 = "PAPER:$mint:first", isPaper = true)
        Express.restoreRide(replacement)
        Express.restoreRide(paper)
        val prior = Express.getDailyPnlSol()
        Express.exitRide(mint, 1.50, Express.ExitSignal.TAKE_PROFIT_30, canonicalSlice8527 = receipt)
        assertSame(replacement, Express.activeRideA24(mint, false))
        assertSame(paper, Express.activeRideA24(mint, true))
        assertEquals(prior, Express.getDailyPnlSol(), 0.0)
    }
}
