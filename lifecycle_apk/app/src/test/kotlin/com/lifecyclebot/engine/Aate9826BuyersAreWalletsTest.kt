package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** V5.0.9827 (R284) — buyers arriving are distinct wallets. */
class Aate9826BuyersAreWalletsTest {
    private val now = 50_000_000L
    private val wave = ChartDirection9607.Wave9735(8, 4.0, 1.0, 0.9, 0.1)

    @Test fun oneWalletPumpingIsNoBuyers() {
        val capped = ChartDirection9607.walletCapped9826(wave, 1, now - 5_000L, now)
        assertEquals(1, capped.buys)
        assertEquals(ChartDirection9607.NO_BUYERS_REASON_9735, ChartDirection9607.demandWait(capped))
    }

    @Test fun manyWalletsOrNoSignedPrintLeavesTheWave() {
        assertEquals(wave, ChartDirection9607.walletCapped9826(wave, 9, now - 5_000L, now))
        assertNull(ChartDirection9607.demandWait(ChartDirection9607.walletCapped9826(wave, 3, now - 5_000L, now)))
        assertEquals("no signed print", wave, ChartDirection9607.walletCapped9826(wave, null, null, now))
        assertEquals("signed print older than a minute", wave, ChartDirection9607.walletCapped9826(wave, 1, now - 61_000L, now))
    }
}
