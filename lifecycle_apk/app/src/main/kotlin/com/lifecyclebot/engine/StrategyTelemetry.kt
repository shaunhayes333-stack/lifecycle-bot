package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade

/**
 * V5.9.806 / V5.0.9538 — per-strategy expectancy aggregator.
 *
 * Read-only summary of which `tradingMode` strategies are profitable and
 * which are bleeding. Reads exclusively from bounded TradeHistoryStore close snapshots
 * — no new fields on trade records. Some explicitly named clean boards are
 * decision inputs; callers must choose the correct mode and authority boundary.
 *
 * Aggregation is performed lazily on each call (no background tasks, no
 * memoised cache that could go stale and silently lie). At journal sizes
 * of <10k trades the full sort takes well under 20ms on-device.
 *
 * Output is plugged into [PipelineHealthCollector.dumpText] so the operator
 * can see, at a glance:
 *   • the top 5 profitable strategies (positive EV)
 *   • the bottom 5 bleeding strategies (negative EV)
 *   • absolute trade counts so a "good EV on 3 trades" doesn't fool anyone
 *
 * The mixed board remains an operator/accounting view. Decision callers use
 * clean mode-specific boards; automatic LIVE policy must additionally exclude
 * manual/operator outcomes.
 */
object StrategyTelemetry {

    /**
     * V5.0.7184 §A_DUST_PROBE_IS_NOT_A_VOTE.
     *
     * meanPnlPct was `sumPnlPct / trades.size` in BOTH leaderboards — every
     * close weighted identically. These leaderboards are what
     * LaneExpectancyDamper reads for BLEEDER_MEAN_PCT / HEALTHY_MEAN_PCT /
     * RUNNER_MEAN_PCT / CATASTROPHIC_MEAN_PCT, which set lane SIZE and the
     * 6838 admission floor. The weighting here decides how much real capital
     * each specialist gets.
     *
     * The book being averaged is not homogeneous. On the operator's 5.0.7176
     * run, 159 of ~215 entries were DUST PROBES at LANE_DUST_PROBE_SIZE_MULT
     * = 0.04 — nominally 0.05 SOL, the paper executable minimum — taken on
     * candidates whose own lane signal said WAIT. The rest were conviction
     * entries up to 1.76 SOL. Equal weighting let a 0.05 SOL probe on a token
     * the lane did not want cast the same vote as a 1.76 SOL position the lane
     * chose, and the probes were the MAJORITY. The noise floor was setting the
     * size and the admission bar for real capital.
     *
     * Notional weighting is the right statistic, not a filter: a specialist's
     * expectancy is the return on the SOL it actually committed, which is also
     * what compounds. It needs no isProbe flag plumbed through the reward
     * path — a probe de-weights itself by being small — and if probe sizing
     * changes later the weighting stays correct automatically.
     *
     * Deliberately NOT applied to winRatePct, wins/losses or totalSolPnl:
     * those are counts, or already SOL-denominated, and a hit rate is a count
     * question by nature.
     */
    private const val NOTIONAL_WEIGHT_FLOOR_SOL_7184 = 0.01

    /** Cost basis actually committed by a close, for 7184 weighting. */
    private fun rowNotionalSol7184(t: Trade): Double {
        val basis = when {
            t.entryCostSol.isFinite() && t.entryCostSol > 0.0 -> t.entryCostSol
            t.soldCostBasisSol.isFinite() && t.soldCostBasisSol > 0.0 -> t.soldCostBasisSol
            t.sol.isFinite() && t.sol > 0.0 -> t.sol
            else -> 0.0
        }
        // Floor so an unpriced or zero-basis row still votes — at probe
        // weight, rather than silently at full weight as it did before.
        return basis.coerceAtLeast(NOTIONAL_WEIGHT_FLOOR_SOL_7184)
    }

    /**
     * Notional-weighted mean pnl%. Falls back to the old equal-weighted mean
     * when no row carries a usable basis, so this can never return nothing.
     * Same winsorization as the callers (-100%..LEARNABLE_GAIN_CEILING_PCT_7349).
     */
    /**
     * V5.0.7349 §A_REAL_RUNNER_IS_NOT_A_FEED_ARTIFACT.
     *
     * Operator: "moonshot was and has found 600x runs." These means clipped every
     * close at +5,000% (a 600x = +59,900% counted as 50x) to stop feed-artifact
     * rows dominating (6848). Since then the paper sell door (7271/7272/7301)
     * refuses any fill above +1,000% that the feeds do not corroborate, and above
     * 1,000x requires an executable quote; journal validity rejects anything above
     * LearningPnlSanitizer's +100,000%. A row that reaches these boards has been
     * through both, so the winsorization ceiling is that same learnable ceiling:
     * NaN and impossible rows stay out, real runners count at their real size.
     */
    const val LEARNABLE_GAIN_CEILING_PCT_7349 = 100_000.0

    private fun notionalWeightedMeanPct7184(trades: List<Trade>): Double {
        if (trades.isEmpty()) return 0.0
        fun sane(p: Double): Double = if (!p.isFinite()) 0.0 else p.coerceIn(-100.0, LEARNABLE_GAIN_CEILING_PCT_7349)
        val weightSum = trades.sumOf { rowNotionalSol7184(it) }
        if (!weightSum.isFinite() || weightSum <= 0.0) {
            return trades.sumOf { sane(it.pnlPct) } / trades.size
        }
        return trades.sumOf { sane(it.pnlPct) * rowNotionalSol7184(it) } / weightSum
    }

    data class StrategyMetric(
        val strategy: String,
        val trades: Int,
        val wins: Int,
        val losses: Int,
        val scratches: Int,
        val sumPnlPct: Double,
        val meanPnlPct: Double,
        val winRatePct: Double,
        val totalSolPnl: Double,
        val avgWinPct: Double = 0.0,   // V5.9.1489 mean of winning trades' pnl%
        val avgLossPct: Double = 0.0,  // V5.9.1489 mean of losing trades' pnl% (negative)
    ) {
        val isStatisticallyMeaningful: Boolean get() = trades >= 5

        // V5.9.1489 — DOCTRINE PROFIT-FACTOR EDGE. The pf rule is
        // avg_win*WR must exceed avg_loss*(1-WR). Expectancy here is the
        // per-trade SOL-edge proxy in pp; <=0 means the lane loses money in
        // expectation REGARDLESS of a skewed mean%. Self-contained, no I/O.
        val pfExpectancyPp: Double get() {
            val w = (winRatePct / 100.0).coerceIn(0.0, 1.0)
            return avgWinPct * w - kotlin.math.abs(avgLossPct) * (1.0 - w)
        }
    }

    /**
     * Aggregate close trades by their `tradingMode` field. BUYs are excluded — they
     * have pnlPct=0.0 by definition and would skew EV.
     *
     * V5.0.3974 — PAPER/LIVE BOUNDARY CONTRACT.
     * Default behavior remains report-compatible (all environments + partials), but
     * any decision-facing caller must use computeLiveTerminalLeaderboard(). Paper is
     * hypothesis data only; it must never directly authorize live expectancy, live
     * size dampening, or live runner/exit shaping.
     */
    // V5.0.6272 — LEADERBOARD CACHE for computeLeaderboard(). Op-report showed
    // ANR=102 max_frame=5765ms after V5.0.6267 introduced two computeLeaderboard
    // calls in LiveProbabilityEngine.forecast() (both for the lifetime-proven-
    // winner check). forecast() runs per lane per candidate, and this function
    // is O(N) over up to 2500 trades with sanitize+group+sum — the exact hot-
    // path burn that V5.0.6001 already fixed for computeCleanLiveTerminalLeaderboard
    // with a 10s TTL. Same fix here: bounded 10s snapshot, keyed on
    // (environment, includePartials, limit). Decision-safe because lifetime
    // proven-winner status is a slow-moving lifetime edge, not a per-tick
    // decision. Cache key is coarse but sufficient — the two current callers
    // both pass (null, false, 2_500) so it's effectively a single global slot
    // in practice.
    // V5.0.6327 — PER-KEY LEADERBOARD CACHE (choke fix). The previous
    // single-slot cache thrashed hard because ≥20 hot-path callers
    // (LiveLaneGovernor, LiveLayerGateRelaxer, LiveProbabilityEngine,
    // MoonshotPivotArbiter, LiveBreakEvenGuard, LiveStylePivotRouter,
    // LiveLaneFanoutPressure, RealizedWalletCompoundingGovernor,
    // Executor.canonical-lane picker …) hit computeLeaderboard with
    // DIFFERENT keys (limit=1500 vs 2500 vs default, partials on/off).
    // Every alternating call missed the cache and triggered a fresh
    // TradeHistoryStore read + StrategyTruthLedger.clean rebuild. In
    // the emergency report that produced 24M STRATEGY_CLEAN_TERMINAL_ROWS
    // ledger runs, ANR frame gaps up to 29s, and cycle times up to 257s.
    // Per-key ConcurrentHashMap gives every distinct caller its own
    // 10-second TTL so a hot per-tick loop can hit its own slot.
    private val leaderboardCacheMap: java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<StrategyMetric>>> = java.util.concurrent.ConcurrentHashMap()
    // V5.0.7411 — a cache hit is a read, not a fresh market event.
    // Preserve cache behavior but emit proof-of-reuse at most once per key/cadence.
    private val cacheHitEmitAt7411 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val CACHE_HIT_EMIT_INTERVAL_MS_7411 = 10_000L
    private fun emitCacheHit7411(key: String, label: String, now: Long = System.currentTimeMillis()) {
        val prior = cacheHitEmitAt7411[key] ?: 0L
        if (now - prior < CACHE_HIT_EMIT_INTERVAL_MS_7411) return
        cacheHitEmitAt7411[key] = now
        try { PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
    }
    @Volatile private var leaderboardCache: List<StrategyMetric> = emptyList()
    @Volatile private var leaderboardCacheMs: Long = 0L
    @Volatile private var leaderboardCacheKey: String = ""
    private const val LEADERBOARD_TTL_MS = 30_000L // V5.0.6417 — 10s→30s: cut cache-miss recompute rate 3× to relieve loop choke

    fun computeLeaderboard(
        environment: String? = null,
        includePartials: Boolean = true,
        limit: Int = 2_500,
    ): List<StrategyMetric> {
        val now = System.currentTimeMillis()
        val key = "${environment ?: ""}|$includePartials|$limit"
        val entry = leaderboardCacheMap[key]
        if (entry != null && (now - entry.first) < LEADERBOARD_TTL_MS) {
            emitCacheHit7411("leaderboard:$key", "STRATEGY_LEADERBOARD_CACHE_HIT_6327", now)
            return entry.second
        }
        val fresh = computeLeaderboardUncached(environment, includePartials, limit)
        leaderboardCacheMap[key] = now to fresh
        // Keep single-slot fields alive for any legacy inspector. Bound
        // the map to prevent unbounded growth if callers ever explode.
        leaderboardCache = fresh
        leaderboardCacheMs = now
        leaderboardCacheKey = key
        if (leaderboardCacheMap.size > 32) {
            try {
                val toDrop = leaderboardCacheMap.entries.sortedBy { it.value.first }.take(leaderboardCacheMap.size - 24)
                for (e in toDrop) leaderboardCacheMap.remove(e.key, e.value)
            } catch (_: Throwable) {}
        }
        try { PipelineHealthCollector.labelInc("STRATEGY_LEADERBOARD_CACHE_MISS_6327") } catch (_: Throwable) {}
        return fresh
    }

    private fun computeLeaderboardUncached(
        environment: String? = null,
        includePartials: Boolean = true,
        limit: Int = 2_500,
    ): List<StrategyMetric> {
        val all = try { TradeHistoryStore.getRecentValidClosedTrades(limit = limit, includePartials = includePartials) } catch (_: Throwable) { emptyList() }
        if (all.isEmpty()) return emptyList()
        val env = environment?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

        val sellsByStrategy: Map<String, List<Trade>> = all
            .asSequence()
            .filter { env == null || it.mode.equals(env, ignoreCase = true) }
            .filter { LearningPnlSanitizer.inspectTrade(it, "StrategyTelemetry", emit = false).ok }
            // V5.9.1043 — also collapse legacy bin names at read time so
            // historical trades recorded before V5.9.1038's choke-point
            // normalization (e.g. BLUE_CHIP) merge with the canonical
            // current names (BLUECHIP). Without this, the leaderboard
            // still shows ghost duplicate bins from old persisted data.
            .groupBy {
                // V5.9.1331 — a blank tradingMode is an unclassified-lane trade, not a
                // distinct "UNKNOWN" strategy. Bin it as STANDARD (the convention used at
                // every other lane-name site) so historical blank-mode rows stop forming a
                // phantom bucket the honest backtest misreads as a losing lane to retire.
                val raw = it.tradingMode.ifBlank { "STANDARD" }
                val norm = try { TradeHistoryStore.normalizeTradeModeName(raw) } catch (_: Throwable) { raw }
                if (norm.isBlank()) "STANDARD" else norm
            }

        // V5.0.8883 — one implementation for every record graded this way (this leaderboard, the crypto twin CryptoTwin8883)
        return sellsByStrategy.map { (strategy, trades) ->
            metricOf8883(strategy, trades.map { Row8883(it.pnlPct, it.pnlSol, it.sol, it.entryCostSol) })
        }
    }

    /** V5.0.8883 — the fields of one closed row the strategy metric reads. */
    internal data class Row8883(val pnlPct: Double, val pnlSol: Double, val sizeSol: Double, val entryCostSol: Double)

    /** V5.0.8883 — the strategy metric of [trades]: the leaderboard's own computation, unchanged, lifted out so a twin record is graded by it. */
    internal fun metricOf8883(strategy: String, trades: List<Row8883>): StrategyMetric {
            // V5.0.7764 — one outcome class for the whole bot (±0.5%).
            val wins = trades.count { com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.classifyReadonly(it.pnlPct) == com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.WIN }
            val losses = trades.count { com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.classifyReadonly(it.pnlPct) == com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.LOSS }
            val scratches = trades.size - wins - losses
            // V5.9.1357 — clamp per-trade pnl% for the EV/mean view so a single
            // feed-artifact outlier (e.g. +1,340,125% from a glitched price tick)
            // can't make a bleeding lane read as a megawinner (the "lie of
            // averages"). totalSolPnl below stays RAW so real SOL accounting is
            // untouched — this only sanitizes the percentage expectancy display.
            // V5.0.6848 §EV_STILL_DECIDED_BY_ONE_ROW — the V5.9.1357 intent above is
            // right, but the implementation did not deliver it. sanePct delegates to
            // LearningPnlSanitizer, whose ceiling is MAX_TRAINABLE_PNL_PCT = 100_000, so
            // a +40,000% feed-artifact row passes through UNCHANGED and still dominates
            // the mean. Operator 5.0.6846 shows the result: UNRESOLVED_OWNER_6741 reports
            // EV=+832.66%/trade on 41W/190L, and EXPRESS previously reported +1434.58%/trade
            // on 1W/25L. Both are bleeding cohorts reading as megawinners — precisely the
            // "lie of averages" this clamp was written to prevent.
            // Second, opposite bias: sanePct returns 0.0 when the sanitizer REJECTS a row,
            // yet that row still counts in trades.size, dragging the mean toward zero.
            // Winsorize each contribution into a realistic band instead. The ceiling
            // matches this file's own stated realism test in saneSol below — "a real meme
            // close cannot net more than ~50x its own deployed size (that is already a
            // +5000% move)" — and -100% is a true total loss. This keeps the field a mean
            // (semantics unchanged for consumers) while removing single-row domination.
            fun sanePct(p: Double): Double =
                if (!p.isFinite()) 0.0 else p.coerceIn(-100.0, LEARNABLE_GAIN_CEILING_PCT_7349)
            val sumPnl = trades.sumOf { sanePct(it.pnlPct) }
            val mean = if (trades.isNotEmpty()) sumPnl / trades.size else 0.0
            val wlDenom = wins + losses
            val wr = if (wlDenom > 0) (wins.toDouble() / wlDenom) * 100.0 else 0.0
            // V5.9.1360 P0.4 — SOL ACCOUNTING SANITY. totalSolPnl was a RAW sum, so
            // a single feed-artifact close (glitched near-zero price → astronomical
            // pnl) produced impossible values like +62,218 SOL that then poisoned
            // tuning/readiness/live-gating. A real meme close cannot net more than
            // ~50x its own deployed size (that is already a +5000% move). Any trade
            // whose |pnlSol| exceeds 50x its position size — or whose size is
            // missing while pnlSol is huge — is excluded from the SOL total used for
            // learning. Counters surface how often this fires.
            fun saneSol(t: Row8883): Double? {
                val p = t.pnlSol
                if (p.isNaN() || p.isInfinite()) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PNL_UNIT_MISMATCH_REJECTED") } catch (_: Throwable) {}
                    return null
                }
                val size = t.sizeSol.takeIf { it > 0.0 } ?: 0.0
                // V5.9.1454 — DUAL-CEILING. The relative size*50 cap is defeated when
                // the SIZE field itself is poisoned (e.g. foreign-domain rows like
                // tokenized Stocks book a USD notional into t.sol, so cap=notional*50
                // is astronomical and a glitched per-trade pnl slips through — that is
                // how Stocks accumulated -12,381 SOL across 82 closes while each row
                // individually passed the relative cap). Add an ABSOLUTE per-close SOL
                // ceiling that does NOT depend on the size field: no single paper/live
                // close in this app deploys more than ~5 SOL, so a >25 SOL single-close
                // swing is physically impossible and must be a feed/unit artifact.
                // A row must pass BOTH ceilings to enter the SOL total.
                // V5.0.8072 — no win cap below the learnable 1,000x (was 50x the size: a real 60x was deleted as an outlier).
                val relCap = if (size > 0.0) size * (LEARNABLE_GAIN_CEILING_PCT_7349 / 100.0) else 5.0
                // V5.0.7349 — was a flat 25 SOL: a real 600x on a 0.4 SOL entry
                // (~240 SOL) was deleted from the lane's SOL total as an artifact.
                // Bounded by the position's own entry cost at the learnable
                // 1,000x multiple, never below the old 25 SOL.
                val entryCost7349 = t.entryCostSol.takeIf { it.isFinite() && it > 0.0 }
                val ABS_CAP_SOL = if (entryCost7349 != null) maxOf(25.0, entryCost7349 * (LEARNABLE_GAIN_CEILING_PCT_7349 / 100.0)) else 25.0
                if (kotlin.math.abs(p) > relCap || kotlin.math.abs(p) > ABS_CAP_SOL) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ACCOUNTING_OUTLIER_NOT_TRAINED") } catch (_: Throwable) {}
                    return null
                }
                return p
            }
            val totalSol = trades.mapNotNull { saneSol(it) }.sum()
            // V5.9.1489 — avg win/loss in % (sanitized like the mean) so the
            // damper can apply the true profit-factor rule instead of raw mean,
            // which a fat take-profit tail skews positive on real bleeders.
            val winPcts = trades.asSequence().map { sanePct(it.pnlPct) }.filter { it >= 0.5 }.toList()
            val lossPcts = trades.asSequence().map { sanePct(it.pnlPct) }.filter { it <= -2.0 }.toList()
            val avgWinPct = if (winPcts.isNotEmpty()) winPcts.sum() / winPcts.size else 0.0
            val avgLossPct = if (lossPcts.isNotEmpty()) lossPcts.sum() / lossPcts.size else 0.0
            return StrategyMetric(
                strategy   = strategy,
                trades     = trades.size,
                wins       = wins,
                losses     = losses,
                scratches  = scratches,
                sumPnlPct  = sumPnl,
                meanPnlPct = mean,
                winRatePct = wr,
                totalSolPnl = totalSol,
                avgWinPct = avgWinPct,
                avgLossPct = avgLossPct,
            )
    }



    // V5.0.6001 — CLEAN LIVE LEADERBOARD CACHE (operator directive:
    // "flip the bot green"). LiveProbabilityEngine.forecast() calls this
    // method on every lane forecast (547 lane_evals per snapshot period
    // → 547 sort-and-dedupe rebuilds of the raw journal). As the journal
    // grows this dominates the bot-loop hot path — 07:17 dump showed
    // max cycle 34s, 15:04 dump showed max cycle 114s (linear-ish
    // growth). Cache with 10s TTL is decision-safe because probability
    // sizing is a slow-moving edge; the raw-journal reality clamp uses
    // its own 15s cache in LiveProbabilityEngine so the two windows
    // stay aligned.
    @Volatile private var cleanLiveLeaderboardCache: List<StrategyMetric> = emptyList()
    // V5.0.6327 — per-key cache mirror of computeLeaderboard so multi-
    // limit callers (1_500 vs 2_500) don't thrash each other.
    private val cleanLiveLeaderboardCacheMap: java.util.concurrent.ConcurrentHashMap<Int, Pair<Long, List<StrategyMetric>>> = java.util.concurrent.ConcurrentHashMap()
    // V5.0.9538 — decision-only twin. A manual/operator close proves what the
    // owner achieved, not what the automatic lane can repeat. Keep it out of
    // the DNA loser escape without changing the operator/accounting board.
    private val automaticCleanLiveLeaderboardCacheMap: java.util.concurrent.ConcurrentHashMap<Int, Pair<Long, List<StrategyMetric>>> = java.util.concurrent.ConcurrentHashMap()
    @Volatile private var cleanLiveLeaderboardCacheMs: Long = 0L
    @Volatile private var cleanLiveLeaderboardCacheLimit: Int = 0
    private const val CLEAN_LIVE_LEADERBOARD_TTL_MS = 30_000L // V5.0.6417 — 10s→30s: cut cache-miss recompute rate 3× to relieve loop choke

    // V5.0.4513 — decision-facing clean live authority. The legacy live
    // leaderboard reads raw close snapshots and sanitizes obvious outliers, but
    // it can still include historical duplicate terminal/recovered/forensic rows
    // that StrategyTruthLedger already knows are not strategy truth. Use this for
    // gate relaxer, live WR floors, and future tuner alignment.
    fun computeCleanLiveTerminalLeaderboard(limit: Int = 2_500): List<StrategyMetric> {
        val now = System.currentTimeMillis()
        // Per-limit cache hit — TTL fresh AND stored under the same limit.
        val entry = cleanLiveLeaderboardCacheMap[limit]
        if (entry != null && (now - entry.first) < CLEAN_LIVE_LEADERBOARD_TTL_MS) {
            emitCacheHit7411("live:$limit:exact", "STRATEGY_CLEAN_LIVE_LEADERBOARD_CACHE_HIT_6327", now)
            return entry.second
        }
        // Cross-limit reuse: a fresh larger-limit entry can satisfy a smaller
        // request without recomputing.
        val larger = cleanLiveLeaderboardCacheMap.entries.firstOrNull {
            it.key >= limit && (now - it.value.first) < CLEAN_LIVE_LEADERBOARD_TTL_MS
        }?.value
        if (larger != null) {
            emitCacheHit7411("live:$limit:larger", "STRATEGY_CLEAN_LIVE_LEADERBOARD_CACHE_HIT_6327", now)
            return larger.second
        }
        // V5.0.6875 — this path fetches SELL+PARTIAL_SELL rows on purpose: it is the
        // MONEY view, and a partial sell moves real cash, so it must be counted here
        // even though it is not a terminal close. (The filter below then keeps only
        // terminal live SELLs for the clean-expectancy board; the raw fetch stays
        // inclusive because StrategyTruthLedger.clean needs the full row set to
        // reconcile a position's rungs against its close.) The expectancy surfaces —
        // computeLeaderboard's callers, winners(), bleeders(), formatForPipelineDump —
        // are the ones that must NOT count partials as trades.
        val raw = try { TradeHistoryStore.getRecentValidClosedTradesRaw(limit = limit, includePartials = true) } catch (_: Throwable) { emptyList() }
        val cleanRows = try { StrategyTruthLedger.clean(raw, limit).rows } catch (_: Throwable) { raw }
            .filter { it.mode.equals("live", true) && it.side.equals("SELL", true) }
        val result = cleanTerminalMetrics9538(cleanRows)
        cleanLiveLeaderboardCache = result
        cleanLiveLeaderboardCacheMs = now
        cleanLiveLeaderboardCacheLimit = limit
        cleanLiveLeaderboardCacheMap[limit] = now to result
        if (cleanLiveLeaderboardCacheMap.size > 16) {
            try {
                val toDrop = cleanLiveLeaderboardCacheMap.entries.sortedBy { it.value.first }.take(cleanLiveLeaderboardCacheMap.size - 12)
                for (e in toDrop) cleanLiveLeaderboardCacheMap.remove(e.key, e.value)
            } catch (_: Throwable) {}
        }
        try { PipelineHealthCollector.labelInc("STRATEGY_CLEAN_LIVE_LEADERBOARD_CACHE_MISS_6327") } catch (_: Throwable) {}
        return result
    }

    /**
     * V5.0.9538 — repeatable automatic lane evidence for decision-facing DNA.
     *
     * The general clean-LIVE board intentionally includes manual closes for
     * accounting and operator reporting. It must not excuse a setup with a
     * proved automatic loss record: an operator sale is not evidence that the
     * bot's own stop/profit path can reproduce the result. This keeps only
     * clean, terminal LIVE rows whose original and normalized reasons are both
     * non-manual. PAPER, partials and shadow rows were already excluded by the
     * clean terminal boundary above.
     */
    fun computeAutomaticCleanLiveTerminalLeaderboard(limit: Int = 2_500): List<StrategyMetric> {
        val now = System.currentTimeMillis()
        val entry = automaticCleanLiveLeaderboardCacheMap[limit]
        if (entry != null && (now - entry.first) < CLEAN_LIVE_LEADERBOARD_TTL_MS) {
            emitCacheHit7411("live-auto:$limit:exact", "STRATEGY_AUTOMATIC_CLEAN_LIVE_CACHE_HIT_9538", now)
            return entry.second
        }
        val larger = automaticCleanLiveLeaderboardCacheMap.entries.firstOrNull {
            it.key >= limit && (now - it.value.first) < CLEAN_LIVE_LEADERBOARD_TTL_MS
        }?.value
        if (larger != null) {
            emitCacheHit7411("live-auto:$limit:larger", "STRATEGY_AUTOMATIC_CLEAN_LIVE_CACHE_HIT_9538", now)
            return larger.second
        }
        val raw = try {
            TradeHistoryStore.getRecentValidClosedTradesRaw(limit = limit, includePartials = true)
        } catch (_: Throwable) { emptyList() }
        val cleanRows = try { StrategyTruthLedger.clean(raw, limit).rows } catch (_: Throwable) { raw }
            .filter { automaticCleanLiveTerminalRow9538(it) }
        val result = cleanTerminalMetrics9538(cleanRows)
        automaticCleanLiveLeaderboardCacheMap[limit] = now to result
        if (automaticCleanLiveLeaderboardCacheMap.size > 16) {
            try {
                val toDrop = automaticCleanLiveLeaderboardCacheMap.entries.sortedBy { it.value.first }
                    .take(automaticCleanLiveLeaderboardCacheMap.size - 12)
                for (e in toDrop) automaticCleanLiveLeaderboardCacheMap.remove(e.key, e.value)
            } catch (_: Throwable) {}
        }
        try { PipelineHealthCollector.labelInc("STRATEGY_AUTOMATIC_CLEAN_LIVE_CACHE_MISS_9538") } catch (_: Throwable) {}
        return result
    }

    internal fun automaticCleanLiveTerminalRow9538(t: Trade): Boolean =
        t.mode.equals("live", true) && t.side.equals("SELL", true) &&
            !com.lifecyclebot.engine.truth.ExitEvidence9483.manual(t.originalExitReason) &&
            !com.lifecyclebot.engine.truth.ExitEvidence9483.manual(t.reason)

    private fun cleanTerminalMetrics9538(cleanRows: List<Trade>): List<StrategyMetric> =
        if (cleanRows.isEmpty()) emptyList() else cleanRows
            .groupBy {
                val rawMode = it.tradingMode.ifBlank { "STANDARD" }
                val norm = try { TradeHistoryStore.normalizeTradeModeName(rawMode) } catch (_: Throwable) { rawMode }
                if (norm.isBlank()) "STANDARD" else norm
            }
            .map { (strategy, trades) ->
                fun rowPnlSol(t: Trade): Double = t.netPnlSol.takeIf { it != 0.0 } ?: t.pnlSol
                // V5.0.6848 — same winsorization as computeLeaderboardUncached above; see
                // the rationale there. Duplicated formula, duplicated defect.
                fun sanePct(p: Double): Double =
                    if (!p.isFinite()) 0.0 else p.coerceIn(-100.0, LEARNABLE_GAIN_CEILING_PCT_7349)
                val wins = trades.count { rowPnlSol(it) > 0.0 }
                val losses = trades.count { rowPnlSol(it) < 0.0 }
                val scratches = trades.size - wins - losses
                val sumPnlPct = trades.sumOf { sanePct(it.pnlPct) }
                // V5.0.7184 — notional weighted, not trade-count weighted.
                // sumPnlPct is kept unchanged for report continuity.
                val meanPnlPct = notionalWeightedMeanPct7184(trades)
                val wlDenom = wins + losses
                val wr = if (wlDenom > 0) wins * 100.0 / wlDenom else 0.0
                val totalSol = trades.sumOf { rowPnlSol(it) }
                val winPcts = trades.asSequence().map { sanePct(it.pnlPct) }.filter { it >= 0.5 }.toList()
                val lossPcts = trades.asSequence().map { sanePct(it.pnlPct) }.filter { it <= -2.0 }.toList()
                StrategyMetric(
                    strategy = strategy,
                    trades = trades.size,
                    wins = wins,
                    losses = losses,
                    scratches = scratches,
                    sumPnlPct = sumPnlPct,
                    meanPnlPct = meanPnlPct,
                    winRatePct = wr,
                    totalSolPnl = totalSol,
                    avgWinPct = if (winPcts.isNotEmpty()) winPcts.sum() / winPcts.size else 0.0,
                    avgLossPct = if (lossPcts.isNotEmpty()) lossPcts.sum() / lossPcts.size else 0.0,
                )
            }

    /** Decision-facing live authority: LIVE terminal SELL rows only, no partials, no paper. */
    fun computeLiveTerminalLeaderboard(limit: Int = 2_500): List<StrategyMetric> =
        computeLeaderboard(environment = "live", includePartials = false, limit = limit)

    // V5.0.6079 — decision-facing PAPER authority for paper mode only.
    // Paper must compound and learn while the operator is testing. This mirrors
    // clean-live StrategyTruthLedger hygiene, but keeps the environment boundary
    // explicit so paper evidence never authorizes LIVE sizing.
    // V5.0.7346 §THE_PAPER_BOARD_HAD_NO_CACHE_AT_ALL.
    //
    // The clean-LIVE board has been cached since 6001; this paper twin never
    // was, and in paper mode LiveProbabilityEngine.laneSnapshots() — read by
    // FDG, Executor (5 sites), the order-size resolver, the oracle, lane
    // capital fairness, learned admission, entry authority, the permit, the
    // cold-streak damper and the regime detector — rebuilt it from the journal
    // on every call: copy up to 10k rows, canonicalise each, clean, group.
    // Reused only while the journal is unchanged (journalRevision7343) AND for
    // at most 10s, the tolerance StrategyTruthLedger.clean already applies to
    // its own inputs, so quarantine changes are seen no later than today. A
    // board built on the main thread is never kept: that read can be a stale
    // single-slot cache or empty.
    private class PaperBoardEntry7346(val rev: Long, val stampMs: Long, val board: List<StrategyMetric>)
    private val paperBoardCache7346 = java.util.concurrent.ConcurrentHashMap<Int, PaperBoardEntry7346>()
    private const val PAPER_BOARD_MAX_AGE_MS_7346 = 10_000L

    private val paperBoardReads9067 = PaperBoardReads9067<List<StrategyMetric>>()

    fun computeCleanPaperTerminalLeaderboard(limit: Int = 2_500): List<StrategyMetric> {
        val now7346 = System.currentTimeMillis()
        val rev7346 = try { TradeHistoryStore.journalRevision7343() } catch (_: Throwable) { -1L }
        fun fresh(): List<StrategyMetric>? {
            val hit = paperBoardCache7346[limit] ?: return null
            if (rev7346 < 0L || hit.rev != rev7346 || now7346 - hit.stampMs >= PAPER_BOARD_MAX_AGE_MS_7346) return null
            emitCacheHit7411("paper:$limit", "STRATEGY_CLEAN_PAPER_BOARD_REUSED_7346", now7346)
            return hit.board
        }
        fresh()?.let { return it }
        val onMain = try { android.os.Looper.myLooper() == android.os.Looper.getMainLooper() } catch (_: Throwable) { false }
        if (onMain || rev7346 < 0L) return computeCleanPaperTerminalLeaderboardUncached7346(limit)
        return paperBoardReads9067.read(limit, rev7346) {
            fresh() ?: computeCleanPaperTerminalLeaderboardUncached7346(limit).also { board ->
                if (TradeHistoryStore.journalRevision7343() == rev7346)
                    paperBoardCache7346[limit] = PaperBoardEntry7346(rev7346, now7346, board)
            }
        }
    }

    private fun computeCleanPaperTerminalLeaderboardUncached7346(limit: Int): List<StrategyMetric> {
        val raw = try { TradeHistoryStore.getRecentValidClosedTradesRaw(limit = limit, includePartials = true) } catch (_: Throwable) { emptyList() }
        val cleanRows = try { StrategyTruthLedger.clean(raw, limit).rows } catch (_: Throwable) { raw }
            .filter { it.mode.equals("paper", true) && it.side.equals("SELL", true) }
        return if (cleanRows.isEmpty()) emptyList() else cleanRows
            .groupBy {
                val rawMode = it.tradingMode.ifBlank { "STANDARD" }
                val norm = try { TradeHistoryStore.normalizeTradeModeName(rawMode) } catch (_: Throwable) { rawMode }
                if (norm.isBlank()) "STANDARD" else norm
            }
            .map { (strategy, trades) ->
                fun rowPnlSol(t: Trade): Double = t.netPnlSol.takeIf { it != 0.0 } ?: t.pnlSol
                // V5.0.6848 — same winsorization as computeLeaderboardUncached above; see
                // the rationale there. This is the leaderboard LaneExpectancyDamper reads,
                // so an outlier-dominated mean here mis-ranks lanes for sizing, for the
                // 6838 admission floor and for the 6841 election priority.
                fun sanePct(p: Double): Double =
                    if (!p.isFinite()) 0.0 else p.coerceIn(-100.0, LEARNABLE_GAIN_CEILING_PCT_7349)
                // Preserve input order separately for every reduction. The paper board used eight
                // traversals and boxed both tails while the journal was being restored.
                var wins = 0
                var losses = 0
                var sumPnlPct = 0.0
                var totalSol = 0.0
                var weighted = 0.0
                var weightSum = 0.0
                var winSum = 0.0
                var lossSum = 0.0
                var winCount = 0
                var lossCount = 0
                for (trade in trades) {
                    val sol = rowPnlSol(trade)
                    val pct = sanePct(trade.pnlPct)
                    val weight = rowNotionalSol7184(trade)
                    if (sol > 0.0) wins++ else if (sol < 0.0) losses++
                    sumPnlPct += pct
                    totalSol += sol
                    weightSum += weight
                    weighted += pct * weight
                    if (pct >= 0.5) { winSum += pct; winCount++ }
                    if (pct <= -2.0) { lossSum += pct; lossCount++ }
                }
                val scratches = trades.size - wins - losses
                val meanPnlPct = if (weightSum.isFinite() && weightSum > 0.0) weighted / weightSum else sumPnlPct / trades.size
                val wlDenom = wins + losses
                val wr = if (wlDenom > 0) wins * 100.0 / wlDenom else 0.0
                StrategyMetric(
                    strategy = strategy,
                    trades = trades.size,
                    wins = wins,
                    losses = losses,
                    scratches = scratches,
                    sumPnlPct = sumPnlPct,
                    meanPnlPct = meanPnlPct,
                    winRatePct = wr,
                    totalSolPnl = totalSol,
                    avgWinPct = if (winCount > 0) winSum / winCount else 0.0,
                    avgLossPct = if (lossCount > 0) lossSum / lossCount else 0.0,
                )
            }
    }

    /** Paper-only report/audit view. Paper may propose hypotheses, not live authority. */
    fun computePaperTerminalLeaderboard(limit: Int = 2_500): List<StrategyMetric> =
        computeLeaderboard(environment = "paper", includePartials = false, limit = limit)

    /** Live terminal close count used by LiveMaturityAuthority; never counts paper or partials. */
    fun liveTerminalCloseCount(limit: Int = 10_000): Int = LiveMaturityAuthority.liveTerminalCloseCount(limit)

    /**
     * V5.0.6875 §PARTIAL_SELLS_WERE_BEING_COUNTED_AS_TRADES_BY_A_DECISION_PATH —
     * winners() and bleeders() called computeLeaderboard() with its defaults, which
     * are `includePartials = true`. Every other DECISION consumer of that leaderboard
     * passes false: LiveProbabilityEngine:167/285, Executor:15599/15701,
     * LosingPatternMemory:84, LiveStylePivotRouter:123, StrategyHypothesisEngine:443.
     *
     * winners() is a decision path too. CompoundGrowthMentality:167 reads it as
     * `winners(10).any { it.trades >= 40 && it.winRatePct >= 55.0 && it.totalSolPnl > 0.0 }`
     * and a true result grants a 1.15x compound press boost in reclaim mode.
     *
     * Counting partials breaks both halves of that test. A position laddered out in
     * three rungs contributes three rows, so thirteen real positions clear the
     * `trades >= 40` bar — and the rows are biased toward wins by construction,
     * because you ladder out INTO strength, so profit rungs are over-represented
     * and losses tend to arrive as a single terminal close. The boost could be
     * earned by partial-sell bookkeeping rather than by forty terminal closes at
     * 55%.
     *
     * Both now match the rest of the decision surface: terminal closes only.
     */
    fun winners(n: Int = 5): List<StrategyMetric> =
        computeLeaderboard(includePartials = false)
            .filter { it.isStatisticallyMeaningful }
            .sortedByDescending { it.meanPnlPct }
            .take(n)

    /** Bottom-N by mean PnL%, same statistical-meaning filter. */
    fun bleeders(n: Int = 5): List<StrategyMetric> =
        computeLeaderboard(includePartials = false)
            .filter { it.isStatisticallyMeaningful }
            .sortedBy { it.meanPnlPct }
            .take(n)

    // ───────────────────────────────────────────────────────────────────
    // V5.9.1053 — NO AUTO-DISABLE. Operator directive:
    // "no strategies should be permanently disabled. we are meant to help
    // anything lagging to learn better. any issue like this is meant to
    // be self healed."
    //
    // isDisabled() always returns false. BrainConsensusGate may still
    // emit a SOFT advisory when a strategy is bleeding, but it can never
    // produce a HARD_BLOCK via this path. The strategy keeps running,
    // keeps collecting samples, and self-heals as WR improves.
    //
    // clearDisabled() and clearDisabledIfInsufficient() are kept as no-ops
    // so existing call sites compile without changes.
    // ───────────────────────────────────────────────────────────────────

    /** Always returns false — no strategy is ever auto-disabled. */
    fun isDisabled(strategy: String): Boolean = false

    /** Always returns empty — nothing is disabled. */
    fun getDisabled(): Set<String> = emptySet()

    /** No-op — nothing to clear. */
    fun clearDisabled() {}

    /** No-op — nothing to clear. */
    fun clearDisabledIfInsufficient(minTrades: Int) {}


    /**
     * Format a compact human-readable block for embedding in the pipeline
     * health dump. Returns an empty string when there isn't enough data
     * to be useful (so the dump doesn't sprout an empty header at boot).
     */
    fun formatForPipelineDump(): String {
        // V5.0.6875 — terminal rows only. V5.0.9538: this is intentionally a
        // mixed-mode operator/accounting view; it is not the automatic LIVE
        // authority, which uses computeAutomaticCleanLiveTerminalLeaderboard.
        val all = computeLeaderboard(includePartials = false)
        val meaningful = all.filter { it.isStatisticallyMeaningful }
        if (meaningful.isEmpty()) return ""

        val sb = StringBuilder()
        sb.append("\n===== Strategy expectancy (V5.9.806) =====\n")
        sb.append("  (terminal SELL closes only, ≥5 trainable, sorted by mean PnL% — mixed-mode operator/accounting view)\n\n")

        val winners = meaningful.sortedByDescending { it.meanPnlPct }.take(5)
        sb.append("  Top 5 winners:\n")
        for (m in winners) {
            sb.append(
                "    %-22s n=%-4d W/L/S=%d/%d/%d  WR=%5.1f%%  EV=%+6.2f%%/trade  PnL=%+.4f SOL\n".format(
                    m.strategy.take(22), m.trades, m.wins, m.losses, m.scratches,
                    m.winRatePct, m.meanPnlPct, m.totalSolPnl,
                )
            )
        }

        val bleeders = meaningful.sortedBy { it.meanPnlPct }.take(5)
        sb.append("\n  Bottom 5 bleeders:\n")
        for (m in bleeders) {
            sb.append(
                "    %-22s n=%-4d W/L/S=%d/%d/%d  WR=%5.1f%%  EV=%+6.2f%%/trade  PnL=%+.4f SOL\n".format(
                    m.strategy.take(22), m.trades, m.wins, m.losses, m.scratches,
                    m.winRatePct, m.meanPnlPct, m.totalSolPnl,
                )
            )
        }

        sb.append("\n  Note: read-only telemetry. No strategy is auto-disabled — operator decides what to retire.\n")
        // V5.9.1048 — bin glossary clarifier. Operator V5.9.1047 dump
        // flagged STANDARD lane (n=32 WR=100% +207%/trade) as
        // suspicious-good. STANDARD is the default tradingMode assigned
        // when a trade has no specific lane affinity (TokenMemory.kt
        // fallback) — typically high-quality v3 entries that don't fit
        // a curated bucket. The 100% WR is partly survivor-bias: many
        // STANDARD candidates get auto-promoted to a specific lane mid-
        // trade and get re-classified, leaving only the cleanest setups
        // in the bin. Treat it as a "clean V3" tier, not a separate
        // strategy to scale.
        sb.append("  Bin glossary: STANDARD=V3 default (no lane affinity)  ·  BLUECHIP/SHITCOIN/MOONSHOT/etc=lane-specific  ·  CASHGEN/TREASURY=lifecycle exits\n")

        // V5.9.1053: no auto-disable — strategies self-heal via learning

        return sb.toString()
    }
}

/** Concurrent workers share an exact journal read. A worker holding another lock can still make progress. */
internal class PaperBoardReads9067<T> {
    private val active = java.util.concurrent.ConcurrentHashMap<Pair<Int, Long>, java.util.concurrent.FutureTask<T>>()

    fun read(limit: Int, revision: Long, build: () -> T): T {
        val key = limit to revision
        val task = java.util.concurrent.FutureTask(java.util.concurrent.Callable { build() })
        val other = active.putIfAbsent(key, task)
        if (other != null) {
            // The leaderboard calls into other stores. Never wait indefinitely behind their locks.
            try { return other.get(500, java.util.concurrent.TimeUnit.MILLISECONDS) }
            catch (_: java.util.concurrent.TimeoutException) { return build() }
            catch (e: java.util.concurrent.ExecutionException) { throw (e.cause ?: e) }
        }
        try {
            task.run()
            return try { task.get() } catch (e: java.util.concurrent.ExecutionException) { throw (e.cause ?: e) }
        } finally {
            active.remove(key, task)
        }
    }
}
