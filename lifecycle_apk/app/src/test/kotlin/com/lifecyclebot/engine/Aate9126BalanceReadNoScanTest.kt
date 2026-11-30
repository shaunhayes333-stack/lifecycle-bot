package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9126 — the UI balance read never computes the forensic health scan under its lock (CI smoke ANR, 30 Nov). */
class Aate9126BalanceReadNoScanTest {
    @Test fun theHealthLineIsServedFromItsCacheNotComputedInline() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/UnifiedAccountSnapshot6635.kt").readText()
        val read = src.substring(src.indexOf("fun read(surface: String"))
        assertTrue(read.contains("val forensicLine = healthLine9126()"))
        assertFalse("no inline scan inside read()", read.substringBefore("\n    }\n").contains("ForensicReconciliation6635.healthLine6635()"))
        assertTrue(src.contains("}, \"health-6635-9126\").apply { isDaemon = true }.start()"))
        assertNotNull(UnifiedAccountSnapshot6635.read("test-9126", "paper"))
    }
}
