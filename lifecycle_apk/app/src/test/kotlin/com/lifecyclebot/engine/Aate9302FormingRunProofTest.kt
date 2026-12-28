package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.FormingRunProof9302
import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9302FormingRunProofTest {
    private val at = 1_800_000_000_000L
    private val due = at + FormingRunProof9302.DUE_MS
    private val door = FormingRunProof9302.DOOR
    private val lane = "MOONSHOT"

    @Before fun reset() = PerCoinTruth9256.resetForTest9256()
    @After fun cleanup() = PerCoinTruth9256.resetForTest9256()

    // Exact 32-byte public keys with 31 zero bytes and one nonzero byte.
    private fun mint(i: Int): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var n = i
        var suffix = ""
        while (n > 0) { suffix = alphabet[n % 58] + suffix; n /= 58 }
        return "1".repeat(31) + suffix
    }

    private fun path(start: Long, exit: Double = 1.2) = listOf(
        start + 5_000L to 1.0, start + 20_000L to exit, start + 30 * 60_000L + 5_000L to exit)

    private fun offer(n: Int, selectedLane: String = lane) {
        repeat(n) { i -> assertTrue(LiveEdgeGate7877.formingRunTrial9302(mint(i + 1), selectedLane, at, paper = true, forming = true)) }
    }

    // V5.0.9845 (R304): the trial records; a live pass comes only from the coin's own run now ([own]), never from the trial.
    private fun live(now: Long = due, selectedLane: String = lane, forming: Boolean = true, own: Boolean = false) =
        LiveEdgeGate7877.formingRunTrial9302(mint(250), selectedLane, now, paper = false, forming = forming, coinOwn = own)

    @Test fun actualPaperProducerWorkerAndLiveConsumerUseTheSameUniqueLaneRecord() {
        offer(100)
        PerCoinTruth9256.gradeDue9256(due - 1) { _, a, _ -> path(a) }
        assertFalse("unfinished horizons cannot establish proof", live(due - 1))
        PerCoinTruth9256.gradeDue9256(due) { _, a, _ -> path(a) }
        assertFalse("a completed lane trial never passes a live coin by itself (R304)", live())
        assertTrue("the coin's own buyers now pass it", live(own = true))
        assertFalse("own buyers never substitute for a currently forming run", live(forming = false, own = true))
        assertTrue("any listed lane passes on the coin's own run", live(selectedLane = "CORE", own = true))
        assertFalse("other doors cannot borrow R13", PerCoinTruth9256.passProven9257("SETUP_RECORD_LOSING_8136", mint(250), lane, due))
    }

    @Test fun oneCoinRepeatedPastTheOldTenMinuteDedupeCannotReachOneHundred() {
        repeat(100) { i -> LiveEdgeGate7877.formingRunTrial9302(mint(1), lane, at + i * 600_000L, paper = true, forming = true) }
        PerCoinTruth9256.gradeDue9256(due + 100 * 600_000L) { _, a, _ -> path(a) }
        assertFalse(live(due + 100 * 600_000L))
    }

    @Test fun trialsDoNotPoolLanesOrBorrowLegacyAggregateWins() {
        offer(50)
        offer(50, "CORE")
        repeat(100) { PerCoinTruth9256.sideForTest9256(door).add(100.0) }
        PerCoinTruth9256.gradeDue9256(due) { _, a, _ -> path(a) }
        assertFalse(live())
        assertFalse(live(selectedLane = "CORE"))
    }

    @Test fun missingShortOrFuturePathsNeverCreatePositiveSamples() {
        offer(100)
        PerCoinTruth9256.gradeDue9256(due) { m, a, _ ->
            when (m) {
                mint(1) -> null
                mint(2) -> listOf(a + 5_000L to 1.0, a + 20_000L to 100.0)
                mint(3) -> listOf(a + 5_000L to 1.0, due + 1L to 100.0)
                else -> path(a)
            }
        }
        assertFalse("only 97 complete distinct outcomes", live())
    }

    @Test fun grossGainsBelowTheExistingThreePercentModelCostDoNotProveThePass() {
        offer(100)
        PerCoinTruth9256.gradeDue9256(due) { _, a, _ -> path(a, 1.02) }
        assertFalse(live())
    }

    // superseded by V5.0.9526 — this test was `aNonformingPaperCandidateAndLiveRefusalNeverEnrollInThePaperTrial` and also
    // asserted that 100 LIVE refusals of forming coins enrolled nothing. A phone in LIVE mode makes no paper passes (22:01
    // report: trial entries 0 of 20,000), so R13's trial could never fill; a live-refused forming coin is now a shadow member
    // (Aate9526SpentMoveWiringTest). A candidate that is not forming still never enrolls, in either mode.
    @Test fun aNonformingCandidateNeverEnrollsInTheTrial() {
        repeat(100) { i ->
            assertFalse(LiveEdgeGate7877.formingRunTrial9302(mint(i + 1), lane, at, paper = true, forming = false))
            assertFalse(LiveEdgeGate7877.formingRunTrial9302(mint(i + 1), lane, at, paper = false, forming = false))
        }
        PerCoinTruth9256.gradeDue9256(due) { _, a, _ -> path(a) }
        assertFalse(live())
    }

    @Test fun persistenceRetainsIdentityClockMissingCoverageAndNoDuplicateVotes() {
        val book = FormingRunProof9302()
        assertTrue(book.offer(mint(1), lane, at, paper = true))
        assertTrue(book.offer(mint(2), lane, at, paper = true))
        assertTrue(book.complete(book.due(due).first(), 17.0, due))
        assertTrue(book.complete(book.due(due).first(), null, due))
        val restored = FormingRunProof9302().also { it.restore(book.encode()) }
        assertFalse(restored.offer(mint(1), lane, due + 1, paper = true))
        assertEquals(1L, restored.evidence(lane, due).side.n)
        assertEquals(1, restored.evidence(lane, due).missing)
        assertEquals(0L, restored.evidence(lane, due - 1).side.n)
        assertEquals(2, restored.evidence(lane, due - 1).pending)
        assertEquals("missing evidence is retried with its immutable first decision", 1, restored.due(due).size)
        assertEquals(1, restored.evidence(lane, due).unresolvedMatured)
    }

    @Test fun malformedKeysWrongLaneAndPrematureGradesCannotEnterTheBook() {
        val book = FormingRunProof9302()
        assertFalse(book.offer("pump", lane, at, true))
        assertFalse(book.offer("O".repeat(44), lane, at, true))
        assertFalse(book.offer("z".repeat(44), lane, at, true))
        assertFalse(book.offer(mint(1), "SHITCOIN", at, true))
        assertFalse(book.offer(mint(1), lane, at, false))
        assertTrue(book.offer(mint(1), lane, at, true))
        val e = book.due(due).single()
        assertFalse(book.complete(e, 100.0, due - 1))
        assertFalse(book.complete(e, Double.NaN, due))
        assertTrue(book.complete(e, 17.0, due))
        assertFalse(book.complete(e, 1000.0, due + 1))
    }

    @Test fun completedTrialReplayKeepsObservedStopAndSeparatesDiagnosticMarks() {
        val short = listOf(at + 5_000L to 1.0, at + 20_000L to 1.2)
        // superseded by V5.0.9308: an unfinished mark is diagnostic only, never a completed default grade.
        assertNull(EdgeTruth9248.managedNet9248(short, at))
        assertEquals(17.0, EdgeTruth9248.managedNet9248(short, at, requireCompleteHorizon = false)!!, 1e-9)
        assertNull(EdgeTruth9248.managedNet9248(short, at, requireCompleteHorizon = true))
        val stopped = listOf(at + 5_000L to 1.0, at + 20_000L to .80)
        assertEquals(-23.0, EdgeTruth9248.managedNet9248(stopped, at, requireCompleteHorizon = true)!!, 1e-9)
        val lateLoss = short + (at + 31 * 60_000L to .80)
        assertNull("a stale pre-horizon mark cannot borrow a later loss as the horizon price",
            EdgeTruth9248.managedNet9248(lateLoss, at, requireCompleteHorizon = true))
    }

    @Test fun aHundredPricedWinnersCannotHideOneUnresolvedMaturedCoin() {
        offer(101)
        PerCoinTruth9256.gradeDue9256(due) { m, a, _ -> if (m == mint(101)) null else path(a) }
        assertFalse("complete cohort coverage guards against survivor-only promotion", live())
        PerCoinTruth9256.gradeDue9256(due + 60_000L) { _, a, _ -> path(a) }
        assertFalse("a completed trial still never passes a live coin by itself (R304)", live(due + 60_000L))
    }

    @Test fun cachedProofExpiresWhenANewPendingTrialMaturesWithoutAnOutcome() {
        offer(100)
        PerCoinTruth9256.gradeDue9256(due) { _, a, _ -> path(a) }
        assertTrue("proof is still read for the report", PerCoinTruth9256.passProven9257(door, mint(250), lane, due))
        assertTrue(LiveEdgeGate7877.formingRunTrial9302(mint(101), lane, due, true, true))
        assertTrue("an unfinished horizon is not yet a missing matured outcome", PerCoinTruth9256.passProven9257(door, mint(250), lane, due))
        assertFalse("a cached result must notice the pending trial becoming due",
            PerCoinTruth9256.passProven9257(door, mint(250), lane, due + FormingRunProof9302.DUE_MS))
    }

    @Test fun truncatedPersistenceCannotSilentlyDropMissingOrLosingMembers() {
        val book = FormingRunProof9302()
        book.offer(mint(1), lane, at, true)
        book.offer(mint(2), lane, at, true)
        book.complete(book.due(due).first(), 17.0, due)
        val truncated = book.encode().lineSequence().take(3).joinToString("\n")
        val restored = FormingRunProof9302().also { it.restore(truncated) }
        assertEquals(0L, restored.evidence(lane, due).side.n)
    }
}
