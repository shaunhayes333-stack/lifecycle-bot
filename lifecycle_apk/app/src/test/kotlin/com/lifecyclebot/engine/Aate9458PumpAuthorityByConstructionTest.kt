package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9458 — a pump.fun program-made coin's authorities are revoked by construction: unread is not a refusal at the grab lane. */
class Aate9458PumpAuthorityByConstructionTest {
    @Test fun unread_on_a_pump_built_coin_reads_revoked_and_a_read_always_wins() {
        assertEquals(true, RunnerGrabLane8343.byConstruction9458(null, pumpBuilt = true))
        assertNull(RunnerGrabLane8343.byConstruction9458(null, pumpBuilt = false))
        assertEquals(false, RunnerGrabLane8343.byConstruction9458(false, pumpBuilt = true))   // a read that says active still refuses
        assertEquals(true, RunnerGrabLane8343.byConstruction9458(true, pumpBuilt = false))
        val now = 1_800_000_000_000L
        assertNull(RunnerGrabLane8343.safetyLeg8343(now - 1_000L, SafetyTier.SAFE, RunnerGrabLane8343.byConstruction9458(null, true),
            RunnerGrabLane8343.byConstruction9458(null, true), now))
        assertEquals("SAFETY_AUTHORITY_UNPROVEN", RunnerGrabLane8343.safetyLeg8343(now - 1_000L, SafetyTier.SAFE,
            RunnerGrabLane8343.byConstruction9458(false, true), true, now))
    }

    @Test fun wired_and_documented() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/RunnerGrabLane8343.kt").readText()
        assertTrue(s.contains("val safety = safetyLeg8343(s.checkedAt, s.tier, byConstruction9458(s.mintAuthorityDisabled, pumpBuilt9458),"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9458."))
    }
}
