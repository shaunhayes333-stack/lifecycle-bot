package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9905 (R933, R934) — the owner's 5.0.9902 live journal, 31 Dec 05:03 to 05:18 Brisbane, coin by coin.
 * R933: 20267 (H3GCCB) and Genie (APHDZa) were bought on a RED read with no trade of theirs heard (-4.9 %, -3.4 %), NEO
 * (8PJDG7) the same (-9.5 %). R934: PLAY (5UPrufCV) was bought through its own Meteora DAMM v2 pool.
 */
class Aate9905FallAndMeteoraTest {
    private val cd = ChartDirection9607

    @Test fun aFallWithItsTradesUnheardWaitsForItsBuyers() {
        // no trade heard: no reclaim can be shown, so the fall holds at the admission note and at signing
        assertEquals(cd.RED_REASON_9607, cd.executionWait9884(cd.RED_REASON_9607, 0.88, observed = false, reclaim = cd.reclaims9816(cd.noTape9891)))
        assertEquals(cd.RED_REASON_9607, cd.executionWait9884(cd.RED_REASON_9607, 0.85, observed = false, reclaim = false))
        // a fall its own buyers reclaim is bought, heard or not (613w3AVZ kind)
        val reclaiming = ChartDirection9607.Wave9735(5, 2.0, 0.5, Double.NaN, Double.NaN)
        assertTrue(cd.reclaims9816(reclaiming))
        assertNull(cd.executionWait9884(cd.RED_REASON_9607, 0.85, observed = true, reclaim = cd.reclaims9816(reclaiming)))
        // a rising coin whose trades were not heard still holds nothing (6oC6iD, 27 Dec)
        for (r in listOf(cd.NO_BUYERS_REASON_9735, cd.TOP_REASON_9735, cd.HIGH_REASON_9607))
            assertNull(r, cd.executionWait9884(r, 0.99, observed = false, reclaim = false))
    }

    @Test fun theAdmissionKeepsTheFallTheVerdictHolds() {
        // 6tnF34 (OBLIT, -11.3 % RED, a locked loser): the replay held it, the admission's filter dropped RED and it was signed
        assertEquals(cd.RED_REASON_9607, cd.executionChartWait9882(cd.executionWait9884(cd.RED_REASON_9607, 0.89, true, reclaim = false)))
        assertNull(cd.executionChartWait9882(cd.executionWait9884(cd.RED_REASON_9607, 0.89, true, reclaim = true)))
        assertNull("a raw colour string is not a held value", cd.executionChartWait9882("CHART_RED_60S_9607"))
    }

    @Test fun noMeteoraBuy() {
        val b = BuyRouteSafety8522
        // PLAY: Jupiter through its Meteora DAMM v2 pool, priced off that pool
        assertNotNull(b.meteora9905("JUPITER_metis", listOf("Meteora DAMM v2"), "CHAIN_STATE_READ_8986_MeteoraDAMMv2", "", false))
        assertNotNull(b.meteora9905("JUPITER_metis", emptyList(), "CHAIN_STATE_READ_8986_MeteoraDAMMv2", "", false))
        assertNotNull(b.meteora9905("RAYDIUM", emptyList(), "", "METEORA", false))
        assertNotNull(b.meteora9905("METEORA_DBC_LOCAL_9119", emptyList(), "", "", false))
        assertNotNull("a pump.fun coin routed through a Meteora pool", b.meteora9905("JUPITER_metis", listOf("Meteora DLMM"), "", "", true))
        // a pump.fun coin bought on its own venue is a pump.fun buy, wherever another pool of it is priced
        assertNull(b.meteora9905("PUMP_CURVE", emptyList(), "CHAIN_STATE_READ_8986_MeteoraDAMMv2", "METEORA", true))
        assertNull(b.meteora9905("JUPITER_metis", listOf("Raydium CPMM", "Pump.fun Amm"), "CHAIN_VAULT_READ_8963_PumpSwap", "PUMP_FUN", false))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/BuyRouteSafety8522.kt").readText()
        val door = src.indexOf("private fun requireRoute9767(")
        assertTrue("checked first, before signing", door >= 0 && src.indexOf("meteora9905(route.source", door) in door..(door + 600))
    }
}
