package com.lifecyclebot.v3.scoring

import com.lifecyclebot.v3.core.TradingContext
import com.lifecyclebot.v3.scanner.CandidateSnapshot

/**
 * V3 Entry AI
 * Buy pressure, RSI, momentum signals
 */
class EntryAI : ScoringModule {
    override val name = "entry"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        var score = 0
        val reasons = mutableListOf<String>()
        
        // Buy pressure
        // V5.0.7327 — an unmeasured buy pressure (neutral 50 default) scores nothing.
        if (candidate.extra["buyPressureKnown"] == false) {
            reasons += "Buy pressure NO_DATA"
        } else when {
            candidate.buyPressurePct >= 70 -> { score += 8; reasons += "Strong buy pressure" }
            candidate.buyPressurePct >= 60 -> { score += 4; reasons += "Good buy pressure" }
            candidate.buyPressurePct < 35 -> { score -= 8; reasons += "Weak buy pressure" }
        }
        
        // Technical signals from extra
        if (candidate.extraBoolean("rsiOversold")) { score += 5; reasons += "RSI bounce setup" }
        if (candidate.extraBoolean("momentumUp")) { score += 4; reasons += "Momentum rising" }
        if (candidate.extraBoolean("higherLows")) { score += 3; reasons += "Higher lows forming" }
        
        return ScoreComponent(
            name = name,
            value = score.coerceIn(-20, 20),
            reason = reasons.ifEmpty { listOf("Neutral entry") }.joinToString(", ")
        )
    }
}

/**
 * V3 Momentum AI
 * Pump detection and momentum strength
 */
class MomentumAI : ScoringModule {
    override val name = "momentum"

    // V5.9.202: Replaced binary on/off thresholds with graded momentum scoring.
    // Old design: only fired at momScore >55 (up) or <35 (weak) — 35-55 was always 0.
    // New design: full continuous spectrum from momScore 0-100 → score -12 to +12.
    // Also uses buyPressurePct directly (already in CandidateSnapshot) + volatility regime.
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        val reasons = mutableListOf<String>()

        // Graded momentum from momScore (inferred from pressScore in candidate since
        // momScore itself isn't directly on CandidateSnapshot — use buyPressurePct as proxy)
        val buyPct = candidate.buyPressurePct  // 0-100, already mapped from pressScore
        val pumpBuilding = candidate.extraBoolean("pumpBuilding")
        val momentumUp   = candidate.extraBoolean("momentumUp")
        val momentumWeak = candidate.extraBoolean("momentumWeak")
        val volRegime    = candidate.extraString("volatilityRegime")

        // Core momentum score — graded across full range
        // V5.0.7327 — buyPct is only a proxy when it was measured; with no
        // buy/sell counts and no price history there is nothing to grade.
        val bpKnown = candidate.extra["buyPressureKnown"] != false
        val momKnown = candidate.extra["momentumKnown"] != false
        // V5.0.8535 §C04 — momentum is PRICE momentum: the observed momentum score (V3Adapter.momentumScore, price history)
        // or the observed 5-minute change; buy pressure is order flow and is already EntryAI's vote. superseded: the
        // buyPct bands (75/65/55/45/35/25) that made one buyer-pressure reading two "independent" bullish layers.
        val priceScore = (candidate.extra["momentumScore"] as? Number)?.toDouble()?.takeIf { it.isFinite() }
        val baseScore = when {
            !momKnown -> { reasons += if (bpKnown) "Momentum NO_PRICE_DATA (buy pressure is the entry vote)" else "Momentum NO_DATA"; 0 }
            pumpBuilding -> { reasons += "Pump building"; 12 }
            priceScore != null -> when {
                priceScore >= 75.0 -> { reasons += "Strong price momentum"; 8 }
                priceScore >= 65.0 -> { reasons += "Good price momentum"; 5 }
                priceScore >= 55.0 -> { reasons += "Mild price momentum"; 3 }
                priceScore >= 45.0 -> { reasons += "Neutral momentum"; 0 }
                priceScore >= 35.0 -> { reasons += "Weakening momentum"; -3 }
                else -> { reasons += "Price momentum weak"; -7 }
            }
            momentumUp -> { reasons += "Price rising (short history)"; 2 }
            momentumWeak -> { reasons += "Price falling (short history)"; -7 }
            else -> { reasons += "Neutral momentum (short history)"; 0 }
        }
        // Buyer flow confirms an observed price move by at most ±2; it never creates momentum on its own.
        val buyerConfirm8535 = when {
            !bpKnown || !momKnown || baseScore == 0 || pumpBuilding -> 0
            baseScore > 0 && buyPct >= 65.0 -> { reasons += "buyers confirm"; 2 }
            baseScore < 0 && buyPct < 40.0 -> { reasons += "sellers confirm"; -2 }
            else -> 0
        }

        // Volatility regime modifier — extreme vol makes momentum signals less reliable
        val volAdjust = if (!momKnown || baseScore == 0) 0 else when (volRegime) {
            "EXTREME" -> -2
            "HIGH"    -> -1
            "CALM"    -> +1  // Clean momentum in calm markets
            else      -> 0
        }

        // Context: bear regime dampens positive momentum signals
        val regimeAdjust = when {
            ctx.marketRegime.equals("BEAR", true) && baseScore > 0 -> -2
            ctx.marketRegime.equals("BULL", true) && baseScore > 0 -> +1
            else -> 0
        }

        val finalScore = (baseScore + buyerConfirm8535 + volAdjust + regimeAdjust).coerceIn(-12, 12)

        return ScoreComponent(
            name = name,
            value = finalScore,
            reason = reasons.joinToString(", ")
        )
    }
}

class LiquidityAI : ScoringModule {
    override val name = "liquidity"

    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        var score = 0
        val reasons = mutableListOf<String>()
        var fatal = false

        val draining = candidate.extraBoolean("liquidityDraining")
        val phase = candidate.extraString("phase")
        val volumeExpanding = candidate.extraBoolean("volumeExpanding")

        // Liquidity level scoring
        // V5.9.1453 — age-scaled thin-liquidity penalty. Fresh pump.fun
        // graduates start at $1500–$3000 by design; the -8 penalty was
        // killing the exact universe the meme trader is built for. Under
        // 5 minutes old → no thin-liq penalty (structural, not a defect).
        // 5–30 min old → softer -4 penalty (still learning if it's a real
        // launch). 30+ min old AND <$3k → full -8 (it's stalled, real risk).
        val ageMin = candidate.provenMinimumAgeMinutes8527
        when {
            // V5.0.7809 — 0.0 is an unread pool, not a thin one (ProviderEvidence7807
            // DATA_UNKNOWN; Field Manual L357). A real zero is a hard block in
            // FinalDecisionGate, so the score need not also guess at it.
            !candidate.liquidityUsd.isFinite() || candidate.liquidityUsd <= 0.0 -> { reasons += "Liquidity NO_DATA" }
            candidate.liquidityUsd >= 40_000 -> { score += 8; reasons += "Strong liquidity base" }
            candidate.liquidityUsd >= 15_000 -> { score += 5; reasons += "Good liquidity" }
            candidate.liquidityUsd < 3_000 && ageMin != null && ageMin >= 30.0 -> { score -= 8; reasons += "Thin liquidity (stalled)" }
            candidate.liquidityUsd < 3_000 && ageMin != null && ageMin >= 5.0  -> { score -= 4; reasons += "Thin liquidity (warming)" }
            candidate.liquidityUsd < 3_000 && candidate.ageBelow8527(5.0) -> { reasons += "Thin liquidity (fresh, exempt)" }
            candidate.liquidityUsd < 3_000 -> { reasons += "Thin liquidity (age unobserved)" }
        }

        // Draining penalty (contextual)
        if (draining) {
            val penalty = when {
                phase.contains("pre", true) && volumeExpanding -> 2  // Early + volume = OK
                phase.contains("early", true) && volumeExpanding -> 3
                else -> 8  // Late stage draining = bad
            }
            score -= penalty
            reasons += "Liquidity draining"
        }

        // V5.9.105: bridge in LiquidityDepthAI on-chain trend so V3 can veto
        // a rug that the legacy detector has already spotted.
        try {
            val depth = com.lifecyclebot.engine.LiquidityDepthAI.analyzeTrend(candidate.mint)
            when (depth.trend) {
                com.lifecyclebot.engine.LiquidityDepthAI.Trend.COLLAPSE -> {
                    score -= 15
                    fatal = true
                    reasons += "LP_COLLAPSE ${depth.changePercent.toInt()}%"
                }
                com.lifecyclebot.engine.LiquidityDepthAI.Trend.DRAIN -> {
                    // Drain with high confidence is nearly as bad as collapse
                    val p = if (depth.confidence >= 60.0) 10 else 6
                    score -= p
                    reasons += "LP_DRAIN ${depth.changePercent.toInt()}%"
                }
                com.lifecyclebot.engine.LiquidityDepthAI.Trend.SPIKE -> {
                    score += 3
                    reasons += "LP_SPIKE ${depth.changePercent.toInt()}%"
                }
                else -> { /* STABLE / GROWTH / UNKNOWN — neutral */ }
            }
        } catch (_: Exception) { /* best-effort — never fail scoring on depth error */ }

        return ScoreComponent(
            name = name,
            value = score.coerceIn(-25, 12),
            reason = reasons.ifEmpty { listOf("Neutral liquidity") }.joinToString(", "),
            fatal = fatal,
        )
    }
}

/**
 * V3 Volume Profile AI
 * Accumulation and distribution detection
 */
class VolumeProfileAI : ScoringModule {
    override val name = "volume"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        var score = 0
        val reasons = mutableListOf<String>()
        
        if (candidate.extraBoolean("accumulationAtVal")) { score += 8; reasons += "Accumulation at value" }
        if (candidate.extraBoolean("volumeExpanding")) { score += 5; reasons += "Volume expanding" }
        if (candidate.extraBoolean("sellCluster")) { score -= 8; reasons += "Sell cluster detected" }
        
        return ScoreComponent(
            name = name,
            value = score.coerceIn(-10, 15),
            reason = reasons.ifEmpty { listOf("Neutral volume") }.joinToString(", ")
        )
    }
}

/**
 * V3 Holder Safety AI
 * Concentration and bundle detection
 */
class HolderSafetyAI : ScoringModule {
    override val name = "holders"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        var score = 0
        val reasons = mutableListOf<String>()
        
        val topHolder = candidate.topHolderPct ?: 0.0
        val bundled = candidate.bundledPct ?: 0.0
        val holderCount = candidate.holders ?: 0
        
        // Holder count - V3.2: Less punishing for missing data on fresh tokens
        when {
            holderCount == 0 -> {
                // Don't punish harshly for missing data - it's often just not loaded yet
                // V5.0.7809 — and not at all: a token always has a holder, so 0 is
                // an unread count, which is uncertainty, not negative evidence
                // (Field Manual L357). Concentration/bundle reads below still bite.
                reasons += "Holder data pending"
            }
            holderCount > 80 -> { score += 4; reasons += "Healthy holder spread" }
            holderCount > 30 -> { score += 2; reasons += "Growing holder base" }
        }
        
        // Top holder concentration
        when {
            topHolder >= 20 -> { score -= 12; reasons += "Top holder concentration high" }
            topHolder >= 10 -> { score -= 6; reasons += "Top holder moderately high" }
            topHolder in 0.1..5.0 -> { score += 3; reasons += "Top holder acceptable" }
        }
        
        // Bundle concentration
        when {
            bundled >= 25 -> { score -= 10; reasons += "Heavy bundle concentration" }
            bundled >= 10 -> { score -= 5; reasons += "Moderate bundle concentration" }
        }
        
        return ScoreComponent(
            name = name,
            value = score.coerceIn(-20, 10),
            reason = reasons.ifEmpty { listOf("Neutral holder safety") }.joinToString(", ")
        )
    }
}

/**
 * V3 Narrative AI
 * Identity signals and naming patterns
 */
class NarrativeAI : ScoringModule {
    override val name = "narrative"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        var score = 0
        val reasons = mutableListOf<String>()
        
        if (candidate.hasIdentitySignals) {
            score += 6
            reasons += "Has identity signals"
        } else {
            score -= 2
            reasons += "No identity"
        }
        
        if (candidate.extraBoolean("suspiciousName")) {
            score -= 3
            reasons += "Suspicious naming pattern"
        }
        
        return ScoreComponent(
            name = name,
            value = score.coerceIn(-5, 10),
            reason = reasons.joinToString(", ")
        )
    }
}

/**
 * V3 Memory AI
 * Historical pattern matching
 */
class MemoryAI : ScoringModule {
    override val name = "memory"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        val memoryScore = candidate.extraInt("memoryScore").coerceIn(-15, 10)
        
        val reason = when {
            memoryScore >= 6 -> "Strong positive analogs"
            memoryScore > 0 -> "Positive analogs"
            memoryScore < -8 -> "Strong negative analogs"
            memoryScore < 0 -> "Negative analogs"
            else -> "No memory edge"
        }
        
        return ScoreComponent(name = name, value = memoryScore, reason = reason)
    }
}

/**
 * V3 Market Regime AI
 * Bull/Bear/Crab context
 */
class MarketRegimeAI : ScoringModule {
    override val name = "regime"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        val phase = candidate.extraString("phase")
        
        val value = when {
            ctx.marketRegime.equals("BULL", true) && phase.contains("pre", true) -> 8
            ctx.marketRegime.equals("BULL", true) -> 4
            ctx.marketRegime.equals("BEAR", true) -> -6
            else -> 1
        }
        
        return ScoreComponent(
            name = name,
            value = value.coerceIn(-10, 10),
            reason = "Regime ${ctx.marketRegime}"
        )
    }
}

/**
 * V3 Time AI
 * Time-of-day edge
 */
class TimeAI : ScoringModule {
    override val name = "time"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        val hour = ((ctx.clockMs / 1000 / 3600) % 24).toInt()
        
        val value = when (hour) {
            in 0..5 -> -2   // Dead hours
            in 6..11 -> 2   // Asia/Europe
            in 12..18 -> 3  // US hours
            else -> 1       // Evening
        }
        
        return ScoreComponent(
            name = name,
            value = value.coerceIn(-5, 5),
            reason = "Hour=$hour"
        )
    }
}

/**
 * V3 Copy Trade AI
 * Stale/crowded pattern penalties
 */
class CopyTradeAI : ScoringModule {
    override val name = "copytrade"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        var score = 0
        val reasons = mutableListOf<String>()
        
        if (candidate.extraBoolean("copyTradeStale")) {
            score -= 8
            reasons += "Stale copy-trade pattern"
        }
        
        if (candidate.extraBoolean("copyTradeCrowded")) {
            score -= 4
            reasons += "Crowded setup"
        }
        
        return ScoreComponent(
            name = name,
            value = score.coerceIn(-10, 5),
            reason = reasons.ifEmpty { listOf("No copy-trade penalty") }.joinToString(", ")
        )
    }
}

/**
 * V3 Suppression AI
 * 
 * Converts legacy suppressions (COPY_TRADE_INVALIDATION, WHALE_ACCUMULATION_INVALIDATION,
 * STOP_LOSS, DISTRIBUTION) into score penalties instead of hard blocks.
 * 
 * This is the key component of the V3 migration - what was once a kill switch
 * is now a weighted penalty that V3 can evaluate alongside other signals.
 */
class SuppressionAI : ScoringModule {
    override val name = "suppression"
    
    override fun score(candidate: CandidateSnapshot, ctx: TradingContext): ScoreComponent {
        // Get penalty from legacy suppression system
        val penalty = try {
            com.lifecyclebot.engine.DistributionFadeAvoider.getSuppressionPenalty(candidate.mint)
        } catch (e: Exception) {
            0
        }
        
        if (penalty == 0) {
            return ScoreComponent(
                name = name,
                value = 0,
                reason = "No suppression"
            )
        }
        
        val reason = when {
            penalty >= 25 -> "Recent stop-loss/distribution"
            penalty >= 20 -> "Whale invalidation penalty"
            penalty >= 15 -> "Copy-trade invalidation penalty"
            else -> "Minor suppression cooldown"
        }
        
        return ScoreComponent(
            name = name,
            value = -penalty,  // Negative = penalty
            reason = "$reason (-$penalty)"
        )
    }
}
