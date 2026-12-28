package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9839 (R296) — Jupiter's changelog for Dec 2026: from 21 Dec, /swap/v2/build and /order return Dynamic Swap steps by
 * default, with ammKey DynamicSwap1111…2 ("not a real account") and the real venues in candidateSwaps.
 */
class Aate9836DynamicSwapPoolsTest {
    private val mint = "2krFa5c4ReECLVi7dGc5Sahms9BNDtxarxAxoqxKpump"
    private val poolA = "J1UCYf4tqDqwu811ESDCb9sMRH6n8eifjjsCzZ8dkC2k"
    private val poolB = "7ZGKBF6cdaDfwmDwxB3UJcNMh2t4WYgZTtVDyiRmQeTA"

    private fun quote(hop: JSONObject) = SwapQuote(
        raw = JSONObject().put("inputMint", JupiterApi.SOL_MINT).put("outputMint", mint)
            .put("routePlan", JSONArray().put(JSONObject().put("swapInfo", hop))),
        outAmount = 1L, priceImpactPct = 0.1, inputMint = JupiterApi.SOL_MINT, outputMint = mint)

    private fun hop(ammKey: String) = JSONObject().put("inputMint", JupiterApi.SOL_MINT).put("outputMint", mint).put("ammKey", ammKey)

    @Test fun aDynamicStepIsProvenOnEveryCandidatePool() {
        val h = hop(BuyRouteSafety8522.DYNAMIC_SWAP_MARKER_9836).put("label", "Dynamic Swap").put("candidateSwaps", JSONArray()
            .put(JSONObject().put("ammKey", poolA).put("label", "Pump.fun Amm"))
            .put(JSONObject().put("swapInfo", JSONObject().put("ammKey", poolB).put("label", "Meteora DLMM"))))
        val route = BuyRouteSafety8522.jupiter(quote(h))
        assertEquals(listOf(poolA, poolB), route.pools)
        assertEquals("", route.invalid)
        assertEquals(mapOf(poolA to "Pump.fun Amm", poolB to "Meteora DLMM"), RouteVenues9767.labels(quote(h)))
    }

    @Test fun aDynamicStepWithNoReadableCandidateIsNeverProvenOnThePlaceholder() {
        val route = BuyRouteSafety8522.jupiter(quote(hop(BuyRouteSafety8522.DYNAMIC_SWAP_MARKER_9836)))
        assertTrue(route.pools.isEmpty())
        assertEquals(BuyRouteSafety8522.DYNAMIC_SWAP_UNREAD_9836, route.invalid)
        assertTrue(RouteVenues9767.labels(quote(hop(BuyRouteSafety8522.DYNAMIC_SWAP_MARKER_9836))).isEmpty())
    }

    @Test fun aPlainStepIsItsOwnPool() {
        val route = BuyRouteSafety8522.jupiter(quote(hop(poolA).put("label", "Pump.fun Amm")))
        assertEquals(listOf(poolA), route.pools)
        assertEquals(mapOf(poolA to "Pump.fun Amm"), RouteVenues9767.labels(quote(hop(poolA).put("label", "Pump.fun Amm"))))
    }

    @Test fun theBuildCallOptsOutOfDynamicSwap() {
        val src = File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText()
        assertEquals("&dynamicSwap=false", JupiterApi.DYNAMIC_SWAP_OFF_9836)
        assertTrue(src.contains("\"&computeUnitPricePercentile=high\" + DYNAMIC_SWAP_OFF_9836 +"))
    }
}
