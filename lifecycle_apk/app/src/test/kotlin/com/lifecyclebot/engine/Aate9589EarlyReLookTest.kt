package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SurvivorFollow9582
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9589 (R167) — a followed coin is re-looked at a 1.25x-3x step inside its first 15 minutes; the door reads the coin's own top holders and pool. */
class Aate9589EarlyReLookTest {
    private val t0 = 1_797_400_000_000L
    private val min = 60_000L
    private fun counts() = SurvivorFollow9582.countsForTest()
    private fun mark(m: String, px: Double, at: Long) = SurvivorFollow9582.onMark(m, px, at, at, "pump.curve")
    private fun fresh(block: (MutableList<String>) -> Unit) {
        SurvivorFollow9582.resetForTest()
        val fired = ArrayList<String>()
        SurvivorFollow9582.onReLook = { m, k -> fired.add("$m#$k") }
        try { block(fired) } finally { SurvivorFollow9582.resetForTest() }
    }
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/engine/$rel").readText()

    @Test fun theStepIsOneAndAQuarterToUnderThreeTimesFreshAndInsideFifteenMinutes() {
        assertFalse(SurvivorFollow9582.earlyStep9589(1.249, 1.0, 0L, min))
        assertTrue(SurvivorFollow9582.earlyStep9589(1.25, 1.0, 0L, min))
        assertTrue(SurvivorFollow9582.earlyStep9589(2.99, 1.0, 60_000L, 15 * min))
        assertFalse("3x or more is not an early step", SurvivorFollow9582.earlyStep9589(3.0, 1.0, 0L, min))
        assertFalse("print older than 60 s", SurvivorFollow9582.earlyStep9589(1.5, 1.0, 60_001L, min))
        assertFalse("after the first 15 minutes", SurvivorFollow9582.earlyStep9589(1.5, 1.0, 0L, 15 * min + 1))
        assertFalse(SurvivorFollow9582.earlyStep9589(1.5, 0.0, 0L, min))
        assertFalse(SurvivorFollow9582.earlyStep9589(Double.NaN, 1.0, 0L, min))
    }

    @Test fun anEarlyStepAsksForOnePassOpensNoShadowBuyAndIsValidForAMinute() = fresh { fired ->
        SurvivorFollow9582.onPublished("E", "QUALIFIED", t0)
        mark("E", 1.0, t0 + 1_000L)
        assertFalse("1.2x is under the step", mark("E", 1.2, t0 + 1 * min))
        assertTrue(SurvivorFollow9582.earlyStepFor9589("E", t0 + 1 * min).isNaN())
        assertTrue(mark("E", 1.4, t0 + 2 * min))
        assertEquals(1, fired.size)
        assertEquals("an early step is not a doubling", 0L, counts()[2])
        assertEquals("and opens no shadow buy: that record grades the 2x rule only", 0L, counts()[5])
        assertEquals(1.4, SurvivorFollow9582.earlyStepFor9589("E", t0 + 2 * min + 30_000L), 1e-9)
        assertTrue("the step lapses after 60 s", SurvivorFollow9582.earlyStepFor9589("E", t0 + 3 * min + 1).isNaN())
        assertTrue("a coin that is not followed has none", SurvivorFollow9582.earlyStepFor9589("NOPE", t0 + 2 * min).isNaN())
    }

    @Test fun theNextStepIsMeasuredFromTheLastEarlyLookAndTheDoublingRuleKeepsItsOwnLook() = fresh { fired ->
        SurvivorFollow9582.onPublished("N", "QUALIFIED", t0)
        mark("N", 1.0, t0 + 1_000L)
        assertTrue(mark("N", 1.3, t0 + 2 * min))                                   // early, base 1.0 -> 1.3
        assertFalse("1.5 is 1.15x the 1.3 early look", mark("N", 1.5, t0 + 4 * min))
        assertTrue("2.0 is 2x the untouched 1.0 look: a doubling", mark("N", 2.0, t0 + 6 * min))
        assertEquals(1L, counts()[2]); assertEquals(1L, counts()[5])
        assertTrue("the doubling is not an early step", SurvivorFollow9582.earlyStepFor9589("N", t0 + 6 * min).isNaN())
        assertEquals(2, fired.size)
    }

    @Test fun adverseControlsNoStepAfterFifteenMinutesNoneAtThreeTimesAndRateLimitsHold() = fresh { fired ->
        SurvivorFollow9582.onPublished("L", "QUALIFIED", t0)
        mark("L", 1.0, t0 + 1_000L)
        assertFalse("16 minutes after the first qualification", mark("L", 1.6, t0 + 16 * min))
        SurvivorFollow9582.onPublished("J", "QUALIFIED", t0)
        mark("J", 1.0, t0 + 1_000L)
        assertTrue("5x is a doubling, never an early step", mark("J", 5.0, t0 + 2 * min))
        assertTrue(SurvivorFollow9582.earlyStepFor9589("J", t0 + 2 * min).isNaN())
        SurvivorFollow9582.onPublished("P", "QUALIFIED", t0)
        mark("P", 1.0, t0 + 1_000L)
        assertTrue(mark("P", 1.3, t0 + 2 * min))
        assertFalse("same coin inside 60 s", mark("P", 1.7, t0 + 2 * min + 20_000L))
        val before = fired.size
        for (n in 0 until 30) { SurvivorFollow9582.onPublished("M$n", "READY", t0 + 5 * min); mark("M$n", 1.0, t0 + 5 * min + 1) }
        var ok = 0
        for (n in 0 until 30) if (mark("M$n", 1.5, t0 + 8 * min)) ok++
        assertEquals("20 re-looks a minute overall, early steps included", 20, ok)
        assertEquals(before + 20, fired.size)
    }

    @Test fun theDoorReadsTheCoinsOwnTopHoldersAndPoolAndIsWiredOnItsOwnDoor() {
        val door = src("truth/EarlyReLook9589.kt")
        assertTrue(door.contains("topPct > 0.0 && topPct <= MAX_TOP_PCT_9589 && liqUsd.isFinite() && liqUsd >= MIN_LIQ_USD_9589"))
        assertTrue(door.contains("private const val MAX_TOP_PCT_9589 = 19.0") && door.contains("private const val MIN_LIQ_USD_9589 = 15_300.0"))
        assertTrue("no live step, no record", door.contains("if (step.isNaN() || !AgreementPocket8874.memeLane8895(lane)) return null"))
        assertTrue(door.contains("EdgeModel8537.rawFor8610(ts, lane, nowMs)") && door.contains("if (!reads9589(step, raw.top, raw.liq))"))
        assertFalse("the door sends no order", door.contains("Executor") || door.contains("liveBuy") || door.contains("doBuy"))
        assertTrue(src("truth/CandidateAdmission8136.kt").contains("yield(try { EarlyReLook9589.evidence9589(ts, lane, nowMs) }"))
        assertTrue(src("truth/LiveDiscipline8985.kt").contains("EarlyReLook9589.KIND_9589"))
        assertTrue(src("truth/LaneAuthority8577.kt").contains("EarlyReLook9589.KIND_9589"))
        assertTrue(src("DiagnosisBrief8438.kt").contains("EarlyReLook9589.line9589()"))
    }
}
