package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneRealisedProbe8424
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9024 — a candidate the gate admitted and then did not send to a buy (a later check, a size of zero, a ticket that
 * ended unexecuted) no longer holds its losing lane's one probe slot for 90 s. 5.0.9023: SHITCOIN allowed 0 of 152 and
 * bought nothing, and still ended 7 candidates on "probe occupied" with no live position open.
 */
class Aate9024ProbeSlotReleaseTest {
    private val t0 = 1_795_630_000_000L
    private val closes = listOf(Triple(t0 - 60_000L, -0.004, -21.0), Triple(t0 - 50_000L, -0.003, -13.7), Triple(t0 - 40_000L, -0.005, -29.2))

    @Test fun aCandidateThatDidNotBuyFreesTheLane() {
        LaneRealisedProbe8424.resetForTests8424()
        val lane = "ZZ_PROBE_9024"
        LaneRealisedProbe8424.claim8424(lane, "mintA", t0, 3L)
        assertNotNull("claimed: another coin waits", LaneRealisedProbe8424.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 1_000L))
        assertFalse("another coin's verdict does not free it", LaneRealisedProbe8424.release9024(lane, "mintB", "LIVE", 3L))
        assertNotNull(LaneRealisedProbe8424.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 2_000L))
        assertTrue("the gate did not send mintA to a buy", LaneRealisedProbe8424.release9024(lane, "mintA", "LIVE", 3L))
        assertNull("the lane probes again at once", LaneRealisedProbe8424.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 3_000L))
        assertFalse("nothing left to free", LaneRealisedProbe8424.release9024(lane, "mintA", "LIVE", 3L))
        assertTrue(LaneRealisedProbe8424.statusLine8424(t0 + 4_000L).contains("releasedUnbought9024=1"))
        LaneRealisedProbe8424.resetForTests8424()
    }

    @Test fun sameMintOldOrPaperRefusalsDoNotFreeCurrentUnsealedOrSealedProbe() {
        val probe = LaneRealisedProbe8424
        probe.resetForTests8424()
        val lane = "ZZ_PROBE_EXACT"
        val mint = "mintA"
        try {
            probe.claim8424(lane, mint, t0, 7L)
            val reason = "SIZE_NOT_EXECUTABLE_7835"
            assertFalse(probe.release9024(lane, mint, "LIVE", 6L, reason))
            assertFalse(probe.release9024(lane, mint, "PAPER", 7L, reason))
            assertFalse(probe.release9024(lane, mint, "LIVE", 0L, reason))
            assertNotNull(probe.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 100L))
            probe.bindTicket9551(lane, mint, "LIVE", 7L, "current", t0 + 101L)
            assertFalse(probe.release9024(lane, mint, "LIVE", 7L, reason))
            assertNotNull(probe.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 102L))
            assertTrue(probe.releaseTicket9551(lane, mint, "LIVE", 7L, "current"))
            assertNull(probe.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 103L))
        } finally { probe.resetForTests8424() }
    }

    @Test fun aTicketThatEndedUnexecutedFreesTheLane() {
        LaneRealisedProbe8424.resetForTests8424()
        val lane = "ZZ_PROBE_9024B"
        val probe = LaneRealisedProbe8424
        probe.claim8424(lane, "mintA", t0, 7L)
        probe.bindTicket9551(lane, "mintA", "LIVE", 7L, "old", t0 + 1L)
        probe.bindTicket9551(lane, "mintA", "LIVE", 7L, "current", t0 + 2L)
        probe.bindTicket9551(lane, "mintA", "LIVE", 7L, "old", t0 + 1L)
        assertFalse(probe.releaseTicket9551(lane, "mintA", "LIVE", 7L, "old"))
        assertFalse(probe.releaseTicket9551(lane, "mintA", "PAPER", 7L, "current"))
        assertFalse(probe.releaseTicket9551(lane, "mintB", "LIVE", 7L, "current"))
        assertFalse(probe.releaseTicket9551(lane, "mintA", "LIVE", 6L, "current"))
        assertNotNull(probe.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 500L))
        assertTrue(probe.releaseTicket9551(lane, "mintA", "LIVE", 7L, "current"))
        assertNull(probe.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + 1_000L))
        assertFalse(probe.releaseTicket9551(lane, "mintA", "LIVE", 7L, "current"))
        LaneRealisedProbe8424.resetForTests8424()
    }

    @Test fun refreshingTheSameEvaluationCannotResetTheProbeClock() {
        val probe = LaneRealisedProbe8424
        probe.resetForTests8424()
        val lane = "ZZ_PROBE_CLOCK"
        probe.claim8424(lane, "mintA", t0, 44L)
        probe.claim8424(lane, "mintA", t0 + probe.CLAIM_MS_8424 - 1L, 44L)
        assertNull(probe.probe8424(lane, "mintB", closes, t0 - 30_000L, t0 + probe.CLAIM_MS_8424))
        probe.resetForTests8424()
    }

    @Test fun theVerdictAndTheDroppedTicketAreWhereItIsFreed() {
        val own = File("src/main/kotlin/com/lifecyclebot/engine/SpecialistOwnership7951.kt").readText()
        assertTrue(own.contains("LaneRealisedProbe8424.release9024(lane, mint, mode, candidateVersion, blockReason)"))
        val normal = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(normal.contains("verdict.candidateVersion7835, verdict.shouldTrade, verdict.blockReason, mode = verdict.mode.name"))
        val early = File("src/main/kotlin/com/lifecyclebot/engine/FdgOutcomeContinuity8197.kt").readText()
        assertTrue(early.contains("false, reason, nowMs, mode = result.mode.name"))
        val auth = File("src/main/kotlin/com/lifecyclebot/engine/TradeAuthorizer.kt").readText()
            .substringAfter("fun releasePrimaryAfterAuthFailure").substringBefore("BUY_INTENT is stamped")
        assertTrue(auth.contains("if (!isPaperMode) try"))
        assertTrue(auth.contains("probe.releaseTicket9551(requestedBook.name, mint, \"LIVE\", candidateVersion7624, sealedTicketAttempt7948)"))
        assertTrue(LaneRealisedProbe8424.releasable9024("SIZE_NOT_EXECUTABLE_7835")); assertTrue(LaneRealisedProbe8424.releasable9024(null))
        assertFalse("its own buy is under way: the claim stands", LaneRealisedProbe8424.releasable9024("BUY_IN_FLIGHT_7948"))
        assertFalse(LaneRealisedProbe8424.releasable9024("DUPLICATE_TICKET_8198"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TicketExec8304.kt").readText().contains("LaneRealisedProbe8424.releaseTicket9551("))
        val gate = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        assertTrue("a live admission still claims the lane", gate.contains("LaneRealisedProbe8424.claim8424(l, ts.mint, nowMs, candidateVersion)"))
        val probe = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneRealisedProbe8424.kt").readText()
        assertTrue("an open position still occupies it", probe.contains("if (openInLane > 0 || claimedAgoMs in 0L until CLAIM_MS_8424) return Verdict8424.OCCUPIED"))
    }
}
