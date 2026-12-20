package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** 9640: one clock fallback stays bounded and visible; causal input wakes remain separate. */
class Aate9533HeardRetryBudgetTest {
    private val clock = HeardClock9075
    private val t0 = 1_790_000_000_000L
    private val mint = "A".repeat(40)

    @Before fun before() = clock.resetForTest9075()
    @After fun after() = clock.resetForTest9075()

    @Test fun firstAttemptIsImmediateButUnchangedEpisodeGetsOnlyOnePreDeadlineFallback() {
        val calls = mutableListOf<Long>()
        clock.nudge9079 = { calls += it.mint.length.toLong(); it.finish9321(true) }
        clock.heard9075(mint, t0, "CREATE")
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 2_000, true)
        clock.sweep9075(t0 + 5_999, true)
        assertEquals("a returned pass is not fresh evidence", 1, calls.size)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals(2, calls.size)
        clock.sweep9075(t0 + 30_000, true)
        assertEquals("the fallback cannot become a polling loop", 2, calls.size)
        assertEquals(0L, clock.decidedTotal9075())
        assertNull(clock.timing9087(mint))
    }

    @Test fun unattemptedMintsKeepBothFirstAttemptSlotsAheadOfRetries() {
        val mints = listOf("A", "B", "C", "D").map { it.repeat(40) }
        mints.forEach { value -> clock.heard9075(value, t0, "PRINT") }
        val calls = mutableListOf<String>()
        clock.nudge9079 = { calls += it.mint; it.finish9321(false) }
        clock.sweep9075(t0 + 1_000, true)
        val firstSweep = calls.toSet()
        assertEquals(2, firstSweep.size)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(4, calls.size)
        assertEquals(mints.toSet(), calls.toSet())
        clock.sweep9075(t0 + 5_999, true)
        assertEquals("a retry cannot consume a not-yet-due slot", 4, calls.size)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals(6, calls.size)
        assertEquals(firstSweep, calls.takeLast(2).toSet())
        clock.sweep9075(t0 + 7_000, true)
        assertEquals(8, calls.size)
        assertEquals("equal heard timestamps have no lexical ordering contract",
            mints.toSet() - firstSweep, calls.takeLast(2).toSet())
        clock.sweep9075(t0 + 30_000, true)
        assertEquals(8, calls.size)
    }

    @Test fun pacingNeverRestartsOrRemovesTheFailedEpisode() {
        var calls = 0
        clock.nudge9079 = { calls++; it.finish9321(true) }
        clock.heard9075(mint, t0, "CREATE")
        for (second in 1..30) clock.sweep9075(t0 + second * 1_000L, true)
        assertEquals("one first pass and one fallback, not ten polling passes", 2, calls)
        val line = clock.line9075(t0 + 30_001)
        assertTrue(line.contains("heardRetry9533{handoffs=2 first=1 retry=1 fullPass=2 noFullPass=0 inFlight=0"))
        assertTrue(line.contains("fallbackCap9640=1 fallbackFromHeardMs=6000 minAfterFirstMs=3000"))
        assertTrue(line.contains("waitingPast5s=1"))
        assertTrue(line.contains("passed=0 failed=1 lateDecided=0 never=0 waitingPast10s=1"))
        assertNull(clock.timing9087(mint))
    }

    @Test fun productionHeardHandoffReturnsBeforeTheGenericSecondPass() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val method = source.substringAfter("private fun fastLaneEvaluate7277(")
            .substringBefore("private fun sealedEntryScore7688(")
        val onePass = "heardNudge9321 != null ||"
        assertTrue(method.contains(onePass))
        assertTrue(method.indexOf(onePass) < method.indexOf("delay(1_500L)"))
        assertFalse(method.contains("decided9075("))
    }
}
