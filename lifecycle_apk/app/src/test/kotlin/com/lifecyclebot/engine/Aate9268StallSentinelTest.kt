package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9268 — a bot meant to run that has decided nothing for 10 min (up 20 min+) restarts itself; at most once per 30 min. */
class Aate9268StallSentinelTest {
    private val min = 60_000L

    @Test fun restartsOnlyAStalledBotMeantToRun() {
        assertTrue("the 02:30-05:43 freeze", StallSentinel9268.shouldRestart9268(true, 60 * min, 10 * min, Long.MAX_VALUE))
        assertFalse("deciding", StallSentinel9268.shouldRestart9268(true, 60 * min, 9 * min, Long.MAX_VALUE))
        assertFalse("stopped by the owner", StallSentinel9268.shouldRestart9268(false, 60 * min, 60 * min, Long.MAX_VALUE))
        assertFalse("still starting", StallSentinel9268.shouldRestart9268(true, 19 * min, 19 * min, Long.MAX_VALUE))
        assertFalse("restarted 20 min ago", StallSentinel9268.shouldRestart9268(true, 60 * min, 15 * min, 20 * min))
        assertTrue("restarted 31 min ago", StallSentinel9268.shouldRestart9268(true, 60 * min, 15 * min, 31 * min))
    }

    @Test fun wired() {
        val src = { p: String -> File("src/main/kotlin/com/lifecyclebot/$p").readText() }
        assertTrue(src("AATEApp.kt").contains("try { com.lifecyclebot.engine.StallSentinel9268.start9268(this) } catch (_: Throwable) {}"))
        assertTrue(src("engine/truth/ForwardReturnLabeler7731.kt").contains("laneVerdicts9268.incrementAndGet()   // V5.0.9268"))
        assertTrue(src("engine/TradePath9074.kt").contains("StallSentinel9268.statusLine9268()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 374. A stalled bot restarts itself (9268)"))
    }
}
