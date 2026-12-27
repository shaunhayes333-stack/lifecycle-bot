package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.ProtectiveExitHandoff9311
import com.lifecyclebot.engine.sell.ProtectiveExitHandoff9311.Mark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9767 — the owner's own live lots of 27-28 Dec, each on its own prices. */
class Aate9767StopNotDelayedTest {
    private fun px(entry: Double, pct: Double) = entry * (1.0 + pct / 100.0)

    @Test fun hypsStopIsNotHeldForACheckThatCouldNotRefuseIt() {
        val entry = 3.009002e-6   // best -0.8 % at 41 s
        for (pct in listOf(-26.7, -32.8, -40.3)) assertFalse("$pct", ProtectiveExitHandoff9311.worthAsking9767(px(entry, pct), px(entry, -0.8), entry))
        // whatever price it traded at in the hold, the check would have answered "not contradicted"
        for (seen in listOf(-0.8, -2.5, -11.9)) assertFalse(ProtectiveExitHandoff9311.contradicts(Mark(px(entry, -26.7), 1_000L, "HELIUS_CURVE_8354"),
            1_000L, px(entry, seen), 1_500L, 2_000L))
    }

    @Test fun aFalseCrashIsStillChecked() {
        val bg = 2.3266e-6   // Bg91dS: +5.9 % at 111 s, then a mark at -96.9 %
        assertTrue(ProtectiveExitHandoff9311.worthAsking9767(px(bg, -96.9), px(bg, 5.9), bg))
        assertTrue(ProtectiveExitHandoff9311.contradicts(Mark(px(bg, -96.9), 1_000L, "X"), 1_000L, px(bg, 5.9), 1_500L, 2_000L))
        assertTrue("a runner back at its entry is outside it too", ProtectiveExitHandoff9311.worthAsking9767(1.0, 2.6, 1.0))
        assertTrue("nothing known: asked", ProtectiveExitHandoff9311.worthAsking9767(1.0, Double.NaN, 0.0))
        assertTrue(ProtectiveExitHandoff9311.worthAsking9767(Double.NaN, 1.0, 1.0))
    }

    @Test fun theLotsBestPriceIsReadBeforeTheProviders() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText().substringAfter("private fun catastropheContradicted7289(").take(3_000)
        assertTrue(b.indexOf("worthAsking9767(") in 1 until b.indexOf("ParallelMarkFanout7088.resolve7088("))
    }
}
