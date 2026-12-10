package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.LaunchReplay8744.Ladder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9360 — the live sub-2x line is graded against DOCTRINE, on the broadest graded rule as well as the watched one. */
class Aate9360ExitsComparedOnTheMostLaunchesTest {
    @Test fun theLiveLineArmsAt25AndSellsAtItsLine() {
        assertTrue(LaunchReplay8744.r10LineHit9360(1.26, 1.05, 20.0))
        assertFalse(LaunchReplay8744.r10LineHit9360(1.26, 1.06, 20.0))
        assertFalse("not armed below +25 %", LaunchReplay8744.r10LineHit9360(1.24, 1.0, 20.0))
    }

    @Test fun theBroadBaseIsTheDoctrineRuleWithTheMostLaunches() {
        val a = LaunchReplay8744.Rule(5_000.0, 3, 2.0, 20.0, Ladder.DOCTRINE)
        val b = LaunchReplay8744.Rule(15_000.0, 15, 2.0, 20.0, Ladder.DOCTRINE)
        val c = LaunchReplay8744.Rule(5_000.0, 3, 2.0, 20.0, Ladder.HALF_TRAIL)
        val r = listOf(LaunchReplay8744.Result(a, 900, 0.0, 1.0, 0.3, 0.1), LaunchReplay8744.Result(b, 77, 0.0, 1.0, 0.3, 0.1),
            LaunchReplay8744.Result(c, 2000, 0.0, 1.0, 0.3, 0.1))
        assertEquals(a, LaunchReplay8744.broadBase9360(r))
        assertNull(LaunchReplay8744.broadBase9360(listOf(LaunchReplay8744.Result(a, 10, 0.0, 1.0, 0.3, 0.1))))
    }

    @Test fun theLineAddsNoGridWork() {
        assertTrue(LaunchReplay8744.GRID.none { it.ladder == Ladder.R10_LINE })
        assertTrue(com.lifecyclebot.engine.truth.BaseFamily8754.GRID.none { it.ladder == Ladder.R10_LINE })
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchReplay8744.kt").readText()
        assertTrue(s.contains("\${pairedLine8788()} \${pairedBroadLine9360()}"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9360. The replay grades the live sub-2x line"))
    }
}
