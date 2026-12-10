package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9353 — the 10 Dec 01:59 report (5.0.9349, LIVE, 626 s up): the collector blocking for 298 s, 52.9 GB allocated,
 * launchReplay's one 158 s run beside 29.9 GB of it, liveFirst9269 pressure=HARD with headroomWaitS=0, and a coin's pass
 * through the pipeline at p90 20.9 s. A batch job that holds the turn stops allocating while the collector blocks.
 */
class Aate9353BatchJobsParkUnderPressureTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aResearchJobParksWhileTheCollectorBlocks() {
        assertEquals(JobCost8813.HARD_PARK_MS_9353 * 1_000_000L, JobCost8813.pauseNanos9353("HARD", 0L, decisionInput = false))
        assertEquals(JobCost8813.HARD_PARK_MS_9353 * 1_000_000L, JobCost8813.pauseNanos9353("CRITICAL", 0L, decisionInput = false))
        assertEquals(JobCost8813.SOFT_PARK_MS_9353 * 1_000_000L, JobCost8813.pauseNanos9353("SOFT", 0L, decisionInput = false))
        assertEquals("NORMAL pressure keeps the 1 ms slice", 1_000_000L, JobCost8813.pauseNanos9353("NORMAL", 0L, decisionInput = false))
    }

    @Test fun aJobTheDecisionReadsKeepsItsSlices() {
        assertEquals(32_000_000L, JobCost8813.pauseNanos9353("HARD", 0L, decisionInput = true))
        assertEquals(1_000_000L, JobCost8813.pauseNanos9353("SOFT", 0L, decisionInput = true))
        assertTrue("datasetSeed" in JobCost8813.DECISION_INPUTS_9042)
    }

    @Test fun noWaitIsUnbounded() {
        val spent = JobCost8813.PARK_BUDGET_MS_9353
        assertEquals(32_000_000L, JobCost8813.pauseNanos9353("HARD", spent, decisionInput = false))
        assertEquals(1_000_000L, JobCost8813.pauseNanos9353("SOFT", spent, decisionInput = false))
        assertTrue(JobCost8813.turnsLine9033().contains("no wait is unbounded"))
        assertTrue(JobCost8813.turnsLine9033().contains("parkedForPressureS9353="))
    }

    @Test fun theTurnCarriesTheRule() {
        val s = src("engine/JobCost8813.kt")
        // superseded by V5.0.9362 — and keeps the short slices while another job waits for the turn
        assertTrue(s.contains("val pause = pauseNanos9353(pressure, turnParkedMs9353.get() ?: 0L, turnDecisionInput9353.get() == true, heavyTurn9033.hasQueuedThreads())"))
        assertEquals(32_000_000L, JobCost8813.pauseNanos9353("HARD", 0L, decisionInput = false, othersWaiting = true))
        assertTrue(s.contains("turnParkedMs9353.set(0L); turnDecisionInput9353.set(name in DECISION_INPUTS_9042)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9353. A batch job stops allocating while the collector blocks the trade"))
    }
}
