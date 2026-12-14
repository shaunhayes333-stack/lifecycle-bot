package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.StaleFeedAnchor9508
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 14 Dec 11:18 Brisbane (5.0.9504 start): three restored live positions sold as
 * data_quality_stale_feed_evict_feedAge348-349m. Entry and last-tick times below are the
 * report's buy confirmations and (sell decision - priceAge). The session start is taken as
 * 24 s before the sell decision, the largest uptime the report allows.
 * These tests check the dead-feed clock only; they do not claim the sells would have been profitable.
 */
class Aate9508StaleFeedAnchorTest {
    private val deadMs = 10L * 60_000L

    private data class Row(val symbol: String, val entry: Long, val lastTick: Long, val decided: Long)

    private val restored = listOf(
        Row("LOOKSMAX", 1797190006063L, 1797190167944L, 1797211113944L),
        Row("EU5eoL", 1797190171221L, 1797190183389L, 1797211113889L),
        Row("UOX", 1797188920642L, 1797190171361L, 1797211113961L),
    )

    @Test
    fun oldClockReproducesTheReportedFeedAges() {
        val minutes = restored.map { (StaleFeedAnchor9508.feedAgeMs(it.lastTick, it.entry, 0L, it.decided)!! / 60_000L) }
        assertEquals(listOf(349L, 348L, 349L), minutes)
        restored.forEach { assertTrue(StaleFeedAnchor9508.feedAgeMs(it.lastTick, it.entry, 0L, it.decided)!! >= deadMs) }
    }

    @Test
    fun restoredPositionsAreNotEvictedSecondsAfterARestart() {
        restored.forEach {
            val start = it.decided - 24_000L
            val age = StaleFeedAnchor9508.feedAgeMs(it.lastTick, it.entry, start, it.decided)!!
            assertEquals(24_000L, age)
            assertTrue(age < deadMs)
            assertTrue(StaleFeedAnchor9508.heldForSession(it.lastTick, it.entry, start, it.decided))
        }
    }

    @Test
    fun aFeedStillSilentTenMinutesIntoTheSessionStillEvicts() {
        restored.forEach {
            val start = it.decided - 24_000L
            val later = start + deadMs
            assertEquals(deadMs, StaleFeedAnchor9508.feedAgeMs(it.lastTick, it.entry, start, later))
        }
    }

    @Test
    fun aFeedThatDiedDuringTheSessionIsUnchanged() {
        val start = 1_000_000L
        val entry = start + 60_000L
        val tick = start + 120_000L
        val now = tick + 11 * 60_000L
        assertEquals(now - tick, StaleFeedAnchor9508.feedAgeMs(tick, entry, start, now))
        assertEquals(now - tick, StaleFeedAnchor9508.feedAgeMs(tick, entry, 0L, now))
        assertFalse(StaleFeedAnchor9508.heldForSession(tick, entry, start, now))
    }

    @Test
    fun unknownTickAndUnknownOrFutureSessionKeepThePreviousRule() {
        assertNull(StaleFeedAnchor9508.feedAgeMs(0L, 5L, 10L, 100L))
        assertFalse(StaleFeedAnchor9508.heldForSession(0L, 5L, 10L, 100L))
        assertEquals(90L, StaleFeedAnchor9508.feedAgeMs(10L, 5L, 0L, 100L))
        assertEquals(90L, StaleFeedAnchor9508.feedAgeMs(10L, 5L, 500L, 100L))
        assertFalse(StaleFeedAnchor9508.heldForSession(10L, 5L, 500L, 100L))
        assertEquals(0L, StaleFeedAnchor9508.feedAgeMs(200L, 5L, 0L, 100L))
    }
}
