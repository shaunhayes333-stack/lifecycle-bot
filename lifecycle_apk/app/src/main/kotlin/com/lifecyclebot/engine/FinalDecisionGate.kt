package com.lifecyclebot.engine

import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.CandidateDecision
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.allowLiveMicroProbe
import com.lifecyclebot.data.maxLiveBuySol
import com.lifecyclebot.data.maxPoolImpactPct
import com.lifecyclebot.data.maxWalletRiskPerTradePct
import com.lifecyclebot.data.minLiveBuySol
import com.lifecyclebot.engine.quant.EVCalculator
import com.lifecyclebot.engine.sell.LiveBuyAdmissionGate
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.v3.scoring.FluidLearningAI
import java.util.concurrent.ConcurrentHashMap

/** Signed flow has its own sequence. A price update is not required for a buyer or seller change. */
internal fun fdgBuyerStamp(mint: String): String = "|buyers9302=" + BuyerFlow8666.revision9302(mint)

internal fun fdgScore(value: Double): Double =
    if (value.isFinite()) value.coerceIn(-100.0, 150.0) else Double.NaN

internal fun fdgSpecialistClears(laneEvidenceScore7243: Double, canonicalV3Score7243: Double, canonicalFloor7266: Double): Boolean =
    laneEvidenceScore7243.isFinite() && laneEvidenceScore7243 >= canonicalFloor7266 &&
        (!canonicalV3Score7243.isFinite() || laneEvidenceScore7243 > canonicalV3Score7243)

/** A generic WAIT can use this mint's admitted setup and positive move at its own sized cost. */
internal fun fdgOwnSetupClears(admission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?): Boolean {
    val net = admission?.tokenNetAtSizedCost9553 ?: return false
    return admission.admitted && !admission.chosenSetup.isNullOrBlank() && net.isFinite() && net > 0.0
}

@Deprecated(
    message = "V3 Architecture Migration: Use v3/decision/FinalDecisionEngine instead",
    replaceWith = ReplaceWith("FinalDecisionEngine", "com.lifecyclebot.v3.decision.FinalDecisionEngine"),
    level = DeprecationLevel.WARNING
)
object FinalDecisionGate {
    /** V5.0.8079 — headroom over the SOL/USD-priced route floor when a live ticket is sealed at that floor. */
    private const val SEAL_FLOOR_HEADROOM_8079 = 0.03


    data class FinalDecision(
        val shouldTrade: Boolean,
        val mode: TradeMode,
        val approvalClass: ApprovalClass,
        val quality: String,
        val confidence: Double,
        val edge: EdgeVerdict,
        val blockReason: String?,
        val blockLevel: BlockLevel?,
        val sizeSol: Double,
        val tags: List<String>,
        val mint: String,
        val symbol: String,
        val approvalReason: String,
        val gateChecks: List<GateCheck>,
        val effectiveEntryScore7687: Int = -1,
        val candidateVersion7835: Long = 0L,
        val canonicalLane7835: String = "",
    ) {
        // Freeze the observation on the effective size check. Keep the sealed economic return unchanged.
        val crossTalkEntry: EntrySignalCredit.Stamp?
            get() = if (!shouldTrade || mode != TradeMode.LIVE || candidateVersion7835 <= 0L) null
                else gateChecks.lastOrNull { it.name == "crosstalk_size" && it.passed }?.crossTalkEntry
                    ?.takeIf { it.mint == mint && it.lane == canonicalLane7835 && it.version == candidateVersion7835 &&
                        it.mode == mode.name }

        internal val forecastCredit9553: ForecastEntryCredit9553.Stamp?
            get() = if (!shouldTrade || candidateVersion7835 <= 0L) null else
                gateChecks.lastOrNull { it.name == "forecast_entry_credit_9553" && it.passed }?.forecastCredit9553
                    ?.takeIf { it.mint == mint && it.lane == canonicalLane7835 && it.mode == mode.name &&
                        it.version == candidateVersion7835 }

        // V5.9.1368 — PROBE_ONLY is an APPROVED dust-size buy, NOT a veto. The lane
        // wait-override path (BotService ~7616/7640) deliberately returns
        // shouldTrade=true with blockReason="PROBE_ONLY" + qualityPenalty=DUST size to
        // execute a tiny learning probe on liq-OK-but-weak tokens. The old
        // `blockReason == null` rule treated that tag as a hard veto, so canExecute()
        // returned false and the probe NEVER fired — 14,096 probe-buys killed in one
        // session (top FDG block reason), collapsing execs/day to 139 vs the 500-1000
        // floor. PROBE_ONLY is the single biggest volume choke. Treat it (and only it)
        // as executable; every other blockReason still vetoes. Size is already dusted
        // upstream via qualityPenalty=LANE_DUST_PROBE_SIZE_MULT, so this respects the
        // P0.7 "no normal-size zero-signal buy" rule — it only frees the TINY probe.
        val rejectTaxonomy: RejectTaxonomy.Classification?
            get() = if (!shouldTrade || approvalClass == ApprovalClass.BLOCKED || blockReason != null) {
                RejectTaxonomy.classify(blockReason ?: approvalReason, null)
            } else null

        // Freeze the owner alongside the actual FDG verdict. A later seal or asynchronous label cannot reassign it.
        val nativeSelection8506: Boolean = mode == TradeMode.LIVE &&
            !com.lifecyclebot.engine.truth.FdgGate8365.shadowOnly8393() &&
            com.lifecyclebot.engine.cortex.Cortex7885.nativeOwnsSelection8506(canonicalLane7835.ifBlank {
                tags.firstOrNull { it.startsWith("lane:") }?.removePrefix("lane:").orEmpty()
            })

        init {
            val taxonomy = rejectTaxonomy
            if (taxonomy != null) {
                // V5.0.7920 — a refused verdict is also observed for its forward
                // return. Before this, only verdicts that reached ExecutableOpenGate
                // were labelled, so on a LIVE book that refused everything at the
                // FDG (5.0.7914: block=1540, allow=0) the Cortex captured nothing,
                // the lane playbooks tagged nothing, and NO_TRIGGER could never
                // earn its way out of refusal. The labeler dedups per (mint, lane).
                val refusedLane7920 = canonicalLane7835.ifBlank {
                    tags.firstOrNull { it.startsWith("lane:") }?.removePrefix("lane:").orEmpty()
                }
                val incumbent8506 = if (nativeSelection8506 && !shouldTrade) false else null
                ChokeReliefBus.launch("FDG_REJECT_TAXONOMY_4427", mint) {
                    try { RejectTaxonomyLedger.record(taxonomy, "FDG_${mode.name}", blockReason ?: approvalReason) } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("FDG_REJECT_TAXONOMY_4427_${taxonomy.category.name}") } catch (_: Throwable) {}
                    if (!shouldTrade && mint.isNotBlank() && refusedLane7920.isNotBlank()) try {
                        com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.observe(mint, refusedLane7920, false, blockReason ?: approvalReason, incumbent8506 = incumbent8506)
                    } catch (_: Throwable) {}
                }
            }
        }

        // V5.0.7548 — PAPER canonical capital rehearses LIVE-equivalent decisions.
        // PAPER_PROBE / PAPER_EXPLORATION remain shadow/diagnostic classifications.
        fun canExecute(): Boolean = shouldTrade && blockReason == null && isBenchmarkQuality()
        fun isBenchmarkQuality(): Boolean = approvalClass in listOf(ApprovalClass.LIVE, ApprovalClass.PAPER_BENCHMARK)
        fun isExploration(): Boolean = approvalClass == ApprovalClass.PAPER_EXPLORATION

        fun summary(): String = buildString {
            append(if (shouldTrade) "✅" else "❌")
            append(" $symbol | $approvalClass | $quality | ${confidence.toInt()}% | ${edge.name}")
            if (blockReason != null) append(" | BLOCKED: $blockReason")
            if (shouldTrade) append(" | ${sizeSol.format(3)} SOL")
        }
    }

    enum class TradeMode {
        PAPER,
        LIVE,
    }

    enum class EdgeVerdict {
        STRONG,
        WEAK,
        SKIP,
    }

    enum class BlockLevel {
        HARD,
        EDGE,
        CONFIDENCE,
        MODE,
        SIZE,
    }

    enum class ApprovalClass {
        LIVE,
        PAPER_BENCHMARK,
        PAPER_EXPLORATION,
        PAPER_PROBE,
        BLOCKED,
    }

    fun FinalDecision.isProbe(): Boolean = approvalClass == ApprovalClass.PAPER_PROBE

    data class GateCheck(
        val name: String,
        val passed: Boolean,
        val reason: String?,
        val crossTalkEntry: EntrySignalCredit.Stamp?,
        val forecastCredit9553: ForecastEntryCredit9553.Stamp? = null,
    ) {
        // Keep the three-argument constructor at the other call sites in evaluate().
        constructor(name: String, passed: Boolean, reason: String?) : this(name, passed, reason, null)
    }

    data class ClosedLoopFeedback(
        val lifetimeWinRate: Double = 50.0,
        val lifetimeTrades: Int = 0,
        val smoothedWinRate: Double = 50.0,
        val lastUpdateTime: Long = 0L,
    )

    @Volatile
    private var closedLoopFeedback = ClosedLoopFeedback()

    private data class FdgVerdictCacheEntry(val verdict: FinalDecision, val tsMs: Long)
    private val fdgVerdictCache = ConcurrentHashMap<String, FdgVerdictCacheEntry>()
    private const val FDG_VERDICT_CACHE_TTL_MS = 12_000L

    private fun candidateVersionOf(ts: TokenState, candidate: CandidateDecision, laneScore: Double, candidateVersion: Long): String {
        // V5.0.7623 — candidate generation is resolved exactly once at FDG
        // evaluation entry and passed through cache/fanout/causal surfaces.
        // Mutable score/safety/liquidity evidence still busts the cache below.
        val canonicalVersion = candidateVersion
        return listOf(
            canonicalVersion,
            candidate.signal,
            candidate.finalSignal.ifBlank { candidate.signal },
            candidate.blockReason,
            laneScore,
            ts.safety.tier.name,
            ts.safety.rugcheckScore,
            ts.safety.hardBlockReasons.sorted().joinToString(","),
            if (ts.lastLiquidityUsd > 0.0) "LIQUID" else "NO_LIQ",
            ts.lastLiquidityUsd, ts.lastPriceUpdate, ts.lastPriceSource,
            candidate.aiConfidence, candidate.edgeVeto, candidate.entryScore,
            candidate.finalQuality, candidate.setupQuality, candidate.edgeQuality, candidate.qualityPenalty,
            candidate.phase, candidate.edgePhase, candidate.edgeConfidence, candidate.isOptimalEntry,
            candidate.shouldTrade, ts.tokenMap.routeStatus, ts.tokenMap.updatedAtMs,
        ).joinToString("|")
    }

    private fun runtimeGenerationKey(): String = try {
        BotRuntimeController.currentGeneration().toString()
    } catch (_: Throwable) { "0" }

    internal fun fdgCacheKey(ts: TokenState, candidate: CandidateDecision, lane: String, side: String, laneScore: Double, candidateVersion: Long, proposedSizeSol: Double): String =
        "${proposedSizeSol}|${runtimeGenerationKey()}|${ts.mint}|${RuntimeModeAuthority.isPaper()}|${candidateVersionOf(ts, candidate, laneScore, candidateVersion)}|${lane.uppercase()}|${side.uppercase()}"

    private fun candidateSide9320(candidate: CandidateDecision): String =
        candidate.finalSignal.ifBlank { candidate.signal }.ifBlank { "UNKNOWN" }

    private fun sizingAwareCacheKey9320(
        key: String,
        receipt: com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Receipt?,
        featureRevision8283: Long,
        admission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
    ): String = key + "|priorShape9320=${receipt?.cacheKey ?: "NONE"}" +
        fdgEvidenceKey9550(featureRevision8283, admission) +
        (if (RuntimeModeAuthority.isLive()) "|cash=${EfficiencyLayer.walletReads.revision}|blind=${com.lifecyclebot.engine.truth.LiveBootRecovery8074.blindNow(System.currentTimeMillis())}" else "")

    internal fun fdgEvidenceKey9550(
        revision: Long,
        decision: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
    ): String = buildString {
        append("|ev9550=").append(revision)
        if (decision == null) { append("|NONE"); return@buildString }
        append('|').append(decision.terminal.name).append('|').append(decision.specific)
        // Length-prefix semantic text; no debug trace is copied into hot cache keys.
        for (value in listOf(decision.reason, decision.chosenSetup, decision.basis,
            decision.evaluatedStage, decision.evaluatedEntryWait)) {
            if (value == null) append("|-") else append('|').append(value.length).append(':').append(value)
        }
        append('|').append(decision.expectedNetPct).append('|').append(decision.costPct)
        append('|').append(decision.costSizeSol).append('|').append(decision.costMargin8391)
        append('|').append(decision.nativePhaseWitness8528).append('|').append(decision.strategyClockWitness8535)
        append('|').append(decision.laneQualified8577)
        append('|').append(decision.tokenNetAtSizedCost9553).append('|').append(decision.sheetFence8323)
    }

    /** Preserves route-degradation telemetry without expanding the hot evaluator's verifier frame. */
    private fun noteDegradedHelius9551(
        mode: TradeMode, ts: TokenState, laneName: String, candidate: CandidateDecision,
        tags: MutableList<String>, checks: MutableList<GateCheck>,
    ) {
        if (mode == TradeMode.LIVE && !KeyValidator.isLive("helius")) {
            // V5.0.3861 — Helius is one RPC/proof provider, not global trading authority.
            // A 429 here must not hard-block buys while Jupiter/PumpPortal/Dex routes and
            // wallet-local checks can still operate. Surface degraded finality so sizing,
            // route telemetry, sell authority, and reconciler can be conservative; do not
            // set blockReason/shouldTrade=false at FDG. True hard safety still lives in
            // rug/liquidity/mint/freeze/blacklist gates and the executor choke point.
            try { PipelineHealthCollector.labelInc("FDG_LIVE_HELIUS_DEGRADED_SOFTSHAPE") } catch (_: Throwable) {}
            try { ForensicLogger.lifecycle("FDG_LIVE_HELIUS_DEGRADED_SOFTSHAPE", "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$laneName side=${candidateSide9320(candidate)}") } catch (_: Throwable) {}
            tags.add("helius_degraded_softshape")
            checks.add(GateCheck("helius_live_finality_degraded", true, "Helius unhealthy; continue via route/wallet proof fallbacks, no FDG hard block"))
        }
    }

    // V5.0.9907 (R406) — a meme buy's size is not scaled by the wallet's drawdown (9880 put DrawdownCircuitAgg here, a figure
    // over every coin). A live buy is R200's balance stake and LiveRiskPolicy7807 replaces this size with it, so only paper
    // was shrunk, down to 0.2x after a losing run; paper now sizes as live does. Non-meme lanes are unchanged.
    private fun symbolicSizeForEntry(symCtx: SymbolicContext?, memeOnly: Boolean): Double = try {
        if (memeOnly) 1.0
        else symCtx?.getSizeAdjustment() ?: 1.0
    } catch (_: Exception) { 1.0 }

    private fun cachedFdgVerdict(key: String, mint: String, pinnedRevision9550: Long): FinalDecision? {
        val now = System.currentTimeMillis()
        val e = fdgVerdictCache[key] ?: return null
        if (now - e.tsMs <= FDG_VERDICT_CACHE_TTL_MS) {
            // A coalesced producer can advance the mint after pinning the key, without invalidating this map.
            if (com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(mint) != pinnedRevision9550) return null
            if (!key.endsWith(fdgBuyerStamp(mint))) return null
            try { PipelineHealthCollector.labelInc("FDG_VERDICT_CACHE_HIT") } catch (_: Throwable) {}
            return e.verdict
        }
        fdgVerdictCache.remove(key)
        return null
    }

    private fun rememberFdgVerdict(key: String, verdict0: FinalDecision): FinalDecision {
        // V5.0.8418 — the sealed-size economics verdict (sealedCostHolds8209) names and zero-sizes the decision it refused.
        val econ8418 = com.lifecyclebot.engine.truth.FdgGate8365.takeFinalEconomics8418(verdict0.mint, verdict0.canonicalLane7835)
        val verdict = if (econ8418 == null || verdict0.shouldTrade) verdict0 else verdict0.copy(
            blockReason = econ8418, blockLevel = BlockLevel.EDGE, sizeSol = 0.0)
        fdgVerdictCache[key] = FdgVerdictCacheEntry(verdict, System.currentTimeMillis())
        // V5.0.7951 — a lane block ends before authorize(): name it; a capital-only block is still owner + intent.
        try { SpecialistOwnership7951.onFdgVerdict7951(verdict.mint, verdict.canonicalLane7835, verdict.candidateVersion7835, verdict.shouldTrade, verdict.blockReason, mode = verdict.mode.name) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.StrongTrail9231.onFdg9231(verdict.mint, verdict.shouldTrade, verdict.blockReason) } catch (_: Throwable) {}   // V5.0.9231
        if (fdgVerdictCache.size > 4096) {
            val cutoff = System.currentTimeMillis() - FDG_VERDICT_CACHE_TTL_MS
            fdgVerdictCache.entries.removeIf { it.value.tsMs < cutoff }
        }
        return verdict
    }

    fun invalidateCandidate6734(mint: String) {
        fdgVerdictCache.keys.removeIf { it.contains("|${runtimeGenerationKey()}|$mint|") }
        FdgReEvalThrottle.invalidate(mint)
    }

    private const val FEEDBACK_EMA_ALPHA = 0.15
    private const val FEEDBACK_MIN_TRADES = 10
    private const val FEEDBACK_MAX_ADJUSTMENT = 15.0

    fun updateClosedLoopFeedback(lifetimeWinRate: Double, lifetimeTrades: Int) {
        val oldSmoothed = closedLoopFeedback.smoothedWinRate
        val newSmoothed = if (closedLoopFeedback.lastUpdateTime == 0L) {
            lifetimeWinRate
        } else {
            FEEDBACK_EMA_ALPHA * lifetimeWinRate + (1 - FEEDBACK_EMA_ALPHA) * oldSmoothed
        }

        closedLoopFeedback = ClosedLoopFeedback(
            lifetimeWinRate = lifetimeWinRate,
            lifetimeTrades = lifetimeTrades,
            smoothedWinRate = newSmoothed,
            lastUpdateTime = System.currentTimeMillis(),
        )

        if (kotlin.math.abs(newSmoothed - oldSmoothed) > 2.0) {
            ErrorLogger.debug(
                "FDG",
                "Closed-loop feedback: ${oldSmoothed.toInt()}% → ${newSmoothed.toInt()}% (raw: ${lifetimeWinRate.toInt()}%, ${lifetimeTrades} trades)"
            )
        }
    }

    fun getClosedLoopConfidenceAdjustment(): Double {
        val feedback = closedLoopFeedback
        if (feedback.lifetimeTrades < FEEDBACK_MIN_TRADES) return 0.0

        val smoothedRate = feedback.smoothedWinRate
        val adjustment = when {
            smoothedRate >= 65.0 -> -FEEDBACK_MAX_ADJUSTMENT
            smoothedRate >= 60.0 -> -10.0
            smoothedRate >= 55.0 -> -5.0
            smoothedRate <= 35.0 -> +FEEDBACK_MAX_ADJUSTMENT
            smoothedRate <= 40.0 -> +10.0
            smoothedRate <= 45.0 -> +5.0
            else -> 0.0
        }

        return adjustment.coerceIn(-FEEDBACK_MAX_ADJUSTMENT, FEEDBACK_MAX_ADJUSTMENT)
    }

    fun getClosedLoopState(): String {
        val feedback = closedLoopFeedback
        if (feedback.lifetimeTrades < FEEDBACK_MIN_TRADES) {
            return "INACTIVE (need ${FEEDBACK_MIN_TRADES - feedback.lifetimeTrades} more trades)"
        }
        val adj = getClosedLoopConfidenceAdjustment()
        val mode = when {
            adj < -5 -> "AGGRESSIVE"
            adj > 5 -> "DEFENSIVE"
            else -> "NEUTRAL"
        }
        return "$mode (${feedback.smoothedWinRate.toInt()}% smoothed, ${adj.toInt()}% adj)"
    }

    enum class LearningPhase {
        BOOTSTRAP,
        LEARNING,
        MATURE
    }

    // V5.9.616 — ALIGN WITH FluidLearningAI 5000-TRADE MATURITY LADDER.
    // Operator: "learning trade totals are 5000 to maturity". The old 500-trade
    // FDG ladder made the bot register 53% maturity at trade #265 and full
    // mature at trade #500, which (combined with V5.9.616 readiness rules)
    // slammed AI_DEGRADED 32% confidence floors on every entry from trade
    // #50+. Re-baselined to bootstrap=0-1000, learning=1000-3000, mature=3000+
    // matching FluidLearningAI.BOOTSTRAP_PHASE_END / MATURE_PHASE_END /
    // EXPERT_PHASE_END so the two systems agree on phase boundaries.
    // V5.9.987 — aligned to Performance Doctrine #4: bootstrap is <5000
    // lifetime trades, mature is >5000. Old boundaries (BOOTSTRAP_END=1000,
    // MATURE@3000) flipped the bot into MATURE-phase gating (evGating ON,
    // confidence floor 60%, rugcheck min 12, edge floors at mature peak)
    // at 3000 lifetime trades — 2000 trades INSIDE the doctrine bootstrap
    // band. That activated steep choke points during the doctrine-permitted
    // learning phase, capping volume below the 500-1000/day target.
    private const val FDG_BOOTSTRAP_END = 2000
    private const val FDG_LEARNING_END = 5000
    private const val FDG_EXPERT_END = 8000

    fun getLearningPhase(tradeCount: Int): LearningPhase = when {
        tradeCount <= FDG_BOOTSTRAP_END -> LearningPhase.BOOTSTRAP
        tradeCount <= FDG_LEARNING_END -> LearningPhase.LEARNING
        else -> LearningPhase.MATURE
    }

    fun getLearningProgress(tradeCount: Int, winRate: Double): Double {
        // V5.9.616 — 4-phase curve to 5000 trades.
        // 0-1000:    0.0 → 0.50  (bootstrap)
        // 1000-3000: 0.50 → 0.80 (learning)
        // 3000-5000: 0.80 → 1.0  (expert)
        // Win-rate bonus removed: a 27% WR bot doesn't deserve a +10% maturity
        // gift just because it had a lucky streak. Maturity is purely volume.
        val baseProgress = when {
            tradeCount <= FDG_BOOTSTRAP_END ->
                (tradeCount.toDouble() / FDG_BOOTSTRAP_END) * 0.50
            tradeCount <= FDG_LEARNING_END ->
                0.50 + ((tradeCount - FDG_BOOTSTRAP_END).toDouble() /
                        (FDG_LEARNING_END - FDG_BOOTSTRAP_END)) * 0.30
            tradeCount <= FDG_EXPERT_END ->
                0.80 + ((tradeCount - FDG_LEARNING_END).toDouble() /
                        (FDG_EXPERT_END - FDG_LEARNING_END)) * 0.20
            else -> 1.0
        }
        return baseProgress.coerceIn(0.0, 1.0)
    }

    fun lerp(loose: Double, strict: Double, progress: Double): Double {
        return loose + (strict - loose) * progress
    }

    var hardBlockRugcheckMin = 2
    var hardBlockBuyPressureMin = 10.0
    var hardBlockTopHolderMax = 80.0

    data class ModeLossRecord(
        val mode: String,
        val timestamp: Long,
        val pnlPct: Double,
    )

    private val recentModeLosses = mutableListOf<ModeLossRecord>()
    private const val MODE_LOSS_WINDOW_MS = 60 * 60 * 1000L
    private const val MODE_FREEZE_THRESHOLD = 100

    fun recordModeLoss(mode: String, pnlPct: Double) {
        if (pnlPct >= 0) return

        synchronized(recentModeLosses) {
            recentModeLosses.add(ModeLossRecord(mode.uppercase(), System.currentTimeMillis(), pnlPct))
            val cutoff = System.currentTimeMillis() - MODE_LOSS_WINDOW_MS
            recentModeLosses.removeAll { it.timestamp < cutoff }
        }

        ErrorLogger.debug("FDG", "Mode loss recorded: $mode (${pnlPct}%) | Recent: ${getModeRecentLosses(mode)} losses")
    }

    fun getModeRecentLosses(mode: String): Int {
        val cutoff = System.currentTimeMillis() - MODE_LOSS_WINDOW_MS
        val normalizedMode = mode.uppercase()

        return synchronized(recentModeLosses) {
            recentModeLosses.count {
                it.timestamp >= cutoff &&
                    (it.mode.contains(normalizedMode) || normalizedMode.contains(it.mode))
            }
        }
    }

    fun isModeFrozen(mode: String): Boolean {
        return getModeRecentLosses(mode) >= MODE_FREEZE_THRESHOLD
    }

    var earlySnipeEnabled = true
    var earlySnipeMaxAgeMinutes = 15
    var earlySnipeMinScore = 30.0
    var earlySnipeMinLiquidity = 5000.0

    var evGatingEnabled = false
    var minExpectedValue = 1.0
    var maxRugProbability = 0.30
    var useKellySizing = false
    var kellyFraction = 0.5
    var maxKellySize = 0.10

    private const val CONF_FLOOR_BOOTSTRAP = 8.0   // V5.9.266: moderate (was 6 at V5.9.263)
    private const val CONF_FLOOR_MATURE = 60.0

    var paperConfidenceBase = 8.0  // V5.9.184: was 3.0 — raises bootstrap WR floor toward 25-50% target
    var liveConfidenceBase = 0.0

    private var consecutiveBlockCount = 0
    private var lastBlockReason: String? = null
    private var adaptiveRelaxationActive = false
    private const val DANGER_ZONE_BYPASS_THRESHOLD = 20 // V5.9.213: raised from 8 — stops junk entering after losing streak
    private const val MEMORY_BYPASS_THRESHOLD = 25 // V5.9.213: raised from 10
    private const val MAX_RELAXATION_TRADES = 15  // V5.9.643: raised 3→15 (3 trades burned out too fast when AntiChoke not actively holding forceAdaptiveRelaxation; starvation recovered in 3 trades then floors snapped back)
    private var relaxationTradesUsed = 0

    fun recordBlock(reason: String) {
        consecutiveBlockCount++
        lastBlockReason = reason

        if (consecutiveBlockCount >= DANGER_ZONE_BYPASS_THRESHOLD && !adaptiveRelaxationActive) {
            adaptiveRelaxationActive = true
            relaxationTradesUsed = 0
            ErrorLogger.warn("FDG", "🔓 ADAPTIVE RELAXATION ACTIVATED after $consecutiveBlockCount consecutive blocks")
        }
    }

    fun recordTradeExecuted() {
        if (adaptiveRelaxationActive) {
            // V5.9.616 — do NOT consume relaxation budget while AntiChoke is
            // forcing it on. The 3-trade cap was meant for in-FDG soft-block
            // recovery, not for the bot-wide starvation immune system. While
            // AntiChoke says SOFTEN/RECOVERY, relaxation persists until the
            // operator's trade-rate target is recovered.
            val antiChokeForcing = try {
                com.lifecyclebot.engine.AntiChokeManager.isSoftening()
            } catch (_: Throwable) { false }
            if (!antiChokeForcing) {
                relaxationTradesUsed++
                if (relaxationTradesUsed >= MAX_RELAXATION_TRADES) {
                    adaptiveRelaxationActive = false
                    relaxationTradesUsed = 0
                    ErrorLogger.info("FDG", "🔒 Adaptive relaxation deactivated (used $MAX_RELAXATION_TRADES relaxed trades)")
                }
            }
        }
        consecutiveBlockCount = 0
        lastBlockReason = null
    }

    /**
     * V5.9.616 — AntiChoke → FDG bridge. AntiChokeManager calls this when
     * it transitions to SOFTEN or RECOVERY so confidence floors relax
     * immediately, without waiting for 20 consecutive blocks. The operator
     * rule is: "the choke manager isnt doing its job. its meant to be able
     * to drop scoring if need be unchoke trading the scanner and watchlist
     * instantly". This is the lever AntiChoke pulls.
     */
    /** V5.9.620 — public read for UI / status panels. */
    fun isAdaptiveRelaxationActive(): Boolean = adaptiveRelaxationActive

    fun forceAdaptiveRelaxation(reason: String) {
        if (adaptiveRelaxationActive) return
        adaptiveRelaxationActive = true
        relaxationTradesUsed = 0
        ErrorLogger.warn("FDG", "🔓 ADAPTIVE RELAXATION FORCED by $reason — confidence floors dropped")
    }

    /**
     * V5.9.616 — explicit clear (for AntiChoke when it returns to CLEAR).
     */
    fun clearAdaptiveRelaxation(reason: String) {
        if (!adaptiveRelaxationActive) return
        adaptiveRelaxationActive = false
        relaxationTradesUsed = 0
        consecutiveBlockCount = 0
        ErrorLogger.info("FDG", "🔒 Adaptive relaxation cleared by $reason")
    }

    fun shouldBypassSoftBlock(blockType: String): Boolean {
        if (!adaptiveRelaxationActive) return false

        return when (blockType) {
            "DANGER_ZONE_TIME" -> consecutiveBlockCount >= DANGER_ZONE_BYPASS_THRESHOLD
            "MEMORY_NEGATIVE_BLOCK" -> consecutiveBlockCount >= MEMORY_BYPASS_THRESHOLD
            else -> false
        }
    }

    fun getAdaptiveFilterStatus(): String {
        return if (adaptiveRelaxationActive) {
            "🔓 RELAXED (blocks=$consecutiveBlockCount, used=$relaxationTradesUsed/$MAX_RELAXATION_TRADES)"
        } else {
            "🔒 STRICT (blocks=$consecutiveBlockCount)"
        }
    }

    data class AdjustedThresholds(
        val learningPhase: LearningPhase,
        val progress: Double,
        val tradeCount: Int,
        val winRate: Double,
        val rugcheckMin: Int,
        val buyPressureMin: Double,
        val topHolderMax: Double,
        val confidenceBase: Double,
        val edgeMinBuyPressure: Double,
        val edgeMinLiquidity: Double,
        val edgeMinScore: Double,
        val evGatingEnabled: Boolean,
        val maxRugProbability: Double,
    )

    fun getAdjustedThresholds(tradeCount: Int, winRate: Double): AdjustedThresholds {
        val phase = getLearningPhase(tradeCount)
        // V5.9.620 — ANTI-CHOKE TEETH. When adaptive relaxation is active
        // (driven by AntiChokeManager SOFTEN/RECOVERY), pin the lerp
        // progress to 0.0. This drops EVERY downstream floor — rugcheck,
        // buy-pressure, top-holder, confidence, edge gates — back to
        // bootstrap levels regardless of trade count. Without this,
        // forceAdaptiveRelaxation() only halved the confidence floor
        // (line 443) and bypassed two specific soft-blocks; the
        // 5000-trade ladder thresholds kept blocking entries during a
        // starvation event. Operator: "the choke manager isnt doing
        // its job — its meant to be able to drop scoring if need be
        // and unchoke trading instantly."
        val rawProgress = getLearningProgress(tradeCount, winRate)
        val progress = if (adaptiveRelaxationActive) 0.0 else rawProgress
        // EV gating must also drop while relaxed — it's the steepest
        // late-phase choke point.
        val evGating = !adaptiveRelaxationActive && phase == LearningPhase.MATURE

        return AdjustedThresholds(
            learningPhase = phase,
            progress = progress,
            tradeCount = tradeCount,
            winRate = winRate,
            rugcheckMin = lerp(2.0, 12.0, progress).toInt(),
            buyPressureMin = lerp(10.0, 20.0, progress),
            topHolderMax = lerp(85.0, 60.0, progress),
            confidenceBase = lerp(0.0, 15.0, progress),
            edgeMinBuyPressure = lerp(38.0, 52.0, progress),
            edgeMinLiquidity = lerp(1500.0, 4000.0, progress),
            edgeMinScore = lerp(20.0, 40.0, progress),
            evGatingEnabled = evGating,
            maxRugProbability = lerp(0.35, 0.12, progress),
        )
    }

    data class MarketConditions(
        val avgVolatility: Double = 5.0,
        val buyPressureTrend: Double = 50.0,
        val recentWinRate: Double = 50.0,
        val timeSinceLastLossMs: Long = Long.MAX_VALUE,
        val sessionPnlPct: Double = 0.0,
        val totalSessionTrades: Int = 0,
        val historicalTradeCount: Int = 0,
        val entryAiWinRate: Double = 50.0,
        val exitAiAvgPnl: Double = 0.0,
        val edgeLearningAccuracy: Double = 50.0,
    )

    private var currentConditions = MarketConditions()

    fun updateMarketConditions(
        avgVolatility: Double? = null,
        buyPressureTrend: Double? = null,
        recentWinRate: Double? = null,
        timeSinceLastLossMs: Long? = null,
        sessionPnlPct: Double? = null,
        totalSessionTrades: Int? = null,
        historicalTradeCount: Int? = null,
        entryAiWinRate: Double? = null,
        exitAiAvgPnl: Double? = null,
        edgeLearningAccuracy: Double? = null,
    ) {
        currentConditions = currentConditions.copy(
            avgVolatility = avgVolatility ?: currentConditions.avgVolatility,
            buyPressureTrend = buyPressureTrend ?: currentConditions.buyPressureTrend,
            recentWinRate = recentWinRate ?: currentConditions.recentWinRate,
            timeSinceLastLossMs = timeSinceLastLossMs ?: currentConditions.timeSinceLastLossMs,
            sessionPnlPct = sessionPnlPct ?: currentConditions.sessionPnlPct,
            totalSessionTrades = totalSessionTrades ?: currentConditions.totalSessionTrades,
            historicalTradeCount = historicalTradeCount ?: currentConditions.historicalTradeCount,
            entryAiWinRate = entryAiWinRate ?: currentConditions.entryAiWinRate,
            exitAiAvgPnl = exitAiAvgPnl ?: currentConditions.exitAiAvgPnl,
            edgeLearningAccuracy = edgeLearningAccuracy ?: currentConditions.edgeLearningAccuracy,
        )
    }

    fun getAdaptiveConfidence(isPaperMode: Boolean, ts: TokenState? = null): Double {
        val learningProgress = getLearningProgress(
            currentConditions.totalSessionTrades + currentConditions.historicalTradeCount,
            currentConditions.recentWinRate
        )

        val fluidBase = lerp(CONF_FLOOR_BOOTSTRAP, CONF_FLOOR_MATURE, learningProgress)

        // ═══════════════════════════════════════════════════════════════════════════
        // V5.6.28f: UNIFIED LEARNING - LIVE uses PAPER's learned confidence
        // When switching from PAPER to LIVE, the bot should operate identically.
        // All learning from PAPER mode carries over seamlessly.
        // The only difference is tighter stop-losses applied elsewhere.
        // ═══════════════════════════════════════════════════════════════════════════
        
        // V5.9.356 — Raise the MATURE-phase floor from 36% (60×0.6) to 45%
        // (60×0.75). User report at 794 trades / 30% layer accuracy showed
        // 81% scratch rate — bot was taking too many coin-flip setups, the
        // layers couldn't learn from fee-band outcomes. A tighter mature
        // floor blocks low-conviction trades and gives the brain decisive
        // (win/loss) outcomes to learn from.
        val floor = lerp(paperConfidenceBase, CONF_FLOOR_MATURE * 0.75, learningProgress)
        val adaptiveFloor = if (adaptiveRelaxationActive) {
            (floor * 0.5).coerceAtLeast(5.0)
        } else {
            floor
        }

        val modeLabel = if (isPaperMode) "PAPER" else "LIVE"
        val fdgState = EfficiencyLayer.createFdgState(
            mode = modeLabel,
            base = paperConfidenceBase.toInt(),
            adj = 0,
            final = adaptiveFloor.toInt(),
            learning = (learningProgress * 100).toInt(),
            bootstrap = false  // V5.6.28f: Never bootstrap - learning carries over
        )
        if (EfficiencyLayer.shouldLogFdgState(fdgState)) {
            ErrorLogger.info(
                "FDG",
                "📊 FLUID CONF ($modeLabel): floor=${adaptiveFloor.toInt()}% | learning=${(learningProgress * 100).toInt()}% | UNIFIED"
            )
        }

        return adaptiveFloor
    }

    fun getAdaptiveConfidenceExplanation(isPaperMode: Boolean): String {
        val totalTrades = currentConditions.totalSessionTrades + currentConditions.historicalTradeCount
        val learningProgress = getLearningProgress(totalTrades, currentConditions.recentWinRate)
        val fluidBase = lerp(CONF_FLOOR_BOOTSTRAP, CONF_FLOOR_MATURE, learningProgress)
        val adaptive = getAdaptiveConfidence(isPaperMode)
        val diff = adaptive - fluidBase
        val sign = if (diff >= 0) "+" else ""
        val isBootstrap = isPaperMode && learningProgress < 0.40  // V5.0.4021: paper-only bootstrap display; live adapts from trade 1

        val tierLabel = try {
            val solPrice = WalletManager.lastKnownSolPrice
            val treasuryUsd = TreasuryManager.treasurySol * solPrice
            val tier = ScalingMode.activeTier(treasuryUsd)
            tier.label
        } catch (_: Exception) {
            "?"
        }

        val regimeLabel = try {
            MarketRegimeAI.getCurrentRegime().label
        } catch (_: Exception) {
            "?"
        }

        return buildString {
            append("FluidConf: base=${fluidBase.toInt()}% ${sign}${diff.toInt()}% = ${adaptive.toInt()}% ")
            append("[learning=${(learningProgress * 100).toInt()}%${if (isBootstrap) " BOOTSTRAP" else ""} ")
            append("vol=${currentConditions.avgVolatility.toInt()}% ")
            append("wr=${currentConditions.recentWinRate.toInt()}% ")
            append("buy=${currentConditions.buyPressureTrend.toInt()}% ")
            append("tier=$tierLabel ")
            append("regime=$regimeLabel ")
            append("loop=${getClosedLoopState()} ")
            append("trades=$totalTrades]")
        }
    }

    fun getFluidConfidenceInfo(): FluidConfidenceState {
        val totalTrades = currentConditions.totalSessionTrades + currentConditions.historicalTradeCount
        val learningProgress = getLearningProgress(totalTrades, currentConditions.recentWinRate)
        val paperConf = getAdaptiveConfidence(isPaperMode = true)
        val liveConf = getAdaptiveConfidence(isPaperMode = false)

        return FluidConfidenceState(
            learningProgressPct = (learningProgress * 100).toInt(),
            totalTradesLearned = totalTrades,
            paperConfThreshold = paperConf.toInt(),
            liveConfThreshold = liveConf.toInt(),
            isBootstrap = false,  // V5.0.4021: no live bootstrap status; live adapts from trade 1
            fluidBase = lerp(CONF_FLOOR_BOOTSTRAP, CONF_FLOOR_MATURE, learningProgress).toInt()
        )
    }

    data class FluidConfidenceState(
        val learningProgressPct: Int,
        val totalTradesLearned: Int,
        val paperConfThreshold: Int,
        val liveConfThreshold: Int,
        val isBootstrap: Boolean,
        val fluidBase: Int,
    ) {
        fun summary(): String = buildString {
            append("🧠 AI Learning: ${learningProgressPct}% ")
            append("($totalTradesLearned trades) | ")
            append("Conf: Paper≥${paperConfThreshold}% Live≥${liveConfThreshold}% ")
            if (isBootstrap) append("[BOOTSTRAP]")
        }
    }

    var allowEdgeOverrideInPaper = false

    private val distributionCooldowns = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val DISTRIBUTION_COOLDOWN_MS_PAPER = 20 * 1000L
    private const val DISTRIBUTION_COOLDOWN_MS_LIVE = 60 * 1000L

    fun recordDistributionExit(mint: String) {
        distributionCooldowns[mint] = System.currentTimeMillis()
        val twoHoursAgo = System.currentTimeMillis() - (2 * 60 * 60 * 1000L)
        distributionCooldowns.entries.removeIf { it.value < twoHoursAgo }
    }

    fun isInDistributionCooldown(mint: String): Boolean {
        val exitTime = distributionCooldowns[mint] ?: return false
        val elapsed = System.currentTimeMillis() - exitTime
        val cooldown = if (_isPaperModeForVeto) DISTRIBUTION_COOLDOWN_MS_PAPER else DISTRIBUTION_COOLDOWN_MS_LIVE
        return elapsed < cooldown
    }

    fun getRemainingCooldownMinutes(mint: String): Int {
        val exitTime = distributionCooldowns[mint] ?: return 0
        val elapsed = System.currentTimeMillis() - exitTime
        val cooldown = if (_isPaperModeForVeto) DISTRIBUTION_COOLDOWN_MS_PAPER else DISTRIBUTION_COOLDOWN_MS_LIVE
        val remaining = cooldown - elapsed
        return if (remaining > 0) kotlin.math.ceil(remaining / 1000.0).toInt() else 0
    }

    data class EdgeVeto(
        val timestamp: Long,
        val reason: String,
        val quality: String,
        val source: String = "LEGACY_EDGE_FILTER",   // V5.0.8207 — who judged
        val fresh: Boolean = false,                   // V5.0.8207 — verified launch freshness at the judgement
    )

    private val edgeVetoes = java.util.concurrent.ConcurrentHashMap<String, EdgeVeto>()
    // V5.9.46: Unified Edge-veto cooldown paper/live. Previous 6x stricter
    // live cooldown (30s vs 5s) kept vetoed tokens off the scanner long
    // after the reason faded, making the live scanner feel dead.
    private const val EDGE_VETO_COOLDOWN_PAPER_MS = 5 * 1000L
    private const val EDGE_VETO_COOLDOWN_LIVE_MS = 5 * 1000L

    @Volatile
    private var _isPaperModeForVeto = true

    fun setModeForVeto(isPaper: Boolean) {
        _isPaperModeForVeto = isPaper
    }

    private fun getVetoCooldownMs(): Long =
        if (_isPaperModeForVeto) EDGE_VETO_COOLDOWN_PAPER_MS else EDGE_VETO_COOLDOWN_LIVE_MS

    fun recordEdgeVeto(
        mint: String, reason: String, quality: String, source: String = "LEGACY_EDGE_FILTER",
        fresh: Boolean = try { com.lifecyclebot.engine.truth.LaunchBirth8169.verifiedFresh8207(mint) } catch (_: Throwable) { false },
    ) {
        edgeVetoes[mint] = EdgeVeto(
            timestamp = System.currentTimeMillis(),
            reason = reason,
            quality = quality,
            source = source,
            fresh = fresh,
        )
        val thirtyMinutesAgo = System.currentTimeMillis() - (30 * 60 * 1000L)
        edgeVetoes.entries.removeIf { it.value.timestamp < thirtyMinutesAgo }
    }

    /** V5.0.7985 — Cortex7885's veto audit retires EDGE_VETO_ACTIVE when its refused candidates are proven winners. */
    private fun edgeVetoRetired7985(lane: String?): Boolean =
        try { com.lifecyclebot.engine.cortex.Cortex7885.vetoRefusesWinners8006("EDGE_VETO_ACTIVE", lane.orEmpty()) } catch (_: Throwable) { false }

    /** V5.0.7996 — a tail-proven lottery ticket is not held back by the legacy edge veto. */
    private fun tailTicket7996(mint: String): Boolean =
        try { com.lifecyclebot.engine.truth.TailHunter7996.ticketActive7996(mint) } catch (_: Throwable) { false } ||
            try { com.lifecyclebot.engine.RunnerPlay8018.ticketActive8018(mint) } catch (_: Throwable) { false }  // V5.0.8018

    /**
     * V5.0.8207 — ONE verdict for the legacy edge judgement at FDG time. Returns null when the candidate may proceed
     * (veto absent, retired, tail ticket, or a GENERIC_PRIOR reason outranked by a candidate-specific proven admission at
     * this candidate version), else the named refusal. Every path writes one GateCheck carrying the originating reason, age,
     * source, native owner, candidate version, freshness and the admission state, so a device log answers "why" alone.
     */
    internal fun legacyEdgeVetoVerdict8207(
        mint: String, veto: EdgeVeto, owner: String?, candidateVersion: Long,
        admission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
        checks: MutableList<GateCheck>, tags: MutableList<String>, nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val ageMs = nowMs - veto.timestamp
        val cls = EdgeOptimizer.legacyVetoClass8207(veto.reason)
        // V5.0.8326 — retired compatibility mode: at 8114 an active edge veto refused (no admission superseded it).
        val specificAdmit = admission?.let { it.specific && it.admitted && it.basis.isNotBlank() } == true
        val prov = "legacy='${veto.reason.take(60)}' quality=${veto.quality} ageMs=$ageMs source=${veto.source} fresh=${veto.fresh} " +
            "owner=${owner.orEmpty().ifBlank { "CORE" }} v=$candidateVersion class=$cls admission=${admission?.terminal?.name}:${admission?.reason}" +
            (admission?.chosenSetup?.let { " setup=$it" } ?: "")
        if (specificAdmit && cls == EdgeOptimizer.LegacyVetoClass8207.GENERIC_PRIOR) {
            checks.add(GateCheck("edge_veto_sticky", true, "SUPERSEDED_8207 by candidate-specific admission: $prov"))
            tags.add("edge_veto_superseded_8207")
            try { PipelineHealthCollector.labelInc("FDG_LEGACY_EDGE_VETO_SUPERSEDED_BY_SPECIFIC_ADMIT_8207") } catch (_: Throwable) {}
            return null
        }
        checks.add(GateCheck("edge_veto_sticky", false, "Veto active ${getVetoRemainingSeconds(mint)}s (single judgement): $prov"))
        tags.add("edge_veto_sticky")
        try {
            PipelineHealthCollector.labelInc("FDG_LEGACY_EDGE_VETO_REFUSED_${cls.name}_8207")
            if (specificAdmit) PipelineHealthCollector.labelInc("FDG_SPECIFIC_ADMIT_REFUSED_BY_CURRENT_NEGATIVE_8207")
        } catch (_: Throwable) {}
        return "EDGE_VETO_ACTIVE"
    }

    /** Pure (V5.0.8209): is the sealed size far enough from the size the admission cost was quoted at to need a re-quote? */
    internal fun admissionCostStale8209(costSizeSol: Double, sealedSizeSol: Double): Boolean {
        if (!(costSizeSol.isFinite() && costSizeSol > 0.0 && sealedSizeSol.isFinite() && sealedSizeSol > 0.0)) return false
        val r = sealedSizeSol / costSizeSol
        return r < 0.65 || r > 1.5
    }

    /** V5.0.8395 — the final-size economics terminal: one verdict, one named reason, consumed by every reader. */
    enum class FinalEconomics8395 { CLEAR, REJECT, DEFER }
    data class FinalEconomicsVerdict8395(val verdict: FinalEconomics8395, val reason: String?) {
        val clears: Boolean get() = verdict == FinalEconomics8395.CLEAR
    }
    internal const val REQUOTE_FAILED_8209 = "ADMISSION_COST_REQUOTE_FAILED_8209"
    internal const val REQUOTE_UNAVAILABLE_8395 = "ADMISSION_COST_REQUOTE_UNAVAILABLE_8395"
    private val CLEAR_8395 = FinalEconomicsVerdict8395(FinalEconomics8395.CLEAR, null)

    /** Pure: a REQUIRED re-quote that is missing / non-finite is a DEFER (no executable ticket), never a pass. */
    internal fun requote8395(expectedNetPct: Double, admittedCostPct: Double, sealedCostPct: Double,
                             margin: Double = com.lifecyclebot.engine.truth.NetEdge8030.EDGE_MULT): FinalEconomicsVerdict8395 {
        if (!(expectedNetPct.isFinite() && admittedCostPct.isFinite() && sealedCostPct.isFinite() && margin.isFinite()))
            return FinalEconomicsVerdict8395(FinalEconomics8395.DEFER, REQUOTE_UNAVAILABLE_8395)
        return if (com.lifecyclebot.engine.truth.NetEdge8030.entryClears8030(expectedNetPct + admittedCostPct, sealedCostPct, margin)) CLEAR_8395
            else FinalEconomicsVerdict8395(FinalEconomics8395.REJECT, REQUOTE_FAILED_8209)
    }

    /** Back-compat boolean read of [requote8395]: only CLEAR clears. */
    internal fun requoteClears8209(expectedNetPct: Double, admittedCostPct: Double, sealedCostPct: Double, margin: Double = com.lifecyclebot.engine.truth.NetEdge8030.EDGE_MULT): Boolean =
        requote8395(expectedNetPct, admittedCostPct, sealedCostPct, margin).clears

    /**
     * V5.0.8209 / 8395 — the one cost record is preserved through FDG and sizing: when the sealed executable size moved
     * materially from the quoted size, the economics are re-quoted at the sealed size. A failing quote is REJECT
     * (ADMISSION_COST_REQUOTE_FAILED_8209); an unavailable / thrown / non-finite required quote is DEFER — no ticket.
     */
    private fun sealedEconomics8395(
        ts: TokenState, lane: String, admission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
        sealedSizeSol: Double, checks: MutableList<GateCheck>,
    ): FinalEconomicsVerdict8395 {
        if (sealedSizeSol <= 0.0 || admission == null || !admission.admitted) return CLEAR_8395
        if (!admissionCostStale8209(admission.costSizeSol, sealedSizeSol)) return CLEAR_8395
        // V5.0.9619 (R184) — an early-desk coin's trip is recorded, never a veto by itself (S11): no cost-only re-quote refusal
        if (admission.reason == com.lifecyclebot.engine.truth.CandidateAdmission8136.EARLY_DESK_FIRST_9619) return CLEAR_8395
        val sealed = try { com.lifecyclebot.engine.truth.NetEdge8030.entryCost8209(ts, lane, sealedSizeSol) } catch (_: Throwable) { null }
        val v = if (sealed == null) FinalEconomicsVerdict8395(FinalEconomics8395.DEFER, REQUOTE_UNAVAILABLE_8395)
            else requote8395(admission.expectedNetPct, admission.costPct, sealed.costPct,
                try { com.lifecyclebot.engine.truth.NetEdge8030.margin8391(lane, sealedSizeSol, sealed.costPct) } catch (_: Throwable) { Double.NaN })
        com.lifecyclebot.engine.truth.EpisodeTrace8395.latestSafe8395(ts.mint, lane, com.lifecyclebot.engine.truth.EpisodeTrace8395.Stage.ECONOMICS,
            v.verdict.name, v.reason.orEmpty(), sealed?.costPct ?: Double.NaN, com.lifecyclebot.engine.truth.EpisodeTrace8395.Basis.MODELLED)
        checks.add(GateCheck("admission_cost_requote_8209", v.clears,
            "${v.verdict} quoted ${"%.2f".format(admission.costPct)}% @${"%.4f".format(admission.costSizeSol)}SOL -> sealed ${sealed?.costPct?.let { "%.2f".format(it) } ?: "UNAVAILABLE"}% @${"%.4f".format(sealedSizeSol)}SOL net=${"%.2f".format(admission.expectedNetPct)}% ${sealed?.breakdown?.take(120).orEmpty()}"))
        try { PipelineHealthCollector.labelInc(when (v.verdict) {
            FinalEconomics8395.CLEAR -> "FDG_ADMISSION_COST_REQUOTED_OK_8209"
            FinalEconomics8395.REJECT -> "FDG_ADMISSION_COST_REQUOTE_FAILED_8209"
            FinalEconomics8395.DEFER -> "FDG_ADMISSION_COST_REQUOTE_DEFERRED_8395"
        }) } catch (_: Throwable) {}
        return v
    }

    /**
     * V5.0.8418 (owner: "fdg was never meant to be retouched, only tweaked so the lanes had clean admission") — evaluate()'s
     * return block is the pre-8395 text again and calls this boolean helper, as at 8209. The stricter 8395 three-way verdict is
     * kept here, outside evaluate(): REJECT and DEFER (an unavailable / non-finite required re-quote) both refuse this pass, and
     * the verdict is handed to the admission chain (FdgGate8365.noteFinalEconomics8418) so the decision is named and sized 0 in
     * [rememberFdgVerdict] — DEFER as ADMISSION_COST_REQUOTE_UNAVAILABLE_8395 (a data wait, FdgReceipt8397), REJECT as
     * ADMISSION_COST_REQUOTE_FAILED_8209.
     */
    private fun sealedCostHolds8209(
        ts: TokenState, lane: String, admission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
        sealedSizeSol: Double, checks: MutableList<GateCheck>,
    ): Boolean {
        val v = sealedEconomics8395(ts, lane, admission, sealedSizeSol, checks)
        com.lifecyclebot.engine.truth.FdgGate8365.noteFinalEconomics8418(ts.mint, lane, v.clears, v.reason)
        return v.clears
    }

    /** One assembled terminal: the final economics reason outranks every earlier advisory reason once size is sealed. */
    internal fun finalReason8395(econ: FinalEconomicsVerdict8395, earlier: String?, fallback: String?): String? =
        if (!econ.clears) econ.reason else earlier ?: fallback

    fun hasActiveEdgeVeto(mint: String): EdgeVeto? {
        val veto = edgeVetoes[mint] ?: return null
        val elapsed = System.currentTimeMillis() - veto.timestamp
        return if (elapsed < getVetoCooldownMs()) veto else null
    }

    fun getVetoRemainingSeconds(mint: String): Int {
        val veto = edgeVetoes[mint] ?: return 0
        val elapsed = System.currentTimeMillis() - veto.timestamp
        val remaining = getVetoCooldownMs() - elapsed
        return if (remaining > 0) (remaining / 1000).toInt() else 0
    }

    fun clearEdgeVeto(mint: String) {
        edgeVetoes.remove(mint)
    }

    // V5.9.54: called on mode switch so live-session vetoes don't block paper trades
    fun clearAllEdgeVetoes() {
        edgeVetoes.clear()
    }

    /** V5.9.182: Reset stale in-memory block counts after DB wipe / fresh session. */
    fun resetLearningState() {
        consecutiveBlockCount = 0
        adaptiveRelaxationActive = false
        relaxationTradesUsed = 0
        edgeVetoes.clear()
        distributionCooldowns.clear()
        ErrorLogger.info("FDG", "🔄 Learning state reset (fresh session)")
    }

    /** V5.9.766 — EMERGENT priority 3: upstream SafetyReady gate per-mint
     *  dedupe map. One forensic emit per mint per 60 s window so the
     *  scanner cycling cannot flood dumps when a token has no safety
     *  report yet. Mirrors the executor-level dedupe added in V5.9.765. */
    private val fdgSafetyReadyDedup = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val FDG_SAFETY_READY_COOLDOWN_MS = 60_000L

    private fun shouldEmitSafetyReadyBlock(mint: String): Boolean {
        val now = System.currentTimeMillis()
        val prev = fdgSafetyReadyDedup[mint]
        if (prev != null && (now - prev) < FDG_SAFETY_READY_COOLDOWN_MS) return false
        fdgSafetyReadyDedup[mint] = now
        if (fdgSafetyReadyDedup.size > 256) {
            val cutoff = now - FDG_SAFETY_READY_COOLDOWN_MS
            val it = fdgSafetyReadyDedup.entries.iterator()
            while (it.hasNext()) if (it.next().value < cutoff) it.remove()
        }
        return true
    }


    /**
     * V5.0.7720 §EVALUATE_MUST_NOT_GROW.
     *
     * 5.0.7715 put two locals and a FinalDecision(...) construction for the
     * Field Manual inside evaluate(); the app then died the instant the
     * password was accepted, and 7717/7718 (locals still inside) did the
     * same. The repo had already met this failure three times: 7415
     * (emergency rollback after a post-login crash), 7417 ("7410 added
     * several locals/branches here and Android ART rejected evaluate() at
     * runtime with VerifyError") and 7629 (java.lang.VerifyError while ART
     * verified FinalDecisionGate.evaluate). Declarations inside evaluate:
     * 503 after 7417, 514 in the working 7716, 516 in the crashing 7715.
     *
     * So the manual's entire footprint in evaluate is one call with no
     * locals; everything, including the blocked FinalDecision, is built
     * here. ci/fdg_evaluate_budget_scan.py fails the build if evaluate ever
     * gains a declaration or a FinalDecision construction again.
     *
     * Null when the manual is inactive (StartupCrashGuard7717 / first minute
     * of uptime), when it says ENTER or SMALL_PROBE, or when it faults.
     */
    private fun fieldManualBlock7715(
        ts: TokenState,
        candidate: CandidateDecision,
        specialistLane: String?,
        laneName: String,
        paper: Boolean,
        proposedSizeSol: Double,
        mode: TradeMode,
    ): FinalDecision? = try {
        if (!com.lifecyclebot.engine.truth.FieldManual7715.active()) null else {
            val lane = specialistLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: laneName
            val v = com.lifecyclebot.engine.truth.FieldManual7715.decide(ts, candidate, lane, paper, proposedSizeSol)
            if (!v.blocks) null else FinalDecision(
                shouldTrade = false,
                mode = mode,
                approvalClass = ApprovalClass.BLOCKED,
                quality = candidate.setupQuality,
                confidence = candidate.aiConfidence,
                edge = EdgeVerdict.SKIP,
                blockReason = v.blockReason,
                blockLevel = BlockLevel.HARD,
                sizeSol = 0.0,
                tags = listOf(
                    "field_manual_7715",
                    "manual_decision:${v.decision.name}",
                    "manual_setup:${v.card.mandate.setup.code}",
                    "manual_regime:${v.card.regime.name}",
                    "lane:$lane",
                ),
                mint = ts.mint,
                symbol = ts.symbol,
                approvalReason = "FIELD_MANUAL_${v.decision.name}_7715: ${v.reasons.joinToString(" | ")}",
                gateChecks = listOf(GateCheck("field_manual_7715", false, "${v.decision.name} lane=$lane ${v.reasons.firstOrNull().orEmpty()}")),
            )
        }
    } catch (_: Throwable) { null }

    /**
     * V5.0.7845 — ONE OWNER, ONE VERDICT.
     *
     * When a caller explicitly supplies a specialistLane, the lane has already
     * produced the strategy thesis. Field Manual, TradePlan and Council become
     * advisory/readback layers only; they may not independently downgrade the
     * selected BUY. For non-specialist/trunk calls they retain their prior
     * blocking semantics.
     */
    private fun specialistAdvisoryBlock7845(
        ts: TokenState,
        candidate: CandidateDecision,
        specialistLane: String?,
        laneName: String,
        laneScore: Double,
        paper: Boolean,
        proposedSizeSol: Double,
        mode: TradeMode,
        candidateVersion: Long,
        admissionLane: String,
        candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
    ): FinalDecision? {
        // V5.0.7877 — hard on every live path, specialist-owned included: the
        // plan/council below are advisory for a specialist owner (7845), which
        // let unpredicted buys through. A buy with no measured edge stays paper.
        liveEdgeBlock7877(ts, candidate, admissionLane, paper, mode, candidateVersion, candidateAdmission)?.let { return it }
        if (specialistLane.isNullOrBlank()) {
            // V5.0.8244 made the Field Manual, the trade plan and the council one "council" on the trunk path (refuse only
            // when all three dissent). V5.0.8279 §SELECT_LIKE_8114 — each brain's refusal binds again, as it did on the
            // 8085–8114 builds that selected the runners; the dissent counters stay so the report shows which brain refused.
            val manual = fieldManualBlock7715(ts, candidate, specialistLane, laneName, paper, proposedSizeSol, mode)
            val plan = tradePlanBlock7739(ts, candidate, specialistLane, admissionLane, paper, mode, candidateVersion, candidateAdmission)
            val council = councilBlock7740(ts, candidate, specialistLane, laneName, laneScore, paper, mode)
            val dissent = listOfNotNull(manual, plan, council)
            if (dissent.isEmpty()) return null
            try {
                if (dissent.size == 3) PipelineHealthCollector.labelInc("FDG_COUNCIL_UNANIMOUS_REFUSAL_8244")
                PipelineHealthCollector.labelInc("FDG_COUNCIL_DISSENT_REFUSES_8279")
                if (manual != null) PipelineHealthCollector.labelInc("FDG_COUNCIL_DISSENT_FIELD_MANUAL_8244")
                if (plan != null) PipelineHealthCollector.labelInc("FDG_COUNCIL_DISSENT_TRADE_PLAN_8244")
                if (council != null) PipelineHealthCollector.labelInc("FDG_COUNCIL_DISSENT_COUNCIL_8244")
            } catch (_: Throwable) {}
            return dissent.first()
        }
        try {
            val manual = fieldManualBlock7715(ts, candidate, specialistLane, laneName, paper, proposedSizeSol, mode)
            if (manual != null) PipelineHealthCollector.labelInc("FDG_ADVISORY_FIELD_MANUAL_7845")
        } catch (_: Throwable) {}
        // V5.0.8418 §CHART_TIMING_BINDS_FOR_SPECIALISTS — the trade plan (chart timing: pullback-reclaim / base breakout /
        // sweep-reclaim, never an unretraced impulse) binds a LIVE specialist-owned buy as it binds the trunk path (8279).
        // 8392 deleted the 8114 mode that timed specialist entries; since then they bought spikes (owner: "wrong stage").
        val plan8418 = try {
            tradePlanBlock7739(ts, candidate, specialistLane, admissionLane, paper, mode, candidateVersion, candidateAdmission)
        } catch (_: Throwable) { null }
        if (plan8418 != null) {
            if (!paper) { try { PipelineHealthCollector.labelInc("FDG_TRADE_PLAN_BINDS_SPECIALIST_8418") } catch (_: Throwable) {}; return plan8418 }
            try { PipelineHealthCollector.labelInc("FDG_ADVISORY_TRADE_PLAN_7845") } catch (_: Throwable) {}
        }
        try {
            val council = councilBlock7740(ts, candidate, specialistLane, laneName, laneScore, paper, mode)
            if (council != null) PipelineHealthCollector.labelInc("FDG_ADVISORY_COUNCIL_7845")
        } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("FDG_SPECIALIST_OWNER_VERDICT_PRESERVED_7845") } catch (_: Throwable) {}
        return null
    }

    /**
     * V5.0.7731 — CellProofLadder7731: a LIVE entry whose cell (source | lane |
     * market-cap band | age band) has a hundred forward labels with negative
     * net expectancy is refused here. Paper is never refused. Same shape as
     * fieldManualBlock7715: the whole verdict is built outside evaluate(),
     * which sits at the ART verifier's register limit (7720).
     */
    private fun cellProofBlock7731(
        ts: TokenState,
        candidate: CandidateDecision,
        specialistLane: String?,
        laneName: String,
        paper: Boolean,
        mode: TradeMode,
        candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136? = null,
    ): FinalDecision? = try {
        val lane = specialistLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: laneName
        val cellNow9325 = System.currentTimeMillis()
        val raw = com.lifecyclebot.engine.truth.CellProofLadder7731.liveBlockReason(
            ts, lane, paper, cellNow9325, setup9325 = candidateAdmission?.chosenSetup,
        )
        // V5.0.8244 — the cell (source|lane|mcap|age) is a lane-wide prior the candidate admission has already weighed
        // against this coin's SUPPORTED strategy (8240: a supported setup carries a losing cell). A candidate-specific
        // ADMIT is not re-vetoed by the same prior read a second time here.
        val canonicalAdmission8392 = candidateAdmission  // V5.0.8326 — 8114: no admission
        val certified9325 = com.lifecyclebot.engine.truth.PerCoinTruth9256.certified9325(raw, ts.mint, lane,
            cellNow9325, candidateAdmission?.chosenSetup, if (paper) "PAPER" else "LIVE")
        val admitted8244 = !certified9325 && canonicalAdmission8392 != null && canonicalAdmission8392.specific &&
            canonicalAdmission8392.terminal == com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136.ADMIT &&
            (com.lifecyclebot.engine.truth.LaunchEdge9275.passesAtGate9277(raw, canonicalAdmission8392) ||
                com.lifecyclebot.engine.truth.RegressionRestore8298.restoredDoorStandsDown8298(raw, lane))
        val reason = if (raw != null && admitted8244) {
            try { PipelineHealthCollector.labelInc("CELL_PROOF_STOOD_DOWN_FOR_ADMITTED_STRATEGY_8244_$lane") } catch (_: Throwable) {}
            null
        } else raw
        if (reason != null) SpecialistOwnership7951.notePreIntent7951(lane, "FDG_$reason") // V5.0.7951
        if (reason == null) null else FinalDecision(
            shouldTrade = false,
            mode = mode,
            approvalClass = ApprovalClass.BLOCKED,
            quality = candidate.setupQuality,
            confidence = candidate.aiConfidence,
            edge = EdgeVerdict.SKIP,
            blockReason = reason,
            blockLevel = BlockLevel.EDGE,
            sizeSol = 0.0,
            tags = listOf("cell_proof_7731", "lane:$lane"),
            mint = ts.mint,
            symbol = ts.symbol,
            approvalReason = "CELL_PROOF_NEGATIVE_7731: the candidate's cell has a hundred forward labels with negative net expectancy",
            gateChecks = listOf(GateCheck("cell_proof_7731", false, "lane=$lane measured cell expectancy negative")),
        )
    } catch (_: Throwable) { null }

    /**
     * V5.0.7737 — FreshLaunchSelector7737: a LIVE entry on a fresh launch
     * (canonical birth under thirty minutes) is refused when its setup carries
     * a structural crash shape its own cell has not overturned, or when its
     * setup cell measurably hits -30% before +50%. Paper is never refused.
     */
    private fun freshLaunchBlock7737(
        ts: TokenState,
        candidate: CandidateDecision,
        specialistLane: String?,
        laneName: String,
        paper: Boolean,
        mode: TradeMode,
        candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136? = null,
    ): FinalDecision? = try {
        val lane = specialistLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: laneName
        val raw = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.liveBlockReason(ts, lane, paper)
        // V5.0.8243 — the fresh-launch setup cell (shape|flow|concentration|multiple over every launch of that shape) is a
        // learned prior, not a structural hazard (8221). A candidate-specific ADMIT already weighed this coin's SUPPORTED
        // strategy against the same forward labels; the learned stops-first prior does not re-veto it (8241: ZFROG
        // +129,601% bound to FRESH_LAUNCH_SETUP_STOPS_FIRST_7737 after ADMIT:SPECIFIC_EDGE_PROVEN). Structural refusals stand.
        val canonicalAdmission8392 = candidateAdmission  // V5.0.8326 — 8114: no admission
        val admitted8243 = canonicalAdmission8392 != null && canonicalAdmission8392.specific &&
            canonicalAdmission8392.terminal == com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136.ADMIT &&
            (raw != "FRESH_LAUNCH_SETUP_STOPS_FIRST_7737" || com.lifecyclebot.engine.truth.RegressionRestore8298.restoredDoorStandsDown8298(raw, lane))  // V5.0.8298
        val reason = if (raw == "FRESH_LAUNCH_SETUP_STOPS_FIRST_7737" && admitted8243) {
            try { PipelineHealthCollector.labelInc("FRESH_LAUNCH_LEARNED_STOOD_DOWN_FOR_ADMITTED_STRATEGY_8243_$lane") } catch (_: Throwable) {}
            null
        } else raw
        if (reason != null) SpecialistOwnership7951.notePreIntent7951(lane, "FDG_$reason") // V5.0.7951
        if (reason == null) null else FinalDecision(
            shouldTrade = false,
            mode = mode,
            approvalClass = ApprovalClass.BLOCKED,
            quality = candidate.setupQuality,
            confidence = candidate.aiConfidence,
            edge = EdgeVerdict.SKIP,
            blockReason = reason,
            blockLevel = BlockLevel.EDGE,
            sizeSol = 0.0,
            tags = listOf("fresh_launch_7737", "lane:$lane"),
            mint = ts.mint,
            symbol = ts.symbol,
            approvalReason = "FRESH_LAUNCH_SETUP_REFUSED_7737: $reason",
            gateChecks = listOf(GateCheck("fresh_launch_7737", false, "lane=$lane $reason")),
        )
    } catch (_: Throwable) { null }

    /**
     * V5.0.7739 — TradePlan7739: a LIVE entry must carry a plan read from the
     * token's own one-minute tape (pullback-reclaim, base breakout or sweep-
     * reclaim), with a structural invalidation and 2R to target. Without one
     * the verdict is WAIT; the next cycle re-reads the tape. Paper is never
     * refused. Field Manual §4/§9: no trigger and invalidation, no trade.
     */
    /**
     * V5.0.7915 — Cortex v13 paper choice. PAPER only: a candidate blocked on a
     * soft reason, or declined by its lane on a soft reason, is admitted when
     * the Cortex reads it STRONG on a lane whose STRONG record is proven
     * (Cortex7885.paperChoice). Hard, mode and size blocks are never touched.
     */
    /** V5.0.7308 — carry the admission score to the executor's pre-lease floor (moved out of evaluate in 7932). */
    private fun recordLaneAdmission7932(ts: TokenState, lane: String, score: Double, exploration: Boolean, candidateVersion: Long) {
        try { com.lifecyclebot.engine.truth.LaneScoreAdmission7308.record(ts.mint, lane, score, exploration = exploration, candidateVersion = candidateVersion) } catch (_: Throwable) {}
    }

    /**
     * V5.0.8136 — CandidateAdmission8136 at the generic V3 floor. 5.0.8127: 729 CANONICAL_V3_SCORE_FLOOR_7243 refusals,
     * some on candidates whose own setup / cell record proved a net-of-cost edge (the V3 meme score is a prior), and a
     * candidate FDG cleared on such evidence was refused again by the executor's pre-lease floor on the same generic
     * number. True: supported specific edge — the floor is cleared and the admission score (the WAIT bar it is admitted
     * at) is carried to LaneScoreAdmission7308 so one admission decides. False: a candidate-specific refusal — no
     * lane-wide bypass (ladder, lane labels, retired population, playbook score) clears it. Null: the bypasses decide.
     */
    private fun floorFromAdmission8136(
        ts: TokenState, lane: String, waitFloor: Double, candidateVersion: Long,
        candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136? = null,
    ): Boolean? {
        val a = candidateAdmission ?: try { com.lifecyclebot.engine.truth.CandidateAdmission8136.assess8136(ts, lane, candidateVersion = candidateVersion) } catch (_: Throwable) { null } ?: return null
        val verdict = com.lifecyclebot.engine.truth.CandidateAdmission8136.floorVerdict8136(a)
        try {
            com.lifecyclebot.engine.truth.CandidateAdmission8136.note8136("FLOOR", a.terminal, a.reason)
            PipelineHealthCollector.labelInc("FDG_SCORE_FLOOR_ADMISSION_8136_${a.reason}")
            if (a.trace.any { it.startsWith("offPumpPocket9612") }) PipelineHealthCollector.labelInc("FDG_POCKET_SIGNAL_9613_${com.lifecyclebot.engine.truth.PocketSignal9613.OFF_PUMP_POCKET}")   // V5.0.9613
            if (verdict != null && ForensicEmitRateLimiter6356.shouldEmit("FDG_SCORE_FLOOR_ADMISSION_8136", "$lane|${ts.mint}")) {
                ForensicLogger.lifecycle("FDG_SCORE_FLOOR_ADMISSION_8136", "mint=${ts.mint.take(10)} sym=${ts.symbol} ${a.compact.take(400)}")
            }
        } catch (_: Throwable) {}
        if (verdict == true && !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() && waitFloor.isFinite()) {
            recordLaneAdmission7932(ts, lane, waitFloor.coerceIn(0.0, 100.0), false, candidateVersion)
        }
        return verdict
    }

    /**
     * V5.0.7932 — the generic V3 score floor is a prior; a launch in a cell the
     * fresh-launch ladder has PROVEN (measured, net of cost) is not refused by it.
     */
    /**
     * V5.0.7937 — scoring reflects the lane's playbook: a candidate whose lane
     * playbook scores it at or above the WAIT bar (a fired setup with a positive
     * expected record) is not refused by the generic V3 floor; neither is a
     * ladder-proven launch (7932). NO_TRIGGER and losing setups leave the floor in force.
     */
    private fun playbookClearsFloor7937(
        ts: TokenState, lane: String, waitFloor: Double, candidateVersion: Long,
        candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136? = null,
    ): Boolean {
        // V5.0.9074 — inside an admitted armed fire's graded window the score floor is advisory, as 9025 made it at the edge
        // gate (LaneAuthority8577.fireAnswersAtFinalGate9074; a danger stage still binds). Here, not in evaluate: that
        // method is pinned at its size (oversized_method_budget_7809).
        if (com.lifecyclebot.engine.truth.LaneAuthority8577.fireAnswersAtFinalGate9074("CANONICAL_V3_SCORE_FLOOR_7243", candidateAdmission)) return true
        // V5.0.8136 — the candidate's own admission record answers first: supported specific edge clears the generic
        // floor (and is carried past the executor's pre-lease floor); a specific refusal (hostile mint, structure, a
        // losing setup / cell / stage / tactic, adverse timing, bad economics) holds it with no lane-wide bypass below.
        // V5.0.8326 — retired compatibility mode: the 8114 floor had no admission answer (the bypasses below decide).
        val meme = !HandoffRoute8180.deskIdentity8180(ts.mint) && lane in com.lifecyclebot.engine.truth.EdgeModel8537.LANES
        if (meme && candidateAdmission == null) return false
        floorFromAdmission8136(ts, lane, waitFloor, candidateVersion, candidateAdmission)?.let { return it }
        // A refusal, missing read or weak WAIT cannot be overturned by other mints' records.
        if (meme) return fdgOwnSetupClears(candidateAdmission).also { if (!it) floorNo9455(ts, lane, candidateAdmission) }
        if (com.lifecyclebot.engine.truth.FreshLaunchSelector7737.ladderProven7932(ts)) {
            try { PipelineHealthCollector.labelInc("FDG_SCORE_FLOOR_OVERRULED_BY_LADDER_7932") } catch (_: Throwable) {}
            return true
        }
        // V5.0.7941 — learning that admits: a lane whose own forward labels prove its
        // candidate pool pays (5.0.7937 SHITCOIN n=2485 +4.4%, refused 1,343 times by this
        // floor) is not held back by the generic V3 floor; playbook, stage, shape, cohort
        // and Cortex refusals still filter it.
        val laneStat7941 = try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.laneStatFor7737(lane.uppercase()) } catch (_: Throwable) { null }
        if (com.lifecyclebot.engine.truth.LiveEdgeGate7877.laneProvenPositive7941(laneStat7941)) {
            try { PipelineHealthCollector.labelInc("FDG_SCORE_FLOOR_LANE_PROVEN_7941_$lane") } catch (_: Throwable) {}
            return true
        }
        // V5.0.8112 — 5.0.8111: MANIPULATED buy doors passed coins whose MCAP_TOO_LOW veto the audit retired (2,056),
        // then this generic floor refused them 1,002 times on a V3 score of ~2 (the same tiny caps the audit graded as
        // winners). A coin in a refused population proven to win in this lane is not held back by the generic floor;
        // the edge gate, Cortex, playbook, stage, shape, cohort and buy-door refusals still filter it.
        if (SpecialistBrainBridge7542.nativeRetiredFor8112(ts.mint, lane)) {
            try { PipelineHealthCollector.labelInc("FDG_SCORE_FLOOR_RETIRED_VETO_POPULATION_8112_$lane") } catch (_: Throwable) {}
            return true
        }
        // V5.0.8535 §C05 — the playbook answers on its native scale: a positive expected NET record (not a display score
        // above 50 that saturated at +5 %) and a display at least the WAIT bar. +5 % and +50 % no longer tie at 100.
        // V5.0.9462 §THE_SCORE_FLOOR_IS_A_LEARNED_DOOR — the 00:46 report (5.0.9460): CANONICAL_V3_SCORE_FLOOR_7243 is the largest
        // block reason (603) and the first binding gate on 31 of the day's 205 runners of 4x+. It is a tuned number judging
        // whether a coin will pay, kept binding in 9455 on a first-decision 15-minute backtest (the lens R104 rejects). For a
        // coin its own admission passed, the floor is now a record door (PerCoinTruth9256.FLUID_TIMING_9461): the coins it
        // refuses are filed and graded on their own paths under the target exit, and it refuses once that record proves they
        // lose. Safety, structure, cost and the admission's own specific refusals are untouched (they answered above).
        if (candidateAdmission?.terminal == com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136.ADMIT &&
            (try { com.lifecyclebot.engine.truth.PerCoinTruth9256.asideAt9256("CANONICAL_V3_SCORE_FLOOR_7243", ts.mint, lane) } catch (_: Throwable) { false })) {
            try { PipelineHealthCollector.labelInc("FDG_SCORE_FLOOR_STOOD_ASIDE_9462_$lane") } catch (_: Throwable) {}
            return true
        }
        val edge8535 = com.lifecyclebot.engine.cortex.LanePlaybook7907.playbookEdge8535(ts, lane) ?: return false.also { floorNo9455(ts, lane, candidateAdmission) }
        val clears = edge8535.expectedNetPct > 0.0 && edge8535.displayScore >= waitFloor
        if (clears) try { PipelineHealthCollector.labelInc("FDG_SCORE_FLOOR_PLAYBOOK_SCORE_7937_$lane") } catch (_: Throwable) {}
        else floorNo9455(ts, lane, candidateAdmission)
        return clears
    }

    /**
     * V5.0.9455 — the generic floor refused a coin the admission had passed: the floor's no is the coin's score verdict for this
     * lane (per-coin backtest: admitted V3 < 30 n6,675 -18.1 % vs >= 30 n913 -8.7 %), held so the admission answers it while the
     * score and depth are unchanged (VerdictLedger9455).
     */
    private fun floorNo9455(ts: TokenState, lane: String,
                            candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?) {
        if (candidateAdmission?.terminal != com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136.ADMIT) return
        try {
            com.lifecyclebot.engine.truth.VerdictLedger9455.laterNo9455(ts.mint, lane, com.lifecyclebot.engine.truth.VerdictLedger9455.Family9455.SCORE,
                "CANONICAL_V3_SCORE_FLOOR_7243", com.lifecyclebot.engine.truth.VerdictLedger9455.metricsOf9455(ts))
        } catch (_: Throwable) {}
    }

    private fun cortexPaperChoice7915(
        ts: TokenState,
        candidate: CandidateDecision,
        specialistLane: String?,
        laneName: String,
        blockReason: String?,
        blockLevel: BlockLevel?,
        mismatchIgnored: Boolean,
        tags: MutableList<String>,
        checks: MutableList<GateCheck>,
    ): Boolean = try {
        val declined = !(candidate.shouldTrade || mismatchIgnored)
        val blocked = blockReason != null && blockReason != "PROBE_ONLY"
        val hardLevel = blockLevel == BlockLevel.HARD || blockLevel == BlockLevel.MODE || blockLevel == BlockLevel.SIZE
        if (!blocked && !declined) false
        else if (blocked && !com.lifecyclebot.engine.cortex.Cortex7885.softBlock(blockReason, hardLevel)) false
        else if (declined && !com.lifecyclebot.engine.cortex.Cortex7885.softBlock(candidate.blockReason.takeIf { it.isNotBlank() }, false)) false
        else {
            val lane = specialistLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: laneName
            if (!com.lifecyclebot.engine.cortex.Cortex7885.paperChoice(ts, lane)) false else {
                tags.add("cortex_choice_7915")
                checks.add(GateCheck("cortex_choice_7915", true, "lane=$lane overrode ${(blockReason ?: candidate.blockReason).take(60)}"))
                true
            }
        }
    } catch (_: Throwable) { false }

    /** V5.0.7877 — LiveEdgeGate7877 as a FinalDecision; built outside evaluate() (verifier budget 7720). */
    private fun liveEdgeBlock7877(
        ts: TokenState,
        candidate: CandidateDecision,
        lane: String,
        paper: Boolean,
        mode: TradeMode,
        candidateVersion: Long,
        candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
    ): FinalDecision? = try {
        val reason = com.lifecyclebot.engine.truth.LiveEdgeGate7877.liveRefusal(
            ts, lane, paper, candidateVersion = candidateVersion, candidateAdmission = candidateAdmission,
        )
        if (reason != null) SpecialistOwnership7951.notePreIntent7951(lane, "FDG_$reason") // V5.0.7951
        if (reason == null) null else FinalDecision(
            shouldTrade = false,
            mode = mode,
            approvalClass = ApprovalClass.BLOCKED,
            quality = candidate.setupQuality,
            confidence = candidate.aiConfidence,
            edge = EdgeVerdict.SKIP,
            blockReason = reason,
            blockLevel = BlockLevel.EDGE,
            sizeSol = 0.0,
            tags = listOf("live_edge_7877", "lane:$lane"),
            mint = ts.mint,
            symbol = ts.symbol,
            approvalReason = "LIVE_EDGE_7877: no measured net-of-cost edge for this live entry",
            gateChecks = listOf(GateCheck("live_edge_7877", false, "lane=$lane $reason")),
        )
    } catch (_: Throwable) { null }

    private fun tradePlanBlock7739(
        ts: TokenState,
        candidate: CandidateDecision,
        specialistLane: String?,
        admissionLane: String,
        paper: Boolean,
        mode: TradeMode,
        candidateVersion: Long,
        candidateAdmission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
    ): FinalDecision? = try {
        val lane = specialistLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: admissionLane
        // V5.0.9074 — an admitted armed fire's window answers the plan wait here too (9025 made it advisory at the edge gate);
        // the danger stages still bind (LaneAuthority8577.fireAnswersAtFinalGate9074)
        val reason = com.lifecyclebot.engine.truth.TradePlan7739.liveBlockReason(
            ts, lane, paper, candidateVersion = candidateVersion, candidateAdmission = candidateAdmission,
        )?.takeUnless { com.lifecyclebot.engine.truth.LaneAuthority8577.fireAnswersAtFinalGate9074(it, candidateAdmission) }
        if (reason == null) null else FinalDecision(
            shouldTrade = false,
            mode = mode,
            approvalClass = ApprovalClass.BLOCKED,
            quality = candidate.setupQuality,
            confidence = candidate.aiConfidence,
            edge = EdgeVerdict.SKIP,
            blockReason = reason,
            blockLevel = BlockLevel.EDGE,
            sizeSol = 0.0,
            tags = listOf("trade_plan_7739", "lane:$lane"),
            mint = ts.mint,
            symbol = ts.symbol,
            approvalReason = "NO_PLAN_WAIT_7739: $reason",
            gateChecks = listOf(GateCheck("trade_plan_7739", false, "lane=$lane $reason")),
        )
    } catch (_: Throwable) { null }

    /**
     * V5.0.7740 — Council7740: the owner lane's own verdict, the mature score
     * band and an oracle that has shown judgement vote; a binding refusal
     * decides, nothing rewrites another member's verdict. Runs after the
     * cheat-sheet baseline (Field Manual + TradePlan7739). Paper never refused.
     */
    private fun councilBlock7740(
        ts: TokenState,
        candidate: CandidateDecision,
        specialistLane: String?,
        laneName: String,
        laneScore: Double,
        paper: Boolean,
        mode: TradeMode,
    ): FinalDecision? = try {
        val lane = specialistLane?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: laneName
        val reason = com.lifecyclebot.engine.truth.Council7740.liveBlockReason(ts, lane, laneScore.toInt(), paper)
        if (reason == null) null else FinalDecision(
            shouldTrade = false,
            mode = mode,
            approvalClass = ApprovalClass.BLOCKED,
            quality = candidate.setupQuality,
            confidence = candidate.aiConfidence,
            edge = EdgeVerdict.SKIP,
            blockReason = reason,
            blockLevel = BlockLevel.EDGE,
            sizeSol = 0.0,
            tags = listOf("council_7740", "lane:$lane"),
            mint = ts.mint,
            symbol = ts.symbol,
            approvalReason = "COUNCIL_REFUSED_7740: $reason",
            gateChecks = listOf(GateCheck("council_7740", false, "lane=$lane $reason")),
        )
    } catch (_: Throwable) { null }

    /**
     * V5.0.7743 — tags whose sizing path meant "probe this": live refuses them
     * instead of trading them. whale_follow_live_growth_probe is a mode label
     * attached to every whale-follow entry, not a probe size, so it is not here.
     */
    private fun isLiveProbeTag7743(t: String): Boolean {
        val u = t.lowercase()
        return u == "train_first_micro_probe" || u == "bcg_train_first_micro_probe" ||
            u.contains("proven_dead") || u.startsWith("starve:") ||
            u == "copy_trade_live_micro_probe" || u == "rc_timeout_live_probe"
    }

    /** V5.0.8080 — the coin's own setup is proven paying in [laneName]: the lane's mixed record does not cut it. */
    private fun exactSetupProven8080(ts: TokenState, laneName: String): Boolean =
        try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenSetup8056(ts, laneName) != null } catch (_: Throwable) { false }

    private fun laneMixExemptProven8080(ts: TokenState, laneName: String, pausedLane: String, checks: MutableList<GateCheck>): Boolean {
        if (!exactSetupProven8080(ts, laneName)) return false
        checks.add(GateCheck("lane_pressure_exact_setup_proven_8080", true, "$pausedLane mixed record damped; this coin's setup is proven"))
        try { PipelineHealthCollector.labelInc("LANE_PRESSURE_EXEMPT_PROVEN_SETUP_8080_$pausedLane") } catch (_: Throwable) {}
        return true
    }

    private fun toxicExemptProven8080(ts: TokenState, laneName: String): Boolean {
        if (!exactSetupProven8080(ts, laneName)) return false
        try { PipelineHealthCollector.labelInc("TOXIC_BUCKET_EXEMPT_PROVEN_SETUP_8080") } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8203/8204 — ONE executable signal. Returns (hard block reason or null, generic WAIT superseded by a candidate-
     * SPECIFIC ADMIT). A specific ADMIT with a basis for an elected specialist owner (CandidateAdmission8136: hard safety and
     * the candidate's own negative evidence already took precedence) supersedes the generic V3 WAIT it is compared against:
     * 5.0.8202 cleared 36 specific floor admissions and then hard-blocked every one of them on "Signal is WAIT, not BUY"
     * (FDG 0 / 3,404). A generic-prior ADMIT, a missing-data deferral or no elected owner changes nothing; HARD_NO_BUY
     * returned terminally before this point.
     */
    /** An elected specialist's measured-positive, economic-cleared generic admission may supersede a generic WAIT only.
     * Explicit SELL, HARD_NO_BUY, legacy edge veto, a failed safety, missing data or a negative record remain binding.
     */
    internal fun nativeGenericWait8210(
        candidate: CandidateDecision, specialistLane: String?,
        admission: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
    ): Boolean {
        if (specialistLane.isNullOrBlank() || candidate.edgeVeto ||
            candidate.signal.equals("SELL", true) || candidate.signal.equals("HARD_NO_BUY", true)) return false
        if (!candidate.finalSignal.ifBlank { candidate.signal }.equals("WAIT", true)) return false
        if (candidate.blockReason.isNotBlank() &&
            !(candidate.blockReason.startsWith("Signal is WAIT") && candidate.blockReason.endsWith(", not BUY"))) return false
        if (admission?.reason == com.lifecyclebot.engine.truth.CandidateAdmission8136.SIGNED_NATIVE_9885)
            return admission.specific && fdgOwnSetupClears(admission)
        return admission?.admitted == true && admission.reason == "GENERIC_PRIOR_CLEARS_8136" &&
            !admission.chosenSetup.isNullOrBlank() && admission.expectedNetPct.isFinite() && admission.expectedNetPct > 0.0
    }

    internal fun baseSignalVerdict8203(
        candidate: CandidateDecision,
        laneNameForBaseSignal: String?,
        specialistLane: String?,
        candidateAdmission8136: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
        candidateVersion7623: Long,
        blockReason: String?,
        checks: MutableList<GateCheck>,
        tags: MutableList<String>,
    ): Pair<String?, Boolean> {
        if (blockReason != null) return null to false
        // V5.0.8326 — retired compatibility mode: the 8114 base-signal rule read no admission.
        val canonicalAdmission8392 = candidateAdmission8136
        OwnAdmissionFirst9727.opposingSignal(candidate)?.let { reason ->
            checks.add(GateCheck("candidate_base_signal", false, reason))
            return reason to false
        }
        if (candidate.blockReason.isEmpty()) {
            val nativeWait8210 = nativeGenericWait8210(candidate, specialistLane, canonicalAdmission8392)
            checks.add(GateCheck("candidate_block", true, if (nativeWait8210) "qualified native WAIT superseded by positive admission 8210" else null))
            if (nativeWait8210) {
                tags.add("native_wait_admitted_8210")
                try { PipelineHealthCollector.labelInc("FDG_NATIVE_GENERIC_WAIT_ADMITTED_8210") } catch (_: Throwable) {}
            }
            return null to nativeWait8210
        }
        // V5.0.8207 — LifecycleStrategy's "Edge veto: <reason>" block is the legacy edge filter's judgement surfaced on the
        // candidate; it is the same judgement as the sticky record and obeys the same class rule (GENERIC_PRIOR yields to a
        // candidate-specific proven admission, CURRENT_NEGATIVE refuses).
        val legacyEdgeBlock8207 = candidate.blockReason.startsWith("Edge veto") && laneNameForBaseSignal != null &&
            EdgeOptimizer.legacyVetoClass8207(candidate.blockReason.substringAfter(":", "").trim()) == EdgeOptimizer.LegacyVetoClass8207.GENERIC_PRIOR
        val staleBaseSignalBlock = ((candidate.blockReason == "Signal is WAIT, not BUY" &&
            candidate.finalSignal.ifBlank { candidate.signal }.equals("WAIT", true) && !candidate.edgeVeto) || legacyEdgeBlock8207) &&
            laneNameForBaseSignal != null &&
            laneNameForBaseSignal != "STANDARD"
        val specificAdmitSupersedes8203 = staleBaseSignalBlock && specialistLane?.isNotBlank() == true &&
            (canonicalAdmission8392?.reason != com.lifecyclebot.engine.truth.CandidateAdmission8136.SIGNED_NATIVE_9885 ||
                fdgOwnSetupClears(canonicalAdmission8392)) &&
            canonicalAdmission8392?.let { it.specific && it.admitted && it.basis.isNotBlank() } == true
        if (specificAdmitSupersedes8203 && laneNameForBaseSignal != null) {
            checks.add(GateCheck("candidate_base_signal", true,
                "specific_admit_supersedes_generic_wait_8203 lane=$laneNameForBaseSignal setup=${canonicalAdmission8392?.chosenSetup} basis=${canonicalAdmission8392?.basis?.take(40)} v=$candidateVersion7623"))
            tags.add("base_signal_superseded_8203:$laneNameForBaseSignal")
            try { PipelineHealthCollector.labelInc("FDG_BASE_SIGNAL_SUPERSEDED_BY_SPECIFIC_ADMIT_8203_$laneNameForBaseSignal") } catch (_: Throwable) {}
            return null to true
        }
        if (staleBaseSignalBlock && nativeGenericWait8210(candidate, specialistLane, canonicalAdmission8392)) {
            checks.add(GateCheck("candidate_base_signal", true, "qualified native WAIT superseded by economics-cleared admission 8210 v=$candidateVersion7623"))
            tags.add("native_wait_admitted_8210")
            try { PipelineHealthCollector.labelInc("FDG_NATIVE_GENERIC_WAIT_ADMITTED_8210") } catch (_: Throwable) {}
            return null to true
        }
        if (staleBaseSignalBlock && laneNameForBaseSignal != null) {
            // V5.9.1124 — 3090 showed FDG_BASE_SIGNAL_BLOCK_IGNORED=43k. A WAIT/SELL base signal is not executable.
            checks.add(GateCheck("candidate_base_signal", false, "hard_block_for_lane=$laneNameForBaseSignal: ${candidate.blockReason}"))
            tags.add("base_signal_hard_block:$laneNameForBaseSignal")
            try { if (canonicalAdmission8392?.admitted == true) PipelineHealthCollector.labelInc("FDG_BASE_SIGNAL_BLOCK_AFTER_${if (canonicalAdmission8392.specific) "SPECIFIC_NO_BASIS" else "GENERIC"}_ADMIT_8203_$laneNameForBaseSignal") } catch (_: Throwable) {}
            return candidate.blockReason to false
        }
        checks.add(GateCheck("candidate_block", false, candidate.blockReason))
        return candidate.blockReason to false
    }

    /** V5.0.8203/8204 — no silent terminal: a base signal that is merely not executable is a named, staged refusal. */
    private fun unnamedBaseSignalTerminal8203(
        candidate: CandidateDecision,
        candidateAdmission8136: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
        laneName: String,
        checks: MutableList<GateCheck>,
    ): String {
        val sig = candidate.finalSignal.ifBlank { candidate.signal }
        checks.add(GateCheck("base_signal_executable_8203", false, "signal=$sig shouldTrade=${candidate.shouldTrade} admission=${candidateAdmission8136?.terminal?.name}:${candidateAdmission8136?.specific}"))
        try { PipelineHealthCollector.labelInc("FDG_BASE_SIGNAL_NOT_EXECUTABLE_8203_${laneName.ifBlank { "CORE" }.uppercase()}") } catch (_: Throwable) {}
        return "BASE_SIGNAL_NOT_EXECUTABLE_8203:${sig.ifBlank { "NONE" }.uppercase().take(24)}"
    }

    /** Preserve the existing blend outside meme trading. */
    private fun consensusForOtherBooks(rawCandidateGateScore6025: Double, laneConsensusScore6025: Double,
                                       policyAuthority6025: UnifiedPolicyHead.AuthorityTier, metaCogMult6025: Double): Double {
        // Only this assessment's inputs participate in the directional score.
        val laneScoreDelta6025 = laneConsensusScore6025 - rawCandidateGateScore6025
        // V5.0.7403 — consensus must be two-way. The old max(raw, consensus)
        // made learning structurally bullish: it could rescue a weak raw score but
        // could never penalise an overconfident raw candidate. Blend with bounded
        // influence so mature evidence can move the score BOTH directions without
        // allowing one model to zero or moonshot the candidate.
        fun boundedBlend7403(weight: Double, maxDelta: Double): Double {
            val blended = rawCandidateGateScore6025 * (1.0 - weight) + laneConsensusScore6025 * weight
            return blended.coerceIn(
                (rawCandidateGateScore6025 - maxDelta).coerceAtLeast(0.0),
                (rawCandidateGateScore6025 + maxDelta).coerceAtMost(100.0),
            )
        }
        return when (policyAuthority6025) {
            UnifiedPolicyHead.AuthorityTier.AUTHORITATIVE -> boundedBlend7403(0.55, 20.0)
            UnifiedPolicyHead.AuthorityTier.LEARNED -> boundedBlend7403(0.35, 14.0)
            UnifiedPolicyHead.AuthorityTier.ADVISORY ->
                if (metaCogMult6025 >= 0.98) boundedBlend7403(0.20, 8.0)
                else rawCandidateGateScore6025
            UnifiedPolicyHead.AuthorityTier.BOOTSTRAP ->
                if ((metaCogMult6025 >= 0.98) && kotlin.math.abs(laneScoreDelta6025) >= 8.0)
                    boundedBlend7403(0.10, 5.0)
                else rawCandidateGateScore6025
        }.coerceIn(0.0, 100.0)
    }

    private fun applyLearnedSizing(
        initialSize: Double, ts: TokenState, candidate: CandidateDecision,
        canonicalPrimaryLane6658: String, laneScoreBanded: Int, effectiveGateScore6025: Double,
        candidateVersion7623: Long, mode: TradeMode,
        mlPrediction: com.lifecyclebot.ml.OnDeviceMLEngine.MLPrediction?,
        evResult: EVCalculator.EVResult?, symGreenLight: Double, adjustedConfidence: Double,
        tags: MutableList<String>, checks: MutableList<GateCheck>,
    ): Double {
        var finalSize = initialSize
        try {
            val mpRegime = try { RegimeDetector.currentRegime().name } catch (_: Throwable) { "NORMAL" }
            // V5.0.7534 — closed-loop learning identity is the canonical execution
            // owner, not the broader/legacy TradingModeTag spelling. Terminal
            // finality is credited by canonical position lane; entry-time
            // predictors must use the same key or their decisions cannot bind.
            val learningOwnerLane7534 = canonicalPrimaryLane6658
            // V5.9.1296 — bucket the learning context by the lane's REAL score,
            // not the shared base V3 score (~7 for memes) that collapsed every
            // context into S00. laneScore defaults to candidate.entryScore so
            // non-lane callers are identical.
            val mpScore = laneScoreBanded  // V5.9.1299 reuse hoisted banded lane score
            val conv = AutonomousMetaPolicy.conviction(learningOwnerLane7534, mpScore, mpRegime, mode.name)
            if (conv != 1.0) {
                val before = finalSize
                finalSize = (finalSize * conv).coerceAtLeast(0.01)
                tags.add("metapolicy:${"%.2f".format(conv)}")
                checks.add(GateCheck("autonomous_meta_policy", true, "conviction=${"%.2f".format(conv)} size ${before.format(3)}→${finalSize.format(3)} ctx=$learningOwnerLane7534/S$mpScore/$mpRegime"))
            }

            // V5.9.1289 — CATASTROPHIC-CONTEXT STARVE. conviction()'s
            // 0.55 floor deliberately never starves volume — right for
            // exploration, wrong for a MATURE proven-dead pocket (e.g.
            // SHITCOIN|S00|NORMAL learned at winP=0% / -28% avg). When a
            // context is statistically dead (n>=20, winP<12%, avg<-18%),
            // starve size to dust so a known grave can't drain the wallet.
            // NOT a veto — candidate still flows; pool & FDG fail-open intact.
            val starve = AutonomousMetaPolicy.starveFactor(learningOwnerLane7534, mpScore, mpRegime, mode.name)
            if (starve < 1.0) {
                val beforeS = finalSize
                finalSize = (finalSize * starve).coerceAtLeast(0.001)
                tags.add("starve:${"%.2f".format(starve)}")
                checks.add(GateCheck("catastrophic_starve", true, "proven-dead ctx ×${"%.2f".format(starve)} size ${beforeS.format(3)}→${finalSize.format(3)} ctx=$learningOwnerLane7534/S${effectiveGateScore6025.toInt()}/$mpRegime"))
            }

            // V5.9.1261 — FORWARD OUTCOME MODEL (counterfactual planning).
            // Predict the outcome distribution for this exact setup BEFORE
            // entry (pWin / E[pnl] / pRug / dispersion), learned online from
            // settled trades keyed by lane×band×quality×regime×edgePhase.
            // The nudge plans against the predicted distribution. Soft-shape,
            // stamped for closed-loop credit. Fail-open.
            val fwd = ForwardOutcomeModel.forecast(learningOwnerLane7534, mpScore, candidate.setupQuality, mpRegime,
                candidate.edgePhase, isPaper = mode == TradeMode.PAPER)
            checks.add(GateCheck("forecast_entry_credit_9553", true, null, null,
                ForecastEntryCredit9553.Stamp(ts.mint, learningOwnerLane7534, mode.name, candidateVersion7623,
                    System.currentTimeMillis(), mpScore, mpRegime, candidate.setupQuality, candidate.edgePhase,
                    fwd.pWin, fwd.expectedPnl)))
            try { com.lifecyclebot.engine.MomentumPredictorAI.stampEntryPrediction7441(ts.mint) } catch (_: Throwable) {}

            // V5.9.1358 — DUAL-BRAIN VETO → SIZE-SHAPE (operator mandate:
            // never refuse/disable a context, learn the right way to trade it
            // from trade one). When Meta-Policy AND Forward Model both condemn
            // a context with real evidence, we no longer STOP the trade — we
            // shrink it hard (the learned heads already do this, this is the
            // floor-deepener for the gravest pockets) so the bot keeps getting
            // real outcomes there and can find the sweet spot / heal. Never
            // zero: a small live position is how the brain learns the bucket.
            // -15% hard SL + 500-token pool + FDG fail-open all untouched.
            if (AutonomousMetaPolicy.shouldVeto(learningOwnerLane7534, mpScore, mpRegime, fwd.pWin, fwd.expectedPnl, fwd.samples, mode.name)) {
                val beforePd = finalSize
                finalSize = (finalSize * 0.15).coerceAtLeast(0.01)
                tags.add("proven_dead_size_shaped")
                checks.add(GateCheck("proven_dead_shape", true, "dual-brain weak ctx=$learningOwnerLane7534/S${effectiveGateScore6025.toInt()}/$mpRegime → small learn-size ${beforePd.format(3)}→${finalSize.format(3)} fwd[pWin=${(fwd.pWin*100).toInt()}% E=${"%+.1f".format(fwd.expectedPnl)}% n=${fwd.samples}]"))
            }
            if (fwd.convictionNudge != 1.0 && fwd.source != "bootstrap") {
                val before = finalSize
                finalSize = (finalSize * fwd.convictionNudge).coerceAtLeast(0.01)
                tags.add("fwdsim:${"%.2f".format(fwd.convictionNudge)}")
                checks.add(GateCheck("forward_outcome_model", true, "pWin=${(fwd.pWin*100).toInt()}% E[pnl]=${"%+.1f".format(fwd.expectedPnl)}% pRug=${(fwd.pRug*100).toInt()}% ±${fwd.dispersion.toInt()} n=${fwd.samples}(${fwd.source}) size ${before.format(3)}→${finalSize.format(3)}"))
            }

            // V5.9.1262 — UNIFIED POLICY HEAD (one learned decider).
            // A single online-logistic head over ALL committee signals
            // (ML conf, symbolic green-light, EV, meta conviction, fwd pWin,
            // candidate confidence). Learns from real outcomes how to weigh
            // its own sub-brains into one coherent win-probability → soft
            // size multiplier. Stamped for closed-loop training. Fail-open.
            val uphSignals = UnifiedPolicyHead.Signals(
                mlEntryConf  = try { (mlPrediction?.entryConfidence?.toDouble()) ?: 0.5 } catch (_: Throwable) { 0.5 },
                symGreenLight = symGreenLight,
                evRatio      = try { (((evResult?.expectedValue ?: 1.0) - 0.8) / 0.8).coerceIn(0.0, 1.0) } catch (_: Throwable) { 0.5 },
                metaConviction = ((conv - 0.55) / 0.9).coerceIn(0.0, 1.0),
                fwdPWin      = fwd.pWin,
                candConf     = (adjustedConfidence / 100.0).coerceIn(0.0, 1.0),
            )
            // Store the exact features the head is about to consume on the same
            // immutable forecast credit. Nothing can substitute another mint-generation's read.
            val policyVector9866 = PolicyVector9866.from(uphSignals.toArray())
            val forecastIndex9866 = checks.indexOfLast { it.name == "forecast_entry_credit_9553" }
            if (forecastIndex9866 >= 0 && policyVector9866 != null) {
                val row9866 = checks[forecastIndex9866]
                row9866.forecastCredit9553?.let { credit ->
                    checks[forecastIndex9866] = row9866.copy(forecastCredit9553 = credit.copy(policySignals9866 = policyVector9866))
                }
            }
            UnifiedPolicyHead.observeActualInputs9866(uphSignals)
            // V5.0.4094 — AGI MULTI-HEAD: per-lane authority. The lane-
            // specific head drives sizing once it earns LEARNED tier.
            // Brier-score-aware calibration demotes drifting heads.
            val authConv = UnifiedPolicyHead.authoritativeConviction(learningOwnerLane7534, uphSignals)
            if (authConv != null) {
                val before = finalSize
                // V5.0.7925 — the head already weighs the meta conviction and the forward
                // model's pWin (its inputs above), so their own multipliers are divided
                // back out: the evidence counts once, through the head that earned it.
                finalSize = (finalSize / (conv.coerceAtLeast(0.05) *
                    (if (fwd.convictionNudge != 1.0 && fwd.source != "bootstrap") fwd.convictionNudge.coerceAtLeast(0.05) else 1.0)) *
                    authConv).coerceAtLeast(0.01)
                tags.add("agi_auth:${learningOwnerLane7534}:${UnifiedPolicyHead.currentAuthority(learningOwnerLane7534).name}:${"%.2f".format(authConv)}")
                checks.add(GateCheck("agi_authority_head", true, "lane=$learningOwnerLane7534 tier=${UnifiedPolicyHead.currentAuthority(learningOwnerLane7534).name} pWin=${(UnifiedPolicyHead.predictWinProb(learningOwnerLane7534, uphSignals)*100).toInt()}% mult=${"%.2f".format(authConv)} brier=${"%.3f".format(UnifiedPolicyHead.brierScore(learningOwnerLane7534))} size ${before.format(3)}→${finalSize.format(3)} (rule-stack soft damps superseded)"))
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("AGI_AUTHORITATIVE_OVERRIDE")
                } catch (_: Throwable) {}
                // V5.0.4096 — emit override into sentience family so
                // cross-talk + personality see the AGI taking the wheel.
                try { com.lifecyclebot.engine.SentienceOrchestrator.noteRuntimeEvent(
                    "AGI_AUTHORITATIVE_OVERRIDE",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$learningOwnerLane7534 tier=${UnifiedPolicyHead.currentAuthority(learningOwnerLane7534).name} mult=${"%.2f".format(authConv)} brier=${"%.3f".format(UnifiedPolicyHead.brierScore(learningOwnerLane7534))}",
                    "INFO"
                ) } catch (_: Throwable) {}
            } else {
                val uph = UnifiedPolicyHead.conviction(learningOwnerLane7534, uphSignals)
                if (uph != 1.0) {
                    val before = finalSize
                    finalSize = (finalSize * uph).coerceAtLeast(0.01)
                    tags.add("policyhead:${learningOwnerLane7534}:${"%.2f".format(uph)}")
                    checks.add(GateCheck("unified_policy_head", true, "lane=$learningOwnerLane7534 pWin=${(UnifiedPolicyHead.predictWinProb(learningOwnerLane7534, uphSignals)*100).toInt()}% mult=${"%.2f".format(uph)} size ${before.format(3)}→${finalSize.format(3)}"))
                }
            }

            // V5.9.1263 — STRATEGY HYPOTHESIS ENGINE (self-directed A/B).
            // The bot proposes its OWN size-bias mutations per context, splits
            // trades control vs variant by mint, measures real PnL per arm, and
            // promotes winners / retires losers with a Welch t-stat. Bounded
            // soft nudge [0.85,1.20]; never touches the -15% hard floor. Stamped.
            // V5.0.7430 — bind the hypothesis to the exact playbook
            // FDG is authorising, not merely lane|band|regime. This is
            // read from the same candidate TokenState at decision time;
            // execution later binds this mint/version/lane stamp to the
            // canonical position, so terminal credit cannot drift.
            val exactStrategyIdentity7430 = try {
                val cls7430 = ModeRouter.classify(ts)
                val style7430 = AgenticStyleRouter.decide(ts, cls7430, learningOwnerLane7534)
                listOf(
                    cls7430.tradeType.name,
                    AgenticStyleRouter.sealedSetup8080(ts, style7430.toolkit, learningOwnerLane7534),  // V5.0.8080
                    style7430.style.name,
                    style7430.tactic.name,
                ).joinToString(">")
            } catch (_: Throwable) { "" }
            if (exactStrategyIdentity7430.isNotBlank()) try {
                PipelineHealthCollector.labelInc("FDG_EXACT_STRATEGY_IDENTITY_7430")
            } catch (_: Throwable) {}
            val hypoBias = StrategyHypothesisEngine.getSizeBias(
                learningOwnerLane7534,
                effectiveGateScore6025.toInt(),
                mpRegime,
                ts.mint,
                exactStrategyIdentity7430,
                candidateVersion7623,
                com.lifecyclebot.engine.cortex.LanePlaybook7907.entryTag8091(ts, learningOwnerLane7534).orEmpty(),
            )
            if (hypoBias != 1.0) {
                val before = finalSize
                finalSize = (finalSize * hypoBias).coerceAtLeast(0.01)
                tags.add("hypo:${"%.2f".format(hypoBias)}")
                checks.add(GateCheck("strategy_hypothesis", true, "sizeBias=${"%.2f".format(hypoBias)} size ${before.format(3)}→${finalSize.format(3)}"))
            }
        } catch (_: Throwable) { /* meta-policy must never break entry */ }
        return finalSize
    }

    /** V5.0.8690 — the consensus veto's block reason (its objections, as filed in the gate record). */
    private fun consensusVetoReason8690(objections: List<String>): String =
        "BRAIN_CONSENSUS_VETO:${objections.joinToString("+").take(120)}"

    /** V5.0.8690 — LIVE only: has the veto's own graded record in [lane] proven it refuses winners (GateOutcome8418)? */
    private fun consensusVetoRetired8690(live: Boolean, objections: List<String>, lane: String): Boolean =
        live && (try {
            com.lifecyclebot.engine.truth.GateOutcome8418.selectionGateRetired8696(consensusVetoReason8690(objections), lane)   // V5.0.8696 — the one rule
        } catch (_: Throwable) { false })

    fun evaluate(
        ts: TokenState,
        candidate: CandidateDecision,
        config: BotConfig,
        proposedSizeSol: Double,
        brain: BotBrain? = null,
        tradingModeTag: ModeSpecificGates.TradingModeTag? = null,
        // V5.0.6025 — the lane's REAL signal score (0-100) now participates in
        // FDG gate scoring once AGI/SSI/meta-cog/current-performance consensus allows
        // it. Pre-6025 this was learning-context only, so Toolkit/Quality/BlueChip/
        // Treasury candidates could arrive with laneScore=60+ but candidate.entryScore
        // still near V3-zero, then get treated as weak unknown-phase junk. Hard safety
        // remains separate; this only fixes score/quality/behavior gates.
        laneScore: Double = candidate.entryScore,
        // V5.0.6658 §SPECIALIST_LANE_STAMP_ALIGNMENT — operator dump Feb 2026:
        //   FDG/SIZE/hypothesis stamps must land on the ExecutionBook desk
        //   the caller owns (QUALITY, BLUECHIP, SHITCOIN, PROJECT_SNIPER, ...)
        //   — the exact labels the SPECIALIST_ROLE_LIVENESS report and the
        //   MemeExecutionFunnelReceivers6625 read back. Callers pass their
        //   own book here so the causal record converges with BUY_INTENT,
        //   MARK_READY, TICKET, EXEC and POSITION_OPENED, all of which
        //   already use the ExecutionBook name. Default null retains the
        //   old TradingModeTag-derived label for callers that have not
        //   been updated yet (Cyclic ring, tests).
        specialistLane: String? = null,
        // V5.0.7357 — which decision this call is, for the fanout budget only.
        // The lane's own evaluation and the V3 execution evaluation passed the
        // same lane and shared its 2-eval budget, so one cycle spent both slots
        // and the next cycles' V3 execution call (the only one that creates an
        // executable intent) was capped: 173 FDG_FANOUT_CAP_7232 blocks on 7354.
        fanoutRole: String = "",
        sizingReceipt9320: com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Receipt? = null,
    ): FinalDecision {
        // V5.0.6548 §P0-C — FDG background progress beacon. Every FDG
        // evaluation is a decision boundary that must show up in the
        // background pipeline dump. Prior to 6548 the BG_FDG counter
        // was permanently 0 because no call site emitted the phase
        // beacon. Zero happy-path cost.
        try { PipelineHealthCollector.recordBackgroundProgress6544("FDG") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.AlphaLatencyTruth7451.markFdg(ts.mint) } catch (_: Throwable) {}
        // V5.0.7623 — one immutable candidate generation per FDG evaluation.
        // Re-reading this authority later can observe a bucket rollover or a
        // newly-latched provisional FDG version and split one decision across
        // cache, fanout, causal stamps and strategy context.
        val candidateVersion7623 = try {
            LaneExecutionCoordinator.candidateVersionFor(ts.mint)
        } catch (_: Throwable) {
            System.currentTimeMillis() / 30_000L
        }
        val checks = mutableListOf<GateCheck>()
        var blockReason: String? = null
        var blockLevel: BlockLevel? = null
        val tags = mutableListOf<String>()

        // V5.9.1567 — FDG MODE CONTAMINATION FIX. The `config` BotConfig passed
        // into FDG can carry a stale `paperMode` flag (same regression that was
        // previously patched only inside ToxicMode circuit breaker @ V5.9.1119).
        // Result: live mode trades got evaluated under paper-mode branches
        // throughout this function (~40 `config.paperMode` reads). Apply the
        // RuntimeModeAuthority override ONCE at the top so every downstream
        // `config.paperMode` read inside this function inherits the
        // authoritative mode. Authority wins; config flag is fallback only.
        val authoritativePaperMode: Boolean = try {
            RuntimeModeAuthority.isPaper()
        } catch (_: Throwable) {
            config.paperMode
        }
        val configIn: BotConfig = config
        @Suppress("NAME_SHADOWING")
        val config: BotConfig =
            if (authoritativePaperMode == configIn.paperMode) configIn
            else configIn.copy(paperMode = authoritativePaperMode)
        val mode = if (config.paperMode) TradeMode.PAPER else TradeMode.LIVE

        // V5.0.7242 §CANONICAL_ENTRY_SELECTIVITY — one quality boundary for PAPER + LIVE.
        //
        // Runtime 7240 proved lane-local rescue logic could manufacture executable
        // trades from candidates whose canonical score was zero/negative or whose
        // base signal was WAIT. Examples included PROJECT_SNIPER scoreBand=S0-10
        // being lifted from sizeBefore=0 to a funded probe, while 23 terminal trades
        // finished 3W/20L. Exploration may still learn in shadow/lab authorities,
        // but it may not create a canonical economic position below this boundary.
        //
        // Rule A: an executable entry needs canonical score >=30. This matches the
        // existing LIVE floor and removes the paper/live asymmetry.
        // Rule B: a non-BUY base signal may only be promoted when canonical V3
        // conviction is strong (>=55). Lane membership/evidence may shape an already
        // eligible trade but cannot convert WAIT into a funded trade by itself.
        val canonicalV3Score7243 =
            fdgScore(ts.lastV3Score?.toDouble() ?: candidate.entryScore)
        val laneEvidenceScore7243 = fdgScore(laneScore)
        val baseEntrySignal7243 = candidate.finalSignal.ifBlank { candidate.signal }.uppercase()

        // V5.0.7433 — HARD_NO_BUY is terminal entry authority, not a weak WAIT
        // that specialist score/lane rescue may promote. 7431 captured the
        // impossible chain:
        //   preFdg=HARD_NO_BUY hardNo=[LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP]
        //   -> FDG_ALLOW -> EXEC_INTENT_CREATED fdg=BUY allowed=true
        // A hard negative may remain visible to shadow/learning, but it may
        // never become canonical economic authority.
        if (baseEntrySignal7243 == "HARD_NO_BUY") {
            val reason7433 = "PREFDG_HARD_NO_BUY_TERMINAL_7433"
            try {
                PipelineHealthCollector.labelInc(reason7433)
                ForensicLogger.lifecycle(
                    reason7433,
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} mode=${mode.name} " +
                        "candidateSignal=${candidate.signal} finalSignal=${candidate.finalSignal} action=no_fdg_allow_no_exec_intent",
                )
            } catch (_: Throwable) {}
            return FinalDecision(
                shouldTrade = false,
                mode = mode,
                approvalClass = ApprovalClass.BLOCKED,
                quality = candidate.finalQuality,
                confidence = candidate.aiConfidence,
                edge = EdgeVerdict.SKIP,
                blockReason = reason7433,
                blockLevel = BlockLevel.HARD,
                sizeSol = 0.0,
                tags = listOf(reason7433, "base:HARD_NO_BUY"),
                mint = ts.mint,
                symbol = ts.symbol,
                approvalReason = "pre-FDG HARD_NO_BUY is terminal entry authority",
                gateChecks = listOf(GateCheck("preFdgHardNo7433", false, "HARD_NO_BUY cannot be promoted")),
            )
        }
        // V5.0.7266 — the boundary is resolved per lane by CanonicalEntryFloor7266
        // (governor minimum → learned score-bucket floor, by same-mode close
        // maturity, plus regime and damper deltas) instead of being the fixed
        // 30/55 of 7243. The 7243 comparisons are kept as the mature reference
        // the forensic line prints, so fluid-vs-fixed disagreement is visible.
        val matureBelow7243 = canonicalV3Score7243 < 30.0
        val matureWaitBelow7243 = canonicalV3Score7243 < 55.0
        val canonicalPrimaryLane6658 = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(
            specialistLane?.takeIf { it.isNotBlank() } ?: tradingModeTag?.name ?: "CORE")
        val floorLane7266 = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.expressAlias8392(canonicalPrimaryLane6658)
        // Restrict this policy to the twelve meme specialists. Research can still observe their decisions.
        val memeOnly = !HandoffRoute8180.deskIdentity8180(ts.mint) && floorLane7266 in com.lifecyclebot.engine.truth.EdgeModel8537.LANES
        val floor7266 = try {
            com.lifecyclebot.engine.truth.CanonicalEntryFloor7266.resolve(floorLane7266)
        } catch (_: Throwable) { null }
        val canonicalFloor7266 = floor7266?.floor ?: 30.0
        val waitFloor7266 = floor7266?.waitFloor ?: 55.0

        // V5.0.7400 — 7399 incorrectly turned negative-cohort learning into an
        // FDG admission floor. That made score-floor refusal the dominant choke.
        // Cohort quality stays a sizing/tactic input only; canonical admission
        // returns to the pre-7399 fluid floor authority.
        // V5.0.7292 §A SPECIALIST IS JUDGED ON ITS OWN SCORE.
        //
        // Operator: "there's lanes and traders, specialist traders that have
        // never traded". 5.0.7289: BLUECHIP ownerSelected=173 fdg=0, QUALITY 78/0,
        // MOONSHOT 88/0; CANONICAL_V3_SCORE_FLOOR_7243=626 on lines like
        // "sym=JAAA lane=BLUECHIP baseSignal=WAIT entryScore=0.0 laneScore=80.0
        // canonicalScore=-16.0". The floor reads the generic V3 meme scorer,
        // which scores an established token -16..-22 on liquidity-exit and time
        // terms, so a specialist built to trade exactly those tokens can never
        // clear it and never produces a close to learn from.
        //
        // A specialist lane's own score now stands in for V3 when it clears the
        // lane's own fluid floor — always in PAPER (paper learns everything),
        // and in LIVE only once that lane's journal (OracleTradeHistory7287,
        // paper + live closes) shows ≥20 closes with positive mean net return.
        // The floors themselves, hard safety and every later gate are unchanged;
        // trunk callers with no specialist lane are unchanged.
        val laneScoreClears7307 = !specialistLane.isNullOrBlank() &&
            fdgSpecialistClears(laneEvidenceScore7243, canonicalV3Score7243, canonicalFloor7266)
        // V5.0.7307 — proven by its journal OR by its fee-net shadow record
        // (LaneShadowProof7307), so a lane refused here can still earn live.
        val laneProven7308: (String) -> Boolean = { laneKey ->
            try {
                val st = com.lifecyclebot.engine.truth.OracleTradeHistory7287.lane(laneKey)
                    ?: com.lifecyclebot.engine.truth.OracleTradeHistory7287.lane(laneKey.replace("_", ""))
                (st != null && st.n >= 20 && st.meanNetPct > 0.0) ||
                    // V5.0.7378 — or its learned score band (paper + live, survives a journal clear).
                    com.lifecyclebot.engine.truth.CanonicalEntryFloor7266.bandProvesLane7378(laneKey) ||
                    com.lifecyclebot.engine.truth.LaneShadowProof7307.shadowProves(
                        com.lifecyclebot.engine.truth.LaneShadowProof7307.stat(laneKey),
                    )
            } catch (_: Throwable) { false }
        }
        // V5.0.7773 — operator: "the 20 trade to journal thing before trading is dumb.
        // the lanes have adaptive scoring, fluid stops". A specialist whose OWN
        // adaptive score clears its OWN fluid floor (CanonicalEntryFloor7266) trades
        // live on that score; it no longer waits for 20 journal closes it had no way
        // to earn (one exploration slot per lane, 5 min apart, was the only door).
        // What still stands after this line: the fluid floor itself, hard safety, the
        // Field Manual pass, the cell-proof ladder (100+ forward labels), the fresh-
        // launch selector, the trade plan and the council. Field Manual §12: learn
        // before you tighten; the lane's adaptive layers need closes to adapt.
        val laneProvenForLive7307 = config.paperMode || laneScoreClears7307 || laneProven7308(floorLane7266)
        // V5.0.7308 — one live exploration slot for an unproven lane: it may
        // hold ONE live position at a time (spaced 5 min) so it earns real
        // closes. Shadow proof keeps accruing for every other refusal.
        val exploration7308 = !config.paperMode && laneScoreClears7307 && !laneProvenForLive7307 &&
            canonicalV3Score7243 < canonicalFloor7266 &&
            (try { com.lifecyclebot.engine.truth.LaneScoreAdmission7308.explorationSlotFreeNow(laneProven7308) } catch (_: Throwable) { false } ||
                try { com.lifecyclebot.engine.truth.LaneScoreAdmission7308.runnerSlotFreeNow(floorLane7266) } catch (_: Throwable) { false })
        val laneOwnScoreAdmitted7292 = laneScoreClears7307 && (laneProvenForLive7307 || exploration7308)
        if (laneScoreClears7307 && !laneProvenForLive7307 && !exploration7308 && canonicalV3Score7243 < canonicalFloor7266) {
            try {
                com.lifecyclebot.engine.truth.LaneShadowProof7307.onUnprovenRefusal(
                    lane = floorLane7266,
                    mint = ts.mint,
                    price = ts.lastPrice,
                    liquidityUsd = ts.lastLiquidityUsd,
                    sizeSol = 0.042,
                )
            } catch (_: Throwable) {}
        }
        // V5.0.7308 — carry the admission score to the executor so its
        // pre-lease floor judges the trade on the score FDG admitted it on.
        if (!config.paperMode && laneOwnScoreAdmitted7292 && !(canonicalV3Score7243 >= canonicalFloor7266)) {
            recordLaneAdmission7932(ts, floorLane7266, laneEvidenceScore7243, exploration7308, candidateVersion7623)
        }
        val effectiveEntryScore7292 = if (laneOwnScoreAdmitted7292) laneEvidenceScore7243 else canonicalV3Score7243
        if (laneOwnScoreAdmitted7292 && !(canonicalV3Score7243 >= canonicalFloor7266)) {
            try {
                PipelineHealthCollector.labelInc("FDG_SPECIALIST_OWN_SCORE_ADMITTED_7292")
                PipelineHealthCollector.labelInc("FDG_SPECIALIST_OWN_SCORE_ADMITTED_7292_$floorLane7266")
            } catch (_: Throwable) {}
        }
        val belowCanonicalFloor7243 = effectiveEntryScore7292 < canonicalFloor7266 || !effectiveEntryScore7292.isFinite()
        // One evidence snapshot for LiveEdge and FDG floor decisions. Both see this exact lane, generation and verdict.
        // V5.0.8198 P0-B — the record is built AFTER the authoritative score is known and reads this snapshot's score and
        // fluid floor as its generic prior, so a candidate with no SUPPORTED edge terminates on GENERIC_PRIOR_CLEARS /
        // GENERIC_SCORE_FLOOR with the real numbers in its trace instead of NO_SUPPORTED_EDGE (unreachable branch before).
        // Stamp the evidence before assessment. A concurrent newer print must
        // not make an earlier assessment reusable under the newer revision.
        val pinnedBuyerStamp = fdgBuyerStamp(ts.mint)
        val fdgFeatureRevision9550 = com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(ts.mint)
        val candidateAdmission8136 = try {
            com.lifecyclebot.engine.truth.CandidateAdmission8136.assess8136(
                ts, floorLane7266, candidateVersion = candidateVersion7623,
                genericScore = effectiveEntryScore7292, genericFloor = canonicalFloor7266,
                proposedSizeSol = proposedSizeSol,   // V5.0.8209
            )
        } catch (_: Throwable) { null }
        // V5.0.7843 — do not make a specialist pass TWO score floors.
        // laneOwnScoreAdmitted7292 already means the native specialist cleared
        // its own adaptive CanonicalEntryFloor7266. The generic WAIT floor was
        // re-vetoing that same decision (7842: 49/49 WAIT promotions refused,
        // ownerSelected=0 for every desk). Trunk/non-specialist WAITs still use
        // the generic wait floor; the hard canonical floor below is unchanged.
        val weakWaitPromotion7243 =
            !laneOwnScoreAdmitted7292 &&
                baseEntrySignal7243 !in setOf("BUY", "EXECUTE") && effectiveEntryScore7292 < waitFloor7266
        if ((belowCanonicalFloor7243 || weakWaitPromotion7243) &&
            !playbookClearsFloor7937(ts, floorLane7266, waitFloor7266, candidateVersion7623, candidateAdmission8136)) {
            val authoritativeAdmissionRefusal8136 = candidateAdmission8136?.takeIf {
                it.specific && it.terminal == com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136.REFUSE
            }?.let { "CANDIDATE_ADMISSION_8136_${it.reason}" }
            val reason7243 = authoritativeAdmissionRefusal8136 ?: if (belowCanonicalFloor7243) {
                "CANONICAL_V3_SCORE_FLOOR_7243"
            } else {
                "CANONICAL_WAIT_PROMOTION_REFUSED_7243"
            }
            if (memeOnly && mode == TradeMode.LIVE && authoritativeAdmissionRefusal8136 == null &&
                candidateAdmission8136?.admitted == true && !ts.position.isOpen) {
                com.lifecyclebot.engine.truth.ChartTurn9727.requestRecheck(ts.mint, reason7243, System.currentTimeMillis())
            }
            try {
                PipelineHealthCollector.labelInc(reason7243)
                ForensicLogger.lifecycle(
                    reason7243,
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} mode=${mode.name} " +
                        "baseSignal=$baseEntrySignal7243 entryScore=${"%.1f".format(candidate.entryScore)} " +
                        "laneScore=${"%.1f".format(laneScore)} canonicalScore=${"%.1f".format(canonicalV3Score7243)} " +
                        "fluidFloor7266=${"%.1f".format(canonicalFloor7266)} fluidWait7266=${"%.1f".format(waitFloor7266)} " +
                        "matureBelow30=$matureBelow7243 matureWaitBelow55=$matureWaitBelow7243 " +
                        "resolution=${floor7266?.compact ?: "unavailable"} " +
                        "action=shadow_or_reject_no_economic_position",
                )
            } catch (_: Throwable) {}
            return FinalDecision(
                shouldTrade = false,
                mode = mode,
                approvalClass = ApprovalClass.BLOCKED,
                quality = candidate.finalQuality,
                confidence = candidate.aiConfidence,
                edge = EdgeVerdict.SKIP,
                blockReason = reason7243,
                blockLevel = BlockLevel.EDGE,
                sizeSol = 0.0,
                tags = listOf(reason7243, "base:$baseEntrySignal7243", "score:${canonicalV3Score7243.toInt()}"),
                mint = ts.mint,
                symbol = ts.symbol,
                approvalReason = "canonical entry selectivity refused weak/WAIT promotion",
                gateChecks = listOf(
                    GateCheck("canonicalV3Score7243", !belowCanonicalFloor7243, "need>=${"%.0f".format(canonicalFloor7266)} (fluid; mature 30)"),
                    GateCheck("waitPromotion7243", !weakWaitPromotion7243, "WAIT needs canonical V3>=${"%.0f".format(waitFloor7266)} (fluid; mature 55)"),
                ),
            )
        }

        // V5.0.7393b — the executor's pre-lease floor must judge a live specialist
        // on the score this gate just cleared, whatever path cleared it. 7308
        // recorded it only for the lane-own-score branch; a lane candidate whose
        // raised entry score cleared the canonical floor directly reached the
        // executor carrying the ticket's generic V3 score (0) and was refused:
        // LIVE_BUY_REFUSED_PRELEASE_SCORE_7256 = 179 of 216 attempts, 3 buys.
        if (!config.paperMode && specialistLane != null && effectiveEntryScore7292.isFinite() &&
            effectiveEntryScore7292 >= canonicalFloor7266 && !laneOwnScoreAdmitted7292
        ) {
            try {
                com.lifecyclebot.engine.truth.LaneScoreAdmission7308.record(
                    ts.mint, floorLane7266, effectiveEntryScore7292, exploration = false, candidateVersion = candidateVersion7623,
                )
                PipelineHealthCollector.labelInc("LIVE_CLEARED_SCORE_CARRIED_TO_EXECUTOR_7393")
            } catch (_: Throwable) {}
        }

        val laneName = canonicalPrimaryLane6658
        val fdgCacheKey = sizingAwareCacheKey9320(
            fdgCacheKey(ts, candidate, canonicalPrimaryLane6658, candidateSide9320(candidate), laneScore, candidateVersion7623, proposedSizeSol),
            sizingReceipt9320, fdgFeatureRevision9550, candidateAdmission8136) + pinnedBuyerStamp
        cachedFdgVerdict(fdgCacheKey, ts.mint, fdgFeatureRevision9550)?.let { return it }

        noteDegradedHelius9551(mode, ts, laneName, candidate, tags, checks)
        // V5.0.6025 — single source of truth for FDG score gates.
        // laneScore is the lane/Toolkit/brain consensus score. candidate.entryScore is
        // often stale V3/core score. Use a bounded effective score for score/quality
        // gates from trade #1, then hand over more authority as UnifiedPolicyHead and
        // meta-cog earn control. Hard safety/rug/liquidity authority is untouched.
        val rawCandidateGateScore6025 = candidate.entryScore.coerceIn(0.0, 100.0)
        val laneConsensusScore6025 = laneScore.coerceIn(0.0, 100.0)
        val policyAuthority6025 = try { UnifiedPolicyHead.currentAuthority(laneName) } catch (_: Throwable) { UnifiedPolicyHead.AuthorityTier.BOOTSTRAP }
        val metaCogMult6025 = try { MetaCognitionExecutorBridge.sizeMultiplierForLane(laneName) } catch (_: Throwable) { 1.0 }
        val liveMode6025 = !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()
        val cleanStats6025 = try {
            TradeHistoryStore.getCleanStatsSnapshot4517(mode = if (liveMode6025) "LIVE" else "PAPER")
        } catch (_: Throwable) { null }
        val effectiveGateScore6025 = if (memeOnly) effectiveEntryScore7292.coerceIn(0.0, 100.0) else
            consensusForOtherBooks(rawCandidateGateScore6025, laneConsensusScore6025, policyAuthority6025, metaCogMult6025)
        if (!memeOnly && kotlin.math.abs(effectiveGateScore6025 - rawCandidateGateScore6025) > 0.5) {
            try {
                PipelineHealthCollector.labelInc("FDG_EFFECTIVE_GATE_SCORE_6025")
                PipelineHealthCollector.labelInc("FDG_EFFECTIVE_GATE_SCORE_${policyAuthority6025.name}")
                ForensicLogger.lifecycle(
                    "FDG_EFFECTIVE_GATE_SCORE_6025",
                    "lane=$laneName candidate=${rawCandidateGateScore6025.toInt()} lane=${laneConsensusScore6025.toInt()} effective=${effectiveGateScore6025.toInt()} auth=${policyAuthority6025.name} metaCog=${"%.2f".format(metaCogMult6025)} cleanN=${cleanStats6025?.totalTrades ?: -1} cleanPnl=${"%.4f".format(cleanStats6025?.totalPnlSol ?: 0.0)} action=score_gates_use_two_way_consensus_7403",
                )
            } catch (_: Throwable) {}
        }
        val fdgGateCandidate6025 = if (effectiveGateScore6025 != candidate.entryScore) candidate.copy(entryScore = effectiveGateScore6025) else candidate
        val laneScoreBanded = effectiveGateScore6025.coerceIn(0.0, 100.0).toInt()
        // V5.0.7706 — the learning-deficit dampers below read live closes only
        // while the runtime is live; the blended journal is paper-dominated
        // (see TradeHistoryStore.liveDecisive7706).
        val liveDecisive7706 = if (liveMode6025) try {
            TradeHistoryStore.liveDecisive7706()
        } catch (_: Throwable) { TradeHistoryStore.ModeDecisive7706(0, 0, 0) } else null
        val canonicalLearning = if (liveMode6025) null else try { TradeHistoryStore.getStatsCached() } catch (_: Throwable) { null }
        val canonicalWins7706 = liveDecisive7706?.wins ?: canonicalLearning?.totalWins ?: 0
        val canonicalDecisive = canonicalWins7706 + (liveDecisive7706?.losses ?: canonicalLearning?.totalLosses ?: 0)
        val canonicalWr = if (canonicalDecisive > 0)
            canonicalWins7706.toDouble() * 100.0 / canonicalDecisive.toDouble()
        else 50.0
        val canonicalTargetWr = try { FreeRangeMode.phaseTargetWr(canonicalDecisive) } catch (_: Throwable) { 0.0 }
        val deepLearningDeficit = !memeOnly && !com.lifecyclebot.engine.WrRecoveryPartial.isRunnerLaneExempt7693(specialistLane) &&
            canonicalDecisive >= 50 && canonicalTargetWr > 0.0 && canonicalWr < (canonicalTargetWr * 0.85)
        val moderateLearningDeficit = !memeOnly && !com.lifecyclebot.engine.WrRecoveryPartial.isRunnerLaneExempt7693(specialistLane) &&
            canonicalDecisive >= 50 && canonicalTargetWr > 0.0 && canonicalWr < canonicalTargetWr

        // V5.9.1136 — cheap non-executable signal guard. 3102 showed 3k+ FDG/Signal
        // blocks, meaning WAIT candidates were still walking the full expensive FDG
        // stack before being rejected. This does NOT prune scanner intake or lane eval;
        // it just local-blocks non-BUY candidates before ML/BCG/social/EV work.
        if (specialistLane.isNullOrBlank() && candidate.blockReason.startsWith("Signal is ") && candidate.blockReason.endsWith(", not BUY")) {
            return FinalDecision(
                shouldTrade = false,
                mode = mode,
                approvalClass = ApprovalClass.BLOCKED,
                quality = candidate.setupQuality,
                confidence = candidate.aiConfidence,
                edge = EdgeVerdict.SKIP,
                blockReason = candidate.blockReason,
                blockLevel = BlockLevel.HARD,
                sizeSol = 0.0,
                tags = listOf("fdg_local_wait_fast_block", "lane:$laneName"),
                mint = ts.mint,
                symbol = ts.symbol,
                approvalReason = "FDG_FAST_BLOCK: ${candidate.blockReason}",
                gateChecks = listOf(GateCheck("candidate_base_signal", false, "fast_block lane=$laneName ${candidate.blockReason}")),
            )
        }

        // V5.0.7845 — explicit specialist ownership is authoritative for strategy
        // interpretation. Generic doctrine/plan/council layers still run and emit
        // telemetry, but they cannot rewrite an owner lane's BUY into WAIT/PASS.
        // Measured negative expectancy (cell proof), launch structural/learned
        // negative evidence, runtime disablement and hard safety remain binding.
        specialistAdvisoryBlock7845(
            ts, candidate, specialistLane, laneName, laneScore, config.paperMode, proposedSizeSol, mode,
            candidateVersion7623, floorLane7266, candidateAdmission8136,
        )?.let { return it }
        cellProofBlock7731(ts, candidate, specialistLane, laneName, config.paperMode, mode, candidateAdmission8136)?.let { return it }
        freshLaunchBlock7737(ts, candidate, specialistLane, laneName, config.paperMode, mode, candidateAdmission8136)?.let { return it }

        overlayAndSafety9881(ts, candidate, laneName, mode, effectiveGateScore6025, tags)?.let { return it }

        val modeMultipliers = try {
            ModeSpecificGates.getMultipliers(tradingModeTag)
        } catch (e: Exception) {
            ErrorLogger.warn("FDG", "ModeSpecificGates error: ${e.message}")
            ModeSpecificGates.ModeMultipliers.DEFAULT
        }

        if (tradingModeTag != null && tradingModeTag != ModeSpecificGates.TradingModeTag.STANDARD) {
            tags.add("mode:${tradingModeTag.name}")
        }

        // V5.9.212: Symbolic Context — 24-channel symbolic nervous system
        // Expanded from 16 channels. getEntryGreenLight() is the new composite gate.
        val symCtx = try {
            SymbolicContext.refresh(ts.symbol, ts.mint)
            SymbolicContext
        } catch (_: Exception) { null }
        val symEntryAdj  = try { symCtx?.getEntryAdjustment() ?: 1.0 } catch (_: Exception) { 1.0 }
        val symSizeAdj = symbolicSizeForEntry(symCtx, memeOnly)
        val symMood      = try { symCtx?.emotionalState ?: "NEUTRAL" } catch (_: Exception) { "NEUTRAL" }
        val symGreenLight = try { symCtx?.getEntryGreenLight() ?: 0.5 } catch (_: Exception) { 0.5 }
        val symCircuitBreaking = try { symCtx?.isCircuitBreaking() ?: false } catch (_: Exception) { false }
        val symRegimeTrans = try { symCtx?.isRegimeTransitioning() ?: false } catch (_: Exception) { false }
        val symLeadLagWarn = try { symCtx?.isLeadLagWarning() ?: false } catch (_: Exception) { false }
        if (symCtx != null) {
            tags.add("sym:$symMood")
            tags.add("sym_edge:${"%.2f".format(symCtx.edgeStrength)}")
            tags.add("sym_green:${"%.2f".format(symGreenLight)}")
            if (symCircuitBreaking) tags.add("sym_circuit_breaking")
            if (symRegimeTrans) tags.add("sym_regime_trans")
            if (symLeadLagWarn) tags.add("sym_leadlag_warn")
        }
        // V5.9.213: Symbolic universe block — LIVE only hard-block.
        // In paper/bootstrap mode we only log + tag (no block) so the bot can keep
        // learning even during a losing streak. The score penalty from SymbolicContext
        // still applies (-8 symNudge), and DrawdownCircuitAI still score-penalises (-20).
        // Hard block ONLY fires in live-money mode where real losses must be protected.
        if (symGreenLight < 0.20 && symMood in listOf("PANIC", "FEARFUL") && symCircuitBreaking) {
            ErrorLogger.info("FDG", "🌌 SYMBOLIC_WARN: ${ts.symbol} | greenLight=${"%.2f".format(symGreenLight)} mood=$symMood circuit_breaking=true | mode=$mode")
            if (mode == TradeMode.LIVE) {
                // LIVE: Hard block — don't risk real money in panic+circuit-tripped state
                return FinalDecision(
                    shouldTrade = false,
                    mode = mode,
                    approvalClass = ApprovalClass.BLOCKED,
                    quality = candidate.setupQuality,
                    confidence = candidate.aiConfidence,
                    edge = EdgeVerdict.SKIP,
                    blockReason = "SYMBOLIC_UNIVERSE_BLOCK",
                    blockLevel = BlockLevel.CONFIDENCE,
                    sizeSol = 0.0,
                    tags = tags + listOf("symbolic_block", "panic_mode"),
                    mint = ts.mint,
                    symbol = ts.symbol,
                    approvalReason = "SYMBOLIC_BLOCK: greenLight<0.20 + PANIC/FEARFUL + circuit_breaking (LIVE)",
                    gateChecks = listOf(GateCheck("symbolic_universe", false, "greenLight=${"%.2f".format(symGreenLight)} mood=$symMood"))
                )
            }
            // PAPER: Tag it but allow through so learning continues. 
            // EntryIntelligence symNudge + DrawdownCircuit score penalty already apply.
            tags.add("sym_panic_paper_warn")
        }

        if (candidate.aiConfidence <= 0.0) {
            // V5.0.7403 — zero confidence is unresolved/no positive confidence,
            // not a paid exploration signal. On a small wallet, a "micro probe"
            // can be promoted to the routable minimum and become a normal-sized
            // real trade. LIVE defers and re-evaluates; PAPER/shadow may learn.
            if (mode == TradeMode.LIVE) {
                try { PipelineHealthCollector.labelInc("FDG_ZERO_CONFIDENCE_LIVE_DEFER_7403") } catch (_: Throwable) {}
                return FinalDecision(
                    shouldTrade = false,
                    mode = mode,
                    approvalClass = ApprovalClass.BLOCKED,
                    quality = candidate.setupQuality,
                    confidence = candidate.aiConfidence,
                    edge = EdgeVerdict.SKIP,
                    blockReason = "ZERO_CONFIDENCE_LIVE_DEFER_7403",
                    blockLevel = BlockLevel.CONFIDENCE,
                    sizeSol = 0.0,
                    tags = tags + listOf("zero_conf_live_defer", "retry_on_fresh_evidence"),
                    mint = ts.mint,
                    symbol = ts.symbol,
                    approvalReason = "LIVE confidence unresolved at 0%; defer until evidence refreshes",
                    gateChecks = checks + GateCheck("confidence", false, "conf=0% → no paid live probe"),
                )
            } else {
                ErrorLogger.info("FDG", "ℹ️ ZERO_CONF_PASSTHRU (PAPER): ${ts.symbol} → learn in paper/shadow")
                tags.add("zero_conf_paper_learn")
            }
        }

        val earlyMemoryScore = if (memeOnly) 0 else try {
            val memMult = TokenWinMemory.getConfidenceMultiplier(
                ts.mint,
                ts.symbol,
                ts.name,
                ts.lastMcap,
                ts.lastLiquidityUsd,
                50.0,
                ts.phase,
                ts.source
            )
            when {
                memMult < 0.5 -> -15
                memMult < 0.7 -> -10
                memMult < 0.85 -> -5
                memMult > 1.3 -> 10
                memMult > 1.15 -> 5
                else -> 0
            }
        } catch (_: Exception) {
            0
        }

        // V5.9.616 — earlyAIDegraded gated by sample count.
        // Before, ANY 27% session win rate flipped this true at trade #20,
        // slamming the 32% confidence floor on a baby bot. Now requires the
        // bot to have at least 500 settled trades (10% of the 5000-trade
        // maturity target) AND an entry-AI win rate < 25% OR catastrophic
        // exit PnL. Below 500 trades the bot is allowed to be unprofitable
        // while it gathers signal — that's literally what bootstrap is for.
        val totalSettled = currentConditions.totalSessionTrades + currentConditions.historicalTradeCount
        val earlyAIDegraded = !memeOnly && try {
            totalSettled >= 500 && (
                currentConditions.entryAiWinRate < 25.0 ||
                currentConditions.exitAiAvgPnl < -15.0
            )
        } catch (_: Exception) {
            false
        }

        val tradingModeStr = tradingModeTag?.name ?: ""

        // V5.0.3947 — COPY/WHALE live growth alignment. These modes are part
        // of the 14+ trader surface and must not be live-disabled at FDG just
        // because confidence is soft. Confidence/whale weakness is now handled
        // by the common low-confidence micro-probe and LiveGrowthDoctrine sizing
        // downstream; true route/safety impossibilities still block elsewhere.
        if (tradingModeStr.uppercase().contains("COPY")) {
            if (mode == TradeMode.LIVE && candidate.aiConfidence < 50.0) {
                tags.add("copy_trade_live_micro_probe")
                checks.add(GateCheck("copy_conf", true, "LIVE COPY low confidence → micro-probe sizing, not hard block"))
            }
            ErrorLogger.info("FDG", "✅ COPY_TRADE: ${ts.symbol} | mode=$tradingModeStr | allowed for live-growth learning")
        }

        if (tradingModeStr.uppercase().contains("WHALE")) {
            tags.add("whale_follow_live_growth_probe")
            checks.add(GateCheck("whale_follow_growth", true, "WHALE_FOLLOW allowed through shared growth doctrine; no live-only hard disable"))
            ErrorLogger.info("FDG", "🐋 WHALE_FOLLOW: ${ts.symbol} | mode=$tradingModeStr | shared live-growth sizing")
        }

        val learningProgress = FluidLearningAI.getLearningProgress()
        // V5.6.28f: UNIFIED LEARNING - No separate bootstrap for LIVE
        // LIVE inherits all PAPER learning. Both modes use same thresholds.
        // V5.9.341 — CLASSIC-MODE BYPASS (Phase A).
        // When UnifiedScorer.classicMode=true the user wants the bot to behave
        // like builds #1920-#1947: isBootstrapPhase < 0.25 (not 0.40) so the
        // bootstrap bypass window lines up with golden learning velocity.
        val isPaperMode = mode == TradeMode.PAPER
        val classicMode = try { com.lifecyclebot.v3.scoring.UnifiedScorer.classicMode } catch (_: Exception) { true }
        // V5.0.4021 — bootstrap phase is paper-only. Live mode is real capital
        // from trade 1 and must not get confidence-floor bypass from global learning progress.
        val isBootstrapPhase = isPaperMode && (if (classicMode) learningProgress < 0.25 else learningProgress < 0.40)
        // V5.9.616 — UNCHOKE BRIDGE.
        // The confidence-floor bypass must STAY TRUE in any of these cases:
        //   1. We're still inside bootstrap (learningProgress < 0.40) — the
        //      bot can't learn out of a 27% WR if every entry is rejected.
        //   2. Total settled trades < 1000 — full bootstrap volume target,
        //      regardless of how the FluidLearningAI maturity curve maps.
        //      Operator rule: "the bot should never choke. its meant to go
        //      out of learning at maturity which is 5000 trades."
        //   3. AntiChokeManager is currently in SOFTEN or RECOVERY — the
        //      anti-choke immune system has detected starvation and is
        //      explicitly asking gates to relax. FDG must obey.
        //   4. FDG.adaptiveRelaxationActive — the in-FDG soft-block bypass.
        val totalTradesForBypass = currentConditions.totalSessionTrades +
            currentConditions.historicalTradeCount
        val antiChokeRelaxing = try {
            com.lifecyclebot.engine.AntiChokeManager.isSoftening()
        } catch (_: Throwable) { false }
        // V5.9.721-FIX: Low-WR bypass — when system WR < 30% the confidence floors
        // are counterproductive. The bot must be allowed to trade through bad streaks
        // to collect data and escape the death spiral. Hard floors at 22% add extra
        // blocking on top of already-bad scoring, reducing volume and making
        // the WR problem worse (less volume = slower learning recovery).
        //
        // V5.9.809 — operator mandate revokes this clause. 'No more wide-open
        // mode' — bypassing because WR is low is the WORST moment to wide-open:
        // it lets the death spiral compound on itself. Replaced with soft
        // penalties at each individual gate (see WR_RECOVERY_SOFT_PENALTY etc.).
        // Variable retained as telemetry-only for the audit dump below.
        val systemWrForBypass = try {
            val ls = com.lifecyclebot.engine.TradeHistoryStore.getLifetimeStats()
            if (ls.totalSells > 0) ls.totalWins.toDouble() / ls.totalSells else 1.0
        } catch (_: Throwable) { 1.0 }
        val lowWrBypass = false  // V5.9.809: revoked (was: systemWrForBypass < 0.30)

        // V5.0.7403 — anti-choke is a throughput tool, not permission to
        // turn weak LIVE evidence into a real-money trade. PAPER may explore
        // broadly. LIVE relaxation may bypass confidence only for a lane whose
        // same-mode terminal expectancy is already positive.
        val liveLanePositive7403 = if (!memeOnly && !isPaperMode) try {
            val laneU = specialistLane?.trim()?.uppercase().orEmpty()
                .ifBlank { tradingModeTag?.name?.trim()?.uppercase().orEmpty() }
            com.lifecyclebot.engine.LiveProbabilityEngine.laneSnapshots()
                .firstOrNull { it.lane.equals(laneU, true) }
                ?.let { it.sample >= 10 && it.evPct > 0.0 } == true
        } catch (_: Throwable) { false } else false
        val canBypassConfidenceFloors =
            (isPaperMode && (isBootstrapPhase || totalTradesForBypass < 500 || antiChokeRelaxing || adaptiveRelaxationActive)) ||
            (!isPaperMode && liveLanePositive7403 && (antiChokeRelaxing || adaptiveRelaxationActive)) ||
            lowWrBypass
        // V5.9.683-FIX + V5.9.721: surface bypass state so operator can audit 22%-floor trips
        ErrorLogger.debug("FDG", "FDG_BYPASS=${canBypassConfidenceFloors}: bypass=$totalTradesForBypass/500 paperBootstrap=$isBootstrapPhase liveAdaptiveFromTrade1=${!isPaperMode} antiChoke=$antiChokeRelaxing adaptive=$adaptiveRelaxationActive lowWR=${(systemWrForBypass*100).toInt()}%(revoked)")

        // ══════════════════════════════════════════════════════════════════════
        // V5.6: ML Engine Prediction Check
        // Uses on-device TensorFlow Lite to predict rug probability
        // Only blocks if ML has enough training data AND high rug confidence
        // ══════════════════════════════════════════════════════════════════════
        val mlPrediction = try {
            com.lifecyclebot.ml.OnDeviceMLEngine.predict(
                recentCandles = ts.history.takeLast(30),
                liquidityUsd = ts.lastLiquidityUsd,
                mcap = ts.lastMcap,
                holderCount = ts.history.lastOrNull()?.holderCount ?: 0,
                holderGrowthPct = run {
                    // V5.0.7403 — holder count divided by watchlist age was not
                    // growth and massively inflated newly-discovered late pumps.
                    val direct = ts.holderGrowthRate
                    if (direct.isFinite()) direct.coerceIn(-100.0, 500.0) else {
                        val hs = ts.history.takeLast(12).map { it.holderCount }.filter { it > 0 }
                        if (hs.size >= 2 && hs.first() > 0)
                            ((hs.last() - hs.first()).toDouble() / hs.first().toDouble() * 100.0).coerceIn(-100.0, 500.0)
                        else 0.0
                    }
                },
                rugcheckScore = ts.safety.rugcheckScore.takeIf { it >= 0 } ?: 50,
                mintRevoked = ts.safety.mintAuthorityDisabled ?: false,
                freezeRevoked = ts.safety.freezeAuthorityDisabled ?: false,
                topHolderPct = ts.safety.topHolderPct.takeIf { it >= 0 } ?: (ts.topHolderPct ?: 0.0),
                rsi = ts.meta.rsi,
                emaAlignment = ts.meta.emafanAlignment,
                tokenAgeMinutes = try {
                    (com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.trueAgeMs(ts) / 60_000L).coerceAtLeast(0L)
                } catch (_: Throwable) { Long.MAX_VALUE / 60_000L },
            )
        } catch (_: Exception) {
            null
        }
        
        // V5.0.6881 — stamp the entry confidence this decision is being made on, so
        // the settled trade can calibrate it. Without the stamp the engine can never
        // learn whether its 0.80 actually wins 80% of the time, and every consumer
        // (UnifiedPolicyHead's mlEntryConf, LiveProbabilityEngine's
        // mlEntryConfidence, the veto below) keeps treating a raw heuristic score as
        // if it were a probability.
        if (mlPrediction != null) {
            try {
                com.lifecyclebot.ml.OnDeviceMLEngine
                    .notePrediction6881(ts.mint, mlPrediction.entryConfidence)
            } catch (_: Throwable) {}
        }

        // Only use ML veto if we have enough training data (confidence > 50%)
        if (mlPrediction != null && mlPrediction.confidence > 0.5) {
            // High rug probability = block the trade
            if (mlPrediction.rugProbability > 0.75) {
                ErrorLogger.warn("FDG", "🧠 ML_RUG_BLOCK: ${ts.symbol} | rug=${(mlPrediction.rugProbability * 100).toInt()}% | " +
                    "trajectory=${mlPrediction.trajectoryClass} | dataPoints=${mlPrediction.dataPoints}")
                
                return FinalDecision(
                    shouldTrade = false,
                    mode = mode,
                    approvalClass = ApprovalClass.BLOCKED,
                    quality = candidate.setupQuality,
                    confidence = candidate.aiConfidence,
                    edge = EdgeVerdict.SKIP,
                    blockReason = "ML_RUG_PROBABILITY_${(mlPrediction.rugProbability * 100).toInt()}%",
                    blockLevel = BlockLevel.HARD,
                    sizeSol = 0.0,
                    tags = listOf("ml_rug_block", "trajectory:${mlPrediction.trajectoryClass}"),
                    mint = ts.mint,
                    symbol = ts.symbol,
                    approvalReason = "ML Engine predicts ${(mlPrediction.rugProbability * 100).toInt()}% rug probability",
                    gateChecks = listOf(GateCheck("ml_rug_check", false, "rug=${(mlPrediction.rugProbability * 100).toInt()}% > 75% threshold"))
                )
            }
            
            // ML entry confidence can boost or reduce overall confidence
            val mlConfidenceAdjust = when {
                mlPrediction.entryConfidence > 0.75 -> 1.15  // Boost 15%
                mlPrediction.entryConfidence > 0.6 -> 1.05   // Boost 5%
                mlPrediction.entryConfidence < 0.3 -> 0.85   // Reduce 15%
                mlPrediction.entryConfidence < 0.4 -> 0.95   // Reduce 5%
                else -> 1.0
            }
            
            if (mlConfidenceAdjust != 1.0) {
                tags.add("ml_adj:${((mlConfidenceAdjust - 1) * 100).toInt()}%")
            }
            
            // Log ML insights
            if (mlPrediction.trajectoryClass == "MOON") {
                tags.add("ml:MOON")
                ErrorLogger.info("FDG", "🧠 ML_INSIGHT: ${ts.symbol} | MOON trajectory | entry=${(mlPrediction.entryConfidence * 100).toInt()}%")
            } else if (mlPrediction.trajectoryClass == "DUMP") {
                tags.add("ml:DUMP")
                ErrorLogger.info("FDG", "🧠 ML_INSIGHT: ${ts.symbol} | DUMP trajectory | rug=${(mlPrediction.rugProbability * 100).toInt()}%")
            }
        }

        val isCGrade = candidate.setupQuality == "C" || candidate.setupQuality == "D"
        val rawConfidence = candidate.aiConfidence
        // A global learning phase and symbolic mood cannot change a meme candidate's confidence.
        val confidence = if (memeOnly) rawConfidence.coerceIn(0.0, 100.0)
            else FluidLearningAI.getAdjustedConfidence(rawConfidence, isPaperMode)
        // V5.0.4297 — final pre-live choke sweep: non-safety confidence/toxic-pattern
        // failures must shape into tiny probes instead of silently amputating the
        // buy deck. True safety/rug/route/freeze hard blocks below remain untouched.
        var preFdgNonSafetySizeMult4297 = 1.0

        // V5.9.798 — operator audit: Smart Entry Gate during WR recovery.
        // Operator mandate: 'the bot overall should be working harder and
        // smarter to ensure the recovery doesn't really need to fire.'
        // While WR is in MODERATE/AGGRESSIVE recovery bands the bot should
        // stop piling on low-EV C/D-grade entries and only take the
        // highest-quality A / A+ setups. Skipping this gate in the FLUID
        // band keeps discovery flowing when WR is barely under target.
        //
        // V5.9.809 — operator mandate: NO MORE WIDE-OPEN BYPASSES.
        // Convert this gate from HARD BLOCK to SOFT PENALTY. Non-A/A+
        // entries during recovery are no longer rejected outright; they
        // continue down the pipeline with reduced confidence + size.
        // The existing confidence floors then naturally filter the truly
        // weak setups, while volume is preserved and AI learning
        // (FluidLearningAI below) accumulates samples from trade 1
        // across all quality grades.
        var wrRecoveryQualityPenaltyMult = 1.0
        if (!memeOnly) try {
            val wrState = com.lifecyclebot.engine.WrRecoveryPartial.stateNow()
            // V5.0.7693 — a runner lane's conf×size is not discounted by the
            // lifetime hit rate (see WrRecoveryPartial.isRunnerLaneExempt7693).
            val runnerExempt7693 = com.lifecyclebot.engine.WrRecoveryPartial.isRunnerLaneExempt7693(specialistLane)
            val isHighRecovery = !runnerExempt7693 && (
                wrState.band == com.lifecyclebot.engine.WrRecoveryPartial.Band.MODERATE ||
                                 wrState.band == com.lifecyclebot.engine.WrRecoveryPartial.Band.AGGRESSIVE)
            val isAGrade = candidate.setupQuality == "A" || candidate.setupQuality == "A+"
            // V5.0.6710 — restore V5.9.1221's selective collapse authority.
            // A catastrophic rolling cohort is evidence the CURRENT entry policy
            // is broken, not a request for more canonical low-grade probes. Keep
            // discovery/shadow evidence flowing, but require A/A+ for new capital
            // until the rolling cohort recovers automatically.
            if (wrState.rollingCollapse && !isAGrade) {
                blockReason = "WR_ROLL50_COLLAPSE_A_GRADE_REQUIRED roll=${"%.1f".format(wrState.rollingWr)} target=${wrState.targetWr.toInt()} quality=${candidate.setupQuality}"
                blockLevel = BlockLevel.CONFIDENCE
                tags.add("wr_roll50_collapse")
                checks.add(GateCheck("wr_roll50_collapse", false, "roll50=${"%.1f".format(wrState.rollingWr)}% target=${wrState.targetWr.toInt()}% requires A/A+ setup"))
                ErrorLogger.info(
                    "FDG",
                    "🛑 WR_ROLL50_COLLAPSE_BLOCK: ${ts.symbol} | roll50=${"%.1f".format(wrState.rollingWr)}% target=${wrState.targetWr.toInt()}% quality=${candidate.setupQuality}"
                )
            } else if (isHighRecovery && !isAGrade) {
                // Soft penalty graduated by quality + band severity. Same
                // shape as the old hard-block: more punishment in
                // AGGRESSIVE band and for lower-grade setups.
                val bandMult = if (wrState.band == com.lifecyclebot.engine.WrRecoveryPartial.Band.AGGRESSIVE) 0.65 else 0.80
                val qualityMult = when (candidate.setupQuality) {
                    "B"  -> 0.95   // mild discount
                    "C"  -> 0.85   // bigger discount
                    "D"  -> 0.70   // largest discount
                    else -> 0.85
                }
                wrRecoveryQualityPenaltyMult = bandMult * qualityMult
                tags.add("wr_recovery_softened")
                tags.add("band_${wrState.band.name.lowercase()}")
                ErrorLogger.info(
                    "FDG",
                    "🚑 WR_RECOVERY_SOFT_PENALTY: ${ts.symbol} | band=${wrState.band.name} wr=${"%.1f".format(wrState.currentWr)}% roll=${"%.1f".format(wrState.rollingWr)}% target=${wrState.targetWr.toInt()}% | quality=${candidate.setupQuality} | conf×size = ${"%.2f".format(wrRecoveryQualityPenaltyMult)}"
                )
            }
        } catch (_: Throwable) { /* recovery gate is best-effort; never block on internal error */ }

        // V5.9.343 — CLASSIC uses 1.0 floor (even lower than golden 3.0) so the
        // bot trades from first start per user directive. Modern keeps 8.0.
        val BOOTSTRAP_MIN_CONFIDENCE = if (classicMode) 1.0 else 8.0
        if (confidence < BOOTSTRAP_MIN_CONFIDENCE) {
            // V5.0.7548 — one confidence interpretation before PAPER/LIVE adapters.
            // Exploration/tuition belongs in shadow/LAB, not canonical paper capital.
            ErrorLogger.info("FDG", "🟡 BOOTSTRAP_MIN_CONFIDENCE_SOFT: ${ts.symbol} | mode=${mode.name} conf=${confidence.toInt()}% < ${BOOTSTRAP_MIN_CONFIDENCE.toInt()}% | same decision spine")
            tags.add("bootstrap_min_confidence_soft")
            try {
                com.lifecyclebot.engine.LiveSizingProfile.markGateSoftShape(ts.mint, "BOOTSTRAP_MIN_CONFIDENCE_SOFT")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_BOOTSTRAP_MIN_CONFIDENCE_SOFT_SHAPED")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_MODE_PARITY_CONFIDENCE_7548")
            } catch (_: Throwable) {}
        }

        if (canBypassConfidenceFloors && confidence < 22.0) {
            ErrorLogger.info("FDG", "🎓 BOOTSTRAP_OVERRIDE: ${ts.symbol} | conf=${confidence.toInt()}% | Bypassing confidence floor for learning (progress=${(learningProgress * 100).toInt()}%)")
            tags.add("bootstrap_learning")
        } else if (confidence < 22.0) {
            // V5.0.4157 — confidence <22 is a bootstrap/adaptive penalty, not a hard
            // veto. True hard safety still happens in rug/LP/route/entry-price checks.
            ErrorLogger.info("FDG", "🟡 CONFIDENCE_FLOOR_22_SOFT: ${ts.symbol} | conf=${confidence.toInt()}% < 22% | soft-size, continue")
            tags.add("confidence_floor_22_soft")
            try {
                com.lifecyclebot.engine.LiveSizingProfile.markGateSoftShape(ts.mint, "CONFIDENCE_FLOOR_22_SOFT")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_CONFIDENCE_FLOOR_22_SOFT_SHAPED")
            } catch (_: Throwable) {}
        }

        // V5.0.6830 §SELECTION_QUALITY_FLOOR + INVENTORY_PRESSURE — wire the
        //   V5.0.6829 authorities into the FDG decision. Both are ADDITIVE
        //   score-floor deltas: they only fire when their underlying data
        //   says quality is low OR the paper portfolio is saturated with
        //   open positions. When neither has actionable data, both return
        //   0.0 and the FDG behaviour is unchanged. Composition:
        //     effectiveFloor = 22.0 + qualityDelta + pressureDelta
        //   The block level is CONFIDENCE (recoverable) not HARD, so a
        //   candidate can still probe when the operator raises size caps
        //   or the WR/pressure improves.
        if (blockReason == null) {
            val laneKeyForFloor6830 = specialistLane?.trim()?.uppercase().orEmpty()
                .ifBlank { tradingModeTag?.name?.trim()?.uppercase().orEmpty() }
            val qualityDelta6830 = if (memeOnly) 0.0 else try {
                com.lifecyclebot.engine.truth.SelectionQualityAuthority6829
                    .scoreFloorDelta(laneKeyForFloor6830)
            } catch (_: Throwable) { 0.0 }
            val pressureDelta6830 =
                com.lifecyclebot.engine.truth.InventoryPressureGovernor6829.scoreFloorDelta(mode.name)
            if (mode == TradeMode.LIVE) try {
                PipelineHealthCollector.labelInc("FDG_INVENTORY_PRESSURE_EVAL_7432")
            } catch (_: Throwable) {}
            // V5.0.6853 §CORRELATED_STUPIDITY_HAD_NO_VOICE_AT_ADMISSION — fourth term:
            // portfolio correlation heat. PortfolioHeatAI's whole stated purpose is
            // "you may think you have 5 positions but really you have one bet — throttle
            // new entries", and it publishes newEntryPenalty exactly for that. It had
            // zero callers. Convert it to a score-floor delta so adding the Nth
            // correlated position costs conviction: penalty 0.2 → +4, 0.5 → +10,
            // 0.9 → +18. The 6853 recalculate() fix means this is 0.0 for a diversified
            // or small book, so ordinary throughput is untouched.
            val heatDelta6853 = try {
                com.lifecyclebot.v4.meta.PortfolioHeatAI.getNewEntryPenalty()
                    .coerceIn(0.0, 1.0) * 20.0
            } catch (_: Throwable) { 0.0 }
            val effectiveFloor6830 = 22.0 + qualityDelta6830 + pressureDelta6830 + heatDelta6853
            // V5.0.6847 §BASE_CONFIDENCE_FLOOR_WAS_A_NO_OP — the guard used to read
            // `effectiveFloor6830 > 22.0 && confidence < effectiveFloor6830`, so the
            // 22.0 base was only ever applied when one of the three deltas happened to
            // raise it. With all deltas at 0 — the common case, e.g. BLUECHIP has no
            // LaneExpectancyDamper entry so its delta is 0, and SelectionQualityAuthority
            // returns 0 for a lane it has no terminal rows for — the floor evaluated to
            // exactly 22.0, `22.0 > 22.0` was false, and the block never ran. A candidate
            // at confidence 0 was admitted by a gate whose whole purpose is a confidence
            // floor.
            // Operator snapshot 5.0.6846 shows the consequence directly:
            //   DEC/FDG/BUY USYC  score=0 conf=0 BUY
            //   DEC/FDG/BUY USDTB score=0 conf=0 BUY
            //   AATE_POLICY action=BUY pWin=0.52 EV=-5.0
            // against WR 1.0% (1W/104L), a 92-trade loss streak and PF 0.08.
            // The base floor now actually binds. Still CONFIDENCE-level (recoverable)
            // and still honours canBypassConfidenceFloors, so probe/exploration paths
            // are unaffected.
            // V5.0.8606 — the floor is 22 plus deltas raised by the lane's rolling win rate and book heat: a second, loss-streak
            // opinion on a candidate CandidateAdmission8136 already ADMITTED (the paper book's decision). 19:23 dump: SHITCOIN
            // admitted coins at native 19-31 refused against a lifted floor of 42 (56). A LIVE admit is not re-judged here.
            val liveAdmitted8606 = mode == TradeMode.LIVE && candidateAdmission8136?.admitted == true
            if (confidence < effectiveFloor6830 && !canBypassConfidenceFloors && !liveAdmitted8606) {
                blockReason = "SELECTION_QUALITY_FLOOR_6830 lane=$laneKeyForFloor6830 " +
                    "conf=${confidence.toInt()}% floor=${"%.1f".format(effectiveFloor6830)} " +
                    "qDelta=${"%.1f".format(qualityDelta6830)} pDelta=${"%.1f".format(pressureDelta6830)} " +
                    "hDelta=${"%.1f".format(heatDelta6853)} " +
                    "heat=${"%.2f".format(com.lifecyclebot.v4.meta.PortfolioHeatAI.getPortfolioHeat())} " +
                    "laneMult=${"%.2f".format(com.lifecyclebot.engine.LaneExpectancyDamper.sizeMultiplier(laneKeyForFloor6830))} " +
                    "wr=${"%.1f".format(com.lifecyclebot.engine.truth.SelectionQualityAuthority6829.rollingWr(laneKeyForFloor6830))} " +
                    "open=${com.lifecyclebot.engine.truth.InventoryPressureGovernor6829.openPositions(mode.name)}"
                blockLevel = BlockLevel.CONFIDENCE
                tags.add("selection_quality_floor_6830")
                checks.add(GateCheck("selection_quality_floor_6830", false,
                    "quality/pressure raised floor to ${"%.1f".format(effectiveFloor6830)} vs confidence ${confidence.toInt()}%"))
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SELECTION_QUALITY_FLOOR_BLOCKED_6830")
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                        "SELECTION_QUALITY_FLOOR_BLOCKED_6830_${laneKeyForFloor6830.take(24)}"
                    )
                } catch (_: Throwable) {}
            }
            // V5.0.6830 §INVENTORY_PRESSURE_HARD_INTAKE_BLOCK — CRITICAL
            //   pressure (>= 55 open positions) hard-defers new intake.
            //   Recoverable: this is CONFIDENCE-level, so as soon as
            //   positions start closing the block clears automatically.
            if (blockReason == null) {
                val liveOpen7432 = com.lifecyclebot.engine.truth.InventoryPressureGovernor6829.openPositions(mode.name)
                val hardBlock6830 =
                    com.lifecyclebot.engine.truth.InventoryPressureGovernor6829.blockNewIntake(mode.name)
                if (mode == TradeMode.LIVE && liveOpen7432 == 0) try {
                    val paperOpen7432 = com.lifecyclebot.engine.truth.InventoryPressureGovernor6829.openPositions("PAPER")
                    if (paperOpen7432 > 0) PipelineHealthCollector.labelInc("FDG_INVENTORY_PRESSURE_FALSE_PAPER_CONTAMINATION_PREVENTED_7432")
                } catch (_: Throwable) {}
                if (hardBlock6830 && !canBypassConfidenceFloors) {
                    if (mode == TradeMode.LIVE) try {
                        PipelineHealthCollector.labelInc("FDG_INVENTORY_PRESSURE_TRUE_BLOCK_7432")
                        val paperOpen7432 = com.lifecyclebot.engine.truth.InventoryPressureGovernor6829.openPositions("PAPER")
                        ForensicLogger.lifecycle("FDG_INVENTORY_PRESSURE_TRUE_BLOCK_7432",
                            "canonicalLiveOpen=$liveOpen7432 canonicalPaperOpen=$paperOpen7432 " +
                            "allModeOpen=${liveOpen7432 + paperOpen7432} consumerName=FinalDecisionGate " +
                            "consumerObservedOpen=$liveOpen7432 authoritySource=CanonicalPositionAuthority/LIVE " +
                            "candidateRequestedSol=$proposedSizeSol candidateExecutableSol=not_sized_yet " +
                            "livePending=unavailable liveClosing=unavailable liveWalletSol=unavailable liveExposureSol=unavailable")
                    } catch (_: Throwable) {}
                    blockReason = "INVENTORY_PRESSURE_CRITICAL_6830 " +
                        "mode=${mode.name} canonicalOpen=$liveOpen7432 " +
                        "pressure=CRITICAL action=defer_new_intake_until_exit_recycles"
                    blockLevel = BlockLevel.CONFIDENCE
                    tags.add("inventory_pressure_critical_6830")
                    checks.add(GateCheck("inventory_pressure_critical_6830", false,
                        "CRITICAL open-position pressure — deferring new intake"))
                }
            }
        }

        if (confidence < 27.0 && isCGrade && !canBypassConfidenceFloors) {
            // V5.0.4099 — gate→size: convert C_GRADE_CONFIDENCE_FLOOR_27%
            // from HARD_KILL to soft-shape. Trade is allowed but the
            // SmartSizer applies a 0.65× sizing multiplier downstream
            // (see LiveSizingProfile.consumeGateSoftShape). Hard safety
            // failures (LP/rug/route) stay hard-blocked — they don't
            // route through this path.
            if (LiveSizingProfile.cGradeAction == LiveSizingProfile.GateAction.SIZE_ONLY) {
                ErrorLogger.info(
                    "FDG",
                    "🪄 C_GRADE→SIZE_ONLY: ${ts.symbol} conf=${confidence.toInt()}% q=${candidate.setupQuality} → ×0.65"
                )
                LiveSizingProfile.markGateSoftShape(ts.mint, "C_GRADE_CONFIDENCE_FLOOR_27%")
                try { PipelineHealthCollector.labelInc("C_GRADE_SOFT_ALLOW") } catch (_: Throwable) { }
                // fall through — let the rest of the FDG continue evaluating
            } else {
                // V5.0.4162 — C-grade confidence is size-only. This branch used
                // to hard-kill even though the sibling branch above explicitly says
                // C_GRADE→SIZE_ONLY. Keep volume/sample flow; hard safety remains
                // downstream in rug/LP/route/executor gates.
                ErrorLogger.info("FDG", "🟡 C_GRADE_CONFIDENCE_SOFT: ${ts.symbol} | conf=${confidence.toInt()}% + quality=${candidate.setupQuality} | soft-size, continue")
                tags.add("c_grade_confidence_soft")
                try {
                    LiveSizingProfile.markGateSoftShape(ts.mint, "C_GRADE_CONFIDENCE_FLOOR_27%")
                    PipelineHealthCollector.labelInc("C_GRADE_CONFIDENCE_SOFT_4162")
                } catch (_: Throwable) {}
            }
        }

        // V5.8: In paper mode, bypass AI_DEGRADED confidence floor.
        // Degraded AI means we need MORE learning data, not less. Paper trades with low
        // confidence when AI is degraded are precisely the training signal needed to recover.
        // V5.6.28f: Apply same rule to LIVE - unified learning
        // V5.9.616 — graduated floor:
        //   - <1000 trades: floor never engages (canBypassConfidenceFloors above
        //     handles this). Defensive belt-and-braces here.
        //   - 1000-3000 trades (learning phase): 22% floor — still loose.
        //   - 3000+ trades: 32% floor — original rule.
        val aiDegradedFloor = if (totalSettled < 3000) 22.0 else 32.0
        if (confidence < aiDegradedFloor && earlyAIDegraded && !canBypassConfidenceFloors) {
            preFdgNonSafetySizeMult4297 *= 0.45
            tags.add("ai_degraded_confidence_soft_shape_4297")
            checks.add(GateCheck("ai_degraded_conf_floor", true, "Degraded AI conf ${confidence.toInt()}% < ${aiDegradedFloor.toInt()}% → 0.45x probe, not hard block"))
            ErrorLogger.info("FDG", "🧠 AI_DEGRADED_SOFT_PROBE_4297: ${ts.symbol} | conf=${confidence.toInt()}% floor=${aiDegradedFloor.toInt()}% size×0.45 no_hard_block=true")
        }

        val toxicPatternFlags = mutableListOf<String>()
        if (isCGrade) toxicPatternFlags.add("quality_C")
        // V5.9.343 — CLASSIC: conf<20 (walk-back for trading-from-start).
        // MODERN: conf<28 (V5.9.266).
        val toxicConfThreshold = if (classicMode) 20.0 else 28.0
        if (confidence < toxicConfThreshold) toxicPatternFlags.add("conf<${toxicConfThreshold.toInt()}")
        // V5.9.63: was memory<=-8 — combined with quality_C + AI_degraded
        // (which is the default state in paper for any fresh meme) this
        // formed a 3-flag HARD_KILL too easily. Tightened to <=-14 so
        // only genuinely burned tokens contribute this flag.
        if (earlyMemoryScore <= -14) toxicPatternFlags.add("memory<=-14")
        if (earlyAIDegraded) toxicPatternFlags.add("AI_degraded")

        // V5.9.63: require 4 of 4 flags to HARD_KILL (was 3 of 4).
        // With 3 you were killing every C-grade fresh launch with any
        // mildly-negative memory — choking volume exactly the user
        // complained about. At 4/4 it's genuinely toxic: C-grade AND
        // low confidence AND deeply negative memory AND AI degraded.
        if (toxicPatternFlags.size >= 4 && !canBypassConfidenceFloors) {
            preFdgNonSafetySizeMult4297 *= 0.25
            tags.add("toxic_pattern_soft_shape_4297")
            tags.addAll(toxicPatternFlags.map { "tox_$it" })
            checks.add(GateCheck("toxic_pattern", true, "Kris 4-flag toxicity (${toxicPatternFlags.joinToString(",")}) → 0.25x probe, true safety still hard-blocks"))
            ErrorLogger.info("FDG", "☣️ TOXIC_PATTERN_SOFT_PROBE_4297: ${ts.symbol} | flags=${toxicPatternFlags.joinToString(",")} size×0.25 no_hard_block=true")
        } else if (toxicPatternFlags.size >= 4 && canBypassConfidenceFloors) {
            ErrorLogger.info("FDG", "🎓 BOOTSTRAP_OVERRIDE: ${ts.symbol} | Bypassing toxic pattern check for learning (flags=${toxicPatternFlags.joinToString(",")})")
            tags.add("bootstrap_toxic_bypass")
        }

        val WATCHLIST_FLOOR_RAW = FluidLearningAI.getWatchlistFloor()
        // V5.0.8606 §ONE_LIQUIDITY_FLOOR_PER_RUNNER_LANE — the launch / runner lanes (SHITCOIN, EXPRESS, PROJECT_SNIPER,
        // MANIPULATED, MOONSHOT) already refused on their own lane floor (LaneAgeLiquidityTruth8140) above the live exit-safe
        // floor. FDG then added its own LIVE-only walls on top — the $8k weak-WR watchlist lift, MOONSHOT's flat $3k
        // execution floor, the $300 -> $10k learning lerp — which the paper book passes straight through (19:23 dump:
        // LIQUIDITY_BELOW_EXECUTION_FLOOR 46 + LIQUIDITY_BELOW_WATCHLIST_FLOOR 32 admitted meme entries; the labelled data
        // shows those lanes' sub-$2k coins richer in runners). For a runner lane FDG's floor is the exit-safe hard floor.
        val runnerLane8606 = (specialistLane?.trim()?.uppercase() ?: tradingModeTag?.name.orEmpty()) in LaneAgeLiquidityTruth8140.CURVE_FLOOR_LANES_8319
        // V5.0.4179 — F5: LIQUIDITY FLOOR LIFT when WR < 30%.
        // Field journal showed catastrophic exit slippage on $1.6K-$7K liq
        // tokens. While the bot is below its WR floor, gate harder at $8K
        // minimum for STANDARD/MOONSHOT so the candidates that pass can
        // actually be exited cleanly when SL fires. Auto-restores when WR
        // recovers (the floor will return to FluidLearningAI's normal lerp).
        //
        // V5.0.4182 — LANE-AWARE LIFT (operator V5.0.4181 dump: FDG
        // allow/block = 0/29, with 22/29 blocks tagged
        // LIQUIDITY_BELOW_WATCHLIST_FLOOR — the $8K WR-weak lift was
        // choking 76% of FDG decisions because the pump.fun firehose
        // arrives in the $2-5K band). SHITCOIN already has its own
        // EXECUTION_FLOOR lerp ($500-$1.5K) which is appropriate for the
        // bonding-curve universe it scans; lifting the watchlist floor
        // on top of it is a redundant double-gate that brought the bot
        // to a standstill. Keep the lift for STANDARD/MOONSHOT/BLUECHIP
        // (where catastrophic slippage IS the dominant risk) but DO NOT
        // lift for SHITCOIN — its own lane gate suffices.
        // superseded by V5.0.9727 (R194) — the $8,000 lift above (live win rate under 30 % on 40+ closes, waived for a coin whose NAME
        // resembled past winners) made the bot's record on other coins the depth this coin needed. The floor is the coin's own;
        // whether its pool can pay out THIS stake is measured by the depth, minimum-proceeds and exit-quote checks.
        val WATCHLIST_FLOOR = if (runnerLane8606) LaneAgeLiquidityScope8140.EXIT_SAFE_HARD_FLOOR_USD_8140 else WATCHLIST_FLOOR_RAW
        // V5.9.696 — Per-trader execution floor override.
        // FluidLearningAI.getExecutionFloor() lerps $800→$10000 as learning progresses.
        // At ~35% learning it reaches ~$4480, which hard-blocks 94% of fresh pump.fun/
        // Raydium tokens (typical liq $2000-$4400) on EVERY trader — ShitCoin, Moonshot,
        // Treasury, all of them. This is catastrophic: EXEC=0, no new trades at all.
        //
        // Root cause: the lerp floor was designed for "mature" filtering but applies
        // identically to early-stage meme traders whose own scorers ALREADY gate on liq.
        // ShitCoin (V5.9.615) gates at $300 liq. Moonshot gates at $2000 (bootstrap).
        // FDG double-gating at $4480 above their own floors makes the whole system sterile.
        //
        // V5.9.722: Tighten FDG liquidity floor for meme traders.
        // Previous $1,500 flat floor was below the ShitCoin own-scorer's $2,000 mature floor,
        // meaning FDG never actually filtered anything above the baseline and let in
        // pump.fun bonding-curve tokens ($2,267-$3,086 liq) with zero real exit depth.
        //
        // ShitCoin: lerp $2,000 (bootstrap) → $5,000 (mature, 3000+ trades).
        //   Own scorer already gates $300→$2,000 — FDG sits ABOVE it as a quality gate.
        //   At 0 trades: FDG = $2,000 (same as ShitCoin's own mature floor, no regression).
        //   At 3000 trades: FDG = $5,000 (forces post-bonding-curve quality setups).
        // Moonshot: $3,000 flat.
        //   Own scorer gates $2,000 (bootstrap) / $15,000 (mature).
        //   FDG at $3,000 adds a middle-tier quality bar without sterility.
        val EXECUTION_FLOOR = if (runnerLane8606) LaneAgeLiquidityScope8140.EXIT_SAFE_HARD_FLOOR_USD_8140 else when (tradingModeTag) {
            ModeSpecificGates.TradingModeTag.SHITCOIN ->
                // V5.9.788 — operator dump (build 2726): lerp(1500,4000) was
                // blocking 98.8% of all FDG decisions (4883/4940 blocks) because
                // the dominant pump.fun bonding-curve intake stream consistently
                // arrives in the $2,100-$2,200 liquidity band. With learningProgress
                // anywhere above ~25%, the floor lifted above $2,125 and rejected
                // every single fresh meme candidate. The original V5.9.727 tighten
                // was designed for the SHITCOIN's own scorer ($2K bootstrap floor),
                // but FDG was set ABOVE that — defeating the meme trader by design.
                //
                // V5.9.802 — operator audit (build 5.0.2742 snapshot): 97% of FDG
                // blocks are still LIQUIDITY_BELOW_EXECUTION_FLOOR even on
                // V5.9.801. Root cause: V5.9.793 swapped lastLiquidityUsd for
                // LiquidityClassifier.exitCapacityUsd which returns 0.0 for any
                // pump.fun bonding-curve token (no confirmed Raydium/Jupiter
                // pool). Combined with lerp(1000, 2500) — even floor=$1000 is
                // unreachable when exitCapacityUsd=0. Lower the floor band to
                // lerp(500, 1500) so the SHITCOIN lane can take learning
                // samples on the universe it's actually scanning. Live safety
                // still enforced via WATCHLIST_FLOOR + rugcheck + safety gates.
                lerp(500.0, 1_500.0, learningProgress)
            ModeSpecificGates.TradingModeTag.MOONSHOT ->
                3_000.0                                      // own scorer already gates $2k/$15k; add middle bar
            else -> FluidLearningAI.getExecutionFloor()     // Lerp floor for proven-token traders
        }

        // V5.9.793 — operator audit Item 5: FDG / live executor MUST gate
        // on exitCapacityUsd (the confirmed-pool subset), not on the raw
        // lastLiquidityUsd which conflates pump.fun BC estimates with
        // executable liquidity. A token priced solely off a pump.fun
        // bonding-curve quote with no Jupiter/Raydium/DexScreener pool
        // returns 0.0 here — so it can NEVER pass the execution floor
        // until a real pool is observed. Watchlist floor still uses
        // lastLiquidityUsd because discovery rules are deliberately
        // looser than execution rules.
        //
        // V5.9.802 — operator audit Fix (a): the V5.9.793 strict BC-only
        // exclusion is killing 97% of FDG decisions because the SHITCOIN
        // lane's entire universe is pump.fun bonding-curve tokens. For
        // SHITCOIN bootstrap (learningProgress < 0.5) fall back to
        // lastLiquidityUsd so the lane can collect samples.
        //
        // V5.9.803 — operator dump (build 5.0.2743 / V5.9.802 installed):
        // FDG block tally still shows 639 LIQUIDITY_BELOW_EXECUTION_FLOOR
        // blocks (vs 389 WR_RECOVERY_QUALITY_FLOOR). Forensic on FDG path
        // tags showed the rejected tokens are being routed via BLUECHIP
        // and TREASURY paths first, NOT SHITCOIN — so the V5.9.802
        // SHITCOIN-only bootstrap fallback never fires for them. Operator
        // mandate: "the fdg needs to start working from trade 1".
        // Resolution: extend the BC-only bootstrap fallback to ALL FDG
        // paths during the learning bootstrap window. The canonical bus
        // still tags every outcome with bcSimOnly so WR analytics stay
        // separable. Live mode still enforces strict exitCapacityUsd
        // via the live executor's own pre-flight pool check, which is
        // separate from FDG.
        val rawExitCap = try {
            com.lifecyclebot.engine.LiquidityClassifier.exitCapacityUsd(ts)
        } catch (_: Throwable) { ts.lastLiquidityUsd }
        // V5.9.1066 — operator directive: lift bootstrap-only restriction
        // on BC-fallback. Pump.fun streams flood the intake with bonding-
        // curve-only tokens (no Raydium/Jupiter pool yet) and after
        // `learningProgress >= 0.5` they were ALL hitting
        // LIQUIDITY_BELOW_EXECUTION_FLOOR (369/395 blocks in the V5.9.1065
        // snapshot = 93%). Operator accepts the risk that some buys will
        // be on BC-only tokens — the bot's learning will self-adjust per
        // lane. Live mode still has its own pre-flight pool check in the
        // executor that's separate from FDG.
        val exitCapacityUsd = if (rawExitCap <= 0.0) {
            ts.lastLiquidityUsd
        } else {
            rawExitCap
        }
        if (ts.lastLiquidityUsd < WATCHLIST_FLOOR && !LaneAgeLiquidityTruth8140.fdgCurveFloorExempt9396(ts.mint, ts.tokenMap.migratedOrGraduated, "WATCH")) {   // V5.0.9396 — a live curve pays its own exits
            ErrorLogger.debug("FDG", "🚫 LIQ_FLOOR: ${ts.symbol} | liq=\$${ts.lastLiquidityUsd.toInt()} < \$${WATCHLIST_FLOOR.toInt()} | TOO_LOW_FOR_WATCHLIST")

            return FinalDecision(
                shouldTrade = false,
                mode = mode,
                approvalClass = ApprovalClass.BLOCKED,
                quality = candidate.setupQuality,
                confidence = confidence,
                edge = EdgeVerdict.SKIP,
                blockReason = "LIQUIDITY_BELOW_WATCHLIST_FLOOR",
                blockLevel = BlockLevel.HARD,
                sizeSol = 0.0,
                tags = listOf("liq_below_watch_floor", "hard_kill"),
                mint = ts.mint,
                symbol = ts.symbol,
                approvalReason = "Liquidity \$${ts.lastLiquidityUsd.toInt()} < \$${WATCHLIST_FLOOR.toInt()} watchlist floor",
                gateChecks = listOf(GateCheck("liq_watch_floor", false, "liq < \$${WATCHLIST_FLOOR.toInt()} = not worth watching"))
            )
        }

        if (exitCapacityUsd < EXECUTION_FLOOR && !LaneAgeLiquidityTruth8140.fdgCurveFloorExempt9396(ts.mint, ts.tokenMap.migratedOrGraduated, "EXEC")) {   // V5.0.9396
            ErrorLogger.info("FDG", "👁️ LIQ_FLOOR: ${ts.symbol} | exitCap=\$${exitCapacityUsd.toInt()} (raw=\$${ts.lastLiquidityUsd.toInt()}) < \$${EXECUTION_FLOOR.toInt()} | mode=$mode")

            // V5.0.3680 — operator directive (Doctrine of Parity continued).
            // The execution-floor block was the #1 visible block in the
            // PAPER snapshot (28 / 28 INTAKE-passing tokens died here over
            // a 7400s run). Operator: "ensure there are no other duplicates
            // etc blocking trading in paper or live."
            //
            // In PAPER, convert the hard block to a DUST PROBE size penalty
            // (mirrors the V5.0.3676 LOW_CONFIDENCE fix): the bot can take
            // learning samples on low-liq tokens without polluting live
            // exit safety. In LIVE the hard block remains because the live
            // executor's own pre-flight pool check is the right place to
            // own exit-route safety — keeping FDG strict here would double-
            // block a token the live executor would already refuse.
            if (mode == TradeMode.PAPER) {
                // V5.0.3680 — defer to the downstream FDG pipeline. sizeMultiplier
                // isn't declared until line 1998 of this function, so we can't
                // pre-multiply here. Instead we let the candidate FALL THROUGH:
                // downstream confidence / narrative / momentum gates compute
                // the right paper size naturally, and low-liq tokens typically
                // also fail the LOW_CONFIDENCE threshold which already routes
                // them into the V5.0.3676 paper dust-probe path
                // (paper_low_conf_dust_probe tag). We add a forensic tag here
                // so the operator can see WHY a particular paper buy is small.
                checks.add(
                    GateCheck(
                        "liq_exec_floor",
                        true,
                        "PAPER LIQ FLOOR PASS-THROUGH: exitCap \$${exitCapacityUsd.toInt()} < \$${EXECUTION_FLOOR.toInt()} → downstream gates size it"
                    )
                )
                tags.add("paper_liq_floor_pass_through")
                ErrorLogger.info("FDG", "🔬 PAPER LIQ FLOOR PASS-THROUGH: ${ts.symbol} | exitCap=\$${exitCapacityUsd.toInt()} < \$${EXECUTION_FLOOR.toInt()} (no hard block)")
            } else {
                return FinalDecision(
                    shouldTrade = false,
                    mode = mode,
                    approvalClass = ApprovalClass.BLOCKED,
                    quality = candidate.setupQuality,
                    confidence = confidence,
                    edge = if (candidate.setupQuality in listOf("A+", "A", "B")) EdgeVerdict.WEAK else EdgeVerdict.SKIP,
                    blockReason = "LIQUIDITY_BELOW_EXECUTION_FLOOR",
                    blockLevel = BlockLevel.MODE,
                    sizeSol = 0.0,
                    tags = listOf("liq_below_exec_floor", "shadow_track", "watch_only"),
                    mint = ts.mint,
                    symbol = ts.symbol,
                    approvalReason = "Exit capacity \$${exitCapacityUsd.toInt()} < \$${EXECUTION_FLOOR.toInt()} execution floor - WATCH ONLY",
                    gateChecks = listOf(
                        GateCheck(
                            "liq_exec_floor",
                            false,
                            "exitCap \$${exitCapacityUsd.toInt()} (BC-only? ${try { com.lifecyclebot.engine.LiquidityClassifier.isBcSimOnly(ts) } catch (_: Throwable) { false }}) < \$${EXECUTION_FLOOR.toInt()} = shadow track only"
                        )
                    )
                )
            }
        }

        if (tradingModeStr.isNotBlank()) {
            // V5.9.1119 — use runtime authority, not config-only paper flag.
            // 3085 showed UI/runtime current=PAPER while circuit still emitted
            // LIQUIDITY_BELOW_FLOOR_3000. That means config.paperMode can be stale
            // on this FDG path; RuntimeModeAuthority is the source of truth.
            val circuitPaperMode = config.paperMode || try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false }
            val circuitBlockReason = ToxicModeCircuitBreaker.checkEntryAllowed(
                mode = tradingModeStr,
                source = ts.source,
                liquidityUsd = ts.lastLiquidityUsd,
                phase = ts.phase,
                memoryScore = earlyMemoryScore,
                isAIDegraded = earlyAIDegraded,
                confidence = confidence.toInt(),
                isPaperMode = circuitPaperMode
            )

            if (circuitBlockReason != null) {
                ErrorLogger.warn("FDG", "🚫 CIRCUIT_LOCAL_BLOCK: ${ts.symbol} | mode=$tradingModeStr | $circuitBlockReason")
                // V5.9.1133 — local FDG/ToxicMode blocks must not masquerade as
                // global execution state. 3100 showed one SHITCOIN low-liq token
                // rendering the whole snapshot as CIRCUIT_BREAKER even though
                // RuntimeDoctor no longer disables lanes and ToxicMode no longer
                // global-pauses liquidity floors. Only ToxicModeCircuitBreaker's
                // active EntryPause path may emit EXECUTION_STATE_BLOCKED.
                val globalPause = try { ToxicModeCircuitBreaker.currentEntryPause() } catch (_: Throwable) { null }
                if (globalPause?.active == true) {
                    try { ToxicModeCircuitBreaker.emitExecutionStateBlockedIfDue(ts.symbol, "FinalDecisionGate") } catch (_: Throwable) {}
                } else {
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "FDG_LOCAL_BLOCK",
                            "mode=$tradingModeStr symbol=${ts.symbol} reason=$circuitBlockReason"
                        )
                    } catch (_: Throwable) {}
                }

                // V5.9.1564 — PAPER bootstrap must not hard-veto ToxicMode local
                // blocks (low-liq/phase/source/memory). The snapshot showed 6h
                // runtime with FDG/CIRCUIT_BREAKER dominating while current=PAPER.
                // In paper, local ToxicMode risk is labelled telemetry so the bot
                // keeps producing samples; only true global emergency pause blocks.
                val liveLocalModeFreeze = !circuitPaperMode && globalPause?.active != true &&
                    !circuitBlockReason.contains("EMERGENCY_STOP", ignoreCase = true) &&
                    (circuitBlockReason.contains("MODE_FROZEN", ignoreCase = true) ||
                        circuitBlockReason.contains("LOCAL", ignoreCase = true))
                if ((circuitPaperMode || liveLocalModeFreeze) && globalPause?.active != true && !circuitBlockReason.contains("EMERGENCY_STOP", ignoreCase = true)) {
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            if (circuitPaperMode) "PAPER_CIRCUIT_SOFT_ALLOW" else "LIVE_CIRCUIT_SOFT_ALLOW",
                            "mode=$tradingModeStr symbol=${ts.symbol} reason=$circuitBlockReason"
                        )
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (circuitPaperMode) "PAPER_CIRCUIT_SOFT_ALLOW" else "LIVE_CIRCUIT_SOFT_ALLOW")
                    } catch (_: Throwable) {}
                } else if (LiveSizingProfile.circuitBreakerAction == LiveSizingProfile.GateAction.SIZE_ONLY &&
                           !circuitBlockReason.contains("EMERGENCY_STOP", ignoreCase = true)) {
                    // V5.0.4099 — gate→size: convert CIRCUIT_BREAKER from HARD_KILL
                    // to soft-shape (×0.55) for non-emergency cases. Emergency stop
                    // still hard-blocks (see else branch below).
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "CIRCUIT_SOFT_SHAPE",
                            "symbol=${ts.symbol} reason=$circuitBlockReason action=SIZE_ONLY mult=0.55"
                        )
                        ErrorLogger.info(
                            "FDG",
                            "🪄 CIRCUIT→SIZE_ONLY: ${ts.symbol} reason=$circuitBlockReason → ×0.55"
                        )
                        LiveSizingProfile.markGateSoftShape(ts.mint, "CIRCUIT_BREAKER")
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CIRCUIT_SOFT_SHAPE")
                    } catch (_: Throwable) { }
                    // fall through
                } else {
                    return FinalDecision(
                    shouldTrade = false,
                    mode = mode,
                    approvalClass = ApprovalClass.BLOCKED,
                    quality = candidate.setupQuality,
                    confidence = confidence,
                    edge = EdgeVerdict.SKIP,
                    blockReason = "CIRCUIT_BREAKER: $circuitBlockReason",
                    blockLevel = BlockLevel.HARD,
                    sizeSol = 0.0,
                    tags = listOf("circuit_breaker", "mode_blocked"),
                    mint = ts.mint,
                    symbol = ts.symbol,
                    approvalReason = "ToxicModeCircuitBreaker: $circuitBlockReason",
                    gateChecks = listOf(GateCheck("circuit_breaker", false, circuitBlockReason))
                    )
                }
            }
        }

        val adjusted = learningThresholds9881(brain, canonicalDecisive, canonicalWr, tradingModeTag)

        // V5.9.47: all three thresholds now route through ModeLeniency so
        // proven-edge live runs inherit paper leniency.
        val lenient = ModeLeniency.useLenientGates(config.paperMode)

        val rugcheckThreshold = if (lenient) {
            // V5.9.1214 — paper must learn the ugly low-RC moonshots too.
            // Operator example: SANDBOX rode 15k → 4M with RC score 6. If paper
            // hard-blocks 2..10, it never sees that edge and cannot transition
            // intelligently to live. TokenSafetyChecker already applies soft
            // penalties for low RC; in PAPER only confirmed score 0 is fatal.
            0
        } else {
            // V5.9.495n — operator: "live gate needs to come down to rc 1
            // and $2000". Lower bound dropped from 3 → 0 so the FDG
            // rugcheck gate matches the new TradeAuthorizer floor (only
            // RC=0 confirmed-rug blocks). Upper cap unchanged at 15.
            val baseThreshold = (brain?.learnedRugcheckThreshold ?: 1).coerceIn(0, 10)
            (baseThreshold * modeMultipliers.rugcheckMultiplier).toInt().coerceIn(0, 15)
        }

        // V5.9.175 — paper floor lowered from 30 to 10 because the user
        // directive is "admit everything above D+" — 30% buy-pressure was
        // blocking fresh launches that often start at 20-28% before their
        // first wave of buyers arrives. The fluid size multiplier + FDG
        // confidence floor handle weak setups downstream, so this gate no
        // longer needs to be the hard cliff.
        // V5.9.718 — floor raised from 10.0 → 30.0 in lenient/paper mode.
        // Previously, bootstrap paper trades could enter on 10% buy pressure (90% sell).
        // That's a token in free-fall. 30% is the minimum signal of actual buying interest.
        // This is the clearest single predictor of meme trade outcome: is anyone buying?
        val buyPressureThreshold = if (lenient) {
            (adjusted.buyPressureMin * modeMultipliers.entryScoreMultiplier * 0.8).coerceAtLeast(30.0)
        } else {
            adjusted.buyPressureMin * modeMultipliers.entryScoreMultiplier
        }

        val topHolderThreshold = if (lenient) {
            // V5.9.175 — paper cap raised from 55 → 75 so we don't block dev
            // wallets that are about to distribute. Live stays strict.
            (adjusted.topHolderMax / modeMultipliers.rugcheckMultiplier * 1.1).coerceAtMost(75.0)
        } else {
            adjusted.topHolderMax / modeMultipliers.rugcheckMultiplier
        }

        // Keep the original safety envelope. Soft edge checks cannot tighten with unrelated closes.
        val currentAdjusted = if (memeOnly) adjusted.copy(progress = 0.0, edgeMinBuyPressure = 38.0,
            edgeMinLiquidity = 1500.0, edgeMinScore = 20.0) else adjusted

        if (ReentryGuard.isBlocked(ts.mint)) {
            val lockoutInfo = ReentryGuard.formatLockout(ts.mint)
            blockReason = "HARD_BLOCK_REENTRY_GUARD: $lockoutInfo"
            blockLevel = BlockLevel.HARD
            checks.add(GateCheck("reentry_guard", false, lockoutInfo))
        } else {
            checks.add(GateCheck("reentry_guard", true, null))
        }

        checks.add(GateCheck("proposal_dedupe", true, "checked early in BotService"))

        if (ts.lastLiquidityUsd <= 0) {
            blockReason = "HARD_BLOCK_ZERO_LIQUIDITY"
            blockLevel = BlockLevel.HARD
            checks.add(GateCheck("liquidity", false, "liq=${ts.lastLiquidityUsd}"))
        } else {
            checks.add(GateCheck("liquidity", true, null))
        }

        val rugcheckScore = ts.safety.rugcheckScore
        val rugcheckStatus = ts.safety.rugcheckStatus
        val rugcheckTimeoutPenalty = ts.safety.rugcheckTimeoutPenalty

        val rugcheckBlock = when {
            // V5.9.689 — score=1 is the RC_PENDING sentinel value returned by the
            // rugcheck API before verification completes. SafetyChecker sets
            // rugcheckStatus="CONFIRMED" when the API responds (even score=1),
            // so FDG was treating it as a confirmed low score and hard-blocking.
            // V5.9.1585 — score=1 is RC_PENDING, not confirmed danger. Live must
            // treat it as a penalty/probe-size condition, not HARD_BLOCK_RUGCHECK_1.
            // Confirmed rug score 0 remains fatal; confirmed low scores 2..threshold
            // remain strict in LIVE. This mirrors FatalRiskChecker/ExecutableOpenGate.
            config.paperMode && rugcheckScore < 0 -> {
                tags.add("missing_rc_paper_learn")
                false
            }
            rugcheckStatus == "CONFIRMED" && config.paperMode && rugcheckScore == 0 -> true
            rugcheckStatus == "CONFIRMED" && config.paperMode && rugcheckScore in 1..10 -> {
                tags.add("low_rc_paper_learn")
                false
            }
            rugcheckStatus == "CONFIRMED" && rugcheckScore == 1 -> {
                tags.add(if (config.paperMode) "rc_pending_paper_learn" else "rc_pending_live_probe")
                false
            }
            rugcheckStatus == "CONFIRMED" && rugcheckScore == 0 -> true
            rugcheckStatus == "CONFIRMED" && rugcheckScore in 2..rugcheckThreshold -> {
                tags.add("low_rc_penalty_only")
                false
            }
            rugcheckStatus == "CONFIRMED" && rugcheckScore > rugcheckThreshold -> false
            rugcheckStatus == "TIMEOUT" && config.paperMode -> {
                tags.add("rugcheck_timeout")
                false
            }
            (rugcheckStatus == "TIMEOUT" || rugcheckStatus == "PENDING_REVIEW") && !config.paperMode -> {
                // V5.0.4167 — RUGCHECK FALLBACK RELAX (volume restore).
                // Operator dump on V5.0.4166 showed 168 buys hard-blocked by
                // the rugcheck timeout/pending-review fallback gate while
                // Birdeye CU was 100% exhausted (150050/150000). The
                // rugcheck timeout is largely caused by our OWN exhausted
                // data budget — not by a token being suspicious. Requiring
                // 3-of-3 fallback signals when the data layer itself is
                // dark is brittle and was the dominant choke after the
                // V5.0.4165 lease-window fix.
                //
                // Change: weighted 2-of-3 admission with a lower liquidity
                // floor that mirrors the global $2.5K hard floor + safety
                // margin. Press AND liquidity are the two highest-signal
                // indicators; volume becomes a tie-breaker. We keep the
                // gate strict enough that an obviously-illiquid or
                // unsupported token still blocks.
                //
                // V5.0.4185 — OPERATOR P0 RUGCHECK UNCHOKE.
                // V5.0.4184 dump: 29 BUYs in first minute then DEAD silent.
                // 110/119 (92%) of FDG blocks were RUGCHECK_PENDING_REVIEW_WEAK_
                // because (a) hasGoodLiquidity required >=$5K but the pump.fun
                // firehose lives at $2-5K, and (b) Birdeye at 90.9% CU /
                // sr=19% causes rugcheck to keep timing out, so the data
                // layer was dark for nearly EVERY new mint. Three fixes:
                //   1) Lower liquidity bar to $2.5K (matches FDG's existing
                //      LIQUIDITY_BELOW_WATCHLIST hard floor + lane bars).
                //   2) Lower press bar to >=45 (was 60) — fresh pump.fun
                //      tokens rarely show press>=60 in their first minute.
                //   3) Allow 1-of-3 admission when EITHER signal is
                //      individually strong (press>=70 OR liq>=$10K) —
                //      preserves the "obviously thin/dead = block" rule
                //      while admitting tokens with one decisive signal.
                val hasStrongBuyers = ts.meta.pressScore >= 45.0
                val hasGoodLiquidity = ts.lastLiquidityUsd >= 2_500.0
                val hasGoodVolume = (ts.history.lastOrNull()?.volumeH1 ?: 0.0) >= 1_000.0
                val signalsMet = listOf(hasStrongBuyers, hasGoodLiquidity, hasGoodVolume).count { it }
                // V5.0.4185 — single-strong-signal admission. Allows pump.fun
                // tokens with strong press OR strong liq to slip through even
                // when rugcheck data is dark (Birdeye throttled).
                val hasSingleStrong = ts.meta.pressScore >= 70.0 || ts.lastLiquidityUsd >= 10_000.0
                // Hard fail only if BOTH press AND liquidity are weak —
                // those are the two non-substitutable signals. Otherwise,
                // 2-of-3 (or 1-of-3 with single strong) admits as probe.
                val criticalBothWeak = !hasStrongBuyers && !hasGoodLiquidity
                val weakFallback = criticalBothWeak || (signalsMet < 2 && !hasSingleStrong)

                if (!weakFallback) {
                    ErrorLogger.info(
                        "FDG",
                        "Rugcheck $rugcheckStatus for ${ts.symbol}, allowing as PROBE (relaxed 4185 fallback): buy%=${ts.meta.pressScore.toInt()} liq=\$${ts.lastLiquidityUsd.toInt()} vol=\$${(ts.history.lastOrNull()?.volumeH1 ?: 0.0).toInt()} signals=$signalsMet/3 singleStrong=$hasSingleStrong"
                    )
                    tags.add("rugcheck_timeout_fallback")
                } else {
                    // V5.0.4190 — pending/timeout rugcheck is a penalty/size-shape,
                    // not a hard veto. Confirmed rug score 0 remains fatal above;
                    // true non-exitable liquidity is handled by the liquidity floor below.
                    ErrorLogger.info(
                        "FDG",
                        "Rugcheck $rugcheckStatus WEAK_FALLBACK_SOFT for ${ts.symbol}: buy%=${ts.meta.pressScore.toInt()} liq=\$${ts.lastLiquidityUsd.toInt()} vol=\$${(ts.history.lastOrNull()?.volumeH1 ?: 0.0).toInt()} signals=$signalsMet/3 critBothWeak=$criticalBothWeak action=size_shape"
                    )
                    tags.add("rugcheck_pending_weak_size_shape")
                    checks.add(GateCheck("rugcheck_pending_weak_size_shape", true, "status=$rugcheckStatus weak fallback → size-shape, not veto"))
                    try {
                        com.lifecyclebot.engine.LiveSizingProfile.markGateSoftShape(ts.mint, "RUGCHECK_PENDING_WEAK_SIZE_SHAPE_4190")
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_RUGCHECK_PENDING_WEAK_SIZE_SHAPED_4190")
                    } catch (_: Throwable) {}
                }
                false
            }
            else -> {
                tags.add("rugcheck_unknown_penalty_only")
                false
            }
        }

        if (blockReason == null && rugcheckBlock) {
            val blockReasonDetail = when (rugcheckStatus) {
                "TIMEOUT", "PENDING_REVIEW" -> "HARD_BLOCK_RUGCHECK_${rugcheckStatus}_WEAK_FALLBACK"
                else -> "HARD_BLOCK_RUGCHECK_$rugcheckScore"
            }
            blockReason = blockReasonDetail
            // V5.0.4178 — operator directive: V5.0.4177's HARD→SIZE downgrade
            // was the WRONG philosophy. SIZE block created dust-sized probe
            // trades on slow-rugcheck tokens. Operator: "they become dust
            // sized trades!!!". Restored HARD block.
            blockLevel = BlockLevel.HARD

            val checkReason = when (rugcheckStatus) {
                "TIMEOUT", "PENDING_REVIEW" ->
                    "status=$rugcheckStatus, weak fallback: buy%=${ts.meta.pressScore.toInt()} liq=\$${ts.lastLiquidityUsd.toInt()}"
                else ->
                    "score=$rugcheckScore <= $rugcheckThreshold"
            }
            checks.add(GateCheck("rugcheck", false, checkReason))
            tags.add("low_rugcheck")
        } else if (blockReason == null) {
            if (rugcheckStatus == "CONFIRMED" && rugcheckScore == 1) {
                tags.add("rugcheck_pending_size_cap")
                checks.add(GateCheck("rugcheck_pending_penalty", true, "RC_PENDING score=1 → penalty/probe size"))
            }
            val passReason = when (rugcheckStatus) {
                "TIMEOUT" ->
                    "status=TIMEOUT (paper: penalty=$rugcheckTimeoutPenalty applied, allowed for learning)"
                "PENDING_REVIEW" ->
                    "status=PENDING_REVIEW, strong fallback (buy%=${ts.meta.pressScore.toInt()} liq=\$${ts.lastLiquidityUsd.toInt()})"
                "CONFIRMED" ->
                    "score=$rugcheckScore > $rugcheckThreshold"
                else -> null
            }
            checks.add(GateCheck("rugcheck", true, passReason))
        }

        if (blockReason == null && ts.meta.pressScore < buyPressureThreshold) {
            blockReason = "HARD_BLOCK_SELL_PRESSURE_${ts.meta.pressScore.toInt()}%"
            blockLevel = BlockLevel.HARD
            checks.add(GateCheck("buy_pressure", false, "buy%=${ts.meta.pressScore.toInt()} < $buyPressureThreshold"))
            tags.add("sell_pressure")
        } else if (blockReason == null) {
            checks.add(GateCheck("buy_pressure", true, null))
        }

        if (blockReason == null && ts.safety.topHolderPct > topHolderThreshold && !PreTradeHardGate.curveTop10Moot9358(ts.mint)) {   // V5.0.9358
            blockReason = "HARD_BLOCK_TOP_HOLDER_${ts.safety.topHolderPct.toInt()}%"
            blockLevel = BlockLevel.HARD
            checks.add(GateCheck("top_holder", false, "holder=${ts.safety.topHolderPct.toInt()}% > $topHolderThreshold"))
            tags.add("whale_control")
        } else if (blockReason == null) {
            checks.add(GateCheck("top_holder", true, null))
        }

        if (blockReason == null && ts.safety.hardBlockReasons.isNotEmpty()) {
            blockReason = "HARD_BLOCK_SAFETY_${ts.safety.hardBlockReasons.first().take(30)}"
            blockLevel = BlockLevel.HARD
            checks.add(GateCheck("safety_block", false, ts.safety.hardBlockReasons.joinToString(", ")))
            tags.add("safety_blocked")
        } else if (blockReason == null) {
            checks.add(GateCheck("safety_block", true, null))
        }

        // SAFETY BLOCK: Freeze authority = dev can freeze your tokens and drain your position.
        // This is a genuine rug vector. ALWAYS hard block in live mode regardless of edge.
        // V5.9.291: restored to unconditional live hard block.
        if (blockReason == null && !config.paperMode && ts.safety.freezeAuthorityDisabled == false) {
            blockReason = "HARD_BLOCK_FREEZE_AUTHORITY"
            blockLevel = BlockLevel.HARD
            checks.add(GateCheck("freeze_auth", false, "freezeAuth=enabled (live mode — rug vector)"))
            tags.add("freeze_auth")
        } else if (blockReason == null && !config.paperMode && ts.safety.freezeAuthorityDisabled == null) {
            // V5.0.8271 — UNKNOWN is not a pass. 8269: FDG marked freeze_auth passed on null, presented the candidate as
            // executable, and the executor refused it terminally (FREEZE_AUTHORITY_UNVERIFIED ×3). Unknown critical
            // proof is bounded pending hydration BEFORE the candidate is executable (nonterminal by the 7868 rule).
            try { com.lifecyclebot.engine.SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_FREEZE_PROOF_PENDING_DEFER_8271") } catch (_: Throwable) {}
            blockReason = "SAFETY_FREEZE_PROOF_PENDING_DEFER_8271"
            blockLevel = BlockLevel.HARD
            checks.add(GateCheck("freeze_auth", false, "freezeAuth=UNKNOWN (live mode — hydrating, not a pass)"))
            tags.add("freeze_auth_pending")
        } else if (blockReason == null) {
            checks.add(GateCheck("freeze_auth", true, null))
        }

        // ═══════════════════════════════════════════════════════════════════════════
        // V5.0.4069 — LIVE RECOVERY ENTRY HARD BLOCKS (operator directive)
        // These are LIVE-only hard blocks that prevent execution when critical
        // entry data is missing or incomplete. Paper mode bypasses for learning.
        // ═══════════════════════════════════════════════════════════════════════════
        if (blockReason == null && !config.paperMode) {
            // V5.0.4105 — Wave E (lane unchoke): operator op-report 5.0.4102
            // shows HARD_BLOCK_TOKEN_MAP_INCOMPLETE = 24/25 FDG decisions
            // (96% of FDG live blocks). Root cause: gate required BOTH
            // pairAddress AND poolAddress, but pump.fun pre-migration tokens
            // legitimately have only the bonding curve route, and Raydium
            // fresh pools sometimes only populate poolAddress before the
            // DexScreener pair address surfaces.
            //
            // Doctrine (operator P0 patch §6): hard-block ONLY when the
            // sell/balance authority would be unsafe — i.e. when there is
            // no usable execution route at all. Accept any of:
            //   • DexScreener pair address (Raydium/Orca/migrated)
            //   • Pool address (canonical AMM pool)
            //   • Pump.fun bonding curve with pumpFunExecutable=true
            // If none of those exist → genuine no-route → keep hard block.
            val routeTruth = try { RouteTruthHydrator.hydrate(ts) } catch (_: Throwable) { RouteTruthHydrator.Result(false, "ERROR", "hydrator_failed") }
            val tm = ts.tokenMap
            val hasPair = tm.pairAddress.isNotBlank()
            val hasPool = tm.poolAddress.isNotBlank()
            val hasPumpBondingRoute = tm.pumpFunBondingCurveAddress.isNotBlank() &&
                tm.pumpFunExecutable && !tm.migratedOrGraduated
            val hasJupiterRoute = tm.jupiterQuoteOk || tm.expectedOutAmount > 0.0 || tm.dexRouteOk
            val hasProviderRouteTruth = routeTruth.hasRoute && routeTruth.source in setOf("HELIUS", "JUPITER", "DEX", "POOL", "PUMP")
            val hasAnyRoute = hasPair || hasPool || hasPumpBondingRoute || hasJupiterRoute || hasProviderRouteTruth
            if (!hasAnyRoute) {
                // V5.0.7403 — ALPHA CANNOT CREATE A ROUTE.
                // PatternGoldenGoose used to override this mechanical fact and
                // pay the executor to discover whether the token was sellable.
                // RouteTruthHydrator + pair/pool/Pump/Jupiter checks have already
                // run here. Keep the candidate hot and retry on hydration; do
                // not spend live SOL until a real route exists.
                try {
                    PipelineHealthCollector.labelInc("FDG_ROUTE_UNKNOWN_NO_ALPHA_OVERRIDE_7403")
                } catch (_: Throwable) {}
                blockReason = "WATCH_PROBATION_ROUTE_UNKNOWN"
                blockLevel = BlockLevel.CONFIDENCE
                checks.add(GateCheck(
                    "route_truth_precheck", false,
                    "watch_probation no executable route yet; retry after route hydration"
                ))
                tags.add("watch_probation_route_unknown")
            }
        }

        if (blockReason == null && !config.paperMode) {
            // V5.0.4155 — fluid gate doctrine. Report 5.0.4154 showed FDG 0/48
            // allowed because every candidate hit the static <$25K liquidity hard
            // veto. Gates start soft and tighten only after the learning/AGI stack
            // has enough live evidence; low liquidity is a size/route-risk shaper,
            // not a universal hard block. Keep only true non-exitable dust liquidity
            // <$500 as hard safety, then let LiveSizingProfile reduce exposure up to $25K.
            val liveLiq = ts.lastLiquidityUsd
            if (liveLiq in 0.000001..500.0 && !LaneAgeLiquidityTruth8140.fdgCurveFloorExempt9396(ts.mint, ts.tokenMap.migratedOrGraduated, "LIVE500")) {   // V5.0.9396
                blockReason = "HARD_BLOCK_LIQUIDITY_BELOW_500"
                blockLevel = BlockLevel.HARD
                checks.add(GateCheck("liquidity_500", false, "liq=\$${liveLiq.toInt()} < \$500 non-exitable dust"))
                tags.add("low_liquidity_non_exitable_floor")
            } else if (liveLiq in 500.0..25_000.0) {
                checks.add(GateCheck("liquidity_25k_soft", true, "liq=\$${liveLiq.toInt()} < \$25K — soft-size, not veto"))
                tags.add("low_liquidity_size_reduction")
                try {
                    com.lifecyclebot.engine.LiveSizingProfile.markGateSoftShape(ts.mint, "LOW_LIQUIDITY_SIZE_REDUCTION")
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_LOW_LIQUIDITY_SOFT_SHAPED")
                } catch (_: Throwable) {}
            }
        }

        if (blockReason == null && !config.paperMode) {
            // V5.0.4463 — fluid thin-liquidity valuation gate. Runtime 4449 showed
            // FDG top mcap/liquidity-ratio block while EXEC_GATE had 0 blocks.
            // Under the gate taxonomy, mcap/liquidity mismatch is low-liq/exit-risk
            // sizing pressure, not a true hard-safety veto. True non-exitable dust
            // liquidity (<$500), LP-unlocked/rug, and explicit safety failures remain
            // hard elsewhere; ratio risk now soft-shapes exposure and keeps lane samples flowing.
            val mcap = ts.lastMcap.takeIf { it > 0.0 }
            val liq = ts.lastLiquidityUsd.takeIf { it > 0.0 }
            val mcapLiqRatio = if (mcap != null && liq != null) mcap / liq else 0.0
            if (mcapLiqRatio > 20.0) {
                checks.add(GateCheck("mcap_liq_ratio_extreme_soft", true, "mcap/liq=${mcapLiqRatio.toInt()}x > 20x — extreme soft-size, not veto"))
                tags.add("extreme_thin_mcap_liq_size_reduction")
                try {
                    com.lifecyclebot.engine.LiveSizingProfile.markGateSoftShape(ts.mint, "MCAP_LIQ_RATIO_EXTREME_SIZE_REDUCTION_4463")
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_MCAP_LIQ_RATIO_EXTREME_SOFT_SHAPED_4463")
                } catch (_: Throwable) {}
            } else if (mcapLiqRatio > 8.0) {
                checks.add(GateCheck("mcap_liq_ratio_soft", true, "mcap/liq=${mcapLiqRatio.toInt()}x > 8x — soft-size, not veto"))
                tags.add("thin_mcap_liq_size_reduction")
                try {
                    com.lifecyclebot.engine.LiveSizingProfile.markGateSoftShape(ts.mint, "MCAP_LIQ_RATIO_SIZE_REDUCTION")
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_MCAP_LIQ_RATIO_SOFT_SHAPED")
                } catch (_: Throwable) {}
            }
        }

        if (blockReason == null && !config.paperMode) {
            // V5.0.4155 — gate taxonomy: pending/unknown is a penalty, failed is a
            // hard safety reject. The AGI deck starts broad, learns, then tightens.
            val rcStatus = ts.safety.rugcheckStatus
            if (rcStatus == "FAILED") {
                blockReason = "HARD_BLOCK_RUGCHECK_FAILED"
                blockLevel = BlockLevel.HARD
                checks.add(GateCheck("rugcheck_status", false, "status=$rcStatus (confirmed failure)"))
                tags.add("rugcheck_failed")
            } else if (rcStatus in setOf("PENDING", "UNKNOWN")) {
                checks.add(GateCheck("rugcheck_status_soft", true, "status=$rcStatus — pending/unknown penalty, not veto"))
                tags.add("rugcheck_${rcStatus.lowercase()}_penalty")
                try {
                    com.lifecyclebot.engine.LiveSizingProfile.markGateSoftShape(ts.mint, "RUGCHECK_PENDING_PENALTY")
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_RUGCHECK_PENDING_SOFT_SHAPED")
                } catch (_: Throwable) {}
            }
        }

        if (blockReason == null && !config.paperMode) {
            // Entry price / entry SOL must be known and positive
            if (ts.lastPrice <= 0.0) {
                blockReason = "HARD_BLOCK_ENTRY_PRICE_UNKNOWN"
                blockLevel = BlockLevel.HARD
                checks.add(GateCheck("entry_price", false, "lastPrice=${ts.lastPrice}"))
                tags.add("entry_price_unknown")
            }
        }

        // V5.0.8204 — base-signal verdict lives in baseSignalVerdict8203 (evaluate() is pinned by the ART method budget).
        val baseSignal8203 = baseSignalVerdict8203(candidate, tradingModeTag?.name, specialistLane, candidateAdmission8136, candidateVersion7623, blockReason, checks, tags)
        val baseSignalMismatchIgnoredForLane = baseSignal8203.second
        if (baseSignal8203.first != null) { blockReason = baseSignal8203.first; blockLevel = BlockLevel.HARD }

        // ═══════════════════════════════════════════════════════════════════════════
        // V5.6.9 FIX: RSI OVERBOUGHT HARD REJECTION
        // 
        // PROBLEM: During bootstrap phase, the bot was trading recklessly on tokens
        // with RSI 90-100 (extreme overbought territory). These almost always dump.
        // 
        // NEW BEHAVIOR:
        //   RSI > 90: HARD BLOCK in live mode, size reduction + penalty in paper
        //   RSI > 85: Significant penalty in both modes
        //   RSI > 80: Moderate penalty (already captured in EntryIntelligence)
        // 
        // This prevents chasing pumps at the very top of their run.
        // ═══════════════════════════════════════════════════════════════════════════
        val currentRsi = ts.meta.rsi
        val rsiLenient = ModeLeniency.useLenientGates(config.paperMode)
        // V5.0.7403 — RSI>90 is a CURRENT-TIMING question, not a lane-history
        // privilege. A lane that won last week does not make an overextended
        // token safe today. Preserve throughput for genuine first-minute
        // ignition and mature structural continuation, but never for a launch
        // that has already rolled into POST_PUMP_FADE.
        val rsiCurrentStructureBypass7403 = try {
            val lp = com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts)
            val tt = try { ModeRouter.classify(ts).tradeType } catch (_: Throwable) { ModeRouter.TradeType.UNKNOWN }
            val genuineIgnition = !lp.tooLateForSnipe &&
                lp.phase == com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION &&
                lp.accelerationRising && lp.buySharePct >= 58.0 && lp.currentVsRecentPeak >= 0.90
            val matureStructure = lp.ageMs >= 15L * 60_000L && !lp.tooLateForSnipe &&
                tt in setOf(ModeRouter.TradeType.BREAKOUT_CONTINUATION, ModeRouter.TradeType.TREND_PULLBACK)
            genuineIgnition || matureStructure
        } catch (_: Throwable) { false }

        if (blockReason == null && currentRsi > 90.0) {
            if (!config.paperMode && !rsiLenient && !rsiCurrentStructureBypass7403) {
                // STRICT LIVE ONLY: Hard block RSI > 90
                // V5.9.291: Proven-edge live uses paper behaviour (penalty + tiny size, not block)
                blockReason = "RSI_OVERBOUGHT_${currentRsi.toInt()}"
                blockLevel = BlockLevel.HARD
                checks.add(GateCheck("rsi_overbought", false, "RSI=${currentRsi.toInt()} > 90 (extreme overbought, strict-live block)"))
                tags.add("rsi_overbought_block")
                ErrorLogger.warn("FDG", "🚫 RSI HARD BLOCK: ${ts.symbol} | RSI=${currentRsi.toInt()} > 90 | EXTREME OVERBOUGHT → BLOCK")
            } else {
                // PAPER, PROVEN-EDGE LIVE, or V5.0.4595 PROVEN-WINNER-LANE: Allow with severe penalty and tiny size for learning
                checks.add(GateCheck("rsi_overbought", true, "RSI=${currentRsi.toInt()} > 90 → current-structure exception=$rsiCurrentStructureBypass7403"))
                tags.add(if (rsiCurrentStructureBypass7403) "rsi_current_structure_exception_7403" else "rsi_overbought_learn")
                if (rsiCurrentStructureBypass7403) {
                    try { PipelineHealthCollector.labelInc("RSI_CURRENT_STRUCTURE_EXCEPTION_7403") } catch (_: Throwable) {}
                    ErrorLogger.info("FDG", "🟢 RSI STRUCTURE EXCEPTION: ${ts.symbol} | RSI=${currentRsi.toInt()} current ignition/structure verified; size remains heavily shaped")
                } else {
                    ErrorLogger.info("FDG", "🎓 RSI LEARN: ${ts.symbol} | RSI=${currentRsi.toInt()} > 90 | severe penalty for paper learning")
                }
            }
        } else if (blockReason == null && currentRsi > 85.0) {
            // RSI 85-90: Heavy penalty in both modes
            checks.add(GateCheck("rsi_overbought", true, "RSI=${currentRsi.toInt()} > 85 → penalty applied"))
            tags.add("rsi_high_caution")
            ErrorLogger.debug("FDG", "⚠️ RSI HIGH: ${ts.symbol} | RSI=${currentRsi.toInt()} | applying penalty")
        } else if (blockReason == null) {
            checks.add(GateCheck("rsi_overbought", true, null))
        }

        var softPenaltyScore = 0
        var sizeMultiplier = preFdgNonSafetySizeMult4297
        if (rugcheckStatus == "CONFIRMED" && rugcheckScore == 1) {
            softPenaltyScore += if (config.paperMode) 5 else 12
            sizeMultiplier *= if (config.paperMode) 0.70 else 0.35
        }
        var isProbeCandidate = false
        var behaviorPenalty = 0
        var behaviorSizeMultiplier = 1.0
        var behaviorProbe = false

        // V5.9.970 — z V5.9.911 TokenSocialScorer revival (was file-dead).
        // Composes a soft-shape trust multiplier in [0.85, 1.05] from
        // DexScreener-seeded socials/websites cached in BirdeyeMetaDataProvider.
        // Asymmetric: missing socials = mild penalty, rich socials = mild boost.
        // Fail-open (1.0) when no meta cached for the mint.
        try {
            val socialTrust = com.lifecyclebot.engine.TokenSocialScorer.getTrustForMint(ts.mint)
            if (socialTrust != 1.0) {
                sizeMultiplier *= socialTrust
                tags.add("social_trust_${"%.2f".format(socialTrust)}")
                if (socialTrust < 0.95) softPenaltyScore += 5
            }
        } catch (_: Throwable) { /* fail-open */ }

        // V5.6.9 FIX: Apply RSI penalties to soft score and size
        val rsiPenalty = when {
            currentRsi > 90.0 -> {
                // Paper explores at 15%; a live exception is still an exception,
                // so cap it harder than the ordinary RSI>85 branch.
                sizeMultiplier *= if (config.paperMode) 0.15 else 0.30
                35
            }
            currentRsi > 85.0 -> {
                sizeMultiplier *= 0.5  // 50% size for high RSI
                20  // Significant penalty
            }
            currentRsi > 80.0 -> {
                sizeMultiplier *= 0.7  // 70% size for overbought
                10  // Moderate penalty
            }
            else -> 0
        }
        if (rsiPenalty > 0) {
            softPenaltyScore += rsiPenalty
            tags.add("rsi_penalty_$rsiPenalty")
        }

        if (!memeOnly && blockReason == null) {
            try {
                val volScore = ts.meta.volScore
                val volumeSignal = when {
                    volScore > 80 -> "SURGE"
                    volScore > 60 -> "INCREASING"
                    volScore > 40 -> "NORMAL"
                    volScore > 20 -> "DECREASING"
                    else -> "LOW"
                }

                val setupQuality = when {
                    effectiveGateScore6025 >= 90 -> "A+"
                    effectiveGateScore6025 >= 80 -> "A"
                    effectiveGateScore6025 >= 50 -> "B"
                    else -> "C"
                }

                val behaviorBlock = BehaviorLearning.shouldHardBlock(
                    entryPhase = candidate.phase,
                    setupQuality = setupQuality,
                    tradingMode = tradingModeTag?.name ?: "STANDARD",
                    liquidityUsd = ts.lastLiquidityUsd,
                    volumeSignal = volumeSignal,
                )

                // V5.9.874 — RICH-TIER OBSERVATION (no behavioral influence).
                // The legacy fine/exact/broad shouldHardBlock above queries
                // underscore-delimited keys that have ZERO writes (legacy path
                // gated off since V5.9.790). The canonical bus writes pipe-
                // delimited rich keys that nobody queries (V5.9.873 finding).
                //
                // This block calls lookupRichTier() with the same TokenState
                // and the prior FDG verdict (if any) from SymbolicVerdictRegistry,
                // and logs the result for telemetry. Score-influence stays OFF
                // until V5.9.875 confirms the rich tier finds real samples.
                observeRich9881(ts, tradingModeTag, config, behaviorBlock != null)


                if (behaviorBlock != null) {
                    val is100PctLoss = behaviorBlock.contains("100%")
                    val sampleCountMatch = com.lifecyclebot.engine.Rx9764.of("\\((\\d+) trades?\\)").find(behaviorBlock)
                    val sampleCount = sampleCountMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val isReliable100PctLoss = is100PctLoss && sampleCount >= 5

                    if (config.paperMode) {
                        behaviorPenalty = 0
                        behaviorSizeMultiplier = 1.0
                        behaviorProbe = false
                        checks.add(
                            GateCheck(
                                "behavior_learning",
                                true,
                                "PAPER BYPASS (V5.2): $behaviorBlock (n=$sampleCount) → NO PENALTY, full size"
                            )
                        )
                        tags.add("behavior_paper_full_bypass")
                    } else if (isReliable100PctLoss && !isBootstrapPhase) {
                        blockReason = "BEHAVIOR_BLOCK_100PCT_LOSS"
                        blockLevel = BlockLevel.HARD
                        checks.add(GateCheck("behavior_learning", false, "$behaviorBlock (reliable: $sampleCount samples)"))
                        tags.add("behavior_100pct_loss_blocked")
                    } else if (is100PctLoss && isBootstrapPhase) {
                        behaviorPenalty = if (sampleCount >= 3) 15 else 8
                        behaviorSizeMultiplier = 0.3
                        behaviorProbe = true
                        checks.add(
                            GateCheck(
                                "behavior_learning",
                                true,
                                "BEHAVIOR 100% LOSS → PENALTY (bootstrap: -${behaviorPenalty}pts, n=$sampleCount)"
                            )
                        )
                        tags.add("behavior_penalized")
                    } else {
                        blockReason = behaviorBlock
                        blockLevel = BlockLevel.HARD
                        checks.add(GateCheck("behavior_learning", false, behaviorBlock))
                        tags.add("behavior_blocked")
                    }
                } else {
                    if (config.paperMode) {
                        checks.add(GateCheck("behavior_learning", true, "PAPER MODE: No behavior adjustments applied"))
                    } else {
                        val behaviorAdj = BehaviorLearning.getScoreAdjustment(
                            entryPhase = candidate.phase,
                            setupQuality = setupQuality,
                            tradingMode = tradingModeTag?.name ?: "STANDARD",
                            liquidityUsd = ts.lastLiquidityUsd,
                            volumeSignal = volumeSignal,
                        )

                        if (behaviorAdj != 0) {
                            checks.add(GateCheck("behavior_learning", true, "Score adj: ${if (behaviorAdj > 0) "+" else ""}$behaviorAdj"))
                            if (behaviorAdj < -20) tags.add("behavior_warning")
                            if (behaviorAdj > 15) tags.add("behavior_boost")
                        } else {
                            checks.add(GateCheck("behavior_learning", true, null))
                        }
                    }
                }
            } catch (e: Exception) {
                checks.add(GateCheck("behavior_learning", true, "error: ${e.message}"))
            }
        }

        // V5.9.721-FIX: DANGER_ZONE penalty-only extended through LEARNING phase.
        // isBootstrapPhase = progress < 0.25 — this is too narrow. At progress=0.47
        // (1780 trades, 22% WR) the bot is well inside LEARNING phase but past bootstrap,
        // so DANGER_ZONE_TIME was hard-blocking instead of penalising. With a self-poisoning
        // loop (22% WR → every hour flagged danger → no entries → slower learning recovery),
        // the hard block is counterproductive. Extend penalty-only behavior until
        // expert phase (>3000 settled trades AND progress >= 0.60) so the bot can
        // still enter, at reduced size, during hours the time-AI thinks are bad —
        // letting it either disprove the heuristic or learn to avoid them naturally.
        val isEarlyLearningPhase = isPaperMode && (isBootstrapPhase || learningProgress < 0.60 || totalTradesForBypass < 3000)

        var dangerZonePenalty = 0
        if (!memeOnly && blockReason == null) {
            try {
                val isDanger = TimeOptimizationAI.isDangerZone()
                if (isDanger) {
                    if (isEarlyLearningPhase) {
                        // V5.6.9 FIX: Increased DANGER ZONE penalty during bootstrap
                        // Old value (5 pts) was too weak — bot was still making bad trades
                        // during historically losing time periods.
                        // 
                        // NEW: 15 pts penalty + 25% size multiplier (was 5 pts + 40% size)
                        // This makes danger zone entries much less attractive during bootstrap,
                        // forcing the bot to learn that these time periods are risky.
                        dangerZonePenalty = 15  // V5.6.9: Increased from 5 to 15
                        sizeMultiplier *= 0.25  // V5.6.9: Reduced from 0.4 to 0.25
                        softPenaltyScore += dangerZonePenalty
                        isProbeCandidate = true
                        checks.add(GateCheck("time_danger", true, "DANGER_ZONE → PENALTY (bootstrap: -${dangerZonePenalty}pts, size×0.25)"))
                        tags.add("time_danger_penalized")
                        tags.add("paper_bootstrap_probe")
                        ErrorLogger.info("FDG", "⚠️ DANGER ZONE PENALTY: ${ts.symbol} | -${dangerZonePenalty}pts, size×0.25 (bootstrap learning)")
                    } else {
                        val shouldBypass = shouldBypassSoftBlock("DANGER_ZONE_TIME")
                        if (shouldBypass) {
                            checks.add(GateCheck("time_danger", true, "DANGER ZONE BYPASSED (adaptive: ${getAdaptiveFilterStatus()})"))
                            tags.add("time_danger_bypassed_adaptive")
                        } else {
                            // V5.0.4298 — live report showed DANGER_ZONE_TIME as the
                            // top FDG block after 4297. Time-of-day danger is a learned
                            // mode filter, not hard safety; shape into probes so the bot
                            // can disprove or reinforce the heuristic with terminal data.
                            dangerZonePenalty = 15
                            // V5.0.6840 §LIVE_LESS_PROTECTED_THAN_PAPER — this read
                            // `if (config.paperMode) 0.25 else 0.35`, so a danger-zone
                            // candidate was sized 40% LARGER with real money than with
                            // simulated money. Every other soft shaper runs the other way
                            // (the sibling memorySizeMult4298 below is 0.50 paper / 0.45
                            // live, i.e. live tighter), so this was an inversion, not a
                            // deliberate live allowance. Live must never be shaped less
                            // defensively than paper on the same learned danger signal.
                            val dangerSizeMult4298 = 0.25
                            sizeMultiplier *= dangerSizeMult4298
                            softPenaltyScore += dangerZonePenalty
                            isProbeCandidate = true
                            checks.add(GateCheck("time_danger", true, "DANGER_ZONE_TIME_SOFT_SHAPE_4298: -${dangerZonePenalty}pts, size×${dangerSizeMult4298.format(2)}"))
                            tags.add("time_danger_soft_shape_4298")
                            ErrorLogger.info("FDG", "⏱️ DANGER_ZONE_SOFT_PROBE_4298: ${ts.symbol} | size×${dangerSizeMult4298.format(2)} no_hard_block=true")
                        }
                    }
                } else {
                    val timeAdj = TimeOptimizationAI.getEntryScoreAdjustment()
                    checks.add(GateCheck("time_danger", true, "Time adj: ${timeAdj.toInt()}"))
                }
            } catch (e: Exception) {
                checks.add(GateCheck("time_danger", true, "error: ${e.message}"))
            }
        }

        var memoryPenalty = 0
        if (!memeOnly && blockReason == null) {
            try {
                val latestBuyPct = ts.history.lastOrNull()?.buyRatio?.times(100) ?: 50.0
                val memoryMult = TokenWinMemory.getConfidenceMultiplier(
                    mint = ts.mint,
                    symbol = ts.symbol,
                    name = ts.name,
                    mcap = ts.lastMcap,
                    liquidity = ts.lastLiquidityUsd,
                    buyPercent = latestBuyPct,
                    phase = ts.phase,
                    source = ts.source,
                )

                if (memoryMult <= 0.82) {
                    if (isBootstrapPhase) {
                        memoryPenalty = 10
                        sizeMultiplier *= 0.5
                        softPenaltyScore += memoryPenalty
                        isProbeCandidate = true
                        checks.add(GateCheck("memory_negative", true, "MEMORY_NEG → PENALTY (bootstrap: -${memoryPenalty}pts, size×0.5, mult=$memoryMult)"))
                        tags.add("memory_penalized")
                    } else {
                        val shouldBypass = shouldBypassSoftBlock("MEMORY_NEGATIVE_BLOCK")
                        if (shouldBypass) {
                            checks.add(GateCheck("memory_negative", true, "MEMORY BLOCK BYPASSED (adaptive: ${getAdaptiveFilterStatus()})"))
                            tags.add("memory_bypassed_adaptive")
                        } else {
                            // V5.0.4298 — live report showed MEMORY_NEGATIVE_BLOCK as
                            // the #2 FDG block. Memory is advisory/learned signal; old
                            // poisoned history must not amputate live exploration. Keep
                            // the penalty, but allow tiny terminal samples to retrain it.
                            memoryPenalty = 10
                            val memorySizeMult4298 = if (config.paperMode) 0.50 else 0.45
                            sizeMultiplier *= memorySizeMult4298
                            softPenaltyScore += memoryPenalty
                            isProbeCandidate = true
                            checks.add(GateCheck("memory_negative", true, "MEMORY_NEGATIVE_SOFT_SHAPE_4298: mult=$memoryMult, -${memoryPenalty}pts, size×${memorySizeMult4298.format(2)}"))
                            tags.add("memory_negative_soft_shape_4298")
                            ErrorLogger.info("FDG", "🧠 MEMORY_NEGATIVE_SOFT_PROBE_4298: ${ts.symbol} | memMult=$memoryMult size×${memorySizeMult4298.format(2)} no_hard_block=true")
                        }
                    }
                } else if (memoryMult < 0.90) {
                    memoryPenalty = 5
                    softPenaltyScore += memoryPenalty
                    checks.add(GateCheck("memory_negative", true, "Memory warning (mult=$memoryMult, -${memoryPenalty}pts)"))
                    tags.add("memory_warning")
                } else {
                    checks.add(GateCheck("memory_negative", true, null))
                }
            } catch (e: Exception) {
                checks.add(GateCheck("memory_negative", true, "error: ${e.message}"))
            }
        }

        if (blockReason == null) {
            val inCooldown = isInDistributionCooldown(ts.mint)
            val cooldownMinutes = if (inCooldown) getRemainingCooldownMinutes(ts.mint) else 0

            if (config.paperMode) {
                if (inCooldown) {
                    checks.add(GateCheck("distribution", true, "PAPER: cooldown bypassed for learning"))
                    tags.add("distribution_cooldown_bypassed")
                }
            } else {
                if (inCooldown) {
                    // V5.0.7403 — raw buy pressure is not a new thesis after
                    // distribution. Respect the brief live cooldown; dedicated
                    // second-moon/reclaim logic may re-admit after it expires.
                    blockReason = "DISTRIBUTION_COOLDOWN_${cooldownMinutes}s"
                    blockLevel = BlockLevel.HARD
                    checks.add(GateCheck("distribution", false, "Recently exited distribution; ${cooldownMinutes}s cooldown remains"))
                    tags.add("distribution_cooldown")
                    try { PipelineHealthCollector.labelInc("DISTRIBUTION_PRESSURE_REBUY_BYPASS_REMOVED_7403") } catch (_: Throwable) {}
                }
            }

            if (blockReason == null && !config.paperMode) {
                val isDistributionPhase = candidate.edgePhase.uppercase() == "DISTRIBUTION"
                val hasDistributionTag = ts.phase.lowercase().contains("distribution")

                val distSignal = if (ts.history.size >= 5) {
                    DistributionDetector.detect(
                        mint = ts.mint,
                        ts = ts,
                        currentExitScore = candidate.exitScore,
                        history = ts.history
                    )
                } else null

                val distLenient = ModeLeniency.useLenientGates(config.paperMode)
                val distThreshold = if (distLenient) 70 else 50
                val isDistributorConfident = distSignal?.isDistributing == true && distSignal.confidence >= distThreshold
                val bypassForPaperLearning = distLenient &&
                    ts.meta.pressScore >= 55.0 &&
                    !isDistributionPhase

                if ((isDistributionPhase || hasDistributionTag || isDistributorConfident) && !bypassForPaperLearning) {
                    val reason = when {
                        isDistributionPhase -> "edgePhase=DISTRIBUTION"
                        hasDistributionTag -> "tsPhase=${ts.phase}"
                        isDistributorConfident -> "detector=${distSignal?.confidence}% (${distSignal?.details})"
                        else -> "unknown"
                    }
                    blockReason = "HARD_BLOCK_DISTRIBUTION"
                    blockLevel = BlockLevel.HARD
                    checks.add(GateCheck("distribution", false, reason))
                    tags.add("distribution_block")
                } else {
                    val detectorInfo = if (distSignal != null) " detector=${distSignal.confidence}%" else ""
                    checks.add(GateCheck("distribution", true, "edgePhase=${candidate.edgePhase}$detectorInfo"))
                }
            }
        }

        if (blockReason == null && earlySnipeEnabled && !config.paperMode) {
            // V5.0.7403 — EARLY_SNIPE is evidence, never a second FDG.
            // The old branch used first-candle age and RETURNED an approved
            // LIVE trade before edge veto, consensus, policy synthesis and
            // canonical sizing. It could therefore recreate both the launch-age
            // inversion and the minimum-size resurrection outside the main spine.
            val lp7403 = try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts) } catch (_: Throwable) { null }
            val initialScore = effectiveGateScore6025
            val liquidity = ts.lastLiquidityUsd
            val buyPressure = ts.meta.pressScore
            val trueEarly7403 = lp7403 != null && !lp7403.tooLateForSnipe &&
                lp7403.ageMs <= (earlySnipeMaxAgeMinutes * 60_000.0).toLong() &&
                lp7403.phase in setOf(
                    com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION,
                    com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.IGNITION,
                )
            val qualifiesForSnipe = trueEarly7403 && initialScore >= earlySnipeMinScore &&
                liquidity >= earlySnipeMinLiquidity && buyPressure >= 50.0

            if (qualifiesForSnipe) {
                checks.add(GateCheck("early_snipe", true,
                    "TRUE_SNIPE phase=${lp7403?.phase} ageMs=${lp7403?.ageMs} score=${initialScore.toInt()} liq=$${liquidity.toInt()} buy%=${buyPressure.toInt()}"))
                tags.add("early_snipe_evidence_7403")
                // Small nudge only. The candidate must still survive every
                // downstream authority and the canonical resolver.
                sizeMultiplier *= 1.05
                try { PipelineHealthCollector.labelInc("EARLY_SNIPE_EVIDENCE_NO_BYPASS_7403") } catch (_: Throwable) {}
            } else if (lp7403?.ageMs != null && lp7403.ageMs <= (earlySnipeMaxAgeMinutes * 60_000.0).toLong() && initialScore >= 50.0) {
                checks.add(GateCheck("early_snipe", false,
                    "SNIPE_MISS phase=${lp7403.phase} fade=${lp7403.tooLateForSnipe} score=${initialScore.toInt()} liq=$${liquidity.toInt()} buy%=${buyPressure.toInt()}"))
            }
        }

        if (blockReason == null) {
            val activeVeto = hasActiveEdgeVeto(ts.mint)
            if (activeVeto != null) {
                if (config.paperMode) {
                    checks.add(GateCheck("edge_veto_sticky", true, "PAPER: veto bypassed for learning (original: ${activeVeto.reason})"))
                    tags.add("edge_veto_bypassed")
                } else if (edgeVetoRetired7985(specialistLane) || tailTicket7996(ts.mint)) {
                    // V5.0.7985 — the legacy edge veto answers to its own record like every graded rule:
                    // once its refused candidates are proven to win (veto audit n>=40, mean-SE > +2%), it stands down.
                    checks.add(GateCheck("edge_veto_sticky", true, "RETIRED_7985: refused candidates proven to win (${activeVeto.reason})"))
                    tags.add("edge_veto_retired_7985")
                } else {
                    // V5.0.7403 — a five-second learned edge veto is already extremely short; one hot buy-pressure print
                    // cannot erase it. V5.0.8207 — but it is ONE judgement: legacyEdgeVetoVerdict8207 decides once, with
                    // provenance, and a candidate-specific proven admission outranks its GENERIC_PRIOR reasons.
                    val vetoVerdict8207 = legacyEdgeVetoVerdict8207(ts.mint, activeVeto, specialistLane, candidateVersion7623, candidateAdmission8136, checks, tags)
                    if (vetoVerdict8207 != null) { blockReason = vetoVerdict8207; blockLevel = BlockLevel.EDGE }
                    try { PipelineHealthCollector.labelInc("EDGE_VETO_PRESSURE_BYPASS_REMOVED_7403") } catch (_: Throwable) {}
                }
            } else {
                checks.add(GateCheck("edge_veto_sticky", true, "No active veto"))
            }
        }

        if (config.paperMode && blockReason == null) {
            checks.add(GateCheck("paper_quality", true, "PAPER: quality filter skipped for max learning"))
        }

        if (blockReason == null && candidate.phase.lowercase().contains("unknown")) {
            if (config.paperMode) {
                checks.add(GateCheck("phase_filter", true, "PAPER: unknown phase allowed for learning"))
                tags.add("phase_unknown_allowed")
            } else {
                // V5.9.291: Route unknown-phase gate through ModeLeniency so proven-edge
                // live behaves like paper (allowed with tag, no hard block).
                val phaseLenient = ModeLeniency.useLenientGates(config.paperMode)
                if (phaseLenient) {
                    checks.add(GateCheck("phase_filter", true, "LENIENT: unknown phase allowed [${currentAdjusted.learningPhase}]"))
                    tags.add("phase_unknown_allowed")
                } else {
                    val minScore = lerp(20.0, 45.0, currentAdjusted.progress)
                    val minBuyPressure = lerp(35.0, 52.0, currentAdjusted.progress)
                    val isHighScore = effectiveGateScore6025 >= minScore
                    val isHighBuyPressure = ts.meta.pressScore >= minBuyPressure

                    if (!isHighScore && !isHighBuyPressure) {
                        blockReason = "UNKNOWN_PHASE_LOW_CONVICTION"
                        blockLevel = BlockLevel.CONFIDENCE
                        checks.add(
                            GateCheck(
                                "phase_filter",
                                false,
                                "phase=${candidate.phase} score=${effectiveGateScore6025.toInt()}<${minScore.toInt()} raw=${candidate.entryScore.toInt()} lane=${laneConsensusScore6025.toInt()} AND buy%=${ts.meta.pressScore.toInt()}<${minBuyPressure.toInt()} [phase:${currentAdjusted.learningPhase}]"
                            )
                        )
                        tags.add("phase_unknown_weak")
                    } else {
                        checks.add(
                            GateCheck(
                                "phase_filter",
                                true,
                                "unknown phase OK (score=${effectiveGateScore6025.toInt()} raw=${candidate.entryScore.toInt()} lane=${laneConsensusScore6025.toInt()} OR buy%=${ts.meta.pressScore.toInt()}) [${currentAdjusted.learningPhase}]"
                            )
                        )
                    }
                }
            }
        } else if (blockReason == null) {
            checks.add(GateCheck("phase_filter", true, "phase=${candidate.phase}"))
        }

        val edgeVerdict = when (candidate.edgeQuality.uppercase()) {
            "STRONG", "A", "A+" -> EdgeVerdict.STRONG
            "WEAK", "B", "OK" -> EdgeVerdict.WEAK
            else -> EdgeVerdict.SKIP
        }

        if (blockReason == null && edgeVerdict == EdgeVerdict.SKIP) {
            // V5.0.7431 — canonical PAPER/LIVE edge parity. PAPER is the
            // deployment-quality rehearsal book, not a separate probe path.
            val minPressure7431 = currentAdjusted.edgeMinBuyPressure
            val minLiquidity7431 = currentAdjusted.edgeMinLiquidity
            val minScore7431 = currentAdjusted.edgeMinScore
            val strongBuyers7431 = ts.meta.pressScore >= minPressure7431
            val goodLiquidity7431 = ts.lastLiquidityUsd >= minLiquidity7431
            val decentScore7431 = effectiveGateScore6025 >= minScore7431

            val early7431 = try {
                com.lifecyclebot.engine.truth.EarlyLaunchBypass6396.evaluateForCanonicalEntry(
                    mint = ts.mint, liveScore = effectiveGateScore6025,
                    liquidityUsd = ts.lastLiquidityUsd, sameMintAlreadyOpen = false,
                    reentryLockout = false,
                )
            } catch (_: Throwable) {
                com.lifecyclebot.engine.truth.EarlyLaunchBypass6396.Decision(false, 0.0, "BYPASS_EVAL_FAILED")
            }
            val smartMoneyEarly7431 = early7431.allow
            val canonicalEdgeEvidence7549 = strongBuyers7431 || goodLiquidity7431 || decentScore7431

            // V5.0.7549 — smart-money launch evidence is no longer an admission
            // escape hatch. It may shape an already-admitted early candidate,
            // but cannot by itself convert EDGE_SKIP into funded PAPER/LIVE capital.
            if (canonicalEdgeEvidence7549) {
                val why7431 = when {
                    strongBuyers7431 -> "buy%=${ts.meta.pressScore.toInt()}>=${minPressure7431.toInt()}"
                    decentScore7431 -> "score=${effectiveGateScore6025.toInt()}>=${minScore7431.toInt()}"
                    else -> "liq=${ts.lastLiquidityUsd.toInt()}>=${minLiquidity7431.toInt()}"
                }
                if (smartMoneyEarly7431) {
                    sizeMultiplier *= early7431.sizeMultiplier
                    checks.add(GateCheck("edge", true, "CANONICAL edge + smart-money risk shape: $why7431"))
                    tags.add("smart_money_early_risk_shape_7549")
                    try { PipelineHealthCollector.labelInc("SMART_MONEY_EARLY_RISK_SHAPE_7549") } catch (_: Throwable) {}
                } else {
                    checks.add(GateCheck("edge", true, "CANONICAL edge evidence override ($why7431)"))
                    tags.add("canonical_edge_evidence_override_7431")
                }
            } else {
                val missing7431 = mutableListOf<String>()
                if (!strongBuyers7431) missing7431.add("buy_pressure")
                if (!goodLiquidity7431) missing7431.add("liquidity")
                if (!decentScore7431) missing7431.add("score")
                blockReason = "EDGE_VETO_${candidate.edgeQuality}"
                blockLevel = BlockLevel.EDGE
                checks.add(GateCheck("edge", false, "edge=${candidate.edgeQuality} | missing=${missing7431.joinToString(",")}"))
                tags.add("edge_skip")
                try { PipelineHealthCollector.labelInc("CANONICAL_EDGE_PARITY_BLOCK_7431") } catch (_: Throwable) {}
            }
        } else if (blockReason == null) {
            checks.add(GateCheck("edge", true, null))
        }

        var narrativeAdjustment = 0
        // V5.0.3676 — operator TUNING patch (recovery). Groq is treated as
        // OPTIONAL enrichment only. Spec: "If Groq sr < 50%, set narrative
        // score to neutral and continue." The Groq lockout was rate-limiting
        // FDG into an entry stall (groq sr=0%, 944ms p95 → workers blow past
        // the 8s lease wall). Skip the network call entirely when Groq is
        // either in ApiBackoff lockout or its rolling success rate < 50%.
        // Other lanes (DexScreener/Jupiter/Helius) are unaffected — only this
        // narrative branch short-circuits, and it stays a soft enrichment.
        val groqHealthy: Boolean = try {
            if (com.lifecyclebot.engine.ApiBackoff.isLockedOut("groq")) false
            else {
                val sr = try { com.lifecyclebot.engine.ApiHealthMonitor.successRate("groq") } catch (_: Throwable) { 1.0 }
                sr >= 0.50
            }
        } catch (_: Throwable) { true }
        if (blockReason == null && config.groqApiKey.isNotBlank() && groqHealthy) {
            try {
                val narrativeResult = NarrativeDetector.analyze(
                    symbol = ts.symbol,
                    name = ts.name,
                    mintAddress = ts.mint,
                    description = "",
                    socialMentions = emptyList(),
                    groqApiKey = config.groqApiKey,
                )

                narrativeAdjustment = if (config.paperMode) {
                    if (narrativeResult.riskLevel == "HIGH" || narrativeResult.riskLevel == "CRITICAL") -10 else 0
                } else {
                    (narrativeResult.confidenceAdjustment / 4).coerceIn(-6, 4)
                }

                val isHighRiskContent = narrativeResult.riskLevel == "HIGH" && (
                    narrativeResult.reasoning.contains("impersonate", ignoreCase = true) ||
                        narrativeResult.reasoning.contains("offensive", ignoreCase = true) ||
                        narrativeResult.reasoning.contains("hate", ignoreCase = true) ||
                        narrativeResult.reasoning.contains("racist", ignoreCase = true) ||
                        narrativeResult.reasoning.contains("historical", ignoreCase = true)
                    )

                if (narrativeResult.shouldBlock && !config.paperMode) {
                    val isObviousScam = narrativeResult.riskLevel == "CRITICAL" &&
                        (narrativeResult.blockReason.contains("honey", ignoreCase = true) ||
                            narrativeResult.blockReason.contains("rug confirmed", ignoreCase = true))

                    if (isObviousScam) {
                        blockReason = "NARRATIVE_SCAM: ${narrativeResult.blockReason.take(50)}"
                        blockLevel = BlockLevel.HARD
                        checks.add(GateCheck("narrative", false, "CRITICAL SCAM: ${narrativeResult.scamIndicators.take(3).joinToString(", ")}"))
                        tags.add("narrative_scam")
                    } else {
                        checks.add(GateCheck("narrative", true, "⚠️ risk=${narrativeResult.riskLevel} (proceeding anyway for learning)"))
                        tags.add("narrative_warning")
                    }
                } else if (isHighRiskContent && config.paperMode) {
                    blockReason = "NARRATIVE_HIGH_RISK: ${narrativeResult.reasoning.take(50)}"
                    blockLevel = BlockLevel.MODE
                    checks.add(GateCheck("narrative", false, "HIGH RISK content blocked: ${narrativeResult.reasoning.take(80)}"))
                    tags.add("narrative_high_risk_blocked")
                } else if (narrativeResult.riskLevel == "CRITICAL" || narrativeResult.riskLevel == "HIGH") {
                    checks.add(GateCheck("narrative", true, "risk=${narrativeResult.riskLevel} adj=$narrativeAdjustment | ${narrativeResult.reasoning.take(60)}"))
                    tags.add("narrative_${narrativeResult.riskLevel.lowercase()}")
                } else {
                    checks.add(GateCheck("narrative", true, "risk=${narrativeResult.riskLevel} adj=$narrativeAdjustment"))
                }
            } catch (_: Exception) {
                checks.add(GateCheck("narrative", true, "skipped (error)"))
            }
        } else if (blockReason == null) {
            // V5.0.3676 — distinguish neutral-skip reasons in forensics so an
            // operator can immediately see whether narrative was skipped for
            // no key, or because the Groq lockout / SR<50% guard kicked in.
            val skipReason = when {
                config.groqApiKey.isBlank() -> "no key"
                !groqHealthy -> "groq health-gated (lockout or sr<50%) — neutral"
                else -> "skipped"
            }
            checks.add(GateCheck("narrative", true, skipReason))
        }

        var geminiRiskScore = 50.0
        var geminiRecommendation = "WATCH"
        if (blockReason == null && !config.paperMode && config.geminiEnabled) {
            val cached6478 = try { AsyncGeminiNarrativeCache6478.cachedOrRequest(ts.symbol, ts.name) } catch (_: Throwable) { null }
            val analysis = cached6478?.analysis
            if (cached6478?.quickScam == true) {
                blockReason = "GEMINI_QUICK_SCAM: cached pattern detected in ${ts.symbol}"
                blockLevel = BlockLevel.HARD
                checks.add(GateCheck("gemini_quick", false, "Cached quick scam pattern detected"))
                tags.add("gemini_scam")
            } else if (analysis != null) {
                geminiRiskScore = 100.0 - analysis.scamConfidence
                geminiRecommendation = analysis.recommendation
                if (analysis.isScam && analysis.scamConfidence >= 80) {
                    blockReason = "GEMINI_SCAM: ${analysis.scamType} (${analysis.scamConfidence.toInt()}% cached conf)"
                    blockLevel = BlockLevel.HARD
                    checks.add(GateCheck("gemini_narrative", false, "CACHED SCAM: ${analysis.reasoning.take(60)}"))
                    tags.add("gemini_blocked")
                } else if (analysis.recommendation == "AVOID" && analysis.scamConfidence >= 60) {
                    narrativeAdjustment -= 5
                    checks.add(GateCheck("gemini_narrative", true, "cached AVOID | scam=${analysis.scamConfidence.toInt()}%"))
                    tags.add("gemini_warning")
                } else if (analysis.recommendation == "BUY" && analysis.viralPotential >= 70) {
                    narrativeAdjustment += 3
                    checks.add(GateCheck("gemini_narrative", true, "cached viral=${analysis.viralPotential.toInt()}%"))
                    tags.add("gemini_bullish")
                } else checks.add(GateCheck("gemini_narrative", true, "cached ${analysis.recommendation}"))
            } else {
                checks.add(GateCheck("gemini_narrative", true, "cache miss — background refresh, neutral now"))
            }
        } else if (config.paperMode) checks.add(GateCheck("gemini_narrative", true, "skipped (paper mode)"))

        val orthogonal9505 = collectOrthogonal9505(ts, candidate, geminiRiskScore, narrativeAdjustment,
            blockReason != null, tags, checks)

        // V5.9.47: confidence threshold + bootstrap probe both route through
        // ModeLeniency so proven-edge live runs get the same leniency.
        val fdgLenient = ModeLeniency.useLenientGates(config.paperMode)
        val confidenceThreshold = if (memeOnly) paperConfidenceBase else getAdaptiveConfidence(fdgLenient, ts)
        val isBootstrap = isPaperMode && currentConditions.totalSessionTrades < 30
        val bootstrapTag = if (isBootstrap) " [PAPER_BOOTSTRAP]" else ""
        val adjustedConfidence = ((confidence + narrativeAdjustment + orthogonal9505.bonus) * wrRecoveryQualityPenaltyMult).coerceIn(0.0, 100.0)
        val narrativeTag = if (narrativeAdjustment != 0) " [NAR:$narrativeAdjustment]" else ""
        val orthoTag = if (orthogonal9505.bonus != 0) " [ORTHO:${orthogonal9505.bonus}]" else ""

        var confidenceProbeSizeMultiplier = 1.0

        if (blockReason == null && adjustedConfidence < confidenceThreshold) {
            val hasPositiveMemory = if (memeOnly) false else try {
                val memMult = TokenWinMemory.getConfidenceMultiplier(
                    ts.mint,
                    ts.symbol,
                    ts.name,
                    ts.lastMcap,
                    ts.lastLiquidityUsd,
                    50.0,
                    ts.phase,
                    ts.source
                )
                memMult >= 1.0
            } catch (_: Exception) {
                false
            }

            val isRepeatWinner = try {
                TokenWinMemory.isKnownWinner(ts.mint)
            } catch (_: Exception) {
                false
            }
            val hasNoHardBlocks = blockReason == null
            val hasMinLiquidity = ts.lastLiquidityUsd >= 3000.0

            if (isPaperMode && isBootstrap && fdgLenient && hasNoHardBlocks && hasMinLiquidity && (isRepeatWinner || hasPositiveMemory)) {
                isProbeCandidate = true

                val confidenceGap = confidenceThreshold - adjustedConfidence
                confidenceProbeSizeMultiplier = when {
                    isRepeatWinner -> 0.4
                    confidenceGap < 10 -> 0.35
                    else -> 0.25
                }
                sizeMultiplier *= confidenceProbeSizeMultiplier

                val probeReason = if (isRepeatWinner) "REPEAT_WINNER" else "POSITIVE_MEMORY"
                checks.add(
                    GateCheck(
                        "confidence",
                        true,
                        "PAPER BOOTSTRAP PROBE: conf=${adjustedConfidence.toInt()}% < ${confidenceThreshold.toInt()}% BUT $probeReason → size×${confidenceProbeSizeMultiplier.format(2)}"
                    )
                )
                tags.add("paper_bootstrap_confidence_probe")
                tags.add("probe_reason:$probeReason")

                ErrorLogger.info("FDG", "🔬 PAPER BOOTSTRAP PROBE: ${ts.symbol} | conf=${adjustedConfidence.toInt()}% | $probeReason | size×${confidenceProbeSizeMultiplier.format(2)}")
            } else {
                // V5.0.3676 — operator TUNING patch (recovery). LOW_CONFIDENCE in
                // PAPER mode is now a SIZE/SCORE PENALTY (dust probe), not a
                // hard veto. The previous hard block was a top FDG choke reason
                // even though the operator spec is explicit:
                //   "LOW_CONFIDENCE_0% should become a size/score penalty in
                //    paper mode, not a hard block, unless route/liquidity is
                //    impossible."
                // Route/liquidity safety is unchanged (TokenSafetyChecker still
                // owns the hard floor + UNKNOWN block). V5.0.3945: LIVE now follows
                // the same train-first doctrine as paper. Low confidence means a
                // micro-probe size/score penalty, not a hard veto, unless a true
                // mechanical route/liquidity/safety block exists elsewhere. This is
                // required for the live 2x–5x daily-wallet-growth doctrine: uncertainty
                // should gather samples at tiny size, not starve the live edge.
                val dustMult = when {
                    adjustedConfidence < 5  -> if (mode == TradeMode.PAPER) 0.20 else 0.12
                    adjustedConfidence < 12 -> if (mode == TradeMode.PAPER) 0.30 else 0.18
                    else                    -> if (mode == TradeMode.PAPER) 0.45 else 0.30
                }
                sizeMultiplier *= dustMult
                checks.add(
                    GateCheck(
                        "confidence",
                        true,
                        "${if (mode == TradeMode.PAPER) "PAPER" else "LIVE"} LOW-CONF ADAPTIVE_SIZE: conf=${adjustedConfidence.toInt()}% < ${confidenceThreshold.toInt()}% → size×${dustMult.format(2)} (no hard block)"
                    )
                )
                tags.add(if (mode == TradeMode.PAPER) "paper_low_conf_dust_probe" else "live_low_conf_adaptive_size")
                tags.add("adaptive_conf:${confidenceThreshold.toInt()}")
                if (isBootstrap) tags.add("paper_bootstrap_phase")
                ErrorLogger.info("FDG", "🔬 ${if (mode == TradeMode.PAPER) "PAPER" else "LIVE"} LOW-CONF ADAPTIVE_SIZE: ${ts.symbol} | conf=${adjustedConfidence.toInt()}% < ${confidenceThreshold.toInt()}% → size×${dustMult.format(2)}")
            }
        } else if (blockReason == null) {
            checks.add(
                GateCheck(
                    "confidence",
                    true,
                    "conf=${confidence.toInt()}%+nar=$narrativeAdjustment+ortho=${orthogonal9505.bonus}=${adjustedConfidence.toInt()}% >= ${confidenceThreshold.toInt()}%$bootstrapTag (adaptive)"
                )
            )
            if (isBootstrap) tags.add("paper_bootstrap_phase")
        }

        if (blockReason == null && !config.paperMode) {
            if (!config.autoTrade) {
                blockReason = "LIVE_AUTO_TRADE_DISABLED"
                blockLevel = BlockLevel.MODE
                checks.add(GateCheck("auto_trade", false, "autoTrade=false"))
            }

            if (blockReason == null && candidate.setupQuality !in listOf("A+", "A", "B", "C")) {
                blockReason = "LIVE_QUALITY_TOO_LOW"
                blockLevel = BlockLevel.MODE
                checks.add(GateCheck("live_quality", false, "quality=${candidate.setupQuality} (live requires C+)"))
            }
        }

        if (blockReason == null) {
            checks.add(GateCheck("mode_rules", true, null))
        }

        if (blockReason == null) {
            val liqSignal = LiquidityDepthAI.getSignal(ts.mint, ts.symbol, isOpenPosition = false)
            val isLearningPhase = !memeOnly && currentAdjusted.learningPhase != LearningPhase.MATURE
            val isSevereCollapse = liqSignal.reason?.contains("-30%") == true ||
                liqSignal.reason?.contains("-40%") == true ||
                liqSignal.reason?.contains("-50%") == true

            if (liqSignal.shouldBlock && !config.paperMode && (!isLearningPhase || isSevereCollapse)) {
                blockReason = liqSignal.blockReason ?: "LIQUIDITY_COLLAPSE"
                blockLevel = BlockLevel.HARD
                checks.add(GateCheck("liquidity_ai", false, "COLLAPSE: ${liqSignal.reason}"))
                tags.add("liquidity_collapse")
            } else if (liqSignal.shouldBlock && !config.paperMode && isLearningPhase) {
                checks.add(GateCheck("liquidity_ai", true, "LEARNING: collapse warning (${liqSignal.reason}) - allowed for learning [${currentAdjusted.learningPhase}]"))
                tags.add("liquidity_collapse_learning")
            } else if (liqSignal.shouldBlock && config.paperMode) {
                checks.add(GateCheck("liquidity_ai", true, "PAPER: collapse warning (${liqSignal.reason}) - allowed for learning"))
                tags.add("liquidity_collapse_paper")
            } else {
                val depthLabel = liqSignal.depthQuality.name.lowercase()
                checks.add(GateCheck("liquidity_ai", true, "trend=${liqSignal.trend.name.lowercase()} depth=$depthLabel adj=${liqSignal.entryAdjustment.toInt()}"))

                when (liqSignal.signal) {
                    LiquidityDepthAI.SignalType.LIQUIDITY_SPIKE -> tags.add("liquidity_spike")
                    LiquidityDepthAI.SignalType.LIQUIDITY_GROWING -> tags.add("liquidity_growing")
                    LiquidityDepthAI.SignalType.LIQUIDITY_DRAINING -> tags.add("liquidity_draining")
                    else -> {}
                }
            }
        }

        var evResult: EVCalculator.EVResult? = null
        val useEvGating = currentAdjusted.evGatingEnabled && !config.paperMode

        if (blockReason == null && useEvGating) {
            val marketRegimeStr = if (memeOnly) "NEUTRAL" else when {
                currentConditions.recentWinRate > 60 -> "BULL"
                currentConditions.recentWinRate < 40 -> "BEAR"
                else -> "NEUTRAL"
            }
            // Match EVCalculator's neutral input. A different mint's win cannot dilute this mint's rug estimate.
            val historicalWinRateValue = if (memeOnly) 0.55 else currentConditions.recentWinRate / 100.0

            evResult = EVCalculator.calculate(
                ts = ts,
                entryScore = effectiveGateScore6025,
                quality = candidate.finalQuality,
                marketRegime = marketRegimeStr,
                historicalWinRate = historicalWinRateValue
            )

            checks.add(
                GateCheck(
                    "ev_analysis",
                    evResult.isPositiveEV,
                    "EV=${String.format("%+.1f", evResult.expectedPnlPct)}% Win=${String.format("%.0f", evResult.winProbability * 100)}% Rug=${String.format("%.0f", evResult.rugProbability * 100)}% Kelly=${String.format("%.1f", evResult.kellyFraction * 100)}%"
                )
            )

            if (!memeOnly && evResult.expectedValue < minExpectedValue) {
                blockReason = "NEGATIVE_EV_${String.format("%.0f", evResult.expectedPnlPct)}%"
                blockLevel = BlockLevel.CONFIDENCE
                checks.add(GateCheck("ev_threshold", false, "EV ${String.format("%.2f", evResult.expectedValue)} < min ${String.format("%.2f", minExpectedValue)}"))
                tags.add("blocked_negative_ev")
            } else if (evResult.rugProbability > currentAdjusted.maxRugProbability) {
                blockReason = "HIGH_RUG_PROB_${String.format("%.0f", evResult.rugProbability * 100)}%"
                blockLevel = BlockLevel.HARD
                checks.add(
                    GateCheck(
                        "rug_probability",
                        false,
                        "Rug prob ${String.format("%.0f", evResult.rugProbability * 100)}% > max ${String.format("%.0f", currentAdjusted.maxRugProbability * 100)}% [${currentAdjusted.learningPhase}]"
                    )
                )
                tags.add("blocked_high_rug_prob")
            } else if (!memeOnly) {
                tags.add("positive_ev")
                if (evResult.expectedPnlPct > 20) tags.add("high_ev")
                if (evResult.kellyFraction > 0.05) tags.add("kelly_favorable")
            }

            ErrorLogger.info("EV", "📊 ${ts.symbol}: ${evResult.summary()}")
        }

        var finalSize = proposedSizeSol * wrRecoveryQualityPenaltyMult  // V5.0.6710: soft non-collapse WR-recovery size penalty

        if (!memeOnly) finalSize = otherDeskPressure9881(finalSize, ts, candidate, laneName, laneScoreBanded,
            effectiveGateScore6025, blockReason, deepLearningDeficit, moderateLearningDeficit, canonicalWr,
            canonicalTargetWr, tags, checks)

        // V5.9.1358 — DAMAGE-CONTROL REMOVED (operator mandate: never throttle,
        // never cap-to-dust, never disable a lane). The old P0.6 gate slammed
        // size to a flat 0.02 micro on a 24-of-25 cadence whenever the meme
        // window was red — that is stealth-disabling a lane and stomping on the
        // brain's own predictive sizing. The correct mechanism is already live
        // below: UnifiedPolicyHead.conviction() scales size by the LEARNED
        // win-probability for THIS exact context, so capital concentrates on the
        // sweet spots and stays small (but never zero) in weak pockets — every
        // lane keeps trading and learning from trade one. We only OBSERVE the
        // window now (telemetry), shaping is the brain's job.
        try {
            if (com.lifecyclebot.engine.runtime.DamageControlGate.isActive()) {
                tags.add("dc_window_red_observed")
            }
        } catch (_: Throwable) { /* observe-only, never shapes */ }

        finalSize = applyEvidenceSizing9505(finalSize, ts, tradingModeTag, laneName, mode,
            candidateVersion7623, memeOnly, tags, checks)

        if (!memeOnly && blockReason == null && useKellySizing && evResult != null && !config.paperMode) {
            val kellyRecommendedSize = evResult.kellyFraction * kellyFraction

            if (kellyRecommendedSize > 0 && kellyRecommendedSize < finalSize) {
                val originalSize = finalSize
                finalSize = kellyRecommendedSize.coerceIn(0.003, maxKellySize)

                checks.add(
                    GateCheck(
                        "kelly_sizing",
                        true,
                        "Kelly: ${originalSize.format(4)} → ${finalSize.format(4)} (Kelly=${String.format("%.1f", evResult.kellyFraction * 100)}% × $kellyFraction)"
                    )
                )
                tags.add("kelly_sized")
            } else if (kellyRecommendedSize > finalSize * 1.5 && evResult.isPositiveEV) {
                val originalSize = finalSize
                finalSize = (finalSize * 1.25).coerceAtMost(maxKellySize)

                checks.add(GateCheck("kelly_boost", true, "Kelly boost: ${originalSize.format(4)} → ${finalSize.format(4)} (high +EV)"))
                tags.add("kelly_boosted")
            }
        }

        if (blockReason == null) {
            val minSize = if (config.paperMode) 0.001 else 0.01
            if (finalSize < minSize) {
                blockReason = "SIZE_TOO_SMALL"
                blockLevel = BlockLevel.SIZE
                checks.add(GateCheck("min_size", false, "size=$finalSize < $minSize"))
            } else {
                checks.add(GateCheck("min_size", true, null))
            }

            // V5.0.6928 §THE_COMPOUNDING_CEILING.
            //
            // This was `if (config.paperMode) 1.0 else 0.5` — two literals,
            // with no reference to how much money the account actually has.
            //
            // It is the LAST cap in the chain, so it overrides every lane's
            // own sizing work. CashGenerationAI computes
            // `MAX_POSITION_SOL(2.0) * walletScaleFactor` specifically so the
            // treasury lane can compound with a growing wallet; BlueChip
            // allows 1.00 with a 1.5x overshoot. In live mode all of that was
            // then truncated to 0.5 SOL by this line.
            //
            // So the bot structurally could not compound. However large the
            // wallet grew, every live position stayed <= 0.5 SOL — meaning the
            // edge per trade shrank as a fraction of equity with every
            // successful trade, and even a 26x runner moved the account by a
            // rounding error. A bot whose entire purpose is compounding had a
            // hard constant where its position sizing should have been.
            //
            // Fixed by reusing the formula CashGenerationAI already uses, so
            // there is ONE wallet-scaling pattern in the codebase rather than
            // a second invented one:
            //
            //     walletScaleFactor = (1 + balance * 0.05).coerceIn(1.0, 10.0)
            //
            // Floored at 1.0x, so this can only ever RAISE the cap and small
            // wallets behave exactly as they do today (at 1 SOL the live cap
            // moves 0.50 -> 0.525). At 10 SOL it is 0.75, at 50 SOL 1.75
            // (3.5% of equity), saturating at 5.0. Those are conservative
            // fractions of equity by any sizing standard.
            //
            // LIVE USES THE REAL WALLET BALANCE ONLY. CashGenerationAI carries
            // a hard-won comment about exactly this: a paper/virtual treasury
            // ledger "can show thousands of SOL while the wallet holds
            // pennies", and using maxOf(wallet, treasury) in live once
            // produced 20 SOL position sizes on a 0.07 SOL wallet. So this
            // reads WalletManager.cachedSolBalance() and nothing else, and
            // fails closed to the old constant if that read fails.
            //
            // PAPER IS LEFT AT 1.0 DELIBERATELY. Paper does not earn anything,
            // so scaling it buys no money — it only perturbs the size
            // distribution that every learner in the stack is training on.
            // The ceiling that costs real money is the live one.
            //
            // This does raise money at risk on a large live wallet. The
            // portfolio-level envelope is unchanged and still applies
            // (PortfolioHeatAI entry penalty / forced de-risk, the total
            // portfolio risk cap, and per-lane wallet caps).
            val maxSize = if (config.paperMode) {
                1.0
            } else {
                val liveBal6928 = try { WalletManager.cachedSolBalance() } catch (_: Throwable) { 0.0 }
                if (!liveBal6928.isFinite() || liveBal6928 <= 0.0) 0.5
                else 0.5 * (1.0 + liveBal6928 * 0.05).coerceIn(1.0, 10.0)
            }
            if (finalSize > maxSize) {
                finalSize = maxSize
                checks.add(GateCheck("max_size", true, "capped from $proposedSizeSol to $maxSize"))
                tags.add("size_capped")
            }
        }

        if (ts.source.isNotBlank()) tags.add("src:${ts.source}")
        if (ts.phase.isNotBlank()) tags.add("phase:${ts.phase}")

        val totalSoftPenalty = softPenaltyScore + behaviorPenalty
        val combinedSizeMultiplier = sizeMultiplier * behaviorSizeMultiplier
        val isAnyProbe = isProbeCandidate || behaviorProbe

        if (combinedSizeMultiplier < 1.0 && blockReason == null) {
            val originalSize = finalSize
            // V5.0.7403 — preserve the true shaped intent. Local floors here
            // turned an evidence collapse into a legal order before the canonical
            // resolver could inspect per-mint conviction. Minimum executable
            // policy belongs exclusively to OrderSizeResolver6441.
            finalSize = (finalSize * combinedSizeMultiplier).coerceAtLeast(0.0)
            checks.add(GateCheck("bootstrap_size_cut", true, "Size cut for probe: ${originalSize.format(4)} × ${combinedSizeMultiplier.format(2)} = ${finalSize.format(4)}"))
            tags.add("bootstrap_size_reduced")
        }

        // V5.9.10: Symbolic size bias — emotional state + edge strength shape sizing
        if (blockReason == null && kotlin.math.abs(symSizeAdj - 1.0) > 0.05) {
            val originalSize = finalSize
            finalSize = (finalSize * symSizeAdj).coerceAtLeast(0.0)
            checks.add(GateCheck("symbolic_size_bias", true,
                "Symbolic size ${originalSize.format(4)} × ${symSizeAdj.format(2)} = ${finalSize.format(4)} (mood=$symMood)"))
            tags.add("symbolic_sized")
        }
        // V5.9.10: Symbolic entry-bar bias — apply to quality-required confidence bar
        if (blockReason == null && kotlin.math.abs(symEntryAdj - 1.0) > 0.05) {
            tags.add("sym_entry:${"%.2f".format(symEntryAdj)}")
        }

        if (totalSoftPenalty > 0 && blockReason == null) {
            checks.add(GateCheck("bootstrap_penalty", true, "Total soft penalty: -${totalSoftPenalty}pts (applied to confidence eval)"))
            tags.add("bootstrap_penalized")
        }

        val antiChokeSoftening6026 = try { AntiChokeManager.isSoftening() } catch (_: Throwable) { false } || adaptiveRelaxationActive
        val fdgBrainChain6026 = try {
            FdgBrainChain.evaluate(
                lane = laneName,
                candidateScore = rawCandidateGateScore6025,
                laneScore = laneConsensusScore6025,
                policyAuthority = policyAuthority6025,
                metaCogMult = metaCogMult6025,
                orthogonalAgreement = orthogonal9505.agreement,
                orthogonalComposite = orthogonal9505.composite,
                cleanTrades = cleanStats6025?.totalTrades ?: 0,
                cleanWinRate = cleanStats6025?.winRate ?: 0.0,
                cleanPnlSol = cleanStats6025?.totalPnlSol ?: 0.0,
                profitFactor = cleanStats6025?.profitFactor ?: 0.0,
                commonSenseBlocked = false,
                commonSenseReason = null,
                antiChokeSoftening = antiChokeSoftening6026,
                pricedSetup = pricedSetup(candidateAdmission8136, laneName, floorLane7266),
            )
        } catch (_: Throwable) { null }
        if (memeOnly && fdgBrainChain6026 != null) {
            checks.add(GateCheck("fdg_brain_research", true, fdgBrainChain6026.compact))
        } else if (fdgBrainChain6026 != null) {
            tags.add("fdg_brain:${fdgBrainChain6026.verdict.name}")
            checks.add(GateCheck("fdg_brain_chain", true, fdgBrainChain6026.compact))
            try {
                PipelineHealthCollector.labelInc("FDG_BRAIN_CHAIN_6026_${fdgBrainChain6026.verdict.name}")
                if (fdgBrainChain6026.softenSoftBlocks) PipelineHealthCollector.labelInc("FDG_BRAIN_CHAIN_SOFTEN_6026")
                ForensicLogger.lifecycle("FDG_BRAIN_CHAIN_6026", "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$laneName ${fdgBrainChain6026.compact}")
            } catch (_: Throwable) {}
            val softBlockReason6026 = blockReason != null && blockReason != "PROBE_ONLY" &&
                blockLevel != BlockLevel.HARD &&
                !(blockReason ?: "").contains("HARD", ignoreCase = true) &&
                !(blockReason ?: "").contains("RUG", ignoreCase = true) &&
                !(blockReason ?: "").contains("TOKEN_MAP", ignoreCase = true) &&
                !(blockReason ?: "").contains("ROUTE", ignoreCase = true)
            if (softBlockReason6026 && fdgBrainChain6026.softenSoftBlocks) {
                val priorBlock6026 = blockReason ?: "soft_block"
                val priorSize6026 = finalSize
                blockReason = null
                blockLevel = null
                finalSize = (finalSize * fdgBrainChain6026.sizeMultiplier).coerceAtLeast(0.0)
                tags.add("fdg_brain_softened_block")
                tags.add("softened:${priorBlock6026.take(32)}")
                checks.add(GateCheck("fdg_brain_soften", true, "softened $priorBlock6026 via agreeability chain; size ${priorSize6026.format(3)}→${finalSize.format(3)}"))
                try { PipelineHealthCollector.labelInc("FDG_BRAIN_SOFTENED_BLOCK_6026") } catch (_: Throwable) {}
            } else if (blockReason == null && fdgBrainChain6026.verdict == FdgBrainChain.Verdict.CONFLICTED) {
                val priorSize6026 = finalSize
                finalSize = (finalSize * fdgBrainChain6026.sizeMultiplier).coerceAtLeast(0.0)
                tags.add("fdg_brain_conflict_sized")
                checks.add(GateCheck("fdg_brain_size", true, "conflicted chain size ${priorSize6026.format(3)}→${finalSize.format(3)} target=${fdgBrainChain6026.targetMode}"))
            } else if (blockReason == null && fdgBrainChain6026.verdict == FdgBrainChain.Verdict.ALIGNED && kotlin.math.abs(fdgBrainChain6026.compoundingMultiplier - 1.0) > 0.01) {
                val priorSize6027 = finalSize
                finalSize = (finalSize * fdgBrainChain6026.compoundingMultiplier).coerceAtLeast(0.0)
                tags.add("fdg_brain_target:${fdgBrainChain6026.targetMode}")
                checks.add(GateCheck("fdg_brain_compounding", true, "${fdgBrainChain6026.targetMode} compound ${priorSize6027.format(3)}→${finalSize.format(3)} mult=${fdgBrainChain6026.compoundingMultiplier.format(2)}"))
                try { PipelineHealthCollector.labelInc("FDG_BRAIN_COMPOUNDING_TARGET_6027_${fdgBrainChain6026.targetMode}") } catch (_: Throwable) {}
            }
        }

        // V5.0.7915 — Cortex v13 paper choice (v1 Phase 4); helper keeps evaluate() in budget (7720).
        if (config.paperMode && cortexPaperChoice7915(ts, candidate, specialistLane, laneName, blockReason, blockLevel, baseSignalMismatchIgnoredForLane, tags, checks)) {
            blockReason = null
            blockLevel = null
        }

        // V5.9.1486 — PROBE_ONLY IS AN APPROVED DUST BUY, NOT A BLOCK (matches the
        // canExecute() contract at the top of this file). Snapshot 5.0.3492 showed
        // PROBE_ONLY as the #1 reject reason (471) AND logged as SHITCOIN_FDG_HARD_VETO
        // — a direct contract violation. Cause: this recompute forced shouldTrade=false
        // whenever blockReason!=null, but PROBE_ONLY candidates legitimately carry a
        // non-null blockReason WITH shouldTrade=true (dust-size approved buy). The
        // SHITCOIN/MOONSHOT/etc lanes then saw !canExecute() and HARD-VETOED the exact
        // probes meant to flow at tiny size to gather bootstrap data. Treat PROBE_ONLY
        // as non-blocking here, identically to canExecute(). Any OTHER non-null
        // blockReason still forces shouldTrade=false; -15% floor + hardNo + genuine FDG
        // veto untouched.
        var shouldTrade = (blockReason == null || blockReason == "PROBE_ONLY") && (candidate.shouldTrade || baseSignalMismatchIgnoredForLane || "cortex_choice_7915" in tags)
        // V5.0.8203 — no silent terminal: a base signal that is merely not executable (candidate.shouldTrade=false with no
        // block of its own) is a named, staged refusal, not shouldTrade=false with blockReason=null.
        if (!shouldTrade && blockReason == null) {
            blockReason = unnamedBaseSignalTerminal8203(candidate, candidateAdmission8136, laneName, checks)
            blockLevel = BlockLevel.EDGE
        }

        if (!shouldTrade && blockReason != null) {
            recordBlock(blockReason)
        } else if (shouldTrade) {
            recordTradeExecuted()
        }

        if (adaptiveRelaxationActive) {
            tags.add("adaptive_relaxed")
        }

        val liveAdaptiveConf = getAdaptiveConfidence(isPaperMode = false, ts)

        val (approvalClass, approvalReason) = when {
            // V5.0.7217 §THE_CANDIDATE_WAS_CARRYING_ITS_OWN_REASON.
            //
            // 7213 stopped the seven gate call sites labelling a reasonless
            // block "ok". This is the same defect one level up, and it is now
            // the single largest bucket in the whole report — operator 5.0.7216:
            //
            //   FDG: allow=17 block=894
            //   top block reasons: FDG/blocked:: 874
            //   GATE_BLOCK/FDG PEPENOM blocked: candidate_shouldTrade_false
            //
            // 874 of 894 blocks, 98% of them, reported as
            // "candidate_shouldTrade_false" — which is not a reason, it is the
            // verdict restated. It says the candidate declined without saying
            // why, and REJECT_TAXONOMY_UNKNOWN_REVIEW_4425 then files the whole
            // lot as unclassifiable.
            //
            // `shouldTrade` is false here whenever this gate's OWN blockReason
            // is null and `candidate.shouldTrade` is false. In that branch the
            // local blockReason has nothing to say by construction — but
            // CandidateDecision has carried a `blockReason: String` field
            // since it was written, documented "Why blocked (empty if not
            // blocked)" (Models.kt:740), and nothing here ever read it. The
            // answer has been sitting on the object the whole time.
            //
            // The same snapshot shows what is in it: AATE_POLICY action=BLOCK
            // pWin=0.498 EV=-5.0, and preFdg=NO_BUY on the FDG rows. Those are
            // real, actionable causes — negative expected value, a pre-FDG
            // no-buy — and they have been invisible behind a tautology.
            //
            // The tautology survives only as the last resort, for a producer
            // that genuinely left the field blank. No gate decision changes:
            // this branch already blocked and still blocks.
            !shouldTrade -> ApprovalClass.BLOCKED to "blocked: ${
                blockReason
                    ?: candidate.blockReason.takeIf { it.isNotBlank() }
                    ?: run {
                        try {
                            PipelineHealthCollector.labelInc("FDG_CANDIDATE_BLOCKED_WITHOUT_REASON_7217")
                        } catch (_: Throwable) {}
                        "candidate_shouldTrade_false"
                    }
            }"
            !config.paperMode -> ApprovalClass.LIVE to "live mode approval (adaptive conf: ${liveAdaptiveConf.toInt()}%)"
            else -> {
                // V5.0.8535 §N-03 — the gate's own edge verdict (PaperBenchmark8535): a "C" legacy grade reads SKIP here and
                // LIVE still buys it on the 7431 evidence; paper filed the same decision EXPLORATION and refused it.
                val wouldPassLiveEdge = PaperBenchmark8535.edgePassedAsLive8535(checks)
                val wouldPassLiveQuality = candidate.setupQuality in listOf("A+", "A", "B", "C", "D")  // V5.0.8080 §PAPER_ACCEPTS_WHAT_LIVE_ACCEPTS: C/D are size-only in live (4099/4162)
                // V5.0.8525 — LIVE never hard-blocks on confidence (4296: "LOW-CONF ADAPTIVE_SIZE … no hard block", the size
                // is cut instead, in both modes). Paper's benchmark class demanded conf >= the live adaptive floor on top, so
                // every meme decision on a cold book (8522 PAPER: base=0.0, copilot floor 8 %) fell to EXPLORATION and the
                // 7548 economic approval refused it: NON_ECONOMIC_APPROVAL_7835 x512, paper meme buys 0 while LIVE bought the
                // same coins. Confidence stays in the reason; it is not a rule live does not apply.
                val wouldPassLiveConfidence = adjustedConfidence >= liveAdaptiveConf

                when {
                    // V5.0.8080 — soft-shape probes (danger zone / memory) are taken by LIVE at reduced size, so PAPER
                    // rehearses them. V5.0.8535 §N-03 — so is the low-confidence candidate: LIVE sizes it down (4296, the
                    // same adaptive-size branch as paper) and buys; the paper-only "confidence probe" class refused the
                    // repeat winner it meant to favour as NON_ECONOMIC_APPROVAL_7835 (PAPER_PROBE is no longer produced).
                    wouldPassLiveEdge && wouldPassLiveQuality -> {
                        ApprovalClass.PAPER_BENCHMARK to "benchmark: passes live rules (edge=$wouldPassLiveEdge quality=${candidate.setupQuality} conf=${adjustedConfidence.toInt()}%${if (wouldPassLiveConfidence) ">=" else "<"}${liveAdaptiveConf.toInt()}% sized-not-blocked)"
                    }
                    else -> {
                        val relaxedReasons = mutableListOf<String>()
                        if (!wouldPassLiveEdge) relaxedReasons.add("edge=${edgeVerdict.name}")
                        if (!wouldPassLiveQuality) relaxedReasons.add("quality=${candidate.setupQuality}")
                        if (!wouldPassLiveConfidence) relaxedReasons.add("conf=${adjustedConfidence.toInt()}%<${liveAdaptiveConf.toInt()}%")
                        ApprovalClass.PAPER_EXPLORATION to "exploration: relaxed ${relaxedReasons.joinToString(", ")}"
                    }
                }
            }
        }

        tags.add("class:${approvalClass.name}")

        // V5.9.806 — P0 Brain Consensus Gate hook.
        // Runs ONLY when shouldTrade is already TRUE and blockReason is null
        // (i.e., the existing logic would have allowed the trade). Can
        // therefore only DOWNGRADE an allow → block; can never upgrade
        // a block → allow. Wrapped in try-catch so any consensus-layer
        // bug cannot regress the existing decision path.
        var shouldTradeFinal = shouldTrade
        var blockReasonFinal = blockReason
        var blockLevelFinal = blockLevel
        try {
            if (shouldTrade && blockReason == null) {
                val modeTag = tradingModeTag?.name ?: "STANDARD"
                val report = BrainConsensusGate.evaluate(ts, fdgGateCandidate6025, modeTag)
                when (BrainConsensusGate.recordForAdmission(ts, report, tags, candidateAdmission8136, floorLane7266)) {
                    BrainConsensusGate.Verdict.HARD_BLOCK -> {
                        // V5.0.8687 — no paper-book override (8616's laneLeads8616 is gone: paper records never authorise LIVE).
                        // V5.0.8690 — learned, not fixed: the veto stands aside on LIVE only once its own graded refusals in
                        // this lane prove it refuses winners (GateOutcome8418, the bar every evidence door is retired on:
                        // 100+ graded, mean - SE > +2 % net, robust read). 8680: FUSED_LIVE_NEGATIVE refusals n20 +40.4 %
                        // wr45 % run25 %; this cannot fire before that record is long enough.
                        if (consensusVetoRetired8690(mode == TradeMode.LIVE, report.objections, specialistLane ?: modeTag)) {
                            tags.add("bcg_hard_block_retired_by_record_8690")
                        } else {
                            shouldTradeFinal = false
                            blockReasonFinal = consensusVetoReason8690(report.objections)
                            blockLevelFinal = BlockLevel.HARD
                        }
                    }
                    BrainConsensusGate.Verdict.SOFT_BLOCK -> {
                        // V5.0.7259 — the operator contract is unanimous
                        // positive support before entry. A SOFT_BLOCK is an
                        // explicit objection, not permission to buy smaller.
                        // Exploration belongs in shadow/replay/lab; canonical
                        // live positions fail closed here.
                        //
                        // V5.0.7262 — LIVE only. On the 7261 paper book the
                        // consensus soft-blocked 88% of a cold pipeline whose
                        // members (LosingPatternMemory, ForwardOutcomeModel,
                        // policy heads) had zero closes behind them; treating a
                        // bootstrap objection as a veto in PAPER is what stops
                        // the closes that would give those members evidence.
                        // Paper keeps the V5.9.1136 damp below: smaller, not
                        // never. Live keeps 7259.
                        //
                        // V5.0.7263 — operator: "it also has to allow trading."
                        // The 7259 hard block applies only once the oracle has
                        // PROVEN its edge (OracleEdgeProof7263): that is the
                        // point at which the learned stack has shown, on closes,
                        // that its objections are worth a veto. Until then a
                        // soft objection does what it did from V5.9.1136 to
                        // 7258 in both modes — shrinks the size. The 88% soft-
                        // block rate on the 7261 cold book came from members
                        // with zero closes behind them.
                        val oracleProven7263 = try {
                            com.lifecyclebot.engine.truth.OracleEdgeProof7263.tier() ==
                                com.lifecyclebot.engine.truth.OracleEdgeProof7263.Tier.PROVEN &&
                                com.lifecyclebot.engine.truth.OracleEdgeProof7263.mayRefuse9730()   // V5.0.9730 (R194)
                        } catch (_: Throwable) { false }
                        // V5.0.7380 — a live veto needs the oracle proven AND not degenerate
                        // (5.0.7377: it refused 762/762, reported DEGENERATE) AND at least two
                        // evidence-backed objections. One opinion — second scorer, sentience —
                        // shrinks the size as it does in paper; it does not refuse the trade.
                        val oracleDegenerate7380 = try {
                            com.lifecyclebot.engine.truth.PredictiveEntryOracle6915.isDegenerateNow7120()
                        } catch (_: Throwable) { true }
                        val evidenceObjections7380 = BrainConsensusGate.independentSoftEvidence9553(report.objections)
                        // V5.0.7548 — proven consensus evidence is mode-neutral authority.
                        if (oracleProven7263 && !oracleDegenerate7380 && evidenceObjections7380 >= 2) {
                            shouldTradeFinal = false
                            blockReasonFinal = "BRAIN_CONSENSUS_NOT_UNANIMOUS_7259:${report.objections.joinToString("+").take(120)}"
                            blockLevelFinal = BlockLevel.HARD
                            tags.add("bcg_soft_block_non_executable_7259")
                            try {
                                PipelineHealthCollector.labelInc("BRAIN_CONSENSUS_SOFT_BLOCK_NON_EXECUTABLE_7259")
                            } catch (_: Throwable) {}
                        } else {
                            tags.add("bcg_soft_block_damped_7263")
                            try {
                                PipelineHealthCollector.labelInc("BRAIN_CONSENSUS_SOFT_BLOCK_DAMPED_7263")
                            } catch (_: Throwable) {}
                        }
                        // V5.9.1136 — no longer pure telemetry. Soft objections now
                        // reduce size during WR deficit so learning changes behaviour
                        // without disabling the lane. Only a danger-bucket objection in
                        // a deep deficit with weak evidence becomes binding.
                        tags.add("bcg_objections:${report.objections.size}")
                        // V5.0.6863 §THE_POLICY_FAMILY_OF_THE_CONSENSUS_WAS_NEVER_FED —
                        // AdaptiveVetoConsensusAuthority6728 was built for exactly the
                        // state the operator diagnostic described: "Brain Consensus 82.2%
                        // SOFT_BLOCK, zero HARD_BLOCK. Unified Policy bias -0.83, still
                        // executing. Every advisory subsystem correctly identifies the
                        // toxic state and publishes an advisory; nobody hard-blocks."
                        // It hard-vetoes when >=3 INDEPENDENT signal families agree, and
                        // its POLICY family is precisely BRAIN_CONSENSUS_SOFT_BLOCK and
                        // UNIFIED_POLICY_BIAS_NEGATIVE — neither of which was raised
                        // anywhere in the tree. Of the four families only ADVISOR
                        // (Executor:10527/10567) and OUTCOME (FinalExecutionPermit:299)
                        // had a publisher, so before V5.0.6853 added CAPITAL the quorum
                        // of three was arithmetically unreachable and
                        // ExecutableOpenGate:2642 could never fire. The brain consensus —
                        // the loudest voice in that diagnostic — still had no way to
                        // reach the authority written to listen to it.
                        //
                        // This is evidence, not a veto: the signal decays in 5 minutes,
                        // is scoped to this mode/lane/mint, and only counts once for its
                        // whole family, so the soft damp below remains the primary
                        // response and admission stops only when two other independent
                        // families agree at the same time.
                        try {
                            com.lifecyclebot.engine.truth.AdaptiveVetoConsensusAuthority6728.raise(
                                com.lifecyclebot.engine.truth.AdaptiveVetoConsensusAuthority6728.Signal.BRAIN_CONSENSUS_SOFT_BLOCK,
                                mode = if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE",
                                lane = specialistLane?.trim()?.uppercase().orEmpty()
                                    .ifBlank { tradingModeTag?.name?.trim()?.uppercase().orEmpty() },
                                mint = ts.mint,
                                evidenceId = "BCG:${report.objections.sorted().joinToString("+").take(80)}",
                            )
                        } catch (_: Throwable) {}
                        // V5.0.7925 — the same LosingPatternMemory bucket already shrank size above
                        // (toxic_pattern_tactic_pivot / learned_bucket); it is not damped again here.
                        val hasDanger = report.objections.any { it.contains("LOSING_PATTERN_DANGER_ZONE") } &&
                            "toxic_pattern_tactic_pivot" !in tags && checks.none { it.name == "learned_bucket" }
                        val originalSize = finalSize
                        // V5.0.4089 — RE-EDUCATE damp (operator: "don't disable,
                        // re-educate, 2x-5x daily wallet growth"). Pre-4089 the
                        // non-deficit + danger damp was 0.90 (a token 10% cut)
                        // which let bleeders keep eating wallet. Real-world
                        // STANDARD|S0-10 (32L/7W mean -3.58%) lost -0.035 SOL on
                        // full-ish size. Strong damp on any danger objection
                        // forces the lane to learn from much smaller bets while
                        // remaining alive (proven-dead probe cadence below still
                        // catches catastrophic buckets at 0.02 dust). Never
                        // disables — the bucket keeps trading and re-educating.
                        val damp = when {
                            deepLearningDeficit && hasDanger -> 0.25
                            hasDanger                        -> 0.50
                            moderateLearningDeficit          -> 0.75
                            else                             -> 0.90
                        }
                        if (damp < 1.0) {
                            finalSize = (finalSize * damp).coerceAtLeast(0.01)
                            tags.add("bcg_size_damped")
                            checks.add(GateCheck("brain_consensus", true, "SOFT objections=${report.objections.size}; size ${originalSize.format(3)}→${finalSize.format(3)}"))
                        }
                        // V5.9.1355 P1 — PROVEN-DEAD TRAINABLE VETO binding. A
                        // statistically dead context blocks NORMAL-size entry but
                        // never permanently disables: off-cadence ticks shrink to a
                        // micro probe (0.02); the 1-in-25 cadence tick is allowed
                        // through at probe size so the bucket keeps learning.
                        // V5.9.1358 — PROVEN-DEAD no longer caps to dust on a
                        // cadence (operator mandate: never throttle/disable). The
                        // bucket being statistically weak is exactly what
                        // UnifiedPolicyHead already encodes via fwdPWin/meta
                        // conviction → it sizes this context DOWN on its own,
                        // smoothly, while still trading every tick so the bucket
                        // keeps learning where its sweet spot is. We only tag it
                        // for telemetry; the learned head owns the size.
                        // V5.9.1360 P0.3 — PROVEN-DEAD = NORMAL-SIZE VETO (operator
                        // directive, reconciled with the never-disable mandate). A
                        // statistically dead context (losses>=20, wins<=1, mean<0)
                        // must STOP causing normal-size damage — but it is NEVER
                        // disabled: it keeps trading at probe size so the bucket
                        // keeps learning and can heal. normalEntryBlocked → shrink
                        // to <=0.02; the 1-in-25 probeAllowed tick also rides at
                        // 0.02. Size-shape only — minimum 0.01, never zero. This is
                        // shaping, not a route-kill: the trade still opens.
                        if (report.provenDead) {
                            val beforeP = finalSize
                            if (report.normalEntryBlocked) {
                                // V5.0.6822: BrainConsensusGate.probeAllowed is always false
                                // (probe logic retired — exploration belongs in shadow/replay,
                                // not canonical capital). normalEntryBlocked is the only sizing
                                // path; the dead else-if branch has been removed.
                                finalSize = minOf(finalSize, 0.02).coerceAtLeast(0.01)
                                tags.add("bcg_proven_dead_normal_veto")
                                checks.add(GateCheck("brain_consensus_proven_dead", true, "PROVEN_DEAD normal-size vetoed → probe ${beforeP.format(3)}→${finalSize.format(3)} (learning stays open)"))
                            } else {
                                tags.add("bcg_proven_dead_observed")
                            }
                        }
                        val weakEvidence = candidate.setupQuality !in listOf("A+", "A", "B") && adjustedConfidence < 35.0 && candidate.entryScore < 25.0
                        if (hasDanger && deepLearningDeficit && weakEvidence) {
                            // V5.9.1321 — Train-First Learning Policy correction (Base44 directive).
                            // BrainConsensusGate "learned danger" is statistical evidence,
                            // not a hard safety failure. Route through FdgRouteVerdict.
                            val laneForRouting2 = (ts.position.tradingMode.ifBlank { "STANDARD" })
                            val scoreBand2 = try {
                                com.lifecyclebot.engine.LosingPatternMemory.bucketKey(
                                    laneForRouting2,
                                    effectiveGateScore6025.toInt()
                                ).substringAfter('|', "")
                            } catch (_: Throwable) { "" }
                            val routed2 = com.lifecyclebot.engine.learning.FdgRouteVerdict.routeLearnedDangerBucket(
                                lane = laneForRouting2,
                                scoreBand = scoreBand2,
                                evidenceLabel = "brain: ${report.objections.joinToString("+").take(80)}",
                            )
                            com.lifecyclebot.engine.learning.LanePolicy.noteRetrainingSample(laneForRouting2, scoreBand2)
                            if (!routed2.proceedToOpen) {
                                // V5.9.1325 — TRAIN-FIRST INVARIANT (BCG path).
                                // Operator: V3/FDG is final authority; never stop
                                // trading. BCG SOFT_BLOCK with learned danger is
                                // statistical, not safety — demote to micro paper
                                // probe (size 0.01) instead of vetoing the trade.
                                val originalSize3 = finalSize
                                finalSize = 0.01
                                tags.add("bcg_train_first_micro_probe")
                                tags.add("route:${routed2.verdict.tag}")
                                checks.add(GateCheck("brain_consensus_micro", true, "${routed2.routeReasonForLog} | TRAIN_FIRST_MICRO ${originalSize3.format(3)}→${finalSize.format(3)}"))
                                // V5.9.1322 — Build B: record as NoTradeObservation.
                                try {
                                    com.lifecyclebot.engine.learning.NoTradeObservationStore.recordBlock(
                                        mint = ts.mint,
                                        symbol = ts.symbol,
                                        lane = laneForRouting2,
                                        scoreBand = scoreBand2,
                                        score = effectiveGateScore6025.toInt(),
                                        confidence = adjustedConfidence.toInt(),
                                        entryLiqUsd = ts.lastLiquidityUsd,
                                        entryMcapUsd = ts.lastMcap,
                                        entryPrice = ts.lastPrice,
                                        source = ts.source.ifEmpty { "UNKNOWN" },
                                        blockReason = routed2.routeReasonForLog,
                                        verdictTag = routed2.verdict.tag,
                                    )
                                } catch (_: Throwable) {}
                            }
                        }
                    }
                    BrainConsensusGate.Verdict.ALLOW -> { /* normal path */ }
                }

                // V5.0.7697 §FEWER_LARGER_HIGHER_CONVICTION — LIVE CONVICTION GATE.
                // Operator: "less trades overall but higher conviction and higher
                // probability of profitability." A live entry now needs the
                // owning lane's own specialist brain to be eligible for this mint
                // when it holds an authoritative opinion. Statistical consensus has
                // already been resolved upstream. Paper is untouched.
                if (shouldTradeFinal && blockReasonFinal == null) {
                    try {
                        val live7697 = !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()
                        if (live7697) {
                            val lane7697 = specialistLane?.trim()?.uppercase().orEmpty()
                                .ifBlank { tradingModeTag?.name?.trim()?.uppercase().orEmpty() }
                            val conviction7697 = com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697
                                .convictionVerdict(ts.mint, lane7697)
                            if (!conviction7697.allow) {
                                shouldTradeFinal = false
                                blockReasonFinal = "LIVE_CONVICTION_7697:${conviction7697.reason.take(100)}"
                                blockLevelFinal = BlockLevel.CONFIDENCE
                                tags.add("live_conviction_refused_7697")
                                checks.add(GateCheck("live_conviction_7697", false, conviction7697.reason.take(120)))
                            } else {
                                tags.add("live_conviction_ok_7697")
                            }
                        }
                    } catch (_: Throwable) {}
                }

                // V5.9.1260 — AUTONOMOUS META-POLICY (deliberative layer).
                // Above the rule-based consensus gate sits a Thompson-sampling
                // policy that LEARNS the true win-prob of each decision-context
                // (lane × score-band × regime) from settled PnL and decides
                // explore-vs-exploit autonomously. It returns a CONVICTION
                // multiplier (soft-shape only, [0.55,1.45], never a veto, never
                // zero → volume never starved). Bootstrap-safe: neutral 1.0 until
                // a context has enough samples. The decision is stamped so the
                // settled outcome is credited back to the SAME context (closed
                // loop). Fail-open.
                if (shouldTradeFinal && blockReasonFinal == null) {
                    finalSize = learnedSuggestion9881(finalSize, ts, candidate, canonicalPrimaryLane6658,
                        laneScoreBanded, effectiveGateScore6025, candidateVersion7623, mode,
                        mlPrediction, evResult, symGreenLight, adjustedConfidence, tags, checks, memeOnly)
                }
            }
        } catch (_: Throwable) {
            // V5.0.7260 — unanimous-positive entry cannot treat a missing
            // consensus result as consent. Keep the runtime alive but fail
            // this candidate closed; later candidates may evaluate normally.
            // V5.0.7263 — a brain-layer exception is a fault in the brain
            // layer, not evidence about the candidate. Fail open in both modes
            // (the pre-7260 contract) and count it; the 7260 block applies
            // only once the oracle is PROVEN, when the stack has earned the
            // right to have its silence treated as a no.
            val oracleProvenExc7263 = try {
                com.lifecyclebot.engine.truth.OracleEdgeProof7263.tier() ==
                    com.lifecyclebot.engine.truth.OracleEdgeProof7263.Tier.PROVEN && com.lifecyclebot.engine.truth.OracleEdgeProof7263.mayRefuse9730()   // V5.0.9730 (R194)
            } catch (_: Throwable) { false }
            val oracleDegenerateExc7380 = try {
                com.lifecyclebot.engine.truth.PredictiveEntryOracle6915.isDegenerateNow7120()
            } catch (_: Throwable) { true }
            if (oracleProvenExc7263 && !oracleDegenerateExc7380 && !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) {
                shouldTradeFinal = false
                blockReasonFinal = "BRAIN_CONSENSUS_UNAVAILABLE_7260"
                blockLevelFinal = BlockLevel.HARD
                try { PipelineHealthCollector.labelInc("BRAIN_CONSENSUS_UNAVAILABLE_BLOCK_7260") } catch (_: Throwable) {}
            } else {
                try { PipelineHealthCollector.labelInc("BRAIN_CONSENSUS_UNAVAILABLE_FAIL_OPEN_7263") } catch (_: Throwable) {}
            }
        }

        // V5.9.1330 — LANE-POLICY EXECUTION WEIGHT (the dead-wiring bug, backtest-proven).
        // LanePolicy already encodes the EXACT verdicts the honest backtest replay reached:
        //   UNKNOWN     -> SHADOW_TRACK_ONLY  (execWeight 0.00)  == backtest "STOP TRADING"
        //   SHITCOIN    -> PAPER_MICRO        (execWeight 0.10)  (87 trades, sharpe -4.7 at full size)
        //   MANIPULATED -> PAPER_MICRO        (execWeight 0.10)
        //   MOONSHOT    -> REDUCED_SIZE       (execWeight 0.60)
        //   BLUECHIP/QUALITY/TREASURY -> NORMAL (1.00)  -- the proven winners stay full size.
        // But effectiveExecutionWeight() was only consulted inside the narrow
        // danger-bucket+deepDeficit+weakEvidence branch — a plain UNKNOWN/unclassified
        // token that wasn't in a "dangerous bucket" skipped the router entirely and
        // executed at FULL size. That is why the live log shows UNKNOWN entries (the
        // single biggest proven bleeder, n=87) still trading. Apply the lane-policy
        // weight to EVERY entry here as the final authoritative size word.
        // TRAIN-FIRST COMPLIANT: this SHAPES size (and routes SHADOW/TRAIN to ~0); it does
        // NOT hard-veto. Only State.INVALID_UNTRADEABLE zeroes size (unsafe data), which is
        // already in the original veto whitelist. Winners (NORMAL=1.00) are untouched.
        try {
            val lpScoreBand = com.lifecyclebot.engine.LosingPatternMemory.scoreBand(effectiveGateScore6025.toInt())
            val lpState = com.lifecyclebot.engine.learning.LanePolicy.effectiveState(laneName, lpScoreBand)
            val lpWeight = if (memeOnly && lpState != com.lifecyclebot.engine.learning.LanePolicy.State.INVALID_UNTRADEABLE) 1.0 else com.lifecyclebot.engine.learning.LanePolicy.effectiveExecutionWeight(laneName, lpScoreBand)
            // NORMAL_EXECUTION (weight 1.0) is a no-op; only damp when policy says so.
            if (lpState != com.lifecyclebot.engine.learning.LanePolicy.State.NORMAL_EXECUTION && lpWeight < 1.0) {
                val beforeLp = finalSize
                // V5.9.1358 — NEVER ZERO A LANE ON STRATEGY GROUNDS (operator mandate:
                // never disable, never shadow-only; learn the correct way to trade every
                // bucket from trade one). A weak/“dead” bucket trades SMALL, not never —
                // so the brain keeps getting real outcomes and can find the sweet spot
                // and trade back through it. Only genuine INVALID_UNTRADEABLE (unsafe /
                // unsellable data — already in the original veto whitelist) may zero out.
                val isTrueUntradeable = lpState == com.lifecyclebot.engine.learning.LanePolicy.State.INVALID_UNTRADEABLE
                val liveRuntime = try { com.lifecyclebot.engine.RuntimeModeAuthority.isLive() } catch (_: Throwable) { !config.paperMode }
                val liveParityMicro = liveRuntime && lpState == com.lifecyclebot.engine.learning.LanePolicy.State.PAPER_MICRO_EXECUTION
                // V5.9.1559 — PAPER_MICRO_EXECUTION is a paper/probe state name. In LIVE
                // it must NOT choke real execution down to the 0.01 SOL floor forever.
                // Treat it as reduced-size live execution: still cautious, but mirrors
                // paper decision volume/win-rate shape instead of becoming a live no-op.
                val shapeW = when {
                    isTrueUntradeable -> lpWeight
                    liveParityMicro   -> lpWeight.coerceAtLeast(0.35)
                    else              -> lpWeight.coerceAtLeast(0.05)
                }
                finalSize = (finalSize * shapeW).coerceAtLeast(if (isTrueUntradeable) 0.0 else if (liveParityMicro) 0.025 else 0.01)
                val lpLabel = if (liveParityMicro) "LIVE_REDUCED_FROM_${lpState.name}" else lpState.name
                tags.add("lane_policy:${lpLabel}×${"%.2f".format(shapeW)}")
                checks.add(GateCheck("lane_policy_weight", true,
                    "lane=$laneName band=$lpScoreBand state=${lpLabel} execW=${"%.2f".format(shapeW)} size ${beforeLp.format(3)}→${finalSize.format(3)}"))
                ErrorLogger.info("FDG", "🛞 LANE_POLICY_EXEC_WEIGHT ${ts.symbol} lane=$laneName band=$lpScoreBand ${lpLabel} ×${"%.2f".format(shapeW)} size ${beforeLp.format(3)}→${finalSize.format(3)}")
                // Train-First telemetry note for weak buckets — but we DO open the trade.
                com.lifecyclebot.engine.learning.LanePolicy.noteRetrainingSample(laneName, lpScoreBand)
                // ONLY genuinely untradeable (unsafe data) is routed no-open. Strategy
                // weakness NEVER stops the trade — the small size is the expression.
                if (isTrueUntradeable && shapeW <= 0.0) {
                    blockReasonFinal = blockReasonFinal ?: "LANE_POLICY_INVALID_UNTRADEABLE"
                    shouldTradeFinal = false
                }
            }
        } catch (_: Throwable) { /* lane policy must never break the entry pipeline */ }

        // V5.9.1333 — PERSONALITY TUNE → sizing multiplier (bounded ±15%).
        // Six-trait personality vector (paranoia/euphoria/discipline/aggression
        // /patience/loyalty) now shapes entry size. Fade FOMO when bot is
        // euphoric, size up when disciplined/aggressive. All bounded, fail-open.
        if (!memeOnly) try {
            val personalityMult = com.lifecyclebot.engine.PersonalityTraitMultipliers.sizingMultiplier()
            if (kotlin.math.abs(personalityMult - 1.0) > 0.005) {
                val beforeP = finalSize
                finalSize = (finalSize * personalityMult).coerceAtLeast(0.0)
                tags.add("personality:×${"%.2f".format(personalityMult)}")
                checks.add(GateCheck("personality_tune", true,
                    "sizeMult=${"%.2f".format(personalityMult)} size ${beforeP.format(3)}→${finalSize.format(3)}"))
            }
        } catch (_: Throwable) { /* personality tune must never break entry */ }

        recordCandidateSymbolicVerdict9321(ts)

        // V5.0.4526 — AATE core-size restoration / live dust-tuition guard.
        // The bot's core config is a real trade-size system (smallBuySol defaults
        // to 0.05 SOL). Several old train-first/probe paths can still collapse a
        // LIVE buy into 0.01–0.02 SOL, which is not a strategy pivot and cannot
        // compound the wallet. In live mode:
        //   • micro/probe/proven-dead semantics do NOT buy the same setup at dust;
        //     they must be handled upstream by AgenticStyleRouter/LaneToxicityGuard/
        //     LiveStylePivotRouter or observed without paying tuition.
        //   • ordinary multiplier stacking on a valid executable route is floored
        //     back to the AATE core buy floor.
        try {
            val liveRuntime4526 = try { com.lifecyclebot.engine.RuntimeModeAuthority.isLive() } catch (_: Throwable) { !config.paperMode }
            if (liveRuntime4526 && shouldTradeFinal && blockReasonFinal == null && finalSize > 0.0) {
                val coreFloor4526 = maxOf(
                    config.smallBuySol.takeIf { it.isFinite() && it > 0.0 } ?: 0.05,
                    com.lifecyclebot.data.BotConfig().smallBuySol,
                ).coerceIn(0.03, 0.20)
                // V5.0.7380 — only a proven-dead context is refused here. MICRO / PROBE /
                // TRAIN_FIRST tags are attached by live-only sizing paths (zero-confidence
                // probe, rugcheck-pending probe, early-launch probe, lane-policy micro),
                // whose 0.35x multipliers guarantee the size lands under the core floor —
                // so every tagged live entry was rejected while paper lifted the same
                // candidate. They are lifted to the core floor like any other entry.
                // V5.0.7743 — operator: "I dont want probe trades. they cost more than
                // they are worth." A live entry whose own sizing path wanted a probe
                // (train-first, proven-dead, starve, low-confidence copy, rugcheck
                // pending, weak lane policy) is refused at any size, not lifted.
                val dustTuitionTag4526 = tags.any { t -> isLiveProbeTag7743(t) }
                if (dustTuitionTag4526 || finalSize < coreFloor4526) {
                    val before4526 = finalSize
                    if (dustTuitionTag4526) {
                        shouldTradeFinal = false
                        blockReasonFinal = "LIVE_PROBE_REFUSED_7743:${tags.firstOrNull { t -> isLiveProbeTag7743(t) } ?: "probe"}"
                        blockLevelFinal = BlockLevel.SIZE
                        tags.add("live_dust_tuition_rejected_4526")
                        checks.add(GateCheck("live_core_size_floor", false, "micro/probe live dust ${before4526.format(4)} < core ${coreFloor4526.format(4)}; require strategy pivot instead of same-setup dust buy"))
                        try {
                            com.lifecyclebot.engine.learning.NoTradeObservationStore.recordBlock(
                                mint = ts.mint,
                                symbol = ts.symbol,
                                lane = laneName,
                                scoreBand = com.lifecyclebot.engine.LosingPatternMemory.scoreBand(effectiveGateScore6025.toInt()),
                                score = effectiveGateScore6025.toInt(),
                                confidence = adjustedConfidence.toInt(),
                                entryLiqUsd = ts.lastLiquidityUsd,
                                entryMcapUsd = ts.lastMcap,
                                entryPrice = ts.lastPrice,
                                source = ts.source.ifEmpty { "UNKNOWN" },
                                blockReason = blockReasonFinal ?: "LIVE_DUST_TUITION_REQUIRES_STRATEGY_PIVOT_4526",
                                verdictTag = "LIVE_DUST_TUITION_REJECTED_4526",
                            )
                        } catch (_: Throwable) {}
                    } else {
                        finalSize = coreFloor4526
                        tags.add("live_core_size_floor_4526")
                        checks.add(GateCheck("live_core_size_floor", true, "valid live route restored ${before4526.format(4)} → ${finalSize.format(4)} SOL"))
                    }
                }
            }
        } catch (_: Throwable) { /* live size contract must never break FDG */ }

        // V5.0.6552 — ONE IMMUTABLE NOTIONAL AUTHORITY.
        // The legacy intelligence sites above remain advisory inputs, but their
        // sequential multipliers must not compound the same WR/regime risk
        // repeatedly into a dust probe. Preserve the aggregate direction in a
        // bounded log-space band, then resolve the one executable notional.
        if (shouldTradeFinal && finalSize > 0.0 && proposedSizeSol > 0.0) {
            finalSize = shapeNotional9881(finalSize, proposedSizeSol, ts, specialistLane, laneName, config,
                memeOnly, tags, checks)
        }

        try { PipelineHealthCollector.labelInc(if (shouldTradeFinal) "FDG_POLICY_ALLOW_7835" else "FDG_POLICY_BLOCK_7835") } catch (_: Throwable) {}
        if (shouldTradeFinal) try {
            com.lifecyclebot.engine.truth.LaneScoreAdmission7308.confirmExecution7772(ts.mint, canonicalPrimaryLane6658, candidateVersion7623)
        } catch (_: Throwable) {}
        // Contributing desks supply evidence; only the sealed elected owner
        // emits FDG_ALLOW. A proposal cannot stamp approvals for other lanes.
        val aateEnvelope6512 = buildAateEnvelope9321(
            ts, candidate, checks, candidateVersion7623, laneName, canonicalPrimaryLane6658, mode,
            proposedSizeSol, finalSize, shouldTradeFinal, blockReasonFinal, effectiveGateScore6025, tags)
        if (aateEnvelope6512 != null) finalSize = aateEnvelope6512.sizeFinal
        // Seal only after every advisory input and the canonical envelope have
        // finished. Downstream paper/live execution must consume this value;
        // any market change requires a fresh ticket rather than mutation.
        val canonicalEconomicApproval7548 = when (mode) {
            TradeMode.LIVE -> approvalClass == ApprovalClass.LIVE
            TradeMode.PAPER -> approvalClass == ApprovalClass.PAPER_BENCHMARK
        }
        // V5.0.7848 — PolicySynthesizer is a contributor, not a second
        // entry authority after a specialist owner has already been selected.
        // Non-specialist/trunk paths retain its BLOCK semantics.
        val policyAllows7848 = specialistLane?.isNotBlank() == true || aateEnvelope6512?.action != "BLOCK"
        val pendingCash = shouldTradeFinal && canonicalEconomicApproval7548 && policyAllows7848 &&
            mode == TradeMode.LIVE && WalletManager.liveBuyBalancePending()
        if (pendingCash) WalletRecoveryReviews.waiting(ts.mint, tokens = false)
        if (pendingCash && blockReasonFinal == null) blockReasonFinal = "WALLET_BALANCE_REFRESH_PENDING_DEFER"
        val executableSize7835 = if (shouldTradeFinal && canonicalEconomicApproval7548 && policyAllows7848 && !pendingCash) {
            resolveExecutableSize7835(ts, canonicalPrimaryLane6658, finalSize, config, candidateVersion7623,
                proposedSizeSol, sizingReceipt9320)
        } else 0.0
        // V5.0.8209 — the admission's net-of-cost proof was quoted at proposedSizeSol; a materially different sealed size is re-quoted here.
        val sealedCostOk8209 = executableSize7835 <= 0.0 || sealedCostHolds8209(ts, canonicalPrimaryLane6658, candidateAdmission8136, executableSize7835, checks)
        if (!sealedCostOk8209 && blockReason == null) blockReason = "ADMISSION_COST_REQUOTE_FAILED_8209"

        return rememberFdgVerdict(fdgCacheKey, FinalDecision(
            shouldTrade = shouldTradeFinal &&
                canonicalEconomicApproval7548 &&
                policyAllows7848 && executableSize7835 > 0.0 && sealedCostOk8209,
            mode = mode,
            approvalClass = approvalClass,
            quality = candidate.finalQuality,
            confidence = adjustedConfidence,
            edge = edgeVerdict,
            blockReason = blockReasonFinal ?: when {
                !policyAllows7848 -> "CANONICAL_ENVELOPE_BLOCK_7835"
                shouldTradeFinal && !canonicalEconomicApproval7548 -> "NON_ECONOMIC_APPROVAL_7835"
                shouldTradeFinal && executableSize7835 <= 0.0 -> "SIZE_NOT_EXECUTABLE_7835"
                !shouldTradeFinal -> "FINAL_NOT_EXECUTABLE_UNNAMED_8203"  // V5.0.8203 — never a denied decision without a terminal
                else -> null
            },
            blockLevel = blockLevelFinal,
            sizeSol = executableSize7835,
            tags = tags,
            mint = ts.mint,
            symbol = ts.symbol,
            approvalReason = approvalReason,
            gateChecks = checks,
            effectiveEntryScore7687 = effectiveGateScore6025.toInt().coerceIn(0, 100),
            candidateVersion7835 = candidateVersion7623,
            canonicalLane7835 = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(canonicalPrimaryLane6658),
        ))
    }

    // 9880 failed Android verification on class load. Keep these branches out of evaluate.
    private fun learningThresholds9881(
        brain: BotBrain?, canonicalDecisive: Int, canonicalWr: Double, tradingModeTag: ModeSpecificGates.TradingModeTag?
    ): AdjustedThresholds {
        val brainTrades = brain?.getTradeCount() ?: 0
        val sessionTrades = currentConditions.totalSessionTrades
        val fluidTrades = try {
            FluidLearning.getTradeCount()
        } catch (_: Exception) {
            0
        }

        // V5.9.1476 (spec item 6) — canonical learning must be sourced from CLOSED
        // trade outcomes only, never from raw executed/attempted counts. learning_uses
        // (effectiveTradeCount) drives the learning-phase ladder; if it is allowed to
        // exceed the number of CLOSED canonical outcomes, the phase advances on trades
        // that have not actually produced a labelled win/loss yet (blocked/deferred/
        // probe/observation events were inflating brain/fluid). Cap learning_uses at
        // the canonical closed count whenever canonical data exists, so the ladder can
        // never run ahead of real settled outcomes. Before any canonical settles we
        // fall back to the learner counters so the bootstrap phase still progresses.
        val rawLearnerMax = maxOf(brainTrades, fluidTrades, canonicalDecisive)
        val effectiveTradeCount = if (canonicalDecisive > 0)
            minOf(rawLearnerMax, canonicalDecisive)
        else
            rawLearnerMax
        val rawExecutedCount = sessionTrades
        // V5.9.1136 — use canonical settled WR for FDG learning pressure.
        // BotBrain/Fluid counters can lag or represent only one learner; the journal
        // stats are what the operator sees and what actually proves/denies edge.
        val winRate = canonicalWr.takeIf { canonicalDecisive > 0 } ?: (brain?.getRecentWinRate() ?: 50.0)
        val adjusted = getAdjustedThresholds(effectiveTradeCount, winRate)

        val countersMatch = brainTrades == fluidTrades
        val executionMismatch = rawExecutedCount > effectiveTradeCount + 2
        val isPhaseTransition = effectiveTradeCount == 0 || effectiveTradeCount == 10 || effectiveTradeCount == 30 || effectiveTradeCount == 51

        if (isPhaseTransition || !countersMatch || executionMismatch) {
            // V5.9.1476 (spec item 6) — counters measure DISTINCT stages; a numeric
            // difference is EXPECTED, not a bug. Annotate each so the difference is
            // self-explaining instead of a bare LEARNING_MISMATCH alarm:
            //   executed   = raw buy attempts this session (incl. ones later closed)
            //   classified = BotBrain labelled outcomes (lags executed until close)
            //   fluid      = FluidLearning trade count (its own close cadence)
            //   canonical  = CLOSED journal decisive trades (the ground truth)
            //   learning_uses = phase-ladder input, now CAPPED at canonical closed
            // Only flag when learning_uses would EXCEED canonical closed outcomes —
            // that is the one combination that actually corrupts the ladder. With the
            // cap above that can no longer happen, so this becomes an explanatory
            // breakdown rather than a recurring warning.
            val counterDetail = "executed=$rawExecutedCount(attempts) | classified=$brainTrades(brain) | fluid=$fluidTrades(fluid) | canonical=$canonicalDecisive(closed) | learning_uses=$effectiveTradeCount(<=closed)"
            val learningOverrun = effectiveTradeCount > canonicalDecisive && canonicalDecisive > 0
            val mismatchNote = when {
                learningOverrun -> " ⚠️ LEARNING_OVERRUN ($counterDetail)"  // should be unreachable post-cap
                executionMismatch -> " ℹ️ EXECUTION_AHEAD: attempts outpace settled closes — normal in bootstrap ($counterDetail)"
                !countersMatch -> " ℹ️ COUNTER_BREAKDOWN ($counterDetail)"
                else -> ""
            }
            ErrorLogger.info(
                "FDG",
                "📊 Learning phase: ${adjusted.learningPhase} | learning_trades=$effectiveTradeCount | progress=${(adjusted.progress * 100).toInt()}% | conf=${adjusted.confidenceBase.toInt()}%" +
                    (if (tradingModeTag != null) " | mode=${tradingModeTag.name}" else "") +
                    mismatchNote
            )
        }
        return adjusted
    }

    private fun observeRich9881(
        ts: TokenState, tradingModeTag: ModeSpecificGates.TradingModeTag?, config: BotConfig, blocked: Boolean
    ) {
        try {
            val priorVerdict = try {
                com.lifecyclebot.engine.SymbolicVerdictRegistry.peek(ts.mint) ?: ""
            } catch (_: Throwable) { "" }
            val obsSource = when (tradingModeTag?.name) {
                "SHITCOIN" -> com.lifecyclebot.engine.TradeSource.SHITCOIN
                "MOONSHOT" -> com.lifecyclebot.engine.TradeSource.MOONSHOT
                "MANIP" -> com.lifecyclebot.engine.TradeSource.MANIP
                "EXPRESS" -> com.lifecyclebot.engine.TradeSource.EXPRESS
                "CYCLIC" -> com.lifecyclebot.engine.TradeSource.CYCLIC
                "COPY_TRADE", "COPYTRADE" -> com.lifecyclebot.engine.TradeSource.COPYTRADE
                "TREASURY" -> com.lifecyclebot.engine.TradeSource.TREASURY
                "BLUECHIP" -> com.lifecyclebot.engine.TradeSource.BLUECHIP
                "ALTTRADER", "MARKETS" -> com.lifecyclebot.engine.TradeSource.MARKETS
                else -> com.lifecyclebot.engine.TradeSource.V3
            }
            val obsMode = try {
                com.lifecyclebot.engine.TradeMode.valueOf(tradingModeTag?.name ?: "STANDARD")
            } catch (_: Throwable) {
                com.lifecyclebot.engine.TradeMode.STANDARD
            }
            val obsEnv = if (config.paperMode)
                com.lifecyclebot.engine.TradeEnvironment.PAPER
            else
                com.lifecyclebot.engine.TradeEnvironment.LIVE
            val richObs = BehaviorLearning.lookupRichTier(
                ts = ts,
                mode = obsMode,
                source = obsSource,
                env = obsEnv,
                symbolicVerdict = priorVerdict,
            )
            if (richObs.sampleSize > 0) {
                ErrorLogger.info(
                    "FDG",
                    "🔬 RICH-OBS ${ts.symbol}: n=${richObs.sampleSize} " +
                    "wr=${richObs.winRate.toInt()}% adj=${richObs.scoreAdjustment} " +
                    "conf=${(richObs.confidence * 100).toInt()}% " +
                    "legacy=${if (blocked) "BLOCK" else "OK"} " +
                    "verdict=${priorVerdict.take(20)}"
                )
            } else {
                // log misses sparsely (1 in 50) to confirm path is firing
                if ((System.currentTimeMillis() % 50L) == 0L) {
                    ErrorLogger.debug("FDG", "RICH-OBS ${ts.symbol}: no rich sample yet (sample<3)")
                }
            }
        } catch (t: Throwable) {
            ErrorLogger.debug("FDG", "rich-obs error: ${t.message?.take(80)}")
        }
    }

    private fun otherDeskPressure9881(
        initialSize: Double, ts: TokenState, candidate: CandidateDecision, laneName: String,
        laneScoreBanded: Int, effectiveGateScore6025: Double, blockReason: String?,
        deepLearningDeficit: Boolean, moderateLearningDeficit: Boolean, canonicalWr: Double, canonicalTargetWr: Double,
        tags: MutableList<String>, checks: MutableList<GateCheck>
    ): Double {
        var finalSize = initialSize
        // V5.0.4588 — LANE AUTO-PAUSE HARD-BLOCK (operator P0 tasks a + b).
        // Operator on 2026-02: 'EXPRESS needs to find the right strategy and
        // tokens to trade! ... MANIPULATED can be paused until llm lab proves
        // a strategy thats profitable and is introduced then unpaused'.
        // LaneAutoPauseGuard reads LiveProbabilityEngine.laneSnapshots() and
        // auto-pauses lanes that hit (n>=15 && wins=0) OR (n>=20 && wr<20% &&
        // ev<=-40%). Paused lanes are quarantined from LIVE admission until
        // an LLM Lab shadow-proof or operator manualResume(). Paper/sandbox
        // paths are unaffected. Fail-open on exception.
        if (blockReason == null) {
            try {
                // V5.0.6307 — REVERTED the V5.0.6304 paper-mode bypass.
                // Operator directive 2026-07: "just revert the lane unchoke.
                // isnt that the logical step". The V5.0.6304 unchoke opened
                // paper-mode admissions on toxic lanes (SHITCOIN|S0-10,
                // MOONSHOT|S26-40) and drove rolling 50-WR from ~70% to 14%
                // with a -81% paper drawdown. Restore the pre-6304 behaviour:
                // LaneAutoPauseGuard.statusFor() hard-blocks in BOTH paper
                // and live once a lane is flagged as toxic. The 6069 in-guard
                // isPaused() bypass is preserved for OTHER callers that want
                // paper-only sampling (LLM Lab shadow proof), but the FDG
                // production admission path returns to strict.
                val pauseState = LaneAutoPauseGuard.statusFor(laneName)
                // V5.0.8080 §EXACT_STRATEGY_BEATS_LANE_MIX. The lane's mixed record (every setup it traded) cut every
                // candidate to 35% and stamped a "pivot" that changed nothing about the trade: the same setup, smaller.
                // A coin whose OWN setup is proven paying in this lane (LanePlaybook7907.provenSetup8056, graded on that
                // setup's exits) is not the losing mix and keeps its size; everything else is still damped.
                // (helper kept outside evaluate(): this method is at the ART verifier's size limit)
                if (pauseState != null && laneMixExemptProven8080(ts, laneName, pauseState.lane, checks)) {
                } else if (pauseState != null) {
                    val pivoted6482 = try { com.lifecyclebot.engine.learning.TacticSwitcher.rotateForLanePressure(pauseState.lane, laneScoreBanded, "lane_auto_pause_${pauseState.reason}").name } catch (_: Throwable) { "UNKNOWN" }
                    finalSize = (finalSize * 0.35).coerceAtLeast(0.01)
                    checks.add(GateCheck("lane_auto_pivot", true, "${pauseState.lane} pressure n=${pauseState.sample} wr=${pauseState.wrPct.format(1)}% ev=${pauseState.evPct.format(1)}% tactic=$pivoted6482"))
                    tags.add("lane_auto_tactic_pivot")
                    tags.add("pause_reason:${pauseState.reason}")
                    try { PipelineHealthCollector.labelInc("LANE_AUTO_TACTIC_PIVOT_6482_${pauseState.lane}") } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }

        // V5.0.4586 — TOXIC-PATTERN HARD ADMISSION GATE (operator P0 "Rule 5").
        // Operator directive: "Hard block worst patterns, full size for ≥35% WR,
        // half size for no match". The existing LosingPatternMemory soft-shape
        // (lines below) covers the graceful-shrink path down to ×0.35, plus a
        // train-first micro-probe at 0.01 SOL. What was missing is a definitive
        // hard block for buckets that are proven-toxic beyond any reasonable
        // doubt (sample ≥ 30 with loss rate ≥ 90% and negative mean PnL).
        // These patterns have been consulted ≥30 times and lost 27+ of them —
        // continuing to fire micro-probes there is capital vandalism. Existing
        // ≥35% WR winners already receive full/enlarged size via
        // LiveStrategyTuner. Bootstrap-era buckets (n<30) still route through
        // the softer learning_recovery_shaped and train_first_micro_probe
        // paths, so scanner volume is preserved.
        if (blockReason == null) {
            try {
                val toxic = LosingPatternMemory.stats(laneName, laneScoreBanded)
                if (toxic.sample >= 30 && toxic.lossRatePct >= 90.0 && toxic.meanPnl <= -8.0 && !toxicExemptProven8080(ts, laneName)) {
                    val bucketId = try { LosingPatternMemory.bucketKey(laneName, laneScoreBanded) } catch (_: Throwable) { "$laneName|?" }
                    val pivoted6482 = try { com.lifecyclebot.engine.learning.TacticSwitcher.rotateForLanePressure(laneName, laneScoreBanded, "toxic_pattern_$bucketId").name } catch (_: Throwable) { "UNKNOWN" }
                    finalSize = (finalSize * 0.35).coerceAtLeast(0.01)
                    checks.add(GateCheck("toxic_pattern_tactic_pivot", true, "bucket $bucketId n=${toxic.sample} lossRate=${toxic.lossRatePct.format(1)}% tactic=$pivoted6482"))
                    tags.add("toxic_pattern_tactic_pivot")
                    tags.add("bucket:$bucketId")
                    try { PipelineHealthCollector.labelInc("TOXIC_PATTERN_TACTIC_PIVOT_6482") } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }

        // V5.9.1136 — make learning bite without choking scanner/lane volume.
        // When canonical WR is under phase target, learned losing buckets reduce size;
        // only deep-deficit + weak evidence in a proven danger bucket blocks execution.
        try {
            val bucket = LosingPatternMemory.stats(laneName, laneScoreBanded)  // V5.9.1299 lane score
            if (bucket.sample > 0) {
                val lossRate = bucket.lossRatePct
                val genericPressure = when {
                    bucket.isDangerous && deepLearningDeficit -> 0.35
                    bucket.isDangerous && moderateLearningDeficit -> 0.55
                    bucket.isDangerous -> 0.70
                    bucket.losses >= 5 && lossRate >= 65.0 && moderateLearningDeficit -> 0.75
                    else -> 1.0
                }
                // V5.9.1571 — tuning-only WR recovery. The dashboard shows matured
                // negative danger buckets (TREASURY|S0-10, SHITCOIN|S61+) still taking
                // meaningful losses. LosingPatternMemory already computes the loss-count
                // scaled multiplier (down to ×0.02), but FDG was only applying the weak
                // generic ×0.35/0.55/0.70 pressure. Compose both and take the stricter
                // soft-shape. No veto, no lane disable, no live/paper plumbing change.
                val learnedBucketMult = try { LosingPatternMemory.recommendedSizeMult(laneName, laneScoreBanded) } catch (_: Throwable) { 1.0 }
                // V5.0.6339 — PAPER↔LIVE DIVERGENCE PENALTY. Composed after
                // the historical minOf so a bucket that wins big on paper
                // but bleeds live gets shrunk EVEN WHEN combined stats are
                // neutral. Directly answers the operator's directive to
                // "back-test live failures against the paper learning."
                val divergenceMult = try { LosingPatternMemory.paperLiveDivergenceMult(laneName, laneScoreBanded) } catch (_: Throwable) { 1.0 }
                val basePressure = minOf(genericPressure, learnedBucketMult)
                val learnedPressure = minOf(basePressure, divergenceMult)
                if (learnedPressure < 1.0) {
                    val originalSize = finalSize
                    finalSize = (finalSize * learnedPressure).coerceAtLeast(0.01)
                    tags.add("learning_recovery_shaped")
                    tags.add("danger_bucket:${LosingPatternMemory.bucketKey(laneName, laneScoreBanded)}")
                    val divergenceTag = if (divergenceMult < 1.0) " · paperLiveDivMult=${divergenceMult.format(2)}" else ""
                    checks.add(GateCheck("learned_bucket", true, "bucket n=${bucket.sample} loss=${lossRate.toInt()}% mean=${bucket.meanPnl.format(1)}% wr=${canonicalWr.format(1)} target=${canonicalTargetWr.format(1)} mult=${learnedPressure.format(2)}$divergenceTag size ${originalSize.format(3)}→${finalSize.format(3)}"))
                    if (divergenceMult < 1.0) {
                        try {
                            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_PAPER_LIVE_DIVERGENCE_SHRINK_6339")
                        } catch (_: Throwable) {}
                    }
                    ErrorLogger.info("FDG", "🧠 LEARNING_RECOVERY_SHAPED ${ts.symbol} lane=$laneName bucket=${LosingPatternMemory.bucketKey(laneName, laneScoreBanded)} n=${bucket.sample} loss=${lossRate.toInt()}% mean=${bucket.meanPnl.format(1)}% wr=${canonicalWr.format(1)}/${canonicalTargetWr.format(1)} size×${learnedPressure.format(2)}$divergenceTag")
                }
                val weakEvidence = candidate.setupQuality !in listOf("A+", "A", "B") && candidate.aiConfidence < 35.0 && effectiveGateScore6025 < 25.0
                if (blockReason == null && bucket.isDangerous && deepLearningDeficit && weakEvidence) {
                    // V5.9.1321 — Train-First Learning Policy correction (Base44 directive).
                    // TRAINABILITY ≠ EXECUTABILITY. Danger buckets ROUTE to training;
                    // they do not hard-block. Only invalid/unsafe data hard-blocks.
                    val scoreBand = com.lifecyclebot.engine.LosingPatternMemory.bucketKey(laneName, laneScoreBanded).substringAfter('|', "")
                    val routed = com.lifecyclebot.engine.learning.FdgRouteVerdict.routeLearnedDangerBucket(
                        lane = laneName,
                        scoreBand = scoreBand,
                        evidenceLabel = "n=${bucket.sample} loss=${lossRate.toInt()}% wr=${canonicalWr.format(1)}/${canonicalTargetWr.format(1)}",
                    )
                    com.lifecyclebot.engine.learning.LanePolicy.noteRetrainingSample(laneName, scoreBand)
                    if (routed.proceedToOpen) {
                        val originalSize2 = finalSize
                        finalSize = (finalSize * routed.sizeMultiplier).coerceAtLeast(0.01)
                        tags.add("learning_evidence_required")
                        tags.add("route:${routed.verdict.tag}")
                        checks.add(GateCheck("learned_bucket_evidence", true, "${routed.routeReasonForLog} | size ${originalSize2.format(3)}→${finalSize.format(3)}"))
                    } else {
                        // V5.9.1325 — TRAIN-FIRST INVARIANT.
                        // Operator: "FDG is final authority. never stop trading.
                        // 1000+ quality trades/day. learn the right way."
                        // Even when the verdict says non-executable, demote to
                        // a micro paper probe (size 0.01) instead of blocking.
                        // Hard-safety failures are blocked by other gates above.
                        val originalSize2 = finalSize
                        finalSize = 0.01
                        tags.add("learning_evidence_required")
                        tags.add("route:${routed.verdict.tag}")
                        tags.add("train_first_micro_probe")
                        checks.add(GateCheck("learned_bucket_evidence", true, "${routed.routeReasonForLog} | TRAIN_FIRST_MICRO ${originalSize2.format(3)}→${finalSize.format(3)}"))
                        // V5.9.1322 — Build B: record this as a NoTradeObservation
                        // so SHADOW_TRACK / TRAIN_ONLY routes still feed the model.
                        try {
                            com.lifecyclebot.engine.learning.NoTradeObservationStore.recordBlock(
                                mint = ts.mint,
                                symbol = ts.symbol,
                                lane = laneName,
                                scoreBand = scoreBand,
                                score = effectiveGateScore6025.toInt(),
                                confidence = candidate.aiConfidence.toInt(),
                                entryLiqUsd = ts.lastLiquidityUsd,
                                entryMcapUsd = ts.lastMcap,
                                entryPrice = ts.lastPrice,
                                source = ts.source.ifEmpty { "UNKNOWN" },
                                blockReason = routed.routeReasonForLog,
                                verdictTag = routed.verdict.tag,
                            )
                        } catch (_: Throwable) {}
                    }
                }
            }
        } catch (_: Throwable) { /* fail-open: learned shaping must not starve execution */ }
        return finalSize
    }

    private fun shapeNotional9881(
        initialSize: Double, proposedSizeSol: Double, ts: TokenState, specialistLane: String?,
        laneName: String, config: BotConfig, memeOnly: Boolean, tags: MutableList<String>, checks: MutableList<GateCheck>
    ): Double {
        var finalSize = initialSize
        val rawShape6552 = (finalSize / proposedSizeSol).takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        // V5.0.7917 — Cortex v15 grades this shape and, once the stack is measured
        // without skill, stops it shrinking a proven-STRONG candidate.
        val boundedShape6552 = if (memeOnly) rawShape6552.coerceIn(0.35, 1.50) else com.lifecyclebot.engine.cortex.Cortex7885.sizeShape(
            ts, specialistLane?.trim()?.takeIf { it.isNotBlank() } ?: laneName,
            kotlin.math.exp(kotlin.math.ln(rawShape6552).coerceIn(kotlin.math.ln(0.35), kotlin.math.ln(1.50))), rawShape6552,
        ).let { shape ->
            // V5.0.8083 — a LIVE candidate admitted in a lane whose recent live book is proven losing carries the
            // lane's bounded negative prior as size, not as a refusal (LiveEdgeGate7877.Assessment8083). Bounded at
            // LiveTruth8064.LOSING_LANE_SIZE_FACTOR_8083, never zero; route-minimum promotion downstream still applies.
            val prior8083 = if (config.paperMode) 1.0 else try {
                com.lifecyclebot.engine.truth.LiveEdgeGate7877.sizeFactor8083(ts.mint, specialistLane?.trim()?.takeIf { it.isNotBlank() } ?: laneName)
            } catch (_: Throwable) { 1.0 }
            if (prior8083 < 1.0) {
                tags.add("live_lane_negative_prior_size_8083")
                try { PipelineHealthCollector.labelInc("FDG_LIVE_LANE_PRIOR_SIZE_8083") } catch (_: Throwable) {}
            }
            shape * prior8083
        }
        val beforeCanonical6552 = finalSize
        // V5.0.6827 §CANONICAL_NOTIONAL_OVERRODE_ABSOLUTE_CAPS — this block is
        // algebraically proposedSizeSol * clamp(finalSize/proposedSizeSol, 0.35, 1.50),
        // so re-deriving from the proposal discarded every ABSOLUTE size decision
        // taken above and re-inflated it to at least 0.35x the proposal:
        //   live cap (4261) 0.5 on a 2.0 proposal  -> 0.70 SOL, 40% OVER the live
        //   ceiling, while the max_size check still logged as passed
        //   train-first probe (3512/4529) 0.01 on a 0.40 proposal -> 0.14 SOL, 14x
        //   the intended micro probe, on a lane BCG flagged as statistically bad
        // The bounded shape exists to stop *relative* multipliers compounding into
        // dust, so it may move size up toward the proposal but must never breach an
        // absolute ceiling, nor re-inflate a size that was pinned deliberately.
        val absoluteCeiling6827 = if (config.paperMode) 1.0 else 0.5
        val sizePinnedAbsolute6827 = tags.any {
            it == "size_capped" ||
                it == "train_first_micro_probe" ||
                it == "bcg_train_first_micro_probe" ||
                it == "bcg_proven_dead_normal_veto"
        }
        finalSize = (proposedSizeSol * boundedShape6552)
            .coerceAtLeast(0.005)
            .coerceAtMost(absoluteCeiling6827)
        if (sizePinnedAbsolute6827 && finalSize > beforeCanonical6552) {
            finalSize = beforeCanonical6552
            tags.add("canonical_respected_absolute_pin_6827")
        }
        // V5.0.8988 — a LIVE meme ticket is not shaped below the doctrine's cost-clearing position (a paying door: 1.25x)
        finalSize = com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.baseFloored8988(finalSize, specialistLane?.trim()?.takeIf { it.isNotBlank() } ?: laneName, ts.mint, config.paperMode, sizePinnedAbsolute6827, absoluteCeiling6827)
        checks.add(GateCheck("canonical_notional_6552", true,
            "one bounded composite shape raw=${rawShape6552.format(3)} bounded=${boundedShape6552.format(3)} " +
                "size ${beforeCanonical6552.format(4)}→${finalSize.format(4)}"))
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_NOTIONAL_RESOLVED_6552")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "CANONICAL_NOTIONAL_RESOLVED_6552",
                "mint=${ts.mint.take(10)} lane=$laneName mode=${if (config.paperMode) "PAPER" else "LIVE"} " +
                    "proposal=${proposedSizeSol.format(5)} rawShape=${rawShape6552.format(4)} " +
                    "shape=${boundedShape6552.format(4)} final=${finalSize.format(5)}",
            )
        } catch (_: Throwable) {}
        return finalSize
    }

    private fun learnedSuggestion9881(
        initialSize: Double, ts: TokenState, candidate: CandidateDecision,
        canonicalPrimaryLane6658: String, laneScoreBanded: Int, effectiveGateScore6025: Double,
        candidateVersion7623: Long, mode: TradeMode,
        mlPrediction: com.lifecyclebot.ml.OnDeviceMLEngine.MLPrediction?,
        evResult: EVCalculator.EVResult?, symGreenLight: Double, adjustedConfidence: Double,
        tags: MutableList<String>, checks: MutableList<GateCheck>,
        memeOnly: Boolean
    ): Double {
        var finalSize = initialSize
        val researchChecks = if (memeOnly) mutableListOf<GateCheck>() else checks
        val learnedSuggestion = applyLearnedSizing(finalSize, ts, candidate, canonicalPrimaryLane6658,
            laneScoreBanded, effectiveGateScore6025, candidateVersion7623, mode,
            mlPrediction, evResult, symGreenLight, adjustedConfidence,
            if (memeOnly) mutableListOf() else tags, researchChecks)
        if (!memeOnly) finalSize = learnedSuggestion
        else researchChecks.lastOrNull { it.name == "forecast_entry_credit_9553" }?.let { checks.add(it) }
        return finalSize
    }

    private fun overlayAndSafety9881(
        ts: TokenState, candidate: CandidateDecision, laneName: String, mode: TradeMode,
        effectiveGateScore6025: Double, tags: MutableList<String>
    ): FinalDecision? {
        val overlayLane = laneName
        if (overlayLane != "STANDARD" && RuntimeConfigOverlay.isLaneDisabled(overlayLane)) {
            return FinalDecision(
                shouldTrade = false,
                mode = mode,
                approvalClass = ApprovalClass.BLOCKED,
                quality = candidate.setupQuality,
                confidence = candidate.aiConfidence,
                edge = EdgeVerdict.SKIP,
                blockReason = "RUNTIME_OVERLAY_LANE_DISABLED_$overlayLane",
                blockLevel = BlockLevel.HARD,
                sizeSol = 0.0,
                tags = listOf("runtime_overlay", "lane_disabled:$overlayLane"),
                mint = ts.mint,
                symbol = ts.symbol,
                approvalReason = "runtime overlay disabled lane $overlayLane",
                gateChecks = listOf(GateCheck("RUNTIME_OVERLAY", false, "lane_disabled=$overlayLane")),
            )
        }

        // V5.9.805 — operator audit Fix (β): record this candidate's V3
        // score in the WrRecoveryPartial rolling distribution. We do this
        // at the top of FDG (after candidate construction) because every
        // candidate that reaches FDG has already been scored by V3 — so
        // we're sampling the live regime distribution without pre-score
        // zeros. The auto-fit logic in WrRecoveryPartial.minScoreFloor()
        // then drops the floor by ~25 in thin regimes (median<15) so
        // sub-traders / FDG can collect samples instead of starving.
        try {
            val v3Score = effectiveGateScore6025.toInt()
            if (v3Score >= 0) com.lifecyclebot.engine.WrRecoveryPartial.recordV3Score(v3Score)
        } catch (_: Throwable) {}

        // V5.9.973 — z DGradeLooperTracker revival (was 0-caller).
        // TELEMETRY ONLY (no veto, no soft-shape yet). Records every
        // candidate so operator can see if D-grade looper churn is a
        // real volume/WR drag. Tag added when a D-grade mint has been
        // re-proposed >MAX times in the 2-minute window; FDG continues
        // to evaluate normally — block decision deferred until operator
        // confirms the signal is worth acting on.
        try {
            val q = candidate.setupQuality
            val cf = candidate.aiConfidence.toInt()
            com.lifecyclebot.v3.eligibility.DGradeLooperTracker.recordProposal(ts.mint, q, cf)
            if (com.lifecyclebot.v3.eligibility.DGradeLooperTracker
                    .shouldBlockDGradeLooper(ts.mint, q, cf)) {
                tags.add("d_grade_looper")
            }
        } catch (_: Throwable) {}

        // V5.9.766 — EMERGENT priority 3: upstream SafetyReady gate.
        // Operator forensics_20260515_161017 showed 17 BUY_FAILED
        // LIVE_BUY_BLOCKED_RISK[liveBuy.main] SAFETY_DATA_MISSING events
        // in a 1.28 s burst — every one fired by the executor's
        // LiveBuyAdmissionGate AFTER FDG had already approved the trade.
        // V5.9.765 added a 60 s per-mint dedupe at the executor gate.
        // V5.9.766 moves the safety-readiness check UPSTREAM so the
        // candidate is never dispatched to the executor at all when
        // the safety report is missing or stale — the cleanest fix
        // per the deferred ticket.
        //
        // PAPER mode is intentionally exempt — paper trades treat the
        // safety report as a scoring input, not a hard gate, so the
        // bot can keep learning even when rugcheck is slow / down.
        if (mode == TradeMode.LIVE) {
            val safetyAgeMs = System.currentTimeMillis() - ts.lastSafetyCheck
            val safetyMissing = ts.lastSafetyCheck == 0L
            val safetyStale = !safetyMissing && safetyAgeMs > LiveBuyAdmissionGate.SAFETY_STALE_MS
            // V5.9.776 — SAFETY_READ canonical-key trace.
            // Operator forensic spec V5.9.776 §1: every reader of the
            // safety report must log canonical key + found + ageMs +
            // reader so a key-mismatch regression is impossible to
            // hide. Throttled by shouldEmitSafetyReadyBlock dedupe so
            // we don't spam the forensic store at every tick.
            if ((safetyMissing || safetyStale) && shouldEmitSafetyReadyBlock(ts.mint)) {
                try {
                    val canonicalKey = com.lifecyclebot.data.CanonicalMint.normalize(ts.mint)
                    ForensicLogger.lifecycle(
                        "SAFETY_READ",
                        "key=${canonicalKey.take(10)} symbol=${ts.symbol} found=${!safetyMissing} ageMs=$safetyAgeMs reader=FDG verdict=${if (safetyMissing) "MISSING" else "STALE"}",
                    )
                } catch (_: Throwable) {}
            }
            if (safetyMissing || safetyStale) {
                val reason = if (safetyMissing) "SAFETY_NOT_READY_MISSING" else "SAFETY_NOT_READY_STALE"
                // V5.0.3894 — data-capture defer must schedule data capture.
                // FDG previously only logged SAFETY_NOT_READY_*; now it also queues
                // a synchronous BotService safety hydration for the next token pass.
                try { com.lifecyclebot.engine.SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_SAFETY_NOT_READY_REFRESH_REQUESTED") } catch (_: Throwable) {}

                // V5.0.6341 — DEMOTE STALE TO SOFT-SHAPE. The 6308-era
                // emergency snapshot showed 539 SAFETY_NOT_READY_STALE
                // hard-blocks in a single session, with safety age up
                // to 606 seconds because Birdeye rate limits (8823
                // BIRDEYE_SEED_SKIPPED_BUDGET events) and Helius
                // degradation stalled the refresh. Hard-blocking every
                // candidate on stale-but-previously-valid data while
                // the refresh path is throttled produced 52-204s bot
                // loop cycles and zero visible trades.
                //
                // Doctrine: never hard-block on strategy bleed OR on
                // provider degradation. STALE means we DID check
                // safety at least once and it passed — the token
                // fundamentals rarely change in the intervening 5-10
                // minutes, and the refresh has been requested in the
                // background. We proceed at reduced size (0.30× of
                // normal) so:
                //   - the candidate keeps flowing through the pipeline
                //   - the sample keeps growing so learning improves
                //   - if safety refreshes and reveals a real risk on
                //     the next cycle, the collapse guard / stop-loss
                //     catches it
                //
                // MISSING (never checked) stays a hard-block — that's
                // a genuine data-integrity risk, not just staleness.
                if (safetyStale && !safetyMissing) {
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_SAFETY_STALE_SOFT_SHAPED_6341")
                        ForensicLogger.lifecycle(
                            "FDG_SAFETY_STALE_SOFT_SHAPED_6341",
                            "mint=${ts.mint.take(10)} symbol=${ts.symbol} ageSec=${safetyAgeMs / 1000} action=soft_shape_030x_and_continue reason=refresh_backlogged_provider_degraded",
                        )
                    } catch (_: Throwable) {}
                    // Fall through — no hard-block return. Downstream
                    // pipeline continues and the sizing pass shrinks
                    // via FDG_SAFETY_STALE_SOFT_SHAPE_6341 mult (0.30).
                } else {
                    if (shouldEmitSafetyReadyBlock(ts.mint)) {
                        try {
                            ForensicLogger.lifecycle(
                                "FDG_BLOCKED_SAFETY_NOT_READY",
                                "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason ageSec=${safetyAgeMs / 1000} mode=LIVE",
                            )
                        } catch (_: Throwable) {}
                        ErrorLogger.info(
                            "FDG",
                            "🛡 UPSTREAM_SAFETY_GATE: ${ts.symbol} | $reason — candidate held back from executor",
                        )
                    }
                    return FinalDecision(
                        shouldTrade = false,
                        mode = mode,
                        approvalClass = ApprovalClass.BLOCKED,
                        quality = candidate.setupQuality,
                        confidence = candidate.aiConfidence,
                        edge = EdgeVerdict.SKIP,
                        blockReason = reason,
                        blockLevel = BlockLevel.HARD,
                        sizeSol = 0.0,
                        tags = listOf("upstream_safety_gate", reason.lowercase()),
                    mint = ts.mint,
                    symbol = ts.symbol,
                    approvalReason = "FDG upstream safety gate: $reason (live-mode hard block before executor)",
                    gateChecks = listOf(GateCheck("safety_ready_upstream", false, reason)),
                )
                }
            }
        }
        return null
    }

    private data class OrthogonalResult9505(val bonus: Int, val agreement: Double?, val composite: Double?)

    // Keep nullable signal state and its exception joins in this bounded method frame.
    private fun collectOrthogonal9505(
        ts: TokenState,
        candidate: CandidateDecision,
        geminiRiskScore: Double,
        narrativeAdjustment: Int,
        blocked: Boolean,
        tags: MutableList<String>,
        checks: MutableList<GateCheck>,
    ): OrthogonalResult9505 {
        var orthogonalBonus = 0
        var fdgOrthogonalAgreement6026: Double? = null
        var fdgOrthogonalComposite6026: Double? = null
        if (!blocked) {
            try {
                // V5.0.6478 — provider IO is forbidden in FDG. Cached Gemini
                // risk or neutral scoring feeds orthogonal assessment.
                val orthogonalAssessment = OrthogonalSignals.collectSignals(
                    ts = ts,
                    momentumScore = candidate.aiConfidence,
                    liquidityScore = if (ts.lastLiquidityUsd > 5000) 70.0 else if (ts.lastLiquidityUsd > 1000) 50.0 else 30.0,
                    whaleSignal = null,
                    timeScore = null,
                    narrativeScore = (geminiRiskScore + narrativeAdjustment * 5).coerceIn(0.0, 100.0),
                    patternMatchScore = try {
                        com.lifecyclebot.engine.TokenWinMemory.patternScoreForToken(ts.name ?: "", ts.symbol ?: "")
                    } catch (_: Throwable) { null },
                    marketRegimeScore = null,
                    topHolderPcts = emptyList(),
                    tokenReturns = ts.history.takeLast(10).zipWithNext { a, b ->
                        if (a.priceUsd > 0) ((b.priceUsd - a.priceUsd) / a.priceUsd) * 100 else 0.0
                    },
                    marketReturns = emptyList(),
                )

                val compositeScore = orthogonalAssessment.compositeScore
                val agreementRatio = orthogonalAssessment.agreementRatio
                fdgOrthogonalAgreement6026 = agreementRatio
                fdgOrthogonalComposite6026 = compositeScore

                orthogonalBonus = when {
                    agreementRatio >= 0.8 && compositeScore > 20 -> 5
                    agreementRatio >= 0.8 && compositeScore < -20 -> -5
                    agreementRatio < 0.5 -> -2
                    else -> 0
                }

                val presentSignals = orthogonalAssessment.signals.size
                checks.add(
                    GateCheck(
                        "orthogonal",
                        true,
                        "score=${compositeScore.toInt()} agree=${(agreementRatio * 100).toInt()}% signals=$presentSignals/8 bonus=$orthogonalBonus"
                    )
                )

                if (orthogonalBonus != 0) tags.add("orthogonal:$orthogonalBonus")
                if (agreementRatio >= 0.8) tags.add("signal_consensus")
            } catch (e: Exception) {
                checks.add(GateCheck("orthogonal", true, "skipped (error: ${e.message?.take(30)})"))
            }
        }

        return OrthogonalResult9505(orthogonalBonus, fdgOrthogonalAgreement6026, fdgOrthogonalComposite6026)
    }

    /**
     * 9505: Keep the existing evidence sizing sequence outside evaluate's register frame.
     * The block retains its original reads, bounds, receipt stamps and side-effect order.
     */
    private fun applyEvidenceSizing9505(
        initialSize: Double,
        ts: TokenState,
        tradingModeTag: ModeSpecificGates.TradingModeTag?,
        laneName: String,
        mode: TradeMode,
        candidateVersion7623: Long,
        memeOnly: Boolean,
        tags: MutableList<String>,
        checks: MutableList<GateCheck>,
    ): Double {
        var finalSize = initialSize
        val winMemoryMultiplier = if (memeOnly) 1.0 else try {
            val latestBuyPct = ts.history.lastOrNull()?.buyRatio?.times(100) ?: 50.0
            TokenWinMemory.getConfidenceMultiplier(
                mint = ts.mint,
                symbol = ts.symbol,
                name = ts.name,
                mcap = ts.lastMcap,
                liquidity = ts.lastLiquidityUsd,
                buyPercent = latestBuyPct,
                phase = ts.phase,
                source = ts.source,
            )
        } catch (_: Exception) {
            1.0
        }

        // V5.0.7925 — a negative memory read already shrank size via the memory
        // penalty (tags memory_penalized / memory_negative_soft_shape_4298); it is
        // not applied a second time here. The boost side is unchanged.
        if (winMemoryMultiplier != 1.0 && !(winMemoryMultiplier < 1.0 &&
                ("memory_penalized" in tags || "memory_negative_soft_shape_4298" in tags))) {
            val originalSize = finalSize
            finalSize = (finalSize * winMemoryMultiplier).coerceAtLeast(0.01)
            if (winMemoryMultiplier > 1.0) {
                tags.add("size_boosted_win_memory")
                checks.add(GateCheck("win_memory", true, "Size boosted ${originalSize.format(3)} → ${finalSize.format(3)} (memory=${winMemoryMultiplier.format(2)}x)"))

                if (TokenWinMemory.isKnownWinner(ts.mint)) {
                    val past = TokenWinMemory.getWinnerStats(ts.mint)
                    tags.add("REPEAT_WINNER")
                    checks.add(
                        GateCheck(
                            "repeat_winner",
                            true,
                            "🔥 REPEAT WINNER: ${past?.timesTraded ?: 0} trades, +${past?.totalPnl?.toInt() ?: 0}% total"
                        )
                    )
                }
            } else {
                tags.add("size_reduced_win_memory")
                checks.add(GateCheck("win_memory", true, "Size reduced ${originalSize.format(3)} → ${finalSize.format(3)} (dissimilar to winners)"))
            }
        }

        val liqSizeMultiplier = LiquidityDepthAI.getSizeMultiplier(ts.mint, ts.symbol)
        if (liqSizeMultiplier < 1.0) {
            val originalSize = finalSize
            finalSize = (finalSize * liqSizeMultiplier).coerceAtLeast(0.01)
            if (finalSize < originalSize) {
                tags.add("size_reduced_liq_depth")
                checks.add(GateCheck("liquidity_size", true, "Size adjusted ${originalSize.format(3)} → ${finalSize.format(3)} (depth=${liqSizeMultiplier.format(2)}x)"))
            }
        }

        val collectiveAdj = if (memeOnly) 0 else try {
            if (com.lifecyclebot.collective.CollectiveLearning.isEnabled()) {
                val marketSentiment = when {
                    ts.meta.emafanAlignment.contains("BULL") -> "BULL"
                    ts.meta.emafanAlignment.contains("BEAR") -> "BEAR"
                    else -> "NEUTRAL"
                }
                com.lifecyclebot.collective.CollectiveLearning.getPatternScoreAdjustment(
                    entryPhase = ts.phase.ifEmpty { "UNKNOWN" },
                    tradingMode = tradingModeTag?.name ?: "STANDARD",
                    discoverySource = ts.source.ifEmpty { "UNKNOWN" },
                    liquidityUsd = ts.lastLiquidityUsd,
                    emaTrend = marketSentiment
                )
            } else 0
        } catch (_: Exception) {
            0
        }

        if (collectiveAdj != 0) {
            val direction = if (collectiveAdj > 0) "boost" else "penalty"
            val multiplier = 1.0 + (collectiveAdj.toDouble() / 100.0)
            val originalSize = finalSize
            finalSize = (finalSize * multiplier).coerceAtLeast(0.01)

            tags.add("collective_${direction}")
            checks.add(GateCheck("collective_learning", collectiveAdj > 0, "🌐 Collective $direction: ${originalSize.format(3)} → ${finalSize.format(3)} (adj=$collectiveAdj)"))

            if (kotlin.math.abs(collectiveAdj) >= 20) {
                ErrorLogger.info("FDG", "🌐 COLLECTIVE: ${ts.symbol} | adj=$collectiveAdj | ${if (collectiveAdj > 0) "PROVEN_WINNER" else "KNOWN_LOSER"}")
            }
        }

        val crossTalkSignal = try {
            AICrossTalk.analyzeCrossTalk(ts.mint, ts.symbol, false, laneName)
        } catch (_: Exception) {
            null
        }

        if (crossTalkSignal != null && crossTalkSignal.sizeMultiplier.isFinite() &&
            crossTalkSignal.sizeMultiplier > 0.0 && crossTalkSignal.sizeMultiplier != 1.0 && finalSize.isFinite() && finalSize > 0.0) {
            val originalSize = finalSize
            finalSize = (finalSize * crossTalkSignal.sizeMultiplier).coerceAtLeast(minOf(originalSize, 0.01))
            if (finalSize != originalSize) {
                val direction = if (crossTalkSignal.sizeMultiplier > 1.0) "boosted" else "reduced"
                tags.add("size_${direction}_crosstalk")
                checks.add(
                    GateCheck(
                        "crosstalk_size",
                        true,
                        "Size $direction ${originalSize.format(3)} → ${finalSize.format(3)} (${crossTalkSignal.signalType.name})",
                        crossTalkEntry = AICrossTalk.stampEntrySignal(ts.mint, laneName, mode.name, candidateVersion7623,
                            ts.source, crossTalkSignal, tags),
                    )
                )
            }
        }

        // V5.0.7925 — the V5.9.931 swarm block that stood here read the same
        // CollectiveLearning pattern (phase x mode x source x liquidity x trend)
        // as getPatternScoreAdjustment above and shrank size a second time
        // (WR <= 20%: 0.7 x 0.6 = 0.42). The pattern is counted once, above.

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.934 — AI STARTUP COORDINATOR soft-shape (4th dormant subsystem).
        //
        // Operator V5.9.929 audit (audit_v5.9.928_dormant_intelligence.md):
        // AIStartupCoordinator.isTradingAllowed() has ZERO callers anywhere
        // in the codebase. Pre-934 the flag flipped, the bot never read it.
        // Pure dormant safety subsystem.
        //
        // Per doctrine #86: not a hard veto (AI degradation ≠ rug/freeze/
        // BlockFatal/SIZE_ZERO/-15% floor). Treat as soft-shape:
        //   isTradingAllowed = false (AI degraded/critical-failed) → size × 0.5
        //   isTradingAllowed = true  → 1.00 (no opinion)
        //
        // Paper mode bypass — per doctrine #87.1 (dropped signal = dropped
        // AGI sample), paper continues at full size so learning never stops
        // even when AI subsystems are degraded. Live mode honors the dim.
        //
        // Bounded floor 0.01; fail-open per FDG doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            if (mode == TradeMode.LIVE) {
                val aiReady = com.lifecyclebot.v3.core.AIStartupCoordinator.isTradingAllowed()
                if (!aiReady) {
                    val originalSize = finalSize
                    finalSize = (finalSize * 0.5).coerceAtLeast(0.01)
                    tags.add("size_reduced_ai_degraded")
                    checks.add(
                        GateCheck(
                            "ai_startup",
                            true,
                            "AI degraded — size reduced ${originalSize.format(3)} → ${finalSize.format(3)} (×0.5 soft-shape)"
                        )
                    )
                }
            }
        } catch (_: Throwable) { /* fail-open — startup coordinator is soft-shape only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.1378 (P0 #7) — DATA_DEGRADED SOFT-SHAPE.
        // Entry scores are only as trustworthy as the price/liquidity feeds.
        // When PRICE-CRITICAL providers (dexscreener/geckoterminal/birdeye) are
        // degraded, mcap/liq/score can be stale → entry is a blind bet. Per
        // doctrine #86 SOFT-SHAPE not hard veto; per #87.1 PAPER full-size so
        // learning never stops. LIVE size dampened ∝ #feeds down. Floor 0.01.
        // ═══════════════════════════════════════════════════════════════════
        try {
            if (mode == TradeMode.LIVE) {
                val snap = com.lifecyclebot.engine.ApiHealthMonitor.snapshot()
                val priceCritical = listOf("dexscreener", "geckoterminal", "birdeye")
                var degraded = 0
                val degradedNames = mutableListOf<String>()
                for (host in priceCritical) {
                    val hs = snap[host] ?: continue
                    val samples = hs.successes.get() + hs.failures4xx.get() + hs.failures5xx.get() + hs.networkErrors.get()
                    if (samples >= 8 && hs.successRate() < 0.50) { degraded++; degradedNames.add(host) }
                }
                if (degraded > 0) {
                    val dataMult = when (degraded) { 1 -> 0.75; 2 -> 0.50; else -> 0.35 }
                    val originalSize = finalSize
                    finalSize = (finalSize * dataMult).coerceAtLeast(0.01)
                    tags.add("size_reduced_data_degraded_${degraded}")
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FDG_DATA_DEGRADED_SOFTSHAPE|feeds=${degraded}") } catch (_: Throwable) {}
                    checks.add(GateCheck("data_degraded", true,
                        "Price feeds degraded (${degradedNames.joinToString(",")}) — size ${originalSize.format(3)} → ${finalSize.format(3)} (×$dataMult)"))
                }
            }
        } catch (_: Throwable) { /* fail-open — data-health is soft-shape only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.939 — TIER-MODULATED SOFT-SHAPE HELPER.
        //
        // The 5 Birdeye soft-shapes (V5.9.937-938) below all use a baseMult
        // computed from raw signal data. Pre-V5.9.939 the baseMult was
        // applied identically across tiers — a volatility-INSANE shape of
        // 0.60 hit a $500 micro the same as a $500M chip. That's wrong:
        //
        //   On a MICRO ($500-$50K): high volatility is EXPECTED. Damp the
        //   penalty. No social? Memes don't need socials. Damp the penalty.
        //
        //   On a SCALED+ ($50M+): high volatility is CATASTROPHE. Amplify
        //   the penalty. No social? Massive red flag. Amplify the penalty.
        //
        // tierShape(baseMult, mcapUsd):
        //   - For penalty shapes (baseMult < 1.0):
        //       MICRO     → softer penalty   (mult moves toward 1.0)
        //       STANDARD  → 0.85× of penalty distance
        //       GROWTH    → exact baseMult (neutral)
        //       SCALED    → 1.15× of penalty distance
        //       BLUECHIP  → 1.30× of penalty distance (mult further from 1.0)
        //
        //   - For bonus shapes (baseMult > 1.0):
        //       MICRO     → mild dampening  (rapid-pump bonuses are dime-a-dozen)
        //       BLUECHIP  → amplified       (rare high-quality survivors deserve more)
        //
        // Floor 0.40, ceiling 1.30 to keep composed product safe under
        // multiple stacked penalties on the same token.
        // ═══════════════════════════════════════════════════════════════════
        val candidateMcap = ts.lastMcap
        fun tierShape(baseMult: Double, mcap: Double): Double {
            if (mcap <= 0.0) return baseMult            // unknown, no opinion
            val tierBias = when {
                mcap <      50_000.0 -> 0.55            // MICRO   dampen 45%
                mcap <     500_000.0 -> 0.85            // STANDARD dampen 15%
                mcap <   5_000_000.0 -> 1.00            // GROWTH  neutral
                mcap <  50_000_000.0 -> 1.15            // SCALED  amplify 15%
                else                 -> 1.30            // BLUE    amplify 30%
            }
            // distance from 1.0 (penalty if neg, bonus if pos)
            val delta = baseMult - 1.0
            val scaled = delta * tierBias
            return (1.0 + scaled).coerceIn(0.40, 1.30)
        }

                // ═══════════════════════════════════════════════════════════════════
        // V5.9.937 — BIRDEYE SECURITY TRUST soft-shape (5th dormant subsystem).
        //
        // Operator upgraded to Birdeye Starter ($99/mo) 2026-05-19, which
        // unlocks /defi/token_security. BirdeyeSecurityProvider has existed
        // since V5.9.910 with FULL scoring logic (top10HolderPct, freeze
        // authority, transferFeeEnable, mutableMetadata, fakeToken, creator
        // concentration, LP lock, jupStrict) — but ZERO callers because the
        // free tier 401'd every request. Pure dormant safety subsystem.
        //
        // Trust score is in [0.5, 1.0]:
        //   1.00 = clean (no flags, jupStrict, low concentration)
        //   0.50 = floor (multiple flags, e.g. freeze+honeypot+top10>80%)
        //
        // Shape (per doctrine #86 — soft-shape only, no veto):
        //   trust >= 0.95 (clean)                → size × 1.10
        //   trust >= 0.80 (low risk)             → 1.00 (no opinion)
        //   trust >= 0.65 (medium risk)          → size × 0.80
        //   trust <  0.65 (high risk)            → size × 0.60
        //
        // Bounded floor 0.01 SOL. Never blocks (rug/freeze/honeypot are
        // already hard-vetoed by SecurityGuard upstream — this is incremental
        // shaping on the survivors). Fail-open per FDG doctrine.
        //
        // Paper mode INCLUDED: per doctrine #87.1 we want paper to learn
        // from security signals too. The fetch is cached 30min so each
        // unique mint costs ≤1 Birdeye CU per half-hour (well under budget).
        // ═══════════════════════════════════════════════════════════════════
        try {
            // peekCached avoids triggering a network fetch from inside FDG
            // (FDG is sync and hot — fetches happen async upstream during
            // scanner/V3 intake). If not cached, neutral 1.0.
            val secSnapshot = com.lifecyclebot.engine.BirdeyeSecurityProvider.peekCached(ts.mint)
            if (secSnapshot != null) {
                val trust = secSnapshot.trust
                val secMult = when {
                    trust >= 0.95 -> 1.10
                    trust >= 0.80 -> 1.00
                    trust >= 0.65 -> 0.80
                    else          -> 0.60
                }
                val tieredSecMult = tierShape(secMult, candidateMcap)
                if (tieredSecMult != 1.00) {
                    val originalSize = finalSize
                    finalSize = (finalSize * tieredSecMult).coerceAtLeast(0.01)
                    val direction = if (tieredSecMult > 1.0) "boosted" else "reduced"
                    tags.add("size_${direction}_birdeye_security")
                    val flags = buildList {
                        if (secSnapshot.freezeAuth) add("freeze")
                        if (secSnapshot.mutableMeta) add("mutable_meta")
                        if (secSnapshot.honeypot) add("honeypot")
                        if (secSnapshot.top10Pct > 0.40) add("top10=${(secSnapshot.top10Pct*100).toInt()}%")
                        if (secSnapshot.jupStrict) add("jup_strict")
                    }.joinToString(",").ifBlank { "none" }
                    checks.add(
                        GateCheck(
                            "birdeye_security",
                            true,
                            "Trust ${"%.2f".format(trust)} (flags=$flags) — size $direction ${originalSize.format(3)} → ${finalSize.format(3)}"
                        )
                    )
                }
            }
        } catch (_: Throwable) { /* fail-open — security is soft-shape only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.937 — BIRDEYE TRADE-DATA flow-imbalance soft-shape.
        //
        // Birdeye Starter unlocks /defi/v3/token/trade-data/single which
        // returns 5m/30m/1h/2h/4h/8h/24h buy/sell counts + volume splits
        // in ONE call. This is high-value flow data that we previously
        // synthesised from DexScreener 1h aggregates (much coarser).
        //
        // Signal: 30-minute buy/sell imbalance ratio.
        //   buyRatio = buys30m / (buys30m + sells30m)
        //   buyRatio >= 0.70 → strong accumulation → size × 1.15
        //   buyRatio >= 0.60 → mild accumulation   → size × 1.05
        //   buyRatio in 0.40..0.60 → balanced      → 1.00
        //   buyRatio <  0.40 → distribution        → size × 0.85
        //   buyRatio <  0.30 → heavy distribution  → size × 0.70
        //
        // Requires min volume floor (10 trades / $500 USD in 30m) to avoid
        // shaping on noise. Cached via BirdeyeTradeDataProvider (similar to
        // security — 30s cache TTL because trade data is fresher than sec).
        //
        // Bounded floor 0.01; fail-open per doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val tradeSnapshot = com.lifecyclebot.engine.BirdeyeTradeDataProvider.peekCached(ts.mint)
            if (tradeSnapshot != null) {
                val totalTrades30m = tradeSnapshot.buys30m + tradeSnapshot.sells30m
                if (totalTrades30m >= 10 && tradeSnapshot.volume30m >= 500.0) {
                    val buyRatio = tradeSnapshot.buys30m.toDouble() / totalTrades30m
                    val flowMult = when {
                        buyRatio >= 0.70 -> 1.15
                        buyRatio >= 0.60 -> 1.05
                        buyRatio <= 0.30 -> 0.70
                        buyRatio <= 0.40 -> 0.85
                        else             -> 1.00
                    }
                    val tieredFlowMult = tierShape(flowMult, candidateMcap)
                    if (tieredFlowMult != 1.00) {
                        val originalSize = finalSize
                        finalSize = (finalSize * tieredFlowMult).coerceAtLeast(0.01)
                        val direction = if (tieredFlowMult > 1.0) "boosted" else "reduced"
                        tags.add("size_${direction}_flow_imbalance")
                        checks.add(
                            GateCheck(
                                "flow_imbalance_30m",
                                true,
                                "buyRatio=${"%.0f".format(buyRatio*100)}% (b=${tradeSnapshot.buys30m}/s=${tradeSnapshot.sells30m} vol=\$${tradeSnapshot.volume30m.toInt()}) — size $direction ${originalSize.format(3)} → ${finalSize.format(3)}"
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) { /* fail-open — flow shape is advisory only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.938 — BIRDEYE VOLATILITY REGIME soft-shape (size-by-volatility).
        //
        // /defi/v3/price/stats/single returns 30m/1h/24h min/max/stddev.
        // Stddev as a % of price classifies the regime. Calm tokens with
        // tight ranges deserve larger size; insane tokens need smaller.
        //
        //   CALM      < 1%  → × 1.10
        //   NORMAL    1-3%  → × 1.00
        //   CHOPPY    3-6%  → × 0.85
        //   VOLATILE  6-12% → × 0.70
        //   INSANE    > 12% → × 0.60
        //
        // Cached 30min by BirdeyePriceStatsProvider. Paper included
        // (doctrine #87.1). Fail-open per FDG doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val statsSnap = com.lifecyclebot.engine.BirdeyePriceStatsProvider.peekCached(ts.mint)
            if (statsSnap != null) {
                val (regime, volMult) = statsSnap.volatilityRegime()
                val tieredVolMult = tierShape(volMult, candidateMcap)
                if (tieredVolMult != 1.00 && regime != "UNKNOWN") {
                    val originalSize = finalSize
                    finalSize = (finalSize * tieredVolMult).coerceAtLeast(0.01)
                    val direction = if (tieredVolMult > 1.0) "boosted" else "reduced"
                    tags.add("size_${direction}_volatility_${regime.lowercase()}")
                    checks.add(
                        GateCheck(
                            "volatility_regime",
                            true,
                            "Regime=$regime — size $direction ${originalSize.format(3)} → ${finalSize.format(3)} (×${"%.2f".format(volMult)})"
                        )
                    )
                }
            }
        } catch (_: Throwable) { /* fail-open — volatility shape is advisory only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.938 — FRESH DEPLOY soft-shape (age-based size discipline).
        //
        // /defi/token_creation_info returns the actual deploy timestamp.
        // Tokens < 1h old are highly volatile and prone to honeypot/dump.
        // Tokens > 24h old that survived are more mature.
        //
        //   age <  1h  → × 0.75 (fresh deploy, smaller size)
        //   age <  6h  → × 0.90
        //   age <  24h → × 1.00 (no opinion)
        //   age >= 24h → × 1.05 (mild boost for survivors)
        //   age >= 72h → × 1.10
        //
        // Note: this complements (does not replace) the existing
        // addedToWatchlistAt-based age logic. addedToWatchlistAt is when
        // WE saw it; createdAtMs is when it was DEPLOYED. Big difference
        // for tokens we discover late.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val creationInfo = com.lifecyclebot.engine.BirdeyeCreationInfoProvider.peekCached(ts.mint)
            if (creationInfo != null) {
                val ageH = creationInfo.ageHours()
                if (ageH >= 0.0) {
                    val ageMult = when {
                        ageH < 1.0  -> 0.75
                        ageH < 6.0  -> 0.90
                        ageH < 24.0 -> 1.00
                        ageH < 72.0 -> 1.05
                        else        -> 1.10
                    }
                    val tieredAgeMult = tierShape(ageMult, candidateMcap)
                    if (tieredAgeMult != 1.00) {
                        val originalSize = finalSize
                        finalSize = (finalSize * tieredAgeMult).coerceAtLeast(0.01)
                        val direction = if (tieredAgeMult > 1.0) "boosted" else "reduced"
                        tags.add("size_${direction}_age_${ageH.toInt()}h")
                        checks.add(
                            GateCheck(
                                "deploy_age",
                                true,
                                "Age=${"%.1f".format(ageH)}h — size $direction ${originalSize.format(3)} → ${finalSize.format(3)} (×${"%.2f".format(ageMult)})"
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) { /* fail-open — age shape is advisory only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.938 — TOKEN SOCIAL DEPTH soft-shape.
        //
        // /defi/v3/token/meta-data/single returns twitter/telegram/discord/
        // website + coingeckoId. Token social channel count is a weak but
        // real quality proxy — devs willing to put their face on multiple
        // channels are less likely to rug.
        //
        //   coingecko_id present (listed)   → × 1.10 (high-quality survivor)
        //   3+ social channels populated    → × 1.05
        //   2 channels                      → × 1.00
        //   1 channel                       → × 0.95
        //   0 channels (no socials at all)  → × 0.85
        // ═══════════════════════════════════════════════════════════════════
        try {
            val meta = com.lifecyclebot.engine.BirdeyeMetaDataProvider.peekCached(ts.mint)
            if (meta != null) {
                val sc = meta.socialChannelCount()
                val socialMult = when {
                    meta.isListed() -> 1.10
                    sc >= 3         -> 1.05
                    sc == 2         -> 1.00
                    sc == 1         -> 0.95
                    else            -> 0.85
                }
                val tieredSocialMult = tierShape(socialMult, candidateMcap)
                if (tieredSocialMult != 1.00) {
                    val originalSize = finalSize
                    finalSize = (finalSize * tieredSocialMult).coerceAtLeast(0.01)
                    val direction = if (tieredSocialMult > 1.0) "boosted" else "reduced"
                    val tagFlag = if (meta.isListed()) "listed" else "${sc}ch"
                    tags.add("size_${direction}_social_$tagFlag")
                    checks.add(
                        GateCheck(
                            "social_depth",
                            true,
                            "Socials=$sc${if (meta.isListed()) " +CG" else ""} — size $direction ${originalSize.format(3)} → ${finalSize.format(3)} (×${"%.2f".format(socialMult)})"
                        )
                    )
                }
            }
        } catch (_: Throwable) { /* fail-open — social shape is advisory only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.939 PHASE 5 — TIER-AWARE SAFETY SOFT-SHAPE.
        //
        // ScalingMode.Tier defines per-tier safety requirements:
        //   MICRO         rugcheck 70, no LP-lock req, no CG-listed req
        //   STANDARD      rugcheck 72, no LP-lock req, no CG-listed req
        //   GROWTH        rugcheck 80, LP-locked required, top-holder<30%
        //   SCALED        rugcheck 85, LP-locked + CG-listed required
        //   INSTITUTIONAL rugcheck 90, LP-locked + CG-listed required
        //
        // Pre-V5.9.939 these per-tier requirements were INERT — defined in
        // ScalingMode but never enforced anywhere. Hard-vetoing them now
        // would violate doctrine #86 ("help, don't hinder"). Instead we
        // apply them as size-dampening SOFT-SHAPES — a token that should
        // be tier GROWTH but lacks LP-lock gets a smaller position, not
        // a veto. This matches existing FDG soft-shape pattern.
        //
        // Fail-open per FDG doctrine.
        // ═══════════════════════════════════════════════════════════════════
        try {
            val tier = com.lifecyclebot.engine.ScalingMode.tierForToken(
                liquidityUsd = ts.lastLiquidityUsd,
                mcapUsd = candidateMcap,
            )
            val tierSafetyPenalties = mutableListOf<String>()
            var tierSafetyMult = 1.0

            // LP-lock requirement (GROWTH+)
            if (tier.requireLpLock90) {
                val lpOk = try {
                    val lpPct = com.lifecyclebot.engine.TokenSafetyChecker.peekLpLockPct(ts.mint)
                    lpPct >= 90.0
                } catch (_: Throwable) { true /* fail-open */ }
                if (!lpOk) {
                    tierSafetyMult *= 0.75
                    tierSafetyPenalties.add("LP_NOT_LOCKED")
                }
            }

            // CoinGecko-listed requirement (SCALED+)
            if (tier.requireCoinGeckoListed) {
                val cgListed = try {
                    com.lifecyclebot.engine.BirdeyeMetaDataProvider.peekCached(ts.mint)?.isListed() == true
                } catch (_: Throwable) { true /* fail-open */ }
                if (!cgListed) {
                    tierSafetyMult *= 0.70
                    tierSafetyPenalties.add("NOT_CG_LISTED")
                }
            }

            // Top-holder concentration (GROWTH+)
            if (tier.requireTopHolder30) {
                val topConcOk = try {
                    val sec = com.lifecyclebot.engine.BirdeyeSecurityProvider.peekCached(ts.mint)
                    sec == null || sec.top10Pct <= 0.30
                } catch (_: Throwable) { true /* fail-open */ }
                if (!topConcOk) {
                    tierSafetyMult *= 0.80
                    tierSafetyPenalties.add("TOP_HOLDERS_>30%")
                }
            }

            if (tierSafetyMult < 1.0 && tierSafetyPenalties.isNotEmpty()) {
                val originalSize = finalSize
                finalSize = (finalSize * tierSafetyMult).coerceAtLeast(0.01)
                tags.add("size_reduced_tier_safety_${tier.label.lowercase()}")
                checks.add(
                    GateCheck(
                        "tier_safety",
                        true,
                        "Tier=${tier.label} (${tier.icon}) penalties=${tierSafetyPenalties.joinToString(",")} — size reduced ${originalSize.format(3)} → ${finalSize.format(3)} (×${"%.2f".format(tierSafetyMult)})"
                    )
                )
            }
        } catch (_: Throwable) { /* fail-open — tier-safety shape is advisory only */ }

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.940 PHASE 6 — TIER-AWARE SCAN-SOURCE MATCH SOFT-SHAPE.
        //
        // ScalingMode.Tier defines a scanSources whitelist per tier:
        //   MICRO         PUMP_FUN_NEW, PUMP_FUN_GRADUATE, DEX_TRENDING, DEX_GAINERS, RAYDIUM_NEW_POOL
        //   STANDARD      PUMP_FUN_GRADUATE, DEX_TRENDING, DEX_GAINERS, BIRDEYE_TRENDING
        //   GROWTH        DEX_TRENDING, BIRDEYE_TRENDING, COINGECKO_TRENDING, NARRATIVE_SCAN
        //   SCALED        COINGECKO_TRENDING, BIRDEYE_TRENDING, DEX_TRENDING
        //   INSTITUTIONAL COINGECKO_TRENDING, BIRDEYE_TRENDING
        //
        // These whitelists existed in ScalingMode but were INERT — no
        // caller checked source-vs-tier compatibility. This means a
        // PUMP_FUN_NEW intake at \$50M mcap (theoretically possible if
        // a $50M token re-launches on pump.fun) was treated the same
        // as a COINGECKO_TRENDING intake at \$50M.
        //
        // Per doctrine #86 we soft-shape, not veto. A source-tier
        // mismatch reduces size by 0.85× — strong enough to register
        // as a signal, weak enough not to choke learning.
        //
        // Fail-open: unknown source or empty whitelist → no shape.
        // ═══════════════════════════════════════════════════════════════════
        try {
            if (ts.source.isNotBlank()) {
                val tier = com.lifecyclebot.engine.ScalingMode.tierForToken(
                    liquidityUsd = ts.lastLiquidityUsd,
                    mcapUsd = candidateMcap,
                )
                // Normalise source — scanner tags use various casings/aliases
                val srcNormalised = ts.source.uppercase()
                    .replace(".", "_")
                    .replace("-", "_")
                val whitelist = tier.scanSources
                val isMatch = whitelist.any { allowed ->
                    srcNormalised.contains(allowed) || allowed.contains(srcNormalised)
                }
                if (!isMatch && whitelist.isNotEmpty()) {
                    val mismatchMult = 0.85
                    val originalSize = finalSize
                    finalSize = (finalSize * mismatchMult).coerceAtLeast(0.01)
                    tags.add("size_reduced_source_tier_mismatch")
                    checks.add(
                        GateCheck(
                            "source_tier_match",
                            true,
                            "Source=${ts.source} not in ${tier.label} tier whitelist (${whitelist.joinToString(",")}) — size ${originalSize.format(3)} → ${finalSize.format(3)} (×${"%.2f".format(mismatchMult)})"
                        )
                    )
                }
            }
        } catch (_: Throwable) { /* fail-open — source-tier shape is advisory only */ }

        return finalSize
    }

    private fun pricedSetup(d: com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136?,
                            owner: String, evaluatedLane: String): Boolean =
        owner == evaluatedLane && d?.admitted == true && d.specific && !d.chosenSetup.isNullOrBlank() &&
            d.expectedNetPct.isFinite() && d.expectedNetPct > 0.0 && d.costPct.isFinite() && d.costPct >= 0.0 &&
            d.costSizeSol.isFinite() && d.costSizeSol > 0.0

    /** V5.0.9507: optional 3% headroom must fit the same position cap that the risk decision will enforce. */
    private fun sealHeadroomRiskCap9507(cash: Double, lane: String): Double {
        val equity = com.lifecyclebot.engine.truth.LiveRiskPolicy7807.liveEquitySol(cash)
        // Headroom is optional. It may fit under a hard lane cap but still exceed the balance stake.
        // When that happens sealMinimum9507 keeps the real route minimum, without the extra 3%.
        return minOf(com.lifecyclebot.engine.truth.BalanceStake9725.stakeSol9725(equity),
            com.lifecyclebot.engine.truth.LiveRiskPolicy7807.executableMinimumCap9507(
                equity * com.lifecyclebot.engine.truth.LiveRiskPolicy7807.budgetFor(lane).maxPositionEquityFrac, equity))
    }

    internal fun sealMinimum9507(configuredMinimum7835: Double, currentRoutableMinimum7835: Double,
                                 routeFloorBinds8079: Boolean, headroomMin8079: Double,
                                 tradeable8079: Double, cap8079: Double, riskCap9507: Double): Double =
        if (routeFloorBinds8079 && tradeable8079 >= headroomMin8079 && cap8079 >= headroomMin8079 - 1e-12 &&
            riskCap9507 >= headroomMin8079 - 1e-12) {
            try { PipelineHealthCollector.labelInc("FDG_SEAL_FLOOR_HEADROOM_8079") } catch (_: Throwable) {}
            headroomMin8079
        } else maxOf(configuredMinimum7835, currentRoutableMinimum7835)

    private fun resolveExecutableSize7835(ts: TokenState, lane: String, requested: Double, config: BotConfig,
                                          candidateVersion8198: Long, originalProposalSol9320: Double,
                                          sizingReceipt9320: com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.Receipt?): Double {
        if (!requested.isFinite() || requested <= 0.0) return TicketExec8304.fdgSizeZero8304(lane, "REQUESTED_ZERO")
        val configuredMinimum7835 = if (config.paperMode) PaperPreTicketSizeFloor6511.boundedMinimum(config.minLiveBuySol)
            else if (config.allowLiveMicroProbe) 0.005 else config.minLiveBuySol.coerceAtLeast(0.0)
        val cash = if (config.paperMode) com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.cashSol()
            else WalletCapacitySeal7868.freeCashFor(ts.mint, WalletManager.cachedSolBalance())
        val solUsd = WalletManager.lastKnownSolPrice
        // V5.0.7841 — the immutable ticket must be born legal against the SAME
        // current route floor the live-buy boundary will enforce. 7840 let FDG
        // seal only against config.minLiveBuySol, then liveBuy rejected the
        // ticket as SEALED_SIZE_BELOW_CURRENT_MINIMUM_7835 before quote/build.
        val currentRoutableMinimum7835 = if (!config.paperMode && solUsd.isFinite() && solUsd > 0.0) try {
            com.lifecyclebot.v3.sizing.SmartSizerV3.routableCapacityPreflight7224(
                (cash - com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL).coerceAtLeast(0.0),
                solUsd,
            ).routableMinSol
        } catch (_: Throwable) { 0.0 } else 0.0
        // V5.0.8079 §SEAL_ABOVE_THE_MOVING_FLOOR. The live route minimum is a USD floor priced in SOL, so it moves
        // with SOL/USD between seal and broadcast. A small wallet seals exactly at that floor, and 8078 lost 2 of 17
        // live buys to SEALED_SIZE_BELOW_CURRENT_MINIMUM_7835 when the floor ticked up. When the route floor binds
        // and the wallet can carry it, seal with 3% headroom; otherwise the plain floor (never a refusal from this).
        val routeFloorBinds8079 = !config.paperMode && currentRoutableMinimum7835 > 0.0 &&
            currentRoutableMinimum7835 >= configuredMinimum7835
        val headroomMin8079 = currentRoutableMinimum7835 * (1.0 + SEAL_FLOOR_HEADROOM_8079)
        val tradeable8079 = cash - com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL
        // V5.0.8094 — ONE candidate-specific wallet-share ceiling (LiveSizeTarget8094): the configured 18% baseline, up to
        // 25% only for a PROVEN positive-net-edge setup / cell / kind. Recorded at the seal; the executor reads it back.
        val edgeKelly8094 = if (config.paperMode) 0.0 else
            try { com.lifecyclebot.engine.truth.LiveRiskPolicy7807.edgeKellyFracFor8057(ts, lane) } catch (_: Throwable) { 0.0 }
        val tier8094 = com.lifecyclebot.engine.truth.LiveSizeTarget8094.tierOf8094(edgeKelly8094)
        // V5.0.8716 — the ceiling admits the cost-clearing base ticket (LiveConcentrationDoctrine7697.share, 8714): the fixed 18 %
        // wallet share clamped that ticket back to 0.046 SOL on a 0.256 SOL wallet, so 8714's larger base never reached a fill.
        // V5.0.9153 — a LIVE token in its lane's top 20 % (PerTokenRank9144) gets a larger proposal and wallet-share ceiling.
        val strong9153 = !config.paperMode && try { com.lifecyclebot.engine.truth.AdmissionEdge8180.proof8198("LIVE", ts.mint, lane, candidateVersion8198)?.strong9162 == true } catch (_: Throwable) { false }
        val walletShare8094 = com.lifecyclebot.engine.truth.LiveSizeTarget8094.ceilingWithBaseTicket8716(
            com.lifecyclebot.engine.truth.LiveSizeTarget8094.walletShareCeiling8094(tier8094, config.maxWalletRiskPerTradePct),
            if (config.paperMode) 0.0 else try { com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.share(tradeable8079) } catch (_: Throwable) { 0.0 })
            .let { com.lifecyclebot.engine.truth.PerTokenRank9144.walletShare9153(it, strong9153) }
            // V5.0.9725 (R200) — the stake is a share of the balance, so the share of FREE cash it needs grows as positions open.
            .let { if (config.paperMode) it else com.lifecyclebot.engine.truth.BalanceStake9725.walletShare9725(it,
                com.lifecyclebot.engine.truth.BalanceStake9725.stakeSol9725(com.lifecyclebot.engine.truth.LiveRiskPolicy7807.liveEquitySol(cash)), cash) }
        // Same cap the seal and the executor enforce (route floor bridge includes the headroom, LiveRiskPolicy7807).
        val cap8079 = if (routeFloorBinds8079) try {
            com.lifecyclebot.engine.truth.LiveRiskPolicy7807.routeAwareSpendCap7842(
                walletSol = cash, solUsd = solUsd,
                maxLiveBuySol = config.maxLiveBuySol, walletSharePct = walletShare8094,
            ).maxSpendableSol
        } catch (_: Throwable) { 0.0 } else 0.0
        val minimum = sealMinimum9507(configuredMinimum7835, currentRoutableMinimum7835,
            routeFloorBinds8079, headroomMin8079, tradeable8079, cap8079,
            if (routeFloorBinds8079) try { sealHeadroomRiskCap9507(cash, lane) } catch (_: Throwable) { 0.0 } else 0.0)
        // V5.0.7951 — an approved live entry the wallet cannot fund (SIZE_NOT_EXECUTABLE_7835):
        // when the chart reader says BUY it is real demand that capital rotation may serve.
        MemeChokes7951.noteCapitalStarved7951(ts.mint, lane, cash - com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL, minimum, config.paperMode)
        // V5.0.8304 — the depth the executor's entry snapshot accepts (observed curve reserves / token map) when the
        // tick carries none: a fresh curve runner read depth 0 here and died SIZE_NOT_EXECUTABLE_7835 (8302: WILLOW).
        val liq = TicketExec8304.sizingDepthUsd8304(ts)
        // A market-depth cap can reduce or refuse a proposal; an executable floor
        // must never erase it. There is no wallet-share substitute for unknown depth.
        val depthCap = if (solUsd.isFinite() && solUsd > 0.0 && liq > 0.0)
            com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(
                liq * 0.5 * config.maxPoolImpactPct.coerceIn(0.0, 100.0) / 100.0, solUsd) else 0.0
        val onCurve = try { com.lifecyclebot.network.PumpCurveKeys7269.keyFor(ts.mint) != null ||
            com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(ts.mint) } catch (_: Throwable) { false }
        val curveCap = if (onCurve && ts.lastMcap > 0.0 && solUsd > 0.0)
            com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(ts.lastMcap, solUsd) * 0.01 else Double.MAX_VALUE
        // V5.0.7871 — bounded learned launch shaping (fresh-launch -15% ladder cell,
        // flow bucket, TOO_FEW_BARS reduced admission), before every cap and the seal.
        val shaped7871 = com.lifecyclebot.engine.truth.LaunchEntryShaping7871.shapedSize(
            requested * com.lifecyclebot.engine.truth.PerTokenRank9144.sizeMult9153(strong9153),   // V5.0.9153
            com.lifecyclebot.engine.truth.LaunchEntryShaping7871.sizeMult(ts, config.paperMode), minimum)
        var riskSized = minOf(shaped7871, depthCap, curveCap)
        val proposal8094 = riskSized
        // V5.0.8094 — the proven-edge compounding target is decided ONCE, by LiveRiskPolicy7807 (drawdown-damped
        // quarter-Kelly of marked equity inside the lane cap, depth and hard loss at the stop). FDG hands it the external
        // ceiling: pool depth, curve, and this candidate's wallet share. Unknown depth (depthCap 0) is never sized up.
        // (Replaces the 8057 FDG ask: undamped cash x Kelly, then reverted to the proposal by a min() below.)
        val walletCapSol8094 = if (config.paperMode) 0.0 else try {
            com.lifecyclebot.engine.truth.LiveRiskPolicy7807.routeAwareSpendCap7842(
                walletSol = cash, solUsd = solUsd, maxLiveBuySol = config.maxLiveBuySol, walletSharePct = walletShare8094,
            ).maxSpendableSol
        } catch (_: Throwable) { 0.0 }
        val compoundingCeiling8094 = if (tier8094 == com.lifecyclebot.engine.truth.LiveSizeTarget8094.ProofTier.PROVEN && depthCap > 0.0)
            minOf(depthCap, curveCap, walletCapSol8094).coerceAtLeast(0.0) else 0.0
        var risk8094: com.lifecyclebot.engine.truth.LiveRiskPolicy7807.Decision? = null
        if (!config.paperMode) {
            val inputs = com.lifecyclebot.engine.truth.LiveRiskPolicy7807.runtimeInputs(
                mint = ts.mint, lane = lane, walletSol = cash, upstreamSol = riskSized,
                execMinSol = minimum, liquidityUsd = liq,
                governorLossMult = LiveEntrySafetyHold.currentSizeMultiplier().coerceIn(0.0, 1.0),
                partialProviderEvidence = ts.safety.softPenalties.isNotEmpty(),
                compoundingCeilingSol8094 = compoundingCeiling8094,
                edgeKellyFracFromFdg8094 = edgeKelly8094,
                candidateVersion8622 = candidateVersion8198,
            ).let { it.copy(balanceStakeSol9725 = com.lifecyclebot.engine.truth.BalanceStake9725.stakeSol9725(it.equitySol)) }   // V5.0.9725 (R200)
            val risk = com.lifecyclebot.engine.truth.LiveRiskPolicy7807.record("FDG", ts.mint, ts.symbol,
                inputs, com.lifecyclebot.engine.truth.LiveRiskPolicy7807.decide(inputs))
            if (!risk.open) return TicketExec8304.fdgSizeZero8304(lane, "RISK_" + risk.reason)
            risk8094 = risk
            val compoundingApproved8094 = compoundingCeiling8094 > 0.0 && "PROVEN_EDGE_COMPOUNDING_SIZE_8057" in risk.labels
            riskSized = if (com.lifecyclebot.engine.truth.BalanceStake9725.sized9725(risk)) {
                // V5.0.9725 (R200) — the owner's share of the balance after every hard cap; pool and curve depth still bind.
                minOf(risk.sizeSol, depthCap, curveCap)
            } else if (compoundingApproved8094) {
                com.lifecyclebot.engine.truth.LiveSizeTarget8094.fdgRiskSized8094(riskSized, risk.sizeSol, risk.reason, true)
            } else if (risk.reason in setOf("OPEN_RISK_SAFE_MIN_PROMOTED_7840", "OPEN_RISK_SAFE_COST_FLOOR_PROMOTED_8269") &&
                risk.sizeSol > riskSized) {
                try {
                    PipelineHealthCollector.labelInc("FDG_RISK_SAFE_ROUTE_MIN_SEALED_7841")
                    if (risk.reason == "OPEN_RISK_SAFE_COST_FLOOR_PROMOTED_8269")
                        PipelineHealthCollector.labelInc("FDG_COST_VIABLE_SIZE_PROMOTED_8269")
                    ForensicLogger.lifecycle(
                        "FDG_RISK_SAFE_ROUTE_MIN_SEALED_7841",
                        "mint=${ts.mint.take(10)} lane=$lane from=${"%.6f".format(riskSized)} " +
                            "to=${"%.6f".format(risk.sizeSol)} min=${"%.6f".format(minimum)} reason=${risk.reason}",
                    )
                } catch (_: Throwable) {}
                risk.sizeSol
            } else if ("TRADE_ONE_RISK_SIZE_8489" in risk.labels && risk.sizeSol > riskSized) {
                // V5.0.8489 — the risk authority's trade-1 size (lane cap, depth, hard loss, tradeable cash bound inside it)
                // replaces a smaller lane proposal; the configured wallet cap below still binds.
                try { PipelineHealthCollector.labelInc("FDG_TRADE_ONE_RISK_SIZE_8489") } catch (_: Throwable) {}
                risk.sizeSol
            } else minOf(riskSized, risk.sizeSol)
        }
        // R257 — capture this live proposal for diagnostics. CaseBook9794.decide returns the advisory
        // projection only (no wait, unit size and no wider stop), regardless of the nearest coins' votes.
        if (!config.paperMode) {
            val case9794 = com.lifecyclebot.engine.truth.CaseBook9794.decide(ts, lane,
                try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane, System.currentTimeMillis()) } catch (_: Throwable) { null })
            if (case9794.wait) return TicketExec8304.fdgSizeZero8304(lane, case9794.reason)
            riskSized = com.lifecyclebot.engine.truth.CaseBook9794.sized9794(riskSized, case9794,
                com.lifecyclebot.engine.truth.LiveSizeTarget8094.sealedCostViableMinimum8269(minimum, risk8094?.reason, risk8094?.sizeSol ?: 0.0))
        }
        // V5.0.9725 (R200) — R142's lane stake and R190's setup multiplier are recorded beside the order and no longer size it.
        val laneStake9725 = if (config.paperMode) riskSized else com.lifecyclebot.engine.truth.SmallStake9517.seal9517(lane, riskSized,
            com.lifecyclebot.engine.truth.LiveSizeTarget8094.sealedCostViableMinimum8269(minimum, risk8094?.reason, risk8094?.sizeSol ?: 0.0), cash)
        if (!config.paperMode) com.lifecyclebot.engine.truth.SetupStake9636.seal9636(lane,
            try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane, System.currentTimeMillis()) } catch (_: Throwable) { null },
            laneStake9725, riskSized,
            com.lifecyclebot.engine.truth.LiveSizeTarget8094.sealedCostViableMinimum8269(minimum, risk8094?.reason, risk8094?.sizeSol ?: 0.0))
        if (!riskSized.isFinite() || riskSized <= 0.0) return TicketExec8304.fdgSizeZero8304(lane, if (depthCap <= 0.0) "DEPTH_UNKNOWN" else "RISK_SIZED_ZERO")
        val configuredCap = if (config.paperMode) maxOf(cash * 0.12, minimum) else {
            val spendCap7842 = com.lifecyclebot.engine.truth.LiveRiskPolicy7807.routeAwareSpendCap7842(
                walletSol = cash,
                solUsd = solUsd,
                maxLiveBuySol = config.maxLiveBuySol,
                walletSharePct = walletShare8094,
            )
            if (spendCap7842.routeFloorLifted) try {
                PipelineHealthCollector.labelInc("FDG_ROUTE_MIN_BRIDGED_WALLET_CAP_7842")
                ForensicLogger.lifecycle(
                    "FDG_ROUTE_MIN_BRIDGED_WALLET_CAP_7842",
                    "mint=${ts.mint.take(10)} lane=$lane configured=${"%.6f".format(spendCap7842.configuredWalletCapSol)} " +
                        "routeMin=${"%.6f".format(spendCap7842.routableMinSol)} cap=${"%.6f".format(spendCap7842.maxSpendableSol)}",
                )
            } catch (_: Throwable) {}
            spendCap7842.maxSpendableSol
        }
        // 8269: an order promoted by the risk authority to satisfy the measured
        // FIXED-cost ceiling must not be shrunk by the final resolver back to
        // the old route minimum (0.02838 SOL was already ~7.36% fixed fees).
        // Resolver either preserves the entire cost-safe notional after its
        // convexity and funding checks, or refuses; never seal unsafe dust.
        val sealedMinimum8269 = com.lifecyclebot.engine.truth.LiveSizeTarget8094.sealedCostViableMinimum8269(
            minimum, risk8094?.reason, risk8094?.sizeSol ?: 0.0)
        // V5.0.9578 R162 — Growth ladder: the minimum until the account's own closes earn the risk authority's size back.
        // V5.0.9713 (R162, superseded live) — the ladder still tracks its rung and reports its stake beside the lot, but it no longer SETS the order size:
        // held at the sealed minimum it overrode the lane's learnt stake (R142) and the setup's own stake (R190), so wins could not outsize losses.
        if (!config.paperMode) com.lifecyclebot.engine.truth.GrowthLadderLive9578.seal9578(ts.mint, lane, riskSized, sealedMinimum8269, cash, solUsd)
        val ceiling8552 = TicketExec8304.sealCeiling8552(config.paperMode, riskSized, depthCap, curveCap, sealedMinimum8269)  // V5.0.8552 paper = live parity
        val priorShaping9320 = com.lifecyclebot.engine.truth.ResolvedSizingProposal9320.applied(
            sizingReceipt9320, ts.mint, lane, config.paperMode, candidateVersion8198, originalProposalSol9320)
        // V5.0.9725 (R200) — the resolver's lane multipliers (council, lab, EXPRESS record) do not re-size a balance stake.
        val balance9725 = com.lifecyclebot.engine.truth.BalanceStake9725.sized9725(risk8094)
        val resolution = com.lifecyclebot.engine.truth.OrderSizeResolver6441.resolve(
            requestedSol = riskSized, laneName = lane, walletSol = cash, paperMode = config.paperMode,
            laneRiskCapSol = minOf(configuredCap, ceiling8552), laneMinExecutableSol = sealedMinimum8269,
            mint = ts.mint, causalEventId = "",
            // V5.0.7925 — every path into the FDG already applied the streak reflex
            // (SmartSizer on the generic path, the trader's own resolve on specialist
            // paths); a specialist proposal was also already shaped (incl. the bridge).
            streakAlreadyApplied7925 = true,
            // V5.0.9320 — 8094 risk limits remain authoritative. They do not prove adaptive or bridge factors ran.
            // Only this proposal's actual resolver receipt suppresses its repeated common shaping. Blank-mint
            // producers did not apply mint contributors/probe; those still run here for the first time.
            alreadyShaped7925 = priorShaping9320 || balance9725,
            mintShapingAlreadyApplied9320 = balance9725 || (priorShaping9320 && sizingReceipt9320?.mintFactorsApplied == true),
        )
        if (!resolution.executable) TicketExec8304.fdgSizeZero8304(lane, "RESOLVER_" + resolution.reason)
        if (!resolution.executable) return 0.0
        if (resolution.finalSizeSol > ceiling8552 + 1e-9) return TicketExec8304.fdgSizeZero8304(lane, "ABOVE_SEAL_CEILING")
        if (resolution.finalSizeSol + 1e-9 < sealedMinimum8269) return TicketExec8304.fdgSizeZero8304(lane, "BELOW_SEALED_MINIMUM")
        com.lifecyclebot.engine.truth.SealedOrderSizeAuthority6497.sealFor(ts.mint, resolution, lane)
        if (!config.paperMode) WalletCapacitySeal7868.record(ts.mint, resolution.finalSizeSol, cash, solUsd, candidateVersion = candidateVersion8198, lane = lane)
        if (!config.paperMode) try {
            com.lifecyclebot.engine.truth.LiveSizeTarget8094.recordCeiling8094(ts.mint, walletShare8094, resolution.finalSizeSol)
            val sz = risk8094?.sizing8094
            com.lifecyclebot.engine.truth.LiveRiskPolicy7807.liveEquitySol(cash).let { eq ->
                com.lifecyclebot.engine.truth.BalanceStake9725.note9725(ts.mint, lane, eq, resolution.finalSizeSol,
                    if (!balance9725 || risk8094?.reason != "OPEN_7807") risk8094?.reason ?: "NO_RISK_READ" else when {
                        riskSized + 1e-9 < risk8094!!.sizeSol -> "POOL_OR_CURVE_DEPTH"
                        resolution.finalSizeSol + 1e-9 < riskSized -> "RESOLVER_OR_WALLET_CAP"
                        else -> risk8094!!.labels.lastOrNull { "CAP" in it || "CLAMP" in it } ?: "OTHER"
                    })
            }
            val stopPct8094 = risk8094?.stopPct ?: 0.0
            val costPct8094 = risk8094?.costPct ?: 0.0
            com.lifecyclebot.engine.truth.LiveSizeTarget8094.recordSealed8094(com.lifecyclebot.engine.truth.LiveSizeTarget8094.Row(
                mint = ts.mint, lane = lane, strategy = (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane, System.currentTimeMillis()) } catch (_: Throwable) { null }) ?: "UNCLASSIFIED",  // V5.0.8153
                walletCash = cash, markedEquity = com.lifecyclebot.engine.truth.LiveRiskPolicy7807.liveEquitySol(cash),
                requestedSol = proposal8094, approvedKellySol = sz?.kellySol ?: 0.0, riskBudgetSol = sz?.riskBudgetSol ?: 0.0,
                laneCapSol = sz?.laneCapSol ?: 0.0, walletShareCapSol = configuredCap, liquidityCapSol = minOf(depthCap, sz?.liquidityCapSol ?: Double.POSITIVE_INFINITY),
                drawdownMultiplier = sz?.drawdownMult ?: 1.0,
                estimatedRoundTripCostSol = resolution.finalSizeSol * costPct8094 / 100.0,
                routableMinSol = minimum, finalSealedSol = resolution.finalSizeSol,
                bindingCap = when {
                    sz == null -> if (resolution.finalSizeSol <= minimum * 1.05 + 1e-9) "ROUTE_MIN" else "RISK_BUDGET"
                    resolution.finalSizeSol + 1e-9 < minOf(riskSized, configuredCap) -> "RESOLVER"
                    configuredCap + 1e-9 < (sz.kellySol.takeIf { it > 0.0 } ?: Double.POSITIVE_INFINITY) && resolution.finalSizeSol >= configuredCap - 1e-9 -> "WALLET"
                    else -> sz.bindingCap
                },
                estimatedLossAtStopSol = resolution.finalSizeSol * (stopPct8094 + costPct8094) / 100.0,
                proofTier = tier8094.name, atMs = System.currentTimeMillis(),
            ))
        } catch (_: Throwable) {}
        return resolution.finalSizeSol
    }

    // V5.0.9322 — the two 9321 helpers sit below resolveExecutableSize7835: the text between evaluate()'s return block and that
    // function is a pinned contract (Aate8418FdgEvaluateTextTest). Bodies and call sites are unchanged.
    /** Keep the unchanged boxed contributor graph outside the ART-sensitive decision frame. */
    internal fun buildAateEnvelope9321(
        ts: TokenState,
        candidate: CandidateDecision,
        checks: List<GateCheck>,
        candidateVersion7623: Long,
        laneName: String,
        canonicalPrimaryLane6658: String,
        mode: TradeMode,
        proposedSizeSol: Double,
        finalSize: Double,
        shouldTradeFinal: Boolean,
        blockReasonFinal: String?,
        effectiveGateScore6025: Double,
        tags: List<String>,
    ): com.lifecyclebot.engine.truth.AateDecisionEnvelope6512? = try {
            val hardReason6512 = blockReasonFinal?.uppercase().orEmpty()
            val trueHard6512 = listOf("CONFIRMED_RUG", "RUGCHECK_100", "RC_SCORE_0", "NO_EXECUTABLE_ROUTE", "TRUE_ZERO_LIQUIDITY", "DUPLICATE_OPEN", "MINT_AUTHORITY_RETAINED", "FREEZE_AUTHORITY_RETAINED", "MANUAL_LIQUIDATION")
                .filter { hardReason6512.contains(it) }
            val specialistDeskContributions6512 = try {
                com.lifecyclebot.engine.ToolkitSignalSheet.snapshot(ts).deskHypotheses.values.map { h ->
                    com.lifecyclebot.engine.ToolkitSignalSheet.recordDeskStage(h.lane, "FDG", "${ts.mint}:$candidateVersion7623")
                    com.lifecyclebot.engine.truth.AateBrainContribution6512(
                        brain = "MemeDesk:${h.lane}:${h.setup.name}", role = "MEME_SPECIALIST_DESK",
                        weight = (h.conviction / 100.0).coerceIn(0.25, 1.0),
                        // V5.0.9642 — desk conviction is a setup score, not a
                        // calibrated probability or a causal learner feature.
                        // Keep the desk identity for exact terminal credit, but
                        // leave numeric outcome evidence absent.
                        effect = 0.0,
                        pWin = null,
                        expectedPnlPct = null,
                        moonshotP = null,
                        sizeMultiplier = h.sizeMult,
                    )
                }
            } catch (_: Throwable) { emptyList() }
            val cooperativeDeskSizeMult6599 = com.lifecyclebot.engine.truth.AatePolicyEvidence9642
                .nonUpliftingDeskSizeMultiplier(specialistDeskContributions6512)
            try {
                if (specialistDeskContributions6512.isNotEmpty()) {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelAdd(
                        "AATE_UNCALIBRATED_DESK_NUMERICS_SUPPRESSED_9642",
                        specialistDeskContributions6512.size.toLong(),
                    )
                    if (specialistDeskContributions6512.any { it.sizeMultiplier > 1.0 }) {
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("AATE_DESK_SIZE_UPLIFT_REFUSED_9642")
                    }
                }
                if (checks.isNotEmpty()) com.lifecyclebot.engine.PipelineHealthCollector.labelAdd(
                    "AATE_UNCALIBRATED_GATE_EFFECTS_SUPPRESSED_9642", checks.size.toLong(),
                )
            } catch (_: Throwable) {}
            val cooperativeDeskSize6599 = (finalSize * cooperativeDeskSizeMult6599).coerceAtLeast(0.0)
            val contributions6512 = checks.map { c ->
                com.lifecyclebot.engine.truth.AateBrainContribution6512(
                    brain = c.name, role = if (c.name.contains("safety", true) || c.name.contains("rug", true)) "SAFETY" else "CONTRIBUTOR",
                    weight = if (c.passed) 0.55 else 0.70,
                    // Gate outcome stays in the named contribution and final
                    // action.  A boolean pass/fail is not a learned effect size.
                    effect = 0.0,
                    // Confidence is not a calibrated win probability. Keep it
                    // in scoreFinal; only a mode-matched outcome model may
                    // populate pWin on the decision envelope.
                    pWin = null,
                    sizeMultiplier = if (proposedSizeSol > 0.0) (finalSize / proposedSizeSol).coerceIn(0.05, 3.0) else 1.0,
                )
            }.plus(
                com.lifecyclebot.engine.truth.AateBrainContribution6512(
                    brain = "PolicySynthesizerInput", role = "INPUT", weight = 1.0,
                    // BUY/BLOCK already lives in action. Do not duplicate it as
                    // a fabricated meta-conviction training feature.
                    effect = 0.0,
                    // V5.0.7724 — do not label scorer confidence as p(win).
                    pWin = null,
                    // V5.0.7296 — this was `STRONG -> 15.0; WEAK -> 2.0; SKIP -> -5.0`:
                    // an expected PnL invented from a three-way label. Every SKIP
                    // candidate therefore carried "EV=-5.0" into AATE_POLICY, which
                    // raises UNIFIED_POLICY_BIAS_NEGATIVE into the 6728 consensus —
                    // one of the three votes behind EXEC_OPEN_BLOCKED_ADAPTIVE_CONSENSUS
                    // on SHITCOIN/BLUECHIP. No measured expectancy is in hand here, so
                    // none is reported; the policy family votes only on real evidence.
                    expectedPnlPct = null,
                    moonshotP = null,
                    rugP = if (trueHard6512.any { it.contains("RUG") }) 1.0 else 0.0,
                    sizeMultiplier = if (proposedSizeSol > 0.0) (finalSize / proposedSizeSol).coerceIn(0.05, 3.0) else 1.0,
                )
            ).plus(specialistDeskContributions6512)
            val context6512 = com.lifecyclebot.engine.truth.AateStrategyContext6512(
                candidateId = "${ts.mint}:$candidateVersion7623",
                runtimeGeneration = com.lifecyclebot.engine.BotRuntimeController.currentGeneration(),
                mode = mode.name, mint = ts.mint, symbol = ts.symbol,
                candidateVersion = candidateVersion7623,
                primaryStrategy = canonicalPrimaryLane6658, source = ts.source.ifBlank { "UNKNOWN" },
                regime = try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name } catch (_: Throwable) { "NORMAL" },
            )
            com.lifecyclebot.engine.truth.AateDecisionFabric6512.record(
                com.lifecyclebot.engine.truth.PolicySynthesizer6512.synthesize(
                    context = context6512,
                    proposedAction = if (shouldTradeFinal) if (blockReasonFinal == "PROBE_ONLY") "PROBE_ONLY" else "BUY" else "BLOCK",
                    scoreBase = candidate.entryScore, scoreFinal = effectiveGateScore6025,
                    sizeBase = proposedSizeSol, sizeFinal = cooperativeDeskSize6599,
                    tactic = tags.firstOrNull { it.startsWith("tactic:") }?.substringAfter(':') ?: laneName,
                    hardSafety = trueHard6512, contributors = contributions6512,
                    learningState = "entryHead=${com.lifecyclebot.engine.UnifiedPolicyHead.currentAuthority(canonicalPrimaryLane6658).name};meta=${"contexts=" + com.lifecyclebot.engine.AutonomousMetaPolicy.contextCount()}",
                )
            )
        } catch (_: Throwable) { null }

    /** Observation keeps its original call order and failure isolation without adding verifier state to evaluate. */
    private fun recordCandidateSymbolicVerdict9321(ts: TokenState) {
        // V5.9.810 — SymbolicVerdict capture (the missing Push 6 wiring).
        // CandidateSymbolicContextBuilder.buildFor() has existed since V5.9.784
        // but had ZERO callers — CandidateFeatures.symbolicVerdict has stayed
        // hardcoded to "" since then. Build a per-token verdict here using the
        // data already in scope (TokenState safety slice + global SymbolicContext
        // mood) and record it into SymbolicVerdictRegistry. The Executor's
        // rich-publish site reads it at close time and stamps it into
        // CanonicalFeatures.symbolicVerdict so BehaviorLearning can finally
        // calibrate predicted-vs-actual failure mode.
        //
        // Fail-soft: full try/catch, no influence on shouldTradeFinal or blockReason.
        // This is OBSERVATION ONLY. Never a gate, never a veto.
        try {
            val symCtx = com.lifecyclebot.engine.CandidateSymbolicContextBuilder.buildFor(
                mint = ts.mint,
                symbol = ts.symbol,
                safetyTier = ts.safety.tier.name,
                rugRiskScore = run {
                    val rc = ts.safety.rugcheckScore
                    if (rc < 0) 0.0 else (rc.toDouble() / 100.0).coerceIn(0.0, 1.0)
                },
                holderConcentration = run {
                    val pct = ts.safety.topHolderPct
                    when {
                        pct < 0 -> ""
                        pct >= 50 -> "CONC_RUG"
                        pct >= 30 -> "CONC_HIGH"
                        pct >= 15 -> "CONC_MED"
                        else      -> "CONC_LOW"
                    }
                },
                mintAuthority = when (ts.safety.mintAuthorityDisabled) {
                    true  -> "RENOUNCED"
                    false -> "RETAINED"
                    null  -> "UNKNOWN"
                },
                freezeAuthority = when (ts.safety.freezeAuthorityDisabled) {
                    true  -> "RENOUNCED"
                    false -> "RETAINED"
                    null  -> "UNKNOWN"
                },
                walletAlreadyHolding = try {
                    com.lifecyclebot.engine.HostWalletTokenTracker.hasOpenPosition(ts.mint)
                } catch (_: Throwable) { false },
                walletOpenCount = try {
                    com.lifecyclebot.engine.HostWalletTokenTracker.getOpenCount()
                } catch (_: Throwable) { 0 },
            )
            com.lifecyclebot.engine.SymbolicVerdictRegistry.record(
                mint = ts.mint,
                verdict = symCtx.symbolicVerdictString(),
                vote = symCtx.verdict.vote.name,
                confidence = symCtx.verdict.confidence,
                expectedFailureMode = symCtx.verdict.expectedFailureMode,
            )
        } catch (_: Throwable) {
            // Symbolic verdict is pure telemetry — never affect the decision.
        }
    }

    fun logBlockedTrade(decision: FinalDecision, onLog: (String) -> Unit) {
        onLog("🚫 FDG BLOCKED: ${decision.symbol} | ${decision.blockReason} | quality=${decision.quality} conf=${decision.confidence.toInt()}% edge=${decision.edge.name}")
        val failedChecks = decision.gateChecks.filter { !it.passed }
        if (failedChecks.isNotEmpty()) {
            onLog("   Failed checks: ${failedChecks.joinToString { "${it.name}(${it.reason})" }}")
        }
    }

    fun logApprovedTrade(decision: FinalDecision, onLog: (String) -> Unit) {
        val classIcon = when (decision.approvalClass) {
            ApprovalClass.LIVE -> "🔴"
            ApprovalClass.PAPER_BENCHMARK -> "🟢"
            ApprovalClass.PAPER_EXPLORATION -> "🟡"
            ApprovalClass.PAPER_PROBE -> "🔵"
            ApprovalClass.BLOCKED -> "⬛"
        }
        onLog("$classIcon FDG ${decision.approvalClass}: ${decision.symbol} | ${decision.quality} | ${decision.confidence.toInt()}% | ${decision.sizeSol.format(3)} SOL")
    }

    fun updateThresholds(
        rugcheckMin: Int? = null,
        buyPressureMin: Double? = null,
        topHolderMax: Double? = null,
    ) {
        rugcheckMin?.let { hardBlockRugcheckMin = it }
        buyPressureMin?.let { hardBlockBuyPressureMin = it }
        topHolderMax?.let { hardBlockTopHolderMax = it }
    }

    private fun Double.format(decimals: Int) = "%.${decimals}f".format(this)
}
