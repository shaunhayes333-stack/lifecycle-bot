package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9261 — the pipeline's stages are metered for the bytes their thread allocates (2 min in every 20). */
class Aate9261AllocMeterTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aPassStillTimesItsStagesWithTheMeterClosed() = inClosedAllocWindow9467 {
        val p = CycleClock9238.Pass9238()
        p.mark("A"); p.mark("B")
        assertTrue(p.stages.map { it.first } == listOf("A", "B"))
        assertTrue("the explicit closed window does not meter allocation", p.bytes9261.isEmpty())
    }

    @Test fun meteredStagesAreSummedPerStage() {
        AllocMeter9261.notePass9261(listOf("V3" to 2_097_152L, "LANES" to 1_048_576L))
        AllocMeter9261.notePass9261(listOf("V3" to 2_097_152L))
        val line = AllocMeter9261.statusLine9261()
        assertTrue(line, line.contains("V3{4MB 2048KB/pass}") && line.contains("LANES{1MB 1024KB/pass}"))
    }

    @Test fun wired() {
        val clock = src("engine/CycleClock9238.kt")
        assertTrue(clock.contains("if (p.bytes9261.isNotEmpty()) AllocMeter9261.notePass9261(p.bytes9261)"))
        assertTrue(src("engine/TradePath9074.kt").contains("AllocMeter9261.statusLine9261()"))
        assertTrue(src("engine/AllocMeter9261.kt").contains("android.os.Debug.getRuntimeStat(\"art.gc.bytes-allocated\")"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 366. Who allocates the gigabytes (9261)"))
    }
}
