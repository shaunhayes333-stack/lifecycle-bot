package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.AutoCompoundEngine
import com.lifecyclebot.engine.ShitCoinDecisionMatrixReport
import com.lifecyclebot.engine.ErrorLogger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.max

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * SHITCOIN TRADER AI - "DEGEN MODE" v1.0
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * A specialized trading layer for the lowest-cap memecoin market:
 * - Pump.fun launches
 * - Raydium new pools
 * - Moonshot/Bonk-style micro caps
 * - Tokens with <$50K market cap
 * 
 * This layer is ISOLATED from the main V3 engine to protect the portfolio
 * from the high-risk/high-reward nature of shitcoins while still capturing
 * potential 100x+ opportunities.
 * 
 * KEY DIFFERENCES FROM OTHER LAYERS:
 * ─────────────────────────────────────────────────────────────────────────────
 * 1. Market Cap: MAXIMUM $50K (opposite of Blue Chip's $250k minimum)
 * 2. Execution Speed: ULTRA-FAST (avoid MEV/rugs)
 * 3. Risk Management: TIGHT stops, QUICK exits
 * 4. Evaluation Focus: Dev history, bundle detection, social signals, rug indicators
 * 5. Position Sizing: SMALL (never risk more than we can lose)
 * 
 * SPECIALIZED EVALUATION CRITERIA:
 * ─────────────────────────────────────────────────────────────────────────────
 * - Dev wallet history (has dev rugged before?)
 * - Bundle/holder concentration (80%+ dev hold = danger)
 * - Social signals (Twitter/X, Telegram, website quality)
 * - Graduation threshold (pump.fun → raydium migration)
 * - DEX boost/trending status
 * - Copy/scam detection (is this a copycat token?)
 * - Launch platform icon (pump.fun, raydium, moonshot)
 * 
 * GOALS:
 * - Catch pre-graduation pumps on pump.fun
 * - Quick scalps on fresh launches (+20-100%)
 * - Identify bundled coins that super pump (80% dev hold → millions in 3 candles)
 * - Ultra-fast execution to avoid getting rugged/MEV'd
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object ShitCoinTraderAI {
    // Apply the live risk limit in both books so paper measures the same hold policy.
    // V5.0.9155 — owner, 1 Dec ("do all of it": one loss authority, not doors inside the lane's own stop). 8555 measured that
    //    30 s / -3.5 % sits inside the 2.5-5 % round trip + noise (FieldManual8392: a stop never inside the round trip) and gave
    //    paper 90 s / -8 % "until proven", but the code returned 30 s / -3.5 % for both books. Live 1 Dec SHITCOIN cuts at
    //    -8.9..-15.7 % then printed +25..+214 % within the hour (8JDn5TSG -13.7 %, never lower, then +214 %). Both books: 90 s / -8 %.
    fun neverGreenCut8555(): Pair<Long, Double> = 90L to -8.0

    /**
     * V5.0.9893 (R912) — superseded momentumScore8555(momentum), which docked every move over +20 % by 10 from other coins'
     * closes (SHITCOIN BREAKOUT -15.9 %, 8555). This coin's own trades decide it: a run its buyers are still taking
     * ([control] BUYERS) is not docked; a run being sold into, or one whose tape is unread or absent, keeps the dock.
     * Unread momentum (NaN) scores nothing. 6n4ev4 was read at +233 % with 28.0 SOL bought against 13.9 SOL sold in its
     * last minute, docked 10 here and 30 more as overheated, scored 6 against a bar of 15, and ran x187.
     */
    fun momentumScore9893(momentum: Double, control: com.lifecyclebot.engine.truth.OwnTape9893.Control9893?): Int = when {
        !momentum.isFinite() -> 0
        momentum > 20.0 -> if (control == com.lifecyclebot.engine.truth.OwnTape9893.Control9893.BUYERS) 0 else -10
        momentum >= 8.0 -> 0
        momentum >= 2.0 -> 5
        momentum >= -6.0 -> 3
        else -> -15
    }

    /**
     * V5.0.9893 (R912) — Pure: buy-share points rise with the coin's own buy share. Superseded the V5.9.1426 curve that
     * docked 78 %+ (-3) and 85 %+ (-8) as a "blow-off top" from a pooled score-band backtest: whether a high is being sold
     * into is the coin's own control read (the overheat check below), not a share band. Unread (NaN) scores nothing.
     */
    fun buyShareScore9893(buyPressurePct: Double): Int = when {
        !buyPressurePct.isFinite() -> 0
        buyPressurePct >= 60 -> 18
        buyPressurePct >= 55 -> 16
        buyPressurePct >= 50 -> 11
        buyPressurePct >= 45 -> 6
        else -> 0
    }

    /** Pure (R910): the points the score could still gain from inputs not read yet (each at its best). */
    internal fun unreadScorePotential9893(bpRead: Boolean, momentumRead: Boolean, controlUnreadOnRun: Boolean): Int =
        (if (bpRead) 0 else 18) + (if (momentumRead) 0 else 5) + (if (controlUnreadOnRun) 10 else 0)

    /** Pure (R910): the confidence it could still gain from inputs not read yet. */
    internal fun unreadConfidencePotential9893(bpRead: Boolean, momentumRead: Boolean): Int =
        (if (bpRead) 0 else 20) + (if (momentumRead) 0 else 20)

    private const val TAG = "ShitCoinAI"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION - Tailored for micro-cap memecoins
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Market cap filter - V5.2.12: Extended to $100K to flow into Quality layer
    // ShitCoin: $500 - $500K (pre-graduation memes and early plays — the lane is *designed* for the firehose)
    // Quality picks up above this band
    const val MAX_MARKET_CAP_USD = 500_000.0   // V5.9.343: walk-back to V5.9.325
    const val MIN_MARKET_CAP_USD = 500.0     // V5.9.615: $500 floor — pre-graduation pump.fun tokens are the ShitCoin lane's designed prey
    
    // Liquidity requirements — V5.5: Hard $5K minimum across all phases
    internal const val MIN_LIQUIDITY_USD_BOOTSTRAP = 300.0     // V5.9.615: pump.fun bonding curves at $500 mcap have ~$425 estimated liq; this lets fresh memes through
    private const val MIN_LIQUIDITY_USD_MATURE = 300.0        // V5.0.8605: 2k→300 (= bootstrap) — SHITCOIN's own decisions under $2k liq netted -1.3 % / 2.8 % runners vs -3.2 % / 1.0 %
    
    // Position sizing - V5.6: DYNAMIC scaling based on wallet balance
    private const val BASE_POSITION_SOL = 0.05        // Very small base (0.05 SOL ~ $7.50)
    private const val MAX_POSITION_SOL = 0.30         // V5.6: Raised from 0.20 - bigger wallet = bigger positions
    private const val MAX_CONCURRENT_POSITIONS = 100  // V5.9.613: no hidden shitcoin lane choke
    private const val WALLET_SCALE_FACTOR = 0.02      // V5.6: 2% of wallet per shitcoin position
    
    // V5.0.6822: daily loss cap restored. ShitCoin is the highest-frequency lane
    // with no hold-time minimum, so without a cap a bad streak can burn the wallet
    // faster than any other lane. All other lanes (BlueChip, CashGen, DipHunter,
    // ProjectSniper) enforce DAILY_MAX_LOSS_SOL — ShitCoin must too.
    private const val DAILY_MAX_LOSS_SOL = 0.5       // 0.5 SOL daily loss ceiling
    
    // Take profit / Stop loss - FLUID (adapts as bot learns)
    // Bootstrap: Tighter exits (quick wins, tight stops)
    // Mature: Wider targets (let winners run, learned patterns)
    // V5.9: Achievable TPs scaled to meme token reality.
    // Bootstrap TP=8% → at 25% progress lerp gives ~10% TP vs -5% SL.
    // That's achievable on momentum entries (break-even ~39% win rate, target 45%).
    // Mature TP=20%: known-good patterns run further. Expert (via FluidLearning 1.0) = 20%.
    private const val TAKE_PROFIT_BOOTSTRAP = 25.0    // 8485: trade-1 target (was 12)
    private const val TAKE_PROFIT_MATURE = 40.0       // 8485: was 20
    private const val STOP_LOSS_BOOTSTRAP = -10.0     // 8485: was -8; fresh launches swing 15-30 %, the target is now 25 %
    // V5.0.9336 — this desk's own trade-1 contract, read by FieldManual7715.mandateFor (was one shared mandate per lane family)
    internal const val DESK_TARGET_PCT_9336 = TAKE_PROFIT_BOOTSTRAP
    internal const val DESK_STOP_PCT_9336 = -STOP_LOSS_BOOTSTRAP
    private const val STOP_LOSS_MATURE = -10.0        // 8485: was -6 (tightened with maturity, a third of a 20 % target)
    private const val TRAILING_STOP_PCT = 8.0         // Tighter trailing for volatile moves
    // V5.2: REMOVED max hold time - ShitCoins can moon anytime, let them run!
    private const val FLAT_EXIT_MINUTES = 8           // V5.9.197: 6→8 mins — allow runs more time to develop
    
    // Compounding - Conservative for shitcoins
    private const val COMPOUNDING_ENABLED = true
    private const val COMPOUNDING_RATIO = 0.2         // Only 20% of profits compound (protect gains)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SHITCOIN-SPECIFIC THRESHOLDS
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Bundle/holder detection - Critical for rug protection
    private const val MAX_DEV_HOLD_PCT = 40.0         // >40% dev hold = likely rug
    private const val BUNDLE_DANGER_PCT = 80.0        // 80%+ in few wallets = bundled (but can moon!)
    
    // Social/legitimacy signals
    private const val MIN_SOCIAL_SCORE = 20           // Minimum social presence (0-100)
    
    // Age requirements - Fresh tokens only
    private const val MAX_TOKEN_AGE_HOURS = 12.0      // V5.9.343: walk-back to V5.9.325
    // V5.9.160: tokenAgeMinutes in BotService is counted from addedToWatchlistAt,
    // i.e. the moment the bot FIRST DISCOVERED the token, not the token's real
    // on-chain creation time. That means once the bot has been running 6h+,
    // every single token discovered in the first hour is silently TOO_OLD'd —
    // a massive hidden volume throttle that grows worse the longer you run.
    // Bootstrap: lift the ceiling to 3 days so the learner gets full flow.
    internal const val MAX_TOKEN_AGE_HOURS_BOOTSTRAP = 72.0
    private fun effectiveMaxTokenAgeHours(): Double = try {
        if (FluidLearningAI.getLearningProgress() < 0.70) MAX_TOKEN_AGE_HOURS_BOOTSTRAP  // V5.9.325: 0.40→0.70
        else MAX_TOKEN_AGE_HOURS
    } catch (_: Exception) { MAX_TOKEN_AGE_HOURS }
    private const val OPTIMAL_AGE_MINUTES = 30.0      // Sweet spot: 30 mins - 2 hours
    
    // Graduation detection (pump.fun specific)
    private const val GRADUATION_MCAP_THRESHOLD = 30_000.0  // Pump.fun graduation at ~$30K
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Mode tracking
    @Volatile var isPaperMode: Boolean = true
    
    // Daily P&L tracking (in basis points for precision)
    private val dailyPnlSolBps = AtomicLong(0)
    private val dailyWins = AtomicInteger(0)
    private val dailyLosses = AtomicInteger(0)
    private val dailyTradeCount = AtomicInteger(0)
    
    // Separate balances for paper and live
    private val paperBalanceBps = AtomicLong(100)     // Paper shitcoin balance (1 SOL start)
    private val liveBalanceBps = AtomicLong(0)        // Live shitcoin balance
    
    // Active positions
    private val livePositions = ConcurrentHashMap<String, ShitCoinPosition>()
    private val paperPositions = ConcurrentHashMap<String, ShitCoinPosition>()
    
    // Dev wallet tracking (learn from rugs)
    private val ruggedDevs = ConcurrentHashMap<String, RugRecord>()
    private val trustedDevs = ConcurrentHashMap<String, Int>()  // dev -> successful launches
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE - V5.6.29c
    // ═══════════════════════════════════════════════════════════════════════════
    
    private var prefs: android.content.SharedPreferences? = null
    private var lastSaveTime = 0L
    private const val SAVE_THROTTLE_MS = 10_000L
    
    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("shitcoin_trader_ai", android.content.Context.MODE_PRIVATE)
        restore()
        ErrorLogger.info(TAG, "💩 ShitCoinTraderAI persistence initialized")
    }
    
    private fun restore() {
        val p = prefs ?: return
        paperBalanceBps.set(p.getLong("paperBalanceBps", 100))
        liveBalanceBps.set(p.getLong("liveBalanceBps", 0))
        
        val savedDay = p.getLong("savedDay", 0)
        val currentDay = System.currentTimeMillis() / (24 * 60 * 60 * 1000)
        if (savedDay == currentDay) {
            dailyPnlSolBps.set(p.getLong("dailyPnlSolBps", 0))
            dailyWins.set(p.getInt("dailyWins", 0))
            dailyLosses.set(p.getInt("dailyLosses", 0))
            dailyTradeCount.set(p.getInt("dailyTradeCount", 0))
        }
        ErrorLogger.info(TAG, "💩 RESTORED: paperBal=${paperBalanceBps.get()/100.0} | wins=${dailyWins.get()} losses=${dailyLosses.get()}")
    }
    
    fun save(force: Boolean = false) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveTime < SAVE_THROTTLE_MS) return
        lastSaveTime = now
        
        p.edit().apply {
            putLong("paperBalanceBps", paperBalanceBps.get())
            putLong("liveBalanceBps", liveBalanceBps.get())
            putLong("savedDay", now / (24 * 60 * 60 * 1000))
            putLong("dailyPnlSolBps", dailyPnlSolBps.get())
            putInt("dailyWins", dailyWins.get())
            putInt("dailyLosses", dailyLosses.get())
            putInt("dailyTradeCount", dailyTradeCount.get())
            apply()
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class ShitCoinPosition(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entrySol: Double,
        val entryTime: Long,
        val marketCapUsd: Double,
        val liquidityUsd: Double,
        val isPaper: Boolean,
        val takeProfitPct: Double,
        val stopLossPct: Double,
        val launchPlatform: LaunchPlatform,
        val devWallet: String? = null,
        val bundlePct: Double = 0.0,
        val socialScore: Int = 0,
        var highWaterMark: Double = entryPrice,
        var trailingStop: Double = entryPrice * (1 - abs(stopLossPct) / 100),
        var firstTakeDone: Boolean = false,  // V4.1.3: Track if first partial take was done
        var partialRungsTaken: Int = 0,      // V5.9.163: laddered partial-take index
        var peakPnlPct: Double = 0.0,        // V5.9.163: track peak for floor-lock
        // V5.9.435 — entry score preserved on the position so closePosition()
        // can attribute the realised pnlPct back to the bucket that produced it.
        val entryScore: Int = 0,
        // V5.9.392 — latest price seen by checkExit(); lets the unified
        // open-positions card render live P&L for shitcoin bags that live
        // only in paperPositions (no status.tokens entry).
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
        val entryMomentum: Double? = null,
        val entryGraduationProgress: Double? = null,
        val entryContext9320: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context? = null,
    )
    
    data class ShitCoinSignal(
        val shouldEnter: Boolean,
        val positionSizeSol: Double,
        val takeProfitPct: Double,
        val stopLossPct: Double,
        val confidence: Int,
        val reason: String,
        val mode: ShitCoinMode,
        val isPaperMode: Boolean,
        val launchPlatform: LaunchPlatform,
        val riskLevel: RiskLevel,
        val socialScore: Int = 0,
        val bundleWarning: Boolean = false,
        val graduationImminent: Boolean = false,
        // V5.9.435 — entry score so caller can stash it on the Position
        // for outcome-attribution by ScoreExpectancyTracker on close.
        val entryScore: Int = 0,
        val sizingReceipt9320: com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Receipt? = null,
    ) {
        fun resized9320(sizeSol: Double): ShitCoinSignal = copy(positionSizeSol = sizeSol,
            sizingReceipt9320 = sizingReceipt9320?.resized(positionSizeSol, sizeSol))
    }
    
    data class RugRecord(
        val devWallet: String,
        val mint: String,
        val symbol: String,
        val rugTime: Long,
        val lossPercent: Double,
    )
    
    enum class LaunchPlatform(val emoji: String, val displayName: String) {
        PUMP_FUN("🎰", "Pump.fun"),
        RAYDIUM("🌊", "Raydium"),
        MOONSHOT("🌙", "Moonshot"),
        BONK_BOT("🐕", "BonkBot"),
        UNKNOWN("❓", "Unknown"),
    }
    
    enum class ShitCoinMode {
        HUNTING,      // Actively scanning for plays
        POSITIONED,   // Have positions, managing them
        CAUTIOUS,     // Near daily loss limit
        PAUSED,       // Hit daily loss limit
        GRADUATION,   // Watching for pump.fun graduations
    }
    
    enum class RiskLevel(val emoji: String, val maxPosition: Double) {
        LOW("🟢", 0.15),      // Good signals, reasonable risk
        MEDIUM("🟡", 0.10),   // Mixed signals
        HIGH("🟠", 0.07),     // Risky but potential
        EXTREME("🔴", 0.05),  // Very risky (bundle detected, etc.)
        MOON_OR_ZERO("🚀", 0.05), // Bundle pump - either 100x or 0
    }
    
    enum class ExitSignal {
        TAKE_PROFIT,
        PARTIAL_TAKE,    // V4.1.3: Take 25%, let rest ride
        STOP_LOSS,
        TRAILING_STOP,
        TIME_EXIT,
        RUG_DETECTED,
        DEV_SELL,
        HOLD,
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // INITIALIZATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    // V4.0 CRITICAL: Flag to prevent re-initialization during runtime
    @Volatile
    private var initialized = false
    
    fun init(paperMode: Boolean, startingBalanceSol: Double = 1.0) {
        // V4.0 CRITICAL: Guard against re-initialization
        if (initialized) {
            ErrorLogger.warn(TAG, "⚠️ init() called again - BLOCKED (already initialized)")
            return
        }
        
        isPaperMode = paperMode
        
        // Initialize balance if needed
        if (paperMode && paperBalanceBps.get() == 0L) {
            paperBalanceBps.set((startingBalanceSol * 100).toLong())
        }
        
        initialized = true
        ErrorLogger.info(TAG, "💩 ShitCoin Trader initialized (ONE-TIME) | " +
            "mode=${if (paperMode) "PAPER" else "LIVE"} | " +
            "balance=${getBalance(paperMode).fmt(4)} SOL | " +
            "maxMcap=\$${(MAX_MARKET_CAP_USD/1_000).toInt()}K")
    }
    
    fun resetDaily() {
        dailyPnlSolBps.set(0)
        dailyWins.set(0)
        dailyLosses.set(0)
        dailyTradeCount.set(0)
        ErrorLogger.info(TAG, "💩 ShitCoin daily stats reset")
    }
    
    /**
     * V5.6.11: Set trading mode and transfer learning from paper to live
     */
    fun setTradingMode(isPaper: Boolean) {
        val wasInPaper = isPaperMode
        isPaperMode = isPaper
        
        // V5.9.306: BUG FIX — DO NOT TRANSFER PAPER BALANCE TO LIVE.
        // Paper balance is simulated; copying it would inflate the live balance counter
        // with phantom SOL that was never actually traded on-chain. Live balance must
        // ONLY grow from real trades via addToBalance(isPaper=false).
        if (!isPaper && wasInPaper) {
            val paperBal = paperBalanceBps.get() / 100.0
            ErrorLogger.info(TAG, "💩 PAPER→LIVE: paper balance ${paperBal.fmt(4)} SOL retained in PAPER only (NOT copied to LIVE)")
        }
    }
    
    fun isEnabled(): Boolean = true
    
    // ═══════════════════════════════════════════════════════════════════════════
    // BALANCE MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getBalance(isPaper: Boolean): Double {
        // V5.0.6577 §P0-1 — SHARED PAPER CAPITAL AUTHORITY.
        // Operator directive: "MEME can stop opening positions from low
        // available funds after Markets/Crypto consume capital, while Meme
        // UI still displays funds." Fix at source: paper balance is the
        // canonical PaperCapitalAuthority6577 available cash, not the
        // lane-local paperBalanceBps accumulator. Live path unchanged.
        return if (isPaper) {
            try {
                com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.availableCashSol()
            } catch (_: Throwable) { paperBalanceBps.get() / 100.0 }
        } else {
            liveBalanceBps.get() / 100.0
        }
    }
    
    fun getCurrentBalance(): Double = getBalance(isPaperMode)
    
    fun addToBalance(profitSol: Double, isPaper: Boolean) {
        if (profitSol <= 0) return
        val bps = (profitSol * 100).toLong()
        if (isPaper) {
            paperBalanceBps.addAndGet(bps)
        } else {
            liveBalanceBps.addAndGet(bps)
        }
        ErrorLogger.info(TAG, "💩 SHITCOIN +${profitSol.fmt(4)} SOL | " +
            "Total ${if (isPaper) "PAPER" else "LIVE"}: ${getBalance(isPaper).fmt(4)} SOL")
    }
    
    fun getDailyPnlSol(): Double = dailyPnlSolBps.get() / 100.0
    
    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val activePositions: ConcurrentHashMap<String, ShitCoinPosition>
        get() = if (isPaperMode) paperPositions else livePositions
    
    fun getActivePositions(): List<ShitCoinPosition> {
        return synchronized(activePositions) {
            activePositions.values.toList()
        }
    }
    
    fun getActivePositionsForMode(isPaper: Boolean): List<ShitCoinPosition> {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) {
            positions.values.toList()
        }
    }
    
    fun hasPosition(mint: String): Boolean =
        // V5.9.457 — mode-orphan fix: check BOTH maps.
        paperPositions.containsKey(mint) || livePositions.containsKey(mint)

    fun restorePosition(position: ShitCoinPosition, isPaper: Boolean) {
        val target = if (isPaper) paperPositions else livePositions
        synchronized(target) { target[position.mint] = position }
        ErrorLogger.warn(TAG, "💩 SHITCOIN RESTORED: ${position.symbol} | entry=${position.entryPrice.fmt(8)} | ${if (isPaper) "PAPER" else "LIVE"}")
    }

    /**
     * V5.9.398 — Push a live price into the position without firing exit
     * logic. Called from BotService's price-update hub for every tick so the
     * unified open-positions card always shows fresh P&L%, independent of
     * whether checkExit() ran for this mint on this loop.
     */
    fun updateLivePrice(mint: String, price: Double) {
        if (price <= 0) return
        // V5.9.457 — stamp BOTH maps so mode-mismatched orphans still
        // show fresh P&L and don't go dark on the open-positions card.
        synchronized(paperPositions) { paperPositions[mint]?.lastSeenPrice = price }
        synchronized(livePositions) { livePositions[mint]?.lastSeenPrice = price }
    }
    // Called by BotService after executing a PARTIAL_TAKE sell to confirm the flag is set


    /**
     * V5.9.705 — Called by BotService after a PARTIAL_TAKE sell executes successfully.
     * Reduces the sub-trader's tracked entrySol so rehydratePositionFromSubTraders
     * restores the correct remaining size (not the original full size), and so
     * subsequent closePosition P&L accounting is correct.
     */
    /** V5.0.8527 — capture the native generation before execution; project only the applied canonical slice. */
    fun partialProjection8527(ts: com.lifecyclebot.data.TokenState):
        (com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?) -> Boolean {
        val book = if (ts.position.isPaperPosition) paperPositions else livePositions
        return com.lifecyclebot.engine.truth.NativePartialProjection8527.capture8527(
            book, ts, { it.isPaper }, { pos, receipt ->
                pos.copy(entrySol = receipt.remainingCostSol, firstTakeDone = true,
                    partialRungsTaken = (pos.partialRungsTaken + 1).coerceAtMost(PARTIAL_TAKE_LADDER_8527.size))
            },
        )
    }




    /**
     * V5.2: Force clear all positions on bot stop
     * This ensures UI updates correctly even if individual closes fail
     */
    fun clearAllPositions() {
        val paperCount = paperPositions.size
        val liveCount = livePositions.size
        synchronized(paperPositions) { paperPositions.clear() }
        synchronized(livePositions) { livePositions.clear() }
        ErrorLogger.info(TAG, "💩 CLEARED ${paperCount + liveCount} ShitCoin positions on shutdown (paper=$paperCount live=$liveCount)")
    }

    /** V5.9.1565 — metadata-only ghost eviction for BotService forcedOpen reaper. */
    fun evictGhost(mint: String, isPaper: Boolean = isPaperMode): Boolean {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) { positions.remove(mint) != null }
    }
    
    fun projectEntry9320(context: com.lifecyclebot.engine.truth.NativeEntryContext9320.Context) {
        if (context.lane != "SHITCOIN") return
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
                entryContext9320 = context, marketCapUsd = context.decisionMarketCapUsd ?: Double.NaN,
                liquidityUsd = context.decisionLiquidityUsd ?: Double.NaN,
                trailingStop = if (previous.entryContext9320?.confirmed == true) previous.trailingStop
                    else price * (1.0 - kotlin.math.abs(previous.stopLossPct) / 100.0),
                entryBuyPressurePct = context.observation("buyRatio"), entryAgeMinutes = context.observation("tokenAge"),
                entryHolderCount = com.lifecyclebot.engine.truth.NativeEntryContext9320.holderCount(context),
                entryTopHolderPct = context.observation("holderConc"), entryRugcheckScore = context.observation("rugcheck"),
                entryHolderGrowthRate = context.observation("holderGrowth"), entryVolumeUsd = context.observation("volume24hUsd"),
                entryEmaFanState = com.lifecyclebot.engine.truth.AdaptiveEntryWitness8527.emaName8527(context.observation("emaFan")),
                entryGraduationProgress = context.observation("bondingCurve"),
                devWallet = context.decisionDeployer ?: previous.devWallet)
                if (previous.entryContext9320?.confirmed == false && context.decisionMarketCapUsd != null) {
                    try { LayerTransitionManager.registerPosition(context.mint, previous.symbol,
                        LayerTransitionManager.TradingLayer.SHITCOIN, context.decisionMarketCapUsd, price) } catch (_: Throwable) {}
                }
                if (previous.entryContext9320?.confirmed == false) try {
                    UltraFastRugDetectorAI.startMonitoring(context.mint, previous.symbol, price,
                        context.decisionLiquidityUsd ?: Double.NaN,
                        com.lifecyclebot.engine.truth.NativeEntryContext9320.holderCount(context) ?: -1)
                } catch (_: Throwable) {}
                projected
            }
        }
    }

    fun addPosition(position: ShitCoinPosition) {
        val entryPositions7858 = if (position.isPaper) paperPositions else livePositions
        synchronized(entryPositions7858) {
            entryPositions7858[position.mint] = position
        }
        try { ShitCoinDecisionMatrixReport.recordOpened(position.mint, position.symbol, position.launchPlatform.name, position.isPaper, position.entrySol, position.entryScore) } catch (_: Throwable) {}
        dailyTradeCount.incrementAndGet()
        
        // V4.1.3: Start ultra-fast rug monitoring
        if (position.entryContext9320?.confirmed != false) UltraFastRugDetectorAI.startMonitoring(
            mint = position.mint,
            symbol = position.symbol,
            entryPrice = position.entryPrice,
            entryLiquidity = position.liquidityUsd,
            entryHolders = position.entryHolderCount ?: -1,
        )
        
        ErrorLogger.info(TAG, "💩 SHITCOIN ENTRY: ${position.symbol} | " +
            "${position.launchPlatform.emoji} ${position.launchPlatform.displayName} | " +
            "mcap=\$${(position.marketCapUsd/1_000).fmt(1)}K | " +
            "liq=\$${(position.liquidityUsd/1000).fmt(0)}K | " +
            "size=${position.entrySol.fmt(4)} SOL | " +
            "TP=${position.takeProfitPct.fmt(0)}% SL=${position.stopLossPct.fmt(0)}%")
    }
    
    fun closePosition(
        mint: String, exitPrice: Double, exitReason: ExitSignal, isPaper: Boolean = isPaperMode,
        expectedLotA03: com.lifecyclebot.data.Position? = null,
    ) {
        // Close only the account identified by the confirmed sell.
        val closePositions7858 = if (isPaper) paperPositions else livePositions
        val pos = synchronized(closePositions7858) { closePositions7858[mint] } ?: return
        if (expectedLotA03 != null && !com.lifecyclebot.engine.SpecialistCloseProjection7858.matchesExpectedLotA03(
                expectedLotA03, isPaper, pos.isPaper, pos.entryContext9320?.positionId, pos.entryTime,
            )) return
        if (!com.lifecyclebot.engine.SpecialistCloseProjection7858.mayClose(mint, isPaper, pos.entryTime)) return
        if (!closePositions7858.remove(mint, pos)) return


        // Canonical finality has already occurred; never resurrect the projection.
        // V4.1.3: Stop rug monitoring
        if (!hasPosition(mint)) UltraFastRugDetectorAI.stopMonitoring(mint)
        
        // ═══════════════════════════════════════════════════════════════════
        // V5.2 FIX: RELEASE TRADE AUTHORIZER LOCK
        // This allows the token to be re-entered or promoted to another layer
        // ═══════════════════════════════════════════════════════════════════
        // V5.0.6616 §IMMUTABLE_ENTRY_LANE_EXIT_REASON (operator directive Feb 2026:
        //   "A position's exit personality derives from immutable entryLane +
        //   current learned tactic. Do not allow a MOONSHOT position to
        //   accidentally acquire SHITCOIN exit logic through a mutable
        //   current-lane lookup."). Operator's V5.0.6609 dump captured
        //   TRIGGER|MOONSHOT|SHITCOIN_STOP_LOSS — a MOONSHOT-entered position
        //   was routed through the ShitCoin exit path (see BotService
        //   mirror at ~line 26325) and the reason was hardcoded
        //   "SHITCOIN_${exitReason.name}", producing a SHITCOIN_STOP_LOSS
        //   reason on a MOONSHOT position. That reason then re-shaped
        //   downstream: Executor.pnlBoundsFor(reason) at line 19724
        //   groups SHITCOIN_STOP_LOSS with the tight (-12, -6) band,
        //   clipping MOONSHOT's asymmetric runner room.
        //   Fix (BotService side): BotService now prefixes with
        //   `ts.position.tradingMode`. Positions that reach this
        //   ShitCoinTraderAI.executeExit path are always ShitCoin
        //   authoritative because ShitCoinPosition is created only by
        //   the SHITCOIN entry path — so "SHITCOIN_" here is correct at
        //   this specific lane's release site. The 6616 comment stays
        //   as an anchor so future refactors know the causal chain.
        val immutableLanePrefix6613 = "SHITCOIN"
        try {
            com.lifecyclebot.engine.TradeAuthorizer.releasePosition(
                mint = mint,
                reason = "${immutableLanePrefix6613}_${exitReason.name}",
                book = com.lifecyclebot.engine.TradeAuthorizer.ExecutionBook.SHITCOIN,
                isPaperMode = isPaper
            )
        } catch (e: Exception) {
            com.lifecyclebot.engine.ErrorLogger.debug(TAG, "Failed to release ShitCoin lock: ${e.message}")
        }

        val settled = com.lifecyclebot.engine.SpecialistCloseProjection7858.settledOutcome(mint, isPaper, pos.entryTime, "SHITCOIN")
        if (settled == null) {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SPECIALIST_CLOSE_UNATTRIBUTED_8672")
            save()
            return
        }
        val pnlPct = settled.returnPct
        val pnlSol = settled.netSol
        try { ShitCoinDecisionMatrixReport.recordClosed(mint, pos.symbol, pos.isPaper, pnlPct, pnlSol, exitReason.name, pos.entryScore) } catch (_: Throwable) {}
        val holdMinutes = (System.currentTimeMillis() - pos.entryTime) / 60_000L

        // V5.9.434 — journal every V3 sub-trader close so the persistent
        // Trade Journal reflects ALL trades across the universe (was only
        // showing ~300 of 4791 because V3 sub-traders bypassed Executor).
        // V5.9.436 — recorder now also feeds Score/HoldDuration/ExitReason
        // expectancy trackers for outcome-based learning.
        // V5.0.6303 — feed peakPnlPct so MFE give-back records for SHITCOIN.
                // V5.0.6567 — canonical terminal bridge owns the single SELL journal projection.

        // V5.9.318: Feed outcome into TradingCopilot for life-coach state.
        try { com.lifecyclebot.engine.TradingCopilot.recordTradeForAsset(pnlPct, pos.isPaper, assetClass = "SHITCOIN") } catch (_: Exception) {}
        // V5.0.4160 — feed shared ScratchStreakRegistry so the timeExitMaxHold
        // gate can extend its window when this lane falls into a scratch loop.
        try { com.lifecyclebot.engine.ScratchStreakRegistry.recordOutcome("SHITCOIN", pnlPct, isPaper = isPaper) } catch (_: Throwable) {}
        // V5.9.1437 — ROUTE LANE CLOSES INTO BehaviorAI. V3 sub-traders
        // bypass Executor.recordTrade (V5.9.434), so the BehaviorAI fanout
        // at Executor:2465 NEVER fired for lane trades → Neural Personality
        // panel (Streak/Tilt/Discipline/Session Stats/FLUID LEARNING IMPACT)
        // sat dead at 0 across hundreds of trades. Feed it directly here.
        try { com.lifecyclebot.v3.scoring.BehaviorAI.recordTradeForAsset(pnlPct = pnlPct, reason = exitReason.name, mint = pos.mint, isPaperMode = pos.isPaper, assetClass = "SHITCOIN") } catch (_: Exception) {}

        // V5.9.852 — non-meme close → CanonicalOutcomeBus (Layer Readiness fix).
        val shitcoinExitTs = System.currentTimeMillis()
        // V5.0.6567 — canonical finalized bus is published by TerminalBridge/Executor only.

        // V5.9.401 — Sentience hook #4: cross-engine telegraph (MEME).
        try { com.lifecyclebot.engine.SentienceHooks.recordEngineOutcome("MEME", pnlSol, pnlPct >= 1.0) } catch (_: Exception) {}

        // V5.0.8527: The canonical Executor books the confirmed fill and the
        // treasury split once. This native close only updates lane-local
        // results; a second treasury deposit here double-counted profit and
        // could initiate another live transfer.

        
        // Record to daily P&L
        // V5.0.6828 §PNL_LEDGER_TRUNCATED_TO_ZERO — toLong() truncates toward zero on a
        // 0.01-SOL-granularity ledger, so any |pnlSol| < 0.01 recorded as exactly 0 and
        // everything else was understated. That feeds DAILY_MAX_LOSS_SOL (restored in
        // V5.0.6822) plus the mode selection at :799/:2165/:2211, so the cap under-counted
        // real bleed. Round instead. Scale and readers unchanged deliberately: these
        // values are persisted at :179/:197, so re-scaling needs a state migration.
        val pnlBps = Math.round(pnlSol * 100)
        dailyPnlSolBps.addAndGet(pnlBps)
        
        if (pnlPct >= 1.0) {
            dailyWins.incrementAndGet()
            addToBalance(pnlSol.coerceAtLeast(0.0) * COMPOUNDING_RATIO, pos.isPaper) // Compound portion
            
            // Track successful dev if we know them
            pos.devWallet?.let { dev ->
                trustedDevs[dev] = (trustedDevs[dev] ?: 0) + 1
            }
        } else {
            dailyLosses.incrementAndGet()
            // V5.9.208: Deduct loss from internal balance (was missing — balance only ever grew)
            val lossBps = Math.round(pnlSol * 100)  // pnlSol is negative on loss; round, don't truncate (V5.0.6828)
            if (pos.isPaper) paperBalanceBps.addAndGet(lossBps) else liveBalanceBps.addAndGet(lossBps)
            
            // Track rugged dev if massive loss
            if (pnlPct <= -50 && pos.devWallet != null) {
                ruggedDevs[pos.devWallet!!] = RugRecord(
                    devWallet = pos.devWallet!!,
                    mint = pos.mint,
                    symbol = pos.symbol,
                    rugTime = System.currentTimeMillis(),
                    lossPercent = pnlPct
                )
                ErrorLogger.warn(TAG, "💀 DEV RUGGED: ${pos.devWallet} | ${pos.symbol} | ${pnlPct.toInt()}%")
            }
        }
        
        // Record to FluidLearningAI for maturity
        try {
            val isWin = pnlPct > 0.0  // V5.9.408: restored pre-225 win-threshold (was 1.0% → killed WR via scratch count)
            if (pos.isPaper) {
                FluidLearningAI.recordSubTraderTrade(isWin)
            } else {
                FluidLearningAI.recordSubTraderTrade(isWin)
            }
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "FluidLearning update failed: ${e.message}")
        }
        
        // V5.9.211: Sentience wiring — all 41 layers + personality memory
        try {
            val isWin = pnlPct > 0.0  // V5.9.408 build-fix: redefine in this try scope
            val holdMins = (System.currentTimeMillis() - pos.entryTime) / 60_000.0
            // Executor delivers the position-bound education outcome for this same close.
            com.lifecyclebot.engine.PersonalityMemoryStore.recordTradeOutcome(
                pnlPct              = pnlPct,
                gaveBackFromPeakPct = (pos.peakPnlPct - pnlPct).coerceAtLeast(0.0),
                heldMinutes         = holdMins.toInt().coerceAtLeast(1),
            )
            if (isWin) {
                com.lifecyclebot.engine.SentientPersonality.onTradeWin(pos.symbol, pnlPct, "SHITCOIN", holdMins.toLong() * 60)
            } else if (pnlPct <= -1.0) {
                // V5.9.307: scratch trades (-1%..+1%) are NEUTRAL for personality streaks
                com.lifecyclebot.engine.SentientPersonality.onTradeLoss(pos.symbol, pnlPct, "SHITCOIN", exitReason.name)
            }

            // AdaptiveLearningEngine learns once from the canonical settled outcome and its frozen entry witness.

        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Sentience hook error: ${e.message}")
        }

        // V5.6.29c: Persist after trade
        save()
        
        val dailyPnl = dailyPnlSolBps.get() / 100.0
        val modeLabel = if (pos.isPaper) "PAPER" else "LIVE"
        
        ErrorLogger.info(TAG, "💩 SHITCOIN CLOSED [$modeLabel]: ${pos.symbol} | " +
            "${pos.launchPlatform.emoji} | " +
            "P&L: ${if (pnlSol >= 0) "+" else ""}${pnlSol.fmt(4)} SOL (${pnlPct.fmt(1)}%) | " +
            "reason=$exitReason | Daily: ${dailyPnl.fmt(4)} SOL | " +
            "Balance: ${getCurrentBalance().fmt(4)} SOL")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CORE EVALUATION - ShitCoin specific scoring
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun evaluate(
        mint: String,
        symbol: String,
        currentPrice: Double,
        marketCapUsd: Double,
        liquidityUsd: Double,
        topHolderPct: Double,
        buyPressurePct: Double,
        momentum: Double,
        volatility: Double,
        tokenAgeMinutes: Double,
        launchPlatform: LaunchPlatform,
        // Shitcoin-specific metrics
        devWallet: String? = null,
        devHoldPct: Double = 0.0,
        bundlePct: Double = 0.0,
        socialScore: Int = 0,
        hasWebsite: Boolean = false,
        hasTwitter: Boolean = false,
        hasTelegram: Boolean = false,
        hasGithub: Boolean = false,
        isDexBoosted: Boolean = false,
        dexTrendingRank: Int = 0,
        isCopyCat: Boolean = false,
        graduationProgress: Double = 0.0,  // 0-100% for pump.fun
        // V5.9.1317 — when false, suppress the EducationSubLayerAI.recordEntryScores
        // write below. The Crypto Universe DynScan calls this specialist on
        // non-Solana symbols with zeroed meme-risk signals (bundlePct=0,
        // launchPlatform=UNKNOWN, tokenAgeMinutes=9999) purely to SCORE them.
        // Letting that path WRITE garbage harvardComponents into the SHARED
        // EducationSubLayerAI (which the Meme Trader reads) was the one and only
        // way Crypto polluted Meme learning. Default true = Meme Trader behaviour
        // is unchanged; Crypto passes false to score without contaminating.
        recordEducationScores: Boolean = true,
        tokenState8077: com.lifecyclebot.data.TokenState? = null,
        // V5.0.9893 — the coin's own trades, when the caller already read them (tests); null reads them here.
        ownTapeRead9893: com.lifecyclebot.engine.truth.OwnTape9893.Read9893? = null,
    ): ShitCoinSignal {
        
        // Check current mode
        val mode = getCurrentMode()
        
        // V5.0.4314 — lane-local daily-loss PAUSED is a recovery probe,
        // not a ShitCoin amputation. Global SecurityGuard/KillSwitch remains
        // catastrophic drawdown authority; this only soft-shapes local lane
        // exposure so the MemeTrader core keeps learning instead of idling.
        val pausedRecoveryProbe4314 = mode == ShitCoinMode.PAUSED
        if (pausedRecoveryProbe4314) {
            try { ShitCoinDecisionMatrixReport.recordReject("PAUSED_RECOVERY_PROBE", mode.name, launchPlatform.name, isPaperMode) } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "💩 SHITCOIN_DAILY_LOSS_RECOVERY_PROBE_4314 — local pause active; size×0.35, no hard return")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // SHITCOIN FILTERS - Quality gates
        // ═══════════════════════════════════════════════════════════════════
        
        // 1. MARKET CAP FILTER - Must be in the shitcoin zone
        // V5.9.160: treat marketCapUsd == 0 as UNKNOWN, not "below floor".
        // Fresh pump.fun / DexScreener trending entries often arrive without
        // a populated mcap number and the MCAP_TOO_LOW reject was silently
        // eating the entire ShitCoin signal for the fresh-meme flow.
        // V5.0.7297 — fluid band: widened only where the lane's graded closes
        // at that edge are profitable; never narrower than the constants.
        // The alt scanner shares this scorer without a TokenState and opts out of meme education.
        // Default callers remain on the own-mint path even when their TokenState is absent.
        val memeOnly = (recordEducationScores || tokenState8077 != null) &&
            !com.lifecyclebot.engine.HandoffRoute8180.deskIdentity8180(mint)
        val maxMcap7297 = if (memeOnly) MAX_MARKET_CAP_USD else com.lifecyclebot.engine.market.LaneHunter7297.ceilingFor("SHITCOIN", MAX_MARKET_CAP_USD)
        val minMcap7297 = if (memeOnly) MIN_MARKET_CAP_USD else com.lifecyclebot.engine.market.LaneHunter7297.floorFor("SHITCOIN", MIN_MARKET_CAP_USD)
        if (marketCapUsd > maxMcap7297) {
            return rejectSignal("MCAP_TOO_HIGH: \$${(marketCapUsd/1000).toInt()}K > \$${(maxMcap7297/1000).toInt()}K", mode, launchPlatform)
        }

        if (marketCapUsd > 0.0 && marketCapUsd < minMcap7297) {
            return rejectSignal("MCAP_TOO_LOW: \$${marketCapUsd.toInt()} < \$${minMcap7297.toInt()}", mode, launchPlatform)
        }
        
        // 2. LIQUIDITY FILTER - Must have minimum liquidity
        val minLiq = getFluidMinLiquidity()
        // V5.0.8140 — an unread pool defers (never "low"); a real one below the floor refuses, naming SHITCOIN.
        com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.laneLiquidityRefusal8140("SHITCOIN", liquidityUsd, minLiq, mint)?.let { return rejectSignal(it, mode, launchPlatform) }
        
        // V5.0.7552 — local ShitCoin maps are not admission authority.
        // Canonical occupancy/slot gates remain the single execution truth.
        if (activePositions.size >= MAX_CONCURRENT_POSITIONS) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHITCOIN_LOCAL_CAP_OBSERVED_7552")
        } catch (_: Throwable) {}
        if (hasPosition(mint)) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHITCOIN_LOCAL_OCCUPANCY_OBSERVED_7552")
        } catch (_: Throwable) {}
        

        // 5. KNOWN RUGGER CHECK
        if (devWallet != null && ruggedDevs.containsKey(devWallet)) {
            return rejectSignal("KNOWN_RUGGER: ${devWallet.take(8)}...", mode, launchPlatform)
        }
        
        // 6. COPYCAT CHECK
        if (isCopyCat) {
            return rejectSignal("COPYCAT_SCAM_DETECTED", mode, launchPlatform)
        }
        
        // 7. TOKEN AGE CHECK - Only fresh tokens (fluid during bootstrap)
        val maxAgeHours = effectiveMaxTokenAgeHours()
        if (tokenAgeMinutes > maxAgeHours * 60) {
            return rejectSignal("TOO_OLD: ${(tokenAgeMinutes/60).toInt()}h > ${maxAgeHours.toInt()}h", mode, launchPlatform)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // SHITCOIN SCORING - Degen-focused
        // ═══════════════════════════════════════════════════════════════════
        
        var shitScore = 0
        var shitConfidence = 0
        val scoreReasons = mutableListOf<String>()
        var riskLevel = RiskLevel.MEDIUM
        var bundleWarning = false
        var graduationImminent = false

        // V5.0.9893 (R912/R914) — this coin's own inputs: its own trades (who is taking its move now), whether its buy share
        // and momentum were read at all (NaN = unread, never a flat 0), and whether its holder share was measured. The alt
        // scanner (no own mint) keeps its supplied numbers.
        val ownTape9893 = if (memeOnly) (ownTapeRead9893 ?: com.lifecyclebot.engine.truth.OwnTape9893.read9893(mint)) else null
        val control9893 = ownTape9893?.control
        val bpRead9893 = buyPressurePct.isFinite()
        val momentumRead9893 = momentum.isFinite()
        val holderRead9893 = !memeOnly || tokenState8077 == null ||
            com.lifecyclebot.engine.SpecialistInputParity8527.topHolderObserved9893(tokenState8077)
        val holderPct9893 = if (holderRead9893) topHolderPct else 0.0

        // 1. LIQUIDITY SCORE (0-15 pts)
        val liqScore = when {
            liquidityUsd >= 20_000 -> 15
            liquidityUsd >= 10_000 -> 12
            liquidityUsd >= 5_000 -> 10
            liquidityUsd >= 3_000 -> 7
            else -> 3
        }
        shitScore += liqScore
        scoreReasons.add("liq+$liqScore")
        
        // 2. BUY PRESSURE SCORE (0-20 pts) - Critical for memecoins
        // V5.9.1426 — ANTI-TOP-BUY buy-pressure curve. ROOT CAUSE of the
        // anti-predictive score band (backtest 5.0.3427: SHITCOIN[40-49] μ=-40.6%,
        // higher score = bigger loss). On a sub-graduation pump.fun firehose,
        // buyPressure>=75% is NOT conviction — it is a one-sided blow-off candle,
        // i.e. the LOCAL TOP. The old curve paid the most (+20) for exactly the
        // worst entries. New curve rewards the ACCUMULATION zone (55-70%: real
        // demand, two-sided book, room left to run) and DOCKS the >78% FOMO peak.
        val buyScore = buyShareScore9893(buyPressurePct)   // V5.0.9893 (R912)
        shitScore += buyScore
        scoreReasons.add("buy${if(buyScore>=0)"+" else ""}$buyScore")
        
        // 3. MOMENTUM SCORE (-15 to +10 pts)
        // V5.9.218: flat momentum (0%) no longer contributes to score — must show real price move
        // V5.9.1332 — STRATEGY CLEANUP ROOT CAUSE FIX. LosingPatternMemory snapshot
        // (build 5.0.3321) showed SHITCOIN|S61+ as the WORST bucket: 190L / 12W
        // (mean -13.8%). High-score Shitcoin tokens are losing the most — meaning
        // the scoring function is buying the TOP of parabolic pumps. Parabolic
        // memecoins almost always dump within minutes of peak momentum.
        // Cap the momentum reward at +10 (was +20 for momentum>=20). The lane still
        // rewards real upward movement, but doesn't double-pay for "already pumped".
        // V5.0.8555 §LANE_SWEEP — superseded (>=20 → +10, >=10 → +8, >=5 → +7): the curve still paid for the breakout
        // (SHITCOIN BREAKOUT -15.9 %, PEAK -21.0 %, 5 m > +20 % -10.1 % at 5 minutes; BASE +18.7 %).
        val momentumScore = momentumScore9893(momentum, control9893)   // V5.0.9893 (R912)
        shitScore += momentumScore
        if (momentumScore != 0) scoreReasons.add("mom${if(momentumScore>0)"+" else ""}$momentumScore")

        // V5.9.1332 — OVERHEATED penalty. When a memecoin is up >40% in the
        // momentum window (typically 5-15min on PumpPortal), entering at that
        // point is statistically a top-buy. This is independent of buyPressure
        // — even strong buy pressure on a +50% candle is "FOMO chasing". -10pts.
        // Train-First: not a hard veto; if the token has stellar liquidity +
        // social + age, it can still pass the floor.
        // V5.9.1426 — OVERHEATED dump-trap. The post-peak dump is the dominant
        // SHITCOIN loss path; a -10 dock was too weak to move a top-buy below the
        // floor. Tiered, sharper penalty so blow-off candles fail the gate.
        // V5.0.9893 (R912) — superseded for the coin's own mint: a move over +40 % is judged on its own trades. Bought
        // (BUYERS) it is not docked; sold into (SELLERS) it is refused by name; with its tape unread it waits for the next
        // print (R910). The 30/22/14 dock from other coins' round trips stays only for the alt scanner, which has no tape.
        if (memeOnly && momentumRead9893 && momentum > 40.0) when (control9893) {
            com.lifecyclebot.engine.truth.OwnTape9893.Control9893.SELLERS -> return rejectSignal(
                "OVERHEAT_SOLD_INTO_R912:mom=${momentum.toInt()}%_buySol=${"%.2f".format(ownTape9893?.buySol ?: 0.0)}_sellSol=${"%.2f".format(ownTape9893?.sellSol ?: 0.0)}",
                mode, launchPlatform)
            com.lifecyclebot.engine.truth.OwnTape9893.Control9893.UNREAD -> return rejectSignal(
                com.lifecyclebot.engine.truth.OwnTape9893.waitReason9893("SHITCOIN", "overheat_mom=${momentum.toInt()}%_prints=${ownTape9893?.prints ?: 0}"),
                mode, launchPlatform)
            else -> try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHITCOIN_RUN_BOUGHT_NOT_DOCKED_9893") } catch (_: Throwable) {}
        }
        val overheatPenalty = if (memeOnly) 0 else when {
            momentum > 80.0 -> 30   // parabolic — almost always round-trips to zero
            momentum > 55.0 -> 22
            momentum > 40.0 -> 14
            else -> 0
        }
        if (overheatPenalty > 0) {
            shitScore = (shitScore - overheatPenalty).coerceAtLeast(0)
            scoreReasons.add("overheat-$overheatPenalty")
            ErrorLogger.debug(TAG, "💩 OVERHEATED: ${symbol} | momentum=${"%.1f".format(momentum)}% → -${overheatPenalty}pts → score=$shitScore")
        }
        
        // 4. TOKEN AGE SCORE (0-15 pts) - Sweet spot is 30 mins - 2 hours
        val ageScore = when {
            tokenAgeMinutes < 5 -> 5       // Too fresh - risky
            tokenAgeMinutes < 30 -> 10     // Early - good
            tokenAgeMinutes < 120 -> 15    // Sweet spot
            tokenAgeMinutes < 240 -> 10    // Still ok
            else -> 5                       // Getting old
        }
        shitScore += ageScore
        scoreReasons.add("age+$ageScore")
        
        // 5. PLATFORM BONUS (0-10 pts)
        val platformScore = when (launchPlatform) {
            LaunchPlatform.PUMP_FUN -> 10    // Pump.fun has most action
            LaunchPlatform.RAYDIUM -> 8
            LaunchPlatform.MOONSHOT -> 7
            LaunchPlatform.BONK_BOT -> 5
            LaunchPlatform.UNKNOWN -> 2
        }
        shitScore += platformScore
        scoreReasons.add("plat+$platformScore")
        
        // 6. SOCIAL SIGNALS (0-15 pts)
        var socialBonus = 0
        if (hasTwitter) socialBonus += 5
        if (hasWebsite) socialBonus += 4
        if (hasTelegram) socialBonus += 3
        if (hasGithub) socialBonus += 3
        socialBonus = socialBonus.coerceAtMost(15)
        shitScore += socialBonus
        if (socialBonus > 0) scoreReasons.add("social+$socialBonus")
        
        // 7. DEX BOOST/TRENDING BONUS (0-10 pts)
        var dexBonus = 0
        if (isDexBoosted) dexBonus += 5
        if (dexTrendingRank in 1..10) dexBonus += 10
        else if (dexTrendingRank in 11..50) dexBonus += 5
        dexBonus = dexBonus.coerceAtMost(10)
        shitScore += dexBonus
        if (dexBonus > 0) scoreReasons.add("dex+$dexBonus")
        
        // 8. GRADUATION BONUS (pump.fun specific) (0-15 pts)
        if (launchPlatform == LaunchPlatform.PUMP_FUN && graduationProgress > 0) {
            // V5.9.1426 — graduation is SELL-THE-NEWS, not buy-the-rumor. Snipers
            // and the bonding-curve early buyers EXIT into the Raydium migration,
            // so entering at >=90% grad = buying straight into the distribution.
            // Reward the EARLY accumulation window (30-65%: still on the curve,
            // room before the event) and dock the imminent-graduation top.
            val gradScore = when {
                graduationProgress >= 90 -> {
                    graduationImminent = true
                    -8   // imminent migration = sell-the-news top, not a pump entry
                }
                graduationProgress >= 75 -> -3
                graduationProgress >= 50 -> 8    // mid-curve accumulation
                graduationProgress >= 30 -> 10   // early-curve sweet spot
                else -> 4
            }
            shitScore += gradScore
            scoreReasons.add("grad${if(gradScore>=0)"+" else ""}$gradScore")
        }
        
        // 9. HOLDER CONCENTRATION PENALTY/BONUS (-20 to +10 pts)
        // This is nuanced: high concentration is risky BUT bundled coins can moon
        val holderScore = when {
            bundlePct >= BUNDLE_DANGER_PCT -> {
                bundleWarning = true
                riskLevel = RiskLevel.MOON_OR_ZERO
                // Bundled coins: Either 100x or 0 - high risk high reward
                if (momentum >= 10 && buyPressurePct >= 60) {
                    5  // Bundle is pumping = potential moonshot
                } else {
                    -10  // Bundle not pumping = likely rug
                }
            }
            devHoldPct > MAX_DEV_HOLD_PCT -> {
                riskLevel = RiskLevel.HIGH
                -15  // Too much dev control
            }
            holderPct9893 > 30 -> -10  // Whale risk
            holderPct9893 > 20 -> -5
            // V5.0.6993 §ABSENT_HOLDER_DATA_IS_NOT_PERFECT_DISTRIBUTION.
            //
            // This was `topHolderPct <= 10 -> 10`, so a topHolderPct of exactly
            // 0.0 earned the full +10 "well distributed" bonus. 0.0 does not
            // mean the supply is beautifully spread; it means nobody fetched
            // the holder data. The distribution-confidence block ~70 lines
            // below already knows this and guards it explicitly with
            // `topHolderPct in 0.01..15.0`, with a comment saying 0 "must NOT
            // read as perfect distribution". This branch never got the same
            // treatment.
            //
            // It matters because a caller is feeding exactly that value:
            // CryptoAltTrader:870 calls evaluate(topHolderPct = 0.0) for every
            // dynamic alt, hardcoded, because it has no holder source for them.
            // So the whale check could not fire for that lane, and each of its
            // candidates collected a +10 safety bonus for a measurement that
            // was never taken. Fabricated inputs into a real reasoner.
            //
            // Unknown now scores 0 — no bonus, no penalty — and only a real,
            // populated, healthy spread is rewarded. Matches the block below.
            holderPct9893 in 0.01..10.0 -> 10   // genuinely well distributed
            holderPct9893 <= 0.0 -> 0           // NO holder data — earns nothing (V5.0.9893: an unmeasured share reads 0 here, never the 20 % default)
            else -> 0
        }
        shitScore += holderScore
        if (holderScore != 0) scoreReasons.add("hold${if(holderScore>0)"+" else ""}$holderScore")
        
        // 10. TRUSTED/KNOWN DEV BONUS (0-10 pts)
        if (!memeOnly && devWallet != null) {
            val devTrustLevel = trustedDevs[devWallet] ?: 0
            val devBonus = when {
                devTrustLevel >= 3 -> 10   // 3+ successful launches
                devTrustLevel >= 2 -> 7
                devTrustLevel >= 1 -> 4
                else -> 0
            }
            if (devBonus > 0) {
                shitScore += devBonus
                scoreReasons.add("dev+$devBonus")
            }
        }

        // V5.9.618 — NARRATIVE-AWARE ShitCoin scoring (additive only).
        // ShitCoin scoring previously ignored MemeNarrativeAI entirely.
        // Now we add a small bonus (0-10 pts) scaled by the cluster's proven
        // win-rate. Fail-open during bootstrap (no clusters with ≥30 trades).
        // Pure additive — never subtracts, never blocks an entry.
        if (!memeOnly) try {
            val narrative = com.lifecyclebot.v3.scoring.MemeNarrativeAI.detect(symbol = symbol, name = symbol)
            if (narrative.cluster != com.lifecyclebot.v3.scoring.MemeNarrativeAI.Cluster.UNKNOWN) {
                val mult = com.lifecyclebot.v3.scoring.MemeNarrativeAI.getClusterMultiplier(narrative.cluster)
                val rawBonus = narrative.baseBonus.coerceAtMost(10)  // cap raw at 10
                val narrativeBonus = (rawBonus * mult).toInt().coerceAtLeast(0)
                if (narrativeBonus > 0) {
                    shitScore += narrativeBonus
                    scoreReasons.add("narr+${narrativeBonus}")
                }
            }
        } catch (_: Throwable) { /* fail-open */ }

        // V5.9.1438 — HONEST CONFIDENCE: missing data CAPS confidence, it does
        // NOT score neutral (operator strategy spec). The old formula gave every
        // signal a +10 floor on absent data AND read topHolderPct==0 (NO holder
        // data) as "<30 → well distributed, +20". Net result: a PUMP_PORTAL_WS
        // token with vol1h=0 / no orderflow / no holders / $1k liq still minted
        // conf=60 from nothing — the exact false-confidence driver behind the
        // S40/S60 over-promotion, churn, and loss streaks. Now each signal must
        // be genuinely PRESENT (positive) to earn points; absent/dead data earns
        // 0, and a missing-data penalty is applied. This NEVER rejects a trade —
        // it only lowers confidence, so it cannot throttle the lane.
        // V5.0.9893 (R914) — superseded the -8 per missing input and the 20 % holder default's +10: an input not read yet
        // earns nothing and costs nothing; whether the coin may still pass on it is the wait check at the bar (R910).
        // 9ZhVhB read liq $194, buy share and momentum unread, holder unmeasured: 0 + 0 + 0 + 10 (default) - 16 = 0, a
        // THRESHOLD_FAIL "no" on two inputs nobody had measured yet.
        run {
            var conf = 0
            // Liquidity confidence (present = real pool depth)
            conf += when {
                liquidityUsd >= 10_000 -> 20
                liquidityUsd >= 5_000  -> 15
                liquidityUsd >= 2_500  -> 8
                else                   -> 0      // dust = no liq confidence
            }
            // Orderflow confidence — read from the coin's own trades; a read share of 0 (all sells) earns nothing.
            conf += when {
                !bpRead9893            -> 0
                buyPressurePct >= 60.0 -> 20
                buyPressurePct >= 50.0 -> 12
                buyPressurePct > 0.0   -> 5
                else                   -> 0
            }
            // Movement confidence — a read flat or falling move earns nothing.
            conf += when {
                !momentumRead9893 -> 0
                momentum >= 10.0  -> 20
                momentum > 0.0    -> 10
                else              -> 0
            }
            // Distribution confidence — only a measured, healthy spread earns points.
            conf += when {
                holderPct9893 in 0.01..15.0 -> 20   // genuinely well-distributed
                holderPct9893 in 0.01..30.0 -> 10
                else                        -> 0    // whale-heavy or not measured
            }
            // Social/narrative confidence (already a real bonus when present)
            conf += if (socialBonus > 5) 15 else 0

            shitConfidence = conf.coerceIn(0, 100)
        }
        
        // Adjust risk level based on total score
        if (riskLevel == RiskLevel.MEDIUM) {
            riskLevel = when {
                shitScore >= 70 && shitConfidence >= 60 -> RiskLevel.LOW
                shitScore >= 50 && shitConfidence >= 50 -> RiskLevel.MEDIUM
                shitScore >= 30 -> RiskLevel.HIGH
                else -> RiskLevel.EXTREME
            }
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // FLUID THRESHOLDS - Bootstrap to Mature
        // ═══════════════════════════════════════════════════════════════════
        
        val learningProgress = FluidLearningAI.getLearningProgress()
        
        // Shitcoin thresholds - stricter due to high risk
        val minScore = if (memeOnly) getFluidScoreThreshold()
            else com.lifecyclebot.engine.truth.NativeScoreFloor8528.resolve("SHITCOIN", SC_SCORE_BOOTSTRAP, false)
        val minConf = getFluidConfidenceThreshold(memeOnly)
        
        // V5.9.328: QUALITY SOFT GATE — replaces the V5.9.218 hard binary block.
        // V5.9.316 fully removed gates and V5.9.300 opened FluidLearning bootstrap floors
        // to score=5/bp=5%. Together they created a double-hole: garbage entries with
        // zero momentum flooded through, producing W=14/L=69 (16.8% WR).
        //
        // New approach: soft penalty (not hard block) on truly dead signals.
        // Tokens with neutral momentum AND weak buy pressure get -15 pts subtracted
        // from their score before threshold check. Tokens with any real signal pass fine.
        // This preserves fan-out for 500%+ memes while blocking the zero-signal trash.
        // V5.9.1331 — strategy cleanup: 11.5% WR / 440L means weak-signal entries are
        // still dominating. Widen trigger from "momentum<-5 AND bp<40" to "momentum<0
        // OR bp<45" and harshen penalty 8→12. Any of {fading price, weak demand}
        // now subtracts 12pts. Combined with the +10 floor bump above, only setups
        // with real buy pressure AND positive momentum pass. Train-First preserved —
        // not a hard block, just a tighter quality bar.
        // V5.0.8555 — PAPER (until proven): a held pullback (down to -6 %) is not a weak signal; LIVE keeps momentum < 0.
        val hasWeakSignal = momentum < -6.0 || buyPressurePct < 45.0
        if (hasWeakSignal) {
            shitScore = (shitScore - 12).coerceAtLeast(0)
            ErrorLogger.debug(TAG, "💩 QUALITY_SOFT_GATE: ${symbol} | momentum=${"%.1f".format(momentum)} bp=${buyPressurePct.toInt()}% → -12pts → score=$shitScore")
        }

        // V5.9.1331 — DUMP_GUARD: independent penalty for confirmed dump patterns.
        // Buy pressure < 30% means more sells than buys at point of entry — these
        // are the S0-30 score-band dumps that LosingPatternMemory already flagged
        // as 75%+ loss-rate (see line 1112). Pre-empt them here so they fall below
        // the score floor instead of reaching the post-threshold danger-bucket
        // soft-size path (which still lets micro-trades through). Train-First: still
        // not a veto — the score just drops. If a token still passes after -20pts
        // (e.g., it has stellar liq+social+platform), it deserves the shot.
        if (buyPressurePct < 30.0) {
            shitScore = (shitScore - 10).coerceAtLeast(0)
            ErrorLogger.debug(TAG, "💩 DUMP_GUARD: ${symbol} | bp=${buyPressurePct.toInt()}% (<30%) → -10pts → score=$shitScore")
        }

        // V5.9.1448 — S61+ LIVENESS CAP. ROOT CAUSE of the SHITCOIN|S61+ danger
        // bucket (5.0.3449: 19L/1W, mean -34%). The SCORE (which sets the S-band)
        // was built from COSMETIC components that need NO real trading: liq-floor
        // (+3), token age (+15), platform=pump.fun (+10), social links (+15),
        // plus a buyPressure read off the mint snapshot. A dead token (vol1h=0, no
        // orderflow, flat momentum, no holder data) could stack 60+ pts from
        // cosmetics alone and land in S61+ "high confidence" — exactly the
        // false-promotion that fed the bleed. Confidence was already hardened
        // (missing-data penalty above) but the BAND is set by score, so a
        // no-liveness token still claimed S61+. Fix: a token with NO confirmed live
        // trading (no real orderflow AND no real movement — the same dead-data
        // signals the confidence block flags as "missing") is HARD-CAPPED to 60,
        // keeping it out of the S61+ high-conviction band. It can still trade in
        // S41-60 and below (Train-First: not a veto), it just cannot masquerade as
        // a top-tier setup on cosmetics. Any ONE real liveness signal lifts the cap.
        run {
            val hasRealOrderflow = buyPressurePct > 0.0
            val hasRealMovement  = momentum > 0.0
            val liveSignals = (if (hasRealOrderflow) 1 else 0) + (if (hasRealMovement) 1 else 0)
            // Zero confirmed live signals = pure cosmetics → cannot be S61+.
            if (liveSignals == 0 && shitScore > 60) {
                val before = shitScore
                shitScore = 60
                scoreReasons.add("livenesscap-${before - 60}")
                ErrorLogger.debug(TAG, "💩 S61_LIVENESS_CAP: ${symbol} | no observed orderflow or movement → score $before→60 (kept out of S61+)")
            }
        }

        // V5.9.1333 — TACTIC SWITCHER + PERSONALITY TUNE
        // The bucket's currently-chosen tactic shapes WHICH signal pattern
        // qualifies. If MOMENTUM is bleeding, the switcher rotates to
        // PULLBACK / REACCUMULATION / BREAKOUT — each applies a different
        // signal filter. NEVER disables the bucket, just changes the entry
        // criterion. Personality traits add a small bounded score-floor bias.
        run {
            // This candidate chooses its own setup. A lane-wide trial is not its strategy.
            val tactic = try { tokenState8077?.let {
                com.lifecyclebot.engine.learning.TacticSwitcher.tacticForToken8050(it, "SHITCOIN", shitScore)
            } } catch (_: Throwable) { null }
            val tacticDelta = when (tactic) {
                null -> 0
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.MOMENTUM -> 0
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.PULLBACK -> {
                    // Reward modest pullback entries (-3 to -8% from a recent high), penalize chase.
                    if (momentum in -8.0..-1.0) 8 else if (momentum > 5.0) -6 else 0
                }
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.REACCUMULATION -> {
                    // Reward sideways + buy pressure: |momentum|<3 and bp>=55.
                    if (kotlin.math.abs(momentum) < 3.0 && buyPressurePct >= 55.0) 8
                    else if (momentum > 10.0) -4 else 0
                }
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.BREAKOUT -> {
                    // Reward strong confirmed breakouts (mom>=8 AND bp>=60), penalize weak.
                    if (momentum >= 8.0 && buyPressurePct >= 60.0) 6
                    else if (momentum < 2.0) -6 else 0
                }
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.LAB_PROPOSED -> {
                    // V5.9.1334 — Lab-invented tactic. Pulls the bucket's best
                    // paper-proven strategy from LlmLabStore (or null if the lab
                    // has nothing ready). When a shape is found, gate the entry
                    // against the lab's entryScoreMin and reward a clean fit (+8);
                    // when the lab has nothing yet, fall through to MOMENTUM-shape
                    // semantics so the bucket continues to trade (Train-First).
                    val band = try { com.lifecyclebot.engine.LosingPatternMemory.scoreBand(shitScore) } catch (_: Throwable) { "" }
                    val labShape = try {
                        com.lifecyclebot.engine.learning.TacticSwitcher.labShapeFor("SHITCOIN", band)
                    } catch (_: Throwable) { null }
                    if (labShape != null) {
                        if (shitScore >= labShape.entryScoreMin) {
                            scoreReasons.add("lab:${labShape.strategyName.take(10)}")
                            8
                        } else 0
                    } else 0
                }
            }
            if (tacticDelta != 0) {
                shitScore = (shitScore + tacticDelta).coerceAtLeast(0)
                scoreReasons.add("tac:${tactic?.name?.take(4)}${if(tacticDelta>0)"+" else ""}$tacticDelta")
            }
        }
        // Personality score-floor bias (-2..+6 pts subtracted, never blocks):
        val personalityFloorBias = if (memeOnly) 0 else try {
            com.lifecyclebot.engine.PersonalityTraitMultipliers.scoreFloorBias()
        } catch (_: Throwable) { 0 }

        // Check thresholds
        // V5.9.801 — operator audit Fix A+B: hoist WR Recovery Quality Floor
        // into the sub-trader entry path. The Smart Entry Gate in
        // FinalDecisionGate is BYPASSED whenever this sub-trader emits its
        // own shouldEnter=true signal without re-running FDG (Moonshot
        // promotion, Express handoff, paper fallback paths). Enforcing the
        // floor here at the lane source guarantees no bypass: during
        // MODERATE/AGGRESSIVE WR recovery the lane MUST score above
        // WrRecoveryPartial.minScoreFloor() (45 / 30 respectively) on top
        // of its FluidLearningAI threshold. FLUID/OFF bands return 0 and
        // change nothing for healthy WR.
        // V5.0.7706 — pass the lane: SHITCOIN is a runner lane and 7693 exempted
        // runner lanes from the WR-recovery floor, but this call never said
        // which lane it was (5.0.7705: "WR_RECOVERY_SCORE_FLOOR: score=27<55").
        // superseded by V5.0.9727 (R194) — neither the bot's lifetime win rate nor the record of OTHER coins whose name looks alike
        // (theme_musk, theme_inu ...) refuses this coin or lowers its score: the floor above was exempt for this lane already, and
        // PATTERN_CATASTROPHIC_VETO refused a coin outright on fifteen strangers' closes. A good record may still lift the score.
        val gooseEdge = if (memeOnly) null else try { com.lifecyclebot.engine.PatternGoldenGoose.edge("", symbol) } catch (_: Throwable) { null }
        val gooseBias = com.lifecyclebot.engine.truth.LearntBars9515.groupNudge9727(gooseEdge?.scoreBias ?: 0)
        if (gooseBias != 0) {
            shitScore = (shitScore + gooseBias).coerceAtLeast(0)
            scoreReasons.add("goose${if (gooseBias >= 0) "+" else ""}$gooseBias")
        }
        var semanticEntrySizeMult4255 = 1.0
        if (!memeOnly) try {
            val semanticMcap = if (marketCapUsd.isFinite()) marketCapUsd.toLong() else 0L
            val liqBand4278 = when { liquidityUsd < 5_000.0 -> "MICRO"; liquidityUsd < 20_000.0 -> "THIN"; liquidityUsd < 75_000.0 -> "MID"; else -> "DEEP" }
            val holderBand4278 = when { topHolderPct >= 35.0 -> "TOP_HEAVY"; topHolderPct >= 20.0 -> "CONCENTRATED"; else -> "DISTRIBUTED" }
            val dnaKey4278 = "liq=$liqBand4278|holders=$holderBand4278|devHold=${devHoldPct.toInt()}|bundle=${bundlePct.toInt()}|platform=${launchPlatform.name}"
            val semanticSetup = "phase=${launchPlatform.name}|ema=unknown|rsi=0|liq=${liquidityUsd.toInt()}|mcap=$semanticMcap|score=$shitScore|source=${launchPlatform.name}|dna=$dnaKey4278"
            val semanticBias = com.lifecyclebot.engine.SemanticPatternGraph.entryDnaBias(
                setup = semanticSetup,
                lane = "SHITCOIN",
                deployer = devWallet.orEmpty(),
                source = launchPlatform.name,
                dnaKey = dnaKey4278,
                mode = if (isPaperMode) "PAPER" else "LIVE",
            )
            semanticEntrySizeMult4255 = semanticBias.sizeMult.coerceIn(0.92, 1.08)
            // V5.0.7112 — accept the graph's negative verdict too. Still soft:
            // a bounded score nudge, never a veto, and the score floors at 0.
            val semanticDelta9727 = com.lifecyclebot.engine.truth.LearntBars9515.groupNudge9727(semanticBias.scoreDelta)   // V5.0.9727 — similar coins' losses do not mark this one down
            if (semanticDelta9727 != 0) {
                shitScore = (shitScore + semanticDelta9727).coerceAtLeast(0)
                scoreReasons.add("sem+$semanticDelta9727")
            }
            if (semanticEntrySizeMult4255 != 1.0) {
                ErrorLogger.debug(TAG, "💩🧬 SHITCOIN_DNA_SEMANTIC_ENTRY_READBACK_4278: $symbol ${semanticBias.reason} score=$shitScore size×${semanticEntrySizeMult4255.fmt(2)}")
            }
        } catch (_: Throwable) { semanticEntrySizeMult4255 = 1.0 }
        val effectiveMinScore = com.lifecyclebot.engine.truth.LearntBars9515.scoreBar9515(minScore, personalityFloorBias)   // V5.0.9727 — as MOONSHOT since 9515: may lower the bar, never raise it
        val passesScore = shitScore >= effectiveMinScore
        val passesConf = shitConfidence >= minConf
        
        // V5.0.9893 (R910) — below the bar with the coin's own inputs still unread, and those inputs at their best would carry
        // it over: it waits for its next print (InputLanded9411 TAPE), it is not refused on what nobody measured yet.
        if ((!passesScore || !passesConf) && memeOnly) {
            val scorePot9893 = unreadScorePotential9893(bpRead9893, momentumRead9893,
                momentumRead9893 && momentum > 20.0 && control9893 == com.lifecyclebot.engine.truth.OwnTape9893.Control9893.UNREAD)
            val confPot9893 = unreadConfidencePotential9893(bpRead9893, momentumRead9893)
            val scoreCould = passesScore || com.lifecyclebot.engine.truth.OwnTape9893.waitsOnUnread9893(shitScore, effectiveMinScore, scorePot9893)
            val confCould = passesConf || com.lifecyclebot.engine.truth.OwnTape9893.waitsOnUnread9893(shitConfidence, minConf, confPot9893)
            if (scoreCould && confCould) return rejectSignal(com.lifecyclebot.engine.truth.OwnTape9893.waitReason9893("SHITCOIN",
                "score=${shitScore}/${effectiveMinScore}_conf=${shitConfidence}/${minConf}_prints=${ownTape9893?.prints ?: 0}"), mode, launchPlatform)
        }
        if (!passesScore || !passesConf) {
            val failTag = "THRESHOLD_FAIL"
            // V5.0.7948 — print the operator that actually holds for each pair (was always '<').
            val failReason7948 = com.lifecyclebot.engine.SpecialistExecution7948.thresholdFailReason7948(failTag, shitScore, effectiveMinScore, shitConfidence, minConf, "(base=$minScore)")
            try { ShitCoinDecisionMatrixReport.recordReject(failReason7948, mode.name, launchPlatform.name, isPaperMode) } catch (_: Throwable) {}
            return ShitCoinSignal(
                shouldEnter = false,
                positionSizeSol = 0.0,
                takeProfitPct = 0.0,
                stopLossPct = 0.0,
                confidence = shitConfidence,
                reason = failReason7948,
                mode = mode,
                isPaperMode = isPaperMode,
                launchPlatform = launchPlatform,
                riskLevel = riskLevel,
                socialScore = socialBonus,
                bundleWarning = bundleWarning,
                graduationImminent = graduationImminent,
                // V5.0.7948 — carry the real lane score so the native bridge reports
                // nativeScore=<score>, not the confidence fallback (score=4 conf=4).
                entryScore = shitScore,
            )
        }

        // V5.9.1189 — empirical S0-10 bleed guard.
        // V5.9.1206 — widen from S0-10 only to ANY proven ShitCoin danger
        // band. Runtime 5.0.3173 is now volume-correct (923/day) but WR is
        // still 7.7%; LosingPatternMemory reports SHITCOIN|S61+ and
        // SHITCOIN|S26-40 as 100% loss-rate death buckets too. Keeping only
        // S0-10 blocked lets the lane keep bleeding through higher-score
        // false positives. This is not a scanner choke; it only suppresses
        // lane×score bands with ≥8 losses, ≥20 decisive samples, ≥75% loss rate.
        val shitDanger = if (memeOnly) null else com.lifecyclebot.engine.LosingPatternMemory.stats("SHITCOIN", shitScore)
        // V5.9.1306 — only veto NET-NEGATIVE danger buckets. isDangerous is a pure
        // loss-RATE flag; a low-WR / huge-avg-win band is a WINNER, not a bleeder.
        // SHITCOIN|S26-40 ran 24L/7W (77% loss) yet +232% mean PnL — the 7 wins are
        // enormous. The old hard veto (shouldEnter=false) was KILLING that profitable
        // band purely for its loss rate, violating the doctrine's avg_win*WR >
        // avg_loss*(1-WR) test and 'soft-shape > veto'. A positive-mean danger bucket
        // is now allowed through (it keeps firing and the big wins carry it); only
        // proven net-negative danger buckets are still blocked here.
        // V5.9.1329 — ROOT FIX: statistical signal (danger bucket) must NOT
        // veto the candidate before FDG. Train-First doctrine: V3/FDG is
        // final authority. A negative-mean bucket with 2/20 wins is a SOFT
        // signal (-2.1% over 20 samples is noise + tiny edge), not a safety
        // failure. Set a flag for the size compute below to apply a 70%
        // reduction, log the soft-route, but let the function continue so
        // FDG sees the candidate.
        var dangerBucketSoftSize = 1.0
        if (shitDanger != null && shitDanger.isDangerous && shitDanger.meanPnl < 0.0) {
            val band = com.lifecyclebot.engine.LosingPatternMemory.scoreBand(shitScore)
            ErrorLogger.info(TAG, "💩🧯 SHITCOIN_DANGER_BUCKET_SOFT: $symbol | band=$band score=$shitScore losses=${shitDanger.losses} wins=${shitDanger.wins} mean=${"%+.1f".format(shitDanger.meanPnl)}% — reducing size 70%, routing via FDG")
            dangerBucketSoftSize = 0.3
            shitConfidence = (shitConfidence * 0.7).toInt().coerceAtLeast(10)
        }

        // V5.9.435 / V5.0.4231 — SCORE-EXPECTANCY SHAPER.
        // This is learned/statistical risk, not hard safety. Keep FDG as the
        // execution authority and convert net-negative buckets into bounded
        // recovery probes instead of zero-size lane amputation.
        var intelligenceGateSizeMult4231 = 1.0
        val scoreBucketShaped8770 = !memeOnly && com.lifecyclebot.engine.ScoreExpectancyTracker.shouldReject("SHITCOIN", shitScore)
        if (scoreBucketShaped8770) {
            val mean = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketMean("SHITCOIN", shitScore)
            val n = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketSamples("SHITCOIN", shitScore)
            intelligenceGateSizeMult4231 = minOf(intelligenceGateSizeMult4231, 0.35)
            shitConfidence = (shitConfidence * 0.85).toInt().coerceAtLeast(10)
            scoreReasons.add("expectSoft")
            ErrorLogger.info(TAG, "💩📉 SHITCOIN_EXPECTANCY_SOFT_SHAPE_4231: $symbol | score=$shitScore | " +
                "bucket μ=${"%+.1f".format(mean ?: 0.0)}% over n=$n trades — size×0.35, routing via FDG")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // ═══════════════════════════════════════════════════════════════════
        // V5.9.230 — INTELLIGENCE GATE: MetaCognition + Education + Symbolic + BehaviorAI
        // All four sentient layers now guard ShitCoin entries, matching V3 quality path.
        // ═══════════════════════════════════════════════════════════════════

        // 1. BehaviorAI tilt protection — V5.0.4231 soft-shapes instead of hard veto.
        try {
            if (com.lifecyclebot.v3.scoring.BehaviorAI.isTiltProtectionActive()) {
                intelligenceGateSizeMult4231 = minOf(intelligenceGateSizeMult4231, 0.35)
                if (!memeOnly) shitConfidence = (shitConfidence * 0.85).toInt().coerceAtLeast(10)
                scoreReasons.add("tiltSoft")
                ErrorLogger.info(TAG, "💩🧠 SHITCOIN_TILT_SOFT_SHAPE_4231: BehaviorAI tilt active — size×0.35, routing via FDG")
            }
        } catch (_: Exception) {}

        // 2. SymbolicExitReasoner — pre-entry market health check
        try {
            val symSnap = com.lifecyclebot.engine.SymbolicExitReasoner.getSignalSnapshot(symbol, mint)
            val urgencySignals = listOfNotNull(
                symSnap["BehaviorTilt"], symSnap["CrossRegime"],
                symSnap["Fragility"], symSnap["PortfolioHeat"],
            )
            val avgUrgency = if (urgencySignals.isNotEmpty()) urgencySignals.average() else 0.0
            if (avgUrgency > 0.78) {
                val symbolicMult4231 = if (avgUrgency > 0.90) 0.35 else 0.45
                intelligenceGateSizeMult4231 = minOf(intelligenceGateSizeMult4231, symbolicMult4231)
                if (!memeOnly) shitConfidence = (shitConfidence * 0.90).toInt().coerceAtLeast(10)
                scoreReasons.add("symbolicSoft")
                ErrorLogger.info(TAG, "💩🔮 SHITCOIN_SYMBOLIC_SOFT_SHAPE_4231: exitUrgency=${avgUrgency.fmt(2)} — size×${symbolicMult4231.fmt(2)}, routing via FDG")
            }
        } catch (_: Exception) {}

        // 3. MetaCognitionAI — trust multiplier on confidence
        if (!memeOnly) try {
            val metaPerf = com.lifecyclebot.v3.scoring.MetaCognitionAI.getAllLayerPerformance()
            val shitLayer = metaPerf[com.lifecyclebot.v3.scoring.MetaCognitionAI.AILayer.SHITCOIN_TRADER]
            val metaTrust = shitLayer?.trustMultiplier ?: 1.0
            val clampedTrust = metaTrust.coerceIn(0.75, 1.30)
            shitConfidence = (shitConfidence * clampedTrust).toInt().coerceIn(0, 100)
            ErrorLogger.debug(TAG, "💩 META trust=${clampedTrust.fmt(2)}x → conf=$shitConfidence%")
        } catch (_: Exception) {}

        // 4. EducationSubLayerAI — score/size shaping, never hard mute.
        // V5.0.4225: MUTE/SOFT_PENALTY used to return shouldEnter=false after
        // 70% progress, amputating ShitCoin's highest-throughput sample stream.
        // Keep the learned warning, but turn it into a bounded probe multiplier.
        var eduSizeMult = 1.0
        if (!memeOnly) try {
            val eduProgress = FluidLearningAI.getLearningProgress()
            val (boostedScore, mult, status) = com.lifecyclebot.v3.scoring.EducationSubLayerAI.applyMuteBoost("SHITCOIN_TRADER", shitScore)
            if (eduProgress >= 0.70 && (status == "MUTE" || status == "SOFT_PENALTY")) {
                eduSizeMult = if (status == "MUTE") 0.35 else 0.65
                shitScore = maxOf((shitScore * 0.70).toInt(), boostedScore.coerceAtLeast(0))
                ErrorLogger.warn(TAG, "💩 EDU_MUTED_SOFT_SHAPE_4225: status=$status ×${mult.fmt(2)} → size×$eduSizeMult score=$shitScore")
            } else {
                shitScore = boostedScore.coerceAtLeast(0)
                ErrorLogger.debug(TAG, "💩 EDU gate=$status ×${mult.fmt(2)} → score=$shitScore (progress=${(eduProgress*100).toInt()}%)")
            }
        } catch (_: Exception) {}

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.927 — HARVARD BRAIN PATTERN MEMORY (FIRST 9-LANE CONSUMER).
        //
        // Operator deep-audit finding: EducationSubLayerAI.approvalBoostFor()
        // has been silently learning win/loss patterns from every lane's
        // outcomes (via recordTradeOutcomeAcrossAllLayers) — but only
        // UnifiedScorer.kt read the wisdom back. The 9 dedicated trader
        // lanes have been re-deciding from base scoring every time, while
        // the Harvard brain held the cross-trade memory and never got
        // queried.
        //
        // This is Pass 1 of the wiring fix: build a Map<String, Int> sig
        // from ShitCoin's bullish features, ask Harvard's pattern memory
        // whether similar sigs have historically won, apply the [-4, +10]
        // nudge. Also feed sig back via recordEntryScores so the Harvard
        // brain learns from ShitCoin entries the same way it learns from
        // UnifiedScorer entries.
        //
        // Fail-open per FDG doctrine #86: any error → 0 nudge, no veto.
        // Bounded soft-shape: nudge in [-4, +10] (Harvard's own clamp).
        // ═══════════════════════════════════════════════════════════════════
        try {
            val harvardSig = mapOf(
                "SHITCOIN_TRADER"   to shitScore.coerceIn(0, 100),
                "LIQUIDITY"         to liqScore,
                "BUY_PRESSURE"      to buyScore,
                "MOMENTUM"          to momentumScore,
                "AGE"               to ageScore,
                "PLATFORM"          to platformScore,
                "SOCIAL"            to socialBonus,
                "DEXBONUS"          to dexBonus,
                "HOLDERS"           to holderScore,
            ).filterValues { it > 0 }  // approvalBoostFor only counts entries ≥ APPROVAL_BULLISH_THRESHOLD anyway

            val (harvardNudge, harvardReason) = com.lifecyclebot.v3.scoring.EducationSubLayerAI.approvalBoostFor(harvardSig)
            if (!memeOnly && harvardNudge != 0) {
                shitScore = (shitScore + harvardNudge).coerceAtLeast(0)
                ErrorLogger.debug(TAG, "🎓 HARVARD PATTERN MEMORY: nudge=${if (harvardNudge >= 0) "+" else ""}$harvardNudge | $harvardReason → score=$shitScore")
            }
            // Feed the sig back so Harvard learns from ShitCoin entries — symmetric with UnifiedScorer.
            // recordEntryScores expects List<ScoreComponent> (not Map). Convert the same sig.
            val harvardComponents = harvardSig.map { (k, v) ->
                ScoreComponent(name = k, value = v, reason = "shitcoin_harvard")
            }
            if (recordEducationScores) {
                com.lifecyclebot.v3.scoring.EducationSubLayerAI.recordEntryScores(mint, harvardComponents)
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // POSITION SIZING - V5.6: DYNAMIC scaling with wallet balance
        // 
        // Problem: User had 12 SOL but shitcoin was taking tiny 0.05 SOL entries
        // Solution: Scale position with balance
        //   1 SOL wallet  → 0.05 SOL base
        //   5 SOL wallet  → 0.10 SOL (2% = 0.10)
        //   10 SOL wallet → 0.20 SOL (2% = 0.20)
        //   20 SOL wallet → 0.30 SOL (capped)
        // ═══════════════════════════════════════════════════════════════════
        
        val currentBalance = getCurrentBalance()
        val walletBasedSize = currentBalance * WALLET_SCALE_FACTOR
        var positionSol = maxOf(BASE_POSITION_SOL, walletBasedSize)
        // V5.0.4324 — consume cache-only UltimateEdgeEngine lane card.
        // No refresh/enqueue here: entry hot path only reads the latest background
        // card built from open/close fanout. This keeps edge coordination useful
        // without introducing scanner/FDG/executor API calls or hard gates.
        var ultimateEdgeSizeMult4324 = 1.0
        if (!memeOnly) try {
            val edgeCard4324 = com.lifecyclebot.engine.UltimateEdgeEngine.cached(mint, "SHITCOIN")
            if (edgeCard4324 != null) {
                // V5.0.7112 — accept the graph's negative verdict too.
                val edgeBias4324 = edgeCard4324.scoreBias.coerceIn(-5, 5)
                if (edgeBias4324 != 0) {
                    shitScore = (shitScore + edgeBias4324).coerceAtLeast(0)
                    scoreReasons.add(if (edgeBias4324 > 0) "uee+$edgeBias4324" else "uee$edgeBias4324")
                }
                ultimateEdgeSizeMult4324 = edgeCard4324.sizeMult.coerceIn(0.90, 1.08)
                if (ultimateEdgeSizeMult4324 != 1.0) {
                    ErrorLogger.debug(TAG, "💩🧠 ULTIMATE_EDGE_SHITCOIN_CACHE_SHAPE_4324: $symbol score+$edgeBias4324 size×${ultimateEdgeSizeMult4324.fmt(3)} ${edgeCard4324.semanticReason.take(90)}")
                }
            }
        } catch (_: Throwable) { ultimateEdgeSizeMult4324 = 1.0 }
        var arbDeckSizeMult4334 = 1.0
        try {
            val arb4334 = com.lifecyclebot.v3.arb.ArbScannerAI.cachedOpportunity(mint)
            if (arb4334 != null) {
                val scoreBoost4334 = (arb4334.score / 25).coerceIn(1, 4)
                shitScore = (shitScore + scoreBoost4334).coerceAtLeast(0)
                arbDeckSizeMult4334 = when (arb4334.band) {
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_STANDARD -> 1.08
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_MICRO -> 1.04
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_FAST_EXIT_ONLY -> 1.03
                    else -> 1.0
                }
                scoreReasons.add("arb${arb4334.arbType}+$scoreBoost4334")
                ErrorLogger.debug(TAG, "💩⚖️ SHITCOIN_ARB_DECK_CACHE_SHAPE_4334: $symbol ${arb4334.arbType}/${arb4334.band} score+$scoreBoost4334 size×${arbDeckSizeMult4334.fmt(2)}")
            }
        } catch (_: Throwable) { arbDeckSizeMult4334 = 1.0 }
        // V5.9.1329 / V5.0.4231 — apply learned soft-size multipliers.
        // V5.0.8770 — one bounded learned shape (SizeShape8770), not a floored product of sequential multipliers.
        positionSol = (positionSol * com.lifecyclebot.engine.SizeShape8770.bounded8770(
            dangerBucketSoftSize * intelligenceGateSizeMult4231 * semanticEntrySizeMult4255 * ultimateEdgeSizeMult4324 * arbDeckSizeMult4334)).coerceAtLeast(0.01)
        if (pausedRecoveryProbe4314) {
            positionSol *= 0.35
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHITCOIN_DAILY_LOSS_RECOVERY_PROBE_4314") } catch (_: Throwable) {}
        }
        
        // Scale by confidence
        val confScale = shitConfidence / 100.0
        positionSol *= (0.6 + confScale * 0.8)  // 60-140% of base
        
        // Risk level caps (V5.6: scale caps with wallet too)
        val riskCap = riskLevel.maxPosition * (1 + currentBalance * 0.01).coerceIn(1.0, 2.0)
        positionSol = positionSol.coerceAtMost(riskCap)
        
        // Compounding bonus (conservative for shitcoins)
        if (COMPOUNDING_ENABLED) {
            val balance = getCurrentBalance()
            if (balance > 0) {
                val compoundBonus = balance * COMPOUNDING_RATIO * confScale
                positionSol += compoundBonus.coerceAtMost(0.05)  // Max 0.05 SOL from compounding
            }
        }
        
        // Cap at max
        positionSol = positionSol.coerceIn(0.02, MAX_POSITION_SOL)

        // V5.9.990 — BehaviorAI wire-in (Doctrine #86 bounded soft-shape, fail-open).
        // ShitCoin was one of three meme lanes silently skipping BehaviorAI's
        // sizing + min-quality-grade signals while every other V3 lane consumed
        // them. Loss-streak / overtrading detection now feeds back into ShitCoin
        // sizing too. Shitcoin score scale 0-100 mapped to grade:
        //   80+ = A, 65+ = B, 50+ = C, else D (lower bar than Quality because
        //   shitcoins are higher-risk lower-bar entries by design).
        var shitBehaviorSizeMult = 1.0
        var shitBehaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            shitBehaviorSizeMult = rawSize.coerceIn(0.5, if (memeOnly) 1.0 else 1.5)
            val inferredGrade = when {
                shitScore >= 80 -> "A"
                shitScore >= 65 -> "B"
                shitScore >= 50 -> "C"
                else -> "D"
            }
            val minGrade = com.lifecyclebot.v3.scoring.BehaviorAI.getMinQualityGrade()
            val order = mapOf("A" to 5, "B" to 4, "C" to 3, "D" to 2, "F" to 1)
            val candRank = order[inferredGrade] ?: 3
            val minRank  = order[minGrade.uppercase()] ?: 3
            if (candRank < minRank) shitBehaviorGradeMult = 0.7
        } catch (_: Throwable) { /* fail-open */ }
        positionSol *= (shitBehaviorSizeMult * shitBehaviorGradeMult * eduSizeMult)
        positionSol = positionSol.coerceIn(0.02, MAX_POSITION_SOL)

        // V5.9.1455 — CALIBRATION SIZE SHAPE (parity with Quality/BlueChip/Manip/etc).
        // ShitCoin had shouldReject (binary skip below the reject-mean floor) but NOT
        // the graduated calibrationSizeMult. So a band that was net-negative yet not
        // bad enough to skip (e.g. -5%..-12% mean) still deployed FULL size — the
        // exact leak behind SHITCOIN EV=-17.42%/trade in 5.0.3456. This trims (never
        // vetoes; FDG stays final) by this band's rolling mean PnL: -8%..0%→×0.70,
        // -15%..-8%→×0.45, <-15%→×0.25. Healthy/positive bands and bands under
        // MIN_SAMPLES are untouched (returns 1.0), so the winning S26-40 band keeps
        // full size while the anti-predictive S61+ band gets heavily trimmed.
        if (!memeOnly) try {
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult("SHITCOIN", shitScore)
            // V5.0.8770 — code audit (learning 3): the same score bucket already shaped this size above (shouldReject); it
            // is read once, not twice.
            if (calMult.isFinite() && calMult < 1.0 && !scoreBucketShaped8770) {
                positionSol *= calMult
                positionSol = positionSol.coerceAtLeast(0.02)
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // V4.20: Apply AutoCompoundEngine global size multiplier
        // This multiplier grows as the compound pool accumulates from winning trades
        val globalMultiplier = if (memeOnly) 1.0 else AutoCompoundEngine.getSizeMultiplier()
        if (globalMultiplier > 1.0) {
            positionSol *= globalMultiplier
            positionSol = positionSol.coerceAtMost(MAX_POSITION_SOL * 1.5) // Cap overshoot
            ErrorLogger.debug(TAG, "💩 GLOBAL COMPOUND BOOST: ${globalMultiplier.fmt(2)}x → pos=${positionSol.fmt(4)}SOL")
        }
        
        // Get fluid take profit and stop loss
        val takeProfitPct = getFluidTakeProfit()
        val baseStopLoss = getFluidStopLoss()
        
        // Bundle trades get tighter stops (70% of normal)
        val effectiveStopLoss = if (bundleWarning) {
            baseStopLoss * 0.7  // Tighter stop for bundles
        } else {
            baseStopLoss
        }
        
        ErrorLogger.info(TAG, "💩 SHITCOIN QUALIFIED: $symbol | " +
            "${launchPlatform.emoji} ${launchPlatform.displayName} | " +
            "score=$shitScore conf=$shitConfidence% | " +
            "risk=${riskLevel.emoji}${riskLevel.name} | " +
            "mcap=\$${(marketCapUsd/1_000).fmt(1)}K | " +
            "size=${positionSol.fmt(4)} SOL | " +
            "TP=${takeProfitPct.fmt(0)}% SL=${effectiveStopLoss.toInt()}%")
        try { ShitCoinDecisionMatrixReport.recordAccepted(scoreReasons.joinToString(","), shitScore, shitConfidence, mode.name, launchPlatform.name, isPaperMode, positionSol) } catch (_: Throwable) {}
        
        // V5.0.6445 LANE TRADER WIRE-THROUGH — ShitCoin sizing routed
        // through the canonical TraderSizingBridge6444 for lane-cap parity.
        val shitCoinProposal9320 = try {
            // V5.0.7231 §P0_LIVE_SIZING_WALLET_PROXY_AT_SOURCE
            val walletSolProxy = if (isPaperMode) {
                com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol().coerceAtLeast(0.0)
            } else {
                val cached = try { com.lifecyclebot.engine.WalletManager.cachedSolBalance() } catch (_: Throwable) { 0.0 }
                val status = try { com.lifecyclebot.engine.BotService.status.walletSol } catch (_: Throwable) { 0.0 }
                // V5.0.7789 — LIVE_WALLET_AUTHORITY_6686 wins; cache is fallback only.
                (if (status.isFinite() && status > 0.0) status else cached).coerceAtLeast(0.0)
            }
            com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.resolve(mint, "SHITCOIN", isPaperMode, resolvedMint = mint) {
                com.lifecyclebot.engine.truth.TraderSizingBridge6444.resolveForLane(
                    laneName = "SHITCOIN", requestedSol = positionSol, walletSol = walletSolProxy,
                    paperMode = isPaperMode, mintForSeal = mint,
                )
            }
        } catch (_: Throwable) { com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Proposal(positionSol, null) }
        val _shitCoinFinalSol = shitCoinProposal9320.amountSol
        return ShitCoinSignal(
            shouldEnter = true,
            positionSizeSol = _shitCoinFinalSol,
            sizingReceipt9320 = shitCoinProposal9320.receipt,
            takeProfitPct = takeProfitPct,
            stopLossPct = effectiveStopLoss,
            confidence = shitConfidence,
            reason = "QUALIFIED: ${scoreReasons.joinToString(" ")}",
            mode = mode,
            isPaperMode = isPaperMode,
            launchPlatform = launchPlatform,
            riskLevel = riskLevel,
            socialScore = socialBonus,
            bundleWarning = bundleWarning,
            graduationImminent = graduationImminent,
            entryScore = shitScore,
        )
    }
    
    private fun rejectSignal(reason: String, mode: ShitCoinMode, platform: LaunchPlatform): ShitCoinSignal {
        try { ShitCoinDecisionMatrixReport.recordReject(reason, mode.name, platform.name, isPaperMode) } catch (_: Throwable) {}
        return ShitCoinSignal(
            shouldEnter = false,
            positionSizeSol = 0.0,
            takeProfitPct = 0.0,
            stopLossPct = 0.0,
            confidence = 0,
            reason = reason,
            mode = mode,
            isPaperMode = isPaperMode,
            launchPlatform = platform,
            riskLevel = RiskLevel.EXTREME,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // EXIT CHECKING
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val PARTIAL_TAKE_LADDER_8527 = doubleArrayOf(20.0, 50.0, 100.0, 300.0, 1000.0, 3000.0, 10000.0)

    fun checkExit(mint: String, currentPrice: Double, isPaper: Boolean = isPaperMode): ExitSignal {
        val exitPositions7858 = if (isPaper) paperPositions else livePositions
        val pos = synchronized(exitPositions7858) { exitPositions7858[mint] } ?: return ExitSignal.HOLD

        val pnlVerdict = com.lifecyclebot.engine.OpenPnlSanity.inspect(entryPrice = pos.entryPrice, currentPrice = currentPrice, context = "ShitCoinTraderAI.checkExit/${pos.symbol}/${mint.take(8)}")
        if (!pnlVerdict.ok) return ExitSignal.HOLD
        // V5.9.392 — stash latest trusted price for unified open-positions card.
        pos.lastSeenPrice = currentPrice
        
        val pnlPct = pnlVerdict.pnlPct
        val holdMinutes = (System.currentTimeMillis() - pos.entryTime) / 60000

        // Record the first-minute path too: settlement is not a reason to miss an early runner.
        if (pnlPct > pos.peakPnlPct) pos.peakPnlPct = pnlPct
        val holdSeconds = (System.currentTimeMillis() - pos.entryTime) / 1000
        if (holdSeconds < 60) {
            if (pnlPct <= -15.0) {
                ErrorLogger.info(TAG, "💩⚡ EARLY-DEATH HARD-FLOOR: ${pos.symbol} | ${pnlPct.fmt(1)}% in ${holdSeconds}s (past -15% floor)")
                return ExitSignal.STOP_LOSS
            }
            // Only a never-green entry's ordinary loss gets settlement room.
            // Positive profit rungs and protection of an already observed winner remain active.
            if (pnlPct <= 0.0 && pos.peakPnlPct <= 0.0) return ExitSignal.HOLD
        }

        // Existing never-green weakness policy, evaluated after settlement. This is a policy,
        // not a proven counterfactual return: unordered MFE/MAE cannot establish what a tighter stop earned.
        // The first-minute path above now records real upside instead of falsely labelling it never-green.
        run {
            val ageSec = holdSeconds
            // V5.9.1571 — tuning-only WR recovery. Current tuning screenshot:
            // SHITCOIN_STOP_LOSS n=121 μ=-39.6%, SHITCOIN lane WR≈18%, and
            // SHITCOIN S61+ danger bucket mean≈-14%. Waiting 45s/-5 lets too many
            // never-green entries slide into hard-floor/gap-through losses. Cut the
            // no-MFE thesis earlier. Any token that printed even +0.1% MFE keeps the
            // normal breather/runner rules; unconditional -15% floor unchanged.
            // V5.0.8555 §LANE_SWEEP — PAPER (until proven): -3.5 % after 30 s sits inside the 2.5-5 % round trip + noise
            // (FieldManual8392: a stop never inside the round trip); paper cuts a never-green entry at -8 % after 90 s.
            val (ngSec8555, ngPct8555) = neverGreenCut8555()
            if (ageSec >= ngSec8555 && pos.peakPnlPct <= 0.0 && pnlPct < ngPct8555) {
                ErrorLogger.info(TAG, "💩⏱️ EARLY-WEAKNESS EXIT: ${pos.symbol} | " +
                    "never green by ${ageSec}s (peak ${pos.peakPnlPct.fmt(1)}%, now ${pnlPct.fmt(1)}%) — cutting dead entry")
                return ExitSignal.STOP_LOSS
            }
        }

        // V5.9.438 — HARD PEAK-DRAWDOWN LOCK. Runs BEFORE every other
        // gate so nothing below can keep a catastrophic bag open.
        // Reported: Kenny moonshot peaked +326%, lock computed at +314%,
        // position stayed open all the way down to +108% because the
        // partial-take return short-circuited the floor check.
        if (if (com.lifecyclebot.engine.ExitStyle9175.slides9175(mint)) com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(pos.peakPnlPct, pnlPct, "") else com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(pos.peakPnlPct, pnlPct, "SHITCOIN")) { // V5.0.7385 lane-aware; V5.0.9175 a sliding position locks on the general curve
            ErrorLogger.warn(TAG, "💩🔒🛑 PEAK-DRAWDOWN LOCK: ${pos.symbol} | " +
                "peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}% " +
                "(gave back ≥${(com.lifecyclebot.engine.PeakDrawdownLock.DRAWDOWN_TRIGGER_FRAC * 100).toInt()}% of peak)")
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.1433 — ABSOLUTE MFE PROFIT-FLOOR BACKSTOP (runner protection).
        // Once this position has banked a real MFE, never let it round-trip below
        // the ratcheted positive floor (e.g. MFE>=+75% can never realize red).
        // Tightening-only; the -15% hard floor and give-back lock remain.
        if (com.lifecyclebot.engine.PeakDrawdownLock.shouldFloorLock(pos.peakPnlPct, pnlPct)) {
            ErrorLogger.warn(TAG, "💩🔒 MFE_PROFIT_FLOOR: ${pos.symbol} | " +
                "peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}% " +
                "(floor +${com.lifecyclebot.engine.PeakDrawdownLock.mfeProfitFloorPct(pos.peakPnlPct)?.toInt() ?: 0}% — locking banked gain)")
            return ExitSignal.TRAILING_STOP
        }

        // The promoted runner uses the same price-based trail as the shared exit stack.
        if (currentPrice > pos.highWaterMark) {
            pos.highWaterMark = currentPrice
            val dynamicTrailPct = FluidLearningAI.fluidTrailPct(pnlPct)
            pos.trailingStop = currentPrice * (1 - dynamicTrailPct / 100)
        }
        if (com.lifecyclebot.engine.RunnerExitProfile7277.runnerExits8468("SHITCOIN", pos.peakPnlPct) && !com.lifecyclebot.engine.ExitStyle9175.slides9175(mint)) {   // V5.0.9175
            val level = com.lifecyclebot.engine.RunnerTrail8419.exitLevelPct8419(pos.peakPnlPct, Double.NaN)
            if (level.isFinite()) pos.trailingStop = pos.entryPrice * (1.0 + level / 100.0)
        }
        
        // ═══════════════════════════════════════════════════════════════════════════
        // V4.1.3: MOONSHOT EXIT STRATEGY + ULTRA-FAST RUG DETECTION
        // 
        // NO HARD CAPS! Let runners run with trailing stops and partial takes.
        // 
        // Strategy: Take 25% at each milestone, let 75% ride with trailing stop
        //   - First TP at fluid target (25-100%): PARTIAL TAKE 25%
        //   - Then let it ride with trailing stop
        //   - Trailing stop tightens as profits grow (lock in gains)
        //   - NO MAX TP - can ride to 1000x, 10000x, or beyond!
        // 
        // V4.1.3: ULTRA-FAST RUG DETECTION
        //   - Uses UltraFastRugDetectorAI for real-time monitoring
        //   - EMA crosses, RSI, support/resistance analysis
        //   - Instant exit on rug signals
        // ═══════════════════════════════════════════════════════════════════════════
        
        // ─── EXIT CONDITIONS (Priority order) ───
        
        // 0. ULTRA-FAST RUG CHECK (runs first, every update)
        val rugSignal = UltraFastRugDetectorAI.checkForRug(
            mint = mint,
            currentPrice = currentPrice,
            currentLiquidity = pos.liquidityUsd,  // Use last known
            currentHolders = 0,  // Will be updated by scanner
            recentCandles = null,
        )
        
        if (rugSignal.shouldExit && rugSignal.urgency == UltraFastRugDetectorAI.ExitUrgency.INSTANT) {
            ErrorLogger.warn(TAG, "💀💨 ULTRA-FAST RUG EXIT: ${pos.symbol} | ${rugSignal.reason}")
            return ExitSignal.RUG_DETECTED
        }
        
        // Log technical signals if any
        if (rugSignal.technicalSignals.isNotEmpty()) {
            val techSummary = rugSignal.technicalSignals.joinToString(" | ") { 
                "${it.type}: ${it.interpretation}" 
            }
            ErrorLogger.debug(TAG, "📊 TECHNICALS ${pos.symbol}: $techSummary")
        }
        
        // V5.2 FIX: HARD FLOOR STOP - ABSOLUTE MAXIMUM LOSS
        // V5.9.989: -20 → -15 (operator standing instruction: "Hard floor
        // stop-loss at -15% must remain unconditional for all open positions").
        // Pre-V5.9.989: ShitCoin alone allowed positions to drag to -20%
        // before forced exit, inconsistent with the rest of the meme stack
        // (Moonshot -15, Express -15) and a violation of the doctrine.
        // BotService global watchdog still backstops at -15% (RAPID_HARD_FLOOR_STOP)
        // but lane-local floor is the canonical authority and must match.
        val HARD_FLOOR_STOP_PCT = -15.0
        if (pnlPct <= HARD_FLOOR_STOP_PCT) {
            ErrorLogger.warn(TAG, "💩🛑 HARD FLOOR: ${pos.symbol} | ${pnlPct.toInt()}% - EMERGENCY EXIT!")
            return ExitSignal.STOP_LOSS
        }
        
        // 1. RUG DETECTED - Price dropped >50% in <5 mins (backup check)
        if (holdMinutes < 5 && pnlPct < -50) {
            ErrorLogger.warn(TAG, "💩💀 RUG DETECTED: ${pos.symbol} | ${pnlPct.toInt()}% in ${holdMinutes}min")
            return ExitSignal.RUG_DETECTED
        }
        
        // 2. HIT STOP LOSS
        // V5.9.1242 — EARLY-HOLD BREATHING. Tuning Console (5.0.3208): SHITCOIN
        // stops out 92:1 vs take-profit (STOP_LOSS n=92 μ=-15.4% vs TAKE_PROFIT
        // n=1 μ=+1405%), while the lane's winner band S40-49 means +76%. The
        // lane stop is only -6%(mature)/-8%(bootstrap) — far too tight for a
        // lane whose payoff is fat-tailed; it cut survivable dips before they
        // ran. Every REAL rug path is checked ABOVE this gate and stays active:
        // <60s early-death, peak-drawdown lock, ultra-fast rug, the
        // UNCONDITIONAL -15% hard floor, and the <5min/-50% rug check. So in
        // the first 8 minutes we let a tight (>-10%) fluid stop breathe and
        // rely on those rug/hard-floor backstops; after 8min the normal lane
        // stop resumes. Only WIDENS within the early window — -15% hard floor
        // (checked above, unconditional) is untouched.
        val effectiveStop = pos.stopLossPct
        val shitBreather = holdMinutes <= 8 && effectiveStop > -10.0
        if (!shitBreather && pnlPct <= effectiveStop) {
            ErrorLogger.info(TAG, "💩🛑 SL HIT: ${pos.symbol} | ${pnlPct.fmt(1)}%")
            return ExitSignal.STOP_LOSS
        }
        
        // V5.9.163 — LADDERED PARTIAL TAKES (same engine as Moonshot).
        // Walk the ladder. Each rung fires ONE partial sell.
        // (Peak update moved to top of checkExit in V5.9.438.)
        val rungs = PARTIAL_TAKE_LADDER_8527
        if (pos.partialRungsTaken < rungs.size && pnlPct >= rungs[pos.partialRungsTaken]) {
            val hitRung = rungs[pos.partialRungsTaken]
            val proposedRung = pos.partialRungsTaken + 1
            ErrorLogger.info(TAG, "💩💰 LADDER PARTIAL #$proposedRung: ${pos.symbol} | " +
                "hit +${hitRung.toInt()}% (now +${pnlPct.fmt(1)}%) — locking a slice, rest rides")
            return ExitSignal.PARTIAL_TAKE
        }

        // V5.9.169 — continuous fluid profit floor (shared engine).
        val _holdSec = (System.currentTimeMillis() - pos.entryTime) / 1000.0  // V5.9.835
        val profitFloor = com.lifecyclebot.engine.ExitStyle9175.floor9175(mint, FluidLearningAI.fluidProfitFloor(pos.peakPnlPct, holdSeconds = _holdSec, lane = "SHITCOIN"), pos.peakPnlPct, _holdSec, "SHITCOIN")   // V5.0.9175
        if (pnlPct < profitFloor) {
            ErrorLogger.info(TAG, "💩🔒 FLOOR LOCK: ${pos.symbol} | peak +${pos.peakPnlPct.toInt()}% → now +${pnlPct.fmt(1)}% < floor +${profitFloor.toInt()}%")
            return ExitSignal.TRAILING_STOP
        }

        // V5.0.9787 (R251) — OWN-TAPE GATE: a flat coin is cut when its own last 60 s show no buyer and money leaving (was: past closes' average at the same hold time).
        if (com.lifecyclebot.engine.OutcomeGates.earlyExitOnOwnTape(mint, pnlPct)) {
            ErrorLogger.info(TAG, "💩🧠 OWN-TAPE EARLY EXIT: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min — no buyer in its last 60 s, money leaving")
            return ExitSignal.TIME_EXIT
        }

        // 4. TRAILING STOP - The moonshot catcher!
        // V5.5: Activate from entry (not after 15% profit) — stop trails from open price.
        // Prevents giving back gains that were never locked. Fires any time price
        // falls below the trailing level, which starts at the SL and rises with HWM.
        // V5.9.1413 — TRAIL-STOP EARLY BREATHER (parity with shitBreather SL gate).
        // The trailing stop initialises at entryPrice*(1-|SL|/100); paper entry
        // slippage can open price BELOW that level, tripping an instant ~-10.7%
        // TRAILING_STOP before the position settles. The recent-outcomes screen
        // (5.0.3412) was flooded with SHITCOIN -10.7%/-10.2% trail exits in the
        // first minutes. Mirror the SL breather: in the first 8min, while we
        // have never recorded a real peak (HWM ~= entry, no winner to protect),
        // suppress the trailing-stop exit and rely on the rug/hard-floor/-50%
        // backstops checked above. Once a real peak exists OR after 8min, the
        // trailing stop resumes immediately so genuine give-back is still cut.
        val trailHasRealPeak = pos.highWaterMark > pos.entryPrice * 1.03  // +3% peak banked
        val trailBreather = holdMinutes <= 8 && !trailHasRealPeak
        if (!trailBreather && currentPrice <= pos.trailingStop) {
            val fromPeak = ((pos.highWaterMark - currentPrice) / pos.highWaterMark * 100)
            val totalGain = pnlPct
            ErrorLogger.info(TAG, "💩🚀 TRAIL EXIT: ${pos.symbol} | +${totalGain.fmt(1)}% (peak was +${((pos.highWaterMark - pos.entryPrice) / pos.entryPrice * 100).fmt(1)}%)")
            return ExitSignal.TRAILING_STOP
        }
        
        // 5. V5.9.293: TIME-BASED EXIT — give tokens room to breathe.
        // Meme coins routinely wick -3 to -5% on entry before the real move.
        // Cutting at -3%@6min was creating a waterfall of noise losses that
        // destroyed win rate without preventing real losers (SL handles -7%).
        //
        //   < -5%  at  7min → meaningful loss, recovery unlikely
        //   < -6%  at  5min → deep loss, emergency cut
        //   < -0.5% at 35min → flat/small-loss extended cap
        //
        // V5.9.437 — TIME_EXIT winner-extension: when TIME_EXIT has proven
        // net-losing for this lane AND we're currently in profit, extend
        // the 35min cap by 50% so winners get more runway. Never extends
        // the loss-side branches.
        val timeExitMaxMult = com.lifecyclebot.engine.OutcomeGates.timeExitExtensionMult(mint, pnlPct)
        // V5.0.4160 — Scratch-streak butterfly sweep. If SHITCOIN has logged
        // ≥4 consecutive scratches, double the 60-min flat-cap so trades get
        // a chance to actually find direction instead of being chopped at the
        // ceiling. Self-resets on any clear win or loss.
        // V5.0.9799 (R261) — the lane's scratch streak (other coins' closes) no longer doubles this coin's flat cap: banned average.
        val scratchMult4160 = 1.0
        // V5.0.8555 — PAPER (until proven): -5 % / -6 % time cuts sit inside cost + noise; paper cuts at -10 % after 10 min
        // V5.0.9155 — LIVE takes the paper cuts too (was 7 min / -5 %, 5 min / -6 %: inside the round trip + noise)
        val timeExitEarlyBad  = holdMinutes >= 10 && pnlPct < -10.0
        val timeExitDeepLoss  = holdMinutes >= 10 && pnlPct < -10.0
        // V5.9.618 — WR-killer relaxation: was 35min/-0.5% which converted ~30-40%
        // of would-be small winners into locked-in small losses (memes routinely chop
        // -2% to +5% for 30-40min before the real move). Relaxed to 60min/-3% so the
        // flat cap still exists as a backstop but stops crystallising recoverable bags.
        // SL/HARD_FLOOR/RUG paths still handle real losers; this only relaxes the
        // soft-flat branch. Net effect: more time, more wins, fewer bleed exits.
        val timeExitMaxHold   = holdMinutes >= (60 * timeExitMaxMult * scratchMult4160).toLong() && pnlPct < -3.0    // V5.9.618+V5.0.4160
        if (timeExitDeepLoss || timeExitEarlyBad || timeExitMaxHold) {
            val tier = when {
                timeExitDeepLoss -> "DEEP(${pnlPct.toInt()}%@${holdMinutes.toInt()}m)"
                timeExitEarlyBad -> "EARLY(${pnlPct.toInt()}%@${holdMinutes.toInt()}m)"
                else             -> "MAXHOLD(${pnlPct.toInt()}%@${holdMinutes.toInt()}m)"
            }
            ErrorLogger.info(TAG, "💩⏱️ TIME_EXIT[$tier]: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes.toInt()}min")
            return ExitSignal.TIME_EXIT
        }
        
        // V5.2: REMOVED max hold time check - ShitCoins can moon anytime!
        // Old code forced exits at 10 mins even for promising plays
        // Now only exit on: stop loss, trailing stop, take profit, flat, or rug
        
        // 6. Early exit if profitable after 5 mins (but not if running hot)
        // V5.9.899: skip Early TP once the partial ladder has fired. Pre-fix
        // this branch closed the FULL position at +20-50% on every tick after
        // 5min, even AFTER rung #1 at +20% had taken its partial. Ladder +
        // trailing-stop manage the exit cleanly once rung #1 has fired.
        if (pos.partialRungsTaken == 0 &&
            holdMinutes >= 5 && pnlPct >= 20.0 && pnlPct < 50.0) {
            // V5.2: Quick 20%+ profit after 5 mins - take it (was 15% after 3 mins)
            ErrorLogger.info(TAG, "💩💰 EARLY TP: ${pos.symbol} | +${pnlPct.fmt(1)}% @ ${holdMinutes}min")
            return ExitSignal.TAKE_PROFIT
        }

        // V5.9.418 — Sentience hook: LLM exit override (cached, fail-open).
        // Mirrors the wiring in MoonshotTraderAI.checkExit so the LLM can
        // pull stuck/dead-flat ShitCoin bags the sub-trader's deterministic
        // rules would otherwise hold forever.
        if (com.lifecyclebot.engine.SentienceHooks.shouldExit(
                symbol  = pos.symbol,
                pnlPct  = pnlPct,
                holdMinutes = holdMinutes,
                peakPct = pos.peakPnlPct,
            )) {
            ErrorLogger.info(TAG, "💩🤖 LLM EXIT OVERRIDE: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min")
            return ExitSignal.TIME_EXIT
        }

        // 7. HOLD - Let it ride! No time caps.
        return ExitSignal.HOLD
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // FLUID THRESHOLDS - ShitCoin specific
    // ═══════════════════════════════════════════════════════════════════════════
    
    // V5.2 FIX: Lowered bootstrap thresholds - was strangling all trades!
    // Bootstrap needs MORE trades for learning, not fewer
    // Bootstrap: score >= 20, conf >= 20% (was 35/25+10 = too high!)
    // Mature: score >= 40, conf >= 50%
    // V5.9.300: V5.9.198 ARCHITECTURE — per-trader floors HIGH (global FluidLearningAI is now LOW).
    // Strict gating happens HERE so meme garbage gets filtered while the global scanner stays open.
    // V5.9.1327 — SHITCOIN ENTRY-QUALITY FIX (operator: "chip trading", live WR=0% n=54).
    // SHITCOIN's EXITS are good (82% MFE capture in the snapshot) — the bleed is ENTRY
    // QUALITY: a bootstrap floor of 10 let near-zero-signal trash in (W=0/L=51). The lane
    // is a SCALPER ("chip trading") — it needs a real signal, not just "scored above 10".
    // Raise the bootstrap floor 10→18 (still well inside the 500-1000/day volume band given
    // the 500-token pool + fan-out; the danger-bucket + expectancy gates below already cull
    // the rest). Mature floor nudged 35→38. The good exits are untouched. This is the lane
    // self-selecting a real-signal entry, NOT a scanner choke (the 500-pool is protected).
    // V5.9.1331 — STRATEGY CLEANUP (operator: 11.5% WR, 57W/440L, 45-loss streak).
    // V3 was unchoked (V5.9.1325-1330) and throughput surged to ~2800/day, but a
    // bootstrap floor of 18 means a token only needs liq(10)+buy(7)+age(10) = 27pts
    // (with weakSig -8 dropping it to 19) to pass — i.e., almost every fresh memepool
    // entry. That's the bleed source. Raise floor 18→28 (bootstrap) and 38→48 (mature).
    // Lane policy already routes SHITCOIN to PAPER_MICRO (0.10× exec weight) so the
    // dollar bleed is contained but the WR is still toxic. Tightening the entry bar
    // teaches FluidLearning to prefer real-signal setups. DOES NOT disable the lane.
    // V5.0.7719 — was 28; operator: "a rough start of around 15". The lane's
    // cold-start prior (ColdStartPriors.coldStartScoreFloor SHITCOIN = 15) and
    // the live canonical floor (15) already say so; this bar now agrees and
    // walks to SC_SCORE_MATURE with learning progress.
    private const val SC_SCORE_BOOTSTRAP = 15
    private const val SC_SCORE_MATURE = 48
    
    // V5.2 FIX: Lower confidence required in bootstrap
    private const val SC_CONF_BOOTSTRAP = 10          // V5.9.343: walk-back to V5.9.335
    private const val SC_CONF_MATURE = 40             // V5.9.343: walk-back to V5.9.335
    private const val SC_CONF_BOOST_MAX = 5.0         // V5.9.194: Small boost only — don't inflate confidence
    
    private fun lerp(bootstrap: Double, mature: Double): Double {
        val progress = FluidLearningAI.getLearningProgress()
        return bootstrap + (mature - bootstrap) * progress
    }
    
    /**
     * V4.1.2: Bootstrap confidence boost for ShitCoin layer
     * Starts at +10% and decays to 0% as learning progresses
     */
    private fun getBootstrapConfBoost(): Double {
        val progress = FluidLearningAI.getLearningProgress()
        // Boost decays from 10% to 0% as we learn
        return SC_CONF_BOOST_MAX * (1.0 - progress).coerceIn(0.0, 1.0)
    }
    
    fun getFluidScoreThreshold(): Int =
        com.lifecyclebot.engine.truth.NativeScoreFloor8528.resolve("SHITCOIN", SC_SCORE_BOOTSTRAP)

    fun getFluidConfidenceThreshold(memeOnly: Boolean = true): Int {
        val baseConf = lerp(SC_CONF_BOOTSTRAP.toDouble(), SC_CONF_MATURE.toDouble())
        val boost = getBootstrapConfBoost()
        // V5.9.495z9 — operator: 'no layers or traders are working' (live).
        // Brake conf boost was +10 stacked on +10 bootstrap boost — a 30%+
        // floor early phase that nothing was passing. Drop to +2: still
        // nudges the bar up while engaged, but won't block the entire lane.
        val brakeBoost = if (memeOnly) 0 else try {
            if (com.lifecyclebot.engine.MemeWREmergencyBrake.isEngaged()) 2 else 0
        } catch (_: Throwable) { 0 }
        val raw = (baseConf + boost).toInt() + brakeBoost
        return raw
    }
    fun getFluidMinLiquidity(): Double = lerp(MIN_LIQUIDITY_USD_BOOTSTRAP, MIN_LIQUIDITY_USD_MATURE)
    // V5.9.1380 — closed-loop lane exit tuner overlays the fluid base. tpMult/slMult
    // are bounded learnt nudges from realized SHITCOIN outcomes; -15% floor preserved.
    fun getFluidTakeProfit(): Double {
        val base = lerp(TAKE_PROFIT_BOOTSTRAP, TAKE_PROFIT_MATURE)
        return base * com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult("SHITCOIN")
    }
    fun getFluidStopLoss(): Double {
        val base = lerp(STOP_LOSS_BOOTSTRAP, STOP_LOSS_MATURE)  // negative
        val tuned = base * com.lifecyclebot.engine.learning.LaneExitTuner.getSlMult("SHITCOIN")
        return maxOf(tuned, -15.0)  // hard floor sacred
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MODE MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getCurrentMode(): ShitCoinMode {
        val dailyPnl = dailyPnlSolBps.get() / 100.0
        val positionCount = activePositions.size
        return when {
            dailyPnl <= -DAILY_MAX_LOSS_SOL -> ShitCoinMode.PAUSED
            positionCount > 0 -> ShitCoinMode.POSITIONED
            else -> ShitCoinMode.HUNTING
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATS
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class ShitCoinStats(
        val dailyPnlSol: Double,
        val dailyMaxLossSol: Double,
        val dailyWins: Int,
        val dailyLosses: Int,
        val dailyTradeCount: Int,
        val winRate: Double,
        val activePositions: Int,
        val mode: ShitCoinMode,
        val balanceSol: Double,
        val isPaperMode: Boolean,
        val minScoreThreshold: Int,
        val minConfThreshold: Int,
        val ruggedDevsCount: Int,
        val trustedDevsCount: Int,
    ) {
        fun summary(): String = buildString {
            val modeEmoji = when (mode) {
                ShitCoinMode.HUNTING -> "🎯"
                ShitCoinMode.POSITIONED -> "📊"
                ShitCoinMode.CAUTIOUS -> "⚠️"
                ShitCoinMode.PAUSED -> "⏸️"
                ShitCoinMode.GRADUATION -> "🎓"
            }
            append("$modeEmoji ${mode.name} | ")
            append("${if (dailyPnlSol >= 0) "+" else ""}${dailyPnlSol.fmt(3)}◎ | ")
            append("$dailyWins W / $dailyLosses L | ")
            append("Balance: ${balanceSol.fmt(3)}◎ ")
            append("[${if (isPaperMode) "PAPER" else "LIVE"}]")
        }
    }
    
    fun getStats(): ShitCoinStats {
        val dailyPnl = dailyPnlSolBps.get() / 100.0
        
        return ShitCoinStats(
            dailyPnlSol = dailyPnl,
            dailyMaxLossSol = 0.0,  // V4.20: No daily loss limit
            dailyWins = dailyWins.get(),
            dailyLosses = dailyLosses.get(),
            dailyTradeCount = dailyTradeCount.get(),
            winRate = if (dailyWins.get() + dailyLosses.get() > 0) {
                dailyWins.get().toDouble() / (dailyWins.get() + dailyLosses.get()) * 100
            } else 0.0,
            activePositions = activePositions.size,
            mode = getCurrentMode(),
            balanceSol = getCurrentBalance(),
            isPaperMode = isPaperMode,
            minScoreThreshold = getFluidScoreThreshold(),
            minConfThreshold = getFluidConfidenceThreshold(),
            ruggedDevsCount = ruggedDevs.size,
            trustedDevsCount = trustedDevs.size,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HELPER FUNCTIONS
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Detect launch platform from token source string
     */
    fun detectPlatform(source: String): LaunchPlatform {
        return when {
            source.contains("pump", ignoreCase = true) ||
            source.contains("PUMP_FUN", ignoreCase = true) -> LaunchPlatform.PUMP_FUN
            source.contains("raydium", ignoreCase = true) -> LaunchPlatform.RAYDIUM
            source.contains("moonshot", ignoreCase = true) -> LaunchPlatform.MOONSHOT
            source.contains("bonk", ignoreCase = true) -> LaunchPlatform.BONK_BOT
            else -> LaunchPlatform.UNKNOWN
        }
    }
    
    /**
     * Check if this token qualifies as a "shitcoin" (low mcap, fresh)
     */
    fun isShitCoinCandidate(marketCapUsd: Double, tokenAgeMinutes: Double): Boolean {
        // V5.9.160: fresh pump.fun / DexScreener trending tokens often arrive with
        // marketCapUsd == 0 before the first mcap fetch lands. Treating "no data"
        // as "not a candidate" was silently killing 40-60% of fresh meme flow.
        // Allow mcap == 0 through as a candidate; the downstream scorer has its
        // own MCAP_TOO_HIGH / MCAP_TOO_LOW checks that handle it properly once
        // the real number arrives.
        // Also allow age UP TO the full MAX_TOKEN_AGE_HOURS window (strictly <).
        val mcapOk = marketCapUsd <= 0.0 ||
                     marketCapUsd in MIN_MARKET_CAP_USD..MAX_MARKET_CAP_USD
        return mcapOk && tokenAgeMinutes < effectiveMaxTokenAgeHours() * 60
    }
    
    /**
     * V5.7: Get win rate for perps learning bridge
     */
    fun getWinRatePct(): Int {
        val total = dailyWins.get() + dailyLosses.get()
        return if (total > 0) ((dailyWins.get().toDouble() / total) * 100).toInt() else 0
    }
    
    // Helper extension
    private fun Double.fmt(decimals: Int): String = String.format("%.${decimals}f", this)
}
