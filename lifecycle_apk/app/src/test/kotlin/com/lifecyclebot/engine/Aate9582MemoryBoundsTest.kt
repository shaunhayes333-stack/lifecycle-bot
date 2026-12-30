package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.CandidateComponentBook8521
import com.lifecyclebot.v3.scoring.EducationSubLayerAI
import com.lifecyclebot.v3.scoring.EntrySnapshotBook9582
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * V5.0.9582 — the three stores that grew fastest between the phone's heap maps taken 29 and 174 minutes into a run
 * (education entry snapshots 1.6 MB to 7.2 MB, current-candidate components 1.0 MB to 4.5 MB, forensic emit stamps
 * under 1 MB to 4.9 MB) each have a bound that works inside a run, keep what a reader can still be served, and are in
 * MemoryGuard7977's count.
 */
class Aate9582MemoryBoundsTest {
    private val minute = 60_000L

    @Before fun reset() { ForensicEmitRateLimiter6356.resetForTest() }

    /** Sweeps once a minute from [fromMs] to [toMs] inclusive, the way the scoring path does. */
    private fun sweepEachMinute(book: EntrySnapshotBook9582<String>, fromMs: Long, toMs: Long, held: (String, Long) -> Boolean): Int {
        var dropped = 0
        var t = fromMs
        while (t <= toMs) { dropped += book.sweep(t) { k -> held(k, t) }; t += minute }
        return dropped
    }

    @Test fun aCoinScoredAndNeverBoughtLeavesAfterThirtyMinutesNotTwentyFourHours() {
        val book = EntrySnapshotBook9582<String>()
        val t0 = 1_000_000L
        book.put("live:neverBought", "scores", t0)
        sweepEachMinute(book, t0, t0 + 30 * minute) { _, _ -> false }
        assertEquals("still inside the 30 minutes", "scores", book["live:neverBought"])
        sweepEachMinute(book, t0 + 31 * minute, t0 + 32 * minute) { _, _ -> false }
        assertNull(book["live:neverBought"])
        assertEquals(0, book.size())
    }

    @Test fun aHeldPositionsSnapshotStaysForTheWholeHoldAndThirtyMinutesPastItsClose() {
        val book = EntrySnapshotBook9582<String>()
        val t0 = 1_000_000L
        val closeAt = t0 + 6 * 60 * minute   // a six hour hold
        book.put("live:held", "entry", t0)
        book.put("live:other", "x", t0)
        sweepEachMinute(book, t0, closeAt) { k, _ -> k == "live:held" }
        assertEquals("entry", book["live:held"])
        assertNull("the coin that was not held left hours ago", book["live:other"])
        // sold: no longer held; the close is learnt some time after the position leaves the books
        sweepEachMinute(book, closeAt + minute, closeAt + 30 * minute) { _, _ -> false }
        assertEquals("the learners can still read it 30 minutes after the last sweep that saw it held", "entry", book["live:held"])
        sweepEachMinute(book, closeAt + 31 * minute, closeAt + 32 * minute) { _, _ -> false }
        assertNull(book["live:held"])
    }

    @Test fun nothingIsDroppedOnTheFirstLookBackAfterThePathWentQuiet() {
        val book = EntrySnapshotBook9582<String>()
        val t0 = 1_000_000L
        sweepEachMinute(book, t0, t0 + 40 * minute) { _, _ -> false }
        book.put("live:boughtAndSoldWhileNothingLooked", "entry", t0 + 40 * minute)
        // no sweep for two hours (scoring paused); the position opened and closed inside the pause
        val back = t0 + 160 * minute
        assertEquals(0, book.sweep(back) { false })
        assertEquals("entry", book["live:boughtAndSoldWhileNothingLooked"])
        // sweeps resume: it leaves only after a whole unbroken 30 minutes of them
        sweepEachMinute(book, back + minute, back + 29 * minute) { _, _ -> false }
        assertEquals("entry", book["live:boughtAndSoldWhileNothingLooked"])
        sweepEachMinute(book, back + 30 * minute, back + 31 * minute) { _, _ -> false }
        assertNull(book["live:boughtAndSoldWhileNothingLooked"])
    }

    @Test fun aHeldTestThatThrowsKeepsTheSnapshot() {
        val book = EntrySnapshotBook9582<String>()
        val t0 = 1_000_000L
        book.put("live:unknown", "entry", t0)
        sweepEachMinute(book, t0, t0 + 120 * minute) { _, _ -> throw IllegalStateException("books not readable") }
        assertEquals("entry", book["live:unknown"])
    }

    @Test fun aRewrittenSnapshotStartsItsClockAgainAndRemoveHandsItBack() {
        val book = EntrySnapshotBook9582<String>()
        val t0 = 1_000_000L
        book.put("paper:rescored", "first", t0)
        sweepEachMinute(book, t0, t0 + 25 * minute) { _, _ -> false }
        book.put("paper:rescored", "second", t0 + 25 * minute)
        sweepEachMinute(book, t0 + 26 * minute, t0 + 50 * minute) { _, _ -> false }
        assertTrue(book.containsKey("paper:rescored"))
        assertEquals("second", book.remove("paper:rescored"))
        assertFalse(book.containsKey("paper:rescored"))
        assertTrue(book.sweepDue(t0 + 51 * minute))
        assertFalse(book.sweepDue(t0 + 50 * minute + 1))
    }

    @Test fun aSnapshotKeyNamesItsModeAndCoinAndAPositionKeyNamesNeither() {
        assertEquals("live" to "MintAbc", EducationSubLayerAI.mintOfSnapshotKey9582(EducationSubLayerAI.entrySnapshotKey8491("MintAbc", " LIVE ")))
        assertEquals("paper" to "MintAbc", EducationSubLayerAI.mintOfSnapshotKey9582("paper:MintAbc"))
        assertNull(EducationSubLayerAI.mintOfSnapshotKey9582("live:position:pos-1"))
        assertNull(EducationSubLayerAI.mintOfSnapshotKey9582(":MintAbc"))
        assertNull(EducationSubLayerAI.mintOfSnapshotKey9582("live:"))
        assertNull(EducationSubLayerAI.mintOfSnapshotKey9582("noColon"))
    }

    @Test fun candidateComponentsNoReaderCanBeServedLeaveAndFreshOnesStillRead() {
        val book = CandidateComponentBook8521()
        val t0 = 1_000_000L
        repeat(3_000) { book.record("live:old$it", mapOf("MomentumPredictorAI" to 5), t0, false) }
        book.record("live:fresh", mapOf("MomentumPredictorAI" to 7), t0 + 40_000L, false)
        assertEquals("under the 4,096 ceiling nothing left before this build", 3_001, book.size())
        assertEquals(3_000, book.bound(t0 + 45_001L))
        assertEquals(1, book.size())
        assertEquals(7, book.read("live:fresh", t0 + 45_001L)!!.getValue("MomentumPredictorAI"))
        assertEquals("inside the 45 seconds nothing leaves", 0, book.bound(t0 + 85_000L))
    }

    @Test fun aForensicStampPastItsCooldownLeavesAndOneInsideItStillSuppresses() {
        val t0 = 1_000_000L
        for (i in 0 until 2_000) assertTrue(ForensicEmitRateLimiter6356.shouldEmitAt9582("BASIS_BREAK_8019", "coin$i", 30_000L, t0))
        assertEquals("one stamp per label and coin", 2_000, ForensicEmitRateLimiter6356.count9582())
        assertTrue(ForensicEmitRateLimiter6356.shouldEmitAt9582("BASIS_BREAK_8019", "late", 30_000L, t0 + 20_000L))
        // 31 s after the burst: a write sweeps the 2,000 stamps that can no longer suppress anything
        assertTrue(ForensicEmitRateLimiter6356.shouldEmitAt9582("BASIS_BREAK_8019", "next", 30_000L, t0 + 31_000L))
        assertEquals(2, ForensicEmitRateLimiter6356.count9582())
        assertFalse("still inside its own 30 s", ForensicEmitRateLimiter6356.shouldEmitAt9582("BASIS_BREAK_8019", "late", 30_000L, t0 + 45_000L))
        assertTrue("past it", ForensicEmitRateLimiter6356.shouldEmitAt9582("BASIS_BREAK_8019", "late", 30_000L, t0 + 50_000L))
        assertTrue("a swept key emits again, as it would have with its stamp kept", ForensicEmitRateLimiter6356.shouldEmitAt9582("BASIS_BREAK_8019", "coin7", 30_000L, t0 + 50_000L))
    }

    @Test fun aLongerCooldownIsKeptForItsWholeLengthAndABurstIsHeldToTheCap() {
        val t0 = 1_000_000L
        assertTrue(ForensicEmitRateLimiter6356.shouldEmitAt9582("SLOW_LABEL", "lane", 10 * minute, t0))
        assertEquals(0, ForensicEmitRateLimiter6356.bound9582(t0 + 5 * minute))
        assertFalse(ForensicEmitRateLimiter6356.shouldEmitAt9582("SLOW_LABEL", "lane", 10 * minute, t0 + 9 * minute))
        assertTrue(ForensicEmitRateLimiter6356.shouldEmitAt9582("SLOW_LABEL", "lane", 10 * minute, t0 + 10 * minute))
        val burst = t0 + 11 * minute
        for (i in 0 until 6_000) ForensicEmitRateLimiter6356.shouldEmitAt9582("BURST", "coin$i", 30_000L, burst + i / 100)
        assertTrue(ForensicEmitRateLimiter6356.count9582() <= ForensicEmitRateLimiter6356.MAX_KEYS_9582)
    }

    @Test fun theThreeStoresAreInTheMemoryCountWithATrim() {
        val stores = MemoryGuard7977.registeredStores8144()
        assertTrue("forensicEmitStamps9582" in stores)
        assertTrue("educationEntryBooks9582" in stores)
        assertTrue(MemoryGuard7977.untrimmedStores8309().isEmpty())
    }

    @Test fun theOldBoundAndTheSecondMapAreGoneNotLeftBesideTheNewOnes() {
        val education = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/EducationSubLayerAI.kt").readText()
        assertFalse("the 24 hour bound that never fired", education.contains("REAL_ACCURACY_EXPIRY_MS"))
        assertFalse("the unbounded regime map", education.contains("pendingEntryMarketRegime7403"))
        assertTrue(education.contains("private val pendingEntryScores = EntrySnapshotBook9582<EntryScoreSnapshot>()"))
        assertTrue(education.contains("val entryRegime7403 = pendingEntryScores[outcomeSnapshotKey8491(outcome)]?.regime"))
        val limiter = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ForensicEmitRateLimiter6356.kt").readText()
        assertTrue(limiter.contains("lastEmitAtMs.entries.removeIf { nowMs - it.value >= keepMs }"))
    }
}
