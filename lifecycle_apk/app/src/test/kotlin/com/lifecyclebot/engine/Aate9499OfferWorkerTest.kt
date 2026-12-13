package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9499OfferWorkerTest {
    private val wake = OfferWake9499.Offer("mint", 9, 1, 10000)
    private fun selected() = OfferWake9499().also {
        it.start(1)
        it.offer(wake)
        assertEquals(wake, it.due(11250, 1))
    }

    @Test fun losingCapacityAfterSelectionCannotExtendOrDuplicateAnOffer() {
        val q = selected()
        assertTrue(q.readyForWorker(wake, 11251, false))
        assertFalse(q.readyForWorker(wake, 11252, true))
        assertFalse(q.readyForWorker(wake, 11253, false))
        q.offer(wake.copy(at = 12000))
        assertNull(q.due(12249, 1))
        assertEquals(wake, q.due(12250, 1))
        q.busy(wake, 12251)
        assertNull(q.due(15001, 1))
        assertTrue(q.line().contains("dispatched=0"))
    }

    @Test fun noRetryForAnsweredReplacedOrPriorGeneration() {
        val q = selected()
        q.gate(wake.mint, 9, 1)
        assertFalse(q.readyForWorker(wake, 11300, true))
        q.busy(wake, 11400)
        assertNull(q.due(12300, 1))
        val replaced = selected()
        val next = wake.copy(version = 10)
        replaced.offer(next)
        assertFalse(replaced.readyForWorker(wake, 11300, true))
        assertEquals(next, replaced.due(12300, 1))
        replaced.start(2)
        assertFalse(replaced.readyForWorker(next, 12400, true))
        assertNull(replaced.due(13500, 2))
    }

    @Test fun lateBusyCheckYieldsOnceAndAllowsAnotherMintToRunFirst() {
        val q = selected()
        val other = wake.copy(mint = "other")
        q.offer(other)
        assertFalse(q.readyForWorker(wake, 11300, true))
        q.busy(wake, 11400)
        assertEquals(other, q.due(12300, 1))
        assertEquals(wake, q.due(13300, 1))
        assertTrue(q.readyForWorker(wake, 13301, false))
        q.launched()
        assertNull(q.due(14310, 1))
        assertTrue(q.line().contains("busy=1 dispatched=1"))
    }
}
