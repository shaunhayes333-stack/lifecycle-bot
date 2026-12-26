package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector

/** Native Moonshot consumes only incremental evidence. The standalone classifier
 * also accepts cap and liquidity. Neither reads outcomes of unrelated positions. */
object EarlyMoonshotHunter6415 {

    internal fun inBand9751(mcapUsd: Double) = mcapUsd.isFinite() && mcapUsd > 0.0 && mcapUsd <= 25_000.0
    internal const val HEALTHY_HOLDER_MAX9751 = 20.0

    // Standalone description only. No symbol points in the native lane.
    private val CULTURE_KEYWORDS = setOf(
        // dogs / cats
        "DOG", "PUPPY", "SHIB", "BONK", "WIF", "PUP", "CAT", "MEOW", "KITTY", "PEPE", "FROG",
        // AI / tech
        "AI", "GPT", "CLAUDE", "GEMINI", "GROK", "BOT", "AGENT", "NANO", "TECH", "META",
        // politics / mainstream
        "TRUMP", "BIDEN", "MAGA", "USA", "AMERICA", "ELON", "MUSK",
        // culture memes
        "MOON", "ROCKET", "PUMP", "DEGEN", "CHAD", "WOJAK", "HODL", "APE", "APES",
        "MEME", "COOKIE", "COIN", "KING",
    )

    data class Signal(val name: String, val weight: Double)

    enum class Tier(val sizeMult: Double) {
        NORMAL(1.0),
        STRONG(1.5),
        ELITE(2.0),
    }

    data class Verdict(
        val tier: Tier,
        val composite: Double,
        val mcapUsd: Double,
        val signalsFired: Set<String>,
        val reason: String,
    ) {
        val sizeMult: Double get() = tier.sizeMult
        fun toLog(mint: String, symbol: String): String =
            "mint=${mint.take(10)} sym=$symbol tier=$tier composite=${"%.1f".format(composite)} " +
                "sizeMult=${"%.2f".format(sizeMult)} mcapUsd=${"%.0f".format(mcapUsd)} " +
                "signals=[${signalsFired.joinToString(",")}] reason=${reason.take(60)}"
    }

    /** The native lane uses the tier for its score and conviction check. */
    fun scoreCandidate(
        mint: String,
        symbol: String,
        mcapUsd: Double,
        liquidityUsd: Double,
        vol1hUsd: Double,
        sourceCount: Int,
        buysLastWindow: Int,
        sellsLastWindow: Int,
        rugSafetyConfirmed: Boolean,
        holderCount: Int = 0,
        holderGrowthPct: Double = 0.0,
        topHolderPct: Double = -1.0,
        smartMoneyBuys60s: Int = 0,
        distinctBuyers60s: Int = 0,
        largestBuyerSharePct60s: Double = -1.0,
        top3BuyerSharePct60s: Double = -1.0,
        momentumScore: Double = 50.0,
        bundleRisk: String = "UNKNOWN",
        firstBlockSupplyPct: Double = -1.0,
        devSelling: Boolean = false,
        socialVelocityScore: Double = 0.0,
        emitTelemetry: Boolean = true,
        nativeLane: Boolean = false,
        pressureAlreadyCounted: Boolean = false,
        volumeAlreadyCounted: Boolean = false,
    ): Verdict {
        // Fast rejection: no mcap OR mcap way above 25k → NORMAL.
        if (!inBand9751(mcapUsd)) {
            return Verdict(Tier.NORMAL, 0.0, mcapUsd, emptySet(), "mcap_out_of_moonshot_band")
        }

        val signals = mutableSetOf<String>()
        val fired = mutableListOf<Signal>()

        // The native scorer already grades cap and depth. A tighter cap band
        // is a more specific description of one reading, never a second vote.
        if (!nativeLane) {
            val band = if (mcapUsd < 10_000.0) "MCAP_SUB_10K" else "MCAP_SUB_25K"
            fired += Signal(band, 20.0)
            signals.add(band)
            if (liquidityUsd.isFinite() && liquidityUsd >= 1500.0) {
                fired += Signal("LP_DEPTH_HEALTHY", 10.0)
                signals.add("LP_DEPTH_HEALTHY")
            }
        }
        if (!volumeAlreadyCounted && liquidityUsd.isFinite() && liquidityUsd > 0.0 &&
            vol1hUsd.isFinite() && vol1hUsd > liquidityUsd * 0.5) {
            fired += Signal("VOLUME_ACCEL", 10.0); signals.add("VOLUME_ACCEL")
        }
        if (!nativeLane && sourceCount >= 2) {
            fired += Signal("MULTI_SOURCE_CONFIDENCE", 12.0); signals.add("MULTI_SOURCE_CONFIDENCE")
        }
        if (rugSafetyConfirmed) {
            fired += Signal("RUG_SAFETY_PROOF", 15.0); signals.add("RUG_SAFETY_PROOF")
        }
        val totalTrades = buysLastWindow.toLong() + sellsLastWindow
        // Transaction count alone cannot establish independent demand. Use the
        // existing first breadth band and reject impossible paired readings.
        val breadth = if (!nativeLane || distinctBuyers60s in 0..buysLastWindow) distinctBuyers60s else -1
        if ((!nativeLane || breadth >= 3) && !pressureAlreadyCounted && sellsLastWindow >= 0 && totalTrades >= 4 && buysLastWindow > sellsLastWindow * 1.5) {
            fired += Signal("LOW_SELL_PRESSURE", 10.0); signals.add("LOW_SELL_PRESSURE")
        }
        val upperSym = symbol.uppercase()
        if (!nativeLane && CULTURE_KEYWORDS.any { upperSym.contains(it) }) {
            fired += Signal("CULTURE_RESONANCE_NAME", 8.0); signals.add("CULTURE_RESONANCE_NAME")
        }

        // V5.0.7798 — EXPANSION ENGINE evidence.
        // A runner is not merely green: independent demand broadens faster than
        // valuation while distribution stays survivable. Unknown evidence is neutral.
        if (holderGrowthPct.isFinite()) {
            when {
                holderGrowthPct >= 10.0 -> { fired += Signal("HOLDER_GROWTH_VIRAL", 14.0); signals.add("HOLDER_GROWTH_VIRAL") }
                holderGrowthPct >= 2.0 -> { fired += Signal("HOLDER_GROWTH_POSITIVE", 7.0); signals.add("HOLDER_GROWTH_POSITIVE") }
            }
        }
        if (holderCount >= 100) { fired += Signal("HOLDER_BREADTH", 8.0); signals.add("HOLDER_BREADTH") }
        if (topHolderPct in 0.0..HEALTHY_HOLDER_MAX9751) { fired += Signal("TOP_HOLDER_HEALTHY", 8.0); signals.add("TOP_HOLDER_HEALTHY") }

        when {
            smartMoneyBuys60s >= 3 -> { fired += Signal("SMART_MONEY_CONVERGENCE", 16.0); signals.add("SMART_MONEY_CONVERGENCE") }
            smartMoneyBuys60s >= 2 -> { fired += Signal("SMART_MONEY_CLUSTER", 11.0); signals.add("SMART_MONEY_CLUSTER") }
            smartMoneyBuys60s == 1 -> { fired += Signal("SMART_MONEY_TOUCH", 4.0); signals.add("SMART_MONEY_TOUCH") }
        }

        when {
            breadth >= 8 -> { fired += Signal("INDEPENDENT_BUYER_BREADTH_STRONG", 16.0); signals.add("INDEPENDENT_BUYER_BREADTH_STRONG") }
            breadth >= 5 -> { fired += Signal("INDEPENDENT_BUYER_BREADTH", 11.0); signals.add("INDEPENDENT_BUYER_BREADTH") }
            breadth >= 3 -> { fired += Signal("INDEPENDENT_BUYERS_BUILDING", 6.0); signals.add("INDEPENDENT_BUYERS_BUILDING") }
        }

        when {
            momentumScore >= 70.0 -> { fired += Signal("FLOW_ACCELERATION_STRONG", 10.0); signals.add("FLOW_ACCELERATION_STRONG") }
            momentumScore >= 55.0 -> { fired += Signal("FLOW_ACCELERATION_BUILDING", 5.0); signals.add("FLOW_ACCELERATION_BUILDING") }
        }

        if (socialVelocityScore >= 6.0) {
            fired += Signal("SOCIAL_VELOCITY", 7.0); signals.add("SOCIAL_VELOCITY")
        }

        val bundle = bundleRisk.uppercase()
        if (bundle in setOf("LOW", "CLEAN", "NONE") && firstBlockSupplyPct in 0.0..20.0) {
            fired += Signal("DISTRIBUTION_CLEAN", 8.0); signals.add("DISTRIBUTION_CLEAN")
        }

        val negative = mutableListOf<Signal>()
        if (devSelling) negative += Signal("DEV_SELLING", -25.0)
        if (topHolderPct >= 45.0) negative += Signal("TOP_HOLDER_DANGEROUS", -18.0)
        if (bundle in setOf("HIGH", "CRITICAL", "SEVERE")) negative += Signal("BUNDLE_CONCENTRATION", -18.0)
        if (firstBlockSupplyPct >= 40.0) negative += Signal("FIRST_BLOCK_CONCENTRATION", -15.0)
        if (largestBuyerSharePct60s >= 65.0) negative += Signal("ONE_BUYER_DOMINATES_FLOW", -16.0)
        if (top3BuyerSharePct60s >= 85.0) negative += Signal("TOP3_BUYERS_DOMINATE_FLOW", -14.0)
        if (holderGrowthPct.isFinite() && holderGrowthPct <= -5.0) negative += Signal("HOLDER_GROWTH_SHRINKING", -12.0)

        // Retain adverse evidence even when the corresponding positive is unavailable.
        negative.forEach { signals.add(it.name) }
        val composite = fired.sumOf { it.weight } + negative.sumOf { it.weight }
        val tier = when {
            composite >= 70.0 -> Tier.ELITE
            composite >= 55.0 -> Tier.STRONG
            else -> Tier.NORMAL
        }
        val verdict = Verdict(
            tier, composite, mcapUsd, signals,
            "sub25k_expansion_engine holders=$holderCount hg=${"%.1f".format(holderGrowthPct)} top=${"%.1f".format(topHolderPct)} smart60=$smartMoneyBuys60s buyers60=$distinctBuyers60s largest=${"%.0f".format(largestBuyerSharePct60s)} top3=${"%.0f".format(top3BuyerSharePct60s)} mom=${"%.0f".format(momentumScore)} bundle=$bundle devSell=$devSelling"
        )

        if (emitTelemetry) try {
            val tag = when (tier) {
                Tier.ELITE -> "EXEC_MOONSHOT_ELITE_6415"
                Tier.STRONG -> "EXEC_MOONSHOT_STRONG_6415"
                Tier.NORMAL -> "EXEC_MOONSHOT_PROBED_6415"
            }
            ForensicLogger.lifecycle(tag, verdict.toLog(mint, symbol))
            PipelineHealthCollector.labelInc(tag)
        } catch (_: Throwable) {}
        return verdict
    }

    /**
     * Convenience wiring: register the hold profile associated with
     * a verdict. Called by Executor.liveBuy right before it sends
     * the buy, so exit code sees the profile before the first tick.
     */
    fun registerHoldProfile(mint: String, symbol: String, verdict: Verdict) {
        // V5.0.7764 — keep the signals that fired at entry for the close.
        // V5.0.8083 — bound (persisted) in the learner; the canonical LIVE close trains exactly these signals.
        try { MoonshotSignalLearner6415.bindEntry8083(mint, verdict.signalsFired) } catch (_: Throwable) {}
        when (verdict.tier) {
            Tier.ELITE -> MoonshotHoldProfileRegistry6415.registerElite(mint, symbol,
                "composite=${"%.1f".format(verdict.composite)} signals=[${verdict.signalsFired.joinToString(",")}]")
            Tier.STRONG -> MoonshotHoldProfileRegistry6415.registerStrong(mint, symbol,
                "composite=${"%.1f".format(verdict.composite)} signals=[${verdict.signalsFired.joinToString(",")}]")
            Tier.NORMAL -> {} // no-op
        }
    }

    /**
     * Feed a closed-trade outcome to the learner. Called from the
     * sell terminal path alongside the existing EV loop.
     */
    private val signalsAtEntry7764 = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /** V5.0.7764 — the signals recorded at entry, consumed once at the close. */
    fun takeSignalsAtEntry7764(mint: String): Set<String>? = null

    /**
     * V5.0.8083 — RETIRED emitter. This fed GROSS pnl from one Executor live-sell branch keyed by mint, in parallel
     * with the canonical close: a second, unverified reward for the same position. The learner now subscribes to
     * CanonicalTradeFinalizedBus6450 (LIVE, verified finality, deduped by positionId) and trains once there.
     */
    fun onTradeClosed(mint: String, symbol: String, tier: String, signalsFired: Set<String>, pnlPct: Double) {
        try { PipelineHealthCollector.labelInc("MOONSHOT_LEGACY_REWARD_EMITTER_RETIRED_8083") } catch (_: Throwable) {}
    }

    // Historical calibration shown only in diagnostics. No candidate, mint or
    // live authority reaches this calculation.
    internal fun diagnosticWeight(s: Signal, learned0: Double): Double =
        if (s.weight < 0.0) (1.0 / learned0).coerceIn(0.25, 2.0) else learned0

    fun statusLine(): String = try {
        val learner = MoonshotSignalLearner6415.statusLine()
        val profiles = MoonshotHoldProfileRegistry6415.statusLine()
        "learner=[$learner] profiles=[$profiles]"
    } catch (_: Throwable) { "unavailable" }
}
