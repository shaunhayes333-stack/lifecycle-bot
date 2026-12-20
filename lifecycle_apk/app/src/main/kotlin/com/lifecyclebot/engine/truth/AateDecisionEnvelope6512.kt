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
        if (env.terminal && env.learningEligible && env.re