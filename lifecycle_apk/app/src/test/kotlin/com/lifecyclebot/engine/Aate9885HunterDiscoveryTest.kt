package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9885HunterDiscoveryTest {
    private val d = DecisionEpisode8535
    private val mint = "discoveryOnly9885pump"
    private val at = 1_798_620_542_275L
    private fun pick(id: Long): String {
        d.noteRunnerPick9326(mint, at, id, .000001, "LIVE", 2L)
        d.noteRunnerDispatch9326(mint, at, id, "CALLBACK_INVOKED", at + 1L)
        return "$mint|9234|$at|$id"
    }

    @Before @After fun reset() = d.clearForTest8535()

    @Test fun discoveryDoesNotCreateOrBorrowAdmission() {
        val key = pick(1L)
        val other = pick(2L)
        d.noteDiscoveryPass9885(key, mint, 2L, false, "MISSING HOLDER PROOF", at + 100L)
        d.noteDiscoveryPass9885(key, mint, 2L, false, "LANES_REACHED", at + 500L)
        val report = d.runnerReview9499().lines()
        assertTrue(report.single { "event=$key " in it }.contains("firstDiscoveryPass=MISSING_HOLDER_PROOF@${at + 100L}"))
        assertTrue(report.single { "event=$other " in it }.contains("firstDiscoveryPass=UNOBSERVED"))
        assertTrue(d.runnerPickDiagnostics9326(2).all { it.candidates.isEmpty() && it.labelerAtMs == 0L })
    }

    @Test fun delayedOutcomeKeepsOriginalClockAndRejectsWrongIdentity() {
        val key = pick(3L)
        d.noteDiscoveryPass9885(key, "other", 2L, false, "WRONG_MINT", at + 2L)
        d.noteDiscoveryPass9885(key, mint, 3L, false, "WRONG_GEN", at + 2L)
        d.noteDiscoveryPass9885(key, mint, 2L, true, "WRONG_MODE", at + 2L)
        d.noteDiscoveryPass9885(key, mint, 2L, false, "BEFORE_DISPATCH", at)
        assertTrue("firstDiscoveryPass=UNOBSERVED" in d.runnerReview9499())
        d.noteDiscoveryPass9885(key, mint, 2L, false, "NO_SLOT_OR_INVALID", at + 40_000L)
        assertTrue("firstDiscoveryPass=NO_SLOT_OR_INVALID@${at + 40_000L}" in d.runnerReview9499())
        assertEquals(at, d.runnerPickDiagnostics9326(1).single().pickAtMs)
    }
}
