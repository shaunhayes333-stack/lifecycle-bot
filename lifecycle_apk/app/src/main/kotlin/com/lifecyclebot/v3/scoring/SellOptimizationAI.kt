package com.lifecyclebot.v3.scoring

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ErrorLogger
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * SellOptimizationAI - Layer 24: Intelligent Exit Strategy
 * 
 * PROBLEM: "400% runs and nothing gained" - Bot watches massive gains evaporate
 * because it doesn't know when/how to take profits.
 * 
 * SOLUTION: Multi-strategy exit optimization that:
 *   1. Takes profits progressively (chunk selling)
 *   2. Detects momentum exhaustion before reversals
 *   3. Learns from historical trade outcomes
 *   4. Adapts exit strategy based on token characteristics
 *   5. Uses FLUID thresholds that tighten with learning
 * 
 * PHILOSOPHY:
 *   Bootstrap (0 trades): AGGRESSIVE profit taking - secure gains early
 *   Mature (500+ trades): Can let winners run when patterns support it
 * 
 * EXIT STRATEGIES:
 *   - CHUNK_SELL: Sell portions at profit milestones (25%, 50%, etc.)
 *   - TRAILING_LOCK: Lock in % of peak gains with trailing stops
 *   - MOMENTUM_EXIT: Exit when buy pressure/volume fades
 *   - WHALE_FOLLOW: Exit when whales start dumping
 *   - TIME_DECAY: Increasing urgency to exit as hold time grows
 *   - LEARNED_PATTERN: Exit based on similar historical outcomes
 */
object SellOptimizationAI {
    
    private const val TAG = "SellOptimizationAI"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LEARNING DATA STRUCTURES
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Track outcomes by exit strategy to learn what works
    data class ExitOutcome(
        val strategy: ExitStrategy,
        val entryPnlPct: Double,      // P&L when exit was triggered
        val finalPnlPct: Double,      // What it would have been if held longer
        val wasOptimal: Boolean,      // Did we exit at right time?
        val tokenType: String,        // MEME, MIDCAP, etc.
        val holdTimeMinutes: Int,
        val timestamp: Long = System.currentTimeMillis()
    )
    
    private val exitHistory = ConcurrentHashMap<ExitStrategy, MutableList<ExitOutcome>>()
    private val strategyWinRates = ConcurrentHashMap<ExitStrategy, Double>()
    
    // Active position tracking for chunk selling
    data class PositionState(
        val mint: String,
        val entryPrice: Double,
        val entryTime: Long,
        val originalSizeSol: Double,
        var remainingSizeSol: Double,
        var peakPnlPct: Double = 0.0,
        var chunksSold: Int = 0,
        var lastChunkPnl: Double = 0.0,
        var lockedProfitSol: Double = 0.0,
        val canonicalPositionId8527: String = "",
        val mode8527: String = "",
        val discretionaryTaken: Boolean = false,
    )
    
    private val activePositions = ConcurrentHashMap<String, PositionState>()
    
    // ═══════════════════════════════════════════════════════════════════════════
    // EXIT STRATEGIES
    // ═══════════════════════════════════════════════════════════════════════════
    
    enum class ExitStrategy(val label: String, val emoji: String) {
        HOLD("Hold", "⏳"),
        CHUNK_25("Chunk 25%", "📊"),
        CHUNK_50("Chunk 50%", "📊"),
        CHUNK_75("Chunk 75%", "📊"),
        FULL_EXIT("Full Exit", "🏁"),
        TRAILING_LOCK("Trailing Lock", "🔒"),
        MOMENTUM_EXIT("Momentum Exit", "📉"),
        WHALE_EXIT("Whale Exit", "🐋"),
        TIME_DECAY_EXIT("Time Decay", "⏰"),
        STOP_LOSS("Stop Loss", "🛑"),
        LEARNED_EXIT("Learned Pattern", "🧠"),
    }
    
    enum class ExitUrgency(val multiplier: Double) {
        NONE(0.0),
        LOW(0.25),
        MEDIUM(0.5),
        HIGH(0.75),
        CRITICAL(1.0),
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // FLUID THRESHOLDS
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Chunk sell thresholds (when to sell portions)
    // Bootstrap: Take profits early and often
    // Mature: Can let winners run more
    
    private fun getChunk1Threshold(): Double = FluidLearningAI.lerp(15.0, 50.0)   // 15% → 50%
    private fun getChunk2Threshold(): Double = FluidLearningAI.lerp(30.0, 100.0)  // 30% → 100%
    private fun getChunk3Threshold(): Double = FluidLearningAI.lerp(50.0, 200.0)  // 50% → 200%
    private fun getFullExitThreshold(): Double = FluidLearningAI.lerp(75.0, 300.0) // 75% → 300%
    
    // Chunk sizes (what % of position to sell at each level)
    private fun getChunk1Size(): Double = FluidLearningAI.lerp(0.30, 0.20)  // 30% → 20%
    private fun getChunk2Size(): Double = FluidLearningAI.lerp(0.30, 0.25)  // 30% → 25%
    private fun getChunk3Size(): Double = FluidLearningAI.lerp(0.25, 0.25)  // 25% → 25%
    // Remaining auto-exits at full threshold or stop
    
    // Trailing lock - how much of peak gains to protect
    private fun getTrailingLockPct(): Double = FluidLearningAI.lerp(0.50, 0.70)  // Lock 50% → 70% of peak
    
    // Momentum thresholds
    private fun getMomentumExitThreshold(): Double = FluidLearningAI.lerp(35.0, 25.0)  // Exit if buy% < 35% → 25%
    
    // Time decay - max hold before urgency increases
    private fun getMaxHoldMinutes(): Int = FluidLearningAI.lerp(15.0, 45.0).toInt()  // 15 → 45 min
    
    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION TRACKING
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Register a new position for tracking.
     *
     * V5.9.137 — SAFE to call more than once for the same mint. If a stale
     * PositionState from a previously-closed trade is still hanging around
     * (the bot didn't call closePosition, or it re-entered the same mint
     * quickly), the old state WOULD cause ghost chunksSold / peakPnlPct
     * and break every exit decision. We now reset on each open.
     */
    fun registerPosition(mint: String, entryPrice: Double, sizeSol: Double) {
        activePositions[mint] = PositionState(
            mint = mint,
            entryPrice = entryPrice,
            entryTime = System.currentTimeMillis(),
            originalSizeSol = sizeSol,
            remainingSizeSol = sizeSol,
        )
        ErrorLogger.info(TAG, "📍 POSITION REGISTERED: $mint | size=${sizeSol}SOL | entry=$entryPrice")
    }
    
    /**
     * Update position after a chunk sell.
     */
    /** V5.0.8527 — chunk economics come from the exact applied canonical slice, never mark x requested share. */
    fun partialProjection8527(ts: TokenState, chunk: Boolean = true):
        (com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?) -> Boolean {
        return com.lifecyclebot.engine.truth.NativePartialProjection8527.capture8527(
            activePositions, ts, { it.mode8527 == "paper" }, { pos, receipt ->
                pos.copy(remainingSizeSol = receipt.remainingCostSol,
                    chunksSold = if (chunk) pos.chunksSold + 1 else pos.chunksSold,
                    discretionaryTaken = pos.discretionaryTaken || !chunk,
                    lastChunkPnl = if (chunk) receipt.realizedPnlPct else pos.lastChunkPnl,
                    lockedProfitSol = pos.lockedProfitSol + receipt.realizedPnlSol)
            },
        )
    }


    
    /**
     * Remove position after full exit.
     */
    fun closePosition(mint: String, finalPnlPct: Double,
                      canonicalSlice8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527? = null) {
        val pos = activePositions[mint] ?: return
        if (canonicalSlice8527 != null && (!canonicalSlice8527.terminal ||
            pos.canonicalPositionId8527 != canonicalSlice8527.positionId || pos.mode8527 != canonicalSlice8527.mode)) return
        if (!activePositions.remove(mint, pos)) return
        ErrorLogger.info(TAG, "🏁 POSITION CLOSED: $mint | " +
            "chunks=${pos.chunksSold} | locked=${pos.lockedProfitSol}SOL | final=${finalPnlPct.toInt()}%")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CORE EVALUATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class SellSignal(
        val strategy: ExitStrategy,
        val urgency: ExitUrgency,
        val sellPct: Double,           // What % of remaining position to sell (0-100)
        val reason: String,
        val confidence: Int,           // 0-100
        val signals: List<String>,     // Contributing factors
        val peakPnlPct: Double,
        val currentPnlPct: Double,
        val lockedProfitSol: Double,
        val suggestedStopLoss: Double? = null,  // Updated stop loss suggestion
    )
    
    /**
     * Evaluate a position for exit optimization.
     *
     * @param ts Current token state
     * @param currentPnlPct Current P&L percentage
     * @param holdTimeMinutes How long position has been held
     * @param entryPrice Original entry price
     * @param positionSizeSol V5.9.137 — REAL position cost in SOL. Used as a
     *        last-resort init value if registerPosition was never called for
     *        this mint (so chunk-sell sizing is not based on a fake 0.1◎).
     * @return SellSignal with recommended action
     */
    fun evaluate(
        ts: TokenState,
        currentPnlPct: Double,
        holdTimeMinutes: Int,
        entryPrice: Double,
        positionSizeSol: Double = 0.0,
    ): SellSignal {
        val mint = ts.mint
        val signals = mutableListOf<String>()
        var totalUrgency = 0.0
        var recommendedStrategy = ExitStrategy.HOLD
        var sellPct = 0.0

        // Get or create position state.
        // V5.9.137 — if registerPosition was skipped (or a prior trade rotted
        // in the map and was never closed) we used to drop in a dummy 0.1◎
        // PositionState. That meant pos.remainingSizeSol went NEGATIVE after
        // the first real chunk sell and the chunk-sell branch then got
        // permanently gated off ("remainingSizeSol > 0" = false). Every real
        // position silently turned into a HOLD-only monster. Now we use the
        // canonical remaining basis. Exact canonical identity + mode now distinguish re-entry;
        // elapsed minutes and a falling peak are not evidence that this is the same lot.
        val canonical8527 = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.capture8527(ts)
        val mode8527 = if (ts.position.isPaperPosition) "paper" else "live"
        val identity8527 = canonical8527?.positionId ?: ts.position.positionId
        val incomingEntryTime = canonical8527?.openedAtMs ?: ts.position.entryTime
        val pos = activePositions.compute(mint) { _, existing ->
            val realSize = canonical8527?.let { (it.entryCostSol - it.soldCostBasisSol).coerceAtLeast(0.0) }
                ?: positionSizeSol.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            if (existing == null) {
                PositionState(
                    mint = mint,
                    entryPrice = entryPrice,
                    entryTime = incomingEntryTime,
                    originalSizeSol = canonical8527?.entryCostSol ?: realSize,
                    remainingSizeSol = realSize,
                    canonicalPositionId8527 = identity8527, mode8527 = mode8527,
                )
            } else {
                // A new canonical lot or account starts a fresh chunk projection immediately.
                val looksLikeReentry = existing.canonicalPositionId8527 != identity8527 ||
                    existing.mode8527 != mode8527 || existing.entryTime != incomingEntryTime
                if (looksLikeReentry) {
                    PositionState(
                        mint = mint,
                        entryPrice = entryPrice,
                        entryTime = incomingEntryTime,
                        originalSizeSol = canonical8527?.entryCostSol ?: realSize,
                        remainingSizeSol = realSize,
                        canonicalPositionId8527 = identity8527, mode8527 = mode8527,
                    )
                } else {
                    // Heal silently: if remaining ever went non-positive due to
                    // the old 0.1◎ fallback bug, reset to true size without
                    // wiping peakPnlPct / chunksSold.
                    if (existing.remainingSizeSol <= 0.0 && realSize > 0.0) {
                        existing.copy(
                            originalSizeSol = canonical8527?.entryCostSol ?: realSize,
                            remainingSizeSol = realSize
                        )
                    } else existing
                }
            }
        }!!
        
        // Update peak P&L
        if (currentPnlPct > pos.peakPnlPct) {
            pos.peakPnlPct = currentPnlPct
        }
        
        
        // ─────────────────────────────────────────────────────────────────────
        // SIGNAL 1: STOP LOSS CHECK (Always highest priority)
        // ─────────────────────────────────────────────────────────────────────
        // V5.0.9981 (R514) — a live position's stop is the coin's own line (CoinExit9452: minus its own R), never one learned width
        // for every coin. FUSE (MOONSHOT, 5.0.9973 live) was sold by "Stop loss triggered at -7%", this width, and closed -10.1 %.
        // With no state for the lot the live stop is CoinExit9452's, the scheduler's latched stop and the catastrophe backstop. Paper keeps its own (R279).
        val live9981 = !ts.position.isPaperPosition
        val stopLossPct = if (live9981) (com.lifecyclebot.engine.CoinExit9452.ownStop9981(ts) ?: Double.NEGATIVE_INFINITY)
            else FluidLearningAI.lerp(-6.0, -10.0)  // V5.9.197: Bootstrap SL tightened -8%→-6% to protect win rate
        if (currentPnlPct <= stopLossPct) {
            signals.add("🛑 STOP LOSS: ${currentPnlPct.toInt()}% <= ${stopLossPct.toInt()}%")
            return SellSignal(
                strategy = ExitStrategy.STOP_LOSS,
                urgency = ExitUrgency.CRITICAL,
                sellPct = 100.0,
                reason = if (live9981) "Stop loss at the coin's own line ${"%.1f".format(stopLossPct)}%: ${currentPnlPct.toInt()}%"
                    else "Stop loss triggered at ${currentPnlPct.toInt()}%",
                confidence = 100,
                signals = signals,
                peakPnlPct = pos.peakPnlPct,
                currentPnlPct = currentPnlPct,
                lockedProfitSol = pos.lockedProfitSol,
            )
        }
        
        // ─────────────────────────────────────────────────────────────────────
        // SIGNAL 2: TRAILING LOCK (Protect gains from peak)
        // ─────────────────────────────────────────────────────────────────────
        // V5.0.9981 (R514) — a live position's trail is the coin's own line (CoinExit9452.ownTrail9974: its peak less its own R)
        val ownTrail9981 = if (live9981) com.lifecyclebot.engine.CoinExit9452.ownTrail9974(ts) else null
        if (live9981 && ownTrail9981 != null && currentPnlPct <= ownTrail9981) {
            signals.add("🔒 TRAILING LOCK: own line ${"%.1f".format(ownTrail9981)}% → now=${currentPnlPct.toInt()}%")
            totalUrgency += 0.8
            recommendedStrategy = ExitStrategy.TRAILING_LOCK
            sellPct = 100.0
        } else if (!live9981 && pos.peakPnlPct > 20) {  // Only if we've seen decent gains
            val lockPct = getTrailingLockPct()
            val drawdownFromPeak = pos.peakPnlPct - currentPnlPct
            val maxDrawdown = pos.peakPnlPct * (1 - lockPct)
            
            if (drawdownFromPeak > maxDrawdown && currentPnlPct > 0) {
                signals.add("🔒 TRAILING LOCK: peak=${pos.peakPnlPct.toInt()}% → now=${currentPnlPct.toInt()}% (lost ${drawdownFromPeak.toInt()}%)")
                totalUrgency += 0.8
                recommendedStrategy = ExitStrategy.TRAILING_LOCK
                sellPct = 100.0  // Exit fully to protect remaining gains
            }
        }
        
        // ─────────────────────────────────────────────────────────────────────
        // SIGNAL 3: CHUNK SELLING (Progressive profit taking)
        // ─────────────────────────────────────────────────────────────────────
        if (recommendedStrategy == ExitStrategy.HOLD && currentPnlPct > 0 && pos.remainingSizeSol > 0) {
            val chunk1 = getChunk1Threshold()
            val chunk2 = getChunk2Threshold()
            val chunk3 = getChunk3Threshold()
            val fullExit = getFullExitThreshold()
            
            when {
                currentPnlPct >= fullExit && pos.chunksSold >= 2 -> {
                    signals.add("🏁 FULL EXIT: ${currentPnlPct.toInt()}% >= ${fullExit.toInt()}% (chunks=${pos.chunksSold})")
                    recommendedStrategy = ExitStrategy.FULL_EXIT
                    sellPct = 100.0
                    totalUrgency += 0.9
                }
                currentPnlPct >= chunk3 && pos.chunksSold < 3 -> {
                    signals.add("📊 CHUNK 3: ${currentPnlPct.toInt()}% >= ${chunk3.toInt()}%")
                    recommendedStrategy = ExitStrategy.CHUNK_75
                    sellPct = getChunk3Size() * 100
                    totalUrgency += 0.6
                }
                currentPnlPct >= chunk2 && pos.chunksSold < 2 -> {
                    signals.add("📊 CHUNK 2: ${currentPnlPct.toInt()}% >= ${chunk2.toInt()}%")
                    recommendedStrategy = ExitStrategy.CHUNK_50
                    sellPct = getChunk2Size() * 100
                    totalUrgency += 0.5
                }
                currentPnlPct >= chunk1 && pos.chunksSold < 1 -> {
                    signals.add("📊 CHUNK 1: ${currentPnlPct.toInt()}% >= ${chunk1.toInt()}%")
                    recommendedStrategy = ExitStrategy.CHUNK_25
                    sellPct = getChunk1Size() * 100
                    totalUrgency += 0.4
                }
            }
        }
        
        // ─────────────────────────────────────────────────────────────────────
        // SIGNAL 4: MOMENTUM EXHAUSTION
        // Calculate buy pressure from recent candles (buysH1 vs total)
        // ─────────────────────────────────────────────────────────────────────
        // Only the ten most recent real observations are relevant. A missing
        // trade count does not indicate selling, and a synthetic bar has no flow.
        val hist = ts.history.takeLast(10).filter { !it.synthetic && it.buysH1 >= 0 && it.sellsH1 >= 0 }
        val buyPressure = if (hist.size >= 3 && hist.last().ts >= incomingEntryTime) {
            // These are rolling H1 snapshots. A repeated snapshot is not another hour of trades.
            val totalBuys = hist.last().buysH1.coerceAtLeast(0).toLong()
            val totalSells = hist.last().sellsH1.coerceAtLeast(0).toLong()
            if (totalBuys + totalSells > 0) {
                (totalBuys.toDouble() / (totalBuys + totalSells)) * 100
            } else 50.0
        } else 50.0
        
        val momentumThreshold = getMomentumExitThreshold()
        
        if (buyPressure < momentumThreshold && currentPnlPct > 5) {
            signals.add("📉 MOMENTUM FADE: buy%=${buyPressure.toInt()} < ${momentumThreshold.toInt()}%")
            totalUrgency += 0.5
            if (recommendedStrategy == ExitStrategy.HOLD) {
                recommendedStrategy = ExitStrategy.MOMENTUM_EXIT
                sellPct = 50.0  // Sell half on momentum fade
            }
        }
        
        // Volume dying check
        if (hist.size >= 10) {
            val recentVol = hist.takeLast(5).sumOf { it.volumeH1 } / 5.0
            val priorVol = hist.takeLast(10).take(5).sumOf { it.volumeH1 } / 5.0
            if (priorVol > 0 && recentVol < priorVol * 0.3 && currentPnlPct > 10) {
                signals.add("📉 VOLUME DYING: recent=${recentVol.toInt()} vs prior=${priorVol.toInt()}")
                totalUrgency += 0.4
            }
        }
        
        // ─────────────────────────────────────────────────────────────────────
        // SIGNAL 5: WHALE DETECTION (Big sells happening)
        // Use sellsH1 vs buysH1 ratio as proxy for sell pressure
        // ─────────────────────────────────────────────────────────────────────
        if (hist.size >= 5) {
            val recentCandles = hist.takeLast(5)
            // Detect heavy selling: sells > 2x buys AND significant volume
            val bigSellCandles = recentCandles.filter { candle ->
                candle.ts >= incomingEntryTime && candle.sellsH1 > candle.buysH1 * 2L &&
                    candle.volumeH1.isFinite() && candle.volumeH1 > 5000
            }.distinctBy { it.ts }.distinctBy { it.sellsH1 }.size
            if (bigSellCandles >= 2 && currentPnlPct > 0) {
                signals.add("🐋 WHALE SELLING: $bigSellCandles heavy sell candles in last 5")
                totalUrgency += 0.6
                if (recommendedStrategy == ExitStrategy.HOLD || recommendedStrategy == ExitStrategy.MOMENTUM_EXIT) {
                    recommendedStrategy = ExitStrategy.WHALE_EXIT
                    sellPct = kotlin.math.max(sellPct, 75.0)
                }
            }
        }
        
        // ─────────────────────────────────────────────────────────────────────
        // SIGNAL 6: TIME DECAY (Holding too long increases risk)
        // ─────────────────────────────────────────────────────────────────────
        val maxHold = getMaxHoldMinutes()
        if (holdTimeMinutes > maxHold) {
            val overtimeRatio = (holdTimeMinutes - maxHold).toDouble() / maxHold
            val timeUrgency = (overtimeRatio * 0.5).coerceAtMost(0.5)
            signals.add("⏰ TIME DECAY: held ${holdTimeMinutes}min > ${maxHold}min max")
            totalUrgency += timeUrgency
            
            if (currentPnlPct > 5 && recommendedStrategy == ExitStrategy.HOLD) {
                recommendedStrategy = ExitStrategy.TIME_DECAY_EXIT
                sellPct = 50.0
            }
        }
        
        // ─────────────────────────────────────────────────────────────────────
        // A pooled average winner or hold duration must never promote a
        // medium-urgency suggestion to a live exit on an unrelated token.
        // FINAL DECISION
        // ─────────────────────────────────────────────────────────────────────
        val urgency = when {
            totalUrgency >= 0.9 -> ExitUrgency.CRITICAL
            totalUrgency >= 0.7 -> ExitUrgency.HIGH
            totalUrgency >= 0.4 -> ExitUrgency.MEDIUM
            totalUrgency >= 0.2 -> ExitUrgency.LOW
            else -> ExitUrgency.NONE
        }
        
        // A standing pressure signal is not a ladder. Do not halve the same
        // holding every cycle. A recovered, already-partial lot lacks a safe
        // attribution for that earlier slice. Protective full exits still pass.
        if (sellPct > 0.0 && sellPct < 100.0 && !chunk9490(recommendedStrategy) &&
            (pos.discretionaryTaken || ts.position.partialSoldPct > 0.0 ||
                (canonical8527?.soldCostBasisSol ?: 0.0) > 0.0)) {
            sellPct = 0.0
            recommendedStrategy = ExitStrategy.HOLD
        }

        val confidence = ((totalUrgency / 2.0) * 100).toInt().coerceIn(0, 100)
        
        // Calculate suggested stop loss (tighten as profits grow)
        val suggestedStop = when {
            currentPnlPct > 100 -> currentPnlPct * 0.7  // Lock 70% of 100%+ gains
            currentPnlPct > 50 -> currentPnlPct * 0.6   // Lock 60% of 50%+ gains
            currentPnlPct > 20 -> currentPnlPct * 0.5   // Lock 50% of 20%+ gains
            currentPnlPct > 10 -> 5.0                    // Move stop to +5%
            currentPnlPct > 5 -> 0.0                     // Move stop to breakeven
            else -> null
        }
        
        // Log decision
        if (recommendedStrategy != ExitStrategy.HOLD) {
            ErrorLogger.info(TAG, "🎯 ${ts.symbol} | ${recommendedStrategy.emoji} ${recommendedStrategy.label} | " +
                "sell=${sellPct.toInt()}% | pnl=${currentPnlPct.toInt()}% | peak=${pos.peakPnlPct.toInt()}% | " +
                "urgency=${urgency.name}")
        }
        
        return SellSignal(
            strategy = recommendedStrategy,
            urgency = urgency,
            sellPct = sellPct,
            reason = signals.firstOrNull() ?: "Holding",
            confidence = confidence,
            signals = signals,
            peakPnlPct = pos.peakPnlPct,
            currentPnlPct = currentPnlPct,
            lockedProfitSol = pos.lockedProfitSol,
            suggestedStopLoss = suggestedStop,
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // The fraction controls quantity. Urgency controls dispatch only.
    // Ignore invalid fractions and retain the old admission rule for soft exits.
    internal fun dispatchFraction9490(strategy: ExitStrategy, urgency: ExitUrgency, pct: Double): Double {
        if (!pct.isFinite() || pct <= 0.0 || pct > 100.0 || urgency == ExitUrgency.NONE ||
            strategy == ExitStrategy.HOLD) return 0.0
        if (!chunk9490(strategy) && urgency != ExitUrgency.HIGH && urgency != ExitUrgency.CRITICAL) return 0.0
        return pct / 100.0
    }

    internal fun chunk9490(strategy: ExitStrategy) = strategy == ExitStrategy.CHUNK_25 ||
        strategy == ExitStrategy.CHUNK_50 || strategy == ExitStrategy.CHUNK_75

    // RECORD OUTCOMES FOR LEARNING
    // ═══════════════════════════════════════════════════════════════════════════
    
    /** V5.0.7884 — pure: the exit strategy a close reason belongs to (moved from Executor.recordTrade). */
    fun strategyForReason7884(reason: String): ExitStrategy {
        val r = reason.lowercase()
        return when {
            "rug" in r || "catastroph" in r || "hard_stop" in r || "hard_floor" in r -> ExitStrategy.STOP_LOSS
            "trail" in r || "profit_lock" in r || "green_floor" in r -> ExitStrategy.TRAILING_LOCK
            "time_stop" in r -> ExitStrategy.TIME_DECAY_EXIT
            "stop" in r || "risk" in r -> ExitStrategy.STOP_LOSS
            "runner" in r -> ExitStrategy.TRAILING_LOCK
            "time" in r || "stale" in r || "maxhold" in r -> ExitStrategy.TIME_DECAY_EXIT
            "whale" in r -> ExitStrategy.WHALE_EXIT
            "learn" in r || "fluid" in r -> ExitStrategy.LEARNED_EXIT
            "momentum" in r || "take_profit" in r || "sweep" in r -> ExitStrategy.MOMENTUM_EXIT
            else -> ExitStrategy.FULL_EXIT
        }
    }

    /**
     * Record the outcome of an exit for future learning.
     */
    @Synchronized
    fun recordExitOutcome(
        strategy: ExitStrategy,
        exitPnlPct: Double,
        wouldHaveBeen: Double,  // Later marked estimate, not a confirmed sale
        tokenType: String,
        holdTimeMinutes: Int,
    ) {
        if (!exitPnlPct.isFinite() || !wouldHaveBeen.isFinite()) return
        val wasOptimal = wouldHaveBeen < exitPnlPct
        
        val outcome = ExitOutcome(
            strategy = strategy,
            entryPnlPct = exitPnlPct,
            finalPnlPct = wouldHaveBeen,
            wasOptimal = wasOptimal,
            tokenType = tokenType,
            holdTimeMinutes = holdTimeMinutes,
        )
        
        // Keep exactly the same 200 comparisons that survive a restart.
        val outcomes = exitHistory.getOrPut(strategy) { mutableListOf() }
        if (outcomes.size == 200) outcomes.removeAt(0)
        outcomes.add(outcome)
        val winRate = outcomes.count { it.wasOptimal }.toDouble() / outcomes.size * 100
        strategyWinRates[strategy] = winRate
        
        ErrorLogger.debug(TAG, "📚 LEARNED: ${strategy.label} | " +
            "exit=${exitPnlPct.toInt()}% vs would=${wouldHaveBeen.toInt()}% | " +
            "optimal=$wasOptimal | winRate=${winRate.toInt()}%")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATUS & UI
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class SellOptState(
        val activePositions: Int,
        val totalLockedProfit: Double,
        val learningProgress: Int,
        val chunk1Threshold: Int,
        val chunk2Threshold: Int,
        val chunk3Threshold: Int,
        val trailingLockPct: Int,
        val maxHoldMinutes: Int,
        val strategyStats: Map<String, Int>,  // Strategy name → win rate
    )
    
    fun getState(): SellOptState {
        val totalLocked = activePositions.values.sumOf { it.lockedProfitSol }
        val stats = strategyWinRates.mapKeys { it.key.label }.mapValues { it.value.toInt() }
        
        return SellOptState(
            activePositions = activePositions.size,
            totalLockedProfit = totalLocked,
            learningProgress = (FluidLearningAI.getLearningProgress() * 100).toInt(),
            chunk1Threshold = getChunk1Threshold().toInt(),
            chunk2Threshold = getChunk2Threshold().toInt(),
            chunk3Threshold = getChunk3Threshold().toInt(),
            trailingLockPct = (getTrailingLockPct() * 100).toInt(),
            maxHoldMinutes = getMaxHoldMinutes(),
            strategyStats = stats,
        )
    }
    
    fun getSummary(): String {
        val state = getState()
        return buildString {
            append("🎯 SELL OPT AI: ${state.learningProgress}% learned | ")
            append("Chunks: ${state.chunk1Threshold}%/${state.chunk2Threshold}%/${state.chunk3Threshold}% | ")
            append("Lock: ${state.trailingLockPct}% of peak | ")
            append("MaxHold: ${state.maxHoldMinutes}min | ")
            append("Positions: ${state.activePositions} | ")
            append("Locked: ${state.totalLockedProfit.let { "%.3f".format(it) }}SOL")
        }
    }

    @Synchronized
    fun exportState(): String = try {
        val root = JSONObject()
        val hist = JSONObject()
        exitHistory.forEach { (strategy, outcomes) ->
            val arr = JSONArray()
            outcomes.takeLast(200).forEach { o ->
                arr.put(JSONObject()
                    .put("entryPnlPct", o.entryPnlPct)
                    .put("finalPnlPct", o.finalPnlPct)
                    .put("wasOptimal", o.wasOptimal)
                    .put("tokenType", o.tokenType)
                    .put("holdTimeMinutes", o.holdTimeMinutes)
                    .put("timestamp", o.timestamp))
            }
            hist.put(strategy.name, arr)
        }
        val rates = JSONObject()
        strategyWinRates.forEach { (strategy, wr) -> rates.put(strategy.name, wr) }
        root.put("exitHistory", hist)
        root.put("strategyWinRates", rates)
        root.toString()
    } catch (_: Throwable) { "{}" }

    @Synchronized
    fun importState(json: String) {
        try {
            val root = JSONObject(json)
            exitHistory.clear(); strategyWinRates.clear()
            val hist = root.optJSONObject("exitHistory") ?: JSONObject()
            ExitStrategy.values().forEach { strategy ->
                val arr = hist.optJSONArray(strategy.name) ?: return@forEach
                val list = mutableListOf<ExitOutcome>()
                for (i in (arr.length() - 200).coerceAtLeast(0) until arr.length()) {
                    val o = arr.optJSONObject(i)
                    if (o == null) continue
                    val realized = o.optDouble("entryPnlPct", Double.NaN)
                    val later = o.optDouble("finalPnlPct", Double.NaN)
                    if (!realized.isFinite() || !later.isFinite()) continue
                    list.add(ExitOutcome(
                        strategy = strategy,
                        entryPnlPct = realized,
                        finalPnlPct = later,
                        wasOptimal = later < realized,
                        tokenType = o.optString("tokenType", "STANDARD"),
                        holdTimeMinutes = o.optInt("holdTimeMinutes", 0),
                        timestamp = o.optLong("timestamp", System.currentTimeMillis()),
                    ))
                }
                if (list.isNotEmpty()) {
                    exitHistory[strategy] = list
                    strategyWinRates[strategy] = list.count { it.wasOptimal } * 100.0 / list.size
                }
            }
        } catch (_: Throwable) {}
    }

}
