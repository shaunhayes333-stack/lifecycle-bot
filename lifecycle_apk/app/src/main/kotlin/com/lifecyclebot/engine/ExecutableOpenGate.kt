package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.1083 — executable-open finality firewall.
 *
 * FDG/V3/safety fatal decisions are FINAL for real paper/live execution.
 * Learning/probe paths may shadow-simulate, but must not create paper-wallet
 * positions, live swaps, open-position records, or normal BUY journal rows.
 */
object ExecutableOpenGate {
    enum class CanonicalFinalDecision6613 { BUY, PROBE_ONLY, UNKNOWN }

    // V5.0.6747 §REGIME_FLOOR_AUTHORITATIVE — the operator's global
    // execution authority reports minScore=15 at final admission. That
    // is the base against which RegimeDetector.scoreFloorDelta() is
    // added at the sealed admission check. Kept co-located with the
    // gate itself so the two authorities cannot drift.
    private const val REGIME_BASE_MIN_SCORE_6747 = 15

    // V5.0.6747 §EXPLORATION_DAMPER_ON_WR_COLLAPSE — operator directive:
    //   > "For a bot already sitting at 18.7% WR, probing WAIT/zero-
    //   >  signal candidates needs to be extremely cheap and sparse."
    // Sampled probe gate. Returns true to ADMIT the probe, false to
    // SKIP. In a healthy regime probes are unrestricted; when regime
    // reports CHOP (wr < 25%) or DUMP, only 1-in-N probes fire so the
    // learner stops feeding on WAIT/zero-signal candidates while the
    // policy is collapsed. Never used as a hard block on real BUY
    // paths — only shapes exploration-only probe frequency.
    private val probeStormCounter6747 = java.util.concurrent.atomic.AtomicLong(0L)
    fun probeShouldEmit6747(kind: String): Boolean {
        val regime = try { RegimeDetector.currentRegime() } catch (_: Throwable) { return true }
        // V5.0.6753 §DAMPER_LOOSENED — operator diagnostic Feb 2026:
        //   > "EXPLORATION_DAMPED_ZERO_SIGNAL_6747=1698 +
        //   >  EXPLORATION_DAMPED_DUST_PROBE_6747=517 ... my V5.0.6747
        //   >  damper is killing 2,215 potential admissions."
        // 1-in-8 was too aggressive. 1-in-3 in CHOP/DUMP still
        // meaningfully suppresses storms but doesn't strangle the
        // learner's evidence supply — bleeder probation now fires
        // from trade 5, so exploration keeps a healthy sample.
        val sampleN = when (regime) {
            RegimeDetector.Regime.CHOP -> 3L
            RegimeDetector.Regime.DUMP -> 3L
            RegimeDetector.Regime.DEAD -> 2L
            else -> 1L
        }
        if (sampleN == 1L) return true
        val n = probeStormCounter6747.incrementAndGet()
        val emit = (n % sampleN) == 0L
        if (!emit) {
            try {
                PipelineHealthCollector.labelInc("EXPLORATION_DAMPER_SKIPPED_6747")
                PipelineHealthCollector.labelInc("EXPLORATION_DAMPER_SKIPPED_6747|${regime.name}|${kind.uppercase()}")
            } catch (_: Throwable) {}
        }
        return emit
    }

    data class EntryState(
        val mint: String,
        val symbol: String,
        val v3Decision: String = "UNKNOWN",
        val v3FatalReason: String? = null,
        val fdgCan: Boolean? = null,
        val fdgReason: String? = null,
        val safetyTier: String = "UNKNOWN",
        val rugScore: Int = -1,
        val liquidityUsd: Double = 0.0,
        val signal: String = "UNKNOWN",
        val decisionBand: String = "UNKNOWN",
        val selectedLane: String = "UNKNOWN",
        val preFdgVerdict: String = "WATCH",
        val hardNoReasons: List<String> = emptyList(),
        val tokenMapRouteStatus: String = "LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP",
        val tokenMapHydrationComplete: Boolean = false,
        val tokenMapExpectedOut: Double = 0.0,
        val tokenMapProviderAttempts: Int = 0,
        val requiresSolanaTokenMap: Boolean = true,
        val entryScore: Int = -1,  // V5.9.1373 — for SHADOW_TRAIN_ONLY bucket lookup
        val candidateVersion: Long = 0L,
        val updatedAtMs: Long = System.currentTimeMillis(),
        // V5.0.7276 — when this candidate version was first FDG-allowed; 0 when
        // it is not allowed. Read by LaneExecutionCoordinator.candidateVersionFor
        // so the wall-clock bucket cannot supersede an allow nobody re-evaluated.
        val fdgAllowedAtMs7276: Long = 0L,
    )

    /**
     * V5.0.7276 — the candidate version of this mint's FDG-allowed provisional
     * state, when that allow is younger than [maxAgeMs]. Null otherwise.
     */
    fun allowedCandidateVersionWithin7276(mint: String, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): Long? {
        val s = states[mint] ?: return null
        if (s.fdgCan != true || s.candidateVersion <= 0L || s.fdgAllowedAtMs7276 <= 0L) return null
        val age = nowMs - s.fdgAllowedAtMs7276
        return if (age in 0L..maxAgeMs) s.candidateVersion else null
    }

    /** V5.0.6519 — immutable execution authority created at FDG allow. */
    data class ExecutionIntent(
        val attemptId: String,
        val candidateId: String,
        val candidateVersion: Long,
        val mint: String,
        val mode: String,
        val canonicalLane: String,
        val fdgVerdict: String,
        val fdgAllowed: Boolean,
        val authorityVersion: Long,
        val resolvedSize: Double,
        val createdAt: Long,
        val symbol: String,
        /** Canonical FDG/V3 score sealed with this exact candidate generation. */
        val effectiveEntryScore7256: Int = -1,
        val primaryLane: String = canonicalLane,
        val authoritativeSignal: String = "BUY",
        val safetyVerdict: String = "UNKNOWN",
        val electionId6494: String = "",
        val authorityVersion6494: Long = authorityVersion,
        val fdgReason: String? = null,
        val diagnosticSignal: String = "UNKNOWN",
        val safetyTier: String = safetyVerdict,
        val liquidityUsd: Double = 0.0,
        val rugScore: Int = -1,
        val hardNoReasons: List<String> = emptyList(),
        val requiresSolanaTokenMap: Boolean = true,
        // V5.0.6554 — lifecycle action and trade direction are orthogonal.
        val action: String = "OPEN",
        val direction: String = "LONG",
        val assetClassTag: String = com.lifecyclebot.engine.truth.AssetClass.fromLane(canonicalLane).tag,
        // V5.0.6613 — immutable decision authority. UNKNOWN is never executable.
        val finalDecision6613: CanonicalFinalDecision6613 = CanonicalFinalDecision6613.UNKNOWN,
        val decisionAuthorityId6613: String = "",
        val fdgDecisionId6613: String = "",
        val fdgEvidence6613: String = "",
        val executableMarkSource6613: String = "",
        val executableMarkTimestampMs6613: Long = 0L,
        val executableMarkPriceUsd6613: Double = 0.0,
        val expiresAtMs6613: Long = 0L,
        val markId6614: String = "",
        val markVersion6614: Long = 0L,
        val markTimestampMs6614: Long = 0L,
        // V5.0.7525 — immutable PAPER rehearsal class. Benchmark trades may
        // enter canonical PAPER economics; exploration/probes belong to the
        // non-canonical shadow book. Blank preserves legacy callers.
        val approvalClass7525: String = "",
        val runnerEntry: Boolean = false,
        /** V5.0.8372 — immutable learning lane; never substitutes for canonicalLane or grants execution. */
        val cortexLearningLane8372: String = "",
        /** Original decision lookup key, distinct from the eventual confirmed venue position identity. */
        val cortexLearningIdentity8372: String = "",
        /** V5.0.8418 — the SPOT multiple sealed with this ticket (leveraged tokenized trades); 1 = none. */
        val spotScaleLeverage8418: Double = 1.0,
        val admissionProof: com.lifecyclebot.engine.truth.AdmissionEdge8180.Proof8198? = null,
        val decisionChart9099: String = "",
        /** V5.0.9127 — a ticket sealed without a mark: the coin's own price the decision saw at the seal (0 = none, or a mark exists). */
        val sealPriceUsd9127: Double = 0.0,
        val sealPriceAtMs9127: Long = 0L,
        /** Price provenance sealed with the observation; empty means this ticket did not record it. */
        val executableMarkVenue9311: String = "",
        val sealPriceSource9311: String = "",
        val copyEntry9311: CopyEntryEvidence9311? = null,
        val crossTalkEntry: EntrySignalCredit.Stamp? = null,
        val forecastCredit9553: ForecastEntryCredit9553.Stamp? = null,
        val entryStopSeedPct: Double? = null,
    ) {
        /** V5.0.8418 — the SOL notional the executor may submit and record for this ticket. */
        val sealedSpotNotionalSol8418: Double get() = resolvedSize * spotScaleLeverage8418
        val lane: String get() = canonicalLane
        val signal: String get() = authoritativeSignal
        val resolvedSizeSol: Double get() = resolvedSize
        val createdAtMs: Long get() = createdAt
    }


    data class OpenVerdict(
        val allowed: Boolean,
        val reason: String,
        val shadowOnly: Boolean = false,
        val logName: String = "EXEC_OPEN_ALLOWED",
        val attemptId: String = "",
        val scorePenalty: Int = 0,
        val sizeMultiplier: Double = 1.0,
        val restoreReason: String = "",
        val liquidityOverrideUsd: Double = 0.0,
    )

    private val attemptSeq = AtomicLong(0L)
    fun nextAttemptId(
        mint: String,
        lane: String,
        candidateVersion: Long = LaneExecutionCoordinator.candidateVersionFor(mint),
    ): String = canonicalExecutionKey(
        mint,
        lane = lane,
        candidateVersion = candidateVersion,
        ticketId = attemptSeq.incrementAndGet(),
    )
    fun canonicalExecutionKey(
        mint: String,
        mode: String = if (FinalExecutionPermit.isPaperMode) "PAPER" else "LIVE",
        side: String = "BUY",
        lane: String = "PRIMARY",
        runtimeGeneration: Long = BotRuntimeController.currentGeneration(),
        candidateVersion: Long = LaneExecutionCoordinator.candidateVersionFor(mint),
        ticketId: Long = attemptSeq.incrementAndGet(),
    ): String = "$runtimeGeneration:${mode.uppercase()}:${sanitizeMintForKey(mint)}:${side.uppercase()}:${canonicalLane(lane)}:$candidateVersion:$ticketId"

    /**
     * V5.9.1537 — SECURITY: a Solana mint is base58, 32..44 chars, [1-9A-HJ-NP-Za-km-z].
     * Forensic snapshot 5.0.3554 showed an attemptId whose mint slot contained a
     * leaked Groq API key string (a log message had been mis-assigned into a mint
     * variable upstream, then the platform secret-scanner caught it). attemptIds are
     * emitted into forensic logs/telemetry, so ANY non-mint payload here is a secret-
     * exfiltration vector. We hard-clamp the mint slot to a valid base58 shape; if it
     * doesn't match, we substitute a safe redacted token (never the raw value), so a
     * contaminated mint can never carry a secret into a log line again.
     */
    private fun sanitizeMintForKey(mint: String): String {
        val m = mint.trim()
        val base58 = com.lifecyclebot.engine.Rx9764.of("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
        if (base58.matches(m)) return m
        if (m.startsWith("unresolved:", true) || m.startsWith("perps:", true) || m.startsWith("multichain:", true)) {
            return "ASSET_${m.hashCode().toUInt().toString(16)}"
        }
        // V5.0.6722 §CROSS_ASSET_IDENTITY_SANITIZE — canonical cross-asset
        // identities use `chain|token` (e.g. bsc|0x..., eth|0x...,
        // robinhood|AAPL). Diagnostic dump 5.0.6720 showed non-Solana opens
        // being redacted to INVALID_MINT_REDACTED, which downstream keyed
        // as identity-drift and starved every cross-asset exit path (mark
        // updates + exit-quote lookups keyed on the redacted string, not
        // the real identity). We now accept the canonical shape and pass
        // through the hashed ASSET_ token — same secret-safety contract
        // as the perps/multichain branch above.
        val crossAsset = com.lifecyclebot.engine.Rx9764.of("^[a-z0-9]{2,16}\\|[A-Za-z0-9_\\-.:/@]{1,100}$")
        if (crossAsset.matches(m)) {
            return "ASSET_${m.hashCode().toUInt().toString(16)}"
        }
        return "INVALID_MINT_REDACTED"
    }

    /** V5.0.6509 — finalized decision tuple; raw scanner signal is diagnostic only. */
    internal fun canonicalExecutableIntent6509(
        fdgCan: Boolean?, preFdgVerdict: String, hardNoReasons: List<String>,
    ): Boolean {
        // V5.0.7548 — PROBE_ONLY is shadow-only; only BUY authorizes capital.
        return fdgCan == true && hardNoReasons.isEmpty() &&
            preFdgVerdict.equals("BUY", true)
    }

    internal fun mutableSignalCanVeto6519(intent: ExecutionIntent?, signal: String): Boolean {
        val immutableExecutable6533 = intent?.fdgAllowed == true && intent.hardNoReasons.isEmpty() &&
            intent.fdgVerdict.equals("BUY", true)
        return !signal.equals("BUY", true) && !signal.equals("EXECUTE", true) && !immutableExecutable6533
    }

    private val states = ConcurrentHashMap<String, EntryState>()
    private val fdgElectionLocks6512 = ConcurrentHashMap<String, Any>()
    private const val TTL_MS = 10 * 60 * 1000L
    private val allowedAttempts = ConcurrentHashMap<String, Pair<String, Long>>()
    private val executionTickets = ConcurrentHashMap<String, ExecutionIntent>()
    private val activeExecutionIntents6519 = ConcurrentHashMap<String, ExecutionIntent>()
    /** V5.0.8169 — the live circuit breaker revokes this mint's sealed LIVE ticket and intent for [lanes]. */
    private fun revokeLiveSealOnBreaker8169(mint: String, lanes: Set<String>) {
        try {
            val m = mint.trim()
            executionTickets.entries.removeIf { it.value.mint == m && it.value.mode == "LIVE" && it.value.canonicalLane in lanes }
            activeExecutionIntents6519.entries.removeIf { it.value.mint == m && it.value.mode == "LIVE" && it.value.canonicalLane in lanes }
        } catch (_: Throwable) {}
    }
    private fun intentKey6519(mode: String, mint: String, candidateVersion: Long): String =
        "${mode.uppercase()}:${mint.trim()}:$candidateVersion"

    fun activeExecutionIntent6519(mode: String, mint: String, candidateVersion: Long = 0L): ExecutionIntent? {
        if (candidateVersion > 0L) return activeExecutionIntents6519[intentKey6519(mode, mint, candidateVersion)]?.takeIf { ticketLive(it) }
        // V5.0.7321 — the any-version fallback handed a DEAD (expired) intent
        // to every later allow on the mint, which was then rejected as a stale
        // ticket, forever (EXPIRED_TICKET_ECONOMIC_REJECT_6614 = 167).
        return activeExecutionIntents6519.values
            .filter { it.mode.equals(mode, true) && it.mint == mint && ticketLive(it) }
            .maxByOrNull { it.candidateVersion }
    }

    /**
     * V5.0.7809 §LANE_FILTER_BEFORE_NEWEST — the any-version fallback above
     * picks the newest live intent for the mint ACROSS lanes; callers that then
     * filter by lane got null whenever another specialist had sealed a newer
     * version, and the causal funnel fell back to the callback's own version —
     * a different record from the SIZE/MARK it belonged with (raw TICKET
     * counted, validated TICKET suppressed). Filter by canonical lane first.
     * Read-only (Field Manual L337: one stamped evidence snapshot per candidate).
     */
    fun activeExecutionIntentForLane7809(mode: String, mint: String, lane: String): ExecutionIntent? {
        val wanted = canonicalLane(lane)
        if (wanted.isBlank() || mint.isBlank()) return null
        return activeExecutionIntents6519.values
            .filter { it.mode.equals(mode, true) && it.mint == mint && ticketLive(it) && canonicalLane(it.canonicalLane) == wanted }
            .maxByOrNull { it.candidateVersion }
    }

    /**
     * V5.0.7811 — last-mile lane authority for shared meme transports.
     *
     * A sealed specialist ticket owns the live lane. Shared transports can still
     * arrive carrying a stale caller lane (for example PROJECT_SNIPER while a
     * MOONSHOT ticket owns the mint). Risk/sizing must never apply the caller
     * lane's slot cap to that sealed trade.
     *
     * Resolution is conservative:
     *  1) prefer the current canonical election when it has a live sealed intent;
     *  2) otherwise return an intent only when all live ticketed intents for the
     *     mint agree on one canonical lane;
     *  3) conflicting specialist lanes return null rather than guessing.
     */
    fun activeCanonicalIntentForMint7811(mode: String, mint: String): ExecutionIntent? {
        if (mint.isBlank()) return null
        val live = activeExecutionIntents6519.values
            .filter { it.mode.equals(mode, true) && it.mint == mint && ticketLive(it) }
        if (live.isEmpty()) return null

        val elected = try {
            canonicalLane(LaneExecutionCoordinator.currentElection6600(mint)?.primaryLane.orEmpty())
        } catch (_: Throwable) { "" }
        if (elected.isNotBlank()) {
            live.filter { canonicalLane(it.canonicalLane) == elected }
                .maxByOrNull { it.candidateVersion }
                ?.let { return it }
        }

        val lanes = live.map { canonicalLane(it.canonicalLane) }.filter { it.isNotBlank() }.toSet()
        if (lanes.size != 1) return null
        val only = lanes.first()
        return live.filter { canonicalLane(it.canonicalLane) == only }
            .maxByOrNull { it.candidateVersion }
    }

    /**
     * V5.0.7525 — bind FDG's PAPER approval class onto the already-sealed
     * execution authority. First non-blank writer wins; later disagreement is
     * surfaced instead of mutating the decision underneath execution.
     */
    fun bindApprovalClass7525(mode: String, mint: String, candidateVersion: Long, approvalClass: String): ExecutionIntent? {
        if (approvalClass.isBlank() || candidateVersion <= 0L || mint.isBlank()) return activeExecutionIntent6519(mode, mint, candidateVersion)
        val key = intentKey6519(mode, mint, candidateVersion)
        var conflict = false
        val bound = activeExecutionIntents6519.computeIfPresent(key) { _, existing ->
            when {
                existing.approvalClass7525.isBlank() -> existing.copy(approvalClass7525 = approvalClass.uppercase())
                existing.approvalClass7525.equals(approvalClass, true) -> existing
                else -> { conflict = true; existing }
            }
        }
        if (bound != null) executionTickets[bound.attemptId] = bound
        try {
            if (conflict) {
                PipelineHealthCollector.labelInc("EXEC_INTENT_APPROVAL_CLASS_CONFLICT_7525")
                ForensicLogger.lifecycle(
                    "EXEC_INTENT_APPROVAL_CLASS_CONFLICT_7525",
                    "mint=${mint.take(10)} mode=${mode.uppercase()} version=$candidateVersion sealed=${bound?.approvalClass7525} offered=${approvalClass.uppercase()} action=keep_first_immutable",
                )
            } else if (bound != null) {
                PipelineHealthCollector.labelInc("EXEC_INTENT_APPROVAL_CLASS_BOUND_7525")
            }
        } catch (_: Throwable) {}
        return bound
    }

    private fun validSealedDecision6613(intent: ExecutionIntent): Boolean {
        val final = intent.finalDecision6613.name
        val verdictExecutable7403 = final == "BUY"
        return verdictExecutable7403 &&
            intent.fdgAllowed && intent.fdgVerdict.uppercase() == final &&
            intent.authoritativeSignal.uppercase() == "BUY" &&
            intent.decisionAuthorityId6613.isNotBlank() && intent.fdgDecisionId6613.isNotBlank() &&
            intent.fdgEvidence6613.isNotBlank() && intent.hardNoReasons.isEmpty()
    }

    private fun resolveSealedIntent6613(
        attemptId: String, mode: String, mint: String, candidateVersion: Long,
        requestedLane: String,
    ): ExecutionIntent? {
        val byAttempt = executionTickets[attemptId]
        val byVersion7096 = activeExecutionIntent6519(mode, mint, candidateVersion)
        val candidate = sequenceOf(byAttempt, byVersion7096)
            .filterNotNull()
            .firstOrNull {
                it.mint == mint && it.mode.equals(mode, true) &&
                    (it.canonicalLane.equals(requestedLane, true) ||
                        isSourceBucketLane(requestedLane))
            }
        // V5.0.7096 — the `byAttempt != null` case below has always been counted.
        // The symmetric case was not: a sealed intent exists in the intent store
        // for this mint+mode, but the lane predicate rejects it and we return a
        // bare null. The caller then cannot tell "no authority was ever sealed"
        // from "an authority exists and I refused it", which is the whole
        // difference between an integrity fault and a lane-identity mismatch.
        if (byAttempt == null && byVersion7096 != null && candidate == null) {
            try {
                PipelineHealthCollector.labelInc("SEALED_INTENT_REJECTED_LANE_MISMATCH_7096")
                ForensicLogger.lifecycle(
                    "SEALED_INTENT_REJECTED_LANE_MISMATCH_7096",
                    "requested=$mode:${mint.take(10)}:$candidateVersion:$requestedLane " +
                        "sealed=${byVersion7096.mode}:${byVersion7096.mint.take(10)}:${byVersion7096.candidateVersion}:${byVersion7096.canonicalLane} " +
                        "action=return_null_authority_exists_but_lane_differs",
                )
            } catch (_: Throwable) {}
        }
        if (byAttempt != null && candidate == null) {
            try {
                PipelineHealthCollector.labelInc("RESTORED_TICKET_IMMUTABLE_IDENTITY_MISMATCH_6641")
                ForensicLogger.lifecycle(
                    "RESTORED_TICKET_IMMUTABLE_IDENTITY_MISMATCH_6641",
                    "requested=$mode:${mint.take(10)}:$candidateVersion:$requestedLane " +
                        "ticket=${byAttempt.mode}:${byAttempt.mint.take(10)}:${byAttempt.candidateVersion}:${byAttempt.canonicalLane} " +
                        "attemptId=${attemptId.take(32)} action=reject_no_cross_lane_restore",
                )
            } catch (_: Throwable) {}
        }
        if (candidate == null) return null
        if (candidate.candidateVersion != candidateVersion) {
            try {
                PipelineHealthCollector.labelInc("EXEC_RESTORED_TICKET_VERSION_DRIFT_6692")
                ForensicLogger.lifecycle(
                    "EXEC_RESTORED_TICKET_VERSION_DRIFT_6692",
                    "mint=${mint.take(10)} requestedVersion=$candidateVersion sealedVersion=${candidate.candidateVersion} lane=${candidate.canonicalLane} action=keep_sealed_authority_volatile_version_drift",
                )
            } catch (_: Throwable) {}
        }
        if (!candidate.canonicalLane.equals(requestedLane, true) && isSourceBucketLane(requestedLane)) {
            try {
                PipelineHealthCollector.labelInc("EXEC_RESTORED_SPECIALIST_VIA_TRUNK_6692")
                ForensicLogger.lifecycle(
                    "EXEC_RESTORED_SPECIALIST_VIA_TRUNK_6692",
                    "mint=${mint.take(10)} sealedLane=${candidate.canonicalLane} requestedLane=$requestedLane action=preserve_specialist_owner",
                )
            } catch (_: Throwable) {}
        }
        if (!validSealedDecision6613(candidate)) {
            try {
                if (candidate.finalDecision6613 == CanonicalFinalDecision6613.UNKNOWN)
                    PipelineHealthCollector.labelInc("EXECUTABLE_TICKET_WITH_UNKNOWN_SIGNAL")
                else PipelineHealthCollector.labelInc("RESTORED_TICKET_DECISION_DIVERGES_FROM_SEALED_FDG")
                PipelineHealthCollector.labelInc("RESTORED_ALLOW_TICKET_WITHOUT_BUY_DECISION")
                ForensicLogger.lifecycle("EXEC_RESTORED_TICKET_REJECTED_6613", "ticket=${candidate.attemptId.take(28)} mint=${mint.take(10)} final=${candidate.finalDecision6613} fdg=${candidate.fdgVerdict} authority=${candidate.decisionAuthorityId6613.ifBlank { "MISSING" }} action=discard_revalidate")
            } catch (_: Throwable) {}
            executionTickets.remove(candidate.attemptId, candidate)
            activeExecutionIntents6519.remove(intentKey6519(candidate.mode, candidate.mint, candidate.candidateVersion), candidate)
            return null
        }
        return candidate
    }

    /** V5.0.6554 — canonical cross-asset callers must publish through this
     * authority, never retain a parallel private execution intent. */
    fun registerCanonicalIntent6554(intent: ExecutionIntent): ExecutionIntent? {
        if (!validSealedDecision6613(intent) ||
            intent.mint.isBlank() || intent.candidateVersion <= 0L) return null
        val key = intentKey6519(intent.mode, intent.mint, intent.candidateVersion)
        // A preliminary FDG pass can seal the decision before the canonical
        // size resolver runs. When that same immutable attempt returns with a
        // positive size, upgrade it instead of retaining a zero-sized shell.
        var created6734 = false
        var supersededPlaceholder7612: ExecutionIntent? = null
        var supersededByPrimary7819: ExecutionIntent? = null
        val specialistOwners7612 = setOf(
            "QUALITY","BLUECHIP","SHITCOIN","CYCLIC","EXPRESS","CORE",
            "MOONSHOT","PROJECT_SNIPER","DIP_HUNTER","MANIPULATED","TREASURY","CASHGEN",
        )
        val authoritative = activeExecutionIntents6519.compute(key) { _, existing ->
            spotScaleAdopt8418(when {
                existing == null -> intent.also { created6734 = true }
                sameDecisionContract6734(existing, intent) &&
                    existing.resolvedSize <= 0.0 && intent.resolvedSize.isFinite() && intent.resolvedSize > 0.0 ->
                    existing.copy(resolvedSize = intent.resolvedSize)
                // V5.0.7948 — same decision contract, smaller current FDG size: the
                // live ticket follows it down (never up), so the seal matches FDG.
                sameDecisionContract6734(existing, intent) && ticketLive(existing) &&
                    SpecialistExecution7948.shrinkSealedSize7948(existing.resolvedSize, intent.resolvedSize) ->
                    existing.copy(resolvedSize = intent.resolvedSize)
                // V5.0.7321 — an expired intent is replaced, not reused with
                // its old createdAt (which made the new allow stale on arrival).
                !ticketLive(existing) -> intent.also { created6734 = true }
                // V5.0.7612 — one active intent per mode/mint/version is correct,
                // but caller order must not let a trunk placeholder permanently
                // own a candidate later sealed by a canonical specialist.
                canonicalLane(existing.canonicalLane) !in specialistOwners7612 &&
                    canonicalLane(intent.canonicalLane) in specialistOwners7612 -> {
                    supersededPlaceholder7612 = existing
                    intent.also { created6734 = true }
                }
                // V5.0.7819 — the cycle's PRIMARY specialist outranks a non-primary
                // specialist that merely sealed first (see primaryOwnerSupersedes7819).
                primaryOwnerSupersedes7819(existing, intent, specialistOwners7612) -> {
                    supersededByPrimary7819 = existing
                    intent.also { created6734 = true }
                }
                else -> existing
            }, intent)
        } ?: return null
        supersededByPrimary7819?.let { old7819 -> retireSupersededIntent7819(old7819, intent) }
        supersededPlaceholder7612?.let { old7612 ->
            executionTickets.remove(old7612.attemptId, old7612)
            try {
                PipelineHealthCollector.labelInc("SPECIALIST_INTENT_RECLAIMED_FROM_TRUNK_7612")
                PipelineHealthCollector.labelInc("SPECIALIST_INTENT_RECLAIMED_FROM_TRUNK_7612_" + canonicalLane(intent.canonicalLane))
                ForensicLogger.lifecycle(
                    "SPECIALIST_INTENT_RECLAIMED_FROM_TRUNK_7612",
                    "mint=" + intent.mint.take(10) +
                        " version=" + intent.candidateVersion +
                        " oldLane=" + old7612.canonicalLane +
                        " newLane=" + intent.canonicalLane +
                        " oldAttempt=" + old7612.attemptId.take(28) +
                        " newAttempt=" + intent.attemptId.take(28),
                )
            } catch (_: Throwable) {}
        }
        executionTickets[authoritative.attemptId] = authoritative
        WalletCapacitySeal7868.bindAttempt8198(authoritative)
        // V5.0.7607 — the immutable ExecutionIntent is the canonical BUY_INTENT
        // authority. Some specialist routes create/reuse it without passing through
        // TradeAuthorizer's telemetry hook, which left the specialist causal funnel
        // reporting NO_INTENT even while execution invariants proved an intent existed.
        // Mirror the canonical authority into telemetry here; this does not create,
        // permit, size, or execute a trade.
        try {
            if (authoritative.canonicalLane.uppercase() in setOf(
                    "QUALITY","BLUECHIP","SHITCOIN","CYCLIC","EXPRESS","CORE",
                    "MOONSHOT","PROJECT_SNIPER","DIP_HUNTER","MANIPULATED","TREASURY","CASHGEN"
                )
            ) {
                ToolkitSignalSheet.recordDeskStage(
                    authoritative.canonicalLane,
                    "OWNER_SELECTED",
                    authoritative.attemptId,
                )
                ToolkitSignalSheet.recordDeskStage(
                    authoritative.canonicalLane,
                    "BUY_INTENT",
                    authoritative.attemptId,
                )
                // Registration above requires an actual sealed BUY decision.
                // Record that approval on the same key as its intent, including
                // direct specialist routes which do not emit Toolkit FDG stages.
                ToolkitSignalSheet.recordDeskStage(
                    authoritative.canonicalLane,
                    "FDG_ALLOW",
                    authoritative.attemptId,
                )
                // V5.0.7803 — immutable mark provenance is already sealed on
                // ExecutionIntent here. Stamp MARK on the SAME attempt before
                // any downstream executable-size/ticket stage. This closes the
                // measured FDG→MARK hole without fabricating a mark in telemetry.
                val markReady7803 =
                    authoritative.executableMarkTimestampMs6613 > 0L &&
                    authoritative.executableMarkPriceUsd6613.isFinite() &&
                    authoritative.executableMarkPriceUsd6613 > 0.0 &&
                    authoritative.executableMarkSource6613.isNotBlank()
                // V5.0.7805 — only a sealed mark is stamped here. A missing
                // mark is left for the downstream mark stage (7790) to record;
                // stamping MARK_REJECT at seal invented a MARK stage that the
                // 7687 funnel contract forbids (Field Manual L415: reconcile the
                // journal with what actually happened — no fabricated stages).
                if (markReady7803) ToolkitSignalSheet.recordDeskStage(
                    authoritative.canonicalLane,
                    "MARK_READY",
                    authoritative.attemptId,
                )
                PipelineHealthCollector.labelInc(
                    if (markReady7803) "SPECIALIST_CANONICAL_MARK_READY_7803"
                    else "SPECIALIST_CANONICAL_MARK_REJECT_7803"
                )
                PipelineHealthCollector.labelInc("SPECIALIST_SEALED_FDG_MIRRORED_7687")
                PipelineHealthCollector.labelInc("SPECIALIST_CANONICAL_OWNER_MIRRORED_7612")
                PipelineHealthCollector.labelInc("SPECIALIST_CANONICAL_INTENT_MIRRORED_7607")
                PipelineHealthCollector.labelInc("SPECIALIST_CANONICAL_INTENT_MIRRORED_7607_" + authoritative.canonicalLane.uppercase())
            }
        } catch (_: Throwable) {}
        // V5.0.6715 — stamp the actual FDG/intent creation epoch. Never stamp at
        // terminal/report time: this is the decision provenance trade N+1 must prove.
        try {
            val causalScore6715 = com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510
                .currentForMint(authoritative.mint, authoritative.candidateVersion, authoritative.mode)
                ?.score?.toInt() ?: states[authoritative.mint]?.entryScore ?: -1
            com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.stampDecision(
                authoritative.attemptId, authoritative.mint, authoritative.mode,
                authoritative.canonicalLane, causalScore6715,
            )
        } catch (_: Throwable) {}
        try { if (created6734) PipelineHealthCollector.labelInc("EXEC_INTENT_CREATED")
            else PipelineHealthCollector.labelInc("EXEC_INTENT_REUSED_6734")
            ForensicLogger.lifecycle(if (created6734) "EXEC_INTENT_CREATED" else "EXEC_INTENT_REUSED_6734", "attemptId=${authoritative.attemptId} candidateId=${authoritative.candidateId} mint=${authoritative.mint.take(10)} mode=${authoritative.mode} lane=${authoritative.canonicalLane} fdg=${authoritative.fdgVerdict} allowed=${authoritative.fdgAllowed} authority=${authoritative.authorityVersion} size=${authoritative.resolvedSize}")
        } catch (_: Throwable) {}
        return authoritative
    }

    /**
     * V5.0.7819 §THE_INTENT_STORE_MUST_AGREE_WITH_THE_OWNER_RANK (Field Manual
     * L356: one selected strategy owns the live trade).
     *
     * 5.0.7813 paper: QUALITY fdgAllow=102 ownerSelected=20 markReady=0
     * markReject=0, BLUECHIP 66/51/0/0, TRADE_AUTH_DEFERRED_AWAIT_FDG_SEAL_7812
     * =2000. recordFdg ranks ownership under the election lock (7189: the
     * cycle's PRIMARY lane outranks a non-primary rescue lane that sealed
     * first) and records that lane as ExecutionDecisionSnapshot.executionLane,
     * which LaneExecutionCoordinator binds the election to. But the intent it
     * then published for that primary lane hit `else -> existing` here, so the
     * store kept the rescue lane's sealed intent for the same mode/mint/version.
     * Result: the election says BLUECHIP (or QUALITY), the only sealed intent
     * says QUALITY (or TREASURY), TradeAuthorizer 7812 finds no same-lane seal
     * and defers (AWAIT_FDG_SEAL_7812), and the rescue lane loses the election —
     * neither lane can reach MARK/SIZE/TICKET for the whole version lifetime.
     *
     * The primary's sealed BUY replaces the rescue intent only when every one
     * of these holds; nothing is relaxed and no verdict changes:
     *  - both are executable specialist owners and their lanes differ,
     *  - the incoming lane is the recorded cycle PRIMARY for this exact
     *    mint/version (primaryLane7189 — blank primary changes nothing),
     *  - no attempt has claimed the one executable buy for this mint/version
     *    (ONE_EXECUTABLE_BUY_PER_MINT_VERSION keeps an in-flight claim).
     */
    private fun primaryOwnerSupersedes7819(
        existing: ExecutionIntent,
        incoming: ExecutionIntent,
        specialistOwners: Set<String>,
    ): Boolean {
        val oldLane7819 = canonicalLane(existing.canonicalLane)
        val newLane7819 = canonicalLane(incoming.canonicalLane)
        if (oldLane7819 == newLane7819 || oldLane7819 !in specialistOwners || newLane7819 !in specialistOwners) return false
        if (existing.candidateVersion != incoming.candidateVersion) return false
        if (TicketRetry8327.heldUntil8476(existing.attemptId) != null) return false
        val primary7819 = primaryLane7189[authorityKey6487(incoming.mint, incoming.candidateVersion)].orEmpty()
        if (primary7819.isBlank() || canonicalLane(primary7819) != newLane7819) return false
        val claimKey7819 = executableClaimKey6487(incoming.mode, incoming.mint, incoming.candidateVersion)
        return !executableBuyClaim6487.containsKey(claimKey7819)
    }

    private fun retireSupersededIntent7819(old: ExecutionIntent, owner: ExecutionIntent) {
        executionTickets.remove(old.attemptId, old)
        TicketExec8304.onSupersededTicket8304(old.canonicalLane, old.attemptId, owner.canonicalLane)  // V5.0.8304 — ends by name
        try {
            PipelineHealthCollector.labelInc("SPECIALIST_INTENT_RESEALED_TO_PRIMARY_7819")
            PipelineHealthCollector.labelInc("SPECIALIST_INTENT_RESEALED_TO_PRIMARY_7819_" + canonicalLane(owner.canonicalLane))
            ForensicLogger.lifecycle(
                "SPECIALIST_INTENT_RESEALED_TO_PRIMARY_7819",
                "mint=" + owner.mint.take(10) + " version=" + owner.candidateVersion +
                    " oldLane=" + old.canonicalLane + " primary=" + owner.canonicalLane +
                    " oldAttempt=" + old.attemptId.take(28) + " newAttempt=" + owner.attemptId.take(28),
            )
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8418 §THE_SPOT_MULTIPLE_IS_PART_OF_THE_SEAL. A ticket an upstream specialist sealed without the SPOT multiple
     * (1 = none) for the same decision and the same margin is re-sealed with the canonical seal's multiple, so the
     * executor's ticket == submitted == recorded check holds instead of refusing the trade. Two different multiples > 1
     * are not merged (the adoption check then refuses UPSTREAM_INTENT_CONFLICT); the size is never changed here.
     */
    internal fun spotScaleAdopt8418(adopted: ExecutionIntent, offered: ExecutionIntent): ExecutionIntent {
        if (adopted === offered || adopted.spotScaleLeverage8418 == offered.spotScaleLeverage8418) return adopted
        if (!sameDecisionContract6734(adopted, offered)) return adopted
        if (kotlin.math.abs(adopted.resolvedSize - offered.resolvedSize) > 1e-9) return adopted
        if (adopted.spotScaleLeverage8418 != 1.0 || !(offered.spotScaleLeverage8418.isFinite() && offered.spotScaleLeverage8418 > 1.0)) return adopted
        try { PipelineHealthCollector.labelInc("SPOT_SCALE_RESEALED_ON_ADOPTION_8418") } catch (_: Throwable) {}
        return adopted.copy(spotScaleLeverage8418 = offered.spotScaleLeverage8418)
    }

    internal fun sameDecisionContract6734(a: ExecutionIntent, b: ExecutionIntent): Boolean =
        a.mint == b.mint && a.mode.equals(b.mode, true) && a.candidateVersion == b.candidateVersion &&
            canonicalLane(a.canonicalLane) == canonicalLane(b.canonicalLane) &&
            a.finalDecision6613 == b.finalDecision6613 && a.fdgVerdict == b.fdgVerdict &&
            a.safetyTier == b.safetyTier && a.hardNoReasons == b.hardNoReasons &&
            a.requiresSolanaTokenMap == b.requiresSolanaTokenMap && a.action == b.action && a.direction == b.direction &&
            (a.approvalClass7525.isBlank() || b.approvalClass7525.isBlank() ||
                a.approvalClass7525.equals(b.approvalClass7525, true))

    private fun publishFdgIntent6519(intent: ExecutionIntent, fallbackSizeSol6556: Double = 0.0) {
        val sizedIntent = if (intent.resolvedSize > 0.0 || fallbackSizeSol6556 <= 0.0) intent
        else intent.copy(resolvedSize = fallbackSizeSol6556)
        // V5.0.8395 (R9) — the approving Cortex read is sealed into this candidate version; the fill binds exactly it.
        try { com.lifecyclebot.engine.cortex.Cortex7885.sealEntryRead8395(intent.mint, intent.mode, intent.canonicalLane, intent.candidateVersion) } catch (_: Throwable) {}
        // V5.0.6753 §PER_LANE_STAGE_INSTRUMENTATION — operator directive
        // Feb 2026: "add mint→sizer→ticket→executor visibility so
        // BLUECHIP/SHITCOIN/CYCLIC stalls surface which stage kills
        // them." Fires a per-lane label at each canonical stage
        // transition so a lane with N FDG allows but 0 executions
        // shows exactly where the funnel closes.
        try {
            val lane6753 = intent.canonicalLane.uppercase()
            val stage6753 = when {
                sizedIntent.resolvedSize <= 0.0 -> "PUBLISHED_ZERO_SIZE"
                else -> "PUBLISHED_SIZED"
            }
            PipelineHealthCollector.labelInc("STAGE_FDG_INTENT_${stage6753}_6753|$lane6753")
            // V5.0.8224 — live pipeline trace: an FDG allow that became a sealed live intent.
            if (intent.mode.equals("LIVE", ignoreCase = true)) com.lifecyclebot.engine.truth.LivePipelineTrace6431.bumpStage(com.lifecyclebot.engine.truth.LivePipelineTrace6431.Stage.FDG_ALLOW)
        } catch (_: Throwable) {}
        registerCanonicalIntent6554(sizedIntent)
    }

    internal fun restoreExecStateFromFrozenSnapshot(
        intent: ExecutionIntent?, snapshotCandidateVersion: Long, snapshotAuthorityVersion: Long,
    ): Boolean {
        if (intent == null) return true
        val staleCandidate = snapshotCandidateVersion in 1 until intent.candidateVersion
        val staleAuthority = snapshotAuthorityVersion in 1 until intent.authorityVersion
        if (staleCandidate || staleAuthority) {
            try {
                PipelineHealthCollector.labelInc("EXEC_FROZEN_RESTORE_STALE_SKIPPED_6519")
                ForensicLogger.lifecycle(
                    "EXEC_FROZEN_RESTORE_STALE_SKIPPED_6519",
                    "attemptId=${intent.attemptId} mint=${intent.mint.take(10)} snapshotCandidate=$snapshotCandidateVersion activeCandidate=${intent.candidateVersion} snapshotAuthority=$snapshotAuthorityVersion activeAuthority=${intent.authorityVersion} action=metadata_only_no_authority_downgrade",
                )
            } catch (_: Throwable) {}
            return false
        }
        return true
    }
    private const val LIVE_EXECUTION_TICKET_TTL_MS = 45_000L
    private const val PAPER_EXECUTION_TICKET_TTL_MS = 180_000L
    private val openRequests = ConcurrentHashMap<String, Long>()
    private val blockedCooldowns = ConcurrentHashMap<String, Pair<String, Long>>()
    private val restorePenalties = ConcurrentHashMap<String, OpenVerdict>()
    private val entryAuthority6487 = ConcurrentHashMap<String, com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Decision>()
    private val executableBuyClaim6487 = ConcurrentHashMap<String, String>()

    private fun authorityKey6487(mint: String, candidateVersion: Long): String =
        "${BotRuntimeController.currentGeneration()}:${mint.trim()}:$candidateVersion"

    private fun executableClaimKey6487(mode: String, mint: String, candidateVersion: Long): String =
        "${BotRuntimeController.currentGeneration()}:${mode.uppercase()}:${mint.trim()}:$candidateVersion"

    // V5.0.6705 — CASHGEN is a canonical executable MemeTrader specialist.
    // MemeOwnershipInvariant6620 names only STANDARD/V3_CORE as observer-only.
    // Keeping CASHGEN here contradicted that source contract and suppressed its
    // FDG/ExecutionIntent publication before the trader could ever open.
    //
    // V5.0.7117 — and STANDARD leaves for the same reason CASHGEN did.
    // Operator, twice: "core and standard are trading lanes."
    //
    // This predicate is not advisory. It returns early out of recordFdg, so a
    // lane named here never gets an FDG decision or an ExecutionIntent at all,
    // and it blocks the open outright at EXEC_OPEN_BLOCKED_SHADOW_LANE_6487. On
    // the 5.0.7115 snapshot STANDARD took 1,485 lane evaluations — joint most
    // of any lane in the book — and every one of them was scored, reported and
    // learned from while being denied a decision.
    //
    // The device also shows STANDARD holding and closing real positions:
    // Lane Exit Tuner lifetime=6, LiveProbabilityEngine STANDARD pWin=48% n=5,
    // a TICK_CATASTROPHIC_CONFIRMED_-90PCT stop, and a doBuy.final sizing row.
    // Those got through only via the two exemptions on this check —
    // allowTrunkExecutionHandoff6533 at the recordFdg site and a non-null
    // immutableAuthority6513 at the open site. So STANDARD was already trading
    // through the side doors while the front door called it read-only.
    //
    // V3_CORE STAYS. The operator named CORE and STANDARD, not V3_CORE, and
    // directive §11 is explicit that the three must not be aliased together:
    // "Do NOT automatically alias CORE/STANDARD/V3_CORE together. Preserve
    // their actual design semantics."
    //
    // MemeOwnershipInvariant6620's own NON_EXECUTABLE set is deliberately NOT
    // changed here. It answers a different question — may this lane take an
    // execution slot AWAY from a specialist that already owns the candidate —
    // and the answer to that is still no. A lane may trade a candidate no
    // specialist owns without being allowed to steal one that is owned.
    private fun isShadowReadOnlyLane6487(rawLane: String): Boolean =
        rawLane.uppercase().trim().replace('-', '_').replace(' ', '_') in setOf("V3_CORE")

    /**
     * V5.0.6909 — the entry score this gate already holds for a mint.
     *
     * The learned admission authority discriminates per COHORT (lane x
     * scoreBand x regime), which is what keeps a positive-expectancy sniper
     * cohort admitted while a negative one is metered. Neither admission call
     * site carries a score parameter, but this gate's own EntryState has
     * carried `entryScore` since V5.9.1373 — it was simply never read for
     * this purpose. Returns 0 when unknown, which lands in the model's
     * lowest band and therefore judges the candidate against the cohort it
     * actually belongs to rather than a flattering default.
     */
    /**
     * V5.0.7108 §A_MINT_NOBODY_HAS_SCORED_YET_IS_NOT_A_ZERO.
     *
     * This read `?: 0`, so a mint with NO stamped state returned the same value
     * as a mint genuinely scored zero. `states` is populated by recordFdg /
     * recordV3, so a fresh mint has no entry at all — and the PRE-FDG admission
     * gate in BotService asks this question BEFORE FDG has ever run for that
     * candidate. Every fresh launch therefore reached the learned admission
     * authority and PredictiveEntryOracle6915 carrying score 0, which lands in
     * band S00, the worst cohort in the model.
     *
     * The device says it outright. $GOAT, 5.0.7106:
     *
     *   00:54:24.377  PREDICTIVE_ORACLE_REFUSED_6915  score=0  E=-17.91%
     *                   [cellScoreExp(n=4,E=-11.6) cellFwd(pooled,n=4,...)]
     *   00:54:24.378  LEARNED_ADMISSION_6909          score=0
     *   00:54:24.381  PHASE/V3  $GOAT                 score=45
     *
     * The oracle was asked about score 0 four milliseconds before V3 published
     * 45. PUMP_PORTAL_WS intake is almost entirely fresh launches, so this was
     * the normal path, not an edge case — and it is why the oracle reports
     * evals=11312 admit=0 refuse=11296 and LearnedPolicyDegeneracyWatch7102
     * flags it DEGENERATE at REFUSE@1.00. It had been judging nearly every
     * candidate in the bot's worst score band, on a four-sample cohort.
     *
     * Returns -1 for "no score recorded" so a caller can tell the two apart.
     * Both existing call sites already test `> 0`, so neither changes meaning.
     */
    private fun admissionForCandidate(mint: String, lane: String, mode: String, candidateVersion: Long,
                                      source: String, scoreNow6909: Int): com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Decision {
        val oracleToken7260 = try { BotService.status.tokens[mint] } catch (_: Throwable) { null }
        // V5.0.7431 — use the same canonical taxonomy the FDG uses so
        // learned admission can read realised EV for this exact playbook.
        // This is local/cached computation only; no provider I/O is added.
        val exactClass7431 = try { oracleToken7260?.let { ModeRouter.classify(it) } } catch (_: Throwable) { null }
        val exactStyle7431 = try { exactClass7431?.let { cls -> oracleToken7260?.let { AgenticStyleRouter.decide(it, cls, lane) } } } catch (_: Throwable) { null }
        return com.lifecyclebot.engine.truth.LearnedAdmissionInputs6909.gate(
            oracleVersion = candidateVersion, paperMode = mode == "PAPER",
            lane = lane,
            mint = mint,
            requestedSizeSol = 1.0,
            // V5.0.7108 — entryScoreFor6909 now returns -1 for "not scored
            // yet". Clamp here so an unknown cannot travel into the model as
            // a negative band; behaviour at this site is identical to before,
            // because by the time the exec gate runs FDG has stamped a state.
            entryScore = scoreNow6909.coerceAtLeast(0),
            minExecutableSol = 0.0,
            probeSizeSol = 1.0,
            // V5.0.6915 — discovery source reaches the oracle so realised
            // per-source expectancy counts toward the entry decision.
            sourceFamilyHint = source,
            qualityHint = oracleToken7260?.meta?.setupQuality.orEmpty(),
            edgePhaseHint = oracleToken7260?.phase.orEmpty(),
            emaFanHint = oracleToken7260?.meta?.emafanAlignment.orEmpty(),
            tradeTypeHint = exactClass7431?.tradeType?.name.orEmpty(),
            setupHint = oracleToken7260?.let { t -> AgenticStyleRouter.sealedSetup8080(t, exactStyle7431?.toolkit, lane) }.orEmpty(),  // V5.0.8080 same seal rule as Executor/FDG
            styleHint = exactStyle7431?.style?.name.orEmpty(),
            tacticHint = exactStyle7431?.tactic?.name.orEmpty(),
            candidateConfidenceHint =
                ((oracleToken7260?.lastV3Confidence ?: 50).coerceIn(0, 100) / 100.0),
        )
    }

    fun entryScoreFor6909(mint: String): Int =
        try { states[mint]?.entryScore?.takeIf { it >= 0 } ?: -1 } catch (_: Throwable) { -1 }

    /**
     * V5.0.7189 — the candidate's PRIMARY lane, recorded structurally.
     *
     * The primary lane was already reaching this object, but only inside
     * `decision.reason` as the text "lane=QUALITY". Ownership cannot be
     * decided by parsing a log string: 6548, 7004 and 7148 each fixed the same
     * defect where a consumer pattern-matched a label and silently rejected a
     * valid one. So it is threaded as a field.
     */
    private val primaryLane7189 = ConcurrentHashMap<String, String>()

    internal fun recordPrimaryLane7835(mint: String, candidateVersion: Long, lane: String) {
        primaryLane7189[authorityKey6487(mint, candidateVersion)] = canonicalLane(lane)
    }

    fun recordEntryAuthority6487(
        mint: String,
        candidateVersion: Long,
        decision: com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Decision,
        primaryLane7189In: String = "",
    ) {
        entryAuthority6487[authorityKey6487(mint, candidateVersion)] = decision
        if (primaryLane7189In.isNotBlank()) {
            primaryLane7189[authorityKey6487(mint, candidateVersion)] =
                primaryLane7189In.trim().uppercase()
        }
        try {
            ForensicLogger.lifecycle(
                "PREFDG_ENTRY_AUTHORITY_6487",
                "mint=${mint.take(10)} version=$candidateVersion verdict=${decision.verdict} recommended=${decision.recommendedSizeSol} reason=${decision.reason}",
            )
        } catch (_: Throwable) {}
    }

    fun restorePenaltyForAttempt(attemptId: String): OpenVerdict? = restorePenalties[attemptId]
    fun consumeRestorePenalty(attemptId: String): OpenVerdict? = restorePenalties.remove(attemptId)

    private fun ticketLive(ticket: ExecutionIntent, now: Long = System.currentTimeMillis()): Boolean {
        val ttl = if (ticket.mode.equals("PAPER", true))
            // V5.0.6626 §RUNTIME_LOOP_UNCHOKE §2 — adaptive floor so
            // 30-373s cycle-time bursts stop economic-rejecting still-
            // valid buy intents. AdaptiveTicketTtl6626 keeps the 180s
            // floor when cycles are healthy.
            com.lifecyclebot.engine.truth.AdaptiveTicketTtl6626.paperTicketTtlMs6626()
        else LIVE_EXECUTION_TICKET_TTL_MS
        // V5.0.8476 — a ticket TicketRetry8327 holds for a transient stop (safety proof, reserve read, route) stays live until
        // its hold ends; the seal clock alone let the hold outlive the ticket (resume -> TICKET_GONE).
        val heldUntil8476 = try { TicketRetry8327.heldUntil8476(ticket.attemptId, now) } catch (_: Throwable) { null }
        if (heldUntil8476 != null && now < heldUntil8476 && now - ticket.createdAtMs >= 0L) return true
        return now - ticket.createdAtMs in 0..ttl && (ticket.expiresAtMs6613 <= 0L || now < ticket.expiresAtMs6613)
    }

    // V5.0.7488 — this is a reseal-attempt tombstone, not execution
    // idempotency. Keep it long enough to cover the entire ticket/provenance
    // horizon, then forget dead attempt IDs so the set cannot grow forever.
    private val resealedTickets7488 = ConcurrentHashMap<String, Long>()
    private const val RESEAL_GUARD_TTL_MS_7488 = 20L * 60_000L
    private const val RESEAL_GUARD_SOFT_CAP_7488 = 12_000

    private fun claimResealAttempt7488(attemptId: String, now: Long = System.currentTimeMillis()): Boolean {
        val prior = resealedTickets7488.putIfAbsent(attemptId, now)
        if (prior != null && now - prior <= RESEAL_GUARD_TTL_MS_7488) return false
        if (prior != null && !resealedTickets7488.replace(attemptId, prior, now)) return false
        if (resealedTickets7488.size > RESEAL_GUARD_SOFT_CAP_7488) {
            val cutoff = now - RESEAL_GUARD_TTL_MS_7488
            resealedTickets7488.entries.removeIf { it.value < cutoff }
            if (resealedTickets7488.size > RESEAL_GUARD_SOFT_CAP_7488) {
                val overflow = resealedTickets7488.size - RESEAL_GUARD_SOFT_CAP_7488
                resealedTickets7488.entries
                    .sortedBy { it.value }
                    .take(overflow)
                    .forEach { resealedTickets7488.remove(it.key, it.value) }
            }
            try { PipelineHealthCollector.labelInc("RESEAL_GUARD_PRUNED_7488") } catch (_: Throwable) {}
        }
        return true
    }

    private fun revalidateAndResealExpired6613(intent: ExecutionIntent): ExecutionIntent? {
        if (!claimResealAttempt7488(intent.attemptId)) return null
        // V5.0.6715 — time expiry can be refreshed; learning-state expiry cannot.
        // If a terminal/owner-learning revision changed after this ticket was sealed,
        // the candidate must re-enter FDG instead of being cosmetically resealed.
        if (!com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.isDecisionCurrent(
                intent.attemptId, intent.mode, intent.canonicalLane,
            )) {
            try {
                PipelineHealthCollector.labelInc("EXPIRED_TICKET_FEEDBACK_EPOCH_REJECT_6715")
                ForensicLogger.lifecycle("EXPIRED_TICKET_FEEDBACK_EPOCH_REJECT_6715", "attemptId=${intent.attemptId.take(28)} mint=${intent.mint.take(10)} lane=${intent.canonicalLane} action=reenter_fdg")
            } catch (_: Throwable) {}
            com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.releaseAttempt(intent.attemptId)
            return null
        }
        val decision = com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510.currentForMint(
            intent.mint, intent.candidateVersion, intent.mode,
        )
        val sealedRefreshAgeMs6614 = (System.currentTimeMillis() - intent.createdAt).coerceAtLeast(0L)
        val sealedProvenance6614 = validSealedDecision6613(intent) && sealedRefreshAgeMs6614 <= 10L * 60_000L
        val decisionContradicts6614 = decision != null && (
            decision.verdict.uppercase() != intent.finalDecision6613.name ||
                !decision.executionLane.equals(intent.canonicalLane, true) ||
                (intent.authorityVersion > 0L && decision.authorityVersion != intent.authorityVersion)
            )
        // The immutable ticket is the retained FDG provenance. A missing mutable
        // snapshot after internal latency is refreshable; an explicit contradiction is not.
        val decisionCurrent = sealedProvenance6614 && !decisionContradicts6614
        val occupied = try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().any {
                it.mint == intent.mint && it.mode.equals(intent.mode, true)
            }
        } catch (_: Throwable) { true }
        // A mint-only sizer record can belong to another lane or generation.
        // Expiry refreshes market evidence; it never changes the sealed notional.
        val size = intent.resolvedSize.takeIf { it.isFinite() && it > 0.0 }
        val refreshedMark6614 = if (!intent.requiresSolanaTokenMap) null else try {
            com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522
                .resolveEntryMarkForMode7465(
                    intent.mint,
                    paperMode = intent.mode.equals("PAPER", true),
                ).mark
        } catch (_: Throwable) { null }
        val markCurrent = !intent.requiresSolanaTokenMap || (refreshedMark6614 != null &&
            System.currentTimeMillis() - refreshedMark6614.timestampMs in -5_000L..120_000L &&
            (intent.mode.equals("PAPER", true) || refreshedMark6614.liquidityUsd?.signum() == 1))
        if (!decisionCurrent || occupied || size == null || !markCurrent) {
            try {
                val reason = when { !decisionCurrent -> "AUTHORITY_EXPIRED"; occupied -> "CANONICAL_OCCUPIED"; size == null -> "SIZE_INVALID"; else -> "MARK_INVALID" }
                PipelineHealthCollector.labelInc("EXPIRED_TICKET_ECONOMIC_REJECT_6614|$reason")
                // V5.0.6753 §PER_LANE_STAGE_INSTRUMENTATION — mint→sizer→
                // ticket→executor visibility. Emits per-lane ticket-stage
                // failure so BLUECHIP/SHITCOIN/CYCLIC stalls show exactly
                // which stage kills them (size vs mark vs authority).
                PipelineHealthCollector.labelInc("STAGE_TICKET_REJECT_${reason}_6753|${intent.canonicalLane.uppercase()}")
                if (!decisionCurrent) PipelineHealthCollector.labelInc("TICKET_REFRESH_AUTHORITY_FAILURE")
                ForensicLogger.lifecycle("EXPIRED_TICKET_ECONOMIC_REJECT_6614", "ticket=${intent.attemptId.take(28)} mint=${intent.mint.take(10)} lane=${intent.canonicalLane} reason=$reason sealed=$sealedProvenance6614 contradiction=$decisionContradicts6614 ageMs=$sealedRefreshAgeMs6614 action=explicit_economic_reject")
            } catch (_: Throwable) {}
            return null
        }
        val now = System.currentTimeMillis()
        val replacement = intent.copy(
            attemptId = canonicalExecutionKey(intent.mint, mode = intent.mode, side = "BUY", lane = intent.canonicalLane, candidateVersion = intent.candidateVersion),
            resolvedSize = size, createdAt = now,
            expiresAtMs6613 = now + if (intent.mode.equals("PAPER", true))
                // V5.0.6626 §RUNTIME_LOOP_UNCHOKE §2 — adaptive TTL on re-seal.
                com.lifecyclebot.engine.truth.AdaptiveTicketTtl6626.paperTicketTtlMs6626()
            else LIVE_EXECUTION_TICKET_TTL_MS,
            executableMarkSource6613 = refreshedMark6614?.source ?: intent.executableMarkSource6613,
            executableMarkVenue9311 = refreshedMark6614?.pairId ?: intent.executableMarkVenue9311,
            executableMarkTimestampMs6613 = refreshedMark6614?.timestampMs ?: intent.executableMarkTimestampMs6613,
            executableMarkPriceUsd6613 = refreshedMark6614?.priceUsd?.value?.toDouble() ?: intent.executableMarkPriceUsd6613,
            liquidityUsd = refreshedMark6614?.liquidityUsd?.toDouble() ?: intent.liquidityUsd,
            markId6614 = refreshedMark6614?.let { "${it.mint}:${it.pairId}:${it.timestampMs}" } ?: intent.markId6614,
            markVersion6614 = refreshedMark6614?.timestampMs ?: intent.markVersion6614,
            markTimestampMs6614 = refreshedMark6614?.timestampMs ?: intent.markTimestampMs6614,
        )
        executionTickets.remove(intent.attemptId, intent)
        com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.transferStamp(intent.attemptId, replacement.attemptId)
        executionTickets[replacement.attemptId] = replacement
        activeExecutionIntents6519[intentKey6519(replacement.mode, replacement.mint, replacement.candidateVersion)] = replacement
        try {
            PipelineHealthCollector.labelInc("EXPIRED_TICKET_REVALIDATED_RESEALED_6613")
            ForensicLogger.lifecycle("EXPIRED_TICKET_REVALIDATED_RESEALED_6613", "old=${intent.attemptId.take(24)} new=${replacement.attemptId.take(24)} mint=${intent.mint.take(10)} lane=${intent.canonicalLane} size=$size")
        } catch (_: Throwable) {}
        return replacement
    }

    fun pendingForLane7863(lane: String, mode: String): Int {
        val canonical = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)
        return executionTickets.values.count {
            it.mode.equals(mode, true) && it.canonicalLane == canonical && ticketLive(it)
        }
    }

    /** A read-only conservative protection set for paper learning stamp reclamation.
     * Retained tickets include held/resealed attempts; do not expire or otherwise mutate
     * execution authority from the learning path. */
    internal fun paperRetainedTicketMints9863(): Set<String> = executionTickets.values.asSequence()
        .filter { it.mode.equals("PAPER", true) }.map { it.mint }.toSet()

    fun ticketForAttempt(attemptId: String): ExecutionIntent? = executionTickets[attemptId]?.takeIf { ticketLive(it) }

    /** Revoke only the named attempt; mint/lane alone cannot identify an owner. */
    private fun revokeAttempt6514(attemptId: String, mint: String, lane: String) {
        if (attemptId.isBlank()) return
        executionTickets.remove(attemptId)
        allowedAttempts.entries.removeIf { it.value.first == attemptId }
        restorePenalties.remove(attemptId)
        openRequests.remove(attemptId)
        executableBuyClaim6487.entries.removeIf {
            it.value == attemptId || it.value.startsWith("$attemptId:")
        }
        activeExecutionIntents6519.entries.removeIf { it.value.attemptId == attemptId }
    }

    // V5.0.6548 §P0-A — RETRY-PENDING OWNERSHIP.
    // Operator mandate: after EXEC_OPEN_ALLOWED, a paper ticket must end in
    // exactly one of {COMMITTED, TERMINAL_REJECTED, RETRY_PENDING(owner,
    // deadline)}. Prior behaviour revoked the ticket completely on
    // nonterminal defer, so the next intake cycle minted a fresh attemptId
    // and the immutable ownership was lost. Now we retain the ticket
    // inside a per-mint retry slot for a bounded window and let the next
    // paperBuy resume the SAME attemptId. Terminal outcomes still revoke.
    data class RetryPending6548(
        val attemptId: String,
        val mint: String,
        val lane: String,
        val reason: String,
        val stampedAtMs: Long = System.currentTimeMillis(),
    )
    private val retryPending6548 = ConcurrentHashMap<String, RetryPending6548>()
    const val RETRY_PENDING_TTL_MS_6548: Long = 40_000L
    private fun effectiveRetryPendingTtlMs6692(): Long = try {
        maxOf(
            RETRY_PENDING_TTL_MS_6548,
            com.lifecyclebot.engine.truth.AdaptiveTicketTtl6626.paperTicketTtlMs6626(),
        )
    } catch (_: Throwable) { RETRY_PENDING_TTL_MS_6548 }

    fun retryPendingFor6548(mint: String): RetryPending6548? =
        retryPendingAt9866(mint, System.currentTimeMillis())

    internal fun retryPendingAt9866(mint: String, now: Long): RetryPending6548? {
        val key = mint.trim()
        val entry = retryPending6548[key] ?: return null
        val ticket = executionTickets[entry.attemptId]
        if (ticket == null || !matchesPaperRetry9866(entry, ticket)) {
            retryPending6548.remove(key, entry)
            return null
        }
        // A new defer stamped the retry later than its original seal. The longer retry
        // clock must not cause the next caller to dispatch an already-dead ticket.
        if (!ticketLive(ticket, now)) {
            retireExpiredPaperRetry9866(entry, ticket, now)
            return null
        }
        if (now - entry.stampedAtMs !in 0L..effectiveRetryPendingTtlMs6692()) {
            retryPending6548.remove(key, entry)
            return null
        }
        return entry
    }

    private fun matchesPaperRetry9866(entry: RetryPending6548, ticket: ExecutionIntent): Boolean =
        ticket.mode == "PAPER" && ticket.attemptId == entry.attemptId &&
            ticket.mint == entry.mint && canonicalLane(ticket.canonicalLane) == canonicalLane(entry.lane)

    private fun retireExpiredPaperRetry9866(entry: RetryPending6548, ticket: ExecutionIntent, now: Long): Boolean {
        if (!matchesPaperRetry9866(entry, ticket) || ticketLive(ticket, now)) return false
        val key = executableClaimKey6487(ticket.mode, ticket.mint, ticket.candidateVersion)
        val positions = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
        // Retire only an exact deferred owner. Do not cancel a running buy, committed
        // position, pending canonical reservation or another lane's newer attempt.
        if (executableBuyClaim6487.containsKey(key) ||
            ExecutionAttemptLease.hasActivePaperBuy9866(ticket.mint, now) ||
            positions.hasOpenMint(ticket.mint, "PAPER") ||
            positions.pendingEntryPositions6461().any { it.mint == ticket.mint && it.mode.equals("PAPER", true) }) return false
        if (!retryPending6548.remove(entry.mint, entry)) return false
        if (!executionTickets.remove(ticket.attemptId, ticket)) {
            // A concurrent same-attempt update won. Restore only that owner, never
            // overwrite a newer pending slot; let the next read check it again.
            if (executionTickets[ticket.attemptId]?.let { matchesPaperRetry9866(entry, it) } == true)
                retryPending6548.putIfAbsent(entry.mint, entry)
            return false
        }
        activeExecutionIntents6519.remove(intentKey6519(ticket.mode, ticket.mint, ticket.candidateVersion), ticket)
        allowedAttempts.entries.removeIf { it.value.first == ticket.attemptId }
        openRequests.remove(ticket.attemptId)
        restorePenalties.remove(ticket.attemptId)
        try { com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.releaseAttempt(ticket.attemptId) } catch (_: Throwable) {}
        ToolkitSignalSheet.terminalizeUnexecutedTicket7948(ticket.canonicalLane, ticket.attemptId,
            "PAPER_RETRY_TICKET_EXPIRED_9866")
        return true
    }

    fun clearRetryPending6548(mint: String, reason: String, attemptId: String) {
        val key = mint.trim()
        val prior = retryPending6548[key] ?: return
        if (prior.attemptId != attemptId || !retryPending6548.remove(key, prior)) return
        run {
            try {
                ForensicLogger.lifecycle(
                    "PAPER_TICKET_RETRY_PENDING_CLEARED_6548",
                    "attemptId=${prior.attemptId} mint=${prior.mint.take(10)} lane=${prior.lane} priorReason=${prior.reason} clearReason=$reason",
                )
                PipelineHealthCollector.labelInc("PAPER_TICKET_RETRY_PENDING_CLEARED_6548")
            } catch (_: Throwable) {}
        }
    }

    /**
     * V5.0.7356 — a live buy DEFERRED before any side effect (no fresh entry
     * snapshot, buy mutex held) must give back its mint-version claim. Neither
     * release above was called on the live path, so the deferred attempt kept
     * the claim and every retry inside that ~30s version was refused as
     * ONE_EXECUTABLE_BUY_PER_MINT_VERSION (92 blocks + 9 finality blocks on
     * 5.0.7354) although nothing was bought. Only this attempt's claim, open
     * request and restore penalty are released; tickets and other attempts,
     * and the paper retry bookkeeping, are untouched.
     */
    fun releaseDeferredLiveClaim7356(attemptId: String, mint: String, reason: String) {
        if (attemptId.isBlank()) return
        val released = executableBuyClaim6487.entries.removeIf { it.value == attemptId || it.value.startsWith("$attemptId:") }
        openRequests.remove(attemptId)
        restorePenalties.remove(attemptId)
        if (released) {
            try {
                PipelineHealthCollector.labelInc("LIVE_DEFERRED_BUY_CLAIM_RELEASED_7356")
                ForensicLogger.lifecycle("LIVE_DEFERRED_BUY_CLAIM_RELEASED_7356", "attemptId=$attemptId mint=${mint.take(10)} reason=$reason")
            } catch (_: Throwable) {}
        }
    }

    /**
     * V5.0.8475 — a LIVE buy attempt ended terminally with nothing bought: its per-version claim, sealed intent, ticket and
     * allowed-attempt index are released, so another lane's FDG allow on the same candidate version seals its own intent at
     * once. Only the named attempt's rows go (as revokeAttempt6514); other attempts and paper bookkeeping are untouched.
     */
    fun releaseFailedBuy8475(attemptId: String, mint: String, reason: String) {
        if (attemptId.isBlank()) return
        val hadIntent = activeExecutionIntents6519.values.any { it.attemptId == attemptId }
        val hadClaim = executableBuyClaim6487.values.any { it == attemptId || it.startsWith("$attemptId:") }
        val failedTicket9563 = executionTickets[attemptId]
        // Name the terminal before revoking its ticket. The treasury wrapper
        // can return false without running a specialist terminal backstop.
        // A signed unresolved fill still belongs to reconciliation, not here.
        if (failedTicket9563?.mode == "LIVE" && failedTicket9563.mint == mint) try {
            if (com.lifecyclebot.network.SignedTxLedger8085.unresolvedAttempt8198(attemptId) == null) {
                ToolkitSignalSheet.terminalizeUnexecutedTicket7948(failedTicket9563.canonicalLane, attemptId, reason)
            }
        } catch (_: Throwable) {}
        revokeAttempt6514(attemptId, mint, "")
        if (hadIntent || hadClaim) try {
            PipelineHealthCollector.labelInc("LIVE_FAILED_BUY_RELEASED_8475")
            ForensicLogger.lifecycle("LIVE_FAILED_BUY_RELEASED_8475",
                "attemptId=$attemptId mint=${mint.take(10)} reason=${reason.take(60)} intent=$hadIntent claim=$hadClaim action=next_lane_may_seal")
        } catch (_: Throwable) {}
    }

    fun releaseAttemptNonTerminal6514(attemptId: String, mint: String, lane: String, reason: String) {
        // V5.0.6548 §P0-A — retain the ticket + allowedAttempts[mint] entry
        // so the immutable authority stays owned across the retry window.
        // Only prune per-lane residues and the specific attempt lease.
        val retainedTicket6548 = if (attemptId.isNotBlank()) executionTickets[attemptId] else null
        val retryStampMs6548 = System.currentTimeMillis()
        // A deferred callback may arrive after another owner was published.
        // Never delete that owner or overwrite its lane/active-intent indexes.
        if (retainedTicket6548 == null || retainedTicket6548.mode != "PAPER" ||
            !ticketLive(retainedTicket6548, retryStampMs6548)) return
        if (executionTickets[attemptId] !== retainedTicket6548) return
        run {
            activeExecutionIntents6519.putIfAbsent(intentKey6519(
                retainedTicket6548.mode, retainedTicket6548.mint, retainedTicket6548.candidateVersion,
            ), retainedTicket6548)
            for (indexKey7858 in listOf(laneKey(mint, retainedTicket6548.canonicalLane), mint.trim())) {
                allowedAttempts.compute(indexKey7858) { _, existing ->
                    if (existing == null || existing.first == attemptId) attemptId to retryStampMs6548
                    else existing
                }
            }
            try {
                PipelineHealthCollector.labelInc("PAPER_TICKET_AUTHORITY_RETAINED_6692")
                ForensicLogger.lifecycle(
                    "PAPER_TICKET_AUTHORITY_RETAINED_6692",
                    "attemptId=$attemptId mint=${mint.take(10)} lane=${retainedTicket6548.canonicalLane} candidateVersion=${retainedTicket6548.candidateVersion} reason=$reason",
                )
            } catch (_: Throwable) {}
        }
        restorePenalties.remove(attemptId)
        // V5.0.7321 — the stored claim value IS the execKey (often the bare
        // attemptId), so the "$attemptId:" prefix match never released it and
        // a failed attempt burned the mint version for every retry.
        executableBuyClaim6487.entries.removeIf { attemptId.isNotBlank() && (it.value == attemptId || it.value.startsWith("$attemptId:")) }
        val key = mint.trim()
        if (key.isNotEmpty()) {
            val pending7858 = RetryPending6548(attemptId, key, lane, reason)
            val retained7858 = retryPending6548.compute(key) { _, existing ->
                if (existing == null || existing.attemptId == attemptId ||
                    retryStampMs6548 - existing.stampedAtMs > effectiveRetryPendingTtlMs6692()) pending7858
                else existing
            }
            if (retained7858 !== pending7858) return
            try { PipelineHealthCollector.labelInc("PAPER_TICKET_RETRY_PENDING_6548") } catch (_: Throwable) {}
            try {
                ForensicLogger.lifecycle(
                    "PAPER_TICKET_RETRY_PENDING_6548",
                    "attemptId=$attemptId mint=${key.take(10)} lane=$lane reason=$reason ttlMs=${effectiveRetryPendingTtlMs6692()} " +
                        "action=retain_authority_await_resume",
                )
            } catch (_: Throwable) {}
        }
        try { PipelineHealthCollector.labelInc("PAPER_TICKET_NONTERMINAL_RELEASE_6514") } catch (_: Throwable) {}
        try { ForensicLogger.lifecycle("PAPER_TICKET_NONTERMINAL_RELEASE_6514", "attemptId=$attemptId mint=${mint.take(10)} lane=$lane reason=$reason ticketRetained=true retryPending6548=true") } catch (_: Throwable) {}
    }

    fun terminalizeAttempt6514(attemptId: String, mint: String, lane: String) {
        revokeAttempt6514(attemptId, mint, lane)
        try { com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.releaseAttempt(attemptId) } catch (_: Throwable) {}
        // A late terminal callback must not clear a newer retry owner.
        clearRetryPending6548(mint, "ATTEMPT_TERMINAL_7858", attemptId)
    }

    private fun publishTicket(ticket: ExecutionIntent) {
        val now = System.currentTimeMillis()
        for ((id, expired) in executionTickets) {
            if (ticketLive(expired, now)) continue
            val pending9866 = if (expired.mode == "PAPER") retryPending6548[expired.mint] else null
            if (pending9866 != null && matchesPaperRetry9866(pending9866, expired)) {
                retireExpiredPaperRetry9866(pending9866, expired, now)
                continue
            }
            if (!executionTickets.remove(id, expired)) continue
            if (expired.mode.equals("LIVE", true)) {
                ToolkitSignalSheet.terminalizeUnexecutedTicket7948(expired.canonicalLane, id, "LIVE_TICKET_EXPIRED_UNEXECUTED_45S")
            } else if (expired.mode.equals("PAPER", true) && retryPending6548[expired.mint]?.attemptId != id) {
                ToolkitSignalSheet.terminalizeUnexecutedTicket7948(expired.canonicalLane, id, "PAPER_TICKET_EXPIRED_UNEXECUTED")
            }
        }
        allowedAttempts.entries.removeIf { now - it.value.second > ALLOWED_ATTEMPT_TTL_MS }
        executionTickets[ticket.attemptId] = ticket
        try { com.lifecyclebot.engine.truth.AateDecisionFabric6512.sealForExecution(ticket.attemptId, ticket.mode, ticket.mint, ticket.candidateVersion, ticket.lane) } catch (_: Throwable) {}
        allowedAttempts[laneKey(ticket.mint, ticket.lane)] = ticket.attemptId to now
        allowedAttempts[ticket.mint.trim()] = ticket.attemptId to now
        try { PipelineHealthCollector.labelInc("EXEC_TICKET_CREATED") } catch (_: Throwable) {}
        try {
            val lane7613 = canonicalLane(ticket.canonicalLane.ifBlank { ticket.lane })
            if (lane7613 in setOf(
                    "QUALITY","BLUECHIP","SHITCOIN","CYCLIC","EXPRESS","CORE",
                    "MOONSHOT","PROJECT_SNIPER","DIP_HUNTER","MANIPULATED","TREASURY","CASHGEN",
                )
            ) {
                mirrorTicketPredecessors7807(lane7613, ticket)
                ToolkitSignalSheet.recordDeskStage(lane7613, "TICKET", ticket.attemptId)
                PipelineHealthCollector.labelInc("SPECIALIST_CANONICAL_TICKET_MIRRORED_7613")
                PipelineHealthCollector.labelInc("SPECIALIST_CANONICAL_TICKET_MIRRORED_7613_" + lane7613)
            }
        } catch (_: Throwable) {}
        try { ForensicLogger.lifecycle("EXEC_TICKET_CREATED", "attemptId=${ticket.attemptId} mint=${ticket.mint.take(10)} symbol=${ticket.symbol} lane=${ticket.lane} version=${ticket.candidateVersion} liq=${ticket.liquidityUsd.toInt()} safety=${ticket.safetyTier}") } catch (_: Throwable) {}
    }

    /**
     * V5.0.7807 §TICKET_CARRIES_ITS_OWN_PREDECESSORS — a real immutable ticket
     * is proof of the facts sealed INTO it. Mirror exactly those facts onto the
     * ticket's own attemptId (same causal record) before TICKET is stamped:
     * owner/intent/FDG allow always (the ticket is a sealed BUY decision),
     * MARK_READY only when an executable mark is sealed on it, and
     * SIZED_EXECUTABLE only when its resolved size is positive. Nothing absent
     * from the ticket is invented (Field Manual L415: reconcile the journal
     * with what actually happened). Sealing alone (registerCanonicalIntent6554)
     * never reaches this helper, so the 7687 seal contract is unchanged.
     */
    private fun mirrorTicketPredecessors7807(lane: String, ticket: ExecutionIntent) {
        if (ticket.attemptId.isBlank() || !ticket.fdgAllowed) return
        ToolkitSignalSheet.recordDeskStage(lane, "OWNER_SELECTED", ticket.attemptId)
        ToolkitSignalSheet.recordDeskStage(lane, "BUY_INTENT", ticket.attemptId)
        ToolkitSignalSheet.recordDeskStage(lane, "FDG_ALLOW", ticket.attemptId)
        val sealedMark7807 = ticket.executableMarkTimestampMs6613 > 0L &&
            ticket.executableMarkPriceUsd6613.isFinite() &&
            ticket.executableMarkPriceUsd6613 > 0.0 &&
            ticket.executableMarkSource6613.isNotBlank()
        if (sealedMark7807) ToolkitSignalSheet.recordDeskStage(lane, "MARK_READY", ticket.attemptId)
        if (ticket.resolvedSize.isFinite() && ticket.resolvedSize > 0.0) {
            ToolkitSignalSheet.recordDeskStage(lane, "SIZED_EXECUTABLE", ticket.attemptId)
        }
        try { PipelineHealthCollector.labelInc("SPECIALIST_TICKET_PREDECESSORS_MIRRORED_7807_$lane") } catch (_: Throwable) {}
    }

    /**
     * V5.0.7807 — the gate-allow boundary is where a ticket becomes executable.
     * When the sealed intent already occupies executionTickets (it was
     * registered by registerCanonicalIntent6554 under the same attemptId),
     * publishTicket is skipped and — before this — TICKET was never stamped,
     * so every later EXEC/OPEN on that attempt was SPECIALIST_CAUSAL_ORPHAN_
     * STAGE_7537 missing=NO_TICKET. Stamp the existing ticket once here.
     * Returns false (and stamps nothing) for a non-specialist lane.
     */
    private fun mirrorExistingTicket7807(ticket: ExecutionIntent): Boolean {
        val lane7807 = canonicalLane(ticket.canonicalLane.ifBlank { ticket.lane })
        if (lane7807 !in setOf(
                "QUALITY","BLUECHIP","SHITCOIN","CYCLIC","EXPRESS","CORE",
                "MOONSHOT","PROJECT_SNIPER","DIP_HUNTER","MANIPULATED","TREASURY","CASHGEN",
            )
        ) return false
        // Direct seals skip publishTicket. Bind only the still-owned ticket after the election exists.
        try {
            if (ticketForAttempt(ticket.attemptId) === ticket && ticket.fdgAllowed && ticket.candidateVersion > 0L) {
                com.lifecyclebot.engine.truth.EpisodeTrace8395.onTicket(ticket.attemptId, ticket.mode,
                    ticket.mint, ticket.candidateVersion, lane7807, System.currentTimeMillis(), ticket.resolvedSize)
            }
        } catch (_: Exception) {}
        mirrorTicketPredecessors7807(lane7807, ticket)
        ToolkitSignalSheet.recordDeskStage(lane7807, "TICKET", ticket.attemptId)
        try { PipelineHealthCollector.labelInc("SPECIALIST_EXISTING_TICKET_MIRRORED_7807_$lane7807") } catch (_: Throwable) {}
        return true
    }

    private fun trueHardTicketKill(reason: String): Boolean {
        val r = reason.uppercase()
        return r.contains("TRUE_ZERO_LIQUIDITY") || r.contains("NO_EXECUTABLE_ROUTE") ||
            r.contains("NO_SELL_ROUTE") || r.contains("SOURCE_IDENTITY_BAD") ||
            r.contains("DUPLICATE_OPEN") || r.contains("CONFIRMED_RUG") ||
            r.contains("RUGCHECK_100") || r.contains("RC_SCORE_0") ||
            r.contains("TRUE_DUPLICATE_OPEN")
    }

    // V5.9.1476 (spec item 4) — per-(mint,log) last-emit ms for PRE_FDG_NOT_BUY drop throttle.
    private val preFdgDropDedupe = ConcurrentHashMap<String, Long>()

    /**
     * V5.0.7115 §ONE_LANE_IDENTITY — this was a private second copy of
     * CanonicalLaneIdentity6506's alias table, in the same file as the consumer
     * that compares its output for equality. It now delegates, and the table is
     * gone.
     *
     * THE DEFECT IT CAUSED, which the operator's 5.0.7113 snapshot measured at
     * 1,251 events against 66 EXEC_GATE allows:
     *
     *     SEALED_INTENT_REJECTED_LANE_MISMATCH_7096:  1251
     *
     * The copy carried `"CASHGEN", "CASH_GENERATION" -> "TREASURY"`. Nothing
     * else in the stack folds CASHGEN into TREASURY — MemeOwnershipInvariant6620
     * lists both in its executable set, Executor's executableLaneSet lists both,
     * UnifiedExitPolicyHead seeds a separate cold-start bias for each, and the
     * comment on isShadowReadOnlyLane6487 forty lines above says outright
     * "CASHGEN is a canonical executable MemeTrader specialist".
     *
     * So a CASHGEN candidate sealed its ExecutionIntent with canonicalLane
     * "CASHGEN" — Aate6705CashgenExecutionAuthorityTest asserts exactly that —
     * and then resolveSealedIntent6613 looked for it with requestedLane
     * canonicalLane("CASHGEN") == "TREASURY". "CASHGEN" != "TREASURY", and
     * TREASURY is not a source bucket, so the lane predicate refused the intent,
     * returned a bare null, and the gate lost its sealed authority for every
     * single CASHGEN entry. The producer and the consumer of one field disagreed
     * about the name of the lane they were both looking at.
     *
     * The same copy also made `priority6641`'s trailing "CASHGEN" entry
     * unreachable: canonicalLane() could never return it, so every CASHGEN
     * proposal reached SpecialistProposalArbiter6629 wearing TREASURY's name and
     * TREASURY's priority.
     *
     * Two further drifts, harmless only because canOpenExecutablePosition
     * already folds at its boundary with the real authority: this copy did NOT
     * know MOON_SHOT -> MOONSHOT or MICRO_CAP -> MICRO. On the paths that
     * bypass that boundary — recordFdgAndGetIntent6533, the path that SEALS the
     * intent — it did not know them at all.
     */
    private fun canonicalLane(lane: String): String =
        com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)

    /**
     * V5.0.6871 §TWO_COPIES_OF_ONE_LIST_THAT_DRIFTED — isSourceBucketLane and
     * isRealExecutionLane are the same question asked twice ("is this a scanner
     * source rather than a specialist lane?"), and they were two hand-maintained
     * literal sets that had diverged:
     *
     *   COINGECKO and COINGECKO_TRENDING were in the bucket set but NOT in the
     *   execution set, so isRealExecutionLane("COINGECKO_TRENDING") returned true —
     *   a scanner source counted as a legitimate specialist in lane election and
     *   could trigger the lane-contention rescue.
     *
     *   SCANNER_DIRECT and its four SCANNER_DIRECT_* variants, plus RAYDIUM_NEW,
     *   were in the execution set but NOT in the bucket set, so
     *   selectedLaneMatchesRequest would not forgive a SCANNER_DIRECT requester
     *   against a real selected lane — producing exactly the false
     *   SELECTED_LANE_*_REQUEST_* mismatch drop that V5.9.1169 was written to stop.
     *
     * One set now, so they cannot drift again. The membership is the strict union of
     * what the two lists already contained — no names added, none removed — so this
     * only makes the two answers agree. Blank is deliberately NOT a member: a
     * missing lane is absent data, not a source bucket, and must not be forgiven by
     * selectedLaneMatchesRequest the way a named bucket is.
     */
    private val SOURCE_BUCKET_LANES_6871: Set<String> = setOf(
        "CORE", "UNKNOWN", "WATCHLIST", "PUMP_PORTAL", "PUMP_PORTAL_WS",
        "PUMP_FUN", "PUMP_FUN_NEW", "PUMP_FUN_GRADUATE",
        "DEX_TREND", "DEX_TRENDING", "DEX_BOOST", "DEX_BOOSTED",
        "RAYDIUM", "RAYDIUM_N", "RAYDIUM_NEW", "RAYDIUM_NEW_POOL",
        "COINGECKO", "COINGECKO_TRENDING",
        "SCANNER_DIRECT", "SCANNER_DIRECT_RAYDIUM_NEW_POOL", "SCANNER_DIRECT_DEX_TRENDING",
        "SCANNER_DIRECT_PUMP_FUN_NEW", "SCANNER_DIRECT_PUMP_FUN_GRADUATE",
        // V5.0.8633 — the honest endpoint names (SourceTruth8633) are source buckets too, exactly as the labels they replace.
        "DEX_PROFILES", "METEORA_POOL", "MARKET_SWEEP", "SCANNER_DIRECT_DEX_PROFILES", "SCANNER_DIRECT_METEORA_POOL",
    )

    private fun isSourceBucketLane(lane: String): Boolean =
        canonicalLane(lane) in SOURCE_BUCKET_LANES_6871

    private fun selectedLaneMatchesRequest(selectedLane: String, requestedLane: String): Boolean {
        val selected = canonicalLane(selectedLane)
        val requested = canonicalLane(requestedLane)
        if (selected == requested) return true
        // V5.9.1169 — source buckets are not execution lanes. If FDG selected
        // a real specialist lane and the downstream executor asks via CORE/DEX/
        // RAYDIUM/etc, keep selected specialist authority and continue to the
        // BUY/finality checks. This fixes false SELECTED_LANE_*_REQUEST_CORE
        // blocks without allowing UNKNOWN/WATCH candidates.
        return selected !in setOf("", "UNKNOWN") && isSourceBucketLane(requested)
    }

    fun lanesCompatibleForTests(selectedLane: String, requestedLane: String): Boolean =
        selectedLaneMatchesRequest(selectedLane, requestedLane)

    // V5.0.7117 — Aate7117CoreAndStandardAreTradingLanesTest reads both halves of
    // the CORE exception: that CORE is executable, and that the exception is
    // exactly one lane wide. The second needs the bucket set itself, because
    // asserting the INTERSECTION is what stops a future edit to either set from
    // silently widening a documented one-lane carve-out.
    fun isRealExecutionLaneForTests7117(lane: String): Boolean = isRealExecutionLane(lane)

    fun sourceBucketLanesForTests7117(): Set<String> = SOURCE_BUCKET_LANES_6871

    /**
     * V5.0.6871 — derived from the one shared set (see SOURCE_BUCKET_LANES_6871).
     * A real execution lane is a non-blank lane that is not a scanner source bucket.
     *
     * V5.0.7117 §CORE_IS_A_TRUNK_AND_A_TRADING_LANE. Operator, twice: "core and
     * standard are trading lanes."
     *
     * "Is this a scanner source bucket?" and "is this a real execution lane?"
     * are the same question for every entry in that set EXCEPT ONE. CORE is
     * genuinely both: it is the trunk that downstream executors request through
     * — which is why isSourceBucketLane must keep forgiving a MOONSHOT-sealed
     * intent requested via CORE, the EXEC_RESTORED_SPECIALIST_VIA_TRUNK_6692
     * path — and it is ALSO a MemeTrader specialist in its own right.
     * MemeOwnershipInvariant6620 says so outright: CORE is in SPECIALIST_LANES,
     * and its comment reads "Note CORE is deliberately NOT in this set [the
     * non-executable observers] — it is itself a MemeTrader specialist per
     * operator directive §11".
     *
     * Deriving BOTH answers from the bucket set made CORE non-executable, and
     * the resolution chain in canOpenExecutablePositionInternal ends with
     * `isRealExecutionLane(lane) -> requestedLane` before falling to "UNKNOWN".
     * So a CORE candidate with no immutable authority, no election receipt and
     * no real state.selectedLane resolved to UNKNOWN and was dropped as
     * CANON_LANE_UNRESOLVED — 452 of them on the operator's 5.0.7115 snapshot,
     * against CORE being the single busiest lane in the book:
     *
     *     CORE  ownerSelected=285  buyIntent=304  ...  exec=0  positionOpened=0
     *           rawSized=18 rawTicket=13 rawExec=2 rawOpen=2   status=EXEC_CHOKED
     *
     * The lane election elects CORE as owner 285 times and the execution gate
     * refuses to believe CORE can own anything. Same class as V5.0.7115: two
     * authorities over one fact, here "is CORE an executable specialist".
     *
     * THE FIX IS DELIBERATELY NOT "REMOVE CORE FROM THE BUCKET SET". That would
     * break the trunk forgiveness in selectedLaneMatchesRequest and
     * resolveSealedIntent6613 and flood the log with the false lane mismatches
     * V5.9.1169 and V5.0.7115 were written to remove. CORE has to be in the
     * bucket set AND be a real execution lane, so the specialist enum — the
     * authority that already owns "which lanes may trade" — answers first.
     *
     * The intersection of SPECIALIST_LANES and SOURCE_BUCKET_LANES_6871 is
     * exactly {CORE}, so this changes the answer for CORE and for nothing else.
     * Aate7117CoreAndStandardAreTradingLanesTest pins that intersection, so a
     * future edit to either set cannot silently widen this exception.
     */
    private fun isRealExecutionLane(lane: String): Boolean {
        val l = canonicalLane(lane)
        if (l.isBlank()) return false
        if (l in com.lifecyclebot.engine.truth.MemeOwnershipInvariant6620.SPECIALIST_LANES) return true
        return l !in SOURCE_BUCKET_LANES_6871
    }

    private fun laneForRelease(selectedLane: String, requestedLane: String): String {
        val selected = canonicalLane(selectedLane)
        return if (isRealExecutionLane(selected)) selected else canonicalLane(requestedLane)
    }

    private fun candidateInvalidReason(
        state: EntryState?,
        selectedLane: String,
        requestedLane: String,
        preFdgVerdict: String,
        hardNoReasons: List<String>,
        candidateVersion: Long,
        currentVersion: Long,
        mode: String = "",
        lastSafetyCheckMs: Long = -1L,
        mint: String = "",
        symbol: String = "",
        currentLiquidityUsd: Double = 0.0,
        currentSafetyTier: String = "UNKNOWN",
    ): Pair<String, String>? {
        val selected = canonicalLane(selectedLane)
        val requested = canonicalLane(requestedLane)
        // V5.0.6496 §4 → V5.0.6497 §3 — RELAXED SNAPSHOT DRIFT CHECK.
        // Tuple now: (primaryLane, safetyAuthorityTier,
        // canonicalOccupancy, resolvedOrderSizeSol). Volatile fields
        // (candidateVersion, preFdgVerdict) refresh rather than reject.
        if (mint.isNotBlank()) {
            val resolvedForDriftCheck = try {
                com.lifecyclebot.engine.truth.SealedOrderSizeAuthority6497.sealedSize(mint) ?: 0.0
            } catch (_: Throwable) { 0.0 }
            val drift = try {
                com.lifecyclebot.engine.truth.ExecutionSnapshotAuthority6496.matchOrDriftReason(
                    mint = mint,
                    primaryLane = selected,
                    safetyAuthorityTier = currentSafetyTier,
                    canonicalOccupancy = "${mode.uppercase()}:$mint",
                    resolvedOrderSizeSol = resolvedForDriftCheck,
                )
            } catch (_: Throwable) { null }
            if (drift != null) {
                return "EXEC_OPEN_DROPPED_SNAPSHOT_DRIFT_6496" to drift
            }
        }
        if (state == null) {
            // V5.0.4003 — SOURCE FIX: final-candidate state can be swept or
            // overwritten between FDG_ALLOW and liveBuy handoff during scanner storms.
            // Runtime 5.0.4002: FDG allow=110, EXEC_GATE allow=586, BUY ok=0,
            // BUY fail=90 with TOKEN_STATE_CHANGED_NO_FINAL_CANDIDATE. That is not
            // market rejection; it is missing transient state after an approved ticket.
            // Restore ONLY when the caller carries a real execution lane, current
            // liquidity is positive, SAFE/CAUTION safety is present, and no true-hard
            // safety reason is present. Missing-state restore has no FDG state to
            // prove provider-blind approval, so UNKNOWN safety remains blocked.
            val restoredHardNoReasons = hardNoReasons.filterNot { hn ->
                ((hn.equals("ZERO_LIQUIDITY", true) || hn.equals("TRUE_ZERO_LIQUIDITY", true) || hn.equals("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP", true)) && currentLiquidityUsd > 0.0) ||
                    (hn.equals("PRE_FDG_SAFETY_CONTEXT_MISSING", true) &&
                        currentSafetyTier.isNotBlank() && !currentSafetyTier.equals("UNKNOWN", true))
            }
            val currentSafetyOk = currentSafetyTier.equals("SAFE", true) || currentSafetyTier.equals("CAUTION", true)
            val liveExecutableContext = mode.equals("LIVE", true) && isRealExecutionLane(selected) &&
                currentLiquidityUsd > 0.0 && currentSafetyOk && restoredHardNoReasons.none { trueHardTicketKill(it) } &&
                preFdgVerdict.uppercase() in setOf("BUY", "PROBE_ONLY", "WATCH", "PROBE")
            if (liveExecutableContext) {
                try {
                    ForensicLogger.lifecycle(
                        "LIVE_RESTORE_MISSING_FINAL_CANDIDATE_SOFT_ALLOW",
                        "mint=${mint.take(10)} symbol=$symbol selected=$selected requested=$requested preFdg=$preFdgVerdict currentVersion=$currentVersion liq=${currentLiquidityUsd.toInt()} safety=$currentSafetyTier reason=state_missing_after_fdg_allow"
                    )
                    PipelineHealthCollector.labelInc("LIVE_RESTORE_MISSING_FINAL_CANDIDATE_SOFT_ALLOW")
                } catch (_: Throwable) {}
                return null
            }
            // V5.0.6499 §5 — SNAPSHOT EXECUTION RACE. If ExecutionSnapshotAuthority6496
            // has a frozen tuple for this mint (primaryLane +
            // safetyAuthorityTier + canonicalOccupancy + resolvedOrderSizeSol
            // sealed at FDG allow), that IS the frozen authoritative state.
            // We do NOT need the transient FDG state row that scanner storms
            // may have swept — the operator's spec: "The execution ticket
            // should freeze mint + candidateVersion + primaryLane +
            // safetyEpoch + decisionEpoch and only revalidate genuinely
            // safety-critical state before commit. A telemetry/style/lane
            // reshuffle must not invalidate an otherwise accepted paper
            // ticket." Missing FDG state row alone is exactly that class
            // of non-safety drift.
            if (mint.isNotBlank() && isRealExecutionLane(selected) &&
                currentLiquidityUsd > 0.0 &&
                (currentSafetyTier.equals("SAFE", true) || currentSafetyTier.equals("CAUTION", true))) {
                val hasFrozenSnap = try {
                    com.lifecyclebot.engine.truth.ExecutionSnapshotAuthority6496
                        .matchOrDriftReason(
                            mint = mint,
                            primaryLane = selected,
                            safetyAuthorityTier = currentSafetyTier,
                            canonicalOccupancy = "${mode.uppercase()}:$mint",
                            resolvedOrderSizeSol = try {
                                com.lifecyclebot.engine.truth.SealedOrderSizeAuthority6497.sealedSize(mint) ?: 0.0
                            } catch (_: Throwable) { 0.0 },
                        ) == null &&
                        try {
                            com.lifecyclebot.engine.truth.SealedOrderSizeAuthority6497.sealedSize(mint) != null
                        } catch (_: Throwable) { false }
                } catch (_: Throwable) { false }
                if (hasFrozenSnap) {
                    // V5.0.6627 §1 EXECUTION_INTENT_LOSS_AT_SOURCE (operator directive
                    // Feb 2026:
                    //   "Frozen snapshot restore MUST restore intentId + FDG seal +
                    //    candidateVersion + ownerLane. If old snapshot cannot provide
                    //    them → state = NEEDS_REVALIDATION → re-enter canonical
                    //    authority/FDG. NOT: executable=true + missing intent."
                    // The frozen-snapshot fast-path used to return null (allow) as
                    // long as ExecutionSnapshotAuthority6496 + SealedOrderSize
                    // matched, regardless of whether the sealed FDG verdict /
                    // executionAction were present. That produced 41× EXEC_STATE_
                    // RESTORED_FROM_FROZEN_SNAPSHOT_6499 == 41× EXEC_OPEN_BLOCKED_
                    // NO_EXECUTION_INTENT_6615 in the V5.0.6626 dump. Refuse the
                    // fast-path unless the sealed snapshot carries an actionable
                    // FDG verdict (BUY / PROBE_ONLY) — that IS the ExecutionIntent
                    // authority proof available in this function's scope
                    // (immutableTicket / ticketAuthority6564 live at the main
                    // callsite, not here).
                    val sealedIntent6627 = try {
                        com.lifecyclebot.engine.truth.ExecutionSnapshotAuthority6496
                            .sealedSnapshot6609(mint)
                    } catch (_: Throwable) { null }
                    val canonicalIntent6695 = try {
                        activeExecutionIntent6519(mode, mint, currentVersion)
                            ?: activeExecutionIntent6519(mode, mint, candidateVersion)
                    } catch (_: Throwable) { null }
                    val snapshotIntentAuthoritative6695 = sealedIntent6627 != null &&
                        sealedIntent6627.fdgVerdict.uppercase() == "BUY" &&
                        sealedIntent6627.executionAction.isNotBlank() &&
                        !sealedIntent6627.executionAction.equals("UNKNOWN", true)
                    val canonicalIntentAuthoritative6695 = canonicalIntent6695 != null &&
                        validSealedDecision6613(canonicalIntent6695)
                    val intentAuthoritative6627 = snapshotIntentAuthoritative6695 || canonicalIntentAuthoritative6695
                    if (canonicalIntentAuthoritative6695 && !snapshotIntentAuthoritative6695) {
                        try {
                            PipelineHealthCollector.labelInc("EXEC_FROZEN_CANONICAL_INTENT_RECOVERED_6695")
                            ForensicLogger.lifecycle(
                                "EXEC_FROZEN_CANONICAL_INTENT_RECOVERED_6695",
                                "mint=${mint.take(10)} lane=$selected candidate=${canonicalIntent6695?.candidateVersion} action=preserve_sealed_fdg_authority",
                            )
                        } catch (_: Throwable) {}
                    }
                    if (!intentAuthoritative6627) {
                        try {
                            PipelineHealthCollector.labelInc(
                                "EXEC_FROZEN_SNAPSHOT_MISSING_INTENT_NEEDS_REVALIDATION_6627",
                            )
                            ForensicLogger.lifecycle(
                                "EXEC_FROZEN_SNAPSHOT_MISSING_INTENT_NEEDS_REVALIDATION_6627",
                                "mint=${mint.take(10)} symbol=$symbol selected=$selected " +
                                    "safety=$currentSafetyTier fdgVerdict=${sealedIntent6627?.fdgVerdict ?: "null"} " +
                                    "executionAction=${sealedIntent6627?.executionAction ?: "null"} " +
                                    "action=drop_and_revalidate",
                            )
                        } catch (_: Throwable) {}
                        // Drop through to the standard "no final candidate"
                        // path so the mint re-enters canonical FDG on the
                        // next scan cycle with fresh authority.
                        return "EXEC_OPEN_DROPPED_TOKEN_STATE_CHANGED" to
                            "FROZEN_SNAPSHOT_NEEDS_REVALIDATION_6627"
                    }
                    try {
                        ForensicLogger.lifecycle(
                            "EXEC_STATE_RESTORED_FROM_FROZEN_SNAPSHOT_6499",
                            "mint=${mint.take(10)} symbol=$symbol selected=$selected safety=$currentSafetyTier liq=${currentLiquidityUsd.toInt()} action=allow_from_snapshot",
                        )
                        PipelineHealthCollector.labelInc("EXEC_STATE_RESTORED_FROM_FROZEN_SNAPSHOT_6499")
                        PipelineHealthCollector.labelInc("EXEC_FROZEN_SNAPSHOT_INTENT_VERIFIED_6627")
                    } catch (_: Throwable) {}
                    return null
                }
            }
            return "EXEC_OPEN_DROPPED_TOKEN_STATE_CHANGED" to "TOKEN_STATE_CHANGED_NO_FINAL_CANDIDATE"
        }
        // V5.9.1559 — live unchoke: stale context hardNos must not survive
        // after the current candidate proves the context is valid. This strips
        // only derived context labels; real rug/fatal hardNo reasons remain.
        val effectiveHardNoReasons = hardNoReasons.filterNot { hn ->
            ((hn.equals("ZERO_LIQUIDITY", true) || hn.equals("TRUE_ZERO_LIQUIDITY", true) || hn.equals("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP", true)) && currentLiquidityUsd > 0.0) ||
                (hn.equals("PRE_FDG_SAFETY_CONTEXT_MISSING", true) &&
                    currentSafetyTier.isNotBlank() && !currentSafetyTier.equals("UNKNOWN", true))
        }
        // V5.9.1320 (Item 6) — lane is resolved upstream (real selected → real requested →
        // UNKNOWN). Reaching here UNKNOWN means NEITHER lane was real: a genuinely unresolved
        // candidate. Surfaced as CANON_LANE_UNRESOLVED, the canonical terminal reason — NOT a
        // post-allow surprise. (Lane defaulting to STANDARD is intentionally NOT done.)
        if (!isRealExecutionLane(selected)) return "EXEC_OPEN_DROPPED_CANON_LANE_UNRESOLVED" to "CANON_LANE_UNRESOLVED_SELECTED_${selected}_REQUEST_${requested}"
        // V5.9.1483 — PROBE_ONLY IS AN APPROVED BUY (single biggest volume choke).
        // The boolean authority (FinalDecisionGate.canExecute(), line ~44) and the
        // internal finality gate (fdgCan path, line ~588) already treat PROBE_ONLY
        // as executable (dust-size approved buy, NOT a veto). But THIS earlier
        // string-equality precheck demanded literal "BUY", so any candidate whose
        // cached preFdgVerdict resolved to PROBE_ONLY (or whose last lane write was
        // PROBE_ONLY) got dropped as PRE_FDG_NOT_BUY — killing the entire V3 EXECUTE
        // path in the live log (CAINYABEL/MUMU: EXECUTE_AGGRESSIVE -> NO_BUY ->
        // no_open_committed_blocked_finality). Accept PROBE_ONLY here so the string
        // gate matches the boolean contract. Real vetoes (NO_BUY/HARD_NO_BUY/WATCH)
        // still drop. -15% floor, FDG hard-veto, and hardNo gating untouched.
        if (preFdgVerdict != "BUY") {
            // V5.9.1496 — FINALITY REASON NORMALIZATION (spec 5.0.3501 §1).
            // In LIVE mode, when the candidate's verdict is NO_BUY *because*
            // safety is stale/missing, report the SAME canonical reason FDG uses
            // (SAFETY_NOT_READY_STALE / _MISSING) instead of the generic
            // PRE_FDG_NOT_BUY, so FDG, EXEC_GATE, and TradeAuth all agree on the
            // final reason. We also signal an immediate safety refresh so the
            // candidate can be re-evaluated on the next tick (deferred, not a
            // silent discard). FDG's veto + the -15% floor are untouched.
            // Only normalize a STALE-SAFETY NO_BUY — never a real hard veto. A
            // HARD_NO_BUY / RUG / rugScore<0 verdict is a genuine block and MUST
            // keep reporting PRE_FDG_NOT_BUY (invariant tests guard this). We also
            // require a REAL positive safety timestamp (lastSafetyCheckMs > 0) that
            // is genuinely past the stale window — a default/unknown -1 is NOT
            // treated as "missing safety" (that would swallow hard vetoes).
            val verdictUpper = preFdgVerdict.uppercase()
            val isStaleEligibleVerdict =
                verdictUpper == "NO_BUY" || verdictUpper == "WATCH" || verdictUpper == "PROBE"
            if (mode.equals("LIVE", true) && isStaleEligibleVerdict && lastSafetyCheckMs > 0L) {
                val safetyStale =
                    (System.currentTimeMillis() - lastSafetyCheckMs) >
                        com.lifecyclebot.engine.sell.LiveBuyAdmissionGate.SAFETY_STALE_MS
                if (safetyStale) {
                    val canon = "SAFETY_NOT_READY_STALE"
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "EXEC_OPEN_DEFERRED_SAFETY_STALE",
                            "mint=${mint.take(10)} symbol=$symbol reason=$canon refreshRequested=true (finality reason normalized to match FDG)",
                        )
                    } catch (_: Throwable) {}
                    // Request an out-of-band safety refresh for this mint so the
                    // next pipeline pass sees fresh safety and can finalize.
                    try { com.lifecyclebot.engine.SafetyRefreshQueue.request(mint) } catch (_: Throwable) {}
                    return "EXEC_OPEN_DEFERRED_$canon" to canon
                }
            }
            val currentStateVersion = state?.candidateVersion == currentVersion && candidateVersion == currentVersion
            // V5.0.3911 — FDG-approved WATCH/PROBE is a stale string verdict, not
            // a terminal live veto, when the boolean FDG authority allowed the same
            // current candidate and live safety/liquidity are resolved. Report 3909
            // still showed FINALITY_BLOCK:WATCH after FDG live allow. The later
            // staleApprovedVerdict branch could not fire because this function returned
            // WATCH first. Keep HARD_NO/true NO_BUY blocked; restore only FDG-approved
            // WATCH/PROBE/PROBE_ONLY/BUY with no hardNo.
            val verdictAllowedByFdg = state?.fdgCan == true && verdictUpper in setOf("BUY", "PROBE_ONLY", "WATCH", "PROBE")
            val latestAllows = (currentStateVersion || mode.equals("LIVE", true)) && verdictAllowedByFdg
            val safetyKnownOk = currentSafetyTier.equals("SAFE", true) || currentSafetyTier.equals("CAUTION", true) ||
                state?.safetyTier.equals("SAFE", true) || state?.safetyTier.equals("CAUTION", true)
            // V5.0.3955 — FDG-approved provider-blind/UNKNOWN safety is a penalty,
            // not a WATCH finality veto, when liquidity is nonzero and hardNo is empty.
            // Confirmed rugs and zero-liquidity still block later in the gate.
            val safetyBlindSoftAllow = mode.equals("LIVE", true) && state?.fdgCan == true && effectiveHardNoReasons.isEmpty()
            val safetyOk = safetyKnownOk || safetyBlindSoftAllow
            // V5.9.1559 — LIVE finality restore must use the CURRENT candidate
            // liquidity, not the stale EntryState liquidity. Operator log showed
            // current liq=$1599 but cached finality liq=0 → preFdg WATCH dropped
            // a lane-approved live candidate.
            val effectiveLiq = maxOf(currentLiquidityUsd, state?.liquidityUsd ?: 0.0)
            // V5.0.3952 — LOW-LIQ WATCH RESTORE ALIGNMENT.
            // Low but nonzero liquidity is a sizing/quote penalty, not an
            // executable-open finality block. Runtime 3951 still showed one
            // FINALITY_BLOCK:WATCH while TokenSafetyChecker correctly emitted
            // LOW_LIQUIDITY_SIZE_REDUCED. Restore the FDG-approved WATCH and let
            // LiveRestoreExecutionPolicy/realisticEntrySize6867 clamp size.
            val liqOk = effectiveLiq > 0.0
            if (mode.equals("LIVE", true) && latestAllows && safetyOk && liqOk && effectiveHardNoReasons.isEmpty()) {
                try {
                    ForensicLogger.lifecycle(
                        "LIVE_RESTORE_STALE_WATCH_SOFT_ALLOW",
                        "mint=${mint.take(10)} symbol=$symbol preFdg=$preFdgVerdict fdgCan=${state?.fdgCan} stateVersion=${state?.candidateVersion} currentVersion=$currentVersion stateLiq=${(state?.liquidityUsd ?: 0.0).toInt()} currentLiq=${currentLiquidityUsd.toInt()} currentSafety=$currentSafetyTier stateSafety=${state?.safetyTier} safetyKnownOk=$safetyKnownOk safetyBlindSoftAllow=$safetyBlindSoftAllow penalty=WATCH_FINALITY_SOFT_ALLOW"
                    )
                } catch (_: Throwable) {}
                return null
            }
            return "EXEC_OPEN_DROPPED_PRE_FDG_NOT_BUY" to preFdgVerdict
        }
        if (effectiveHardNoReasons.isNotEmpty()) return "EXEC_OPEN_DROPPED_HARD_NO_BUY" to effectiveHardNoReasons.joinToString("+")
        if (candidateVersion != currentVersion) {
            // V5.0.4003 — restore approved live handoff across version churn.
            // Historical invariant: EXEC_GATE_ALLOW>0 but EXEC_LIVE_ATTEMPT=0 must
            // not recur from approved candidate-version churn.
            // 5.0.3861 disabled this with literal false/false, which was safe for
            // preventing stale buys but fatal under current scanner churn: tickets age
            // out as STALE_CANDIDATE_VERSION even though the same mint still has an
            // FDG-approved BUY/PROBE, real liquidity, and no true hard safety kill.
            val verdictUpper = preFdgVerdict.uppercase()
            val latestAllows = mode.equals("LIVE", true) && state.fdgCan == true &&
                verdictUpper in setOf("BUY", "PROBE_ONLY", "WATCH", "PROBE")
            val safetyOk = currentSafetyTier.equals("SAFE", true) || currentSafetyTier.equals("CAUTION", true) ||
                state.safetyTier.equals("SAFE", true) || state.safetyTier.equals("CAUTION", true) ||
                (mode.equals("LIVE", true) && state.fdgCan == true && effectiveHardNoReasons.none { trueHardTicketKill(it) })
            val effectiveLiq = maxOf(currentLiquidityUsd, state.liquidityUsd)
            val liqOk = effectiveLiq > 0.0
            if (latestAllows && safetyOk && liqOk && effectiveHardNoReasons.none { trueHardTicketKill(it) }) {
                try {
                    ForensicLogger.lifecycle(
                        "LIVE_RESTORE_STALE_CANDIDATE_SOFT_ALLOW",
                        "mint=${mint.take(10)} symbol=$symbol candidateVersion=$candidateVersion currentVersion=$currentVersion stateVersion=${state.candidateVersion} liq=${effectiveLiq.toInt()} safety=$currentSafetyTier stateSafety=${state.safetyTier} reason=approved_handoff_version_churn"
                    )
                    PipelineHealthCollector.labelInc("LIVE_RESTORE_STALE_CANDIDATE_SOFT_ALLOW")
                } catch (_: Throwable) {}
                return null
            }
            return "EXEC_OPEN_DROPPED_STALE_CANDIDATE" to "STALE_CANDIDATE_VERSION_$candidateVersion"
        }
        return null
    }

    private fun laneKey(mint: String, lane: String): String = mint + ":" + canonicalLane(lane).filter { it.isLetterOrDigit() }
    private const val ALLOWED_ATTEMPT_TTL_MS = 60_000L

    fun resetForTests() {
        try { com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.resetForTest6715() } catch (_: Throwable) {}
        states.clear()
        allowedAttempts.clear()
        executionTickets.clear()
        activeExecutionIntents6519.clear()
        openRequests.clear()
        blockedCooldowns.clear()
        entryAuthority6487.clear()
        primaryLane7189.clear()
        fdgDedupLastMs6743.clear()
        executableBuyClaim6487.clear()
        resealedTickets7488.clear()
    }

    private fun cooldownMsFor(log: String, reason: String): Long {
        val r = reason.uppercase()
        return when {
            log.contains("RUNTIME") || r.contains("CIRCUIT") || r.contains("LOCKDOWN") -> 120_000L
            log.contains("FATAL_V3") || r.contains("EXTREME_RUG") || r.contains("TRUE_ZERO_LIQUIDITY") -> 10 * 60_000L
            r.contains("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP") || r.contains("TOKEN_MAP_PENDING") -> 30_000L
            r.contains("WAIT") -> 60_000L
            r.contains("INSUFFICIENT") -> 30_000L
            r.contains("LOW_LIQUIDITY") || r.contains("LIQUIDITY_BELOW") -> 60_000L
            // V5.0.7219 §A_DEFERRAL_WHOSE_COOLDOWN_OUTLIVES_WHAT_IT_WAITS_FOR
            // IS A BLOCK.
            //
            // 6739 deferred an FDG ALLOW whose execution authority had not yet
            // been sealed, describing it as "soft_defer_await_snapshot_seal"
            // over a window of 0..500ms. It then fell through this table to
            // `else -> 15_000L` — no branch above matches, because the reason
            // carries no WAIT/INSUFFICIENT/LIQUIDITY token and the `log`
            // contains "SEALING_RACE", not "FDG".
            //
            // So a 500ms race installed a FIFTEEN SECOND lockout on
            // (mint, lane): thirty times the window, and the bot loop runs at
            // 6640ms, so the seal lands roughly thirteen cycles before the
            // cooldown lifts. By then the candidate has aged and a new
            // candidateVersion has been minted, which is why the operator's
            // 5.0.7217 snapshot shows FDG_ALLOW_SEALING_RACE_DEFERRED_6739=221
            // — 59% of ALL execution-gate blocks — beside
            // EXEC_RESTORED_TICKET_VERSION_DRIFT_6692=214. Two hundred and
            // twenty-one FDG allows destroyed by the cooldown of the thing that
            // was supposed to let them through.
            //
            // A deferral must come back. Zero cooldown means "re-gate on the
            // next cycle", which at 6640ms is already an order of magnitude
            // longer than the seal takes, and the deferral is separately
            // bounded at the call site so it cannot spin.
            r.contains("SEALING_RACE") -> 0L
            // V5.0.7255 — an expired immutable ticket is terminal for that
            // attempt, not a reason to lock the mint/lane against the fresh
            // candidate that follows it. The ticket is revoked at the call
            // site; re-gate immediately on the next loop.
            log.contains("STALE_TICKET") || r.contains("EXPIRED_TICKET") -> 0L
            // V5.0.7321 — the per-version dedup is already a shadow block; a
            // 15s (mint, lane) cooldown on top also refused the NEXT version.
            r.contains("ONE_EXECUTABLE_BUY_PER_MINT_VERSION") -> 0L
            // V5.0.8963 — report 23 Nov 22:58: a causal REVALIDATE (6715) invalidates the candidate so the next pass decides
            // it again, and then this table locked (mint, lane) for 15 s: COOLDOWN_FEEDBACK_IDENTITY_DRIFT_REVALIDATE_6715=21,
            // the largest drop after a ticket (MOONSHOT 14 tickets -> 0 executions, SHITCOIN 15 -> 3). A revalidation must
            // come back on the next pass, as 7219 / 7255 / 7321 found for their deferrals; the block itself stands.
            r.contains("_REVALIDATE_6715") -> 0L
            log.contains("FDG") -> 30_000L
            else -> 15_000L
        }
    }

    /**
     * V5.0.7219 — deferral attempts per (mint, candidateVersion) for the
     * sealing race, so "wait for the seal" is bounded without being blind.
     * A candidate that never seals raises the invariant rather than deferring
     * for the whole of its life.
     */
    private val sealingRaceDeferrals7219 = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private const val MAX_SEALING_RACE_DEFERRALS_7219 = 3

    fun recentAllowedAttemptId(
        mint: String,
        lane: String,
        mode: String = if (RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE",
    ): String? = recentAllowedTicket7858(mint, mode, canonicalLane(lane))?.attemptId

    fun recentAllowedAttemptIdAnyLane(
        mint: String,
        mode: String = if (RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE",
    ): String? = recentAllowedTicket7858(mint, mode, null)?.attemptId

    private fun recentAllowedTicket7858(mint: String, mode: String, lane: String?): ExecutionIntent? {
        val now = System.currentTimeMillis()
        // Resolve the ticket itself, never a substring of an attempt ID or a
        // mint-only alias that another account can overwrite.
        return executionTickets.values.asSequence()
            .filter { it.mint == mint.trim() && it.mode == mode.uppercase() &&
                (lane == null || it.canonicalLane == lane) && it.fdgAllowed && ticketLive(it, now) }
            .maxByOrNull { it.createdAt }
    }


    private fun staleCutoff() = System.currentTimeMillis() - TTL_MS

    private fun put(mint: String, update: (EntryState?) -> EntryState) {
        try {
            states.entries.removeIf { it.value.updatedAtMs < staleCutoff() }
            states[mint] = update(states[mint])
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.6743 §FDG_PRE_DECISION_DEDUP (operator directive Feb 2026):
     *   > "dedupe a candidate generation BEFORE authoritative FDG
     *   >  rather than after it."
     *
     * 6742 dump: SPECIALIST_ARBITER accepted=1974 dupLane=2834 —
     * every scanner tick that re-hydrated an already-watching mint
     * pushed a fresh FDG evaluation for the SAME (mint, candidateVersion,
     * lane) triple. Only the arbiter's dupLane counter noticed; the
     * expensive V3/FDG/mark/sizing work had already run.
     *
     * Cache keyed by (mint, candidateVersion, lane) → last-decision-ms.
     * If a recordFdg() call arrives inside the dedup window for the
     * same triple, short-circuit BEFORE we do any FDG work. TTL kept
     * short (750ms) so a legitimately new evaluation cycle (>= ~1s
     * apart) always re-runs; scanner storms firing 3-8 hits per second
     * per mint get suppressed. Never applies to different candidate
     * versions or different lanes — genuine parallel-lane submissions
     * still land at the arbiter as designed.
     */
    private data class FdgDedupKey6743(val mint: String, val candidateVersion: Long, val lane: String)
    private val fdgDedupLastMs6743 = ConcurrentHashMap<FdgDedupKey6743, Long>()
    private const val FDG_DEDUP_TTL_MS_6743 = 750L
    private const val FDG_DEDUP_MAX_KEYS_6743 = 4096

    private fun fdgDedupShouldSkip6743(mint: String, candidateVersion: Long, lane: String, resolvedSizeSol: Double): Boolean {
        // V5.0.6745 §DEDUP_ALLOW_SIZING_UPGRADE — a sizing upgrade
        // (resolvedSizeSol > 0) is an intentional second recordFdg
        // call arriving AFTER the sizer resolves a preliminary
        // 0.0-sized intent. Scanner-storm dedup must never block it,
        // otherwise the immutable intent stays pinned at size=0.0
        // (Repair6533ExecutionAuthorityAcceptanceTest G).
        if (resolvedSizeSol.isFinite() && resolvedSizeSol > 0.0) return false
        val key = FdgDedupKey6743(mint, candidateVersion, canonicalLane(lane))
        val now = System.currentTimeMillis()
        val prev = fdgDedupLastMs6743[key]
        if (prev != null && (now - prev) < FDG_DEDUP_TTL_MS_6743) return true
        fdgDedupLastMs6743[key] = now
        if (fdgDedupLastMs6743.size > FDG_DEDUP_MAX_KEYS_6743) {
            // Bounded prune: drop anything older than 2× TTL.
            val cutoff = now - 2L * FDG_DEDUP_TTL_MS_6743
            fdgDedupLastMs6743.entries.removeIf { it.value < cutoff }
        }
        return false
    }

    /**
     * V5.0.7868 — the candidate already has ONE live BUY intent owned by another
     * lane (intents are keyed mode+mint+candidateVersion: one owner per
     * candidate). 5.0.7867 counted every later specialist's FDG BUY on that
     * candidate as FDG_ALLOW_WITHOUT_EXEC_INTENT (=8) and its authorization as
     * TRADE_AUTH_SEAL_FAILED_7835 (=28), although the outcome was a normal
     * ownership decision. That FDG BUY now terminates with a named
     * supersession under its own lane; the orphan alarm stays for the real case
     * (no live intent for the candidate at all).
     */
    internal fun ownerLaneOfLiveIntent7868(mode: String, mint: String, candidateVersion: Long, lane: String): String? {
        if (candidateVersion <= 0L) return null
        val owner = activeExecutionIntent6519(mode, mint, candidateVersion) ?: return null
        if (!owner.fdgAllowed || owner.fdgVerdict != "BUY" || owner.hardNoReasons.isNotEmpty()) return null
        return canonicalLane(owner.canonicalLane).takeIf { it.isNotBlank() && it != canonicalLane(lane) }
    }

    /**
     * V5.0.7871 — the immutable intent FDG already sealed for this exact
     * candidate and lane, consumed instead of re-sealed. 5.0.7868 read
     * TRADE_AUTH_SEAL_FAILED_7835=20 (MOONSHOT 13, BLUECHIP 7): TradeAuthorizer
     * re-ran the seal and required the fresh intent's size to equal FDG's to
     * 1e-9, so a live intent sealed for the same candidate at a smaller size
     * (a later FDG pass re-sized against the reserved wallet) failed both
     * attempts. Reuse requires the same mode/mint/version/lane, a live ticket,
     * BUY with no hard-no (also on the latest state), and a sealed size no
     * larger than FDG's.
     */
    internal fun reuseSealedIntent7871(mode: String, mint: String, candidateVersion: Long, lane: String, maxSizeSol: Double): ExecutionIntent? {
        if (candidateVersion <= 0L) return null
        val st = states[mint]
        if (st?.candidateVersion == candidateVersion &&
            (st.preFdgVerdict.equals("HARD_NO_BUY", true) || st.hardNoReasons.isNotEmpty())) return null
        val intent = activeExecutionIntent6519(mode, mint, candidateVersion)?.takeIf {
            canonicalLane(it.canonicalLane) == canonicalLane(lane) && it.mode.equals(mode, true) &&
                it.fdgAllowed && it.fdgVerdict == "BUY" && it.hardNoReasons.isEmpty() &&
                it.resolvedSize > 0.0 && it.resolvedSize <= maxSizeSol + 1e-9
        } ?: return null
        try {
            if (!mirrorExistingTicket7807(intent)) {
                ToolkitSignalSheet.recordDeskStage(canonicalLane(intent.canonicalLane.ifBlank { lane }), "TICKET", intent.attemptId)
            }
            PipelineHealthCollector.labelInc("SPECIALIST_FDG_SEAL_REUSED_7871")
        } catch (_: Throwable) {}
        return intent
    }

    private fun noteFdgAllowWithoutOwnIntent7868(mode: String, mint: String, symbol: String, lane: String, candidateVersion: Long) {
        val owner = try { ownerLaneOfLiveIntent7868(mode, mint, candidateVersion, lane) } catch (_: Throwable) { null }
        try {
            if (owner != null) {
                PipelineHealthCollector.labelInc("FDG_ALLOW_SUPERSEDED_BY_OWNER_LANE_7868")
                ToolkitSignalSheet.recordPreSizeRefusal7809(canonicalLane(lane), "OWNED_BY_${owner}_7868")
                ForensicLogger.lifecycle(
                    "FDG_ALLOW_SUPERSEDED_BY_OWNER_LANE_7868",
                    "mint=${mint.take(10)} symbol=$symbol lane=$lane owner=$owner version=$candidateVersion action=named_terminal_one_owner",
                )
            } else {
                PipelineHealthCollector.labelInc("FDG_ALLOW_WITHOUT_EXEC_INTENT")
                ForensicLogger.lifecycle("FDG_ALLOW_WITHOUT_EXEC_INTENT", "mint=${mint.take(10)} symbol=$symbol lane=$lane version=$candidateVersion action=explicit_reject")
            }
        } catch (_: Throwable) {}
    }

    fun recordFdgAndGetIntent6533(
        mint: String, symbol: String, lane: String, canExecute: Boolean, reason: String?,
        signal: String = "BUY", rugScore: Int = -1, safetyTier: String = "UNKNOWN",
        liquidityUsd: Double = 0.0, hardNoReasons: List<String> = emptyList(),
        preFdgVerdict: String = if (canExecute) "BUY" else "NO_BUY",
        candidateVersion: Long = LaneExecutionCoordinator.candidateVersionFor(mint), entryScore: Int = -1,
        tokenMapRouteStatus: String = "", tokenMapHydrationComplete: Boolean = false,
        tokenMapExpectedOut: Double = 0.0, tokenMapProviderAttempts: Int = 0,
        requiresSolanaTokenMap: Boolean = true,
        allowTrunkExecutionHandoff6533: Boolean = false,
        resolvedSizeSol6558: Double = 0.0,
        authoritativeFdgDecision7858: FinalDecisionGate.FinalDecision? = null,
    ): ExecutionIntent? {
        recordFdg(mint, symbol, lane, canExecute, reason, signal, rugScore, safetyTier, liquidityUsd,
            hardNoReasons, preFdgVerdict, candidateVersion, entryScore, tokenMapRouteStatus,
            tokenMapHydrationComplete, tokenMapExpectedOut, tokenMapProviderAttempts, requiresSolanaTokenMap,
            allowTrunkExecutionHandoff6533,
            resolvedSizeSol6558, authoritativeFdgDecision7858)
        val mode = if (RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE"

        // V5.0.7433 — the post-record canonical state is authoritative for
        // generated hard-no reasons (token-map pending/true-zero, RC=0, etc).
        // A previously sealed same-version BUY must be revoked immediately;
        // otherwise recordFdgAndGetIntent could simply retrieve that stale
        // intent even though recordFdg just resolved HARD_NO_BUY.
        val postFdg7433 = states[mint]
        val hardNoAfterRecord7433 = postFdg7433?.candidateVersion == candidateVersion &&
            (postFdg7433.preFdgVerdict.equals("HARD_NO_BUY", true) ||
                postFdg7433.hardNoReasons.isNotEmpty())
        if (hardNoAfterRecord7433) {
            activeExecutionIntents6519.remove(intentKey6519(mode, mint, candidateVersion))?.let { stale ->
                executionTickets.remove(stale.attemptId, stale)
                allowedAttempts.entries.removeIf { it.value.first == stale.attemptId }
            }
            try {
                PipelineHealthCollector.labelInc("HARD_NO_REVOKED_SEALED_BUY_7433")
                ForensicLogger.lifecycle(
                    "HARD_NO_REVOKED_SEALED_BUY_7433",
                    "mint=${mint.take(10)} lane=${canonicalLane(lane)} version=$candidateVersion hardNo=${postFdg7433?.hardNoReasons?.joinToString("|").orEmpty()} action=no_exec_intent",
                )
            } catch (_: Throwable) {}
            SealMiss8418.note8418(mint, candidateVersion, lane, "HARD_NO_" + (postFdg7433?.hardNoReasons?.firstOrNull() ?: postFdg7433?.preFdgVerdict.orEmpty()))  // V5.0.8418
            return null
        }
        if (!canExecute) return null
        // The recordFdg compatibility block also projects optional policy and
        // identity telemetry. None of those secondary stores may erase the
        // mandatory immutable intent if they throw under runtime contention.
        // V5.0.7321 — a fresh FDG allow never inherits an expired intent.
        val intent = activeExecutionIntent6519(mode, mint, candidateVersion)?.takeIf {
            it.candidateVersion == candidateVersion && canonicalLane(it.canonicalLane) == canonicalLane(lane) &&
                it.fdgAllowed && it.fdgVerdict == "BUY" && it.hardNoReasons.isEmpty()
        }
        if (intent == null) noteFdgAllowWithoutOwnIntent7868(mode, mint, symbol, lane, candidateVersion)
        if (intent == null) SealMiss8418.note8418(mint, candidateVersion, lane, sealMissAfterRecord8418(mode, mint, candidateVersion, lane))  // V5.0.8418
        else SealMiss8418.clear8418(mint, candidateVersion, lane)
        // V5.0.7807 — was recordDeskStage(lane, ...) with the RAW requested lane,
        // so an alias (DIP, SNIPER, MANIP, CASH_GEN, ...) put TICKET in a funnel
        // lane the intent's EXEC/OPEN never reach. Stamp on the intent's own
        // canonical lane, with the predecessor facts the intent actually carries.
        if (intent != null) try {
            if (!mirrorExistingTicket7807(intent)) {
                ToolkitSignalSheet.recordDeskStage(canonicalLane(intent.canonicalLane.ifBlank { lane }), "TICKET", intent.attemptId)
            }
        } catch (_: Throwable) {}
        return intent
    }

    /**
     * V5.0.8418 — why recordFdgAndGetIntent6533 found no intent of its own after recording an executable FDG BUY
     * (SealMiss8418): the stored verdict for this version belongs to another lane or is not a BUY, the stored state is
     * another version, or no live intent was published (expired / publish failed).
     */
    private fun sealMissAfterRecord8418(mode: String, mint: String, candidateVersion: Long, lane: String): String {
        val st = states[mint] ?: return "NO_STATE_AFTER_RECORD"
        if (st.candidateVersion != candidateVersion) return "STATE_OTHER_VERSION"
        if (canonicalLane(st.selectedLane) != canonicalLane(lane)) return "VERDICT_KEPT_BY_" + canonicalLane(st.selectedLane)
        if (st.preFdgVerdict != "BUY") return "STATE_VERDICT_" + st.preFdgVerdict
        if (st.hardNoReasons.isNotEmpty()) return "STATE_HARD_NO_" + st.hardNoReasons.first()
        val any = activeExecutionIntents6519[intentKey6519(mode, mint, candidateVersion)]
        return when {
            any == null -> "INTENT_NOT_PUBLISHED"
            canonicalLane(any.canonicalLane) != canonicalLane(lane) -> "INTENT_OWNED_BY_" + canonicalLane(any.canonicalLane)
            !ticketLive(any) -> "INTENT_EXPIRED"
            else -> "INTENT_NOT_BUY_" + any.fdgVerdict
        }
    }

    fun recordV3(
        mint: String,
        symbol: String,
        decision: String,
        fatalReason: String? = null,
        decisionBand: String = decision,
        rugScore: Int = -1,
        safetyTier: String = "UNKNOWN",
    ) {
        put(mint) { old ->
            (old ?: EntryState(mint = mint, symbol = symbol)).copy(
                symbol = symbol,
                v3Decision = decision,
                v3FatalReason = fatalReason,
                decisionBand = decisionBand,
                rugScore = if (rugScore >= 0) rugScore else old?.rugScore ?: -1,
                // V5.9.1559 — do not let a V3 call with default UNKNOWN erase
                // live safety context written by FDG/safety. This exact overwrite
                // produced EXEC_GATE safetyTier=UNKNOWN after SAFETY_WRITE SAFE.
                safetyTier = if (safetyTier.isNotBlank() && !safetyTier.equals("UNKNOWN", true)) safetyTier else old?.safetyTier ?: "UNKNOWN",
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun recordFdg(
        mint: String,
        symbol: String,
        lane: String,
        canExecute: Boolean,
        reason: String?,
        signal: String = "BUY",
        rugScore: Int = -1,
        safetyTier: String = "UNKNOWN",
        liquidityUsd: Double = 0.0,
        hardNoReasons: List<String> = emptyList(),
        preFdgVerdict: String = if (canExecute) "BUY" else "NO_BUY",
        candidateVersion: Long = LaneExecutionCoordinator.candidateVersionFor(mint),
        entryScore: Int = -1,  // V5.9.1373 — drives SHADOW_TRAIN_ONLY gate
        tokenMapRouteStatus: String = "",
        tokenMapHydrationComplete: Boolean = false,
        tokenMapExpectedOut: Double = 0.0,
        tokenMapProviderAttempts: Int = 0,
        requiresSolanaTokenMap: Boolean = true,
        allowTrunkExecutionHandoff6533: Boolean = false,
        resolvedSizeSol6558: Double = 0.0,
        authoritativeFdgDecision7858: FinalDecisionGate.FinalDecision? = null,
    ) {
        val paperRuntime = try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false }
        // V5.0.6743 §FDG_PRE_DECISION_DEDUP — skip repeat evaluations
        // for the same (mint, candidateVersion, lane) within the dedup
        // TTL. Runs BEFORE any FDG work so scanner-storm hydrations
        // don't burn V3/FDG cycles on redundant proposals.
        if (fdgDedupShouldSkip6743(mint, candidateVersion, lane, resolvedSizeSol6558)) {
            try {
                PipelineHealthCollector.labelInc("FDG_PRE_DECISION_DEDUP_SKIP_6743")
                PipelineHealthCollector.labelInc("FDG_PRE_DECISION_DEDUP_SKIP_6743_${canonicalLane(lane).uppercase()}")
            } catch (_: Throwable) {}
            SealMiss8418.note8418(mint, candidateVersion, lane, "FDG_DEDUP_SKIP_6743")  // V5.0.8418
            return
        }
        if (isShadowReadOnlyLane6487(lane) && !allowTrunkExecutionHandoff6533) {
            try {
                PipelineHealthCollector.labelInc("SHADOW_LANE_FDG_SUPPRESSED_6487_${lane.uppercase()}")
                ForensicLogger.lifecycle("SHADOW_LANE_FDG_SUPPRESSED_6487", "mint=${mint.take(10)} symbol=$symbol lane=${lane.uppercase()} version=$candidateVersion action=score_report_learn_only")
            } catch (_: Throwable) {}
            SealMiss8418.note8418(mint, candidateVersion, lane, "SHADOW_LANE_6487")  // V5.0.8418
            return
        }
        val preEntry6487 = entryAuthority6487[authorityKey6487(mint, candidateVersion)]
        val exactFdgBuy7858 = authoritativeFdgDecision7858?.let { decision ->
            SpecialistPreauthSeal7834.refusal(decision, mint, lane, paperRuntime) == null &&
                decision.candidateVersion7835 == candidateVersion &&
                kotlin.math.abs(decision.sizeSol - resolvedSizeSol6558) <= 1e-9
        } == true
        val advisoryPreEntry7858 = exactFdgBuy7858 && preEntry6487?.verdict in setOf(
            com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.DENY_LOSING_STREAK,
            com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.DENY_COOLDOWN,
            com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.DENY_LEARNED_NEGATIVE_6846,
        )
        if (advisoryPreEntry7858) try {
            PipelineHealthCollector.labelInc("PREFDG_OPINION_SUPERSEDED_BY_EXACT_FDG_7858")
        } catch (_: Throwable) {}
        if (!advisoryPreEntry7858 && preEntry6487 != null && preEntry6487.verdict !in setOf(
                com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.ALLOW,
                com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.ALLOW_PROBE,
            )) {
            try {
                PipelineHealthCollector.labelInc("FDG_SUPPRESSED_ENTRY_AUTHORITY_6487")
                ForensicLogger.lifecycle("FDG_SUPPRESSED_ENTRY_AUTHORITY_6487", "mint=${mint.take(10)} symbol=$symbol lane=${lane.uppercase()} version=$candidateVersion verdict=${preEntry6487.verdict} reason=${preEntry6487.reason}")
            } catch (_: Throwable) {}
            SealMiss8418.note8418(mint, candidateVersion, lane, "ENTRY_AUTHORITY_" + preEntry6487.verdict.name)  // V5.0.8418
            return
        }
        // V5.0.7731 — every distinct verdict that reaches here is observed for
        // its forward return (ForwardReturnLabeler7731), admitted or refused.
        // Reads the loop's own token state; no provider call, no capital.
        try {
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.observe(
                mint, lane, canExecute && hardNoReasons.isEmpty(), reason ?: preFdgVerdict,
                score = entryScore,
                incumbent8506 = if (!paperRuntime && authoritativeFdgDecision7858?.canExecute() == true &&
                    canExecute && hardNoReasons.isEmpty() && authoritativeFdgDecision7858.nativeSelection8506) true else null,
            )
        } catch (_: Throwable) {}
        val tokenRouteUpper = tokenMapRouteStatus.uppercase()
        val tokenMapExecutable = tokenRouteUpper == "PUMPFUN_BONDING_CURVE_EXECUTABLE" || tokenRouteUpper == "DEX_ROUTABLE"
        val tokenMapNoRoute = tokenRouteUpper in setOf("NO_ROUTE", "TRUE_ZERO_LIQUIDITY")
        val tokenMapTrueZero = tokenMapHydrationComplete && tokenMapNoRoute && tokenMapExpectedOut <= 0.0 && tokenMapProviderAttempts >= 2
        val finalHardNo = hardNoReasons.toMutableList().apply {
            if (requiresSolanaTokenMap && liquidityUsd <= 0.0 && tokenMapTrueZero) add("TRUE_ZERO_LIQUIDITY")
            if (requiresSolanaTokenMap && liquidityUsd <= 0.0 && !tokenMapTrueZero && !tokenMapExecutable) add("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP")
            if (!requiresSolanaTokenMap) removeAll { it.equals("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP", true) }
            // V5.0.3915 — hard-block residue purge. FDG/ticket hardNo may only
            // encode mechanical impossibility / confirmed rug. Missing safety, pending
            // RC, low-but-nonzero RC, LP/mint/dev/holder warnings are penalty/size
            // clamps downstream, not pre-submit finality killers.
            if (rugScore == 0) add("RC_SCORE_0")
        }.distinct()
        // V5.9.1545 — STALE-VERDICT LEAK ROOT FIX (re-surfaced choke).
        // The snapshot showed candidates with FDG_ALLOW=PROBE_ONLY (canExecute=true)
        // being WRITTEN to state as WATCH, then read back by candidateInvalidReason
        // and DROPPED as EXEC_OPEN_DROPPED_PRE_FDG_NOT_BUY (preFdg=WATCH). Cause:
        // this when() only recognised literal signal=="BUY"/"EXECUTE" as executable.
        // A PROBE_ONLY approval (canExecute=true, but signal not literally "BUY")
        // fell through to the else->"WATCH" branch — overwriting an APPROVED dust-buy
        // with a hard-drop verdict. That directly contradicts canExecute() (FDG line
        // ~44) and the V5.9.1483 string-gate fix, both of which treat PROBE_ONLY as
        // executable. FIX: if FDG says canExecute (no hard-no), the state verdict is
        // EXECUTABLE — preserve an explicit PROBE_ONLY (so the dust-size path stays
        // intact) and otherwise BUY. Never downgrade an approved candidate to WATCH.
        val incomingProbe = preFdgVerdict.equals("PROBE_ONLY", true) ||
                            (reason?.equals("PROBE_ONLY", true) == true)
        val finalVerdict = when {
            finalHardNo.isNotEmpty() -> "HARD_NO_BUY"
            !canExecute -> preFdgVerdict.takeIf { it != "BUY" } ?: "NO_BUY"
            incomingProbe -> "PROBE_ONLY"   // approved dust-buy — must NOT become WATCH
            preFdgVerdict.equals("BUY", true) -> "BUY" // sealed FDG action outranks diagnostic raw signal
            signal.equals("BUY", true) || signal.equals("EXECUTE", true) -> "BUY"
            // canExecute=true with no hard-no is an APPROVAL regardless of the raw
            // signal label — treat as executable PROBE_ONLY rather than WATCH-dropping it.
            else -> "PROBE_ONLY"
        }
        if (canExecute && finalHardNo.isEmpty() && finalVerdict == "BUY") {
            try {
                val laneUpper6641 = canonicalLane(lane)
                val priority6641 = listOf(
                    "PROJECT_SNIPER", "MOONSHOT", "EXPRESS", "MANIPULATED", "DIP_HUNTER",
                    "SHITCOIN", "QUALITY", "BLUECHIP", "CORE", "CYCLIC", "TREASURY", "CASHGEN",
                ).indexOf(laneUpper6641).let { if (it >= 0) it else 99 }
                com.lifecyclebot.engine.truth.SpecialistProposalArbiter6629.submitProposal6629(
                    com.lifecyclebot.engine.truth.SpecialistProposalArbiter6629.Proposal6629(
                        mint = mint, candidateVersion = candidateVersion, lane = laneUpper6641,
                        score = entryScore.coerceAtLeast(0).toDouble(),
                        confidence = (entryScore.coerceIn(0, 100) / 100.0),
                        lanePriority = priority6641, reason = reason.orEmpty(),
                    )
                )
            } catch (_: Throwable) {}
        }
        val winningState6512 = synchronized(fdgElectionLocks6512.computeIfAbsent(mint) { Any() }) {
            var resolvedWinner6512: EntryState? = null
            put(mint) { old ->
            // V5.9.1545 — VERDICT PRECEDENCE (multi-lane last-write-wins clobber fix).
            // A single candidate (e.g. KNECKS) is evaluated across many lanes in one
            // tick; each lane calls this writer. Plain last-write-wins meant a later
            // lane resolving WATCH/NO_BUY could OVERWRITE an earlier lane's approved
            // BUY/PROBE_ONLY for the SAME candidateVersion, then the finality gate read
            // that stale WATCH and dropped the token. Rank verdicts and only let a
            // verdict overwrite when it is >= the stored one (within the same version);
            // a newer candidateVersion always wins (genuinely fresh evaluation).
            // V5.0.7433 — HARD_NO is factual impossibility/safety authority,
            // not a weaker opinion than BUY. Pre-7433 a same-version synthetic
            // BUY could outrank a later LIQUIDITY_UNKNOWN/TRUE_ZERO hard-no and
            // survive into an immutable execution intent.
            fun rank(v: String?): Int = when (v?.uppercase()) {
                "HARD_NO_BUY" -> 4
                "BUY" -> 3
                "PROBE_ONLY" -> 2
                "WATCH", "PROBE" -> 1
                "NO_BUY" -> 0
                else -> 1
            }
            val sameVersion = old != null && old.candidateVersion == candidateVersion
            // V5.0.6910 §LANE_OWNERSHIP_IS_NOT_THE_VERDICT.
            //
            // OPERATOR DIAGNOSIS (5.0.6908), GREG trace, same mint, same version:
            //
            //   selected lane = STANDARD ... preFdg=WATCH
            //   frozen snapshot has no valid intent ... execution dropped
            //   then: lane = PROJECT_SNIPER ... FDG_ALLOW ... preFdg=BUY
            //
            //   EXEC_OPEN_DROPPED_PRE_FDG_NOT_BUY: 50
            //   EXEC_FROZEN_SNAPSHOT_MISSING_INTENT_NEEDS_REVALIDATION: 90
            //
            //   > "the pipeline is still briefly constructing a STANDARD
            //   >  execution candidate before the actual specialist authority
            //   >  resolves to PROJECT_SNIPER."
            //
            // The V5.9.1545 precedence above ranks the VERDICT correctly, but
            // `selectedLane` was carried as a passenger on that same decision —
            // one boolean deciding two independent facts. That matters because
            // `selectedLane` is what reaches ExecutionDecisionSnapshot6510 as
            // `executionLane` (see `winner.selectedLane` below), and
            // LaneExecutionCoordinator.sealedFdgOwnerLane6679 REFUSES to accept
            // STANDARD / V3_CORE / SHADOW / UNKNOWN as an execution owner:
            //
            //   ?.takeIf { it !in setOf("UNKNOWN", "STANDARD", "V3_CORE", "SHADOW") }
            //
            // So when a placeholder lane wrote the surviving verdict, the sealed
            // owner resolved to NULL — and canRequestExecution then fell through
            // to its "pre-FDG compatibility" branch, which elects the FIRST
            // CALLER. A STANDARD-first BUY therefore did not merely lose its own
            // claim: it destroyed sealed ownership for that whole candidate
            // version and silently revoked the 6679 guarantee its own log line
            // states outright ("caller_order_has_no_authority").
            //
            // Split the two facts. Ownership is ranked by whether the lane can
            // own execution at all, asking LaneExecutionCoordinator's own
            // predicate rather than re-listing the labels here — a second copy
            // of that set is precisely how a writer and its gate come to
            // disagree about the same word. The verdict keeps its existing
            // precedence untouched, so an approval is never downgraded.
            //
            // Behavioural delta is deliberately narrow: a real specialist lane
            // now takes `selectedLane` from a placeholder lane. Two real lanes
            // resolve exactly as before, two placeholders resolve exactly as
            // before, and no verdict changes in any case. Nothing is disabled
            // and no lane is preferred over another real lane — this only stops
            // a non-owner from occupying the owner field.
            //
            // Deliberately NOT done via SpecialistProposalArbiter6629.elect6629:
            // that object's header forbids it ("MUST NOT become a second
            // post-FDG execution authority", uncalled by production since
            // V5.0.6653/6679). Ownership stays where 6679 put it.
            // V5.0.7189 §THE_SPECIALIST_THAT_OWNED_THE_CANDIDATE_LOST_IT_TO_WHOEVER_RAN_FIRST.
            //
            // Operator: "fix blue chip." BLUECHIP on the 5.0.7186 run:
            //
            //   buyIntent=162  ownerSelected=21  markReady=2  sized=0  ticket=0
            //   status=SIZING_CHOKED   markReject=0   sizeReject=0
            //
            // Nothing was REJECTED — 141 of 162 intents lost the ELECTION and
            // therefore never reached a mark, a size or a ticket at all.
            // TradeAuthorizer stamps BUY_INTENT on entry and runs the election
            // ten lines later, so that inversion is the literal stamp order.
            // Its own log says who took them:
            //
            //   LANE_ELECTION_BOUND_TO_SEALED_FDG_6679 caller=BLUECHIP
            //       sealedOwner=QUALITY action=caller_order_has_no_authority
            //
            // The action string is the contradiction. Caller order was the ONLY
            // thing deciding it: ownerRank6910 was binary, so two real lanes
            // tied and the `keepOld` branch below handed the candidate to
            // whichever lane sealed first. QUALITY runs as a non-primary rescue
            // lane earlier in the cycle than the primary authorize path, so it
            // sealed first and BLUECHIP-primary candidates became QUALITY's.
            //
            // A third tier fixes it: the lane the cycle already elected as this
            // candidate's PRIMARY outranks a non-primary lane that merely got
            // there first. This is not a preference between lanes — it is the
            // routing decision the cycle already made, being honoured instead of
            // raced. The 6910 comment above reserves exactly this seat ("this
            // only stops a non-owner from occupying the owner field").
            //
            // Conservative by construction: when the primary is unknown (blank)
            // both lanes score 1 exactly as before, so behaviour is unchanged
            // for every candidate whose primary was never recorded. Only a
            // KNOWN primary can outrank.
            val primaryForCandidate7189 = try {
                primaryLane7189[authorityKey6487(mint, candidateVersion)].orEmpty()
            } catch (_: Throwable) { "" }
            fun ownerRank6910(l: String?): Int {
                val canon = try { canonicalLane(l ?: "") } catch (_: Throwable) { "" }
                val ok = try {
                    com.lifecyclebot.engine.LaneExecutionCoordinator.laneCanOwnExecution6910(canon)
                } catch (_: Throwable) { false }
                if (!ok) return 0
                val isPrimary7189 = primaryForCandidate7189.isNotBlank() &&
                    canon.equals(primaryForCandidate7189, true)
                return if (isPrimary7189) 2 else 1
            }
            val incomingLane6910 = lane.uppercase()
            val oldLaneRank6910 = ownerRank6910(old?.selectedLane)
            val newLaneRank6910 = ownerRank6910(incomingLane6910)
            // V5.0.8169 — one candidate version keeps one elected BUY lane: an equal-or-weaker verdict from
            // the same lane OR from a lane that does not outrank the stored owner (BUY after BUY, WATCH after BUY)
            // neither re-elects nor downgrades the stored verdict. A lane that OUTRANKS the stored owner (a real
            // owner over a placeholder, the cycle's primary over a rescue) keeps its own verdict, so a placeholder's
            // BUY is never carried onto a specialist that said WATCH.
            val keepOld = sameVersion &&
                !finalVerdict.equals("HARD_NO_BUY", true) &&
                rank(old?.preFdgVerdict) >= rank(finalVerdict) &&
                (canonicalLane(old?.selectedLane.orEmpty()) == canonicalLane(lane) || newLaneRank6910 <= oldLaneRank6910)
            val effectiveVerdict = if (keepOld) old!!.preFdgVerdict else finalVerdict
            val effectiveCan = if (keepOld) old!!.fdgCan else canExecute
            val effectiveLane6910 = when {
                !sameVersion -> incomingLane6910
                newLaneRank6910 > oldLaneRank6910 -> incomingLane6910
                newLaneRank6910 < oldLaneRank6910 -> old?.selectedLane ?: incomingLane6910
                // Equal ownership rank — preserve the pre-6910 verdict-driven choice.
                keepOld -> old?.selectedLane ?: "UNKNOWN"
                else -> incomingLane6910
            }
            if (sameVersion && newLaneRank6910 > oldLaneRank6910) {
                try {
                    PipelineHealthCollector.labelInc("LANE_OWNER_RECLAIMED_FROM_PLACEHOLDER_6910")
                    ForensicLogger.lifecycle(
                        "LANE_OWNER_RECLAIMED_FROM_PLACEHOLDER_6910",
                        "mint=${mint.take(10)} version=$candidateVersion " +
                            "placeholder=${old?.selectedLane} owner=$incomingLane6910 " +
                            "oldVerdict=${old?.preFdgVerdict} newVerdict=$finalVerdict " +
                            "action=sealed_owner_would_have_been_null",
                    )
                } catch (_: Throwable) {}
            }
            (old ?: EntryState(mint = mint, symbol = symbol)).copy(
                symbol = if (keepOld) old?.symbol ?: symbol else symbol,
                fdgCan = effectiveCan,
                fdgReason = if (keepOld) old?.fdgReason else reason,
                signal = if (keepOld) old?.signal ?: "UNKNOWN" else signal.ifBlank { "UNKNOWN" },
                decisionBand = if (keepOld) old?.decisionBand ?: effectiveVerdict else if (effectiveVerdict == "BUY") "BUY" else effectiveVerdict,
                // V5.0.6910 — ownership-ranked, no longer a passenger on the verdict.
                selectedLane = effectiveLane6910,
                preFdgVerdict = effectiveVerdict,
                hardNoReasons = if (keepOld) (old?.hardNoReasons ?: finalHardNo) else finalHardNo,
                candidateVersion = if (keepOld) old?.candidateVersion ?: candidateVersion else candidateVersion,
                // V5.0.7276 — first allow time for this version; kept across
                // same-version re-records, reset when the version changes or the
                // verdict stops being an allow.
                fdgAllowedAtMs7276 = when {
                    effectiveCan != true -> 0L
                    sameVersion && old?.fdgCan == true && (old.fdgAllowedAtMs7276) > 0L -> old.fdgAllowedAtMs7276
                    else -> System.currentTimeMillis()
                },
                entryScore = if (entryScore >= 0) entryScore else old?.entryScore ?: -1,
                liquidityUsd = if (liquidityUsd > 0.0) liquidityUsd else old?.liquidityUsd ?: 0.0,
                tokenMapRouteStatus = tokenMapRouteStatus.ifBlank { old?.tokenMapRouteStatus ?: "LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP" },
                tokenMapHydrationComplete = tokenMapHydrationComplete || old?.tokenMapHydrationComplete == true,
                tokenMapExpectedOut = if (tokenMapExpectedOut > 0.0) tokenMapExpectedOut else old?.tokenMapExpectedOut ?: 0.0,
                tokenMapProviderAttempts = if (tokenMapProviderAttempts > 0) tokenMapProviderAttempts else old?.tokenMapProviderAttempts ?: 0,
                requiresSolanaTokenMap = requiresSolanaTokenMap,
                rugScore = if (rugScore >= 0) rugScore else old?.rugScore ?: -1,
                safetyTier = if (safetyTier.isNotBlank() && !safetyTier.equals("UNKNOWN", true)) safetyTier else old?.safetyTier ?: "UNKNOWN",
                updatedAtMs = System.currentTimeMillis(),
            ).also { resolvedWinner6512 = it }
        }
            val winner = resolvedWinner6512
            if (winner?.fdgCan == true && winner.hardNoReasons.isEmpty() && winner.preFdgVerdict == "BUY") {
                try {
                    // V5.0.6613a — canonical decision snapshot/intent MUST publish before
                    // projection-side TradeIdentity mutation. A malformed/restored identity
                    // must not throw inside this broad compatibility block and erase an FDG BUY.
                    //
                    // V5.0.7096 §FDG_SEAL_ATOMICITY — 6613a got the ORDER right and the
                    // ISOLATION wrong. Snapshot record, intent publish, identity projection
                    // and fabric record all sat inside ONE `catch (_: Throwable) {}`. The
                    // FDG approval (`fdgCan = true`) is written to `state` by the `put`
                    // block ABOVE, inside the election lock, and is already durable by the
                    // time we get here. So a throw in the FIRST step silently skipped the
                    // SECOND — leaving an approved candidate with no sealed authority at
                    // all. ExecutableOpenGate's own invariant then reads exactly that
                    // shape (fdgCan=true, no ticket, no snapshot) and reports
                    // AUTHORITY_INVARIANT_FAILURE / FDG_ALLOW_WITHOUT_EXEC_INTENT — the
                    // 5.0.7091 device snapshot shows 69 and 33 of those against 0 in
                    // 5.0.7088, which is when volume came back and this path started
                    // running at all. Each seal step is now independently guarded and
                    // independently counted, so a failure in one can never consume the
                    // others and can never again be invisible.
                    try {
                        com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510.record(
                            com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot(
                                mint = mint, candidateVersion = winner.candidateVersion,
                                verdict = winner.preFdgVerdict, executionLane = winner.selectedLane,
                                score = winner.entryScore.toDouble(), generatedAtMs = System.currentTimeMillis(),
                                authoritativeSignal = "BUY", safetyVerdict = winner.safetyTier,
                                resolvedSizeSol = resolvedSizeSol6558,
                            )
                        )
                    } catch (t: Throwable) {
                        try {
                            PipelineHealthCollector.labelInc("FDG_SEAL_SNAPSHOT_FAILED_7096")
                            ForensicLogger.lifecycle(
                                "FDG_SEAL_SNAPSHOT_FAILED_7096",
                                "mint=${mint.take(10)} symbol=$symbol lane=${winner.selectedLane} version=${winner.candidateVersion} verdict=${winner.preFdgVerdict} err=${t.javaClass.simpleName} action=continue_to_intent_publish",
                            )
                        } catch (_: Throwable) {}
                    }
                    var stopSource: TokenState? = null
                    // V5.0.8653: the actual winning LIVE FDG BUY freezes/queues
                    // a Cortex witness BEFORE the executable intent can reach
                    // the executor. The 8648 speculative sample saw
                    // 120 coins but none of the six closing trades had a bound
                    // verdict. Actual voter scoring stays on its own bounded worker:
                    // no extra live gate or costly FDG-thread blocking. A read after
                    // a fast fill cannot be attributed to that earlier position.
                    if (!paperRuntime && winner.candidateVersion == candidateVersion &&
                        canonicalLane(winner.selectedLane) == canonicalLane(lane)) {
                        try {
                            val ts8653 = synchronized(com.lifecyclebot.engine.BotService.status.tokens) {
                                com.lifecyclebot.engine.BotService.status.tokens[mint]
                            }
                            if (ts8653 != null) {
                                stopSource = ts8653
                                val queued8653 = com.lifecyclebot.engine.cortex.Cortex7885.scheduleLiveExecutionRead8653(
                                    ts8653, winner.selectedLane, winner.candidateVersion, System.currentTimeMillis())
                                PipelineHealthCollector.labelInc(if (queued8653) "FDG_LIVE_ENTRY_READ_QUEUED_8653"
                                    else "FDG_LIVE_ENTRY_READ_NOT_QUEUED_8653")
                            } else PipelineHealthCollector.labelInc("FDG_LIVE_ENTRY_STATE_MISSING_8653")
                        } catch (_: Throwable) {
                            PipelineHealthCollector.labelInc("FDG_LIVE_ENTRY_READ_FAILED_8653")
                        }
                    }
                    val mode6512 = if (paperRuntime) "PAPER" else "LIVE"
                    val immutableAuthority6519 = com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510
                        .currentForMint(mint, winner.candidateVersion, mode6512)
                    // V5.0.6556 — sealed size is preferred, but a final-gate
                    // caller may already hold a valid resolved size. Do not
                    // manufacture a zero-size intent merely because no seal was
                    // written in this direct/test/admission path.
                    // V5.0.7948 — the first sealed size caps; a smaller current FDG
                    // size wins (5.0.7947 FDG_SEAL_FAILED_7835: the old larger seal never matched).
                    val resolvedSize6519 = SpecialistExecution7948.sealedIntentSize7948(
                        immutableAuthority6519?.resolvedSizeSol, resolvedSizeSol6558,
                    )
                    // V5.0.7115 — see the note on canonicalLane(). This is the
                    // second of the two sites that sealed an intent's lane with a
                    // bare uppercase while the consumer canonicalised; the
                    // attemptId built from it on the next line already ran
                    // canonicalLane() internally, so the key and the field it keys
                    // did not even agree with each other.
                    val canonicalLane6519 = canonicalLane(winner.selectedLane)
                    // V5.0.7096 §FDG_SEAL_ATOMICITY — these three reads used to sit
                    // inline in the ExecutionIntent argument list below, unguarded.
                    // A throw from the mark registry therefore aborted the one call
                    // that seals the intent, before publishFdgIntent6519 was even
                    // entered. The mark is decoration on the intent (provenance for
                    // the entry quote); it is not the authority, and losing it must
                    // never cost us the authority. Resolve it defensively first.
                    val entryMarkResolution7465 = try {
                        com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522
                            .resolveEntryMarkForMode7465(mint, paperMode = paperRuntime)
                    } catch (_: Throwable) {
                        com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522.EntryMarkResolution7465(
                            null, "RESOLUTION_EXCEPTION_7465", "EXCEPTION",
                        )
                    }
                    val entryMark7096 = entryMarkResolution7465.mark
                    // V5.0.9127 — no mark: the coin's own fresh price at the seal is the decision's reference (EntryEconomics8329)
                    // V5.0.9182 — with a mark, the coin's own price when it is newer than the mark (sealNewer9182)
                    val seal9127 = com.lifecyclebot.engine.truth.EntryEconomics8329.sealRef9127(mint, entryMark7096 != null,
                        markAtMs9182 = entryMark7096?.timestampMs ?: 0L)
                    val admissionProof = com.lifecyclebot.engine.truth.AdmissionEdge8180.proof8198(
                        mode6512, mint, canonicalLane6519, winner.candidateVersion)
                    val chartAt9099 = System.currentTimeMillis()
                    // Optional exit evidence, never a condition of publishing a BUY.
                    val stopSeed = try {
                        stopSource?.let { ts ->
                            val price = seal9127.priceUsd.takeIf { it > 0.0 } ?: entryMark7096?.priceUsd?.value?.toDouble() ?: 0.0
                            CoinExit9452.entrySeed(ts, CoinExit9452.EntryWindow(mint, chartAt9099, price, ts.lastPricePoolAddr))
                        }
                    } catch (_: Exception) { null }
                    var intentPublished7096 = false
                    try {
                        publishFdgIntent6519(
                        ExecutionIntent(
                            attemptId = canonicalExecutionKey(mint, mode = mode6512, side = "BUY", lane = canonicalLane6519, candidateVersion = winner.candidateVersion),
                            candidateId = "$mint:${winner.candidateVersion}", candidateVersion = winner.candidateVersion,
                            mint = mint, mode = mode6512, canonicalLane = canonicalLane6519,
                            // The sealed verdict and final decision are one
                            // immutable tuple.  Mapping PROBE_ONLY to BUY here
                            // made valid probe tickets fail validSealedDecision6613
                            // (fdgVerdict != finalDecision) before EXEC could
                            // consume them.
                            fdgVerdict = winner.preFdgVerdict,
                            fdgAllowed = true, authorityVersion = immutableAuthority6519?.authorityVersion ?: 0L,
                            resolvedSize = resolvedSize6519, createdAt = chartAt9099, symbol = winner.symbol,
                            copyEntry9311 = CopySignalAttribution9311.capture(mint, mode6512, winner.candidateVersion),
                            entryStopSeedPct = stopSeed,
                            decisionChart9099 = EntryContextRegistry.decisionKey9099(EntryContextRegistry.peek(mint),
                                canonicalLane6519,mode6512,winner.candidateVersion,chartAt9099),
                            effectiveEntryScore7256 = winner.entryScore,
                            authoritativeSignal = "BUY", safetyVerdict = winner.safetyTier,
                            authorityVersion6494 = immutableAuthority6519?.authorityVersion ?: 0L,
                            fdgReason = winner.fdgReason, diagnosticSignal = winner.signal,
                            safetyTier = winner.safetyTier, liquidityUsd = winner.liquidityUsd,
                            rugScore = winner.rugScore, hardNoReasons = winner.hardNoReasons,
                            requiresSolanaTokenMap = winner.requiresSolanaTokenMap,
                            finalDecision6613 = if (winner.preFdgVerdict == "PROBE_ONLY") CanonicalFinalDecision6613.PROBE_ONLY else CanonicalFinalDecision6613.BUY,
                            decisionAuthorityId6613 = "FDG_AUTH:${immutableAuthority6519?.authorityVersion ?: winner.candidateVersion}",
                            fdgDecisionId6613 = "${mode6512}:${mint}:${winner.candidateVersion}:${canonicalLane6519}",
                            fdgEvidence6613 = "fdgCan=true;preFdg=${winner.preFdgVerdict};safety=${winner.safetyTier};hardNo=0",
                            admissionProof = admissionProof,
                            crossTalkEntry = if (exactFdgBuy7858 && !paperRuntime && winner.candidateVersion == candidateVersion &&
                                canonicalLane6519 == authoritativeFdgDecision7858?.canonicalLane7835)
                                authoritativeFdgDecision7858?.crossTalkEntry else null,
                            forecastCredit9553 = if (exactFdgBuy7858 && winner.candidateVersion == candidateVersion &&
                                canonicalLane6519 == authoritativeFdgDecision7858?.canonicalLane7835)
                                authoritativeFdgDecision7858?.forecastCredit9553 else null,
                            runnerEntry = admissionProof?.let { it.specificEdge && it.basis.startsWith("RUNNER_GRAB:") } == true,
                            expiresAtMs6613 = System.currentTimeMillis() + if (paperRuntime)
                                // V5.0.6626 §RUNTIME_LOOP_UNCHOKE §2 — adaptive TTL on fresh ticket seal.
                                com.lifecyclebot.engine.truth.AdaptiveTicketTtl6626.paperTicketTtlMs6626()
                            else LIVE_EXECUTION_TICKET_TTL_MS,
                            executableMarkSource6613 = entryMark7096?.source ?: "",
                            executableMarkVenue9311 = entryMark7096?.pairId ?: "",
                            executableMarkTimestampMs6613 = entryMark7096?.timestampMs ?: 0L,
                            executableMarkPriceUsd6613 = entryMark7096?.priceUsd?.value?.toDouble() ?: 0.0,
                            markId6614 = entryMark7096?.let { "${it.mint}:${it.pairId}:${it.timestampMs}" } ?: "",
                            markVersion6614 = entryMark7096?.timestampMs ?: 0L,
                            markTimestampMs6614 = entryMark7096?.timestampMs ?: 0L,
                            sealPriceUsd9127 = seal9127.priceUsd, sealPriceAtMs9127 = seal9127.atMs,
                            sealPriceSource9311 = seal9127.source,
                        ),
                    )
                        intentPublished7096 = true
                    } catch (t: Throwable) {
                        try {
                            PipelineHealthCollector.labelInc("FDG_SEAL_INTENT_FAILED_7096")
                            ForensicLogger.lifecycle(
                                "FDG_SEAL_INTENT_FAILED_7096",
                                "mint=${mint.take(10)} symbol=$symbol lane=$canonicalLane6519 version=${winner.candidateVersion} verdict=${winner.preFdgVerdict} size=$resolvedSize6519 err=${t.javaClass.simpleName} action=fdg_allow_left_unsealed",
                            )
                        } catch (_: Throwable) {}
                    }
                    // V5.0.7096 — the FDG approval is already durable in `state`. Prove
                    // that at least one sealed authority now exists to match it, and name
                    // the gap here rather than letting the downstream gate discover it as
                    // an anonymous AUTHORITY_INVARIANT_FAILURE 490 lines later.
                    if (!intentPublished7096) {
                        try {
                            val snapshotPresent7096 = com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510
                                .currentForMint(mint, winner.candidateVersion, mode6512) != null
                            PipelineHealthCollector.labelInc("FDG_ALLOW_SEAL_INCOMPLETE_7096")
                            ForensicLogger.lifecycle(
                                "FDG_ALLOW_SEAL_INCOMPLETE_7096",
                                "mint=${mint.take(10)} symbol=$symbol lane=$canonicalLane6519 version=${winner.candidateVersion} verdict=${winner.preFdgVerdict} snapshot=$snapshotPresent7096 intent=false action=fdg_approval_has_no_execution_authority",
                            )
                        } catch (_: Throwable) {}
                    }
                    try {
                        val identity6512 = TradeIdentityManager.getOrCreate(mint, winner.symbol)
                        identity6512.executionLane = winner.selectedLane
                        identity6512.fdgCandidateVersion = winner.candidateVersion
                        identity6512.fdgVerdictSnapshot = winner.preFdgVerdict
                    } catch (_: Throwable) {
                        try { PipelineHealthCollector.labelInc("TRADE_IDENTITY_PROJECTION_FAILED_AFTER_INTENT_6613A") } catch (_: Throwable) {}
                    }
                    if (com.lifecyclebot.engine.truth.AateDecisionFabric6512.get(mode6512, mint, winner.candidateVersion, winner.selectedLane) == null) {
                        com.lifecyclebot.engine.truth.AateDecisionFabric6512.record(
                            com.lifecyclebot.engine.truth.PolicySynthesizer6512.synthesize(
                                context = com.lifecyclebot.engine.truth.AateStrategyContext6512("$mint:${winner.candidateVersion}", BotRuntimeController.currentGeneration(), mode6512, mint, winner.symbol, winner.candidateVersion, winner.selectedLane, "FDG_HANDOFF", "UNKNOWN"),
                                proposedAction = winner.preFdgVerdict, scoreBase = winner.entryScore.toDouble(), scoreFinal = winner.entryScore.toDouble(),
                                sizeBase = 0.0, sizeFinal = 0.0, tactic = winner.selectedLane, hardSafety = winner.hardNoReasons,
                                // V5.0.9642 — an FDG boolean proves authority,
                                // not a 65/35 win probability or effect size.
                                contributors = listOf(com.lifecyclebot.engine.truth.AateBrainContribution6512(
                                    brain = "FinalDecisionGate",
                                    role = "CONTRIBUTOR",
                                    weight = 1.0,
                                    effect = 0.0,
                                    pWin = null,
                                )),
                                learningState = "FDG_FALLBACK_ENVELOPE",
                            )
                        )
                        try { PipelineHealthCollector.labelInc("AATE_UNCALIBRATED_FDG_BOOLEAN_SUPPRESSED_9642") } catch (_: Throwable) {}
                    }
                } catch (_: Throwable) {}
            }
            winner
        }
        // V5.0.6487 — FDG records state only. Execution tickets are created
        // atomically at final EXEC_GATE allow after lane election and entry authority.
        try {
            val hard = finalHardNo.joinToString(prefix = "[", postfix = "]")
            val msg = "symbol=$symbol lane=${lane.uppercase()} preFdg=$finalVerdict hardNo=$hard safety=$safetyTier rug=$rugScore liq=${liquidityUsd.toInt()} duplicate=false circuit=${ToxicModeCircuitBreaker.currentEntryPause().active} sellPressure=${reason ?: "OK"} version=$candidateVersion"
            // V5.9.1320 (Item 6) — emit a canonical FDG DECISION so the health snapshot's
            // "verdicts produced" counter increments whenever FDG produces an allow/block
            // verdict. ForensicLogger.decision() had ZERO callers, which is why the funnel
            // always showed verdicts produced=0 despite FDG running. phase() bumps phaseCounts;
            // decision() bumps verdictCounts — both are needed.
            val sealedFdg7835 = activeExecutionIntent6519(if (paperRuntime) "PAPER" else "LIVE", mint, candidateVersion)
            val executableFdg = canExecute && finalVerdict == "BUY" && sealedFdg7835?.let {
                    canonicalLane(it.canonicalLane) == canonicalLane(lane) && it.fdgAllowed &&
                        it.fdgVerdict == "BUY" && it.hardNoReasons.isEmpty()
                } == true
            val verdictLabel = if (executableFdg) "BUY" else "BLOCK"
            try { ForensicLogger.decision(ForensicLogger.PHASE.FDG, symbol, verdictLabel, 0, 0, reason ?: finalHardNo.firstOrNull() ?: verdictLabel) } catch (_: Throwable) {}
            if (executableFdg) {
                ErrorLogger.info("FDG", "FDG_ALLOW $symbol lane=${lane.uppercase()} preFdg=$finalVerdict hardNo=[] safety=$safetyTier rug=$rugScore liq=${liquidityUsd.toInt()} duplicate=false circuit=${ToxicModeCircuitBreaker.currentEntryPause().active} sellPressure=${reason ?: "OK"} version=$candidateVersion")
                ForensicLogger.phase(ForensicLogger.PHASE.FDG, symbol, "FDG_ALLOW $msg")
                // V5.0.6497 §3 — RELAXED SNAPSHOT TUPLE.
                // 6496 sealed (candidateVersion, primaryLane, preFdgVerdict,
                // authorityVersion). candidateVersion + preFdgVerdict are
                // volatile by design (state churn on fresh ticks) and were
                // rejecting 39 legitimate candidates. Operator's exact
                // spec: seal (primaryLane, safetyAuthorityTier,
                // canonicalOccupancy, resolvedOrderSizeSol). Volatile
                // market data refreshes rather than rejects.
                try {
                    val resolvedSizeForSeal = sealedFdg7835?.resolvedSize ?: 0.0
                    com.lifecyclebot.engine.truth.ExecutionSnapshotAuthority6496.record(
                        mint = mint,
                        primaryLane = winningState6512?.selectedLane ?: lane.uppercase(),
                        safetyAuthorityTier = winningState6512?.safetyTier ?: safetyTier,
                        canonicalOccupancy = "${if (paperRuntime) "PAPER" else "LIVE"}:$mint",
                        resolvedOrderSizeSol = resolvedSizeForSeal,
                        // V5.0.6609 §SEALED_ACTION_IN_SNAPSHOT (operator directive
                        //   Feb 2026): FDG_ALLOW must persist the sealed action
                        //   so a subsequent frozen-snapshot restore can honour
                        //   BUY/PROBE_BUY rather than defaulting to UNKNOWN.
                        fdgVerdict = finalVerdict,
                        executionAction = when (finalVerdict.uppercase()) {
                            "BUY" -> "BUY"
                            "PROBE_ONLY" -> "SHADOW_ONLY"
                            else -> ""
                        },
                    )
                } catch (_: Throwable) {}
            } else {
                ErrorLogger.info("FDG", "FDG_BLOCK $symbol lane=${lane.uppercase()} preFdg=$finalVerdict hardNo=$hard reason=${reason ?: finalHardNo.firstOrNull() ?: "FDG_BLOCK"}")
                ForensicLogger.phase(ForensicLogger.PHASE.FDG, symbol, "FDG_BLOCK $msg reason=${reason ?: finalHardNo.firstOrNull() ?: "FDG_BLOCK"}")
            }
        } catch (_: Throwable) {}
    }

    fun clearExecutableApproval(mint: String, symbol: String, reason: String = "EXECUTE") {
        put(mint) { old ->
            (old ?: EntryState(mint = mint, symbol = symbol)).copy(
                symbol = symbol,
                v3Decision = reason,
                v3FatalReason = null,
                decisionBand = reason,
                fdgCan = old?.fdgCan,
                fdgReason = old?.fdgReason,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
    }

    fun canOpenExecutablePosition(
        mint: String,
        symbol: String,
        rugScore: Int,
        mode: String,
        lane: String,
        source: String,
        attemptId: String = nextAttemptId(mint, lane),
        liveLiquidityUsd: Double = -1.0,
        liveSafetyTier: String = "",
        lastSafetyCheckMs: Long = -1L,
        preResolvedSizeSol6490: Double = -1.0,
        electedLane6494: String = "",
        electedCandidateVersion6494: Long = 0L,
        electionId6494: String = "",
        authorityVersion6494: Long = 0L,
    ): OpenVerdict {
        // V5.0.6506 §P0-2 — canonical lane alias fold at boundary.
        @Suppress("NAME_SHADOWING") val lane = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)
        @Suppress("NAME_SHADOWING") val electedLane6494 = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(electedLane6494)
        expiredLaunch8510(mint, lane, mode, attemptId)?.let { return it }   // V5.0.8510
        return chainOnTokenMap8951(mint, mode, canOpenExecutablePositionInternal(
            mint = mint,
            symbol = symbol,
            rug = rugScore,
            mode = mode,
            lane = lane,
            source = source,
            attemptId = attemptId,
            liveLiquidityUsd = liveLiquidityUsd,
            liveSafetyTier = liveSafetyTier,
            lastSafetyCheckMs = lastSafetyCheckMs,
            preResolvedSizeSol6490 = preResolvedSizeSol6490,
            electedLane6494 = electedLane6494,
            electedCandidateVersion6494 = electedCandidateVersion6494,
            electionId6494 = electionId6494,
            authorityVersion6494 = authorityVersion6494,
        ))
    }

    fun canOpenExecutablePosition(
        ts: TokenState,
        mode: String,
        lane: String,
        source: String,
        attemptId: String = nextAttemptId(ts.mint, lane),
        preResolvedSizeSol6490: Double = -1.0,
        electedLane6494: String = "",
        electedCandidateVersion6494: Long = 0L,
        electionId6494: String = "",
        authorityVersion6494: Long = 0L,
    ): OpenVerdict {
        // V5.0.6506 §P0-2 — CANONICAL LANE ALIAS FOLD AT BOUNDARY.
        // Legacy aliases (BLUE_CHIP, MOON_SHOT, PROJECT-SNIPER, MICROCAP)
        // migrate on read to their canonical form so lane comparisons,
        // snapshots and authority-version stamps cannot fragment
        // (previously produced EXEC_OPEN_DROPPED_CANON_LANE_UNRESOLVED).
        @Suppress("NAME_SHADOWING") val lane = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)
        @Suppress("NAME_SHADOWING") val electedLane6494 = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(electedLane6494)
        // V5.0.6387 — CANONICAL_LEDGER_PARITY_HOLD_6387 (Directive A P0) +
        // FALSE_PROFIT_TRIGGER_HOLD_6387 (Directive B P0). Either hold blocks
        // ALL new live BUYs until parity + price-identity are validated for
        // 5 consecutive clean cycles.
        if (mode.equals("LIVE", ignoreCase = true)) {
            // V5.0.6401 §4 — attempt to auto-clear the startup exit-only
            // umbrella BEFORE evaluating it. This prevents transient
            // startup deferral (activeReason == "STARTUP_DEFAULT") from
            // producing terminal BUY_FAILs like the 19-row snapshot showed
            // in V5.0.6400. Real runtime exit-only reasons are preserved.
            try { com.lifecyclebot.engine.truth.StartupExitOnlyLatch6401.checkAndClearStartupDefault() } catch (_: Throwable) {}
            // V5.0.6387 P0 — LIVE_EXIT_ONLY umbrella. Blocks all new live BUYs
            // whenever any of the 9 startup invariants is false. Stops, emergency,
            // operator + reconciler sells continue via their own paths.
            val exitOnly = com.lifecyclebot.engine.truth.LiveExitOnlyMode6387.isActive()
            if (exitOnly) {
                val reason = com.lifecyclebot.engine.truth.LiveExitOnlyMode6387.activeReason() ?: "LIVE_EXIT_ONLY_ACTIVE"
                // V5.0.6401 §4 — STARTUP_DEFAULT never becomes a terminal
                // failure. Emit a DEFERRAL signal that Executor routes to
                // BUY_DEFERRED_STARTUP (requeue, no BUY_FAIL, no counter
                // inflation).
                if (reason == "STARTUP_DEFAULT") {
                    try {
                        com.lifecyclebot.engine.truth.StartupExitOnlyLatch6401.classifyDeferral()
                        PipelineHealthCollector.labelInc("BUY_DEFERRED_STARTUP_6401")
                        ForensicLogger.lifecycle("BUY_DEFERRED_STARTUP_6401",
                            "attemptId=$attemptId mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${canonicalLane(lane)} source=$source reason=$reason")
                    } catch (_: Throwable) {}
                    return OpenVerdict(allowed = false,
                        reason = "BUY_DEFERRED_STARTUP_6401",
                        shadowOnly = true,
                        logName = "BUY_DEFERRED_STARTUP_6401",
                        attemptId = attemptId)
                }
                try {
                    PipelineHealthCollector.labelInc("LIVE_EXIT_ONLY_BUY_BLOCKED_6387")
                    ForensicLogger.lifecycle("LIVE_EXIT_ONLY_BUY_BLOCKED_6387",
                        "attemptId=$attemptId mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${canonicalLane(lane)} source=$source reason=$reason")
                } catch (_: Throwable) {}
                return OpenVerdict(allowed = false,
                    reason = "LIVE_EXIT_ONLY_ACTIVE:$reason",
                    shadowOnly = true,
                    logName = "LIVE_EXIT_ONLY_BUY_BLOCKED_6387",
                    attemptId = attemptId)
            }
            val ledgerHold = com.lifecyclebot.engine.truth.CanonicalLedgerParityHold6387.isActive()
            val priceHold = com.lifecyclebot.engine.truth.FalseProfitTriggerHold6387.isActive()
            if (ledgerHold || priceHold) {
                val holdReason = when {
                    ledgerHold && priceHold -> "CANONICAL_LEDGER_PARITY_HOLD_6387+FALSE_PROFIT_TRIGGER_HOLD_6387"
                    ledgerHold -> com.lifecyclebot.engine.truth.CanonicalLedgerParityHold6387.BLOCK_REASON
                    else -> com.lifecyclebot.engine.truth.FalseProfitTriggerHold6387.BLOCK_REASON
                }
                try {
                    PipelineHealthCollector.labelInc(holdReason)
                    ForensicLogger.lifecycle(holdReason,
                        "attemptId=$attemptId mint=${ts.mint.take(10)} sym=${ts.symbol} lane=${canonicalLane(lane)} source=$source action=blocked_6387_safety_hold cleanCycles=${com.lifecyclebot.engine.truth.CanonicalLedgerParityHold6387.cleanCycleCount()}")
                } catch (_: Throwable) {}
                return OpenVerdict(
                    allowed = false, reason = holdReason, shadowOnly = true,
                    logName = holdReason, attemptId = attemptId,
                )
            }
        }
        // V5.0.6385 — LIVE ACCOUNTING REPAIR MODE (operator directive Section 1).
        // Hard-reject every new LIVE BUY signature while the halt is armed. Paper +
        // shadow evaluation, existing live monitoring, and verified exits (SELL
        // path) are unaffected — we only block NEW live openings.
        //
        // V5.0.7123 — this comment used to promise that "Bundle 6390 will call
        // LiveAccountingRepairMode6385.disable()". Bundle 6390 was never built, so
        // the promised call site never existed and the halt defaulted ON forever:
        // 231 blocked live buys against 36 clean sells on the operator's 5.0.7118
        // device. The flag now defaults OFF and enable()/disable() are both public
        // and reachable. This gate is unchanged — it still honours the flag exactly
        // as before; what changed is that the flag is now a control rather than a
        // one-way door.
        if (mode.equals("LIVE", ignoreCase = true) && LiveAccountingRepairMode6385.isActive()) {
            try {
                val canonLane = canonicalLane(lane)
                LiveAccountingRepairMode6385.recordLiveBuyBlocked(
                    "attemptId=$attemptId mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$canonLane source=$source action=blocked_sell_only_repair",
                )
            } catch (_: Throwable) {}
            return OpenVerdict(
                allowed = false,
                reason = LiveAccountingRepairMode6385.BLOCK_REASON,
                shadowOnly = true,
                logName = LiveAccountingRepairMode6385.BLOCK_REASON,
                attemptId = attemptId,
            )
        }
        // V5.0.6684 — exact Lab-promoted strategy entry contract.
        // WAIT remains shadow/trainable; it must not become an economic open.
        try {
            val labDirective6684 = AdaptiveLaneReproof6684.entryDirective(lane, ts.entryScore.toInt())
            if (labDirective6684 != null && !labDirective6684.allow) {
                PipelineHealthCollector.labelInc("EXEC_OPEN_LAB_STRATEGY_WAIT_6684_${canonicalLane(lane)}")
                ForensicLogger.lifecycle(
                    "EXEC_OPEN_LAB_STRATEGY_WAIT_6684",
                    "attemptId=$attemptId mint=${ts.mint.take(10)} lane=${canonicalLane(lane)} score=${ts.entryScore.toInt()} floor=${labDirective6684.minScore} strategy=${labDirective6684.strategyId}",
                )
                return OpenVerdict(
                    allowed = false,
                    reason = "LAB_STRATEGY_WAIT_6684:${labDirective6684.strategyId}",
                    shadowOnly = true,
                    logName = "EXEC_OPEN_LAB_STRATEGY_WAIT_6684",
                    attemptId = attemptId,
                )
            }
        } catch (_: Throwable) {}

        // V5.0.6382 — WAVE ENTRY QUALITY GATE (operator directive: "buys in the
        // wrong waves of the chart"). Reject candidates already blown off the top
        // of their own recent wave before any lane finality logic runs. Fail-open
        // (null = allow). Score-band aware; self-clearing when the wave cools.
        // Applies to PAPER + LIVE — paper trades train the model too, so buying
        // top-ticks in paper poisons the learning signal exactly the same way.
        run {
            val modeUpper = mode.uppercase()
            if (modeUpper == "LIVE" || modeUpper == "PAPER") {
                val entryScore = try {
                    ts.lastV3Score ?: states[ts.mint]?.entryScore ?: -1
                } catch (_: Throwable) { -1 }
                if (entryScore >= 0) {
                    val waveVeto = try { WaveEntryQualityGate6382.evaluate(ts, entryScore) } catch (_: Throwable) { null }
                    if (waveVeto != null) {
                        try {
                            val canonLane = canonicalLane(lane)
                            PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCKED_WAVE_TOO_LATE_6382|${canonLane}")
                            ForensicLogger.lifecycle(
                                "EXEC_OPEN_BLOCKED_WAVE_TOO_LATE_6382",
                                "mint=${ts.mint.take(10)} symbol=${ts.symbol} mode=$modeUpper lane=$canonLane $waveVeto attemptId=$attemptId action=blocked_wrong_wave",
                            )
                        } catch (_: Throwable) {}
                        return OpenVerdict(
                            allowed = false,
                            reason = waveVeto,
                            shadowOnly = modeUpper == "PAPER",
                            logName = "EXEC_OPEN_BLOCKED_WAVE_TOO_LATE_6382",
                            attemptId = attemptId,
                        )
                    }
                }
            }
        }
        // V5.0.6747 §REGIME_FLOOR_AUTHORITATIVE — operator directive
        // Feb 2026:
        //   > "CHOP scoreFloorDelta=+10 must survive all the way to
        //   >  the sealed execution decision. It should not merely
        //   >  decorate an upstream score."
        // Apply RegimeDetector.scoreFloorDelta() at the FINAL admission
        // check. A CHOP-classified regime pushes the effective floor
        // by +10; a DUMP by +10; BULL_RIPPING by -10. Below the raised
        // floor the entry is refused before it can burn a lane slot.
        // Fail-open on any exception so upstream logic still runs.
        run {
            val modeUpper6747 = mode.uppercase()
            if (modeUpper6747 == "LIVE" || modeUpper6747 == "PAPER") {
                val entryScore6747 = try {
                    // An approved specialist was scored by FDG for this exact
                    // intent. A later generic V3 tick must not replace that score.
                    val sealed7687 = executionTickets[attemptId]?.takeIf {
                        it.mint == ts.mint && it.mode.equals(mode, true) &&
                            canonicalLane(it.canonicalLane) == canonicalLane(lane) &&
                            validSealedDecision6613(it)
                    }
                    if (sealed7687 != null && sealed7687.effectiveEntryScore7256 in 0..100) {
                        PipelineHealthCollector.labelInc("REGIME_FLOOR_SEALED_SCORE_USED_7687")
                    }
                    sealed7687?.effectiveEntryScore7256?.takeIf { it in 0..100 }
                        ?: ts.lastV3Score ?: states[ts.mint]?.entryScore ?: -1
                } catch (_: Throwable) { -1 }
                val floorDelta6747 = try { RegimeDetector.scoreFloorDelta() } catch (_: Throwable) { 0 }
                if (entryScore6747 >= 0 && floorDelta6747 > 0) {
                    val effectiveMinScore6747 = REGIME_BASE_MIN_SCORE_6747 + floorDelta6747
                    if (entryScore6747 < effectiveMinScore6747) {
                        try {
                            val canonLane6747 = canonicalLane(lane)
                            val regimeName6747 = try { RegimeDetector.currentRegime().name } catch (_: Throwable) { "NORMAL" }
                            PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCKED_REGIME_FLOOR_6747")
                            PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCKED_REGIME_FLOOR_6747|${canonLane6747}|${regimeName6747}")
                            ForensicLogger.lifecycle(
                                "EXEC_OPEN_BLOCKED_REGIME_FLOOR_6747",
                                "mint=${ts.mint.take(10)} symbol=${ts.symbol} mode=$modeUpper6747 " +
                                    "lane=$canonLane6747 regime=$regimeName6747 score=$entryScore6747 " +
                                    "base=$REGIME_BASE_MIN_SCORE_6747 delta=+$floorDelta6747 " +
                                    "effectiveFloor=$effectiveMinScore6747 attemptId=$attemptId " +
                                    "action=regime_floor_authoritative_veto",
                            )
                        } catch (_: Throwable) {}
                        return OpenVerdict(
                            allowed = false,
                            reason = "EXEC_OPEN_BLOCKED_REGIME_FLOOR_6747:need>=${effectiveMinScore6747}",
                            shadowOnly = modeUpper6747 == "PAPER",
                            logName = "EXEC_OPEN_BLOCKED_REGIME_FLOOR_6747",
                            attemptId = attemptId,
                        )
                    }
                }
            }
        }
        // V5.0.6747 §BLEEDER_LANE_PROBATION — a lane whose sliding-
        // window WR fell below 20% over the last 15+ trades enters
        // probation. Only tiny probes (<= 0.02 SOL) may admit;
        // regular size is refused so the learner can gather clean
        // recovery evidence without the bleeder eating capital.
        run {
            val laneUpper6747b = canonicalLane(lane)
            val effectiveSize6747b = if (preResolvedSizeSol6490.isFinite() && preResolvedSizeSol6490 > 0.0)
                preResolvedSizeSol6490 else 0.03  // above probe cap → refused
            val bleederReason6747b = try { com.lifecyclebot.engine.truth.BleederLaneProbation6747.evaluate(laneUpper6747b, effectiveSize6747b) } catch (_: Throwable) { null }
            if (bleederReason6747b != null) {
                try {
                    PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCKED_BLEEDER_PROBATION_6747")
                    PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCKED_BLEEDER_PROBATION_6747|$laneUpper6747b")
                    ForensicLogger.lifecycle(
                        "EXEC_OPEN_BLOCKED_BLEEDER_PROBATION_6747",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$laneUpper6747b " +
                            "size=$effectiveSize6747b attemptId=$attemptId reason=$bleederReason6747b",
                    )
                } catch (_: Throwable) {}
                return OpenVerdict(
                    allowed = false, reason = bleederReason6747b, shadowOnly = mode.uppercase() == "PAPER",
                    logName = "EXEC_OPEN_BLOCKED_BLEEDER_PROBATION_6747", attemptId = attemptId,
                )
            }
        }
        // V5.0.7611 — restore TokenState -> canonical entry-mark continuity.
        // 7607 field evidence showed 557 valid-source candidates and 540
        // EXECUTION_BLOCKED_NO_CANONICAL_MARK_6613. The finality boundary owns
        // the complete current TokenState, but the refactored mark resolver only
        // checked the registry + TokenMap cache; it no longer materialised the
        // already-observed (price,pool,source,timestamp) tuple carried here.
        //
        // Feed that tuple through the existing canonical resolver BEFORE final
        // admission. This is not a bypass: resolveBestSourceEvidence6734 still
        // enforces mint identity, source provenance, freshness, sentinel rejection,
        // pool/liquidity requirements and purpose separation. PAPER may receive an
        // observation mark under existing doctrine; LIVE still requires a strict
        // EXECUTABLE_ENTRY_QUOTE. Never rewrite a zero/stale timestamp to now.
        try {
            val already7611 = com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522
                .resolveEntryMarkForMode7465(ts.mint, paperMode = mode.equals("PAPER", true))
                .mark
            if (already7611 == null &&
                ts.lastPrice.isFinite() && ts.lastPrice > 0.0 &&
                ts.lastPriceUpdate > 0L
            ) {
                val pool7611 = ts.lastPricePoolAddr.ifBlank {
                    ts.pairAddress.ifBlank {
                        ts.tokenMap.poolAddress.ifBlank { ts.tokenMap.pairAddress }
                    }
                }
                val source7611 = ts.lastPriceSource.ifBlank {
                    ts.lastPriceDex.ifBlank {
                        ts.tokenMap.venue.ifBlank {
                            ts.tokenMap.dexId.ifBlank { ts.source }
                        }
                    }
                }
                val quote7611 = ts.tokenMap.quoteMint.ifBlank { "USD" }
                val liq7611 = TokenMapAuthority.observedLiquidityUsd(ts)
                val repaired7611 = com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522
                    .resolveBestSourceEvidence6734(
                        ts.mint,
                        listOf(
                            com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522.SourceEvidence6734(
                                baseMint = ts.mint,
                                pair = pool7611,
                                quoteMint = quote7611,
                                source = source7611,
                                priceUsd = ts.lastPrice,
                                liquidityUsd = liq7611,
                                timestampMs = ts.lastPriceUpdate,
                            )
                        )
                    )
                try {
                    PipelineHealthCollector.labelInc(
                        if (repaired7611.promoted) "ENTRY_MARK_TOKENSTATE_MATERIALIZED_7611"
                        else "ENTRY_MARK_TOKENSTATE_REFUSED_7611_" + repaired7611.reason.take(40)
                    )
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}

        expiredLaunch8510(ts.mint, lane, mode, attemptId)?.let { return it }   // V5.0.8510
        val verdict8204 = canOpenExecutablePositionInternal(
            mint = ts.mint,
            symbol = ts.symbol,
            rug = ts.safety.rugcheckScore,
            mode = mode,
            lane = lane,
            source = source,
            attemptId = attemptId,
            // V5.9.1367 — DATA INTEGRITY: feed the LIVE token context straight from
            // the TokenState the caller is holding. The gate previously read liq/tier
            // ONLY from the shared per-mint EntryState (populated by recordFdg). If that
            // record lagged, ran with stale context, or belonged to a different lane,
            // the gate saw liquidityUsd=0 / safetyTier=UNKNOWN for a token that demonstrably
            // had real liquidity (e.g. SantaHat $13,928) and wrongly blocked it. The live
            // ts numbers are the ground truth at decision time — pass them so the gate
            // never trusts a stale zero over a known-good live value.
            liveLiquidityUsd = TokenMapAuthority.observedLiquidityUsd(ts), // V5.0.7384
            liveSafetyTier = ts.safety.tier.name,
            lastSafetyCheckMs = ts.lastSafetyCheck,
            preResolvedSizeSol6490 = preResolvedSizeSol6490,
            electedLane6494 = electedLane6494,
            electedCandidateVersion6494 = electedCandidateVersion6494,
            electionId6494 = electionId6494,
            authorityVersion6494 = authorityVersion6494,
        ).also { chainOnTokenMap8951(ts.mint, mode, it) }   // V5.0.8951
        // V5.0.8204 — a scheduled hand-off receiver whose attempt ends at a pre-FDG gate (lease, slot, exit-only, same-mint,
        // stall, V3 fatal, ...) gets THAT gate as its named terminal. 5.0.8202: tasks expired SCHEDULED_NO_FDG_VERDICT with
        // the receiver's true stopping gate unrecorded. An FDG verdict already settled the task first (no-op here).
        if (!verdict8204.allowed) try {
            HandoffTaskRuntime8153.onPreFdgGateBlock8204(ts.mint, lane, verdict8204.logName, verdict8204.reason)
        } catch (_: Throwable) {}
        return verdict8204
    }

    /** V5.0.7847 — immutable entry authority read kept outside ART-pinned finality method. */
    private fun sealedEntryAuthority7846(
        immutable: com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot?,
        ticket: ExecutionIntent?,
    ): Boolean = immutable != null || ticket?.let { validSealedDecision6613(it) } == true

    private val sealedEntryAllow7846 = com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Decision(
        com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.ALLOW,
        1.0,
        "sealed_execution_intent_authority_7846",
    )

    /**
     * V5.0.8510 §EXPIRED_LAUNCH — the sniper's launch cutoff, enforced again at the final execution intent: a birth proven
     * past the sniper window (hydrated after the sniper elected the coin) cannot open a PROJECT_SNIPER position. Same read as
     * the sniper scope filter (LaunchBirth8169); unknown age is not expired. Other lanes are untouched. Kept out of
     * canOpenExecutablePositionInternal (ART oversized-method budget).
     */
    private fun expiredLaunch8510(mint: String, lane: String, mode: String, attemptId: String): OpenVerdict? {
        if (canonicalLane(lane) != "PROJECT_SNIPER") return null
        val ts = try { BotService.status.tokens[mint] } catch (_: Throwable) { null } ?: return null
        if (!com.lifecyclebot.engine.truth.LaunchBirth8169.expiredLaunch8510(ts, System.currentTimeMillis())) return null
        val modeUpper = mode.uppercase()
        try { PipelineHealthCollector.labelInc("EXPIRED_LAUNCH_8510_$modeUpper") } catch (_: Throwable) {}
        try { ForensicLogger.lifecycle("EXPIRED_LAUNCH", "attemptId=$attemptId mint=${mint.take(10)} lane=PROJECT_SNIPER mode=$modeUpper") } catch (_: Throwable) {}
        return OpenVerdict(false, "EXPIRED_LAUNCH lane=PROJECT_SNIPER mode=$modeUpper", logName = "EXPIRED_LAUNCH", attemptId = attemptId)
    }

    /**
     * V5.0.8951 — a LIVE open deferred because the coin's pool is unread (LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP: TOKEN_MAP_PENDING
     * 1,893 on the 23:03 capture) has that pool's liquidity and the mint's supply read from the chain now (ChainConfirm8950:
     * curve reserves / pool vaults, the mint account). Outside the pinned gate method; the verdict is returned unchanged.
     */
    private fun chainOnTokenMap8951(mint: String, mode: String, v: OpenVerdict): OpenVerdict {
        if (v.reason == "LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP" && mode.equals("LIVE", ignoreCase = true))
            try { com.lifecyclebot.engine.truth.ChainConfirm8950.confirmMint8950(mint, listOf("LIQUIDITY", "SUPPLY"), "EXEC") } catch (_: Throwable) {}
        return v
    }

    private fun canOpenExecutablePositionInternal(
        mint: String,
        symbol: String,
        rug: Int,
        mode: String,
        lane: String,
        source: String,
        attemptId: String,
        liveLiquidityUsd: Double = -1.0,
        liveSafetyTier: String = "",
        lastSafetyCheckMs: Long = -1L,  // V5.9.1496 — for finality reason normalization
        preResolvedSizeSol6490: Double = -1.0,
        electedLane6494: String = "",
        electedCandidateVersion6494: Long = 0L,
        electionId6494: String = "",
        authorityVersion6494: Long = 0L,
    ): OpenVerdict {
        val modeUpper = mode.uppercase()
        val requestedLaneForSynth = canonicalLane(lane)
        // V5.0.7626 — capture one "current candidate" observation for this
        // open-gate attempt. Synthetic-state creation, authority fallback and
        // stale-candidate comparison must agree even across a bucket rollover.
        val currentCandidateVersion7626 =
            LaneExecutionCoordinator.candidateVersionFor(mint).takeIf { it > 0L } ?: 1L
        val existingState = states[mint]
        // V5.0.3722/V5.0.3910 — direct-lane finality restore.
        // Paper had this rescue already; live still died as
        // TOKEN_STATE_CHANGED_NO_FINAL_CANDIDATE even when the caller supplied a real
        // lane, current positive liquidity, resolved SAFE/CAUTION safety, and no
        // confirmed rug. That made paper BUY ok=109 while live BUY ok=0. Restore the
        // current live candidate at the source instead of relying on stale shared
        // EntryState. This does not bypass live safety: unknown/unsafe tier, zero liq,
        // and confirmed rug still block below.
        val syntheticPaperState: EntryState? = if (existingState == null &&
            modeUpper == "LIVE" &&
            isRealExecutionLane(requestedLaneForSynth) &&
            liveLiquidityUsd > 0.0 &&
            (liveSafetyTier.equals("SAFE", true) || liveSafetyTier.equals("CAUTION", true)) &&
            rug != 0
        ) {
            val cv = currentCandidateVersion7626
            EntryState(
                mint = mint,
                symbol = symbol,
                v3Decision = if (modeUpper == "LIVE") "EXECUTE_LIVE_DIRECT" else "EXECUTE_PAPER_DIRECT",
                fdgCan = true,
                fdgReason = if (modeUpper == "LIVE") "LIVE_SYNTHETIC_FINAL_CANDIDATE" else "PAPER_SYNTHETIC_FINAL_CANDIDATE",
                safetyTier = liveSafetyTier,
                rugScore = rug,
                liquidityUsd = liveLiquidityUsd,
                signal = "BUY",
                decisionBand = "BUY",
                selectedLane = requestedLaneForSynth,
                preFdgVerdict = "BUY",
                hardNoReasons = emptyList(),
                candidateVersion = cv,
                updatedAtMs = System.currentTimeMillis(),
            ).also {
                states[mint] = it
                try {
                    val synthLabel = "LIVE_EXEC_OPEN_SYNTHETIC_FINAL_CANDIDATE"
                    ForensicLogger.lifecycle(
                        synthLabel,
                        "attemptId=$attemptId symbol=$symbol mint=${mint.take(10)} lane=$requestedLaneForSynth liq=${liveLiquidityUsd.toInt()} safety=$liveSafetyTier rug=$rug source=$source"
                    )
                    PipelineHealthCollector.labelInc(synthLabel)
                } catch (_: Throwable) {}
            }
        } else null
        val provisionalState6513 = existingState ?: syntheticPaperState
        val authorityCandidateVersion6513 = electedCandidateVersion6494.takeIf { it > 0L }
            ?: provisionalState6513?.candidateVersion
            ?: currentCandidateVersion7626
        val immutableAuthority6513 = com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510.currentForMint(
            mint, authorityCandidateVersion6513, modeUpper,
        )
        // V5.0.6653 — never run a second specialist election after FDG.  The
        // LaneExecutionCoordinator receipt passed by TradeAuthorizer is the
        // immutable owner selected before finality.  SpecialistProposalArbiter
        // remains proposal/learning telemetry only; re-electing here produced
        // thousands of post-FDG SPECIALIST_NOT_ELECTED rejects and broke lane
        // identity between intent and execution.
        val sealedReceiptLane6653 = electedLane6494.takeIf { it.isNotBlank() }
            ?.let(::canonicalLane)
        if (!sealedReceiptLane6653.isNullOrBlank() &&
            !sealedReceiptLane6653.equals(requestedLaneForSynth, true)) {
            try {
                PipelineHealthCollector.labelInc("IMMUTABLE_ELECTION_LANE_MISMATCH_6653")
                ForensicLogger.lifecycle(
                    "IMMUTABLE_ELECTION_LANE_MISMATCH_6653",
                    "mint=${mint.take(10)} version=$authorityCandidateVersion6513 requested=$requestedLaneForSynth receipt=$sealedReceiptLane6653 electionId=$electionId6494 authority=$authorityVersion6494 action=reject_mutated_caller_no_second_election",
                )
            } catch (_: Throwable) {}
            return OpenVerdict(false, "IMMUTABLE_ELECTION_LANE_MISMATCH", shadowOnly = false,
                logName = "IMMUTABLE_ELECTION_LANE_MISMATCH_6653", attemptId = attemptId)
        }
        val ticketAuthority6564 = resolveSealedIntent6613(
            attemptId, modeUpper, mint, authorityCandidateVersion6513, requestedLaneForSynth,
        )
        val state = provisionalState6513 ?: immutableAuthority6513?.let { a ->
            EntryState(mint = mint, symbol = symbol, fdgCan = true, fdgReason = a.verdict,
                safetyTier = a.safetyVerdict, signal = a.authoritativeSignal, decisionBand = a.verdict,
                selectedLane = a.executionLane, preFdgVerdict = a.verdict,
                candidateVersion = a.candidateVersion, updatedAtMs = a.generatedAtMs)
        } ?: ticketAuthority6564?.let { t ->
            EntryState(mint = t.mint, symbol = t.symbol, fdgCan = t.fdgAllowed, fdgReason = t.fdgVerdict,
                safetyTier = t.safetyTier, signal = t.authoritativeSignal, decisionBand = t.finalDecision6613.name,
                selectedLane = t.canonicalLane, preFdgVerdict = t.finalDecision6613.name,
                hardNoReasons = t.hardNoReasons, liquidityUsd = t.liquidityUsd, rugScore = t.rugScore,
                requiresSolanaTokenMap = t.requiresSolanaTokenMap,
                candidateVersion = t.candidateVersion, updatedAtMs = t.createdAt)
        }
        val v3Decision = state?.v3Decision ?: "UNKNOWN"
        val fdgCan = if (immutableAuthority6513 != null || ticketAuthority6564?.fdgAllowed == true) true else state?.fdgCan
        val fdgReason = immutableAuthority6513?.verdict ?: ticketAuthority6564?.fdgVerdict ?: state?.fdgReason ?: "n/a"
        val signal: String = run {
            // V5.0.6609 §POST_FDG_ACTION_RESTORE (operator directive Feb 2026:
            //   "Once FDG returns BUY/PROBE_ONLY with allowed=true and an
            //   ExecIntent has been created, the executor MUST NOT re-read any
            //   mutable candidate.signal, legacy signal, restored signal, V3
            //   signal or transient enum whose default can become UNKNOWN.").
            //   The pre-existing chain fell through to `state?.signal ?: "UNKNOWN"`
            //   after restore-from-frozen-snapshot dropped the FDG-authorized
            //   action. Consult the sealed snapshot's executionAction as the
            //   fourth authority — same authority that made FDG_ALLOW.
            val fromImmutable = immutableAuthority6513?.authoritativeSignal
            val fromTicket = ticketAuthority6564?.takeIf { validSealedDecision6613(it) }?.let { "BUY" }
            val fromState = state?.signal
            val fromSealed6609 = try {
                val snap6609 = com.lifecyclebot.engine.truth.ExecutionSnapshotAuthority6496
                    .sealedSnapshot6609(mint)
                when (snap6609?.executionAction) {
                    "BUY"       -> "BUY"
                    "PROBE_BUY" -> "UNKNOWN"  // PROBE_BUY is executable BUY per operator
                    else        -> null
                }
            } catch (_: Throwable) { null }
            val chosen = fromImmutable ?: fromTicket ?: fromState ?: fromSealed6609 ?: "UNKNOWN"
            // Invariant counter: FDG allowed via any prior seal but the chain
            // still resolved UNKNOWN. Zero = healthy.
            if (chosen == "UNKNOWN" && (fdgCan == true || fromSealed6609 != null)) {
                try {
                    PipelineHealthCollector.labelInc("POST_FDG_UNKNOWN_SIGNAL_6609")
                    if (fromSealed6609 == null && fromImmutable == null && fromTicket == null) {
                        PipelineHealthCollector.labelInc("FDG_ALLOW_WITHOUT_SEALED_EXEC_ACTION_6609")
                    }
                } catch (_: Throwable) {}
            } else if (chosen != "UNKNOWN" && fromImmutable == null && fromTicket == null &&
                fromState == null && fromSealed6609 != null) {
                // Signal recovered ONLY via the sealed snapshot — the exact
                // frozen-restore repair path the operator's directive spec's.
                try {
                    PipelineHealthCollector.labelInc("EXEC_RESTORED_ACTION_REPAIRED_6609")
                    ForensicLogger.lifecycle(
                        "EXEC_RESTORED_ACTION_REPAIRED_6609",
                        "mint=${mint.take(10)} symbol=$symbol chosen=$chosen source=sealedSnapshot6609 " +
                            "action=recovered_fdg_action_from_snapshot",
                    )
                } catch (_: Throwable) {}
            }
            chosen
        }
        val band = state?.decisionBand ?: v3Decision
        val fatalReason = state?.v3FatalReason ?: fdgReason
        // V5.9.1367 — prefer LIVE context (ground truth at decision time) over a stale
        // state value. A positive live liq always wins over a state zero; a known live
        // tier always wins over a state UNKNOWN. Falls back to state, then defaults.
        val stateTier = state?.safetyTier ?: "UNKNOWN"
        val safetyTier = when {
            liveSafetyTier.isNotBlank() && !liveSafetyTier.equals("UNKNOWN", true) -> liveSafetyTier
            else -> stateTier
        }
        val stateLiq = state?.liquidityUsd ?: 0.0
        val liquidityUsd = if (liveLiquidityUsd > 0.0) liveLiquidityUsd else stateLiq
        val rawSelectedLane = state?.selectedLane ?: "UNKNOWN"
        val requestedLane = canonicalLane(lane)
        val receiptLane6494 = canonicalLane(electedLane6494)
        // V5.9.1320 (Item 6) — RESOLVE THE LANE BEFORE the FDG/EXEC finality checks.
        // The 89 EXEC_OPEN_DROPPED_SELECTED_LANE_UNKNOWN came from candidates whose state
        // carried selectedLane=UNKNOWN (state created by a non-FDG path, or recordFdg lagged
        // the EXEC request) even though a REAL specialist lane was actively requesting the
        // open. Resolution order: a real state.selectedLane wins; otherwise fall back to the
        // real REQUESTING lane (it is the lane trying to execute). Only truly UNKNOWN when
        // NEITHER is a real execution lane → then we block with CANON_LANE_UNRESOLVED.
        val selectedLane = when {
            immutableAuthority6513 != null -> canonicalLane(immutableAuthority6513.executionLane)
            isRealExecutionLane(receiptLane6494) -> receiptLane6494
            isRealExecutionLane(rawSelectedLane) -> canonicalLane(rawSelectedLane)
            isRealExecutionLane(lane) -> requestedLane
            else -> "UNKNOWN"
        }
        val canonicalSelectedLane = canonicalLane(selectedLane)
        val preFdgVerdict = immutableAuthority6513?.verdict ?: state?.preFdgVerdict ?: "WATCH"
        val hardNoReasons = state?.hardNoReasons ?: emptyList()
        val candidateVersion = immutableAuthority6513?.candidateVersion
            ?: electedCandidateVersion6494.takeIf { it > 0L } ?: state?.candidateVersion ?: 0L
        var restorePenalty = LiveRestoreExecutionPolicy.fromRuntimeDrift(liquidityUsd)
        val staleApprovedVerdict = mode.equals("LIVE", true) &&
            preFdgVerdict.uppercase() in setOf("WATCH", "PROBE", "NO_BUY") &&
            fdgCan == true && hardNoReasons.isEmpty() && liquidityUsd > 0.0
        if (staleApprovedVerdict) {
            restorePenalty = restorePenalty.combine(LiveRestoreExecutionPolicy.fromStaleWatch(liquidityUsd))
        }

        // V5.0.7778 — LIVE FDG->TICKET continuity.
        // Learned performance vetoes must earn clean LIVE evidence before they can
        // erase a mechanically valid, sealed real-money BUY.
        val liveSealedFdgBuy7778 = modeUpper == "LIVE" && fdgCan == true &&
            hardNoReasons.isEmpty() && (
                preFdgVerdict.equals("BUY", true) ||
                immutableAuthority6513?.verdict?.equals("BUY", true) == true ||
                (ticketAuthority6564?.fdgAllowed == true && ticketAuthority6564.fdgVerdict.equals("BUY", true))
            )
        val liveLaneCloses7778: Int = if (modeUpper == "LIVE") try {
            com.lifecyclebot.engine.StrategyTelemetry.computeCleanLiveTerminalLeaderboard(limit = 1_500)
                .firstOrNull {
                    com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(it.strategy)
                        .equals(canonicalSelectedLane, true)
                }?.trades ?: 0
        } catch (_: Throwable) { 0 } else Int.MAX_VALUE
        val liveLearnedMature7778 = liveLaneCloses7778 >= 8
        val liveTerminalMature7778 = liveLaneCloses7778 >= 20

        fun blocked(log: String, reason: String, shadow: Boolean = false): OpenVerdict {
            try {
                val coolMs = cooldownMsFor(log, reason)
                if (coolMs > 0L) blockedCooldowns[laneKey(mint, lane)] = reason to (System.currentTimeMillis() + coolMs)
            } catch (_: Throwable) {}
            try {
                val detail = "attemptId=$attemptId symbol=${symbol} mint=${mint.take(10)} mode=$mode lane=$lane preFdg=$preFdgVerdict selectedLane=$selectedLane hardNo=${hardNoReasons.joinToString(prefix="[", postfix="]")} safetyTier=$safetyTier rugScore=$rug liquidityUsd=${liquidityUsd.toInt()} candidateVersion=$candidateVersion ${if (log.contains("FDG")) "fdgReason=$reason" else if (log.contains("V3")) "fatalReason=$reason" else if (log.contains("SIGNAL")) "signal=$signal" else "reason=$reason"}"
                ForensicLogger.lifecycle(log, detail)
                ForensicLogger.phase(ForensicLogger.PHASE.EXEC_GATE, symbol, "EXEC_GATE_BLOCK $detail")
                ForensicLogger.gate(ForensicLogger.PHASE.EXEC_GATE, symbol, allow = false, reason = reason)
            } catch (_: Throwable) {}
            if (liveSealedFdgBuy7778) {
                try {
                    PipelineHealthCollector.labelInc("LIVE_FDG_ALLOW_PRETICKET_REJECT_7778")
                    PipelineHealthCollector.labelInc("LIVE_FDG_ALLOW_PRETICKET_REJECT_7778_" + log.take(64))
                    ForensicLogger.lifecycle(
                        "LIVE_FDG_ALLOW_PRETICKET_REJECT_7778",
                        "attemptId=$attemptId mint=${mint.take(10)} lane=$canonicalSelectedLane liveN=$liveLaneCloses7778 log=$log reason=${reason.take(120)}",
                    )
                } catch (_: Throwable) {}
            }
            return OpenVerdict(false, reason, shadowOnly = shadow, logName = log, attemptId = attemptId)
        }

        fun dropped(log: String, reason: String): OpenVerdict {
            // V5.9.1476 (spec item 4) — PRE_FDG_NOT_BUY is a benign observation
            // (the candidate's last FDG verdict was WATCH/PROBE/NO_BUY, i.e. it was
            // never a real executable BUY intent). It was emitting a full forensic
            // lifecycle line EVERY loop for EVERY such candidate (590+/snapshot),
            // self-DOSing the log and inflating the EXEC funnel with non-buy noise.
            // Throttle the noisy emit to at most once per (mint,reason) per 60s while
            // STILL returning the block verdict + counters below. This does not change
            // any execution decision — purely log-volume / observability hygiene.
            val quietDrop = log == "EXEC_OPEN_DROPPED_PRE_FDG_NOT_BUY"
            val emitForensic = if (quietDrop) {
                val k = "${mint}_${log}"
                val now = System.currentTimeMillis()
                val last = preFdgDropDedupe[k] ?: 0L
                if (now - last >= 60_000L) { preFdgDropDedupe[k] = now; true } else false
            } else true
            try {
                if (emitForensic) {
                    val detail = "attemptId=$attemptId symbol=${symbol} mint=${mint.take(10)} mode=$mode lane=$lane preFdg=$preFdgVerdict selectedLane=$selectedLane hardNo=${hardNoReasons.joinToString(prefix="[", postfix="]")} safetyTier=$safetyTier rugScore=$rug liquidityUsd=${liquidityUsd.toInt()} candidateVersion=$candidateVersion reason=$reason"
                    ForensicLogger.lifecycle(log, detail)
                    ForensicLogger.phase(ForensicLogger.PHASE.EXEC_GATE, symbol, "EXEC_GATE_DROPPED $detail")
                }
            } catch (_: Throwable) {}
            // V5.9.1324 — P1-8 surgical: every executable-open drop emits a
            // NoTradeObservation row so dropped candidates remain trainable.
            try {
                val priceForObs = if (liquidityUsd > 0.0) 0.000001 else 0.0  // sentinel non-zero so the obs is admitted
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXEC_OPEN_DROPPED_ALL")
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXEC_OPEN_DROPPED_LANE|${(selectedLane.ifBlank { lane }).uppercase().take(24)}")
                if (priceForObs > 0.0) {
                    com.lifecyclebot.engine.learning.NoTradeObservationStore.recordBlock(
                        mint = mint,
                        symbol = symbol,
                        lane = selectedLane.ifBlank { lane },
                        scoreBand = "",
                        score = 0,
                        confidence = 0,
                        entryLiqUsd = liquidityUsd,
                        entryMcapUsd = 0.0,
                        entryPrice = priceForObs,
                        source = mode,
                        blockReason = "${log}_${reason.take(40)}",
                        verdictTag = "BLOCK_EXEC_OPEN_DROPPED",
                    )
                }
            } catch (_: Throwable) {}
            return OpenVerdict(false, reason, shadowOnly = true, logName = log, attemptId = attemptId)
        }

        val nowPre = System.currentTimeMillis()
        blockedCooldowns.entries.removeIf { it.value.second <= nowPre }
        blockedCooldowns[laneKey(mint, lane)]?.let { cd ->
            if (cd.second > nowPre) return OpenVerdict(false, "COOLDOWN_${cd.first}", shadowOnly = mode == "PAPER", logName = "EXEC_OPEN_BLOCKED_COOLDOWN", attemptId = attemptId)
        }

        if (modeUpper !in setOf("PAPER", "LIVE", "SHADOW")) {
            return blocked("EXEC_OPEN_BLOCKED_MODE_AUTHORITY", "MIXED_OR_UNKNOWN_MODE_$mode")
        }
        if (modeUpper == "LIVE" && RuntimeModeAuthority.isPaper()) {
            return blocked("EXEC_OPEN_BLOCKED_MODE_AUTHORITY", "LIVE_REQUEST_WHILE_RUNTIME_PAPER")
        }
        if (modeUpper == "PAPER" && RuntimeModeAuthority.isLive()) {
            return blocked("EXEC_OPEN_BLOCKED_MODE_AUTHORITY", "PAPER_REQUEST_WHILE_RUNTIME_LIVE")
        }

        // V5.0.6371 — OPEN-GATE SAME-MINT PAPER COOLDOWN.
        // 6370 correctly blocked cross-TokenState same-mint paper reopens inside
        // paperBuy(), but the runtime still showed 112
        // PAPER_SAME_MINT_ALREADY_OPEN_6370 blocks after candidates had already
        // burned executor/buy-path work. Check the global open registry here so
        // blocked() installs the normal per-(mint,lane) cooldown and stops churn.
        if (modeUpper == "PAPER") {
            val existingLayer6371 = try { EmergentGuardrails.getPositionLayer(mint) } catch (_: Throwable) { null }
            if (!existingLayer6371.isNullOrBlank()) {
                // V5.0.6402 §H — same-mint already open. Route through
                // SameMintCandidateEpoch6402 so the second, third … Nth
                // attempt on the same mint doesn't produce a full
                // lifecycle row on every gate. First hit gets the loud
                // block row; subsequent hits within the cooldown are
                // silently deduped into a single counter.
                val alreadyDeduped = try {
                    com.lifecyclebot.engine.truth.SameMintCandidateEpoch6402
                        .shouldSuppress(mint, sameMintAlreadyOpen = true)
                } catch (_: Throwable) { false }
                if (!alreadyDeduped) {
                    try {
                        PipelineHealthCollector.labelInc("EXEC_OPEN_SAME_MINT_ALREADY_OPEN_COOLDOWN_6371")
                        ForensicLogger.lifecycle(
                            "EXEC_OPEN_SAME_MINT_ALREADY_OPEN_COOLDOWN_6371",
                            "attemptId=$attemptId mint=${ForensicLogger.mintTag6978(mint)} symbol=$symbol existing=$existingLayer6371 requestedLane=$lane action=blocked_before_paper_buy",
                        )
                    } catch (_: Throwable) {}
                }
                return blocked("EXEC_OPEN_BLOCKED_SAME_MINT_ALREADY_OPEN_6371", "PAPER_SAME_MINT_ALREADY_OPEN_6371 existing=$existingLayer6371")
            }
        }

        // ──────────────────────────────────────────────────────────────────
        // V5.0.6683 — RESTORE SHADOW_TRAIN EXECUTION SEPARATION.
        // BucketExecutionState is the matured lane×score-bucket authority. Once a
        // bucket has enough canonical evidence to become SHADOW_TRAIN_ONLY, opening
        // another economic paper/live position would contradict the learner: reducing
        // size cannot improve headline WR because a micro loss is still a loss.
        // Keep discovery, qualification, tactic rotation and NoTradeObservation
        // learning alive, but do not turn this already-proven toxic bucket into a
        // canonical BUY until its learned bucket state recovers.
        run {
            val gateScore = state?.entryScore ?: -1
            if (gateScore >= 0 && isRealExecutionLane(canonicalSelectedLane)) {
                if (BucketExecutionState.isShadowTrainOnly(canonicalSelectedLane, gateScore) &&
                    !(liveSealedFdgBuy7778 && !liveTerminalMature7778)) {
                    try {
                        PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCKED_SHADOW_TRAIN_ONLY_6683")
                        PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCKED_SHADOW_TRAIN_ONLY_6683|${canonicalSelectedLane.uppercase().take(24)}")
                        ForensicLogger.lifecycle(
                            "EXEC_OPEN_BLOCKED_SHADOW_TRAIN_ONLY_6683",
                            "lane=$canonicalSelectedLane score=$gateScore mode=$modeUpper ${BucketExecutionState.describe(canonicalSelectedLane, gateScore)} attemptId=$attemptId action=shadow_train_counterfactual_no_economic_open"
                        )
                    } catch (_: Throwable) {}
                    return blocked(
                        "EXEC_OPEN_BLOCKED_SHADOW_TRAIN_ONLY_6683",
                        "SHADOW_TRAIN_ONLY_6683 lane=$canonicalSelectedLane score=$gateScore mode=$modeUpper ${BucketExecutionState.describe(canonicalSelectedLane, gateScore)}",
                        shadow = true,
                    )
                }
                if (BucketExecutionState.isShadowTrainOnly(canonicalSelectedLane, gateScore) &&
                    liveSealedFdgBuy7778 && !liveTerminalMature7778) {
                    try { PipelineHealthCollector.labelInc("LIVE_UNPROVEN_SHADOW_BUCKET_ADVISORY_7778") } catch (_: Throwable) {}
                }
            }
        }

        // V5.0.6489 — learned lane toxicity is evidence for existing
        // LiveProbabilityEngine/LaneAdaptiveDamping score+size shaping, never
        // a global executable veto. Preserve the full canonical lane in
        // telemetry so SHITCOIN is never collapsed to an ambiguous "S".
        run {
            val toxicShape6489 = try {
                com.lifecyclebot.engine.LiveProbabilityEngine.toxicShapeReason6489(canonicalSelectedLane)
            } catch (_: Throwable) { null }
            if (toxicShape6489 != null) {
                val fullLane6489 = canonicalSelectedLane.uppercase()
                try {
                    PipelineHealthCollector.labelInc("LEARNED_TOXIC_LANE_SOFT_SHAPED_6489|lane=$fullLane6489")
                    ForensicLogger.lifecycle(
                        "LEARNED_TOXIC_LANE_SOFT_SHAPED_6489",
                        "$toxicShape6489 lane=$fullLane6489 symbol=$symbol mint=${mint.take(10)} mode=$modeUpper attemptId=$attemptId action=allow_existing_bounded_shapers",
                    )
                } catch (_: Throwable) {}
            }
        }

        // V5.9.1375 — RE-ENTRY LOCKOUT (P0 #6). After a stop-loss on this mint /
        // symbol-family, refuse to re-open for >=10 min (or until cleared by a new
        // ATH). Kills the BUY->STOP_LOSS->BUY bleed loop. Fail-open. Learning paths
        // are upstream and unaffected; a blocked re-entry still emits a NoTradeObs.
        run {
            val fam = symbol.uppercase().trim().filter { it.isLetterOrDigit() }.take(8)
            // V5.9.1466 — ADAPTIVE lockout (spec item 9): same mint that stopped out
            // keeps the full lock; a DIFFERENT mint of the same family with materially
            // stronger confirmation (entryScore as the proxy here) gets a shorter floor.
            val candidateConf = (state?.entryScore ?: 0).toDouble()
            val lockDecision = ReEntryLockout.lockDecisionAdaptive(mint, fam, candidateConf)
            if (lockDecision != null) {
                if (lockDecision.sameMint) {
                    return blocked("EXEC_OPEN_BLOCKED_REENTRY_LOCKOUT", lockDecision.reason, shadow = true)
                }
                // V5.0.6036 — family-wide stop-loss lockouts are not hard safety. They
                // were top EXEC_GATE blocks in the 6030 live report and amputated volume
                // across different mints. Keep same-mint repeat-bleed protection hard;
                // soft-allow family-only hits so FDG/brain/safety can decide the trade.
                try {
                    ForensicLogger.lifecycle(
                        "EXEC_OPEN_REENTRY_FAMILY_SOFT_ALLOW_6036",
                        "symbol=$symbol mint=${mint.take(10)} family=$fam reason=${lockDecision.reason} conf=${candidateConf.toInt()} adaptive=${lockDecision.adaptiveFamily} remaining=${lockDecision.remainingSec}s attemptId=$attemptId",
                    )
                    PipelineHealthCollector.labelInc("EXEC_OPEN_REENTRY_FAMILY_SOFT_ALLOW_6036")
                } catch (_: Throwable) {}
            }
        }



        val pause = ToxicModeCircuitBreaker.currentEntryPause()
        if (pause.active && modeUpper == "LIVE") {
            ToxicModeCircuitBreaker.emitExecutionStateBlockedIfDue(symbol, "ExecutableOpenGate")
            // V5.0.3918 — revoke the FDG-stage ticket so recentAllowedAttemptId
            // returns null when the live circuit breaker blocks the open. Matches
            // RuntimePipelineGatesTest::live_circuit_breaker_blocks_before_
            // executable_open_allowed which asserts no allowed-attempt residue
            // survives a downstream blocking gate.
            try { allowedAttempts.remove(laneKey(mint, lane)) } catch (_: Throwable) {}
            // V5.0.8169 — since 7858 recentAllowedAttemptId reads executionTickets,
            // so the sealed LIVE ticket/intent for this mint+lane must go too
            // (same revocation as the causal-revalidation branch).
            revokeLiveSealOnBreaker8169(mint, setOf(requestedLane, canonicalSelectedLane))
            return blocked("EXEC_OPEN_BLOCKED_CIRCUIT_BREAKER", pause.reason.ifBlank { "CIRCUIT_BREAKER" })
        }
        if (pause.active && modeUpper == "PAPER") {
            try { ForensicLogger.lifecycle("PAPER_EXEC_CIRCUIT_PAUSE_BYPASSED", "symbol=$symbol lane=$lane reason=${pause.reason}") } catch (_: Throwable) {}
        }
        if (RuntimeConfigOverlay.isTradingPaused()) {
            return blocked("EXEC_OPEN_BLOCKED_RUNTIME_PAUSED", "RUNTIME_MITIGATION_PAUSE")
        }
        val currentCandidateVersion = currentCandidateVersion7626
        var immutableTicket = ticketAuthority6564
        if (immutableTicket != null && !ticketLive(immutableTicket)) {
            val expiredTicket7255 = immutableTicket
            immutableTicket = revalidateAndResealExpired6613(immutableTicket)
            if (immutableTicket == null) {
                // Do not retain an unrecoverable ticket as the newest authority:
                // every later scan would rediscover the same dead attempt and
                // never allow a newly versioned intent to become authoritative.
                revokeAttempt6514(expiredTicket7255.attemptId, expiredTicket7255.mint, expiredTicket7255.canonicalLane)
                try {
                    PipelineHealthCollector.labelInc("EXPIRED_TICKET_REVOKED_FOR_FRESH_CANDIDATE_7255")
                    ForensicLogger.lifecycle(
                        "EXPIRED_TICKET_REVOKED_FOR_FRESH_CANDIDATE_7255",
                        "attemptId=${expiredTicket7255.attemptId.take(28)} mint=${expiredTicket7255.mint.take(10)} lane=${expiredTicket7255.canonicalLane} action=no_cooldown_fresh_candidate_may_reenter",
                    )
                } catch (_: Throwable) {}
                return blocked("EXEC_OPEN_BLOCKED_STALE_TICKET", "EXPIRED_TICKET_ECONOMIC_REJECT_6614")
            }
        }
        val immutableFdgBuy6519 = immutableTicket?.fdgAllowed == true && immutableTicket.fdgVerdict.uppercase() == "BUY"
        val stateRequiresSolanaTokenMap6533 = immutableTicket?.requiresSolanaTokenMap ?: state?.requiresSolanaTokenMap ?: true
        val stateTokenMapRouteStatus = state?.tokenMapRouteStatus ?: "LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP"
        val stateTokenMapHydrationComplete = state?.tokenMapHydrationComplete == true
        val stateTokenMapExpectedOut = state?.tokenMapExpectedOut ?: 0.0
        val stateTokenMapProviderAttempts = state?.tokenMapProviderAttempts ?: 0

        if (BirdeyeBudgetGate.isEntryBudgetLockedDown()) {
            // V5.0.4167 — BIRDEYE LOCKDOWN MUST NEVER HALT TRADING.
            // Operator mandate (2026-06-26): "birdeye should not stop trading.
            // ever. we have more than enough data to cover birdeye." We have
            // DexScreener (96% sr), Helius (100% sr), Pyth, GeckoTerminal,
            // Jupiter quote, PumpPortal, and on-device caches as data
            // fallbacks for every metric Birdeye provides (price, liq, vol,
            // holders, security). Halting LIVE entry on a paid-API budget
            // event is a self-inflicted choke — soft-tag and proceed.
            // BirdeyeBudgetGate still throttles the SCANNER lane (saves CU)
            // and ProviderProofWalker still deprioritizes birdeye in
            // cascades — those remain active and are the correct way to
            // conserve budget. This gate is the ENTRY chokepoint and was
            // turning a budget event into a trading halt.
            try {
                if (modeUpper == "PAPER") {
                    ForensicLogger.lifecycle("PAPER_API_BUDGET_LOCKDOWN_BYPASSED", "symbol=$symbol lane=$lane source=$source")
                    PipelineHealthCollector.labelInc("PAPER_API_BUDGET_LOCKDOWN_BYPASSED")
                } else {
                    ForensicLogger.lifecycle(
                        "LIVE_BIRDEYE_LOCKDOWN_BYPASSED_4167",
                        "symbol=$symbol lane=$lane source=$source — fallback data (dexscreener/helius/pyth/geckoterminal) provides coverage"
                    )
                    PipelineHealthCollector.labelInc("LIVE_BIRDEYE_LOCKDOWN_BYPASSED_4167")
                }
            } catch (_: Throwable) {}
        }
        // V5.9.1230/V5.9.1568 — RC=1 is RugCheck PENDING/UNKNOWN, not a
        // confirmed rug. Upstream paper policy allows RC=1 so learning can
        // collect labelled outcomes. This must apply to ALL paper meme lanes,
        // not CYCLIC only: the live regression showed SHITCOIN/MEME fresh
        // launches stamped BLOCK_FATAL EXTREME_RUG_RISK_100 and then blocked
        // here even after FDG allowed execution. Live remains strict, and
        // confirmed RC=0 / structural fatal categories still hard-block.
        val paperRcPendingV3Fatal = modeUpper == "PAPER" && rug == 1 && (
            fatalReason.contains("EXTREME_RUG_CRITICAL_score=1", ignoreCase = true) ||
                fatalReason.contains("EXTREME_RUG_RISK", ignoreCase = true)
        )
        val paperModelRugFatal = modeUpper == "PAPER" && fatalReason.contains("EXTREME_RUG_RISK", ignoreCase = true)
        val paperLearnableV3Fatal = paperRcPendingV3Fatal || paperModelRugFatal
        if (immutableTicket == null && (v3Decision == "BLOCK_FATAL" || v3Decision == "BLOCKED" || band == "BLOCK_FATAL") && !paperLearnableV3Fatal) {
            return blocked("EXEC_OPEN_BLOCKED_FATAL_V3", fatalReason)
        }
        if (paperLearnableV3Fatal) {
            try {
                ForensicLogger.lifecycle(
                    "EXEC_OPEN_PAPER_LEARNABLE_V3_FATAL_BYPASSED",
                    "attemptId=$attemptId symbol=$symbol mint=${mint.take(10)} lane=$lane fatalReason=$fatalReason rugScore=$rug"
                )
            } catch (_: Throwable) {}
        }

        if (immutableTicket != null) {
            restoreExecStateFromFrozenSnapshot(
                immutableTicket,
                snapshotCandidateVersion = state?.candidateVersion ?: 0L,
                snapshotAuthorityVersion = immutableAuthority6513?.authorityVersion ?: 0L,
            )
            val ticketHardNo = immutableTicket.hardNoReasons.firstOrNull { trueHardTicketKill(it) }
            if (ticketHardNo != null) return blocked("EXEC_OPEN_BLOCKED_TICKET_HARD_SAFETY", ticketHardNo)
            val ticketRouteUpper = stateTokenMapRouteStatus.uppercase()
            val ticketNoRoute = ticketRouteUpper in setOf("NO_ROUTE", "TRUE_ZERO_LIQUIDITY")
            val ticketExecutableRoute = ticketRouteUpper in setOf("PUMPFUN_BONDING_CURVE_EXECUTABLE", "DEX_ROUTABLE")
            if (stateRequiresSolanaTokenMap6533 && liquidityUsd <= 0.0 && immutableTicket.liquidityUsd <= 0.0 && stateTokenMapHydrationComplete && ticketNoRoute && stateTokenMapProviderAttempts >= 2) return blocked("EXEC_OPEN_BLOCKED_TRUE_ZERO_LIQUIDITY", "TRUE_ZERO_LIQUIDITY")
            if (stateRequiresSolanaTokenMap6533 && liquidityUsd <= 0.0 && immutableTicket.liquidityUsd <= 0.0 && !ticketExecutableRoute) return blocked("EXEC_OPEN_DEFERRED_TOKEN_MAP", "LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP", shadow = true)
            try {
                ForensicLogger.lifecycle(
                    "EXEC_TICKET_RESTORED_IMMUTABLE",
                    "attemptId=$attemptId mint=${mint.take(10)} symbol=$symbol lane=$lane ticketLane=${immutableTicket.lane} ticketVersion=${immutableTicket.candidateVersion} currentVersion=$currentCandidateVersion preFdg=$preFdgVerdict"
                )
                PipelineHealthCollector.labelInc("EXEC_TICKET_RESTORED_IMMUTABLE")
            } catch (_: Throwable) {}
        } else candidateInvalidReason(
            state = state,
            selectedLane = selectedLane,
            requestedLane = lane,
            preFdgVerdict = preFdgVerdict,
            hardNoReasons = hardNoReasons,
            candidateVersion = candidateVersion,
            currentVersion = currentCandidateVersion,
            mode = mode,                          // V5.9.1496
            lastSafetyCheckMs = lastSafetyCheckMs, // V5.9.1496
            mint = mint,                          // V5.9.1496
            symbol = symbol,                      // V5.9.1496
            currentLiquidityUsd = liquidityUsd,    // V5.9.1559 live stale-WATCH restore
            currentSafetyTier = safetyTier,        // V5.9.1559 live stale-WATCH restore
        )?.let { (log, reason) ->
            if (log.contains("STALE_CANDIDATE")) {
                try { LaneExecutionCoordinator.releaseIfPrimary(mint, laneForRelease(selectedLane, lane), "CANDIDATE_STALE_DROPPED", candidateVersion = candidateVersion) } catch (_: Throwable) {}
                try { ForensicLogger.lifecycle("CANDIDATE_STALE_DROPPED", "mint=${mint.take(10)} symbol=$symbol lane=$lane selectedLane=$selectedLane candidateVersion=$candidateVersion currentVersion=$currentCandidateVersion") } catch (_: Throwable) {}
            }
            return dropped(log, reason)
        }
        if (immutableTicket == null && ticketAuthority6564 == null && immutableAuthority6513 == null && !selectedLaneMatchesRequest(selectedLane, lane)) {
            // V5.9.1499 — LANE-CONTENTION DEDUP (not lost volume). When two REAL
            // specialist lanes both qualify the same mint, LaneExecutionCoordinator
            // elects ONE primary (priority + recent-WR based, with upgrade-steal).
            // The non-primary lane's executor reaching here is CORRECT dedup — it
            // must NOT double-open the same mint under a second lane's sizing/exits.
            // Previously this logged as EXEC_OPEN_DROPPED_SELECTED_LANE_MISMATCH,
            // which read as silently-lost throughput in the funnel. Two changes:
            //   1) If the requesting lane happens to hold the primary (selected was a
            //      stale UNKNOWN/bucket), prefer the requester instead of dropping —
            //      this rescues genuine entries where state.selectedLane lagged.
            //   2) Otherwise emit it under a DEDUP label so it stops masquerading as
            //      lost volume; the primary lane still opens on its own pass.
            // Rescue case: state.selectedLane was never a real lane (stale
            // UNKNOWN/bucket) while the requester IS a real specialist — it is the
            // lane actually trying to open and nothing else holds authority, so let
            // it proceed. Otherwise this is genuine lane contention → dedup.
            val primaryHasAllowedHandoff = try { recentAllowedAttemptId(mint, canonicalSelectedLane, modeUpper) != null } catch (_: Throwable) { false }
            val rescueRequester = isRealExecutionLane(requestedLane) && (
                !isRealExecutionLane(rawSelectedLane) ||
                    // V5.9.1559 — unchoke: if lane election picked a primary but that
                    // primary never produced an executable handoff, blocking the
                    // requesting lane is lost volume, not dedup. Operator log:
                    // PRIMARY_MANIPULATED_LOST_SHITCOIN while the SHITCOIN/EXPRESS
                    // lane had can=true and the primary did not open.
                    //
                    // V5.0.6863 §THE_RESCUE_WAS_LIVE_ONLY — this carried
                    // `modeUpper == "LIVE" &&`. The reasoning behind it is not about
                    // mode at all: an elected primary that produces no handoff is a
                    // stalled election in either mode. Restricting the rescue to LIVE
                    // meant PAPER kept dropping those candidates as "dedup", which is
                    // lost learning volume — and it silently split the two books, so
                    // live opened trades paper would never have taken and paper's
                    // learned expectancy stopped describing what live actually does.
                    // That is the exact paper/live divergence the standing directive
                    // says must not exist.
                    !primaryHasAllowedHandoff
            )
            if (!rescueRequester) {
                return dropped("EXEC_OPEN_DEDUP_LANE_CONTENTION", "PRIMARY_${canonicalSelectedLane}_LOST_${requestedLane}")
            }
            if (isRealExecutionLane(requestedLane) && !primaryHasAllowedHandoff) {
                try {
                    ForensicLogger.lifecycle(
                        "LANE_CONTENTION_RESCUED_REQUESTER_6863",
                        "mode=$modeUpper mint=${mint.take(10)} symbol=$symbol selected=$canonicalSelectedLane requested=$requestedLane reason=primary_no_allowed_handoff"
                    )
                    PipelineHealthCollector.labelInc("LANE_CONTENTION_RESCUED_REQUESTER_6863_$modeUpper")
                } catch (_: Throwable) {}
            }
        }
        if (safetyTier.equals("UNKNOWN", true) && immutableTicket == null) {
            return blocked("EXEC_OPEN_BLOCKED_SAFETY_CONTEXT_MISSING", "PRE_FDG_SAFETY_CONTEXT_MISSING", shadow = mode == "PAPER")
        }
        // V5.9.1504 — RUG-CONTEXT STRICT FALLBACK (master throughput unblock).
        // Operator forensics 14:40: EVERY live candidate (incl. a 95%-pnl KNOWN
        // WINNER that FDG itself flagged "FAST APPROVE") was hard-blocked here
        // with missing rug context → 0/35 open, nothing could buy live.
        // Cause: rugcheck.xyz returns -1 (PENDING/no-report-yet) for essentially
        // every FRESH meme mint, and this gate treated rug<0 as an unconditional
        // LIVE hard-no — STRICTER than FDG, which already approves pending-rug
        // tokens via a STRICT safety fallback (liq+buy+vol floor). We now mirror
        // FDG: a CONFIRMED rug (rug==0) is always blocked; a PENDING rug (rug==-1)
        // is allowed THROUGH TO FDG only when it clears a hard safety floor, so
        // FDG makes the final call instead of the candidate dying pre-FDG.
        // Known-ruggers are still caught by the TokenBlacklist veto at liveBuy
        // (V5.9.1502) and -15% SL is unchanged.
        if (rug == 0 && modeUpper == "LIVE") {
            return blocked("EXEC_OPEN_BLOCKED_CONFIRMED_RUG", "PRE_FDG_CONFIRMED_RUG_SCORE_0", shadow = false)
        }
        if (rug < 0 && modeUpper == "LIVE") {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_PENDING_RUG_CONTEXT_SOFT_ALLOWED",
                    "attemptId=$attemptId symbol=$symbol mint=${mint.take(10)} lane=$lane liq=${liquidityUsd.toInt()} safety=$safetyTier fdgCan=$fdgCan ticket=${immutableTicket != null}"
                )
                PipelineHealthCollector.labelInc("LIVE_PENDING_RUG_CONTEXT_SOFT_ALLOWED")
            } catch (_: Throwable) {}
        }
        if (stateRequiresSolanaTokenMap6533 && liquidityUsd <= 0.0) {
            val routeUpper = stateTokenMapRouteStatus.uppercase()
            val executableTokenMap = routeUpper == "PUMPFUN_BONDING_CURVE_EXECUTABLE" || routeUpper == "DEX_ROUTABLE"
            val routeNoRoute = routeUpper in setOf("NO_ROUTE", "TRUE_ZERO_LIQUIDITY")
            val trueZeroTokenMap = stateTokenMapHydrationComplete && routeNoRoute && stateTokenMapExpectedOut <= 0.0 && stateTokenMapProviderAttempts >= 2
            if (!trueZeroTokenMap && !executableTokenMap) {
                try {
                    ForensicLogger.lifecycle(
                        "TOKEN_MAP_PENDING",
                        "attemptId=$attemptId mint=${mint.take(10)} symbol=$symbol stage=ExecutableOpenGate route=$stateTokenMapRouteStatus providers=$stateTokenMapProviderAttempts expectedOut=$stateTokenMapExpectedOut action=defer_not_zero_liquidity",
                    )
                    PipelineHealthCollector.labelInc("TOKEN_MAP_PENDING")
                } catch (_: Throwable) {}
                return blocked("EXEC_OPEN_DEFERRED_TOKEN_MAP", "LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP", shadow = true)
            }
            if (trueZeroTokenMap) {
                return blocked("EXEC_OPEN_BLOCKED_TRUE_ZERO_LIQUIDITY", "TRUE_ZERO_LIQUIDITY", shadow = false)
            }
        }
        if (fdgCan == true && hardNoReasons.isEmpty() && immutableTicket == null &&
            ticketAuthority6564 == null && immutableAuthority6513 == null) {
            // V5.0.6739 §SEALING_RACE_DEFER — 5.0.6738 dump surfaced
            // FDG_ALLOW_WITHOUT_EXEC_INTENT = 8 (all PAPER, shadow-only).
            // Root cause: `fdgCan` at line 1701 can be true from an
            // existing provisional `state` (`provisionalState6513 =
            // existingState`) whose updatedAtMs was stamped by the FDG
            // notify path a few ms before ExecutionDecisionSnapshot6510
            // seals the immutable authority. When the gate runs inside
            // that window the counter fires an alarming
            // AUTHORITY_INVARIANT_FAILURE for what is a routine race.
            //
            // Discriminator restricted to PAPER MODE. LIVE has no
            // synthetic provisional-state path; if LIVE hits this branch,
            // it is a real integrity violation and must remain visible
            // (RuntimePipelineGatesTest.direct_lane_synthesizes_missing_
            // final_candidate_only_with_safe_liquid_context locks this).
            val paperMode = mode.equals("PAPER", true)
            val stateAgeMs = state?.updatedAtMs?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE
            // V5.0.7219 §THE_DISCRIMINATOR_WAS_A_STOPWATCH_WHERE_IT_SHOULD_HAVE
            // BEEN_AN_IDENTITY.
            //
            // 6739 decided "is this a benign race or a real integrity breach"
            // by asking whether the provisional state was stamped in the last
            // 500ms. 500 was a guess, and it does not describe the danger. The
            // danger 6739's own comment names is the FDG notify path updating
            // `state` before ExecutionDecisionSnapshot6510 seals the authority
            // FOR THE SAME CANDIDATE. What makes waiting safe is therefore not
            // that the state is fresh — it is that the state is about THIS
            // candidate. A stale seal belonging to a DIFFERENT candidateVersion
            // is the thing that must never be waited for, and age cannot tell
            // those apart: a slow cycle makes a same-version state look guilty,
            // and a fast one makes a cross-version state look innocent.
            //
            // The operator's 5.0.7217 run shows the cost of the stopwatch:
            // FDG_ALLOW_WITHOUT_EXECUTION_INTENT_6519=13 raising
            // AUTHORITY_INVARIANT_FAILURE for candidates whose seal simply took
            // longer than 500ms, on a device whose maintenance tasks were
            // measured at up to 11067ms in the same snapshot.
            //
            // Version identity replaces the timer. Age is kept, as telemetry,
            // because it is the number that would justify a timer if one were
            // ever needed again — and it is now recorded rather than acted on.
            // V5.0.7220 §I_COMPARED_THE_WRONG_PAIR_AND_THE_COUNTER_SAID_SO.
            //
            // 7219 replaced 6739's stopwatch with `state.candidateVersion ==
            // candidateVersion`. The operator's 5.0.7219 snapshot returned the
            // verdict on that immediately:
            //
            //   FDG_ALLOW_SEALING_RACE_DEFERRED_6739        0
            //   FDG_ALLOW_STATE_VERSION_MISMATCH_7219      34
            //   FDG_ALLOW_SEAL_NEVER_LANDED_7219            0
            //   FDG_ALLOW_WITHOUT_ANY_STATE_7219            0
            //
            // 34 of 34, and the deferral never once fired. Two things follow.
            //
            // First, 6739's diagnosis was wrong: this was never a timing race.
            // Not one case was a seal arriving late — every single one is a
            // version disagreement, which no length of stopwatch would have
            // fixed.
            //
            // Second, MY comparison was wrong. At line 2425 `candidateVersion`
            // is resolved as
            //   immutableAuthority6513?.candidateVersion
            //     ?: electedCandidateVersion6494.takeIf { it > 0 }
            //     ?: state?.candidateVersion
            // and in THIS branch immutableAuthority6513 is null by the enclosing
            // condition. So `candidateVersion` here is the LANE ELECTION's
            // version, and I compared the FDG state against it. Those two are
            // different authorities; requiring them to agree is not the identity
            // test the situation calls for, and it is why the deferral is dead
            // code in the shipped build.
            //
            // The question the gate actually needs answered is: does the FDG
            // allow on `state` describe the candidate that is live RIGHT NOW?
            // That is state.candidateVersion against
            // LaneExecutionCoordinator.candidateVersionFor(mint) — resolved as
            // currentCandidateVersion at line 2646. If they agree, the allow is
            // current and the missing seal is worth waiting one cycle for. If
            // they do not, a newer candidate has superseded this one and
            // blocking is correct, because the right answer is for the new
            // candidate to be gated on its own FDG verdict rather than for this
            // stale allow to be honoured.
            //
            // All four versions are now logged so the remaining cases name
            // themselves. The AUTHORITY_INVARIANT_FAILURE alarm below is left
            // exactly as it is, deliberately: if the 34 become deferrals that
            // then execute, that counter falls to zero on its own and I will
            // have learned it without having suppressed anything. Changing the
            // discriminator and the alarm in one build would make the next
            // snapshot unreadable.
            val stateVersion7220 = state?.candidateVersion ?: 0L
            val stateDescribesCurrent7220 =
                state != null && stateVersion7220 > 0L && stateVersion7220 == currentCandidateVersion
            val sameCandidateState7219 = stateDescribesCurrent7220
            val deferKey7219 = "${laneKey(mint, lane)}|$stateVersion7220"
            val priorDeferrals7219 = sealingRaceDeferrals7219[deferKey7219] ?: 0
            // V5.0.7383 — the bounded sealing-race deferral applies to live as well:
            // waiting one cycle for the seal spends nothing, and the bound still
            // raises the invariant for a seal that never lands.
            if (sameCandidateState7219 &&
                priorDeferrals7219 < MAX_SEALING_RACE_DEFERRALS_7219
            ) {
                sealingRaceDeferrals7219[deferKey7219] = priorDeferrals7219 + 1
                if (sealingRaceDeferrals7219.size > 4096) {
                    try { sealingRaceDeferrals7219.clear() } catch (_: Throwable) {}
                }
                try {
                    PipelineHealthCollector.labelInc("FDG_ALLOW_SEALING_RACE_DEFERRED_6739")
                    PipelineHealthCollector.labelInc("FDG_ALLOW_SEALING_RACE_DEFERRED_7219_ATTEMPT_${priorDeferrals7219 + 1}")
                    ForensicLogger.lifecycle(
                        "FDG_ALLOW_SEALING_RACE_DEFERRED_6739",
                        "attemptId=$attemptId mint=${mint.take(10)} symbol=$symbol lane=$canonicalSelectedLane " +
                            "stateAgeMs=$stateAgeMs stateVersion=$stateVersion7220 currentVersion=$currentCandidateVersion " +
                            "gateCandidateVersion=$candidateVersion electedVersion=$electedCandidateVersion6494 " +
                            "deferral=${priorDeferrals7219 + 1}/$MAX_SEALING_RACE_DEFERRALS_7219 cooldownMs=0 " +
                            "action=defer_and_regate_next_cycle_fdg_allow_is_for_the_current_candidate paper=$paperMode",
                    )
                } catch (_: Throwable) {}
                return blocked(
                    "EXEC_OPEN_DEFERRED_SEALING_RACE_6739",
                    "FDG_ALLOW_SEALING_RACE_DEFERRED_6739",
                    shadow = true,
                )
            }
            // V5.0.7279 §A SUPERSEDED ALLOW IS CLEARED, NOT ALARMED.
            //
            // 7220 left the alarm in place to learn which of four causes the
            // mismatch had. Three snapshots answered: 5.0.7278 shows
            // FDG_ALLOW_STATE_SUPERSEDED_BY_NEWER_CANDIDATE_7220=232 against
            // 232 total, zero for the other three, and it follows
            // EXPIRED_TICKET_REVOKED_FOR_FRESH_CANDIDATE_7255=398 exactly: the
            // ticket sealed for the allow expired unexecuted (the launch had no
            // canonical mark — fixed at intake this build), 7255 revoked it, and
            // the provisional state kept fdgCan=true under the dead version for
            // its ten-minute TTL, so every later gate on the mint re-raised an
            // integrity alarm for a routine expiry. The stale allow is dropped
            // from the state here so the next cycle gates the current candidate
            // on its own verdict; the remaining three causes still alarm.
            // V5.0.7383 — live too. The paper-only guard sent every superseded live
            // allow down to AUTHORITY_INVARIANT_FAILURE, which set a 30s (mint, lane)
            // cooldown (COOLDOWN_FDG_ALLOW_WITHOUT_EXECUTION_INTENT_6519 = 35 on
            // 5.0.7382) and refused the NEWER candidate its own verdict. Dropping a
            // stale allow can only remove permission, never grant it.
            if (state != null && stateVersion7220 > 0L &&
                currentCandidateVersion > 0L && stateVersion7220 < currentCandidateVersion
            ) {
                try {
                    put(mint) { old ->
                        (old ?: state).copy(fdgCan = false, fdgAllowedAtMs7276 = 0L, updatedAtMs = System.currentTimeMillis())
                    }
                    PipelineHealthCollector.labelInc("FDG_ALLOW_STATE_SUPERSEDED_BY_NEWER_CANDIDATE_7220")
                    PipelineHealthCollector.labelInc("FDG_ALLOW_SUPERSEDED_STALE_STATE_CLEARED_7279")
                    ForensicLogger.lifecycle(
                        "FDG_ALLOW_SUPERSEDED_STALE_STATE_CLEARED_7279",
                        "attemptId=$attemptId mint=${mint.take(10)} symbol=$symbol lane=$canonicalSelectedLane " +
                            "stateVersion=$stateVersion7220 currentVersion=$currentCandidateVersion stateAgeMs=$stateAgeMs " +
                            "action=stale_allow_dropped_current_candidate_regated_next_cycle",
                    )
                } catch (_: Throwable) {}
                return blocked(
                    "EXEC_OPEN_DEFERRED_STALE_ALLOW_CLEARED_7279",
                    "FDG_ALLOW_SUPERSEDED_STALE_STATE_CLEARED_7279",
                    shadow = true,
                )
            }
            // V5.0.7219 — the invariant path merged three different faults into
            // one counter, so six builds of FDG_ALLOW_WITHOUT_EXECUTION_INTENT
            // could not say which had occurred. Split before raising it.
            try {
                when {
                    state == null ->
                        PipelineHealthCollector.labelInc("FDG_ALLOW_WITHOUT_ANY_STATE_7219")
                    !sameCandidateState7219 -> {
                        // Umbrella kept so the 34 stays diffable against 7219.
                        PipelineHealthCollector.labelInc("FDG_ALLOW_STATE_VERSION_MISMATCH_7219")
                        // V5.0.7220 — and the split, so "version mismatch" stops
                        // being one number for three different disagreements.
                        // A superseded candidate is routine churn; a divergent
                        // election receipt or a zero version is not.
                        PipelineHealthCollector.labelInc(
                            when {
                                stateVersion7220 <= 0L ->
                                    "FDG_ALLOW_STATE_VERSION_ZERO_7220"
                                currentCandidateVersion <= 0L ->
                                    "FDG_ALLOW_CURRENT_VERSION_ZERO_7220"
                                stateVersion7220 < currentCandidateVersion ->
                                    "FDG_ALLOW_STATE_SUPERSEDED_BY_NEWER_CANDIDATE_7220"
                                else ->
                                    "FDG_ALLOW_STATE_AHEAD_OF_CURRENT_7220"
                            },
                        )
                    }
                    priorDeferrals7219 >= MAX_SEALING_RACE_DEFERRALS_7219 ->
                        PipelineHealthCollector.labelInc("FDG_ALLOW_SEAL_NEVER_LANDED_7219")
                    else ->
                        PipelineHealthCollector.labelInc("FDG_ALLOW_WITHOUT_INTENT_LIVE_MODE_7219")
                }
            } catch (_: Throwable) {}
            try {
                PipelineHealthCollector.labelInc("AUTHORITY_INVARIANT_FAILURE")
                PipelineHealthCollector.labelInc("EXEC_AUTHORITY_STATE_MISMATCH")
                // ExecutionSpineAcceptanceWindow6647 watches this exact
                // counter.  Previously the violation only appeared as a gate
                // reason, so smoke acceptance could report a false clean zero.
                PipelineHealthCollector.labelInc("FDG_ALLOW_WITHOUT_EXEC_INTENT")
                try { PipelineHealthCollector.labelInc("FDG_ALLOW_WITHOUT_EXEC_INTENT_LANE_6727_${canonicalSelectedLane.uppercase()}") } catch (_: Throwable) {}
                // V5.0.7096 — this line named the symptom and none of the three
                // lookups that produced it, so six builds could not tell whether the
                // authority was never sealed, sealed under another candidate version,
                // or sealed and refused. Carry all three facts.
                val anyIntentForMint7096 = try { activeExecutionIntent6519(modeUpper, mint, 0L) } catch (_: Throwable) { null }
                ForensicLogger.lifecycle(
                    "AUTHORITY_INVARIANT_FAILURE",
                    "attemptId=$attemptId mint=${mint.take(10)} candidateVersion=$candidateVersion currentVersion=$currentCandidateVersion " +
                        "authorityVersionUsed=$authorityCandidateVersion6513 stateVersion=${state?.candidateVersion} " +
                        "anySealedIntent=${anyIntentForMint7096 != null} sealedIntentVersion=${anyIntentForMint7096?.candidateVersion} " +
                        "sealedIntentLane=${anyIntentForMint7096?.canonicalLane} sealedIntentDecision=${anyIntentForMint7096?.finalDecision6613} " +
                        "requestedLane=$requestedLane selectedLane=$canonicalSelectedLane preFdg=$preFdgVerdict " +
                        "reason=FDG_ALLOW_WITHOUT_EXECUTION_INTENT_6519 stateAgeMs=$stateAgeMs",
                )
            } catch (_: Throwable) {}
            return blocked("AUTHORITY_INVARIANT_FAILURE", "FDG_ALLOW_WITHOUT_EXECUTION_INTENT_6519", shadow = mode == "PAPER")
        }
        if (immutableAuthority6513 != null && immutableTicket == null && (
                immutableAuthority6513.authoritativeSignal != "BUY" ||
                immutableAuthority6513.verdict != "BUY")) {
            try {
                PipelineHealthCollector.labelInc("AUTHORITY_INVARIANT_FAILURE")
                PipelineHealthCollector.labelInc("EXEC_AUTHORITY_STATE_MISMATCH")
                ForensicLogger.lifecycle("AUTHORITY_INVARIANT_FAILURE", "attemptId=$attemptId mint=${mint.take(10)} ticketLane=$canonicalSelectedLane authorityLane=${immutableAuthority6513.executionLane} authorityVersion=${immutableAuthority6513.authorityVersion} candidateVersion=${immutableAuthority6513.candidateVersion} currentVersion=$currentCandidateVersion verdict=${immutableAuthority6513.verdict} signal=${immutableAuthority6513.authoritativeSignal}")
            } catch (_: Throwable) {}
            return blocked("AUTHORITY_INVARIANT_FAILURE", "IMMUTABLE_AUTHORITY_NOT_CURRENT", shadow = mode == "PAPER")
        }
        val canonicalExecutableIntent6509 = canonicalExecutableIntent6509(
            fdgCan = fdgCan,
            preFdgVerdict = preFdgVerdict,
            hardNoReasons = hardNoReasons,
        )
        // V5.0.6608 §SEALED_ENVELOPE_INVARIANT (operator directive Feb 2026:
        //   "After FDG BUY: UNKNOWN is an invariant failure. EXEC MUST
        //    consume this envelope. EXEC MUST NOT re-read a mutable
        //    V3/base/lane signal and convert the sealed BUY to UNKNOWN/
        //    WAIT."). Operator's post-6606 dump captured 156×
        //   EXEC_GATE/SIGNAL_NOT_BUY:UNKNOWN against 296 FDG allows —
        //   52% of allowed candidates were being vetoed here by a stale
        //   or empty mutable signal even though FDG had already sealed
        //   BUY intent via immutableAuthority6513 / ticketAuthority6564.
        //   Fix: recognise the sealed envelope explicitly. If EITHER
        //   authority is present AND carries a BUY/PROBE_ONLY verdict
        //   with no hardNoReasons, the executor takes the diagnostic-
        //   ignore path — the mutable raw `signal` may be UNKNOWN or
        //   stale but the SEALED verdict is authoritative. The pre-
        //   existing conditions (`immutableFdgBuy6519 ||
        //   canonicalExecutableIntent6509`) missed this because they
        //   required either `immutableTicket` (a specific
        //   ExecutionIntent object) or the state's `preFdgVerdict` to
        //   equal BUY/PROBE_ONLY. `immutableAuthority6513` and
        //   `ticketAuthority6564` are ALSO valid seals; they just
        //   weren't consulted here.
        val sealedBuyIntent6608 = try {
            val immAuth6608 = immutableAuthority6513
            val immAuthSealed6608 = immAuth6608 != null && immAuth6608.verdict.uppercase() == "BUY"
            val ticketSealed6608 = ticketAuthority6564?.fdgAllowed == true &&
                ticketAuthority6564.fdgVerdict.uppercase() == "BUY" &&
                ticketAuthority6564.hardNoReasons.isEmpty()
            (immAuthSealed6608 || ticketSealed6608) && hardNoReasons.isEmpty()
        } catch (_: Throwable) { false }
        if (!signal.equals("BUY", true) && !signal.equals("EXECUTE", true)) {
            try { com.lifecyclebot.engine.truth.CanonicalFdgBuyStamp6508.reportMismatch(mint, signal, candidateVersion) } catch (_: Throwable) {}
            if (immutableFdgBuy6519 && !stateRequiresSolanaTokenMap6533) {
                try {
                    PipelineHealthCollector.labelInc("CROSS_ASSET_LEGACY_SIGNAL_DIVERGENCE_6554")
                    ForensicLogger.lifecycle("CROSS_ASSET_LEGACY_SIGNAL_DIVERGENCE_6554", "mint=${mint.take(16)} symbol=$symbol canonical=BUY legacy=${signal.ifBlank { "UNKNOWN" }} action=diagnostic_only")
                } catch (_: Throwable) {}
            }
            if (immutableFdgBuy6519 || canonicalExecutableIntent6509 || sealedBuyIntent6608) {
                try {
                    PipelineHealthCollector.labelInc("EXEC_RAW_SIGNAL_DIAGNOSTIC_IGNORED_6509")
                    if (sealedBuyIntent6608 && !immutableFdgBuy6519 && !canonicalExecutableIntent6509) {
                        // This is the exact set of 156 events the operator
                        // captured — sealed intent existed but was previously
                        // vetoed by SIGNAL_NOT_BUY:UNKNOWN.
                        PipelineHealthCollector.labelInc("EXEC_SEALED_ENVELOPE_HONOURED_6608")
                        ForensicLogger.lifecycle(
                            "EXEC_SEALED_ENVELOPE_HONOURED_6608",
                            "mint=${mint.take(10)} symbol=$symbol signal=${signal.ifBlank { "UNKNOWN" }} " +
                                "immAuth=${immutableAuthority6513?.verdict} ticketFdg=${ticketAuthority6564?.fdgVerdict} " +
                                "candidateVersion=$candidateVersion action=honour_sealed_buy_over_mutable_signal",
                        )
                    }
                    ForensicLogger.lifecycle("EXEC_RAW_SIGNAL_DIAGNOSTIC_IGNORED_6509", "symbol=$symbol mint=${mint.take(10)} signal=${signal.ifBlank { "UNKNOWN" }} preFdg=$preFdgVerdict authority=${when { immutableFdgBuy6519 -> "IMMUTABLE_EXECUTION_INTENT_6519"; canonicalExecutableIntent6509 -> "PRE_EXEC_FDG"; else -> "SEALED_ENVELOPE_6608" }}")
                } catch (_: Throwable) {}
            } else if (mutableSignalCanVeto6519(immutableTicket, signal)) {
                try {
                    if (fdgCan == true || immutableAuthority6513 != null || ticketAuthority6564 != null)
                        PipelineHealthCollector.labelInc("EXEC_SIGNAL_UNKNOWN_AFTER_ANY_AUTHORITY_ALLOW")
                } catch (_: Throwable) {}
                // Invariant counter: any veto reaching this point after any
                // seal signal should be zero once upstream owner election
                // stops dropping the seal. Operator: FDG_BUY_TO_EXEC_UNKNOWN
                // must be 0.
                try {
                    if (fdgCan == true) {
                        PipelineHealthCollector.labelInc("FDG_BUY_TO_EXEC_UNKNOWN_6608")
                        ForensicLogger.lifecycle(
                            "FDG_BUY_TO_EXEC_UNKNOWN_6608",
                            "mint=${mint.take(10)} symbol=$symbol signal=${signal.ifBlank { "UNKNOWN" }} " +
                                "fdgCan=$fdgCan preFdg=$preFdgVerdict hardNos=$hardNoReasons " +
                                "candidateVersion=$candidateVersion action=invariant_failure_no_seal_available",
                        )
                    }
                } catch (_: Throwable) {}
                val typedNoIntent6615 = if (signal.isBlank() || signal.equals("UNKNOWN", true))
                    "NO_EXECUTION_INTENT" else "SIGNAL_NOT_ACTIONABLE:${signal.uppercase()}"
                return blocked("EXEC_OPEN_BLOCKED_NO_EXECUTION_INTENT_6615", typedNoIntent6615, shadow = mode == "PAPER")
            }
        }
        if (fdgCan != true) {
            return blocked("EXEC_OPEN_BLOCKED_FDG_FINAL", fdgReason, shadow = mode == "PAPER")
        }
        // V5.0.3915 — only confirmed rug is a final-open hard block. Low/nonzero
        // RC scores are risk penalties, not mechanical impossibility.
        if (rug == 0) {
            return blocked("EXEC_OPEN_BLOCKED_RUG_SCORE", "RC_SCORE_0", shadow = mode == "PAPER")
        }
        if (fdgCan == false) {
            return blocked("EXEC_OPEN_BLOCKED_FDG_FINAL", fdgReason, shadow = mode == "PAPER")
        }
        if ((v3Decision == "WATCH" || band == "WATCH" || v3Decision == "DECISION_WATCH") && fdgCan != true) {
            // V5.9.1097 — WATCH is a soft V3 timing opinion, not a hard finality veto.
            // Pre-1093 doctrine allowed FDG-approved lane probes through WATCH to preserve
            // throughput/learning. 1093 accidentally made WATCH block every executable open,
            // causing TREASURY/BLUECHIP/etc to report EXEC_OPEN_BLOCKED_SIGNAL_WAIT forever.
            return blocked("EXEC_OPEN_BLOCKED_SIGNAL_WAIT", "DECISION_WATCH", shadow = mode == "PAPER")
        }
        if ((signal.equals("WAIT", ignoreCase = true) || fdgReason.contains("WAIT", ignoreCase = true)) && fdgCan != true) {
            return blocked("EXEC_OPEN_BLOCKED_SIGNAL_WAIT", signal.ifBlank { fdgReason }, shadow = mode == "PAPER")
        }
        // V5.0.6909 — route admission through the LEARNED overload. Both this
        // site and the BotService pre-entry producer called the 3-arg gate(),
        // which reaches only the losing-streak damper, so
        // LearnedAdmissionAuthority6846 was unreachable from either admission
        // boundary and the learned intelligence had no vote at all. See
        // LearnedAdmissionInputs6909 for the full writeup.
        //
        // CACHE ORDERING MATTERS HERE. The pre-entry producer runs BEFORE FDG
        // stamps entryScore, so its evaluation lands in score band S00 with no
        // cohort evidence, fails the maturity test and always returns ALLOW.
        // Simply reusing that cached ALLOW would have left this entire wiring
        // inert — the same "authority exists but never bites" failure being
        // fixed. So:
        //   * a cached NON-ALLOW is authoritative and reused (a denial must
        //     not churn, and re-evaluating would also re-spend the cohort
        //     probe budget);
        //   * a cached ALLOW is re-evaluated here IF a real score now exists,
        //     because this is the first boundary that can judge the candidate
        //     against the cohort it actually belongs to.
        val cachedEntryDecision6909 = entryAuthority6487[authorityKey6487(mint, candidateVersion)]
        val scoreNow6909 = entryScoreFor6909(mint)
        val mustReevaluate6909 = cachedEntryDecision6909 == null ||
            (cachedEntryDecision6909?.verdict == com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.ALLOW && scoreNow6909 > 0)
        val effectiveEntryDecision6487 = if (sealedEntryAuthority7846(immutableAuthority6513, ticketAuthority6564)) {
            sealedEntryAllow7846
        } else if (!mustReevaluate6909) {
            cachedEntryDecision6909!!
        } else try {
            admissionForCandidate(mint, lane, mode, candidateVersion, source, scoreNow6909).also {
                entryAuthority6487[authorityKey6487(mint, candidateVersion)] = it
            }
        } catch (_: Throwable) {
            com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Decision(
                com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.DENY_LOSING_STREAK, 0.0, "gate_error_fail_closed_6487",
            )
        }
        if (effectiveEntryDecision6487.verdict !in setOf(
                com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.ALLOW,
                com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.Verdict.ALLOW_PROBE,
            )) {
            try { PipelineHealthCollector.labelInc("EXEC_GATE_BLOCKED_ENTRY_AUTHORITY_6487") } catch (_: Throwable) {}
            return blocked("EXEC_OPEN_BLOCKED_ENTRY_AUTHORITY_6487", effectiveEntryDecision6487.reason, shadow = true)
        }
        if (isShadowReadOnlyLane6487(lane) && immutableAuthority6513 == null) {
            return blocked("EXEC_OPEN_BLOCKED_SHADOW_LANE_6487", "${lane.uppercase()}_READ_ONLY", shadow = true)
        }
        val execKey = attemptId.ifBlank { canonicalExecutionKey(mint, mode = mode, side = "BUY", lane = lane) }
        // V5.0.6491 — FINALITY PRECHECK IS NOT EXECUTION AUTHORIZATION.
        // TradeAuthorizer can inspect safety before canonical size exists, but it
        // may not claim occupancy, publish a ticket, or emit EXEC_OPEN_ALLOWED.
        // FinalExecutionPermit supplies resolved size and is the first authority
        // allowed to cross this boundary.
        val minExecutable6491 = if (modeUpper == "PAPER")
            com.lifecyclebot.engine.truth.OrderSizeResolver6441.paperExecutableMinimumSol() else 0.001
        // V5.0.6731 §PAPER_LEDGER_DIVERGENCE_HARD_STOP — operator report:
        // "accounting drift across the trading decks. balances no longer
        // align." Deferred Fault #3 from 6727 that has now spread across
        // meme/crypto/perps. Reconciliation surgery has been reverted
        // twice (Fire-A) because paper journal replay uses multiple
        // internal decimal representations. Rather than attempt state
        // healing (proven high-risk), this hard-stop BLOCKS new
        // admissions when parity diverges beyond threshold — exits are
        // NOT touched so the coordinator drains and ledger converges
        // naturally as sells complete.
        if (modeUpper == "PAPER") {
            val ledgerVerdict6731 = try {
                com.lifecyclebot.engine.truth.PaperLedgerDivergenceGuard6731.evaluate()
            } catch (_: Throwable) { null }
            if (ledgerVerdict6731 != null && !ledgerVerdict6731.allow) {
                try {
                    PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCK_TAXONOMY_${ledgerVerdict6731.reason}")
                    ForensicLogger.lifecycle(
                        "EXEC_OPEN_BLOCKED_PAPER_LEDGER_DIVERGENCE_6731",
                        "attemptId=$execKey mint=${mint.take(10)} sym=$symbol reason=${ledgerVerdict6731.reason} cashΔ=${ledgerVerdict6731.cashDelta} openCostΔ=${ledgerVerdict6731.openCostDelta} realizedΔ=${ledgerVerdict6731.realizedDelta} posGap=${ledgerVerdict6731.positionCountGap} tag=${ledgerVerdict6731.divergenceTag} action=block_until_ledger_reconciles",
                    )
                } catch (_: Throwable) {}
                return blocked(
                    "EXEC_OPEN_BLOCKED_PAPER_LEDGER_DIVERGENCE_6731",
                    "reason=${ledgerVerdict6731.reason} cashΔ=${"%.4f".format(ledgerVerdict6731.cashDelta)}",
                    shadow = true,
                )
            }
        }
        // V5.0.6727 §EXIT_THROUGHPUT_BACK_PRESSURE — 6726 dump: 200 opens,
        // cash 0.0040 SOL, 19 min of exec silence while SCAN and FDG
        // continued churning. Root: buy admission had no hard back-
        // pressure on saturation. Consult the canonical authority BEFORE
        // any allocation math so the pipeline short-circuits cleanly
        // instead of spamming EXEC_DEFERRED_SLOT_HEALTH / MEME_TURNOVER_
        // PRESSURE_DEFER thousands of times per cycle. Exits are not
        // touched — the coordinator continues to drain inventory —
        // admission just pauses until it's safe to open again.
        val throughputVerdict6727 = try {
            // V5.0.7962 — then the last routable live slot goes to the better cell (CellAllocator7962).
            CellAllocator7962.throughput7962(modeUpper, lane, mint)
        } catch (_: Throwable) { null }
        if (throughputVerdict6727 != null && !throughputVerdict6727.allow) {
            try {
                PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCK_TAXONOMY_${throughputVerdict6727.reason}")
                ForensicLogger.lifecycle(
                    "EXEC_OPEN_BLOCKED_EXIT_THROUGHPUT_6727",
                    "attemptId=$execKey mint=${mint.take(10)} sym=$symbol mode=$modeUpper lane=$lane reason=${throughputVerdict6727.reason} open=${throughputVerdict6727.openPositions} cash=${throughputVerdict6727.cashSol} equity=${throughputVerdict6727.equitySol} cashRatio=${throughputVerdict6727.cashRatio}",
                )
            } catch (_: Throwable) {}
            return blocked(
                "EXEC_OPEN_BLOCKED_EXIT_THROUGHPUT_6727",
                "reason=${throughputVerdict6727.reason} open=${throughputVerdict6727.openPositions} cashRatio=${"%.4f".format(throughputVerdict6727.cashRatio)}",
                shadow = true,
            )
        }
        // V5.0.6728 §ADAPTIVE_CONSENSUS_HARD_VETO — 6727 diagnostic:
        // LLM says BLOCK: Recent string of losses detected → action=
        // ignored_no_hard_veto. Brain Consensus 82.2% SOFT_BLOCK, zero
        // HARD_BLOCK. Unified Policy bias -0.83, still executing.
        // Every advisory subsystem correctly identifies the toxic state
        // and publishes an advisory; nobody hard-blocks. The 6728
        // consensus authority reads the aggregate of raised signals
        // and returns hardVeto=true when >=3 subsystems agree. Wire
        // it here so admission actually honors the collective verdict.
        val adaptiveVeto6728 = try {
            com.lifecyclebot.engine.truth.AdaptiveVetoConsensusAuthority6728.evaluate(modeUpper, canonicalSelectedLane, mint)
        } catch (_: Throwable) { null }
        if (adaptiveVeto6728 != null && adaptiveVeto6728.hardVeto) {
            try {
                PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCK_TAXONOMY_ADAPTIVE_CONSENSUS_HARD_VETO_6728")
                ForensicLogger.lifecycle(
                    "EXEC_OPEN_BLOCKED_ADAPTIVE_CONSENSUS_6728",
                    "attemptId=$execKey mint=${mint.take(10)} sym=$symbol mode=$modeUpper lane=$lane quorum=${adaptiveVeto6728.quorum} active=[${adaptiveVeto6728.activeSignals.joinToString(",") { it.name }}]",
                )
            } catch (_: Throwable) {}
            return blocked(
                "EXEC_OPEN_BLOCKED_ADAPTIVE_CONSENSUS_6728",
                "quorum=${adaptiveVeto6728.quorum} signals=${adaptiveVeto6728.activeSignals.size}",
                shadow = true,
            )
        }
        // V5.0.6727 §COHORT_TERMINAL_SUPPRESSOR — 6726 dump: EXPRESS 4.3%
        // WR with 39 admissions, MOONSHOT 0% WR still executable. The
        // 6725 soft-advisory tier is not enough — advisory is being seen
        // and not acted on with sufficient force. This tier HARD-blocks
        // admission for terminal (N>=20, WR<5%) cohorts at the specific
        // (mode, lane, band) triple. Non-meme lanes fail open (crypto/
        // perps parity contract preserved — cross-asset never hard-blocks
        // at admission).
        val entryScoreForBand6727 = try {
            states[mint]?.entryScore ?: -1
        } catch (_: Throwable) { -1 }
        if (entryScoreForBand6727 >= 0) {
            val band6727 = com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.scoreBand(entryScoreForBand6727)
            val terminalBlock6727 = try {
                com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715
                    .terminalCohortSuppressionForBand(modeUpper, lane, band6727)
            } catch (_: Throwable) { null }
            if (terminalBlock6727 != null && !(liveSealedFdgBuy7778 && !liveTerminalMature7778)) {
                try {
                    PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCK_TAXONOMY_TERMINAL_COHORT_SUPPRESSED_6727")
                    PipelineHealthCollector.labelInc("COHORT_TERMINAL_SUPPRESSED_6727_${lane.uppercase()}_${band6727}")
                    ForensicLogger.lifecycle(
                        "EXEC_OPEN_BLOCKED_TERMINAL_COHORT_6727",
                        "attemptId=$execKey mint=${mint.take(10)} sym=$symbol mode=$modeUpper lane=$lane score=$entryScoreForBand6727 band=$band6727 wr=${"%.1f".format(terminalBlock6727.winRatePct)}% n=${terminalBlock6727.decidedCount} reason=chronic_cohort_under_5pct_wr_over_20_decided",
                    )
                } catch (_: Throwable) {}
                return blocked(
                    "EXEC_OPEN_BLOCKED_TERMINAL_COHORT_6727",
                    "lane=$lane band=$band6727 wr=${"%.1f".format(terminalBlock6727.winRatePct)}% n=${terminalBlock6727.decidedCount}",
                    shadow = true,
                )
            }
            if (terminalBlock6727 != null && liveSealedFdgBuy7778 && !liveTerminalMature7778) {
                try { PipelineHealthCollector.labelInc("LIVE_UNPROVEN_TERMINAL_COHORT_ADVISORY_7778") } catch (_: Throwable) {}
            }
        }
        // V5.0.7522 — the immutable ExecutionIntent owns the exact size for
        // this candidate/attempt. The legacy mint-level seal is only a fallback
        // when no immutable ticket exists. A mint can have a newer candidate
        // sized before an older ticket executes; allowing that newer mint seal
        // to overwrite the older ticket's resolvedSize cross-contaminates two
        // independently FDG-sealed attempts and is exactly what the 7518
        // EXEC_SIZE_AUTHORITY_MISMATCH_6497 population exposed.
        //
        // Preserve the negative precheck sentinel: a caller that has not reached
        // executable sizing remains SIZE_PENDING and cannot borrow a stale seal.
        val immutableResolvedSize7522 = immutableTicket?.resolvedSize
            ?.takeIf { it.isFinite() && it > 0.0 }
        val authoritativeSize6497 = if (preResolvedSizeSol6490 < 0.0) {
            preResolvedSizeSol6490
        } else if (immutableTicket != null && immutableResolvedSize7522 != null) {
            try {
                val mutableMintSeal7522 = com.lifecyclebot.engine.truth.SealedOrderSizeAuthority6497.sealedSize(mint)
                if (mutableMintSeal7522 != null &&
                    kotlin.math.abs(mutableMintSeal7522 - immutableResolvedSize7522) >
                        maxOf(1e-6, immutableResolvedSize7522 * 0.05)
                ) {
                    PipelineHealthCollector.labelInc("MINT_SEAL_IGNORED_IMMUTABLE_INTENT_7522")
                    ForensicLogger.lifecycle(
                        "MINT_SEAL_IGNORED_IMMUTABLE_INTENT_7522",
                        "attemptId=${immutableTicket.attemptId.take(28)} mint=${mint.take(10)} " +
                            "ticketSize=$immutableResolvedSize7522 mintSeal=$mutableMintSeal7522 " +
                            "action=immutable_attempt_size_wins",
                    )
                }
            } catch (_: Throwable) {}
            immutableResolvedSize7522
        } else {
            try {
                com.lifecyclebot.engine.truth.SealedOrderSizeAuthority6497
                    .authoritativeSize(mint, preResolvedSizeSol6490.coerceAtLeast(0.0))
            } catch (_: Throwable) { preResolvedSizeSol6490.coerceAtLeast(0.0) }
        }
        val effectiveResolvedSize6497 = authoritativeSize6497
        if (effectiveResolvedSize6497 < 0.0) {
            try {
                PipelineHealthCollector.labelInc("EXEC_OPEN_PRECHECK_SIZE_PENDING_6491")
                ForensicLogger.lifecycle("EXEC_OPEN_PRECHECK_SIZE_PENDING_6491", "attemptId=$execKey mint=${mint.take(10)} symbol=$symbol mode=$modeUpper lane=$lane action=safety_precheck_only_no_claim_no_ticket_no_allow")
            } catch (_: Throwable) {}
            return OpenVerdict(false, "SIZE_PENDING_PRECHECK_ONLY_6491", shadowOnly = true,
                logName = "EXEC_OPEN_PRECHECK_SIZE_PENDING_6491", attemptId = execKey)
        }
        if (!com.lifecyclebot.engine.truth.OrderSizeResolver6441.meetsMinimum6491(effectiveResolvedSize6497, minExecutable6491)) {
            // V5.0.6579 §P0-d — block reason must be a concrete taxonomy,
            // never merely 'resolvedSize=<positive number>'. Operator
            // directive: BELOW_MIN_NOTIONAL / NO_AVAILABLE_CAPITAL / LANE_CAP.
            val taxonomyReason6579 = when {
                effectiveResolvedSize6497 <= 0.0 -> "SIZE_ZERO_UNPRICED_INTAKE"
                effectiveResolvedSize6497 < minExecutable6491 -> "BELOW_MIN_NOTIONAL"
                else -> "SIZE_BELOW_MIN_EXECUTABLE"
            }
            try { PipelineHealthCollector.labelInc("EXEC_OPEN_BLOCK_TAXONOMY_${taxonomyReason6579}_6579") } catch (_: Throwable) {}
            return blocked("EXEC_OPEN_BLOCKED_SIZE_NOT_EXECUTABLE_6491",
                "taxonomy=$taxonomyReason6579 resolvedSize=$effectiveResolvedSize6497 minimum=$minExecutable6491 sealedSize=${try { com.lifecyclebot.engine.truth.SealedOrderSizeAuthority6497.sealedSize(mint) } catch (_: Throwable) { null }}", shadow = true)
        }
        // V5.0.6661 - Validate immutable authority before claiming the
        // mint/version or publishing any allowed-attempt residue. Previously
        // a missing/misaligned intent claimed this key first, returned from
        // final bind, and caused the later correctly sealed attempt to die as
        // ONE_EXECUTABLE_BUY_PER_MINT_VERSION.
        //
        // V5.0.6673 §EXEC_INTENT_SYNTHESIS_FROM_SEALED_AUTHORITY (Fire B).
        // Operator dump Feb 2026 showed 682× EXEC_INTENT_MISSING_AT_FINAL_
        // BIND_6519 blocks in one session — every one of them past the
        // upstream FDG_ALLOW_WITHOUT_EXECUTION_INTENT_6519 check (which fires
        // when all three of immutableTicket/ticketAuthority6564/immutable
        // Authority6513 are null). Root cause: the owner-election path
        // frequently publishes `ticketAuthority6564` OR `immutableAuthority
        // 6513` without also materialising the parallel ExecutionIntent
        // object that this final bind hard-requires. Fix: synthesize a
        // minimal ExecutionIntent from the strongest available sealed
        // authority so the same executable envelope carries through to the
        // executor. Fail-back to the original block only when NO seal
        // exists in any form (the upstream check catches this case first).
        val fdgIntent6519 = immutableTicket ?: run {
            val synthLane6673 = canonicalSelectedLane.ifBlank { lane }
            val synthSize6673 = effectiveResolvedSize6497.coerceAtLeast(0.0)
            val synthVerdict6673 = when {
                ticketAuthority6564?.fdgAllowed == true &&
                    ticketAuthority6564.fdgVerdict.uppercase() == "BUY" &&
                    ticketAuthority6564.hardNoReasons.isEmpty() -> ticketAuthority6564.fdgVerdict.uppercase()
                immutableAuthority6513?.verdict?.uppercase() == "BUY" &&
                    immutableAuthority6513?.authoritativeSignal == "BUY" -> immutableAuthority6513!!.verdict.uppercase()
                sealedBuyIntent6608 -> "BUY"
                else -> ""
            }
            if (synthVerdict6673.isBlank()) {
                return blocked("AUTHORITY_INVARIANT_FAILURE", "EXEC_INTENT_MISSING_AT_FINAL_BIND_6519", shadow = mode == "PAPER")
            }
            val synthSource6673 = when {
                ticketAuthority6564 != null -> "TICKET_AUTHORITY_6564"
                immutableAuthority6513 != null -> "IMMUTABLE_AUTHORITY_6513"
                else -> "SEALED_ENVELOPE_6608"
            }
            val synthAuthorityVersion6673 = immutableAuthority6513?.authorityVersion
                ?: ticketAuthority6564?.authorityVersion
                ?: 6673L
            val synthCandidateId6673 = "$mint:$candidateVersion"
            val synthesized = ExecutionIntent(
                attemptId = execKey,
                candidateId = synthCandidateId6673,
                candidateVersion = candidateVersion,
                mint = mint,
                mode = modeUpper,
                canonicalLane = synthLane6673,
                fdgVerdict = synthVerdict6673,
                fdgAllowed = true,
                authorityVersion = synthAuthorityVersion6673,
                resolvedSize = synthSize6673,
                createdAt = System.currentTimeMillis(),
                symbol = symbol,
                copyEntry9311 = CopySignalAttribution9311.capture(mint, modeUpper, candidateVersion),
                effectiveEntryScore7256 = state?.entryScore
                    ?: immutableAuthority6513?.score?.toInt()
                    ?: ticketAuthority6564?.effectiveEntryScore7256
                    ?: -1,
                primaryLane = synthLane6673,
                authoritativeSignal = "BUY",
                safetyVerdict = safetyTier,
                fdgReason = "SYNTHESIZED_FROM_${synthSource6673}",
                diagnosticSignal = signal.ifBlank { "UNKNOWN" },
                safetyTier = safetyTier,
                liquidityUsd = liquidityUsd,
                rugScore = rug,
                hardNoReasons = hardNoReasons,
                requiresSolanaTokenMap = stateRequiresSolanaTokenMap6533,
            )
            try {
                PipelineHealthCollector.labelInc("EXEC_INTENT_SYNTHESIZED_FROM_SEAL_6673")
                PipelineHealthCollector.labelInc("EXEC_INTENT_SYNTHESIZED_FROM_${synthSource6673}_6673")
                ForensicLogger.lifecycle(
                    "EXEC_INTENT_SYNTHESIZED_FROM_SEAL_6673",
                    "attemptId=$execKey mint=${mint.take(10)} symbol=$symbol lane=$synthLane6673 " +
                        "sealSource=$synthSource6673 verdict=$synthVerdict6673 " +
                        "resolvedSize=$synthSize6673 candidateVersion=$candidateVersion " +
                        "action=carry_seal_through_final_bind_no_block",
                )
            } catch (_: Throwable) {}
            synthesized
        }
        // V5.0.6715 — TRADE-ONE CAUSAL FINALITY. This is intentionally
        // immediately before executable-claim publication: all safety/FDG/size
        // checks have passed, but no economic-open residue exists yet.
        if (fdgIntent6519.attemptId != execKey) {
            try { com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.transferStamp(fdgIntent6519.attemptId, execKey) } catch (_: Throwable) {}
        }
        val causalScore6715 = state?.entryScore
            ?: immutableAuthority6513?.score?.toInt()
            ?: try {
                com.lifecyclebot.engine.truth.ExecutionDecisionSnapshot6510
                    .currentForMint(mint, candidateVersion, modeUpper)?.score?.toInt()
            } catch (_: Throwable) { null }
            ?: -1
        val causalAdmission6715 = try {
            com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.admit(
                execKey, mint, modeUpper, canonicalSelectedLane, causalScore6715,
            )
        } catch (_: Throwable) {
            com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.Admission(false, "CAUSAL_AUTHORITY_EXCEPTION_6715", forceRevalidate = true)
        }
        if (!causalAdmission6715.allowed) {
            if (causalAdmission6715.forceRevalidate) {
                // Re-evaluate the owner policy, not the previously cached verdict.
                FinalDecisionGate.invalidateCandidate6734(mint)
                clearRetryPending6548(mint, "CAUSAL_REVALIDATION_6734", execKey)
                clearRetryPending6548(mint, "CAUSAL_REVALIDATION_6734", fdgIntent6519.attemptId)
                allowedAttempts.entries.removeIf { it.value.first == execKey || it.value.first == fdgIntent6519.attemptId }
                executionTickets.remove(fdgIntent6519.attemptId)
                executionTickets.remove(execKey)
                activeExecutionIntents6519.entries.removeIf { it.value.attemptId == fdgIntent6519.attemptId || it.value.attemptId == execKey }
            }
            return blocked(
                "EXEC_OPEN_BLOCKED_CAUSAL_FEEDBACK_6715",
                causalAdmission6715.reason,
                shadow = modeUpper == "PAPER",
            )
        }

        val claimKey6487 = executableClaimKey6487(modeUpper, mint, candidateVersion)
        val priorClaim6487 = executableBuyClaim6487.putIfAbsent(claimKey6487, execKey)
        if (priorClaim6487 != null && priorClaim6487 != execKey) {
            try { com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.releaseAttempt(execKey) } catch (_: Throwable) {}
            try {
                PipelineHealthCollector.labelInc("EXEC_BUY_MINT_VERSION_DUPLICATE_SUPPRESSED_6487")
                ForensicLogger.lifecycle("EXEC_BUY_MINT_VERSION_DUPLICATE_SUPPRESSED_6487", "mint=${mint.take(10)} symbol=$symbol lane=$lane version=$candidateVersion winner=$priorClaim6487 loser=$execKey")
            } catch (_: Throwable) {}
            return blocked("EXEC_OPEN_DEDUP_MINT_VERSION_6487", "ONE_EXECUTABLE_BUY_PER_MINT_VERSION", shadow = true)
        }
        val now = System.currentTimeMillis()
        openRequests.entries.removeIf { now - it.value > ALLOWED_ATTEMPT_TTL_MS }
        val laneAttemptKey = laneKey(mint, lane)
        val prior = openRequests.putIfAbsent(execKey, now)
        if (prior != null && now - prior <= ALLOWED_ATTEMPT_TTL_MS) {
            // V5.9.1182 — same approved attempt is idempotent, not a hard block.
            // The execution chain can legally touch finality multiple times:
            // TradeAuthorizer/FinalExecutionPermit/Executor wrappers all verify the
            // same attemptId before side effects. Counting that as DUPLICATE_EXECUTION_KEY
            // inflates block telemetry and can starve the handoff even though no second
            // candidate/book is being opened. Different/stale attempts still block below.
            val allowed = allowedAttempts[laneAttemptKey] ?: allowedAttempts[mint.trim()]
            if (allowed?.first == execKey && now - allowed.second <= ALLOWED_ATTEMPT_TTL_MS) {
                try {
                    val detail = "attemptId=$execKey symbol=${symbol} mint=${mint.take(10)} mode=$mode lane=$lane source=$source ageMs=${now - prior} candidateVersion=$candidateVersion"
                    ForensicLogger.lifecycle("EXEC_OPEN_IDEMPOTENT_RECHECK", detail)
                    ForensicLogger.phase(ForensicLogger.PHASE.EXEC_GATE, symbol, "EXEC_GATE_ALLOW_RECHECK $detail")
                } catch (_: Throwable) {}
                return restorePenalties[execKey] ?: OpenVerdict(true, "finality_clear_recheck", attemptId = execKey)
            }
            try { TradeOutcomeLedger.recordSuppressedDuplicateOpen() } catch (_: Throwable) {}
            try {
                val detail = "attemptId=$execKey symbol=${symbol} mint=${mint.take(10)} mode=$mode lane=$lane selectedLane=$selectedLane source=$source ageMs=${now - prior} candidateVersion=$candidateVersion"
                ForensicLogger.lifecycle("EXEC_OPEN_DUPLICATE_SUPPRESSED", detail)
                ForensicLogger.phase(ForensicLogger.PHASE.EXEC_GATE, symbol, "EXEC_GATE_DUPLICATE_SUPPRESSED $detail")
            } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.truth.CausalFeedbackAuthority6715.releaseAttempt(execKey) } catch (_: Throwable) {}
            return OpenVerdict(false, "DUPLICATE_EXECUTION_KEY_SUPPRESSED", shadowOnly = true, logName = "EXEC_OPEN_DUPLICATE_SUPPRESSED", attemptId = execKey)
        }
        try {
            allowedAttempts[laneAttemptKey] = execKey to System.currentTimeMillis()
            allowedAttempts[mint.trim()] = execKey to System.currentTimeMillis()
            if (executionTickets[execKey] == null) {
                publishTicket(
                    fdgIntent6519.copy(
                        attemptId = execKey,
                        resolvedSize = effectiveResolvedSize6497.coerceAtLeast(0.0),
                    )
                )
            } else {
                // V5.0.7807 — ticket already registered at seal time under this
                // same attemptId: stamp its TICKET lineage here (Field Manual L337).
                executionTickets[execKey]?.let { existing7807 -> mirrorExistingTicket7807(existing7807) }
            }
            if (modeUpper == "LIVE") PipelineHealthCollector.labelInc("LIVE_FDG_ALLOW_TICKET_PUBLISHED_7778")
        } catch (ticketEx: Throwable) {
            try {
                PipelineHealthCollector.labelInc("LIVE_FDG_ALLOW_TICKET_PUBLISH_EXCEPTION_7778")
                ForensicLogger.lifecycle(
                    "LIVE_FDG_ALLOW_TICKET_PUBLISH_EXCEPTION_7778",
                    "attemptId=$execKey mint=${mint.take(10)} lane=$canonicalSelectedLane error=${ticketEx.javaClass.simpleName}:${ticketEx.message.orEmpty().take(100)}",
                )
            } catch (_: Throwable) {}
        }
        val allowedVerdict = OpenVerdict(
            true,
            if (restorePenalty.reason == "NONE") "finality_clear" else "LIVE_RESTORE_PENALTY_EXEC:${restorePenalty.reason}",
            attemptId = execKey,
            scorePenalty = restorePenalty.scorePenalty,
            sizeMultiplier = restorePenalty.sizeMultiplier,
            restoreReason = restorePenalty.reason,
            liquidityOverrideUsd = restorePenalty.liquidityOverrideUsd,
        )
        if (restorePenalty.reason != "NONE") {
            try { restorePenalties[execKey] = allowedVerdict } catch (_: Throwable) {}
        }
        try {
            // V5.0.6506 §P0-1 — EXEC_NON_BUY_INTENT_INVARIANT counter.
            // Executable-open construction may ONLY proceed with canonical
            // BUY intent. If the caller reached EXEC_GATE_ALLOW while the
            // upstream signal is anything other than BUY (or a legacy
            // BUY-equivalent), we bump the invariant-fail counter so it
            // stays visible in the dump. This does NOT change the current
            // flow — the ExecutableOpenGate remains the last safety
            // validation, not a garbage collector. The counter surfaces
            // any producer that leaked non-BUY intent into the gate.
            val canonicalBuy6506 = signal.trim().uppercase() in setOf("BUY", "EXECUTE", "PROBE_ONLY", "PROBE")
            if (!canonicalBuy6506) {
                PipelineHealthCollector.labelInc("EXEC_NON_BUY_INTENT_INVARIANT_FAIL_6506")
                ForensicLogger.lifecycle(
                    "EXEC_NON_BUY_INTENT_INVARIANT_FAIL_6506",
                    "attemptId=$execKey mint=${mint.take(10)} symbol=$symbol lane=$lane " +
                        "signal=${signal.ifBlank { "UNKNOWN" }} preFdg=$preFdgVerdict source=$source " +
                        "action=continue_with_diagnostic_only",
                )
            }
            val detail = "attemptId=$execKey symbol=${symbol} mint=${mint.take(10)} mode=$mode lane=$lane source=$source preFdg=$preFdgVerdict selectedLane=$selectedLane hardNo=[] candidateVersion=$candidateVersion v3Decision=$v3Decision fdgCan=${fdgCan ?: "unknown"} fdgReason=$fdgReason safetyTier=$safetyTier rugScore=$rug liquidityUsd=${liquidityUsd.toInt()} signal=$signal band=$band restorePenalty=${restorePenalty.reason} sizeMult=${restorePenalty.sizeMultiplier}"
            ForensicLogger.lifecycle("EXEC_OPEN_REQUEST", detail)
            ForensicLogger.lifecycle("EXEC_GATE_ALLOW", detail)
            ForensicLogger.phase(ForensicLogger.PHASE.EXEC_GATE, symbol, "EXEC_GATE_ALLOW $detail")
            ForensicLogger.gate(ForensicLogger.PHASE.EXEC_GATE, symbol, allow = true, reason = "finality_clear")
            ForensicLogger.lifecycle("EXEC_OPEN_ALLOWED", "attemptId=$execKey symbol=${symbol} mint=${mint.take(10)} mode=$mode lane=$lane reason=finality_clear candidateVersion=$candidateVersion")
            // V5.0.6508 §P0-1 — CANONICAL FDG BUY STAMP.
            // Successful BUY reached EXEC_GATE_ALLOW. Consume any prior
            // stamp (so a re-entry starts fresh) and stamp the CURRENT
            // decision so any concurrent snapshot restoration that
            // fires an UNKNOWN signal at this mint bumps the
            // EXEC_SIGNAL_AUTHORITY_MISMATCH_6508 counter.
            try {
                com.lifecyclebot.engine.truth.CanonicalFdgBuyStamp6508.consume(mint)
                com.lifecyclebot.engine.truth.CanonicalFdgBuyStamp6508.stamp(
                    mint = mint,
                    symbol = symbol,
                    canonicalLane = lane,
                    decisionId = execKey,
                    candidateVersion = candidateVersion,
                )
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}
        return allowedVerdict
    }
}
