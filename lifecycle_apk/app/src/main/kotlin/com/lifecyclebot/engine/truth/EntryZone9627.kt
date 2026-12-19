package com.lifecyclebot.engine.truth

/**
 * V5.0.9627 §THE_COIN_IS_INSIDE_ITS_LANE_ZONE — owner, 18 Dec 2026: "we buy tokens at 700k market cap trying to moonshot. thats
 * dumb. pumpfun new launches need to clear around the 10k range market cap before they are safer to buy." The last live check
 * before any buy reads the coin's own trusted market cap against its lane's own zone (LaneCheatSheet8323, MOONSHOT up to $500k)
 * and a $10k floor for every pump.fun mint. No pick, pocket, mandate or answered prior steps past it; an unread cap refuses.
 */
object EntryZone9627 {
    private const val PUMP_LAUNCH_MIN_MCAP_USD_9627 = 10_000.0

    /** Pure: the refusal for a live buy of [mint] in [lane] at [mcapUsd], or null when the coin is inside its zone. */
    fun refusal9627(mint: String, lane: String, mcapUsd: Double?, laneMinUsd: Double, laneMaxUsd: Double): String? {
        val cap = mcapUsd ?: return "ENTRY_ZONE_MCAP_UNREAD_9627"
        if (!cap.isFinite() || cap <= 0.0) return "ENTRY_ZONE_MCAP_UNREAD_9627"
        if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && cap < PUMP_LAUNCH_MIN_MCAP_USD_9627) return "ENTRY_ZONE_PUMP_LAUNCH_BELOW_10K_9627"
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

    // ── V5.0.9628 §THE_FIRST_CHECK_ANSWERS_FOR_EVERY_LANE ────────────────────────────────────────────────────────────────
    // Owner, 18 Dec 2026: "the first check should clear any subsequent checks for the same data type." A pump.fun coin under
    // $10k is outside every lane's live zone, so it is answered once, before any lane runs (5.0.9624: one coin read by up to
    // eight lanes x five setups, each refusing it on the same cap). When its cap later crosses $10k the coin is woken at once.

    const val WAKE_ORIGIN_9628 = "ZONE_CROSS_10K_9628"
    private const val MAX_WAITING_9628 = 4_000
    private val waiting9628 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val doorRefused9628 = java.util.concurrent.atomic.AtomicLong(0)
    private val woken9628 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure: the coin-level refusal before lanes, or null. An unread cap is not answered here (the buy door refuses it). */
    fun coinDoor9628(mint: String, mcapUsd: Double?, belowUsd: Double = PUMP_LAUNCH_MIN_MCAP_USD_9627): String? {
        val cap = mcapUsd?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        return if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && cap < minOf(belowUsd, PUMP_LAUNCH_MIN_MCAP_USD_9627)) "ENTRY_ZONE_PUMP_LAUNCH_BELOW_10K_9627" else null
    }

    /** Under this cap the door answers before the safety read; from here to $10k the safety read warms so the cross buys fast. */
    const val WARM_FROM_MCAP_USD_9628 = 7_000.0

    /** The coin door for [ts]; a refused coin waits for its cap to cross the floor. */
    fun refuseBeforeLanes9628(ts: com.lifecyclebot.data.TokenState, belowUsd: Double = PUMP_LAUNCH_MIN_MCAP_USD_9627,
                              nowMs: Long = System.currentTimeMillis()): String? {
        val cap = try {
            com.lifecyclebot.engine.MarketDataIntegrity6492.trustedMarketCapUsd(ts.lastMcap, ts.symbol, "ENTRY_ZONE_9628", ts.lastLiquidityUsd)
        } catch (_: Throwable) { null }
        val why = coinDoor9628(ts.mint, cap, belowUsd) ?: return null
        if (waiting9628.size >= MAX_WAITING_9628 && !waiting9628.containsKey(ts.mint)) waiting9628.keys.firstOrNull()?.let { waiting9628.remove(it) }
        waiting9628[ts.mint] = nowMs
        doorRefused9628.incrementAndGet()
        return why
    }

    /** Pure: a waiting coin's new cap has crossed the pump.fun floor. */
    fun crosses9628(waiting: Boolean, capUsd: Double): Boolean =
        waiting && capUsd.isFinite() && capUsd >= PUMP_LAUNCH_MIN_MCAP_USD_9627

    /** A fresh cap write for [mint]: true once, when a coin the door refused crosses the floor (the caller wakes its lanes). */
    fun onCap9628(mint: String, capUsd: Double): Boolean {
        if (!crosses9628(waiting9628.containsKey(mint), capUsd)) return false
        if (waiting9628.remove(mint) == null) return false
        woken9628.incrementAndGet()
        return true
    }

    fun line9628(): String = "entryZone9628[doorRefused=${doorRefused9628.get()} waiting=${waiting9628.size} wokenAtCross=${woken9628.get()} ${receiverLine9628()} " +
        "rule=a pump.fun coin under \$10k is refused once before any lane; crossing \$10k wakes it on that print]"

    /**
     * V5.0.9628 — a yield / hand-off names only a lane whose own zone holds the coin (5.0.9624: EXPRESS surrendered to MOONSHOT,
     * which then could not buy it). An unread cap does not exclude a receiver; the buy door still refuses an unread cap.
     */
    fun receiverFits9628(mint: String, lane: String): Boolean {
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null } ?: return true
        val why = try { refusalFor9627(ts, lane) } catch (_: Throwable) { null } ?: return true
        if (why == "ENTRY_ZONE_MCAP_UNREAD_9627") return true
        receiverExcluded9628.incrementAndGet()
        return false
    }
    private val receiverExcluded9628 = java.util.concurrent.atomic.AtomicLong(0)
    private fun receiverLine9628(): String = "receiverOutsideZone9628=${receiverExcluded9628.get()}"
}
