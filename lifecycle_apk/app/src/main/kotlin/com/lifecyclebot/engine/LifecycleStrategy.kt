package com.lifecyclebot.engine

import com.lifecyclebot.data.*
import com.lifecyclebot.util.*
import com.lifecyclebot.engine.BondingCurveTracker
import com.lifecyclebot.engine.WhaleDetector
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521.Frame8521

/**
 * LifecycleStrategy v4 — Chart-Tuned
 * ════════════════════════════════════════════════════════════════════
 *
 * SIGNAL SEMANTICS (Standardized):
 * ────────────────────────────────
 *   "BUY"   → Open a new position (only when no position exists)
 *   "EXIT"  → Close an existing position (only when position is open)
 *   "WAIT"  → Do nothing / hold current state
 *
 * Note: "SELL" is deprecated, use "EXIT" for closing positions.
 *
 * Changes vs v3 (driven by live chart analysis):
 *
 * 1. EMA FAN SCORING in calcHoldExtension
 *    Charts like MOONDO (+6960%) and Optimistic (+10590%) show EMA5 > EMA10 > EMA20
 *    fanned upward is the single best "keep holding" signal on a grinder.
 *    +25 hold points when fan is aligned and spread is widening.
 *
 * 2. STOCHRSI COLLAPSE DETECTION in exit scoring
 *    Nigel chart: StochRSI dropped from overbought (>70) to <30 while
 *    price was still near ATH — classic distribution warning.
 *    Collapse from overbought = up to +22 exit urgency.
 *
 * 3. IMPROVED RECLAIM DETECTION (strong_reclaim phase)
 *    táng zǐ bīng fǎ chart: double-bottom reclaim with volume expansion
 *    on second leg + RSI holding >50 = high-probability re-entry.
 *    New "strong_reclaim" phase gets lower entry threshold (38 vs 45)
 *    and bypasses cooldown automatically.
 *
 * 4. RANGE TRADE BASE WINDOW 25 → 45 MIN
 *    MOONDO ran 5h, Optimistic ran 11h. The old 25 min window was cutting
 *    winners. New base: 45 min, extends to 150 min on healthy signals.
 *
 * 5. MICRO-CAP LAUNCH GATE: holders < 150 → block entry
 *    beecat chart: $10K MC, 101 holders = noise. New "micro_cap_wait"
 *    phase blocks until sufficient distribution exists.
 *
 * 6. VOLUME DIVERGENCE DETECTION
 *    Rosie chart: StochRSI 96 but volume flat/declining on recovery = dead-cat.
 *    Price rising + volume falling = bearish divergence → block entry, +20 exit.
 *
 * 7. ATH PROXIMITY EXIT BOOST
 *    Nigel, Optimistic: both rejected hard at prior ATH.
 *    Within 8% of ATH = +10 exit urgency. Within 2% = +30.
 *
 * 8. TIGHTENED STALE-LOSER CUT on LAUNCH_SNIPE
 *    90 sec / -1.5% (was 120 sec / -3%). Fast memes don't recover.
 *    Range trades unchanged (slower price discovery).
 *
 * 9. COOLING ENTRY REQUIRES EMA FAN
 *    Only enter cooling dips when EMA5 > EMA10 > EMA20 aligned.
 *    Prevents buying cooling dips on downtrending tokens.
 *
 * 10. PUNCH-TYPE CHOP FILTER
 *     Oscillating range, no expansion, EMAs flat = "choppy_range".
 *     Block entry, signal WAIT_CHOP on UI.
 */
class LifecycleStrategy(
    private val cfg: () -> com.lifecyclebot.data.BotConfig,
    private val brain: () -> BotBrain? = { null },   // injected — avoids BotService.instance
) {

    private val trending = com.lifecyclebot.network.CoinGeckoTrending()

    // ─────────────────────────────────────────────────────────────────
    // Public interface
    // ─────────────────────────────────────────────────────────────────

    // V5.0.8527: Keep observed-only feature extraction outside evaluate(),
    // which has a pinned ART verifier budget. Preserve the same score and blend.
    private fun adaptiveEntryScore8527(
        ts: TokenState,
        tokenAgeMins: Double,
        emaFanName: String,
        entryScore: Double,
        tradeCount: Int,
    ): Double {
        val adaptiveScore = AdaptiveLearningEngine.calculateAdaptiveScore(
            mcapUsd = ts.lastMcap.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN,
            tokenAgeMinutes = tokenAgeMins,
            buyRatioPct = LaneInputTruth8236.buyPressure8491(ts, System.currentTimeMillis()) ?: Double.NaN,
            volumeUsd = ts.tokenMap.volume24hUsd?.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN,
            liquidityUsd = ts.lastLiquidityUsd.takeIf { it.isFinite() && it > 0.0 }
                ?: ts.tokenMap.liquidityUsd?.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN,
            holderCount = ts.history.lastOrNull()?.holderCount?.takeIf { it > 0 } ?: -1,
            topHolderPct = ts.topHolderPct?.takeIf { it.isFinite() && it in 0.0..100.0 }
                ?: ts.tokenMap.topHolderConcentrationPct?.takeIf { it.isFinite() && it in 0.0..100.0 }
                ?: ts.safety.topHolderPct.takeIf {
                    ts.safety.topHolderObservedAtMs8522 > 0L && it.isFinite() && it in 0.0..100.0
                } ?: Double.NaN,
            holderGrowthRate = ts.holderGrowthRate.takeIf {
                ts.holderDataResolved && it.isFinite() && ts.history.count { candle -> candle.holderCount > 0 } >= 2
            } ?: Double.NaN,
            devWalletPct = Double.NaN, // No measured creator-ownership fraction in this input.
            bondingCurveProgress = if (ts.tokenMap.migratedOrGraduated) 100.0 else Double.NaN,
            rugcheckScore = ts.safety.rugcheckScore.takeIf { it >= 0 && ts.safety.checkedAt > 0L }?.toDouble() ?: Double.NaN,
            emaFanState = emaFanName,
            baseEntryScore = entryScore,
        )
        
        // Very conservative blend: 90% base + 10% adaptive
        val blendRatio = when {
            tradeCount >= 100 -> 0.20  // More confidence after 100 trades
            tradeCount >= 60 -> 0.15   // Medium confidence
            else -> 0.10               // Low confidence
        }
        val blendedScore = (entryScore * (1 - blendRatio) + adaptiveScore.score * blendRatio)
        return blendedScore.coerceIn(0.0, 100.0)
    }

    fun evaluate(ts: TokenState, modeConf: AutoModeEngine.ModeConfig? = null): StrategyResult {
        val modeDecisionAt9465 = System.currentTimeMillis()
        val hist = ts.history.toList()
        val charts8521 = chartFrames8521(ts, System.currentTimeMillis())
        val isPaperMode = cfg().paperMode

        // ═══════════════════════════════════════════════════════════════════
        // PRE-STRATEGY HARD ELIGIBILITY GATE
        // These checks happen BEFORE any phase/edge/strategy processing.
        // If a token fails these, we don't waste CPU on analysis.
        // ═══════════════════════════════════════════════════════════════════
        
        val hardBlockReason = preStrategyHardBlock(ts, isPaperMode)
        if (hardBlockReason != null) {
            ErrorLogger.debug("Strategy", "🛑 ${ts.symbol}: PRE-BLOCK - $hardBlockReason")
            return StrategyResult("hard_blocked", "WAIT", 0.0, 0.0, StrategyMeta())
        }

        // REAL MODE or any evaluation: Normal logic continues below
        val minCandles = if (isPaperMode) 1 else 3
        if (hist.size < minCandles) {
            ErrorLogger.debug("Strategy", "${ts.symbol}: bootstrap - only ${hist.size} candles (need $minCandles)")
            return StrategyResult("bootstrap", "WAIT", 0.0, 0.0, StrategyMeta())
        }
        if (!passesGates(hist, ts)) {
            ErrorLogger.debug("Strategy", "${ts.symbol}: thin_market - failed gates")
            return StrategyResult("thin_market", "WAIT", 0.0, 0.0, StrategyMeta())
        }

        val tokenAgeMins = com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts)

        // ── Timeframe scaling ──────────────────────────────────────────
        // tfScale = minutes per candle. All minute-based thresholds
        // multiply by tfScale so the strategy is timeframe-agnostic.
        //   1M candles: tfScale = 1   (no change — baseline)
        //   1H candles: tfScale = 60  (hold thresholds ×60)
        //   4H candles: tfScale = 240 (hold thresholds ×240)
        //   1D candles: tfScale = 1440
        // Launch snipe mode is only valid on 1M candles — if a higher
        // timeframe is detected, force RANGE_TRADE regardless of age.
        val tfScale = ts.candleTimeframeMinutes.toDouble().coerceAtLeast(1.0)
        val mode    = when {
            tfScale == 1.0 && tokenAgeMins != null && tokenAgeMins <= 15.0 -> TradingMode.LAUNCH_SNIPE
            else -> TradingMode.RANGE_TRADE
        }

        val prices = hist.map { it.ref }

        val curve = BondingCurveTracker.evaluate(ts)
        val whale = WhaleDetector.evaluate(ts.mint, ts)

        // Shared indicators
        val volScore   = volumeScore(hist)
        val pressScore = pressureScore(hist)
        val momScore   = momentumScore(prices)
        
        // Calculate RSI for Entry/Exit AI
        val rsiVal = currentRsi8521(prices)
        
        // Calculate ATR (average true range) for volatility
        val avgAtrVal = if (hist.size >= 5) {
            hist.takeLast(5).map { candle -> 
                val high = if (candle.highUsd > 0) candle.highUsd else candle.priceUsd
                val low = if (candle.lowUsd > 0) candle.lowUsd else candle.priceUsd
                val close = candle.priceUsd
                if (close > 0) kotlin.math.abs(high - low) / close * 100 else 0.0
            }.average()
        } else 5.0
        
        // On a bull-fan grinder with good gains, require stronger exhaustion confirmation
        val emafanQuick = charts8521[Frame8521.M1]?.ema ?: calcEmaFan(prices)
        val inGrinder   = ts.position.isOpen
            && pct(ts.position.entryPrice, ts.ref) > 30.0
            && emafanQuick.alignment == EmaAlignment.BULL_FAN
        val exhaust    = volumeExhaustion(hist, requireStrong = inGrinder)
        val txnDrop    = txnCountCollapse(hist, ts)
        val accel      = volumeAcceleration(hist)
        val buyDom     = buyerDominance(hist)

        // New v4 indicators
        val emafan     = emafanQuick
        val stochRsi   = calcStochRsiSignal(hist)
        val volDiv     = volumeDivergence(hist, prices)
        val athProx    = athProximity(prices)
        val mtf5m      = mtfTrend(charts8521[Frame8521.M5])
        val macro8521  = macroContext8521(charts8521)
        val primaryPattern8521 = charts8521[Frame8521.M1]?.pattern
            ?: ChartPatternSignal(ChartPattern.NONE, 0.0, 0.0, "Observed 1m pattern unavailable")

        val (phase, pm) = when (mode) {
            TradingMode.LAUNCH_SNIPE -> detectLaunchPhase(hist, prices, requireNotNull(tokenAgeMins))
            TradingMode.RANGE_TRADE  -> detectRangePhase(hist, prices)
        }

        var entryScore = when (mode) {
            TradingMode.LAUNCH_SNIPE -> calcLaunchEntryScore(
                phase, pm, volScore, pressScore, accel, buyDom, hist, emafan)
            TradingMode.RANGE_TRADE  -> calcRangeEntryScore(
                phase, pm, volScore, pressScore, momScore, accel, hist, emafan, volDiv)
        }

        // ═══════════════════════════════════════════════════════════════════
        // UPSTREAM REENTRY SUPPRESSION (Priority 3 fix)
        // 
        // BUG: Raw strategy keeps emitting BUY signals for recently-stopped tokens.
        // FDG catches it, but this creates noise and wastes evaluation cycles.
        // 
        // FIX: Zero the entry score EARLY if ReentryGuard has this token blocked.
        // This stops bullish signals at the source, not just at the gate.
        // ═══════════════════════════════════════════════════════════════════
        if (!ts.position.isOpen && ReentryGuard.isBlocked(ts.mint)) {
            // Token is in reentry lockout - suppress all bullish enthusiasm
            entryScore = 0.0
            // Don't log every time - FDG will log the block reason
        }

        // MTF entry filter
        if (!ts.position.isOpen) {
            when (mtf5m) {
                MtfTrend.BEAR    -> entryScore = (entryScore - 20.0).coerceAtLeast(0.0)
                MtfTrend.BULL    -> entryScore = (entryScore + 8.0).coerceIn(0.0, 100.0)
                MtfTrend.NEUTRAL -> Unit
            }
            // Measured 1h/4h shape and volume inform all setups. A reversal may
            // still be valid in a weak macro chart; absent young frames abstain.
            entryScore = (entryScore + macro8521).coerceIn(0.0, 100.0)
        }
        // BotBrain learning — phase boost AND bad behaviour suppression
        if (!ts.position.isOpen) {
            try {
                val brain = com.lifecyclebot.engine.BotService.instance?.botBrain

                // Good behaviour: phase boost from winning patterns
                val boost = brain?.getPhaseBoost(phase) ?: 0.0
                if (boost != 0.0) entryScore = (entryScore + boost).coerceIn(0.0, 100.0)

                // Bad behaviour: suppression penalty from confirmed losing patterns
                // This CANNOT be overridden by the LLM — it is a hard learned constraint.
                val fan = emafan.alignment.name  // e.g. "BULL_FAN"
                val penalty = brain?.getSuppressionPenalty(phase, fan, ts.source) ?: 0.0
                if (penalty > 0.0) {
                    entryScore = (entryScore - penalty).coerceAtLeast(0.0)
                }

                // Hard suppression — if the pattern is near-blocked, zero the score
                if (brain?.isHardSuppressed(phase, fan) == true) {
                    entryScore = 0.0
                }
            } catch (_: Exception) { /* brain not ready */ }
        }

        var exitScore = calcExitScore(
            ts, phase, mode, volScore, pressScore, momScore,
            exhaust, txnDrop, tokenAgeMins ?: Double.POSITIVE_INFINITY, stochRsi, volDiv, athProx, emafan, tfScale)

        // MTF exit suppression — 5m bull fan suppresses 1m wobble exits (MOONDO fix)
        if (ts.position.isOpen && mtf5m == MtfTrend.BULL) {
            val gainMtf = if (ts.position.entryPrice > 0) pct(ts.position.entryPrice, ts.ref) else 0.0
            if (gainMtf > 10.0 && !exhaust) exitScore = (exitScore - 15.0).coerceAtLeast(0.0)
        }
        // The same current macro features reach held positions. Positive context
        // can temper ordinary noise, but cannot suppress observed deterioration.
        if (ts.position.isOpen && (macro8521 < 0.0 || (!exhaust && !volDiv && !txnDrop && !pm.breakdown))) {
            exitScore = (exitScore - macro8521).coerceIn(0.0, 100.0)
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // NEW AI LAYERS: Exit score adjustments for open positions
        // ═══════════════════════════════════════════════════════════════════
        if (ts.position.isOpen) {
            // ── WHALE TRACKER AI - Exit warning ────────────────────────────
            // If whales start selling, add exit urgency
            try {
                val whaleSignal = WhaleTrackerAI.getWhaleSignal(ts.mint, ts.symbol)
                if (whaleSignal.signal == WhaleTrackerAI.SignalType.WHALE_DISTRIBUTION ||
                    whaleSignal.signal == WhaleTrackerAI.SignalType.SINGLE_WHALE_SELL) {
                    val exitUrgency = when (whaleSignal.recommendation) {
                        "STRONG_SELL" -> 25.0  // Multiple trusted whales selling
                        "SELL" -> 15.0         // Whales distributing
                        "LEAN_SELL" -> 8.0     // Single whale selling
                        else -> 0.0
                    }
                    if (exitUrgency > 0) {
                        exitScore = (exitScore + exitUrgency).coerceIn(0.0, 100.0)
                        ErrorLogger.warn("WhaleAI", "🐋 ${ts.symbol}: EXIT WARNING - ${whaleSignal.reason} (+${exitUrgency.toInt()} exit)")
                    }
                }
            } catch (_: Exception) {}
            
            // ── MOMENTUM PREDICTOR AI - Exit urgency ───────────────────────
            // Distribution detection = add exit urgency
            try {
                val prediction = MomentumPredictorAI.getPrediction(ts.mint)
                if (prediction == MomentumPredictorAI.MomentumPrediction.DISTRIBUTION) {
                    exitScore = (exitScore + 15.0).coerceIn(0.0, 100.0)
                    ErrorLogger.warn("MomentumAI", "📉 ${ts.symbol}: DISTRIBUTION - adding exit urgency")
                } else if (prediction == MomentumPredictorAI.MomentumPrediction.WEAK) {
                    exitScore = (exitScore + 5.0).coerceIn(0.0, 100.0)
                }
            } catch (_: Exception) {}
            
            // ── MARKET REGIME AI - Hold time adjustment ────────────────────
            // Bear market = tighter stops, quicker exits
            try {
                val regime = MarketRegimeAI.getCurrentRegime()
                val regimeConfidence = MarketRegimeAI.getRegimeConfidence()
                
                if (regimeConfidence >= 40.0) {
                    val regimeExitAdj = when (regime) {
                        MarketRegimeAI.Regime.STRONG_BEAR -> 12.0  // Very bearish: exit faster
                        MarketRegimeAI.Regime.BEAR -> 6.0          // Bearish: slightly faster exits
                        MarketRegimeAI.Regime.HIGH_VOLATILITY -> 5.0 // Volatile: protect gains
                        MarketRegimeAI.Regime.STRONG_BULL -> -8.0  // Very bullish: hold longer
                        MarketRegimeAI.Regime.BULL -> -4.0         // Bullish: hold a bit longer
                        else -> 0.0
                    }
                    if (regimeExitAdj != 0.0) {
                        exitScore = (exitScore + regimeExitAdj).coerceIn(0.0, 100.0)
                    }
                }
            } catch (_: Exception) {}
            
            // ── LIQUIDITY DEPTH AI - Exit urgency ────────────────────────────
            // If liquidity is draining or collapsing, add exit urgency
            try {
                val liqExitUrgency = LiquidityDepthAI.getExitUrgency(ts.mint, ts.symbol)
                if (liqExitUrgency > 0) {
                    exitScore = (exitScore + liqExitUrgency).coerceIn(0.0, 100.0)
                    val liqSignal = LiquidityDepthAI.getSignal(ts.mint, ts.symbol, isOpenPosition = true)
                    if (liqSignal.signal == LiquidityDepthAI.SignalType.LIQUIDITY_COLLAPSE) {
                        ErrorLogger.warn("LiquidityAI", "💧 ${ts.symbol}: LIQUIDITY COLLAPSE - EXIT URGENTLY (+${liqExitUrgency.toInt()} exit)")
                    } else if (liqSignal.signal == LiquidityDepthAI.SignalType.LIQUIDITY_DRAINING) {
                        ErrorLogger.warn("LiquidityAI", "💧 ${ts.symbol}: Liquidity draining (+${liqExitUrgency.toInt()} exit)")
                    }
                }
            } catch (_: Exception) {}
        }

        // ── Bonding curve overlay ─────────────────────────────────────
        exitScore = (exitScore + curve.exitUrgencyBonus).coerceIn(0.0, 100.0)
        if (curve.stage == BondingCurveTracker.CurveStage.GRADUATING && ts.position.isOpen)
            exitScore = (exitScore - 5.0).coerceAtLeast(0.0)
        if (curve.stage == BondingCurveTracker.CurveStage.GRADUATED && ts.position.isOpen)
            exitScore = (exitScore + 20.0).coerceIn(0.0, 100.0)
        if (curve.stage == BondingCurveTracker.CurveStage.PRE_GRAD && ts.position.isOpen)
            exitScore = (exitScore - 12.0).coerceAtLeast(0.0)
        // CHANGE 1: Pre-graduation ENTRY boost — proven demand before Raydium listing
        if (!ts.position.isOpen) {
            val preGradBoost = when (curve.stage) {
                BondingCurveTracker.CurveStage.GRADUATING -> 30.0
                BondingCurveTracker.CurveStage.PRE_GRAD   -> 20.0
                else                                       -> 0.0
            }
            if (preGradBoost > 0)
                entryScore = (entryScore + preGradBoost).coerceIn(0.0, 100.0)
        }

        // ── Whale overlay (CHANGE 4: velocity as primary signal) ──────
        if (whale.hasWhaleActivity && !ts.position.isOpen)
            entryScore = (entryScore + whale.whaleScore * 0.25).coerceIn(0.0, 100.0)
        // Whale velocity = large wallet buying aggressively = the catalyst itself
        if (!ts.position.isOpen) {
            val velBoost = when {
                whale.velocityScore >= 70 -> 25.0   // strong whale accumulation
                whale.velocityScore >= 60 -> 15.0   // was flat +10
                whale.velocityScore >= 45 ->  8.0   // moderate interest
                else                      ->  0.0
            }
            if (velBoost > 0)
                entryScore = (entryScore + velBoost).coerceIn(0.0, 100.0)
        }
        if (whale.smartMoneyPresent && ts.position.isOpen)
            exitScore = (exitScore - 8.0).coerceAtLeast(0.0)

        // ── CoinGecko trending overlay ────────────────────────────────
        if (!ts.position.isOpen) {
            val trendBoost = trending.entryScoreBoost(ts.symbol)
            if (trendBoost > 0) {
                entryScore = (entryScore + trendBoost).coerceIn(0.0, 100.0)
                exitScore  = (exitScore - trendBoost * 0.3).coerceAtLeast(0.0)
            }
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // NEW AI LAYERS INTEGRATION: Momentum, Whale, and Market Regime
        // ═══════════════════════════════════════════════════════════════════
        
        if (!ts.position.isOpen) {
            // ── MOMENTUM PREDICTOR AI ──────────────────────────────────────
            // Detects volume acceleration, coiling patterns, and accumulation
            // Strong momentum signals = higher chance of pump
            try {
                val momentumAdj = MomentumPredictorAI.getEntryScoreAdjustment(ts.mint)
                if (momentumAdj != 0.0) {
                    entryScore = (entryScore + momentumAdj).coerceIn(0.0, 100.0)
                    val prediction = MomentumPredictorAI.getPrediction(ts.mint)
                    if (prediction == MomentumPredictorAI.MomentumPrediction.STRONG_PUMP ||
                        prediction == MomentumPredictorAI.MomentumPrediction.PUMP_BUILDING) {
                        ErrorLogger.info("MomentumAI", "🚀 ${ts.symbol}: ${prediction.label} detected (+${momentumAdj.toInt()} pts)")
                    } else if (prediction == MomentumPredictorAI.MomentumPrediction.DISTRIBUTION) {
                        ErrorLogger.info("MomentumAI", "📉 ${ts.symbol}: DISTRIBUTION detected (${momentumAdj.toInt()} pts)")
                    }
                }
            } catch (_: Exception) {}
            
            // ── WHALE TRACKER AI ───────────────────────────────────────────
            // Detects when multiple whales are accumulating or distributing
            // Strong whale consensus = follow the smart money
            try {
                val whaleSignal = WhaleTrackerAI.getWhaleSignal(ts.mint, ts.symbol)
                if (whaleSignal.signal != WhaleTrackerAI.SignalType.NO_SIGNAL) {
                    val whaleAdj = when (whaleSignal.recommendation) {
                        "STRONG_BUY" -> 15.0   // Multiple whales accumulating
                        "BUY" -> 10.0          // Whales buying
                        "LEAN_BUY" -> 5.0      // Single trusted whale
                        "LEAN_SELL" -> -5.0    // Single whale selling
                        "SELL" -> -10.0        // Whales distributing
                        "STRONG_SELL" -> -20.0 // Whales dumping
                        else -> 0.0
                    }
                    if (whaleAdj != 0.0) {
                        entryScore = (entryScore + whaleAdj).coerceIn(0.0, 100.0)
                        if (whaleAdj > 0) {
                            ErrorLogger.info("WhaleAI", "🐋 ${ts.symbol}: ${whaleSignal.recommendation} - ${whaleSignal.reason}")
                        } else {
                            ErrorLogger.warn("WhaleAI", "🐋 ${ts.symbol}: ${whaleSignal.recommendation} - ${whaleSignal.reason}")
                        }
                    }
                }
            } catch (_: Exception) {}
            
            // ── MARKET REGIME AI ───────────────────────────────────────────
            // Adjusts entry threshold based on overall market conditions
            // Bull market = more aggressive, Bear market = more selective
            try {
                val regime = MarketRegimeAI.getCurrentRegime()
                val regimeConfidence = MarketRegimeAI.getRegimeConfidence()
                
                // Only apply if regime detection has reasonable confidence (40%+)
                if (regimeConfidence >= 40.0) {
                    // Check if entry meets minimum score for this regime
                    val minScore = regime.minEntryScore
                    if (entryScore < minScore && entryScore > 0) {
                        // In bearish regimes, require higher conviction
                        if (regime in listOf(MarketRegimeAI.Regime.BEAR, 
                                            MarketRegimeAI.Regime.STRONG_BEAR,
                                            MarketRegimeAI.Regime.HIGH_VOLATILITY)) {
                            ErrorLogger.debug("MarketRegimeAI", "${ts.symbol}: Score ${entryScore.toInt()} below regime min ${minScore.toInt()} (${regime.label})")
                        }
                    }
                }
            } catch (_: Exception) {}
            
            // ── NARRATIVE DETECTOR AI ──────────────────────────────────────
            // Detects trending narratives (AI, political, animal memes, etc.)
            // Hot narratives = higher chance of pump
            try {
                val narrativeAdj = NarrativeDetectorAI.getEntryScoreAdjustment(ts.symbol, ts.name)
                if (narrativeAdj != 0.0) {
                    entryScore = (entryScore + narrativeAdj).coerceIn(0.0, 100.0)
                    val narrative = NarrativeDetectorAI.detectNarrative(ts.symbol, ts.name)
                    if (narrativeAdj > 5.0) {
                        ErrorLogger.info("NarrativeAI", "📖 ${ts.symbol}: ${narrative.label} HOT NARRATIVE (+${narrativeAdj.toInt()} pts)")
                    } else if (narrativeAdj < -3.0) {
                        ErrorLogger.debug("NarrativeAI", "📖 ${ts.symbol}: ${narrative.label} cold narrative (${narrativeAdj.toInt()} pts)")
                    }
                }
            } catch (_: Exception) {}
            
            // ── TIME OPTIMIZATION AI ───────────────────────────────────────
            // Learns optimal trading hours - golden hours get boost, danger zones get penalty
            try {
                val timeAdj = TimeOptimizationAI.getEntryScoreAdjustment()
                if (timeAdj != 0.0) {
                    entryScore = (entryScore + timeAdj).coerceIn(0.0, 100.0)
                    if (TimeOptimizationAI.isGoldenHour()) {
                        ErrorLogger.debug("TimeAI", "⏰ ${ts.symbol}: GOLDEN HOUR (+${timeAdj.toInt()} pts)")
                    } else if (TimeOptimizationAI.isDangerZone()) {
                        ErrorLogger.debug("TimeAI", "⏰ ${ts.symbol}: DANGER ZONE (${timeAdj.toInt()} pts)")
                    }
                }
            } catch (_: Exception) {}
            
            // ── LIQUIDITY DEPTH AI ───────────────────────────────────────────
            // Monitors LP changes in real-time - growing liquidity is bullish
            try {
                val liqAdj = LiquidityDepthAI.getEntryScoreAdjustment(ts.mint, ts.symbol)
                if (liqAdj != 0.0) {
                    entryScore = (entryScore + liqAdj).coerceIn(0.0, 100.0)
                    val liqSignal = LiquidityDepthAI.getSignal(ts.mint, ts.symbol, isOpenPosition = false)
                    when (liqSignal.signal) {
                        LiquidityDepthAI.SignalType.LIQUIDITY_SPIKE -> {
                            ErrorLogger.info("LiquidityAI", "💧 ${ts.symbol}: LIQUIDITY SPIKE (+${liqAdj.toInt()} pts)")
                        }
                        LiquidityDepthAI.SignalType.LIQUIDITY_GROWING -> {
                            ErrorLogger.debug("LiquidityAI", "💧 ${ts.symbol}: Growing liquidity (+${liqAdj.toInt()} pts)")
                        }
                        LiquidityDepthAI.SignalType.LIQUIDITY_DRAINING -> {
                            ErrorLogger.warn("LiquidityAI", "💧 ${ts.symbol}: Draining liquidity (${liqAdj.toInt()} pts)")
                        }
                        else -> { /* no log for stable/unknown */ }
                    }
                }
            } catch (_: Exception) {}
            
            // ── AI CROSS-TALK ────────────────────────────────────────────────
            // Analyze correlated signals across all AI layers for amplified entry
            try {
                val crossTalkSignal = AICrossTalk.analyzeCrossTalk(ts, isOpenPosition = false)
                if (crossTalkSignal.signalType != AICrossTalk.SignalType.NO_CORRELATION) {
                    entryScore = (entryScore + crossTalkSignal.entryBoost).coerceIn(0.0, 100.0)
                    if (crossTalkSignal.entryBoost > 5.0) {
                        ErrorLogger.info("CrossTalk", "🔗 ${ts.symbol}: ${crossTalkSignal.signalType.name} (+${crossTalkSignal.entryBoost.toInt()} pts) [${crossTalkSignal.participatingAIs.joinToString("+")}]")
                    }
                }
            } catch (_: Exception) {}
        }
        
        // ── AI CROSS-TALK FOR EXIT (open positions) ─────────────────────
        if (ts.position.isOpen) {
            try {
                val crossTalkSignal = AICrossTalk.analyzeCrossTalk(ts, isOpenPosition = true)
                if (crossTalkSignal.exitUrgency > 0) {
                    exitScore = (exitScore + crossTalkSignal.exitUrgency).coerceIn(0.0, 100.0)
                    ErrorLogger.warn("CrossTalk", "🔗 ${ts.symbol}: ${crossTalkSignal.signalType.name} (+${crossTalkSignal.exitUrgency.toInt()} exit urgency) [${crossTalkSignal.participatingAIs.joinToString("+")}]")
                }
            } catch (_: Exception) {}
        }
        
        // ── VOLUME PROFILE ANALYSIS ───────────────────────────────────────
        // Identifies key price levels: POC, VAH, VAL, HVN, LVN
        // Signals: accumulation at VAL, distribution at VAH, breakouts through LVN
        try {
            val volumeProfile = VolumeProfileAnalyzer.analyze(ts)
            val (vpEntryAdj, vpExitAdj) = VolumeProfileAnalyzer.getScoreAdjustment(volumeProfile)
            
            if (vpEntryAdj != 0 && !ts.position.isOpen) {
                entryScore = (entryScore + vpEntryAdj).coerceIn(0.0, 100.0)
            }
            if (vpExitAdj != 0 && ts.position.isOpen) {
                exitScore = (exitScore + vpExitAdj).coerceIn(0.0, 100.0)
            }
            
            // Log significant signals
            if (volumeProfile != null) {
                when (volumeProfile.signal) {
                    VolumeProfileAnalyzer.VolumeSignal.ACCUMULATION -> {
                        ErrorLogger.info("VolumeProfile", "📊 ${ts.symbol}: ACCUMULATION at VAL (+$vpEntryAdj entry)")
                    }
                    VolumeProfileAnalyzer.VolumeSignal.DISTRIBUTION -> {
                        ErrorLogger.info("VolumeProfile", "📊 ${ts.symbol}: DISTRIBUTION at VAH (+$vpExitAdj exit)")
                    }
                    VolumeProfileAnalyzer.VolumeSignal.BREAKOUT_UP -> {
                        ErrorLogger.info("VolumeProfile", "📊 ${ts.symbol}: BREAKOUT UP through LVN (+$vpEntryAdj entry)")
                    }
                    VolumeProfileAnalyzer.VolumeSignal.BREAKOUT_DOWN -> {
                        ErrorLogger.warn("VolumeProfile", "📊 ${ts.symbol}: BREAKOUT DOWN through LVN (+$vpExitAdj exit)")
                    }
                    else -> { /* no log for consolidation/neutral */ }
                }
            }
        } catch (_: Exception) {}

        // ── Sentiment overlay ─────────────────────────────────────────
        applySentimentOverlay(ts, entryScore, exitScore, cfg()).let {
            entryScore = it.first; exitScore = it.second
        }
        if (modeConf != null && modeConf.entryScoreMultiplier > 0.0 &&
            modeConf.entryScoreMultiplier < 1.0 && !ts.position.isOpen) {
            entryScore = (entryScore / modeConf.entryScoreMultiplier).coerceIn(0.0, 100.0)
        }

        // ── Safety overlay ────────────────────────────────────────────
        // PAPER MODE: Don't zero out entry score, just log warnings
        val safety = ts.safety
        val isPaperModeEarly = cfg().paperMode
        
        if (safety.isBlocked) {
            if (isPaperModeEarly) {
                // Paper mode: Log but don't block - we want to learn
                ErrorLogger.debug("Safety", "🛡️ PAPER: ${ts.symbol} would be blocked (${safety.hardBlockReasons.firstOrNull()})")
                // Only zero out for actual rugs
                if (safety.hardBlockReasons.any { it.contains("rug", ignoreCase = true) }) {
                    entryScore = 0.0
                }
            } else {
                // Real mode: Block as normal
                entryScore = 0.0
                if (ts.position.isOpen) exitScore = 100.0
            }
        } else if (safety.tier == SafetyTier.CAUTION) {
            val penalty = if (isPaperModeEarly) safety.entryScorePenalty / 2 else safety.entryScorePenalty
            entryScore = (entryScore - penalty).coerceAtLeast(0.0)
        }

        // ═══════════════════════════════════════════════════════════════════
        // PHASE 2: EDGE OPTIMIZATION — This is where money is made
        // ═══════════════════════════════════════════════════════════════════
        val edgePhase = EdgeOptimizer.detectMarketPhase(hist, prices)
        val currentBuyPct = pressScore  // pressScore is essentially buy pressure
        val edgeTiming = EdgeOptimizer.checkEntryTiming(edgePhase, hist, prices, currentBuyPct)
        // V5.0.8207 — launch freshness from canonical birth evidence only (LaunchBirth8169), never from watchlist discovery.
        val edgeFilter = EdgeOptimizer.filterTrade(edgePhase, volScore, currentBuyPct, edgeTiming, isPaperMode,
            isFresh = com.lifecyclebot.engine.truth.LaunchBirth8169.verifiedFresh8207(ts.mint))
        
        // PRIORITY 1: Track if Edge says SKIP (will veto BUY later)
        val edgeVeto = edgeFilter.quality == "SKIP"
        
        // Apply edge optimization to entry decision (only for new entries)
        if (!ts.position.isOpen) {
            // Phase-based behavior change - ONLY boost, don't penalize heavily
            when (edgePhase.phase) {
                EdgeOptimizer.MarketPhase.DEAD -> {
                    // DEAD phase — small penalty, don't zero out
                    entryScore = (entryScore * 0.7)
                    ErrorLogger.debug("Edge", "💀 ${ts.symbol}: DEAD phase -30%")
                }
                EdgeOptimizer.MarketPhase.DISTRIBUTION -> {
                    // DISTRIBUTION — small penalty
                    entryScore = (entryScore * 0.8)
                    ErrorLogger.debug("Edge", "📉 ${ts.symbol}: DISTRIBUTION -20%")
                }
                EdgeOptimizer.MarketPhase.REACCUMULATION -> {
                    // REACCUMULATION — BEST entry zone, boost score
                    val boost = if (edgePhase.isSecondLeg) 25.0 else 15.0
                    entryScore = (entryScore + boost).coerceAtMost(100.0)
                    ErrorLogger.info("Edge", "🔄 ${ts.symbol}: REACCUMULATION +$boost pts ${if (edgePhase.isSecondLeg) "🔥 SECOND LEG" else ""}")
                }
                EdgeOptimizer.MarketPhase.EXPANSION -> {
                    // EXPANSION — boost entry
                    entryScore = (entryScore + 10.0).coerceAtMost(100.0)
                    ErrorLogger.debug("Edge", "📈 ${ts.symbol}: EXPANSION +10 pts")
                }
                EdgeOptimizer.MarketPhase.EARLY_ACCUMULATION -> {
                    // Early accumulation — boost
                    entryScore = (entryScore + 5.0).coerceAtMost(100.0)
                }
                EdgeOptimizer.MarketPhase.UNKNOWN -> {
                    // Unknown is neutral - small boost to allow trading
                    entryScore = (entryScore + 3.0).coerceAtMost(100.0)
                }
            }
            
            // Entry timing check — Spike → Pullback → Reclaim pattern
            if (edgeTiming.isOptimalEntry) {
                entryScore = (entryScore + 15.0).coerceAtMost(100.0)
                // V3.2: Suppress legacy log noise when V3 engine is driving decisions
                if (!cfg().v3EngineEnabled) {
                    ErrorLogger.info("Edge", "⭐ ${ts.symbol}: OPTIMAL entry timing +15 pts")
                }
            }
            
            // PRIORITY 1: Log Edge veto clearly and RECORD IT for sticky blocking
            if (edgeVeto) {
                // V3.2: Suppress legacy log noise when V3 engine is driving decisions
                if (!cfg().v3EngineEnabled) {
                    ErrorLogger.info("Edge", "🚫 ${ts.symbol}: VETOED - ${edgeFilter.reason}")
                }
                // Record sticky veto in FDG - but ONLY if not already vetoed
                // This prevents refreshing the cooldown on every cycle
                if (FinalDecisionGate.hasActiveEdgeVeto(ts.mint) == null) {
                    FinalDecisionGate.recordEdgeVeto(ts.mint, edgeFilter.reason, edgeFilter.quality)   // 8207: provenance + freshness recorded inside
                }
            } else {
                // Edge is NOT vetoing - clear any existing veto (conditions improved)
                if (FinalDecisionGate.hasActiveEdgeVeto(ts.mint) != null) {
                    FinalDecisionGate.clearEdgeVeto(ts.mint)
                    if (!cfg().v3EngineEnabled) {
                        ErrorLogger.info("Edge", "✅ ${ts.symbol}: Veto CLEARED (conditions improved)")
                    }
                }
                if (!edgeFilter.shouldTrade) {
                    ErrorLogger.debug("Edge", "📊 ${ts.symbol}: Filter notes - ${edgeFilter.reason}")
                }
            }
            
            // Log edge analysis for significant tokens
            if (entryScore >= 20 || edgePhase.phase == EdgeOptimizer.MarketPhase.REACCUMULATION) {
                val confidence = EdgeOptimizer.calculateConfidence(edgePhase, edgeTiming, 
                    EdgeOptimizer.WeightedScore(entryScore, exitScore, emptyMap()))
                ErrorLogger.info("Edge", EdgeOptimizer.formatAnalysis(
                    ts.symbol, edgePhase, edgeTiming, edgeFilter, confidence))
            }
        }
        // ═══════════════════════════════════════════════════════════════════
        
        // ═══════════════════════════════════════════════════════════════════
        // V5: WINNING PUMP.FUN PATTERN DETECTION
        // ═══════════════════════════════════════════════════════════════════
        // Patterns identified from user's profitable trade screenshots:
        // - EMA5 > EMA10 > EMA20 (bullish fan)
        // - Low top-holder concentration (<20-25%)
        // - Steady uptrend
        // - Healthy RSI (50-80)
        // - Positive holder growth
        if (!ts.position.isOpen) {
            val winningPattern = detectWinningPattern(ts, prices, hist, emafan)
            
            if (winningPattern.isWinningSetup) {
                // SIGNIFICANT BOOST for matching the winning pattern
                val patternBoost = (winningPattern.score * 0.35).coerceIn(5.0, 35.0)
                entryScore = (entryScore + patternBoost).coerceAtMost(100.0)
                ErrorLogger.info("WinPattern", "🎯 ${ts.symbol}: WINNING SETUP DETECTED! " +
                    "+${patternBoost.toInt()} pts | ${winningPattern.details}")
            } else if (winningPattern.score >= 40.0) {
                // Partial match - smaller boost
                val partialBoost = (winningPattern.score * 0.15).coerceIn(0.0, 15.0)
                entryScore = (entryScore + partialBoost).coerceAtMost(100.0)
                if (entryScore >= 30) {
                    ErrorLogger.debug("WinPattern", "📊 ${ts.symbol}: Partial match " +
                        "+${partialBoost.toInt()} pts | ${winningPattern.details}")
                }
            }
            
            // PENALTY for bad holder distribution (high concentration = rug risk)
            if (!winningPattern.hasGoodHolderDist && ts.safety.topHolderPct > 35.0) {
                val penalty = ((ts.safety.topHolderPct - 35.0) * 0.5).coerceIn(0.0, 20.0)
                entryScore = (entryScore - penalty).coerceAtLeast(0.0)
                ErrorLogger.debug("WinPattern", "⚠️ ${ts.symbol}: High holder concentration " +
                    "-${penalty.toInt()} pts (${ts.safety.topHolderPct.toInt()}%)")
            }
            
            // ═══════════════════════════════════════════════════════════════════
            // V5: CLASSIC CHART PATTERN DETECTION
            // ═══════════════════════════════════════════════════════════════════
            // Double Bottom, Cup & Handle, Bull Flag - time-tested patterns
            val chartPattern = primaryPattern8521
            
            if (chartPattern.pattern != ChartPattern.NONE && chartPattern.confidence >= 50.0) {
                // Chart patterns always apply - they're based on price action, not learned data
                entryScore = (entryScore + chartPattern.entryBoost).coerceAtMost(100.0)
                ErrorLogger.info("ChartPattern", "📈 ${ts.symbol}: ${chartPattern.pattern.name} detected! " +
                    "+${chartPattern.entryBoost.toInt()} pts (${chartPattern.confidence.toInt()}% conf) | ${chartPattern.details}")
            }
            // ═══════════════════════════════════════════════════════════════════
            
            // ═══════════════════════════════════════════════════════════════════
            // V5: BEHAVIOR LEARNING - Good vs Bad pattern layers
            // ═══════════════════════════════════════════════════════════════════
            // Evaluates current setup against learned winning/losing behavior patterns.
            // Boosts score for setups matching winning patterns, penalizes losing patterns.
            try {
                val volumeSignal = when {
                    volScore > 80 -> "SURGE"
                    volScore > 60 -> "INCREASING"
                    volScore > 40 -> "NORMAL"
                    volScore > 20 -> "DECREASING"
                    else -> "LOW"
                }
                
                val behaviorEval = BehaviorLearning.evaluate(
                    entryPhase = phase,
                    setupQuality = when {
                        entryScore >= 90 -> "A+"
                        entryScore >= 80 -> "A"
                        entryScore >= 70 -> "B"
                        else -> "C"
                    },
                    tradingMode = if (ts.position.isOpen) ts.position.tradingMode else "SMART_SNIPER",
                    liquidityUsd = ts.lastLiquidityUsd,
                    volumeSignal = volumeSignal,
                )
                
                // Apply score adjustment from behavior learning
                if (behaviorEval.confidence >= 0.6 && behaviorEval.scoreAdjustment != 0) {
                    val oldScore = entryScore
                    entryScore = (entryScore + behaviorEval.scoreAdjustment).coerceIn(0.0, 100.0)
                    
                    when (behaviorEval.recommendation) {
                        BehaviorLearning.BehaviorRecommendation.STRONG_BUY -> {
                            ErrorLogger.info("BehaviorAI", "✅ ${ts.symbol}: STRONG pattern match! " +
                                "+${behaviorEval.scoreAdjustment} pts | ${behaviorEval.reasons.firstOrNull() ?: ""}")
                        }
                        BehaviorLearning.BehaviorRecommendation.STRONG_AVOID -> {
                            ErrorLogger.warn("BehaviorAI", "❌ ${ts.symbol}: BAD pattern match! " +
                                "${behaviorEval.scoreAdjustment} pts | ${behaviorEval.reasons.firstOrNull() ?: ""}")
                        }
                        BehaviorLearning.BehaviorRecommendation.BUY,
                        BehaviorLearning.BehaviorRecommendation.AVOID,
                        BehaviorLearning.BehaviorRecommendation.NEUTRAL -> {
                            if (behaviorEval.scoreAdjustment != 0) {
                                ErrorLogger.debug("BehaviorAI", "📊 ${ts.symbol}: Behavior adj " +
                                    "${if (behaviorEval.scoreAdjustment > 0) "+" else ""}${behaviorEval.scoreAdjustment}")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                ErrorLogger.debug("BehaviorAI", "evaluate error: ${e.message}")
            }
            // ═══════════════════════════════════════════════════════════════════
            
            // ═══════════════════════════════════════════════════════════════════
            // V5: AUTO-TUNE & ADAPTIVE LEARNING (DISABLED UNTIL ENOUGH DATA)
            // ═══════════════════════════════════════════════════════════════════
            // These features require historical trade data to work properly.
            // Skip them entirely until we have enough trades to learn from.
            // This prevents untrained weights from blocking good trades.
            val tradeCount = AdaptiveLearningEngine.getTradeCount()
            
            if (tradeCount >= 25) {  // Need 25+ trades for any AI adjustments
                // AUTO-TUNE: Apply learned EMA fan and phase multipliers
                val emaMultiplier = PatternAutoTuner.getEmaMultiplier(emafan.alignment.name)
                val phaseMultiplier = PatternAutoTuner.getPhaseMultiplier(phase)

                // V5.9.495z14 — close the chart-pattern learning loop.
                // Previously PatternAutoTuner.getPatternMultiplier() was
                // computed by updateFromBacktest() but NEVER read by any
                // decision path, so chart pattern win-rate weights had no
                // effect on entry scoring. Now we read fresh detected
                // patterns from SmartChartCache (populated by BotService's
                // periodic multi-timeframe scan) and blend the per-pattern
                // multiplier into the score. Bullish patterns with high
                // historical win-rate boost score; bearish patterns with
                // poor history shrink it. Geometric mean keeps the blend
                // stable even when many patterns are detected.
                val cachedPatterns = try { SmartChartCache.getPatternNames(ts.mint) } catch (_: Throwable) { emptyList() }
                val patternMultiplier: Double = if (cachedPatterns.isEmpty()) 1.0 else {
                    var product = 1.0
                    for (name in cachedPatterns) product *= PatternAutoTuner.getPatternMultiplier(name)
                    // Geometric mean across N detected patterns
                    Math.pow(product, 1.0 / cachedPatterns.size).coerceIn(0.5, 1.5)
                }

                // V5.8: Raised min floor 0.70→0.82 — 0.70 was over-compressing scores.
                // V5.9.495z14: blend now includes pattern multiplier alongside EMA + phase.
                val combinedMult = ((emaMultiplier + phaseMultiplier + patternMultiplier) / 3.0).coerceIn(0.82, 1.3)
                
                if (combinedMult != 1.0 && kotlin.math.abs(combinedMult - 1.0) > 0.05) {
                    val oldScore = entryScore
                    entryScore = (entryScore * combinedMult).coerceIn(0.0, 100.0)
                    ErrorLogger.debug("AutoTune", "🎛️ ${ts.symbol}: ema=${String.format("%.2f", emaMultiplier)} " +
                        "phase=${String.format("%.2f", phaseMultiplier)} pattern=${String.format("%.2f", patternMultiplier)} " +
                        "→ mult=${String.format("%.2f", combinedMult)} score ${oldScore.toInt()}→${entryScore.toInt()}")
                }
                
                // ADAPTIVE LEARNING: Feature-weighted scoring (only after 40+ trades)
                if (tradeCount >= 40 && tokenAgeMins != null) {
                    entryScore = adaptiveEntryScore8527(
                        ts, tokenAgeMins, emafan.alignment.name, entryScore, tradeCount,
                    )
                } else if (tradeCount >= 40) {
                    try { PipelineHealthCollector.labelInc("ADAPTIVE_AGE_DEFERRED_7441") } catch (_: Throwable) {}
                }
                
                // ═══════════════════════════════════════════════════════════════════
                // MODE-SPECIFIC LEARNING BONUS
                // Each trading mode applies its own learned adjustments
                // ═══════════════════════════════════════════════════════════════════
                try {
                    // Superseded by V5.0.9465: a flat token has no canonical lane here; SMART_SNIPER was invented.
                    // Per-lane Cortex/LaneHunter readers apply this evidence when their actual lane is known.
                    val environment9465 = if (isPaperMode) "PAPER" else "LIVE"
                    val currentMode = ts.position.takeIf { it.isOpen && it.positionId.isNotBlank() }?.let {
                        com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(it.positionId)
                    }?.takeIf { it.mint == ts.mint && it.mode.equals(environment9465, true) &&
                        it.lifecycle in setOf(com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN,
                            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) }?.lane
                    // Close/local-hour legacy evidence is not this entry recipe. Unknown lane contributes no score.
                    val modeBonus = currentMode?.let { lane -> ModeLearning.getScoreBonus9465(
                        mode = lane, environment = environment9465, entryPhase = phase,
                        liquidityUsd = ts.lastLiquidityUsd,
                        source = ModeLearning.decisionSource9465(ts.source, ts.tokenMap.sourceScanner),
                        decisionAtMs = modeDecisionAt9465,
                    ) } ?: 0
                    
                    if (modeBonus != 0) {
                        val oldScore = entryScore
                        entryScore = (entryScore + modeBonus).coerceIn(0.0, 100.0)
                        
                        val arrow = if (modeBonus > 0) "↑" else "↓"
                        ErrorLogger.debug("ModeLearning", "📊 [$currentMode] ${ts.symbol}: " +
                            "${if (modeBonus > 0) "+" else ""}$modeBonus $arrow | ${oldScore.toInt()}→${entryScore.toInt()}")
                    }
                } catch (e: Exception) {
                    ErrorLogger.debug("ModeLearning", "getScoreBonus error: ${e.message}")
                }
                // ═══════════════════════════════════════════════════════════════════
            }
            // ═══════════════════════════════════════════════════════════════════
        }
        // ═══════════════════════════════════════════════════════════════════

        var signal = decideSignal(
            ts, hist, prices, phase, mode,
            entryScore, exitScore, exhaust, pm, tokenAgeMins ?: Double.POSITIVE_INFINITY, emafan, volDiv, whale, curve,
            modeConf, volScore, pressScore)
        
        // ═══════════════════════════════════════════════════════════════════
        // PRIORITY 1: EDGE VETO - If Edge said SKIP, suppress BUY signal
        // PAPER MODE: Relaxed veto - only block on DISTRIBUTION + low buy pressure
        // LIVE MODE: Smart veto - Edge can be overridden by strong learned confidence
        // ═══════════════════════════════════════════════════════════════════
        val shouldApplyEdgeVeto = if (isPaperMode) {
            // Paper mode: Only veto on clear danger signals to allow learning
            edgeVeto && edgePhase.phase == EdgeOptimizer.MarketPhase.DISTRIBUTION && pressScore < 35.0
        } else {
            // Live mode: Edge veto can be overridden by STRONG signals
            // High entry score (>70) + good phase = learned confidence override
            val hasStrongLearning = entryScore >= 70 && phase !in listOf("early_unknown", "bootstrap")
            val isAcceptablePhase = edgePhase.phase in listOf(
                EdgeOptimizer.MarketPhase.REACCUMULATION,
                EdgeOptimizer.MarketPhase.EXPANSION,
                EdgeOptimizer.MarketPhase.EARLY_ACCUMULATION
            )
            
            // Override edge veto if we have strong learned confidence + good phase
            if (edgeVeto && hasStrongLearning && isAcceptablePhase) {
                ErrorLogger.info("Strategy", "✅ ${ts.symbol}: Edge veto OVERRIDDEN (entry=$entryScore, phase=$phase)")
                false  // Don't apply veto
            } else {
                edgeVeto  // Apply normal veto
            }
        }
        
        // ══════════════════════════════════════════════════════════════════════════
        // CRITICAL FIX: Edge vetoes are ABSOLUTE - no more "relaxed for learning"
        // 
        // BEFORE: Paper mode ignored Edge vetoes → took garbage trades → learned nothing
        // NOW: Edge vetoes are respected. Shadow learning tracks vetoed trades instead.
        // 
        // This prevents training on:
        //   - Scratch trades (0% pnl)
        //   - Micro losses (-1%)
        //   - Flat structure entries
        // 
        // The ShadowLearningEngine will track vetoed trades to learn if Edge is
        // too strict, WITHOUT polluting the training data with bad trades.
        // ══════════════════════════════════════════════════════════════════════════
        if (signal == "BUY" && shouldApplyEdgeVeto && !ts.position.isOpen) {
            // V3.2: Suppress legacy log noise when V3 engine is driving decisions
            if (!cfg().v3EngineEnabled) {
                ErrorLogger.info("Strategy", "🚫 ${ts.symbol}: BUY VETOED by Edge (quality=SKIP)")
            }
            signal = "WAIT"
            
            // Shadow track this veto for learning (even in paper mode)
            // This lets us learn if Edge is too strict without taking garbage trades
            if (isPaperMode) {
                ErrorLogger.debug("Strategy", "📊 ${ts.symbol}: Veto will be shadow-tracked for learning")
            }
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // V3 CLEAN RUNTIME: Suppress legacy BUY SIGNAL logging
        // 
        // Old behavior: "🟢 BUY SIGNAL: X" logged here, drives decision
        // New behavior: Strategy output feeds V3, V3 logs clean decision
        // 
        // Legacy log is now debug-only for comparison tracking
        // ═══════════════════════════════════════════════════════════════════
        if (signal == "BUY" && entryScore >= 50) {
            // Only debug log high-confidence BUY for comparison tracking
            ErrorLogger.debug("Strategy", "📊 LEGACY_BUY: ${ts.symbol} | phase=$phase | entry=${entryScore.toInt()} (V3 will decide)")
        }

        // Compute top-up readiness directly in strategy — full signal access here
        val gainPctNow   = if (ts.position.isOpen && ts.position.entryPrice > 0)
            pct(ts.position.entryPrice, ts.ref) else 0.0
        val spikeNow     = detectSpikeTop(ts.history.toList(), ts.history.toList().map { it.ref }, gainPctNow)
        // V5.9.808 — operator triage: loosen the vol/pressure gates so the
        // bot can pyramid on more runners, not just the strongest. Was
        // vol≥35 / press≥45 — these tight gates were turning topUpReady
        // off on most meme winners. Operator mandate: 'increase position
        // size as it runs' — favour fast firing over surgical perfection.
        // BULL_FAN/BULL_FLAT EMA gate retained (don't pile into sideways).
        val topUpReadyNow = ts.position.isOpen
            && gainPctNow > 0
            && !exhaust
            && !spikeNow.isSpike
            && !spikeNow.isPostSpike
            && exitScore < 35.0
            && emafan.alignment in listOf(EmaAlignment.BULL_FAN, EmaAlignment.BULL_FLAT)
            && volScore >= 25.0
            && pressScore >= 30.0
            && ts.position.partialSoldPct < 75.0
            && mtf5m != MtfTrend.BEAR

        // ══════════════════════════════════════════════════════════════
        // IMPROVEMENT #3: SETUP QUALITY GRADING (A+ / B / C)
        // Calculate here so it's available in StrategyMeta for SmartSizer
        // ══════════════════════════════════════════════════════════════
        var setupQuality = "C"  // Default: basic setup
        var qualityScore = 0
        
        // Only compute for potential entries (BUY signal)
        if (signal == "BUY" && !ts.position.isOpen) {
            // Check for quality signals
            val chartPattern = primaryPattern8521
            if (chartPattern.pattern != ChartPattern.NONE && chartPattern.confidence >= 60) qualityScore += 3
            if (emafan.alignment == EmaAlignment.BULL_FAN) qualityScore += 2
            if (emafan.widening) qualityScore += 1  // Widening fan is extra bullish
            if (ts.safety.topHolderPct < 15) qualityScore += 2  // Excellent holder distribution
            else if (ts.safety.topHolderPct < 25) qualityScore += 1  // Good holder distribution
            if (volScore > 60) qualityScore += 2  // Strong volume
            else if (volScore > 50) qualityScore += 1
            if (pressScore > 65) qualityScore += 2  // Strong buy pressure
            else if (pressScore > 55) qualityScore += 1
            if (ts.holderGrowthRate > 5) qualityScore += 1  // Growing community
            
            // Deductions
            if (phase == "distribution") qualityScore -= 2
            if (phase == "overextended") qualityScore -= 2
            if (ts.safety.topHolderPct > 40) qualityScore -= 2  // Too concentrated
            if (volDiv) qualityScore -= 1  // Volume divergence (price up, vol down)
            
            setupQuality = when {
                qualityScore >= 7 -> "A+"   // Excellent setup
                qualityScore >= 5 -> "A"    // V5.9.90: strong setup (new tier)
                qualityScore >= 3 -> "B"    // V5.9.90: relaxed from 4 — good setup
                else -> "C"                  // Basic setup
            }
            
            if (setupQuality != "C") {
                ErrorLogger.info("Strategy", "⭐ ${ts.symbol}: Setup quality=$setupQuality (score=$qualityScore)")
            }
        }

        // Build final StrategyMeta
        val finalMeta = pm.copy(
            volScore         = volScore,
            pressScore       = pressScore,
            momScore         = momScore,
            exhaustion       = exhaust,
            curveStage       = curve.stageLabel,
            curveProgress    = curve.progressPct,
            whaleSummary     = whale.summary,
            velocityScore    = whale.velocityScore,
            emafanAlignment  = emafan.alignment.name,
            spikeDetected    = spikeNow.isSpike || spikeNow.isPostSpike,
            protectMode      = spikeNow.protectMode,
            topUpReady       = topUpReadyNow,
            setupQuality     = setupQuality,
            avgAtr           = avgAtrVal,
            rsi              = rsiVal,
            chartPattern     = primaryPattern8521.pattern.name,
            chartPatternConf = primaryPattern8521.confidence,
        )
        
        return StrategyResult(
            phase, signal,
            entryScore.coerceIn(0.0, 100.0),
            exitScore.coerceIn(0.0, 100.0),
            finalMeta
        )
    }
    
    /**
     * PRIORITY 2: Unified Candidate Decision Builder
     * 
     * Wraps the standard evaluate() and builds a CandidateDecision object
     * that serves as the single source of truth for trade decisions.
     * 
     * The Executor should call this method instead of evaluate() when
     * making BUY decisions to get a complete, unified view of all
     * scoring signals.
     * 
     * @param isPaperMode If true, Edge veto is relaxed to allow more learning trades
     * @param brain BotBrain for adaptive threshold learning (optional)
     */
    fun evaluateWithDecision(
        ts: TokenState,
        modeConf: AutoModeEngine.ModeConfig? = null,
        isPaperMode: Boolean = false,
        brain: BotBrain? = null,
    ): Pair<StrategyResult, CandidateDecision> {
        // Get base strategy result
        val result = evaluate(ts, modeConf)
        
        // Re-compute Edge analysis for the decision (already computed in evaluate, 
        // but we need the values for the decision object)
        val hist = ts.history.toList()
        val prices = hist.map { it.ref }
        
        // Handle bootstrap/thin_market early returns
        //
        // V5.9.787 — operator fix A.2: relax the hist.size<3 gate when the
        // token has strong fresh-launch signals (liq >= $15K AND entryScore >= 30).
        // Previously, fresh tokens with $247K liquidity (LOL) and score 41 (CATCH)
        // were rejected with "Insufficient data: early_unknown" purely because
        // they hadn't accumulated 3 candle snapshots yet. The candle requirement
        // is still enforced for thin/low-score tokens where lifecycle phase
        // genuinely matters; fresh, large, well-scored tokens go straight to
        // the hard-block gate below.
        //
        // V5.9.947 — PAPER-MODE LEARNING TIER. Operator V5.9.946 dump showed
        // FDG blocking 32/36 evals with "Insufficient" because PUMP_FUN_NEW
        // tokens with liq $2K-$15K and score 42-87 (CONDUIT, APR, TROLLGE,
        // 1billion, etc.) were getting bootstrap-rejected. The $15K liquidity
        // floor is correct for LIVE money (don't trade dust with real SOL)
        // but in PAPER it kills the AGI sample stream — exactly the failure
        // mode doctrine #87.1 ("dropped signal = dropped AGI sample") warns
        // against.
        //
        // PAPER tier: pass if EITHER
        //   • Strong fresh launch ($15K liq + score 30)  [pre-existing]
        //   • Decent learning sample ($2K liq + score 40) [new — paper only]
        // The pre-existing $15K live-grade gate is unchanged for live mode.
        // Hard blocks (rug/freeze/SL/MLrug) still fire on this path; we're
        // only relaxing the bootstrap-data gate, not the safety gates.
        val hasStrongFreshLaunchSignals =
            ts.lastLiquidityUsd >= 15_000.0 && result.entryScore >= 30.0
        // V5.9.1064 — drop score floor from 40 → 0 for paper bootstrap.
        // Snapshot: V3 scores are mostly negative/low in early trading.
        // score >= 40 requirement means nothing gets through bootstrapPass
        // in paper mode → "Insufficient data" blocks 100% of paper entries
        // → bot can't accumulate trades → stays at 6% WR forever (circular lock).
        // In paper mode we WANT to trade everything with $2K+ liq to learn.
        // Score-based filtering happens downstream in FDG and V3 gates.
        val hasPaperLearningSignals =
            isPaperMode &&
            ts.lastLiquidityUsd >= 2_000.0
        val bootstrapPass = hasStrongFreshLaunchSignals || hasPaperLearningSignals
        // V5.9.1002-FIX — bootstrapPass must also protect the result.phase branch.
        // V5.9.947 added bootstrapPass to bypass hist.size<3, but the condition:
        //   (hist.size < 3 && !bootstrapPass) || result.phase in ["bootstrap","thin_market"]
        // still blocks unconditionally via the right-side OR when result.phase=="bootstrap".
        // result.phase is set to "bootstrap" by LifecycleStrategy.evaluate() when
        // hist.size < minCandles (paper mode: minCandles=1, so hist.size=0 fires it).
        // Fresh PumpPortal tokens always have hist.size=0 on first intake → phase="bootstrap"
        // → blocked even with bootstrapPass=true → 0 FDG allow, 0 execs, bot starved.
        // FIX: if bootstrapPass is true, skip the phase check entirely.
        if (!bootstrapPass && result.phase in listOf("bootstrap", "thin_market")) {
            val decision = CandidateDecision.blocked(
                reason = "Insufficient data: ${result.phase}",
                meta = result.meta
            )
            return result to decision
        }
        if (hist.size < 3 && !bootstrapPass) {
            val decision = CandidateDecision.blocked(
                reason = "Insufficient data: thin_data hist=${hist.size}",
                meta = result.meta
            )
            return result to decision
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // HARD BLOCKS - These CANNOT be bypassed even in paper mode
        // Thresholds are LEARNED by BotBrain based on actual trade outcomes
        // ═══════════════════════════════════════════════════════════════════
        
        val hardBlockReason = checkHardBlocks(ts, result, brain)
        if (hardBlockReason != null) {
            ErrorLogger.info("Strategy", "🛑 ${ts.symbol}: HARD BLOCKED - $hardBlockReason")
            val decision = CandidateDecision.blocked(
                reason = IntakeUnknownTruth8418.strategyBlockedReason8418(hardBlockReason),  // V5.0.8418
                meta = result.meta
            )
            return result to decision
        }
        
        val edgePhase = EdgeOptimizer.detectMarketPhase(hist, prices)
        val pressScore = result.meta.pressScore
        val volScore = result.meta.volScore
        val edgeTiming = EdgeOptimizer.checkEntryTiming(edgePhase, hist, prices, pressScore)
        // V5.0.8207 — launch freshness from canonical birth evidence only (LaunchBirth8169), never from watchlist discovery.
        val edgeFilter = EdgeOptimizer.filterTrade(edgePhase, volScore, pressScore, edgeTiming, isPaperMode,
            isFresh = com.lifecyclebot.engine.truth.LaunchBirth8169.verifiedFresh8207(ts.mint))
        
        // ═══════════════════════════════════════════════════════════════════
        // EDGE VETO: Now handled inside filterTrade with isPaperMode flag
        // Paper mode has more lenient thresholds (buy% >= 40, timing advisory)
        // Live mode has strict thresholds (buy% >= 50, timing required)
        // ═══════════════════════════════════════════════════════════════════
        val edgeVeto = edgeFilter.quality == "SKIP"
        
        val edgeConfidence = EdgeOptimizer.calculateConfidence(
            edgePhase, edgeTiming,
            EdgeOptimizer.WeightedScore(result.entryScore, result.exitScore, emptyMap())
        )
        
        // ═══════════════════════════════════════════════════════════════════
        // QUALITY DETERMINATION
        // setupQuality = Technical setup quality from strategy (A+/A/B/C)
        // edgeQuality = Edge optimizer assessment (A/B/C/SKIP)
        // finalQuality = USE SETUP QUALITY (edge is separate concern)
        // ═══════════════════════════════════════════════════════════════════
        val setupQuality = result.meta.setupQuality
        val finalQuality = when {
            edgeVeto && !isPaperMode -> "SKIP"  // Edge veto only blocks in live mode
            else -> setupQuality  // Use setup quality directly - no downgrading
        }
        
        // Determine if trade should execute
        val rawSignal = result.signal
        val finalSignal = when {
            rawSignal == "BUY" && edgeVeto && !isPaperMode -> "WAIT"  // Edge veto only in live
            else -> rawSignal
        }
        
        // PAPER MODE FIX: Allow Edge vetoed trades for LEARNING purposes.
        // Paper mode needs to take these trades to learn if the veto was correct.
        // Live mode still respects Edge vetos strictly.
        //
        // ═══════════════════════════════════════════════════════════════════
        // V3 CONSISTENCY FIX: Even in paper mode, truly invalid setups should
        // NOT have shouldTrade=true. This fixes the contradictory state where:
        //   - edgeVeto=true + edge=SKIP + conf=0% + shouldTrade=true
        // 
        // HARD NO-TRADE RULE: These conditions force shouldTrade=false always:
        //   1. conf == 0% (zero confidence = no trade)
        //   2. Edge SKIP + low confidence (< 25%) in paper mode
        //   3. Edge veto in live mode (existing rule)
        // ═══════════════════════════════════════════════════════════════════
        val isZeroConfidence = edgeConfidence <= 0.0
        val isVeryLowConfidence = edgeConfidence < 25.0
        // V5.9.314: Selective paper-mode floors. V5.9.311 unblocked everything,
        // which restored volume but produced 11-loss streaks at 12% WR (worse
        // than random). These soft floors filter the noisiest garbage while
        // still allowing 5–10x the pre-V5.9.311 volume for layer learning.
        // V5.9.489 — operator: 'its blocking a lot of tokens before even learning
        // about them.' Paper mode is for LEARNING, not for protecting paper PnL.
        // V5.9.495z3 — operator: 'stupidly slow paper mode 2 trades open' on
        // 33% WR. Drop SKIP floor 10→5 so only truly-dead 0-4% conf gets
        // blocked. Drop quality=C floor 25→10 so anything ≥10% conf flows to
        // FluidLearningAI for layer training. Quality penalty + size cascade
        // floor (now 0.75 in paper) keep loss exposure tiny on weak setups.
        // V5.9.662 — operator: only meme/ShitCoin firing, Quality/BlueChip/
        // Moonshot/V3 silent. The 5%/10% paper floors were starving every
        // non-ShitCoin lane during paper learning because brand-new tokens
        // routinely score conf=8..9% on first eval. Drop both floors to 1%
        // in paper mode so Quality/BlueChip can collect labelled samples.
        // Live mode would never even hit this branch (isPaperMode=false),
        // so live behaviour is unchanged.
        val paperEdgeSkipFloor = isPaperMode && edgeVeto && edgeConfidence < 1.0
        val paperLowQualityFloor = isPaperMode && setupQuality == "C" && edgeConfidence < 1.0

        // V5.9.318: TradingCopilot life-coach overlay. Read-only consume of the
        // current coaching directive. Drives 4 dynamic effects:
        //   • EMERGENCY_BRAKE → hard-block any new entry (paper or live).
        //   • Confidence floor → respect Copilot's recommendedMinConfidence.
        //   • Conviction boost → applied ONLY for downstream sizing/scoring;
        //     does NOT bypass safety gates here.
        //   • Logged in blockReason so the user can SEE the coach reasoning.
        val copilot = com.lifecyclebot.engine.TradingCopilot.current()
        val copilotBrake = copilot.mood == com.lifecyclebot.engine.TradingCopilot.TradeMood.EMERGENCY_BRAKE
        val copilotConfFloor = copilot.recommendedMinConfidence
        // V5.9.337: During bootstrap, PROTECT floor only applies if we're past 70% progress.
        // Before that, paper mode must keep trading — the copilot floor was permanently blocking
        // entries because 24% WR locked the bot into PROTECT, which then raised the conf floor,
        // which blocked entries, which meant WR stayed at 24% → permanent handbrake loop.
        val copilotBootstrap = try { com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress() < 0.70 } catch (_: Exception) { true }
        val belowCopilotFloor = isPaperMode && edgeConfidence < copilotConfFloor && !copilotBootstrap

        val shouldTradeBase = when {
            // V5.9.716: Copilot emergency brake — hard-blocks LIVE entries OR paper entries once
            // past bootstrap (progress >= 0.70). During paper bootstrap, the brake must NOT halt
            // entries — we need trading volume to learn out of the loss streak. Sizing is still
            // cut to 0.5x via the sizingMultiplier path; only the hard-halt is lifted for paper.
            // Matches the same logic already applied to belowCopilotFloor (V5.9.337).
            copilotBrake && (!isPaperMode || !copilotBootstrap) -> false

            // HARD BLOCK: Zero confidence in LIVE mode only (paper still learns)
            isZeroConfidence && !isPaperMode -> false

            // HARD BLOCK: Edge SKIP + very low confidence — LIVE only.
            // V5.9.311: Paper mode allows these for learning (matches V5.9.198 era
            // 1000+ trades/day target). Quality penalty + smart sizing keep loss
            // exposure tiny on weak setups, while feeding the AI training funnel.
            edgeVeto && isVeryLowConfidence && !isPaperMode -> false

            // V5.9.314: Paper-mode soft floors — block obvious garbage but keep volume up.
            paperEdgeSkipFloor -> false
            paperLowQualityFloor -> false

            // V5.9.318: Copilot-set dynamic floor — overrides V5.9.314 floors when the
            // life coach wants tighter discipline (PROTECT mood pushes floor to 15%).
            belowCopilotFloor -> false

            // Paper mode: Allow edge vetoed trades if confidence is reasonable (learning)
            isPaperMode -> rawSignal == "BUY" && !ts.position.isOpen
            
            // Live mode: Respect all edge vetos strictly
            else -> rawSignal == "BUY" && !ts.position.isOpen && !edgeVeto
        }
        
        val blockReason = when {
            copilotBrake -> "🛑 Copilot EMERGENCY_BRAKE: ${copilot.advice.take(80)}"
            isZeroConfidence && !isPaperMode -> "Zero confidence (0%) = no trade [LIVE]"
            edgeVeto && isVeryLowConfidence && !isPaperMode -> "Edge veto + very low confidence (${edgeConfidence.toInt()}%) [LIVE]"
            paperEdgeSkipFloor -> "Paper floor: edge=SKIP + conf<5% (${edgeConfidence.toInt()}%)"
            paperLowQualityFloor -> "Paper floor: quality=C + conf<10% (${edgeConfidence.toInt()}%)"
            belowCopilotFloor -> "🧭 Copilot floor: conf=${edgeConfidence.toInt()}% < ${copilotConfFloor.toInt()}% (${copilot.mood.name})"
            rawSignal == "BUY" && edgeVeto && !isPaperMode -> "Edge veto: ${edgeFilter.reason}"
            rawSignal != "BUY" -> "Signal is $rawSignal, not BUY"
            ts.position.isOpen -> "Position already open"
            else -> ""
        }
        
        // Calculate quality penalty for sizing
        // FIX: Paper mode was too lenient - only counted severe flags
        // This caused tons of C-quality trades that lost money
        // Paper mode should still penalize low quality setups
        val isLowQuality = setupQuality == "C"
        val isUnknownPhase = result.phase.contains("unknown", ignoreCase = true)
        val isLowConfidence = edgeConfidence < 30.0
        val redFlagCount = if (isPaperMode) {
            // Paper mode: Still count quality flags, but slightly more lenient
            // C-quality alone is a flag, unknown phase is a flag
            listOf(
                isLowQuality,
                isUnknownPhase && isLowConfidence,  // Unknown + low conf is bad
            ).count { it }
        } else {
            listOf(isLowQuality, isUnknownPhase, isLowConfidence).count { it }
        }
        
        val qualityPenalty = when (redFlagCount) {
            3 -> 0.0     // All red flags = block
            2 -> 0.25    // 75% reduction
            1 -> 0.60    // 40% reduction
            else -> 1.0  // No penalty
        }
        
        val decision = CandidateDecision(
            entryScore = result.entryScore,
            exitScore = result.exitScore,
            phase = result.phase,
            signal = rawSignal,
            setupQuality = setupQuality,
            edgeQuality = edgeFilter.quality,
            finalQuality = finalQuality,  // Now matches setupQuality
            edgePhase = edgePhase.phase.name,
            edgeConfidence = edgeConfidence,
            isOptimalEntry = edgeTiming.isOptimalEntry,
            edgeVeto = edgeVeto,
            shouldTrade = shouldTradeBase && qualityPenalty > 0.0,
            finalSignal = finalSignal,
            blockReason = if (redFlagCount >= 3) "All quality gates failed" else blockReason,
            qualityPenalty = qualityPenalty,
            aiConfidence = edgeConfidence,
            meta = result.meta,
        )
        
        // Log decision for debugging - CONSISTENT quality naming
        if (rawSignal == "BUY" && !ts.position.isOpen) {
            ErrorLogger.info("Decision", "📊 ${ts.symbol}: " +
                "quality=$setupQuality | edge=${edgeFilter.quality} | " +
                "conf=${edgeConfidence.toInt()}% | " +
                "penalty=${qualityPenalty} | " +
                "shouldTrade=${decision.shouldTrade} | " +
                (if (decision.blockReason.isNotEmpty()) "blocked: ${decision.blockReason}" else ""))
        }
        
        return result to decision
    }

    // ═══════════════════════════════════════════════════════════════════
    // PRE-STRATEGY HARD ELIGIBILITY GATE
    // These are absolute blocks checked BEFORE any strategy processing.
    // They prevent wasted CPU on tokens that can never be traded.
    // ═══════════════════════════════════════════════════════════════════
    
    /**
     * Pre-strategy eligibility check. These blocks happen BEFORE:
     * - Phase scoring
     * - Edge scoring  
     * - Strategy generation
     * - Exploration overrides
     * 
     * Returns block reason if ineligible, null if OK to proceed.
     * 
     * V3 SELECTIVITY: Removed RUGCHECK_CRITICAL block.
     * This is now handled in V3 FatalRiskChecker where it belongs.
     */
    private fun preStrategyHardBlock(ts: TokenState, isPaperMode: Boolean): String? {
        val safety = ts.safety
        
        // 1. ZERO LIQUIDITY - Cannot trade, no pool exists
        if (ts.lastLiquidityUsd <= 0.0) {
            return "HARD_BLOCK_ZERO_LIQUIDITY"
        }
        
        // NOTE: RUGCHECK_CRITICAL (score ≤ 5) is now handled in V3 FatalRiskChecker
        // as EXTREME_RUG_CRITICAL. This is the correct architectural placement.
        // Removing the PRE-BLOCK here to avoid duplicate blocking paths.
        
        // 2. BANNED TOKEN - Known bad token from previous losses
        if (BannedTokens.isBanned(ts.mint)) {
            return "HARD_BLOCK_BANNED"
        }
        
        // 3. RUGGED CONTRACT - Deployer has rugged before
        if (RuggedContracts.isBlacklisted(ts.mint)) {
            return "HARD_BLOCK_RUGGED_DEPLOYER"
        }
        
        // 3b. COLLECTIVE BLACKLIST - Token reported by multiple AATE instances
        if (com.lifecyclebot.collective.CollectiveLearning.isBlacklisted(ts.mint)) {
            return "HARD_BLOCK_COLLECTIVE_BLACKLIST"
        }
        
        // 4. FREEZE AUTHORITY + LIVE MODE - Honeypot risk
        if (!isPaperMode && safety.freezeAuthorityDisabled == false) {
            return "HARD_BLOCK_FREEZE_AUTHORITY"
        }
        
        return null  // Eligible for strategy processing
    }

    // ═══════════════════════════════════════════════════════════════════
    // HARD BLOCKS - Safety-critical checks that CANNOT be bypassed
    // Thresholds are LEARNED by BotBrain based on actual trade outcomes
    // ═══════════════════════════════════════════════════════════════════
    
    /**
     * Check for hard block conditions that should NEVER be bypassed.
     * Returns the block reason if blocked, null if OK to trade.
     * 
     * Thresholds are dynamically learned by BotBrain:
     * - If trades at low rugcheck scores keep losing → raise threshold
     * - If trades at high top holder % keep losing → lower threshold
     * 
     * Paper mode has minimum floors to allow learning.
     * Live mode uses fully learned thresholds.
     */
    private fun checkHardBlocks(ts: TokenState, result: StrategyResult, brain: BotBrain? = null): String? {
        val safety = ts.safety
        val pressScore = result.meta.pressScore
        val isPaperMode = cfg().paperMode
        
        // Get learned thresholds from BotBrain (or use defaults)
        val learned = brain?.getLearnedThresholds()
        
        // Check if we're in bootstrap phase (< 30 trades) - be more lenient
        val isBootstrap = isPaperMode && (brain?.getTotalTradeCount() ?: 0) < 30
        
        // PAPER MODE: SKIP ALL HARD BLOCKS - We want MAXIMUM trades for learning
        // The AI learns from losses too, so let bad trades happen in paper mode
        if (isPaperMode) {
            // Only block literal 0 scores (API returned explicit block)
            if (safety.rugcheckScore == 0) {
                return "Rugcheck score 0/100 (confirmed dangerous)"
            }
            // Allow everything else in paper mode
            return null
        }
        
        // LIVE MODE ONLY BELOW THIS POINT

        // V5.0.4021: Strategy safety leniency is paper-only. Proven live edge
        // may shape tactics/size, but must not lower rugcheck/safety thresholds.
        val hasProvenEdge = false
        val isLenient = isBootstrap

        // 1. RUGCHECK BLOCKED - Score too low (dangerous token)
        // V5.9.495z5 — operator triage 06 May 2026 (live forensics screenshot):
        // "Goblin: HARD BLOCKED - Rugcheck score 1/100 (threshold=25 [live])"
        // — score=1 is the Rugcheck "PENDING / unknown / still calculating"
        // sentinel (see SolanaMarketScanner.evaluateRugcheck line 2677); the
        // scanner explicitly allows it through to other safety layers, but
        // this Strategy gate was treating it identically to score=1 "rugged".
        // Result: every fresh launch was hard-blocked in live for ~30 min
        // until Rugcheck finished its API analysis. Three changes:
        //  (a) Bypass the gate when score==1 — fall through to liquidity,
        //      buy-pressure, freeze-authority, and FDG checks.
        //  (b) Tighten the ceiling 25→10 so even the harshest learned
        //      threshold can no longer dominate live entries.
        //  (c) Drop the floor to 1 — operator: "live rugcheck min can be 5,
        //      realistically even lower, rugcheck is brutal". Only score=0
        //      (confirmed-dangerous) is unconditionally hard-blocked now.
        if (safety.rugcheckScore == 0) return "Rugcheck score 0/100 (confirmed dangerous)"
        // Nonzero provider scores are soft evidence. The lane-specific shape learner owns their learned refusal.
        
        // 2. LIQUIDITY - Must have minimum pool
        // V5.0.8418 — on the hydrated pool: a measured pool below the floor or a proven zero blocks; an unread pool
        // ($0 because no provider has answered yet) is a data deferral, not "Low liquidity $0".
        val minLiquidity = learned?.liquidityMin ?: 100.0
        IntakeUnknownTruth8418.strategyLiquidityBlock8418(ts, minLiquidity)?.let { return it }
        
        // 3. EXTREME SELL PRESSURE - Buy% below learned threshold
        val minBuyPressure = if (isLenient) 10.0 else (learned?.buyPressureMin ?: 18.0).coerceIn(15.0, 35.0)
        if (pressScore < minBuyPressure) {
            return "Extreme sell pressure (buy%=${pressScore.toInt()}, learned threshold=${minBuyPressure.toInt()})"
        }
        
        // 4. FREEZE AUTHORITY ENABLED - Token can be frozen (honeypot risk)
        if (safety.freezeAuthorityDisabled == false) {
            return "Freeze authority enabled (honeypot risk)"
        }
        
        // 5. MINT AUTHORITY ENABLED - More tokens can be minted (inflation risk)
        // Only block in LIVE mode with low rugcheck
        if (!isPaperMode && safety.mintAuthorityDisabled == false && safety.rugcheckScore < 50) {
            return "Mint authority enabled + low rugcheck (rug risk)"
        }
        
        // 6. BANNED TOKEN / DEPLOYER - Known bad actor (ALWAYS BLOCK)
        if (RuggedContracts.isBlacklisted(ts.mint)) {
            return "Contract blacklisted (previous rug)"
        }
        if (BannedTokens.isBanned(ts.mint)) {
            return "Token banned (repeated losses)"
        }
        // 6b. COLLECTIVE BLACKLIST - Reported by hive mind
        if (com.lifecyclebot.collective.CollectiveLearning.isBlacklisted(ts.mint)) {
            return "Collective blacklist (multiple AATE instances reported)"
        }
        
        // 7. HIGH DISTRIBUTION CONFIDENCE - Clear distribution phase with high confidence
        // Only block in LIVE mode - paper learns from these mistakes
        if (!isPaperMode) {
            val hist = ts.history.toList()
            if (hist.size >= 5) {
                val prices = hist.map { it.ref }
                val edgePhase = EdgeOptimizer.detectMarketPhase(hist, prices)
                
                // DISTRIBUTION + high confidence + sell pressure = clear dump
                if (edgePhase.phase == EdgeOptimizer.MarketPhase.DISTRIBUTION && 
                    edgePhase.confidence > 70.0 && 
                    pressScore < 40.0) {
                    return "High-confidence distribution (${edgePhase.confidence.toInt()}%) + sell pressure"
                }
                
                // DEAD phase with high confidence = token is dying
                // V5.0.7323 — DEAD compares the last 6 candles' volume with the
                // 6 before; under 12 candles the "older" window is the launch
                // spike itself, so every fresh launch that paused read DEAD at
                // 60-90% confidence. Judge DEAD only on a full comparison window.
                if (edgePhase.phase == EdgeOptimizer.MarketPhase.DEAD && 
                    edgePhase.confidence > 60.0 && hist.size >= 12) {
                    return "Token in DEAD phase (confidence ${edgePhase.confidence.toInt()}%)"
                }
            }
        }
        
        // 8. TOP HOLDER CONCENTRATION - Single holder owns too much
        // Use LEARNED threshold from BotBrain
        val maxTopHolder = if (isPaperMode) {
            (learned?.topHolderMax ?: 75.0).coerceIn(60.0, 85.0)  // Paper: 60-85% range
        } else {
            (learned?.topHolderMax ?: 55.0).coerceIn(40.0, 70.0)  // Live: 40-70% range
        }
        if (safety.topHolderPct > maxTopHolder) {
            return "Top holder owns ${safety.topHolderPct.toInt()}% (learned threshold=${maxTopHolder.toInt()}%)"
        }
        
        // 9. HARD BLOCKS FROM SAFETY REPORT - Only in LIVE mode
        if (!isPaperMode && safety.isBlocked && safety.hardBlockReasons.isNotEmpty()) {
            return "Safety: ${safety.hardBlockReasons.first()}"
        }
        
        return null  // No hard block
    }

    private enum class TradingMode { LAUNCH_SNIPE, RANGE_TRADE }

    // ─────────────────────────────────────────────────────────────────
    // Gates
    // ─────────────────────────────────────────────────────────────────

    /**
     * Smart established token scoring — replaces the blunt 30-day age penalty.
     *
     * Age is extended to no cutoff — tokens of any age are evaluated on merit.
     * The scoring system awards bonuses for healthy signals and penalises
     * poor signals, regardless of how old the token is.
     *
     * HOLDER GROWTH (most important signal for established tokens):
     *   Growing:   +12  — community expanding, demand increasing
     *   Flat:        0  — stable, neither good nor bad
     *   Declining:  −18  — exit liquidity forming, smart money leaving
     *   Falling fast: −30 — dump in progress, strong avoid
     *
     * LIQUIDITY DEPTH (exit risk):
     *   >$500K liq: +8   — can exit large positions without slippage
     *   $100K–500K: +4   — comfortable for most position sizes
     *   $50K–100K:   0   — acceptable
     *   $10K–50K:   −8   — thin, slippage risk on exit
     *   <$10K:      −20  — extreme exit risk, essentially illiquid
     *
     * VOLUME CONSISTENCY (activity check):
     *   Recent vol ≥ 80% of baseline: +6  — still being traded actively
     *   Recent vol ≥ 50%:              0  — acceptable
     *   Recent vol 25–50%:            −8  — interest fading
     *   Recent vol <25%:             −18  — dead market
     *
     * EMA STRUCTURE (trend):
     *   BULL_FAN:   +10  — uptrend regardless of age
     *   BULL_FLAT:   +4
     *   FLAT:          0  — neutral
     *   BEAR_FLAT:  −12
     *   BEAR_FAN:   −25  — sustained downtrend, strong avoid
     *
     * HOLDER COUNT vs PEAK (health check):
     *   Still near peak (>90%):     +5   — community intact
     *   Moderate decline (70–90%):   0
     *   Heavy decline (<70%):       −10  — significant holder exit
     *   Near ATL (<50% of peak):    −20  — most holders have left
     *
     * AGE BONUS (stability premium — older survived tokens proved themselves):
     *   30–90d:   +5   — survived the initial rug window
     *   90–180d:  +10  — proven survival, growing community trust
     *   180d+:    +15  — long-term project, very high holder conviction
     *
     * Note: The age bonus only applies when holder growth is non-negative.
     * A 180d token that's losing holders gets no age bonus.
     */
    private fun applyEstablishedTokenScore(
        entryScore: Double,
        ts: TokenState,
        tokenAgeMins: Double,
        hist: List<Candle>,
    ): Double {
        var score = entryScore
        val tokenAgeDays = tokenAgeMins / (60.0 * 24.0)

        // Only apply this logic to tokens with meaningful age (> 3 days)
        // Fresh launches are handled by LAUNCH_SNIPE mode and micro-cap gate
        if (tokenAgeDays < 3.0) return score

        val fan          = calcEmaFan(hist.map { it.ref })
        val holderGrowth = ts.holderGrowthRate  // % change, positive = growing
        val liqUsd       = ts.lastLiquidityUsd
        val peakHolders  = ts.peakHolderCount.coerceAtLeast(1)
        val curHolders   = hist.lastOrNull()?.holderCount ?: 0
        val holderRatio  = if (peakHolders > 0) curHolders.toDouble() / peakHolders else 1.0

        // Recent volume vs baseline
        val recentVol  = if (hist.size >= 3) hist.takeLast(3).map { it.vol }.average() else 0.0
        val baseVol    = if (hist.size >= 20) hist.takeLast(20).map { it.vol }.average() else recentVol
        val volRatio   = if (baseVol > 0) recentVol / baseVol else 1.0

        // ── Holder growth adjustment ───────────────────────────────────
        score += when {
            holderGrowth >  5.0  -> 12.0   // actively growing community
            holderGrowth >  1.0  ->  6.0   // slowly growing
            holderGrowth > -1.0  ->  0.0   // stable
            holderGrowth > -5.0  -> -18.0  // slowly declining
            else                 -> -30.0  // fast decline — exit liquidity forming
        }

        // ── Liquidity depth ────────────────────────────────────────────
        score += when {
            liqUsd > 500_000 ->  8.0
            liqUsd > 100_000 ->  4.0
            liqUsd >  50_000 ->  0.0
            liqUsd >  10_000 -> -8.0
            liqUsd >      0  -> -20.0  // essentially illiquid
            else             ->  0.0   // unknown — don't penalise missing data
        }

        // ── Volume consistency ─────────────────────────────────────────
        score += when {
            volRatio >= 0.80 ->  6.0
            volRatio >= 0.50 ->  0.0
            volRatio >= 0.25 -> -8.0
            else             -> -18.0
        }

        // ── EMA structure ──────────────────────────────────────────────
        score += when (fan.alignment) {
            EmaAlignment.BULL_FAN   -> 10.0
            EmaAlignment.BULL_FLAT  ->  4.0
            EmaAlignment.FLAT       ->  0.0
            EmaAlignment.BEAR_FLAT  -> -12.0
            EmaAlignment.BEAR_FAN   -> -25.0
        }

        // ── Holder count vs peak ───────────────────────────────────────
        if (curHolders > 0 && peakHolders > 0) {
            score += when {
                holderRatio >= 0.90 ->  5.0
                holderRatio >= 0.70 ->  0.0
                holderRatio >= 0.50 -> -10.0
                else                -> -20.0
            }
        }

        // ── Age stability bonus (only when community is healthy) ───────
        if (holderGrowth >= -1.0) {  // not declining
            score += when {
                tokenAgeDays >= 180 -> 15.0
                tokenAgeDays >=  90 -> 10.0
                tokenAgeDays >=  30 ->  5.0
                else                ->  0.0
            }
        }

        return score.coerceIn(0.0, 100.0)
    }

    private fun passesGates(hist: List<Candle>, ts: TokenState): Boolean {
        val latest = hist.last()
        val isPaperMode = cfg().paperMode
        
        if (latest.priceUsd <= 0) return false
        
        // PAPER MODE: Very lenient - we want to learn from more tokens
        if (isPaperMode) {
            // Only require price exists and some minimal volume
            if (latest.vol < 1.0 && hist.size > 5) return false
            return true  // Skip all other gates in paper mode
        }
        
        // V5.0.7306 §UNKNOWN_VOLUME_IS_NOT_ZERO_VOLUME.
        // Every fallback price path (synthesized pair, Birdeye overview,
        // pump.fun frontend, open-position tick) appends a candle with
        // volumeH1 = volume24h = 0 because it has no volume field at all.
        // 5.0.7305 live: SYNTH_PAIR_SOURCE_PRESERVED_7271=3078 and ~800 of 862
        // pre-FDG rejects were "Insufficient data: thin_market" — the gates
        // below read "no volume reported" as "no volume traded" and refused
        // every token whose last few prices came from a fallback. Volume is
        // judged only on candles that carry a volume reading. With none at
        // all, the token's known liquidity is the thin-market test instead.
        val c = cfg()
        val volHist = hist.filter { it.volumeH1 > 0.0 || it.volume24h > 0.0 }
        val lastVol = volHist.lastOrNull()
        if (lastVol != null) {
            if (lastVol.vol < 10.0 && volHist.size > 5) return false
        } else if (hist.size > 5) {
            val liq = ts.lastLiquidityUsd
            if (!liq.isFinite() || liq < c.minLiquidityUsd) return false
            try { PipelineHealthCollector.labelInc("THIN_MARKET_VOLUME_UNREPORTED_LIQ_PASS_7306") } catch (_: Throwable) {}
        }

        // v4.4: Signal-based liquidity gate — replaces crude time filter
        // Thin markets = wide spreads, easy manipulation, rug risk
        if (c.liquidityGateEnabled && volHist.size > 8) {
            val recentVol = sma(volHist.takeLast(3).map { it.vol }).coerceAtLeast(1.0)
            val baseVol   = sma(volHist.takeLast(12).map { it.vol }).coerceAtLeast(1.0)
            // Absolute floor: if recent volume is negligible, skip
            if (recentVol < c.minLiquidityUsd / 100.0) return false
            // Relative floor: if volume has completely dried up vs baseline, skip
            if (volHist.size > 10 && recentVol / baseVol < c.minVolLiqRatio) return false
        }
        // Hard gate: rapid holder decline + dying volume = slow bleed
        // (This is a hard block; applyEstablishedTokenScore handles graduated penalties)
        if (hist.size >= 20 && volHist.size >= 20) {
            val rh = hist.takeLast(3).map { it.holderCount }.filter { it > 0 }
            val eh = hist.takeLast(10).take(5).map { it.holderCount }.filter { it > 0 }
            if (rh.isNotEmpty() && eh.isNotEmpty()) {
                val rv2 = sma(volHist.takeLast(3).map { it.vol }).coerceAtLeast(1.0)
                val bv2 = sma(volHist.takeLast(20).map { it.vol }).coerceAtLeast(1.0)
                // Only hard-block on severe decline: >15% holder drop AND vol <30% baseline
                if (rh.average() < eh.average() * 0.85 && rv2 < bv2 * 0.30) return false
            }
        }
        return true
    }

    // ─────────────────────────────────────────────────────────────────
    // Pullback entry detector
    // ─────────────────────────────────────────────────────────────────

    private fun isPullbackEntry(hist: List<Candle>, prices: List<Double>): Boolean {
        if (prices.size < 8 || hist.size < 8) return false
        val cur   = prices.last()
        val high5 = prices.takeLast(5).max()
        val move5 = pct(prices.getOrElse(prices.size - 6) { prices.first() }.coerceAtLeast(1e-12), high5)
        if (move5 < 15.0) return false
        val retrace = pct(high5, cur)
        if (retrace > -10.0 || retrace < -40.0) return false
        val recentBr = hist.takeLast(2).map { it.buyRatio }
        val brRecovering = recentBr.size >= 2 && recentBr.last() > recentBr.first()
        val pumpVol = hist.takeLast(6).take(3).sumOf { it.vol }
        val dipVol  = hist.takeLast(3).sumOf { it.vol }
        val volDecl = dipVol < pumpVol * 0.80
        val fanOk   = calcEmaFan(prices).alignment in listOf(EmaAlignment.BULL_FAN, EmaAlignment.BULL_FLAT)
        return brRecovering && volDecl && fanOk
    }

    // ─────────────────────────────────────────────────────────────────
    // MODE 1 — Launch phase detection (v4: micro-cap holder gate)
    // ─────────────────────────────────────────────────────────────────

    private fun detectLaunchPhase(
        hist: List<Candle>,
        prices: List<Double>,
        ageMins: Double,
    ): Pair<String, StrategyMeta> {
        val sz      = prices.size
        val current = prices.last()
        // V5.9.681 — guard sz<2 (SPANCER crash 20:20:37: only 1 candle → -1 index).
        // detectLaunchPhase can be invoked on a freshly-intaked token with a
        // single price tick; the rest of the function tolerates a flat `prev`
        // since move4/move8/ema8 all gate on their own `size >= 2`.
        val prev    = if (sz >= 2) prices[sz - 2] else current

        val w4    = prices.takeLast(4)
        val w8    = prices.takeLast(8)
        val move4 = if (w4.size >= 2) pct(w4.first(), current) else 0.0
        val move8 = if (w8.size >= 2) pct(w8.first(), current) else 0.0

        val ema8val         = ema(prices.takeLast(10), 8)
        val recentRed       = current < prev
        val recentBuyRatios = hist.takeLast(3).map { it.buyRatio }
        val avgBuyRatio     = if (recentBuyRatios.isNotEmpty()) recentBuyRatios.average() else 0.5
        val latestHolders   = hist.last().holderCount

        val meta = StrategyMeta(
            move3Pct   = move4,
            move8Pct   = move8,
            rangePct   = 0.0,
            posInRange = 50.0,
            lowerHighs = false,
            breakdown  = false,
            ema8       = ema8val,
        )

        val phase = when {
            // v4: block entry until meaningful distribution exists
            latestHolders in 1..149 -> "micro_cap_wait"

            move4 < 15.0 && avgBuyRatio > 0.62 && ageMins < 5.0 -> "pre_pump"
            move4 in 5.0..40.0 && avgBuyRatio > 0.55             -> "pumping"
            move8 > 20.0 && recentRed && avgBuyRatio > 0.48       -> "pump_pullback"
            move4 > 40.0                                           -> "overextended"
            avgBuyRatio < 0.42 && move4 < 0.0                     -> "dying"
            else                                                   -> "early_unknown"
        }

        return phase to meta
    }

    // ─────────────────────────────────────────────────────────────────
    // MODE 2 — Range phase detection (v4: chop filter + strong reclaim)
    // ─────────────────────────────────────────────────────────────────

    private fun detectRangePhase(
        hist: List<Candle>,
        prices: List<Double>,
    ): Pair<String, StrategyMeta> {
        val sz      = prices.size
        val current = prices.last()
        val prev    = if (sz >= 2) prices[sz - 2] else current

        val w8  = prices.takeLast(8)
        val w12 = prices.takeLast(12)
        val w20 = prices.takeLast(20)

        val move3    = if (sz >= 4) pct(prices[sz - 4], current) else 0.0
        val move8    = if (w8.size >= 2) pct(w8.first(), current) else 0.0
        val std12    = stddev(w12)
        val mean12   = sma(w12).coerceAtLeast(1e-12)
        val rangePct = (std12 / mean12) * 100.0
        val high12   = w12.max()
        val low12    = w12.min()
        val posRng   = if (high12 == low12) 50.0
                       else ((current - low12) / (high12 - low12)) * 100.0

        val lowerHighs = lowerHighsBy3rds(w20, 9)
        val recentRed  = current < prev
        val ema8val    = ema(prices.takeLast(12), 8)
        val ema21val   = ema(prices.takeLast(28), 21)
        val breakdown  = current < low12 * 0.975
        val emafan     = calcEmaFan(prices)

        // v4: Chop detection — Punch-type oscillating range
        val isChoppy = rangePct in 8.0..15.0
            && posRng in 30.0..70.0
            && emafan.alignment == EmaAlignment.FLAT
            && hist.takeLast(6).let { recent ->
                val vols = recent.map { it.vol }
                vols.isNotEmpty() && vols.max() < vols.average() * 1.3
            }

        // v4: Strong reclaim detection — táng zǐ bīng fǎ pattern
        val isStrongReclaim = detectStrongReclaim(hist, prices, ema8val, ema21val, current)

        val meta = StrategyMeta(
            move3Pct   = move3,
            move8Pct   = move8,
            rangePct   = rangePct,
            posInRange = posRng,
            lowerHighs = lowerHighs,
            breakdown  = breakdown,
            ema8       = ema8val,
        )

        var phase = "unknown"
        when {
            isChoppy                                                    -> phase = "choppy_range"
            rangePct < 12.0 && w12.size >= 10 && emafan.score >= 0.0  -> phase = "range"
            move8 in 10.0..35.0 && rangePct in 8.0..18.0               -> phase = "cooling"
            lowerHighs && posRng > 50                                   -> phase = "distribution"
            move3 > 20.0 && posRng > 80.0 && recentRed                 -> phase = "expansion_peak"
        }

        if (breakdown || (lowerHighs && current < ema8val * 0.93)) phase = "breakdown"
        if (phase == "breakdown" && current > ema8val && current > ema21val && !recentRed)
            phase = "reclaim_attempt"

        // v4: Upgrade to strong_reclaim if pattern confirmed
        if (phase == "reclaim_attempt" && isStrongReclaim) phase = "strong_reclaim"

        return phase to meta
    }

    /**
     * v4: High-quality reclaim setup detector (táng zǐ bīng fǎ pattern).
     * Requires: meaningful crash → double-bottom or mid-reclaim →
     * volume expanding on recovery → buyers in control → EMA positive.
     */
    private fun detectStrongReclaim(
        hist: List<Candle>,
        prices: List<Double>,
        ema8: Double,
        ema21: Double,
        current: Double,
    ): Boolean {
        if (prices.size < 16) return false
        val w16 = prices.takeLast(16)

        val crashLow  = w16.min()
        val precrash  = w16.take(4).average()
        val crashMag  = pct(precrash, crashLow)
        if (crashMag > -15.0) return false  // need a real crash to reclaim from

        // Double-bottom: two lowest values within 3% of each other
        val sorted       = w16.sorted()
        val bottomRange  = if (sorted[0] > 0) (sorted[1] - sorted[0]) / sorted[0] * 100.0 else -99.0
        val hasDoubleBot = bottomRange < 3.0

        // Volume expanding on recovery vs crash
        val halfIdx     = hist.size - 8
        val crashVol    = if (halfIdx > 0) hist.subList(halfIdx, hist.size - 4).sumOf { it.vol } else 1.0
        val recovVol    = hist.takeLast(4).sumOf { it.vol }
        val volExpanding = recovVol > crashVol * 0.8

        // Price above midpoint of crash
        val precrashHigh = w16.take(6).max()
        val midpoint     = crashLow + (precrashHigh - crashLow) * 0.50
        val aboveMid     = current > midpoint

        // Buyers in control
        val buyControl = hist.takeLast(3).all { it.buyRatio > 0.50 }

        // EMA alignment not still broken
        val emaOk = current > ema8 && ema8 > ema21 * 0.98

        return (hasDoubleBot || aboveMid) && volExpanding && buyControl && emaOk
    }

    private fun lowerHighsBy3rds(values: List<Double>, n: Int = 9): Boolean {
        if (values.size < n) return false
        val seg   = values.takeLast(n)
        val third = n / 3
        val h1    = seg.subList(0,         third).max()
        val h2    = seg.subList(third,     third * 2).max()
        val h3    = seg.subList(third * 2, seg.size).max()
        return h3 < h2 * 0.97 && h2 < h1 * 0.97
    }

    // ─────────────────────────────────────────────────────────────────
    // v4 New Indicators
    // ─────────────────────────────────────────────────────────────────

    enum class EmaAlignment { BULL_FAN, BULL_FLAT, FLAT, BEAR_FLAT, BEAR_FAN }

    data class EmaFanSignal(
        val alignment: EmaAlignment,
        val score: Double,
        val spreadPct: Double,
        val widening: Boolean,
    )

    // ─────────────────────────────────────────────────────────────────
    // V5: Winning Pump.fun Pattern Detection
    // ─────────────────────────────────────────────────────────────────
    
    /**
     * Winning Pump.fun Pattern Signal - based on user-identified profitable setups:
     * 1. EMA Bullish Fan: EMA5 > EMA10 > EMA20 (mandatory)
     * 2. Low top-holder concentration: < 25% (ideal < 20%)
     * 3. Steady uptrend: Price consistently above EMA20
     * 4. Healthy RSI: 50-80 range (not overbought, not oversold)
     * 5. Positive holder growth: New wallets joining
     */
    data class WinningPatternSignal(
        val isWinningSetup: Boolean,
        val score: Double,           // 0-100 - how well it matches the pattern
        val hasEmaFan: Boolean,
        val hasGoodHolderDist: Boolean,
        val hasSteadyUptrend: Boolean,
        val hasHealthyMomentum: Boolean,
        val hasPositiveGrowth: Boolean,
        val details: String,
    )
    
    /**
     * Detect if token matches winning pump.fun patterns.
     * Based on analysis of MOONDO (+6960%), Optimistic (+10590%), etc.
     */
    private fun detectWinningPattern(
        ts: TokenState,
        prices: List<Double>,
        hist: List<Candle>,
        emafan: EmaFanSignal,
    ): WinningPatternSignal {
        if (prices.size < 20 || hist.size < 8) {
            return WinningPatternSignal(false, 0.0, false, false, false, false, false, "Insufficient data")
        }
        
        val details = mutableListOf<String>()
        var patternScore = 0.0
        
        // 1. EMA Bullish Fan (MANDATORY for winning setup)
        val hasEmaFan = emafan.alignment == EmaAlignment.BULL_FAN
        val hasWideningFan = hasEmaFan && emafan.widening
        if (hasWideningFan) {
            patternScore += 30.0
            details.add("EMA_FAN_WIDENING")
        } else if (hasEmaFan) {
            patternScore += 20.0
            details.add("EMA_FAN")
        }
        
        // 2. Top Holder Concentration (from TokenState safety data)
        val topHolderPct = ts.safety.topHolderPct
        val hasGoodHolderDist = topHolderPct < 25.0
        when {
            topHolderPct < 15.0 -> { patternScore += 20.0; details.add("TOP_HOLD_<15%") }
            topHolderPct < 20.0 -> { patternScore += 15.0; details.add("TOP_HOLD_<20%") }
            topHolderPct < 25.0 -> { patternScore += 10.0; details.add("TOP_HOLD_<25%") }
            topHolderPct < 35.0 -> { patternScore += 0.0 }  // Neutral
            else -> { patternScore -= 10.0; details.add("HIGH_CONCENTRATION") }
        }
        
        // 3. Steady Uptrend - Price above EMA20 for majority of recent candles
        val ema20 = ema(prices.takeLast(22), 20)
        val recentPrices = prices.takeLast(10)
        val candlesAboveEma20 = recentPrices.count { it > ema20 }
        val uptrendRatio = candlesAboveEma20.toDouble() / recentPrices.size
        val hasSteadyUptrend = uptrendRatio >= 0.7  // 70%+ above EMA20
        when {
            uptrendRatio >= 0.9 -> { patternScore += 15.0; details.add("STRONG_UPTREND") }
            uptrendRatio >= 0.7 -> { patternScore += 10.0; details.add("STEADY_UPTREND") }
            uptrendRatio >= 0.5 -> { patternScore += 5.0 }
            else -> { patternScore -= 5.0 }
        }
        
        // 4. Healthy Momentum (RSI proxy via buy ratio)
        // RSI 50-80 = healthy momentum, not overbought
        val recentBuyRatios = hist.takeLast(5).map { it.buyRatio }
        val avgBuyRatio = recentBuyRatios.average()
        val rsiProxy = avgBuyRatio * 100  // Convert to 0-100 scale
        val hasHealthyMomentum = rsiProxy in 50.0..80.0
        when {
            rsiProxy in 55.0..75.0 -> { patternScore += 15.0; details.add("IDEAL_RSI") }
            rsiProxy in 50.0..80.0 -> { patternScore += 10.0; details.add("HEALTHY_RSI") }
            rsiProxy > 85.0 -> { patternScore -= 10.0; details.add("OVERBOUGHT") }
            rsiProxy < 45.0 -> { patternScore -= 10.0; details.add("WEAK_MOMENTUM") }
        }
        
        // 5. Positive Holder Growth
        val holderGrowth = ts.holderGrowthRate
        val hasPositiveGrowth = holderGrowth > 0
        when {
            holderGrowth >= 10.0 -> { patternScore += 20.0; details.add("HOLDER_BOOM") }
            holderGrowth >= 5.0 -> { patternScore += 15.0; details.add("HOLDER_GROWING") }
            holderGrowth >= 0.0 -> { patternScore += 5.0; details.add("HOLDER_STABLE") }
            holderGrowth < -5.0 -> { patternScore -= 15.0; details.add("HOLDER_EXODUS") }
        }
        
        // Determine if this is a winning setup (need EMA fan + at least 2 other signals)
        val positiveSignals = listOf(hasEmaFan, hasGoodHolderDist, hasSteadyUptrend, hasHealthyMomentum, hasPositiveGrowth).count { it }
        val isWinningSetup = hasEmaFan && positiveSignals >= 3
        
        // Bonus for having ALL signals
        if (positiveSignals == 5) {
            patternScore += 10.0
            details.add("PERFECT_SETUP")
        }
        
        return WinningPatternSignal(
            isWinningSetup = isWinningSetup,
            score = patternScore.coerceIn(0.0, 100.0),
            hasEmaFan = hasEmaFan,
            hasGoodHolderDist = hasGoodHolderDist,
            hasSteadyUptrend = hasSteadyUptrend,
            hasHealthyMomentum = hasHealthyMomentum,
            hasPositiveGrowth = hasPositiveGrowth,
            details = details.joinToString("|"),
        )
    }

    // ─────────────────────────────────────────────────────────────────
    // V5: Classic Chart Pattern Detection
    // ─────────────────────────────────────────────────────────────────
    
    enum class ChartPattern {
        NONE,
        DOUBLE_BOTTOM,      // W pattern - bullish reversal
        CUP_AND_HANDLE,     // U shape with small pullback - bullish continuation
        BULL_FLAG,          // Strong move up + tight consolidation - bullish continuation
        ASCENDING_TRIANGLE, // Higher lows, flat resistance - bullish
    }
    
    data class ChartPatternSignal(
        val pattern: ChartPattern,
        val confidence: Double,     // 0-100
        val entryBoost: Double,     // Score boost to apply
        val details: String,
    )

    enum class MtfTrend { BULL, BEAR, NEUTRAL }

    /** Each value describes observed bars at one real interval; an unavailable indicator abstains. */
    data class ChartFrame8521(
        val bars: Int,
        val observedThroughMs: Long,
        val ema: EmaFanSignal?,
        val pattern: ChartPatternSignal?,
        val volumeScore: Double?,
        val volumeDivergence: Boolean?,
        val movePct: Double?,
        val lastThreeLows: List<Double>,
        val lastClose: Double,
        val pool: String,
    )

    companion object {
    /** Existing calculation moved out of evaluate to keep its device verifier budget bounded. */
    internal fun currentRsi8521(prices: List<Double>): Double {
        val window = prices.takeLast(15)
        if (window.size < 15 || window.any { !it.isFinite() || it <= 0.0 }) return 50.0
        var gains = 0.0
        var losses = 0.0
        for (i in 1 until window.size) {
            val change = window[i] - window[i - 1]
            if (change > 0.0) gains += change else losses -= change
        }
        // Both means have the same fourteen-period denominator. Averaging only
        // winning/losing periods separately discarded how often each occurred.
        val scale = maxOf(gains, losses)
        if (scale <= 0.0 || !scale.isFinite()) return 50.0
        val up = gains / scale
        val down = losses / scale
        return 100.0 * up / (up + down)
    }

    /** Reuses the strategy's existing indicators for both current scoring and immutable Cortex votes. */
    internal fun chartFrames8521(ts: TokenState, nowMs: Long): Map<Frame8521, ChartFrame8521> =
        Frame8521.values().mapNotNull { frame ->
            chartFrame8521(MultiTimeframeCharts8521.snapshot8521(ts, frame, nowMs))?.let { frame to it }
        }.toMap().also { frames ->
            ts.decisionCharts9097 = com.lifecyclebot.engine.truth.DecisionCharts9097(
                ts.mint, nowMs, System.currentTimeMillis(), frames)
        }

    internal fun chartFrame8521(candles: List<Candle>): ChartFrame8521? {
        if (candles.size < 3) return null
        val interval = candles.last().intervalMs8521.takeIf { it > 0L } ?: return null
        // Indicators must not compress a feed outage or a known venue switch into one apparent price move.
        val afterGap = (1 until candles.size).lastOrNull { candles[it].ts - candles[it - 1].ts != interval ||
            candles[it - 1].intervalMs8521 != interval } ?: 0
        val pools = candles.map { com.lifecyclebot.engine.truth.CandleCoverage8284.tagOf8284(it)?.pool.orEmpty() }
        val latestPool = pools.lastOrNull { it.isNotBlank() }.orEmpty()
        val afterVenue = if (latestPool.isBlank()) 0 else pools.indexOfLast { it.isNotBlank() && it != latestPool } + 1
        val observed = candles.drop(maxOf(afterGap, afterVenue))
        if (observed.size < 3) return null
        val prices = observed.map { it.ref }
        if (prices.any { !it.isFinite() || it <= 0.0 }) return null
        val measuredVolume = observed.takeLast(12).all { it.periodVolumeUsd8521?.let { v -> v.isFinite() && v >= 0.0 } == true }
        return ChartFrame8521(observed.size, observed.last().ts + interval,
            if (prices.size >= 22) calcEmaFan(prices) else null,
            if (prices.size >= 15) detectChartPattern(prices, observed) else null,
            if (measuredVolume) volumeScore(observed) else null,
            if (measuredVolume && prices.size >= 6) volumeDivergence(observed, prices) else null,
            (prices.last() / prices.takeLast(22).first() - 1.0) * 100.0,
            observed.takeLast(3).map { it.lowUsd },
            prices.last(), latestPool.takeIf { p -> p.isNotEmpty() && pools.takeLast(3).all { it == p } }.orEmpty())
    }

    /** Macro context is a bounded score, never an admission veto or a substitute for execution/rug truth. */
    internal fun macroContext8521(charts: Map<Frame8521, ChartFrame8521>): Double {
        val macro = listOfNotNull(charts[Frame8521.H1], charts[Frame8521.H4]).ifEmpty { listOfNotNull(charts[Frame8521.M15]) }
        if (macro.isEmpty()) return 0.0
        return macro.map { chart ->
            val trend = chart.ema?.score ?: chart.movePct?.coerceIn(-50.0, 50.0) ?: 0.0
            trend + (chart.pattern?.entryBoost ?: 0.0) - if (chart.volumeDivergence == true) 20.0 else 0.0
        }.average().times(0.16).coerceIn(-8.0, 8.0)
    }
    
    /**
     * Detect classic bullish chart patterns that precede big moves.
     * These are time-tested patterns that work across all markets.
     */
    private fun detectChartPattern(
        prices: List<Double>,
        hist: List<Candle>,
    ): ChartPatternSignal {
        if (prices.size < 15) {
            return ChartPatternSignal(ChartPattern.NONE, 0.0, 0.0, "Insufficient data")
        }
        
        // Try each pattern detector and return the strongest match
        val doubleBottom = detectDoubleBottom(prices, hist)
        val cupHandle = detectCupAndHandle(prices, hist)
        val bullFlag = detectBullFlag(prices, hist)
        
        // Return the pattern with highest confidence
        return listOf(doubleBottom, cupHandle, bullFlag)
            .maxByOrNull { it.confidence } 
            ?: ChartPatternSignal(ChartPattern.NONE, 0.0, 0.0, "No pattern")
    }
    
    /**
     * Double Bottom (W Pattern) - Classic bullish reversal
     * 
     * Structure:
     * 1. First low (left bottom)
     * 2. Recovery peak (neckline)
     * 3. Second low near first low level (right bottom)
     * 4. Break above neckline = confirmation
     * 
     * Entry: On break above neckline or during second bottom formation
     */
    private fun detectDoubleBottom(
        prices: List<Double>,
        hist: List<Candle>,
    ): ChartPatternSignal {
        if (prices.size < 12) return ChartPatternSignal(ChartPattern.NONE, 0.0, 0.0, "")
        
        val window = prices.takeLast(15)
        val windowHist = hist.takeLast(15)
        
        // Find the two lowest points
        val minIdx1 = window.indices.minByOrNull { window[it] } ?: return noPattern()
        val low1 = window[minIdx1]
        
        // Find second low (must be at least 3 candles away from first)
        val searchRange = window.indices.filter { kotlin.math.abs(it - minIdx1) >= 3 }
        if (searchRange.isEmpty()) return noPattern()
        
        val minIdx2 = searchRange.minByOrNull { window[it] } ?: return noPattern()
        val low2 = window[minIdx2]
        
        // Lows must be within 5% of each other
        val lowDiff = kotlin.math.abs(low1 - low2) / kotlin.math.min(low1, low2) * 100
        if (lowDiff > 5.0) return noPattern()
        
        // Find the peak between the two lows (neckline)
        val peakRange = if (minIdx1 < minIdx2) (minIdx1 + 1 until minIdx2) else (minIdx2 + 1 until minIdx1)
        if (peakRange.isEmpty()) return noPattern()
        
        val peakIdx = peakRange.maxByOrNull { window[it] } ?: return noPattern()
        val neckline = window[peakIdx]
        
        // Neckline must be meaningfully higher than lows (at least 8%)
        val necklineLift = (neckline - kotlin.math.min(low1, low2)) / kotlin.math.min(low1, low2) * 100
        if (necklineLift < 8.0) return noPattern()
        
        // Current price position
        val currentPrice = prices.last()
        val priceVsNeckline = (currentPrice - neckline) / neckline * 100
        
        // Confidence based on pattern quality
        var confidence = 50.0
        
        // Tighter bottoms = higher confidence
        if (lowDiff < 2.0) confidence += 15.0
        else if (lowDiff < 3.5) confidence += 10.0
        
        // Volume confirmation: second bottom should have less selling volume
        if (windowHist.size >= 12) {
            val firstBottomVol = windowHist.getOrNull(minOf(minIdx1, minIdx2))?.periodVolumeUsd8521
            val secondBottomVol = windowHist.getOrNull(maxOf(minIdx1, minIdx2))?.periodVolumeUsd8521
            if (firstBottomVol != null && secondBottomVol != null && firstBottomVol.isFinite() && firstBottomVol > 0.0 &&
                secondBottomVol.isFinite() && secondBottomVol >= 0.0 && secondBottomVol < firstBottomVol * 0.8) {
                confidence += 15.0  // Bullish divergence
            }
        }
        
        // Breaking neckline = strongest signal
        if (priceVsNeckline > 2.0) confidence += 20.0
        else if (priceVsNeckline > -3.0) confidence += 10.0  // Near neckline
        
        if (confidence < 50.0) return noPattern()
        
        val boost = when {
            confidence >= 80.0 -> 25.0
            confidence >= 65.0 -> 18.0
            confidence >= 50.0 -> 12.0
            else -> 0.0
        }
        
        return ChartPatternSignal(
            pattern = ChartPattern.DOUBLE_BOTTOM,
            confidence = confidence.coerceIn(0.0, 100.0),
            entryBoost = boost,
            details = "W_BOTTOM|lows=${lowDiff.toInt()}%_diff|neck_lift=${necklineLift.toInt()}%"
        )
    }
    
    /**
     * Cup and Handle - Bullish continuation pattern
     * 
     * Structure:
     * 1. Rounded bottom (the cup) - gradual decline then gradual recovery
     * 2. Small pullback near highs (the handle)
     * 3. Breakout from handle = entry signal
     */
    private fun detectCupAndHandle(
        prices: List<Double>,
        hist: List<Candle>,
    ): ChartPatternSignal {
        if (prices.size < 15) return noPattern()
        
        val window = prices.takeLast(18)
        val windowHist = hist.takeLast(window.size)
        
        // Cup needs: high -> low -> high structure
        val startHigh = window.take(4).max()
        val midLow = window.drop(4).take(8).min()
        val endHigh = window.takeLast(5).max()
        
        // Cup depth: should be 15-50% from high to low
        val cupDepth = (startHigh - midLow) / startHigh * 100
        if (cupDepth < 12.0 || cupDepth > 55.0) return noPattern()
        
        // Recovery: end high should be close to start high (within 10%)
        val recoveryPct = (endHigh - startHigh) / startHigh * 100
        if (recoveryPct < -12.0) return noPattern()  // Didn't recover enough
        
        // Check for handle: small pullback (3-12%) from recent high
        val recentHigh = window.takeLast(8).max()
        val currentPrice = prices.last()
        val handleDepth = (recentHigh - currentPrice) / recentHigh * 100
        
        // Handle should be shallow (3-12% pullback)
        val hasHandle = handleDepth in 3.0..15.0
        
        // Cup should be rounded (not V-shaped)
        // Check if middle prices are between high and low (not sharp V)
        val midPrices = window.drop(3).take(10)
        val avgMid = midPrices.average()
        val expectedMid = (startHigh + midLow) / 2
        val isRounded = avgMid > midLow * 1.05  // Middle should be above the low
        
        if (!isRounded) return noPattern()
        
        var confidence = 45.0
        
        // Better cup shape
        if (cupDepth in 20.0..40.0) confidence += 15.0
        
        // Good recovery
        if (recoveryPct > -5.0) confidence += 15.0
        
        // Has handle formation
        if (hasHandle) confidence += 20.0
        
        // Volume declining during cup, increasing on recovery
        if (windowHist.size >= 15 && windowHist.all { it.periodVolumeUsd8521?.let { v -> v.isFinite() && v >= 0.0 } == true }) {
            val cupVol = windowHist.drop(4).take(6).map { requireNotNull(it.periodVolumeUsd8521) }.average()
            val recoveryVol = windowHist.takeLast(4).map { requireNotNull(it.periodVolumeUsd8521) }.average()
            if (recoveryVol > cupVol * 1.2) confidence += 10.0
        }
        
        if (confidence < 50.0) return noPattern()
        
        val boost = when {
            confidence >= 80.0 -> 22.0
            confidence >= 65.0 -> 15.0
            confidence >= 50.0 -> 10.0
            else -> 0.0
        }
        
        return ChartPatternSignal(
            pattern = ChartPattern.CUP_AND_HANDLE,
            confidence = confidence.coerceIn(0.0, 100.0),
            entryBoost = boost,
            details = "CUP_HANDLE|depth=${cupDepth.toInt()}%|handle=${handleDepth.toInt()}%"
        )
    }
    
    /**
     * Bull Flag - Bullish continuation after strong move
     * 
     * Structure:
     * 1. Strong upward move (the pole) - at least 15%
     * 2. Tight consolidation (the flag) - sideways or slight downward drift
     * 3. Breakout from flag = entry signal
     * 
     * The flag should be tight (low volatility) with declining volume
     */
    private fun detectBullFlag(
        prices: List<Double>,
        hist: List<Candle>,
    ): ChartPatternSignal {
        if (prices.size < 12) return noPattern()
        
        val window = prices.takeLast(15)
        val windowHist = hist.takeLast(15)
        
        // Find the pole: strong move in first part
        val poleStart = window.take(3).min()
        val poleEnd = window.drop(2).take(5).max()
        val poleMove = (poleEnd - poleStart) / poleStart * 100
        
        // Pole must be substantial (at least 12% move)
        if (poleMove < 12.0) return noPattern()
        
        // Flag: consolidation in latter part
        val flagPrices = window.takeLast(6)
        val flagHigh = flagPrices.max()
        val flagLow = flagPrices.min()
        val flagRange = (flagHigh - flagLow) / flagLow * 100
        
        // Flag should be tight (range < 8% for good flag, < 12% acceptable)
        if (flagRange > 15.0) return noPattern()
        
        // Flag should be near the top of the pole (not deep retracement)
        val flagMid = (flagHigh + flagLow) / 2
        val retracement = (poleEnd - flagMid) / (poleEnd - poleStart) * 100
        if (retracement > 50.0) return noPattern()  // Retraced more than 50% = not a flag
        
        var confidence = 50.0
        
        // Stronger pole = better
        if (poleMove >= 25.0) confidence += 15.0
        else if (poleMove >= 18.0) confidence += 10.0
        
        // Tighter flag = better
        if (flagRange < 5.0) confidence += 20.0
        else if (flagRange < 8.0) confidence += 12.0
        
        // Shallow retracement = better
        if (retracement < 25.0) confidence += 10.0
        
        // Volume declining during flag
        if (windowHist.size >= 12 && windowHist.all { it.periodVolumeUsd8521?.let { v -> v.isFinite() && v >= 0.0 } == true }) {
            val poleVol = windowHist.take(6).map { requireNotNull(it.periodVolumeUsd8521) }.average()
            val flagVol = windowHist.takeLast(5).map { requireNotNull(it.periodVolumeUsd8521) }.average()
            if (flagVol < poleVol * 0.7) confidence += 15.0
        }
        
        // Current price near top of flag (ready to break out)
        val currentPrice = prices.last()
        val posInFlag = if (flagHigh > flagLow) (currentPrice - flagLow) / (flagHigh - flagLow) * 100 else 50.0
        if (posInFlag > 70.0) confidence += 10.0
        
        if (confidence < 50.0) return noPattern()
        
        val boost = when {
            confidence >= 80.0 -> 28.0  // Bull flags are high-probability
            confidence >= 65.0 -> 20.0
            confidence >= 50.0 -> 12.0
            else -> 0.0
        }
        
        return ChartPatternSignal(
            pattern = ChartPattern.BULL_FLAG,
            confidence = confidence.coerceIn(0.0, 100.0),
            entryBoost = boost,
            details = "BULL_FLAG|pole=${poleMove.toInt()}%|flag=${flagRange.toInt()}%|retrace=${retracement.toInt()}%"
        )
    }
    
    private fun noPattern() = ChartPatternSignal(ChartPattern.NONE, 0.0, 0.0, "")

    /**
     * v4: EMA fan — the core "keep riding" signal on multi-hour grinders.
     * MOONDO: EMA5 > EMA10 > EMA20 widening for 5 hours straight.
     * Optimistic: Same pattern for 11 hours.
     * Nigel: Fan inverted (EMA5 < EMA10 < EMA20) near top = exit.
     */
    private fun calcEmaFan(prices: List<Double>): EmaFanSignal {
        if (prices.size < 22) return EmaFanSignal(EmaAlignment.FLAT, 0.0, 0.0, false)

        val previous = prices.dropLast(1)
        val ema5prev  = ema(previous.takeLast(6), 5)
        val ema20prev = ema(previous.takeLast(22), 20).coerceAtLeast(1e-12)

        val ema5  = ema(prices.takeLast(6),  5)
        val ema10 = ema(prices.takeLast(12), 10)
        val ema20 = ema(prices.takeLast(22), 20).coerceAtLeast(1e-12)

        val spreadPct     = (ema5 - ema20) / ema20 * 100.0
        val prevSpreadPct = (ema5prev - ema20prev) / ema20prev * 100.0
        val widening      = if (spreadPct < 0.0) spreadPct < prevSpreadPct - 0.1 else spreadPct > prevSpreadPct + 0.1

        val bullFan   = ema5 > ema10 && ema10 > ema20
        val bearFan   = ema5 < ema10 && ema10 < ema20
        val tightBunch = Math.abs(spreadPct) < 0.5

        val alignment = when {
            tightBunch               -> EmaAlignment.FLAT
            bullFan && widening      -> EmaAlignment.BULL_FAN
            bullFan                  -> EmaAlignment.BULL_FLAT
            bearFan && widening      -> EmaAlignment.BEAR_FAN
            bearFan                  -> EmaAlignment.BEAR_FLAT
            else                     -> EmaAlignment.FLAT
        }

        val score = when (alignment) {
            EmaAlignment.BULL_FAN   -> 40.0 + (spreadPct.coerceIn(0.0, 5.0) * 2.0)
            EmaAlignment.BULL_FLAT  -> 15.0
            EmaAlignment.FLAT       -> 0.0
            EmaAlignment.BEAR_FLAT  -> -15.0
            EmaAlignment.BEAR_FAN   -> -40.0 - (Math.abs(spreadPct).coerceIn(0.0, 5.0) * 2.0)
        }

        return EmaFanSignal(alignment, score, spreadPct, widening)
    }

    /**
     * v4: StochRSI overbought collapse — Nigel chart pattern.
     * Uses buy ratio as a proxy for RSI since we don't store RSI in candles.
     * Early candles overbought (>65) and recent candles collapsing (<50) = sell signal.
     */
    private fun calcStochRsiSignal(hist: List<Candle>): Double {
        if (hist.size < 14) return 0.0

        val earlyRatioAvg  = hist.takeLast(14).take(7).map { it.buyRatio * 100.0 }.average()
        val recentRatioAvg = hist.takeLast(7).map { it.buyRatio * 100.0 }.average()
        val collapseMag    = (earlyRatioAvg - recentRatioAvg).coerceAtLeast(0.0)

        return when {
            earlyRatioAvg > 65 && recentRatioAvg < 50 && collapseMag > 20 -> 80.0
            earlyRatioAvg > 65 && recentRatioAvg < 50 && collapseMag > 10 -> 50.0
            earlyRatioAvg > 65 && recentRatioAvg < 58                     -> 25.0
            else                                                            -> 0.0
        }
    }

    /**
     * v4: Volume divergence — Rosie dead-cat pattern.
     * Price bouncing with declining volume = distribution, not accumulation.
     */
    private fun volumeDivergence(hist: List<Candle>, prices: List<Double>): Boolean {
        if (hist.size < 6 || prices.size < 6) return false
        val recentPrices = prices.takeLast(5)
        val recentVols   = hist.takeLast(5).map { it.vol }
        val recentBuys   = hist.takeLast(5).map { it.buyRatio }
        val priceRising  = recentPrices.last() > recentPrices.first() * 1.02
        val volFalling   = recentVols.last() < recentVols.first() * 0.75
        val buysFalling  = recentBuys.last() < recentBuys.first() - 0.08
        return priceRising && (volFalling || buysFalling)
    }

    /**
     * v4: ATH proximity — meme coins almost always reject at prior ATH.
     * Nigel: $527K ATH → immediate dump. Optimistic: $380K ATH → dump.
     */
    private fun athProximity(prices: List<Double>): Double {
        if (prices.size < 5) return 0.0
        val current     = prices.last()
        val athInWindow = prices.max()
        if (athInWindow <= 0) return 0.0
        val pctBelowAth = (athInWindow - current) / athInWindow * 100.0
        return when {
            pctBelowAth <= 2.0 -> 30.0
            pctBelowAth <= 5.0 -> 20.0
            pctBelowAth <= 8.0 -> 10.0
            else               -> 0.0
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Existing Indicators
    // ─────────────────────────────────────────────────────────────────

    private fun volumeScore(hist: List<Candle>): Double {
        val vols = hist.mapNotNull { c -> c.periodVolumeUsd8521?.takeIf { it.isFinite() && it >= 0.0 }
            ?: c.vol.takeIf { it.isFinite() && it > 0.0 } }
        if (vols.size < 3) return 50.0
        val recentAvg = sma(vols.takeLast(3))
        val baseAvg   = sma(vols.takeLast(minOf(vols.size, 12))).coerceAtLeast(1e-12)
        return ((recentAvg / baseAvg - 0.3) / 2.7 * 100.0).coerceIn(0.0, 100.0)
    }

    private fun pressureScore(hist: List<Candle>): Double {
        val recent  = hist.takeLast(5)
        if (recent.isEmpty()) return 50.0
        val weights = listOf(1.0, 2.0, 3.0, 4.0, 5.0).takeLast(recent.size)
        val wsum    = weights.zip(recent).sumOf { (w, c) -> w * c.buyRatio }
        return (wsum / weights.sum() * 100.0).coerceIn(0.0, 100.0)
    }

    private fun momentumScore(prices: List<Double>): Double {
        if (prices.size < 8) return 50.0
        val e4  = ema(prices.takeLast(5),  4)
        val e21 = ema(prices.takeLast(minOf(prices.size, 25)), 21).coerceAtLeast(1e-12)
        return ((e4 / e21 - 0.88) / 0.37 * 100.0).coerceIn(0.0, 100.0)
    }

    private fun volumeAcceleration(hist: List<Candle>): Double {
        val vols = hist.takeLast(4).map { it.vol }.filter { it > 0 }
        if (vols.size < 3) return 50.0
        var increases = 0
        for (i in 1 until vols.size) if (vols[i] > vols[i-1] * 1.05) increases++
        return (increases.toDouble() / (vols.size - 1) * 100.0).coerceIn(0.0, 100.0)
    }

    private fun buyerDominance(hist: List<Candle>): Boolean {
        val recent = hist.takeLast(3)
        if (recent.size < 2) return false
        return recent.all { it.buyRatio >= 0.58 }
    }

    private fun mtfTrend(chart: ChartFrame8521?): MtfTrend {
        val fan = chart?.ema ?: return MtfTrend.NEUTRAL
        return when (fan.alignment) {
            EmaAlignment.BULL_FAN, EmaAlignment.BULL_FLAT -> MtfTrend.BULL
            EmaAlignment.BEAR_FAN, EmaAlignment.BEAR_FLAT -> MtfTrend.BEAR
            else                                          -> MtfTrend.NEUTRAL
        }
    }

    }

    private fun volumeExhaustion(hist: List<Candle>, requireStrong: Boolean = false): Boolean {
        // requireStrong: used when EMA fan is bullish + gain > 30%
        // In that case require 5-candle confirmation to avoid exiting healthy grinders
        val window = if (requireStrong) 5 else 4
        if (hist.size < window) return false
        val recent    = hist.takeLast(window)
        val vols      = recent.map { it.vol }
        val ratios    = recent.map { it.buyRatio }
        val drops     = (0 until vols.size - 1).count { vols[it] > vols[it + 1] }
        val ratioDrop = ratios.last() < ratios.first() - 0.06
        val dropThresh = if (requireStrong) window - 1 else 3  // need all-but-one declining
        return drops >= dropThresh && ratioDrop
    }

    private fun txnCountCollapse(hist: List<Candle>, ts: TokenState): Boolean {
        if (!ts.position.isOpen || hist.size < 6) return false
        val recent  = hist.takeLast(2).sumOf { it.buysH1 + it.sellsH1 }.toDouble()
        val earlier = hist.takeLast(6).take(3).sumOf { it.buysH1 + it.sellsH1 }.toDouble()
        if (earlier < 5) return false
        return recent < earlier * 0.40
    }

    // ─────────────────────────────────────────────────────────────────
    // Entry scoring
    // ─────────────────────────────────────────────────────────────────

    private fun calcLaunchEntryScore(
        phase: String, meta: StrategyMeta,
        vol: Double, press: Double,
        accel: Double, buyDom: Boolean,
        hist: List<Candle>,
        emafan: EmaFanSignal,
    ): Double {
        if (phase == "micro_cap_wait") return 0.0

        var s = 0.0
        when (phase) {
            "pre_pump"      -> s += 50.0
            "pumping"       -> s += 30.0
            "pump_pullback" -> s += 35.0
            "overextended"  -> s += 0.0
            "dying"         -> s += 0.0
            "early_unknown" -> s += 15.0
        }

        if (accel >= 66) s += 25.0 else if (accel >= 33) s += 10.0
        if (buyDom) s += 20.0

        s += when {
            press >= 65 -> 15.0
            press >= 55 -> 7.0
            press < 45  -> -20.0
            else        -> 0.0
        }

        if (vol >= 60) s += 10.0 else if (vol < 30) s -= 10.0
        if (hist.last().buyRatio < 0.45) s -= 15.0

        // v4: EMA fan on a fresh token = early momentum forming
        s += when (emafan.alignment) {
            EmaAlignment.BULL_FAN  -> 12.0
            EmaAlignment.BEAR_FAN  -> -20.0
            else                   -> 0.0
        }

        // FIX 5: Holder velocity — real launches have explosive holder growth
        val rH = hist.takeLast(3).map { it.holderCount }.filter { it > 0 }
        val eH = hist.takeLast(8).take(4).map { it.holderCount }.filter { it > 0 }
        if (rH.isNotEmpty() && eH.isNotEmpty() && eH.average() > 0) {
            val hGrowth = (rH.average() - eH.average()) / eH.average() * 100.0
            s += when {
                hGrowth >= 50.0 -> 18.0
                hGrowth >= 20.0 -> 10.0
                hGrowth >=  5.0 ->  5.0
                hGrowth < -5.0  -> -15.0
                else            ->  0.0
            }
        }

        // ── V5.9.888 — meta signal integration for launch entry scoring ──
        // Audit found 'meta: StrategyMeta' was accepted by calcLaunchEntryScore
        // but NEVER consumed. The struct carries multiple high-signal fields
        // that calcRangeEntryScore DOES use (posInRange) but the launch
        // scorer dropped on the floor. Wiring 3 most reliable fields:
        //   velocityScore   — explosive launches show velocity 60+
        //   chartPattern    — BULL_FLAG / CUP_HANDLE = launch continuation
        //   holderConcentration — toxic >75% concentration = SOFT penalty
        if (meta.velocityScore >= 80.0) s += 8.0
        else if (meta.velocityScore >= 60.0) s += 5.0
        else if (meta.velocityScore in 1.0..30.0) s -= 3.0

        if (meta.chartPatternConf >= 60.0) {
            s += when (meta.chartPattern.uppercase()) {
                "BULL_FLAG", "ASCENDING_TRIANGLE", "CUP_HANDLE" -> 6.0
                "BEAR_FLAG", "DESCENDING_TRIANGLE", "HEAD_SHOULDERS" -> -8.0
                else -> 0.0
            }
        }

        if (meta.holderConcentration >= 90.0) s -= 12.0
        else if (meta.holderConcentration >= 75.0) s -= 6.0

        return s.coerceIn(0.0, 100.0)
    }

    private fun calcRangeEntryScore(
        phase: String, meta: StrategyMeta,
        vol: Double, press: Double, mom: Double,
        accel: Double,
        hist: List<Candle>,
        emafan: EmaFanSignal,
        volDiv: Boolean,
    ): Double {
        if (volDiv) return 0.0            // v4: dead-cat bounce filter
        if (phase == "choppy_range") return 0.0  // v4: chop filter

        var s = 0.0
        when (phase) {
            "range" ->
                s += maxOf(0.0, 40.0 - meta.posInRange * 0.45).coerceAtMost(40.0)
            "strong_reclaim" -> s += 35.0   // v4: higher base than weak reclaim
            "reclaim_attempt" -> {
                // v5: penalise if StochRSI already overbought — exhausted recovery
                val stochNow = calcStochRsiSignal(hist)
                s += if (stochNow >= 25) 5.0 else 22.0
            }
            "cooling" -> {
                // v4: require EMA fan — don't buy cooling dips on downtrends
                val fanOk = emafan.alignment in listOf(EmaAlignment.BULL_FAN, EmaAlignment.BULL_FLAT)
                s += if (fanOk) 18.0 else 6.0
            }
        }

        s += when {
            vol >= 65 -> 20.0
            vol >= 45 -> (vol - 45) / 20.0 * 12.0
            vol < 25  -> -15.0
            else      -> 0.0
        }
        s += when {
            press >= 55 -> (press - 55) / 45.0 * 25.0
            press < 42  -> -20.0
            else        -> 0.0
        }
        s += when {
            mom >= 55 -> (mom - 55) / 45.0 * 13.0
            mom < 35  -> -10.0
            else      -> 0.0
        }

        // v4: EMA fan = entry confirmation
        s += when (emafan.alignment) {
            EmaAlignment.BULL_FAN   -> 18.0
            EmaAlignment.BULL_FLAT  -> 8.0
            EmaAlignment.FLAT       -> 0.0
            EmaAlignment.BEAR_FLAT  -> -10.0
            EmaAlignment.BEAR_FAN   -> -25.0
        }

        // FIX 4: Volume acceleration — breakout on established token confirmation
        s += when {
            accel >= 80 && emafan.alignment == EmaAlignment.BULL_FAN -> 20.0
            accel >= 66 -> 12.0
            accel >= 40 ->  5.0
            else        ->  0.0
        }

        return s.coerceIn(0.0, 100.0)
    }

    // ─────────────────────────────────────────────────────────────────
    // Exit scoring (v4: StochRSI + vol divergence + ATH proximity + EMA fan)
    // ─────────────────────────────────────────────────────────────────

    private fun calcExitScore(
        ts: TokenState, phase: String,
        mode: TradingMode,
        vol: Double, press: Double, mom: Double,
        exhaust: Boolean, txnDrop: Boolean,
        tokenAgeMins: Double,
        stochRsiCollapse: Double,
        volDiv: Boolean,
        athProx: Double,
        emafan: EmaFanSignal,
        tfScale: Double = 1.0,
    ): Double {
        val pos = ts.position
        if (!pos.isOpen) return 0.0
        val ref = ts.ref
        if (ref == 0.0 || pos.entryPrice == 0.0) return 0.0

        val gainPct  = pct(pos.entryPrice, ref)
        val heldMins = (System.currentTimeMillis() - pos.entryTime) / 60_000.0
        var s        = 0.0

        // ── v4.1: MOMENTUM LOCK ───────────────────────────────────────
        // move3 > 40% during a pump flickers phase to overextended/early_unknown.
        // That means the pump is WORKING, not that we should exit.
        // If the pump is still genuinely alive, suppress all score-based exits.
        if (mode == TradingMode.LAUNCH_SNIPE && tokenAgeMins < 15.0 && !exhaust) {
            val hist2        = ts.history.toList()
            val latestBr     = hist2.lastOrNull()?.buyRatio ?: 0.0
            val heldCandles  = heldMins * (60.0 / cfg().pollSeconds.coerceAtLeast(1))
            val noLowerHigh  = run {
                val px = hist2.takeLast(8).map { it.ref }
                if (px.size < 4) true
                else px.takeLast(px.size / 2).max() >= px.take(px.size / 2).max() * 0.94
            }
            val fanOk    = emafan.alignment in listOf(EmaAlignment.BULL_FAN,
                               EmaAlignment.BULL_FLAT, EmaAlignment.FLAT)
            // First 8 candles of hold = pure pump phase, sells accumulate naturally
            // while price still rises — use looser br threshold (0.42 not 0.52)
            val brThresh  = if (heldCandles < 8) 0.42 else 0.52
            val pumpAlive = latestBr > brThresh && noLowerHigh && fanOk && heldCandles < 12
            if (pumpAlive && phase in listOf("overextended", "early_unknown",
                                              "pumping", "pump_pullback", "pre_pump")) {
                if (press >= 35.0) return 0.0
            }
        }

        if (exhaust)  s += 40.0
        if (txnDrop)  s += 25.0

        // v4.1: Spike top detection (SAAD pattern)
        val spike = detectSpikeTop(ts.history.toList(), ts.history.toList().map { it.ref }, gainPct)
        s += spike.urgency

        // v4: StochRSI overbought collapse (Nigel pattern)
        s += when {
            stochRsiCollapse >= 70 -> 22.0
            stochRsiCollapse >= 40 -> 12.0
            else                   -> 0.0
        }

        // v4: Volume divergence (Rosie dead-cat)
        if (volDiv) s += 20.0

        // v4: ATH proximity (Nigel/Optimistic top)
        s += athProx

        // v4: EMA fan direction
        s += when (emafan.alignment) {
            EmaAlignment.BEAR_FAN   -> 25.0
            EmaAlignment.BEAR_FLAT  -> 12.0
            EmaAlignment.BULL_FAN   -> -8.0   // healthy uptrend → hold longer
            EmaAlignment.BULL_FLAT  -> -4.0
            else                    -> 0.0
        }

        // Pressure collapse
        s += when {
            press < 30 -> 32.0
            press < 42 -> (42.0 - press) / 12.0 * 22.0
            else       -> 0.0
        }

        // ── v4.1: Phase urgency with confirmation gate ───────────────
        // During launch snipe window, overextended/early_unknown needs a
        // confirming signal — phase alone on a steep pump is not a real top.
        val phaseUrgency = when (phase) {
            "breakdown"      -> 60.0
            "dying"          -> 55.0
            "overextended"   -> 35.0
            "expansion_peak" -> 30.0
            "distribution"   -> 25.0
            "choppy_range"   -> 20.0
            "cooling"        -> if (gainPct > 0) 12.0 else 20.0
            else             -> 0.0
        }
        val needsConfirm  = mode == TradingMode.LAUNCH_SNIPE
            && tokenAgeMins < 15.0
            && phase in listOf("overextended", "early_unknown")
        val hasConfirm    = exhaust || txnDrop || press < 40.0
            || emafan.alignment in listOf(EmaAlignment.BEAR_FAN, EmaAlignment.BEAR_FLAT)
        s += if (needsConfirm && !hasConfirm) phaseUrgency * 0.20 else phaseUrgency

        // Momentum reversal
        s += when {
            mom < 25 -> 25.0
            mom < 42 -> (42.0 - mom) / 17.0 * 18.0
            else     -> 0.0
        }

        // Phase change from entry
        val goodPhases = listOf("range", "pumping", "pre_pump", "pump_pullback",
                                "cooling", "reclaim_attempt", "strong_reclaim")
        if (pos.entryPhase in goodPhases && phase !in goodPhases) s += 18.0

        // ── v4.1: Profit protection + dynamic trailing hold ──────────
        // For big winners (>50% gain) switch to trailing-stop logic.
        // Don't exit on score — only exit on trail breach or exhaustion.
        // This is how we ride the 10x instead of locking in the 2x.
        val highestSeen     = ts.position.highestPrice.coerceAtLeast(pos.entryPrice)
        val drawdownFromHigh = if (highestSeen > 0)
            (highestSeen - ref) / highestSeen * 100.0 else 0.0

        val spikeCheck = detectSpikeTop(ts.history.toList(), ts.history.toList().map { it.ref }, gainPct)

        // V5.9.186: MODE-AWARE TRAILING STOP — fixed dead else-if branch
        // BUG: else-if(gainPct>50 && RANGE_TRADE) was unreachable — outer if(gainPct>50) consumed it.
        // Range trades on big winners never got their tighter stop. Fixed.
        if (gainPct > 50.0) {
            val base = cfg().trailingStopBasePct
            if (mode == TradingMode.RANGE_TRADE) {
                // RANGE TRADE: TIGHTER stops — protect gains faster
                val trailPct = when {
                    spikeCheck.isSpike || spikeCheck.isPostSpike -> 3.5
                    spikeCheck.wickRejection                     -> 4.0
                    gainPct > 500.0                              -> 4.0
                    gainPct > 200.0                              -> 5.5
                    gainPct > 100.0                              -> 7.0
                    else                                         -> minOf(base * 0.60, 9.0)
                }
                val fanBad = emafan.alignment in listOf(EmaAlignment.BEAR_FAN, EmaAlignment.BEAR_FLAT)
                s += when {
                    drawdownFromHigh > trailPct           -> 55.0
                    drawdownFromHigh > trailPct * 0.70   -> 25.0
                    gainPct > 80.0 && fanBad             -> 20.0
                    !exhaust && press >= 40.0 && !spikeCheck.isPostSpike -> {
                        s = s.coerceAtMost(if (emafan.alignment == EmaAlignment.BULL_FAN) 12.0 else 20.0); 0.0
                    }
                    else                                 -> 8.0
                }
            } else {
                // LAUNCH SNIPE / other: wider trail — ride the runner
                val floorPct = when {
                    spikeCheck.isSpike || spikeCheck.isPostSpike -> base * 0.32
                    spikeCheck.wickRejection                     -> base * 0.35
                    gainPct > 500.0                              -> base * 0.35
                    gainPct > 200.0                              -> base * 0.40
                    gainPct > 100.0                              -> base * 0.45
                    else                                         -> base * 0.50
                }
                when {
                    drawdownFromHigh > floorPct ->
                        s += if (mode == TradingMode.LAUNCH_SNIPE) 60.0 else 45.0
                    drawdownFromHigh > floorPct * 0.70 -> s += 20.0
                    !exhaust && press >= 40.0 && !spikeCheck.isPostSpike -> {
                        val cap = if (emafan.alignment == EmaAlignment.BULL_FAN) 15.0 else 25.0
                        s = s.coerceAtMost(cap)
                    }
                }
            }
        }  // end if (gainPct > 50.0)
        // Dynamic hold time
        val holdExtension = calcHoldExtension(ts, vol, press)

        if (mode == TradingMode.LAUNCH_SNIPE) {
            // Launch snipe is always 1M — no tfScale needed here
            val effectiveWindow = 15.0 + (holdExtension / 100.0) * 105.0
            val hardMax = cfg().maxHoldMinsHard
            if (heldMins > minOf(effectiveWindow, hardMax)) {
                s += minOf(35.0, (heldMins - effectiveWindow).coerceAtLeast(0.0) * 2.5)
            }
        }

        if (mode == TradingMode.RANGE_TRADE) {
            val effectiveWindow = (45.0 + (holdExtension / 100.0) * 105.0) * tfScale
            val hardMax = effectiveMaxHoldMins(ts, tfScale, emafan, vol, press, gainPct)
            if (heldMins > minOf(effectiveWindow, hardMax) && gainPct > 3.0) {
                // Long-hold positions: very gentle time penalty (let the trend breathe)
                val rate = if (ts.position.isLongHold) 0.02 else 0.3
                s += minOf(15.0, (heldMins - effectiveWindow).coerceAtLeast(0.0) * rate)
            }
        }

        // CHANGE 5: Stronger BULL_FAN grinder exit suppression
        // MOONDO ran +6960% — we should ride the full trend, not exit at 500%.
        // Extended to gain>10% so gains are protected from early in the move.
        if (mode == TradingMode.RANGE_TRADE
            && emafan.alignment == EmaAlignment.BULL_FAN
            && gainPct > 10.0 && !exhaust && press >= 45.0) {
            val suppress = when {
                gainPct > 200 ->  5.0   // at 200%+ keep exits open — protect profits
                gainPct > 100 -> 12.0   // was 8
                gainPct > 60  -> 20.0   // was 14
                gainPct > 30  -> 28.0   // was 20 — biggest change
                else          -> 22.0   // new: protect 10-30% early gains
            }
            s = (s - suppress).coerceAtLeast(0.0)
        }
        // Apply for widening BULL_FAN on launch snipes too
        if (mode == TradingMode.LAUNCH_SNIPE
            && emafan.alignment == EmaAlignment.BULL_FAN
            && emafan.widening
            && gainPct > 50.0 && !exhaust && press >= 45.0) {
            s = (s - 15.0).coerceAtLeast(0.0)
        }

        // Stale-loser cut — scale to timeframe
        // 1M: cut at 1.5min stale / 8min losing (original)
        // 4H: cut at 1.5×240=360min stale / 8×240=1920min losing (= 32h)
        val staleMins   = if (mode == TradingMode.LAUNCH_SNIPE) 1.5 else 2.0 * tfScale
        val staleThresh = if (mode == TradingMode.LAUNCH_SNIPE) -1.5 else -3.0
        if (gainPct < staleThresh && heldMins > staleMins && press < 50) s += 25.0

        // Max losing hold — scale to timeframe
        val maxLosingMins = 8.0 * tfScale
        if (gainPct < 0 && heldMins > maxLosingMins) s += 30.0

        // V5.9.212: MOONSHOT HOLD MODE — >300% positions get widened exit thresholds
        // Audit #9: between 5x-500x there was no explicit protection — any score combination
        // could close the position. Now: score is heavily suppressed on strong runners
        // unless trailing stop is actively firing or we have real exhaust signals.
        if (gainPct >= 300.0 && !exhaust) {
            val isStrongTrend = emafan.alignment in listOf(EmaAlignment.BULL_FAN, EmaAlignment.BULL_FLAT)
            val trailFireing  = gainPct > 50.0 && s >= 50.0  // trail block already added 55+ pts
            if (!trailFireing) {
                val moonshotSuppression = when {
                    gainPct >= 2000.0 -> 0.0   // 20x+ — let trail run things
                    gainPct >= 1000.0 -> 10.0  // 10x — only small suppression
                    gainPct >= 500.0  -> 20.0  // 5x — meaningful suppression
                    gainPct >= 300.0  -> if (isStrongTrend) 30.0 else 15.0  // 3x
                    else              -> 0.0
                }
                s = (s - moonshotSuppression).coerceAtLeast(0.0)
                if (moonshotSuppression > 0) {
                    android.util.Log.d("Strategy", "🚀 MOONSHOT HOLD: ${gainPct.toInt()}% gain, suppressed exit by ${moonshotSuppression.toInt()}pt → s=${s.toInt()}")
                }
            }
        }

        return s.coerceIn(0.0, 100.0)
    }

    // ─────────────────────────────────────────────────────────────────
    // Signal decision
    // ─────────────────────────────────────────────────────────────────

    /** The existing LIVE milestone floor, on the verified comparison window. Structural exits remain in decideSignal. */
    internal fun liveMilestoneExit9465(ts: TokenState, rawGain: Double): Boolean {
        val pos = ts.position
        if (!pos.isOpen || pos.isPaperPosition) return false
        com.lifecyclebot.engine.truth.PositionDisplayTruth8078.ratchetPeak8080(ts, rawGain, "LIFECYCLE_STRATEGY")
        val profit = com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts) ?: return false
        if (ts.position !== pos) return false
        val liveGain = profit.pnlPct
        val livePeak = profit.peakPct
        val liveFloor = when {
            livePeak >= 500.0 -> 300.0
            livePeak >= 300.0 -> 180.0
            livePeak >= 200.0 -> 120.0
            livePeak >= 100.0 -> 60.0
            livePeak >= 50.0 -> 25.0
            livePeak >= 25.0 -> 12.0
            else -> Double.NEGATIVE_INFINITY
        }
        if (liveGain >= liveFloor) return false
        ErrorLogger.info("Strategy", "🔒 LIVE FLOOR LOCK: ${ts.symbol} peak +${livePeak.toInt()}% → now +${liveGain.toInt()}% < floor +${liveFloor.toInt()}% — locking in")
        return true
    }

    private fun decideSignal(
        ts: TokenState,
        hist: List<Candle>,
        prices: List<Double>,
        phase: String,
        mode: TradingMode,
        entryScore: Double,
        exitScore: Double,
        exhaust: Boolean,
        meta: StrategyMeta,
        tokenAgeMins: Double,
        emafan: EmaFanSignal,
        volDiv: Boolean,
        whale: WhaleDetector.WhaleSignal,
        curve: BondingCurveTracker.CurveState,
        modeConf: AutoModeEngine.ModeConfig? = null,
        vol: Double = 0.0,
        press: Double = 0.0,
    ): String {
        val c   = cfg()
        val pos = ts.position

        if (pos.isOpen) {
            // ════════════════════════════════════════════════════════════════
            // PAPER MODE: DYNAMIC TRAILING STOP + SMART EXITS
            // Improvement #2: Let winners run with trailing stop
            // ════════════════════════════════════════════════════════════════
            if (pos.isPaperPosition) {
                val paperHeldMins = (System.currentTimeMillis() - pos.entryTime) / 60_000.0
                
                // Apply price impact for realistic paper P&L
                // Your previous buys pushed the price up, so current price is inflated
                // Your sells will push it down, so actual exit will be worse
                val priceImpact = if (c.fluidLearningEnabled) {
                    FluidLearning.getPriceImpact(ts.mint)
                } else 1.0
                // Read the same accepted entry/mark basis as the owned exit. Missing or refused
                // marks are not zero-PnL observations and may not manufacture a peak or floor breach.
                val paperMark8527 = OpenPnlSanity.inspect(ts, context = "LifecycleStrategy.paper8527")
                if (!paperMark8527.ok || !priceImpact.isFinite() || priceImpact <= 0.0) return "WAIT"
                val paperGainPct = ((1.0 + paperMark8527.pnlPct / 100.0) / priceImpact - 1.0) * 100.0
                if (!paperGainPct.isFinite()) return "WAIT"
                com.lifecyclebot.engine.truth.PositionDisplayTruth8078.ratchetPeak8080(
                    ts, paperGainPct, "LIFECYCLE_PAPER_8527")
                val peakGain = pos.peakGainPct
                val entryOwner8527 = HeldPositionPivotArbiter.entryOwner8384(ts).ifBlank { pos.tradingMode }
                val runnerPosition8527 = RunnerTrail8419.runnerPosition8521(ts, pos.tradingMode, entryOwner8527)
                val runnerLevel8527 = RunnerTrail8419.holdLayerLevelFor8419(
                    ts, pos.tradingMode, entryOwner8527, runnerPosition = runnerPosition8527)
                
                // Catastrophe still acts immediately. Warmup may delay an ordinary stop,
                // never an already-earned profit floor or trail.
                if (paperHeldMins < 3.0 && paperGainPct <= -25.0) {
                    ErrorLogger.info("Strategy", "🚨 PAPER RUG: ${ts.symbol} ${paperGainPct.toInt()}% - fast exit")
                    return "EXIT"
                }
                
                // ── DYNAMIC TRAILING STOP ──
                // V5.9.97: Tighter trails so winners don't round-trip.
                // Log showed BULL peak +49% → -1% (gave back 51%),
                // UN peak +33% → -1% (gave back 35%), 1 peak +78% → +47%
                // (gave back 31%). Previous trails were 30-50% wide.
                // New curve: once a trade is up >= 30%, lock in more
                // aggressively (give back at most 15%). Once up >= 100%,
                // trail at just 12% to preserve moonshot wins.
                val deskTrailPct8527 = when {
                    peakGain >= 100.0 -> 12.0   // At +100%, trail at 12% from peak
                    peakGain >= 50.0  -> 13.0   // At +50%, trail at 13%
                    peakGain >= 30.0  -> 15.0   // At +30%, trail at 15% (user req)
                    peakGain >= 15.0  -> 25.0   // At +15%, give room (25%)
                    else              -> 40.0   // Below +15%, trail at 40%
                }

                // Only a genuinely owned/promoted runner uses the canonical price-floor distance.
                // Ordinary desks keep their existing point table. An unarmed runner has no price trail yet.
                val trailPct = if (runnerPosition8527)
                    runnerLevel8527?.pointsUnderPeak ?: Double.POSITIVE_INFINITY
                else deskTrailPct8527

                val drawdownFromPeak = peakGain - paperGainPct

                // V5.9.169 — continuous fluid profit floor (shared engine).
                // V5.9.835 — plumb holdSeconds (was dropped silently for months).
                val _holdSecLs = try {
                    (System.currentTimeMillis() - ts.position.entryTime) / 1000.0
                } catch (_: Throwable) { 0.0 }
                val nativeProfitFloor8527 = ExitStyle9175.floor9175(ts.mint, com.lifecyclebot.v3.scoring.FluidLearningAI.fluidProfitFloor(
                    peakGain, holdSeconds = _holdSecLs, lane = entryOwner8527), peakGain, _holdSecLs, entryOwner8527)   // V5.0.9175
                val profitFloor = runnerLevel8527?.let { minOf(nativeProfitFloor8527, it.levelPct) }
                    ?: nativeProfitFloor8527
                val paperEarlyExit8527 = PaperExitOrder8527.choose8527(
                    paperHeldMins,
                    profitFloorBreached = paperGainPct < profitFloor,
                    trailBreached = peakGain >= 10.0 && drawdownFromPeak >= trailPct,
                )
                when (paperEarlyExit8527) {
                    PaperExitOrder8527.Decision.PROFIT_FLOOR -> {
                        ErrorLogger.info(
                            "Strategy",
                            "🔒 PAPER FLOOR LOCK: ${ts.symbol} peak +${peakGain.toInt()}% → now +${paperGainPct.toInt()}% < floor +${profitFloor.toInt()}% — locking in"
                        )
                        return "EXIT"
                    }
                    PaperExitOrder8527.Decision.TRAIL -> {
                        ErrorLogger.info("Strategy", "📉 PAPER TRAIL HIT: ${ts.symbol} peak +${peakGain.toInt()}% → now +${paperGainPct.toInt()}% (gave back ${drawdownFromPeak.toInt()}%)")
                        return "EXIT"
                    }
                    PaperExitOrder8527.Decision.WARMUP -> return "WAIT"
                    PaperExitOrder8527.Decision.CONTINUE -> Unit
                }
                
                // ── STOP LOSS ──
                if (paperGainPct <= -12.0) {
                    ErrorLogger.info("Strategy", "🛑 PAPER STOP: ${ts.symbol} ${paperGainPct.toInt()}%")
                    return "EXIT"
                }
                
                // ── TIME-BASED EXITS ──
                // Stale trade: no movement after 12 mins (was 8 - give more time)
                if (paperHeldMins >= 12.0 && paperGainPct < 5.0 && paperGainPct > -5.0) {
                    ErrorLogger.info("Strategy", "😴 PAPER STALE: ${ts.symbol} ${paperGainPct.toInt()}% after ${paperHeldMins.toInt()}m - moving on")
                    return "EXIT"
                }
                
                // Max hold WITHOUT gains: 45 mins (was 30 mins)
                // But if we're up 20%+, let it ride!
                if (paperHeldMins >= 45.0 && paperGainPct < 20.0) {
                    ErrorLogger.info("Strategy", "⏰ PAPER TIMEOUT: ${ts.symbol} ${paperGainPct.toInt()}% after ${paperHeldMins.toInt()}m")
                    return "EXIT"
                }
                
                // ═══════════════════════════════════════════════════════════════
                // RUNNER HOLDING LOGIC - LET MOONSHOTS MOON!
                // ═══════════════════════════════════════════════════════════════
                // 
                // Real moonshots: SHIB did 100,000,000%+, PEPE did 10,000,000%+
                // We need to HOLD through the volatility and let these run.
                // 
                // Time limits by gain level (AGGRESSIVE for moonshots):
                //   <50%      → max 45 mins (normal trade)
                //   50-100%   → max 2 hours (decent runner)
                //   100-500%  → max 6 hours (strong runner)
                //   500-2000% → max 12 hours (potential moonshot)
                //   2000-10000% → max 24 hours (confirmed moonshot!)
                //   10000%+   → max 48 hours (100x+ LET IT ABSOLUTELY RIP)
                //   100000%+  → max 72 hours (1000x+ GENERATIONAL WEALTH)
                //   1000000%+ → NO TIME LIMIT (10,000x+ LIFE CHANGING - ride til death)
                // 
                // LEARNING LAYER: ExitIntelligence learned optimal hold times influence this.
                // If AI learned longer holds are more profitable, extend the limits.
                // 
                val learnedHoldMultiplier = if (ExitIntelligence.getTotalExits() >= 20) {
                    // If learned optimal hold > 10 mins, scale up time limits.
                    // V5.9.97: cap at 1.5x (was 2.5x). Log showed the 2.5x
                    // cap was letting winners overstay into round-trip —
                    // unc peaked +X% then exited at +30% after 279m. Shorter
                    // max-hold forces earlier profit lock-in on mid-tier
                    // wins without cutting legit moonshots (they hit the
                    // upper paperGainPct brackets and get 12-72h anyway).
                    val learnedOptimal = ExitIntelligence.getLearnedOptimalHoldMinutes()
                    (learnedOptimal.toDouble() / 10.0).coerceIn(0.8, 1.5)
                } else 1.0  // Not enough data
                
                val maxHoldForGain = when {
                    paperGainPct >= 1000000.0 -> Double.MAX_VALUE  // 10,000x+ → NO LIMIT
                    paperGainPct >= 100000.0  -> 72.0 * 60.0 * learnedHoldMultiplier  // 1,000x+
                    paperGainPct >= 10000.0   -> 48.0 * 60.0 * learnedHoldMultiplier  // 100x+
                    paperGainPct >= 2000.0    -> 24.0 * 60.0 * learnedHoldMultiplier  // 20x+
                    paperGainPct >= 500.0     -> 12.0 * 60.0 * learnedHoldMultiplier  // 5x+
                    paperGainPct >= 100.0     -> 6.0 * 60.0 * learnedHoldMultiplier   // 2x+
                    paperGainPct >= 50.0      -> 2.0 * 60.0 * learnedHoldMultiplier   // 50%+
                    else                      -> 45.0 * learnedHoldMultiplier         // Small gains
                }
                
                if (paperHeldMins >= maxHoldForGain) {
                    ErrorLogger.info("Strategy", "🏃 PAPER RUNNER EXIT: ${ts.symbol} +${paperGainPct.toInt()}% after ${paperHeldMins.toInt()}m (max=${maxHoldForGain.toInt()}m, learnedMult=${String.format("%.2f", learnedHoldMultiplier)})")
                    return "EXIT"
                }
                
                return "WAIT"  // Keep holding with trail
            }
            
            // REAL MODE: Full exit logic
            if (phase in listOf("breakdown", "dying")) return "EXIT"

            // V5.9.107: PROFIT-FLOOR MILESTONE LOCK (LIVE mode)
            // Mirrors the paper-mode lock at V5.9.106 so live positions also
            // bank moonshots on tick-to-tick crashes past the normal trail.
            // Updates peakGainPct in-place (live mode didn't always refresh
            // it before this commit), then exits if the current gain has
            // fallen below the milestone floor for that peak.
            // V5.0.9465 — same milestone policy; raw ts.ref is no longer compared with an economic peak.
            if (liveMilestoneExit9465(ts, pct(pos.entryPrice, ts.ref))) return "EXIT"

            // FIX 1c: Brain exit threshold — negative delta = tighter exits (take profit sooner)
            val brainExitAdj    = try { brain()?.exitThresholdDelta ?: 0.0 } catch (_: Exception) { 0.0 }
            val baseExitThresh  = modeConf?.exitScoreThreshold ?: c.exitScoreThreshold
            val effectiveExitThresh = (baseExitThresh + brainExitAdj).coerceIn(35.0, 75.0)
            if (exitScore >= effectiveExitThresh) return "EXIT"
            if (exhaust && exitScore >= effectiveExitThresh * 0.68) return "EXIT"

            // v4.1: Post-spike = always exit (SAAD lesson — don't ride the dump)
            val gainNow  = pct(ts.position.entryPrice, ts.ref)
            val spikeNow = detectSpikeTop(hist, prices, gainNow)
            if (spikeNow.isPostSpike) return "EXIT"
            if (spikeNow.protectMode && spikeNow.wickRejection) return "EXIT"

            // v4: Bear fan = strong exit signal
            if (emafan.alignment == EmaAlignment.BEAR_FAN && exitScore >= 35) return "EXIT"

            if (prices.size >= 4) {
                val tail = prices.takeLast(3)
                if (tail.all { it < meta.ema8 } && exitScore >= 25) return "EXIT"
            }

            val heldMins2 = (System.currentTimeMillis() - pos.entryTime) / 60_000.0
            val tfScale2  = ts.candleTimeframeMinutes.toDouble().coerceAtLeast(1.0)
            val gainPct   = pct(pos.entryPrice, ts.ref)

            val maxHold = effectiveMaxHoldMins(ts, tfScale2, emafan, vol, press, gainPct)
            if (heldMins2 > maxHold)                       return "EXIT"
            if (heldMins2 < cfg().minHoldMins * tfScale2) return "WAIT"

            // Losing hold: 48h grace period on long-hold, 8×tfScale otherwise
            val maxLosing = if (ts.position.isLongHold) 48.0 * 60.0
                            else 8.0 * tfScale2
            if (gainPct < 0 && heldMins2 > maxLosing) return "EXIT"

            if (phase == "distribution" && exitScore >= 35) return "EXIT"
            if (phase == "choppy_range" && exitScore >= 40) return "EXIT"
            return "WAIT"
        }

        // No position — check cooldown + post-win boost
        val msSinceExit   = System.currentTimeMillis() - ts.lastExitTs
        val inCooldown    = msSinceExit < cfg().entryCooldownSec * 1_000L

        // v4.4: Post-win re-entry boost — token proved itself, lower threshold temporarily
        var adjustedEntryScore = entryScore
        val postWinActive = ts.lastExitWasWin
            && msSinceExit < (cfg().postWinReentryBoostMins * 60_000.0).toLong()
        if (postWinActive && !inCooldown) {
            adjustedEntryScore = (adjustedEntryScore + cfg().postWinEntryThresholdBoost).coerceIn(0.0, 100.0)
        }

        // CHANGE 7: Source quality propagates to entry score
        if (!ts.position.isOpen && ts.source.isNotBlank()) {
            val srcBoost = when {
                ts.source.contains("GRAD",    ignoreCase = true) ->  5.0
                ts.source.contains("TRENDING",ignoreCase = true) ->  3.0
                ts.source.contains("BOOSTED", ignoreCase = true) ->  2.0
                else -> 0.0
            }
            if (srcBoost > 0)
                adjustedEntryScore = (adjustedEntryScore + srcBoost).coerceIn(0.0, 100.0)
        }

        // v5.1: Smart established token scoring (replaces blunt 30d cutoff)
        // ═══════════════════════════════════════════════════════════════════
        // Age alone is NOT a disqualifier. WOJAK (135d, 13.3K holders, $336K
        // liquidity) is MORE stable than a 3-day token with 200 holders.
        //
        // What actually matters for older tokens:
        //   GOOD signs → holders still growing, liquidity healthy, vol consistent
        //   BAD signs  → holders declining, liquidity thin, vol dying, EMA bear fan
        //
        // The system applies adjustments (positive or negative) based on the
        // combination of these signals, not age alone.
        if (!ts.position.isOpen && mode == TradingMode.RANGE_TRADE) {
            adjustedEntryScore = applyEstablishedTokenScore(
                entryScore = adjustedEntryScore,
                ts         = ts,
                tokenAgeMins = tokenAgeMins,
                hist       = hist,
            )
        }

        if (inCooldown && !cfg().paperMode) {
            // Skip cooldown check in paper mode - we want to trade more to learn
            if (!smartReentry(ts, phase, hist, whale, curve)) return "WAIT"
        }

        // ═══════════════════════════════════════════════════════════════════
        // TradingMemory - Apply learned pattern penalties
        // V5.2 FIX: PAPER MODE: NO PENALTIES - learn from everything freely
        // REAL MODE: Apply learned penalties to minimize risk
        // ═══════════════════════════════════════════════════════════════════
        val isPaperMode = cfg().paperMode
        
        // V5.2: Skip ALL TradingMemory penalties in Paper Mode
        // Paper trading is for exploration - let it trade without restrictions
        if (!isPaperMode) {
            val memoryPatternPenalty = TradingMemory.getPatternPenalty(
                phase = phase,
                emaFan = emafan.alignment.name,
                source = ts.source.ifBlank { "UNKNOWN" },
            )
            if (memoryPatternPenalty > 0) {
                val actualPenalty = (memoryPatternPenalty / 2.0).coerceAtMost(15.0)
                adjustedEntryScore -= actualPenalty
                ErrorLogger.debug("AI", "🤖 PENALTY: ${ts.symbol} -${actualPenalty.toInt()} pts (real)")
            }
            
            // Check if this token was a loser before (LIVE ONLY)
            val tokenHistory = TradingMemory.getTokenLossHistory(ts.mint)
            if (tokenHistory != null && tokenHistory.lossCount >= 3) {
                ErrorLogger.info("AI", "🤖 BLOCK: ${ts.symbol} - ${tokenHistory.lossCount} prior losses")
                return "WAIT"
            }
            
            // Check token risk score (LIVE ONLY)
            val riskScore = TradingMemory.getTokenRiskScore(
                liquidity = ts.lastLiquidityUsd,
                mcap = ts.lastMcap,
                holderConcentration = 0.0,
                devHoldingPct = 0.0,
                ageHours = tokenAgeMins / 60.0,
                hadSocials = false,
                isPumpFun = ts.source.contains("pump", ignoreCase = true),
                volumeToLiqRatio = if (ts.lastLiquidityUsd > 0) hist.lastOrNull()?.vol?.div(ts.lastLiquidityUsd) ?: 0.0 else 0.0,
            )
            
            if (riskScore >= 80) {
                val penalty = (riskScore - 70) / 3
                adjustedEntryScore -= penalty
                ErrorLogger.debug("AI", "🤖 RISK: ${ts.symbol} score=$riskScore -$penalty pts")
            }
        }

        // Phase blocks - PAPER MODE blocks NOTHING except rugs
        val phaseBlockList = if (isPaperMode) {
            listOf("rug_likely")  // Only block obvious rugs in paper mode
        } else {
            listOf("breakdown", "distribution", "dying", "rug_likely")
        }
        if (phase in phaseBlockList) return "WAIT"

        // ══════════════════════════════════════════════════════════════
        // IMPROVEMENT #1: SMARTER ENTRY TIMING - Don't chase pumps
        // Wait for pullback/consolidation instead of buying at peaks
        // ══════════════════════════════════════════════════════════════
        val recentHigh = if (prices.size >= 5) prices.takeLast(5).maxOrNull() ?: ts.ref else ts.ref
        val distanceFromHigh = if (recentHigh > 0) ((recentHigh - ts.ref) / recentHigh) * 100 else 0.0
        val isPullback = distanceFromHigh >= 5.0  // 5%+ below recent high = pullback
        val isChasing = distanceFromHigh < 2.0 && phase == "pumping"  // Near highs while pumping = chasing
        
        // Check RSI for oversold bounce (if we have enough data)
        val rsiVal = currentRsi8521(prices)
        val rsiOversold = rsiVal < 35  // RSI below 35 = oversold
        
        // ══════════════════════════════════════════════════════════════
        // IMPROVEMENT #3: SETUP QUALITY GRADING (A+ / B / C)
        // Better setups get larger position sizes via meta.setupQuality
        // ══════════════════════════════════════════════════════════════
        var setupQuality = "C"  // Default: basic setup
        var qualityScore = 0
        
        // Check for quality signals
        if (meta.chartPattern.isNotEmpty() && meta.chartPatternConf >= 60) qualityScore += 3  // Chart pattern
        if (emafan.alignment == EmaAlignment.BULL_FAN) qualityScore += 2  // EMA fan bullish
        if (isPullback) qualityScore += 2  // Buying pullback not peak
        if (rsiOversold) qualityScore += 2  // RSI oversold bounce
        if (meta.holderConcentration < 15) qualityScore += 1  // Good holder distribution
        if (vol > 50) qualityScore += 1  // Strong volume
        if (press > 60) qualityScore += 1  // Buy pressure
        
        // Deductions
        if (isChasing) qualityScore -= 3  // Chasing pump = bad
        if (phase == "distribution") qualityScore -= 2
        if (meta.holderConcentration > 40) qualityScore -= 2  // Too concentrated
        
        setupQuality = when {
            qualityScore >= 6 -> "A+"   // Excellent setup
            qualityScore >= 4 -> "A"    // V5.9.90: strong setup (new tier)
            qualityScore >= 2 -> "B"    // V5.9.90: good setup (relaxed from 3)
            else -> "C"                  // Basic setup
        }
        
        // Store quality in meta for SmartSizer to use
        val enhancedMeta = meta.copy(setupQuality = setupQuality)
        
        // ══════════════════════════════════════════════════════════════
        // ENTRY INTELLIGENCE AI — Score entry conditions for learning
        // ══════════════════════════════════════════════════════════════
        // Calculate EMA for price vs EMA comparison
        val emaShortVal = if (prices.size >= 8) ema(prices.takeLast(10), 8) else ts.ref
        val latestPrice = hist.lastOrNull()?.priceUsd ?: ts.ref
        // Calculate ATR (average true range) for volatility
        val atrVal = if (hist.size >= 5) {
            hist.takeLast(5).map { candle -> 
                val high = if (candle.highUsd > 0) candle.highUsd else candle.priceUsd
                val low = if (candle.lowUsd > 0) candle.lowUsd else candle.priceUsd
                val close = candle.priceUsd
                if (close > 0) kotlin.math.abs(high - low) / close * 100 else 0.0
            }.average()
        } else 5.0
        
        val entryConditions = EntryIntelligence.EntryConditions(
            buyPressure = press,
            volumeScore = vol,
            priceVsEma = if (emaShortVal > 0) ((latestPrice - emaShortVal) / emaShortVal * 100).coerceIn(-50.0, 50.0) else 0.0,
            rsi = rsiVal,
            momentum = adjustedEntryScore,
            hourOfDay = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).get(java.util.Calendar.HOUR_OF_DAY),
            volatility = atrVal,
            liquidityUsd = ts.lastLiquidityUsd,
            topHolderPct = ts.safety.topHolderPct,
            isNearSupport = meta.posInRange < 25.0,
            isNearResistance = meta.posInRange > 75.0,
            candlePattern = if (meta.chartPattern.isNotEmpty()) meta.chartPattern.lowercase() else "none",
        )
        val entryAiScore = EntryIntelligence.scoreEntry(entryConditions)
        
        // ══════════════════════════════════════════════════════════════
        // FILTER PASS = BUY (both modes, but paper is more aggressive)
        // If we got past all the blocks above, we SHOULD trade
        // ══════════════════════════════════════════════════════════════
        
        if (isPaperMode) {
            // PAPER MODE: Still buy but penalize chasing
            if (isChasing && !isPullback) {
                ErrorLogger.debug("Strategy", "⚠️ ${ts.symbol}: Chasing pump - waiting for pullback")
                return "WAIT"
            }
            
            // ═══════════════════════════════════════════════════════════════════
            // FIX: Entry AI AVOID should block even in paper mode
            // The old logic was letting bad trades through "for learning" but
            // this just pollutes the learning data with guaranteed losses
            // Paper mode should learn from GOOD trades, not garbage
            // ═══════════════════════════════════════════════════════════════════
            if (entryAiScore.recommendation == EntryIntelligence.EntryRecommendation.AVOID) {
                if (entryAiScore.confidence >= 0.7) {
                    // High confidence AVOID = hard block even in paper
                    ErrorLogger.info("Strategy", "🤖 ${ts.symbol}: Entry AI BLOCKS (score=${entryAiScore.score}, conf=${(entryAiScore.confidence*100).toInt()}%) - AVOID")
                    return "WAIT"
                } else if (entryAiScore.confidence >= 0.5 && entryAiScore.score < 40) {
                    // Medium confidence + low score = also block
                    ErrorLogger.info("Strategy", "🤖 ${ts.symbol}: Entry AI says AVOID (score=${entryAiScore.score}, conf=${(entryAiScore.confidence*100).toInt()}%) - blocking low score")
                    return "WAIT"
                } else {
                    // Low confidence AVOID - allow but tag it
                    ErrorLogger.info("Strategy", "🤖 ${ts.symbol}: Entry AI warns AVOID (score=${entryAiScore.score}, conf=${(entryAiScore.confidence*100).toInt()}%) - allowing for learning")
                }
            }
            
            // Also block WAIT recommendation if score is really low
            if (entryAiScore.recommendation == EntryIntelligence.EntryRecommendation.WAIT && 
                entryAiScore.score < 35) {
                ErrorLogger.info("Strategy", "🤖 ${ts.symbol}: Entry AI WAIT + low score=${entryAiScore.score} - blocking")
                return "WAIT"
            }
            
            val entryType = when {
                isPullback && rsiOversold -> "PULLBACK+RSI"
                isPullback -> "PULLBACK"
                rsiOversold -> "RSI_BOUNCE"
                else -> "MOMENTUM"
            }
            val aiTag = when (entryAiScore.recommendation) {
                EntryIntelligence.EntryRecommendation.STRONG_BUY -> "⭐"
                EntryIntelligence.EntryRecommendation.BUY -> ""
                EntryIntelligence.EntryRecommendation.WAIT -> "⏳"
                EntryIntelligence.EntryRecommendation.AVOID -> "⚠️"
            }
            // V3.2: Suppress legacy log noise when V3 engine is driving decisions
            if (!cfg().v3EngineEnabled) {
                ErrorLogger.info("Strategy", "🟢 ${ts.symbol}: PAPER BUY ($entryType) $aiTag| quality=$setupQuality phase=$phase liq=$${ts.lastLiquidityUsd.toInt()} entry=${adjustedEntryScore.toInt()}")
            }
            return "BUY"
        }
        
        // REAL MODE: Still check score thresholds but less strict
        // If we got past all safety/phase blocks, we're already filtered
        // LOWERED: Enter earlier with score >= 5 (was 10)
        if (adjustedEntryScore >= 5 && ts.lastLiquidityUsd >= 300) {
            // V3.2: Suppress legacy log noise when V3 engine is driving decisions
            if (!cfg().v3EngineEnabled) {
                ErrorLogger.info("Strategy", "${ts.symbol}: REAL BUY (filter pass) | score=${adjustedEntryScore.toInt()} phase=$phase")
            }
            return "BUY"
        }

        // v4: block on volume divergence ONLY if severe (REAL MODE ONLY)
        if (volDiv && adjustedEntryScore < 30) return "WAIT"  // raised from 40 to let more trades through

        // Pullback entry — lower thresholds when buying a confirmed dip
        val pb = isPullbackEntry(hist, prices)
        val adj = if (pb) 8 else 0  // reduce threshold by 8 on pullback

        // FIX 1b: Apply BotBrain learned threshold adjustments
        // brain.effectiveEntryThreshold(base) returns base + entryThresholdDelta
        // A negative delta means brain has learned to be MORE aggressive (lower bar)
        // A positive delta means brain learned caution (higher bar)
        val sTierTh   = if (cfg().scalingModeEnabled) ScalingMode.activeTier(TreasuryManager.treasurySol * WalletManager.lastKnownSolPrice) else ScalingMode.Tier.MICRO
        val tokenTh   = ScalingMode.tierForToken(ts.lastLiquidityUsd, ts.lastFdv)
        // FIX 8: Regime compounds with tier threshold adj
        // In BEAR regime, higher-tier entries need even stronger signals
        // BUT keep adjustments minimal to avoid over-filtering
        val regimeCompound = when {
            brain()?.regimeBullMult != null && (brain()?.regimeBullMult ?: 1.0) < 0.70 -> 3.0  // bear = only +3 (was +5)
            else -> 0.0
        }
        val tierThAdj = if (tokenTh.ordinal >= sTierTh.ordinal) when (sTierTh) {
            ScalingMode.Tier.INSTITUTIONAL -> 8.0 + regimeCompound   // was 15
            ScalingMode.Tier.SCALED        -> 5.0 + regimeCompound   // was 10
            ScalingMode.Tier.GROWTH        -> 2.0 + regimeCompound   // was 5
            else                           -> 0.0 + regimeCompound
        } else regimeCompound

                val brainAdj = try { brain()?.entryThresholdDelta ?: 0.0 } catch (_: Exception) { 0.0 }

        when (mode) {
            TradingMode.LAUNCH_SNIPE -> {
                ErrorLogger.debug("Strategy", "${ts.symbol}: LAUNCH_SNIPE mode, phase=$phase, adjEntry=${adjustedEntryScore.toInt()}")
                when (phase) {
                    // ULTRA AGGRESSIVE - enter as early as possible
                    "pre_pump"      -> if (adjustedEntryScore >= (15 + brainAdj + tierThAdj) - adj) return "BUY"  // V5.0: lowered from 20
                    "pumping"       -> if (adjustedEntryScore >= (10 + brainAdj + tierThAdj) - adj) return "BUY"  // V5.0: lowered from 15
                    "pump_pullback" -> if (adjustedEntryScore >= (5 + brainAdj + tierThAdj))        return "BUY"  // V5.0: lowered from 10
                    "early_unknown" -> if (adjustedEntryScore >= (15 + brainAdj + tierThAdj) - adj) return "BUY"  // V5.0: lowered from 25
                    "accumulation"  -> if (adjustedEntryScore >= (10 + brainAdj + tierThAdj) - adj) return "BUY"  // V5.0: lowered from 15
                }
            }
            TradingMode.RANGE_TRADE -> {
                ErrorLogger.debug("Strategy", "${ts.symbol}: RANGE_TRADE mode, phase=$phase, adjEntry=${adjustedEntryScore.toInt()}")
                when (phase) {
                    "range" -> {
                        // Bottom 25% required + stability: 2+ of last 4 candles in bottom 30%
                        // Prevents momentary dips on oscillating bases (WOJAK pattern)
                        val recentPosInRange = run {
                            val w12 = prices.takeLast(12)
                            if (w12.size < 4) listOf(meta.posInRange)
                            else {
                                val hi = w12.max(); val lo = w12.min()
                                w12.takeLast(4).map { p ->
                                    if (hi != lo) (p - lo) / (hi - lo) * 100.0 else 50.0
                                }
                            }
                        }
                        val stableAtBottom = recentPosInRange.count { it < 30.0 } >= 2
                        if (meta.posInRange < 25.0 && stableAtBottom && adjustedEntryScore >= 20 + tierThAdj - adj) return "BUY"  // lowered from 30
                    }
                    "strong_reclaim" -> {
                        val volOk = hist.takeLast(3).let {
                            it.size >= 2 && it.last().vol >= it.first().vol * 0.9
                        }
                        if (adjustedEntryScore >= 20 - adj && volOk) return "BUY"  // lowered from 28
                    }
                    "reclaim_attempt" -> {
                        val volOk = hist.takeLast(3).let {
                            it.size >= 2 && it.last().vol >= it.first().vol
                        }
                        if (adjustedEntryScore >= 25 - adj && volOk) return "BUY"  // lowered from 35
                    }
                    "cooling" -> {
                        val fanOk = emafan.alignment in listOf(
                            EmaAlignment.BULL_FAN, EmaAlignment.BULL_FLAT)
                        if (adjustedEntryScore >= 30 - adj && meta.posInRange < 40.0 && fanOk) return "BUY"  // lowered from 40
                    }
                }
            }
        }

        // CATCH-ALL: If entry score is decent, buy regardless of phase
        // PAPER MODE: Much more aggressive to help brain learn faster
        // REAL MODE: Use learned thresholds, be more conservative
        // (isPaperMode already defined above)
        
        val catchAllThreshold = if (isPaperMode) {
            // PAPER MODE: Very low threshold - trade a lot to learn
            5.0 + brainAdj
        } else {
            // REAL MODE: Use brain's learned threshold adjustment
            15.0 + brainAdj
        }
        
        val hasMinQuality = if (isPaperMode) {
            // PAPER MODE: Minimal requirements - learn from everything
            ts.lastLiquidityUsd >= 500 &&
            ts.lastMcap >= 1000
        } else {
            // REAL MODE: Stricter quality requirements
            ts.lastLiquidityUsd >= 1000 &&
            ts.lastMcap >= 2000 &&
            (meta.volScore >= 5 || meta.pressScore >= 15)
        }
        
        val blockedPhases = if (isPaperMode) {
            // PAPER MODE: Only block obvious rugs
            listOf("rug_likely")
        } else {
            // REAL MODE: Block more risky phases
            listOf("breakdown", "dying", "rug_likely")
        }
        
        if (adjustedEntryScore >= catchAllThreshold && hasMinQuality && phase !in blockedPhases) {
            val modeLabel = if (isPaperMode) "PAPER" else "REAL"
            ErrorLogger.info("Strategy", "${ts.symbol}: CATCH-ALL BUY [$modeLabel] | phase=$phase score=${adjustedEntryScore.toInt()} threshold=${catchAllThreshold.toInt()}")
            return "BUY"
        }

        return when (phase) {
            "pre_pump"        -> "WAIT_BUILDING"
            "pumping"         -> "WAIT_PULLBACK"
            "pump_pullback"   -> "WAIT_CONFIRM"
            "cooling"         -> "WAIT_COOLING"
            "reclaim_attempt" -> "WAIT_CONFIRM"
            "strong_reclaim"  -> "WAIT_CONFIRM"
            "micro_cap_wait"  -> "WAIT_HOLDERS"
            "choppy_range"    -> "WAIT_CHOP"
            else              -> "WAIT"
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Smart re-entry
    // ─────────────────────────────────────────────────────────────────

    private fun smartReentry(
        ts: TokenState,
        phase: String,
        hist: List<Candle>,
        whale: WhaleDetector.WhaleSignal,
        curve: BondingCurveTracker.CurveState,
    ): Boolean {
        val lastExitPrice = ts.lastExitPrice
        val currentPrice  = ts.lastPrice

        if (phase in listOf("breakdown", "dying", "distribution", "overextended",
                            "choppy_range", "micro_cap_wait")) return false

        if (lastExitPrice > 0 && currentPrice > 0) {
            val moveSinceExit = Math.abs((currentPrice - lastExitPrice) / lastExitPrice * 100.0)
            if (moveSinceExit < 5.0) return false
        }

        val bullishPhase = phase in listOf("pre_pump", "pumping", "pump_pullback",
                                            "range", "reclaim_attempt", "strong_reclaim")
        if (!bullishPhase) return false

        val whaleConfirm  = whale.hasWhaleActivity && whale.whaleScore >= 50
        val curveConfirm  = curve.stage == BondingCurveTracker.CurveStage.PRE_GRAD
                            || curve.stage == BondingCurveTracker.CurveStage.GRADUATING
        val prePumpFresh  = phase == "pre_pump"
        val strongReclaim = phase == "strong_reclaim"  // v4

        // ── V5.9.889 — hist param finally consumed in re-entry decision ──
        // Audit found 'hist: List<Candle>' was accepted but NEVER read.
        // Re-entries were greenlit by phase/whale/curve alone — meaning
        // a dead-cat bounce on a bullish-LABELED phase could trigger
        // re-entry even if the LAST FEW CANDLES were trending down.
        //
        // Soft confirmation gate: if the recent candle action is showing
        // active distribution (sells dominate buys 2:1 over last 3
        // candles AND price slope is negative), block re-entry.
        // This is a SAFETY veto — distribution-into-our-re-entry is
        // exactly the 'stupid decision' category per doctrine #86.
        // Whale/curve/pre_pump can still override if signal is strong.
        var distributionVeto = false
        try {
            val recent = hist.takeLast(3).filter { it.priceUsd > 0 }
            if (recent.size >= 3) {
                val totalBuys = recent.sumOf { it.buysH1.toDouble() }
                val totalSells = recent.sumOf { it.sellsH1.toDouble() }
                val priceSlope = recent.last().priceUsd - recent.first().priceUsd
                // 2:1 sell dominance + downward price = active distribution
                if (totalSells >= totalBuys * 2.0 && priceSlope < 0.0 &&
                    totalSells >= 6) {  // require min sample (6 sells) to avoid noise
                    distributionVeto = true
                }
            }
        } catch (_: Throwable) { /* fail-open */ }

        // Strong whale signal can override distribution (smart money buying
        // INTO retail selling is the classic accumulation pattern). Curve
        // graduating override too — that's a structural event, not noise.
        if (distributionVeto && !(whale.hasWhaleActivity && whale.whaleScore >= 70)
                             && curve.stage != BondingCurveTracker.CurveStage.GRADUATING) {
            return false
        }

        return whaleConfirm || curveConfirm || prePumpFresh || strongReclaim
    }

    // ─────────────────────────────────────────────────────────────────
    // Dynamic hold extension (v4: EMA fan scoring as primary signal)
    // ─────────────────────────────────────────────────────────────────

    private fun calcHoldExtension(
        ts: TokenState,
        volScore: Double,
        pressScore: Double,
    ): Double {
        val c   = cfg()
        var pts = 0.0

        // 1. Volume health
        pts += when {
            volScore >= 70 -> 40.0
            volScore >= c.holdExtendVolThreshold ->
                (volScore - c.holdExtendVolThreshold) /
                (70.0 - c.holdExtendVolThreshold) * 30.0 + 10.0
            volScore >= 40 -> 5.0
            else           -> 0.0
        }

        // 2. Buyer pressure
        pts += when {
            pressScore >= 65 -> 30.0
            pressScore >= c.holdExtendPressThreshold ->
                (pressScore - c.holdExtendPressThreshold) /
                (65.0 - c.holdExtendPressThreshold) * 20.0 + 10.0
            else -> 0.0
        }

        // 3. Holder count growing
        val hist = ts.history.toList()
        if (hist.size >= 5) {
            val recentHolders  = hist.takeLast(3).map { it.holderCount }.filter { it > 0 }
            val earlierHolders = hist.takeLast(8).take(4).map { it.holderCount }.filter { it > 0 }
            if (recentHolders.isNotEmpty() && earlierHolders.isNotEmpty()) {
                val recentAvg  = recentHolders.average()
                val earlierAvg = earlierHolders.average()
                pts += when {
                    recentAvg > earlierAvg * 1.15 -> 20.0
                    recentAvg > earlierAvg * 1.05 -> 10.0
                    recentAvg < earlierAvg * 0.95 -> -10.0
                    else                           -> 5.0
                }
            }
        }

        // 4. Higher highs forming
        if (hist.size >= 6) {
            val prices = hist.takeLast(6).map { it.ref }
            val high1  = prices.take(3).max()
            val high2  = prices.takeLast(3).max()
            pts += when {
                high2 > high1 * 1.05 -> 10.0
                high2 < high1 * 0.95 -> -5.0
                else                 -> 3.0
            }
        }

        // 5. v4: EMA fan — the key change for multi-hour runners
        // MOONDO ran 5h and Optimistic ran 11h with a consistent bull fan.
        // Without this, the 25 min base window was exiting these at 2-5x
        // instead of letting them run to 70-100x.
        val prices = hist.map { it.ref }
        val emafan = calcEmaFan(prices)
        pts += when (emafan.alignment) {
            EmaAlignment.BULL_FAN   -> 25.0 + if (emafan.widening) 5.0 else 0.0
            EmaAlignment.BULL_FLAT  -> 10.0
            EmaAlignment.FLAT       -> 0.0
            EmaAlignment.BEAR_FLAT  -> -15.0
            EmaAlignment.BEAR_FAN   -> -30.0
        }

        pts += macroContext8521(chartFrames8521(ts, System.currentTimeMillis()))

        // Long-hold positions always get full extension — conviction was
        // already verified externally, keep exit score low while trend holds
        if (ts.position.isLongHold) return 100.0
        return pts.coerceIn(0.0, 100.0)
    }

    // ─────────────────────────────────────────────────────────────────
    // Long-hold conviction scoring
    // ─────────────────────────────────────────────────────────────────

    /**
     * Returns 0-100 conviction score for long-hold promotion.
     * Score >= 70 → position can hold for up to longHoldMaxDays.
     * Any non-negotiable failure → returns 0 immediately.
     *
     * Non-negotiables (instant fail):
     *   • EMA not BULL_FAN or BULL_FLAT
     *   • Position is losing (gainPct < longHoldMinGainPct)
     *   • Liquidity too thin to exit safely over days
     *   • Holder count below minimum (rug risk)
     *   • Treasury gate not met (no locked profits yet)
     *   • Wallet exposure cap would be exceeded
     *
     * Scored criteria (build to 100):
     *   • EMA fan quality and widening          (up to 30pts)
     *   • Holder growth velocity                (up to 25pts)
     *   • Liquidity depth                       (up to 20pts)
     *   • Volume consistency                    (up to 15pts)
     *   • Buyer pressure                        (up to 10pts)
     */
    private fun calcConviction(
        ts: TokenState,
        emafan: EmaFanSignal,
        vol: Double,
        press: Double,
        gainPct: Double,
        walletSol: Double = 0.0,           // passed in — avoids BotService.instance
        existingLHSol: Double = 0.0,       // current long-hold exposure
    ): Double {
        val c = cfg()
        if (!c.longHoldEnabled) return 0.0

        // Non-negotiables
        if (emafan.alignment !in listOf(EmaAlignment.BULL_FAN, EmaAlignment.BULL_FLAT)) return 0.0
        if (gainPct < c.longHoldMinGainPct) return 0.0
        if (ts.lastLiquidityUsd < c.longHoldMinLiquidityUsd) return 0.0
        if ((ts.history.lastOrNull()?.holderCount ?: 0) < c.longHoldMinHolders) return 0.0
        if (c.longHoldTreasuryGate && TreasuryManager.treasurySol < 0.01) return 0.0

        // Wallet headroom — values injected as params (no BotService.instance)
        val maxLongHoldSol = if (walletSol > 0) walletSol * c.longHoldWalletPct
                             else Double.MAX_VALUE
        if (walletSol > 0 && existingLHSol + ts.position.costSol > maxLongHoldSol) return 0.0

        // Scored criteria
        var score = 0.0
        score += when {
            emafan.alignment == EmaAlignment.BULL_FAN && emafan.widening -> 30.0
            emafan.alignment == EmaAlignment.BULL_FAN                    -> 22.0
            else                                                          -> 10.0
        }
        score += when {
            ts.holderGrowthRate >= 10.0                  -> 25.0
            ts.holderGrowthRate >= c.longHoldHolderGrowthMin -> 15.0
            ts.holderGrowthRate >= 0.0                   ->  5.0
            else                                         ->  0.0
        }
        score += when {
            ts.lastLiquidityUsd >= 200_000.0 -> 20.0
            ts.lastLiquidityUsd >= 100_000.0 -> 15.0
            ts.lastLiquidityUsd >= 50_000.0  -> 10.0
            else                             ->  5.0
        }
        score += when {
            vol >= 70 -> 15.0
            vol >= 55 -> 10.0
            vol >= 40 ->  5.0
            else      ->  0.0
        }
        score += when {
            press >= 60 -> 10.0
            press >= 50 ->  5.0
            else        ->  0.0
        }
        return score.coerceIn(0.0, 100.0)
    }

    /** Effective max hold in minutes — standard or long-hold extended */
    private fun effectiveMaxHoldMins(
        ts: TokenState,
        tfScale: Double,
        emafan: EmaFanSignal,
        vol: Double,
        press: Double,
        gainPct: Double,
        walletSol: Double = 0.0,
        existingLHSol: Double = 0.0,
    ): Double {
        val c        = cfg()
        val standard = c.maxHoldMinsHard * tfScale
        if (!c.longHoldEnabled) return standard

        if (ts.position.isLongHold) return c.longHoldMaxDays * 24.0 * 60.0

        val conviction = calcConviction(ts, emafan, vol, press, gainPct, walletSol, existingLHSol)
        return if (conviction >= 70.0) c.longHoldMaxDays * 24.0 * 60.0
               else                   standard
    }

    // ─────────────────────────────────────────────────────────────────
    // Sentiment overlay (unchanged)
    // ─────────────────────────────────────────────────────────────────

    private fun applySentimentOverlay(
        ts: TokenState,
        entryScore: Double,
        exitScore: Double,
        c: com.lifecyclebot.data.BotConfig,
    ): Pair<Double, Double> {
        var es = entryScore; var xs = exitScore
        val sentiment = ts.sentiment
        // v4.4: Only use sentiment when API keys are actually configured — avoids noise
        val sentimentActive = c.sentimentEnabled
            && (!c.sentimentRequiresKeys || c.groqApiKey.isNotBlank() || c.telegramBotToken.isNotBlank())
        if (!sentimentActive || sentiment.isStale || sentiment.confidence <= 20) return es to xs

        val decayed = sentiment.decayedScore
        when {
            sentiment.blocked             -> es = 0.0
            decayed < c.sentimentBlockThreshold -> es = (es - 30.0).coerceAtLeast(0.0)
            decayed > c.sentimentBoostThreshold -> {
                val boost = (decayed - c.sentimentBoostThreshold) /
                            (100.0 - c.sentimentBoostThreshold) * c.sentimentEntryBoost
                es = (es + boost).coerceAtMost(100.0)
                xs = (xs - c.sentimentExitBoost * 0.5).coerceAtLeast(0.0)
            }
        }
        if (sentiment.divergenceSignal && decayed > 0 && !ts.position.isOpen)
            es = (es + 15.0).coerceAtMost(100.0)
        if (sentiment.concentrationBlocked) es = 0.0

        return es to xs
    }

    // ── Spike detection helper ────────────────────────────────────────

    data class SpikeResult(
        val isSpike: Boolean = false,
        val isPostSpike: Boolean = false,
        val protectMode: Boolean = false,
        val wickRejection: Boolean = false,
        val urgency: Double = 0.0,
    )

    /**
     * Detect price spikes and wick rejections for exit/entry decisions.
     * A spike is a rapid price increase followed by reversal - classic pump-and-dump pattern.
     */
    private fun detectSpikeTop(
        history: List<Candle>,
        prices: List<Double>,
        gainPct: Double,
    ): SpikeResult {
        if (history.size < 5 || prices.size < 5) return SpikeResult()
        
        val recent = prices.takeLast(5)
        val peak = recent.max()
        val current = recent.last()
        val dropFromPeak = if (peak > 0) (peak - current) / peak * 100 else 0.0
        
        // Spike detection: rapid gain followed by >15% drop from recent peak
        val isSpike = gainPct > 50 && dropFromPeak > 15
        
        // Post-spike: we've already seen the spike and price is declining
        val isPostSpike = gainPct > 30 && dropFromPeak > 25
        
        // Protect mode: large gain, should be cautious
        val protectMode = gainPct > 100
        
        // Wick rejection: price touched high but closed much lower (>10% from high)
        val lastCandle = history.lastOrNull()
        val wickRejection = lastCandle?.let {
            val candleRange = it.highUsd - it.lowUsd
            val upperWick = it.highUsd - maxOf(it.openUsd, it.priceUsd)
            candleRange > 0 && upperWick / candleRange > 0.6
        } ?: false
        
        // Calculate exit urgency
        val urgency = when {
            isPostSpike -> 50.0
            isSpike -> 35.0
            wickRejection && gainPct > 30 -> 25.0
            else -> 0.0
        }
        
        return SpikeResult(isSpike, isPostSpike, protectMode, wickRejection, urgency)
    }
}
