package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

/** V5.0.9647 — a risk-clock stop is judged against the line that fired it. Replay of mew (EfTC9D), 21 Dec 03:08, 5.0.9645 live. */
class Aate9647LatchedStopDepthTest {
    private val s = StopMarkConfirm8418

    @Test fun theLatchedLineIsUsedOnlyWhenShallowerThanTheImpliedDepth() {
        assertEquals(-9.24, s.latchedDepthPct9647(0.00002994, 0.00003299)!!, 0.02)
        assertNull("not a loss line", s.latchedDepthPct9647(0.00004, 0.00003299))
        assertNull(s.latchedDepthPct9647(null, 0.00003299)); assertNull(s.latchedDepthPct9647(Double.NaN, 1.0)); assertNull(s.latchedDepthPct9647(1.0, 0.0))
        assertEquals(-9.24, s.shallowerDepth9647(-15.0, -9.24)!!, 0.0)
        assertEquals("a deeper or mis-scaled latch never deepens the stop", -15.0, s.shallowerDepth9647(-15.0, -99.0)!!, 0.0)
        assertEquals(-15.0, s.shallowerDepth9647(-15.0, null)!!, 0.0)
        assertNull("a stop with no implied depth is still refuted only by a green read", s.shallowerDepth9647(null, -9.24))
    }

    @Test fun mewIsConfirmedByItsFirstVenueReadInsteadOfHeldFiveMinutes() {
        // The bag's venue reads from the report: (ms after the 03:08:26.797 trigger, SOL out) against 0.011775505 SOL cost.
        val cost = 0.011775505
        val reads = listOf(303_153L to 0.01096899, 306_396L to 0.01096899, 309_767L to 0.01096899, 313_458L to 0.01096899,
            316_741L to 0.01096899, 320_116L to 0.01096899, 323_688L to 0.01055808, 327_486L to 0.01055830, 331_142L to 0.01055830)
        fun firstSale(depth: Double?) = reads.first { (_, out) -> !s.venueRefutes8489((out / cost - 1.0) * 100.0, depth) }
        val before = firstSale(s.impliedStopDepthPct8681("PROTECTIVE_EXIT_CATASTROPHE_6450_RISKCLOCK"))
        val after = firstSale(s.shallowerDepth9647(-15.0, s.latchedDepthPct9647(0.00002994, 0.00003299)))
        assertEquals("9645: six reads at -6.85 % refuted a -9.24 % stop judged as -15 %", 323_688L, before.first)
        assertEquals("the first retained read confirms it", 303_153L, after.first)
        assertTrue("and it is sold for more", after.second > before.second && after.second - before.second > 0.0004)
        assertTrue("a read near entry still refutes a wick", s.venueRefutes8489(-3.0, -9.24))
    }

    @Test fun theVenueHoldReadsTheLatch() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StopMarkConfirm8418.kt").readText()
        val fn = src.substringAfter("fun stopVenueHold9580(").substringBefore("\n    }\n")
        val depth = src.substringAfter("private fun stopDepth9647(").substringBefore("\n\n")
        assertTrue(depth.contains("stopDepthPct8489(reason) ?: shallowerDepth9647(impliedStopDepthPct8681(reason), latchedDepth9647(ts, reason))"))
        assertTrue(fn.contains("val depth9647 = stopDepth9647(ts, reason)"))
        val fallback = src.substringAfter("fun sellsWithoutRouteQuote8706(").substringBefore("\n    }\n")
        assertTrue(fallback.contains("val depth9647 = stopDepth9647(ts, reason)"))
        assertTrue(fallback.contains("venueRefutes8489(read8728, depth9647)"))
        // V5.0.9976 — 5.0.9973 (R510) reads the same latched depth once more: the newest venue read past it confirms the stop
        assertTrue(fn.contains("earlierReadConfirms9973(ts, key8631, nowMs, depth9647)"))
        assertEquals(5, fn.split("depth9647").size - 1)
        assertTrue(src.contains("""if (!reason.contains("_6450")) return null"""))
    }
}
