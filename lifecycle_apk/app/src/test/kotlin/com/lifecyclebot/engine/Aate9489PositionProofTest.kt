package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.CloseLease
import com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class Aate9489PositionProofTest {
    @Test fun refusalNeverClaimsAnUnknownOrBusyLotClosed() {
        for (refusal in ReserveResult.values().filter { it != ReserveResult.RESERVED }) {
            val result = Executor.liveReserveRefusal9489(refusal)
            assertEquals(refusal == ReserveResult.REJECTED_ALREADY_CLOSED, result.settled8521())
            if (!result.settled8521()) assertEquals(Executor.SellResult.WAITING_POSITION_PROOF, result)
        }
    }

    @Test fun oldStopsCannotFollowAReentryOrBorrowItsLease() {
        val mint = "reentry-${System.nanoTime()}"
        val first = CloseLease.Lot("pid-A", 1)
        val second = CloseLease.Lot("pid-B", 2)
        val before = CloseLease.ownedHandoff9489
        val wrong = CountDownLatch(1)
        try {
            CloseLease.ownedHandoff9489 = { m, _, _ -> if (m == mint) wrong.countDown() }
            val old = CloseLease.acquireForLot(mint, mint, "HARD_STOP", first)!!
            assertNull(CloseLease.acquireForLot(mint, mint, "HARD_STOP", second))
            assertEquals(250L, CloseLease.recordPreRouteWait8288(mint, old))
            assertEquals(1, old.closeAttemptCount)
            val replacement = CloseLease.acquireForLot(mint, mint, "TAKE_PROFIT", second)!!
            assertNotSame(old, replacement)
            assertEquals("TAKE_PROFIT", replacement.originalExitReason)
            assertEquals(0L, CloseLease.recordPreRouteWait8288(mint, old))
            assertFalse(wrong.await(600, TimeUnit.MILLISECONDS))
            assertTrue(replacement.inFlight)
        } finally {
            CloseLease.release(mint, "TEST")
            CloseLease.ownedHandoff9489 = before
        }
    }

    @Test fun emergencyRetryKeepsTheExactLot() {
        val mint = "proof-${System.nanoTime()}"
        val lot = CloseLease.Lot("pid-A", 123)
        val fired = CountDownLatch(1)
        val before = CloseLease.ownedHandoff9489
        try {
            CloseLease.ownedHandoff9489 = { m, _, id -> if (m == mint && id == lot) fired.countDown() }
            val lease = CloseLease.acquireForLot(mint, mint, "HARD_STOP", lot)!!
            CloseLease.recordPreRouteWait8288(mint, lease)
            assertTrue(fired.await(2500, TimeUnit.MILLISECONDS))
            assertEquals(1, lease.closeAttemptCount)
            assertSame(lease, CloseLease.acquireForLot(mint, mint, "HARD_STOP", lot))
        } finally {
            CloseLease.release(mint, "TEST")
            CloseLease.ownedHandoff9489 = before
        }
    }

    @Test fun evidenceClockIsNotAPoll() {
        assertTrue(CoinExit9452.observed9489(1.0, 1.0, 2000, 1000, 7000))
        assertFalse(CoinExit9452.observed9489(1.0, 1.0, 2000, 1000, 7001))
        assertFalse(CoinExit9452.observed9489(1.0, 1.0, 999, 1000, 2000))
        assertFalse(CoinExit9452.observed9489(1.0, 1.0, 2001, 1000, 2000))
        assertFalse(CoinExit9452.observed9489(1.0, 0.0, 2000, 1000, 2000))
        assertFalse(CoinExit9452.observed9489(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 2000, 1000, 2000))
    }

    @Test fun aSliceCannotSilenceAFullProtectiveExit() {
        assertFalse(CoinExit9452.cooldown9489(15000, true, 1.0, 15100))
        assertTrue(CoinExit9452.cooldown9489(15000, true, 0.5, 15100))
        assertTrue(CoinExit9452.cooldown9489(15000, false, 1.0, 15100))
        assertFalse(CoinExit9452.cooldown9489(15000, false, 1.0, 18000))
    }
}
