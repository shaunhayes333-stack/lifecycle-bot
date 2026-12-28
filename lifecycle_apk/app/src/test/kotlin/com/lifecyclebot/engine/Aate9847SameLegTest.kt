package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.DistributionExit9835
import com.lifecyclebot.engine.truth.SameLeg9847
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9851 (R310) — the cheat sheet's tactic 1: no buy on the same leg after its distribution window (2027, 3fgkgq). */
class Aate9847SameLegTest {
    private fun w(i: Int, b: Double, s: Double, c: Double, lo: Double, hi: Double) = DistributionExit9835.Window9835(i * 30_000L, b, s, c, lo, hi)
    private val run = listOf(w(0, 1.0, 0.0, 1.0, 1.0, 1.0), w(1, 5.0, 1.0, 2.0, 1.0, 2.0), w(2, 8.0, 2.0, 3.5, 2.0, 3.6))
    private val distributed = run + w(3, 10.0, 9.5, 3.4, 3.0, 3.8)   // the heaviest window, sold 95 % of bought, after a 3.8x run

    @Test fun aRunWithNoDistributionWindowIsFree() = assertEquals(SameLeg9847.Leg9847.NO_DISTRIBUTION, SameLeg9847.leg9847(run))

    @Test fun theLegAfterItsDistributionWindowIsRefused() {
        assertEquals(SameLeg9847.Leg9847.SAME_LEG, SameLeg9847.leg9847(distributed))
        val stillDropping = distributed + w(4, 1.0, 2.0, 2.5, 2.4, 3.2) + w(5, 1.0, 1.0, 2.2, 2.1, 2.6)
        assertEquals("no base yet", SameLeg9847.Leg9847.SAME_LEG, SameLeg9847.leg9847(stillDropping))
        val neverPulledBack = distributed + (4..9).map { w(it, 2.0, 1.0, 4.0, 3.6, 4.1) }
        assertEquals("still the same leg, above the distribution close", SameLeg9847.Leg9847.SAME_LEG, SameLeg9847.leg9847(neverPulledBack))
        assertEquals(SameLeg9847.REASON_SAME_LEG_9847, SameLeg9847.refusal9847(SameLeg9847.Leg9847.SAME_LEG, ownBuyersNow = true))
    }

    @Test fun aNewBaseBuysOnlyWithTheCoinsOwnBuyersNow() {
        val base = distributed + w(4, 1.0, 2.0, 2.5, 2.4, 3.2) + w(5, 1.0, 1.0, 2.2, 2.1, 2.6) + (6..9).map { w(it, 2.0, 1.0, 2.4, 2.2, 2.5) }
        assertEquals(SameLeg9847.Leg9847.NEW_BASE, SameLeg9847.leg9847(base))
        assertEquals(SameLeg9847.REASON_NO_BUYERS_9847, SameLeg9847.refusal9847(SameLeg9847.Leg9847.NEW_BASE, ownBuyersNow = false))
        assertNull(SameLeg9847.refusal9847(SameLeg9847.Leg9847.NEW_BASE, ownBuyersNow = true))
    }

    @Test fun theOnePassReadAgreesWithTheExitsOwnTestOnEveryPrefix() {
        val r = java.util.Random(7)
        repeat(2_000) {
            var px = 1.0
            val ws = (0 until 2 + r.nextInt(40)).map { k ->
                px *= Math.exp(r.nextGaussian() * 0.4)
                w(k, r.nextDouble() * 20, r.nextDouble() * 20, px, px * (0.8 + r.nextDouble() * 0.2), px * (1.0 + r.nextDouble() * 0.3))
            }
            var want = -1
            for (i in 1 until ws.size) if (DistributionExit9835.distribution9835(ws.subList(0, i + 1)) != null) want = i
            assertEquals(want, SameLeg9847.lastDistribution9847(ws))
        }
    }

    @Test fun theGateRunsPaperAndLiveInTheAdmissionChain() {
        val a = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(a.contains(".let { SameLeg9847.gate9847(ts, candidate, it, nowMs) }"))
    }
}
