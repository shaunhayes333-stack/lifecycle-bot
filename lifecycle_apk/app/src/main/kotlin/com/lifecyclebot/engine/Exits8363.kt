package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8363 — EXITS KEEP WINNERS (owner-forwarded audit 8360, items 3 and 4).
 *
 *  1. [ProfitLock8363] — a profit lock / give-back / peak lock / drawdown-from-peak / trail / runner floor protects a
 *     gain that is shrinking: it is protective, never "profit-taking". ProfitExitTruth8163's requote-above-cost test
 *     refused exactly these sells as price fell back toward entry (103 refusals, +180 % peaks realised at -13 %).
 *     Genuine take-profit / harvest / spike-capture / milestone sells (selling into strength) are still checked.
 *     One classification, read first by ProfitExitTruth8163.profitTaking, NetEdge8030.exitRefusal8030 and
 *     PartialNetEconomics8094.discretionary8094 (Executor.partialUneconomic8094).
 *  2. [GreenFloor8363] — a green hold (RunnerGrab7967's up-to-6 h lock, TailBag8034's retained tail, a lifecycle hold)
 *     carries a floor once its peak cleared net break-even: max(net break-even, 50 % of the peak gain), the 8337
 *     ExitDoctrine8169.runnerProtectFloor8169 rule (reused). Rug / catastrophic exits never wait for it.
 *  3. [ScalpStop8363] — the scalp stop stands outside entry noise: max(0.6 x lane stop, 2 x the coin's measured
 *     1-minute range + the lane's measured entry chase, 6 %), and no scalp stop in the position's first 60 s.
 *  4. [StopBroadcast8363] — a stop-class sell is never parked behind a balance proof: it broadcasts on the cached
 *     canonical quantity (the confirmed fill) and the proof reconciles after.
 */
object ProfitLock8363 {
    /** Selling into strength: these keep ProfitExitTruth8163's executable-quote test. */
    private val TAKE_WORDS_8363 = listOf("TAKE_PROFIT", "PROFIT_TAKE", "HARVEST", "SPIKE_CAPTURE", "MILESTONE",
        "CAPITAL_RECOVERY", "RUNNER_BANK", "RUNNER_LIVE_BANK", "CHART_CAPTURE")
    /** Protecting a shrinking gain: never refused by the requote test. */
    private val LOCK_WORDS_8363 = listOf("PROFIT_LOCK", "PEAK_LOCK", "GIVEBACK", "GIVE_BACK", "DRAWDOWN_FROM_PEAK",
        "TRAIL", "BREAKEVEN", "BREAK_EVEN", "RUNNER_FLOOR", "GREEN_FLOOR", "PROTECT_FLOOR", "FLOOR_LOCK")
    private val passed = AtomicLong(0)

    /** Pure: is [reason] a protective profit lock (give-back / trail / floor), not a take-profit into strength? */
    fun profitLock8363(reason: String?): Boolean {
        val r = reason.orEmpty().uppercase()
        if (r.isBlank()) return false
        if (TAKE_WORDS_8363.any { r.contains(it) } || r.startsWith("TP_") || r.contains("_TP_")) return false
        return LOCK_WORDS_8363.any { r.contains(it) }
    }

    /** Counted at the 8163 door: a lock that this build no longer refuses. */
    fun notePassed8363() {
        passed.incrementAndGet()
        try { PipelineHealthCollector.labelInc("PROFIT_LOCK_PROTECTIVE_8363") } catch (_: Throwable) {}
    }

    fun statusLine8363(): String = "profitLockProtective8363=${passed.get()}"
}

object GreenFloor8363 {
    /** The floor keeps at least this share of the peak gain once armed. */
    // superseded by V5.0.8370 — owner restored 8114 behaviour: the runner hold floor is the 8114 trail (35 % under the
    // peak price) with the owner's 8337 3a rule beneath it; this 50 % share no longer sets the floor (kept for reference).
    const val KEEP_FRACTION_8363 = 0.5
    /** V5.0.8370 — the 8114 runner trail: exit at 65 % of the peak PRICE (RunnerGrab7967.peakGiveback7980, 379ad2fa0 :416). */
    const val TRAIL_KEEP_PRICE_FRACTION_8370 = 0.65
    /** V5.0.8370 — the owner's 8337 fix-block 3a: from a +20 % peak at least 40 % of the peak is kept. */
    const val RULE_3A_PEAK_PCT_8370 = 20.0
    const val RULE_3A_KEEP_FRACTION_8370 = 0.4
    private val fired = AtomicLong(0)

    /** Pure (V5.0.8370): the 8114 trail as a gross %: price at 65 % of the peak price, (0.65 x (1 + peak) - 1) x 100. */
    fun trail8370(peakPct: Double): Double =
        if (!peakPct.isFinite()) Double.NaN else (TRAIL_KEEP_PRICE_FRACTION_8370 * (1.0 + peakPct / 100.0) - 1.0) * 100.0

    /**
     * Pure (V5.0.8370): the owner's 8337 rule for a held runner — from a +20 % peak max(min(net BE, half the peak), 40 % of
     * the peak); under +20 % net break-even once the peak cleared it by the 8169 margin (ExitDoctrine8169); else NaN.
     */
    fun rule8337Floor8370(peakPct: Double, costPct: Double): Double {
        if (!peakPct.isFinite() || peakPct <= 0.0) return Double.NaN
        val be = (if (costPct.isFinite() && costPct > 0.0) costPct else 0.0) + 0.5
        if (peakPct >= RULE_3A_PEAK_PCT_8370) return maxOf(minOf(be, peakPct * 0.5), peakPct * RULE_3A_KEEP_FRACTION_8370)
        return ExitDoctrine8169.runnerProtectFloor8169(peakPct, costPct)
    }

    /**
     * Pure: the floor (gross %) of a green hold at confirmed peak [peakPct] with round trip [costPct], or NaN while it is
     * not armed. V5.0.8370 (owner: "Runner trail 35% from peak", as 8114): max(the 8337 rule, the 8114 trail at 65 % of
     * the peak price). Peak +100 % -> +65 % (9742; was +40); peak +300 % -> max(+120, +160) = +160 %.
     * superseded by V5.0.8370 — owner restored 8114 behaviour (was max(8169 floor, 50 % of the peak gain)).
     */
    fun floor8363(peakPct: Double, costPct: Double): Double = floor8370(peakPct, costPct)

    /**
     * V5.0.9742 — the ratchet: from a +20 % peak, 65 % of the peak gain up to +100 %, then 35 points more for each further
     * 100. From about +214 % the 35 % trail under the peak price is above it and owns the floor, so a big runner keeps the room
     * it had. Owner, 26 Dec 2026: "the ratcheting profit locks do not slide up and lock peak profits". Before, a peak of +49 %
     * kept +19.6 % and one of +100 % kept +40 %.
     */
    private const val PEAK_KEEP_9742 = 0.65
    private const val PEAK_KEEP_OVER_9742 = 0.35
    /** For an untouched runner with an armed floor, keep the same share
     * of its gain after the separately booked entry fee. The caller must
     * first confirm that the lot actually held above this level. */
    internal fun sustainedLevel9886(peakPct: Double, fee: Double): Double =
        if (!fee.isFinite() || fee <= 0.0 || peakPct >= RULE_3A_PEAK_PCT_8370 ||
            !floor8370(peakPct, fee).isFinite()) Double.NaN
        else fee + PEAK_KEEP_9742 * (peakPct - fee)

    private fun peakLock9742(peakPct: Double): Double =
        if (!peakPct.isFinite() || peakPct < RULE_3A_PEAK_PCT_8370) Double.NaN
        else PEAK_KEEP_9742 * minOf(peakPct, 100.0) + PEAK_KEEP_OVER_9742 * maxOf(0.0, peakPct - 100.0)

    /** Pure (V5.0.8370): see [floor8363]. The trail never arms a floor alone; the 8337 rule arms it. */
    fun floor8370(peakPct: Double, costPct: Double): Double {
        val base = rule8337Floor8370(peakPct, costPct)
        if (!base.isFinite()) return Double.NaN
        val trail = trail8370(peakPct)
        val held = if (trail.isFinite()) maxOf(base, trail) else base
        val lock = peakLock9742(peakPct)   // V5.0.9742 — one ratchet for the live lock and for every hold that reads this floor
        return if (lock.isFinite()) maxOf(held, lock) else held
    }

    /** Pure: has gross [grossPct] fallen to the armed floor? */
    fun breached8363(grossPct: Double, peakPct: Double, costPct: Double): Boolean {
        val f = floor8363(peakPct, costPct)
        return f.isFinite() && grossPct.isFinite() && grossPct <= f
    }

    // ── live ──

    private class Cost8363(val pct: Double, val atMs: Long)
    private val costs = ConcurrentHashMap<String, Cost8363>()

    /** The position's round trip (%), priced at most once a minute per position (the sell door's model). */
    private fun costPct8363(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Double {
        val k = "${ts.mint}|${ts.position.entryTime}"
        val c = costs[k]
        if (c != null && nowMs - c.atMs in 0L..60_000L) return c.pct
        val pct = try {
            com.lifecyclebot.engine.truth.NetEdge8030.costPct8030(ts.position.tradingMode.ifBlank { "UNKNOWN" }, ts.position.costSol,
                com.lifecyclebot.engine.truth.LiquidityTruth8037.hydrate8037(ts), ts.mint, ts.lastMcap)
        } catch (_: Throwable) { Double.NaN }
        if (costs.size > 2_000) costs.clear()
        costs[k] = Cost8363(pct, nowMs)
        return pct
    }

    /** The confirmed (chain-verified) peak gain of [ts]'s open position, NaN when none. */
    private fun peakPct8363(ts: TokenState): Double {
        val p = ts.position.peakGainPct
        return if (p.isFinite() && p > 0.0) p else Double.NaN
    }

    data class Comparison9465(val currentPct: Double, val peakPct: Double, val floorPct: Double)

    /** V5.0.9465 — a net SOL return already includes its entry basis and executable exit costs. The existing
     * break-even margin remains; applying an estimated round trip again changes its denominator and arming rule. */
    internal fun comparableCost9465(returnBasis: String, priceBasisCostPct: Double): Double =
        if (returnBasis == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST) 0.0 else priceBasisCostPct

    fun comparisonFor9465(ts: TokenState): Comparison9465? {
        if (ts.position.isPaperPosition) {
            val e = ts.position.entryPrice
            val g = if (e > 0.0 && ts.lastPrice > 0.0) (ts.lastPrice / e - 1.0) * 100.0 else Double.NaN
            val peak = peakPct8363(ts)
            return Comparison9465(g, peak, floor8363(peak, costPct8363(ts)))
        }
        val p = com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts) ?: return null
        // The SOL path does not ask the cost model a second time; price-basis venues keep their original estimate.
        val cost = if (p.returnBasis == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST) 0.0 else costPct8363(ts)
        return Comparison9465(p.pnlPct, p.peakPct, floor8363(p.peakPct, comparableCost9465(p.returnBasis, cost)))
    }

    // V5.0.9633 §A_SEEN_PEAK_IS_LOCKED — owner, 19 Dec 2026: "it makes good trades its not locking the profits as designed.
    // thats why i sold them manually!" (Frdrpr peak +93 % banked -51 %; EfTC9D +86 % -> +23 %). The live floor returned no
    // comparison whenever the verified SOL view or its peak witness was missing (unverified mark, stale view, no witness), so
    // breachedFor8363 answered false and the position rode through its floor. Without that view the sell check now arms on the
    // position's own confirmed peak and a fresh held mark (MarkGate8418 already holds a lone spike print off ts.lastPrice).
    private const val FALLBACK_MARK_MAX_AGE_MS_9633 = 15_000L
    private val fallback9633 = AtomicLong(0)

    /** Pure: the price-basis comparison, or null without a positive entry, a fresh mark or a confirmed peak. */
    fun fallbackComparison9633(entryPrice: Double, markPrice: Double, markAgeMs: Long, peakPct: Double, costPct: Double): Comparison9465? {
        if (!entryPrice.isFinite() || !markPrice.isFinite() || !(entryPrice > 0.0) || !(markPrice > 0.0) || markAgeMs !in 0L..FALLBACK_MARK_MAX_AGE_MS_9633) return null
        if (!peakPct.isFinite() || peakPct <= 0.0) return null
        return Comparison9465((markPrice / entryPrice - 1.0) * 100.0, peakPct, floor8363(peakPct, costPct))
    }

    private fun priceFallback9633(ts: TokenState): Comparison9465? {
        val now = System.currentTimeMillis()
        val lot = ts.position
        val observedAt = ts.lastPriceUpdate
        if (!lot.isOpen || lot.entryTime <= 0L || observedAt < lot.entryTime) return null
        val c = fallbackComparison9633(lot.entryPrice, ts.lastPrice, now - observedAt, peakPct8363(ts), costPct8363(ts, now))
            ?: return null
        if (ts.position !== lot || ts.lastPriceUpdate != observedAt) return null
        if (c.floorPct.isFinite()) {
            fallback9633.incrementAndGet()
            try { PipelineHealthCollector.labelInc("GREEN_FLOOR_PRICE_FALLBACK_9633") } catch (_: Throwable) {}
        }
        return c
    }

    /** The armed floor on its named comparison basis, NaN when unknown/unarmed. Consumers must use that current return. */
    fun floorFor8363(ts: TokenState): Double = comparisonFor9465(ts)?.floorPct ?: Double.NaN

    /** Is [ts] at gross [grossPct] at or under its armed floor? */
    fun breachedFor8363(ts: TokenState, grossPct: Double): Boolean {
        // superseded by V5.0.9465 — raw current was compared to an economic peak-derived floor.
        // V5.0.9635 — the fallback serves the sell check only; hold layers (TailBag, RunnerTrail) still release on unknown.
        val c = comparisonFor9465(ts) ?: priceFallback9633(ts) ?: return false
        val current = if (ts.position.isPaperPosition) grossPct else c.currentPct
        val breached = c.floorPct.isFinite() && current.isFinite() && current <= c.floorPct
        // V5.0.9809 (R270, paper and live) — every hold that reads this floor (RunnerGrab7967, LifecycleHold8065) keeps a coin
        //    whose own buyers are still arriving and that holds its own higher low; it sells on the first mark that shows a break.
        return breached && !com.lifecyclebot.engine.truth.RunnerHold9807.holds(ts.mint, ts.position.positionId, current, System.currentTimeMillis())
    }

    fun noteFired8363(site: String) {
        fired.incrementAndGet()
        try { PipelineHealthCollector.labelInc("GREEN_FLOOR_8363_$site") } catch (_: Throwable) {}
    }

    fun statusLine8363(): String = "greenFloor8363=${fired.get()} priceFallback9633=${fallback9633.get()} rule8370=max(8337_3a,trail${((1.0 - TRAIL_KEEP_PRICE_FRACTION_8370) * 100).toInt()}%underPeakPrice) peakLock9742=keep${(PEAK_KEEP_9742 * 100).toInt()}%ofPeakGainFrom+20"
}

object ScalpStop8363 {
    const val WARMUP_MS_8363 = 60_000L
    const val MIN_STOP_PCT_8363 = 6.0
    const val LANE_STOP_SHARE_8363 = 0.6
    const val NOISE_MULT_8363 = 2.0

    /**
     * Pure: the scalp stop magnitude (positive %): max(0.6 x [laneStopPct], 2 x [noise1mPct] + [chasePct], 6 %).
     * An unmeasured noise or chase (NaN / negative) contributes nothing.
     */
    fun stopPct8363(laneStopPct: Double, noise1mPct: Double, chasePct: Double): Double {
        val lane = if (laneStopPct.isFinite() && laneStopPct > 0.0) laneStopPct * LANE_STOP_SHARE_8363 else 0.0
        val noise = if (noise1mPct.isFinite() && noise1mPct > 0.0) noise1mPct else 0.0
        val chase = if (chasePct.isFinite() && chasePct > 0.0) chasePct else 0.0
        return maxOf(lane, NOISE_MULT_8363 * noise + chase, MIN_STOP_PCT_8363)
    }

    /**
     * Pure: the scalp exit (ScalpExit8351.decide8351's ladder) with the 8363 stop. Inside [WARMUP_MS_8363] no scalp stop
     * fires (catastrophic / rug exits are other doors and act immediately); profit rungs, the give-back floor and the
     * clock are unchanged.
     */
    fun decide8363(g: Double, peak: Double, ageMs: Long, tier: Int, laneStopPct: Double, costPct: Double,
                   noise1mPct: Double, chasePct: Double): Pair<Double, String>? {
        if (!g.isFinite()) return null
        val stop = stopPct8363(laneStopPct, noise1mPct, chasePct)
        // decide8351's stop is max(0.6 x stopPct, 4): pass the 8363 stop through it, or no stop during the warmup.
        val stopArg = if (ageMs < WARMUP_MS_8363) Double.POSITIVE_INFINITY else stop / LANE_STOP_SHARE_8363
        return com.lifecyclebot.engine.truth.ScalpExit8351.decide8351(g, peak, ageMs, tier, stopArg, costPct)
    }

    /** The coin's measured 1-minute range (%), NaN until measured (ExitDoctrine8169's noise read over the 1m candles). */
    fun noise1mPct8363(ts: TokenState): Double = try {
        val candles = synchronized(ts.history) { ts.history.toList() }
        ExitDoctrine8169.noisePct8169(candles.takeLast(12).map { ExitDoctrine8169.candleRangePct8169(it.priceUsd, it.highUsd, it.lowUsd) })
    } catch (_: Throwable) { Double.NaN }

    /** The lane's measured entry chase (%), 0 until measured (EntryChase7961). */
    fun chasePct8363(lane: String): Double = try {
        com.lifecyclebot.engine.truth.EntryChase7961.lanePenaltyPct7961(lane)
    } catch (_: Throwable) { 0.0 }
}

object StopBroadcast8363 {
    private const val RETRY_MS_8363 = 20_000L
    private val lastAt = ConcurrentHashMap<String, Long>()
    private val released = AtomicLong(0)
    private val rescued = AtomicLong(0)

    /** Pure: a stop-class sell (hard stop / stop loss / rapid stop / catastrophic / rug) — ProtectiveExitClass7807 ranks 1-3. */
    fun stopClass8363(reason: String?): Boolean =
        try { com.lifecyclebot.engine.sell.ProtectiveExitClass7807.isEmergency(reason) } catch (_: Throwable) { false }

    /** Pure: may a stop broadcast on the canonical quantity? Not when the wait itself says the holding is absent / frozen. */
    fun waitAllowsStop8363(waitReason: String?): Boolean {
        val w = waitReason.orEmpty().uppercase()
        return listOf("ABSENT", "FROZEN", "NOT_ON_CHAIN", "ZERO").none { w.contains(it) }
    }

    /** The confirmed canonical remaining quantity of [ts]'s live position, or null (scale must equal the token decimals). */
    private fun canonical8363(ts: TokenState): com.lifecyclebot.engine.truth.CanonicalTokenAmount? = try {
        val p = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(ts.position.positionId)
        if (p == null || p.mint != ts.mint || !p.mode.equals("live", true) || p.remainingQtyRaw.signum() <= 0 ||
            p.quantityScale != p.tokenDecimals || p.tokenDecimals !in 0..18 ||
            p.lifecycle !in setOf(com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN,
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)) null
        else com.lifecyclebot.engine.truth.CanonicalTokenAmount(p.remainingQtyRaw, p.tokenDecimals)
    } catch (_: Throwable) { null }

    private fun eligible8363(ts: TokenState, reason: String, nowMs: Long): com.lifecyclebot.engine.truth.CanonicalTokenAmount? {
        if (ts.position.isPaperPosition || !com.lifecyclebot.engine.sell.SellProof9727.sellsWithoutProofWait9727(reason)) return null  // V5.0.9727
        if (try { com.lifecyclebot.engine.truth.WalletTokenAccountStateAuthority7253.isFrozen(ts.mint) } catch (_: Throwable) { true }) return null
        val absent = try { com.lifecyclebot.engine.sell.SellAmountAuthority.absentFromCompleteSnapshot7733(ts.mint) } catch (_: Throwable) { null }
        if (absent != null && absent.count >= 2) return null
        val amt = canonical8363(ts) ?: return null
        val last = lastAt[ts.mint] ?: 0L
        if (nowMs - last in 0L until RETRY_MS_8363) return null
        return amt
    }

    /**
     * Executor.requestSellCore7948: a stop arriving while the mint waits on a balance proof is not merged into the wait —
     * the wait is cleared and the stop goes on to the lease and the broadcast (true). Absent / frozen holdings stay put.
     */
    fun releaseWait8363(ts: TokenState, reason: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val wait = try { com.lifecyclebot.engine.sell.BalanceProofWaitState.getWaiting(ts.mint) } catch (_: Throwable) { null } ?: return false
        if (!waitAllowsStop8363(wait.desiredExitReason)) return false
        eligible8363(ts, reason, nowMs) ?: return false
        try { com.lifecyclebot.engine.sell.BalanceProofWaitState.clear(ts.mint, "STOP_BROADCAST_WITHOUT_PROOF_WAIT_8363") } catch (_: Throwable) { return false }
        released.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("STOP_BROADCAST_WITHOUT_PROOF_WAIT_8363")
            ForensicLogger.lifecycle("STOP_BROADCAST_WITHOUT_PROOF_WAIT_8363", "mint=${ts.mint.take(10)} reason=${reason.take(60)} site=request_sell action=broadcast_on_canonical_reconcile_after")
        } catch (_: Throwable) {}
        return true
    }

    /**
     * Executor.liveSellInScope7314 (wallet read empty / indeterminate, no owner proof): a stop broadcasts on the cached
     * canonical quantity — the swap fails cleanly if the tokens are not there and the proof reconciles after. Any other
     * exit keeps the strict balance authority (and its SELL_RPC_EMPTY_RESCUE_BLOCKED_INDETERMINATE forensic).
     */
    fun rescue8363(ts: TokenState, reason: String, recovered: Boolean, indeterminate: Boolean,
                   nowMs: Long = System.currentTimeMillis(), owner: String): com.lifecyclebot.engine.truth.CanonicalTokenAmount? {
        if (recovered) return null
        // V5.0.8368 — never more than the wallet holds: min(canonical, the last wallet read after the last landed sell).
        val amt = eligible8363(ts, reason, nowMs)?.let { SellLanding8368.clampToWallet8368(owner, ts.mint, it, mutatedAt8368(ts), nowMs) }
        if (amt == null) {
            if (indeterminate) try { ForensicLogger.lifecycle("SELL_RPC_EMPTY_RESCUE_BLOCKED_INDETERMINATE", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason action=no_stale_tracker_sell") } catch (_: Throwable) {}
            return null
        }
        if (lastAt.size > 2_000) lastAt.clear()
        lastAt[ts.mint] = nowMs
        rescued.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("STOP_BROADCAST_WITHOUT_PROOF_WAIT_8363")
            ForensicLogger.lifecycle("STOP_BROADCAST_WITHOUT_PROOF_WAIT_8363", "mint=${ts.mint.take(10)} reason=${reason.take(60)} raw=${amt.raw} decimals=${amt.decimals} site=live_sell indeterminate=$indeterminate action=broadcast_on_canonical_reconcile_after")
        } catch (_: Throwable) {}
        return amt
    }

    /** V5.0.8368 — when the canonical row of [ts]'s position last changed (0 = unknown: a landed sell then blocks the rescue). */
    private fun mutatedAt8368(ts: TokenState): Long = try {
        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(ts.position.positionId)?.lastMutationMs ?: 0L
    } catch (_: Throwable) { 0L }

    fun statusLine8363(): String = "stopBroadcastWithoutProofWait8363[released=${released.get()} canonical=${rescued.get()}]"
}
