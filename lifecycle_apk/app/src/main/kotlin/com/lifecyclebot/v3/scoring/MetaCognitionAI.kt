package com.lifecyclebot.v3.scoring

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * MetaCognitionAI - Layer 20: Self-Aware Executive / Model Governance Layer
 * ----------------------------------------------------------------------------
 *
 * PURPOSE
 * - Track which AI layers are actually helping
 * - Down-weight layers that are noisy, overconfident, or regime-fragile
 * - Detect high-quality consensus vs dangerous disagreement
 * - Learn reusable consensus signatures from real trade outcomes
 * - Produce meta-confidence: confidence in the system's confidence
 * - Provide veto / score-adjustment hooks for execution gating
 *
 * DESIGN NOTES
 * - Conservative until enough samples exist
 * - Sample-size aware trust weighting
 * - Proper confidence calibration penalties
 * - Thread-safe collections
 * - JSON save/load included for persistence
 */
object MetaCognitionAI {

    private const val TAG = "MetaCognitionAI"

    // -------------------------------------------------------------------------
    // LAYER REGISTRY
    // -------------------------------------------------------------------------

    // V5.9.224 — Expanded to all 41 scoring layers.
    // The 16 V5.9.123 layers + trader-class layers were missing, meaning
    // MetaCognitionAI never tracked their accuracy or adjusted their trust.
    enum class AILayer(val displayName: String, val category: String) {
        // ── V3 Core ──────────────────────────────────────────────────────────
        VOLATILITY_REGIME("VolatilityRegimeAI", "market"),
        ORDER_FLOW_IMBALANCE("OrderFlowImbalanceAI", "flow"),
        SMART_MONEY_DIVERGENCE("SmartMoneyDivergenceAI", "whale"),
        HOLD_TIME_OPTIMIZER("HoldTimeOptimizerAI", "timing"),
        LIQUIDITY_CYCLE("LiquidityCycleAI", "liquidity"),
        MARKET_REGIME("MarketRegimeAI", "market"),
        WHALE_TRACKER("WhaleTrackerAI", "whale"),
        MOMENTUM_PREDICTOR("MomentumPredictorAI", "momentum"),
        NARRATIVE_DETECTOR("NarrativeDetectorAI", "narrative"),
        TIME_OPTIMIZATION("TimeOptimizationAI", "timing"),
        LIQUIDITY_DEPTH("LiquidityDepthAI", "liquidity"),
        ENTRY_INTELLIGENCE("EntryIntelligence", "learning"),
        EXIT_INTELLIGENCE("ExitIntelligence", "learning"),
        EDGE_LEARNING("EdgeLearning", "learning"),
        TOKEN_WIN_MEMORY("TokenWinMemory", "memory"),
        COLLECTIVE_INTELLIGENCE("CollectiveIntelligenceAI", "collective"),
        GEMINI_COPILOT("GeminiCopilot", "llm"),
        GROQ_NARRATIVE("GroqNarrativeAI", "llm"),
        ORTHOGONAL_SIGNALS("OrthogonalSignals", "coordination"),
        AI_CROSSTALK("AICrossTalk", "coordination"),
        // ── V5.9.123 — 16 new layers (previously invisible to MetaCognition) ──
        CORRELATION_HEDGE("CorrelationHedgeAI", "risk"),
        LIQUIDITY_EXIT_PATH("LiquidityExitPathAI", "liquidity"),
        MEV_DETECTION("MEVDetectionAI", "risk"),
        STABLECOIN_FLOW("StablecoinFlowAI", "flow"),
        OPERATOR_FINGERPRINT("OperatorFingerprintAI", "risk"),
        SESSION_EDGE("SessionEdgeAI", "timing"),
        EXECUTION_COST_PREDICTOR("ExecutionCostPredictorAI", "execution"),
        DRAWDOWN_CIRCUIT("DrawdownCircuitAI", "risk"),
        CAPITAL_EFFICIENCY("CapitalEfficiencyAI", "risk"),
        TOKEN_DNA_CLUSTERING("TokenDNAClusteringAI", "pattern"),
        PEER_ALPHA_VERIFICATION("PeerAlphaVerificationAI", "collective"),
        NEWS_SHOCK("NewsShockAI", "narrative"),
        FUNDING_RATE_AWARENESS("FundingRateAwarenessAI", "market"),
        ORDERBOOK_IMBALANCE_PULSE("OrderbookImbalancePulseAI", "flow"),
        AI_TRUST_NETWORK("AITrustNetworkAI", "meta"),
        REFLEX_AI("ReflexAI", "execution"),
        // ── Trader-class ──────────────────────────────────────────────────────
        SHITCOIN_TRADER("ShitCoinTraderAI", "trader"),
        SHITCOIN_EXPRESS("ShitCoinExpress", "trader"),  // V5.9.230
        QUALITY_TRADER("QualityTraderAI", "trader"),
        MOONSHOT_TRADER("MoonshotTraderAI", "trader"),
        BLUECHIP_TRADER("BlueChipTraderAI", "trader"),
        DIP_HUNTER("DipHunterAI", "trader"),
        // ── Behaviour / Meta / Insider ────────────────────────────────────────
        BEHAVIOR_AI("BehaviorAI", "behavior"),
        INSIDER_TRACKER("InsiderTrackerAI", "insider"),
        FEAR_GREED("FearGreedAI", "market"),
        SOCIAL_VELOCITY("SocialVelocityAI", "narrative"),
    }

    enum class SignalType {
        BULLISH,
        BEARISH,
        NEUTRAL
    }

    data class Prediction(
        val layer: AILayer,
        val signal: SignalType,
        val confidence: Double,      // 0..100 confidence in signal, NOT probability of an upward outcome
        val rawScore: Double,
        val timestamp: Long = System.currentTimeMillis(),
    ) {
        val confidence01: Double
            get() = (confidence / 100.0).coerceIn(0.0, 1.0)
    }

    data class TradeOutcome(
        val mint: String,
        val symbol: String,
        val pnlPct: Double,
        val isWin: Boolean,
        val holdTimeMs: Long,
        val exitReason: String,
        val predictions: List<Prediction>,
        val timestamp: Long = System.currentTimeMillis(),
    )

    /**
     * Per-layer rolling performance.
     *
     * calibrationError:
     *   Lower is better. Rough Brier-like calibration penalty.
     *
     * directionalEdge:
     *   Net usefulness of bullish vs bearish calls via realized pnl.
     *
     * recentAccuracyEwma:
     *   Faster-reacting rolling accuracy.
     */
    data class LayerPerformance(
        val layer: AILayer,
        val totalPredictions: Int = 0,
        val bullishCalls: Int = 0,
        val bearishCalls: Int = 0,
        val neutralCalls: Int = 0,
        val correctPredictions: Int = 0,
        val incorrectPredictions: Int = 0,
        val avgConfidenceOnWins: Double = 50.0,
        val avgConfidenceOnLosses: Double = 50.0,
        val recentAccuracyEwma: Double = 50.0,
        val calibrationError: Double = 0.25,   // lower = better
        val overconfidenceScore: Double = 0.0, // >0 worse, <0 disciplined
        val directionalEdge: Double = 0.0,
        val profitContribution: Double = 0.0,
        val edgeCases: Int = 0,
        val lastUpdated: Long = 0L,
    ) {
        val accuracy: Double
            get() = if (totalPredictions > 0) {
                correctPredictions.toDouble() / totalPredictions * 100.0
            } else {
                50.0
            }

        val sampleConfidence: Double
            get() = when {
                totalPredictions >= 100 -> 1.00
                totalPredictions >= 60 -> 0.90
                totalPredictions >= 30 -> 0.75
                totalPredictions >= 15 -> 0.55
                totalPredictions >= 8 -> 0.35
                else -> 0.15
            }

        /**
         * Final trust multiplier:
         * - sample-size aware
         * - rewards real accuracy
         * - penalizes calibration failure / overconfidence
         * - clipped for safety
         */
        val trustMultiplier: Double
            get() {
                val accComponent = when {
                    accuracy >= 72.0 -> 1.22
                    accuracy >= 65.0 -> 1.14
                    accuracy >= 58.0 -> 1.07
                    accuracy >= 50.0 -> 1.00
                    accuracy >= 44.0 -> 0.92
                    else -> 0.82
                }

                val ewmaComponent = when {
                    recentAccuracyEwma >= 70.0 -> 1.07
                    recentAccuracyEwma >= 60.0 -> 1.03
                    recentAccuracyEwma <= 32.0 -> 0.88
                    recentAccuracyEwma <= 40.0 -> 0.93
                    else -> 1.0
                }

                val calibrationComponent = when {
                    calibrationError <= 0.10 -> 1.06
                    calibrationError <= 0.16 -> 1.03
                    calibrationError >= 0.32 -> 0.92
                    calibrationError >= 0.25 -> 0.96
                    else -> 1.0
                }

                val overconfidenceComponent = when {
                    overconfidenceScore >= 0.35 -> 0.88
                    overconfidenceScore >= 0.20 -> 0.94
                    overconfidenceScore <= -0.10 -> 1.03
                    else -> 1.0
                }

                val raw = accComponent *
                    ewmaComponent *
                    calibrationComponent *
                    overconfidenceComponent

                val blended = 1.0 + ((raw - 1.0) * sampleConfidence)
                return blended.coerceIn(0.65, 1.35)
            }
    }

    data class ConsensusPattern(
        val signature: String,
        val bullishLayers: Set<AILayer>,
        val bearishLayers: Set<AILayer>,
        val neutralLayers: Set<AILayer>,
        val occurrences: Int = 0,
        val wins: Int = 0,
        val losses: Int = 0,
        val avgPnl: Double = 0.0,
        val lastSeen: Long = System.currentTimeMillis(),
        // Legacy financial wins/losses cannot distinguish a flat close from a correct bearish call.
        // These prospective counts preserve that distinction without relabelling old history.
        val directionUp8527: Int = 0,
        val directionDown8527: Int = 0,
        val directionNeutral8527: Int = 0,
    ) {
        val winRate: Double
            get() = if (occurrences > 0) wins.toDouble() / occurrences * 100.0 else 0.0

        fun matches(predictions: List<Prediction>): Boolean {
            return buildSignature(predictions) == signature
        }

        companion object {
            fun buildSignature(predictions: List<Prediction>): String {
                val b = predictions.filter { it.signal == SignalType.BULLISH }
                    .map { it.layer.name }
                    .sorted()
                    .joinToString(",")

                val s = predictions.filter { it.signal == SignalType.BEARISH }
                    .map { it.layer.name }
                    .sorted()
                    .joinToString(",")

                val n = predictions.filter { it.signal == SignalType.NEUTRAL }
                    .map { it.layer.name }
                    .sorted()
                    .joinToString(",")

                return "B[$b]|S[$s]|N[$n]"
            }
        }
    }

    data class MetaConfidenceResult(
        val confidence: Double,
        val dominantSignal: String,
        val factors: List<String>,
        val agreementRatio: Double,
        val weightedBias: Double,  // -100..100
    ) {
        val shouldProceed: Boolean get() = confidence >= 45.0
        val isHighConfidence: Boolean get() = confidence >= 70.0
        val isLowConfidence: Boolean get() = confidence < 35.0

        fun summary(): String {
            return "Meta=${confidence.toInt()}% sig=$dominantSignal agr=${(agreementRatio * 100).toInt()}% bias=${weightedBias.toInt()} [${factors.joinToString(", ")}]"
        }
    }

    data class LayerDashboardItem(
        val name: String,
        val category: String,
        val accuracy: Double,
        val predictions: Int,
        val trustMultiplier: Double,
        val recentAccuracy: Double,
        val calibrationError: Double,
        val profitContribution: Double,
        val isOverconfident: Boolean,
    )

    // -------------------------------------------------------------------------
    // STATE
    // -------------------------------------------------------------------------

    private const val MAX_OUTCOMES = 300
    private const val MAX_PATTERNS = 100
    private const val MIN_TRADES_FOR_META = 20
    private const val MIN_TRADES_FOR_VETO = 30
    private const val MIN_PATTERN_OCCURRENCES = 3

    private val layerPerformance = ConcurrentHashMap<AILayer, LayerPerformance>()
    internal data class PendingForecast8527(
        val predictions: List<Prediction>,
        val metaAtEntry: MetaConfidenceResult,
    )
    private val pendingPredictions = ConcurrentHashMap<String, PendingForecast8527>()
    // V5.9.717 — dedup set: mints already counted by recordTradeOutcome() so
    // onCanonicalSettlement() can skip the duplicate totalTradesAnalyzed increment.
    private val recentlyCountedMints = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    )

    private val recentOutcomes = CopyOnWriteArrayList<TradeOutcome>()
    private val winningPatterns = ConcurrentHashMap<String, ConsensusPattern>()
    private val losingPatterns = ConcurrentHashMap<String, ConsensusPattern>()

    @Volatile
    private var totalTradesAnalyzed: Int = 0

    @Volatile
    private var metaAccuracy: Double = 50.0

    @Volatile
    private var metaCalibrationError: Double = 0.25

    @Volatile
    private var lastMetaUpdate: Long = 0L

    // -------------------------------------------------------------------------
    // RECORD ENTRY
    // -------------------------------------------------------------------------

    /** Confidence always means confidence in the stated direction, never P(up). */
    internal fun predictionFromScore8527(layer: AILayer, rawScore: Double): Prediction? {
        if (!rawScore.isFinite()) return null
        val signal = when {
            rawScore > 5.0 -> SignalType.BULLISH
            rawScore < -5.0 -> SignalType.BEARISH
            else -> SignalType.NEUTRAL
        }
        val confidence = if (signal == SignalType.NEUTRAL) 50.0
            else (50.0 + abs(rawScore) * 2.0).coerceIn(0.0, 100.0)
        return Prediction(layer, signal, confidence, rawScore)
    }

    /** One layer, one vote; recording and all three score paths consume this same roster. */
    internal fun predictionsFromComponents8527(components: List<ScoreComponent>): List<Prediction> =
        components.mapNotNull { comp ->
            val layer = mapComponentToLayer(comp.name) ?: return@mapNotNull null
            predictionFromScore8527(layer, comp.value.toDouble())
        }.associateBy { it.layer }.values.toList()

    fun recordEntryPredictions(
        mint: String,
        symbol: String,
        predictions: Map<AILayer, Pair<SignalType, Double>>,
    ) {
        val normalized = predictions.mapNotNull { (layer, pair) ->
            if (!pair.second.isFinite()) return@mapNotNull null
            Prediction(layer, pair.first, pair.second.coerceIn(0.0, 100.0), pair.second)
        }
        recordForecast8527(mint, symbol, normalized)
    }

    // ── V5.0.8535 §C03 — a forecast belongs to a decision, not to a mint ──
    // The pre-entry staging slot is keyed by (account mode, mint): a paper scan never replaces the live forecast and the
    // reverse. At settlement the forecast is rebuilt from the components the entry SEALED by position
    // (EntryStrategySnapshot6450.educationScores8491 — the same record EducationSubLayerAI.restoreSealedScores8491 reads),
    // so a rescore before the fill, a second position on the same mint, a partial or a restart cannot consume or overwrite
    // another position's votes. Each position (or trade id) is learnt from exactly once. superseded: pendingPredictions[mint]
    // / recentlyCountedMints[mint].
    private val countedSettlements8535 = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** Pure: the staging key of a pre-entry forecast. */
    fun stagingKey8535(mode: String, mint: String): String = "${mode.trim().lowercase().ifBlank { "live" }}|${mint.trim()}"

    /** Pure: the identity a settlement is learnt under — the position id when known, else the trade id, else mint + close time. */
    fun settlementKey8535(positionId: String, tradeId: String, mint: String, closeMs: Long): String = when {
        positionId.isNotBlank() -> "P|${positionId.trim()}"
        tradeId.isNotBlank() -> "T|${tradeId.trim()}"
        else -> "M|${mint.trim()}|$closeMs"
    }

    private fun currentMode8535(): String = try { com.lifecyclebot.engine.LearningEnvironment7835.mode() } catch (_: Throwable) { "live" }

    /** The forecast the entry sealed for [positionId] (components -> predictions), or null when none was sealed. */
    internal fun sealedForecast8535(positionId: String, mint: String, mode: String): PendingForecast8527? {
        if (positionId.isBlank()) return null
        val entry = try { com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.snapshot(positionId) } catch (_: Throwable) { null } ?: return null
        if (entry.mint != mint || (mode.isNotBlank() && !entry.mode8090.equals(mode, true))) return null
        val scores = try { EducationSubLayerAI.decodeEntryScores8491(entry.educationScores8491) } catch (_: Throwable) { emptyMap() }
        if (scores.isEmpty()) return null
        val normalized = predictionsFromComponents8527(scores.map { (name, v) -> ScoreComponent(name, v, "sealed8535") })
        if (normalized.isEmpty()) return null
        return PendingForecast8527(normalized, calculateMetaConfidence(normalized))
    }

    private fun recordForecast8527(mint: String, symbol: String, normalized: List<Prediction>, mode: String = currentMode8535()) {
        if (mint.isBlank() || normalized.isEmpty()) return
        val key = stagingKey8535(mode, mint)
        val alreadyOpen = try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasOpenMint(mint)
        } catch (_: Throwable) { false }
        // Keep the existing immutable-entry boundary; roster and forecast are one atomic map value.
        if (alreadyOpen && pendingPredictions.containsKey(key)) return
        recentlyCountedMints.remove(mint)
        val captured = PendingForecast8527(normalized.toList(), calculateMetaConfidence(normalized))
        pendingPredictions.compute(key) { _, existing ->
            if (alreadyOpen && existing != null) existing else captured
        }
        Log.d(TAG, "Recorded " + normalized.size + " meta predictions for " + symbol)
    }

    fun recordFromScoreCard(mint: String, symbol: String, components: List<ScoreComponent>, mode8535: String = currentMode8535()) {
        recordForecast8527(mint, symbol, predictionsFromComponents8527(components), mode8535)
        // V5.0.9121 — every unified component is kept for the decision record, so each one is graded at every horizon
        try { com.lifecyclebot.engine.truth.ScoreLedger9121.note9121(mint, components.associate { it.name to it.value.toDouble() }) } catch (_: Throwable) {}
    }

    internal fun mapComponentToLayer(name: String): AILayer? {
        return when (name.lowercase()) {
            "volatility", "volatility_regime" -> AILayer.VOLATILITY_REGIME
            "volume", "orderflow", "order_flow", "flow_imbalance" -> AILayer.ORDER_FLOW_IMBALANCE
            "smartmoney", "smart_money" -> AILayer.SMART_MONEY_DIVERGENCE
            "holdtime", "hold_time" -> AILayer.HOLD_TIME_OPTIMIZER
            "liquiditycycle", "liquidity_cycle", "liq_cycle" -> AILayer.LIQUIDITY_CYCLE
            "regime", "market_regime" -> AILayer.MARKET_REGIME
            "whale", "whale_tracker" -> AILayer.WHALE_TRACKER
            "momentum" -> AILayer.MOMENTUM_PREDICTOR
            "narrative" -> AILayer.NARRATIVE_DETECTOR
            "time", "time_opt" -> AILayer.TIME_OPTIMIZATION
            "liquidity", "liq_depth" -> AILayer.LIQUIDITY_DEPTH
            "entry" -> AILayer.ENTRY_INTELLIGENCE
            "exit" -> AILayer.EXIT_INTELLIGENCE
            "edge" -> AILayer.EDGE_LEARNING
            "memory", "win_memory" -> AILayer.TOKEN_WIN_MEMORY
            "collective", "collective_ai" -> AILayer.COLLECTIVE_INTELLIGENCE
            "gemini" -> AILayer.GEMINI_COPILOT
            "groq", "groq_narrative" -> AILayer.GROQ_NARRATIVE
            "orthogonal" -> AILayer.ORTHOGONAL_SIGNALS
            "crosstalk", "cross_talk", "v4_crosstalk" -> AILayer.AI_CROSSTALK
            "correlationhedgeai", "correlation_hedge" -> AILayer.CORRELATION_HEDGE
            "liquidityexitpathai", "liquidity_exit_path" -> AILayer.LIQUIDITY_EXIT_PATH
            "mevdetectionai", "mev_detection" -> AILayer.MEV_DETECTION
            "stablecoinflowai", "stablecoin_flow" -> AILayer.STABLECOIN_FLOW
            "operatorfingerprintai", "operator_fingerprint" -> AILayer.OPERATOR_FINGERPRINT
            "sessionedgeai", "session_edge" -> AILayer.SESSION_EDGE
            "executioncostpredictorai", "execution_cost" -> AILayer.EXECUTION_COST_PREDICTOR
            "drawdowncircuitai", "drawdown_circuit" -> AILayer.DRAWDOWN_CIRCUIT
            "capitalefficiencyai", "capital_efficiency" -> AILayer.CAPITAL_EFFICIENCY
            "tokendnaclusteringai", "token_dna" -> AILayer.TOKEN_DNA_CLUSTERING
            "peeralphaverficationai", "peeralphaverificationai", "peer_alpha" -> AILayer.PEER_ALPHA_VERIFICATION
            "newsshockai", "news_shock" -> AILayer.NEWS_SHOCK
            "fundingrateawarenessai", "funding_rate" -> AILayer.FUNDING_RATE_AWARENESS
            "orderbookimbalancepulseai", "orderbook_pulse" -> AILayer.ORDERBOOK_IMBALANCE_PULSE
            "aitrustnetworkai", "ai_trust_network" -> AILayer.AI_TRUST_NETWORK
            "reflexai", "reflex" -> AILayer.REFLEX_AI
            "shitcointraderai", "shitcoin" -> AILayer.SHITCOIN_TRADER
            "shitcoinexpress", "express" -> AILayer.SHITCOIN_EXPRESS
            "qualitytraderai", "quality" -> AILayer.QUALITY_TRADER
            "moonshottraderai", "moonshot" -> AILayer.MOONSHOT_TRADER
            "bluechiptraderai", "bluechip", "blue_chip" -> AILayer.BLUECHIP_TRADER
            "diphunter", "diphunterai", "dip_hunter" -> AILayer.DIP_HUNTER
            "behaviorai", "behavior" -> AILayer.BEHAVIOR_AI
            "insidertrackerai", "insider_tracker" -> AILayer.INSIDER_TRACKER
            "feargreed", "feargreedai", "fear_greed" -> AILayer.FEAR_GREED
            "social", "socialvelocityai", "social_velocity" -> AILayer.SOCIAL_VELOCITY
            else -> null
        }
    }

    // -------------------------------------------------------------------------
    // RECORD OUTCOME
    // -------------------------------------------------------------------------

    fun recordTradeOutcome(
        mint: String,
        symbol: String,
        pnlPct: Double,
        holdTimeMs: Long,
        exitReason: String,
        positionId8535: String = "",
        mode8535: String = "",
        tradeId8535: String = "",
    ) {
        if (!pnlPct.isFinite()) return
        // V5.0.8535 §C03 — one learning update per position / trade id.
        val settleKey = settlementKey8535(positionId8535, tradeId8535, mint, System.currentTimeMillis())
        if (!settleKey.startsWith("M|") && !countedSettlements8535.add(settleKey)) return
        if (countedSettlements8535.size > 4_000) countedSettlements8535.clear()
        val mode = mode8535.ifBlank { currentMode8535() }
        // The entry's sealed votes first; the (mode, mint) staging slot only for an entry that sealed none (older rows).
        val captured = sealedForecast8535(positionId8535, mint, mode)
            ?: pendingPredictions.remove(stagingKey8535(mode, mint))
            ?: return
        if (positionId8535.isBlank()) pendingPredictions.remove(stagingKey8535(mode, mint))
        val preds = captured.predictions
        // V5.9.717 — mark mint so onCanonicalSettlement() skips the duplicate increment
        recentlyCountedMints.add(mint)
        if (recentlyCountedMints.size > 2000) recentlyCountedMints.clear()

        val outcome = TradeOutcome(
            mint = mint,
            symbol = symbol,
            pnlPct = pnlPct,
            isWin = pnlPct >= 1.0,  // V5.9.208: unified 1% threshold (was > 0.0 — counted any profit as win regardless of fees)
            holdTimeMs = holdTimeMs,
            exitReason = exitReason,
            predictions = preds,
        )

        recentOutcomes.add(outcome)
        while (recentOutcomes.size > MAX_OUTCOMES) {
            recentOutcomes.removeAt(0)
        }

        for (pred in preds) {
            updateLayerPerformance(pred, outcome)
        }

        updateConsensusPatterns(outcome)
        updateMetaCalibration(outcome, captured.metaAtEntry)

        totalTradesAnalyzed++
        lastMetaUpdate = System.currentTimeMillis()

        Log.i(
            TAG,
            "Meta learned $symbol ${if (outcome.isWin) "WIN" else "LOSS"} ${pnlPct.toInt()}% from ${preds.size} layers"
        )
    }

    private fun updateLayerPerformance(pred: Prediction, outcome: TradeOutcome) {
        val current = layerPerformance[pred.layer] ?: LayerPerformance(layer = pred.layer)

        // V5.9.212: Unified 1% isWin threshold — prevents fee-drag counting as win
        val wasCorrect = when (pred.signal) {
            SignalType.BULLISH -> outcome.pnlPct >= 1.0
            SignalType.BEARISH -> outcome.pnlPct <= -1.0
            SignalType.NEUTRAL -> outcome.pnlPct > -1.0 && outcome.pnlPct < 1.0
        }

        val realizedProbability = when {
            outcome.pnlPct >= 1.0  -> 1.0
            outcome.pnlPct <= -1.0 -> 0.0
            else -> 0.5
        }

        val predictedProbability = when (pred.signal) {
            SignalType.BULLISH -> pred.confidence01
            SignalType.BEARISH -> 1.0 - pred.confidence01
            SignalType.NEUTRAL -> 0.5
        }

        val brier = (predictedProbability - realizedProbability) *
            (predictedProbability - realizedProbability)

        val overconfidenceDelta = when {
            !wasCorrect && pred.confidence >= 75.0 -> ((pred.confidence - 50.0) / 50.0)
            wasCorrect && pred.confidence >= 75.0 -> -((pred.confidence - 50.0) / 120.0)
            else -> 0.0
        }

        val bullishCalls = current.bullishCalls + if (pred.signal == SignalType.BULLISH) 1 else 0
        val bearishCalls = current.bearishCalls + if (pred.signal == SignalType.BEARISH) 1 else 0
        val neutralCalls = current.neutralCalls + if (pred.signal == SignalType.NEUTRAL) 1 else 0

        val newCorrect = current.correctPredictions + if (wasCorrect) 1 else 0
        val newIncorrect = current.incorrectPredictions + if (!wasCorrect) 1 else 0
        val newTotal = current.totalPredictions + 1

        val pnlContribution = when (pred.signal) {
            SignalType.BULLISH -> outcome.pnlPct
            SignalType.BEARISH -> -outcome.pnlPct
            SignalType.NEUTRAL -> -abs(outcome.pnlPct) * 0.10
        }

        val newPerf = current.copy(
            totalPredictions = newTotal,
            bullishCalls = bullishCalls,
            bearishCalls = bearishCalls,
            neutralCalls = neutralCalls,
            correctPredictions = newCorrect,
            incorrectPredictions = newIncorrect,
            avgConfidenceOnWins = if (outcome.isWin) {
                ewma(current.avgConfidenceOnWins, pred.confidence, 0.12)
            } else {
                current.avgConfidenceOnWins
            },
            avgConfidenceOnLosses = if (!outcome.isWin) {
                ewma(current.avgConfidenceOnLosses, pred.confidence, 0.12)
            } else {
                current.avgConfidenceOnLosses
            },
            recentAccuracyEwma = ewma(
                current.recentAccuracyEwma,
                if (wasCorrect) 100.0 else 0.0,
                0.10
            ),
            calibrationError = ewma(current.calibrationError, brier, 0.08),
            overconfidenceScore = ewma(current.overconfidenceScore, overconfidenceDelta, 0.08),
            directionalEdge = current.directionalEdge + pnlContribution,
            profitContribution = current.profitContribution + pnlContribution,
            edgeCases = current.edgeCases + if (wasCorrect && wasLayerAloneRight(pred, outcome.predictions)) 1 else 0,
            lastUpdated = System.currentTimeMillis(),
        )

        layerPerformance[pred.layer] = newPerf
    }

    private fun wasLayerAloneRight(pred: Prediction, allPredictions: List<Prediction>): Boolean {
        val sameDirectionCorrect = when (pred.signal) {
            SignalType.BULLISH -> allPredictions.count { it.signal == SignalType.BULLISH }
            SignalType.BEARISH -> allPredictions.count { it.signal == SignalType.BEARISH }
            SignalType.NEUTRAL -> allPredictions.count { it.signal == SignalType.NEUTRAL }
        }
        return sameDirectionCorrect == 1
    }

    // -------------------------------------------------------------------------
    // CONSENSUS LEARNING
    // -------------------------------------------------------------------------

    private fun updateConsensusPatterns(outcome: TradeOutcome) {
        val signature = ConsensusPattern.buildSignature(outcome.predictions)
        val book = if (outcome.isWin) winningPatterns else losingPatterns
        // One atomic row update binds the original financial result and its known direction.
        book.compute(signature) { _, existing ->
            val next = if (existing == null) {
                buildPattern(signature, outcome, wins = if (outcome.isWin) 1 else 0,
                    losses = if (outcome.isWin) 0 else 1, occurrences = 1)
            } else {
                existing.copy(
                    occurrences = existing.occurrences + 1,
                    wins = existing.wins + if (outcome.isWin) 1 else 0,
                    losses = existing.losses + if (outcome.isWin) 0 else 1,
                    avgPnl = runningAverage(existing.avgPnl, existing.occurrences, outcome.pnlPct),
                    lastSeen = System.currentTimeMillis(),
                )
            }
            next.copy(
                directionUp8527 = next.directionUp8527 + if (outcome.pnlPct >= 1.0) 1 else 0,
                directionDown8527 = next.directionDown8527 + if (outcome.pnlPct <= -1.0) 1 else 0,
                directionNeutral8527 = next.directionNeutral8527 + if (outcome.pnlPct > -1.0 && outcome.pnlPct < 1.0) 1 else 0,
            )
        }
        trimPatternMaps()
    }

    private fun buildPattern(
        signature: String,
        outcome: TradeOutcome,
        wins: Int,
        losses: Int,
        occurrences: Int,
    ): ConsensusPattern {
        return ConsensusPattern(
            signature = signature,
            bullishLayers = outcome.predictions.filter { it.signal == SignalType.BULLISH }.map { it.layer }.toSet(),
            bearishLayers = outcome.predictions.filter { it.signal == SignalType.BEARISH }.map { it.layer }.toSet(),
            neutralLayers = outcome.predictions.filter { it.signal == SignalType.NEUTRAL }.map { it.layer }.toSet(),
            occurrences = occurrences,
            wins = wins,
            losses = losses,
            avgPnl = outcome.pnlPct,
            lastSeen = System.currentTimeMillis(),
        )
    }

    private fun trimPatternMaps() {
        if (winningPatterns.size > MAX_PATTERNS) {
            val keep = winningPatterns.values
                .sortedByDescending { it.occurrences }
                .take(MAX_PATTERNS)
                .associateBy { it.signature }
            winningPatterns.clear()
            winningPatterns.putAll(keep)
        }

        if (losingPatterns.size > MAX_PATTERNS) {
            val keep = losingPatterns.values
                .sortedByDescending { it.occurrences }
                .take(MAX_PATTERNS)
                .associateBy { it.signature }
            losingPatterns.clear()
            losingPatterns.putAll(keep)
        }
    }

    // -------------------------------------------------------------------------
    // META CALIBRATION
    // -------------------------------------------------------------------------

    internal fun upwardProbability8527(signal: String, confidencePct: Double): Double {
        val confidence = confidencePct.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)?.div(100.0) ?: return 0.5
        return when (signal) {
            "BULLISH" -> confidence
            "BEARISH" -> 1.0 - confidence
            else -> 0.5
        }
    }

    private fun updateMetaCalibration(outcome: TradeOutcome, metaAtEntry: MetaConfidenceResult) {
        // Never recompute this forecast after teaching the outcome to trust or consensus-pattern memory.
        val predicted = upwardProbability8527(metaAtEntry.dominantSignal, metaAtEntry.confidence)
        val actual = when {
            outcome.pnlPct >= 1.0 -> 1.0
            outcome.pnlPct <= -1.0 -> 0.0
            else -> 0.5
        }
        val err = (predicted - actual) * (predicted - actual)
        val correct: Boolean? = when (metaAtEntry.dominantSignal) {
            "BULLISH" -> outcome.pnlPct >= 1.0
            "BEARISH" -> outcome.pnlPct <= -1.0
            else -> null // Mixed/absent direction is uncertainty, not a fabricated bearish forecast.
        }
        metaCalibrationError = ewma(metaCalibrationError, err, 0.08)
        if (correct != null) metaAccuracy = ewma(metaAccuracy, if (correct) 100.0 else 0.0, 0.08)
    }

    // -------------------------------------------------------------------------
    // META CONFIDENCE
    // -------------------------------------------------------------------------

    /**
     * Pool both books for this signature, but directional confidence uses only
     * prospectively recorded signed outcomes. Historical financial LOSS may
     * mean flat or +0.5%, so it is never fabricated into bearish correctness.
     */
    internal fun patternConfidenceAdjustment8527(
        dominantSignal: String, winPattern: ConsensusPattern?, lossPattern: ConsensusPattern?,
    ): Double {
        val rows = listOfNotNull(winPattern, lossPattern).filter { p ->
            // A corrupt import cannot manufacture more known directional outcomes than financial closes.
            p.directionUp8527 >= 0 && p.directionDown8527 >= 0 && p.directionNeutral8527 >= 0 &&
                p.directionUp8527.toLong() <= p.wins.toLong().coerceAtLeast(0L) &&
                p.directionDown8527.toLong() + p.directionNeutral8527.toLong() <= p.losses.toLong().coerceAtLeast(0L)
        }
        val up = rows.sumOf { it.directionUp8527.toLong().coerceAtLeast(0L) }
        val down = rows.sumOf { it.directionDown8527.toLong().coerceAtLeast(0L) }
        val neutral = rows.sumOf { it.directionNeutral8527.toLong().coerceAtLeast(0L) }
        val total = up + down + neutral
        if (total < MIN_PATTERN_OCCURRENCES.toLong()) return 0.0
        val agreeing = when (dominantSignal) {
            "BULLISH" -> up
            "BEARISH" -> down
            else -> return 0.0
        }
        val rate = 100.0 * agreeing.toDouble() / total.toDouble()
        return when {
            rate >= 66.0 -> 12.0
            rate <= 34.0 -> -12.0
            else -> 0.0
        }
    }

    /** The existing profitability veto reads the entire financial population, not the losses-only row. */
    internal fun knownLosingPattern8527(winPattern: ConsensusPattern?, lossPattern: ConsensusPattern?): Boolean {
        val rows = listOfNotNull(winPattern, lossPattern)
        val wins = rows.sumOf { it.wins.toLong().coerceAtLeast(0L) }
        val losses = rows.sumOf { it.losses.toLong().coerceAtLeast(0L) }
        val total = wins + losses
        return total >= 5L && 100.0 * wins.toDouble() / total.toDouble() <= 25.0
    }

    fun calculateMetaConfidence(predictions: List<Prediction>): MetaConfidenceResult {
        if (predictions.isEmpty()) {
            return MetaConfidenceResult(
                confidence = 50.0,
                dominantSignal = "NONE",
                factors = listOf("no_predictions"),
                agreementRatio = 0.0,
                weightedBias = 0.0,
            )
        }

        val factors = mutableListOf<String>()
        var score = 50.0

        val bullish = predictions.filter { it.signal == SignalType.BULLISH }
        val bearish = predictions.filter { it.signal == SignalType.BEARISH }
        val neutral = predictions.filter { it.signal == SignalType.NEUTRAL }

        val directionalCount = bullish.size + bearish.size
        val agreementRatio = if (directionalCount > 0) {
            max(bullish.size, bearish.size).toDouble() / directionalCount.toDouble()
        } else {
            0.5
        }

        val dominantSignal = when {
            bullish.size > bearish.size -> "BULLISH"
            bearish.size > bullish.size -> "BEARISH"
            else -> "MIXED"
        }

        // 1) AGREEMENT
        val agreementAdj = when {
            agreementRatio >= 0.90 -> 18.0
            agreementRatio >= 0.75 -> 10.0
            agreementRatio >= 0.60 -> 4.0
            agreementRatio < 0.45 -> -12.0
            else -> 0.0
        }
        score += agreementAdj
        factors.add("agr=${(agreementRatio * 100).toInt()}→${agreementAdj.toInt()}")

        // 2) TRUST-WEIGHTED BIAS
        var weightedDirectional = 0.0
        var totalWeight = 0.0
        for (pred in predictions) {
            val trust = getTrustMultiplier(pred.layer)
            val signed = when (pred.signal) {
                SignalType.BULLISH -> pred.confidence
                SignalType.BEARISH -> -pred.confidence
                SignalType.NEUTRAL -> 0.0
            }
            weightedDirectional += signed * trust
            totalWeight += trust
        }

        val weightedBias = if (totalWeight > 0.0) {
            (weightedDirectional / totalWeight).coerceIn(-100.0, 100.0)
        } else {
            0.0
        }

        val supportingBias8527 = when (dominantSignal) {
            "BULLISH" -> weightedBias
            "BEARISH" -> -weightedBias
            else -> 0.0
        }
        val biasAdj = (supportingBias8527 / 14.0).coerceIn(-8.0, 8.0)
        score += biasAdj
        factors.add("bias=${weightedBias.toInt()}→${biasAdj.toInt()}")

        // 3) ACCURATE LAYER PARTICIPATION
        val strongBullishLayers = bullish.count { (layerPerformance[it.layer]?.accuracy ?: 50.0) >= 60.0 }
        val strongBearishLayers = bearish.count { (layerPerformance[it.layer]?.accuracy ?: 50.0) >= 60.0 }

        val accurateAdj = when {
            strongBullishLayers > 0 && strongBearishLayers > 0 -> -8.0
            strongBullishLayers >= 3 && strongBearishLayers == 0 ->
                if (dominantSignal == "BULLISH") 10.0 else if (dominantSignal == "BEARISH") -8.0 else 0.0
            strongBearishLayers >= 3 && strongBullishLayers == 0 ->
                if (dominantSignal == "BEARISH") 10.0 else if (dominantSignal == "BULLISH") -8.0 else 0.0
            else -> 0.0
        }
        score += accurateAdj
        if (accurateAdj != 0.0) {
            factors.add("trusted=${strongBullishLayers}B/${strongBearishLayers}S→${accurateAdj.toInt()}")
        }

        // 4) CATEGORY COVERAGE
        val categories = predictions.map { it.layer.category }.toSet()
        val coverageAdj = when {
            categories.size >= 5 -> 5.0
            categories.size >= 3 -> 2.0
            categories.size <= 1 -> -5.0
            else -> 0.0
        }
        score += coverageAdj
        factors.add("cat=${categories.size}→${coverageAdj.toInt()}")

        // 5) KNOWN PATTERN MATCH
        val signature = ConsensusPattern.buildSignature(predictions)
        val winPattern = winningPatterns[signature]
        val lossPattern = losingPatterns[signature]

        val patternAdj = patternConfidenceAdjustment8527(dominantSignal, winPattern, lossPattern)
        score += patternAdj
        if (patternAdj != 0.0) {
            factors.add("pattern→${patternAdj.toInt()}")
        }

        // 6) META HEALTH
        if (totalTradesAnalyzed >= MIN_TRADES_FOR_META) {
            val metaHealthAdj = when {
                metaAccuracy >= 62.0 && metaCalibrationError <= 0.18 -> 8.0
                metaAccuracy >= 56.0 -> 4.0
                metaAccuracy <= 42.0 || metaCalibrationError >= 0.30 -> -8.0
                metaAccuracy <= 47.0 -> -4.0
                else -> 0.0
            }
            score += metaHealthAdj
            if (metaHealthAdj != 0.0) {
                factors.add("meta=${metaAccuracy.toInt()} cal=${fmt(metaCalibrationError, 2)}→${metaHealthAdj.toInt()}")
            }
        }

        // 7) NEUTRAL HEAVINESS = uncertainty
        if (predictions.size >= 4) {
            val neutralRatio = neutral.size.toDouble() / predictions.size.toDouble()
            val neutralAdj = when {
                neutralRatio >= 0.60 -> -8.0
                neutralRatio >= 0.40 -> -4.0
                else -> 0.0
            }
            score += neutralAdj
            if (neutralAdj != 0.0) {
                factors.add("neutral=${(neutralRatio * 100).toInt()}→${neutralAdj.toInt()}")
            }
        }

        return MetaConfidenceResult(
            confidence = score.coerceIn(0.0, 100.0),
            dominantSignal = dominantSignal,
            factors = factors,
            agreementRatio = agreementRatio,
            weightedBias = weightedBias,
        )
    }

    // -------------------------------------------------------------------------
    // TRUST / QUERY API
    // -------------------------------------------------------------------------

    fun getTrustMultiplier(layer: AILayer): Double {
        return layerPerformance[layer]?.trustMultiplier ?: 1.0
    }

    fun getAllLayerPerformance(): Map<AILayer, LayerPerformance> {
        return layerPerformance.toMap()
    }

    // V5.9.224 — exposed for SentienceOrchestrator harvest
    // V5.9.802 — operator audit Fix (c): drift hunt. Source from canonical
    // when it has fired so the dashboard "trades observed" stays aligned.
    // V5.9.804: operator audit "count still looks doubled vs trade count" —
    // switch to settledWins+settledLosses so the AI brain count matches
    // the journal/UI count (canonicalOutcomesTotal double-counts BUY+SELL
    // legs).
    fun getTotalTradesAnalyzed(): Int {
        val canonical = try {
            (com.lifecyclebot.engine.CanonicalLearningCounters.settledWins.get() +
             com.lifecyclebot.engine.CanonicalLearningCounters.settledLosses.get()).toInt()
        } catch (_: Throwable) { 0 }
        return if (canonical > 0) canonical else totalTradesAnalyzed
    }

    fun getTopPerformingLayers(n: Int = 5): List<AILayer> {
        return layerPerformance.values
            .filter { it.totalPredictions >= 10 }
            .sortedWith(
                compareByDescending<LayerPerformance> { it.accuracy }
                    .thenByDescending { it.recentAccuracyEwma }
                    .thenBy { it.calibrationError }
            )
            .take(n)
            .map { it.layer }
    }

    fun getUnderperformingLayers(): List<AILayer> {
        return layerPerformance.values
            .filter {
                it.totalPredictions >= 10 &&
                    (it.accuracy < 45.0 || it.recentAccuracyEwma < 42.0 || it.calibrationError > 0.28)
            }
            .map { it.layer }
    }

    fun getLayerDashboard(): List<LayerDashboardItem> {
        return AILayer.values().map { layer ->
            val perf = layerPerformance[layer]
            LayerDashboardItem(
                name = layer.displayName,
                category = layer.category,
                accuracy = perf?.accuracy ?: 50.0,
                predictions = perf?.totalPredictions ?: 0,
                trustMultiplier = perf?.trustMultiplier ?: 1.0,
                recentAccuracy = perf?.recentAccuracyEwma ?: 50.0,
                calibrationError = perf?.calibrationError ?: 0.25,
                profitContribution = perf?.profitContribution ?: 0.0,
                isOverconfident = (perf?.overconfidenceScore ?: 0.0) >= 0.20,
            )
        }.sortedWith(
            compareByDescending<LayerDashboardItem> { it.accuracy }
                .thenByDescending { it.predictions }
        )
    }

    // -------------------------------------------------------------------------
    // VETO / SCORE ADJUSTMENT
    // -------------------------------------------------------------------------

    fun checkVeto(
        predictions: List<Prediction>,
        overallConfidence: Double,
    ): String? {
        if (predictions.isEmpty()) return null
        if (totalTradesAnalyzed < MIN_TRADES_FOR_VETO) return null

        val meta = calculateMetaConfidence(predictions)

        // 1) Critically low meta-confidence with high trade confidence
        if (meta.confidence < 25.0 && overallConfidence >= 60.0) {
            return "META_VETO_LOW_CONFIDENCE"
        }

        // 2) Best layers disagree with dominant direction
        val topLayers = getTopPerformingLayers(4).toSet()
        if (topLayers.isNotEmpty()) {
            val topPreds = predictions.filter { it.layer in topLayers }
            val topBull = topPreds.count { it.signal == SignalType.BULLISH }
            val topBear = topPreds.count { it.signal == SignalType.BEARISH }

            if (meta.dominantSignal == "BULLISH" && topBear > topBull) {
                return "META_VETO_TOP_LAYERS_BEARISH"
            }
            if (meta.dominantSignal == "BEARISH" && topBull > topBear) {
                return "META_VETO_TOP_LAYERS_BULLISH"
            }
        }

        // 3) Known losing pattern
        val sig = ConsensusPattern.buildSignature(predictions)
        if (knownLosingPattern8527(winningPatterns[sig], losingPatterns[sig])) {
            return "META_VETO_KNOWN_LOSER"
        }

        // 4) Too many overconfident weak layers involved
        val offenders = predictions.count { p ->
            val perf = layerPerformance[p.layer]
            p.confidence >= 75.0 &&
                perf != null &&
                perf.totalPredictions >= 8 &&
                (perf.overconfidenceScore >= 0.25 || perf.accuracy < 45.0)
        }
        if (offenders >= 3) {
            return "META_VETO_OVRCONF_WEAK_LAYERS"
        }

        // V5.9.13: Symbolic veto — PANIC mood + high overall risk + weak edge
        try {
            val sc = com.lifecyclebot.engine.SymbolicContext
            if (sc.emotionalState == "PANIC" &&
                sc.overallRisk > 0.75 &&
                sc.edgeStrength < 0.35 &&
                overallConfidence < 75.0) {
                return "META_VETO_SYMBOLIC_PANIC"
            }
        } catch (_: Exception) {}

        return null
    }

    /**
     * Confidence supports the score's CURRENT direction. Strong bearish evidence
     * may amplify a negative score, but must not boost a positive buy score.
     * This preserves the existing bounded multipliers and never flips the raw
     * score by itself. Mixed/unknown direction is neutral.
     */
    internal fun scoreConfidenceMultiplier8527(rawScore: Int, meta: MetaConfidenceResult): Double {
        if (rawScore == 0) return 1.0
        val up = upwardProbability8527(meta.dominantSignal, meta.confidence)
        val supportingPct = (if (rawScore > 0) up else 1.0 - up) * 100.0
        return when {
            supportingPct >= 80.0 -> 1.15
            supportingPct >= 70.0 -> 1.09
            supportingPct >= 60.0 -> 1.04
            supportingPct <= 25.0 -> 0.72
            supportingPct <= 35.0 -> 0.82
            supportingPct <= 45.0 -> 0.90
            else -> 1.0
        }
    }

    /**
     * V5.0.8535 §C02 — the MetaCognition correction is a bounded DELTA on the raw vote aggregate, never a clamp of the
     * aggregate itself. superseded: `return (adjusted + symNudge).toInt().coerceIn(-100, 100)` — with 44 layers a base of
     * 180 and a neutral forecast returned 100, so the scorer booked a "metacognition" vote of -80 that no layer cast, and
     * 180 and 250 became the same score. The raw aggregate stays on its own scale; the correction (trust blend, confidence
     * multiplier, symbolic nudge) is bounded to ±[META_DELTA_CAP_8535] points in the aggregate's units.
     */
    const val META_DELTA_CAP_8535 = 40

    /** Pure: the bounded correction MetaCognition adds to [rawScore] — 0 before [MIN_TRADES_FOR_META] outcomes or with no votes. */
    fun metaDelta8535(rawScore: Int, predictions: List<Prediction>): Int {
        if (predictions.isEmpty() || totalTradesAnalyzed < MIN_TRADES_FOR_META) return 0
        return deltaOf8535(rawScore, adjustedRaw8535(rawScore, predictions))
    }

    /** Pure: the correction [adjusted] implies on [rawScore], bounded. */
    fun deltaOf8535(rawScore: Int, adjusted: Double): Int {
        if (!adjusted.isFinite()) return 0
        return Math.round(adjusted - rawScore).toInt().coerceIn(-META_DELTA_CAP_8535, META_DELTA_CAP_8535)
    }

    fun adjustScore(rawScore: Int, predictions: List<Prediction>): Int = rawScore + metaDelta8535(rawScore, predictions)

    private fun adjustedRaw8535(rawScore: Int, predictions: List<Prediction>): Double {

        val meta = calculateMetaConfidence(predictions)

        val multiplier = scoreConfidenceMultiplier8527(rawScore, meta)

        var trustAdjustment = 0.0
        for (pred in predictions) {
            val trust = getTrustMultiplier(pred.layer)
            when (pred.signal) {
                SignalType.BULLISH -> trustAdjustment += (trust - 1.0) * 3.0
                SignalType.BEARISH -> trustAdjustment -= (trust - 1.0) * 3.0
                SignalType.NEUTRAL -> {
                    // no-op
                }
            }
        }

        val adjusted = rawScore * multiplier + trustAdjustment

        // V5.9.13: Symbolic mood nudge on meta-adjusted score
        val symNudge = try {
            val sc = com.lifecyclebot.engine.SymbolicContext
            when (sc.emotionalState) {
                "PANIC"    -> -10.0
                "FEARFUL"  -> -5.0
                "EUPHORIC" -> +5.0
                "GREEDY"   -> +2.5
                else       -> 0.0
            }
        } catch (_: Exception) { 0.0 }

        return adjusted + symNudge
    }

    // -------------------------------------------------------------------------
    // STATUS
    // -------------------------------------------------------------------------

    fun getStatus(): String {
        val top = getTopPerformingLayers(3).joinToString(",") { it.displayName }
        val weak = getUnderperformingLayers().joinToString(",") { it.displayName }

        return buildString {
            append("MetaCognitionAI ")
            append("trades=$totalTradesAnalyzed ")
            append("metaAcc=${metaAccuracy.toInt()} ")
            append("metaCal=${fmt(metaCalibrationError, 2)} ")
            append("top=[$top] ")
            if (weak.isNotBlank()) {
                append("weak=[$weak] ")
            }
            append("patterns=${winningPatterns.size}W/${losingPatterns.size}L")
        }
    }

    // -------------------------------------------------------------------------
    // JSON PERSISTENCE
    // -------------------------------------------------------------------------

    // V5.9.950 — persistence hooks for LearningPersistence. Wraps the
    // existing saveToJson()/loadFromJson() which fully serialize layer-
    // performance + win/loss pattern memory + meta calibration but had
    // never been wired into the lifecycle. MetaCognitionAI is the bot's
    // self-reflection layer (how well does each AI layer's predictions
    // actually correlate with outcomes); losing it on restart meant the
    // bot forgot WHICH OF ITS OWN BRAINS TO TRUST.
    fun exportState(): String = try { saveToJson().toString() } catch (_: Throwable) { "{}" }

    fun importState(json: String) {
        try { loadFromJson(org.json.JSONObject(json)) } catch (_: Throwable) { /* fail-open */ }
    }

    fun saveToJson(): JSONObject {
        val root = JSONObject()

        root.put("totalTradesAnalyzed", totalTradesAnalyzed)
        root.put("metaAccuracy", metaAccuracy)
        root.put("metaCalibrationError", metaCalibrationError)
        root.put("lastMetaUpdate", lastMetaUpdate)

        val perfObj = JSONObject()
        for ((layer, perf) in layerPerformance) {
            perfObj.put(layer.name, JSONObject().apply {
                put("totalPredictions", perf.totalPredictions)
                put("bullishCalls", perf.bullishCalls)
                put("bearishCalls", perf.bearishCalls)
                put("neutralCalls", perf.neutralCalls)
                put("correctPredictions", perf.correctPredictions)
                put("incorrectPredictions", perf.incorrectPredictions)
                put("avgConfidenceOnWins", perf.avgConfidenceOnWins)
                put("avgConfidenceOnLosses", perf.avgConfidenceOnLosses)
                put("recentAccuracyEwma", perf.recentAccuracyEwma)
                put("calibrationError", perf.calibrationError)
                put("overconfidenceScore", perf.overconfidenceScore)
                put("directionalEdge", perf.directionalEdge)
                put("profitContribution", perf.profitContribution)
                put("edgeCases", perf.edgeCases)
                put("lastUpdated", perf.lastUpdated)
            })
        }
        root.put("layerPerformance", perfObj)

        fun patternMapToJson(map: ConcurrentHashMap<String, ConsensusPattern>): JSONArray {
            val arr = JSONArray()
            map.values.sortedByDescending { it.occurrences }.forEach { p ->
                arr.put(JSONObject().apply {
                    put("signature", p.signature)
                    put("bullishLayers", JSONArray(p.bullishLayers.map { it.name }))
                    put("bearishLayers", JSONArray(p.bearishLayers.map { it.name }))
                    put("neutralLayers", JSONArray(p.neutralLayers.map { it.name }))
                    put("occurrences", p.occurrences)
                    put("wins", p.wins)
                    put("losses", p.losses)
                    put("avgPnl", p.avgPnl)
                    put("lastSeen", p.lastSeen)
                    put("directionUp8527", p.directionUp8527)
                    put("directionDown8527", p.directionDown8527)
                    put("directionNeutral8527", p.directionNeutral8527)
                })
            }
            return arr
        }

        root.put("winningPatterns", patternMapToJson(winningPatterns))
        root.put("losingPatterns", patternMapToJson(losingPatterns))

        return root
    }

    fun loadFromJson(json: JSONObject) {
        try {
            totalTradesAnalyzed = json.optInt("totalTradesAnalyzed", 0)
            metaAccuracy = json.optDouble("metaAccuracy", 50.0)
            metaCalibrationError = json.optDouble("metaCalibrationError", 0.25)
            lastMetaUpdate = json.optLong("lastMetaUpdate", 0L)

            layerPerformance.clear()
            val perfObj = json.optJSONObject("layerPerformance")
            if (perfObj != null) {
                for (layer in AILayer.values()) {
                    val j = perfObj.optJSONObject(layer.name) ?: continue
                    layerPerformance[layer] = LayerPerformance(
                        layer = layer,
                        totalPredictions = j.optInt("totalPredictions", 0),
                        bullishCalls = j.optInt("bullishCalls", 0),
                        bearishCalls = j.optInt("bearishCalls", 0),
                        neutralCalls = j.optInt("neutralCalls", 0),
                        correctPredictions = j.optInt("correctPredictions", 0),
                        incorrectPredictions = j.optInt("incorrectPredictions", 0),
                        avgConfidenceOnWins = j.optDouble("avgConfidenceOnWins", 50.0),
                        avgConfidenceOnLosses = j.optDouble("avgConfidenceOnLosses", 50.0),
                        recentAccuracyEwma = j.optDouble("recentAccuracyEwma", 50.0),
                        calibrationError = j.optDouble("calibrationError", 0.25),
                        overconfidenceScore = j.optDouble("overconfidenceScore", 0.0),
                        directionalEdge = j.optDouble("directionalEdge", 0.0),
                        profitContribution = j.optDouble("profitContribution", 0.0),
                        edgeCases = j.optInt("edgeCases", 0),
                        lastUpdated = j.optLong("lastUpdated", 0L),
                    )
                }
            }

            winningPatterns.clear()
            losingPatterns.clear()

            fun loadPatterns(arr: JSONArray?, target: ConcurrentHashMap<String, ConsensusPattern>) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val j = arr.optJSONObject(i) ?: continue
                    val signature = j.optString("signature", "")
                    if (signature.isBlank()) continue

                    target[signature] = ConsensusPattern(
                        signature = signature,
                        bullishLayers = jsonArrayToLayerSet(j.optJSONArray("bullishLayers")),
                        bearishLayers = jsonArrayToLayerSet(j.optJSONArray("bearishLayers")),
                        neutralLayers = jsonArrayToLayerSet(j.optJSONArray("neutralLayers")),
                        occurrences = j.optInt("occurrences", 0),
                        wins = j.optInt("wins", 0),
                        losses = j.optInt("losses", 0),
                        avgPnl = j.optDouble("avgPnl", 0.0),
                        lastSeen = j.optLong("lastSeen", 0L),
                        directionUp8527 = j.optInt("directionUp8527", 0).coerceAtLeast(0),
                        directionDown8527 = j.optInt("directionDown8527", 0).coerceAtLeast(0),
                        directionNeutral8527 = j.optInt("directionNeutral8527", 0).coerceAtLeast(0),
                    )
                }
            }

            loadPatterns(json.optJSONArray("winningPatterns"), winningPatterns)
            loadPatterns(json.optJSONArray("losingPatterns"), losingPatterns)

            Log.i(TAG, "Loaded MetaCognitionAI state: trades=$totalTradesAnalyzed layers=${layerPerformance.size}")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load MetaCognitionAI: ${t.message}")
        }
    }

    private fun jsonArrayToLayerSet(arr: JSONArray?): Set<AILayer> {
        if (arr == null) return emptySet()
        val out = mutableSetOf<AILayer>()
        for (i in 0 until arr.length()) {
            val name = arr.optString(i, "")
            try {
                if (name.isNotBlank()) out.add(AILayer.valueOf(name))
            } catch (_: Throwable) {
            }
        }
        return out
    }

    // -------------------------------------------------------------------------
    // CANONICAL BUS SETTLEMENT HOOK
    // -------------------------------------------------------------------------

    /**
     * V5.9.683-FIX: Called by CanonicalSubscribers when a settled WIN/LOSS
     * arrives on the CanonicalOutcomeBus for a trade that had NO matching
     * pendingPredictions entry (i.e. token never reached V3 Execute).
     *
     * This advances totalTradesAnalyzed so MetaCognition's readiness counter
     * correctly reflects the volume of real settled outcomes the model has
     * been exposed to, even for non-V3 paths (ShitCoin, Treasury, etc.).
     * No double-counting: CanonicalSubscribers uses LRU dedup per (tradeId, layer).
     */
    fun onCanonicalSettlement(isWin: Boolean, mint: String = "") {
        // V5.9.717 — dedup against recentlyCountedMints.
        // recordTradeOutcome() already incremented totalTradesAnalyzed for any trade
        // that had pendingPredictions. If we see that mint in recentlyCountedMints,
        // the direct path already ran — skip the increment to avoid double-counting.
        // If mint is blank or not in the set, this is a trade that never reached V3 Execute
        // (e.g. ShitCoin, Treasury short-circuit paths) — count it here as originally intended.
        if (mint.isNotBlank() && recentlyCountedMints.contains(mint)) return
        totalTradesAnalyzed++
        // No prediction roster exists on this path. Count exposure/readiness,
        // but never relabel raw strategy win-rate as metacognitive accuracy.
    }

    // -------------------------------------------------------------------------
    // V5.9.783 — CANONICAL BUS ADAPTER (operator audit item B)
    // -------------------------------------------------------------------------

    /**
     * Real adapter for CanonicalOutcomeBus. Subscribed via CanonicalSubscribers.
     *
     * Counter behavior identical to onCanonicalSettlement(isWin, mint).
     *
     * Strategy-learning rule (audit item J): when outcome.featuresIncomplete=true
     * we still tick totalTradesAnalyzed (visibility/readiness counter). The
     * ConsensusPattern strategy memory in winningPatterns/losingPatterns is
     * fed from the direct recordTradeOutcome() path because it requires the
     * per-AILayer Prediction roster — which the canonical outcome does not
     * carry. When Push 5 lands a richer producer that includes the AILayer
     * vote roster, this adapter will be extended to also update the
     * ConsensusPattern memory; until then this path counts exposure only.
     */
    fun onCanonicalOutcome(outcome: com.lifecyclebot.engine.CanonicalTradeOutcome) {
        try {
            if (outcome.result != com.lifecyclebot.engine.TradeResult.WIN &&
                outcome.result != com.lifecyclebot.engine.TradeResult.LOSS) return
            // Counter behavior (same dedup as onCanonicalSettlement)
            if (outcome.mint.isNotBlank() && recentlyCountedMints.contains(outcome.mint)) return
            // V5.0.8535 §C03 — and never twice for one trade id.
            if (outcome.tradeId.isNotBlank() && !countedSettlements8535.add("T|${outcome.tradeId}")) return
            totalTradesAnalyzed++
            // No entry forecast was supplied here. Exposure is real; prediction accuracy is unknown.
            // The attributed direct path records the roster and frozen meta forecast above.
        } catch (_: Throwable) {}
    }

    // -------------------------------------------------------------------------
    // RESET
    // -------------------------------------------------------------------------

    fun reset() {
        layerPerformance.clear()
        pendingPredictions.clear()
        recentlyCountedMints.clear()
        countedSettlements8535.clear()
        recentOutcomes.clear()
        winningPatterns.clear()
        losingPatterns.clear()
        totalTradesAnalyzed = 0
        metaAccuracy = 50.0
        metaCalibrationError = 0.25
        lastMetaUpdate = 0L
    }

    // -------------------------------------------------------------------------
    // HELPERS
    // -------------------------------------------------------------------------

    private fun ewma(current: Double, value: Double, alpha: Double): Double {
        return current * (1.0 - alpha) + value * alpha
    }

    private fun runningAverage(currentAvg: Double, currentCount: Int, newValue: Double): Double {
        return ((currentAvg * currentCount) + newValue) / (currentCount + 1).toDouble()
    }

    private fun fmt(v: Double, decimals: Int): String {
        return "%.${decimals}f".format(v)
    }
}
