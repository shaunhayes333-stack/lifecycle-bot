package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ShadowPersist8355
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/** Same v1 bytes, including partials, pending receipts, and nonfinite marks. */
class Aate9867ShadowTicketPackingTest {
    companion object {
        private fun clean(s: String) = buildString { for(c in s) append(if(c in "|;,\n\r") '_' else c) }
        private fun d(x: Double) = if(x.isFinite()) x.toString() else "NaN"
        private fun b(x: Boolean) = if(x) "1" else "0"
        private fun oldLeg(l: ShadowPersist8355.LegRec8355): String = listOf(
            clean(l.entry), clean(l.exit), b(l.active), b(l.dead), d(l.entryPx), l.entryAtMs.toString(), d(l.held), d(l.banked),
            l.tiers.toString(), d(l.peak), d(l.trough), b(l.hold8366), l.taken8366.toString(), l.peakAt8366.toString(),
            l.exitAt8366.toString(), clean(l.exitWhy8366), d(l.sellFraction8394), l.sellTier8394.toString(), l.sellTaken8394.toString(),
        ).joinToString(",")
        internal fun old(r: ShadowPersist8355.TicketRec8355): String = listOf(
            "v1", "T", clean(r.mint), clean(r.symbol), clean(r.lane), clean(r.setup), clean(r.tactic), clean(r.scoreBand), clean(r.band),
            d(r.signalPx), r.atMs.toString(), d(r.costPct), d(r.stopPct), d(r.armPct), b(r.runner), b(r.nativeEligible),
            d(r.lastPx), r.lastPxAtMs.toString(), r.legs.joinToString(";") { oldLeg(it) }, clean(r.kind8360), clean(r.markSrc8360),
            clean(r.cortex8372.exit), r.cortex8372.atMs.toString(), d(r.cortex8372.netPct), d(r.cortex8372.grossPct),
            clean(r.cortex8372.unavailable), b(r.cortex8372.delivered), d(r.entryPullbackPct8394), r.contractVersion8394.toString(),
        ).joinToString("|")
        internal fun fixture(i: Int, rng: Random): ShadowPersist8355.TicketRec8355 {
            val at = 1_800_000_000_000L + i * 1000
            val legs = List(6) { j ->
                ShadowPersist8355.LegRec8355(
                    listOf("NOW","PULLBACK","CONFIRM")[j/2], if(j%2==0) "RUNNER" else "SCALP",
                    rng.nextBoolean(), rng.nextBoolean(), rng.nextDouble()*1e-5, at, rng.nextDouble(),
                    rng.nextDouble()*1000-100, j, rng.nextDouble()*1000, -rng.nextDouble()*100,
                    hold8366=rng.nextBoolean(), taken8366=j, peakAt8366=at+123L,
                    exitAt8366=if(j%2==0) at+567L else 0L, exitWhy8366=if(j%2==0) "EXIT|PROFIT" else "",
                    sellFraction8394=if(j%2==0) 0.25 else 1.0, sellTier8394=j, sellTaken8394=j)
            }
            return ShadowPersist8355.TicketRec8355(
                "Mint$i", "AB😀|;\r\n", "MOONSHOT", "SETUP", "TACTIC", "60-70", "MICRO",
                1e-7, at, 6.1, 12.0, 35.0, true, rng.nextBoolean(), 2e-5, at+46_001L, legs,
                "NATIVE", "STREAM", ShadowPersist8355.CortexShadowOutcome8372("RUNNER", at+45_000L,
                    120.0, 130.0, "", rng.nextBoolean()), entryPullbackPct8394=2.0, contractVersion8394=8394)
        }
    }
    @Test fun thousandsOfRecordsPreserveAllBytes() {
        val rng = Random(9867)
        repeat(4_000) {
            val t = fixture(it, rng)
            val x = if(it%3==0) t.copy(lastPx=Double.POSITIVE_INFINITY, legs=t.legs.map { l -> l.copy(peak=-0.0, trough=Double.NaN) }) else t
            assertEquals(old(x), ShadowPersist8355.encodeTicket8355(x))
        }
    }
}
