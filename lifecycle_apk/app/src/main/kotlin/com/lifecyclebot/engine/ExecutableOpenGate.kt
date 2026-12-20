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
        val base58 = Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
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
        val crossAsset = Regex("^[a-z0-9]{2,16}\\|[A-Za-z0-9_\\-.:/@]{1,100}$")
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
     *  2) otherwi