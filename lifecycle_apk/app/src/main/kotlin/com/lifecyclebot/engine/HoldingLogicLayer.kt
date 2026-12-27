package com.lifecyclebot.engine

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.v3.scoring.AdvancedExitManager
import com.lifecyclebot.v3.scoring.FluidLearningAI
import com.lifecyclebot.engine.diagnostics.LockDiagnosticsTracker
import kotlin.math.abs

/**
 * HoldingLogicLayer - Dynamic position management and mode switching.
 * 
 * This layer evaluates held positions in real-time and can:
 *   1. Switch trading modes based on evolving market conditions
 *   2. Recommend hold/sell actions based on mode-specific logic
 *   3. Adjust profit targets and stop losses dynamically
 *   4. Track position health across all trading modes
 * 
 * MODE SWITCHING LOGIC:
 *   - PUMP_SNIPER → MOMENTUM_SWING: If pump stabilizes with strong trend
 *   - MOONSHOT → LONG_HOLD: If fundamentals improve significantly
 *   - SCALP → MOMENTUM_SWING: If quick profit turns into sustained move
 *   - Any → BLUE_CHIP: If token reaches "established" status
 *   - Any → LIQUIDATION_HUNTER: If position underwater but recovery signals
 */
object HoldingLogicLayer {
    
    private const val TAG = "HoldingLogic"
    private const val PREFS_NAME = "holding_logic_prefs"
    
    private lateinit var prefs: SharedPreferences

    // V5.0.4109 — DEADLOCK FIX (P0).
    // Previous implementation wrapped this entire function in a
    // `kotlinx.coroutines.sync.Mutex().withLock { ... }`. Operator forensics
    // showed `jdk.internal.misc.Unsafe.park` ANRs at >1000 in 6 hours.
    //
    // Why it deadlocked:
    //   - evaluatePosition() has ZERO real suspension points inside the lock
    //     (no I/O, no delay, just compute + reads from immutable inputs).
    //   - It was called via runBlocking { evaluatePosition(...) } from
    //     Executor.kt per-token loop (no timeout). Every token coroutine
    //     serialized through ONE coroutine mutex while parking its host
    //     worker thread on Unsafe.park.
    //   - With 20+ tokens evaluated concurrently, the IO dispatcher pool
    //     drained and the supervisor's worker threads froze.
    //
    // Fix:
    //   - The function body is pure compute; there is nothing to protect.
    //     Remove the mutex entirely and make the function non-suspending.
    //   - Executor.kt updated to call it directly (no runBlocking).
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MODE SWITCH RECOMMENDATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class ModeSwitchRecommendation(
        val shouldSwitch: Boolean,
        val newMode: String,
        val newModeEmoji: String,
        val reason: String,
        val confidence: Double,  // 0-100
        val newTargetPct: Double? = null,  // New profit target if switching
        val newStopPct: Double? = null,    // New stop loss if switching
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HOLD EVALUATION RESULT
    // ═══════════════════════════════════════════════════════════════════════════
    
    /** Pure (V5.0.8429): the sell reason an executed hold-layer verdict carries — its first token, as a tag. */
    fun exitReasonTag8429(reason: String): String {
        val head = reason.trim().substringBefore(':').substringBefore(' ').uppercase().replace(com.lifecyclebot.engine.Rx9764.of("[^A-Z0-9_]"), "_").trim('_')
        return "HOLD_LAYER_8429_" + head.ifBlank { "EXIT" }.take(48)
    }

    data class HoldEvaluation(
        val action: HoldAction,
        val reason: String,
        val confidence: Double,  // 0-100
        val modeSwitchRecommendation: ModeSwitchRecommendation? = null,
        val adjustedTargetPct: Double? = null,
        val adjustedStopPct: Double? = null,
        val urgency: Urgency = Urgency.NORMAL,
    )
    
    enum class HoldAction {
        HOLD,           // Continue holding
        HOLD_TIGHTER,   // Hold but tighten stops
        SCALE_OUT,      // Partial exit recommended
        EXIT_NOW,       // Full exit recommended
        ADD_MORE,       // Conditions favor adding to position
        SWITCH_MODE,    // Change trading mode for this position
    }
    
    enum class Urgency {
        LOW,        // Can wait for better exit
        NORMAL,     // Standard evaluation
        HIGH,       // Should act soon
        CRITICAL,   // Act immediately
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MODE-SPECIFIC HOLD PARAMETERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class ModeHoldParams(
        val mode: String,
        val targetProfitPct: Double,    // Default profit target
        val stopLossPct: Double,        // Default stop loss
        val trailingStopPct: Double,    // Trailing stop after profit
        val maxHoldTimeMs: Long,        // Maximum hold time
        val allowModeSwitch: Boolean,   // Can switch to other modes
        val scaleOutAt: List<Double>,   // PnL % levels to scale out (e.g., [50, 100, 200])
    )
    
    private val MODE_PARAMS = mapOf(
        "STANDARD" to ModeHoldParams("STANDARD", 30.0, -15.0, 8.0, 4 * 60 * 60 * 1000L, true, listOf(30.0, 60.0)),
        "MOONSHOT" to ModeHoldParams("MOONSHOT", 200.0, -25.0, 15.0, 24 * 60 * 60 * 1000L, true, listOf(100.0, 300.0, 500.0)),
        "PUMP_SNIPER" to ModeHoldParams("PUMP_SNIPER", 50.0, -20.0, 10.0, 30 * 60 * 1000L, true, listOf(25.0, 50.0)),
        "COPY_TRADE" to ModeHoldParams("COPY_TRADE", 40.0, -15.0, 8.0, 2 * 60 * 60 * 1000L, true, listOf(25.0, 50.0)),
        "LONG_HOLD" to ModeHoldParams("LONG_HOLD", 500.0, -30.0, 20.0, 7 * 24 * 60 * 60 * 1000L, true, listOf(100.0, 250.0, 500.0)),
        "DIAMOND_HANDS" to ModeHoldParams("DIAMOND_HANDS", 5000.0, -35.0, 35.0, 30 * 24 * 60 * 60 * 1000L, false, listOf(250.0, 1000.0, 2500.0)),
        "BLUE_CHIP" to ModeHoldParams("BLUE_CHIP", 100.0, -10.0, 5.0, 30 * 24 * 60 * 60 * 1000L, false, listOf(50.0, 100.0)),
        "CYCLIC" to ModeHoldParams("CYCLIC", 40.0, -12.0, 10.0, 60 * 60 * 1000L, true, listOf(20.0, 40.0)),   // 8485: was 25 / 15,25 / trail 6
        "SLEEPER" to ModeHoldParams("SLEEPER", 300.0, -35.0, 20.0, 48 * 60 * 60 * 1000L, true, listOf(100.0, 200.0, 400.0)),
        "NICHE" to ModeHoldParams("NICHE", 150.0, -25.0, 12.0, 8 * 60 * 60 * 1000L, true, listOf(75.0, 150.0)),
        "PRESALE_SNIPE" to ModeHoldParams("PRESALE_SNIPE", 100.0, -7.0, 15.0, 10 * 60 * 1000L, true, listOf(50.0, 100.0)),  // V5.9.690: SL -7% matches ShitCoin — the -2% bootstrap early-exit fires first
        "ARBITRAGE" to ModeHoldParams("ARBITRAGE", 5.0, -2.0, 1.0, 5 * 60 * 1000L, false, listOf(3.0, 5.0)),
        "MOMENTUM_SWING" to ModeHoldParams("MOMENTUM_SWING", 60.0, -18.0, 10.0, 3 * 60 * 60 * 1000L, true, listOf(30.0, 60.0, 100.0)),
        "MICRO_CAP" to ModeHoldParams("MICRO_CAP", 300.0, -40.0, 25.0, 12 * 60 * 60 * 1000L, true, listOf(100.0, 200.0, 500.0)),
        "REVIVAL" to ModeHoldParams("REVIVAL", 200.0, -35.0, 18.0, 6 * 60 * 60 * 1000L, true, listOf(100.0, 200.0)),
        "WHALE_FOLLOW" to ModeHoldParams("WHALE_FOLLOW", 50.0, -15.0, 8.0, 2 * 60 * 60 * 1000L, true, listOf(25.0, 50.0)),
        "INSIDER_SHARK" to ModeHoldParams("INSIDER_SHARK", 400.0, -20.0, 24.0, 12 * 60 * 60 * 1000L, true, listOf(50.0, 150.0, 400.0)),
        "PUMP_DUMP" to ModeHoldParams("PUMP_DUMP", 40.0, -20.0, 8.0, 15 * 60 * 1000L, false, listOf(20.0, 40.0)),
        "MARKET_MAKER" to ModeHoldParams("MARKET_MAKER", 20.0, -8.0, 6.0, 30 * 60 * 1000L, false, listOf(12.0, 20.0)),   // 8485: was 8 / -5 / trail 3 / 5,8
        "LIQUIDATION_HUNTER" to ModeHoldParams("LIQUIDATION_HUNTER", 80.0, -25.0, 12.0, 4 * 60 * 60 * 1000L, true, listOf(40.0, 80.0)),
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // INITIALIZATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ErrorLogger.info(TAG, "HoldingLogicLayer initialized with ${MODE_PARAMS.size} mode configurations")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MAIN EVALUATION FUNCTION
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Evaluate a held position and recommend actions.
     * 
     * @param position The current position
     * @param ts Current TokenState with live market data
     * @param currentPnlPct Current profit/loss percentage
     * @param isPaperMode Whether this is paper trading
     * @return HoldEvaluation with recommended action
     */
    fun evaluatePosition(
        position: Position,
        ts: TokenState,
        currentPnlPct: Double,
        isPaperMode: Boolean,
    ): HoldEvaluation {
        val _hldAcq = LockDiagnosticsTracker.acquired("HoldingLogicLayer.evaluatePosition")
        try {
            try {
            val mode = position.tradingMode
            // V5.0.7455 — one canonical mode-parameter read. The public accessor
            // was previously dead while this hot path reached around it into the
            // backing map, leaving two apparent authorities for the same policy.
            val params = getHoldParams(mode)
            // Management mode may change; training/tuning always belongs to the event-local entry owner.
            val learningLane8384 = HeldPositionPivotArbiter.entryOwner8384(ts).ifBlank { mode }
            val runnerLane8419 = RunnerTrail8419.runnerPosition8521(ts, mode, learningLane8384)
            // V5.0.9465 — one comparable live window for profit predicates; raw currentPnlPct still owns hard stops,
            // gross scale-out targets and native raw-price advisory. Unknown releases clock/ordinary hold deferrals.
            val profit9465 = if (position.isPaperPosition) null else com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts)
            val profitNow9465 = if (position.isPaperPosition) currentPnlPct else profit9465?.pnlPct ?: Double.NaN
            val profitPeak9465 = if (position.isPaperPosition) position.peakGainPct else profit9465?.peakPct ?: Double.NaN
            try { PipelineHealthCollector.labelInc("HOLD_PARAMS_CANONICAL_READ_7455") } catch (_: Throwable) {}
            
            val holdTimeMs = System.currentTimeMillis() - position.entryTime
            val holdTimeMinutes = holdTimeMs / (60 * 1000)
            // V5.0.6091 — SSI pilot exit authority finally actuated. Patience >1 lets
            // conviction runners breathe; patience <1 banks faster. Hard stop-loss and
            // AEM hard-safety exits above remain untouched.
            val ssiExitPatience6091 = try { SsiPilotCouncil.exitPatience(ts.mint, position.positionId, position.isPaperPosition).coerceIn(0.65, 1.55) } catch (_: Throwable) { 1.0 }
            // V5.0.6684 — exact promoted Lab strategy becomes this lane's
            // TP/SL/hold profile. It cannot loosen the existing hard stop.
            val labExit6684 = try { AdaptiveLaneReproof6684.exitStrategy(learningLane8384) } catch (_: Throwable) { null }
            val baseTarget6684 = labExit6684?.takeProfitPct?.coerceIn(3.0, 100.0) ?: params.targetProfitPct
            val activeStopLoss6684 = maxOf(
                params.stopLossPct,
                labExit6684?.stopLossPct?.coerceIn(-30.0, -2.0) ?: params.stopLossPct,
            )
            val baseMaxHoldMs6684 = labExit6684?.maxHoldMins?.coerceIn(15, 480)?.toLong()?.times(60_000L)
                ?: params.maxHoldTimeMs

            // V5.0.7455 — close the terminal-learning → held-management loop.
            // LiveStrategyTuner already reads clean same-mode terminal truth
            // (PAPER book while rehearsing, LIVE book with real money). Its TP,
            // hold and partial multipliers were computed and displayed but never
            // reached HoldingLogicLayer, so a lane could learn that winners need
            // more room yet continue managing every position with static values.
            //
            // This remains SOFT management only. Hard stop loss and AEM critical
            // exits below are not multiplied, bypassed or delayed by this tuner.
            val exitTune7455 = try { LiveStrategyTuner.adjustmentForPosition8384(learningLane8384, position.isPaperPosition) } catch (_: Throwable) { null }
            val tpMult7455 = (exitTune7455?.tpMult ?: 1.0).coerceIn(0.75, 1.75)
            val holdMult7455 = (exitTune7455?.holdMult ?: 1.0).coerceIn(0.70, 3.20)
            val partialMult7455 = (exitTune7455?.partialTriggerMult ?: 1.0).coerceIn(0.70, 3.80)
            if (exitTune7455 != null && !exitTune7455.isNeutral) {
                try {
                    PipelineHealthCollector.labelInc("HOLD_EXIT_TUNER_CONSUMED_7455")
                    PipelineHealthCollector.labelInc("HOLD_EXIT_TUNER_CONSUMED_7455_${mode.uppercase().take(24)}")
                } catch (_: Throwable) {}
            }

            val targetProfit6091 = baseTarget6684 * ssiExitPatience6091 * tpMult7455
            // superseded by V5.0.8419 — 8418 multiplied LaneHolds8418's 35-POINT runner trail by the patience (floored at 0.65: 22.75
            // points under the peak GAIN); V5.0.8420 applied the floor after the patience (35 points). The owner's rule is 35 % under
            // the peak PRICE (ledger #34): RunnerTrail8419 owns it for a runner lane, the table x patience stays for the other desks.
            val trailingStopPct6091 = RunnerTrail8419.holdLayerTrailPoints8419(mode, learningLane8384, params.trailingStopPct, ssiExitPatience6091, profitPeak9465, runnerPosition = runnerLane8419)
            val maxHoldTimeMs6091 = (baseMaxHoldMs6684.toDouble() * ssiExitPatience6091 * holdMult7455).toLong()
                .coerceAtLeast(baseMaxHoldMs6684 / 2L)
            
            // ─────────────────────────────────────────────────────────────────
            // V5.2: Get fluid hold time parameters from FluidLearningAI
            // These adapt based on learning progress and layer type
            // ─────────────────────────────────────────────────────────────────
            val layer = getLayerFromMode(learningLane8384)
            val fluidMinHold = FluidLearningAI.getFluidMinHoldMinutes(layer)
            val rawFluidMaxHold = FluidLearningAI.getFluidMaxHoldMinutes(layer)
            // V5.9.11: Symbolic patience — mood stretches/shrinks how long winners breathe
            val patience = try {
                com.lifecyclebot.engine.SymbolicContext.getHoldPatience()
            } catch (_: Exception) { 1.0 }
            val fluidMaxHold = (rawFluidMaxHold * patience).coerceIn(rawFluidMaxHold * 0.5, rawFluidMaxHold * 1.5)
            // Apply the same learned hold policy to the fluid clock. Without
            // this, the earlier fluid max-hold branch always fired first and
            // made LiveStrategyTuner.holdMult causally inert.
            val tunedFluidMaxHold7455 = (fluidMaxHold * holdMult7455)
                .coerceAtLeast(fluidMinHold + 1.0)
            val holdTimeUrgency = FluidLearningAI.getHoldTimeUrgency(layer, holdTimeMinutes.toDouble())
            
            // ─────────────────────────────────────────────────────────────────

            // ─────────────────────────────────────────────────────────────────
            // V5.9.188: AdvancedExitManager — master exit evaluation
            // Restored from build #1947 + enhanced. Covers 7 exit scenarios:
            // liquidity collapse, time pressure, momentum death, progressive
            // trailing stops, chunk sells, emotional modulation, entry quality.
            // Runs BEFORE mode-switch/scale-out so critical exits happen fast.
            // ─────────────────────────────────────────────────────────────────
            try {
                val aemCurrentPrice = if (position.entryPrice > 0.0)
                    position.entryPrice * (1.0 + currentPnlPct / 100.0)
                    else 0.0
                // V5.0.9465 supersedes synthesizing a USD price from an economic return. AEM is a raw-price owner;
                // its raw thresholds/rungs remain unchanged and receive the actual raw price high, including restore.
                val aemHwmPrice = position.highestPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { maxOf(it, aemCurrentPrice) } ?: aemCurrentPrice
                val aemProfile  = AdvancedExitManager.profileForMode(position.tradingMode)
                val aemHoldMins = (holdTimeMs / 60_000L).toInt()
                val aemDecision = AdvancedExitManager.evaluateExit(
                    profile            = aemProfile,
                    entryPrice         = position.entryPrice,
                    currentPrice       = aemCurrentPrice,
                    highWaterMarkPrice = aemHwmPrice,
                    holdMinutes        = aemHoldMins,
                    entryScore         = position.entryScore.toInt().coerceIn(0, 100),
                    currentMomentum    = ts.meta.momScore,
                    currentLiquidity   = ts.lastLiquidityUsd,
                    entryLiquidity     = position.entryLiquidityUsd,
                    marketRegime       = ts.meta.emafanAlignment,
                    volatility         = ts.meta.volScore,
                    alreadySoldPct     = position.partialSoldPct.toInt(),
                    symbol             = ts.symbol,
                )
                if (aemDecision.shouldExit) {
                    val aemHardSafety = aemDecision.urgency == AdvancedExitManager.ExitUrgency.CRITICAL &&
                        (aemDecision.exitReason == AdvancedExitManager.ExitReason.STOP_LOSS ||
                            aemDecision.exitReason == AdvancedExitManager.ExitReason.LIQUIDITY_EXIT ||
                            aemDecision.exitReason == AdvancedExitManager.ExitReason.MOMENTUM_EXIT)
                    // V5.0.7202 §THE_LANES_COULD_NOT_LET_GO_OF_A_DEAD_POSITION.
                    //
                    // Operator: "I don't want them disabled or collapsed I want
                    // them to trade sucessfully."
                    //
                    // They are not picking worse tokens than EXPRESS. They cannot
                    // RELEASE one. From the 5.0.7199 analytics:
                    //
                    //   losers held 107.6min vs winners 0.1min
                    //   DEAD_TOKEN_NO_PRICE_EXIT: QUALITY=19 PROJECT_SNIPER=10
                    //                             CORE=6 TREASURY=5 MOONSHOT=3
                    //                             = 43 of 72 sells
                    //
                    // AdvancedExitManager already decides this correctly.
                    // TimePressure.URGENT_EXIT returns TIME_EXIT at HIGH urgency
                    // with the message "(Nmin, losing X%)" — it knows the position
                    // has overstayed its profile's maxHold AND is underwater. The
                    // allowlist above then drops it, because it demands CRITICAL
                    // urgency and a reason from a three-item set that excludes
                    // TIME_EXIT. It could never pass, on either axis. The verdict
                    // became AEM_HOLDING_ADVISORY_ONLY_4264 and the position rode
                    // on until the token was dead enough to have no price at all.
                    //
                    // 4264's single-sell-authority doctrine is preserved exactly:
                    // this branch returns a HoldEvaluation to the existing caller,
                    // the same as the other three hard-safety reasons. It does not
                    // fire a sell, and Executor.requestSell remains the only seller.
                    //
                    // WINNERS ARE UNTOUCHED, deliberately. The other TIME_EXIT
                    // variant (TimePressure.TAKE_PROFIT, pnl > 0) returns MEDIUM
                    // urgency and stays advisory, so a position in profit is never
                    // force-closed on a clock — doctrine is let winners run. The
                    // pnl < 0 test is belt-and-braces on top of the HIGH/MEDIUM
                    // split so a later urgency change cannot silently widen this.
                    val aemPnlPct7202 = if (position.entryPrice > 0.0 && aemCurrentPrice > 0.0) {
                        ((aemCurrentPrice - position.entryPrice) / position.entryPrice) * 100.0
                    } else {
                        0.0
                    }
                    val aemTimeExitLoser7202 =
                        aemDecision.exitReason == AdvancedExitManager.ExitReason.TIME_EXIT &&
                            aemDecision.urgency == AdvancedExitManager.ExitUrgency.HIGH &&
                            aemPnlPct7202 < 0.0
                    if (aemTimeExitLoser7202) {
                        try {
                            PipelineHealthCollector.labelInc("AEM_TIME_EXIT_LOSER_HONOURED_7202")
                            PipelineHealthCollector.labelInc(
                                "AEM_TIME_EXIT_LOSER_HONOURED_7202|${position.tradingMode.uppercase().take(24)}"
                            )
                        } catch (_: Throwable) {}
                    }
                    if (aemHardSafety || aemTimeExitLoser7202) {
                        ErrorLogger.info(TAG, "[AEM_HARD] ${ts.symbol} EXIT: ${aemDecision.exitReason} | ${aemDecision.logMessage}")
                        return HoldEvaluation(
                            action     = if (aemDecision.sellPct < 100) HoldAction.SCALE_OUT else HoldAction.EXIT_NOW,
                            reason     = "AEM_HARD_SAFETY_4264:${aemDecision.exitReason}: ${aemDecision.logMessage}",
                            confidence = 92.0,
                            urgency    = Urgency.CRITICAL,
                        )
                    }
                    // V5.0.4264 — AdvancedExitManager is advisory here. Executor.requestSell
                    // is the single sell authority with close leases, live/paper mux, journal,
                    // and SellOptimizationAI learning. Non-hard AEM suggestions must not create
                    // a second parallel exit manager firing sells from HoldingLogicLayer.
                    try {
                        PipelineHealthCollector.labelInc("AEM_HOLDING_ADVISORY_ONLY_4264")
                        ForensicLogger.lifecycle("AEM_HOLDING_ADVISORY_ONLY_4264", "symbol=${ts.symbol} reason=${aemDecision.exitReason} urgency=${aemDecision.urgency} sellPct=${aemDecision.sellPct} action=hold_to_executor_authority")
                    } catch (_: Throwable) {}
                }
            } catch (aemEx: Exception) {
                ErrorLogger.debug(TAG, "[AEM] ${ts.symbol} eval error: ${aemEx.message}")
            }

            // 1. CHECK FOR CRITICAL CONDITIONS (exit immediately)
            // ─────────────────────────────────────────────────────────────────
            
            // Stop loss hit
            if (currentPnlPct <= activeStopLoss6684) {
                return HoldEvaluation(
                    action = HoldAction.EXIT_NOW,
                    reason = "Stop loss triggered: ${currentPnlPct.toInt()}% <= ${activeStopLoss6684.toInt()}%${if (labExit6684 != null) " lab=${labExit6684.id}" else ""}",
                    confidence = 95.0,
                    urgency = Urgency.CRITICAL,
                )
            }
            
            // V5.0.8419 — a runner lane's trail is RunnerTrail8419's (GreenFloor8363: 65 % of the peak PRICE with the owner's 8337 3a
            // rule beneath), armed by its own rule and never multiplied by the patience; the table trail below is for the other desks.
            // V5.0.8468 — a fast contract lane is on the runner trail only once promoted (RunnerExitProfile7277.runnerExits8468).
            val runnerLevel8419 = if (runnerLane8419) RunnerTrail8419.holdLayerLevelFor8419(ts, mode, learningLane8384, runnerPosition = runnerLane8419) else null
            // V5.0.9465 — supersedes raw currentPnlPct against the verified economic floor. Raw hard stops above stay.
            val runnerNow9465 = if (position.isPaperPosition) currentPnlPct else runnerLevel8419?.currentPct9465 ?: Double.NaN
            if (runnerLevel8419 != null && runnerNow9465.isFinite() && runnerNow9465 <= runnerLevel8419.levelPct) {
                return HoldEvaluation(
                    action = HoldAction.EXIT_NOW,
                    reason = "RUNNER_TRAIL_GREEN_FLOOR_8363_8419_${runnerLevel8419.peakPct9465.toInt()}PK_${runnerNow9465.toInt()}PCT: ${runnerNow9465.toInt()}% <= ${runnerLevel8419.levelPct.toInt()}% (${runnerLevel8419.source}, ${runnerLevel8419.pointsUnderPeak.toInt()}pt under peak)",
                    confidence = 90.0,
                    urgency = Urgency.HIGH,
                )
            }
            // Trailing stop (after profit achieved)
            // 8485: armed only once peak minus the trail still clears the round trip + 1 % — a 3-point trail armed at +4 %
            // sold MARKET_MAKER positions at +1..2 % gross, a net loss on a ~3.3 % curve round trip.
            val trailCost8485 = if (profit9465?.returnBasis == com.lifecyclebot.engine.truth.ExitReturnBasis9465.NET_SOL_ON_COST) 0.0 else try {
                com.lifecyclebot.engine.truth.NetEdge8030.costPct8030(learningLane8384, position.costSol, ts.lastLiquidityUsd, ts.mint, ts.lastMcap)
            } catch (_: Throwable) { Double.NaN }
            val trailArm8485 = maxOf(targetProfit6091 * 0.5, if (trailCost8485.isFinite()) trailCost8485 + trailingStopPct6091 + 1.0 else 0.0)
            if (!runnerLane8419 && profitPeak9465 > trailArm8485) {
                val trailingStop = profitPeak9465 - trailingStopPct6091
                if (profitNow9465 < trailingStop) {
                    return HoldEvaluation(
                        action = HoldAction.EXIT_NOW,
                        reason = "Trailing stop: ${profitNow9465.toInt()}% < peak-trail (${profitPeak9465.toInt()}%-${trailingStopPct6091.toInt()}%) ssiPatience=${"%.2f".format(ssiExitPatience6091)}",
                        confidence = 90.0,
                        urgency = Urgency.HIGH,
                    )
                }
            }
            
            // V5.0.6091 — DIAMOND_HANDS is not blind bagholding. It exists to ride
            // the first move to monster FDV, then get out when the top starts giving back.
            // Hard safety above still fires first; this is profit/top capture.
            val diamondHandsMode6091 = position.tradingMode.equals("DIAMOND_HANDS", true) || position.isLongHold
            // V5.0.8419 — not on a runner lane: `35.0 * patience` (patience floored at 0.65) is the same 22.75-point trail; RunnerTrail8419 owns it.
            if (diamondHandsMode6091 && !runnerLane8419 && profitPeak9465 >= 150.0) {
                val diamondTrail6091 = when {
                    profitPeak9465 >= 1000.0 -> 22.0
                    profitPeak9465 >= 500.0 -> 28.0
                    else -> 35.0
                } * ssiExitPatience6091.coerceAtMost(1.15)
                val diamondGiveback6091 = profitPeak9465 - profitNow9465
                if (diamondGiveback6091 >= diamondTrail6091) {
                    return HoldEvaluation(
                        action = HoldAction.EXIT_NOW,
                        reason = "DIAMOND_TOP_GIVEBACK_6091 peak=${profitPeak9465.toInt()}% now=${profitNow9465.toInt()}% giveback=${diamondGiveback6091.toInt()}% trail=${diamondTrail6091.toInt()}%",
                        confidence = 88.0,
                        urgency = Urgency.HIGH,
                    )
                }
            }

            // V5.2: Fluid max hold time exceeded (layer-specific, learning-aware)
            if (holdTimeMinutes > tunedFluidMaxHold7455 && LaneHolds8418.clockBinds8418(mode, learningLane8384, profitNow9465, profitPeak9465, runnerPosition = runnerLane8419)) {   // V5.0.8418 — not on a green runner
                return HoldEvaluation(
                    action = HoldAction.EXIT_NOW,
                    reason = "Fluid hold time exceeded: ${holdTimeMinutes}min > ${tunedFluidMaxHold7455.toInt()}min [$layer] tune×${"%.2f".format(holdMult7455)}",
                    confidence = 75.0 + (holdTimeUrgency * 20.0),
                    urgency = Urgency.HIGH,
                )
            }
            
            // Legacy max hold time fallback
            if (holdTimeMs > maxHoldTimeMs6091 && LaneHolds8418.clockBinds8418(mode, learningLane8384, profitNow9465, profitPeak9465, runnerPosition = runnerLane8419)) {   // V5.0.8418 — not on a green runner
                return HoldEvaluation(
                    action = HoldAction.EXIT_NOW,
                    reason = "Max hold time exceeded: ${holdTimeMinutes}min > ${maxHoldTimeMs6091 / 60000}min ssiPatience=${"%.2f".format(ssiExitPatience6091)}",
                    confidence = 75.0,
                    urgency = Urgency.HIGH,
                )
            }

            // V5.0.6366 — STALE FLAT CULL. Operator directive (verbatim):
            //   "if they aren't either good hold potential or green tokens they
            //    should be sold."
            // Bot had 68 open paper positions with wallet flat/shrinking. Many
            // were in the ±3% flat-line band with no momentum, no whale bid, no
            // holder growth — i.e. capital tied up going nowhere while new
            // green candidates couldn't enter (slot budget full). Cull rule:
            //   age > 15 min                           (given the trade time)
            //   AND pnlPct in [-3, +3]                 (not clearly winning/losing)
            //   AND meta.momScore < 20                 (no momentum)
            //   AND meta.volScore < 15                 (no volume)
            //   AND meta.whaleSummary is blank         (no whale bid)
            //   AND ts.holderGrowthRate < 5.0          (no holder growth)
            //   AND currentPnlPct < targetProfit6091 * 0.5  (not near target — never cull a runner)
            // Skips DIAMOND_HANDS / LONG_HOLD / SLEEPER modes (their whole point
            // is to sit flat waiting for a catalyst). Also skips diamond6091 /
            // whale6091 flags used elsewhere in this method.
            run {
                val stalledMode = position.tradingMode.uppercase()
                val isPatientMode = stalledMode.contains("DIAMOND_HANDS") ||
                    stalledMode.contains("LONG_HOLD") ||
                    stalledMode.contains("SLEEPER") ||
                    position.isLongHold
                val flatBand = currentPnlPct in -3.0..3.0
                val aged = holdTimeMinutes >= 15L
                val nearTarget = currentPnlPct >= (targetProfit6091 * 0.5)
                val weakMomentum = ts.meta.momScore < 20 && ts.meta.volScore < 15
                val noWhale = ts.meta.whaleSummary.isBlank() && ts.meta.velocityScore < 70.0
                val noHolderGrowth = ts.holderGrowthRate < 5.0
                if (!isPatientMode && aged && flatBand && !nearTarget && weakMomentum && noWhale && noHolderGrowth) {
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("STALE_FLAT_CULL_6366")
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "STALE_FLAT_CULL_6366",
                            "mint=${ts.mint.take(10)} lane=$layer ageMin=$holdTimeMinutes pnl=${currentPnlPct.toInt()}% mom=${ts.meta.momScore.toInt()} vol=${ts.meta.volScore.toInt()} holdersGrowth=${ts.holderGrowthRate.toInt()}%",
                        )
                    } catch (_: Throwable) {}
                    return HoldEvaluation(
                        action = HoldAction.EXIT_NOW,
                        reason = "STALE_FLAT_CULL_6366: ${holdTimeMinutes}min flat @${currentPnlPct.toInt()}% pnl, no momentum/whale/holder growth — free the slot",
                        confidence = 55.0,
                        urgency = Urgency.NORMAL,
                    )
                }
            }
            
            // V5.2: Check for premature exit (hold too short unless in good profit)
            val isTooEarly = FluidLearningAI.isHoldTimeTooShort(layer, holdTimeMinutes.toDouble(), currentPnlPct)
            
            // ─────────────────────────────────────────────────────────────────
            // 2. CHECK FOR MODE SWITCH OPPORTUNITY
            // ─────────────────────────────────────────────────────────────────
            
            val modeSwitchRec = if (params.allowModeSwitch) {
                evaluateModeSwitchOpportunity(position, ts, currentPnlPct, holdTimeMs)
            } else null
            
            if (modeSwitchRec?.shouldSwitch == true && modeSwitchRec.confidence >= 40.0) {
                return HoldEvaluation(
                    action = HoldAction.SWITCH_MODE,
                    reason = "Mode switch recommended: ${position.tradingMode} → ${modeSwitchRec.newMode}",
                    confidence = modeSwitchRec.confidence,
                    modeSwitchRecommendation = modeSwitchRec,
                    urgency = Urgency.NORMAL,
                )
            }
            
            // ─────────────────────────────────────────────────────────────────
            // 3. CHECK FOR SCALE-OUT OPPORTUNITY
            // V5.2: Skip early scale-out if hold time too short (let it run)
            // ─────────────────────────────────────────────────────────────────
            
            if (!isTooEarly) {
                for (rawScaleOutLevel in params.scaleOutAt) {
                    val scaleOutLevel = rawScaleOutLevel * ssiExitPatience6091 * partialMult7455
                    if (currentPnlPct >= scaleOutLevel && position.partialSoldPct < rawScaleOutLevel) {
                        return HoldEvaluation(
                            action = HoldAction.SCALE_OUT,
                            reason = "Scale-out target hit: ${currentPnlPct.toInt()}% >= ${scaleOutLevel.toInt()}% ssiPatience=${"%.2f".format(ssiExitPatience6091)} partialTune×${"%.2f".format(partialMult7455)}",
                            confidence = 40.0,
                            urgency = Urgency.NORMAL,
                        )
                    }
                }
            }
            
            // ─────────────────────────────────────────────────────────────────
            // 4. CHECK FOR ADD-MORE OPPORTUNITY
            // ─────────────────────────────────────────────────────────────────
            
            val diamondHands6091 = position.tradingMode.equals("DIAMOND_HANDS", true) || position.isLongHold
            val canAddMore = isPaperMode || !position.isFullyBuilt || diamondHands6091
            if (canAddMore && currentPnlPct > 3.0 && currentPnlPct < targetProfit6091 * 0.45) {
                // V5.0.6091 — AGI/SSI add-to-winner authority: token is profitable and
                // conviction/momentum is building, including whale/holder-growth runners.
                val whaleBid6091 = ts.meta.whaleSummary.isNotBlank() || ts.meta.velocityScore >= 70.0
                val holderConviction6091 = ts.holderGrowthRate >= 10.0 && (ts.peakHolderCount >= 50 || ts.holderDataResolved)
                val hasGoodMomentum = ts.meta.momScore > 30 && ts.meta.volScore > 25 && !ts.meta.exhaustion
                if ((hasGoodMomentum || whaleBid6091 || holderConviction6091) && holdTimeMinutes > 2) {
                    return HoldEvaluation(
                        action = HoldAction.ADD_MORE,
                        reason = "AGI add-more conviction (pnl=${currentPnlPct.toInt()}%, mom=${ts.meta.momScore.toInt()}, whale=${whaleBid6091}, holders=+${ts.holderGrowthRate.toInt()}%)",
                        confidence = if (diamondHands6091 || whaleBid6091) 60.0 else 42.0,
                        urgency = Urgency.LOW,
                    )
                }
            }
            
            // ─────────────────────────────────────────────────────────────────
            // 5. TIGHTEN STOPS IF IN PROFIT
            // ─────────────────────────────────────────────────────────────────
            
            if (currentPnlPct > targetProfit6091 * 0.7) {
                // V5.0.8420 — a runner lane's give-back never tightens under its floor trail (0.6 x 35 = 21 points cut green runners).
                val tighten8420 = if (RunnerExitProfile7277.isRunnerLane(mode) || RunnerExitProfile7277.isRunnerLane(learningLane8384)) 1.0 else 0.6
                val tighterStop = currentPnlPct - (trailingStopPct6091 * tighten8420)
                return HoldEvaluation(
                    action = HoldAction.HOLD_TIGHTER,
                    reason = "Near target, tightening stop to ${tighterStop.toInt()}%",
                    confidence = 45.0,
                    adjustedStopPct = tighterStop,
                    urgency = Urgency.NORMAL,
                )
            }
            
            // ─────────────────────────────────────────────────────────────────
            // 6. DEFAULT: CONTINUE HOLDING
            // ─────────────────────────────────────────────────────────────────
            
            return HoldEvaluation(
                action = HoldAction.HOLD,
                reason = "Holding: pnl=${currentPnlPct.toInt()}%, target=${targetProfit6091.toInt()}%, time=${holdTimeMinutes}min ssiPatience=${"%.2f".format(ssiExitPatience6091)}",
                confidence = 50.0,
                modeSwitchRecommendation = modeSwitchRec,  // Include even if not acting on it
                urgency = Urgency.NORMAL,
            )
            
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Error evaluating position: ${e.message}")
            return HoldEvaluation(
                action = HoldAction.HOLD,
                reason = "Evaluation error, defaulting to hold",
                confidence = 30.0,
                urgency = Urgency.NORMAL,
            )
        }
        } finally {
            LockDiagnosticsTracker.released("HoldingLogicLayer.evaluatePosition", _hldAcq)
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MODE SWITCH EVALUATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun evaluateModeSwitchOpportunity(
        position: Position,
        ts: TokenState,
        currentPnlPct: Double,
        holdTimeMs: Long,
    ): ModeSwitchRecommendation? {
        val currentMode = position.tradingMode
        val holdMinutes = holdTimeMs / (60 * 1000)
        
        // ─────────────────────────────────────────────────────────────────
        // PUMP_SNIPER → MOMENTUM_SWING
        // If quick pump stabilizes into sustained trend, switch to ride it longer
        // ─────────────────────────────────────────────────────────────────
        if (currentMode == "PUMP_SNIPER") {
            val hasStableTrend = ts.meta.emafanAlignment in listOf("BULL_FAN", "BULL_FLAT")
            val pumpStabilized = holdMinutes > 5 && currentPnlPct in 10.0..40.0
            val goodMomentum = ts.meta.momScore > 35
            
            if (hasStableTrend && pumpStabilized && goodMomentum) {
                return ModeSwitchRecommendation(
                    shouldSwitch = true,
                    newMode = "MOMENTUM_SWING",
                    newModeEmoji = "🌊",
                    reason = "Pump stabilized into trend (${ts.meta.emafanAlignment})",
                    confidence = 42.0,
                    newTargetPct = 80.0,
                    newStopPct = currentPnlPct - 15.0,  // Protect current gains
                )
            }
        }
        
        // ─────────────────────────────────────────────────────────────────
        // Any conviction runner → DIAMOND_HANDS
        // Slow-build, high-liquidity, holder-growing runners can be worth hours/days/weeks.
        // This mode keeps hard safety but avoids short-mode max-hold/scale-out churn.
        // ─────────────────────────────────────────────────────────────────
        if (currentMode !in listOf("DIAMOND_HANDS", "PUMP_DUMP", "ARBITRAGE", "MARKET_MAKER")) {
            val slowBuildRunner6091 = currentPnlPct >= 35.0 && holdMinutes >= 20
            val strongStructure6091 = ts.meta.emafanAlignment in listOf("BULL_FAN", "BULL_FLAT") && ts.meta.volScore >= 45 && !ts.meta.exhaustion
            val holderGrowth6091 = ts.holderGrowthRate >= 15.0 && (ts.peakHolderCount >= 75 || ts.holderDataResolved)
            val liquidEnough6091 = ts.lastLiquidityUsd >= 12_000.0
            val whaleOrConviction6091 = ts.meta.whaleSummary.isNotBlank() || ts.meta.velocityScore >= 70.0 || position.entryScore >= 72.0
            if (slowBuildRunner6091 && strongStructure6091 && holderGrowth6091 && liquidEnough6091 && whaleOrConviction6091) {
                return ModeSwitchRecommendation(
                    shouldSwitch = true,
                    newMode = "DIAMOND_HANDS",
                    newModeEmoji = "💎",
                    reason = "Diamond-hands slow-build runner: pnl=${currentPnlPct.toInt()}% holders=+${ts.holderGrowthRate.toInt()}% liq=$${ts.lastLiquidityUsd.toInt()} whale=${ts.meta.whaleSummary.isNotBlank()}",
                    confidence = 72.0,
                    newTargetPct = 5000.0,
                    newStopPct = currentPnlPct * 0.45,
                )
            }
        }

        // ─────────────────────────────────────────────────────────────────
        // MOONSHOT → LONG_HOLD
        // If moonshot gains significant value and fundamentals are strong
        // ─────────────────────────────────────────────────────────────────
        if (currentMode == "MOONSHOT") {
            val bigGains = currentPnlPct > 100.0
            val strongLiquidity = ts.lastLiquidityUsd > 50000
            val healthyVolume = ts.meta.volScore > 30
            val notPumping = !ts.meta.spikeDetected
            
            if (bigGains && strongLiquidity && healthyVolume && notPumping) {
                return ModeSwitchRecommendation(
                    shouldSwitch = true,
                    newMode = "LONG_HOLD",
                    newModeEmoji = "💎",
                    reason = "Moonshot maturing into conviction hold (liq=$${ts.lastLiquidityUsd.toInt()})",
                    confidence = 45.0,
                    newTargetPct = 500.0,
                    newStopPct = currentPnlPct * 0.6,  // Lock in most of gains
                )
            }
        }
        
        // ─────────────────────────────────────────────────────────────────
        // Any → BLUE_CHIP
        // If token reaches "established" status (high liquidity, stable)
        // ─────────────────────────────────────────────────────────────────
        if (currentMode !in listOf("BLUE_CHIP", "LONG_HOLD")) {
            val isEstablished = ts.lastLiquidityUsd > 10000 && ts.lastMcap > 100000
            val isStable = ts.meta.emafanAlignment == "FLAT" && ts.meta.volScore in 20.0..45.0
            val hasHeldLong = holdMinutes > 60
            
            if (isEstablished && isStable && hasHeldLong) {
                return ModeSwitchRecommendation(
                    shouldSwitch = true,
                    newMode = "BLUE_CHIP",
                    newModeEmoji = "🔵",
                    reason = "Token established (mcap=$${(ts.lastMcap/1000).toInt()}k, liq=$${(ts.lastLiquidityUsd/1000).toInt()}k)",
                    confidence = 35.0,
                    newTargetPct = 100.0,
                    newStopPct = -10.0,
                )
            }
        }
        
        // ─────────────────────────────────────────────────────────────────
        // Underwater positions → LIQUIDATION_HUNTER
        // If position is down but showing recovery signals
        // ─────────────────────────────────────────────────────────────────
        if (currentPnlPct < -10.0 && currentPnlPct > -25.0) {
            val showingRecovery = ts.meta.momScore > 30 && ts.meta.volScore > 50
            val liquidityStable = ts.lastLiquidityUsd > position.entryLiquidityUsd * 0.8
            val notInFreefall = ts.meta.emafanAlignment != "BEAR_FAN"
            
            if (showingRecovery && liquidityStable && notInFreefall) {
                return ModeSwitchRecommendation(
                    shouldSwitch = true,
                    newMode = "LIQUIDATION_HUNTER",
                    newModeEmoji = "🦅",
                    reason = "Recovery signals detected (mom=${ts.meta.momScore.toInt()})",
                    confidence = 45.0,
                    newTargetPct = 20.0,  // Modest target for recovery
                    newStopPct = -35.0,   // Wider stop for recovery attempt
                )
            }
        }
        
        // ─────────────────────────────────────────────────────────────────
        // STANDARD → CYCLIC
        // If price is showing clear cyclic/range-bound pattern
        // ─────────────────────────────────────────────────────────────────
        if (currentMode == "STANDARD") {
            val inRange = ts.meta.rangePct in 5.0..20.0
            val midRange = ts.meta.posInRange in 30.0..70.0
            val notTrending = ts.meta.emafanAlignment == "FLAT"
            
            if (inRange && midRange && notTrending && holdMinutes > 10) {
                return ModeSwitchRecommendation(
                    shouldSwitch = true,
                    newMode = "CYCLIC",
                    newModeEmoji = "♻️",
                    reason = "Range-bound pattern detected (range=${ts.meta.rangePct.toInt()}%)",
                    confidence = 40.0,
                    newTargetPct = ts.meta.rangePct * 0.7,  // Target upper range
                    newStopPct = -(ts.meta.rangePct * 0.5), // Stop at lower range
                )
            }
        }
        
        return null  // No switch recommended
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HELPER FUNCTIONS
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Get hold parameters for a specific mode.
     */
    fun getHoldParams(mode: String): ModeHoldParams {
        val lane = mode.trim().uppercase()
        MODE_PARAMS[lane]?.let { return it }
        // V5.0.8384: named specialist modes must not silently receive STANDARD's four-hour policy.
        // superseded by V5.0.8418 — the silent alias table (EXPRESS -> PUMP_SNIPER 30 min, MANIPULATED -> PUMP_DUMP 15 min,
        // TREASURY / CASHGEN -> MARKET_MAKER 30 min) is replaced by one documented hold per lane (LaneHolds8418).
        val hold8418 = LaneHolds8418.holdFor8418(lane) ?: return MODE_PARAMS["STANDARD"]!!
        val base = MODE_PARAMS.getValue(hold8418.base).copy(maxHoldTimeMs = hold8418.maxHoldMs, trailingStopPct = hold8418.trailPct)
        val mandate = com.lifecyclebot.engine.truth.FieldManual7715.mandateFor(lane)
        // V5.0.8392 — the stop is never inside the lane's round trip (FieldManual7715.stopPct8392: TREASURY / CASHGEN traded a
        // 5 % stop against a 9.28 % measured trip), and a non-runner desk holds at least the 60-min window the Cortex grades
        // (MARKET_MAKER clocked out at 30 min while its coins were labelled +229 % over the hour). Runner mandates keep their
        // own specialist clocks (MICRO_CAP 12 h, PUMP_DUMP 15 min): a wider window there is not evidence, it is a different desk.
        val stop8392 = try { com.lifecyclebot.engine.truth.FieldManual7715.laneStopPct8392(lane) } catch (_: Throwable) { mandate.invalidationPct }
        // superseded by V5.0.8468 — a non-runner desk runs its own sub-trader's clock (LaneHolds8418: CASHGEN 45 min, QUALITY 60 min,
        // BLUECHIP 8 h) and the Cortex grades it on that clock (CortexLabelHygiene8144.horizonMsFor8468); 8392 raised every desk to
        // the grader's 60-minute window (was `if (mandate.runner) base.maxHoldTimeMs else maxOf(base.maxHoldTimeMs,
        // CortexLabelHygiene8144.executableHorizonMs8392(false))`).
        val hold8392 = base.maxHoldTimeMs
        return base.copy(mode = lane, targetProfitPct = mandate.expectedGrossPct,
            stopLossPct = -maxOf(-base.stopLossPct, stop8392), maxHoldTimeMs = hold8392, allowModeSwitch = true)
    }
    
    /**
     * Get all available modes with their parameters.
     */
    fun getAllModeParams(): Map<String, ModeHoldParams> = MODE_PARAMS
    
    /**
     * Check if a position should consider mode switch based on time alone.
     */
    fun shouldCheckModeSwitch(position: Position): Boolean {
        val params = getHoldParams(position.tradingMode)
        return params.allowModeSwitch
    }
    
    /**
     * Get recommended initial mode based on token characteristics.
     */
    fun recommendInitialMode(
        liquidity: Double,
        mcap: Double,
        age: Long,
        volScore: Double,
        source: String,
    ): String {
        return when {
            // Named-wallet/social shark alpha
            source.contains("INSIDER", ignoreCase = true) || source.contains("SHARK", ignoreCase = true) -> "INSIDER_SHARK"

            // Ultra new token
            age < 5 * 60 * 1000 && source.contains("PUMP", ignoreCase = true) -> "PRESALE_SNIPE"
            age < 10 * 60 * 1000 && volScore > 80 -> "PUMP_SNIPER"
            
            // Micro cap plays
            mcap < 5000 && liquidity < 2000 -> "MICRO_CAP"
            
            // Dormant revivals
            volScore > 70 && source.contains("SLEEPER", ignoreCase = true) -> "SLEEPER"
            
            // Recovery plays
            source.contains("REVIVAL", ignoreCase = true) -> "REVIVAL"
            
            // First-ride conviction tokens. V5.0.6091: DIAMOND_HANDS catches early
            // low/mid-cap rides before they are obvious, then uses top-capture exits.
            age in (10L * 60 * 1000)..(14L * 24 * 60 * 60 * 1000) && mcap in 10_000.0..250_000.0 && liquidity >= 3_000.0 && volScore >= 45.0 -> "DIAMOND_HANDS"
            liquidity > 15000 && mcap > 75000 && volScore >= 55.0 -> "DIAMOND_HANDS"
            liquidity > 5000 && mcap > 50000 -> "BLUE_CHIP"
            liquidity > 10000 -> "LONG_HOLD"
            
            // Trending with momentum
            volScore > 30 -> "MOMENTUM_SWING"
            
            // Default
            else -> "STANDARD"
        }
    }
    
    /**
     * Get emoji for a trading mode.
     */
    fun getModeEmoji(mode: String): String {
        return when (mode) {
            "STANDARD" -> "📈"
            "MOONSHOT" -> "🚀"
            "PUMP_SNIPER" -> "🔫"
            "COPY_TRADE" -> "🦊"
            "LONG_HOLD" -> "💎"
            "DIAMOND_HANDS" -> "💎"
            "BLUE_CHIP" -> "🔵"
            "CYCLIC" -> "♻️"
            "SLEEPER" -> "💤"
            "NICHE" -> "🧬"
            "PRESALE_SNIPE" -> "🎯"
            "ARBITRAGE" -> "⚡"
            "MOMENTUM_SWING" -> "🌊"
            "MICRO_CAP" -> "🔬"
            "REVIVAL" -> "🔥"
            "WHALE_FOLLOW" -> "🐋"
            "INSIDER_SHARK" -> "🦈"
            "PUMP_DUMP" -> "💣"
            "MARKET_MAKER" -> "🏛️"
            "LIQUIDATION_HUNTER" -> "🦅"
            else -> "📈"
        }
    }
    
    /**
     * V5.2: Map trading mode to layer name for FluidLearningAI hold times.
     * This ensures fluid hold parameters are correctly applied per layer type.
     */
    internal fun getLayerFromMode(mode: String): String {
        // The entry owner uses canonical lane names, while this reader previously understood mostly old mode names.
        // Select the existing fluid family through the named lane's documented base table. QUALITY intentionally
        // retains its V3 fluid family even though its separate scale-out table borrows BLUE_CHIP.
        val lane = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.desk8392(mode)
        val base = if (lane == "QUALITY") lane else LaneHolds8418.holdFor8418(lane)?.base ?: lane
        return when (com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.desk8392(base)) {
            // Treasury layer modes
            "TREASURY", "SCALP", "MARKET_MAKER", "ARBITRAGE" -> "TREASURY"
            
            // ShitCoin layer modes
            "SHITCOIN", "EXPRESS", "MANIPULATED", "PROJECT_SNIPER", "MICRO", "PUMP_SNIPER", "PUMP_DUMP" -> "SHITCOIN"
            
            // V3/Quality layer modes
            "QUALITY", "CORE", "DIP_HUNTER", "STANDARD", "MOMENTUM_SWING", "REVIVAL", "CYCLIC", "NICHE",
            "COPYTRADE", "WHALE_FOLLOW", "INSIDER_SHARK", "LIQUIDATION_HUNTER" -> "V3"
            
            // Blue Chip layer modes  
            "BLUECHIP", "LONG_HOLD", "DIAMOND_HANDS", "SLEEPER" -> "BLUECHIP"
            
            // Moonshot layer modes
            "MOONSHOT", "MOONSHOT_ORBITAL", "MOONSHOT_LUNAR", 
            "MOONSHOT_MARS", "MOONSHOT_JUPITER" -> "MOONSHOT"
            
            // Default to V3 for unknown modes
            else -> "V3"
        }
    }
}
