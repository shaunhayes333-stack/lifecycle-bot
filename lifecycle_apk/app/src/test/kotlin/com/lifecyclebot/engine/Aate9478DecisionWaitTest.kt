package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import org.junit.Assert.*
import org.junit.Test

class Aate9478DecisionWaitTest {
    private val mint = "8TAGeQW3uBewNS6KiNSJc8wzLTgjya8JbkbsER1cpump"
    private val key = DecisionCycleQueue9302.Key(mint, 9L, false)

    @Test fun isolatedPrintCanWakeWithoutAnotherFeedOrReport() {
        val clock = HeardClock9075
        clock.resetForTest9075()
        try {
            val claims = mutableListOf<HeardClock9075.Nudge9321>()
            val listener: (HeardClock9075.Nudge9321) -> Unit = { claims.add(it) }
            clock.nudge9079 = listener
            val t = 1_797_160_236_605L
            clock.heard9075(mint, t, "PRINT")
            clock.pulse9478(listener, t + 999)
            clock.pulse9478({}, t + 1000)
            assertTrue(claims.isEmpty())
            clock.pulse9478(listener, t + 1000)
            clock.pulse9478(listener, t + 2000)
            assertEquals(mint, claims.single().mint)
            claims.single().finish9321(false)
            clock.pulse9478(listener, t + 3000)
            assertEquals(1, claims.size)
            clock.pulse9478(listener, t + 5999)
            assertEquals(1, claims.size)
            clock.pulse9478(listener, t + 6000)
            assertEquals("the 5.999 s pulse owns the one-second sweep cadence", 1, claims.size)
            clock.pulse9478(listener, t + 6998)
            assertEquals(1, claims.size)
            clock.pulse9478(listener, t + 6999)
            assertEquals(2, claims.size)
            claims.last().finish9321(true)
            clock.pulse9478(listener, t + 8000)
            assertEquals("a returned fallback remains visible but cannot become a polling loop", 2, claims.size)
            assertNull(clock.timing9087(mint))
            clock.decided9075(mint, t + 8100, 0L)
            assertArrayEquals(longArrayOf(t, t + 8100), clock.timing9087(mint))
        } finally { clock.resetForTest9075() }
    }

    @Test fun oneReplaySurvivesABurstWithExactScope() {
        val q = DecisionCycleQueue9302()
        val print = "LAUNCH_PRINTS_8942_2"
        assertFalse(q.retainPrint9478(key, print))
        val lease = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        assertTrue(q.active9478(key))
        for (other in listOf(key.copy(paper = true), key.copy(generation = 10L), key.copy(mint = mint.reversed()))) {
            assertFalse(q.active9478(other))
            assertFalse(q.retainPrint9478(other, print))
        }
        for (protected in listOf("COPY_SIGNAL", "LAUNCH_RULE_8949", "CHAIN_ANSWER_8957", "HEARD_NUDGE_9079",
            "BASE_BREAKOUT_8995", "LAUNCH_AGE_9073", DecisionCycleQueue9302.REPLAY_ORIGIN))
            assertFalse(q.retainPrint9478(key, protected))
        repeat(500) { assertTrue(q.retainPrint9478(key, print)) }
        val wake = q.finish(lease)!!
        assertEquals(print, wake.origin)
        assertFalse(q.active9478(key))
        assertFalse(q.retainPrint9478(key, print))
        assertTrue(q.isPending(key, wake.id))
        val replay = q.enter(key, "REPLAY") as DecisionCycleQueue9302.Lease
        assertTrue(replay.replayed)
        assertNull(q.finish(replay))
    }

    @Test fun printCannotReplacePendingChainLimit() {
        val q = DecisionCycleQueue9302()
        val lease = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        q.enter(key, "CHAIN_ANSWER_8957")
        assertTrue(q.retainPrint9478(key, "PUMP_PORTAL_WS"))
        assertEquals("CHAIN_ANSWER_8957", q.finish(lease)?.origin)
    }

    @Test fun actualIntervalsRemainDistinctAndUnacquiredHasNoHold() {
        repeat(12) {
            DecisionWait9478.record(mint, "PRINT", 9L, false, 100L, 0L, 3_000_000L, 8_000_000L,
                if (it == 0) 17_000_000L else null, if (it == 0) "PASS_RETURNED" else "NO_SLOT_OR_INVALID")
        }
        val lines = DecisionWait9478.lines().lines()
        assertEquals(8, lines.count { it.contains("recent9478") })
        assertTrue(lines.last().contains("mint=$mint"))
        assertTrue(lines.last().contains("dispatchMs=3, slotMs=5, heldMs=null"))
        assertTrue(lines.any { it.contains("longestHold9478") && it.contains("heldMs=9") })
    }
}
