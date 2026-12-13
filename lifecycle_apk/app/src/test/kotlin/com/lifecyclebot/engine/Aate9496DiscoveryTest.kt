package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EpisodeTrace8395
import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.network.DataBudget9369
import org.junit.Assert.*
import org.junit.Test

class Aate9496DiscoveryTest {
    private val m = "Clock9496" + "1".repeat(32)
    private val t = 1_800_000_000_000L

    @Test fun firstDiscoverySurvivesButIsNotAssignedToTheNextBuy() {
        val c = HeardClock9075
        c.resetForTest9075()
        try {
            c.heard9075(m, t, "CREATE")
            c.decided9075(m, t + 26481, 0L)
            val pair = longArrayOf(t, t + 26481)
            assertArrayEquals(pair, c.timingForBuy9496(m, t + 29724, t + 30302))
            assertArrayEquals(pair, c.timingForBuy9496(m, 0, t + 30302))
            assertNull(c.timingForBuy9496(m, t + 20000, t + 30302))
            assertNull(c.timingForBuy9496(m, t + 40000, t + 30302))
            c.filled9080(m, t + 37461)
            assertNull(c.timingForBuy9496(m, t + 4622484, t + 4622533))
            assertArrayEquals(pair, c.timing9087(m))
        } finally { c.resetForTest9075() }
    }

    @Test fun aNewElectionCannotLendStagesToAnUnboundOrReboundTicket() {
        val e = EpisodeTrace8395
        e.resetForTest()
        try {
            e.onElection("LIVE", m, 1L, "CORE", t, null, null, "OPEN")
            e.onTicket("a", "LIVE", m, 1L, "CORE", t + 2000, 0.01)
            e.onElection("LIVE", m, 2L, "QUALITY", t + 3000, null, null, "OPEN")
            assertEquals("ELECTION+0.0s TICKET+2.0s", e.stageClock9114("a", m))
            assertEquals("", e.stageClock9114("unknown", m))
            assertEquals("", e.stageClock9114("a", m + "2"))
            e.onTicket("b", "LIVE", m, 1L, "CORE", t + 4000, 0.01)
            assertEquals("", e.stageClock9114("a", m))
            assertEquals("", e.stageClock9114("b", m))
            e.onElection("PAPER", m, 1L, "CORE", t, null, null, "OPEN")
            e.onTicket("p", "PAPER", m, 1L, "CORE", t + 2000, 0.01)
            assertEquals("", e.stageClock9114("p", m))
        } finally { e.resetForTest() }
    }

    @Test fun launchReadsRespectBothPaceAndStreamLimit() {
        assertTrue(DataBudget9369.launchHeld9496(652_000_000L, 404_000_000L))
        assertFalse(DataBudget9369.launchHeld9496(404_000_000L, 404_000_000L))
        assertTrue(DataBudget9369.launchHeld9496(DataBudget9369.STREAMS_STOP_BYTES_9390, Long.MAX_VALUE))
        assertTrue(DataBudget9369.launchHeld9496(DataBudget9369.TRADING_CEILING_BYTES_9390, Long.MAX_VALUE))
    }

    @Test fun aTruncatedRpcPathIsMaskedBeforeStorage() {
        val h = "example.invalid"
        val error = "/v2/short-key_123 429 limit"
        ApiHealthMonitor.record(h, 429, errorBody = error)
        fun checkStored() = assertEquals("/v2/[REDACTED] 429 limit", ApiHealthMonitor.snapshot()[h]!!.lastErrorMessage.get())
        checkStored()
        ApiHealthMonitor.noteLastError(h, error)
        checkStored()
        ApiHealthMonitor.recordNetworkError(h, error)
        checkStored()
    }
}
