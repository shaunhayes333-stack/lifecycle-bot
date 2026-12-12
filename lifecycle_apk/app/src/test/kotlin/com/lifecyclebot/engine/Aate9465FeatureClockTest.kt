package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.truth.AdmissionBirth8144
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9465FeatureClockTest {
    @Test fun fullFeatureOwnerAndStageUseTheSuppliedDecisionAge() {
        val now = System.currentTimeMillis() - 10_000L
        val decision = now - 2 * 3_600_000L
        val mint = ("feature-clock9465-" + System.nanoTime()).padEnd(40, 'x').take(44)
        val ts = TokenState(mint)
        AdmissionBirth8144.noteCreateFrame8144(mint, now - 4 * 3_600_000L)
        assertEquals(120.0, TokenMetricStageRouter.snapshot(ts, decision).ageMin, 1e-9)
        assertEquals(120.0, LanePlaybook7907.features(ts, decision).age, 1e-9)
        assertTrue("default live calls still use the live clock", TokenMetricStageRouter.snapshot(ts).ageMin >= 240.0)
    }

    @Test fun producerAndFramePinsRetainBothClocksAndAppendOnlyLaunchHistory() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val tape = File(root, "network/HeliusCurveTape8354.kt").readText()
        assertTrue(tape.contains("noteCreateFrame8144(ev.mint, nowMs, ev.timestampSec)"))
        val playbook = File(root, "engine/cortex/LanePlaybook7907.kt").readText()
        assertTrue(playbook.contains("val s = try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts, nowMs) }"))
        val birth = File(root, "engine/truth/AdmissionBirth8144.kt").readText()
        assertTrue(birth.contains("HeardClock9075.heard9075(mint, atMs, \"CREATE\")"))
        assertTrue(birth.contains("putCreateFrame9465(mint, frame9465)"))
        val hour = File(root, "engine/truth/LaunchHour8628.kt").readText()
        assertTrue(hour.contains("INSERT OR IGNORE INTO birth VALUES(?,?)"))
    }
}
