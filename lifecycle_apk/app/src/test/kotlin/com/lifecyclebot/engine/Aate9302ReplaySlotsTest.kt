package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FastLaneRetry9054
import java.util.concurrent.Semaphore
import org.junit.Assert.*
import org.junit.Test

/** Exercises the real immediate permit operation; no waiting or wall-clock sleeps are needed. */
class Aate9302ReplaySlotsTest {
    @Test fun coalescedChainAnswersKeepTheirTwoSlotCapAndCannotBorrowArmedSlots() {
        val q = DecisionCycleQueue9302()
        val key = DecisionCycleQueue9302.Key("9302-chain", 1L, true)
        val active = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        q.enter(key, "CHAIN_ANSWER_8957")
        val wake = q.finish(active)!!
        val origin = FastLaneRetry9054.replaySlotOrigin9302(wake.origin)
        val chain = Semaphore(2)
        val shared = Semaphore(6)
        val armed = Semaphore(3)
        val retry = FastLaneRetry9054(chain, armed)
        val attempt = FastLaneRetry9054::class.java.getDeclaredMethod("attempt", String::class.java,
            Semaphore::class.java, Long::class.javaPrimitiveType, kotlin.jvm.functions.Function0::class.java, kotlin.jvm.functions.Function0::class.java)
            .apply { isAccessible = true }
        fun take(slotOrigin: String): Boolean = attempt.invoke(retry, slotOrigin, shared,
            System.nanoTime() + 1_000_000_000L, { Unit }, { true }) as Boolean
        assertEquals("CHAIN_ANSWER_8957", origin)
        assertTrue(take(origin)); assertTrue(take(origin))
        assertFalse("a third chain replay cannot consume a shared signal slot", take(origin))
        assertEquals(4, shared.availablePermits()); assertEquals(3, armed.availablePermits())
        assertTrue("an independent signal can use the remaining shared capacity", take("COPY_SIGNAL"))
        retry.release("COPY_SIGNAL", shared)
        repeat(2) { retry.release(origin, shared) }
        assertEquals(2, chain.availablePermits()); assertEquals(6, shared.availablePermits())
        shared.drainPermits()
        val launchReplay = FastLaneRetry9054.replaySlotOrigin9302("LAUNCH_RULE_8949")
        assertEquals(DecisionCycleQueue9302.REPLAY_ORIGIN, launchReplay)
        assertFalse("a generic replay is not an armed fire authorization", take(launchReplay))
        assertEquals(3, armed.availablePermits())
    }
}
