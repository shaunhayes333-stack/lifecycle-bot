package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.ErrorLogger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * 💩 SHITCOIN EXPRESS - "QUICK RIDE MODE" v1.0
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * 🚂💩💨 ALL ABOARD THE POOP TRAIN! 💨💩🚂
 * 
 * This is the AGGRESSIVE sibling of ShitCoinTraderAI. While ShitCoin layer
 * focuses on careful evaluation and risk management, ShitCoinExpress is
 * designed for ONE thing: catching EXPLOSIVE moves and riding them FAST.
 * 
 * TARGET: +30% minimum profits or GTFO
 * 
 * PHILOSOPHY:
 * - Get in FAST on momentum ignition
 * - Ride the wave up aggressively
 * - Get out IMMEDIATELY when momentum fades
 * - Accept that some trades will be total losses (tight stops)
 * - The winners will be 30-100%+ so they cover the losers
 * 
 * REQUIREMENTS:
 * - Must have EXISTING positive momentum (no "catching knives")
 * - Must have HIGH buy pressure (60%+ buys in last 5 min)
 * - Must have ACCELERATING volume
 * - Token must be "hot" - social buzz, trending, DEX boosted
 * 
 * This mode is NOT for everyone. It's high octane, high risk, but when
 * it hits... 🚀💩🚀
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object ShitCoinExpress {
    // V5.0.8605 — chaseExtended8555 (refuse 5 m > +12 % or continuation > +20 %) is deleted: on EXPRESS's own labelled
    // decisions the coins it refused netted -0.1 %/decision managed with 3.7 % going +100 % (n561), the coins it allowed
    // -2.7 % / 1.6 % (n1,445). The continuation desk was turning away its strongest continuations.

    
    private const val TAG = "💩Express"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION - Aggressive for quick rides
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Market cap limits - Match BotService gate ($300K)
    internal const val MAX_MARKET_CAP_USD = 300_000.0  // V5.5: Was $20K — too restrictive, now matches BotService gate
    // V5.9.1492 — DEAD-QUIET FIX: 2_000 -> 1_000. Snapshot 5.0.3498 showed the
    // live PumpPortal flow at $1,820-2,044 mcap — roughly HALF the fresh launches
    // fell below the $2K floor and were rejected MCAP_TOO_LOW, so EXPRESS went
    // silent (0 rides). The rest of the meme lane already trades these via the
    // $1K liquidity intake floor; EXPRESS should see the same universe. $1K keeps
    // out only true dust while admitting the fresh-launch band EXPRESS exists for.
    internal const val MIN_MARKET_CAP_USD = 1_000.0    // At least $1K (was $2K)

    // V5.6.8: Lowered momentum requirements to actually trigger during bootstrap
    private const val MIN_MOMENTUM_PCT = 3.0          // V5.9.343: walk-back to pre-V5.9.194
    // V5.9.686 — lowered 50→45 to match BotService pre-filter; tokens with ~50%
    // buy pressure from PumpPortal now pass the internal gate as well.
    private const val MIN_BUY_PRESSURE_PCT = 45.0     // V5.9.686: lowered from 50.0
    
    // Position sizing - SMALL but FAST
    private const val BASE_POSITION_SOL = 0.05        // Tiny base
    // V5.0.7389 — was 3.0 under a "never exceed 0.1" design note: the fastest,
    // least-confirmed lane could size 12x QUALITY. Small but fast, as designed.
    private const val MAX_POSITION_SOL = 0.25
    private const val MAX_CONCURRENT_RIDES = 50       // V5.9.495z12: 20→50 — never choke trader volume
    
    // AGGRESSIVE take profits
    private const val MIN_TAKE_PROFIT_PCT = 30.0      // Minimum 30% or don't bother
    private const val TARGET_TAKE_PROFIT_PCT = 50.0   // Target 50%
    private const val MOONSHOT_TAKE_PROFIT_PCT = 100.0 // Let moonshots run
    
    // TIGHT stop losses - Cut fast if wrong
    private const val STOP_LOSS_PCT = -8.0            // Very tight 8%
    // V5.0.9336 — this desk's own trade-1 contract, read by FieldManual7715.mandateFor (was one shared mandate per lane family)
    internal const val DESK_TARGET_PCT_9336 = MIN_TAKE_PROFIT_PCT
    internal const val DESK_STOP_PCT_9336 = -STOP_LOSS_PCT
    private const val TRAILING_STOP_PCT = 5.0         // Super tight trailing
    
    // V5.2: Removed max hold time - let runners run!
    private const val IDEAL_HOLD_MINUTES = 20          // V5.2: Increased from 5 to 20 mins
    
    // Daily limits
    private const val DAILY_MAX_LOSS_SOL = 2.0       // Small daily cap
    private const val DAILY_MAX_RIDES = 500           // Max 500 express rides/day
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    @Volatile var isPaperMode: Boolean = true
    
    private val dailyPnlLamports8527 = AtomicLong(0)
    private val dailyRides = AtomicInteger(0)
    private val dailyWins = AtomicInteger(0)
    private val dailyLosses = AtomicInteger(0)
    private val expressBalanceLamports8527 = AtomicLong(500_000_000L)  // Start with 0.5 SOL
    
    private val liveRidesA24 = ConcurrentHashMap<String, ExpressRide>()
    private val paperRidesA24 = ConcurrentHashMap<String, ExpressRide>()
    private fun rideBookA24(isPaper: Boolean) = if (isPaper) paperRidesA24 else liveRidesA24
    internal fun activeRideA24(mint: String, isPaper: Boolean): ExpressRide? = rideBookA24(isPaper)[mint]
    
    // Track "hot" tokens we've already tried to avoid re-entry
    private val recentRides = ConcurrentHashMap<String, Long>()
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE - V5.6.29c
    // ═══════════════════════════════════════════════════════════════════════════
    
    private var prefs: android.content.SharedPreferences? = null
    private var lastSaveTime = 0L
    private const val SAVE_THROTTLE_MS = 10_000L
    
    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("shitcoin_express_ai", android.content.Context.MODE_PRIVATE)
        restore()
        ErrorLogger.info(TAG, "🚂 ShitCoinExpress persistence initialized")
    }
    
    private fun restore() {
        val p = prefs ?: return
        expressBalanceLamports8527.set(p.getLong("expressBalanceLamports8527",
            legacySolBpsToLamports8527(p.getLong("expressBalanceBps", 50))))
        
        val savedDay = p.getLong("savedDay", 0)
        val currentDay = System.currentTimeMillis() / (24 * 60 * 60 * 1000)
        if (savedDay == currentDay) {
            dailyPnlLamports8527.set(p.getLong("dailyPnlLamports8527",
                legacySolBpsToLamports8527(p.getLong("dailyPnlSolBps", 0))))
            dailyRides.set(p.getInt("dailyRides", 0))
            dailyWins.set(p.getInt("dailyWins", 0))
            dailyLosses.set(p.getInt("dailyLosses", 0))
        }
        ErrorLogger.info(TAG, "🚂 RESTORED: balance=${expressBalanceLamports8527.get()/1_000_000_000.0} | wins=${dailyWins.get()} losses=${dailyLosses.get()}")
    }
    
    fun save(force: Boolean = false) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveTime < SAVE_THROTTLE_MS) return
        lastSaveTime = now
        
        p.edit().apply {
            putLong("expressBalanceLamports8527", expressBalanceLamports8527.get())
            // Preserve legacy keys for downgrade readers; current restores always prefer exact lamports.
            putLong("expressBalanceBps", Math.round(expressBalanceLamports8527.get() / 10_000_000.0))
            putLong("savedDay", now / (24 * 60 * 60 * 1000))
            putLong("dailyPnlLamports8527", dailyPnlLamports8527.get())
            putLong("dailyPnlSolBps", Math.round(dailyPnlLamports8527.get() / 10_000_000.0))
            putInt("dailyRides", dailyRides.get())
            putInt("dailyWins", dailyWins.get())
            putInt("dailyLosses", dailyLosses.get())
            apply()
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class ExpressRide(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entrySol: Double,
        val entryTime: Long,
        val entryMomentum: Double,
        val entryBuyPressure: Double,
        val isPaper: Boolean,
        var highWaterMark: Double = entryPrice,
        var trailingStop: Double = entryPrice * (1 - abs(STOP_LOSS_PCT) / 100),
        var ridePhase: RidePhase = RidePhase.BOARDING,
        // V5.9.168 — shared laddered profit-lock
        var peakPnlPct: Double = 0.0,
        var partialRungsTaken: Int = 0,
        val positionIdA24: String = "",
    )
    
    enum class RidePhase(val emoji: String) {
        BOARDING("🎫"),      // Just entered
        ACCELERATING("🚀"),  // Gaining momentum
        CRUISING("🚂"),      // Steady gains
        BRAKING("🛑"),       // Momentum fading
        CRASHED("💥"),       // Hit stop loss
    }
    
    data class ExpressSignal(
        val shouldRide: Boolean,
        val positionSizeSol: Double,
        val confidence: Int,
        val reason: String,
        val rideType: RideType,
        val estimatedGainPct: Double,
    )
    
    enum class RideType(val emoji: String, val targetPct: Double) {
        QUICK_FLIP("⚡", 30.0),     // Fast 30% flip
        MOMENTUM_RIDE("🚂", 50.0),  // Solid momentum ride
        MOONSHOT_EXPRESS("🚀", 100.0), // Full send moonshot
        NO_RIDE("❌", 0.0),
    }
    
    enum class ExitSignal {
        TAKE_PROFIT_30,
        TAKE_PROFIT_50,
        TAKE_PROFIT_100,
        STOP_LOSS,
        TRAILING_STOP,
        TIME_EXIT,
        MOMENTUM_DEATH,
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
        ErrorLogger.info(TAG, "💩🚂 SHITCOIN EXPRESS initialized (ONE-TIME) | " +
            "mode=${if (paperMode) "PAPER" else "LIVE"} | " +
            "target=+${MIN_TAKE_PROFIT_PCT.toInt()}% | " +
            "maxHold=UNLIMITED")
    }

    /** V5.9.761 — Per-loop paper/live mode sync.
     *  The class-level @Volatile isPaperMode is set ONCE by init() which is
     *  guarded by `initialized`. Without this updater, toggling paper↔live
     *  from the UI never propagates to Express, and the trader keeps placing
     *  paper trades while the rest of the universe goes live (operator
     *  reported regression: "meme trader running live, sub-traders still
     *  paper"). Mirrors setTradingMode() in CashGen/ShitCoin/BlueChip/
     *  Moonshot/Quality. Cheap volatile write — safe to call every loop. */
    fun setTradingMode(paperMode: Boolean) {
        if (isPaperMode != paperMode) {
            isPaperMode = paperMode
            ErrorLogger.info(TAG, "💩🚂 mode switched → ${if (paperMode) "PAPER" else "LIVE"}")
        }
    }
    
    fun resetDaily() {
        dailyPnlLamports8527.set(0)
        dailyRides.set(0)
        dailyWins.set(0)
        dailyLosses.set(0)
        recentRides.clear()
        ErrorLogger.info(TAG, "💩🚂 Express daily stats reset")
    }
    
    fun isEnabled(): Boolean = true
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CORE EVALUATION - Express ride qualification
    // ═══════════════════════════════════════════════════════════════════════════
    
    /** Remaining continuation quality, shared with this lane's market-sweep ranking. */
    internal fun continuationPoints9296(effectiveMomentum: Double, fluidMinMomentum: Double): Int = when {
        effectiveMomentum in 7.0..15.0 -> 25
        effectiveMomentum in 4.0..<7.0 -> 20
        effectiveMomentum in 15.0..22.0 -> 14
        effectiveMomentum in fluidMinMomentum..<4.0 -> 12
        effectiveMomentum > 22.0 -> 5
        else -> 0
    }

    internal fun entryMomentum8670(momentum: Double, observed: Boolean, minimum: Double,
                                   buyPressurePct: Double, fluidMinBuyPressure: Double, volumeChange: Double): Double {
        val flowIgnitionProxy7449 = !observed && momentum == 0.0 &&
            buyPressurePct >= maxOf(58.0, fluidMinBuyPressure + 8.0) && volumeChange >= 1.5
        return if (flowIgnitionProxy7449) minimum else momentum
    }

    fun evaluate(
        mint: String,
        symbol: String,
        currentPrice: Double,
        marketCapUsd: Double,
        liquidityUsd: Double,
        momentum: Double,           // Current momentum %
        buyPressurePct: Double,     // Buy pressure % (buys vs sells)
        volumeChange: Double,       // Volume change vs avg (1.0 = normal)
        priceChange5Min: Double,    // Price change in last 5 mins
        isTrending: Boolean,
        isBoosted: Boolean,
        tokenAgeMinutes: Double,
        momentumObserved: Boolean = momentum != 0.0,
    ): ExpressSignal {
        
        // ═══════════════════════════════════════════════════════════════════
        // EXPRESS FILTERS - Only the hottest tokens
        // ═══════════════════════════════════════════════════════════════════
        
        // Check daily limits
        if (dailyRides.get() >= DAILY_MAX_RIDES) {
            return noRide("DAILY_LIMIT: ${dailyRides.get()}/$DAILY_MAX_RIDES rides")
        }
        
        // V5.0.4223 — lane-local daily loss soft-shapes Express into a
        // recovery probe instead of hard-amputing the fastest meme lane. Global
        // SecurityGuard/KillSwitch still owns catastrophic daily drawdown.
        val dailyPnl = dailyPnlLamports8527.get() / 1_000_000_000.0
        val dailyLossSizeMult8527 = dailyLossSizeMultiplier8527(dailyPnl)
        val dailyLossRecoveryProbe = dailyLossSizeMult8527 < 1.0
        if (dailyLossRecoveryProbe) {
            ErrorLogger.warn(TAG, "💩🚂 EXPRESS_DAILY_LOSS_RECOVERY_PROBE_4223: pnl=${dailyPnl.fmt(2)}◎ cap=${DAILY_MAX_LOSS_SOL.fmt(2)}◎ — size×0.35")
        }
        
        // V5.0.7552 — activeRides is exit/UI projection state only.
        // Canonical occupancy and execution slot authorities own open eligibility.
        if (rideBookA24(isPaperMode).size >= MAX_CONCURRENT_RIDES) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXPRESS_LOCAL_CAP_OBSERVED_7552")
        } catch (_: Throwable) {}
        if (hasRide(mint, isPaperMode)) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXPRESS_LOCAL_OCCUPANCY_OBSERVED_7552")
        } catch (_: Throwable) {}
        

        // Recently tried this token?
        val lastRide = recentRides[mint]
        if (lastRide != null && System.currentTimeMillis() - lastRide < 30 * 60 * 1000) {
            return noRide("RECENT_RIDE: waited < 30min")
        }
        
        // Market cap check
        if (marketCapUsd > MAX_MARKET_CAP_USD) {
            return noRide("MCAP_TOO_HIGH: \$${(marketCapUsd/1000).toInt()}K")
        }
        // V5.0.7971 — $0 is an unhydrated mcap (unknown), not a tiny one: 5.0.7964 refused
        // 3,695 of 3,740 EXPRESS reads as "MCAP_TOO_LOW: $0" while the lane's 60-minute labels
        // ran n72 +28.3% net (19% runners). Same rule ShitCoin adopted in V5.9.160.
        // V5.0.8719 — EXPRESS read its floor as a fixed number; it is the lane's fluid floor like the other meme lanes'.
        if (marketCapUsd > 0.0 && marketCapUsd < com.lifecyclebot.engine.market.LaneHunter7297.floorFor("EXPRESS", MIN_MARKET_CAP_USD)) {
            return noRide("MCAP_TOO_LOW: \$${marketCapUsd.toInt()}")
        }
        
        // Minimum liquidity — V5.0.8140: an unread pool defers (never "low"); a real one below $1k refuses, naming EXPRESS.
        com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.laneLiquidityRefusal8140("EXPRESS", liquidityUsd, com.lifecyclebot.engine.cortex.LaneCheatSheet8323.EXPRESS_MIN_LIQ_8323, mint)?.let { return noRide(it) }  // V5.0.8606 — one EXPRESS floor ($500, was a 1_000.0 literal)
        
        // ═══════════════════════════════════════════════════════════════════
        // EXPRESS REQUIREMENTS - Must have MOMENTUM
        // ═══════════════════════════════════════════════════════════════════
        //
        // V5.9.117: Fluid bootstrap gates. Fresh-launch tokens (age<3 min) have
        // zero history-based momentum yet, so the old hard 3% gate blocked every
        // Express ride during learning. During bootstrap (learning<0.5) we
        // accept 1.0% momentum OR a strong buy-pressure proxy; mature phase
        // keeps the original 3% / 50% discipline.
        val learningProgress = FluidLearningAI.getLearningProgress()
        val fluidMinMomentum = (1.0 + learningProgress * 2.0).coerceIn(1.0, MIN_MOMENTUM_PCT)
        val fluidMinBuyPressure = (45.0 + learningProgress * 5.0).coerceIn(45.0, MIN_BUY_PRESSURE_PCT)
        // Flow can stand in for missing price history. A measured flat or falling price is evidence.
        val effectiveMomentum = entryMomentum8670(momentum, momentumObserved, fluidMinMomentum,
            buyPressurePct, fluidMinBuyPressure, volumeChange)

        if (effectiveMomentum < fluidMinMomentum) {
            return noRide("NO_CONTINUATION: ${effectiveMomentum.fmt(1)}% < ${fluidMinMomentum.fmt(1)}% (learning=${(learningProgress*100).toInt()}%)")
        }

        // superseded by V5.0.8605 — the CHASE_EXTENDED refusal (chaseExtended8555) is removed; see the note on the object.
        
        // V5.0.9727 §A_COUNT_OF_BUYS_IS_ONE_READ_NOT_THE_ANSWER — repair order P1-07 ("ensure strong volume is not automatically interpreted as
        // directional demand"; "prevent single flow statistics from overriding complete evidence"). The WEAK_BUYS refusal here turned
        // on the SHARE OF TRANSACTIONS that were buys, which says nothing of their size. Read coin by coin on the owner's 15-18 Dec
        // exports the coins under the line ran as often as the coins over it (D9QQz +432 % at 11 %, 2e7K6 +2,038 % at 41 %, 3Fss1
        // +2,761 % at 36 %) and died less often. The share stays in the ride's score below, where a weak one earns 0 of its 22
        // points; the chart, sell-dominance, safety and exact-size gates after this lane are unchanged.
        
        // ═══════════════════════════════════════════════════════════════════
        // EXPRESS SCORING - How hot is this ride?
        // ═══════════════════════════════════════════════════════════════════
        
        var expressScore = 0
        var estimatedGain = MIN_TAKE_PROFIT_PCT
        
        // V5.0.7449 — score remaining continuation quality, not raw heat.
        // Sweet spots peak BEFORE parabolic extension; extreme values decay.
        val momentumScore = continuationPoints9296(effectiveMomentum, fluidMinMomentum)
        expressScore += momentumScore
        
        val buyScore = when {
            buyPressurePct in 62.0..75.0 -> 22
            buyPressurePct in 56.0..<62.0 -> 16
            buyPressurePct > 75.0 -> 16
            buyPressurePct >= fluidMinBuyPressure -> 8
            else -> 0
        }
        expressScore += buyScore
        
        val volumeScore = when {
            volumeChange in 1.5..3.5 -> 18
            volumeChange in 1.1..<1.5 -> 10
            volumeChange > 3.5 -> 10   // useful, but often already visible/FOMO
            else -> 0
        }
        expressScore += volumeScore
        
        val priceScore = when {
            priceChange5Min in 2.0..8.0 -> 20
            priceChange5Min in 0.5..<2.0 -> 12
            priceChange5Min in 8.0..12.0 -> 14
            priceChange5Min in 12.0..20.0 -> 5
            else -> 0
        }
        expressScore += priceScore
        
        // Trending/boosted are lagging visibility, weak evidence only.
        var trendScore = 0
        if (isTrending) trendScore += 2
        if (isBoosted) trendScore += 1
        expressScore += trendScore
        
        // Age bonus - Sweet spot is 5-60 mins (0-60)
        val ageScore = when {
            tokenAgeMinutes < 5 -> 5     // Too fresh, risky
            tokenAgeMinutes < 15 -> 7
            tokenAgeMinutes < 60 -> 10   // Sweet spot
            tokenAgeMinutes < 120 -> 7
            else -> 3
        }
        expressScore += ageScore
        
        // V5.9.236 build-fix: compute metaTrustMult BEFORE using it in confidence
        val metaTrustMult: Double = try {
            val metaPerf = com.lifecyclebot.v3.scoring.MetaCognitionAI.getAllLayerPerformance()
            val layer = metaPerf[com.lifecyclebot.v3.scoring.MetaCognitionAI.AILayer.SHITCOIN_EXPRESS]
            (layer?.trustMultiplier ?: 1.0).coerceIn(0.75, 1.30)
        } catch (_: Exception) { 1.0 }
        
        // Calculate confidence
        val confidence = ((expressScore / 95.0) * 100 * metaTrustMult).toInt().coerceIn(0, 100)
        
        // ═══════════════════════════════════════════════════════════════════
        // ═══════════════════════════════════════════════════════════════════
        // V5.9.230 — INTELLIGENCE GATE: MetaCognition + Education + BehaviorAI
        // ═══════════════════════════════════════════════════════════════════

        // V5.0.4325 — Express intelligence warnings are soft shaping, not
        // lane-amputating non-safety vetoes. True hard safety remains upstream.
        var expressIntelligenceSoftMult4325 = 1.0

        // 1. BehaviorAI tilt protection
        try {
            if (com.lifecyclebot.v3.scoring.BehaviorAI.isTiltProtectionActive()) {
                expressIntelligenceSoftMult4325 = minOf(expressIntelligenceSoftMult4325, 0.35)
                ErrorLogger.warn(TAG, "💩🚂 EXPRESS_TILT_SOFT_SHAPE_4325: BehaviorAI tilt active — size×0.35, no hard noRide")
            }
        } catch (_: Exception) {}

        // 2. SymbolicExitReasoner — high exit urgency = size down, don't amputate
        try {
            val symSnap = com.lifecyclebot.engine.SymbolicExitReasoner.getSignalSnapshot(symbol, mint)
            val urgencySignals = listOfNotNull(
                symSnap["BehaviorTilt"], symSnap["CrossRegime"],
                symSnap["Fragility"], symSnap["PortfolioHeat"],
            )
            val avgUrgency = if (urgencySignals.isNotEmpty()) urgencySignals.average() else 0.0
            if (avgUrgency > 0.80) {
                val symbolicMult4325 = if (avgUrgency > 0.92) 0.35 else 0.45
                expressIntelligenceSoftMult4325 = minOf(expressIntelligenceSoftMult4325, symbolicMult4325)
                ErrorLogger.warn(TAG, "💩🚂 EXPRESS_SYMBOLIC_SOFT_SHAPE_4325: urgency=${avgUrgency.fmt(2)} — size×${symbolicMult4325.fmt(2)}, no hard noRide")
            }
        } catch (_: Exception) {}

        // 3. MetaCognitionAI — trust multiplier already applied to confidence above (V5.9.236)

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.933 — HARVARD BRAIN PATTERN MEMORY (Pass 3: Express lane).
        //
        // ShitCoinExpress already consumed EducationSubLayerAI.applyMuteBoost
        // (binary mute), but NOT approvalBoostFor (cross-trade pattern memory
        // — finer-grained, [-4,+10] continuous nudge). These are different
        // APIs reading different memory banks; we want BOTH.
        // Bounded nudge clamp; fail-open per FDG doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val harvardSig = mapOf(
                "EXPRESS_TRADER" to expressScore.coerceIn(0, 100),
                "MOMENTUM"       to momentumScore,
                "BUY_PRESSURE"   to buyScore,
                "VOLUME"         to volumeScore,
                "PRICE_5MIN"     to priceScore,
                "TREND"          to trendScore,
                "TOKEN_AGE"      to ageScore,
            ).filterValues { it > 0 }
            val (harvardNudge, harvardReason) = EducationSubLayerAI.approvalBoostFor(harvardSig)
            if (harvardNudge != 0) {
                expressScore = (expressScore + harvardNudge).coerceAtLeast(0)
                ErrorLogger.debug(TAG, "🎓 EXPRESS HARVARD: nudge=${if (harvardNudge >= 0) "+" else ""}$harvardNudge | $harvardReason → score=$expressScore")
            }
            val harvardComponents = harvardSig.map { (k, v) ->
                ScoreComponent(name = k, value = v, reason = "express_harvard")
            }
            EducationSubLayerAI.recordEntryScores(mint, harvardComponents)
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // 4. EducationSubLayerAI — score/size shaping, never hard mute.
        // V5.0.4225: Express is the fastest momentum lane; MUTE/SOFT_PENALTY
        // must become probe sizing, not noRide(), unless true hard safety fires.
        var educSizeMult = 1.0
        try {
            val (educScore, educMult, educStatus) = com.lifecyclebot.v3.scoring.EducationSubLayerAI.applyMuteBoost("SHITCOIN_EXPRESS", expressScore)
            if (educStatus == "MUTE" || educStatus == "SOFT_PENALTY") {
                educSizeMult = if (educStatus == "MUTE") 0.35 else 0.65
                expressScore = maxOf((expressScore * 0.70).toInt(), educScore.coerceAtLeast(0))
                ErrorLogger.warn(TAG, "💩🚂 EDU_MUTED_SOFT_SHAPE_4225: status=$educStatus x${educMult.fmt(2)} → size×$educSizeMult score=$expressScore")
            } else {
                expressScore = educScore.coerceAtLeast(0)
            }
        } catch (_: Exception) {}

        // FLUID THRESHOLD CHECK
        // ═══════════════════════════════════════════════════════════════════
        
        val minScore = getFluidScoreThreshold()
        if (expressScore < minScore) {
            return noRide("SCORE_TOO_LOW: $expressScore < $minScore")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // DETERMINE RIDE TYPE
        // ═══════════════════════════════════════════════════════════════════
        
        val rideType = when {
            expressScore >= maxOf(minScore, 65) &&
                effectiveMomentum in 5.0..18.0 &&
                buyPressurePct >= 62.0 &&
                priceChange5Min <= 12.0 -> {
                estimatedGain = 100.0
                RideType.MOONSHOT_EXPRESS
            }
            expressScore >= maxOf(minScore, 45) &&
                effectiveMomentum >= fluidMinMomentum &&
                priceChange5Min <= 15.0 -> {
                estimatedGain = 50.0
                RideType.MOMENTUM_RIDE
            }
            expressScore >= minScore -> {
                estimatedGain = 30.0
                RideType.QUICK_FLIP
            }
            else -> RideType.NO_RIDE
        }
        
        if (rideType == RideType.NO_RIDE) {
            return noRide("NO_QUALIFIED_RIDE")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // POSITION SIZING
        // ═══════════════════════════════════════════════════════════════════
        
        var positionSol = BASE_POSITION_SOL
        
        // Scale by confidence + education probe shaping
        positionSol *= (0.5 + confidence / 100.0) * educSizeMult
        
        // Scale by ride type
        positionSol *= when (rideType) {
            RideType.MOONSHOT_EXPRESS -> 1.5
            RideType.MOMENTUM_RIDE -> 1.2
            RideType.QUICK_FLIP -> 1.0
            else -> 0.0
        }
        
        // V5.9.990 — BehaviorAI wire-in (Doctrine #86 bounded soft-shape, fail-open).
        // Express was missing BehaviorAI's sizing + min-quality-grade signals
        // while every other V3 lane consumed them. Express score scale 0-30
        // mapped to grade: 25+ = A, 20+ = B, 15+ = C, else D (Express bar is
        // wider because the express criteria already require momentum/buy-pressure).
        var expressBehaviorSizeMult = 1.0
        var expressBehaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            expressBehaviorSizeMult = rawSize.coerceIn(0.5, 1.5)
            val inferredGrade = when {
                expressScore >= 25 -> "A"
                expressScore >= 20 -> "B"
                expressScore >= 15 -> "C"
                else -> "D"
            }
            val minGrade = com.lifecyclebot.v3.scoring.BehaviorAI.getMinQualityGrade()
            val order = mapOf("A" to 5, "B" to 4, "C" to 3, "D" to 2, "F" to 1)
            val candRank = order[inferredGrade] ?: 3
            val minRank  = order[minGrade.uppercase()] ?: 3
            if (candRank < minRank) expressBehaviorGradeMult = 0.7
        } catch (_: Throwable) { /* fail-open */ }
        positionSol *= (expressBehaviorSizeMult * expressBehaviorGradeMult)

        // V5.0.4325 / 4334 — cache-only edge + arb deck readback.
        // Warmed by board/close events; no scanner/executor hot-path API call.
        var expressUltimateEdgeSizeMult4325 = 1.0
        try {
            val edge4325 = com.lifecyclebot.engine.UltimateEdgeEngine.cached(mint, "EXPRESS")
            if (edge4325 != null) {
                // V5.0.7112 — accept the graph's negative verdict too.
                val scoreBoost4325 = edge4325.scoreBias.coerceIn(-4, 4)
                if (scoreBoost4325 != 0) expressScore = (expressScore + scoreBoost4325).coerceAtLeast(0)
                expressUltimateEdgeSizeMult4325 = edge4325.sizeMult.coerceIn(0.90, 1.08)
                ErrorLogger.debug(TAG, "💩🚂🧠 ULTIMATE_EDGE_EXPRESS_CACHE_SHAPE_4325: $symbol score+$scoreBoost4325 size×${expressUltimateEdgeSizeMult4325.fmt(2)}")
            }
        } catch (_: Throwable) { expressUltimateEdgeSizeMult4325 = 1.0 }
        positionSol *= expressUltimateEdgeSizeMult4325
        try {
            val arb4334 = com.lifecyclebot.v3.arb.ArbScannerAI.cachedOpportunity(mint)
            if (arb4334 != null) {
                val scoreBoost4334 = (arb4334.score / 25).coerceIn(1, 4)
                expressScore = (expressScore + scoreBoost4334).coerceAtLeast(0)
                val arbSize4334 = when (arb4334.band) {
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_STANDARD -> 1.08
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_MICRO -> 1.04
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_FAST_EXIT_ONLY -> 1.03
                    else -> 1.0
                }
                positionSol *= arbSize4334
                ErrorLogger.debug(TAG, "💩🚂⚖️ EXPRESS_ARB_DECK_CACHE_SHAPE_4334: $symbol ${arb4334.arbType}/${arb4334.band} score+$scoreBoost4334 size×${arbSize4334.fmt(2)}")
            }
        } catch (_: Throwable) { /* fail-open cache read */ }

        // V5.9.989 — Doctrine #87.15: every lane must consume
        // AutoCompoundEngine.getSizeMultiplier(). Express was the only meme
        // lane silently bypassing this — its sizes never reflected lifetime
        // P&L compounding while the other 7 lanes did, breaking sizing
        // symmetry across the meme stack. Apply BEFORE the max cap so the
        // cap continues to act as a hard ceiling.
        val autoCompoundMult = try {
            com.lifecyclebot.engine.AutoCompoundEngine.getSizeMultiplier()
        } catch (_: Throwable) { 1.0 } // fail-open per FDG doctrine
        positionSol *= autoCompoundMult

        // V5.9.1305 — calibration-aware shrink for net-negative bands.
        // EXPRESS sized on confidence+rideType+behavior but never on its own
        // realized per-band PnL. Wire the 1257 soft-shaper keyed on the SAME
        // "EXPRESS" bucket it records trades under (V3JournalRecorder layer).
        // Soft-shape, never veto, fail-open.
        try {
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult("EXPRESS", expressScore)
            if (calMult < 1.0) {
                positionSol *= calMult
                ErrorLogger.info(TAG, "💩🚂✨ EXPRESS CALIBRATION_SHRINK $symbol | band=S$expressScore size×$calMult (net-negative band)")
            }
        } catch (_: Throwable) { /* fail-open */ }

        // V5.9.1574 — Drawdown-aware Express sizing. Express is the fastest
        // path and can otherwise keep opening normal-size QUICK_FLIPs during a
        // defensive journal regime. Soft-shape only: never disables Express, but
        // when DrawdownCircuitAI says the market is damaged, Express becomes a
        // controlled probe until the journal recovers.
        try {
            val ddAgg = com.lifecyclebot.v3.scoring.DrawdownCircuitAI.getAggression()
            val ddMult = when {
                ddAgg < 0.30 -> 0.25
                ddAgg < 0.50 -> 0.35
                ddAgg < 0.80 -> 0.60
                else -> 1.0
            }
            if (ddMult < 1.0) {
                positionSol *= ddMult
                ErrorLogger.info(TAG, "💩🚂🛡️ EXPRESS_DRAWDOWN_SIZE $symbol | aggr=${ddAgg.fmt(2)} size×$ddMult")
            }
        } catch (_: Throwable) { /* fail-open */ }

        positionSol *= dailyLossSizeMult8527

        // Cap at max
        // V5.9.1571 — allow calibration/danger shrink to reach 0.01 probes.
        // EXPRESS is currently WR=0% / net-negative; keep samples, but don't force
        // a 0.02 minimum on known-red score bands.
        positionSol = positionSol.coerceIn(0.01, MAX_POSITION_SOL)
        
        ErrorLogger.info(TAG, "💩🚂 EXPRESS QUALIFIED: $symbol | " +
            "${rideType.emoji} ${rideType.name} | " +
            "score=$expressScore conf=$confidence% | " +
            "mom=${effectiveMomentum.fmt(1)}% buy=${buyPressurePct.toInt()}% chg5m=${priceChange5Min.fmt(1)}% | " +
            "size=${positionSol.fmt(4)} SOL | " +
            "target=${estimatedGain.toInt()}%")
        
        return ExpressSignal(
            shouldRide = true,
            positionSizeSol = positionSol,
            confidence = confidence,
            reason = "${rideType.emoji} continuation mom=${effectiveMomentum.toInt()}% buy=${buyPressurePct.toInt()}% chg5m=${priceChange5Min.toInt()}%",
            rideType = rideType,
            estimatedGainPct = estimatedGain,
        )
    }
    
    private fun noRide(reason: String): ExpressSignal {
        return ExpressSignal(
            shouldRide = false,
            positionSizeSol = 0.0,
            confidence = 0,
            reason = reason,
            rideType = RideType.NO_RIDE,
            estimatedGainPct = 0.0,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // RIDE MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun boardRide(
        mint: String,
        symbol: String,
        entryPrice: Double,
        entrySol: Double,
        momentum: Double,
        buyPressure: Double,
        isPaper: Boolean,
        positionIdA24: String = "",
    ) {
        val ride = ExpressRide(
            mint = mint,
            symbol = symbol,
            entryPrice = entryPrice,
            entrySol = entrySol,
            entryTime = System.currentTimeMillis(),
            entryMomentum = momentum,
            entryBuyPressure = buyPressure,
            isPaper = isPaper,
            positionIdA24 = positionIdA24,
        )
        
        bindRideA24(ride)
        dailyRides.incrementAndGet()
        recentRides[mint] = System.currentTimeMillis()

        // V5.9.1576 — do NOT write a second BUY journal row here. Express
        // now routes through executor.shitCoinBuy(), which already records the
        // real BUY. The old boardRide recordOpen produced paired BUY rows
        // (raw BUY + EXPRESS_BOARDED) for one execution, inflating EXEC_BUY,
        // churn, and expectancy. boardRide owns ride state only; close/learning
        // still flows through exitRide / executor sell paths.
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXPRESS_BOARD_STATE_ONLY") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(mint, symbol, "EXPRESS", "EXPRESS_BOARD", momentum.toInt().coerceIn(0, 100), "board_buy_${buyPressure.toInt()}_size_${entrySol.fmt(4)}") } catch (_: Throwable) {}

        ErrorLogger.info(TAG, "💩🎫 BOARDED: $symbol | " +
            "entry=${entryPrice.fmtPrice()} | " +
            "size=${entrySol.fmt(4)} SOL | " +
            "mom=${momentum.fmt(1)}% buy=${buyPressure.toInt()}%")
    }

    private fun bindRideA24(ride: ExpressRide) {
        val book = rideBookA24(ride.isPaper)
        synchronized(book) { book[ride.mint] = ride }
    }

    fun restoreRide(ride: ExpressRide) {
        bindRideA24(ride)
        ErrorLogger.warn(TAG, "💩🚂 EXPRESS RESTORED: ${ride.symbol} | entry=${ride.entryPrice.fmtPrice()} | mode=${if (ride.isPaper) "PAPER" else "LIVE"}")
    }
    
    fun checkExit(mint: String, currentPrice: Double, currentMomentum: Double, isPaper: Boolean): ExitSignal {
        val ride = activeRideA24(mint, isPaper) ?: return ExitSignal.HOLD

        val mark8527 = com.lifecyclebot.engine.OpenPnlSanity.inspect(ride.entryPrice, currentPrice,
            context = "ShitCoinExpress_6038/${ride.symbol}/${mint.take(8)}", emit = true)
        if (!mark8527.ok) return ExitSignal.HOLD
        val pnlPct = mark8527.pnlPct
        val holdMinutes = (System.currentTimeMillis() - ride.entryTime) / 60_000

        // V5.9.696 — Unconditional hard floor (Express). Flash rugs can hit before
        // the loop fires; -15% absolute stop regardless of any other gate.
        if (pnlPct <= -15.0) {
            ErrorLogger.warn(TAG, "💩🛑 EXPRESS HARD_FLOOR: ${ride.symbol} | ${pnlPct.fmt(1)}% — unconditional exit")
            return ExitSignal.STOP_LOSS
        }

        // Update high water mark + peak
        if (pnlPct > ride.peakPnlPct) ride.peakPnlPct = pnlPct

        // V5.9.696 — PeakDrawdownLock (was missing from Express).
        if (if (com.lifecyclebot.engine.ExitStyle9175.slides9175(mint)) com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(ride.peakPnlPct, pnlPct, "") else com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(ride.peakPnlPct, pnlPct, "EXPRESS")) { // V5.0.7385 lane-aware; V5.0.9175 a sliding position locks on the general curve
            ErrorLogger.warn(TAG, "💩🔒🛑 EXPRESS PEAK-DRAWDOWN LOCK: ${ride.symbol} | " +
                "peak +${ride.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}%")
            return ExitSignal.TRAILING_STOP
        }
        if (currentPrice > ride.highWaterMark) {
            ride.highWaterMark = currentPrice
            // V5.9.169 — continuous fluid trail (shared engine).
            // V5.0.7389 — fresh-launch momentum swings wider than the shared
            // trail assumes; 1.3x room so a normal pullback is not the exit.
            val dynamicTrailPct = (com.lifecyclebot.v3.scoring.FluidLearningAI.fluidTrailPct(pnlPct) * 1.3).coerceAtMost(40.0)
            ride.trailingStop = currentPrice * (1 - dynamicTrailPct / 100)

            // Update ride phase
            ride.ridePhase = when {
                pnlPct >= 50 -> RidePhase.CRUISING
                pnlPct >= 20 -> RidePhase.ACCELERATING
                else -> RidePhase.BOARDING
            }
        }

        // A promoted/restored runner cannot keep an older tighter native trail until a new high.
        ride.trailingStop = com.lifecyclebot.engine.RunnerTrail8419.nativeTrailPrice8527(
            "EXPRESS", ride.entryPrice, ride.peakPnlPct, ride.trailingStop)

        // ─── EXIT CONDITIONS (Priority order) ───

        // V5.9.168 — profit-floor ladder. Fires a trailing-stop exit if
        // the runner gives back below its locked-in tier. Biggest wins.
        // V5.9.169 — continuous fluid profit floor (shared engine).
        val _holdSec = (System.currentTimeMillis() - ride.entryTime) / 1000.0  // V5.9.835
        val profitFloor = com.lifecyclebot.engine.ExitStyle9175.floor9175(mint, com.lifecyclebot.v3.scoring.FluidLearningAI.fluidProfitFloor(ride.peakPnlPct, holdSeconds = _holdSec, lane = "EXPRESS"), ride.peakPnlPct, _holdSec, "EXPRESS")   // V5.0.9175
        if (pnlPct < profitFloor) {
            ErrorLogger.info(TAG, "💩🔒 FLOOR LOCK: $mint | peak +${ride.peakPnlPct.toInt()}% → +${pnlPct.toInt()}% < +${profitFloor.toInt()}%")
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.168 — first partial take at +30% fires ONCE, then we ride
        // the ladder. Previously +100% closed the WHOLE position; now
        // +100% is just a milestone on the ride up. Real exit only via
        // trailing / stop-loss / momentum death / floor-lock.
        val rungs = doubleArrayOf(30.0, 50.0, 100.0, 300.0, 1000.0, 3000.0, 10000.0)
        if (ride.partialRungsTaken < rungs.size && pnlPct >= rungs[ride.partialRungsTaken]) {
            val hit = rungs[ride.partialRungsTaken]
            // Proposal only; a rejected sell must not consume this rung.
            ErrorLogger.info(TAG, "💩💰 LADDER #${ride.partialRungsTaken + 1}: $mint | hit +${hit.toInt()}% (now +${pnlPct.fmt(1)}%)")
            return when (ride.partialRungsTaken + 1) {
                1 -> ExitSignal.TAKE_PROFIT_30
                2 -> ExitSignal.TAKE_PROFIT_50
                else -> ExitSignal.TAKE_PROFIT_100
            }
        }

        // 4. STOP LOSS
        if (pnlPct <= STOP_LOSS_PCT) {
            ride.ridePhase = RidePhase.CRASHED
            ErrorLogger.info(TAG, "💩💥 CRASHED! $mint | ${pnlPct.fmt(1)}%")
            return ExitSignal.STOP_LOSS
        }

        // 5. TRAILING STOP (if profitable)
        if (pnlPct > 15.0 && currentPrice <= ride.trailingStop) {
            ride.ridePhase = RidePhase.BRAKING
            ErrorLogger.info(TAG, "💩🛑 TRAIL HIT! $mint | +${pnlPct.fmt(1)}%")
            return ExitSignal.TRAILING_STOP
        }

        // 6. MOMENTUM DEATH - Momentum collapsed
        // V5.0.7389 — any negative momentum tick cut winners at +1% while losers
        // ran to the -8% stop. Momentum must actually turn (< -2%), and once the
        // first rung is banked the runner belongs to the trail and locks.
        // V5.0.8555 — PAPER (until proven): +0.1 % gross is a net loss after the round trip; paper waits for cost + 1 %
        if (currentMomentum < -2.0 && com.lifecyclebot.engine.truth.LaneSweep8555.profitExitAllowed(pnlPct) && ride.partialRungsTaken == 0) {
            ride.ridePhase = RidePhase.BRAKING
            ErrorLogger.info(TAG, "💩📉 MOM DEATH! $mint | +${pnlPct.fmt(1)}% mom=${currentMomentum.fmt(1)}%")
            return ExitSignal.MOMENTUM_DEATH
        }

        // 7. QUICK EXIT if losing momentum and not profitable
        if (holdMinutes >= IDEAL_HOLD_MINUTES && pnlPct < 10 && currentMomentum < ride.entryMomentum * 0.5) {
            ErrorLogger.info(TAG, "💩📉 FADING! $mint | ${pnlPct.fmt(1)}%")
            return ExitSignal.MOMENTUM_DEATH
        }

        return ExitSignal.HOLD
    }
    
    internal fun ownsTerminalRideA24(ride: ExpressRide, positionId: String, mint: String, mode: String, terminal: Boolean): Boolean =
        terminal && positionId.isNotBlank() && ride.positionIdA24 == positionId &&
            ride.mint == mint && mode == (if (ride.isPaper) "paper" else "live")

    @Suppress("UNUSED_PARAMETER") // Trigger mark and caller mode are not terminal accounting evidence.
    fun exitRide(
        mint: String,
        exitPrice: Double,
        exitSignal: ExitSignal,
        canonicalSlice8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527? = null,
        expectedRide8527: ExpressRide? = null,
        isPaper: Boolean = isPaperMode,
    ) {
        val receipt = canonicalSlice8527 ?: return
        val paperA24 = receipt.mode == "paper"
        val bookA24 = rideBookA24(paperA24)
        val candidate8527 = expectedRide8527 ?: bookA24[mint] ?: return
        if (receipt.mint != mint ||
            !ownsTerminalRideA24(candidate8527, receipt.positionId, receipt.mint, receipt.mode, receipt.terminal)) return
        val row8527 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(receipt.positionId) ?: return
        if (!receipt.belongsToHistory8527(row8527) ||
            !com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(row8527.lane).equals("EXPRESS", true) ||
            !com.lifecyclebot.engine.SpecialistCloseProjection7858.mayClose(mint, paperA24, candidate8527.entryTime)) return
        val outcomePnlPct8527 = com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(row8527).returnPct
        val pnlPct = receipt.realizedPnlPct
        val pnlSol = receipt.realizedPnlSol
        if (!outcomePnlPct8527.isFinite() || !pnlSol.isFinite()) return
        // The terminal receipt owns this lot; the reference also protects a replaced native projection.
        val ride = synchronized(bookA24) {
            if (bookA24[mint] !== candidate8527) null
            else { bookA24.remove(mint); candidate8527 }
        } ?: return
        val outcomeWin8527 = outcomePnlPct8527 > 0.0

        // V5.9.447 — UNIVERSAL JOURNAL COVERAGE. Every Express exit now
        // writes a SELL row so the user can see all Express closes with
        // PnL in the Journal. Was previously a silent lane.
                // V5.0.6567 — canonical terminal bridge owns the single SELL journal projection.

        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(ride.mint, ride.symbol, "EXPRESS", "EXPRESS_CLOSE", outcomePnlPct8527.toInt().coerceIn(-100, 100), "exit_${exitSignal.name}_pnl_${pnlPct.fmt(2)}") } catch (_: Throwable) {}

        // Record P&L
        dailyPnlLamports8527.addAndGet(Math.round(pnlSol * 1_000_000_000.0))

        // V5.0.4160 — feed shared ScratchStreakRegistry (butterfly sweep).
        try { com.lifecyclebot.engine.ScratchStreakRegistry.recordOutcome("EXPRESS", outcomePnlPct8527, isPaper = ride.isPaper) } catch (_: Throwable) {}

        // Confirmed Executor accounting owns the single Treasury split. This native close is
        // projection/counter maintenance only; a mark or duplicate terminal callback is not new profit.
        try {
            com.lifecyclebot.engine.SentienceHooks.recordEngineOutcome("MEME", pnlSol, pnlSol > 0.0)
        } catch (_: Exception) {}

        
        if (outcomeWin8527) dailyWins.incrementAndGet() else dailyLosses.incrementAndGet()
        // Cash increment is the final slice, not the whole-position label or a quoted price.
        if (pnlSol > 0.0) {
            expressBalanceLamports8527.addAndGet(Math.round(pnlSol * 0.50 * 1_000_000_000.0))
        }
        
        // Record to FluidLearningAI
        try {
            if (ride.isPaper) {
                FluidLearningAI.recordSubTraderTrade(outcomeWin8527)
            } else {
                FluidLearningAI.recordSubTraderTrade(outcomeWin8527)
            }
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "FluidLearning update failed: ${e.message}")
        }

        // V5.9.230 — Sentience wiring: Education + PersonalityMemory + SentientPersonality
        try {
            val isWin = outcomePnlPct8527 > 0.0  // V5.9.408: restored pre-225 threshold
            val holdMins = (System.currentTimeMillis() - ride.entryTime) / 60_000.0
            // Executor delivers the position-bound education outcome for this same close.
            com.lifecyclebot.engine.PersonalityMemoryStore.recordTradeOutcome(
                pnlPct              = outcomePnlPct8527,
                gaveBackFromPeakPct = (ride.peakPnlPct - outcomePnlPct8527).coerceAtLeast(0.0),
                heldMinutes         = holdMins.toInt().coerceAtLeast(1),
            )
            if (isWin) {
                com.lifecyclebot.engine.SentientPersonality.onTradeWin(ride.symbol, outcomePnlPct8527, "EXPRESS", holdMins.toLong() * 60)
            } else {
                com.lifecyclebot.engine.SentientPersonality.onTradeLoss(ride.symbol, outcomePnlPct8527, "EXPRESS", exitSignal.name)
            }
        } catch (_: Exception) {}
        
        // V5.6.29c: Persist after trade
        save()
        
        val emoji = when (exitSignal) {
            ExitSignal.TAKE_PROFIT_100 -> "🚀"
            ExitSignal.TAKE_PROFIT_50 -> "🚂"
            ExitSignal.TAKE_PROFIT_30 -> "⚡"
            ExitSignal.STOP_LOSS -> "💥"
            ExitSignal.TRAILING_STOP -> "🛑"
            ExitSignal.TIME_EXIT -> "⏱"
            ExitSignal.MOMENTUM_DEATH -> "📉"
            else -> "💩"
        }
        
        ErrorLogger.info(TAG, "💩 EXPRESS EXIT: ${ride.symbol} | " +
            "$emoji ${exitSignal.name} | " +
            "P&L: ${if (pnlSol >= 0) "+" else ""}${pnlSol.fmt(4)} SOL (${pnlPct.fmt(1)}%) | " +
            "Daily: ${dailyWins.get()}W/${dailyLosses.get()}L")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // FLUID THRESHOLDS
    // ═══════════════════════════════════════════════════════════════════════════
    
    // V5.3: FIXED - was inverted (60 bootstrap → 45 mature = HARDER during learning!)
    // Now correctly starts permissive in bootstrap and tightens as bot learns
    // V5.6.8: LOWERED for bootstrap learning - need to see EXPRESS actually trade!
    private const val EXPRESS_SCORE_BOOTSTRAP = 10  // V5.9.1571: tune out EXPRESS[0-9] red band (μ≈-6/-9%) without disabling Express
    private const val EXPRESS_SCORE_MATURE = 20     // V5.9.442: 25→20 — user reported Express rarely firing
    
    private fun getFluidScoreThreshold(): Int =
        com.lifecyclebot.engine.truth.NativeScoreFloor8528.resolve("EXPRESS", EXPRESS_SCORE_BOOTSTRAP)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getActiveRides(): List<ExpressRide> {
        return getActiveRides(false) + getActiveRides(true)
    }
    
    fun getActiveRides(isPaper: Boolean): List<ExpressRide> = rideBookA24(isPaper).let { book ->
        synchronized(book) { book.values.toList() }
    }

    /** Only cross-book inventory checks use the unscoped query. */
    fun hasRide(mint: String): Boolean = hasRide(mint, false) || hasRide(mint, true)

    fun hasRide(mint: String, isPaper: Boolean): Boolean = activeRideA24(mint, isPaper) != null

    /**
     * V5.9.1498 — GHOST EVICTION. Drop a stale ride whose position is already
     * closed elsewhere (close ledger CLOSED) so it stops being re-emitted into
     * forcedOpen every cycle and permanently parking entry admission. Pure map
     * removal: NO PnL, NO learning — the real sell path already recorded the
     * outcome (that is precisely why this mint is a ghost). Returns true if it
     * removed something.
     */
    fun evictGhost(mint: String, isPaper: Boolean, expectedRide: ExpressRide? = null): Boolean {
        val book = rideBookA24(isPaper)
        return synchronized(book) {
            val current = book[mint] ?: return@synchronized false
            if (expectedRide != null && current !== expectedRide) return@synchronized false
            book.remove(mint) != null
        }
    }

    /**
     * V5.9.705 — Reduce sub-trader tracked entrySol after a confirmed partial sell.
     */
    /** V5.0.8527 — capture the native generation before execution; project only the applied canonical slice. */
    fun partialProjection8527(ts: com.lifecyclebot.data.TokenState):
        (com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?) -> Boolean {
        return com.lifecyclebot.engine.truth.NativePartialProjection8527.capture8527(
            rideBookA24(ts.position.isPaperPosition), ts, { it.isPaper }, { ride, receipt ->
                ride.copy(entrySol = receipt.remainingCostSol, partialRungsTaken = ride.partialRungsTaken + 1)
            },
        )
    }



    /**
     * V5.2: Force clear all rides on bot stop
     */
    fun clearAllRides() {
        var count = 0
        for (book in listOf(liveRidesA24, paperRidesA24)) synchronized(book) {
            count += book.size
            book.clear()
        }
        ErrorLogger.info(TAG, "💩🚂 CLEARED $count Express rides on shutdown")
    }
    
    fun getDailyPnlSol(): Double = dailyPnlLamports8527.get() / 1_000_000_000.0

    internal fun dailyLossSizeMultiplier8527(dailyPnlSol: Double = getDailyPnlSol()): Double =
        if (dailyPnlSol <= -DAILY_MAX_LOSS_SOL) 0.35 else 1.0

    private fun legacySolBpsToLamports8527(value: Long): Long =
        value.coerceIn(Long.MIN_VALUE / 10_000_000L, Long.MAX_VALUE / 10_000_000L) * 10_000_000L
    
    data class ExpressStats(
        val dailyRides: Int,
        val dailyWins: Int,
        val dailyLosses: Int,
        val dailyPnlSol: Double,
        val activeRides: Int,
        val winRate: Double,
        val isPaperMode: Boolean,
    )
    
    fun getStats(): ExpressStats {
        val totalTrades = dailyWins.get() + dailyLosses.get()
        return ExpressStats(
            dailyRides = dailyRides.get(),
            dailyWins = dailyWins.get(),
            dailyLosses = dailyLosses.get(),
            dailyPnlSol = dailyPnlLamports8527.get() / 1_000_000_000.0,
            activeRides = rideBookA24(isPaperMode).size,
            winRate = if (totalTrades > 0) dailyWins.get().toDouble() / totalTrades * 100 else 0.0,
            isPaperMode = isPaperMode,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HELPERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun Double.fmt(decimals: Int): String = String.format("%.${decimals}f", this)
    private fun Double.fmtPrice(): String = if (this < 0.01) String.format("%.8f", this) else String.format("%.6f", this)
}
