package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import org.junit.Assert.*
import org.junit.Test

class Aate7476ToolkitUnchangedReuseTest {
    @Test fun unchanged_sheet_has_longer_reuse_window() {
        assertTrue(ToolkitSignalSheet.reusableDuringRefresh8491(2_500L))
        assertFalse(ToolkitSignalSheet.reusableDuringRefresh8491(2_501L))
        assertTrue(ToolkitSignalSheet.withinUnchangedAdvisoryWindow7476(2_501L))
        assertTrue(ToolkitSignalSheet.withinUnchangedAdvisoryWindow7476(15_000L))
        assertFalse(ToolkitSignalSheet.withinUnchangedAdvisoryWindow7476(15_001L))
        assertFalse(ToolkitSignalSheet.withinUnchangedAdvisoryWindow7476(-1L))
    }

    @Test fun timestamp_only_updates_do_not_invalidate_but_price_move_does() {
        val token = TokenState("reuse-${System.nanoTime()}")
        token.lastPrice = 0.0001
        fun fingerprint() = ToolkitSignalSheet.marketFingerprint(token)

        val initial = fingerprint()
        token.lastPriceUpdate += 10_000L
        assertEquals(initial, fingerprint())
        token.lastPrice = 0.00011
        val moved = fingerprint()
        assertNotEquals(initial, moved)

        token.lastLiquidityUsd = 75_000.0
        val liquidity = fingerprint()
        assertNotEquals(moved, liquidity)
        token.lastV3Score = 64
        val scored = fingerprint()
        assertNotEquals(liquidity, scored)
        token.history.addLast(Candle(1L, token.lastPrice, 40_000.0, 120.0, 300.0))
        assertNotEquals(scored, fingerprint())
    }
}
