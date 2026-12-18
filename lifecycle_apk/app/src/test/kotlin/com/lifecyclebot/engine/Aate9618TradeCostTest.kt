package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusSenderEnvelope7250
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9618 (R183) — the owner's 18 Dec 13:46 live export, trade by trade.
 * 1. A swqos_only Sender envelope carries no tip above the ordinary 25,000 lamports (SB 3Pf8uymg… / 679WB6cb… paid 200,000 a leg).
 * 2. A riding lane's green floor under +20 % keeps half the peak once armed (ByMS9y2n: +16.7 % peak sold at +0.0 %).
 */
class Aate9618TradeCostTest {
    @Test fun aSenderTipIsCappedAtTheOrdinaryTipAndNeverUnderTheMinimum() {
        assertEquals(25_000L, TradeCost9618.senderTip9618(200_000L))
        assertEquals("the doubled urgent tip buys no other path either", 25_000L, TradeCost9618.senderTip9618(400_000L))
        assertEquals(25_000L, TradeCost9618.senderTip9618(25_000L))
        assertEquals("a capped entry tip under the cap is kept", 12_345L, TradeCost9618.senderTip9618(12_345L))
        assertEquals(5_000L, TradeCost9618.senderTip9618(5_000L))
        assertEquals(HeliusSenderEnvelope7250.MIN_SWQOS_TIP_LAMPORTS, TradeCost9618.SENDER_MIN_TIP_9618)
        assertEquals(CostTrim8151.ORDINARY_SENDER_TIP_LAMPORTS_8151, TradeCost9618.SENDER_TIP_CAP_9618)
    }

    @Test fun theSavingOnTheSbRoundTripIsExact() {
        // SB: 0.0002 SOL tip on the buy and on the stop sale, 0.011254 SOL cost basis
        val savedSol = 2 * (200_000L - TradeCost9618.senderTip9618(200_000L)) / 1e9
        assertEquals(0.00035, savedSol, 1e-12)
        assertEquals(3.11, savedSol / 0.011254 * 100.0, 0.01)
    }

    @Test fun theEnvelopeAppliesTheCapAndTheSenderEndpointIsSwqosOnly() {
        val env = File("src/main/kotlin/com/lifecyclebot/network/HeliusSenderEnvelope7250.kt").readText()
        assertTrue(env.contains("val tipLamports = com.lifecyclebot.engine.TradeCost9618.senderTip9618(requestedTipLamports)"))
        val sender = File("src/main/kotlin/com/lifecyclebot/network/HeliusSender.kt").readText()
        assertTrue("the cap rests on the swqos_only endpoint", sender.contains("/fast?swqos_only=true\""))
    }

    @Test fun theFloorUnderTwentyKeepsHalfThePeakOnceArmed() {
        // ByMS9y2n's own hold path: armed at +6.6, peak +16.7 at 83 s, then +8.3 (87 s) ... +0.0 (104 s)
        assertEquals("armed at +6.6: half the peak, not +0.5", 3.3, GreenFloor8363.floor8370(6.6, 0.0), 1e-9)
        assertEquals(8.35, GreenFloor8363.floor8370(16.7, 0.0), 1e-9)
        val path = listOf(83 to 16.7, 87 to 8.3, 90 to 11.7, 94 to 12.3, 97 to 5.9, 100 to 1.3, 104 to 0.0)
        var peak = 0.0; var floor = Double.NaN; var exitAt = -1; var exitPct = Double.NaN
        for ((s, v) in path) {
            if (floor.isFinite() && v <= floor) { exitAt = s; exitPct = v; break }
            peak = maxOf(peak, v)
            val f = GreenFloor8363.floor8370(peak, 0.0)
            if (f.isFinite()) floor = if (floor.isFinite()) maxOf(floor, f) else f
        }
        assertEquals(87, exitAt)
        assertEquals(8.3, exitPct, 1e-9)
    }

    @Test fun sixDhffStillRunsAndTwentyPlusIsUnchanged() {
        // 6DHFFGa2: peak +15.9 at 80 s, dip +8.8 at 116 s, then ran to +52 — the half-peak floor (+7.95) does not sell the dip
        assertTrue(8.8 > GreenFloor8363.floor8370(15.9, 0.0))
        assertEquals(40.0, GreenFloor8363.floor8370(100.0, 3.0), 1e-9)
        assertEquals(160.0, GreenFloor8363.floor8370(300.0, 3.0), 1e-9)
        assertEquals(8.8, GreenFloor8363.floor8370(22.0, 0.0), 1e-9)
        assertTrue("unarmed stays unarmed", GreenFloor8363.floor8370(5.0, 3.0).isNaN())
        assertEquals("unarmed in", Double.NaN, TradeCost9618.halfPeakFloor9618(15.0, Double.NaN), 0.0)
        assertEquals(30.0, TradeCost9618.halfPeakFloor9618(40.0, 30.0), 0.0)
    }
}
