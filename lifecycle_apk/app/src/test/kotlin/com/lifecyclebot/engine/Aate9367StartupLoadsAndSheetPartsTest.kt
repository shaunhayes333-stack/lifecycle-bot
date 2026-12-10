package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9367 — the four startup research-file loads are metered jobs; the sheet build is split by its heavy callees. */
class Aate9367StartupLoadsAndSheetPartsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theFourLoadsAreMeteredByName() {
        for ((f, n) in listOf("AgreementPocket8874" to "agreementLoad9367", "FilterLedger9078" to "filterLedgerLoad9367",
                "BasePocket8904" to "basePocketLoad9367", "LanePocket8934" to "lanePocketLoad9367"))
            assertTrue(f, src("engine/truth/$f.kt").contains("com.lifecyclebot.engine.JobCost8813.measureBackground8817(\"$n\")"))   // V5.0.9371 — metered and in the batch turn
    }

    @Test fun theSheetBuildIsSplitIntoItsCallees() {
        val t = src("engine/ToolkitSignalSheet.kt")
        for (p in listOf("SHEET_CHART_9367", "SHEET_V4_FRAGILITY_9367", "SHEET_CLASSIFY_9367", "SHEET_MOVEMENT_9367", "SHEET_NATIVE_9367"))
            assertEquals(p, 2, t.split("part9367(\"$p\")").size)
        assertEquals(7, JobCost8813.measure8813("t9367") { 7 })
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("The startup file loads and the sheet's parts are metered (9367)"))
    }
}
