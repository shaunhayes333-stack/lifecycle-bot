package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.Candle

/**
 * ModeRouter — Intelligent Trade Classification System
 * 
 * Instead of asking "Is this token a buy?", we ask "What KIND of trade is this?"
 * Each trade type gets routed to its specialized mode with:
 *   - Mode-specific entry thresholds
 *   - Mode-specific position sizing
 *   - Mode-specific stop/take-profit logic
 *   - Mode-specific timeout rules
 * 
 * Trade Classifications:
 *   - FRESH_LAUNCH: New pairs under strict age threshold
 *   - BREAKOUT_CONTINUATION: Proven strength, compressing before next leg
 *   - REVERSAL_RECLAIM: Dumped tokens reclaiming structure
 *   - WHALE_ACCUMULATION: Smart money loading before expansion
 *   - GRADUATION: Tokens transitioning from chaos to structure
 *   - TREND_PULLBACK: Established uptrend with orderly pullback
 *   - SENTIMENT_IGNITION: Social/narrative burst before price reflects
 */
object ModeRouter {
    
    private const val TAG = "ModeRouter"
    
    // ═══════════════════════════════════════════════════════════════════
    // TRADE CLASSIFICATION
    // ═══════════════════════════════════════════════════════════════════
    
    enum class TradeType(
        val emoji: String,
        val label: String,
        val maxSizePct: Double,      // Max % of bankroll for this type
        val defaultStopPct: Double,  // Default stop loss %
        val defaultTpPct: Double,    // Default take profit % (first partial)
        val maxHoldMins: Int,        // Timeout in minutes
        val riskTier: Int,           // 1=safest, 5=riskiest
    ) {
        FRESH_LAUNCH(
            emoji = "🚀",
            label = "Fresh Launch",
            maxSizePct = 20.0,        // Tiny size - highest risk
            defaultStopPct = 25.0,   // Wide stop for volatility
            defaultTpPct = 50.0,     // Fast partials
            maxHoldMins = 15,        // Short timeout
            riskTier = 5,
        ),
        BREAKOUT_CONTINUATION(
            emoji = "📊",
            label = "Breakout",
            maxSizePct = 8.0,        // Medium-large - proven strength
            defaultStopPct = 12.0,   // Tighter stop below structure
            defaultTpPct = 25.0,     // Let it run
            maxHoldMins = 120,       // Longer hold
            riskTier = 2,
        ),
        REVERSAL_RECLAIM(
            emoji = "🔄",
            label = "Reversal",
            maxSizePct = 5.0,        // Medium size
            defaultStopPct = 15.0,   // Medium stop
            defaultTpPct = 20.0,     // Take first target quicker
            maxHoldMins = 60,        // Don't overstay
            riskTier = 3,
        ),
        WHALE_ACCUMULATION(
            emoji = "🐋",
            label = "Whale Follow",
            maxSizePct = 6.0,        // Medium size
            defaultStopPct = 18.0,   // Exit if accumulation band fails
            defaultTpPct = 40.0,     // Partial on expansion
            maxHoldMins = 180,       // Patient
            riskTier = 3,
        ),
        GRADUATION(
            emoji = "🎓",
            label = "Graduation",
            maxSizePct = 5.0,        // Medium size
            defaultStopPct = 20.0,   // Event-driven volatility
            defaultTpPct = 35.0,     
            maxHoldMins = 90,        
            riskTier = 3,
        ),
        TREND_PULLBACK(
            emoji = "📈",
            label = "Trend Pullback",
            maxSizePct = 10.0,       // Largest - most reliable
            defaultStopPct = 10.0,   // Tightest stop relative to structure
            defaultTpPct = 20.0,     // Trail under higher lows
            maxHoldMins = 240,       // Widest patience
            riskTier = 1,
        ),
        SENTIMENT_IGNITION(
            emoji = "🔥",
            label = "Sentiment",
            maxSizePct = 14.0,        // Smaller - narrative driven
            defaultStopPct = 20.0,   
            defaultTpPct = 40.0,     
            maxHoldMins = 45,        // Narrative fades fast
            riskTier = 4,
        ),
        COPY_TRADE(
            emoji = "👥",
            label = "Copy Trade",
            maxSizePct = 5.0,        // Medium size - following smart money
            defaultStopPct = 15.0,   // Tighter stop - we're following, not predicting
            defaultTpPct = 30.0,     // Take profits when leader likely to
            maxHoldMins = 120,       // Medium patience
            riskTier = 3,
        ),
        INSIDER_SHARK(
            emoji = "🦈",
            label = "Insider Shark",
            maxSizePct = 8.0,
            defaultStopPct = 18.0,
            defaultTpPct = 45.0,
            maxHoldMins = 240,
            riskTier = 3,
        ),
        UNKNOWN(
            emoji = "❓",
            label = "Unknown",
            maxSizePct = 3.0,
            defaultStopPct = 15.0,
            defaultTpPct = 25.0,
            maxHoldMins = 60,
            riskTier = 3,
        ),
    }
    
    /**
     * Classification result with confidence and reasoning.
     */
    data class Classification(
        val tradeType: TradeType,
        val confidence: Double,      // 0-100
        val signals: List<String>,   // Why this classification
        val subSignals: Map<TradeType, Double>,  // Scores for each type
    )
    
    // ═══════════════════════════════════════════════════════════════════
    // MAIN CLASSIFICATION LOGIC
    // ═══════════════════════════════════════════════════════════════════
    
    private class CachedCls9695(val key: Long, val atMs: Long, val cls: Classification)
    private const val CLASSIFY_MEMO_CAP_9695 = 256
    private val classifyMemo9695: MutableMap<String, CachedCls9695> =
        java.util.Collections.synchronizedMap(object : LinkedHashMap<String, CachedCls9695>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedCls9695>?): Boolean =
                size > CLASSIFY_MEMO_CAP_9695
        })

    internal fun trimCache9695(): Int = synchronized(classifyMemo9695) {
        val n = classifyMemo9695.size
        classifyMemo9695.clear()
        n
    }

    private fun classifyKey9695(ts: TokenState): Long {
        val (histSize, lastHolders) = synchronized(ts.history) {
            ts.history.size to (ts.history.lastOrNull()?.holderCount ?: 0)
        }
        var h = ts.mint.hashCode().toLong()
        h = h * 31L + java.lang.Double.doubleToRawLongBits(ts.lastPrice)
        h = h * 31L + java.lang.Double.doubleToRawLongBits(ts.lastLiquidityUsd)
        h = h * 31L + java.lang.Double.doubleToRawLongBits(ts.lastMcap)
        h = h * 31L + histSize.toLong()
        h = h * 31L + java.lang.Double.doubleToRawLongBits(ts.lastBuyPressurePct)
        h = h * 31L + java.lang.Double.doubleToRawLongBits(ts.lastSellPressurePct)
        h = h * 31L + java.lang.Double.doubleToRawLongBits(ts.lastPriceChange5m)
        h = h * 31L + ts.peakHolderCount.toLong()
        h = h * 31L + (ts.topHolderPct?.let { java.lang.Double.doubleToRawLongBits(it) } ?: -1L)
        h = h * 31L + lastHolders.toLong()
        h = h * 31L + (try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L })
        return h
    }

    /**
     * Classify a token into the most appropriate trade type.
     * This determines which mode's logic to apply.
     */
    fun classify(ts: TokenState): Classification {
        val now = System.currentTimeMillis()
        val key = classifyKey9695(ts)
        if (ts.mint.isNotBlank()) {
            val cached = synchronized(classifyMemo9695) { classifyMemo9695[ts.mint] }
            if (cached != null && cached.key == key && (now - cached.atMs) in 0L..1_000L) {
                return cached.cls
            }
        }
        val signals = mutableListOf<String>()
        val scores = mutableMapOf<TradeType, Double>()
        
        // Initialize all scores
        TradeType.values().forEach { scores[it] = 0.0 }
        
        val hist = synchronized(ts.history) { ts.history.toList() }
        
        // V5.0.7402 — one launch-time authority everywhere. Candle history can
        // start when AATE discovers a token, so first-candle age is not birth age.
        val launch7402 = try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts, now) } catch (_: Throwable) { null }
        val tokenAgeMins = try {
            (launch7402?.ageMs ?: com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.trueAgeMs(ts, now)) / 60_000.0
        } catch (_: Throwable) { 999.0 }

        val sourceTags = buildString {
            append(ts.source.uppercase())
            append('|')
            append(ts.laneAffinity.joinToString("|") { it.uppercase() })
            append('|')
            append(ts.toolAffinity.joinToString("|") { it.uppercase() })
        }
        if (sourceTags.contains("INSIDER_SHARK") || sourceTags.contains("INSIDER_WALLET") || sourceTags.contains("SOCIAL_ALPHA")) {
            scores[TradeType.INSIDER_SHARK] = scores[TradeType.INSIDER_SHARK]!! + 82.0
            signals.add("INSIDER_SHARK: wallet/social shark alpha source")
            if (sourceTags.contains("SMART_MONEY") || sourceTags.contains("COPY_TRADE")) {
                scores[TradeType.INSIDER_SHARK] = scores[TradeType.INSIDER_SHARK]!! + 8.0
                signals.add("INSIDER_SHARK: smart-money/copy confirmation")
            }
        }

        // ─────────────────────────────────────────────────────────────────
        // FRESH LAUNCH DETECTION — true phase, not candle/watchlist recency.
        // ─────────────────────────────────────────────────────────────────
        val trueFresh7402 = launch7402?.phase in setOf(
            com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION,
            com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION,
            com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.EXPANDING,
        ) && launch7402?.tooLateForSnipe != true && tokenAgeMins <= 3.0
        if (trueFresh7402) {
            scores[TradeType.FRESH_LAUNCH] = scores[TradeType.FRESH_LAUNCH]!! + when (launch7402?.phase) {
                com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION -> 70.0
                com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION -> 60.0
                else -> 42.0
            }
            signals.add("FRESH_TRUE: phase=${launch7402?.phase} age=${"%.1f".format(tokenAgeMins)}m")
            if (ts.lastLiquidityUsd > 3000) {
                scores[TradeType.FRESH_LAUNCH] = scores[TradeType.FRESH_LAUNCH]!! + 10.0
            }
            if ((launch7402?.buySharePct ?: 50.0) >= 60.0) {
                scores[TradeType.FRESH_LAUNCH] = scores[TradeType.FRESH_LAUNCH]!! + 10.0
            }
        } else if (launch7402?.tooLateForSnipe == true) {
            scores[TradeType.FRESH_LAUNCH] = -50.0
            signals.add("FRESH_REJECT_POST_PUMP_FADE")
        }

        // ─────────────────────────────────────────────────────────────────
        // BREAKOUT CONTINUATION DETECTION
        // ─────────────────────────────────────────────────────────────────
        if (hist.size >= 10) {
            val breakoutScore = detectBreakoutContinuation(hist, ts)
            scores[TradeType.BREAKOUT_CONTINUATION] = breakoutScore.score
            if (breakoutScore.score > 30) {
                signals.addAll(breakoutScore.reasons)
            }
        }
        
        // ─────────────────────────────────────────────────────────────────
        // REVERSAL RECLAIM DETECTION
        // ─────────────────────────────────────────────────────────────────
        if (hist.size >= 8) {
            val reversalScore = detectReversalReclaim(hist, ts)
            scores[TradeType.REVERSAL_RECLAIM] = reversalScore.score
            if (reversalScore.score > 30) {
                signals.addAll(reversalScore.reasons)
            }
        }
        
        // ─────────────────────────────────────────────────────────────────
        // WHALE ACCUMULATION DETECTION
        // ─────────────────────────────────────────────────────────────────
        val whaleScore = detectWhaleAccumulation(ts)
        scores[TradeType.WHALE_ACCUMULATION] = whaleScore.score
        if (whaleScore.score > 30) {
            signals.addAll(whaleScore.reasons)
        }
        
        // ─────────────────────────────────────────────────────────────────
        // GRADUATION DETECTION
        // ─────────────────────────────────────────────────────────────────
        val gradScore = detectGraduation(ts, hist)
        scores[TradeType.GRADUATION] = gradScore.score
        if (gradScore.score > 30) {
            signals.addAll(gradScore.reasons)
        }
        
        // ─────────────────────────────────────────────────────────────────
        // TREND PULLBACK DETECTION
        // ─────────────────────────────────────────────────────────────────
        if (hist.size >= 15) {
            val trendScore = detectTrendPullback(hist, ts)
            scores[TradeType.TREND_PULLBACK] = trendScore.score
            if (trendScore.score > 30) {
                signals.addAll(trendScore.reasons)
            }
        }
        
        // ─────────────────────────────────────────────────────────────────
        // SENTIMENT IGNITION DETECTION
        // ─────────────────────────────────────────────────────────────────
        val sentimentScore = detectSentimentIgnition(ts, hist)
        scores[TradeType.SENTIMENT_IGNITION] = sentimentScore.score
        if (sentimentScore.score > 30) {
            signals.addAll(sentimentScore.reasons)
        }
        
        // ─────────────────────────────────────────────────────────────────
        // PICK WINNER
        // ─────────────────────────────────────────────────────────────────
        val bestType = scores.maxByOrNull { it.value }?.key ?: TradeType.UNKNOWN
        val bestScore = scores[bestType] ?: 0.0
        
        // Calculate confidence (how much better is best vs second best)
        val sortedScores = scores.values.sortedDescending()
        val secondBest = if (sortedScores.size > 1) sortedScores[1] else 0.0
        val confidence = when {
            bestScore <= 20 -> 10.0
            bestScore - secondBest > 25 -> 90.0
            bestScore - secondBest > 20 -> 70.0
            bestScore - secondBest > 5 -> 50.0
            else -> 30.0
        }
        
        val result9695 = Classification(
            tradeType = if (bestScore > 25) bestType else TradeType.UNKNOWN,
            confidence = confidence,
            signals = signals,
            subSignals = scores,
        )
        if (ts.mint.isNotBlank()) {
            synchronized(classifyMemo9695) { classifyMemo9695[ts.mint] = CachedCls9695(key, now, result9695) }
        }
        return result9695
    }
    
    // ═══════════════════════════════════════════════════════════════════
    // BREAKOUT CONTINUATION DETECTOR
    // ═══════════════════════════════════════════════════════════════════
    
    private data class SubScore(val score: Double, val reasons: List<String>)
    
    private fun detectBreakoutContinuation(hist: List<Candle>, ts: TokenState): SubScore {
        var score = 0.0
        val reasons = mutableListOf<String>()
        
        val prices = hist.map { it.priceUsd }
        val vols = hist.map { it.vol }
        
        // Check for prior impulse leg (significant move up)
        val recentHigh = prices.takeLast(10).maxOrNull() ?: return SubScore(0.0, emptyList())
        val priorLow = prices.dropLast(5).takeLast(10).minOrNull() ?: return SubScore(0.0, emptyList())
        val impulsePct = if (priorLow > 0) ((recentHigh - priorLow) / priorLow) * 100 else 0.0
        
        if (impulsePct > 30) {
            score += 25.0
            reasons.add("BREAKOUT: prior impulse +${impulsePct.toInt()}%")
        }
        
        // Check for higher lows (consolidation, not distribution)
        val last5Lows = prices.takeLast(5)
        val higherLows = last5Lows.zipWithNext { a, b -> b >= a * 0.98 }.count { it }
        if (higherLows >= 3) {
            score += 20.0
            reasons.add("BREAKOUT: higher lows forming")
        }
        
        // Volume contraction during consolidation
        val recentVol = vols.takeLast(3).average()
        val priorVol = vols.dropLast(3).takeLast(5).average()
        if (priorVol > 0 && recentVol < priorVol * 0.7) {
            score += 15.0
            reasons.add("BREAKOUT: vol contracting")
        }
        
        // Liquidity rising or stable
        if (ts.lastLiquidityUsd > 5000) {
            score += 10.0
        }
        
        // V5.0.4033 — do not confuse peak-chasing with a valid breakout.
        // Near-high is only a continuation signal when it is not already an
        // extended/sell-pressure exhaustion top. Extended near-highs are handled
        // by TokenMetricStageRouter as PEAK_EXHAUSTION and must not feed MOONSHOT.
        val currentPrice = prices.lastOrNull() ?: 0.0
        val currentVsHigh = if (recentHigh > 0.0) currentPrice / recentHigh else 0.0
        val extended = impulsePct >= 70.0 && currentVsHigh >= 0.92
        val sellPressure = ts.lastSellPressurePct >= 52.0 || ts.lastBuyPressurePct < 52.0
        if (currentVsHigh in 0.82..0.94 && !extended && !sellPressure) {
            score += 15.0
            reasons.add("BREAKOUT: controlled approach below local high")
        } else if (extended && sellPressure) {
            score -= 25.0
            reasons.add("BREAKOUT_REJECT: peak exhaustion, not continuation")
        }
        
        // Holder concentration stable
        val lastCandle = hist.lastOrNull()
        if (lastCandle != null && lastCandle.holderCount > 50) {
            score += 5.0
        }
        
        return SubScore(score, reasons)
    }
    
    // ═══════════════════════════════════════════════════════════════════
    // REVERSAL RECLAIM DETECTOR
    // ═══════════════════════════════════════════════════════════════════
    
    private fun detectReversalReclaim(hist: List<Candle>, ts: TokenState): SubScore {
        var score = 0.0
        val reasons = mutableListOf<String>()
        
        val prices = hist.map { it.priceUsd }
        
        // Check for prior dump
        val recentHigh = prices.dropLast(3).takeLast(8).maxOrNull() ?: return SubScore(0.0, emptyList())
        val recentLow = prices.takeLast(5).minOrNull() ?: return SubScore(0.0, emptyList())
        val dumpPct = if (recentHigh > 0) ((recentHigh - recentLow) / recentHigh) * 100 else 0.0
        
        if (dumpPct > 25) {
            score += 20.0
            reasons.add("REVERSAL: prior dump -${dumpPct.toInt()}%")
        } else {
            return SubScore(0.0, emptyList())  // No meaningful dump
        }
        
        // Check for stabilization (not making new lows)
        val last3Prices = prices.takeLast(3)
        val stabilized = last3Prices.all { it >= recentLow * 0.98 }
        if (stabilized) {
            score += 20.0
            reasons.add("REVERSAL: stabilizing above low")
        }
        
        // Sell pressure weakening (buy ratio recovering)
        val recentCandles = hist.takeLast(3)
        val avgBuyRatio = recentCandles.map { it.buyRatio }.average()
        if (avgBuyRatio > 0.48) {
            score += 15.0
            reasons.add("REVERSAL: sell pressure weakening")
        }
        
        // Wicks getting bought up
        val wicksBought = recentCandles.count { c ->
            c.lowUsd > 0 && c.priceUsd > c.lowUsd * 1.02
        }
        if (wicksBought >= 2) {
            score += 15.0
            reasons.add("REVERSAL: wicks bought")
        }
        
        // Liquidity not draining
        if (ts.lastLiquidityUsd > 2000) {
            score += 10.0
        }
        
        // Check for reclaim of prior support
        val currentPrice = prices.lastOrNull() ?: 0.0
        val midPoint = (recentHigh + recentLow) / 2
        if (currentPrice > midPoint) {
            score += 15.0
            reasons.add("REVERSAL: reclaiming midpoint")
        }
        
        return SubScore(score, reasons)
    }
    
    // ═══════════════════════════════════════════════════════════════════
    // WHALE ACCUMULATION DETECTOR
    // ═══════════════════════════════════════════════════════════════════
    
    private fun detectWhaleAccumulation(ts: TokenState): SubScore {
        var score = 0.0
        val reasons = mutableListOf<String>()
        
        // ═══════════════════════════════════════════════════════════════════
        // PRIORITY 2: STRICTER WHALE_FOLLOW ENTRY
        //
        // Before entry, require:
        //   1. Accumulation band established (price history shows support)
        //   2. Price not already slipping below band
        //   3. Two confirming scans/candles
        //   4. No post-entry invalidation expected
        // ═══════════════════════════════════════════════════════════════════
        
        val hist = ts.history.toList()
        
        // REQUIRE: Minimum history for band establishment
        if (hist.size < 8) {
            return SubScore(0.0, listOf("WHALE: insufficient history for band"))
        }
        
        val prices = hist.map { it.priceUsd }
        val currentPrice = prices.lastOrNull() ?: 0.0
        
        // REQUIRE: Calculate accumulation band (support zone)
        val recentLows = prices.takeLast(8).mapNotNull { p -> 
            if (p > 0) p else null 
        }
        if (recentLows.size < 5) {
            return SubScore(0.0, listOf("WHALE: not enough price data"))
        }
        
        val accumulationFloor = recentLows.sorted().take(3).average()  // Average of 3 lowest points
        val accumulationCeiling = prices.takeLast(8).maxOrNull() ?: 0.0
        val bandWidth = if (accumulationFloor > 0) {
            ((accumulationCeiling - accumulationFloor) / accumulationFloor) * 100
        } else 0.0
        
        // REQUIRE: Price must be above accumulation floor by margin
        val priceAboveFloorPct = if (accumulationFloor > 0) {
            ((currentPrice - accumulationFloor) / accumulationFloor) * 100
        } else 0.0
        
        if (priceAboveFloorPct < 2.0) {
            // Price too close to or below accumulation floor
            return SubScore(0.0, listOf("WHALE: price at/below accumulation floor"))
        }
        
        // REQUIRE: Band must be established (not still forming)
        if (bandWidth < 5.0 || bandWidth > 50.0) {
            // Band too tight (no structure) or too wide (not accumulation)
            return SubScore(0.0, listOf("WHALE: band not established (width=${bandWidth.toInt()}%)"))
        }
        
        // Use WhaleDetector if available
        try {
            val whaleSignal = WhaleDetector.evaluate(ts.mint, ts)
            
            if (whaleSignal.hasWhaleActivity) {
                score += 30.0
                reasons.add("WHALE: ${whaleSignal.whaleBuys} large buys")
            }
            
            if (whaleSignal.smartMoneyPresent) {
                score += 25.0
                reasons.add("WHALE: smart money detected")
            }
            
            // Velocity score indicates accumulation pace
            if (whaleSignal.velocityScore > 50) {
                score += 15.0
                reasons.add("WHALE: high velocity ${whaleSignal.velocityScore.toInt()}")
            }
            
            // Low concentration = distributed accumulation (better)
            if (whaleSignal.concentration < 40) {
                score += 10.0
            }
            
            // REQUIRE: Whale activity must exist for WHALE_ACCUMULATION
            if (!whaleSignal.hasWhaleActivity && !whaleSignal.smartMoneyPresent) {
                return SubScore(0.0, listOf("WHALE: no whale/smart money detected"))
            }
        } catch (_: Exception) {
            return SubScore(0.0, listOf("WHALE: detector unavailable"))
        }
        
        // CONFIRM: Price holding above accumulation band for 2+ candles
        val last3Prices = prices.takeLast(3)
        val holdingAboveBand = last3Prices.all { it > accumulationFloor * 1.02 }
        if (holdingAboveBand) {
            score += 15.0
            reasons.add("WHALE: confirmed holding above band")
        } else {
            // Not yet confirmed - don't qualify
            return SubScore(score * 0.3, reasons + "WHALE: awaiting band confirmation")
        }
        
        // Still near accumulation zone (not already pumped)
        val recentHigh = prices.takeLast(10).maxOrNull() ?: 0.0
        if (recentHigh > 0 && currentPrice < recentHigh * 1.3) {
            score += 10.0
            reasons.add("WHALE: price not yet expanded")
        }
        
        reasons.add("WHALE: band=${accumulationFloor.toBigDecimal().toPlainString()}-${accumulationCeiling.toBigDecimal().toPlainString()}")
        
        return SubScore(score, reasons)
    }
    
    // ═══════════════════════════════════════════════════════════════════
    // GRADUATION DETECTOR
    // ═══════════════════════════════════════════════════════════════════
    
    private fun detectGraduation(ts: TokenState, hist: List<Candle>): SubScore {
        var score = 0.0
        val reasons = mutableListOf<String>()
        
        // Check source for graduation indicators
        val source = ts.source.lowercase()
        if (source.contains("pump") || source.contains("grad") || source.contains("migrat")) {
            score += 20.0
            reasons.add("GRAD: source indicates graduation")
        }
        
        // Look for liquidity jump (migration event)
        if (hist.size >= 5) {
            val liqVals = hist.takeLast(10).map { it.vol }  // Using vol as proxy
            val recentLiq = liqVals.takeLast(3).average()
            val priorLiq = liqVals.dropLast(3).take(3).average()
            
            if (priorLiq > 0 && recentLiq > priorLiq * 2) {
                score += 25.0
                reasons.add("GRAD: liquidity jumped ${(recentLiq / priorLiq).toInt()}x")
            }
        }
        
        // Volume remains active post-event
        val lastCandle = hist.lastOrNull()
        if (lastCandle != null && lastCandle.vol > 5000) {
            score += 15.0
            reasons.add("GRAD: active volume post-event")
        }
        
        // Structure surviving (no immediate collapse)
        if (hist.size >= 5) {
            val prices = hist.takeLast(5).map { it.priceUsd }
            val high = prices.maxOrNull() ?: 0.0
            val current = prices.lastOrNull() ?: 0.0
            
            if (high > 0 && current > high * 0.7) {
                score += 15.0
                reasons.add("GRAD: structure surviving")
            }
        }
        
        // Holder count growing
        if (lastCandle != null && lastCandle.holderCount > 100) {
            score += 10.0
        }
        
        return SubScore(score, reasons)
    }
    
    // ═══════════════════════════════════════════════════════════════════
    // TREND PULLBACK DETECTOR
    // ═══════════════════════════════════════════════════════════════════
    
    private fun detectTrendPullback(hist: List<Candle>, ts: TokenState): SubScore {
        var score = 0.0
        val reasons = mutableListOf<String>()
        
        val prices = hist.map { it.priceUsd }
        val vols = hist.map { it.vol }
        
        // Check for established uptrend (series of higher highs)
        val highs = prices.chunked(3).map { it.maxOrNull() ?: 0.0 }
        val higherHighs = highs.zipWithNext { a, b -> b > a }.count { it }
        
        if (higherHighs >= 2) {
            score += 25.0
            reasons.add("TREND: established uptrend")
        } else {
            return SubScore(0.0, emptyList())  // No uptrend
        }
        
        // Check for orderly pullback (not panic selling)
        val recentHigh = prices.takeLast(10).maxOrNull() ?: 0.0
        val currentPrice = prices.lastOrNull() ?: 0.0
        val pullbackPct = if (recentHigh > 0) ((recentHigh - currentPrice) / recentHigh) * 100 else 0.0
        
        if (pullbackPct in 5.0..20.0) {
            score += 25.0
            reasons.add("TREND: orderly pullback -${pullbackPct.toInt()}%")
        }
        
        // Reduced volume during pullback
        val recentVol = vols.takeLast(3).average()
        val priorVol = vols.dropLast(3).takeLast(5).average()
        if (priorVol > 0 && recentVol < priorVol * 0.8) {
            score += 15.0
            reasons.add("TREND: reduced pullback volume")
        }
        
        // Check EMA fan (using simple MA proxy)
        val ema8 = prices.takeLast(8).average()
        val ema21 = prices.takeLast(21).average()
        if (ema8 > ema21 && currentPrice >= ema21 * 0.98) {
            score += 15.0
            reasons.add("TREND: EMA structure bullish")
        }
        
        // Holders stable during pullback
        val lastCandle = hist.lastOrNull()
        if (lastCandle != null && lastCandle.holderCount > 50) {
            score += 5.0
        }
        
        // Liquidity steady
        if (ts.lastLiquidityUsd > 5000) {
            score += 5.0
        }
        
        return SubScore(score, reasons)
    }
    
    // ═══════════════════════════════════════════════════════════════════
    // SENTIMENT IGNITION DETECTOR
    // ═══════════════════════════════════════════════════════════════════
    
    private fun detectSentimentIgnition(ts: TokenState, hist: List<Candle>): SubScore {
        var score = 0.0
        val reasons = mutableListOf<String>()
        val launch7402 = try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts) } catch (_: Throwable) { null }
        // V5.0.7402 — social/trending confirmation after the launch impulse is
        // not "ignition". It is post-event attention and must not reactivate the
        // pump-sniper archetype.
        if (launch7402?.tooLateForSnipe == true) {
            return SubScore(-40.0, listOf("SENTIMENT_REJECT: post-pump fade"))
        }
        
        // Check for profile/social presence (use name and symbol presence as proxy)
        if (ts.name.isNotEmpty() && ts.symbol.isNotEmpty() && ts.name != ts.symbol) {
            score += 10.0
            reasons.add("SENTIMENT: has identity")
        }
        
        // Check source for boost indicators
        val source = ts.source.lowercase()
        if (source.contains("boost") || source.contains("trend")) {
            score += 20.0
            reasons.add("SENTIMENT: boosted source")
        }
        
        // Trending indicators (check from source or meta)
        if (source.contains("coingecko") || source.contains("birdeye_trend")) {
            score += 20.0
            reasons.add("SENTIMENT: trending source")
        }
        
        // Buy pressure rising (sentiment translating to action)
        if (hist.size >= 3) {
            val recentBuyRatios = hist.takeLast(3).map { it.buyRatio }
            val rising = recentBuyRatios.zipWithNext { a, b -> b > a }.count { it }
            if (rising >= 2) {
                score += 15.0
                reasons.add("SENTIMENT: buy pressure rising")
            }
        }
        
        // Chart still early (not fully expanded)
        if (hist.size >= 5) {
            val prices = hist.map { it.priceUsd }
            val low = prices.minOrNull() ?: 0.0
            val current = prices.lastOrNull() ?: 0.0
            val expansion = if (low > 0) ((current - low) / low) * 100 else 0.0
            
            if (expansion < 100) {
                score += 10.0
                reasons.add("SENTIMENT: chart not fully expanded")
            }
        }
        
        // Volume confirming sentiment
        val lastCandle = hist.lastOrNull()
        if (lastCandle != null && lastCandle.vol > 10000) {
            score += 10.0
        }
        
        return SubScore(score, reasons)
    }
    
    // ═══════════════════════════════════════════════════════════════════
    // MODE MAPPING
    // ═══════════════════════════════════════════════════════════════════
    
    /**
     * Map TradeType to UnifiedModeOrchestrator.ExtendedMode
     */
    fun mapToExtendedMode(tradeType: TradeType): UnifiedModeOrchestrator.ExtendedMode {
        return when (tradeType) {
            TradeType.FRESH_LAUNCH -> UnifiedModeOrchestrator.ExtendedMode.PRESALE_SNIPE
            TradeType.BREAKOUT_CONTINUATION -> UnifiedModeOrchestrator.ExtendedMode.MOMENTUM_SWING
            TradeType.REVERSAL_RECLAIM -> UnifiedModeOrchestrator.ExtendedMode.REVIVAL
            TradeType.WHALE_ACCUMULATION -> UnifiedModeOrchestrator.ExtendedMode.WHALE_FOLLOW
            TradeType.COPY_TRADE -> UnifiedModeOrchestrator.ExtendedMode.COPY_TRADE
            TradeType.INSIDER_SHARK -> UnifiedModeOrchestrator.ExtendedMode.COPY_TRADE
            TradeType.GRADUATION -> UnifiedModeOrchestrator.ExtendedMode.MOONSHOT
            TradeType.TREND_PULLBACK -> UnifiedModeOrchestrator.ExtendedMode.STANDARD
            TradeType.SENTIMENT_IGNITION -> UnifiedModeOrchestrator.ExtendedMode.PUMP_SNIPER
            TradeType.UNKNOWN -> UnifiedModeOrchestrator.ExtendedMode.STANDARD
        }
    }
    
    /**
     * Get the emoji for a trade type classification.
     */
    fun getEmoji(tradeType: TradeType): String = tradeType.emoji
    
    /**
     * Log classification for debugging.
     */
    fun logClassification(ts: TokenState, classification: Classification) {
        if (classification.tradeType != TradeType.UNKNOWN && classification.confidence > 40) {
            ErrorLogger.info(TAG, "${classification.tradeType.emoji} ${ts.symbol} classified as " +
                "${classification.tradeType.label} (${classification.confidence.toInt()}%) | " +
                classification.signals.take(3).joinToString(", "))
        }
    }
}
