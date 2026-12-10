package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9371 — the startup research scans take the batch turn; a coin heard without a break keeps its chart through quiet minutes. */
class Aate9371ScansTakeTurnsAndQuietChartsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theStartupScansAreBatchJobs() {
        for (n in listOf("filterLedgerLoad9367", "agreementLoad9367", "basePocketLoad9367", "lanePocketLoad9367"))
            assertTrue(n, n in JobCost8813.GATED_9033)
        // superseded by V5.0.9385 — the four loads are one shared read; its deferral is caught there and leaves every pocket unloaded
        assertTrue(src("engine/truth/ResearchScan9385.kt").contains("catch (_: com.lifecyclebot.engine.JobCost8813.BatchDeferred9043)"))
        for (f in listOf("AgreementPocket8874", "BasePocket8904", "FilterLedger9078", "LanePocket8934"))
            assertTrue(f, src("engine/truth/$f.kt").contains("ResearchScan9385.register9385(scan9385)"))
    }

    @Test fun quietMinutesAreFlatOnlyWhenTheCoinWasHeard() {
        assertFalse(MultiTimeframeCharts8521.heardThrough9371(null, 1_000L))
        assertFalse(MultiTimeframeCharts8521.heardThrough9371(1_001L, 1_000L))
        assertTrue(MultiTimeframeCharts8521.heardThrough9371(1_000L, 1_000L))
        val last = Candle(ts = 0L, priceUsd = 2.0, marketCap = 5.0, volumeH1 = 1.0, volume24h = 1.0, highUsd = 2.5, lowUsd = 1.5, openUsd = 1.8)
        val q = MultiTimeframeCharts8521.quietBars9371(last, 60_000L, 4 * 60_000L + 5_000L, 300)
        assertEquals(listOf(60_000L, 120_000L, 180_000L), q.map { it.ts })   // the bar still open is not filled
        assertTrue(q.all { it.synthetic && it.priceUsd == 2.0 && it.highUsd == 2.0 && it.lowUsd == 2.0 && it.periodVolumeUsd8521 == 0.0 })
        assertTrue("quiet past the window reads empty", MultiTimeframeCharts8521.quietBars9371(last, 60_000L, 400 * 60_000L, 300).isEmpty())
        val c = src("engine/truth/MultiTimeframeCharts8521.kt")
        assertTrue(c.contains("if (!heardThrough9371(live, close)) return emptyList()"))
        assertTrue(src("network/CurveTicks7968.kt").contains("if (ws === s) { ws = null; open = false; liveSince9371.clear() }"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("The startup scans take turns and a quiet coin keeps its chart (9371)"))
    }
}
