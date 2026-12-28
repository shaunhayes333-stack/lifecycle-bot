package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.network.LaunchTraded9726
import com.lifecyclebot.network.MayhemMark9726
import org.junit.Assert.*
import org.junit.Test

class AateLaunchClockIntegrationTest {
    @Test fun onlyTheFirstTradedNonBannedLaunchReachesTheListener() {
        val clock = HeardClock9075
        val untraded = clock.untradedLaunch9726
        val expired = clock.launchExpired9726
        val listener = clock.nudge9079
        val onBan = MayhemMark9726.onBanned
        val start = 1_800_000_000_000L
        val waiting = "A".repeat(40)
        val blocked = "B".repeat(40)
        val calls = mutableListOf<String>()
        try {
            clock.resetForTest9075()
            LaunchTraded9726.resetForTest()
            MayhemMark9726.resetForTest()
            clock.untradedLaunch9726 = null
            clock.launchExpired9726 = null
            clock.nudge9079 = { calls.add(it.mint); it.finish9321(true) }
            for (coin in listOf(waiting, blocked)) {
                LaunchTraded9726.launched(coin, false, start)
                clock.heard9075(coin, start, "CREATE")
            }
            LaunchTraded9726.traded("other", start + 1_000L)
            clock.sweep9075(start + 1_000L, true)
            assertTrue(calls.isEmpty())
            MayhemMark9726.note(blocked, true, start + 2_000L)
            assertNull(clock.strictBudgetRemaining9642(blocked, start + 2_000L))
            clock.sweep9075(start + 5_001L, true)
            val row = clock.perCoin9773(start + 5_001L).single { waiting in it }
            assertTrue(row, "handoffs=0 " in row && "sawUntradedSweep=true sawEligibleSweep=false" in row)
            assertTrue(calls.isEmpty())
            LaunchTraded9726.traded(blocked, start + 5_002L)
            LaunchTraded9726.traded(waiting, start + 5_003L)
            LaunchTraded9726.launched(waiting, false, start + 5_004L)
            clock.sweep9075(start + 5_005L, true)
            assertEquals(listOf(waiting), calls)
            assertEquals(0L, clock.decidedTotal9075())
            clock.decided9075(waiting, start + 5_100L, 0L)
            assertArrayEquals(longArrayOf(start, start + 5_100L), clock.timing9087(waiting))
            assertNull(clock.timing9087(blocked))
            assertEquals(1L, clock.decidedTotal9075())
        } finally {
            MayhemMark9726.resetForTest()
            LaunchTraded9726.resetForTest()
            clock.resetForTest9075()
            clock.untradedLaunch9726 = untraded
            clock.launchExpired9726 = expired
            clock.nudge9079 = listener
            MayhemMark9726.onBanned = onBan
        }
    }
}
