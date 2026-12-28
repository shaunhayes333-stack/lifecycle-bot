package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.SetupAuthority8535
import com.lifecyclebot.engine.truth.MemeStrategies8546
import com.lifecyclebot.engine.truth.MemeStrategies8546.Family8546
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9825 (R282) — the meme families that fired on a coin's own tape are its setups at admission. */
class Aate9824FamiliesAreTheCoinsSetupsTest {
    @Test fun onlyTheLastTwoMinutesCount() {
        val now = 10_000_000L
        val recent = mapOf(Family8546.PULLBACK_RECLAIM to now - 30_000L, Family8546.DIP_BUY_VOLUME to now - 119_999L,
            Family8546.GRADUATION_RETEST to now - 120_000L, Family8546.BASE_BREAKOUT_FLOW to now + 5_000L)
        assertEquals(setOf("PULLBACK_RECLAIM", "DIP_BUY_VOLUME"), MemeStrategies8546.firedWithin9824(recent, now))
        assertEquals(emptySet<String>(), MemeStrategies8546.firedWithin9824(null, now))
    }

    @Test fun eachFamilyIsANamedSetupAndTheAdmissionReadsThem() {
        for (f in Family8546.values()) assertTrue(f.name, SetupAuthority8535.namedEvent(f.name))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(s.contains("(try { MemeStrategies8546.firedNow9824(ts.mint, nowMs) } catch (_: Throwable) { emptySet() }),"))
    }
}
