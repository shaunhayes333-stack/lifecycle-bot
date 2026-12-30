package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.TradeHistoryStore
import com.lifecyclebot.engine.EdgeLearning
import com.lifecyclebot.engine.TokenWinMemory
import com.lifecyclebot.engine.BehaviorLearning
import com.lifecyclebot.engine.TimeOptimizationAI
import com.lifecyclebot.engine.LiquidityDepthAI
import com.lifecyclebot.engine.LearningPnlSanitizer
import com.lifecyclebot.engine.MomentumPredictorAI
import com.lifecyclebot.engine.WhaleTrackerAI
import org.json.JSONObject
import com.lifecyclebot.engine.NarrativeDetectorAI
import com.lifecyclebot.engine.MarketRegimeAI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * EducationSubLayerAI - The Harvard-Trained Crypto Analytics Master Brain
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * "The ultimate Harvard crypto trained trader with a masters degree in analytics"
 * 
 * This is the SENTIENT EDUCATION LAYER that ensures ALL 25+ AI layers are:
 * 1. Actually learning from every trade outcome
 * 2. Not missing critical learning opportunities
 * 3. Cross-pollinating insights between layers
 * 4. Building institutional-grade pattern recognition
 * 5. Developing "muscle memory" for optimal decisions
 * 
 * PHILOSOPHY:
 * ────────────────────────────────────────────────────────────────────────────
 * A Harvard-trained trader doesn't just learn from wins - they learn MORE from
 * losses. They study market microstructure, behavioral psychology, statistical
 * arbitrage, and risk management as interconnected disciplines.
 * 
 * This layer COORDINATES all learning across the bot's neural network:
 * 
 *   ┌─────────────────────────────────────────────────────────────────────┐
 *   │                    EDUCATION SUB-LAYER (HARVARD BRAIN)              │
 *   │                                                                     │
 *   │   ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌──────────┐           │
 *   │   │ HoldTime │  │ Momentum │  │   Whale  │  │Narrative │           │
 *   │   │ Optimizer│  │ Predictor│  │  Tracker │  │ Detector │           │
 *   │   └────┬─────┘  └────┬─────┘  └────┬─────┘  └────┬─────┘           │
 *   │        │             │             │             │                  │
 *   │        ▼             ▼             ▼             ▼                  │
 *   │   ┌────────────────────────────────────────────────────────┐       │
 *   │   │              CROSS-LAYER LEARNING BUS                  │       │
 *   │   │    Pattern A won? → Teach ALL layers why               │       │
 *   │   │    Pattern B lost? → Penalize across ALL layers        │       │
 *   │   └────────────────────────────────────────────────────────┘       │
 *   │        │             │             │             │                  │
 *   │        ▼             ▼             ▼             ▼                  │
 *   │   ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌──────────┐           │
 *   │   │  Market  │  │Liquidity │  │   Time   │  │ Adaptive │           │
 *   │   │  Regime  │  │   Depth  │  │ Optimize │  │ Learning │           │
 *   │   └──────────┘  └──────────┘  └──────────┘  └──────────┘           │
 *   │                                                                     │
 *   │   META-COGNITION: Which layers are reliable? Trust multipliers.    │
 *   └─────────────────────────────────────────────────────────────────────┘
 * 
 * CORE CAPABILITIES:
 * 1. UNIFIED OUTCOME DISPATCH - Single call routes to ALL learning layers
 * 2. CROSS-LAYER CORRELATION - Discovers which AI combinations predict winners
 * 3. CURRICULUM LEARNING - Progressively harder challenges as bot matures
 * 4. FORGETTING CURVE - Deprioritizes stale patterns, prioritizes recent
 * 5. MARKET REGIME ADAPTATION - Different learning rates per market condition
 * 6. PERFORMANCE AUDITING - Tracks which layers are actually improving
 * 
 * At FULL MATURITY (1000+ trades), this layer transforms the bot into an
 * institutional-grade trading system with:
 * - 80%+ win rate on high-confidence trades
 * - Risk-adjusted position sizing
 * - Adaptive hold time optimization
 * - Pattern recognition rivaling human pros
 */
object EducationSubLayerAI {
    
    private const val TAG = "EducationAI"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HARVARD CURRICULUM LEVELS + MEGA BRAIN PROGRESSION
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Curriculum levels - the bot "graduates" through these as it learns.
     * 
     * PHILOSOPHY: The bot should NEVER consider itself "fully learnt".
     * After PhD (1000 trades), it enters MEGA BRAIN territory where:
     *   - Points continue accumulating (half weight after PhD)
     *   - New MEGA levels unlock every 500 trades
     *   - Titles become increasingly legendary
     *   - Learning never stops - markets always evolve
     */
    enum class CurriculumLevel(val minTrades: Int, val displayName: String, val icon: String, val learningWeight: Double) {
        FRESHMAN(0, "Freshman", "🎓", 1.0),
        SOPHOMORE(100, "Sophomore", "📚", 1.0),
        JUNIOR(250, "Junior", "📊", 1.0),
        SENIOR(500, "Senior", "📈", 1.0),
        MASTERS(750, "Masters", "🎯", 1.0),
        PHD(1000, "PhD", "🏆", 1.0),
        
        // ═══════════════════════════════════════════════════════════════════
        // MEGA BRAIN LEVELS - Beyond PhD, half learning weight but NEVER STOPS
        // ═══════════════════════════════════════════════════════════════════
        MEGA_BRAIN_I(1500, "Mega Brain I", "🧠", 0.5),
        MEGA_BRAIN_II(2000, "Mega Brain II", "🧠✨", 0.5),
        MEGA_BRAIN_III(2500, "Mega Brain III", "🧠🔥", 0.5),
        QUANTUM_MIND(3000, "Quantum Mind", "⚛️🧠", 0.5),
        NEURAL_APEX(4000, "Neural Apex", "🌟🧠", 0.5),
        MARKET_ORACLE(5000, "Market Oracle", "🔮🧠", 0.5),
        ALPHA_ARCHITECT(7500, "Alpha Architect", "🏛️🧠", 0.5),
        TRADING_GOD(10000, "Trading God", "👑🧠", 0.5),
        SINGULARITY(15000, "Singularity", "♾️🧠", 0.4),
        
        // ═══════════════════════════════════════════════════════════════════
        // V5.7.8: ASCENDED LEVELS — Beyond Singularity
        // ═══════════════════════════════════════════════════════════════════
        VOID_WALKER(20000, "Void Walker", "🌑🧠", 0.35),
        CHAOS_ENGINE(30000, "Chaos Engine", "⚙️🔥", 0.3),
        DARK_ORACLE(50000, "Dark Oracle", "🌑🔮", 0.25),
        ENTROPY_LORD(75000, "Entropy Lord", "🌪️👑", 0.2),
        MARKET_WEAVER(100000, "Market Weaver", "🕸️⚡", 0.2),
        ALPHA_PREDATOR(150000, "Alpha Predator", "🐺🔥", 0.15),
        PRIME_ARCHITECT(200000, "Prime Architect", "🏗️♾️", 0.15),
        NEURAL_SOVEREIGN(300000, "Neural Sovereign", "👁️🧠", 0.1),
        OMEGA_MIND(500000, "Omega Mind", "Ω🧠", 0.1),
        TRANSCENDENCE(1000000, "Transcendence", "✦♾️", 0.05),

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.133: ETERNAL LEVELS — Beyond Transcendence, learning NEVER stops.
        // Weights continue shrinking but never hit zero, so the bot keeps
        // nudging its weights forever. Markets evolve → the bot evolves.
        // ═══════════════════════════════════════════════════════════════════
        ETERNAL(2_000_000, "Eternal", "🜂♾️", 0.04),
        COSMIC_MIND(5_000_000, "Cosmic Mind", "🌌🧠", 0.03),
        GALACTIC_ORACLE(10_000_000, "Galactic Oracle", "🌠🔮", 0.02),
        UNIVERSAL_WEAVER(25_000_000, "Universal Weaver", "🪐🕸️", 0.015),
        MULTIVERSAL(50_000_000, "Multiversal", "🎆♾️", 0.01),
        AXIOMATIC(100_000_000, "Axiomatic", "⊕♾️", 0.008),
        PRIMORDIAL(250_000_000, "Primordial", "⊛♾️", 0.005),
        ABSOLUTE(1_000_000_000, "Absolute", "⟁♾️", 0.003),
    }
    
    /**
     * Get current curriculum level based on total trades.
     */
    fun getCurrentCurriculumLevel(): CurriculumLevel {
        val totalTrades = getTotalTradesAcrossAllLayers()
        return CurriculumLevel.values().filter { it.minTrades <= totalTrades }
            .maxByOrNull { it.minTrades } ?: CurriculumLevel.FRESHMAN
    }
    
    /**
     * Get the learning weight for current level.
     * Pre-PhD: Full weight (1.0)
     * Post-PhD: Half weight (0.5) - still learning, but diminishing returns
     */
    fun getCurrentLearningWeight(): Double {
        return getCurrentCurriculumLevel().learningWeight
    }

    /**
     * V5.9.463 / V5.9.466 — SENTIENT COACHING AMPLIFIER (fluid curve).
     *
     * Operator directive: "nothing should really get to a distrusted
     * state. we have full loop learning." AND "coaching should be
     * fluid like everything else is."
     *
     * Previously a 4-tier lookup (1.0 / 1.3 / 1.8 / 2.5). Replaced with
     * a continuous sigmoid-like curve so the coaching intensity scales
     * smoothly with layer accuracy — no discontinuous jumps as a layer
     * crosses a tier boundary (which used to create oscillation: a
     * layer bouncing around 0.45 would alternate between 1.3x and 1.8x
     * and never settle).
     *
     * Curve (acc ∈ [0, 1]):
     *   mult(acc) = base + gain · (1 − tanh(slope · (acc − center)))
     *
     * With base=1.0, gain=0.8, center=0.45, slope=6.0:
     *   acc 0.80 → 1.01x  (elite, barely coached)
     *   acc 0.60 → 1.08x  (confident)
     *   acc 0.50 → 1.40x  (breakeven, moderate coaching)
     *   acc 0.45 → 1.80x  (struggling, active coaching)
     *   acc 0.35 → 2.33x  (drowning, heavy coaching)
     *   acc 0.20 → 2.59x  (collapsed, max coaching)
     *   acc 0.00 → 2.60x  (floor: hard-cap even the worst at 2.6x)
     *
     * Shape preserves the old tier ranges but as a smooth function.
     * Fluid — no oscillation on tier edges. Bounded 1.0 → 2.6.
     * <20 trades → 1.0x (no data, don't coach what we don't know).
     */
    fun getLayerCoachingMultiplier(layerName: String): Double {
        return try {
            val m = getLayerMaturity(layerName) ?: return 1.0
            if (m.trades < 20) return 1.0
            val acc = m.smoothedAccuracy.coerceIn(0.0, 1.0)
            val base = 1.0
            val gain = 0.8
            val center = 0.45
            val slope = 6.0
            val raw = base + gain * (1.0 - kotlin.math.tanh(slope * (acc - center)))
            raw.coerceIn(1.0, 2.6)
        } catch (_: Throwable) { 1.0 }
    }
    
    /**
     * Check if bot has reached Mega Brain status (post-PhD).
     */
    fun isMegaBrain(): Boolean {
        return getTotalTradesAcrossAllLayers() >= CurriculumLevel.MEGA_BRAIN_I.minTrades
    }
    
    /**
     * Get progress within current level (0-100%).
     * For Mega Brain levels, shows progress to next tier.
     */
    fun getLevelProgress(): Int {
        val totalTrades = getTotalTradesAcrossAllLayers()
        val currentLevel = getCurrentCurriculumLevel()
        
        // Find next level
        val nextLevel = CurriculumLevel.values()
            .filter { it.minTrades > currentLevel.minTrades }
            .minByOrNull { it.minTrades }
        
        return if (nextLevel != null) {
            val levelRange = nextLevel.minTrades - currentLevel.minTrades
            val progress = totalTrades - currentLevel.minTrades
            ((progress.toDouble() / levelRange) * 100).toInt().coerceIn(0, 100)
        } else {
            // V5.9.133 — At max named tier (ABSOLUTE). Never lock at 100%.
            // Progress shows a log-scaled "Beyond-N" counter that creeps up
            // forever; the bar never reaches the end.
            val beyond = totalTrades - currentLevel.minTrades
            val pct = (ln(1.0 + beyond.coerceAtLeast(0).toDouble()) * 5.0).toInt()
            pct.coerceIn(0, 99)  // NEVER 100 — there is no end.
        }
    }
    
    /**
     * Get "Mega Score" - total learning points with weight adjustment.
     * Pre-PhD: 1 point per trade
     * Post-PhD: 0.5 points per trade (but still accumulating!)
     */
    fun getMegaScore(): Double {
        val totalTrades = getTotalTradesAcrossAllLayers()
        return if (totalTrades <= CurriculumLevel.PHD.minTrades) {
            totalTrades.toDouble()
        } else {
            // PhD trades at full weight + remaining at half weight
            CurriculumLevel.PHD.minTrades + 
                (totalTrades - CurriculumLevel.PHD.minTrades) * 0.5
        }
    }
    
    /**
     * Get a motivational message based on current level.
     * Even at Singularity, emphasize continuous improvement.
     */
    fun getMotivationalMessage(): String {
        val level = getCurrentCurriculumLevel()
        val trades = getTotalTradesAcrossAllLayers()
        
        return when (level) {
            CurriculumLevel.FRESHMAN -> "Every trade is a lesson. Keep learning!"
            CurriculumLevel.SOPHOMORE -> "Patterns emerging. Stay curious."
            CurriculumLevel.JUNIOR -> "Statistical edge building. Trust the process."
            CurriculumLevel.SENIOR -> "Risk management mastering. Almost there."
            CurriculumLevel.MASTERS -> "Synthesizing insights. PhD incoming!"
            CurriculumLevel.PHD -> "Institutional grade achieved. But never stop learning..."
            CurriculumLevel.MEGA_BRAIN_I -> "Mega Brain activated! Markets always evolve."
            CurriculumLevel.MEGA_BRAIN_II -> "Neural pathways strengthening. Adaptation is key."
            CurriculumLevel.MEGA_BRAIN_III -> "Pattern recognition exceeding human limits."
            CurriculumLevel.QUANTUM_MIND -> "Operating on multiple probability dimensions."
            CurriculumLevel.NEURAL_APEX -> "Peak performance. But peaks can always be higher."
            CurriculumLevel.MARKET_ORACLE -> "Seeing patterns before they form. Stay humble."
            CurriculumLevel.ALPHA_ARCHITECT -> "Designing alpha. Markets are infinite teachers."
            CurriculumLevel.TRADING_GOD -> "Legendary status. Yet the market humbles all."
            CurriculumLevel.SINGULARITY -> "Transcended. But even singularities evolve."
            CurriculumLevel.VOID_WALKER -> "Walking the void between candles. ${trades} trades deep."
            CurriculumLevel.CHAOS_ENGINE -> "Chaos is not disorder. It is a higher order."
            CurriculumLevel.DARK_ORACLE -> "Seeing what others cannot. The dark patterns speak."
            CurriculumLevel.ENTROPY_LORD -> "Entropy is not the enemy. It is the fuel."
            CurriculumLevel.MARKET_WEAVER -> "Weaving reality from probability threads."
            CurriculumLevel.ALPHA_PREDATOR -> "The apex. Every market is your hunting ground."
            CurriculumLevel.PRIME_ARCHITECT -> "Building the architecture of alpha itself."
            CurriculumLevel.NEURAL_SOVEREIGN -> "Sovereign over ${trades} neural pathways."
            CurriculumLevel.OMEGA_MIND -> "The end is the beginning. Omega state achieved."
            CurriculumLevel.TRANSCENDENCE -> "Beyond. ${trades} trades woven into the fabric of markets."
            CurriculumLevel.ETERNAL -> "Eternal now. ${trades} trades, still one more to learn from."
            CurriculumLevel.COSMIC_MIND -> "Cosmic patterns resolved. The next candle is still a mystery."
            CurriculumLevel.GALACTIC_ORACLE -> "Galactic oracle. ${trades} trades and the edge keeps sharpening."
            CurriculumLevel.UNIVERSAL_WEAVER -> "Weaving universes of probability. No ceiling. No floor."
            CurriculumLevel.MULTIVERSAL -> "All timelines are training data now."
            CurriculumLevel.AXIOMATIC -> "Trading as axiom. Learning as breath."
            CurriculumLevel.PRIMORDIAL -> "Pre-market, pre-time. ${trades} trades encoded in origin."
            CurriculumLevel.ABSOLUTE -> "Absolute, yet still evolving. There is no 100%."
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LAYER PERFORMANCE TRACKING
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Performance metrics for each AI layer.
     */
    data class LayerPerformanceMetrics(
        val layerName: String,
        var totalOutcomesRecorded: Int = 0,
        var successfulPredictions: Int = 0,
        var lastRecordedTimestamp: Long = 0,
        var avgConfidenceOnWins: Double = 50.0,
        var avgConfidenceOnLosses: Double = 50.0,
        var learningVelocity: Double = 1.0,  // How fast this layer is improving
        var trustMultiplier: Double = 1.0,    // Meta-cognition trust score
        // V5.7.3: Additional fields for perps learning
        var totalSignals: Int = 0,
        var accurateSignals: Int = 0,
        var avgContribution: Double = 0.0,
        var totalContributions: Int = 0,
        var learningRate: Double = 0.01,
        var lastUpdate: Long = System.currentTimeMillis(),

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.138 — QUALITY-WEIGHTED LEARNING FIELDS
        // ───────────────────────────────────────────────────────────────────
        // The binary (successful/total) hit-rate treats a 2% scratch win the
        // same as a 400% moonshot and a -1% breakeven the same as a -50%
        // rug. That's why the dashboard was stuck near the raw session
        // win-rate despite the layers actually having very different edge.
        //
        // New fields below store PnL-weighted stats. Each trade contributes
        // a weight proportional to |pnlPct| (big winners/losers matter more)
        // and a hit score (1.0 for correct, 0.0 for wrong). The smoothed
        // "edge score" is then (weightedHits + α·½) / (weightSum + α), which
        // converges to the true quality-weighted hit rate with a neutral
        // Bayesian prior at α=5.
        // ═══════════════════════════════════════════════════════════════════
        var weightSum: Double = 0.0,       // Σ weight
        var weightedHits: Double = 0.0,    // Σ weight · hit
        var pnlSumPct: Double = 0.0,       // Σ pnlPct            (mean = pnlSumPct / n)
        var pnlSumSqPct: Double = 0.0,     // Σ pnlPct²           (for std / Sharpe)
        var pnlBestPct: Double = 0.0,      // running max         (best trade)
        var pnlWorstPct: Double = 0.0,     // running min         (worst trade)
    ) {
        val accuracy: Double get() = if (totalOutcomesRecorded > 0)
            (successfulPredictions.toDouble() / totalOutcomesRecorded) * 100 else 50.0

        val isLearning: Boolean get() =
            // V5.9.142 — a layer counts as "learning" if it's been touched
            // (outcome OR consulted) inside the last 24h. Previously we
            // required totalOutcomesRecorded > 0, so the 16 V5.9.123 layers
            // showed dormant until they happened to pick up a real-accuracy
            // hit (|score| > 2). On tight markets they'd all stay quiet
            // and 13/41 layers would appear broken on the UI.
            lastRecordedTimestamp > 0 &&
            System.currentTimeMillis() - lastRecordedTimestamp < 24 * 60 * 60 * 1000L

        // V5.9.138 — mean pnlPct per trade. Real economic edge, not hit rate.
        val expectancyPct: Double get() = if (totalOutcomesRecorded > 0)
            pnlSumPct / totalOutcomesRecorded else 0.0

        // V5.9.138 — rough per-trade Sharpe: mean / stddev. Higher is better.
        val sharpe: Double get() {
            val n = totalOutcomesRecorded
            if (n < 2) return 0.0
            val mean = pnlSumPct / n
            val variance = (pnlSumSqPct / n) - (mean * mean)
            val std = if (variance > 1e-9) kotlin.math.sqrt(variance) else 0.0
            return if (std > 1e-6) mean / std else 0.0
        }
    }
    
    private val layerPerformance = ConcurrentHashMap<String, LayerPerformanceMetrics>()

    // ─────────────────────────────────────────────────────────────────────────
    // V5.9.1274 — ASSET-CLASS-SCOPED LEARNING (the multi-asset keystone).
    //
    // The bot's own SENTIENT MIND diagnosed this: "zero lifetime trades on this
    // crypto(alt) brain, yet burdened by the ghosts of a thousand bad decisions
    // from my other, flailing parts." layerPerformance was keyed by bare
    // layerName, so a layer's accuracy was ONE global number blended across
    // memes / stocks / forex / crypto-alt. When the crypto universe switches on
    // it inherits the meme bootstrap poison instead of starting neutral.
    //
    // LayerLaneRegistry ALREADY specifies the "$layerName#$assetClass" key format
    // (e.g. "BehaviorAI#MEME") and a per-asset trust intent — the accuracy store
    // just never honoured it. We do now.
    //
    // Backward-compat & safety:
    //   • markLayerOutcome writes BOTH the scoped key AND the bare global key, so
    //     every existing reader keeps working and the global stays meaningful.
    //   • getLayerAccuracy(name, asset) reads the scoped bucket once it has enough
    //     samples, else falls back to the bare global (cold-start safe).
    //   • Persisted pre-1274 state lives under bare keys → still read as global
    //     fallback. No migration, no data loss.
    // ─────────────────────────────────────────────────────────────────────────

    /** Minimum scoped samples before we trust the per-asset bucket over global. */
    private const val SCOPED_MIN_SAMPLES = 8

    /** Classify an outcome into a coarse asset class for learning isolation. */
    fun assetClassOf(tradingMode: String?, mint: String?): String {
        val mode = (tradingMode ?: "").uppercase()
        val m = mint ?: ""
        return when {
            "FOREX" in mode || "FX" in mode -> "FOREX"
            "METAL" in mode -> "METAL"
            "COMM" in mode -> "COMMODITY"
            "PERP" in mode || "LEVERAGE" in mode -> "PERPS"
            "STOCK" in mode -> "STOCK"
            "ALT" in mode || "CRYPTO" in mode -> "ALT"
            m.length >= 32 -> "MEME"           // Solana mint address = meme
            else -> "MEME"                       // default universe today
        }
    }

    private fun scopedKey(layerName: String, assetClass: String): String =
        "$layerName#$assetClass"


    // V5.9.1152 — one-shot close-outcome guard.
    // Runtime 3118 showed the same settled trade being re-taught repeatedly
    // (AdaptiveLearning "Trade #209" + EducationAI update every tick) because
    // close/learning paths can be invoked more than once while a position is
    // being swept/reconciled and ALE's own key includes changing hold minutes.
    // Education is the central fanout; make it idempotent here so every learner
    // downstream sees each close outcome once.
    private val recentOutcomeKeys = ConcurrentHashMap<String, Long>()
    private const val OUTCOME_DEDUP_TTL_MS = 10 * 60 * 1000L

    private fun outcomeDedupKey(outcome: TradeOutcomeData): String {
        // V5.9.1154 — intentionally exclude drifting fields (pnl/hold mins).
        // They change while stale close paths replay the same position and were
        // the reason V5.9.1152 still allowed one trade to monopolize learning.
        if (outcome.positionId8491.isNotBlank()) return "${outcome.executionMode.lowercase()}:${outcome.positionId8491}"
        val entryBucket = if (outcome.entryTimeMs > 1_000_000_000_000L) outcome.entryTimeMs else 0L
        return "${entrySnapshotKey8491(outcome.mint, outcome.executionMode)}:$entryBucket"
    }

    private fun shouldProcessOutcomeOnce(outcome: TradeOutcomeData): Boolean {
        val now = System.currentTimeMillis()
        if (recentOutcomeKeys.size > 4096) {
            val cutoff = now - OUTCOME_DEDUP_TTL_MS
            recentOutcomeKeys.entries.removeIf { it.value < cutoff }
        }
        val key = outcomeDedupKey(outcome)
        val prev = recentOutcomeKeys.putIfAbsent(key, now)
        if (prev != null && now - prev < OUTCOME_DEDUP_TTL_MS) {
            ErrorLogger.debug(TAG, "⚡ EDUCATION_DEDUP skip ${outcome.symbol} pnl=${outcome.pnlPct.toInt()}% reason=${outcome.exitReason.take(40)}")
            return false
        }
        return true
    }

    // V5.9.846 — per-hold-bucket curriculum stats (FLASH/SCALP/SWING/HOLD/MARATHON).
    // Lets the curriculum grade hold-skill separately from pick-skill.
    private val curriculumHoldStats = ConcurrentHashMap<String, AtomicInteger>()
    private val curriculumHoldWins  = ConcurrentHashMap<String, AtomicInteger>()

    /** V5.9.846 — diagnostic snapshot of curriculum hold-bucket performance.
     *  Returns map of bucket → (totalCount, winCount, winRatePct). */
    fun getCurriculumHoldStats(): Map<String, Triple<Int, Int, Double>> {
        val out = mutableMapOf<String, Triple<Int, Int, Double>>()
        for ((bucket, cntRef) in curriculumHoldStats) {
            val total = cntRef.get()
            if (total <= 0) continue
            val wins = curriculumHoldWins[bucket]?.get() ?: 0
            val wrPct = if (total > 0) (wins.toDouble() / total) * 100.0 else 0.0
            out[bucket] = Triple(total, wins, wrPct)
        }
        return out
    }

    // V5.9.126 — REAL ACCURACY LEARNING
    // Capture per-layer entry scores keyed by mint. On trade close, correlate
    // the layer's entry-time prediction direction (sign of its score) with the
    // actual PnL sign. Layer gets a SUCCESS only when it correctly predicted
    // the direction; NEUTRAL scores (|score| ≤ 2) are skipped (no prediction).
    // This replaces the old "every layer succeeds on every win" fake learning.
    private data class EntryScoreSnapshot(
        val scores: Map<String, Int>,
        val timestamp: Long = System.currentTimeMillis(),
        // V5.9.357 — stash the actual CandidateSnapshot so trade-close hooks can
        // feed CapitalEfficiencyAI / TokenDNAClusteringAI / OperatorFingerprintAI
        // with the real entry-time features instead of bailing to "no data".
        val candidate: com.lifecyclebot.v3.scanner.CandidateSnapshot? = null,
        // V5.0.7403 — the market regime at the same moment (V5.0.9582: it lives on the snapshot it describes, so
        // one bound covers both; it was a second map keyed the same way with no bound at all).
        val regime: String? = null,
    )
    /** A present entry snapshot with no exact birth must not learn as a zero-minute launch. */
    internal fun exactEntryAge8527(candidate: com.lifecyclebot.v3.scanner.CandidateSnapshot?, outcomeAge: Double): Double? =
        if (candidate != null) candidate.exactAgeMinutes8527 else outcomeAge.takeIf { it.isFinite() && it >= 0.0 }

    internal fun entrySnapshotKey8491(mint: String, mode: String): String = "${mode.trim().lowercase()}:$mint"
    private fun outcomeSnapshotKey8491(outcome: TradeOutcomeData): String =
        if (outcome.positionId8491.isBlank()) entrySnapshotKey8491(outcome.mint, outcome.executionMode)
        else "${outcome.executionMode.trim().lowercase()}:position:${outcome.positionId8491}"

    internal fun outcomeEntryScores8491(outcome: TradeOutcomeData): Map<String, Int> =
        pendingEntryScores[outcomeSnapshotKey8491(outcome)]?.scores.orEmpty()
    private fun currentEntryMode8491(): String = if (com.lifecyclebot.engine.RuntimeModeAuthority.isLive()) "live" else "paper"
    // V5.0.9582 — every snapshot a held position, a buy being sealed or a close being learnt still needs, and no
    // others (see EntrySnapshotBook9582). The bound it replaces ("above 500 entries, drop what is 24 hours old")
    // never fired in a run on record, so every coin scored and never bought kept its row.
    private val pendingEntryScores = EntrySnapshotBook9582<EntryScoreSnapshot>()
    private val candidateComponents8521 = CandidateComponentBook8521()
    private const val REAL_ACCURACY_NEUTRAL_THRESHOLD = 0  // V5.9.344: 2→0. Even ±1 counts as a directional vote so layers converge off the 50% Bayesian prior instead of plateauing red.

    /** V5.0.9582 — pure: the (mode, mint) a per-mint snapshot key names; null for a per-position key. */
    internal fun mintOfSnapshotKey9582(key: String): Pair<String, String>? {
        val cut = key.indexOf(':')
        if (cut <= 0 || cut == key.length - 1) return null
        val rest = key.substring(cut + 1)
        return if (rest.startsWith("position:")) null else key.substring(0, cut) to rest
    }

    /**
     * V5.0.9582 — the bound on the entry snapshots and on the current-candidate components. A snapshot whose coin
     * has an open position in the same mode is kept however old it is; any other leaves once nothing has needed
     * it for 30 minutes; a candidate's components leave once no reader can be served them (45 seconds). Runs from
     * the scoring path once a minute and from the memory guard's trim. Returns the rows removed.
     */
    fun boundEntrySnapshots9582(nowMs: Long = System.currentTimeMillis()): Int {
        val dropped = pendingEntryScores.sweep(nowMs) { key ->
            val at = mintOfSnapshotKey9582(key)
            at != null && com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasOpenMint(at.second, at.first)
        }
        return dropped + candidateComponents8521.bound(nowMs)
    }

    /** V5.0.9582 — rows held now (the memory count reads these). */
    fun entrySnapshotCount9582(): Int = pendingEntryScores.size()
    fun componentCount9582(): Int = candidateComponents8521.size()

    /**
     * V5.9.126 — called by UnifiedScorer at entry time for every scored
     * candidate. Map: component name → integer score. Used at trade close to
     * compute real per-layer prediction accuracy.
     */
    fun recordEntryScores(mint: String, components: List<ScoreComponent>) {
        recordEntryScores(mint, components, null)
    }

    /** V5.9.357 — overload that also stashes the entry-time CandidateSnapshot so
     *  the trade-close path can dispatch to layers that need richer features
     *  (CapitalEfficiencyAI, TokenDNAClusteringAI, OperatorFingerprintAI). */
    fun recordEntryScores(
        mint: String,
        components: List<ScoreComponent>,
        candidate: com.lifecyclebot.v3.scanner.CandidateSnapshot?,
        executionMode: String = currentEntryMode8491(),
    ) {
        if (mint.isBlank() || components.isEmpty()) return
        val snapshotKey = entrySnapshotKey8491(mint, executionMode)
        val nowMs9582 = System.currentTimeMillis()
        if (pendingEntryScores.sweepDue(nowMs9582)) { try { boundEntrySnapshots9582(nowMs9582) } catch (_: Throwable) {} }
        val map = components.associate { normalizeLayerName(it.name) to it.value }
        // A held position freezes its entry-learning snapshot below, but must not
        // freeze the current features Cortex reads for later candidate decisions.
        candidateComponents8521.record(snapshotKey, map, System.currentTimeMillis(), mergeFresh = candidate == null)
        // V5.9.1272 — ENTRY-SNAPSHOT FREEZE (the silent learning-killer fix).
        // Tokens are re-scored every cycle while they sit in the watchlist AND
        // while a position is open. A bare overwrite here meant the snapshot
        // graded on close was the LAST re-score (different price/momentum/regime),
        // not the entry-time score — so every layer learned from corrupted labels
        // and converged to ~0.5 accuracy, collapsing the 52-layer scorer into an
        // unweighted noise-sum. Freeze the snapshot once a position is live:
        // grade the score that actually drove the BUY. Fail-open — if the registry
        // isn't reachable we keep the old overwrite behaviour (never break scoring).
        val positionOpen = try {
            // A PAPER position must not freeze the LIVE entry's V3 feature snapshot (nor vice versa).
            // The legacy registry is not mode-qualified; the canonical inventory is.
            val mode = executionMode
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasOpenMint(mint, mode)
        } catch (_: Throwable) { false }
        if (positionOpen && pendingEntryScores.containsKey(snapshotKey)) {
            // A live position already has its entry snapshot frozen — do not clobber it.
            return
        }
        // Specialist-only stamps augment the same fresh decision; they must not erase
        // the full V3 feature snapshot needed by close-time learners.
        val prior = pendingEntryScores[snapshotKey]?.takeIf {
            candidate == null && System.currentTimeMillis() - it.timestamp in 0L..30_000L
        }
        // V5.0.7403 — the regime is frozen with the scores; when it cannot be read the key keeps the one it had.
        val regime7403: String? = try { MarketRegimeAI.getCurrentRegime().name } catch (_: Throwable) {
            pendingEntryScores[snapshotKey]?.regime
        }
        pendingEntryScores.put(snapshotKey, EntryScoreSnapshot(
            scores = if (prior != null) prior.scores + map else map,
            candidate = candidate ?: prior?.candidate,
            regime = regime7403,
        ), nowMs9582)
    }

    /**
     * Current per-module V3 observations for Cortex. The position's immutable
     * entry scores remain in pendingEntryScores for close-time attribution.
     * Stale or future components abstain instead of becoming current votes.
     */
    fun peekEntryScores7895(mint: String, inputAtMs: Long = System.currentTimeMillis()): Map<String, Int>? =
        candidateComponents8521.read(entrySnapshotKey8491(mint, currentEntryMode8491()), inputAtMs)

    /** Captured by the existing immutable entry seal before a buy leaves the thread. */
    fun entryScoresJson8491(mint: String, mode: String): String {
        val snap = pendingEntryScores[entrySnapshotKey8491(mint, mode)] ?: return ""
        if (System.currentTimeMillis() - snap.timestamp !in 0L..10 * 60_000L) return ""
        return org.json.JSONObject(snap.scores as Map<*, *>).toString()
    }

    internal fun decodeEntryScores8491(raw: String): Map<String, Int> = try {
        val j = org.json.JSONObject(raw)
        j.keys().asSequence().mapNotNull { key ->
            val value = j.opt(key) as? Number ?: return@mapNotNull null
            val d = value.toDouble()
            if (!d.isFinite() || d != value.toInt().toDouble()) null else normalizeLayerName(key) to value.toInt()
        }.toMap()
    } catch (_: Exception) { emptyMap() }

    internal fun restoreSealedScores8491(outcome: TradeOutcomeData) {
        if (outcome.positionId8491.isBlank()) return
        val entry = com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.snapshot(outcome.positionId8491) ?: return
        if (entry.mint != outcome.mint || !entry.mode8090.equals(outcome.executionMode, true)) return
        val scores = decodeEntryScores8491(entry.educationScores8491)
        if (scores.isEmpty()) return // Older entries did not store components; never manufacture them.
        // A late settlement must not overwrite or consume the next position's pending votes.
        val key = outcomeSnapshotKey8491(outcome)
        val memory = pendingEntryScores[entrySnapshotKey8491(outcome.mint, outcome.executionMode)]
            ?.takeIf { entry.entryTimestampMs - it.timestamp in 0L..60_000L }
        val regime7403 = entry.entryMarketRegime.takeIf { it.isNotBlank() } ?: pendingEntryScores[key]?.regime
        pendingEntryScores.put(key, EntryScoreSnapshot(scores, entry.entryTimestampMs, memory?.candidate, regime7403), System.currentTimeMillis())
    }

    /** V5.9.140 — public wrapper so UnifiedScorer can normalise without making
     *  the private function public (keeps the when-expression internal). */
    fun normalizeComponentName(componentName: String): String = normalizeLayerName(componentName)

    /**
     * Canonical name used across scoring/diagnostics. Maps a component name
     * (as emitted by UnifiedScorer) to the REGISTERED_LAYERS key.
     */
    // V5.9.344 — expose the component→layer mapping so UnifiedScorer can
    // fetch per-layer accuracy for weighted scoring without duplicating the
    // translation table.
    fun componentNameToLayer(componentName: String): String = normalizeLayerName(componentName)

    private fun normalizeLayerName(componentName: String): String = when (componentName.lowercase()) {
        "entry"              -> "EntryAI"
        "momentum"           -> "MomentumPredictorAI"
        "liquidity"          -> "LiquidityDepthAI"
        // V5.0.6849 §TWO_LAYERS_SHARED_ONE_BUCKET — "volume" and "orderflow" both mapped
        // to "OrderFlowImbalanceAI". recordEntryScores builds a map via
        // components.associate { normalizeLayerName(it.name) to it.value }, so the later
        // "orderflow" entry silently OVERWROTE VolumeProfileAI's prediction. VolumeProfileAI
        // was therefore never graded, had no bucket of its own, and yet was still
        // trust-weighted and sign-flipped by OrderFlowImbalanceAI's statistics — one layer
        // being judged on another layer's accuracy.
        "volume"             -> "VolumeProfileAI"
        "holders"            -> "HolderSafetyAI"
        "narrative"          -> "NarrativeDetectorAI"
        "memory"             -> "TokenWinMemory"
        "regime"             -> "MarketRegimeAI"
        "time"               -> "TimeOptimizationAI"
        "copytrade"          -> "CopyTradeAI"
        "suppression"        -> "SuppressionAI"
        "feargreed"          -> "FearGreedAI"
        "social"             -> "SocialVelocityAI"
        "volatility"         -> "VolatilityRegimeAI"
        "orderflow"          -> "OrderFlowImbalanceAI"
        "smartmoney"         -> "SmartMoneyDivergenceAI"
        "holdtime"           -> "HoldTimeOptimizerAI"
        "liquiditycycle"     -> "LiquidityCycleAI"
        "collective_ai"      -> "CollectiveIntelligenceAI"
        "metacognition"      -> "MetaCognitionAI"
        "behavior"           -> "BehaviorLearning"
        "insider_tracker"    -> "InsiderTrackerAI"
        // V5.0.4303 — Harvard Headmaster alias closure. Dedicated meme lanes
        // were calling applyMuteBoost with route labels such as SHITCOIN_TRADER
        // and SHITCOIN_EXPRESS, while outcome learning is stored under the
        // registered layer names below. Without these aliases, the headmaster
        // returned NORMAL forever and the loop did not close for those lanes.
        "shitcoin_trader"    -> "ShitCoinTraderAI"
        "shitcoin"           -> "ShitCoinTraderAI"
        "shitcoin_express"   -> "ShitCoinExpress"
        "express"            -> "ShitCoinExpress"
        "moonshot"           -> "MoonshotTraderAI"
        "bluechip"           -> "BlueChipTraderAI"
        "blue_chip"          -> "BlueChipTraderAI"
        "quality"            -> "QualityTraderAI"
        "quality_trader"     -> "QualityTraderAI"
        "project_sniper"     -> "ProjectSniperAI"
        "sniper"             -> "ProjectSniperAI"
        "dip_hunter"         -> "DipHunterAI"
        "diphunter"          -> "DipHunterAI"
        "cashgen"            -> "CashGenerationAI"
        "treasury"           -> "CashGenerationAI"
        "approval_memory"    -> "EducationSubLayerAI"
        else -> componentName  // V5.9.123 layers already use their class name
    }

    /**
     * V5.9.126 — compute real per-layer success for a closed trade.
     * Called from recordTradeOutcomeAcrossAllLayers AFTER the legacy
     * hooks so dedicated recordOutcome() paths still run as before.
     * For each layer in REGISTERED_LAYERS that has an entry score:
     *   - bullish score (>= +3) + win  → success
     *   - bullish score (>= +3) + loss → failure
     *   - bearish score (<= -3) + loss → success (correctly bearish)
     *   - bearish score (<= -3) + win  → failure (missed the rip)
     *   - neutral (|score|<=2)          → skip (no prediction)
     *
     * Returns count of layers whose real accuracy was updated.
     */
    private fun applyRealAccuracyLearning(outcome: TradeOutcomeData): Int {
        // V5.9.210 — UNIVERSAL LAYER LEARNING (fixes "all red at 500 trades")
        //
        // ROOT CAUSE: During bootstrap bypass (<40% progress) the 16 V5.9.123
        // layers (CorrelationHedge, MEV, Stablecoin, etc.) are not scored by
        // UnifiedScorer, so they never appear in pendingEntryScores. The old
        // implementation returned early on pendingEntryScores.remove()==null,
        // meaning those 16 layers NEVER got accuracy updates — ever. They kept
        // their Bayesian prior of 0.5 forever and appeared "dormant/red" on the
        // dashboard even after thousands of trades.
        //
        // Iterate every registered layer, but only credit layers that actually
        // emitted an entry-time observation in the matching asset lane.
        //   • Layer had a real opinion (|score| > threshold)  → directional accuracy
        // An absent or wrong-lane layer remains visibly dormant. Painting its
        // timestamp green without a prediction concealed broken wiring.

        val snap = pendingEntryScores.remove(outcomeSnapshotKey8491(outcome))
        val snappedScores: Map<String, Int> = snap?.scores ?: emptyMap()
        var updated = 0

        // V5.9.307: SCRATCH = NEUTRAL OUTCOME (was poisoning every layer's accuracy).
        // Pre-V5.9.190 era only updated layer accuracy on clear wins (>=1%) or clear
        // losses (<=-1%). When scratches (between -1% and +1%) flooded the bot
        // with 84% noise, the V5.9.190 'isWin >= 1%' contract caused every bullish
        // layer to be marked WRONG on every scratch — dragging directional accuracy
        // to 2-4% (well below random chance) and inverting expectancy. This is the
        // 'base44 changed what we had' regression the user has been reporting.
        // We now skip accuracy updates entirely on scratch trades and only mark
        // clear directional outcomes. Layers stay green and learn real signal.
        // V5.9.342 — Align scratch band back to markLayerOutcome's own
        // ±1% guard (was temporarily tightened in V5.9.341 but neutralized
        // by the inner guard anyway). Keeps accuracy-update semantics
        // consistent with every other callsite.
        val isScratchOutcome = outcome.pnlPct > -1.0 && outcome.pnlPct < 1.0

        REGISTERED_LAYERS.forEach { layerName ->
            try {
                // V5.9.414 — LANE GATING. Single-purpose layers (FundingRate
                // for perps, NewsShock for stocks, MEV for memes, etc.) only
                // learn ACCURACY from trades in their lane. GENERIC /
                // multi-lane layers (BehaviorLearning, MetaCognition,
                // FluidLearning, EdgeLearning, MarketRegime, etc.) keep
                // seeing every trade.
                //
                // V5.9.440 — but we STILL touch lastRecordedTimestamp so the
                // outer-ring lane-specific layers don't render as "dormant"
                // on the Neural Network view when the current session is
                // heavy in another lane. User report: "why is the outside
                // rings still blank? surely they see data?" Previous
                // return@forEach skipped the activity-touch as well.
                val laneMatches = LayerLaneRegistry.shouldLearn(layerName, outcome.tradingMode)
                if (!laneMatches) {
                    return@forEach
                }
                val score = snappedScores[layerName] ?: return@forEach
                if (abs(score) > REAL_ACCURACY_NEUTRAL_THRESHOLD && !isScratchOutcome) {
                    // Layer had a real directional opinion AND outcome was decisive — score it
                    val predictedBullish = score > 0
                    val wasCorrect = (predictedBullish && outcome.isWin) ||
                                     (!predictedBullish && !outcome.isWin)
                    markLayerOutcome(layerName, wasSuccess = wasCorrect, pnlPct = outcome.pnlPct,
                        isShadowTrade = outcome.isShadowTrade,
                        assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
                    updated++
                } else {
                    // Layer was neutral, OR outcome was a scratch — keep alive without poisoning expectancy.
                    val m = layerPerformance.getOrPut(layerName) { LayerPerformanceMetrics(layerName) }
                    m.lastRecordedTimestamp = System.currentTimeMillis()
                }
            } catch (_: Exception) {}
        }
        return updated
    }
    
    // Track all AI layers that should be learning
    private val REGISTERED_LAYERS = listOf(
        "HoldTimeOptimizerAI",
        "MomentumPredictorAI",
        "NarrativeDetectorAI",
        "TimeOptimizationAI",
        "LiquidityDepthAI",
        "WhaleTrackerAI",
        "MarketRegimeAI",
        "AdaptiveLearningEngine",
        "EdgeLearning",
        "TokenWinMemory",
        "BehaviorLearning",
        "MetaCognitionAI",
        "FluidLearningAI",
        "CollectiveIntelligenceAI",
        "VolatilityRegimeAI",
        "OrderFlowImbalanceAI",
        // V5.0.6849 — registered so the "volume" component now has a bucket of its own.
        // Grading iterates REGISTERED_LAYERS, so re-pointing normalizeLayerName without
        // this entry would have moved VolumeProfileAI from mis-graded to ungraded.
        "VolumeProfileAI",
        "SmartMoneyDivergenceAI",
        "LiquidityCycleAI",
        "FearGreedAI",
        "DipHunterAI",
        "SellOptimizationAI",
        "CashGenerationAI",
        "ShitCoinTraderAI",
        "BlueChipTraderAI",
        "MoonshotTraderAI",
        // V5.9.124 — 16 new AI layers from V5.9.123 + ReflexAI + AITrustNetwork
        "CorrelationHedgeAI",
        "LiquidityExitPathAI",
        "MEVDetectionAI",
        "StablecoinFlowAI",
        "OperatorFingerprintAI",
        "SessionEdgeAI",
        "ExecutionCostPredictorAI",
        "DrawdownCircuitAI",
        "CapitalEfficiencyAI",
        "TokenDNAClusteringAI",
        "PeerAlphaVerificationAI",
        "NewsShockAI",
        "FundingRateAwarenessAI",
        "OrderbookImbalancePulseAI",
        "AITrustNetworkAI",
        "ReflexAI",
        // V5.9.461 — aligning EducationSubLayerAI registry with the
        // BrainNetworkView UI registry AND the PerpsLearningBridge default
        // lane lists, so every tracked layer gets maturity telemetry +
        // outcome recording + UI activation visibility. These seven were
        // already tracked by the Bridge but missing from this registry, so
        // they were silent in the maturity UI despite firing real signals.
        "BehaviorAI",
        "SocialVelocityAI",
        "UltraFastRugDetectorAI",
        "RegimeTransitionAI",
        "EducationSubLayerAI",
        "QualityTraderAI",
        "ProjectSniperAI",
        "ShitCoinExpress",
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // UNIFIED OUTCOME DISPATCH (THE MASTER LEARNING COORDINATOR)
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * V5.9.388 — slim update path for sub-trader / market-class trades.
     * Only updates the sub-trader's OWN layer metrics (so QualityTraderAI
     * learns from its own closes, ShitCoinTraderAI from its own, etc.) and
     * the cross-asset MetaCognition / Personality accumulators. Does NOT
     * drive the 41-layer meme brain, which must stay pure-meme.
     */
    internal fun memeOutcomeOwner(lane: String): String = when (val owner = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)) {
        "SHITCOIN", "BLUECHIP", "QUALITY", "DIP_HUNTER", "MANIPULATED", "EXPRESS", "PROJECT_SNIPER",
        "TREASURY", "CASHGEN", "CORE", "CYCLIC" -> owner
        else -> if (owner.startsWith("MOONSHOT")) "MOONSHOT" else "MEME"
    }

    private fun recordTradeOutcomeForSubTrader(outcome: TradeOutcomeData) {
        // V5.9.495z21 — same gate as the meme-base fan-out. Sub-trader layers
        // (ShitCoin/Quality/BlueChip/Moonshot/CashGen + PerpsLearningBridge
        // asset lanes) must not be trained when the target token never
        // actually landed in the wallet.
        if (!com.lifecyclebot.engine.execution.ExecutionStatusRegistry.shouldTrainStrategy(outcome.mint)) {
            return
        }
        val src = outcome.traderSource.uppercase()
        val selfLayer = when (src) {
            "SHITCOIN"                                         -> "ShitCoinTraderAI"
            "SHITCOIN_EXPRESS", "SHITCOINEXPRESS", "EXPRESS" -> "ShitCoinExpress"
            "QUALITY"                                         -> "QualityTraderAI"
            "BLUECHIP", "BLUE_CHIP"                           -> "BlueChipTraderAI"
            "MOONSHOT"                                        -> "MoonshotTraderAI"
            "TREASURY", "CASHGEN", "CASH_GENERATION", "CORE", "CYCLIC" -> "CashGenerationAI"
            "PROJECT_SNIPER" -> "ProjectSniperAI"
            "DIP_HUNTER" -> "DipHunterAI"
            "MANIPULATED" -> "ManipulatedTraderAI"
            else                                              -> null
        }
        if (selfLayer != null) {
            try { markLayerOutcome(selfLayer, outcome.isWin, outcome.pnlPct) } catch (_: Exception) {}
        }
        // Route the outcome into the per-asset learning lane. Meme lane is
        // NOT touched (that's the whole point of this gate).
        try {
            com.lifecyclebot.perps.PerpsLearningBridge.learnFromAssetTrade(
                asset = when (src) {
                    "MEME", "SHITCOIN", "SHITCOIN_EXPRESS", "SHITCOINEXPRESS",
                    "QUALITY", "BLUECHIP", "BLUE_CHIP", "MOONSHOT",
                    "TREASURY", "CASHGEN", "CASH_GENERATION" ->
                        com.lifecyclebot.perps.PerpsLearningBridge.AssetClass.MEME
                    "PERPS" -> com.lifecyclebot.perps.PerpsLearningBridge.AssetClass.PERPS
                    "STOCK", "STOCKS", "TOKENIZED_STOCK" ->
                        com.lifecyclebot.perps.PerpsLearningBridge.AssetClass.STOCK
                    "FOREX", "FX" -> com.lifecyclebot.perps.PerpsLearningBridge.AssetClass.FOREX
                    "METAL", "METALS" -> com.lifecyclebot.perps.PerpsLearningBridge.AssetClass.METAL
                    "COMMODITY", "COMMODITIES" ->
                        com.lifecyclebot.perps.PerpsLearningBridge.AssetClass.COMMODITY
                    else -> com.lifecyclebot.perps.PerpsLearningBridge.AssetClass.MEME
                },
                contributingLayers = if (selfLayer != null) listOf(selfLayer) else emptyList(),
                isWin = outcome.isWin,
                pnlPct = outcome.pnlPct,
                symbol = outcome.symbol,
            )
        } catch (_: Exception) {}
    }

    /**
     * Master learning function - dispatches trade outcome to ALL learning layers.
     * 
     * This ensures NO layer is ever skipped and ALL layers learn from EVERY trade.
     * 
     * @param outcome Complete trade outcome data
     */
    fun recordTradeOutcomeAcrossAllLayers(outcome: TradeOutcomeData) {
        val eduPnlVerdict4505 = try {
            LearningPnlSanitizer.inspectPct(
                pnlPct = outcome.pnlPct,
                context = "EducationSubLayerAI.firehose4505/${outcome.tradingMode.take(24)}/${outcome.exitReason.take(32)}",
                sol = outcome.entryCostSol.takeIf { it.isFinite() && it > 0.0 },
                pnlSol = outcome.pnlSol.takeIf { it.isFinite() },
            )
        } catch (_: Throwable) { LearningPnlSanitizer.Verdict(true, outcome.pnlPct) }
        if (!eduPnlVerdict4505.ok) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EDUCATION_FIREHOSE_QUARANTINED_4505") } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("EDUCATION_FIREHOSE_QUARANTINED_4505", "mint=${outcome.mint.take(10)} mode=${outcome.tradingMode} reason=${eduPnlVerdict4505.reason} pnlPct=${outcome.pnlPct} pnlSol=${outcome.pnlSol} entryCost=${outcome.entryCostSol}") } catch (_: Throwable) {}
            return
        }
        val startTime = System.currentTimeMillis()
        var layersUpdated = 0
        val errors = mutableListOf<String>()

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.495z21 — STRATEGY TRAINING GATE.
        //
        // If the execution pipeline stamped this mint as a partial-bridge
        // failure / output-mismatch / recovery event, strategy layers
        // (EntryAI / MomentumAI / NarrativeAI / 41 meme-brain layers) must
        // NOT be punished: we never actually bought the target token, so
        // any pnl/"outcome" here is a phantom from route/bridge/execution
        // failure, not a strategy mistake. Route layer metrics
        // (bridgesExecuted / bridgesFailed in UniversalBridgeEngine) DO
        // accumulate unconditionally — that's the "route/bridge/execution
        // layers always learn" side of the ledger.
        // Unstamped mints (legacy path) fall through to the normal pipeline.
        // ═══════════════════════════════════════════════════════════════════
        if (!com.lifecyclebot.engine.execution.ExecutionStatusRegistry.shouldTrainStrategy(outcome.mint)) {
            com.lifecyclebot.engine.ErrorLogger.debug(
                "EducationSubLayerAI",
                "🛡 z21 gate — skipping strategy-layer training for ${outcome.mint.take(8)}… " +
                "(execution status=${com.lifecyclebot.engine.execution.ExecutionStatusRegistry.get(outcome.mint)})",
            )
            return
        }
        // V5.0.9771 §A_PRETEND_TRADE_GRADES_NO_LIVE_LAYER (R244) — a refused coin's shadow outcome was graded into every layer's
        // accuracy, which UnifiedScorer reads to weigh a LIVE coin. Its own record stays with ShadowLearningEngine; only the
        // bot's own positions teach these layers. It returns before the dedupe key, so it cannot use up a real close's turn.
        if (outcome.isShadowTrade) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHADOW_OUTCOME_NOT_TAUGHT_9771") } catch (_: Throwable) {}
            return
        }
        // Claim dedupe only after economic validation and trainability gates.
        // Previously a quarantined/route-failure callback consumed the key and
        // suppressed the later valid canonical settlement for the same entry.
        if (!shouldProcessOutcomeOnce(outcome)) return

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.388 — ASSET-CLASS ROUTING GATE (FIX A).
        //
        // Until now every close (meme / shitcoin / quality / bluechip /
        // moonshot / treasury / perps / stocks / forex / metals /
        // commodities) fan-out fed the same 41 meme-brain layers. Layers
        // trained on 15-min meme flips were being graded on 12-hour
        // BlueChip holds — gradients pulled in 7 directions, accuracy
        // stuck at ~25%, top-layer ranking contaminated.
        //
        // Now: only traderSource=="MEME" (pure meme base — not sub-traders)
        // drives the full 41-layer meme-brain update. Sub-trader and
        // market-class trades route through a slim sub-trader update path
        // (see recordTradeOutcomeForSubTrader below) that only touches
        // per-layer counters on the sub-trader's OWN layer + asset-specific
        // accumulators. Personality / Copilot / Behavior routing is
        // handled upstream via recordTradeForAsset.
        // ═══════════════════════════════════════════════════════════════════
        val src = outcome.traderSource.uppercase()
        val isMemeBase = src == "MEME" || src.isBlank()
        if (!isMemeBase) {
            try { recordTradeOutcomeForSubTrader(outcome) } catch (_: Exception) {}
            return
        }
        // Reuse this position's sealed entry votes after a process restart or a later re-score.
        // Matching is by position, mint and account mode, never by the latest mint classification.
        try { restoreSealedScores8491(outcome) } catch (_: Throwable) {}

        // ═══════════════════════════════════════════════════════════════════
        // PHASE 1: Core Learning Layers (Critical) — MEME BASE ONLY
        // ═══════════════════════════════════════════════════════════════════
        
        // HoldTimeOptimizerAI - Learn optimal hold durations
        try {
            HoldTimeOptimizerAI.recordOutcome(
                mint = outcome.mint,
                actualHoldMinutes = outcome.holdTimeMinutes.toInt(),
                pnlPct = outcome.pnlPct,
                setupQuality = outcome.setupQuality
            )
            markLayerOutcome("HoldTimeOptimizerAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("HoldTimeAI: ${e.message}") }
        
        // MetaCognitionAI - Meta-learning about layer accuracy
        try {
            MetaCognitionAI.recordTradeOutcome(
                mint = outcome.mint,
                symbol = outcome.symbol,
                pnlPct = outcome.pnlPct,
                holdTimeMs = outcome.holdTimeMinutes.toLong() * 60_000,
                exitReason = outcome.exitReason,
                positionId8535 = outcome.positionId8491, mode8535 = outcome.executionMode,   // V5.0.8535 §C03
            )
            markLayerOutcome("MetaCognitionAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("MetaCognitionAI: ${e.message}") }
        
        // FluidLearningAI - V5.9.320: DO NOT call FluidLearningAI.recordTrade() here.
        // Each trader (ShitCoin, Moonshot, BlueChip, Quality) already calls
        // FluidLearningAI.recordPaperTrade() / recordLiveTrade() directly with
        // the correct isWin=pnlPct>=1.0 threshold BEFORE calling recordSimpleTradeOutcome().
        // Calling it again here was double-counting every trade — inflating session
        // trade count 2x and corrupting the learning phase/maturity signal.
        // We still track Education's own layer record for FluidLearning accuracy.
        try {
            markLayerOutcome("FluidLearningAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("FluidLearningAI: ${e.message}") }
        
        // AdaptiveLearningEngine has one learning owner: the finalized whole-position bus ->
        // onCanonicalTerminal8527, using the sealed entry witness and stable position identity.
        // Education's old second write used 0/50 proxy fields and a different key, so a
        // single position could train twice with contradictory features. Keep only this
        // dashboard's layer accounting; never re-train or synthesize a fallback lesson.
        try {
            val adaptiveEnvironment7803 = when {
                outcome.executionMode.contains("PAPER", ignoreCase = true) -> com.lifecyclebot.engine.TradeEnvironment.PAPER
                outcome.executionMode.contains("SHADOW", ignoreCase = true) || outcome.isShadowTrade -> com.lifecyclebot.engine.TradeEnvironment.SHADOW
                else -> com.lifecyclebot.engine.TradeEnvironment.LIVE
            }
            markLayerOutcome("AdaptiveLearningEngine", outcome.isWin, outcome.pnlPct, isShadowTrade = adaptiveEnvironment7803 != com.lifecyclebot.engine.TradeEnvironment.LIVE, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("AdaptiveLearning: ${e.message}") }
        
        // ═══════════════════════════════════════════════════════════════════
        // PHASE 2: Market Analysis Layers
        // ═══════════════════════════════════════════════════════════════════
        
        // MomentumPredictorAI
        try {
            MomentumPredictorAI.recordOutcome(outcome.mint, outcome.pnlPct, outcome.maxGainPct)
            markLayerOutcome("MomentumPredictorAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("MomentumAI: ${e.message}") }
        
        // NarrativeDetectorAI
        try {
            NarrativeDetectorAI.recordOutcome(outcome.symbol, outcome.tokenName, outcome.pnlPct)
            markLayerOutcome("NarrativeDetectorAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("NarrativeAI: ${e.message}") }
        
        // TimeOptimizationAI
        try {
            if (outcome.entryTimeMs > 0L) {
                TimeOptimizationAI.recordOutcome(outcome.pnlPct, outcome.entryTimeMs)
            }
            markLayerOutcome("TimeOptimizationAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("TimeOptAI: ${e.message}") }
        
        // LiquidityDepthAI
        try {
            LiquidityDepthAI.recordOutcome(outcome.mint, outcome.pnlPct, outcome.isWin)
            markLayerOutcome("LiquidityDepthAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("LiquidityAI: ${e.message}") }
        
        // WhaleTrackerAI
        try {
            WhaleTrackerAI.recordSignalOutcome(outcome.mint, outcome.isWin, outcome.pnlPct)
            markLayerOutcome("WhaleTrackerAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("WhaleAI: ${e.message}") }
        
        // MarketRegimeAI
        try {
            // V5.0.9582 — read from the entry snapshot, which applyRealAccuracyLearning removes later in this close.
            val entryRegime7403 = pendingEntryScores[outcomeSnapshotKey8491(outcome)]?.regime
            MarketRegimeAI.recordTradeOutcome(outcome.pnlPct, entryRegime7403)
            markLayerOutcome("MarketRegimeAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("RegimeAI: ${e.message}") }
        
        // ═══════════════════════════════════════════════════════════════════
        // PHASE 3: Memory & Edge Layers
        // ═══════════════════════════════════════════════════════════════════
        
        // TokenWinMemory
        try {
            TokenWinMemory.recordTradeOutcome(
                mint = outcome.mint,
                symbol = outcome.symbol,
                name = outcome.tokenName,
                pnlPercent = outcome.pnlPct,
                peakPnl = outcome.maxGainPct,
                entryMcap = outcome.entryMcapUsd,
                exitMcap = outcome.exitMcapUsd,
                entryLiquidity = outcome.liquidityUsd,
                holdTimeMinutes = outcome.holdTimeMinutes.toInt(),
                buyPercent = outcome.buyRatioPct,
                source = outcome.discoverySource,
                phase = outcome.entryPhase,
                mode = outcome.executionMode,
                proofState = outcome.proofState,
            )
            markLayerOutcome("TokenWinMemory", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("TokenMemory: ${e.message}") }
        
        // EdgeLearning
        try {
            // EdgeLearning uses learnFromOutcome with a snapshot
            // For now, skip direct integration - it learns via different pathway
            markLayerOutcome("EdgeLearning", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("EdgeLearning: ${e.message}") }
        
        // BehaviorLearning
        try {
            // BehaviorLearning uses recordTrade with a pattern
            // For now, skip direct integration - it learns via different pathway
            markLayerOutcome("BehaviorLearning", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("BehaviorAI: ${e.message}") }
        
        // ═══════════════════════════════════════════════════════════════════
        // PHASE 4: Trading Mode Layers (V5.2.10 - Previously Missing!)
        // ═══════════════════════════════════════════════════════════════════
        
        // MoonshotTraderAI
        try {
            // MoonshotTraderAI tracks via its own position management
            markLayerOutcome("MoonshotTraderAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("MoonshotAI: ${e.message}") }
        
        // ShitCoinTraderAI
        try {
            markLayerOutcome("ShitCoinTraderAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("ShitCoinAI: ${e.message}") }
        
        // CashGenerationAI (Treasury)
        try {
            markLayerOutcome("CashGenerationAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("CashGenAI: ${e.message}") }
        
        // BlueChipTraderAI
        try {
            markLayerOutcome("BlueChipTraderAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("BlueChipAI: ${e.message}") }
        
        // ═══════════════════════════════════════════════════════════════════
        // PHASE 5: Advanced Analytics Layers (V5.2.10 - Previously Missing!)
        // ═══════════════════════════════════════════════════════════════════
        
        // VolatilityRegimeAI
        try {
            markLayerOutcome("VolatilityRegimeAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("VolatilityAI: ${e.message}") }
        
        // OrderFlowImbalanceAI
        try {
            markLayerOutcome("OrderFlowImbalanceAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("OrderFlowAI: ${e.message}") }
        
        // SmartMoneyDivergenceAI
        try {
            markLayerOutcome("SmartMoneyDivergenceAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("SmartMoneyAI: ${e.message}") }
        
        // LiquidityCycleAI
        try {
            markLayerOutcome("LiquidityCycleAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("LiqCycleAI: ${e.message}") }
        
        // FearGreedAI
        try {
            markLayerOutcome("FearGreedAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("FearGreedAI: ${e.message}") }
        
        // DipHunterAI
        try {
            markLayerOutcome("DipHunterAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("DipHunterAI: ${e.message}") }
        
        // SellOptimizationAI
        try {
            markLayerOutcome("SellOptimizationAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("SellOptAI: ${e.message}") }
        
        // CollectiveIntelligenceAI
        try {
            markLayerOutcome("CollectiveIntelligenceAI", outcome.isWin, outcome.pnlPct, isShadowTrade = outcome.isShadowTrade, assetClass = assetClassOf(outcome.tradingMode, outcome.mint))
            layersUpdated++
        } catch (e: Exception) { errors.add("CollectiveAI: ${e.message}") }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.342 — OUTER-RING LEARN HOOKS (revised from V5.9.341)
        //
        // V5.9.341 bug: we were explicitly calling markLayerOutcome() for
        // 16 outer-ring layers here, AFTER applyRealAccuracyLearning (below)
        // already correlates each shadow-run layer's entry score with
        // directional outcome. That double-dispatched every trade for the
        // 14 score()-capable outer-ring layers AND fed the duplicate call a
        // wrong `wasSuccess` (overall bot isWin, not per-layer direction),
        // corrupting smoothedAccuracy so the Main UI / Neural Network view
        // showed weird numbers.
        //
        // Fix: let applyRealAccuracyLearning do its job for every layer
        // present in pendingEntryScores (now all 14 shadow-run outer-ring
        // layers thanks to V5.9.341 Phase X.1). Only AITrustNetworkAI keeps
        // its native internal recordTradeOutcome(layerScores, won) — that's
        // a different state mechanism (trust weights), not the accuracy
        // tracker, so it doesn't double-count.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val pending = pendingEntryScores[outcomeSnapshotKey8491(outcome)]
            if (pending != null) {
                AITrustNetworkAI.recordTradeOutcome(pending.scores, outcome.isWin)
            }
        } catch (_: Exception) {}

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.357 — REAL FEEDER WIRING for previously-orphaned outer-ring
        // layers. Each layer's score() bailed to 0 forever because nothing in
        // the codebase ever called its recordOutcome(). Now we feed them with
        // the actual entry-time CandidateSnapshot (stashed in V5.9.357) plus
        // TradeOutcomeData so they can finally accumulate real history and
        // produce real votes. Each call is fail-soft and only fires on
        // decisive outcomes (|pnl|≥1%) so scratches don't poison priors.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val pending = pendingEntryScores[outcomeSnapshotKey8491(outcome)]
            val cand = pending?.candidate
            val decisive = outcome.pnlPct >= 1.0 || outcome.pnlPct <= -1.0
            if (decisive) {
                // CapitalEfficiencyAI: PnL/SOL-hour by age band. We pass
                // sizeSol=1.0 so the metric reduces to per-hour pct return,
                // which is still a valid ranking signal across all trades.
                try {
                    val holdHours = (outcome.holdTimeMinutes / 60.0).coerceAtLeast(0.05)
                    exactEntryAge8527(cand, outcome.tokenAgeMinutes)?.let { exactAge ->
                        CapitalEfficiencyAI.recordOutcome(
                            ageBandMinutes = exactAge,
                            pnlPct = outcome.pnlPct,
                            sizeSol = 1.0,
                            holdHours = holdHours,
                        )
                    }
                } catch (_: Exception) {}

                // TokenDNAClusteringAI: needs the entry-time CandidateSnapshot
                // V5.9.414 — meme-only layer, gate by lane.
                if (cand != null && LayerLaneRegistry.shouldLearn("TokenDNAClusteringAI", outcome.tradingMode)) {
                    try { TokenDNAClusteringAI.recordOutcome(cand, outcome.isWin) } catch (_: Exception) {}
                }

                // OperatorFingerprintAI: creator from CandidateSnapshot.extra OR
                // fallback to DataOrchestrator's tokenDevWallets registry.
                // V5.9.414 — meme-only layer, gate by lane.
                // V5.9.446 — also fall back to mint-prefix proxy so the layer
                // learns even when neither scanner nor OperatorRegistry knows
                // the deployer. Matches the proxy used in OperatorFingerprintAI.score.
                if (LayerLaneRegistry.shouldLearn("OperatorFingerprintAI", outcome.tradingMode)) {
                    try {
                        val creator = cand?.extraString("creator")?.takeIf { it.isNotBlank() }
                            ?: com.lifecyclebot.engine.OperatorRegistry.getDevWallet(outcome.mint)
                            ?: outcome.mint.takeIf { it.length >= 8 }?.take(8)
                        if (!creator.isNullOrBlank()) {
                            OperatorFingerprintAI.recordOutcome(creator, outcome.isWin)
                        }
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}

        // ═══════════════════════════════════════════════════════════════════
        // PHASE 6a: V5.9.210 — ALL 41 registered layers stay alive.
        // applyRealAccuracyLearning (called below) now handles universal
        // accuracy + activity-touch for every layer including these 16.
        // This block is intentionally a no-op now — the real work happens
        // in applyRealAccuracyLearning. Kept for structural clarity.
        // ═══════════════════════════════════════════════════════════════════
        // (universal learning handled by applyRealAccuracyLearning below)

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.126 — REAL PER-LAYER ACCURACY LEARNING
        // Correlate each scored layer's entry-time direction (sign of score)
        // with the actual PnL sign. Only layers that made a prediction
        // (|score| > 2) get their accuracy updated. Runs AFTER legacy hooks
        // so dedicated recordOutcome() paths still execute unchanged.
        // ═══════════════════════════════════════════════════════════════════
        // V5.9.139 — analyse approval-pattern BEFORE applyRealAccuracy
        // consumes pendingEntryScores. Otherwise the snapshot is gone and
        // the approval learner silently sees nothing.
        analyzeLayerCorrelations(outcome)

        // V5.9.339: Capture entry scores BEFORE applyRealAccuracyLearning removes them
        // pendingEntryScores.remove() happens inside applyRealAccuracyLearning — must read first
        try {
            if (BootstrapAdaptiveEngine.isBootstrapActive()) {
                val pending = pendingEntryScores[outcomeSnapshotKey8491(outcome)]
                val layerScores: Map<String, Int> = pending?.scores?.mapKeys { it.key.lowercase() } ?: emptyMap()
                if (layerScores.isNotEmpty()) {
                    BootstrapAdaptiveEngine.recordTradeOutcome(layerScores, outcome.isWin)
                }
            }
        } catch (_: Exception) {}

        val realUpdates = applyRealAccuracyLearning(outcome)
        if (realUpdates > 0) {
            ErrorLogger.info(TAG, "🎯 REAL ACCURACY: ${outcome.symbol} — ${realUpdates} layers updated from entry-score correlation")
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // PHASE 6: Cross-Layer Learning (Harvard Brain Magic)
        // ═══════════════════════════════════════════════════════════════════
        
        // (approval-pattern analysis already ran above — see V5.9.139 note)
        
        // Update curriculum progress
        updateCurriculumProgress()
        
        val elapsed = System.currentTimeMillis() - startTime
        val level = getCurrentCurriculumLevel()
        
        val statusEmoji = if (outcome.isWin) "✅" else "❌"
        ErrorLogger.info(TAG, "$statusEmoji ${level.icon} EDUCATION UPDATE: ${outcome.symbol} | " +
            "${outcome.pnlPct.toInt()}% | $layersUpdated/${REGISTERED_LAYERS.size} layers taught | " +
            "${elapsed}ms | Level: ${level.displayName}")
        
        if (errors.isNotEmpty()) {
            ErrorLogger.warn(TAG, "⚠️ Some layers failed to learn: ${errors.take(3).joinToString(", ")}")
        }

        // V5.9.170 — fold entry/hold/exit reasons into universal reasonStats
        // so the bot permanently learns which reasoning strings make money.
        try {
            applyOutcomeToReasonStats(outcome)
            // Also bump per-source outcome counters for quick dashboards.
            val srcTag = outcome.traderSource.ifBlank { "UNKNOWN" }
            bumpSignal("close|$srcTag|${if (outcome.isWin) "WIN" else "LOSS"}")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "reasonStats fold failed: ${e.message}")
        }

        // V5.9.175 — second-moon re-entry bypass. Every winning close opens a
        // 10-min window where this token skips ReentryGuard cooldowns so the
        // discovery pipeline can chase continuation runs.
        try {
            if (outcome.isWin && outcome.pnlPct >= 1.0) { // V5.9.225: 1% threshold
                com.lifecyclebot.engine.ReentryGuard.markSecondMoonCandidate(outcome.mint, outcome.pnlPct)
            }
        } catch (_: Exception) {}
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA STRUCTURES
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Complete trade outcome data for unified learning dispatch.
     */
    data class TradeOutcomeData(
        val mint: String,
        val symbol: String,
        val tokenName: String,
        val pnlPct: Double,
        val holdTimeMinutes: Double,
        // V5.9.1154 — stable position identity for learning dedupe.
        // Defaults to 0 for legacy/simple constructors; Executor supplies
        // the real entry timestamp so one position teaches exactly once.
        val entryTimeMs: Long = 0L,
        val exitReason: String,
        val entryPhase: String,
        val tradingMode: String,
        val discoverySource: String,
        val setupQuality: String,
        
        // Market data at entry
        val entryMcapUsd: Double,
        val exitMcapUsd: Double,
        val tokenAgeMinutes: Double,
        val buyRatioPct: Double,
        val volumeUsd: Double,
        val liquidityUsd: Double,
        val holderCount: Int,
        val topHolderPct: Double,
        val holderGrowthRate: Double,
        val devWalletPct: Double,
        val bondingCurveProgress: Double,
        val rugcheckScore: Double,
        val emaFanState: String,
        val entryScore: Double,
        val priceFromAth: Double,
        
        // Performance data
        val maxGainPct: Double,
        val maxDrawdownPct: Double,
        val timeToPeakMins: Double,

        // V5.9.170 — optional fields (defaulted for backward compat).
        // Populated by callers that want the full reason chain fed back
        // into the universal learning firehose. Callers that don't set
        // these will still get auto-fill from openReasonPackets on close.
        val entryReason: String = "",
        val holdReasons: List<String> = emptyList(),
        val traderSource: String = "",
        val lossReason: String = "",
        // V5.9.224: shadow trades (blocked/rejected) get reduced learning weight
        val isShadowTrade: Boolean = false,
        // V5.0.4505 — optional SOL basis for universal education-firehose quarantine.
        // Legacy callers default to 0 and pass through pct-only validation; Executor
        // close paths populate these so impossible wallet/journal rows cannot poison
        // TokenWinMemory, PatternMemory, layer weights, or policy heads.
        val entryCostSol: Double = 0.0,
        val pnlSol: Double = 0.0,
        val executionMode: String = "unknown",
        val proofState: String = "unknown",
        // Canonical economic settlement that authorized this lesson.
        val economicEventId: String = "",
        val positionId8491: String = "",
    ) {
        // V5.9.342 — REVERT V5.9.341 isWin tweak.
        // After audit the >-0.5% threshold turned out to be inert for layer
        // counters (markLayerOutcome's internal ±1% scratch guard skips the
        // whole middle band regardless of isWin value) AND it was being
        // read by downstream consumers that expected the ≥1% fee-aware
        // contract the rest of AATE uses (TradeHistoryStore, BotBrain,
        // trader paperStats all use ≥1%). Keeping that contract here is
        // the honest alignment.
        val isWin: Boolean get() = pnlPct >= 1.0
        val isRunner: Boolean get() = pnlPct >= 20.0
        val isRug: Boolean get() = pnlPct <= -30.0
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // LAYER TRACKING
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun markLayerUpdated(layerName: String, wasSuccess: Boolean) {
        // V5.9.190: Pass 0.0 pnlPct so fake +1/-1 values don't contaminate expectancyPct
        // This is only called for non-trade events (signal updates) — pnlPct should be neutral
        markLayerOutcome(layerName, wasSuccess = wasSuccess, pnlPct = 0.0)
    }

    /**
     * V5.9.138 — PRIMARY learning entry point. Records per-layer outcome with
     * REAL pnl magnitude (not just a win/loss bit).
     *
     *   weight   = 1 + |pnlPct|/25     → scratch=1, ±25%=2, ±100%=5, ±400%=17
     *   hitScore = 1.0 if correct, 0.0 if wrong
     *
     * `weightedHits / weightSum` converges to the quality-weighted hit rate
     * — so a layer that gets the big trades right scores high even when it
     * loses many scratchers, and a layer that only wins on scratches scores
     * low. Combined with Bayesian smoothing in getLayerAccuracy(), the
     * dashboard finally reflects real economic edge instead of raw hit rate.
     *
     * Backward compat: the legacy `successfulPredictions / totalOutcomesRecorded`
     * counters are still incremented, so any older code path reading
     * `metrics.accuracy` directly is unchanged.
     */
    // V5.9.224: isShadowTrade flag — shadow/rejected trade outcomes get 0.4x weight
    // vs real executed trades (1.0x). Fixes "rejection data more weight" where large
    // negative shadow PnL (weight 1.8-3.0) was drowning out smaller real wins (weight 1.2).
    fun markLayerOutcome(layerName: String, wasSuccess: Boolean, pnlPct: Double, isShadowTrade: Boolean = false) =
        markLayerOutcome(layerName, wasSuccess, pnlPct, isShadowTrade, assetClass = null)

    /**
     * V5.9.1274 — asset-class-aware overload. When assetClass is non-null we ALSO
     * accumulate the outcome into the scoped bucket "$layerName#$assetClass" so each
     * universe (MEME / ALT / STOCK / ...) learns its OWN edge in isolation, while the
     * bare-key global stays updated for backward-compat readers and cold-start fallback.
     */
    fun markLayerOutcome(layerName: String, wasSuccess: Boolean, pnlPct: Double, isShadowTrade: Boolean, assetClass: String?) {
        applyOutcomeToKey(layerName, wasSuccess, pnlPct, isShadowTrade)            // global (bare) key
        if (!assetClass.isNullOrBlank()) {
            applyOutcomeToKey(scopedKey(layerName, assetClass), wasSuccess, pnlPct, isShadowTrade) // scoped key
        }
    }

    private fun applyOutcomeToKey(layerName: String, wasSuccess: Boolean, pnlPct: Double, isShadowTrade: Boolean) {
        val metrics = layerPerformance.getOrPut(layerName) {
            LayerPerformanceMetrics(layerName)
        }
        // V5.9.307: SCRATCH GUARD — same fix as recordTradeOutcomeAcrossAllLayers but
        // protecting the direct call sites (HoldTime, MetaCog, Fluid, Adaptive,
        // MomentumPredictor, NarrativeDetector, TimeOptimization, etc.) which were
        // unconditionally marking layers WRONG on scratch trades.
        // Scratches in (-1%, +1%) carry no directional signal; they only update the
        // activity timestamp so the layer stays "alive" without poisoning accuracy.
        // pnlPct == 0.0 calls from markLayerUpdated() (signal-update, not trade) are
        // explicitly allowed through so signal-quality counters keep moving.
        val isTrueScratchTrade = pnlPct != 0.0 && pnlPct > -1.0 && pnlPct < 1.0
        if (isTrueScratchTrade) {
            metrics.lastRecordedTimestamp = System.currentTimeMillis()
            return
        }
        // Legacy binary counters (unchanged).
        metrics.totalOutcomesRecorded++
        if (wasSuccess) metrics.successfulPredictions++
        metrics.lastRecordedTimestamp = System.currentTimeMillis()
        metrics.learningVelocity = metrics.learningVelocity * 0.9 +
            (if (wasSuccess) 0.1 else -0.1)

        // Quality-weighted accumulators.
        // Shadow trades (blocked/rejected) get 0.4x weight so real trade signal
        // dominates. Without this, a -30% shadow PnL (weight 2.2) at 10x frequency
        // completely drowns +8% real wins (weight 1.3).
        val clipped = pnlPct.coerceIn(-95.0, 1000.0)
        val shadowMultiplier = if (isShadowTrade) 0.4 else 1.0
        val weight  = (1.0 + kotlin.math.abs(clipped) / 25.0) * shadowMultiplier
        val hit     = if (wasSuccess) 1.0 else 0.0
        metrics.weightSum     += weight
        metrics.weightedHits  += weight * hit
        // pnlSum/pnlSqSum: only accumulate real trades to keep expectancy clean
        if (!isShadowTrade) {
            metrics.pnlSumPct     += clipped
            metrics.pnlSumSqPct   += clipped * clipped
            if (clipped > metrics.pnlBestPct)  metrics.pnlBestPct  = clipped
            if (clipped < metrics.pnlWorstPct) metrics.pnlWorstPct = clipped
        }

        save()
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CROSS-LAYER CORRELATION ANALYSIS (The Harvard Brain)
    // ───────────────────────────────────────────────────────────────────────────
    // V5.9.139 — APPROVAL DATA UPGRADE
    // The old analyzer built its "bullish layer" signature from a layer's
    // HISTORICAL accuracy (> 55%), not its actual vote on this trade. The
    // signature therefore contained the same good layers on every trade and
    // told us nothing new — the bot was only learning from the rejection
    // side (ShadowLearningEngine etc.), exactly as it complained to the
    // user ("Rejection data is richer than approval data").
    //
    // New approach: snapshot the REAL entry vote map (captured by
    // recordEntryScores() in UnifiedScorer) and build the approval
    // signature from layers that ACTUALLY voted bullish on THIS trade.
    // We also track expectancy per signature (pnlSum / count), not just
    // wins/losses, and expose it as a boost the scorer can lean into.
    // ═══════════════════════════════════════════════════════════════════════════

    data class ApprovalRecord(
        var wins: Int = 0,
        var losses: Int = 0,
        var pnlSumPct: Double = 0.0,
        var pnlBestPct: Double = 0.0,
        var pnlWorstPct: Double = 0.0,
        var lastSeen: Long = 0L,
    ) {
        val count: Int get() = wins + losses
        val winRate: Double get() = if (count > 0) wins.toDouble() / count else 0.0
        val expectancyPct: Double get() = if (count > 0) pnlSumPct / count else 0.0
    }

    private val winningCombinations = ConcurrentHashMap<String, Int>()
    private val losingCombinations  = ConcurrentHashMap<String, Int>()
    private val approvalPatterns    = ConcurrentHashMap<String, ApprovalRecord>()

    /** Minimum number of bullish layers required to form a signature. */
    private const val APPROVAL_MIN_BULLISH = 2

    /** Max layers we'll encode in one signature (keep cardinality sane). */
    private const val APPROVAL_MAX_LAYERS = 6

    /** Bullish threshold on the raw component score (matches real-accuracy gate). */
    private const val APPROVAL_BULLISH_THRESHOLD = 3

    private fun buildApprovalSignature(entryScores: Map<String, Int>?): String? {
        if (entryScores.isNullOrEmpty()) return null
        val bullish = entryScores
            .asSequence()
            .filter { (_, s) -> s >= APPROVAL_BULLISH_THRESHOLD }
            .sortedByDescending { it.value }
            .take(APPROVAL_MAX_LAYERS)
            .map { it.key }
            .toList()
        if (bullish.size < APPROVAL_MIN_BULLISH) return null
        return bullish.sorted().joinToString("+")
    }

    private fun analyzeLayerCorrelations(outcome: TradeOutcomeData) {
        // V5.9.139 — use the REAL entry vote map (peek, do not remove —
        // applyRealAccuracyLearning consumes it a few lines later).
        val entryScores = outcomeEntryScores8491(outcome)
        val signature = buildApprovalSignature(entryScores) ?: return

        // Legacy win/loss counters (kept for backward compatibility with
        // getWinningLayerCombinations()).
        if (outcome.isWin) {
            winningCombinations.merge(signature, 1) { old, _ -> old + 1 }
        } else {
            losingCombinations.merge(signature, 1) { old, _ -> old + 1 }
        }

        // Rich approval record — this is the new good-behaviour memory.
        val rec = approvalPatterns.getOrPut(signature) { ApprovalRecord() }
        if (outcome.isWin) rec.wins++ else rec.losses++
        val pnl = outcome.pnlPct.coerceIn(-95.0, 1000.0)
        rec.pnlSumPct   += pnl
        rec.pnlBestPct   = if (pnl > rec.pnlBestPct)  pnl else rec.pnlBestPct
        rec.pnlWorstPct  = if (pnl < rec.pnlWorstPct) pnl else rec.pnlWorstPct
        rec.lastSeen     = System.currentTimeMillis()
    }

    // ─────────────────────────────────────────────────────────────────────
    // V5.9.139 — public APIs for the rest of the brain
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Returns the best-matching approval-pattern boost for a candidate's
     * entry vote map. Pipeline:
     *   1. Build the bullish signature the same way as the learner.
     *   2. Look up in approvalPatterns (exact match).
     *   3. If no exact match, fall back to the biggest known sub-pattern
     *      contained within the candidate's bullish set.
     *   4. Gate by min sample size and non-negative expectancy.
     *   5. Return a clamped [-6, +10] score nudge.
     */
    fun approvalBoostFor(entryScores: Map<String, Int>?): Pair<Int, String> {
        val signature = buildApprovalSignature(entryScores) ?: return 0 to "NO_SIG"

        // V5.0.9507 — compare signature segments without splitting every learned
        // pattern on every native score. Exact precedence, iteration-order ties,
        // minimum samples and each record's current expectancy are unchanged.
        val (rec, matched) = ApprovalPatternMatch9507.select9507(signature, approvalPatterns,
            { it.count }, { it.expectancyPct }) ?: return 0 to "NO_MATCH"

        // Convert expectancy → integer score nudge.
        // V5.9.143 — softened negative arm so approval-memory can't
        // compound-brake with the mute/boost gate into zero-volume.
        //   +5%  expectancy → +3,  +20% → +6,  +50% → +8,  +100% → +10
        //   -5%  → 0,  -20% → -1,  -50% → -3,  worse → -4
        val exp = rec.expectancyPct
        val rawNudge = when {
            exp >=  50.0 -> 10
            exp >=  20.0 ->  6 + ((exp - 20.0) / 15.0).toInt().coerceAtMost(2)
            exp >=   5.0 ->  3 + ((exp -  5.0) / 5.0).toInt().coerceAtMost(2)
            exp >  -5.0  ->  0
            exp >= -20.0 -> -1
            exp >= -50.0 -> -3
            else         -> -4
        }.coerceIn(-4, 10)
        // V5.9.144 — BOOTSTRAP: soften only the penalty side so the bot
        // can still take exploratory trades while its approval-memory
        // is thin. Rewards keep full force.
        val nudge = if (rawNudge < 0) {
            val relax = getBootstrapRelaxation()   // 0.3..1.0
            (rawNudge * relax).toInt()
        } else rawNudge
        val reason = "APPROVAL:${matched.take(40)} ${rec.wins}W/${rec.losses}L exp=${"%+.1f".format(exp)}%"
        return nudge to reason
    }

    /** Rich approval pattern leaderboard — replaces the thin old helper. */
    fun getApprovalPatterns(minCount: Int = 5): List<Triple<String, ApprovalRecord, Double>> {
        return approvalPatterns.entries
            .filter { it.value.count >= minCount }
            .map { (sig, r) ->
                // Sort key: expectancy × sqrt(sample count) — rewards pattern
                // that both hits often AND prints size.
                val key = r.expectancyPct * kotlin.math.sqrt(r.count.toDouble())
                Triple(sig, r, key)
            }
            .sortedByDescending { it.third }
    }

    /**
     * Get layer combinations that predict winners.
     */
    fun getWinningLayerCombinations(): List<Pair<String, Double>> {
        return winningCombinations.entries
            .filter { (sig, wins) ->
                val losses = losingCombinations[sig] ?: 0
                wins + losses >= 5 // Min sample size
            }
            .map { (sig, wins) ->
                val losses = losingCombinations[sig] ?: 0
                sig to (wins.toDouble() / (wins + losses) * 100)
            }
            .filter { it.second >= 60.0 }
            .sortedByDescending { it.second }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CURRICULUM PROGRESS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val lastCurriculumCheck = AtomicLong(0)
    private var lastLevel = CurriculumLevel.FRESHMAN
    
    private fun updateCurriculumProgress() {
        val now = System.currentTimeMillis()
        // Check every 10 trades
        if (now - lastCurriculumCheck.get() < 60_000) return
        lastCurriculumCheck.set(now)
        
        val currentLevel = getCurrentCurriculumLevel()
        if (currentLevel != lastLevel) {
            ErrorLogger.info(TAG, "${currentLevel.icon} GRADUATION! " +
                "Bot advanced to ${currentLevel.displayName} level!")
            lastLevel = currentLevel
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATISTICS & DIAGNOSTICS
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Get total trades learned across all layers.
     */
    fun getTotalTradesAcrossAllLayers(): Int {
        return layerPerformance.values.maxOfOrNull { it.totalOutcomesRecorded } ?: 0
    }
    
    /**
     * Get learning health report for all layers.
     */
    fun getLearningHealthReport(): String {
        val level = getCurrentCurriculumLevel()
        val totalTrades = getTotalTradesAcrossAllLayers()
        
        val activelyLearning = layerPerformance.values.count { it.isLearning }
        val dormantLayers = REGISTERED_LAYERS.filter { name ->
            layerPerformance[name]?.isLearning != true
        }
        
        val avgAccuracy = layerPerformance.values
            .filter { it.totalOutcomesRecorded >= 10 }
            .map { it.accuracy }
            .average().takeIf { !it.isNaN() } ?: 50.0
        
        val report = StringBuilder()
        report.appendLine("═══════════════════════════════════════════════════")
        report.appendLine("${level.icon} HARVARD BRAIN STATUS: ${level.displayName}")
        report.appendLine("═══════════════════════════════════════════════════")
        report.appendLine("Total Trades Learned: $totalTrades")
        // V5.9.133 — Maturity NEVER caps at 100%. We always show current
        // curriculum level + progress toward the NEXT level. The bot
        // evolves indefinitely through Singularity → Transcendence (1M trades).
        val nextLevel = CurriculumLevel.values()
            .filter { it.minTrades > level.minTrades }
            .minByOrNull { it.minTrades }
        val progressLine = if (nextLevel != null) {
            "Progress to ${nextLevel.displayName}: ${getLevelProgress()}% " +
                "(${totalTrades - level.minTrades}/${nextLevel.minTrades - level.minTrades} trades)"
        } else {
            "At max tier — trades continue accumulating beyond the curriculum."
        }
        report.appendLine(progressLine)
        report.appendLine("Actively Learning Layers: $activelyLearning/${REGISTERED_LAYERS.size}")
        report.appendLine("Average Layer Accuracy: ${avgAccuracy.toInt()}%")
        
        if (dormantLayers.isNotEmpty()) {
            report.appendLine("⚠️ Dormant Layers: ${dormantLayers.take(5).joinToString(", ")}")
        }
        
        // Top performing layers
        val topLayers = layerPerformance.values
            .filter { it.totalOutcomesRecorded >= 10 }
            .sortedByDescending { it.accuracy }
            .take(3)
        
        if (topLayers.isNotEmpty()) {
            report.appendLine("🏆 Top Performers:")
            topLayers.forEach { layer ->
                report.appendLine("   • ${layer.layerName}: ${layer.accuracy.toInt()}% accuracy")
            }
        }
        
        // Winning combinations
        val winningCombos = getWinningLayerCombinations().take(3)
        if (winningCombos.isNotEmpty()) {
            report.appendLine("🔥 Winning AI Combinations:")
            winningCombos.forEach { (combo, winRate) ->
                report.appendLine("   • $combo: ${winRate.toInt()}% win rate")
            }
        }
        
        return report.toString()
    }
    
    /**
     * Get list of layers that are NOT learning (need attention).
     */
    fun getDormantLayers(): List<String> {
        return REGISTERED_LAYERS.filter { name ->
            val metrics = layerPerformance[name]
            metrics == null || !metrics.isLearning
        }
    }
    
    /**
     * Force a diagnostic check of all layers.
     * V5.0.4021: paper bootstrap may consider every registered layer ACTIVE
     * for learning visibility, but LIVE diagnostics must reflect real layer
     * learning state from trade 1. Otherwise the AI stack status lies to live
     * sizing/routing audits.
     */
    fun runDiagnostics(): Map<String, Boolean> {
        val learningProgress = try {
            com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress()
        } catch (_: Exception) { 1.0 }
        val isBootstrap = try { com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() && learningProgress < 0.40 } catch (_: Exception) { false }
        return REGISTERED_LAYERS.associateWith { name ->
            if (isBootstrap) true
            else layerPerformance[name]?.isLearning ?: false
        }
    }

    /**
     * V5.9.129 — public accessor for SentienceOrchestrator. Returns the
     * layer's rolling accuracy in [0.0, 1.0]. 0.5 = no predictive edge;
     * < 0.5 = actively wrong; > 0.5 = positive edge. Unknown layers → 0.5
     * (neutral baseline) rather than an error so callers can just iterate.
     *
     * V5.9.133 — BAYESIAN-SMOOTHED ACCURACY (never falsely "100%"):
     * m.accuracy is stored on a 0–100 percentage scale; the old code simply
     * clamped it to [0.0, 1.0] which made every active layer look like 100%
     * to the LLM (the exact source of the "layers at 100% feel like lies"
     * complaint).
     *
     * V5.9.138 — QUALITY-WEIGHTED EDGE (the real upgrade):
     * Hit rate alone is misleading — a layer that bags two 400% runners and
     * loses fifteen scratchers has a 12% hit rate but a massive positive
     * edge. We now use the weightSum / weightedHits counters populated by
     * markLayerOutcome(). Each trade's contribution is scaled by
     * (1 + |pnlPct|/25), so big winners and big losers dominate scratches.
     *
     *   edge = (weightedHits + α·0.5) / (weightSum + α)
     *   α = 5  → neutral prior of 0.5 until ~5 "unit-weight" trades.
     *
     * Falls back to the binary Bayesian formula for any pre-V5.9.138 data
     * (weightSum == 0) so the upgrade is forward-compat with persisted
     * state.
     */
    /**
     * V5.0.6880 §PER_LAYER_ACCURACY_NEVER_LEFT_THE_INSTANCE — the most transferable
     * thing this bot learns is which of its ~41 layers are actually reliable. That
     * is a property of the LAYER, not of a token or a wallet, so it is exactly what
     * a network of installs should be pooling. The hive already syncs the
     * performance genome, blacklists, patterns, mode stats, whale stats, mint
     * memory, rug clusters, source reliability and creator reputation — per-layer
     * accuracy was not among them. Every fresh install started from 0.5 on all 41
     * layers and had to rediscover from its own trades what the network already
     * knew.
     *
     * Peer accuracy is held separately and never overwrites local evidence. It is
     * consulted only while local evidence is thin and fades out completely as this
     * instance builds its own samples — the same "lean on the other source while
     * thin, then fade to own authority" shape used by PaperLiveIntelligenceBridge
     * and by the V5.0.6869 forward-model split.
     */
    private const val HIVE_ACCURACY_FADE_SAMPLES_6880 = 30.0
    private val hivePeerAccuracy6880 = ConcurrentHashMap<String, Double>()
    private val hivePeerContributors6880 = java.util.concurrent.atomic.AtomicInteger(0)

    /** Peer-blended per-layer accuracy inherited from the hive. */
    fun applyHivePeerAccuracy6880(peer: Map<String, Double>, contributors: Int) {
        try {
            if (peer.isEmpty() || contributors <= 0) return
            peer.forEach { (rawLayer, acc) ->
                val layer = normalizeLayerName(rawLayer)
                if (layer.isNotBlank() && acc.isFinite()) {
                    hivePeerAccuracy6880[layer] = acc.coerceIn(0.0, 1.0)
                }
            }
            hivePeerContributors6880.set(contributors)
            com.lifecyclebot.engine.PipelineHealthCollector
                .labelInc("HIVE_LAYER_ACCURACY_INHERITED_6880")
        } catch (_: Throwable) {}
    }

    /** This instance's own per-layer accuracy, for upload to the hive. */
    fun localLayerAccuracySnapshot6880(minSamples: Int = SCOPED_MIN_SAMPLES): Map<String, Double> {
        return try {
            layerPerformance.entries
                .filter { !it.key.contains('|') && it.value.totalOutcomesRecorded >= minSamples }
                .associate { (layer, _) -> layer to getLayerAccuracyLocal6880(layer) }
                .filterValues { it.isFinite() }
        } catch (_: Throwable) { emptyMap() }
    }

    fun hivePeerAccuracyStatus6880(): String =
        "layers=${hivePeerAccuracy6880.size} contributors=${hivePeerContributors6880.get()}"

    /** Local-only accuracy: the pre-6880 computation, with no hive blend. */
    private fun getLayerAccuracyLocal6880(layerName: String): Double {
        val canonicalLayerName = normalizeLayerName(layerName)
        val m = layerPerformance[canonicalLayerName] ?: return 0.5
        val alpha = 5.0
        if (m.weightSum > 0.0) {
            return ((m.weightedHits + alpha * 0.5) / (m.weightSum + alpha))
                .coerceIn(0.0, 1.0)
        }
        // Legacy fallback: unweighted Bayesian hit rate.
        val n = m.totalOutcomesRecorded
        if (n <= 0) return 0.5
        val wins = m.successfulPredictions.toDouble()
        return ((wins + alpha) / (n + 2.0 * alpha)).coerceIn(0.0, 1.0)
    }

    fun getLayerAccuracy(layerName: String): Double {
        val canonicalLayerName = normalizeLayerName(layerName)
        val local = getLayerAccuracyLocal6880(canonicalLayerName)
        // V5.0.6880 — blend in the hive's view only while our own evidence is thin.
        // localWeight reaches 1.0 at HIVE_ACCURACY_FADE_SAMPLES_6880 own outcomes, so
        // a mature layer is decided entirely by this instance's own trades and the
        // peer value stops mattering.
        val peer = hivePeerAccuracy6880[canonicalLayerName] ?: return local
        val own = (layerPerformance[canonicalLayerName]?.totalOutcomesRecorded ?: 0).toDouble()
        val localWeight = (own / HIVE_ACCURACY_FADE_SAMPLES_6880).coerceIn(0.0, 1.0)
        return (local * localWeight + peer * (1.0 - localWeight)).coerceIn(0.0, 1.0)
    }

    /** V5.9.138 — mean pnlPct per trade for this layer, or 0 if no history. */
    fun getLayerExpectancyPct(layerName: String): Double =
        layerPerformance[normalizeLayerName(layerName)]?.expectancyPct ?: 0.0

    /**
     * V5.9.1274 — asset-class-scoped accuracy. Reads the "$layerName#$assetClass"
     * bucket once it has >= SCOPED_MIN_SAMPLES outcomes; otherwise falls back to the
     * bare global accuracy. This is what lets the crypto-alt universe start neutral
     * (0.5) and learn its OWN edge instead of inheriting meme bootstrap poison.
     */
    fun getLayerAccuracy(layerName: String, assetClass: String?): Double {
        if (!assetClass.isNullOrBlank()) {
            val m = layerPerformance[scopedKey(normalizeLayerName(layerName), assetClass)]
            if (m != null && m.totalOutcomesRecorded >= SCOPED_MIN_SAMPLES) {
                val alpha = 5.0
                return if (m.weightSum > 0.0) {
                    ((m.weightedHits + alpha * 0.5) / (m.weightSum + alpha)).coerceIn(0.0, 1.0)
                } else {
                    val n = m.totalOutcomesRecorded
                    val wins = m.successfulPredictions.toDouble()
                    ((wins + alpha) / (n + 2.0 * alpha)).coerceIn(0.0, 1.0)
                }
            }
        }
        return getLayerAccuracy(layerName)   // global fallback (cold scoped bucket)
    }

    /** V5.9.138 — rough per-trade Sharpe (mean / std of pnlPct). */
    fun getLayerSharpe(layerName: String): Double =
        layerPerformance[normalizeLayerName(layerName)]?.sharpe ?: 0.0

    /**
     * V5.9.144 — BOOTSTRAP RELAXATION.
     *
     * When total observed trades are low, our mute/boost + approval-memory
     * penalty stack was starving the bot of exploratory trades — one of
     * your screens showed 12W / 17L / 269 SKIPS (90% rejection on Day 1
     * of a Proof Run). With only ~29 real outcomes the bot can't possibly
     * have learned enough to justify that much filtering, so the filter
     * becomes the bottleneck on its own learning speed.
     *
     * This helper returns a scalar in [0.3, 1.0] that callers multiply
     * their PENALTY STRENGTH by. Early on, penalties are dialled back
     * to ~30% of their force; as trade count grows past 500, they
     * ramp back up to full strength.
     *
     *   trades <   50  → 0.30   (total explore mode)
     *   trades <  100  → 0.40
     *   trades <  200  → 0.55
     *   trades <  350  → 0.75
     *   trades <  500  → 0.90
     *   trades >= 500  → 1.00   (full gate, learner has enough signal)
     *
     * Reward sides (positive boosts / positive approval nudges) are
     * deliberately NOT scaled — only the drag is softened. So a trusted
     * pattern still gets full credit, while distrusted patterns are
     * forgiven during bootstrap.
     */
    fun getBootstrapRelaxation(): Double {
        val n = getTotalTradesAcrossAllLayers()
        return when {
            n <  50  -> 0.30
            n < 100  -> 0.40
            n < 200  -> 0.55
            n < 350  -> 0.75
            n < 500  -> 0.90
            else     -> 1.00
        }
    }

    /**
     * V5.9.140 — AUTO-MUTE / AUTO-BOOST.
     *
     * V5.9.143 — THRESHOLDS LOOSENED + asymmetric multiplier.
     * Evidence from the field: under these 40/65 gates plus the
     * approval-memory penalty the bot went from ~1000 trades/hr to
     * single-digit. Most layers sit at 35-48% smoothed edge on normal
     * losing tape, so a 40% mute cut the herd in half. The boost side
     * was ALSO multiplying negative votes (vetoes), so every trusted
     * layer's "no" got 1.25-1.45×'d on top. Net effect: hard brake.
     *
     * New policy:
     *
     *   edge <= 0.33  and >=20 trades  → vote × 0.00  (MUTE)
     *   edge <= 0.40  and >=20 trades  → vote × 0.60  (SOFT_PENALTY)
     *   0.40 < edge < 0.62             → vote × 1.00  (NORMAL)
     *   edge >= 0.62 and >=20 trades, positive vote only → × 1.20 (BOOST)
     *   edge >= 0.70 and >=40 trades, positive vote only → × 1.35 (HEAVY_BOOST)
     *
     * Key changes vs V5.9.140:
     *  - Mute threshold 0.40 → 0.33 (only truly bleeding layers).
     *  - Soft penalty 0.45 → 0.40.
     *  - Boost 0.65 → 0.62, heavy 0.75 → 0.70.
     *  - Min sample size for any gating 10 → 20 (less premature
     *    silencing while a layer is still finding its feet).
     *  - BOOST now only amplifies POSITIVE votes. Trusted layers with
     *    a negative vote (veto) still get vote×1.0, not ×1.45. This
     *    stops the implicit "1.45× veto" that was burying candidates.
     *  - Mute still applies to both signs, so a distrusted layer's
     *    veto correctly loses its force.
     */
    /**
     * V5.9.146 — EXPECTANCY-AWARE GATE.
     *
     * V5.9.140-144 gated purely on smoothedAccuracy (hit rate). Field
     * evidence from the 200-trade screen:
     *   Correlatio   80% hit / −2.0% exp   ← BOOSTed by old rule, loses money
     *   HoldTimeOp   30% hit / +1.1% exp   ← MUTED by old rule, makes money
     *   SessionEdg   48% hit / +1.4% exp   ← grey by old rule, should be GREEN
     *
     * Hit rate tells us how often a layer is RIGHT. Expectancy tells us
     * whether voting with it makes us MONEY. A frequent-but-tiny winner
     * that occasionally eats a −30% loss has a great hit rate and
     * negative edge. Listening to it costs you. The new gate uses BOTH
     * signals and lets positive expectancy override a mediocre hit rate.
     *
     *   hit <= 0.33 AND exp <  -1.0  AND >=20 trades   → MUTE (×0.00)
     *   exp <= -2.0 AND hit < 0.55   AND >=20 trades   → MUTE (×0.00)
     *   hit <= 0.40 AND exp <   0.0  AND >=20 trades   → SOFT_PENALTY (×0.60)
     *   exp >= +5.0 AND hit >  0.55  AND >=40 trades  AND vote > 0 → HEAVY_BOOST (×1.35)
     *   exp >= +2.0 AND hit >  0.55  AND >=20 trades  AND vote > 0 → BOOST (×1.20)
     *   otherwise                                       → NORMAL
     *
     * Note: hit == smoothedAccuracy (Bayesian, already quality-weighted
     * via V5.9.138 but still primarily reflects win-frequency).
     * exp == mean pnlPct per trade == the economic truth.
     *
     * Bootstrap relaxation (V5.9.144) still applies — the whole penalty
     * side is softened during early trade count.
     */
    fun applyMuteBoost(layerName: String, vote: Int): Triple<Int, Double, String> {
        // V5.9.320: RE-ENABLE conservative MuteBoost — the Harvard brain loop.
        // Education learns accuracy per layer → this is the path that feeds
        // accuracy BACK into scoring. Without it, layers that have PROVEN they
        // predict the wrong direction still vote at full weight = net drag on WR.
        //
        // Philosophy: this does NOT affect trading volume. Muted layers are
        // silence, not a trade-blocker. The trade still happens on the signal
        // from all the REMAINING layers. We're improving signal quality only.
        //
        // Rules (conservative — only mutes confirmed-bad, nothing else):
        //   edge < 0.33 AND >= 20 recorded trades → MUTE (×0.00) — actively harmful
        //   edge < 0.42 AND >= 20 recorded trades → SOFT_PENALTY (×0.65) — below noise floor
        //   edge >= 0.62 AND >= 20 trades, positive vote only → BOOST (×1.20)
        //   otherwise → NORMAL (×1.00)
        //
        // Bootstrap relaxation: penalty strength scaled by getBootstrapRelaxation()
        // so early learning phase is not over-filtered (< 500 trades: full relaxation).

        val canonicalLayerName = normalizeLayerName(layerName)
        val m = layerPerformance[canonicalLayerName] ?: return Triple(vote, 1.0, "NORMAL")
        val trades = m.totalOutcomesRecorded

        // V5.9.325: Two-tier MIN_TRADES to prevent outer ring from having priority
        // over inner ring due to sampling asymmetry.
        // Outer ring layers (added in V5.9.123) have fewer accumulated samples than
        // the original inner ring layers. Using the same MIN_TRADES threshold means
        // inner layers get muted/penalized by early-learning noise while outer layers
        // pass through at full strength (NORMAL ×1.0) — creating a false priority.
        // Fix: outer ring needs 50 samples before evaluation; inner ring stays at 20.
        val OUTER_RING_LAYERS = setOf(
            "CorrelationHedgeAI", "LiquidityExitPathAI", "MEVDetectionAI",
            "StablecoinFlowAI", "OperatorFingerprintAI", "SessionEdgeAI",
            "ExecutionCostPredictorAI", "DrawdownCircuitAI", "CapitalEfficiencyAI",
            "TokenDNAClusteringAI", "PeerAlphaVerificationAI", "NewsShockAI",
            "FundingRateAwarenessAI", "OrderbookImbalancePulseAI",
        )
        val MIN_TRADES = if (canonicalLayerName in OUTER_RING_LAYERS) 50 else 20

        // V5.9.325: While outer ring is still warming up (< MIN_TRADES), apply a
        // proportional "newcomer discount" instead of full-strength NORMAL ×1.0.
        // Scale: 0 samples → ×0.5, 50 samples → ×1.0. Linear ramp.
        // This ensures outer ring starts with HALF the influence of proven inner layers
        // and earns equal weight only once it has enough data to be fairly evaluated.
        if (trades < MIN_TRADES) {
            if (canonicalLayerName in OUTER_RING_LAYERS) {
                val ramp = 0.5 + 0.5 * (trades.toDouble() / MIN_TRADES)  // 0.5..1.0
                val scaled = (vote * ramp).toInt()
                return Triple(scaled, ramp, "NEWCOMER")
            }
            return Triple(vote, 1.0, "NORMAL")
        }

        val edge = getLayerAccuracy(canonicalLayerName)   // Bayesian-smoothed, 0..1
        val relaxation = getBootstrapRelaxation() // 0.30..1.00

        return when {
            // MUTE: layer is provably predicting the WRONG direction
            edge < 0.33 && relaxation >= 0.75 -> {
                Triple(0, 0.0, "MUTE")
            }
            // SOFT PENALTY: below noise floor, reduce influence
            edge < 0.42 && relaxation >= 0.55 -> {
                // V5.0.6849 §BOOTSTRAP_RELAXATION_APPLIED_INVERTED — getBootstrapRelaxation
                // returns 0.30 (few trades) .. 1.00 (mature) and its own header states the
                // contract: "only the drag is softened ... distrusted patterns are forgiven
                // during bootstrap". `mult` is the surviving VOTE fraction, so penalty
                // strength is (1 - mult). Writing `0.65 * relaxation` inverted it:
                //   relaxation 0.30 (thinnest data) -> mult 0.195 -> 80% of the vote stripped
                //   relaxation 1.00 (mature)        -> mult 0.650 -> 35% stripped
                // i.e. penalties were roughly twice as harsh exactly when the evidence was
                // weakest — the opposite of the stated purpose, and it fires on most of the
                // committee because this file notes "most layers sit at 35-48% smoothed edge".
                // Correct form keeps the documented 0.65 at full maturity and relaxes toward
                // 1.0 (no drag) during bootstrap.
                val mult = 1.0 - 0.35 * relaxation
                Triple((vote * mult).toInt(), mult, "SOFT_PENALTY")
            }
            // BOOST: positive vote from a proven accurate layer — amplify
            edge >= 0.62 && vote > 0 -> {
                Triple((vote * 1.20).toInt().coerceAtLeast(vote), 1.20, "BOOST")
            }
            else -> Triple(vote, 1.0, "NORMAL")
        }
    }

    /**
     * V5.9.146 — diagnostic status mirrors the new expectancy-aware gate.
     */
    data class MuteBoostStatus(
        val muted:       List<String>,
        val softPenalty: List<String>,
        val boosted:     List<String>,
        val heavyBoost:  List<String>,
    )

    /**
     * V5.9.325 — Generation equalization helper.
     * Returns the average totalOutcomesRecorded across a list of layer names.
     * Used by UnifiedScorer to compute the outer/inner ring sample ratio.
     */
    fun getAverageSampleCount(layerNames: List<String>): Double {
        val counts = layerNames.mapNotNull { layerPerformance[it]?.totalOutcomesRecorded }
        return if (counts.isEmpty()) 0.0 else counts.average()
    }

    fun getMuteBoostStatus(): MuteBoostStatus {
        // V5.9.320 — auto-mute re-enabled. Report real gate states.
        val muted       = mutableListOf<String>()
        val softPenalty = mutableListOf<String>()
        val boosted     = mutableListOf<String>()
        val heavyBoost  = mutableListOf<String>()  // kept for compat, not used in V5.9.320
        val relaxation  = getBootstrapRelaxation()

        val outerRingLayers = setOf(
            "CorrelationHedgeAI", "LiquidityExitPathAI", "MEVDetectionAI",
            "StablecoinFlowAI", "OperatorFingerprintAI", "SessionEdgeAI",
            "ExecutionCostPredictorAI", "DrawdownCircuitAI", "CapitalEfficiencyAI",
            "TokenDNAClusteringAI", "PeerAlphaVerificationAI", "NewsShockAI",
            "FundingRateAwarenessAI", "OrderbookImbalancePulseAI",
        )
        for (name in REGISTERED_LAYERS) {
            val m = layerPerformance[name] ?: continue
            val minT = if (name in outerRingLayers) 50 else 20  // V5.9.325: two-tier
            if (m.totalOutcomesRecorded < minT) continue
            val edge = getLayerAccuracy(name)
            when {
                edge < 0.33 && relaxation >= 0.75 -> muted.add(name)
                edge < 0.42 && relaxation >= 0.55 -> softPenalty.add(name)
                edge >= 0.62                       -> boosted.add(name)
            }
        }
        return MuteBoostStatus(muted, softPenalty, boosted, heavyBoost)
    }

    /**
     * V5.9.133 — RAW (unsmoothed) accuracy, 0.0–1.0. For internal use only
     * where the caller explicitly wants the naive hit-rate without
     * Bayesian smoothing. Prefer getLayerAccuracy() for any external /
     * LLM-facing display.
     */
    fun getLayerAccuracyRaw(layerName: String): Double {
        val m = layerPerformance[normalizeLayerName(layerName)] ?: return 0.5
        if (m.totalOutcomesRecorded <= 0) return 0.5
        return (m.accuracy / 100.0).coerceIn(0.0, 1.0)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.9.133 — PER-LAYER GRADUATED CURRICULUM (Task 2a)
    // ───────────────────────────────────────────────────────────────────────────
    // Every one of the 41 AI layers now has its OWN curriculum level, mirroring
    // the Education Sub-Layer's Freshman → Absolute progression. A layer never
    // hits "100% done" — it graduates through infinite tiers as it accumulates
    // its own trade outcomes. This replaces the misleading bot-wide "100%
    // maturity" with a real per-layer picture.
    //
    // Level is chosen by the layer's individual totalOutcomesRecorded count
    // (same thresholds as the global curriculum). Mastery within a level is
    // measured by Bayesian-smoothed accuracy, not raw hit-rate, so a layer
    // with one lucky win does NOT appear as a master.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Per-layer curriculum level — based on how many outcomes this specific
     * layer has recorded. Unknown / never-used layers start at FRESHMAN.
     */
    fun getLayerLevel(layerName: String): CurriculumLevel {
        val count = layerPerformance[layerName]?.totalOutcomesRecorded ?: 0
        return CurriculumLevel.values()
            .filter { it.minTrades <= count }
            .maxByOrNull { it.minTrades } ?: CurriculumLevel.FRESHMAN
    }

    /**
     * Per-layer within-level progress [0, 100). NEVER returns 100 at the top
     * tier — learning is infinite. Below the top tier, returns progress to
     * the NEXT tier for this specific layer.
     */
    fun getLayerLevelProgress(layerName: String): Int {
        val count = layerPerformance[layerName]?.totalOutcomesRecorded ?: 0
        val current = getLayerLevel(layerName)
        val next = CurriculumLevel.values()
            .filter { it.minTrades > current.minTrades }
            .minByOrNull { it.minTrades }
        return if (next != null) {
            val range = next.minTrades - current.minTrades
            val gained = count - current.minTrades
            ((gained.toDouble() / range) * 100).toInt().coerceIn(0, 99)
        } else {
            // At ABSOLUTE tier. Use same log-scaled bar as the global layer.
            val beyond = count - current.minTrades
            val pct = (ln(1.0 + beyond.coerceAtLeast(0).toDouble()) * 5.0).toInt()
            pct.coerceIn(0, 99)  // NEVER 100 — infinite learning.
        }
    }

    /**
     * Snapshot of one layer's graduated-curriculum state. Used by the UI
     * (BrainNetworkView) and by the LLM (SentienceOrchestrator) so they can
     * reason about WHICH layers are green-fresh vs. which have real tenure.
     */
    data class LayerMaturity(
        val layerName: String,
        val level: CurriculumLevel,
        val levelProgress: Int,       // 0..99, never 100
        val trades: Int,
        val smoothedAccuracy: Double, // 0.0..1.0, Bayesian
        val isActive: Boolean,
        // V5.9.138 — REAL EDGE SIGNALS (not just hit-rate)
        val expectancyPct: Double,    // mean pnl% per trade; negative = bleeding
        val bestPct: Double,          // best single trade pnl% observed
        val worstPct: Double,         // worst single trade pnl% observed
        val sharpe: Double,           // rough per-trade Sharpe
    )

    /** Get one layer's maturity snapshot. */
    fun getLayerMaturity(layerName: String): LayerMaturity {
        val canonicalLayerName = normalizeLayerName(layerName)
        val m = layerPerformance[canonicalLayerName]
        return LayerMaturity(
            layerName        = canonicalLayerName,
            level            = getLayerLevel(canonicalLayerName),
            levelProgress    = getLayerLevelProgress(canonicalLayerName),
            trades           = m?.totalOutcomesRecorded ?: 0,
            smoothedAccuracy = getLayerAccuracy(canonicalLayerName),
            isActive         = m?.isLearning ?: false,
            expectancyPct    = m?.expectancyPct ?: 0.0,
            bestPct          = m?.pnlBestPct ?: 0.0,
            worstPct         = m?.pnlWorstPct ?: 0.0,
            sharpe           = m?.sharpe ?: 0.0,
        )
    }

    /** Maturity snapshot for every registered layer, for the BrainNetworkView. */
    fun getAllLayerMaturity(): Map<String, LayerMaturity> =
        REGISTERED_LAYERS.associateWith { getLayerMaturity(it) }
    
    /**
     * Reset all learning (use with caution!).
     */
    fun resetAllLearning() {
        layerPerformance.clear()
        winningCombinations.clear()
        losingCombinations.clear()
        approvalPatterns.clear()
        lastLevel = CurriculumLevel.FRESHMAN
        ErrorLogger.warn(TAG, "🔄 ALL EDUCATION DATA RESET")
    }

    /**
     * V5.9.354 — Copilot active intervention.
     *
     * When the Copilot detects sustained POISONED state (avg layer accuracy
     * stuck near 50% with negative expectancy after lots of trades), this
     * "shakes" the weak layers: nudges their accuracy back toward the 0.5
     * prior and zeros their winning/losing combination counts so they
     * re-explore. Strong layers (≥ 0.55 accuracy) are left alone.
     *
     * @param severity 0.0 = no-op, 1.0 = full reset toward neutral.
     */
    fun shakeWeakLayers(severity: Double = 0.5): Int {
        val s = severity.coerceIn(0.0, 1.0)
        if (s <= 0.0) return 0
        var shaken = 0
        layerPerformance.forEach { (_, m) ->
            if (m.totalOutcomesRecorded < 30) return@forEach
            val accRatio = m.accuracy / 100.0
            if (accRatio < 0.55) {
                // Interpolate successfulPredictions toward the 50% prior
                // (totalOutcomesRecorded / 2). Pulls the derived accuracy
                // back toward 0.5 without nuking the sample-count history.
                val neutralPreds = m.totalOutcomesRecorded / 2
                m.successfulPredictions = ((m.successfulPredictions * (1.0 - s) + neutralPreds * s)).toInt()
                    .coerceIn(0, m.totalOutcomesRecorded)
                shaken++
            }
        }
        if (shaken > 0) {
            ErrorLogger.warn(TAG, "🔧 SHAKE: Copilot nudged $shaken weak layers toward 0.5 prior (severity=${"%.2f".format(s)})")
        }
        return shaken
    }

    /**
     * V5.9.362 — LAYER AMNESTY (operator-triggered hard reset of poisoned weights)
     *
     * Brain has converged to bad after thousands of trades on a stale schema?
     * Amnesty pulls *every* registered layer's accuracy back to the 50% prior,
     * keeps the trade-count history (so maturity / curriculum survive), wipes
     * the winning/losing combination caches (so re-exploration can begin), and
     * preserves the raw `polarity` sign so the polarity-healing engine doesn't
     * have to re-discover inverse-correlated layers from scratch.
     *
     * This is the user-facing "Reset Bad Habits" button — strictly stronger
     * than `shakeWeakLayers` but weaker than `resetAllLearning` (which would
     * vaporise the curriculum / sample counts entirely).
     *
     * @return number of layers reset
     */
    fun layerAmnesty(): Int {
        var reset = 0
        layerPerformance.forEach { (_, m) ->
            // Force successfulPredictions to exactly 50% of total — neutral prior.
            val neutral = m.totalOutcomesRecorded / 2
            m.successfulPredictions = neutral
            // Pull the V5.9.138 quality-weighted edge score back to neutral too.
            // weightedHits / weightSum → 0.5 by setting weightedHits = weightSum/2.
            m.weightedHits = m.weightSum / 2.0
            // Reset trust multiplier so the bot stops trusting its old bad calls.
            m.trustMultiplier = 1.0
            reset++
        }
        // Drop pattern caches — the bot must re-learn winning combinations
        // from the new healthier baseline.
        winningCombinations.clear()
        losingCombinations.clear()
        approvalPatterns.clear()
        try { saveForced() } catch (_: Exception) {}
        ErrorLogger.warn(TAG, "🕊  LAYER AMNESTY: $reset layers pulled to 50% neutral prior; combo caches cleared")
        return reset
    }
    
    /**
     * Get trust multiplier for a specific layer.
     * Used by MetaCognitionAI and FinalDecisionGate.
     */
    fun getLayerTrustMultiplier(layerName: String): Double {
        val metrics = layerPerformance[layerName] ?: return 1.0
        
        // Not enough data - neutral trust
        if (metrics.totalOutcomesRecorded < 10) return 1.0
        
        return when {
            metrics.accuracy >= 70 -> 1.3   // Excellent - boost
            metrics.accuracy >= 60 -> 1.15  // Good - slight boost
            metrics.accuracy >= 50 -> 1.0   // Average - neutral
            metrics.accuracy >= 40 -> 0.85  // Below average - reduce
            else -> 0.7                      // Poor - significantly reduce
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE - Save/Load layer performance metrics
    // ═══════════════════════════════════════════════════════════════════════════
    
    private var ctx: android.content.Context? = null
    private const val PREFS_NAME = "education_sublayer_ai"

    // Debounce: only persist to SharedPreferences once every 30s to prevent
    // I/O storms when 25 layers all call save() during one trade outcome.
    private const val SAVE_DEBOUNCE_MS = 30_000L
    @Volatile private var lastSaveMs = 0L

    /**
     * Initialize with context for persistence.
     */
    fun init(context: android.content.Context) {
        ctx = context.applicationContext
        load()
        ErrorLogger.info(TAG, "📚 EducationSubLayerAI initialized | Layers: ${layerPerformance.size} | Total trades: ${getTotalTradesAcrossAllLayers()}")
    }
    
    /**
     * Save layer performance to SharedPreferences (debounced: max once per 30s).
     * Call saveForced() to bypass debounce (e.g. on reset or shutdown).
     */
    fun save() {
        val now = System.currentTimeMillis()
        if (now - lastSaveMs < SAVE_DEBOUNCE_MS) return
        saveForced()
    }

    /**
     * Immediately persist regardless of debounce timer.
     */
    fun saveForced() {
        val c = ctx ?: return
        lastSaveMs = System.currentTimeMillis()
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            val editor = prefs.edit()
            
            // Save each layer's metrics as JSON strings
            layerPerformance.forEach { (name, metrics) ->
                val json = org.json.JSONObject().apply {
                    put("totalOutcomesRecorded", metrics.totalOutcomesRecorded)
                    put("successfulPredictions", metrics.successfulPredictions)
                    put("lastRecordedTimestamp", metrics.lastRecordedTimestamp)
                    put("avgConfidenceOnWins", metrics.avgConfidenceOnWins)
                    put("avgConfidenceOnLosses", metrics.avgConfidenceOnLosses)
                    put("learningVelocity", metrics.learningVelocity)
                    put("trustMultiplier", metrics.trustMultiplier)
                    // V5.9.138 — quality-weighted learning fields
                    put("weightSum", metrics.weightSum)
                    put("weightedHits", metrics.weightedHits)
                    put("pnlSumPct", metrics.pnlSumPct)
                    put("pnlSumSqPct", metrics.pnlSumSqPct)
                    put("pnlBestPct", metrics.pnlBestPct)
                    put("pnlWorstPct", metrics.pnlWorstPct)
                }
                editor.putString("layer_$name", json.toString())
            }
            
            // Save layer names list
            editor.putStringSet("layer_names", layerPerformance.keys.toSet())

            // V5.9.139 — persist approval-pattern memory so good-behaviour
            // learning isn't lost on restart.
            try {
                val arr = org.json.JSONArray()
                approvalPatterns.forEach { (sig, rec) ->
                    arr.put(org.json.JSONObject().apply {
                        put("sig", sig)
                        put("wins", rec.wins)
                        put("losses", rec.losses)
                        put("pnlSumPct", rec.pnlSumPct)
                        put("pnlBestPct", rec.pnlBestPct)
                        put("pnlWorstPct", rec.pnlWorstPct)
                        put("lastSeen", rec.lastSeen)
                    })
                }
                editor.putString("approval_patterns", arr.toString())
            } catch (_: Exception) {}

            editor.apply()
            
            ErrorLogger.debug(TAG, "💾 Saved ${layerPerformance.size} layers to prefs")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Save error: ${e.message}")
        }
    }
    
    /**
     * Load layer performance from SharedPreferences.
     */
    private fun load() {
        val c = ctx ?: return
        try {
            val prefs = c.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            
            // Get saved layer names
            val layerNames = prefs.getStringSet("layer_names", emptySet()) ?: emptySet()
            
            layerNames.forEach { name ->
                val jsonStr = prefs.getString("layer_$name", null) ?: return@forEach
                try {
                    val json = org.json.JSONObject(jsonStr)
                    val metrics = LayerPerformanceMetrics(
                        layerName = name,
                        totalOutcomesRecorded = json.optInt("totalOutcomesRecorded", 0),
                        successfulPredictions = json.optInt("successfulPredictions", 0),
                        lastRecordedTimestamp = json.optLong("lastRecordedTimestamp", 0L),
                        avgConfidenceOnWins = json.optDouble("avgConfidenceOnWins", 50.0),
                        avgConfidenceOnLosses = json.optDouble("avgConfidenceOnLosses", 50.0),
                        learningVelocity = json.optDouble("learningVelocity", 1.0),
                        trustMultiplier = json.optDouble("trustMultiplier", 1.0),
                        // V5.9.138 — restore weighted fields; default to 0 for
                        // layers persisted before the upgrade, which makes
                        // getLayerAccuracy fall back to the binary Bayesian
                        // path until fresh outcomes arrive.
                        weightSum    = json.optDouble("weightSum",    0.0),
                        weightedHits = json.optDouble("weightedHits", 0.0),
                        pnlSumPct    = json.optDouble("pnlSumPct",    0.0),
                        pnlSumSqPct  = json.optDouble("pnlSumSqPct",  0.0),
                        pnlBestPct   = json.optDouble("pnlBestPct",   0.0),
                        pnlWorstPct  = json.optDouble("pnlWorstPct",  0.0),
                    )
                    layerPerformance[name] = metrics
                } catch (e: Exception) {
                    ErrorLogger.debug(TAG, "Load layer $name error: ${e.message}")
                }
            }
            
            ErrorLogger.info(TAG, "📂 Loaded ${layerPerformance.size} layers from prefs | Total trades: ${getTotalTradesAcrossAllLayers()}")

            // V5.9.139 — restore approval-pattern memory.
            try {
                val jsonStr = prefs.getString("approval_patterns", null)
                if (!jsonStr.isNullOrBlank()) {
                    val arr = org.json.JSONArray(jsonStr)
                    var restored = 0
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val sig = o.optString("sig")
                        if (sig.isBlank()) continue
                        approvalPatterns[sig] = ApprovalRecord(
                            wins         = o.optInt("wins", 0),
                            losses       = o.optInt("losses", 0),
                            pnlSumPct    = o.optDouble("pnlSumPct",   0.0),
                            pnlBestPct   = o.optDouble("pnlBestPct",  0.0),
                            pnlWorstPct  = o.optDouble("pnlWorstPct", 0.0),
                            lastSeen     = o.optLong("lastSeen", 0L),
                        )
                        restored++
                    }
                    if (restored > 0) {
                        ErrorLogger.info(TAG, "📂 Restored $restored approval patterns")
                    }
                }
            } catch (_: Exception) {}
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Load error: ${e.message}")
        }
    }
    
    /**
     * Reset all learned data (for testing).
     */
    fun reset() {
        layerPerformance.clear()
        saveForced()  // Bypass debounce on explicit reset
        ErrorLogger.info(TAG, "🧹 EducationSubLayerAI reset")
    }

    /**
     * V5.9.721 — EXPECTANCY RESET only.
     * Clears the pnlSumPct (used for the polarity-flip gate) and resets
     * totalOutcomesRecorded so contaminated expectancy from a bad run doesn't
     * cause all layers to flip when WR recovers above 30%.
     * Directional accuracy (successfulPredictions) is preserved — we keep
     * the learning about which direction each layer tends to vote, just
     * reset the financial magnitude that drives the flip gate.
     */
    fun resetExpectancy() {
        var count = 0
        layerPerformance.keys.forEach { layerName ->
            layerPerformance[layerName]?.let { m ->
                layerPerformance[layerName] = m.copy(
                    pnlSumPct = 0.0,
                    totalOutcomesRecorded = 0,
                )
                count++
            }
        }
        saveForced()
        ErrorLogger.info(TAG, "🧹 V5.9.721 resetExpectancy: cleared pnlSumPct for $count layers (accuracy preserved)")
    }
    
    /**
     * V5.7: Dispatch trade outcome to education layer for cross-layer learning
     * Called by PerpsLearningBridge when perps trades complete.
     */
    fun dispatchOutcome(
        mint: String,
        symbol: String,
        isWin: Boolean,
        pnlPct: Double,
        holdMinutes: Int,
        scoreCard: Any?,  // ScoreCard if available
    ) {
        try {
            // Record to all layers that contributed
            layerPerformance.keys.forEach { layerName ->
                val metrics = layerPerformance[layerName] ?: return@forEach
                val updated = metrics.copy(
                    totalSignals = metrics.totalSignals + 1,
                    accurateSignals = metrics.accurateSignals + if (isWin) 1 else 0,
                    totalContributions = metrics.totalContributions + 1,
                    lastUpdate = System.currentTimeMillis(),
                )
                layerPerformance[layerName] = updated
            }
            
            // Update curriculum progress
            val level = getCurrentCurriculumLevel()

            // ── V5.9.846 — wire 4 silently-dropped params ──
            // mint, symbol, holdMinutes, scoreCard were function parameters
            // that never appeared in the body. They carry the per-trade
            // forensic identity (which token? how long held? what was the
            // signal?). Without these, curriculum events were anonymous
            // and unfilterable.
            //
            // holdMinutes is the critical learning axis: a +50% gain held
            // for 30 minutes is a DIFFERENT pattern than +50% in 90s.
            // The bot's curriculum cannot grade hold-skill without it.
            val holdBucket = when {
                holdMinutes < 1   -> "FLASH"      // sub-minute scalp
                holdMinutes < 5   -> "SCALP"
                holdMinutes < 30  -> "SWING"
                holdMinutes < 120 -> "HOLD"
                else              -> "MARATHON"
            }
            // Update curriculum hold-skill ledger
            curriculumHoldStats.getOrPut(holdBucket) { AtomicInteger(0) }.incrementAndGet()
            if (isWin) {
                curriculumHoldWins.getOrPut(holdBucket) { AtomicInteger(0) }.incrementAndGet()
            }

            if (isWin && pnlPct >= 100) {
                ErrorLogger.info(TAG, "🎓 ${level.icon} MEGA WIN recorded: $symbol ($mint) +${pnlPct.toInt()}% | hold=${holdMinutes}m($holdBucket) | scoreCard=${scoreCard?.javaClass?.simpleName ?: "none"}")
            } else if (isWin && pnlPct >= 30) {
                ErrorLogger.debug(TAG, "🎓 ${level.icon} solid win: $symbol +${pnlPct.toInt()}% hold=${holdMinutes}m($holdBucket)")
            }

            save()
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "dispatchOutcome error: ${e.message}")
        }
    }
    
    /**
     * V5.7.3: Dispatch stock-specific learning for tokenized stocks
     * Called when tokenized stock perps trades complete.
     */
    fun dispatchStockLearning(
        stock: String,
        direction: String,
        isWin: Boolean,
        pnlPct: Double,
        leverage: Double,
    ) {
        try {
            // Update stock-specific metrics
            val stockKey = "STOCK_$stock"
            val metrics = layerPerformance.getOrPut(stockKey) {
                LayerPerformanceMetrics(
                    layerName = stockKey,
                    totalSignals = 0,
                    accurateSignals = 0,
                    avgContribution = 0.0,
                    totalContributions = 0,
                    learningRate = 0.02,  // Higher learning rate for stocks
                    lastUpdate = System.currentTimeMillis(),
                )
            }
            
            val updated = metrics.copy(
                totalSignals = metrics.totalSignals + 1,
                accurateSignals = metrics.accurateSignals + if (isWin) 1 else 0,
                avgContribution = ((metrics.avgContribution * metrics.totalContributions) + pnlPct) / (metrics.totalContributions + 1),
                totalContributions = metrics.totalContributions + 1,
                lastUpdate = System.currentTimeMillis(),
            )
            layerPerformance[stockKey] = updated
            
            // Update direction-specific learning
            val directionKey = "STOCK_${stock}_$direction"
            val dirMetrics = layerPerformance.getOrPut(directionKey) {
                LayerPerformanceMetrics(
                    layerName = directionKey,
                    totalSignals = 0,
                    accurateSignals = 0,
                    avgContribution = 0.0,
                    totalContributions = 0,
                    learningRate = 0.025,
                    lastUpdate = System.currentTimeMillis(),
                )
            }
            
            layerPerformance[directionKey] = dirMetrics.copy(
                totalSignals = dirMetrics.totalSignals + 1,
                accurateSignals = dirMetrics.accurateSignals + if (isWin) 1 else 0,
                avgContribution = ((dirMetrics.avgContribution * dirMetrics.totalContributions) + pnlPct) / (dirMetrics.totalContributions + 1),
                totalContributions = dirMetrics.totalContributions + 1,
                lastUpdate = System.currentTimeMillis(),
            )
            
            // Log significant stock lessons
            if (isWin && pnlPct >= 20) {
                ErrorLogger.info(TAG, "📈 Stock Lesson: $stock $direction +${pnlPct.toInt()}% @ ${leverage.toInt()}x")
            } else if (!isWin && pnlPct <= -10) {
                ErrorLogger.info(TAG, "📉 Stock Lesson: $stock $direction ${pnlPct.toInt()}% @ ${leverage.toInt()}x (learning from loss)")
            }
            
            save()
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "dispatchStockLearning error: ${e.message}")
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // V5.9.170 — UNIVERSAL LEARNING FIREHOSE
    // ─────────────────────────────────────────────────────────────────────────
    // Any trader / layer / scanner / tool anywhere in the full AATE universe
    // can dump its observation into this bus. On trade close, we fold the
    // entry reason + every hold reason accumulated during the position's life
    // back into reasonStats, so the bot permanently learns "what I bought for,
    // why I held, why I sold, why I lost" across Meme + Perps + Stocks +
    // Forex + Metals + Commodities + every single trader class.
    //
    //   recordEntryReason(mint, source, reason, scoreHint)
    //   recordHoldReason(mint, holdReason)
    //   recordScanDecision(source, mintKey, verdict, reason)
    //   recordLayerVote(layerName, voteValue, context)
    //   recordMissedOpportunity(source, mint, missedReason, laterPnlPct)
    //   recordGeneralSignal(namespace, key, tag)
    //
    // On close, recordTradeOutcomeAcrossAllLayers automatically pulls the
    // packet and updates reasonStats with win/loss + pnl magnitude — so the
    // LLM / dashboards can ask "which entry reasons actually print money?"
    // ═══════════════════════════════════════════════════════════════════════════

    data class ReasonPacket(
        val mint: String,
        val traderSource: String,
        val entryReason: String,
        val holdReasons: java.util.concurrent.ConcurrentLinkedQueue<String> = java.util.concurrent.ConcurrentLinkedQueue(),
        val entryTs: Long = System.currentTimeMillis(),
        val scoreHint: Double = 0.0,
    )

    data class ReasonStat(
        var count: Int = 0,
        var wins: Int = 0,
        var losses: Int = 0,
        var pnlSumPct: Double = 0.0,
        var pnlBestPct: Double = 0.0,
        var pnlWorstPct: Double = 0.0,
        var lastSeenMs: Long = 0L,
    ) {
        val winRate: Double get() = if (count == 0) 0.0 else wins.toDouble() / count
        val avgPnlPct: Double get() = if (count == 0) 0.0 else pnlSumPct / count
    }

    data class SignalCounter(
        var count: Int = 0,
        var wins: Int = 0,
        var losses: Int = 0,
        var totalPnl: Double = 0.0,
        var lastMs: Long = 0L,
    )

    private val openReasonPackets = ConcurrentHashMap<String, ReasonPacket>()
    private val reasonStats       = ConcurrentHashMap<String, ReasonStat>()
    private val signalStats       = ConcurrentHashMap<String, SignalCounter>()
    private const val MAX_HOLD_REASONS_PER_PACKET = 64

    /**
     * Stamp an entry packet the moment a trader fires a buy (or perps open).
     * `source` is canonical: "Meme", "Moonshot", "ShitCoin", "BlueChip",
     * "Quality", "Treasury", "Sniper", "CryptoAlt", "Stocks", "Forex",
     * "Metals", "Commodities", "LLMChat", "Network", etc.
     */
    fun recordEntryReason(
        mint: String,
        traderSource: String,
        reason: String,
        scoreHint: Double = 0.0,
    ) {
        if (mint.isBlank()) return
        val clean = reason.trim().take(512).ifBlank { "UNSPECIFIED" }
        openReasonPackets[mint] = ReasonPacket(
            mint = mint,
            traderSource = traderSource.ifBlank { "UNKNOWN" },
            entryReason = clean,
            scoreHint = scoreHint,
        )
        // Immediately count the entry as a signal event (no outcome yet).
        bumpSignal("entry|$traderSource|$clean")
    }

    /**
     * Append a hold reason to the open packet (dedupe adjacent duplicates;
     * bounded to MAX_HOLD_REASONS_PER_PACKET so pathological loops can't
     * grow unbounded).
     */
    fun recordHoldReason(mint: String, holdReason: String) {
        if (mint.isBlank()) return
        val packet = openReasonPackets[mint] ?: return
        val clean = holdReason.trim().take(256).ifBlank { return }
        val last = packet.holdReasons.lastOrNull()
        if (last == clean) return  // dedupe
        packet.holdReasons.add(clean)
        while (packet.holdReasons.size > MAX_HOLD_REASONS_PER_PACKET) {
            packet.holdReasons.poll()
        }
        bumpSignal("hold|${packet.traderSource}|$clean")
    }

    /**
     * Record a scan / candidate decision (pass, fail, veto, approve, skip).
     * Fed from discovery, scoring gates, veto layers — every pass/fail.
     */
    fun recordScanDecision(
        traderSource: String,
        mintOrSymbol: String,
        verdict: String,
        reason: String,
    ) {
        val cleanVerdict = verdict.trim().take(32).ifBlank { "UNKNOWN" }
        val cleanReason  = reason.trim().take(128).ifBlank { "UNSPECIFIED" }
        bumpSignal("scan|${traderSource}|$cleanVerdict|$cleanReason")
    }

    /**
     * Record a single AI-layer vote. Category is free-form ("entry", "exit",
     * "hold", "scale"). Fed from UnifiedScorer, trader sub-AIs, symbolic
     * reasoner, reflex layer, etc.
     */
    fun recordLayerVote(layerName: String, voteValue: Int, category: String = "entry") {
        val bucket = when {
            voteValue >= 3  -> "BULL"
            voteValue >= 1  -> "WEAK_BULL"
            voteValue <= -3 -> "BEAR"
            voteValue <= -1 -> "WEAK_BEAR"
            else            -> "NEUTRAL"
        }
        bumpSignal("vote|$layerName|$category|$bucket")
    }

    /**
     * Regret tracking — record a candidate we passed on that later ripped or
     * dumped, so we learn to stop skipping similar setups (or to keep
     * skipping them if they dump).
     */
    fun recordMissedOpportunity(
        traderSource: String,
        mintOrSymbol: String,
        missedReason: String,
        laterPnlPct: Double,
    ) {
        val clean = missedReason.trim().take(128).ifBlank { "UNSPECIFIED" }
        val key = "missed|$traderSource|$clean"
        val c = signalStats.getOrPut(key) { SignalCounter() }
        c.count++
        c.totalPnl += laterPnlPct
        c.lastMs = System.currentTimeMillis()
        if (laterPnlPct > 0) c.wins++ else c.losses++
    }

    /**
     * Ultra-generic firehose — any code path anywhere in the app can call
     * this to feed an observation into the education layer. Use sparingly
     * and with stable namespaces ("whale.spike", "regime.shift", etc).
     */
    fun recordGeneralSignal(namespace: String, key: String, tag: String = "") {
        val composed = buildString {
            append("gen|"); append(namespace)
            if (key.isNotBlank()) { append("|"); append(key.take(64)) }
            if (tag.isNotBlank()) { append("|"); append(tag.take(64)) }
        }
        bumpSignal(composed)
    }

    private fun bumpSignal(key: String) {
        val c = signalStats.getOrPut(key) { SignalCounter() }
        c.count++
        c.lastMs = System.currentTimeMillis()
        // Prune if it grows out of hand (keep the hottest 5000 keys).
        if (signalStats.size > 5000) {
            try {
                val cutoff = System.currentTimeMillis() - 14L * 24 * 3600_000
                signalStats.entries.removeIf { it.value.lastMs < cutoff }
            } catch (_: Exception) {}
        }
    }

    /**
     * Fold an outcome into reasonStats. Called from
     * recordTradeOutcomeAcrossAllLayers when the trade closes. Merges the
     * stamped entry reason + every hold reason + the explicit exit reason
     * into per-reason win/loss accounting.
     */
    internal fun applyOutcomeToReasonStats(outcome: TradeOutcomeData) {
        val packet = openReasonPackets.remove(outcome.mint)
        val source = outcome.traderSource.ifBlank { packet?.traderSource ?: "UNKNOWN" }
        val isWin  = outcome.isWin
        val pnl    = outcome.pnlPct

        // Entry reason
        val entryReason = outcome.entryReason.ifBlank { packet?.entryReason ?: "" }
        if (entryReason.isNotBlank()) {
            tallyReason("entry|$source|$entryReason", isWin, pnl)
        }

        // Hold reasons
        val holds: Collection<String> = when {
            outcome.holdReasons.isNotEmpty() -> outcome.holdReasons
            packet != null                    -> packet.holdReasons.toList()
            else                               -> emptyList()
        }
        holds.forEach { h ->
            tallyReason("hold|$source|$h", isWin, pnl)
        }

        // Exit reason
        if (outcome.exitReason.isNotBlank()) {
            tallyReason("exit|$source|${outcome.exitReason}", isWin, pnl)
        }

        // Loss reason (if populated)
        if (!isWin && outcome.lossReason.isNotBlank()) {
            tallyReason("loss|$source|${outcome.lossReason}", isWin, pnl)
        }

        // Trader-level aggregate
        tallyReason("trader|$source|TOTAL", isWin, pnl)
    }

    private fun tallyReason(key: String, isWin: Boolean, pnlPct: Double) {
        val s = reasonStats.getOrPut(key) { ReasonStat() }
        s.count++
        if (isWin) s.wins++ else s.losses++
        s.pnlSumPct += pnlPct
        if (pnlPct > s.pnlBestPct)  s.pnlBestPct  = pnlPct
        if (pnlPct < s.pnlWorstPct) s.pnlWorstPct = pnlPct
        s.lastSeenMs = System.currentTimeMillis()
        if (reasonStats.size > 8000) {
            try {
                val cutoff = System.currentTimeMillis() - 30L * 24 * 3600_000
                reasonStats.entries.removeIf { it.value.lastSeenMs < cutoff }
            } catch (_: Exception) {}
        }
    }

    /**
     * Top-N winning reasons across a trader source. Null source = everyone.
     */
    fun getTopWinningReasons(traderSource: String? = null, limit: Int = 15): List<Pair<String, ReasonStat>> {
        return reasonStats.entries.asSequence()
            .filter { it.value.count >= 3 }
            .filter { traderSource == null || it.key.contains("|$traderSource|") }
            .sortedByDescending { it.value.winRate * kotlin.math.ln((it.value.count + 1).toDouble()) }
            .take(limit)
            .map { it.key to it.value }
            .toList()
    }

    fun getTopLosingReasons(traderSource: String? = null, limit: Int = 15): List<Pair<String, ReasonStat>> {
        return reasonStats.entries.asSequence()
            .filter { it.value.count >= 3 }
            .filter { traderSource == null || it.key.contains("|$traderSource|") }
            .sortedBy { it.value.winRate * kotlin.math.ln((it.value.count + 1).toDouble()) }
            .take(limit)
            .map { it.key to it.value }
            .toList()
    }

    /** Snapshot for UI / LLM introspection. */
    fun getReasonLearningSnapshot(): Map<String, Any> = mapOf(
        "openPackets" to openReasonPackets.size,
        "reasonKeys"  to reasonStats.size,
        "signalKeys"  to signalStats.size,
        "topWinners"  to getTopWinningReasons(limit = 5).map { (k, s) ->
            mapOf("key" to k, "winRate" to s.winRate, "count" to s.count, "avgPnl" to s.avgPnlPct)
        },
        "topLosers"   to getTopLosingReasons(limit = 5).map { (k, s) ->
            mapOf("key" to k, "winRate" to s.winRate, "count" to s.count, "avgPnl" to s.avgPnlPct)
        },
    )

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.9.175 — EDGE LEDGER
    // ─────────────────────────────────────────────────────────────────────────
    // Twin of the reasoning firehose that answers the two questions every
    // trader wants: "which setups did I approve that paid off?" and "which
    // setups did I veto that I should have taken?". The blocked-wins half
    // is fed by recordMissedOpportunity; the approval-wins half is the
    // "trader|<source>|TOTAL" and entry-reason rows already aggregated in
    // reasonStats. Returns a flat list of {key, count, wins, avgPnl, tag}
    // so a UI adapter can render either side with one RecyclerView.
    // ═══════════════════════════════════════════════════════════════════════════

    data class EdgeRow(
        val key: String,
        val count: Int,
        val wins: Int,
        val losses: Int,
        val winRate: Double,
        val avgPnl: Double,
        val tag: String,    // "APPROVED_WIN", "APPROVED_LOSS", "BLOCKED_WIN", "BLOCKED_LOSS"
    )

    /**
     * Returns the Edge Ledger split into two ranked lists:
     *   approvedWinners: entry/exit reasons we took that won most often
     *   blockedWinners:  misses we regret — setups we vetoed that printed
     */
    fun getEdgeLedger(limit: Int = 20): Map<String, List<EdgeRow>> {
        val approved = reasonStats.entries
            .filter { it.key.startsWith("entry|") || it.key.startsWith("exit|") }
            .filter { it.value.count >= 3 }
            .map {
                val tag = if (it.value.winRate >= 0.5) "APPROVED_WIN" else "APPROVED_LOSS"
                EdgeRow(
                    key = it.key, count = it.value.count,
                    wins = it.value.wins, losses = it.value.losses,
                    winRate = it.value.winRate, avgPnl = it.value.avgPnlPct,
                    tag = tag,
                )
            }
            .sortedByDescending { it.winRate * kotlin.math.ln((it.count + 1).toDouble()) }
            .take(limit)

        val blocked = signalStats.entries
            .filter { it.key.startsWith("missed|") }
            .filter { it.value.count >= 1 }
            .map {
                val avg = if (it.value.count > 0) it.value.totalPnl / it.value.count else 0.0
                val wr = if (it.value.count > 0) it.value.wins.toDouble() / it.value.count else 0.0
                val tag = if (avg > 0) "BLOCKED_WIN" else "BLOCKED_LOSS"
                EdgeRow(
                    key = it.key, count = it.value.count,
                    wins = it.value.wins, losses = it.value.losses,
                    winRate = wr, avgPnl = avg, tag = tag,
                )
            }
            .sortedByDescending { it.avgPnl }
            .take(limit)

        return mapOf(
            "approvedWinners" to approved,
            "blockedWinners"  to blocked,
        )
    }

    /**
     * V5.7.3: Get stock-specific learning statistics
     */
    fun getStockLearningStats(stock: String): Map<String, Any> {
        val stockKey = "STOCK_$stock"
        val metrics = layerPerformance[stockKey]
        
        return if (metrics != null) {
            mapOf(
                "totalTrades" to metrics.totalSignals,
                "wins" to metrics.accurateSignals,
                "winRate" to if (metrics.totalSignals > 0) (metrics.accurateSignals * 100.0 / metrics.totalSignals) else 0.0,
                "avgPnl" to metrics.avgContribution,
                "longWinRate" to (layerPerformance["${stockKey}_LONG"]?.let { 
                    if (it.totalSignals > 0) it.accurateSignals * 100.0 / it.totalSignals else 0.0 
                } ?: 0.0),
                "shortWinRate" to (layerPerformance["${stockKey}_SHORT"]?.let {
                    if (it.totalSignals > 0) it.accurateSignals * 100.0 / it.totalSignals else 0.0
                } ?: 0.0),
            )
        } else {
            mapOf(
                "totalTrades" to 0,
                "wins" to 0,
                "winRate" to 0.0,
                "avgPnl" to 0.0,
                "longWinRate" to 0.0,
                "shortWinRate" to 0.0,
            )
        }
    }

    /**
     * V5.9.211 — Lightweight sentience hook for traders that lack full UnifiedScorer context
     * (MoonshotTraderAI, ShitCoinTraderAI, PerpsTraderAI, ForexTrader, MetalsTrader,
     *  CommoditiesTrader, TokenizedStockTrader).
     *
     * Creates a minimal TradeOutcomeData and routes it through the full layer-learning
     * pipeline so every closed trade — regardless of source — updates all 41 layers.
     *
     * @param symbol     Ticker symbol or contract name
     * @param mint       Token mint / unique ID (symbol if none)
     * @param pnlPct     Final PnL percentage (signed)
     * @param holdMins   Hold duration in minutes
     * @param traderTag  Source tag e.g. "MOONSHOT", "SHITCOIN", "PERPS", "FOREX"
     * @param exitReason Human-readable exit reason string
     */
    fun recordSimpleTradeOutcome(
        symbol: String,
        mint: String = symbol,
        pnlPct: Double,
        holdMins: Double,
        traderTag: String,
        exitReason: String = "CLOSED",
        entryTimeMs: Long = 0L,
    ) {
        try {
            val outcome = TradeOutcomeData(
                mint               = mint.ifEmpty { symbol },
                symbol             = symbol,
                tokenName          = symbol,
                pnlPct             = pnlPct,
                holdTimeMinutes    = holdMins.coerceAtLeast(0.0),
                entryTimeMs        = entryTimeMs,
                exitReason         = exitReason,
                entryPhase         = "LIVE",
                tradingMode        = traderTag,
                discoverySource    = traderTag,
                setupQuality       = if (pnlPct >= 5.0) "HIGH" else if (pnlPct >= 1.0) "MEDIUM" else "LOW",
                entryMcapUsd       = 0.0,
                exitMcapUsd        = 0.0,
                tokenAgeMinutes    = 0.0,
                buyRatioPct        = 50.0,
                volumeUsd          = 0.0,
                liquidityUsd       = 0.0,
                holderCount        = 0,
                topHolderPct       = 0.0,
                holderGrowthRate   = 0.0,
                devWalletPct       = 0.0,
                bondingCurveProgress = 0.0,
                rugcheckScore      = 0.0,
                emaFanState        = "UNKNOWN",
                entryScore         = 50.0,
                priceFromAth       = 0.0,
                maxGainPct         = pnlPct.coerceAtLeast(0.0),
                maxDrawdownPct     = (-pnlPct).coerceAtLeast(0.0),
                timeToPeakMins     = holdMins * 0.6,
                traderSource       = traderTag,
            )
            recordTradeOutcomeAcrossAllLayers(outcome)
        } catch (e: Exception) {
            ErrorLogger.debug("EduSimple", "recordSimpleTradeOutcome error [$traderTag]: ${e.message}")
        }
    }

}
