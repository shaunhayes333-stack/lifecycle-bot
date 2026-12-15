package com.lifecyclebot.perps

import com.lifecyclebot.data.Trade

import com.lifecyclebot.engine.TradeHistoryStore

import com.lifecyclebot.collective.CollectiveSchema
import com.lifecyclebot.collective.CollectiveLearning
import com.lifecyclebot.collective.MarketsTradeRecord
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.v3.scoring.FluidLearningAI
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * V5.7.6: FOREX TRADER
 * Dedicated trading engine for currency pairs:
 * - Majors: EUR/USD, GBP/USD, USD/JPY, AUD/USD, USD/CAD, USD/CHF, NZD/USD
 * - Crosses: EUR/GBP, EUR/JPY, GBP/JPY, AUD/JPY, CAD/JPY, CHF/JPY
 * - Emerging: USD/MXN, USD/BRL, USD/INR, USD/CNY, USD/ZAR, USD/TRY, USD/RUB, USD/SGD, USD/HKD, USD/KRW
 * 
 * 24/5 trading (closed weekends) via Pyth Oracle price feeds
 */
object ForexTrader {
    private const val TAG = "ForexTrader"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    private const val MAX_POSITIONS = 100   // V5.9.100: user req — each trader can hold 100
    private const val SCAN_INTERVAL_MS = 15_000L  // 15 seconds (forex is fast)
    private const val DEFAULT_SIZE_PCT = 5.0  // 5% of balance per trade (matches TokenizedStockTrader)
    // V5.9.8: TP now dynamic via FluidLearningAI (static 3% removed)
    private const val SL_PERCENT = 2.0           // Tighter SL for forex
    private const val SPOT_TRADING_FEE_PERCENT = 0.005     // 0.5% for spot (1x)
    private const val LEVERAGE_TRADING_FEE_PERCENT = 0.01  // 1.0% for leverage (10x)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE - V5.7.6: SPOT + LEVERAGE positions
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val spotPositions = ConcurrentHashMap<String, ForexPosition>()      // 1x SPOT
    private val leveragePositions = ConcurrentHashMap<String, ForexPosition>()  // 10x LEVERAGE
    private val isRunning = AtomicBoolean(false)
    private val isEnabled = AtomicBoolean(true)
    private val isPaperMode = AtomicBoolean(true)
    private val scanCount = AtomicInteger(0)
    
    // V5.9.7: paperBalance now delegates to shared FluidLearning pool
    private var paperBalance: Double
        get() = com.lifecyclebot.engine.BotService.status.paperWalletSol
        set(@Suppress("UNUSED_PARAMETER") value) {
            com.lifecyclebot.engine.FluidLearning.forceSetBalance(
                com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol().coerceAtLeast(0.0))
        }
    private val totalTrades   = java.util.concurrent.atomic.AtomicInteger(0)
    private val winningTrades = java.util.concurrent.atomic.AtomicInteger(0)
    private val losingTrades  = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var totalPnlSol = 0.0
    @Volatile private var appCtx: android.content.Context? = null
    private val PREFS_NAME = "forex_trader_v1"
    private val KEY_BALANCE = "paper_balance"
    private val KEY_TRADES  = "total_trades"
    private val KEY_WINS    = "winning_trades"
    private val KEY_LOSSES  = "losing_trades"
    private val KEY_PNL     = "total_pnl_sol"
    private var engineJob: Job? = null
    private var monitorJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("ForexTrader"))
    // Process-owned exit worker, independent of entry scoring on the shared CPU pool.
    internal val monitorDispatcher8402 = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "forex-exit-monitor-8402").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class ForexPosition(
        val id: String,
        val market: PerpsMarket,
        val direction: PerpsDirection,
        val entryPrice: Double,
        var currentPrice: Double,
        val size: Double,
        val leverage: Double,
        val takeProfit: Double,
        val stopLoss: Double,
        val openTime: Long = System.currentTimeMillis(),
        var closeTime: Long? = null,
        var closePrice: Double? = null,
        var realizedPnl: Double? = null,
        val reasons: List<String> = emptyList(),
        val aiConfidence: Int = 50,
        var peakPnlPct: Double = 0.0,
        // V5.9.740 — stamp the open-mode of the position so the close path
        // routes correctly regardless of how the global isPaperMode flag has
        // moved between open and close. Default true is the safer assumption
        // for rehydrated positions that pre-date this field — we will never
        // try to fire a live Jupiter swap on a position that was actually
        // opened in paper. Operator (Bernard Griffin messenger 2026-05-14
        // 19:50): 'markets positions bought by the bot aren't appearing in
        // the host wallet'. Root cause was that paper-opened positions
        // survived a paper→live mode flip and were treated as live by every
        // downstream consumer (UI, close, accounting). Tagging open mode at
        // construction time is the structural fix.
        val isPaper: Boolean = true
    ) {
        fun getPnlPercent(): Double {
            val priceDiff = currentPrice - entryPrice
            val dirMultiplier = if (direction == PerpsDirection.LONG) 1 else -1
            return (priceDiff / entryPrice) * 100.0 * dirMultiplier * leverage
        }
        
        fun getPnlSol(): Double = size * (getPnlPercent() / 100.0)
        
        // V5.0.7299 — "never cap TP": the position carries its own strategy
        // target (takeProfit); the safety TP honours whichever is higher, via
        // FluidLearningAI.getMarketsUncappedTpPct (built for this, never called).
        fun shouldTakeProfit(): Boolean = getPnlPercent() >=
            com.lifecyclebot.v3.scoring.FluidLearningAI.getMarketsUncappedTpPct((if (entryPrice > 0.0 && takeProfit > 0.0) kotlin.math.abs(takeProfit - entryPrice) / entryPrice * 100.0 * leverage else 0.0))
        fun shouldStopLoss(): Boolean {
            val pnl = getPnlPercent()
            val floor = try {
                com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(
                    modeDefaultStop = SL_PERCENT,
                    currentPnlPct = pnl,
                    peakPnlPct = peakPnlPct.coerceAtLeast(pnl),
                    holdTimeSeconds = ((System.currentTimeMillis() - openTime) / 1000.0),
                    volatility = 35.0,
                )
            } catch (_: Throwable) { -SL_PERCENT }
            return pnl <= floor
        }
    }
    
    data class ForexSignal(
        val market: PerpsMarket,
        val direction: PerpsDirection,
        val score: Int,
        val confidence: Int,
        val price: Double,
        val priceChange24h: Double,
        val reasons: List<String>,
        val leverage: Double = 1.0,  // V5.7.6: 1.0 = SPOT, 10.0 = LEVERAGE
        /** V5.0.8535 §C14 — the ForexStrategy setup decided at analysis (with its RSI / reversal inputs) and its clock. */
        val setup8535: com.lifecyclebot.perps.strategy.ForexStrategy.ForexSetup? = null,
        val decidedAtMs8535: Long = 0L,
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // ENGINE CONTROL
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun initialize(context: android.content.Context? = null) {
        ErrorLogger.info(TAG, "💱 ForexTrader INITIALIZED")
        if (context != null) {
            try {
                PerpsPositionStore.init(context.applicationContext, "forex")
                val rehydrated = PerpsPositionStore.loadAll("forex")
                rehydrated.forEach { j ->
                    try {
                        val pos = forexPositionFromJson(j)
                        if (pos.leverage <= 1.0) spotPositions[pos.id]     = pos
                        else                     leveragePositions[pos.id] = pos
                    } catch (_: Exception) {}
                }
                if (rehydrated.isNotEmpty()) {
                    ErrorLogger.info(TAG, "💱 REHYDRATED ${rehydrated.size} forex positions (app-update recovery)")
                }
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "forex rehydrate failed: ${e.message}")
            }
        }
    }

    private fun forexPositionToJson(p: ForexPosition): org.json.JSONObject =
        org.json.JSONObject()
            .put("id", p.id).put("market", p.market.name).put("direction", p.direction.name)
            .put("entryPrice", p.entryPrice).put("currentPrice", p.currentPrice)
            .put("size", p.size).put("leverage", p.leverage)
            .put("takeProfit", p.takeProfit).put("stopLoss", p.stopLoss)
            .put("openTime", p.openTime).put("aiConfidence", p.aiConfidence)
            .put("reasons", org.json.JSONArray(p.reasons)).put("peakPnlPct", p.peakPnlPct)
            .put("isPaper", p.isPaper)  // V5.9.740

    private fun forexPositionFromJson(j: org.json.JSONObject): ForexPosition {
        val rArr = j.optJSONArray("reasons")
        val reasons = if (rArr != null) (0 until rArr.length()).map { rArr.optString(it, "") } else emptyList()
        return ForexPosition(
            id = j.getString("id"), market = PerpsMarket.valueOf(j.getString("market")),
            direction = PerpsDirection.valueOf(j.getString("direction")),
            entryPrice = j.getDouble("entryPrice"), currentPrice = j.getDouble("currentPrice"),
            size = j.getDouble("size"), leverage = j.optDouble("leverage", 1.0),
            takeProfit = j.getDouble("takeProfit"), stopLoss = j.getDouble("stopLoss"),
            openTime = j.optLong("openTime", System.currentTimeMillis()),
            reasons = reasons, aiConfidence = j.optInt("aiConfidence", 50),
            // V5.9.740 — default to PAPER for legacy entries with no isPaper
            // field. Legacy persistent positions all pre-date the live-mode
            // path so this is the safe assumption; we never want to acci-
            // dentally treat a paper-opened position as live on close.
            isPaper = j.optBoolean("isPaper", true),
        ).apply { peakPnlPct = j.optDouble("peakPnlPct", 0.0) }
    }

    private fun persistForexPositions() {
        try {
            val all = (spotPositions.values + leveragePositions.values).map { forexPositionToJson(it) }
            PerpsPositionStore.saveAll("forex", all)
        } catch (_: Exception) {}
    }
    
    fun start() {
        com.lifecyclebot.engine.truth.CanonicalEntryAuthority6540.markProducerStage6569(com.lifecyclebot.engine.truth.AssetClass.FOREX, "STARTED")
        if (isRunning.get()) {
            // Detect silent loop death — check if jobs are actually alive
            val engineAlive  = engineJob?.isActive == true
            val monitorAlive = monitorJob?.isActive == true
            if (engineAlive && monitorAlive) {
                ErrorLogger.debug(TAG, "Already running and jobs alive — skip restart")
                return
            }
            // Jobs died silently — force cleanup and restart
            ErrorLogger.warn(TAG, "⚠️ isRunning=true but jobs dead — force-restarting...")
            engineJob?.cancel()
            monitorJob?.cancel()
            isRunning.set(false)
        }
        // V5.0.6524 §FOREX_INITIAL_SCAN_GATE — operator audit Feb 2026:
        // start() unconditionally invoked runScanCycle() BEFORE the isEnabled
        // gate inside the main loop, so a disabled ForexTrader still opened
        // six FX positions in one shot (GBPJPY/CADJPY/EURJPY/AUDJPY/CHFJPY/
        // NZDJPY) and then never scanned again. Root cause matches the
        // operator's source-level audit exactly: BotService called start()
        // even after setEnabled(false), and the initial scan bypassed the
        // gate. Fix: refuse to start when disabled AND gate the initial
        // scan behind isEnabled just like the periodic scan. No disabled
        // trader may ever open a position, even a one-shot.
        if (!isEnabled.get()) {
            try {
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "FOREX_START_SKIPPED_DISABLED_6524",
                    "reason=isEnabled_false action=no_engine_launch",
                )
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FOREX_START_SKIPPED_DISABLED_6524")
            } catch (_: Throwable) {}
            return
        }
        isRunning.set(true)

        engineJob = scope.launch {
            ErrorLogger.info(TAG, "💱💱💱 ForexTrader ENGINE STARTED 💱💱💱")

            // Initial scan — V5.0.6524 gated behind isEnabled to match the
            // periodic scan below. A disabled trader must never run any scan.
            if (isEnabled.get()) {
                try {
                    runScanCycle()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ErrorLogger.error(TAG, "Initial scan error: ${e.message}", e)
                }
            }

            // Main loop
            while (isRunning.get()) {
                try {
                    delay(SCAN_INTERVAL_MS)
                    if (isEnabled.get()) {
                        runScanCycle()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ErrorLogger.error(TAG, "Scan cycle error: ${e.message}", e)
                }
            }
        }

        // Start position monitor
        monitorJob = scope.launch(monitorDispatcher8402) {
            while (isRunning.get()) {
                try {
                    delay(3000)  // Monitor forex more frequently
                    monitorPositions()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ErrorLogger.error(TAG, "Monitor error: ${e.message}", e)
                }
            }
        }
    }

    // V5.9.5: Call this from Activity/Service to provide context for persistence
    @Volatile private var ctxInited = false
    fun initContext(ctx: android.content.Context) {
        appCtx = ctx.applicationContext
        if (!ctxInited) {
            ctxInited = true
            loadState()
            ErrorLogger.info(TAG, "💱 initContext: state loaded for first time")
        } else {
            ErrorLogger.debug(TAG, "💱 initContext: already inited — skipping loadState to preserve running state")
        }
    }

    fun stop() {
        isRunning.set(false)
        engineJob?.cancel()
        monitorJob?.cancel()
        ErrorLogger.info(TAG, "💱 ForexTrader STOPPED")
    }

    /** Close all open positions immediately (called on STOP). */
    fun closeAllPositions(paperMode: Boolean? = null) {
        val all = (spotPositions.values.toList() + leveragePositions.values.toList())
            .filter { paperMode == null || it.isPaper == paperMode }
        all.forEach { pos ->
            try { val map = if (pos.leverage == 1.0) spotPositions else leveragePositions; closePosition(pos, map, "STOP — all positions closed") } catch (_: Exception) {}
        }
        ErrorLogger.info(TAG, "💱 All forex positions closed on STOP (${all.size} positions)")
    }

    suspend fun closePaperPositions8521(targetIds: Set<String>): com.lifecyclebot.engine.PaperStopLifecycle8521.CloseResult =
        com.lifecyclebot.engine.PaperStopLifecycle8521.closeObserved8521(targetIds, getAllPositions().map { p ->
            com.lifecyclebot.engine.PaperStopLifecycle8521.MarketPosition(p.id, p.isPaper, p.market) { mark ->
                val map = if (p.leverage == 1.0) spotPositions else leveragePositions
                map[p.id]?.takeIf { it.isPaper }?.let { current ->
                    current.currentPrice = mark.price
                    closePosition(current, map, "USER_STOP")
                }
            }
        })
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SCAN CYCLE - V5.7.6: SPOT + LEVERAGE
    // ═══════════════════════════════════════════════════════════════════════════
    
    private suspend fun runScanCycle() {
        scanCount.incrementAndGet()
        val scanNum = scanCount.get()
        com.lifecyclebot.engine.truth.CanonicalEntryAuthority6540.markProducerStage6569(com.lifecyclebot.engine.truth.AssetClass.FOREX, "SCAN_TICK")

        // V5.7.7: Check if weekend (Forex closed Sat-Sun) - use NY timezone
        val nyZone = java.util.TimeZone.getTimeZone("America/New_York")
        val cal = java.util.Calendar.getInstance(nyZone)
        val dayOfWeek = cal.get(java.util.Calendar.DAY_OF_WEEK)
        if (dayOfWeek == java.util.Calendar.SATURDAY || dayOfWeek == java.util.Calendar.SUNDAY) {
            ErrorLogger.info(TAG, "💱 SCAN #$scanNum SKIPPED - Forex markets CLOSED (Weekend)")
            com.lifecyclebot.engine.truth.CanonicalEntryAuthority6540.completeProducerWindow6569(com.lifecyclebot.engine.truth.AssetClass.FOREX, isEnabled.get(), isRunning.get(), "SOURCE_CLOSED_WEEKEND")
            return
        }

        
        val totalPositions = spotPositions.size + leveragePositions.size
        ErrorLogger.info(TAG, "💱 ═══════════════════════════════════════════════")
        ErrorLogger.info(TAG, "💱 FOREX SCAN #$scanNum | spot=${spotPositions.size} | lev=${leveragePositions.size} | total=$totalPositions/$MAX_POSITIONS | balance=${"%.2f".format(paperBalance)} SOL")
        
        // Get all forex markets — in live mode, only EURUSD/EUR has a real on-chain route
        // via EURC (Circle-native EUR stablecoin). All other pairs have no tokenized Solana
        // mint and will never execute live. Filter them out in live mode.
        val forexMarkets = PerpsMarket.values().filter {
            it.isForex && (isPaperMode.get() || TokenizedAssetRegistry.hasRealRoute(it.symbol))
        }
        ErrorLogger.info(TAG, "💱 Found ${forexMarkets.size} forex pairs${if (!isPaperMode.get()) " [LIVE-ROUTED]" else " [PAPER]"}: ${forexMarkets.map { it.symbol }}")
        
        val spotSignals = mutableListOf<ForexSignal>()
        val leverageSignals = mutableListOf<ForexSignal>()
        
        for (market in forexMarkets) {
            currentCoroutineContext().ensureActive()
            try {
                val data = PerpsMarketDataFetcher.getMarketData(market)
                if (data.price > 0.0) com.lifecyclebot.engine.truth.CanonicalEntryAuthority6540.markProducerStage6569(com.lifecyclebot.engine.truth.AssetClass.FOREX, "MARKET_DATA_OK")
                if (data.price <= 0) {
                    ErrorLogger.warn(TAG, "💱 ${market.symbol}: SKIPPED - price=0")
                    continue
                }
                
                // V5.7.6: Use FLUID thresholds from FluidLearningAI
                val spotScoreThresh = FluidLearningAI.getMarketsSpotScoreThreshold()
                val spotConfThresh = FluidLearningAI.getMarketsSpotConfThreshold()
                val levScoreThresh = FluidLearningAI.getMarketsLeverageScoreThreshold()
                
                val signal = analyzeMarket(market, data)
                if (signal != null) com.lifecyclebot.engine.truth.CanonicalEntryAuthority6540.markProducerStage6569(com.lifecyclebot.engine.truth.AssetClass.FOREX, "RAW_SIGNAL")
                // V5.9.328: Trust gate — halt new entries when ForexAI is DISTRUSTED
                val forexTrust = try { com.lifecyclebot.v4.meta.StrategyTrustAI.getTrustLevel("ForexAI") } catch (_: Exception) { null }
                if (!isPaperMode.get() && (forexTrust == com.lifecyclebot.v4.meta.TrustLevel.DISTRUSTED)) {
                    ErrorLogger.warn(TAG, "💱 ${market.symbol}: TRUST_GATE — ForexAI DISTRUSTED, skipping entry")
                    continue
                }
                if (isPaperMode.get() && forexTrust == com.lifecyclebot.v4.meta.TrustLevel.DISTRUSTED) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_FUNNEL_6567|FAMILY=FOREX|STAGE=PAPER_TRUST_ADVISORY") } catch (_: Throwable) {}
                }
                if (signal != null && (isPaperMode.get() || (signal.score >= spotScoreThresh && signal.confidence >= spotConfThresh))) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_FUNNEL_6567|FAMILY=FOREX|STAGE=SIGNAL_SELECTED") } catch (_: Throwable) {}
                    // SPOT signal if no spot position
                    if (!spotPositions.values.any { it.market == market }) {
                        spotSignals.add(signal.copy(leverage = 1.0))
                    }
                    // LEVERAGE signal - uses fluid threshold (only if UI toggle allows)
                    if (preferLeverage.get() && (isPaperMode.get() || signal.score >= levScoreThresh) && !leveragePositions.values.any { it.market == market }) {
                        leverageSignals.add(signal.copy(leverage = 10.0))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorLogger.error(TAG, "💱 ${market.symbol} EXCEPTION: ${e.message}")
            }
        }
        
        com.lifecyclebot.engine.truth.CanonicalEntryAuthority6540.completeProducerWindow6569(com.lifecyclebot.engine.truth.AssetClass.FOREX, isEnabled.get(), isRunning.get(), "spot=${spotSignals.size} leverage=${leverageSignals.size} mode=${if (isPaperMode.get()) "PAPER" else "LIVE"}")

        // Execute top SPOT signals
        val topSpotSignals = spotSignals.sortedByDescending { it.score }.take(25)  // V5.9.128: raised from 5
        if (topSpotSignals.isNotEmpty()) {
            ErrorLogger.info(TAG, "💱 TOP SPOT: ${topSpotSignals.map { "${it.market.symbol}(${it.score})" }}")
        }
        
        // Execute top LEVERAGE signals
        val topLeverageSignals = leverageSignals.sortedByDescending { it.score }.take(10)  // V5.9.128: raised from 3
        if (topLeverageSignals.isNotEmpty()) {
            ErrorLogger.info(TAG, "💱 TOP LEVERAGE: ${topLeverageSignals.map { "${it.market.symbol}(${it.score})" }}")
        }
        ErrorLogger.info(TAG, "💱 ═══════════════════════════════════════════════")
        
        for (signal in topSpotSignals) {
            currentCoroutineContext().ensureActive()
            if (spotPositions.size + leveragePositions.size >= MAX_POSITIONS) break
            executeSignal(signal, spotPositions, "💰 SPOT")
        }
        if (preferLeverage.get()) {
            for (signal in topLeverageSignals) {
            currentCoroutineContext().ensureActive()
                if (spotPositions.size + leveragePositions.size >= MAX_POSITIONS) break
                executeSignal(signal, leveragePositions, "⚡ 10x")
            }
        }
    }
    
    private suspend fun analyzeMarket(market: PerpsMarket, data: PerpsMarketData): ForexSignal? {
        val reasons = mutableListOf<String>()
        val layerVotes = mutableMapOf<String, PerpsDirection>()
        var score = 50
        var confidence = 50

        val change = data.priceChange24hPct

        // V5.0.6633 §P0-G — stamp analyzer entry so operator can grep
        //   the exact per-symbol Forex funnel loss between analyzer
        //   front door and executable queue.
        try {
            com.lifecyclebot.engine.truth.CrossAssetRawSignalReceipt6633.stamp(
                com.lifecyclebot.engine.truth.AssetClass.FOREX,
                market.symbol,
                com.lifecyclebot.engine.truth.CrossAssetRawSignalReceipt6633.Stage.ANALYZE_ENTERED,
            )
        } catch (_: Throwable) {}

        // V5.9.376 — consult the dedicated forex strategy for session-aware,
        // bidirectional, pip-based decision. If it stands down (off-session
        // or insufficient edge), skip this pair entirely.
        // V5.0.8535 §C14 — RSI / reversal from OBSERVED ticks only (the seeded tape is a shape drawn from a synthesised
        // 24h range); unknown is null, not a 50 that reads as "neither".
        val rsiVal: Double? = try { com.lifecyclebot.perps.PerpsAdvancedAI.observedRsi8535(market)?.rsi } catch (_: Exception) { null }
        val isOversold = rsiVal != null && rsiVal < 30.0
        val isOverbought = rsiVal != null && rsiVal > 70.0
        val decidedAt8535 = System.currentTimeMillis()
        val setup = com.lifecyclebot.perps.strategy.ForexStrategy.decide(
            symbol = market.symbol,
            price = data.price,
            priceChange24hPct = change,
            rsi = rsiVal,
            isOversold = isOversold,
            isOverbought = isOverbought,
        ) ?: run {
            ErrorLogger.debug(TAG, "💱 ${market.symbol}: ForexStrategy stand-down (off-session or no edge)")
            try {
                com.lifecyclebot.engine.truth.CrossAssetRawSignalReceipt6633.stamp(
                    com.lifecyclebot.engine.truth.AssetClass.FOREX,
                    market.symbol,
                    com.lifecyclebot.engine.truth.CrossAssetRawSignalReceipt6633.Stage.ANALYZE_STOOD_DOWN,
                    com.lifecyclebot.engine.truth.CrossAssetRawSignalReceipt6633.Verdict.WAIT,
                    reason = "forex_strategy_stand_down",
                )
            } catch (_: Throwable) {}
            return null
        }
        val direction = setup.direction
        score += (setup.conviction - 40).coerceAtLeast(0)
        confidence += (setup.conviction - 40).coerceAtLeast(0)
        reasons.addAll(setup.reasons.map { "🎯 $it" })
        reasons.add("🎯 Setup: ${setup.direction.symbol} · ${setup.pairClass} · ${setup.session} · " +
            "TP=${setup.tpPips.toInt()}p SL=${setup.slPips.toInt()}p lev=${"%.1f".format(setup.leverage)}x")
        layerVotes["ForexStrategy"] = direction
        
        // 1. Momentum analysis — V5.0.7403 directionally honest.
        val momentumDirection7403 = if (change >= 0.0) PerpsDirection.LONG else PerpsDirection.SHORT
        val momentumAligned7403 = momentumDirection7403 == direction
        if (momentumAligned7403) {
            when {
                abs(change) > 1.0 -> { score += 18; confidence += 12; reasons.add("🔥 Trend-aligned forex move " + "%.2f".format(change) + "%") }
                abs(change) > 0.5 -> { score += 10; confidence += 7; reasons.add("📈 Trend-aligned move " + "%.2f".format(change) + "%") }
                abs(change) > 0.2 -> { score += 4; reasons.add("📊 Mild aligned move " + "%.2f".format(change) + "%") }
            }
            if (abs(change) > 0.2) layerVotes["Momentum"] = direction
        } else {
            if (abs(change) > 1.0) score -= 5
            reasons.add("↩️ Counter-trend setup: momentum opposes entry")
        }

        // 2. Major pair boost (more liquid, safer)
        val majorPairs = listOf("EURUSD", "GBPUSD", "USDJPY", "AUDUSD", "USDCAD", "USDCHF", "NZDUSD")
        if (market.symbol in majorPairs) {
            confidence += 10
            reasons.add("💎 Major pair - high liquidity (execution confidence)")
        }
        
        // 3. Cross pair analysis
        val crossPairs = listOf("EURGBP", "EURJPY", "GBPJPY", "AUDJPY", "CADJPY", "CHFJPY")
        if (market.symbol in crossPairs) {
            confidence += 3
            reasons.add("🔀 Cross pair (context only)")
        }
        
        // 4. Emerging market pairs (higher volatility, higher risk/reward)
        val emPairs = listOf("USDMXN", "USDBRL", "USDINR", "USDCNY", "USDZAR", "USDTRY", "USDRUB", "USDSGD", "USDHKD", "USDKRW")
        if (market.symbol in emPairs) {
            confidence -= 5
            reasons.add("🌍 EM pair - volatility/liquidity risk")
        }
        
        // 5. V5.0.7403 — pair identity/fame is not directional alpha.
        // Liquidity characteristics are already represented in confidence.

        // 6. Technical analysis via PerpsAdvancedAI (FULL AI INTEGRATION)
        try {
            // V5.9.172 — seed history from real 24h OHLC so RSI/MACD aren't stuck at 50.
            PerpsAdvancedAI.seedHistoryFromOHLC(market, data.price, data.high24h, data.low24h, data.volume24h)
            PerpsAdvancedAI.recordPrice(market, data.price, data.volume24h)
            val technicals = PerpsAdvancedAI.analyzeTechnicals(market)
            
            if (technicals.recommendation == direction) {
                score += 10
                confidence += 10
                reasons.add("📊 RSI: ${"%.0f".format(technicals.rsi)}")
                layerVotes["Technical"] = direction
            }
            
            if (technicals.isOversold && direction == PerpsDirection.LONG) {
                score += 15
                reasons.add("📉 Oversold bounce")
            }
            if (technicals.isOverbought && direction == PerpsDirection.SHORT) {
                score += 15
                reasons.add("📈 Overbought short")
            }
        } catch (_: Exception) {}
        
        // 7. Volume analysis
        try {
            val volume = PerpsAdvancedAI.analyzeVolume(market)
            if (volume.isSpike) {
                score += when (volume.spikeStrength) {
                    "EXTREME" -> 20
                    "STRONG" -> 15
                    "MILD" -> 10
                    else -> 0
                }
                reasons.add("📊 Volume ${volume.spikeStrength} (activity, not direction)")
                if (momentumAligned7403 || layerVotes["Technical"] == direction) {
                    layerVotes["VolumeConfirm"] = direction
                }
            }
        } catch (_: Exception) {}
        
        // 8. Support/Resistance
        try {
            val sr = PerpsAdvancedAI.analyzeSupportResistance(market, data.price)
            if (sr.nearSupport && direction == PerpsDirection.LONG) {
                score += 10
                reasons.add("📍 Near support")
            }
            if (sr.nearResistance && direction == PerpsDirection.SHORT) {
                score += 10
                reasons.add("📍 Near resistance")
            }
        } catch (_: Exception) {}
        
        // 9. Fluid Learning progress
        try {
            val progress = FluidLearningAI.getLearningProgress()
            if (progress > 50) {
                confidence += 5
                reasons.add("📚 Learning: ${progress.toInt()}%")
            }
        } catch (_: Exception) {}
        
        // 10. Pattern memory check
        try {
            val technicals = PerpsAdvancedAI.analyzeTechnicals(market)
            val patternConf = PerpsAdvancedAI.getPatternConfidence(market, direction, technicals)
            if (patternConf > 60) {
                score += 10
                confidence += 10
                reasons.add("🧠 Pattern WR: ${"%.0f".format(patternConf)}%")
            }
        } catch (_: Exception) {}
        
        // V5.9.445 — CONFLUENCE GATE. Require ≥2 layerVotes so starved
        // signals (only ForexStrategy + Momentum voting, technicals at
        // neutral defaults) don't reach execution. See TokenizedStockTrader
        // for the root-cause writeup.
        if (layerVotes.size < 2) {
            return null
        }
        // Floor for paper mode learning
        // V5.9.328: Removed score/confidence floors — inflating scores was injecting
        // blind NEUTRAL signals. Quality gate in runScanCycle handles thresholds.
        reasons.add("📚 Learning: quality-gated mode")
        
        return ForexSignal(
            market = market,
            direction = direction,
            score = score.coerceIn(0, 100),
            confidence = confidence.coerceIn(0, 100),
            price = data.price,
            priceChange24h = change,
            reasons = reasons,
            setup8535 = setup,
            decidedAtMs8535 = decidedAt8535,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // EXECUTION - V5.7.6b: SPOT + LEVERAGE + LIVE mode
    // ═══════════════════════════════════════════════════════════════════════════
    
    private suspend fun executeSignal(signal: ForexSignal, positionMap: ConcurrentHashMap<String, ForexPosition>, typeLabel: String) {
        // V5.9.113: enforce one-position-per-symbol across spot+leverage maps.
        // The close path sells the ENTIRE on-chain balance of the target mint,
        // which would orphan a twin position if both spot and leverage versions
        // exist for the same symbol.
        val symbol = signal.market.symbol
        if (spotPositions.values.any { it.market.symbol == symbol } ||
            leveragePositions.values.any { it.market.symbol == symbol }) {
            ErrorLogger.info(TAG, "💱 Skipping $symbol — already have an open position")
            return
        }

        // V5.9.130: full V3 stack gate — same 41 AI layers as memetrader.
        try {
            val verdict = PerpsUnifiedScorerBridge.scoreForEntry(
                symbol = symbol,
                assetClass = "FOREX",
                price = signal.price,
                technicalScore = signal.score,
                technicalConfidence = signal.confidence,
                liqUsd = 100_000_000.0,  // forex is ultra-deep
                mcapUsd = 1_000_000_000.0,
                priceChangePct = signal.priceChange24h,
                direction = signal.direction.name,
            )
            if (!verdict.shouldEnter) {
                ErrorLogger.debug(TAG, "💱 V3 veto: $symbol blended=${verdict.blendedScore}")
                return
            }
            ErrorLogger.info(TAG, "💱 V3 PASS: $symbol v3=${verdict.v3Score} blended=${verdict.blendedScore}")
        } catch (_: Exception) {}
        // V5.7.7 FIX: Refresh live wallet balance if uninitialized (0) — prevents all trades being silently blocked
        // V5.9.600 BUG-5 FIX: always refresh live balance before sizing
        if (!isPaperMode.get()) {
            try {
                val freshSol = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: 0.0
                if (freshSol > 0) liveWalletBalance = freshSol
            } catch (_: Exception) {}
        }
        if (!isPaperMode.get() && liveWalletBalance <= 0.0) {
            try {
                val fresh = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: 0.0
                if (fresh > 0) updateLiveBalance(fresh)
            } catch (_: Exception) {}
        }
        val balance = getEffectiveBalance()
        // V5.9.93: fluid sizing — scale base 5% by conviction (0.45x..2.00x)
        val sizeMult = PerpsFluidSizing.sizeMultiplier(signal.score, signal.confidence)
        val requestedSizeSol = (balance * DEFAULT_SIZE_PCT / 100.0 * sizeMult).coerceAtLeast(0.01)
        val paper7835 = isPaperMode.get()
        // V5.0.8169 — handoff marker precedes the canonical submit in both modes (was paper-only, after it).
        try { com.lifecyclebot.engine.ForensicLogger.phase(com.lifecyclebot.engine.ForensicLogger.PHASE.LANE_EVAL, signal.market.symbol, "lane=MARKETS_FOREX source=CANONICAL_HANDOFF_6566 score=${signal.score} confidence=${signal.confidence} mode=${if (isPaperMode.get()) "PAPER" else "LIVE"}") } catch (_: Throwable) {}
        val admission6565 = com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.submit(
            com.lifecyclebot.engine.truth.CanonicalAssetEntryCandidate6551(
                assetId = signal.market.symbol, symbol = signal.market.symbol,
                assetClass = com.lifecyclebot.engine.truth.AssetClass.FOREX,
                mode = if (paper7835) "PAPER" else "LIVE", direction = signal.direction.name, requestedVenue = if (paper7835) "PAPER_FOREX" else "MARKETS_SPOT",
                adapter = "ForexTrader", source = "ForexTrader", specialist = "FOREX",
                score = signal.score.toDouble(), confidence = 1.0,
                evidence = mapOf("upstreamConfidence" to signal.confidence.toString(), "walletSol" to balance.toString(),
                    com.lifecyclebot.engine.truth.SpotScale8418.evidence(signal.market.isCrypto, signal.leverage)),
                requestedSizeSol = requestedSizeSol, price = signal.price, routeAvailable = paper7835 || TokenizedAssetRegistry.mintFor(signal.market.symbol) != null,
                candidateVersion = com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(signal.market.symbol),
                diagnosticSignal = "BUY",
            )
        )
        val executionIntent6565 = when (admission6565) {
            is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Allowed -> admission6565.intent
            is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Probe -> admission6565.intent
            is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Blocked -> {
                ErrorLogger.warn(TAG, "OPEN AUTH REJECTED: ${signal.market.symbol} ${admission6565.reason}")
                return
            }
            is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Deferred -> {
                ErrorLogger.warn(TAG, "OPEN AUTH DEFERRED: ${signal.market.symbol} ${admission6565.reason}")
                return
            }
        }
        if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() != paper7835) {
            com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markFailed(executionIntent6565, "MODE_CHANGED_BEFORE_DISPATCH_7835")
            return
        }
        val positionSizeSol = executionIntent6565.resolvedSize
        if (balance < positionSizeSol) {
            com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markFailed(executionIntent6565, "INSUFFICIENT_CURRENT_BALANCE_7835")
            return
        }

        // V5.9.114: REMOVED the V5.9.110 early-return live branch so live
        // runs the same sizing/TP/SL pipeline as paper. Live swap fires
        // below where paper debits the paper wallet (unified path).
        
        // V5.0.8535 §C14 — the setup decided at analysis (with its RSI / reversal inputs and frozen clock) is the
        // contract: it is repriced at the fill, never re-decided. The old path called decide() again WITHOUT the RSI
        // inputs and took that second thesis' stops (or the generic optimiser's) under the first thesis' direction.
        // An expired or direction-mismatched setup cancels the entry.
        val strategySetup = signal.setup8535
        if (strategySetup == null || strategySetup.direction != signal.direction) {
            com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markFailed(executionIntent6565, "FOREX_SETUP_MISSING_8535")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FOREX_SETUP_MISSING_8535") } catch (_: Throwable) {}
            return
        }
        val setupNow9320 = System.currentTimeMillis()
        val setupAgeMs8535 = setupNow9320 - signal.decidedAtMs8535
        if (!com.lifecyclebot.perps.strategy.ForexStrategy.setupCurrent9320(signal.decidedAtMs8535, setupNow9320)) {
            com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markFailed(executionIntent6565, "FOREX_SETUP_EXPIRED_8535")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FOREX_SETUP_EXPIRED_8535") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "💱 ${signal.market.symbol}: setup expired (${setupAgeMs8535 / 1000}s) — entry cancelled, not re-decided")
            return
        }
        val tpPct = com.lifecyclebot.perps.strategy.ForexStrategy.pipsToPct(signal.market.symbol, strategySetup.tpPips, signal.price)
        val slPct = com.lifecyclebot.perps.strategy.ForexStrategy.pipsToPct(signal.market.symbol, strategySetup.slPips, signal.price)

        val tp = if (signal.direction == PerpsDirection.LONG) {
            signal.price * (1 + tpPct / 100)
        } else {
            signal.price * (1 - tpPct / 100)
        }
        
        val sl = if (signal.direction == PerpsDirection.LONG) {
            signal.price * (1 - slPct / 100)
        } else {
            signal.price * (1 + slPct / 100)
        }
        
        val position = ForexPosition(
            id = "${if (signal.leverage == 1.0) "SPOT" else "LEV"}_${signal.market.symbol}_${System.currentTimeMillis()}",
            market = signal.market,
            direction = signal.direction,
            entryPrice = signal.price,
            currentPrice = signal.price,
            size = positionSizeSol,
            leverage = signal.leverage,
            takeProfit = tp,
            stopLoss = sl,
            reasons = signal.reasons,
            // V5.9.740 — stamp the open-mode so the close path routes
            // correctly even if the operator flips paperMode mid-position.
            isPaper = paper7835,
        )
        
        
        // V5.9.114: UNIFIED capital move. Paper debits paper; live fires
        // Jupiter swap at same positionSizeSol. Live failure rolls back.
        if (paper7835) {
                        val canonicalOpen6486 = com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.open(
                positionId = position.id, mint = position.market.symbol, symbol = position.market.symbol,
                lane = "FOREX", source = "ForexTrader",
                costSol = positionSizeSol, feeSol = positionSizeSol * (if (signal.leverage == 1.0) SPOT_TRADING_FEE_PERCENT else LEVERAGE_TRADING_FEE_PERCENT),
                entryScore = signal.score.toInt(),
                // V5.0.6525 §ASSET_CLASS + §ENTRY_PRICE — do NOT throw away
                // the live FX quote. Persist signal.price so the canonical
                // row has an economically valid entryPriceUsd, and stamp
                // the class so the exit mark router does not shovel
                // "GBPJPY" into Birdeye/DexScreener/pump.fun on refresh.
                assetClass = com.lifecyclebot.engine.truth.AssetClass.FOREX,
                entryPriceUsd = signal.price,
                entryPriceSource = "ForexTrader/signal.price",
                executionIntent = executionIntent6565,
            )
            if (!canonicalOpen6486.applied) {
                com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markFailed(executionIntent6565, canonicalOpen6486.reason)
                ErrorLogger.warn(TAG, "PAPER OPEN REJECTED: ${position.market.symbol} ${canonicalOpen6486.reason}")
                return
            }
com.lifecyclebot.engine.FluidLearning.recordPaperBuy("ForexTrader", positionSizeSol.coerceAtLeast(0.0))
            // V5.9.171 — local orphan failsafe.
            try {
                com.lifecyclebot.collective.LocalOrphanStore.recordOpen(
                    trader = "Forex",
                    posId = position.id,
                    sizeSol = positionSizeSol,
                    symbol = signal.market.symbol,
                )
            } catch (_: Exception) {}
        } else {
            if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) {
                com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markFailed(executionIntent6565, "MODE_CHANGED_BEFORE_DISPATCH_7835")
                return
            }
            com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markDispatch(executionIntent6565)
            val liveFill7835 = executeLiveTradeAtSize(position.id, signal, typeLabel, positionSizeSol, executionIntent6565)
            if (liveFill7835.state == MarketsLiveExecutor.FillState6486.PENDING_PROOF) {
                // Submission already owns a canonical pending position. Keep its reservation.
                return
            }
            if (!liveFill7835.confirmed) {
                com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markFailed(executionIntent6565, "LIVE_DISPATCH_NOT_CONFIRMED_7835")
                positionMap.remove(position.id)
                persistForexPositions()
                ErrorLogger.warn(TAG, "🔴 LIVE forex trade failed: ${signal.market.symbol} — rolled back")
                return
            }
            com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.markConfirmed(executionIntent6565, position.id)
            // V5.9.600 BUG-5 FIX: immediately deduct committed capital so next concurrent open sizes correctly
            liveWalletBalance = (liveWalletBalance - positionSizeSol).coerceAtLeast(0.0)
        }
        
positionMap[position.id] = position
        persistForexPositions()

        ErrorLogger.info(TAG, "💱 OPENED: $typeLabel ${signal.direction.emoji} ${signal.market.symbol} @ ${signal.price.fmt(5)} | size=${positionSizeSol}◎ | score=${signal.score}")

        // V5.9.130: register V3 entry for real-accuracy close loop.
        // V5.9.170: feed entry reason chain into the education layer.
        try {
            PerpsUnifiedScorerBridge.registerEntry(
                symbol = signal.market.symbol,
                assetClass = "FOREX",
                direction = signal.direction.name,
                entryPrice = signal.price,
                entryLiqUsd = 100_000_000.0,
                v3Score = signal.score,
                entryReason = signal.reasons.take(6).joinToString("|").ifBlank { "Forex:${signal.direction.name}" },
                traderSource = "Forex",
                entryOwnerKeyA11 = ForexLiveOutcomeA11.entryKey(position.id, position.isPaper),
            )
        } catch (_: Exception) {}
        
        // V5.7.6b: Record trade start for Markets learning counter
        try {
            FluidLearningAI.recordMarketsTradeStart()
        } catch (_: Exception) {}
    }
    
    /** V5.7.6b: Execute LIVE trade via MarketsLiveExecutor */
    /** V5.9.114: LIVE swap at caller-supplied size (paper-matched). */
    private suspend fun executeLiveTradeAtSize(positionId: String, signal: ForexSignal, typeLabel: String, sizeSol: Double, ticket7914: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent? = null): MarketsLiveExecutor.MarketsFill6486 {
        ErrorLogger.info(TAG, "🔴 LIVE FOREX TRADE: ${signal.direction.emoji} ${signal.market.symbol} size=${sizeSol.fmt(4)}◎")
        val fill6486 = MarketsLiveExecutor.executeLiveTradeProof6486(
            positionId = positionId,
            market = signal.market,
            direction = signal.direction,
            sizeSol = sizeSol,
            leverage = signal.leverage,
            priceUsd = signal.price,
            traderType = "Forex",
            sealedIntent7914 = ticket7914,
        )
        val success = fill6486.confirmed
        val txSignature = fill6486.signature
        if (fill6486.state == MarketsLiveExecutor.FillState6486.PENDING_PROOF) {
            ErrorLogger.warn(TAG, "LIVE signature pending proof: ${signal.market.symbol} positionId=$positionId sig=${txSignature?.take(16)}")
        }
        if (success) {
            ErrorLogger.info(TAG, "🔴 LIVE SUCCESS: ${signal.market.symbol} | tx=${txSignature?.take(16) ?: "bridge"}")
            try {
                val newBalance = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: liveWalletBalance
                updateLiveBalance(newBalance)
            } catch (_: Exception) {}
            return fill6486
        }
        return fill6486
    }


    
    private suspend fun monitorPositions() {
        spotPositions.values.toList().forEach { position ->
            currentCoroutineContext().ensureActive()
            monitorSinglePosition(position, spotPositions)
        }
        leveragePositions.values.toList().forEach { position ->
            currentCoroutineContext().ensureActive()
            monitorSinglePosition(position, leveragePositions)
        }
    }
    
    private suspend fun monitorSinglePosition(position: ForexPosition, positionMap: ConcurrentHashMap<String, ForexPosition>) {
        try {
            val data = PerpsMarketDataFetcher.getMarketData(position.market)
            if (data.price > 0) {
                position.currentPrice = data.price
                com.lifecyclebot.engine.truth.ExecutionSpineAcceptanceWindow6647.onTraderExitEvaluation8077(position.id, position.isPaper)

                val holdSec = (System.currentTimeMillis() - position.openTime) / 1000
                val pnlPct = position.getPnlPercent()
                val peakPnl = position.peakPnlPct.coerceAtLeast(pnlPct)
                position.peakPnlPct = peakPnl
                val priceVel = if (holdSec > 30) pnlPct / (holdSec / 60.0) else 0.0

                val assessment = com.lifecyclebot.engine.SymbolicExitReasoner.assess(
                    currentPnlPct = pnlPct, peakPnlPct = peakPnl,
                    entryConfidence = position.aiConfidence.toDouble(),
                    tradingMode = "ForexAI", holdTimeSec = holdSec,
                    priceVelocity = priceVel, symbol = position.market.symbol
                )
                when (assessment.suggestedAction) {
                    com.lifecyclebot.engine.SymbolicExitReasoner.Action.EXIT ->
                        closePosition(position, positionMap, "AI_EXIT: ${assessment.primarySignal}")
                    com.lifecyclebot.engine.SymbolicExitReasoner.Action.PARTIAL ->
                        partialPosition6566(position, positionMap, "AI_PARTIAL: ${assessment.primarySignal}")
                    else -> {
                        if (position.shouldStopLoss()) closePosition(position, positionMap, "FLUID_SL_SAFETY")
                        else if (position.shouldTakeProfit()) closePosition(position, positionMap, "TP_SAFETY")
                    }
                }
            }
        } catch (_: Exception) {}
    }
    
    private fun partialPosition6566(position: ForexPosition, positionMap: ConcurrentHashMap<String, ForexPosition>, reason: String) {
        if (!position.isPaper) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_PARTIAL_DEFERRED_NO_CONFIRMED_ADAPTER_6566_FOREX") } catch (_: Throwable) {}
            return
        }
        val feeRate = if (position.leverage == 1.0) SPOT_TRADING_FEE_PERCENT else LEVERAGE_TRADING_FEE_PERCENT
        val receipt = com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.partial(
            position.id, position.market.symbol, position.market.symbol, 0.5,
            position.getPnlPercent(), feeRate, reason,
            exitMarkUsd8418 = position.currentPrice,   // V5.0.8418 — the observed exit mark rides the durable row
        )
        if (!receipt.applied) {
            ErrorLogger.warn(TAG, "PAPER PARTIAL REJECTED: ${position.market.symbol} ${receipt.reason}")
            return
        }
        val updated = position.copy(size = receipt.remainingCostSol)
        positionMap[position.id] = updated
        persistForexPositions()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_PARTIAL_APPLIED_6566_FOREX") } catch (_: Throwable) {}
    }

    private fun closePosition(position: ForexPosition, positionMap: ConcurrentHashMap<String, ForexPosition>, reason: String) {
        val grossPnl = position.getPnlSol()
        val feePercent = if (position.leverage == 1.0) SPOT_TRADING_FEE_PERCENT else LEVERAGE_TRADING_FEE_PERCENT
        val totalFeeSol = position.size * feePercent * 2  // fee on open + close
        val pnl = grossPnl - totalFeeSol
        val pnlPct = position.getPnlPercent() - (totalFeeSol / position.size * 100)
        val isWin = pnl >= 0
        if (position.isPaper) {
            val canonicalClose6486 = com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.close(
                exitMarkUsd = position.currentPrice,
                positionId = position.id, mint = position.market.symbol, symbol = position.market.symbol,
                grossProceedsSol = (position.size + grossPnl).coerceAtLeast(0.0),
                sellFeeSol = position.size * feePercent, exitReason = reason,
                terminalSequence = System.currentTimeMillis(),
            )
            if (!canonicalClose6486.applied) {
                // V5.0.9017 — only a lot already terminal in the canonical book (closed, or retired as unsellable) loses its copy here
                if (com.lifecyclebot.engine.PaperStopLifecycle8521.confirmedClosed(position.id)) {
                    spotPositions.remove(position.id)
                    leveragePositions.remove(position.id)
                    persistForexPositions()
                }
                ErrorLogger.warn(TAG, "PAPER CLOSE REJECTED: ${position.market.symbol} ${canonicalClose6486.reason}")
                return
            }
        }

        // V5.9.721-FIX: fast shutdown path — skip heavy AI learning on bot stop.
        if (com.lifecyclebot.engine.BotService.isShuttingDown && position.isPaper) {
            // V5.9.740: route on position.isPaper, not global isPaperMode.
            if (position.isPaper) {
                try { /* V5.0.6972 — pass the REAL exit reason and regime. Both parameters existed and every caller let them default to UNKNOWN@NEUT, collapsing the entire exit-tag learner into one bucket. */ com.lifecyclebot.engine.FluidLearning.recordPaperSell(position.market.symbol, position.size, pnl, reason, regimeTag6972()) } catch (_: Exception) {}
            }
            ErrorLogger.info(TAG, "🏃 FAST_CLOSE [${position.market.symbol}] on shutdown — AI learning skipped")
            positionMap.remove(position.id)
            persistForexPositions()
            try { com.lifecyclebot.collective.LocalOrphanStore.clear(position.id) } catch (_: Exception) {}
            return
        }

        // V5.9.171 — clear local orphan record (paper capital being returned).
        try { com.lifecyclebot.collective.LocalOrphanStore.clear(position.id) } catch (_: Exception) {}

        var scorerReturnA11: Double? = if (position.isPaper) pnlPct else null

        // V5.7.7 FIX: Execute live on-chain close — MUST wait for result.
        // V5.9.740 — route on position.isPaper, NOT the global isPaperMode
        // flag. A paper-opened position must always close via paper
        // accounting even if the operator flipped to live after it opened
        // (and vice-versa for the rare reverse case). Without this guard
        // paper positions get fed into MarketsLiveExecutor.closeLivePosition
        // which tries to Jupiter-swap-out forex pairs that have no on-chain
        // mint, returns failure, and the close path 'kept open' branch
        // strands the position in the UI forever.
        if (!position.isPaper) {
            var closeSuccess = false
            try {
                closeSuccess = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    val close6486 = MarketsLiveExecutor.closeLivePositionProof6486(
                        positionId = position.id,
                        market = position.market,
                        direction = position.direction,
                        sizeSol = position.size,
                        leverage = position.leverage,
                        traderType = "Forex",
                        exitReason = reason,
                        entryTactic = "FOREX",
                    )
                    if (close6486.confirmed && close6486.positionId == position.id) {
                        scorerReturnA11 = close6486.exactForexReturnPctA11
                    }
                    close6486.confirmed
                }
            } catch (e: Exception) {
                ErrorLogger.warn(TAG, "Live close failed for ${position.market.symbol}: ${e.message}")
            }
            if (!closeSuccess) {
                ErrorLogger.warn(TAG, "🚨 LIVE CLOSE FAILED: ${position.market.symbol} — position kept open")
                return
            }
            try {
                val newBal = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: liveWalletBalance
                updateLiveBalance(newBal)
            } catch (_: Exception) {}
        } else {
            // V5.9.7: balance update handled by FluidLearning.recordPaperSell below
            totalPnlSol  += pnl
            totalTrades.incrementAndGet()
            if (isWin) winningTrades.incrementAndGet() else losingTrades.incrementAndGet()
            saveState()
        }
        val scorerKeyA11 = ForexLiveOutcomeA11.entryKey(position.id, position.isPaper)
        val exactReturnA11 = scorerReturnA11?.takeIf { it.isFinite() }
        try {
            if (exactReturnA11 == null) {
                PerpsUnifiedScorerBridge.discardScopedEntryA11(scorerKeyA11)
            } else {
                PerpsUnifiedScorerBridge.recordClose(
                    symbol = position.market.symbol,
                    assetClass = "FOREX",
                    pnlPct = exactReturnA11,
                    exitReason = reason.ifBlank { "forex_close" },
                    lossReason = if (exactReturnA11 < -2.0) reason else "",
                    entryOwnerKeyA11 = scorerKeyA11,
                )
            }
        } catch (_: Exception) {}

        positionMap.remove(position.id)
        // V5.9.178 — persist close.
        persistForexPositions()

        val typeLabel = if (position.leverage == 1.0) "💰" else "⚡"
        val emoji = if (isWin) "✅" else "❌"
        ErrorLogger.info(TAG, "💱 CLOSED: $typeLabel $emoji ${position.market.symbol} | PnL: ${if (pnl >= 0) "+" else ""}${"%.4f".format(pnl)}◎ | $reason")
        
        // Record to FluidLearningAI for unified learning
        // V5.7.6b: Use Markets-specific recording to avoid affecting Meme thresholds
        // V5.9.740: route on position.isPaper so a paper-opened position
        // retired during a paper→live flip records against paper stats, not
        // live (would otherwise contaminate live win-rate from day one).
        try {
            if (position.isPaper) FluidLearningAI.recordMarketsPaperTrade(isWin, pnlPct)
            else FluidLearningAI.recordMarketsLiveTrade(isWin, pnlPct)
        } catch (_: Exception) {}
        // V5.9.6: Sync closed P&L to shared FluidLearning pool so main bot balance updates
        // V5.9.740: route on position.isPaper, not global isPaperMode flag.
        // This ensures paper capital is correctly returned to the paper
        // wallet when a paper position is retired during a paper→live flip.
        if (position.isPaper) {
            try {
                // V5.0.6972 — real exit reason + regime; both defaulted to
                // UNKNOWN@NEUT here, which is why exitTagWinRates only ever
                // held a single bucket.
                com.lifecyclebot.engine.FluidLearning.recordPaperSell(
                    mint = position.market.symbol,
                    originalSol = position.size,
                    pnlSol = pnl,
                    exitReason = reason,
                    regime = regimeTag6972()
                )
            } catch (_: Exception) {}
            // V5.9.48: Unified paper wallet — capital + PnL back to main dashboard.
        }
        
        // Record pattern for AI memory
        try {
            val technicals = PerpsAdvancedAI.analyzeTechnicals(position.market)
            PerpsAdvancedAI.recordPattern(
                position.market,
                position.direction,
                technicals,
                isWin,
                pnlPct
            )
        } catch (_: Exception) {}
        
        // Record hourly performance
        try {
            val entryHour = java.util.Calendar.getInstance().apply { 
                timeInMillis = position.openTime 
            }.get(java.util.Calendar.HOUR_OF_DAY)
            PerpsAdvancedAI.recordHourlyTrade(entryHour, isWin, pnlPct)
        } catch (_: Exception) {}
        
        // Notify PerpsLearningBridge
        try {
            PerpsLearningBridge.recordForexTrade(position.market, position.direction, isWin, pnlPct)
        } catch (_: Exception) {}
        
        // V5.9.109: feed whole-bot 30-day sheet so Forex wins aren't wiped
        // on app update (previously only Turso-persisted per-trader).
        try {
            if (com.lifecyclebot.engine.RunTracker30D.isRunActive()) {
                com.lifecyclebot.engine.RunTracker30D.recordTrade(
                    symbol      = position.market.symbol,
                    mint        = position.market.symbol,
                    entryPrice  = position.entryPrice,
                    exitPrice   = position.currentPrice,
                    sizeSol     = position.size,
                    pnlPct      = pnlPct,
                    holdTimeSec = (System.currentTimeMillis() - position.openTime) / 1000,
                    mode        = "Forex_${if (position.leverage == 1.0) "SPOT" else "${position.leverage.toInt()}x"}",
                    score       = 50,
                    confidence  = 50,
                    decision    = reason
                )
            }
        } catch (_: Exception) {}

        // V5.9.112: feed live PnL into LiveSafetyCircuitBreaker for session drawdown halt.
        if (!isPaperMode.get()) {
            try { com.lifecyclebot.engine.LiveSafetyCircuitBreaker.recordTradeResult(pnl) } catch (_: Exception) {}
        }

        // V5.7.6b: Persist trade to Turso
        // V5.9.211: Sentience wiring — all 41 layers + personality memory
        try {
            val sentiHoldMins = (System.currentTimeMillis() - position.openTime) / 60_000.0
            val sentiIsWin = pnlPct >= 1.0
            com.lifecyclebot.v3.scoring.EducationSubLayerAI.recordSimpleTradeOutcome(
                symbol    = position.market.symbol,
                mint      = position.market.symbol,
                pnlPct    = pnlPct,
                holdMins  = sentiHoldMins,
                traderTag = "FOREX",
                exitReason = reason,
            )
            com.lifecyclebot.engine.PersonalityMemoryStore.recordTradeOutcome(
                pnlPct              = pnlPct,
                gaveBackFromPeakPct = 0.0,
                heldMinutes         = sentiHoldMins.toInt().coerceAtLeast(1),
            )
            if (sentiIsWin) {
                com.lifecyclebot.engine.SentientPersonality.onTradeWin(position.market.symbol, pnlPct, "FOREX", sentiHoldMins.toLong() * 60)
            } else {
                com.lifecyclebot.engine.SentientPersonality.onTradeLoss(position.market.symbol, pnlPct, "FOREX", reason)
            }
        } catch (e: Exception) {
            android.util.Log.d("FOREXTrader", "Sentience hook error: ${e.message}")
        }


        // V5.9.248: Log ALL universe trades to shared TradeHistoryStore so they appear in Live/Paper journal
        if (!position.isPaper) try {
            TradeHistoryStore.recordTrade(Trade(
                side             = "SELL",
                // V5.0.6665 — terminal mode belongs to the immutable position,
                // not the mutable current-mode toggle.
                mode             = "live",
                sol              = position.size,
                price            = position.currentPrice,
                ts               = System.currentTimeMillis(),
                reason           = "Forex:$reason",
                pnlSol           = pnl,
                pnlPct           = pnlPct,
                score            = 50.0,
                tradingMode      = "Forex",
                tradingModeEmoji = "💱",
                mint             = position.market.symbol,
                entryPriceSnapshot = position.entryPrice,
                entryCostSol      = position.size,
            ))
        } catch (_: Exception) {}

                persistTradeToTurso(position, reason, pnl, pnlPct, isWin)
    }
    
    /**
     * V5.7.6b: Persist trade to Turso for AI learning memory
     */
    private fun persistTradeToTurso(position: ForexPosition, reason: String, pnlSol: Double, pnlPct: Double, isWin: Boolean) {
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val client = CollectiveLearning.getClient() ?: return@launch
                val instanceId = CollectiveLearning.getInstanceId() ?: ""
                val solPrice = com.lifecyclebot.engine.SolUsd8418.liveOrRefuse("FOREX_TURSO_RECORD") ?: return@launch  // V5.0.8418 — no $150 constant
                val holdMins = (System.currentTimeMillis() - position.openTime) / 60_000.0
                
                val tradeRecord = MarketsTradeRecord(
                    tradeHash = "FOREX_${position.id}_${System.currentTimeMillis()}",
                    instanceId = instanceId,
                    assetClass = "FOREX",
                    market = position.market.symbol,
                    direction = position.direction.name,
                    tradeType = if (position.leverage == 1.0) "SPOT" else "LEVERAGE",
                    entryPrice = position.entryPrice,
                    exitPrice = position.currentPrice,
                    sizeSol = position.size,
                    sizeUsd = position.size * solPrice,
                    leverage = position.leverage,
                    pnlSol = pnlSol,
                    pnlUsd = pnlSol * solPrice,
                    pnlPct = pnlPct,
                    openTime = position.openTime,
                    closeTime = System.currentTimeMillis(),
                    closeReason = reason,
                    aiScore = 50,
                    aiConfidence = 50,
                    paperMode = isPaperMode.get(),
                    isWin = isWin,
                    holdMins = holdMins
                )
                
                client.saveMarketsTradeRecord(tradeRecord)
                client.updateMarketsAssetPerformance("FOREX", position.market.symbol, position.leverage == 1.0, isWin, pnlPct, holdMins)
                client.updateMarketsDailyStats(instanceId, "FOREX", isWin, pnlSol * solPrice)
                ErrorLogger.debug(TAG, "📊 Trade persisted to Turso: ${position.market.symbol}")
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "📊 Turso persist error: ${e.message}")
            }
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HELPERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getSpotPositions(): List<ForexPosition> = spotPositions.values.toList()
    fun getLeveragePositions(): List<ForexPosition> = leveragePositions.values.toList()
    fun getAllPositions(): List<ForexPosition> = spotPositions.values.toList() + leveragePositions.values.toList()

    /**
     * V5.9.85: Public manual-close used by the Markets UI. Looks the position up
     * in both maps so callers only need the id. Returns `true` when a matching
     * position was found and close was attempted; `false` when the id is unknown
     * (= phantom row → UI should purge it locally).
     */
    fun closePositionManual(positionId: String, reason: String = "USER"): Boolean {
        if (positionId.isBlank()) return false
        val (pos, map) = spotPositions[positionId]?.let { it to spotPositions }
            ?: leveragePositions[positionId]?.let { it to leveragePositions }
            ?: return false
        closePosition(pos, map, reason)
        return true
    }
    fun getBalance(): Double = if (isPaperMode.get())
        com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("FOREX", paperMode = true)
        else com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("FOREX", paperMode = false, liveWalletSol = liveWalletSol7212())
    fun getTotalTrades(): Int = totalTrades.get()
    fun getTotalPnlSol(): Double = totalPnlSol
    fun getWinningTrades(): Int = winningTrades.get()
    fun getWinRate(): Double {
        val t = winningTrades.get() + losingTrades.get()
        return if (t > 0) winningTrades.get().toDouble() / t * 100.0 else 0.0
    }

    // V5.9.5: Local persistence — survives app restarts without needing Turso
    private fun prefs() = appCtx?.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)

    fun saveState() {
        val p = prefs() ?: return
        p.edit()
            .putFloat(KEY_BALANCE, paperBalance.toFloat())
            .putInt(KEY_TRADES,    totalTrades.get())
            .putInt(KEY_WINS,      winningTrades.get())
            .putInt(KEY_LOSSES,    losingTrades.get())
            .putFloat(KEY_PNL,     totalPnlSol.toFloat())
            .apply()
    }

    /** V5.9.635 — Wired into TradeHistoryStore.clearAllTrades() for unified
     *  Clear UX. Resets counters only; positions and balance preserved. */
    fun resetCounters() {
        totalTrades.set(0)
        winningTrades.set(0)
        losingTrades.set(0)
        totalPnlSol = 0.0
        saveState()
        ErrorLogger.info(TAG, "🧹 ForexTrader counters reset")
    }

    fun loadState() {
        val p = prefs() ?: return
        val savedBal = p.getFloat(KEY_BALANCE, 0f).toDouble()
        if (savedBal > 0.0) paperBalance = savedBal
        totalTrades.set(  p.getInt(KEY_TRADES,  0))
        winningTrades.set(p.getInt(KEY_WINS,    0))
        losingTrades.set( p.getInt(KEY_LOSSES,  0))
        totalPnlSol = p.getFloat(KEY_PNL, 0f).toDouble()
        ErrorLogger.info(TAG, "[ForexTrader] Loaded: bal=${"%.2f".format(paperBalance)} trades=${totalTrades.get()} wr=${"%.0f".format(getWinRate())}%")
    }
    
    // V5.7.6b: Set balance for paper trading
    fun setBalance(balance: Double) {
        com.lifecyclebot.engine.FluidLearning.forceSetBalance(
            com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol().coerceAtLeast(0.0))
        ErrorLogger.info(TAG, "💱 ForexTrader balance set to ${"%.2f".format(balance)} SOL")
    }
    
    fun setEnabled(enabled: Boolean) {
        isEnabled.set(enabled)
        ErrorLogger.info(TAG, "💱 Forex Trader enabled: $enabled")
    }
    fun isEnabled(): Boolean = isEnabled.get()

    fun isRunning(): Boolean = isRunning.get()

    /** V5.9.3: Receive paper balance broadcast from BotService */

    /** V5.9.3: UI toggle compatibility — Commod/Metals/Forex open both spot+lev automatically */
    private val preferLeverage = AtomicBoolean(true)   // V5.9.369: leverage default for forex (the standard product)
    fun setPreferLeverage(lev: Boolean) { preferLeverage.set(lev) }
    fun isPreferLeverage(): Boolean = preferLeverage.get()

    /** Returns true only if running AND engine/monitor coroutines are actually alive. */
    fun isHealthy(): Boolean {
        if (!isRunning.get()) return false
        return (engineJob?.isActive == true) && (monitorJob?.isActive == true)
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // V5.7.6b: LIVE TRADING MODE
    // ═══════════════════════════════════════════════════════════════════════════
    
    @Volatile private var liveWalletBalance = 0.0  // V5.9.600 BUG-5 FIX: @Volatile
    
    fun isLiveMode(): Boolean = !isPaperMode.get()
    fun isPaperMode(): Boolean = isPaperMode.get()
    
    fun setLiveMode(live: Boolean) {
        val wasLive = !isPaperMode.get()
        isPaperMode.set(!live)
        ErrorLogger.info(TAG, "💱 ForexTrader mode: ${if (live) "🔴 LIVE" else "📄 PAPER"}")
        if (live) {
            // Fetch actual wallet balance so live trading doesn't start at 0
            try {
                val balance = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: 0.0
                if (balance > 0) updateLiveBalance(balance)
                ErrorLogger.info(TAG, "💱 Live wallet balance: ${"%.4f".format(liveWalletBalance)} SOL")
            } catch (_: Exception) {}

            // V5.9.740 — retire stale paper positions on paper→live flip.
            // Operator Bernard (2026-05-14 19:50) reported 6 Forex positions
            // (CHFJPY/GBPJPY/NZDJPY etc.) visible in the bot's "OPEN
            // POSITIONS" panel for 4h+ that the wallet has no record of.
            // Cause: positions were opened in paper mode, persisted across
            // a paper→live flip, and appear in the UI identically to live
            // positions while never being on-chain. From the operator's
            // perspective: 'the bot opened positions that aren't in my
            // wallet.' We close them silently to paper P&L so the open list
            // reflects only positions that have real on-chain backing.
            if (!wasLive) {
                val stalePaper = (spotPositions.values + leveragePositions.values)
                    .filter { it.isPaper }
                    .toList()
                if (stalePaper.isNotEmpty()) {
                    ErrorLogger.warn(TAG,
                        "💱 PAPER→LIVE flip: retiring ${stalePaper.size} stale paper position(s) " +
                        "(no on-chain backing, would mislead operator if kept visible).")
                    stalePaper.forEach { pos ->
                        val map = if (pos.leverage <= 1.0) spotPositions else leveragePositions
                        try { closePosition(pos, map, "PAPER_RETIRED_ON_LIVE_FLIP") }
                        catch (e: Exception) {
                            ErrorLogger.warn(TAG,
                                "💱 retire-paper close failed for ${pos.market.symbol}: ${e.message}")
                        }
                    }
                    persistForexPositions()
                }
            }
        }
    }

    /**
     * V5.9.86: Wipe in-memory paper positions. Called on mode-flip so that
     * stale paper rows (entirely in-RAM for Forex/Metals/Commodities) don't
     * pretend to be live positions and can't be "closed" into the void.
     * Safe: Forex never persists, so this never touches disk/Turso.
     */
    fun purgeAllPositions(reason: String = "MODE_FLIP") {
        val total = spotPositions.size + leveragePositions.size
        if (total == 0) return
        spotPositions.clear()
        leveragePositions.clear()
        ErrorLogger.info(TAG, "🧹 ForexTrader: purged $total stale positions ($reason)")
    }
    
    fun updateLiveBalance(balanceSol: Double) {
        liveWalletBalance = balanceSol
    }
    
    fun getEffectiveBalance(): Double = if (isPaperMode.get())
        com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("FOREX", paperMode = true)
        else com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("FOREX", paperMode = false, liveWalletSol = liveWalletSol7212())

    /**
     * Add SOL to an existing open position (scale-in / pyramid).
     * Returns true if a position was found and the add-on was recorded.
     */
    fun addToPosition(market: PerpsMarket, additionalSol: Double): Boolean {
        val allPos = spotPositions.values.toList() + leveragePositions.values.toList()
        val pos = allPos.firstOrNull { p: ForexPosition -> p.market == market } ?: return false
        val currentPrice = try {
            PerpsMarketDataFetcher.getCachedPrice(market)?.price?.takeIf { price -> price > 0 } ?: pos.currentPrice
        } catch (_: Exception) { pos.currentPrice }
        if (currentPrice <= 0) return false

        val totalCost = pos.size + additionalSol
        val blendedEntry = (pos.entryPrice * pos.size + currentPrice * additionalSol) / totalCost

        val updated = pos.copy(
            size = totalCost,
            entryPrice = blendedEntry,
            currentPrice = currentPrice
        )
        if (pos.leverage == 1.0) spotPositions[pos.id] = updated else leveragePositions[pos.id] = updated

        ErrorLogger.info(TAG, "addToPosition ${market.symbol} +$additionalSol SOL | blendedEntry=$blendedEntry")
        return true
    }


    /**
     * V5.0.6972 — one regime string for the exit-tag learner, read from the same
     * RegimeDetector the rest of the stack uses so exit-reason x regime buckets
     * line up with every other regime-keyed surface.
     */
    private fun regimeTag6972(): String = try {
        com.lifecyclebot.engine.RegimeDetector.currentRegime().name
    } catch (_: Throwable) { "NEUT" }


    /**
     * V5.0.7212 §THE_DORMANT_LANES_CARRY_THE_SAME_LATCH_CRYPTOALT_HAD.
     *
     * `liveWalletBalance` is a cache whose writers all sit INSIDE a trade
     * attempt, so in live mode a lane that has not traded yet reads 0.0,
     * sizes to zero, and can never reach the code that would have told it
     * what the wallet holds. V5.0.7211 proved that on CRYPTO_ALT: ten
     * dispatches, zero rejections, zero positions.
     *
     * This lane was dormant (started=0) when 7211 shipped, so it was
     * reported rather than edited mid live-money session. The operator has
     * now asked for the dormant lanes, so it gets the same fix.
     *
     * BotService.status.walletSol is the live cash source the lane allocator
     * uses and names LIVE_WALLET_AUTHORITY_6686, and the identical pattern
     * already exists in-repo at PerpsTraderAI:1578. A non-positive reading
     * falls back to the cache, so this can only ever move the lane's view of
     * its wallet toward the truth, never down to zero. No floor, cap or
     * threshold changes.
     */
    private fun liveWalletSol7212(): Double {
        val authority = try {
            com.lifecyclebot.engine.BotService.status.walletSol
        } catch (_: Throwable) { Double.NaN }
        if (!authority.isFinite() || authority <= 0.0) return liveWalletBalance
        try {
            com.lifecyclebot.engine.PipelineHealthCollector
                .labelInc("LANE_LIVE_BALANCE_FROM_AUTHORITY_7212_FOREX")
        } catch (_: Throwable) {}
        return authority
    }

}


