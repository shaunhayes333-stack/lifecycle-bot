package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExitObservationClock
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import org.junit.Assert.*
import org.junit.Test

class Aate9645ProtectionClockTest {
    @Test fun displayLifetimeCannotSuppressAnExactLiveRefresh() {
        val at = 100_000L
        for (age in listOf(0L, 1_500L, 4_999L, 5_000L, 5_001L, 14_488L, 20_000L)) {
            assertEquals(age <= 5_000L, HeldProtectionEvidence.reserveSufficient(true, at, at + age))
            assertTrue(HeldProtectionEvidence.reserveSufficient(false, at, at + age))
        }
        assertFalse(HeldProtectionEvidence.reserveSufficient(true, at + 1, at))
        assertFalse(HeldProtectionEvidence.reserveSufficient(true, 0, at))
        // A stale venue read cannot keep waking the routed provider at the 400 ms local cadence.
        assertFalse(HeldExitQuote8189.reAsk9512(at - 500, at, false, at - 8_000, at - 5_001))
        assertTrue(HeldExitQuote8189.reAsk9512(at - 500, at, false, at - 8_000, at - 5_000))
        assertFalse(HeldExitQuote8189.reAsk9512(at - 500, at, true, at - 8_000, at - 25))
        assertFalse(HeldExitQuote8189.due8189(at - 2_499, at, false))
        assertTrue(HeldExitQuote8189.due8189(at - 2_500, at, false))
    }

    @Test fun aMissingAnswerNeverBecomesAFillOrAnEarlierOffer() {
        val floor = ProfitFloorBook9499()
        val key = "mint|lot|entry|generation|epoch"
        val armAt = 100_000L
        fun mark(at: Long, now: Long, pct: Double) = floor.observe(key, at, now, pct, 7.2143, .5, 3000)
        assertNull(mark(armAt, armAt, 7.2143))
        assertNull(mark(armAt, armAt + 5_001, .1))
        assertNull(mark(armAt + 1, armAt + 14_488, .1))
        assertEquals(armAt + 14_488, mark(armAt + 14_488, armAt + 14_488, -1.2708))
        assertFalse(floor.stillDue("newLot", armAt + 14_488, armAt + 14_488, armAt + 14_488, -1.2708))
        assertNull(mark(armAt + 14_489, armAt + 14_489, 1.5))
        assertFalse(floor.stillDue(key, armAt + 14_488, armAt + 14_489, armAt + 14_489, 1.5))
    }

    @Test fun closingAndFutureMarksMustFallOnTheCorrectSideOfTheirBoundaries() {
        val t = 1_000_000L
        val open = t - 52_066
        assertEquals(open, ExitObservationClock.entryAt(t, 52_066))
        assertEquals(open, ExitObservationClock.entryAt(t, 0, open))
        assertNull(ExitObservationClock.entryAt(t, 0))
        assertNull(ExitObservationClock.entryAt(t, 0, t + 1))
        assertNull(ExitObservationClock.entryAt(t, -1, open))
        assertNull(ExitObservationClock.entryAt(t, t, open))
        fun price(at: Long) = ExitObservationClock.price(1.0, at, open, t, t + 1_000, 120_000)
        assertNull(price(open - 1))
        assertEquals(1.0, price(open)!!, 0.0)
        assertEquals(1.0, price(t)!!, 0.0)
        assertNull(price(t + 26))
        val due = t + 900_000
        assertNull(ExitObservationClock.price(1.1, due - 1, due, due, due, 120_000))
        assertNull(ExitObservationClock.price(1.1, due + 1, due, due, due, 120_000))
        assertNull(ExitObservationClock.price(Double.NaN, due, due, due, due, 120_000))
        assertNull(ExitObservationClock.price(1.1, due, due, due + 120_001, due + 120_001, 120_000))
        assertEquals(1.1, ExitObservationClock.price(1.1, due, due, due + 3, due + 3, 120_000)!!, 0.0)
    }

    @Test fun missingAndManualClosesDoNotEnrolOrSilenceAGradeableClose() {
        val clock = DecisionClock9498()
        val lot = DecisionClock9498.Lot(true, "fullMint", "live:fullMint:session:lot", 9_000, "LIVE|SELL")
        fun offer(at: Long, exclusion: String? = null) = clock.offer(lot, 10_000, 11_000,
            DecisionClock9498.Mark(1.0, at), false, false, exclusion)
        assertEquals("NO_CAUSAL_MARK", offer(8_999))
        assertEquals("NO_CAUSAL_MARK", offer(10_026))
        assertEquals("MISSING_ENTRY", offer(9_950, "MISSING_ENTRY"))
        assertEquals("MANUAL", offer(9_950, "MANUAL"))
        assertEquals("EXCLUDED", offer(9_950, "EXCLUDED"))
        assertEquals("UNVERIFIED", offer(9_950, "UNVERIFIED"))
        assertTrue(clock.due(910_000).isEmpty())
        assertEquals("TRACKED", offer(9_950))
        assertEquals("DUPLICATE", offer(9_950))
        val e = clock.due(910_000).single()
        assertEquals(9_000L, e.lot.entry)
        assertEquals(9_950L, e.observed)
    }

    @Test fun noLatchZeroThresholdHeartbeatAndOtherLotsCannotProveProtection() {
        val book = HeldProtectionEvidence(2)
        fun check(id: String, at: Long, price: Double = 1.0, stop: Double = .9) =
            book.compared(id, "Mint", at, 200, price, price, stop, 0.0, 0.0, 0.0)
        fun proof(id: String) = book.report(id, "Mint", 1_000, 5_000)
        check("A", 1_200, 0.0)
        check("A", 1_300, stop = 0.0)
        check("A", 1_400, stop = Double.NaN)
        assertEquals("NO_MATCHED_COMPARISON", proof("A"))
        check("A", 2_000)
        check("A", 1_900)
        assertTrue(proof("A").contains("atMs=2000"))
        assertTrue(proof("A").contains("stop=0.9"))
        assertEquals(-15.0, book.comparedStopPct9883("A", "Mint", 1_000, .9 / .85, 5_000)!!, 1e-9)
        assertNull(book.comparedStopPct9883("A", "mint", 1_000, 1.0, 5_000))
        assertNull(book.comparedStopPct9883("A", "Mint", 2_001, 1.0, 5_000))
        assertNull(book.comparedStopPct9883("A", "Mint", 1_000, 1.0, 62_001))
        assertNull(book.comparedStopPct9883("A", "Mint", 1_000, 1.0, 61_801))
        assertEquals("NO_MATCHED_COMPARISON", book.report("A", "mint", 1_000, 5_000))
        assertEquals("NO_MATCHED_COMPARISON", book.report("A", "Mint", 2_001, 5_000))
        assertEquals("NO_MATCHED_COMPARISON", book.report("A", "Mint", 1_000, 1_999))
        check("B", 2_001)
        check("C", 2_002)
        assertEquals("NO_MATCHED_COMPARISON", proof("A"))
        assertTrue(proof("C").contains("atMs=2002"))
    }
}
