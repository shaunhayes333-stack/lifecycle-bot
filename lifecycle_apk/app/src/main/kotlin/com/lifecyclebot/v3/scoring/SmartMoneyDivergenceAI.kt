package com.lifecyclebot.v3.scoring

import com.lifecyclebot.v3.core.TradingContext
import com.lifecyclebot.v3.scanner.CandidateSnapshot
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.WhaleTrackerAI
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * V3.2 Smart Money Divergence AI
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * Detects when smart money (whales) behavior diverges from price action:
 * 
 * DIVERGENCE TYPES:
 * - BULLISH_DIVERGENCE: Price dropping but whales accumulating → BUY setup
 * - BEARISH_DIVERGENCE: Price pumping but whales selling → SELL warning
 * - CONFIRMATION: Smart money aligns with price direction
 * - NEUTRAL: No clear divergence
 * 
 * SMART MONEY SIGNALS:
 * - Whale wallet activity (from WhaleTrackerAI)
 * - Large holder % changes (accumulation/distribution)
 * - Insider pattern detection (early buys before pumps)
 * 
 * CROSS-TALK INTEGRATION:
 * - WhaleTrackerAI: Primary data source for whale behavior
 * - MomentumPredictorAI: Price momentum vs whale activity
 * - OrderFlowImbalanceAI: Flow patterns to confirm divergence
 * 
 * KEY INSIGHT:
 * When whales and price disagree, trust the whales.
 * They have better information and deeper pockets.
 */
object SmartMoneyDivergenceAI {
    
    private const val TAG = "SmartMoneyAI"

    // V5.0.4121 — LayerBrain integration: online learning for smart money signals.
    private val brain = com.lifecyclebot.engine.LayerBrain.register("SmartMoneyDivergenceAI", nFeatures = 3)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA STRUCTURES
    // ═══════════════════════════════════════════════════════════════════════════
    
    enum class DivergenceType {
        STRONG_BULLISH,    // Whales heavily accumulating, price weak/down
        BULLISH,           // Moderate whale buying, price flat/down
        NEUTRAL,           // No clear divergence
        BEARISH,           // Moderate whale selling, price flat/up
        STRONG_BEARISH,    // Whales heavily selling, price pumping
        CONFIRMATION_BULL, // Whales buying, price rising (aligned)
        CONFIRMATION_BEAR  // Whales selling, price falling (aligned)
    }
    
    enum class SmartMoneyBehavior {
        HEAVY_ACCUMULATION,  // Strong buying by whales
        ACCUMULATION,        // Moderate buying
        NEUTRAL,             // No clear activity
        DISTRIBUTION,        // Moderate selling
        HEAVY_DISTRIBUTION,  // Strong selling by whales
        INSIDER_PATTERN      // Suspicious early activity
    }
    
    data class DivergenceSignal(
        val divergenceType: DivergenceType,
        val smartMoneyBehavior: SmartMoneyBehavior,
        val whaleBuyScore: Double,        // 0-100, whale buying intensity
        val whaleSellScore: Double,       // 0-100, whale selling intensity
        val priceDirection: Int,          // -1 = down, 0 = flat, 1 = up
        val divergenceStrength: Double,   // 0-100, how strong the divergence
        val insiderScore: Double,         // 0-100, insider pattern probability
        val entryBoost: Int,
        val exitUrgency: Double,
        val reason: String
    )
    
    // Per-token tracking
    private data class SmartMoneyHistory(
        val whaleBuyScores: ArrayDeque<Double> = ArrayDeque(30),
        val whaleSellScores: ArrayDeque<Double> = ArrayDeque(30),
        val priceChanges: ArrayDeque<Double> = ArrayDeque(30),
        var lastDivergence: DivergenceType = DivergenceType.NEUTRAL,
        var consecutiveDivergence: Int = 0,
        var lastUpdate: Long = 0
    )
    /** V5.0.9838 — the last signal per coin, and the bar it was read at (0 for a signal from a caller's own window). */
    private class Held9838(val atMs: Long, val signal: DivergenceSignal, val barEndMs: Long = 0L)
    private val tokenSmartMoney = ConcurrentHashMap<String, Held9838>()
    /** V5.0.8309 — per-mint residue: MintResidue8309 drops keys of mints that are no longer live (MemoryGuard7977). */
    internal fun residueMap8309(): java.util.concurrent.ConcurrentHashMap<String, *> = tokenSmartMoney
    
    // Stats
    private val totalAnalyses = AtomicInteger(0)
    private val bullishDivergences = AtomicInteger(0)
    private val bearishDivergences = AtomicInteger(0)
    private val insiderPatternsDetected = AtomicInteger(0)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // MAIN ANALYSIS
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Analyze smart money against price for a token.
     *
     * V5.0.9838 — one whale reading for the whole window (the old call form). [forCoin9838] reads the coin's own large
     * prints bar by bar instead. Either way the result depends only on what is passed in: before, every call appended one
     * whale score and one price change to a per-coin list, so the insider pattern ("whales bought, then price moved")
     * was read across calls, not across time.
     */
    fun analyze(
        mint: String,
        symbol: String,
        recentPrices: List<Double>,
        whaleRecommendation: String? = null,  // From WhaleTrackerAI
        topHolderPctChange: Double = 0.0,     // Change in top holder %
        holderCountChange: Int = 0             // Change in holder count
    ): DivergenceSignal {
        val whaleSignal = whaleRecommendation ?: try {
            WhaleTrackerAI.getWhaleSignal(mint, symbol)?.recommendation ?: "NEUTRAL"
        } catch (e: Exception) { "NEUTRAL" }
        val (b, s) = parseWhaleSignal(whaleSignal)
        val n = recentPrices.size.coerceAtLeast(1)
        return compute9838(mint, symbol, recentPrices, List(n) { b }, List(n) { s }, topHolderPctChange, holderCountChange, "whale=$whaleSignal")
    }

    /** Pure (V5.0.9838): per-bar whale buy / sell scores (0..100) from the SOL of a coin's large buy and sell prints; 40/40 in a bar with none. */
    internal fun whaleScores9838(whaleBuySol: DoubleArray, whaleSellSol: DoubleArray): Pair<List<Double>, List<Double>> {
        val b = ArrayList<Double>(whaleBuySol.size); val s = ArrayList<Double>(whaleBuySol.size)
        for (i in whaleBuySol.indices) {
            val t = whaleBuySol[i] + whaleSellSol[i]
            if (t > 0.0) { val share = whaleBuySol[i] / t * 100.0; b += share; s += 100.0 - share } else { b += 40.0; s += 40.0 }
        }
        return b to s
    }

    /**
     * V5.0.9838 — the coin's own smart money now: its large prints (see [CoinTapeWindow9838]) over its last bars against its
     * own price. The whale reading is the last five bars' large-print SOL split; the price direction is the last ten bars.
     */
    fun forCoin9838(mint: String, symbol: String = "", nowMs: Long = System.currentTimeMillis()): DivergenceSignal {
        val w = CoinTapeWindow9838.read(mint, nowMs) ?: return neutral9838("No tape window (fewer than ${CoinTapeWindow9838.MIN_TRADED_BARS} traded bars)")
        tokenSmartMoney[mint]?.let { if (it.barEndMs == w.endMs) return it.signal }
        val (buys, sells) = whaleScores9838(w.whaleBuySol, w.whaleSellSol)
        val sig = compute9838(mint, symbol, w.close.asList(), buys, sells, 0.0, 0,
            "whales>=${"%.2f".format(w.whaleMinSol)}SOL", recentWhaleBuySol = w.whaleBuySol.takeLast(5).sum(), recentWhaleSellSol = w.whaleSellSol.takeLast(5).sum())
        tokenSmartMoney[mint]?.let { tokenSmartMoney[mint] = Held9838(it.atMs, it.signal, w.endMs) }
        return sig
    }

    private fun neutral9838(reason: String) = DivergenceSignal(DivergenceType.NEUTRAL, SmartMoneyBehavior.NEUTRAL, 40.0, 40.0, 0,
        0.0, 0.0, 0, 0.0, reason)

    /** One pass over a window: [prices] per bar, [whaleBuy] / [whaleSell] scores per bar (same length or shorter), oldest first. */
    internal fun compute9838(
        mint: String, symbol: String, prices: List<Double>, whaleBuy: List<Double>, whaleSell: List<Double>,
        topHolderPctChange: Double, holderCountChange: Int, source: String,
        recentWhaleBuySol: Double = Double.NaN, recentWhaleSellSol: Double = Double.NaN,
    ): DivergenceSignal {
        totalAnalyses.incrementAndGet()
        // The current whale reading: the last five bars' large-print SOL when known, else the last bar's score.
        val (whaleBuyScore, whaleSellScore) = if (recentWhaleBuySol.isFinite() && recentWhaleSellSol.isFinite()) {
            val t = recentWhaleBuySol + recentWhaleSellSol
            if (t > 0.0) (recentWhaleBuySol / t * 100.0).let { it to 100.0 - it } else 40.0 to 40.0
        } else (whaleBuy.lastOrNull() ?: 40.0) to (whaleSell.lastOrNull() ?: 40.0)

        // V5.9.1116: invalid/zero price history must be NEUTRAL, never bullish/bearish divergence.
        val validPrices = prices.filter { it.isFinite() && it > 0.0 }.takeLast(10)
        val hasValidPriceTrend = validPrices.size >= 2
        val priceChange = if (hasValidPriceTrend) ((validPrices.last() - validPrices.first()) / validPrices.first()) * 100.0 else 0.0
        val priceDirection = when {
            !hasValidPriceTrend -> 0
            priceChange > 3 -> 1
            priceChange < -3 -> -1
            else -> 0
        }

        // History = the window's bars: whale scores and bar-to-bar price change.
        val history = SmartMoneyHistory()
        history.lastUpdate = System.currentTimeMillis()
        whaleBuy.takeLast(30).forEach { history.whaleBuyScores.addLast(it) }
        whaleSell.takeLast(30).forEach { history.whaleSellScores.addLast(it) }
        val px = prices.takeLast(31)
        for (i in 1 until px.size) {
            val p0 = px[i - 1]
            history.priceChanges.addLast(if (p0.isFinite() && p0 > 0.0 && px[i].isFinite()) (px[i] - p0) / p0 * 100.0 else 0.0)
        }

        val behavior = detectBehavior(whaleBuyScore, whaleSellScore, topHolderPctChange, holderCountChange)
        val divergenceType = if (!hasValidPriceTrend) DivergenceType.NEUTRAL else detectDivergence(behavior, priceDirection, whaleBuyScore, whaleSellScore)
        val divergenceStrength = calculateDivergenceStrength(whaleBuyScore, whaleSellScore, priceDirection, priceChange)
        val insiderScore = detectInsiderPattern(history, behavior, priceChange)
        history.lastDivergence = divergenceType

        when (divergenceType) {
            DivergenceType.BULLISH, DivergenceType.STRONG_BULLISH -> bullishDivergences.incrementAndGet()
            DivergenceType.BEARISH, DivergenceType.STRONG_BEARISH -> bearishDivergences.incrementAndGet()
            else -> {}
        }
        if (insiderScore > 60) insiderPatternsDetected.incrementAndGet()

        val entryBoost = calculateEntryBoost(divergenceType, divergenceStrength, insiderScore)
        val exitUrgency = calculateExitUrgency(divergenceType, divergenceStrength)
        val reason = buildReason(divergenceType, behavior, divergenceStrength, insiderScore) + " | $source"

        if (divergenceType in listOf(DivergenceType.STRONG_BULLISH, DivergenceType.STRONG_BEARISH)) {
            ErrorLogger.debug(TAG, "🐋 DIVERGENCE: $symbol | ${divergenceType.name} | $source price=$priceDirection")
        }

        val signal = DivergenceSignal(
            divergenceType = divergenceType,
            smartMoneyBehavior = behavior,
            whaleBuyScore = whaleBuyScore,
            whaleSellScore = whaleSellScore,
            priceDirection = priceDirection,
            divergenceStrength = divergenceStrength,
            insiderScore = insiderScore,
            entryBoost = entryBoost,
            exitUrgency = exitUrgency,
            reason = reason
        )
        tokenSmartMoney[mint] = Held9838(history.lastUpdate, signal)
        return signal
    }
    
    /**
     * Quick check for divergence type.
     */
    fun getDivergence(mint: String): DivergenceType {
        return forCoin9838(mint).divergenceType
    }
    
    /**
     * Check if strong bearish divergence (exit signal).
     */
    fun hasBearishDivergence(mint: String): Boolean {
        val div = getDivergence(mint)
        return div in listOf(DivergenceType.BEARISH, DivergenceType.STRONG_BEARISH)
    }
    
    /**
     * Check if strong bullish divergence (entry signal).
     */
    fun hasBullishDivergence(mint: String): Boolean {
        val div = getDivergence(mint)
        return div in listOf(DivergenceType.BULLISH, DivergenceType.STRONG_BULLISH)
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CALCULATIONS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun parseWhaleSignal(recommendation: String): Pair<Double, Double> {
        return when (recommendation.uppercase()) {
            "STRONG_BUY" -> Pair(90.0, 10.0)
            "BUY" -> Pair(70.0, 20.0)
            "LEAN_BUY" -> Pair(60.0, 30.0)
            "NEUTRAL", "HOLD" -> Pair(40.0, 40.0)
            "LEAN_SELL" -> Pair(30.0, 60.0)
            "SELL" -> Pair(20.0, 70.0)
            "STRONG_SELL" -> Pair(10.0, 90.0)
            else -> Pair(40.0, 40.0)
        }
    }
    
    private fun detectBehavior(
        buyScore: Double,
        sellScore: Double,
        holderPctChange: Double,
        holderCountChange: Int
    ): SmartMoneyBehavior {
        val netScore = buyScore - sellScore
        
        // Adjust for holder changes
        val adjustedNet = netScore + (holderPctChange * -5) + (holderCountChange * 0.1)
        
        return when {
            adjustedNet > 50 -> SmartMoneyBehavior.HEAVY_ACCUMULATION
            adjustedNet > 20 -> SmartMoneyBehavior.ACCUMULATION
            adjustedNet < -50 -> SmartMoneyBehavior.HEAVY_DISTRIBUTION
            adjustedNet < -20 -> SmartMoneyBehavior.DISTRIBUTION
            else -> SmartMoneyBehavior.NEUTRAL
        }
    }
    
    private fun detectDivergence(
        behavior: SmartMoneyBehavior,
        priceDirection: Int,
        buyScore: Double,
        sellScore: Double
    ): DivergenceType {
        // ── V5.9.840 — buyScore + sellScore were dropped params ──
        // Originally divergence was classified purely by behavior bucket
        // and price direction, ignoring the magnitude of whale conviction.
        // A mild ACCUMULATION (buyScore=42) reads identical to a borderline
        // ACCUMULATION (buyScore=22) even though the former is a much
        // stronger signal. Compute net conviction here and use it to:
        //   - Promote borderline ACCUMULATION → STRONG_BULLISH when whales
        //     are very conviction-heavy
        //   - Demote weak ACCUMULATION to NEUTRAL when conviction is thin
        // Same logic mirrored for distribution side.
        val netConviction = buyScore - sellScore       // signed, typically -100..+100
        val absConv = kotlin.math.abs(netConviction)

        // Strong bullish divergence: whales buying heavily, price down
        if (behavior == SmartMoneyBehavior.HEAVY_ACCUMULATION && priceDirection == -1) {
            return DivergenceType.STRONG_BULLISH
        }

        // Bullish divergence requires actual price weakness. Flat/unknown
        // price (priceDirection=0) is whale accumulation or confirmation-pending,
        // not divergence. 3085 still logged STRONG_BULLISH price=0.
        if (behavior == SmartMoneyBehavior.ACCUMULATION && priceDirection == -1) {
            // V5.9.840 — promote to STRONG when conviction is high
            return if (netConviction >= 50.0 && absConv >= 50.0)
                DivergenceType.STRONG_BULLISH
            else if (absConv < 15.0)
                DivergenceType.NEUTRAL    // too thin to call
            else
                DivergenceType.BULLISH
        }

        // Strong bearish divergence: whales selling heavily, price up
        if (behavior == SmartMoneyBehavior.HEAVY_DISTRIBUTION && priceDirection == 1) {
            return DivergenceType.STRONG_BEARISH
        }

        // Bearish divergence requires actual price strength. Flat/unknown
        // price (priceDirection=0) is distribution risk, not divergence.
        if (behavior == SmartMoneyBehavior.DISTRIBUTION && priceDirection == 1) {
            // V5.9.840 — promote to STRONG when conviction is high
            return if (netConviction <= -50.0 && absConv >= 50.0)
                DivergenceType.STRONG_BEARISH
            else if (absConv < 15.0)
                DivergenceType.NEUTRAL    // too thin to call
            else
                DivergenceType.BEARISH
        }

        // Confirmation patterns (aligned)
        if (behavior == SmartMoneyBehavior.ACCUMULATION && priceDirection == 1) {
            return DivergenceType.CONFIRMATION_BULL
        }

        if (behavior == SmartMoneyBehavior.DISTRIBUTION && priceDirection == -1) {
            return DivergenceType.CONFIRMATION_BEAR
        }

        return DivergenceType.NEUTRAL
    }
    
    private fun calculateDivergenceStrength(
        buyScore: Double,
        sellScore: Double,
        priceDirection: Int,
        priceChangePct: Double
    ): Double {
        // Strength based on how opposite whale activity is from price
        val netWhale = buyScore - sellScore  // Positive = buying, negative = selling
        
        // Price direction converted to -100 to +100
        val priceSignal = priceChangePct.coerceIn(-20.0, 20.0) * 5  // -100 to +100
        
        // Divergence = opposite signs and high magnitudes
        if ((netWhale > 0 && priceSignal < 0) || (netWhale < 0 && priceSignal > 0)) {
            // Diverging! Strength based on how far apart
            val distance = kotlin.math.abs(netWhale) + kotlin.math.abs(priceSignal)
            return (distance / 2.0).coerceIn(0.0, 100.0)
        }
        
        return 0.0  // Not diverging
    }
    
    private fun detectInsiderPattern(
        history: SmartMoneyHistory,
        behavior: SmartMoneyBehavior,
        currentPriceChange: Double
    ): Double {
        // Insider pattern: Whale activity BEFORE price moves
        // Look for: whale buying → price pump sequence

        val recentBuys = history.whaleBuyScores.toList().takeLast(5)
        val recentPrices = history.priceChanges.toList().takeLast(5)

        if (recentBuys.size < 4) return 0.0

        // Check if early buying was followed by price pump
        val earlyBuying = recentBuys.take(3).average()
        val latePriceMove = recentPrices.takeLast(2).average()

        // Base historical pattern (early whale buying → late price move)
        var pattern = if (earlyBuying > 60 && latePriceMove > 5) {
            ((earlyBuying - 40) + (latePriceMove * 2))
        } else {
            0.0
        }

        // ── V5.9.848 — wire behavior + currentPriceChange (both dropped) ──
        // The function name says "insider pattern" but the original logic
        // only checked HISTORY. The cleanest insider signature is when
        // CURRENT whale behavior is ACCUMULATION/HEAVY_ACCUMULATION AND
        // CURRENT price is just starting to move — the front-run window.
        // Without these two inputs, the bot could detect the pattern in
        // hindsight but never DURING the actual setup.
        //
        // Boost rules (additive to the historical base):
        //   currentBehavior = HEAVY_ACCUMULATION + price 2-15% moving → +25
        //   currentBehavior = ACCUMULATION       + price 1-10% moving → +12
        // Penalty when price is dumping while history shows whales bought:
        //   currentPriceChange < -10 AND earlyBuying > 60                → -15
        //   (this is the "whales front-ran but it failed" anti-pattern —
        //    keeps the pattern detector honest, doesn't add a new veto)
        val absChange = kotlin.math.abs(currentPriceChange)
        val frontRunBoost = when {
            behavior == SmartMoneyBehavior.HEAVY_ACCUMULATION &&
                currentPriceChange in 2.0..15.0 -> 25.0
            behavior == SmartMoneyBehavior.ACCUMULATION &&
                currentPriceChange in 1.0..10.0 -> 12.0
            // Failed front-run anti-pattern
            currentPriceChange < -10.0 && earlyBuying > 60.0 -> -15.0
            // Whales currently distributing while history shows past
            // accumulation — late-cycle, reduce insider conviction
            (behavior == SmartMoneyBehavior.DISTRIBUTION ||
                behavior == SmartMoneyBehavior.HEAVY_DISTRIBUTION) &&
                earlyBuying > 60.0 -> -8.0
            else -> 0.0
        }
        pattern += frontRunBoost

        // Tiny micro-confirmation: if we never hit the historical
        // threshold but current state is screaming insider, still
        // surface a low-magnitude reading (capped at 30 in this branch
        // so it never dominates a real historical signal).
        if (pattern == 0.0 && frontRunBoost > 0.0 && absChange >= 1.5) {
            pattern = (frontRunBoost * 0.6).coerceAtMost(30.0)
        }

        return pattern.coerceIn(0.0, 100.0)
    }
    
    private fun calculateEntryBoost(
        divergence: DivergenceType,
        strength: Double,
        insiderScore: Double
    ): Int {
        var boost = 0
        
        boost += when (divergence) {
            DivergenceType.STRONG_BULLISH -> 12
            DivergenceType.BULLISH -> 7
            DivergenceType.CONFIRMATION_BULL -> 5
            DivergenceType.NEUTRAL -> 0
            DivergenceType.CONFIRMATION_BEAR -> -3
            DivergenceType.BEARISH -> -8
            DivergenceType.STRONG_BEARISH -> -15
        }
        
        // Strength modifier
        boost = (boost * (0.5 + strength / 200.0)).toInt()
        
        // Insider pattern bonus
        if (insiderScore > 50) {
            boost += (insiderScore / 20).toInt()
        }
        
        return boost.coerceIn(-20, 18)
    }
    
    private fun calculateExitUrgency(divergence: DivergenceType, strength: Double): Double {
        val baseUrgency = when (divergence) {
            DivergenceType.STRONG_BEARISH -> 50.0
            DivergenceType.BEARISH -> 30.0
            DivergenceType.CONFIRMATION_BEAR -> 15.0
            else -> 0.0
        }
        
        return (baseUrgency * (0.5 + strength / 200.0)).coerceIn(0.0, 80.0)
    }
    
    private fun buildReason(
        divergence: DivergenceType,
        behavior: SmartMoneyBehavior,
        strength: Double,
        insiderScore: Double
    ): String {
        val parts = mutableListOf<String>()
        
        parts += divergence.name.lowercase().replace("_", " ")
        parts += behavior.name.lowercase().replace("_", " ")
        
        if (strength > 30) {
            parts += "strength=${strength.toInt()}"
        }
        
        if (insiderScore > 40) {
            parts += "insider=${insiderScore.toInt()}"
        }
        
        return parts.joinToString(" | ")
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // SCORING MODULE INTERFACE
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        // V5.0.9838 — the coin's own large prints against its own price (whaleRecommendation, topHolderPctChange and
        // holderCountChange were never set on the candidate, so this was one wallet-list whale reading against DexScreener closes).
        val now = ctx.clockMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val signal = forCoin9838(candidate.mint, candidate.symbol, now)
        val w = CoinTapeWindow9838.read(candidate.mint, now)
        val vol5 = w?.let { it.buySol.takeLast(5).sum() + it.sellSol.takeLast(5).sum() } ?: 0.0
        val whale5 = w?.let { it.whaleBuySol.takeLast(5).sum() + it.whaleSellSol.takeLast(5).sum() } ?: 0.0
        // V5.0.4121 — apply learned bias and stamp for outcome training
        val feats = doubleArrayOf(
            ((signal.whaleBuyScore - signal.whaleSellScore) / 100.0).coerceIn(-1.0, 1.0),
            (signal.priceDirection.toDouble()),
            if (vol5 > 0.0) (whale5 / vol5).coerceIn(0.0, 1.0) else 0.0,
        )
        val biasedValue = brain.applyBias(signal.entryBoost.toDouble(), feats).toInt()
        try { brain.stamp(candidate.mint, feats) } catch (_: Throwable) {}
        return ScoreComponent(
            name = "smartmoney",
            value = biasedValue,
            reason = signal.reason
        )
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // PERSISTENCE
    // ═══════════════════════════════════════════════════════════════════════════
    
    fun saveToJson(): JSONObject {
        return JSONObject().apply {
            put("totalAnalyses", totalAnalyses.get())
            put("bullishDivergences", bullishDivergences.get())
            put("bearishDivergences", bearishDivergences.get())
            put("insiderPatternsDetected", insiderPatternsDetected.get())
        }
    }
    
    fun loadFromJson(json: JSONObject) {
        try {
            totalAnalyses.set(json.optInt("totalAnalyses", 0))
            bullishDivergences.set(json.optInt("bullishDivergences", 0))
            bearishDivergences.set(json.optInt("bearishDivergences", 0))
            insiderPatternsDetected.set(json.optInt("insiderPatternsDetected", 0))
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Load error: ${e.message}")
        }
    }
    
    fun getStats(): String {
        return "SmartMoneyAI: ${totalAnalyses.get()} analyses | bull=${bullishDivergences.get()} bear=${bearishDivergences.get()} insider=${insiderPatternsDetected.get()}"
    }
    
    fun cleanup() {
        val now = System.currentTimeMillis()
        val staleThreshold = 30 * 60 * 1000L
        tokenSmartMoney.entries.removeIf { (_, v) -> now - v.atMs > staleThreshold }
    }
}
