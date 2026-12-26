package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136.Candidate8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import com.lifecyclebot.engine.truth.NamedSetup9742
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9742 — the ratchet, on the owner's own live paths of 26 December (net %, in order), and no live buy without a setup. */
class Aate9742RatchetAndSetupTest {
    private val floor = GreenFloor8363

    /** The net at the first mark at or under the ratcheted floor, or null when the path never touches it. */
    private fun soldAt(path: List<Double>): Double? {
        var peak = Double.NEGATIVE_INFINITY; var level = Double.NEGATIVE_INFINITY
        for (x in path) {
            if (x <= level) return x
            peak = maxOf(peak, x)
            val f = floor.floor8370(peak, 0.0)
            if (f.isFinite()) { assertTrue("a floor never goes down", maxOf(level, f) >= level); level = maxOf(level, f) }
        }
        return null
    }

    @Test fun thePeakIsLockedAndTheLockOnlyRises() {
        var last = 0.0
        for (peak in listOf(20.0, 30.0, 49.0, 60.0, 99.0, 100.0, 101.0, 139.0, 200.0, 214.0, 300.0, 1000.0, 5000.0)) {
            val f = floor.floor8370(peak, 0.0)
            assertTrue("$peak -> $f", f > last && f < peak); last = f
        }
        assertEquals(31.85, floor.floor8370(49.0, 0.0), 1e-9)
        assertEquals("a big runner keeps the room it had", 615.0, floor.floor8370(1000.0, 0.0), 1e-9)
        assertEquals("under +20 % nothing changed", 0.5, floor.floor8370(12.5, 0.0), 1e-9)
    }

    @Test fun hisPathsOfTheDay() {
        // BUBBLE (BxzcDU): peak +36.3 %, a fall to +17.4 %, a second peak of +49 %, sold at +5.6 %. The ratchet sells the first fall.
        assertEquals(17.4, soldAt(listOf(12.9, 21.6, 18.7, 33.6, 35.6, 36.3, 35.2, 32.7, 29.1, 28.1, 17.4, 19.5, 22.7, 49.0, 22.7, 4.6))!!, 1e-9)
        // E93x78: peak +30.0 %, then +19.3 %; sold at +10.2 %.
        assertEquals(19.3, soldAt(listOf(-8.9, 16.5, 3.4, 16.7, 10.1, 12.5, 30.0, 19.3, 23.7, 24.4, 16.0, 10.8, 5.2))!!, 1e-9)
        // CASTRO (A6oWKc), sold by hand at +108.9 %: every dip on the way is held.
        assertEquals(null, soldAt(listOf(10.2, 8.0, 2.2, 26.5, 19.2, 31.4, 43.4, 37.5, 45.3, 42.1, 78.5, 90.2, 112.3, 128.7, 138.7, 118.1, 104.2, 120.3, 129.9)))
        // 5PTAjr, sold by hand at +113.3 %.
        assertEquals(null, soldAt(listOf(-3.9, 37.5, 75.8, 94.9, 94.5, 119.9, 112.8)))
        // ALIEN (CdH3J7): +21.7 % to -21.7 % between two marks. No lock sells inside a gap.
        assertEquals(-21.7, soldAt(listOf(15.8, 21.7, 16.4, 20.5, 15.9, 20.5, -21.7))!!, 1e-9)
    }

    private fun candidate(selected: String?, stage: String, native: String? = null, fired: Set<String> = emptySet(), live: Boolean = true) =
        Candidate8136(mint = "m", lane = "MOONSHOT", selectedSetup = selected, stage = stage, nativeSetup8213 = native, firedSetups8528 = fired, live = live)
    private fun admit(setup: String?) = Decision8136(Terminal8136.ADMIT, "ANY_DOOR", true, setup, 5.0, emptyList())

    @Test fun noSetupIsNotBoughtWhateverDoorAdmitsIt() {
        for (none in listOf(null, "", "NONE", "NO_TRIGGER", "NO_SETUP", "UNKNOWN", "ALLOW")) {
            val d = NamedSetup9742.require(candidate(none, "UNKNOWN"), admit(none))
            assertEquals("$none", Terminal8136.REFUSE, d.terminal)
            assertEquals(NamedSetup9742.REASON_9742, d.reason)
        }
        // stage NO_SETUP: a picked label is not a setup that fired
        assertFalse(NamedSetup9742.require(candidate("TURNOVER_SPIKE", "NO_SETUP"), admit("TURNOVER_SPIKE")).admitted)
        assertTrue(NamedSetup9742.require(candidate("TURNOVER_SPIKE", "NO_SETUP", fired = setOf("TURNOVER_SPIKE")), admit("TURNOVER_SPIKE")).admitted)
        assertTrue(NamedSetup9742.require(candidate("IGNITION_BREAK", "FRESH_LAUNCH"), admit("IGNITION_BREAK")).admitted)
        assertTrue(NamedSetup9742.require(candidate(null, "UNKNOWN", native = "MICRO_CAP_IGNITION"), admit(null)).admitted)
        assertTrue("paper learns as before", NamedSetup9742.require(candidate(null, "NO_SETUP", live = false), admit(null)).admitted)
    }

    /** The chart of a coin on its curve, as the phone recorded it, read with its own dollars and with the curve's. */
    private fun phase(liq: Double, curve: Boolean, age: Double, vsPeak: Double, runup: Double, dd: Double, bp: Double, m5: Double) =
        TokenMetricStageRouter.chartStage8473(5, true, age, vsPeak, runup, dd, bp, 100.0 - bp, m5, TokenMetricStageRouter.phaseLiq9742(liq, curve))

    @Test fun aCurveCoinHasAPhase() {
        // a breakout at its high with 527 USD raised: no phase before, a markup now
        assertEquals(null, phase(527.0, false, 5.0, 1.0, 40.0, 0.0, 60.0, 20.0))
        assertEquals(TokenMetricStageRouter.Stage.CONTROLLED_MARKUP, phase(527.0, true, 5.0, 1.0, 40.0, 0.0, 60.0, 20.0))
        assertEquals(TokenMetricStageRouter.Stage.BASE_START, phase(527.0, true, 20.0, 0.95, 8.0, 5.0, 60.0, 1.0))
        assertEquals("a chart with no phase still has none", null, phase(527.0, true, 5.0, 1.0, 40.0, 0.0, 45.0, 20.0))
        assertEquals("a pool keeps its floor", 527.0, TokenMetricStageRouter.phaseLiq9742(527.0, false), 0.0)
        assertEquals(20_000.0, TokenMetricStageRouter.phaseLiq9742(20_000.0, true), 0.0)
    }

    @Test fun wired() {
        val router = File("src/main/kotlin/com/lifecyclebot/engine/TokenMetricStageRouter.kt").readText()
        assertTrue(router.contains("val phaseLiq = phaseLiq9742(liq, onActiveCurve8698)"))
        val edge = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchEdge9275.kt").readText()
        assertTrue(edge.contains("\"PAST_PEAK\", \"NO_SETUP\")"))
        assertTrue(edge.contains("return NamedSetup9742.require(c, evaluated)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/LiveProfitLock9499.kt").readText().contains("GreenFloor8363.floor8370(p.peakPct, 0.0)"))
    }
}
