package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9644RunnerPreservationTest {
    @Test fun aRisingRunnerKeepsItsFloorAndOnlyFreshBreachesOffer() {
        val book = ProfitFloorBook9499()
        val lot = "synthetic|first"
        val first = GreenFloor8363.floor8370(300.0, 0.0)
        val raised = GreenFloor8363.floor8370(320.0, 0.0)
        assertEquals(160.0, first, 1e-9)
        assertEquals(173.0, raised, 1e-9)
        assertNull(book.observe(lot, 1000L, 1000L, 299.0, 300.0, first, 3000L))
        assertNull(book.observe(lot, 2000L, 2000L, 319.0, 320.0, raised, 3000L))
        assertEquals(raised, book.saved(lot)!!, 1e-9)
        assertTrue(ProfitFloorBook9499.fresh(3000L, 7000L))
        assertTrue(ProfitFloorBook9499.fresh(3000L, 8000L))
        assertFalse(ProfitFloorBook9499.fresh(3000L, 8001L))
        assertNull(book.observe(lot, 3000L, 8001L, 170.0, 320.0, first, 3000L))
        assertEquals(8100L, book.observe(lot, 8100L, 8100L, 170.0, 320.0, first, 3000L))
        assertTrue(book.stillDue(lot, 8100L, 8100L, 8100L, 170.0))
        assertFalse(book.stillDue("synthetic|second", 8100L, 8100L, 8100L, 170.0))
        assertNull(book.observe(lot, 9000L, 9000L, 190.0, 320.0, raised, 3000L))
        assertFalse(book.stillDue(lot, 8100L, 9000L, 9000L, 190.0))
    }
}
