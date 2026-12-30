package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.DrainGuard9938
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9939 (R509, amends R508) — the exit follows what the drain signals: a whale's small trim sells a part, a large or
 * repeated dump or a liquidity pull sells everything. mimbo's drain transaction halved its pool's product of SOL and tokens.
 */
class Aate9939DrainSignalTest {
    private val G = DrainGuard9938

    @Test fun aTrimSellsAPartADumpSellsAll() {
        assertEquals(0.1, G.exitShare9939(0.05, 0.05, 0.03), 1e-9)      // a 5 % trim taking 3 % of the pool
        assertEquals(0.4, G.exitShare9939(0.2, 0.2, 0.1), 1e-9)
        assertEquals(1.0, G.exitShare9939(0.1, 0.55, 0.05), 1e-9)       // repeated: past half its bag in all
        assertEquals(1.0, G.exitShare9939(0.3, 0.3, 0.3), 1e-9)         // one sale took 30 % of the venue's SOL
    }

    @Test fun mimbosDrainWasALiquidityPull() {
        // its pool just before (103.566 SOL x 145.9 M) and just after (13.464 SOL x 574.6 M) the drain transaction
        val removed = G.lpRemoved9939(103.566 * 145_899_354.0, 13.464 * 574_619_036.0)
        assertEquals(0.28, removed, 0.01)
        assertEquals(1.0, G.lpExitShare9939(removed), 0.0)
        // a sale or a buy never lowers the product; a small pull sells a part; noise under 2 % sells nothing
        assertEquals(0.0, G.lpRemoved9939(100.0, 101.0), 0.0)
        assertEquals(0.2, G.lpExitShare9939(0.1), 1e-9)
        assertEquals(0.0, G.lpExitShare9939(0.01), 0.0)
    }

    @Test fun theExitSellsTheSignalledShareAndClearsItOnceSent() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()
        assertTrue(src.contains("DrainGuard9938.check9939(ts.mint, pos.entryTime, nowMs)"))
        assertTrue(src.contains("try { sell(ts, frac, reason); drain9938?.let { com.lifecyclebot.engine.truth.DrainGuard9938.sent9939(ts.mint, pos.entryTime, it) } }"))
    }
}
