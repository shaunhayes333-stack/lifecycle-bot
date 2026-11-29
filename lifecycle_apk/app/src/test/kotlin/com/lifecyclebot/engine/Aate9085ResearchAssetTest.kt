package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchAsset9085
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class Aate9085ResearchAssetTest {
    @Test fun legacyPrefixesAreResolvedOnlyFromTheSameDecision() {
        val id = "bsc|0x" + "a".repeat(40)
        val proof = JSONObject().put("assetId", id).put("t", 1L).put("atMs", 1L).put("lane", "CORE").put("v", 1)
        val row = JSONObject().put("mint", id.take(44)).put("t", 1L).put("lane", "CORE")
        assertEquals("", ResearchAsset9085.identity(row))
        row.put("precursor9049", proof)
        assertEquals(id, ResearchAsset9085.identity(row))
        proof.put("atMs", 2L)
        assertEquals("", ResearchAsset9085.identity(row))
        row.put("mint", id)
        assertEquals(id, ResearchAsset9085.identity(row))
    }

    @Test fun poolPricesRequireTheRequestedChainBaseAndDepthInTheSameRow() {
        val sample = org.json.JSONArray()
        fun pool(chain: String, token: String, depth: Double, px: Double) {
            sample.put(JSONObject().put("chainId", chain).put("pairAddress", "pool")
                .put("baseToken", JSONObject().put("address", token))
                .put("priceUsd", px).put("liquidity", JSONObject().put("usd", depth)))
        }
        pool("elysium", "a", 110.0, 2.0)
        pool("elysium", "a", 120.0, 3.0)
        pool("base", "a", 1300.0, 9.0)
        pool("elysium", "b", 1.0, 5.0)
        pool("elysium", "x", 500.0, 6.0)
        assertEquals(mapOf("a" to 3.0), ResearchAsset9085.poolMarks(sample.toString(), "elysium", setOf("a", "b"), 100.0))
    }
}
