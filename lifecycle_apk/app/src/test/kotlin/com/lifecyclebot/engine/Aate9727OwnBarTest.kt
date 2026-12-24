package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LearntBars9515
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9727 (R194) — a lane's native bar and a coin's native score are never made worse by other coins' results. */
class Aate9727OwnBarTest {
    private fun src(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun `a losing live record never lifts the bar and a losing name group never marks the coin down`() {
        for (n in listOf(3.0, 7.0, 40.0)) assertEquals(1.0, LiveRecord8327.governed8327(0.85, 0.85, doubleArrayOf(n, -30.0, 5.0)), 1e-9)
        assertEquals("a paying record keeps its loosening", 0.85, LiveRecord8327.governed8327(0.85, 0.85, doubleArrayOf(10.0, 5.0, 60.0)), 1e-9)
        assertEquals(0, LearntBars9515.groupNudge9727(-35)); assertEquals(12, LearntBars9515.groupNudge9727(12))
        assertEquals(15, LearntBars9515.scoreBar9515(15, 6)); assertEquals(13, LearntBars9515.scoreBar9515(15, -2))
        // 6AtZFx scored 31 on MOONSHOT's own bar of 30 and was refused at 32
        assertTrue(31 >= (30 * LiveRecord8327.governed8327(0.85, 0.85, doubleArrayOf(7.0, -20.0, 10.0))).toInt())
    }

    @Test fun `no lane score reads the win rate as a bar or refuses on a name`() {
        val shit = src("v3/scoring/ShitCoinTraderAI.kt").lineSequence().filterNot { it.trim().startsWith("//") }.joinToString("\n")
        assertFalse(shit.contains("WrRecoveryPartial.minScoreFloor") || shit.contains("\"PATTERN_CATASTROPHIC_VETO"))
        assertTrue(shit.contains("scoreBar9515(minScore, personalityFloorBias)"))
        assertTrue(src("engine/truth/NativeScoreFloor8528.kt").contains("minOf(learned9727, bootstrap)"))
        assertTrue(src("engine/LaneAutoPauseGuard.kt").contains("(stillZeroWin7209 || stillToxic7209) && modeTag7209 != \"live\""))
    }
}
