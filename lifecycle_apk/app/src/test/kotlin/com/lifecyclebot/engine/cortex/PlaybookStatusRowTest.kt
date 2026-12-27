package com.lifecyclebot.engine.cortex

import java.io.File
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.*
import org.junit.Test

class PlaybookStatusRowTest {
    @Test fun auditReadsEveryLaneOnceWithoutCountingOtherGradesOrInventingMatches() {
        val a = AtomicLong(2)
        val counts = mapOf("A|MATCHED" to a, "B|MATCHED" to AtomicLong(3),
            "B|NO_MATCH" to AtomicLong(5), "C|MATCHES_UNRANKABLE" to AtomicLong(4))
        val observed = requireNotNull(PlaybookActivity.read(counts))
        a.incrementAndGet()
        assertEquals(14L, observed.evaluations)
        assertEquals(5L, observed.matched)
        assertEquals(6L, PlaybookActivity.read(counts)?.matched)
        assertEquals(0L, PlaybookActivity.read(mapOf("A|NO_MATCH" to a))?.matched)
        assertNull(PlaybookActivity.read(emptyMap()))
        assertNull(PlaybookActivity.read(mapOf("A|MATCHED" to AtomicLong(-1))))
        assertNull(PlaybookActivity.read(counts + ("D|MATCHED" to AtomicLong(Long.MAX_VALUE))))
    }

    @Test fun preservesCappedExecutableRawAndRealisedEvidence() {
        val row = PlaybookStatusRow("S", -2.5, 8, 1.0, 400.0, 0.0, 0.25, 0.50, " local=3 hive=5/5")
        assertEquals("S[n8 %+.1f%%~raw%+.1f%% exec%+.1f%% exp %+.1f auth=%.2f(labels %.2f, realisedCap8291) local=3 hive=5/5]"
            .format(1.0, 400.0, 0.0, -2.5, 0.25, 0.50), row.render())
    }

    @Test fun separatesMissingFromZeroAndDoesNotInventAnExecutableDelta() {
        val prior = PlaybookStatusRow("A", 0.0, null, null, null, null, 0.0, 0.0, "")
        val zero = PlaybookStatusRow("A", 0.0, 1, 0.0, null, null, 0.0, 0.0, "")
        assertEquals("A[prior %+.1f]".format(0.0), prior.render())
        assertEquals("A[n1 %+.1f%% exp %+.1f]".format(0.0, 0.0), zero.render())
    }

    @Test fun reportKeepsTheSetupReadTogetherAndReleasesBeforeRendering() {
        val path = "src/main/kotlin/com/lifecyclebot/engine/cortex/LanePlaybook7907.kt"
        val source = listOf("", "app/", "lifecycle_apk/app/").map { File(it + path) }.first { it.isFile }.readText()
        val audit = listOf("", "app/", "lifecycle_apk/app/").map {
            File(it + path.replace("LanePlaybook7907", "CortexAudit8169"))
        }.first { it.isFile }.readText()
        assertTrue(audit.contains("LanePlaybook7907.activityForAudit()"))
        assertFalse(audit.contains("LanePlaybook7907.statusLine()"))
        val capture = source.substringAfter("private fun statusRow(").substringBefore("fun statusLine()")
        assertTrue(capture.contains("PlaybookStatusRow = synchronized(this) {"))
        for (read in listOf("statRaw8187(", "stat(lane, id)", "expected(", "priorOf(", "setupAuthority8291(", "hiveNote8291("))
            assertTrue(read, capture.contains(read))
        for (slow in listOf(".render()", ".format(", "joinToString(", "sortedBy", "statusLine8295("))
            assertFalse(slow, capture.contains(slow))
        val report = source.substringAfter("fun statusLine(): String {").substringBefore("fun namedSetup8392(")
        assertTrue(report.contains("statusRow(lane, id).render()"))
        assertTrue(report.contains("synchronized(tally) { tally.copyOf() }"))
        assertFalse(report.contains("synchronized(this)"))
    }
}
