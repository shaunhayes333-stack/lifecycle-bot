package com.lifecyclebot.perps

import org.junit.Assert.*
import org.junit.Test

/** Invalid prices never become observations; missing optional flow does not erase valid price data. */
class Aate9325MajorTapeObservedCandleTest {
    private fun row(open: String = "100", high: String = "102", low: String = "99", close: String = "101", volume: String = "12", buy: String = "7") =
        "[[3600000,\"$open\",\"$high\",\"$low\",\"$close\",\"$volume\",7199999,\"0\",5,\"$buy\"]]"
    private fun parse(body: String) = MajorTape8910.parseKlines8910(body, 8_000_000L)

    @Test fun finite_ordered_candle_retains_its_measured_values() {
        val c = parse(row()).single()
        assertEquals(100.0, c.open, 0.0); assertEquals(101.0, c.close, 0.0)
        assertEquals(12.0, c.volume, 0.0); assertEquals(7.0 / 12.0, c.buyShare, 0.0)
    }

    @Test fun nonfinite_price_fields_never_enter_the_source_tape() {
        assertTrue(parse(row(open = "Infinity", high = "Infinity")).isEmpty())
        assertTrue(parse(row(high = "Infinity")).isEmpty())
        assertTrue(parse(row(close = "Infinity", high = "Infinity")).isEmpty())
        assertTrue(parse(row(low = "NaN")).isEmpty())
    }

    @Test fun inverted_open_or_close_outside_the_measured_range_is_rejected() {
        assertTrue(parse(row(open = "103")).isEmpty())
        assertTrue(parse(row(close = "98")).isEmpty())
        assertTrue(parse(row(high = "98")).isEmpty())
        assertTrue(parse(row(low = "102")).isEmpty())
    }

    @Test fun invalid_total_volume_is_not_an_observation() {
        assertTrue(parse(row(volume = "-1")).isEmpty())
        assertTrue(parse(row(volume = "Infinity")).isEmpty())
        assertTrue(parse(row(volume = "")).isEmpty())
        assertEquals(0.0, parse(row(volume = "0", buy = "0")).single().volume, 0.0)
    }

    @Test fun unavailable_or_impossible_buyer_volume_leaves_price_only_evidence() {
        for (buy in listOf("", "NaN", "Infinity", "-1", "13")) {
            val c = parse(row(buy = buy)).single()
            assertEquals(101.0, c.close, 0.0)
            assertTrue("buyer volume $buy must remain unknown", c.takerBuy.isNaN())
            assertTrue(c.buyShare.isNaN())
        }
    }

    @Test fun measured_zero_and_complete_buy_volume_remain_observed() {
        assertEquals(0.0, parse(row(buy = "0")).single().buyShare, 0.0)
        assertEquals(1.0, parse(row(buy = "12")).single().buyShare, 0.0)
    }
}
