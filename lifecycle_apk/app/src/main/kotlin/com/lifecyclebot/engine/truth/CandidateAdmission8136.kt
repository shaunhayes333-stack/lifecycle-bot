package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.cortex.LaneCheatSheet8323.NeutralOrigin8323
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8136 §ONE_CANDIDATE_ADMISSION_RECORD.
 *
 * 5.0.8127 top refusals: 729 generic score floor (CANONICAL_V3_SCORE_FLOOR_7243), 230 losing tactic, 192 proven-only,
 * 161 negative timing. Each came from its own gate reading its own slice of the evidence, so a candidate whose OWN
 * record proved it pays (a fired setup on 30+ graded labels with mean - SE above cost) could still be refused by the
 * generic V3 meme score (a prior that scores fresh launches 9-32), and the executor's pre-lease floor refused the
 * same candidate a second time on the same generic number. The reverse also happened: a lane-wide bypass (ladder,
 * lane labels, retired veto population, playbook score) cleared the generic floor for a coin whose selected setup
 * was losing on its own labels.
 *
 * One record per candidate now compares, in one place: lane + setup, regime + lifecycle stage, input freshness,
 * expected executable gross move, round-trip cost (fees, tips, slippage, impact), expected net and downside, the
 * setup / timing / cell / stage evidence with its confidence interval (n, mean, stderr), runner-tail potential and
 * the safety refusals, and returns ONE terminal admission with its evidence trace:
 *
 *   ADMIT       supported candidate-specific edge (specific = true), or the generic prior clears (specific = false)
 *   REFUSE      hard safety, structural selling risk, a candidate-specific loss pattern, adverse timing, bad
 *               execution economics (specific = true) — or no supported edge and the generic prior fails
 *   DEFER_DATA  core inputs unobserved or the price stale: recoverable, re-evaluated within a bounded window
 *               ([deferBudget8136]); never NO_TRIGGER, never a fabricated setup, never a permanent verdict.
 *
 * The generic V3 score is a PRIOR: once this record admits on supported specific edge, a generic score floor does
 * not independently refuse it (FinalDecisionGate.playbookClearsFloor7937 → [floorVerdict8136]). Thin positive
 * evidence (n under [SUPPORT_MIN_N_8136]) never bypasses the generic prior. A runner label never overrides a proven
 * loss pattern, a hostile mint, structural risk or bad economics: those are checked first.
 */
object CandidateAdmission8136 {
    /** V5.0.9978 — Pure: a structural refusal's basis, naming the test that fired (RUG_PRONE stage or the launch structure). */
    internal fun structureBasis9978(structure: String): String = "STRUCTURAL_RISK_8136_" + structure.trim().take(48)

    /** V5.0.9978 — Pure: the reason a row shows; a basis that only adds detail to the reason (the named structure) is shown. */
    internal fun namedReason9978(reason: String, basis: String): String =
        basis.takeIf { reason.isNotBlank() && it.length > reason.length && it.startsWith(reason + "_") } ?: reason


    enum class Terminal8136 { ADMIT, REFUSE, DEFER_DATA }

    /** One measured record: [n] graded labels, mean and standard error (%). [netOfCost]: the labels already carry the round trip. */
    data class Evidence8136(
        val kind: String,
        val id: String,
        val n: Int,
        val meanPct: Double,
        val sePct: Double,
        val runnerRate: Double = Double.NaN,
        val netOfCost: Boolean = true,
        /** V5.0.8198 — the late (60-minute, label slot "240") read of the same record: n and mean net (%). */
        val lateN: Int = 0,
        val lateMeanPct: Double = Double.NaN,
        /** V5.0.8290 — the record is OUTLIER_SUSPECT (RobustLabelRead8185): it proves nothing for live money. */
        val suspect8290: Boolean = false,
        val hunterPick: RunnerHunter9230.EntryPick? = null,
    ) {
        val lowerPct: Double get() = if (meanPct.isFinite() && sePct.isFinite()) meanPct - sePct else Double.NaN
        val upperPct: Double get() = if (meanPct.isFinite() && sePct.isFinite()) meanPct + sePct else Double.NaN
        val compact: String get() = "$kind:$id n$n ${fmt8136(meanPct)}±${fmt8136(sePct)}"
    }

    /** Everything the admission compares for one candidate (mint + lane + selected setup). Pure data. */
    data class Candidate8136(
        val mint: String,
        val lane: String,
        /** The strategy the coin trades as (LanePlaybook7907.selectedSetup8094); null when it could not be classified. */
        val selectedSetup: String?,
        val regime: String = "",
        val stage: String = "",
        /** Age of the last observed price; Long.MAX_VALUE when the coin was never priced. */
        val priceAgeMs: Long = 0L,
        /** Core classifier inputs the coin is missing (LanePlaybook7907 DATA_INCOMPLETE), e.g. "shape:UNKNOWN". */
        val missingInputs: List<String> = emptyList(),
        val expectedGrossPct: Double = Double.NaN,
        val costPct: Double = Double.NaN,
        /** V5.0.8209 — the executable size (SOL) [costPct] was quoted for, and that quote's breakdown; immutable with the decision. */
        val costSizeSol: Double = Double.NaN,
        val costBreakdown: String = "",
        val costMargin8391: Double = NetEdge8030.EDGE_MULT,
        val downsidePct: Double = Double.NaN,
        /** Executable move per fired setup; an alternative cannot inherit the selected setup's economics. */
        val expectedGrossBySetup: Map<String, Double> = emptyMap(),
        /** Every fired setup's own record in this lane (the selected one included). */
        val setups: List<Evidence8136> = emptyList(),
        val cell: Evidence8136? = null,
        /** The selected setup's record at the coin's current timing band. */
        val timing: Evidence8136? = null,
        val stageRecord: Evidence8136? = null,
        /** The tactic the coin would be traded as, when its realised record in this lane is losing. */
        val losingTactic: String? = null,
        /** A fresh launch: its price must be fresher ([HOT_STALE_PRICE_MS_8136]). */
        val hotLaunch: Boolean = false,
        val safetyRefusal: String? = null,
        val structuralRisk: String? = null,
        /** V5.0.9896 (R950) — the coin's own buyers are arriving in its wave and it is not stalled at its top (R276's read). */
        val structureOwnBuyers9896: Boolean = false,
        /** V5.0.9948 (R941) — the coin waits while one wallet's whole sale could drop its price 75 % or more (OneWalletDrop9948). */
        val oneWallet9948: String? = null,
        val genericScore: Double = Double.NaN,
        val genericFloor: Double = Double.NaN,
        /** V5.0.8153 — each fired setup's record at the coin's CURRENT timing band (StrategyRank8153 ranks with it). */
        val setupTimings: Map<String, Evidence8136> = emptyMap(),
        /** Candidate generation pinned by the live admission adapter; 0 for pure fixtures. */
        val candidateVersion: Long = 0L,
        /**
         * V5.0.8169 — true (live adapter): a CELL / STAGE loss pattern refuses only on [cellLoss8169] / [stageLoss8169],
         * the records booked since the grading epoch (ForwardReturnLabeler7731.freshCellStatFor8169); older evidence
         * decays to neutral. False (pure fixtures): [cell] / [stageRecord] are the loss records, as before.
         */
        val lossEpochAware8169: Boolean = false,
        /** V5.0.8238 — true (live adapter, LIVE account): the generic prior alone cannot admit real money. */
        val live: Boolean = false,
        val cellLoss8169: Evidence8136? = null,
        val stageLoss8169: Evidence8136? = null,
        /** 8213: fresh qualified, authoritative native verdict of THIS lane, not an inferred score or another lane's claim. */
        val nativeQualified8213: Boolean = false,
        /** Native's own named setup is retained when optional playbook features prevent classification. */
        val nativeSetup8213: String? = null,
        val entryWait8506: String? = null,
        /**
         * V5.0.9603 — the coin's life read when the stage read says PAST_PEAK and this lane has no confirmed reclaim
         * (share of the life peak @ the peak's age, e.g. "0.44@225m"). Non-null refuses a LIVE buy at step 1.
         */
        val pastPeak9603: String? = null,
        /** V5.0.9603 — the tape's answer on this coin's life was asked under 5 s ago; a LIVE buy waits for it once. */
        val lifePending9603: Boolean = false,
        /** V5.0.9606 — the coin is under a fresh top of its own and its own last-minute prints are sells (CoinLife9603.fading9606). */
        val freshTopFading9606: String? = null,
        /** V5.0.9724 — every price of the coin's own last hour sits inside one narrow band (CoinLife9603.flatHour9724). */
        val flatHour9724: String? = null,
        /** V5.0.9607, V5.0.9609 — the reason this LIVE buy waits on the coin's own chart (ChartDirection9607: its trade history
         * reads red, or stalled at its own high), or null; [chartRead9607] is the read itself, for the trace. */
        val chartWait9607: String? = null,
        val chartRead9607: String = "",
        /** V5.0.9746 — LIVE: this coin's own run or measured edge answers an unread flow / stage. It answers nothing else. */
        val answersFlow9746: Boolean = false,
        /** V5.0.9612 — the coin's own market cap and pool liquidity (USD) at this decision; NaN when unread. */
        val capUsd9612: Double = Double.NaN,
        val liqUsd9612: Double = Double.NaN,
        /** V5.0.9612 — the lane's move before the spent-move cut (StrategyMove8153.uncutGrossPct); NaN when unread. */
        val uncutGross9612: Double = Double.NaN,
        /** Executed-print velocity witness, current for at most 20 seconds (RunTape8293). */
        val highVelocityTape8520: Boolean = false,
        /** Conservative 30m GROSS executed-tape cohort lower bound; NaN when evidence is thin. */
        // Retained for research/replay compatibility; never phase authority.
        val tapeLowerGross8520: Double = Double.NaN,
        /**
         * V5.0.8507 — the coin is a watchlist re-check (TokenState.source WATCHLIST: re-hydrated by the pair poll, no live
         * discovery event). 8506: that source n1270 -10.9% 5-min net and 349 of the buy-qualified rows; its live buys all
         * bought the top. Read only by the native-qualified live opinion door below.
         */
        val watchlistRecheck8507: Boolean = false,
        /**
         * V5.0.8245 — RunnerGrab7967: this coin is a grab right now (proven runner cell n >= 20, mean - SE >= +20% net
         * at 60 m; chart firming / not breaking; hard safety and Mayhem clear; the grab record standing). Candidate-
         * specific positive evidence at the SUPPORTED margin beside the setup / cell / Cortex records; it never carries
         * the coin's own losing cell and still answers to economics and the data step's critical inputs.
         */
        val runnerGrab8245: Evidence8136? = null,
        /**
         * V5.0.8283 — core history inputs this token is too young to have (LifecycleData8283: a 5 m move at 15 s, shape
         * before 30 s). Recorded in the trace and NOT waited for; they are never in [missingInputs] and never filled in.
         */
        val historyUnavailable8283: List<String> = emptyList(),
        /**
         * V5.0.8290 — the lane's realised label-to-bank shortfall (points, LIVE only).
         * V5.0.8316 §THE_SHORTFALL_IS_ONE_WAY — the records above are RAW: the loss tests ([losing8136], [clearlyLosing8136],
         * [provenLosing8136]) read them as graded. 8290 took the shortfall off every record at build, so a +20 % SHITCOIN
         * setup read -23 % and refused as SETUP_RECORD_LOSING (8314: 48 ADMIT / 3,626 REFUSE). The shortfall now lives
         * only in the shifted twins below, which the SUPPORT tests read ([supported8136], [bestSetup8153], edge assembly):
         * it can still deny a positive proof, never manufacture a loss.
         */
        val liveShortfall8290: Double = 0.0,
        /**
         * V5.0.8323 — the lane's cheat sheet (LaneCheatSheet8323) per fired setup: [SHEET_FAVOUR_8323] supports (its record
         * cleared its prior with evidence and the bank agrees), [SHEET_AVOID_8323] refuses (a clear loss on its labels or live
         * closes, not on its re-probe slot). Setups absent are NEUTRAL: the existing rules decide.
         */
        val sheet8323: Map<String, String> = emptyMap(),
        /**
         * V5.0.8324 §TAIL_AWARE_LOSS — runner lanes only (live adapter): the lane's measured runner share and runner premium
         * (E[run] - E[non-run], points) from the Cortex tail pond (CortexTailEv8324). The LOSS tests read each record credited
         * the runners its sample could still be missing ([tailCredited8324]); NaN (pure fixtures, scalp lanes) = as before.
         */
        val tailLaneRate8324: Double = Double.NaN,
        val tailPremium8324: Double = Double.NaN,
        /**
         * V5.0.8325 §LIVE_NEEDS_LOCAL_LANE_AND_SETUP — live adapter, LIVE account only: the lane's own live closes
         * [closes, mean %] (Cortex7885.laneRealised8295) and the lane's own graded label pond (executable-net, Cortex7885
         * tailPond8324) as a record. Null (pure fixtures, paper) = not judged here. See [liveLocalGuard8325].
         */
        val laneRealised8325: DoubleArray? = null,
        val laneLabel8325: Evidence8136? = null,
        /**
         * V5.0.8424 — this candidate is the shut lane's admitted PROBE (LaneRealisedProbe8424 via
         * EntryEconomics8329.laneRealisedRefusal8329 == null): the realised-loss governor sizes it down, it does not refuse it.
         */
        val laneProbe8424: Boolean = false,
        /**
         * V5.0.8429 — the lane's one PROBE slot is open to this candidate (LaneRealisedProbe8424.slotOpen8429: no live position
         * open in the lane, no other coin's fresh claim). A learned-negative record door (setup / cell / stage / tactic /
         * timing / falling-hour / cheat sheet) then counts and sizes down instead of refusing: the record can only change
         * with a new close, and a lane that never trades never gets one. Hard safety, structure, economics and data still bind.
         */
        val recordProbe8429: Boolean = false,
        /**
         * V5.0.8418 — why the SELECTED setup's expected move is NaN (NetEdge8030.moveWait8418): [NetEdge8030.MOVE_WAIT_HISTORY_8418]
         * (a sparse history: the data step waits for "move:HISTORY_SPARSE", which a candle / hour arrival answers) or
         * [NetEdge8030.MOVE_WAIT_FALLING_8418] (a momentum lane's falling hour with no supported strategy: an observation, not
         * missing data — refused as [FALLING_HOUR_UNPROVEN_8418], never deferred forever). Null = a number, or no reason known.
         */
        val moveWait8418: String? = null,
        /**
         * V5.0.8418 — the lane's falling-hour record (FallingHourCohort8418: forward-labelled outcomes, net of cost, of
         * momentum-lane decisions taken on a falling hour with no supported strategy). Read only when [moveWait8418] is
         * the falling hour: proven losing refuses, anything less defers until the hour turns. Null = nothing graded.
         */
        val fallingHourProof8418: Evidence8136? = null,
        /** Current predicate matches, independent of whether a historical performance book exists yet. */
        val firedSetups8528: Set<String> = emptySet(),
        /** V5.0.8537 — the learned edge model's prediction for this coin and whether it has earned authority (EdgeModel8537). */
        val edge8537: EdgeModel8537.Verdict? = null,
        /** V5.0.8538 — LIVE: the 5.0.8069–8114 positive edge this coin carries (LiveEdgeGate7877.edge8114Live8538), else null. */
        val liveEdge8114: String? = null,
        /** V5.0.8723 — this lane's record of the coin's origin x age x pool cell when it is proven to pay (PayingCell8723). */
        val marketCell8723: Evidence8136? = null,
        /** V5.0.8546 — LIVE, Solana meme lane, and MemeRegime8546 reads COLD (every source losing). */
        val regimeCold8546: Boolean = false,
        /** V5.0.9176 — LIVE: a repeat READY (15 min+ after the coin's first) in a lane whose repeat record is proven losing. */
        val repeatReady9176: String? = null,
        /** V5.0.9001 — LIVE: points the coin's own age band runs below the lane's pooled admitted labels (AgeProof9001). */
        val ageGap9001: Double = 0.0,
        /** Source fire captured with this candidate; policy and telemetry read the same immutable evidence. */
        val launchFire9043: LaunchSniper8748.Fire? = null,
        val launchSnapshotCaptured9043: Boolean = false,
        val sourceExitAt9043: Long = 0L,
        val admissionPrice9067: TokenFacts.Fact? = null,
        val edgeDecisionAt9470: Long = 0L,
        val sheetReadSucceeded8323: Boolean = false,
        val sheetNeutralOrigins8323: Map<String, NeutralOrigin8323> = emptyMap(),
    ) {
        val launchOpportunity9043: Pair<String, Long>? get() = launchFire9043?.let { LaunchSniper8748.opportunity9043(it) }
        /** V5.0.9001 — what comes off a record POOLED over every age (setup, timing, Cortex cohort, runner grab) at a support test. */
        val pooledShortfall9001: Double get() = liveShortfall8290 + ageGap9001
        /** V5.0.8316 — every fired setup's record past the realised shortfall (support tests only). */
        val setupsProof8290: List<Evidence8136> get() = setups.map { LiveAdmissionProof8290.shift8290(it, pooledShortfall9001) ?: it }
        /** V5.0.8316 — each setup's timing-band record past the shortfall (StrategyRank8153's support ranking only). */
        val setupTimingsProof8290: Map<String, Evidence8136> get() = setupTimings.mapValues { LiveAdmissionProof8290.shift8290(it.value, pooledShortfall9001) ?: it.value }
        /** V5.0.8316 — the selected setup's timing record past the shortfall. */
        val timingProof8290: Evidence8136? get() = LiveAdmissionProof8290.shift8290(timing, pooledShortfall9001)
        /** V5.0.8316 — the coin's cell past the shortfall (the live positive cell record). */
        val cellProof8290: Evidence8136? get() = LiveAdmissionProof8290.shift8290(cell, liveShortfall8290)
        /** V5.0.8316 — the post-epoch cell past the shortfall (liveCell8210's support read). */
        val cellLossProof8290: Evidence8136? get() = LiveAdmissionProof8290.shift8290(cellLoss8169, liveShortfall8290)
    }

    /** The one authoritative terminal admission and the evidence trace behind it. */
    data class Decision8136(
        val terminal: Terminal8136,
        val reason: String,
        /** The terminal rests on candidate-specific evidence (true) or on the generic prior / missing data (false). */
        val specific: Boolean,
        val chosenSetup: String?,
        val expectedNetPct: Double,
        val trace: List<String>,
        /** V5.0.8153 — the evidence the terminal and [chosenSetup] rest on (the one identity sizing, seal and exit read). */
        val basis: String = "",
        /** V5.0.8209 — the cost record this terminal was decided on (cost %, size quoted, breakdown); travels to FDG/sizing unchanged. */
        val costPct: Double = Double.NaN,
        val costSizeSol: Double = Double.NaN,
        val costBreakdown: String = "",
        val costMargin8391: Double = NetEdge8030.EDGE_MULT,
        /** Lifecycle prior already weighed against this decision's selected strategy. */
        val evaluatedStage: String = "",
        val evaluatedEntryWait: String? = null,
        val nativePhaseWitness8528: Boolean = false,
        /** V5.0.8535 §P0-03 — the fired setup's own rebound clock settled the generic NO_RECLAIM wait. */
        val strategyClockWitness8535: Boolean = false,
        /** V5.0.8577 — a LIVE candidate its own lane qualified: the gate's learned doors are advisory for it (LaneAuthority8577). */
        val laneQualified8577: Boolean = false,
        /** This setup’s current projected move less the same decision’s sized cost; not a fill. */
        val tokenNetAtSizedCost9553: Double? = null,
        val sheetFence8323: SheetFence8323.Read? = null,
    ) {
        val admitted: Boolean get() = terminal == Terminal8136.ADMIT
        val compact: String get() = "${terminal.name}:$reason${chosenSetup?.let { " setup=$it" } ?: ""} [${trace.joinToString("; ")}]"
    }

    /**
     * V5.0.8418 — a momentum lane's falling hour with no supported strategy (see [Candidate8136.moveWait8418]).
     * Superseded as a terminal (8418 phone run: 403 MOONSHOT refusals on no evidence): kept as the name of the condition.
     */
    const val FALLING_HOUR_UNPROVEN_8418 = "FALLING_HOUR_UNPROVEN_8418"
    /** V5.0.8418 — refused: the lane's falling-hour record is proven losing after cost (FallingHourCohort8418.provenLosing8418). */
    const val FALLING_HOUR_PROVEN_LOSING_8418 = "FALLING_HOUR_PROVEN_LOSING_8418"
    /** V5.0.8418 — deferred: the falling-hour record is not proven; the candidate is re-judged when its hour turns. */
    const val FALLING_HOUR_DEFER_8418 = "DATA_DEFER_FALLING_HOUR_8418"  // "DATA_DEFER_" keeps FdgReceipt8397 reading it as a data wait

    /**
     * V5.0.8435 — Pure: a defer that waits on a KNOWN market condition of the coin (its falling hour) rather than on a
     * missing input. It stays a DEFER (re-judged when the condition changes) but asks no fetch: none can answer it.
     */
    fun conditionWait8435(reason: String?): Boolean = reason == FALLING_HOUR_DEFER_8418
    /** V5.0.8418 — the missing input a falling-hour defer waits for: the hour reading (re-observed via the chg fetch). */
    const val FALLING_HOUR_WAIT_8418 = "chg:FALLING_HOUR_8418"

    internal const val SUPPORT_MIN_N_8136 = 30
    internal const val LOSING_MIN_N_8136 = 12
    internal const val PROVEN_LOSING_MIN_N_8136 = 30
    internal const val PROVEN_LOSING_PCT_8136 = -2.0
    internal const val TAIL_MIN_N_8136 = 100
    internal const val TAIL_MIN_RATE_8136 = 0.10
    internal const val STALE_PRICE_MS_8136 = 5L * 60_000L
    internal const val HOT_STALE_PRICE_MS_8136 = 60_000L

    // V5.0.8170: incomplete optional chart context is not equal to missing executable proof.
    // Even a genuinely profitable, graded setup must NOT compensate for an unobserved
    // sellable venue, liquidity, supply/decimals, price or cost.
    private val CRITICAL_MISSING_8170 = setOf(
        "LIQ", "LIQUIDITY", "PRICE", "ECONOMICS", "ROUTE", "SELLABILITY",
        "TOKEN_MAP", "MINT", "IDENTITY", "DECIMALS", "SUPPLY", "DEPTH", "QUOTE",
        // V5.0.8283 — wallet balance, sellability and economic cost by their other names: binding at every lifecycle stage.
        "WALLET", "BALANCE", "WALLET_BALANCE", "SELLABLE", "COST", "EXECUTABLE_PRICE",
        // V5.0.8418 — an unknown expected move ("move:HISTORY_SPARSE", the named form of "economics") is economics: binding.
        "MOVE",
    )
    fun criticalMissing8170(missing: String): Boolean =
        missing.substringBefore(':').trim().uppercase() in CRITICAL_MISSING_8170


    internal fun fmt8136(v: Double): String = if (v.isFinite()) (if (v.toRawBits() < 0L) "" else "+") + NetEdge8030.fixedSigned9729(v, 1) else "-"   // V5.0.9729 — "%+.1f" without a Formatter

    /** Remove only a classifier's absent liquidity claim when a fresh source supplied that fact.
     * Low-liquidity/sellability refusals remain binding downstream. */
    internal fun resolvedMissingInputs(missing: List<String>, liquidityObserved: Boolean): List<String> =
        missing.filterNot { liquidityObserved && it.substringBefore(':').trim().uppercase() in setOf("LIQ", "LIQUIDITY") }

    // ── pure evidence tests ──

    /**
     * Pure: a record supports admission — [SUPPORT_MIN_N_8136]+ labels and mean - SE above the bar (0 for labels already
     * net of cost, else [costPct]); or, on [TAIL_MIN_N_8136]+ labels, a positive point estimate over the bar with
     * [TAIL_MIN_RATE_8136]+ of its labels running (the runner-tail test, LiveEdgeGate7877.runnerVerdict).
     */
    fun supported8136(e: Evidence8136?, costPct: Double): Boolean {
        // V5.0.8290 — an outlier-suspect record never supports an admission (LiveAdmissionProof8290 rule 1).
        if (e == null || e.suspect8290 || e.n < SUPPORT_MIN_N_8136 || !e.lowerPct.isFinite()) return false
        val bar = if (e.netOfCost) 0.0 else if (costPct.isFinite() && costPct > 0.0) costPct else return false
        if (e.lowerPct > bar) return true
        return e.n >= TAIL_MIN_N_8136 && e.meanPct > bar && e.runnerRate.isFinite() && e.runnerRate >= TAIL_MIN_RATE_8136
    }

    /** An unsupported earlier provider must not hide a later supported pocket. Preserve provider precedence among valid proofs. */
    internal fun selectMarketEvidence8961(records: List<Evidence8136>, shortfall: Double, cost: Double): Evidence8136? =
        selectMarketEvidence8961(records.asSequence(), shortfall, cost)

    /**
     * Pure (V5.0.9177): the gross a coin carrying the measured READY pocket ([market] of ReadyPocket9161.KIND_9161, read past the
     * live shortfall) is judged on when its hand-built move [gross] is weaker than the pocket's after-cost lower bound plus the
     * round trip [costPct]; null when the move stands (no pocket, no proven positive bound, unknown cost, a missing move — the
     * 8965 fallback owns that — or a move already at or above the bound).
     */
    internal fun pocketGross9177(market: Evidence8136?, gross: Double, costPct: Double): Double? {
        // V5.0.9328 — the FULL-proven base pocket answers the same way (see the call site)
        if (market == null || (market.kind != ReadyPocket9161.KIND_9161 && market.kind != BasePocket8904.KIND_8904 &&
                market.kind != DeepPool9569.KIND_9569 && market.kind != EarlyReLook9589.KIND_9589) || !gross.isFinite()) return null   // V5.0.9569 — the deep pool's per-token bound too
        val lower = market.lowerPct
        if (!lower.isFinite() || lower <= 0.0 || !costPct.isFinite() || costPct < 0.0) return null
        val g = if (market.netOfCost) lower + costPct else lower
        return g.takeIf { it > gross }
    }

    /** Read each provider at most once and stop at the first supported proof. Later readers may load books and count reads. */
    internal fun selectMarketEvidence8961(records: Sequence<Evidence8136?>, shortfall: Double, cost: Double): Evidence8136? {
        var first: Evidence8136? = null
        for (record in records) {
            // A fresh fire time does not make the fitted model's pooled return a mint receipt.
            // Filter before remembering the fallback as well as before checking support.
            if (record == null || record.kind == RunnerModel8861.KIND_8861) continue
            if (first == null) first = record
            if (supported8136(LiveAdmissionProof8290.shift8290(record, shortfall), cost)) return record
        }
        return first
    }

    /**
     * Pure (V5.0.8324): [e] read for a LOSS test on a runner lane — its mean credited the runners its sample could plausibly
     * still be missing (CortexTailEv8324.missedRunnerPts8324). A record whose runner share is unknown, or no measured lane
     * premium, is returned unchanged. Never used by a support test.
     */
    internal fun tailCredited8324(e: Evidence8136?, laneRate: Double, premium: Double): Evidence8136? {
        if (e == null || !e.runnerRate.isFinite() || !e.meanPct.isFinite()) return e
        val pts = com.lifecyclebot.engine.cortex.CortexTailEv8324.missedRunnerPts8324(e.n.toDouble(), e.runnerRate, laneRate, premium)
        return if (pts > 0.0) e.copy(meanPct = e.meanPct + pts) else e
    }

    const val LIVE_LANE_LOSING_8325 = "LIVE_LANE_REALISED_LOSING_8325"
    const val LIVE_LANE_LABELS_8325 = "LIVE_LANE_LABELS_NOT_POSITIVE_8325"
    const val LIVE_TAIL_ALONE_8325 = "LIVE_TAIL_EVIDENCE_ALONE_8325"
    /** V5.0.8325 — a lane label pond judges the lane on this many graded records. */
    internal const val LANE_LABEL_MIN_N_8325 = 20

    /**
     * Pure (V5.0.8325 §LIVE_NEEDS_LOCAL_LANE_AND_SETUP): why a LIVE candidate about to be admitted may not be, else null.
     *  - the lane's own live closes are losing (3+, mean < 0: LaneRealisedGovernor8295) — the governors already deny a setup
     *    record full proof there, so a cohort / cell / runner-grab / favour read was the door that let losers in;
     *  - the lane's own graded labels (20+, executable-net) are not positive;
     *  - (withdrawn V5.0.8328, see the body) the admitting [edge] is a lane-wide read and [own] is not positive on 12+ labels.
     * Paper and pure fixtures (null lane fields) are unchanged. Hard safety, economics and data refusals came first.
     */
    internal fun liveLocalGuard8325(c: Candidate8136, edge: Evidence8136?, own: Evidence8136?): String? {
        if (!c.live) return null
        // V5.0.8424 — the lane's admitted probe passes this door (LaneRealisedProbe8424: one small-stake position at a time).
        if (com.lifecyclebot.engine.cortex.LaneRealisedGovernor8295.tailRefuted8295(c.laneRealised8325) && !c.laneProbe8424) return LIVE_LANE_LOSING_8325
        val lane = c.laneLabel8325
        // V5.0.8395 (R5) — explicit precedence: safety > candidate-specific valid negatives > COMPLETE supported candidate
        // proof > lane prior. The realised-loss governor above stays separate and binding. A heterogeneous lane-label average
        // yields only to the chosen setup's own live record, supported after cost on at least as many labels as the prior.
        if (lane != null && lane.n >= LANE_LABEL_MIN_N_8325 && !(lane.meanPct > 0.0)) {
            if (setupProofSupersedesLanePrior8395(own, c.costPct)) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LANE_PRIOR_SUPERSEDED_BY_SETUP_PROOF_8395_${c.lane.uppercase()}") } catch (_: Throwable) {}
                return null
            }
            // V5.0.8418 §LANE_PRIOR_SIZES_DOWN_NOT_HALTS — the lane-wide label average (every coin the lane looked at, junk
            // included, still carrying the pre-8418 9 % mark cost) refused EVERY live candidate in the lane: 735 of 1,751
            // refusals on the 8418 phone run with the evidence hold gone. Owner policy is size down, not halt, and live size
            // already starts at the small stake until the lane's own live closes prove; so the prior is counted, not binding.
            // The realised-loss governor above (LIVE_LANE_REALISED_LOSING_8325) still refuses.
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LANE_LABEL_PRIOR_ADVISORY_8418_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return null
        }
        // V5.0.8328 — the third read (LIVE_TAIL_ALONE_8325: a lane-wide edge with the setup's own record absent, thin or
        // not positive) is withdrawn: it bound the thin one-SE live loss the 8316 directive made advisory (8257 band) and
        // refused a setup with no record at all. The setup's own clear loss still refuses upstream (clearlyLosing8136);
        // [own] stays in the signature for the trace line.
        return null
    }

    /**
     * V5.0.8429 §A_LOSING_RECORD_SIZES_DOWN_IT_DOES_NOT_HALT — may [door] (a learned-negative record refusal) stand aside for
     * this candidate as the lane's one probe? True only when the lane's probe slot is open to it ([Candidate8136.recordProbe8429]);
     * the door is then counted and traced, never silently dropped. 8422: TIMING_ADVERSE 647, FALLING_HOUR 344, SETUP_RECORD
     * 290 on MOONSHOT alone, every one a book filled in the 9 %-cost / wrong-mark era with no trade able to change it.
     */
    private fun probe8429(c: Candidate8136, trace: MutableList<String>, door: String): Boolean {
        if (!c.recordProbe8429) return false
        trace += "probe8429=$door"
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LEARNED_RECORD_PROBE_8429_$door") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LEARNED_RECORD_PROBE_8429_${c.lane.uppercase()}") } catch (_: Throwable) {}
        return true
    }

    /** Pure (V5.0.8395): the chosen setup's own record is complete (>= the lane-prior sample) and supported after cost. */
    fun setupProofSupersedesLanePrior8395(own: Evidence8136?, costPct: Double): Boolean =
        own != null && !own.suspect8290 && own.n >= LANE_LABEL_MIN_N_8325 && supported8136(own, costPct) && !losing8136(own)

    /** Pure: losing on its own evidence — [LOSING_MIN_N_8136]+ labels and mean + SE below zero (LanePlaybook7907.setupRecordNegative8094). */
    fun losing8136(e: Evidence8136?): Boolean =
        e != null && e.n >= LOSING_MIN_N_8136 && e.upperPct.isFinite() && e.upperPct < 0.0

    /**
     * V5.0.8257 §A_THIN_BOOK_MUST_NOT_LOCK_ITSELF — 5.0.8256 (327 s): FDG 0 allow / 1,424 block, of which SETUP_RECORD_LOSING
     * 296 + TIMING_ADVERSE 177 + CELL/STAGE 235 + PROVEN_SETUP_ONLY 148 were learned-negative records on an 18-trade,
     * PF 0.10 book; the operator reset learning and the bot bought at once. A record of 12+ labels whose mean sits
     * one SE below zero refused live as if proven, so a lane that had lost a dozen forward labels could never trade
     * to earn the next ones. A thin record binds live only when the loss is CLEAR on its own sample — mean two SE
     * below zero (the n>=30 proven form is unchanged). Inside the one-SE band it is advisory: traced, counted, and the
     * candidate falls through to the edge test, where without a supported setup it is a generic-prior candidate
     * (generic floor / exploration slot), never a bypass of economics or safety.
     */
    fun clearlyLosing8136(e: Evidence8136?): Boolean =
        losing8136(e) && e != null && (provenLosing8136(e) || (e.meanPct + 2.0 * e.sePct) < 0.0)

    /** Pure: proven losing — [PROVEN_LOSING_MIN_N_8136]+ labels and mean + SE below [PROVEN_LOSING_PCT_8136]. */
    internal fun provenLosing8136(e: Evidence8136?): Boolean =
        e != null && e.n >= PROVEN_LOSING_MIN_N_8136 && e.upperPct.isFinite() && e.upperPct < PROVEN_LOSING_PCT_8136

    /**
     * Pure (V5.0.8198) — the 8114 stage rule's runner exemption (TokenMetricStageRouter.judgeStage7928: "the late read that
     * spares runner lanes"): a stage whose 5-minute labels lose but whose 60-minute labels pay (STAGE_LATE_MIN_N_8198+, mean
     * net > 0) is a runner stage, not a losing one. 8136 re-implemented the stage veto here without it, so every stage that
     * pays late (the 600-700% runs) was refused on its 5-minute read while LiveEdgeGate's own 7928 read still spared it.
     */
    fun stageLatePays8198(e: Evidence8136?): Boolean =
        e != null && e.lateN >= STAGE_LATE_MIN_N_8198 && e.lateMeanPct.isFinite() && e.lateMeanPct > 0.0

    /** Same bar as TokenMetricStageRouter.STAGE_MIN_N_7928 (one rule for both readers). */
    const val STAGE_LATE_MIN_N_8198 = 30

    internal const val STALE_CELL_TRACE_8169 = "staleCellLossDecayed8169="
    internal const val STALE_STAGE_TRACE_8169 = "staleStageLossDecayed8169="

    /** Pure (V5.0.8169): the all-time record [full] proves a loss that the post-epoch record [fresh] does not. */
    fun staleLoss8169(epochAware: Boolean, full: Evidence8136?, fresh: Evidence8136?): Boolean =
        epochAware && provenLosing8136(full) && !provenLosing8136(fresh)

    /** Pure: positive but thin — under [SUPPORT_MIN_N_8136] labels; it never bypasses the generic prior. */
    fun thinPositive8136(e: Evidence8136?): Boolean =
        e != null && e.n in 1 until SUPPORT_MIN_N_8136 && e.meanPct.isFinite() && e.meanPct > 0.0

    /** Pure: is the price too old to trade on? A hot launch moves faster, so its bar is tighter. */
    fun priceStale8136(priceAgeMs: Long, hotLaunch: Boolean, live: Boolean = false, feedPeriodMs: Long = 0L): Boolean =
        priceAgeMs < 0L || priceAgeMs > (if (live) { (if (hotLaunch) PriceAge8549.LIVE_HOT_STALE_MS_8549 else PriceAge8549.LIVE_STALE_MS_8549) + feedPeriodMs.coerceAtLeast(0L) }
            else if (hotLaunch) HOT_STALE_PRICE_MS_8136 else STALE_PRICE_MS_8136)   // V5.0.8549 — LIVE meme bars

    /**
     * V5.0.8855 §A_PRICE_IS_STALE_AGAINST_ITS_OWN_FEED — 5.0.8853: CRYPTO_ALT sent 139 live candidates, 0 allowed, 115 of them
     * DATA_INCOMPLETE_DEFER (deferCause8700: CRYPTO_MOONSHOT|PRICE_STALE=40). The LIVE bar is 30 s, measured on meme coins
     * that move 13 % between decision and fill (8549); the crypto desk's prices come from DynamicAltTokenRegistry, which
     * refreshes each one every 60 s — so a crypto price was "stale" for half of every minute by construction, and no wait
     * could cure it. A desk candidate's price is stale once it is older than its feed's own refresh period plus the bar.
     * Pure: the refresh period of the feed behind [lane]'s prices (0 = a streamed meme price, the bar alone).
     */
    fun feedPeriodMs8855(lane: String): Long =
        if (lane.trim().uppercase().startsWith("CRYPTO_")) com.lifecyclebot.perps.DynamicAltTokenRegistry.PRICE_REFRESH_MS_8855 else 0L

    /**
     * Shared across all twelve native specialists. Missing optional classifier inputs are NOT an execution-safety
     * failure when a fresh authoritative native lane verdict, a named native strategy, a passing score and a sized,
     * positive-after-cost quote are already available. Never synthesise a price, a route, a quote or an edge:
     * absent/stale executable facts still defer, and known-negative evidence is handled before this helper.
     */
    internal fun optionalNativeContextClears8213(c: Candidate8136, gross: Double): Boolean =
        nativeQualifiedClears8259(c, gross) &&
            c.genericScore.isFinite() && c.genericFloor.isFinite() && c.genericScore >= c.genericFloor

    /**
     * V5.0.8259 — the specialist's own qualification: its native mandate fired a NAMED setup on THIS token with a fresh
     * price, known economics that clear the round trip, every critical executable fact observed, no safety or structural
     * refusal.
     *
     * V5.0.8279 §SELECT_LIKE_8114 — this is the lane's OPINION, not a proven candidate-specific edge. 8259 admitted it as
     * `specific = true`, which stood down every learned quality filter downstream (LiveEdgeGate: proven-only door, chase
     * rule, timing / picked-setup / tactic negatives, watch-first; FDG: V3 base signal, legacy edge veto, cell proof
     * ladder, fresh-launch learned prior) — the filters that selected the 8085–8114 runners. 8261 live book: 18.2 % WR,
     * pf 0.67, MOONSHOT buys at $16k on a firing IGNITION while the playbook read the setup negative. The native admit
     * is now a non-specific admit behind the generic V3 floor (7843): every 8114 door decides it again.
     */
    internal fun nativeQualifiedClears8259(c: Candidate8136, gross: Double): Boolean =
        c.nativeQualified8213 &&
            com.lifecyclebot.engine.cortex.SetupAuthority8535.namedEvent(c.nativeSetup8213) &&
            c.costPct.isFinite() && c.costPct > 0.0 &&
            !priceStale8136(c.priceAgeMs, c.hotLaunch, c.live, feedPeriodMs8855(c.lane)) &&
            c.missingInputs.none(::criticalMissing8170) &&
            c.safetyRefusal == null && c.structuralRisk == null &&
            NetEdge8030.entryClears8030(gross, c.costPct, c.costMargin8391)

    /**
     * V5.0.8520 — use observed extreme tape velocity as a candidate-specific phase witness.
     * This clears only the auxiliary chart/phase/reclaim wait. It never overrides missing
     * price, quote, token-map, sellability, safety, structural risk, losing evidence or
     * the lane's own score and sized executable cost margin. The material-headroom
     * witness belongs to this mint; the global tape cohort is not its phase.
     */
    internal fun highVelocityFastTrack8520(c: Candidate8136): Boolean =
        c.live && c.highVelocityTape8520 && !c.watchlistRecheck8507 &&
            c.lane.uppercase() in setOf("MOONSHOT", "SHITCOIN", "EXPRESS") &&
            c.entryWait8506 in setOf("FLOW_UNOBSERVED", "STAGE_UNRESOLVED", "NO_PHASE_TRIGGER", "NO_RECLAIM") &&
            c.stage !in setOf("DUMPING", "PEAK_EXHAUSTION", "RUG_PRONE") &&
            optionalNativeContextClears8213(c, c.expectedGrossPct) &&
            com.lifecyclebot.engine.RunTape8293.conservativeNetFastTrack8520(c.expectedGrossPct, c.costPct)

    /** A generic chart classifier's no-match cannot erase a named strategy that actually fired.
     * This settles only NO_PHASE_TRIGGER; it grants no statistical edge and skips no later check.
     */
    internal fun nativePhaseWitness8528(c: Candidate8136, sheetAvoidBinds9465: Boolean = true): Boolean =
        c.live && c.stage == "NO_SETUP" && c.entryWait8506 == "NO_PHASE_TRIGGER" &&
            !c.selectedSetup.isNullOrBlank() && c.selectedSetup in c.firedSetups8528 &&
            // superseded by V5.0.9465 — an advisory AVOID cannot erase the native witness before its own door is tested.
            // Was: c.sheet8323[c.selectedSetup] != SHEET_AVOID_8323 &&
            (c.sheet8323[c.selectedSetup] != SHEET_AVOID_8323 || !sheetAvoidBinds9465) &&
            optionalNativeContextClears8213(c, c.expectedGrossPct)

    /**
     * V5.0.8535 §P0-03 — a strategy-owned entry clock. The generic NO_RECLAIM wait (stage DUMPING / PEAK_EXHAUSTION) is
     * the momentum-breakout clock; a fired setup whose own clock IS the pullback / dip / reclaim (EntryClock8535:
     * MOMENTUM_PULLBACK_5M, FIRST_DIP_BOUGHT, TREND_DIP_8383, PEAK_RECLAIM_8383 …) is judged on its own witness. Like
     * [nativePhaseWitness8528] it grants no statistical edge and skips no later check: loss records, economics, the
     * critical inputs, safety and structure still bind.
     */
    internal fun strategyClockWitness8535(c: Candidate8136, sheetAvoidBinds9465: Boolean = true): Boolean =
        c.live && c.entryWait8506 == "NO_RECLAIM" &&
            !c.selectedSetup.isNullOrBlank() && c.selectedSetup in c.firedSetups8528 &&
            com.lifecyclebot.engine.cortex.EntryClock8535.ownsReclaim(c.selectedSetup) &&
            // superseded by V5.0.9465 — the same resolved AVOID authority owns the strategy clock and final refusal.
            // Was: c.sheet8323[c.selectedSetup] != SHEET_AVOID_8323 &&
            (c.sheet8323[c.selectedSetup] != SHEET_AVOID_8323 || !sheetAvoidBinds9465) &&
            optionalNativeContextClears8213(c, c.expectedGrossPct)

    // ── the decision ──

    internal const val SIGNED_NATIVE_9885 = "NATIVE_SIGNED_SETUP_9885"

    // Only the selected native event, executable on the current snapshot,
    // may answer a generic prior. No signal transfers across setups.
    private fun signedNative9885(c: Candidate8136, chosen: String?, gross: Double): Boolean =
        c.live && c.liveEdge8114 == LiveEdgeGate7877.SIGNED_DEMAND_9885 &&
            chosen != null && chosen == c.nativeSetup8213 && chosen in c.firedSetups8528 &&
            nativeQualifiedClears8259(c, gross) && (ownNetAtSizedCost9553(c, chosen) ?: 0.0) > 0.0

    /** Pure (V5.0.9892, R920): a setup fired on this coin's own frame, any of them (5.0.9793's NO_SETUP test). */
    internal fun anySetupFired9892(c: Candidate8136): Boolean = c.firedSetups8528.any { it.isNotBlank() }

    private fun ownNetAtSizedCost9553(c: Candidate8136, setup: String?): Double? {
        if (setup.isNullOrBlank() || !c.costSizeSol.isFinite() || c.costSizeSol <= 0.0 ||
            !c.costPct.isFinite() || c.costPct < 0.0) return null
        val gross = if (setup == c.selectedSetup) c.expectedGrossPct else c.expectedGrossBySetup[setup] ?: return null
        return (gross - c.costPct).takeIf { it.isFinite() }
    }

    /** Pure: the one terminal admission for [c]. Order: safety, structure, loss patterns, timing, economics, data, edge, prior. */
    fun decide8136(c: Candidate8136, doorBinds8393: (String) -> Boolean = { true }): Decision8136 {
        val trace = ArrayList<String>(10)
        // V5.0.9465 — resolve once, only when an AVOID is actually consulted. Hard safety returns before this lazy read.
        // The runtime callback combines the existing per-coin/native policy with this door's existing R109 target book.
        val sheetAvoidBinds9465 by lazy(LazyThreadSafetyMode.NONE) {
            c.sheet8323.values.none { it == SHEET_AVOID_8323 } || doorBinds8393("SHEET_AVOID_8323")
        }
        trace += "lane=${c.lane} version=${c.candidateVersion} setup=${c.selectedSetup ?: "-"} regime=${c.regime.ifBlank { "-" }} stage=${c.stage.ifBlank { "-" }}${if (c.hotLaunch) " hot" else ""}"
        var sheetFence8323: SheetFence8323.Read? = null
        var decisionGross = c.expectedGrossPct
        var net = if (decisionGross.isFinite() && c.costPct.isFinite()) decisionGross - c.costPct else Double.NaN
        trace += "gross=${fmt8136(decisionGross)} cost=${fmt8136(c.costPct)} net=${fmt8136(net)} downside=${fmt8136(c.downsidePct)}" +
            (if (c.costSizeSol.isFinite()) " costSize=${"%.4f".format(c.costSizeSol)}SOL" else "")
        if (c.ageGap9001 > 0.0) trace += "ageGap9001=${fmt8136(-c.ageGap9001)} off the pooled records (setup / timing / cortex / runner grab) for this coin's age band"
        if (c.liveShortfall8290 > 0.0) trace += "liveShortfall8290=${fmt8136(-c.liveShortfall8290)} off every label record at the support tests (loss tests read raw, 8316)"
        fun done(t: Terminal8136, reason: String, specific: Boolean, setup: String?, basis: String = ""): Decision8136 =
            Decision8136(t, reason, specific, setup, net, trace.toList(), basis.ifBlank { reason },
                costPct = c.costPct, costSizeSol = c.costSizeSol, costBreakdown = c.costBreakdown, costMargin8391 = c.costMargin8391,
                evaluatedStage = c.stage, evaluatedEntryWait = c.entryWait8506,
                nativePhaseWitness8528 = t == Terminal8136.ADMIT && setup == c.selectedSetup && nativePhaseWitness8528(c, sheetAvoidBinds9465),
                strategyClockWitness8535 = t == Terminal8136.ADMIT && setup == c.selectedSetup && strategyClockWitness8535(c, sheetAvoidBinds9465),
                tokenNetAtSizedCost9553 = if (t == Terminal8136.ADMIT) ownNetAtSizedCost9553(c, setup) else null,
                sheetFence8323 = sheetFence8323)

        // V5.0.8868 §A_PROVEN_FORECAST_IS_NOT_PARKED_ON_AN_OPTIONAL_READ — the learned model's proven call (its lane's
        // picks, or since 8868 the conviction tier the forecast sits in) is candidate-specific evidence. It was read only at
        // step 6, after the flow / stage wait, the falling-hour defer and the unknown-move data wait had parked the coin: on
        // the owner's 19 Nov dataset twelve coins forecast at +17 to +44 % between 14:51 and 15:22 each paid (+6.8 to +120 %)
        // and live bought none. Safety, structure, stale price, every critical fact, economics and every refusal still bind.
        val edgePick8868 = EdgeModel8537.callOf(c.edge8537) == EdgeModel8537.Call.POSITIVE

        // 1. hard safety and structural selling risk: nothing overrides them.
        c.safetyRefusal?.let { trace += "safety=$it"; return done(Terminal8136.REFUSE, "SAFETY_REFUSED_8136", true, c.selectedSetup) }
        // V5.0.9948 (R941) — owner, 31 Dec: no buy, on any coin at any age, while one wallet's sale could drop it 75 % or more
        c.oneWallet9948?.let { trace += "oneWallet9948"; return done(Terminal8136.REFUSE, it, true, c.selectedSetup) }
        // V5.0.9603 §THE_COINS_WHOLE_LIFE_TIMES_THE_BUY — owner, 17 Dec: "it has the ability to read the tokens way fucking
        // better than that and has bought at the right time in the token life cycles successfully before". The stage read
        // times the buy again: a coin the life read stages PAST_PEAK (CoinLife9603: at 0.60 or less of its own peak with the
        // peak 10+ minutes old, or under 0.85 of a peak 60+ minutes old) is not bought LIVE by a lane with no confirmed
        // reclaim. This sits at step 1 because every later step had become a way round the stage: the entry wait yields to
        // a supported setup (8511), a native phase (8528), a strategy clock (8535), the edge model (8868), the fast track
        // (8520); learned doors are advisory (8577); the pick (9022), the fire (9025) and the launch edge (9277) pass
        // refusals. None of them sees this refusal: it is binding in LaneAuthority8577, hard in PaperMirror8757 and
        // never passed by LaunchEdge9275. It is not a learned door and no record retires it; it changes with a backtest
        // and the owner's word (LOCKED RULE R174). Paper is not refused here: it keeps the stage's own record.
        if (c.live && c.pastPeak9603 != null) {
            trace += "life9603=${c.pastPeak9603} stage=${c.stage}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${CoinLife9603.REASON_9603}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, CoinLife9603.REASON_9603, true, c.selectedSetup)
        }
        // The first live look at a coin old enough to have a past waits once, at most 5 s, for the tape's read of that past.
        // V5.0.9933 (R408): a coin first heard after its birth also waits while the chain read of its gap is queued, at most 9 min.
        if (c.live && c.lifePending9603) {
            trace += "lifePending9603"
            return done(Terminal8136.REFUSE, CoinLife9603.PENDING_9603, false, c.selectedSetup)
        }
        // V5.0.9606 §A_COIN_FALLING_FROM_A_FRESH_TOP_ON_SELLS_WAITS — owner 17 Dec: "nearly everything it buys has just
        // pumped, is at peak or is flat"; "build the peak guard". ON1 (ygUTcDWE) was bought at 0.56 of a peak 3.4 minutes
        // old with its own tape 80 % sells and sold 19 s later at -27 %. Two of the coin's own current readings must agree
        // (CoinLife9603.fadingFromFreshTop9606); the reason carries LIFE_SPENT_9603, so every list that never passes the
        // life read never passes this either, and each wait is graded coin by coin in the COIN LIFE section (R176).
        if (c.live && c.freshTopFading9606 != null) {
            trace += "fade9606=${c.freshTopFading9606}"
            try { CoinLife9603.noteFade9606(); com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FRESH_TOP_FADING_9606_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, CoinLife9603.FADE_REASON_9606, true, c.selectedSetup)
        }
        // V5.0.9724 §A_COIN_THAT_HAS_NOT_MOVED_IN_AN_HOUR_WAITS (R196) — the coin's own last hour of prices, nothing else:
        // no cost, lane, setup or cohort. The reason carries LIFE_SPENT_9603, so every list that honours the life read
        // honours this one, and each waited coin is graded in the COIN LIFE section. The first price outside ends it.
        if (c.live && c.flatHour9724 != null) {
            trace += "flat9724=${c.flatHour9724}"
            try { CoinLife9603.noteFlat9724(); com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FLAT_HOUR_9724_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, CoinLife9603.FLAT_REASON_9724, true, c.selectedSetup)
        }
        // V5.0.9607 §EVERY_LANE_BUYS_A_GREEN_CHART_FIRST, rewritten in V5.0.9609 — owner, 18 Dec 00:38: "I cant keep buying
        // highs", "all lanes should be trying to buy into a green chart as a priority"; 02:34 on the 9607 build: "its blocking
        // everything"; 02:35: "it pulls the full token history when it draws the data per mint. theres no excuse". No winner in
        // his 17 and 18 Dec reports was bought below its previous bar (7JmUG1 -21.4 %, jHT5o1 -15.1 %, ALTSZN -9.6 %, 4nudep
        // -8.9 %), and 62d38G and HfMbPy were bought flat at their own high after the run. 9607 read the bot's polled candles
        // and refused a coin with no candle yet: CT1ZRn was refused with 32 trades on its tape (x12.0 at 30 s), 4kFXFn
        // (+116.6 % since) and CdsnnU (+96.6 %) the same way, 8hc8um (+156.1 %) on a polled mark that had not moved. The read
        // now comes from the coin's own trade history (TradeTape8100, the history HeliusCurveTape8354.hydrate9257 fills), and
        // a LIVE buy waits only on a real read of it: while the price is down 1 %+ against both 60 s and 5 min ago, and at
        // 0.97+ of the coin's own high unless it is up 1 %+ over 60 s (ChartDirection9607). An unread direction can still wait on the separate 9735 wave check.
        // It sits at step 1 for the reason 9603 does: every later step is a way round a timing read. Binding in
        // LaneAuthority8577 for a lane's own buy and a model pick, hard in PaperMirror8757; an armed launch fire and a launch
        // door pass (R20) are not stopped by it. Not a learned door; it changes with a backtest and the owner's word (R177).
        val chartWait9882 = ChartDirection9607.executionChartWait9882(c.chartWait9607)
        if (c.live && chartWait9882 != null) {
            trace += "chart9607=${c.chartRead9607}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${c.chartWait9607}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, chartWait9882, true, c.selectedSetup)
        }
        // V5.0.8546 — the regime master switch: in a COLD meme market (MemeRegime8546) LIVE opens nothing new. A door: its
        // refused record can unbind it. (V5.0.8687 — a paper-book family proof no longer carries a coin past it.)
        if (c.live && c.regimeCold8546 && doorBinds8393(LIVE_REGIME_COLD_8546)) {
            trace += "regimeCold8546"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${LIVE_REGIME_COLD_8546}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, LIVE_REGIME_COLD_8546, false, c.selectedSetup)
        }
        // V5.0.9176 — a repeat READY in a lane whose own repeat record is proven losing (RepeatReady9176; a verified-record door)
        if (c.live && c.repeatReady9176 != null && doorBinds8393(RepeatReady9176.REASON_9176)) {
            trace += "repeatReady9176 ${c.repeatReady9176}"
            return done(Terminal8136.REFUSE, RepeatReady9176.REASON_9176, true, c.selectedSetup)
        }
        // V5.0.8221 §P0d — a FRESH_LAUNCH statistical refusal (learned negative
        // setup record from FreshLaunchSelector7737) is NOT a hard structural
        // hazard. Pre-8221 the structuralRisk field conflated both and short-
        // circuited admission before alternative supported setups were
        // evaluated, so cell/kind-proven alternatives from the same lane never
        // got their chance. Operator 8220 forensic: MONEROCHAN +27139% refused
        // on FRESH_LAUNCH_SETUP_STOPS_FIRST_7737 while the lane had other
        // qualified evidence. The learned refusal falls through here into the
        // alternative-setup evaluation; a true RUG_PRONE still refuses hard.
        c.structuralRisk?.let {
            val isLaunchLearned = it.startsWith("FRESH_LAUNCH_")
            // V5.0.9896 (R950) — the coin's own facts decide, never a pooled record. superseded: 8696 / 8755 let the lane's (or all
            // lanes') record of graded refusals turn this refusal on and off (the retired-gate and record-binds reads, both
            // removed), a pooled grade deciding a live coin, which the owner's hard rule bans ("never grade or
            // score a token with aggregate data"; R194). The stage itself is read per coin (TokenMetricStageRouter, where an active
            // curve is now known by its curve key, not only by a fresh reserve read: 14 of the 17 runners it refused on 9842 were
            // curve coins staged as thin pools). A thin pool that ran and is still at its high (THIN_LIQ_RUNUP alone) is a chase:
            // it is bought there only as any coin at its high is (R265 / R276 / R311), with its own buyers arriving in its wave.
            // Valuation air (VALUATION_AIR: a read pool, an observed book, sellers ahead) binds.
            val ownBuyersAtHigh9896 = !isLaunchLearned && c.structureOwnBuyers9896 && "THIN_LIQ_RUNUP" in it && "VALUATION_AIR" !in it
            if (ownBuyersAtHigh9896) trace += "structureOwnBuyers9896=$it"
            if (!isLaunchLearned && !ownBuyersAtHigh9896) {
                trace += "structure=$it"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("STRUCTURAL_RISK_8136_WHY_${it.take(40)}") } catch (_: Throwable) {}  // V5.0.8500
                // V5.0.9978 — the refusal names the structure that fired (its basis; the reason stays the door's one word), so the
                //    setups page and the runner trace say which test refused a coin: Dirtgod (HLdmQ7, x8.57 in 2 min, 9973) and
                //    6SYZk4FF were shown only as STRUCTURAL_RISK_8136, with no way to tell a one-wallet pump from a thin pool's run.
                return done(Terminal8136.REFUSE, "STRUCTURAL_RISK_8136", true, c.selectedSetup, basis = structureBasis9978(it))
            }
            if (isLaunchLearned) {
                trace += "launchLearned=$it"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ADMISSION_LAUNCH_LEARNED_FALLTHROUGH_8221") } catch (_: Throwable) {}
            }
        }

        // 2. candidate-specific loss patterns. The coin's own cell proven to pay, or another fired setup supported on its
        //    own record, is the strategy instead (LiveEdgeGate7877: cellOrKindProven8094 / provenSetup8056 multi-strategy).
        // Pre-8210 all-mode cells are audit history, not candidate-specific live approval evidence.
        val liveCell8210 = if (c.lossEpochAware8169) c.cellLoss8169 else c.cell
        // V5.0.8316 — support is read on the cell past the realised shortfall; the loss tests below read the raw cell.
        val liveCellProof8290 = if (c.lossEpochAware8169) c.cellLossProof8290 else c.cellProof8290
        // V5.0.8723 / 8724 — THIS lane's record of the coin's market cell (origin x age x pool, PayingCell8723), proven to pay
        // past the lane's realised shortfall. Precedence (8724): it is positive lane-specific evidence about a narrower
        // group of coins than the lane's stage record, so it answers the generic waits for an unobserved flow / stage and
        // the lane-wide stage record, and it is an admitting edge. It never answers hard safety, structure (RUG_PRONE),
        // executable economics, the selected setup's own losing record, its timing band, the cheat sheet, the lane's own
        // losing cell or the lane's realised live losses: measured evidence about this strategy outranks it.
        val market8723 = LiveAdmissionProof8290.shift8290(c.marketCell8723, c.liveShortfall8290)?.takeIf { supported8136(it, c.costPct) }
        val carried8723 = market8723 != null
        // V5.0.8971 — a proven pocket (agreement / base / lane pocket) answers the lane's own cell prior: see [POCKET_KINDS_8971].
        val pocketAnswersCell8971 = market8723 != null && market8723.kind in POCKET_KINDS_8971
        if (carried8723) {
            trace += "marketCell8723=${market8723?.compact}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKET_CELL_PAYS_8723_${c.lane.uppercase()}") } catch (_: Throwable) {}
        }
        val fastTrack8520 = highVelocityFastTrack8520(c)
        // The runtime adapter supplies only setups whose current predicates fired.
        // Compare them before a generic stage/flow-data wait: that optional context
        // is not an extra mandatory input of an independently observed setup.
        // superseded by V5.0.9465 — val bestSetup = bestSetup8153(c) filtered AVOID before checking its authority.
        val bestSetup = bestSetup8153(c, sheetAvoidBinds9465)
        // V5.0.8539 — owner: "there are still 0 paper meme trades". PAPER is where the stack's strategies are tried: a coin its
        // own lane qualified is explored through the generic entry waits, the falling-hour wait, an unread expected move and
        // the economics margin (each recorded). Rug / safety / structure / stale price / critical facts still refuse paper.
        val paperExplore8539 = paperExplores8539(c)
        if (paperExplore8539) trace += "paperExplore8539"
        val nativePhase8528 = nativePhaseWitness8528(c, sheetAvoidBinds9465)
        val strategyClock8535 = strategyClockWitness8535(c, sheetAvoidBinds9465)
        if (strategyClock8535) {
            // V5.0.8535 §P0-03 — the strategy-specific signal and the generic clock it answered are both on the record.
            trace += "strategyClock8535=${c.selectedSetup}@${com.lifecyclebot.engine.cortex.EntryClock8535.of(c.selectedSetup)} answers=${c.entryWait8506}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ENTRY_WAIT_STRATEGY_CLOCK_8535_${c.lane.uppercase()}_${c.selectedSetup}") } catch (_: Throwable) {}
        }
        if (c.live && c.entryWait8506 != null) {
            val wait = c.entryWait8506
            val missing = when (wait) {
                "FLOW_UNOBSERVED" -> "swaps,bp,chg"
                "STAGE_UNRESOLVED" -> "shape,chg,bp"
                else -> null
            }
            // V5.0.8539 — owner: the meme trader's specialists trade on their own. A flow / stage read the bot cannot observe
            // (8538 run: DATA_INCOMPLETE_DEFER_8136 x3,614, launchTape missing on 36,617 classifications while the PumpPortal
            // per-coin tape is denied) no longer parks a coin its own lane brain has qualified: the read is optional for it.
            // The tape already witnessed a current event. Do not ask a
            // generic score to reconstruct optional flow ahead of the setup.
            val specialist8539 = specialistQualified8539(c) ||
                (wait == "FLOW_UNOBSERVED" && signedNative9885(c, c.selectedSetup ?: c.nativeSetup8213, c.expectedGrossPct))
            if (missing != null && !fastTrack8520 && bestSetup == null && !carried8723) {
                if (!specialist8539 && !edgePick8868) {
                    if (!c.answersFlow9746) {
                        trace += "entryWait8506=$wait"
                        trace += "missing=$missing"
                        return done(Terminal8136.DEFER_DATA, "DATA_INCOMPLETE_DEFER_8136", false, c.selectedSetup)
                    }
                    trace += "confirmedRun9746 optionalFlow=$missing"
                } else trace += (if (specialist8539) "specialistQualified8539" else "edgeModelProven8868") + " optionalFlow=$missing"
            }
            if (missing != null && fastTrack8520) trace += "fastTrack8520=$wait executedTapeObserved; optionalStage=$missing"
            else if (missing != null) trace += "supportedSetup8521=${bestSetup?.id} optionalStage=$missing"
            // V5.0.8511 §4A — the generic stage/flow wait no longer pre-empts candidate-specific evidence. It refuses only when
            // (a) no setup of this candidate is SUPPORTED after cost on its own record (bestSetup8153: lower bound past the
            // cost bar or a proven tail; suspect / sheet-AVOID records never count), and (b) its door still binds
            // (Rehearsal8339 / FdgGate8365 demotion, the same test every other non-safety door takes). A supported setup or a
            // demoted door falls through to every later door: losing cell/stage, timing, economics at the quoted size.
            // Safety, structure and the critical input/economic gates below still bind.
            val supported8511 = bestSetup
            // V5.0.8539 — the owning lane's own qualification answers an unobservable flow read and the shared menu's
            // no-match (NO_PHASE_TRIGGER): 8538 run CASHGEN native 53/100 Y refused ENTRY_NO_PHASE_TRIGGER_8506 x308.
            val specialistAnswers8539 = specialist8539 && (missing != null || wait == "NO_PHASE_TRIGGER")
            if (specialistAnswers8539 && missing == null) trace += "specialistQualified8539 ownTrigger=${c.nativeSetup8213 ?: c.lane}"
            // V5.0.8868 — the model's proven call answers the same unobservable flow / stage read (a read the bot could not
            // take, not an observation of the coin); an observed wait (dumping, rug-prone, no trigger) still meets its door.
            val edgeAnswers8868 = edgePick8868 && missing != null
            // V5.0.9746 — so does a confirmed run, and every check below still reads the coin (8297 skipped them all).
            val runAnswers9746 = c.answersFlow9746 && missing != null
            if (!fastTrack8520 && !specialistAnswers8539 && !edgeAnswers8868 && !runAnswers9746 && !(paperExplore8539 && wait != "RUG_PRONE")) {
                // The original 8511 binding door remains unchanged for ordinary candidates.
                if (supported8511 == null && !(carried8723 && wait != "RUG_PRONE") && !nativePhase8528 && !strategyClock8535 && doorBinds8393("ENTRY_${wait}_8506"))
                    return done(Terminal8136.REFUSE, "ENTRY_${wait}_8506", true, c.selectedSetup)
            }
            trace += if (fastTrack8520) "entryWait8506=$wait overriddenBy=FRESH_EXECUTED_TAPE_8520"
                else if (supported8511 != null) "entryWait8506=$wait overriddenBy=${supported8511.id}"
                else if (nativePhase8528) "entryWait8506=$wait observedSetup8528=${c.selectedSetup} nativeOpinionNotProvenEdge"
                else if (strategyClock8535) "entryWait8506=$wait ownClock8535=${c.selectedSetup} nativeOpinionNotProvenEdge"
                else if (edgeAnswers8868 && !specialistAnswers8539) "entryWait8506=$wait overriddenBy=EDGE_MODEL_8868"
                else if (runAnswers9746 && !specialistAnswers8539) "entryWait8506=$wait overriddenBy=CONFIRMED_RUN_9746"
                else "entryWait8506=$wait doorAdvisory"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                (if (supported8511 != null) "ENTRY_WAIT_SUPPORTED_SETUP_FALLTHROUGH_8511_" else "ENTRY_WAIT_DOOR_ADVISORY_8511_") + c.lane.uppercase()) } catch (_: Throwable) {}
        }
        val cellSupported = supported8136(liveCellProof8290, c.costPct)
        // V5.0.8153 — every fired setup ranked on its own record AND its timing band (StrategyRank8153): a supported setup
        //    losing at this point of the move is not the strategy; ties of the conservative net go to the runner rate.
        // V5.0.8324 — the loss tests read the tail-credited record on a runner lane (support tests keep the raw / shifted ones).
        // V5.0.8325 — the loss tests read every record on its own labels again (the 8324 missed-runner credit let thin losing
        //    records trade live: 8323 SHITCOIN 1/7). [tailCredited8324] is no longer read by a live admission test.
        val selectedRec = c.setups.firstOrNull { it.id == c.selectedSetup }
        val timingLoss8324 = c.timing
        var chosen = c.selectedSetup ?: c.nativeSetup8213?.takeIf {
            c.nativeQualified8213 && it.isNotBlank() && !it.equals("NONE", true)
        }
        fun chooseSetup(id: String) {
            chosen = id
            decisionGross = if (id == c.selectedSetup) c.expectedGrossPct
                else c.expectedGrossBySetup[id] ?: Double.NaN
            net = if (decisionGross.isFinite() && c.costPct.isFinite()) decisionGross - c.costPct else Double.NaN
            trace += "economicsSetup=$id gross=${fmt8136(decisionGross)} cost=${fmt8136(c.costPct)} net=${fmt8136(net)}"
        }
        if (losing8136(selectedRec)) {
            // V5.0.8198 — precedence 2 before 3: the selected setup's own losing record is candidate-specific negative
            //    evidence about THIS executable strategy. Only an independently supported alternative setup (a different
            //    strategy, with its own economics) replaces it; a positive cell record names no strategy and no longer
            //    lets the proven-losing setup trade ("carried by cell" admitted it under SPECIFIC_EDGE_PROVEN).
            if (bestSetup == null) {
                trace += "setupLosing=${selectedRec?.compact}${if (cellSupported) " cellSupported=${c.cell?.compact} names_no_strategy" else ""}"
                // V5.0.8257 — a thin record inside one SE of zero is advisory, not a live refusal (see clearlyLosing8136).
                if (clearlyLosing8136(selectedRec) && doorBinds8393("SETUP_RECORD_LOSING_8136") && !probe8429(c, trace, "SETUP_RECORD_LOSING_8136")) return done(Terminal8136.REFUSE, "SETUP_RECORD_LOSING_8136", true, c.selectedSetup)
                // V5.0.8316 — the 8290 "liveThinLossBinds" live refusal is withdrawn (8314: SETUP_RECORD_LOSING 407 on
                //    records the shortfall had shifted below zero): 8257's rule holds live too — only a CLEAR loss refuses;
                //    a thin one-SE loser falls to the generic prior, where economics, safety and the V3 floor decide.
                trace += "setupLosingThin=advisory"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SETUP_RECORD_LOSING_THIN_ADVISORY_8257") } catch (_: Throwable) {}
            } else {
                trace += "altSetup=${bestSetup.compact} over ${selectedRec?.compact}"
                chooseSetup(bestSetup.id)
            }
        }
        // V5.0.8323 — the lane's cheat sheet: an AVOIDED strategy (a clear loss on its labels or live closes, and not on its
        //    re-probe slot) trades only as a supported / favoured alternative; with none it refuses. NEUTRAL falls through.
        val checkedSetup8323 = chosen
        if (checkedSetup8323?.let { c.sheet8323[it] } == SHEET_AVOID_8323) {
            // superseded by V5.0.9465 — the old alternative pivot ran even when the final AVOID door was advisory.
            if (!sheetAvoidBinds9465) {
                trace += "sheetAvoid8323=$chosen advisory9465"
                sheetFence8323 = SheetFence8323.read(checkedSetup8323, SheetFence8323.Use.AVOID_ADVISORY)
            } else if (bestSetup != null && bestSetup.id != chosen) {
                trace += "sheetAvoid8323=$chosen altSetup=${bestSetup.compact}"
                sheetFence8323 = SheetFence8323.read(checkedSetup8323, SheetFence8323.Use.AVOID_PIVOT)
                chooseSetup(bestSetup.id)
            } else {
                trace += "sheetAvoid8323=$chosen"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHEET_AVOID_REFUSED_8323_${c.lane.uppercase()}") } catch (_: Throwable) {}
                // superseded by V5.0.9465 — the same doorBinds8393("SHEET_AVOID_8323") result was already used upstream.
                if (!probe8429(c, trace, "SHEET_AVOID_8323")) {
                    sheetFence8323 = SheetFence8323.read(checkedSetup8323, SheetFence8323.Use.AVOID_REFUSAL)
                    return done(Terminal8136.REFUSE, "SHEET_AVOID_8323", true, chosen)
                }
                sheetFence8323 = SheetFence8323.read(checkedSetup8323, SheetFence8323.Use.AVOID_PROBE)
            }
        } else if (checkedSetup8323 != null) {
            val read = c.sheet8323[checkedSetup8323]
            if (read == SHEET_FAVOUR_8323) {
                sheetFence8323 = SheetFence8323.read(checkedSetup8323, SheetFence8323.Use.FAVOUR_CHECKED)
            } else if (c.sheetReadSucceeded8323 && read == null &&
                (checkedSetup8323 == c.selectedSetup || c.setups.any { it.id == checkedSetup8323 })) {
                val use = when (c.sheetNeutralOrigins8323[checkedSetup8323]) {
                    NeutralOrigin8323.RECORD -> SheetFence8323.Use.CHECKED_NEUTRAL
                    NeutralOrigin8323.AVOID_REPROBE -> SheetFence8323.Use.CHECKED_NEUTRAL_AFTER_SHEET_REPROBE
                    NeutralOrigin8323.MISSING, null -> SheetFence8323.Use.NO_SHEET_RECORD
                }
                sheetFence8323 = SheetFence8323.read(checkedSetup8323, use)
            }
        }
        // V5.0.8169 — a loss pattern refuses on the record graded since the epoch; an older one is noted and decays to
        //    neutral (the candidate goes on to the generic prior — never to an ADMIT the stale record cannot support).
        val cellLoss = if (c.lossEpochAware8169) c.cellLoss8169 else c.cell  // V5.0.8325 — own labels (no tail credit)
        // V5.0.8212: UNKNOWN is not a lifecycle stage and carries no loss authority.
        // TokenMetricStageRouter.judgeStage7928 explicitly ignores UNKNOWN; 8136 had
        // independently been blocking the same unclassified tokens on STAGE|LANE|UNKNOWN.
        val stageLoss = if (c.stage.equals("UNKNOWN", ignoreCase = true)) null
            else if (c.lossEpochAware8169) c.stageLoss8169 else c.stageRecord  // V5.0.8325 — own labels (no tail credit)
        if (provenLosing8136(cellLoss) && pocketAnswersCell8971) {
            trace += "cellLosing=${cellLoss?.compact} answeredByPocket8971=${market8723?.compact}"
            notePocketCell8971(c.lane, "CELL_PROVEN_LOSING")
        } else if (provenLosing8136(cellLoss) && doorBinds8393("CELL_PROVEN_LOSING_8136")) {
            // V5.0.8240 — the cell (source|lane|mcap|age) is a lane-wide prior over every coin of that shape, exactly like
            //    the stage record below: it names no strategy. 8241 runner ledger: MONPAD +30584% and KimWhale +2962% were
            //    MISSED(CELL_PROVEN_LOSING) while a SUPPORTED setup (n, mean - SE and timing band clearing cost — the
            //    token-specific strategy evidence) had fired on them. As for the stage loss (8173), the supported setup is
            //    the strategy; without one the cell prior refuses. Economics, data and the edge test below still decide.
            if (bestSetup == null) {
                trace += "cellLosing=${cellLoss?.compact}"
                if (!probe8429(c, trace, "CELL_PROVEN_LOSING_8136")) return done(Terminal8136.REFUSE, "CELL_PROVEN_LOSING_8136", true, chosen)
            } else {
                trace += "cellLosing=${cellLoss?.compact} carried by supported setup ${bestSetup.compact}"
                if (chosen != bestSetup.id) chooseSetup(bestSetup.id)
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CELL_LOSS_CARRIED_BY_SUPPORTED_SETUP_8240") } catch (_: Throwable) {}
            }
        }
        if (staleLoss8169(c.lossEpochAware8169, c.cell, cellLoss)) trace += "$STALE_CELL_TRACE_8169${c.cell?.compact}"
        if (provenLosing8136(stageLoss) && !cellSupported && stageLatePays8198(stageLoss)) {
            trace += "stageLosing5m=${stageLoss?.compact} spared late60m=n${stageLoss?.lateN} ${fmt8136(stageLoss?.lateMeanPct ?: Double.NaN)}"
        }
        if (provenLosing8136(stageLoss) && !cellSupported && carried8723) trace += "stageLosing=${stageLoss?.compact} answered by the lane's market cell"
        if (provenLosing8136(stageLoss) && !cellSupported && !carried8723 && !stageLatePays8198(stageLoss) && doorBinds8393("STAGE_PROVEN_LOSING_8136")) {
            // V5.0.8173 — the stage record is a lane-wide prior (every coin of the lane at this lifecycle stage). A fired
            //    setup supported on its own record (StrategyRank8153: n, mean - SE, its own timing band) is the token-specific
            //    edge and is the strategy instead, exactly as for a losing selected setup or tactic above — unless the
            //    coin's own cell is losing. 5.0.8172: STAGE_PROVEN_LOSING refused 432 while LAUNCH_LADDER_PROVEN (n210, auth
            //    1.00) fired on the same launches. Economics, data and the edge test below still decide.
            // V5.0.8180 — bestSetup (SUPPORTED) was null on nearly every live candidate (thin books): the coin's own
            //    evidence at the VALID margin (a fired setup, else its own cell) carries the lane-wide stage loss too.
            val carry8180 = bestSetup ?: StageCarry8180.carry8180(c)
            if (carry8180 == null || (losing8136(cellLoss) && bestSetup == null)) {
                trace += "stageLosing=${stageLoss?.compact}"
                if (!probe8429(c, trace, "STAGE_PROVEN_LOSING_8136")) return done(Terminal8136.REFUSE, "STAGE_PROVEN_LOSING_8136", true, chosen)
            } else {
                trace += "stageLosing=${stageLoss?.compact} carried by ${carry8180.kind.lowercase()} ${carry8180.compact}"
                // A VALID carry is not an edge: the strategy (and its measured economics) changes only for a SUPPORTED setup.
                if (bestSetup != null && bestSetup.id != chosen) chooseSetup(bestSetup.id)
            }
        }
        if (!cellSupported && staleLoss8169(c.lossEpochAware8169, c.stageRecord, stageLoss)) trace += "$STALE_STAGE_TRACE_8169${c.stageRecord?.compact}"
        if (c.losingTactic != null && bestSetup == null && !cellSupported && doorBinds8393("TACTIC_RECORD_LOSING_8136") && !probe8429(c, trace, "TACTIC_RECORD_LOSING_8136")) {
            trace += "tacticLosing=${c.losingTactic}"
            return done(Terminal8136.REFUSE, "TACTIC_RECORD_LOSING_8136", true, chosen)
        }
        // 3. timing: the selected setup's record at this point of the move. A token whose own cell pays has already paid
        //    for its timing (its labels start at the fill latency).
        // V5.0.8144 — the default (selected) setup's adverse timing no longer vetoes before the token's own proven
        //    alternatives are weighed: another fired setup supported on its own record is the strategy instead (the
        //    timing book belongs to the selected setup, not to the alternative).
        if (chosen == c.selectedSetup && losing8136(timingLoss8324) && !cellSupported && bestSetup != null && bestSetup.id != c.selectedSetup) {
            trace += "altSetup=${bestSetup.compact} over timing ${c.timing?.compact}"
            chooseSetup(bestSetup.id)
        }
        if (chosen == c.selectedSetup && losing8136(timingLoss8324) && !cellSupported) {
            trace += "timing=${c.timing?.compact}"
            // V5.0.8257 — the same thin-record rule as the setup record: a clear loss refuses, a one-SE band is advisory.
            if (clearlyLosing8136(timingLoss8324) && doorBinds8393("TIMING_ADVERSE_8136") && !probe8429(c, trace, "TIMING_ADVERSE_8136")) return done(Terminal8136.REFUSE, "TIMING_ADVERSE_8136", true, chosen)
            // V5.0.8316 — the 8290 live thin-loss refusal is withdrawn here too (8314: TIMING_ADVERSE 118); see the setup record above.
            trace += "timingThin=advisory"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TIMING_ADVERSE_THIN_ADVISORY_8257") } catch (_: Throwable) {}
        }

        val chosenRec = c.setups.firstOrNull { it.id == chosen }
        // V5.0.8316 — edge assembly (the SUPPORT tests) reads every record past the realised shortfall: the shifted twins.
        val chosenProof8316 = c.setupsProof8290.firstOrNull { it.id == chosen }
        val edge = listOfNotNull(bestSetup ?: chosenProof8316?.takeIf { supported8136(it, c.costPct) }, liveCellProof8290?.takeIf { cellSupported },
            // A pooled STRONG export can annotate a live mint but cannot award it
            // a specific buy permit or downstream timing/sizing authority on its own.
            LiveAdmissionProof8290.shift8290(c.runnerGrab8245, c.pooledShortfall9001)?.takeIf { grabSupported8245(it) && !losing8136(cellLoss) },   // V5.0.8245 / 8316
            market8723?.takeIf { !losing8136(cellLoss) || pocketAnswersCell8971 })   // V5.0.8723; 8971: a proven pocket answers the cell
            .maxByOrNull { it.lowerPct }
        if (edge?.kind == KIND_RUNNER_GRAB_8245) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ADMISSION_EDGE_RUNNER_GRAB_8245") } catch (_: Throwable) {}
        }
        // Resolve the winning strategy before validating its executable economics.
        if (edge?.kind == KIND_SETUP && edge.id != chosen) chooseSetup(edge.id)

        // V5.0.8846 — the 8845 attempt to use a setup's historical net lower
        // bound as its CURRENT executable gross forecast was invalid: a proven
        // setup with a current +8% move could override that with historical
        // +20% and manufacture an economics approval. The historical record
        // selects a setup, but only the setup's own current quote/move may
        // clear execution economics (8153). Restore the original contract.
        // V5.0.8171 — historical fallbacks are retained only for paper research.
        // A missing live token forecast is a named data wait, never an invented profitable trade.
        if (!c.live && !decisionGross.isFinite() && !c.expectedGrossPct.isFinite() && edge != null && edge.netOfCost &&
            edge.lowerPct.isFinite() && edge.lowerPct > 0.0 &&
            c.costPct.isFinite() && c.costPct >= 0.0) {
            decisionGross = edge.lowerPct + c.costPct
            net = edge.lowerPct
            trace += "grossFromProvenNetLower8171=${fmt8136(edge.lowerPct)} cost=${fmt8136(c.costPct)}"
        }
        // V5.0.8868 — the same fallback from the learned model's proven call when no setup record stands: both moves
        // missing, the call POSITIVE, its record's lower bound above zero. A known current move still wins (8846 doctrine);
        // the economics check below judges the proven bound exactly as it judges any move.
        val modelLower8868 = if (c.live) Double.NaN else EdgeModel8537.provenLower8868(c.edge8537)
        var grossFromModel8868 = false
        if (!c.live && !decisionGross.isFinite() && !c.expectedGrossPct.isFinite() && edgePick8868 &&
            modelLower8868.isFinite() && modelLower8868 > 0.0 && c.costPct.isFinite() && c.costPct >= 0.0) {
            decisionGross = modelLower8868 + c.costPct
            net = modelLower8868
            grossFromModel8868 = true
            trace += "grossFromEdgeModelLower8868=${fmt8136(modelLower8868)} cost=${fmt8136(c.costPct)} " +
                "pred=${fmt8136(c.edge8537?.predPct ?: Double.NaN)} conviction=${fmt8136(c.edge8537?.conviction8868 ?: Double.NaN)}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EDGE_MODEL_GROSS_8868_${c.lane.uppercase()}") } catch (_: Throwable) {}
        }
        // V5.0.8965 §A_POCKET_COIN_IS_PRICED_BY_ITS_POCKET — the same fallback from the proven market cell that carries this coin
        // (8723: the base pocket, the agreement pocket, the lane pocket), exactly as 8918 already does for an unproven falling
        // hour: both moves missing, the cell's after-cost lower bound (past the live shortfall) above zero. A pocket coin is
        // young by definition, so its own move history is what it cannot have yet: 23 Nov 23:47 (5.0.8962) the top reason a
        // pocket coin expired unadmitted was MOVE_HISTORY_SPARSE (evidenceWait8948 expired 10, MOVE_UNREAD 3; BASE_POCKET
        // waits 4 of 8), on a record of n130 +42.1 % lower +31.5 %. A known current move still wins (8846 doctrine) and the
        // falling hour's proven-losing refusal below still binds; the economics check judges this bound like any move.
        var grossFromCell8965 = false
        // 8966: never where the edge assembly keeps the cell out (the lane's own cell record losing).
        if (!c.live && !decisionGross.isFinite() && !c.expectedGrossPct.isFinite() && market8723 != null && (!losing8136(cellLoss) || pocketAnswersCell8971) &&
            market8723.lowerPct.isFinite() && market8723.lowerPct > 0.0 && c.costPct.isFinite() && c.costPct >= 0.0) {
            // a net-of-cost record's bound is a net; a gross record's bound is already the gross move (never counted twice)
            decisionGross = if (market8723.netOfCost) market8723.lowerPct + c.costPct else market8723.lowerPct
            net = decisionGross - c.costPct
            grossFromCell8965 = true
            trace += "grossFromMarketCellLower8965=${fmt8136(market8723.lowerPct)} cost=${fmt8136(c.costPct)} cell=${market8723.compact}"
            noteCellGross8965(c.lane)
        }

        // Historical role-stage estimates no longer supply a missing live gross.
        // Research can still compare the role record via roleLower9223.
        if (c.live && !decisionGross.isFinite() && specialistQualified8539(c)) {
            roleLower9223(c.lane, c.stage)?.let { shadow ->
                trace += "shadowGrossFromRoleStage9223=${fmt8136(shadow)} stage=${c.stage}"
            }
        }

        // V5.0.8418 — the selected setup's move is NaN because its momentum lane's hour is FALLING and nothing supports a
        //    bounce: that is the coin's own observation, refused here by name. 8416: MOONSHOT DATA_INCOMPLETE_DEFER 6,682 — a
        //    falling hour sat in "missing=economics", which no fetch answers, until the window reset and it deferred again.
        val moveWaitChosen8418 = if (chosen == c.selectedSetup) c.moveWait8418 else null
        // V5.0.8418 (phone run: 403 MOONSHOT refusals) — the refusal now needs its own evidence: the lane's falling-hour
        //    record proven losing after cost (FallingHourCohort8418). Unproven, the candidate DEFERS on the hour reading and
        //    is re-judged when the hour turns (the hour is part of its identity, so a held defer is not reused across it).
        // V5.0.8868 — a move supplied by the model's proven call still meets the falling hour's own proven-losing refusal;
        //    only the unproven hour's wait (a defer, not evidence) gives way to it.
        if ((!decisionGross.isFinite() || grossFromModel8868 || grossFromCell8965) && moveWaitChosen8418 == NetEdge8030.MOVE_WAIT_FALLING_8418 && !paperExplore8539) {
            val proof8418 = c.fallingHourProof8418
            // V5.0.9256 — the falling hour's cohort is a pooled record: it binds only once graded on the coins it refused
            if (FallingHourCohort8418.provenLosing8418(proof8418) && doorBinds8393(FALLING_HOUR_PROVEN_LOSING_8418) &&
                !probe8429(c, trace, FALLING_HOUR_PROVEN_LOSING_8418)) {
                trace += "fallingHour8418 setup=${chosen ?: "-"} noSupportedStrategy provenLosing=${proof8418?.compact} cost=${fmt8136(c.costPct)}"
                FallingHourCohort8418.noteDecision8418(c.lane, refused = true)
                return done(Terminal8136.REFUSE, FALLING_HOUR_PROVEN_LOSING_8418, true, chosen)
            }
            if (grossFromModel8868) {
                trace += "fallingHour8418 setup=${chosen ?: "-"} unproven=${proof8418?.compact ?: "n0"} edgeModelProven8868"
            } else {
            if (!c.live && carried8723) {
                // V5.0.8918 — a proven market cell (8723: the base pocket, the agreement pocket) is a record of coins decided in
                // every hour, falling ones included: the unproven falling hour's wait is not a question it leaves open. 21 Nov
                // (5.0.8917): 8 of 34 base-pocket coins deferred DATA_DEFER_FALLING_HOUR_8418 on a record n73 lower +20.7 %.
                trace += "fallingHour8418 setup=${chosen ?: "-"} unproven=${proof8418?.compact ?: "n0"} marketCellCarried8918"
                // the move it answers with is the cell's own proven after-cost lower bound, exactly as the 8171 fallback does
                if (!decisionGross.isFinite() && market8723 != null && market8723.lowerPct.isFinite() && market8723.lowerPct > 0.0 &&
                    c.costPct.isFinite() && c.costPct >= 0.0) {
                    decisionGross = market8723.lowerPct + c.costPct
                    net = market8723.lowerPct
                    trace += "grossFromMarketCellLower8918=${fmt8136(market8723.lowerPct)} cost=${fmt8136(c.costPct)}"
                }
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FALLING_HOUR_ANSWERED_BY_MARKET_CELL_8918_${c.lane.uppercase()}") } catch (_: Throwable) {}
            } else {
            trace += "fallingHour8418 setup=${chosen ?: "-"} noSupportedStrategy unproven=${proof8418?.compact ?: "n0"} deferUntilHourTurns"
            trace += "missing=$FALLING_HOUR_WAIT_8418,economics"
            FallingHourCohort8418.noteDecision8418(c.lane, refused = false)
            return done(Terminal8136.DEFER_DATA, FALLING_HOUR_DEFER_8418, false, chosen)
            }
            }
        }

        // Keep the old pooled READY/BASE forecast for comparison only. It may
        // not replace this candidate's already-computed move or net return.
        val pooledPocketShadow9177 = pocketGross9177(market8723, decisionGross, c.costPct)
        if (pooledPocketShadow9177 != null) {
            val base9328 = market8723?.kind == BasePocket8904.KIND_8904
            trace += "${if (base9328) "shadowGrossFromBasePocket9328" else "shadowGrossFromReadyPocket9177"}=${fmt8136(pooledPocketShadow9177)} retained=${fmt8136(decisionGross)} cost=${fmt8136(c.costPct)}"
        }

        // 4. execution economics: the expected executable move must clear NetEdge8030.EDGE_MULT x the round trip.
        // A missing critical LIVE input means the current executable economics are not ready.
        // Do not terminally refuse on a lower-ranked setup's provisional move while hydration is still due.
        val criticalMissing8170 = c.missingInputs.filter(::criticalMissing8170)
        val econKnown = decisionGross.isFinite() && c.costPct.isFinite()
        val stale = priceStale8136(c.priceAgeMs, c.hotLaunch, c.live, feedPeriodMs8855(c.lane))
        // V5.0.9612 §THE_OFF_PUMP_POCKET_BUYS — owner, 18 Dec: "its strangled the absolute fuck out of all lanes specialists
        // and traders dude. literally nothing is getting thru at all"; "we have to work with the trading data not against it";
        // "remember to grade trading per coin when back testing changes against the token data. we must demonstrate an
        // improvement". His hours export (aate_hours_9597, 76.7 h, 5,027 coins graded on their first decision, one hour on):
        // coins not made on pump.fun at a $10k-$30k cap with a $15k-$50k pool, 69 coins: 43 reached +25 % (62 %), 15 +100 %,
        // 3 +800 %, 6 never reached +25 % and fell 50 % (9 %); every day 5/10, 15/20, 21/35, 2/4. All 5,027 coins: 18 % and
        // 24 %. The same pocket on the 16-17 Dec decision rows (2,360 coins): 18 of 30 reached +25 %, none died. Such a LIVE
        // coin is admitted here, ahead of the economics, data and edge steps, with a fresh price and every critical fact read.
        // Everything above still stood first: safety (LP, holders, authorities), structure, the life read, a fresh top
        // fading and the chart wait (R179).
        // V5.0.9726 — the admission is withdrawn; the coin is counted here and then judged like any other. That evidence was read
        // from prices nobody could sell at: of 51 such coins sampled at random against market candles, 50 have an emptied pool, half
        // had stopped trading within 12 minutes of the look, and 9 of the 20 this record had graded as 15-minute wins had already
        // stopped trading by then.
        if (offPumpPocket9612(c, criticalMissing8170.isEmpty() && !stale)) {
            trace += PocketSignal9613.read9613(c.mint, c.capUsd9612, c.liqUsd9612, ChartDirection9607.executionChartWait9882(c.chartWait9607), c.pastPeak9603, c.freshTopFading9606, true, true).fdgLine9613()
            trace += "offPumpPocket9612 cap=${fmt8136(c.capUsd9612)} liq=${fmt8136(c.liqUsd9612)} gross=${fmt8136(decisionGross)} cost=${fmt8136(c.costPct)} chart=${c.chartRead9607}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${OFF_PUMP_POCKET_9612}_${c.lane.uppercase()}") } catch (_: Throwable) {}
        }
        // V5.0.9619 (R184) — an early-desk coin, decided on its own readings. Owner, 18 Dec: "you have to fucking fix this!!!";
        // "no aggregate data thats a hard chat rule"; "I made the 15% stop fluid". A LIVE coin an early engine named in the last
        // 30 s, that a lane natively qualified, too young for the move model (its history is unavailable, or it is a hot launch),
        // with a fresh price, every critical fact read and no safety, structure, life-spent, fresh-top or chart wait against
        // it, is admitted here: its trip is recorded beside it, never a veto by itself (S11), and no pooled record decides it.
        // 18 Dec 13:46: 32 4x runners refused at the cost check, 29 of them 0-65 s old on a move of 0.0-4.7 from 1-8 bars
        // (ABSOLUTE +6,356 % at 33 s, QSD +4,977 % at 4 s, THÖNK +2,350 % at 36 s, GAMB +1,536 % at 9 s, ...). A coin that
        // already ran is not this: the spent-move cut (LOVEBENCH, FROSTYTO, BEbsmB, ...) stands.
        if (earlyDesk9619(c, criticalMissing8170.isEmpty() && !stale)) {
            trace += "earlyDesk9619 young=${c.historyUnavailable8283.joinToString(",").ifBlank { "hotLaunch" }} move=${fmt8136(decisionGross)} " +
                "uncut=${fmt8136(c.uncutGross9612)} cost=${fmt8136(c.costPct)} native=${c.nativeSetup8213 ?: "-"}"
            // The uncut lane target is not a fresh forecast. Preserve the elected strategy net,
            // including a binding spent move or an unread result. Never transfer another setup's target.
            EarlyDesk9600.noteAdmit9619()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${EARLY_DESK_FIRST_9619}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.ADMIT, EARLY_DESK_FIRST_9619, true, chosen ?: c.nativeSetup8213, "EARLY_DESK_FIRST_9619:${c.lane}")
        }
        // One immutable comparison for this size. The send still checks the actual route.
        val belowCost9645 = econKnown && !NetEdge8030.entryClears8030(decisionGross, c.costPct, c.costMargin8391)
        if (belowCost9645 && paperExplore8539) {
            trace += "paperExplore8539 economicsAdvisory gross=${fmt8136(decisionGross)} cost=${fmt8136(c.costPct)}"
        } else if (!c.live && belowCost9645 &&
            (try { TuningReport8618.refusedPays9338(c.lane, "EXECUTION_ECONOMICS_8136") } catch (_: Throwable) { false })) {
            // V5.0.9338 — retain the desk's historic refusal study for paper exploration only.
            trace += "economicsRefusedPays9338 lane=${c.lane} gross=${fmt8136(decisionGross)} cost=${fmt8136(c.costPct)}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ECONOMICS_REFUSED_PAYS_9338_${c.lane.uppercase()}") } catch (_: Throwable) {}
        } else if (belowCost9645 && (!c.live || criticalMissing8170.isEmpty())) {
            // V5.0.8204 — the refusal names its evidence: expected gross, round-trip cost at the ticket it was costed at
            // (CostMeter8151 last ticket / default), and the cost breakdown. 5.0.8202: 319 economic refusals, no record of
            // which notional or liquidity they were judged at.
            trace += "econRefused8204 gross=${fmt8136(decisionGross)} cost=${fmt8136(c.costPct)} needMult=${c.costMargin8391} " +
                "breakdown=${c.costBreakdown.ifBlank { try { NetEdge8030.lastEntryBreakdown8204() } catch (_: Throwable) { "-" } }}"
            return done(Terminal8136.REFUSE, "EXECUTION_ECONOMICS_8136", true, chosen)
        }

        // 5. data: a stale price or unknown economics defers every candidate; missing classifier inputs defer a candidate
        //    with no supported evidence of its own (its setup cannot be judged yet).
        // V5.0.8283 — history the token is too young to have is recorded here, never waited for (LifecycleData8283).
        if (c.historyUnavailable8283.isNotEmpty()) trace += "historyUnavailable8283=${c.historyUnavailable8283.joinToString(",")} judgedOnLaunchEvidence"
        // V5.0.8531 §MINIMUM_GATE_DECIDES — owner: "if we can clear a minimum gate for tokenomics, metadata etc then the buy
        // should proceed". Only the minimum (fresh price, known economics, every CRITICAL_MISSING_8170 fact: liquidity, route,
        // sellability, mint / decimals / supply, depth, quote, wallet, cost, move) defers; optional chart / tape / context gaps
        // go on to the evidence checks below, which still need positive after-cost evidence for a LIVE admit. superseded:
        // `|| (c.missingInputs.isNotEmpty() && edge == null && !nativeOptional8213 && !nativeLive8259)` (8527: DATA_INCOMPLETE
        // _DEFER_8136 x2,062, DATA_NEVER_ARRIVED x1,131 — tokens parked on launchTape / opp / age / chg / bp).
        if (!econKnown && paperExplore8539 && !stale && criticalMissing8170.isEmpty() && c.costPct.isFinite()) trace += "paperExplore8539 moveUnread"
        if (stale || (!econKnown && !(paperExplore8539 && c.costPct.isFinite())) || criticalMissing8170.isNotEmpty()) {
            // V5.0.8418 — an unknown move names what it waits for (candles / the hour), so its fetch and its arrival match.
            val econMissing8418: List<String> = if (econKnown) emptyList()
                else if (c.costPct.isFinite() && moveWaitChosen8418 == NetEdge8030.MOVE_WAIT_HISTORY_8418) listOf(StrategyMove8153.DEFER_FEATURE_8153)
                else listOf("economics")
            // 8870: only the facts which actually caused this wait belong in its dependency list. Optional shape/tape
            // gaps used to join a PRICE_STALE wait, consume fetch capacity and keep firstMissing alive after price arrived.
            // They remain in the record, without becoming a second requirement that decide8136 never imposed.
            val optionalMissing8870 = c.missingInputs.filterNot { it in criticalMissing8170 }
            if (optionalMissing8870.isNotEmpty()) trace += "optionalUnobserved8170=${optionalMissing8870.joinToString(",")}"
            val missing = (criticalMissing8170 + (if (stale) listOf("price") else emptyList()) + econMissing8418).distinct()
            trace += "missing=${missing.joinToString(",")}"
            if (criticalMissing8170.isNotEmpty()) trace += "criticalUnobserved8170=${criticalMissing8170.joinToString(",")}"
            // V5.0.8966 — a coin that carried market-cell evidence and still waits on its move names why its cell gave none.
            if (!econKnown && c.marketCell8723 != null) {
                val why8966 = cellMoveGap8966(c.marketCell8723, market8723, losing8136(cellLoss), edge, c.costPct)
                trace += "cellMoveGap8966=$why8966"
                noteCellGap8966(c.lane, why8966)
            }
            return done(Terminal8136.DEFER_DATA, "DATA_INCOMPLETE_DEFER_8136", false, chosen)
        }
        // Both flags refer to the same candidate, costs and V3 floor. A deferred
        // decision returns before either flag can be consumed.
        val signedNative = edge == null && signedNative9885(c, chosen, decisionGross)
        val nativeLive8259 = signedNative || (edge == null && optionalNativeContextClears8213(c, decisionGross))
        val nativeOptional8213 = c.missingInputs.isNotEmpty() && nativeLive8259
        // A price/route/cost-proven candidate with POSITIVE candidate-specific graded
        // evidence may trade through an OPTIONAL shape/tape/context gap. Do not
        // reclassify optional absence as a fake signal; retain the gap in its seal.
        if (c.missingInputs.isNotEmpty()) trace += "optionalUnobserved8170=${c.missingInputs.joinToString(",")}"
        if (nativeOptional8213) trace += "nativeOptionalCleared8213=${c.nativeSetup8213} score=${fmt8136(c.genericScore)}"
        edgeModelRefusal8537(c, edge, trace, chosen)?.let { return done(Terminal8136.REFUSE, it, true, chosen) }

        // V5.0.8325 — a LIVE admit needs the lane's and the setup's own evidence positive after cost (tail / cohort reads support only).
        val own8325 = c.setupsProof8290.firstOrNull { it.id == chosen }
        liveLocalGuard8325(c, edge, own8325)?.let { why ->
            trace += "liveLocal8325=$why edge=${edge?.compact ?: "-"} setup=${own8325?.compact ?: "-"}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${why}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            if (doorBinds8393(why)) return done(Terminal8136.REFUSE, why, true, chosen)
        }
        val stageUpper9697 = c.stage?.trim()?.uppercase().orEmpty()
        val setupForDumping9697 = chosen ?: c.nativeSetup8213
        val setupRecForDumping9697 = c.setups.firstOrNull { it.id == setupForDumping9697 } ?: chosenRec
        val isReversalSetup9697 = com.lifecyclebot.engine.cortex.EntryClock8535.actsBeforeHourTurns(setupForDumping9697) ||
            (setupForDumping9697 != null && (setupForDumping9697.contains("RECLAIM", ignoreCase = true) || setupForDumping9697.contains("REVERSAL", ignoreCase = true)))
        val dumpingReversalAllowed9697 = isReversalSetup9697 &&
            (supported8136(setupRecForDumping9697, c.costPct) ||
                (setupForDumping9697 != null && c.firedSetups8528.contains(setupForDumping9697)))
        val dumpingRunnerAllowed9697 =
            edge?.kind == KIND_RUNNER_GRAB_8245 || c.nativeSetup8213 == RUNNER_FORMING_8260
        if (c.live && stageUpper9697 == "DUMPING" && !dumpingReversalAllowed9697 && !dumpingRunnerAllowed9697) {
            trace += "liveDumpingUnproven9678 setup=${setupForDumping9697 ?: "-"} edge=${edge?.compact ?: "-"}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_DUMPING_UNPROVEN_9678_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, "LIVE_DUMPING_UNPROVEN_9678", true, chosen)
        }
        // V5.0.9892 (R920) — 5.0.9793's test restored: stage NO_SETUP refuses a live coin only when NO setup fired on its own
        //    frame. 9885 asked the chosen setup itself to be among them; with 9881's menu-order pick that refused coins a setup
        //    had fired on (613w3AVZ). R229 stands: a coin with nothing fired and no supported record is still refused.
        if (c.live && stageUpper9697 == "NO_SETUP" && !supported8136(chosenRec, c.costPct) &&
            !anySetupFired9892(c) && !dumpingRunnerAllowed9697) {
            trace += "liveNoSetupUnproven9678 native=${c.nativeSetup8213 ?: "-"} edge=${edge?.compact ?: "-"}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_NO_SETUP_UNPROVEN_9678_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, "LIVE_NO_SETUP_UNPROVEN_9678", true, chosen)
        }
        // 6. supported candidate-specific edge: the generic score is only a prior.
        if (edge != null) {
            if (edge.kind == KIND_RUNNER_GRAB_8245) {
                runnerEntry8252[c.mint] = System.currentTimeMillis()
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("RUNNER_FUNNEL_8254_ADMISSION_EDGE") } catch (_: Throwable) {}
            }
            trace += "edge=${edge.compact}${if (edge.runnerRate.isFinite()) " run=${(edge.runnerRate * 100).toInt()}%" else ""}"
            return done(Terminal8136.ADMIT, "SPECIFIC_EDGE_PROVEN_8136", true, chosen, edge.compact)
        }
        // V5.0.8537 — the learned edge model's authoritative pick is candidate-specific proven evidence (EdgeModel8537).
        if (EdgeModel8537.callOf(c.edge8537) == EdgeModel8537.Call.POSITIVE)
            return done(Terminal8136.ADMIT, EDGE_MODEL_PROVEN_8537, true, chosen ?: c.nativeSetup8213, "EDGE_MODEL_8537:${c.lane}")

        // 7. no supported edge: thin positives are noted, never admitted; the generic prior decides.
        listOfNotNull(chosenRec, c.cell).filter { thinPositive8136(it) }
            .forEach { trace += "thinPositive=${it.compact} needs n>=$SUPPORT_MIN_N_8136" }
        if (c.genericScore.isFinite() && c.genericFloor.isFinite()) {
            trace += "generic=${fmt8136(c.genericScore)} floor=${fmt8136(c.genericFloor)}"
            if (!signedNative && c.genericScore < c.genericFloor) return done(Terminal8136.REFUSE, "GENERIC_SCORE_FLOOR_8136", false, chosen)
        }
        // V5.0.8259 / V5.0.8279 §SELECT_LIKE_8114 — the specialist's own qualification admits as a lane OPINION
        // (specific = false): it clears the 8238 "supported record only" lock (which 8114 did not have) but NOT the 8114
        // live doors — LIVE_PROVEN_SETUP_ONLY_8059 with its runner / cold-start / measured-edge exemptions, the chase
        // rule, the learned setup / timing / tactic negatives, watch-first, the V3 base signal and the cell proof ladder
        // all judge it again. Only a SUPPORTED record (step 6) is candidate-specific evidence.
        // V5.0.8507 §WATCHLIST_RECHECK_NEEDS_ITS_OWN_RECORD — a live watchlist re-check admits on the native lane opinion only
        // when its own cell record is supported (the same evidence the 8238 generic-prior door asks for). Paper / shadow keep
        // learning from it; a candidate-specific supported edge (step 6) already admitted above; the closed-loop veto audit
        // (doorBinds8393) unbinds this door if the re-checks it refuses are proven to win.
        if (nativeLive8259 && c.live && c.watchlistRecheck8507 && !cellSupported && doorBinds8393("LIVE_WATCHLIST_RECHECK_UNPROVEN_8507") && !signedNative) {
            trace += "watchlistRecheckUnproven8507 cell=${c.cell?.compact ?: "-"} native=${c.nativeSetup8213}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_WATCHLIST_RECHECK_UNPROVEN_8507_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, "LIVE_WATCHLIST_RECHECK_UNPROVEN_8507", false, chosen)
        }
        // V5.0.8536 — owner: no LIVE buy on the lane's opinion alone. 8535 live: 468 of 625 admissions were this door, every
        // live buy came through it, 0 of 5 won, and its picks fell 9.3 % in 5 minutes against 6.9 % for the coins it refused.
        // LIVE money needs a SUPPORTED record (step 6 above); paper keeps admitting the opinion and grades it, so each setup
        // unlocks for LIVE by itself once its own labels prove it. Not a demotable door: specific, no veto-audit unbind.
        // V5.0.8538 — the opinion is not alone when the coin carries one of the 8069–8114 live edges (a proven cell / kind /
        // setup / lane trigger, a runner cell beating its lane, a promoted specialist, an expert copy, a confirmed run, a
        // runner ticket, the chart reader's BUY): it admits, and LiveEdgeGate7877's live backstop reads the same proof.
        // V5.0.8545 §LIVE_DOES_NOT_BUY_THE_HIGH_ON_AN_UNPROVEN_READ — 8542 live entry quality: at the high n3 w0, near the high
        // n5 w0, CONTROLLED_MARKUP n5 w0; lifetime runner-style live buys LOSS_BOUGHT_TOP 28 of 48. Every runner lane's
        // BREAKOUT / PEAK / DUMP stage records are -12 % .. -22 % (5-min executable net), and a lane-wide losing stage record
        // was "carried" by a merely VALID setup / cell (StageCarry8180) into the lane-opinion admit below. LIVE money now
        // needs this stage's own record SUPPORTED (or a supported setup / cell, which admitted above) to buy a coin in its
        // markup or at its peak. A door: learnt and unlearnt through the refused record (doorBinds8393); paper and
        // the paper book keep entering these coins and grading them.
        if (c.live && liveIntoHigh8545(c.stage) && !supported8136(c.stageLoss8169 ?: c.stageRecord, c.costPct) &&
            !markupNativePasses9337(c, trace) && doorBinds8393(LIVE_INTO_HIGH_UNPROVEN_8545)) {
            trace += "liveIntoHigh8545 stage=${c.stage} record=${(c.stageLoss8169 ?: c.stageRecord)?.compact ?: "-"}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${LIVE_INTO_HIGH_UNPROVEN_8545}_${c.lane.uppercase()}_${c.stage}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, LIVE_INTO_HIGH_UNPROVEN_8545, true, chosen)
        }
        // V5.0.8559 — the launch stage, same rule: 8557 stage records (5-min executable net) LAUNCH SHITCOIN -28.3 % / MOONSHOT
        // -30.6 % / EXPRESS -27.5 % / PROJECT_SNIPER -29.6 % / MANIPULATED -25.4 % / DIP_HUNTER -34.6 %, run <= 5 %; BASE is the
        // only positive stage. LIVE money buys a fresh launch only on that stage's own SUPPORTED record;
        // a learnt door (doorBinds8393); paper and the paper book keep entering launches and grading them.
        if (c.live && liveIntoLaunch8559(c.stage) && !supported8136(c.stageLoss8169 ?: c.stageRecord, c.costPct) &&
            !launchNativePasses9336(c, trace) && doorBinds8393(LIVE_LAUNCH_UNPROVEN_8559)) {
            trace += "liveLaunch8559 stage=${c.stage} record=${(c.stageLoss8169 ?: c.stageRecord)?.compact ?: "-"}"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${LIVE_LAUNCH_UNPROVEN_8559}_${c.lane.uppercase()}") } catch (_: Throwable) {}
            return done(Terminal8136.REFUSE, LIVE_LAUNCH_UNPROVEN_8559, true, chosen)
        }
        // V5.0.9678 (P0-04) — a native opinion alone cannot admit live money into DUMPING, unverified NO_SETUP,
        // or post-pump exhaustion / fading conditions, even when a generic liveEdge8114 or demoted door is present.
        if (nativeLive8259 && c.live) {
            val stageUpper9678 = stageUpper9697
            if (stageUpper9678 == "NO_SETUP" && !supported8136(chosenRec, c.costPct) && !anySetupFired9892(c) && !dumpingRunnerAllowed9697) {
                trace += "liveNoSetupUnproven9678 native=${c.nativeSetup8213 ?: "-"}"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_NO_SETUP_UNPROVEN_9678_${c.lane.uppercase()}") } catch (_: Throwable) {}
                return done(Terminal8136.REFUSE, "LIVE_NO_SETUP_UNPROVEN_9678", true, chosen)
            }
            if (c.pastPeak9603 != null || c.freshTopFading9606 != null || ChartDirection9607.executionChartWait9882(c.chartWait9607) != null) {
                trace += "liveExhaustionConflict9678 life=${c.pastPeak9603 ?: "-"} fade=${c.freshTopFading9606 ?: "-"} chart=${c.chartWait9607 ?: "-"}"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_EXHAUSTION_CONFLICT_9678_${c.lane.uppercase()}") } catch (_: Throwable) {}
                return done(Terminal8136.REFUSE, "LIVE_EXHAUSTION_CONFLICT_9678", true, chosen)
            }
            if (signedNative) return done(Terminal8136.ADMIT, SIGNED_NATIVE_9885, true, chosen, "SIGNED_DEMAND:$chosen")
            if (c.liveEdge8114 != null && c.liveEdge8114 != LiveEdgeGate7877.SIGNED_DEMAND_9885) trace += "liveNativeCarriedBy8538=${c.liveEdge8114}"
            // V5.0.8539 — learnt and unlearnt: the door binds until its own refused record proves it turns away winners
            // (FdgGate8365 demotion via doorBinds8393; 8538 run: refused n16 run 12 % vs admitted run 1 %).
            else if (!doorBinds8393(LIVE_NATIVE_OPINION_UNPROVEN_8536)) trace += "liveNativeOpinionDoorDemoted8539"
            else {
                trace += "liveNativeOpinionUnproven8536=${c.nativeSetup8213 ?: "-"} generic=${fmt8136(c.genericScore)}"
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_NATIVE_OPINION_UNPROVEN_8536_${c.lane.uppercase()}") } catch (_: Throwable) {}
                return done(Terminal8136.REFUSE, LIVE_NATIVE_OPINION_UNPROVEN_8536, true, chosen)
            }
        }
        if (nativeLive8259) {
            trace += "nativeQualifiedAdmit8259=${c.nativeSetup8213} generic=${fmt8136(c.genericScore)} floor=${fmt8136(c.genericFloor)} opinion8279"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("NATIVE_QUALIFIED_ADMIT_8259_${c.lane.uppercase()}") } catch (_: Throwable) {}
            if (c.nativeSetup8213 == RUNNER_FORMING_8260) {
                runnerEntry8252[c.mint] = System.currentTimeMillis()
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("RUNNER_FUNNEL_8254_ADMISSION_FORMING_8260") } catch (_: Throwable) {}
            }
            return done(Terminal8136.ADMIT, "NATIVE_QUALIFIED_ADMIT_8259", false, chosen ?: c.nativeSetup8213, "NATIVE_QUALIFIED_8259:${c.nativeSetup8213}")
        }
        if (c.genericScore.isFinite() && c.genericFloor.isFinite()) {
            // V5.0.8238 §LIVE_IS_PROVEN_EVIDENCE_ONLY — 8237 live book: every recorded live loss (CASHGEN|NO_TRIGGER x3,
            // CASHGEN|NONE, MOONSHOT|NONE, …) was a generic-prior admit: a V3 score over a fluid floor of 15 with no setup
            // record, no supported cell, no validated Cortex read. The 700% wins were proven setups. Live money needs a
            // supported record (step 6); the prior alone admits paper and the shadow book, where it is learnt from.
            if (c.live && !cellSupported && doorBinds8393("LIVE_GENERIC_PRIOR_UNSUPPORTED_8238") &&
                (c.liveEdge8114 == null || c.liveEdge8114 == LiveEdgeGate7877.SIGNED_DEMAND_9885)) {  // V5.0.8538
                trace += "liveGenericPriorUnsupported8238 cell=${c.cell?.compact ?: "-"}"
                return done(Terminal8136.REFUSE, "LIVE_GENERIC_PRIOR_UNSUPPORTED_8238", false, chosen)
            }
            return done(Terminal8136.ADMIT, "GENERIC_PRIOR_CLEARS_8136", false, chosen,
                if (nativeOptional8213) "NATIVE_QUALIFIED_8213:${c.nativeSetup8213}" else "GENERIC_PRIOR:${chosen ?: "-"}")
        }
        return done(Terminal8136.REFUSE, "NO_SUPPORTED_EDGE_8136", false, chosen)
    }

    /**
     * Pure (V5.0.8153): the best SUPPORTED fired setup of [c] — the same evidence test as [supported8136] / [losing8136],
     * ranked by StrategyRank8153 (tier, conservative net capped by the setup's own timing band, runner rate, sample).
     */
    internal fun bestSetup8153(c: Candidate8136, sheetAvoidBinds9465: Boolean = true): Evidence8136? {
        // V5.0.8316 — a SUPPORT test: ranked on the records past the realised shortfall (Candidate8136.setupsProof8290).
        // A proved current native route must not be displaced by a pooled winner whose own current move cannot trade.
        // This narrows setup selection only; all typed refusals still grade the selected setup downstream.
        val protectLiveNative = c.live && !c.selectedSetup.isNullOrBlank() &&
            c.selectedSetup == c.nativeSetup8213 && c.selectedSetup in c.firedSetups8528 &&
            c.costSizeSol.isFinite() && c.costSizeSol > 0.0 && nativeQualifiedClears8259(c, c.expectedGrossPct)
        val proof8316 = c.setupsProof8290
        val setups8316 = if (!protectLiveNative) proof8316 else proof8316.filter { e ->
            e.id == c.selectedSetup ||
                (e.id in c.firedSetups8528 && c.expectedGrossBySetup[e.id]?.let { gross ->
                    NetEdge8030.entryClears8030(gross, c.costPct, c.costMargin8391)
                } == true)
        }
        val timings8316 = c.setupTimingsProof8290
        // superseded by V5.0.9465 — V5.0.8323 excluded every AVOID before the door could stand aside under R109.
        // Was: val options = setups8316.filter { !it.suspect8290 && c.sheet8323[it.id] != SHEET_AVOID_8323 }.map { e ->
        val options = setups8316.filter { !it.suspect8290 && (c.sheet8323[it.id] != SHEET_AVOID_8323 || !sheetAvoidBinds9465) }.map { e ->  // V5.0.8290 — a suspect record is never the strategy
            val t = timings8316[e.id]
            StrategyRank8153.Option8153(e.id, e.n, e.meanPct, e.sePct, e.runnerRate, e.netOfCost,
                t?.n ?: 0, t?.meanPct ?: Double.NaN, t?.sePct ?: Double.NaN)
        }
        // Current fire + current economics identify this setup. Another supported history may not displace it by rank alone.
        // Do not manufacture support: the named record/timing/AVOID checks still have to permit the native setup.
        if (protectLiveNative) {
            val native = options.firstOrNull { it.id == c.selectedSetup }
            if (native != null && StrategyRank8153.tier8153(native, c.costPct) == StrategyRank8153.Tier8153.SUPPORTED)
                return setups8316.firstOrNull { it.id == native.id }
        }
        val best = StrategyRank8153.bestSupported8153(options, c.costPct) ?: return sheetFavour8323(c, setups8316, timings8316)
        return setups8316.firstOrNull { it.id == best.id }
    }

    const val LIVE_NATIVE_OPINION_UNPROVEN_8536 = "LIVE_NATIVE_OPINION_UNPROVEN_8536"
    const val LIVE_INTO_HIGH_UNPROVEN_8545 = "LIVE_INTO_HIGH_UNPROVEN_8545"
    const val LIVE_REGIME_COLD_8546 = "LIVE_REGIME_COLD_8546"
    const val LIVE_LAUNCH_UNPROVEN_8559 = "LIVE_LAUNCH_UNPROVEN_8559"

    /**
     * V5.0.9336 §A_LAUNCH_DESK_IS_NOT_REFUSED_FOR_BUYING_LAUNCHES — the lanes whose designed entry window IS the launch
     * (ProjectSniperAI 0-180 s, ManipulatedTraderAI 8-12 min). The launch door below refused every lane alike while the launch
     * record was merely unproven; for these two it binds only when the lane's OWN launch record is losing ([losing8136]).
     */
    internal val LAUNCH_NATIVE_9336: Set<String> = setOf("PROJECT_SNIPER", "MANIPULATED")
    internal fun launchNative9336(lane: String?): Boolean = CanonicalLaneIdentity6506.desk8392(lane) in LAUNCH_NATIVE_9336
    internal fun launchNativePasses9336(c: Candidate8136, trace: MutableList<String>? = null): Boolean {
        if (!launchNative9336(c.lane) || losing8136(c.stageLoss8169 ?: c.stageRecord)) return false
        trace?.add("launchNative9336 lane=${c.lane} record=${(c.stageLoss8169 ?: c.stageRecord)?.compact ?: "-"}")
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_LAUNCH_NATIVE_DESK_PASSES_9336_${c.lane.uppercase()}") } catch (_: Throwable) {}
        return true
    }
    /**
     * V5.0.9336 §A_MARKET_POCKET_ADMITS_ONLY_INSIDE_THE_LANE_BAND — the paying cell, agreement pocket and base pocket are
     * records about small young coins ($5k-$100k); they were carried for QUALITY ($75k+), BLUECHIP ($1M+), TREASURY and
     * DIP_HUNTER too. A lane carries one only for a coin inside its own hunt band (LanePocket8934 already read that way).
     */
    internal fun marketPocket9336(lane: String, mcap: Double, e: Evidence8136?): Evidence8136? {
        if (e == null || LanePocket8934.inLaneBand9336(lane, mcap)) return e
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKET_POCKET_OUT_OF_LANE_BAND_9336_${lane.trim().uppercase().take(16)}") } catch (_: Throwable) {}
        return null
    }

    /**
     * V5.0.9337 §A_MOMENTUM_DESK_BUYS_THE_DEVELOPING_MOVE — owner, 8 Dec: "sniper, moonshot entries need to be rapid and in a
     * developing move". MOONSHOT (hunts a rising hour) and EXPRESS (momentum ride) are built to enter a controlled markup; the
     * into-high door refused them there on a merely unproven record, like every other lane. For these two it binds in
     * CONTROLLED_MARKUP only when the lane's OWN markup record is losing. PEAK_EXHAUSTION still binds for every lane.
     */
    internal val MARKUP_NATIVE_9337: Set<String> = setOf("MOONSHOT", "EXPRESS")
    internal fun markupNative9337(lane: String?, stage: String?): Boolean =
        stage?.trim()?.uppercase() == "CONTROLLED_MARKUP" && CanonicalLaneIdentity6506.desk8392(lane) in MARKUP_NATIVE_9337
    internal fun markupNativePasses9337(c: Candidate8136, trace: MutableList<String>? = null): Boolean {
        if (!markupNative9337(c.lane, c.stage) || losing8136(c.stageLoss8169 ?: c.stageRecord)) return false
        trace?.add("markupNative9337 lane=${c.lane} record=${(c.stageLoss8169 ?: c.stageRecord)?.compact ?: "-"}")
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_MARKUP_NATIVE_DESK_PASSES_9337_${c.lane.uppercase()}") } catch (_: Throwable) {}
        return true
    }

    /** Pure (V5.0.8559): the coin is in its launch stage (the brief's LAUNCH column). */
    fun liveIntoLaunch8559(stage: String?): Boolean = stage?.trim()?.uppercase() == "FRESH_LAUNCH"

    /**
     * Pure (V5.0.8545): a lifecycle stage where a buy goes into the coin's high (markup, peak). A dump is not here: a fired
     * rebound setup owns its own reclaim clock there, and a dump without a reclaim is already ENTRY_NO_RECLAIM_8506.
     */
    fun liveIntoHigh8545(stage: String?): Boolean =
        stage?.trim()?.uppercase() in setOf("CONTROLLED_MARKUP", "PEAK_EXHAUSTION")
    /**
     * V5.0.8539 — pure: the coin's own lane brain qualified it (an authoritative, eligible native opinion of this lane) and
     * its score clears the lane's fluid floor. Such a coin is the specialist's call: an unobservable flow / stage read is
     * optional for it. Hard safety, structure, stale price, unknown economics and every critical fact still bind.
     */
    /** V5.0.8539 — pure: a PAPER candidate its own lane qualified is explored (paper is where strategies are tried). */
    fun paperExplores8539(c: Candidate8136): Boolean = !c.live && specialistQualified8539(c)

    /**
     * V5.0.8650: the existing CLEARLY losing, candidate-local evidence is part of the ONE admission verdict.
     * The 8604 caller passed { false } for EVERY learned record (including a setup's own repeated losses),
     * after which LaneAuthority8577 promoted the resulting native opinion to LIVE. Keep general lane priors,
     * regime guesses and optional market-data waits adaptive; only already-verified setup/cell/timing loss and an
     * out-of-sample-authoritative negative model verdict bind. CandidateAdmission's supported-alternative and
     * one-per-lane re-probe paths remain the sole exceptions, without a second downstream gate.
     */
    private val VERIFIED_RECORD_DOORS_8650 = setOf(
        "SETUP_RECORD_LOSING_8136", "TIMING_ADVERSE_8136", "CELL_PROVEN_LOSING_8136",
        FALLING_HOUR_PROVEN_LOSING_8418, // 9325: this door now uses the same explicit decision-clock policy.
        "SHEET_AVOID_8323", "EDGE_MODEL_NEGATIVE_8537",
        // V5.0.8865 — a forecast loss beyond the lane's one position is the same model verdict, bound by the same rule
        "EDGE_FORECAST_LOSS_SLOT_TAKEN_8865",
        "EDGE_FORECAST_LOSS_LIVE_9140",   // V5.0.9140
        RepeatReady9176.REASON_9176,   // V5.0.9176 — a repeat READY on its lane's proven-losing repeat record
    )
    internal fun verifiedRecordDoor8650(reason: String): Boolean = reason in VERIFIED_RECORD_DOORS_8650

    /**
     * V5.0.9256 — the door test of a real decision: a verified record door binds only while the coins it refused did worse on
     * their own prints than the admitted coins (PerCoinTruth9256); this coin is filed under the door either way.
     */
    internal fun recordDoor9256(c: Candidate8136, atMs: Long = System.currentTimeMillis()): (String) -> Boolean {
        // At most one native witness, and only if a pooled record is actually consulted.
        var nativeReady: Boolean? = null
        return { d ->
            val setup = c.selectedSetup ?: c.nativeSetup8213 ?: "UNKNOWN"
            val mode = if (c.live) "LIVE" else "PAPER"
            val certified = PerCoinTruth9256.certified9325(d, c.mint, c.lane, atMs, setup, mode)
            val ownNative = PerTokenRank9144.aggregate9144(d) &&
                (nativeReady ?: nativeRecordWitness9302(c, atMs).also { nativeReady = it })
            val protected = verifiedRecordDoor8650(d) && PerCoinTruth9256.binds9256(d, c.mint, c.lane, atMs,
                setup, mode)
            // V5.0.9810 (R271) — a door whose subject is a group's record never binds a live coin here, as in paper
            val perCoin = protected && (certified || !ownNative) && !PerCoinTruth9256.groupVerdict9727(d)
            // V5.0.9465 / R109 — preserve the existing per-coin/native policy, and ask the target book under the SAME
            // wrapped key that LiveEdgeGate7877 records. The short reason addresses a different GateOutcome book.
            // Endpoint band/cheat-sheet history remains research; it cannot silently gain final refusal authority here.
            if (d != "SHEET_AVOID_8323") perCoin else {
                // V5.0.9672 — removed liveAvoid9666 (9666): a 2-trade aggregate setup mean must not gain independent refusal authority over individual tokens.
                val binds = perCoin && GateOutcome8418.doorProtects8715(SHEET_AVOID_TARGET_REASON_9465, c.lane)
                if (!binds) try {
                    // Reuse the existing advisory producer so a door that stands aside continues to learn its target record.
                    ForwardReturnLabeler7731.noteOverriddenDoor8715(c.mint, c.lane, SHEET_AVOID_TARGET_REASON_9465, atMs)
                } catch (_: Throwable) {}
                binds
            }
        }
    }

    internal fun nativeRecordFacts9302(c: Candidate8136, stackSupports: Boolean, modelRefuses: Boolean,
                                      gross: Double = c.expectedGrossPct): Boolean =
        (c.selectedSetup.isNullOrBlank() || c.selectedSetup == c.nativeSetup8213) &&
        NativeRecordPolicy9302.allows(nativeQualifiedClears8259(c, gross), stackSupports, modelRefuses, c.entryWait8506)

    /** Current native evidence can answer a pooled record on a first entry; it cannot answer a money or safety refusal. */
    internal fun nativeRecordWitness9302(c: Candidate8136, atMs: Long = System.currentTimeMillis(),
                                        gross: Double = c.expectedGrossPct): Boolean {
        if (!nativeRecordFacts9302(c, true, EdgeModel8537.callOf(c.edge8537) == EdgeModel8537.Call.NEGATIVE, gross)) return false
        val stack = com.lifecyclebot.engine.cortex.CortexCoinStack9287
        return c.lane.startsWith("CRYPTO_") || stack.supportsStack(stack.describe(c.mint, if (c.live) "LIVE" else "PAPER", atMs))
    }

    const val OFF_PUMP_POCKET_9612 = "OFF_PUMP_POCKET_9612"
    const val POCKET_CAP_MIN_9612 = 10_000.0
    const val POCKET_CAP_MAX_9612 = 30_000.0
    const val POCKET_LIQ_MIN_9612 = 15_000.0
    const val POCKET_LIQ_MAX_9612 = 50_000.0

    /** Pure: the coin's own readings sit in the off-pump pocket (R179): not a pump.fun mint, cap $10k-$30k, pool $15k-$50k. */
    fun inPocket9612(mint: String, capUsd: Double, liqUsd: Double): Boolean =
        !com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) && capUsd.isFinite() && liqUsd.isFinite() &&
            capUsd >= POCKET_CAP_MIN_9612 && capUsd < POCKET_CAP_MAX_9612 && liqUsd >= POCKET_LIQ_MIN_9612 && liqUsd < POCKET_LIQ_MAX_9612

    /** Pure (R179): LIVE, in the pocket, price and critical facts read, and nothing that stands first refused it. */
    fun offPumpPocket9612(c: Candidate8136, factsRead: Boolean): Boolean =
        c.live && factsRead && inPocket9612(c.mint, c.capUsd9612, c.liqUsd9612) && ChartDirection9607.executionChartWait9882(c.chartWait9607) == null &&
            c.pastPeak9603 == null && c.freshTopFading9606 == null && c.safetyRefusal == null && c.structuralRisk == null

    const val EARLY_DESK_FIRST_9619 = "EARLY_DESK_FIRST_9619"

    /** V5.0.9619 (R184): a LIVE coin an early engine just named, lane-qualified, too young for a move read, its own guards clear. */
    fun earlyDesk9619(c: Candidate8136, factsRead: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!c.live || !factsRead || ChartDirection9607.executionChartWait9882(c.chartWait9607) != null || c.pastPeak9603 != null || c.freshTopFading9606 != null ||
            c.safetyRefusal != null || c.structuralRisk != null || !c.nativeQualified8213) return false
        if (!com.lifecyclebot.engine.cortex.SetupAuthority8535.namedEvent(c.nativeSetup8213)) return false
        if (!(c.hotLaunch || c.historyUnavailable8283.isNotEmpty())) return false
        return EarlyDesk9600.freshFirst9619(c.mint, nowMs)
    }

    fun specialistQualified8539(c: Candidate8136): Boolean =
        c.nativeQualified8213 && !c.nativeSetup8213.isNullOrBlank() &&
            !c.nativeSetup8213.equals("NONE", ignoreCase = true) &&
            c.genericScore.isFinite() && c.genericFloor.isFinite() && c.genericScore >= c.genericFloor

    const val EDGE_MODEL_NEGATIVE_8537 = "EDGE_MODEL_NEGATIVE_8537"
    const val EDGE_MODEL_PROVEN_8537 = "EDGE_MODEL_PROVEN_8537"
    const val EDGE_FORECAST_LOSS_SLOT_TAKEN_8865 = "EDGE_FORECAST_LOSS_SLOT_TAKEN_8865"

    /**
     * V5.0.9140 §A_FORECAST_LOSS_IS_NOT_BOUGHT_LIVE — deep dive, 1 Dec. 8865 let a LIVE coin the edge model forecast to lose
     * be bought as its lane's one position (LANE_SLOT), and its own note measured those admits at -7.6 % +/- 2.4 on 305
     * coins. The owner's 29 Nov - 1 Dec edge dataset reads the same, one vote per coin and lane among admitted meme
     * decisions: forecast < 0, 2,028 coins, runners (>= +50 %) 3.3 %, median -10.6 %, 50 % stopped; forecast >= 0, 1,188
     * coins, runners 10.1 %, median -4.0 % — in both halves of the window (2.4 vs 12.5 %, 4.1 vs 7.3 % runners) and in every
     * meme lane but PROJECT_SNIPER (n35). The live 1 Dec rug Gj226gvq (EXPRESS, -87.7 %) was bought on a -3.5 forecast.
     * LIVE now refuses an unearned forecast loss with the lane empty too. Unchanged: paper tries it; the record that pays
     * (RECORD_PAYS) and the candidate's own supported proof (SPECIFIC_PROOF) still let it through; the door binds as a
     * verified record (VERIFIED_RECORD_DOORS_8650) and stands aside by the one selection-gate rule once the coins it refused
     * are proven to win (GateOutcome8418.selectionGateRetired8696).
     */
    const val EDGE_FORECAST_LOSS_LIVE_9140 = "EDGE_FORECAST_LOSS_LIVE_9140"
    private val refusedLaneEmpty9140 = java.util.concurrent.atomic.AtomicLong(0L)

    /**
     * V5.0.8537 — the learned edge model (EdgeModel8537) refuses, in paper and live, a coin it expects to lose after cost once
     * its own out-of-sample picks in this lane have paid (authority). A candidate-specific supported record ([edge]) must
     * be judged on its own sample: the lane-wide model is not conditioned on the selected setup/cell and has no statistical
     * authority to overturn the narrower positive after-cost record. Without authority the model decides nothing.
     *
     * V5.0.8827 §PAPER_REHEARSES_WHAT_LIVE_WOULD_DO — 8715 let a refusal earned on the refusal record bind live money only:
     * "paper keeps trading those coins, which is what keeps the record honest". The record does not need them: every final
     * verdict, admitted or refused, is observed by ForwardReturnLabeler7731 and its label feeds the same out-of-sample tally
     * (EdgeModel8537.learn -> Oos.add). What paper trading them did was fill the paper book — whose lane records the live
     * mirror follows — with coins live refuses. Clean epoch: 1,126 of the 1,432 admitted decisions carried a negative
     * prediction and averaged -11.5 % (both halves negative, -8.6 / -14.6); the 306 it kept averaged +4.4 %. One rule now
     * for both books. Every negative prediction the gate lets through is counted by why ([edgeLetThrough8827]).
     */
    internal fun edgeModelRefusal8537(c: Candidate8136, edge: Evidence8136?, trace: MutableList<String>, chosen: String? = c.selectedSetup): String? {
        val v = c.edge8537 ?: return null
        // V5.0.9248 — every scored decision is played on the coin's real prints later; while that grade says the forecasts do
        //    not separate outcomes, no forecast refuses (the 8865 / 9140 forecast-loss doors included)
        if (c.edgeDecisionAt9470 > 0L) EdgeTruth9248.record9248(c.mint, c.lane, v.predPct, c.edgeDecisionAt9470, chosen, if (c.live) "LIVE" else "PAPER", v.modelKey)
        if (EdgeTruth9248.standsAside9248()) {
            trace += "edgeTruthStandsAside9248=${fmt8136(v.predPct)}"
            if (v.predPct.isFinite() && v.predPct < 0.0) EdgeTruth9248.noteStoodAside9248()
            return null
        }
        val call = EdgeModel8537.callOf(v)
        trace += "edge8537=${fmt8136(v.predPct)} model=${v.modelKey} oos=n${v.oosSelN}/${fmt8136(v.oosSelMeanPct)} call=$call" +
            (if (v.conviction8868.isFinite()) " conviction8868=+${v.conviction8868.toInt()}%/lower=${fmt8136(v.convictionLower8868)}" else "")
        if (call != EdgeModel8537.Call.NEGATIVE) {
            return if (v.predPct.isFinite() && v.predPct < 0.0) unearnedForecastLoss8865(c, v, edge, trace) else null
        }
        // V5.0.8843 §SPECIFIC_PROOF_BEATS_AGGREGATE_PREDICTION — 8840 refused 299 live decisions on an aggregate model;
        // even a n60/mean+9±1% *selected* setup was vetoed when the aggregate prediction passed -roundTripCost.
        // That compares different estimands, not two competing estimates of this setup's edge. The specific record has
        // to pass the same earned, outlier-aware test as the admission decision. Safety, sellability, stale data, timing,
        // structural loss and EXECUTION_ECONOMICS remain earlier independent authorities; none is bypassed here.
        val localProof8843 = liveSpecificProof9178(c.live, specificProof8843(c, edge), trace)
        if (localProof8843 != null) {
            trace += "edge8537AggregateNegativeOutrankedBySpecific8843=${localProof8843.compact}"
            letThrough8827("SPECIFIC_PROOF_${localProof8843.kind}", c.lane)
            return null
        }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${EDGE_MODEL_NEGATIVE_8537}_${c.lane.uppercase()}") } catch (_: Throwable) {}
        refusedBy8827.incrementAndGet()
        return EDGE_MODEL_NEGATIVE_8537
    }

    /**
     * V5.0.9178 §A_LABEL_RECORD_DOES_NOT_OUTRANK_A_FORECAST_LOSS_LIVE — 8843 / 8865 let a candidate's "specific" record (a setup,
     * cell, cohort or pocket record graded on 15-minute labels) outrank the model's forecast of a loss, live as on paper. The
     * owner's bank (READY first per coin, the hour after, 35 % trail, 6.4 % round trip) has the forecast-loss coins losing in
     * every lane and both halves: n5,024 -8.5 % +- 1.1 (CORE -14.1, EXPRESS -7.5, MOONSHOT -7.8, SHITCOIN -8.9); live 9128 bought
     * forecasts of -15..+4 % this way and closed 1 win in 11, and those closes are the ones LiveDiscipline8985's coarse door
     * then held against every coin of the lane. Live, the record no longer outranks the forecast: an earned forecast loss
     * refuses (EDGE_MODEL_NEGATIVE_8537), an unearned one takes the 8865 / 9140 path without the specific-proof pass (the
     * model's own forecast-loss record paying still lets it through). Paper is unchanged: it is where those records are tried.
     */
    internal fun liveSpecificProof9178(live: Boolean, proof: Evidence8136?, trace: MutableList<String>? = null): Evidence8136? {
        if (proof == null) return null
        // V5.0.9651 — 21 Dec directive §13-14 & owner's per-token rule: a token's own supported, after-cost
        // record outranks an aggregate model forecast (whose real-path grade is DOES_NOT_SEPARATE) in LIVE as in PAPER.
        // Safety, sellability, liquidity, wallet, and EXECUTION_ECONOMICS remain independent earlier gates.
        if (live) trace?.add("specificProofLiveAllowed9651=${proof.compact}")
        return proof
    }

    /** V5.0.8843 — the candidate's own record, supported after cost on its own sample (or a supported runner grab). */
    private fun specificProof8843(c: Candidate8136, edge: Evidence8136?): Evidence8136? =
        edge?.takeIf { supported8136(it, c.costPct) || (it.kind == KIND_RUNNER_GRAB_8245 && grabSupported8245(it)) }

    /**
     * V5.0.8865 §A_FORECAST_LOSS_TAKES_THE_LANES_ONE_POSITION — owner's phone on 5.0.8862, LIVE, 19 Nov: equity 0.2825 ->
     * 0.2104 SOL (-25.5 %) in the 6.8 h since a learning reset, 9 closes, 1 win. The session's four buys (08:46-08:54; two
     * MOONSHOT at BASE_START, two CORE at CONTROLLED_MARKUP, all NATIVE_QUALIFIED_ADMIT_8259) were each stopped out (-28.9,
     * -19.2, -24.3, -18.1 % realised), and on the last labelled decision before each the model's forecast for the lane that
     * bought was a loss (-6.2, -6.6, -6.5, -3.9 %). The gate counted what it did with such forecasts in those 127 minutes:
     * refused 10,825, and let through for live as "UNEARNED_LIVE" MOONSHOT 959, EXPRESS 306, SHITCOIN 162, CORE 113. The
     * refusal binds only where the coins forecast to lose are PROVEN losing (two standard errors, 8839; per lane-stage,
     * 8855); everywhere short of that proof live bought them at open flow, as many at once as the wallet funded — the
     * second MOONSHOT and the second CORE buy were made while the first was still open. On the dataset since the reset the
     * admitted decisions with a forecast loss, each coin one vote, returned -7.6 % +/- 2.4 (305 coins); those forecast at
     * zero or better +9.3 % +/- 10.1 (58 coins). Two earlier datasets read the same way (8715: 0.0 % against -18.7 %; 8839:
     * +3.9 % against -9.5 %). (At the time of those four buys the forecast did not tell coins apart: -6 +/- 1 in every
     * lane from the 08:42 restart to 09:05. From 09:10, with the tree model fitted, 11-44 % of forecasts were zero or better
     * and the admitted forecast losses returned -8.6 % +/- 3.5 against +9.0 % +/- 9.9: TreeRanker8737's 8865 note.)
     *
     * A learned-negative RECORD already has a middle answer between open flow and a refusal: the lane's one position
     * ([probe8429], directive #38 "size down, not halt"; the setup / sheet / cell / stage / timing records all use it). The
     * model's forecast had none. It has the same one now:
     *   forecast zero or better ......................... as before
     *   forecast loss, refusal earned ................... refused, paper and live, as before (EDGE_MODEL_NEGATIVE_8537)
     *   forecast loss, not earned, PAPER ................ traded, as before (the paper book is where it is tried)
     *   forecast loss, not earned, LIVE:
     *     the coins forecast to lose there have PAID .... as before: the forecast is wrong there on its own record
     *                                                    (EdgeModel8537.forecastLossPays8865, mean - SE > 0 on 30+)
     *     the candidate's own record is supported ....... as before (the 8843 rule of the earned refusal)
     *     the lane holds no live position ............... bought, as the lane's one position
     *     the lane already holds one .................... refused: [EDGE_FORECAST_LOSS_SLOT_TAKEN_8865]
     * So a lane is never shut by a forecast (directive #37: nothing here waits for proof), and live money is no longer
     * spent several positions deep on coins the bot's own model expects to lose. Nothing new is learned by spending it:
     * every decision, refused or not, is followed and labelled (ForwardReturnLabeler7731), which is what moves the forecast,
     * the refusal record and the record that answers it. The refusal is filed on its own forward record like every other
     * door (GateOutcome8418) and stands aside by the one selection-gate rule once the coins it refused are proven to win
     * (selectionGateRetired8696); until then it binds past lane authority as the earned refusal does
     * ([VERIFIED_RECORD_DOORS_8650]).
     */
    private fun unearnedForecastLoss8865(c: Candidate8136, v: EdgeModel8537.Verdict, edge: Evidence8136?, trace: MutableList<String>): String? {
        if (!c.live) { letThrough8827("UNEARNED_PAPER", c.lane); return null }
        val proof = liveSpecificProof9178(c.live, specificProof8843(c, edge), trace)
        return when (forecastLossPass8865(v.lossPays8865, proof != null, c.recordProbe8429)) {
            ForecastLossPass8865.RECORD_PAYS -> { trace += "forecastLoss8865=recordPays"; letThrough8827("RECORD_PAYS_LIVE", c.lane); null }
            ForecastLossPass8865.SPECIFIC_PROOF -> {
                trace += "forecastLoss8865=specificProof ${proof?.compact ?: "-"}"
                letThrough8827("SPECIFIC_PROOF_${proof?.kind ?: "-"}", c.lane); null
            }
            // V5.0.9140 — the lane's empty slot no longer buys a forecast loss (see [EDGE_FORECAST_LOSS_LIVE_9140])
            ForecastLossPass8865.LANE_SLOT ->
                if (try { GateOutcome8418.selectionGateRetired8696("CANDIDATE_ADMISSION_8136_$EDGE_FORECAST_LOSS_LIVE_9140", c.lane) } catch (_: Throwable) { false }) {
                    trace += "forecastLoss8865=lanesOnePosition doorRetired9140"; letThrough8827("UNEARNED_LIVE_ONE_A_LANE", c.lane); null
                } else {
                    trace += "forecastLoss9140=refusedLaneEmpty"
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${EDGE_FORECAST_LOSS_LIVE_9140}_${c.lane.uppercase()}") } catch (_: Throwable) {}
                    refusedLaneEmpty9140.incrementAndGet()
                    EDGE_FORECAST_LOSS_LIVE_9140
                }
            ForecastLossPass8865.NONE ->
                // the one rule for every selection gate (8696): it stands aside once the coins it refused are proven to win
                if (try { GateOutcome8418.selectionGateRetired8696("CANDIDATE_ADMISSION_8136_$EDGE_FORECAST_LOSS_SLOT_TAKEN_8865", c.lane) } catch (_: Throwable) { false }) {
                    trace += "forecastLoss8865=doorRetiredByItsOwnRecord"; letThrough8827("DOOR_RETIRED_LIVE", c.lane); null
                } else {
                    trace += "forecastLoss8865=laneAlreadyHoldsOne"
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${EDGE_FORECAST_LOSS_SLOT_TAKEN_8865}_${c.lane.uppercase()}") } catch (_: Throwable) {}
                    slotTaken8865.incrementAndGet()
                    EDGE_FORECAST_LOSS_SLOT_TAKEN_8865
                }
        }
    }

    /** V5.0.8865 — how a LIVE candidate carrying a forecast loss the record has not earned the right to refuse proceeds. */
    enum class ForecastLossPass8865 { RECORD_PAYS, SPECIFIC_PROOF, LANE_SLOT, NONE }

    /** Pure: the first that holds, strongest evidence first; [NONE] refuses. */
    fun forecastLossPass8865(recordPays: Boolean, specificProof: Boolean, laneSlotOpen: Boolean): ForecastLossPass8865 = when {
        recordPays -> ForecastLossPass8865.RECORD_PAYS
        specificProof -> ForecastLossPass8865.SPECIFIC_PROOF
        laneSlotOpen -> ForecastLossPass8865.LANE_SLOT
        else -> ForecastLossPass8865.NONE
    }
    private val slotTaken8865 = java.util.concurrent.atomic.AtomicLong(0L)

    // V5.0.8827 — negative predictions the gate let through, by why and lane (a refusal not yet earned, or kept by evidence)
    private val letThroughCounts8827 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val refusedBy8827 = java.util.concurrent.atomic.AtomicLong(0L)
    private fun letThrough8827(why: String, lane: String) {
        val k = "$why:${lane.uppercase().take(16)}"
        (letThroughCounts8827[k] ?: if (letThroughCounts8827.size >= 200) return else letThroughCounts8827.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong(0L) }).incrementAndGet()
    }

    /** V5.0.8827 — the report: refusals made, and negative predictions let through by why. */
    fun edgeLetThrough8827(): String = "edgeRefusal8827[refused=${refusedBy8827.get()} liveSlotTaken8865=${slotTaken8865.get()} liveLaneEmpty9140=${refusedLaneEmpty9140.get()} letThrough{" +
        letThroughCounts8827.entries.sortedByDescending { it.value.get() }.take(12).joinToString(" ") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        "} rule=one refusal rule for paper and live once the lane's refusal record is earned; a forecast loss short of that is traded on paper and " +
        "is refused live with the lane empty too (9140); refused coins are still labelled]"
    const val LIVE_UNPROVEN_EDGE_8536 = "LIVE_UNPROVEN_EDGE_8536"
    const val SHEET_FAVOUR_8323 = "FAVOUR"
    const val SHEET_AVOID_8323 = "AVOID"
    internal const val SHEET_AVOID_TARGET_REASON_9465 = "CANDIDATE_ADMISSION_8136_SHEET_AVOID_8323"

    /**
     * Pure (V5.0.8323): the lane's FAVOURED fired setup (LaneCheatSheet8323: n >= its favour bar, mean - SE above its prior,
     * live closes not losing) supports when no setup clears the 30-label SUPPORTED bar — on its record past the realised
     * shortfall (still above zero), not outlier-suspect, not losing at the coin's timing band. Best lower bound first.
     * Economics, data and every hard gate still decide after it.
     */
    internal fun sheetFavour8323(c: Candidate8136, setups: List<Evidence8136>, timings: Map<String, Evidence8136>): Evidence8136? {
        if (c.sheet8323.isEmpty()) return null
        val fav = setups.filter { e ->
            c.sheet8323[e.id] == SHEET_FAVOUR_8323 && !e.suspect8290 &&
                // V5.0.8325 — FAVOUR is earned on the local record only; admission reads it on 20+ labels again (8323 bar).
                e.n >= com.lifecyclebot.engine.cortex.LaneCheatSheet8323.FAVOUR_MIN_N_8323 &&
                e.lowerPct.isFinite() && e.lowerPct > 0.0 && !losing8136(timings[e.id])
        }.maxByOrNull { it.lowerPct } ?: return null
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SHEET_FAVOUR_SUPPORTS_8323_${c.lane.uppercase()}") } catch (_: Throwable) {}
        return fav
    }

    const val KIND_SETUP = "SETUP"
    const val KIND_CELL = "CELL"
    /** V5.0.8245 — RunnerGrab7967's proven runner cell with the chart firming now. */
    const val KIND_RUNNER_GRAB_8245 = "RUNNER_GRAB"

    /**
     * V5.0.8252 §RUNNER_ENTRY_INTENT — the explicit runner-entry intent: this record ADMITTED the candidate on the
     * runner-grab edge (RunnerGrab7967 forming run in a proven runner cell). Written once per admission, read by
     * RunnerPlan8153 for the position that entry opened; a sealed scalp style can no longer demote it to a scalp plan.
     */
    private val runnerEntry8252 = ConcurrentHashMap<String, Long>()
    private const val RUNNER_ENTRY_WINDOW_MS_8252 = 5L * 60_000L

    /** Was the position that opened at [entryTimeMs] admitted on the runner-grab edge (inside the entry window)? */
    fun runnerEntryAdmitted8252(mint: String, entryTimeMs: Long): Boolean {
        val at = runnerEntry8252[mint] ?: return false
        return entryTimeMs > 0L && entryTimeMs >= at && entryTimeMs - at <= RUNNER_ENTRY_WINDOW_MS_8252
    }

    /** Test seam: the runner-entry admit stamp for [mint] at [atMs]. */
    internal fun stampRunnerEntryForTest8252(mint: String, atMs: Long) { runnerEntry8252[mint] = atMs }
    internal const val GRAB_MIN_N_8245 = 20
    internal const val GRAB_MARGIN_PCT_8245 = 20.0

    /** Pure (V5.0.8245): the grab's own proven bar — fewer labels than [SUPPORT_MIN_N_8136], a far higher net lower bound. */
    fun grabSupported8245(e: Evidence8136?): Boolean =
        e != null && !e.suspect8290 && e.n >= GRAB_MIN_N_8245 && e.lowerPct.isFinite() && e.lowerPct >= GRAB_MARGIN_PCT_8245
    /** V5.0.8260 — the native setup name of a forming runner admitted on an unlearned book ([RunnerGrab7967.formingNative8260]). */
    const val RUNNER_FORMING_8260 = "RUNNER_FORMING_8260"
    private val RUNNER_LANES_8260 = setOf("MOONSHOT", "SHITCOIN", "EXPRESS")
    /** V5.0.8270 — a lane's READY verdict is native readiness for this long; after that only a fresh verdict counts. */
    internal const val NATIVE_READY_FRESH_MS_8270 = 10L * 60_000L
    const val KIND_TIMING = "TIMING"
    internal const val KIND_STAGE = "STAGE"

    /**
     * Pure: what the record means for a generic score floor — true clears it (supported specific edge), false holds it
     * with no lane-wide bypass (a specific refusal), null leaves the floor's own bypasses to decide.
     */
    fun floorVerdict8136(d: Decision8136?): Boolean? = when {
        d == null || !d.specific -> null
        d.terminal == Terminal8136.ADMIT -> true
        d.terminal == Terminal8136.REFUSE -> false
        else -> null
    }

    // ── bounded DATA_INCOMPLETE re-evaluation ──

    /** One mint's deferral window: first deferral and how many re-evaluations it has had. */
    data class Defer8136(val firstMs: Long, val count: Int, val assessedAtMs8870: Long = firstMs)

    const val DEFER_WINDOW_MS_8136 = 10L * 60_000L
    const val DEFER_MAX_8136 = 40
    const val DEFER_RESET_MS_8136 = 30L * 60_000L

    /** Pure: the next deferral state. A window older than [DEFER_RESET_MS_8136] starts over, so no deferral is permanent. */
    fun nextDefer8136(prev: Defer8136?, nowMs: Long): Defer8136 =
        if (prev == null || nowMs < prev.firstMs || nowMs - prev.firstMs >= DEFER_RESET_MS_8136) Defer8136(nowMs, 1)
        else prev.copy(count = prev.count + 1, assessedAtMs8870 = maxOf(prev.assessedAtMs8870, nowMs))

    /** Pure: may this candidate still wait for its data ([DEFER_MAX_8136] re-evaluations inside [DEFER_WINDOW_MS_8136])? */
    fun deferOpen8136(s: Defer8136, nowMs: Long): Boolean =
        s.count <= DEFER_MAX_8136 && nowMs - s.firstMs in 0L..DEFER_WINDOW_MS_8136

    private val defers8136 = ConcurrentHashMap<String, Defer8136>()

    /** Counts one DATA_INCOMPLETE re-evaluation of [mint]; false once its bounded window is spent (the ordinary refusal then stands). */
    fun deferBudget8136(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mint.isBlank()) return false
        val s = defers8136.compute(mint) { _, p -> nextDefer8136(p, nowMs) } ?: return false
        if (defers8136.size > 4_000) defers8136.entries.removeIf { nowMs - it.value.firstMs >= DEFER_RESET_MS_8136 }
        val open = deferOpen8136(s, nowMs)
        if (!open) try { PipelineHealthCollector.labelInc("ADMISSION_DEFER_WINDOW_SPENT_8136") } catch (_: Throwable) {}
        return open
    }

    // ── V5.0.8144 §COALESCED_MISSING_DATA_REEVALUATION ──
    //
    // 5.0.8142: 458 DATA_INCOMPLETE FDG deferrals. Every cycle re-ran the whole admission record (playbook classification,
    // forward-label cells, timing / stage books, cost model) for a candidate whose missing input had not had time to
    // arrive, and every re-run spent one of its 40 bounded re-evaluations. A deferral is now scheduled per mint + missing
    // feature with a backoff ([REEVAL_BASE_MS_8144] doubling to [REEVAL_MAX_MS_8144]): until one of its features is due,
    // the last DEFER_DATA decision is returned as it was and no budget is spent; when one is due, the record is decided
    // again in full. The deferral window, its budget and its reset are unchanged, and nothing but DEFER_DATA is cached.

    /** One mint + missing feature: when it is next due and how many times it has been re-scheduled. */
    data class Reeval8144(val dueMs: Long, val attempts: Int)

    const val REEVAL_BASE_MS_8144 = 5_000L
    const val REEVAL_MAX_MS_8144 = 60_000L

    /** Pure: the next schedule after a re-evaluation at [nowMs] — the backoff doubles per attempt up to the cap. */
    fun nextReeval8144(prev: Reeval8144?, nowMs: Long): Reeval8144 {
        val attempts = (prev?.attempts ?: 0).coerceAtMost(16)
        val wait = (REEVAL_BASE_MS_8144 shl attempts.coerceAtMost(10)).coerceAtMost(REEVAL_MAX_MS_8144)
        return Reeval8144(nowMs + wait, attempts + 1)
    }

    /** Pure: is this feature due (never scheduled, its time reached, or a schedule from a clock that moved back)? */
    fun reevalDue8144(s: Reeval8144?, nowMs: Long): Boolean =
        s == null || nowMs >= s.dueMs || s.dueMs - nowMs > 2 * REEVAL_MAX_MS_8144

    /** Pure: the features a DEFER_DATA decision is waiting for (its "missing=" trace entry). */
    fun missingOf8144(d: Decision8136): List<String> =
        d.trace.firstOrNull { it.startsWith("missing=") }?.removePrefix("missing=")?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()

    // Wallet identity can arrive on a duplicate signature without another tape tick.
    private fun buyerRevision(mint: String) = com.lifecyclebot.engine.market.BuyerFlow8666.revision9302(mint)

    private class Held8144(
        val candidate: Candidate8136, val decision: Decision8136, val features: List<String>, val atMs: Long,
        val candidateVersion: Long, val mode: String, val evidenceRevision8870: Long, val buyerStamp: Long,
    )

    private val reevals8144 = ConcurrentHashMap<String, Reeval8144>()
    /** A cached verdict is valid only for the same candidate evidence and generation. */
    private data class Memo8153(val atMs: Long, val candidate: Candidate8136, val decision: Decision8136, val evidenceRevision8870: Long, val buyerStamp: Long)
    /** Evidence belongs to one full mint. Serialize writes and bucket retirement on that mint
     * so a producer cannot publish into a detached bucket. Readers retain the full policy key,
     * candidate equality, TTL and revision checks. Count decisions, including every version. */
    internal class MintMemos8153<V : Any> {
        private val buckets = ConcurrentHashMap<String, ConcurrentHashMap<String, V>>()
        private val count = java.util.concurrent.atomic.AtomicInteger()
        val size: Int get() = count.get()

        operator fun get(mint: String, key: String): V? = buckets[mint]?.get(key)

        operator fun set(mint: String, key: String, value: V) {
            buckets.compute(mint) { _, old ->
                val bucket = old ?: ConcurrentHashMap<String, V>(2)
                if (bucket.put(key, value) == null) count.incrementAndGet()
                bucket
            }
        }

        private inline fun prune(mint: String, crossinline remove: (ConcurrentHashMap<String, V>) -> Unit) {
            buckets.computeIfPresent(mint) { _, bucket ->
                val before = bucket.size
                remove(bucket)
                count.addAndGet(bucket.size - before)
                bucket.takeUnless { it.isEmpty() }
            }
        }

        fun invalidate(mint: String) {
            prune(mint) { memos8153 ->
                memos8153.keys.removeIf { memoForMint8289(it, mint) }
            }
        }

        fun trim(expired: (V) -> Boolean) {
            for (mint in buckets.keys) prune(mint) { bucket ->
                bucket.entries.removeIf { expired(it.value) }
            }
        }
    }
    private val memos8153 = MintMemos8153<Memo8153>()
    private const val MEMO_MS_8153 = 1_500L
    /** [candidate] is the adapter's already-normalized cache identity; don't copy a full feature record a second time. */
    internal fun memoDecision8870(key: String, candidate: Candidate8136, nowMs: Long): Decision8136? =
        memos8153[candidate.mint, key]?.takeIf { it.decision.reason != ShortObservation9884.REASON &&
            (!candidate.live || !ShortObservation9884.parked(candidate.mint, nowMs)) && nowMs - it.atMs in 0L..MEMO_MS_8153 &&
            it.evidenceRevision8870 == FeatureRevision8283.revision8283(candidate.mint) &&
            it.buyerStamp == buyerRevision(candidate.mint) && it.candidate == candidate }?.decision

    internal fun rememberMemo8870(key: String, candidate: Candidate8136, decision: Decision8136, nowMs: Long,
                                 evidenceRevision: Long = FeatureRevision8283.revision8283(candidate.mint),
                                 buyerStamp: Long = buyerRevision(candidate.mint)) {
        // A producer may advance the revision while an assessment is running, including its coalesced (no-wake) path.
        // Keep the revision read before assessment; an older result cannot repopulate a freshly invalidated memo.
        memos8153[candidate.mint, key] = Memo8153(nowMs, candidate, decision, evidenceRevision, buyerStamp)
    }
    /** V5.0.8223 — the FDG snapshot prior (score, fluid floor, admission size) carried per candidate generation. */
    private data class SnapshotPrior8223(val score: Double, val floor: Double, val sizeSol: Double, val atMs: Long)
    private val snapshotPriors8223 = ConcurrentHashMap<String, SnapshotPrior8223>()
    private const val PRIOR_CARRY_MS_8223 = 120_000L
    private val held8144 = ConcurrentHashMap<String, Held8144>()

    /**
     * V5.0.8399 — is [mint] waiting on a data fetch its admission asked for (a DATA_INCOMPLETE_DEFER held at most
     * [WatchlistEviction8398.AWAIT_DATA_MS_8399] ago)? GlobalTradeRegistry keeps such a coin on the bench until the ask lands.
     */
    fun awaitingData8399(mint: String, nowMs: Long): Boolean {
        if (mint.isBlank() || held8144.isEmpty()) return false
        val prefix = "$mint|"
        for ((key, h) in held8144) {
            if (key.startsWith(prefix) && nowMs - h.atMs in 0L..com.lifecyclebot.engine.WatchlistEviction8398.AWAIT_DATA_MS_8399) return true
        }
        return false
    }

    /** Missing facts from the same lane/generation; a receipt never borrows another candidate's evidence. */
    fun missingForReceipt8397(mint: String, lane: String, version: Long, nowMs: Long): Set<String> {
        val l = CanonicalLaneIdentity6506.desk8392(lane)
        val h = held8144["$mint|$l"] ?: return emptySet()
        if (nowMs - h.atMs !in 0L..REEVAL_MAX_MS_8144 || (version > 0L && h.candidateVersion > 0L && version != h.candidateVersion)) return emptySet()
        return h.features.toSet()
    }
    private val coalesced8144 = AtomicLong(0)

    // ── V5.0.8252 §EVIDENCE_ARRIVAL ──
    // A held DEFER_DATA waited for its backoff even after the missing input had arrived (5.0.8251: DATA_INCOMPLETE_DEFER
    // 577 FDG blocks, SETUP_INPUT_REFRESH_REQUESTED 1,676). When a source answers for [mint] with one of the features a
    // held defer is waiting for, that feature is due NOW: the next decide8136 re-decides the record in full on the new
    // evidence instead of returning the coalesced defer, and the pipeline marks the mint near a decision. Nothing is
    // decided here and no feature is assumed present — the record still reads its own inputs.
    private val arrivalReevals8252 = AtomicLong(0)
    val TAPE_FEATURES_8252: Set<String> = setOf("tape", "swaps", "bp")
    val PAIR_FEATURES_8252: Set<String> = setOf("bp", "chg", "liq", "liquidity", "mcap")

    fun evidenceArrived8252(mint: String, features: Set<String>, nowMs: Long = System.currentTimeMillis(),
                            kinds8283: Set<FeatureKind8283>? = null) {
        if (mint.isBlank()) return
        // V5.0.8283 — the shared feature revision advances first: it is part of every lane's setup-cache identity
        // (LanePlaybook7907.inputKey8084), so the next evaluation rebuilds its setup classification on this evidence.
        val changedKinds8847 = kinds8283 ?: FeatureRevision8283.kindsOf8283(features)
        FeatureRevision8283.advance8283(mint, changedKinds8847, nowMs)
        // Both readers cache decisions; waking only the defer scheduler leaves stale elections in place.
        // V5.0.8289 — allocation-free match: substringAfter copied every memo key on every evidence bump (a few hundred a
        // second since 8286's per-print bumps), a GC storm of its own.
        memos8153.invalidate(mint)
        StrategyElection8243.invalidateEvidence(mint)
        com.lifecyclebot.engine.LaneExecutionCoordinator.invalidateUnsealedEvidence8253(mint)
        // 8847: new price / buyers can turn a past terminal NO into a fresh runner. The old wake path below only
        // rescheduled DATA_DEFER; a negative *completed* prediction never got urgent re-assessment as the coin moved.
        try { com.lifecyclebot.engine.MovingTokenRecheck8847.onEvidence8847(mint, changedKinds8847, nowMs) } catch (_: Throwable) {}
        // The FDG receipt may be waiting on this exact named transfer as well as on the general admission queue.
        val namedResumed8397 = com.lifecyclebot.engine.HandoffReceiverTasks8153.onEvidenceArrived8397(mint, features, nowMs)
        if (held8144.isEmpty() && !namedResumed8397) return
        var woke = namedResumed8397
        val prefix8289 = "$mint|"  // V5.0.8289 — one prefix per call, not one string per held entry
        for ((key, h) in held8144) {
            if (!key.startsWith(prefix8289)) continue
            for (f in h.features) {
                if (!com.lifecyclebot.engine.FdgReceipt8397.answersFeature(f, features)) continue
                val rk = "$mint|$f"
                reevals8144[rk] = Reeval8144(nowMs, reevals8144[rk]?.attempts ?: 0)
                woke = true
            }
        }
        if (!woke) return
        arrivalReevals8252.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EVIDENCE_ARRIVED_REEVAL_DUE_8252") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.DataPipeline8191.noteNearDecision8191(mint, nowMs) } catch (_: Throwable) {}
    }

    /**
     * Allocation-free mint match for the legacy "mode|mint|lane|version" key and the actual policy-scoped keys.
     * 8870: assess8136 inserts OUTSIDE or paper/shadow/basis between mode and mint. Matching only after the first pipe
     * left those real decision memos intact when the exact price/flow they waited for arrived.
     */
    internal fun memoForMint8289(key: String, mint: String): Boolean {
        val i = key.indexOf('|')
        var from = if (i < 0) 0 else i + 1
        if (key.startsWith("OUTSIDE|", from)) from += "OUTSIDE|".length
        else if (key.startsWith("paper=", from)) {
            val shadow = key.indexOf('|', from).takeIf { it >= 0 }?.plus(1) ?: return false
            if (!key.startsWith("shadow=", shadow)) return false
            val basis = key.indexOf('|', shadow).takeIf { it >= 0 }?.plus(1) ?: return false
            if (!key.startsWith("basis=", basis)) return false
            from = key.indexOf('|', basis).takeIf { it >= 0 }?.plus(1) ?: return false
        }
        val end = from + mint.length
        return key.length > end && key[end] == '|' && key.startsWith(mint, from)
    }

    // ── V5.0.8289 — memory census and pressure trim (MemoryGuard7977 registry) ──
    /** A memo / held defer carries a whole [Candidate8136] (setups, timings, evidence) and its [Decision8136] trace. */
    const val DECISION_BYTES_8289 = 3_072L

    fun decisionCacheCount8289(): Int = memos8153.size + held8144.size
    fun estBytes8289(): Long = decisionCacheCount8289() * DECISION_BYTES_8289 + snapshotPriors8223.size * 160L +
        (reevals8144.size + defers8136.size + firstMissing8204.size) * 140L

    /**
     * Pressure trim, unservable entries only: a memo past [MEMO_MS_8153], a held defer past [REEVAL_MAX_MS_8144]
     * (coalescedDefer8144 ignores it), a snapshot prior past [PRIOR_CARRY_MS_8223], a reevaluation schedule past the
     * deferral reset. Nothing a reader can still be served is removed.
     */
    fun trim8289(nowMs: Long = System.currentTimeMillis()): Int {
        val before = decisionCacheCount8289()
        memos8153.trim { nowMs - it.atMs > MEMO_MS_8153 }
        held8144.entries.removeIf { nowMs - it.value.atMs > REEVAL_MAX_MS_8144 }
        snapshotPriors8223.entries.removeIf { nowMs - it.value.atMs > PRIOR_CARRY_MS_8223 }
        reevals8144.entries.removeIf { nowMs - it.value.dueMs > DEFER_RESET_MS_8136 }
        return (before - decisionCacheCount8289()).coerceAtLeast(0)
    }

    /** Test seam: is the held defer's [feature] for [mint] due right now? */
    internal fun reevalDueForTest8252(mint: String, feature: String, nowMs: Long): Boolean = reevalDue8144(reevals8144["$mint|$feature"], nowMs)

    /** Test seam: hold a DEFER_DATA for [mint] in [lane] waiting on [features], scheduled with the normal backoff. */
    internal fun holdDeferForTest8252(mint: String, lane: String, features: List<String>, nowMs: Long) {
        scheduleDue8144(mint, features, nowMs)
        val c = Candidate8136(mint, lane, null, missingInputs = features)
        held8144["$mint|$lane"] = Held8144(c, Decision8136(Terminal8136.DEFER_DATA, "DATA_INCOMPLETE_DEFER_8136", false, null, Double.NaN, listOf("missing=${features.joinToString(",")}")), features, nowMs, 1L, "LIVE", FeatureRevision8283.revision8283(mint), buyerRevision(mint))
    }

    private fun features8144(missing: List<String>): List<String> = missing.ifEmpty { listOf("core:UNKNOWN") }

    /** Schedules every due feature of [mint]; true when at least one was due (the caller re-evaluates now). */
    private fun scheduleDue8144(mint: String, features: List<String>, nowMs: Long): Boolean {
        var due = false
        for (f in features) {
            val key = "$mint|$f"
            val prev = reevals8144[key]
            if (reevalDue8144(prev, nowMs)) { reevals8144[key] = nextReeval8144(prev, nowMs); due = true }
        }
        if (reevals8144.size > 8_000) reevals8144.entries.removeIf { nowMs - it.value.dueMs > DEFER_RESET_MS_8136 }
        return due
    }

    /** The held DEFER_DATA decision for [mint] in [laneRaw] while none of its missing features is due yet, else null. */
    internal fun coalescedDefer8144(mint: String, laneRaw: String, candidate: Candidate8136, candidateVersion: Long,
                                   mode: String, nowMs: Long): Decision8136? {
        val h = held8144["$mint|$laneRaw"] ?: return null
        if (nowMs - h.atMs !in 0L..REEVAL_MAX_MS_8144) return null
        if (h.candidateVersion != candidateVersion || h.mode != mode) return null
        // Bulk/coalesced producers can advance evidence without a scheduler wake. Do not let this second cache
        // return the old defer after the ordinary decision memo was correctly invalidated on that same revision.
        if (h.evidenceRevision8870 != FeatureRevision8283.revision8283(mint) || h.buyerStamp != buyerRevision(mint)) return null
        // A data response, changed price/economics, changed strategy, or new label evidence invalidates the held defer.
        // Only reuse it when the exact evidence that produced it is still present.
        if (h.candidate != cacheIdentity8144(candidate)) return null
        if (h.features.any { reevalDue8144(reevals8144["$mint|$it"], nowMs) }) return null
        coalesced8144.incrementAndGet()
        return h.decision
    }

    /** Holds a DEFER_DATA decision (scheduling its features) and files the decision in the runner trace. */
    private fun noteDecision8144(mint: String, laneRaw: String, candidate: Candidate8136, d: Decision8136,
                                 candidateVersion: Long, mode: String, nowMs: Long, evidenceRevision8870: Long, buyerStamp: Long) {
        if (mint.isBlank()) return
        val key = "$mint|$laneRaw"
        if (mode == "LIVE") notePick9341(candidate, d)
        if (d.terminal == Terminal8136.DEFER_DATA) {
            val f = features8144(missingOf8144(d))
            if (mode == "LIVE") deferCauses8700(d.trace).forEach { deferCauseCounts8700.computeIfAbsent("${candidate.lane}|$it") { AtomicLong(0) }.incrementAndGet() }
            scheduleDue8144(mint, f, nowMs)
            if (held8144.size > 4_000) held8144.entries.removeIf { nowMs - it.value.atMs > REEVAL_MAX_MS_8144 }
            held8144[key] = Held8144(cacheIdentity8144(candidate), d, f, nowMs, candidateVersion, mode, evidenceRevision8870, buyerStamp)
        } else {
            // V5.0.8283 — a held DATA defer decided again to a real terminal; "after evidence" when the revision advanced since.
            held8144.remove(key)?.let { h -> try { FeatureRevision8283.noteDeferResolved8283(FeatureRevision8283.advancedAt8283(mint) > h.atMs) } catch (_: Throwable) {} }
            finishDataWait8870(mint, laneRaw, mode, d.terminal, assessedAtMs = nowMs)
        }
        if (d.admitted && d.trace.any { it.startsWith("nativeOptionalCleared8213=") }) try {
            PipelineHealthCollector.labelInc("ADMISSION_NATIVE_OPTIONAL_DATA_ADMITTED_8213_${candidate.lane}")
        } catch (_: Throwable) {}
        try { AdmissionRunnerTrace8144.noteAdmission8144(mint, laneRaw, d.terminal.name, d.reason,
            finding9114 = d.trace.firstOrNull { it.startsWith("safety=") }?.removePrefix("safety=").orEmpty(),   // V5.0.9114
            missing9773 = if (d.terminal == Terminal8136.DEFER_DATA) missingOf8144(d) else emptyList()) } catch (_: Throwable) {}   // V5.0.9773
        try { noteFunnel8283(candidate, d) } catch (_: Throwable) {}  // V5.0.8283 — unique-candidate feature funnel
        try { AdmissionEdge8180.note8180(mode, mint, laneRaw, candidateVersion, d, nowMs, candidate.admissionPrice9067, candidate.marketCell8723?.kind.orEmpty(), candidate.marketCell8723?.hunterPick, candidate.edge8537?.predPct ?: Double.NaN) } catch (_: Throwable) {}  // V5.0.8180 / 8198 — this lane's own proof, sizers read it
        // V5.0.8169 — a loss refusal that decayed to neutral on its epoch, counted once per fresh decision.
        try {
            if (d.trace.any { it.startsWith(STALE_CELL_TRACE_8169) }) com.lifecyclebot.engine.ExitDoctrine8169.noteStaleDecay8169(cell = true)
            if (d.trace.any { it.startsWith(STALE_STAGE_TRACE_8169) }) com.lifecyclebot.engine.ExitDoctrine8169.noteStaleDecay8169(cell = false)
        } catch (_: Throwable) {}
        // V5.0.8153 — the one strategy identity: every later reader of LanePlaybook7907.selectedSetup8094 gets this choice.
        try {
            val lane = CanonicalLaneIdentity6506.canonical(laneRaw).uppercase().ifBlank { laneRaw.trim().uppercase() }
            StrategyIdentity8153.record8153(mint, lane, d.chosenSetup, d.basis, nowMs,
                mode, candidateVersion, com.lifecyclebot.engine.cortex.LanePlaybook7907.selectionRevision8198(), d.admitted)
            AdmissionRunnerTrace8144.noteIdentity8153(mint, d.chosenSetup, d.basis)
            com.lifecyclebot.engine.MemeEntrySetups.note(mode, lane, mint, d.chosenSetup ?: candidate.selectedSetup,
                d.terminal.name, namedReason9978(d.reason, d.basis), nowMs)
        } catch (_: Throwable) {}
        if (memos8153.size > 4_000) memos8153.trim { nowMs - it.atMs > MEMO_MS_8153 }
        rememberMemo8870("$mode|$mint|${candidate.lane}|$candidateVersion", cacheIdentity8144(candidate), d, nowMs, evidenceRevision8870, buyerStamp)
    }

    /** V5.0.8283 — FeatureFunnel8283: this lane's natively qualified and admitted unique candidates. */
    private fun noteFunnel8283(c: Candidate8136, d: Decision8136) {
        if (c.nativeQualified8213) FeatureFunnel8283.note8283(c.lane, c.mint, FeatureFunnel8283.Stage8283.NATIVE_QUALIFIED)
        if (d.admitted) FeatureFunnel8283.note8283(c.lane, c.mint, FeatureFunnel8283.Stage8283.ADMISSION)
    }

    /** Candidate price age affects admission only at the stale/fresh boundary. */
    private fun cacheIdentity8144(c: Candidate8136): Candidate8136 = c.copy(
        admissionPrice9067 = null,
        edgeDecisionAt9470 = 0L, // Memo identity excludes the observation clock.
        priceAgeMs = if (priceStale8136(c.priceAgeMs, c.hotLaunch, c.live, feedPeriodMs8855(c.lane))) Long.MAX_VALUE else 0L,
        costBreakdown = "",   // V5.0.8209 — the numbers (costPct, costSizeSol) are identity; the prose is not
    )

    /**
     * LiveEdgeGate7877.dataDefer8136: [deferBudget8136] coalesced per mint + missing feature. A call while none of
     * [missing] is due keeps the open window without spending a re-evaluation; a due feature re-evaluates (counted).
     */
    private val firstMissing8204 = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /**
     * V5.0.8204 — the inputs this mint was FIRST deferred on (per deferral window). Exhausting the budget while every one
     * of them is still missing means the requested fetch never completed. Pure given the recorded first set.
     */
    fun deferUnanswered8204(mint: String, missingNow: List<String>, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mint.isBlank()) return false
        val first = firstMissing8204[mint] ?: return false
        return first.isNotEmpty() && missingNow.map { it.trim() }.containsAll(first)
    }

    /** 8870: a data wait belongs to the desk and execution book that asked for it, across candidate refresh versions. */
    enum class DataWaitOwner8870 { ADMISSION, MOVE }
    private fun waitKey8870(mint: String, lane: String, mode: String, shadowOnly: Boolean, owner: DataWaitOwner8870): String =
        "${mode.trim().uppercase()}|${if (shadowOnly) "SHADOW" else "AUTHORITY"}|${CanonicalLaneIdentity6506.canonical(lane).uppercase()}|${owner.name}|$mint"

    internal fun dataWaitMode8870(): String = FdgGate8365.paperContext8393()?.let { if (it) "PAPER" else "LIVE" }
        ?: (try { if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE" } catch (_: Throwable) { "UNKNOWN" })

    fun deferBudgetForLane8870(mint: String, lane: String, mode: String, missing: List<String>,
                              nowMs: Long = System.currentTimeMillis(), shadowOnly: Boolean = FdgGate8365.shadowOnly8393(),
                              owner: DataWaitOwner8870 = DataWaitOwner8870.ADMISSION): Boolean =
        deferBudgetForKey8870(mint, waitKey8870(mint, lane, mode, shadowOnly, owner), missing, nowMs)

    fun deferUnansweredForLane8870(mint: String, lane: String, mode: String, missing: List<String>,
                                  nowMs: Long = System.currentTimeMillis(), shadowOnly: Boolean = FdgGate8365.shadowOnly8393(),
                                  owner: DataWaitOwner8870 = DataWaitOwner8870.ADMISSION): Boolean =
        deferUnanswered8204(waitKey8870(mint, lane, mode, shadowOnly, owner), missing, nowMs)

    /**
     * A completed assessment ends its own wait. Without this, a fresh price could be judged and a later price gap still
     * inherited the earlier spent ten-minute window, printing DATA_NEVER_ARRIVED until the thirty-minute reset.
     * A notification, repeated DEFER, other lane or shadow assessment does not complete this execution book's wait.
     */
    internal fun finishDataWait8870(mint: String, lane: String, mode: String, terminal: Terminal8136,
                                    shadowOnly: Boolean = FdgGate8365.shadowOnly8393(),
                                    owner: DataWaitOwner8870 = DataWaitOwner8870.ADMISSION,
                                    assessedAtMs: Long = System.currentTimeMillis()) {
        if (terminal == Terminal8136.DEFER_DATA || mint.isBlank()) return
        completeDataWait8870(mint, lane, mode, shadowOnly, owner, assessedAtMs)
    }

    /** Used by the measured-move reader when the fact it asked for is now observed, even if that move is too small. */
    internal fun completeDataWait8870(mint: String, lane: String, mode: String,
                                      shadowOnly: Boolean = FdgGate8365.shadowOnly8393(),
                                      owner: DataWaitOwner8870 = DataWaitOwner8870.ADMISSION,
                                      assessedAtMs: Long = System.currentTimeMillis()) {
        val key = waitKey8870(mint, lane, mode, shadowOnly, owner)
        var completed8870 = false
        // Both pieces of the episode share this key's mutation lock. A new gap cannot install its dependency set
        // between deleting the old timer and deleting the old dependencies, nor can an old read finish a newer gap.
        defers8136.computeIfPresent(key) { _, waiting ->
            if (assessedAtMs < waiting.assessedAtMs8870) waiting else {
                firstMissing8204.remove(key)
                completed8870 = true
                null
            }
        }
        if (completed8870) try { PipelineHealthCollector.labelInc("ADMISSION_DATA_WAIT_COMPLETED_8870") } catch (_: Throwable) {}
    }

    // ── V5.0.8418 §A_DEFER_ENDS — 8416: DATA_INCOMPLETE_DEFER 6,682 (MOONSHOT) + FETCH_NEVER_COMPLETED 2,127. 8229 kept every
    //    spent window a DEFER, so the receiver task, its rescue slot and the FDG re-ran the same pending coin until the 30-minute
    //    reset opened a new window — the wait never ended. A spent window now ends the wait under a named terminal (a REFUSE
    //    receipt, FdgReceipt8397): [DATA_NEVER_ARRIVED_8418] when the requested fetch never answered any first-missing input,
    //    [DATA_WAIT_SPENT_8418] when some arrived but the record is still incomplete. The assessment stays DEFER (no verdict on
    //    the coin, nothing filled in); arrival inside the window still resumes it (evidenceArrived8252); the reset re-opens it.
    const val DATA_NEVER_ARRIVED_8418 = "DATA_NEVER_ARRIVED_8418"
    const val DATA_WAIT_SPENT_8418 = "DATA_WAIT_SPENT_8418"
    private val deferTerminals8418 = ConcurrentHashMap<String, AtomicLong>()

    /** Pure-ish: the named terminal of a spent data wait, or null while the window is open (counted per reason + first input). */
    fun deferTerminal8418(budgetOpen: Boolean, unanswered: Boolean, missing: List<String>): String? {
        if (budgetOpen) return null
        val r = if (unanswered) DATA_NEVER_ARRIVED_8418 else DATA_WAIT_SPENT_8418
        val f = missing.firstOrNull()?.substringBefore(':')?.trim()?.uppercase()?.take(16).orEmpty().ifBlank { "CORE" }
        if (deferTerminals8418.size < 64 || deferTerminals8418.containsKey("$r|$f")) deferTerminals8418.computeIfAbsent("$r|$f") { AtomicLong() }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("${r}_$f") } catch (_: Throwable) {}
        return r
    }

    // ── V5.0.8703 — the buy door's proof is awaited as a candidate, not as a ticket ──
    // 8689: 30 sealed LIVE tickets, 5 buys. A coin admitted here whose safety proof the buy door would defer on was FDG-
    // allowed, sized and ticketed, deferred at the door three times, ended DEFERRED_DATA_SAFETY_PROOF_8270, and the lease
    // backoff that failure set ended the next tickets on the same coin (BUY_LEASE_BACKOFF_ENDS_TICKET_8545 x9). The same
    // V5.0.8705 — "the same proof" is now the door itself, run as a probe (PreTradeHardGate.proofWait8703), not a copy of it.
    // proof is read here: a LIVE admit whose proof is not ready waits as a data defer (its refresh requested now, at the
    // front of the safety queue) and is decided again, at a fresh price, when the proof is in.
    internal fun proofDeferred8703(d: Decision8136, wait: String, pending: List<String> = emptyList()): Decision8136 = d.copy(
        terminal = Terminal8136.DEFER_DATA, reason = "DATA_INCOMPLETE_DEFER_8136", specific = false,
        trace = d.trace.filterNot { it.startsWith("missing=") } + "buyDoorProof8703=$wait wouldAdmit=${d.reason}" + pending.ifEmpty { listOf(wait) }.joinToString(",", prefix = "missing=") { "proof:$it" },
        nativePhaseWitness8528 = false, strategyClockWitness8535 = false)

    /** Pure (V5.0.8717): an admit the buy door would hard-block is a refusal carrying the door's own reason. */
    internal fun doorBlocked8717(d: Decision8136, block: String): Decision8136 = d.copy(
        terminal = Terminal8136.REFUSE, reason = "PRETRADE_HARD_BLOCK_$block", specific = true,
        trace = d.trace + "buyDoorBlock8717=$block wouldAdmit=${d.reason}",
        nativePhaseWitness8528 = false, strategyClockWitness8535 = false)

    internal fun awaitBuyDoorProof8703(ts: TokenState, live: Boolean, d: Decision8136, nowMs: Long, lane: String): Decision8136 {
        if (!live || !d.admitted) return d
        // V5.0.8717 — 8712: of 16 CASHGEN tickets 2 filled. The door's HARD blocks were not read here (only its proof waits),
        // so a coin it would refuse outright was admitted, sized and ticketed, then died at the door
        // (LP_LOCK_BELOW_REQUIRED_8522 x5 first failures); and a coin still inside the backoff an earlier failed buy set kept
        // being ticketed, each ticket ended by that backoff (ENTRY_CHASE_CONSUMED x11, SEALED_SIZE x14, SAFETY_PROOF x26).
        // One probe answers all three: a block refuses here, a backoff or a proof wait defers here; no ticket is spent.
        val door8717 = try { com.lifecyclebot.engine.PreTradeHardGate.probeDoor8717(ts) } catch (_: Throwable) { null }
        if (door8717 == null && d.reason == "LAUNCH_EDGE_ADMIT_9277") {
            try { com.lifecyclebot.engine.SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
            return proofDeferred8703(d, "BUY_DOOR_UNREAD")
        }
        com.lifecyclebot.engine.PreTradeHardGate.doorBlockOf8717(door8717)?.let { block ->
            try { PipelineHealthCollector.labelInc("ADMISSION_REFUSED_BY_BUY_DOOR_8717_${block.take(40)}") } catch (_: Throwable) {}
            return doorBlocked8717(d, block)
        }
        val backoffMs8717 = try { com.lifecyclebot.engine.ExecutionAttemptLease.buyBackoffLeftMs8717(ts.mint, lane.trim().uppercase(), nowMs) } catch (_: Throwable) { 0L }
        if (backoffMs8717 > 0L) {
            try { PipelineHealthCollector.labelInc("ADMISSION_AWAITS_BUY_BACKOFF_8717") } catch (_: Throwable) {}
            return proofDeferred8703(d, "BUY_BACKOFF")
        }
        val wait = com.lifecyclebot.engine.PreTradeHardGate.proofWaitOf8705(door8717)
        if (wait == null) {
            // admitted with a proof past half its life: refreshed now so it is still current at the buy door
            if (com.lifecyclebot.engine.PreTradeHardGate.proofAgeing8703(ts.safety.checkedAt, nowMs))
                try { com.lifecyclebot.engine.SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
            return d
        }
        try {
            com.lifecyclebot.engine.SafetyProofPriority8310.noteDeferred8310(ts.mint, "ADMISSION_$wait", nowMs)
            com.lifecyclebot.engine.PreTradeHardGate.requestDeferredHolders9883(ts.mint, door8717?.pendingProofs.orEmpty())
            com.lifecyclebot.engine.SafetyRefreshQueue.request(ts.mint)
            PipelineHealthCollector.labelInc("ADMISSION_AWAITS_BUY_DOOR_PROOF_8703_$wait")
        } catch (_: Throwable) {}
        return proofDeferred8703(d, wait, door8717?.pendingProofs.orEmpty())
    }

    // ── V5.0.8700 — what each DATA defer is waiting on ──
    // 8689: DATA_INCOMPLETE_DEFER_8136 x1,298 and DATA_DEFER_FALLING_HOUR_8418 x598 on LIVE with one shared reason name and
    // no count of which wait produced them (a stage / flow read, a stale price, an unread move, an unknown cost, a critical
    // fact). Each fresh defer is counted once under every cause its own trace names.
    private val deferCauseCounts8700 = ConcurrentHashMap<String, AtomicLong>()

    // V5.0.8965 — pocket coins whose unread move was answered by their proven market cell's lower bound, by lane.
    private val cellGross8965 = ConcurrentHashMap<String, AtomicLong>()
    private fun noteCellGross8965(lane: String) {
        val k = lane.uppercase().take(24)
        if (cellGross8965.size < 64 || cellGross8965.containsKey(k)) cellGross8965.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKET_CELL_GROSS_8965_$k") } catch (_: Throwable) {}
    }

    /**
     * V5.0.8966 — pure: why a coin carrying market-cell evidence [raw] still has no move. 8965 found the 8171 fallback already
     * prices such a coin from its cell when the cell is the admission's strongest net record, so the field's MOVE_HISTORY_SPARSE
     * expiries (evidenceWait8948) have a reason that is not yet measured. Named, never guessed:
     * CELL_UNSUPPORTED_RAW (the cell does not clear its own support test at this cost), CELL_BELOW_LIVE_SHORTFALL (supported
     * raw, not past the lane's realised live shortfall), LANE_CELL_LOSING (the lane's own cell record is losing, so the market
     * cell is kept out of the edge), EDGE_NOT_NET (a stronger gross record was chosen as the edge), OTHER.
     */
    internal fun cellMoveGap8966(raw: Evidence8136?, carried: Evidence8136?, laneCellLosing: Boolean, edge: Evidence8136?, costPct: Double): String = when {
        raw == null -> "NO_CELL"
        !supported8136(raw, costPct) -> "CELL_UNSUPPORTED_RAW"
        carried == null -> "CELL_BELOW_LIVE_SHORTFALL"
        laneCellLosing -> "LANE_CELL_LOSING"
        edge != null && !edge.netOfCost -> "EDGE_NOT_NET"
        else -> "OTHER"
    }

    private val cellGap8966 = ConcurrentHashMap<String, AtomicLong>()
    private fun noteCellGap8966(lane: String, why: String) {
        val k = lane.uppercase().take(24) + ":" + why
        if (cellGap8966.size < 96 || cellGap8966.containsKey(k)) cellGap8966.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }

    /**
     * V5.0.8971 §A_PROVEN_POCKET_ANSWERS_THE_LANES_CELL_PRIOR — owner, 24 Nov 02:41: "the latest build still has a wall of gates
     * and vetos stopping the good trades getting to buys". 5.0.8968, 10 min: pocket coins' moves withheld because the lane's
     * cell record was losing (stillWaiting8966 MOONSHOT 13, CRYPTO_EXPRESS 8, CRYPTO_MOONSHOT 5) and pocket coins refused
     * CELL_PROVEN_LOSING_8136 (LANE_POCKET 8, FDG 6). The cell (source x lane x cap x age) is a lane-wide prior over every coin
     * of that shape and names no strategy (8240); a proven pocket is a record of a narrower group (30+ coins, both halves,
     * mean without the best three past the family-deflated margin, graded under the lane's own exits), so it answers that
     * prior exactly as 8724 / 8874 let it answer the origin cohort, buys-the-high and the stage priors. The launch rule's
     * fire (LaunchSniper8748) is not in this set: its live record is 0 of 10 (8968). Safety, structure, the selected setup's
     * own losing record, timing, economics and realised live losses all still decide.
     */
    internal val POCKET_KINDS_8971: Set<String> = setOf(AgreementPocket8874.KIND_8874, BasePocket8904.KIND_8904, LanePocket8934.KIND_8934,
        LaunchSniper8748.KIND_8748, BaseBreakout8995.KIND_8995,   // V5.0.8999: the armed launch rule and the armed base breakout too
        CatchHead9069.KIND_9069,   // V5.0.9069: the catch head, armed on its held-out coins (which the lane's cells also hold)
        LaunchAge9073.KIND_9073,   // V5.0.9073: the launch-age head, armed on its held-out launches
        ReadyPocket9161.KIND_9161,   // V5.0.9161: the READY pocket, proven per lane on its own labels
        DeepPool9569.KIND_9569,      // V5.0.9569: the deep pool, graded per token
        EarlyReLook9589.KIND_9589,   // V5.0.9589: the early re-look whose own readings match
        RunnerHunter9230.KIND_9230)  // V5.0.9230: the runner hunter's pick, walk-forward graded and disarmed on its own losing record  // V5.0.9230: the runner hunter's pick, walk-forward graded and disarmed on its own losing record

    /*
     * V5.0.8999 §A_PROVEN_LAUNCH_RULE_ANSWERS_THE_CELL_PRIOR — owner, 25 Nov 14:54, on runners of +1,000 % to +22,000 % the bot
     * did not hold: "inexcusable that we have missed these let alone the others that have run". The 25 Nov 12:01 capture: 46
     * coins ran 4x+ in 24 h, 2 held (paper), 44 missed, none undetected. The launch rule armed on the phone's own replay
     * (cap$5k buys>=3 tp5x stop35% DOCTRINE +20s, forward8856 n5366 mean +6.0 +- 1.7 %, without the best +5.6 %, 22 %
     * winners, 7 % at 2x+, PROVEN) fired 20 times and landed 0 buys: CELL_PROVEN_LOSING_8136 refused 9, data 6, safety 4,
     * economics 2. 8971 kept the launch fire out of this set on its live record, 0 of 10 (23 Nov). Ten losses at a 22 %
     * win rate happen 8 % of the time by chance, so ten closes cannot overturn 5,366 forward ones; and since 8985 the door's
     * own live record governs it (LiveDiscipline8985: a door proven losing on live closes keeps one probe at a time). So an
     * armed launch fire, and an armed base breakout (BaseBreakout8995 arms only on its own forward record, n >= 100), answer
     * the lane's cell prior as a proven pocket does. Safety, data, structure, the selected setup's own record, timing,
     * economics and the door's live discipline still decide; nothing else is loosened.
     */
    private val pocketCell8971 = ConcurrentHashMap<String, AtomicLong>()
    private fun notePocketCell8971(lane: String, door: String) {
        val k = lane.uppercase().take(24) + ":" + door
        if (pocketCell8971.size < 64 || pocketCell8971.containsKey(k)) pocketCell8971.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }
    fun pocketCellLine8971(): String = "pocketAnswersCell8971{" + pocketCell8971.entries.sortedByDescending { it.value.get() }
        .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        " rule=a proven agreement / base / lane pocket, an armed launch rule or an armed base breakout answers the lane's own cell prior (refusal and edge exclusion)}"

    /** V5.0.8965 status: how often a pocket coin's unread move was priced by its pocket. */
    fun cellGrossLine8965(): String =
        "cellGross8965[" + cellGross8965.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            " stillWaiting8966{" + cellGap8966.entries.sortedByDescending { it.value.get() }.take(12).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}" +
            " rule=a coin carried by a proven market cell (base / agreement / lane pocket) whose own move is unread (history " +
            "sparse, move unread) takes the cell's after-cost lower bound as its move; a known current move wins; the falling " +
            "hour's proven-losing refusal and every other door still bind]"

    /** V5.0.9223 — the lower bound (mean - 2 SE, net of cost) of [lane]'s own record at [stage] when it proves; else null. */
    internal fun roleLower9223(lane: String, stage: String,
                               stat: ForwardReturnLabeler7731.CellStat? = try {
                                   if (stage.isBlank()) null else ForwardReturnLabeler7731.stageStatFor7928(lane, stage)
                               } catch (_: Throwable) { null }): Double? {
        val st = stat ?: return null
        LaneAuthority8577.roleRecord9221(stage, st.n60, st.meanNet60Pct, st.stderr60Pct) ?: return null
        return st.meanNet60Pct - 2.0 * st.stderr60Pct
    }

    /** Pure: the causes a DEFER_DATA decision's [trace] names. Optional gaps listed beside a cause are not causes. */
    internal fun deferCauses8700(trace: List<String>): List<String> {
        val out = ArrayList<String>(3)
        // Only the bare entry-wait trace is a binding data defer. The annotated forms say doorAdvisory/overriddenBy;
        // counting them as missing inputs sent refresh work at a condition this decision had already answered.
        trace.firstOrNull { it.startsWith("entryWait8506=") && !it.removePrefix("entryWait8506=").trim().contains(' ') }
            ?.let { out += "ENTRY_WAIT_" + it.removePrefix("entryWait8506=").trim().uppercase() }
        val critical = trace.firstOrNull { it.startsWith("criticalUnobserved8170=") }?.removePrefix("criticalUnobserved8170=")
            ?.split(',')?.map { it.substringBefore(':').trim().uppercase() }?.filter { it.isNotBlank() }.orEmpty()
        critical.distinct().forEach { out += "CRITICAL_$it" }
        val costKnown = trace.firstOrNull { it.startsWith("gross=") }?.substringAfter(" cost=", "")?.substringBefore(' ')
            ?.toDoubleOrNull()?.isFinite() == true
        val missing = trace.firstOrNull { it.startsWith("missing=") }?.removePrefix("missing=")?.split(',')?.map { it.trim() }.orEmpty()
        missing.firstOrNull { it.startsWith("proof:") }?.let { out += "BUY_DOOR_PROOF_" + it.removePrefix("proof:").uppercase() }   // V5.0.8703
        missing.firstOrNull { it.startsWith("launch:") }?.let { out += "LAUNCH_" + it.substringAfter(':') }
        if ("holders:UNREAD" in missing) out += "HOLDERS_UNREAD"
        if ("price" in missing) out += "PRICE_STALE"
        if (FALLING_HOUR_WAIT_8418 in missing) out += "FALLING_HOUR"
        else if (StrategyMove8153.DEFER_FEATURE_8153 in missing) out += "MOVE_HISTORY_SPARSE"
        else if ("economics" in missing) out += if (costKnown) "MOVE_UNREAD" else "COST_UNKNOWN"
        return out.ifEmpty { listOf("UNNAMED") }
    }

    /**
     * V5.0.9341 §WHAT_STOPS_A_RUNNER_PICK — 9 Dec reports (9335: 83 picks, 9339: 10 picks): band{in=0 out=0}, so no pick reached
     * the buy path in either run, and the report names only the pick's first labeler verdict and its last gate after the
     * window. Every LIVE admission decision on a coin carrying the pick's evidence is counted here by terminal, reason and the
     * causes its own trace names (the wait behind a data defer, the wall behind a safety refusal). Counting only.
     */
    private val pickStops9341 = ConcurrentHashMap<String, AtomicLong>()
    internal fun pickStopKey9341(terminal: String, reason: String, causes: List<String>, safety: String?): String =
        (if (terminal == "ADMIT") "ADMIT" else "$terminal:${reason.take(36)}" +
            (if (terminal == "DEFER_DATA") ">" + causes.take(3).joinToString("+") else safety?.let { ">" + it.take(32) }.orEmpty())).take(96)
    private fun notePick9341(c: Candidate8136, d: Decision8136) {
        if (c.marketCell8723?.kind != RunnerHunter9230.KIND_9230) return
        val k = pickStopKey9341(d.terminal.name, d.reason, if (d.terminal == Terminal8136.DEFER_DATA) deferCauses8700(d.trace) else emptyList(), c.safetyRefusal)
        if (pickStops9341.size < 96 || pickStops9341.containsKey(k)) pickStops9341.computeIfAbsent(k) { AtomicLong(0) }.incrementAndGet()
    }

    private fun deferCauseLine8700(): String =
        "deferCause8700{" + deferCauseCounts8700.entries.sortedByDescending { it.value.get() }.take(12).joinToString(",") { "${it.key}=${it.value.get()}" } + "}" +
            // V5.0.8980 — the crypto desk's own causes: the shared top 12 is all meme lanes, so crypto's 196 defers named nothing
            " crypto8980{" + cryptoDeferCauses8980(deferCauseCounts8700.mapValues { it.value.get() }).joinToString(",") { "${it.first}=${it.second}" }.ifBlank { "-" } + "}" +
            // V5.0.9010 — the buy door's pending proofs by name, and how often a launch fire answered the curve amount
            " " + (try { com.lifecyclebot.engine.PreTradeHardGate.pendingProofLine9010() } catch (_: Throwable) { "" }) +
            " " + (try { OnChainDepth8038.fireAnsweredLine9010() } catch (_: Throwable) { "" }) +
            " pickStops9341{" + pickStops9341.entries.sortedByDescending { it.value.get() }.take(14).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}"

    /** Pure (V5.0.8980): the crypto lanes' defer causes ("lane|cause" keys), most first, at most 10. */
    internal fun cryptoDeferCauses8980(counts: Map<String, Long>): List<Pair<String, Long>> =
        counts.filterKeys { it.startsWith("CRYPTO_") || it.startsWith("EVM_") }.entries.sortedByDescending { it.value }.take(10).map { it.key to it.value }

    private fun deferTerminalLine8418(): String =
        "deferTerminal8418{" + deferTerminals8418.entries.sortedByDescending { it.value.get() }.take(10).joinToString(",") { "${it.key}=${it.value.get()}" } + "}"

    fun deferBudgetFor8144(mint: String, missing: List<String>, nowMs: Long = System.currentTimeMillis()): Boolean =
        deferBudgetForKey8870(mint, mint, missing, nowMs)

    private fun deferBudgetForKey8870(mint: String, waitKey: String, missing: List<String>, nowMs: Long): Boolean {
        if (mint.isBlank()) return false
        val remaining = missing.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        var coalesced8870 = false
        var advanced8870 = false
        val s = defers8136.compute(waitKey) { _, prev ->
            // A delayed assessment may neither replace a newer dependency set nor restart its window as progress.
            // A clock before the episode began retains the existing clock-reset rule in nextDefer8136.
            if (prev != null && nowMs >= prev.firstMs && nowMs < prev.assessedAtMs8870) {
                coalesced8870 = true
                return@compute prev
            }
            val previousMissing = firstMissing8204[waitKey]
            // Reopen only after an actual missing fact is now present in the
            // assessed candidate. Repeated ticks/notifications cannot refill a budget.
            val remainingKinds = remaining.map { it.substringBefore(':').lowercase() }.toSet()
            val previousKinds = previousMissing?.map { it.substringBefore(':').lowercase() }?.toSet()
            val progressed = previousKinds != null && remainingKinds.size < previousKinds.size &&
                previousKinds.containsAll(remainingKinds)
            if (prev == null || nowMs < prev.firstMs || nowMs - prev.firstMs >= DEFER_RESET_MS_8136 || progressed) {
                firstMissing8204[waitKey] = remaining
                if (progressed) {
                    reevals8144.keys.removeIf { it.startsWith("$mint|") }
                }
            }
            val current = if (progressed) null else prev
            if (scheduleDue8144(mint, features8144(missing), nowMs) || current == null) {
                advanced8870 = true
                nextDefer8136(current, nowMs)
            } else {
                coalesced8870 = true
                if (nowMs > current.assessedAtMs8870) current.copy(assessedAtMs8870 = nowMs) else current
            }
        } ?: return false
        if (firstMissing8204.size > 4096) firstMissing8204.entries.take(1024).forEach { firstMissing8204.remove(it.key, it.value) }
        if (defers8136.size > 4_000) defers8136.entries.removeIf { nowMs - it.value.firstMs >= DEFER_RESET_MS_8136 }
        if (coalesced8870) {
            coalesced8144.incrementAndGet()
            try { PipelineHealthCollector.labelInc("ADMISSION_REEVAL_COALESCED_8144") } catch (_: Throwable) {}
        }
        val readAt8870 = if (nowMs >= s.firstMs) maxOf(nowMs, s.assessedAtMs8870) else nowMs
        val open = deferOpen8136(s, readAt8870)
        if (advanced8870 && !open) try { PipelineHealthCollector.labelInc("ADMISSION_DEFER_WINDOW_SPENT_8136") } catch (_: Throwable) {}
        return open
    }

    // ── the ledger: counts per terminal admission reason ──

    private val counts8136 = ConcurrentHashMap<String, AtomicLong>()
    private const val MAX_KEYS_8136 = 64

    /** Pure: a data-gap reason (recoverable) rather than a verdict on the token. */
    internal fun dataReason8136(reason: String): Boolean =
        com.lifecyclebot.engine.FdgReceipt8397.outcome(false, reason) == com.lifecyclebot.engine.FdgReceipt8397.Outcome.DEFER_DATA

    /** Pure: an existing gate's verdict (LiveEdgeGate7877.Verdict8083 name / plan wait) as a terminal admission. */
    fun terminalOf8136(verdict: String, reason: String): Terminal8136 = when {
        verdict == Terminal8136.ADMIT.name -> Terminal8136.ADMIT
        verdict == Terminal8136.DEFER_DATA.name -> Terminal8136.DEFER_DATA
        dataReason8136(reason) -> Terminal8136.DEFER_DATA
        else -> Terminal8136.REFUSE
    }

    /** Pure: the bounded ledger key — source, terminal and the reason without its lane / numeric tail. */
    fun ledgerKey8136(source: String, terminal: Terminal8136, reason: String): String {
        val r = reason.substringBefore(':').substringBefore(' ')
            .let { if ("PCT" in it) it.replace(com.lifecyclebot.engine.Rx9764.of("_-?\\d+(\\.\\d+)?PCT.*\$"), "") else it }
        // Cut after the first version tag that ends a named reason (drops the lane / setup tail), e.g.
        // PLAYBOOK_SETUP_PROVEN_LOSING_7907_MOONSHOT_X -> PLAYBOOK_SETUP_PROVEN_LOSING_7907.
        val end = com.lifecyclebot.engine.Rx9764.tagEndingFrom(r, 11)
        val stem = if (end > 0) r.substring(0, end) else r
        return "$source|${terminal.name}:${stem.take(44)}"
    }

    fun note8136(source: String, terminal: Terminal8136, reason: String) {
        try {
            val key = ledgerKey8136(source, terminal, reason)
            val k = if (counts8136.size < MAX_KEYS_8136 || counts8136.containsKey(key)) key else "$source|${terminal.name}:OTHER"
            counts8136.computeIfAbsent(k) { AtomicLong(0) }.incrementAndGet()
            PipelineHealthCollector.labelInc("CANDIDATE_ADMISSION_8136_${source}_${terminal.name}")
        } catch (_: Throwable) {}
    }

    /** LiveEdgeGate7877.recordAssessment8083 / TradePlan7739: an existing gate's terminal, filed in this ledger. */
    fun noteVerdict8136(source: String, verdict: String, reason: String) = note8136(source, terminalOf8136(verdict, reason), reason)

    fun statusLine8136(): String {
        val byTerminal = Terminal8136.values().joinToString(",") { t ->
            "${t.name}=${counts8136.entries.filter { it.key.contains("|${t.name}:") }.sumOf { it.value.get() }}"
        }
        val top = counts8136.entries.sortedByDescending { it.value.get() }.take(12)
            .joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "none" }
        return "admission8136[$byTerminal reasons{$top}] coalescedReevals8144=${coalesced8144.get()} arrivalReevals8252=${arrivalReevals8252.get()} ${deferTerminalLine8418()} ${deferCauseLine8700()}"
    }

    // ── live adapter: the record from the bot's own stores (read-only peeks; no fetch, no synthetic data) ──

    /**
     * Pure (V5.0.9727): the score the final gate judges a coin on in one lane: the lane's own score of this coin when it
     * clears the lane's floor and beats the coin's V3 score, else the V3 score. NaN when neither was read; nothing is guessed.
     */
    fun ownScore9727(laneScore: Double, v3Score: Double, floor: Double): Double {
        val lane = if (laneScore.isFinite()) laneScore.coerceIn(-100.0, 150.0) else Double.NaN
        val v3 = if (v3Score.isFinite()) v3Score.coerceIn(-100.0, 150.0) else Double.NaN
        return if (lane.isFinite() && floor.isFinite() && lane >= floor && (!v3.isFinite() || lane > v3)) lane else v3
    }

    /**
     * V5.0.9727 (P0-10) — the admission asked before the final gate, on the score the lane already gave this coin. Without a
     * score every native qualification ended as NO_SUPPORTED_EDGE_8136: 28 of the 92 ordinary runners missed in the 23 and
     * 24 December reports carry that verdict from the lane election, which ranks lanes on a native admit it could never see.
     * The final gate still decides on its own snapshot: this score is not kept for later callers.
     */
    fun assessOnLaneScore9727(ts: TokenState, laneRaw: String, laneScore: Double, nowMs: Long = System.currentTimeMillis(),
                              candidateVersion: Long = 0L): Decision8136? {
        val lane = CanonicalLaneIdentity6506.canonical(laneRaw).uppercase().ifBlank { laneRaw.trim().uppercase() }
        val floor = try { CanonicalEntryFloor7266.resolve(lane).floor } catch (_: Throwable) { Double.NaN }
        val score = ownScore9727(laneScore, ts.lastV3Score?.toDouble() ?: Double.NaN, floor)
        return if (score.isFinite() && floor.isFinite())
            assess8136(ts, laneRaw, nowMs, candidateVersion, genericScore = score, genericFloor = floor, keepsPrior9727 = false)
        else assess8136(ts, laneRaw, nowMs, candidateVersion)
    }

    /** A rehearsal evaluates a live policy but must not publish its notes or wake the live worker. */
    internal fun noteLiveLife9746(mode: String, mint: String, lane: String, decision: Decision8136, nowMs: Long) {
        if (mode != "LIVE" || FdgGate8365.shadowOnly8393()) return
        try {
            decision.let {
                when {
                    it.admitted -> CoinLife9603.noteAdmit9603(mint, lane, it.reason, it.evaluatedStage, nowMs)
                    it.reason.contains(CoinLife9603.REASON_9603) -> CoinLife9603.noteRefusal9603(mint, lane, nowMs)
                    it.reason.contains(CoinLife9603.PENDING_9603) -> CoinLife9603.notePending9603(mint)
                    else -> Unit
                }
            }
        } catch (_: Throwable) {}
    }

    /** The admission record for [ts] in [laneRaw] now, decided. Null only on an internal failure. */
    fun assess8136(
        ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis(), candidateVersion: Long = 0L,
        /**
         * V5.0.8198 P0-B — the generic prior from the SAME decision snapshot (FinalDecisionGate: the lane's authoritative
         * entry score and its fluid CanonicalEntryFloor7266). Without them the record's generic branch was unreachable at
         * runtime (both defaulted NaN and candidateFor8136 never set them): a VALID carry ended as NO_SUPPORTED_EDGE with no
         * score in its trace. Callers without a snapshot score pass nothing; nothing is guessed.
         */
        genericScore: Double = Double.NaN, genericFloor: Double = Double.NaN,
        proposedSizeSol: Double = Double.NaN,   // V5.0.8209 — cost at THIS candidate's size; a material size change re-quotes (identity miss)
        cryptoNative8871: com.lifecyclebot.perps.CryptoNativeSignal8871.Qualification? = null,
        /** V5.0.9727 — false for a question asked before the final gate: its score is used here and not carried to later callers. */
        keepsPrior9727: Boolean = true,
    ): Decision8136? = com.lifecyclebot.engine.DecisionAnswers9727.decide(ts.mint) {   // V5.0.9727 — one answer per metric
        assessNow9727(ts, laneRaw, nowMs, candidateVersion, genericScore, genericFloor, proposedSizeSol, cryptoNative8871, keepsPrior9727)
    }

    private fun assessNow9727(
        ts: TokenState, laneRaw: String, nowMs: Long, candidateVersion: Long,
        genericScore: Double, genericFloor: Double,
        proposedSizeSol: Double,
        cryptoNative8871: com.lifecyclebot.perps.CryptoNativeSignal8871.Qualification?,
        keepsPrior9727: Boolean,
    ): Decision8136? = try {
        val mode = FdgGate8365.paperContext8393()?.let { if (it) "PAPER" else "LIVE" }
            ?: (try { if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE" } catch (_: Throwable) { "UNKNOWN" })
        // V5.0.8212: an unrouteable 0.0100 SOL proposal has a hypothetical 11.6% round trip
        // in 8211. The live sizing gate can promote to the wallet's routable minimum when
        // permitted; price admission on that achievable ticket (only if this wallet can
        // actually carry it). The later risk/size/route gates still authorize or refuse
        // the exact sealed SOL amount and re-quote if it materially changes.
        val admissionSize8212 = if (mode == "LIVE") try {
            com.lifecyclebot.engine.truth.NetEdge8030.admissionQuoteSize8212(
                proposedSizeSol,
                (com.lifecyclebot.engine.BotService.status.walletSol -
                    com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL).coerceAtLeast(0.0),
                com.lifecyclebot.engine.WalletManager.lastKnownSolPrice,
            )
        } catch (_: Throwable) { proposedSizeSol }
        // V5.0.8399 — paper prices admission at the paper ledger's wallet-percent ticket, not the live wallet's dust minimum.
        else if (mode == "PAPER" && !(proposedSizeSol.isFinite() && proposedSizeSol > 0.0)) try { com.lifecyclebot.engine.truth.NetEdge8030.paperTicket8399() } catch (_: Throwable) { proposedSizeSol }
        else proposedSizeSol
        val version = candidateVersion.takeIf { it > 0L }
            ?: try { com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(ts.mint) } catch (_: Throwable) { 0L }
        // V5.0.8223 — one canonical prior per candidate generation. FDG is the only caller that knows the authoritative
        // entry score and fluid floor; LiveEdgeGate7877 / TradePlan7739 / the FDG floor fallback re-assess the same
        // candidate WITHOUT them, so the memo identity missed (NaN score) and the record re-decided on a prior-less
        // candidate: GENERIC_PRIOR_CLEARS at the FDG became NO_SUPPORTED_EDGE in the plan (8220 forensic). The snapshot
        // FDG supplied is carried by (mode, mint, lane, version) and read by every later caller of the same generation.
        // Nothing is guessed: a candidate FDG never scored still carries no prior.
        val laneKey8223 = CanonicalLaneIdentity6506.canonical(laneRaw).uppercase().ifBlank { laneRaw.trim().uppercase() }
        val priorKey8223 = "$mode|${ts.mint}|$laneKey8223|$version"
        val prior8223 = if (genericScore.isFinite() && genericFloor.isFinite()) {
            SnapshotPrior8223(genericScore, genericFloor, admissionSize8212, nowMs).also { if (keepsPrior9727) {
                if (snapshotPriors8223.size > 4_000) snapshotPriors8223.entries.removeIf { e -> nowMs - e.value.atMs > PRIOR_CARRY_MS_8223 }
                snapshotPriors8223[priorKey8223] = it
            } }
        } else snapshotPriors8223[priorKey8223]?.takeIf { nowMs - it.atMs in 0L..PRIOR_CARRY_MS_8223 }?.also {
            try { PipelineHealthCollector.labelInc("ADMISSION_PRIOR_CARRIED_8223_$laneKey8223") } catch (_: Throwable) {}
        }
        val sizeForQuote8223 = if (admissionSize8212.isFinite() && admissionSize8212 > 0.0) admissionSize8212 else prior8223?.sizeSol ?: admissionSize8212
        val evidenceRevision8870 = FeatureRevision8283.revision8283(ts.mint)
        val buyerStamp = buyerRevision(ts.mint)
        val sourceContext9326 = ts.source
        val scannerContext9326 = ts.tokenMap.sourceScanner
        val ask9729 = Ask9729(CoinLife9603.historyRevision9878(ts.mint), laneKey8223, "$mode|${FdgGate8365.policyKey8393()}", version, evidenceRevision8870,
            com.lifecyclebot.engine.cortex.LanePlaybook7907.inputStamp9729(ts), buyerStamp, sizeForQuote8223,
            prior8223?.score ?: Double.NaN, prior8223?.floor ?: Double.NaN)
        if (cryptoNative8871 == null) refusals9729.get()!!.of(ts, ask9729, nowMs)?.let { return it }
        // The builder and its net-edge reads are synchronous. Retain only this supplied admission identity; direct
        // candidate builders remain unjoined, and a nested/failing build restores the previous diagnostic context.
        val built = SpentMove9526.withEpisode9527(ts.mint, laneKey8223, mode, version, nowMs,
            try { com.lifecyclebot.engine.BotRuntimeController.currentGeneration() } catch (_: Throwable) { -1L }) {
            candidateFor8136(ts, laneRaw, nowMs, sizeForQuote8223)
        }
        val rawCandidate = if (prior8223 != null) built.copy(genericScore = prior8223.score, genericFloor = prior8223.floor) else built
        val candidate = withCryptoNative8871(rawCandidate.copy(candidateVersion = version, live = mode == "LIVE"), cryptoNative8871, nowMs)
        try { PriceAge8549.noteDecision8549(candidate.lane, candidate.priceAgeMs) } catch (_: Throwable) {}   // V5.0.8549
        // Policy-scoped results never overwrite the ordinary LIVE admission cache or its defer budget.
        val policyMode8393 = "$mode|${FdgGate8365.policyKey8393()}"
        val key = "$policyMode8393|${ts.mint}|${candidate.lane}|$version"
        val identity = cacheIdentity8144(candidate)
        val cached = memoDecision8870(key, identity, nowMs)
        // V5.0.8577 — LIVE: the lane-qualified candidate's learned-door refusal is advisory (LaneAuthority8577.apply8577).
        // Share the strategy rules while preserving the actual execution mode for freshness, costs and paper exploration.
        cached ?: (if (FdgGate8365.policyKey8393() == "OUTSIDE") coalescedDefer8144(ts.mint, candidate.lane, identity, version, mode, nowMs) else null) ?: LaneAuthority8577.apply8577(candidate,
            decide8136(candidate, recordDoor9256(candidate, nowMs)),   // superseded by V5.0.9256 — record doors graded per coin; was ::verifiedRecordDoor8650
            if (candidate.live) LaneAuthority8577.memeEntryRefusal8626(ts, candidate.lane, candidate.stage, nowMs,
                pocket8874 = LaneAuthority8577.answersPriors8874(candidate.marketCell8723?.kind)) else null,  // V5.0.8626 / 8874
            launchPhase8609 = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.features(ts, nowMs).launchPhase } catch (_: Throwable) { null },
            pocket8610 = if (candidate.live) PocketLedger8610.verdict8610(ts, candidate.lane, nowMs) else null, nowMs9325 = nowMs)
            .let { PaperMirror8757.mirror8757(candidate, it, nowMs) }   // V5.0.8757 — owner: live MOONSHOT mirrors the paper book
            .let { awaitBuyDoorProof8703(ts, candidate.live, it, nowMs, candidate.lane) }   // V5.0.8758 — the proof wait runs on the mirror's output
            .let { LiveDiscipline8985.discipline8985(candidate, it, nowMs) }   // V5.0.8985 — the door answers for its live money
            .let { PerTokenRank9144.gate9144(ts, candidate, it, nowMs) }   // V5.0.9144 — each token judged on its own rank
            .let { LaneAuthority8577.rolePerCoin9225(candidate, it, nowMs) }   // V5.0.9225 — a lane's average carries only a coin its own rank puts on top
            .let { MicroCapHolders9138.gate9138(ts, candidate, it, nowMs) }   // V5.0.9138 — a micro-cap buy needs spread holders
            .let { VerdictLedger9455.bindHeldNo9455(ts, candidate, it, nowMs) }   // V5.0.9455 — a later check's held no is answered once, here
            .let { CopyLaunch9844.gate9844(ts, candidate, it, nowMs) }   // V5.0.9844 (R306, R307) — a farm copy or a war follower is refused (before the launch edge, which lifts only learned doors)
            .let { SameLeg9847.gate9847(ts, candidate, it, nowMs) }   // V5.0.9851 (R310) — no buy on a leg past its distribution window, paper and live
            .let { LaunchEdge9275.gate9275(ts, candidate, it, nowMs) }
            .let { d -> // Owner 30 Dec: short, thin, observed launch candidates watch before money is spent.
                if (!candidate.live || !d.admitted || FdgGate8365.shadowOnly8393()) d
                else ShortObservation9884.review(ts, nowMs)?.let { reason ->
                    d.copy(terminal = Terminal8136.REFUSE, reason = reason, specific = true,
                        trace = d.trace + "probation9884=SHORT_EXECUTED_OBSERVATION wouldAdmit=${d.reason}",
                        nativePhaseWitness8528 = false, strategyClockWitness8535 = false)
                } ?: d
            }.also {   // V5.0.9275 — a launch answers for its creator and snipers
            // V5.0.9729 — a remembered answer (same facts, same evidence) is not a new decision: it was recorded when it was made. Every
            // repeat wrote its own JSON row and ran two database reads, for ten lanes a pass; the same refusal in new numbers is written
            // every 30 s, every admission and every change of verdict at once.
            val coinMode = if (FdgGate8365.shadowOnly8393()) "SHADOW" else mode
            if (cached == null && writesVerdict9729(ts.mint, candidate.lane, coinMode, it.terminal, it.reason, nowMs)) {
            val decisionDetail = com.lifecyclebot.engine.cortex.CortexCoinStack9287.describe(ts.mint,coinMode,nowMs).put("terminal",it.terminal.name).put("reason",it.reason)
                .put("basis",it.basis).put("nativeQualified",candidate.nativeQualified8213)
                .put("nativeSetup",candidate.nativeSetup8213).put("candidateVersion",version)
                .put("grade",it.trace.lastOrNull { s -> s.contains("coinGrade9286 grade=") })
            if (it.terminal == Terminal8136.DEFER_DATA) decisionDetail.put("missing", org.json.JSONArray(missingOf8144(it)))
            fun number(k: String, x: Double) { if (x.isFinite()) decisionDetail.put(k,x) }
            candidate.admissionPrice9067?.let { price -> number("price",price.value); decisionDetail.put("priceAt",price.observedAtMs).put("priceSource",price.source) }; number("mcap",ts.lastMcap)
            for ((field, name) in listOf(TokenFacts.Field.LIQUIDITY_USD to "liq", TokenFacts.Field.MCAP_USD to "mcap")) {
                TokenFacts.fact(ts, field)?.takeIf { it.value > 0 && it.value.isFinite() && it.observedAtMs <= nowMs }?.let { fact ->
                    decisionDetail.put(name + "Observed", fact.value).put(name + "At", fact.observedAtMs)
                }
            }
            number("liq",ts.lastLiquidityUsd); ts.lastV3Score?.let { score -> number("v3",score.toDouble()) }
            number("cost",candidate.costPct); number("expectedNet",it.expectedNetPct)
            candidate.edge8537?.let { edge -> number("forecast",edge.predPct) }
            CoinGrades9286.decision(ts.mint,candidate.lane,it.chosenSetup ?: candidate.nativeSetup8213,coinMode,
                nowMs,"DECISION",version.toString(),decisionDetail)
            }
            // A held shadow rehearsal must not publish an ADMIT into live sizing, strategy identity or the runner trace.
            if (!FdgGate8365.shadowOnly8393()) {
                if (it.admitted) PerCoinTruth9256.noteAdmitted9256(ts.mint, nowMs)   // V5.0.9256 — the side every record door is graded against
                if (it.admitted) PerCoinTruth9256.noteLaneAdmitted9274(ts.mint, candidate.lane, nowMs,
                    it.chosenSetup ?: candidate.nativeSetup8213 ?: "UNKNOWN", mode,
                    com.lifecyclebot.engine.SpecialistBrainBridge7542.liquidityContext9467(ts, candidate.lane, nowMs,
                        it.chosenSetup ?: candidate.nativeSetup8213 ?: "UNKNOWN"))   // same current context on both sides of the learned liquidity door
                noteDecision8144(ts.mint, candidate.lane, candidate, it, version, mode, nowMs, evidenceRevision8870, buyerStamp)
                VerdictLedger9455.noteAdmission9455(ts.mint, candidate.lane, it.terminal.name, it.reason, VerdictLedger9455.metricsOf9455(ts, it.costSizeSol), nowMs)   // V5.0.9455 — one verdict per metric
                // V5.0.9231 — a LIVE STRONG coin under $100k is followed to where it stops (measurement only)
                if (mode == "LIVE") try { StrongTrail9231.onAdmission9231(ts.mint, candidate.lane, ts.lastMcap, true, it.terminal.name, it.reason, it.trace.joinToString(" "), nowMs) } catch (_: Throwable) {}
                // V5.0.8535 §P2-01 — the admission's terminal joins the candidate's decision episode with its trace hash.
                try { com.lifecyclebot.engine.DecisionEpisode8535.noteAdmission8535(candidate.lane, ts.mint, version, it.terminal.name, it.reason, it.chosenSetup, it.trace, nowMs,
                    evidence8876 = candidate.marketCell8723?.kind.orEmpty(), mode9302 = mode,
                    expectedNetPct9302 = it.expectedNetPct, costPct9302 = it.costPct,
                    costSizeSol9302 = it.costSizeSol, costMargin9302 = it.costMargin8391,
                    hunterPick9326 = candidate.marketCell8723?.hunterPick,
                    sourceContext9326 = sourceContext9326, scannerContext9326 = scannerContext9326) } catch (_: Throwable) {}   // V5.0.8876 — the evidence funnel
                // V5.0.8948 — a LIVE evidence coin's data wait asks every live proof at once and rides the cycle until decided
                if (mode == "LIVE") try {
                    val evidence9043 = candidate.marketCell8723
                    val launchWait9043 = candidate.launchOpportunity9043?.takeIf { evidence9043?.kind == LaunchSniper8748.KIND_8748 }
                    // V5.0.9727 — repair order P0-08: a coin its own LANE qualified has its missing proofs asked at once too. Only a coin
                    // carrying a group record (market cell) did; every other qualified coin waited for the cycle to come round.
                    val own9727 = evidence9043 == null && specialistQualified8539(candidate)
                    EvidenceWait8948.note9043(ts, evidence9043?.kind ?: if (own9727) EvidenceWait8948.OWN_LANE_9727 else "", it.terminal.name, it.reason, deferCauses8700(it.trace),
                        candidate.lane, launchWait9043?.first ?: evidence9043?.let { e ->
                            EvidenceWait8948.evidenceOpportunity9043(e.kind, e.id, candidate.selectedSetup, candidate.sourceExitAt9043) }
                            ?: if (own9727) EvidenceWait8948.evidenceOpportunity9043(EvidenceWait8948.OWN_LANE_9727, candidate.lane, candidate.selectedSetup, candidate.sourceExitAt9043) else "",
                        nowMs, deadlineMs = launchWait9043?.second,
                        deadlineElapsedMs = candidate.launchFire9043?.takeIf { launchWait9043 != null }?.let { LaunchSniper8748.deadlineElapsed9043(it) })
                } catch (_: Throwable) {}
                // V5.0.8949 — an admitted armed launch-rule fire holds on the rule's own stop once bought
                if (mode == "LIVE") candidate.marketCell8723?.kind?.let { k -> try { LaunchSniper8748.noteAdmission8949(ts.mint, k, it.terminal.name, nowMs) } catch (_: Throwable) {} }
                // V5.0.9069 — and an admitted catch-head pick holds on the stop its record was graded at
                if (mode == "LIVE") candidate.marketCell8723?.kind?.let { k -> try { CatchHead9069.noteAdmission9069(ts.mint, k, it.terminal.name, nowMs) } catch (_: Throwable) {} }
                if (mode == "LIVE") candidate.marketCell8723?.kind?.let { k -> try { LaunchAge9073.noteAdmission9073(ts.mint, k, it.terminal.name, nowMs) } catch (_: Throwable) {} }   // V5.0.9073
                if (mode == "LIVE") try { LaunchSniper8748.noteAdmission9025(ts.mint, it.terminal.name, it.reason, nowMs,
                    candidate.lane, version, candidate.launchOpportunity9043?.first.orEmpty(),
                    detail = LaunchSniper8748.traceDetail9209(it.trace),   // V5.0.9209 — the cause under a fire's first refusal
                    fireDependent = candidate.marketCell8723?.kind == LaunchSniper8748.KIND_8748 ||
                        it.trace.any { t -> t.startsWith(LaneAuthority8577.FIRE_TRACE_9025) }) } catch (_: Throwable) {}   // Launch evidence itself binds the dispatch deadline, even when another branch already admitted.
            }
            // V5.0.8544 — a LIVE meme candidate is also decided the PAPER way for the separate paper book beside live
            // V5.0.8618 — the tuning report files the paper close under what LIVE decided on this same candidate.
            if (mode == "LIVE") try { TuningReport8618.noteLiveVerdict8618(ts.mint, candidate.lane, it.admitted, it.reason, nowMs) } catch (_: Throwable) {}
            // V5.0.9018 — PAPER mode: a candidate the paper decision admits is also decided the LIVE way (same coin, live's
            // inputs), so its paper close can be filed by whether live would have taken it. A what-if: nothing is bought on it.
            if (mode != "LIVE" && it.admitted && !FdgGate8365.shadowOnly8393()) try {
                val built9018 = candidateFor8136(ts, laneRaw, nowMs, sizeForQuote8223, liveOverride9018 = true)
                val live9018 = withCryptoNative8871((if (prior8223 != null) built9018.copy(genericScore = prior8223.score, genericFloor = prior8223.floor) else built9018)
                    .copy(candidateVersion = version, live = true), cryptoNative8871, nowMs)
                val whatIf9018 = decide8136(live9018, recordDoor9256(live9018, nowMs))   // superseded by V5.0.9256 — was ::verifiedRecordDoor8650
                PaperCorrespondence9018.noteAdmission9018(ts.mint, candidate.lane, whatIf9018.admitted, whatIf9018.reason,
                    AgeProof9001.ageOf9004(ts, nowMs), it.chosenSetup ?: candidate.selectedSetup, nowMs, version)
            } catch (_: Throwable) {}
            // V5.0.8725 — a coin in its lane's paying cell is filed by what the live buy door says of it (measured, never bought on).
            if (mode == "LIVE" && candidate.marketCell8723 != null && !FdgGate8365.shadowOnly8393()) LpStateRecord8725.note8725(ts, nowMs)
            if (mode == "LIVE" && candidate.marketCell8723 != null && !FdgGate8365.shadowOnly8393()) LpStateRecord8725.noteAdmission8732(it.terminal.name, it.reason, it.trace)
            // V5.0.8874 — and a coin that carried the agreement pocket is counted by what the admission decided of it
            if (mode == "LIVE" && candidate.marketCell8723?.kind == AgreementPocket8874.KIND_8874 && !FdgGate8365.shadowOnly8393()) AgreementPocket8874.noteAdmission8874(it.terminal.name, it.reason)
            if (mode == "LIVE" && candidate.marketCell8723?.kind == ReadyPocket9161.KIND_9161 && !FdgGate8365.shadowOnly8393()) ReadyPocket9161.noteAdmission9161(it.terminal.name, it.reason)   // V5.0.9161
            try { SurvivorFollow9582.noteAdmission(ts.mint, candidate.lane, it.admitted, it.reason, nowMs) } catch (_: Throwable) {}   // V5.0.9582 — record only
            // V5.0.9727 — a coin its own chart refused is judged again on the trade that turns it green (ChartTurn9727)
            if (mode == "LIVE" && !FdgGate8365.shadowOnly8393()) try {
                if (it.admitted) ChartTurn9727.admitted(ts.mint) else ChartTurn9727.refused(ts.mint, it.reason, nowMs)
                if (it.terminal == Terminal8136.REFUSE && !it.specific && !ts.position.isOpen &&
                    cryptoNative8871 == null && !laneKey8223.startsWith("CRYPTO_") &&
                    it.reason == "GENERIC_SCORE_FLOOR_8136") ChartTurn9727.requestRecheck(ts.mint, it.reason, nowMs)
            } catch (_: Throwable) {}
            noteLiveLife9746(mode, ts.mint, candidate.lane, it, nowMs)
            // V5.0.9214 — in either mode (was LIVE only): a paper position exits by the style a live one would
            if (it.admitted) com.lifecyclebot.engine.ExitStyle9175.noteAdmit9175(ts.mint, candidate.lane, candidate.edge8537?.predPct ?: Double.NaN, nowMs)   // V5.0.9175
            if (mode == "LIVE" && !FdgGate8365.shadowOnly8393()) try { MemePaperTrader8544.consider8544(ts, candidate, nowMs) } catch (_: Throwable) {}
            if (memos8153.size > 4_000) memos8153.trim { nowMs - it.atMs > MEMO_MS_8153 }
            rememberMemo8870(key, identity, it, nowMs, evidenceRevision8870, buyerStamp)
            if (cryptoNative8871 == null && it.terminal == Terminal8136.REFUSE && it.reason != CoinLife9603.PENDING_9603 && it.reason != ShortObservation9884.REASON) refusals9729.get()!!.keep(ts, ask9729, it, nowMs)
        }
    } catch (_: Throwable) { null }

    /** Everything a lane's answer on a coin was asked with. */
    private data class Ask9729(val history: Long, val lane: String, val mode: String, val version: Long, val evidence: Long, val inputs: Long, val buyerStamp: Long,
                               val size: Double, val score: Double, val floor: Double)

    /**
     * V5.0.9729 — one pass asks a lane's admission in the election, at the final gate and again in the plan. A refusal given within the last
     * second, asked again on the same inputs, evidence, size and prior, is that refusal: the whole record was rebuilt only to be found
     * equal to the one kept. Refusals only: an admission or a wait for data is always read again.
     */
    private class Refusals9729 {
        private var coin: TokenState? = null
        private val held = HashMap<Ask9729, Pair<Long, Decision8136>>()
        fun of(ts: TokenState, ask: Ask9729, nowMs: Long): Decision8136? =
            if (coin !== ts || ask.inputs == 0L) null else held[ask]?.takeIf { nowMs - it.first in 0L..REFUSAL_STANDS_MS_9729 }?.second
        fun keep(ts: TokenState, ask: Ask9729, d: Decision8136, nowMs: Long) {
            if (coin !== ts || held.size >= 64) { held.clear(); coin = ts }
            if (ask.inputs != 0L) held[ask] = nowMs to d
        }
    }
    private const val REFUSAL_STANDS_MS_9729 = 1_000L
    private val refusals9729 = ThreadLocal.withInitial { Refusals9729() }

    /** When a lane's verdict on a coin was last written to the grade record, by the verdict's own words (numbers aside). */
    private const val WRITTEN_SLOTS_9729 = 16_384
    private val written9729 = NativeLongs9729(2 * WRITTEN_SLOTS_9729)
    private const val SAME_VERDICT_MS_9729 = 30_000L
    /** Is this verdict new to the record? An admission always is; a repeat of the same refusal or wait is written every 30 s. */
    internal fun writesVerdict9729(mint: String, lane: String, mode: String, terminal: Terminal8136, reason: String, nowMs: Long): Boolean {
        val key = HashedKeys9218.hash9218(mint, lane, mode)
        val slot = 2 * ((key xor (key ushr 32)).toInt() and (WRITTEN_SLOTS_9729 - 1))
        val admit = terminal == Terminal8136.ADMIT
        // Include the terminal as a separate field. An admission must also end the previous
        // refusal/wait streak, even when the next non-admission repeats its exact rule.
        val said = if (admit) 0L else HashedKeys9218.mix9218(HashedKeys9218.mix9218(key, terminal.name),
            com.lifecyclebot.engine.DecisionReasons8031.rule8031(reason))
        // NativeLongs9729 requires owner synchronization. Publish the identity and clock together.
        synchronized(written9729) {
            val at = written9729[slot + 1]
            if (!admit && at != Long.MIN_VALUE && written9729[slot] == said &&
                nowMs - at in 0L until SAME_VERDICT_MS_9729) return false
            written9729[slot] = said
            written9729[slot + 1] = if (admit) Long.MIN_VALUE else nowMs
        }
        return true
    }

    /** An actual classic signal supplies only its native qualification and the floors it already passed.
     * Current costs, expected move, price, safety, loss records and live edge remain the ordinary admission's inputs.
     * This prior is never written to snapshotPriors8223, so an expired READY cannot leave permission behind.
     */
    internal fun withCryptoNative8871(c: Candidate8136,
                                     q: com.lifecyclebot.perps.CryptoNativeSignal8871.Qualification?,
                                     nowMs: Long): Candidate8136 {
        if (q == null || !c.lane.startsWith("CRYPTO_") ||
            !com.lifecyclebot.perps.CryptoNativeSignal8871.applies(q, c.mint, c.candidateVersion, nowMs)) return c
        return c.copy(nativeQualified8213 = true, nativeSetup8213 = q.witness.strategy,
            genericScore = q.witness.score.toDouble(), genericFloor = q.witness.scoreFloor.toDouble())
    }

    /**
     * Pure (V5.0.8418): the number NetEdge8030.expectedGrossFor8153 gives for [m] — NaN while it waits (a sparse or falling
     * move that would not clear [margin] x [costPct] at the candidate's own quoted size), else its expected gross.
     */
    internal fun grossOf8418(m: StrategyMove8153.Move8153?, costPct: Double, margin: Double): Double =
        if (m == null || StrategyMove8153.needsDefer8153(m, costPct, margin)) Double.NaN else m.expectedGrossPct

    /** V5.0.8325 — the lane's own graded label pond (executable-net, Cortex7885.lanePond8325) as an admission record; null without one. */
    private fun laneLabel8325(lane: String): Evidence8136? = try {
        com.lifecyclebot.engine.cortex.Cortex7885.lanePond8325(lane)?.takeIf { it.n > 0 && it.mean.isFinite() }?.let { p ->
            Evidence8136("LANE", lane, p.n, p.mean, if (p.se.isFinite()) p.se else Double.POSITIVE_INFINITY)
        }
    } catch (_: Throwable) { null }

    /** Builds the candidate record from the playbook, forward labels, net-edge cost model and safety report. */
    internal fun candidateFor8136(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis(), proposedSizeSol: Double = Double.NaN,
                                  liveOverride9018: Boolean? = null): Candidate8136 {
        val lane = CanonicalLaneIdentity6506.canonical(laneRaw).uppercase().ifBlank { laneRaw.trim().uppercase() }
        // V5.0.8290 — LIVE: the lane's realised shortfall (LiveAdmissionProof8290) travels on the record as liveShortfall8290.
        // V5.0.8316 — the records below are built RAW; Candidate8136's shifted twins (setupsProof8290 ...) carry the shortfall
        //    to the support tests only. 8290 shifted them here, so the loss tests read manufactured losses (SETUP_RECORD_LOSING 407).
        // V5.0.9018 — a PAPER-mode what-if builds the same candidate with LIVE's inputs (PaperCorrespondence9018)
        val live8290 = liveOverride9018 ?: FdgGate8365.paperContext8393()?.not() ?: (try { !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false })
        // Stage publishes this mint's life peak. Chart must see it on this very pass.
        val memeLane = com.lifecyclebot.engine.TokenMetricStageRouter.memeEntry8506(lane, ts.mint)
        val entry = if (memeLane) com.lifecyclebot.engine.TokenMetricStageRouter.entryRead8506(ts, lane, nowMs) else null
        val fit = entry?.first ?: try { com.lifecyclebot.engine.TokenMetricStageRouter.laneFit(ts, lane) } catch (_: Throwable) { null }
        // V5.0.9607, V5.0.9609 — the coin's own chart read for a LIVE candidate, from its trade history (read once here, kept for the buy leg's row).
        val chart9607 = if (live8290) (try { ChartDirection9607.liveWait9607(ts, lane, nowMs) } catch (_: Throwable) { null }) else null
        val extra8290 = if (live8290) (try { LiveAdmissionProof8290.laneExtra8290(lane, nowMs) } catch (_: Throwable) { 0.0 }) else 0.0
        val nativeOpinion8213 = try {
            com.lifecyclebot.engine.SpecialistBrainBridge7542.cachedSnapshot7650(ts.mint, nowMs)
                ?.takeIf { it.mint == ts.mint }?.opinions?.get(lane)
                ?.takeIf { it.eligible && it.authoritative &&
                    com.lifecyclebot.engine.LaneExecutionCoordinator.laneCanOwnExecution6910(lane) }
        } catch (_: Throwable) { null }
        val pb = com.lifecyclebot.engine.cortex.LanePlaybook7907
        // V5.0.8153 — the strategy is ranked fresh over every fired setup (StrategyRank8153), not read back from the
        //    identity this record itself holds; its choice is then that identity for every later reader.
        // V5.0.8535 §P1-01 / §P1-03 / §P1-13 — a fire's AUTHORITY (SetupAuthority8535): a token-quality condition, a fire on
        //    partial evidence or a near-high read with no fresh breakout witness is graded, never the executable strategy or a
        //    fired option; the candidate then takes the generic path like a coin with no fired setup.
        val features8535 = try { pb.features(ts, nowMs).also { frame ->
            // This one lane-scoped feature is normally added by classify8084. Revalidation must
            // read the same current miner evidence, rather than treating its default false as a fact.
            frame.specialistEdge7978 = try { SpecialistMiner7972.peek7978(ts, lane, nowMs) } catch (_: Throwable) { false }
        } } catch (_: Throwable) { null }
        val liveMeme = live8290 && com.lifecyclebot.engine.MemeEntrySetups.applies(ts.mint, lane)
        val pick8153 = try {
            if (liveMeme) pb.liveMemePick9881(ts, lane, nowMs, features8535)
            else pb.strategyPick8153(ts, lane, nowMs, features8535)
        } catch (_: Throwable) { null }
        // V5.0.8260 — the forming runner on an unlearned book is the runner lanes' own qualification.
        val runnerForming8260 = if (lane.uppercase() in RUNNER_LANES_8260) try {
            com.lifecyclebot.engine.RunnerGrab7967.formingNative8260(ts, nowMs)
        } catch (_: Throwable) { null } else null
        // Never share answers across tokens, lanes, attempts or feature snapshots.
        // Record both dissent and support so re-reading a selected/fired/native ID
        // in this same decision cannot call the underlying predicate again.
        val answers8535 = HashMap<String, Boolean>(8)
        fun triggered8535(id: String): Boolean = answers8535.getOrPut(id) {
            (id != RUNNER_FORMING_8260 || id == runnerForming8260) &&
                (id != ChartDirection9607.GREEN_SETUP_9608 || nativeOpinion8213?.firedSetup8535 == id) &&
                (com.lifecyclebot.engine.cortex.SetupAuthority8535.executable8535(id, features8535) ||
                    (liveMeme && com.lifecyclebot.engine.MemeEntrySetups.confirmedStructure(id, pick8153))) &&
                pb.namedSetupFires9325(lane, id, features8535) != false
        }
        // Do not let an aggregate-only alternative replace the current lane event in decide8136.
        val options8153 = if (liveMeme) emptyList() else try { pb.strategyOptions8153(ts, lane, nowMs).filter { triggered8535(it.id) } } catch (_: Throwable) { emptyList() }
        val selectedRaw8535 = pick8153?.id
        val selected = selectedRaw8535?.takeIf { triggered8535(it) }
        if (selectedRaw8535 != null && selected == null) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SETUP_AUTHORITY_NOT_EXECUTABLE_8535_" +
                com.lifecyclebot.engine.cortex.SetupAuthority8535.authorityOf8535(selectedRaw8535, features8535).name + "_$lane")
        } catch (_: Throwable) {}
        // V5.0.8217 — the lane's native qualification must not depend on one per-mint snapshot surviving in the cache.
        // A live QUALIFIED/READY entry in that lane's own candidate book (its hunter+brain qualified THIS mint) is the
        // same native verdict; its setup is the lane's own fired pick. Nothing is qualified that the lane did not qualify.
        val nativeOpinionId8650 = nativeOpinion8213
            ?.let { com.lifecyclebot.engine.SpecialistBrainBridge7542.nativeSetupIdentity8535(it) }
            ?.takeIf { it.isNotBlank() && !it.equals("NONE", true) && triggered8535(it) }
        // An authoritative opinion whose identity was actually rejected by SetupAuthority8535
        // cannot mask a separate fresh READY verdict from this same lane's book.
        val nativeBook8217 = if (nativeOpinionId8650 != null) null else try {
            // V5.0.8270 — only the lane's authoritative READY verdict is native readiness; a QUALIFIED observation is
            // wider watching, not executable readiness. Stale readiness (older than NATIVE_READY_FRESH_MS_8270) does
            // not outlive a fresher refusal: the book rewrites the entry on refusal, so a fresh READY is the proof.
            com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.entry(lane, ts.mint)?.takeIf {
                it.state == com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.State.READY &&
                    nowMs - it.updatedAtMs in 0L..NATIVE_READY_FRESH_MS_8270 &&
                    com.lifecyclebot.engine.LaneExecutionCoordinator.laneCanOwnExecution6910(lane)
            }
        } catch (_: Throwable) { null }
        // V5.0.8221 §P0a — preserve native qualification when the playbook has no selected setup. Pre-8221 this field
        // required BOTH nativeBook8217 != null AND pick8153.id != null. A QUALIFIED/READY candidate-book entry with
        // no playbook pick (optional data gap) therefore lost its native qualification and could be deferred before
        // intent. Operator 8220 forensic: MOONSHOT 4832 native approvals, 0 live buys — exactly this failure mode.
        // Fix: when the book is QUALIFIED/READY, treat the lane's own hunter+brain verdict as native qualification
        // using a NATIVE_BOOK sentinel when no playbook id is available. The lane still owns the strategy identity;
        // nothing bypasses safety, rug, FDG or sizing downstream.
        // V5.0.8270 — no invented NATIVE_BOOK sentinel: the setup identity is the playbook pick, else the lane's own
        // READY verdict reason (its actual native setup text); a READY entry with neither names nothing and is not
        // native qualification.
        // A rejected raw playbook pick must not hide an independently
        // executable READY event or runner on this same mint and lane.
        val pickedSetup9874 = selected
        val nativeSetupBook8217 = when {
            nativeBook8217 == null -> null
            pickedSetup9874 != null && pickedSetup9874.isNotBlank() && !pickedSetup9874.equals("NONE", true) -> pickedSetup9874
            com.lifecyclebot.engine.cortex.SetupAuthority8535.namedEvent(nativeBook8217.reason) ->
                "${com.lifecyclebot.engine.cortex.SetupAuthority8535.NATIVE_READY_PREFIX_8727}${nativeBook8217.reason.take(40)}"
                    .takeIf { triggered8535(it) }
            else -> null
        }
        val nativeIdentity8650 = (nativeOpinionId8650 ?: nativeSetupBook8217 ?: runnerForming8260)
            ?.takeIf { it.isNotBlank() && !it.equals("NONE", true) && triggered8535(it) }
        // 9873 LIVE: 878 no-turn asks, zero reserved buying turns despite qualified candidates.
        // This is the current mint and lane's own qualification, not a forecast or paper rehearsal.
        ChartDirection9607.prioritizeFlowRead9874(ts.mint, chart9607,
            live8290 && liveOverride9018 == null, nativeIdentity8650 != null)
        if (nativeSetupBook8217 != null) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ADMISSION_NATIVE_FROM_BOOK_8217_$lane")
            if (nativeSetupBook8217.startsWith(com.lifecyclebot.engine.cortex.SetupAuthority8535.NATIVE_READY_PREFIX_8727)) com.lifecyclebot.engine.PipelineHealthCollector
                .labelInc("ADMISSION_NATIVE_READY_VERDICT_SETUP_8270_$lane")
        } catch (_: Throwable) {}
        val setups: List<Evidence8136> = if (liveMeme) emptyList() else try {
            pb.firedSetupRecords8136(ts, lane, nowMs).filter { triggered8535(it.first) }.map { (id, r) ->
                Evidence8136(KIND_SETUP, id, r[0].toInt(), r[1], r[2], r[3], suspect8290 = r.getOrNull(4) == 1.0)   // raw (8316)
            }
        } catch (_: Throwable) { emptyList() }
        val band8153 = try { pb.timingBandOf8094(ts) } catch (_: Throwable) { pb.TIMING_UNKNOWN_8094 }
        val setupTimings = options8153.filter { it.timingN > 0 }.associate { o ->
            o.id to Evidence8136(KIND_TIMING, "${o.id}@$band8153", o.timingN, o.timingMeanPct, o.timingSePct)   // raw (8316)
        }
        val cellStat = if (liveMeme) null else try { ForwardReturnLabeler7731.cellStatFor(ts, lane, nowMs) } catch (_: Throwable) { null }
        // A cell whose observations mostly lost their mark is not a measurement of its coins (LiveEdgeGate7877.mostlyUnpriced8022).
        val cell = cellStat?.takeIf { it.resolvedShare >= LiveEdgeGate7877.MIN_RESOLVED_SHARE_7944 }
            ?.let { Evidence8136(KIND_CELL, it.key.take(40), it.n60, it.meanNet60Pct, it.stderr60Pct, it.runnerRate60, suspect8290 = it.outlierSuspect8185) }   // raw (8316)
        // V5.0.8153 — the timing record of the strategy selected here (not of whatever selectedSetup8094 held).
        val timing = selected?.let(setupTimings::get)
        val stageRecord = if (liveMeme) null else try {
            if (fit == null) null else ForwardReturnLabeler7731.stageStatFor7928(fit.lane, fit.stage.name)
                ?.let { st -> Evidence8136(KIND_STAGE, fit.stage.name, st.n60, st.meanNet60Pct, st.stderr60Pct, st.runnerRate60, lateN = st.n240, lateMeanPct = if (st.n240 > 0) st.meanNet240Pct else Double.NaN) }
        } catch (_: Throwable) { null }
        // V5.0.8169 — the same cell and stage, booked since the grading epoch: the only records a loss pattern refuses on.
        val cellLoss8169 = if (liveMeme) null else try {
            // V5.0.8290 — LIVE reads the post-epoch cell executable (the 8187 lane offset, as cellStatFor does): it is the live
            //    POSITIVE cell record too (liveCell8210), not only the loss record. V5.0.8316 — the shortfall is read on its
            //    shifted twin (cellLossProof8290) at the support test only; the loss test reads this raw record.
            ForwardReturnLabeler7731.freshCellStatFor8169(ts, lane, nowMs)
                ?.let { if (live8290) ForwardReturnLabeler7731.executable8187(it, lane) ?: it else it }
                ?.let { Evidence8136(KIND_CELL, it.key.take(40), it.n60, it.meanNet60Pct, it.stderr60Pct, it.runnerRate60, suspect8290 = it.outlierSuspect8185) }
        } catch (_: Throwable) { null }
        val stageLoss8169 = if (liveMeme) null else try {
            if (fit == null) null else ForwardReturnLabeler7731.freshStageStatFor8169(fit.lane, fit.stage.name)
                ?.let { st -> Evidence8136(KIND_STAGE, fit.stage.name, st.n60, st.meanNet60Pct, st.stderr60Pct, st.runnerRate60, lateN = st.n240, lateMeanPct = if (st.n240 > 0) st.meanNet240Pct else Double.NaN) }
        } catch (_: Throwable) { null }
        // V5.0.8153 — unread depth is UNKNOWN, never LOW: the launch probe is costed without impact nobody measured.
        val launch = try {
            FreshLaunchSelector7737.launchRead7742(ts, FieldManual7715.allInCostPct8350(StrategyMove8153.probeSizeUsd8153(ts.lastLiquidityUsd), ts.lastLiquidityUsd, ts.mint), nowMs)
        } catch (_: Throwable) { null }
        val costRec8209 = try { NetEdge8030.entryCost8209(ts, lane, proposedSizeSol) } catch (_: Throwable) { null }
        val cost8153 = costRec8209?.costPct ?: Double.NaN
        // V5.0.8418 — the selected setup's move read once: its number, and why it has none (moveWait8418).
        val move8418 = try { NetEdge8030.expectedMove8418(ts, lane, selected ?: nativeIdentity8650, cost8153) } catch (_: Throwable) { null }
        val margin8418 = NetEdge8030.margin8391(lane, costRec8209?.sizeSol ?: Double.NaN, cost8153)
        val setupGross9885 = run {
            val effectiveMove9682 = if (move8418 != null && move8418.basis == "MANDATE" &&
                move8418.uncutGrossPct.isFinite() && move8418.uncutGrossPct > move8418.expectedGrossPct
            ) {
                val laneGraded9682 = LaneGrade9077.DESIGNS_9077.containsKey(lane)
                val proof9682 = if (!laneGraded9682) SpentMove9526.Proof9527.LANE_NOT_GRADED
                else PerCoinTruth9256.bindingState9527(SpentMove9526.DOOR_9526, ts.mint, lane, nowMs, selected ?: nativeIdentity8650)
                if (!proof9682.binds) move8418.copy(expectedGrossPct = move8418.uncutGrossPct) else move8418
            } else move8418
            grossOf8418(effectiveMove9682, cost8153, margin8418)
        }
        val curveActive8153 = try { CurveReserves7951.realSolIfActive8046(ts.mint, nowMs) != null } catch (_: Throwable) { false }
        // V5.0.8170: a live DexScreener pair or sweep already priced the actual
        // liquidity, but the token-local scalar hadn't received the ordinary poll.
        // Use the same dated source the setup resolver reads to avoid needless
        // DATA_INCOMPLETE; the on-chain pool/route hard gates remain later.
        val observedLiq8170 = try {
            SetupFeatureResolver8169.observedLiquidity8170(ts.mint,
                try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts)?.ageMin ?: Double.NaN } catch (_: Throwable) { Double.NaN },
                nowMs)
        } catch (_: Throwable) { null }
        val liquidityMissing8153 = !curveActive8153 &&
            StrategyMove8153.liquidityRead8153(ts.lastLiquidityUsd) == "UNKNOWN" &&
            observedLiq8170 == null
        val safety = if (ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK)
            "HARD_BLOCK:${ts.safety.hardBlockReasons.firstOrNull().orEmpty().take(40)}"
            // V5.0.8684 — LIVE: the buy door's confirmed top-holder block refuses here, before FDG / ticket / lease are spent.
            else if (try { !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false })
                (try { com.lifecyclebot.engine.PreTradeHardGate.holderBlock8684(ts, nowMs) } catch (_: Throwable) { null })
            else null
        val canonicalPrice = CanonicalPriceMarkRegistry6522.getFresh6734(
            ts.mint, CanonicalMarkPurpose6570.EXECUTABLE_ENTRY_QUOTE, nowMs)
        FirePrice9217.refreshFromTape9223(ts, nowMs)   // V5.0.9223 — a pump.fun coin's newer tape print first
        val inputPrice9067 = ts.lastPrice
        val inputTime9067 = ts.lastPriceUpdate
        // V5.0.9159 — the price read now is dated by its own time even when it was seen after this cycle's clock (0 s old).
        val observedAt = com.lifecyclebot.engine.ObservedPriceIdentity8871.observedAtLiveRead9159(
            com.lifecyclebot.engine.ObservedPriceIdentity8871.Observation(ts.mint, inputPrice9067, inputTime9067),
            nowMs,
            canonicalPrice?.takeIf { it.priceUnits7424 == "USD_PER_TOKEN" }?.let {
                com.lifecyclebot.engine.ObservedPriceIdentity8871.Observation(
                    it.canonicalAssetId7424, it.priceUsd.value.toDouble(), it.timestampMs)
            })
        val priceAge = PriceAge8549.ageCounted9019(observedAt, nowMs)   // V5.0.9019 — never negative: seen after the clock was read = 0
        val lifecycle8283 = try { pb.lifecycleSplit8283(ts, lane, nowMs) } catch (_: Throwable) { null }
        // V5.0.8324 — a runner lane's loss tests read its tail pond (the Cortex grade book: hold-window objective, raw while plausible).
        val pond8324 = if (com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane))
            (try { com.lifecyclebot.engine.cortex.Cortex7885.tailPond8324(lane) } catch (_: Throwable) { null }) else null
        // V5.0.8874 — the edge model's verdict is read once: the candidate carries it, and the agreement pocket reads its forecast.
        val edge8874 = EdgeModel8537.verdict(ts, lane, cost8153, nowMs)
        LanePocket8934.noteHuntDecision8961(ts, lane, fit?.stage?.name.orEmpty(), edge8874?.predPct, nowMs, selected.orEmpty())
        val launchFire9043 = if (live8290) LaunchSniper8748.capturedFire9043(ts.mint, nowMs) else null
        var sheetReadSucceeded8323 = false
        val sheetNeutralOrigins8323 = HashMap<String, NeutralOrigin8323>()
        val safetyRefusal8323: String?
        // V5.0.10018 — a pullback setup is exempt from the chart wait (not from the 60 s extension cap) on a positive 5 min trend and >= 50 % buys in the last 8 prints.
        val chartWait10018 = try { ChartDirection9607.effectiveWait10018(chart9607, selected, ts.mint) } catch (_: Throwable) { chart9607?.wait }
        return Candidate8136(
            mint = ts.mint,
            lane = lane,
            launchFire9043 = launchFire9043, launchSnapshotCaptured9043 = true, sourceExitAt9043 = ts.lastExitTs,
            selectedSetup = selected,
            // V5.0.9825 (R282) — the meme families that fired on this coin's own tape in the last two minutes are its setups
            //    too (MemeStrategies8546.firedNow9824): they opened paper positions and never reached a live buy.
            // V5.0.9892 (R920) — every setup of the lane's menu that fired and is executable on THIS coin's own frame, in paper
            //    and live alike, as in 5.0.9793. 9881 cut a live meme coin's set to its one menu pick and its native name, so the
            //    NO_SETUP check could refuse a coin a setup had fired on (613w3AVZ, HIGHER_LOW_PULLBACK at stage NO_SETUP, +33.5 %).
            //    The live pick itself stays 9881's lane menu order: no pooled ranking picks a live setup.
            firedSetups8528 = (try { pb.matchedSetups8083(ts, lane, nowMs).filter(::triggered8535).toSet() } catch (_: Throwable) { emptySet() }) +
                (if (liveMeme) setOfNotNull(selected, nativeIdentity8650) else emptySet()) +
                (try { MemeStrategies8546.firedNow9824(ts.mint, nowMs) } catch (_: Throwable) { emptySet() }),
            edgeDecisionAt9470 = nowMs,
            edge8537 = edge8874,  // V5.0.8537 (read once above, V5.0.8874)
            liveEdge8114 = if (live8290) LiveEdgeGate7877.edge8114Live8538(ts, lane, nowMs) else null,  // V5.0.8538
            // V5.0.8748 — a coin the armed launch sniper fired on carries the replay rule's record as its market evidence
            // V5.0.8756 — then the graded smart-money signal (a proven wallet's / two converging wallets' buy, armed on its test record)
            marketCell8723 = selectMarketEvidence8961(sequence {
                // V5.0.9230 — a runner-hunter pick inside its window is the most specific record a launch can carry
                yield(try { if (RunnerHunter9230.earnedFire9727(ts.mint, nowMs)) RunnerHunter9230.evidence9230(ts.mint, nowMs) else null } catch (_: Throwable) { null })
                // V5.0.9569 — the deep pool, graded per token on the owner's 12-16 Dec dataset (58 % reach +25 %, 6 % lose 25 %)
                yield(try { DeepPool9569.evidence9569(ts, lane, nowMs) } catch (_: Throwable) { null })
                // V5.0.9589 — an early re-look (1.25-3x in 15 min) whose own top-holder share and pool match, graded per token
                yield(try { EarlyReLook9589.evidence9589(ts, lane, nowMs) } catch (_: Throwable) { null })
                // V5.0.9177 — the measured READY pocket is read first: a carried coin is judged on the record the hour measured
                if (nativeOpinionId8650 != null || nativeSetupBook8217 != null) yield(ReadyPocket9161.evidence9161(ts, lane, edge8874?.predPct, nowMs))   // V5.0.9161 — the READY pocket's proven lane record
                yield(marketPocket9336(lane, ts.lastMcap, PayingCell8723.evidence8723(ts, lane, nowMs)))
                yield(LaunchSniper8748.evidence8748(ts.mint, nowMs, launchFire9043))
                yield(ManualRead8806.evidence8806(ts.mint, nowMs))
                yield(com.lifecyclebot.engine.chart.ColourShape8807.evidence8807(ts.mint, nowMs))
                yield(SmartMoney8756.evidence8756(ts.mint, nowMs))
                yield(RunnerModel8861.evidence8861(ts.mint, nowMs))
                yield(try { CatchHead9069.evidence9069(ts, lane, cost8153, nowMs) } catch (_: Throwable) { null })   // V5.0.9069 — the catch head's first flagged read
                yield(try { LaunchAge9073.evidence9073(ts.mint, nowMs) } catch (_: Throwable) { null })   // V5.0.9073 — the launch-age head's fire
                yield(BaseBreakout8995.evidence8995(ts.mint, nowMs))   // V5.0.8995 — an armed base breakout past the first hour
                yield(try { com.lifecyclebot.engine.lab.StrategyLab8755.evidence8755(ts, lane, nowMs) } catch (_: Throwable) { null })
                // V5.0.9955 (R955) — owner, 23 Dec: "stop fucking grading and building any code on aggregate fucking data!!!!!! this is a hard fucking rule"; 31 Dec: "9793 and 9771 ... I want whats here now but the good behaviour and trading found", "you need to fix the code". The agreement, base and lane pockets (8874, 8904, 8934) were pooled cohort records over other coins'
                //    hours; they carry no buy (5.0.9793's buys carried none of them: marketCell8723 named a pocket once in its 28 Dec
                //    report and admitted nothing on it) and are no longer read at all (R955).
                yield(LlmBands8875.evidence8875(ts, lane, nowMs))
            }, extra8290, cost8153),
            repeatReady9176 = if (live8290 && (nativeOpinionId8650 != null || nativeSetupBook8217 != null))
                RepeatReady9176.liveCheck9176(ts.mint, lane, edge8874?.predPct, nowMs, selected ?: nativeIdentity8650)?.takeIf {
                    RepeatReady9176.comparableLoss(ts, lane, selected ?: nativeIdentity8650, nowMs)
                } else null,   // V5.0.9176
            regimeCold8546 = live8290 && MemePaperTrader8544.memeLane8544(lane) &&
                (try { MemeRegime8546.regime8546(nowMs) == MemeRegime8546.Regime8546.COLD } catch (_: Throwable) { false }),
            regime = try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name } catch (_: Throwable) { "" },
            stage = fit?.stage?.name.orEmpty(),
            entryWait8506 = entry?.second,
            // V5.0.9862 (R403): a coin past its peak that built a new base with its own buyers arriving is a new leg, not a spent life
            pastPeak9603 = if (fit != null && fit.stage == com.lifecyclebot.engine.TokenMetricStageRouter.Stage.PAST_PEAK && !fit.allowed &&
                !(try { SameLeg9847.newLegNow9862(ts, nowMs) } catch (_: Throwable) { false }))
                (try { CoinLife9603.position9603(ts.mint, nowMs).compact } catch (_: Throwable) { "unread" }) else null,
            lifePending9603 = live8290 && fit != null && fit.stage != com.lifecyclebot.engine.TokenMetricStageRouter.Stage.PAST_PEAK &&
                (try { CoinLife9603.pending9603(ts.mint, CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, nowMs) ?: Double.NaN, nowMs) } catch (_: Throwable) { false }),
            freshTopFading9606 = if (live8290 && !lane.equals("DIP_HUNTER", ignoreCase = true))
                (try { CoinLife9603.fading9606(ts.mint, nowMs) } catch (_: Throwable) { null }) else null,   // V5.0.9606
            flatHour9724 = if (live8290) (try { CoinLife9603.flatHour9724(ts.mint, nowMs) } catch (_: Throwable) { null }) else null,   // V5.0.9724
            chartWait9607 = chartWait10018,
            answersFlow9746 = live8290 && chartWait10018 == null && (entry?.second == "FLOW_UNOBSERVED" || entry?.second == "STAGE_UNRESOLVED") &&
                (try { LiveEdgeGate7877.answersFlow9746(ts, lane, nowMs) } catch (_: Throwable) { false }),
            capUsd9612 = ts.lastMcap,   // V5.0.9612
            liqUsd9612 = try { LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { ts.lastLiquidityUsd },   // V5.0.9612
            chartRead9607 = chart9607?.compact.orEmpty(),   // Bind the exact observation used above, even across same-mint interleavings.
            highVelocityTape8520 = try { com.lifecyclebot.engine.RunTape8293.freshHighVelocity8520(ts.mint, nowMs) } catch (_: Throwable) { false },
            priceAgeMs = priceAge,
            admissionPrice9067 = TokenFacts.priceFact(ts)?.takeIf {
                live8290 && it.rank == TokenFacts.Rank.CHAIN && it.value == inputPrice9067 &&
                    it.observedAtMs == inputTime9067 && inputTime9067 > 0L && PriceAge8549.ageMs9019(inputTime9067, nowMs) in 0L..5_000L   // V5.0.9159 — a chain read landed after the clock is 0 s old
            },
            // V5.0.8283 — the lifecycle split (dataIncomplete8136's binding inputs; the too-young history recorded apart).
            missingInputs = resolvedMissingInputs(
                lifecycle8283?.binding.orEmpty(),
                liquidityObserved = curveActive8153 || observedLiq8170 != null) +
                (if (liquidityMissing8153) listOf("liquidity:UNKNOWN") else emptyList()),
            historyUnavailable8283 = lifecycle8283?.unavailable.orEmpty(),
            // V5.0.8153 — the selected strategy's expected executable move (NetEdge8030.executableMove8153), as the gate judges it.
            // V5.0.9682 — shadow-only MANDATE_MOVE_SPENT_9526 (proof.binds == false) must not alter admission economics.
            expectedGrossPct = setupGross9885,
            uncutGross9612 = move8418?.uncutGrossPct ?: Double.NaN,   // V5.0.9612
            moveWait8418 = NetEdge8030.moveWait8418(move8418, cost8153, margin8418),
            fallingHourProof8418 = if (NetEdge8030.moveWait8418(move8418, cost8153, margin8418) == NetEdge8030.MOVE_WAIT_FALLING_8418)
                (try { FallingHourCohort8418.evidence8418(lane) } catch (_: Throwable) { null }) else null,
            costPct = cost8153,
            costMargin8391 = margin8418,
            costSizeSol = costRec8209?.sizeSol ?: Double.NaN,
            costBreakdown = costRec8209?.breakdown.orEmpty(),
            downsidePct = try { com.lifecyclebot.engine.cortex.StopAuthority7887.laneStopMag8029(lane) } catch (_: Throwable) { Double.NaN },
            expectedGrossBySetup = (options8153.map { it.id } + listOfNotNull(selected, nativeIdentity8650)).distinct().associateWith { setup ->
                if (setup == (selected ?: nativeIdentity8650)) setupGross9885
                else try { NetEdge8030.expectedGrossFor8153(ts, lane, setup, cost8153, costRec8209?.sizeSol ?: Double.NaN) } catch (_: Throwable) { Double.NaN }
            },
            setups = setups,
            cell = cell,
            timing = timing,
            stageRecord = stageRecord,
            losingTactic = if (liveMeme) null else try { com.lifecyclebot.engine.learning.TacticSwitcher.losingTacticFor8094(ts, lane, selected ?: nativeIdentity8650) } catch (_: Throwable) { null },
            hotLaunch = launch != null && launch.verdict != FreshLaunchSelector7737.LaunchVerdict.NOT_FRESH,
            safetyRefusal = ReadyPocket9161.answerHolder9177(ReadyPocket9161.answerLpBand9178(safety, ts.safety.hardBlockReasons, ts.mint, nowMs), ts.mint, nowMs)
                .also { safetyRefusal8323 = it },   // V5.0.9177 / 9178 — preserve the original safety read order
            structuralRisk = if (fit?.stage == com.lifecyclebot.engine.TokenMetricStageRouter.Stage.RUG_PRONE)
                "STAGE_RUG_PRONE" + ((try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts).reason } catch (_: Throwable) { "" }).substringAfter("why8500=", "").substringBefore(' ').takeIf { it.isNotBlank() }?.let { "_$it" } ?: "")   // V5.0.8500 — names its trigger
                else launch?.takeIf { it.verdict == FreshLaunchSelector7737.LaunchVerdict.REFUSED }?.why,
            oneWallet9948 = try { OneWalletDrop9948.waitFor9948(ts, nowMs) } catch (_: Throwable) { null },
            structureOwnBuyers9896 = fit?.stage == com.lifecyclebot.engine.TokenMetricStageRouter.Stage.RUG_PRONE &&
                (try { ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false }),
            setupTimings = setupTimings,
            lossEpochAware8169 = true,
            live = try { !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false },
            liveShortfall8290 = extra8290,
            ageGap9001 = AgeProof9001.gapFor9001(ts, lane, live8290),
            cellLoss8169 = cellLoss8169,
            stageLoss8169 = stageLoss8169,
            runnerGrab8245 = try {
                com.lifecyclebot.engine.RunnerGrab7967.grabEvidence8245(ts, nowMs)?.let { Evidence8136(KIND_RUNNER_GRAB_8245, it.key, it.n, it.meanNetPct, it.sePct) }  // V5.0.8316 — shifted in decide8136
            } catch (_: Throwable) { null },
            nativeQualified8213 = nativeIdentity8650 != null,
            watchlistRecheck8507 = ts.source.trim().equals("WATCHLIST", ignoreCase = true),
            // V5.0.8535 §P0-06 — the native identity is the predicate that fired or the rule that decided, never the style label.
            // V5.0.8536 — the native identity passes the same SetupAuthority8535 test as the selected setup: a near-high read
            // with no breakout witness, a quality condition or a partial fire no longer re-enters as the native strategy
            // (8535 live: BREAKOUT_RUNNER -15.6 %, TURNOVER_SPIKE -23.4 % came in this way).
            nativeSetup8213 = nativeIdentity8650,
            sheet8323 = readAdmissionSheet8323(ts, lane, setups.map { it.id }, selected, nowMs, safetyRefusal8323, sheetNeutralOrigins8323)
                .also { sheetReadSucceeded8323 = it.second }.first,
            sheetReadSucceeded8323 = sheetReadSucceeded8323,
            sheetNeutralOrigins8323 = sheetNeutralOrigins8323,
            tailLaneRate8324 = pond8324?.pBook ?: Double.NaN,
            tailPremium8324 = pond8324?.premium ?: Double.NaN,
            laneRealised8325 = if (live8290) (try { com.lifecyclebot.engine.cortex.Cortex7885.laneRealised8295(lane) } catch (_: Throwable) { null }) else null,
            laneLabel8325 = if (live8290) laneLabel8325(lane) else null,
            // V5.0.8424 — the same ask LiveEdgeGate7877 makes (by mint, so the probe claim is this coin's): a shut lane's probe
            laneProbe8424 = live8290 && (try { EntryEconomics8329.laneRealisedRefusal8329(lane, nowMs, ts.mint, AgeProof9001.ageOf9004(ts, nowMs)) == null } catch (_: Throwable) { false }),
            recordProbe8429 = live8290 && (try { LaneRealisedProbe8424.slotOpen8429(lane, ts.mint, nowMs) } catch (_: Throwable) { false }),
        )
    }
    internal fun readAdmissionSheet8323(ts: TokenState, lane: String, setupIds: List<String>, selected: String?,
                                      nowMs: Long, finalSafetyRefusal8323: String?,
                                      neutralOrigins: MutableMap<String, NeutralOrigin8323>? = null): Pair<Map<String, String>, Boolean> {
        // This exact safety result unconditionally refuses before any sheet lookup in decide8136.
        // Do not let its already-refused snapshot reserve the next mint's selected re-probe.
        if (finalSafetyRefusal8323 != null) return emptyMap<String, String>() to false
        val read = try {
            com.lifecyclebot.engine.cortex.LaneCheatSheet8323.admissionVerdicts8323(lane, setupIds, selected, ts.mint, nowMs, neutralOrigins)
        } catch (_: Throwable) { null }
        val sheet = read ?: emptyMap()
        // The same effective candidate sheet, including the preexisting per-setup band overlay.
        val effective = try { SetupBand9342.overlay(lane.trim().uppercase(), sheet,
            (setupIds + listOfNotNull(selected)).distinct(), ts.lastMcap, ts.lastLiquidityUsd,
            try { EdgeModel8537.rawFor8610(ts, lane, nowMs).ageMin } catch (_: Throwable) { Double.NaN },
            SetupBand9342.modeOf9347(ts, nowMs)) } catch (_: Throwable) { sheet }
        return effective to (read != null)
    }

}
