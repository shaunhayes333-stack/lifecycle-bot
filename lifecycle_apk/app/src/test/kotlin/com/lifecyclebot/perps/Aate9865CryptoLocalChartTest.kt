package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.TapeCandles9291
import org.junit.Assert.*
import org.junit.Test

class Aate9865CryptoLocalChartTest {
    private val pool = "11111111111111111111111111111111"
    private val mint = "So11111111111111111111111111111111111111112"
    private val quote = mint
    private val minute = 60_000L
    private val now = 1_800_000_000_000L
    private fun bar(at: Long, venue: String = pool, volume: Double = 1.0) =
        TapeCandles9291.Bar(at, venue, 1.0, 2.0, 0.5, 1.5, volume, volume * 100.0, 0.015, "signature")
    private val rows = (4 downTo 1).map { bar(now - it * minute) }

    @Test fun exactSolanaPoolAndQuoteOnly() {
        assertTrue(CryptoLaneDesk7391.localPoolEligible9865("solana|$mint", pool, quote))
        assertFalse(CryptoLaneDesk7391.localPoolEligible9865("ethereum|$mint", pool, quote))
        assertFalse(CryptoLaneDesk7391.localPoolEligible9865("solana|$mint", "", quote))
        assertFalse(CryptoLaneDesk7391.localPoolEligible9865("solana|$mint", pool, "USDC"))
    }

    @Test fun chartDoesNotInventMissingMinutesOrCountDifferentPools() {
        assertEquals(rows, CryptoLaneDesk7391.localBars9865(rows + bar(now), pool, now))
        assertTrue(CryptoLaneDesk7391.localBars9865(rows.drop(1), pool, now).isEmpty())
        assertTrue(CryptoLaneDesk7391.localBars9865(rows.mapIndexed { i, row ->
            if (i == 1) row.copy(venue = "other") else row }, pool, now).isEmpty())
        assertTrue(CryptoLaneDesk7391.localBars9865(rows.mapIndexed { i, row ->
            if (i == 1) row.copy(volumeSol = 0.0) else row }, pool, now).isEmpty())
        assertTrue(CryptoLaneDesk7391.localBars9865(rows, pool, now + 3 * minute).isEmpty())
        assertTrue(CryptoLaneDesk7391.localBars9865(rows, pool, now - 1L).isEmpty())
    }
}
