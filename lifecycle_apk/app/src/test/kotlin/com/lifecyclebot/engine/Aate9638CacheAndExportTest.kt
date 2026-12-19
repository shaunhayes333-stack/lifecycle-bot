package com.lifecyclebot.engine

import com.lifecyclebot.engine.execution.ForensicReportExporter
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** 9638 — cache age begins at completion and forensic export never fills the Binder transaction. */
class Aate9638CacheAndExportTest {
    private fun snapshot(at: Long = 1_000L, fingerprint: Int = 81, hunter: String? = "pick") =
        SpecialistBrainBridge7542.Snapshot("mint9638", fingerprint, at, emptyMap(), hunterPickKey9465 = hunter)

    @Test fun slowNativeBuildKeepsItsCausalClockButGetsAFullPostCompletionCacheWindow() {
        val s = snapshot(at = 1_000L)
        val completed = 9_000L
        assertEquals("assessment time is causal, not rewritten to completion", 1_000L, s.evaluatedAtMs)
        assertTrue(SpecialistBrainBridge7542.completedCacheReusable9638(s, completed, 81, 11_500L, "pick"))
        assertFalse(SpecialistBrainBridge7542.completedCacheReusable9638(s, completed, 81, 11_501L, "pick"))
        assertFalse(SpecialistBrainBridge7542.completedCacheReusable9638(s, completed, 82, 9_001L, "pick"))
        assertFalse(SpecialistBrainBridge7542.completedCacheReusable9638(s, completed, 81, 9_001L, "replacement"))
        assertFalse(SpecialistBrainBridge7542.completedCacheReusable9638(s, completed, 81, completed - 1L, "pick"))
        assertTrue(SpecialistBrainBridge7542.completedCacheReadable9638(completed, 14_000L))
        assertFalse(SpecialistBrainBridge7542.completedCacheReadable9638(completed, 14_001L))
    }

    @Test fun changedAuthorityIdentityCannotBePublishedForReuse() {
        assertTrue(SpecialistBrainBridge7542.stableNativePublication9638(7, 7, true, true, "a", "a"))
        assertFalse(SpecialistBrainBridge7542.stableNativePublication9638(7, 8, true, true, "a", "a"))
        assertFalse(SpecialistBrainBridge7542.stableNativePublication9638(7, 7, true, false, "a", "a"))
        assertFalse(SpecialistBrainBridge7542.stableNativePublication9638(7, 7, true, true, "a", "b"))
        assertTrue(ToolkitSignalSheet.stableSheetPublication9638(4, 4, false, false))
        assertFalse(ToolkitSignalSheet.stableSheetPublication9638(4, 5, false, false))
        assertFalse(ToolkitSignalSheet.stableSheetPublication9638(4, 4, false, true))
    }

    @Test fun forensicTextPreviewIsFarBelowTheBinderLimitAndTheFullFileStaysAttached() {
        val cap = ForensicReportExporter.MAX_BINDER_TEXT_CHARS_9638
        assertTrue(cap <= 64_000)
        assertEquals("small", ForensicReportExporter.binderSafeBody9638("small", 5L))
        val large = "x".repeat(1_600_000)
        val preview = ForensicReportExporter.binderSafeBody9638(large.take(cap + 1), large.length.toLong())
        assertTrue(preview.length < 65_000)
        assertTrue(preview.contains("attached file has the full 1600000-byte payload"))
        val source = File("src/main/kotlin/com/lifecyclebot/engine/execution/ForensicReportExporter.kt").readText()
        assertTrue(source.contains("putExtra(Intent.EXTRA_STREAM, uri)"))
        assertFalse(source.contains("file.readText().take(500_000)"))
    }
}
