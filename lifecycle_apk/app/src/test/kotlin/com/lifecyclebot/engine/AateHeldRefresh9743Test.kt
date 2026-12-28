package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeldRefresh9743
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class AateHeldRefresh9743Test {
    private val book = HeldRefresh9743()
    private fun due(now: Long, read: Long = 0, qty: Long = 400, mint: String = "A",
                    id: String = "one", start: Long = 1000) =
        book.claim(mint, id, start, BigInteger.valueOf(qty), read, now, 1500)

    @Test fun aQuietStreamRefreshesEvenDuringTheRouterWait() {
        assertFalse(due(2499, 1000))
        assertTrue(due(2500, 1000))
        assertFalse(due(3999, 1000))
        assertTrue(due(4000, 1000))
        assertFalse(due(5500, 5400))
        assertTrue(due(6900, 5400))
    }

    @Test fun aPartialChangesTheSizeBeforeTheOldAskCompletes() {
        assertTrue(due(1000))
        assertTrue(due(1001, qty = 300))
        assertFalse(due(1002, qty = 300))
        assertTrue(due(1002, qty = 300, mint = "B"))
        assertTrue(due(1003, qty = 300, id = "two", start = 1003))
        assertFalse(due(1004, qty = 300))
        assertFalse(due(1005, qty = 0))
    }

    @Test fun aGapDoesNotSpendThePeakOrSellOnTheOldQuote() {
        val floors = ProfitFloorBook9499()
        val key = "A|one|1000|1|1"
        val lock = GreenFloor8363.floor8370(900.0, 0.0)
        assertEquals(550.0, lock, 1e-9)
        assertNull(floors.observe(key, 1000, 1000, 900.0, 900.0, lock, 3000))
        assertTrue(due(7000, 1000))
        assertNull(floors.observe(key, 1001, 7000, 520.0, 900.0, lock, 3000))
        assertEquals(lock, floors.saved(key)!!, 1e-9)
        assertEquals(7100L, floors.observe(key, 7100, 7100, 520.0, 900.0, lock, 3000))
        assertNull(floors.observe(key, 7100, 7101, 520.0, 900.0, lock, 3000))
        // R309: a held quote remains usable for 20 seconds, never beyond.
        assertFalse(floors.stillDue(key, 7100, 7100, 13000, 520.0))
        assertTrue(floors.stillDue(key, 7100, 7100, 13000, 520.0, heldQuote = true))
        assertTrue(floors.stillDue(key, 7100, 7100, 27100, 520.0, heldQuote = true))
        assertFalse(floors.stillDue(key, 7100, 7100, 27101, 520.0, heldQuote = true))
    }
}
