package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The native cache must revisit the original grab owner when the hunter event changes. No lane floor is waived here. */
class Aate9465NativePickCacheTest {
    private val mint = "FeQH3ijmk2wsyu1Fh8AEruzcFPV1cztPHqxfpvd7pump"
    private val keyA = "$mint|9234|1797099042450|4"
    private val keyB = "$mint|9234|1797099042451|5"
    private fun snapshot(key: String? = null) = SpecialistBrainBridge7542.Snapshot(
        mint, 81, 1_000L, emptyMap(), hunterPickKey9465 = key)

    @Test fun newlyArmedPickReevaluatesAnOtherwiseIdenticalNativeRefusal() {
        assertTrue(SpecialistBrainBridge7542.snapshotReusable9465(snapshot(), 81, 1_100L, null))
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(snapshot(), 81, 1_100L, keyA))
    }

    @Test fun unchangedPickKeepsTheExistingCacheAndItsExpiry() {
        val s = snapshot(keyA)
        assertTrue(SpecialistBrainBridge7542.snapshotReusable9465(s, 81, 1_100L, keyA))
        assertTrue(SpecialistBrainBridge7542.snapshotReusable9465(s, 81, 3_500L, keyA))
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(s, 81, 3_501L, keyA))
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(s, 82, 1_100L, keyA))
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(s, 81, 999L, keyA))
    }

    @Test fun replacementExpiryAndFullMintDifferenceCannotBorrowOldGrabEvidence() {
        val s = snapshot(keyA)
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(s, 81, 1_100L, keyB))
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(s, 81, 1_100L, null))
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(s, 81, 1_100L, keyA.replace(mint, mint + "different")))
    }

    @Test fun fullEventIdentityStillSeparatesEqualStringHashes() {
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertFalse(SpecialistBrainBridge7542.snapshotReusable9465(snapshot("Aa"), 81, 1_100L, "BB"))
    }

    @Test fun productionReusesTheCapturedKeyWithoutInventingOrExtendingAPick() {
        val text = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt").readText()
        val read = text.substringAfter("private fun evaluateLocal8522(")
        assertTrue(read.contains("RunnerHunter9230.activePickKey9311(ts.mint, now)"))
        assertTrue(read.contains("completedCacheReusable9638(it, cached9638.completedAtMs9638, f, now, hunterPickKey9465)"))
        assertTrue(read.contains("original8522, opportunity8522, hunterPickKey9465)"))
        assertTrue(read.contains("stableNativePublication9638(f, completedFingerprint9638, paper, completedPaper9638"))
        assertTrue(read.contains("hunterPickKey9465, completedHunter9638"))
        assertTrue(read.contains("RunnerGrabLane8343.reviewNative8343(ts, out, now)"))
        assertFalse(read.contains("dispatchPick9377("))
        assertFalse(read.contains("p.atMs ="))
    }
}
