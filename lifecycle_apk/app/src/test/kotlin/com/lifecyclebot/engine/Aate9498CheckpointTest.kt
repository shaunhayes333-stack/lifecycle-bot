package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PeakFlush9498
import com.lifecyclebot.engine.truth.RunnerCheckpoint9498
import com.lifecyclebot.engine.truth.RunnerProof9498
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9498CheckpointTest {
    @get:Rule val dir = TemporaryFolder()

    @Test fun incompleteRecordDoesNotAuthorizeOverwritingTheSource() {
        val f = dir.newFile().apply { writeText("1\nbad\n3\n") }
        val c = RunnerCheckpoint9498()
        assertNull(c.write<Int>(f, { error("before restore") }) { "" })
        c.restore(f, String::toIntOrNull) { assertEquals(listOf(1, 3), it) }
        assertNull(c.write(f, { listOf(4) }) { it.toString() })
        assertEquals("1\nbad\n3\n", f.readText())
        assertTrue(c.status().contains("readOnly=true failed=1"))
    }

    @Test fun failedEncodePreservesLastCheckpointAndNextAttemptCanRecover() {
        val f = File(dir.root, "ledger")
        val c = RunnerCheckpoint9498()
        c.restore(f, String::toIntOrNull) { assertTrue(it.isEmpty()) }
        assertEquals(f, c.write(f, { listOf(3) }) { it.toString() })
        try {
            c.write(f, { listOf(4, 5) }) { if (it == 5) error("interrupt") else it.toString() }
            fail("encoder error ignored")
        } catch (e: IllegalStateException) { assertEquals("interrupt", e.message) }
        assertEquals(listOf("3"), f.readLines())
        assertFalse(File(dir.root, "ledger.next").exists())
        c.write(f, { listOf(6) }) { it.toString() }
        RunnerCheckpoint9498().restore(f, String::toIntOrNull) { assertEquals(listOf(6), it) }
    }

    @Test fun simultaneousExportWaitsForRestoreAndSnapshotsInsideTheWriter() {
        val f = dir.newFile().apply { writeText("5\n") }
        val c = RunnerCheckpoint9498()
        val readers = Executors.newFixedThreadPool(2)
        val reading = CountDownLatch(1)
        val writing = CountDownLatch(1)
        val values = mutableListOf<Int>()
        try {
            val restored = readers.submit {
                c.restore(f, String::toIntOrNull) {
                    reading.countDown()
                    assertTrue(writing.await(5, TimeUnit.SECONDS))
                    values.addAll(it)
                }
            }
            val saved = readers.submit<File?> {
                assertTrue(reading.await(5, TimeUnit.SECONDS))
                writing.countDown()
                c.write(f, { values + 6 }) { it.toString() }
            }
            restored.get(10, TimeUnit.SECONDS)
            assertEquals(f, saved.get(10, TimeUnit.SECONDS))
            assertEquals(listOf("5", "6"), f.readLines())
            c.restore(f, String::toIntOrNull) { fail("read twice") }
        } finally { readers.shutdownNow() }
    }

    @Test fun burstDuringSlowWriteTakesExactlyOneMoreTurn() {
        val p = PeakFlush9498()
        assertTrue(p.request())
        repeat(1000) { assertFalse(p.request()) }
        p.starting()
        repeat(1000) { assertFalse(p.request()) }
        assertTrue(p.again())
        assertFalse(p.request())
        p.starting()
        assertFalse(p.again())
        assertFalse(p.active)
        assertTrue(p.request())
    }

    @Test fun theAbsenceOfARefusalIsNotAnAllow() {
        val p = RunnerProof9498
        assertEquals("ADMISSION_AND_FDG_MISSING", p.missing("", "", ""))
        assertEquals("ADMISSION_ONLY_FDG_MISSING", p.missing("ADMIT:EDGE@CORE", "", ""))
        assertEquals("NO_CONFIRMED_ALLOW", p.missing("", "ALLOW_PENDING", ""))
        assertNull(p.missing("", "ALLOW", ""))
        assertNull(p.missing("", "", "NO_CAPITAL"))
    }

    @Test fun crossLaneAndLaterPriceReadsStaySeparate() {
        fun why(lane: String = "CORE", window: Long = 20000, px: Long = 5000, at: Long = 20000) =
            RunnerProof9498.comparison("CORE", "core", lane, 20000, window, px, at)
        assertEquals("TIME_AND_LANE_ONLY", why())
        assertEquals("DIFFERENT_LANES", why("QUALITY"))
        assertEquals("LANE_UNKNOWN", why(""))
        assertEquals("DIFFERENT_READS", why(window = 19999))
        assertEquals("AFTER_DETECTION", why(window = 20026))
        assertEquals("STALE_PRICE", why(px = 4999))
        assertEquals("PRICE_AFTER_READ", why(px = 20001))
        assertEquals("PRICE_CLOCK_MISSING", why(px = 0))
        assertEquals("MISSING_OBSERVATION", why(window = 0))
        assertEquals("NO_DETECTION_CLOCK", why(at = 0))
    }
}
