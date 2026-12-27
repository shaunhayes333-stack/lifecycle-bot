package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9767 — FORK (5aXKxK), 28 Dec, 5.0.9763: $22,080 main pool locked 100 %, buy ended over a $414 side pool. */
class Aate9767RouteVenueTest {
    private val now = 1_798_383_830_000L
    private val fork = "5aXKxK2JM4cezktAzzwu6oSL1BtivLyJa1byCSeFfork"
    private val main = "DTFyLxqJ6NXgKjP5JwmYgWy6LsJi9Fv3pP6bnJDGvduF"
    private val side = "CSewEXfxbhU4JrCg4eoQruqyDdrceYnEmVHgLjq8oWcM"

    @After fun tidy() = RouteVenues9767.resetForTest()

    private fun report(lock: Double = 100.0, depth: Double = 22_080.0) = SafetyReport(checkedAt = now - 12_000L,
        evaluatedForPaper8522 = false, mintAuthorityDisabled = true, freezeAuthorityDisabled = true,
        lpOwnership8522 = LiquidityOwnership8522.Evidence(fork, listOf(LiquidityOwnership8522.Pool(main, "raydium", lock, depth)), false, true))
    private fun route(pool: String = side, venue: String = "Meteora DLMM", router: String = "metis") = BuyRouteSafety8522.jupiter(SwapQuote(
        raw = JSONObject().put("routePlan", JSONArray().put(JSONObject().put("swapInfo", JSONObject()
            .put("inputMint", JupiterApi.SOL_MINT).put("outputMint", fork).put("ammKey", pool).put("label", venue)))),
        outAmount = 1_000L, priceImpactPct = 0.1, inputMint = JupiterApi.SOL_MINT, outputMint = fork, inAmount = 1L, router = router, receivedAtMs8521 = now))
    private fun refused(reason: String = "LP_UNREADABLE_FOR_POOL", pool: String = side) = BuyRouteSafety8522.Refused(reason,
        "pool=$pool program=dPro1D5wiqnGMH8vMDG23jh35btTHoWdyqXjqkqxe8n", LiquidityOwnership8522.Status.BLOCKED)

    @Test fun theBuyAsksOnceForARouteWithoutTheUnreadableVenue() {
        val r = RouteVenues9767.retry(fork, report(), route(), refused(), now)
        assertNotNull(r); assertEquals(LiquidityOwnership8522.Status.PENDING, r!!.status)
        assertEquals("&excludeDexes=Meteora+DLMM", RouteVenues9767.query(JupiterApi.SOL_MINT, fork, now + 1_000L))
        assertNull("the same venue again ends the buy", RouteVenues9767.retry(fork, report(), route(), refused(), now + 2_000L))
        assertNotNull("a pool under the exit floor is one venue too",
            RouteVenues9767.retry(fork, report(), route(venue = "Orca V2"), refused("BUY_ROUTE_LIQUIDITY_BELOW_EXIT_FLOOR_8522"), now + 3_000L))
    }

    @Test fun aSellAnotherCoinAndAnExpiredEntryAreQuotedAsBefore() {
        RouteVenues9767.retry(fork, report(), route(), refused(), now)
        assertEquals("", RouteVenues9767.query(fork, JupiterApi.SOL_MINT, now))
        assertEquals("", RouteVenues9767.query(JupiterApi.SOL_MINT, "AnotherCoin", now))
        assertEquals("", RouteVenues9767.query(JupiterApi.SOL_MINT, fork, now + 11 * 60_000L))
    }

    @Test fun everyOtherRefusalStands() {
        assertNull("no proven pool elsewhere", RouteVenues9767.retry(fork, report(lock = 5.0), route(), refused(), now))
        assertNull("the proven pool is too thin", RouteVenues9767.retry(fork, report(depth = 400.0), route(), refused(), now))
        assertNull("the main pool itself was refused", RouteVenues9767.retry(fork, report(), route(pool = main), refused(pool = main), now))
        for (hard in listOf("SAFETY_HARD_BLOCK", "BUY_FINAL_AUTHORITY_ACTIVE_8522", "PUMP_MAYHEM_REFUSED_9456", "LP_UNLOCKED"))
            assertNull(hard, RouteVenues9767.retry(fork, report(), route(), refused(hard), now))
        assertEquals("", RouteVenues9767.query(JupiterApi.SOL_MINT, fork, now))
    }

    @Test fun theSideRouteIsStillNeverSigned() {
        val v = BuyRouteSafety8522.assess(fork, report(), route(), false, "", false, now)
        assertFalse(v.status == LiquidityOwnership8522.Status.PROVEN)
        assertEquals(LiquidityOwnership8522.Status.PROVEN, BuyRouteSafety8522.assess(fork, report(), route(pool = main, venue = "Raydium"), false, "", false, now).status)
    }

    @Test fun everyBuyQuoteCarriesIt() {
        val j = File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText()
        assertEquals(4, j.split("RouteVenues9767.query(inputMint, outputMint)").size - 1)
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/BuyRouteSafety8522.kt").readText().contains("throw RouteVenues9767.retry("))
    }
}
