package com.lifecyclebot.perps

import com.lifecyclebot.data.Trade

import com.lifecyclebot.engine.TradeHistoryStore

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.collective.PerpsTradeRecord
import com.lifecyclebot.collective.PerpsPositionRecord
import com.lifecyclebot.collective.CollectiveLearning
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * 📊 PERPS TRADER AI - SUPER SMART LEVERAGE INTELLIGENCE - V5.7.0
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * The BRAIN behind SOL Perps & Tokenized Stock trading.
 * 
 * PHILOSOPHY:
 * ─────────────────────────────────────────────────────────────────────────────
 *   📈 FLUID SIZING    - Position size adapts to market conditions & confidence
 *   🎯 STRICT DISCIPLINE - Hard rules prevent emotional trading
 *   🧠 LEARNING        - Improves from every trade (paper → live)
 *   ⚖️ RISK MANAGEMENT - Never risk more than you can afford to lose
 *   🔥 LEVERAGE INTELLIGENCE - AI decides optimal leverage based on conviction
 * 
 * RISK TIERS:
 * ─────────────────────────────────────────────────────────────────────────────
 *   🎯 SNIPER (2x)     - Low leverage, high probability setups
 *   ⚔️ TACTICAL (5x)   - Moderate leverage for confident trades
 *   💥 ASSAULT (10x)   - High leverage for high conviction
 *   ☢️ NUCLEAR (20x)   - Maximum leverage for "sure things" (paper only until proven)
 * 
 * FEATURES:
 * ─────────────────────────────────────────────────────────────────────────────
 *   • Paper/Live mode separation with transfer learning
 *   • Live Readiness Gauge - tracks when paper performance justifies live trading
 *   • Tokenized stocks support (AAPL, TSLA, NVDA, etc.)
 *   • Auto-deleverage when approaching liquidation
 *   • Trailing stops for profitable positions
 *   • Daily loss limits to prevent blowups
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object PerpsTraderAI {
    
    private const val TAG = "📊PerpsAI"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Position limits
    private const val MAX_CONCURRENT_POSITIONS_LIVE = 20    // V5.9.611: live parity with paper
    private const val MAX_CONCURRENT_POSITIONS_PAPER = 20   // Same brain, same flow; live differs only by real-money safety
    private const val MAX_POSITION_PCT_OF_BALANCE = 25.0
    private const val MIN_POSITION_SOL = 0.05
    
    // Daily limits
    private const val DAILY_MAX_LOSS_PCT = 15.0           // Max 15% daily drawdown
    private const val DAILY_MAX_TRADES_LIVE = 999999      // V5.9.611: no artificial live quota
    private const val DAILY_MAX_TRADES_PAPER = 999999     // Paper trains live behavior
    
    // Readiness thresholds
    private const val MIN_PAPER_TRADES_FOR_LIVE = 5000
    private const val MIN_WIN_RATE_FOR_LIVE = 55.0
    private const val MIN_READINESS_SCORE_FOR_LIVE = 75
    
    // Learning thresholds
    private const val LEARNING_BOOTSTRAP_TRADES = 20
    private const val LEARNING_MATURE_TRADES = 100

    // Phase progression thresholds (mirrors meme trader)
    private const val PHASE_BOOTSTRAP_MAX  =  500
    private const val PHASE_LEARNING_MAX   = 1500
    private const val PHASE_VALIDATING_MAX = 3000
    private const val PHASE_MATURING_MAX   = 5000
    
    // Leverage intelligence
    private const val BASE_LEVERAGE_PAPER = 5.0
    private const val BASE_LEVERAGE_LIVE = 2.0
    private const val MAX_LEVERAGE_PAPER = 20.0
    private const val MAX_LEVERAGE_LIVE = 10.0
    
    // V5.7.3: Perps trading fee configuration
    private const val PERPS_FEE_WALLET_1 = "A8QPQrPwoc7kxhemPxoUQev67bwA5kVUAuiyU8Vxkkpd"
    private const val PERPS_FEE_WALLET_2 = "82CAPB9HxXKZK97C12pqkWcjvnkbpMLCg2Ex2hPrhygA"
    private const val PERPS_TRADING_FEE_PERCENT = 0.01  // 1% fee for perps/leverage trades
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val isEnabled = AtomicBoolean(false)
    private val hasAcknowledgedRisk = AtomicBoolean(false)
    
    @Volatile var isPaperMode: Boolean = true
    
    // Balances (stored as basis points for precision)
    private val paperBalanceBps = AtomicLong(500_0000)  // 5 SOL paper balance
    private val liveBalanceBps = AtomicLong(0)
    
    // Daily stats
    private val dailyTrades = AtomicInteger(0)
    private val dailyWins = AtomicInteger(0)
    private val dailyLosses = AtomicInteger(0)
    private val dailyPnlBps = AtomicLong(0)
    private val liveRiskLock9550 = Any()
    private val utcDayMs9550 = 86_400_000L
    private fun day9550(ms: Long = System.currentTimeMillis()): Long = ms / utcDayMs9550
    private var liveRisk9550: PerpsLiveDailyRisk9550? = null

    private fun updateLiveRisk9550(change: (PerpsLiveDailyRisk9550, Long) -> PerpsLiveDailyRisk9550.Snapshot) {
        synchronized(liveRiskLock9550) {
            val book = liveRisk9550 ?: return
            val risk = change(book, day9550())
            prefs?.edit()?.putLong("liveRiskDay9550", risk.day)
                ?.putInt("liveRiskOpens9550", risk.opens)
                ?.putLong("liveRiskNetBps9550", risk.realizedBps)
                ?.putBoolean("liveRiskUnattributed9550", risk.legacyUnattributed)?.apply()
        }
    }

    internal fun liveRiskRefusal9550(maxTrades: Int? = null): String? = synchronized(liveRiskLock9550) {
        val risk = liveRisk9550?.snapshot(day9550()) ?: return@synchronized "LIVE_DAILY_RISK_UNRESTORED"
        PerpsLiveDailyRisk9550.refusal(risk, liveBalanceBps.get(), maxTrades, DAILY_MAX_LOSS_PCT)
    }
    
    // Lifetime stats
    private val lifetimeTrades = AtomicInteger(0)
    private val lifetimeWins = AtomicInteger(0)
    private val lifetimeLosses = AtomicInteger(0)
    private val lifetimePnlBps = AtomicLong(0)
    private val lifetimeBestPnlBps = AtomicLong(0)
    private val lifetimeWorstPnlBps = AtomicLong(Long.MAX_VALUE)
    
    // Streak tracking
    private val currentStreak = AtomicInteger(0)
    private val maxWinStreak = AtomicInteger(0)
    private val maxLossStreak = AtomicInteger(0)
    private val consecutiveLosses = AtomicInteger(0)
    
    // Learning progress (0-100)
    private val learningProgress = AtomicInteger(0)
    private val disciplineScore = AtomicInteger(50)
    
    // Active positions
    private val activePositions = ConcurrentHashMap<String, PerpsPosition>()
    private val paperPositions = ConcurrentHashMap<String, PerpsPosition>()
    private val livePositions = ConcurrentHashMap<String, PerpsPosition>()
    
    // Trade history for learning
    private val recentTrades = mutableListOf<PerpsTrade>()
    private const val MAX_RECENT_TRADES = 200
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE - SharedPreferences
    // ═══════════════════════════════════════════════════════════════════════════
    

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.8.0: HIVEMIND PERPS MARKET WIN-RATE CACHE
    // ═══════════════════════════════════════════════════════════════════════════

    private val hivePerpsWinRates = ConcurrentHashMap<String, Pair<Double, Double>>()
    private var hivePerpsLoadedAt = 0L
    private const val HIVE_PERPS_TTL_MS = 30 * 60 * 1000L

    private fun refreshHivePerpsRatesAsync() {
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val client = com.lifecyclebot.collective.CollectiveLearning.getClient() ?: return@launch
                val rates = client.getPerpsMarketWinRates(minTrades = 10)
                if (rates.isNotEmpty()) {
                    hivePerpsWinRates.clear()
                    hivePerpsWinRates.putAll(rates)
                    hivePerpsLoadedAt = System.currentTimeMillis()
                    ErrorLogger.info(TAG, "🧠 Hive perps cache refreshed: ${rates.size} market/dir pairs")
                }
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "🧠 Hive perps refresh error: ${e.message}")
            }
        }
    }

    private fun hivePerpsAdjust(market: PerpsMarket, direction: PerpsDirection): Pair<Int, Int> {
        if (System.currentTimeMillis() - hivePerpsLoadedAt > HIVE_PERPS_TTL_MS) {
            refreshHivePerpsRatesAsync()
        }
        val key = "${market.symbol}_${direction.name}"
        val stats = hivePerpsWinRates[key] ?: return Pair(0, 0)
        val (winRate, avgPnl) = stats
        if (winRate < 30.0) {
            ErrorLogger.info(TAG, "🧠 Hive: ${market.symbol} ${direction.symbol} wr=${winRate.toInt()}% — crushing score")
            return Pair(-25, -20)
        }
        val scoreAdj = when {
            winRate >= 65.0 && avgPnl >= 3.0 -> +20
            winRate >= 55.0                   -> +10
            winRate < 40.0                    -> -15
            winRate < 45.0                    -> -8
            else                              -> 0
        }
        val confAdj = when {
            winRate >= 65.0 -> +10
            winRate >= 55.0 -> +5
            winRate < 40.0  -> -10
            winRate < 45.0  -> -5
            else            -> 0
        }
        return Pair(scoreAdj, confAdj)
    }

    private var prefs: android.content.SharedPreferences? = null
    private var lastSaveTime = 0L
    private const val SAVE_THROTTLE_MS = 10_000L
    
    /**
     * Initialize persistence - call from BotService.onCreate()
     */
    fun init(context: android.content.Context) {
        ErrorLogger.info(TAG, "📊 PerpsTraderAI INIT START...")
        prefs = context.getSharedPreferences("perps_trader_ai", android.content.Context.MODE_PRIVATE)
        restore()
        
        ErrorLogger.info(TAG, "📊 PerpsTraderAI after restore: enabled=${isEnabled.get()}, paper=$isPaperMode, riskAck=${hasAcknowledgedRisk.get()}")
        
        // V5.7.5: AUTO-ENABLE and AUTO-ACKNOWLEDGE in paper mode for continuous learning
        // The perps system should ALWAYS be learning, even if not live trading
        if (!isEnabled.get()) {
            isEnabled.set(true)
            isPaperMode = true  // Force paper mode for safety
            ErrorLogger.info(TAG, "📊 PerpsTraderAI AUTO-ENABLED in paper mode for learning")
        }
        
        // V5.7.5: Auto-acknowledge risk in paper mode - no user action needed
        if (!hasAcknowledgedRisk.get() && isPaperMode) {
            hasAcknowledgedRisk.set(true)
            ErrorLogger.info(TAG, "📊 PerpsTraderAI AUTO-ACKNOWLEDGED risk for paper mode learning")
        }
        
        save()

        // V5.8.0: Kick off Hivemind perps cache load
        refreshHivePerpsRatesAsync()

        ErrorLogger.info(TAG, "📊 PerpsTraderAI ONLINE - Ready for leverage trading (enabled=${isEnabled.get()}, paper=$isPaperMode, riskAck=${hasAcknowledgedRisk.get()})")
    }
    
    /**
     * Restore state from SharedPreferences
     */
    private fun restore() {
        val p = prefs ?: return
        
        // Restore flags
        isEnabled.set(p.getBoolean("isEnabled", false))
        hasAcknowledgedRisk.set(p.getBoolean("hasAcknowledgedRisk", false))
        
        // Balances
        paperBalanceBps.set(p.getLong("paperBalanceBps", 500_0000))
        liveBalanceBps.set(p.getLong("liveBalanceBps", 0))
        
        // Lifetime stats
        lifetimeTrades.set(p.getInt("lifetimeTrades", 0))
        lifetimeWins.set(p.getInt("lifetimeWins", 0))
        lifetimeLosses.set(p.getInt("lifetimeLosses", 0))
        lifetimePnlBps.set(p.getLong("lifetimePnlBps", 0))
        lifetimeBestPnlBps.set(p.getLong("lifetimeBestPnlBps", 0))
        lifetimeWorstPnlBps.set(p.getLong("lifetimeWorstPnlBps", Long.MAX_VALUE))
        
        // Streaks
        maxWinStreak.set(p.getInt("maxWinStreak", 0))
        maxLossStreak.set(p.getInt("maxLossStreak", 0))
        
        // Learning
        learningProgress.set(p.getInt("learningProgress", 0))
        disciplineScore.set(p.getInt("disciplineScore", 50))
        try { com.lifecyclebot.perps.strategy.PerpsSetupGradeBook8535.load(p.getString("setupGrades8535", "") ?: "") } catch (_: Throwable) {}
        
        // Daily stats (only restore if same day)
        val savedDay = p.getLong("savedDay", 0)
        val currentDay = System.currentTimeMillis() / (24 * 60 * 60 * 1000)
        if (savedDay == currentDay) {
            dailyTrades.set(p.getInt("dailyTrades", 0))
            dailyWins.set(p.getInt("dailyWins", 0))
            dailyLosses.set(p.getInt("dailyLosses", 0))
            dailyPnlBps.set(p.getLong("dailyPnlBps", 0))
            currentStreak.set(p.getInt("currentStreak", 0))
            consecutiveLosses.set(p.getInt("consecutiveLosses", 0))
        }
        
        synchronized(liveRiskLock9550) {
            val initial = if (p.contains("liveRiskDay9550")) PerpsLiveDailyRisk9550.Snapshot(
                p.getLong("liveRiskDay9550", currentDay), p.getInt("liveRiskOpens9550", 0),
                p.getLong("liveRiskNetBps9550", 0L), p.getBoolean("liveRiskUnattributed9550", false),
            ) else PerpsLiveDailyRisk9550.Snapshot(currentDay,
                legacyUnattributed = savedDay == currentDay && (dailyTrades.get() != 0 || dailyWins.get() != 0 ||
                    dailyLosses.get() != 0 || dailyPnlBps.get() != 0L))
            liveRisk9550 = PerpsLiveDailyRisk9550(initial)
            updateLiveRisk9550 { book, day -> book.snapshot(day) }
        }

        ErrorLogger.info(TAG, "📊 RESTORED: trades=${lifetimeTrades.get()} | " +
            "wins=${lifetimeWins.get()} | losses=${lifetimeLosses.get()} | " +
            "pnl=${lifetimePnlBps.get()/10000.0}◎ | learning=${learningProgress.get()}%")
    }
    
    /**
     * Save state to SharedPreferences (throttled)
     */
    fun save(force: Boolean = false) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveTime < SAVE_THROTTLE_MS) return
        lastSaveTime = now
        p.edit().apply {
            // Flags
            putBoolean("isEnabled", isEnabled.get())
            putBoolean("hasAcknowledgedRisk", hasAcknowledgedRisk.get())
            
            // Balances
            putLong("paperBalanceBps", paperBalanceBps.get())
            putLong("liveBalanceBps", liveBalanceBps.get())
            
            // Lifetime stats
            putInt("lifetimeTrades", lifetimeTrades.get())
            putInt("lifetimeWins", lifetimeWins.get())
            putInt("lifetimeLosses", lifetimeLosses.get())
            putLong("lifetimePnlBps", lifetimePnlBps.get())
            putLong("lifetimeBestPnlBps", lifetimeBestPnlBps.get())
            putLong("lifetimeWorstPnlBps", lifetimeWorstPnlBps.get())
            
            // Streaks
            putInt("maxWinStreak", maxWinStreak.get())
            putInt("maxLossStreak", maxLossStreak.get())
            
            // Learning
            putInt("learningProgress", learningProgress.get())
            putInt("disciplineScore", disciplineScore.get())
            putString("setupGrades8535", com.lifecyclebot.perps.strategy.PerpsSetupGradeBook8535.serialize())
            
            // Daily stats
            putLong("savedDay", now / (24 * 60 * 60 * 1000))
            putInt("dailyTrades", dailyTrades.get())
            putInt("dailyWins", dailyWins.get())
            putInt("dailyLosses", dailyLosses.get())
            putLong("dailyPnlBps", dailyPnlBps.get())
            putInt("currentStreak", currentStreak.get())
            putInt("consecutiveLosses", consecutiveLosses.get())
            
            apply()
        }
    }

    /** V5.9.635 — Wired into TradeHistoryStore.clearAllTrades() for unified
     *  Clear UX. Resets lifetime trade counters only; positions, balance,
     *  learning state, and discipline scores are preserved. */
    fun resetCounters() {
        lifetimeTrades.set(0)
        lifetimeWins.set(0)
        lifetimeLosses.set(0)
        lifetimePnlBps.set(0)
        lifetimeBestPnlBps.set(0)
        lifetimeWorstPnlBps.set(Long.MAX_VALUE)
        currentStreak.set(0)
        maxWinStreak.set(0)
        maxLossStreak.set(0)
        consecutiveLosses.set(0)
        dailyTrades.set(0)
        dailyWins.set(0)
        dailyLosses.set(0)
        dailyPnlBps.set(0)
        save(force = true)
        ErrorLogger.info(TAG, "🧹 PerpsTraderAI counters reset")
    }

    
    // ═══════════════════════════════════════════════════════════════════════════
    // INITIALIZATION & MODE
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun isEnabled(): Boolean = isEnabled.get()
    fun hasAcknowledgedRisk(): Boolean = hasAcknowledgedRisk.get()
    
    fun setEnabled(enabled: Boolean) {
        isEnabled.set(enabled)
        save(force = true)
        ErrorLogger.info(TAG, "📊 PerpsTraderAI ${if (enabled) "ENABLED" else "DISABLED"}")
    }
    
    fun acknowledgeRisk() {
        hasAcknowledgedRisk.set(true)
        save(force = true)
        ErrorLogger.info(TAG, "📊 Risk acknowledged - Perps trading unlocked")
    }
    
    fun setTradingMode(isPaper: Boolean) {
        val wasInPaper = isPaperMode
        isPaperMode = isPaper
        
        // Transfer learning when going from paper to live
        if (!isPaper && wasInPaper) {
            ErrorLogger.info(TAG, "📊 MODE SWITCH: PAPER → LIVE | Transferring learning...")
        }
        
        save(force = true)
    }

    /**
     * V5.9.600 BUG-1 FIX: Alias matching sub-trader convention used by BotService.
     * BotService calls setLiveMode(!cfg.paperMode) for all other traders —
     * PerpsTraderAI had only setTradingMode(isPaper) so it was NEVER called.
     * This meant PerpsTraderAI stayed in paper mode permanently even when the
     * user switched to live.
     */
    fun setLiveMode(live: Boolean) = setTradingMode(isPaper = !live)
    
    fun resetDaily() {
        dailyTrades.set(0)
        dailyWins.set(0)
        dailyLosses.set(0)
        dailyPnlBps.set(0)
        currentStreak.set(0)
        consecutiveLosses.set(0)
        save(force = true)
        ErrorLogger.info(TAG, "📊 Daily stats reset")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SIGNAL GENERATION - The AI Brain
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Generates a trading signal for the given market
     */
    fun generateSignal(
        market: PerpsMarket,
        marketData: PerpsMarketData,
        isPaper: Boolean,
    ): PerpsSignal {
        
        val reasons = mutableListOf<String>()
        var score = 50  // Base score
        var confidence = 50
        
        // ═══════════════════════════════════════════════════════════════════
        // PRE-FLIGHT CHECKS - V5.7.4: REMOVED ALL LIMITS FOR PAPER MODE
        // ═══════════════════════════════════════════════════════════════════
        
        // V5.9.611 — paper is training for live: no live-only daily quota or
        // position-count block. Keep the live drawdown stop as real-money safety.
        if (!isPaper) liveRiskRefusal9550()?.let { return noTradeSignal(market, it, reasons) }
        if (!isPaperMode && activePositions.size >= MAX_CONCURRENT_POSITIONS_LIVE) {
            ErrorLogger.info(TAG, "♻️ LIVE PARITY: ignoring legacy perps position cap ${activePositions.size}/$MAX_CONCURRENT_POSITIONS_LIVE")
        }
        
        // Stock market hours - V5.7.4: SKIP CHECK in paper mode (24/7 learning)
        if (market.isStock && !isPaperMode && !isMarketOpen(market)) {
            return noTradeSignal(market, "MARKET_CLOSED", reasons)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // DIRECTION ANALYSIS
        // ═══════════════════════════════════════════════════════════════════

        val direction: PerpsDirection

        // V5.9.381 — consult PerpsStrategy first (funding/OI/LSR-aware,
        // bidirectional). If it returns a setup with conviction, use its
        // direction. Otherwise fall back to the legacy trend/funding path.
        // V5.0.8535 §C13 — native feeds pass WITH their provenance: the row's 0.0 funding / 0.0 OI are placeholders
        // (null here, never "flat"), RSI comes from observed ticks only, volatility is the realised range when the
        // prints are real. PerpsStrategy returns a setup only when at least one native feed was observed.
        val rsiObs8535 = try { PerpsAdvancedAI.observedRsi8535(market) } catch (_: Throwable) { null }
        val perpsStrategySetup = try {
            com.lifecyclebot.perps.strategy.PerpsStrategy.decide(
                symbol = market.symbol,
                priceChange24hPct = marketData.priceChange24hPct,
                volatility24h = marketData.realisedRangePct8535(),
                fundingRate8h = marketData.fundingRate8535(),
                openInterestChange24h = null,   // no open-interest history source in this build: unavailable, not 0
                longShortRatio = marketData.longShortRatio8535(),
                rsi = rsiObs8535?.rsi,
            )
        } catch (_: Exception) { null }

        if (perpsStrategySetup != null) {
            direction = perpsStrategySetup.direction
            score += (perpsStrategySetup.conviction - 45).coerceAtLeast(0)
            confidence += (perpsStrategySetup.conviction - 45).coerceAtLeast(0)
            reasons.addAll(perpsStrategySetup.reasons.map { "⚡ $it" })
            reasons.add("⚡ PerpsStrategy: ${direction.symbol} · lev=${"%.1f".format(perpsStrategySetup.leverage)}x · " +
                "TP=${"%.2f".format(perpsStrategySetup.tpPct)}% SL=${"%.2f".format(perpsStrategySetup.slPct)}%")
        } else {
            // Legacy trend-based direction fallback
            val trend = marketData.getTrend()
            when (trend) {
                "BULLISH" -> {
                    direction = PerpsDirection.LONG
                    score += 15
                    confidence += 10
                    reasons.add("📈 Bullish trend: +${marketData.priceChange24hPct.fmt(1)}%")
                }
                "BEARISH" -> {
                    direction = PerpsDirection.SHORT
                    score += 15
                    confidence += 10
                    reasons.add("📉 Bearish trend: ${marketData.priceChange24hPct.fmt(1)}%")
                }
                else -> {
                    // V5.0.7403 — funding is carry/crowding context, not enough
                    // to invent direction in a neutral market when PerpsStrategy
                    // itself found no setup.
                    return noTradeSignal(market, "NEUTRAL_NO_PERPS_STRATEGY_EDGE", reasons)
                }
            }
        }
        
        // Funding rate bonus — only when legacy fallback owns direction.
        // PerpsStrategy already consumes funding/OI/LSR; do not pay the same
        // microstructure evidence twice and then lever the doubled confidence.
        val fundingFavorable = when (direction) {
            PerpsDirection.LONG -> marketData.isFundingFavorableLong()
            PerpsDirection.SHORT -> marketData.isFundingFavorableShort()
        }
        if (fundingFavorable && perpsStrategySetup == null) {
            score += 8
            confidence += 4
            reasons.add("💰 Funding supports fallback direction")
        } else if (fundingFavorable) {
            reasons.add("💰 Funding already priced into PerpsStrategy")
        }

        // Open-interest crowding — likewise only a separate vote on fallback.
        val lsRatio = marketData.getLongShortRatio()
        val oiScore = if (perpsStrategySetup != null) {
            if ((direction == PerpsDirection.LONG && lsRatio < 0.8) ||
                (direction == PerpsDirection.SHORT && lsRatio > 1.2)) {
                reasons.add("🎯 OI crowding already priced into PerpsStrategy")
            }
            0
        } else when {
            direction == PerpsDirection.LONG && lsRatio < 0.8 -> {
                reasons.add("🐻 Crowded shorts - potential squeeze")
                10
            }
            direction == PerpsDirection.SHORT && lsRatio > 1.2 -> {
                reasons.add("🐂 Crowded longs - potential flush")
                10
            }
            else -> 0
        }
        score += oiScore

        // Volume analysis
        if (marketData.volume24h > 0) {
            score += 5
            confidence += 5
            reasons.add("📊 24h volume: \$${(marketData.volume24h/1_000_000).fmt(1)}M")
        }
        
        // Volatility check
        if (marketData.isVolatile()) {
            confidence -= 5
            reasons.add("⚡ High volatility - leverage/execution risk")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // LEVERAGE INTELLIGENCE
        // ═══════════════════════════════════════════════════════════════════
        
        val baseMax = if (isPaper) MAX_LEVERAGE_PAPER else MAX_LEVERAGE_LIVE
        val baseLev = if (isPaper) BASE_LEVERAGE_PAPER else BASE_LEVERAGE_LIVE
        
        // Calculate optimal leverage based on confidence and streak
        val streakBonus = when {
            // V5.0.7403 — recent wins do not make the next trade safer.
            // Keep downside adaptation, remove hot-hand leverage escalation.
            currentStreak.get() <= -3 -> -2.0
            else -> 0.0
        }
        
        val confidenceLeverage = baseLev + (confidence - 50) * 0.1 + streakBonus
        // V5.0.8535 §C13 — a native setup's leverage (conviction × vol-damped) is the executed leverage, inside the mode cap.
        val recommendedLeverage = (perpsStrategySetup?.leverage ?: confidenceLeverage).coerceIn(1.0, min(baseMax, market.maxLeverage))
        
        // Determine risk tier based on leverage
        val riskTier = when {
            recommendedLeverage <= 2.5 -> PerpsRiskTier.SNIPER
            recommendedLeverage <= 6.0 -> PerpsRiskTier.TACTICAL
            recommendedLeverage <= 12.0 -> PerpsRiskTier.ASSAULT
            else -> PerpsRiskTier.NUKE
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // POSITION SIZING
        // ═══════════════════════════════════════════════════════════════════
        
        val baseSize = 5.0  // 5% of balance
        val sizeMultiplier = when {
            confidence >= 85 -> 2.0
            confidence >= 75 -> 1.5
            confidence >= 65 -> 1.2
            else -> 1.0
        }

        // ── V5.9.884 — BehaviorAI sizing wire-up for PERPS lane ──
        // Final dark-lane closure. PerpsTraderAI scored fluid=0/behavior=0
        // on the audit matrix — completely insulated from the bot's
        // adaptive brain. Perps already has a separate risk axis (leverage),
        // so BehaviorAI shapes ONLY the position-size %, NOT leverage. The
        // riskTier ladder above already encodes leverage-as-risk; we don't
        // want to double-attenuate by also scaling leverage off BehaviorAI.
        //
        // Per doctrine #86: bounded soft-shape, fail-open, no veto.
        // Final cap (2.0..MAX_POSITION_PCT_OF_BALANCE) preserved as safety.
        var behaviorSizeMult = 1.0
        var behaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            behaviorSizeMult = rawSize.coerceIn(0.5, 1.5)

            // Perps confidence ranges 0-100, A bar set high for leveraged risk:
            //   85+ = A, 75+ = B, 65+ = C, else D
            val inferredGrade = when {
                confidence >= 85 -> "A"
                confidence >= 75 -> "B"
                confidence >= 65 -> "C"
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

        // V5.0.7540 — PerpsAutoReplayLearner has learned exact market+
        // direction patterns for years but none of its query surfaces had a
        // production caller. Consume that local evidence as a bounded size
        // shape only. It cannot veto, cannot change leverage, and is neutral
        // when evidence is immature or WR and mean-PnL disagree.
        val replayPatternSizeMult7540 = try {
            PerpsAutoReplayLearner.boundedSizeMultiplier7540(market, direction)
        } catch (_: Throwable) { 1.0 }
        if (kotlin.math.abs(replayPatternSizeMult7540 - 1.0) > 0.0001) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PERPS_REPLAY_PATTERN_SIZE_SHAPED_7540")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    if (replayPatternSizeMult7540 > 1.0)
                        "PERPS_REPLAY_PATTERN_FAVORABLE_7540"
                    else "PERPS_REPLAY_PATTERN_DAMPED_7540"
                )
            } catch (_: Throwable) {}
            reasons.add("🎬 Replay pattern size×${"%.2f".format(replayPatternSizeMult7540)}")
        }

        // V5.0.8535 §C13 — the exact setup's own settled record shapes size (bounded, neutral until five closes).
        val setupGradeMult8535 = perpsStrategySetup?.let { com.lifecyclebot.perps.strategy.PerpsSetupGradeBook8535.sizeMultiplier(it.setup) } ?: 1.0
        if (kotlin.math.abs(setupGradeMult8535 - 1.0) > 0.0001) reasons.add("📒 Setup ${perpsStrategySetup?.setup} size×${"%.2f".format(setupGradeMult8535)}")
        val composed = baseSize * sizeMultiplier * behaviorSizeMult * behaviorGradeMult * replayPatternSizeMult7540 * setupGradeMult8535
        val recommendedSizePct = composed.coerceIn(2.0, MAX_POSITION_PCT_OF_BALANCE)
        
        // ═══════════════════════════════════════════════════════════════════
        // RISK PARAMETERS
        // ═══════════════════════════════════════════════════════════════════
        
        // V5.0.8535 §C13 — the chosen PerpsSetup's TP/SL are the executed TP/SL; the risk tier's only when no native setup decided.
        val takeProfitPct = perpsStrategySetup?.tpPct ?: riskTier.takeProfitPct
        val stopLossPct = perpsStrategySetup?.slPct ?: riskTier.stopLossPct
        
        // ═══════════════════════════════════════════════════════════════════
        // FINAL SCORING
        // ═══════════════════════════════════════════════════════════════════
        
        // Learning bonus - more aggressive in paper mode during bootstrap
        if (isPaper && lifetimeTrades.get() < LEARNING_BOOTSTRAP_TRADES) {
            score += 10
            reasons.add("📚 Bootstrap mode - learning aggressively")
        }
        
        // Discipline bonus
        val discipline = disciplineScore.get()
        if (discipline >= 70) {
            confidence += 5
            reasons.add("🎯 High discipline score: $discipline")
        }

        // V5.8.0: Hivemind historical win-rate adjustment
        val (hiveScoreAdj, hiveConfAdj) = hivePerpsAdjust(market, direction)
        if (hiveScoreAdj != 0 || hiveConfAdj != 0) {
            score += hiveScoreAdj
            confidence += hiveConfAdj
            val hiveWrStr = hivePerpsWinRates["${market.symbol}_${direction.name}"]
                ?.first?.let { "${"%.0f".format(it)}%" } ?: "?"
            reasons.add("🧠 Hive: hist WR=$hiveWrStr → score${if(hiveScoreAdj>=0)"+$hiveScoreAdj" else "$hiveScoreAdj"}")
        }

        val aiReasoning = buildString {
            append("${direction.emoji} ${direction.symbol} ${market.symbol} @ ${riskTier.emoji} ${riskTier.displayName}\n")
            append("Leverage: ${recommendedLeverage.fmt(1)}x | Size: ${recommendedSizePct.fmt(1)}%\n")
            append("TP: +${takeProfitPct.fmt(1)}% | SL: -${stopLossPct.fmt(1)}%")
        }
        
        return PerpsSignal(
            market = market,
            direction = direction,
            score = score.coerceIn(0, 100),
            confidence = confidence.coerceIn(0, 100),
            recommendedLeverage = recommendedLeverage,
            recommendedSizePct = recommendedSizePct,
            recommendedRiskTier = riskTier,
            takeProfitPct = takeProfitPct,
            stopLossPct = stopLossPct,
            reasons = reasons,
            aiReasoning = aiReasoning,
            setup8535 = perpsStrategySetup?.setup ?: "",
        )
    }
    
    private fun noTradeSignal(market: PerpsMarket, reason: String, reasons: MutableList<String>): PerpsSignal {
        reasons.add("🚫 $reason")
        return PerpsSignal(
            market = market,
            direction = PerpsDirection.LONG,
            score = 0,
            confidence = 0,
            recommendedLeverage = 0.0,
            recommendedSizePct = 0.0,
            recommendedRiskTier = PerpsRiskTier.SNIPER,
            takeProfitPct = 0.0,
            stopLossPct = 0.0,
            reasons = reasons,
            aiReasoning = "NO_TRADE: $reason",
        )
    }
    
    private fun isMarketOpen(market: PerpsMarket): Boolean {
        if (!market.isStock) return true  // Crypto is 24/7

        val nyZone = java.util.TimeZone.getTimeZone("America/New_York")
        val cal = java.util.Calendar.getInstance(nyZone)
        val dayOfWeek = cal.get(java.util.Calendar.DAY_OF_WEEK)
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val minute = cal.get(java.util.Calendar.MINUTE)
        val timeInMinutes = hour * 60 + minute

        // Skip weekends
        if (dayOfWeek == java.util.Calendar.SATURDAY || dayOfWeek == java.util.Calendar.SUNDAY) {
            return false
        }

        // Extended hours: 4:00 AM - 8:00 PM ET (includes pre-market and after-hours)
        return timeInMinutes in (4 * 60)..(20 * 60)
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun hasPosition(market: PerpsMarket): Boolean = activePositions.values.any { it.market == market }
    
    fun getPosition(market: PerpsMarket): PerpsPosition? = activePositions.values.find { it.market == market }
    
    fun getActivePositions(): List<PerpsPosition> = activePositions.values.toList()
    internal fun paperRiskPositionCount9550(): Int = paperPositions.size
    
    fun getPositionCount(): Int = activePositions.size
    
    /**
     * V5.0.8418 — V5.0.6855's correlation over-exposure penalty, as a pre-seal sizing step.
     * Bounded [0.25, 1.0] by PerpsCorrelationMatrix; never blocks an entry. Must run before
     * the size is sealed into an intent; after the seal the size is never changed.
     */
    fun correlationAdjustedSize8418(market: PerpsMarket, sizeSol: Double): Double {
        val adjusted = try {
            val over = PerpsCorrelationMatrix.checkOverexposure(
                existingPositions = activePositions.values.map { it.market },
                newMarket = market,
            )
            if (over.shouldReduceSize) {
                ErrorLogger.warn(TAG, "🔗 CORRELATION_OVEREXPOSURE_6855 ${market.symbol}: size x${"%.2f".format(over.sizePenalty)} pre-seal — ${over.warnings.joinToString("; ")}")
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PERPS_CORRELATION_SIZE_PENALTY_6855") } catch (_: Throwable) {}
                (sizeSol * over.sizePenalty).coerceAtLeast(0.0)
            } else sizeSol
        } catch (_: Throwable) { sizeSol }
        return if (adjusted.isFinite() && adjusted > 0.0) adjusted else sizeSol
    }

    /**
     * Open a new position
     */
    fun openPosition(
        market: PerpsMarket,
        direction: PerpsDirection,
        entryPrice: Double,
        sizeSol: Double,
        leverage: Double,
        signal: PerpsSignal,
        isPaper: Boolean,
        executionIntent6565: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent? = null,
    ): PerpsPosition? {
        
        if (hasPosition(market)) {
            ErrorLogger.warn(TAG, "Already have position in ${market.symbol}")
            return null
        }
        
        // V5.0.6855 §CORRELATION_MATRIX_LEARNED_AND_WAS_NEVER_ASKED —
        // PerpsCorrelationMatrix.recordReturn() is wired (PerpsTraderAI:1174) so the
        // matrix accumulates real per-market return correlations on every close, but
        // checkOverexposure() — the one function that turns those correlations into a
        // decision — had ZERO callers. The perps book could therefore open four
        // positions that are one BTC-beta bet with four times the intended risk, and
        // nothing in the stack noticed. The result is a soft size penalty bounded to
        // [0.25, 1.0]; it never blocks an entry, so a correlated market can still be
        // traded and still produce a learning sample, just smaller.
        // V5.0.8418 — the correlation penalty is applied BEFORE the seal (PerpsExecutionEngine
        // calls correlationAdjustedSize8418 ahead of CanonicalSizingBridge/admission). A sealed
        // intent's size is final here: requested (intent) == submitted (sizeSol) == recorded.
        val sizeSol6855 = if (executionIntent6565 == null) correlationAdjustedSize8418(market, sizeSol) else sizeSol
        if (executionIntent6565 != null &&
            !com.lifecyclebot.engine.truth.SizeTriple8418.check("PERPS_OPEN", executionIntent6565.resolvedSize, sizeSol, sizeSol6855)) return null
        // V5.0.8418 (item 7) — USD notional is SOL size × SOL/USD, never × the market's own price.
        val sizeUsd = com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(sizeSol6855, "PERPS_OPEN") ?: return null
        val marginUsd = sizeUsd / leverage

        // Calculate liquidation price
        val liqDistance = (1.0 / leverage) * 0.9  // 90% of margin
        val liquidationPrice = when (direction) {
            PerpsDirection.LONG -> entryPrice * (1 - liqDistance)
            PerpsDirection.SHORT -> entryPrice * (1 + liqDistance)
        }
        
        // Calculate TP/SL prices
        val tpPrice = when (direction) {
            PerpsDirection.LONG -> entryPrice * (1 + signal.takeProfitPct / 100)
            PerpsDirection.SHORT -> entryPrice * (1 - signal.takeProfitPct / 100)
        }
        
        val slPrice = when (direction) {
            PerpsDirection.LONG -> entryPrice * (1 - signal.stopLossPct / 100)
            PerpsDirection.SHORT -> entryPrice * (1 + signal.stopLossPct / 100)
        }
        
        val position = PerpsPosition(
            id = "${market.symbol}_${System.currentTimeMillis()}",
            market = market,
            direction = direction,
            entryPrice = entryPrice,
            currentPrice = entryPrice,
            sizeSol = sizeSol6855,
            sizeUsd = sizeUsd,
            leverage = leverage,
            marginUsd = marginUsd,
            liquidationPrice = liquidationPrice,
            entryTime = System.currentTimeMillis(),
            isPaper = isPaper,
            riskTier = signal.recommendedRiskTier,
            takeProfitPrice = tpPrice,
            stopLossPrice = slPrice,
            trailingStopPct = signal.stopLossPct * 1.5,
            highestPrice = entryPrice,
            lowestPrice = entryPrice,
            entryScore = signal.score,
            entryConfidence = signal.confidence,
            aiLeverage = leverage,
            aiReasoning = signal.aiReasoning,
            setup8535 = signal.setup8535,
        )
        
        if (isPaper) {
            val perpsVersion6565 = executionIntent6565?.candidateVersion
                ?: com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(market.symbol).coerceAtLeast(1L)
            val perpsAdmission6565 = if (executionIntent6565 == null) com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.submit(
                com.lifecyclebot.engine.truth.CanonicalAssetEntryCandidate6551(
                    assetId = market.symbol, symbol = market.symbol,
                    assetClass = com.lifecyclebot.engine.truth.AssetClass.PERPS,
                    mode = "PAPER", direction = direction.name, requestedVenue = "PAPER_PERPS",
                    adapter = "PerpsTraderAI", source = "PerpsExecutionEngine",
                    specialist = "PERPS", score = signal.score.toDouble(), confidence = 1.0,
                    evidence = mapOf("upstreamConfidence" to signal.confidence.toString(), "walletSol" to getBalance(true).toString()),
                    requestedSizeSol = sizeSol6855, price = entryPrice, liquidityUsd = 0.0,
                    routeAvailable = true, candidateVersion = perpsVersion6565,
                    diagnosticSignal = "BUY",
                )
            ) else null
            val perpsIntent6565 = executionIntent6565 ?: when (perpsAdmission6565) {
                is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Allowed -> perpsAdmission6565.intent
                is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Probe -> perpsAdmission6565.intent
                is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Blocked -> {
                    ErrorLogger.warn(TAG, "PAPER OPEN AUTH REJECTED: ${market.symbol} ${perpsAdmission6565.reason}")
                    return null
                }
                is com.lifecyclebot.engine.truth.CanonicalAssetEntryResult6551.Deferred -> {
                    ErrorLogger.warn(TAG, "PAPER OPEN AUTH DEFERRED: ${market.symbol} ${perpsAdmission6565.reason}")
                    return null
                }
                null -> return null
            }
            val canonicalOpen6486 = com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.open(
                positionId = position.id, mint = market.symbol, symbol = market.symbol,
                lane = "PERPS_SYNTHETIC", source = "PerpsTraderAI",
                costSol = sizeSol6855, entryScore = signal.score, tactic = direction.name,
                // V5.0.6525 §ASSET_CLASS + §ENTRY_PRICE.
                assetClass = com.lifecyclebot.engine.truth.AssetClass.PERPS,
                entryPriceUsd = entryPrice,
                entryPriceSource = "PerpsTraderAI/entryPrice",
                executionIntent = perpsIntent6565,
            )
            if (!canonicalOpen6486.applied) {
                ErrorLogger.warn(TAG, "PAPER OPEN REJECTED: ${market.symbol} ${canonicalOpen6486.reason}")
                return null
            }
            if (leverage > 1.0 && com.lifecyclebot.engine.truth.PerpsSandbox6463.isEnabled()) {
                val sandboxResult6558 = com.lifecyclebot.engine.truth.PerpsSandbox6463.openLeveragedPaper(
                    positionId = position.id, mint = market.symbol, leverageX = leverage,
                    entryPx = entryPrice, paperMode = true,
                )
                if (sandboxResult6558 != com.lifecyclebot.engine.truth.PerpsSandbox6463.OpenResult.OPENED) {
                    com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.refund(
                        positionId = position.id,
                        mint = market.symbol,
                        symbol = market.symbol,
                        reason = "PERPS_SANDBOX_REFUSED_6558:$sandboxResult6558",
                    )
                    ErrorLogger.warn(TAG, "PAPER PERP SANDBOX REFUSED: ${market.symbol} $sandboxResult6558")
                    return null
                }
            }
        }

        // Store position only after canonical paper commit.
        activePositions[position.id] = position
        if (isPaper) paperPositions[position.id] = position else livePositions[position.id] = position
        
        // Update stats
        dailyTrades.incrementAndGet()
        if (!isPaper) updateLiveRisk9550 { book, day -> book.opened(day, false) }

        // Deduct margin from balance
        val balanceRef = if (isPaper) paperBalanceBps else liveBalanceBps
        val marginBps = (sizeSol6855 * 10000).toLong()
        balanceRef.addAndGet(-marginBps)

        // V5.9.249: sync into wallet on open — paper debits unified wallet, live refreshes on-chain balance
        if (isPaper) {
            try {
                com.lifecyclebot.engine.FluidLearning.recordPaperBuy(market.symbol, sizeSol6855.coerceAtLeast(0.0))
            } catch (_: Exception) {}
        } else {
            // Live: Perps are synthetic — capital is notionally deployed. Refresh real wallet so
            // the host screen and other traders size off the latest on-chain balance.
            try {
                val fresh = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: 0.0
                if (fresh > 0.0) setLiveBalance(fresh)
            } catch (_: Exception) {}
        }

        // PerpsTraderAI positions are synthetic (in-memory only, no DEX execution).
        // Fee collection is skipped here — MarketsLiveExecutor handles fees for real on-chain trades.

        ErrorLogger.info(TAG, "📊 ${direction.emoji} POSITION OPENED: ${market.emoji} ${market.symbol} | " +
            "${signal.recommendedRiskTier.emoji} ${leverage.fmt(1)}x | " +
            "size=${sizeSol6855.fmt(3)}◎ | entry=\$${entryPrice.fmt(2)} | " +
            "TP=\$${tpPrice.fmt(2)} SL=\$${slPrice.fmt(2)}")
        
        // V5.7.5: Initialize trailing stop
        try {
            PerpsTrailingStop.initPosition(
                positionId = position.id,
                entryPrice = entryPrice,
                direction = direction,
                initialStopLoss = slPrice,
            )
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Trailing stop init error: ${e.message}")
        }
        
        // V5.7.5: Record for position sizing stats
        try {
            // Record entry for performance attribution
            val layerVotes = signal.aiReasoning.split(",").mapNotNull { reason ->
                val parts = reason.trim().split(":")
                if (parts.size >= 2) {
                    PerpsPerformanceAttribution.LayerVote(
                        layerName = parts[0].trim(),
                        direction = direction,
                        confidence = signal.confidence,
                        score = signal.score,
                    )
                } else null
            }
            PerpsPerformanceAttribution.recordEntry(
                tradeId = position.id,
                market = market,
                direction = direction,
                entryPrice = entryPrice,
                layerVotes = layerVotes,
            )
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Attribution recording error: ${e.message}")
        }
        
        // V5.7.5: Send notification
        try {
            PerpsNotificationManager.notifyPositionOpened(
                market = market,
                direction = direction,
                sizeSol = sizeSol6855,
                leverage = leverage.toInt(),
                entryPrice = entryPrice,
            )
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Notification error: ${e.message}")
        }
        
        // V5.8.0: Persist open position to Turso for cross-session learning
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val client = CollectiveLearning.getClient() ?: return@launch
                val instanceId = CollectiveLearning.getInstanceId() ?: ""
                client.savePerpsPosition(PerpsPositionRecord(
                    id = position.id,
                    instanceId = instanceId,
                    market = market.symbol,
                    direction = direction.name,
                    entryPrice = entryPrice,
                    currentPrice = entryPrice,
                    sizeSol = sizeSol6855,
                    sizeUsd = sizeUsd,
                    leverage = leverage,
                    marginUsd = marginUsd,
                    liquidationPrice = position.liquidationPrice,
                    entryTime = position.entryTime,
                    riskTier = signal.recommendedRiskTier.name,
                    takeProfitPrice = tpPrice,
                    stopLossPrice = slPrice,
                    aiScore = signal.score,
                    aiConfidence = signal.confidence,
                    paperMode = isPaper,
                    status = "OPEN",
                    lastUpdate = System.currentTimeMillis()
                ))
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "📊 Position Turso persist error: ${e.message}")
            }
        }

        save()
        return position
    }
    
    /**
     * V5.9.600 BUG-1 FIX: Roll back a position that was recorded in openPosition
     * but whose on-chain swap subsequently failed. Removes from all maps and
     * refunds the margin deducted from the balance — exactly undoes openPosition.
     */
    fun rollbackPosition(positionId: String, sizeSol: Double, isPaper: Boolean) {
        val removed = activePositions[positionId] ?: return
        if (removed.isPaper != isPaper || !activePositions.remove(positionId, removed)) return
        if (isPaper) paperPositions.remove(positionId, removed) else livePositions.remove(positionId, removed)
        dailyTrades.decrementAndGet()
        if (!isPaper) updateLiveRisk9550 { book, day -> book.rolledBack(day, day9550(removed.entryTime), false) }
        // Refund margin
        val balanceRef = if (isPaper) paperBalanceBps else liveBalanceBps
        balanceRef.addAndGet((sizeSol * 10000).toLong())
        if (isPaper) {
            val canonicalRefund6486 = com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.refund(
                positionId = positionId, mint = positionId.substringBefore('_'),
                symbol = positionId.substringBefore('_'), reason = "PERPS_ROLLBACK",
            )
            if (!canonicalRefund6486.applied) {
                ErrorLogger.warn(TAG, "PAPER ROLLBACK REFUND REJECTED: $positionId ${canonicalRefund6486.reason}")
            }
        }
        ErrorLogger.warn(TAG, "📊 ROLLBACK: $positionId — margin refunded ${sizeSol.fmt(4)}◎")
    }

    /**
     * Close a position
     */
    @Synchronized
    fun closePosition(positionId: String, exitPrice: Double, exitReason: PerpsExitSignal): PerpsTrade? {
        val position = activePositions[positionId] ?: return null

        if (position.isPaper) {
            if (!exitPrice.isFinite() || exitPrice <= 0.0) return null
            val marked = position.copy(currentPrice = exitPrice)
            val paperPnlSol = marked.getPnlSol()
            val canonicalClose6486 = com.lifecyclebot.engine.truth.CanonicalPaperTransaction6486.close(
                exitMarkUsd = exitPrice,
                positionId = position.id, mint = position.market.symbol, symbol = position.market.symbol,
                grossProceedsSol = (position.sizeSol + paperPnlSol).coerceAtLeast(0.0),
                exitReason = exitReason.name, terminalSequence = System.currentTimeMillis(),
            )
            if (!canonicalClose6486.applied) {
                ErrorLogger.warn(TAG, "PAPER CLOSE REJECTED: ${position.market.symbol} ${canonicalClose6486.reason}")
                return null
            }
        }
        // A local price projection cannot settle a live trade. Both modes use the
        // canonical terminal receipt for displayed performance and subsequent learning.
        val settled = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId)
            ?.takeIf { it.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED &&
                it.mode.equals(if (position.isPaper) "paper" else "live", ignoreCase = true) }
            ?: return null
        val outcome = try { com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(settled) }
            catch (_: IllegalArgumentException) { return null }
        val pnlSol = outcome.netSol
        if (!pnlSol.isFinite()) return null
        val pnlPct = outcome.returnPct
        val pnlUsd = if (position.sizeSol > 0.0) pnlSol * position.sizeUsd / position.sizeSol else 0.0
        if (!activePositions.remove(positionId, position)) return null
        if (position.isPaper) paperPositions.remove(positionId, position) else livePositions.remove(positionId, position)
        if (!position.isPaper) updateLiveRisk9550 { book, day -> book.closed(day, false, (pnlSol * 10000).toLong()) }
        
        val isWin = pnlPct >= 1.0  // V5.9.225: 1% floor — fee washes not counted as wins
        
        // Update daily stats
        if (isWin) dailyWins.incrementAndGet() else dailyLosses.incrementAndGet()
        dailyPnlBps.addAndGet((pnlSol * 10000).toLong())
        
        // Update lifetime stats
        lifetimeTrades.incrementAndGet()
        if (isWin) lifetimeWins.incrementAndGet() else lifetimeLosses.incrementAndGet()
        lifetimePnlBps.addAndGet((pnlSol * 10000).toLong())
        
        // Track best/worst
        val pnlBps = (pnlSol * 10000).toLong()
        if (pnlBps > lifetimeBestPnlBps.get()) lifetimeBestPnlBps.set(pnlBps)
        if (pnlBps < lifetimeWorstPnlBps.get()) lifetimeWorstPnlBps.set(pnlBps)
        
        // Update streaks
        if (isWin) {
            val streak = currentStreak.incrementAndGet()
            if (streak > 0 && streak > maxWinStreak.get()) maxWinStreak.set(streak)
            consecutiveLosses.set(0)
        } else {
            val streak = currentStreak.decrementAndGet()
            if (streak < 0 && abs(streak) > maxLossStreak.get()) maxLossStreak.set(abs(streak))
            consecutiveLosses.incrementAndGet()
        }
        
        // Update balance - return margin + P&L
        val balanceRef = if (position.isPaper) paperBalanceBps else liveBalanceBps
        val marginBps = (position.sizeSol * 10000).toLong()
        balanceRef.addAndGet(marginBps + pnlBps)

        // V5.9.249: return capital + P&L on close — paper to unified wallet, live refresh on-chain
        if (position.isPaper) {
            try {
                /* V5.0.6972 — pass the REAL exit reason and regime. Both parameters existed and every caller let them default to UNKNOWN@NEUT, collapsing the entire exit-tag learner into one bucket. */ com.lifecyclebot.engine.FluidLearning.recordPaperSell(position.market.symbol, position.sizeSol, pnlSol, exitReason.name, regimeTag6972())
            } catch (_: Exception) {}
        } else {
            // Live: refresh real wallet balance so host screen and sizing stay accurate post-close
            try {
                val fresh = com.lifecyclebot.engine.WalletManager.getWallet()?.getSolBalance() ?: 0.0
                if (fresh > 0.0) setLiveBalance(fresh)
            } catch (_: Exception) {}
        }

        // Positions are synthetic — no close fee charged (no real DEX execution).

        // Update learning
        updateLearning(pnlPct, isWin, position.isPaper)
        // V5.0.8535 §C13 — grade the exact setup the position was entered under.
        try { com.lifecyclebot.perps.strategy.PerpsSetupGradeBook8535.record(position.setup8535, pnlPct) } catch (_: Throwable) {}
        
        // Create trade record
        val trade = PerpsTrade(
            id = "${position.id}_close",
            market = position.market,
            direction = position.direction,
            side = "CLOSE",
            entryPrice = position.entryPrice,
            exitPrice = exitPrice,
            sizeSol = position.sizeSol,
            leverage = position.leverage,
            pnlUsd = pnlUsd,
            pnlPct = pnlPct,
            openTime = position.entryTime,
            closeTime = System.currentTimeMillis(),
            closeReason = exitReason.displayName,
            isPaper = position.isPaper,
            aiScore = position.entryScore,
            aiConfidence = position.entryConfidence,
            riskTier = position.riskTier,
            setup8535 = position.setup8535,
        )
        
        // CanonicalPaperTransaction / MarketsLiveExecutor already publishes the exact
        // position's settled receipt. Do not publish a second price-derived close.

        // Add to recent trades
        synchronized(recentTrades) {
            recentTrades.add(0, trade)
            while (recentTrades.size > MAX_RECENT_TRADES) {
                recentTrades.removeAt(recentTrades.lastIndex)
            }
        }
        
        val emoji = when {
            pnlPct >= 50 -> "🚀"
            pnlPct >= 20 -> "🎯"
            pnlPct > 0 -> "✅"
            pnlPct > -10 -> "😐"
            else -> "💀"
        }
        
        ErrorLogger.info(TAG, "$emoji POSITION CLOSED [${if (position.isPaper) "PAPER" else "LIVE"}]: " +
            "${position.market.emoji} ${position.market.symbol} | " +
            "P&L: ${if (pnlSol >= 0) "+" else ""}${pnlSol.fmt(4)}◎ (${if (pnlPct >= 0) "+" else ""}${pnlPct.fmt(1)}%) | " +
            "reason=${exitReason.displayName}")
        
        // V5.7.4: Record trade for replay learning
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val entryMarketData = PerpsMarketDataFetcher.getMarketData(position.market)
                val exitMarketData = entryMarketData.copy(price = exitPrice)  // Use exit price
                PerpsAutoReplayLearner.recordTrade(trade, entryMarketData, exitMarketData)
                // V5.0.6679: PAPER FluidLearning SELL is recorded once on the synchronous close path.
                ErrorLogger.debug(TAG, "🎬 Trade recorded for learning: ${trade.market.symbol} ${trade.direction.symbol}")
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "🎬 Trade recording failed: ${e.message}")
            }
        }
        
        // V5.7.5: Record exit for performance attribution
        try {
            PerpsPerformanceAttribution.recordExit(
                tradeId = position.id,
                exitPrice = exitPrice,
                pnlPct = pnlPct,
            )
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Attribution exit recording error: ${e.message}")
        }
        
        // V5.7.5: Record for position sizing
        try {
            PerpsPositionSizer.recordTrade(position.market, pnlPct)
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Position sizing recording error: ${e.message}")
        }
        
        // V5.7.5: Remove trailing stop tracking
        try {
            PerpsTrailingStop.removePosition(position.id)
        } catch (e: Exception) { ErrorLogger.warn(TAG, "⚠️ Caught: ${e.message}") }
        
        // V5.7.5: Send notification
        try {
            PerpsNotificationManager.notifyPositionClosed(
                market = position.market,
                direction = position.direction,
                pnlSol = pnlSol,
                pnlPct = pnlPct,
                reason = exitReason.displayName,
            )
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Notification error: ${e.message}")
        }
        
        // V5.7.5: Record correlation data
        try {
            PerpsCorrelationMatrix.recordReturn(position.market, pnlPct)
        } catch (e: Exception) { ErrorLogger.warn(TAG, "⚠️ Caught: ${e.message}") }

        // V5.8.0: Persist closed trade to Turso — this is how the bot REMEMBERS and LEARNS
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val client = CollectiveLearning.getClient() ?: return@launch
                val instanceId = CollectiveLearning.getInstanceId() ?: ""
                val holdMins = (trade.closeTime - trade.openTime) / 60_000.0

                val tradeRecord = PerpsTradeRecord(
                    tradeHash = "PERPS_${position.id}_${trade.closeTime}",
                    instanceId = instanceId,
                    market = position.market.symbol,
                    direction = position.direction.name,
                    entryPrice = position.entryPrice,
                    exitPrice = exitPrice,
                    sizeSol = position.sizeSol,
                    leverage = position.leverage,
                    pnlUsd = pnlUsd,
                    pnlPct = pnlPct,
                    openTime = position.entryTime,
                    closeTime = trade.closeTime,
                    closeReason = exitReason.displayName,
                    riskTier = position.riskTier.name,
                    aiScore = position.entryScore,
                    aiConfidence = position.entryConfidence,
                    paperMode = position.isPaper,
                    isWin = isWin,
                    holdMins = holdMins
                )

                val saved = client.savePerpsTradeRecord(tradeRecord)
                if (saved) {
                    ErrorLogger.debug(TAG, "📊 Perps trade persisted to Turso: ${position.market.symbol} ${position.direction.symbol} ${if (isWin) "WIN" else "LOSS"}")
                    // Update per-market win-rate stats
                    client.updatePerpsMarketStats(
                        market = position.market.symbol,
                        direction = position.direction.name,
                        isWin = isWin,
                        pnlPct = pnlPct,
                        holdMins = holdMins,
                        leverage = position.leverage
                    )
                    // Delete the open position record
                    client.deletePerpsPosition(position.id)
                } else {
                    ErrorLogger.warn(TAG, "📊 Failed to persist perps trade for ${position.market.symbol}")
                }
            } catch (e: Exception) {
                ErrorLogger.debug(TAG, "📊 Turso persist error: ${e.message}")
            }
        }

        // V5.9.211: Sentience wiring — all 41 layers + personality memory
        try {
            val sentienceHoldMins = (System.currentTimeMillis() - position.entryTime) / 60_000.0
            val sentienceIsWin = pnlPct >= 1.0
            com.lifecyclebot.v3.scoring.EducationSubLayerAI.recordSimpleTradeOutcome(
                symbol    = position.market.symbol,
                mint      = position.market.symbol,
                pnlPct    = pnlPct,
                holdMins  = sentienceHoldMins,
                traderTag = "PERPS_${position.direction.name}",
                exitReason = exitReason.name,
            )
            com.lifecyclebot.engine.PersonalityMemoryStore.recordTradeOutcome(
                pnlPct              = pnlPct,
                gaveBackFromPeakPct = 0.0,
                heldMinutes         = sentienceHoldMins.toInt().coerceAtLeast(1),
            )
            if (sentienceIsWin) {
                com.lifecyclebot.engine.SentientPersonality.onTradeWin(position.market.symbol, pnlPct, "PERPS", sentienceHoldMins.toLong() * 60)
            } else {
                com.lifecyclebot.engine.SentientPersonality.onTradeLoss(position.market.symbol, pnlPct, "PERPS", exitReason.name)
            }
        } catch (e: Exception) {
            android.util.Log.d("PerpsTraderAI", "Sentience hook error: ${e.message}")
        }

        // V5.0.6679 — PAPER is already journaled by CanonicalPaperTransaction6486.close.
        // Keep this presentation receipt LIVE-only so PAPER cannot create a second
        // unkeyed SELL or a second CanonicalOutcomeBus terminal event.
        if (!position.isPaper) try {
            val dirEmoji = if (position.direction.name == "LONG") "📈" else "📉"
            TradeHistoryStore.recordTrade(Trade(
                side             = "SELL",
                mode             = "live",
                sol              = position.sizeSol,
                price            = exitPrice,
                ts               = System.currentTimeMillis(),
                reason           = "Perps:${exitReason.displayName}",
                pnlSol           = pnlSol,
                pnlPct           = pnlPct,
                score            = position.entryScore.toDouble(),
                tradingMode      = "Perps_${position.leverage.toInt()}x",
                tradingModeEmoji = dirEmoji,
                mint             = position.market.symbol,
                entryPriceSnapshot = position.entryPrice,
                entryCostSol      = position.sizeSol,
            ))
        } catch (_: Exception) {}

        save()
        return trade
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // EXIT CHECKING
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun checkExit(positionId: String, currentPrice: Double): PerpsExitSignal {
        val position = activePositions[positionId] ?: return PerpsExitSignal.HOLD
        
        // Update current price
        position.currentPrice = currentPrice
        position.lastUpdateTime = System.currentTimeMillis()
        
        val pnlPct = position.getUnrealizedPnlPct()
        val holdMinutes = position.getHoldDurationMinutes()
        
        // Update high/low water marks
        when (position.direction) {
            PerpsDirection.LONG -> {
                if (currentPrice > position.highestPrice) {
                    position.highestPrice = currentPrice
                }
            }
            PerpsDirection.SHORT -> {
                if (currentPrice < position.lowestPrice) {
                    position.lowestPrice = currentPrice
                }
            }
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // EXIT CONDITIONS
        // ═══════════════════════════════════════════════════════════════════
        
        // 1. LIQUIDATION RISK - Emergency exit
        if (position.isNearLiquidation(10.0)) {
            ErrorLogger.warn(TAG, "💀 LIQUIDATION RISK: ${position.market.symbol} | dist=${position.getDistanceToLiquidation().fmt(1)}%")
            return PerpsExitSignal.LIQUIDATION_RISK
        }
        
        // 2. FLUID PROFIT FLOOR / DYNAMIC STOP — shared AATE exit brain.
        // V5.9.1224: Perps was still using static TP/SL + static trailing.
        // Route it through FluidLearningAI so profit recovery and dynamic stops
        // work on Markets/Perps too, not only Meme Executor positions.
        val peakPrice = when (position.direction) {
            PerpsDirection.LONG -> position.highestPrice.coerceAtLeast(position.entryPrice)
            PerpsDirection.SHORT -> if (position.lowestPrice > 0.0 && position.lowestPrice < Double.MAX_VALUE) position.lowestPrice.coerceAtMost(position.entryPrice) else position.entryPrice
        }
        val peakPnlPct = (((peakPrice - position.entryPrice) / position.entryPrice) * 100.0 * position.direction.multiplier * position.leverage).coerceAtLeast(pnlPct)
        val holdSeconds = (System.currentTimeMillis() - position.entryTime) / 1000.0
        val rawStopPct = position.stopLossPrice?.let { sl -> kotlin.math.abs((sl - position.entryPrice) / position.entryPrice * 100.0 * position.leverage) } ?: 8.0
        val fluidStop = try {
            com.lifecyclebot.v3.scoring.FluidLearningAI.getDynamicFluidStop(
                modeDefaultStop = rawStopPct,
                currentPnlPct = pnlPct,
                peakPnlPct = peakPnlPct,
                holdTimeSeconds = holdSeconds,
                volatility = 50.0,
            )
        } catch (_: Throwable) { -rawStopPct }
        if (pnlPct <= fluidStop) {
            ErrorLogger.info(TAG, "🌊 PERPS_FLUID_EXIT: ${position.market.symbol} pnl=${pnlPct.fmt(1)}% peak=${peakPnlPct.fmt(1)}% floor=${fluidStop.fmt(1)}%")
            return if (peakPnlPct > 3.0) PerpsExitSignal.TRAILING_STOP else PerpsExitSignal.STOP_LOSS
        }

        // 3. STATIC STOP LOSS fallback
        if (position.shouldStopLoss()) {
            return PerpsExitSignal.STOP_LOSS
        }
        
        // 4. TAKE PROFIT fallback. Fluid floor above lets runners continue while
        // protecting give-back; this static TP remains a strategy ceiling.
        if (position.shouldTakeProfit()) {
            return PerpsExitSignal.TAKE_PROFIT
        }
        
        // 5. TRAILING STOP fallback - Dynamic trailing for profits
        if (pnlPct > 10.0) {
            val trailPct = try { com.lifecyclebot.v3.scoring.FluidLearningAI.fluidTrailPct(pnlPct) } catch (_: Throwable) { position.trailingStopPct ?: 10.0 }
            val trailFromPeak = when (position.direction) {
                PerpsDirection.LONG -> (position.highestPrice - currentPrice) / position.highestPrice * 100
                PerpsDirection.SHORT -> (currentPrice - position.lowestPrice) / position.lowestPrice * 100
            }
            
            if (trailFromPeak >= trailPct) {
                ErrorLogger.info(TAG, "📉 PERPS_FLUID_TRAIL: ${position.market.symbol} | trail=${trailFromPeak.fmt(1)}% >= ${trailPct.fmt(1)}%")
                return PerpsExitSignal.TRAILING_STOP
            }
        }
        
        // 5. STOCK MARKET CLOSE
        if (position.market.isStock && !isMarketOpen(position.market)) {
            if (holdMinutes > 5) {  // Give 5 min buffer
                return PerpsExitSignal.MARKET_CLOSE
            }
        }
        
        // 6. TIMEOUT - Long holds in paper mode for learning
        val maxHoldHours = if (position.isPaper) 24 else 12
        if (holdMinutes >= maxHoldHours * 60 && abs(pnlPct) < 5.0) {
            return PerpsExitSignal.TIMEOUT
        }
        
        return PerpsExitSignal.HOLD
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LEARNING
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun updateLearning(pnlPct: Double, isWin: Boolean, isPaper: Boolean) {
        // Learning progress
        val increment = when {
            pnlPct >= 50 -> 3   // Big win = big learning
            pnlPct >= 20 -> 2
            isWin -> 1
            pnlPct > -20 -> 1  // Small loss = learning opportunity
            else -> 2          // Big loss = important lesson
        }
        
        val newProgress = (learningProgress.get() + increment).coerceIn(0, 100)
        learningProgress.set(newProgress)
        
        // Discipline score update
        val disciplineChange = when {
            isWin && pnlPct <= 30 -> 1      // Disciplined win (didn't let it run wild)
            isWin && pnlPct > 30 -> 2       // Let winners run
            !isWin && abs(pnlPct) <= 15 -> 1  // Disciplined loss (stopped out properly)
            !isWin -> -1                      // Undisciplined loss
            else -> 0
        }
        
        val newDiscipline = (disciplineScore.get() + disciplineChange).coerceIn(0, 100)
        disciplineScore.set(newDiscipline)
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LIVE READINESS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getLiveReadiness(): PerpsLiveReadiness {
        val trades = lifetimeTrades.get()
        val wins = lifetimeWins.get()
        val losses = lifetimeLosses.get()
        
        val winRate = if (trades > 0) (wins.toDouble() / trades * 100) else 0.0
        val pnlPct = if (paperBalanceBps.get() > 0) {
            ((paperBalanceBps.get() - 500_0000).toDouble() / 500_0000 * 100)
        } else 0.0
        
        // Calculate average leverage from recent trades
        val avgLeverage = synchronized(recentTrades) {
            if (recentTrades.isEmpty()) 0.0
            else recentTrades.take(20).map { it.leverage }.average()
        }
        
        // Max drawdown estimation
        val maxDrawdown = abs(lifetimeWorstPnlBps.get() / 10000.0 / paperBalanceBps.get() * 10000.0 * 100)
            .coerceIn(0.0, 100.0)
        
        val consecutiveLoss = consecutiveLosses.get()
        val discipline = disciplineScore.get()
        
        // Calculate readiness score
        var readiness = 0
        
        // Trade count (max 25 points)
        readiness += when {
            trades >= MIN_PAPER_TRADES_FOR_LIVE -> 25
            trades >= 30 -> 20
            trades >= 20 -> 15
            trades >= 10 -> 10
            else -> 5
        }
        
        // Win rate (max 30 points)
        readiness += when {
            winRate >= 55.0 -> 30
            winRate >= 50.0 -> 25
            winRate >= 45.0 -> 20
            winRate >= 40.0 -> 15
            else -> 5
        }
        
        // Discipline (max 20 points)
        readiness += (discipline * 0.2).toInt()
        
        // Drawdown control (max 15 points)
        readiness += when {
            maxDrawdown <= 10.0 -> 15
            maxDrawdown <= 20.0 -> 12
            maxDrawdown <= 30.0 -> 8
            else -> 3
        }
        
        // Streak stability (max 10 points)
        readiness += when {
            consecutiveLoss == 0 -> 10
            consecutiveLoss <= 2 -> 7
            consecutiveLoss <= 4 -> 4
            else -> 0
        }
        
        // Determine phase (mirrors meme trader progression)
        val phase = when {
            trades >= MIN_PAPER_TRADES_FOR_LIVE && winRate >= MIN_WIN_RATE_FOR_LIVE && readiness >= MIN_READINESS_SCORE_FOR_LIVE -> ReadinessPhase.READY
            consecutiveLoss >= 5 || maxDrawdown > 40.0 -> ReadinessPhase.CAUTION
            trades >= 20 -> ReadinessPhase.PRACTICING
            else -> ReadinessPhase.LEARNING
        }
        
        val recommendation = when (phase) {
            ReadinessPhase.READY -> "✅ Ready for live trading! Start with reduced position sizes."
            ReadinessPhase.CAUTION -> "⚠️ Recent losses detected. Continue paper trading."
            ReadinessPhase.PRACTICING -> "🏋️ Good progress! Paper mode trading freely."
            ReadinessPhase.LEARNING -> "📚 Learning mode active. Trading without limits."
        }
        
        return PerpsLiveReadiness(
            paperTrades = trades,
            paperWinRate = winRate,
            paperPnlPct = pnlPct,
            averageLeverage = avgLeverage,
            maxDrawdownPct = maxDrawdown,
            consecutiveLosses = consecutiveLoss,
            disciplineScore = discipline,
            readinessScore = readiness.coerceIn(0, 100),
            phase = phase,
            recommendation = recommendation,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATS GETTERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun getWinRatePct(): Int {
        val total = dailyWins.get() + dailyLosses.get()
        return if (total > 0) ((dailyWins.get().toDouble() / total) * 100).toInt() else 0
    }
    
    fun getLifetimeWinRatePct(): Int {
        val total = lifetimeWins.get() + lifetimeLosses.get()
        return if (total > 0) ((lifetimeWins.get().toDouble() / total) * 100).toInt() else 0
    }
    
    fun getDailyPnlSol(): Double = dailyPnlBps.get() / 10000.0
    fun getDailyPnlPct(): Double {
        val balance = if (isPaperMode) paperBalanceBps.get() else liveBalanceBps.get()
        return if (balance > 0) (dailyPnlBps.get().toDouble() / balance * 100) else 0.0
    }
    
    fun getDailyTrades(): Int = dailyTrades.get()
    fun getDailyWins(): Int = dailyWins.get()
    fun getDailyLosses(): Int = dailyLosses.get()
    
    fun getLifetimeTrades(): Int = lifetimeTrades.get()
    fun getLifetimeWins(): Int = lifetimeWins.get()
    fun getLifetimeLosses(): Int = lifetimeLosses.get()
    fun getLifetimePnlSol(): Double = lifetimePnlBps.get() / 10000.0
    
    fun getLearningProgress(): Int = learningProgress.get()
    fun getDisciplineScore(): Int = disciplineScore.get()
    
    fun getBalance(isPaper: Boolean): Double {
        // V5.9.249: paper → unified wallet; live → real chain balance via BotService.status.walletSol
        // V5.0.6617 §GLOBAL_CAPITAL_ARBITRATION — paper now routes through
        //   GlobalCapitalArbitration6617 so every lane reads the same
        //   canonical PaperCapitalAuthority6577 cash.
        return if (isPaper) com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("PERPS", paperMode = true)
               else com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("PERPS", paperMode = false,
                   liveWalletSol = com.lifecyclebot.engine.BotService.status.walletSol.takeIf { it > 0.0 } ?: (liveBalanceBps.get() / 10000.0))
    }
    
    // V5.7.6b: Simple getBalance for UI (defaults to paper)
    fun getBalance(): Double = if (isPaperMode)
        com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("PERPS", paperMode = true)
        else com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("PERPS", paperMode = false, liveWalletSol = liveWalletSol7212())
    
    // Shared wallet: sync live SOL balance from WalletManager (called by BotService)
    fun setLiveBalance(sol: Double) {
        liveBalanceBps.set((sol * 10000).toLong())
    }

    // Shared wallet: sync paper balance from BotService (consistent across all traders)
    fun setPaperBalance(sol: Double) {
        if (isPaperMode && sol > 0.0) paperBalanceBps.set((sol * 10000).toLong())
    }

    // Effective balance depending on mode
    // V5.0.6617 §GLOBAL_CAPITAL_ARBITRATION — paper now uses the shared
    //   authority instead of the lane-local paperBalanceBps mirror.
    fun getEffectiveBalance(): Double =
        if (isPaperMode) com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("PERPS", paperMode = true)
        else com.lifecyclebot.engine.truth.GlobalCapitalArbitration6617.availableForLane("PERPS", paperMode = false, liveWalletSol = liveWalletSol7212())

    // V5.7.6b: Set balance for paper trading
    fun setBalance(balanceSol: Double) {
        paperBalanceBps.set((balanceSol * 10000).toLong())
        ErrorLogger.info(TAG, "🔥 PerpsTraderAI balance set to ${"%.2f".format(balanceSol)} SOL")
    }
    
    fun getCurrentStreak(): Int = currentStreak.get()
    fun getMaxWinStreak(): Int = maxWinStreak.get()
    fun getMaxLossStreak(): Int = maxLossStreak.get()
    
    fun getRecentTrades(): List<PerpsTrade> = synchronized(recentTrades) { recentTrades.toList() }
    
    /**
     * Get state for UI display
     */
    fun getState(): PerpsState {
        return PerpsState(
            isPaperMode = isPaperMode,
            isEnabled = isEnabled.get(),
            hasAcknowledgedRisk = hasAcknowledgedRisk.get(),
            paperBalanceSol = paperBalanceBps.get() / 10000.0,
            liveBalanceSol = liveBalanceBps.get() / 10000.0,
            dailyTrades = dailyTrades.get(),
            dailyWins = dailyWins.get(),
            dailyLosses = dailyLosses.get(),
            dailyPnlSol = dailyPnlBps.get() / 10000.0,
            dailyPnlPct = getDailyPnlPct(),
            lifetimeTrades = lifetimeTrades.get(),
            lifetimeWins = lifetimeWins.get(),
            lifetimeLosses = lifetimeLosses.get(),
            lifetimePnlSol = lifetimePnlBps.get() / 10000.0,
            lifetimeBest = lifetimeBestPnlBps.get() / 10000.0,
            lifetimeWorst = if (lifetimeWorstPnlBps.get() == Long.MAX_VALUE) 0.0 else lifetimeWorstPnlBps.get() / 10000.0,
            learningProgress = learningProgress.get() / 100.0,
            maxConsecutiveWins = maxWinStreak.get(),
            maxConsecutiveLosses = maxLossStreak.get(),
            currentStreak = currentStreak.get(),
            aiConfidence = disciplineScore.get(),
            lastSignalTime = System.currentTimeMillis(),
        )
    }
    
    /**
     * Clear all positions (for shutdown)
     */
    fun clearAllPositions() {
        activePositions.clear()
        paperPositions.clear()
        livePositions.clear()
        ErrorLogger.info(TAG, "📊 PERPS: Cleared all positions")
    }

    /**
     * Scale into an existing position (add to winner).
     * Blends additional SOL into the position's average entry.
     */
    fun scaleInPosition(market: PerpsMarket, direction: PerpsDirection, additionalSol: Double): Boolean {
        val pos = activePositions.values.firstOrNull { it.market == market && it.direction == direction }
            ?: return false

        val currentPrice = try {
            PerpsMarketDataFetcher.getCachedPrice(market)?.price?.takeIf { it > 0 } ?: pos.currentPrice
        } catch (_: Exception) { pos.currentPrice }

        val newSize = pos.sizeSol + additionalSol
        val blendedEntry = (pos.entryPrice * pos.sizeSol + currentPrice * additionalSol) / newSize

        val tpDist = pos.takeProfitPrice?.let { kotlin.math.abs(it - pos.entryPrice) } ?: (pos.entryPrice * 0.05)
        val slDist = pos.stopLossPrice?.let { kotlin.math.abs(it - pos.entryPrice) } ?: (pos.entryPrice * 0.02)
        val newTp = if (direction == PerpsDirection.LONG) blendedEntry + tpDist else blendedEntry - tpDist
        val newSl = if (direction == PerpsDirection.LONG) blendedEntry - slDist else blendedEntry + slDist

        val updated = pos.copy(
            sizeSol = newSize,
            entryPrice = blendedEntry,
            currentPrice = currentPrice,
            takeProfitPrice = newTp,
            stopLossPrice = newSl
        )
        activePositions[pos.id] = updated

        ErrorLogger.info(TAG, "SCALE IN: ${market.symbol} ${direction.symbol} +$additionalSol SOL | " +
            "newEntry=$blendedEntry | newSize=$newSize SOL")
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
        if (!authority.isFinite() || authority <= 0.0) return liveBalanceBps.get() / 10000.0
        try {
            com.lifecyclebot.engine.PipelineHealthCollector
                .labelInc("LANE_LIVE_BALANCE_FROM_AUTHORITY_7212_PERPS")
        } catch (_: Throwable) {}
        return authority
    }

}

