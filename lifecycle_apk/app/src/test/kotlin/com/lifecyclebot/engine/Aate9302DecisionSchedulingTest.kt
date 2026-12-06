package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FastLaneRetry9054
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Semaphore

class Aate9302DecisionSchedulingTest {
    private fun deadline() = System.nanoTime() + 2_000_000_000L

    @Test fun theOneTimeFirstDecisionNudgeSurvivesATemporarilyBusySlot() = runBlocking {
        val chain = Semaphore(2)
        val shared = Semaphore(0)
        val reserve = Semaphore(3)
        val retry = FastLaneRetry9054(chain, reserve)
        val pending = async(start=CoroutineStart.UNDISPATCHED) {
            retry.acquire("HEARD_NUDGE_9079", shared, deadline()) { true }
        }
        try {
            assertFalse("one transient busy read must not consume the coin's only nudge", pending.isCompleted)
            assertEquals("a nudge does not take an armed signal's reserve", 3, reserve.availablePermits())
            assertEquals(2, chain.availablePermits())
            shared.release()
            assertTrue(pending.await())
            retry.release("HEARD_NUDGE_9079", shared)
            assertEquals(1, shared.availablePermits())
            assertTrue(retry.line().contains("waiting=0"))
        } finally { pending.cancelAndJoin() }
    }

    @Test fun aNudgeFromAnOldRuntimeCannotRunAfterItsSlotBecomesFree() = runBlocking {
        val chain = Semaphore(2)
        val shared = Semaphore(0)
        val retry = FastLaneRetry9054(chain)
        var currentGeneration = 10L
        val capturedGeneration = currentGeneration
        val pending = async(start=CoroutineStart.UNDISPATCHED) {
            retry.acquire("HEARD_NUDGE_9079", shared, deadline()) { capturedGeneration == currentGeneration }
        }
        currentGeneration = 11L
        shared.release()
        assertFalse(pending.await())
        assertEquals(1, shared.availablePermits())
        assertEquals(2, chain.availablePermits())
        assertTrue(retry.line().contains("waiting=0"))
    }
}
