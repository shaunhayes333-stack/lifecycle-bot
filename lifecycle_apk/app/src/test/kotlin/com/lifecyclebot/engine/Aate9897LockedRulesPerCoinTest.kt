package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.DistributionExit9835
import com.lifecyclebot.engine.truth.LaunchEdge9275
import com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275
import com.lifecyclebot.engine.truth.SameLeg9847
import com.lifecyclebot.engine.truth.SpentMove9526
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9897 — the locked rules the owner answered "fix it all" on (31 Dec 01:44 Brisbane), each read on the coin's own facts:
 * R174/R403 new base from the coin's own low since its life peak, R20 the creator's own record, R163 the coin's own stop,
 * R306/R307 copies on their own run, R229 and R279 restored, R196 text, R953 a shadow cut printed as shadow.
 */
class Aate9897LockedRulesPerCoinTest {
    @Before fun reset() = SpentMove9526.reset9526()

    private fun w(i: Int, b: Double, s: Double, c: Double, lo: Double, hi: Double) =
        DistributionExit9835.Window9835(1_000_000L + i * 30_000L, b, s, c, lo, hi)

    @Test fun anOlderCoinWhoseTapeStartsAfterItsLifePeakAndTurnsUpHasANewBase() {
        // 67Wboo-type: the life peak is hours before the tape. The tape's own high is its newest window, so 9862's base never
        // existed; from the coin's own low since the life peak, four windows held above it and it closes above it.
        val tape = listOf(w(0, 1.0, 2.0, 1.00, 0.90, 1.05), w(1, 2.0, 1.0, 1.10, 0.98, 1.12)) +
            (2..6).map { w(it, 4.0, 1.0, 1.10 + it * 0.1, 1.00 + it * 0.1, 1.20 + it * 0.1) }
        assertFalse("no base after the tape's own high", SameLeg9847.baseAfterHigh9862(tape))
        assertTrue(SameLeg9847.baseSinceLifePeak9897(tape, lifePeakAtMs = 1_000L))
    }

    @Test fun aCoinStillFallingSinceItsLifePeakHasNoBase() {
        val falling = (0..8).map { w(it, 1.0, 3.0, 10.0 - it, 9.5 - it, 10.5 - it) }
        assertFalse(SameLeg9847.baseSinceLifePeak9897(falling, lifePeakAtMs = 1_000L))
        assertFalse("no life peak known reads nothing", SameLeg9847.baseSinceLifePeak9897(falling, lifePeakAtMs = 0L))
        val short = (0..3).map { w(it, 3.0, 1.0, 2.0, 1.5, 2.1) }
        assertFalse("under five windows since the peak", SameLeg9847.baseSinceLifePeak9897(short, lifePeakAtMs = 1_000L))
    }

    @Test fun windowsBeforeTheLifePeakAreNotItsBase() {
        val tape = (0..5).map { w(it, 3.0, 1.0, 2.0 + it, 1.0 + it, 2.5 + it) } + (6..7).map { w(it, 1.0, 3.0, 3.0, 2.5, 3.5) }
        assertFalse(SameLeg9847.baseSinceLifePeak9897(tape, lifePeakAtMs = 1_000_000L + 6 * 30_000L))
    }

    @Test fun aRepeatCreatorIsRefusedOnlyOnItsOwnRugRecord() {
        assertFalse("BIND, NORA: one clean prior launch", LaunchEdge9275.ruggerOwnRecord9897(1, 0))
        assertFalse("QRL: four launches, one dump", LaunchEdge9275.ruggerOwnRecord9897(4, 1))
        assertTrue("dumped its only prior launch", LaunchEdge9275.ruggerOwnRecord9897(1, 1))
        assertTrue("known rugger after two dumps (R286)", LaunchEdge9275.ruggerOwnRecord9897(9, 2))
        assertFalse("a first launch", LaunchEdge9275.ruggerOwnRecord9897(0, 0))
        assertEquals(Verdict9275.PASS, LaunchEdge9275.verdict9275(true, 90_000L, true, 1, 3.0, priorDumps = 0))
        assertEquals(Verdict9275.REPEAT_CREATOR, LaunchEdge9275.verdict9275(true, 90_000L, true, 2, 3.0, priorDumps = 2))
        val facts = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchFacts8840.kt").readText()
        assertFalse("a repeat creator's snipers are read", facts.contains("if (prior > 0) return prior to Double.NaN"))
    }

    @Test fun aLaterMarkOfTheSamePoolStillUnderTheLineFiresTheHeldStop() {
        // HyzRYs: stop near -18 %, held while later marks stayed under it, sold at -22.4 % by the catastrophe stop.
        assertTrue(StopMarkConfirm8418.confirmedBreach9897(-18.0, 1_000L, -19.5, 2_000L, samePool = true))
        assertFalse("a wick taken back", StopMarkConfirm8418.confirmedBreach9897(-18.0, 1_000L, -12.0, 2_000L, samePool = true))
        assertFalse("the same mark again", StopMarkConfirm8418.confirmedBreach9897(-18.0, 1_000L, -19.5, 1_000L, samePool = true))
        assertFalse("another pool's mark", StopMarkConfirm8418.confirmedBreach9897(-18.0, 1_000L, -19.5, 2_000L, samePool = false))
        assertFalse("no line named", StopMarkConfirm8418.confirmedBreach9897(null, 1_000L, -30.0, 2_000L, samePool = true))
    }

    @Test fun aCopyIsBoughtOnItsOwnRunAndWaitsWithoutOne() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/CopyLaunch9844.kt").readText()
        val gate = s.substringAfter("fun gate9844(").substringBefore("internal fun name9844(")
        assertTrue(gate.contains("FARM, FOLLOWER -> {"))
        assertTrue(gate.contains("ChartDirection9607.runNow9840(ts, nowMs)"))
        assertTrue(gate.contains("terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA"))
        assertFalse("never refused for being a copy", gate.contains("Terminal8136.REFUSE, reason = REASON_F"))
    }

    @Test fun aShadowCutPrintsShadowAndABindingOneStillRefuses() {
        SpentMove9526.note9526("mintShadow9897", "ELONGATE", "EXPRESS", 1527.8, 4.2, 30.0, 4.2, 6.2, true, 10L,
            proof9527 = SpentMove9526.Proof9527.LIVE_UNGRADED)
        SpentMove9526.note9526("mintBound9897", "BOUND", "CORE", 99.0, 0.0, 20.0, 0.0, 6.0, true, 11L,
            proof9527 = SpentMove9526.Proof9527.CERTIFIED)
        val line = SpentMove9526.line9526()
        assertTrue(line, line.startsWith("spentMove9526[advisoryCoins=1 boundCoins=1"))
        assertTrue(line, line.contains("mint=mintShadow9897 sym=ELONGATE lane=EXPRESS decisionMs=10 verdict=SHADOW_ONLY"))
        assertTrue(line, line.contains("mint=mintBound9897 sym=BOUND lane=CORE decisionMs=11 verdict=REFUSE"))
    }

    @Test fun theRestoredRulesStayRestored() {
        assertFalse(File("src/main/kotlin/com/lifecyclebot/engine/PaperRunnerBank9864.kt").exists())
        val floor = File("src/main/kotlin/com/lifecyclebot/engine/ProfitFloorBook9499.kt").readText()
        assertFalse("R229: no sustained level under +20 %", floor.contains("sustainedLevel"))
        val life = File("src/main/kotlin/com/lifecyclebot/engine/truth/CoinLife9603.kt").readText()
        assertTrue("R196: twelve slots", life.contains("private const val FLAT_SLOTS_9724 = 12"))
    }
}
