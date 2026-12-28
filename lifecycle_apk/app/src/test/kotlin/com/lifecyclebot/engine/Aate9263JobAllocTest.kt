package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9263 — the jobs outside the pipeline passes are metered by name in the allocation windows. */
class Aate9263JobAllocTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aClosedWindowMetersNothingAndRunsTheJob() = inClosedAllocWindow9467 {
        assertNull("the explicit closed window does not meter a job", AllocMeter9261.begin9263())
        assertEquals(7, AllocMeter9261.meter9263("T9263") { 7 })
        AllocMeter9261.end9263("T9263", null)
        assertTrue(!AllocMeter9261.statusLine9261().contains("T9263{"))
    }

    @Test fun wired() {
        val bs = src("engine/BotService.kt")
        assertTrue(bs.contains("learnJob9850(\"LABELER_7731\") { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.tick(price9850, nowShadow7307) }"))
        assertTrue(bs.contains("AllocMeter9261.meter9263(name) { block() }"))   // V5.0.9850 — every learning job is metered by its name
        assertTrue(bs.contains("AllocMeter9261.end9263(\"SHADOW_EVIDENCE_8372\", a9263)"))
        assertTrue(src("engine/ToolkitSignalSheet.kt").contains("AllocMeter9261.end9263(\"TOOLKIT_SHEET_REFRESH\", a9263)"))
        assertTrue(src("network/TelegramScraper.kt").contains("AllocMeter9261.meter9263(\"TELEGRAM_PARSE\")"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 368. The jobs outside the passes are metered (9263)"))
    }
}
