package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.ErrorLogger
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.max
private const val MIN_AGE_MINUTES = 5
/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * QUALITY TRADER AI - "PROFESSIONAL SOLANA TRADING" v1.0
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * A quality-focused trading layer for established Solana tokens that aren't meme coins.
 * This is the MISSING LAYER between ShitCoin (degen) and BlueChip/Moonshot.
 * 
 * LAYER HIERARCHY:
 * ─────────────────────────────────────────────────────────────────────────────
 * 1. Treasury (CashGenerationAI) - Scalping cash generator, self-funding
 * 2. ShitCoin (ShitCoinTraderAI) - Meme/degen plays  
 * 3. QUALITY (this layer) - Professional Solana trading, NOT meme-specific
 * 4. BlueChip/Moonshot - Large cap ($1M+) or moon shots (200%+)
 * 
 * KEY CHARACTERISTICS:
 * ─────────────────────────────────────────────────────────────────────────────
 * 1. Market Cap: $50K - $250k (quality range, below BlueChip)
 * 2. NOT meme-focused: Looks for utility, real projects, good fundamentals
 * 3. Hold Times: 15-60 minutes (professional swing trading)
 * 4. Profit Targets: 15-50% (quality setups deserve patience)
 * 5. Risk: Moderate stops, quality over quantity
 * 
 * FILTERS (Distinguishes from ShitCoin):
 * - Higher liquidity requirements ($10K+)
 * - Token age preferences (not just fresh launches)
 * - Better holder distribution
 * - Lower volatility tolerance
 * - Avoids pure meme narratives
 * 
 * GOALS:
 * - Target: 15-50% gains per trade
 * - Win rate target: 50%+ (quality setups)
 * - Max loss per trade: -8%
 * - Professional, market-maker style trading
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object QualityTraderAI {
    
    private const val TAG = "QualityAI"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    // V5.2.12: Quality layer handles professional mid-cap trading
    // Market cap: $100K - $1M (flows from ShitCoin at $100K, promotes to BlueChip at $1M)
    // V5.9.189: Lowered to $75K — $100K was too restrictive on Solana, many quality tokens sit 75-100K
    const val MIN_MARKET_CAP_USD = 75_000.0    // V5.9.343: walk-back to pre-V5.9.341
    const val MAX_MARKET_CAP_USD = 1_000_000.0 // $1M max (above this = BlueChip)
    
    // Liquidity requirements - higher standard than ShitCoin
    // V5.0.8555 §LANE_SWEEP — superseded 3_000: `coerceIn(3_000, MIN_LIQUIDITY_USD = 3_000)` pinned the "fluid" floor at $3k
    // for ever, so a "quality" lane took $3k pools (QUALITY-band proxy n180 -6.5 %, PF 0.15). The ramp now works as designed.
    internal const val MIN_LIQUIDITY_USD = 25_000.0
    private const val MIN_LIQUIDITY_BOOTSTRAP_USD_8555 = 10_000.0
    
    // Token age - prefer established tokens
    // V5.2.12: Made fluid - lower during learning to gather data
    // V5.0.8555 §LANE_SWEEP — superseded 5 / 20 min: a 5-minute-old $3k pool is a launch (FIELD_MANUAL: pools < 2 h), not the
    // established coin this lane's thesis trades; launches belong to the launch lanes.
    internal const val MIN_AGE_MINUTES_BOOTSTRAP = 120
    private const val MIN_AGE_MINUTES_MATURE = 360
    private const val IDEAL_AGE_MINUTES = 60             // V5.9.191: 1+ hour ideal (was 2h — too selective)
    
    // Position sizing
    private const val BASE_POSITION_SOL = 0.08          // Between Treasury (0.01) and BlueChip (0.15)
    private const val MAX_POSITION_SOL = 0.25           // Up to 0.25 SOL per trade
    private const val MAX_CONCURRENT_POSITIONS = 100    // V5.9.613: no hidden quality lane choke
    
    // Take profit / Stop loss - FLUID (adapts as bot learns)
    private const val TAKE_PROFIT_BOOTSTRAP = 25.0      // 8485: trade-1 target (was 15)
    private const val TAKE_PROFIT_MATURE = 50.0         // 50% when experienced
    // V5.9.189: Tighter SL for better risk:reward
    // TP is 15-50%, SL must be < half of TP. -6% bootstrap → -8% mature (not -12%!)
    // Losses MUST be smaller than wins. -12% SL with 15% TP = terrible R:R
    private const val STOP_LOSS_BOOTSTRAP = -8.0         // V5.9.316: REVERT V5.9.218 -6→-8 (build #1941)
    // V5.0.9336 — this desk's own trade-1 contract, read by FieldManual7715.mandateFor (was one shared mandate per lane family)
    internal const val DESK_TARGET_PCT_9336 = TAKE_PROFIT_BOOTSTRAP
    internal const val DESK_STOP_PCT_9336 = -STOP_LOSS_BOOTSTRAP
    private const val STOP_LOSS_MATURE = -12.0           // V5.9.316: REVERT V5.9.218 -8→-12 (build #1941)
    private const val MAX_HOLD_MINUTES = 60             // Up to 1 hour hold
    
    // Quality filters
    private const val MIN_HOLDER_COUNT = 50             // At least 50 holders
    private const val MAX_TOP_HOLDER_PCT = 30.0         // No single holder > 30%
    private const val MIN_BUY_PRESSURE = 40             // At least 40% buy pressure
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE - V5.2.12: Added paper/live mode separation
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Mode tracking
    @Volatile private var isPaperMode: Boolean = true
    
    // Separate position tracking for paper and live
    private val paperPositions = ConcurrentHashMap<String, QualityPosition>()
    private val livePositions = ConcurrentHashMap<String, QualityPosition>()
    
    // Get active positions based on current mode
    private val activePositions: ConcurrentHashMap<String, QualityPosition>
        get() = if (isPaperMode) paperPositions else livePositions
    
    // Stats tracking
    private var dailyPnlSol = 0.0
    private var totalTrades = 0
    private var wins = 0
    private var losses = 0
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE - V5.6.29c
    // ═══════════════════════════════════════════════════════════════════════════
    
    private var prefs: android.content.SharedPreferences? = null
    private var lastSaveTime = 0L
    private const val SAVE_THROTTLE_MS = 10_000L
    
    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("quality_trader_ai", android.content.Context.MODE_PRIVATE)
        restore()
        ErrorLogger.info(TAG, "⭐ QualityTraderAI persistence initialized")
    }
    
    private fun restore() {
        val p = prefs ?: return
        totalTrades = p.getInt("totalTrades", 0)
        wins = p.getInt("wins", 0)
        losses = p.getInt("losses", 0)
        
        val savedDay = p.getLong("savedDay", 0)
        val currentDay = System.currentTimeMillis() / (24 * 60 * 60 * 1000)
        if (savedDay == currentDay) {
            dailyPnlSol = p.getFloat("dailyPnlSol", 0f).toDouble()
        }
        ErrorLogger.info(TAG, "⭐ RESTORED: totalTrades=$totalTrades | wins=$wins losses=$losses")
    }
    
    fun save(force: Boolean = false) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveTime < SAVE_THROTTLE_MS) return
        lastSaveTime = now
        
        p.edit().apply {
            putInt("totalTrades", totalTrades)
            putInt("wins", wins)
            putInt("losses", losses)
            putLong("savedDay", now / (24 * 60 * 60 * 1000))
            putFloat("dailyPnlSol", dailyPnlSol.toFloat())
            apply()
        }
    }

    /**
     * V5.2.12: Initialize with paper/live mode (legacy - use init(context) instead)
     */
    fun init(paperMode: Boolean) {
        isPaperMode = paperMode
        ErrorLogger.info(TAG, "⭐ Quality Trader initialized | mode=${if (paperMode) "PAPER" else "LIVE"}")
    }
    
    /**
     * V5.6.11: Set trading mode and transfer learning from paper to live
     */
    fun setTradingMode(isPaper: Boolean) {
        val wasInPaper = isPaperMode
        isPaperMode = isPaper
        
        // Transfer wins/losses counts for learning continuity
        if (!isPaper && wasInPaper) {
            ErrorLogger.info(TAG, "⭐ TRANSFER: Stats W=$wins L=$losses from PAPER continue in LIVE")
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class QualityPosition(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entryTime: Long,
        val entrySol: Double,
        val entryMcap: Double,
        val takeProfitPct: Double,
        val stopLossPct: Double,
        var highWaterMark: Double = entryPrice,
        var trailingStop: Double = entryPrice * (1 + stopLossPct / 100),
        // V5.9.166: shared laddered profit-lock
        var peakPnlPct: Double = 0.0,
        var partialRungsTaken: Int = 0,
        // V5.9.392 — latest price for unified open-positions card.
        var lastSeenPrice: Double = entryPrice,
        // V5.9.415 — wall-clock ms of the last updateLivePrice / checkExit
        // tick. UI uses this to label rows as truly "stale" (no fresh tick
        // for >60s) instead of confusing same-as-entry with no-data.
        var lastPriceUpdateMs: Long = 0L,
        // V5.9.436 — entry quality score for outcome attribution.
        val entryScore: Int = 0,
        val entryContext9320: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context? = null,
    )
    
    data class QualitySignal(
        val shouldEnter: Boolean,
        val positionSizeSol: Double = 0.0,
        val takeProfitPct: Double = TAKE_PROFIT_BOOTSTRAP,
        val stopLossPct: Double = STOP_LOSS_BOOTSTRAP,
        val reason: String = "",
        val qualityScore: Int = 0,
        val sizingReceipt9320: com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Receipt? = null,
    ) {
        fun resized9320(sizeSol: Double): QualitySignal = copy(positionSizeSol = sizeSol,
            sizingReceipt9320 = sizingReceipt9320?.resized(positionSizeSol, sizeSol))
    }
    
    enum class ExitSignal {
        HOLD,
        TAKE_PROFIT,
        STOP_LOSS,
        TRAILING_STOP,
        TIME_EXIT,
        PARTIAL_TAKE,       // V5.9.166: laddered partial-sell signal
        PROMOTE_BLUECHIP,   // Promote to BlueChip if mcap crosses $250k
        PROMOTE_MOONSHOT,   // Promote to Moonshot if gains > 100%
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MAIN EVALUATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun evaluate(
        mint: String,
        symbol: String,
        currentPrice: Double,
        marketCapUsd: Double,
        liquidityUsd: Double,
        buyPressure: Int,
        tokenAgeMinutes: Double,
        holderCount: Int = 0,
        topHolderPct: Double = 0.0,
        v3Score: Int = 0,
        isMeme: Boolean = false,
        learnedLiquidityContext9467: com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.LearnedContext9467? = null,
    ): QualitySignal {
        
        // V5.0.7552 — local trader maps are projections for exits/UI, not
        // entry authority. CanonicalPositionAuthority/HeldPositionSupervisor own
        // duplicate occupancy and global slot limits. Observe drift, never veto score.
        if (activePositions.containsKey(mint)) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("QUALITY_LOCAL_OCCUPANCY_OBSERVED_7552")
        } catch (_: Throwable) {}
        if (activePositions.size >= MAX_CONCURRENT_POSITIONS) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("QUALITY_LOCAL_CAP_OBSERVED_7552")
        } catch (_: Throwable) {}
        

        // ═══════════════════════════════════════════════════════════════════
        // QUALITY FILTERS - This is NOT a meme coin layer
        // ═══════════════════════════════════════════════════════════════════
        
        // Market cap filter - Quality range. V5.0.7297 — fluid: the lane's own
        // band, widened only where its graded closes at that edge are profitable.
        val minMcap7297 = com.lifecyclebot.engine.market.LaneHunter7297.floorFor("QUALITY", MIN_MARKET_CAP_USD)
        val maxMcap7297 = com.lifecyclebot.engine.market.LaneHunter7297.ceilingFor("QUALITY", MAX_MARKET_CAP_USD)
        if (marketCapUsd < minMcap7297) {
            return QualitySignal(false, reason = "MCAP too low: $${marketCapUsd.toInt()} < $${minMcap7297.toInt()}")
        }
        if (marketCapUsd > maxMcap7297) {
            return QualitySignal(false, reason = "MCAP too high for Quality (use BlueChip): $${marketCapUsd.toInt()}")
        }
        
        // Liquidity filter — FLUID: lower during bootstrap for data gathering
        // V5.4: was hard $20K floor; now $5K bootstrap → $20K mature
        val learningProgress = FluidLearningAI.getLearningProgress()
        val minLiqUsd = (MIN_LIQUIDITY_BOOTSTRAP_USD_8555 + learningProgress * (MIN_LIQUIDITY_USD - MIN_LIQUIDITY_BOOTSTRAP_USD_8555))
            .coerceIn(MIN_LIQUIDITY_BOOTSTRAP_USD_8555, MIN_LIQUIDITY_USD)   // V5.0.8555 — $10k bootstrap -> $25k mature
        // V5.0.8140 — an unread pool defers (never "low"); a real one below the floor refuses, naming QUALITY.
        com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.laneLiquidityRefusal8140("QUALITY", liquidityUsd, minLiqUsd,
            learnedLiquidityContext9467, mint)?.let { return QualitySignal(false, reason = it) }

        // Age filter - FLUID: Lower during learning to gather data
        // V5.9.663b — operator: 'theres 9 traders total on the memetrader
        // tho. quality isnt buying.' Smoke logcat showed every Quality
        // candidate (LENNY, Anaka, BiTCHES, TROLLASS) skipped with
        //   '[⭐ QUALITY SKIP] LENNY | Too new: 0min < 5min'
        // Pump.fun launches are 0..1min old; by the time they hit 5min
        // most have already pumped + dumped. In paper mode at <0.5
        // learning progress, drop the floor to 1 min so the lane can
        // collect labelled samples like the rest of the V5.9.662
        // family. Live mode + mature paper unchanged.
        // V5.0.7550 — PAPER rehearses the same Quality pond as LIVE.
        val minAgeRequired = if (learningProgress < 0.5)
            MIN_AGE_MINUTES_BOOTSTRAP.toDouble()
        else MIN_AGE_MINUTES_MATURE.toDouble()
        
        if (tokenAgeMinutes < minAgeRequired) {
            return QualitySignal(false, reason = "Too new: ${tokenAgeMinutes.toInt()}min < ${minAgeRequired.toInt()}min (learning=${(learningProgress*100).toInt()}%)")
        }
        
        // Buy pressure filter — FLUID: lower during bootstrap so paper mode gets data
        // V5.4: was hard 40%, now 25% bootstrap → 40% mature
        val minBuyPressure = (20 + learningProgress * 15).toInt().coerceIn(20, 35)  // V5.9.335: loosened (was 25..40)
        if (buyPressure < minBuyPressure) {
            return QualitySignal(false, reason = "Buy pressure low: $buyPressure% < $minBuyPressure% (learning=${(learningProgress*100).toInt()}%)")
        }

        // Holder distribution (if available) — FLUID: lower during bootstrap
        // V5.4: was hard 50, now 10 bootstrap → 50 mature
        val minHolderCount = (10 + learningProgress * 40).toInt().coerceIn(10, 50)
        if (holderCount > 0 && holderCount < minHolderCount) {
            return QualitySignal(false, reason = "Too few holders: $holderCount < $minHolderCount (learning=${(learningProgress*100).toInt()}%)")
        }
        if (topHolderPct > MAX_TOP_HOLDER_PCT) {
            return QualitySignal(false, reason = "Top holder too dominant: ${topHolderPct.toInt()}% > ${MAX_TOP_HOLDER_PCT.toInt()}%")
        }
        
        // Skip pure meme coins - this layer is for quality
        if (isMeme) {
            ErrorLogger.debug(TAG, "⚠️ Skipping $symbol - meme coin (use ShitCoin layer)")
            return QualitySignal(false, reason = "Meme coin - use ShitCoin layer")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // QUALITY SCORING
        // ═══════════════════════════════════════════════════════════════════
        
        var qualityScore = 0
        
        // V5.9.189: Market cap scoring fixed — sweet spot now within actual entry range ($100K-$1M)
        // Old code gave 20pts for $50-100K which is BELOW the $100K minimum entry — unreachable
        val mcapScore = when {
            marketCapUsd in 100_000.0..350_000.0 -> 25  // Sweet spot: liquid micro-mid cap
            marketCapUsd in 350_000.0..600_000.0 -> 20  // Good range
            marketCapUsd in 600_000.0..1_000_000.0 -> 15 // Upper range — approaching BlueChip
            else -> 5  // Shouldn't happen given entry filters, but non-zero
        }
        qualityScore += mcapScore
        
        // Liquidity score
        val liqScore = when {
            liquidityUsd >= 50_000 -> 20
            liquidityUsd >= 25_000 -> 15
            liquidityUsd >= 10_000 -> 10
            else -> 5
        }
        qualityScore += liqScore
        
        // Age score (prefer established)

        require(MIN_AGE_MINUTES > 0) { "Invalid MIN_AGE_MINUTES" }
        
        val ageScore = when {
            tokenAgeMinutes >= IDEAL_AGE_MINUTES -> 15
            tokenAgeMinutes >= 60 -> 10
            tokenAgeMinutes >= MIN_AGE_MINUTES -> 5
            else -> 0
        }
        qualityScore += ageScore
        
        // Buy pressure score
        val buyScore = when {
            buyPressure >= 70 -> 20
            buyPressure >= 60 -> 15
            buyPressure >= 50 -> 10
            else -> 0  // V5.9.218: was 5 — no free points for weak buy pressure (hard gate already blocks <50%)
        }
        qualityScore += buyScore
        
        // V3 engine score bonus
        if (v3Score > 20) qualityScore += 10
        if (v3Score > 40) qualityScore += 10
        
        // Holder distribution bonus
        if (holderCount >= 100) qualityScore += 10
        if (topHolderPct < 15) qualityScore += 10

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.932 — HARVARD BRAIN PATTERN MEMORY (Pass 2: Quality lane).
        //
        // Same wiring as ShitCoin V5.9.927-928 and Moonshot (this push).
        // Quality is the bot's mid-cap workhorse — when a feature
        // signature (mcap+liq+age+buy+v3+holders) has historically won,
        // Harvard nudges the score up; when it lost, nudge down. Cross-
        // trade memory, NOT mint-keyed (doctrine #87.8).
        //
        // Bounded: Harvard's own [-4, +10] clamp. Fail-open per FDG doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val harvardSig = mapOf(
                "QUALITY_TRADER" to qualityScore.coerceIn(0, 100),
                "MCAP"           to mcapScore,
                "LIQUIDITY"      to liqScore,
                "AGE"            to ageScore,
                "BUY_PRESSURE"   to buyScore,
                "V3_SCORE"       to v3Score.coerceAtLeast(0),
                "HOLDERS"        to (if (holderCount >= 100) 10 else 0),
                "DISTRIBUTION"   to (if (topHolderPct < 15) 10 else 0),
            ).filterValues { it > 0 }
            val (harvardNudge, harvardReason) = EducationSubLayerAI.approvalBoostFor(harvardSig)
            if (harvardNudge != 0) {
                qualityScore = (qualityScore + harvardNudge).coerceAtLeast(0)
                ErrorLogger.debug(TAG, "🎓 HARVARD PATTERN MEMORY: nudge=${if (harvardNudge >= 0) "+" else ""}$harvardNudge | $harvardReason → score=$qualityScore")
            }
            val harvardComponents = harvardSig.map { (k, v) ->
                ScoreComponent(name = k, value = v, reason = "quality_harvard")
            }
            EducationSubLayerAI.recordEntryScores(mint, harvardComponents)
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // ═══════════════════════════════════════════════════════════════════
        // DECISION
        // ═══════════════════════════════════════════════════════════════════
        
        // V5.9.189: Lower floor to 20 at bootstrap so fresh install actually trades
        // Score breakdown: mcap(max 25) + liq(max 20) + age(max 15) + buy(max 20) + V3(0-20) = 100
        // At bootstrap: minScore=20 means liq+buy alone can get us in. At mature: 40 requires 3+ signals
        // V5.9.191: bootstrap 20→15, mature 40→35 — easier entry during learning phase
        val minScore = com.lifecyclebot.engine.truth.NativeScoreFloor8528.resolve("QUALITY", 14)  // V5.9.1556 tuning: QUALITY WR~10%, μ~-21%; still trades, but no low-quality freebies

        // V5.9.316: REMOVED V5.9.218 HARD_GATE for buy pressure < 50%.
        // Build #1941 era used soft scoring — qualityScore already includes
        // buyPressure as a factor. The hard gate was over-filtering valid
        // entries with sparse/lagging buy-pressure data.

        if (qualityScore < minScore) {
            return QualitySignal(false, reason = "Quality score too low: $qualityScore < $minScore (learning=${(learningProgress*100).toInt()}%)", qualityScore = qualityScore)
        }

        // V5.0.4317 — learned expectancy is soft shaping, not a terminal
        // non-safety veto. Quality keeps a small probe for recovery/attribution.
        var qualityExpectancySoftSize4317 = 1.0
        if (com.lifecyclebot.engine.ScoreExpectancyTracker.shouldReject("QUALITY", qualityScore)) {
            val mean = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketMean("QUALITY", qualityScore)
            val n = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketSamples("QUALITY", qualityScore)
            qualityExpectancySoftSize4317 = 0.25
            ErrorLogger.info(TAG, "⭐📉 QUALITY_EXPECTANCY_RECOVERY_PROBE_4317: $symbol | score=$qualityScore | " +
                "bucket μ=${"%+.1f".format(mean ?: 0.0)}% over n=$n trades — size×0.25")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("QUALITY_EXPECTANCY_RECOVERY_PROBE_4317") } catch (_: Throwable) {}
        }

        // ── V5.9.1348 — LOSING-PATTERN-MEMORY SOFT-SHAPE (shared-layer parity) ──
        // Quality fed LosingPatternMemory via the journal but never read it back.
        // Same soft-shape as ShitCoin/Moonshot: net-negative danger bucket → size
        // ×0.3 + route via FDG (no veto; FDG is final authority). Positive-mean
        // danger buckets stay full-size (doctrine: avg_win*WR > avg_loss*(1-WR)).
        var dangerSoftSize = 1.0
        run {
            val d = try { com.lifecyclebot.engine.LosingPatternMemory.stats("QUALITY", qualityScore) } catch (_: Throwable) { null }
            if (d != null && d.isDangerous && d.meanPnl < 0.0) {
                val band = try { com.lifecyclebot.engine.LosingPatternMemory.scoreBand(qualityScore) } catch (_: Throwable) { "" }
                ErrorLogger.info(TAG, "⭐🧯 QUALITY_DANGER_BUCKET_SOFT: $symbol | band=$band score=$qualityScore losses=${d.losses} wins=${d.wins} mean=${"%+.1f".format(d.meanPnl)}% — size×0.3, routing via FDG")
                dangerSoftSize = 0.3
            }
        }
        
        // Calculate position size based on quality
        val sizeMultiplier = when {
            qualityScore >= 80 -> 1.5
            qualityScore >= 60 -> 1.2
            else -> 1.0
        }

        // ── V5.9.878 — BehaviorAI sizing wire-up for QUALITY lane ──
        // The Meme path consumed BehaviorAI.getSizingMultiplier + grade penalty
        // since V5.9.817. Quality lane was operating with a static 3-tier
        // size ladder while the bot's global aggression level was adapting
        // every loss streak. This brings Quality into the same fluid-state
        // brain as Meme: same auto-deescalation steers the lane during tilt,
        // same boost during recovery.
        //
        // Per doctrine #86 (memory): bounded soft-shape multipliers, no veto.
        //   - behaviorSizeMult ∈ [0.5, 1.5]
        //   - behaviorGradeMult: 1.0 normally; 0.7 if quality grade below
        //     BehaviorAI.getMinQualityGrade()
        //   - Composed product floored implicitly by Executor's V5.9.867
        //     composed-multiplier floor when this signal feeds the executor.
        //
        // Live mode safety: getSizingMultiplier reads aggression band 0-11.
        // Band 0 gives 0.5× (half size) — band floor never reaches 0, so
        // QUALITY never gets clamped to size-zero by Behavior alone.
        var behaviorSizeMult = 1.0
        var behaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            behaviorSizeMult = rawSize.coerceIn(0.5, 1.5)

            // Infer setup quality from qualityScore (no new fields needed).
            // Quality lane scoring ranges 0-100, with 80+ as A, 60+ B, 40+ C.
            val inferredGrade = when {
                qualityScore >= 80 -> "A"
                qualityScore >= 60 -> "B"
                qualityScore >= 40 -> "C"
                else -> "D"
            }
            val minGrade = com.lifecyclebot.v3.scoring.BehaviorAI.getMinQualityGrade()
            val gradeOrder = mapOf("A" to 5, "B" to 4, "C" to 3, "D" to 2, "F" to 1)
            val candidateRank = gradeOrder[inferredGrade] ?: 3
            val minRank = gradeOrder[minGrade.uppercase()] ?: 3
            if (candidateRank < minRank) {
                behaviorGradeMult = 0.7
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        var positionSize = min(
            BASE_POSITION_SOL * sizeMultiplier * behaviorSizeMult * behaviorGradeMult,
            MAX_POSITION_SOL
        )

        // V5.9.926 — GLOBAL COMPOUND MULTIPLIER (Pass A fix).
        try {
            val globalMultiplier = com.lifecyclebot.engine.AutoCompoundEngine.getSizeMultiplier()
            if (globalMultiplier.isFinite() && globalMultiplier > 1.0) {
                positionSize *= globalMultiplier
                positionSize = positionSize.coerceAtMost(MAX_POSITION_SOL * 1.5)
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // V5.9.1257 — calibration-aware shrink for net-negative score bands.
        try {
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult("QUALITY", qualityScore)
            if (calMult < 1.0) {
                positionSize *= calMult
                ErrorLogger.info(TAG, "✨ QUALITY CALIBRATION_SHRINK $symbol | band=S$qualityScore size×$calMult (net-negative band)")
            }
        } catch (_: Throwable) { /* fail-open */ }

        // V5.0.4328 — cache-only UltimateEdgeEngine readback for Quality.
        // Position open/close warms cards; entry only consumes cached state.
        var qualityUltimateEdgeSizeMult4328 = 1.0
        try {
            val edgeCard4328 = com.lifecyclebot.engine.UltimateEdgeEngine.cached(mint, "QUALITY")
            if (edgeCard4328 != null) {
                // V5.0.7112 — accept the graph's negative verdict too. QUALITY is
                // the lane the device reports at EV -38.99%, so it is the one with
                // the most for the pattern memory to say and the least reason to
                // hear only half of it.
                val edgeBias4328 = edgeCard4328.scoreBias.coerceIn(-5, 5)
                if (edgeBias4328 != 0) qualityScore = (qualityScore + edgeBias4328).coerceAtLeast(0)
                qualityUltimateEdgeSizeMult4328 = edgeCard4328.sizeMult.coerceIn(0.90, 1.08)
                if (qualityUltimateEdgeSizeMult4328 != 1.0) {
                    ErrorLogger.debug(TAG, "📊🧠 ULTIMATE_EDGE_QUALITY_CACHE_SHAPE_4328: $symbol score+$edgeBias4328 size×${qualityUltimateEdgeSizeMult4328.fmt(3)} ${edgeCard4328.semanticReason.take(90)}")
                }
            }
        } catch (_: Throwable) { qualityUltimateEdgeSizeMult4328 = 1.0 }

        // Get fluid TP/SL
        val tp = getFluidTakeProfit()
        val sl = getFluidStopLoss()
        
        ErrorLogger.info(TAG, "✅ QUALITY ENTRY: $symbol | mcap=$${marketCapUsd.toInt()} | " +
            "liq=$${liquidityUsd.toInt()} | score=$qualityScore | size=${positionSize} SOL | TP=$tp% SL=$sl%")
        
        val _qualitySizedSol = positionSize * qualityExpectancySoftSize4317 * dangerSoftSize * qualityUltimateEdgeSizeMult4328
        // V5.0.6445 LANE TRADER WIRE-THROUGH — route the trader's own
        // sizing through the canonical TraderSizingBridge6444 so every
        // lane respects the same risk-cap + ladder + cash-cap + min-
        // executable pipeline. Parity-preserving: MIN(bridge, trader).
        val qualityProposal9320 = try {
            // V5.0.7231 §P0_LIVE_SIZING_WALLET_PROXY_AT_SOURCE
            //   QualityTraderAI's downstream call passes paperMode=true
            //   unconditionally so this branch always resolves to paper
            //   cash today; kept the same shape as the other lane
            //   traders so a future non-paper Quality call is safe.
            val walletSolProxy = if (isPaperMode) {
                com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol().coerceAtLeast(0.0)
            } else {
                val cached = try { com.lifecyclebot.engine.WalletManager.cachedSolBalance() } catch (_: Throwable) { 0.0 }
                val status = try { com.lifecyclebot.engine.BotService.status.walletSol } catch (_: Throwable) { 0.0 }
                // V5.0.7789 — LIVE_WALLET_AUTHORITY_6686 wins; cache is fallback only.
                (if (status.isFinite() && status > 0.0) status else cached).coerceAtLeast(0.0)
            }
            com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.resolve(mint, "QUALITY", isPaperMode) {
                com.lifecyclebot.engine.truth.TraderSizingBridge6444.resolveForLane(
                    laneName = "QUALITY",
                    requestedSol = _qualitySizedSol,
                    walletSol = walletSolProxy,
                    // V5.0.7550 — do not send LIVE Quality sizing through PAPER capital rules.
                    paperMode = isPaperMode,
                )
            }
        } catch (_: Throwable) { com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Proposal(_qualitySizedSol, null) }
        val _qualityFinalSol = kotlin.math.min(qualityProposal9320.amountSol, _qualitySizedSol)
        return QualitySignal(
            shouldEnter = true,
            positionSizeSol = _qualityFinalSol,
            sizingReceipt9320 = qualityProposal9320.receipt?.resized(qualityProposal9320.amountSol, _qualityFinalSol),
            takeProfitPct = tp,
            stopLossPct = sl,
            reason = "Quality setup: score=$qualityScore",
            qualityScore = qualityScore,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // EXIT LOGIC
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun checkExit(
        mint: String,
        currentPrice: Double,
        currentMcap: Double = 0.0,
        isPaper: Boolean = isPaperMode,
    ): ExitSignal {
        val exitPositions7858 = if (isPaper) paperPositions else livePositions
        val pos = synchronized(exitPositions7858) { exitPositions7858[mint] } ?: return ExitSignal.HOLD

        val pnlVerdict = com.lifecyclebot.engine.OpenPnlSanity.inspect(entryPrice = pos.entryPrice, currentPrice = currentPrice, context = "QualityTraderAI.checkExit/${pos.symbol}/${mint.take(8)}")
        if (!pnlVerdict.ok) return ExitSignal.HOLD
        pos.lastSeenPrice = currentPrice  // V5.9.392 — unified UI live P&L, trusted basis only
        pos.lastPriceUpdateMs = System.currentTimeMillis()  // V5.9.415 — true freshness
        
        val pnlPct = pnlVerdict.pnlPct
        val holdMinutes = (System.currentTimeMillis() - pos.entryTime) / 60000
        
        // Update high water mark
        if (currentPrice > pos.highWaterMark) {
            pos.highWaterMark = currentPrice
            // Trailing stop at 60% of gains (if in profit > 10%)
            if (pnlPct > 10) {
                pos.trailingStop = currentPrice * 0.94  // 6% trail from peak
            }
        }

        // V5.9.166 — SHARED LADDERED PROFIT-LOCK
        if (pnlPct > pos.peakPnlPct) pos.peakPnlPct = pnlPct

        // V5.9.438 — HARD PEAK-DRAWDOWN LOCK (unconditional backstop).
        if (com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(pos.peakPnlPct, pnlPct, "QUALITY")) {
            ErrorLogger.warn(TAG, "💎🔒🛑 PEAK-DRAWDOWN LOCK: ${pos.symbol} | " +
                "peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.toInt()}% " +
                "(gave back ≥${(com.lifecyclebot.engine.PeakDrawdownLock.DRAWDOWN_TRIGGER_FRAC * 100).toInt()}% of peak)")
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.1435 — MFE-RATCHETED ABSOLUTE PROFIT FLOOR (parity with
        // MOONSHOT/SHITCOIN 1433). Once a Quality bag has banked a real MFE it
        // can never round-trip below the ratcheted positive floor (MFE>=+75% →
        // never red). Tightening-only; give-back lock + fluidProfitFloor + the
        // partial ladder all remain.
        if (com.lifecyclebot.engine.PeakDrawdownLock.shouldFloorLock(pos.peakPnlPct, pnlPct)) {
            ErrorLogger.warn(TAG, "💎🔒 MFE_PROFIT_FLOOR: ${pos.symbol} | " +
                "peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}% " +
                "(floor +${com.lifecyclebot.engine.PeakDrawdownLock.mfeProfitFloorPct(pos.peakPnlPct)?.toInt() ?: 0}% — locking banked gain)")
            return ExitSignal.TRAILING_STOP
        }

        // V5.0.7389 — a bootstrap TP under +20% (12-15%) closed the WHOLE bag before
        // rung #1 could fire, capping every runner at the TP. That TP is now the
        // ladder's first rung (a partial); the rest rides the sliding locks.
        val rungs = if (pos.takeProfitPct > 0.0 && pos.takeProfitPct < 20.0)
            doubleArrayOf(pos.takeProfitPct, 50.0, 100.0, 300.0, 1000.0, 3000.0, 10000.0)
        else doubleArrayOf(20.0, 50.0, 100.0, 300.0, 1000.0, 3000.0, 10000.0)
        if (pos.partialRungsTaken < rungs.size && pnlPct >= rungs[pos.partialRungsTaken]) {
            val hitRung = rungs[pos.partialRungsTaken]
            // Proposal only; the confirmed canonical slice advances this rung.
            ErrorLogger.info(TAG, "💎💰 LADDER PARTIAL #${pos.partialRungsTaken + 1}: ${pos.symbol} | hit +${hitRung.toInt()}% (now +${pnlPct.toInt()}%)")
            return ExitSignal.PARTIAL_TAKE
        }

        // V5.9.169 — continuous fluid profit floor (shared engine).
        val _holdSec = (System.currentTimeMillis() - pos.entryTime) / 1000.0  // V5.9.835
        val profitFloor = com.lifecyclebot.v3.scoring.FluidLearningAI.fluidProfitFloor(pos.peakPnlPct, holdSeconds = _holdSec, lane = "QUALITY")
        if (pnlPct < profitFloor) {
            ErrorLogger.info(TAG, "💎🔒 FLOOR LOCK: ${pos.symbol} | peak +${pos.peakPnlPct.toInt()}% → +${pnlPct.toInt()}% < +${profitFloor.toInt()}%")
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.437 — LIVE HOLD-BUCKET GATE. Cut flat stale Quality bags
        // whose hold-duration bucket has proven net-losing expectancy.
        if (com.lifecyclebot.engine.OutcomeGates.earlyExitByHoldBucket(
                layer = "QUALITY", holdMinutes = holdMinutes, pnlPct = pnlPct, isPaper = isPaper)) {
            ErrorLogger.info(TAG, "⭐🧠 HOLD-BUCKET EARLY EXIT: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min — history bleeds")
            return ExitSignal.TIME_EXIT
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // PROMOTION CHECKS - Quality → BlueChip/Moonshot
        // ═══════════════════════════════════════════════════════════════════
        
        // V5.8: Require substantial gain before promoting to BlueChip.
        // Previously promoted at ANY profit once mcap crossed $1M — tokens entering near $800K
        // could cross $1M at just +3% profit, then QualityTraderAI removes the position and
        // BlueChip doesn't have it, so SL never fires. Now requires pnlPct >= 15.
        if (currentMcap > 1_000_000 && pnlPct >= 15) {
            ErrorLogger.info(TAG, "🔵 QUALITY → BLUECHIP: ${pos.symbol} | mcap=$${(currentMcap/1000).toInt()}K pnl=+${pnlPct.toInt()}%")
            return ExitSignal.PROMOTE_BLUECHIP
        }
        
        // If gains > 100%, promote to Moonshot
        if (pnlPct >= 100) {
            ErrorLogger.info(TAG, "🚀 QUALITY → MOONSHOT: ${pos.symbol} | +${pnlPct.toInt()}% gains!")
            return ExitSignal.PROMOTE_MOONSHOT
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // STANDARD EXIT CHECKS
        // ═══════════════════════════════════════════════════════════════════
        
        // Take profit
        // V5.9.900: skip hard-TP once partial ladder has fired. Pre-fix,
        // bootstrap TP=+15% killed runners BEFORE rung #1 at +20% could fire;
        // mature TP=+50% caught runners between rung #1 (+20%) and rung #2
        // (+50%). Mirrors V5.9.899 fix for BlueChip/Manipulated/ShitCoin and
        // matches Moonshot's already-correct ladder-only design.
        if (pos.partialRungsTaken == 0 && pnlPct >= pos.takeProfitPct) {
            ErrorLogger.info(TAG, "✅ QUALITY TP: ${pos.symbol} | +${pnlPct.toInt()}%")
            return ExitSignal.TAKE_PROFIT
        }
        
        // Stop loss
        if (pnlPct <= pos.stopLossPct) {
            ErrorLogger.info(TAG, "🛑 QUALITY SL: ${pos.symbol} | ${pnlPct.toInt()}%")
            return ExitSignal.STOP_LOSS
        }
        
        // Trailing stop (if in profit and hit trail)
        if (pnlPct > 10 && currentPrice <= pos.trailingStop) {
            ErrorLogger.info(TAG, "📉 QUALITY TRAIL: ${pos.symbol} | +${pnlPct.toInt()}%")
            return ExitSignal.TRAILING_STOP
        }
        
        // V5.9.246: QUALITY DEAD EXIT — tiered, no gap, no 53-min zombies
        // If it hasn't moved positive by these checkpoints, the thesis is wrong.
        //   < -2% at 15min → early failure, cut
        //   < -4% at 25min → not recovering, cut
        //   < -5% at 30min → confirmed dead thesis, cut
        //   < 5%  at 60min → didn't deliver, cut (existing max-hold)
        if (holdMinutes >= 15 && pnlPct < -2.0) {
            ErrorLogger.info(TAG, "⏰ QUALITY DEAD[-2%@15m]: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes.toInt()}min")
            return ExitSignal.TIME_EXIT
        }
        if (holdMinutes >= 25 && pnlPct < -4.0) {
            ErrorLogger.info(TAG, "⏰ QUALITY DEAD[-4%@25m]: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes.toInt()}min")
            return ExitSignal.TIME_EXIT
        }
        if (holdMinutes >= 30 && pnlPct < -5.0) {
            ErrorLogger.info(TAG, "⏰ QUALITY DEAD[-5%@30m]: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes.toInt()}min (thesis failed)")
            return ExitSignal.TIME_EXIT
        }

        // V5.9.275: hard 40min cap if still losing — raised from 30min; require -1% not 0% (fee noise)
        if (holdMinutes >= 40 && pnlPct < -1.0) {
            ErrorLogger.info(TAG, "⏰ QUALITY MAXHOLD[-40m]: ${pos.symbol} | ${pnlPct.toInt()}% after ${holdMinutes.toInt()}min")
            return ExitSignal.TIME_EXIT
        }
        // Max hold time - only exit if not profitable
        // V5.9.437 — extend max-hold for winners when TIME_EXIT historically bleeds this lane.
        val qualityTimeExt = com.lifecyclebot.engine.OutcomeGates.timeExitExtensionMult(
            layer = "QUALITY", exitReason = "TIME_EXIT", pnlPct = pnlPct, isPaper = isPaper)
        val effectiveQualityMaxHold = (MAX_HOLD_MINUTES * qualityTimeExt).toLong()
        if (holdMinutes >= effectiveQualityMaxHold && pnlPct < 5) {
            ErrorLogger.info(TAG, "⏰ QUALITY TIME: ${pos.symbol} | ${pnlPct.toInt()}% after ${holdMinutes.toInt()}min")
            return ExitSignal.TIME_EXIT
        }
        
        return ExitSignal.HOLD
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun projectEntry9320(context: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context) {
        if (context.lane != "QUALITY") return
        val book = if (context.isPaper) paperPositions else livePositions
        book.computeIfPresent(context.mint) { _, previous ->
            if (!com.lifecyclebot.engine.truth.NativeEntryContext9320.canProject(previous.entryContext9320, context) ||
                previous.entryContext9320 == context) previous
            else {
                val price = requireNotNull(context.entryPriceUsd)
                val projected = previous.copy(entryPrice = price, entrySol = requireNotNull(context.remainingCostSol), entryTime = context.entryTimeMs,
                entryScore = context.decisionScore?.toInt() ?: previous.entryScore,
                highWaterMark = com.lifecyclebot.engine.truth.NativeEntryContext9320.highWater(
                    previous.entryContext9320?.confirmed == true, previous.highWaterMark, price),
                lastSeenPrice = if (previous.entryContext9320?.confirmed == true) previous.lastSeenPrice else price,
                entryContext9320 = context, entryMcap = context.decisionMarketCapUsd ?: Double.NaN,
                trailingStop = if (previous.entryContext9320?.confirmed == true) previous.trailingStop
                    else price * (1.0 + previous.stopLossPct / 100.0))
                if (previous.entryContext9320?.confirmed == false && context.decisionMarketCapUsd != null) {
                    try { LayerTransitionManager.registerPosition(context.mint, previous.symbol,
                        LayerTransitionManager.TradingLayer.QUALITY, context.decisionMarketCapUsd, price) } catch (_: Throwable) {}
                }
                projected
            }
        }
    }

    fun addPosition(position: QualityPosition, isPaper: Boolean = isPaperMode) {
        (if (isPaper) paperPositions else livePositions)[position.mint] = position
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(position.mint, position.symbol, "QUALITY", "QUALITY_OPEN", position.entryScore.coerceIn(0, 100), "open_size_${position.entrySol.fmt(4)}") } catch (_: Throwable) {}
        ErrorLogger.info(TAG, "📊 QUALITY OPENED: ${position.symbol} | " +
            "entry=${position.entryPrice} | TP=${position.takeProfitPct}% SL=${position.stopLossPct}%")
    }

    fun restorePosition(position: QualityPosition, isPaper: Boolean) {
        val target = if (isPaper) paperPositions else livePositions
        target[position.mint] = position
        ErrorLogger.warn(TAG, "📊 QUALITY RESTORED: ${position.symbol} | mode=${if (isPaper) "PAPER" else "LIVE"} | entry=${position.entryPrice}")
    }
    
    fun closePosition(mint: String, exitPrice: Double, exitSignal: ExitSignal, isPaper: Boolean = isPaperMode) {
        val closePositions7858 = if (isPaper) paperPositions else livePositions
        val pos = synchronized(closePositions7858) { closePositions7858[mint] } ?: return
        if (exitSignal !in setOf(ExitSignal.PROMOTE_BLUECHIP, ExitSignal.PROMOTE_MOONSHOT) &&
            !com.lifecyclebot.engine.SpecialistCloseProjection7858.mayClose(mint, isPaper, pos.entryTime)) return
        if (!closePositions7858.remove(mint, pos)) return


        // V5.0.6828 §PROMOTION_BOOKED_UNSOLD_PNL — PROMOTE_BLUECHIP and
        // PROMOTE_MOONSHOT are a HANDOFF, not a close. BotService calls this with
        // no sell at all ("don't sell, just hand off to higher layer") and then
        // re-registers the same bag in BlueChip/Moonshot at entrySol = costSol.
        // Running the outcome fanout below therefore:
        //   - credited TreasuryManager.contributeFromMemeSell with SOL that was
        //     never realised (the tokens are still held)
        //   - logged a guaranteed win, since promotion requires pnl >= +15%
        //     (BlueChip) or >= +100% (Moonshot), inflating QUALITY's win rate
        //   - inflated the global FluidLearningAI maturity that drives EVERY
        //     lane's fluid thresholds, plus BehaviorAI/SentienceHooks/
        //     ScratchStreakRegistry/TradingCopilot
        //   - double-counted the position, which the receiving lane then closes
        //     for real later
        // The position has already been removed from the maps above, so the
        // handoff is complete; the receiving lane owns the eventual outcome.
        if (exitSignal == ExitSignal.PROMOTE_BLUECHIP || exitSignal == ExitSignal.PROMOTE_MOONSHOT) {
            save()
            ErrorLogger.info(TAG, "📊 QUALITY HANDOFF: ${pos.symbol} | reason=$exitSignal | " +
                "released without booking P&L (receiving lane owns the outcome)")
            return
        }

        val settled = com.lifecyclebot.engine.SpecialistCloseProjection7858.settledOutcome(mint, isPaper, pos.entryTime, "QUALITY")
        if (settled == null) {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SPECIALIST_CLOSE_UNATTRIBUTED_8672")
            save()
            return
        }
        val pnlPct = settled.returnPct
        val pnlSol = settled.netSol
        val isWin = pnlPct > 0.0  // V5.9.408: restored pre-225 win-threshold
        val holdMinutesLong = (System.currentTimeMillis() - pos.entryTime) / 60_000L
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(pos.mint, pos.symbol, "QUALITY", "QUALITY_CLOSE", pnlPct.toInt().coerceIn(-100, 100), "exit_${exitSignal.name}_pnl_${pnlPct.fmt(2)}") } catch (_: Throwable) {}

        // V5.9.434 — journal every V3 sub-trader close so the persistent
        // Trade Journal reflects ALL trades across the universe.
        // V5.9.436 — recorder also feeds outcome-attribution trackers.
        // V5.0.6303 — feed peakPnlPct so MFE give-back records for QUALITY.
                // V5.0.6567 — canonical terminal bridge owns the single SELL journal projection.

        // V5.9.318: Feed outcome into TradingCopilot for life-coach state.
        try { com.lifecyclebot.engine.TradingCopilot.recordTradeForAsset(pnlPct, isPaperMode, assetClass = "QUALITY") } catch (e: Exception) { com.lifecyclebot.engine.ErrorLogger.debug("QualityTraderAI", "copilot skip: ${e.message}") }
        // V5.0.4160 — feed shared ScratchStreakRegistry (butterfly sweep).
        try { com.lifecyclebot.engine.ScratchStreakRegistry.recordOutcome("QUALITY", pnlPct, isPaper = isPaper) } catch (_: Throwable) {}
        // V5.9.1437 — ROUTE LANE CLOSES INTO BehaviorAI. V3 sub-traders
        // bypass Executor.recordTrade (V5.9.434), so the BehaviorAI fanout
        // at Executor:2465 NEVER fired for lane trades → Neural Personality
        // panel (Streak/Tilt/Discipline/Session Stats/FLUID LEARNING IMPACT)
        // sat dead at 0 across hundreds of trades. Feed it directly here.
        try { com.lifecyclebot.v3.scoring.BehaviorAI.recordTradeForAsset(pnlPct = pnlPct, reason = exitSignal.name, mint = pos.mint, isPaperMode = isPaperMode, assetClass = "QUALITY") } catch (_: Exception) {}

        // V5.9.401 — Sentience hook #4: cross-engine telegraph (MEME).
        try { com.lifecyclebot.engine.SentienceHooks.recordEngineOutcome("MEME", pnlSol, isWin) } catch (e: Exception) { com.lifecyclebot.engine.ErrorLogger.debug("QualityTraderAI", "sentience skip: ${e.message}") }

        // V5.0.8527: The canonical Executor books the confirmed fill and the
        // treasury split once. This native close only updates lane-local
        // results; a second treasury deposit here double-counted profit and
        // could initiate another live transfer.

        
        dailyPnlSol += pnlSol
        totalTrades++
        if (isWin) wins++ else losses++
        
        // V5.2.12: Record to FluidLearningAI for central maturity tracking
        // This ensures Quality trades contribute to system-wide learning
        try {
            if (isPaperMode) {
                FluidLearningAI.recordSubTraderTrade(isWin)
            } else {
                FluidLearningAI.recordSubTraderTrade(isWin)
            }
            ErrorLogger.debug(TAG, "📊 Recorded to FluidLearningAI [${if (isPaperMode) "PAPER" else "LIVE"}]: ${pos.symbol} ${if (isWin) "WIN" else "LOSS"}")
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "FluidLearningAI record failed: ${e.message}")
        }
        
        // V5.6.29c: Persist after trade
        save()
        
        ErrorLogger.info(TAG, "📊 QUALITY CLOSED: ${pos.symbol} | " +
            "${if (pnlPct >= 0) "+" else ""}${pnlPct.toInt()}% | reason=$exitSignal | " +
            "Daily: ${if (dailyPnlSol >= 0) "+" else ""}${String.format("%.4f", dailyPnlSol)} SOL")
    }
    
    fun getActivePositions(): List<QualityPosition> = activePositions.values.toList()
    
    /**
     * V5.2.12: Get positions for specific mode
     */
    fun getActivePositionsForMode(isPaper: Boolean): List<QualityPosition> {
        return if (isPaper) paperPositions.values.toList() else livePositions.values.toList()
    }

    /** V5.9.1565 — metadata-only ghost eviction for BotService forcedOpen reaper. */
    fun evictGhost(mint: String, isPaper: Boolean = isPaperMode): Boolean {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) { positions.remove(mint) != null }
    }

    /**
     * V5.9.705 — Reduce sub-trader tracked entrySol after a confirmed partial sell.
     */
    /** V5.0.8527 — capture the native generation before execution; project only the applied canonical slice. */
    fun partialProjection8527(ts: com.lifecyclebot.data.TokenState):
        (com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?) -> Boolean {
        val isPaper8527 = ts.position.isPaperPosition
        val book = if (isPaper8527) paperPositions else livePositions
        return com.lifecyclebot.engine.truth.NativePartialProjection8527.capture8527(
            book, ts, { isPaper8527 }, { pos, receipt ->
                pos.copy(entrySol = receipt.remainingCostSol, partialRungsTaken = pos.partialRungsTaken + 1)
            },
        )
    }




    
    fun hasPosition(mint: String): Boolean =
        // V5.9.457 — mode-orphan fix: check BOTH maps.
        paperPositions.containsKey(mint) || livePositions.containsKey(mint)

    /** V5.9.398 — Push a live price (no exit logic). See ShitCoinTraderAI.updateLivePrice. */
    fun updateLivePrice(mint: String, price: Double) {
        if (price <= 0) return
        // V5.9.457 — stamp BOTH maps so mode-mismatched orphans still show
        // fresh pnl on the unified open-positions card.
        synchronized(paperPositions) { paperPositions[mint] }?.let {
            it.lastSeenPrice = price
            it.lastPriceUpdateMs = System.currentTimeMillis()
        }
        synchronized(livePositions) { livePositions[mint] }?.let {
            it.lastSeenPrice = price
            it.lastPriceUpdateMs = System.currentTimeMillis()
        }
    }

    /** V5.9.415 — wall-clock ms of last successful price tick for `mint`, or null. */
    fun getLastPriceUpdateMs(mint: String): Long? =
        synchronized(activePositions) { activePositions[mint] }?.lastPriceUpdateMs?.takeIf { it > 0L }
    
    /**
     * V5.2.12: Clear all positions (both paper and live)
     */
    fun clearAllPositions() {
        synchronized(paperPositions) { paperPositions.clear() }
        synchronized(livePositions) { livePositions.clear() }
        ErrorLogger.info(TAG, "⭐ QUALITY: Cleared all positions")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // FLUID THRESHOLDS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getFluidTakeProfit(): Double {
        val progress = FluidLearningAI.getLearningProgress()
        val base = TAKE_PROFIT_BOOTSTRAP + (TAKE_PROFIT_MATURE - TAKE_PROFIT_BOOTSTRAP) * progress
        // V5.9.1380 — closed-loop tuner overlay
        return base * com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult("QUALITY")
    }
    
    fun getFluidStopLoss(): Double {
        val progress = FluidLearningAI.getLearningProgress()
        val base = STOP_LOSS_BOOTSTRAP + (STOP_LOSS_MATURE - STOP_LOSS_BOOTSTRAP) * progress  // negative
        val tuned = base * com.lifecyclebot.engine.learning.LaneExitTuner.getSlMult("QUALITY")
        return maxOf(tuned, -15.0)  // hard floor sacred
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getWinRate(): Double = if (totalTrades > 0) wins.toDouble() / totalTrades * 100 else 0.0
    
    /**
     * V5.7: Get win rate as Int for perps learning bridge
     */
    fun getWinRatePct(): Int = getWinRate().toInt()
    
    /**
     * V5.7.3: Record learning from perps trades
     */
    fun recordPerpsLearning(
        symbol: String,
        isWin: Boolean,
        pnlPct: Double,
        leverage: Double,
    ) {
        try {
            // Update global counters
            if (isWin) wins++ else losses++
            
            // Learn optimal leverage for this symbol
            val leverageKey = "LEV_$symbol"
            val currentOptimal = leveragePreferences[leverageKey] ?: 3.0
            
            if (isWin && pnlPct > 10) {
                // This leverage worked well - bias toward it
                val newOptimal = (currentOptimal * 0.9 + leverage * 0.1).coerceIn(1.0, 10.0)
                leveragePreferences[leverageKey] = newOptimal
            } else if (!isWin) {
                // Loss - bias away from high leverage
                val newOptimal = (currentOptimal * 0.95 + 2.0 * 0.05).coerceIn(1.0, 10.0)
                leveragePreferences[leverageKey] = newOptimal
            }
            
            ErrorLogger.debug(TAG, "Perps learning: $symbol leverage pref=${leveragePreferences[leverageKey]?.fmt(1)}")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "recordPerpsLearning error: ${e.message}")
        }
    }
    
    /**
     * V5.7.3: Get recommended leverage for a symbol
     */
    fun getRecommendedLeverage(symbol: String): Double {
        return leveragePreferences["LEV_$symbol"] ?: 3.0
    }
    
    // Leverage preferences learned over time
    private val leveragePreferences = java.util.concurrent.ConcurrentHashMap<String, Double>()
    
    fun getDailyPnl(): Double = dailyPnlSol
    
    fun resetDaily() {
        dailyPnlSol = 0.0
    }
    
    fun getStats(): String {
        val wr = getWinRate()
        return "Quality: ${activePositions.size} open | W/L: $wins/$losses | WR: ${wr.toInt()}% | Daily: ${String.format("%+.4f", dailyPnlSol)} SOL"
    }
    
    private fun Double.fmt(decimals: Int): String = String.format("%.${decimals}f", this)
}
