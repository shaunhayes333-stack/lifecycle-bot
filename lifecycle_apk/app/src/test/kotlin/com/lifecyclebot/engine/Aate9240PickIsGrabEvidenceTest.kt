package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9240 — owner, 4 Dec 02:07: "there's coins running well over 1000% … you just read the data wrong". The launch paths
 * (10 s bars of the bot's own tape) show, per Brisbane day, 250-400 coins doubling after their first 60 SOL cross, 30-55
 * past +500 % and 7-20 past +1,000 % inside the first hour; real ones the bot decided on were refused at lane mandates
 * (TREASURY role floor, MANIPULATED no-evidence, CORE ensemble, threshold score, no continuation). A live runner-hunter pick
 * is now forming-run evidence for the grab lane, which re-asks a mandate refusal on the pick's own legs.
 */
class Aate9240PickIsGrabEvidenceTest {
    @Test fun aPickIsForming() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/RunnerGrabLane8343.kt").readText()
        val leg = s.substringAfter("private fun evidenceLeg(ts: TokenState, nowMs: Long): String? {").substringBefore("\n    }\n")
        assertTrue(leg.indexOf("RunnerHunter9230.earnedFire9727(ts.mint, nowMs)") in 0 until leg.indexOf("RunnerGrab7967.grab7967(ts.mint, nowMs)"))
        assertTrue(s.contains("val gross = try { NetEdge8030.expectedGrossFor8153(ts, l, SETUP_8343, cost) }"))
        assertFalse(s.contains("RunnerHunter9230.fireRecord9230"))
        assertFalse(s.contains("pickMargin9341"))
        assertTrue(RunnerGrabLane8343.EVIDENCE_HUNTER_9240 == "HUNTER_9230")
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 345. A runner pick is forming-run evidence (9240)"))
    }
}
