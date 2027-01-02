package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState

/**
 * V5.0.8140 — runtime readings for [LaneAgeLiquidityScope8140] (the pure rule).
 *
 * Age: chain truth from CanonicalTokenBirthTime7440 (token-meta creation, pump.fun create
 * event, first pool creation — never watchlist insertion); unresolved births are requested
 * from TokenBirthHydrator7441 by that authority. Liquidity: LiquidityTruth8037 (curve
 * account, on-chain vaults, tick, token map), then Raydium's own TVL for a non-pump mint
 * (RaydiumMintPools8128, cached, never blocking). Nothing here estimates a number: an
 * unread pool stays 0 and DEFERS.
 *
 * Every refusal / deferral counts a label naming the gate and the lane.
 */
object LaneAgeLiquidityTruth8140 {

    // V5.0.9467 — an endpoint-band statistic is a proposal for an established lane's learned door.
    // It is not current pool depth or a completed lane exit. Keep the exact decision observation
    // attached until the existing per-coin path book can qualify that proposal.
    internal val LEARNED_LIQ_LANES_9467 = setOf("QUALITY", "BLUECHIP", "DIP_HUNTER")
    internal const val SOLANA_SPOT_9467 = "SOLANA_SPOT"
    internal const val LEARNED_LIQ_CONTEXT_AGE_MS_9467 = 5_000L
    // Qualification freshness only; the physical safety owner still validates its selected venue.
    internal const val LEARNED_LIQ_OBSERVATION_AGE_MS_9467 = 120_000L

    data class LearnedContext9467(
        val mint: String, val lane: String, val mode: String, val market: String, val setup: String,
        val liquidityUsd: Double, val liquidityObservedAtMs: Long, val liquiditySource: String,
        val liquidityRank: Int, val evaluatedAtMs: Long, val recipe: String,
    )

    /** A current caller supplies its fired setup, never a prior cached opinion or an exit-style name. */
    internal fun learnedContext9467(ts: TokenState, lane: String, setup: String?, nowMs: Long,
                                    mode: String = com.lifecyclebot.engine.truth.PerCoinTruth9256.currentRecordMode9325()): LearnedContext9467? {
        val l = LaneAgeLiquidityScope8140.canonical8140(lane)
        if (l !in LEARNED_LIQ_LANES_9467 || setup.isNullOrBlank() ||
            SpecialistBrainBridge7542.cryptoDeskIdentity8549(ts.mint, ts.lastPriceSource)) return null
        val fact = com.lifecyclebot.engine.truth.TokenFacts.fact(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.LIQUIDITY_USD) ?: return null
        val recipe = com.lifecyclebot.engine.truth.PerCoinTruth9256.liquidityRecipe9467(l) ?: return null
        val context = LearnedContext9467(ts.mint, l, mode, SOLANA_SPOT_9467, setup,
            fact.value, fact.observedAtMs, fact.source, fact.rank, nowMs, recipe)
        return context.takeIf { learnedContextProblem9467(it, ts.mint, l, ts.lastLiquidityUsd, nowMs, mode) == null }
    }

    /** Pure identity/currentness check. Failure makes only the learned negative advisory. */
    internal fun learnedContextProblem9467(context: LearnedContext9467?, mint: String?, lane: String,
                                           liquidityUsd: Double, nowMs: Long, mode: String): String? {
        val c = context ?: return "MISSING_CONTEXT"
        if (mint == null || c.mint != mint || !com.lifecyclebot.engine.truth.FormingRunProof9302.fullMint(mint)) return "MINT"
        if (c.lane != lane || lane !in LEARNED_LIQ_LANES_9467) return "LANE"
        if (c.market != SOLANA_SPOT_9467) return "MARKET"
        if (mode !in setOf("LIVE", "PAPER", "SHADOW") || c.mode != mode) return "MODE"
        if (c.setup.isBlank() || c.setup.uppercase() in setOf("UNKNOWN", "NONE", "NO_SETUP", "NO_TRIGGER") ||
            c.setup != c.setup.substringBefore(';').substringBefore('#').trim()) return "SETUP"
        if (c.evaluatedAtMs <= 0L || nowMs - c.evaluatedAtMs !in 0L..LEARNED_LIQ_CONTEXT_AGE_MS_9467) return "DECISION_CLOCK"
        if (!liquidityUsd.isFinite() || liquidityUsd <= 0.0 || c.liquidityUsd != liquidityUsd) return "LIQUIDITY"
        if (c.liquidityObservedAtMs <= 0L || nowMs - c.liquidityObservedAtMs !in 0L..LEARNED_LIQ_OBSERVATION_AGE_MS_9467) return "OBSERVATION_CLOCK"
        if (c.liquiditySource.isBlank() || c.liquidityRank !in
            com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER..com.lifecyclebot.engine.truth.TokenFacts.Rank.CHAIN) return "OBSERVATION_SOURCE"
        if (c.recipe != com.lifecyclebot.engine.truth.PerCoinTruth9256.liquidityRecipe9467(lane)) return "RECIPE"
        return null
    }

    private fun count8140(label: String) {
        try { PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {}
    }

    /**
     * V5.0.8144 — bounded deferral episodes. An unread pool / unresolved birth deferred on every evaluation for as long
     * as the candidate stayed watched (an unbounded loop with no outcome). Each mint now defers for at most
     * [DEFER_BUDGET_MS_8144]; past that the deferral becomes a named terminal for [TERMINAL_REST_MS_8144] (still a
     * refusal — never an approval), then a fresh bounded episode may start. Arriving data ends the episode at once.
     */
    private const val DEFER_BUDGET_MS_8144 = 3 * 60_000L
    private const val TERMINAL_REST_MS_8144 = 10 * 60_000L
    private val liqDeferral8144 = ProofDataDeferral8144(DEFER_BUDGET_MS_8144, TERMINAL_REST_MS_8144)
    private val birthDeferral8144 = ProofDataDeferral8144(DEFER_BUDGET_MS_8144, TERMINAL_REST_MS_8144)

    /** Pure: the V3 reason for an unread pool at deferral [step]. Neither reason is ZERO_LIQUIDITY (no quarantine). */
    fun v3LiquidityReason8144(step: ProofDataDeferral8144.Step8144): String =
        if (step == ProofDataDeferral8144.Step8144.TERMINAL) "LIQ_UNHYDRATED_TERMINAL_8144" else "LIQ_UNHYDRATED_DEFER_8140"

    fun deferralLine8144(): String =
        "deferrals8144 liq[terminals=${liqDeferral8144.terminals8144()} open=${liqDeferral8144.size8144()}] " +
            "birth[terminals=${birthDeferral8144.terminals8144()} open=${birthDeferral8144.size8144()}] " +
            (try { IntakeUnknownTruth8418.statusLine8418() } catch (_: Throwable) { "intake8418[unavailable]" })   // V5.0.8418

    /** Resolved chain-birth age in minutes; null while the birth is unresolved. */
    private fun chainAgeMinutes8140(ts: TokenState): Double? = try {
        com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts)
    } catch (_: Throwable) { null }

    /**
     * V5.0.8144 — a proven LOWER BOUND of the chain age (minutes) while the birth is unresolved: the oldest successful
     * signature already read from the mint's history, or the bot's own first sighting (AdmissionBirth8144). Never the
     * age itself; null when nothing proves one.
     */
    private fun provenMinAgeMinutes8144(ts: TokenState): Double? = try {
        com.lifecyclebot.engine.truth.AdmissionBirth8144.provenMinAgeMs8144(ts)?.div(60_000.0)
    } catch (_: Throwable) { null }

    /** Resolved chain-birth age in whole seconds; null while unresolved. */
    fun chainAgeSecs8140(ts: TokenState): Long? = chainAgeMinutes8140(ts)?.let { (it * 60.0).toLong() }

    /**
     * Established-lane age input: the lane's own lower-bound reading (watchlist / candle span)
     * raised to chain truth, so a chain-old token the bot just discovered is not "too new".
     */
    fun establishedAgeMinutes8140(ts: TokenState, laneMinutes: Double): Double {
        val seen = if (laneMinutes.isFinite() && laneMinutes >= 0.0) laneMinutes else null
        // V5.0.8144 — a proven lower bound of the chain age is one more lower bound (the older reading wins).
        val bound = provenMinAgeMinutes8144(ts)
        val seenOrBound = if (seen != null && bound != null) maxOf(seen, bound) else seen ?: bound
        return LaneAgeLiquidityScope8140.laneAgeMinutes8140("QUALITY", chainAgeMinutes8140(ts), seenOrBound) ?: 0.0
    }

    /** Launch-lane age input: chain truth, else [fallbackMinutes] (entry is then held by [launchLaneAgeBlocked8140]). */
    fun launchAgeMinutesOr8140(ts: TokenState, fallbackMinutes: Double): Double =
        LaneAgeLiquidityScope8140.laneAgeMinutes8140("SHITCOIN", chainAgeMinutes8140(ts), null) ?: fallbackMinutes

    /**
     * True when a launch lane must not take [ts] on age: past V3's launch window on TRUE age
     * (refuse), or true age not yet known (defer). Always false for an established lane.
     */
    fun launchLaneAgeBlocked8140(ts: TokenState, lane: String): Boolean {
        val window = try {
            com.lifecyclebot.v3.V3EngineManager.launchAgeWindowMinutes8140()
        } catch (_: Throwable) { 360.0 }
        val age = chainAgeMinutes8140(ts)
        // V5.0.8144 — unknown defers, but a proven lower bound past the window refuses (old, not unknown).
        val bound8418 = if (age == null) provenMinAgeMinutes8144(ts) else null
        val v = LaneAgeLiquidityScope8140.ageVerdictBounded8144(lane, age, bound8418, window)
        if (age != null) birthDeferral8144.resolved8144(ts.mint)
        if (!v.blocksEntry) return false
        count8140(v.label)
        // V5.0.8144 — a birth that stays unresolved past the deferral budget is a named terminal (still blocked).
        if (v.outcome == LaneAgeLiquidityScope8140.Outcome8140.DEFER &&
            birthDeferral8144.step8144(ts.mint, System.currentTimeMillis()) == ProofDataDeferral8144.Step8144.TERMINAL
        ) count8140("LANE_AGE_BIRTH_UNRESOLVED_TERMINAL_8144")
        try {
            ForensicLogger.lifecycle(
                v.label,
                // V5.0.8418 — trueAgeMin=-1 is the UNRESOLVED exact birth; a refusal then rests on the proven lower bound
                // named here (a witnessed sighting / signature / pool older than the window), never on the unknown itself.
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} trueAgeMin=${age?.toInt() ?: -1} " +
                    "provenMinAgeMin8418=${bound8418?.toInt() ?: -1} boundSource8418=${if (bound8418 == null) "-" else (try { com.lifecyclebot.engine.truth.AdmissionBirth8144.readFor8144(ts).source } catch (_: Throwable) { "?" })} " +
                    "windowMin=${window.toInt()} action=${if (v.outcome == LaneAgeLiquidityScope8140.Outcome8140.DEFER) "defer_birth_hydrating" else "refuse_past_launch_window"}",
            )
        } catch (_: Throwable) {}
        return true
    }

    /**
     * The liquidity a decision should read for [ts]: LiquidityTruth8037 first, then Raydium's
     * own pool TVL for a non-pump mint whose tick is still unread (filled into the tick, as
     * LiquidityTruth8037 does). 0.0 means unknown, never "low".
     */
    private fun laneLiquidityUsd8140(ts: TokenState): Double {
        val hydrated = try {
            com.lifecyclebot.engine.truth.LiquidityTruth8037.hydrate8037(ts)
        } catch (_: Throwable) { ts.lastLiquidityUsd }
        if (hydrated.isFinite() && hydrated > 0.0) return hydrated
        if (ts.mint.isBlank()) return 0.0
        val pump = try { com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(ts.mint) } catch (_: Throwable) { false }
        if (pump) return 0.0
        val tvl = try {
            com.lifecyclebot.network.RaydiumMintPools8128.standInLiquidity8128(
                0.0, com.lifecyclebot.network.RaydiumMintPools8128.cached8128(ts.mint),
            )
        } catch (_: Throwable) { 0.0 }
        if (!(tvl.isFinite() && tvl > 0.0)) return 0.0
        if (!(ts.lastLiquidityUsd > 0.0)) {
            HydrationReeval8343.writeTick8345(ts, tvl, "RAYDIUM_TVL_8128", com.lifecyclebot.engine.truth.TokenFacts.Rank.AGGREGATE)  // V5.0.8345 — a first fill resumes the deferred hand-off task
            count8140("LANE_LIQ_RAYDIUM_TVL_FILLED_8140")
        }
        return tvl
    }

    /**
     * V3 trunk: hydrate first; when the pool is still unread and the token map has NOT proven
     * a true zero, defer (V3 reason LIQ_UNHYDRATED_DEFER_8140 — not ZERO_LIQUIDITY, which the
     * ShitCoin path's REJECTED_FATAL_V3 hook would quarantine). null = proceed; a proven zero
     * proceeds so EligibilityGate's ZERO_LIQUIDITY still stands.
     */
    fun v3LiquidityDeferReason8140(ts: TokenState): String? {
        return try {
            if (laneLiquidityUsd8140(ts) > 0.0) { liqDeferral8144.resolved8144(ts.mint); return null }
            val hardZero = try { TokenMapAuthority.liquidityVerdict(ts).hardZero } catch (_: Throwable) { false }
            if (hardZero) { liqDeferral8144.resolved8144(ts.mint); return null }
            // V5.0.8144 — bounded: past the budget the deferral is named terminal instead of looping on every evaluation.
            val step8144 = liqDeferral8144.step8144(ts.mint, System.currentTimeMillis())
            if (step8144 == ProofDataDeferral8144.Step8144.TERMINAL) {
                count8140("V3_LIQ_UNHYDRATED_TERMINAL_8144")
                return v3LiquidityReason8144(step8144)
            }
            count8140("V3_LIQ_UNHYDRATED_DEFER_8140")
            "LIQ_UNHYDRATED_DEFER_8140"
        } catch (_: Throwable) { null }
    }

    /**
     * A lane scorer's liquidity floor, lane-scoped and truthful: unknown -> the DEFER label;
     * a real reading below the lane's floor (LIVE: never below the exit-safe floor) -> the
     * REFUSE label with the reading; else null (the scorer continues).
     */
    fun laneLiquidityRefusal8140(lane: String, liquidityUsd: Double, laneFloorUsd: Double,
                                 learnedContext9467: LearnedContext9467? = null, mint9467: String? = null): String? {
        val live = try { RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }
        val v = LaneAgeLiquidityScope8140.liquidityVerdict8140(lane, liquidityUsd, laneFloorUsd, live)
        // V5.0.8539 — the floor is learnt and unlearnt from the lane's own record in this liquidity band (LearnedLiquidityFloor8539).
        val belowLiveExitFloor = live && liquidityUsd < LaneAgeLiquidityScope8140.EXIT_SAFE_HARD_FLOOR_USD_8140
        if (v.outcome != LaneAgeLiquidityScope8140.Outcome8140.DEFER && !belowLiveExitFloor) {
            val l = LaneAgeLiquidityScope8140.canonical8140(lane)
            val band = try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.liqBandStat8539(l, liquidityUsd) } catch (_: Throwable) { null }
            when (LearnedLiquidityFloor8539.call(band?.n60 ?: 0, band?.meanNet60Pct ?: Double.NaN, band?.stderr60Pct ?: Double.NaN)) {
                LearnedLiquidityFloor8539.Call.OPEN -> if (v.outcome == LaneAgeLiquidityScope8140.Outcome8140.REFUSE) {
                    count8140("LANE_LIQ_FLOOR_LEARNED_OPEN_8539_$l"); return null
                }
                LearnedLiquidityFloor8539.Call.CLOSE -> if (v.outcome == LaneAgeLiquidityScope8140.Outcome8140.PASS) {
                    // V5.0.8600 §A_FAT_TAIL_LANE_IS_NOT_JUDGED_BY_ITS_AVERAGE — the launch / curve lanes (CURVE_FLOOR_LANES_8319:
                    // SHITCOIN, EXPRESS, PROJECT_SNIPER, MANIPULATED, MOONSHOT) buy fresh launches where the EDGE is the rare
                    // runner, not the mean. The forward-return record of every launch liquidity band is negative (most launches
                    // dump — edge dataset 1794038024285: launch-lane admit-all forward net ~-10 %/decision in every liq band),
                    // so the learned floor kept CLOSING the whole launch cohort as "proven losing" and refused the runners with
                    // it — the same loss the comments below document (PUMP +2,140 %, DARK +14,114 % missed on this floor; 24 h:
                    // 126 of 135 runners refused, 94 % at the native mcap / liq / ensemble floors). A band's negative MEAN is
                    // the cost of carry a runner lane is built to pay, not a reason to shut the lane. Hard safety, the exit-safe
                    // active-curve / $500 pool floor below, and the runner stops / ladder that manage the fat tail all still
                    // bind; only this average-based refusal steps aside for the runner lanes.
                    if (l in CURVE_FLOOR_LANES_8319) {
                        count8140("LANE_LIQ_BAND_RUNNER_LANE_KEPT_8600_$l")
                    } else if (l in LEARNED_LIQ_LANES_9467) {
                        val at9467 = System.currentTimeMillis()
                        val problem9467 = learnedContextProblem9467(learnedContext9467, mint9467, l, liquidityUsd, at9467,
                            com.lifecyclebot.engine.truth.PerCoinTruth9256.currentRecordMode9325())
                        val qualified9467 = problem9467 == null &&
                            com.lifecyclebot.engine.truth.PerCoinTruth9256.liquidityBinds9467(learnedContext9467!!, at9467)
                        if (qualified9467) {
                            count8140("LANE_LIQ_BAND_PROVEN_LOSING_8539_$l")
                            return "LANE_LIQ_BAND_PROVEN_LOSING_8539_$l: \$${liquidityUsd.toInt()} band=${LearnedLiquidityFloor8539.band(liquidityUsd)} qualified=LANE_PATH_9467"
                        }
                        count8140("LANE_LIQ_BAND_ADVISORY_9467_${l}_${problem9467 ?: "PATH_UNPROVEN"}")
                    } else {
                        count8140("LANE_LIQ_BAND_PROVEN_LOSING_8539_$l")
                        return "LANE_LIQ_BAND_PROVEN_LOSING_8539_$l: \$${liquidityUsd.toInt()} band=${LearnedLiquidityFloor8539.band(liquidityUsd)}"
                    }
                }
                LearnedLiquidityFloor8539.Call.NONE -> Unit
            }
        }
        if (!v.blocksEntry) return null
        // V5.0.8719 — the lane's floor is a prior: a band whose managed record (what the lane's stop and ladder would have
        // banked on every coin it judged there) is proven positive opens it. Never below the live exit-safe floor.
        if (v.outcome == LaneAgeLiquidityScope8140.Outcome8140.REFUSE && !belowLiveExitFloor &&
            (try { com.lifecyclebot.engine.truth.ManagedBands8719.liquidityOpen8719(lane, liquidityUsd) } catch (_: Throwable) { false })) {
            count8140("LANE_LIQ_FLOOR_MANAGED_OPEN_8719_${LaneAgeLiquidityScope8140.canonical8140(lane)}"); return null
        }
        count8140(v.label)
        return LaneAgeLiquidityScope8140.refusalReason8140(
            v, liquidityUsd, LaneAgeLiquidityScope8140.effectiveLiquidityFloor8140(laneFloorUsd, live),
        )
    }

    /**
     * V5.0.8319 §AN_ACTIVE_CURVE_IS_EXIT_SAFE_ON_ITS_OWN_RESERVES — the $500 real-SOL floor was written for AMM pools.
     * 8316: PUMP +2,140% missed on NATIVE_LANE_LIQ_BELOW_FLOOR while the curve waited for ~2.9 SOL of real SOL, though a
     * ~0.03 SOL exit trades against the curve's 30+ SOL of virtual reserves. An ACTIVE (not graduated) pump.fun curve
     * whose reserves were observed inside the curve TTL (CurveReserves7951.realSolIfActive8046) and holding at least
     * [CURVE_EXIT_MIN_REAL_SOL_8319] real SOL is exit-safe for the launch lanes. Unknown, stale or graduated reserves are
     * not (false). Non-curve pools, graduated curves and established lanes keep their floors;
     * LaneAgeLiquidityScope8140.EXIT_SAFE_HARD_FLOOR_USD_8140 stays 500.0.
     */
    const val CURVE_EXIT_MIN_REAL_SOL_8319 = 0.5
    internal val CURVE_FLOOR_LANES_8319 = setOf("SHITCOIN", "EXPRESS", "PROJECT_SNIPER", "MANIPULATED", "MOONSHOT")

    fun activeCurveExitSafe8319(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        val real = if (mint.isBlank()) null else com.lifecyclebot.engine.truth.CurveReserves7951.realSolIfActive8046(mint, nowMs)
        // V5.0.9010 — a live armed launch fire answers the amount (OnChainDepth8038.curveAmountOk9010); no fire: the bar as before
        // V5.0.9515 — the bar follows the stake (LearntBars9515, R15 as modified 14 Dec)
        com.lifecyclebot.engine.truth.LearntBars9515.curveOk9515(real,
            real != null && com.lifecyclebot.engine.truth.OnChainDepth8038.amountAnswered9260(mint, nowMs, real))   // V5.0.9260 — or an open curve trading now
    } catch (_: Throwable) { false }

    /**
     * V5.0.9396 §THE_FINAL_GATE_READS_A_CURVE_AS_THE_BUY_DOOR_DOES — FinalDecisionGate refused any coin under $500 of
     * liquidity three times (watch floor, execution floor, live <$500) with no curve reading, while this file calls an
     * active curve exit-safe from [CURVE_EXIT_MIN_REAL_SOL_8319] real SOL (8319), PreTradeHardGate exempts curve custody
     * from its own $500 floor and MicroCapHolders9138 drops its floor on a curve. $500 of real SOL is ~7-8 SOL raised, so
     * every curve coin under that was refused at the final gate whatever its own metrics said. A coin on an ACTIVE,
     * not-graduated pump.fun curve whose reserves were read inside the curve TTL and pass [activeCurveExitSafe8319] is
     * not refused by those three floors; pools, graduated coins and unread or stale curves keep them.
     */
    fun curveFloorExempt9396(graduated: Boolean, curveExitSafe: Boolean): Boolean = !graduated && curveExitSafe

    private val fdgCurveExempt9396 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    fun fdgCurveFloorExempt9396(mint: String, mapGraduated: Boolean, floor: String, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        val ok = curveFloorExempt9396(mapGraduated || com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint),
            activeCurveExitSafe8319(mint, nowMs))
        if (ok) fdgCurveExempt9396.getOrPut(floor) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
        ok
    } catch (_: Throwable) { false }

    /** V5.0.9396 — how often each final-gate floor stood aside for a live curve. */
    fun curveFloorLine9396(): String =
        "curveFloor9396{" + fdgCurveExempt9396.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value.get()}" } + "}"

    /**
     * V5.0.9576 §ONE_LIQUIDITY_ANSWER_BEFORE_THE_FINAL_GATE — BotService carried its own $1,500 floor (V5.9.1429,
     * LANE_PROBE_MIN_LIQ_USD) in the lane candidate builder and again in the chart-buy shortcut, one step BEFORE the
     * final gate, with no curve reading: 5.0.9546 dropped 321 lane candidates in 371 s there (3XVFew69 at $544 read
     * liquidity, MOONSHOT score 52 and EXPRESS score 53) while the 9396 exemption one step later ran once. That floor
     * now lives here, beside the curve rule it must read: a POOL under the floor is thin; a coin on an ACTIVE,
     * not-graduated pump.fun curve that [activeCurveExitSafe8319] calls exit-safe is judged by its curve (R39, R71).
     * Unknown liquidity (negative, the caller's "not read" value) is not a liquidity refusal, as before; a value that
     * is not a number is not a liquidity answer and stays thin.
     */
    const val PRE_FDG_POOL_FLOOR_USD_9576 = 1_500.0

    /** Pure: is [liquidityUsd] a thin pool at the pre-FDG floor, given whether the curve rule exempts the coin? */
    fun preFdgThinPool9576(liquidityUsd: Double, curveExempt: Boolean): Boolean =
        !(liquidityUsd < 0.0) && !(liquidityUsd >= PRE_FDG_POOL_FLOOR_USD_9576) && !curveExempt

    /** Runtime: [preFdgThinPool9576] for [mint]; reads the curve only below the floor. [floor] names the caller in [curveFloorLine9396]. */
    fun preFdgThinPool9576(mint: String, liquidityUsd: Double, floor: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (liquidityUsd < 0.0 || liquidityUsd >= PRE_FDG_POOL_FLOOR_USD_9576) return false
        return preFdgThinPool9576(liquidityUsd, mint.isNotBlank() && fdgCurveFloorExempt9396(mint, false, floor, nowMs))
    }

    /**
     * V5.0.9010 §A_HELD_CURVE_POSITION_IS_PAID_BY_THE_CURVE — a bonding curve holds the SOL of every token it has sold, the
     * holder's own included, and its price is a function of its reserves alone: it cannot be drained under a holder without
     * the price falling first, which the position's own price lines already read (LaunchWindow8379's floor, the stops). The
     * pool-floor release was written for a pool whose liquidity can be pulled at an unchanged price; borrowing the curve's
     * amount bar for it released every exit on a position bought at its open (curve under [CURVE_EXIT_MIN_REAL_SOL_8319]).
     * A held position's curve is exit-safe while it is an ACTIVE pump.fun curve read inside the curve TTL
     * (CurveReserves7951.realSolIfActive8046); unknown, stale or graduated is not, as before.
     */
    fun heldCurveSolvent9010(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        mint.isNotBlank() && com.lifecyclebot.engine.truth.CurveReserves7951.realSolIfActive8046(mint, nowMs) != null
    } catch (_: Throwable) { false }

    private fun curveFrameUsd10019(mint: String): Double? = try {
        val sol = com.lifecyclebot.engine.truth.CurveReserves7951.realSolIfActive8046(mint, System.currentTimeMillis())
        val px = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
        if (sol != null && sol > 0.0 && px.isFinite() && px > 0.0) sol * px else null
    } catch (_: Throwable) { null }

    /** V5.0.8319 — [laneLiquidityRefusal8140] for a launch lane that knows the mint: an exit-safe active curve passes. */
    fun laneLiquidityRefusal8140(lane: String, liquidityUsd: Double, laneFloorUsd: Double, mint: String): String? {
        val l = LaneAgeLiquidityScope8140.canonical8140(lane)
        if (l in CURVE_FLOOR_LANES_8319 && activeCurveExitSafe8319(mint)) { count8140("LANE_LIQ_CURVE_EXIT_SAFE_8319_$l"); return null }
        // V5.0.10019 — a lane handed no liquidity yet reads the coin's latest curve frame before deferring.
        val known10019 = if (liquidityUsd.isFinite() && liquidityUsd > 0.0) liquidityUsd else curveFrameUsd10019(mint) ?: liquidityUsd
        val refusal9591 = laneLiquidityRefusal8140(lane, known10019, laneFloorUsd)
        // V5.0.9591 — an ungraduated pump.fun coin's liquidity is its curve's reserves. A curve reading older than 30 s
        // (CurveReserves7951 serves one for up to an hour, often the create frame) is not a current reading of this coin:
        // it waits for a fresh read instead of refusing the coin as below the floor (17 Dec: a quarter of the 4x runners
        // read $2 or less against the $500 floor).
        if (refusal9591 != null && refusal9591.startsWith("LANE_LIQ_BELOW_FLOOR_8140") && curveReadStale9591(mint, System.currentTimeMillis())) {
            count8140("LANE_LIQ_STALE_CURVE_READ_DEFER_9591_$l")
            return "LANE_LIQ_UNHYDRATED_DEFER_8140_$l"
        }
        // V5.0.9856 §A_CURVE_BEFORE_ITS_BUYERS_IS_LOOKED_AT_AGAIN (R401) — the 29 Dec 01:16 report's runners: chill frog
        //    (GhMHMmMd, +9,703 % MOONSHOT; HSzbEWJz, +9,556 % EXPRESS) read liq \$1 and \$2 on a curve read 0.6 to 0.8 s old, one to
        //    three seconds after birth, and were REFUSED on NATIVE_LANE_LIQ_BELOW_FLOOR: an active curve before its first buyers holds
        //    almost no real SOL, so R15's stake bar refuses every launch it sees that early, for good. A fresh read of an ACTIVE,
        //    not-graduated pump.fun curve below the bar is a launch not yet bought into, not a thin pool: it now defers on the
        //    unhydrated path, and HydrationReeval8343 asks the lanes again on its next curve reads (5 minutes, inside the launch
        //    window), where R15 answers on its prints or its real SOL. Pools and graduated coins keep the refusal.
        if (refusal9591 != null && curveUnbought9856(refusal9591, l in CURVE_FLOOR_LANES_8319, curveActiveFresh9856(mint, System.currentTimeMillis()))) {
            count8140("LANE_LIQ_CURVE_UNBOUGHT_DEFER_9856_$l")
            return "LANE_LIQ_UNHYDRATED_DEFER_8140_$l"
        }
        return refusal9591
    }

    /** Pure (V5.0.9856, R401): a launch lane's below-floor refusal on a fresh, active, not-graduated curve waits instead. */
    fun curveUnbought9856(refusal: String, curveLane: Boolean, activeFreshCurve: Boolean): Boolean =
        curveLane && activeFreshCurve && refusal.startsWith("LANE_LIQ_BELOW_FLOOR_8140")

    private fun curveActiveFresh9856(mint: String, nowMs: Long): Boolean = try {
        mint.isNotBlank() && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) &&
            !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) &&
            com.lifecyclebot.engine.truth.CurveReserves7951.realSolIfActive8046(mint, nowMs) != null &&
            !curveReadStale9591(mint, nowMs)
    } catch (_: Throwable) { false }

    private const val CURVE_READ_FRESH_MS_9591 = 30_000L

    /** Pure (V5.0.9591): an ungraduated pump.fun coin whose curve reading is absent or older than 30 s has no current liquidity reading. */
    fun staleCurveRead9591(pumpMint: Boolean, graduated: Boolean, readAtMs: Long?, nowMs: Long): Boolean =
        pumpMint && !graduated && !(readAtMs != null && readAtMs > 0L && nowMs - readAtMs in 0L..CURVE_READ_FRESH_MS_9591)

    private fun curveReadStale9591(mint: String, nowMs: Long): Boolean = try {
        mint.isNotBlank() && staleCurveRead9591(
            com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint),
            com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint),
            com.lifecyclebot.engine.truth.CurveReserves7951.readingAtMs8173(mint), nowMs)
    } catch (_: Throwable) { false }
}
