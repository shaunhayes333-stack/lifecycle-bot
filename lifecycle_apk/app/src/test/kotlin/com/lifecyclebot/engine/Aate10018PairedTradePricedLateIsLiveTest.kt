package com.lifecyclebot.engine

import com.lifecyclebot.network.PumpSwapTape8307
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.10018 (R420) — a paired pump.fun trade kept while its quote had no rate, and priced within the quote rate's own 60 s
 * of its chain second, is taped by the one live path, so its buyer counts. 6gFGsR (quote D7UmaK) ran x12.2 while every look
 * read "nobody bought"; none of the 187 paired coins in the reports was ever bought.
 */
class Aate10018PairedTradePricedLateIsLiveTest {
    private val now = 1_798_736_782_000L

    @Test
    fun a_trade_priced_seconds_late_is_live() {
        assertTrue(PumpSwapTape8307.replayLive10018(now - 5_000L, now))
        assertTrue(PumpSwapTape8307.replayLive10018(now - 30_000L, now))
        assertTrue(PumpSwapTape8307.replayLive10018(now - PumpSwapTape8307.REPLAY_LIVE_MS_10018, now))
    }

    @Test
    fun an_older_or_unstamped_trade_stays_history() {
        assertFalse(PumpSwapTape8307.replayLive10018(now - PumpSwapTape8307.REPLAY_LIVE_MS_10018 - 1L, now))
        assertFalse(PumpSwapTape8307.replayLive10018(0L, now))
        assertFalse(PumpSwapTape8307.replayLive10018(now + 1_000L, now))
    }

    @Test
    fun the_replay_goes_through_the_one_live_path() {
        val f = File("src/main/kotlin/com/lifecyclebot/network/HeliusCurveTape8354.kt").readText()
        val replay = f.substringAfter("private fun replayPaired9515(").substringBefore("\n    }\n")
        assertTrue(replay.contains("PumpSwapTape8307.replayLive10018("))
        assertTrue(replay.contains("if (live) onTradeEvent8354(ev, p.sig, nowMs) else historyPrint9515(ev, p.sig, p.receivedMs, nowMs)"))
    }

    @Test
    fun the_report_counts_the_live_replays() {
        val f = File("src/main/kotlin/com/lifecyclebot/network/PumpSwapTape8307.kt").readText()
        assertTrue(f.contains("replayedLive10018=\${pairedReplayedLive10018.get()}"))
    }
}
