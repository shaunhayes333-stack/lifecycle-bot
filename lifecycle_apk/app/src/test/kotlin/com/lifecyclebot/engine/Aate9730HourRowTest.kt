package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.perps.CryptoAltTrader
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aate9730HourRowTest {
    private val now = 1_800_000_000_000L
    private fun market(volH1: Double, at: Long = now, h1: Int = 10, day: Int = 400) = Candle(ts = at, priceUsd = 0.01, marketCap = 100_000.0,
        volumeH1 = volH1, volume24h = volH1 * 10, buysH1 = h1, sellsH1 = h1, buys24h = day, sells24h = day)
    private fun bar(vol: Double, at: Long = now) = Candle(ts = at, priceUsd = 0.01, marketCap = 100_000.0, volumeH1 = vol, volume24h = 0.0, buysH1 = 1, sellsH1 = 0)

    @Test fun `one bar of the coin's own trades is not read as an hour`() {
        assertFalse(FlatChart8027.isHourRow9730(bar(40.0), now))
        assertFalse(FlatChart8027.isHourRow9730(market(40.0, at = now - 16 * 60_000L), now))
        assertFalse(FlatChart8027.isHourRow9730(market(40.0).copy(synthetic = true), now))
        assertTrue(FlatChart8027.isHourRow9730(market(40.0), now))
    }

    @Test fun `crypto study waits only while its switch is off and memory is held`() {
        assertTrue(CryptoAltTrader.studyWaits9730(true) { true })
        assertFalse(CryptoAltTrader.studyWaits9730(true) { false })
        assertFalse(CryptoAltTrader.studyWaits9730(false) { error("a switched-on trader never asks") })
    }
}
