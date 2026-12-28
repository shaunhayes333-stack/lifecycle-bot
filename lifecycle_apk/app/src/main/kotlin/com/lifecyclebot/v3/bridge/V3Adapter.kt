package com.lifecyclebot.v3.bridge

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.v3.core.BotOrchestrator
import com.lifecyclebot.v3.core.ProcessResult
import com.lifecyclebot.v3.core.TradingConfigV3
import com.lifecyclebot.v3.core.TradingContext
import com.lifecyclebot.v3.core.V3BotMode
import com.lifecyclebot.v3.decision.OpsMetrics
import com.lifecyclebot.v3.eligibility.CooldownManager
import com.lifecyclebot.v3.eligibility.ExposureGuard
import com.lifecyclebot.v3.learning.LearningMetrics
import com.lifecyclebot.v3.learning.LearningStore
import com.lifecyclebot.v3.scanner.CandidateSnapshot
import com.lifecyclebot.v3.scanner.SourceType
import com.lifecyclebot.v3.shadow.ShadowTracker
import com.lifecyclebot.v3.sizing.PortfolioRiskState
import com.lifecyclebot.v3.sizing.WalletSnapshot

/**
 * V3Adapter
 *
 * Bridges legacy TokenState objects into the V3 pipeline safely.
 *
 * Key fixes:
 * - Prevents stale config by rebuilding orchestrator when config/mode/regime changes
 * - Avoids pre-created pipeline fields that would hold old config forever
 * - Sanitizes token fields to reduce null/negative/garbage propagation
 * - Keeps helper methods deterministic and safe for live and paper modes
 */
object V3Adapter {

    @Volatile
    private var config = TradingConfigV3()

    private val cooldownManager = CooldownManager()
    private val exposureGuard = ExposureGuard()
    private val learningStore = LearningStore()
    private val shadowTracker = ShadowTracker()

    @Volatile
    private var orchestrator: BotOrchestrator? = null

    @Volatile
    private var lastMode: V3BotMode? = null

    @Volatile
    private var lastMarketRegime: String? = null

    @Volatile
    private var configVersion: Long = 0L

    @Volatile
    private var orchestratorConfigVersion: Long = -1L

    /**
     * Update V3 configuration.
     * Forces orchestrator rebuild on next request.
     */
    fun configure(newConfig: TradingConfigV3) {
        synchronized(this) {
            config = newConfig
            configVersion++
            orchestrator = null
            orchestratorConfigVersion = -1L
        }
    }

    /**
     * Returns a BotOrchestrator built against the latest config/context.
     */
    fun getOrchestrator(
        isPaperMode: Boolean,
        marketRegime: String = "NEUTRAL",
    ): BotOrchestrator {
        val mode = if (isPaperMode) V3BotMode.PAPER else V3BotMode.LIVE
        val normalizedRegime = marketRegime.trim().ifBlank { "NEUTRAL" }

        synchronized(this) {
            val needsRebuild =
                orchestrator == null ||
                    lastMode != mode ||
                    lastMarketRegime != normalizedRegime ||
                    orchestratorConfigVersion != configVersion

            if (needsRebuild) {
                val ctx = TradingContext(
                    config = config,
                    mode = mode,
                    marketRegime = normalizedRegime,
                )

                orchestrator = BotOrchestrator(
                    ctx = ctx,
                    eligibilityGate = com.lifecyclebot.v3.eligibility.EligibilityGate(
                        config,
                        cooldownManager,
                        exposureGuard,
                    ),
                    fatalRiskChecker = com.lifecyclebot.v3.risk.FatalRiskChecker(config),
                    finalDecisionEngine = com.lifecyclebot.v3.decision.FinalDecisionEngine(config),
                    smartSizer = com.lifecyclebot.v3.sizing.SmartSizerV3(config),
                )

                lastMode = mode
                lastMarketRegime = normalizedRegime
                orchestratorConfigVersion = configVersion
            }

            return requireNotNull(orchestrator)
        }
    }

    /** Exact birth and a witnessed minimum age are different evidence, never numeric substitutes. */
    internal data class ScoringAge8527(val exactMinutes: Double?, val minimumMinutes: Double)

    internal fun selectScoringAge8527(
        exactAgeMs: Long?,
        provenMinimumAgeMs: Long?,
        observedLiquidityUsd: Double,
    ): ScoringAge8527? {
        exactAgeMs?.takeIf { it >= 0L && it != Long.MAX_VALUE }?.let {
            return ScoringAge8527(it / 60_000.0, it / 60_000.0)
        }
        val minimum = provenMinimumAgeMs?.takeIf { it >= 0L && it != Long.MAX_VALUE } ?: return null
        // The hydrator deliberately stops at this established-age proof. V3 must consume it,
        // but only for an actual established-lane pool, never as a fresh-launch exemption.
        if (!CandidateSnapshot.establishedEvidence8527(minimum / 60_000.0, observedLiquidityUsd)) return null
        return ScoringAge8527(null, minimum / 60_000.0)
    }

    internal fun scoringAge8527(ts: TokenState, nowMs: Long = System.currentTimeMillis()): ScoringAge8527? {
        val age = try { com.lifecyclebot.engine.truth.AdmissionBirth8144.readFor8144(ts, nowMs) }
            catch (_: Throwable) { return null }
        val exact = age.minAgeMs.takeIf { age.kind == com.lifecyclebot.engine.truth.AdmissionBirth8144.Kind8144.KNOWN }
        val minimum = age.minAgeMs.takeIf { age.kind == com.lifecyclebot.engine.truth.AdmissionBirth8144.Kind8144.PROVEN_OLDER_THAN }
        val liquidity = com.lifecyclebot.engine.TokenMapAuthority.observedLiquidityUsd(ts)
        return selectScoringAge8527(exact, minimum, liquidity)
    }

    /**
     * Convert legacy TokenState into V3 CandidateSnapshot.
     */
    fun toCandidate(ts: TokenState): CandidateSnapshot {
        val now = System.currentTimeMillis()
        val discoveredAt = ts.addedToWatchlistAt.takeIf { it > 0L } ?: now
        // A proven-established lower bound is enough to score non-launch evidence,
        // not enough to manufacture an exact birth or qualify a fresh-launch probe.
        val age8527 = scoringAge8527(ts, now)
            ?: throw IllegalStateException("BIRTH_METADATA_HYDRATING_7441")
        val ageMinutes = age8527.exactMinutes ?: -1.0

        val safety = ts.safety
        val meta = ts.meta

        // V5.0.7384 — observed liquidity (tick, then token map); a curve token's
        // pair poll reads 0 and V3 rejected it as ZERO_LIQUIDITY.
        val liquidityUsd = com.lifecyclebot.engine.TokenMapAuthority.observedLiquidityUsd(ts).coerceAtLeast(0.0)
        val marketCapUsd = ts.lastMcap.takeIf { it.isFinite() && it > 0.0 }
            ?: ts.tokenMap.marketCap?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val buyPressurePct = observedPressure8491(ts, now)
            ?: meta.pressScore.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 50.0
        val tapeVolume = observedVolumes8491(ts.mint, now)
        val holders = ts.peakHolderCount.takeIf { it > 0 }
        val topHolderPct = safety.topHolderPct.takeIf { it.isFinite() && it > 0.0 }
            ?: ts.tokenMap.topHolderConcentrationPct?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val bundledPct = safety.firstBlockSupplyPct.takeIf { it > 0.0 }?.coerceIn(0.0, 100.0)

        return CandidateSnapshot(
            mint = ts.mint.orEmpty(),
            symbol = ts.symbol.orEmpty().ifBlank { "UNKNOWN" },
            source = parseSourceType(ts.source.orEmpty()),
            discoveredAtMs = discoveredAt,
            ageMinutes = ageMinutes,
            minimumAgeMinutes8527 = age8527.minimumMinutes.takeIf { age8527.exactMinutes == null },
            liquidityUsd = liquidityUsd,
            marketCapUsd = marketCapUsd,
            buyPressurePct = buyPressurePct,
            // V5.0.7403 — never convert a score back into fake market data.
            // Outer-ring arb models treat these fields as observed USD volume.
            // Use provider token-map volume only; unknown stays zero/neutral.
            volume1mUsd = tapeVolume.first,
            volume5mUsd = ts.tokenMap.volume5mUsd?.takeIf { it.isFinite() && it > 0.0 } ?: tapeVolume.second,
            holders = holders,
            topHolderPct = topHolderPct,
            bundledPct = bundledPct,
            hasIdentitySignals = ts.name.isNotBlank() && ts.name != ts.symbol,
            isSellable = !safety.isBlocked,
            // V5.9.685 — was safety.entryScorePenalty (0 = clean token, not rugcheck score).
            // FatalRiskChecker.check() uses rawRiskScore as the RUGCHECK score (0..100)
            // and blocks unconditionally on score 0..2. Passing entryScorePenalty=0
            // (meaning "no penalty, safe token") caused every clean token to hit
            // EXTREME_RUG_CRITICAL_score=0 — which is why bot had 50+ positions
            // before the update and only 3 after. Fix: pass the actual rugcheck score.
            // rugcheckScore=-1 means timeout/unavailable; FatalRiskChecker defaults
            // rawRiskScore ?: 100, so -1 → 100 which is safe (doesn't trigger 0..5 block).
            rawRiskScore = safety.rugcheckScore.takeIf { it >= 0 },
            extra = buildExtraMap(ts),
        )
    }

    /**
     * Build wallet snapshot from total SOL.
     */
    fun toWallet(
        totalSol: Double,
        reserveSol: Double = com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL,
    ): WalletSnapshot {
        val safeTotal = totalSol.coerceAtLeast(0.0)
        val safeReserve = reserveSol.coerceAtLeast(0.0)

        return WalletSnapshot(
            totalSol = safeTotal,
            tradeableSol = (safeTotal - safeReserve).coerceAtLeast(0.0),
        )
    }

    /**
     * Build learning metrics for V3.
     */
    fun toLearningMetrics(
        classifiedTrades: Int = 0,
        winRate: Double = 50.0,
        payoffRatio: Double = 1.0,
    ): LearningMetrics {
        return LearningMetrics(
            classifiedTrades = classifiedTrades.coerceAtLeast(0),
            last20WinRatePct = winRate.coerceIn(0.0, 100.0),
            payoffRatio = payoffRatio.coerceAtLeast(0.0),
        )
    }

    /**
     * Build ops metrics for V3.
     */
    fun toOpsMetrics(
        apiHealthy: Boolean = true,
        feedsHealthy: Boolean = true,
        walletHealthy: Boolean = true,
        latencyMs: Long = 100L,
    ): OpsMetrics {
        return OpsMetrics(
            apiHealthy = apiHealthy,
            feedsHealthy = feedsHealthy,
            walletHealthy = walletHealthy,
            latencyMs = latencyMs.coerceAtLeast(0L),
        )
    }

    /**
     * Build current portfolio risk state.
     */
    fun toRiskState(recentDrawdownPct: Double = 0.0): PortfolioRiskState {
        return PortfolioRiskState(
            recentDrawdownPct = recentDrawdownPct.coerceAtLeast(0.0),
        )
    }

    /**
     * Process a token through the V3 pipeline.
     */
    fun processV3(
        ts: TokenState,
        walletSol: Double,
        isPaperMode: Boolean,
        marketRegime: String = "NEUTRAL",
        classifiedTrades: Int = 0,
        winRate: Double = 50.0,
        drawdownPct: Double = 0.0,
        apiHealthy: Boolean = true,
    ): ProcessResult {
        val orchestrator = getOrchestrator(
            isPaperMode = isPaperMode,
            marketRegime = marketRegime,
        )

        return orchestrator.processCandidate(
            candidate = toCandidate(ts),
            wallet = toWallet(walletSol),
            risk = toRiskState(drawdownPct),
            learningMetrics = toLearningMetrics(
                classifiedTrades = classifiedTrades,
                winRate = winRate,
            ),
            opsMetrics = toOpsMetrics(
                apiHealthy = apiHealthy,
            ),
        )
    }

    fun onPositionOpened(mint: String) {
        if (mint.isNotBlank()) {
            exposureGuard.openPosition(mint)
        }
    }

    fun onPositionClosed(mint: String) {
        if (mint.isNotBlank()) {
            exposureGuard.closePosition(mint)
        }
    }

    fun setCooldown(
        mint: String,
        durationMs: Long,
    ) {
        if (mint.isBlank()) return
        val safeDurationMs = durationMs.coerceAtLeast(0L)
        cooldownManager.setCooldown(mint, System.currentTimeMillis() + safeDurationMs)
    }

    fun updateExposure(exposurePct: Double) {
        // V5.9.1577 — ExposureGuard stores a FRACTION [0,1]. Some callers/UI
        // surfaces pass percent-like values (88 for 88%). Normalize defensively
        // so GLOBAL_EXPOSURE_MAX_PCT cannot become a permanent false clamp.
        val fraction = if (exposurePct > 1.0) exposurePct / 100.0 else exposurePct
        exposureGuard.currentExposurePct = fraction.coerceIn(0.0, 1.0)
    }

    fun getShadowTracker(): ShadowTracker = shadowTracker

    fun getLearningStore(): LearningStore = learningStore

    private fun parseSourceType(source: String): SourceType {
        val s = source.trim()

        return when {
            s.contains("BOOSTED", ignoreCase = true) -> SourceType.DEX_BOOSTED
            s.contains("RAYDIUM", ignoreCase = true) -> SourceType.RAYDIUM_NEW_POOL
            s.contains("PUMP", ignoreCase = true) -> SourceType.PUMP_FUN_GRADUATE
            s.contains("TRENDING", ignoreCase = true) -> SourceType.DEX_TRENDING
            s.contains("GRAD", ignoreCase = true) -> SourceType.PUMP_FUN_GRADUATE
            else -> SourceType.DEX_TRENDING
        }
    }

    internal data class DataKnowledge7327(
        val buyPressure: Boolean,
        val momentum: Boolean,
        val volume: Boolean,
    ) {
        /** 0..100: share of the three measured inputs that came from real history. */
        val completeness: Int get() = listOf(buyPressure, momentum, volume).count { it } * 100 / 3
    }

    /**
     * V5.0.7327 — mirrors the minimum history LifecycleStrategy needs before its
     * pressure / momentum / volume scores stop returning the neutral 50:
     * pressure needs a recent candle with real buy/sell counts, momentum needs
     * 8 prices, volume needs 3 candles with volume.
     */
    internal fun freshObservation8491(atMs: Long, nowMs: Long): Boolean =
        atMs > 0L && nowMs - atMs in 0L..120_000L

    internal fun observedPressure8491(ts: TokenState, nowMs: Long): Double? =
        com.lifecyclebot.engine.LaneInputTruth8236.buyPressure8491(ts, nowMs)

    /** Executed prints only: a five-minute total cannot be relabelled as one-minute volume. */
    private fun observedVolumes8491(mint: String, nowMs: Long): Pair<Double, Double> {
        val solUsd = com.lifecyclebot.engine.WalletManager.freshSolPrice8163(nowMs)
        if (!solUsd.isFinite() || solUsd <= 0.0) return 0.0 to 0.0
        val prints = com.lifecyclebot.engine.truth.TradeTape8100.prints8128(mint, nowMs, 300_000L)
            .filter { it.sol.isFinite() && it.sol > 0.0 && !it.priceOnly }
        return prints.filter { nowMs - it.atMs in 0L..60_000L }.sumOf { it.sol } * solUsd to
            prints.sumOf { it.sol } * solUsd
    }

    internal fun dataKnowledge7327(ts: TokenState, nowMs: Long = System.currentTimeMillis()): DataKnowledge7327 {
        val hist = try { ts.history.toList() } catch (_: Exception) { emptyList() }
        val recent = hist.takeLast(5)
        val bp = observedPressure8491(ts, nowMs) != null || recent.any {
            freshObservation8491(it.ts, nowMs) && (it.buysH1 + it.sellsH1 + it.buys24h + it.sells24h) > 0
        }
        val mom = (com.lifecyclebot.engine.LaneInputTruth8236.change5m8491(ts, nowMs) != null) ||
            (hist.count { it.priceUsd.isFinite() && it.priceUsd > 0.0 } >= 8 &&
                hist.lastOrNull()?.let { freshObservation8491(it.ts, nowMs) } == true)
        val vol = hist.count { !it.synthetic && it.vol.isFinite() && it.vol > 0.0 && freshObservation8491(it.ts, nowMs) } >= 3
        return DataKnowledge7327(bp, mom, vol)
    }

    private fun buildExtraMap(ts: TokenState): Map<String, Any?> {
        val meta = ts.meta
        val safety = ts.safety
        val extras = mutableMapOf<String, Any?>()

        // V5.0.7327 — the strategy fills VOL / BUY% / MOM with a neutral 50 when
        // it has no candles to measure, and `!meta.lowerHighs` is true for a
        // token with no history at all. Those defaults were being scored as
        // observed signals ("Higher lows forming" +3 on a 0-candle token).
        // Each signal is only asserted when the history it is computed from
        // actually exists; the knowledge flags ride along so the scorers and
        // the card can say NO_DATA instead of pretending.
        val known = dataKnowledge7327(ts)
        extras["buyPressureKnown"] = known.buyPressure
        extras["momentumKnown"] = known.momentum
        extras["volumeKnown"] = known.volume
        extras["dataCompleteness"] = known.completeness
        val candidateLane8522 = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(ts.position.tradingMode).ifBlank { "STANDARD" }
        extras["lane"] = candidateLane8522
        // UnifiedScorer's learned band and arb modules read tradingMode, not lane.
        // The absent alias kept the matured score-band correction dormant for every V3 candidate.
        extras["tradingMode"] = candidateLane8522
        // Provider changes survive a cold candle cache. They remain price momentum, never buy pressure.
        val now = System.currentTimeMillis()
        val observedChange = com.lifecyclebot.engine.LaneInputTruth8236.change5m8491(ts, now)
        val hasMomentumHistory = ts.history.count { it.priceUsd.isFinite() && it.priceUsd > 0.0 } >= 8 &&
            ts.history.lastOrNull()?.let { freshObservation8491(it.ts, now) } == true
        extras["momentumScore"] = if (known.momentum && hasMomentumHistory) meta.momScore else null
        extras["priceMomentumPct"] = observedChange
        val momentumScore = (extras["momentumScore"] as? Double) ?: 50.0
        val pressure = observedPressure8491(ts, now) ?: meta.pressScore

        extras["rsiOversold"] = hasMomentumHistory && known.momentum && meta.rsi < 30.0
        extras["momentumUp"] = known.momentum && (if (hasMomentumHistory) momentumScore > 55.0 else (observedChange ?: 0.0) > 0.0)
        extras["momentumWeak"] = known.momentum && (if (hasMomentumHistory) momentumScore < 35.0 else (observedChange ?: 0.0) < 0.0)
        extras["higherLows"] = known.momentum && ts.history.size >= 8 && !meta.lowerHighs
        extras["pumpBuilding"] = known.buyPressure && known.momentum && pressure > 65.0 && momentumScore > 60.0

        extras["liquidityDraining"] = meta.breakdown
        extras["volumeExpanding"] = known.volume && meta.volScore > 60.0

        extras["accumulationAtVal"] = meta.curveStage.contains("ACCUM", ignoreCase = true)
        extras["sellCluster"] = known.buyPressure && meta.pressScore < 30.0

        extras["phase"] = ts.phase
        extras["price"] = ts.lastPrice.coerceAtLeast(0.0)

        // V5.0.7401 — causal launch timing reaches V3 before chart confirmation.
        try {
            val launch = com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts)
            extras["launchPhase7401"] = launch.phase.name
            extras["launchIgnition7401"] = launch.phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION
            extras["launchPreIgnition7401"] = launch.phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION
            extras["launchExpanding7401"] = launch.phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.EXPANDING
            extras["launchPostPumpFade7401"] = launch.tooLateForSnipe
            extras["launchBuyShare7401"] = launch.buySharePct
            extras["launchBuyerBreadth7401"] = launch.distinctBuyers60s
            extras["launchLargestBuyerSharePct7450"] = launch.largestBuyerSharePct60s
            extras["launchTop3BuyerSharePct7450"] = launch.top3BuyerSharePct60s
            extras["launchRepeatBuyerWallets7450"] = launch.repeatBuyerWallets60s
            extras["launchSmartMoneyBuyers7450"] = launch.smartMoneyBuyers60s
            extras["launchDevBuy7401"] = launch.devBuyTx60s > 0
            extras["launchDevSell7401"] = launch.devSellTx60s > 0
            extras["launchAcceleration7401"] = launch.accelerationRising
            extras["launchCreateMultiple7401"] = launch.createMultiple ?: 0.0
        } catch (_: Throwable) {}

        // V5.9.202: Wire memory layer to TokenWinMemory instead of hardcoded 0
        extras["memoryScore"] = try {
            com.lifecyclebot.engine.TokenWinMemory.getMemoryScoreForMint(ts.mint.orEmpty())
        } catch (_: Exception) { 0 }

        try {
            val suppressionPenalty =
                com.lifecyclebot.engine.DistributionFadeAvoider.getSuppressionPenalty(ts.mint)
            val isFatalSuppression =
                com.lifecyclebot.engine.DistributionFadeAvoider.isFatalSuppression(ts.mint)
            val suppressionReason =
                com.lifecyclebot.engine.DistributionFadeAvoider.checkRawStrategySuppression(ts.mint)

            extras["suppressionPenalty"] = suppressionPenalty
            extras["isFatalSuppression"] = isFatalSuppression
            extras["suppressionReason"] = suppressionReason
        } catch (_: Exception) {
            extras["suppressionPenalty"] = 0
            extras["isFatalSuppression"] = false
            extras["suppressionReason"] = null
        }

        // V5.0.7403 — mint-local recovery contract. A token that already
        // failed a thesis may re-enter only after ReentryRecoveryMode proves a
        // real reclaim. This is not a lane-wide gate.
        try {
            val recoveryCandidate7403 = com.lifecyclebot.engine.ReentryRecoveryMode.isRecoveryCandidate(ts.mint)
            extras["recoveryCandidate7403"] = recoveryCandidate7403
            if (recoveryCandidate7403) {
                val recovery7403 = com.lifecyclebot.engine.ReentryRecoveryMode.evaluateRecovery(ts)
                extras["recoveryCanReenter7403"] = recovery7403.canReenter
                extras["recoveryScore7403"] = recovery7403.recoveryScore
                extras["recoverySizeMult7403"] = recovery7403.sizeMultiplier
                extras["recoveryReason7403"] = recovery7403.reason
            } else {
                extras["recoveryCanReenter7403"] = false
                extras["recoveryScore7403"] = 0.0
                extras["recoverySizeMult7403"] = 0.0
                extras["recoveryReason7403"] = "NOT_RECOVERY_CANDIDATE"
            }
        } catch (_: Throwable) {
            extras["recoveryCandidate7403"] = false
            extras["recoveryCanReenter7403"] = false
        }

        // V5.9.202: Wire copytrade layer to DistributionFadeAvoider suppression data
        // copyTradeStale = token has been seen & invalidated before (stale pattern)
        // copyTradeCrowded = token is currently under copy-trade suppression
        extras["copyTradeStale"] = try {
            com.lifecyclebot.engine.DistributionFadeAvoider.checkRawStrategySuppression(ts.mint)
                ?.contains("COPY_TRADE", ignoreCase = true) == true
        } catch (_: Exception) { false }
        extras["copyTradeCrowded"] = try {
            com.lifecyclebot.engine.DistributionFadeAvoider.getSuppressionPenalty(ts.mint) >= 15
        } catch (_: Exception) { false }

        // V5.9.202: Wire HoldTimeOptimizerAI — pass setupQuality and volatility regime
        extras["setupQuality"] = meta.setupQuality.ifBlank { "C" }
        // V5.0.9838 — the coin's own volatility regime on its decoded trades when it has enough of them; meta.volScore otherwise.
        val tapeVol9838 = try {
            if (com.lifecyclebot.v3.scoring.CoinTapeWindow9838.read(ts.mint) != null)
                com.lifecyclebot.v3.scoring.VolatilityRegimeAI.forCoin9838(ts.mint, ts.symbol).regime else null
        } catch (_: Throwable) { null }
        extras["volatilityRegime"] = when {
            tapeVol9838 != null -> volatilityRegimeName9838(tapeVol9838)
            meta.volScore >= 80 -> "EXTREME"
            meta.volScore >= 65 -> "HIGH"
            meta.volScore >= 45 -> "NORMAL"
            meta.volScore >= 25 -> "LOW"
            else -> "CALM"
        }
        extras["totalEntryScore"] = (meta.pressScore + meta.momScore + meta.volScore).toInt().coerceIn(0, 100)

        // V5.0.9838 — OrderFlowImbalanceAI / SmartMoneyDivergenceAI / VolatilityRegimeAI read the coin's own bars from its
        // decoded trades themselves (CoinTapeWindow9838); the DexScreener candle lists (vol × hourly buy ratio) that stood
        // here as buyVolumes / sellVolumes / recentCloses are gone.

        // V5.9.202: Wire LiquidityCycleAI — feed current token pool data so it can
        // update market-wide state when it hasn't been seeded yet
        // Signature: updateMarketState(totalLiquidityUsd, poolCount, topPoolLiquidities)
        try {
            val cycleState = com.lifecyclebot.v3.scoring.LiquidityCycleAI.getCurrentState()
            if (cycleState.avgPoolLiquidity <= 0 && ts.lastLiquidityUsd > 0) {
                // Seed with this token's data so first-ever score isn't 0
                com.lifecyclebot.v3.scoring.LiquidityCycleAI.updateMarketState(
                    totalLiquidityUsd = ts.lastLiquidityUsd * 50.0,
                    poolCount = 50,
                    topPoolLiquidities = mapOf(ts.mint.orEmpty() to ts.lastLiquidityUsd)
                )
            }
        } catch (_: Exception) { }

        // V5.9.1453 — separate "data pending" from "confirmed zero holders".
        // Setting zeroHolders=true defeats the FATAL paper-learning bypass
        // (rugScore>=95 && rugFlagsClean). On a sub-2-minute pump.fun
        // launch the holder API hasn't returned yet so peakHolderCount=0
        // is "pending", NOT "zero". Only assert zeroHolders once
        // holderDataResolved=true AND the resolved count is 0.
        extras["zeroHolders"] = ts.holderDataResolved && ts.peakHolderCount <= 0
        // V5.9.1512 — ROOT FIX: "pureSellPressure" false-positive on fresh launches.
        // Snapshot showed V3_FATAL_EARLY_RETURN=773 (the single biggest killer),
        // every fresh PUMP launch dying EXTREME_RUG_RISK_100. RugModel stacks +25
        // risk for pureSellPressure; on a sub-2-minute launch the orderflow feed
        // hasn't resolved so meta.pressScore=0 ("balanced (0%)" in logs), and the
        // old `pressScore < 20.0` treated that UNINITIALISED zero as the most
        // bearish possible signal — slandering every fresh mint as a pure-dump and
        // shoving its risk to the 100 ceiling. DataOrchestrator itself defaults
        // genuine no-data to 50.0 (neutral, line 423: `else 50.0`), so a literal
        // 0.0 here means "feed not resolved yet", NOT "100% sellers".
        // Same data-pending vs confirmed-zero distinction already applied to
        // zeroHolders above. Only assert pureSellPressure when there is REAL
        // pressure data: a low-but-nonzero reading (genuine sell skew), never the
        // uninitialised 0.0. Train-First doctrine: pending data must reach FDG.
        extras["pureSellPressure"] = known.buyPressure && meta.pressScore in 0.01..20.0
        extras["unsellableSignal"] = safety.isBlocked

        extras["suspiciousName"] =
            ts.symbol.length <= 1 || ts.symbol.all { it.isDigit() }

        return extras
    }

    /** Pure (V5.0.9838): VolatilityRegimeAI's regime in the names MomentumAI and HoldTimeOptimizerAI read (ELEVATED reads as HIGH). */
    internal fun volatilityRegimeName9838(r: com.lifecyclebot.v3.scoring.VolatilityRegimeAI.VolatilityRegime): String = when (r) {
        com.lifecyclebot.v3.scoring.VolatilityRegimeAI.VolatilityRegime.CALM -> "CALM"
        com.lifecyclebot.v3.scoring.VolatilityRegimeAI.VolatilityRegime.NORMAL -> "NORMAL"
        com.lifecyclebot.v3.scoring.VolatilityRegimeAI.VolatilityRegime.ELEVATED -> "HIGH"
        com.lifecyclebot.v3.scoring.VolatilityRegimeAI.VolatilityRegime.EXTREME -> "EXTREME"
    }
}
