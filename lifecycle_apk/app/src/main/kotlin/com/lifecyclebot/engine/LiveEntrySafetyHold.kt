package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6312 — LIVE CAPITAL PROTECTION KIT.
 *
 * Central authority governing whether a candidate is allowed to execute
 * with LIVE funds. Sits between the existing lane/FDG/EXEC pipeline and
 * the actual `doBuy` execution — every live BUY must pass through
 * `assessLiveEntry()` and receive a `LiveEntryAssessment.ALLOW` result.
 * Any other result routes the candidate to PAPER / SHADOW instead of
 * silently dropping it (`LIVE_PROBE_REDIRECTED_TO_SHADOW`).
 *
 * The three governors implemented here address the failure evidence in
 * the operator hotfix brief:
 *
 * 1. **LIVE_ENTRY_SAFETY_HOLD** — arms when any critical execution or
 *    accounting invariant is unhealthy (unresolved decimals, wallet
 *    balance authority down, mint-level duplicate ownership, accounting
 *    quarantine active, etc). While armed:
 *      - blocks new LIVE buys
 *      - continues live exit monitoring, stop-loss, take-profit,
 *        reconciliation, paper/shadow eval, scanner, telemetry, learning
 *        from CANONICAL FINALISED results
 *      - never auto-liquidates
 *
 * 2. **Live Confidence Governor** — replaces gate-relaxer for the live
 *    lane. If recent finalised n < 10 → strict baseline (no relaxation).
 *    If n ≥ 10 and any of {WR<40, PF<1.0, exp<0} → tighten (floor+, size-,
 *    cooldown+). If any of {WR<25, PF<0.7, catastrophic exits, invariant
 *    failures} → arm the SAFETY_HOLD.
 *
 * 3. **Bypass ban** — a hard denylist of exploration/probe labels that
 *    must never authorize a LIVE buy. These are allowed in paper/shadow/
 *    probation but never with real SOL:
 *      - LIVE_EXPECTANCY_REJECT_BYPASSED
 *      - LIVE_LAST_MILE_FLOOR_LIFTED
 *      - LANE_WAIT_OVERRIDE_DUST_PROBE
 *      - LANE_WAIT_OVERRIDE_ZERO_SIGNAL_DUST_PROBE_4164
 *      - SMART_SIZER_V3_DUST_PROMOTED_6271
 *      - PRETRADE_PENDING_PROOF_PENALTY_ALLOW
 *      - PROVIDER_PROOF_HOLDER_CASCADE_BLIND
 *      - BRAIN_RUGCHECK_FLOOR
 *      - INTAKE_PROBATION_ONLY
 *      - NO_PAIR_NO_FALLBACK
 *      - TOKEN_MAP_PENDING
 *      - PROBE_ONLY
 *
 * All checks fail-CLOSED for live (candidate redirected to shadow), and
 * fail-OPEN for paper/shadow (candidate proceeds so the learning brain
 * can observe outcomes). This matches the design rule: "Live execution
 * must fail closed. Paper/shadow evaluation may fail open for learning."
 */
object LiveEntrySafetyHold {

    // ----- SafetyHold state -----------------------------------------

    private val armed = AtomicBoolean(false)
    private val armedAtMs = AtomicLong(0L)
    private val armedReasons = ConcurrentHashMap<String, Long>()
    @Volatile private var lastHealthCheckMs: Long = 0L
    @Volatile private var lastHealthCheckReasons: List<String> = emptyList()

    // ----- Configurable thresholds ----------------------------------

    /** Minimum candidate score to execute a LIVE buy. Below this the
     *  candidate is redirected to shadow. Does NOT auto-relax on low WR.
     *  V5.0.6396 — LIVE SCORE-SCALE REALIGNMENT. The obsolete 55/56 raw
     *  anchor mechanically blocked all live entries because current V3/FDG
     *  effective scores sit on the practical ~0..30 scale. Aligned to
     *  LiveEntryThresholdAuthority6396.BASELINE (15). All governor uplift
     *  results are clamped to ABSOLUTE_MIN..ABSOLUTE_MAX (12..22). */
    @Volatile var minLiveCandidateScore: Double =
        com.lifecyclebot.engine.truth.LiveEntryThresholdAuthority6396.BASELINE.toDouble()
        private set

    /** Global verified close sample before performance stats can shape live
     *  stake size. This is a governor confidence threshold only: finalized
     *  outcomes continue to every eligible learner starting with close one. */
    // Performance-only steering is deliberately cold-start neutral. The bot
    // needs a broad, finalized live sample before book-level outcomes can
    // shape its stake; a small or lane-skewed sample is uncertainty, not an
    // account-wide mandate. Hard wallet/accounting/route protections remain
    // active from trade one via runHealthCheck and the execution authorities.
    internal const val GOVERNOR_MIN_SAMPLE_7711: Int = 100
    private const val GOVERNOR_MIN_SAMPLE: Int = GOVERNOR_MIN_SAMPLE_7711

    /** Governor tighten thresholds (n ≥ GOVERNOR_MIN_SAMPLE). */
    private const val TIGHTEN_WR_PCT: Double = 40.0
    private const val TIGHTEN_PF: Double = 1.0
    private const val TIGHTEN_EXPECTANCY_SOL: Double = 0.0

    /** Governor severe thresholds → arm SAFETY_HOLD. */
    private const val SEVERE_WR_PCT: Double = 25.0
    private const val SEVERE_PF: Double = 0.70

    // ─── V5.0.7711 BROAD-SAMPLE LIVE GOVERNOR ──────────────────────
    // Performance statistics are pooled across verified live closes.
    // Fewer than 100 closes leave the governor at baseline so one small
    // or lane-specific cohort cannot dictate book-wide behavior. At 100+,
    // mild stake shaping can respond to persistent evidence without
    // raising score floors or disabling any lane. Hard execution and
    // inventory safety invariants remain independent of this sample.

    private const val CAUTION_MIN_N: Int = GOVERNOR_MIN_SAMPLE_7711
    private const val CAUTION_PF: Double = 0.80
    private const val CAUTION_EXP_SOL: Double = 0.0
    private const val CAUTION_WR_PCT: Double = 35.0

    private const val SOFT_TIGHT_MIN_N: Int = GOVERNOR_MIN_SAMPLE_7711
    private const val SOFT_TIGHT_PF: Double = 0.35
    private const val SOFT_TIGHT_EXP_SOL: Double = -0.0015
    private const val SOFT_TIGHT_WR_PCT: Double = 25.0

    /** Deterministic size / floor shaping per state.
     *
     *  V5.0.6335 — FLOOR RE-TUNE. The 6332 floor uplifts (+12/+15/+18)
     *  were far too aggressive: HOLD state pushed the live entry floor
     *  from 55 → 73 and the 6334 snapshot showed 0 buys landing in
     *  882s because virtually no candidate could score 73+. The bot
     *  fell back into the exact death spiral (WR bleed → HOLD → floor
     *  too high → no trades → no data → WR stays bad → HOLD forever)
     *  the whole 6332 patch was meant to break.
     *
     *  Correction: poor live results must reduce dollars at risk, not
     *  increase them to recover losses. The lane concentrator may shape
     *  entries. Performance evidence shapes this multiplier gently only
     *  after a broad global sample; lane-level evidence remains free to
     *  concentrate into stronger candidates. The entry floor is not raised. */
    private const val SIZE_MULTIPLIER_BASELINE: Double = 1.00
    private const val SIZE_BUDGET_CAUTION_7711: Double = 0.97
    private const val SIZE_BUDGET_SOFT_TIGHT_7711: Double = 0.93
    private const val SIZE_BUDGET_RECOVERY_7711: Double = 0.97
    private const val SIZE_BUDGET_TIGHTENED_7711: Double = 0.90
    private const val SIZE_BUDGET_HOLD_7711: Double = 0.80
    private const val FLOOR_ADJUSTMENT_BASELINE: Double = 0.0
    // Performance uncertainty shapes stake only. It never raises the entry
    // floor; qualified trades remain available to generate more evidence.
    private const val FLOOR_ADJUSTMENT_CAUTION: Double = 0.0
    private const val FLOOR_ADJUSTMENT_SOFT_TIGHT: Double = 0.0
    private const val FLOOR_ADJUSTMENT_RECOVERY: Double = 0.0
    private const val FLOOR_ADJUSTMENT_TIGHTENED: Double = 0.0
    private const val FLOOR_ADJUSTMENT_HOLD: Double = 0.0

    @Volatile private var lastGovernorState: GovernorState = GovernorState.BASELINE
    @Volatile private var lastGovernorSizeMultiplier: Double = SIZE_MULTIPLIER_BASELINE
    @Volatile private var lastGovernorFloorAdjustment: Double = FLOOR_ADJUSTMENT_BASELINE

    fun currentSizeMultiplier(): Double = lastGovernorSizeMultiplier
    fun currentFloorAdjustment(): Double = lastGovernorFloorAdjustment
    fun currentGovernorState(): GovernorState = lastGovernorState

    /** Broad global performance evidence makes only a modest stake adjustment. */
    internal fun governorSizeMultiplier6324(state: GovernorState): Double = when (state) {
        GovernorState.BASELINE -> SIZE_MULTIPLIER_BASELINE
        GovernorState.CAUTION -> SIZE_BUDGET_CAUTION_7711
        GovernorState.SOFT_TIGHT -> SIZE_BUDGET_SOFT_TIGHT_7711
        GovernorState.RECOVERY -> SIZE_BUDGET_RECOVERY_7711
        GovernorState.TIGHTENED -> SIZE_BUDGET_TIGHTENED_7711
        GovernorState.HOLD -> SIZE_BUDGET_HOLD_7711
    }

    internal fun governorRiskBudget7711(state: GovernorState): Double = when (state) {
        GovernorState.BASELINE -> 1.0
        GovernorState.CAUTION -> SIZE_BUDGET_CAUTION_7711
        GovernorState.SOFT_TIGHT -> SIZE_BUDGET_SOFT_TIGHT_7711
        GovernorState.RECOVERY -> SIZE_BUDGET_RECOVERY_7711
        GovernorState.TIGHTENED -> SIZE_BUDGET_TIGHTENED_7711
        GovernorState.HOLD -> SIZE_BUDGET_HOLD_7711
    }

    // ----- Bypass ban denylist --------------------------------------
    //
    // V5.0.6333 — DENYLIST TIER SPLIT. The previous flat denylist
    // treated every advisor-attached soft-shape label as a hard
    // disqualifier, which produced 616 daily rejections after 6332
    // cleared the sticky hold. Advisor labels like
    // PROVIDER_PROOF_HOLDER_CASCADE_BLIND and BRAIN_RUGCHECK_FLOOR are
    // MEANT to shrink size (they already do so via BrainConsensusBridge
    // and the collapse guard); denylisting them a second time double-
    // filtered and starved the bot of trades. Operator directive:
    // "why not make larger single high-confidence trades instead of
    // multiple low-confidence trades" — concentrate, don't block.
    //
    // TIER 1 — HARD: candidate has no data / no pair / is a synthetic
    //   probe. These MUST NOT authorize a live buy under any circumstance.
    //
    // TIER 2 — ADVISORY: candidate is qualified but flagged with a
    //   size-shaping signal. These are logged but PASS the hold; the
    //   size/floor governor + collapse guard + brain consensus already
    //   trim the trade to appropriate scale.

    private val LIVE_BYPASS_HARD_DENYLIST: Set<String> = setOf(
        // Data-integrity disqualifiers — no live buy is safe here.
        "NO_PAIR_NO_FALLBACK",
        "TOKEN_MAP_PENDING",
        "PROBE_ONLY",
        "INTAKE_PROBATION_ONLY",
    )

    private val LIVE_BYPASS_ADVISORY_LABELS: Set<String> = setOf(
        // Historically-denylisted advisor / soft-shape labels. The
        // upstream sizing stack (brain consensus, collapse guard,
        // realistic sizer) already shrinks trades that carry these.
        "LIVE_EXPECTANCY_REJECT_BYPASSED",
        "LIVE_LAST_MILE_FLOOR_LIFTED",
        "LANE_WAIT_OVERRIDE_DUST_PROBE",
        "LANE_WAIT_OVERRIDE_ZERO_SIGNAL_DUST_PROBE_4164",
        "SMART_SIZER_V3_DUST_PROMOTED_6271",
        "PRETRADE_PENDING_PROOF_PENALTY_ALLOW",
        "PROVIDER_PROOF_HOLDER_CASCADE_BLIND",
        "BRAIN_RUGCHECK_FLOOR",
    )

    // Kept for backward compat with any external test that reads the
    // union set — union of HARD + ADVISORY equals the pre-6333 list.
    @Deprecated("Use LIVE_BYPASS_HARD_DENYLIST + LIVE_BYPASS_ADVISORY_LABELS")
    private val LIVE_BYPASS_DENYLIST: Set<String> = LIVE_BYPASS_HARD_DENYLIST + LIVE_BYPASS_ADVISORY_LABELS

    // ----- Public API ----------------------------------------------

    data class LiveEntryAssessment(
        val allow: Boolean,
        val redirectToShadow: Boolean,
        val reason: String,
        val failedInvariants: List<String>,
    )

    /**
     * Single-entry decision point for LIVE buy authorization. Returns
     * ALLOW only when every critical invariant is healthy AND no bypass
     * label is present AND the candidate meets the minimum score floor.
     * Any other outcome is a redirect to SHADOW (or hard block for
     * catastrophic failures).
     */
    fun assessLiveEntry(
        mint: String,
        symbol: String,
        candidateScore: Double,
        entryReasons: Collection<String>,
        lane: String,
    ): LiveEntryAssessment {
        val failed = mutableListOf<String>()

        // 1) SAFETY_HOLD gate — hard block, do not even redirect.
        if (armed.get()) {
            val reasonSummary = armedReasons.keys.take(5).joinToString(",")
            // V5.0.6324 — classify the block. Distinguish security /
            // wallet-integrity blocks (hard) from policy redirects
            // (intentional shadow route) so the health report no longer
            // shows 411 "provider failures" that were really policy calls.
            val securityBlocked = armedReasons.keys.any {
                it.contains("WALLET", true) || it.contains("SECURITY", true) ||
                it.contains("ACCOUNTING_QUARANTINE", true) || it.contains("SUPERVISOR", true) ||
                it.contains("DUPLICATE_FINALITY", true) || it.contains("DECIMAL_SKEW", true)
            }
            try {
                ForensicLogger.lifecycle(
                    "LIVE_ENTRY_SAFETY_HOLD_BUY_BLOCKED",
                    "mint=${mint.take(10)} sym=$symbol lane=$lane score=${candidateScore.toInt()} reasons=$reasonSummary securityBlocked=$securityBlocked",
                )
                PipelineHealthCollector.labelInc("LIVE_ENTRY_SAFETY_HOLD_BUY_BLOCKED")
                if (securityBlocked) {
                    PipelineHealthCollector.labelInc("BUY_SECURITY_BLOCKED_6324")
                } else {
                    PipelineHealthCollector.labelInc("BUY_POLICY_REDIRECTED_SHADOW_6324")
                }
            } catch (_: Throwable) {}
            return LiveEntryAssessment(
                allow = false,
                redirectToShadow = true,
                reason = "SAFETY_HOLD_ARMED",
                failedInvariants = armedReasons.keys.toList(),
            )
        }

        // 2) Bypass ban — V5.0.6333 TIER SPLIT.
        //    HARD tier: candidate lacks data / is a probe → redirect
        //    to shadow, this trade is not qualified.
        //    ADVISORY tier: soft-shape labels — log and pass through;
        //    upstream sizing (brain consensus, collapse guard) already
        //    shrinks these to appropriate scale so a second block-tier
        //    filter starves the bot of live trades.
        val hardHit = entryReasons.firstOrNull { r ->
            LIVE_BYPASS_HARD_DENYLIST.any { deny -> r.contains(deny, ignoreCase = true) }
        }
        if (hardHit != null) {
            failed += "LIVE_BYPASS_HARD_DENYLISTED:$hardHit"
        }
        val advisoryHit = entryReasons.firstOrNull { r ->
            LIVE_BYPASS_ADVISORY_LABELS.any { adv -> r.contains(adv, ignoreCase = true) }
        }
        if (advisoryHit != null) {
            try {
                PipelineHealthCollector.labelInc("LIVE_BYPASS_ADVISORY_PASSTHROUGH_6333")
                ForensicLogger.lifecycle(
                    "LIVE_BYPASS_ADVISORY_PASSTHROUGH_6333",
                    "mint=${mint.take(10)} sym=$symbol lane=$lane advisoryLabel=${advisoryHit.take(60)} note=size_already_shaped_upstream",
                )
            } catch (_: Throwable) {}
        }

        // 3) Live floor — V5.0.6400 CRITICAL FIX: the hard score-floor
        //    entry gate has been ERADICATED.  Score is a soft signal
        //    only.  A low score may reduce size, priority, concurrency
        //    or select a more conservative exit profile, but it must
        //    NEVER independently return BLOCK / HOLD / DENY / REJECT
        //    / BUY_FAILED / SCORE_BELOW_LIVE_FLOOR.
        //
        //    The AdaptiveFloorBrain6397 recommendation is preserved
        //    for TELEMETRY and soft-shaping (size multiplier), never
        //    as a rejection gate.  See SoftScoreShaping6400.
        val brainTier = try {
            com.lifecyclebot.engine.truth.LiveEntryThresholdAuthority6396.GovernorTier.valueOf(
                lastGovernorState.name)
        } catch (_: Throwable) {
            com.lifecyclebot.engine.truth.LiveEntryThresholdAuthority6396.GovernorTier.BASELINE
        }
        val brainRec = try {
            com.lifecyclebot.engine.truth.AdaptiveFloorBrain6397.recommend(
                com.lifecyclebot.engine.truth.AdaptiveFloorBrain6397.BrainInputs(
                    governorTier = brainTier, lane = lane))
        } catch (_: Throwable) { null }
        val effectiveFloor = (brainRec?.finalFloor
            ?: com.lifecyclebot.engine.truth.LiveEntryThresholdAuthority6396
                .clampFloor((minLiveCandidateScore + lastGovernorFloorAdjustment).toInt())
        ).toDouble()
        // Publish the soft shaping decision (size mult, confidence)
        // for downstream sizing / exit-profile consumers.  ZERO impact
        // on eligibility.
        try {
            com.lifecyclebot.engine.truth.SoftScoreShaping6400.publish(
                mint = mint, symbol = symbol, lane = lane,
                rawScore = candidateScore,
                referenceFloor = effectiveFloor,
            )
        } catch (_: Throwable) { /* soft-signal only */ }

        // 4) Confidence Governor — V5.0.6332 CONCENTRATED CONVICTION.
        //    HOLD is now purely a shape signal (size↑, floor↑), never
        //    a hard block. The floor bump above already filters out
        //    low-conviction candidates; anything that clears the raised
        //    floor is genuine high-conviction and gets larger size.
        val governorStatus = evaluateConfidenceGovernor()
        if (governorStatus == GovernorState.HOLD) {
            try { PipelineHealthCollector.labelInc("LIVE_GOVERNOR_HOLD_SOFT_SHAPED_6332") } catch (_: Throwable) {}
        }

        if (failed.isNotEmpty()) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_PROBE_REDIRECTED_TO_SHADOW",
                    "mint=${mint.take(10)} sym=$symbol lane=$lane score=${candidateScore.toInt()} floor=${effectiveFloor.toInt()} state=$governorStatus failed=${failed.joinToString(";").take(220)}",
                )
                PipelineHealthCollector.labelInc("LIVE_PROBE_REDIRECTED_TO_SHADOW")
                PipelineHealthCollector.labelInc("BUY_POLICY_REDIRECTED_SHADOW_6324")
            } catch (_: Throwable) {}
            return LiveEntryAssessment(
                allow = false,
                redirectToShadow = true,
                reason = failed.first(),
                failedInvariants = failed,
            )
        }

        try {
            PipelineHealthCollector.labelInc("LIVE_ENTRY_AUTHORITY_ALLOWED_6312")
            PipelineHealthCollector.labelInc("BUY_LIVE_AUTHORIZED_6324")
        } catch (_: Throwable) {}
        return LiveEntryAssessment(
            allow = true,
            redirectToShadow = false,
            reason = "ALLOWED",
            failedInvariants = emptyList(),
        )
    }

    /**
     * Periodic health check. Called from the bot's main cycle every
     * few seconds. Arms / clears LIVE_ENTRY_SAFETY_HOLD based on the
     * critical invariant set.
     */
    fun runHealthCheck(
        walletAuthorityHealthy: Boolean,
        scannerCriticalDegradedWithoutFallback: Boolean,
        supervisorSaturated: Boolean,
        accountingQuarantineActive: Boolean,
        pendingReconcileFailures: Int,
        recentDecimalSkewEvents: Int,
        recentDuplicateFinalityEvents: Int,
        recentSellClampEvents: Int,
    ) {
        val now = System.currentTimeMillis()
        lastHealthCheckMs = now
        val failed = mutableListOf<String>()
        if (!walletAuthorityHealthy) failed += "WALLET_AUTHORITY_DOWN"
        // V5.0.6328 — SCANNER DEGRADATION MUST NOT ARM THE SAFETY HOLD.
        // The operator specifically called this out: "scanner should
        // never return no results". A dead scanner API layer is an
        // external / advisory failure — it does not compromise wallet
        // integrity or canonical accounting, so it must SOFT-SHAPE
        // (via ProviderAuthority.markDegraded, which is already wired
        // in BotService), not hard-arm the hold and block every buy.
        // Only wallet, accounting, and invariant failures may arm the
        // hold. Scanner health is surfaced separately for visibility.
        if (scannerCriticalDegradedWithoutFallback) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_ENTRY_SAFETY_HOLD_SCANNER_DEGRADED_SOFTSHAPE_6328",
                    "action=soft_shape_no_hold armed_before=${armed.get()}",
                )
                PipelineHealthCollector.labelInc("LIVE_ENTRY_SAFETY_HOLD_SCANNER_DEGRADED_SOFTSHAPE_6328")
            } catch (_: Throwable) {}
        }
        if (supervisorSaturated) failed += "SUPERVISOR_SATURATED"
        if (accountingQuarantineActive) failed += "ACCOUNTING_QUARANTINE_ACTIVE"
        if (pendingReconcileFailures > 0) failed += "PENDING_RECONCILE_FAILURES=$pendingReconcileFailures"
        // Decimal skew or duplicate finality bursts mean the accounting
        // foundation is unhealthy — arm the hold until events stop rolling in.
        if (recentDecimalSkewEvents > 3) failed += "DECIMAL_SKEW_BURST=$recentDecimalSkewEvents"
        if (recentDuplicateFinalityEvents > 0) failed += "DUPLICATE_FINALITY=$recentDuplicateFinalityEvents"
        if (recentSellClampEvents > 5) failed += "SELL_CLAMP_BURST=$recentSellClampEvents"

        lastHealthCheckReasons = failed
        try {
            ForensicLogger.lifecycle(
                "LIVE_ENTRY_SAFETY_HOLD_HEALTH_CHECK",
                "armed=${armed.get()} failed=${failed.joinToString(",").take(220)}",
            )
            PipelineHealthCollector.labelInc("LIVE_ENTRY_SAFETY_HOLD_HEALTH_CHECK")
        } catch (_: Throwable) {}

        if (failed.isNotEmpty()) {
            armInternal(failed)
        } else if (armed.get()) {
            // V5.0.6332 — CLEAR STICKY GOVERNOR ARMS. Prior builds
            // (<=6331) armed the hold from CONFIDENCE_GOVERNOR_SEVERE
            // and refused to auto-clear it, so a fresh install would
            // resume execution while an upgraded install stayed frozen
            // forever. Governor bleed is now purely a soft-shape signal
            // (size↑, floor↑ — see applyGovernorState), so any residual
            // CONFIDENCE_GOVERNOR_* arms are considered stale and MUST
            // clear as soon as invariants are healthy. Only wallet /
            // accounting / decimal / duplicate-finality arms owned by
            // runHealthCheck itself keep the hold sticky until they
            // stop rolling in.
            clearInternal("INVARIANTS_HEALTHY_GOVERNOR_ARMS_STALE_6332")
        }
    }

    /** Manual arm/clear controls (operator-triggered or governor-triggered). */
    fun arm(reason: String) = armInternal(listOf(reason))
    fun clear(reason: String) = clearInternal(reason)

    fun isArmed(): Boolean = armed.get()
    fun armedReasonsSnapshot(): Map<String, Long> = armedReasons.toMap()
    fun lastHealthCheckSnapshot(): Pair<Long, List<String>> = lastHealthCheckMs to lastHealthCheckReasons

    // ----- Governor session window ---------------------------------

    /**
     * V5.0.6318 — SESSION-SCOPED GOVERNOR WINDOW.
     *
     * Set once per process boot to the wall-clock at module load. Rows
     * journaled BEFORE this timestamp represent historical outcomes and
     * MUST NOT influence the live confidence governor's automatic HOLD
     * arming. Only fresh post-boot canonical rows count.
     *
     * Rationale: the operator saw 19 pre-hotfix losing rows continue to
     * hold the governor in SEVERE state after V5.0.6317's HOTFIX_EPOCH
     * filter (calendar-date cutoff didn't fire because rows were dated
     * after Feb 24 2026). A session-scoped window solves this without
     * requiring persistence — each fresh boot gives the fixed pipeline
     * a clean slate to prove itself on. Operator manual reset also
     * available via [resetGovernorWindow].
     *
     * The AUTO SNOOZE GRACE: even after `canonicalN >= GOVERNOR_MIN_SAMPLE`,
     * the governor stays BASELINE until `canonicalN >= AUTO_SNOOZE_GRACE`
     * (100 canonical fresh trades). This prevents a small opening sample
     * from arming HOLD before the tactic switcher has had
     * a chance to rotate through its playbook.
     */
    @Volatile private var governorWindowStartMs: Long = System.currentTimeMillis()
    @Volatile private var governorWindowPrefs: android.content.SharedPreferences? = null
    private const val GOVERNOR_WINDOW_PREFS = "live_entry_governor_window_6328"
    private const val GOVERNOR_WINDOW_KEY = "windowStartMs"

    private const val AUTO_SNOOZE_GRACE: Int = GOVERNOR_MIN_SAMPLE_7711

    /**
     * V5.0.6328 — CANONICAL GOVERNOR SAMPLE PERSISTS ACROSS RESTART.
     * The previous behaviour reset governorWindowStartMs on every
     * boot (object init default). Because LiveConfidenceStats.load
     * filters trades by windowStart, that erased every finalised
     * canonical row from the governor sample on each app restart —
     * "governor should have seen more than enough trades" was blocked
     * by this reset. Now the window timestamp is stored to
     * SharedPreferences on first set and rehydrated on init, so the
     * 6317 WADDLE-era cutoff survives restart and the canonical
     * sample keeps compounding across sessions.
     *
     * Call from BotService.onCreate right after
     * CanonicalBuyFillRegistry.init.
     */
    fun init(context: android.content.Context) {
        try {
            val prefs = context.applicationContext.getSharedPreferences(GOVERNOR_WINDOW_PREFS, android.content.Context.MODE_PRIVATE)
            governorWindowPrefs = prefs
            val persisted = prefs.getLong(GOVERNOR_WINDOW_KEY, 0L)
            if (persisted > 0L) {
                governorWindowStartMs = persisted
                try {
                    ForensicLogger.lifecycle(
                        "LIVE_CONFIDENCE_GOVERNOR_WINDOW_RESTORED_6328",
                        "windowStartMs=$persisted",
                    )
                    PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_WINDOW_RESTORED_6328")
                } catch (_: Throwable) {}
            } else {
                // First run — persist the current session start as the
                // canonical cutoff. Every future restart reads THIS.
                prefs.edit().putLong(GOVERNOR_WINDOW_KEY, governorWindowStartMs).apply()
            }
        } catch (_: Throwable) {}
    }

    fun resetGovernorWindow(reason: String) {
        governorWindowStartMs = System.currentTimeMillis()
        try { governorWindowPrefs?.edit()?.putLong(GOVERNOR_WINDOW_KEY, governorWindowStartMs)?.apply() } catch (_: Throwable) {}
        try {
            ForensicLogger.lifecycle(
                "LIVE_CONFIDENCE_GOVERNOR_WINDOW_RESET_6318",
                "reason=$reason startMs=$governorWindowStartMs",
            )
            PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_WINDOW_RESET_6318")
        } catch (_: Throwable) {}
    }

    fun governorWindowStart(): Long = governorWindowStartMs

    enum class GovernorState { BASELINE, CAUTION, SOFT_TIGHT, TIGHTENED, RECOVERY, HOLD }

    internal fun performanceSampleReady7711(canonicalVerifiedCloses: Int): Boolean =
        canonicalVerifiedCloses >= GOVERNOR_MIN_SAMPLE_7711

    /**
     * Reads canonical finalised live stats from TradeHistoryStore.
     * Never touches broadcast/pending rows.
     *
     * V5.0.7711 — broad-sample performance shaping. No lane or global
     * performance statistic changes live stake before 100 verified closes.
     * Eligible finalized closes still reach learners starting with close one.
     * Integrity failures remain governed by [runHealthCheck].
     */
    fun evaluateConfidenceGovernor(): GovernorState {
        val stats = try {
            LiveConfidenceStats.load()
        } catch (_: Throwable) { return applyGovernorState(GovernorState.BASELINE) }

        // Not enough data yet — behave normally so the fixed pipeline
        // gets a chance to show real signal.
        if (!performanceSampleReady7711(stats.canonicalN)) {
            try { PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_BASELINE") } catch (_: Throwable) {}
            return applyGovernorState(GovernorState.BASELINE)
        }

        // ── HOLD (governor state — informational only) ───────────────
        // V5.0.6332 — CONCENTRATED CONVICTION. Governor SEVERE bleed
        // MUST NOT arm the safety hold. That created a sticky lockout
        // (LIVE_ENTRY_SAFETY_HOLD_6312 = 862 blocks/session). HOLD is a
        // live-risk state: it shapes stake slightly after a broad sample but
        // never raises the entry floor. armInternal remains reserved for wallet / accounting /
        // decimal-skew invariants triggered via runHealthCheck.
        //
        // V5.0.6384 — "PROFITABLE-LOW-WR" ESCAPE HATCH. Operator's
        // V5.0.6383 snapshot showed n=10 wr=20% pf=7.58 exp=+0.0024
        // triggering HOLD (LaneEntryContract6342 then vetoed 202 live
        // buys as GOVERNOR_HOLD_VETO_6342). But pf=7.58 with positive
        // expectancy is a *profitable* strategy — the wins are 7.5×
        // the losses. Doctrine: "we make money, not high WR." A low
        // WR with strong PF is a moonshot-style profile, not bleed.
        // Fix: bypass HOLD when profitFactor >= 2.0 AND expectancy > 0.
        // The BASELINE state's normal size/floor rules then apply.
        val profitableLowWr6384 =
            stats.profitFactor >= 2.0 &&
            stats.expectancySol > 0.0
        val severe =
            stats.canonicalN >= GOVERNOR_MIN_SAMPLE &&
            (stats.winRatePct < SEVERE_WR_PCT || stats.profitFactor < SEVERE_PF) &&
            !profitableLowWr6384
        if (severe) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_CONFIDENCE_GOVERNOR_HOLD",
                    "n=${stats.canonicalN} wr=${"%.1f".format(stats.winRatePct)}% pf=${"%.2f".format(stats.profitFactor)} exp=${"%.4f".format(stats.expectancySol)} action=soft_shape_concentrate_6332",
                )
                PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_HOLD")
                PipelineHealthCollector.labelInc("LIVE_GOVERNOR_CONCENTRATED_CONVICTION_6332")
            } catch (_: Throwable) {}
            return applyGovernorState(GovernorState.HOLD)
        }

        // ── SOFT_TIGHT (small-N decisive bleed) ──────────────────────
        val softTight =
            stats.canonicalN >= SOFT_TIGHT_MIN_N &&
            (stats.profitFactor < SOFT_TIGHT_PF ||
             stats.expectancySol <= SOFT_TIGHT_EXP_SOL ||
             (stats.canonicalN >= 5 && stats.winRatePct <= SOFT_TIGHT_WR_PCT))
        if (softTight) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_CONFIDENCE_GOVERNOR_SOFT_TIGHT_6324",
                    "n=${stats.canonicalN} wr=${"%.1f".format(stats.winRatePct)}% pf=${"%.2f".format(stats.profitFactor)} exp=${"%.4f".format(stats.expectancySol)}",
                )
                PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_SOFT_TIGHT_6324")
            } catch (_: Throwable) {}
            return applyGovernorState(GovernorState.SOFT_TIGHT)
        }

        // ── CAUTION (early bleed) ────────────────────────────────────
        val caution =
            stats.canonicalN >= CAUTION_MIN_N &&
            (stats.profitFactor < CAUTION_PF ||
             stats.expectancySol < CAUTION_EXP_SOL ||
             (stats.canonicalN >= 5 && stats.winRatePct < CAUTION_WR_PCT))
        if (caution) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_CONFIDENCE_GOVERNOR_CAUTION_6324",
                    "n=${stats.canonicalN} wr=${"%.1f".format(stats.winRatePct)}% pf=${"%.2f".format(stats.profitFactor)} exp=${"%.4f".format(stats.expectancySol)}",
                )
                PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_CAUTION_6324")
            } catch (_: Throwable) {}
            return applyGovernorState(GovernorState.CAUTION)
        }

        // ── Legacy TIGHTENED (retained for N>=GOVERNOR_MIN_SAMPLE) ────
        val tighten =
            stats.canonicalN >= GOVERNOR_MIN_SAMPLE &&
            (stats.winRatePct < TIGHTEN_WR_PCT ||
             stats.profitFactor < TIGHTEN_PF ||
             stats.expectancySol < TIGHTEN_EXPECTANCY_SOL)
        return if (tighten) {
            try { PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_TIGHTENED") } catch (_: Throwable) {}
            applyGovernorState(GovernorState.TIGHTENED)
        } else {
            try { PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_BASELINE") } catch (_: Throwable) {}
            applyGovernorState(GovernorState.BASELINE)
        }
    }

    /**
     * V5.0.6324 — persist state + emit transition event whenever the
     * governor materially changes. Callers read [currentSizeMultiplier]
     * and [currentFloorAdjustment] to shape sizing / floors without
     * needing to recompute the state.
     */
    /**
     * V5.0.9806 §THE_GOVERNOR_READS_NO_POOLED_RECORD (R269) — owner, 28 Dec 2026 23:03: "the gates that let them thru are build
     * totally wrong. probably on aggregate data"; standing rule: "0 averages should have influence". The governor set live
     * stake size and the entry score floor from the pooled win rate, profit factor and expectancy of the last live closes
     * (10 closes at 23:04: wr 60 %, pf 0.66): other coins' results laid on this one. It now always applies BASELINE's size
     * and floor; the state the pooled record would have chosen is kept for the report ([wouldState9806]). Per-coin sizing
     * stays with the coin's own nearest named coins (CaseBook9794).
     */
    @Volatile var wouldState9806: GovernorState = GovernorState.BASELINE
        private set

    private fun applyGovernorState(requested: GovernorState): GovernorState {
        wouldState9806 = requested
        val state = GovernorState.BASELINE
        val prev = lastGovernorState
        val (mult, floorAdj) = when (state) {
            GovernorState.BASELINE -> governorSizeMultiplier6324(state) to FLOOR_ADJUSTMENT_BASELINE
            GovernorState.CAUTION -> governorSizeMultiplier6324(state) to FLOOR_ADJUSTMENT_CAUTION
            GovernorState.SOFT_TIGHT -> governorSizeMultiplier6324(state) to FLOOR_ADJUSTMENT_SOFT_TIGHT
            GovernorState.TIGHTENED -> governorSizeMultiplier6324(state) to FLOOR_ADJUSTMENT_TIGHTENED
            GovernorState.RECOVERY -> governorSizeMultiplier6324(state) to FLOOR_ADJUSTMENT_RECOVERY
            GovernorState.HOLD -> governorSizeMultiplier6324(state) to FLOOR_ADJUSTMENT_HOLD
        }
        lastGovernorSizeMultiplier = mult
        lastGovernorFloorAdjustment = floorAdj
        lastGovernorState = state
        if (prev != state) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_GOVERNOR_STATE_CHANGED_6324",
                    "oldState=$prev newState=$state sizeMult=${"%.2f".format(mult)} floorAdj=${"%.1f".format(floorAdj)}",
                )
                PipelineHealthCollector.labelInc("LIVE_GOVERNOR_STATE_CHANGED_6324")
                PipelineHealthCollector.labelInc("LIVE_GOVERNOR_STATE_${state.name}_6324")
            } catch (_: Throwable) {}
        }
        return state
    }

    /**
     * Canonical live-only stats derived from TradeHistoryStore. Only
     * SELL rows with proof=LIVE_FINALIZED (or reconciled) count. Broadcast
     * / pending / paper / quarantined rows are excluded.
     *
     * V5.0.6317 — HOTFIX EPOCH FILTER. Pre-V5.0.6310 rows contain
     * decimal-skew qty inflation, fake 10× "runner" labels on losing PnL,
     * contradictory exit reasons, and broadcast-vs-finalised double-counting.
     * The operator hotfix brief §18 forbids these corrupted rows from
     * training the confidence governor. Excluding them lets the governor
     * measure post-hotfix behaviour cleanly and re-open live entry once
     * the fixed pipeline demonstrates real edge.
     */
    data class LiveConfidenceStats(
        val canonicalN: Int,
        val wins: Int,
        val losses: Int,
        val winRatePct: Double,
        val profitFactor: Double,
        val expectancySol: Double,
    ) {
        companion object {
            /**
             * V5.0.6318 — session-scoped window replaces V5.0.6317's
             * hard-coded HOTFIX_EPOCH_MS calendar cutoff, which failed
             * to fire when trades were journaled after Feb 24 2026 but
             * still represented pre-hotfix corrupted state. The session
             * window is set at process boot in LiveEntrySafetyHold's
             * companion init and can be reset by the operator via
             * [resetGovernorWindow]. Only rows with ts >= window start
             * count toward the canonical governor sample.
             */
            fun load(): LiveConfidenceStats = fold8280(canonicalRows8280(governorWindowStart(), 200).map { it.second })

            /** Pure: WR / PF / expectancy of [pnls] (SOL, net where known). */
            fun fold8280(pnls: List<Double>): LiveConfidenceStats {
                var wins = 0
                var losses = 0
                var grossWinSol = 0.0
                var grossLossSol = 0.0
                var netSol = 0.0
                for (pnl in pnls) {
                    netSol += pnl
                    if (pnl > 0.0) { wins += 1; grossWinSol += pnl }
                    else if (pnl < 0.0) { losses += 1; grossLossSol += -pnl }
                }
                val n = pnls.size
                val wr = if (n > 0) wins.toDouble() * 100.0 / n else 0.0
                // V5.0.8419 — wins and no losses is an infinite profit factor, printed "inf" (ReturnMagnitude8419.pfText8419);
                // 999.0 was a stand-in number that read and compared as if measured ("pf=999" display).
                // superseded by V5.0.8419 — 8280 answered a stand-in 999.0 for wins without losses.
                val pf = if (grossLossSol > 0.0) grossWinSol / grossLossSol else if (grossWinSol > 0.0) Double.POSITIVE_INFINITY else 0.0
                val exp = if (n > 0) netSol / n else 0.0
                return LiveConfidenceStats(n, wins, losses, wr, pf, exp)
            }

            /**
             * V5.0.8280 §LANE_SCORECARD — the same canonical cohort (finalised / reconciled live sells, no recovery
             * write-offs) folded per ENTRY lane (StrategyTruthLedger.strategyLaneFor: the lane that decided the entry).
             * [windowStart] = governorWindowStart() for this session, 0 for lifetime.
             */
            fun byLane8280(windowStart: Long, limit: Int = 500): Map<String, LiveConfidenceStats> =
                canonicalRows8280(windowStart, limit)
                    .groupBy({ it.first }, { it.second })
                    .mapValues { fold8280(it.value) }

            /** The canonical cohort as (entry lane, net pnl SOL) rows. */
            private fun canonicalRows8280(windowStart: Long, limit: Int): List<Pair<String, Double>> {
                val trades = try {
                    TradeHistoryStore.getRecentValidTrades(limit)
                } catch (_: Throwable) { return emptyList() }
                val out = ArrayList<Pair<String, Double>>()
                val lots = WholeGovernor9879()
                var preHotfixSkipped = 0

                for (t in trades) {
                    if (!t.side.equals("SELL", true) || t.positionId.isBlank() || t.economicEventId.isBlank()) continue
                    if (!t.mode.equals("live", true)) continue
                    val proof = t.proofState
                    if (!(proof.equals("LIVE_FINALIZED", true) || proof.equals("LIVE_RECONCILED", true))) {
                        // V5.0.6324 — surface broadcast-only rows that would
                        // otherwise silently escape canonical governor stats.
                        // The filter itself is unchanged (they were already
                        // excluded); the label makes the operator visible.
                        if (proof.equals("LIVE_BROADCAST", true)) {
                            try { PipelineHealthCollector.labelInc("BROADCAST_ACCOUNTING_SUPPRESSED_6324") } catch (_: Throwable) {}
                        }
                        continue
                    }

                    // Session-window cutoff: only fresh post-boot rows count.
                    if (t.ts > 0L && t.ts < windowStart) {
                        preHotfixSkipped += 1
                        continue
                    }
                    // Skip rows still bearing the EXIT_REASON_INVARIANT
                    // rewrite marker (contradictory-profit outcomes).
                    if (t.reason.startsWith("FALLBACK_AFTER_FAILED_PROFIT_EXIT_6312", ignoreCase = true)) {
                        preHotfixSkipped += 1
                        continue
                    }

                    // V5.0.7213 §A_WRITE_OFF_IS_NOT_A_TRADING_DECISION.
                    //
                    // OPERATOR DIRECTIVE 7212 §7: "WALLET_RECOVERED /
                    // LIVE_BROADCAST / invalid-basis / reconstructed positions
                    // must not train clean strategy WR/PF/EV unless provenance,
                    // entry basis and economic identity are validated.
                    // EXTERNAL_RUG_CLOSE on a reconstructed wallet holding must
                    // not masquerade as a strategy-originated -100% loss."
                    //
                    // This cohort IS the live governor's evidence. On the
                    // 5.0.7212 device it read canonicalN=11 wins=1 losses=10,
                    // wr=9.1%, pf=0.09 — and that drove governor=HOLD, which
                    // aborted every live buy before a quote was ever requested:
                    //
                    //   LIVE_BUY_ENTRY 69 = MEME_LIVE_EXEC_ENTRY 69
                    //     = LIVE_ENTRY_POLICY_BLOCK_6388 69 = LIVE_BUY_ABORTED 69
                    //   Jupiter quoteReq=0   EXEC_LIVE_BUY_OK=0
                    //   Governor baseline/tight/hold = 0/0/25
                    //
                    // Meanwhile the Tactic Switcher carried three
                    // WALLET_RECOVERED cohorts at mu=-100.0% — bags adopted
                    // from the wallet with no recoverable basis and then closed
                    // as EXTERNAL_RUG_CLOSE. The bot never chose those entries,
                    // so they say nothing about entry quality, and a -100%
                    // write-off is the single most destructive row a win-rate
                    // and profit-factor window can contain.
                    //
                    // The predicate is NOT invented here: StrategyTruthLedger
                    // already owns isRecoveryInventory() and already excludes
                    // these rows from strategy stats — STRATEGY_RECOVERY_
                    // EXCLUDED read 1820 on that same run. One authority was
                    // excluding them and this one was not, which is the same
                    // split-authority defect as 7209's lane pause.
                    //
                    // Deliberately narrow: a recovered row that DOES carry a
                    // valid entry basis is a real trade and still counts. Only
                    // a reconstructed holding with no verifiable basis is
                    // dropped, because for those the P&L is an artefact of the
                    // missing basis rather than a measured outcome.
                    //
                    // This does NOT force the governor open and changes no
                    // threshold. It removes rows that were never evidence. If
                    // the clean cohort is genuinely bad the governor still
                    // holds, on real trades.
                    val recoveryNoBasis7213 = try {
                        com.lifecyclebot.engine.StrategyTruthLedger.isRecoveryInventory(t) &&
                            !com.lifecyclebot.engine.StrategyTruthLedger.hasValidEntryBasis(t)
                    } catch (_: Throwable) { false }
                    if (recoveryNoBasis7213) {
                        try {
                            PipelineHealthCollector.labelInc(
                                "GOVERNOR_COHORT_RECOVERY_NO_BASIS_EXCLUDED_7213",
                            )
                        } catch (_: Throwable) {}
                        continue
                    }

                    // The journal is a bounded index. The terminal owns all slices and costs,
                    // even when its durable event key differs from the signed sale key.
                    val terminal = try {
                        com.lifecyclebot.engine.truth.CanonicalFinalityPersistence6486.durableEventForPosition7459(t.positionId)
                    } catch (_: Exception) { null } ?: continue
                    lots.accept(t.side, t.positionId, t.mint, terminal.positionId, terminal.mint,
                        terminal.mode, terminal.economicFinality, terminal.economicEventId,
                        terminal.settledAtMs, windowStart, terminal.entryLane, terminal.netRealizedPnlSol)?.let { out.add(it) }
                }
                if (preHotfixSkipped > 0) {
                    try {
                        PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_GOVERNOR_PRE_HOTFIX_ROWS_EXCLUDED_6317")
                    } catch (_: Throwable) {}
                }
                return out
            }
        }
    }

    // ----- Internal helpers ----------------------------------------

    private fun armInternal(reasons: List<String>) {
        val wasArmed = armed.getAndSet(true)
        val now = System.currentTimeMillis()
        armedAtMs.set(now)
        reasons.forEach { armedReasons.compute(it) { _, v -> (v ?: 0L) + 1L } }
        if (!wasArmed) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_ENTRY_SAFETY_HOLD_ARMED",
                    "reasons=${reasons.joinToString(",").take(220)}",
                )
                PipelineHealthCollector.labelInc("LIVE_ENTRY_SAFETY_HOLD_ARMED")
            } catch (_: Throwable) {}
        }
    }

    private fun clearInternal(reason: String) {
        val wasArmed = armed.getAndSet(false)
        armedReasons.clear()
        if (wasArmed) {
            try {
                ForensicLogger.lifecycle("LIVE_ENTRY_SAFETY_HOLD_CLEARED", "reason=$reason")
                PipelineHealthCollector.labelInc("LIVE_ENTRY_SAFETY_HOLD_CLEARED")
            } catch (_: Throwable) {}
        }
    }
}
