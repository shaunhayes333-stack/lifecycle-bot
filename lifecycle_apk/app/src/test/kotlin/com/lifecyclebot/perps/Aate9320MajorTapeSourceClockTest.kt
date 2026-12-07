package com.lifecyclebot.perps

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Download time cannot replace the source time or the declared four-hour OI interval. */
class Aate9320MajorTapeSourceClockTest {
    private val hour = 3_600_000L
    private val now = 100L * hour
    private fun tape(lastOpen: Long) = (0 until 24).map { i ->
        MajorSetups8910.Candle8910(lastOpen - (23 - i) * hour, 100.0, 102.0, 99.0, 101.0, 10.0, 6.0)
    }
    @After fun clear() = MajorTape8910.resetForTest8910()

    @Test fun a_new_download_does_not_make_old_source_candles_current() {
        MajorTape8910.putForTest8910("SOL", tape(now - 30 * hour), now)
        assertNull(MajorTape8910.candles8910("SOL", now))
        assertFalse(MajorTape8910.fresh8910(now).containsKey("SOL"))
    }

    @Test fun recent_closed_source_candles_keep_the_original_freshness_budget() {
        val source = tape(now - hour)
        MajorTape8910.putForTest8910("SOL", source, now)
        assertEquals(source, MajorTape8910.candles8910("SOL", now))
        assertEquals(source, MajorTape8910.fresh8910(now)["SOL"])
    }

    @Test fun a_future_or_still_open_source_bar_is_not_a_closed_tape() {
        MajorTape8910.putForTest8910("SOL", tape(now), now)
        assertNull(MajorTape8910.candles8910("SOL", now))
        assertFalse(MajorTape8910.fresh8910(now).containsKey("SOL"))
    }

    @Test fun candle_parser_requires_an_observed_ordered_close_time() {
        val missingClose = "[[3600000,\"100\",\"101\",\"99\",\"100.5\",\"12\",0,\"0\",5,\"7\"]]"
        assertTrue(MajorTape8910.parseKlines8910(missingClose, now).isEmpty())
        val reverseClose = "[[3600000,\"100\",\"101\",\"99\",\"100.5\",\"12\",3599999,\"0\",5,\"7\"]]"
        assertTrue(MajorTape8910.parseKlines8910(reverseClose, now).isEmpty())
    }

    private fun bybit(rows: List<Pair<Long, Double>>) = "{\"result\":{\"list\":[" + rows.joinToString(",") {
        "{\"timestamp\":\"${it.first}\",\"openInterest\":\"${it.second}\"}"
    } + "]}}"
    private fun okx(rows: List<Pair<Long, Double>>) = "{\"data\":[" + rows.joinToString(",") {
        "[\"${it.first}\",\"${it.second}\"]"
    } + "]}"

    @Test fun four_hour_oi_uses_source_time_even_if_provider_rows_are_reordered() {
        val rows = listOf(now - 4 * hour to 100.0, now to 90.0, now - 2 * hour to 96.0,
            now - hour to 94.0, now - 3 * hour to 98.0)
        assertEquals(-10.0, MajorTape8910.bybitOi4h8910(bybit(rows))!!, 1e-9)
        assertEquals(-10.0, MajorTape8910.okxOi4h8910(okx(rows))!!, 1e-9)
    }

    @Test fun five_arbitrary_or_duplicate_rows_are_not_four_hours_of_oi() {
        val minuteRows = (0..4).map { now - it * 60_000L to 90.0 + it }
        assertNull(MajorTape8910.bybitOi4h8910(bybit(minuteRows)))
        assertNull(MajorTape8910.okxOi4h8910(okx(minuteRows)))
        val duplicate = listOf(now to 90.0, now to 91.0, now - hour to 95.0, now - 2 * hour to 96.0, now - 4 * hour to 100.0)
        assertNull(MajorTape8910.bybitOi4h8910(bybit(duplicate)))
        assertNull(MajorTape8910.okxOi4h8910(okx(duplicate)))
    }

    @Test fun unstamped_and_nonfinite_open_interest_remain_unknown() {
        assertNull(MajorTape8910.bybitOi4h8910("{\"result\":{\"list\":[{\"openInterest\":\"90\"},{\"openInterest\":\"95\"},{\"openInterest\":\"97\"},{\"openInterest\":\"99\"},{\"openInterest\":\"100\"}]}}"))
        val invalid = (0..4).map { now - it * hour to if (it == 4) Double.POSITIVE_INFINITY else 90.0 + it }
        assertNull(MajorTape8910.bybitOi4h8910(bybit(invalid)))
        assertNull(MajorTape8910.okxOi4h8910(okx(invalid)))
    }

    @Test fun an_old_oi_interval_stays_stale_after_a_fresh_download_while_funding_remains_separate() {
        val rows = (0..4).map { now - (30 + it) * hour to 90.0 + it }
        val observed = MajorTape8910.bybitOiSource9320(bybit(rows))!!
        assertEquals(now - 30 * hour, observed.observedAtMs)
        MajorTape8910.putDerivsForTest9320("SOL", 0.0001, observed, now)
        val read = MajorTape8910.derivs8910("SOL", now)!!
        assertEquals(0.0001, read.first!!, 0.0)
        assertNull(read.second)
    }

    @Test fun current_hourly_oi_preserves_its_actual_source_clock_through_the_cache() {
        val latest = now - hour / 2
        val rows = (0..4).map { latest - it * hour to 90.0 + it }
        val bybit = MajorTape8910.bybitOiSource9320(bybit(rows))!!
        val okx = MajorTape8910.okxOiSource9320(okx(rows.reversed()))!!
        assertEquals(bybit, okx)
        MajorTape8910.putDerivsForTest9320("SOL", null, okx, now)
        assertEquals(okx.changePct, MajorTape8910.derivs8910("SOL", now)!!.second!!, 0.0)
    }

    @Test fun future_oi_source_or_expired_download_never_becomes_current() {
        MajorTape8910.putDerivsForTest9320("SOL", null, MajorTape8910.ObservedOi9320(-10.0, now + 1L), now)
        assertNull(MajorTape8910.derivs8910("SOL", now)!!.second)
        MajorTape8910.putDerivsForTest9320("SOL", 0.0001, MajorTape8910.ObservedOi9320(-10.0, now), now - 2 * MajorTape8910.DERIV_TTL_MS_8910)
        assertNull(MajorTape8910.derivs8910("SOL", now))
    }
}
