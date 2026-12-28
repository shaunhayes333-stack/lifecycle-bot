package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LearnerRuntimeBudgetGuard6441 as G
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** V5.0.9850 (R303) — the learner budget runs: every learning job is its own timed slice, off the bot loop. */
class Aate9850LearnerBudgetRunsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun eachJobIsItsOwnSliceAndTheReportNamesIt() {
        G.reset9850()
        var ran = 0
        G.slice("JOB_A", 2_000L) { ran++ }
        G.slice("JOB_B", 2_000L) { ran++ }
        assertEquals(2, ran)
        val line = G.statusLine()
        assertTrue(line, line.startsWith("slices=2 budgetHits=0"))
        assertTrue(line, line.contains("JOB_A[runs=1 hits=0") && line.contains("JOB_B[runs=1 hits=0"))
        assertFalse(line.contains("NO_CALLERS"))
    }

    @Test fun aRunningNameIsNotStartedTwiceButOtherThreadsRunTheirOwn() {
        G.reset9850()
        val inside = CountDownLatch(1); val release = CountDownLatch(1); val otherRan = CountDownLatch(1)
        val t = Thread { G.slice("LABELER", 5_000L) { inside.countDown(); release.await(5, TimeUnit.SECONDS) } }
        t.start(); assertTrue(inside.await(5, TimeUnit.SECONDS))
        var second = false
        G.slice("LABELER", 5_000L) { second = true }
        assertFalse("the same job is not run twice at once", second)
        val u = Thread { G.slice("EXIT_REGRET", 5_000L) { otherRan.countDown() } }
        u.start(); assertTrue("another job on another thread runs", otherRan.await(5, TimeUnit.SECONDS))
        release.countDown(); t.join(5_000); u.join(5_000)
        assertTrue(G.statusLine().contains("invViolations=1"))
    }

    @Test fun aSliceOverItsBudgetTellsItsJobToStopAndIsCounted() {
        G.reset9850()
        val t0 = 1_000_000L
        assertTrue(G.beginSlice("SLOW", 2_000L, t0))
        assertFalse(G.shouldStop(t0 + 1_999L))
        assertTrue(G.shouldStop(t0 + 2_000L))
        G.noteProgress(3, 5)
        val s = G.endSlice(t0 + 2_500L)
        assertTrue(s.budgetHit); assertEquals(2_500L, s.elapsedMs); assertEquals(5L, s.remainingItems)
        assertFalse("no slice open: nothing to stop", G.shouldStop(t0 + 10_000L))
        val line = G.statusLine()
        assertTrue(line, line.contains("budgetHits=1") && line.contains("SLOW[runs=1 hits=1 worstMs=2500 lastMs=2500 deferred=5]"))
    }

    @Test fun theLearningJobsRunInsideTheirSlicesOffTheLoop() {
        val bs = src("engine/BotService.kt")
        for (j in listOf("SHADOW_PROOF_7307", "LABELER_7731", "EXIT_REGRET_7752", "CORTEX_EXIT_7897", "DECISION_REASONS_8031",
                "CORTEX_TIMING_7900", "CORTEX_INVARIANTS_7911", "LAUNCH_TAPE_7921")) assertTrue(j, bs.contains("learnJob9850(\"$j\")"))
        assertTrue(bs.contains("LearnerRuntimeBudgetGuard6441.slice(name, LEARN_JOB_BUDGET_MS_9850) {"))
        val learn = bs.substringAfter("scope.launch(learningTickDispatcher9678 + CoroutineName(\"learning-ticks-8020\")) {").substringBefore("learningTickInFlight8020.set(false)")
        assertTrue("the jobs run on the learning dispatcher", learn.contains("learnJob9850(\"LABELER_7731\")"))
        val er = src("engine/truth/ExitRegret7752.kt")
        for (k in listOf("CortexExit7897.tick(", "DecisionReasons8031.tick8031(", "CortexTiming7900.tick(", "CortexInvariants7911.check(", "LaunchTape7921.tick()", "RentReclaimer7927.maybeRun()"))
            assertFalse("no longer riding the exit-regret tick: $k", er.contains(k))
        assertTrue(er.contains("if (LearnerRuntimeBudgetGuard6441.shouldStop()) {"))
        assertTrue(src("engine/truth/LabelClock8442.kt").contains("LearnerRuntimeBudgetGuard6441.slice(\"LABEL_CLOCK_8442\""))
        assertFalse(src("engine/truth/LearnerRuntimeBudgetGuard6441.kt").contains("NO_CALLERS_7035"))
    }
}
