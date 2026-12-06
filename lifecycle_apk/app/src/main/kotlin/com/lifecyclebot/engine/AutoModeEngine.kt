package com.lifecyclebot.engine

import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.BotStatus
import com.lifecyclebot.data.TokenState
import java.util.Calendar
import java.util.TimeZone

/**
 * AutoModeEngine
 *
 * Automatically switches between trading modes based on real-time context.
 * Eliminates the need to manually configure the bot for different market conditions.
 *
 * MODES:
 * ──────
 * SNIPE       Fresh token < 15 min. Max aggression, wide stop, ride the launch.
 * RANGE       Established token, price consolidated. Patient entries at range bottom.
 * COPY        A tracked wallet just bought. Immediate entry regardless of signals.
 * AGGRESSIVE  Multiple bullish signals aligned (whale + trending + pre-grad).
 *             Larger position size, higher score thresholds relaxed.
 * DEFENSIVE   Circuit breaker history, low-activity hours, market-wide selloff.
 *             Smaller positions, tighter stops, higher entry bar.
 * PAUSED      Legacy label for quiet-hour CAUTION. It shapes entries; it is not runtime STOPPED.
 *
 * AUTO-SWITCH TRIGGERS:
 * ─────────────────────
 * → SNIPE      token age < 15 min
 * → RANGE      token age > 15 min AND rangePct < 12% over 12 candles
 * → AGGRESSIVE whale score ≥ 70 OR (trending rank ≤ 2 AND pre-grad)
 * → DEFENSIVE  ≥ 2 losses in last 10 trades OR UTC hour in dead zone
 * → PAUSED     quiet-hour CAUTION profile (runtime remains ACTIVE)
 * → COPY       copy wallet detected buy (overrides everything)
 *
 * PARAMETER ADJUSTMENTS PER MODE:
 * ─────────────────────────────────
 * SNIPE      stopLoss=12%, trail=15%, exitThresh=55, minHold=1min
 * RANGE      stopLoss=8%,  trail=8%,  exitThresh=58, minHold=3min
 * AGGRESSIVE stopLoss=12%, trail=12%, exitThresh=50, posSize×1.5
 * DEFENSIVE  stopLoss=6%,  trail=6%,  exitThresh=65, posSize×0.5
 * COPY       stopLoss=10%, trail=10%, exitThresh=52 (quick profit take)
 */
class AutoModeEngine(
    private val cfg: () -> BotConfig,
    private val status: BotStatus,
    private val onModeChange: (from: BotMode, to: BotMode, reason: String) -> Unit,
) {

    private val TAG = "AutoModeEngine"

    enum class BotMode {
        SNIPE, RANGE, AGGRESSIVE, DEFENSIVE, COPY, PAUSED;

        val label: String get() = when (this) {
            SNIPE      -> "⚡ Snipe"
            RANGE      -> "📊 Range"
            AGGRESSIVE -> "🔥 Aggressive"
            DEFENSIVE  -> "🛡 Defensive"
            COPY       -> "📋 Copy"
            PAUSED     -> "⏸ Paused"
        }

        val colour: Int get() = when (this) {
            SNIPE      -> 0xFF9A4DFF.toInt()
            RANGE      -> 0xFF4C8DFF.toInt()
            AGGRESSIVE -> 0xFFFF4D6D.toInt()
            DEFENSIVE  -> 0xFF16E6A1.toInt()
            COPY       -> 0xFFFFB020.toInt()
            PAUSED     -> 0xFF63759B.toInt()
        }
    }

    data class ModeConfig(
        val mode: BotMode,
        val stopLossPct: Double,
        val trailingStopPct: Double,
        val exitScoreThreshold: Double,
        val entryScoreMultiplier: Double,   // multiply entry score thresholds
        val positionSizeMultiplier: Double, // multiply position size
        val minHoldMins: Double,
        val maxHoldMins: Double,
        val reason: String,
    )

    @Volatile var currentMode: BotMode = BotMode.RANGE
        private set

    @Volatile var currentModeConfig: ModeConfig = rangeModeConfig("initial")
        private set

    // Copy trading state
    @Volatile var copyTriggerMint: String = ""
    @Volatile var copyTriggerWallet: String = ""
    private var lastCopyTriggerMs = 0L

    // Mode history for analysis
    val modeHistory = ArrayDeque<Triple<Long, BotMode, String>>(50)

    // ── evaluate — call every poll tick ──────────────────────────────

    fun evaluate(ts: TokenState, whaleScore: Double, trendingRank: Int?,
                 curveStage: BondingCurveTracker.CurveStage): ModeConfig {

        val c        = cfg()
        val utcHour  = utcHour()
        val newMode  = determineMode(ts, whaleScore, trendingRank, curveStage, utcHour, c)

        if (newMode != currentMode) {
            val reason = modeChangeReason(newMode, ts, whaleScore, trendingRank, curveStage, utcHour)
            modeHistory.addFirst(Triple(System.currentTimeMillis(), newMode, reason))
            if (modeHistory.size > 50) modeHistory.removeLast()
            onModeChange(currentMode, newMode, reason)
            currentMode       = newMode
            currentModeConfig = buildConfig(newMode, reason)
        }

        return currentModeConfig
    }

    /** Called from DataOrchestrator when a copy wallet makes a buy */
    fun triggerCopy(mint: String, wallet: String) {
        val now = System.currentTimeMillis()
        if (now - lastCopyTriggerMs < 30_000L) return  // debounce 30s
        copyTriggerMint   = mint
        copyTriggerWallet = wallet
        lastCopyTriggerMs = now
        val prev = currentMode
        currentMode       = BotMode.COPY
        currentModeConfig = buildConfig(BotMode.COPY, "Copy wallet $wallet bought")
        onModeChange(prev, BotMode.COPY, "Observed wallet ${wallet.take(8)}… buying $mint; evaluating token")
    }

    /** Clear copy mode after the triggered trade executes or times out */
    fun clearCopy() {
        if (currentMode == BotMode.COPY) {
            copyTriggerMint   = ""
            copyTriggerWallet = ""
            currentMode       = BotMode.RANGE
            currentModeConfig = buildConfig(BotMode.RANGE, "Copy trade complete")
        }
    }

    // ── mode determination ────────────────────────────────────────────

    private fun determineMode(
        ts: TokenState, whaleScore: Double, trendingRank: Int?,
        curveStage: BondingCurveTracker.CurveStage, utcHour: Int, c: BotConfig,
    ): BotMode {

        // ═══════════════════════════════════════════════════════════════════
        // CHECK TimeModeScheduler FOR AUTO-SWITCH RECOMMENDATION
        // ═══════════════════════════════════════════════════════════════════
        if (TimeModeScheduler.isAutoSwitchEnabled()) {
            val scheduledMode = TimeModeScheduler.checkAndGetModeSwitch(currentMode.name)
            if (scheduledMode != null) {
                // Map scheduler mode name to BotMode
                val mapped = try {
                    BotMode.valueOf(scheduledMode)
                } catch (e: Exception) {
                    // Try mapping common mode names
                    when (scheduledMode.uppercase()) {
                        "SMART_SNIPER", "SNIPE" -> BotMode.SNIPE
                        "PUMP_SNIPER", "AGGRESSIVE" -> BotMode.AGGRESSIVE
                        "CONSERVATIVE", "DEFENSIVE" -> BotMode.DEFENSIVE
                        "RANGE", "RANGE_TRADER" -> BotMode.RANGE
                        else -> null
                    }
                }
                if (mapped != null) {
                    ErrorLogger.info(TAG, "⏰ TimeModeScheduler: Switching to $mapped")
                    return mapped
                }
            }
        }

        // PAUSED — dead hours (configurable, but allow trading if there's strong opportunity)
        // Only pause if utcHour is within pause window AND no strong signals present
        val inPauseWindow = utcHour >= c.tradingPauseUtcStart && utcHour < c.tradingPauseUtcEnd
        val hasStrongSignal = whaleScore >= 75 || (trendingRank != null && trendingRank <= 3)
        
        // During quiet hours: only pause if no strong opportunities
        if (inPauseWindow && !hasStrongSignal) {
            // Check if there's any significant volume or activity
            val recentActivity = ts.history.toList().takeLast(5)
            val hasActivity = recentActivity.size >= 3 && 
                recentActivity.any { it.volumeH1 > 10000.0 }
            if (!hasActivity) return BotMode.PAUSED
        }

        // COPY — active copy trigger (handled externally, just maintain)
        if (currentMode == BotMode.COPY &&
            System.currentTimeMillis() - lastCopyTriggerMs < 60_000L)
            return BotMode.COPY

        // DEFENSIVE — recent loss streak or market conditions poor
        // V5.9.336: During bootstrap (<70% progress), don't force DEFENSIVE on 3 losses.
        // The bot NEEDS to trade to learn — capping to defensive at 3 losses during early
        // learning creates a deadlock: losses → DEFENSIVE → fewer trades → slower learning → more losses.
        // Only enforce defensive loss-streak gate when we have enough history to trust it.
        // V5.0.4021 — live defensive mode is adaptive from trade 1; no bootstrap grace.
        val defensiveLossThreshold = 3
        val recentTrades = ts.trades.takeLast(10)
        val recentLosses = recentTrades.count { it.pnlSol < 0 }
        if (recentLosses >= defensiveLossThreshold) return BotMode.DEFENSIVE

        // Check circuit breaker state - use synchronized copy
        val firstToken = synchronized(status.tokens) {
            status.tokens.values.firstOrNull()
        }
        val cb = firstToken?.let { _ ->
                try { com.lifecyclebot.engine.BotService.instance
                    ?.let { svc ->
                        val f = svc.javaClass.getDeclaredField("securityGuard")
                        f.isAccessible = true
                        (f.get(svc) as? SecurityGuard)?.getCircuitBreakerState()
                    }
                } catch (_: Exception) { null }
            }
        val cbLossThreshold = 3
        if (cb?.consecutiveLosses ?: 0 >= cbLossThreshold) return BotMode.DEFENSIVE

        // SNIPE — true launch phase only.
        // V5.0.7402: watchlist age and unknown age are not market age.
        val launch7402 = try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts) } catch (_: Throwable) { null }
        val ageMins = try {
            (launch7402?.ageMs ?: com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.trueAgeMs(ts)) / 60_000.0
        } catch (_: Throwable) { 999.0 }
        val snipePhase7402 = launch7402?.phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION ||
            launch7402?.phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION ||
            launch7402?.phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.EXPANDING
        if (snipePhase7402 && ageMins <= 3.0 && launch7402?.tooLateForSnipe != true) return BotMode.SNIPE

        // AGGRESSIVE — multiple strong signals aligned
        val isAggressive = (whaleScore >= 70) ||
            (trendingRank != null && trendingRank <= 2 &&
             curveStage in listOf(
                 BondingCurveTracker.CurveStage.PRE_GRAD,
                 BondingCurveTracker.CurveStage.GRADUATING))
        if (isAggressive) return BotMode.AGGRESSIVE

        // Default to RANGE for established tokens
        return BotMode.RANGE
    }

    private fun modeChangeReason(
        mode: BotMode, ts: TokenState, whaleScore: Double,
        trendingRank: Int?, curveStage: BondingCurveTracker.CurveStage, utcHour: Int,
    ): String = when (mode) {
        BotMode.SNIPE      -> "Token < 15 min old"
        BotMode.RANGE      -> "Token established, ranging"
        BotMode.AGGRESSIVE -> when {
            whaleScore >= 70            -> "Whale score ${"%.0f".format(whaleScore)}"
            trendingRank != null        -> "Trending #${trendingRank + 1} + $curveStage"
            else                        -> "Multiple bullish signals"
        }
        BotMode.DEFENSIVE  -> "Loss streak detected"
        BotMode.COPY       -> "Copy wallet triggered"
        BotMode.PAUSED     -> "Quiet-hour caution UTC $utcHour:00 (runtime ACTIVE)"
    }

    // ── mode configs ──────────────────────────────────────────────────

    private fun buildConfig(mode: BotMode, reason: String): ModeConfig = when (mode) {
        BotMode.SNIPE      -> snitpeModeConfig(reason)
        BotMode.RANGE      -> rangeModeConfig(reason)
        BotMode.AGGRESSIVE -> aggressiveModeConfig(reason)
        BotMode.DEFENSIVE  -> defensiveModeConfig(reason)
        BotMode.COPY       -> copyModeConfig(reason)
        BotMode.PAUSED     -> pausedModeConfig(reason)
    }
    
    /**
     * V3.3: Get fluid stop loss from FluidLearningAI.
     * Bootstrap: Wider stops to learn from volatile moves
     * Mature: Tighter stops to protect capital
     */
    private fun fluidStop(modeDefaultStop: Double): Double {
        // V5.0.6709 — SIGNED-THRESHOLD / MAGNITUDE AUTHORITY BOUNDARY.
        // AutoModeEngine.ModeConfig stores stopLossPct as a POSITIVE magnitude
        // (SNIPE=12%, RANGE=8%, etc). FluidLearningAI.getFluidStopLoss expects
        // a NEGATIVE PnL threshold. Passing +12 into that API lets the returned
        // sign vary by learning branch; Executor then sees a non-positive mode
        // stop and constructs stopPx=0, disabling the canonical SL scheduler.
        val magnitude6709 = kotlin.math.abs(modeDefaultStop).takeIf { it.isFinite() && it > 0.0 } ?: 10.0
        return try {
            val signed6709 = com.lifecyclebot.v3.scoring.FluidLearningAI.getFluidStopLoss(-magnitude6709)
            kotlin.math.abs(signed6709).takeIf { it.isFinite() && it > 0.0 } ?: magnitude6709
        } catch (_: Exception) {
            magnitude6709
        }
    }
    
    /**
     * V3.3: Get fluid trailing stop from FluidLearningAI.
     */
    private fun fluidTrailing(modeDefaultTrailing: Double): Double {
        return try {
            com.lifecyclebot.v3.scoring.FluidLearningAI.getFluidTrailingStop(modeDefaultTrailing)
        } catch (_: Exception) {
            modeDefaultTrailing
        }
    }

    private fun snitpeModeConfig(reason: String) = ModeConfig(
        mode                   = BotMode.SNIPE,
        stopLossPct            = fluidStop(12.0),   // FLUID: wide → tighter as learns
        trailingStopPct        = fluidTrailing(15.0),
        exitScoreThreshold     = 55.0,
        entryScoreMultiplier   = 0.85,
        positionSizeMultiplier = 1.0,
        minHoldMins            = 1.0,
        maxHoldMins            = 30.0,
        reason                 = reason,
    )

    private fun rangeModeConfig(reason: String) = ModeConfig(
        mode                   = BotMode.RANGE,
        stopLossPct            = fluidStop(8.0),   // FLUID
        trailingStopPct        = fluidTrailing(8.0),
        exitScoreThreshold     = 58.0,
        entryScoreMultiplier   = 1.0,
        positionSizeMultiplier = 1.0,
        minHoldMins            = 3.0,
        maxHoldMins            = 120.0,
        reason                 = reason,
    )

    private fun aggressiveModeConfig(reason: String) = ModeConfig(
        mode                   = BotMode.AGGRESSIVE,
        stopLossPct            = fluidStop(12.0),   // FLUID
        trailingStopPct        = fluidTrailing(12.0),
        exitScoreThreshold     = 50.0,
        entryScoreMultiplier   = 0.80,
        positionSizeMultiplier = 1.5,
        minHoldMins            = 2.0,
        maxHoldMins            = 60.0,
        reason                 = reason,
    )

    private fun defensiveModeConfig(reason: String) = ModeConfig(
        mode                   = BotMode.DEFENSIVE,
        stopLossPct            = fluidStop(6.0),    // FLUID
        trailingStopPct        = fluidTrailing(6.0),
        exitScoreThreshold     = 65.0,
        entryScoreMultiplier   = 1.3,
        positionSizeMultiplier = 0.5,
        minHoldMins            = 2.0,
        maxHoldMins            = 45.0,
        reason                 = reason,
    )

    private fun copyModeConfig(reason: String) = ModeConfig(
        mode                   = BotMode.COPY,
        stopLossPct            = fluidStop(10.0),   // FLUID
        trailingStopPct        = fluidTrailing(10.0),
        exitScoreThreshold     = 52.0,
        entryScoreMultiplier   = 0.5,
        positionSizeMultiplier = 1.0,
        minHoldMins            = 1.0,
        maxHoldMins            = 20.0,
        reason                 = reason,
    )

    private fun pausedModeConfig(reason: String) = ModeConfig(
        mode                   = BotMode.PAUSED,
        stopLossPct            = fluidStop(8.0),    // FLUID: still exit normally
        trailingStopPct        = fluidTrailing(8.0),
        exitScoreThreshold     = 45.0,
        // V5.0.4422 — AutoMode PAUSED is lane-local quiet-hour caution, not
        // catastrophic safety. Keep the entry bar higher and size smaller, but
        // do not amputate recovery/probe samples with 999x/0.0 hard choke.
        entryScoreMultiplier   = 1.35,
        positionSizeMultiplier = 0.35,
        minHoldMins            = 1.0,
        maxHoldMins            = 60.0,
        reason                 = "$reason | AUTO_CAUTION_CONTINUE_TO_STRATEGY_7848",
    )

    private fun utcHour(): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        return cal.get(Calendar.HOUR_OF_DAY)
    }
}
