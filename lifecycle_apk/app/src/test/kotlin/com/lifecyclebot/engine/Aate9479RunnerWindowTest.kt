package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerWindow9479
import com.lifecyclebot.engine.truth.HeardClock9075
import org.junit.Assert.*
import org.junit.Test

class Aate9479RunnerWindowTest {
    private val mint = "A".repeat(44)
    private val at = 1797160297002L

    @Test fun aMixedRunnerLineCanNeverProveARefusalWrong() {
        fun same(owner: String = "EXPRESS", costOwner: String = "EXPRESS",
                 setup: String = "MICRO_FLAG", qualified: String = "SHITCOIN,EXPRESS,MOONSHOT",
                 evidence: String = "EXPRESS", write: Long = at, window: Long = at, detected: Long = at + 648452) =
            RunnerWindow9479.same("EXPRESS", owner, costOwner, setup, qualified, evidence, at, window, write, detected)
        assertTrue(same())
        assertFalse(same("MOONSHOT"))
        assertFalse(same(costOwner = "SHITCOIN"))
        assertFalse(same(evidence = "SHITCOIN"))
        assertFalse(same(qualified = "EXPRESS_OTHER,MOONSHOT"))
        assertFalse(same(owner = ""))
        assertFalse(same(setup = "NONE"))
        assertFalse(same(write = 0L))
        assertFalse(same(write = at + 1L))
        assertFalse(same(window = at + 1L))
        assertFalse(same(detected = at - 1L))
        assertTrue(same(write = at - 15000L))
        assertFalse(same(write = at - 15001L))
    }

    @Test fun busyHeardWakeRetainsReplayWithoutCompletingAClaimOrStealingChainCapacity() {
        val clock = HeardClock9075
        clock.resetForTest9075()
        try {
            val q = DecisionCycleQueue9302()
            val key = DecisionCycleQueue9302.Key(mint, 7L, false)
            assertFalse(q.retainHeard9479(key))
            val active = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
            assertFalse(q.retainHeard9479(key.copy(paper = true)))
            assertFalse(q.retainHeard9479(key.copy(generation = 8L)))
            var attempts = 0
            val listener: (HeardClock9075.Nudge9321) -> Unit = { claim ->
                attempts++
                assertTrue(q.retainHeard9479(key))
                claim.finish9321(false)
            }
            clock.nudge9079 = listener
            clock.heard9075(mint, at, "PRINT")
            clock.pulse9478(listener, at + 1000)
            clock.pulse9478(listener, at + 2000)
            assertEquals(1, attempts)
            clock.pulse9478(listener, at + 6000)
            assertEquals(2, attempts)
            assertNull(clock.timing9087(mint))
            assertEquals("HEARD_NUDGE_9079", q.finish(active)?.origin)
            val owner = q.enter(key, "REPLAY") as DecisionCycleQueue9302.Lease
            q.enter(key, "CHAIN_ANSWER_8957")
            assertTrue(q.retainHeard9479(key))
            assertEquals("CHAIN_ANSWER_8957", q.finish(owner)?.origin)
        } finally { clock.resetForTest9075() }
    }
}
