package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ExecutableOpenGate
import com.lifecyclebot.engine.ForensicLogger
import java.util.concurrent.ConcurrentHashMap

/** V5.0.6551 — typed cross-asset entry contract. */
data class CanonicalAssetEntryCandidate6551(
    val assetId: String,
    val symbol: String,
    val assetClass: AssetClass,
    val mode: String,
    val direction: String,
    val requestedVenue: String,
    val adapter: String,
    val source: String,
    val specialist: String,
    val score: Double,
    val confidence: Double,
    val evidence: Map<String, String> = emptyMap(),
    val requestedSizeSol: Double,
    val price: Double,
    val liquidityUsd: Double = 0.0,
    val routeAvailable: Boolean = true,
    val hardSafetyReasons: List<String> = emptyList(),
    val candidateVersion: Long,
    val diagnosticSignal: String = "UNKNOWN",
    // Immutable source observation paired with price. An unrelated later registry write cannot date it.
    val priceObservedAtMs8870: Long = 0L,
    val priceSource8870: String = "",
    val priceAssetId8870: String = "",
    val cryptoNativeSignal8871: com.lifecyclebot.perps.CryptoNativeSignal8871.Witness? = null,
    // Optional producer refusal floor, applied after canonical shaping without raising the requested size.
    val minimumFinalSizeSol9320: Double = 0.0,
)

data class CanonicalAssetEntryShaping6551(
    val scorePenalty: Int = 0,
    val sizeMultiplier: Double = 1.0,
    val probe: Boolean = false,
    val reasons: List<String> = emptyList(),
)

sealed class CanonicalAssetEntryResult6551 {
    data class Allowed(
        val intent: ExecutableOpenGate.ExecutionIntent,
        val resolvedSizeSol: Double,
        val venue: String,
        val shaping: CanonicalAssetEntryShaping6551,
    ) : CanonicalAssetEntryResult6551()
    data class Probe(
        val intent: ExecutableOpenGate.ExecutionIntent,
        val resolvedSizeSol: Double,
        val venue: String,
        val shaping: CanonicalAssetEntryShaping6551,
    ) : CanonicalAssetEntryResult6551()
    data class Deferred(val reason: String) : CanonicalAssetEntryResult6551()
    data class Blocked(val reason: String) : CanonicalAssetEntryResult6551()
}

/**
 * The only pre-open cross-asset admission path. It owns the state transition
 * through sizing, FDG, and immutable intent sealing; callers may only dispatch
 * the returned intent.
 */
object CanonicalEntryAuthority6551 {
    private const val PENDING_TTL_MS_6554 = 2 * 60 * 1000L
    private const val DISPATCHED_TTL_MS_7313 = 10 * 60 * 1000L
    private const val IN_FLIGHT_CONFIRM_BUDGET_MS_7809 = 60_000L
    private val pending = ConcurrentHashMap<String, ExecutableOpenGate.ExecutionIntent>()
    private val dispatchedAttempts6569 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val immutableIntentAttempts6647 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val dispatchHistory6647 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val dispatchedAtMs6647 = ConcurrentHashMap<String, Long>()
    private val terminalByAttempt6647 = ConcurrentHashMap<String, String>()
    // V5.0.7815 — immutable class attribution for each dispatched attempt.
    // Required because terminal attempts leave `pending`, and the acceptance
    // witness must distinguish a legitimate CRYPTO_ALT terminal failure from an
    // unexplained vanished dispatch.
    private val assetClassByDispatchAttempt7815 = ConcurrentHashMap<String, AssetClass>()
    private fun intentAssetClass6569(intent: ExecutableOpenGate.ExecutionIntent): AssetClass =
        AssetClass.values().firstOrNull { it.tag == intent.assetClassTag } ?: AssetClass.UNKNOWN

    private fun expirePending6554() {
        val now = System.currentTimeMillis()
        pending.entries.removeIf { (_, intent) ->
            // V5.0.7313 — a DISPATCHED attempt is a live swap in flight (a bridge
            // + confirmation can exceed 2 min). Expiring it at 2 min marked it
            // terminal, so its later markConfirmed was dropped as a duplicate
            // terminal and a real open never counted. Dispatched: 10 min.
            val ttl7313 = if (intent.attemptId in dispatchedAttempts6569) DISPATCHED_TTL_MS_7313 else PENDING_TTL_MS_6554
            val expired = now - intent.createdAt > ttl7313
            if (expired) try {
                val firstTerminal6647 = terminalByAttempt6647.putIfAbsent(intent.attemptId, "EXPIRED") == null
                // V5.0.8931 — an intent that expired before it was ever dispatched filled nothing: its crypto backing slot back
                if (firstTerminal6647 && intent.attemptId !in dispatchHistory6647) CryptoSpotPaperBacking8788.intentEnded8930(intent.attemptId, filled = false)
                dispatchedAttempts6569.remove(intent.attemptId)
                if (firstTerminal6647 && intent.attemptId !in dispatchHistory6647)
                    CanonicalEntryAuthority6540.markDispatchRejectFor6569(intentAssetClass6569(intent), intent.symbol, "PENDING_EXPIRED")
                ForensicLogger.lifecycle("CANONICAL_PENDING_EXPIRED", "attemptId=${intent.attemptId} asset=${intent.mint.take(16)} mode=${intent.mode}")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_PENDING_EXPIRED")
            } catch (_: Throwable) {}
            expired
        }
    }

    internal fun finalSizeRefusal9320(resolvedSol: Double, minimumSol: Double): String? = when {
        !minimumSol.isFinite() || minimumSol < 0.0 -> "INVALID_PRODUCER_SIZE_FLOOR_9320"
        !resolvedSol.isFinite() || resolvedSol <= 0.0 -> "INVALID_RESOLVED_SIZE_9320"
        resolvedSol < minimumSol -> "SIZE_BELOW_PRODUCER_FLOOR_9320:$resolvedSol<$minimumSol"
        else -> null
    }

    fun submit(candidate: CanonicalAssetEntryCandidate6551): CanonicalAssetEntryResult6551 {
        expirePending6554()
        try { AlphaLatencyTruth7451.markSubmit(candidate.assetId) } catch (_: Throwable) {}
        val venue = candidate.requestedVenue.ifBlank { candidate.assetClass.tag }
        CanonicalEntryAuthority6540.markCandidateFor6551(candidate.assetClass, candidate.symbol, venue)
        CanonicalEntryAuthority6540.markSubmitFor6551(candidate.assetClass, candidate.symbol, candidate.source)

        com.lifecyclebot.engine.KillSwitch.checkEntry7835(candidate.mode.equals("PAPER", true))?.let {
            return blocked(candidate, venue, it)
        }
        // V5.0.7884 — Cortex Phase 0 (Cross-asset F1): the memecoin spine honours a
        // runtime pause in TradeAuthorizer; forex/metals/commodities/stocks never
        // reached it, so a pause did not stop their live buys.
        if (try { com.lifecyclebot.engine.RuntimeConfigOverlay.isTradingPaused() } catch (_: Throwable) { false })
            return blocked(candidate, venue, "PREAUTH_BLOCK_RUNTIME_PAUSED_7884")
        if (candidate.assetId.isBlank()) return blocked(candidate, venue, "INVALID_CANONICAL_ASSET_ID")
        if (!candidate.price.isFinite() || candidate.price <= 0.0)
            return blocked(candidate, venue, "INVALID_OR_STALE_PRICE")

        // V5.0.6677 §CRYPTO_SENTINEL_ENTRY_PRICE — source-level write barrier.
        // CryptoAlt previously admitted the known placeholder fingerprints
        // (0.050250, 0.00005253, ...) because its local cached-price cross-check
        // compared the same placeholder to itself. Once committed, the next real
        // USD mark produced million-percent phantom PnL and reconciliation failed.
        // Reuse MarketDataProvenance6471's single sentinel authority; do not copy
        // the fingerprint list into this class or into CryptoAltTrader.
        if (candidate.assetClass == AssetClass.CRYPTO_ALT &&
            MarketDataProvenance6471.isKnownStandaloneSentinelPrice6658(candidate.price)
        ) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_SENTINEL_ENTRY_PRICE_BLOCKED_6677")
                ForensicLogger.lifecycle(
                    "CRYPTO_SENTINEL_ENTRY_PRICE_BLOCKED_6677",
                    "asset=${candidate.assetId.take(32)} symbol=${candidate.symbol} price=${candidate.price} mode=${candidate.mode} source=${candidate.source.take(48)} action=block_before_sizing_intent_open",
                )
            } catch (_: Throwable) {}
            return blocked(candidate, venue, "CRYPTO_SENTINEL_ENTRY_PRICE_6677")
        }

        if (candidate.hardSafetyReasons.isNotEmpty())
            return blocked(candidate, venue, candidate.hardSafetyReasons.joinToString(","))
        if (candidate.mode.equals("LIVE", true) && !candidate.routeAvailable)
            return blocked(candidate, venue, "LIVE_ROUTE_UNAVAILABLE")
        // V5.0.6565 — PAPER is a strategy/economics simulator and must be able
        // to model supported directional instruments even when a LIVE adapter
        // cannot place that order type. Keep the adapter limitation LIVE-only.
        if (candidate.mode.equals("LIVE", true) && candidate.direction.equals("SHORT", true) && candidate.assetClass != AssetClass.PERPS)
            return blocked(candidate, venue, "UNSUPPORTED_LIVE_DIRECTION")
        if (pending.keys.any { it.startsWith("${candidate.mode.uppercase()}:${candidate.assetId}:") })
            return blocked(candidate, venue, "DUPLICATE_CANONICAL_POSITION")

        // V5.0.7259 — cross-asset candidates used to manufacture BUY or
        // PROBE_ONLY locally from score/confidence and never consulted the
        // predictive oracle. That was a complete authority bypass (visible as
        // CRYPTO_ALT opens while oracle admit=0). Every asset class now needs
        // the same evidence-backed positive forecast before sizing or intent
        // sealing. Missing/degenerate/thin evidence stays available to shadow
        // learners but cannot spend canonical capital.
        val entryAssessment8871 = com.lifecyclebot.engine.cortex.CrossAssetCortex7931.assessEntry8871(candidate)
        entryAssessment8871.refusal?.let { why ->
            if (CryptoSignalEngine8857.deferBeforeEconomics9043(
                    candidate.mode.equals("LIVE", true) && candidate.assetClass == AssetClass.CRYPTO_ALT,
                    why, entryAssessment8871.admission,
                ) { CryptoSpotPaperBacking8788.backs8788(candidate.evidence["lane8788"], System.currentTimeMillis(),
                    candidate.evidence[com.lifecyclebot.perps.CryptoTrend8886.READ_9842], candidate.evidence["strategy7803"]) })
                return deferred(candidate, venue, why)
        }

        val candidateConfidence7260 = try {
            val raw = candidate.evidence["upstreamConfidence"]?.toDoubleOrNull()
                ?: candidate.confidence
            (if (raw > 1.0) raw / 100.0 else raw).coerceIn(0.0, 1.0)
        } catch (_: Throwable) { 0.50 }
        val predictionLane8849 = com.lifecyclebot.engine.cortex.CrossAssetCortex7931.forecastLane8849(candidate)
        if (candidate.assetClass == AssetClass.CRYPTO_ALT) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_FORECAST_LANE_8849_${predictionLane8849.take(24)}")
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (candidate.evidence["edgePhase"].isNullOrBlank())
                "CRYPTO_FORECAST_STAGE_UNKNOWN_8849" else "CRYPTO_FORECAST_STAGE_OBSERVED_8849")
        } catch (_: Throwable) {}
        // V5.0.7813 — shared expert-trader doctrine for cross-asset
        // candidates when this asset has a real resident TokenState. CRYPTO_ALT
        // gets parity with the meme spine; stocks/forex/perps remain neutral
        // unless their own canonical state can supply the same factual features.
        val expertPrior7813 = try {
            val ts7813 = com.lifecyclebot.engine.BotService.status.tokens[candidate.assetId]
            if (ts7813 != null) {
                com.lifecyclebot.engine.ExpertTraderKnowledge7813.captureDecision7813(
                    ts = ts7813,
                    lane = predictionLane8849,
                    source = candidate.source,
                    score = candidate.score.toInt().coerceIn(0, 100),
                    confidence = candidateConfidence7260,
                )
            } else com.lifecyclebot.engine.ExpertTraderKnowledge7813.Prior.NEUTRAL
        } catch (_: Throwable) { com.lifecyclebot.engine.ExpertTraderKnowledge7813.Prior.NEUTRAL }

        val oracle7259 = try {
            PredictiveEntryOracle6915.evaluate(
                lane = predictionLane8849,
                score = candidate.score.toInt().coerceIn(0, 100),
                sourceFamily = candidate.source,
                regime = try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name }
                    catch (_: Throwable) { "UNKNOWN" },
                mint = candidate.assetId,
                symbol = candidate.symbol,
                liquidityUsd = candidate.liquidityUsd,
                quality = candidate.evidence["setupQuality"].orEmpty(),
                edgePhase = candidate.evidence["edgePhase"].orEmpty(),
                candidateConfidence = candidateConfidence7260,
                expertFeaturePrior7813 = expertPrior7813,
            )
        } catch (_: Throwable) { null }
        val oracleAdmitted7262 = oracle7259 != null &&
            oracle7259.verdict == PredictiveEntryOracle6915.Verdict.ADMIT &&
            oracle7259.expectancyPct.isFinite() && oracle7259.expectancyPct > 0.0
        // V5.0.7262 — PAPER learns. A PROBE (thin/neutral/cold evidence) or a
        // missing oracle on a PAPER candidate opens a probe-sized paper
        // position so the cross-asset book can create the terminal evidence
        // 7259 demands; REFUSE stays blocked in both modes, and LIVE keeps
        // 7259 exactly (ADMIT with positive expectancy or nothing). See
        // ExecutableEntryAuthority6450.gate for the deadlock this ends.
        // V5.0.7263 — the oracle gates only once OracleEdgeProof7263 reads
        // PROVEN. While ADVISORY every non-REFUSE candidate proceeds at full
        // shaping in both modes (REFUSE is a recorded negative-expectancy or
        // hard-safety fact and stays blocked). Once PROVEN, LIVE is 7259
        // (ADMIT or nothing) and PAPER opens a probe-sized position on PROBE.
        // V5.0.7287 §TRADE OR DON'T, ON EVERY ASSET CLASS.
        //
        // 7263 blocked a REFUSE even while ADVISORY and, once PROVEN, opened
        // a probe-sized paper position on a PROBE. With the oracle now
        // binary that would block most crypto candidates on an unproven
        // verdict. So: a recorded safety fact refuses always; while ADVISORY
        // everything else proceeds and is graded; once PROVEN (and not
        // degenerate) ADMIT proceeds and REFUSE does not. No probe-sized open.
        val oracleProven7263 = try {
            OracleEdgeProof7263.tier() == OracleEdgeProof7263.Tier.PROVEN &&
                !PredictiveEntryOracle6915.isDegenerateNow7120()
        } catch (_: Throwable) { false }
        val oracleHardSafety7287 = oracle7259?.hardSafety7287 == true
        val oracleDegenerate7828 = try { PredictiveEntryOracle6915.isDegenerateNow7120() } catch (_: Throwable) { false }
        val oracleNumeric7838 = CurrentCandidateExpectancy7832.oracleNumericAuthority7838(
            available = oracle7259 != null, degenerate = oracleDegenerate7828,
            proven = oracleProven7263,
            evidencedRefuse = oracle7259?.reason == "NEGATIVE_EXPECTANCY_WITH_EVIDENCE_6915",
        )
        val forwardFallback7828 = if (!oracleNumeric7838) try {
            com.lifecyclebot.engine.ForwardOutcomeModel.forecast(
                predictionLane8849,
                candidate.score.toInt().coerceIn(0, 100),
                candidate.evidence["setupQuality"].orEmpty().ifBlank { "U" },
                try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name } catch (_: Throwable) { "UNKNOWN" },
                candidate.evidence["edgePhase"].orEmpty().ifBlank { "UNKNOWN" },
            )
        } catch (_: Throwable) { null } else null
        val forwardResolved7828 = com.lifecyclebot.engine.ForwardOutcomeModel.hasTerminalEvidence7838(forwardFallback7828)
        val currentCandidate7832 = if (!oracleNumeric7838 && !forwardResolved7828) try {
            CurrentCandidateExpectancy7832.estimate(
                score = candidate.score.toInt().coerceIn(0, 100), candidateConfidence = candidateConfidence7260,
                quality = candidate.evidence["setupQuality"].orEmpty(), edgePhase = candidate.evidence["edgePhase"].orEmpty(),
                oraclePWin = CurrentCandidateExpectancy7832.oracleProbability8871(oracleNumeric7838, oracle7259?.pWin),
                expectedSlipPct = com.lifecyclebot.v3.scoring.ExecutionCostPredictorAI.expectedExtraSlipPct(candidate.liquidityUsd),
            )
        } catch (_: Throwable) { null } else null
        if (currentCandidate7832 != null) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_CURRENT_CANDIDATE_EV_FALLBACK_7832")
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (currentCandidate7832.positive)
                "CROSS_ASSET_CURRENT_CANDIDATE_EV_POSITIVE_7832" else "CROSS_ASSET_CURRENT_CANDIDATE_EV_REFUSED_7832")
        } catch (_: Throwable) {}
        val expectancy8871 = CurrentCandidateExpectancy7832.admissionEstimate8871(
            oracleNumeric7838, oracle7259?.expectancyPct,
            forwardResolved7828, forwardFallback7828?.expectedPnl, currentCandidate7832)
        val liveExpectedPct7828 = expectancy8871.netPct
        val livePositiveEv7828 = liveExpectedPct7828?.isFinite() == true && liveExpectedPct7828 > 0.0
        if (candidate.assetClass == AssetClass.CRYPTO_ALT) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EV_BASIS_8871_${expectancy8871.basis.name}_" +
                if (livePositiveEv7828) "POSITIVE" else "NOT_POSITIVE")
        } catch (_: Throwable) {}
        // V5.0.8094 — owner: "the crypto trader picks no winners but runs at 150% average on rejected trades".
        // 8093 Cortex: CRYPTO_ALT refused +121% vs admitted -3.5%. The EV estimate here is not crypto-calibrated
        // (meme-built oracle, forward model, formula fallback); where this lane's own refused cohort measurably
        // out-earns its admitted cohort, that refusal is not evidence and does not bind. Hard safety still does.
        val evRefusalInverted8094 = try {
            val (adm, ref) = ForwardReturnLabeler7731.laneDecisionStats8094(
                com.lifecyclebot.engine.cortex.CrossAssetCortex7931.laneFor8107(candidate.assetClass, candidate.evidence["deskLane7391"]) ?: "")
            com.lifecyclebot.engine.refusalInverted8094(ref?.n60 ?: 0, ref?.meanNet60Pct ?: 0.0, ref?.stderr60Pct ?: 0.0,
                adm?.n60 ?: 0, adm?.meanNet60Pct ?: 0.0)
        } catch (_: Throwable) { false }
        if (evRefusalInverted8094 && !livePositiveEv7828) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_EV_REFUSAL_INVERTED_NOT_BINDING_8094_${candidate.assetClass.tag}")
        } catch (_: Throwable) {}
        // V5.0.8788 — owner: a LIVE CRYPTO_SPOT candidate this refusal would stop is admitted when the lane's own paper record
        // backs it (CryptoSpotPaperBacking8788: bounded per hour, automatic -0.1 SOL stop). Hard safety, route, toggle and wallet
        // refusals ran above; the oracle's hard-safety verdict still binds.
        // V5.0.9842 (R300) — "backs" is the coin's own read (CryptoTrend8886.ownReadRefusal9842), never a lane / cell / strategy record.
        val paperBacked8788 = candidate.mode.equals("LIVE", true) && !oracleHardSafety7287 && !livePositiveEv7828 && !evRefusalInverted8094 &&
            try { CryptoSpotPaperBacking8788.backs8788(candidate.evidence["lane8788"], System.currentTimeMillis(), candidate.evidence[com.lifecyclebot.perps.CryptoTrend8886.READ_9842], candidate.evidence["strategy7803"]) } catch (_: Throwable) { false }
        if (candidate.mode.equals("LIVE", true) && !oracleHardSafety7287 && !livePositiveEv7828 && !evRefusalInverted8094 && !paperBacked8788) {
            if (CryptoSpotPaperBacking8788.capacityWait8870(candidate.evidence["lane8788"], System.currentTimeMillis(), candidate.evidence[com.lifecyclebot.perps.CryptoTrend8886.READ_9842], candidate.evidence["strategy7803"]))
                return deferred(candidate, venue, "CRYPTO_PAPER_BACKING_CAPACITY_8870")
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_LIVE_NON_POSITIVE_EXPECTANCY_7828")
                if (oracleDegenerate7828) com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_DEGENERATE_ORACLE_FWD_FALLBACK_7828")
                if (candidate.assetClass == AssetClass.CRYPTO_ALT) ForensicLogger.lifecycle(
                    "CRYPTO_EXPECTANCY_BASIS_8871",
                    "asset=${candidate.assetId.take(52)} version=${candidate.candidateVersion} lane=$predictionLane8849 " +
                        "strategy=${candidate.evidence["strategy7803"].orEmpty()} basis=${expectancy8871.basis.name} " +
                        "netPct=$liveExpectedPct7828 score=${candidate.score} confidence=$candidateConfidence7260 " +
                        "quality=${candidate.evidence["setupQuality"].orEmpty()} phase=${candidate.evidence["edgePhase"].orEmpty()} " +
                        "sizeSol=${candidate.requestedSizeSol} priceAt=${candidate.priceObservedAtMs8870} " +
                        "oracleAuthority=$oracleNumeric7838 oracleReason=${oracle7259?.reason} oraclePWin=${oracle7259?.pWin} " +
                        "forwardSource=${forwardFallback7828?.source} forwardN=${forwardFallback7828?.samples} " +
                        "priorReason=${currentCandidate7832?.reason} priorPWin=${currentCandidate7832?.pWin} priorGross=${currentCandidate7832?.grossEdgePct} " +
                        "priorSlip=${currentCandidate7832?.executionCostPct} priorNet=${currentCandidate7832?.netExpectancyPct}",
                )
            } catch (_: Throwable) {}
            return blocked(candidate, venue, "LIVE_NON_POSITIVE_EXPECTANCY_7828")
        }
        // V5.0.8832: 8788 was accepted above at the expectancy check, but
        // silently refused again at the advisory Oracle gate. It also spent
        // its four hourly exceptions *before* this later gate. Honour the
        // already-evidenced paper exception only in advisory mode; proven
        // Oracle refusals and hard safety retain their existing authority.
        val advisoryPass7263 = !oracleProven7263 && !oracleHardSafety7287 &&
            (!candidate.mode.equals("LIVE", true) || livePositiveEv7828 ||
                paperBacked8788 || evRefusalInverted8094)
        if (advisoryPass7263) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_ORACLE_ADVISORY_PASS_7263")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    "CROSS_ASSET_ORACLE_ADVISORY_PASS_7263_${oracle7259?.verdict?.name ?: "UNAVAILABLE"}",
                )
            } catch (_: Throwable) {}
        }
        val provenAdmit7287 = oracleProven7263 && oracleAdmitted7262 && !oracleHardSafety7287
        // V5.0.7391 — same doctrine as the meme path (LearnedAdmissionAuthority
        // 7340/7384). The proof that makes the oracle PROVEN is built from meme
        // closes; it earns a refusal the right to bind only where the candidate's
        // OWN measured expectancy is negative and refusing still pays. 5.0.7389
        // promoted the oracle and every CRYPTO_ALT candidate (no crypto evidence
        // yet) was blocked on an unevidenced REFUSE: 27/27, zero opens.
        val evidencedRefuse7391 = oracle7259?.verdict == PredictiveEntryOracle6915.Verdict.REFUSE &&
            oracle7259.reason == "NEGATIVE_EXPECTANCY_WITH_EVIDENCE_6915"
        val refuseCohortRet7391 = try { OracleEdgeProof7263.refuseCohortMeanReturn7384() } catch (_: Throwable) { null }
        val refuseBinds7391 = evidencedRefuse7391 && OracleEdgeProof7263.mayRefuse9730() && (refuseCohortRet7391 == null || refuseCohortRet7391 <= 0.0)
        val provenNonBindingPass7391 = oracleProven7263 && !provenAdmit7287 && !oracleHardSafety7287 && !refuseBinds7391
        if (provenNonBindingPass7391) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    if (evidencedRefuse7391) "CROSS_ASSET_ORACLE_REFUSE_POSITIVE_COHORT_SHAPED_7391"
                    else "CROSS_ASSET_ORACLE_UNEVIDENCED_REFUSE_NOT_BINDING_7391",
                )
            } catch (_: Throwable) {}
        }
        if (!advisoryPass7263 && !provenAdmit7287 && !provenNonBindingPass7391) {
            val verdict7259 = oracle7259?.verdict?.name ?: "UNAVAILABLE"
            val reason7259 = if (oracleHardSafety7287) "ORACLE_HARD_SAFETY_REFUSE_7287" else "ORACLE_ADMIT_REQUIRED_7259:$verdict7259"
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_ORACLE_BLOCK_7259")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_ORACLE_BLOCK_7259_$verdict7259")
                ForensicLogger.lifecycle(
                    "CROSS_ASSET_ORACLE_BLOCK_7259",
                    "asset=${candidate.assetId.take(32)} class=${candidate.assetClass.tag} " +
                        "symbol=${candidate.symbol} verdict=$verdict7259 hardSafety=$oracleHardSafety7287 " +
                        "expectancyPct=${oracle7259?.expectancyPct} confidence=${oracle7259?.confidence} action=do_not_trade",
                )
            } catch (_: Throwable) {}
            return blocked(candidate, venue, reason7259)
        }

        // V5.0.7931 — the crypto universe and Markets meet the same live edge gate as
        // memecoins: Cortex refusal (once earned), proven-losing setups/stages/shapes and
        // measured cohorts. Unmeasured candidates still explore.
        // V5.0.8857 §TWO_ENGINES — the crypto trader is the simple engine: an integrity refusal of that gate binds it; a
        // learned door of the meme stack is counted and filed on its own record but does not refuse a LIVE crypto entry its
        // own lane record backs (CryptoSignalEngine8857; the 8788 hourly cap and loss stop are reserved at the seal below).
        var signalEngine8857 = false
        entryAssessment8871.refusal?.let { why ->
            val now8857 = System.currentTimeMillis()
            val integrity8857 = try { com.lifecyclebot.engine.cortex.CrossAssetCortex7931.refusalBinds8871(why, entryAssessment8871) } catch (_: Throwable) { true }
            if (CryptoSignalEngine8857.passes8857(candidate.mode.equals("LIVE", true), candidate.evidence["lane8788"], integrity8857, now8857,
                    candidate.evidence[com.lifecyclebot.perps.CryptoTrend8886.READ_9842], candidate.evidence["strategy7803"])) {
                signalEngine8857 = true
                CryptoSignalEngine8857.noteAdvisory8857(
                    com.lifecyclebot.engine.cortex.CrossAssetCortex7931.learningIdentity8372(candidate),
                    com.lifecyclebot.engine.cortex.CrossAssetCortex7931.laneFor8107(candidate.assetClass, candidate.evidence["deskLane7391"]).orEmpty(),
                    why, now8857, candidate.evidence["deskLane7391"].orEmpty(),
                    com.lifecyclebot.engine.cortex.CrossAssetCortex7931.firedSetup8857(candidate, now8857))
            } else {
                if (!integrity8857 && candidate.mode.equals("LIVE", true) &&
                    CryptoSpotPaperBacking8788.capacityWait8870(candidate.evidence["lane8788"], now8857, candidate.evidence[com.lifecyclebot.perps.CryptoTrend8886.READ_9842], candidate.evidence["strategy7803"]))
                    return deferred(candidate, venue, "CRYPTO_PAPER_BACKING_CAPACITY_8870")
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CROSS_ASSET_EDGE_REFUSED_7931_${candidate.mode.uppercase()}_${candidate.assetClass.tag}") } catch (_: Throwable) {}
                if (candidate.mode.equals("LIVE", true)) CryptoSignalEngine8857.noteBound8857(why, integrity8857)
                return blocked(candidate, venue, why)
            }
        }

        val shaping = CanonicalAssetEntryShaping6551(
            scorePenalty = if (candidate.score < 0.0) 1 else 0,
            // V5.0.7391 — an evidenced refusal whose refused cohort still pays trades at the floor size.
            sizeMultiplier = if (provenNonBindingPass7391 && evidencedRefuse7391 && OracleEdgeProof7263.mayRefuse9730()) 0.35
                else if (candidate.confidence.isFinite()) candidate.confidence.coerceIn(0.35, 1.0) else 0.35,
            // An admitted trade may still be sized conservatively, but it is
            // never relabelled PROBE_ONLY. V5.0.7287 — the 7262 paper
            // exploration probe is retired with every other probe.
            probe = false,
            reasons = candidate.evidence.entries.take(4).map { "${it.key}=${it.value}" },
        )
        val shapedSize = candidate.requestedSizeSol * shaping.sizeMultiplier
        val attemptId = ExecutableOpenGate.canonicalExecutionKey(
            mint = candidate.assetId, mode = candidate.mode, side = "BUY",
            lane = candidate.specialist.ifBlank { candidate.assetClass.tag }, candidateVersion = candidate.candidateVersion,
        )
        // V5.0.6892 §ADVISORY_SIZING_MUST_NOT_CLAIM_AN_EXECUTABLE_STAGE.
        //
        // V5.0.6704 already diagnosed this exact defect in
        // CanonicalSizingBridge6532: "its fallback fabricated a 7-part
        // execution key when no ExecutionIntent existed yet.
        // OrderSizeResolver interprets any nonblank causalEventId as
        // executable-stage telemetry and stamps SIZED_EXECUTABLE... generated
        // PHANTOM_SIZED_ONLY records: SIZE existed without immutable
        // INTENT/FDG/MARK authority."
        //
        // 6704's repair guarded the bridge's BLANK fallback. This call site
        // never goes through the bridge — it fabricates the same 7-part key
        // above and hands it straight to OrderSizeResolver6441.resolve, so the
        // guard never applied here. And it runs BEFORE
        // ExecutionDecisionSnapshot6510.record() below, so at stamp time no
        // intent owns that key and nothing has stamped INTENT on it.
        //
        // The 5.0.6890 acceptance annotation is this, measured:
        //   phantom=49 [QUALITY n=13 missing=NO_INTENT=13]
        //              [SHITCOIN n=2 missing=NO_INTENT=2]
        // NO_INTENT, not NO_MARK — and QUALITY/SHITCOIN are exactly
        // `candidate.specialist` values reaching this contract.
        //
        // Same fail-closed-for-telemetry-only repair as 6704: sizing resolves
        // identically and no lane, trader or probe is disabled; the stage stamp
        // is withheld until an immutable intent owns this mode/mint/version.
        // The BotService execution spine stamps SIZED_EXECUTABLE again once the
        // sealed intent exists, so genuine executable sizes stay visible.
        val sizingCausalEventId6892 = try {
            ExecutableOpenGate
                .activeExecutionIntent6519(candidate.mode.uppercase(), candidate.assetId, candidate.candidateVersion)
                ?.attemptId
                ?.takeIf { it.isNotBlank() }
                .orEmpty()
        } catch (_: Throwable) { "" }
        if (sizingCausalEventId6892.isBlank()) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector
                    .labelInc("ADVISORY_SIZE_STAMP_WITHHELD_6892")
            } catch (_: Throwable) {}
        }
        val sizing = CanonicalSizingBridge6532.resolve(
            requestedSol = shapedSize,
            assetClass = candidate.assetClass,
            laneName = candidate.specialist.ifBlank { candidate.assetClass.tag },
            // V5.0.7211 §AN_ABSENT_WALLET_IS_NOT_AN_INFINITE_WALLET.
            //
            // Was `?: Double.MAX_VALUE`. OrderSizeResolver6441:345 reads
            // `authoritativeCash = if (paperMode) PaperCapital… else walletSol`,
            // so on a LIVE candidate whose producer omitted the walletSol
            // evidence key this handed the resolver an infinite wallet. Both
            // hard caps downstream are computed FROM that number —
            // `cashCap = authoritativeCash` at :346 and
            // `RunnerCompoundingLadder6440.recommendedSizeSol(walletSol)` at
            // :336, whose result can LIFT the size via
            // `laddered = max(nudgedRisk, ladderTarget)` at :338. So the one
            // value that is supposed to bound an order also fed the thing that
            // raises it, and a missing map key removed both bounds at once.
            //
            // All six current producers do set the key (ForexTrader:774,
            // PerpsTraderAI:815, CryptoAltTrader:2612, MetalsTrader:710,
            // TokenizedStockTrader:1315, CommoditiesTrader:709), so this is
            // latent rather than firing today — but it is a default that makes
            // real money unbounded the moment a seventh producer is added or
            // one of those evidence maps changes shape, and it fails OPEN.
            //
            // 0.0 fails closed: the resolver refuses as not-executable and the
            // block is named, which is a missed entry the operator can see
            // rather than an unbounded one they cannot.
            walletSol = candidate.evidence["walletSol"]?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?: run {
                    try {
                        com.lifecyclebot.engine.PipelineHealthCollector
                            .labelInc("ENTRY_WALLET_EVIDENCE_ABSENT_FAIL_CLOSED_7211")
                    } catch (_: Throwable) {}
                    0.0
                },
            paperMode = candidate.mode.equals("PAPER", true),
            laneRiskCapSol = candidate.evidence["laneRiskCapSol"]?.toDoubleOrNull() ?: OrderSizeResolver6441.DEFAULT_LANE_RISK_CAP_SOL,
            laneMinExecutableSol = candidate.evidence["laneMinExecutableSol"]?.toDoubleOrNull() ?: 0.001,
            canonicalAssetId = candidate.assetId,
            symbol = candidate.symbol,
            price = candidate.price,
            candidateVersion = candidate.candidateVersion,
            source = "CanonicalAssetEntryContract6551",
            causalEventId = sizingCausalEventId6892,
        )
        if (!sizing.executable) return blocked(candidate, venue, "SIZE_NOT_EXECUTABLE:${sizing.reason}")
        finalSizeRefusal9320(sizing.finalSizeSol, candidate.minimumFinalSizeSol9320)?.let {
            return blocked(candidate, venue, it)
        }
        CanonicalEntryAuthority6540.markSizedFor6551(candidate.assetClass, candidate.symbol)

        // V5.0.7458 — continuity proof between specialist sizing and the
        // canonical lane that is about to be sealed into the execution intent.
        // Telemetry only: this must surface a silent lane swap without creating
        // a new throughput choke while legacy paths are still being converged.
        if (candidate.assetClass == AssetClass.SOLANA_TOKEN) {
            val dispatchLane7458 = candidate.specialist.ifBlank { candidate.assetClass.tag }
            try {
                GlobalCapitalArbitration6617.verifySpecialistProposal7458(
                    lane = dispatchLane7458,
                    specialistId = dispatchLane7458,
                    mint = candidate.assetId,
                    dispatchedSol = sizing.finalSizeSol,
                )
            } catch (_: Throwable) {}
        }

        val verdict = if (shaping.probe) "PROBE_ONLY" else "BUY"
        // The exception must pass Oracle, Cortex, and executable sizing before
        // spending the bounded quota. Hold a permit through intent registration
        // so competing signal workers cannot exceed the shared hourly cap.
        val backingReserved8832 = if (paperBacked8788 || signalEngine8857) try {
            CryptoSpotPaperBacking8788.reserve8832(candidate.evidence["lane8788"], System.currentTimeMillis(), attemptId, candidate.evidence[com.lifecyclebot.perps.CryptoTrend8886.READ_9842], candidate.evidence["strategy7803"])
        } catch (_: Throwable) { false } else false
        if ((paperBacked8788 || signalEngine8857) && !backingReserved8832) {
            if (CryptoSpotPaperBacking8788.capacityWait8870(candidate.evidence["lane8788"], System.currentTimeMillis(), candidate.evidence[com.lifecyclebot.perps.CryptoTrend8886.READ_9842], candidate.evidence["strategy7803"]))
                return deferred(candidate, venue, "CRYPTO_PAPER_BACKING_CAPACITY_8870")
            return blocked(candidate, venue, "CRYPTO_PAPER_BACKING_CAP_OR_PROOF_CHANGED_8832")
        }
        val sealedDecision6613 = ExecutionDecisionSnapshot6510.record(
            ExecutionDecisionSnapshot(
                mint = candidate.assetId, candidateVersion = candidate.candidateVersion,
                verdict = verdict, executionLane = candidate.specialist.ifBlank { candidate.assetClass.tag },
                score = candidate.score, generatedAtMs = System.currentTimeMillis(), mode = candidate.mode.uppercase(),
                authorityVersion = 6551L, authoritativeSignal = "BUY", safetyVerdict = "CLEAR",
                resolvedSizeSol = sizing.finalSizeSol,
            )
        )
        val intent = ExecutableOpenGate.ExecutionIntent(
            attemptId = attemptId, candidateId = candidate.assetId, candidateVersion = candidate.candidateVersion,
            mint = candidate.assetId, mode = candidate.mode.uppercase(), canonicalLane = candidate.specialist.ifBlank { candidate.assetClass.tag },
            fdgVerdict = verdict, fdgAllowed = true, authorityVersion = sealedDecision6613.authorityVersion,
            resolvedSize = sizing.finalSizeSol, createdAt = System.currentTimeMillis(), symbol = candidate.symbol,
            effectiveEntryScore7256 = candidate.score.toInt(),
            authoritativeSignal = "BUY", safetyVerdict = "CLEAR", fdgReason = "CANONICAL_FDG_6551",
            diagnosticSignal = candidate.diagnosticSignal, safetyTier = "CLEAR", liquidityUsd = candidate.liquidityUsd,
            hardNoReasons = emptyList(), requiresSolanaTokenMap = candidate.assetClass == AssetClass.SOLANA_TOKEN,
            action = "OPEN", direction = if (candidate.direction.equals("SHORT", true)) "SHORT" else "LONG",
            assetClassTag = candidate.assetClass.tag,
            finalDecision6613 = if (verdict == "PROBE_ONLY") ExecutableOpenGate.CanonicalFinalDecision6613.PROBE_ONLY else ExecutableOpenGate.CanonicalFinalDecision6613.BUY,
            decisionAuthorityId6613 = "CANONICAL_ASSET_FDG_6551:${sealedDecision6613.authorityVersion}",
            fdgDecisionId6613 = "${candidate.mode.uppercase()}:${candidate.assetId}:${candidate.candidateVersion}:${candidate.specialist.ifBlank { candidate.assetClass.tag }}",
            fdgEvidence6613 = "assetClass=${candidate.assetClass.tag};score=${candidate.score};confidence=${candidate.confidence};hardNo=0",
            expiresAtMs6613 = System.currentTimeMillis() + if (candidate.mode.equals("PAPER", true)) 180_000L else 45_000L,
            cortexLearningLane8372 = com.lifecyclebot.engine.cortex.CrossAssetCortex7931.laneFor8107(
                candidate.assetClass, candidate.evidence["deskLane7391"]).orEmpty(),
            cortexLearningIdentity8372 = com.lifecyclebot.engine.cortex.CrossAssetCortex7931.learningIdentity8372(candidate),
            spotScaleLeverage8418 = SpotScale8418.fromEvidence(candidate.evidence),
        )
        val registered = ExecutableOpenGate.registerCanonicalIntent6554(intent)
            ?: run {
                if (backingReserved8832) CryptoSpotPaperBacking8788.release8832(attemptId)
                return deferred(candidate, venue, "EXEC_INTENT_REGISTRATION_FAILED")
            }
        // A 6533 specialist may already have sealed this exact candidate.
        // Adopt it only when immutable identity and exact resolved size agree;
        // never mint a rival authority or silently debit a differently-sized lot.
        if (registered.mint != candidate.assetId || registered.candidateVersion != candidate.candidateVersion ||
            !registered.mode.equals(candidate.mode, true) ||
            kotlin.math.abs(registered.resolvedSize - sizing.finalSizeSol) > 1e-9 ||
            kotlin.math.abs(registered.spotScaleLeverage8418 - intent.spotScaleLeverage8418) > 1e-9) {   // V5.0.8418 — the SPOT multiple is part of the seal
            if (backingReserved8832) CryptoSpotPaperBacking8788.release8832(attemptId)
            return blocked(candidate, venue, "UPSTREAM_INTENT_CONFLICT")
        }
        if (backingReserved8832 && !CryptoSpotPaperBacking8788.commit8832(attemptId))
            return blocked(candidate, venue, "CRYPTO_PAPER_BACKING_COMMIT_FAILED_8832")
        pending["${registered.mode}:${candidate.assetId}:${candidate.candidateVersion}"] = registered
        immutableIntentAttempts6647.add(registered.attemptId)
        CanonicalEntryAuthority6540.markAuthAllowFor6551(candidate.assetClass, candidate.symbol)
        CanonicalEntryAuthority6540.markIntentCreatedFor6551(candidate.assetClass, candidate.symbol, registered.attemptId)
        try {
            com.lifecyclebot.engine.ForensicLogger.phase(com.lifecyclebot.engine.ForensicLogger.PHASE.FDG, candidate.symbol, "path=${candidate.specialist.uppercase()} mode=${candidate.mode.uppercase()} verdict=$verdict sealed=true assetClass=${candidate.assetClass}")
            ForensicLogger.lifecycle("CANONICAL_FDG_INTENT_SEALED_6551", "asset=${candidate.assetId.take(16)} class=${candidate.assetClass} verdict=$verdict registered=true")
        } catch (_: Throwable) {}
        val resultShaping = shaping.copy(sizeMultiplier = if (shaping.sizeMultiplier > 0.0) sizing.finalSizeSol / candidate.requestedSizeSol.coerceAtLeast(0.0000001) else 1.0)
        // V5.0.7931 — every admitted cross-asset decision is a forward label and a Cortex capture.
        try { com.lifecyclebot.engine.cortex.CrossAssetCortex7931.observe(candidate, true, null) } catch (_: Throwable) {}
        return if (shaping.probe) CanonicalAssetEntryResult6551.Probe(registered, registered.resolvedSize, venue, resultShaping)
        else CanonicalAssetEntryResult6551.Allowed(registered, registered.resolvedSize, venue, resultShaping)
    }

    fun undispatchedPendingCount6569(assetClass: AssetClass): Long {
        expirePending6554()
        return pending.values.count { intentAssetClass6569(it) == assetClass && it.attemptId !in dispatchedAttempts6569 }.toLong()
    }

    /** V5.0.7803 — dispatched live intents awaiting wallet/fill proof. */
    internal fun dispatchedPendingCount7803(assetClass: AssetClass): Long {
        expirePending6554()
        return pending.values.count {
            intentAssetClass6569(it) == assetClass && it.attemptId in dispatchedAttempts6569
        }.toLong()
    }

    /**
     * V5.0.7803 — close the exact live Crypto dispatch when wallet recovery
     * proves the holding after an async verification-pending buy.
     *
     * Never guesses: confirmation is allowed only when exactly one dispatched,
     * non-terminal LIVE CRYPTO_ALT intent matches either the canonical asset id
     * or its symbol. Ambiguous/no-match recovery stays position-safe but leaves
     * the intent pending for its normal timeout/forensics.
     */
    internal fun confirmRecoveredCryptoOpen7803(
        assetId: String,
        symbol: String,
        positionId: String,
    ): Boolean {
        expirePending6554()
        if (positionId.isBlank()) return false
        val cleanSymbol = symbol.trim()
        val matches = pending.values.filter { intent ->
            intent.mode.equals("LIVE", true) &&
                intentAssetClass6569(intent) == AssetClass.CRYPTO_ALT &&
                intent.attemptId in dispatchedAttempts6569 &&
                !terminalByAttempt6647.containsKey(intent.attemptId) &&
                (intent.mint == assetId ||
                    (cleanSymbol.isNotBlank() && intent.symbol.equals(cleanSymbol, true)))
        }.distinctBy { it.attemptId }
        if (matches.size != 1) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    if (matches.isEmpty()) "CRYPTO_RECOVERY_NO_PENDING_INTENT_7803"
                    else "CRYPTO_RECOVERY_AMBIGUOUS_PENDING_INTENT_7803"
                )
            } catch (_: Throwable) {}
            return false
        }
        val intent = matches.single()
        markConfirmed(intent, positionId)
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_RECOVERY_PENDING_INTENT_CONFIRMED_7803")
            ForensicLogger.lifecycle(
                "CRYPTO_RECOVERY_PENDING_INTENT_CONFIRMED_7803",
                "asset=${assetId.take(20)} symbol=$cleanSymbol positionId=${positionId.take(32)} attemptId=${intent.attemptId.take(48)}",
            )
        } catch (_: Throwable) {}
        return true
    }

    fun findPending(assetId: String, mode: String, candidateVersion: Long? = null): ExecutableOpenGate.ExecutionIntent? {
        expirePending6554()
        val prefix = "${mode.uppercase()}:$assetId:"
        return pending.entries.firstOrNull { it.key.startsWith(prefix) && (candidateVersion == null || it.value.candidateVersion == candidateVersion) }?.value
    }

    private fun learningSeal8372(intent: ExecutableOpenGate.ExecutionIntent) =
        com.lifecyclebot.engine.cortex.CrossAssetLearningSeal8372.Seal(intent.mint, intent.mode, intent.candidateVersion,
            intent.assetClassTag, intent.cortexLearningLane8372, intent.createdAt, intent.direction,
            intent.cortexLearningIdentity8372, intent.attemptId, intent.symbol)

    /** Called only by the executor that holds this immutable pending intent and its same-order confirmed fill. */
    internal fun bindConfirmedMarketLearning8372(intent: ExecutableOpenGate.ExecutionIntent,
                                                 fill: com.lifecyclebot.perps.MarketsLiveExecutor.MarketsFill6486,
                                                 executedSymbol: String): Boolean {
        if (!fill.confirmed || pending["${intent.mode}:${intent.mint}:${intent.candidateVersion}"] != intent) return false
        val p = CanonicalPositionAuthority6441.getPosition(fill.positionId) ?: return false
        val binding = com.lifecyclebot.engine.cortex.CrossAssetLearningSeal8372.confirmedMarketBinding(
            learningSeal8372(intent),
            com.lifecyclebot.engine.cortex.CrossAssetLearningSeal8372.ConfirmedFill(fill.positionId, fill.targetMint,
                fill.signature.orEmpty(), fill.route, fill.proofState, fill.filledQtyRaw.signum() > 0,
                fill.principalSol.isFinite() && fill.principalSol > 0.0, fill.flashPositionKey.orEmpty(),
                intent.attemptId, intent.candidateVersion, executedSymbol),
            com.lifecyclebot.engine.cortex.CrossAssetLearningSeal8372.ConfirmedPosition(p.positionId, p.mint, p.runId,
                p.mode, p.assetClass.tag, p.symbol, p.openedAtMs))
        if (binding == null) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKET_CORTEX_ALIAS_UNPROVED_8372") } catch (_: Throwable) {}
            return false
        }
        com.lifecyclebot.engine.cortex.Cortex7885.bindPosition8076(p.positionId, binding.canonicalMint, binding.lane,
            p.mode, p.openedAtMs, learningIdentity8372 = binding.learningIdentity)
        return true
    }

    /** Exact already-sealed learning metadata, read without expiring/mutating execution state under the position lock. */
    internal fun learningLaneForOpen8372(mint: String, mode: String, assetClass: AssetClass,
                                         candidateVersion: Long, openedAtMs: Long): String? =
        com.lifecyclebot.engine.cortex.CrossAssetLearningSeal8372.resolve(mint, mode, assetClass.tag,
            candidateVersion, openedAtMs, pending.values.map(::learningSeal8372))

    fun markDispatch(intent: ExecutableOpenGate.ExecutionIntent) {
        if (terminalByAttempt6647.containsKey(intent.attemptId)) return
        if (dispatchedAttempts6569.add(intent.attemptId)) {
            dispatchHistory6647.add(intent.attemptId)
            dispatchedAtMs6647.putIfAbsent(intent.attemptId, System.currentTimeMillis())
            val cls7815 = intentAssetClass6569(intent)
            assetClassByDispatchAttempt7815.putIfAbsent(intent.attemptId, cls7815)
            CanonicalEntryAuthority6540.markAdapterDispatchFor6551(cls7815, intent.symbol)
        }
    }

    /** V5.0.7809 — true only for an attempt this authority dispatched that has no terminal yet. */
    internal fun isDispatchedNonTerminal7809(attemptId: String): Boolean =
        attemptId in dispatchedAttempts6569 && !terminalByAttempt6647.containsKey(attemptId)

    fun markConfirmed(intent: ExecutableOpenGate.ExecutionIntent, positionId: String) {
        if (terminalByAttempt6647.putIfAbsent(intent.attemptId, "CONFIRMED:$positionId") != null) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_DUPLICATE_TERMINAL_SUPPRESSED_6647") } catch (_: Throwable) {}
            return
        }
        // The old generic CRYPTO_ALT canonical lane lost the desk owner's CRYPTO_EXPRESS/QUALITY/... assessment.
        // Use this EXACT confirmed intent's frozen learning lane; never rewrite execution ownership or infer a symbol.
        try {
            val p8372 = CanonicalPositionAuthority6441.getPosition(positionId)
            if (p8372 != null) {
                val learningLane8372 = com.lifecyclebot.engine.cortex.CrossAssetLearningSeal8372.resolve(
                    p8372.mint, p8372.mode, p8372.assetClass.tag, intent.candidateVersion, p8372.openedAtMs,
                    listOf(learningSeal8372(intent)))
                if (learningLane8372 != null) com.lifecyclebot.engine.cortex.Cortex7885.bindPosition8076(
                    positionId, p8372.mint, learningLane8372, p8372.mode, p8372.openedAtMs,
                    learningIdentity8372 = intent.cortexLearningIdentity8372.takeIf { it.isNotBlank() })
            }
        } catch (_: Throwable) {}
        pending.remove("${intent.mode}:${intent.mint}:${intent.candidateVersion}")
        try { CryptoSpotPaperBacking8788.intentEnded8930(intent.attemptId, filled = true) } catch (_: Throwable) {}   // V5.0.8931
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_PENDING_CONFIRMED_RELEASE") } catch (_: Throwable) {}
        dispatchedAttempts6569.remove(intent.attemptId)
        try { AlphaLatencyTruth7451.markConfirmed(intent.mint) } catch (_: Throwable) {}
        CanonicalEntryAuthority6540.markOpenConfirmedFor6551(intentAssetClass6569(intent), intent.symbol, positionId)
    }

    fun markFailed(intent: ExecutableOpenGate.ExecutionIntent, reason: String) = releasePending6554(intent, "FAILED", reason)
    fun markDeferred(intent: ExecutableOpenGate.ExecutionIntent, reason: String) = releasePending6554(intent, "DEFERRED", reason)
    fun markCancelled(intent: ExecutableOpenGate.ExecutionIntent, reason: String) = releasePending6554(intent, "CANCELLED", reason)

    private fun releasePending6554(intent: ExecutableOpenGate.ExecutionIntent, state: String, reason: String) {
        if (terminalByAttempt6647.putIfAbsent(intent.attemptId, "$state:$reason") != null) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_DUPLICATE_TERMINAL_SUPPRESSED_6647") } catch (_: Throwable) {}
            return
        }
        val wasDispatched6647 = dispatchedAttempts6569.remove(intent.attemptId)
        // V5.0.8931 — ended before any dispatch: nothing was sent, so nothing filled and the crypto backing slot comes back. A
        // dispatched swap that failed keeps its slot (its transaction could still land).
        if (!wasDispatched6647) try { CryptoSpotPaperBacking8788.intentEnded8930(intent.attemptId, filled = false) } catch (_: Throwable) {}
        if (!wasDispatched6647)
            CanonicalEntryAuthority6540.markDispatchRejectFor6569(intentAssetClass6569(intent), intent.symbol, "$state:$reason")
        else try {
            // V5.0.7313 — dispatched, then failed: had no bucket, so the funnel
            // read dispatch=8 dispatchReject=0 open=0 with nothing unexplained.
            val cls7313 = intentAssetClass6569(intent).tag
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DISPATCH_FAIL_7313_$cls7313")
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DISPATCH_FAIL_7313_${cls7313}_${reason.substringBefore(':').take(40)}")
            ForensicLogger.lifecycle("DISPATCH_FAIL_7313", "asset=$cls7313 symbol=${intent.symbol} state=$state reason=${reason.take(160)}")
        } catch (_: Throwable) {}
        if (pending.remove("${intent.mode}:${intent.mint}:${intent.candidateVersion}") != null) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_PENDING_${state}_RELEASE")
                ForensicLogger.lifecycle("CANONICAL_PENDING_${state}_RELEASE", "attemptId=${intent.attemptId} asset=${intent.mint.take(16)} reason=${reason.take(120)}")
            } catch (_: Throwable) {}
        }
    }

    data class CardinalitySnapshot6647(
        val immutableIntentsForDispatches: Long,
        val dispatches: Long,
        val terminalResultsForDispatches: Long,
    )

    fun cardinalitySnapshot6647(): CardinalitySnapshot6647 = CardinalitySnapshot6647(
        immutableIntentsForDispatches = dispatchHistory6647.count { it in immutableIntentAttempts6647 }.toLong(),
        dispatches = dispatchHistory6647.size.toLong(),
        terminalResultsForDispatches = dispatchHistory6647.count { terminalByAttempt6647.containsKey(it) }.toLong(),
    )

    /** Cardinality for attempts whose one dispatch began inside the acceptance
     * window. Terminal state is read at window close, so an attempt dispatched
     * just before the boundary cannot be miscounted as a terminal-only event in
     * the following window. */
    fun cardinalityForWindow6647(fromInclusiveMs: Long, toInclusiveMs: Long): CardinalitySnapshot6647 {
        // V5.0.7809 — named exclusion LIVE_DISPATCH_IN_FLIGHT_WITHIN_CONFIRM_BUDGET_7809:
        // a LIVE attempt that is dispatched, still pending and non-terminal, and was
        // dispatched less than IN_FLIGHT_CONFIRM_BUDGET_MS_7809 ago is a swap awaiting
        // wallet proof (the 7803 contract's valid intermediate state), not a missing
        // terminal. Older in-flight attempts and every PAPER attempt (paper dispatch
        // and confirm share one lock) still count. Field Manual L238.
        val nowMs7809 = System.currentTimeMillis()
        val livePendingAttempts7809 = pending.values.asSequence()
            .filter { it.mode.equals("LIVE", true) }.map { it.attemptId }.toSet()
        val attempts = dispatchedAtMs6647.entries.asSequence()
            .filter { (_, atMs) -> atMs in fromInclusiveMs..toInclusiveMs }
            .filterNot { (attemptId, atMs) ->
                // V5.0.7868 — a signed live swap awaiting wallet proof stays a valid
                // in-flight state until it confirms or expires at DISPATCHED_TTL (which
                // writes the EXPIRED terminal). The 60 s budget failed acceptance 38/39.
                attemptId in livePendingAttempts7809 && isDispatchedNonTerminal7809(attemptId) &&
                    nowMs7809 - atMs < DISPATCHED_TTL_MS_7313
            }
            .map { it.key }
            .toList()
        return CardinalitySnapshot6647(
            immutableIntentsForDispatches = attempts.count { it in immutableIntentAttempts6647 }.toLong(),
            dispatches = attempts.size.toLong(),
            terminalResultsForDispatches = attempts.count { terminalByAttempt6647.containsKey(it) }.toLong(),
        )
    }

    data class AssetDispatchAccounting7815(
        val dispatches: Long,
        val pendingNonTerminal: Long,
        val terminalResults: Long,
    ) {
        val unaccounted: Long get() = (dispatches - pendingNonTerminal - terminalResults).coerceAtLeast(0L)
    }

    /**
     * V5.0.7815 — asset-scoped dispatch accounting for runtime acceptance.
     * OPEN is one terminal result; FAILED/DEFERRED/CANCELLED/EXPIRED are also
     * terminal results. A failed dispatch must not be mislabeled
     * DISPATCH_WITHOUT_OPEN_OR_PENDING merely because it correctly left pending.
     */
    fun dispatchAccountingForWindow7815(
        assetClass: AssetClass,
        fromInclusiveMs: Long,
        toInclusiveMs: Long,
    ): AssetDispatchAccounting7815 {
        val attempts = dispatchedAtMs6647.entries.asSequence()
            .filter { (_, atMs) -> atMs in fromInclusiveMs..toInclusiveMs }
            .filter { (attemptId, _) -> assetClassByDispatchAttempt7815[attemptId] == assetClass }
            .map { it.key }
            .toList()
        return AssetDispatchAccounting7815(
            dispatches = attempts.size.toLong(),
            pendingNonTerminal = attempts.count { isDispatchedNonTerminal7809(it) }.toLong(),
            terminalResults = attempts.count { terminalByAttempt6647.containsKey(it) }.toLong(),
        )
    }

    private fun deferred(c: CanonicalAssetEntryCandidate6551, venue: String, reason: String): CanonicalAssetEntryResult6551.Deferred {
        CanonicalEntryAuthority6540.markAuthWaitFor9043(c.assetClass, c.symbol, reason)
        try { com.lifecyclebot.engine.cortex.CrossAssetCortex7931.observe(c, false, reason) } catch (_: Throwable) {}
        return CanonicalAssetEntryResult6551.Deferred(reason)
    }

    private fun blocked(c: CanonicalAssetEntryCandidate6551, venue: String, reason: String): CanonicalAssetEntryResult6551.Blocked {
        CanonicalEntryAuthority6540.markAuthBlockFor6551(c.assetClass, c.symbol, reason)
        try { com.lifecyclebot.engine.cortex.CrossAssetCortex7931.observe(c, false, reason) } catch (_: Throwable) {}
        return CanonicalAssetEntryResult6551.Blocked(reason)
    }
}
