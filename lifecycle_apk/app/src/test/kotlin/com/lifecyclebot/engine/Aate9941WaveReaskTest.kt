package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9941 (R937) — a coin a lane refused on its read before its buyers came is asked again when its own wave starts.
 * 5.0.9902 report: MOONSHOT "score_21_below_30" on 15 runners read at a first look (MIL decided at 6 s on 1 buy / 4 sells,
 * its buying from 60 s to 5 min; DRIPNODE at 9 s on one wallet's 37.55 SOL, its run from 65 s).
 */
class Aate9941WaveReaskTest {
    private val h = HydrationReeval8343
    private val now = 50_000_000L

    @Test fun onlyARefusalOnWhatWasReadIsRemembered() {
        assertTrue(h.scoreRefusal9941("score_21_below_30_(base=30_wr=0_gate=own_mint)"))
        assertTrue(h.scoreRefusal9941("THRESHOLD_FAIL:score=21>=15_(base=15)_con"))
        assertTrue(h.scoreRefusal9941("CORE_OWN_ENSEMBLE_BELOW_BAR_"))
        assertTrue(h.scoreRefusal9941("NATIVE_NO_CONTINUATION"))
        assertFalse("safety is not asked again", h.scoreRefusal9941("SAFETY_REFUSED_8136"))
        assertFalse("structure is not asked again", h.scoreRefusal9941("STRUCTURAL_RISK_8136"))
        assertFalse("a data wait has its own path", h.scoreRefusal9941("LANE_LIQ_UNHYDRATED_DEFER_8140_SHITCOIN"))
        assertFalse(h.scoreRefusal9941("MCAP_TOO_LOW"))
        assertFalse(h.scoreRefusal9941(null))
    }

    @Test fun theCoinsOwnWaveQueuesItOnceInsideItsWindow() {
        val d = HydrationReeval8343.Deferred8343("MIL", setOf("MOONSHOT", "SHITCOIN"), "score_21_below_30", 7L, now - 70_000L)
        val row = h.waveQueue9941(d, running = true, ageMinutes = 1.3, windowMinutes = 360.0, nowMs = now)
        assertNotNull(row)
        assertEquals(setOf("MOONSHOT", "SHITCOIN"), row!!.lanes)
        assertEquals("the original candidate version rides", 7L, row.version)
        assertEquals("OWN_WAVE_9941", row.source)
        assertNull("no wave yet: not asked", h.waveQueue9941(d, running = false, ageMinutes = 1.3, windowMinutes = 360.0, nowMs = now))
        assertNull("past its launch window", h.waveQueue9941(d, running = true, ageMinutes = 400.0, windowMinutes = 360.0, nowMs = now))
        assertNull("remembered too long ago", h.waveQueue9941(d.copy(atMs = now - h.QUIET_MEMORY_MS_9941 - 1L), true, 5.0, 360.0, now))
        assertNull(h.waveQueue9941(null, true, 1.0, 360.0, now))
    }

    @Test fun aCoinAlreadyRunningIsNotRemembered() {
        h.resetForTests8343()
        h.noteQuiet9941("RUNNING", "MOONSHOT", "score_21_below_30", 1L, running = true, nowMs = now)
        assertFalse(h.statusLine8343(now).contains("quiet9941=1/"))
        h.noteQuiet9941("QUIET", "MOONSHOT", "score_21_below_30", 1L, running = false, nowMs = now)
        assertTrue(h.statusLine8343(now).contains("quiet9941=1/1"))
        h.resetForTests8343()
    }

    @Test fun wiring() {
        val grab = File("src/main/kotlin/com/lifecyclebot/engine/RunnerGrabLane8343.kt").readText()
        assertTrue(grab.contains("HydrationReeval8343.scoreRefusal9941(o.reason)"))
        assertTrue(grab.contains("HydrationReeval8343.noteQuiet9941(ts.mint, lane, o.reason, v, running, nowMs)"))
        val re = File("src/main/kotlin/com/lifecyclebot/engine/HydrationReeval8343.kt").readText()
        assertTrue(re.contains("scanQuiet9941(nowMs)"))
        assertTrue(re.contains("com.lifecyclebot.engine.truth.ChartDirection9607.runNow9840(ts, nowMs)"))
        // V5.0.9942 — off the watchlist: the coin's own tape reads the wave and the coin is put back for one full pass
        assertTrue(re.contains("com.lifecyclebot.engine.truth.ChartDirection9607.runNowOf9942(m, nowMs, false)"))
        val svc = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(svc.contains("HydrationReeval8343.onWave9942 = { mint, key -> dispatchArmed9054(mint, HydrationReeval8343.ORIGIN_9942, key) }"))
        val cd = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertTrue("one wave read for both", cd.contains("internal fun runNow9840(ts: TokenState, nowMs: Long): Boolean = runNowOf9942(ts.mint, nowMs, olderFlow(ts, nowMs))"))
    }
}
