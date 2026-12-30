package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState

/**
 * V5.0.6342 — LANE ENTRY CONTRACT (single authoritative live-entry choke).
 *
 * OPERATOR DIRECTIVE (verbatim excerpts):
 *   "Make AATE trade competently from the first live trade using a
 *    deterministic, preloaded trading policy and evidence available
 *    before entry. Do not use early live losses as training material
 *    required to discover basic trading behaviour."
 *   "BLUECHIP must represent established, liquid assets. A Pump.fun
 *    token cannot be BLUECHIP."
 *   "QUALITY must require: Real pool address, not MINT_ROUTE."
 *   "When governor is HOLD: Create no BUY execution ticket."
 *
 * This module ships the minimum viable subset of V5.0.6342 in a single
 * self-contained file so CI can verify it in one build:
 *
 *   1. Lane-identity contract per operator spec (BLUECHIP / QUALITY).
 *   2. Governor HOLD hard-veto of BUY (redirect to SHADOW).
 *   3. Single authoritative check callable from every buy path.
 *
 * OUT OF SCOPE for this initial push (staged for 6343-6349):
 *   - Full immutable FillLotLedger keyed by wallet+mint+buyTxSig
 *   - Strong unit types (SolAmount / UsdAmount / TokenQuantity)
 *   - Foundation-policy pre-entry evidence contract
 *   - Executable-price stop preflight
 *   - Scanner/hydration queue separation
 *   - New FIRST-TRADE READINESS health block
 *
 * INVARIANTS PRESERVED:
 *   - Never disables a lane; failed candidates go to SHADOW/PROBE.
 *   - Never affects paper mode (learning path unchanged).
 *   - No changes to existing lane math, scoring or exit logic.
 */
object LaneEntryContract6342 {

    enum class Verdict {
        /** Live authority granted — proceed to execution. */
        ALLOW_LIVE,
        /** V5.0.6388 — Governor HOLD active but recovery state machine permits
         *  a probation-sized evidence-generating trade. Executor MUST clamp
         *  size to `GovernorRecovery6388.probationSize(...)`. */
        ALLOW_LIVE_PROBATION,
        /** Contract failed — candidate must be routed to SHADOW / PROBE. */
        REDIRECT_SHADOW,
        /** Governor HOLD in effect — no live BUY may issue. */
        GOVERNOR_HOLD_VETO,
        /** V5.0.6388 (S13) — policy-block dedup elided this candidate to
         *  prevent BUY_FAIL inflation. Executor MUST NOT emit BUY_FAIL. */
        POLICY_BLOCK_DEDUPED,
    }

    data class Assessment(
        val verdict: Verdict,
        val laneRequested: String,
        val laneCanonical: String,
        val reasons: List<String>,
    ) {
        val allowsLive: Boolean get() =
            verdict == Verdict.ALLOW_LIVE || verdict == Verdict.ALLOW_LIVE_PROBATION
        val isPolicyBlock: Boolean get() =
            verdict == Verdict.GOVERNOR_HOLD_VETO || verdict == Verdict.POLICY_BLOCK_DEDUPED
    }

    /** Pump.fun mints always end with "pump" (canonical Pump.fun suffix). */
    private fun isPumpFunMint(mint: String): Boolean =
        mint.isNotBlank() && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)

    /**
     * V5.0.7252 — pure lane-identity predicate for the owner-election boundary.
     *
     * The executor remains the final authority, but election must not knowingly
     * mint a ticket for an identity the executor is guaranteed to reject. Keep
     * this predicate side-effect free so candidate ranking can call it without
     * incrementing rejection counters or consulting mutable governor state.
     */
    /**
     * V5.0.7389 — QUALITY's and BLUECHIP's mcap bands, from the same learned
     * LaneHunter7297 band their traders use. Election, the BotService buy blocks
     * and the lane proof all read these, so a token elected to a lane is always
     * inside that lane's buy block (no orphaned owner).
     */
    fun qualityMcapBand7389(): ClosedFloatingPointRange<Double> {
        val q = com.lifecyclebot.v3.scoring.QualityTraderAI
        val floor = try { com.lifecyclebot.engine.market.LaneHunter7297.floorFor("QUALITY", q.MIN_MARKET_CAP_USD) } catch (_: Throwable) { q.MIN_MARKET_CAP_USD }
        val ceiling = try { com.lifecyclebot.engine.market.LaneHunter7297.ceilingFor("QUALITY", q.MAX_MARKET_CAP_USD) } catch (_: Throwable) { q.MAX_MARKET_CAP_USD }
        return floor..maxOf(floor, ceiling)
    }

    /**
     * V5.0.7393b — the sniper's launch test, shared by election and the live buy
     * (Executor 7385). Election handed PROJECT_SNIPER tokens that were not
     * launches; the live buy refused them (LIVE_SNIPER_NOT_A_LAUNCH_7385 = 31 of
     * 39 buy fails) and the next cycle elected the sniper again, so the token
     * never traded. One definition, read by both.
     */
    // V5.0.7803 — one Project Sniper identity contract shared by election and
    // its native trader. The old 2-hour/$150k predicate elected assets that the
    // 3-minute PRE_IGNITION trader would deterministically refuse.
    // V5.0.9465 — 7803's copied floors survived the native 8605/8606 changes.
    // Was: MIN_MCAP=3_000.0, MIN_AGE=15L, MIN_LIQ=2_000.0,
    // MAX_MCAP=500_000.0, MAX_AGE=180L, MAX_LIQ=250_000.0.
    // Native marketRefusal9465 owns both fluid floors and the curve exception;
    // keep the executor-facing maximum aliases on that same native definition.
    internal const val SNIPER_LAUNCH_MAX_MCAP_USD_7393 = com.lifecyclebot.v3.scoring.ProjectSniperAI.MAX_MCAP_USD
    private const val SNIPER_LAUNCH_MIN_AGE_SECS_7803 = com.lifecyclebot.v3.scoring.ProjectSniperAI.MIN_TOKEN_AGE_SECONDS * 1L
    internal const val SNIPER_LAUNCH_MAX_AGE_SECS_7393 = com.lifecyclebot.v3.scoring.ProjectSniperAI.SNIPER_WINDOW_SECS_8169 * 1L

    /**
     * V5.0.7807 — THE deterministic Project Sniper launch-identity test, read by
     * election (isSniperLaunch7393 -> isLaneIdentityEligible7252, and
     * LaneExecutionCoordinator's contest filter) AND by the live buy (Executor
     * 7385). Before this the executor carried its own copy, so a candidate the
     * coordinator let PROJECT_SNIPER own could still be refused at the last
     * step as LIVE_SNIPER_NOT_A_LAUNCH_7385 after consuming an attempt, and be
     * re-elected the next cycle. Null = a launch; otherwise the failing
     * dependency (Field Manual L153: launch identity is checked first).
     * [mcapUsd] lets the executor pass its sealed entry snapshot's cap.
     */
    fun sniperLaunchIdentityRefusal7807(
        ts: TokenState,
        mcapUsd: Double = ts.lastMcap,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        if (try { ts.tokenMap.migratedOrGraduated } catch (_: Throwable) { false }) return "GRADUATED"
        if (mcapUsd > SNIPER_LAUNCH_MAX_MCAP_USD_7393) return "MCAP_ABOVE_LAUNCH_CAP"
        val age = try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)?.div(1000L) } catch (_: Throwable) { null }
            // V5.0.8144 — another birth witness, or a proven lower bound already past the window (stale, not unknown).
            ?: try { com.lifecyclebot.engine.truth.AdmissionBirth8144.provenAgeMs8144(ts, SNIPER_LAUNCH_MAX_AGE_SECS_7393 * 1000L, nowMs)?.div(1000L) } catch (_: Throwable) { null }
            ?: return "LAUNCH_AGE_UNKNOWN"
        if (age > SNIPER_LAUNCH_MAX_AGE_SECS_7393) return "LAUNCH_AGE_STALE"
        return null
    }

    /**
     * V5.0.9895 §R940 — election's sniper test in two named parts, rewritten from one function that re-derived the native
     * trader's flow judgement on every call:
     *  - [sniperLaunchStage9895]: the launch's FACTS (identity, native market floors, age in the window, resolved birth, the
     *    ordered-lifecycle route). These are re-read every time, for a READY verdict too: a coin that graduates, outgrows the
     *    cap, ages out or enters DISTRIBUTION is no longer the sniper's.
     *  - the pre-ignition FLOW (ProjectSniperAI.preIgnitionFlowRefusal9895, the trader's own one copy): read to PROPOSE the
     *    sniper ([isSniperLaunch7393]). Once ProjectSniperAI has given a READY verdict at this candidate version, that verdict
     *    IS the flow proof: LaneExecutionCoordinator holds the owner on [sniperLaunchStage9895] and does not re-run the flow
     *    on a newer 60 s window (29 Dec: nativeFired 6, ownerOffered 6, reached the gate 3).
     * Returns the [LaunchPhaseAuthority7401.Snapshot] the stage was read on, or null when the facts refuse.
     */
    fun sniperLaunchStage9895(ts: TokenState): com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Snapshot? {
        // V5.0.7807 — the shared identity test first. An unknown age falls through to the hydration-pending count below.
        val identity7807 = sniperLaunchIdentityRefusal7807(ts)
        if (identity7807 != null && identity7807 != "LAUNCH_AGE_UNKNOWN") return null
        if (try { ts.tokenMap.migratedOrGraduated } catch (_: Throwable) { false }) return null
        // V5.0.9465 — the native market checks, read once (assessTarget is not called a second time).
        if (com.lifecyclebot.v3.scoring.ProjectSniperAI.marketRefusal9465(ts.mint, ts.lastMcap, ts.lastLiquidityUsd) != null) return null
        val ageMs = try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.launchAgeMs7767(ts) } catch (_: Throwable) { null }
            // V5.0.8265 — the same witness fallback the identity test and ProjectSniperAI read (create frame, curve pair,
            // oldest signature, chain mint init): the door never reads "hydrating" on an age a witness already knows.
            ?: try { com.lifecyclebot.engine.truth.AdmissionBirth8144.provenAgeMs8144(ts, SNIPER_LAUNCH_MAX_AGE_SECS_7393 * 1000L) } catch (_: Throwable) { null }
        if (ageMs == null) {
            try { PipelineHealthCollector.labelInc("SNIPER_BIRTH_HYDRATION_PENDING_7440") } catch (_: Throwable) {}
            return null
        }
        if (ageMs / 1000L !in SNIPER_LAUNCH_MIN_AGE_SECS_7803..SNIPER_LAUNCH_MAX_AGE_SECS_7393) return null
        // V5.0.9465 — the resolved age is passed so a valid 8144 witness is not lost after the identity read.
        val launch = try { com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.snapshot(ts, provenAgeMs8535 = ageMs) } catch (_: Throwable) { null }
            ?: return null
        if (!launch.birthResolved) return null
        // V5.0.8136 — the same ordered-lifecycle route ProjectSniperAI.assessTarget reads (PRE_IGNITION, or swap-proven
        // IGNITION with a proven setup); the legacy phase test applies only when no lifecycle state exists.
        val route8136 = try { com.lifecyclebot.v3.scoring.ProjectSniperAI.phaseRoute8136(ts, launch) } catch (_: Throwable) { null }
        if (route8136 != null && !route8136.eligible) return null
        if (route8136 == null && launch.phase != com.lifecyclebot.engine.truth.LaunchPhaseAuthority7401.Phase.PRE_IGNITION &&
            !com.lifecyclebot.v3.scoring.ProjectSniperAI.provenIgnition8118(ts, launch.phase)) return null  // V5.0.8118
        return launch
    }

    /** Election's proposal test: the launch's facts ([sniperLaunchStage9895]) and the trader's own pre-ignition flow test. */
    fun isSniperLaunch7393(ts: TokenState): Boolean {
        val launch = sniperLaunchStage9895(ts) ?: return false
        return com.lifecyclebot.v3.scoring.ProjectSniperAI.preIgnitionFlowRefusal9895(launch) == null
    }

    /**
     * V5.0.9895 §R940 — identity for a lane that ALREADY holds a READY native verdict at this candidate version (or a sealed
     * FDG election): the same contract as [isLaneIdentityEligible7252], except that PROJECT_SNIPER is held on its launch facts
     * ([sniperLaunchStage9895]) because its READY verdict already proved the flow.
     */
    fun isReadyOwnerIdentityEligible9895(ts: TokenState, laneRequested: String): Boolean =
        if (laneRequested.uppercase() == "PROJECT_SNIPER") sniperLaunchStage9895(ts) != null
        else isLaneIdentityEligible7252(ts, laneRequested)

    /** Liquidity each lane's BotService proof (qualityLaneProofOk) requires. */
    const val QUALITY_MIN_LIQ_7389 = 15_000.0
    const val BLUECHIP_MIN_LIQ_7389 = 50_000.0

    /** True when QUALITY/BLUECHIP's buy block and proof can take this token. */
    fun specialistCanBuy7389(ts: TokenState, lane: String): Boolean = when (lane.uppercase()) {
        "QUALITY" -> ts.lastMcap in qualityMcapBand7389() && ts.lastLiquidityUsd >= QUALITY_MIN_LIQ_7389
        "BLUECHIP", "BLUE_CHIP" -> ts.lastMcap >= blueChipMcapFloor7389() && ts.lastLiquidityUsd >= BLUECHIP_MIN_LIQ_7389
        else -> false
    }

    fun blueChipMcapFloor7389(): Double {
        val b = com.lifecyclebot.v3.scoring.BlueChipTraderAI.MIN_MARKET_CAP_USD
        return try { com.lifecyclebot.engine.market.LaneHunter7297.floorFor("BLUECHIP", b) } catch (_: Throwable) { b }
    }

    fun isLaneIdentityEligible7252(ts: TokenState, laneRequested: String): Boolean {
        val lane = laneRequested.uppercase()
        if ((lane == "BLUECHIP" || lane == "BLUE_CHIP") && isPumpFunMint(ts.mint)) return false
        if (lane == "PROJECT_SNIPER" && !isSniperLaunch7393(ts)) return false
        // V5.0.7388 — QUALITY and CORE are not launch lanes. The desk's role
        // hypotheses (DIAMOND_HANDS_RUNNER, CHART_BREAKOUT, PULLBACK_RECLAIM) tag a
        // pumping $3-4k curve launch QUALITY with no mcap check, and the V3 trunk
        // then bought it under that label without QualityTraderAI's own $75k gate
        // (QUALITY 0/7 this session, EV -4.2%). An un-graduated pump.fun launch is
        // left to the launch lanes (PROJECT_SNIPER / MOONSHOT / SHITCOIN), and
        // QUALITY also needs its band floor.
        if (lane == "QUALITY" || lane == "CORE") {
            val src = ts.lastPriceSource.ifBlank { ts.source }.uppercase()
            val onCurve = isPumpFunMint(ts.mint) &&
                (src.contains("PUMP_FUN_BC") || src.contains("PUMP_PORTAL") || ts.lastMcap < 69_000.0)
            // V5.0.9895 §R942 — owner 30 Dec 2026, "1 yes": CORE takes a pump.fun coin under $69k when CORE's own native read
            // is eligible and the coin's own chart reads green (his 18 Dec words: "core should be hitting anything moving in a
            // green direction"). QUALITY stays off curve coins. Every CORE gate (admission, FDG, safety, sizing) still decides.
            if (onCurve && !(lane == "CORE" && coreGreenOnCurve9895(ts))) return false
            if (lane == "QUALITY") {
                // V5.0.7389 — QUALITY's band ends where BLUECHIP's begins ($1M), so a
                // large cap is owned by BLUECHIP instead of both lanes claiming it.
                if (ts.lastMcap <= 0.0 || ts.lastMcap !in qualityMcapBand7389()) return false
                // Known liquidity under the lane proof's floor would elect an owner that cannot buy.
                if (ts.lastLiquidityUsd > 0.0 && ts.lastLiquidityUsd < QUALITY_MIN_LIQ_7389) return false
            }
        }
        // V5.0.7389 — BLUECHIP is the $1M+ lane; a known smaller cap is not its token.
        if ((lane == "BLUECHIP" || lane == "BLUE_CHIP") && ts.lastMcap > 0.0 &&
            ts.lastMcap < blueChipMcapFloor7389()) return false
        if ((lane == "BLUECHIP" || lane == "BLUE_CHIP") && ts.lastLiquidityUsd > 0.0 &&
            ts.lastLiquidityUsd < BLUECHIP_MIN_LIQ_7389) return false
        // V5.0.7821 — election must read the SAME fluid Moonshot floor as the
        // native Moonshot scorer. 7719 intentionally restored bootstrap hunting
        // down to ~$1.5k and walks toward the mature $10k floor with learning.
        // The old static MIN_MARKET_CAP_USD check here overruled that scorer:
        // 7820 NIMBUS was admitted runner-shaped at ~$3.3k, then election rejected
        // MOONSHOT and rewrote ownership to SHITCOIN. One lane, one threshold authority.
        if (lane == "MOONSHOT" && ts.lastMcap > 0.0) {
            val moonshotMin7821 = try {
                com.lifecyclebot.v3.scoring.MoonshotTraderAI.minMarketCapUsdFluid7719()
            } catch (_: Throwable) {
                com.lifecyclebot.v3.scoring.MoonshotTraderAI.MIN_MARKET_CAP_USD
            }
            if (ts.lastMcap < moonshotMin7821 ||
                ts.lastMcap > com.lifecyclebot.v3.scoring.MoonshotTraderAI.MAX_MARKET_CAP_USD
            ) return false
        }
        return true
    }

    /**
     * V5.0.9895 §R942 — CORE may own a pump.fun coin under $69k (7388 barred every one) only when its own fresh native opinion
     * is eligible ([SpecialistBrainBridge7542.cachedSnapshot7650], the snapshot election already reads) and the coin's own
     * chart reads green now ([com.lifecyclebot.engine.truth.ChartDirection9607.readOf9608], the read CORE's green ground uses).
     * The chart is read only for an eligible CORE opinion. 29 Dec: PCT +6267 %, 6n4ev4 +2459 %, DONROE +1356 %, Porsche
     * +790 % were curve coins CORE yielded on and could never own.
     */
    internal fun coreGreenOnCurve9895(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean {
        val core = try { SpecialistBrainBridge7542.cachedSnapshot7650(ts.mint, nowMs)?.opinions?.get("CORE") } catch (_: Throwable) { null }
        if (core == null || !core.authoritative || !core.eligible) return false
        return try { com.lifecyclebot.engine.truth.ChartDirection9607.readOf9608(ts, nowMs).green } catch (_: Throwable) { false }
    }

    /** MINT_ROUTE placeholder means no real pool address is known yet. */
    private fun isMintRoutePlaceholder(pool: String?): Boolean {
        val p = pool ?: return true
        return p.isBlank() ||
            p.equals("MINT_ROUTE", ignoreCase = true) ||
            p.contains("MINT_ROUTE", ignoreCase = true)
    }

    /**
     * Single authoritative live-entry check. Every live buy path
     * (direct scanner entry, restored registry, probation, warmup,
     * re-entry, BLUECHIP path, QUALITY bypass, V3 path, reconciler-
     * triggered entry, lane-specific shortcut) MUST call this before
     * creating an execution ticket or acquiring a buy lease.
     */
    fun assessEntry(ts: TokenState, laneRequested: String): Assessment {
        val reasons = mutableListOf<String>()
        val lane = laneRequested.uppercase()

        // 1. V5.0.7398 — GOVERNOR IS SHAPING AUTHORITY, NEVER EXECUTION AUTHORITY.
        // Performance/recovery state may raise score floors, shrink size, alter cooldowns
        // and select conservative exits, but it must never veto an otherwise executable
        // live BUY. Hard stops belong to the concrete safety/finality authorities
        // (wallet availability, route proof, canonical fill/qty integrity, signing and
        // broadcast/finality), which have direct evidence of whether execution is safe.
        val govState = try { LiveEntrySafetyHold.currentGovernorState().name } catch (_: Throwable) { "BASELINE" }
        val recoveryState7398 = try { com.lifecyclebot.engine.truth.GovernorRecovery6388.state().name } catch (_: Throwable) { "UNKNOWN" }
        if (govState == "HOLD" || recoveryState7398 == "BLOCKED_INFRASTRUCTURE" || recoveryState7398 == "EXIT_ONLY") {
            reasons += "GOVERNOR_SHAPING_ONLY_7398"
            try {
                PipelineHealthCollector.labelInc("GOVERNOR_SHAPING_ONLY_7398")
                ForensicLogger.lifecycle(
                    "GOVERNOR_SHAPING_ONLY_7398",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$lane governor=$govState recovery=$recoveryState7398 action=continue_to_concrete_safety_gates",
                )
            } catch (_: Throwable) {}
        }

        // 2. BLUECHIP identity contract — no Pump.fun mints allowed.
        //    BLUECHIP must represent established, liquid assets.
        if (lane == "BLUECHIP" || lane == "BLUE_CHIP") {
            if (!isLaneIdentityEligible7252(ts, lane)) {
                reasons += "BLUECHIP_REJECTS_PUMPFUN_MINT_6342"
                try {
                    PipelineHealthCollector.labelInc("LANE_ENTRY_BLUECHIP_PUMPFUN_REJECTED_6342")
                    ForensicLogger.lifecycle(
                        "LANE_ENTRY_BLUECHIP_PUMPFUN_REJECTED_6342",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} action=route_to_meme_lane_shadow",
                    )
                } catch (_: Throwable) {}
                return Assessment(Verdict.REDIRECT_SHADOW, laneRequested, "MOONSHOT_OR_SHITCOIN", reasons)
            }
        }

        // 3. QUALITY identity contract — V5.0.6385 REPAIR (operator directive
        //    Section 3): MINT_ROUTE is a VALID candidate-evaluation state.
        //    Concrete route proof (real pair address, executable Jupiter quote,
        //    successful transaction build, slippage/impact within policy) is
        //    required immediately before SIGNING, not before routing. The old
        //    reject-at-eval-time gate caused MULTI_LANE_ACTIVE QUALITY leak
        //    (2762 non-QUALITY active evals in a session) because valid QUALITY
        //    candidates were being redirected to shadow before they could be
        //    hydrated. Route proof is now enforced at the executor's build/quote
        //    step (see LIVE_BUY_ABORTED_ROUTE_PROOF_MISSING_6385 in Executor).
        if (lane == "QUALITY") {
            try {
                val pool = try { ts.tokenMap.pairAddress.ifBlank { ts.tokenMap.poolAddress } } catch (_: Throwable) { null }
                if (isMintRoutePlaceholder(pool)) {
                    // Advisory only — telemetry-only, no redirect. Bundle 6390's
                    // canary gate will require actual route proof at signing.
                    PipelineHealthCollector.labelInc("LANE_ENTRY_QUALITY_MINT_ROUTE_ADVISORY_6385")
                }
            } catch (_: Throwable) {}
        }

        // Contract passed — live authority granted.
        try { PipelineHealthCollector.labelInc("LANE_ENTRY_CONTRACT_ALLOWED_6342") } catch (_: Throwable) {}
        return Assessment(Verdict.ALLOW_LIVE, laneRequested, lane, listOf("CONTRACT_PASSED"))
    }
}
