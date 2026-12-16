package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import com.lifecyclebot.engine.truth.PeakAdaptiveTrail6390
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9377 — proven shadow cells fire live through the pick path; re-entry arm; refusal bill; the peak trail sells profit only. */
class Aate9377ShadowFiresLiveTest {
    private fun bar(t: Int, px: Double) = doubleArrayOf(t * 10.0, px, px, px, px)

    @Test fun reEntryAfterTheReferenceExit() {
        // up 40 %, gives back 20 % (R10 exit), then takes a new high
        val p = listOf(1.0, 1.0, 1.2, 1.4, 1.1, 1.05, 1.2, 1.5, 1.6, 1.7).mapIndexed { i, x -> bar(i, x) }
        assertEquals(8, S.reEntryBar9377(p))
        assertNull(S.reEntryBar9377((0 until 10).map { bar(it, 1.0) }))
        assertEquals("RE", S.ENTRY_NAMES.last())
    }

    @Test fun aProofNeedsTheWholeRecordAndARecentRingNotLosing() {
        // V5.0.9570 R55 amended: means raised to 30 % so these keep testing the ring and n; under 25 % never fires (below).
        assertTrue(S.proves9377(80, 30.0, 3.0, DoubleArray(30) { -50.0 }))          // ring too short to judge
        assertFalse(S.proves9377(80, 30.0, 3.0, DoubleArray(100) { -20.0 + (it % 3) })) // recent ring losing by 2 SE
        assertTrue(S.proves9377(80, 30.0, 3.0, DoubleArray(100) { (it % 7) * 3.0 }))
        assertFalse(S.proves9377(59, 30.0, 1.0, DoubleArray(0)))
    }

    @Test fun aCellUnderTheOwnersTwentyFivePercentAverageNeverFiresLive() {
        // the 22:01 report's armed W+1 cells: n5,908 +5.9 ±1.6 and n5,798 +3.1 ±1.2
        assertFalse(S.proves9377(5908, 5.9, 1.6, DoubleArray(0)))
        assertFalse(S.proves9377(5798, 3.1, 1.2, DoubleArray(0)))
        assertFalse(S.proves9377(80, 24.9, 3.0, DoubleArray(0)))
        assertTrue(S.proves9377(80, 25.0, 3.0, DoubleArray(0)))
        assertFalse(S.proves9377(80, Double.NaN, 3.0, DoubleArray(0)))
        assertEquals(25.0, S.LIVE_FIRE_MIN_AVG_PCT_9570, 0.0)
    }

    @Test fun thePeakTrailNeverSellsUnderEntry() {
        assertFalse(PeakAdaptiveTrail6390.shouldExitOnTrail(0.4, -9.0))
        assertFalse(PeakAdaptiveTrail6390.shouldExitOnTrail(3.0, -12.6))
        assertTrue(PeakAdaptiveTrail6390.shouldExitOnTrail(500.0, 440.0))
    }

    @Test fun theWiring() {
        val h = File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerHunter9230.kt").readText()
        assertTrue(h.contains("val p = pick ?: shadowFire9377(mint, c) ?: return"))
        assertTrue(h.contains("val armed = pick.shadow9377 != null || if (mint in pairedPickMints) pairedArmed9231() else armed9230()"))
        assertTrue(h.contains("picks[mint]?.shadow9377?.let { s -> doubleArrayOf(s.n.toDouble(), s.mean, s.se, s.runRate) }"))
        assertTrue(h.contains("HunterShadow9375.noteRefusal9377(mint, reason)"))
        assertTrue(h.contains("private const val SHADOW_FIRES_PER_MIN_9377 = 2"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/EarlyEntryAndPeakCapture6390.kt").readText()
            .contains("if (!(currentGainPct > 0.0)) return false"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("The shadow fires live where it has proven itself (9377)"))
    }
}
