package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OneWalletDrop9948
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9948 (R941) — owner, 31 Dec: "2" (wait on any coin: no buy while one wallet's sale could drop the price 75 % or more).
 * Every figure below is the coin's own chain trades (chain_tapes, 30-31 Dec); curves on pump.fun's 30 SOL x 1.073e9 virtual.
 */
class Aate9948OneWalletDropTest {
    private val k = 30.0 * 1_073_000_000.0
    private fun curve(bag: Double, vSol: Double) = OneWalletDrop9948.drop9948(bag, vSol, k / vSol, vSol - 30.0)

    @Test fun mimboWaits() {
        // pool before the 90 SOL sale at 19 min: 103.57 SOL, 145.9 M tokens; HXos9G held 388 M (the fall was 97 %)
        assertEquals(0.925, OneWalletDrop9948.drop9948(388e6, 103.57, 145.9e6, 103.57), 0.005)
        // on its curve at 45 s, after HXos9G's 59 SOL buy
        assertEquals(0.807, curve(388e6, 105.9), 0.005)
        assertEquals(OneWalletDrop9948.REASON_9948, OneWalletDrop9948.wait9948(curve(388e6, 105.9)))
    }

    @Test fun dripnodeIsAtTheBar() {
        // 9NLkzN's 433.7 M tokens from the create slot: 73 % at the first second's close, 75 % from 5 s once others bought
        assertEquals(0.734, curve(433.741785e6, 69.6), 0.005)
        assertNull(OneWalletDrop9948.wait9948(curve(433.741785e6, 69.6)))
        assertEquals(OneWalletDrop9948.REASON_9948, OneWalletDrop9948.wait9948(curve(433.741785e6, 75.2)))
    }

    @Test fun fpc2ngIsBought() {
        // 8PBgYb's 438 M tokens at 15 s on a 54.5 SOL curve: a 67 % fall, under the bar (FpC2Ng ran +1158 %)
        assertEquals(0.670, curve(438e6, 54.5), 0.005)
        assertNull(OneWalletDrop9948.wait9948(curve(438e6, 54.5)))
    }

    @Test fun aCurveCanOnlyFallToItsStart() {
        // a curve pays out only its real SOL: the price can fall at most to the launch price
        val d = curve(5e9, 40.0)
        assertEquals(1.0 - (40.0 / 30.0).let { 1.0 / (it * it) }, d, 1e-9)
    }

    @Test fun unreadIsNoFall() {
        assertEquals(0.0, OneWalletDrop9948.drop9948(Double.NaN, 50.0, 6e8, 20.0), 0.0)
        assertEquals(0.0, OneWalletDrop9948.drop9948(1e8, 0.0, 6e8, 20.0), 0.0)
        assertNull(OneWalletDrop9948.wait9948(Double.NaN))
    }

    @Test fun wiring() {
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(adm.contains("c.oneWallet9948?.let { trace += \"oneWallet9948\"; return done(Terminal8136.REFUSE, it, true, c.selectedSetup) }"))
        assertTrue(adm.contains("oneWallet9948 = try { OneWalletDrop9948.waitFor9948(ts, nowMs) } catch (_: Throwable) { null },"))
        val sign = File("src/main/kotlin/com/lifecyclebot/engine/BuyRouteSafety8522.kt").readText()
        assertTrue(sign.contains("com.lifecyclebot.engine.truth.OneWalletDrop9948.waitFor9948(ts, System.currentTimeMillis())"))
    }
}
