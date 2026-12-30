package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.DistributionExit9835
import com.lifecyclebot.engine.truth.SameLeg9847
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9862 (R403) — 6n4ev4Eu: past its x37.8 peak it built a base at x9 to x13 with buyers ahead, then ran to x187. */
class Aate9862PastPeakNewLegTest {
    private fun w(i: Int, b: Double, s: Double, c: Double, lo: Double, hi: Double) = DistributionExit9835.Window9835(i * 30_000L, b, s, c, lo, hi)
    private val top = listOf(w(0, 5.0, 1.0, 10.0, 1.0, 12.0), w(1, 20.0, 8.0, 36.0, 12.0, 37.8))

    @Test fun aPullbackThatHeldItsLowAndClosesAboveItIsANewBase() {
        val base = top + w(2, 2.0, 5.0, 12.0, 9.0, 20.0) + w(3, 1.0, 2.0, 9.5, 9.0, 12.0) + (4..8).map { w(it, 3.0, 2.0, 11.0, 9.6, 12.0) }
        assertTrue(SameLeg9847.baseAfterHigh9862(base))
    }

    @Test fun stillFallingOrAtItsTopIsNotABase() {
        val falling = top + (2..8).map { w(it, 1.0, 3.0, 30.0 - it * 2.0, 29.0 - it * 2.0, 31.0 - it * 2.0) }
        assertFalse("each window makes a new low", SameLeg9847.baseAfterHigh9862(falling))
        assertFalse("nothing after the high", SameLeg9847.baseAfterHigh9862(top))
        val shallow = top + (2..8).map { w(it, 3.0, 2.0, 37.0, 36.5, 37.5) }
        assertFalse("no pullback below the high window's close", SameLeg9847.baseAfterHigh9862(shallow))
    }

    @Test fun theLifeSpentRefusalYieldsOnlyToANewLegWithTheCoinsOwnBuyers() {
        val a = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(a.contains("!(try { SameLeg9847.newLegNow9862(ts, nowMs) } catch (_: Throwable) { false }))"))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/SameLeg9847.kt").readText()
        // V5.0.9897: the base after the tape's high, or the one from the coin's own low since its life peak (R174).
        assertTrue(s.contains("if (!tapeHigh9862 && !since9897) return false"))
        assertTrue(s.contains("val own = try { ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false }"))
    }
}
