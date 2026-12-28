package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusSenderEnvelope7250
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9618 (R183) — the owner's 18 Dec 13:46 live export, trade by trade.
 * 1. A swqos_only Sender envelope carries no tip above the ordinary 25,000 lamports (SB 3Pf8uymg… / 679WB6cb… paid 200,000 a leg).
 * 2. V5.0.9620: the 9618 half-peak green floor is withdrawn (a retained manual winner path would have been sold at +1.6 %).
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
        // V5.0.9848 — 5.0.9830 (R287) added mev-protect=true after it; the cap still rests on swqos_only
        assertTrue("the cap rests on the swqos_only endpoint", Regex("/fast\\?swqos_only=true[&\"]").containsMatchIn(sender))
    }

    @Test fun theGreenFloorUnderTwentyIsBreakEvenAgain() {
        // V5.0.9620 — the half-peak floor is withdrawn: the owner's manual MOONSHOT winner (+12.5, +1.6, ... +80.8) must not be sold at +1.6
        assertEquals(0.5, GreenFloor8363.floor8370(12.5, 0.0), 1e-9)
        assertTrue(1.6 > GreenFloor8363.floor8370(12.5, 0.0))
        assertEquals(3.5, GreenFloor8363.floor8370(15.0, 3.0), 1e-9)
        assertEquals(65.0, GreenFloor8363.floor8370(100.0, 3.0), 1e-9)
        assertFalse(File("src/main/kotlin/com/lifecyclebot/engine/Exits8363.kt").readText().contains("halfPeakFloor9618"))
    }
}
