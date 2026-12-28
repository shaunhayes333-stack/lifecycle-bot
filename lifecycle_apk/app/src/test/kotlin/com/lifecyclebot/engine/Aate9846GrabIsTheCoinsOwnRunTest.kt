package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9846 (R308) — the runner grab (the 20 Nov 10x ladder's door) grabbed 0 times in the 27 Dec 21:57, 28 Dec 23:04 and
 * 29 Dec 01:16 reports: it needed a lane cell proven on n >= 20 pooled coins. It now grabs on the coin's own run.
 */
class Aate9846GrabIsTheCoinsOwnRunTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()

    @Test fun aGrabNeedsTheCoinsObservedFormingRunAndItsOwnBuyersNow() {
        assertTrue(RunnerGrab7967.ownRunPure9846(formingObserved = true, ownBuyersNow = true))
        assertFalse("a forming chart with no buyers arriving now is not a grab", RunnerGrab7967.ownRunPure9846(true, false))
        assertFalse("buyers with no observed forming run are not a grab", RunnerGrab7967.ownRunPure9846(false, true))
        assertFalse(RunnerGrab7967.ownRunPure9846(false, false))
    }

    @Test fun noPooledCellOrRecordDecidesTheGrab() {
        val g = src("RunnerGrab7967.kt").substringAfter("fun grab7967(").substringBefore("/** Grade every grab signal")
        assertTrue(g.contains("if (!ownRun9846(ts, nowMs)) return false"))
        assertFalse("a proven cell is no longer required", g.lines().any { it.trim() == "provenCellFor(ts, nowMs) ?: return false" })
        assertFalse("the pooled grab record no longer stands a coin down", g.contains("return false\n        }\n        if (grabbed.putIfAbsent"))
        assertTrue(src("RunnerGrab7967.kt").contains("ChartDirection9607.runNow9840(ts, nowMs)"))
    }

    @Test fun aLosingLaneCellCountsButNeverRefusesTheCoinsFormingRun() {
        val f = src("RunnerGrab7967.kt").substringAfter("fun formingNative8260(").substringBefore("fun grabEvidence8245(")
        assertTrue(f.contains("if (losingCellFor8260(ts, nowMs) != null) try { PipelineHealthCollector.labelInc(\"RUNNER_FORMING_IN_LOSING_CELL_9846\")"))
        assertFalse(f.contains("if (losingCellFor8260(ts, nowMs) != null) return null"))
    }
}
