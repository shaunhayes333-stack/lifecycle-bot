package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.LaunchReplay8744.Ladder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9362 — the replay's per-launch loop and DOCTRINE rungs build less; every result is the same. */
class Aate9362ReplayBuildsLessTest {
    @Test fun eachRuleFindsItsOwnTrigger() {
        val rules = listOf(LaunchReplay8744.Rule(5_000.0, 3, 2.0, 20.0, Ladder.DOCTRINE), LaunchReplay8744.Rule(10_000.0, 8, 2.0, 20.0),
            LaunchReplay8744.Rule(5_000.0, 3, 3.0, 35.0, Ladder.HALF_TRAIL), LaunchReplay8744.Rule(10_000.0, 1, 2.0, 20.0, Ladder.DOCTRINE, totalBuys = 25))
        val triggers = rules.map { Triple(it.capUsd, it.minBuys, it.totalBuys) }.distinct()
        assertArrayEquals(intArrayOf(0, 1, 0, 2), LaunchReplay8744.triggerIndex9361(rules, triggers))
    }

    @Test fun theRungsAreTheSameAndBuiltOnce() {
        val a = LaunchReplay8744.doctrineRungs8873()
        assertSame(a, LaunchReplay8744.doctrineRungs8873())
        assertEquals(LaunchReplay8744.doctrineRungsOf9361(RunnerGrab7967.TIERS_7967), a)
        assertEquals(listOf(2.0, 5.0, 10.0, 30.0, 100.0, 300.0), a.map { it.first })
    }

    @Test fun theDocsCarryIt() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9362. The replay builds less per launch and a parked job hands the turn on"))
    }
}
