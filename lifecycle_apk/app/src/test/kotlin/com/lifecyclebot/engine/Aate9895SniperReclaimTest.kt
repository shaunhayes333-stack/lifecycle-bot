package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchEvidence8136.Provenance8136
import com.lifecyclebot.engine.truth.LaunchLifecycle8136
import com.lifecyclebot.engine.truth.LaunchLifecycle8136.Stage8136
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * V5.0.9895 §R940 — a launch's fade read is evidence at its moment, not its fate, and a sniper READY verdict is held on the
 * launch's facts. 2027 (2Ntc3gW..pump, 29 Dec report): born +0 s, x1.15 at 5 s, a wick to x0.87 at 68 s broke the first-second
 * peak (DISTRIBUTION, SNIPER_TERMINAL for life, handed to no lane), x1.88 on 47 buys at 2 min, peak x9.39 at 13 min 20 s.
 */
class Aate9895SniperReclaimTest {
    private val l = LaunchLifecycle8136
    private val t0 = 1_798_392_129_000L

    private fun ev(sinceBirthMs: Long, fade: Boolean = false, buyTx: Int? = 6, share: Double? = 70.0, mult: Double? = 1.0,
                   devSold: Boolean = false, migrated: Boolean = false, based: Boolean = false,
                   prov: Provenance8136 = Provenance8136.SWAP_RECORDS) =
        LaunchLifecycle8136.Evidence8136(t0 + sinceBirthMs, sinceBirthMs, migrated, prov, buyTx, buyTx, share, true, devSold, mult, fade, based)

    @Test fun a2027ShapedLaunchThatReclaimsInsideItsWindowIsReadAgain() {
        var s = l.advance8136(null, ev(5_000L, mult = 1.15), t0 + 5_000L)
        assertEquals(Stage8136.PRE_IGNITION, s.stage)
        s = l.advance8136(s, ev(68_000L, fade = true, buyTx = 0, share = 0.0, mult = 0.87), t0 + 68_000L)
        assertEquals(Stage8136.DISTRIBUTION, s.stage)
        assertNull(l.sniperRoute8136(s, 4_000.0, false, 10_000.0).handoffLane)
        // A quiet read with no buyers is not a reclaim.
        assertEquals(Stage8136.DISTRIBUTION, l.advance8136(s, ev(80_000L, buyTx = 1, share = 90.0), t0 + 80_000L).stage)
        // The coin's own buyers, the fade gone, still inside 120 s and under 1.5x: the sniper assesses it again.
        val back = l.advance8136(s, ev(90_000L, mult = 1.05), t0 + 90_000L)
        assertEquals(Stage8136.PRE_IGNITION, back.stage)
        assertTrue(back.reason, back.reason.startsWith("RECLAIM_IN_LAUNCH_WINDOW_9895_"))
        assertNull(back.enteredAt8136(Stage8136.DISTRIBUTION))
        assertEquals(t0 + 90_000L, back.enteredAt8136(Stage8136.PRE_IGNITION))
        assertTrue(l.sniperRoute8136(back, 4_000.0, false, 10_000.0).eligible)
        // x1.88 at 2 min: past the impulse, so it is handed to the runner lane by name instead of refused for good.
        val ran = l.advance8136(s, ev(120_000L, buyTx = 47, share = 56.0, mult = 1.88), t0 + 120_000L)
        assertEquals(Stage8136.EXPANDING, ran.stage)
        assertEquals("SHITCOIN", l.sniperRoute8136(ran, 4_000.0, false, 10_000.0).handoffLane)
        // Entered stamps stay in enum order.
        val order = Stage8136.values().toList()
        val entered = back.enteredAtMs.entries.sortedBy { it.value }.map { it.key }
        assertEquals(entered, entered.sortedBy { order.indexOf(it) })
    }

    @Test fun aDevSaleAnUnknownFlowOrAFadeStillHoldsDistribution() {
        val faded = l.advance8136(null, ev(30_000L, fade = true), t0 + 30_000L)
        assertEquals(Stage8136.DISTRIBUTION, faded.stage)
        assertEquals(Stage8136.DISTRIBUTION, l.advance8136(faded, ev(60_000L, devSold = true), t0 + 60_000L).stage)
        assertEquals(Stage8136.DISTRIBUTION, l.advance8136(faded, ev(60_000L, prov = Provenance8136.PRICE_ONLY), t0 + 60_000L).stage)
        assertEquals(Stage8136.DISTRIBUTION, l.advance8136(faded, ev(60_000L, share = 40.0), t0 + 60_000L).stage)
        assertEquals(Stage8136.DISTRIBUTION, l.advance8136(faded, ev(60_000L, fade = true), t0 + 60_000L).stage)
        assertEquals(Stage8136.DISTRIBUTION, l.advance8136(faded, ev(60_000L, migrated = true), t0 + 60_000L).stage)
        assertNull(l.exitDistribution9895(faded, ev(60_000L, devSold = true)))
    }

    @Test fun pastTheWindowOnlyABaseEndsDistributionAndItIsNeverALaunchAgain() {
        val faded = l.advance8136(null, ev(30_000L, fade = true), t0 + 30_000L)
        assertEquals(Stage8136.DISTRIBUTION, l.advance8136(faded, ev(240_000L), t0 + 240_000L).stage)
        val based = l.advance8136(faded, ev(240_000L, based = true), t0 + 240_000L)
        assertEquals(Stage8136.EXPANDING, based.stage)
        assertEquals("BASE_AFTER_FADE_9727", based.reason)
        assertEquals(Stage8136.CONTINUATION, l.advance8136(faded, ev(240_000L, based = true, migrated = true), t0 + 240_000L).stage)
    }

    @Test fun electionHoldsAReadySniperOnItsLaunchFactsAndProposesOnTheTradersOneFlowTest() {
        val contract = File("src/main/kotlin/com/lifecyclebot/engine/LaneEntryContract6342.kt").readText()
        val coordinator = File("src/main/kotlin/com/lifecyclebot/engine/LaneExecutionCoordinator.kt").readText()
        val sniper = File("src/main/kotlin/com/lifecyclebot/v3/scoring/ProjectSniperAI.kt").readText()
        assertTrue(contract.contains("val launch = sniperLaunchStage9895(ts) ?: return false"))
        assertTrue(contract.contains("if (laneRequested.uppercase() == \"PROJECT_SNIPER\") sniperLaunchStage9895(ts) != null"))
        assertTrue(coordinator.contains("lane in eligibleLanes && LaneEntryContract6342.isReadyOwnerIdentityEligible9895(ts, lane) &&"))
        // One copy of the flow thresholds, in the trader.
        assertFalse(contract.contains("distinctBuyers60s < 3"))
        assertEquals(1, Regex("distinctBuyers60s < 3").findAll(sniper).count())
        assertTrue(sniper.contains("preIgnitionFlowRefusal9895(launch7449)?.let { why ->"))
    }
}
