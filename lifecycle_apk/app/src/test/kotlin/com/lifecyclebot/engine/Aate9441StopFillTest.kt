package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.StopFill9441 as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9441 — every live sale carries the hold's gain when its exit became actionable, and the fill against it. */
class Aate9441StopFillTest {
    private val path = listOf(1_000L to 0f, 20_000L to -6f, 40_000L to -12.6f, 300_000L to -2f)

    @Test fun triggerGainIsTheLastPointAtOrBeforeTheDecision() {
        assertEquals(-12.6, S.gainAt9441(path, 41_000L), 1e-4)
        assertEquals(-12.6, S.gainAt9441(path, 40_000L), 1e-4)
        assertTrue(S.gainAt9441(path, 500L).isNaN())
        assertTrue(S.gainAt9441(emptyList(), 5_000L).isNaN())
    }

    @Test fun gapIsFillGainLessTriggerGain() {
        val r = S.row9441(path, 41_000L, 46_000L, 1.0, 0.855)
        assertEquals(-12.6, r[0], 1e-4); assertEquals(-14.5, r[1], 1e-9); assertEquals(-1.9, r[2], 1e-4); assertEquals(5_000.0, r[3], 0.0)
        assertTrue(S.row9441(path, 0L, 46_000L, 1.0, 0.855)[2].isNaN())
        assertEquals("n=3 gapP50=-1.9 gapP10=-16.0 worst=-16.0", S.summary9441(listOf(-1.9, -16.0, -0.3)))
    }

    @Test fun theWiring() {
        val j = File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        assertTrue(j.contains("finalizedPositionNet9295(e))).plus(hold9397(e)).joinToString(\",\") + \",\" + stopFill9441(e, leg).joinToString(\",\")"))
        assertTrue(j.contains(".plus(com.lifecyclebot.engine.truth.StopFill9441.COLUMNS_9441).joinToString"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText().contains("com.lifecyclebot.engine.truth.StopFill9441.noteSell("))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecTrace9087.kt").readText().contains("StopFill9441.statusLine()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9441."))
    }
}
