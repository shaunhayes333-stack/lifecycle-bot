package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8180 §STOP_MISSING_RUNNERS — admission carries its own evidence downstream.
 *
 * STAGE: CandidateAdmission8136's 8173 carry let a fired setup outrank a lane-wide stage loss only when that setup was
 * SUPPORTED (30+ labels, mean - SE > 0). Live lane books are thin (5.0.8175 QUALITY / BLUECHIP setups mostly n < 30), so
 * bestSetup8153 was null on nearly every candidate and CANDIDATE_ADMISSION_8136_STAGE_PROVEN_LOSING refused 228 — the
 * lane-wide prior decided every coin. The coin's own evidence at StrategyRank8153's cold-start margin (VALID: 12+ labels,
 * mean - 1.5 SE above the bar), on a fired setup or on the coin's own cell, now carries a stage loss too. Carrying is not
 * admitting: economics, data and the edge test still decide, and a VALID carry is not a specific edge (no SUPPORTED
 * record), so the generic prior decides it after the stage.
 *
 * EDGE: an ADMIT on SPECIFIC_EDGE_PROVEN_8136 was then refused by the sizers on their own coarser read
 * (SMART_SIZER_V3_SUB_ROUTABLE_REFUSED_7831=308, ORDER_SIZE_CONVICTION_REFUSED_MIN_PROMOTION_6909=183: "no edge" /
 * "collapsed conviction" for the minimum routable order). [AdmissionEdge8180] records that admission so the sizers may
 * promote a sub-minimum request to the routable minimum for it; LiveRiskPolicy7807 still re-proves the hard loss budget
 * and the concentration cap still applies.
 */
object StageCarry8180 {
    /** Pure: StrategyRank8153's VALID margin for a record (12+, mean - 1.5 SE above 0 for net labels, else above cost). */
    fun valid8180(e: CandidateAdmission8136.Evidence8136?, costPct: Double): Boolean {
        if (e == null || e.n < StrategyRank8153.VALID_MIN_N_8153 || !e.meanPct.isFinite() || !e.sePct.isFinite()) return false
        val bar = if (e.netOfCost) 0.0 else if (costPct.isFinite() && costPct > 0.0) costPct else return false
        return e.meanPct - StrategyRank8153.VALID_SE_MULT_8153 * e.sePct > bar
    }

    /**
     * Pure: the coin's own evidence that carries a lane-wide stage loss when no SUPPORTED setup does — the best VALID
     * fired setup not losing at the coin's timing band, else the coin's own cell at the VALID margin. Null: the stage
     * loss stands.
     */
    fun carry8180(c: CandidateAdmission8136.Candidate8136): CandidateAdmission8136.Evidence8136? {
        val setup = c.setups.filter { e ->
            valid8180(e, c.costPct) && !CandidateAdmission8136.losing8136(c.setupTimings[e.id])
        }.maxByOrNull { it.meanPct - StrategyRank8153.VALID_SE_MULT_8153 * it.sePct }
        if (setup != null) return setup
        // Pooled STRONG history cannot stand in for the live mint's own stage proof.
        return (if (c.lossEpochAware8169) c.cellLoss8169 else c.cell)?.takeIf { valid8180(it, c.costPct) }
            ?: c.cortexStrong8200?.takeIf { !c.live && valid8180(it, c.costPct) }
    }
}

/**
 * V5.0.8180 — the candidates CandidateAdmission8136 just admitted on a candidate-specific proven edge (read by the sizers).
 *
 * V5.0.8198 §ONE_PROOF_PER_CANDIDATE — the record was keyed by mint alone and cleared by ANY other terminal for that mint:
 * SHITCOIN's specific ADMIT was erased when MOONSHOT refused the same coin a moment later (or was granted to MOONSHOT by
 * SHITCOIN's admit), and a proof from an earlier candidate generation authorised the next one. The proof is now bound to
 * (runtime mode, mint, canonical lane, candidate version) and carries the admission identity (basis, chosen setup); only
 * the same lane's own later terminal replaces or clears it, and a newer candidate version never reads an older proof.
 */
object AdmissionEdge8180 {
    const val TTL_MS_8180 = 120_000L
    private const val MAX_8180 = 2_000

    /** One admission's proof: immutable identity the sizers may rely on. V5.0.8224 — and its economic basis. */
    data class Proof8198(
        val mode: String, val mint: String, val lane: String, val candidateVersion: Long,
        val basis: String, val chosenSetup: String?, val atMs: Long,
        /** The admitted setup's expected net (%), the round trip it was costed at (%) and the ticket that cost priced (SOL). */
        val expectedNetPct: Double = Double.NaN, val costPct: Double = Double.NaN, val costSizeSol: Double = Double.NaN,
        /** V5.0.8235 — ADMIT on a candidate-specific proven edge (route-minimum promotion rights); false = generic prior clears. */
        val specificEdge: Boolean = true,
        val reason: String = "",
        val evaluatedStage: String = "", val evaluatedEntryWait: String? = null,
        val admissionPrice9067: TokenFacts.Fact? = null,
        val marketKind9162: String = "", val strong9162: Boolean = false,
        val launchEdge9278: Boolean = false,
        val hunterPick: RunnerHunter9230.EntryPick? = null,
        val exitForecast9499: Double = Double.NaN,
        // Only the two sizers use this. It cannot stand down timing, funding or entry checks.
        val measuredPromotion9885: Boolean = false,
    ) {
        // EntryContinuity8418 compares proofs. Diagnostic inputs must not affect equality,
        // hashing, component order, serialization or a copy made for a different admission.
        @Transient internal var spentInput9529: SpentMove9526.Row9526? = null
            private set

        internal fun withSpentInput9529(input: SpentMove9526.Row9526?): Proof8198 {
            if (spentInput9529 == null) spentInput9529 = input
            return this
        }

        @Transient internal var sheetFence8323: SheetFence8323.Read? = null
            private set

        internal fun withSheetFence8323(read: SheetFence8323.Read?): Proof8198 {
            sheetFence8323 = read
            return this
        }

        /** The admission's expected GROSS (%) — net plus the round trip it was charged; NaN when either is unknown. */
        val expectedGrossPct: Double get() =
            if (expectedNetPct.isFinite() && costPct.isFinite()) expectedNetPct + costPct else Double.NaN
    }

    private data class Terminal(val version: Long, val atMs: Long, val proof: Proof8198?)
    // A refusal keeps its timestamp so an older evaluation completing late cannot reopen it.
    private val terminals = LinkedHashMap<String, Terminal>()
    private var nextSweepAt = 0L
    private fun latest(key: String) = synchronized(terminals) { terminals[key]?.proof }

    private fun key8198(mode: String, mint: String, lane: String) =
        "${mode.trim().uppercase()}|$mint|${CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }}"

    /**
     * CandidateAdmission8136.noteDecision8144: an ADMIT by [lane] in [mode] stamps its own proof; any other terminal from
     * the SAME lane clears that lane's proof. Another lane's terminal never touches it.
     * V5.0.8235 §ONE_ECONOMIC_BASIS_FOR_EVERY_ADMIT — 8232 gave the sizer the admission's gross only for a SPECIFIC-edge
     * ADMIT; a GENERIC_PRIOR_CLEARS_8136 admit (the same decisionGross that cleared NetEdge8030 at the admission size)
     * left no proof, so LiveRiskPolicy7807 re-read the lane's classified record and refused the admitted coin as
     * NET_EV_NONPOSITIVE_AT_SIZE_8153 (8233 forensic: 50 of 144 sized). Every ADMIT now carries its basis; only a
     * specific-edge ADMIT carries promotion rights ([admitted8180]).
     */
    fun note8180(mode: String, mint: String, lane: String, candidateVersion: Long, d: CandidateAdmission8136.Decision8136, nowMs: Long,
                 admissionPrice9067: TokenFacts.Fact? = null, marketKind9162: String = "", hunterPick: RunnerHunter9230.EntryPick? = null,
                 exitForecast9499: Double = Double.NaN) {
        if (mint.isBlank() || lane.isBlank()) return
        val k = key8198(mode, mint, lane)
        val proof = if (d.terminal != CandidateAdmission8136.Terminal8136.ADMIT) null else Proof8198(mode.trim().uppercase(), mint, k.substringAfterLast('|'), candidateVersion, d.basis, d.chosenSetup, nowMs,
            d.expectedNetPct, d.costPct, d.costSizeSol, specificEdge = carriesEdge8180(d), reason = d.reason,
            evaluatedStage = d.evaluatedStage, evaluatedEntryWait = d.evaluatedEntryWait, admissionPrice9067 = admissionPrice9067,
            launchEdge9278 = d.trace.any { it == "launchEdge9275 verdict=PASS" || it.startsWith("launchEdge9277 ") },
            hunterPick = hunterPick?.takeIf { mode.equals("LIVE", true) && it.mint == mint && marketKind9162 == RunnerHunter9230.KIND_9230 },
            exitForecast9499 = exitForecast9499,
            measuredPromotion9885 = mode.equals("LIVE", true) && candidateVersion > 0L && measuredPromotion9885(d),
            marketKind9162 = marketKind9162, strong9162 = d.trace.any { it.startsWith("perTokenStrong9144 verdict=STRONG ") })
            .withSheetFence8323(d.sheetFence8323).withSpentInput9529(
            if (mode != "LIVE") null else try {
                SpentMove9526.freeze9529(mode, mint, k.substringAfterLast('|'), candidateVersion, d.chosenSetup,
                    nowMs, com.lifecyclebot.engine.BotRuntimeController.currentGeneration())
            } catch (_: Exception) { null },
        )
        synchronized(terminals) {
            val prior = terminals[k]
            if (prior != null && (prior.version > candidateVersion ||
                    (prior.version == candidateVersion && (prior.atMs > nowMs ||
                        (prior.atMs == nowMs && prior.proof == null && proof != null))))) return
            terminals[k] = Terminal(candidateVersion, nowMs, proof)
            if (terminals.size > MAX_8180 && nowMs >= nextSweepAt) {
                terminals.entries.removeIf { nowMs - it.value.atMs > TTL_MS_8180 }
                nextSweepAt = nowMs + TTL_MS_8180 / 4
            }
        }
    }

    /**
     * The proof [lane] holds for [mint] in [mode] inside [TTL_MS_8180] for candidate generation [candidateVersion]
     * (a proof stamped on an older generation authorises nothing), else null.
     */
    fun proof8198(mode: String, mint: String, lane: String, candidateVersion: Long, nowMs: Long = System.currentTimeMillis()): Proof8198? {
        if (mint.isBlank() || lane.isBlank()) return null
        val p = latest(key8198(mode, mint, lane)) ?: return null
        if (nowMs - p.atMs !in 0L..TTL_MS_8180) return null
        if (p.candidateVersion != candidateVersion) return null
        return p
    }

    /** After admission a fresh danger or changed wait still binds. Only the exact evaluated soft wait was settled. */
    fun remainingLiveWait(mint: String, lane: String, version: Long, stage: String, wait: String?, nowMs: Long,
                          admittedProof: Proof8198? = proof8198("LIVE", mint, lane, version, nowMs)): String? {
        if (wait == null || version <= 0L) return wait
        when (wait) {
            "NO_PHASE_TRIGGER", "NO_RECLAIM", "NO_BUY_VOLUME", "NO_IGNITION",
            "FLOW_UNOBSERVED", "STAGE_UNRESOLVED" -> Unit
            else -> return wait
        }
        val proof = admittedProof ?: return wait
        if (proof.mode != "LIVE" || proof.mint != mint || proof.candidateVersion != version ||
            key8198(proof.mode, mint, lane) != key8198(proof.mode, mint, proof.lane) ||
            nowMs - proof.atMs !in 0L..TTL_MS_8180) return wait
        // V5.0.8607 §A_SOFT_WAIT_IS_SETTLED_BY_THE_ADMISSION — superseded: the wait cleared only when the stage AND the wait
        // read at the send matched the admission's exactly. Since 8604 the admission decides like the paper book (these
        // waits are its learned doors, off), and a launch changes stage between admission and send, so the executor
        // re-imposed them: 21:22 dump, 56 of 124 LIVE_BUY_ENTRY deferred ENTRY_NO_PHASE_TRIGGER_8506 et al. A current LIVE
        // proof for this candidate settles every soft wait above; any other (danger) wait still returns, and so does a soft
        // wait on a coin that has since turned to a danger stage (DUMPING / RUG_PRONE / PEAK_EXHAUSTION).
        if (stage in DANGER_STAGES_8607) return wait
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ENTRY_SOFT_WAIT_SETTLED_BY_ADMISSION_8607_$wait") } catch (_: Throwable) {}
        return null
    }

    private val DANGER_STAGES_8607 = setOf("DUMPING", "RUG_PRONE", "PEAK_EXHAUSTION", "PAST_PEAK")

    /**
     * V5.0.9027 §THE_GATE_DECIDED_THE_AUTHORIZER_DOES_NOT_DECIDE_AGAIN — owner, 26 Nov: "its gone backwards again".
     * 5.0.9026, LIVE, first 10.5 min: the meme lanes raised 138 buy intents (SHITCOIN 45, MOONSHOT 11, EXPRESS 82; 9023
     * raised 21 in 16.5 min) — every one of them a candidate the final gate had just ALLOWED (TradeAuthorizer.authorize is
     * called on canExecute() only) — and all 138 ended at the authorizer's entry-wait check:
     * AUTH_ENTRY_NO_PHASE_TRIGGER_8506 52, AUTH_ENTRY_FLOW_UNOBSERVED_8506 40, AUTH_ENTRY_NO_RECLAIM_8506 44,
     * AUTH_ENTRY_STAGE_UNRESOLVED_8506 2. Sized 0, tickets 0, buys 0. [remainingLiveWait] settles a soft wait only on an
     * ADMIT proof stamped for the exact candidate generation; with no such proof the authorizer re-imposed, as a wall, a
     * wait that the admission and the gate both treat as a learned door (LaneAuthority8577: advisory unless its own
     * graded record protects). The owner's research export of the same capture (pump.fun coins, MOONSHOT / SHITCOIN /
     * EXPRESS, one read per coin-hour, each lane's exits): the lane fired on stage NO_SETUP n120 +11.3 +-6.0 % (halves
     * +16 / +6); the lane fired with flow unobserved n1668 +4.8 +-1.8 % (halves +5 / +4); danger stages (DUMPING /
     * PEAK_EXHAUSTION) n803 +3.4 +-2.5 %, without the best three +0.3 %. The soft waits were not refusing losers; the
     * danger stages earn their wall.
     *
     * After the gate's ALLOW a soft wait binds exactly as LaneAuthority8577 says any learned door binds: when its own
     * record protects ([binds], default LaneAuthority8577.binding8577 on "ENTRY_<wait>_8506"). A danger stage, RUG_PRONE
     * and every non-soft wait return as before; a current ADMIT proof settles as before. Counted by wait and by why the
     * proof was not there ([waitLine9027]).
     */
    fun waitAfterGate9027(mint: String, lane: String, version: Long, stage: String, wait: String?, nowMs: Long,
                          admittedProof: Proof8198? = proof8198("LIVE", mint, lane, version, nowMs),
                          binds: (String) -> Boolean = { try { LaneAuthority8577.binding8577(it) } catch (_: Throwable) { true } }): String? {
        val w = remainingLiveWait(mint, lane, version, stage, wait, nowMs, admittedProof) ?: return null
        if (w !in SOFT_WAITS_9027 || stage in DANGER_STAGES_8607) return w
        if (binds("ENTRY_${w}_8506")) { noteWait9027("BOUND_BY_RECORD:$w"); return w }
        noteWait9027("ADVISORY_AFTER_GATE:$w:${whyNoProof9027(mint, lane, version, nowMs, admittedProof)}")
        return null
    }

    internal val SOFT_WAITS_9027 = setOf("NO_PHASE_TRIGGER", "NO_RECLAIM", "NO_BUY_VOLUME", "NO_IGNITION", "FLOW_UNOBSERVED", "STAGE_UNRESOLVED")

    /** Pure-ish: why [remainingLiveWait] found no settling proof for this candidate. */
    internal fun whyNoProof9027(mint: String, lane: String, version: Long, nowMs: Long, passed: Proof8198?): String {
        if (version <= 0L) return "NO_VERSION"
        if (passed != null) return "PROOF_NOT_CURRENT"
        val p = latest(key8198("LIVE", mint, lane)) ?: return "NO_ADMIT_PROOF"
        return when {
            p.candidateVersion != version -> "OTHER_GENERATION"
            nowMs - p.atMs !in 0L..TTL_MS_8180 -> "PROOF_EXPIRED"
            else -> "PROOF_NOT_CURRENT"
        }
    }

    private val waits9027 = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private fun noteWait9027(k: String) {
        if (waits9027.size > 200) waits9027.clear()
        waits9027.computeIfAbsent(k) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
    }

    /** Brief: the soft entry waits met after the gate's ALLOW, by outcome, wait and why no proof settled them. */
    fun waitLine9027(): String = "entryWaitAfterGate9027[{" +
        waits9027.entries.sortedByDescending { it.value.get() }.take(12).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        "} rule=after the gate's ALLOW a soft entry wait binds only when its own graded record protects; danger stages (DUMPING / RUG_PRONE / PEAK_EXHAUSTION) and non-soft waits bind as before]"

    /** Was this exact candidate (mode, mint, lane, generation) admitted on a specific proven edge inside the TTL? */
    fun admitted8180(mode: String, mint: String, lane: String, candidateVersion: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        proof8198(mode, mint, lane, candidateVersion, nowMs)?.specificEdge == true

    /**
     * Runtime read for the sizers: the current mode's proof for [mint] in [lane] at the coordinator's CURRENT candidate
     * generation for the mint (LaneExecutionCoordinator.candidateVersionFor). Side-effect free.
     */
    fun admittedNow8198(paperMode: Boolean, mint: String, lane: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mint.isBlank() || lane.isBlank()) return false
        val version = try { com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(mint) } catch (_: Throwable) { 0L }
        val proof = proof8198(if (paperMode) "PAPER" else "LIVE", mint, lane, version, nowMs) ?: return false
        return proof.specificEdge || (!paperMode && proof.measuredPromotion9885)
    }

    /** The exact native setup must already clear its own measured trip. A generic prior, an
     * uncosted early admission or another setup's forecast cannot stand in for that evidence.
     * MinPromotion8188 still reprices the promoted ticket and enforces the hard loss budget. */
    internal fun measuredPromotion9885(d: CandidateAdmission8136.Decision8136): Boolean {
        if (!d.admitted || d.chosenSetup.isNullOrBlank() || d.reason !in setOf(
                CandidateAdmission8136.EARLY_DESK_FIRST_9619, "NATIVE_QUALIFIED_ADMIT_8259", CandidateAdmission8136.SIGNED_NATIVE_9885)) return false
        val net = d.tokenNetAtSizedCost9553 ?: return false
        if (!net.isFinite() || net <= 0.0 || net != d.expectedNetPct || !d.costSizeSol.isFinite() ||
            d.costSizeSol <= 0.0 || !d.costPct.isFinite() || d.costPct <= 0.0 ||
            !d.costMargin8391.isFinite() || d.costMargin8391 <= 0.0) return false
        return NetEdge8030.entryClears8030(net + d.costPct, d.costPct, d.costMargin8391)
    }

    /** Pure: a decision that carries its edge downstream — ADMIT on candidate-specific evidence with a SUPPORTED record. */
    fun carriesEdge8180(d: CandidateAdmission8136.Decision8136): Boolean =
        d.terminal == CandidateAdmission8136.Terminal8136.ADMIT && d.specific &&
            (d.reason == "SPECIFIC_EDGE_PROVEN_8136" || d.reason == CandidateAdmission8136.EDGE_MODEL_PROVEN_8537 ||
                (d.reason == "LAUNCH_EDGE_ADMIT_9277" && d.basis == "LAUNCH_EDGE_9277" &&
                    d.costSizeSol.isFinite() && d.costSizeSol > 0.0 && d.expectedNetPct > 0.0 &&
                    NetEdge8030.entryClears8030(d.expectedNetPct + d.costPct, d.costPct, d.costMargin8391)))

    /**
     * Pure: the size a live sizer may use for an admitted edge: a sub-routable [riskSized] request is promoted to the
     * routable minimum [routableMin] when [admitted] and the minimum fits under [cap] (concentration / lane cap); else
     * [riskSized] unchanged (the sizer's own refusal stands).
     */
    fun promote8180(admitted: Boolean, riskSized: Double, routableMin: Double, cap: Double): Double =
        if (admitted && riskSized > 0.0 && routableMin.isFinite() && routableMin > riskSized && cap.isFinite() && routableMin <= cap) routableMin
        else riskSized

    internal fun resetForTests8180() = synchronized(terminals) { terminals.clear(); nextSweepAt = 0L }
}

/**
 * V5.0.8180 — the vanished-mark path books on the same basis rule as every other mark. 5.0.8175's best cells were
 * BAND|MOONSHOT|MC_GT1M +1,688% (wr 13%, runners 1%), TREASURY +1,584%, DIP_HUNTER +1,525% — a few labels thousands of
 * percent above a $1M+ entry with almost no runners, while basisSuspect7738=0. ForwardReturnLabeler7731.resolveVanished7944
 * took the canonical registry's mark as the horizon price with no basis check (the main loop drops a >20x move unless
 * corroborated from launch scale, and never above a $1M entry). Such a mark now leaves the label LOST (GAP), unbooked.
 */
object LabelBasis8180 {
    /** May a vanished observation be booked at [markPx] against [entryPx]? (same rule as the main mark loop) */
    fun bookable8180(entryPx: Double, markPx: Double, entryMcap: Double, nowMcap: Double, solUsd: Double): Boolean =
        !ForwardReturnLabeler7731.basisSuspect7738(entryPx, markPx) ||
            ForwardReturnLabeler7731.runCorroborated7769(entryPx, markPx, entryMcap, nowMcap, solUsd) ||
            collapseBookable9186(entryPx, markPx, solUsd).also { if (it) collapsesBooked9186.incrementAndGet() }   // V5.0.9186

    /**
     * V5.0.9186 §A_COLLAPSE_IS_NOT_A_BASIS_ERROR — the 20x guard (7738) refuses a fall past 1/20 of the entry as well as a rise
     * past 20x, and its run corroboration (7769) only admits rises. So an hour whose horizon read is a pulled pool (2 Dec,
     * 5.0.9181: Warren's sell quote 1.028e-13 against a 4.73e-6 entry) could not be booked on that read and fell back to an
     * earlier one, while LabelEvidence8386 (8418 §EXTREME_MOVES_TRAIN) books every <= 0.1x move: "dropping the downside taught
     * the books that rugs never happen". The owner's 2 Dec exports: 巴菲特 label +2.4 % / low 0.0 vs live -97.07 %; Warren
     * label +3.6 % / low 0.0 vs a total loss; 63-76 % of the bank's pocket rows with a low of exactly 0. A fall is booked now
     * unless its ratio sits on the SOL/USD unit factor (within 25 %), the one 7738 mix-up a fall can be. Pure.
     */
    fun collapseBookable9186(entryPx: Double, markPx: Double, solUsd: Double): Boolean {
        if (!entryPx.isFinite() || !markPx.isFinite() || entryPx <= 0.0 || markPx <= 0.0 || markPx >= entryPx) return false
        if (!solUsd.isFinite() || solUsd <= 0.0) return false
        return kotlin.math.abs(markPx / entryPx * solUsd - 1.0) >= 0.25
    }

    private val collapsesBooked9186 = java.util.concurrent.atomic.AtomicLong(0L)
    fun line9186(): String = "collapseBooked9186=${collapsesBooked9186.get()}"
}
