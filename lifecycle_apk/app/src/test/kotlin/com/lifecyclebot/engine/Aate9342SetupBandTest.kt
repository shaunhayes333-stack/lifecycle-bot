package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.SetupBand9342
import com.lifecyclebot.engine.truth.SetupBand9342.Verdict
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** V5.0.9342 — owner, 9 Dec: "per set up bands everywhere". Each lane x setup x cap zone carries its own record. */
class Aate9342SetupBandTest {
    @Test fun normalizedLearningAndLookupShareOneMint() {
        SetupBand9342.resetForTest()
        try {
            repeat(20) {
                SetupBand9342.learn(" express ", "TEST", "id$it", 15000.0, 10.0)
                SetupBand9342.learn("EXPRESS", "TEST", "id$it", 15000.0, -90.0)
            }
            assertEquals(Verdict.PAYS, SetupBand9342.verdictOf("EXPRESS", "TEST", 15000.0))
            assertEquals(Verdict.UNPROVEN, SetupBand9342.verdictOf("CORE", "TEST", 15000.0))
        } finally { SetupBand9342.resetForTest() }
    }
    @Test fun zonesAndThePureVerdict() {
        assertEquals(-1, SetupBand9342.zone(Double.NaN)); assertEquals(-1, SetupBand9342.zone(0.0))
        assertEquals("<5k", SetupBand9342.zoneName(SetupBand9342.zone(4_999.0)))
        assertEquals("10-20k", SetupBand9342.zoneName(SetupBand9342.zone(15_000.0)))
        assertEquals("1B+", SetupBand9342.zoneName(SetupBand9342.zone(2e9)))
        assertEquals("thin", Verdict.UNPROVEN, SetupBand9342.verdict(11, -330.0, 9_900.0, 6, -180.0, 5, -150.0))
        assertEquals(Verdict.LOSES, SetupBand9342.verdict(12, -360.0, 10_800.0, 6, -180.0, 6, -180.0))
        assertEquals("a flat hour's cost-sized drift is not a loss", Verdict.UNPROVEN, SetupBand9342.verdict(16, -48.0, 144.0, 8, -24.0, 8, -24.0))
        assertEquals(Verdict.PAYS, SetupBand9342.verdict(20, 800.0, 32_000.0, 10, 400.0, 10, 400.0))
        assertEquals("one half negative", Verdict.UNPROVEN, SetupBand9342.verdict(20, 800.0, 33_000.0, 10, 900.0, 10, -100.0))
    }

    @Test fun theShippedRowsGiveEachLaneAndSetupItsOwnBand() {
        SetupBand9342.resetForTest()
        GZIPInputStream(File("src/main/assets/research_seed_8990.bin").inputStream()).bufferedReader().forEachLine { l ->
            if (l.isBlank()) return@forEachLine
            val o = JSONObject(l); val lane = o.optString("lane")
            if (lane.startsWith("LPSTATE") || lane.startsWith("SETUP") || lane.startsWith("PLANWAIT") || o.isNull("net")) return@forEachLine
            SetupBand9342.learn(lane, o.optString("setup"), o.optString("mint"), o.optDouble("mcap", Double.NaN), o.optDouble("net", Double.NaN))
        }
        // the same launch setup pays in one zone and loses in the next, and each lane reads its own record
        assertEquals(Verdict.LOSES, SetupBand9342.verdictOf("SHITCOIN", "LAUNCH_CONTINUATION", 4_000.0))
        assertEquals(Verdict.PAYS, SetupBand9342.verdictOf("SHITCOIN", "LAUNCH_CONTINUATION", 15_000.0))
        assertEquals(Verdict.PAYS, SetupBand9342.verdictOf("MOONSHOT", "LAUNCH_CONTINUATION", 15_000.0))
        assertEquals(Verdict.LOSES, SetupBand9342.verdictOf("EXPRESS", "IGNITION_5M", 7_000.0))
        assertEquals(Verdict.LOSES, SetupBand9342.verdictOf("QUALITY", "IGNITION_5M", 200_000.0))
        assertEquals("a different setup of the same lane in the same zone is its own record", Verdict.UNPROVEN, SetupBand9342.verdictOf("QUALITY", "HIGHER_LOW_PULLBACK", 20_000.0))
        assertEquals("flat, not losing", Verdict.UNPROVEN, SetupBand9342.verdictOf("QUALITY", "QUIET_ACCUMULATION", 2_000_000.0))
        assertEquals(Verdict.UNPROVEN, SetupBand9342.verdictOf("SHITCOIN", "NO_TRIGGER", 4_000.0))
        assertEquals(Verdict.UNPROVEN, SetupBand9342.verdictOf("SHITCOIN", "LAUNCH_CONTINUATION", Double.NaN))
        assertTrue(SetupBand9342.statusLine().contains("SHITCOIN{pays[LAUNCH_CONTINUATION@10-20k"))
        SetupBand9342.resetForTest()
    }

    @Test fun aCoinCountsOncePerLaneAndSetup() {
        SetupBand9342.resetForTest()
        repeat(40) { SetupBand9342.learn("EXPRESS", "X_SETUP", "MINT1", 7_000.0, -50.0) }
        assertEquals(Verdict.UNPROVEN, SetupBand9342.verdictOf("EXPRESS", "X_SETUP", 7_000.0))
        for (k in 0 until 12) SetupBand9342.learn("EXPRESS", "X_SETUP", "M$k", 7_000.0, -50.0)
        assertEquals(Verdict.LOSES, SetupBand9342.verdictOf("EXPRESS", "X_SETUP", 7_500.0))
        assertEquals("the next zone is untouched", Verdict.UNPROVEN, SetupBand9342.verdictOf("EXPRESS", "X_SETUP", 12_000.0))
        assertEquals("another lane is untouched", Verdict.UNPROVEN, SetupBand9342.verdictOf("MOONSHOT", "X_SETUP", 7_500.0))
        SetupBand9342.resetForTest()
    }

    @Test fun liquidityAndAgeZonesKeepTheirOwnRecords9345() {
        SetupBand9342.resetForTest()
        assertEquals(-1, SetupBand9342.liqZone(0.0)); assertEquals(0, SetupBand9342.ageZone(0.0)); assertEquals(-1, SetupBand9342.ageZone(Double.NaN))
        // same cap zone throughout; thin pools lose, deep pools pay; young coins lose
        for (k in 0 until 12) SetupBand9342.learn("EXPRESS", "Y_SETUP", "T$k", Double.NaN, -40.0, liqUsd = 3_000.0, ageMin = 1.0)
        for (k in 0 until 20) SetupBand9342.learn("EXPRESS", "Y_SETUP", "D$k", Double.NaN, 40.0 + k, liqUsd = 30_000.0, ageMin = 30.0)
        assertEquals(Verdict.LOSES, SetupBand9342.verdictOf("EXPRESS", "Y_SETUP", 15_000.0, liqUsd = 3_500.0))
        assertEquals(Verdict.PAYS, SetupBand9342.verdictOf("EXPRESS", "Y_SETUP", 15_000.0, liqUsd = 40_000.0))
        assertEquals("a losing zone outranks a paying one", Verdict.LOSES, SetupBand9342.verdictOf("EXPRESS", "Y_SETUP", 15_000.0, liqUsd = 40_000.0, ageMin = 1.5))
        assertEquals(Verdict.UNPROVEN, SetupBand9342.verdictOf("EXPRESS", "Y_SETUP", 15_000.0))
        assertTrue(SetupBand9342.statusLine().contains("Y_SETUP@liq25-50k"))
        SetupBand9342.resetForTest()
    }

    @Test fun eachTradingModeKeepsItsOwnRecord9347() {
        SetupBand9342.resetForTest()
        assertEquals("PUMP_SNIPER", SetupBand9342.modeKey9347(" pump_sniper ")); assertEquals("", SetupBand9342.modeKey9347("a b")); assertEquals("", SetupBand9342.modeKey9347(null))
        for (k in 0 until 12) SetupBand9342.learn("MOONSHOT", "Z_SETUP", "P$k", Double.NaN, -40.0, mode = "MICRO_CAP")
        for (k in 0 until 20) SetupBand9342.learn("MOONSHOT", "Z_SETUP", "Q$k", Double.NaN, 40.0 + k, mode = "PUMP_SNIPER")
        assertEquals(Verdict.LOSES, SetupBand9342.verdictOf("MOONSHOT", "Z_SETUP", Double.NaN, mode = "MICRO_CAP"))
        assertEquals(Verdict.PAYS, SetupBand9342.verdictOf("MOONSHOT", "Z_SETUP", Double.NaN, mode = "PUMP_SNIPER"))
        assertEquals("another mode has no record", Verdict.UNPROVEN, SetupBand9342.verdictOf("MOONSHOT", "Z_SETUP", Double.NaN, mode = "SLEEPER"))
        assertEquals("another lane has no record", Verdict.UNPROVEN, SetupBand9342.verdictOf("EXPRESS", "Z_SETUP", Double.NaN, mode = "MICRO_CAP"))
        assertTrue(SetupBand9342.statusLine().contains("Z_SETUP@mode:PUMP_SNIPER"))
        val row = com.lifecyclebot.engine.truth.ResearchRows8877.line8877(1L, 1L, "m", "MOONSHOT", true, "S", "Z_SETUP", 0.0, 0.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, "r", mode9347 = "MICRO_CAP")
        assertEquals("MICRO_CAP", org.json.JSONObject(row).optString("mode9347"))
        val lab = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(lab.contains("it.mode9347 = SetupBand9342.modeOf9347(ts, nowMs)") && lab.contains("mode9347 = o.mode9347))"))
        SetupBand9342.resetForTest()
    }

    @Test fun aRowThatEndsAtItsOwnHighWithNoLowIsCounted9348() {
        assertTrue(SetupBand9342.frozenHigh9348(53.7, 53.7, 0.0)); assertTrue(SetupBand9342.frozenHigh9348(120.0, 120.4, Double.NaN))
        assertFalse("a seen win gave something back", SetupBand9342.frozenHigh9348(40.0, 61.0, 0.0))
        assertFalse("a seen low", SetupBand9342.frozenHigh9348(53.7, 53.7, -12.0))
        assertFalse("a flat hour", SetupBand9342.frozenHigh9348(3.0, 3.0, 0.0)); assertFalse(SetupBand9342.frozenHigh9348(-30.0, 0.0, -45.0))
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LanePocket8934.kt").readText()
        assertTrue(src.contains("if (SetupBand9342.frozenHigh9348(d(\"gross\"), d(\"peakPct\"), d(\"minPct\"))) SetupBand9342.noteFrozen9348()   // V5.0.9348"))
    }

    @Test fun theBandIsLaidOverTheLanesSheetAndWired() {
        val avoid = CandidateAdmission8136.SHEET_AVOID_8323; val favour = CandidateAdmission8136.SHEET_FAVOUR_8323
        val sheet = mapOf("C" to avoid, "D" to favour)
        val v = mapOf("A" to Verdict.LOSES, "B" to Verdict.PAYS, "C" to Verdict.PAYS, "D" to Verdict.LOSES, "E" to Verdict.UNPROVEN)
        val out = SetupBand9342.overlay("X", sheet, listOf("A", "B", "C", "D", "E"), 1.0, verdictFor = { v.getValue(it) })
        assertEquals(mapOf("A" to avoid, "B" to favour, "C" to avoid, "D" to avoid), out)
        assertSame("nothing proven: the sheet itself", sheet, SetupBand9342.overlay("X", sheet, listOf("E"), 1.0, verdictFor = { Verdict.UNPROVEN }))
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(adm.contains("readAdmissionSheet8323(ts, lane, setups.map { it.id }, selected, nowMs, safetyRefusal8323, sheetNeutralOrigins8323)"))
        val helper = adm.substringAfter("internal fun readAdmissionSheet8323(")
        assertTrue(helper.contains("SetupBand9342.overlay(lane.trim().uppercase(), sheet,"))
        assertTrue(helper.contains("(setupIds + listOfNotNull(selected)).distinct(), ts.lastMcap, ts.lastLiquidityUsd,"))
        assertTrue(helper.contains("try { EdgeModel8537.rawFor8610(ts, lane, nowMs).ageMin } catch (_: Throwable) { Double.NaN },"))
        assertTrue(adm.contains("SetupBand9342.modeOf9347(ts, nowMs)) } catch (_: Throwable) { sheet }"))
        val pocket = File("src/main/kotlin/com/lifecyclebot/engine/truth/LanePocket8934.kt").readText()
        assertTrue(pocket.indexOf("SetupBand9342.learn(lane, o.optString(\"setup\"), ResearchAsset9085.identity(o), mcap, graded, d(\"liq\"), rowExtras9002(o).first, o.optString(\"mode9347\"))") in 1 until pocket.lastIndexOf("if (!inBand8934(mcap, lo, hi)) return"))
        assertTrue(pocket.contains("SetupBand9342.statusLine()"))
    }
}
