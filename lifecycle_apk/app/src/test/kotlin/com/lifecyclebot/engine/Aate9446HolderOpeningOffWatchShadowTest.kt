package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BigHolderWatch9445 as W
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9446 — the holder opening failed its backtest (off); the big-holder watch runs in shadow, graded per coin. */
class Aate9446HolderOpeningOffWatchShadowTest {
    @Test fun openingIsOff() {
        // superseded by V5.0.9457 — open again (opportunity-first reading of the 9446 table), the watch live; was: assertNull(
        // W.creatorShare9445(true, 1.0)), OPEN_9445 = false, LIVE_WATCH_9446 = false
        assertEquals(1.0, W.creatorShare9445(true, 1.0)!!, 0.0)
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/BigHolderWatch9445.kt").readText()
        assertTrue(s.contains("private const val OPEN_9445 = true"))
        assertTrue(s.contains("private const val LIVE_WATCH_9446 = true"))
    }

    @Test fun shadowGradeIsWatchMinusActual() {
        assertEquals(15.0, W.effect9446(-10.0, -25.0)!!, 1e-9)   // the watch would have saved 15 points
        assertEquals(-40.0, W.effect9446(20.0, 60.0)!!, 1e-9)     // it would have cut a runner
        assertNull(W.effect9446(Double.NaN, 5.0))
        W.resetForTest()
        W.noteClose9446("NoFire", -30.0)
        assertTrue(W.statusLine().contains("shadowGrade9446{n=0 "))
    }

    @Test fun theWiring() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText().contains("BigHolderWatch9445.noteClose9446(tradeWithMint.mint, tradeWithMint.pnlPct)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText().contains("BigHolderWatch9445.check(ts.mint, ts.position.entryTime, now, gain9446)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9446."))
    }
}
