package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9986 (R515) — owner, 1 Jan 2027 04:39, asked 55 or 58 for the exit score setting: "its all meant to be per coin and
 * fluid as the hold developes". A live coin's exit bar, ordinary stop and take are its own; a held coin's own lines stay current.
 */
class Aate9986CoinOwnExitBarsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theExitBarIsReadFromTheCoinsOwnScores() {
        // too few of its own scores: the score decides nothing
        assertNull(ExitBar9983.bar9983(listOf(40.0, 42.0, 41.0, 43.0), ExitBar9983.K_9983))
        // scores that never move: nothing either
        assertNull(ExitBar9983.bar9983(listOf(50.0, 50.0, 50.0, 50.0, 50.0), ExitBar9983.K_9983))
        // usual 42, own moves 2 → bar 48; a quiet coin's bar sits well under the old 55-58 setting, a noisy one's above it
        assertEquals(48.0, ExitBar9983.bar9983(listOf(40.0, 42.0, 44.0, 42.0, 40.0, 42.0, 44.0), ExitBar9983.K_9983)!!, 1e-9)
        assertEquals(44.0, ExitBar9983.bar9983(listOf(40.0, 42.0, 44.0, 42.0, 40.0, 42.0, 44.0), 1.0)!!, 1e-9)
        assertEquals(75.0, ExitBar9983.bar9983(listOf(40.0, 50.0, 40.0, 50.0, 40.0, 50.0), ExitBar9983.K_9983)!!, 1e-9)   // usual 45, own moves 10
    }

    @Test fun noteReturnsOnlyTheEarlierScores() {
        val k = "test9986|pid|1"
        assertTrue(ExitBar9983.note9983(k, 41.0).isEmpty())
        assertEquals(listOf(41.0), ExitBar9983.note9983(k, 43.0))
        assertEquals(listOf(41.0, 43.0), ExitBar9983.note9983(k, Double.NaN))
    }

    @Test fun theLiveVerdictReadsNoSetting() {
        val ls = src("engine/LifecycleStrategy.kt")
        assertFalse(ls.contains("val baseExitThresh  = modeConf?.exitScoreThreshold ?: c.exitScoreThreshold"))
        assertTrue(ls.contains("if (bar9983 != null && exitScore > bar9983) return \"EXIT\""))
        assertFalse(ls.contains("exitScore >= 35) return \"EXIT\""))
        assertFalse(ls.contains("exitScore >= 25) return \"EXIT\""))
    }

    @Test fun aLiveStopTakeAndHeldLinesAreTheCoins() {
        assertTrue(src("engine/ExitThresholds8418.kt").contains("return Binding8418(-it, \"COIN_OWN\")"))
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("SWEEP_TP_DEFERRED_TO_COIN_9983"))
        assertTrue(ex.contains("entryTakeProfitPct = 0.0,"))
        assertTrue(src("engine/BotService.kt").contains("!ts.position.isPaperPosition -> (try { CoinExit9452.ownTake9983(ts, System.currentTimeMillis()) }"))
        val sc = src("engine/SpikeCapture7943.kt")
        assertTrue(sc.indexOf("CoinExit9452.observe9983(ts, px, nowMs)") in 0 until sc.indexOf("LifecycleHold8065.onMark8065(ts, px, nowMs, sell)"))
        assertTrue(src("engine/CoinExit9452.kt").contains("if (observeOnly) return true"))
        // the coin's own take: R 8 %, round trip 4 % → 4 + (10 + 20 - 2 x 8) = +18 %; R 12 % → 4 + 10 = +14 %
        assertEquals(18.0, CoinExit9452.lockLevel9915(8.0, 4.0), 1e-9)
        assertEquals(14.0, CoinExit9452.lockLevel9915(12.0, 4.0), 1e-9)
    }
}
