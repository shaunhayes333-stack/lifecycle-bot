package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.ErrorLogger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * DIP HUNTER AI - "BUY THE DIP" v1.0
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * 📉🎯 PROFESSIONAL DIP BUYING 🎯📉
 * 
 * This mode specializes in finding HIGH-QUALITY tokens that have experienced
 * a significant price pullback from recent highs. The key is distinguishing
 * between a "healthy dip" (buying opportunity) and a "death spiral" (falling knife).
 * 
 * TARGET SCENARIO:
 * - Token ran from $10K to $100K mcap
 * - Now pulled back to $60K (40% dip from high)
 * - Still has strong fundamentals, liquidity, holder base
 * - Volume spike indicates accumulation, not panic
 * - This is the perfect buying opportunity!
 * 
 * REQUIREMENTS FOR A "QUALITY DIP":
 * 1. Token must have MADE a significant high (not always been flat)
 * 2. Current price must be 15-50% below recent high (not too little, not too much)
 * 3. Liquidity must STILL be strong (no rug in progress)
 * 4. Buy/sell ratio must be improving (accumulation signs)
 * 5. Token must have reasonable age (established, not brand new)
 * 
 * DANGER SIGNS (AVOID):
 * - Dip > 60% from high (probably rugging)
 * - Liquidity dropping rapidly
 * - Holders count dropping
 * - DEV selling
 * - Volume dropping (no one cares anymore)
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object DipHunterAI {
    /**
     * Pure (V5.0.8555 §LANE_SWEEP): the dip lane's static refusal, judged BEFORE it waits for price history (the history wait
     * ran first: 276 WAIT_FOR_DIP_HISTORY on coins its cap / liquidity / age rules refuse anyway, each asking for a fetch).
     * Unread values (<= 0 / NaN) are not judged here: the lane's own evaluation keeps deciding those.
     */
    /**
     * V5.0.9894 (R905) — Pure: the age (hours) DIP_HUNTER may judge on. The exact age when the birth is known; a proven lower
     * bound only when it already proves [MIN_TOKEN_AGE_HOURS]; otherwise NaN (unread). Before, the bound itself was passed as
     * the age, so a coin only proven older than 13 s read as 13 s old and was refused DIP_STATIC_TOO_YOUNG for good.
     */
    fun ageHours9894(exactMinutes: Double?, minimumMinutes: Double?): Double {
        val exact = exactMinutes?.takeIf { it.isFinite() && it >= 0.0 }
        if (exact != null) return exact / 60.0
        val bound = minimumMinutes?.takeIf { it.isFinite() && it >= 0.0 } ?: return Double.NaN
        return if (bound / 60.0 >= MIN_TOKEN_AGE_HOURS) bound / 60.0 else Double.NaN
    }

    fun staticRefusal8555(mcapUsd: Double, liquidityUsd: Double, ageHours: Double): String? = when {
        mcapUsd > 0.0 && mcapUsd < MIN_MCAP_USD -> "DIP_STATIC_MCAP_LOW_8555"
        mcapUsd > MAX_MCAP_USD -> "DIP_STATIC_MCAP_HIGH_8555"
        liquidityUsd > 0.0 && liquidityUsd < MIN_LIQUIDITY_USD -> "DIP_STATIC_LIQ_LOW_8555"
        mcapUsd > 0.0 && liquidityUsd > 0.0 && liquidityUsd / mcapUsd < MIN_LIQUIDITY_RATIO -> "DIP_STATIC_LIQ_RATIO_8555"
        ageHours.isFinite() && ageHours >= 0.0 && ageHours < MIN_TOKEN_AGE_HOURS -> "DIP_STATIC_TOO_YOUNG_8555"
        else -> null
    }

    
    private const val TAG = "DipHunter"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Dip depth requirements (% below high)
    private const val MIN_DIP_PCT = 15.0       // At least 15% dip (otherwise not a dip)
    private const val IDEAL_DIP_PCT = 30.0     // Ideal 30% dip
    private const val MAX_DIP_PCT = 55.0       // Max 55% dip (beyond = probably dying)
    private const val DANGER_DIP_PCT = 60.0    // >60% = falling knife territory
    
    // Market cap requirements
    const val MIN_MCAP_USD = 50_000.0     // At least $50K mcap
    const val MAX_MCAP_USD = 5_000_000.0  // Max $5M mcap
    
    // Liquidity requirements
    internal const val MIN_LIQUIDITY_USD = 10_000.0  // Strong liquidity required
    const val MIN_LIQUIDITY_RATIO = 0.10    // Liq must be >10% of mcap
    
    // Age requirements
    internal const val MIN_TOKEN_AGE_HOURS = 2.0     // At least 2 hours old
    
    // Position sizing - BOOTSTRAP TIGHT (start conservative, fluid learning will loosen)
    private const val BASE_POSITION_SOL = 0.05      // Conservative base for bootstrap
    private const val MAX_POSITION_SOL = 0.15       // Max 0.15 SOL per dip (reduced from 0.25)
    private const val MAX_CONCURRENT_DIPS = 80      // V5.9.613: live throughput parity — no 3-position choke
    private const val PAPER_MAX_CONCURRENT_DIPS = 80 // V5.9.613: paper/live parity — no position choke
    
    // Exit targets - FLUID (adapt as bot learns)
    // Bootstrap: Tighter exits (secure small wins while learning)
    // Mature: Let winners run (20-50% recovery targets)
    private const val TARGET_RECOVERY_BOOTSTRAP = 20.0   // 8485: trade-1 target (was 12)
    private const val TARGET_RECOVERY_MATURE = 35.0      // 8485: was 25
    private const val STOP_LOSS_BOOTSTRAP = -12.0        // 12% stop at start (tighter)
    // V5.0.9336 — this desk's own trade-1 contract, read by FieldManual7715.mandateFor (was one shared mandate per lane family)
    internal const val DESK_TARGET_PCT_9336 = TARGET_RECOVERY_BOOTSTRAP
    internal const val DESK_STOP_PCT_9336 = -STOP_LOSS_BOOTSTRAP
    private const val STOP_LOSS_MATURE = -18.0           // 18% stop when experienced (wider, let it breathe)
    private const val MAX_HOLD_HOURS = 6.0               // 6 hour max hold
    
    /** Get fluid take profit for dip recovery */
    fun getFluidRecoveryTarget(): Double {
        val progress = FluidLearningAI.getLearningProgress()
        val base = TARGET_RECOVERY_BOOTSTRAP + (TARGET_RECOVERY_MATURE - TARGET_RECOVERY_BOOTSTRAP) * progress
        // V5.9.1380 — closed-loop tuner overlay
        return base * com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult("DIP_HUNTER")
    }
    
    /** Get fluid stop loss for dips */
    fun getFluidStopLoss(): Double {
        val progress = FluidLearningAI.getLearningProgress()
        val base = STOP_LOSS_BOOTSTRAP + (STOP_LOSS_MATURE - STOP_LOSS_BOOTSTRAP) * progress  // negative
        val tuned = base * com.lifecyclebot.engine.learning.LaneExitTuner.getSlMult("DIP_HUNTER")
        // V5.9.1380 — MATURE stop was -18% (past the -15 floor); tuner clamp now also
        // enforces the unconditional hard floor here.
        return maxOf(tuned, -15.0)
    }
    
    // Daily limits - CRITICAL for bootstrap protection
    private const val DAILY_MAX_LOSS_SOL = 0.20     // Max 0.2 SOL daily loss
    private const val DAILY_MAX_HUNTS = 500         // V5.9.613: live throughput parity with paper target
    private const val PAPER_DAILY_MAX_HUNTS = 500   // V5.9.610: paper target = 500+ trades/day
    // V5.0.7550 — identical re-entry cadence in PAPER/LIVE so paper does not
    // train on repeat-dips that LIVE would refuse for two hours.
    private const val RE_DIP_COOLDOWN_MS = 2L * 60L * 60_000L
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    @Volatile var isPaperMode: Boolean = true
    
    private const val SOL_LAMPORTS_8527 = 1_000_000_000.0
    private val dailyPnlLamports8527 = AtomicLong(0)
    private val dailyHunts = AtomicInteger(0)
    private val dailyWins = AtomicInteger(0)
    private val dailyLosses = AtomicInteger(0)
    private val dipBalanceLamports8527 = AtomicLong(1_000_000_000L)  // 1 SOL start
    
    private val activeDips = ConcurrentHashMap<String, DipPosition>()
    
    // Track tokens we've already dip-bought
    private val recentDips = ConcurrentHashMap<String, Long>()

    /**
     * V5.9.1498 — GHOST EVICTION. Pure map removal of a stale dip whose position
     * is already closed (close ledger CLOSED). No PnL / no learning — the real
     * exit already recorded it; this only stops the ghost being re-emitted into
     * forcedOpen and parking entries. Returns true if it removed something.
     */
    fun evictGhost(mint: String): Boolean =
        synchronized(activeDips) { activeDips.remove(mint) != null }

    /** Account-scoped cleanup must not remove the other account or a replacement. */
    fun evictGhost(mint: String, isPaper: Boolean): Boolean =
        com.lifecyclebot.engine.ModeScopedRemoval9066.remove(activeDips, mint, isPaper) { it.isPaper }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class DipPosition(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entrySol: Double,
        val entryTime: Long,
        val highPrice: Double,       // Recent high before dip
        val dipDepthPct: Double,     // How deep was the dip at entry
        val entryMcap: Double,
        val entryLiquidity: Double,
        val isPaper: Boolean,
        var recoveryHighPct: Double = 0.0,  // Best recovery so far
        var recoveryBanked: Boolean = false, // V5.0.7389 — target partial taken, remainder rides
        var remainingFrac: Double = 1.0,     // V5.0.7389 — share of entrySol still held
        val positionIdA06: String = "",     // Exact native lot for canonical close attribution.
        val bounceLow: Double = 0.0,         // V5.0.7744 — the confirmed bounce low; a close under it ends the thesis
    )
    
    data class DipSignal(
        val shouldBuy: Boolean,
        val positionSizeSol: Double,
        val confidence: Int,
        val reason: String,
        val dipQuality: DipQuality,
        val expectedRecoveryPct: Double,
        val dipDepthPct: Double,
    )
    
    enum class DipQuality(val emoji: String, val sizeMult: Double) {
        GOLDEN_DIP("🏆", 1.5),       // Perfect setup
        QUALITY_DIP("✅", 1.2),      // Good setup
        RISKY_DIP("⚠️", 0.8),        // Borderline
        FALLING_KNIFE("🔪", 0.0),   // DON'T TOUCH
        NO_DIP("❌", 0.0),
    }
    
    enum class DipExitSignal {
        RECOVERY_TARGET,
        MAX_RECOVERY,
        PARTIAL_TAKE,  // V5.0.7389 — bank half at the recovery target, let the rest ride
        STOP_LOSS,
        TIME_EXIT,
        DEATH_SPIRAL,
        HOLD,
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // INITIALIZATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    // V4.0 CRITICAL: Flag to prevent re-initialization during runtime
    @Volatile
    private var initialized = false
    
    fun init(paperMode: Boolean) {
        // V4.0 CRITICAL: Guard against re-initialization
        if (initialized) {
            ErrorLogger.warn(TAG, "⚠️ init() called again - BLOCKED (already initialized)")
            return
        }
        
        isPaperMode = paperMode
        initialized = true
        ErrorLogger.info(TAG, "📉🎯 DIP HUNTER AI initialized (ONE-TIME) | " +
            "mode=${if (paperMode) "PAPER" else "LIVE"} | " +
            "dipRange=${MIN_DIP_PCT.toInt()}-${MAX_DIP_PCT.toInt()}% | " +
            "target=+${getFluidRecoveryTarget().toInt()}%")
    }

    /** V5.9.761 — Per-loop paper/live mode sync (operator regression fix).
     *  init() is gated by `initialized`, so UI toggles never propagate.
     *  Mirrors setTradingMode() in CashGen/ShitCoin/BlueChip/Moonshot/Quality. */
    fun setTradingMode(paperMode: Boolean) {
        if (isPaperMode != paperMode) {
            isPaperMode = paperMode
            ErrorLogger.info(TAG, "📉🎯 mode switched → ${if (paperMode) "PAPER" else "LIVE"}")
        }
    }
    
    fun resetDaily() {
        dailyPnlLamports8527.set(0)
        dailyHunts.set(0)
        dailyWins.set(0)
        dailyLosses.set(0)
        recentDips.clear()
        ErrorLogger.info(TAG, "📉🎯 DipHunter daily stats reset")
    }

    /** Runtime-stop projection cleanup; does not grade forced exits as trades. */
    fun clearAllDips() {
        synchronized(activeDips) { activeDips.clear() }
        ErrorLogger.info(TAG, "📉🎯 All active dips cleared")
    }
    
    fun isEnabled(): Boolean = true
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CORE EVALUATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun evaluate(
        mint: String,
        symbol: String,
        currentPrice: Double,
        highPrice: Double,           // Recent high (24h or ATH)
        marketCapUsd: Double,
        liquidityUsd: Double,
        buyPressurePct: Double,      // Current buy/sell ratio
        volumeVsAvg: Double,         // Volume relative to average
        tokenAgeHours: Double,
        holderCount: Int,
        holderChange24h: Int?,       // Net holder change; null = unresolved/unknown
        isDevSelling: Boolean,
        // V5.0.7389 — the caller's read of the chart: a higher low printed after the
        // dip low, price back above it, buy pressure >= 50 and volume present.
        bounceConfirmed: Boolean = true,
        learnedLiquidityContext9467: com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.LearnedContext9467? = null,
    ): DipSignal {
        
        // ═══════════════════════════════════════════════════════════════════
        // DAILY LIMITS - CRITICAL FOR BOOTSTRAP PROTECTION
        // ═══════════════════════════════════════════════════════════════════
        
        // Check daily hunt count. Live remains conservative; paper bootstrap
        // must generate enough examples to train the layer universe.
        val maxDailyHunts = if (isPaperMode) PAPER_DAILY_MAX_HUNTS else DAILY_MAX_HUNTS
        if (dailyHunts.get() >= maxDailyHunts) {
            return noDip("DAILY_LIMIT: ${dailyHunts.get()}/$maxDailyHunts hunts")
        }
        
        // V5.0.4222 — lane-local daily loss is a recovery-probe shaper, not a
        // hard lane amputation. Global SecurityGuard/KillSwitch still owns true
        // catastrophic drawdown. This preserves sample flow + daily compounding
        // opportunities while shrinking the lane after local bleed.
        val dailyPnl = dailyPnlLamports8527.get() / SOL_LAMPORTS_8527
        val dailyLossRecoveryProbe = dailyPnl <= -DAILY_MAX_LOSS_SOL
        if (dailyLossRecoveryProbe) {
            ErrorLogger.warn(TAG, "📉🎯 DIP_DAILY_LOSS_RECOVERY_PROBE_4222: pnl=${dailyPnl.fmt(3)}◎ cap=${DAILY_MAX_LOSS_SOL.fmt(3)}◎ — size×0.35")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // BASIC FILTERS
        // ═══════════════════════════════════════════════════════════════════
        
        // V5.0.7552 — activeDips is an exit/lifecycle projection. Canonical
        // occupancy and slot authorities own open eligibility for every lane.
        val maxConcurrentDips = MAX_CONCURRENT_DIPS
        if (activeDips.size >= maxConcurrentDips) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DIP_LOCAL_CAP_OBSERVED_7552")
        } catch (_: Throwable) {}
        if (activeDips.containsKey(mint)) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DIP_LOCAL_OCCUPANCY_OBSERVED_7552")
        } catch (_: Throwable) {}
        

        // Recently dip-bought
        val lastDip = recentDips[mint]
        val redipCooldown = RE_DIP_COOLDOWN_MS
        if (lastDip != null && System.currentTimeMillis() - lastDip < redipCooldown) {
            return noDip("RECENT_DIP: waited < ${redipCooldown / 60_000}m")
        }
        
        // Market cap range
        // V5.0.7297 — fluid band from the lane's own graded closes.
        if (marketCapUsd < com.lifecyclebot.engine.market.LaneHunter7297.floorFor("DIP_HUNTER", MIN_MCAP_USD)) {
            return noDip("MCAP_TOO_LOW: \$${(marketCapUsd/1000).toInt()}K")
        }
        if (marketCapUsd > com.lifecyclebot.engine.market.LaneHunter7297.ceilingFor("DIP_HUNTER", MAX_MCAP_USD)) {
            return noDip("MCAP_TOO_HIGH: \$${(marketCapUsd/1_000_000).fmt(1)}M")
        }
        
        // Liquidity check — V5.0.8140: an unread pool defers (never "low"); a real one below the floor refuses, naming DIP_HUNTER.
        com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.laneLiquidityRefusal8140("DIP_HUNTER", liquidityUsd, MIN_LIQUIDITY_USD,
            learnedLiquidityContext9467, mint)?.let { return noDip(it) }
        
        val liqRatio = liquidityUsd / marketCapUsd
        if (liqRatio < MIN_LIQUIDITY_RATIO) {
            return noDip("LIQ_RATIO_LOW: ${(liqRatio*100).toInt()}%")
        }
        
        // Age check
        if (tokenAgeHours < MIN_TOKEN_AGE_HOURS) {
            return noDip("TOO_YOUNG: ${tokenAgeHours.fmt(1)}h")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // DIP DEPTH ANALYSIS
        // ═══════════════════════════════════════════════════════════════════
        
        // Calculate dip depth
        val dipDepthPct = if (highPrice > 0) {
            ((highPrice - currentPrice) / highPrice) * 100
        } else 0.0
        
        // Check dip is in valid range
        if (dipDepthPct < MIN_DIP_PCT) {
            return noDip("NOT_A_DIP: ${dipDepthPct.fmt(1)}% < ${MIN_DIP_PCT.toInt()}%")
        }
        
        if (dipDepthPct > DANGER_DIP_PCT) {
            return DipSignal(
                shouldBuy = false,
                positionSizeSol = 0.0,
                confidence = 0,
                reason = "FALLING_KNIFE: ${dipDepthPct.fmt(1)}% > ${DANGER_DIP_PCT.toInt()}%",
                dipQuality = DipQuality.FALLING_KNIFE,
                expectedRecoveryPct = 0.0,
                dipDepthPct = dipDepthPct,
            )
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // DANGER SIGN DETECTION
        // ═══════════════════════════════════════════════════════════════════
        
        var dangerScore = 0
        val dangerReasons = mutableListOf<String>()
        
        // Dev selling = major red flag
        if (isDevSelling) {
            dangerScore += 40
            dangerReasons.add("DEV_SELLING")
        }
        
        // Holder exodus
        if (holderChange24h != null && holderChange24h < -10) {
            dangerScore += 20
            dangerReasons.add("HOLDER_EXIT(${holderChange24h})")
        }
        
        // Very low buy pressure during dip
        if (buyPressurePct < 35) {
            dangerScore += 15
            dangerReasons.add("WEAK_BUYS(${buyPressurePct.toInt()}%)")
        }
        
        // Dead volume
        if (volumeVsAvg < 0.3) {
            dangerScore += 10
            dangerReasons.add("LOW_VOL(${(volumeVsAvg*100).toInt()}%)")
        }
        
        // Excessive dip depth
        if (dipDepthPct > MAX_DIP_PCT) {
            dangerScore += 20
            dangerReasons.add("DEEP_DIP(${dipDepthPct.toInt()}%)")
        }
        
        // V5.0.7389 — BOUNCE CONFIRMATION. A dip was bought on depth alone, so a
        // falling token read as a "golden" dip every candle on its way down. The
        // lane buys the reclaim, not the knife: no confirmed bounce, no buy.
        if (!bounceConfirmed) {
            return noDip("NO_BOUNCE_CONFIRMATION: dip=${dipDepthPct.fmt(1)}% bp=${buyPressurePct.toInt()}% vol=${volumeVsAvg.fmt(2)}x")
        }

        // If too dangerous, reject
        if (dangerScore >= 40) {
            return DipSignal(
                shouldBuy = false,
                positionSizeSol = 0.0,
                confidence = 0,
                reason = "DANGER: ${dangerReasons.joinToString(" ")}",
                dipQuality = DipQuality.FALLING_KNIFE,
                expectedRecoveryPct = 0.0,
                dipDepthPct = dipDepthPct,
            )
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // QUALITY SCORING
        // ═══════════════════════════════════════════════════════════════════
        
        var qualityScore = 50  // Base score
        
        // Dip depth quality (sweet spot is 25-40%)
        qualityScore += when {
            dipDepthPct in 25.0..40.0 -> 20   // Sweet spot
            dipDepthPct in 20.0..45.0 -> 15
            dipDepthPct in 15.0..50.0 -> 10
            else -> 5
        }
        
        // Buy pressure (accumulation signs)
        qualityScore += when {
            buyPressurePct >= 55 -> 15   // Strong accumulation
            buyPressurePct >= 50 -> 10
            buyPressurePct >= 45 -> 5
            buyPressurePct >= 40 -> 0
            else -> -10
        }
        
        // Volume quality (healthy volume during dip)
        qualityScore += when {
            volumeVsAvg >= 2.0 -> 15   // High interest
            volumeVsAvg >= 1.5 -> 10
            volumeVsAvg >= 1.0 -> 5
            volumeVsAvg >= 0.5 -> 0
            else -> -5
        }
        
        // Holder stability
        qualityScore += when {
            holderChange24h == null -> 0  // V5.0.7554 — unknown is neutral, not fake stability
            holderChange24h >= 10 -> 10   // Growing during dip!
            holderChange24h >= 0 -> 5
            holderChange24h >= -5 -> 0
            else -> -10
        }
        
        // Liquidity ratio bonus
        qualityScore += when {
            liqRatio >= 0.25 -> 10
            liqRatio >= 0.20 -> 7
            liqRatio >= 0.15 -> 5
            else -> 0
        }
        
        // Subtract danger
        qualityScore -= dangerScore
        
        // Calculate confidence
        val confidence = qualityScore.coerceIn(0, 100)
        
        // ═══════════════════════════════════════════════════════════════════
        // FLUID THRESHOLD CHECK
        // ═══════════════════════════════════════════════════════════════════
        
        val minConf = getFluidConfidenceThreshold()
        if (confidence < minConf) {
            return noDip("CONFIDENCE_LOW: $confidence% < $minConf%")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // DETERMINE DIP QUALITY
        // ═══════════════════════════════════════════════════════════════════
        
        val dipQuality = when {
            confidence >= 75 && dipDepthPct in 25.0..40.0 && buyPressurePct >= 50 -> DipQuality.GOLDEN_DIP
            confidence >= 60 && dipDepthPct <= 50.0 -> DipQuality.QUALITY_DIP
            confidence >= minConf -> DipQuality.RISKY_DIP
            else -> DipQuality.NO_DIP
        }
        
        if (dipQuality == DipQuality.NO_DIP) {
            return noDip("NO_QUALITY_DIP")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // POSITION SIZING
        // ═══════════════════════════════════════════════════════════════════
        
        var positionSol = BASE_POSITION_SOL
        
        // Scale by confidence
        positionSol *= (0.6 + confidence / 100.0 * 0.8)
        
        // Scale by dip quality
        positionSol *= dipQuality.sizeMult

        // V5.9.1305 — calibration-aware shrink for net-negative bands.
        // DIP_HUNTER sized purely on confidence+dipQuality, never consulting
        // its own per-band realized PnL. Wire the same 1257 soft-shaper the
        // mature lanes use, keyed on DIP_HUNTER/confidence. Soft, fail-open.
        try {
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult("DIP_HUNTER", confidence)
            if (calMult < 1.0) {
                positionSol *= calMult
                ErrorLogger.info(TAG, "📉✨ DIP CALIBRATION_SHRINK $symbol | band=S$confidence size×$calMult (net-negative band)")
            }
        } catch (_: Throwable) { /* fail-open */ }

        // ── V5.9.1348 — LOSING-PATTERN-MEMORY SOFT-SHAPE (shared-layer parity) ──
        // DipHunter had FDG + calibration soft-shape but never consulted the
        // danger-bucket memory the meme lanes use. Net-negative danger bucket →
        // size ×0.3 (no veto; FDG downstream is final authority). Positive-mean
        // danger buckets stay full-size (doctrine: avg_win*WR > avg_loss*(1-WR)).
        try {
            val d = com.lifecyclebot.engine.LosingPatternMemory.stats("DIP_HUNTER", confidence)
            if (d.isDangerous && d.meanPnl < 0.0) {
                val band = com.lifecyclebot.engine.LosingPatternMemory.scoreBand(confidence)
                ErrorLogger.info(TAG, "📉🧯 DIP_DANGER_BUCKET_SOFT: $symbol | band=$band conf=$confidence losses=${d.losses} wins=${d.wins} mean=${"%+.1f".format(d.meanPnl)}% — size×0.3, routing via FDG")
                positionSol *= 0.3
            }
        } catch (_: Throwable) { /* fail-open */ }

        if (dailyLossRecoveryProbe) positionSol *= 0.35

        // V5.0.4330 — cache-only UltimateEdgeEngine readback for DipHunter.
        try {
            val edgeCard4330 = com.lifecyclebot.engine.UltimateEdgeEngine.cached(mint, "DIP_HUNTER")
            if (edgeCard4330 != null) {
                val edgeSize4330 = edgeCard4330.sizeMult.coerceIn(0.90, 1.08)
                positionSol *= edgeSize4330
                if (edgeSize4330 != 1.0) {
                    ErrorLogger.debug(TAG, "📉🧠 ULTIMATE_EDGE_DIP_CACHE_SHAPE_4330: $symbol size×${edgeSize4330.fmt(3)} ${edgeCard4330.semanticReason.take(90)}")
                }
            }
        } catch (_: Throwable) { /* fail-open cache read */ }

        // Cap
        positionSol = positionSol.coerceIn(0.03, MAX_POSITION_SOL)
        
        // Expected recovery - FLUID
        val baseRecovery = getFluidRecoveryTarget()
        val expectedRecovery = when (dipQuality) {
            DipQuality.GOLDEN_DIP -> baseRecovery * 1.5
            DipQuality.QUALITY_DIP -> baseRecovery
            DipQuality.RISKY_DIP -> baseRecovery * 0.75
            else -> 0.0
        }
        
        ErrorLogger.info(TAG, "📉🎯 DIP QUALIFIED: $symbol | " +
            "${dipQuality.emoji} ${dipQuality.name} | " +
            "dip=${dipDepthPct.fmt(1)}% conf=$confidence% | " +
            "mcap=\$${(marketCapUsd/1000).toInt()}K | " +
            "size=${positionSol.fmt(4)} SOL | " +
            "target=+${expectedRecovery.toInt()}%")
        
        return DipSignal(
            shouldBuy = true,
            positionSizeSol = positionSol,
            confidence = confidence,
            reason = "${dipQuality.emoji} dip=${dipDepthPct.toInt()}% buy=${buyPressurePct.toInt()}%",
            dipQuality = dipQuality,
            expectedRecoveryPct = expectedRecovery,
            dipDepthPct = dipDepthPct,
        )
    }
    
    private fun noDip(reason: String): DipSignal {
        return DipSignal(
            shouldBuy = false,
            positionSizeSol = 0.0,
            confidence = 0,
            reason = reason,
            dipQuality = DipQuality.NO_DIP,
            expectedRecoveryPct = 0.0,
            dipDepthPct = 0.0,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun openDip(
        mint: String,
        symbol: String,
        entryPrice: Double,
        entrySol: Double,
        highPrice: Double,
        dipDepthPct: Double,
        marketCapUsd: Double,
        liquidityUsd: Double,
        isPaper: Boolean,
        bounceLow: Double = 0.0,
        positionIdA06: String = "",
    ) {
        val position = DipPosition(
            mint = mint,
            symbol = symbol,
            entryPrice = entryPrice,
            entrySol = entrySol,
            entryTime = System.currentTimeMillis(),
            highPrice = highPrice,
            dipDepthPct = dipDepthPct,
            entryMcap = marketCapUsd,
            entryLiquidity = liquidityUsd,
            isPaper = isPaper,
            positionIdA06 = positionIdA06,
            bounceLow = if (bounceLow.isFinite() && bounceLow > 0.0 && bounceLow < entryPrice && bounceLow >= entryPrice * 0.5) bounceLow else 0.0,
        )
        
        synchronized(activeDips) {
            activeDips[mint] = position
        }
        dailyHunts.incrementAndGet()
        recentDips[mint] = System.currentTimeMillis()
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(mint, symbol, "DIP_HUNTER", "DIP_OPEN", dipDepthPct.toInt().coerceIn(0, 100), "open_dip_${dipDepthPct.fmt(1)}_size_${entrySol.fmt(4)}") } catch (_: Throwable) {}
        
        ErrorLogger.info(TAG, "📉🎯 DIP OPENED: $symbol | " +
            "entry=${entryPrice.fmtPrice()} | " +
            "high=${highPrice.fmtPrice()} | " +
            "dip=${dipDepthPct.fmt(1)}% | " +
            "size=${entrySol.fmt(4)} SOL")
    }

    /**
     * V5.0.7744 — pure: the low the bounce confirmation reads (lowest of the
     * last eight prices, the same window as BotService's dipBounce7389), or 0.
     */
    fun bounceLow7744(prices: List<Double>): Double {
        val px = prices.filter { it.isFinite() && it > 0.0 }.takeLast(8)
        return if (px.size < 4) 0.0 else px.minOrNull() ?: 0.0
    }

    /** V5.0.7744 — [bounceLow7744] over the token's own price history; 0 when unreadable. */
    fun bounceLowOf7744(ts: com.lifecyclebot.data.TokenState): Double = try {
        bounceLow7744(synchronized(ts.history) { ts.history.toList() }.map { it.priceUsd })
    } catch (_: Throwable) { 0.0 }

    fun restoreDip(position: DipPosition) {
        synchronized(activeDips) { activeDips[position.mint] = position }
        ErrorLogger.warn(TAG, "📉🎯 DIP RESTORED: ${position.symbol} | entry=${position.entryPrice.fmtPrice()} | dip=${position.dipDepthPct.fmt(1)}% | mode=${if (position.isPaper) "PAPER" else "LIVE"}")
    }
    
    fun checkExit(mint: String, currentPrice: Double, currentLiquidity: Double): DipExitSignal {
        val pos = synchronized(activeDips) { activeDips[mint] } ?: return DipExitSignal.HOLD
        
        // A known positive liquidity collapse is independent of a missing/invalid price.
        val liquidityCollapse8527 = currentLiquidity.isFinite() && currentLiquidity > 0.0 &&
            pos.entryLiquidity.isFinite() && pos.entryLiquidity > 0.0 && currentLiquidity < pos.entryLiquidity * 0.5
        val mark8527 = com.lifecyclebot.engine.OpenPnlSanity.inspect(pos.entryPrice, currentPrice,
            context = "DipHunterAI_6038/${mint.take(8)}", emit = true)
        if (!mark8527.ok) return if (liquidityCollapse8527) DipExitSignal.DEATH_SPIRAL else DipExitSignal.HOLD
        val pnlPct = mark8527.pnlPct
        val holdHours = (System.currentTimeMillis() - pos.entryTime) / (60 * 60 * 1000.0)
        
        // Track best recovery
        if (pnlPct > pos.recoveryHighPct) {
            pos.recoveryHighPct = pnlPct
        }
        
        // ─── EXIT CONDITIONS (FLUID) ───
        val targetRecovery = getFluidRecoveryTarget()
        val stopLoss = getFluidStopLoss()
        
        // V5.0.7389 — sliding locks arm from the start (lane doctrine): the shared
        // give-back lock and the fluid profit floor (+10% peak locks ~+7%) ratchet
        // with the recovery peak, before and after the target half is banked.
        if (com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(pos.recoveryHighPct, pnlPct, "DIP_HUNTER")) {
            ErrorLogger.info(TAG, "📉🔒 RECOVERY LOCK! $mint | peak=${pos.recoveryHighPct.fmt(1)}% now=${pnlPct.fmt(1)}%")
            return DipExitSignal.RECOVERY_TARGET
        }
        val dipHoldSec7389 = (System.currentTimeMillis() - pos.entryTime) / 1000.0
        val dipProfitFloor7389 = FluidLearningAI.fluidProfitFloor(pos.recoveryHighPct, holdSeconds = dipHoldSec7389, lane = "DIP_HUNTER")
        if (pnlPct < dipProfitFloor7389) {
            ErrorLogger.info(TAG, "📉🔒 RECOVERY FLOOR! $mint | peak=${pos.recoveryHighPct.fmt(1)}% now=${pnlPct.fmt(1)}% < +${dipProfitFloor7389.toInt()}%")
            return DipExitSignal.RECOVERY_TARGET
        }

        // 1. MAX RECOVERY — the pre-dip high is the resistance a dip recovers to;
        // the whole bag closes there (or at 2x target, whichever is further).
        val priorHighPct = if (pos.entryPrice > 0.0 && pos.highPrice > pos.entryPrice)
            (pos.highPrice / pos.entryPrice - 1.0) * 100.0 * 0.95 else 0.0
        val maxRecovery = maxOf(targetRecovery * 2, priorHighPct)
        if (pnlPct >= maxRecovery) {
            ErrorLogger.info(TAG, "📉🏆 MAX RECOVERY! $mint | +${pnlPct.fmt(1)}% (target was ${targetRecovery.toInt()}%)")
            return DipExitSignal.MAX_RECOVERY
        }
        
        // 2. TARGET RECOVERY - FLUID. V5.0.7389 — banks half and lets the
        // other half ride toward the pre-dip high instead of closing the lot.
        if (!pos.recoveryBanked && pnlPct >= targetRecovery) {
            // The canonical receipt, not the proposal, marks this recovery as banked.
            ErrorLogger.info(TAG, "📉✅ TARGET HIT! $mint | +${pnlPct.fmt(1)}% (fluid target: ${targetRecovery.toInt()}%) — banking half")
            return DipExitSignal.PARTIAL_TAKE
        }
        
        // 3a. V5.0.7744 — STRUCTURAL STOP: the reclaim failed back under the bounce low
        // the entry was confirmed on (Field Manual §4D: invalidation below the sweep low).
        if (pos.bounceLow > 0.0 && currentPrice > 0.0 && currentPrice < pos.bounceLow * 0.98) {
            ErrorLogger.info(TAG, "📉🛑 STRUCTURE STOP! $mint | price under bounce low ${pos.bounceLow.fmtPrice()}")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DIP_STRUCTURE_STOP_7744") } catch (_: Throwable) {}
            return DipExitSignal.STOP_LOSS
        }

        // 3. STOP LOSS - FLUID
        if (pnlPct <= stopLoss) {
            ErrorLogger.info(TAG, "📉🛑 STOP LOSS! $mint | ${pnlPct.fmt(1)}% (fluid SL: ${stopLoss.toInt()}%)")
            return DipExitSignal.STOP_LOSS
        }
        
        // 4. DEATH SPIRAL - Liquidity collapsing
        if (liquidityCollapse8527) {
            ErrorLogger.info(TAG, "📉💀 DEATH SPIRAL! $mint | liq dropped 50%+")
            return DipExitSignal.DEATH_SPIRAL
        }
        
        // 5. TIME EXIT
        if (holdHours >= MAX_HOLD_HOURS) {
            ErrorLogger.info(TAG, "📉⏱ TIME EXIT! $mint | ${pnlPct.fmt(1)}% @ ${holdHours.fmt(1)}h")
            return DipExitSignal.TIME_EXIT
        }
        
        // 6. Protect profits - if recovered 15%+ then dropped back to 5%
        // V5.0.7389 — a banked runner half never goes back under breakeven+2.
        if ((pos.recoveryHighPct >= 15 && pnlPct <= 5) || (pos.recoveryBanked && pnlPct <= 2.0)) {
            ErrorLogger.info(TAG, "📉📉 RECOVERY FADE! $mint | peak=${pos.recoveryHighPct.fmt(1)}% now=${pnlPct.fmt(1)}%")
            return DipExitSignal.RECOVERY_TARGET
        }
        
        return DipExitSignal.HOLD
    }
    
    internal fun ownsTerminalDipA06(pos: DipPosition, receiptPositionId: String, mint: String, mode: String, terminal: Boolean): Boolean =
        terminal && pos.positionIdA06.isNotBlank() && pos.positionIdA06 == receiptPositionId &&
            pos.mint == mint && mode == (if (pos.isPaper) "paper" else "live")

    @Suppress("UNUSED_PARAMETER") // Mark is retained for caller compatibility; never a settled sale input.
    fun closeDip(mint: String, exitPrice: Double, exitSignal: DipExitSignal,
                 canonicalSlice8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527? = null) {
        val receipt = canonicalSlice8527 ?: return
        val pos = synchronized(activeDips) { activeDips[mint] } ?: return
        if (!ownsTerminalDipA06(pos, receipt.positionId, receipt.mint, receipt.mode, receipt.terminal)) return
        if (!com.lifecyclebot.engine.SpecialistCloseProjection7858.mayClose(mint, pos.isPaper, pos.entryTime)) return
        val row = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(receipt.positionId) ?: return
        if (!receipt.belongsToHistory8527(row) ||
            !com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(row.lane).equals("DIP_HUNTER", true)) return
        val whole8527 = com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(row)
        if (!whole8527.returnPct.isFinite() || !receipt.realizedPnlSol.isFinite()) return
        if (!activeDips.remove(mint, pos)) return
        // Prior actual partial cash was already banked; classify with whole net, but only add this terminal slice.
        val pnlPct = whole8527.returnPct
        val pnlSol = receipt.realizedPnlSol
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(pos.mint, pos.symbol, "DIP_HUNTER", "DIP_CLOSE", pnlPct.toInt().coerceIn(-100, 100), "exit_${exitSignal.name}_pnl_${pnlPct.fmt(2)}") } catch (_: Throwable) {}
        
        // Lamport precision: ordinary 0.001 SOL slices must not disappear at a 0.01 SOL rounding boundary.
        dailyPnlLamports8527.addAndGet(Math.round(pnlSol * SOL_LAMPORTS_8527))

        // V5.9.328: Use pnlPct>=1.0 for win tracking (unified threshold)
        if (pnlPct >= 1.0) {
            dailyWins.incrementAndGet()
            dipBalanceLamports8527.addAndGet(Math.round(pnlSol * 0.40 * SOL_LAMPORTS_8527))  // 40% compound
        } else {
            dailyLosses.incrementAndGet()
        }
        
        // Record to FluidLearningAI
        // V5.9.328 FIX: was pnlSol > 0 (counts any tiny gain as win, ignores fees).
        // Unified to pnlPct >= 1.0 threshold — consistent with ShitCoin/Moonshot/BlueChip.
        val isWin = pnlPct > 0.0  // V5.9.408: restored pre-225 threshold
        try {
            if (pos.isPaper) {
                FluidLearningAI.recordSubTraderTrade(isWin)
            } else {
                FluidLearningAI.recordSubTraderTrade(isWin)
            }
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "FluidLearning update failed: ${e.message}")
        }
        
        ErrorLogger.info(TAG, "📉 DIP CLOSED: ${pos.symbol} | " +
            "${exitSignal.name} | " +
            "P&L: ${if (pnlSol >= 0) "+" else ""}${pnlSol.fmt(4)} SOL (${pnlPct.fmt(1)}%) | " +
            "Daily: ${dailyWins.get()}W/${dailyLosses.get()}L")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // FLUID THRESHOLDS
    // ═══════════════════════════════════════════════════════════════════════════
    
    // V4.1.2: Lowered bootstrap conf from 65% to 25% + boost system
    private const val DIP_CONF_BOOTSTRAP = 18   // V5.9.266: moderate (was 15 at V5.9.263)
    private const val DIP_CONF_MATURE = 50      // Build up to 50% as we scale
    private const val DIP_CONF_BOOST_MAX = 10.0 // 10% bootstrap boost (decays as we learn)
    
    /**
     * V4.1.2: Bootstrap confidence boost for DipHunter layer
     * Starts at +10% and decays to 0% as learning progresses
     */
    private fun getBootstrapConfBoost(): Double {
        val progress = FluidLearningAI.getLearningProgress()
        return DIP_CONF_BOOST_MAX * (1.0 - progress).coerceIn(0.0, 1.0)
    }
    
    private fun getFluidConfidenceThreshold(): Int {
        val progress = FluidLearningAI.getLearningProgress()
        val baseConf = DIP_CONF_BOOTSTRAP + (DIP_CONF_MATURE - DIP_CONF_BOOTSTRAP) * progress
        val boost = getBootstrapConfBoost()
        return (baseConf + boost).toInt()
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getActiveDips(): List<DipPosition> {
        return synchronized(activeDips) { activeDips.values.toList() }
    }
    
    fun hasDip(mint: String): Boolean = activeDips.containsKey(mint)

    /**
     * V5.0.7389 — the recovery partial filled: book the banked slice's P&L into the
     * lane's daily ledger now and shrink what closeDip will book for the remainder.
     */
    /** V5.0.8527 — capture the native generation before execution; project only the applied canonical slice. */
    fun partialProjection8527(ts: com.lifecyclebot.data.TokenState):
        (com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?) -> Boolean {
        return com.lifecyclebot.engine.truth.NativePartialProjection8527.capture8527(
            activeDips, ts, { it.isPaper }, { pos, receipt ->
                // entrySol stays the original basis; closeDip multiplies it by remainingFrac.
                pos.copy(remainingFrac = if (pos.entrySol > 0.0) receipt.remainingCostSol / pos.entrySol else 0.0,
                    recoveryBanked = true)
            },
            applied = { _, _, receipt ->
                dailyPnlLamports8527.addAndGet(Math.round(receipt.realizedPnlSol * SOL_LAMPORTS_8527))
                if (receipt.realizedPnlSol > 0.0) dipBalanceLamports8527.addAndGet(Math.round(receipt.realizedPnlSol * 0.40 * SOL_LAMPORTS_8527))
            },
        )
    }



    
    fun getDailyPnlSol(): Double = dailyPnlLamports8527.get() / SOL_LAMPORTS_8527
    
    data class DipStats(
        val dailyHunts: Int,
        val dailyWins: Int,
        val dailyLosses: Int,
        val dailyPnlSol: Double,
        val activeDips: Int,
        val winRate: Double,
    )
    
    fun getStats(): DipStats {
        val totalTrades = dailyWins.get() + dailyLosses.get()
        return DipStats(
            dailyHunts = dailyHunts.get(),
            dailyWins = dailyWins.get(),
            dailyLosses = dailyLosses.get(),
            dailyPnlSol = dailyPnlLamports8527.get() / SOL_LAMPORTS_8527,
            activeDips = activeDips.size,
            winRate = if (totalTrades > 0) dailyWins.get().toDouble() / totalTrades * 100 else 0.0,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HELPERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun Double.fmt(decimals: Int): String = String.format("%.${decimals}f", this)
    private fun Double.fmtPrice(): String = if (this < 0.01) String.format("%.8f", this) else String.format("%.6f", this)

    // V5.9.985 persistence; 8527 explicitly migrates old centi-SOL counters to lamports.
    fun exportState(): String = try {
        val o = org.json.JSONObject()
        o.put("dailyPnlLamports8527", dailyPnlLamports8527.get())
        o.put("dipBalanceLamports8527", dipBalanceLamports8527.get())
        // Rounded compatibility fields are export-only; a new reader always prefers the exact units above.
        o.put("dailyPnlSolBps", Math.round(dailyPnlLamports8527.get() / 10_000_000.0))
        o.put("dipBalanceBps", Math.round(dipBalanceLamports8527.get() / 10_000_000.0))
        o.put("dailyHunts", dailyHunts.get())
        o.put("dailyWins", dailyWins.get())
        o.put("dailyLosses", dailyLosses.get())
        o.toString()
    } catch (_: Throwable) { "{}" }

    fun importState(json: String) {
        try {
            val o = org.json.JSONObject(json)
            dailyPnlLamports8527.set(if (o.has("dailyPnlLamports8527"))
                o.optLong("dailyPnlLamports8527", 0L)
                else Math.round(o.optLong("dailyPnlSolBps", 0L).toDouble() * 10_000_000.0))
            dipBalanceLamports8527.set(if (o.has("dipBalanceLamports8527"))
                o.optLong("dipBalanceLamports8527", 1_000_000_000L)
                else Math.round(o.optLong("dipBalanceBps", 100L).toDouble() * 10_000_000.0))
            dailyHunts.set(o.optInt("dailyHunts", 0))
            dailyWins.set(o.optInt("dailyWins", 0))
            dailyLosses.set(o.optInt("dailyLosses", 0))
        } catch (_: Throwable) { /* corrupt — start fresh */ }
    }
}
