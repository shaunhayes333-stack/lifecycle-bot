package com.lifecyclebot.v3.scoring

import android.content.Context
import com.lifecyclebot.engine.AutoCompoundEngine
import com.lifecyclebot.engine.TreasuryCashflowMissionReport
import com.lifecyclebot.engine.TreasurySourceRouter
import com.lifecyclebot.engine.ErrorLogger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * CASH GENERATION AI - "TREASURY MODE" v2.0
 * ═══════════════════════════════════════════════════════════════════════════════
 *
 * A conservative, profit-focused trading mode designed for consistent daily cash flow.
 * User-configured for ACTIVE scalping with ULTRA-CONSERVATIVE loss limits.
 *
 * USER REQUIREMENTS (Dec 2024):
 * ─────────────────────────────────────────────────────────────────────────────
 * 1. Daily Loss Limit: $100 (ULTRA-CONSERVATIVE) - pause after hitting
 * 2. Position Sizing: DYNAMIC - shrinks as daily target approaches
 * 3. Trade Frequency: ACTIVE (100+ trades/day, quick scalps)
 * 4. Profit Taking: QUICK SCALPS (5-10% profit, fast exit)
 * 5. SEPARATE Paper/Live Treasury Balances - switch display with mode
 *
 * PHILOSOPHY:
 * - Many small wins (5-10%) through quick scalping
 * - Cut losses IMMEDIATELY (max -2% per trade, $50/day total)
 * - Only C+ grade confidence setups
 * - Feed the treasury, never drain it
 * - "2nd shadow mode" that runs CONCURRENTLY with other trading
 *
 * GOALS:
 * - Target: $500-$1000 daily profit
 * - Max drawdown: $100/day
 * - Win rate target: 70%+
 * - Trade count: 100+ per day
 *
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object CashGenerationAI {

    private const val TAG = "CashGenAI"

    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION
    // ═══════════════════════════════════════════════════════════════════════════

    private const val DAILY_MAX_LOSS_SOL = 1.0

    // Position sizing - V5.6.6: AGGRESSIVE DYNAMIC scaling
    // Treasury is the money printer - it should scale with success!
    private const val BASE_POSITION_SOL = 0.15        // V5.6.6: Raised from 0.10 - minimum viable scalp
    private const val MAX_POSITION_SOL = 2.0          // V5.6.6: Raised from 0.50 - allow real size with big wallet
    private const val MIN_POSITION_SOL = 0.05         // V5.6.6: Raised from 0.03 - below this isn't worth fees
    private const val POSITION_SCALE_FACTOR = 1.25    // V5.6.6: Raised from 1.15 - confidence bonus
    private const val WALLET_SCALE_FACTOR = 0.08      // V5.6.6: Raised from 0.03 - 8% of balance per trade
    // V5.0.8555 §LANE_SWEEP — superseded 0.15 (+15 % size per consecutive win, up to 5): sizing follows the stop distance
    // and the edge (cheat sheet), not a hot hand; the streak is still tracked and reported.
    private const val WIN_STREAK_SCALE = 0.0

    // Exit strategy - V5.6.6: Dynamic TP/SL that Treasury controls
    private const val TAKE_PROFIT_PCT_PAPER = 15.0  // 8485: owner — "everything needs bigger win targets, 3% is bullshit"; trade-1 targets, cost ~3.3% a curve round trip
    private const val TAKE_PROFIT_PCT_LIVE = 15.0
    private const val TAKE_PROFIT_MIN_PCT = 10.0      // defensive mode floor (was 2.5)
    private const val TAKE_PROFIT_PCT = 15.0
    private const val TAKE_PROFIT_MAX_PCT = 40.0      // was 20
    private const val STOP_LOSS_PCT = -8.0            // was -5: a -5 % stop sat 1.7 points past a 3.3 % round trip
    // V5.0.9336 — this desk's own trade-1 contract, read by FieldManual7715.mandateFor (was one shared mandate per lane family)
    internal const val DESK_TARGET_PCT_9336 = TAKE_PROFIT_PCT
    internal const val DESK_STOP_PCT_9336 = -STOP_LOSS_PCT
    private const val TRAILING_STOP_PCT = 8.0         // was 2: give-back from the high, armed above TRAIL_ARM_PCT
    private const val TRAIL_ARM_PCT = 12.0            // was a bare 5.0 at both call sites
    private const val MAX_HOLD_MINUTES = 45           // V5.6.6: Extended from 30 - let winners run
    private const val REENTRY_COOLDOWN_MS = 5_000L

    private const val MIN_PROFIT_FOR_LIVE = 2.5

    // Trade frequency - V5.2.12: Raised max positions for more learning volume
    private const val MIN_TRADES_PER_DAY = 100
    private const val MAX_CONCURRENT_POSITIONS = 80  // V5.9.613: no treasury lane choke under 500/day target

    // ═══════════════════════════════════════════════════════════════════════════
    // COMPOUNDING & IMMEDIATE TRADING
    // ═══════════════════════════════════════════════════════════════════════════

    private const val COMPOUNDING_ENABLED = true
    private const val COMPOUNDING_RATIO = 0.5
    private const val IMMEDIATE_TRADING = true
    private const val MIN_WARMUP_TOKENS = 0

    @Volatile
    private var isWarmedUp = true

    @Volatile
    private var tokensSeenSinceStart = 0

    // ═══════════════════════════════════════════════════════════════════════════
    // STATE TRACKING
    // ═══════════════════════════════════════════════════════════════════════════

    private val paperDailyPnlSolBps = AtomicLong(0)
    private val paperDailyWins = AtomicInteger(0)
    private val paperDailyLosses = AtomicInteger(0)
    private val paperDailyTradeCount = AtomicInteger(0)
    private val paperTreasuryBalanceBps = AtomicLong(0)  // V5.9.495p — operator: treasury defaults to $0 (paper+live), only credited on realized profit

    private val liveDailyPnlSolBps = AtomicLong(0)
    private val liveDailyWins = AtomicInteger(0)
    private val liveDailyLosses = AtomicInteger(0)
    private val liveDailyTradeCount = AtomicInteger(0)
    private val liveTreasuryBalanceBps = AtomicLong(0)
    
    // V5.6.6: Win streak tracking for position scaling
    private val paperWinStreak = AtomicInteger(0)
    private val liveWinStreak = AtomicInteger(0)
    private val winStreak: AtomicInteger
        get() = if (isPaperMode) paperWinStreak else liveWinStreak
    
    // V5.6.6: Track actual wallet balance for proper scaling
    @Volatile
    private var lastKnownWalletBalance: Double = 1.0  // SOL

    @Volatile
    private var isPaperMode: Boolean = true

    private var lastResetDay = 0

    private val paperPositions = mutableMapOf<String, TreasuryPosition>()
    private val livePositions = mutableMapOf<String, TreasuryPosition>()

    private val recentExits = mutableMapOf<String, Long>()

    private val activePositions: MutableMap<String, TreasuryPosition>
        get() = if (isPaperMode) paperPositions else livePositions

    private val dailyPnlSolBps: AtomicLong
        get() = if (isPaperMode) paperDailyPnlSolBps else liveDailyPnlSolBps

    private val dailyWins: AtomicInteger
        get() = if (isPaperMode) paperDailyWins else liveDailyWins

    private val dailyLosses: AtomicInteger
        get() = if (isPaperMode) paperDailyLosses else liveDailyLosses

    private val dailyTradeCount: AtomicInteger
        get() = if (isPaperMode) paperDailyTradeCount else liveDailyTradeCount

    private val treasuryBalanceBps: AtomicLong
        get() = if (isPaperMode) paperTreasuryBalanceBps else liveTreasuryBalanceBps

    private val currentPrices = ConcurrentHashMap<String, Double>()
    private val lastPriceUpdate = ConcurrentHashMap<String, Long>()

    data class TreasuryPosition(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entrySol: Double,
        val entryTime: Long,
        val targetPrice: Double,
        val stopPrice: Double,
        var highWaterMark: Double,
        var trailingStop: Double,
        val isPaper: Boolean,
        // V5.9.270: expose current price for LLM context PnL computation
        var currentPrice: Double = 0.0,
        // V5.9.436 — entry treasury score for outcome attribution.
        val entryScore: Int = 0,
        val ownerLane: String = "TREASURY",
    )

    data class TreasurySignal(
        val shouldEnter: Boolean,
        val positionSizeSol: Double,
        val takeProfitPct: Double,
        val stopLossPct: Double,
        val confidence: Int,
        val reason: String,
        val mode: TreasuryMode,
        val isPaperMode: Boolean,
        // V5.9.436 — entry treasury score so caller can stash on Position.
        val entryScore: Int = 0,
    )

    enum class TreasuryMode {
        HUNT,
        CRUISE,
        DEFENSIVE,
        PAUSED,
        AGGRESSIVE,
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODE MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════

    fun setTradingMode(isPaper: Boolean) {
        if (isPaperMode != isPaper) {
            // V5.6.11: When switching from PAPER to LIVE, transfer learned stats
            if (!isPaper && isPaperMode) {
                transferPaperLearningToLive()
            }
            ErrorLogger.info(
                TAG,
                "💰 TREASURY MODE SWITCH: ${if (isPaper) "PAPER" else "LIVE"} | " +
                    "Balance: ${getTreasuryBalance(isPaper).fmt(4)} SOL",
            )
        }
        isPaperMode = isPaper
    }
    
    /**
     * V5.6.11: Transfer paper learning stats to live mode
     * This ensures LIVE mode starts with all the patterns learned in PAPER mode
     */
    private fun transferPaperLearningToLive() {
        try {
            // Transfer win streak if paper had a positive streak
            val paperStreak = paperWinStreak.get()
            if (paperStreak > liveWinStreak.get()) {
                liveWinStreak.set(paperStreak)
                ErrorLogger.info(TAG, "💰 TRANSFER: Win streak $paperStreak from PAPER to LIVE")
            }
            
            // Transfer daily PnL if paper was profitable today
            val paperPnl = paperDailyPnlSolBps.get()
            if (paperPnl > 0 && liveDailyPnlSolBps.get() == 0L) {
                // Only transfer if live hasn't started trading yet today
                liveDailyPnlSolBps.set(paperPnl)
                ErrorLogger.info(TAG, "💰 TRANSFER: Daily PnL ${paperPnl/100.0} SOL from PAPER to LIVE")
            }
            
            // Transfer daily wins/losses counts
            if (liveDailyWins.get() == 0 && liveDailyLosses.get() == 0) {
                liveDailyWins.set(paperDailyWins.get())
                liveDailyLosses.set(paperDailyLosses.get())
                liveDailyTradeCount.set(paperDailyTradeCount.get())
                ErrorLogger.info(TAG, "💰 TRANSFER: Daily stats W=${paperDailyWins.get()} L=${paperDailyLosses.get()} from PAPER to LIVE")
            }
            
            // V5.9.306: BUG FIX — DO NOT TRANSFER TREASURY BALANCE FROM PAPER → LIVE.
            // Treasury balance represents REAL locked SOL; copying paper balance into
            // live made the UI show 14,107 SOL (~$1.2M) phantom balance the moment a
            // user switched modes. Live treasury must ONLY grow from real on-chain
            // trade profits via addToTreasury(isPaper=false).
            //
            // We DO transfer the LEARNED stats above (daily wins/losses/trade counts),
            // because those are knowledge metrics, not real money. The compounded
            // balance is real money and stays separate.
            val paperBalanceForLog = paperTreasuryBalanceBps.get() / 100.0
            ErrorLogger.info(TAG, "💰 TRANSFER: paper treasury ${paperBalanceForLog.fmt(4)} SOL retained in PAPER only (NOT copied to LIVE)")
            
            ErrorLogger.info(TAG, "💰 PAPER→LIVE TRANSFER COMPLETE: stats transferred, live balance untouched")
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "💰 TRANSFER ERROR: ${e.message}")
        }
    }
    
    // V5.6.6: Update wallet balance for proper position scaling
    fun updateWalletBalance(balanceSol: Double) {
        // Do NOT clamp to 0.1 — masking a tiny wallet allows sizing to exceed real capacity.
        // The SmartSizer dust floor (0.005 SOL) handles the "too small to trade" case downstream.
        lastKnownWalletBalance = balanceSol.coerceAtLeast(0.0)
    }

    fun getTreasuryBalance(isPaper: Boolean): Double {
        return if (isPaper) {
            paperTreasuryBalanceBps.get() / 100.0
        } else {
            liveTreasuryBalanceBps.get() / 100.0
        }
    }

    fun getCurrentTreasuryBalance(): Double = treasuryBalanceBps.get() / 100.0

    fun addToTreasury(profitSol: Double, isPaper: Boolean) {
        if (profitSol <= 0) return
        // V5.9.284: Per-call sanity guard — single trade profit cannot exceed 50 SOL for live.
        // Prevents oracle spikes or fee miscalculations from pumping the live treasury counter.
        val sanitizedProfit = if (!isPaper) profitSol.coerceAtMost(50.0) else profitSol
        if (sanitizedProfit != profitSol) {
            ErrorLogger.warn(TAG, "💰 TREASURY addToTreasury CLAMPED: ${profitSol.fmt(4)} → ${sanitizedProfit.fmt(4)} SOL (live 50 SOL/call cap)")
        }
        try { TreasuryCashflowMissionReport.recordTreasuryFeed(sanitizedProfit, isPaper) } catch (_: Throwable) {}
        val bps = (sanitizedProfit * 100).toLong()

        // Treasury total cap: live=1000 SOL max, paper=100k SOL max
        val MAX_TREASURY_BPS = if (!isPaper) 100_000L else 10_000_000_00L
        
        if (isPaper) {
            val newBalance = paperTreasuryBalanceBps.addAndGet(bps)
            if (newBalance > MAX_TREASURY_BPS) {
                paperTreasuryBalanceBps.set(MAX_TREASURY_BPS)
                ErrorLogger.warn(TAG, "💰 PAPER TREASURY CAPPED at ${MAX_TREASURY_BPS/100.0} SOL (was ${newBalance/100.0})")
            }
        } else {
            val newBalance = liveTreasuryBalanceBps.addAndGet(bps)
            if (newBalance > MAX_TREASURY_BPS) {
                liveTreasuryBalanceBps.set(MAX_TREASURY_BPS)
                // V5.9.284: Hard cap at 1000 SOL for live treasury to prevent phantom inflation
                ErrorLogger.warn(TAG, "💰 LIVE TREASURY CAPPED at ${MAX_TREASURY_BPS/100.0} SOL (was ${newBalance/100.0}) — possible accumulation artifact")
            }
        }
        ErrorLogger.info(
            TAG,
            "💰 TREASURY +${profitSol.fmt(4)} SOL | " +
                "Total ${if (isPaper) "PAPER" else "LIVE"}: ${getTreasuryBalance(isPaper).fmt(4)} SOL",
        )
        // V5.6.28: Auto-save after treasury balance change
        save()
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // V5.6.28: PERSISTENCE - Save/Restore treasury state across app restarts
    // ═══════════════════════════════════════════════════════════════════════════
    
    private const val PREFS_NAME = "cash_generation_ai_state"
    @Volatile private var ctx: Context? = null
    @Volatile private var lastSaveTime: Long = 0L
    private const val SAVE_THROTTLE_MS = 10_000L  // Only save every 10 seconds max
    
    /**
     * Initialize CashGenerationAI with context and restore persisted state.
     * Call this from BotService.onCreate() BEFORE any trading starts.
     */
    fun init(context: Context) {
        ctx = context.applicationContext
        restore()
        ErrorLogger.info(TAG, "💰 CashGenerationAI initialized | Paper: ${getTreasuryBalance(true).fmt(4)} SOL | Live: ${getTreasuryBalance(false).fmt(4)} SOL")
    }
    
    /**
     * Save treasury state to SharedPreferences.
     * Throttled to max once per 10 seconds to prevent excessive I/O.
     */
    fun save(force: Boolean = false) {
        val c = ctx ?: return
        val now = System.currentTimeMillis()
        
        // Throttle saves unless forced
        if (!force && now - lastSaveTime < SAVE_THROTTLE_MS) {
            return
        }
        lastSaveTime = now
        
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val obj = JSONObject().apply {
                put("paper_treasury_bps", paperTreasuryBalanceBps.get())
                put("live_treasury_bps", liveTreasuryBalanceBps.get())
                put("paper_win_streak", paperWinStreak.get())
                put("live_win_streak", liveWinStreak.get())
                put("paper_daily_pnl_bps", paperDailyPnlSolBps.get())
                put("paper_daily_wins", paperDailyWins.get())
                put("paper_daily_losses", paperDailyLosses.get())
                put("paper_daily_trades", paperDailyTradeCount.get())
                put("live_daily_pnl_bps", liveDailyPnlSolBps.get())
                put("live_daily_wins", liveDailyWins.get())
                put("live_daily_losses", liveDailyLosses.get())
                put("live_daily_trades", liveDailyTradeCount.get())
                put("last_reset_day", lastResetDay)
                put("saved_at", System.currentTimeMillis())
            }
            prefs.edit().putString("state", obj.toString()).apply()
            ErrorLogger.debug(TAG, "💾 Saved CashGenerationAI state: Paper=${paperTreasuryBalanceBps.get()/100.0} SOL")
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "💾 Save failed: ${e.message}")
        }
    }
    
    /**
     * Restore treasury state from SharedPreferences.
     */
    private fun restore() {
        val c = ctx ?: return
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val json = prefs.getString("state", null) ?: return
            
            val obj = JSONObject(json)
            
            // Restore paper treasury balance
            // Cap at 100,000 SOL (10,000,000 bps) — rejects corrupted values from
            // price-scale anomalies while preserving any legitimate accumulated balance.
            // V5.9.495p — default seed lowered from 600 bps (~$500 phantom) to 0;
            // treasury only grows from realized profit input, never from a fake seed.
            val savedPaperBps = obj.optLong("paper_treasury_bps", 0L)
            if (savedPaperBps > 0) {
                val cappedPaperBps = savedPaperBps.coerceAtMost(10_000_000L)
                if (savedPaperBps != cappedPaperBps) {
                    ErrorLogger.warn(TAG, "💾 TREASURY CORRUPTED: paper=${savedPaperBps/100.0} SOL — clamped to ${cappedPaperBps/100.0} SOL")
                }
                paperTreasuryBalanceBps.set(cappedPaperBps)
            }

            // Restore live treasury balance
            // V5.9.284: Hard sanity cap at 1000 SOL on restore — values above this are
            // accumulation artifacts (auto-compound routing errors, fee tracking overflow,
            // etc). A real live session starting from <1 SOL wallet cannot legitimately
            // accumulate >1000 SOL in treasury. This prevents the 14107 SOL phantom balance
            // from inflating position sizing via SIZE CALC.
            val LIVE_TREASURY_SANITY_CAP_BPS = 100_000L  // 1000 SOL
            val savedLiveBps = obj.optLong("live_treasury_bps", 0L)
            if (savedLiveBps > 0) {
                val cappedLiveBps = savedLiveBps.coerceAtMost(LIVE_TREASURY_SANITY_CAP_BPS)
                if (savedLiveBps != cappedLiveBps) {
                    ErrorLogger.warn(TAG, "💾 TREASURY CORRUPTED: live=${savedLiveBps/100.0} SOL > 1000 SOL sanity cap — reset to ${cappedLiveBps/100.0} SOL")
                }
                liveTreasuryBalanceBps.set(cappedLiveBps)
            }
            
            // Restore win streaks
            paperWinStreak.set(obj.optInt("paper_win_streak", 0))
            liveWinStreak.set(obj.optInt("live_win_streak", 0))
            
            // Restore daily stats (only if same day)
            val savedDay = obj.optInt("last_reset_day", 0)
            val currentDay = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
            
            if (savedDay == currentDay) {
                paperDailyPnlSolBps.set(obj.optLong("paper_daily_pnl_bps", 0L))
                paperDailyWins.set(obj.optInt("paper_daily_wins", 0))
                paperDailyLosses.set(obj.optInt("paper_daily_losses", 0))
                paperDailyTradeCount.set(obj.optInt("paper_daily_trades", 0))
                liveDailyPnlSolBps.set(obj.optLong("live_daily_pnl_bps", 0L))
                liveDailyWins.set(obj.optInt("live_daily_wins", 0))
                liveDailyLosses.set(obj.optInt("live_daily_losses", 0))
                liveDailyTradeCount.set(obj.optInt("live_daily_trades", 0))
                lastResetDay = savedDay
                ErrorLogger.info(TAG, "💾 Restored daily stats (same day)")
            } else {
                // New day - reset daily stats but keep treasury balance
                lastResetDay = currentDay
                ErrorLogger.info(TAG, "💾 New day detected - daily stats reset, treasury preserved")
            }
            
            ErrorLogger.info(TAG, "💾 Restored CashGenerationAI: Paper=${paperTreasuryBalanceBps.get()/100.0} SOL | Live=${liveTreasuryBalanceBps.get()/100.0} SOL")
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "💾 Restore failed: ${e.message}")
        }
    }
    
    /**
     * V5.6.28c: MANUAL RESTORATION - Allows user to restore paper treasury balance
     * that was lost due to missing persistence in earlier versions.
     * 
     * @param treasurySol The paper treasury balance to restore (in SOL)
     */
    fun manualRestorePaperTreasury(treasurySol: Double) {
        val bps = (treasurySol * 100).toLong()
        paperTreasuryBalanceBps.set(bps)
        save()
        ErrorLogger.info(TAG, "🔧 MANUAL RESTORE: Paper treasury set to ${treasurySol.fmt(4)} SOL")
    }
    
    /**
     * V5.6.28c: MANUAL RESTORATION - Allows user to restore live treasury balance.
     * 
     * @param treasurySol The live treasury balance to restore (in SOL)
     */
    fun manualRestoreLiveTreasury(treasurySol: Double) {
        val bps = (treasurySol * 100).toLong()
        liveTreasuryBalanceBps.set(bps)
        save()
        ErrorLogger.info(TAG, "🔧 MANUAL RESTORE: Live treasury set to ${treasurySol.fmt(4)} SOL")
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // FLUID LEARNING
    // ═══════════════════════════════════════════════════════════════════════════

    fun getCurrentConfidenceThreshold(): Int = FluidLearningAI.getTreasuryConfidenceThreshold()

    fun getCurrentScoreThreshold(): Int = FluidLearningAI.getMinScoreThreshold()

    // ═══════════════════════════════════════════════════════════════════════════
    // CORE EVALUATION
    // ═══════════════════════════════════════════════════════════════════════════

    fun evaluate(
        mint: String,
        symbol: String,
        currentPrice: Double,
        liquidityUsd: Double,
        topHolderPct: Double,
        buyPressurePct: Double,
        v3Score: Int,
        v3Confidence: Int,
        momentum: Double,
        volatility: Double,
        discoverySource: String = "",
        priceSource: String = "",
        priceDex: String = "",
        tokenAgeMinutes: Double = 30.0,
        ownerLane: String = "TREASURY",
    ): TreasurySignal {
        val mode = getCurrentMode()

        // V5.0.4224 — lane-local PAUSED soft-shapes Treasury/CashGen into
        // recovery probes instead of hard-stopping compounding flow. Global
        // SecurityGuard/KillSwitch remains catastrophic drawdown authority.
        val dailyLossRecoveryProbe = mode == TreasuryMode.PAUSED
        if (dailyLossRecoveryProbe) {
            ErrorLogger.warn(TAG, "💰 TREASURY_DAILY_LOSS_RECOVERY_PROBE_4224 — local loss cap hit; size×0.35")
        }

        var treasuryScore = 0
        val scoreReasons = mutableListOf<String>()

        // V5.9.1307 — TREASURY LIQUIDITY REALITY FLOOR (fish in the right pond).
        // TREASURY is a CONSERVATIVE SCALPER by design: many small 5-10% wins on
        // LIQUID setups, "feed the treasury never drain it", 70% WR target. But the
        // pump.fun firehose was feeding it $2-3K-liquidity brand-new rugs (snapshot
        // 3274), which gap -30% and dumped it into its TREASURY|S61+ -31% death band
        // (the single worst bleeder by EV, -20.9%/trade). The fix is at the SOURCE:
        // a scalper must not scalp illiquid rugs. Require a real liquidity base before
        // TREASURY will consider a token. Paper keeps a lower floor so it still learns
        // the boundary; live demands depth. Doctrine-clean: this is the lane self-
        // selecting its OWN proper pond, not an external veto or a scanner choke —
        // the meme lanes still take these tokens. Fail-open if liquidity unknown (0).
        // V5.0.6008 — COLD-START OVERRIDE. During the first 30 lifetime
        // trades (fresh install), use MOONSHOT-style permissive floor so
        // TREASURY/CashGen can actually trade and start learning. Without
        // this, a new user gets ZERO Treasury trades until they've accrued
        // 30 memelane closes elsewhere — a chicken-and-egg trap. Once the
        // AGI stack has real data, the learned V5.9.1307 floor takes over.
        // V5.0.6072 — MONEY PRINTER UNCHOKE. The lane election (cashGenProofOk,
        // V5.0.6047) admits tokens with liq ≥ $2K to Treasury eval, but this
        // floor then hard-rejected everything under $12K/$25K — nearly the
        // entire meme firehose died at treasury_liq_floor and the operator saw
        // "cash generator/treasury isn't running". Align the doctrines: keep a
        // real anti-rug depth floor but open the scalp pond ($5K paper / $10K
        // live). Score threshold + anti-FOMO clamp + FDG remain unchanged.
        // V5.0.7550 — identical Treasury/CashGen admission pond in PAPER and LIVE.
        // V5.0.8555 §LANE_SWEEP — superseded 10_000: the treasury / cashgen pond is the lane's own cheat-sheet pond
        // (TreasuryScannerFeed: $50k+ liquidity); the $10k pool admitted the fresh memes that made 200 of 338 TREASURY
        // decisions (fresh TREASURY rows -8.1 %, age<60 min -7.75 %, chg1h>=30 -10.7 %).
        val learnedTreasuryMinLiq = com.lifecyclebot.engine.TreasuryScannerFeed.MIN_TREASURY_LIQUIDITY
        val treasuryMinLiq = com.lifecyclebot.engine.ColdStartPriors.applyLiquidityFloor(ownerLane, learnedTreasuryMinLiq)
        if (liquidityUsd > 0.0 && liquidityUsd < treasuryMinLiq) {
            try { TreasuryCashflowMissionReport.recordRejected("treasury_liq_floor_${liquidityUsd.toInt()}_below_${treasuryMinLiq.toInt()}", mode.name, isPaperMode) } catch (_: Throwable) {}
            return TreasurySignal(
                shouldEnter = false,
                positionSizeSol = 0.0,
                takeProfitPct = 0.0,
                stopLossPct = 0.0,
                confidence = 0,
                reason = "treasury_liq_floor_${liquidityUsd.toInt()}_below_${treasuryMinLiq.toInt()}_(wrong_pond_scalper_needs_depth)",
                mode = mode,
                isPaperMode = isPaperMode,
            )
        }

        val liqScore = when {
            liquidityUsd >= 50_000 -> 25
            liquidityUsd >= 20_000 -> 20
            liquidityUsd >= 10_000 -> 15
            liquidityUsd >= 5_000 -> 10
            else -> 0
        }
        treasuryScore += liqScore
        if (liqScore > 0) scoreReasons.add("liq+$liqScore")

        val buyScore = when {
            buyPressurePct >= 70 -> 30
            buyPressurePct >= 60 -> 25
            buyPressurePct >= 55 -> 20
            buyPressurePct >= 50 -> 15
            buyPressurePct >= 45 -> 10
            buyPressurePct >= 40 -> 5
            else -> 0
        }
        treasuryScore += buyScore
        if (buyScore > 0) scoreReasons.add("buy+$buyScore")

        val momentumScore = when {
            momentum >= 10 -> 20
            momentum >= 5 -> 15
            momentum >= 2 -> 10
            momentum >= 0 -> 5
            momentum >= -3 -> 0
            momentum >= -5 -> -5
            else -> -10
        }
        treasuryScore += momentumScore
        if (momentumScore != 0) {
            scoreReasons.add("mom${if (momentumScore > 0) "+" else ""}$momentumScore")
        }
        // V5.0.8535 §P1-05 — the overheated scalp entry (the bands this file itself calls anti-predictive) is docked in EVERY
        // recovery mode, not only behind the AGGRESSIVE anti-FOMO clamp below (which stays).
        val overheat8535 = SaturationPenalty8535.scalp8535(buyPressurePct, momentum)
        if (overheat8535 > 0) { treasuryScore -= overheat8535; scoreReasons.add("overheat8535-$overheat8535") }

        val volScore = when {
            volatility in 20.0..60.0 -> 15
            volatility in 10.0..70.0 -> 10
            volatility in 5.0..80.0 -> 5
            else -> 0
        }
        treasuryScore += volScore
        if (volScore > 0) scoreReasons.add("vol+$volScore")

        val holderPenalty = when {
            topHolderPct <= 10 -> 0
            topHolderPct <= 20 -> -2
            topHolderPct <= 30 -> -5
            topHolderPct <= 40 -> -10
            else -> -20
        }
        treasuryScore += holderPenalty
        if (holderPenalty < 0) scoreReasons.add("holder$holderPenalty")

        val modeBonus = when (mode) {
            TreasuryMode.AGGRESSIVE -> 10
            TreasuryMode.HUNT -> 5
            TreasuryMode.CRUISE -> 0
            TreasuryMode.DEFENSIVE -> -5
            TreasuryMode.PAUSED -> 0
        }
        treasuryScore += modeBonus
        if (modeBonus != 0) {
            scoreReasons.add("mode${if (modeBonus > 0) "+" else ""}$modeBonus")
        }

        // V5.0.4309 — source-family soft influence. Treasury is a cashflow
        // lane; a graduated Raydium/Meteora/Orca pool is not the same pond as
        // a two-minute PumpPortal newborn.  This never rejects and never calls
        // an API; it only lets existing source metadata nudge score/conf/size.
        val sourceBias4309 = try {
            TreasurySourceRouter.bias(
                discoverySource = discoverySource,
                priceSource = priceSource,
                priceDex = priceDex,
                liquidityUsd = liquidityUsd,
                ageMinutes = tokenAgeMinutes,
            )
        } catch (_: Throwable) { TreasurySourceRouter.SourceBias("UNKNOWN", 0, 0, 1.0, "source_router_fail_open") }
        treasuryScore += sourceBias4309.scoreDelta
        if (sourceBias4309.scoreDelta != 0 || sourceBias4309.confidenceDelta != 0 || sourceBias4309.sizeMultiplier != 1.0) {
            scoreReasons.add("src_${sourceBias4309.family}_${sourceBias4309.scoreDelta}")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TREASURY_SOURCE_ROUTER_4309/${sourceBias4309.family}") } catch (_: Throwable) {}
        }

        val rawTreasuryConfidence = (
            (if (liquidityUsd > 10_000) 25 else if (liquidityUsd > 5_000) 15 else 5) +
                (if (buyPressurePct > 55) 25 else if (buyPressurePct > 45) 15 else 5) +
                (if (momentum > 2) 25 else if (momentum > -2) 15 else 5) +
                (if (topHolderPct < 20) 25 else if (topHolderPct < 30) 15 else 5)
            ).coerceIn(0, 100)

        // ── V5.9.836 — V3 cosign on Treasury confidence ──
        // v3Score and v3Confidence were both function parameters that have
        // been silently dropped since CashGenerationAI shipped. The Treasury
        // path is the bot's auto-reinvestment-from-profits flow — it does
        // not route through FinalDecisionGate. Without a V3 cosign, the
        // Treasury can independently decide to buy a token V3 already
        // rejected, missing the bot's primary scoring signal.
        //
        // Wire: small additive cosign on rawTreasuryConfidence based on
        // V3's own verdict. Bounded ±10 points so this can never veto
        // a treasury entry and never override the V5.9.801/805 hard
        // floors (treasuryScore >= minTreasuryScore + buyPressure < 65
        // anti-FOMO clamp etc.).
        //
        // v3Score is 0-100 scale, v3Confidence is 0-100. Combined verdict:
        //   strong V3 buy (score >= 55 AND conf >= 60)  → +8
        //   mild V3 buy   (score >= 45 AND conf >= 45)  → +4
        //   neutral       (otherwise, including conf=0) → 0
        //   mild V3 fade  (score <  35 AND conf >= 45)  → -4
        //   strong V3 fade(score <  25 AND conf >= 60)  → -8
        val v3Cosign = when {
            v3Confidence < 30                          -> 0  // V3 itself doesn't trust its read
            v3Score >= 55 && v3Confidence >= 60        -> 8
            v3Score >= 45 && v3Confidence >= 45        -> 4
            v3Score <  25 && v3Confidence >= 60        -> -8
            v3Score <  35 && v3Confidence >= 45        -> -4
            else                                       -> 0
        }
        val treasuryConfidence = (rawTreasuryConfidence + v3Cosign).coerceIn(0, 100)

        if (v3Cosign != 0) {
            scoreReasons.add("v3cosign${if (v3Cosign > 0) "+" else ""}$v3Cosign")
        }

        // V5.0.4308 — report-only cashflow funnel: see whether Treasury is
        // actually getting evaluated/accepted or starving behind its own ponds.
        try {
            TreasuryCashflowMissionReport.recordEvaluation(
                symbol = symbol,
                mode = mode.name,
                isPaper = isPaperMode,
                liquidityUsd = liquidityUsd,
                score = treasuryScore,
                confidence = treasuryConfidence,
            )
        } catch (_: Throwable) {}

        val learningProgress = FluidLearningAI.getLearningProgress()

        val minTreasuryScore = FluidLearningAI.getTreasuryScoreThreshold()
        val minTreasuryConf = FluidLearningAI.getTreasuryConfidenceThreshold()
        val minLiquidity = FluidLearningAI.getTreasuryMinLiquidity()
        val maxTopHolder = FluidLearningAI.getTreasuryMaxTopHolder()
        val minBuyPressure = FluidLearningAI.getTreasuryMinBuyPressure()

        ErrorLogger.debug(
            TAG,
            "💰 TREASURY SCORE: $symbol | " +
                "score=$treasuryScore (need≥$minTreasuryScore) | " +
                "conf=$treasuryConfidence% (need≥$minTreasuryConf%) | " +
                scoreReasons.joinToString(","),
        )

        val rejectionReasons = mutableListOf<String>()

        if (treasuryScore < minTreasuryScore) {
            rejectionReasons.add("score=$treasuryScore<$minTreasuryScore")
        }

        // V5.9.801 — operator audit Fix A+B: hoist WR Recovery Quality Floor
        // into the CashGen entry path so the Smart Entry Gate cannot be
        // bypassed when treasury auto-buys fire without re-routing through
        // FinalDecisionGate.
        //
        // V5.9.805 — operator audit Fix (α): the V5.9.801 wrFloor was on
        // the V3 score scale (45 in AGGRESSIVE, 30 in MODERATE) which is
        // WRONG for Treasury. Treasury scoring runs 0-100 with heavy
        // weight on buyPressure+30 / momentum+20 — i.e., the HIGHEST
        // Treasury scores are exactly the FOMO traps (late entries on
        // overheated tokens that instant-SL within 30ms of buy — see
        // operator forensic build-5.0.2745: heldMs=24, heldMs=18,
        // heldMs=28 on STRICT_SL_-10 exits).
        //
        // Resolution: switch to a Treasury-scale ADDITIVE floor anchored
        // off `minTreasuryScore` (the proven base threshold). AGGRESSIVE
        // requires +20 over base (e.g., bootstrap 11→31, mature 25→45);
        // MODERATE requires +10 (bootstrap 21, mature 35). Additionally
        // require buyPressure < 65 in AGGRESSIVE to PREVENT entry on
        // overheated tokens (anti-FOMO clamp — the buy+30 scoring band
        // makes >65% buy pressure look attractive, but live data shows
        // those are sell-side imbalance about to flip).
        val wrBand = try {
            com.lifecyclebot.engine.WrRecoveryPartial.stateNow().band.name
        } catch (_: Throwable) { "OFF" }
        val wrFloorBoost = when (wrBand) {
            "AGGRESSIVE" -> 20
            "MODERATE"   -> 10
            else         -> 0
        }
        if (wrFloorBoost > 0) {
            val effectiveFloor = minTreasuryScore + wrFloorBoost
            if (treasuryScore < effectiveFloor) {
                rejectionReasons.add("wr_recovery_score_floor=$treasuryScore<$effectiveFloor (base=$minTreasuryScore+$wrFloorBoost band=$wrBand)")
            }
            // Anti-FOMO clamp: in AGGRESSIVE band reject entries where the
            // Treasury "high score" is being driven by an overheated buy
            // pressure imbalance — these are the heldMs<30 traps.
            if (wrBand == "AGGRESSIVE" && buyPressurePct > 65.0) {
                rejectionReasons.add("wr_recovery_anti_fomo=buyPressure=${buyPressurePct.toInt()}%>65%")
            }
        }
        if (treasuryConfidence < minTreasuryConf) {
            rejectionReasons.add("conf=$treasuryConfidence<$minTreasuryConf")
        }
        if (liquidityUsd < minLiquidity) {
            rejectionReasons.add("liq=$${liquidityUsd.toInt()}<$${minLiquidity.toInt()}")
        }
        if (topHolderPct > maxTopHolder) {
            rejectionReasons.add("holder=${topHolderPct.toInt()}%>${maxTopHolder.toInt()}%")
        }
        if (buyPressurePct < minBuyPressure) {
            rejectionReasons.add("buy=${buyPressurePct.toInt()}%<${minBuyPressure.toInt()}%")
        }
        if (momentum < -5) {
            rejectionReasons.add("momentum=${"%.1f".format(momentum)}<-5")
        }
        // V5.0.7552 — local CashGen map is projection state, not admission truth.
        if (activePositions.containsKey(mint)) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CASHGEN_LOCAL_OCCUPANCY_OBSERVED_7552")
        } catch (_: Throwable) {}

        val lastExitTime = recentExits[mint] ?: 0L
        val timeSinceExit = System.currentTimeMillis() - lastExitTime
        if (lastExitTime > 0 && timeSinceExit < REENTRY_COOLDOWN_MS) {
            val remaining = (REENTRY_COOLDOWN_MS - timeSinceExit) / 1000
            rejectionReasons.add("reentry_cooldown (${remaining}s)")
        }

        // V5.0.7552 — per-lane local count is telemetry only; shared canonical
        // capital/slot authorities decide whether another position may open.
        if (activePositions.size >= MAX_CONCURRENT_POSITIONS) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CASHGEN_LOCAL_CAP_OBSERVED_7552")
        } catch (_: Throwable) {}

        // V5.9.1217 — widen Treasury bleed guard from S0-10 to any proven
        // TREASURY death bucket, but keep it lane-local and evidence-aware.
        // Runtime 5.0.3184 showed TREASURY|S61+ at 47L/1W mean -29.25% while
        // projected execs/day overshot to 2360. This is not scanner pruning and
        // does not disable other lanes; it only stops Treasury from repeatedly
        // buying score bands its own journal says are toxic, unless exceptional
        // live evidence is present.
        val treasuryDanger = com.lifecyclebot.engine.LosingPatternMemory.stats(ownerLane, treasuryScore)
        if (treasuryDanger.isDangerous && treasuryDanger.meanPnl < 0.0) {
            val dangerBand = com.lifecyclebot.engine.LosingPatternMemory.scoreBand(treasuryScore)
            val exceptionalEvidence = liquidityUsd >= 5_000.0 &&
                buyPressurePct in 45.0..62.0 &&
                momentum >= 2.0 &&
                v3Score >= 55 &&
                v3Confidence >= 60
            if (!exceptionalEvidence) {
                rejectionReasons.add("treasury_danger_bucket_guard=$dangerBand losses_${treasuryDanger.losses}_wins_${treasuryDanger.wins}_mean_${"%+.1f".format(treasuryDanger.meanPnl)}%")
            } else {
                scoreReasons.add("danger_bucket_exception_$dangerBand")
            }
        }

        // V5.0.4316 — ScoreExpectancy is learned strategy memory, not hard
        // safety. It may heavily shrink Treasury/CashGen, but must not zero-size
        // a candidate before sizing attribution and FDG/executor flow.
        var treasuryExpectancySoftSize4316 = 1.0
        if (com.lifecyclebot.engine.ScoreExpectancyTracker.shouldReject(ownerLane, treasuryScore)) {
            val mean = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketMean(ownerLane, treasuryScore)
            val n = com.lifecyclebot.engine.ScoreExpectancyTracker.bucketSamples(ownerLane, treasuryScore)
            treasuryExpectancySoftSize4316 = 0.25
            scoreReasons.add("expectancyProbe4316")
            ErrorLogger.info(TAG, "💰 TREASURY_EXPECTANCY_RECOVERY_PROBE_4316: $symbol | score=$treasuryScore bucket μ=${"%+.1f".format(mean ?: 0.0)}% n=$n — size×0.25, no hard reject")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TREASURY_EXPECTANCY_RECOVERY_PROBE_4316") } catch (_: Throwable) {}
        }

        if (rejectionReasons.isNotEmpty()) {
            ErrorLogger.info(TAG, "💰 TREASURY SKIP: $symbol | ${rejectionReasons.joinToString(", ")}")
            try { TreasuryCashflowMissionReport.recordRejected(rejectionReasons.joinToString(","), mode.name, isPaperMode) } catch (_: Throwable) {}
            return TreasurySignal(
                shouldEnter = false,
                positionSizeSol = 0.0,
                takeProfitPct = 0.0,
                stopLossPct = 0.0,
                confidence = treasuryConfidence,
                reason = "REJECTED: ${rejectionReasons.joinToString(", ")}",
                mode = mode,
                isPaperMode = isPaperMode,
            )
        }

        // ═══════════════════════════════════════════════════════════════════
        // V5.6.6: AGGRESSIVE DYNAMIC POSITION SIZING
        // 
        // Treasury is the MONEY PRINTER - it needs to scale with success!
        // 
        // Scaling factors:
        //   1. Wallet balance (8% of wallet per trade)
        //   2. Treasury internal balance (compounding profits)
        //   3. Win streak (15% bonus per consecutive win, up to 5)
        //   4. Confidence (high confidence = bigger size)
        //   5. Mode (aggressive = 1.5x, defensive = 0.5x)
        // 
        // Examples with 10 SOL wallet:
        //   Base: 10 × 8% = 0.80 SOL
        //   + Win streak 3: × 1.45 = 1.16 SOL
        //   + High confidence: × 1.25 = 1.45 SOL
        //   + Aggressive mode: × 1.5 = 2.0 SOL (capped)
        // ═══════════════════════════════════════════════════════════════════
        
        val dailyPnl = dailyPnlSolBps.get() / 100.0
        val treasuryBalance = getTreasuryBalance(isPaperMode)

        // In LIVE mode the actual wallet IS the truth — treasury is a virtual accounting
        // ledger that can show thousands of SOL while the wallet holds pennies.
        // Using maxOf(wallet, treasury) in live mode caused 20 SOL position sizes on
        // a 0.07 SOL wallet (treasury=2169 SOL → effectiveBalance=2169 → size=20 SOL capped).
        // In paper mode compounding from the virtual treasury is fine and intentional.
        if (!isPaperMode) lastKnownWalletBalance = com.lifecyclebot.engine.BotService.status.walletSol.coerceAtLeast(0.0)
        val effectiveBalance = if (isPaperMode) {
            maxOf(lastKnownWalletBalance, treasuryBalance)
        } else {
            lastKnownWalletBalance  // Live mode: real wallet only — never phantom treasury
        }
        val walletBasedSize = effectiveBalance * WALLET_SCALE_FACTOR
        var positionSol = maxOf(BASE_POSITION_SOL, walletBasedSize)
        
        ErrorLogger.debug(TAG, "💰 SIZE CALC: wallet=${lastKnownWalletBalance.fmt(2)}◎ treasury=${treasuryBalance.fmt(2)}◎ → base=${positionSol.fmt(3)}◎")

        // V5.6.6: WIN STREAK BONUS - hot hand gets bigger size
        val currentStreak = winStreak.get().coerceIn(0, 5)
        if (currentStreak > 0) {
            val streakBonus = 1.0 + (currentStreak * WIN_STREAK_SCALE)
            positionSol *= streakBonus
            ErrorLogger.debug(TAG, "💰 WIN STREAK: $currentStreak → ${((streakBonus - 1) * 100).toInt()}% bonus")
        }

        if (COMPOUNDING_ENABLED) {
            // V5.9 FIX: Compound TODAY'S PROFITS only — not total treasury balance.
            // Old code added treasuryBalance * 0.5 * conf per trade: with 6 SOL treasury
            // this inflated every trade by 2+ SOL (38% of wallet). Runaway sizing.
            // Now only incremental profits of the day feed back into sizing.
            if (dailyPnl > 0) {
                val dailyCompound = dailyPnl * COMPOUNDING_RATIO * (treasuryConfidence / 100.0)
                positionSol += dailyCompound
                ErrorLogger.debug(TAG, "💰 DAILY COMPOUND: +${dailyCompound.fmt(3)}SOL from today's profits")
            }
        }

        // V5.9.1327 — TREASURY ANTI-PREDICTIVE SIZE FIX (operator: "treasury consistently").
        // OLD: score>=50 & conf>=75 → scale UP. But the live data proves TREASURY's high
        // score-bands are its WORST (TREASURY[50-59]=-94%, TREASURY|S61+ 19L/6W mean -14%):
        // the V3 scorer is ANTI-PREDICTIVE for this lane (high buy-pressure on a memecoin =
        // pump TOP, not a stable scalp). So scaling up on high score bet BIGGER on the losers.
        // TREASURY's real edge is CONSISTENT small base-hits on LIQUID setups, not big bets on
        // high scores. New rule: only amplify a high-score band if its OWN realized expectancy
        // is net-POSITIVE (calibration-verified); on a proven net-negative band, do NOT scale up
        // (the existing calibrationSizeMult below already shrinks it further). Doctrine: soft-
        // shape, never veto — the band still trades at base size and keeps learning.
        if (treasuryConfidence >= 75 && treasuryScore >= 50) {
            val bandMean = try { com.lifecyclebot.engine.ScoreExpectancyTracker.bucketMean(ownerLane, treasuryScore) ?: 0.0 } catch (_: Throwable) { 0.0 }
            val bandN = try { com.lifecyclebot.engine.ScoreExpectancyTracker.bucketSamples(ownerLane, treasuryScore) } catch (_: Throwable) { 0 }
            // amplify only when the band is unproven (bootstrap) OR proven net-positive
            if (bandN < 12 || bandMean > 0.0) {
                positionSol *= POSITION_SCALE_FACTOR
            } else {
                ErrorLogger.info(TAG, "💰 TREASURY NO_SCALE band=S$treasuryScore mean=${bandMean.fmt(1)}% n=$bandN (anti-predictive high band — base size only)")
            }
        }

        // V5.6.6: More aggressive mode multipliers
        positionSol *= when (mode) {
            TreasuryMode.DEFENSIVE -> 0.5   // Still trades, just smaller
            TreasuryMode.CRUISE -> 0.8      // Normal operation
            TreasuryMode.AGGRESSIVE -> 1.5  // V5.6.6: Raised from 1.15 - GO BIG
            TreasuryMode.HUNT -> 1.2        // V5.6.6: Raised from 1.0 - hunting = aggressive
            TreasuryMode.PAUSED -> 0.35  // V5.0.4224: recovery probe, not lane amputation
        }
        positionSol *= sourceBias4309.sizeMultiplier.coerceIn(0.80, 1.12)
        positionSol *= treasuryExpectancySoftSize4316
        if (sourceBias4309.sizeMultiplier != 1.0) {
            ErrorLogger.debug(TAG, "💰 TREASURY_SOURCE_ROUTER_4309 ${sourceBias4309.family} size×${sourceBias4309.sizeMultiplier.fmt(2)}")
        }

        // V5.6.6: Dynamic cap scales with WALLET (not just treasury)
        // Bigger wallet = can afford bigger positions
        val walletScaleFactor = (1 + effectiveBalance * 0.05).coerceIn(1.0, 10.0)
        val maxWithCompounding = MAX_POSITION_SOL * walletScaleFactor
        positionSol = positionSol.coerceIn(MIN_POSITION_SOL, maxWithCompounding)

        // V5.9.990 — BehaviorAI wire-in (Doctrine #86 bounded soft-shape, fail-open).
        // CashGen was the third meme lane silently skipping BehaviorAI's sizing
        // + min-quality-grade signals while every other V3 lane consumed them.
        // Treasury score scale 0-100 mapped to grade:
        //   75+ = A, 60+ = B, 45+ = C, else D (Treasury bar is wider because
        //   Treasury already runs its own min-score+mode-based gating earlier).
        var treasuryBehaviorSizeMult = 1.0
        var treasuryBehaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            treasuryBehaviorSizeMult = rawSize.coerceIn(0.5, 1.5)
            val inferredGrade = when {
                treasuryScore >= 75 -> "A"
                treasuryScore >= 60 -> "B"
                treasuryScore >= 45 -> "C"
                else -> "D"
            }
            val minGrade = com.lifecyclebot.v3.scoring.BehaviorAI.getMinQualityGrade()
            val order = mapOf("A" to 5, "B" to 4, "C" to 3, "D" to 2, "F" to 1)
            val candRank = order[inferredGrade] ?: 3
            val minRank  = order[minGrade.uppercase()] ?: 3
            if (candRank < minRank) treasuryBehaviorGradeMult = 0.7
        } catch (_: Throwable) { /* fail-open */ }
        positionSol *= (treasuryBehaviorSizeMult * treasuryBehaviorGradeMult)
        // V5.0.4327 — cache-only UltimateEdgeEngine readback for Treasury.
        // Do not enqueue/refresh here; open/close events warm cards asynchronously.
        try {
            val edgeCard4327 = com.lifecyclebot.engine.UltimateEdgeEngine.cached(mint, ownerLane)
            if (edgeCard4327 != null) {
                // V5.0.7112 — the clamp AND the `> 0` guard each discarded the
                // graph's negative verdict. The score itself still floors at 0.
                val edgeBias4327 = edgeCard4327.scoreBias.coerceIn(-5, 5)
                if (edgeBias4327 != 0) {
                    treasuryScore = (treasuryScore + edgeBias4327).coerceAtLeast(0)
                    scoreReasons.add(if (edgeBias4327 > 0) "uee+$edgeBias4327" else "uee$edgeBias4327")
                }
                val edgeSize4327 = edgeCard4327.sizeMult.coerceIn(0.90, 1.08)
                positionSol *= edgeSize4327
                if (edgeSize4327 != 1.0) {
                    ErrorLogger.debug(TAG, "💰🧠 ULTIMATE_EDGE_TREASURY_CACHE_SHAPE_4327: $symbol score+$edgeBias4327 size×${edgeSize4327.fmt(3)} ${edgeCard4327.semanticReason.take(90)}")
                }
            }
        } catch (_: Throwable) { /* fail-open cache read */ }
        // V5.0.4334 — Treasury consumes cached arb opportunity deck.
        // No model run here; ArbScannerAI.cachedOpportunity is populated upstream.
        try {
            val arb4334 = com.lifecyclebot.v3.arb.ArbScannerAI.cachedOpportunity(mint)
            if (arb4334 != null) {
                val scoreBoost4334 = (arb4334.score / 20).coerceIn(1, 5)
                treasuryScore = (treasuryScore + scoreBoost4334).coerceAtLeast(0)
                val arbSize4334 = when (arb4334.band) {
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_STANDARD -> 1.08
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_MICRO -> 1.04
                    com.lifecyclebot.v3.arb.ArbDecisionBand.ARB_FAST_EXIT_ONLY -> 1.03
                    else -> 1.0
                }
                positionSol *= arbSize4334
                scoreReasons.add("arb${arb4334.arbType}+$scoreBoost4334")
                ErrorLogger.debug(TAG, "💰⚖️ TREASURY_ARB_DECK_CACHE_SHAPE_4334: $symbol ${arb4334.arbType}/${arb4334.band} score+$scoreBoost4334 size×${arbSize4334.fmt(2)} exp=${arb4334.expectedMovePct.fmt(1)}%")
            }
        } catch (_: Throwable) { /* fail-open cache read */ }
        // V5.0.4338 — consume TreasuryOpportunityEngine as advisory sizing.
        // This does NOT recordDeployment or open a second book; CashGenerationAI
        // remains the execution owner. TreasuryOpportunityEngine contributes a
        // bounded size target if it sees a compounding deployment setup.
        try {
            val opp4338 = com.lifecyclebot.engine.TreasuryOpportunityEngine.assessOpportunity(
                mint = mint,
                symbol = symbol,
                entryScore = treasuryScore.toDouble(),
                confidence = treasuryConfidence.toDouble(),
                mode = mode.name,
                liquidityUsd = liquidityUsd,
                mcapUsd = (liquidityUsd * 12.0).coerceAtLeast(liquidityUsd), // V5.0.4340 evaluator has no direct mcap; risk proxy only
            )
            if (opp4338 != null) {
                val advisoryTarget4338 = opp4338.recommendedSizeSol.coerceIn(MIN_POSITION_SOL, maxWithCompounding)
                positionSol = ((positionSol * 0.70) + (advisoryTarget4338 * 0.30)).coerceIn(MIN_POSITION_SOL, maxWithCompounding)
                scoreReasons.add("treasuryOpp")
                ErrorLogger.debug(TAG, "💰💎 TREASURY_OPPORTUNITY_ADVISORY_SHAPE_4338: $symbol mode=${opp4338.mode} conf=${opp4338.confidence.fmt(0)} exp=${opp4338.expectedReturnPct.fmt(1)} sizeTarget=${advisoryTarget4338.fmt(4)} final=${positionSol.fmt(4)}")
            }
        } catch (_: Throwable) { /* fail-open advisory only */ }
        positionSol = positionSol.coerceIn(MIN_POSITION_SOL, maxWithCompounding)

        val globalMultiplier = AutoCompoundEngine.getSizeMultiplier()
        if (globalMultiplier > 1.0) {
            positionSol *= globalMultiplier
            positionSol = positionSol.coerceAtMost(maxWithCompounding * 1.5)
            ErrorLogger.debug(
                TAG,
                "💰 GLOBAL COMPOUND BOOST: ${globalMultiplier.fmt(2)}x → pos=${positionSol.fmt(3)}SOL",
            )
        }

        // V5.9.101 CRITICAL LIVE MONEY-LEAK FIX:
        // Previously Treasury could request a 0.15-0.18 SOL entry while the
        // live wallet held only 0.01 SOL. The live-buy path then silently
        // clamped size to (wallet - rent reserve) ≈ 0.007 SOL, submitted
        // the swap anyway, ate the tx fees + slippage, and the Treasury
        // virtual-accounting ledger drifted out of sync with the real
        // wallet. Rinse/repeat drained a user from 1.0 SOL -> 0.01 SOL
        // while showing no visible positions in the UI.
        // In LIVE mode, cap the requested size at (actual wallet minus a
        // safety reserve for rent + fees). If the cap would drop the size
        // below MIN_POSITION_SOL, return 0.0 so the caller skips the trade
        // entirely instead of firing an under-sized swap that burns fees.
        if (!isPaperMode) {
            val liveSafetyReserveSol = 0.01   // rent-exempt + tx fees + fee-wallet split
            val walletCeiling = (lastKnownWalletBalance - liveSafetyReserveSol).coerceAtLeast(0.0)
            if (positionSol > walletCeiling) {
                if (walletCeiling < MIN_POSITION_SOL) {
                    ErrorLogger.warn(
                        TAG,
                        "💰 LIVE SIZE SKIP: requested=${positionSol.fmt(3)}◎ but wallet=${lastKnownWalletBalance.fmt(4)}◎ leaves only ${walletCeiling.fmt(4)}◎ after reserve — below MIN_POSITION_SOL=${MIN_POSITION_SOL}; skip trade"
                    )
                    return TreasurySignal(
                        shouldEnter     = false,
                        positionSizeSol = 0.0,
                        takeProfitPct   = 0.0,
                        stopLossPct     = 0.0,
                        confidence      = treasuryConfidence,
                        reason          = "REJECTED: LIVE_WALLET_TOO_SMALL (${lastKnownWalletBalance.fmt(4)}◎)",
                        mode            = mode,
                        isPaperMode     = isPaperMode,
                    )
                }
                ErrorLogger.info(
                    TAG,
                    "💰 LIVE SIZE CAP: ${positionSol.fmt(3)}◎ -> ${walletCeiling.fmt(4)}◎ (wallet=${lastKnownWalletBalance.fmt(4)}◎ minus ${liveSafetyReserveSol}◎ reserve)"
                )
                positionSol = walletCeiling
            }
        }

        ErrorLogger.info(TAG, "💰 FINAL SIZE: ${positionSol.fmt(3)}◎ | wallet=${effectiveBalance.fmt(2)}◎ streak=$currentStreak mode=$mode")

        val baseTakeProfitPct = when (mode) {
            TreasuryMode.DEFENSIVE -> TAKE_PROFIT_MIN_PCT
            TreasuryMode.CRUISE -> TAKE_PROFIT_PCT
            TreasuryMode.AGGRESSIVE -> TAKE_PROFIT_MAX_PCT
            TreasuryMode.HUNT -> TAKE_PROFIT_PCT
            TreasuryMode.PAUSED -> TAKE_PROFIT_PCT
        }
        val baseStopLossPct = kotlin.math.abs(STOP_LOSS_PCT)

        // V5.9.1380 — closed-loop lane exit tuner overlay on TREASURY exits.
        val takeProfitPct = FluidLearningAI.getFluidTakeProfit(baseTakeProfitPct) *
            com.lifecyclebot.engine.learning.LaneExitTuner.getTpMult(ownerLane)
        val stopLossPct = maxOf(
            -FluidLearningAI.getFluidStopLoss(baseStopLossPct) *
                com.lifecyclebot.engine.learning.LaneExitTuner.getSlMult(ownerLane),
            -15.0  // hard floor sacred
        )

        // V5.9.1257 — calibration-aware shrink: trim entry size when THIS score
        // band has proven net-negative (scorer-inversion). Soft-shape, never veto.
        // (positionSol is already a `var`, declared above — just mutate it.)
        try {
            val calMult = com.lifecyclebot.engine.ScoreExpectancyTracker.calibrationSizeMult(ownerLane, treasuryScore)
            if (calMult < 1.0) {
                positionSol *= calMult
                ErrorLogger.info(TAG, "💰 CASHGEN CALIBRATION_SHRINK $symbol | band=S$treasuryScore size×$calMult (net-negative band)")
            }
        } catch (_: Throwable) { /* fail-open */ }

        ErrorLogger.info(
            TAG,
            // V5.9.90: renamed from "TREASURY ENTRY" — this log fires when
            // CashGen APPROVES the signal; actual entry is still gated by
            // BotService cooldown / duplicates / safety checks downstream.
            "💰 TREASURY SIGNAL: $symbol | " +
                "score=$treasuryScore conf=${treasuryConfidence}% | " +
                "size=${positionSol.fmt(3)} SOL (dailyPnl=${dailyPnl.fmt(2)}◎) | " +
                "TP=${takeProfitPct.fmt(1)}% SL=${stopLossPct.fmt(1)}% | mode=$mode | ${if (isPaperMode) "PAPER" else "LIVE"}",
        )

        try { TreasuryCashflowMissionReport.recordAccepted(scoreReasons.joinToString(","), mode.name, isPaperMode, positionSol) } catch (_: Throwable) {}

        return TreasurySignal(
            shouldEnter = true,
            positionSizeSol = positionSol,
            takeProfitPct = takeProfitPct,
            stopLossPct = stopLossPct,
            confidence = treasuryConfidence,
            reason = "TREASURY_ENTRY: score=$treasuryScore (${scoreReasons.joinToString(",")})",
            mode = mode,
            isPaperMode = isPaperMode,
            entryScore = treasuryScore,
        )
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION MANAGEMENT
    // ═══════════════════════════════════════════════════════════════════════════

    fun openPosition(
        mint: String,
        symbol: String,
        entryPrice: Double,
        positionSol: Double,
        takeProfitPct: Double,
        stopLossPct: Double,
        entryScore: Int = 0,  // V5.9.436 — for outcome attribution
        isPaper: Boolean = isPaperMode,
        ownerLane: String = "TREASURY",
    ) {
        val targetPrice = entryPrice * (1 + takeProfitPct / 100)
        val stopPrice = entryPrice * (1 + stopLossPct / 100)

        ErrorLogger.info(
            TAG,
            "💰 TREASURY TP CALC: $symbol | " +
                "entry=$entryPrice | tpPct=$takeProfitPct% | " +
                "targetPrice=$targetPrice | (entry × ${1 + takeProfitPct / 100} = $targetPrice)",
        )

        val position = TreasuryPosition(
            mint = mint,
            symbol = symbol,
            entryPrice = entryPrice,
            entrySol = positionSol,
            entryTime = System.currentTimeMillis(),
            targetPrice = targetPrice,
            stopPrice = stopPrice,
            highWaterMark = entryPrice,
            trailingStop = stopPrice,
            isPaper = isPaper,
            entryScore = entryScore,
            ownerLane = ownerLane,
        )

        val entryPositions7858 = if (isPaper) paperPositions else livePositions
        synchronized(entryPositions7858) {
            entryPositions7858[mint] = position
            try { TreasuryCashflowMissionReport.recordOpened(mint, symbol, isPaper, positionSol, entryScore) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.TreasuryOpportunityEngine.recordDeployment(mint, symbol, positionSol, entryPrice, ownerLane) } catch (_: Throwable) {}  // V5.0.4339 ledger-only; CashGen executed the buy
            try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(mint, symbol, ownerLane, "${ownerLane}_OPEN", entryScore.coerceIn(0, 100), "open_size_${positionSol.fmt(4)}") } catch (_: Throwable) {}
            ErrorLogger.info(
                TAG,
                "💰 TREASURY MAP: Added $symbol | activePositions.size=${activePositions.size} | " +
                    "mints=${activePositions.keys.map { it.take(8) }}",
            )
        }

        dailyTradeCount.incrementAndGet()

        ErrorLogger.info(
            TAG,
            "💰 TREASURY OPENED: $symbol | " +
                "entry=$entryPrice | TP=$targetPrice (+$takeProfitPct%) | SL=$stopPrice ($stopLossPct%) | " +
                "size=$positionSol SOL | ${if (isPaperMode) "PAPER" else "LIVE"}",
        )
    }

    fun hasPosition(mint: String): Boolean {
        // V5.9.456 — check BOTH maps so callers don't double-open an
        // already-held orphan across a mode toggle.
        return synchronized(paperPositions) { paperPositions.containsKey(mint) } ||
            synchronized(livePositions) { livePositions.containsKey(mint) }
    }

    /** Build the auxiliary tracker from the persisted position without recording another entry. */
    fun recoveredPosition(mint: String, symbol: String, p: com.lifecyclebot.data.Position, ownerLane: String,
                          lastPrice: Double, legacyTakeProfit: Double, legacyStop: Double): TreasuryPosition {
        val entry = p.treasuryEntryPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: p.entryPrice.takeIf { it.isFinite() && it > 0.0 } ?: lastPrice
        val tp = p.treasuryTakeProfit.takeIf { it.isFinite() && it > 0.0 } ?: legacyTakeProfit
        val sl = p.treasuryStopLoss.takeIf { it.isFinite() && it < 0.0 } ?: legacyStop
        val stop = entry * (1.0 + sl / 100.0)
        val peak = p.highestPrice.takeIf { it.isFinite() && it > entry } ?: entry
        val trail = if (peak > entry) peak * (1 - TRAILING_STOP_PCT / 100) else stop
        return TreasuryPosition(mint, symbol, entry, p.costSol, p.entryTime, entry * (1.0 + tp / 100.0),
            stop, peak, trail, p.isPaperPosition,
            lastPrice.takeIf { it > 0.0 } ?: entry, p.entryScore.toInt(), ownerLane)
    }

    fun restorePosition(position: TreasuryPosition, isPaper: Boolean) {
        val target = if (isPaper) paperPositions else livePositions
        synchronized(target) { target[position.mint] = position }
        ErrorLogger.warn(TAG, "💰 TREASURY RESTORED: ${position.symbol} | entry=${position.entryPrice.fmt(8)} | ${if (isPaper) "PAPER" else "LIVE"}")
    }

    fun getActivePosition(mint: String, isPaper: Boolean = isPaperMode): TreasuryPosition? {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) { positions[mint] }
    }

    /**
     * V5.9.268 — public snapshot of all live treasury scalps.
     * Used by the SentientPersonality LLM context-builder so 'Morgan
     * Freeman' actually sees treasury positions in the live ledger.
     */
    fun getActivePositionsSnapshot(): List<TreasuryPosition> {
        return synchronized(activePositions) { activePositions.values.toList() }
    }

    /**
     * V5.9.268 — paper- and live-aware snapshot. Returns the positions
     * for whichever wallet matches `isPaper`.
     */
    fun getActivePositionsForMode(isPaper: Boolean): List<TreasuryPosition> {
        val source = if (isPaper) paperPositions else livePositions
        return synchronized(source) { source.values.toList() }
    }

    fun updatePrice(mint: String, price: Double) {
        if (price > 0) {
            currentPrices[mint] = price
            lastPriceUpdate[mint] = System.currentTimeMillis()
            // V5.9.270: stamp onto position object so getActivePositions() returns live PnL.
            // V5.9.456 — stamp on BOTH maps so a mode-mismatched position still
            // shows fresh pnl in the UI and checkExit's internal use.
            synchronized(paperPositions) { paperPositions[mint]?.currentPrice = price }
            synchronized(livePositions) { livePositions[mint]?.currentPrice = price }
        }
    }

    fun getTrackedPrice(mint: String): Double? {
        return currentPrices[mint]
    }

    /**
     * V5.9.415 — return the wall-clock ms of the last successful
     * updatePrice() call for this mint, or null if we have no record.
     * Used by the UI to label rows as 'stale' when no tick has arrived
     * recently, even if the last tracked price happens to equal entry.
     */
    fun getLastPriceUpdateMs(mint: String): Long? = lastPriceUpdate[mint]

    fun clearAllPositions() {
        val paperCount = synchronized(paperPositions) { paperPositions.size }
        val liveCount = synchronized(livePositions) { livePositions.size }
        synchronized(paperPositions) { paperPositions.clear() }
        synchronized(livePositions) { livePositions.clear() }
        currentPrices.clear()
        lastPriceUpdate.clear()
        ErrorLogger.info(TAG, "💰 CLEARED ${paperCount + liveCount} Treasury positions on shutdown (paper=$paperCount live=$liveCount)")
    }

    /** V5.9.1565 — metadata-only ghost eviction for BotService forcedOpen reaper. */
    fun evictGhost(mint: String, isPaper: Boolean = isPaperMode): Boolean {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) { positions.remove(mint) != null }
    }

    fun checkAllPositionsForExit(): List<Pair<String, ExitSignal>> {
        val exits = mutableListOf<Pair<String, ExitSignal>>()

        synchronized(activePositions) {
            for ((mint, pos) in activePositions) {
                val currentPrice = currentPrices[mint] ?: continue
                val signal = checkExitInternal(pos, currentPrice)
                if (signal != ExitSignal.HOLD) {
                    exits.add(mint to signal)
                    val cashGenLogPnl6038 = cashGenCanonicalPnl6038(pos.entryPrice, currentPrice, "CashGenerationAI_log_6038/${mint.take(8)}")
                    ErrorLogger.info(
                        TAG,
                        "💰 TREASURY EXIT SIGNAL: ${pos.symbol} | $signal | " +
                            "price=$currentPrice entry=${pos.entryPrice} pnl=${cashGenLogPnl6038.toInt()}%",
                    )
                }
            }
        }

        return exits
    }

    private fun trailingStopHit(pos: TreasuryPosition, currentPrice: Double): Boolean =
        pos.highWaterMark > pos.entryPrice * (1 + TRAIL_ARM_PCT / 100) && currentPrice <= pos.trailingStop

    private fun checkExitInternal(pos: TreasuryPosition, currentPrice: Double): ExitSignal {
        // V5.0.7928 — an unreadable pnl is not a flat position: it held, it does not time out as "0%".
        val pnlPct = com.lifecyclebot.engine.OpenPnlSanity.inspect(pos.entryPrice, currentPrice, context = "CashGenerationAI_exit_6038/${pos.mint.take(8)}", emit = true).takeIf { it.ok }?.pnlPct ?: return ExitSignal.HOLD
        val holdMinutes = (System.currentTimeMillis() - pos.entryTime) / 60_000

        if (currentPrice > pos.highWaterMark) {
            pos.highWaterMark = currentPrice
            pos.trailingStop = currentPrice * (1 - TRAILING_STOP_PCT / 100)
        }

        // Paper/live TP floor: live exits at 2.5% (lock real profit sooner),
        // paper at 3.5% (let paper trades breathe for learning data).
        // These constants were defined but previously unused — now applied.
        val tpFloor = if (pos.isPaper) TAKE_PROFIT_PCT_PAPER else liveTpFloor7928(pos.entrySol, pos.ownerLane)
        if (pnlPct >= tpFloor) {
            val holdSeconds = (System.currentTimeMillis() - pos.entryTime) / 1000
            val modeLabel = if (pos.isPaper) "PAPER" else "LIVE"
            ErrorLogger.info(TAG, "💰 TREASURY TP HIT [$modeLabel]: ${pos.symbol} | +${pnlPct.fmt(1)}% >= $tpFloor% in ${holdSeconds}s | SELLING!")
            return ExitSignal.TAKE_PROFIT
        }

        if (pnlPct >= TAKE_PROFIT_MAX_PCT) {
            return ExitSignal.TAKE_PROFIT
        }

        if (currentPrice <= pos.stopPrice) {
            return ExitSignal.STOP_LOSS
        }

        if (trailingStopHit(pos, currentPrice)) {
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.437 — LIVE HOLD-BUCKET GATE (paper).
        if (com.lifecyclebot.engine.OutcomeGates.earlyExitByHoldBucket(
                layer = pos.ownerLane, holdMinutes = holdMinutes, pnlPct = pnlPct)) {
            return ExitSignal.TIME_EXIT
        }

        // V5.9.204: was pnlPct < 0 — flat 0% positions held FOREVER. Now exit if below TP floor too.
        // V5.9.437 — extend for winners when TIME_EXIT historically bleeds this lane.
        val cgTimeExt = com.lifecyclebot.engine.OutcomeGates.timeExitExtensionMult(
            layer = pos.ownerLane, exitReason = "TIME_EXIT", pnlPct = pnlPct)
        if (holdMinutes >= (MAX_HOLD_MINUTES * cgTimeExt).toLong() && pnlPct < TAKE_PROFIT_PCT_PAPER) {
            return ExitSignal.TIME_EXIT
        }

        return ExitSignal.HOLD
    }

    /**
     * V5.0.7928 — a live take-profit must clear the round trip. A flat +3% on a
     * 0.044 SOL position is ~0% net after the platform fee, two priority fees and
     * slippage; it banked scratches as "take profit".
     */
    // V5.0.8030 — owner: "treasury scalps ... 3% is dumb, that just costs money". A live take-profit is at least
    // 2x the round trip (measured lane cost or the model at this ticket, NetEdge8030): the same bar the entry had
    // to clear, so a scalp that is taken is a net win.
    fun liveTpFloor7928(entrySol: Double, ownerLane: String = "TREASURY"): Double = try {
        maxOf(TAKE_PROFIT_PCT_LIVE, com.lifecyclebot.engine.truth.FieldManual7715.roundTripCostPct7766(entrySol, 0.0, 0.0) + 1.0,
            com.lifecyclebot.engine.truth.NetEdge8030.EDGE_MULT * com.lifecyclebot.engine.truth.NetEdge8030.costPct8030(ownerLane, entrySol, 0.0))
    } catch (_: Throwable) { TAKE_PROFIT_PCT_LIVE }

    /** V5.0.7928 — a TIME_EXIT sweep never sells a position whose pnl is unreadable or green. */
    fun sweepMaySell7928(signal: String, pnlKnown: Boolean, pnlPct: Double): Boolean =
        signal != "TIME_EXIT" || (pnlKnown && pnlPct <= 0.0)

    private fun cashGenCanonicalPnl6038(entryPrice: Double, currentPrice: Double, context: String): Double =
        try { com.lifecyclebot.engine.OpenPnlSanity.inspect(entryPrice, currentPrice, context = context, emit = true).takeIf { it.ok }?.pnlPct ?: 0.0 } catch (_: Throwable) { 0.0 }

    fun checkExit(mint: String, currentPrice: Double, isPaper: Boolean = isPaperMode): ExitSignal {
        val exitPositions7858 = if (isPaper) paperPositions else livePositions
        updatePrice(mint, currentPrice)

        val pos = synchronized(exitPositions7858) { exitPositions7858[mint] } ?: return ExitSignal.HOLD
        val pnlPct = com.lifecyclebot.engine.OpenPnlSanity.inspect(pos.entryPrice, currentPrice, context = "CashGenerationAI_secondary_6038/${pos.mint.take(8)}", emit = true).takeIf { it.ok }?.pnlPct ?: return ExitSignal.HOLD
        val holdMinutes = (System.currentTimeMillis() - pos.entryTime) / 60_000
        val isAboveTarget = currentPrice >= pos.targetPrice

        ErrorLogger.info(
            TAG,
            "💰 TREASURY TP CHECK: ${pos.symbol} | " +
                "price=$currentPrice | entry=${pos.entryPrice} | target=${pos.targetPrice} | " +
                "pnl=${pnlPct.fmt(1)}% | isAboveTarget=$isAboveTarget",
        )

        if (currentPrice > pos.highWaterMark) {
            pos.highWaterMark = currentPrice
            pos.trailingStop = currentPrice * (1 - TRAILING_STOP_PCT / 100)
        }

        val holdTimeMs = System.currentTimeMillis() - pos.entryTime
        val minTreasuryHoldMs = 15_000L
        val isInMinHoldPeriod = holdTimeMs < minTreasuryHoldMs

        val hardFloorStopPct = -10.0
        val catastrophicLossPct = -15.0

        if (pnlPct <= catastrophicLossPct) {
            ErrorLogger.warn(TAG, "💰🛑 TREASURY CATASTROPHIC: ${pos.symbol} | ${pnlPct.toInt()}% - EMERGENCY EXIT!")
            return ExitSignal.STOP_LOSS
        }

        if (pnlPct <= hardFloorStopPct && !isInMinHoldPeriod) {
            ErrorLogger.warn(TAG, "💰🛑 TREASURY HARD FLOOR: ${pos.symbol} | ${pnlPct.toInt()}% - EXIT!")
            return ExitSignal.STOP_LOSS
        }

        if (isInMinHoldPeriod && pnlPct < 0) {
            ErrorLogger.debug(
                TAG,
                "💰⏳ TREASURY MIN_HOLD: ${pos.symbol} | ${pnlPct.toInt()}% | " +
                    "hold=${holdTimeMs / 1000}s/${minTreasuryHoldMs / 1000}s - waiting...",
            )
            return ExitSignal.HOLD
        }

        // Derive the TP% from the stored target price (matches what UI displays).
        // Also check pnlPct directly — mathematically equivalent to isAboveTarget
        // but survives any floating-point or stale-price edge cases.
        val tpPct = if (pos.entryPrice > 0 && pos.targetPrice > pos.entryPrice) {
            (pos.targetPrice - pos.entryPrice) / pos.entryPrice * 100.0
        } else if (pos.isPaper) TAKE_PROFIT_PCT_PAPER.toDouble() else liveTpFloor7928(pos.entrySol, pos.ownerLane)

        // V5.0.7928 — live: the stored target only counts once it clears the round trip.
        if ((pos.isPaper && isAboveTarget) || pnlPct >= (if (pos.isPaper) tpPct else maxOf(tpPct, liveTpFloor7928(pos.entrySol, pos.ownerLane)))) {
            val modeLabel = if (pos.isPaper) "PAPER" else "LIVE"
            ErrorLogger.info(
                TAG,
                "💰 TREASURY TP HIT [$modeLabel]: ${pos.symbol} | +${pnlPct.fmt(1)}% >= ${"%.1f".format(tpPct)}% | " +
                    "price=$currentPrice target=${pos.targetPrice} | SELLING & PROMOTING!",
            )
            return ExitSignal.TAKE_PROFIT
        }

        if (pnlPct >= TAKE_PROFIT_MAX_PCT) {
            ErrorLogger.info(TAG, "💰 TREASURY MAX TP: ${pos.symbol} | +${pnlPct.fmt(1)}% (hit ${TAKE_PROFIT_MAX_PCT}% cap)")
            return ExitSignal.TAKE_PROFIT
        }

        if (currentPrice <= pos.stopPrice) {
            ErrorLogger.info(
                TAG,
                "💰 TREASURY SL HIT: ${pos.symbol} | ${pnlPct.fmt(1)}% | price=$currentPrice <= stop=${pos.stopPrice}",
            )
            return ExitSignal.STOP_LOSS
        }

        if (trailingStopHit(pos, currentPrice)) {
            ErrorLogger.info(TAG, "💰 TREASURY TRAIL HIT: ${pos.symbol} | +${pnlPct.fmt(1)}%")
            return ExitSignal.TRAILING_STOP
        }

        // V5.9.437 — LIVE HOLD-BUCKET GATE (live).
        if (com.lifecyclebot.engine.OutcomeGates.earlyExitByHoldBucket(
                layer = pos.ownerLane, holdMinutes = holdMinutes, pnlPct = pnlPct)) {
            ErrorLogger.info(TAG, "💰🧠 HOLD-BUCKET EARLY EXIT: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min — bucket bleeds")
            return ExitSignal.TIME_EXIT
        }

        // V5.9.204: was pnlPct < 0 — flat 0% positions held FOREVER. Exit if below TP floor.
        // V5.9.437 — extend for winners when TIME_EXIT historically bleeds this lane.
        val cgTimeExtLive = com.lifecyclebot.engine.OutcomeGates.timeExitExtensionMult(
            layer = pos.ownerLane, exitReason = "TIME_EXIT", pnlPct = pnlPct)
        if (holdMinutes >= (MAX_HOLD_MINUTES * cgTimeExtLive).toLong() && pnlPct < TAKE_PROFIT_PCT_LIVE) {
            ErrorLogger.info(TAG, "💰 TREASURY TIME EXIT: ${pos.symbol} | ${pnlPct.fmt(1)}% after ${holdMinutes}min")
            return ExitSignal.TIME_EXIT
        }

        return ExitSignal.HOLD
    }

    enum class ExitSignal {
        HOLD,
        TAKE_PROFIT,
        STOP_LOSS,
        TRAILING_STOP,
        TIME_EXIT,
    }

    /**
     * V5.9.493 — PHANTOM POSITION SWEEP.
     *
     * Operator forensics: bot UI shows VENIS as +90.4% open in Treasury Scalps
     * but the wallet has zero VENIS — already sold off-band (CORE was confirmed
     * sold via PUMP DIRECT FALLBACK earlier; the Treasury position never
     * cleared). Result: stale UI, blocked re-entry, position-count drift.
     *
     * This sweeper takes the set of mints CURRENTLY held on-chain. Any LIVE
     * Treasury position whose mint is NOT in that set is a phantom — the
     * tokens have left the wallet (sold via Jupiter/PumpPortal/manual/external)
     * but the close-out callback never ran. We synthesise a no-PnL close so
     * activePositions stays in sync with reality.
     *
     * Paper positions are skipped — they have no on-chain footprint to compare
     * against.
     *
     * @param walletMints set of mints with positive on-chain balance.
     * @return number of phantom positions cleared.
     */
    fun sweepPhantoms(walletMints: Set<String>): Int {
        val cleared = mutableListOf<String>()
        // Only sweep the LIVE positions map. Paper positions are sandboxed
        // and would always show as phantoms against the on-chain wallet.
        val live = synchronized(livePositions) { livePositions.toMap() }
        live.forEach { (mint, pos) ->
            if (mint !in walletMints) {
                synchronized(livePositions) { livePositions.remove(mint) }
                try {
                    com.lifecyclebot.engine.TradeAuthorizer.releasePosition(mint, book = com.lifecyclebot.engine.TradeAuthorizer.ExecutionBook.TREASURY, isPaperMode = false)
                } catch (_: Exception) {}
                cleared.add("${pos.symbol}(${mint.take(6)}…)")
            }
        }
        if (cleared.isNotEmpty()) {
            ErrorLogger.warn(
                TAG,
                "🧹 TREASURY PHANTOM SWEEP cleared ${cleared.size} position(s) " +
                "no longer in wallet: ${cleared.joinToString(", ")}"
            )
        }
        return cleared.size
    }

    fun closePosition(mint: String, exitPrice: Double, exitReason: ExitSignal, isPaper: Boolean = isPaperMode) {
        // Close only the account identified by the confirmed sell.
        val closePositions7858 = if (isPaper) paperPositions else livePositions
        val pos = synchronized(closePositions7858) { closePositions7858[mint] } ?: return
        if (!com.lifecyclebot.engine.SpecialistCloseProjection7858.mayClose(mint, isPaper, pos.entryTime)) return
        if (!closePositions7858.remove(mint, pos)) return


        try {
            com.lifecyclebot.engine.TradeAuthorizer.releasePosition(
                mint = mint,
                reason = "TREASURY_${exitReason.name}",
                book = com.lifecyclebot.engine.TradeAuthorizer.ExecutionBook.TREASURY,
                isPaperMode = isPaper
            )
            ErrorLogger.debug(TAG, "💰🔓 TREASURY LOCK RELEASED: ${pos.symbol} | reason=$exitReason")
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "💰⚠️ Failed to release Treasury lock for ${pos.symbol}: ${e.message}")
        }

        val settled = com.lifecyclebot.engine.SpecialistCloseProjection7858.settledOutcome(mint, isPaper, pos.entryTime, pos.ownerLane)
        if (settled == null) {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SPECIALIST_CLOSE_UNATTRIBUTED_8672")
            save()
            return
        }
        val pnlPct = settled.returnPct
        val pnlSol = settled.netSol
        try { TreasuryCashflowMissionReport.recordClosed(mint, pos.symbol, pos.isPaper, pnlSol, exitReason.name) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.TreasuryOpportunityEngine.closeDeployment(mint, pos.entrySol + pnlSol, pnlPct) } catch (_: Throwable) {}  // V5.0.4339 ledger-only; CashGen executed the sell
        try { com.lifecyclebot.engine.UltimateEdgeEngine.enqueueRefresh(mint, pos.symbol, pos.ownerLane, "${pos.ownerLane}_CLOSE", pnlPct.toInt().coerceIn(-100, 100), "exit_${exitReason.name}_pnl_${pnlPct.fmt(2)}") } catch (_: Throwable) {}
        val holdMinutesLong = (System.currentTimeMillis() - pos.entryTime) / 60_000L

        // V5.9.434 — journal every V3 sub-trader close so the persistent
        // Trade Journal reflects ALL trades across the universe (was only
        // showing ~300 of 4791 because V3 sub-traders bypassed Executor).
        // V5.9.436 — recorder also feeds outcome-attribution trackers.
                // V5.0.6567 — canonical terminal bridge owns the single SELL journal projection.

        recentExits[mint] = System.currentTimeMillis()
        val oneMinuteAgo = System.currentTimeMillis() - 60_000
        recentExits.entries.removeIf { it.value < oneMinuteAgo }

        val pnlBps = Math.round(pnlSol * 100)  // round, don't truncate toward zero (V5.0.6828)
        dailyPnlSolBps.addAndGet(pnlBps)

        // V5.0.8527: The canonical Executor books the confirmed fill and the
        // treasury split once. This native close only updates lane-local
        // results; a second treasury deposit here double-counted profit and
        // could initiate another live transfer.
        try {
            com.lifecyclebot.engine.SentienceHooks.recordEngineOutcome("MEME", pnlSol, pnlSol > 0.0)
        } catch (_: Exception) {}


        if (pnlSol > 0) {
            dailyWins.incrementAndGet()
            // V5.6.7 FIX: DON'T add to treasury here - Executor.paperSell() handles
            // profit distribution via AutoCompoundEngine (50/50 split to wallet/treasury)
            // Adding here caused DOUBLE-COUNTING: treasury got profit twice!
            // Treasury allocation is now handled in: Executor.kt line ~4137
            // addToTreasury(pnlSol, pos.isPaper) // REMOVED - caused double counting
            
            // V5.6.6: Increment win streak on profitable exit
            winStreak.incrementAndGet()
            ErrorLogger.debug(TAG, "💰🔥 WIN STREAK: ${winStreak.get()} consecutive wins!")
        } else {
            dailyLosses.incrementAndGet()
            // V5.6.6: Reset win streak on loss
            val previousStreak = winStreak.getAndSet(0)
            if (previousStreak > 0) {
                ErrorLogger.debug(TAG, "💰❄️ WIN STREAK BROKEN: was $previousStreak, now 0")
            }
        }

        try {
            val isWin = pnlPct > 0.0  // V5.9.408: restored pre-225 win-threshold
            if (pos.isPaper) {
                FluidLearningAI.recordSubTraderTrade(isWin)
            } else {
                FluidLearningAI.recordSubTraderTrade(isWin)
            }
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "FluidLearning update failed: ${e.message}")
        }

        val dailyPnl = dailyPnlSolBps.get() / 100.0
        val winRate = if (dailyWins.get() + dailyLosses.get() > 0) {
            dailyWins.get().toDouble() / (dailyWins.get() + dailyLosses.get()) * 100
        } else {
            0.0
        }

        val cycleLabel = if (pnlPct > 0) " [CYCLE OK in ${REENTRY_COOLDOWN_MS / 1000}s]" else ""
        val modeLabel = if (pos.isPaper) "PAPER" else "LIVE"

        ErrorLogger.info(
            TAG,
            "💰 TREASURY CLOSED [$modeLabel]: ${pos.symbol} | " +
                "P&L: ${if (pnlSol >= 0) "+" else ""}${pnlSol.fmt(4)} SOL (${pnlPct.fmt(1)}%) | " +
                "reason=$exitReason$cycleLabel | " +
                "Daily: ${dailyPnl.fmt(4)} SOL | " +
                "Win rate: ${winRate.fmt(0)}% | " +
                "Treasury: ${getCurrentTreasuryBalance().fmt(4)} SOL",
        )
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MODE DETERMINATION
    // ═══════════════════════════════════════════════════════════════════════════

    fun getCurrentMode(): TreasuryMode {
        val dailyPnl = dailyPnlSolBps.get() / 100.0

        // V5.0.6828 §TREASURY_MARTINGALE — this is the only place a TreasuryMode is
        // produced (there is no setter), so `dailyPnl < 0 -> AGGRESSIVE` meant the
        // lane's ONLY route into AGGRESSIVE was losing money, while DEFENSIVE — which
        // the sizing comment describes as the counterpart — was returned by no branch
        // at all. Being down on the day therefore applied three amplifications at once:
        //   size  x1.5 (line 914, vs DEFENSIVE 0.5)
        //   score  +10 (line 602, vs DEFENSIVE -5) — lowering the entry bar
        //   TP    TAKE_PROFIT_MAX_PCT (line 1067, vs DEFENSIVE TAKE_PROFIT_MIN_PCT)
        // so a single -0.01 SOL day flipped the lane to bigger, less selective entries
        // held for a far wider target, all the way down to its own loss cap: a
        // textbook martingale.
        //
        // Losses now de-risk. AGGRESSIVE is deliberately left unreachable from daily
        // PnL rather than re-pointed at a winning branch — its 1.5x multiplier has
        // never been validated against a real edge signal, and guessing a new trigger
        // would just move the hazard. Do not wire it back to the losing branch.
        return when {
            dailyPnl <= -DAILY_MAX_LOSS_SOL -> TreasuryMode.PAUSED
            dailyPnl < 0 -> TreasuryMode.DEFENSIVE
            dailyPnl > 0.5 -> TreasuryMode.CRUISE
            else -> TreasuryMode.HUNT
        }
    }

    fun getStats(): TreasuryStats {
        val dailyPnl = dailyPnlSolBps.get() / 100.0
        val learningProgress = FluidLearningAI.getLearningProgress()

        return TreasuryStats(
            dailyPnlSol = dailyPnl,
            dailyMaxLossSol = DAILY_MAX_LOSS_SOL,
            dailyWins = dailyWins.get(),
            dailyLosses = dailyLosses.get(),
            dailyTradeCount = dailyTradeCount.get(),
            winRate = if (dailyWins.get() + dailyLosses.get() > 0) {
                dailyWins.get().toDouble() / (dailyWins.get() + dailyLosses.get()) * 100
            } else {
                0.0
            },
            activePositions = activePositions.size,
            mode = getCurrentMode(),
            treasuryBalanceSol = getCurrentTreasuryBalance(),
            isPaperMode = isPaperMode,
            learningProgressPct = (learningProgress * 100).toInt(),
            currentConfThreshold = getCurrentConfidenceThreshold(),
            currentScoreThreshold = getCurrentScoreThreshold(),
        )
    }

    data class TreasuryStats(
        val dailyPnlSol: Double,
        val dailyMaxLossSol: Double,
        val dailyWins: Int,
        val dailyLosses: Int,
        val dailyTradeCount: Int,
        val winRate: Double,
        val activePositions: Int,
        val mode: TreasuryMode,
        val treasuryBalanceSol: Double,
        val isPaperMode: Boolean,
        val learningProgressPct: Int = 0,
        val currentConfThreshold: Int = 30,
        val currentScoreThreshold: Int = 15,
    ) {
        fun summary(): String = buildString {
            val modeEmoji = when (mode) {
                TreasuryMode.HUNT -> "🎯"
                TreasuryMode.CRUISE -> "🚢"
                TreasuryMode.DEFENSIVE -> "🛡️"
                TreasuryMode.PAUSED -> "⏸️"
                TreasuryMode.AGGRESSIVE -> "⚡"
            }
            append("$modeEmoji ${mode.name} | ")
            append("${if (dailyPnlSol >= 0) "+" else ""}${dailyPnlSol.fmt(3)}◎ ")
            append("(UNLIMITED) | ")
            append("$dailyWins W / $dailyLosses L | ")
            append("Treasury: ${treasuryBalanceSol.fmt(3)}◎ ")
            append("[${if (isPaperMode) "PAPER" else "LIVE"}] | ")
            append("AI: ${learningProgressPct}% → conf≥$currentConfThreshold")
        }
    }

    fun resetDaily() {
        dailyPnlSolBps.set(0)
        dailyWins.set(0)
        dailyLosses.set(0)
        dailyTradeCount.set(0)
        ErrorLogger.info(TAG, "💰 TREASURY: Daily stats reset for ${if (isPaperMode) "PAPER" else "LIVE"} mode")
    }

    fun resetAll() {
        paperDailyPnlSolBps.set(0)
        paperDailyWins.set(0)
        paperDailyLosses.set(0)
        paperDailyTradeCount.set(0)

        liveDailyPnlSolBps.set(0)
        liveDailyWins.set(0)
        liveDailyLosses.set(0)
        liveDailyTradeCount.set(0)

        ErrorLogger.info(TAG, "💰 TREASURY: All daily stats reset (treasury balances preserved)")
    }

    fun isEnabled(): Boolean {
        return true
    }

    fun getActivePositions(): List<TreasuryPosition> {
        return synchronized(activePositions) {
            activePositions.values.toList()
        }
    }

    fun getPositionsForMode(isPaper: Boolean): List<TreasuryPosition> {
        val positions = if (isPaper) paperPositions else livePositions
        return synchronized(positions) {
            positions.values.toList()
        }
    }

    fun getDailyPnlSol(): Double {
        return dailyPnlSolBps.get() / 100.0
    }

    private fun Double.fmt(decimals: Int): String = String.format("%.${decimals}f", this)
}
