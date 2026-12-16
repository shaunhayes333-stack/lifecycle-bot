package com.lifecyclebot.engine

import com.lifecyclebot.engine.chart.ChartLibrary7950
import com.lifecyclebot.engine.chart.ChartReader7950
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9575 — the path read lives inside the chart library and its reader, is fed by the launch replay's pass, prints one
 * row per coin, and reaches no decision: these tests pin the wiring and that it is shadow.
 */
class Aate9575ChartPathShadowTest {
    @Before fun reset() { ChartReader7950.resetPathForTest9575(); EngineBudget9133.resetForTests9133() }
    @After fun clean() { ChartReader7950.resetPathForTest9575(); EngineBudget9133.resetForTests9133() }

    private val minute = 60_000L
    private val base = 1_700_000_000_000L
    private val secs = 400

    /** One stored launch as the replay hands it over: a print a second; [step] the price ratio per second for 100 s, flat after. */
    private fun learn(mint: String, bornMs: Long, step: Double, nowMs: Long) {
        val t = LongArray(secs) { it * 1000L }
        var px = 1e-7
        val p = DoubleArray(secs) { i -> if (i in 1..100) px *= step; px }
        ChartReader7950.learnLaunch9575(mint, bornMs, t, p, BooleanArray(secs) { it % 3 != 0 }, DoubleArray(secs) { 0.4 }, 3.5, 5_000L, 0.05, nowMs)
    }

    private fun pass(nowMs: Long) {
        for (i in 0 until 10) {
            learn("RISER$i-mint", base + (2 * i) * 70 * minute, 1.03, nowMs)       // 1.03^100 = 19x: ran
            learn("FALLR$i-mint", base + (2 * i + 1) * 70 * minute, 0.99, nowMs)   // 0.99^100 = 0.37x: never rose
        }
        ChartReader7950.finishPass9575(3.5, 5_000L, 0.05)
    }

    @Test fun aLaunchWhoseHourIsNotOverIsNotLearnt() {
        learn("YOUNG-mint", base, 1.03, base + 64 * minute)
        ChartReader7950.finishPass9575(3.5, 5_000L, 0.05)
        assertNull("what it did next is not known yet", ChartLibrary7950.pathShelf9575())
        assertTrue(ChartLibrary7950.statusLine().contains("pathShelf9575[not built]"))
        assertTrue(ChartReader7950.pathSection9575(base + 64 * minute).contains("shelf not built"))
    }

    @Test fun thePassBuildsTheLibrarysShelfAndPrintsEachCoinOnItsOwnRow() {
        val now = base + 20 * 70 * minute + 66 * minute
        pass(now)
        val shelf = ChartLibrary7950.pathShelf9575()
        assertNotNull(shelf)
        assertTrue("every coin that ran is kept by name", shelf!!.coins >= 10)
        assertTrue(ChartLibrary7950.statusLine().contains("pathShelf9575[coins=${shelf.coins} anchors=${shelf.anchors} exit=trail"))
        val out = ChartReader7950.pathSection9575(now)
        assertTrue(out, out.contains("rule=shadow: each coin read at 5/10/20/40/80 s of its life by coins already finished at that second, never by itself; nothing here admits, sizes or exits"))
        assertTrue(out, out.contains("launchesWithFinishedHour=20 ran4x=10 plain=10"))
        assertTrue("the newest riser has its own row", out.contains("RISER9 RISER9-mint born="))
        assertTrue("read by named coins", out.contains("nearest[RISER") || out.contains("nearest[FALLR"))
        assertTrue("with what its own path then made under each give-back", out.contains("byGiveBack[15%:"))
        assertTrue(out.contains("65%:"))
        assertFalse("the first coin had no finished coin to be read by, so it has no row", out.contains("RISER0-mint"))
        val row = out.lineSequence().first { it.contains("RISER9-mint") }
        assertFalse("a coin is never its own neighbour", row.substringAfter("nearest[").substringBefore("]").contains("RISER9"))
        // the same launches again: no coin is read twice
        pass(now + 30 * minute)
        assertTrue(ChartReader7950.pathSection9575(now + 30 * minute).contains("forwardRowsThisPass=0"))
    }

    @Test fun plainCoinsAreSampledByTheMintNotByTheOutcome() {
        var kept = 0
        for (i in 0 until 4_000) if (ChartReader7950.keepsPlain9575("mint-$i-pump", 4)) kept++
        assertTrue("about one in four ($kept)", kept in 800..1_200)
        assertTrue(ChartReader7950.keepsPlain9575("anything", 1))
        assertEquals(ChartReader7950.keepsPlain9575("same-mint", 4), ChartReader7950.keepsPlain9575("same-mint", 4))
    }

    @Test fun theShelfIsALiveLearnerHeldOnlyByMemoryPressure() {
        EngineBudget9133.chargingForTest9133 = false; EngineBudget9133.behindForTest9133 = false
        assertTrue("on battery, not armed: it still runs, or it has no forward record", EngineBudget9133.mayRun9133("pathShelf9575"))
        EngineBudget9133.behindForTest9133 = true
        assertFalse(EngineBudget9133.mayRun9133("pathShelf9575"))
    }

    @Test fun thePathReadReachesNoDecision() {
        val names = Regex("PathShape9575|pathShelf9575|PathRow9575|pathRow9575|pathSection9575|learnLaunch9575|finishPass9575|clearsBar9575|setPathShelf9575")
        val allowed = setOf("PathShape9575.kt", "ChartReader7950.kt", "ChartLibrary7950.kt", "LaunchReplay8744.kt", "PipelineHealthCollector.kt", "EngineBudget9133.kt")
        val users = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" && names.containsMatchIn(it.readText()) }.map { it.name }.toSet()
        assertEquals("only the library, its reader, the replay pass that feeds it, the report and the schedule know it", allowed, users)
        val reader = File("src/main/kotlin/com/lifecyclebot/engine/chart/ChartReader7950.kt").readText()
        val live = reader.substringBefore("// ── V5.0.9575 — the path read")
        assertTrue("the live read, admit and exit sit above the path block", live.contains("fun buySignal(") && live.contains("fun admitsLive(") && live.contains("fun exitFor("))
        assertFalse("and do not look at it", live.contains("9575"))
        val replay = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchReplay8744.kt").readText()
        assertEquals("the replay hands launches over and finishes the pass, nothing else", 2, Regex("ChartReader7950\\.\\w+9575").findAll(replay).count())
        val budget = File("src/main/kotlin/com/lifecyclebot/engine/EngineBudget9133.kt").readText()
        assertTrue("never armed: no record of it can reach a live decision", budget.contains("mapOf(\"pathShelf9575\" to { false })"))
        val report = File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(report.contains("ChartReader7950.pathSection9575()"))
    }
}
