package com.lifecyclebot.engine

import com.lifecyclebot.network.DexHostBudget8287
import com.lifecyclebot.network.DexHostBudget8287.Prio8287
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9828 — each DexScreener list endpoint (60 a minute of its own in DexScreener's reference) draws on its own budget,
 * so the pair lookups no longer starve the trend, ad, profile and Dex Paid reads, and a socket handshake is never charged.
 */
class Aate9828DexListBudgetTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theListEndpointsAreToldFromThePairReads() {
        assertEquals("metas", DexHostBudget8287.listEndpoint9828("/metas/trending/v1"))
        assertEquals("metas", DexHostBudget8287.listEndpoint9828("/metas/meta/v1/cat"))
        assertEquals("ads", DexHostBudget8287.listEndpoint9828("/ads/latest/v1"))
        assertEquals("token-profiles", DexHostBudget8287.listEndpoint9828("/token-profiles/recent-updates/v1"))
        assertEquals("orders", DexHostBudget8287.listEndpoint9828("/orders/v1/solana/MintXYZ"))
        assertEquals("token-boosts", DexHostBudget8287.listEndpoint9828("/token-boosts/latest/v1"))
        assertNull("a pair read", DexHostBudget8287.listEndpoint9828("/latest/dex/pairs/solana/Pool1"))
        assertNull("a token read", DexHostBudget8287.listEndpoint9828("/tokens/v1/solana/Mint1"))
        assertNull("a search", DexHostBudget8287.listEndpoint9828("/latest/dex/search"))
        assertNull(DexHostBudget8287.listEndpoint9828("/token-pairs/v1/solana/Mint1"))
    }

    @Test fun aListEndpointIsServedWhileThePairBucketIsEmpty() {
        val t0 = 9_827_000_000L
        // the pair reads spend the host bucket to nothing
        while (DexHostBudget8287.take8287(t0, Prio8287.NEAR) == 0L) {}
        assertEquals(-1L, DexHostBudget8287.take8287(t0, Prio8287.BULK))
        // the list endpoint has its own burst, and a bulk caller waits its turn there instead of being refused
        repeat(DexHostBudget8287.LIST_BURST_9828.toInt()) { assertEquals(0L, DexHostBudget8287.takeList9828("community-takeovers", t0, Prio8287.BULK)) }
        val w = DexHostBudget8287.takeList9828("community-takeovers", t0, Prio8287.BULK)
        assertTrue("waits about one refill: $w", w in 1L..DexHostBudget8287.PRIORITY_WAIT_MS_8287)
        assertTrue(DexHostBudget8287.LIST_PER_MIN_9828 < 60)   // DexScreener: 60 a minute per list endpoint
    }

    @Test fun theInterceptorRoutesListsAndNeverChargesASocket() {
        val s = src("network/DexHostBudget8287.kt")
        val ws = s.indexOf("if (HostCircuitInterceptor.wsUpgrade8191(req)) return chain.proceed(wire)")
        val take = s.indexOf("val wait = if (list9828 != null) DexHostBudget8287.takeList9828(list9828, System.currentTimeMillis(), prio)")
        assertTrue(ws in 0 until take)
        assertTrue(s.contains("if (list9828 != null) DexHostBudget8287.noteListLimited9828(list9828, System.currentTimeMillis(), rest)"))
    }
}
