package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeldQuoteBudget9499
import org.junit.Assert.*
import org.junit.Test

class Aate9499FloorBookTest {
    @Test fun retirementIsRouteScopedTimeBoundAndRequiresAnExplicitProviderAnswer() {
        val r = RetiredRoute9499()
        val mint = "a".repeat(40)
        val details = r.key("frontend-api-v3.pump.fun", "/coins/$mint")
        val swap = r.key("swap-api.pump.fun", "/v2/coins/$mint/candles")
        assertTrue(details >= 0 && swap >= 0 && details != swap)
        r.observe(details, 404, "missing mint", 1)
        assertEquals(0L, r.remaining(details, 2))
        r.observe(details, 404, "Cannot GET /coins/x", 3)
        assertTrue(r.remaining(details, 4) > 0L)
        assertEquals(0L, r.remaining(swap, 4))
        r.observe(swap, 410, "This endpoint has been deprecated", 5)
        assertTrue(r.remaining(swap, 6) > 0)
        assertEquals(0L, r.remaining(swap, 900005))
        assertEquals(-1, r.key("frontend-api-v3.pump.fun", "/coins/currently-live"))
        assertEquals(-1, r.key("other", "/coins/$mint"))
        r.observe(details, 200, "", 6)
        assertEquals(0L, r.remaining(details, 7))
    }

    @Test fun sameMillisecondDoesNotHideEvidenceOrIdentityChanges() {
        val token = Any()
        val frame = PassFrame9499(token, "m", 100, 7, "read")
        assertEquals("read", frame.read(token, "m", 100, 7))
        assertNull(frame.read(token, "m", 101, 7))
        assertNull(frame.read(token, "m", 100, 8))
        assertNull(frame.read(token, "M", 100, 7))
        assertNull(frame.read(Any(), "m", 100, 7))
        assertNull(PassFrame9499(token,"m",100,0,1).read(token,"m",100,0))
    }

    @Test fun aSmallAccountCanHitSeveralIndependentWalls() {
        assertEquals("CAP+DEPTH+LOSS+CASH+LANE", MinimumWalls9499.all(0.05,0.04,0.0,false,0.03,0.01))
        assertEquals("LOSS", MinimumWalls9499.all(0.05,0.05,0.08,false,0.16,0.1))
        assertEquals("DEPTH", MinimumWalls9499.all(0.05,0.05,Double.NaN,true,0.16,0.1))
    }

    private val book = ProfitFloorBook9499()
    private val key = "M|p|10|g|1"
    private fun mark(at: Long, current: Double, peak: Double, floor: Double, k: String = key, now: Long = at) =
        book.observe(k, at, now, current, peak, floor, 3000L)

    @Test fun ratchetsUpAndCannotLoosenAtABandTransition() {
        assertNull(mark(100, 20.0, 20.0, 8.0))
        assertNull(mark(200, 60.0, 60.0, 24.0))
        assertNull(mark(300, 35.0, 60.0, 9.0))
        assertEquals(24.0, book.saved(key)!!, 0.0)
        assertEquals(400L, mark(400, 24.0, 60.0, 15.0))
        assertTrue(book.stillDue(key, 400, 400, 400, 24.0))
        assertNull(mark(400, 24.0, 60.0, 59.0))
        assertNull(mark(500, 10.0, 60.0, 10.0))
        assertEquals(400L, mark(3500, 8.0, 60.0, 10.0))
        assertNull(mark(3600, 36.0, 60.0, 17.0))
        assertFalse(book.stillDue(key, 400, 3600, 3600, 36.0))
        assertEquals(3700L, mark(3700, -1.0, 60.0, Double.NaN))
        assertFalse(book.stillDue(key, 400, 3700, 3700, -1.0))
    }

    @Test fun reentryPartialRebaseAndRestartCannotBorrowOldAuthority() {
        assertEquals(200L, mark(200, 15.0, 60.0, 24.0))
        for (other in listOf("m|p|10|g|1", "M|p2|20|g|1", "M|p|10|g|2", "M|p|10|g2|1")) {
            assertFalse(book.stillDue(other, 200, 200, 201, 15.0))
            assertNull(mark(201, 0.0, 0.0, Double.NaN, other))
            assertNull(book.saved(other))
        }
        assertFalse(ProfitFloorBook9499().stillDue(key, 200, 200, 201, 15.0))
        // V5.0.9847 (R309) — the re-check takes the held quote while the quote is fresh by its own 20 s rule (was 5 s)
        assertFalse("ordinary venue mark is not freshened", book.stillDue(key, 200, 200, 5201, 15.0))
        assertTrue(book.stillDue(key, 200, 200, 5201, 15.0, heldQuote = true))
        assertTrue(book.stillDue(key, 200, 200, 20_200, 15.0, heldQuote = true))
        assertFalse(book.stillDue(key, 200, 200, 20_201, 15.0, heldQuote = true))
        assertFalse(book.stillDue(key, 200, 205, 205, 25.0))
    }

    @Test fun staleRepeatedAndImpossiblePricesDoNotChangeTheFloor() {
        assertNull(mark(0, 20.0, 20.0, 10.0))
        assertNull(mark(1, 20.0, 20.0, 10.0, now = 5002))
        assertNull(mark(200, 20.0, 20.0, 10.0, now = 199))
        assertNull(mark(250, Double.NaN, 20.0, 10.0))
        assertNull(mark(260, 22.0, 21.0, 10.0))
        assertNull(mark(270, 22.0, 22.0, 22.0))
        assertNull(book.saved(key))
        assertNull(mark(300, 20.0, 20.0, 8.0))
        assertNull(mark(300, 1.0, 20.0, 19.0))
        assertNull(mark(299, 1.0, 20.0, 19.0))
        assertEquals(8.0, book.saved(key)!!, 0.0)
    }

    @Test fun noBurstOrNestedCallsAndReal429CoolsTheSharedPath() {
        val b = HeldQuoteBudget9499()
        var calls = 0
        assertEquals(1, b.tryOnce(1000) {
            assertNull(b.tryOnce(3000) { ++calls })
            ++calls
        })
        assertNull(b.tryOnce(1999) { ++calls })
        try {
            b.tryOnce<Int>(2000) { throw RuntimeException("Jupiter GET 429: provider payload") }
            fail()
        } catch (_: RuntimeException) { }
        assertNull(b.tryOnce(31999) { ++calls })
        assertEquals(2, b.tryOnce(32000) { ++calls })
        assertEquals(2, calls)
        assertFalse(b.report().contains("payload"))
        assertEquals("OBS_PAUSED", HeldQuoteBudget9499.failure(Exception("Jupiter observation quote yielded after 429")))
        assertEquals("HTTP_429", HeldQuoteBudget9499.failure(Exception("Jupiter GET 429: provider payload")))
    }
}
