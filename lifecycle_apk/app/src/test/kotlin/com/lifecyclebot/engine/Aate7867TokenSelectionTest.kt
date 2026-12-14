package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FreshLaunchSelector7737
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate7867TokenSelectionTest {

    @Test fun creatorSeedBuyIsNotBuyerConcentration() {
        val w = File("src/main/kotlin/com/lifecyclebot/engine/WhaleDetector.kt").readText()
        assertTrue(w.contains("OperatorRegistry.getDevWallet(mint)"))
        val mint = "aate7867-creator-exclusion"
        val now = 1_000_000L
        WhaleDetector.clearToken(mint)
        try {
            WhaleDetector.recordLaunchOnly8190(mint, "creator", 50.0, true, now - 3_000L)
            var flow = WhaleDetector.launchFlow7401(mint, "creator", now)
            assertEquals(0, flow.distinctBuyers60s)
            assertEquals(0.0, flow.largestBuyerSharePct60s, 0.0)
            assertEquals(1, flow.devBuyTx60s)
            WhaleDetector.recordLaunchOnly8190(mint, " ", 10.0, true, now - 2_000L)
            WhaleDetector.recordLaunchOnly8190(mint, "alice", 1.0, true, now - 1_000L)
            flow = WhaleDetector.launchFlow7401(mint, "creator", now)
            assertEquals(1, flow.distinctBuyers60s)
            assertEquals(100.0, flow.largestBuyerSharePct60s, 0.0)
            assertEquals(61.0, flow.buySol60s, 0.0)
        } finally { WhaleDetector.clearToken(mint) }
        // With the creator excluded, a launch whose only buyer is the creator has no crowd: CONC_NA.
        assertEquals("CONC_NA", FreshLaunchSelector7737.concentrationBucket(0.0, 0))
        assertEquals("cells_7867", FreshLaunchSelector7737.CELLS_KEY_7867)
    }

    @Test fun lpLockIsJudgedOnTheDeepestMarket() {
        fun market(type: String, base: Double, quote: Double, locked: Double) = JSONObject()
            .put("marketType", type)
            .put("lp", JSONObject().put("baseUSD", base).put("quoteUSD", quote).put("lpLockedPct", locked))
        val arr = JSONArray()
            .put(market("side", 50.0, 50.0, 0.0))
            .put(market("pump_fun_amm", 40_000.0, 40_000.0, 100.0))
        assertEquals("pump_fun_amm", primaryMarket7867(arr)?.optString("marketType"))
        val noDepth = JSONArray().put(JSONObject().put("marketType", "first")).put(JSONObject().put("marketType", "second"))
        assertEquals("first", primaryMarket7867(noDepth)?.optString("marketType"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/TokenSafetyChecker.kt").readText()
        assertFalse(src.contains("val market = markets.optJSONObject(0)"))
    }

    @Test fun heliusResubscribesHeldThenNewestFirst() {
        val order = com.lifecyclebot.network.resubscribeOrder7867(listOf("old", "held", "mid", "new"), setOf("held"))
        assertEquals(listOf("held", "new", "mid", "old"), order)
    }

    @Test fun relativeStrengthLeaderNeedsLiveTape() {
        val sweep = File("src/main/kotlin/com/lifecyclebot/engine/market/MarketSweep7297.kt").readText()
        assertTrue(sweep.contains("relative >= 8.0 && r.priceChangeH1Pct > 0.0 && price5 > 0.0 && bp > 50.0 -> \"RELATIVE_STRENGTH_LEADER\""))
    }
}
