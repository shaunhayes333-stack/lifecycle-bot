package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.engine.sell.*
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class EmergencyNoSignatureWakeTest {
    private val mint = "unsigned-exhausted-test"
    private val reason = "CATASTROPHIC_HARD_BACKSTOP_-25"
    private val lot = Position(qtyToken = 100.0, entryPrice = 0.01, costSol = 0.1,
        positionId = "lot-a", entryTime = 12345L, isPaperPosition = false)
    private val wakes = ArrayList<NoSignatureLease8315.Retry9465>()
    private val failure = NoSignatureLease8315.ProvidersExhausted("NO_SIGNATURE")
    private lateinit var job: SellJob

    @Before fun start() {
        NoSignatureLease8315.normalRetry9465 = { wakes += it }
        job = SellJobRegistry.getOrCreate(mint, "TEST", reason, 100L, 100L, SellJobMode.FULL_EXIT)
    }

    @After fun end() {
        wakes.forEach(NoSignatureLease8315::release9465)
        NoSignatureLease8315.normalRetry9465 = null
        CloseLease.release(mint, "test")
        BalanceProofWaitState.clear(mint, "test")
        ProtectiveExitClass7807.clearAttempts(mint)
        job.status = SellJobStatus.FAILED_FINAL
    }

    private fun wake(p: Position = lot, generation: Long = 7L, pending: Boolean = false) =
        failure.wakeEmergency(mint, p, reason, generation, pending, 10000L)

    @Test fun exhaustedLeaseIsGoneBeforeOuterSettlementAndEachAttemptHasOneWake() {
        assertNotNull(CloseLease.acquireForLot(mint, "TEST", reason, CloseLease.Lot(lot.positionId, lot.entryTime)))
        CloseLease.release(mint, "ROUTE_FAILED_NO_SIGNATURE_NO_BLOCKING_RETRY")
        assertTrue(wake())
        assertFalse(NoSignatureLease8315.settle8315(mint, reason, "ROUTE_FAILED_NO_SIGNATURE"))
        assertFalse(CloseLease.isLeased(mint))
        assertFalse(wake())
        val first = wakes.single()
        assertEquals(10000L + ProtectiveExitClass7807.emergencyRetryDelayMs(1), first.dueAtMs)
        assertFalse(NoSignatureLease8315.take9465(first, first.dueAtMs - 1))
        assertTrue(NoSignatureLease8315.take9465(first, first.dueAtMs))
        assertFalse(NoSignatureLease8315.take9465(first, first.dueAtMs))
        ProtectiveExitClass7807.noteFailedAttempt(mint)
        assertTrue(wake())
        assertEquals(10000L + ProtectiveExitClass7807.emergencyRetryDelayMs(2), wakes.last().dueAtMs)
    }

    @Test fun blockedAndPossiblySignedJobsNeverWake() {
        assertFalse(wake(pending = true))
        assertFalse(wake(generation = 0))
        assertFalse(wake(lot.copy(isPaperPosition = true)))
        assertFalse(wake(lot.copy(positionId = "")))
        assertFalse(wake(lot.copy(qtyToken = 0.0)))
        assertFalse(failure.wakeEmergency(mint, lot, "TICK_PROFIT_LOCK", 7, false))
        assertFalse(NoSignatureLease8315.retryUnsubmitted9465(mint, lot, reason, 7, false))
        for (state in SellJobStatus.values()) {
            if (state == SellJobStatus.IDLE) continue
            job.status = state
            assertFalse(state.name, wake())
        }
        job.status = SellJobStatus.IDLE
        job.signature = "test-pending"
        assertFalse(wake())
        job.signature = null
        assertNotNull(CloseLease.acquire(mint, "TEST", reason))
        assertFalse(wake())
        CloseLease.release(mint, "test")
        BalanceProofWaitState.markWaiting(mint, "TEST", reason)
        assertFalse(wake())
        assertTrue(wakes.isEmpty())
    }

    @Test fun directSweepRevalidatesTheOriginalOwnerEvenAfterBalanceReads() {
        assertTrue(wake())
        val retry = wakes.single()
        fun current(p: Position = lot, generation: Long = 7L, running: Boolean = true) =
            NoSignatureLease8315.current9465(retry, mint, p, generation, false, running)
        assertTrue(current())
        assertFalse(current(generation = 8L))
        assertFalse(current(running = false))
        assertFalse(current(lot.copy(entryTime = lot.entryTime + 1)))
        assertFalse(current(lot.copy(positionId = "lot-b")))
        job.status = SellJobStatus.BROADCASTING
        assertFalse(current())
        job.status = SellJobStatus.IDLE
        job.signature = "test-pending"
        assertFalse(current())
    }

    @Test fun onlyTheExhaustedLadderMayIssueThisWakeAfterAdoption() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val marker = "throw lastBroadcastException ?: com.lifecyclebot.engine.sell.NoSignatureLease8315.ProvidersExhausted("
        val adoption = ex.indexOf("if (sig == null) sig = adoptUnresolvedSignedSell8087")
        assertTrue(adoption >= 0 && ex.indexOf(marker) > adoption)
        assertEquals(1, ex.split(marker).size - 1)
        val end = ex.substringAfter(marker).substringBefore("return SellResult.ROUTE_FAILED_NO_SIGNATURE")
        assertTrue(end.contains("if (e is com.lifecyclebot.engine.sell.NoSignatureLease8315.ProvidersExhausted)"))
        assertTrue(end.contains("e.wakeEmergency(ts.mint, pos, reason, routeGeneration9465, signatureMayLand9465)"))
    }
}
