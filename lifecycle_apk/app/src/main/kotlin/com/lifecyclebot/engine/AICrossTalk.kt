package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SpentMove9526

import com.lifecyclebot.BuildConfig
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.ExitEvidence9483
import com.lifecyclebot.engine.truth.EconomicEventSchema6464
import com.lifecyclebot.engine.truth.RunnerFunnel8297
import com.lifecyclebot.engine.truth.LearnerAttribution8418
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max

/**
 * AICrossTalk - Inter-Layer Communication Hub
 *
 * Hardened version:
 * - evaluates all cross-talk candidates, then returns the strongest one
 * - preserves API compatibility
 * - safer persistence
 * - safer logger usage
 */
object AICrossTalk {

    data class CrossTalkSignal(
        val signalType: SignalType,
        val entryBoost: Double,
        val exitUrgency: Double,
        val confidenceBoost: Double,
        val sizeMultiplier: Double,
        val reason: String,
        val participatingAIs: List<String>,
        val correlationStrength: Double,
    )

    enum class SignalType {
        SMART_MONEY_PUMP,
        COORDINATED_DUMP,
        NARRATIVE_MOMENTUM,
        GOLDEN_HOUR_SETUP,
        REGIME_AMPLIFIED_BULL,
        REGIME_DAMPENED_BEAR,
        LIQUIDITY_WHALE_ALERT,
        BEHAVIOR_PATTERN_MATCH,
        VOLATILITY_SQUEEZE_BREAKOUT,
        FLOW_DIVERGENCE,
        SMART_MONEY_DIVERGENCE,
        DRY_LIQUIDITY_WARNING,
        RUNNER_SETUP,
        META_COGNITION_BOOST,
        META_COGNITION_WARNING,
        MODE_SWITCH_RECOMMENDED,
        NO_CORRELATION,
    }

    data class ModeSwitchSignal(
        val shouldSwitch: Boolean,
        val currentMode: String,
        val recommendedMode: String,
        val confidence: Double,
        val reason: String,
        val participatingAIs: List<String>,
    )

    private data class CachedCrossTalk(val signal: CrossTalkSignal, val timestamp: Long)

    private data class SignalCandidate(
        val signal: CrossTalkSignal,
        val priority: Int,
        val score: Double,
    )

    private var smartMoneyPumpsDetected = 0
    private var coordinatedDumpsDetected = 0
    private var narrativeMomentumDetected = 0
    private var modeSwitchesRecommended = 0
    private var metaCognitionBoostsDetected = 0
    private var totalCrossTalkAnalyses = 0

    private val neutral = SignalProfile()
    private val profiles = ConcurrentHashMap<String, SignalProfile>()
    private val lotCredits = EntrySignalCredit()
    private val learned = java.util.concurrent.atomic.AtomicLong()
    private val rejected = java.util.concurrent.atomic.AtomicLong()
    internal fun creditReport() = lotCredits.report() + " learned=${learned.get()} excluded=${rejected.get()} lanes=${profiles.size}"

    private var regimeAmplificationFactor = 0.3
    private var metaCognitionWeight = 1.2

    private val crossTalkCache = ConcurrentHashMap<String, CachedCrossTalk>()
    private const val CACHE_TTL_MS = 5000L
    private fun cacheKey(mint: String, lane: String?, held: Boolean) =
        "${BotRuntimeController.currentGeneration()}|${RuntimeModeAuthority.isLive()}|$mint|${lane.orEmpty()}|$held"

    fun analyzeCrossTalk(mint: String, symbol: String, isOpenPosition: Boolean): CrossTalkSignal =
        analyzeCrossTalk(mint = mint, symbol = symbol, isOpenPosition = isOpenPosition, lane = null)

    /**
     * V5.0.7654 - cache-only Super Intelligence readback.
     * Never invokes constituent AIs and never refreshes provider/network state.
     */
    fun cachedSignal7654(
        mint: String,
        lane: String?,
        isOpenPosition: Boolean = false,
    ): CrossTalkSignal? {
        if (mint.isBlank()) return null
        val key = cacheKey(mint, lane, isOpenPosition)
        val cached = crossTalkCache[key] ?: return null
        return if (System.currentTimeMillis() - cached.timestamp in 0L..(CACHE_TTL_MS * 2L)) cached.signal else null
    }

    /**
     * V5.9.409 — TokenState convenience overload. Pulls the per-token
     * trading-mode tag directly from `ts.position.tradingMode` so every
     * call site that has a `ts` handle gets lane-aware scaling for free.
     */
    fun analyzeCrossTalk(ts: com.lifecyclebot.data.TokenState, isOpenPosition: Boolean): CrossTalkSignal =
        analyzeCrossTalk(
            mint = ts.mint,
            symbol = ts.symbol,
            isOpenPosition = isOpenPosition,
            lane = ts.position.tradingMode.ifBlank { null },
        )

    /**
     * V5.9.409 — lane-aware cross-talk.
     *
     * Previously this signal hub cached & blended identically across every
     * asset class — a tokenized stock's whale activity and a pump.fun
     * shitcoin's whale activity shared the same cache bucket and the same
     * score weighting.  That pollution is a key reason the proven-meme
     * win-rate collapsed after stocks/alts/perps joined the pipeline.
     *
     * Now:
     *   - Cache key includes the lane, so meme signals never reuse stock
     *     signals (and vice versa).
     *   - The final entryBoost / exitUrgency / confidenceBoost are scaled
     *     by a per-lane weight profile from {@link LaneTag}.  Weights are
     *     calibrated so the meme lane keeps its historical whale /
     *     momentum / narrative emphasis, while stocks/perps/forex use
     *     regime + liquidity profiles more appropriate for their class.
     *
     *   - `lane = null` preserves exact pre-V5.9.409 behaviour for any
     *     call sites that haven't been retro-fitted.
     */
    fun analyzeCrossTalk(
        mint: String,
        symbol: String,
        isOpenPosition: Boolean,
        lane: String?,
    ): CrossTalkSignal {
        val cacheKey = cacheKey(mint, lane, isOpenPosition)
        val now = System.currentTimeMillis()
        val cached = crossTalkCache[cacheKey]

        if (cached != null && now - cached.timestamp in 0L until CACHE_TTL_MS) {
            return cached.signal
        }

        val weights = if (!lane.isNullOrBlank() && RuntimeModeAuthority.isLive())
            profiles[canonLane7329(lane)] ?: neutral else neutral
        totalCrossTalkAnalyses++

        // V4 Meta: Feed narrative activity (non-blocking, read-only)
        try { com.lifecyclebot.v4.meta.NarrativeFlowAI.recordActivity(symbol) } catch (_: Exception) {}

        val whaleSignal = try { WhaleTrackerAI.getWhaleSignal(mint, symbol) } catch (_: Exception) { null }
        val momentum = try { MomentumPredictorAI.getPrediction(mint) } catch (_: Exception) { null }
        val liquidity = try { LiquidityDepthAI.getSignal(mint, symbol, isOpenPosition) } catch (_: Exception) { null }
        val narrative = try { NarrativeDetectorAI.detectNarrative(symbol, "") } catch (_: Exception) { null }
        val narrativeBoost = try { NarrativeDetectorAI.getEntryScoreAdjustment(symbol, "") } catch (_: Exception) { 0.0 }
        val regime = try { MarketRegimeAI.getCurrentRegime() } catch (_: Exception) { null }
        val regimeConfidence = try { MarketRegimeAI.getRegimeConfidence() } catch (_: Exception) { 0.0 }
        val isGoldenHour = try { TimeOptimizationAI.isGoldenHour() } catch (_: Exception) { false }

        val candidates = mutableListOf<SignalCandidate>()

        val isWhaleAccumulating = whaleSignal?.recommendation in listOf("STRONG_BUY", "BUY", "LEAN_BUY")
        val isWhaleSelling = whaleSignal?.recommendation in listOf("STRONG_SELL", "SELL", "LEAN_SELL")

        val isMomentumBullish = momentum in listOf(
            MomentumPredictorAI.MomentumPrediction.STRONG_PUMP,
            MomentumPredictorAI.MomentumPrediction.PUMP_BUILDING
        )
        val isMomentumBearish = momentum == MomentumPredictorAI.MomentumPrediction.DISTRIBUTION

        val isLiquidityGrowing = liquidity?.signal in listOf(
            LiquidityDepthAI.SignalType.LIQUIDITY_SPIKE,
            LiquidityDepthAI.SignalType.LIQUIDITY_GROWING
        )
        val isLiquidityDraining = liquidity?.signal in listOf(
            LiquidityDepthAI.SignalType.LIQUIDITY_COLLAPSE,
            LiquidityDepthAI.SignalType.LIQUIDITY_DRAINING
        )

        val isHotNarrative = narrative != null && narrativeBoost > 5.0

        // 1) SMART MONEY PUMP
        if (isWhaleAccumulating && isMomentumBullish && isLiquidityGrowing && !isOpenPosition) {
            smartMoneyPumpsDetected++

            val whaleStrength = when (whaleSignal?.recommendation) {
                "STRONG_BUY" -> 100.0
                "BUY" -> 70.0
                "LEAN_BUY" -> 40.0
                else -> 0.0
            }
            val momentumStrength = when (momentum) {
                MomentumPredictorAI.MomentumPrediction.STRONG_PUMP -> 100.0
                MomentumPredictorAI.MomentumPrediction.PUMP_BUILDING -> 60.0
                else -> 0.0
            }
            val liquidityStrength = when (liquidity?.signal) {
                LiquidityDepthAI.SignalType.LIQUIDITY_SPIKE -> 100.0
                LiquidityDepthAI.SignalType.LIQUIDITY_GROWING -> 50.0
                else -> 0.0
            }

            val avgStrength = (whaleStrength + momentumStrength + liquidityStrength) / 3.0
            val bonus = weights.pump * (avgStrength / 100.0)
            val regimeMult = getRegimeMultiplier(regime, regimeConfidence, isBullish = true)
            val finalBoost = bonus * regimeMult

            candidates += candidate(
                CrossTalkSignal(
                    signalType = SignalType.SMART_MONEY_PUMP,
                    entryBoost = finalBoost,
                    exitUrgency = 0.0,
                    confidenceBoost = finalBoost * 0.5,
                    sizeMultiplier = (1.0 + (avgStrength / 500.0)).coerceIn(0.5, 1.2),
                    reason = "Whale+Momentum+Liquidity aligned bullish",
                    participatingAIs = listOf("WhaleTracker", "Momentum", "Liquidity"),
                    correlationStrength = avgStrength,
                ),
                priority = 95
            )
        }

        // 2) COORDINATED DUMP
        val bearishSignalCount = listOf(isWhaleSelling, isMomentumBearish, isLiquidityDraining).count { it }
        if (bearishSignalCount >= 2) {
            coordinatedDumpsDetected++

            val participants = buildList {
                if (isWhaleSelling) add("WhaleTracker")
                if (isMomentumBearish) add("Momentum")
                if (isLiquidityDraining) add("Liquidity")
            }

            val correlationStrength = (bearishSignalCount / 3.0) * 100.0
            val urgency = weights.dump * (correlationStrength / 100.0)
            val regimeMult = getRegimeMultiplier(regime, regimeConfidence, isBullish = false)
            val finalUrgency = urgency * regimeMult

            candidates += candidate(
                CrossTalkSignal(
                    signalType = SignalType.COORDINATED_DUMP,
                    entryBoost = -20.0,
                    exitUrgency = finalUrgency,
                    confidenceBoost = -15.0,
                    sizeMultiplier = 0.5,
                    reason = "${participants.joinToString("+")} aligned bearish",
                    participatingAIs = participants,
                    correlationStrength = correlationStrength,
                ),
                priority = if (isOpenPosition) 100 else 90
            )
        }

        // 3) NARRATIVE + MOMENTUM
        if (isHotNarrative && isMomentumBullish && !isOpenPosition) {
            narrativeMomentumDetected++

            val correlationBonus = weights.narrative * (narrativeBoost / 15.0)

            candidates += candidate(
                CrossTalkSignal(
                    signalType = SignalType.NARRATIVE_MOMENTUM,
                    entryBoost = correlationBonus,
                    exitUrgency = 0.0,
                    confidenceBoost = correlationBonus * 0.3,
                    sizeMultiplier = 1.1,
                    reason = "Hot narrative + Strong momentum",
                    participatingAIs = listOf("Narrative", "Momentum"),
                    correlationStrength = 60.0,
                ),
                priority = 70
            )
        }

        // 4) GOLDEN HOUR
        if (isGoldenHour && (isMomentumBullish || isHotNarrative) && !isOpenPosition) {
            candidates += candidate(
                CrossTalkSignal(
                    signalType = SignalType.GOLDEN_HOUR_SETUP,
                    entryBoost = 8.0,
                    exitUrgency = 0.0,
                    confidenceBoost = 5.0,
                    sizeMultiplier = 1.05,
                    reason = "Golden hour + ${if (isMomentumBullish) "Momentum" else "Narrative"}",
                    participatingAIs = listOf("Time", if (isMomentumBullish) "Momentum" else "Narrative"),
                    correlationStrength = 50.0,
                ),
                priority = 55
            )
        }

        // 5) LIQUIDITY + WHALE ALERT
        if (isOpenPosition &&
            liquidity?.signal == LiquidityDepthAI.SignalType.LIQUIDITY_COLLAPSE &&
            isWhaleSelling
        ) {
            candidates += candidate(
                CrossTalkSignal(
                    signalType = SignalType.LIQUIDITY_WHALE_ALERT,
                    entryBoost = -30.0,
                    exitUrgency = 40.0,
                    confidenceBoost = -20.0,
                    sizeMultiplier = 0.3,
                    reason = "Liquidity collapse confirmed by whale selling",
                    participatingAIs = listOf("Liquidity", "WhaleTracker"),
                    correlationStrength = 90.0,
                ),
                priority = 110
            )
        }

        // 6) REGIME
        if (regime != null && regimeConfidence >= 50.0) {
            val isBullRegime = regime in listOf(
                MarketRegimeAI.Regime.STRONG_BULL,
                MarketRegimeAI.Regime.BULL
            )
            val isBearRegime = regime in listOf(
                MarketRegimeAI.Regime.STRONG_BEAR,
                MarketRegimeAI.Regime.BEAR
            )

            if (isBullRegime && !isOpenPosition) {
                val amplification = regimeAmplificationFactor * (regimeConfidence / 100.0)
                candidates += candidate(
                    CrossTalkSignal(
                        signalType = SignalType.REGIME_AMPLIFIED_BULL,
                        entryBoost = 5.0 * amplification,
                        exitUrgency = 0.0,
                        confidenceBoost = 3.0 * amplification,
                        sizeMultiplier = (1.0 + (0.1 * amplification)).coerceAtMost(1.1),
                        reason = "Bull regime (${regimeConfidence.toInt()}% confidence)",
                        participatingAIs = listOf("MarketRegime"),
                        correlationStrength = regimeConfidence,
                    ),
                    priority = 30
                )
            }

            if (isBearRegime) {
                val dampening = regimeAmplificationFactor * (regimeConfidence / 100.0)
                candidates += candidate(
                    CrossTalkSignal(
                        signalType = SignalType.REGIME_DAMPENED_BEAR,
                        entryBoost = -5.0 * dampening,
                        exitUrgency = if (isOpenPosition) 5.0 * dampening else 0.0,
                        confidenceBoost = -3.0 * dampening,
                        sizeMultiplier = (1.0 - (0.1 * dampening)).coerceAtLeast(0.9),
                        reason = "Bear regime (${regimeConfidence.toInt()}% confidence)",
                        participatingAIs = listOf("MarketRegime"),
                        correlationStrength = regimeConfidence,
                    ),
                    priority = 35
                )
            }
        }

        // 7) BEHAVIOR LEARNING
        if (!isOpenPosition) {
            try {
                val behaviorHealth = BehaviorLearning.getHealthStatus()
                val totalPatterns = behaviorHealth.goodCount + behaviorHealth.badCount
                val isBootstrap = totalPatterns < 50
                val minPatterns = if (isBootstrap) 30 else 20
                val minBadSamples = if (isBootstrap) 5 else 3

                if (totalPatterns >= minPatterns) {
                    val insights = BehaviorLearning.getInsights()
                    // V5.0.7329 — the book's single top pattern was applied to
                    // every candidate as a "match": the sniper's bonding-curve
                    // loss pattern shaved BLUECHIP ZEC and SHITCOIN SHIBA. A
                    // pattern now speaks only to candidates of its own lane.
                    val topGood = insights.topGoodPatterns.firstOrNull { patternAppliesToLane7329(it.signature, lane) }
                    val topBad = insights.topBadPatterns.firstOrNull { patternAppliesToLane7329(it.signature, lane) }

                    if (topGood != null && topGood.winRate >= 70.0 && topGood.confidence >= 0.7) {
                        val boost = (topGood.winRate - 50.0) * 0.4
                        candidates += candidate(
                            CrossTalkSignal(
                                signalType = SignalType.BEHAVIOR_PATTERN_MATCH,
                                entryBoost = boost,
                                exitUrgency = 0.0,
                                confidenceBoost = boost * 0.5,
                                sizeMultiplier = (1.0 + (topGood.winRate - 50.0) / 200.0).coerceAtMost(1.25),
                                reason = "Learned pattern: ${topGood.signature.take(30)} (${topGood.winRate.toInt()}% win)",
                                participatingAIs = listOf("BehaviorLearning"),
                                correlationStrength = topGood.confidence * 100.0,
                            ),
                            priority = 45
                        )
                    }

                    if (topBad != null &&
                        (100.0 - topBad.winRate) >= 70.0 &&
                        topBad.confidence >= 0.7 &&
                        topBad.occurrences >= minBadSamples
                    ) {
                        val lossRate = 100.0 - topBad.winRate
                        val penaltyMult = if (isBootstrap) 0.5 else 1.0
                        val penalty = (lossRate - 50.0) * 0.3 * penaltyMult

                        candidates += candidate(
                            CrossTalkSignal(
                                signalType = SignalType.BEHAVIOR_PATTERN_MATCH,
                                entryBoost = -penalty,
                                exitUrgency = penalty * 0.5,
                                confidenceBoost = -penalty * 0.5,
                                sizeMultiplier = (1.0 - (lossRate - 50.0) / 300.0).coerceAtLeast(0.75),
                                reason = "Bad pattern: ${topBad.signature.take(30)} (${lossRate.toInt()}% loss, n=${topBad.occurrences})",
                                participatingAIs = listOf("BehaviorLearning"),
                                correlationStrength = topBad.confidence * 100.0,
                            ),
                            priority = 50
                        )
                    }
                }
            } catch (e: Exception) {
                ErrorLogger.debug("CrossTalk", "BehaviorLearning check error: ${e.message}")
            }
        }

        // 8) VOLATILITY SQUEEZE
        if (!isOpenPosition) {
            try {
                val inSqueeze = com.lifecyclebot.v3.scoring.VolatilityRegimeAI.isInSqueeze(mint)
                if (inSqueeze && isMomentumBullish) {
                    candidates += candidate(
                        CrossTalkSignal(
                            signalType = SignalType.VOLATILITY_SQUEEZE_BREAKOUT,
                            entryBoost = 12.0,
                            exitUrgency = 0.0,
                            confidenceBoost = 10.0,
                            sizeMultiplier = 1.15,
                            reason = "Volatility squeeze + momentum building",
                            participatingAIs = listOf("VolatilityRegime", "Momentum"),
                            correlationStrength = 75.0,
                        ),
                        priority = 75
                    )
                }
            } catch (e: Exception) {
                ErrorLogger.debug("CrossTalk", "VolatilityRegime check error: ${e.message}")
            }
        }

        // 9) FLOW + SMART MONEY DIVERGENCE
        if (!isOpenPosition) {
            try {
                val flowState = com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI.getFlowState(mint)
                val smartMoneyDiv = com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI.getDivergence(mint)

                val flowBullish =
                    flowState == com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI.FlowState.STRONG_BUY_PRESSURE ||
                    flowState == com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI.FlowState.BUY_PRESSURE
                val divBullish =
                    smartMoneyDiv == com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI.DivergenceType.BULLISH ||
                    smartMoneyDiv == com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI.DivergenceType.STRONG_BULLISH

                if (flowBullish && divBullish) {
                    candidates += candidate(
                        CrossTalkSignal(
                            signalType = SignalType.SMART_MONEY_DIVERGENCE,
                            entryBoost = 10.0,
                            exitUrgency = 0.0,
                            confidenceBoost = 8.0,
                            sizeMultiplier = 1.1,
                            reason = "Order flow + smart money both bullish",
                            participatingAIs = listOf("OrderFlow", "SmartMoney"),
                            correlationStrength = 70.0,
                        ),
                        priority = 72
                    )
                }

                val flowBearish =
                    flowState == com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI.FlowState.STRONG_SELL_PRESSURE ||
                    flowState == com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI.FlowState.SELL_PRESSURE
                val divBearish =
                    smartMoneyDiv == com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI.DivergenceType.BEARISH ||
                    smartMoneyDiv == com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI.DivergenceType.STRONG_BEARISH

                if (flowBearish && divBearish) {
                    candidates += candidate(
                        CrossTalkSignal(
                            signalType = SignalType.FLOW_DIVERGENCE,
                            entryBoost = -15.0,
                            exitUrgency = 35.0,
                            confidenceBoost = -10.0,
                            sizeMultiplier = 0.6,
                            reason = "Order flow + smart money both bearish",
                            participatingAIs = listOf("OrderFlow", "SmartMoney"),
                            correlationStrength = 80.0,
                        ),
                        priority = 88
                    )
                }
            } catch (e: Exception) {
                ErrorLogger.debug("CrossTalk", "Flow/SmartMoney check error: ${e.message}")
            }
        }

        // 10) DRY LIQUIDITY WARNING
        try {
            val liqCycle = com.lifecyclebot.v3.scoring.LiquidityCycleAI.getCurrentState()
            if (liqCycle.riskLevel >= 4 ||
                liqCycle.phase == com.lifecyclebot.v3.scoring.LiquidityCycleAI.LiquidityPhase.DRY
            ) {
                candidates += candidate(
                    CrossTalkSignal(
                        signalType = SignalType.DRY_LIQUIDITY_WARNING,
                        entryBoost = -12.0,
                        exitUrgency = if (isOpenPosition) 25.0 else 0.0,
                        confidenceBoost = -8.0,
                        sizeMultiplier = 0.5,
                        reason = "Market-wide liquidity crisis (risk=${liqCycle.riskLevel})",
                        participatingAIs = listOf("LiquidityCycle"),
                        correlationStrength = liqCycle.healthScore,
                    ),
                    priority = if (isOpenPosition) 85 else 40
                )
            }
        } catch (e: Exception) {
            ErrorLogger.debug("CrossTalk", "LiquidityCycle check error: ${e.message}")
        }

        val rawBest = candidates
            .sortedWith(compareByDescending<SignalCandidate> { it.priority }.thenByDescending { it.score })
            .firstOrNull()
            ?.signal
            ?: CrossTalkSignal(
                signalType = SignalType.NO_CORRELATION,
                entryBoost = 0.0,
                exitUrgency = 0.0,
                confidenceBoost = 0.0,
                sizeMultiplier = 1.0,
                reason = "No cross-talk pattern detected",
                participatingAIs = emptyList(),
                correlationStrength = 0.0,
            )

        // V5.9.409 — scale signal by lane weights so memes keep their
        // whale/momentum/narrative emphasis without stocks/perps diluting
        // them (or being amplified by meme-tuned weights).
        val best = applyLaneWeights(rawBest, lane)

        when (best.signalType) {
            SignalType.SMART_MONEY_PUMP ->
                ErrorLogger.info("CrossTalk", "🔗 SMART MONEY PUMP: $symbol | +${best.entryBoost.toInt()} pts")
            SignalType.COORDINATED_DUMP ->
                ErrorLogger.warn("CrossTalk", "🔗 COORDINATED DUMP: $symbol | +${best.exitUrgency.toInt()} exit urgency")
            SignalType.NARRATIVE_MOMENTUM ->
                ErrorLogger.info("CrossTalk", "🔗 NARRATIVE+MOMENTUM: $symbol | +${best.entryBoost.toInt()} pts")
            SignalType.LIQUIDITY_WHALE_ALERT ->
                ErrorLogger.warn("CrossTalk", "🔗 LIQUIDITY-WHALE ALERT: $symbol | emergency")
            else -> {}
        }

        return cacheAndReturn(cacheKey, now, best)
    }

    private fun candidate(signal: CrossTalkSignal, priority: Int): SignalCandidate {
        val score =
            abs(signal.entryBoost) +
            signal.exitUrgency +
            abs(signal.confidenceBoost) +
            signal.correlationStrength +
            (abs(signal.sizeMultiplier - 1.0) * 25.0)

        return SignalCandidate(signal = signal, priority = priority, score = score)
    }

    /**
     * V5.9.409 — apply per-lane weight profile to the winning signal.
     * `lane == null` preserves pre-V5.9.409 behaviour (no scaling).
     * Each signal type has a natural "owner" weight (whale, momentum,
     * liquidity, narrative, regime) that the lane profile modulates.
     */
    private fun canonLane7329(s: String): String = s.uppercase()
        .replace("PRESALE_SNIPE", "PROJECT_SNIPER")
        .replace("BLUE_CHIP", "BLUECHIP")

    /** V5.0.7329 — does a learned behaviour pattern describe this candidate's lane? */
    internal fun patternAppliesToLane7329(signature: String, lane: String?): Boolean {
        if (lane.isNullOrBlank()) return true
        // Match the signature's lane field, never substrings buried in the setup or token name.
        // V5.0.8178 — 8174 read only the text before the first '|', but BehaviorLearning writes the lane (trader) as the
        // THIRD '|' field (assetClass|runtimeMode|trader|…) or inside '_'-joined keys (quality_mode_liquidity…), so no
        // learned pattern matched any lane. The lane must equal a whole field ('|' keys) or whole '_' run ('_' keys).
        val l = canonLane7329(lane.trim())
        if ('|' in signature) return signature.split('|').any { canonLane7329(it.trim()) == l }
        return "_${canonLane7329(signature.trim())}_".contains("_${l}_")
    }

    private fun applyLaneWeights(raw: CrossTalkSignal, lane: String?): CrossTalkSignal {
        if (lane.isNullOrBlank()) return raw
        val w = try { LaneTag.crossTalkWeights(lane) } catch (_: Throwable) { return raw }
        val mult = when (raw.signalType) {
            SignalType.SMART_MONEY_PUMP,
            SignalType.LIQUIDITY_WHALE_ALERT,
            SignalType.SMART_MONEY_DIVERGENCE        -> w.whale
            SignalType.COORDINATED_DUMP,
            SignalType.FLOW_DIVERGENCE,
            SignalType.VOLATILITY_SQUEEZE_BREAKOUT,
            SignalType.RUNNER_SETUP                  -> w.momentum
            SignalType.DRY_LIQUIDITY_WARNING         -> w.liquidity
            SignalType.NARRATIVE_MOMENTUM,
            SignalType.GOLDEN_HOUR_SETUP             -> w.narrative
            SignalType.REGIME_AMPLIFIED_BULL,
            SignalType.REGIME_DAMPENED_BEAR          -> w.regime
            SignalType.BEHAVIOR_PATTERN_MATCH,
            SignalType.META_COGNITION_BOOST,
            SignalType.META_COGNITION_WARNING,
            SignalType.MODE_SWITCH_RECOMMENDED,
            SignalType.NO_CORRELATION                -> 1.0
        }
        if (mult == 1.0) return raw
        return raw.copy(
            entryBoost       = raw.entryBoost * mult,
            exitUrgency      = raw.exitUrgency * mult,
            confidenceBoost  = raw.confidenceBoost * mult,
            // sizeMultiplier re-centred around 1.0 so a 1.3× lane weight
            // on a 0.5× size signal becomes 0.35× (more dampening), not
            // a 0.65× size which would paradoxically reduce urgency.
            sizeMultiplier   = 1.0 + (raw.sizeMultiplier - 1.0) * mult,
        )
    }

    private fun cacheAndReturn(cacheKey: String, timestamp: Long, signal: CrossTalkSignal): CrossTalkSignal {
        crossTalkCache[cacheKey] = CachedCrossTalk(signal, timestamp)
        return signal
    }

    private fun getRegimeMultiplier(
        regime: MarketRegimeAI.Regime?,
        confidence: Double,
        isBullish: Boolean
    ): Double {
        if (regime == null || confidence < 40.0) return 1.0

        val baseMultiplier = when (regime) {
            MarketRegimeAI.Regime.STRONG_BULL -> if (isBullish) 1.3 else 0.7
            MarketRegimeAI.Regime.BULL -> if (isBullish) 1.15 else 0.85
            MarketRegimeAI.Regime.NEUTRAL -> 1.0
            MarketRegimeAI.Regime.CRAB -> 0.9
            MarketRegimeAI.Regime.BEAR -> if (isBullish) 0.8 else 1.2
            MarketRegimeAI.Regime.STRONG_BEAR -> if (isBullish) 0.6 else 1.4
            MarketRegimeAI.Regime.HIGH_VOLATILITY -> 0.85
        }

        val confidenceScale = confidence / 100.0
        return 1.0 + ((baseMultiplier - 1.0) * confidenceScale)
    }

    fun getEntryBoost(mint: String, symbol: String): Double {
        return analyzeCrossTalk(mint, symbol, isOpenPosition = false).entryBoost
    }

    fun getExitUrgency(mint: String, symbol: String): Double {
        return analyzeCrossTalk(mint, symbol, isOpenPosition = true).exitUrgency
    }

    fun getConfidenceBoost(mint: String, symbol: String, isOpenPosition: Boolean): Double {
        val raw = analyzeCrossTalk(mint, symbol, isOpenPosition).confidenceBoost
        // V5.9.981 — z45 SeedingPhaseGuard.capConfBoostForPhase consumer (was DORMANT).
        // Operator screenshot showed +2500% conf boost during SEEDING. Cap here at
        // the single emission chokepoint:
        //   SEEDING  -> [-5, +5]
        //   LEARNING -> [-15, +15]
        //   else     -> pass-through
        return try {
            val rawStatus = com.lifecyclebot.engine.BehaviorLearning.getHealthStatus().status
            val phase = if (rawStatus == "BOOTSTRAP") "SEEDING" else rawStatus
            com.lifecyclebot.engine.SeedingPhaseGuard.capConfBoostForPhase(raw, phase)
        } catch (_: Throwable) { raw }
    }

    fun getSizeMultiplier(mint: String, symbol: String): Double {
        return analyzeCrossTalk(mint, symbol, isOpenPosition = false).sizeMultiplier
    }

    fun isCoordinatedDump(mint: String, symbol: String): Boolean {
        val signal = analyzeCrossTalk(mint, symbol, isOpenPosition = true)
        return signal.signalType == SignalType.COORDINATED_DUMP ||
            signal.signalType == SignalType.LIQUIDITY_WHALE_ALERT
    }

    fun evaluateModeSwitchCrossTalk(
        mint: String,
        symbol: String,
        currentMode: String,
        mcap: Double,
        liquidity: Double,
        ageMs: Long,
        currentPnlPct: Double,
        holdTimeMs: Long,
    ): ModeSwitchSignal {
        val participatingAIs = mutableListOf<String>()
        val reasons = mutableListOf<String>()
        var bestMode = currentMode
        var highestConfidence = 0.0

        val ageMinutes = ageMs / (60 * 1000)

        val whaleSignal = try { WhaleTrackerAI.getWhaleSignal(mint, symbol) } catch (_: Exception) { null }
        val momentum = try { MomentumPredictorAI.getPrediction(mint) } catch (_: Exception) { null }
        val liquiditySignal = try { LiquidityDepthAI.getSignal(mint, symbol, true) } catch (_: Exception) { null }
        val regime = try { MarketRegimeAI.getCurrentRegime() } catch (_: Exception) { null }

        val isWhaleAccumulating = whaleSignal?.recommendation in listOf("STRONG_BUY", "BUY", "LEAN_BUY")
        val isWhaleSelling = whaleSignal?.recommendation in listOf("STRONG_SELL", "SELL", "LEAN_SELL")
        val isMomentumBullish = momentum in listOf(
            MomentumPredictorAI.MomentumPrediction.STRONG_PUMP,
            MomentumPredictorAI.MomentumPrediction.PUMP_BUILDING
        )
        val isLiquidityGrowing = liquiditySignal?.signal in listOf(
            LiquidityDepthAI.SignalType.LIQUIDITY_SPIKE,
            LiquidityDepthAI.SignalType.LIQUIDITY_GROWING
        )
        val isLiquidityDraining = liquiditySignal?.signal in listOf(
            LiquidityDepthAI.SignalType.LIQUIDITY_COLLAPSE,
            LiquidityDepthAI.SignalType.LIQUIDITY_DRAINING
        )

        if (currentMode in listOf("SHITCOIN", "MICRO_CAP", "PUMP_SNIPER")) {
            if (mcap > 1_000_000 && liquidity > 100_000) {
                participatingAIs += listOf("MarketCap", "Liquidity")

                when {
                    isWhaleAccumulating && isMomentumBullish -> {
                        bestMode = "MOONSHOT"
                        highestConfidence = 85.0
                        reasons += "Graduated to $${(mcap / 1000).toInt()}k mcap with whale accumulation"
                    }
                    isLiquidityGrowing && isMomentumBullish -> {
                        bestMode = "MOMENTUM_SWING"
                        highestConfidence = 78.0
                        reasons += "Graduated with growing liquidity + momentum"
                    }
                    else -> {
                        bestMode = "LONG_HOLD"
                        highestConfidence = 72.0
                        reasons += "Graduated to established mcap ($${(mcap / 1000).toInt()}k)"
                    }
                }
            } else if (currentPnlPct > 100.0 && isMomentumBullish) {
                participatingAIs += "Momentum"
                bestMode = "MOONSHOT"
                highestConfidence = 80.0
                reasons += "100x potential - switch to trailing mode"
            }
        }

        if (currentMode !in listOf("BLUE_CHIP", "LONG_HOLD") && bestMode == currentMode) {
            if (mcap > 5_000_000 && liquidity > 500_000 && ageMinutes > 1440) {
                participatingAIs += listOf("MarketCap", "Liquidity", "Age")
                bestMode = "BLUE_CHIP"
                highestConfidence = 88.0
                reasons += "Token established: mcap=$${(mcap / 1_000_000).toInt()}M, liq=$${(liquidity / 1000).toInt()}k"
            }
        }

        if (currentMode != "MOONSHOT" && bestMode == currentMode) {
            val bigGains = currentPnlPct > 80.0
            val stillBullish = isMomentumBullish && isWhaleAccumulating
            val liquidityHealthy = liquidity > 30_000 && !isLiquidityDraining

            if (bigGains && stillBullish && liquidityHealthy) {
                participatingAIs += listOf("WhaleTracker", "Momentum", "Liquidity")
                bestMode = "MOONSHOT"
                highestConfidence = 82.0
                reasons += "Winner running: +${currentPnlPct.toInt()}% with whale support"
            }
        }

        if (currentPnlPct < -15.0 && currentPnlPct > -40.0 && bestMode == currentMode) {
            val recoverySignals = isMomentumBullish || isWhaleAccumulating
            if (recoverySignals && !isLiquidityDraining) {
                participatingAIs += if (isMomentumBullish) "Momentum" else "WhaleTracker"
                bestMode = "DIP_HUNTER"
                highestConfidence = 70.0
                reasons += "Recovery signals while underwater (${currentPnlPct.toInt()}%)"
            }
        }

        if (isLiquidityDraining && isWhaleSelling && bestMode == currentMode) {
            participatingAIs += listOf("Liquidity", "WhaleTracker")
            bestMode = "DEFENSIVE"
            highestConfidence = 90.0
            reasons += "Liquidity draining + whale selling - go defensive"
        }

        if (bestMode == currentMode) {
            val isBullRegime = regime in listOf(MarketRegimeAI.Regime.STRONG_BULL, MarketRegimeAI.Regime.BULL)
            val isBearRegime = regime in listOf(MarketRegimeAI.Regime.STRONG_BEAR, MarketRegimeAI.Regime.BEAR)

            if (isBullRegime && currentMode == "STANDARD" && isMomentumBullish) {
                participatingAIs += listOf("MarketRegime", "Momentum")
                bestMode = "MOMENTUM_SWING"
                highestConfidence = 72.0
                reasons += "Bull regime + momentum - switch to aggressive"
            }

            if (isBearRegime && currentMode != "DEFENSIVE" && isLiquidityDraining) {
                participatingAIs += listOf("MarketRegime", "Liquidity")
                bestMode = "DEFENSIVE"
                highestConfidence = 75.0
                reasons += "Bear regime + weak liquidity - go defensive"
            }
        }

        // ── V5.9.830 (A9) — holdTime confidence multiplier ──
        // holdTimeMs arrived as a function parameter but was completely
        // unread. Mode-switching decisions can't ignore hold age: a
        // +200% PnL at 5min has very different character vs +200% at 5h.
        // Apply a multiplier to the aggregated confidence so the same
        // raw signals get reweighted by trade stage.
        val holdMinutes = holdTimeMs / 60_000.0
        val holdMult = when {
            holdMinutes < 2.0  -> 0.70  // sub-2min — too early to mode-switch on noise
            holdMinutes < 10.0 -> 0.90  // first 10min — keep some skepticism
            holdMinutes < 60.0 -> 1.00  // first hour — full trust
            holdMinutes < 240.0 -> 1.05 // 1-4h — slight boost (stable runner deserves switch attention)
            else                -> 1.10 // 4h+ — meaningful longevity
        }
        val adjustedConfidence = (highestConfidence * holdMult).coerceIn(0.0, 100.0)

        val shouldSwitch = bestMode != currentMode && adjustedConfidence >= 65.0

        if (shouldSwitch) {
            modeSwitchesRecommended++
            ErrorLogger.info(
                "CrossTalk",
                "🔄 MODE SWITCH: $symbol | $currentMode → $bestMode | conf=${adjustedConfidence.toInt()}% (raw ${highestConfidence.toInt()}% × hold×${"%.2f".format(holdMult)}) | ${reasons.joinToString("; ")}"
            )
        }

        return ModeSwitchSignal(
            shouldSwitch = shouldSwitch,
            currentMode = currentMode,
            recommendedMode = bestMode,
            confidence = adjustedConfidence,
            reason = if (reasons.isNotEmpty()) reasons.joinToString("; ") else "No switch needed",
            participatingAIs = participatingAIs.distinct(),
        )
    }



    // Freeze only a signal that actually shaped the final gate. A lane probe cannot create a trade outcome.
    internal fun stampEntrySignal(mint: String, lane: String, mode: String, version: Long, source: String,
                                  signal: CrossTalkSignal?, tags: List<String>): EntrySignalCredit.Stamp? {
        if (mode != "LIVE" || signal == null || signal.signalType == SignalType.NO_CORRELATION ||
            version <= 0L || signal.sizeMultiplier == 1.0 ||
            ("size_boosted_crosstalk" !in tags && "size_reduced_crosstalk" !in tags)) return null
        return EntrySignalCredit.Stamp(mint, canonLane7329(lane), mode, version, signal.signalType.name,
            source.take(48), BuildConfig.VERSION_NAME, System.currentTimeMillis())
    }

    internal fun bindLanded(positionId: String, mint: String, ticket: ExecutableOpenGate.ExecutionIntent) {
        if (ticket.mint != mint || !ticket.fdgAllowed || ticket.mode != "LIVE") return
        // Independent receipt at the existing current-lot callback. No signal or learning credit required.
        try {
            val p = ticket.admissionProof
            if (p != null && p.mint == mint && p.mode == ticket.mode && p.lane == ticket.canonicalLane &&
                p.candidateVersion == ticket.candidateVersion && p.atMs <= ticket.createdAt) {
                SpentMove9526.record9529(SpentMove9526.Landed9529(positionId, mint, p.lane, p.candidateVersion,
                    ticket.attemptId.substringBefore(':').toLongOrNull() ?: -1L, p.atMs, p.chosenSetup,
                    p.expectedGrossPct, p.costPct, p.basis, p.spentInput9529))
            }
        } catch (_: Exception) { /* a diagnostic can never interrupt learning */ }
        if (lotCredits.bind(positionId, mint, ticket.canonicalLane, ticket.mode, ticket.candidateVersion,
                ticket.attemptId, ticket.createdAt, ticket.crossTalkEntry)) {
            PipelineHealthCollector.labelInc("CROSSTALK_ENTRY_STAMP_4380")
        }
    }

    internal fun recordStampedEntryOutcome(env: CanonicalFinalizedTradeBus6464.Envelope) {
        val stamp = lotCredits.take(env.positionId, env.mint, env.lane, env.mode, env.terminal, env.atMs) ?: return
        if (!env.learningEligible || !RunnerFunnel8297.automatic9499(env) || env.tradeId.isBlank() ||
            env.economicEventId.isBlank() || stamp.build != BuildConfig.VERSION_NAME) {
            rejected.incrementAndGet()
            return
        }
        // All legs must agree, including principal and fees. cash9493 excludes any manual partial.
        val cash = ExitEvidence9483.cash9493(env.positionId, env.mint,
            EconomicEventSchema6464.creditLegs(env.positionId), requireConfirmedLegs = true)
        if (cash == null || cash.soldAt > env.atMs || kotlin.math.abs(cash.net - env.realizedPnlSol) > 1e-9 ||
            !ExitEvidence9483.matchesReturn9493(cash.principal, cash.net, env.realizedReturnPct) ||
            !LearnerAttribution8418.admit8418("CrossTalk.entry", env.tradeId, env.mode)) {
            rejected.incrementAndGet()
            return
        }
        profiles.compute(stamp.lane) { _, old -> (old ?: neutral).observe(stamp.signal, env.realizedReturnPct) }
        learned.incrementAndGet()
        PipelineHealthCollector.labelInc("CROSSTALK_ENTRY_OUTCOME_4380")
    }

    fun shouldCheckModeSwitch(
        mint: String,
        mcapChange: Double,
        liquidityChange: Double,
        pnlPct: Double,
    ): Boolean {
        return when {
            abs(mcapChange) > 100.0 -> true
            abs(liquidityChange) > 50.0 -> true
            pnlPct > 80.0 || pnlPct < -20.0 -> true
            else -> false
        }
    }

    // A promotion is an observation. It has no realised cash receipt.
    fun notePromotion() {
        try { com.lifecyclebot.v4.meta.CrossTalkFusionEngine.fuse() } catch (_: Exception) {}
    }

    fun saveToJson(): JSONObject {
        return JSONObject().apply {
            val byLane = JSONObject()
            for ((lane, w) in profiles) {
                byLane.put(lane, JSONObject().put("pump", w.pump).put("dump", w.dump).put("narrative", w.narrative))
            }
            put("settledLiveLanes", byLane)
            put("regimeAmplificationFactor", regimeAmplificationFactor)
            put("metaCognitionWeight", metaCognitionWeight)
            put("smartMoneyPumpsDetected", smartMoneyPumpsDetected)
            put("coordinatedDumpsDetected", coordinatedDumpsDetected)
            put("narrativeMomentumDetected", narrativeMomentumDetected)
            put("modeSwitchesRecommended", modeSwitchesRecommended)
            put("metaCognitionBoostsDetected", metaCognitionBoostsDetected)
            put("totalCrossTalkAnalyses", totalCrossTalkAnalyses)
        }
    }

    fun loadFromJson(json: JSONObject) {
        try {
            // Legacy pooled weights have no verifiable lane or runtime identity.
            val byLane = json.optJSONObject("settledLiveLanes")
            if (byLane != null) for (lane in byLane.keys()) {
                if (lane.isBlank() || lane.length > 64 || profiles.size >= 128) continue
                val w = byLane.optJSONObject(lane) ?: continue
                val parsed = SignalProfile(w.optDouble("pump"), w.optDouble("dump"), w.optDouble("narrative"))
                if (parsed.valid()) profiles.putIfAbsent(lane, parsed)
            }
            regimeAmplificationFactor = json.optDouble("regimeAmplificationFactor", 0.3)
            metaCognitionWeight = json.optDouble("metaCognitionWeight", 1.2)
            smartMoneyPumpsDetected = json.optInt("smartMoneyPumpsDetected", 0)
            coordinatedDumpsDetected = json.optInt("coordinatedDumpsDetected", 0)
            narrativeMomentumDetected = json.optInt("narrativeMomentumDetected", 0)
            modeSwitchesRecommended = json.optInt("modeSwitchesRecommended", 0)
            metaCognitionBoostsDetected = json.optInt("metaCognitionBoostsDetected", 0)
            totalCrossTalkAnalyses = json.optInt("totalCrossTalkAnalyses", 0)
        } catch (e: Exception) {
            ErrorLogger.warn("CrossTalk", "Failed to load: ${e.message}")
        }
    }

    fun getStats(): String {
        return "CrossTalk: $totalCrossTalkAnalyses analyses | " +
            "pumps=$smartMoneyPumpsDetected dumps=$coordinatedDumpsDetected narrative=$narrativeMomentumDetected " +
            "switches=$modeSwitchesRecommended meta=$metaCognitionBoostsDetected | " +
            creditReport()
    }

    fun cleanup() {
        val now = System.currentTimeMillis()
        crossTalkCache.entries.removeIf { (_, cached) ->
            (now - cached.timestamp) > CACHE_TTL_MS * 2
        }

    }
}