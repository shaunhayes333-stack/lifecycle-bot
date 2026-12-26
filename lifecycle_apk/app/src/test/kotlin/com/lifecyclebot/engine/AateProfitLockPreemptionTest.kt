package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.BalanceProofWaitState
import com.lifecyclebot.engine.sell.CloseLease
import com.lifecyclebot.engine.sell.ProtectiveExitClass7807
import com.lifecyclebot.engine.sell.SellExecutionLocks
import com.lifecyclebot.network.SignedTxLedger8085
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AateProfitLockPreemptionTest {
    private val mint = "lock-${System.nanoTime()}"
    private val lot = CloseLease.Lot("LIVE:$mint:1", 100L)
    private val floor = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_1797837083668_4"
    private val quarter = "COINEXIT_9452_RUNNER_BANK_TAKE_PROFIT_9499_1797837083668_4"
    private val stop = "STRICT_SL_-15"
    private val previous = CloseLease.ownedHandoff9489
    private fun request(reason: String) = CloseLease.acquireForLot(mint, "T", reason, lot)

    @After fun clean() {
        CloseLease.release(mint, "TEST_DONE")
        CloseLease.ownedHandoff9489 = previous
        BalanceProofWaitState.clear(mint, "TEST_DONE")
    }

    @Test fun repeatedBreachKeepsUnsignedRouteAndOneRetryForTheSameLot() {
        val book = ProfitFloorBook9499()
        val at = 1797837083668L
        assertNull(book.observe(mint, at - 100, at - 100, 20.0, 20.0, 8.0, 3000L))
        assertEquals(at, book.observe(mint, at, at, 6.0, 20.0, 8.0, 3000L))
        val lease = request(floor)!!
        assertFalse(ProtectiveExitClass7807.isEmergency(floor))
        assertTrue(CloseLease.urgentProfitCapture7965(floor))
        val retries = mutableListOf<Pair<String, CloseLease.Lot>>()
        CloseLease.ownedHandoff9489 = { m, r, l -> if (m == mint) retries += r to l }
        for (i in 1..3) {
            val now = at + i * 3000L
            assertEquals(at, book.observe(mint, now, now, 4.0, 20.0, 8.0, 3000L))
            assertNull(request(floor))
            assertFalse("a retry of the same floor must not abandon Jupiter", CloseLease.preemptForEmergency8087(mint, floor))
        }
        assertTrue(retries.isEmpty())
        assertEquals(1, lease.closeAttemptCount)
        CloseLease.recordRetry(mint, "RETRYABLE")
        assertEquals(listOf(floor to lot), retries)
        assertSame(lease, request(floor))
    }

    @Test fun pendingPrefixAndRedObservationStillReferToTheActiveFloor() {
        request(floor)
        assertNull(request("PENDING_RETRY_2: ${floor}_RED_9513"))
        assertFalse(CloseLease.preemptForEmergency8087(mint, "PENDING_RETRY_1: $floor"))
        assertNull(request(stop))
        assertTrue(CloseLease.preemptForEmergency8087(mint, floor))
    }

    @Test fun laterProfitOffersCannotDisplaceAQueuedHardStopOrRug() {
        val lease = request(floor)!!
        val handoffs = mutableListOf<String>()
        CloseLease.ownedHandoff9489 = { m, r, l -> if (m == mint && l == lot) handoffs += r }
        assertNull(request(stop))
        assertNull(request(floor))
        assertEquals(stop, lease.emergencyWaiting8087)
        assertTrue(CloseLease.preemptForEmergency8087(mint, floor))
        assertNull(request("RUG_DRAIN"))
        assertNull(request(floor))
        assertEquals("RUG_DRAIN", lease.emergencyWaiting8087)
        assertFalse(CloseLease.preemptForEmergency8087(mint, stop))
        CloseLease.recordRetry(mint, "PREEMPTED_BY_EMERGENCY_8087")
        assertEquals(listOf("RUG_DRAIN"), handoffs)
    }

    @Test fun unsignedSliceStillYieldsOnlyToAnEmergencyAndSignedSaleKeepsOwnership() {
        val lease = request(floor)!!
        SellExecutionLocks.noteSale9730(mint, lease)
        assertNull(request(floor))
        assertFalse(SellExecutionLocks.sliceYieldsToStop9730(mint, quarter))
        assertNull(request(stop))
        assertTrue(SellExecutionLocks.sliceYieldsToStop9730(mint, quarter))
        val sig = "sig-$mint"
        SignedTxLedger8085.record(sig, "bytes", "hash", SignedTxLedger8085.Intent(mint, "SELL", 1L, lot.pid))
        try {
            assertFalse(SellExecutionLocks.sliceYieldsToStop9730(mint, quarter))
            assertFalse(CloseLease.preemptForEmergency8087(mint, floor))
        } finally {
            SignedTxLedger8085.transition(sig, SignedTxLedger8085.State.SUBMIT_REJECTED)
        }
    }

    @Test fun refusalBackoffProofWaitAndLotBoundariesRemainInForce() {
        val lease = request("TAKE_PROFIT_LADDER")!!
        assertNull(request("TAKE_PROFIT_LADDER"))
        assertNull(CloseLease.acquireForLot(mint, "T", stop, CloseLease.Lot("other", 200L)))
        assertNull(lease.emergencyWaiting8087)
        assertFalse(CloseLease.preemptForEmergency8087(mint, lease.originalExitReason))
        CloseLease.recordRetry(mint, "RETRYABLE")
        assertNull(request("TAKE_PROFIT_LADDER"))
        CloseLease.release(mint, "TEST_DONE")
        BalanceProofWaitState.markWaiting(mint, "T", stop)
        assertNull(request(floor))
        assertEquals(stop, BalanceProofWaitState.getWaiting(mint)?.desiredExitReason)
        assertFalse(CloseLease.isLeased(mint))
    }
}
