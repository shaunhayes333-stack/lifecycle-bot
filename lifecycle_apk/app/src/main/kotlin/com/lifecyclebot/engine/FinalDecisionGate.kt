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
import com.lifecyclebot.v3.scoring.FluidLearningAI
import java.util.concurrent.ConcurrentHashMap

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
        val scoreBand = (laneScore.coerceIn(0.0, 100.0).toInt() / 5) * 5
        return listOf(
            canonicalVersion,
            candidate.finalSignal.ifBlank { candidate.signal },
            candidate.blockReason,
            scoreBand,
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
        fdgEvidenceKey9550(featureRevision8283, admission)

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

    private fun cachedFdgVerdict(key: String, mint: String, pinnedRevision9550: Long): FinalDecision? {
        val now = System.currentTimeMillis()
        val e = fdgVerdictCache[key] ?: return null
        if (now - e.tsMs <= FDG_VERDICT_CACHE_TTL_MS) {
            // A coalesced producer can advance the mint after pinning the key, without invalidating this map.
            if (com.lifecyclebot.engine.truth.FeatureRevision8283.revision8283(mint) != pinnedRevision9550) return null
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
                "Closed-loop feedback: ${oldSmoothed.toInt()}% → ${newSmoothed.toInt()}% (ra