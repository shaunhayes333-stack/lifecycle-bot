package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class AateBrainContribution6512(
    val brain: String, val role: String, val weight: Double, val effect: Double,
    val pWin: Double? = null, val expectedPnlPct: Double? = null,
    val moonshotP: Double? = null, val rugP: Double? = null,
    val scoreDelta: Double = 0.0, val sizeMultiplier: Double = 1.0, val tactic: String = "",
)

/**
 * V5.0.9642 — an uncalibrated specialist opinion may preserve a conservative
 * size reduction, but it may not enlarge the size already approved by the
 * canonical risk/route resolver.  This is deliberately pure so the exact
 * boundary is exercised without constructing an FDG candidate.
 */
object AatePolicyEvidence9642 {
    fun nonUpliftingDeskSizeMultiplier(contributors: List<AateBrainContribution6512>): Double {
        if (contributors.isEmpty()) return 1.0
        val weightSum = contributors.sumOf { it.weight.coerceIn(0.0, 1.0) }
        if (weightSum <= 0.0) return 1.0
        val weighted = contributors.sumOf {
            it.sizeMultiplier.coerceIn(0.05, 3.0) * it.weight.coerceIn(0.0, 1.0)
        } / weightSum
        return weighted.coerceIn(0.65, 1.0)
    }
}

data class AateStrategyContext6512(
    val candidateId: String, val runtimeGeneration: Long, val mode: String,
    val mint: String, val symbol: String, val candidateVersion: Long,
    val primaryStrategy: String, val source: String, val regime: String,
)

data class AateDecisionEnvelope6512(
    val envelopeId: String, val revision: Long, val context: AateStrategyContext6512,
    val action: String, val pWin: Double?, val expectedPnlPct: Double?,
    val moonshotP: Double?, val rugP: Double?, val scoreBase: Double, val scoreFinal: Double,
    val sizeBase: Double, val sizeFinal: Double, val tactic: String,
    val hardSafety: List<String>, val contributors: List<AateBrainContribution6512>,
    val learningState: String, val executionTicket: String = "", val sealed: Boolean = false,
    val positionId: String = "", val createdAtMs: Long = System.currentTimeMillis(),
    /** V5.0.8136 — the exact entry identity sealed at the canonical open (AateEntryIdentity8136). */
    val entryIdentity8136: AateEntryIdentity8136? = null,
)

object PolicySynthesizer6512 {
    private val revisions = AtomicLong(0L)
    fun synthesize(
        context: AateStrategyContext6512, proposedAction: String,
        scoreBase: Double, scoreFinal: Double, sizeBase: Double, sizeFinal: Double,
        tactic: String, hardSafety: List<String>, contributors: List<AateBrainContribution6512>,
        learningState: String,
    ): AateDecisionEnvelope6512 {
        val bounded = contributors.map { it.copy(
            weight = it.weight.coerceIn(0.0, 1.0), effect = it.effect.coerceIn(-1.0, 1.0),
            pWin = it.pWin?.coerceIn(0.0, 1.0), moonshotP = it.moonshotP?.coerceIn(0.0, 1.0),
            rugP = it.rugP?.coerceIn(0.0, 1.0), sizeMultiplier = it.sizeMultiplier.coerceIn(0.05, 3.0),
        ) }
        val wp = bounded.mapNotNull { c -> c.pWin?.let { it to c.weight } }
        val pWin = if (wp.isEmpty()) null else wp.sumOf { it.first * it.second } / wp.sumOf { it.second }.coerceAtLeast(0.0001)
        val we = bounded.mapNotNull { c -> c.expectedPnlPct?.let { it to c.weight } }
        val ev = if (we.isEmpty()) null else we.sumOf { it.first * it.second } / we.sumOf { it.second }.coerceAtLeast(0.0001)
        val moon = bounded.mapNotNull { c -> c.moonshotP?.let { it to c.weight } }.maxOfOrNull { it.first }
        val rug = bounded.mapNotNull { c -> c.rugP?.let { it to c.weight } }.maxOfOrNull { it.first }
        val action = if (hardSafety.isNotEmpty()) "BLOCK" else proposedAction.uppercase()
        val rev = revisions.incrementAndGet()
        return AateDecisionEnvelope6512(
            envelopeId = "${context.runtimeGeneration}:${context.mode}:${context.mint}:${context.candidateVersion}:$rev",
            revision = rev, context = context, action = action, pWin = pWin,
            expectedPnlPct = ev, moonshotP = moon, rugP = rug,
            scoreBase = scoreBase, scoreFinal = scoreFinal, sizeBase = sizeBase,
            sizeFinal = sizeFinal.coerceAtLeast(0.0), tactic = tactic,
            hardSafety = hardSafety.distinct(), contributors = bounded, learningState = learningState,
        )
    }
}

object AateDecisionFabric6512 {
    private val byAuthority = ConcurrentHashMap<String, AateDecisionEnvelope6512>()
    private val byAttempt = ConcurrentHashMap<String, AateDecisionEnvelope6512>()
    private val byPosition = ConcurrentHashMap<String, AateDecisionEnvelope6512>()
    private val rewardedPositions = ConcurrentHashMap.newKeySet<String>()
    private val policies = AtomicLong(0L); private val rewards = AtomicLong(0L)

    private fun key(mode: String, mint: String, version: Long, lane: String): String =
        "${BotRuntimeController.currentGeneration()}:${mode.uppercase()}:${mint.trim()}:$version:${lane.uppercase()}"

    fun record(e: AateDecisionEnvelope6512): AateDecisionEnvelope6512 {
        val c = e.context
        byAuthority[key(c.mode, c.mint, c.candidateVersion, c.primaryStrategy)] = e
        try { EpisodeTrace8395.onElection(c.mode, c.mint, c.candidateVersion, c.primaryStrategy, e.createdAtMs, e.pWin, e.expectedPnlPct, e.action) } catch (_: Throwable) {}
        policies.incrementAndGet(); emitPolicy(e); return e
    }

    fun get(mode: String, mint: String, version: Long, lane: String): AateDecisionEnvelope6512? =
        byAuthority[key(mode, mint, version, lane)]

    fun sealForExecution(attemptId: String, mode: String, mint: String, version: Long, lane: String): AateDecisionEnvelope6512? {
        if (attemptId.isBlank()) return null
        val prior = get(mode, mint, version, lane) ?: return null
        val sealed = prior.copy(executionTicket = attemptId, sealed = true)
        byAuthority[key(mode, mint, version, lane)] = sealed; byAttempt[attemptId] = sealed
        try { EpisodeTrace8395.onTicket(attemptId, mode, mint, version, lane, System.currentTimeMillis(), sealed.sizeFinal) } catch (_: Throwable) {}
        emitPolicy(sealed); return sealed
    }

    fun attachPosition(positionId: String, mode: String, mint: String, lane: String, candidateVersion7863: Long = 0L): Boolean {
        if (positionId.isBlank() || mint.isBlank() || lane.isBlank()) return false

        byPosition[positionId]?.let { return it.context.mode.equals(mode, true) && it.context.mint == mint && it.context.primaryStrategy.equals(lane, true) }
        val e = byAuthority.values.asSequence()
            .filter { it.context.runtimeGeneration == BotRuntimeController.currentGeneration() }
            .filter { it.context.mode.equals(mode, true) && it.context.mint == mint && it.context.primaryStrategy.equals(lane, true) }
            .filter { candidateVersion7863 <= 0L || it.context.candidateVersion == candidateVersion7863 }
            .maxByOrNull { it.revision }
        if (e == null) {
            try { PipelineHealthCollector.labelInc("AATE_POSITION_ATTRIBUTION_MISSING_6681") } catch (_: Throwable) {}
            return false
        }
        run {
            val weight6713 = e.contributors.sumOf { it.weight }.coerceAtLeast(0.0001)
            val effect6713 = e.contributors.sumOf {
                ((it.effect + 1.0) * 0.5).coerceIn(0.0, 1.0) * it.weight
            } / weight6713
            try {
                UnifiedPolicyHead.bindDecisionFallback6713(
                    positionId = positionId,
                    mint = mint,
                    ownerLane = lane,
                    scoreFinal = e.scoreFinal,
                    pWin = e.pWin,
                    expectedPnlPct = e.expectedPnlPct,
                    rugP = e.rugP,
                    contributorEffect01 = effect6713,
                )
            } catch (_: Throwable) { false }
        }

        // V5.0.7470 P0-8 — bind the exact hypothesis/variant at the SAME
        // canonical OPEN boundary as UnifiedPolicy. The engine previously had
        // no production caller for bindExecutedPosition7428(), so fresh opens
        // could stamp hundreds of decision arms but terminal finality had no
        // position-bound arm to credit. Use the immutable AATE envelope's
        // candidateVersion + owner lane; never recompute current version/lane.
        val hypothesisVariant7470 = try {
            StrategyHypothesisEngine.bindExecutedPosition7428(
                positionId = positionId,
                mint = mint,
                candidateVersion = e.context.candidateVersion,
                lane = e.context.primaryStrategy, mode7863 = e.context.mode,
            )
        } catch (_: Throwable) { "" }
        try {
            PipelineHealthCollector.labelInc(
                if (hypothesisVariant7470.isNotBlank())
                    "AATE_HYPOTHESIS_POSITION_BOUND_7470"
                else "AATE_HYPOTHESIS_POSITION_BIND_NO_VARIANT_7470"
            )
        } catch (_: Throwable) {}

        byPosition[positionId] = e.copy(positionId = positionId)
        sealEntryIdentity8136(positionId, e, hypothesisVariant7470)
        try { PipelineHealthCollector.labelInc("AATE_POSITION_ATTRIBUTION_LINKED_6512") } catch (_: Throwable) {}
        return true
    }

    // ── V5.0.8136 — sealed entry identity: seal at open, restore at the close, attribution classified ──

    /** Canonical open: seal the exact entry identity beside the envelope link (survives a restart). */
    private fun sealEntryIdentity8136(positionId: String, e: AateDecisionEnvelope6512, variant: String) {
        try {
            val c = e.context
            val setup = try {
                StrategyHypothesisEngine.entrySetupTag8091(positionId, c.mint, c.primaryStrategy, c.candidateVersion)
            } catch (_: Throwable) { "" }
            val id = AateEntryIdentity8136(
                mode = c.mode.uppercase(), mint = c.mint, positionId = positionId, candidateVersion = c.candidateVersion,
                ownerLane = c.primaryStrategy.uppercase(), exactSetup = setup, strategyVariant = variant, tactic = e.tactic,
                // Entry / exit style come from the entry snapshot, written after this open; the close fills them.
                entryStyle = "", exitPolicy = "",
                evidenceVersion = "rev${e.revision}:${e.learningState.take(32)}", decisionTimestampMs = e.createdAtMs,
                scoreFinal = e.scoreFinal, pWin = e.pWin, expectedPnlPct = e.expectedPnlPct, rugP = e.rugP,
                contributors = e.contributors, shadow = AateEntryIdentityBook8136.isShadowMode8136(c.mode),
            )
            if (AateEntryIdentityBook8136.seal8136(id)) {
                byPosition[positionId]?.let { byPosition[positionId] = it.copy(entryIdentity8136 = id) }
            }
        } catch (_: Throwable) {}
    }

    /**
     * The close found no live envelope link (a restart, or the link was never made in this process): rebuild the
     * envelope from the sealed identity and re-bind the owner policy with the SAME decision features the open bound
     * (idempotent when that bind survived). Null when no identity was sealed for this position.
     */
    private fun restoreFromIdentity8136(env: CanonicalFinalizedTradeBus6464.Envelope): AateDecisionEnvelope6512? {
        val id = AateEntryIdentityBook8136.identity8136(env.positionId) ?: return null
        if (!id.mode.equals(env.mode, true) || id.mint != env.mint) return null
        try {
            UnifiedPolicyHead.bindDecisionFallback6713(
                positionId = env.positionId, mint = id.mint, ownerLane = id.ownerLane,
                scoreFinal = id.scoreFinal, pWin = id.pWin, expectedPnlPct = id.expectedPnlPct, rugP = id.rugP,
                contributorEffect01 = AateEntryIdentityBook8136.contributorEffect8136(id.contributors),
            )
        } catch (_: Throwable) {}
        val restored = AateDecisionEnvelope6512(
            envelopeId = "restored8136:${id.mode}:${id.mint}:${id.candidateVersion}", revision = 0L,
            context = AateStrategyContext6512(
                candidateId = "", runtimeGeneration = BotRuntimeController.currentGeneration(), mode = id.mode,
                mint = id.mint, symbol = "", candidateVersion = id.candidateVersion, primaryStrategy = id.ownerLane,
                source = "ENTRY_IDENTITY_8136", regime = "",
            ),
            action = "BUY", pWin = id.pWin, expectedPnlPct = id.expectedPnlPct, moonshotP = null, rugP = id.rugP,
            scoreBase = id.scoreFinal, scoreFinal = id.scoreFinal, sizeBase = 0.0, sizeFinal = 0.0, tactic = id.tactic,
            hardSafety = emptyList(), contributors = id.contributors, learningState = "RESTORED_8136",
            sealed = true, positionId = env.positionId, createdAtMs = id.decisionTimestampMs, entryIdentity8136 = id,
        )
        byPosition.putIfAbsent(env.positionId, restored)
        try { PipelineHealthCollector.labelInc("AATE_ENTRY_IDENTITY_RESTORED_AT_CLOSE_8136") } catch (_: Throwable) {}
        return restored
    }

    /** SHADOW decisions are observed, never trained: one label, the causal gate released, no learner mutated. */
    private fun observeShadowOnly8136(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        if (!rewardedPositions.add(env.positionId)) return true
        try { CausalFeedbackAuthority6715.markLearned(env.positionId) } catch (_: Throwable) {}
        try { AateEntryIdentityBook8136.terminal8136(env.positionId) } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("AATE_SHADOW_TERMINAL_OBSERVED_ONLY_8136") } catch (_: Throwable) {}
        return true
    }

    fun onFinalized(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        if (rewardedPositions.contains(env.positionId)) return true
        try { EpisodeTrace8395.onDisposition(env.positionId, env.mode, env.lane, env.atMs, env.realizedPnlSol, env.realizedReturnPct, env.proofState,
            env.terminal, AccountingIntegrity8169.chainProvenProofState8169(env.proofState)) } catch (_: Throwable) {}
        if (AateEntryIdentityBook8136.isShadowMode8136(env.mode)) return observeShadowOnly8136(env)
        // Entry-time snapshot facts (sealed at entry, carried by the close) fill identity fields the open left blank.
        try { AateEntryIdentityBook8136.fillBlanks8136(env.positionId, env.entrySetup, env.entryStrategyVariantId, env.entryEntryStyle, env.entryExitStyle) } catch (_: Throwable) {}
        val hadLink8136 = byPosition.containsKey(env.positionId)
        val e = (byPosition[env.positionId] ?: restoreFromIdentity8136(env))?.takeIf {
            it.context.mode.equals(env.mode, true) && it.context.mint == env.mint
        }
        // Rebound the confirmed SELL predecessor from terminal economic truth, not the
        // optimistic sell-attempt counter. Historical replay without proof is not promoted.
        if (env.terminal && (env.mode.equals("PAPER", true) ||
            AccountingIntegrity8169.chainProvenProofState8169(env.proofState))) try {
            ToolkitSignalSheet.recordDeskStage(env.lane, "SELL_CONFIRMED", env.positionId)
        } catch (_: Throwable) {}
        try { ToolkitSignalSheet.recordDeskStage(env.lane, "FINALIZED", env.positionId) } catch (_: Throwable) {}
        // V5.0.8136 — classify the close: exact envelope, restored sealed identity, owner-ledger only, unverifiable.
        val attribution8136 = AateEntryIdentityBook8136.attribution8136(
            hasEnvelope = e != null && hadLink8136, hasSealedIdentity = e != null && !hadLink8136,
            // V5.0.8332 — the owner lane sealed in the entry snapshot (same mint) delivers the close when the BUY-pending
            // ledger stamp is gone too (5.0.8326: specialist learning 3 missing); an entry-time stamp, never a later inference.
            ledgerOwner = if (e != null) null else (try { LaneAttributionLedger6427.getEntryLane(env.positionId) } catch (_: Throwable) { null })
                .takeUnless { it.isNullOrBlank() } ?: SpecialistDelivery8332.sealedEntryLane8332(env.positionId, env.mint),
        )
        AateEntryIdentityBook8136.noteAttribution8136(attribution8136)
        if (env.terminal && env.learningEligible && env.realizedReturnPct.isFinite() && env.realizedPnlSol.isFinite()) {
            val id = AateEntryIdentityBook8136.identity8136(env.positionId)
            val mode = env.mode.uppercase()
            val setup = com.lifecyclebot.engine.cortex.CortexOutcomeRoute8144.setupOf8144(id?.exactSetup)
            val entry = EntryStrategySnapshot6450.snapshot(env.positionId)?.takeIf {
                it.positionId == env.positionId && it.mint == env.mint && it.mode8090.equals(mode,true) &&
                    it.entryLane.equals(env.lane,true) && com.lifecyclebot.engine.cortex.CortexOutcomeRoute8144.setupOf8144(it.entrySetup) == setup
            }
            if (id != null && id.mint == env.mint && id.mode.equals(mode,true) && !id.shadow &&
                id.ownerLane.equals(env.lane,true) && setup.isNotBlank() && setup != "UNKNOWN" &&
                (mode == "PAPER" || (mode == "LIVE" && AccountingIntegrity8169.chainProvenProofState8169(env.proofState)))) {
                CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(id.mint,mode,id.ownerLane,setup),
                    id.decisionTimestampMs,"FINALIZED",env.positionId,env.atMs,org.json.JSONObject()
                        .put("sealedSetup",id.exactSetup)
                        .put("entryPrice",entry?.entryPriceUsd?.takeIf { it.isFinite() && it > 0.0 })
                        .put("entryLiq",entry?.entryLiquidityUsd?.takeIf { it.isFinite() && it > 0.0 })
                        .put("entryMcap",entry?.entryMarketCapUsd?.takeIf { it.isFinite() && it > 0.0 })
                        .put("entryAt",entry?.entryTimestampMs)
                        .put("clearedDoors",CoinGrades9286.clearedDoors(entry?.authorizationReason.orEmpty()))
                        .put("returnPct",env.realizedReturnPct).put("pnlSol",env.realizedPnlSol)
                        .put("exitReason",env.exitReason).put("proofState",env.proofState)
                        .put("economicEventId",env.economicEventId).put("candidateVersion",id.candidateVersion).toString(),env.realizedReturnPct))
            }
        }
        if (e == null && env.lane.uppercase() in setOf("QUALITY","BLUECHIP","BLUE_CHIP","SHITCOIN","CYCLIC","EXPRESS","CORE","MOONSHOT","PROJECT_SNIPER","DIP_HUNTER","MANIPULATED","TREASURY","CASHGEN")) {
            // V5.0.8136 — "missing" means nothing attributes the close; an owner-ledger stamp still trains the owner
            // lane below and is reported apart. Neither is a negative strategy sample (strategy books need EXACT /
            // SEALED_IDENTITY attribution); the economics stay on the bus for risk and the dashboard.
            if (attribution8136 == AateEntryIdentityBook8136.Attribution8136.UNVERIFIABLE) {
                try { ToolkitSignalSheet.recordCausalIssue6600("specialistLearningMissing", env.lane, "positionId=${env.positionId.take(18)}") } catch (_: Throwable) {}
            } else {
                try { ToolkitSignalSheet.recordCausalIssue6600("specialistLearningOwnerOnly8136", env.lane, "positionId=${env.positionId.take(18)}") } catch (_: Throwable) {}
            }
            // V5.0.6747 §CAUSAL_OWNER_ATTRIBUTION_REPAIR — operator
            // directive: "if a loser cannot reliably be attributed
            // back to the exact lane + tactic + score band + regime
            // + entry policy then the learner can identify 'something
            // lost' without reliably learning what decision caused it".
            // Repair: even when the AATE envelope is missing, consult
            // LaneAttributionLedger6427 for the definitive owner-lane
            // stamp (recorded at BUY-pending registration) and drive a
            // fallback policy bind so the specialist head still
            // trains against the real owner. Never fabricates score/
            // pWin/rug; those stay null so the fallback bind path
            // uses safe defaults.
            try {
                // V5.0.8332 — the entry snapshot's sealed owner lane stands in for a missing ledger stamp (same mint only).
                val ledgerLane6747 = LaneAttributionLedger6427.getEntryLane(env.positionId).takeUnless { it.isNullOrBlank() }
                    ?: SpecialistDelivery8332.sealedEntryLane8332(env.positionId, env.mint)
                if (!ledgerLane6747.isNullOrBlank()) {
                    // V5.0.6752 §CAUSAL_OWNER_LEDGER_TRUTH — operator
                    // 6750 diagnostic: UNRESOLVED_OWNER_6741=85 and
                    // Strategy Expectancy / Math Edge disagree on the
                    // same cohort (+689% mean vs -28.8% avg). Even
                    // when env.lane disagrees with the ledger stamp,
                    // LaneAttributionLedger6427 is the authoritative
                    // owner recorded at BUY-pending registration — a
                    // bind against the ledger owner is more correct
                    // than a bind against the potentially-inferred
                    // env.lane. Prefer the ledger owner UNCONDITIONALLY
                    // when it exists; env.lane match is no longer a
                    // gate, only a diagnostic.
                    val laneAgree6752 = ledgerLane6747.equals(env.lane, true)
                    val bound6747 = try {
                        UnifiedPolicyHead.bindDecisionFallback6713(
                            positionId = env.positionId, mint = env.mint,
                            ownerLane = ledgerLane6747,
                            scoreFinal = 0.0, pWin = null,
                            expectedPnlPct = null, rugP = null,
                            contributorEffect01 = 0.5,
                        )
                    } catch (_: Throwable) { false }
                    if (bound6747) {
                        PipelineHealthCollector.labelInc("CAUSAL_OWNER_ATTRIBUTION_LEDGER_FALLBACK_6747")
                        PipelineHealthCollector.labelInc("CAUSAL_OWNER_ATTRIBUTION_LEDGER_FALLBACK_6747|${ledgerLane6747.uppercase()}")
                        if (!laneAgree6752) {
                            PipelineHealthCollector.labelInc("CAUSAL_OWNER_LEDGER_TRUTH_OVERRIDE_ENV_LANE_6752")
                        }
                        ForensicLogger.lifecycle(
                            if (laneAgree6752) "CAUSAL_OWNER_ATTRIBUTION_LEDGER_FALLBACK_6747"
                                else "CAUSAL_OWNER_LEDGER_TRUTH_OVERRIDE_ENV_LANE_6752",
                            "positionId=${env.positionId.take(18)} envLane=${env.lane} ledgerLane=$ledgerLane6747 " +
                                "laneAgree=$laneAgree6752 action=bind_specialist_to_ledger_owner",
                        )
                    }
                }
            } catch (_: Throwable) {}
        }
        val contributors = e?.contributors.orEmpty(); val updated = mutableListOf<String>()
        val uphBefore = UnifiedPolicyHead.trainedCount()
        // V5.0.6713 — exact owner-bound policy mutation is required before this
        // consumer ACKs the canonical event. Failed/missing binds retry instead
        // of permanently recording a false successful reward delivery.
        //
        // V5.0.6717 §CAUSAL_LOOP_UNSEVERANCE — the V5.0.6713 hard-return-false
        // was cascading with UnifiedPolicyHead.recordOutcome6681's binding-
        // miss=false to keep every meme-owner position stuck in Causal
        // FeedbackAuthority6715.pendingLearning FOREVER (markLearned was gated
        // on policyAck6713). That blocked every future admit for the lane/band
        // with TERMINAL_FEEDBACK_NOT_LEARNED_6715 — trade-one freeze, 8% WR.
        //
        // Repaired semantics: attempt the causal training, but the ACK to the
        // canonical bus is independent of whether we had a per-position training
        // sample for THIS trade. Downstream learners (LanePolicy /
        // RetrainingDecay / ExplorationBudget / AutonomousMetaPolicy /
        // StrategyHypothesisEngine) all learn from mint/lane paths that don't
        // require the UnifiedPolicyHead per-position observation, so they MUST
        // still run. rewardedPositions still enforces one-time delivery.
        val policyAck6713 = try {
            UnifiedPolicyHead.recordOutcome6681(env.positionId, env.mint, env.lane, env.realizedReturnPct)
        } catch (_: Throwable) { false }
        val memeOwner6713 = env.lane.uppercase() in setOf(
            "QUALITY","BLUECHIP","BLUE_CHIP","SHITCOIN","CYCLIC","EXPRESS","CORE",
            "MOONSHOT","PROJECT_SNIPER","DIP_HUNTER","MANIPULATED","TREASURY","CASHGEN",
        )
        if (memeOwner6713 && !policyAck6713) {
            try {
                PipelineHealthCollector.labelInc("AATE_POLICY_REWARD_SOFT_MISS_6717")
                ForensicLogger.lifecycle(
                    "AATE_POLICY_REWARD_SOFT_MISS_6717",
                    "positionId=${env.positionId.take(18)} lane=${env.lane} mint=${env.mint.take(10)} action=ack_and_continue_downstream_learners_still_run",
                )
            } catch (_: Throwable) {}
            // NOTE: previously returned false here (V5.0.6713). Now we continue
            // so markLearned + downstream learners fire. See §CAUSAL_LOOP_UNSEVERANCE.
        }
        if (!rewardedPositions.add(env.positionId)) return true
        // V5.0.8136 — the one whole-position close retires its sealed entry identity (delivered once).
        try { AateEntryIdentityBook8136.terminal8136(env.positionId) } catch (_: Throwable) {}
        // V5.0.6717 §CAUSAL_LOOP_UNSEVERANCE — always ACK the causal feedback
        // authority regardless of whether per-position policy training bound.
        // The canonical terminal happened; the admission gate MUST NOT stay
        // stuck in pendingLearning. Downstream learners still get their outcome.
        try { CausalFeedbackAuthority6715.markLearned(env.positionId) } catch (_: Throwable) {}
        if (policyAck6713 && UnifiedPolicyHead.trainedCount() > uphBefore) updated += "UnifiedPolicyHead"
        val metaBefore = AutonomousMetaPolicy.totalUpdateCount6512()
        try {
            com.lifecyclebot.engine.ForecastEntryCredit9553.fromTerminal(env)?.let {
                AutonomousMetaPolicy.recordExactOutcome9553(it, env.realizedReturnPct, env.tradeId)
            }
        } catch (_: Throwable) {}
        if (AutonomousMetaPolicy.totalUpdateCount6512() > metaBefore) updated += "AutonomousMetaPolicy"
        // V5.0.7445 — StrategyHypothesis terminal credit is position-bound
        // exclusively via FinalizedBusConsumerBridge6465. Mint-only credit can
        // be overwritten by later fanout on the same mint and double/mis-credit
        // the exact experiment.
        try { PipelineHealthCollector.labelInc("HYPOTHESIS_LEGACY_MINT_TERMINAL_SKIPPED_7445") } catch (_: Throwable) {}

        // V5.0.6707 — SOURCE REPAIR, NOT A NEW POLICY LAYER.
        // Executor owns the canonical terminal close now, so the old assumption
        // below that V3JournalRecorder always trained the primary lane is false.
        // Reconnect that exact pre-existing learner trio at canonical finality.
        // rewardedPositions above is the one-position idempotency boundary.
        val ownerLane6707 = env.lane.uppercase()
        val memeOwner6707 = ownerLane6707 in setOf(
            "QUALITY","BLUECHIP","BLUE_CHIP","SHITCOIN","CYCLIC","EXPRESS","CORE",
            "MOONSHOT","PROJECT_SNIPER","DIP_HUNTER","MANIPULATED","TREASURY","CASHGEN",
        )

        // V5.0.6610 §LEARNING_FANOUT_TO_OWNER — canonical finality liveness.
        // This is an observation/stage signal, not permission to mutate a learner.
        // Keep it outside PaperLearningEligibility so every finalized configured
        // MemeTrader owner is visible in learningN; the actual LanePolicy/
        // RetrainingDecay/ExplorationBudget mutation remains gated below.
        val ownerLane6610 = ownerLane6707
        if (memeOwner6707) {
            try {
                ToolkitSignalSheet.recordDeskStage(ownerLane6610, "LEARNING", env.positionId)
                PipelineHealthCollector.labelInc("SPECIALIST_LEARNING_OWNER_FANOUT_6610_$ownerLane6610")
            } catch (_: Throwable) {}
        }

        val invalidOwnerStrategy6707 = listOf(
            "STALE", "RESTORED", "REPLAY", "DECIMAL", "ORPHAN", "PHANTOM",
            "UNRESOLVED_BASIS", "ADMINISTRATIVE", "SYNTHETIC_CLOSE",
        ).any { env.exitReason.uppercase().contains(it) }
        val ownerEligible6707 = memeOwner6707 && !invalidOwnerStrategy6707 && try {
            PaperLearningEligibility6519.decision(null, env.mint).eligible
        } catch (_: Throwable) { false }
        if (ownerEligible6707) {
            val ownerBand6707 = env.scoreBand.ifBlank {
                try { LosingPatternMemory.scoreBand(env.entryScore.toInt()) } catch (_: Throwable) { "UNKNOWN" }
            }
            val ownerOutcome6707 = CanonicalOutcomeClassifier6576.classifyReadonly(env.realizedReturnPct)
            val ownerWin6707 = ownerOutcome6707 == CanonicalOutcomeClassifier6576.Class.WIN
            val ownerLoss6707 = ownerOutcome6707 == CanonicalOutcomeClassifier6576.Class.LOSS
            try {
                com.lifecyclebot.engine.learning.LanePolicy.recordOutcome(ownerLane6707, ownerBand6707, ownerWin6707, ownerLoss6707)
                com.lifecyclebot.engine.learning.RetrainingDecay.noteOutcome(ownerLane6707, ownerBand6707, ownerWin6707, ownerLoss6707, env.realizedReturnPct)
                com.lifecyclebot.engine.learning.ExplorationBudget.onLaneOutcome(ownerLane6707, env.realizedReturnPct)
                PipelineHealthCollector.labelInc("SPECIALIST_LEARNING_OWNER_CANONICAL_6707_$ownerLane6707")
                if (ownerWin6707 || ownerLoss6707) updated += "LanePolicy"
            } catch (_: Throwable) {}
        } else if (memeOwner6707) {
            try { PipelineHealthCollector.labelInc("SPECIALIST_LEARNING_OWNER_QUARANTINED_6707_$ownerLane6707") } catch (_: Throwable) {}
        }

        contributors.filter { it.role == "MEME_SPECIALIST_DESK" && it.brain.startsWith("MemeDesk:") }.forEach { c ->
            val lane = c.brain.substringAfter("MemeDesk:").substringBefore(':').uppercase()
            val scoreBand = try { LosingPatternMemory.scoreBand(e?.scoreFinal?.toInt() ?: 0) } catch (_: Throwable) { "UNKNOWN" }
            val outcome = CanonicalOutcomeClassifier6576.classifyReadonly(env.realizedReturnPct)
            try {
                // V5.0.6707 — the actual execution owner was trained above from
                // canonical finality. Secondary desks still receive causal credit
                // without double-training the owner.
                if (!lane.equals(env.lane, true)) {
                    com.lifecyclebot.engine.learning.LanePolicy.recordOutcome(
                        lane, scoreBand,
                        outcome == CanonicalOutcomeClassifier6576.Class.WIN,
                        outcome == CanonicalOutcomeClassifier6576.Class.LOSS,
                    )
                }
                ToolkitSignalSheet.recordDeskStage(lane, "LEARNING", env.positionId)
            } catch (_: Throwable) {}
        }
        val graphId = try {
            val proven = env.mode.equals("PAPER", true) || AccountingIntegrity8169.chainProvenProofState8169(env.proofState)
            val entry = EntryStrategySnapshot6450.snapshot(env.positionId)?.takeIf {
                it.mint == env.mint && it.mode8090.equals(env.mode, true)
            }
            val source = env.entrySource.ifBlank { entry?.entrySource.orEmpty().ifBlank { e?.context?.source.orEmpty() } }
            val setup = listOf(env.entrySetup, env.entryStyle, env.entryTactic.ifBlank { e?.tactic.orEmpty() },
                env.entryTradeType, env.entryStrategyVariantId).filter { it.isNotBlank() && !it.equals("UNKNOWN", true) && !it.equals("NONE", true) }.joinToString(" ")
            if (env.terminal && env.learningEligible && proven && setup.isNotBlank() && !env.exitReason.contains("MANUAL", true)) {
                val signature = buildString {
                    append(setup)
                    if (source.isNotBlank()) append(" source=$source")
                    entry?.entryMarketCapUsd?.takeIf { it.isFinite() && it > 0 }?.let { append(" mcap=${it.toLong()}") }
                    entry?.entryLiquidityUsd?.takeIf { it.isFinite() && it > 0 }?.let { append(" liq=${it.toInt()}") }
                }
                SemanticPatternGraph.recordOutcome(
                    positionId = env.positionId, mode = env.mode, lane = env.lane, source = source, setup = signature,
                    deployer = entry?.entryDeployer.orEmpty(), exitReason = env.exitReason, failureMode = if (env.realizedReturnPct < 0.0) env.exitReason else "",
                    pnlPct = env.realizedReturnPct, peakGainPct = env.mfePct.takeIf { it.isFinite() } ?: 0.0,
                )
            } else ""
        } catch (_: Throwable) { "" }
        if (graphId.isNotBlank()) updated += "SemanticPatternGraph"
        rewards.incrementAndGet()
        // V5.0.6617 §POSITION_LIFECYCLE_FORMALIZATION — learner consumed finality.
        try { PositionLifecycleFormalization6617.markLearned(env.positionId) } catch (_: Throwable) {}
        val credit = contributors.joinToString(",") { c ->
            val v = if (env.realizedPnlSol >= 0.0) c.weight * c.effect else -c.weight * c.effect
            "${c.brain}:${"%.4f".format(v)}"
        }
        try {
            ForensicLogger.lifecycle("AATE_REWARD", "tradeId=${env.tradeId} pnl=${env.realizedPnlSol} MFE=${env.mfePct} MAE=${env.maePct} hold=${env.holdingTimeMs} contributors=${contributors.joinToString(",") { it.brain }} creditAssigned=[$credit] learnersUpdated=[${updated.joinToString(",")}] hypothesesUpdated=${updated.contains("StrategyHypothesisEngine")} metaPolicyUpdated=${updated.contains("AutonomousMetaPolicy")} tacticUpdated=true patternGraphUpdated=${graphId.isNotBlank()}")
            PipelineHealthCollector.labelInc("AATE_REWARD_6512")
        } catch (_: Throwable) {}
        return true
    }

    private fun emitPolicy(e: AateDecisionEnvelope6512) {
        val cs = e.contributors.joinToString(",") { "${it.brain}:${"%.3f".format(it.weight)}:${"%.3f".format(it.effect)}" }
        // V5.0.6863 §THE_POLICY_FAMILY_OF_THE_CONSENSUS_WAS_NEVER_FED — this is the
        // exact line the operator diagnostic quoted: "AATE_POLICY action=BUY
        // pWin=0.52 EV=-5.0", alongside "Unified Policy bias -0.83, still
        // executing". AdaptiveVetoConsensusAuthority6728 has a signal named
        // UNIFIED_POLICY_BIAS_NEGATIVE for precisely this, and nothing in the tree
        // ever raised it — so the authority's POLICY family had no publisher at all
        // and its 3-of-4-family quorum could not be reached.
        //
        // A BUY whose own expected PnL is negative is the policy head contradicting
        // itself, which is evidence worth pooling. It is only evidence: the signal
        // decays in 5 minutes, is scoped to this mode/lane/mint, counts once for its
        // whole family, and blocks nothing on its own.
        try {
            if (e.action.equals("BUY", true) && e.expectedPnlPct?.let { it.isFinite() && it < 0.0 } == true) {
                AdaptiveVetoConsensusAuthority6728.raise(
                    AdaptiveVetoConsensusAuthority6728.Signal.UNIFIED_POLICY_BIAS_NEGATIVE,
                    mode = e.context.mode.trim().uppercase(),
                    lane = e.context.primaryStrategy,
                    mint = e.context.mint,
                    evidenceId = "EV:${"%.2f".format(e.expectedPnlPct)}:rev${e.revision}",
                )
            }
        } catch (_: Throwable) {}
        try {
            ForensicLogger.lifecycle("AATE_POLICY", "candidateId=${e.context.candidateId} revision=${e.revision} action=${e.action} pWin=${e.pWin} EV=${e.expectedPnlPct} moonshotP=${e.moonshotP} rugP=${e.rugP} primaryStrategy=${e.context.primaryStrategy} contributors=[$cs] scoreBase=${e.scoreBase} scoreFinal=${e.scoreFinal} sizeBase=${e.sizeBase} sizeFinal=${e.sizeFinal} tactic=${e.tactic} hardSafety=[${e.hardSafety.joinToString(",")}] learningState=${e.learningState} executionTicket=${e.executionTicket}")
            PipelineHealthCollector.labelInc("AATE_POLICY_6512")
        } catch (_: Throwable) {}
    }

    fun statusLine(): String = "policies=${policies.get()} sealed=${byAttempt.size} attributed=${byPosition.size} rewards=${rewards.get()}" +
        " ${AateEntryIdentityBook8136.statusLine8136()}"
    internal fun resetForTest() { byAuthority.clear(); byAttempt.clear(); byPosition.clear(); rewardedPositions.clear(); policies.set(0L); rewards.set(0L); AateEntryIdentityBook8136.resetForTest8136() }
}
