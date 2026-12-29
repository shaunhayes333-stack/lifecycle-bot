package com.lifecyclebot.engine.truth

/**
 * V5.0.9627 §THE_COIN_IS_INSIDE_ITS_LANE_ZONE — owner, 18 Dec 2026: "we buy tokens at 700k market cap trying to moonshot. thats
 * dumb. pumpfun new launches need to clear around the 10k range market cap before they are safer to buy." The last live check
 * before any buy reads the coin's own trusted market cap against its lane's own zone (LaneCheatSheet8323, MOONSHOT up to $500k)
 * and the active 9673 floor for every recognised pump.fun mint ($2k by default). No pick, pocket, mandate or answered prior steps past it; an unread cap refuses.
 */
object EntryZone9627 {
    // V5.0.9673 — owner 21 Dec: "drop to 2k but keep it fluid". Default aligns live execution & wake with the
    // $2k early-assessment floor (eliminating the $2k->$10k dead zone); stays fluid within [$2k, $50k].
    // Safety, sellability, verified executable liquidity and EXECUTION_ECONOMICS remain independent guards.
    const val PUMP_LAUNCH_MIN_MCAP_USD_9627 = 2_000.0
    private const val PUMP_FLOOR_MAX_FLUID_USD_9673 = 50_000.0
    @Volatile private var pumpFloorUsd9673: Double = PUMP_LAUNCH_MIN_MCAP_USD_9627

    internal fun activePumpFloorUsd9673(): Double =
        pumpFloorUsd9673.takeIf { it.isFinite() }?.coerceIn(PUMP_LAUNCH_MIN_MCAP_USD_9627, PUMP_FLOOR_MAX_FLUID_USD_9673)
            ?: PUMP_LAUNCH_MIN_MCAP_USD_9627

    fun setFluidPumpFloor9673(usd: Double): Double {
        val next = if (usd.isFinite()) usd.coerceIn(PUMP_LAUNCH_MIN_MCAP_USD_9627, PUMP_FLOOR_MAX_FLUID_USD_9673)
            else PUMP_LAUNCH_MIN_MCAP_USD_9627
        pumpFloorUsd9673 = next
        return next
    }

    /** Pure: the refusal for a live buy of [mint] in [lane] at [mcapUsd], or null when the coin is inside its zone. */
    fun refusal9627(mint: String, lane: String, mcapUsd: Double?, laneMinUsd: Double, laneMaxUsd: Double,
                    pumpFloorUsd: Double = activePumpFloorUsd9673()): String? {
        val cap = mcapUsd ?: return "ENTRY_ZONE_MCAP_UNREAD_9627"
        if (!cap.isFinite() || cap <= 0.0) return "ENTRY_ZONE_MCAP_UNREAD_9627"
        val floor = if (pumpFloorUsd.isFinite() && pumpFloorUsd > 0.0) pumpFloorUsd else PUMP_LAUNCH_MIN_MCAP_USD_9627
        if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && cap < floor) return "ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673"
        if (laneMinUsd.isFinite() && laneMinUsd > 0.0 && cap < laneMinUsd) return "ENTRY_ZONE_BELOW_LANE_MIN_9627:$lane"
        if (laneMaxUsd.isFinite() && laneMaxUsd > 0.0 && cap > laneMaxUsd) return "ENTRY_ZONE_ABOVE_LANE_MAX_9627:$lane"
        return null
    }

    /**
     * The coin's trusted market cap and its lane's zone, read from held fields only.
     * V5.0.9773 §THE_BUYERS_ARE_READ_ONCE — this door no longer asks for a launch's buyers. It asked before the coin's own trades
     * were read (TradePlan7739.stageRefusalNow8850 reads them, 9769 / 9771), so a coin nobody was hearing was refused here on every
     * pass with nothing read: 4mHwer (4mHwerHbBhJQPhuFR4cRoaZ9FJLWW6tNnALn2aKopump, 242 min old, $4.1k, 28 Dec 04:56-04:57) was
     * refused ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE 25 times, every 5 s, and never reached the read. The buyers are judged once, at
     * signing, after the read ([beforeSigning]).
     */
    fun refusalFor9627(ts: com.lifecyclebot.data.TokenState, lane: String): String? = checkZone(ts, lane)

    // Only a later, trusted cap can change the original lane decision. No new cap
    // leaves the prior check in force. Do not substitute a different lane or FDV.
    internal fun refreshedZone9627(ts: com.lifecyclebot.data.TokenState, lane: String, cap: Double): String? =
        trustedCap(ts, cap)?.let { checkZone(ts, lane, it) }

    private fun checkZone(ts: com.lifecyclebot.data.TokenState, lane: String, cap: Double? = trustedCap(ts)): String? {
        val sheet = com.lifecyclebot.engine.cortex.LaneCheatSheet8323
        val l = lane.trim().uppercase()
        return refusal9627(ts.mint, l, cap, try { sheet.mcapMin8323(l) } catch (_: Throwable) { 0.0 },
            try { sheet.mcapMax8323(l) } catch (_: Throwable) { Double.MAX_VALUE })
    }

    private fun trustedCap(ts: com.lifecyclebot.data.TokenState, cap: Double = ts.lastMcap): Double? = try {
        com.lifecyclebot.engine.MarketDataIntegrity6492.trustedMarketCapUsd(cap, ts.symbol, "ENTRY_ZONE_9627", ts.lastLiquidityUsd)
    } catch (_: Throwable) { null }

    internal fun beforeSigning(ts: com.lifecyclebot.data.TokenState, nowMs: Long): String? {
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint)) return null
        val cap = trustedCap(ts) ?: return "ENTRY_ZONE_MCAP_UNREAD_9627"
        if (!cap.isFinite() || cap <= 0.0) return "ENTRY_ZONE_MCAP_UNREAD_9627"
        if (cap < activePumpFloorUsd9673()) return "ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673"
        // V5.0.9773 — a launch's buyers are a launch's: past its first hour, or of unknown birth, the coin's own trades decide (R243,
        //    ChartDirection9607.quietOf9771, just above in TradePlan7739). A coin that waits for its buyers is woken by them (ChartTurn9727).
        if (!launchHourNow9773(ts, nowMs)) return null
        return launchWait(ts.mint, cap, nowMs)?.also { why -> try { ChartTurn9727.refused(ts.mint, why, nowMs) } catch (_: Throwable) {} }
    }

    @Volatile internal var launchHour9773: (com.lifecyclebot.data.TokenState, Long) -> Boolean = ChartDirection9607::launchHour9744
    private fun launchHourNow9773(ts: com.lifecyclebot.data.TokenState, nowMs: Long): Boolean =
        try { launchHour9773(ts, nowMs) } catch (_: Throwable) { false }

    // Candidate experiment. The early assessment band stays open to discovery and handoff.
    // Re-read on each live attempt. Three transactions by one wallet are still one buyer.
    internal fun launchWait(mint: String, cap: Double, nowMs: Long): String? {
        if (cap >= 10_000.0 || !com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) return null
        val observed = ChartTurn9727.launchBreadthNow(mint, nowMs)
            ?: return "ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE"
        return if (observed < 3) "ENTRY_ZONE_WAIT_FOR_DISTINCT_BUYERS:$observed" else null
    }

    // ── V5.0.9628 / V5.0.9650 §EARLY_ASSESSMENT_FROM_2K ───────────────────────────────────────────────────────────────────
    // 21 Dec directive §10: do not block pump.fun tokens below $10k before specialist assessment. Tokens from
    // EARLY_ASSESSMENT_MIN_MCAP_USD_9650 ($2k) to $10k now enter safety and specialist lanes for observation and
    // qualification. The later 9673 change also set the execution default to $2k.
    // WAKE_ORIGIN_9628 retains the legacy label for compatibility. It does not report the cap.

    /** V5.0.9650 — explicit liquidity read classification so unread liquidity is never collapsed to zero. */
    enum class LiquidityState9650 {
        UNREAD_LIQUIDITY,
        VERIFIED_INSUFFICIENT_LIQUIDITY,
        VERIFIED_EXECUTABLE_LIQUIDITY,
    }

    /** Pure: classify observed liquidity USD against [minExecutableUsd] without turning unread into zero. */
    fun classifyLiquidity9650(liquidityUsd: Double?, minExecutableUsd: Double): LiquidityState9650 {
        val liq = liquidityUsd ?: return LiquidityState9650.UNREAD_LIQUIDITY
        if (!liq.isFinite() || liq <= 0.0) return LiquidityState9650.UNREAD_LIQUIDITY
        return if (minExecutableUsd.isFinite() && minExecutableUsd > 0.0 && liq < minExecutableUsd)
            LiquidityState9650.VERIFIED_INSUFFICIENT_LIQUIDITY
        else LiquidityState9650.VERIFIED_EXECUTABLE_LIQUIDITY
    }

    /** V5.0.9650 — pump.fun launches are eligible for pre-lane specialist assessment from $2,000 mcap. */
    const val EARLY_ASSESSMENT_MIN_MCAP_USD_9650 = 2_000.0
    const val WAKE_ORIGIN_9628 = "ZONE_CROSS_10K_9628"
    private const val MAX_WAITING_9628 = 4_000
    private val waiting9628 = Crossings9645(MAX_WAITING_9628)
    private val restored9645 = java.util.concurrent.atomic.AtomicLong(0)
    private val started9645 = java.util.concurrent.atomic.AtomicLong(0)
    private val passed9727 = java.util.concurrent.atomic.AtomicLong(0)
    private val joined9727 = java.util.concurrent.atomic.AtomicLong(0)
    private val unfinished9727 = java.util.concurrent.atomic.AtomicLong(0)
    /** (started, passed, joined, unfinished) — a started wake not yet in the last three is still running. */
    internal fun wakeEnds9727(): List<Long> = listOf(started9645.get(), passed9727.get(), joined9727.get(), unfinished9727.get())

    // Only the exact unstarted crossing may restore an earlier refusal. A later
    // refusal supersedes its claim, even when both prints share a millisecond.
    internal class Crossings9645(private val capacity: Int) {
        internal class Wait(val at: Long, val id: Long)
        private val entries = LinkedHashMap<String, Wait>()
        private var sequence = 0L
        val size: Int @Synchronized get() = entries.size
        @Synchronized fun park(mint: String, now: Long) {
            if (entries.containsKey(mint)) entries.remove(mint)
            if (entries.size >= capacity) entries.remove(entries.keys.first())
            entries[mint] = Wait(now, 0L)
        }
        @Synchronized fun take(mint: String, cap: Double, now: Long): Wait? {
            val wait = entries[mint] ?: return null
            if (wait.id != 0L || now < wait.at || !crosses9628(true, cap)) return null
            return Wait(wait.at, ++sequence).also { entries[mint] = it }
        }
        @Synchronized fun current(mint: String, claim: Wait) = entries[mint] === claim
        @Synchronized fun finish(mint: String, claim: Wait, ran: Boolean): Boolean {
            if (claim.id == 0L || entries[mint] !== claim) return false
            if (ran) entries.remove(mint) else entries[mint] = Wait(claim.at, 0L)
            return true
        }
        /** V5.0.9727 — a pass that began and never finished puts its refusal back; a newer refusal of the coin stands. */
        @Synchronized fun restore(mint: String, claim: Wait): Boolean {
            if (claim.id == 0L || entries.containsKey(mint)) return false
            if (entries.size >= capacity) entries.remove(entries.keys.first())
            entries[mint] = Wait(claim.at, 0L)
            return true
        }
    }

    internal class Cross9645(val mint: String, private val claim: Crossings9645.Wait) {
        val id get() = claim.id
        fun current() = waiting9628.current(mint, claim)
        // V5.0.9727 §EVERY_STARTED_WAKE_ENDS — P0-09 of the 24 Dec repair order ("76 started, zero returns"). [begin] took the coin
        // off the waiting list and nothing recorded how its pass ended, so a pass that threw or was cancelled lost the crossing.
        // A started wake now ends once: PASSED, JOINED (the coin's running cycle took the request), or UNFINISHED, which waits again.
        private val open9727 = java.util.concurrent.atomic.AtomicBoolean(false)
        fun begin(): Boolean = waiting9628.finish(mint, claim, true).also { if (it) { open9727.set(true); started9645.incrementAndGet() } }
        fun passed9727() { if (open9727.compareAndSet(true, false)) passed9727.incrementAndGet() }
        fun joined9727() { if (open9727.compareAndSet(true, false)) joined9727.incrementAndGet() }
        fun unfinished9727() {
            if (!open9727.compareAndSet(true, false)) return
            unfinished9727.incrementAndGet()
            waiting9628.restore(mint, claim)
        }
        fun release() {
            if (waiting9628.finish(mint, claim, false)) restored9645.incrementAndGet()
        }
    }

    internal fun claim9645(mint: String, cap: Double, atMs: Long): Cross9645? =
        waiting9628.take(mint, cap, atMs)?.let { woken9628.incrementAndGet(); Cross9645(mint, it) }
    private val doorRefused9628 = java.util.concurrent.atomic.AtomicLong(0)
    private val woken9628 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure: the coin-level pre-lane refusal, or null. Pump.fun launches >= $2k are assessed by lanes; execution uses the active floor. */
    fun coinDoor9628(mint: String, mcapUsd: Double?, belowUsd: Double = EARLY_ASSESSMENT_MIN_MCAP_USD_9650): String? {
        val cap = mcapUsd?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val floor = minOf(belowUsd, EARLY_ASSESSMENT_MIN_MCAP_USD_9650)
        return if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && cap < floor) "ENTRY_ZONE_PUMP_LAUNCH_BELOW_2K_9650" else null
    }

    /** V5.0.9650 — early assessment & safety read run from $2k; Executor.kt separately checks the active floor. */
    const val WARM_FROM_MCAP_USD_9628 = EARLY_ASSESSMENT_MIN_MCAP_USD_9650

    /** The coin door for [ts]; a refused coin waits for its cap to cross the floor. */
    fun refuseBeforeLanes9628(ts: com.lifecyclebot.data.TokenState, belowUsd: Double = EARLY_ASSESSMENT_MIN_MCAP_USD_9650,
                              nowMs: Long = System.currentTimeMillis()): String? {
        val cap = try {
            com.lifecyclebot.engine.MarketDataIntegrity6492.trustedMarketCapUsd(ts.lastMcap, ts.symbol, "ENTRY_ZONE_9628", ts.lastLiquidityUsd)
        } catch (_: Throwable) { null }
        val why = coinDoor9628(ts.mint, cap, belowUsd) ?: return null
        waiting9628.park(ts.mint, nowMs)
        doorRefused9628.incrementAndGet()
        return why
    }

    /** Pure: a waiting coin's new cap has crossed the fluid pump.fun floor (default $2k, adjustable [$2k, $50k]). */
    fun crosses9628(waiting: Boolean, capUsd: Double): Boolean =
        waiting && capUsd.isFinite() && capUsd >= activePumpFloorUsd9673()

    /** A fresh cap write for [mint]: true once, when a coin the door refused crosses the floor (the caller wakes its lanes). */
    fun onCap9628(mint: String, capUsd: Double): Boolean {
        return claim9645(mint, capUsd, System.currentTimeMillis())?.begin() == true
    }

    fun line9628(): String = "entryZone9628[doorRefused=${doorRefused9628.get()} waiting=${waiting9628.size} wokenAtCross=${woken9628.get()} started9645=${started9645.get()} ended9727{passed=${passed9727.get()} joinedRunningCycle=${joined9727.get()} unfinishedWaitsAgain=${unfinished9727.get()}} returned9645=${restored9645.get()}(no slot, waits again) floorUsd=${activePumpFloorUsd9673().toInt()} ${receiverLine9628()} " +
        "rule=fluid pump.fun floor (default \$2k, adjustable [\$2k, \$50k], 9673); assessment starts at USD 2000, wake and live cap checks use floorUsd, no automatic adjustment implied]"

    /**
     * V5.0.9628 — a yield / hand-off names only a lane whose own zone holds the coin (5.0.9624: EXPRESS surrendered to MOONSHOT,
     * which then could not buy it). An unread cap does not exclude a receiver; the buy door still refuses an unread cap.
     */
    fun receiverFits9628(mint: String, lane: String): Boolean {
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null } ?: return true
        val why = try { checkZone(ts, lane) } catch (_: Throwable) { null } ?: return true
        if (why == "ENTRY_ZONE_MCAP_UNREAD_9627") return true
        receiverExcluded9628.incrementAndGet()
        return false
    }
    private val receiverExcluded9628 = java.util.concurrent.atomic.AtomicLong(0)
    private fun receiverLine9628(): String = "receiverOutsideZone9628=${receiverExcluded9628.get()}"
}
