package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.*
import org.junit.Assert.*
import org.junit.Test

class Aate9482HeapTest {
    @Test fun everyPriorIdSurvivesGrowthDuplicatesAndHashCollisions() {
        val ids = ExactReplayIds9482()
        assertEquals("Aa".hashCode(), "BB".hashCode())
        ids.add("Aa")
        assertFalse("BB" in ids)
        ids.add("BB")
        repeat(10_000) { ids.add("entry-$it"); ids.add("entry-$it") }
        assertEquals(10_002, ids.size)
        repeat(10_000) { assertTrue("entry-$it" in ids) }
        assertTrue("Aa" in ids && "BB" in ids)
        assertFalse("entry-10000" in ids)
    }

    @Test fun historicalWorkingSetHasABoundAndRefreshesOnlyTheExactPosition() {
        val cache = ClosedReadCache9482<Int>(128)
        repeat(128) { cache.put("p$it", it) }
        assertEquals(0, cache.get("p0"))
        cache.put("p128", 128)
        assertNull(cache.get("p1"))
        assertEquals(0, cache.get("p0"))
        repeat(10_000) { cache.put("p$it", it) }
        assertEquals(128, cache.size())
        cache.remove("p9999")
        assertNull(cache.get("p9999"))
        cache.clear()
        assertEquals(0, cache.size())
    }

    @Test fun numericReaderMatchesOldBitsAndWidthIncludingMissingFields() {
        val csv = "-0.0,0.0,1.0,1.233E-8,,NaN,Infinity,-5.02,broken,4.9E-324,"
        val old = csv.split(',').map { (it.toDoubleOrNull() ?: Double.NaN).toRawBits() }
        val parsed = LaunchNumbers9482.read(csv, old.size)!!
        assertEquals(old, parsed.map { it.toRawBits() })
        assertNull(LaunchNumbers9482.read(csv, old.size - 1))
        assertNull(LaunchNumbers9482.read(csv, old.size + 1))
    }

    @Test fun advisorCannotSlowEitherClockOrRequestFullExport() {
        assertTrue(AdvisorHealth9482.slows("pollSeconds", 5.0))
        assertTrue(AdvisorHealth9482.slows("scanIntervalSecs", 10.0))
        assertFalse(AdvisorHealth9482.slows("pollSeconds", -1.0))
        assertFalse(AdvisorHealth9482.slows("other", 1.0))
        for (file in listOf("SelfHealingAdvisor", "truth/AutoPipelineAdvisor6462", "AdvisorHealth9482")) {
            val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/$file.kt").readText()
            assertFalse(src.contains("PipelineHealthCollector.dumpText("))
            assertFalse(src.contains("ReportingHub.buildText("))
        }
    }
}
