package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9383 — every hunter coin is also graded at 15 minutes into a second book, saved every 5 coins, a fallback proof. */
class Aate9383ShadowLearnsInSessionTest {
    private fun bar(t: Int, px: Double) = doubleArrayOf(t * 10.0, px, px, px, px)

    @Test fun aQuarterHourCoinIsBookedAndShown() {
        val p = (0..S.QUARTER_BARS_9383).map { bar(it, 1.0 + it * 0.01) }
        val before = Regex("graded15m9383=(\\d+)").find(S.statusLine9375())!!.groupValues[1].toInt()
        S.grade15m9383(p, emptyMap(), null)
        val after = Regex("graded15m9383=(\\d+)").find(S.statusLine9375())!!.groupValues[1].toInt()
        assertEquals(before + 1, after)
        assertEquals(15L * 60_000L, S.QUARTER_MS_9383)
        assertEquals(5, S.SAVE_EVERY_9383)
    }

    @Test fun theWiring() {
        val h = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerHunter9230.kt").readText()
        assertTrue(h.contains("HunterShadow9375.grade15m9383(it.first, it.second, it.third)"))
        assertTrue(h.contains("window9470(c.bars, HunterShadow9375.QUARTER_MS_9383)"))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/HunterShadow9375.kt").readText()
        assertTrue(s.contains("proofOf(\"\${ENTRY_NAMES[arm]}/\${EXITS[e].name}@15m\", arms15[arm][e])"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9383."))
    }
}
