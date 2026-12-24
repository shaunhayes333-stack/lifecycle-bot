package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveTruth8064
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** V5.0.9728 — a Start publishes every stored close again: each is one trade in the live record, however often it arrives. */
class Aate9728CloseFiledOnceTest {
    private val lane = "MOONSHOT"

    @Test fun a_replayed_close_is_still_one_trade() {
        val setup = "ONCE_9728"; val at = System.currentTimeMillis() - 60_000L
        LiveTruth8064.noteLiveAdmit8083("Once9728A", lane, setup, at - 1_000L)
        LiveTruth8064.recordSetup8083("Once9728A", lane, -9.0, at)
        val once = LiveTruth8064.setupRealised8365(lane, setup)!!
        assertArrayEquals(doubleArrayOf(1.0, -9.0), once, 0.0)
        repeat(12) {
            LiveTruth8064.noteLiveAdmit8083("Once9728A", lane, setup, at - 1_000L)
            LiveTruth8064.recordSetup8083("Once9728A", lane, -9.0, at)
        }
        assertArrayEquals("twelve restarts are not twelve losses", once, LiveTruth8064.setupRealised8365(lane, setup)!!, 0.0)
        assertNull("one coin's one loss refuses nothing", LiveTruth8064.setupRefusal8083(lane, setup))
        LiveTruth8064.noteLiveAdmit8083("Once9728B", lane, setup, at - 1_000L)
        LiveTruth8064.recordSetup8083("Once9728B", lane, 21.0, at + 1)
        assertEquals("another coin's close still counts", 2.0, LiveTruth8064.setupRealised8365(lane, setup)!![0], 0.0)
    }

    @Test fun an_old_replayed_close_never_takes_the_admit_of_the_position_now_open() {
        val setup = "OPEN_9728"; val now = System.currentTimeMillis(); val coin = "Open9728C"
        LiveTruth8064.noteLiveAdmit8083(coin, lane, setup, now - 5_000L)
        LiveTruth8064.recordSetup8083(coin, lane, -30.0, now - 20L * 3_600_000L)   // yesterday's trade in the same coin
        LiveTruth8064.recordSetup8083(coin, lane, -12.0, now - 60_000L)            // and one closed before this admit
        LiveTruth8064.recordSetup8083(coin, lane, 40.0, now)
        assertArrayEquals(doubleArrayOf(1.0, 40.0), LiveTruth8064.setupRealised8365(lane, setup)!!, 0.0)
    }
}
