package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9460 — a runner-hunter pick is bought only while its bar is fresh on the chain clock (<= 15 s when scored). */
class Aate9460PickOnChainClockTest {
    @Test fun a_late_bar_is_not_a_buyable_pick() {
        assertTrue(RunnerHunter9230.pickFresh9460(0L))
        assertTrue(RunnerHunter9230.pickFresh9460(RunnerHunter9230.PICK_MAX_LAG_MS_9460))
        assertFalse(RunnerHunter9230.pickFresh9460(RunnerHunter9230.PICK_MAX_LAG_MS_9460 + 1L))
        assertFalse(RunnerHunter9230.pickFresh9460(60_000L))
        assertTrue(RunnerHunter9230.lagLine9460().startsWith("pickLag9460{<5s="))
    }

    @Test fun wired_into_the_pick_and_the_report() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerHunter9230.kt").readText()
        assertTrue(s.contains("val lag9460 = System.currentTimeMillis() - (c.bornMs + (c.bars[i][0] * 1000.0).toLong() + BAR_MS_9230)"))
        assertTrue(s.contains("if (isPick && !late9460 && pick == null) {"))
        assertTrue(s.contains("+ lagLine9460() + "))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9460."))
    }
}
