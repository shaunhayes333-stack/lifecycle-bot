package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerCoinBind9520
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 14 Dec 22:01 Brisbane (5.0.9511): PROJECT_SNIPER saw 54 coins, qualified 5 and sent none to the final buy check. Its buy
 * block ran 46 times and the pooled lane forecast said REFUSE 46 times while its own proof read ADVISORY with 0 graded calls.
 * These tests check the binding rule only. They do not claim any of those coins would have been bought or would have paid:
 * the report does not name the 46 mints.
 */
class Aate9520PerCoinBindTest {
    @Test
    fun an_unproven_forecast_no_is_advisory() {
        assertFalse(PerCoinBind9520.forecastBinds9520(refused = true, hardSafety = false, proven = false, degenerate = false))
    }

    @Test
    fun a_degenerate_forecast_no_is_advisory_even_when_proven() {
        assertFalse(PerCoinBind9520.forecastBinds9520(refused = true, hardSafety = false, proven = true, degenerate = true))
    }

    @Test
    fun a_proven_forecast_no_binds() {
        assertTrue(PerCoinBind9520.forecastBinds9520(refused = true, hardSafety = false, proven = true, degenerate = false))
    }

    @Test
    fun a_recorded_hard_safety_no_always_binds() {
        for (proven in listOf(false, true)) for (degenerate in listOf(false, true)) {
            assertTrue(PerCoinBind9520.forecastBinds9520(refused = true, hardSafety = true, proven = proven, degenerate = degenerate))
        }
    }

    @Test
    fun nothing_binds_without_a_no() {
        for (hard in listOf(false, true)) for (proven in listOf(false, true)) for (degenerate in listOf(false, true)) {
            assertFalse(PerCoinBind9520.forecastBinds9520(refused = false, hardSafety = hard, proven = proven, degenerate = degenerate))
        }
    }

    @Test
    fun each_coin_keeps_its_own_row_with_its_full_mint() {
        PerCoinBind9520.reset9520()
        val a = "EED2GBnyFrgrJWAdtNu3sFaJy8jwDmf2vXr7yuytpump"
        val b = "9RnudsMwFYA8odaxDT1rrKPXozi8c59W589A6DJmpump"
        PerCoinBind9520.note9520(a, "EED2GB", "PROJECT_SNIPER", 36, "EXPECTANCY_NOT_POSITIVE_7287", -12.0, false, 1_000L,
            PerCoinBind9520.Facts9526(0.0000412, 18_250.4, 41_200.0, "PoolAddr111", "PUMP_FUN"))
        PerCoinBind9520.note9520(b, "9Rnuds", "PROJECT_SNIPER", 41, "SERIAL_RUG_CREATOR", -100.0, true, 2_000L)
        PerCoinBind9520.note9520("", "blank", "PROJECT_SNIPER", 1, "-", 0.0, false, 3_000L)
        val rows = PerCoinBind9520.rows9520()
        assertEquals(2, rows.size)
        assertEquals(a, rows[0].mint)
        assertFalse(rows[0].bound)
        assertTrue(rows[1].bound)
        val line = PerCoinBind9520.line9520()
        assertTrue(line.contains("advisory=1 bound=1 rows=2/"))
        // V5.0.9526 — decision-census shape: full mint, decision time, verdict, door and the coin's own facts, key=value
        assertTrue(line, line.contains("mint=$a sym=EED2GB lane=PROJECT_SNIPER decisionMs=1000 verdict=WALKED_ON " +
            "door=SNIPER_FORECAST_REFUSE_9520 priceUsd=0.0000412 liqUsd=18250 mcapUsd=41200 pool=PoolAddr111 venue=PUMP_FUN " +
            "score=36 reason=EXPECTANCY_NOT_POSITIVE_7287 pooled=-12.0%"))
        assertTrue(line, line.contains("mint=$b sym=9Rnuds lane=PROJECT_SNIPER decisionMs=2000 verdict=REFUSE " +
            "door=SNIPER_FORECAST_REFUSE_9520 priceUsd=- liqUsd=- mcapUsd=- pool=- venue=- " +
            "score=41 reason=SERIAL_RUG_CREATOR pooled=-100.0%"))
        assertTrue(line.indexOf(b) < line.indexOf(a))   // newest first
        PerCoinBind9520.reset9520()
    }

    @Test
    fun the_row_book_is_bounded_and_drops_the_oldest() {
        PerCoinBind9520.reset9520()
        repeat(PerCoinBind9520.MAX_ROWS_9520 + 25) { i ->
            PerCoinBind9520.note9520("mint$i", "S$i", "PROJECT_SNIPER", i % 100, "EXPECTANCY_NOT_POSITIVE_7287", Double.NaN, false, i.toLong())
        }
        val rows = PerCoinBind9520.rows9520()
        assertEquals(PerCoinBind9520.MAX_ROWS_9520, rows.size)
        assertEquals("mint25", rows.first().mint)
        assertTrue(PerCoinBind9520.line9520().contains("pooled=-%"))
        PerCoinBind9520.reset9520()
    }
}
