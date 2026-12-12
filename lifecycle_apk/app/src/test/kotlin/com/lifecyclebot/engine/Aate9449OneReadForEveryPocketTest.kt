package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchScan9385 as S
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9449 — the shared research read's first run asks every pocket to register before its first pass, so one read serves
 * all four (14:57 report: the lane pocket's pass ran alone and base / agreement / filterLedger waited 26 min for a second
 * whole read); a request left in `again` after a run's loop ended starts the next run.
 */
class Aate9449OneReadForEveryPocketTest {
    @After fun reset() = S.resetForTest9385()

    @Test fun everyPocketIsRegisteredBeforeTheFirstPass() {
        S.resetForTest9385()
        val askedInPass = ArrayList<String>()
        fun c(name: String) = S.Consumer(name, seed = true, wants = { askedInPass.add(name); false }, line = { _, _, _ -> }, done = { })
        // the lane pocket registered and asked at start; the other three register only when the run asks them to join
        S.register9385(c("lane"))
        S.joinersForTest9449 = listOf({ S.register9385(c("base")) }, { S.register9385(c("agreement")) }, { S.register9385(c("filterLedger")) })
        S.runPassesForTest9449()
        assertEquals("the first pass sees every pocket", listOf("lane", "base", "agreement", "filterLedger"), askedInPass.take(4))
        assertTrue(S.statusLine9385().contains("joinedAtFirstRead9449=true"))
        // a later run does not ask them to join again (each is registered for good)
        askedInPass.clear()
        S.joinersForTest9449 = listOf({ S.register9385(c("late")) })
        S.runPassesForTest9449()
        assertFalse("joined once", askedInPass.contains("late"))
    }

    @Test fun aRequestLeftAfterTheLoopStartsTheNextRun() {
        assertTrue(S.rerun9449(again = true, anyWaiting = true))
        assertFalse("nobody waiting: nothing to read", S.rerun9449(again = true, anyWaiting = false))
        assertFalse("no request left", S.rerun9449(again = false, anyWaiting = true))
    }

    @Test fun theWiring() {
        val scan = File("src/main/kotlin/com/lifecyclebot/engine/truth/ResearchScan9385.kt").readText()
        val run = scan.substringAfter("private fun runPasses() {").substringBefore("internal fun rerun9449")
        assertTrue("joined before the first pass", run.indexOf("joinAll9449()") in 0 until run.indexOf("do { again = false; pass() }"))
        assertTrue(run.contains("if (rerun9449(again, consumers.any { it.wants() })) { recovered9449.incrementAndGet(); request9385() }"))
        for ((file, trigger) in listOf("LanePocket8934" to "ensureLoaded()", "BasePocket8904" to "ensureLoaded()",
                "AgreementPocket8874" to "ensureResearch8929()", "FilterLedger9078" to "ensureLoaded9078()")) {
            assertTrue(file, File("src/main/kotlin/com/lifecyclebot/engine/truth/$file.kt").readText().contains("internal fun join9449() = $trigger"))
            assertTrue(file, scan.contains("$file.join9449()"))
        }
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9449."))
    }

    @Test fun theMeteredJobsReachTheReportUnclipped() {
        AllocMeter9261.meter9263("JOB_WITH_A_LONG_NAME_9449") { }
        val last = TradePath9074.newestLazy9276().last().invoke()
        assertTrue(last.startsWith("allocJobs9449["))
        assertTrue("never clipped", !last.endsWith("…"))
        assertTrue(AllocMeter9261.jobsLine9449().contains("rule=every job the allocation counters metered, unclipped"))
    }
}
