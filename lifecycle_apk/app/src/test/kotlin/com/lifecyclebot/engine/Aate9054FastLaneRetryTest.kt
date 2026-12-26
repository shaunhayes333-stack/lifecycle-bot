package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FastLaneRetry9054
import java.util.concurrent.Semaphore
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class Aate9054FastLaneRetryTest {
    private fun until(ms:Long)=System.nanoTime()+ms*1_000_000L
    @Test fun bothPermitsReleaseBeforeNextWait() = runBlocking {
        val chain=Semaphore(2); val slots=Semaphore(1); val r=FastLaneRetry9054(chain)
        assertTrue(r.acquire("CHAIN_ANSWER_8957",slots,until(1000)){true})
        assertEquals(1,chain.availablePermits())
        val pending=async(start=CoroutineStart.UNDISPATCHED){r.acquire("EVIDENCE_WAIT_8948",slots,until(1500)){true}}
        assertFalse(pending.isCompleted)
        assertFalse(r.acquire("STAGE_READ_8950",slots,until(1000)){true})
        r.release("CHAIN_ANSWER_8957",slots)
        assertTrue(pending.await())
        assertEquals(2,chain.availablePermits()); assertEquals(0,slots.availablePermits())
        r.release("EVIDENCE_WAIT_8948",slots)
        assertEquals(1,slots.availablePermits())
    }
    @Test fun invalidOrCancelledWakeNeverOwnsALease() = runBlocking {
        val chain=Semaphore(2); val slots=Semaphore(0); val r=FastLaneRetry9054(chain)
        var valid=true
        val pending=async(start=CoroutineStart.UNDISPATCHED){r.acquire("LAUNCH_RULE_8949",slots,until(1000)){valid}}
        valid=false; slots.release()
        assertFalse(pending.await())
        assertEquals(1,slots.availablePermits())
        slots.acquire()
        val c=async(start=CoroutineStart.UNDISPATCHED){r.acquire("CHAIN_ANSWER_8957",slots,until(1000)){true}}
        c.cancelAndJoin()
        assertTrue(r.line().contains("waiting=0")); assertEquals(2,chain.availablePermits())
        slots.release()
        assertFalse(r.acquire("BASE_BREAKOUT_8995",slots,until(-1)){true})
        assertEquals(1,slots.availablePermits())
    }
    @Test fun ordinaryWaitersCannotConsumeArmedSignalReserve() = runBlocking {
        val chain=Semaphore(2); val slots=Semaphore(0); val r=FastLaneRetry9054(chain)
        val ordinary=(1..16).map { async(start=CoroutineStart.UNDISPATCHED){r.acquire("EVIDENCE_WAIT_8948",slots,until(5000)){true}} }
        val launch=async(start=CoroutineStart.UNDISPATCHED){r.acquire("LAUNCH_RULE_8949",slots,until(5000)){true}}
        try {
            assertFalse(r.acquire("EVIDENCE_WAIT_8948",slots,until(1000)){true})
            assertFalse(launch.isCompleted); assertTrue(r.line().contains("waiting=17"))
        } finally { ordinary.forEach{it.cancelAndJoin()}; launch.cancelAndJoin() }
        assertTrue(r.line().contains("waiting=0")); assertEquals(2,chain.availablePermits())
    }
    @Test fun chartTurnsWaitOnlyForAnOrdinarySlotWhileStillCurrentAndInsideTheDeadline() = runBlocking {
        val origin = com.lifecyclebot.engine.truth.ChartTurn9727.ORIGIN
        for (case in listOf("free", "expired", "invalid", "heap")) {
            val slots = Semaphore(0)
            val armed = Semaphore(3)
            val chain = Semaphore(2)
            var clock = 0L
            val retry = FastLaneRetry9054(chain, armed, { clock }, { ms ->
                if (clock == 0L) slots.release()
                clock += ms * 1_000_000L
            })
            retry.heapHolds9350 = { case == "heap" }
            val deadline = if (case == "expired") 75_000_000L else 3_000_000_000L
            val owns = retry.acquire(origin, slots, deadline) { case != "invalid" || clock == 0L }
            assertEquals(case, case == "free", owns)
            assertEquals(3, armed.availablePermits())
            assertEquals(2, chain.availablePermits())
            if (owns) {
                assertEquals(75_000_000L, clock)
                assertEquals(0, slots.availablePermits())
                retry.release(origin, slots)
            }
            assertEquals(1, slots.availablePermits())
            assertTrue(retry.line().contains("waiting=0 queued=1"))
        }
    }

    @Test fun chartTurnsRespectTheNormalQueueLimitAndCancellationFreesEveryWait() = runBlocking {
        val origin = com.lifecyclebot.engine.truth.ChartTurn9727.ORIGIN
        val slots = Semaphore(0)
        val armed = Semaphore(3)
        val retry = FastLaneRetry9054(Semaphore(2), armed, { 0L }, { awaitCancellation() })
        val pending = List(16) {
            async(start = CoroutineStart.UNDISPATCHED) { retry.acquire(origin, slots, 5_000_000_000L) { true } }
        }
        try {
            assertTrue(retry.line().contains("waiting=16"))
            assertFalse(retry.acquire(origin, slots, 5_000_000_000L) { true })
            assertEquals(3, armed.availablePermits())
            assertTrue(retry.acquire("LAUNCH_RULE_8949", slots, 5_000_000_000L) { true })
            retry.release("LAUNCH_RULE_8949", slots)
        } finally { pending.forEach { it.cancelAndJoin() } }
        assertTrue(retry.line().contains("waiting=0"))
        assertEquals(3, armed.availablePermits())
        assertEquals(0, slots.availablePermits())
    }
}
