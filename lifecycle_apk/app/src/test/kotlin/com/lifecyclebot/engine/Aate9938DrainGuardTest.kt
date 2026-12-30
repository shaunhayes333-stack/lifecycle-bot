package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.DrainGuard9938
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9938 (R508) — mimbo (chain tape, 30 Dec): one sale of about 90 SOL into its 103.6 SOL pool took the price down 97 %
 * in one transaction. Two early wallets each held a bag that could take over 70 % of that pool.
 */
class Aate9938DrainGuardTest {
    private val G = DrainGuard9938

    @Test fun mimbosEarlyBagsCouldEachTakeMostOfItsPool() {
        // the pool just before the drain (slot 487910425): 103.566 SOL, 145.9 M tokens
        val hx = G.share9938(388_120_000.0, 103.566, 145_899_354.0, 103.566)        // HXos9G: 59 SOL at +31 s
        val dev = G.share9938(367_500_000.0, 103.566, 145_899_354.0, 103.566)       // 8oi3cD: its first trade
        assertEquals(0.73, hx, 0.01); assertEquals(0.72, dev, 0.01)
        assertTrue(hx >= DrainGuard9938.DRAIN_SHARE_9938)
        // on its curve at +31 s (105.4 virtual SOL, 305.4 M virtual tokens, 75.4 real SOL) HXos9G's bag could take 78 %
        assertEquals(0.78, G.share9938(388_120_000.0, 105.419, 305_353_890.0, 75.419), 0.01)
        assertEquals(0.73, G.largest9938(listOf(1_000.0, 367_500_000.0, 388_120_000.0), 103.566, 145_899_354.0, 103.566), 0.01)
    }

    @Test fun aBagIsItsOwnBuysLessItsOwnSells() {
        assertEquals(15.0, G.after9938(10.0, 5.0, true), 0.0)
        assertEquals(0.0, G.after9938(10.0, 50.0, false), 0.0)
        assertEquals(10.0, G.after9938(10.0, Double.NaN, true), 0.0)
        assertEquals(0.0, G.share9938(0.0, 100.0, 100.0, 100.0), 0.0)
    }

    @Test fun theLockBanksTheDrainShareAndTheGunsFirstSaleSellsAll() {
        assertEquals(0.73, CoinExit9452.drainPart9938(0.3, 0.73), 1e-9)
        assertEquals(0.9, CoinExit9452.drainPart9938(0.3, 0.99), 1e-9)
        assertEquals(0.5, CoinExit9452.drainPart9938(0.5, 0.2), 1e-9)
        val t = CoinExit9452.decideDoctrine9915(16.8, 18.8, 15.0, false, 13.0, 4.5, 0.73)!!
        assertEquals(0.73, t.second, 1e-9)
        val src = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()
        assertTrue(src.contains("val why = drain9938?.let { \"\${PREFIX_9452}\${KIND_STOP_9452}_LIQ_DRAIN_9938_\${it.first}\" to it.second }"))
        // a drain sale is not a price stop the venue may refute, and it is a structural emergency no hold suppresses
        assertTrue(!StopMarkConfirm8418.priceLossStop8489("COINEXIT_9452_HARD_STOP_LIQ_DRAIN_9938_HXos9G_73PCT"))
        assertEquals(ExitTruthArbiter8144.Rank8144.EMERGENCY_UNSELLABLE,
            ExitTruthArbiter8144.rankOf8144("COINEXIT_9452_HARD_STOP_LIQ_DRAIN_9938_HXos9G_73PCT"))
        val tape = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradeTape8100.kt").readText()
        assertTrue(tape.contains("if (!backfill9515) DrainGuard9938.onPrint9938(mint, eventMs, isBuy, tokenQty, wallet)"))
    }
}
