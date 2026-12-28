package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9866MissedLaunchMilestoneTest {
    private val key = DecisionCycleQueue9302.Key("MICMAXXING-fixture", 42L, true)

    @Test fun oneShotPrintWithNoOwnerSurvivesSlotExpiryForFreshSupervisorRead() {
        val q = DecisionCycleQueue9302()
        assertFalse(q.active9478(key))
        assertFalse(q.retainPrint9478(key, "LAUNCH_PRINTS_8942_20")) // previous behavior lost this refresh
        assertTrue(q.retainMissedMilestone9866(key, "LAUNCH_PRINTS_8942_20"))
        assertTrue(q.retainMissedMilestone9866(key, "LAUNCH_PRINTS_8942_40"))
        assertEquals(listOf(key.mint), q.pendingMints(key.generation, key.paper, 32))
        val lease = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        assertTrue(lease.replayed)
        assertNull(q.finish(lease))
        assertTrue(q.pendingMints(key.generation, key.paper, 32).isEmpty())
    }

    @Test fun activeOwnerPreservesOneExistingWake() {
        val q = DecisionCycleQueue9302()
        val lease = q.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        assertTrue(q.retainHeard9479(key))
        assertTrue(q.retainMissedMilestone9866(key, "LAUNCH_PRINTS_8942_20"))
        assertEquals("HEARD_NUDGE_9079", q.finish(lease)!!.origin)
    }

    @Test fun preservesActiveCapacityAndModeGenerationAndRejectsOtherOrigins() {
        val q = DecisionCycleQueue9302(capacity = 8)
        assertFalse(q.retainMissedMilestone9866(key, "RUNNER_PICK_9230"))
        assertTrue(q.retainMissedMilestone9866(key, "LAUNCH_PRINTS_8942_20"))
        assertTrue(q.retainMissedMilestone9866(key.copy(mint = "2"), "LAUNCH_PRINTS_8942_40"))
        assertFalse(q.retainMissedMilestone9866(key.copy(mint = "3"), "LAUNCH_PRINTS_8942_80"))
        assertTrue(q.enter(key.copy(mint = "3"), "SUPERVISOR") is DecisionCycleQueue9302.Lease)
        assertTrue(q.pendingMints(key.generation, !key.paper, 8).isEmpty())
        q.pruneIdle(key.generation + 1, key.paper, setOf(key.mint, "2"))
        assertTrue(q.pendingMints(key.generation, key.paper, 8).isEmpty())
    }

    @Test fun serviceRetainsOnlyUnarmedCurrentModeMissedMilestone() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val slotFailure = source.substringAfter("if (!first) {").substringBefore("return@launch")
        assertTrue(slotFailure.contains("retainMissedLaunchMilestone9866("))
        val guard = source.substringAfter("private fun retainMissedLaunchMilestone9866(")
            .substringBefore("private fun routeCanonicalOpenBeforeDecision9302")
        assertTrue(guard.contains("armedRemaining != null"))
        assertTrue(guard.contains("isLiveGeneration(generation)"))
        assertTrue(guard.contains("RuntimeModeAuthority.isPaper() != paper"))
        assertTrue(guard.contains("position?.isOpen != false"))
    }
}
