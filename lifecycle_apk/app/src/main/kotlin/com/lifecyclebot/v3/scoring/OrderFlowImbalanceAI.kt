package com.lifecyclebot.v3.scoring

import com.lifecyclebot.v3.core.TradingContext
import com.lifecyclebot.v3.scanner.CandidateSnapshot
import com.lifecyclebot.engine.ErrorLogger
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * V3.2 Order Flow Imbalance AI
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * Detects buy/sell pressure imbalance BEFORE price moves:
 * 
 * IMBALANCE TYPES:
 * - STRONG_BUY_PRESSURE:  Buy vol >> Sell vol, price likely to rise
 * - BUY_PRESSURE:         Moderate buy dominance
 * - BALANCED:             Equal pressure, no edge
 * - SELL_PRESSURE:        Moderate sell dominance  
 * - STRONG_SELL_PRESSURE: Sell vol >> Buy vol, price likely to drop
 * 
 * SPECIAL PATTERNS:
 * - ABSORPTION: Large buys being absorbed (sellers soaking up demand) = BEARISH
 * - EXHAUSTION: Buying slowing after pump = top forming
 * - ACCUMULATION: Quiet buying in narrow range = bullish setup
 * - DISTRIBUTION: Hidden selling in narrow range = bearish setup
 * 
 * CROSS-TALK INTEGRATION:
 * - WhaleTrackerAI: Whale sells + distribution = COORDINATED DUMP
 * - LiquidityDepthAI: Sell pressure + thin liquidity = DANGER
 * - MomentumPredictorAI: Strong buy flow + momentum = PUMP CONFIRMATION
 * 
 * DATA SOURCES:
 * - Volume delta (buy vol - sell vol) from candle data
 * - Trade count delta if available
 * - Price vs volume divergence detection
 */
object OrderFlowImbalanceAI {
    
    private const val TAG = "OrderFlowAI"

    // V5.0.4111 — learning brain. Features: entryBoost normalized, buy/sell
    // volume ratio, sample density.
    private val brain = com.lifecyclebot.engine.LayerBrain.register("OrderFlowImbalanceAI", nFeatures = 3)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA STRUCTURES
    // ═══════════════════════════════════════════════════════════════════════════
    
    enum class FlowState {
        STRONG_BUY_PRESSURE,   // Delta > +40%
        BUY_PRESSURE,          // Delta +15% to +40%
        BALANCED,              // Delta -15% to +15%
        SELL_PRESSURE,         // Delta -40% to -15%
        STRONG_SELL_PRESSURE   // Delta < -40%
    }
    
    enum class FlowPattern {
        NORMAL,           // Standard flow
        ABSORPTION,       // Large buys being absorbed (bearish)
        EXHAUSTION,       // Buying slowing after pump (top)
        ACCUMULATION,     // Quiet buying in range (bullish)
        DISTRIBUTION,     // Hidden selling in range (bearish)
        CLIMAX_BUY,       // Extreme buy volume spike (often top)
        CLIMAX_SELL,      // Extreme sell volume spike (often bottom)
        DIVERGENCE_BULL,  // Price down but buying increasing
        DIVERGENCE_BEAR   // Price up but selling increasing
    }
    
    data class FlowSignal(
        val state: FlowState,
        val pattern: FlowPattern,
        val buyVolumePct: Double,        // Buy volume as % of total
        val sellVolumePct: Double,       // Sell volume as % of total
        val deltaScore: Double,          // -100 to +100
        val absorptionLevel: Double,     // 0-100, higher = more absorption
        val cumulativeDelta: Double,     // Running sum of deltas
        val entryBoost: Int,             // Score adjustment
        val exitUrgency: Double,         // 0-100, higher = exit faster
        val reason: String
    )
    
    // Per-token flow tracking
    private data class FlowHistory(
        val deltas: ArrayDeque<Double> = ArrayDeque(100),
        val volumes: ArrayDeque<Double> = ArrayDeque(100),
        val prices: ArrayDeque<Double> = ArrayDeque(100),
        var cumulativeDelta: Double = 0.0,
        var lastState: FlowState = FlowState.BALANCED,
        var absorptionCandles: Int = 0,
        var lastUpdate: Long = 0
    )
    /** V5.0.9838 — the last signal per coin, and the bar it was read at (0 for a signal from a caller's own window). */
    private class Held9838(val atMs: Long, val absorptionCandles: Int, val signal: FlowSignal, val barEndMs: Long = 0L)
    private val tokenFlow = ConcurrentHashMap<String, Held9838>()
    /** V5.0.8309 — per-mint residue: MintResidue8309 drops keys of mints that are no longer live (MemoryGuard7977). */
    internal fun residueMap8309(): java.util.concurrent.ConcurrentHashMap<String, *> = tokenFlow
    
    // Stats
    private val totalAnalyses = AtomicInteger(0)
    private val absorptionsDetected = AtomicInteger(0)
    private val divergencesDetected = AtomicInteger(0)
    private val climaxesDetected = AtomicInteger(0)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MAIN ANALYSIS
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Analyze order flow for a token from one window of its bars (oldest first).
     *
     * V5.0.9838 — pure on the window it is given. The history is the window's own bars: one delta, close and volume per
     * bar, a cumulative delta that is the window's net SOL share (-100..+100), and an absorption streak that is the run of
     * the newest bars where buyers led and the price did not rise. Before, every call appended its whole window again, so
     * the history held the same bars once per call and the cumulative delta grew with the number of calls.
     *
     * @param buyVolumes SOL (or volume) bought per bar
     * @param sellVolumes SOL (or volume) sold per bar
     * @param prices close per bar
     */
    fun analyze(
        mint: String,
        symbol: String,
        buyVolumes: List<Double>,
        sellVolumes: List<Double>,
        prices: List<Double>
    ): FlowSignal {
        totalAnalyses.incrementAndGet()
        
        if (buyVolumes.size < 3 || sellVolumes.size < 3) {
            return defaultSignal("Insufficient data")
        }
        val n = minOf(buyVolumes.size, sellVolumes.size)
        val buys = buyVolumes.takeLast(n); val sells = sellVolumes.takeLast(n)
        val history = FlowHistory()
        history.lastUpdate = System.currentTimeMillis()
        for (i in 0 until n) {
            val total = buys[i] + sells[i]
            history.deltas.addLast(if (total > 0) ((buys[i] - sells[i]) / total) * 100.0 else 0.0)
            history.volumes.addLast(total)
        }
        prices.takeLast(100).forEach { history.prices.addLast(it) }
        history.cumulativeDelta = netSharePct9838(buys, sells)
        history.absorptionCandles = absorbedRun9838(buys, sells, prices)

        // Current state: the last five bars' net SOL share (bars with no trade carry no weight)
        val avgDelta = netSharePct9838(buys.takeLast(5), sells.takeLast(5))
        val state = classifyState(avgDelta)
        val pattern = detectPattern(history, avgDelta, prices)

        val totalRecent = buys.takeLast(5).sum() + sells.takeLast(5).sum()
        val buyPct = if (totalRecent > 0) (buys.takeLast(5).sum() / totalRecent) * 100.0 else 50.0
        val sellPct = 100.0 - buyPct

        val absorptionLevel = calculateAbsorption(history, avgDelta, prices.takeLast(5))
        if (absorptionLevel > 60 && history.absorptionCandles >= 3) absorptionsDetected.incrementAndGet()
        history.lastState = state

        val entryBoost = calculateEntryBoost(state, pattern, absorptionLevel)
        val exitUrgency = calculateExitUrgency(state, pattern, absorptionLevel)
        val reason = buildReason(state, pattern, avgDelta, absorptionLevel)

        if (pattern in listOf(FlowPattern.ABSORPTION, FlowPattern.DISTRIBUTION, FlowPattern.CLIMAX_SELL)) {
            ErrorLogger.debug(TAG, "⚠️ FLOW WARNING: $symbol | ${pattern.name} | delta=${avgDelta.toInt()}%")
        }

        val signal = FlowSignal(
            state = state,
            pattern = pattern,
            buyVolumePct = buyPct,
            sellVolumePct = sellPct,
            deltaScore = avgDelta,
            absorptionLevel = absorptionLevel,
            cumulativeDelta = history.cumulativeDelta,
            entryBoost = entryBoost,
            exitUrgency = exitUrgency,
            reason = reason
        )
        tokenFlow[mint] = Held9838(history.lastUpdate, history.absorptionCandles, signal)
        return signal
    }

    /** Pure (V5.0.9838): net SOL share of [buys] over [sells], -100..+100; 0 with no volume. */
    internal fun netSharePct9838(buys: List<Double>, sells: List<Double>): Double {
        val b = buys.sum(); val s = sells.sum()
        return if (b + s > 0.0) (b - s) / (b + s) * 100.0 else 0.0
    }

    /** Pure (V5.0.9838): newest bars in a row where buyers led (net share over 25%) and the close did not rise. */
    internal fun absorbedRun9838(buys: List<Double>, sells: List<Double>, closes: List<Double>): Int {
        val n = minOf(buys.size, sells.size, closes.size)
        if (n < 2) return 0
        val off = closes.size - n
        var run = 0
        for (i in n - 1 downTo 1) {
            val t = buys[buys.size - n + i] + sells[sells.size - n + i]
            val d = if (t > 0.0) (buys[buys.size - n + i] - sells[sells.size - n + i]) / t * 100.0 else 0.0
            if (d > 25.0 && closes[off + i] <= closes[off + i - 1]) run++ else break
        }
        return run
    }

    /** V5.0.9838 — [mint]'s order flow on its own trades now (its last [CoinTapeWindow9838.BARS] bars, SOL bought and sold). */
    fun forCoin9838(mint: String, symbol: String = "", nowMs: Long = System.currentTimeMillis()): FlowSignal {
        val w = CoinTapeWindow9838.read(mint, nowMs) ?: return defaultSignal("No tape window (fewer than ${CoinTapeWindow9838.MIN_TRADED_BARS} traded bars)")
        tokenFlow[mint]?.let { if (it.barEndMs == w.endMs) return it.signal }
        val sig = analyze(mint, symbol, w.buySol.asList(), w.sellSol.asList(), w.close.asList())
        tokenFlow[mint]?.let { tokenFlow[mint] = Held9838(it.atMs, it.absorptionCandles, it.signal, w.endMs) }
        return sig
    }
    
    /**
     * Quick flow check for a token.
     */
    fun getFlowState(mint: String): FlowState {
        return forCoin9838(mint).state
    }
    
    /**
     * Check cumulative delta trend.
     */
    fun getCumulativeDelta(mint: String): Double {
        return forCoin9838(mint).cumulativeDelta
    }
    
    /**
     * Check if absorption is happening (bearish).
     */
    fun isAbsorbing(mint: String): Boolean {
        forCoin9838(mint)
        return (tokenFlow[mint]?.absorptionCandles ?: 0) >= 3
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CALCULATIONS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun classifyState(delta: Double): FlowState {
        return when {
            delta > 40 -> FlowState.STRONG_BUY_PRESSURE
            delta > 15 -> FlowState.BUY_PRESSURE
            delta > -15 -> FlowState.BALANCED
            delta > -40 -> FlowState.SELL_PRESSURE
            else -> FlowState.STRONG_SELL_PRESSURE
        }
    }
    
    private fun detectPattern(history: FlowHistory, delta: Double, prices: List<Double>): FlowPattern {
        val recentDeltas = history.deltas.toList().takeLast(10)
        val recentPrices = history.prices.toList().takeLast(10)
        val recentVolumes = history.volumes.toList().takeLast(10)
        
        if (recentDeltas.size < 5 || recentPrices.size < 5) return FlowPattern.NORMAL
        
        // Absorption: High buy delta but price not moving up
        val priceChange = if (recentPrices.first() > 0) {
            ((recentPrices.last() - recentPrices.first()) / recentPrices.first()) * 100
        } else 0.0
        
        if (delta > 25 && priceChange < 2) {
            return FlowPattern.ABSORPTION
        }
        
        // Climax detection: Extreme volume with extreme delta
        val avgVol = recentVolumes.dropLast(2).average()
        val recentVol = recentVolumes.takeLast(2).average()
        if (avgVol > 0 && recentVol / avgVol > 3.0) {
            climaxesDetected.incrementAndGet()
            return if (delta > 30) FlowPattern.CLIMAX_BUY else if (delta < -30) FlowPattern.CLIMAX_SELL else FlowPattern.NORMAL
        }
        
        // Exhaustion: Delta declining after being positive
        val firstHalfDelta = recentDeltas.take(5).average()
        val secondHalfDelta = recentDeltas.takeLast(5).average()
        if (firstHalfDelta > 20 && secondHalfDelta < firstHalfDelta - 15) {
            return FlowPattern.EXHAUSTION
        }
        
        // Divergence: Price and delta moving opposite
        val priceTrend = if (recentPrices.size >= 5) {
            recentPrices.takeLast(3).average() - recentPrices.take(3).average()
        } else 0.0
        
        val deltaTrend = if (recentDeltas.size >= 5) {
            recentDeltas.takeLast(3).average() - recentDeltas.take(3).average()
        } else 0.0
        
        if (priceTrend < 0 && deltaTrend > 10) {
            divergencesDetected.incrementAndGet()
            return FlowPattern.DIVERGENCE_BULL  // Price down but buying increasing
        }
        
        if (priceTrend > 0 && deltaTrend < -10) {
            divergencesDetected.incrementAndGet()
            return FlowPattern.DIVERGENCE_BEAR  // Price up but selling increasing
        }
        
        // Accumulation: Low volatility, slightly positive delta
        val priceRange = recentPrices.maxOrNull()?.minus(recentPrices.minOrNull() ?: 0.0) ?: 0.0
        val avgPrice = recentPrices.average()
        val rangeRatio = if (avgPrice > 0) priceRange / avgPrice * 100 else 0.0
        
        if (rangeRatio < 5 && delta in 5.0..25.0) {
            return FlowPattern.ACCUMULATION
        }
        
        // Distribution: Low volatility, slightly negative delta
        if (rangeRatio < 5 && delta in -25.0..-5.0) {
            return FlowPattern.DISTRIBUTION
        }
        
        return FlowPattern.NORMAL
    }
    
    /**
     * V5.0.9838 — absorption: buyers lead but the price does not rise. Before, the "expected move" was the window's buy
     * total divided by 1000 in whatever unit the feeder passed (USD volume, SOL, or a trade count), so the level was 100
     * whenever the price dipped and 0 whenever it rose, whatever the flow. Now it is the last five bars' net buy share
     * ([netDelta], -100..+100) that did not lift the price: full weight when the price fell or held, cut by 20 points
     * per 1% the price did rise, none once it rose 5% or when sellers led.
     */
    private fun calculateAbsorption(history: FlowHistory, netDelta: Double, recentPrices: List<Double>): Double {
        if (recentPrices.size < 3) return 0.0
        val priceChange = if (recentPrices.first() > 0) {
            ((recentPrices.last() - recentPrices.first()) / recentPrices.first()) * 100
        } else 0.0
        val baseAbsorption = if (netDelta > 15.0)
            (netDelta * 2.0 - priceChange.coerceAtLeast(0.0) * 20.0).coerceIn(0.0, 100.0) else 0.0

        // V5.9.838 — a streak of absorbed bars is a stronger distribution read; sellers leading the whole window
        // under a short buy spike is the dead-cat case. Both add to the base and stay inside 0..100.
        val streakBoost = when {
            history.absorptionCandles >= 5 -> 20.0
            history.absorptionCandles >= 3 -> 12.0
            history.absorptionCandles >= 1 -> 5.0
            else -> 0.0
        }
        val contextBoost = if (history.cumulativeDelta < 0 && baseAbsorption > 0) 10.0 else 0.0
        return if (baseAbsorption <= 0.0) 0.0 else (baseAbsorption + streakBoost + contextBoost).coerceIn(0.0, 100.0)
    }
    
    private fun calculateEntryBoost(state: FlowState, pattern: FlowPattern, absorptionLevel: Double): Int {
        var boost = 0
        
        // State-based adjustment
        boost += when (state) {
            FlowState.STRONG_BUY_PRESSURE -> 8
            FlowState.BUY_PRESSURE -> 4
            FlowState.BALANCED -> 0
            FlowState.SELL_PRESSURE -> -6
            FlowState.STRONG_SELL_PRESSURE -> -12
        }
        
        // Pattern adjustments
        boost += when (pattern) {
            FlowPattern.ACCUMULATION -> 6
            FlowPattern.DIVERGENCE_BULL -> 5
            FlowPattern.ABSORPTION -> -8   // Buys being absorbed = bad
            FlowPattern.DISTRIBUTION -> -8
            FlowPattern.EXHAUSTION -> -6
            FlowPattern.CLIMAX_BUY -> -4   // Often a top
            FlowPattern.CLIMAX_SELL -> 4   // Often a bottom
            FlowPattern.DIVERGENCE_BEAR -> -6
            FlowPattern.NORMAL -> 0
        }
        
        // Absorption penalty
        if (absorptionLevel > 50) {
            boost -= (absorptionLevel / 20).toInt()
        }
        
        return boost.coerceIn(-20, 15)
    }
    
    private fun calculateExitUrgency(state: FlowState, pattern: FlowPattern, absorptionLevel: Double): Double {
        var urgency = 0.0
        
        // State urgency
        urgency += when (state) {
            FlowState.STRONG_SELL_PRESSURE -> 40.0
            FlowState.SELL_PRESSURE -> 20.0
            else -> 0.0
        }
        
        // Pattern urgency
        urgency += when (pattern) {
            FlowPattern.DISTRIBUTION -> 30.0
            FlowPattern.ABSORPTION -> 25.0
            FlowPattern.EXHAUSTION -> 20.0
            FlowPattern.DIVERGENCE_BEAR -> 25.0
            FlowPattern.CLIMAX_BUY -> 15.0  // Potential top
            else -> 0.0
        }
        
        // Absorption adds urgency
        if (absorptionLevel > 50) {
            urgency += absorptionLevel * 0.3
        }
        
        return urgency.coerceIn(0.0, 100.0)
    }
    
    private fun buildReason(state: FlowState, pattern: FlowPattern, delta: Double, absorption: Double): String {
        val parts = mutableListOf<String>()
        
        parts += "${state.name.lowercase().replace("_", " ")} (${delta.toInt()}%)"
        
        if (pattern != FlowPattern.NORMAL) {
            parts += pattern.name.lowercase().replace("_", " ")
        }
        
        if (absorption > 40) {
            parts += "absorption=${absorption.toInt()}"
        }
        
        return parts.joinToString(" | ")
    }
    
    private fun defaultSignal(reason: String): FlowSignal {
        return FlowSignal(
            state = FlowState.BALANCED,
            pattern = FlowPattern.NORMAL,
            buyVolumePct = 50.0,
            sellVolumePct = 50.0,
            deltaScore = 0.0,
            absorptionLevel = 0.0,
            cumulativeDelta = 0.0,
            entryBoost = 0,
            exitUrgency = 0.0,
            reason = reason
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SCORING MODULE INTERFACE
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Score for UnifiedScorer integration.
     */
    fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        // V5.0.9838 — the coin's own SOL bought and sold per bar from its decoded trades, not DexScreener candles split by
        // the hourly buy/sell count ratio.
        val now = ctx.clockMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val signal = forCoin9838(candidate.mint, candidate.symbol, now)
        val w = CoinTapeWindow9838.read(candidate.mint, now)
        val totalBuy = w?.buySol?.sum() ?: 0.0
        val totalSell = w?.sellSol?.sum() ?: 0.0
        val totalVol = totalBuy + totalSell
        val feats = doubleArrayOf(
            ((signal.entryBoost + 20.0) / 40.0).coerceIn(0.0, 1.0),
            if (totalVol > 0.0) (totalBuy / totalVol).coerceIn(0.0, 1.0) else 0.5,
            ((w?.size ?: 0).toDouble() / 30.0).coerceIn(0.0, 1.0),
        )
        val biased = brain.applyBias(signal.entryBoost.toDouble(), feats).toInt()
        try { brain.stamp(candidate.mint, feats) } catch (_: Throwable) {}
        return ScoreComponent(
            name = "orderflow",
            value = biased,
            reason = signal.reason
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun saveToJson(): JSONObject {
        return JSONObject().apply {
            put("totalAnalyses", totalAnalyses.get())
            put("absorptionsDetected", absorptionsDetected.get())
            put("divergencesDetected", divergencesDetected.get())
            put("climaxesDetected", climaxesDetected.get())
        }
    }
    
    fun loadFromJson(json: JSONObject) {
        try {
            totalAnalyses.set(json.optInt("totalAnalyses", 0))
            absorptionsDetected.set(json.optInt("absorptionsDetected", 0))
            divergencesDetected.set(json.optInt("divergencesDetected", 0))
            climaxesDetected.set(json.optInt("climaxesDetected", 0))
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Load error: ${e.message}")
        }
    }
    
    fun getStats(): String {
        return "OrderFlowAI: ${totalAnalyses.get()} analyses | absorptions=${absorptionsDetected.get()} divergences=${divergencesDetected.get()} climaxes=${climaxesDetected.get()}"
    }
    
    fun cleanup() {
        val now = System.currentTimeMillis()
        val staleThreshold = 30 * 60 * 1000L
        tokenFlow.entries.removeIf { (_, v) -> now - v.atMs > staleThreshold }
    }
}
