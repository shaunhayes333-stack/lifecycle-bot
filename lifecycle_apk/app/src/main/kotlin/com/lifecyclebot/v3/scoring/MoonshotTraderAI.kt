package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.AICrossTalk
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.max

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * MOONSHOT TRADER AI - "TO THE MOON" v2.0 (Space Theme Edition)
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * The 10x, 100x, 1000x HUNTER! This is where BIG WINS live.
 * 
 * SPACE-THEMED TRADING MODES:
 * ─────────────────────────────────────────────────────────────────────────────
 *   🛸 ORBITAL   - Early moonshots ($5K-$100K) - Catch them before liftoff
 *   🌙 LUNAR     - Mid moonshots ($100K-$500k) - Building momentum
 *   🔴 MARS      - High conviction ($500k-$2M) - Strong fundamentals + hype
 *   🪐 JUPITER   - Mega plays ($2M-$50M) - Collective winners promoted here
 * 
 * CROSS-TRADING PATHWAY:
 * ─────────────────────────────────────────────────────────────────────────────
 * When a position in another layer (Treasury, ShitCoin, BlueChip) hits +100%+,
 * it can be PROMOTED to Moonshot to let it ride with wider targets!
 * 
 * KEY PHILOSOPHY:
 * ─────────────────────────────────────────────────────────────────────────────
 * 1. Asymmetric Risk/Reward: Risk small, win HUGE
 * 2. Let Winners Ride: Trailing stops, NO hard TP caps
 * 3. Collective Intelligence: Learn from network's 10x+ trades
 * 4. Fluid Learning: Adapts based on outcomes
 * 5. NO ARTIFICIAL PUMPING: We detect and avoid pump schemes
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object MoonshotTraderAI {
    
    private const val TAG = "MoonshotAI"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SPACE MODE CONFIGURATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    enum class SpaceMode(
        val emoji: String,
        val displayName: String,
        val minMcap: Double,
        val maxMcap: Double,
        val baseTP: Double,
        val baseSL: Double,
        val maxHold: Int,
        val description: String,
    ) {
        ORBITAL("🛸", "Orbital", 50_000.0, 100_000.0, 50.0, -10.0, 45, "Early launch detection"),
        LUNAR("🌙", "Lunar", 100_000.0, 500_000.0, 200.0, -12.0, 60, "Building momentum"),
        MARS("🔴", "Mars", 500_000.0, 2_000_000.0, 500.0, -15.0, 120, "High conviction plays"),
        JUPITER("🪐", "Jupiter", 2_000_000.0, 50_000_000.0, 1000.0, -20.0, 240, "Mega collective winners"),
    }
    
    // V5.2.12: Moonshot is a CROSS-LAYER promotion for massive gains
    // Any token from any layer can promote to Moonshot when gains hit threshold
    // Market cap boundaries are wide to accept promotions from all layers
    const val MIN_MARKET_CAP_USD = 10_000.0      // Scoring reference; admission uses the fluid lane floor.
    // Discovery starts at $1,500. Global learning progress is not evidence that small caps became unprofitable.
    const val MIN_MARKET_CAP_BOOTSTRAP_USD_7719 = 1_500.0

    /** Discovery remains open to early caps; only this lane's cap-bucket outcomes can widen its band. */
    fun minMarketCapUsdFluid7719(): Double {
        return com.lifecyclebot.engine.market.LaneHunter7297.floorFor("MOONSHOT", MIN_MARKET_CAP_BOOTSTRAP_USD_7719)
    }
    // V5.9.1307 — was $100M ("allow Jupiter plays"). But a $50M token cannot 10x-1000x;
    // letting MOONSHOT bid mature caps diluted its edge into a generalist and contributed
    // to its -0.41 SOL / 8.5% WR bleed. A real moonshot hunts $5K-$5M gems BEFORE liftoff.
    // Pull the ceiling back to $5M so the lane targets the asymmetric-upside zone it was
    // built for. COLLECTIVE winners (proven 10x network plays) keep a higher implicit
    // ceiling via the JUPITER mode bonus path; this only stops cold bids on mature caps.
    // V5.0.8531 — owner: "a moonshot isn't a buy-in on a token already at 500k". 8529 live: 5tdWkb bought at $703k and
    // $685k as MOONSHOT (NO_SETUP), stopped -13 % in 32 s; MOONSHOT 5-min forward -65.9 % on n212, every live close a loss.
    // superseded: `const val MAX_MARKET_CAP_USD = 5_000_000.0` (V5.9.1307). Entry zone is now the fluid floor .. $500k;
    // a position that grows past it is held by its exits, not refused.
    const val MAX_MARKET_CAP_USD = 500_000.0     // $500k — moonshot entry ceiling
    
    // Liquidity requirements - flexible since these are promoted positions
    // V5.9.159 — bootstrap liquidity floor lowered. At 1% learning a $5K floor
    // was excluding most sub-$50K-mcap fresh pump.fun launches which are
    // exactly the volume we want the scorer to learn from.
    // V5.0.7389 — public: MoonshotFreshLaunchAdmission7044.LIQ_FLOOR_USD reads it so
    // election and the lane refuse the same pools.
    const val MIN_LIQUIDITY_USD_BOOTSTRAP = 500.0      // V5.0.8605: 2k→500 (= the live exit-safe floor) — MOONSHOT's own decisions under $2k liq netted -2.2 % with 2.7 % runners vs -2.4 % / 1.2 %
    private const val MIN_LIQUIDITY_USD_MATURE = 500.0        // V5.0.8605: 15k→500 — under $15k netted -1.7 % / 2.9 % runners vs -3.5 % / 0.1 % above it

    /** V5.0.8180 — the liquidity floor scoreToken applies right now (HandoffRoute8180 names MOONSHOT only above it). */
    fun minLiquidityUsdNow8180(): Double = if (learningProgress < 0.5) MIN_LIQUIDITY_USD_BOOTSTRAP else MIN_LIQUIDITY_USD_MATURE
    
    // Position sizing - moderate but aggressive
    private const val BASE_POSITION_SOL = 0.08
    private const val MAX_POSITION_SOL = 0.40
    private const val MAX_CONCURRENT_POSITIONS = 80  // V5.9.613: no hidden moonshot lane choke
    // V5.9.316: REVERT V5.9.218 cap reduction. Restored bootstrap cap of 30
    // (build #1941 era) so the trader can fan out across many mcap bands /
    // modes concurrently during bootstrap learning. The 8-slot V5.9.218
    // "quality gate" was strangling the moonshot discovery surface.
    private const val MAX_CONCURRENT_POSITIONS_BOOTSTRAP = 100 // V5.9.613: bootstrap = no position choke
    private fun effectiveMaxPositions(): Int = try {
        if (FluidLearningAI.getLearningProgress() < 0.40) MAX_CONCURRENT_POSITIONS_BOOTSTRAP
        else MAX_CONCURRENT_POSITIONS
    } catch (_: Exception) { MAX_CONCURRENT_POSITIONS }
    
    // Cross-trade promotion threshold
    private const val CROSS_TRADE_PROMOTION_PCT = 200.0  // 200%+ gain = promote to Moonshot
    
    // V5.9.316: REMOVED V5.9.235 base44 hard gates. The 55% buy-pressure /
    // 5 volume / tilt-protection rejects were filtering out the very tokens
    // that produced 500%+ trades in build #1941 — early pump.fun launches
    // with sparse buy-pressure data and lopsided volume profiles. Soft
    // scoring still penalises weak signals; FluidLearningAI gates per-trader.
    // V5.9.808 — operator triage push: -20 → -15 progressive tightening.
    // The MOONSHOT lane was bleeding -85% / -95% as MOONSHOT_STOP_LOSS
    // because the prior -20% floor + bot-loop choke (max cycle 100s) let
    // flash rugs blow straight through. The matched Executor.kt fresh-meme
    // floor is -9%, mature-meme floor is -15%; -15% here matches the
    // mature backstop and is the most progressive step that still claws
    // back catastrophic bleeds. Tightened in concert with the new
    // LosingPatternMemory predictive override below (-3/-5/-7 for buckets
    // in danger zone).
    // V5.0.7795 — restore the build-#1941 Moonshot runway. The repository's own
    // 5.9.316/5.9.449 history records -20% as the golden-era hard floor that let
    // legitimate fresh-launch wicks survive long enough to produce 500%+ tails.
    // Integrity/rug/catastrophic exits remain separate and can still close sooner.
    private const val HARD_FLOOR_STOP = -20.0
    private const val EARLY_DEAD_EXIT_MINUTES = 20   // Dead exit window (mirrors ShitCoin's 12min)
    private const val EARLY_DEAD_EXIT_THRESHOLD = -6.0 // Dead at <-6% within early window

    // Trailing stop configuration per mode
    private const val TRAILING_STOP_ORBITAL = 15.0
    private const val TRAILING_STOP_LUNAR = 12.0
    private const val TRAILING_STOP_MARS = 10.0
    private const val TRAILING_STOP_JUPITER = 8.0

    // V5.9.163 — PARTIAL_TAKE_LADDER: each rung fires ONE partial sell when
    // pnlPct crosses it. Matches user ladder "+20 +50 +100 +300 +1000 +3000"
    // (we include +20 and +50 as early de-risk rungs — users explicitly
    // asked for partial sells on the way up starting at the first meaningful
    // gain). The executor (checkPartialSell path) decides the actual sell
    // fraction per rung — Moonshot just signals PARTIAL_TAKE so the chain
    // fires one milestone at a time.
    private val PARTIAL_TAKE_LADDER = doubleArrayOf(
        20.0, 50.0, 100.0, 300.0, 1000.0, 3000.0, 10000.0
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    @Volatile var isPaperMode: Boolean = true
    private val isEnabled = AtomicBoolean(true)
    
    // Daily tracking
    private val dailyPnlSolBps = AtomicLong(0)
    private val dailyWins = AtomicInteger(0)
    private val dailyLosses = AtomicInteger(0)
    private val dailyTradeCount = AtomicInteger(0)
    private val dailyTenXCount = AtomicInteger(0)
    private val dailyHundredXCount = AtomicInteger(0)
    
    // Lifetime milestones
    private val lifetimeTenX = AtomicInteger(0)
    private val lifetimeHundredX = AtomicInteger(0)
    private val lifetimeThousandX = AtomicInteger(0)
    
    // Balances
    private val paperBalanceBps = AtomicLong(200_0000)  // 2 SOL paper for moonshots
    private val liveBalanceBps = AtomicLong(0)
    
    // Fluid learning progress (0-100%)
    private var learningProgress = 0.0
    
    // Active positions
    private val activePositions = ConcurrentHashMap<String, MoonshotPosition>()
    private val livePositions = ConcurrentHashMap<String, MoonshotPosition>()
    private val paperPositions = ConcurrentHashMap<String, MoonshotPosition>()
    
    // Cross-trade promotions waiting list
    private val promotionCandidates = ConcurrentHashMap<String, PromotionCandidate>()
    
    // Collective intelligence - tokens that hit 10x+ across the network
    private val collectiveWinners = ConcurrentHashMap<String, CollectiveWinner>()
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class MoonshotPosition(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entrySol: Double,
        val entryTime: Long,
        var takeProfitPct: Double,
        var stopLossPct: Double,
        val marketCapUsd: Double,
        val liquidityUsd: Double,
        val entryScore: Double,
        var spaceMode: SpaceMode,
        val isPaperMode: Boolean,
        var highWaterMark: Double = entryPrice,
        var trailingStop: Double = entryPrice * 0.85,
        var firstTakeDone: Boolean = false,
        var partialSellPct: Double = 0.0,
        // V5.9.163 — which ladder rungs have already taken a partial.
        // Each index corresponds to PARTIAL_TAKE_LADDER (see checkExit).
        // Enables multi-stage partial sells on moonshots instead of
        // one-and-done firstTakeDone behaviour.
        var partialRungsTaken: Int = 0,
        var promotedFrom: String? = null,  // Which layer it was promoted from
        var peakPnlPct: Double = 0.0,
        var isCollectiveWinner: Boolean = false,
        // V5.9.392 — latest price seen by checkExit(). Lets the unified
        // open-positions UI render live P&L for Moonshot holdings that
        // live only in paperPositions (no status.tokens entry).
        var lastSeenPrice: Double = entryPrice,
        // V5.9.618 — entry-context snapshot fed to AdaptiveLearningEngine on
        // close so pattern weights can actually learn from real features
        // instead of all-zero vectors. All optional/defaulted to preserve
        // existing call sites; populated by BotService at construction.
        val entryBuyPressurePct: Double? = null,
        val entryAgeMinutes: Double? = null,
        val entryHolderCount: Int? = null,
        val entryTopHolderPct: Double? = null,
        val entryRugcheckScore: Double? = null,
        val entryEmaFanState: String = "",
        val entryHolderGrowthRate: Double? = null,
        val entryVolumeUsd: Double? = null,
        val entryContext9320: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context? = null,
    )
    
    data class PromotionCandidate(
        val mint: String,
        val symbol: String,
        val fromLayer: String,
        val currentPnlPct: Double,
        val currentPrice: Double,
        val marketCapUsd: Double,
        val timestamp: Long,
    )
    
    data class CollectiveWinner(
        val mint: String,
        val symbol: String,
        val peakGainPct: Double,
        val networkTraders: Int,
        val avgEntryMcap: Double,
        val lastUpdate: Long,
        val confidence: Double,
    )
    
    enum class ExitSignal {
        HOLD,
        STOP_LOSS,
        TAKE_PROFIT,
        TRAILING_STOP,
        PARTIAL_TAKE,
        FLAT_EXIT,
        RUG_DETECTED,
        TIMEOUT,
        MODE_UPGRADE,    // Upgrade to higher space mode
    }
    
    data class MoonshotScore(
        val eligible: Boolean,
        val score: Int,
        val confidence: Double,
        val rejectReason: String = "",
        val suggestedSizeSol: Double = 0.0,
        val takeProfitPct: Double = 0.0,
        val stopLossPct: Double = 0.0,
        val spaceMode: SpaceMode = SpaceMode.ORBITAL,
        val isCollectiveBoost: Boolean = false,
        /** V5.0.8535 §P0-07 — the pass bar this score was judged against (0 = not judged), for cross-lane conviction. */
        val effectiveFloor8535: Int = 0,
        /** V5.0.8535 §P0-07 — MOONSHOT's native scale tops out at 150, not 100. */
        val scaleMax8535: Int = 150,
        val sizingReceipt9320: com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Receipt? = null,
        val hunter9498: com.lifecyclebot.engine.truth.HunterTrace9498.Read? = null,
    ) {
        fun resized9320(sizeSol: Double): MoonshotScore = copy(suggestedSizeSol = sizeSol,
            sizingReceipt9320 = sizingReceipt9320?.resized(suggestedSizeSol, sizeSol))
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE - V5.6.29c: Save/restore learning state across app restarts
    // ═══════════════════════════════════════════════════════════════════════════
    
    private var prefs: android.content.SharedPreferences? = null
    private var lastSaveTime = 0L
    private const val SAVE_THROTTLE_MS = 10_000L  // Max once per 10 seconds
    
    /**
     * Initialize persistence - call from BotService.onCreate()
     */
    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("moonshot_trader_ai", android.content.Context.MODE_PRIVATE)
        restore()
        // V5.0.4126 — fluid lane pivot. Loads recent-trade window + recomputes phase.
        try { com.lifecyclebot.engine.MoonshotAdaptiveGate.init(context) } catch (_: Throwable) {}
        ErrorLogger.info(TAG, "🚀 MoonshotTraderAI persistence initialized | gate=${runCatching { com.lifecyclebot.engine.MoonshotAdaptiveGate.phaseTag() }.getOrDefault("init_fail")}")
    }
    
    /**
     * Restore state from SharedPreferences
     */
    private fun restore() {
        val p = prefs ?: return
        
        // Lifetime milestones
        lifetimeTenX.set(p.getInt("lifetimeTenX", 0))
        lifetimeHundredX.set(p.getInt("lifetimeHundredX", 0))
        lifetimeThousandX.set(p.getInt("lifetimeThousandX", 0))
        
        // Balances
        paperBalanceBps.set(p.getLong("paperBalanceBps", 200_0000))
        liveBalanceBps.set(p.getLong("liveBalanceBps", 0))
        
        // Learning progress
        learningProgress = p.getFloat("learningProgress", 0f).toDouble()
        
        // Daily stats (only restore if same day)
        val savedDay = p.getLong("savedDay", 0)
        val currentDay = System.currentTimeMillis() / (24 * 60 * 60 * 1000)
        if (savedDay == currentDay) {
            dailyPnlSolBps.set(p.getLong("dailyPnlSolBps", 0))
            dailyWins.set(p.getInt("dailyWins", 0))
            dailyLosses.set(p.getInt("dailyLosses", 0))
            dailyTradeCount.set(p.getInt("dailyTradeCount", 0))
            dailyTenXCount.set(p.getInt("dailyTenXCount", 0))
            dailyHundredXCount.set(p.getInt("dailyHundredXCount", 0))
        }
        
        ErrorLogger.info(TAG, "🚀 RESTORED: lifetime10x=${lifetimeTenX.get()} 100x=${lifetimeHundredX.get()} " +
            "1000x=${lifetimeThousandX.get()} | paperBal=${paperBalanceBps.get()/10000.0} SOL | " +
            "learning=${(learningProgress * 100).toInt()}%")
    }
    
    /**
     * Save state to SharedPreferences (throttled to prevent ANR)
     */
    fun save(force: Boolean = false) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        
        // Throttle saves unless forced
        if (!force && now - lastSaveTime < SAVE_THROTTLE_MS) return
        lastSaveTime = now
        
        p.edit().apply {
            // Lifetime milestones
            putInt("lifetimeTenX", lifetimeTenX.get())
            putInt("lifetimeHundredX", lifetimeHundredX.get())
            putInt("lifetimeThousandX", lifetimeThousandX.get())
            
            // Balances
            putLong("paperBalanceBps", paperBalanceBps.get())
            putLong("liveBalanceBps", liveBalanceBps.get())
            
            // Learning progress
            putFloat("learningProgress", learningProgress.toFloat())
            
            // Daily stats with day marker
            putLong("savedDay", now / (24 * 60 * 60 * 1000))
            putLong("dailyPnlSolBps", dailyPnlSolBps.get())
            putInt("dailyWins", dailyWins.get())
            putInt("dailyLosses", dailyLosses.get())
            putInt("dailyTradeCount", dailyTradeCount.get())
            putInt("dailyTenXCount", dailyTenXCount.get())
            putInt("dailyHundredXCount", dailyHundredXCount.get())
            
            apply()
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // INITIALIZATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun initialize(isPaper: Boolean = true) {
        isPaperMode = isPaper
        ErrorLogger.info(TAG, "🚀 Moonshot initialized | mode=${if (isPaper) "PAPER" else "LIVE"} | " +
            "Space modes: ${SpaceMode.values().joinToString(" ") { it.emoji }}")
    }
    
    /**
     * V5.6.11: Set trading mode and transfer learning from paper to live
     */
    fun setTradingMode(isPaper: Boolean) {
        val wasInPaper = isPaperMode
        isPaperMode = isPaper
        
        // V5.9.306: BUG FIX — DO NOT TRANSFER PAPER BALANCE TO LIVE.
        // Phantom paper SOL would inflate the live balance counter without any
        // corresponding on-chain SOL. Live balance must ONLY grow from real trades.
        if (!isPaper && wasInPaper) {
            val paperBal = paperBalanceBps.get() / 10000.0
            ErrorLogger.info(TAG, "🚀 PAPER→LIVE: paper balance ${paperBal.fmt(4)} SOL retained in PAPER only (NOT copied to LIVE)")
        }
    }
    
    fun isEnabled(): Boolean = isEnabled.get()
    
    fun setEnabled(enabled: Boolean) {
        isEnabled.set(enabled)
        ErrorLogger.info(TAG, "🚀 Moonshot ${if (enabled) "ENABLED" else "DISABLED"}")
    }
    
    fun resetDaily() {
        dailyPnlSolBps.set(0)
        dailyWins.set(0)
        dailyLosses.set(0)
        dailyTradeCount.set(0)
        dailyTenXCount.set(0)
        dailyHundredXCount.set(0)
        ErrorLogger.info(TAG, "🚀 Daily stats reset")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SPACE MODE DETECTION
    // ═══════════════════════════════════════════════════════════════════════════

    /** Zero retains explicit danger authority. Numeric nonzero risk is scored, then learned per lane by TradeShapeLearner. */
    // V5.0.8535 §P1-14 — one RugCheck contract (RugCheckContract8535): the confirmed rug refuses, the danger band is graded.
    fun rugcheckRefusal8418(rugcheckScore: Int): String? =
        if (com.lifecyclebot.engine.truth.RugCheckContract8535.refuses8535(rugcheckScore)) "rugcheck_0_confirmed_rug" else null

    internal fun rugcheckPenalty8528(score: Int): Int = com.lifecyclebot.engine.truth.RugCheckContract8535.penalty8535(score)

    private fun detectSpaceMode(marketCapUsd: Double, isCollectiveWinner: Boolean = false): SpaceMode {
        // Collective winners get JUPITER mode regardless of mcap
        if (isCollectiveWinner && marketCapUsd >= 5_000_000.0) {
            return SpaceMode.JUPITER
        }
        
        return when {
            marketCapUsd >= 2_000_000.0 -> SpaceMode.JUPITER
            marketCapUsd >= 500_000.0 -> SpaceMode.MARS
            marketCapUsd >= 100_000.0 -> SpaceMode.LUNAR
            else -> SpaceMode.ORBITAL
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SCORING - The core moonshot detection logic
    // ═══════════════════════════════════════════════════════════════════════════
    
    /** Pure (V5.0.8555): at (>= 0.92 of) the peak after a > 40 % run-up; an unread peak position is not judged here. */
    fun nearHighRefused8555(pxPeak: Double, runupPct: Double): Boolean =
        pxPeak.isFinite() && pxPeak >= 0.92 && runupPct.isFinite() && runupPct > 40.0

    fun scoreToken(
        mint: String,
        symbol: String,
        marketCapUsd: Double,
        liquidityUsd: Double,
        volumeScore: Int,
        buyPressurePct: Double,
        rugcheckScore: Int,
        v3EntryScore: Double,
        v3Confidence: Double,
        phase: String,
        isPaper: Boolean,
        // V5.0.7266 — true when MoonshotFreshLaunchAdmission7044 judged this a
        // runner-shaped fresh launch (mcap >= $500, liq >= $800, real pool ratio,
        // demand signal, <= 15 min old). The lane's static $10k / $2k floors then
        // yield to the admission window so an admitted launch is scored rather
        // than refused as "mcap_too_low" (289 admissions -> 3 executions on 7263).
        runnerShaped7266: Boolean = false,
    ): MoonshotScore {

        if (!isEnabled.get()) {
            return MoonshotScore(false, 0, 0.0, "moonshot_disabled")
        }

        // 1. Market cap filter - Moonshot zone
        // V5.0.7337 — operator: restore MOONSHOT's own $10k-$5M band. 7266 let a
        // "runner-shaped" fresh launch in at $500 mcap / $800 liq and 7297 let
        // the lane hunter move both edges; the lane was profitable when it
        // hunted $10k-$5M tokens with a real pool, not first-block launches
        // that rug in one block. The band is the lane's own constants again.
        // V5.0.7719 — fluid: $1,500 at cold start, the 7337 $10k floor when mature.
        val minMcap7266 = minMarketCapUsdFluid7719()
        if (marketCapUsd < minMcap7266) {
            return MoonshotScore(false, 0, 0.0, "mcap_too_low_${(marketCapUsd/1000).toInt()}K_min_${(minMcap7266/1000).toInt()}K")
        }
        if (marketCapUsd > MAX_MARKET_CAP_USD) {
            return MoonshotScore(false, 0, 0.0, "mcap_too_high_${(marketCapUsd/1_000_000).toInt()}M")
        }

        // V5.0.8555 §LANE_SWEEP — a runner is not bought at its high: price within 8 % of the peak after a run-up of more than
        // 40 % is refused (both modes; a refusal). 5 of 6 MOONSHOT live closes were LOSS_BOUGHT_TOP; buys within 8 % of the
        // peak were the worst bucket of every export (pxPeak 0.92-0.98 PF 0.05). A base (run-up <= 40 %) at its high stays open.
        try {
            com.lifecyclebot.engine.BotService.status.tokens[mint]?.let { ts8555 ->
                val f8555 = com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts8555, System.currentTimeMillis())
                if (nearHighRefused8555(f8555.pxPeak, f8555.runup))
                    return MoonshotScore(false, 0, 0.0, "near_high_8555_px${"%.2f".format(f8555.pxPeak)}_run${f8555.runup.toInt()}")
            }
        } catch (_: Throwable) {}

        // 2. Liquidity filter
        val minLiqStatic = if (learningProgress < 0.5) MIN_LIQUIDITY_USD_BOOTSTRAP else MIN_LIQUIDITY_USD_MATURE
        val minLiq = minLiqStatic
        // V5.0.7389 — MoonshotFreshLaunchAdmission7044 admits un-graduated pump.fun
        // curve tokens whose tick liquidity is 0 (the liquidity sits in the curve),
        // and this gate then refused every one as liq_too_low_0K. Read the observed
        // liquidity (tick, token map, curve reserves × SOL) the V3 eligibility and
        // executor gates use when the passed value is below the floor.
        val liquidityObserved7389 = if (liquidityUsd >= minLiq) liquidityUsd else try {
            val ts7389 = com.lifecyclebot.engine.BotService.status.tokens[mint]
            if (ts7389 != null) com.lifecyclebot.engine.truth.LiquidityTruth8037.latest8418(com.lifecyclebot.engine.TokenMapAuthority.observedLiquidityUsd(ts7389), liquidityUsd) else liquidityUsd  // V5.0.8418
        } catch (_: Throwable) { liquidityUsd }
        // V5.0.8140 — an unread pool defers (never "low"); a real one below the floor refuses, naming MOONSHOT.
        com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.laneLiquidityRefusal8140("MOONSHOT", liquidityObserved7389, minLiq, mint)?.let { return MoonshotScore(false, 0, 0.0, it) }
        if (runnerShaped7266 && (marketCapUsd < MIN_MARKET_CAP_USD || liquidityUsd < minLiqStatic)) {
            // The admission window admitted what the static floor would have refused.
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_RUNNER_SHAPED_FLOOR_ADMIT_7266") } catch (_: Throwable) {}
        }
        
        // V5.0.7555 — local Moonshot map is lifecycle/UI projection state,
        // not entry authority. Canonical occupancy/slot gates own duplicate
        // and capacity decisions, as with every other native specialist.
        val maxPos = effectiveMaxPositions()
        if (activePositions.size >= maxPos) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_LOCAL_CAP_OBSERVED_7555")
        } catch (_: Throwable) {}
        if (hasPosition(mint)) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_LOCAL_OCCUPANCY_OBSERVED_7555")
        } catch (_: Throwable) {}
        
        // 5. Safety check - fluid RC threshold
        // V5.9.404 — restored build #1941 era leniency. Was 10/20 (V5.5+).
        // V5.9.662 — operator: 'meme trader only. moonshot bluechip the
        // quality layer and the v3 layer' aren't firing. Logs showed
        // every Moonshot candidate rejected with 'rugcheck_1_below_min_5'
        // because brand-new pump.fun launches default to rugcheckScore=1
        // (pending) and the 5-paper floor was strangling Moonshot the
        // same way it had strangled it pre-V5.9.404. ShitCoin already
        // bypasses RC_SCORE_1 with a TradeAuth PAPER_LEARNING bypass.
        // Mirror that here for paper mode only — drop the floor to 1 in
        // paper-learning so Moonshot can also collect labelled samples.
        // V5.9.1577 — RC=1 is PENDING, not confirmed risky. Live log 23:02
        // showed Moonshot rejecting every fresh launch with rugcheck_1_below_min_15
        // before FDG/style sizing could make a dust/probe decision. Confirmed
        // score 0 remains blocked; genuinely low confirmed scores 2..14 remain
        // rejected in live. Pending score 1 passes with FDG/Executor size caps.
        // V5.0.8235 — rugcheckScore -1 is NOT FETCHED (TokenSafetyChecker: provider timeout -> PENDING_REVIEW, "no hard
        // block"); 8233 forensic: LANE_RUGCHECK=5604 Moonshot refusals ("rugcheck_-1_below_min_15") while /api/providers
        // was degraded — the lane's whole native population refused on an answer nobody gave. Unfetched = pending, like 1.
        val pendingRc = rugcheckScore == 1 || rugcheckScore < 0
        // V5.0.8400 §RUGCHECK_IS_EDGE_NOT_A_DOOR — 8399c read the provider's RISK score correctly (safety = 100 - risk),
        // which turned this 15-floor into a lane-wide hard veto: 5.0.8399 LANE_RUGCHECK=1,322 MOONSHOT refusals in
        // twelve minutes (the lane's top refusal, ahead of every mandate rule) on fresh pump launches whose normalised
        // risk sits above 85 from holder concentration and thin curves — exactly the population the lane's own runners
        // came from, and a door the profitable 5.0.8114 line never had (under the inverted reading the floor refused only
        // raw-risk < 15, i.e. nearly nothing). Only a CONFIRMED rug (score 0: provider `rugged` or risk >= 99) is a door;
        // every other confirmed score is a graded penalty on the fluid score below (RUGCHECK_SOFT_PENALTY_8400), and the
        // same reading already reaches FDG / TradeAuthorizer / LifecycleStrategy / QuarantineStore as penalties, the
        // SafetyReport ladder, and the learner's `rc` feature — the edge decides, not a constant.
        // superseded by V5.0.8418 / 8528 — (the 8418 note said the danger band 2..14 was refused in both modes; the 8528 code
        // grades it). V5.0.8535 §P1-14: the contract is RugCheckContract8535 — a CONFIRMED rug (0) refuses in both modes; the
        // confirmed danger band 2..14 is GRADED (rugcheckPenalty8528), never a door, exactly as FDG (low_rc_penalty_only) and
        // the authorizer (isConfirmedRugForLive7948) read it. The count is RUGCHECK_RISK_BAND_8399_*.
        rugcheckRefusal8418(rugcheckScore)?.let { why -> return MoonshotScore(false, 0, 0.0, why) }

        // V5.9.316: REVERTED V5.9.235 base44 HARD ENTRY GATES — they were
        // strangling moonshot entries. Build #1941 era found 500% trades by
        // letting fresh launches with sparse data through to the scorer,
        // which weighs buy pressure / volume as SOFT signals (not hard cuts).
        // Soft-scoring branches downstream still penalise weak setups.
        // ── END HARD GATES (NOW REMOVED) ────────────────────────────────────────
        
        // ─── DETECT IF COLLECTIVE WINNER ───
        val isCollective = collectiveWinners.containsKey(mint)
        val collectiveBonus = if (isCollective) {
            val winner = collectiveWinners[mint]!!
            (winner.confidence * 20).toInt()  // Up to +20 bonus from collective
        } else 0
        
        // ─── SCORING ───
        var score = -rugcheckPenalty8528(rugcheckScore)
        
        // Market cap bonus - sweet spots by mode
        val mode = detectSpaceMode(marketCapUsd, isCollective)
        val mcapScore = when (mode) {
            SpaceMode.ORBITAL -> if (marketCapUsd in 10_000.0..400_000.0) 25 else 18  // V5.9.1307: extend sweet spot DOWN to $10K (earliest gems = most upside)
            SpaceMode.LUNAR -> if (marketCapUsd in 700_000.0..1_500_000.0) 22 else 15
            SpaceMode.MARS -> if (marketCapUsd in 2_500_000.0..4_000_000.0) 20 else 12
            SpaceMode.JUPITER -> 25  // Always good if collective
        }
        score += mcapScore
        
        // V5.9.1307 — LIQUIDITY SCORING RE-AIMED AT THE MOONSHOT THESIS.
        // The old curve rewarded DEEP pools (+20 for >$200K) and gave early gems
        // only +5. But a pre-liftoff 100x candidate HAS thin liquidity — that is
        // the whole point of catching it early. The old curve scored MOONSHOT
        // HIGHEST on already-pumped tokens that can no longer moon (scorer
        // inversion). Re-aim it: reward the "real-but-early" sweet spot ($8K-$80K)
        // where asymmetric upside lives, while still giving a small floor to the
        // thinnest (rug-risk) and the deepest (late) ends. Rug protection stays
        // with the dedicated holder/RC gates — this is upside targeting, not safety.
        val liqScore = when {
            liquidityObserved7389 in 8_000.0..80_000.0  -> 20   // early-gem sweet spot — pre-liftoff
            liquidityObserved7389 in 80_000.0..200_000.0 -> 14  // building momentum
            liquidityObserved7389 in 3_000.0..8_000.0   -> 12   // very early (higher risk, real upside)
            liquidityObserved7389 > 200_000             -> 8    // already liquid = less moonshot left
            else -> 3                                   // sub-$3K = mostly noise
        }
        score += liqScore
        
        // Volume momentum - CRITICAL for moonshots
        val volScore = when {
            volumeScore > 40 -> 20
            volumeScore > 30 -> 16
            volumeScore > 20 -> 12
            volumeScore > 10 -> 8
            else -> 0
        }
        score += volScore
        
        // Buy pressure - want strong buying
        // V5.0.8555 §LANE_SWEEP — superseded >75 → 18 / >65 → 14: a crowded tape is the top for a runner lane (5 of 6 MOONSHOT
        // live closes LOSS_BOUGHT_TOP); healthy demand (> 55 %) earns the same 10, a crowd earns no more.
        val buyScore = when {
            buyPressurePct > 55 -> 10
            buyPressurePct > 50 -> 6
            else -> 0
        }
        score += buyScore
        // V5.0.8535 §P1-04 — demonstrated saturation (a one-sided book once the launch is past pre-ignition) is docked here,
        // as SHITCOIN (>= 85 %) and MANIPULATED (momentum x pressure) already dock it; rising demand keeps its band above.
        val saturation8535 = SaturationPenalty8535.moonshot8535(buyPressurePct, phase)
        score -= saturation8535

        // V3 score integration (use V3's intelligence)
        val v3Score = when {
            v3EntryScore > 90 -> 15
            v3EntryScore > 80 -> 12
            v3EntryScore > 70 -> 8
            v3EntryScore > 60 -> 5
            else -> 0
        }
        score += v3Score
        
        // V5.0.7555 — bridge passes LaunchPhaseAuthority7401 enum names.
        // Score the actual canonical lifecycle instead of stale textual labels.
        // Moonshot wants pre/early expansion; fade/unknown never receive free
        // bullish points.
        // V5.0.8555 §LANE_SWEEP — superseded PRE_IGNITION +15 / IGNITION +12 / EXPANDING +7: the launch / breakout stages lost
        // 22-28 % at 5 minutes for MOONSHOT (BASE +20.7 %); the phase no longer buys points, a fade still costs them.
        val phaseScore = when (phase.trim().uppercase()) {
            "PRE_IGNITION", "IGNITION", "EXPANDING" -> 0
            "POST_PUMP_FADE" -> -10
            "MATURE_OR_UNKNOWN", "METADATA_HYDRATING", "" -> 0
            else -> 0
        }
        score += phaseScore
        
        // Collective intelligence bonus
        score += collectiveBonus

        // V5.9.404 — SYMBOLIC LAYER: NarrativeAI + CultMomentumAI.
        // Memecoins are linguistic objects — the symbol *is* the alpha.
        // We add a deterministic bonus when the symbol/name maps to a known
        // memetic cluster (frog/dog/cat/political/AI-theme/cult/rocket/etc),
        // and a further bonus when that cluster is "alive" (≥2 fires in the
        // last hour). These are additive and never subtract — the bot leans
        // into running narratives but a non-meme symbol still scores normally.
        val narrative = try { MemeNarrativeAI.detect(symbol = symbol, name = symbol) } catch (_: Throwable) { null }
        val rawNarrativeBonus = narrative?.baseBonus ?: 0
        val cultBonus = try { CultMomentumAI.bonusFor(narrative?.cluster ?: MemeNarrativeAI.Cluster.UNKNOWN) } catch (_: Throwable) { 0 }
        // V5.9.618 — closed feedback loop: scale narrative bonus by the cluster's
        // proven win-rate (≥30 trades). Fail-open before then; net effect at low
        // sample size is unchanged. This finally consumes the per-cluster WR data
        // MemeNarrativeAI has been collecting since V5.9.404.
        val clusterMult = try { MemeNarrativeAI.getClusterMultiplier(narrative?.cluster ?: MemeNarrativeAI.Cluster.UNKNOWN) } catch (_: Throwable) { 1.0 }
        val narrativeBonus = (rawNarrativeBonus * clusterMult).toInt()
        if (narrativeBonus > 0 || cultBonus > 0) {
            ErrorLogger.info(TAG, "${narrative?.cluster?.emoji ?: ""} ${symbol} narrative=${narrativeBonus} (raw=${rawNarrativeBonus} ×${"%.2f".format(clusterMult)}) cult=${cultBonus} (kw=${narrative?.matchedKeyword})")
        }
        score += narrativeBonus + cultBonus
        // Stash the cluster on the position later via addPosition (read by closePosition)

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.932 — HARVARD BRAIN PATTERN MEMORY (Pass 2: Moonshot lane).
        //
        // Replicates the V5.9.927-928 ShitCoin wiring. The Harvard brain
        // (EducationSubLayerAI) maintains a cross-trade pattern memory of
        // which feature signatures have historically won vs lost — but
        // only UnifiedScorer + ShitCoinTraderAI consumed it pre-932.
        //
        // Moonshot wins are the bot's biggest hitters (500%+ runs); having
        // them re-decide from base scoring every time while their own past
        // winning signatures sat unused in approvalPatterns was the second
        // biggest dropped-AGI gap. This closes it.
        //
        // Bounded: Harvard's own [-4, +10] clamp. Fail-open per FDG doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val harvardSig = mapOf(
                "MOONSHOT_TRADER"  to score.coerceIn(0, 100),
                "MCAP"             to mcapScore,
                "LIQUIDITY"        to liqScore,
                "VOLUME"           to volScore,
                "BUY_PRESSURE"     to buyScore,
                "V3_SCORE"         to v3Score,
                "PHASE"            to phaseScore,
                "NARRATIVE"        to narrativeBonus,
                "CULT"             to cultBonus,
            ).filterValues { it > 0 }
            val (harvardNudge, harvardReason) = com.lifecyclebot.v3.scoring.EducationSubLayerAI.approvalBoostFor(harvardSig)
            if (harvardNudge != 0) {
                score = (score + harvardNudge).coerceAtLeast(0)
                ErrorLogger.debug(TAG, "🎓 HARVARD PATTERN MEMORY: nudge=${if (harvardNudge >= 0) "+" else ""}$harvardNudge | $harvardReason → score=$score")
            }
            val harvardComponents = harvardSig.map { (k, v) ->
                ScoreComponent(name = k, value = v, reason = "moonshot_harvard")
            }
            com.lifecyclebot.v3.scoring.EducationSubLayerAI.recordEntryScores(mint, harvardComponents)
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // Minimum threshold — fluid by learning + paper mode
        // V5.9.404 — restored build #1941-era permissiveness. The bootstrap
        // floor of 30 (V5.9.235) was strangling fresh-launch entries that
        // historically delivered 500%+ runs. Soft scoring still penalises
        // weak setups; FluidLearningAI + Symbiosis still cull bad outcomes.
        // V5.9.1331 — STRATEGY CLEANUP (operator: 11.5% WR, 57W/440L bleed).
        // Moonshot paper floors were tuned for max throughput (12 / 20 / 30 / 45)
        // and that's now drowning the WR. Raise each tier by +8 (still well below
        // live-mode floors and the lane is REDUCED_SIZE_EXECUTION 0.60× anyway,
        // so size is already contained). The bar a Moonshot must clear is now
        // "marginally selective" instead of "anything that looks alive".
        // V5.0.7550 — score-floor learning must rehearse the same bar that
        // LIVE will execute. Mode changes settlement mechanics, not strategy quality.
        val minScoreFluid7267 = com.lifecyclebot.engine.truth.NativeScoreFloor8528.resolve("MOONSHOT", 30)
        val minScore = (minScoreFluid7267 * com.lifecyclebot.engine.LiveLayerGateRelaxer.floorMultiplier("MOONSHOT")).toInt()
        
        // V5.9.801 — operator audit Fix A+B: hoist WR Recovery Quality Floor
        // into the Moonshot entry path. Same rationale as ShitCoin: avoid
        // bypassing the FinalDecisionGate Smart Entry Gate when Moonshot
        // promotion fires its own signal. AGGRESSIVE → 45, MODERATE → 30,
        // FLUID/OFF → 0 (no floor).
        // V5.0.7693 — lane-aware: MOONSHOT is a runner lane and is exempt from
        // the lifetime-WR floor (it was 25 -> 43 on 5.0.7691, rejecting 88% of
        // candidates for a lane whose shadow proof read +17313% at 20% WR).
        val genericWrFloor7791 = try { com.lifecyclebot.engine.WrRecoveryPartial.minScoreFloor("MOONSHOT") } catch (_: Throwable) { 0 }
        if (genericWrFloor7791 > 0) try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_GENERIC_WR_FLOOR_IGNORED_TAIL_LANE_7791") } catch (_: Throwable) {}
        val wrFloor = 0
        // V5.9.1333 — Personality floor bias (-2..+6 pts, bounded). The
        // PersonalityMemoryStore traits steer the bot's caution. This is
        // additive on top of WR floors — never veto, only nudge.
        val personalityFloorBias = try {
            com.lifecyclebot.engine.PersonalityTraitMultipliers.scoreFloorBias()
        } catch (_: Throwable) { 0 }
        // V5.0.4126 — MOONSHOT ADAPTIVE GATE. Lane-specific fluid pivot:
        // hybrid recency-weighted WR steers the entry bar tighter when the
        // lane is bleeding (up to +20) and looser when it's winning (down
        // to -5). Cannot veto; only nudges the score floor. Auto-loosens
        // as WR recovers so the lane self-heals without intervention.
        val moonshotAdaptiveBias = try {
            com.lifecyclebot.engine.MoonshotAdaptiveGate.scoreFloorBias()
        } catch (_: Throwable) { 0 }
        // V5.0.7791 — dedicated early-runner evidence reaches the native brain before ownership.
        val earlyHunter7791 = try {
            val ts=com.lifecyclebot.engine.BotService.status.tokens[mint]
            if(ts!=null){
                val sc=setOf(ts.source,ts.lastPriceSource,ts.lastPriceDex).map{it.trim()}.filter{it.isNotBlank()&&!it.equals("UNKNOWN",true)}.size.coerceAtLeast(1)
                val pr=(ts.lastBuyPressurePct+ts.lastSellPressurePct).coerceAtLeast(1.0)
                val buys=((ts.lastBuyPressurePct/pr)*10.0).toInt().coerceAtLeast(0)
                val sells=((ts.lastSellPressurePct/pr)*10.0).toInt().coerceAtLeast(0)
                val safe=ts.safety.freezeAuthorityDisabled==true&&ts.safety.mintAuthorityDisabled==true&&ts.safety.tier!=com.lifecyclebot.engine.SafetyTier.HARD_BLOCK
                val holders7798=(ts.history.lastOrNull()?.holderCount?:0).coerceAtLeast(ts.peakHolderCount)
                val top7798=ts.topHolderPct?:ts.safety.topHolderPct
                val launch7798=try{com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts)}catch(_:Throwable){null}
                val smart7798=launch7798?.smartMoneyBuyers60s?:try{com.lifecyclebot.engine.truth.SmartMoneyFeed6394.smartMoneyBuysLast60s(mint)}catch(_:Throwable){0}
                val momentum7798=try{com.lifecyclebot.engine.MomentumPredictorAI.getMomentumScore(mint)}catch(_:Throwable){50.0}
                val danger7798=(ts.safety.summary+" "+ts.safety.bundleReason+" "+ts.safety.hardBlockReasons.joinToString(" ")).uppercase()
                val devSelling7798=danger7798.contains("DEV_SELL")||danger7798.contains("DEV SELL")
                val social7798=try{
                    val boost=com.lifecyclebot.v3.scoring.SocialVelocityAI.getBoostAmount(mint)
                    val meta=com.lifecyclebot.engine.BirdeyeMetaDataProvider.peekCached(mint)
                    val links=listOf(meta?.website.orEmpty(),meta?.twitter.orEmpty(),meta?.telegram.orEmpty()).count{it.isNotBlank()}
                    (links*2.0 + when{boost>=1000->6.0;boost>=500->4.0;boost>=100->2.0;else->0.0}).coerceIn(0.0,12.0)
                }catch(_:Throwable){0.0}
                com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.scoreCandidate(
                    mint=mint,symbol=symbol,mcapUsd=marketCapUsd,liquidityUsd=liquidityObserved7389,
                    vol1hUsd=ts.tokenMap.volume1hUsd?:0.0,sourceCount=sc,
                    buysLastWindow=launch7798?.buyTx60s?:buys,sellsLastWindow=launch7798?.sellTx60s?:sells,
                    rugSafetyConfirmed=safe,holderCount=holders7798,holderGrowthPct=ts.holderGrowthRate,
                    topHolderPct=top7798,smartMoneyBuys60s=smart7798,
                    distinctBuyers60s=launch7798?.distinctBuyers60s?:0,
                    largestBuyerSharePct60s=launch7798?.largestBuyerSharePct60s?:-1.0,
                    top3BuyerSharePct60s=launch7798?.top3BuyerSharePct60s?:-1.0,
                    momentumScore=momentum7798,bundleRisk=ts.safety.bundleRisk,
                    firstBlockSupplyPct=ts.safety.firstBlockSupplyPct,
                    devSelling=devSelling7798||(launch7798?.devSellTx60s?:0)>0,
                    socialVelocityScore=social7798,emitTelemetry=false
                )
            } else null
        } catch (_:Throwable){null}
        val hunterLift7791=when(earlyHunter7791?.tier){
            com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.Tier.ELITE->15
            com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.Tier.STRONG->8
            else->0
        }
        if(hunterLift7791>0){score=(score+hunterLift7791).coerceAtMost(150);try{com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_EARLY_HUNTER_NATIVE_LIFT_7791_"+(earlyHunter7791?.tier?.name?:"NONE"))}catch(_:Throwable){}}
        // V5.0.4128 — PATTERN GOLDEN GOOSE. Sharp asymmetric bias from
        // TokenWinMemory pattern data (e.g. theme_space 82% WR n=75 = GOLD;
        // theme_musk 0% WR n=11 = TOXIC). Bias is applied to the SCORE
        // itself (additive, ±35 bounded) so a marginal gold-pattern token
        // can clear the floor and a strong-but-toxic token gets pushed
        // below. Catastrophic verdict (n≥15, WR≤5%) → hard reject.
        val gooseEdge = try { com.lifecyclebot.engine.PatternGoldenGoose.edge("", symbol) } catch (_: Throwable) { null }
        val moonshotPatternSizeMult7791=1.0
        if(gooseEdge?.verdict==com.lifecyclebot.engine.TokenWinMemory.Verdict.CATASTROPHIC){
            // V5.0.9727 (R194) — other coins with a like name lost: counted, never a mark or a size cut on this coin
            try{com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_PATTERN_CATASTROPHIC_RECORD_ONLY_9727")}catch(_:Throwable){}
        }else{
            val gooseBias=com.lifecyclebot.engine.truth.LearntBars9515.groupNudge9727(gooseEdge?.scoreBias?:0)
            if(gooseBias!=0)score=(score+gooseBias).coerceAtLeast(0)
        }
        // V5.0.9515 — the learnt floor binds; the lane win-rate nudges may lower it, never raise it (LearntBars9515)
        val nudgedMinScore9515 = (maxOf(minScore, wrFloor) + personalityFloorBias + moonshotAdaptiveBias).coerceAtLeast(0)
        val effectiveMinScore = com.lifecyclebot.engine.truth.LearntBars9515.scoreBar9515(maxOf(minScore, wrFloor), personalityFloorBias + moonshotAdaptiveBias)
        try { com.lifecyclebot.engine.truth.LearntBars9515.noteScore9515(score, effectiveMinScore, nudgedMinScore9515) } catch (_: Throwable) {}
        if (score < effectiveMinScore) {
            val gateTag = try { com.lifecyclebot.engine.MoonshotAdaptiveGate.phaseTag() } catch (_: Throwable) { "gate_off" }
            val gooseTag = gooseEdge?.tag ?: "no_goose"
            val tag = if (wrFloor > 0 && score < wrFloor) "wr_recovery_score_floor" else "score"
            return MoonshotScore(false, score, 0.0,
                "${tag}_${score}_below_${effectiveMinScore}_(base=${minScore}_wr=${wrFloor}_gate=${gateTag}_goose=${gooseTag})",
                effectiveFloor8535 = effectiveMinScore)
        }

        // V5.0.4317 — learned expectancy is soft shaping, not a terminal
        // non-safety veto. Keep a tiny probe so the score band can recover
        // if market regime changes while preserving attribution.
        var moonshotExpectancySoftSize4317 = 1.0
        if (com.lifecyclebot.engine.ScoreExpectancyTracker.shouldReject("MOONSHOT", score)) {
            val mean = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketMean("MOONSHOT", score)
            val n = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketSamples("MOONSHOT", score)
            moonshotExpectancySoftSize4317 = 0.60
            ErrorLogger.info(TAG, "🚀 MOONSHOT_EXPECTANCY_RECOVERY_PROBE_4317: score=$score μ=${"%+.1f".format(mean ?: 0.0)}% n=$n — size×0.60")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_EXPECTANCY_RECOVERY_PROBE_4317") } catch (_: Throwable) {}
        }
        
        // Calculate confidence
        val confidence = min(100.0, (score.toDouble() / 120) * 100 + (v3Confidence * 0.2))
        
        // Position sizing based on score and mode
        val baseSize = when (mode) {
            SpaceMode.ORBITAL -> BASE_POSITION_SOL
            SpaceMode.LUNAR -> BASE_POSITION_SOL * 1.25
            SpaceMode.MARS -> BASE_POSITION_SOL * 1.5
            SpaceMode.JUPITER -> BASE_POSITION_SOL * 2.0
        }
        
        val baseSizeAdj = when {
            score > 100 -> baseSize * 2.5
            score > 85 -> baseSize * 2.0
            score > 70 -> baseSize * 1.5
            else -> baseSize
        }

        // ── V5.9.880 — BehaviorAI sizing wire-up for MOONSHOT lane ──
        // Sibling to V5.9.817 (Meme) / V5.9.878 (Quality) / V5.9.879 (BlueChip).
        // Moonshot is the highest-risk lane — JUPITER mode sizes up to 2.0×
        // BASE_POSITION_SOL and the score-ladder multiplies that by up to 2.5×.
        // That's up to 5× the normal BASE size on a single Moonshot. With
        // BehaviorAI dark on this lane, a tilt period was 5×-leveraging into
        // the same loss-streak that auto-deescalated the global brain.
        //
        // This is THE lane where adaptive sizing matters most for capital
        // preservation. After this wire-up, JUPITER mode at score 100+
        // during BehaviorAI band 2 sizes:
        //    baseSize * 2.5 * 0.7 (behavior) * 0.7 (grade) = 1.225×
        // instead of the previous 2.5× — a 50% capital protection during tilt.
        //
        // Per doctrine #86: bounded multipliers, fail-open, no veto.
        // Min function still applied AFTER composition so MAX_POSITION_SOL
        // cap is preserved.
        var behaviorSizeMult = 1.0
        var behaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            behaviorSizeMult = rawSize.coerceIn(0.5, 1.5)

            // Moonshot uses higher score thresholds — score >100 is "elite"
            //   100+ = A, 85+ = B, 70+ = C, else D
            val inferredGrade = when {
                score > 100 -> "A"
                score > 85 -> "B"
                score > 70 -> "C"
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

        var sizeSol = min(baseSizeAdj * behaviorSizeMult * behaviorGradeMult * moonshotExpectancySoftSize4317 * moonshotPatternSizeMult7791, MAX_POSITION_SOL)

        // V5.9.1455 — CALIBRATION SIZE SHAPE (parity with Quality/BlueChip/Manip/etc).
        // Moonshot had shouldReject but NOT the graduated calibrationSizeMult, so
        // mildly-negative-but-not-skip-worthy bands ran full size — part of the
        // MOONSHOT EV=-6.42%/trade give-back in 5.0.3456. Trim (never veto; FDG
        // final) by this band's rolling mean PnL. Positive / under-sampled bands
        // return 1.0 and are untouched, so genuine moonshot runners keep full size.
        try {
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult("MOONSHOT", score)
            if (calMult.isFinite() && calMult < 1.0) {
                sizeSol = (sizeSol * calMult).coerceAtLeast(0.01)
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // V5.0.4326 — cache-only UltimateEdgeEngine readback for Moonshot.
        // Open/close events warm cards; entry sizing only consumes cached state.
        try {
            val edgeCard4326 = com.lifecyclebot.engine.UltimateEdgeEngine.cached(mint, "MOONSHOT")
            if (edgeCard4326 != null) {
                // V5.0.7112 — accept the graph's negative verdict too.
                val edgeBias4326 = edgeCard4326.scoreBias.coerceIn(-5, 5)
                if (edgeBias4326 != 0) score = (score + edgeBias4326).coerceAtLeast(0)
                val edgeSize4326 = edgeCard4326.sizeMult.coerceIn(0.90, 1.08)
                sizeSol = (sizeSol * edgeSize4326).coerceAtLeast(0.01)
                if (edgeSize4326 != 1.0) {
                    ErrorLogger.debug(TAG, "🚀🧠 ULTIMATE_EDGE_MOONSHOT_CACHE_SHAPE_4326: $symbol score+$edgeBias4326 size×${edgeSize4326.fmt(3)} ${edgeCard4326.semanticReason.take(90)}")
                }
            }
        } catch (_: Throwable) { /* fail-open cache read */ }

        // V5.9.926 — GLOBAL COMPOUND MULTIPLIER (Pass A fix).
        // Operator: 5 of 9 lanes were not consuming AutoCompoundEngine.
        // Same upside-only pattern as CashGen / ShitCoin: only boosts on
        // accumulated winning trades, never shrinks, capped at MAX*1.5
        // so a runaway compound state can't bust live risk budgets.
        try {
            val globalMultiplier = com.lifecyclebot.engine.AutoCompoundEngine.getSizeMultiplier()
            if (globalMultiplier.isFinite() && globalMultiplier > 1.0) {
                sizeSol *= globalMultiplier
                sizeSol = sizeSol.coerceAtMost(MAX_POSITION_SOL * 1.5)
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        val highConvictionRunner7791=runnerShaped7266||earlyHunter7791?.tier==com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.Tier.ELITE||earlyHunter7791?.tier==com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.Tier.STRONG
        if(highConvictionRunner7791&&score>=effectiveMinScore+10){
            val fm=if(earlyHunter7791?.tier==com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.Tier.ELITE)0.75 else 0.65
            val nf=min(baseSizeAdj,MAX_POSITION_SOL)*fm
            if(sizeSol<nf){sizeSol=nf;try{com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_NATIVE_CONVICTION_SIZE_FLOOR_7791")}catch(_:Throwable){}}
        }
        // V5.2: Apply FluidLearningAI adjustments to SL/TP
        val fluidTp0 = FluidLearningAI.getFluidTakeProfit(mode.baseTP, "MOONSHOT_${mode.name}")
        val fluidSl0 = FluidLearningAI.getFluidStopLoss(kotlin.math.abs(mode.baseSL))
        // V5.9.1379 — closed-loop lane exit tuner: nudge TP/SL by the lane's learnt,
        // bounded multipliers (tpMult 0.60-1.40, slMult 0.70-1.30 on magnitude). The
        // -15% hard floor below is applied AFTER, so the tuner can never breach it.
        val tpMult = com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult("MOONSHOT")
        val slMult = com.lifecyclebot.engine.learning.LaneExitTuner.getSlMult("MOONSHOT")
        val fluidTp = fluidTp0 * tpMult
        val fluidSl = fluidSl0 * slMult
        
        // V5.9.235: Absolute SL floor — FluidLearningAI/tuner can widen stops on paper;
        // cap at HARD_FLOOR_STOP so a thin ORBITAL token can't bleed to -20%+
        val clampedSl = maxOf(-fluidSl, HARD_FLOOR_STOP)  // e.g. max(-4, -15) = -4; max(-22, -15) = -15

        // V5.0.6445 LANE TRADER WIRE-THROUGH — route Moonshot sizing
        // through the canonical bridge for lane-cap parity. MIN preserves
        // the trader's own reductions. Wallet SOL sourced from canonical
        // paper cash (Moonshot's scoreToken has no wallet param).
        val moonshotProposal9320 = try {
            // V5.0.7231 §P0_LIVE_SIZING_WALLET_PROXY_AT_SOURCE — read the
            //   live wallet directly when we're in live mode.  The
            //   TraderSizingBridge6444 substitution was a downstream
            //   safety net; the counter that must go to zero
            //   (LIVE_SIZING_WALLET_PROXY_WAS_PAPER_CASH_7226) measures
            //   what CALLERS pass in, so the fix has to land here.
            val walletSolProxy = if (isPaper) {
                com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol().coerceAtLeast(0.0)
            } else {
                val cached = try { com.lifecyclebot.engine.WalletManager.cachedSolBalance() } catch (_: Throwable) { 0.0 }
                val status = try { com.lifecyclebot.engine.BotService.status.walletSol } catch (_: Throwable) { 0.0 }
                // V5.0.7789 — LIVE_WALLET_AUTHORITY_6686 wins; cache is fallback only.
                (if (status.isFinite() && status > 0.0) status else cached).coerceAtLeast(0.0)
            }
            com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.resolve(mint, "MOONSHOT", isPaper) {
                // Same pre-existing sizing inputs: recording provenance must not enable additional mint contributors.
                com.lifecyclebot.engine.truth.TraderSizingBridge6444.resolveForLane(
                    laneName = "MOONSHOT", requestedSol = sizeSol, walletSol = walletSolProxy, paperMode = isPaper,
                )
            }
        } catch (_: Throwable) { com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Proposal(sizeSol, null) }
        val _moonshotFinalSol = moonshotProposal9320.amountSol
        return MoonshotScore(
            eligible = true,
            score = score,
            confidence = confidence,
            effectiveFloor8535 = effectiveMinScore,
            suggestedSizeSol = _moonshotFinalSol,
            sizingReceipt9320 = moonshotProposal9320.receipt,
            hunter9498 = earlyHunter7791?.takeIf { it.signalsFired.isNotEmpty() }?.let {
                com.lifecyclebot.engine.truth.HunterTrace9498.Read(mint, System.currentTimeMillis(), it.tier.name,
                    it.composite, it.mcapUsd, it.signalsFired.joinToString(","))
            },
            takeProfitPct = fluidTp,
            stopLossPct = clampedSl,  // V5.9.235: hard floor applied
            spaceMode = mode,
            isCollectiveBoost = isCollective,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CROSS-TRADE PROMOTION - The path from other layers to Moonshot
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Called by other layers when a position hits +200%+
     * Returns true if we should promote to Moonshot
     */
    fun shouldPromoteToMoonshot(
        mint: String,
        symbol: String,
        fromLayer: String,
        currentPnlPct: Double,
        currentPrice: Double,
        marketCapUsd: Double,
    ): Boolean {
        // Check if eligible for promotion
        if (currentPnlPct < CROSS_TRADE_PROMOTION_PCT) {
            return false
        }
        
        // Check if within moonshot mcap range
        if (marketCapUsd < minMarketCapUsdFluid7719() || marketCapUsd > MAX_MARKET_CAP_USD) {
            return false
        }
        
        // Check position limits
        if (activePositions.size >= effectiveMaxPositions()) {
            return false
        }
        
        // Register as candidate
        promotionCandidates[mint] = PromotionCandidate(
            mint = mint,
            symbol = symbol,
            fromLayer = fromLayer,
            currentPnlPct = currentPnlPct,
            currentPrice = currentPrice,
            marketCapUsd = marketCapUsd,
            timestamp = System.currentTimeMillis(),
        )
        
        ErrorLogger.info(TAG, "🚀 PROMOTION CANDIDATE: $symbol from $fromLayer | " +
            "+${currentPnlPct.toInt()}% | \$${(marketCapUsd/1000).toInt()}K mcap")
        
        return true
    }
    
    /**
     * Execute the cross-trade promotion
     * Called after the original layer closes its position
     */
    fun executePromotion(
        mint: String,
        symbol: String,
        fromLayer: String,
        entryPrice: Double,
        positionSol: Double,
        currentPnlPct: Double,
        marketCapUsd: Double,
        liquidityUsd: Double,
        isPaper: Boolean,
    ): Boolean {
        if (!isEnabled.get()) return false
        
        val mode = detectSpaceMode(marketCapUsd)
        
        // V5.2: Promoted trades get TIGHTER stop loss since profit is already locked
        // Normal Moonshot uses mode.baseSL, but promotions need protection
        val tightSL = -5.0  // Only allow 5% drawdown from promotion price
        
        val position = MoonshotPosition(
            mint = mint,
            symbol = symbol,
            entryPrice = entryPrice,
            entrySol = positionSol,
            entryTime = System.currentTimeMillis(),
            takeProfitPct = mode.baseTP,
            stopLossPct = tightSL.coerceAtLeast(HARD_FLOOR_STOP),  // V5.9.235: floor applied
            marketCapUsd = marketCapUsd,
            liquidityUsd = liquidityUsd,
            entryScore = 100.0,  // Already proven winner
            spaceMode = mode,
            isPaperMode = isPaper,
            promotedFrom = fromLayer,
            peakPnlPct = currentPnlPct,
        )
        
        ErrorLogger.info(TAG, "🚀✨ PROMOTION: $symbol | TIGHT SL=$tightSL% (protecting $fromLayer profits)")
        
        addPosition(position)
        
        // Notify AI CrossTalk about the promotion
        try {
            AICrossTalk.notePromotion()
        } catch (_: Exception) { }
        
        promotionCandidates.remove(mint)
        
        ErrorLogger.info(TAG, "🚀✨ PROMOTED TO MOONSHOT: $symbol from $fromLayer | " +
            "${mode.emoji} ${mode.displayName} | +${currentPnlPct.toInt()}% at promotion | " +
            "Let it RIDE!")
        
        return true
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // COLLECTIVE LEARNING INTEGRATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Called when a raw, sanitized 10x+ (>= +900%) trade is reported from the
     * collective network. avgEntryMcap may be 0.0 when the peer signal schema
     * does not carry entry market cap; that value is retained as UNKNOWN and is
     * not used to manufacture scoring evidence.
     */
    fun recordCollectiveWinner(
        mint: String,
        symbol: String,
        peakGainPct: Double,
        networkTraders: Int,
        avgEntryMcap: Double,
        confidence: Double,
    ) {
        collectiveWinners[mint] = CollectiveWinner(
            mint = mint,
            symbol = symbol,
            peakGainPct = peakGainPct,
            networkTraders = networkTraders,
            avgEntryMcap = avgEntryMcap,
            lastUpdate = System.currentTimeMillis(),
            confidence = confidence,
        )
        
        ErrorLogger.info(TAG, "🪐 COLLECTIVE WINNER: $symbol | " +
            "+${peakGainPct.toInt()}% peak | $networkTraders traders | " +
            "conf=${(confidence * 100).toInt()}%")
    }
    
    /**
     * Check if a token is a collective winner
     */
    fun isCollectiveWinner(mint: String): Boolean = collectiveWinners.containsKey(mint)
    
    /**
     * Clean old collective winners (older than 24h)
     */
    fun cleanCollectiveWinners() {
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        collectiveWinners.entries.removeIf { it.value.lastUpdate < cutoff }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun hasPosition(mint: String): Boolean = activePositions.containsKey(mint)

    // V5.0.7389 — the lane's live stop in pnl% (negative) for the fast tick path, or
    // null when this lane has no position on the mint. Mirrors the loss gates of
    // checkExit in order: hard floor (tightened by LosingPatternMemory), the early
    // tight stop while peak < +8% (minOf(-5, hardFloor), so never tighter than the
    // floor), the <=12-min -10% dead exit, and the position's stopLossPct once past
    // the breather window. The tightest applies.
    //
    /**
     * V5.0.7695 — the LIVE "let it develop" rule V5.0.6383 applied to the
     * time-based FLAT_EXIT, applied to every other FLAT_EXIT producer in
     * checkExit (hold-bucket, LLM override, lab promoted rule). A live runner
     * position under 15 minutes, or one that ever printed +3%, is left to its
     * stops and locks. Paper positions are unchanged: paper's job is to explore.
     */
    private fun liveFlatExitSuppressed7695(pos: MoonshotPosition, holdMinutes: Long, pnlPct: Double, source: String): Boolean {
        if (pos.isPaperMode) return false
        val stillFresh = holdMinutes < 15L
        val hadUpsideBlink = pos.peakPnlPct >= 3.0
        if (!stillFresh && !hadUpsideBlink) return false
        ErrorLogger.info(TAG, "🛡️ LIVE_WINNER_PROTECT_7695[$source]: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min | peak=+${pos.peakPnlPct.toInt()}% (FLAT_EXIT suppressed — let it develop)")
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_WINNER_PROTECT_FLAT_EXIT_SUPPRESSED_6383")
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_WINNER_PROTECT_FLAT_EXIT_SUPPRESSED_7695_$source")
        } catch (_: Throwable) {}
        return true
    }

    private fun matchesHeldStopLotA07(pos: MoonshotPosition, held: com.lifecyclebot.data.Position): Boolean {
        if (pos.isPaperMode != held.isPaperPosition) return false
        val nativeId = pos.entryContext9320?.positionId
        // Keep legacy rows usable when one side has no ID; decline only a known mismatch.
        return nativeId.isNullOrBlank() || held.positionId.isBlank() || nativeId == held.positionId
    }

    fun stopFor(ts: com.lifecyclebot.data.TokenState, held: com.lifecyclebot.data.Position): Double? {
        if (ts.position !== held) return null
        val book = if (held.isPaperPosition) paperPositions else livePositions
        val pos = book[ts.mint]?.takeIf { matchesHeldStopLotA07(it, held) } ?: return null
        val predictiveSlPct: Double? = if (!pos.entryScore.isFinite()) null else try {
            com.lifecyclebot.engine.ExitDoctrine8169.recommendedSlPct8169(  // V5.0.8169 — never inside the lane's 15% invalidation
                tradingMode = "MOONSHOT",
                v3Score = pos.entryScore.toInt(),
            )
        } catch (_: Throwable) { null }
        val effectiveHardFloor = if (predictiveSlPct != null) maxOf(HARD_FLOOR_STOP, predictiveSlPct) else HARD_FLOOR_STOP
        var stop = effectiveHardFloor
        val holdSeconds = (System.currentTimeMillis() - pos.entryTime) / 1000
        val holdMinutes = holdSeconds / 60
        // V5.0.8030 — one stop per lane: the first 12 minutes hold the runner floor (StopAuthority7887, 15%), not a
        // tick-path -10% that contradicted checkExit's -20 floor and cut STRONG coins on the dip before their run.
        // V5.0.8169 — the position's own ordinary stop (StopAuthority7887: lane doctrine, round trip + measured 1m noise), 15..25%.
        if (holdMinutes <= 12) stop = maxOf(stop, -com.lifecyclebot.engine.ExitDoctrine8169.earlyRunnerStopMag8169(ts, held))
        // V5.0.9137 — the position's mode stop (ORBITAL -10, LUNAR -12 x tuner) waits for the 12-minute hold to end.
        if (modeStopActive9137(holdMinutes) && pos.stopLossPct < 0.0) stop = maxOf(stop, pos.stopLossPct)
        return if (ts.position === held && book[ts.mint] === pos) stop else null
    }

    /**
     * V5.0.9137 §MOONSHOT_FIRST_12_MINUTES_HOLD_THE_RUNNER_STOP — owner live CSV 2026-12-01: three MOONSHOT entries were cut at
     * TICK_HARD_FLOOR_-10PCT 1.4 to 3.3 minutes in (realised -6.6 / -11.4 / -12.1 %); two of them then ran +101 % and +40 %
     * within the hour. 8030 / 8298 hold the first 12 minutes at the runner stop (15 %), but the breather only skipped a
     * mode stop tighter than -10 %, so ORBITAL's -10 and LUNAR's -12 x tuner still tightened [stopFor] and [checkExit] to -10..-12
     * inside that window. Pure: does the position's own mode stop apply at [holdMinutes]? Only once the 12-minute hold ends.
     */
    fun modeStopActive9137(holdMinutes: Long): Boolean = holdMinutes > EARLY_HOLD_MINUTES_9137

    const val EARLY_HOLD_MINUTES_9137 = 12L

    fun restorePosition(position: MoonshotPosition) {
        synchronized(activePositions) { activePositions[position.mint] = position }
        // V5.0.8083 — restored rows join their mode book, so onPartialSell / exits see them like fresh entries.
        val restoreBook8083 = if (position.isPaperMode) paperPositions else livePositions
        synchronized(restoreBook8083) { restoreBook8083.putIfAbsent(position.mint, position) }
        ErrorLogger.warn(TAG, "🌙 MOONSHOT RESTORED: ${position.symbol} | mode=${position.spaceMode.name} | entry=${position.entryPrice.fmt(8)} | ${if (position.isPaperMode) "PAPER" else "LIVE"}")
    }

    /** Market marks are shared, but a mark never copies either book's basis, peak or stop. */
    fun updateLivePrice(mint: String, price: Double) {
        if (!price.isFinite() || price <= 0.0) return
        paperPositions[mint]?.lastSeenPrice = price
        livePositions[mint]?.lastSeenPrice = price
    }

    // V5.0.6826 §MOONSHOT_LADDER_SELF_TERMINATION — fraction of the REMAINING
    // position to sell at one rung. Must never be the cumulative ledger.
    //
    // partialSellPct accumulates what has already been sold (see onPartialSell).
    // Returning it here made the 7-rung ladder self-terminating:
    //   +20%  -> ledger 0.00, sold 0.50           -> ledger 0.50
    //   +50%  -> read 0.50, sold half the rest    -> ledger 1.00
    //   +100% -> read 1.00  -> FULL LIQUIDATION AT 2x
    // A lane whose ladder runs to +10000% could therefore never hold anything
    // past 2x, which is why moonshot never rode a 10x/100x. The caller passes
    // this straight to requestPartialSellConfirmed6566(sellPercentage=...).
    //
    // At 0.15 per rung the moonbag survives the whole ladder:
    // (1 - 0.15)^7 ~= 0.32, so ~32% still rides into the +10000% rung, matching
    // the same "de-risk on the way up, keep a real runner" reasoning as
    // WrRecoveryPartial's 0.15-0.20 fractions.
    private val PARTIAL_RUNG_FRACTIONS_7791 = doubleArrayOf(0.10,0.10,0.12,0.12,0.15,0.15,0.15)

    /** Fraction of remaining position sold at the NEXT rung. */
    fun getPartialSellPct(mint: String, isPaper: Boolean = isPaperMode): Double {
        val book8527 = if (isPaper) paperPositions else livePositions
        val idx = synchronized(book8527) { book8527[mint]?.partialRungsTaken } ?: 0
        return PARTIAL_RUNG_FRACTIONS_7791.getOrElse(idx.coerceAtLeast(0)){0.15}
    }

    /**
     * V5.9.705 — Called by BotService after a PARTIAL_TAKE sell executes successfully.
     * Reduces the sub-trader's tracked entrySol so rehydratePositionFromSubTraders
     * restores the correct remaining size, not the original full size.
     */
    /** V5.0.8527 — capture the native generation before execution; project only the applied canonical slice. */
    fun partialProjection8527(ts: com.lifecyclebot.data.TokenState):
        (com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?) -> Boolean {
        val book = if (ts.position.isPaperPosition) paperPositions else livePositions
        return com.lifecyclebot.engine.truth.NativePartialProjection8527.capture8527(
            book, ts, { it.isPaperMode }, { pos, receipt ->
                pos.copy(entrySol = receipt.remainingCostSol, firstTakeDone = true,
                    partialRungsTaken = (pos.partialRungsTaken + 1).coerceAtMost(PARTIAL_TAKE_LADDER.size),
                    partialSellPct = receipt.cumulativeSoldFraction)
            },
            applied = { previous, next, _ ->
                // The restore-only alias must not resurrect the pre-partial object.
                synchronized(activePositions) {
                    if (activePositions[previous.mint] === previous) {
                        if (next == null) activePositions.remove(previous.mint) else activePositions[previous.mint] = next
                    }
                }
            },
        )
    }



    
    fun getActivePositions(): List<MoonshotPosition> {
        // V5.0.8083 — addPosition writes the per-mode books; the legacy map only ever held restored rows, so this
        // returned [] for every live/paper Moonshot entry (UI counts, BotService sweep, ladder step all blind).
        val out = LinkedHashMap<String, MoonshotPosition>()
        synchronized(activePositions) { activePositions.values.forEach { out[it.mint] = it } }
        synchronized(livePositions) { livePositions.values.forEach { out[it.mint] = it } }
        synchronized(paperPositions) { paperPositions.values.forEach { out[it.mint] = it } }
        return out.values.toList()
    }

    fun getActivePositionsForMode(isPaper: Boolean): List<MoonshotPosition> {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) {
            positions.values.toList()
        }
    }

    /** V5.9.1565 — metadata-only ghost eviction for BotService forcedOpen reaper. */
    fun evictGhost(mint: String, isPaper: Boolean = isPaperMode): Boolean {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) { positions.remove(mint) != null }
    }
    
    /** Refresh only this native generation after canonical fill proof; pending quotes never become a price basis. */
    fun projectEntry9320(context: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context) {
        if (context.lane != "MOONSHOT") return
        val book = if (context.isPaper) paperPositions else livePositions
        book.computeIfPresent(context.mint) { _, previous ->
            if (!com.lifecyclebot.engine.truth.NativeEntryContext9320.canProject(previous.entryContext9320, context) ||
                previous.entryContext9320 == context) previous
            else {
                val price = requireNotNull(context.entryPriceUsd)
                val high = com.lifecyclebot.engine.truth.NativeEntryContext9320.highWater(
                    previous.entryContext9320?.confirmed == true, previous.highWaterMark, price)
                val projected = previous.copy(entryPrice = price, entrySol = requireNotNull(context.remainingCostSol),
                    entryTime = context.entryTimeMs,
                entryScore = context.decisionScore ?: previous.entryScore, marketCapUsd = context.decisionMarketCapUsd ?: Double.NaN,
                    liquidityUsd = context.decisionLiquidityUsd ?: Double.NaN,
                    highWaterMark = high,
                    trailingStop = if (previous.entryContext9320?.confirmed == true) previous.trailingStop
                        else price * 0.85,
                    lastSeenPrice = if (previous.entryContext9320?.confirmed == true) previous.lastSeenPrice else price,
                    entryBuyPressurePct = context.observation("buyRatio"), entryAgeMinutes = context.observation("tokenAge"),
                    entryHolderCount = com.lifecyclebot.engine.truth.NativeEntryContext9320.holderCount(context),
                    entryTopHolderPct = context.observation("holderConc"), entryRugcheckScore = context.observation("rugcheck"),
                    entryHolderGrowthRate = context.observation("holderGrowth"), entryVolumeUsd = context.observation("volume24hUsd"),
                    entryEmaFanState = com.lifecyclebot.engine.truth.AdaptiveEntryWitness8527.emaName8527(context.observation("emaFan")),
                    entryContext9320 = context)
                activePositions.replace(context.mint, previous, projected)
                if (previous.entryContext9320?.confirmed == false && context.decisionMarketCapUsd != null) {
                    try { LayerTransitionManager.registerPosition(context.mint, previous.symbol,
                        LayerTransitionManager.TradingLayer.MOONSHOT, context.decisionMarketCapUsd, price) } catch (_: Throwable) {}
                }
                projected
            }
        }
    }

    fun addPosition(position: MoonshotPosition) {
        val entryPositions7858 = if (position.isPaperMode) paperPositions else livePositions
        synchronized(entryPositions7858) {
            entryPositions7858[position.mint] = position
        }
        
        val targetMap = if (position.isPaperMode) paperPositions else livePositions
        synchronized(targetMap) {
            targetMap[position.mint] = position
        }
        
        dailyTradeCount.incrementAndGet()
        if (position.entryScore.isFinite()) try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(position.mint, position.symbol, "MOONSHOT", position.spaceMode.name, position.entryScore.toInt().coerceIn(0, 100), "moonshot_open_size_${position.entrySol.fmt(4)}") } catch (_: Throwable) {}
        
        val promoLabel = if (position.promotedFrom != null) "[PROMOTED from ${position.promotedFrom}] " else ""
        
        ErrorLogger.info(TAG, "🚀 ${position.spaceMode.emoji} MOONSHOT ENTRY: ${position.symbol} | $promoLabel" +
            "${position.spaceMode.displayName} | " +
            "mcapUsd=${position.marketCapUsd.takeIf { it.isFinite() } ?: "unknown"} | " +
            "size=${position.entrySol.fmt(3)} SOL | " +
            "TP=${position.takeProfitPct.toInt()}% SL=${position.stopLossPct.toInt()}%")

        // V5.9.808 — operator triage: BrainConsensusGate visibility hook.
        // MOONSHOT entries bypass FDG's allow/block counter (FDG shows
        // 0 allow / 933 block while EXEC_BUY=895). Result: the V5.9.806
        // BrainConsensusGate never fires on MOONSHOT and the danger-bucket
        // intelligence is unused. This call is TELEMETRY-ONLY — we log
        // the consensus verdict so operator can see what it WOULD say,
        // but do not block the entry yet. Once we trust the signal across
        // a few hundred MOONSHOT trades we can promote to binding.
        if (position.entryScore.isFinite()) try {
            val bucket = com.lifecyclebot.engine.LosingPatternMemory.bucketKey(
                tradingMode = "MOONSHOT",
                score = position.entryScore.toInt(),
            )
            val stats = com.lifecyclebot.engine.LosingPatternMemory.stats(
                tradingMode = "MOONSHOT",
                v3Score = position.entryScore.toInt(),
            )
            val tag = if (stats.isDangerous) "🧠⚠ DANGER_BUCKET" else "🧠 ok_bucket"
            ErrorLogger.info(
                TAG,
                "$tag MOONSHOT entry on $bucket — bucketLosses=${stats.losses} bucketWins=${stats.wins} meanPnl=${"%+.1f".format(stats.meanPnl)}% (advisory)"
            )
        } catch (_: Throwable) {}

        // V5.9.404 — telegraph the open into CultMomentumAI so subsequent
        // tokens in the same cluster ride the live narrative bonus.
        try {
            val match = MemeNarrativeAI.detect(symbol = position.symbol, name = position.symbol)
            if (match.cluster != MemeNarrativeAI.Cluster.UNKNOWN) {
                CultMomentumAI.noteOpen(match.cluster)
            }
        } catch (_: Throwable) {}
    }
    
    fun closePosition(
        mint: String, exitPrice: Double, exitReason: ExitSignal, isPaper: Boolean = isPaperMode,
        expectedLotA03: com.lifecyclebot.data.Position? = null,
    ) {
        // Close only the account identified by the confirmed sell.
        val closePositions7858 = if (isPaper) paperPositions else livePositions
        val pos = synchronized(closePositions7858) { closePositions7858[mint] } ?: return
        if (expectedLotA03 != null && !com.lifecyclebot.engine.SpecialistCloseProjection7858.matchesExpectedLotA03(
                expectedLotA03, isPaper, pos.isPaperMode, pos.entryContext9320?.positionId, pos.entryTime,
            )) return
        if (!com.lifecyclebot.engine.SpecialistCloseProjection7858.mayClose(mint, isPaper, pos.entryTime)) return
        if (!closePositions7858.remove(mint, pos)) return
        // V5.0.8083 — the legacy restored row leaves with it (no ghost in getActivePositions after close).
        activePositions.remove(mint, pos)

        // ═══════════════════════════════════════════════════════════════════
        // V5.2 FIX: RELEASE TRADE AUTHORIZER LOCK
        // This allows the token to be re-entered or promoted to another layer
        // ═══════════════════════════════════════════════════════════════════
        try {
            com.lifecyclebot.engine.TradeAuthorizer.releasePosition(
                mint = mint,
                reason = "MOONSHOT_${exitReason.name}",
                book = com.lifecyclebot.engine.TradeAuthorizer.ExecutionBook.MOONSHOT,
                isPaperMode = isPaper
            )
        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.debug(TAG, "Failed to release Moonshot lock: ${e.message}")
        }
        
        val settled = com.lifecyclebot.engine.SpecialistCloseProjection7858.settledOutcome(mint, isPaper, pos.entryTime, "MOONSHOT")
        if (settled == null) {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SPECIALIST_CLOSE_UNATTRIBUTED_8672")
            save()
            return
        }
        val pnlPct = settled.returnPct
        val pnlSol = settled.netSol
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(pos.mint, pos.symbol, "MOONSHOT", "MOONSHOT_CLOSE", pnlPct.toInt().coerceIn(-100, 100), "exit_${exitReason.name}_pnl_${pnlPct.fmt(2)}") } catch (_: Throwable) {}
        val isWin = pnlSol > 0.0
        val holdMinutesLong = (System.currentTimeMillis() - pos.entryTime) / 60_000L

        // V5.9.434 — journal every V3 Moonshot close so it shows in Journal
        // V5.9.436 — recorder also feeds outcome-attribution trackers.
                // V5.0.6567 — canonical terminal bridge owns the single SELL journal projection.
        
        // V5.9.318: Feed outcome into TradingCopilot for life-coach state.
        try { com.lifecyclebot.engine.TradingCopilot.recordTradeForAsset(pnlPct, pos.isPaperMode, assetClass = "MOONSHOT") } catch (_: Exception) {}
        // V5.9.1437 — ROUTE LANE CLOSES INTO BehaviorAI. V3 sub-traders
        // bypass Executor.recordTrade (V5.9.434), so the BehaviorAI fanout
        // at Executor:2465 NEVER fired for lane trades → Neural Personality
        // panel (Streak/Tilt/Discipline/Session Stats/FLUID LEARNING IMPACT)
        // sat dead at 0 across hundreds of trades. Feed it directly here.
        try { com.lifecyclebot.v3.scoring.BehaviorAI.recordTradeForAsset(pnlPct = pnlPct, reason = exitReason.name, mint = pos.mint, isPaperMode = pos.isPaperMode, assetClass = "MOONSHOT") } catch (_: Exception) {}

        // V5.9.852 — operator audit: non-meme close paths never published to
        // CanonicalOutcomeBus, so Layer Readiness showed every layer
        // DEGRADED_BAD_EV with rich/incomplete ≈ 50/50. The bus is THE channel
        // BehaviorLearning / AdaptiveLearning / MetaCognitionAI subscribe to;
        // bypassing it = invisible outcomes for AGI calibration. This emits a
        // lite-rich outcome (featuresIncomplete=true) tagged TradeSource.MOONSHOT.
        val exitTs = System.currentTimeMillis()
        // V5.0.6567 — canonical finalized bus is published by TerminalBridge/Executor only.

        // V5.9.401 — Sentience hook #4: cross-engine telegraph.
        try { com.lifecyclebot.engine.SentienceHooks.recordEngineOutcome("MEME", pnlSol, isWin) } catch (_: Exception) {}

        // V5.0.8527: The canonical Executor owns every settled treasury deposit.
        // This native close is an owner projection, not a second financial fill.
        // In particular, never call contributeFromMemeSell here: it can move
        // actual live SOL a second time. Only estimate the split for this lane's
        // private balance; the canonical receipt/ledger is authoritative.
        val treasuryShare: Double = if (pnlSol > 0.0 &&
            pnlSol >= (if (pos.isPaperMode)
                com.lifecyclebot.engine.TreasuryManager.MEME_SELL_MIN_PROFIT_SOL_PAPER
            else
                com.lifecyclebot.engine.TreasuryManager.MEME_SELL_MIN_PROFIT_SOL)
        ) {
            pnlSol * com.lifecyclebot.engine.TreasuryManager.currentSplitPct()
        } else 0.0


        // V5.9.404 — Symbolic learning: feed cluster outcome back to NarrativeAI
        // so the UI / future prompts can lean on which narratives actually pay.
        try {
            val match = MemeNarrativeAI.detect(symbol = pos.symbol, name = pos.symbol)
            if (match.cluster != MemeNarrativeAI.Cluster.UNKNOWN) {
                MemeNarrativeAI.recordOutcome(match.cluster, pnlPct, isWin)
            }
        } catch (_: Exception) {}
        
        // Update daily stats
        dailyPnlSolBps.addAndGet((pnlSol * 10000).toLong())
        if (isWin) dailyWins.incrementAndGet() else dailyLosses.incrementAndGet()
        
        // Check for milestone achievements
        when {
            pnlPct >= 99900 -> {  // 1000x
                lifetimeThousandX.incrementAndGet()
                lifetimeHundredX.incrementAndGet()
                lifetimeTenX.incrementAndGet()
                ErrorLogger.info(TAG, "🌌🌌🌌 1000X MOONSHOT!!! ${pos.symbol} +${pnlPct.toInt()}%")
            }
            pnlPct >= 9900 -> {   // 100x
                lifetimeHundredX.incrementAndGet()
                lifetimeTenX.incrementAndGet()
                dailyHundredXCount.incrementAndGet()
                ErrorLogger.info(TAG, "🪐🪐 100X ACHIEVED! ${pos.symbol} +${pnlPct.toInt()}%")
            }
            pnlPct >= 900 -> {    // 10x
                lifetimeTenX.incrementAndGet()
                dailyTenXCount.incrementAndGet()
                ErrorLogger.info(TAG, "🚀 10X WIN! ${pos.symbol} +${pnlPct.toInt()}%")
            }
        }
        
        // Update balance — V5.9.495z17: deduct treasuryShare so wallet only
        // gets the 70% portion (treasury already holds the 30%).
        val walletDelta = pnlSol - treasuryShare
        val balanceRef = if (pos.isPaperMode) paperBalanceBps else liveBalanceBps
        balanceRef.addAndGet((walletDelta * 10000).toLong())
            // The Executor's committed PaperAccountLedger already updates shared
            // paper cash. Mirroring the same native P&L into BotService here
            // re-credits a settled sell and corrupts position-sizing equity.
        
        // Update local learning progress
        updateLearning(pnlPct, isWin)

        // V5.0.4126 — MOONSHOT ADAPTIVE GATE: feed lane outcome so the
        // hybrid recency-weighted WR can fluidly pivot the entry floor.
        // V5.0.8083 — retired here: this local close is gross and fires for paper too. MoonshotSignalLearner6415 feeds
        // the gate from the canonical VERIFIED LIVE close, once per positionId.
        // V5.0.4160 — feed the shared ScratchStreakRegistry so the FLAT_EXIT
        // gate can detect the scratch-loop trap and extend its window.
        try { com.lifecyclebot.engine.ScratchStreakRegistry.recordOutcome("MOONSHOT", pnlPct, isPaper = isPaper) } catch (_: Throwable) {}
        // V5.0.4126 — also feed LayerBrain so any per-layer brain that stamped
        // this mint gets trained (Moonshot sub-trader bypasses Executor.recordTrade,
        // so its LayerBrain feedback would otherwise never fire).
        try { com.lifecyclebot.engine.LayerBrain.recordOutcomeAll(mint, pnlPct) } catch (_: Throwable) {}
        
        // V5.2 FIX: Moonshot trades NOW contribute to FluidLearningAI maturity!
        // This was MISSING before - Moonshot layer was isolated from central learning
        try {
            if (pos.isPaperMode) {
                FluidLearningAI.recordSubTraderTrade(isWin)
                try { com.lifecyclebot.engine.SmartSizer.recordTrade(isWin, isPaperMode = true) } catch (_: Exception) {}
                try { com.lifecyclebot.engine.FluidLearning.recordPaperSell(pos.symbol, pos.entrySol, pnlSol, exitReason.name, "MOONSHOT") } catch (_: Exception) {}
            } else {
                FluidLearningAI.recordSubTraderTrade(isWin)
            }
            ErrorLogger.debug(TAG, "📊 Recorded to FluidLearningAI: ${pos.symbol} ${if (isWin) "WIN" else "LOSS"}")
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "FluidLearningAI record failed: ${e.message}")
        }
        
        // V5.9.211: Sentience wiring — all 41 layers + personality memory update
        try {
            val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60_000.0
            // Executor delivers the position-bound education outcome for this same close.
            com.lifecyclebot.engine.PersonalityMemoryStore.recordTradeOutcome(
                pnlPct              = pnlPct,
                gaveBackFromPeakPct = (pos.peakPnlPct - pnlPct).coerceAtLeast(0.0),
                heldMinutes         = holdMins.toInt().coerceAtLeast(1),
            )
            if (isWin) {
                com.lifecyclebot.engine.SentientPersonality.onTradeWin(pos.symbol, pnlPct, "MOONSHOT", holdMins.toLong() * 60)
            } else if (pnlPct <= -1.0) {
                // V5.9.307: scratch trades (-1%..+1%) are NEUTRAL — don't reset win streak / inflate loss streak
                com.lifecyclebot.engine.SentientPersonality.onTradeLoss(pos.symbol, pnlPct, "MOONSHOT", exitReason.name)
            }

            // AdaptiveLearningEngine learns once from the canonical settled outcome and its frozen entry witness.

        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Sentience hook error: ${e.message}")
        }

        // V5.6.29c: Persist learning state after trade
        save()
        
        val emoji = when {
            pnlPct >= 900 -> "🌌"
            pnlPct >= 100 -> "🚀"
            pnlPct >= 50 -> "🌙"
            pnlPct > 0 -> "✨"
            else -> "💫"
        }
        
        ErrorLogger.info(TAG, "$emoji ${pos.spaceMode.emoji} MOONSHOT CLOSED [${if (pos.isPaperMode) "PAPER" else "LIVE"}]: " +
            "${pos.symbol} | P&L: ${if (pnlSol >= 0) "+" else ""}${pnlSol.fmt(4)} SOL " +
            "(${if (pnlPct >= 0) "+" else ""}${pnlPct.fmt(1)}%) | " +
            "reason=$exitReason | Win rate: ${getWinRatePct()}%")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // EXIT CHECKING - LET WINNERS RIDE!
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun checkExit(
        mint: String,
        currentPrice: Double,
        isPaper: Boolean = isPaperMode,
        heldLotA07: com.lifecyclebot.data.Position? = null,
    ): ExitSignal {
        val exitPositions7858 = if (isPaper) paperPositions else livePositions
        val pos = synchronized(exitPositions7858) { exitPositions7858[mint] } ?: return ExitSignal.HOLD
        if (heldLotA07 != null && !matchesHeldStopLotA07(pos, heldLotA07)) return ExitSignal.HOLD
        val pnlVerdict = com.lifecyclebot.engine.OpenPnlSanity.inspect(entryPrice = pos.entryPrice, currentPrice = currentPrice, context = "MoonshotTraderAI.checkExit/${pos.symbol}/${mint.take(8)}")
        if (!pnlVerdict.ok) return ExitSignal.HOLD
        // V5.9.392 — stash latest trusted price so the unified open-positions card
        // can render live P&L for moonshot bags not in status.tokens.
        pos.lastSeenPrice = currentPrice
        
        val pnlPct = pnlVerdict.pnlPct
        val holdMinutes = (System.currentTimeMillis() - pos.entryTime) / 60000

        // V5.9.696 — UNCONDITIONAL HARD FLOOR (first gate, no exceptions).
        // Flash rugs can move -94% before the 14s botloop fires the early-death check.
        // Guard: if we're past the absolute hard floor stop, always exit immediately.
        // This is the same principle as the global -15% rule (memory entry #24).
        // V5.9.808 — operator triage: wire LosingPatternMemory predictive
        // override. If THIS position's (tradingMode × scoreBand) bucket is
        // a danger zone (≥5 losses, ≥75% loss rate), tighten the floor to
        // -3 / -5 / -7. ADVISORY + TIGHTENING ONLY via minOf(...) — we
        // never widen the existing HARD_FLOOR. Read-only over the journal;
        // no impact on entry sizing or open scripting.
        val predictiveSlPct: Double? = if (!pos.entryScore.isFinite()) null else try {
            com.lifecyclebot.engine.ExitDoctrine8169.recommendedSlPct8169(  // V5.0.8169 — never inside the lane's 15% invalidation
                tradingMode = "MOONSHOT",
                v3Score = pos.entryScore.toInt(),
            )
        } catch (_: Throwable) { null }
        val effectiveHardFloor: Double = if (predictiveSlPct != null) {
            // recommendedSlPct returns NEGATIVE (-3.0 / -5.0 / -7.0);
            // HARD_FLOOR_STOP is also NEGATIVE (-15.0). Take the LESS-NEGATIVE
            // (tighter) of the two so we only ever shorten the leash.
            maxOf(HARD_FLOOR_STOP, predictiveSlPct)
        } else {
            HARD_FLOOR_STOP
        }
        if (pnlPct <= effectiveHardFloor) {
            val predictiveTag = if (predictiveSlPct != null && effectiveHardFloor > HARD_FLOOR_STOP)
                " 🧠 predictive=${predictiveSlPct.toInt()}%" else ""
            ErrorLogger.warn(TAG, "🚀🛑 HARD_FLOOR: ${pos.symbol} | ${pnlPct.fmt(1)}% ≤ ${"%.0f".format(effectiveHardFloor)}%$predictiveTag — unconditional exit")
            return ExitSignal.STOP_LOSS
        }

        // Golden-pattern evidence can exempt discretionary late flat exits, never hard risk.
        val gooseExitVerdict = try {
            com.lifecyclebot.engine.PatternGoldenGoose.edge("", pos.symbol).verdict
        } catch (_: Throwable) { com.lifecyclebot.engine.TokenWinMemory.Verdict.NEUTRAL }
        val goldenExitProtected = gooseExitVerdict == com.lifecyclebot.engine.TokenWinMemory.Verdict.GOLD
        // Update peak P&L
        if (pnlPct > pos.peakPnlPct) {
            pos.peakPnlPct = pnlPct
        }

        // V5.9.438 — HARD PEAK-DRAWDOWN LOCK (unconditional backstop).
        // Runs before every other gate. Catches catastrophic cases where
        // the fluid profit floor was somehow bypassed. User reported Kenny
        // peaked +326%, floor +314%, stayed open all the way to +108%.
        // V5.0.7335 — 7277 gave runner lanes a +50% arming bar for give-back
        // locks on the tick path only. This lane's own checkExit still armed
        // the peak-drawdown lock at +20%, the MFE floor at +35% and the fluid
        // floor at +5%, so a +20% peak closed at +12% and winners banked a
        // few points each against -60%..-99% rug losses. Under the runner bar
        // those three give-back locks wait; the -15% floor and rug exits don't.
        val runnerGiveBackDeferred7335 = try {
            com.lifecyclebot.engine.RunnerExitProfile7277.deferGiveBackLock("MOONSHOT", pos.peakPnlPct) &&
                !com.lifecyclebot.engine.ExitStyle9175.slides9175(mint)   // V5.0.9175
        } catch (_: Throwable) { false }
        if (!runnerGiveBackDeferred7335 &&
            (if (com.lifecyclebot.engine.ExitStyle9175.slides9175(mint)) com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(pos.peakPnlPct, pnlPct, "")   // V5.0.9175
                else com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(pos.peakPnlPct, pnlPct, "MOONSHOT"))) {
            ErrorLogger.warn(TAG, "🚀🔒🛑 PEAK-DRAWDOWN LOCK: ${pos.symbol} | " +
                "peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}% " +
                "(gave back ≥${(com.lifecyclebot.engine.PeakDrawdownLock.DRAWDOWN_TRIGGER_FRAC * 100).toInt()}% of peak)")
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.1433 — ABSOLUTE MFE PROFIT-FLOOR BACKSTOP (runner protection).
        // Once this position has banked a real MFE, never let it round-trip below
        // the ratcheted positive floor (e.g. MFE>=+75% can never realize red).
        // Tightening-only; the -15% hard floor and give-back lock remain.
        if (!runnerGiveBackDeferred7335 &&
            com.lifecyclebot.engine.PeakDrawdownLock.shouldFloorLock(pos.peakPnlPct, pnlPct)) {
            ErrorLogger.warn(TAG, "🚀🔒 MFE_PROFIT_FLOOR: ${pos.symbol} | " +
                "peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}% " +
                "(floor +${com.lifecyclebot.engine.PeakDrawdownLock.mfeProfitFloorPct(pos.peakPnlPct)?.toInt() ?: 0}% — locking banked gain)")
            return ExitSignal.TRAILING_STOP
        }

        // Update high water mark and trailing stop
        if (currentPrice > pos.highWaterMark) {
            pos.highWaterMark = currentPrice

            // V5.9.169 — continuous fluid trail (smooth log curve).
            // V5.9.1326 — RUNNER-CAPTURE FIX. The old 2.5% floor on EVERY space mode
            // crushed runners: the inverted fluid curve already floored at 2.5%, then this
            // re-asserted 2.5% — so a JUPITER mega-play trailed at 2.5% and got wicked out
            // (4% MFE capture). Use the per-mode TRAILING_STOP_* constants (already defined,
            // previously dead) as the FLOOR so bigger plays keep a wider leash, and let the
            // (now corrected) fluidTrailPct widen further on extreme gains.
            val modeTrailFloor = when (pos.spaceMode) {
                SpaceMode.ORBITAL -> TRAILING_STOP_ORBITAL   // 15%
                SpaceMode.LUNAR   -> TRAILING_STOP_LUNAR     // 12%
                SpaceMode.MARS    -> TRAILING_STOP_MARS      // 10%
                SpaceMode.JUPITER -> TRAILING_STOP_JUPITER   // 8%
            }
            val dynamicTrailPct = maxOf(FluidLearningAI.fluidTrailPct(pnlPct), modeTrailFloor)
            pos.trailingStop = currentPrice * (1 - dynamicTrailPct / 100)
        }
        // Rebuild from the owned runner rule on every read, including restored legacy trails.
        val runnerLevel8527 = com.lifecyclebot.engine.RunnerTrail8419.exitLevelPct8419(pos.peakPnlPct, Double.NaN)
        if (runnerLevel8527.isFinite()) pos.trailingStop = pos.entryPrice * (1.0 + runnerLevel8527 / 100.0)
        
        // Check for space mode upgrade
        val newMode = if (pos.marketCapUsd.isFinite() && pos.marketCapUsd > 0.0)
            detectSpaceMode(pos.marketCapUsd * (1 + pnlPct / 100)) else pos.spaceMode
        if (newMode.ordinal > pos.spaceMode.ordinal) {
            ErrorLogger.info(TAG, "🚀⬆️ MODE UPGRADE: ${pos.symbol} | " +
                "${pos.spaceMode.emoji} → ${newMode.emoji} | +${pnlPct.toInt()}%")
            pos.spaceMode = newMode
            // V5.9.1379 — apply lane exit tuner multipliers on mode upgrade too,
            // with the -15% hard floor preserved on the stop.
            pos.takeProfitPct = newMode.baseTP * com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult("MOONSHOT")
            pos.stopLossPct = maxOf(newMode.baseSL * com.lifecyclebot.engine.learning.LaneExitTuner.getSlMult("MOONSHOT"), HARD_FLOOR_STOP)
        }
        
        // ─── EXIT CONDITIONS ───
        
        // 1. RUG DETECTED - massive sudden drop
        if (holdMinutes < 15 && pnlPct < -40) {
            ErrorLogger.warn(TAG, "⚠️ RUG DETECTED: ${pos.symbol} | ${pnlPct.toInt()}% in ${holdMinutes}min")
            return ExitSignal.RUG_DETECTED
        }

        // V5.9.404 — RELAXED early-dead exit. V5.9.235 cut everything at
        // 20min/-6%, but legit moonshots routinely dip 6–10% before
        // launching. Window halved to 12min and threshold widened to -10%
        // so genuine pre-launch noise survives.
        // V5.0.7795 — no second -10% launch stop. Build #1941 history explicitly
        // records winners wicking beyond -10% before expansion. The hard floor,
        // rug detector and integrity/catastrophe exits already bound downside.
        if (holdMinutes <= 12 && pnlPct <= HARD_FLOOR_STOP) {
            ErrorLogger.warn(TAG, "💀 MOON HARD-FLOOR EXIT: ${pos.symbol} | ${pnlPct.fmt(1)}% at ${holdMinutes}min")
            return ExitSignal.STOP_LOSS
        }

        // 2. STOP LOSS HIT
        // V5.9.1242 — EARLY-HOLD BREATHING. Tuning Console (5.0.3208) showed
        // MOONSHOT stops out 13:2 vs take-profit while MOONSHOT[40-49] entries
        // mean +464% and a single TP banked +2012%. Root cause: FluidLearning
        // routinely hands back a TIGHT stop (clampedSl ≈ -4..-6%), so this gate
        // cut genuine pre-launch dips before they fired — exactly the dips the
        // early-death gate above already tolerates to -10%/12min. During that
        // same early window, do NOT let a fluid stop tighter than the
        // early-death threshold pre-empt the breather; the early-death gate
        // (≤12min & <-10%) and the UNCONDITIONAL hard floor (checked first,
        // above) remain the active risk backstops. After 12min, normal fluid
        // stop resumes unchanged. This only ever WIDENS the leash within the
        // already-permitted early window — the -15% hard floor is untouched.
        // V5.0.9137 — inside the first 12 minutes no mode stop fires; the hard floor above bounds the dip.
        if (modeStopActive9137(holdMinutes) && pnlPct <= pos.stopLossPct) {
            ErrorLogger.info(TAG, "🛑 SL HIT: ${pos.symbol} | ${pnlPct.fmt(1)}%")
            return ExitSignal.STOP_LOSS
        }
        
        // 3. LADDERED PARTIAL TAKES (V5.9.163)
        // User: "not locking profit or partial selling on the way up
        // anymore". The old firstTakeDone flag fired ONE partial and
        // never again — a +3499% moonshot never took a single profit
        // past the initial ~75%. Now we walk a ladder and each rung
        // fires one partial sell (executor handles the actual sell sizing).
        val rungs = PARTIAL_TAKE_LADDER
        if (pos.partialRungsTaken < rungs.size && pnlPct >= rungs[pos.partialRungsTaken]) {
            val hitRung = rungs[pos.partialRungsTaken]
            val proposedRung = pos.partialRungsTaken + 1
            ErrorLogger.info(TAG, "💰 LADDER PARTIAL #$proposedRung: ${pos.symbol} | " +
                "hit +${hitRung.toInt()}% (now +${pnlPct.fmt(1)}%) — locking a slice, rest rides")
            return ExitSignal.PARTIAL_TAKE
        }

        // V5.9.169 — continuous fluid profit floor (shared engine).
        val _holdSec = (System.currentTimeMillis() - pos.entryTime) / 1000.0  // V5.9.835
        val profitFloor = com.lifecyclebot.engine.ExitStyle9175.floor9175(mint, FluidLearningAI.fluidProfitFloor(pos.peakPnlPct, holdSeconds = _holdSec, lane = "MOONSHOT"), pos.peakPnlPct, _holdSec, "MOONSHOT")   // V5.0.9175
        if (!runnerGiveBackDeferred7335 && pnlPct < profitFloor) {
            ErrorLogger.info(TAG, "🔒 FLOOR LOCK: ${pos.symbol} | peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}% < floor +${profitFloor.toInt()}%")
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.437 — LIVE HOLD-BUCKET GATE. Cut flat stale Moonshot bags
        // whose hold-duration bucket has proven net-losing expectancy.
        // V5.0.4129 — Gold-pattern tokens exempt (let proven-winner signatures ride).
        // V5.0.4160 — scratch-trap suppression now lives inside OutcomeGates
        // itself (centralised across all lanes), so per-caller check removed.
        if (holdMinutes >= 180L &&
            !goldenExitProtected && com.lifecyclebot.engine.OutcomeGates.earlyExitByHoldBucket(
                layer = "MOONSHOT", holdMinutes = holdMinutes, pnlPct = pnlPct, isPaper = isPaper)) {
            // V5.0.7695 — a LIVE position that is still fresh (or ever showed
            // upside) is not flat-exited by a learned hold bucket. 5.0.7693:
            // Janes MOONSHOT closed FALLBACK_MOONSHOT_FLAT_EXIT at 226s / -3.9%.
            // The bucket bleeds BECAUSE every position in it was cut at 3-4 min;
            // reading that back as a reason to cut at 3-4 min is the loop.
            if (!liveFlatExitSuppressed7695(pos, holdMinutes, pnlPct, "HOLD_BUCKET")) {
                ErrorLogger.info(TAG, "🧠⏱️ HOLD-BUCKET EARLY EXIT: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min — bucket history bleeds")
                return ExitSignal.FLAT_EXIT
            }
        }
        
        // 4. TRAILING STOP - locks in gains while letting it run
        if (!runnerGiveBackDeferred7335 && pnlPct > 30.0 && currentPrice <= pos.trailingStop) {
            ErrorLogger.info(TAG, "🎯 TRAIL EXIT: ${pos.symbol} | +${pnlPct.fmt(1)}% | Peak was +${pos.peakPnlPct.toInt()}%")
            return ExitSignal.TRAILING_STOP
        }
        
        // V5.0.7795 — MOONSHOT HAS NO MICRO-WINNER FLAT EXIT.
        // The post-#1941 half-hold rule was closing ORBITAL positions around
        // +0..+5% after ~22 minutes, mechanically manufacturing the "4% winner"
        // profile. A tail lane must not call +4% success and leave. Structural,
        // hard-safety, partial-profit, trailing and dead-position exits remain.

        // 6. TIMEOUT - only if not significantly profitable
        // V5.9.437 — extend for winners when TIMEOUT historically bleeds this lane.
        val timeoutExt = com.lifecyclebot.engine.OutcomeGates.timeExitExtensionMult(
            layer = "MOONSHOT", exitReason = "TIMEOUT", pnlPct = pnlPct, isPaper = isPaper)
        // V5.0.7795 — runner incubation floor. The same file documents that the
        // #1941-era 500%+ winners often spent 2-3h flat before expansion, so a
        // 45-minute ORBITAL timeout is logically incompatible with the strategy.
        // Never non-safety-timeout a Moonshot before 180 minutes; Jupiter keeps
        // its longer native horizon. Positive developing positions are not timed out.
        val timeoutMins = maxOf(180L, (pos.spaceMode.maxHold * timeoutExt).toLong())
        if (holdMinutes >= timeoutMins && pnlPct < 5.0 && pnlPct > HARD_FLOOR_STOP) {
            ErrorLogger.info(TAG, "⏰ MOONSHOT_DEAD_TIMEOUT_7795: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min")
            return ExitSignal.TIMEOUT
        }
        
        // V5.9.401 — Sentience hook #2: LLM exit override (cached, fail-open).
        if (holdMinutes >= timeoutMins && com.lifecyclebot.engine.SentienceHooks.shouldExit(
                symbol = pos.symbol,
                pnlPct = pnlPct,
                holdMinutes = holdMinutes,
                peakPct = pos.peakPnlPct
            ) && !liveFlatExitSuppressed7695(pos, holdMinutes, pnlPct, "LLM_OVERRIDE")) {
            ErrorLogger.info(TAG, "🤖 LLM EXIT OVERRIDE: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min")
            return ExitSignal.FLAT_EXIT
        }

        // V5.9.402 — Lab Promoted Feed: proven LLM strategies can force-exit memes.
        try {
            if (holdMinutes >= timeoutMins && com.lifecyclebot.engine.lab.LabPromotedFeed.shouldExitByPromotedRule(
                    asset = com.lifecyclebot.engine.lab.LabAssetClass.MEME,
                    pnlPct = pnlPct,
                    holdMinutes = holdMinutes,
                    live = !pos.isPaperMode,
                ) && !liveFlatExitSuppressed7695(pos, holdMinutes, pnlPct, "LAB_PROMOTED_RULE")) {
                ErrorLogger.info(TAG, "🧪 LAB EXIT: ${pos.symbol} matched a promoted strategy's TP/SL/timeout (${pnlPct.fmt(1)}%/${holdMinutes}min)")
                return ExitSignal.FLAT_EXIT
            }
        } catch (_: Throwable) {}

        // Otherwise, HOLD - let it ride!
        return ExitSignal.HOLD
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LEARNING
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateLearning(pnlPct: Double, isWin: Boolean) {
        val increment = when {
            pnlPct >= 900 -> 0.05    // 10x = BIG learning boost
            pnlPct >= 200 -> 0.03    // 3x+ = good learning
            pnlPct >= 100 -> 0.02    // 2x+ = moderate learning
            isWin -> 0.01
            pnlPct < -30 -> 0.02     // Big loss = learning opportunity
            else -> 0.005
        }
        learningProgress = min(1.0, learningProgress + increment)
    }
    
    fun getLearningProgress(): Double = learningProgress
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getWinRatePct(): Int {
        val total = dailyWins.get() + dailyLosses.get()
        return if (total > 0) ((dailyWins.get().toDouble() / total) * 100).toInt() else 0
    }
    
    fun getDailyPnlSol(): Double = dailyPnlSolBps.get() / 10000.0
    fun getDailyWins(): Int = dailyWins.get()
    fun getDailyLosses(): Int = dailyLosses.get()
    fun getDailyTenX(): Int = dailyTenXCount.get()
    fun getDailyHundredX(): Int = dailyHundredXCount.get()
    fun getLifetimeTenX(): Int = lifetimeTenX.get()
    fun getLifetimeHundredX(): Int = lifetimeHundredX.get()
    fun getLifetimeThousandX(): Int = lifetimeThousandX.get()
    
    fun getBalance(isPaper: Boolean): Double {
        return (if (isPaper) paperBalanceBps.get() else liveBalanceBps.get()) / 10000.0
    }
    
    fun getPositionCount(): Int = activePositions.size
    
    fun getCurrentTakeProfit(): Double = SpaceMode.LUNAR.baseTP
    fun getCurrentStopLoss(): Double = SpaceMode.LUNAR.baseSL
    
    /**
     * V5.2: Force clear all positions on bot stop
     * Ensures UI doesn't show stale positions after shutdown
     */
    fun clearAllPositions() {
        synchronized(activePositions) {
            activePositions.clear()
        }
        synchronized(paperPositions) {
            paperPositions.clear()
        }
        synchronized(livePositions) {
            livePositions.clear()
        }
        ErrorLogger.info(TAG, "🚀 MOONSHOT: Cleared all positions")
    }
    
    fun getSpaceModeStats(): Map<SpaceMode, Int> {
        return activePositions.values.groupingBy { it.spaceMode }.eachCount()
    }
    
    /**
     * V5.7: Record learning from perps trades for cross-layer intelligence
     */
    fun recordLearning(isWin: Boolean, pnlPct: Double) {
        // V5.9.208: isWin now passed as pnlPct >= 1.0 from closePosition
        if (isWin) {
            dailyWins.incrementAndGet()
            if (pnlPct >= 100) dailyHundredXCount.incrementAndGet()
            if (pnlPct >= 1000) lifetimeThousandX.incrementAndGet()
        } else {
            dailyLosses.incrementAndGet()
        }
        dailyPnlSolBps.addAndGet((pnlPct * 100).toLong())
        save()
    }
    
    // Helper extension
    private fun Double.fmt(decimals: Int) = String.format("%.${decimals}f", this)
}
