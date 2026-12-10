package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BuildClock9418
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9418 — a pump buy's local and remote builds are timed on their own. */
class Aate9418BuildClockTest {
    @Test fun theSummary() {
        assertEquals("n=0", BuildClock9418.summary9418(emptyList()))
        assertEquals("n=3 p50=300ms p90=300ms max=24500ms over5s=1", BuildClock9418.summary9418(listOf(24_500L, 300L, 100L)))
        BuildClock9418.note9418("LOCAL_BUILD", 120L)
        assertTrue(BuildClock9418.line9418().contains("LOCAL_BUILD{n=1"))
    }

    @Test fun theWiring() {
        val e = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(e.contains("BuildClock9418.note9418(if (localRoute9118?.built != null) \"LOCAL_BUILD\" else \"LOCAL_NOT_BUILT\""))
        assertTrue(e.contains("BuildClock9418.note9418(\"REMOTE_BUILD_AFTER_LOCAL\""))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9418."))
    }
}
