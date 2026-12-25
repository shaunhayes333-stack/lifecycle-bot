package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.perps.CryptoAltTrader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9730QuietHourTest {
    private val now = 1_800_000_000_000L
    private fun market(volH1: Double, at: Long = now, h1: Int = 10, day: Int = 400) = Candle(ts = at, priceUsd = 0.01, marketCap = 100_000.0,
        volumeH1 = volH1, volume24h = volH1 * 10, buysH1 = h1, sellsH1 = h1, buys24h = day, sells24h = day)
    private fun bar(vol: Double, at: Long = now) = Candle(ts = at, priceUsd = 0.01, marketCap = 100_000.0, volumeH1 = vol, volume24h = 0.0, buysH1 = 1, sellsH1 = 0)

    @Test fun `an old coin whose hour was read under five thousand dollars is quiet`() {
        assertTrue(FlatChart8027.quietHourOf9730(market(588.0), 0.0, 200.0))
        assertTrue(FlatChart8027.quietHourOf9730(market(4_999.0), 10.0, 200.0))
        assertFalse(FlatChart8027.quietHourOf9730(market(5_000.0), 0.0, 200.0))
    }

    @Test fun `a coin with no trade before this hour and an unread hour are never quiet`() {
        assertFalse(FlatChart8027.quietHourOf9730(market(10.0, h1 = 10, day = 10), 0.0, 200.0))
        assertFalse(FlatChart8027.quietHourOf9730(null, 0.0, 200.0))
        assertFalse(FlatChart8027.quietHourOf9730(market(0.0), 0.0, 200.0))
    }

    @Test fun `a coin waking up on its own tape is not quiet and unpriced trades are unread`() {
        assertFalse(FlatChart8027.quietHourOf9730(market(100.0), 25.0, 200.0))
        assertFalse(FlatChart8027.quietHourOf9730(market(100.0), 1.0, 0.0))
        assertFalse(FlatChart8027.quietHourOf9730(market(100.0), Double.NaN, 200.0))
    }

    @Test fun `one bar of the coin's own trades is not read as an hour`() {
        assertFalse(FlatChart8027.isHourRow9730(bar(40.0), now))
        assertFalse(FlatChart8027.isHourRow9730(market(40.0, at = now - 16 * 60_000L), now))
        assertFalse(FlatChart8027.isHourRow9730(market(40.0).copy(synthetic = true), now))
        assertTrue(FlatChart8027.isHourRow9730(market(40.0), now))
    }

    @Test fun `counted trades with no volume are unread and a true zero hour is zero`() {
        assertNull(FlatChart8027.hourUsd9730(null))
        assertNull(FlatChart8027.hourUsd9730(market(0.0)))
        assertNull(FlatChart8027.hourUsd9730(market(Double.NaN)))
        assertEquals(0.0, FlatChart8027.hourUsd9730(market(0.0, h1 = 0))!!, 0.0)
    }

    private fun coin(mint: String, vararg rows: Candle) = TokenState(mint = mint).apply {
        lastPrice = 0.011; lastMcap = 100_000.0
        rows.forEach { history.addLast(it) }
    }

    @Test fun `the buy and the seal give one answer and a bar after the market row does not hide it`() {
        val t = System.currentTimeMillis()
        val quiet = coin("Quiet9730Mint", market(588.0, at = t - 60_000L), bar(9_000.0, at = t - 1_000L))
        assertEquals(FlatChart8027.QUIET_HOUR_9730, FlatChart8027.preSealRefusal8304(quiet, t))
        assertEquals(FlatChart8027.QUIET_HOUR_9730, FlatChart8027.refusal8027(quiet, t))
        assertNull(FlatChart8027.preSealRefusal8304(coin("Busy9730Mint", market(60_000.0, at = t - 60_000L)), t))
        assertNull(FlatChart8027.preSealRefusal8304(coin("Unread9730Mint", bar(12.0, at = t - 1_000L)), t))
    }

    @Test fun `crypto study waits only while its switch is off and memory is held`() {
        assertTrue(CryptoAltTrader.studyWaits9730(true) { true })
        assertFalse(CryptoAltTrader.studyWaits9730(true) { false })
        assertFalse(CryptoAltTrader.studyWaits9730(false) { error("a switched-on trader never asks") })
    }
}
