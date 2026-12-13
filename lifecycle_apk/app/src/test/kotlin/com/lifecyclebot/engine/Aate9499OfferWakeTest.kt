package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeardClock9075
import org.junit.Assert.*
import org.junit.Test

class Aate9499OfferWakeTest {
    @Test fun oneReviewOnlyForAnUnansweredCurrentCandidate() {
        val q = OfferWake9499()
        q.start(1L)
        val offer = OfferWake9499.Offer("A", 20, 1, 5000)
        q.offer(offer)
        q.offer(offer.copy(at = 6000))
        assertNull(q.due(6249, 1))
        assertNull(q.due(6250, 2))
        assertEquals(offer, q.due(6250, 1))
        assertTrue(q.current(offer, 6250))
        q.offer(offer.copy(at = 6600))
        assertNull(q.due(8000, 1))
        q.gate("A", 19, 1)
        assertTrue(q.current(offer, 8000))
        q.gate("A", 20, 1)
        assertFalse(q.current(offer, 8001))
        q.offer(offer.copy(at = 9000))
        assertNull(q.due(10500, 1))
        q.start(2)
        val next = offer.copy(generation = 2, at = 11000)
        q.offer(offer)
        q.offer(next)
        q.gate("A", 20, 1)
        assertEquals(next, q.due(12250, 2))
        q.offer(next.copy(version = 21, at = 12250))
        assertFalse(q.current(next, 12250))
        q.gate("A", 21, 2)
        assertNull(q.due(14000, 2))
    }

    @Test fun boundedExpiryAndNoFlood() {
        val q = OfferWake9499(2)
        q.start(3)
        for (mint in listOf("A","B","C")) q.offer(OfferWake9499.Offer(mint, 7, 3, 10000))
        assertEquals("B", q.due(12000, 3)?.mint)
        assertNull(q.due(12999, 3))
        assertEquals("C", q.due(13000, 3)?.mint)
        q.offer(OfferWake9499.Offer("D", 1, 3, 12000))
        assertNull(q.due(17001, 3))
    }

    @Test fun twoRejectionsCannotMonopoliseTheRetryBudget() {
        val c = HeardClock9075
        c.resetForTest9075()
        val claims = mutableListOf<String>()
        try {
            val t = 1_797_160_236_605L
            val listener: (HeardClock9075.Nudge9321) -> Unit = { claims.add(it.mint); it.finish9321(false) }
            c.nudge9079 = listener
            for (i in 0..3) c.heard9075("A".repeat(32) + i, t + i, "PRINT")
            for (i in 1..4) c.sweep9075(t + i * 2000L, true)
            assertEquals(8, claims.size)
            assertEquals(4, claims.take(4).distinct().size)
            assertEquals(4, claims.drop(4).distinct().size)
        } finally { c.resetForTest9075() }
    }

    @Test fun busyMintRetainsOnlyTheOriginalDeadlineAndGateCancelsIt() {
        val q = OfferWake9499()
        q.start(1L)
        val o = OfferWake9499.Offer("a", 7, 1, 5000)
        q.offer(o)
        assertEquals(o, q.due(6250, 1))
        q.busy(o, 6300)
        assertNull(q.due(6999, 1))
        assertEquals(o, q.due(7250, 1))
        q.busy(o, 7350)
        q.gate("a", 7, 1)
        assertNull(q.due(8300, 1))
        val newer = o.copy(version = 8)
        q.offer(newer)
        assertEquals(newer, q.due(9200, 1))
        q.busy(newer, 9300)
        assertNull(q.due(10200, 1))
    }

    @Test fun changedVenueInvalidatesThePickRefusalButNeverApprovesIt() {
        val grab = RunnerGrabLane8343
        val v = RunnerGrabLane8343.Verdict8343(false, "VENUE_NOT_EXIT_SAFE",
            grab.EVIDENCE_HUNTER_9240, "", 7000L, pickKey9499 = "p")
        assertTrue(grab.changed9499(v, "CURVE"))
        assertFalse(grab.changed9499(v, null))
        assertFalse(grab.changed9499(v.copy(pickKey9499 = null), "CURVE"))
        assertFalse(grab.changed9499(v.copy(why = "MAYHEM"), "CURVE"))
        assertFalse(grab.changed9499(v.copy(why = "SAFETY"), "CURVE"))
        assertTrue(grab.changed9499(v.copy(admitted = true, why = "OK", venue = "CURVE"), null))
        assertFalse(v.admitted)
    }
}
