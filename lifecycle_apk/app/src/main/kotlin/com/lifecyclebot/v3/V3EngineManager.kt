package com.lifecyclebot.v3

import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.v3.bridge.V3Adapter
import com.lifecyclebot.v3.core.BotOrchestrator
import com.lifecyclebot.v3.core.DecisionBand
import com.lifecyclebot.v3.core.ProcessResult
import com.lifecyclebot.v3.core.TradingConfigV3
import com.lifecyclebot.v3.core.TradingContext
import com.lifecyclebot.v3.core.V3BotMode
import com.lifecyclebot.v3.decision.FinalDecisionEngine
import com.lifecyclebot.v3.decision.OpsMetrics
import com.lifecyclebot.v3.eligibility.CooldownManager
import com.lifecyclebot.v3.eligibility.EligibilityGate
import com.lifecyclebot.v3.eligibility.ExposureGuard
import com.lifecyclebot.v3.learning.LearningEvent
import com.lifecyclebot.v3.learning.LearningStore
import com.lifecyclebot.v3.risk.FatalRiskChecker
import com.lifecyclebot.v3.shadow.ShadowTracker
import com.lifecyclebot.v3.sizing.PortfolioRiskState
import com.lifecyclebot.v3.sizing.SmartSizerV3
import com.lifecyclebot.v3.sizing.WalletSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * V3 Engine Manager
 *
 * Central manager for the V3 scoring-based trading engine.
 * Handles initialization, configuration, and provides the main entry point
 * for processing trade candidates.
 *
 * Defensive rewrite goals:
 * - Never leave stale orchestrator/config state alive after re-init
 * - Avoid GlobalScope leaks
 * - Keep runtime thread-safe
 * - Fail closed and log clearly
 */
object V3EngineManager {
    internal fun observedPayoff8491(avgWinPct: Double, avgLossPct: Double): Double =
        if (avgWinPct.isFinite() && avgWinPct > 0.0 && avgLossPct.isFinite() && kotlin.math.abs(avgLossPct) > 0.0)
            (avgWinPct / kotlin.math.abs(avgLossPct)).coerceIn(0.0, 5.0) else 1.0


    private const val TAG = "V3Engine"

    private val stateLock = Any()

    // Engine state
    @Volatile private var initialized = false
    @Volatile private var config: TradingConfigV3? = null
    @Volatile private var context: TradingContext? = null
    @Volatile private var botConfig: BotConfig? = null

    // Core components
    @Volatile private var cooldownManager: CooldownManager? = null
    @Volatile private var exposureGuard: ExposureGuard? = null
    @Volatile private var learningStore: LearningStore? = null
    @Volatile private var shadowTracker: ShadowTracker? = null
    @Volatile private var orchestrator: BotOrchestrator? = null

    // Background scope for non-blocking uploads/tasks
    @Volatile private var backgroundScope: CoroutineScope? = null

    // V3 entry tracking for outcome learning
    private val v3Entries = ConcurrentHashMap<String, V3EntryRecord>()

    // Callbacks
    @Volatile private var onExecuteCallback: ((ExecuteRequest) -> ExecuteResult)? = null
    @Volatile private var onLogCallback: ((String, String) -> Unit)? = null

    // Comparison metrics
    private val v3Executes = AtomicInteger(0)
    private val v3Rejects = AtomicInteger(0)
    private val v3Watches = AtomicInteger(0)
    private val v3Blocks = AtomicInteger(0)
    private val fdgAgrees = AtomicInteger(0)
    private val fdgDisagrees = AtomicInteger(0)
    private val v3WinsFdgWouldBlock = AtomicInteger(0)
    private val v3LossesFdgWouldBlock = AtomicInteger(0)

    /**
     * Initialize the V3 engine with configuration.
     * Safe to call multiple times; it will rebuild state cleanly.
     */
    fun initialize(
        botCfg: BotConfig,
        onExecute: ((ExecuteRequest) -> ExecuteResult)? = null,
        onLog: ((String, String) -> Unit)? = null
    ) {
        synchronized(stateLock) {
            if (!botCfg.v3EngineEnabled) {
                ErrorLogger.info(TAG, "V3 Engine disabled in config")
                initialized = false
                return
            }

            ErrorLogger.info(TAG, "═══════════════════════════════════════════════════════")
            ErrorLogger.info(TAG, "   INITIALIZING V3 SCORING ENGINE")
            ErrorLogger.info(TAG, "═══════════════════════════════════════════════════════")

            try {
                // Cleanly replace old async scope if reinitializing
                backgroundScope?.cancel()
                backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.lifecyclebot.engine.AllocOwner9462.of("V3EngineManager"))

                botConfig = botCfg

                // V5.9.326 — propagate classic scoring flag to UnifiedScorer
                com.lifecyclebot.v3.scoring.UnifiedScorer.classicMode = botCfg.classicScoringMode
                // V5.9.813 — propagate unified scoring flag (takes precedence when true)
                com.lifecyclebot.v3.scoring.UnifiedScorer.unifiedMode = botCfg.unifiedScoringMode
                android.util.Log.i("V3EngineManager", "🏛️ Scoring mode: ${com.lifecyclebot.v3.scoring.UnifiedScorer.modeLabel()}")

                config = TradingConfigV3(
                    minLiquidityUsd = 500.0,
                    // V5.9.155 — widen the age gate. 30-min was a pump.fun-
                    // only floor. User 04-23 log: scanner ENQUEUED=412 but
                    // only ~4 tokens fresh (<30m) in a 10s window — pippin,
                    // TROLL, AlienPippin, FROGDOG (CoinGecko trending, days
                    // old) were all rejected TOO_OLD before scoring ever
                    // saw them. The V3 scoring stack already penalises
                    // stale narratives via momentum/volume/fearGreed/etc;
                    // letting the scorer make the call instead of a hard
                    // age gate restores the 1000+/hr regime where most of
                    // the winning signals came from trending older tokens
                    // with fresh buy-pressure, not brand-new launches.
                    // Paper mode opens wide (48h); live stays conservative
                    // at 6h so the bot trades real money only on relatively
                    // fresh opportunities.
                    maxTokenAgeMinutes = if (botCfg.paperMode) 2880.0 else 360.0,
                    watchScoreMin = 5,
                    executeSmallMin = 15,
                    executeStandardMin = run {  // V5.9.187d: fluid bootstrap threshold
                        val base = botCfg.v3MinScoreToTrade.coerceIn(20, 60)
                        val prog = try { com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress() } catch (_: Exception) { 0.0 }
                        (15 + (base - 15) * prog).toInt().coerceIn(15, base)  // bootstrap=15, mature=base
                    },
                    executeAggressiveMin = 45,
                    fatalRugThreshold = 90,
                    candidateTtlMinutes = 20,
                    shadowTrackNearMissMin = 5,
                    reserveSol = 0.05,
                    maxSmallSizePct = 0.04,
                    maxStandardSizePct = 0.07,
                    maxAggressiveSizePct = if (botCfg.v3ConservativeMode) 0.08 else 0.12,
                    paperLearningSizeMult = 0.50
                )

                val mode = when {
                    botCfg.paperMode -> V3BotMode.PAPER
                    botCfg.v3ShadowMode -> V3BotMode.LEARNING
                    else -> V3BotMode.LIVE
                }

                context = TradingContext(
                    config = requireNotNull(config),
                    mode = mode,
                    marketRegime = "NEUTRAL"
                )

                cooldownManager = CooldownManager()
                exposureGuard = ExposureGuard(
                    // V5.9.68: Paper mode is "free money" — give learning
                    // plenty of concurrent room (50 slots) and let it run
                    // up to 95% of total equity. Live mode stays conservative.
                    // V5.9.100: user raised live slot ceiling 10 -> 100.
                    // V5.9.1330 — ROOT FIX: operator mandate is "never stop
                    // trading, all 9 lanes learning with quality entries".
                    // The hardcoded 100-slot ceiling in paper was the
                    // EXACT cap visible in operator's snapshot
                    // (🪪 caps: meme=1/100 + LANE_BUY_INTENT_OVERRIDES_BASE_WAIT
                    // hitting exactly 100 then silent stall for 22min).
                    // Paper is free money for learning — uncap entirely;
                    // wallet-% exposure (95%) is the only meaningful guard.
                    // Live still bounded by user's configured cap.
                    maxOpenPositions = if (botCfg.paperMode) Int.MAX_VALUE
                                       else botCfg.maxConcurrentPositions.coerceAtMost(100),
                    maxExposurePct = if (botCfg.paperMode) 0.95
                                     else (botCfg.v3MaxExposurePct / 100.0).coerceIn(0.0, 1.0)
                )
                learningStore = LearningStore()
                shadowTracker = ShadowTracker()

                recreateOrchestratorLocked()

                onExecuteCallback = onExecute
                onLogCallback = onLog

                wireTradeExecutorCallbackLocked()

                initialized = true

                val modeTag = when (mode) {
                    V3BotMode.PAPER -> "📝 PAPER"
                    V3BotMode.LEARNING -> "🔬 SHADOW/LEARNING"
                    V3BotMode.LIVE -> "🔥 LIVE"
                }

                ErrorLogger.info(TAG, "V3 Engine initialized: $modeTag")
                ErrorLogger.info(TAG, "  - Execute threshold: ${config?.executeStandardMin}")
                ErrorLogger.info(TAG, "  - Max exposure: ${botCfg.v3MaxExposurePct}%")
                ErrorLogger.info(TAG, "  - Conservative: ${botCfg.v3ConservativeMode}")
                ErrorLogger.info(TAG, "═══════════════════════════════════════════════════════")
            } catch (e: Exception) {
                ErrorLogger.error(TAG, "Failed to initialize V3 engine: ${e.message}", e)
                initialized = false
            }
        }
    }

    /**
     * V5.9.1003 — FLUID READINESS: V3 is always considered ready.
     * The old hard-gate (initialized && orchestrator != null) would return false
     * after any init failure or race condition, silently killing 100% of lane
     * evaluations. The bot should trade from trade 1 in all layers.
     * If orchestrator is null, processToken returns WATCH (soft pass-through)
     * so FDG + legacy lane scoring still governs — nothing is hard-blocked.
     */
    fun isReady(): Boolean = true

    /**
     * V5.0.8140 — V3's launch-age window (paper 48 h / live 6 h). A launch-lane rule only:
     * EligibilityGate applies it to tokens no established lane could trade
     * (LaneAgeLiquidityScope8140.v3AgeWindowRefuses8140) and SHITCOIN applies it on true age.
     */
    fun launchAgeWindowMinutes8140(): Double =
        config?.maxTokenAgeMinutes ?: if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) 2880.0 else 360.0

    /**
     * Get current V3 mode.
     */
    fun getMode(): V3BotMode = context?.mode ?: V3BotMode.PAPER

    /**
     * HOT MODE SWITCH: Update V3 mode without full re-init.
     * Called when user toggles PAPER ↔ LIVE without restarting the bot.
     * Preserves all learned state, cooldowns, and exposure tracking.
     * Only changes the execution behaviour (paper sim vs real tx).
     */
    fun updateMode(newBotConfig: BotConfig) {
        synchronized(stateLock) {
            if (!initialized) {
                // Not running yet — just do a full init
                initialize(newBotConfig)
                return
            }

            val newMode = when {
                newBotConfig.paperMode -> V3BotMode.PAPER
                newBotConfig.v3ShadowMode -> V3BotMode.LEARNING
                else -> V3BotMode.LIVE
            }

            val currentMode = context?.mode ?: V3BotMode.PAPER
            if (currentMode == newMode) {
                ErrorLogger.debug(TAG, "updateMode: already in $newMode — no change")
                return
            }

            ErrorLogger.info(TAG, "═══ V3 HOT MODE SWITCH: $currentMode → $newMode ═══")

            // Update context mode in-place (preserves marketRegime, history, etc.)
            context = context?.copy(mode = newMode)

            // Update botConfig reference for threshold decisions
            botConfig = newBotConfig

            // Resize exposure guard slot limit for new mode
            exposureGuard = ExposureGuard(
                // V5.9.1330 — same uncap as init path. Paper = unlimited
                // slots; only wallet-% exposure caps the open book.
                maxOpenPositions = if (newBotConfig.paperMode) Int.MAX_VALUE
                                   else newBotConfig.maxConcurrentPositions.coerceAtMost(100),
                maxExposurePct = if (newBotConfig.paperMode) 0.95
                                 else (newBotConfig.v3MaxExposurePct / 100.0).coerceIn(0.0, 1.0)
            )

            val modeTag = when (newMode) {
                V3BotMode.PAPER -> "📝 PAPER"
                V3BotMode.LEARNING -> "🔬 SHADOW/LEARNING"
                V3BotMode.LIVE -> "🔥 LIVE"
            }
            ErrorLogger.info(TAG, "V3 mode updated to $modeTag — learning state preserved")
        }
    }

    /**
     * Process a token through the V3 pipeline.
     *
     * V3 SELECTIVITY: Added isAIDegraded parameter for AI health tracking
     */
    fun processToken(
        ts: TokenState,
        walletSol: Double,
        totalExposureSol: Double,
        openPositions: Int,
        recentWinRate: Double,
        recentTradeCount: Int,
        marketRegime: String = "NEUTRAL",
        isAIDegraded: Boolean = false
    ): V3Decision {
        // V5.0.8140 — hydrate the pool before V3 and every lane read it; an unread (not proven-zero) pool defers.
        val liqDefer8140 = com.lifecyclebot.engine.LaneAgeLiquidityTruth8140.v3LiquidityDeferReason8140(ts)
        // V5.9.1003 — FLUID: never hard-block. If orchestrator not ready,
        // return WATCH so FDG + legacy lane scoring still decides the trade.
        // The bot trades in all layers from trade 1, no gate required.
        if (orchestrator == null) {
            // V5.9.1003 — FLUID: orchestrator warming, return WATCH so FDG decides.
            return V3Decision.watch(score = ts.entryScore.toInt().coerceIn(0, 100), confidence = 50)
        }

        return try {
            val currentContext = context ?: return V3Decision.watch(score = ts.entryScore.toInt().coerceIn(0, 100), confidence = 50)
            val currentBotConfig = botConfig ?: return V3Decision.watch(score = ts.entryScore.toInt().coerceIn(0, 100), confidence = 50)
            if (liqDefer8140 != null) return V3Decision.rejected(liqDefer8140)

            // Exact birth remains mandatory for launch claims. Proven-established tokens
            // can reach the age-independent stack without waiting for history we intentionally stop paging.
            val age8527 = V3Adapter.scoringAge8527(ts)
            if (age8527 == null) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("V3_BIRTH_HYDRATION_PENDING_7440") } catch (_: Throwable) {}
                return V3Decision.watch(score = ts.entryScore.toInt().coerceIn(0, 100), confidence = 50)
            }
            val tokenAgeHours = age8527.minimumMinutes / 60.0
            if (age8527.exactMinutes == null) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("V3_PROVEN_ESTABLISHED_SCORED_8527") } catch (_: Throwable) {}
            }

            val isShitCoinCandidate = age8527.exactMinutes?.let { exactAge ->
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.isShitCoinCandidate(
                    marketCapUsd = ts.lastMcap,
                    tokenAgeMinutes = exactAge
                )
            } ?: false

            val isQualityLowCap =
                com.lifecyclebot.v3.scoring.LayerTransitionManager.isV3QualityCandidate(
                    marketCapUsd = ts.lastMcap,
                    tokenAgeHours = tokenAgeHours,
                    liquidityUsd = ts.lastLiquidityUsd,
                    buyPressurePct = ts.lastBuyPressurePct,
                    holderConcentration = ts.topHolderPct ?: 20.0
                )

            // V5.9.409 — V3 is AUTHORITY for memes again. Previously this
            // early-rejected every shitcoin candidate ("handled by ShitCoin
            // layer"), punting meme decisions to a TradeAuthorizer path that
            // bypassed FDG, SymbolicContext, and the 24-channel symbolic
            // nervous system. The meme sub-traders (ShitCoinTraderAI /
            // MoonshotTraderAI / ManipulatedTraderAI / MemeNarrativeAI /
            // CultMomentumAI) remain plugged in as scoring inputs to V3;
            // V3 now blends their signal into its EXECUTE/WATCH/REJECT
            // output, and FDG uses the per-token tradingMode tag to apply
            // meme-lane multipliers.
            //
            // We still tag the candidate as MEME for downstream systems
            // (cross-talk weights, trust isolation, learning separation).
            if (isShitCoinCandidate && !isQualityLowCap) {
                // Mark the token so BotService / cross-talk / trust routing
                // can treat it correctly. Idempotent — cheap to set every
                // cycle.
                if (ts.position.tradingMode.isBlank() ||
                    com.lifecyclebot.engine.LaneTag.fromTradingMode(ts.position.tradingMode)
                        == com.lifecyclebot.engine.LaneTag.Lane.UNKNOWN
                ) {
                    ts.position.tradingMode = "SHITCOIN"
                }
                // FALL THROUGH — V3 scores the meme below.
            }

            // V5.9.939 — REPLACED MCAP_TOO_LOW HARD REJECT WITH TIER-AWARE ROUTING.
            //
            // Pre-V5.9.939: tokens that weren't isShitCoinCandidate AND weren't
            // isQualityLowCap AND had mcap < $5K → REJECTED at V3 entry, never
            // saw a lane scorer. With determineLayer() only knowing 4 of 9 lanes
            // (using mismatched enum mcap ranges vs actual lane scorer ranges),
            // ~98% of tokens died here.
            //
            // Operator doctrine: "executors, V3, lanes are ALL meant to be
            // mcap-aware for each tier." Every token must reach a tier-
            // appropriate lane. No catch-all reject at V3 entry.
            //
            // The lane scorer downstream still has authority to reject if
            // the token genuinely fails ITS criteria (rug/safety/liquidity).
            // This change ONLY removes the gate-before-routing layer.
            //
            // Tag the token with its routed lane so cross-talk, FDG, and
            // sizing all see consistent tradingMode.
            val routedLayer = try {
                com.lifecyclebot.v3.scoring.LayerTransitionManager.determineLayer(
                    marketCapUsd = ts.lastMcap,
                    tokenAgeHours = tokenAgeHours,
                    momentum = ts.lastPriceChange1h,
                    isQualitySetup = isQualityLowCap,
                )
            } catch (_: Throwable) {
                com.lifecyclebot.v3.scoring.LayerTransitionManager.TradingLayer.SHITCOIN
            }
            // Apply the routed layer's tradingMode tag if the slot is blank
            // OR currently UNKNOWN. Idempotent (cheap to set every cycle).
            try {
                val laneTag = routedLayer.name
                if (ts.position.tradingMode.isBlank() ||
                    com.lifecyclebot.engine.LaneTag.fromTradingMode(ts.position.tradingMode)
                        == com.lifecyclebot.engine.LaneTag.Lane.UNKNOWN
                ) {
                    ts.position.tradingMode = laneTag
                }
            } catch (_: Throwable) { /* fail-open — tag is advisory */ }
            // FALL THROUGH — let the lane scorer + V3 pipeline decide.

            ensureRuntimeContext(
                mode = currentContext.mode,
                marketRegime = marketRegime
            )

            val guard = exposureGuard
            // V5.9.68 FIX: exposure % must be against TOTAL equity (free + at-risk),
            // not just the free cash that remains after buys. Dividing by `walletSol`
            // alone caused `exposure / freeCash` to blow past 100% in paper whenever
            // more than half the starting capital was deployed, which globally
            // locked out all new entries even though the portfolio was healthy.
            // V5.9.99 CRITICAL LIVE FIX: when totalEquity is zero (live wallet
            // hasn't finished loading, or brand-new tiny account with stale
            // status values) DO NOT claim 100% exposure — that was silently
            // firing GLOBAL_EXPOSURE_MAX on every V3 eligibility check for
            // a fresh live account, blocking all entries despite zero open
            // positions. Default to 0% so the position-count leg remains
            // the actual guard until a real balance is known.
            val totalEquity = walletSol + totalExposureSol
            val exposurePct = if (totalEquity > 0.0) {
                (totalExposureSol / totalEquity).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            guard?.currentExposurePct = exposurePct

            val candidate = V3Adapter.toCandidate(ts)

            // V5.0.7452 — every current observation also advances the real
            // production shadow markout book. This is cache/current-state only;
            // it does not perform another provider request.
            try {
                orchestrator?.getShadowTracker()?.observePrice7452(
                    ts.mint,
                    ts.lastPrice.takeIf { it.isFinite() && it > 0.0 } ?: ts.ref,
                )
            } catch (_: Throwable) {}

            // V5.0.7303 §THE_RESERVE_7255_MISSED.
            // 7255 made LiveSpendReserveAuthority7255.RESERVE_SOL (0.012) the one
            // live reserve "for every live sizing authority"; this reader kept the
            // V3 config's 0.05. On the operator's first live session (0.1198 SOL)
            // V3 saw 0.0698 tradeable instead of 0.1078, which fits only one
            // routable position at a 60% share = 0.0419 SOL against a 0.04197
            // routable minimum — SMART_SIZER_V3_DUST_BLOCK_NO_HEADROOM_6271 = 478,
            // every candidate rejected SIZE_ZERO, and with no V3 score recorded
            // FDG then refused on CANONICAL_V3_SCORE_FLOOR_7243 (entryScore=0).
            // Live preflight read the same wallet as tradeable 0.1078, capacity 2.
            // Live now uses the shared reserve; paper keeps its config value.
            val reserveSol = if (!currentBotConfig.paperMode) {
                com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL
            } else {
                config?.reserveSol ?: 0.05
            }
            val wallet = WalletSnapshot(
                totalSol = walletSol,
                tradeableSol = (walletSol - reserveSol).coerceAtLeast(0.0)
            )

            val drawdown = if (currentContext.mode == V3BotMode.LIVE) try {
                val equity = com.lifecyclebot.engine.truth.CapitalDrawdown7948.liveMarkedEquitySol7948(walletSol)
                com.lifecyclebot.engine.truth.CapitalDrawdown7948.sizingDrawdownPct(equity)
            } catch (_: Exception) { 0.0 } else 0.0
            val risk = PortfolioRiskState(recentDrawdownPct = drawdown)

            // V5.9.929 — wire LearningStore self-correction metrics so the
            // DecisionEngine penalty (DecisionEngine.kt:77-78) on falseBlockRate +
            // missedWinnerRate finally fires. Pre-929 these were hardcoded to 0.0
            // because nobody called learningStore.computeMetrics().
            //
            // Strategy: keep the caller-provided recentTradeCount/recentWinRate as
            // authoritative (BotService has the lifetime-wide view), but pull
            // falseBlockRate + missedWinnerRate from the store which is the only
            // place that can compute them. Fail-open: any throw → both stay 0.0
            // and we behave exactly like V5.9.928.
            val storeMetrics = try { learningStore?.computeMetrics() } catch (_: Throwable) { null }
            val book = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.snapshot(
                com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.MEME,
                if (currentContext.mode == V3BotMode.LIVE) "live" else "paper",
            )
            val learningMetrics = com.lifecyclebot.v3.learning.LearningMetrics(
                classifiedTrades = if (book.ready) book.decisive else 0,
                last20WinRatePct = if (book.ready && book.decisive > 0) book.winRate else 50.0,
                payoffRatio = observedPayoff8491(book.avgWinPct, book.avgLossPct),
                falseBlockRatePct = storeMetrics?.falseBlockRatePct ?: 0.0,
                missedWinnerRatePct = storeMetrics?.missedWinnerRatePct ?: 0.0,
            )


            val opsNow7451 = System.currentTimeMillis()
            val measuredLatency7451 = try {
                com.lifecyclebot.engine.truth.AlphaLatencyTruth7451.operationalLatencyMs(
                    ts.mint, ts.lastPriceUpdate, opsNow7451,
                )
            } catch (_: Throwable) {
                if (ts.lastPriceUpdate > 0L) (opsNow7451 - ts.lastPriceUpdate).coerceAtLeast(0L) else 10_000L
            }
            val feedHealthy7451 = try {
                com.lifecyclebot.engine.truth.AlphaLatencyTruth7451.feedHealthy(ts.lastPriceUpdate, opsNow7451)
            } catch (_: Throwable) { false }
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    if (feedHealthy7451) "V3_FEED_FRESH_7451" else "V3_FEED_STALE_7451"
                )
            } catch (_: Throwable) {}

            val opsMetrics = OpsMetrics(
                apiHealthy = !isAIDegraded,
                feedsHealthy = feedHealthy7451,
                walletHealthy = walletSol > 0.0 || currentBotConfig.paperMode,
                latencyMs = measuredLatency7451,
            )

            val localOrchestrator = orchestrator ?: return V3Decision.notReady("V3 orchestrator missing")

            val result = localOrchestrator.processCandidate(
                candidate = candidate,
                wallet = wallet,
                risk = risk,
                learningMetrics = learningMetrics,
                opsMetrics = opsMetrics
            )

            when (result) {
                is ProcessResult.ExecuteProposal -> {
                    val log = "V3 PROPOSAL: ${ts.symbol} | band=${result.band} | size=${result.sizeSol.fmt(4)} SOL | conf=${result.confidence}% | canonical lane/FDG required"
                    onLogCallback?.invoke(log, ts.mint)
                    ErrorLogger.info(TAG, log)

                    V3Decision.execute(
                        sizeSol = result.sizeSol,
                        band = result.band.name,
                        confidence = result.confidence.toDouble(),
                        score = result.score,
                        breakdown = result.breakdown,
                    )
                }

                is ProcessResult.Executed -> {
                    val log = "V3 EXECUTE: ${ts.symbol} | band=${result.band} | size=${result.sizeSol.fmt(4)} SOL | conf=${result.confidence}%"
                    onLogCallback?.invoke(log, ts.mint)
                    ErrorLogger.info(TAG, log)

                    V3Decision.execute(
                        sizeSol = result.sizeSol,
                        band = result.band.name,
                        confidence = result.confidence.toDouble(),
                        score = result.score,
                        breakdown = result.breakdown
                    )
                }

                is ProcessResult.Watch -> {
                    val log = "V3 WATCH: ${ts.symbol} | score=${result.score} | conf=${result.confidence}"
                    onLogCallback?.invoke(log, ts.mint)
                    V3Decision.watch(
                        score = result.score.toInt(),
                        confidence = result.confidence.toInt()
                    )
                }

                is ProcessResult.ShadowOnly -> {
                    val log = "V3 SHADOW_ONLY: ${ts.symbol} | score=${result.score} | ${result.reason}"
                    onLogCallback?.invoke(log, ts.mint)
                    V3Decision.shadowOnly(
                        score = result.score.toInt(),
                        confidence = result.confidence.toInt(),
                        reason = result.reason
                    )
                }

                is ProcessResult.Rejected -> {
                    onLogCallback?.invoke("V3 REJECT: ${ts.symbol} | ${result.reason}", ts.mint)
                    V3Decision.rejected(result.reason)
                }

                is ProcessResult.BlockFatal -> {
                    onLogCallback?.invoke("V3 BLOCK_FATAL: ${ts.symbol} | ${result.reason}", ts.mint)
                    V3Decision.blockFatal(result.reason)
                }

                is ProcessResult.Blocked -> {
                    onLogCallback?.invoke("V3 BLOCK: ${ts.symbol} | ${result.reason}", ts.mint)
                    V3Decision.blocked(result.reason)
                }
            }
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "V3 processing error for ${ts.symbol}: ${e.message}", e)
            V3Decision.error(e.message ?: "Unknown error")
        }
    }

    /**
     * Execute a V3 trade.
     */
    fun executeV3Trade(
        ts: TokenState,
        sizeSol: Double,
        wallet: SolanaWallet
    ): V3ExecutionResult {
        if (!isReady()) {
            return V3ExecutionResult.failed("V3 Engine not initialized")
        }

        val currentMode = context?.mode ?: V3BotMode.PAPER

        if (currentMode == V3BotMode.PAPER) {
            ErrorLogger.info(TAG, "V3 PAPER TRADE: ${ts.symbol} | ${sizeSol.fmt(4)} SOL")
            return V3ExecutionResult.paper(sizeSol)
        }

        if (currentMode == V3BotMode.LEARNING) {
            ErrorLogger.info(TAG, "V3 SHADOW TRADE: ${ts.symbol} | ${sizeSol.fmt(4)} SOL (logged only)")
            return V3ExecutionResult.shadow(sizeSol)
        }

        return try {
            val callback = onExecuteCallback
                ?: return V3ExecutionResult.failed("No execution callback configured")

            val request = ExecuteRequest(
                mint = ts.mint,
                symbol = ts.symbol,
                sizeSol = sizeSol,
                isBuy = true,
                score = ts.lastV3Score,
                confidence = ts.lastV3Confidence,
                band = null,
            )
            val result = callback.invoke(request)

            if (result.success) {
                exposureGuard?.openPosition(ts.mint)
                V3ExecutionResult.success(
                    txSignature = result.txSignature,
                    executedSol = result.executedSol,
                    executedPrice = result.executedPrice
                )
            } else {
                V3ExecutionResult.failed(result.error ?: "Execution failed")
            }
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "V3 execution error: ${e.message}", e)
            V3ExecutionResult.failed(e.message ?: "Execution error")
        }
    }

    /**
     * Record trade outcome for learning.
     */
    fun recordOutcome(
        mint: String,
        symbol: String,
        pnlPct: Double,
        holdTimeMinutes: Int,
        exitReason: String,
        entryPhase: String = "UNKNOWN",
        tradingMode: String = "STANDARD",
        discoverySource: String = "UNKNOWN",
        liquidityUsd: Double = 0.0,
        emaTrend: String = "NEUTRAL"
    ) {
        if (!isReady()) return

        try {
            val entry = v3Entries.remove(mint)

            val resolvedBand = entry?.v3Band?.toDecisionBandOrNull() ?: DecisionBand.EXECUTE_STANDARD
            val resolvedScore = entry?.v3Score ?: 50
            val resolvedConfidence = (entry?.v3Confidence ?: 50.0).toInt()
            val resolvedSource = entry?.source ?: discoverySource
            val resolvedLiquidityUsd = if (entry?.liquidityUsd ?: 0.0 > 0.0) {
                entry!!.liquidityUsd
            } else {
                liquidityUsd
            }
            val resolvedHoldSec = (holdTimeMinutes * 60).coerceAtLeast(0)

            val event = LearningEvent(
                mint = mint,
                symbol = symbol,
                decisionBand = resolvedBand,
                finalScore = resolvedScore,
                confidence = resolvedConfidence,
                outcomeLabel = if (pnlPct > 0) "WIN" else "LOSS",
                pnlPct = pnlPct,
                holdingTimeSec = resolvedHoldSec
            )

            learningStore?.record(event)

            // ═══════════════════════════════════════════════════════════════
            // V5.9.930 — SHADOW OUTCOME RESOLVER (write side of falseBlock/
            // missedWinner). V5.9.929 lit up the CONSUMPTION side of the
            // DecisionEngine self-correction penalty (DecisionEngine.kt:77-78);
            // this commit closes the PRODUCTION loop so the penalty receives
            // real data instead of always-0.
            //
            // TWO HALVES:
            //
            // (A) recordShadowPass — every executed trade IS a "pass" from
            //     V3's filter. We know its actual outcome (pnlPct), so we
            //     can immediately tell the store whether this passed-trade
            //     was a win or a loss. wasWin uses the same +1% threshold
            //     used by CollectiveLearning.uploadPatternOutcome below for
            //     consistency.
            //
            // (B) recordShadowBlock — every snapshot in BotOrchestrator's
            //     shadowTracker is a candidate V3 BLOCKED/WATCHED/REJECTED.
            //     If the token has since mooned (≥+20% from startPrice) we
            //     mark the block a FALSE BLOCK (would-have-won=true). If it
            //     dumped (≤-10%) we mark the block CORRECT (would-have-won=
            //     false). Snapshots <10min old are skipped (need time to
            //     move). Resolved snapshots get untracked.
            //
            // Bounded: we sweep at most 20 snapshots per call to keep this
            // path cheap. Fail-open: any throw aborts the resolver without
            // affecting the rest of recordOutcome.
            //
            // Per FDG doctrine #87 #17: production-without-consumption =
            // wasted compute; consumption-without-production = always-zero
            // dead branch. V5.9.929 + V5.9.930 close the symmetry.
            // ═══════════════════════════════════════════════════════════════
            try {
                // (A) This executed trade's actual outcome
                learningStore?.recordShadowPass(wasWin = pnlPct >= 1.0)

                // (B) Sweep blocked snapshots
                val shadow = orchestrator?.getShadowTracker()
                if (shadow != null) {
                    val solUsd = try {
                        com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
                    } catch (_: Throwable) { 0.0 }

                    val nowMs = System.currentTimeMillis()
                    val ageFloorMs = 10 * 60 * 1000L   // need ≥10min to judge
                    var resolved = 0
                    val mints = shadow.allTracked().take(20)

                    for (m in mints) {
                        val snap = shadow.getSnapshot(m) ?: continue
                        if (nowMs - snap.capturedAtMs < ageFloorMs) continue
                        val startPrice = snap.startPrice ?: continue
                        if (startPrice <= 0.0) { shadow.untrack(m); continue }

                        val cur = try {
                            com.lifecyclebot.engine.sell.PriceResolverFallback
                                .resolve(m, solUsd)?.priceUsd ?: 0.0
                        } catch (_: Throwable) { 0.0 }

                        if (cur <= 0.0) continue  // can't judge yet
                        shadow.observePrice7452(m, cur, nowMs)
                        val pnlVsStart = ((cur - startPrice) / startPrice) * 100.0
                        val firstHit7452 = shadow.firstHitOutcome7452(m)
                        val mark10m7452 = shadow.markoutPct7452(m, 600) ?: pnlVsStart

                        when {
                            firstHit7452 == "TP_FIRST" -> {
                                learningStore?.recordShadowBlock(wouldHaveWon = true)
                                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHADOW_TP_FIRST_MISSED_WIN_7452") } catch (_: Throwable) {}
                                shadow.untrack(m)
                                resolved++
                            }
                            firstHit7452 == "STOP_FIRST" -> {
                                learningStore?.recordShadowBlock(wouldHaveWon = false)
                                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHADOW_STOP_FIRST_CORRECT_BLOCK_7452") } catch (_: Throwable) {}
                                shadow.untrack(m)
                                resolved++
                            }
                            mark10m7452 >= 10.0 -> {
                                learningStore?.recordShadowBlock(wouldHaveWon = true)
                                shadow.untrack(m)
                                resolved++
                            }
                            mark10m7452 <= -5.0 -> {
                                learningStore?.recordShadowBlock(wouldHaveWon = false)
                                shadow.untrack(m)
                                resolved++
                            }
                            else -> {
                                // neutral 10m markout remains tracked until GC;
                                // do not manufacture a binary outcome.
                            }
                        }
                    }
                    if (resolved > 0) {
                        ErrorLogger.debug(TAG, "🔍 SHADOW RESOLVER: $resolved/${mints.size} block-snapshots judged")
                    }

                    // Cheap bounded GC: kill snapshots older than 6h regardless
                    shadow.clearOld(ttlMs = 6 * 60 * 60 * 1000L)
                }
            } catch (e: Throwable) {
                ErrorLogger.debug(TAG, "Shadow resolver soft-fail: ${e.message}")
            }

            ErrorLogger.info(
                TAG,
                "V3 OUTCOME: $symbol | PnL=${pnlPct.fmt(1)}% | hold=${holdTimeMinutes}min | $exitReason"
            )

            if (com.lifecyclebot.collective.CollectiveLearning.isEnabled()) {
                backgroundScope?.launch {
                    try {
                        val liquidityBucket = when {
                            resolvedLiquidityUsd < 5_000 -> "MICRO"
                            resolvedLiquidityUsd < 25_000 -> "SMALL"
                            resolvedLiquidityUsd < 100_000 -> "MID"
                            else -> "LARGE"
                        }

                        com.lifecyclebot.collective.CollectiveLearning.uploadPatternOutcome(
                            patternType = "${entryPhase}_${tradingMode}",
                            discoverySource = resolvedSource,
                            liquidityBucket = liquidityBucket,
                            emaTrend = emaTrend,
                            isWin = pnlPct >= 1.0,  // V5.9.208: was > 5.0 — far too high, collective never learned wins
                            pnlPct = pnlPct,
                            holdMins = holdTimeMinutes.toDouble()
                        )
                        ErrorLogger.debug(TAG, "📤 V3 outcome uploaded to collective: $symbol")
                    } catch (e: Exception) {
                        ErrorLogger.debug(TAG, "V3 collective upload error: ${e.message}")
                    }
                }
            }
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Failed to record outcome: ${e.message}", e)
        }
    }

    /**
     * V5.6.8: Mark position opened - notify ExposureGuard of new position
     * Called by BotService when Treasury/other layers open positions
     */
    fun onPositionOpened(mint: String) {
        exposureGuard?.openPosition(mint)
    }

    /**
     * Mark position closed.
     */
    fun onPositionClosed(mint: String) {
        exposureGuard?.closePosition(mint)
        // V5.9.1351 — release held-pivot per-position state on close.
        try { com.lifecyclebot.engine.HeldPositionPivotArbiter.onClosed(mint) } catch (_: Throwable) {}
        // V5.0.6948 — release the adaptive-trail peak. It is keyed by MINT and was
        // never evicted, so it accumulated one permanent entry per mint ever held
        // and, worse, would have handed a re-entry the DEAD peak of the previous
        // position had anything read it. Evicting here — the single close hook all
        // ~10 exit paths already call — makes the tracker position-scoped in fact
        // as well as in intent.
        try {
            com.lifecyclebot.engine.truth.PeakAdaptiveTrail6390.onPositionClosed6948(mint)
        } catch (_: Throwable) {}
    }

    /**
     * Set cooldown for a mint.
     */
    fun setCooldown(mint: String, durationMs: Long) {
        cooldownManager?.setCooldown(mint, System.currentTimeMillis() + durationMs)
    }

    /**
     * Get V3 engine status summary.
     */
    fun getStatusSummary(): String {
        if (!isReady()) return "V3: NOT INITIALIZED"

        val mode = when (context?.mode) {
            V3BotMode.PAPER -> "PAPER"
            V3BotMode.LEARNING -> "SHADOW"
            V3BotMode.LIVE -> "LIVE"
            null -> "UNKNOWN"
        }

        val exposure = ((exposureGuard?.currentExposurePct ?: 0.0) * 100).toInt()
        val openPos = exposureGuard?.openCount() ?: 0
        val tracked = shadowTracker?.allTracked()?.size ?: 0

        val scoringTag = when {
            com.lifecyclebot.v3.scoring.UnifiedScorer.unifiedMode -> "UNIFIED🌐"
            com.lifecyclebot.v3.scoring.UnifiedScorer.classicMode -> "CLASSIC🏛️"
            else                                                   -> "MODERN"
        }
        return "V3: $mode | exp=${exposure}% | pos=$openPos | tracked=$tracked | scoring=$scoringTag"
    }

    /**
     * Record a V3 decision for comparison tracking.
     */
    fun recordDecisionComparison(
        v3Decision: String,
        fdgWouldExecute: Boolean
    ) {
        when (v3Decision) {
            "EXECUTE" -> v3Executes.incrementAndGet()
            "WATCH" -> v3Watches.incrementAndGet()
            "REJECT" -> v3Rejects.incrementAndGet()
            "BLOCK", "BLOCK_FATAL" -> v3Blocks.incrementAndGet()
        }

        val v3WouldExecute = v3Decision == "EXECUTE"
        if (v3WouldExecute == fdgWouldExecute) {
            fdgAgrees.incrementAndGet()
        } else {
            fdgDisagrees.incrementAndGet()
        }
    }

    /**
     * Record entry for learning.
     * Called immediately after V3 executes a buy.
     */
    fun recordEntry(
        mint: String,
        symbol: String,
        entryPrice: Double,
        sizeSol: Double,
        v3Score: Int,
        v3Band: String,
        v3Confidence: Double,
        source: String,
        liquidityUsd: Double,
        isPaper: Boolean
    ) {
        ErrorLogger.info(
            TAG,
            "[ENTRY] $symbol | price=${"%.8f".format(entryPrice)} | size=${"%.4f".format(sizeSol)} SOL | score=$v3Score | band=$v3Band | conf=${v3Confidence.toInt()}% | ${if (isPaper) "PAPER" else "LIVE"}"
        )

        v3Entries[mint] = V3EntryRecord(
            mint = mint,
            symbol = symbol,
            entryPrice = entryPrice,
            sizeSol = sizeSol,
            v3Score = v3Score,
            v3Band = v3Band,
            v3Confidence = v3Confidence,
            source = source,
            liquidityUsd = liquidityUsd,
            isPaper = isPaper,
            entryTime = System.currentTimeMillis()
        )
    }

    /**
     * Record outcome of V3 decision for learning against FDG.
     */
    fun recordV3OutcomeVsFdg(
        v3Executed: Boolean,
        fdgWouldExecute: Boolean,
        pnlPct: Double
    ) {
        if (v3Executed && !fdgWouldExecute) {
            if (pnlPct > 5.0) {
                v3WinsFdgWouldBlock.incrementAndGet()
                ErrorLogger.info(TAG, "🎯 V3 WIN | FDG would block | PnL: +${pnlPct.toInt()}%")
            } else if (pnlPct < -5.0) {
                v3LossesFdgWouldBlock.incrementAndGet()
                ErrorLogger.warn(TAG, "⚠️ V3 LOSS | FDG would block | PnL: ${pnlPct.toInt()}%")
            }
        }
    }

    /**
     * Get comparison summary for logging.
     */
    fun getComparisonSummary(): String {
        val exec = v3Executes.get()
        val rej = v3Rejects.get()
        val watch = v3Watches.get()
        val block = v3Blocks.get()
        val agree = fdgAgrees.get()
        val disagree = fdgDisagrees.get()
        val wins = v3WinsFdgWouldBlock.get()
        val losses = v3LossesFdgWouldBlock.get()

        val total = exec + rej + watch + block
        if (total == 0) return "V3 COMPARISON: No decisions yet"

        val agreePct = if (agree + disagree > 0) {
            (agree * 100) / (agree + disagree)
        } else {
            0
        }

        return buildString {
            append("V3 vs FDG: ")
            append("agree=${agreePct}% | ")
            append("v3_exec=$exec v3_rej=$rej v3_watch=$watch v3_block=$block")
            if (wins + losses > 0) {
                append(" | v3_edge: +${wins}W -${losses}L")
            }
        }
    }

    /**
     * Shutdown the V3 engine.
     */
    fun shutdown() {
        synchronized(stateLock) {
            ErrorLogger.info(TAG, "Shutting down V3 engine")

            initialized = false
            orchestrator = null
            config = null
            context = null
            botConfig = null

            cooldownManager = null
            exposureGuard = null
            learningStore = null
            shadowTracker = null

            onExecuteCallback = null
            onLogCallback = null

            v3Entries.clear()

            backgroundScope?.cancel()
            backgroundScope = null
        }
    }

    private fun recreateOrchestratorLocked() {
        val localConfig = requireNotNull(config) { "V3 config missing" }
        val localContext = requireNotNull(context) { "V3 context missing" }

        val localCooldown = cooldownManager ?: CooldownManager().also { cooldownManager = it }
        val localExposure = exposureGuard ?: ExposureGuard().also { exposureGuard = it }

        orchestrator = BotOrchestrator(
            ctx = localContext,
            eligibilityGate = EligibilityGate(localConfig, localCooldown, localExposure),
            fatalRiskChecker = FatalRiskChecker(localConfig),
            finalDecisionEngine = FinalDecisionEngine(localConfig),
            smartSizer = SmartSizerV3(localConfig),
            canonicalProposalOnly9546 = true,
        )
    }

    /**
     * Rebuild runtime context/orchestrator when mode or market regime changes.
     */
    private fun ensureRuntimeContext(
        mode: V3BotMode,
        marketRegime: String
    ) {
        synchronized(stateLock) {
            val cfg = config ?: return
            val current = context

            val needsRebuild = current == null ||
                current.mode != mode ||
                current.marketRegime != marketRegime ||
                orchestrator == null

            if (!needsRebuild) return

            context = TradingContext(
                config = cfg,
                mode = mode,
                marketRegime = marketRegime
            )

            recreateOrchestratorLocked()
        }
    }

    private fun wireTradeExecutorCallbackLocked() {
        com.lifecyclebot.v3.execution.TradeExecutor.executeCallback = { candidate, size, decision, _ ->
            val callback = onExecuteCallback

            val request = ExecuteRequest(
                mint = candidate.mint,
                symbol = candidate.symbol,
                sizeSol = size.sizeSol,
                isBuy = true,
                score = decision.finalScore,
                confidence = decision.effectiveConfidence,
                band = decision.band.name,
            )

            val result = try {
                callback?.invoke(request)
            } catch (e: Exception) {
                ErrorLogger.error(TAG, "Execution callback error: ${e.message}", e)
                null
            }

            com.lifecyclebot.v3.execution.TradeExecutionResult(
                success = result?.success ?: false,
                txSignature = result?.txSignature,
                executedSize = result?.executedSol ?: 0.0,
                executedPrice = result?.executedPrice,
                error = result?.error ?: if (callback == null) "No execution callback configured" else "Execution failed"
            )
        }
    }

    private fun String.toDecisionBandOrNull(): DecisionBand? {
        return try {
            DecisionBand.valueOf(this)
        } catch (_: Exception) {
            null
        }
    }

    private fun Double.fmt(d: Int = 4): String = "%.${d}f".format(this)
}

/**
 * V3 Decision result - matches ProcessResult structure.
 */
sealed class V3Decision {
    data class Execute(
        val sizeSol: Double,
        val band: String,
        val confidence: Double,
        val score: Int,
        val breakdown: String = ""
    ) : V3Decision()

    data class Watch(
        val score: Int,
        val confidence: Int
    ) : V3Decision()

    data class ShadowOnly(
        val score: Int,
        val confidence: Int,
        val reason: String
    ) : V3Decision()

    data class Rejected(val reason: String) : V3Decision()
    data class BlockFatal(val reason: String) : V3Decision()
    data class Blocked(val reason: String) : V3Decision()
    data class Error(val message: String) : V3Decision()
    data class NotReady(val reason: String) : V3Decision()

    fun shouldExecute(): Boolean = this is Execute

    companion object {
        fun execute(sizeSol: Double, band: String, confidence: Double, score: Int, breakdown: String = "") =
            Execute(sizeSol, band, confidence, score, breakdown)

        fun watch(score: Int, confidence: Int) = Watch(score, confidence)
        fun shadowOnly(score: Int, confidence: Int, reason: String) = ShadowOnly(score, confidence, reason)
        fun rejected(reason: String) = Rejected(reason)
        fun blockFatal(reason: String) = BlockFatal(reason)
        fun blocked(reason: String) = Blocked(reason)
        fun error(message: String) = Error(message)
        fun notReady(reason: String) = NotReady(reason)
    }
}

/**
 * V3 Execution Result
 */
sealed class V3ExecutionResult {
    data class Success(
        val txSignature: String?,
        val executedSol: Double,
        val executedPrice: Double?
    ) : V3ExecutionResult()

    data class Paper(val sizeSol: Double) : V3ExecutionResult()
    data class Shadow(val sizeSol: Double) : V3ExecutionResult()
    data class Failed(val error: String) : V3ExecutionResult()

    fun isSuccess(): Boolean = this is Success || this is Paper || this is Shadow

    companion object {
        fun success(txSignature: String?, executedSol: Double, executedPrice: Double?) =
            Success(txSignature, executedSol, executedPrice)

        fun paper(sizeSol: Double) = Paper(sizeSol)
        fun shadow(sizeSol: Double) = Shadow(sizeSol)
        fun failed(error: String) = Failed(error)
    }
}

/**
 * Execute request for callback
 */
data class ExecuteRequest(
    val mint: String,
    val symbol: String,
    val sizeSol: Double,
    val isBuy: Boolean,
    // V5.0.4032 — carry decision metadata across the V3→Executor bridge so
    // live execution cannot mask score=0/conf=0 as score=50 quality=V3.
    val score: Int? = null,
    val confidence: Int? = null,
    val band: String? = null,
)

/**
 * Execute result from callback
 */
data class ExecuteResult(
    val success: Boolean,
    val txSignature: String? = null,
    val executedSol: Double = 0.0,
    val executedPrice: Double? = null,
    val error: String? = null
)

/**
 * V3 Entry Record for outcome tracking
 */
data class V3EntryRecord(
    val mint: String,
    val symbol: String,
    val entryPrice: Double,
    val sizeSol: Double,
    val v3Score: Int,
    val v3Band: String,
    val v3Confidence: Double,
    val source: String,
    val liquidityUsd: Double,
    val isPaper: Boolean,
    val entryTime: Long
)
