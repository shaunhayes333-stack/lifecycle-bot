package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9910 (R936) — owner 31 Dec: "1 is ok if the token supports it". At its own high a coin whose own signed wallets
 * carry it (net SOL in its last minute at least 10 % of its own cap in SOL, three or more buying wallets) is bought in place
 * of waiting for a 10 % pullback. mimbo (pAbky8, 5.0.9902): 20 buys, 16.54 SOL bought against 0.10 at its first decision,
 * $3,924 cap (about 67 SOL at $58.67), then +740 %; it waited 118 times.
 */
class Aate9910TopSupportTest {
    private val cd = ChartDirection9607
    private val now = 1_000_000L

    @Test fun mimboIsCarriedByItsOwnBuyers() {
        val mcapSol = 3_924.0 / 58.67
        assertTrue(cd.topSupport9910(20, 15, 16.44, now - 2_000L, mcapSol, now))
        // at its high, unpulled, with buyers ahead: supported, nothing waits; unsupported, the top waits as before
        val atTop = ChartDirection9607.Wave9735(20, 16.54, 0.10, 1.0, 0.0)
        assertEquals(cd.TOP_REASON_9735, cd.waveWait9735(atTop, Double.NaN))
        assertNull(cd.waveWait9735(atTop.copy(supported9910 = true), Double.NaN))
    }

    @Test fun theSameShapeWithoutItsOwnSupportStillWaits() {
        val mcapSol = 3_924.0 / 58.67
        assertFalse("71yxWD as its test tape holds it: six small buys", cd.topSupport9910(6, 6, 3.4, now - 2_000L, mcapSol, now))
        assertFalse("one or two wallets pumping", cd.topSupport9910(20, 2, 16.44, now - 2_000L, mcapSol, now))
        assertFalse("no fresh wallet read", cd.topSupport9910(20, 15, 16.44, now - 61_000L, mcapSol, now))
        assertFalse("cap unread", cd.topSupport9910(20, 15, 16.44, now - 2_000L, Double.NaN, now))
        assertFalse("sellers ahead", cd.topSupport9910(20, 15, -1.0, now - 2_000L, mcapSol, now))
        // scaled to the coin's size: the same 16 SOL does not carry a $2,000,000 coin
        assertFalse(cd.topSupport9910(20, 15, 16.44, now - 2_000L, 2_000_000.0 / 58.67, now))
    }

    @Test fun thinBuyersAtTheTopStillWait() {
        // SPEED (R311): a supported flag does not lift a wave thin against the coin's own pace
        val thin = ChartDirection9607.Wave9735(4, 0.29, 0.0, 1.0, 0.0, false, 85.0, 0.5, 64_000L, 60_000L, supported9910 = true)
        assertEquals(cd.THIN_AT_TOP_REASON_9852, cd.waveWait9735(thin, 1.0))
    }

    @Test fun theSupportIsReadAtEveryLiveDoor() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        val own = src.substring(src.indexOf("internal fun ownBuyers9826("))
        assertTrue(own.contains("topSupport9910(own.buys, v.distinctBuyers60s, v.netSol60s, v.atMs, mcapSol, nowMs)"))
        assertTrue(src.contains("!w.supported9910 -> TOP_REASON_9735"))
    }
}
