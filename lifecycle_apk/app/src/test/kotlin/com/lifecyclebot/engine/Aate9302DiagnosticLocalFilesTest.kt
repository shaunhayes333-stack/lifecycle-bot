package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Aate9302DiagnosticLocalFilesTest {
    @Test fun restartRemovesOnlyIncompleteDiagnosticFilesEvenWhenTheirClockIsRecent() {
        val dir = Files.createTempDirectory("aate-diagnostic-retention").toFile()
        try {
            val orphan = File(dir, "aate_auto_diagnostics_123.jsonl.gz.tmp").apply { writeText("incomplete") }
            val complete = File(dir, "aate_auto_diagnostics_122.jsonl.gz").apply { writeText("completed evidence") }
            val unrelated = File(dir, "journal.jsonl.tmp").apply { writeText("source journal") }
            val malformed = File(dir, "aate_auto_diagnostics_not-a-time.jsonl.gz.tmp").apply { writeText("unrelated") }
            assertEquals(1, DiagnosticLocalFiles9302.removeIncomplete(dir))
            assertFalse(orphan.exists())
            assertEquals("completed evidence", complete.readText())
            assertEquals("source journal", unrelated.readText())
            assertTrue(malformed.exists())
            assertEquals(0, DiagnosticLocalFiles9302.removeIncomplete(dir))
        } finally { dir.deleteRecursively() }
    }

    @Test fun anAbnormalBacklogIsCleanedInBoundedBatchesBeforeAnotherCapture() {
        val dir = Files.createTempDirectory("aate-diagnostic-backlog").toFile()
        try {
            repeat(3) { File(dir, "aate_auto_diagnostics_$it.jsonl.gz.tmp").writeText("incomplete") }
            try {
                DiagnosticLocalFiles9302.removeIncomplete(dir, maxFiles=2)
                fail("unfinished cleanup must stop new capture creation")
            } catch (_: IllegalStateException) { }
            assertEquals(1, dir.listFiles()!!.size)
            assertEquals(1, DiagnosticLocalFiles9302.removeIncomplete(dir, maxFiles=2))
            assertEquals(0, dir.listFiles()!!.size)
        } finally { dir.deleteRecursively() }
    }
}
