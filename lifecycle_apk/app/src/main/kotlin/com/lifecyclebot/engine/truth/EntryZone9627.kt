package com.lifecyclebot.engine.truth

/**
 * V5.0.9627 §THE_COIN_IS_INSIDE_ITS_LANE_ZONE — owner, 18 Dec 2026: "we buy tokens at 700k market cap trying to moonshot. thats
 * dumb. pumpfun new launches need to clear around the 10k range market cap before they are safer to buy." The last live check
 * before any buy reads the coin's own trusted market cap against its lane's own zone (LaneCheatSheet8323, MOONSHOT up to $500k)
 * and a $10k floor for every pump.fun mint. No pick, pocket, mandate or answered prior steps past it; an unread cap refuses.
 */
object EntryZone9627 {
    const val PUMP_LAUNCH_MIN_MCAP_USD_9627 = 10_000.0

    /** Pure: the refusal for a live buy of [mint] in [lane] at [mcapUsd], or null when the coin is inside its zone. */
    fun refusal9627(mint: String, lane: String, mcapUsd: Double?, laneMinUsd: Double, laneMaxUsd: Double): String? {
        val cap = mcapUsd ?: return "ENTRY_ZONE_MCAP_UNREAD_9627"
        if (!cap.isFinite() || cap <= 0.0) return "ENTRY_ZONE_MCAP_UNREAD_9627"
        if (mint.endsWith("pump") && cap < PUMP_LAUNCH_MIN_MCAP_USD_9627) return "ENTRY_ZONE_PUMP_LAUNCH_BELOW_10K_9627"
        if (laneMinUsd.isFinite() && laneMinUsd > 0.0 && cap < laneMinUsd) return "ENTRY_ZONE_BELOW_LANE_MIN_9627:$lane"
        if (laneMaxUsd.isFinite() && laneMaxUsd > 0.0 && cap > laneMaxUsd) return "ENTRY_ZONE_ABOVE_LANE_MAX_9627:$lane"
        return null
    }

    /** The coin's trusted market cap and its lane's zone, read from held fields only. */
    fun refusalFor9627(ts: com.lifecyclebot.data.TokenState, lane: String): String? {
        val sheet = com.lifecyclebot.engine.cortex.LaneCheatSheet8323
        val l = lane.trim().uppercase()
        val cap = try {
            com.lifecyclebot.engine.MarketDataIntegrity6492.trustedMarketCapUsd(ts.lastMcap, ts.symbol, "ENTRY_ZONE_9627", ts.lastLiquidityUsd)
        } catch (_: Throwable) { null }
        return refusal9627(ts.mint, l, cap, try { sheet.mcapMin8323(l) } catch (_: Throwable) { 0.0 },
            try { sheet.mcapMax8323(l) } catch (_: Throwable) { Double.MAX_VALUE })
    }
}
