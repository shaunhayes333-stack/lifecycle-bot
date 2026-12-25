package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.SellRouteEndpoint8144
import com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144
import com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Venue8144
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9730 — a sale the chain refuses is not waited for, and a route that keeps expiring does not go first. */
class Aate9730SellRouteTest {
    private fun sells(r: Route8144, vararg landed: Int) = landed.map { r to (it == 1) }

    @Test fun `the route that landed one of eight goes behind the ones that land`() {
        // 5.0.9728, 25 Dec: PUMPPORTAL 1/8, JUPITER 22/22, sold hours apart
        val rec = sells(Route8144.PUMPPORTAL, 0, 0, 0, 1, 0, 0, 0, 0) + List(22) { Route8144.JUPITER to true }
        val d = SellRouteEndpoint8144.demoted8529(SellRouteEndpoint8144.tally9730(rec))
        assertEquals(setOf(Route8144.PUMPPORTAL), d)
        val order = SellRouteEndpoint8144.reorder8529(SellRouteEndpoint8144.routeOrder8144(Venue8144.PUMP_CURVE), d)
        assertEquals(Route8144.JUPITER, order.first())
        assertEquals(Route8144.PUMPPORTAL, order.last())   // still there as the rescue
    }

    @Test fun `a route is judged on its newest sells, so one that recovers goes first again`() {
        val recovered = sells(Route8144.PUMPPORTAL, 1, 1, 1, 1, 1, 0, 0, 0) + sells(Route8144.PUMPPORTAL, *IntArray(20))
        assertEquals(5 to 8, SellRouteEndpoint8144.tally9730(recovered)[Route8144.PUMPPORTAL])
        assertTrue(SellRouteEndpoint8144.demoted8529(SellRouteEndpoint8144.tally9730(recovered)).isEmpty())
        // two misses are not a record
        assertTrue(SellRouteEndpoint8144.demoted8529(SellRouteEndpoint8144.tally9730(sells(Route8144.PUMPPORTAL, 0, 0))).isEmpty())
        assertTrue("sells are hours apart, not minutes", SellRouteEndpoint8144.DEMOTE_WINDOW_MS_8529 >= 24L * 3_600_000L)
    }

    @Test fun `a refused build is skipped and a silent simulator refuses nothing`() {
        assertFalse(SellRouteEndpoint8144.buildRefused9730(null))
        assertFalse(SellRouteEndpoint8144.buildRefused9730(CostMeter8151.SIM_TIMED_OUT_9421))
        assertFalse(SellRouteEndpoint8144.buildRefused9730("Simulate failed: \"BlockhashNotFound\""))
        assertTrue(SellRouteEndpoint8144.buildRefused9730("RPC error: base64 encoded solana_transaction too large: 1780 bytes"))
        assertTrue(SellRouteEndpoint8144.buildRefused9730("Simulate failed: {\"InstructionError\":[3,{\"Custom\":6003}]}"))
    }

    @Test fun `PumpPortal's own build is simulated before it is signed`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val body = src.substringAfter("private fun tryPumpPortalSell(").substringBefore("Intent(ts.mint, \"SELL\", tokenUnits ?: 0L, route = \"PUMPPORTAL\")")
        assertTrue(body.contains("else if (portalBuildRefused9730(ts.mint, sellTx8308, wallet, sellTradeKey, traderTag, labelTag)) return null"))
    }
}
