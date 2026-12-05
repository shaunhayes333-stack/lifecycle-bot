package com.lifecyclebot.engine.cortex

/** Evidence belongs to one value at one observation time, never to a mutable decision-wide Boolean. */
data class CortexOutcomeProof8395(
    val decisionId: String, val horizonMs: Long, val observedAtMs: Long,
    val netPct: Double, val grossPct: Double,
    val entry: com.lifecyclebot.engine.truth.LabelMark8386? = null,
    val outcome: com.lifecyclebot.engine.truth.LabelMark8386? = null,
) {
    /** Episode suffixes are lane and decision time; the asset itself may be chain-qualified ("base|0x..."). */
    private fun decisionMint8871(): String = decisionId.substringBeforeLast('|').substringBeforeLast('|')

    internal fun matches8395(id: String, horizon: Long, at: Long, net: Double, gross: Double): Boolean =
        decisionId == id && horizonMs == horizon && observedAtMs == at && netPct.toBits() == net.toBits() && grossPct.toBits() == gross.toBits()
    internal fun sourceStamped8521(decisionAtMs: Long): Boolean = entry != null && outcome != null &&
        entry.mint == decisionMint8871() && outcome.observedAtMs == observedAtMs &&
        entry.observedAtMs - decisionAtMs in 5_000L..60_000L &&
        com.lifecyclebot.engine.truth.LabelEvidence8386.eligible(entry, outcome)
    fun witnessed8395(): Boolean = entry != null && outcome != null &&
        com.lifecyclebot.engine.truth.LabelEvidence8386.independent8418(entry) && com.lifecyclebot.engine.truth.LabelEvidence8386.independent8418(outcome) &&
        entry.mint == decisionMint8871() && outcome.observedAtMs == observedAtMs &&
        com.lifecyclebot.engine.truth.LabelEvidence8386.eligible(entry, outcome)
    internal fun encode8395(): String = org.json.JSONObject().put("id",decisionId).put("h",horizonMs).put("at",observedAtMs)
        .put("net",netPct).put("gross",grossPct).put("entry",entry?.json()).put("outcome",outcome?.json()).toString()
    companion object {
        fun decode8395(raw: String): CortexOutcomeProof8395? = try {
            val j=org.json.JSONObject(raw)
            CortexOutcomeProof8395(j.getString("id"),j.getLong("h"),j.getLong("at"),j.getDouble("net"),j.getDouble("gross"),
                j.optJSONObject("entry")?.let { com.lifecyclebot.engine.truth.LabelMark8386.decode(it) },
                j.optJSONObject("outcome")?.let { com.lifecyclebot.engine.truth.LabelMark8386.decode(it) })
        } catch (_: Exception) { null }
    }
}

enum class CortexOutcomeDisposition8395(val accepted: Boolean) {
    ACCEPTED_FIRST(true), ACCEPTED_REVISION(true), DUPLICATE_ACCEPTED(true), OBSERVED_ONLY(false), IDENTITY_MISMATCH(false), MISSING(false), STALE_OUTCOME(false)
}

/**
 * V5.0.8144 §GRADE_RECORDS — one stored record per graded Cortex decision and per Cortex-bound trade.
 *
 * The bucket / setup books (CortexScoreboard7885, jointBook7961) are decayed sums: they cannot be split in time, so no
 * out-of-sample test could be run on them, and they mixed what was observed with what could have been banked. Each record
 * here keeps apart:
 *   PREDICTION   the model's verdict at the decision (bucket) and its calibrated edge — never overwritten by an outcome;
 *   OBSERVED     the forward label as the labeler books it (net and gross, every progressive revision, any horizon);
 *   EXECUTABLE   the same label only for an executable, first-in-episode decision (CortexLabelHygiene8144), revised only
 *                inside the lane's hold horizon, after the unmeasured-latency haircut — NaN otherwise;
 *   REALISED     (trade records) the whole-position close, filed under the strategy that OWNED the trade
 *                (CortexOutcomeRoute8144) — a transaction outcome, never a label.
 * The grade key is exact: lane | setup | regime | entry timing band | execution-cost band | token cohort (cap band).
 * Pure: no Android, no I/O; the caller holds the Cortex lock.
 */
class CortexGradeRecord8144(
    val kind: Char,               // 'D' decision (forward label), 'T' trade (realised close)
    val id: String,               // decision: "mint|LANE|atMs"; trade: positionId
    val episode: String,          // "mint|LANE"
    val atMs: Long,
    val lane: String,
    val setup: String,
    val regime: String,
    val timing: String,
    val costBand: String,
    val cohort: String,
    val bucket: Int,
    val predictedEdgePct: Double,
    val admitted: Boolean,
    val executable: Boolean,
    val repeat: Boolean,
) {
    var observedNetPct: Double = Double.NaN
    var observedGrossPct: Double = Double.NaN
    var executablePct: Double = Double.NaN
    // The FIRST executable label is the model's immutable target at its decision-time horizon. Accepted corrections
    // are stored apart with when they became knowable; a later horizon cannot enter an earlier fold.
    var executableRevisedPct: Double = Double.NaN
    var revisedAvailableAtMs: Long = 0L
    var revisions8272: Int = 0
    var lost: Boolean = false
    var realisedPct: Double = Double.NaN
    var ownerLane: String = ""
    var ownerSetup: String = ""
    var attribution: String = ""
    /** Trade records: the account mode of the position (PAPER / LIVE); realised books never mix modes. */
    var mode: String = ""
    /**
     * V5.0.8153 — decision records: the label's first price arrived after the fill-latency re-base window, so its entry is
     * the unbuyable decision price (LearningEntryTruth8153). Observed only: never an executable value, unresolved in its cohort.
     */
    var lateEntry8153: Boolean = false
    /** V5.0.8187 — the decision's voters were read after its label started (CortexAudit8169): observed only. */
    var lateRead8187: Boolean = false
    /**
     * V5.0.8322 — the five-minute label was a FLAT mark: no price different from the entry was ever observed (gross exactly
     * 0, no peak, no dip). A frozen / repeated mark carries nothing about the verdict, yet it booked as "lost the round trip"
     * into every voter and cohort. Observed only: no executable value, and it neither resolves nor un-resolves its cohort.
     */
    var flat8322: Boolean = false
    /**
     * V5.0.8324 — the GROSS move of the same label the executable value was taken from (first, and the latest in-hold
     * revision). 8198/8269 read [observedGrossPct], which follows EVERY horizon (to 7 days, past the hold window), so the
     * panel's gross median described a different horizon from the net mean beside it.
     */
    var firstGross8324: Double = Double.NaN
    var revisedGross8324: Double = Double.NaN
    /** V5.0.8324 — the Cortex's runner-lane tail EV at the decision (CortexTailEv8324), NaN off runner lanes / legacy rows. */
    var tailEv8324: Double = Double.NaN
    /** V5.0.8324 — the label the objective answers with was chain-witnessed (provenance: its runner tail is real at any size). */
    var witnessed8324: Boolean = false
    /** V5.0.8371 — exact, decision-time calibration provenance for runner regrades after the large voter trace ages out. */
    var rawEdge8371: Double = Double.NaN
    var laneMean8371: Double = Double.NaN
    var calStamp8371: Double = Double.NaN
    /** 0/1 = archived historical forecasts; 2 = source-stamped evidence with a frozen five-minute/hour target. */
    var incumbent8506: Boolean? = null
    var scoreVersion8372: Int = 0
    /** A banked simulated exit is labelled explicitly, never a canonical or realised trade. */
    var outcomeSource8372: String = "FORWARD"
    var outcomeKind8394: String = "FORWARD"
    var outcomeDueAtMs8394: Long = 0L
    var firstAvailableAtMs8372: Long = 0L
    var firstOutcomeProof8395: String = ""
    var revisedOutcomeProof8395: String = ""
    var modelContribution8395: String = ""
    internal var disposition8395: String = "UNRESOLVED"
    /**
     * V5.0.8418 §NO_NAN_ON_RESTORE — a restored executable value that [CortexGradeBook8144.implausible8388] refuses is HELD here
     * (out of every reader: [executablePct] reads NaN in memory) and written back unchanged on the next save. 8388 overwrote the
     * stored value with NaN, which a later save made permanent. A later witness (8418 chain-provable sources) re-qualifies it.
     */
    internal var heldExecutable8418: Double = Double.NaN
    internal var heldRevised8418: Double = Double.NaN

    /** May this decision's label grade authority (executable, first of its episode)? */
    val eligibleToGrade8395: Boolean get() = kind == 'D' && executable && !repeat
    /**
     * V5.0.8418 §SHADOW_LEDGER_ISOLATED — a row whose outcome is a model-filled shadow exit ("SHADOW_EXIT", written by 8372-8417)
     * is never graded evidence: every authority (scoredRows8366 / test8372), sizing (bucketStats8372 / Kelly), verdict-row,
     * pond, rank and series reader filters on [graded]. The row and its values stay stored (no learning reset); they just
     * never speak for a live decision. New shadow exits no longer reach the grade book at all (Cortex7885.onShadowOutcome8372).
     */
    val shadowExit8418: Boolean get() = outcomeSource8372 == "SHADOW_EXIT"
    val graded: Boolean get() = eligibleToGrade8395 && !shadowExit8418

    internal fun detached8386(): CortexGradeRecord8144 = CortexGradeRecord8144(kind, id, episode, atMs, lane, setup,
        regime, timing, costBand, cohort, bucket, predictedEdgePct, admitted, executable, repeat).also { out ->
        out.observedNetPct = observedNetPct
        out.observedGrossPct = observedGrossPct
        out.executablePct = executablePct
        out.executableRevisedPct = executableRevisedPct
        out.revisedAvailableAtMs = revisedAvailableAtMs
        out.revisions8272 = revisions8272
        out.lost = lost
        out.realisedPct = realisedPct
        out.ownerLane = ownerLane
        out.ownerSetup = ownerSetup
        out.attribution = attribution
        out.mode = mode
        out.lateEntry8153 = lateEntry8153
        out.lateRead8187 = lateRead8187
        out.flat8322 = flat8322
        out.firstGross8324 = firstGross8324
        out.revisedGross8324 = revisedGross8324
        out.tailEv8324 = tailEv8324
        out.witnessed8324 = witnessed8324
        out.rawEdge8371 = rawEdge8371
        out.laneMean8371 = laneMean8371
        out.calStamp8371 = calStamp8371
        out.incumbent8506 = incumbent8506
        out.scoreVersion8372 = scoreVersion8372
        out.outcomeSource8372 = outcomeSource8372
        out.outcomeKind8394 = outcomeKind8394; out.outcomeDueAtMs8394 = outcomeDueAtMs8394
        out.firstAvailableAtMs8372 = firstAvailableAtMs8372
        out.firstOutcomeProof8395 = firstOutcomeProof8395; out.revisedOutcomeProof8395 = revisedOutcomeProof8395
        out.modelContribution8395 = modelContribution8395; out.disposition8395 = disposition8395
        out.heldExecutable8418 = heldExecutable8418; out.heldRevised8418 = heldRevised8418
    }

    fun key(): String = "$lane|$setup|$regime|$timing|$costBand|$cohort"

    /** V5.0.8187 — the per-label cap of this record's cohort (RobustLabelRead8185: 4x for the $1M+ band, else 11x). */
    fun labelCap8187(): Double = com.lifecyclebot.engine.truth.RobustLabelRead8185.capForKey8185(cohort)

    /** V5.0.8187 — a label of this record read through its cap (the stored value is never changed). Display/diagnostics only. */
    internal fun capped8187(v: Double): Double = com.lifecyclebot.engine.truth.RobustLabelRead8185.clampLabel8187(v, labelCap8187())

    /**
     * V5.0.8322 — an executable value stored by 8187-8321 sits exactly at the cohort's cap while the observed label is above
     * it: the ingestion clamp destroyed the real value and it cannot be recovered (the observed record may already be a
     * later horizon). Counted and shown; such records age out and new labels rebuild the series raw.
     */
    internal val clampedLegacy8322: Boolean get() =
        executablePct.isFinite() && kotlin.math.abs(executablePct - labelCap8187()) < 1e-9 && observedNetPct.isFinite() && observedNetPct > labelCap8187()

    /** V5.0.8187 — may this record carry authority evidence (an executable, first-of-episode decision)? Evicted last. */
    internal val evidence8187: Boolean get() = kind == 'D' && executable && !repeat && !shadowExit8418   // V5.0.8418
}

class CortexGradeBook8144(private val maxDecisions: Int = 8_000, private val maxTrades: Int = 600) {
    private val decisions = ArrayList<CortexGradeRecord8144>()
    private val byId = HashMap<String, CortexGradeRecord8144>()
    private val lastGraded = HashMap<String, Long>()
    private val trades = LinkedHashMap<String, CortexGradeRecord8144>()
    var revision: Long = 0L
        private set

    /**
     * V5.0.8187 §EXECUTABLE_LABELS — per lane, the label-to-bank gap the authority reads subtract (Cortex7885 sets it from
     * the measured cost gap and the realised-vs-label shortfall). 0 by default: a bare book reads its labels as stored.
     */
    @Volatile var execOffset8187: (String) -> Double = { 0.0 }

    /**
     * V5.0.8322 §LANE_OBJECTIVE — which lanes are graded on their runner hold rather than the first five minutes (Cortex7885
     * sets it from the lane's exit doctrine: runner-from-entry lanes and runner lanes). false by default: a bare book grades
     * every lane on its first executable label, exactly as 8272.
     */
    @Volatile var runnerLane8322: (String) -> Boolean = { false }

    private fun runner8322(lane: String): Boolean = try { runnerLane8322(lane) } catch (_: Throwable) { false }

    private fun revisedObjective8521(r: CortexGradeRecord8144): Boolean = r.executableRevisedPct.isFinite() &&
        (if (r.scoreVersion8372 == CortexForwardEpoch8521.SCORE_VERSION && CortexForwardEpoch8521.frozenTarget(r.outcomeKind8394))
            true // Acceptance below already binds every executable revision to this decision's exact frozen horizon.
        else runner8322(r.lane) || r.outcomeSource8372 == "SHADOW_EXIT")

    /**
     * The value a decision is graded on for authority, walk-forward, verdict rows and inversion. Version 2 accepts
     * corrections only at its frozen target; later checkpoints remain observations. Historical rows retain their
     * original objective rule. The first executable value and its availability time are never rewritten.
     */
    fun objectivePct8322(r: CortexGradeRecord8144): Double =
        if (revisedObjective8521(r)) r.executableRevisedPct else r.executablePct

    /**
     * V5.0.8324 — the gross move of the label [objectivePct8322] answers with (same horizon); legacy rows without it read the
     * observed gross as before.
     */
    fun objectiveGross8324(r: CortexGradeRecord8144): Double {
        val g = if (revisedObjective8521(r)) r.revisedGross8324 else r.firstGross8324
        return if (g.isFinite()) g else r.observedGrossPct
    }

    /** V5.0.8322 — when [objectivePct8322] became knowable (the revision's time, else five minutes after the decision). */
    fun objectiveAvailableAt8322(r: CortexGradeRecord8144): Long =
        if (revisedObjective8521(r) && r.revisedAvailableAtMs > 0L) r.revisedAvailableAtMs
        else r.firstAvailableAtMs8372.takeIf { it > 0L } ?:
            r.outcomeDueAtMs8394.takeIf { r.scoreVersion8372 == CortexForwardEpoch8521.SCORE_VERSION && it > 0L } ?:
            (r.atMs + FIRST_LABEL_MS_8322)

    /** V5.0.8322 — records whose executable value the 8187 ingestion clamp destroyed (diagnostic). */
    fun clampedLegacy8322(): Int = decisions.count { it.clampedLegacy8322 }

    /** V5.0.8322 — decisions whose five-minute label was a flat mark (diagnostic). */
    fun flat8322(): Int = decisions.count { it.flat8322 }

    private fun offset8187(lane: String): Double = try { execOffset8187(lane).takeIf { it.isFinite() && it > 0.0 } ?: 0.0 } catch (_: Throwable) { 0.0 }
    /** The selected shadow exit already pays its lane's modelled fill latency and round-trip costs once. */
    private fun offsetFor8372(r: CortexGradeRecord8144): Double = if (r.outcomeSource8372 == "SHADOW_EXIT") 0.0 else offset8187(r.lane)

    fun size(): Int = decisions.size
    fun tradeCount(): Int = trades.size
    fun decision(id: String): CortexGradeRecord8144? = byId[id]
    fun trade(positionId: String): CortexGradeRecord8144? = trades[positionId]

    /** The time of the last graded (executable, first-in-episode, labelled) decision of this coin in this lane. */
    fun lastGradedAt(episode: String): Long? = lastGraded[episode]

    fun addDecision(r: CortexGradeRecord8144): Boolean {
        if (r.kind != 'D' || r.id.isBlank() || byId.containsKey(r.id)) return false
        decisions.add(r); byId[r.id] = r
        noteGraded(r)
        if (decisions.size > maxDecisions) evict8187()
        if (lastGraded.size > maxDecisions * 2) {
            val cutoff = (decisions.firstOrNull()?.atMs ?: 0L) - CortexLabelHygiene8144.EPISODE_MS_8144
            lastGraded.entries.removeIf { it.value < cutoff }
        }
        revision++
        return true
    }

    /**
     * V5.0.8187 §EVIDENCE_RETENTION — a full book drops what carries no authority evidence first (repeats and unexecutable
     * refusals, oldest first), then the oldest evidence record of its most crowded lane x verdict cohort. 8175: ~6 captures a
     * second filled the 3,000-record book in minutes, so no lane's STRONG cohort ever held the 35 executable records the
     * walk-forward needs (promotion8144 INSUFFICIENT_DATA everywhere). Every cohort keeps its records in time order, lost and
     * late ones included, so the resolved share is not made a survivor statistic by the eviction.
     */
    private fun evict8187() {
        var drop = decisions.size - maxDecisions
        if (drop <= 0) return
        val iter = decisions.iterator()
        while (drop > 0 && iter.hasNext()) {
            val r = iter.next()
            if (!r.evidence8187) { iter.remove(); byId.remove(r.id); drop-- }
        }
        while (drop > 0 && decisions.isNotEmpty()) {
            val crowded = decisions.groupingBy { "${it.lane}#${it.bucket}" }.eachCount().maxByOrNull { e -> e.value }?.key
            val idx = if (crowded == null) 0 else decisions.indexOfFirst { "${it.lane}#${it.bucket}" == crowded }.coerceAtLeast(0)
            byId.remove(decisions.removeAt(idx).id)
            drop--
        }
        evicted8187++
    }

    /** V5.0.8187 — eviction passes run (diag). */
    var evicted8187: Long = 0L
        private set

    private fun noteGraded(r: CortexGradeRecord8144) {
        // V5.0.8187 — a label kept out of the books (late first price / late voter read) does not open the coin's episode:
        // the next decision of that coin is the first one graded, not a REPEAT of an excluded label.
        if (!r.graded || r.lost || r.lateEntry8153 || r.lateRead8187 || r.flat8322 || !r.observedNetPct.isFinite()) return
        val prior = lastGraded[r.episode]
        if (prior == null || r.atMs > prior) lastGraded[r.episode] = r.atMs
    }

    /** A label for decision [id] (first read or a later horizon). [executableAllowed] gates the executable value. */
    private val UNSTAMPED_8395 = Long.MIN_VALUE

    fun label(id: String, netPct: Double, grossPct: Double, executableValue: Double, executableAllowed: Boolean,
              availableAtMs: Long = UNSTAMPED_8395): Boolean {
        // An unstamped legacy/replay label is observed at its decision's own first horizon, never at the wall clock.
        val at = if (availableAtMs == UNSTAMPED_8395) (byId[id]?.atMs ?: 0L) + FIRST_LABEL_MS_8322 else availableAtMs
        return labelOutcome8395(id, netPct, grossPct, executableValue, executableAllowed, FIRST_LABEL_MS_8322, at, at)
            .let { it != CortexOutcomeDisposition8395.MISSING && it != CortexOutcomeDisposition8395.IDENTITY_MISMATCH && it != CortexOutcomeDisposition8395.STALE_OUTCOME }
    }

    /** Caller holds the model lock. Validation and the accepted value's OWN provenance change together. */
    fun labelOutcome8395(id: String, netPct: Double, grossPct: Double, executableValue: Double, executableAllowed: Boolean,
                         horizonMs: Long, outcomeAtMs: Long, availableAtMs: Long,
                         proof: CortexOutcomeProof8395? = null): CortexOutcomeDisposition8395 {
        val r = byId[id] ?: return CortexOutcomeDisposition8395.MISSING
        if (horizonMs <= 0L || outcomeAtMs < r.atMs || availableAtMs < outcomeAtMs ||
            (proof != null && !proof.matches8395(id,horizonMs,outcomeAtMs,netPct,grossPct)))
            return CortexOutcomeDisposition8395.IDENTITY_MISMATCH
        if (!netPct.isFinite() || !grossPct.isFinite()) return CortexOutcomeDisposition8395.OBSERVED_ONLY
        val bound = proof ?: CortexOutcomeProof8395(id,horizonMs,outcomeAtMs,netPct,grossPct)
        val encoded = org.json.JSONObject(bound.encode8395()).put("exec", executableValue.takeIf { it.isFinite() }).toString()
        if (encoded == r.firstOutcomeProof8395 || encoded == r.revisedOutcomeProof8395)
            return CortexOutcomeDisposition8395.DUPLICATE_ACCEPTED
        val latest = CortexOutcomeProof8395.decode8395(r.revisedOutcomeProof8395.ifBlank { r.firstOutcomeProof8395 })
        // A selected shadow exit is a different target and may legitimately precede the forward horizon.
        if (proof != null && latest != null && (outcomeAtMs < latest.observedAtMs || horizonMs < latest.horizonMs))
            return CortexOutcomeDisposition8395.STALE_OUTCOME
        r.observedNetPct = netPct; r.observedGrossPct = grossPct
        val witnessed = bound.witnessed8395()
        val implausible = implausible8388(executableValue, r.labelCap8187(), witnessed)
        val targetReady8521 = r.scoreVersion8372 != CortexForwardEpoch8521.SCORE_VERSION ||
            !CortexForwardEpoch8521.frozenTarget(r.outcomeKind8394) ||
            (proof?.sourceStamped8521(r.atMs) == true &&
                CortexForwardEpoch8521.matchesTarget(r.outcomeKind8394, r.atMs, horizonMs, outcomeAtMs))
        if (!r.graded || !executableAllowed || !executableValue.isFinite() || r.lateEntry8153 || r.lateRead8187 || r.flat8322 || implausible || !targetReady8521) {
            if (implausible) noteImplausible8388(r, executableValue, "LABEL")
            r.disposition8395 = "OBSERVED_ONLY"; revision++
            return CortexOutcomeDisposition8395.OBSERVED_ONLY
        }
        val disposition = if (!r.executablePct.isFinite()) {
            r.executablePct = executableValue; r.heldExecutable8418 = Double.NaN; r.firstGross8324 = grossPct
            r.firstAvailableAtMs8372 = availableAtMs; r.firstOutcomeProof8395 = encoded
            CortexOutcomeDisposition8395.ACCEPTED_FIRST
        } else {
            r.executableRevisedPct = executableValue; r.heldRevised8418 = Double.NaN; r.revisedAvailableAtMs = availableAtMs
            r.revisions8272++; r.revisedGross8324 = grossPct; r.revisedOutcomeProof8395 = encoded
            CortexOutcomeDisposition8395.ACCEPTED_REVISION
        }
        r.witnessed8324 = witnessed; r.lost = false; r.disposition8395 = disposition.name
        noteGraded(r); revision++
        return disposition
    }

    /** Selected simulated exit: observation acceptance must precede every model/source/playbook mutation. */
    fun shadowOutcome8372(id: String, netPct: Double, grossPct: Double, availableAtMs: Long): Boolean {
        val r = byId[id] ?: return false
        val result = labelOutcome8395(id,netPct,grossPct,netPct,true,(availableAtMs-r.atMs).coerceAtLeast(1L),availableAtMs,availableAtMs)
        if (result.accepted) r.outcomeSource8372 = "SHADOW_EXIT"
        return result.accepted
    }

    /** V5.0.8153 — decision [id]'s label started from a late first price: its executable value is withdrawn for good. */
    fun markLateEntry8153(id: String): Boolean {
        val r = byId[id] ?: return false
        if (r.kind != 'D') return false
        r.lateEntry8153 = true; r.executablePct = Double.NaN
        reopenEpisode8187(r)
        revision++
        return true
    }

    /**
     * V5.0.8187 — record [r] was taken out of the books after its label opened the coin's episode: the episode's last graded
     * time falls back to the newest other graded (on-time, labelled) decision of the same coin and lane, or is cleared.
     */
    internal fun reopenEpisode8187(r: CortexGradeRecord8144) {
        if (lastGraded[r.episode] != r.atMs) return
        val prior = decisions.filter { it !== r && it.episode == r.episode && it.graded && !it.lost && !it.lateEntry8153 && !it.lateRead8187 && !it.flat8322 && it.observedNetPct.isFinite() }
            .maxOfOrNull { it.atMs }
        if (prior == null) lastGraded.remove(r.episode) else lastGraded[r.episode] = prior
    }

    /** V5.0.8322 — decision [id]'s five-minute label was a flat mark: observed only, its executable value withdrawn, episode open. */
    fun markFlat8322(id: String): Boolean {
        val r = byId[id] ?: return false
        if (r.kind != 'D') return false
        r.flat8322 = true; r.executablePct = Double.NaN; r.executableRevisedPct = Double.NaN
        reopenEpisode8187(r)
        revision++
        return true
    }

    /** V5.0.8187 — the voters of decision [id] were read after its label started: observed only, the episode stays open. */
    fun markLateRead8187(id: String): Boolean {
        val r = byId[id] ?: return false
        if (r.kind != 'D') return false
        r.lateRead8187 = true; r.executablePct = Double.NaN
        reopenEpisode8187(r)
        revision++
        return true
    }

    fun markLost(id: String): Boolean {
        val r = byId[id] ?: return false
        if (r.observedNetPct.isFinite() || r.lost) return false
        r.lost = true; revision++
        return true
    }

    fun openTrade(r: CortexGradeRecord8144): Boolean {
        if (r.kind != 'T' || r.id.isBlank() || trades.containsKey(r.id)) return false
        // V5.0.8169 — a full book keeps the NEWEST trades by time. It evicted by insertion order, so the boot replay of every
        // historical close (8168: 1,345 unbound filings in 9 minutes into a 600-trade book) pushed out this session's
        // entry-bound trade records — the realised STRONG closes the authority caps read — and refiled old ones each boot.
        if (trades.size >= maxTrades) {
            val oldest = trades.values.minByOrNull { it.atMs } ?: return false
            if (!evictsOlder8169(oldest.atMs, r.atMs)) return false
            trades.remove(oldest.id)
        }
        trades[r.id] = r
        revision++
        return true
    }

    /** Pure (V5.0.8169): may a record at [newAtMs] take the place of a full book's oldest record at [oldestAtMs]? */
    fun evictsOlder8169(oldestAtMs: Long, newAtMs: Long): Boolean = newAtMs >= oldestAtMs

    /** The close of trade [positionId], routed to its owner; null when no trade record was bound to the position. */
    fun closeTrade(positionId: String, owner: CortexOutcomeRoute8144.Owner8144, realisedPct: Double): CortexGradeRecord8144? {
        val r = trades[positionId] ?: return null
        if (r.realisedPct.isFinite() || !realisedPct.isFinite()) return null
        r.realisedPct = realisedPct
        r.ownerLane = owner.lane
        r.ownerSetup = if (owner.trainsStrategy) owner.setup else ""
        r.attribution = owner.attribution.name
        revision++
        return r
    }

    /** Executable values of graded decisions in [lane] (and [setup] / [bucket] when given), oldest first. */
    fun executableSeries(lane: String, setup: String?, bucket: Int?, scoreVersion: Int? = null): List<Double> =
        decisions.filter { it.graded && !it.lost && it.lane == lane && (bucket == null || it.bucket == bucket) && (setup == null || it.setup == setup) && it.executablePct.isFinite() &&
            (scoreVersion == null || it.scoreVersion8372 == scoreVersion) }
            .sortedBy { it.atMs }.map { objectivePct8322(it) - offsetFor8372(it) }

    /**
     * 8269 — decision-time AATE TAKE vs REFUSE, distinct from Cortex's
     * STRONG/NEUTRAL/REFUSE prediction. Both are retained for the SAME
     * executable, on-time, first-in-episode population, so there is no
     * apples-to-oranges performance comparison or relabelling after a win.
     * "TAKE" is a recorded proposal, not proof that a live fill occurred.
     */
    fun executableDecisionSeries8269(lane: String, admitted: Boolean, scoreVersion: Int? = null): List<Double> =
        decisions.filter {
            it.graded && !it.lost && it.lane == lane && it.admitted == admitted &&
                (scoreVersion == null || it.scoreVersion8372 == scoreVersion) &&
                it.executablePct.isFinite()
        }.sortedBy { it.atMs }.map { objectivePct8322(it) - offsetFor8372(it) }

    fun executableDecisionGrossSeries8269(lane: String, admitted: Boolean, scoreVersion: Int? = null): List<Double> =
        decisions.filter {
            it.graded && !it.lost && it.lane == lane && it.admitted == admitted &&
                (scoreVersion == null || it.scoreVersion8372 == scoreVersion) &&
                it.executablePct.isFinite() && objectiveGross8324(it).isFinite()
        }.sortedBy { it.atMs }.map { objectiveGross8324(it) }  // V5.0.8324 — the objective's own horizon

    /**
     * 8198 — the GROSS forward move (price only, before any cost, haircut or executable offset) of the same tradeable
     * records [executableSeries] grades, oldest first: what the coin actually did after the verdict.
     */
    fun executableGrossSeries8198(lane: String, setup: String?, bucket: Int?, scoreVersion: Int? = null): List<Double> =
        decisions.filter { it.graded && !it.lost && it.lane == lane && (bucket == null || it.bucket == bucket) && (setup == null || it.setup == setup) && it.executablePct.isFinite() && objectiveGross8324(it).isFinite() &&
            (scoreVersion == null || it.scoreVersion8372 == scoreVersion) }
            .sortedBy { it.atMs }.map { objectiveGross8324(it) }  // V5.0.8324 — the objective's own horizon

    /** 8196: timestamps are essential to compare competing cohorts on the same OOS market span. */
    fun executableTimed8196(lane: String, setup: String?, bucket: Int?, scoreVersion: Int? = null): List<CortexWalkForward8144.Timed8144> =
        decisions.filter { it.graded && !it.lost && it.lane == lane &&
            (bucket == null || it.bucket == bucket) && (setup == null || it.setup == setup) &&
            (scoreVersion == null || it.scoreVersion8372 == scoreVersion) &&
            it.executablePct.isFinite() }
            .sortedBy { it.atMs }
            .map { CortexWalkForward8144.Timed8144(it.atMs, objectivePct8322(it) - offsetFor8372(it), objectiveAvailableAt8322(it), it.executablePct - offsetFor8372(it)) }

    /**
     * V5.0.8366 §ONE_AUTHORITY_TEST — the graded executable decisions of [lane] as (decision time, decision-time score,
     * executable-net lane objective), oldest first: what CortexAuthority8366's walk-forward reads. The score is the tail EV
     * the bucket was read on for a runner lane (when recorded), else the calibrated edge.
     */
    fun outcomeDueAt8392(atMs: Long): Long = atMs + FIRST_LABEL_MS_8322

    fun scoredRows8366(lane: String, runner: Boolean, scoreVersion: Int? = null, setup: String? = null): List<CortexAuthority8366.Row8366> {
        return decisions.filter { it.graded && it.lane == lane &&
            (scoreVersion == null || it.scoreVersion8372 == scoreVersion) && (setup == null || it.setup == setup) }
            .sortedBy { it.atMs }
            .distinctBy { it.episode }
            .map { CortexAuthority8366.Row8366(it.atMs,
                if (it.scoreVersion8372 == 0 && runner && it.tailEv8324.isFinite()) it.tailEv8324 else it.predictedEdgePct,
                if (!it.lost && it.executablePct.isFinite()) objectivePct8322(it) - offsetFor8372(it) else Double.NaN,
                it.bucket, if (it.executablePct.isFinite()) objectiveAvailableAt8322(it) else 0L,
                it.outcomeDueAtMs8394.takeIf { due -> due > 0L } ?: (it.atMs + FIRST_LABEL_MS_8322), it.incumbent8506) }
    }

    /** The same frozen, executable current-predictor cohorts used by the visible verdict row and authority.
     * Historical observations remain in the book; they are not reclassified as predictions made by a new scorer. */
    fun bucketStats8372(lane: String, setup: String? = null, scoreVersion: Int? = 1): Array<CortexLedger7885.Stat> {   // V5.0.8418: null = every version
        val out = Array(CortexScoreboard7885.Bucket.values().size) {
            CortexLedger7885.Stat(Double.POSITIVE_INFINITY, CortexLedger7885.RUNNER_GROSS_PCT)
        }
        for (r in decisions) {
            if (!r.graded || r.lost || r.lane != lane || (scoreVersion != null && r.scoreVersion8372 != scoreVersion) ||
                !r.executablePct.isFinite() || (setup != null && r.setup != setup)) continue
            val st = out.getOrNull(r.bucket) ?: continue
            val net = objectivePct8322(r) - offsetFor8372(r)
            if (net.isFinite()) st.add(net, objectiveGross8324(r) >= CortexLedger7885.RUNNER_GROSS_PCT, r.witnessed8324)
        }
        return out
    }

    /** V5.0.8324 — one graded decision's ranking row: what the Cortex predicted and what the lane objective then paid. */
    class RankRow8324(val predicted: Double, val tailEv: Double, val objective: Double, val bucket: Int, val admitted: Boolean)

    /** V5.0.8324 — the graded (executable, first-of-episode, on-time) decisions of [lane] as ranking rows, oldest first. */
    fun rankRows8324(lane: String): List<RankRow8324> =
        decisions.filter { it.graded && !it.lost && it.lane == lane && it.executablePct.isFinite() }
            .sortedBy { it.atMs }
            .map { RankRow8324(it.predictedEdgePct, it.tailEv8324, objectivePct8322(it) - offsetFor8372(it), it.bucket, it.admitted) }

    /**
     * V5.0.8324 — the pond of [lane] for CortexTailEv8324: every graded decision's executable-net objective (raw) and its
     * cohort's per-label plausibility cap, oldest first.
     */
    fun pondRows8324(lane: String): Pair<List<Double>, List<Double>> {
        val rs = decisions.filter { it.graded && !it.lost && it.lane == lane && it.executablePct.isFinite() }.sortedBy { it.atMs }
        return rs.map { objectivePct8322(it) - offsetFor8372(it) } to rs.map { it.labelCap8187() }
    }

    /**
     * V5.0.8325 §COPY_ON_READ — every lane's ranking rows in ONE pass (the Cortex copies them under its lock and ranks them
     * outside it, cached). Same rows and order as [rankRows8324].
     */
    fun rankRowsByLane8325(scoreVersion: Int? = null): Map<String, List<RankRow8324>> {
        val by = HashMap<String, ArrayList<CortexGradeRecord8144>>()
        for (d in decisions) if (d.graded && !d.lost && d.executablePct.isFinite() && (scoreVersion == null || d.scoreVersion8372 == scoreVersion)) by.getOrPut(d.lane) { ArrayList() }.add(d)
        return by.mapValues { (lane, rs) ->
            rs.sortedBy { it.atMs }.map { RankRow8324(it.predictedEdgePct, if (it.scoreVersion8372 >= 1) Double.NaN else it.tailEv8324, objectivePct8322(it) - offsetFor8372(it), it.bucket, it.admitted) }
        }
    }

    /** V5.0.8325 — one lane's pond inputs copied for a computation outside the owner's lock: values, caps, witness flags. */
    internal class PondRows8325(val values: List<Double>, val caps: List<Double>, val witnessed: List<Boolean>)

    /** V5.0.8325 — every lane's [pondRows8324] / [pondWitness8324] in ONE pass (same rows and order). */
    internal fun pondRowsByLane8325(): Map<String, PondRows8325> {
        val by = HashMap<String, ArrayList<CortexGradeRecord8144>>()
        for (d in decisions) if (d.graded && !d.lost && d.executablePct.isFinite()) by.getOrPut(d.lane) { ArrayList() }.add(d)
        return by.mapValues { (lane, rs0) ->
            val rs = rs0.sortedBy { it.atMs }
            PondRows8325(rs.map { objectivePct8322(it) - offsetFor8372(it) }, rs.map { it.labelCap8187() }, rs.map { it.witnessed8324 })
        }
    }

    /** V5.0.8324 — the provenance flags of [pondRows8324]'s rows (same order). */
    fun pondWitness8324(lane: String): List<Boolean> =
        decisions.filter { it.graded && !it.lost && it.lane == lane && it.executablePct.isFinite() }.sortedBy { it.atMs }.map { it.witnessed8324 }

    /** V5.0.8324 — record [id]'s current label provenance. */
    fun markWitness8324(id: String, witnessed: Boolean): Boolean {
        val r = byId[id] ?: return false
        // Legacy restoration only. New accepted outcomes carry their own immutable proof.
        if (r.firstOutcomeProof8395.isNotBlank() || r.revisedOutcomeProof8395.isNotBlank()) return false
        r.witnessed8324 = witnessed
        return true
    }

    /** V5.0.8324 — the newest labelled decision of [episode] ("mint|LANE"): the one a labeler revision belongs to. */
    fun latestLabelled8324(episode: String): CortexGradeRecord8144? =
        decisions.asReversed().firstOrNull { it.kind == 'D' && it.episode == episode && it.observedNetPct.isFinite() }

    /** Observed values of every labelled decision in [lane] for [bucket], hygiene ignored (the raw cohort). */
    fun observedSeries(lane: String, bucket: Int): List<Double> =
        decisions.filter { it.kind == 'D' && !it.lost && it.lane == lane && it.bucket == bucket && it.observedNetPct.isFinite() }
            .sortedBy { it.atMs }.map { it.capped8187(it.observedNetPct) }  // V5.0.8187

    /**
     * V5.0.8187 — the realised-vs-label shortfall of [lane] in [mode]: every closed trade paired with the admitted decision
     * that opened it (same coin and lane, decided at most [maxBeforeMs] before the open), label (capped) minus the realised
     * whole-position return. Returns [pairs, mean shortfall %]; a positive shortfall means the labels promised more than
     * the trades banked (entry chase, fills, costs at the ticket, the exits actually run).
     */
    fun pairedShortfall8187(lane: String, mode: String, maxBeforeMs: Long = 15L * 60_000L): DoubleArray {
        var n = 0; var sum = 0.0
        for (t in trades.values) {
            if (!t.realisedPct.isFinite() || !t.mode.equals(mode, true) || (t.ownerLane.ifBlank { t.lane }) != lane) continue
            val d = decisions.asReversed().firstOrNull {
                it.kind == 'D' && it.admitted && it.episode == t.episode && t.atMs - it.atMs in 0L..maxBeforeMs && it.observedNetPct.isFinite()
            } ?: continue
            n++; sum += d.capped8187(d.observedNetPct) - t.realisedPct
        }
        return doubleArrayOf(n.toDouble(), if (n > 0) sum / n else 0.0)
    }

    /** V5.0.8187 — every lane with a decision or trade record (the executable offsets are refreshed for these). */
    fun lanes8187(): Set<String> = (decisions.map { it.lane } + trades.values.map { it.ownerLane.ifBlank { it.lane } }).filter { it.isNotBlank() }.toSet()

    /** V5.0.8187 — (setup -> [closes, mean realised %]) of [lane]'s attributed realised closes in [mode], each capped. */
    fun realisedBySetup8187(lane: String, mode: String): Map<String, DoubleArray> =
        trades.values.filter { it.realisedPct.isFinite() && it.ownerLane == lane && it.ownerSetup.isNotBlank() && it.mode.equals(mode, true) }
            .groupBy { it.ownerSetup }
            .mapValues { (_, rs) -> doubleArrayOf(rs.size.toDouble(), rs.sumOf { com.lifecyclebot.engine.truth.RobustLabelRead8185.clampLabel8187(it.realisedPct) } / rs.size) }

    /** V5.0.8187 — the executable series as stored (pre-8187 records kept their uncapped values; the screen shows both). */
    fun executableSeriesRaw8187(lane: String, bucket: Int): List<Double> =
        decisions.filter { it.graded && !it.lost && it.lane == lane && it.bucket == bucket && it.executablePct.isFinite() }
            .sortedBy { it.atMs }.map { it.executablePct }

    /** V5.0.8187 — the same observed series read raw (the screen shows raw beside robust where they differ). */
    fun observedSeriesRaw8187(lane: String, bucket: Int): List<Double> =
        decisions.filter { it.kind == 'D' && !it.lost && it.lane == lane && it.bucket == bucket && it.observedNetPct.isFinite() }
            .sortedBy { it.atMs }.map { it.observedNetPct }

    /**
     * V5.0.8187 — the composition of [lane] x [bucket]'s executable first-of-episode decisions: [labelled on time, lost
     * (no label), late first price, late voter read]. The walk-forward reads the first; the resolved share all four.
     */
    fun cohortCounts8187(lane: String, bucket: Int): IntArray {
        val out = IntArray(4)
        for (r in decisions) {
            if (!r.evidence8187 || r.lane != lane || r.bucket != bucket) continue
            when {
                r.lost -> out[1]++
                r.lateEntry8153 -> out[2]++
                r.lateRead8187 -> out[3]++
                r.observedNetPct.isFinite() -> out[0]++
            }
        }
        return out
    }

    /**
     * V5.0.8187 — an admitted decision of [mint] in [lane] made at most [maxBeforeMs] before [openedAtMs] (and not after it), in
     * [mode] when the record knows its mode: the entry verdict a close can be bound to when no entry read was bound.
     */
    fun admittedDecision8187(mint: String, lane: String, mode: String, openedAtMs: Long, maxBeforeMs: Long): CortexGradeRecord8144? =
        decisions.asReversed().firstOrNull {
            it.kind == 'D' && it.admitted && it.episode == "$mint|$lane" && openedAtMs - it.atMs in 0L..maxBeforeMs &&
                (it.mode.isBlank() || it.mode.equals(mode, true))
        }

    /** Labelled / (labelled + lost) over the executable first-of-episode decisions of [lane] x [bucket]; 1 when none. */
    fun resolvedShare(lane: String, bucket: Int, setup: String? = null, scoreVersion: Int? = null): Double {
        var ok = 0; var lost = 0
        for (r in decisions) {
            if (r.kind != 'D' || !r.executable || r.repeat || r.shadowExit8418 || r.lane != lane || r.bucket != bucket || (setup != null && r.setup != setup) ||
                (scoreVersion != null && r.scoreVersion8372 != scoreVersion)) continue
            // V5.0.8187 — a late voter read is neither resolved nor lost: its label came, its verdict was read too late to
            // count (the lag is queue timing, not outcome), so it leaves the cohort instead of dragging the share down.
            if (r.lateRead8187 && !r.lost && !r.lateEntry8153) continue
            if (r.flat8322 && !r.lost && !r.lateEntry8153) continue  // V5.0.8322 — a flat mark resolves nothing and loses nothing
            if (r.lost || r.lateEntry8153) lost++ else if (r.observedNetPct.isFinite()) ok++  // V5.0.8153 — a late-priced label resolves nothing
        }
        return if (ok + lost == 0) 1.0 else ok.toDouble() / (ok + lost)
    }

    /**
     * Realised closes OWNED by [lane] (and [setup] when given — attributed trades only), [bucket] / [mode] when given,
     * oldest first.
     */
    fun realisedSeries(lane: String, setup: String?, bucket: Int?, mode: String? = null): List<Double> =
        trades.values.filter {
            it.realisedPct.isFinite() && it.ownerLane == lane && (setup == null || it.ownerSetup == setup) &&
                (bucket == null || it.bucket == bucket) && (mode == null || it.mode.equals(mode, true))
        }.sortedBy { it.atMs }.map { it.realisedPct }

    data class Cell8144(val key: String, val bucket: Int, val n: Int, val mean: Double, val se: Double, val realisedN: Int, val realisedMean: Double)

    /** Executable stats per exact grade key x bucket (n >= [minN]), with the realised closes of the same key. */
    fun cells(minN: Int): List<Cell8144> {
        val realised = trades.values.filter { it.realisedPct.isFinite() && it.ownerSetup.isNotBlank() }
            .groupBy { "${it.ownerLane}|${it.ownerSetup}|${it.regime}|${it.timing}|${it.costBand}|${it.cohort}#${it.bucket}" }
        return decisions.filter { it.graded && !it.lost && it.executablePct.isFinite() }.groupBy { it.key() + "#" + it.bucket }
            .mapNotNull { (k, rs) ->
                if (rs.size < minN) null else {
                    val s = CortexWalkForward8144.stat8144(rs.map { objectivePct8322(it) - offsetFor8372(it) })
                    val rr = CortexWalkForward8144.stat8144(realised[k].orEmpty().map { it.realisedPct })
                    Cell8144(k.substringBefore('#'), rs.first().bucket, s.n, s.mean, s.se, rr.n, rr.mean)
                }
            }
    }

    // ── encoding (control separators never occur in cleaned text) ──
    private fun clean(s: String): String = s.filterNot { it == FS || it == RS }
    // Persistence is a numerical wire format, not a display. Rounding changed the
    // frozen outcomes while their proofs retained full precision, and Formatter
    // allocated once per scalar across the entire restored grade book.
    private fun num(v: Double): String = if (v.isFinite()) v.toString() else ""
    private fun dbl(s: String?): Double = s?.toDoubleOrNull() ?: Double.NaN

    private fun encodeOne(r: CortexGradeRecord8144): String = listOf(
        r.kind.toString(), clean(r.id), clean(r.episode), r.atMs.toString(), clean(r.lane), clean(r.setup), clean(r.regime),
        clean(r.timing), clean(r.costBand), clean(r.cohort), r.bucket.toString(), num(r.predictedEdgePct),
        if (r.admitted) "1" else "0", if (r.executable) "1" else "0", if (r.repeat) "1" else "0",
        num(r.observedNetPct), num(r.observedGrossPct), num(storedExecutable8418(r.executablePct, r.heldExecutable8418)), if (r.lost) "1" else "0",
        num(r.realisedPct), clean(r.ownerLane), clean(r.ownerSetup), clean(r.attribution), clean(r.mode),
        if (r.lateEntry8153) "1" else "0",
        if (r.lateRead8187) "1" else "0",
        // V5.0.8322 — the later-horizon executable value and when it became knowable survive a restart; the flat-mark flag.
        num(storedExecutable8418(r.executableRevisedPct, r.heldRevised8418)), r.revisedAvailableAtMs.toString(), if (r.flat8322) "1" else "0",
        // V5.0.8324 — the objective's gross (first / revised) and the decision-time tail EV.
        num(r.firstGross8324), num(r.revisedGross8324), num(r.tailEv8324), if (r.witnessed8324) "1" else "0", "INDEPENDENT_CURVE_8365",
        // Exact double precision: a rounded decay stamp does not match its isotonic pair after restart.
        r.rawEdge8371.takeIf { it.isFinite() }?.toString().orEmpty(),
        r.laneMean8371.takeIf { it.isFinite() }?.toString().orEmpty(),
        r.calStamp8371.takeIf { it.isFinite() }?.toString().orEmpty(),
        r.scoreVersion8372.toString(), clean(r.outcomeSource8372), r.firstAvailableAtMs8372.toString(),
        clean(r.outcomeKind8394), r.outcomeDueAtMs8394.toString(),
        clean(r.firstOutcomeProof8395), clean(r.revisedOutcomeProof8395), clean(r.modelContribution8395), clean(r.disposition8395),
        // V5.0.8418 — how many later-horizon revisions the record took survives a restart (it restarted at 0).
        r.revisions8272.toString(), r.incumbent8506?.toString().orEmpty(),
    ).joinToString(FS.toString())

    internal fun detached8386(): CortexGradeBook8144 = CortexGradeBook8144(maxDecisions, maxTrades).also { out ->
        decisions.forEach { r -> val v = r.detached8386(); out.decisions.add(v); out.byId[v.id] = v }
        trades.forEach { (k, v) -> out.trades[k] = v.detached8386() }
        out.lastGraded.putAll(lastGraded)
    }

    fun encode(): String = (decisions + trades.values).joinToString(RS.toString()) { encodeOne(it) }

    /** Restores an encoded book; unreadable rows are skipped. Replaces the current contents. */
    fun decode(s: String?) {
        if (s.isNullOrBlank()) return
        decisions.clear(); byId.clear(); lastGraded.clear(); trades.clear()
        for (row in s.split(RS)) {
            val f = row.split(FS)
            // V5.0.8153 — 25 fields (late-entry flag); a 24-field row from 8146 reads as on time.
            // V5.0.8187 — 26 fields (late voter read); a 25-field row reads as on time.
            // V5.0.8322 — 29 fields (revised executable, its availability, flat mark); 24..26-field rows read as before.
            // V5.0.8324 — 32 fields (objective gross first / revised, tail EV); 24..29-field rows read as before.
            // V5.0.8418 — 47 fields (revision count); 24..46-field rows read with the count unknown-as-0 they always had.
            // V5.0.8506 adds the frozen native decision; all earlier rows remain readable.
            if (f.size !in 24..48 || f[0].length != 1 || f[1].isBlank()) continue
            val at = f[3].toLongOrNull() ?: continue
            val r = CortexGradeRecord8144(f[0][0], f[1], f[2], at, f[4], f[5], f[6], f[7], f[8], f[9],
                f[10].toIntOrNull() ?: 1, dbl(f[11]), f[12] == "1", f[13] == "1", f[14] == "1")
            r.observedNetPct = dbl(f[15]); r.observedGrossPct = dbl(f[16]); r.executablePct = dbl(f[17]); r.lost = f[18] == "1"
            r.realisedPct = dbl(f[19]); r.ownerLane = f[20]; r.ownerSetup = f[21]; r.attribution = f[22]; r.mode = f[23]
            r.lateEntry8153 = f.getOrNull(24) == "1"
            r.lateRead8187 = f.getOrNull(25) == "1"
            r.executableRevisedPct = dbl(f.getOrNull(26)); r.revisedAvailableAtMs = f.getOrNull(27)?.toLongOrNull() ?: 0L
            r.flat8322 = f.getOrNull(28) == "1"
            r.firstGross8324 = dbl(f.getOrNull(29)); r.revisedGross8324 = dbl(f.getOrNull(30)); r.tailEv8324 = dbl(f.getOrNull(31))
            r.witnessed8324 = f.getOrNull(32) == "1" && f.getOrNull(33) == "INDEPENDENT_CURVE_8365" // Old cap-only proof does not carry forward
            r.rawEdge8371 = dbl(f.getOrNull(34))
            r.laneMean8371 = dbl(f.getOrNull(35))
            r.calStamp8371 = dbl(f.getOrNull(36))
            r.scoreVersion8372 = f.getOrNull(37)?.toIntOrNull() ?: 0
            r.outcomeSource8372 = f.getOrNull(38)?.takeIf { it == "SHADOW_EXIT" } ?: "FORWARD"
            r.firstAvailableAtMs8372 = f.getOrNull(39)?.toLongOrNull() ?: 0L
            r.outcomeKind8394 = f.getOrNull(40) ?: "FORWARD"
            r.outcomeDueAtMs8394 = f.getOrNull(41)?.toLongOrNull() ?: 0L
            r.firstOutcomeProof8395 = f.getOrNull(42).orEmpty(); r.revisedOutcomeProof8395 = f.getOrNull(43).orEmpty()
            r.modelContribution8395 = f.getOrNull(44).orEmpty(); r.disposition8395 = f.getOrNull(45) ?: "LEGACY"
            r.incumbent8506 = f.getOrNull(47)?.toBooleanStrictOrNull()
            r.revisions8272 = f.getOrNull(46)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            if (r.lateEntry8153 || r.lateRead8187 || r.flat8322) { r.executablePct = Double.NaN; r.executableRevisedPct = Double.NaN }
            // V5.0.8388 — historical rows whose unwitnessed executable value is physically implausible (8385 SHITCOIN strong
            // cohort mean +3.3e10 %) are read as observed-only: they stay in the book, never in a graded cohort or authority.
            if (r.kind == 'D') sanitize8388(r, "RESTORE")
            when (r.kind) {
                'D' -> if (!byId.containsKey(r.id)) { decisions.add(r); byId[r.id] = r; noteGraded(r) }
                'T' -> trades[r.id] = r
            }
        }
        while (decisions.size > maxDecisions) byId.remove(decisions.removeAt(0).id)
        revision++
    }

    /**
     * V5.0.8388 — pure: an executable label value no independent curve witnessed that exceeds [IMPLAUSIBLE_CAP_MULT_8388] x
     * its cohort's plausibility cap (RobustLabelRead8185: 1000 % / 300 % large caps) is a basis / decimals / venue defect,
     * not a return. Witnessed values are never refused (owner directive 8072: no win caps on real runners).
     */
    fun implausible8388(valuePct: Double, capPct: Double, witnessed: Boolean): Boolean =
        valuePct.isFinite() && !witnessed && capPct.isFinite() && capPct > 0.0 && valuePct > capPct * IMPLAUSIBLE_CAP_MULT_8388

    private fun sanitize8388(r: CortexGradeRecord8144, stage: String) {
        val cap = r.labelCap8187()
        fun witnessed(raw: String, value: Double, gross: Double, available: Long): Boolean {
            if (raw.isBlank()) return r.witnessed8324 // preserved legacy evidence, not a newly created receipt
            val proof = CortexOutcomeProof8395.decode8395(raw) ?: return false
            val executable = try { org.json.JSONObject(raw).getDouble("exec") } catch (_: Exception) { return false }
            return proof.decisionId == r.id && proof.grossPct.toBits() == gross.toBits() && executable.toBits() == value.toBits() &&
                proof.observedAtMs >= r.atMs && proof.observedAtMs <= available && proof.witnessed8395()
        }
        val firstWitness = witnessed(r.firstOutcomeProof8395,r.executablePct,r.firstGross8324,r.firstAvailableAtMs8372)
        val revisedWitness = witnessed(r.revisedOutcomeProof8395,r.executableRevisedPct,r.revisedGross8324,r.revisedAvailableAtMs)
        // V5.0.8418 — held, not destroyed: the stored values survive every save (storedExecutable8418) and re-qualify on a witness.
        if (implausible8388(r.executablePct, cap, firstWitness)) {
            noteImplausible8388(r, r.executablePct, stage)
            r.heldExecutable8418 = r.executablePct; r.executablePct = Double.NaN
            if (r.executableRevisedPct.isFinite()) { r.heldRevised8418 = r.executableRevisedPct; r.executableRevisedPct = Double.NaN }
        }
        else if (implausible8388(r.executableRevisedPct, cap, revisedWitness)) {
            noteImplausible8388(r, r.executableRevisedPct, stage)
            r.heldRevised8418 = r.executableRevisedPct; r.executableRevisedPct = Double.NaN
        }
    }

    /** Pure (V5.0.8418): the executable value a save writes — the held (refused, kept) value when one is held, else the live one. */
    internal fun storedExecutable8418(live: Double, held: Double): Double = if (held.isFinite()) held else live

    private fun noteImplausible8388(r: CortexGradeRecord8144, v: Double, stage: String) {
        implausibleRefused8388++
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CORTEX_LABEL_IMPLAUSIBLE_REFUSED_8388_$stage")
            com.lifecyclebot.engine.ForensicLogger.lifecycle("CORTEX_LABEL_IMPLAUSIBLE_REFUSED_8388",
                "stage=$stage lane=${r.lane} cohort=${r.cohort.take(40)} id=${r.id.take(40)} value=${"%.1f".format(java.util.Locale.US, v)} cap=${r.labelCap8187()} witnessed=${r.witnessed8324} action=observed_only_not_graded")
        } catch (_: Throwable) {}
    }

    /** V5.0.8388 — implausible executable values refused (restore + live labels) since boot. */
    @Volatile var implausibleRefused8388: Long = 0L
        private set

    companion object {
        /** V5.0.8388 — an unwitnessed executable label above this multiple of its cohort cap is a defect, not a return. */
        internal const val IMPLAUSIBLE_CAP_MULT_8388 = 10.0
        private const val FS = '\u001F'
        private const val RS = '\u001E'
        /** V5.0.8322 — the first executable label is booked five minutes after the decision. */
        private const val FIRST_LABEL_MS_8322 = 5L * 60_000L
    }
}
