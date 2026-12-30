package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7877 §ONLY_TRADE_WHAT_THE_BOT_PREDICTS_PAYS.
 *
 * Operator: "realistically we are only meant to be making trades that the bot
 * predicts makes money."
 *
 * 5.0.7876 live: canonical n=149 WR 28.2% PF 0.04; forward labels admitted60
 * net -6.4% (n=300) against refused60 net -2.4% (n=3150) — the live selection
 * was worse than the trades it skipped. LivePivotAuthority7876 already held
 * evidence-negative lanes to paper, but only while a loss limit was breached,
 * and only at lane resolution.
 *
 * This gate is always on in LIVE. A live entry proceeds only when there is a
 * measured, net-of-cost prediction that it pays:
 *
 *   1. the candidate's own forward-label cell (source | lane | mcap | age) has
 *      [CELL_MIN_N]+ 60-minute labels and mean minus one standard error is
 *      above [LIVE_MARGIN_PCT] (labels are already net of round-trip cost; the
 *      margin covers live slippage and latency the labels do not see), or
 *   2. the cell is thin and the lane's own evidence is PROVEN under
 *      LivePivotAuthority7876.verdict (live record, lane labels, or paper above
 *      its cost margin).
 *
 * A cell proven below the margin refuses even when the lane is proven: the
 * narrower evidence wins, and that cell trades paper/shadow until its numbers
 * turn — no code change, no operator toggle. V5.0.7880: a candidate with no
 * measured cell yet explores LIVE (a fresh install has no labels at all), so
 * the gate refuses only what the bot has measured to lose. Exits are never
 * touched here.
 */
object LiveEdgeGate7877 {
    internal fun admittedSetup(admission: CandidateAdmission8136.Decision8136?, classified: () -> String?): String? =
        if (admission?.admitted == true && admission.specific) admission.chosenSetup else classified()

    /** Only the exact lifecycle prior evaluated by admission is already resolved.
     * Setup loss, execution costs and a changed lifecycle remain independent checks. */
    internal fun stagePriorAlreadyResolved(admission: CandidateAdmission8136.Decision8136?, lane: String, prior: String): Boolean {
        if (admission?.admitted != true) return false
        if (admission.nativePhaseWitness8528 && admission.evaluatedStage == "NO_SETUP" &&
            admission.evaluatedEntryWait == "NO_PHASE_TRIGGER" &&
            prior == "STAGE_LANE_MISFIT_7928_${lane}_NO_SETUP") return true
        // V5.0.8535 §P0-03 — the fired setup's own rebound clock settled the DUMPING / PEAK_EXHAUSTION misfit it was judged on;
        // a PROVEN-losing stage record for the lane is measured evidence and still binds below.
        if (admission.strategyClockWitness8535 && admission.evaluatedEntryWait == "NO_RECLAIM" &&
            admission.evaluatedStage in setOf("DUMPING", "PEAK_EXHAUSTION") &&
            prior == "STAGE_LANE_MISFIT_7928_${lane}_${admission.evaluatedStage}") return true
        return admission.specific && admission.evaluatedStage.isNotBlank() &&
            !admission.evaluatedStage.equals("UNKNOWN", true) &&
            prior == "STAGE_PROVEN_LOSING_7928_${lane}_${admission.evaluatedStage}"
    }

    private const val CELL_MIN_N = 30
    private const val LIVE_MARGIN_PCT = 2.0
    /**
     * V5.0.7878 — runner lanes (MOONSHOT, sniper, shitcoin ...) are judged on
     * the label mean itself (already net of the round-trip cost at a $5 ticket):
     * their payoff is a 10-20% runner tail, so a lower 60-minute mean with a
     * fat right tail is the profile, not a defect.
     */
    private const val RUNNER_MARGIN_PCT = 0.0
    private const val PROVEN_NEGATIVE_PCT = -2.0
    /**
     * V5.0.7879 — the tail test. 5.0.7878 on device: PLANWAIT_LAUNCH_REFUSED
     * (n=1043, mean +3.1% net, runner-rate 15%) was overruled 0 times, and
     * MOONSHOT was refused 1,233 times, because mean minus one standard error
     * could not clear zero: the +500% runners that make the mean also blow up
     * the standard error. For a low-win-rate, big-tail lane that is the profile,
     * not noise. A cohort with [TAIL_MIN_N]+ labels, a positive net mean and at
     * least [TAIL_MIN_RUNNER_RATE] of its tokens reaching +50% inside the hour
     * is tradeable on its point estimate.
     */
    private const val TAIL_MIN_N = 100
    private const val TAIL_MIN_RUNNER_RATE = 0.10

    enum class Source { CELL, LANE, NONE }

    /**
     * Pure (V5.0.8022): a cell whose observations mostly LOST their mark before the read is not a measurement
     * of the coins in it — it is a measurement of the few that survived. 8018: CRYPTO_ALT's one cell
     * (XASSET_CRYPTO_ALT_CRYPTO | MC_UNKNOWN | AGE_UNKNOWN) read +14.6% on 97 labels with 69 more lost, and
     * the gate admitted 49 live buys on it (the lane's realised record: 122 closes, -6.65% a trade, -0.69 SOL).
     * Under [MIN_RESOLVED_SHARE_7944] resolved, the cell refuses instead of admitting.
     */
    fun mostlyUnpriced8022(cell: ForwardReturnLabeler7731.CellStat?): Verdict? =
        if (cell != null && cell.n60 >= CELL_MIN_N && cell.resolvedShare < MIN_RESOLVED_SHARE_7944)
            Verdict(false, Source.CELL, Double.NaN, "CELL_MOSTLY_UNPRICED_8022_${(cell.resolvedShare * 100).toInt()}PCT_RESOLVED")
        else null

    data class Verdict(val allow: Boolean, val source: Source, val edgePct: Double, val why: String)

    /**
     * Pure (V5.0.8290): a measured cell whose stored mean is impossible under the plausibility cap (OUTLIER_SUSPECT_8185)
     * refuses instead of admitting: its 8185 read is the winsorised UPPER bound, which the runner-tail test admitted on its
     * point estimate, and a record of basis errors is not a prediction that a live buy pays. Never "unmeasured" either
     * (that would explore it live as NONE).
     */
    fun outlierSuspect8290(cell: ForwardReturnLabeler7731.CellStat?): Verdict? =
        if (cell != null && cell.n60 >= CELL_MIN_N && cell.outlierSuspect8185)
            Verdict(false, Source.CELL, Double.NaN, "CELL_OUTLIER_SUSPECT_8290")
        else null

    private val allowed = ConcurrentHashMap<String, AtomicLong>()
    private val refused = ConcurrentHashMap<String, AtomicLong>()

    /**
     * Pure. [cell] is the candidate's forward-label cell (null when unseen);
     * [laneProven] is LivePivotAuthority7876's lane verdict == PROVEN.
     */
    fun judge(cell: ForwardReturnLabeler7731.CellStat?, laneProven: Boolean, marginPct: Double = LIVE_MARGIN_PCT): Verdict {
        mostlyUnpriced8022(cell)?.let { return it }
        outlierSuspect8290(cell)?.let { return it }
        if (cell != null && cell.n60 >= CELL_MIN_N) {
            val se = if (cell.stderr60Pct.isFinite()) cell.stderr60Pct else Double.POSITIVE_INFINITY
            val lower = cell.meanNet60Pct - se
            // A launch cell's runners pay after the hour (7769): the 4-hour mean
            // may carry a cell whose 60-minute floor is under the margin.
            val lower240 = if (cell.n240 >= CELL_MIN_N) cell.meanNet240Pct - (if (se.isFinite()) se else 0.0) else Double.NEGATIVE_INFINITY
            val best = maxOf(lower, lower240)
            return if (best > marginPct) {
                Verdict(true, Source.CELL, best, "CELL_EDGE_${"%.1f".format(best)}PCT")
            } else {
                Verdict(false, Source.CELL, best, "CELL_EDGE_BELOW_MARGIN_${"%.1f".format(best)}PCT")
            }
        }
        // V5.0.7880 — no measurement is not a negative measurement. On a fresh
        // install every store is empty (5.0.7879: cells=0/0, observed=0) and the
        // 7877 rule "no predicted edge, no trade" refused every candidate the
        // bot saw (MOONSHOT 1,589, CASHGEN 462, SHITCOIN 341 ...), so it could
        // never make the labels that would have let it trade. Operator: "it has
        // to be tuned or traded from a trade one mindset." An unmeasured cell
        // trades (route-minimum, every other gate still applies) and is refused
        // only once its own labels say it loses.
        return if (laneProven) Verdict(true, Source.LANE, 0.0, "LANE_PROVEN_7876")
        else Verdict(true, Source.NONE, 0.0, "EXPLORE_UNMEASURED")
    }

    /**
     * Pure. V5.0.7878 — a runner-lane candidate is judged on the best measured
     * cohort it actually belongs to: its own cell, and the plan cohort its tape
     * puts it in right now (PLANWAIT_<read>, PLANWAIT_LAUNCH_<verdict>). 5.0.7876:
     * MOONSHOT's own picks n=65 net -14.6% runner-rate 2%, while the fresh
     * launches the selector refused (PLANWAIT_LAUNCH_REFUSED) were n=1043 net
     * +3.1% runner-rate 15% — the tail the lane exists for was in the cohort it
     * was not allowed to buy. Its own cell proven clearly negative still refuses.
     */
    fun judgeRunner(cell: ForwardReturnLabeler7731.CellStat?, cohorts: List<ForwardReturnLabeler7731.CellStat?>, laneProven: Boolean): Verdict {
        mostlyUnpriced8022(cell)?.let { return it }
        outlierSuspect8290(cell)?.let { return it }
        if (cell != null && cell.n60 >= CELL_MIN_N) {
            val se = if (cell.stderr60Pct.isFinite()) cell.stderr60Pct else 0.0
            val late = cell.n240 >= CELL_MIN_N && cell.meanNet240Pct >= 0.0
            if (cell.meanNet60Pct + se < PROVEN_NEGATIVE_PCT && !late) {
                return Verdict(false, Source.CELL, cell.meanNet60Pct + se, "RUNNER_CELL_PROVEN_NEGATIVE_${"%.1f".format(cell.meanNet60Pct)}PCT")
            }
        }
        // V5.0.8290 — an outlier-suspect cohort is not a measurement either way (its point mean is the winsorised upper bound).
        val measured = (listOf(cell) + cohorts).filterNotNull().filter { it.n60 >= CELL_MIN_N && !it.outlierSuspect8185 }
        if (measured.isEmpty()) return judge(null, laneProven, RUNNER_MARGIN_PCT)
        val verdicts = measured.map { runnerVerdict(it) }
        val best = verdicts.firstOrNull { it.allow } ?: verdicts.maxByOrNull { it.edgePct }!!
        if (best.allow) return best.copy(why = "RUNNER_" + best.why)
        // V5.0.7880 — a runner lane is refused only when every measured cohort it
        // sits in is provably losing (mean plus one standard error below zero).
        // A measured-but-uncertain cohort keeps exploring: the tail needs shots.
        val provenLosing = measured.all { m ->
            val se = if (m.stderr60Pct.isFinite()) m.stderr60Pct else 0.0
            m.meanNet60Pct + se < 0.0 && !(m.n240 >= CELL_MIN_N && m.meanNet240Pct >= 0.0)
        }
        return if (provenLosing) best.copy(why = "RUNNER_COHORT_PROVEN_LOSING")
        else Verdict(true, Source.NONE, best.edgePct, "RUNNER_EXPLORE_UNCERTAIN")
    }

    /** Pure: one measured cohort under the runner bar — mean-se, or the tail test. */
    private fun runnerVerdict(stat: ForwardReturnLabeler7731.CellStat): Verdict {
        val v = judge(stat, false, RUNNER_MARGIN_PCT)
        if (v.allow) return v
        if (stat.n60 >= TAIL_MIN_N && stat.meanNet60Pct > RUNNER_MARGIN_PCT && stat.runnerRate60 >= TAIL_MIN_RUNNER_RATE) {
            return Verdict(true, Source.CELL, stat.meanNet60Pct,
                "TAIL_EV_${"%.1f".format(stat.meanNet60Pct)}PCT_RUN${(stat.runnerRate60 * 100).toInt()}")
        }
        return v
    }

    /** Pure: a runner lane's plan-wait cohort is evidence enough to overrule that wait. */
    fun runnerCohortAllows(stat: ForwardReturnLabeler7731.CellStat?): Boolean =
        stat != null && stat.n60 >= CELL_MIN_N && runnerVerdict(stat).allow

    /**
     * A historical refusal is a proposal, not proof of authority. Continue through the remaining current-data,
     * safety and economics checks when its exact mode/lane/setup/cohort has no complete durable path evidence.
     * Returning the qualified reason preserves that identity at the final consumer too. Paper policy is unchanged.
     */
    internal fun bindingReason9325(ts: TokenState, lane: String, reason: String, nowMs: Long, setup: String?,
                                  paper: Boolean, cohort: String? = null, mode: String? = if (paper) "PAPER" else "LIVE"): String? {
        if (paper) return reason
        val door = PerCoinTruth9256.door9256(reason) ?: return reason
        val qualified = if (cohort == null) reason else PerCoinTruth9256.contextualDoor9325(door, cohort) ?: return null
        return qualified.takeIf { PerCoinTruth9256.binds9256(it, ts.mint, lane, nowMs, setup, mode) }
    }

    /** A completed compatible LIVE proof is not demoted by the older pooled veto/rehearsal audit. */
    internal fun retainFinalProof9326(ts: TokenState, lane: String, reason: String, nowMs: Long, setup: String?): String? =
        reason.takeIf { PerCoinTruth9256.certified9325(it, ts.mint, lane, nowMs, setup, "LIVE") ||
            Rehearsal8339.doorBindsNow8342(it, lane) }

    /** A neutral learned read is not a positive cell proof; native signal and the remaining gates still decide. */
    internal fun historicalVerdict9325(ts: TokenState, lane: String, verdict: Verdict, nowMs: Long,
                                       setup: String?, mode: String?, cohort: String?): Verdict {
        if (verdict.allow) return verdict
        val effectiveMode = mode ?: PerCoinTruth9256.currentRecordMode9325()
        val qualified = bindingReason9325(ts, lane, verdict.why, nowMs, setup, effectiveMode.equals("PAPER", true), cohort, effectiveMode)
        return if (qualified == null) Verdict(true, Source.NONE, 0.0, "LEARNED_RECORD_ADVISORY_9325")
            else verdict.copy(why = qualified)
    }

    /** Evidence-qualified read for sizing and decisions; raw shape tallies remain in their diagnostic owner. */
    fun verdictFor(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis(),
                   setup9325: String? = null, mode9325: String? = null): Verdict {
        val l = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
        try { TradeShapeLearner7883.bindingRefusal9325(ts, l, nowMs, setup9325, mode9325) }
            catch (_: Throwable) { null }?.let { return Verdict(false, Source.CELL, 0.0, it) }
        // V5.0.7932 — a launch the ladder has proven is judged on the ladder (the trade
        // the plan will actually run), not on 60-minute hold cohorts.
        if (FreshLaunchSelector7737.ladderProven7932(ts, nowMs)) return Verdict(true, Source.CELL, 0.0, "LAUNCH_LADDER_PROVEN_7932")
        val cell = try { ForwardReturnLabeler7731.cellStatFor(ts, l, nowMs) } catch (_: Throwable) { null }
        // V5.0.7938 — a lane whose own forward labels are proven losing does not trade
        // live on a borrowed cohort. 5.0.7937 (hours live): MOONSHOT lane labels n=251
        // net -8.2% and live realised n=63 at -10%, admitted through the pooled
        // PLANWAIT_LAUNCH_NEGATIVE cohort (+3.3%) it does not trade like. Only the
        // candidate's own measured-positive cell (or the ladder, above) still admits.
        val laneStat7938 = try { ForwardReturnLabeler7731.laneStatFor7737(l) } catch (_: Throwable) { null }
        // V5.0.7948 — the plan cohort this tape puts the candidate in, when its own labels prove it pays.
        val cohort7948 by lazy { provenCohort7948(ts, nowMs) }
        // V5.0.7939 — a runner lane is judged on its runner setups, not its lane mean:
        // a fired playbook setup with a positive expected record still gets its shot.
        if (laneProvenLosing7938(laneStat7938) && !runnerSetupFires7939(ts, l, nowMs) &&
            com.lifecyclebot.engine.cortex.LaneGradeHorizon8406.refusalKept8418(l, "LANE_7938")) {   // V5.0.8418 (was 8408 wrongClockSpares8408)
            val own = judge(cell, false)
            // V5.0.7948 review — a pooled cross-lane cohort never overrules the lane's own proven loss
            // (the exact borrowed-cohort admission 7938 was written to stop).
            if (!(own.allow && own.source == Source.CELL)) {
                val raw = Verdict(false, Source.CELL, laneStat7938?.meanNet60Pct ?: 0.0, "LANE_PROVEN_LOSING_7938_${"%.1f".format(laneStat7938?.meanNet60Pct ?: 0.0)}PCT")
                val qualified = historicalVerdict9325(ts, l, raw, nowMs, setup9325, mode9325, laneStat7938?.key)
                if (!qualified.allow) return qualified
            }
        }
        val laneProven = try {
            LivePivotAuthority7876.laneVerdict(l, nowMs) == LivePivotAuthority7876.Evidence.PROVEN
        } catch (_: Throwable) { false }
        val runner = try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(l) } catch (_: Throwable) { false }
        val v = if (!runner) judge(cell, laneProven) else {
            val cohorts = try {
                TradePlan7739.runnerCohortKeys7878(ts, nowMs).map { ForwardReturnLabeler7731.laneStatFor7737(it) }
            } catch (_: Throwable) { emptyList() }
            judgeRunner(cell, cohorts, laneProven)
        }
        if (v.allow) return v
        val cohortIdentity = if (v.why == "RUNNER_COHORT_PROVEN_LOSING")
            (listOfNotNull(cell?.key) + TradePlan7739.runnerCohortKeys7878(ts, nowMs)).distinct().sorted().joinToString("|")
            else cell?.key
        val qualified = historicalVerdict9325(ts, l, v, nowMs, setup9325, mode9325, cohortIdentity)
        if (!qualified.allow && !(mode9325 ?: PerCoinTruth9256.currentRecordMode9325()).equals("PAPER", true) &&
            PerCoinTruth9256.certified9325(qualified.why, ts.mint, l, nowMs, setup9325, mode9325)) return qualified
        // V5.0.7948 — the candidate's own cell refused on fewer labels than the proven cohort it sits in.
        val cohort = cohort7948
        if (cohort != null && cohortOverrulesSmaller7948(cohort, cell?.n60 ?: 0)) {
            try { PipelineHealthCollector.labelInc("LIVE_EDGE_COHORT_PROVEN_7948_$l") } catch (_: Throwable) {}
            return Verdict(true, Source.CELL, cohort.meanNet60Pct, "COHORT_PROVEN_7948_${cohort.key.take(28)}")
        }
        // V5.0.7955 — the candidate's classified playbook setup holds graduated authority
        // (from 15 labels, LanePlaybook7907.setupFraction7955) on more labels than its own cell.
        val setup7955 = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.classifiedAuthority7955(ts, l, nowMs) } catch (_: Throwable) { null }
        // V5.0.8290 — graduated label authority admits only on a record that survives the realised shortfall (not suspect).
        if (setupAdmits7955(setup7955, cell?.n60 ?: 0, v.why) &&
            (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetupSurvives8290(ts, l, nowMs) } catch (_: Throwable) { false })) {
            try { PipelineHealthCollector.labelInc("LIVE_EDGE_SETUP_AUTHORITY_7955_$l") } catch (_: Throwable) {}
            return Verdict(true, Source.CELL, 0.0, "SETUP_AUTHORITY_7955_${"%.2f".format(setup7955?.getOrNull(0) ?: 0.0)}")
        }
        return qualified
    }

    /**
     * Pure (V5.0.7955): a classified setup's [authority, labels] admits over a refusal when
     * its authority is at least 0.5 and it rests on more labels than the candidate's cell.
     * A cell or cohort proven negative / losing keeps its refusal.
     */
    fun setupAdmits7955(auth: DoubleArray?, cellN: Int, refusedWhy: String): Boolean {
        if (auth == null || auth.size < 2) return false
        if (refusedWhy.contains("PROVEN_NEGATIVE") || refusedWhy.contains("PROVEN_LOSING")) return false
        return auth[0].isFinite() && auth[0] >= 0.5 && auth[1] > cellN.coerceAtLeast(0)
    }

    // ── V5.0.7948 §THE_LARGER_MEASURED_SAMPLE_DECIDES ──
    //
    // 5.0.7947 live: forward labels admitted n=13 mean -5.4% against refused n=156
    // +9.7% (earlier builds admitted -5.1% vs refused +5.3% on n=8,452), and the
    // refused cohort PLANWAIT_LAUNCH_NEGATIVE n=2,164 read +13.1%. A cohort proven
    // on its own labels was still refused downstream by smaller samples (a lane
    // NO_TRIGGER record n=40, a lane mean, a setup on six labels). A refusal that
    // rests on a measured sample now yields to a proven-positive cohort the
    // candidate sits in when that cohort is measured on MORE labels. Safety
    // (rug-prone, mayhem, structural launch shapes, peak/dump stages) never yields.
    private const val COHORT_MIN_N_7948 = 100

    /**
     * Pure: a plan cohort proven to pay on its own labels: 100+ reads, mostly
     * resolved, a positive net mean, and either mean minus one standard error
     * above zero or the runner tail (>= 10% of its tokens reaching the runner bar).
     */
    fun cohortProvenPositive7948(stat: ForwardReturnLabeler7731.CellStat?): Boolean {
        if (stat == null || stat.n60 < COHORT_MIN_N_7948) return false
        if (stat.outlierSuspect8185) return false   // V5.0.8290
        if (stat.resolvedShare < MIN_RESOLVED_SHARE_7944) return false
        if (!(stat.meanNet60Pct > 0.0)) return false
        val se = if (stat.stderr60Pct.isFinite()) stat.stderr60Pct else return false
        // V5.0.7948 review — significantly positive only; a runner tail alone is not proof.
        return stat.meanNet60Pct - se > 0.0
    }

    /**
     * Pure (V5.0.8703): the mirror of [cohortProvenPositive7948] — a cohort proven to LOSE on its own labels: the same 100+
     * reads, mostly resolved, and mean plus one standard error below zero.
     */
    fun cohortProvenLosing8703(stat: ForwardReturnLabeler7731.CellStat?): Boolean {
        if (stat == null || stat.n60 < COHORT_MIN_N_7948) return false
        if (stat.resolvedShare < MIN_RESOLVED_SHARE_7944) return false
        val se = if (stat.stderr60Pct.isFinite()) stat.stderr60Pct else return false
        return stat.meanNet60Pct.isFinite() && stat.meanNet60Pct + se < 0.0
    }

    /** Pure: does [cohort] (proven positive) outweigh a refusal measured on [refusalSampleN] labels? */
    fun cohortOverrulesSmaller7948(cohort: ForwardReturnLabeler7731.CellStat?, refusalSampleN: Int): Boolean =
        cohort != null && cohortProvenPositive7948(cohort) && cohort.n60 > refusalSampleN.coerceAtLeast(0)

    /** The largest proven-positive plan cohort this candidate's tape puts it in now, or null. Side-effect free. */
    fun provenCohort7948(ts: TokenState, nowMs: Long = System.currentTimeMillis()): ForwardReturnLabeler7731.CellStat? = try {
        TradePlan7739.runnerCohortKeys7878(ts, nowMs)
            .mapNotNull { k -> try { ForwardReturnLabeler7731.laneStatFor7737(k) } catch (_: Throwable) { null } }
            .filter { cohortProvenPositive7948(it) }
            .maxByOrNull { it.n60 }
    } catch (_: Throwable) { null }

    /**
     * The label count a prior refusal rests on, or null when it is not a measured
     * read a larger cohort may outweigh (safety, peak/dump stages, plain priors).
     */
    private fun refusalSampleN7948(ts: TokenState, lane: String, prior: String, nowMs: Long = System.currentTimeMillis()): Int? {
        if (prior.endsWith("_PEAK_EXHAUSTION") || prior.endsWith("_DUMPING") || prior.contains("RUG")) return null
        // V5.0.7948 review — a lane's own PROVEN_LOSING record (setup, NO_TRIGGER, stage) is never
        // outweighed by a pooled cohort, nor is a runner lane's runner-setups-only rule (7939).
        if (prior.contains("PROVEN_LOSING")) return null
        // V5.0.8153 — a pooled plan cohort (not this token's strategy) never outweighs that strategy's own losing record.
        if (prior.startsWith("PLAYBOOK_SETUP") && (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedLosing8153(ts, lane, nowMs) } catch (_: Throwable) { false })) return null
        val runner = try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false }
        if (runner && prior.startsWith("PLAYBOOK_NO_TRIGGER")) return null
        return when {
            prior.startsWith("PLAYBOOK_") -> try { com.lifecyclebot.engine.cortex.LanePlaybook7907.classifiedSampleN7948(ts, lane, nowMs) } catch (_: Throwable) { null }
            prior.startsWith("STAGE_PROVEN_LOSING_7928") -> try {
                val fit = com.lifecyclebot.engine.TokenMetricStageRouter.laneFit(ts, lane)
                ForwardReturnLabeler7731.stageStatFor7928(fit.lane, fit.stage.name)?.n60 ?: 0
            } catch (_: Throwable) { null }
            else -> null
        }
    }

    /**
     * Pure. V5.0.7938 — the lane's own 60-minute labels prove it loses: 100+ labels,
     * mean plus one standard error under -2% net, and no positive 4-hour record (a
     * runner lane whose tail pays after the hour is not refused).
     */
    fun laneProvenLosing7938(stat: ForwardReturnLabeler7731.CellStat?): Boolean {
        if (stat == null || stat.n60 < LANE_LOSING_MIN_N_7938) return false
        val se = if (stat.stderr60Pct.isFinite()) stat.stderr60Pct else return false
        if (stat.n240 >= CELL_MIN_N && stat.meanNet240Pct >= 0.0) return false
        return stat.meanNet60Pct + se < PROVEN_NEGATIVE_PCT
    }

    private const val LANE_LOSING_MIN_N_7938 = 100

    /**
     * V5.0.7950 — live: the chart reader says BUY and nothing hard refuses (the
     * safety tier's HARD_BLOCK, Mayhem Mode). Learned and plan refusals do not apply:
     * the chart library's thousands of measured outcomes are the evidence.
     */
    fun chartAdmits7950(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (ts.safety.tier == com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) return false
        if (com.lifecyclebot.engine.MayhemMode7943.liveRefusal(ts, nowMs) != null) return false
        val ok = try { com.lifecyclebot.engine.chart.ChartReader7950.saysBuy(ts.mint, nowMs) } catch (_: Throwable) { false }
        if (ok) try { PipelineHealthCollector.labelInc("LIVE_EDGE_CHART_ADMIT_7950_${lane.uppercase()}") } catch (_: Throwable) {}
        return ok
    }
    internal const val MIN_RESOLVED_SHARE_7944 = 0.75

    /**
     * Pure. V5.0.7941 — the lane's own 60-minute labels prove its candidate pool pays:
     * 100+ labels and mean minus one standard error above zero (labels are net of cost).
     */
    fun laneProvenPositive7941(stat: ForwardReturnLabeler7731.CellStat?): Boolean {
        if (stat == null || stat.n60 < LANE_LOSING_MIN_N_7938) return false
        val se = if (stat.stderr60Pct.isFinite()) stat.stderr60Pct else return false
        // V5.0.7944 — vanished marks are now booked inside the mean (last real price, or
        // -100% when the pool died: ForwardReturnLabeler7731.classifyVanished7944); what is
        // still LOST is a data gap. The pool must still be mostly read, not mostly gaps.
        return stat.meanNet60Pct - se > 0.0 && stat.resolvedShare >= MIN_RESOLVED_SHARE_7944
    }

    private fun runnerSetupFires7939(ts: TokenState, lane: String, nowMs: Long): Boolean {
        val runner = try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false }
        if (!runner) return false
        // V5.0.8535 §C05 — read the native expected net, not the display score.
        val edge = com.lifecyclebot.engine.cortex.LanePlaybook7907.playbookEdge8535(ts, lane, nowMs) ?: return false
        return edge.expectedNetPct > 0.0
    }

    /** Pure: a refusal resting on a prior alone (no measurement says the entry loses). */
    fun priorOnly7930(why: String): Boolean =
        (why.contains("NO_TRIGGER") || why.contains("STAGE_LANE_MISFIT")) && !why.contains("PROVEN_LOSING") &&
            // Peak exhaustion and dumping need a reclaim; a stage-blind cell edge cannot vouch for that.
            !why.endsWith("_PEAK_EXHAUSTION") && !why.endsWith("_DUMPING")

    private fun measuredOverrules7930(ts: TokenState, lane: String, why: String, nowMs: Long): Boolean {
        val v = try { verdictFor(ts, lane, nowMs) } catch (_: Throwable) { null }
        val ok = (v != null && v.allow && v.source == Source.CELL) ||
            com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, lane, why)
        if (ok) try { PipelineHealthCollector.labelInc("LIVE_PRIOR_REFUSAL_OVERRULED_BY_EVIDENCE_7930") } catch (_: Throwable) {}
        return ok
    }

    /** LIVE refusal reason, or null to admit. Paper is never refused. */
    /**
     * V5.0.7975 — mints this gate admitted on POSITIVE evidence (a specialist, a cell
     * clearing +15% net over the lane-wide refusal, a full-authority Cortex STRONG read, a
     * proven runner cell). TradePlan7739 plans them instead of waiting for a chart setup:
     * 5.0.7972 missed BUM +32,922%, hehe +2,906%, AIA +1,577% on NO_PLAN_WAIT_7739 after
     * this gate had already let them through.
     */
    private val positive7975 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    internal fun notePositive7975(mint: String, nowMs: Long) {
        if (FdgGate8365.shadowOnly8393()) return
        positive7975[mint] = nowMs
        if (positive7975.size > 2_000) positive7975.entries.removeIf { nowMs - it.value > POSITIVE_TTL_MS_7975 }
    }

    /** TradePlan7739.liveBlockReason: was [mint] just admitted here on positive evidence? */
    fun positiveAdmit7975(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        positive7975[mint]?.let { nowMs - it in 0L..POSITIVE_TTL_MS_7975 } == true

    private const val POSITIVE_TTL_MS_7975 = 2L * 60_000L

    // ── V5.0.8083 §ONE_CANDIDATE_ASSESSMENT ──
    enum class Verdict8083 { ADMIT, DEFER, REFUSE }

    /** Immutable: the single live entry decision for one candidate (mint + lane + setup), read by FDG / sizing / plan. */
    data class Assessment8083(
        val mint: String, val lane: String, val setup: String, val verdict: Verdict8083, val reason: String,
        val sizeFactor: Double, val lanePriorLosing: Boolean, val atMs: Long, val paper8392: Boolean = false,
    )

    private val assessments8083 = ConcurrentHashMap<String, Assessment8083>()
    private val verdictCounts8083 = ConcurrentHashMap<String, AtomicLong>()
    private const val ASSESSMENT_TTL_MS_8083 = 120_000L

    internal fun recordAssessment8083(ts: TokenState, lane: String, setup: String?, verdict: Verdict8083, reason: String, sizeFactor: Double, nowMs: Long, paper: Boolean = entryContext8392.get()?.paper ?: com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) {
        val losing = sizeFactor < 1.0
        val a = Assessment8083(ts.mint, lane, setup ?: "UNCLASSIFIED", verdict, reason, sizeFactor.coerceIn(LiveTruth8064.LOSING_LANE_SIZE_FACTOR_8083, 1.0), losing, nowMs, paper)
        entryContext8392.get()?.let { it.assessment = a; return }
        assessments8083["${ts.mint}|$lane|$paper"] = a
        if (assessments8083.size > 3_000) assessments8083.entries.removeIf { nowMs - it.value.atMs > ASSESSMENT_TTL_MS_8083 }
        verdictCounts8083.computeIfAbsent(verdict.name) { AtomicLong(0) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("${if (paper) "PAPER" else "LIVE"}_ENTRY_ASSESSMENT_8083_${verdict.name}_$lane") } catch (_: Throwable) {}
        // V5.0.8136 — the same terminal, filed in the one admission ledger (ADMIT / REFUSE(reason) / DEFER_DATA).
        // V5.0.8342 — a PAPER (rehearsal) assessment is filed as PAPER_REHEARSAL, never as LIVE: paper rows are not live evidence.
        val paper8342 = paper
        CandidateAdmission8136.noteVerdict8136(Rehearsal8339.assessmentSource8342(paper8342), verdict.name, reason)
    }

    /** V5.0.8083 — the fresh live assessment of [mint] in [lane], or null. */
    private fun assessment8083(mint: String, lane: String, nowMs: Long = System.currentTimeMillis(), paper: Boolean = entryContext8392.get()?.paper ?: com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()): Assessment8083? {
        val l = CanonicalLaneIdentity6506.desk8392(lane)
        entryContext8392.get()?.assessment?.takeIf { it.mint==mint && it.lane==l && it.paper8392==paper }?.let { return it }
        return assessments8083["$mint|$l|$paper"]?.takeIf { nowMs - it.atMs in 0L..ASSESSMENT_TTL_MS_8083 }
    }

    /** V5.0.8083 — the size factor of an ADMITTED live assessment (bounded lane negative prior), 1.0 otherwise. */
    fun sizeFactor8083(mint: String, lane: String, nowMs: Long = System.currentTimeMillis()): Double =
        assessment8083(mint, lane, nowMs)?.takeIf { it.verdict == Verdict8083.ADMIT }?.sizeFactor ?: 1.0

    fun assessmentLine8083(): String = "verdicts=" + verdictCounts8083.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "none" }

    /**
     * V5.0.8201 — the terminal of every candidate-specific ADMIT, by name (ADMITTED_THEN_<terminal>_8201_<lane>); the
     * FDG verdict itself reaches the runner trace through AdmissionHandoff8144.onFdgVerdict8144 (binding). 5.0.8200
     * reported 200 ADMITs and 0 allows with nothing accounting for the gap. "ALLOW" means the
     * live edge gate passed it on to the FDG floor / plan / sizing (their own terminals are named there).
     */
    private fun admittedTerminal8201(ts: TokenState, lane: String, terminal: String, candidateVersion: Long) {
        if (FdgGate8365.shadowOnly8393()) return
        try {
            val l = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
            PipelineHealthCollector.labelInc("ADMITTED_THEN_${terminal.take(48)}_8201_$l")
            if (candidateVersion > 0L) PipelineHealthCollector.labelInc("ADMITTED_TERMINALS_VERSIONED_8201")
        } catch (_: Throwable) {}
    }

    /**
     * 8211: a named native setup that already cleared CandidateAdmission8136's canonical score,
     * negative-evidence checks, data completeness and expected 1.5x round-trip economics should
     * not be refused by the duplicate LIVE_PROVEN_SETUP_ONLY generic prior. This is NOT a
     * positive realised-edge claim: all candidate-specific negative, safety and live truth checks
     * remain upstream; all entry sizing, quote, anti-chase and finality checks remain downstream.
     */
    internal fun genericNativeClearsProvenOnly8211(
        decision: CandidateAdmission8136.Decision8136?,
    ): Boolean = decision?.let {
        it.admitted && !it.specific && it.reason == "GENERIC_PRIOR_CLEARS_8136" &&
            !it.chosenSetup.isNullOrBlank() && it.expectedNetPct.isFinite() && it.expectedNetPct > 0.0 &&
            it.costPct.isFinite() && it.costPct >= 0.0 &&
            com.lifecyclebot.engine.truth.NetEdge8030.entryClears8030(it.expectedNetPct + it.costPct, it.costPct, it.costMargin8391)
    } == true

    private class EntryContext8392(val paper: Boolean,
                                   val reassess8871: (() -> CandidateAdmission8136.Decision8136?)? = null) {
        var assessment: Assessment8083? = null
        var evaluatedAdmission: CandidateAdmission8136.Decision8136? = null
    }
    private val entryContext8392 = ThreadLocal<EntryContext8392>()

    /** One admission path. Scope buffers intermediate telemetry, never changes evidence or policy. */
    fun liveRefusal(
        ts: TokenState, lane: String, paper: Boolean, nowMs: Long = System.currentTimeMillis(), candidateVersion: Long = 0L,
        candidateAdmission: CandidateAdmission8136.Decision8136? = null,
        reassess8871: (() -> CandidateAdmission8136.Decision8136?)? = null,
        onAdmission8871: ((CandidateAdmission8136.Decision8136?) -> Unit)? = null,
    ): String? {
        val l = CanonicalLaneIdentity6506.desk8392(lane)
        val lanBasis = if (paper) null else try { FdgGate8365.holdBasis8365(l, nowMs) } catch (_: Throwable) { null }
        val hold = if (paper) null else try {
            // V5.0.8418 (owner: "shadow proof can unlock, not size") — a lane's own realised LIVE losses re-lock it whatever its
            // shadow proof says. superseded: a shadow-proven lane skipped laneRealisedRefusal8329.
            // V5.0.8424 — by mint: a shut lane's one probe is this coin's claim (LaneRealisedProbe8424), size down not halt.
            EntryEconomics8329.laneRealisedRefusal8329(l, nowMs, ts.mint, AgeProof9001.ageOf9004(ts, nowMs))
                ?: EvidenceHold8336.refusal8336(ts, l, false, nowMs, candidateVersion8397 = candidateVersion)
        } catch (_: Throwable) { "EVIDENCE_HOLD_READ_FAILED_8392" }
        // V5.0.8418 — a candidate the hold passed on its own exception (the 100x door) carries that door as its basis.
        val basis = lanBasis ?: if (paper || hold != null) null else try { EvidenceHold8336.exceptionBasis8418(ts.mint, l, true, nowMs) } catch (_: Throwable) { null }
        // A held decision may rehearse evidence doors, but this captured hold remains the final live veto.
        val shadowOnly8393 = !paper && hold != null &&
            (hold.startsWith("EVIDENCE_HOLD_8336_") || hold.contains("LANE_REALISED_LOSING"))
        val lockout = if (paper) null else com.lifecyclebot.engine.RebuyLockout8019.refusal8019(ts.mint, nowMs)
        val key = FdgGate8365.memoKey8365(ts.mint, l, candidateVersion, paper) + "|$basis|$hold|$lockout" +
            (if (paper) "" else "|blind=${LiveBootRecovery8074.blindNow(nowMs)}")
        // A verdict-only memo cannot return the different admission made inside a held/shadow policy. Ordinary callers
        // retain their memo; an observing caller can reuse it only when the supplied LIVE admission is the one consumed.
        if (onAdmission8871 == null || (candidateAdmission != null && !paper && !shadowOnly8393)) {
            FdgGate8365.memoGet8365(key, nowMs, candidateAdmission)?.let {
                onAdmission8871?.invoke(candidateAdmission)
                return it.second
            }
        }
        val context = EntryContext8392(paper, reassess8871)
        val previous = entryContext8392.get()
        entryContext8392.set(context)
        val result = try {
            Rehearsal8339.collecting8342 {
                FdgGate8365.inContext8365(ts, l, basis, paper, shadowOnly8393) {
                    lockout ?: canonicalRefusal8392(ts, l, paper, nowMs, candidateVersion, candidateAdmission)
                }
            }
        } catch (_: Throwable) { "CANONICAL_ENTRY_EVAL_FAILED_8392" to emptyList<String>() }
        finally { if (previous == null) entryContext8392.remove() else entryContext8392.set(previous) }
        val core = result.first
        // V5.0.8392 — a niche / timing choice vetoes only a lane that has NOT proven lane-wide; on a lane-wide proven lane it is
        // a preference (sizing / priority read it), never a refusal of the whole desk (MOONSHOT: 462 NICHE_ONLY refusals on a
        // shadow book +60.1% pf4.42 PROVEN).
        val laneWide = !paper && core == null && hold == null && (try { EvidenceHold8336.laneWideProven8392(l, nowMs) } catch (_: Throwable) { false })
        // V5.0.8683 — owner: "the shadow book trades absolutely terribly and that's helping steer live". The shadow books may
        // UNLOCK live (lane / family / evidence proofs) but never restrict it: their fills are pessimistic (8680: shadow
        // 24W/156L, meme paper -2.81 SOL, live beat shadow by +6.4 pts on the same coins; paper stops fire on any mark with no
        // venue confirmation). A niche or entry-timing choice the shadow proved is recorded as advisory on LIVE, never a refusal.
        val niche = if (paper || laneWide) null else shadowAdvisoryOnLive8683(l, try { ExploreShadow8347.nicheRefusal8351(ts, l, EvidenceHold8336.startMs8336) } catch (_: Throwable) { null })
        // V5.0.8687 — the entry-timing wait binds again. It is the shadow's RELATIVE verdict (pullback vs buy-now on the same
        // coins through the same exits), so the shadow's broken absolute exits cancel out of it: 8680 MOONSHOT PULL/RUNN n83
        // +46.3% and PULL/SCAL n108 +42.4% (proven) against NOW/RUNN n170 -7.4% and NOW/SCAL n237 -0.9%, while live bought
        // nearHigh n16 -10.8% / atHigh n6 -25.4%. It delays a buy until the pullback; it never refuses the coin.
        // V5.0.8869 — a candidate whose own record proves the buy now (a supported setup record, or the learned forecast's proven
        // call) is not held for a lane-wide timing verdict: its proof is of this entry, the shadow's of the lane's average coin.
        val ownProof8869 = (context.evaluatedAdmission ?: candidateAdmission).let { a ->
            a != null && a.terminal == CandidateAdmission8136.Terminal8136.ADMIT && a.specific &&
                (a.reason == "SPECIFIC_EDGE_PROVEN_8136" || a.reason == CandidateAdmission8136.EDGE_MODEL_PROVEN_8537)
        }
        // V5.0.9727 — the shadow book's per-lane timing verdict is other coins' record: on LIVE it is counted and holds no coin. Read
        // coin by coin (owner's hours exports, 17-18 and 23-24 Dec, the 16 coins it held): the PULLBACK waits on 9YcXtS (+127 %),
        // 2Z5CDW (+96 %) and GwfN3U (+43 %) never filled, because those coins never dipped; the ones that dipped to a fill kept
        // falling (3umHFk, 2oCoQP, 6c8yjU). This coin's own chart (ChartDirection9607), entry zone and top read time its entry.
        // superseded: 8687 / 8869 bound it (333 refusals in the 5.0.9724 report).
        val wait = if (paper || laneWide || niche != null || ownProof8869) null
            else shadowAdvisoryOnLive8683(l, try { ExploreShadow8347.liveEntryWait8347(ts, l, EvidenceHold8336.startMs8336, nowMs) } catch (_: Throwable) { null })
        if (laneWide) try {
            if (ExploreShadow8347.bestFor8351(l, EvidenceHold8336.startMs8336)?.dim != null) PipelineHealthCollector.labelInc("NICHE_PREFERENCE_NOT_VETO_8392_$l")
        } catch (_: Throwable) {}
        // V5.0.8536 — owner: LIVE buys only on proven evidence. Whatever door admitted it (lane opinion, chart read, canonical
        // prior, watchlist re-check), a live entry with no proven record is refused here; paper is untouched.
        val proofAdmission9325 = context.evaluatedAdmission ?: candidateAdmission
        val proof8536 = if (paper || core != null || hold != null || niche != null || wait != null) null
            else (sourceRefusal8536(ts)?.let { raw ->
                val sources = (ts.source.split(',') + ts.tokenMap.sourceScanner).map { ForwardReturnLabeler7731.sourceFamily(it) }.distinct().sorted().joinToString("|")
                bindingReason9325(ts, l, raw, nowMs, proofAdmission9325?.chosenSetup, false, sources)
            } ?: unprovenLive8536(ts, l, nowMs, candidateVersion, proofAdmission9325))
                ?.let { retainFinalProof9326(ts, l, it, nowMs, proofAdmission9325?.chosenSetup) }
        // V5.0.9806 §NO_GROUP_RECORD_REFUSES_A_LIVE_COIN (R268, completes R194) — owner, 28 Dec 2026 23:03: "the gates that let
        //    them thru are build totally wrong. probably on aggregate data". [proof8536] is a group's verdict: no group this coin
        //    belongs to is proven, or every source that found it has a losing pooled record. R194 (9727) ruled that neither may
        //    refuse a coin, but only the record-door path (GateOutcome8418) obeyed; here it still refused humanslop (+507 % after)
        //    at MOONSHOT on 28 Dec. It is still read and filed on its record; it never refuses. A certified per-coin negative
        //    (retainFinalProof9326) is this coin's own and still binds.
        val doors8577 = core ?: hold ?: niche ?: wait ?: proof8536?.takeUnless { PerCoinTruth9256.groupVerdict9727(it) &&
            !PerCoinTruth9256.certified9325(it, ts.mint, l, nowMs, proofAdmission9325?.chosenSetup, "LIVE") }
        // V5.0.8577 §LANE_AUTHORITY — a lane-qualified LIVE candidate is refused only by a binding door (safety, structure,
        // the executable minimum, the kill switch); every learned door's refusal is advisory: counted, traced and filed on
        // its forward record below (observeTail7996 / noteFinal8365 read the door's answer), never the verdict.
        val admission8577 = context.evaluatedAdmission ?: candidateAdmission ?: (if (!paper && doors8577 != null)
            try { CandidateAdmission8136.assess8136(ts, l, nowMs, candidateVersion) } catch (_: Throwable) { null } else null)
        val certified9325 = !paper && PerCoinTruth9256.certified9325(doors8577, ts.mint, l, nowMs,
            admission8577?.chosenSetup, "LIVE")
        val advisory8577 = !certified9325 && (!paper && LaneAuthority8577.advisoryAtGate8577(doors8577, admission8577) ||
            // V5.0.9256 — a gate refusal resting on a pooled record binds an admitted coin once graded on the coins it refused
            (!paper && admission8577?.admitted == true && PerCoinTruth9256.asideAt9256(
                doors8577, ts.mint, l, nowMs, admission8577.chosenSetup, "LIVE")))
        if (advisory8577) {
            LaneAuthority8577.noteAdvisory8577(doors8577!!, l)
            try { ForwardReturnLabeler7731.noteOverriddenDoor8715(ts.mint, l, doors8577!!, nowMs) } catch (_: Throwable) {}   // V5.0.8715
        }
        val final = if (advisory8577) null else doors8577
        val provisional = context.assessment
        val verdict = when { final == null -> Verdict8083.ADMIT
            provisional?.verdict == Verdict8083.DEFER && final == core -> Verdict8083.DEFER
            else -> Verdict8083.REFUSE }
        recordAssessment8083(ts, l, provisional?.setup ?: candidateAdmission?.chosenSetup, verdict,
            final ?: (if (advisory8577) "${LaneAuthority8577.REASON_8577}:$doors8577" else candidateAdmission?.reason ?: "CANONICAL_ADMIT_8392"),
            provisional?.sizeFactor ?: 1.0, nowMs, paper)
        if (!paper && final == null) LiveTruth8064.noteLiveAdmit8083(ts.mint, l,
            provisional?.setup ?: candidateAdmission?.chosenSetup, nowMs)
        // V5.0.8428 — a shut lane's probe slot is claimed by the coin the FDG ADMITS, not by every coin it evaluates.
        if (!paper && final == null) try { LaneRealisedProbe8424.claim8424(l, ts.mint, nowMs, candidateVersion) } catch (_: Throwable) {}
        observeTail7996(ts, l, doors8577, nowMs)   // V5.0.8577 — the door's own answer keeps its forward record (advisory or not)
        FdgGate8365.noteFinal8365(doors8577, l)
        if (basis == FdgGate8365.BASIS_EXCEPTION_8418) FdgGate8365.noteException8418(doors8577, l)   // V5.0.8418 — where the 100x door's candidates end
        FdgGate8365.memoPut8365(key, final, nowMs, candidateAdmission)
        if (!paper && hold?.startsWith("EVIDENCE_HOLD_8336_") == true)
            try { EvidenceShadow8344.noteHoldRefusal8345(l, core != null, FdgGate8365.hardSafety8392(core)) } catch (_: Throwable) { PipelineHealthCollector.labelInc("EVIDENCE_SHADOW_TELEMETRY_FAILED_8392") }
        if (!paper && core == null && hold != null && final == hold)
            try { EvidenceShadow8344.open8344(ts, l, nowMs, advisoryEntry8393 = shadowOnly8393) } catch (_: Throwable) { PipelineHealthCollector.labelInc("EVIDENCE_SHADOW_OPEN_FAILED_8392") }
        if (paper && final == null) Rehearsal8339.notePaperAdmit8342(ts, l, result.second, nowMs)
        onAdmission8871?.invoke(admission8577)
        return final
    }

    /** A shadow rehearsal is decided under its own existing policy, with the caller's same immutable inputs. */
    internal fun admissionForPolicy8871(supplied: CandidateAdmission8136.Decision8136?, paper: Boolean, shadow: Boolean,
                                       reassess: () -> CandidateAdmission8136.Decision8136?): CandidateAdmission8136.Decision8136? =
        if (supplied != null && !paper && !shadow) supplied
        else (try { reassess() } catch (_: Throwable) { null }) ?: supplied

    /**
     * V5.0.8536 — null when this live candidate carries PROVEN evidence of its own: a candidate-specific supported record
     * (CandidateAdmission8136 SPECIFIC_EDGE_PROVEN_8136: setup / cell / Cortex-strong / runner-grab past cost), a proven fired
     * setup (LanePlaybook7907.provenSetup8056), a proven cell or kind ([cellOrKindProven8094]) or a promoted specialist
     * (SpecialistMiner7972); else [CandidateAdmission8136.LIVE_UNPROVEN_EDGE_8536]. A read that throws is not proof.
     */
    private fun unprovenLive8536(ts: TokenState, lane: String, nowMs: Long, candidateVersion: Long,
                                 candidateAdmission: CandidateAdmission8136.Decision8136?): String? {
        val l = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
        val admission = candidateAdmission ?: try { CandidateAdmission8136.assess8136(ts, l, nowMs, candidateVersion) } catch (_: Throwable) { null }
        val proven = provenLive8536(
            admission?.terminal == CandidateAdmission8136.Terminal8136.ADMIT && admission.specific &&
                (admission.reason == "SPECIFIC_EDGE_PROVEN_8136" || admission.reason == CandidateAdmission8136.EDGE_MODEL_PROVEN_8537),
            try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenSetup8056(ts, l, nowMs) != null } catch (_: Throwable) { false },
            try { cellOrKindProven8094(ts, l, nowMs) } catch (_: Throwable) { false },
            try { SpecialistMiner7972.match7972(ts, l, nowMs, candidateVersion9320 = candidateVersion, paper9320 = false) != null } catch (_: Throwable) { false },
        )
        if (proven) return null
        // V5.0.8538 — every 5.0.8069–8114 live edge is proof too (8536 narrowed it to four and cut the runner edges).
        edge8114Live8538(ts, l, nowMs, ticket = false)?.let { return null }
        // The runner ticket last: it issues a ticket (a small capped budget) when it admits, exactly as 8073–8114 did.
        if (try { com.lifecyclebot.engine.RunnerTicket8073.admits8073(ts, nowMs) } catch (_: Throwable) { false }) {
            try { PipelineHealthCollector.labelInc("LIVE_EDGE_8114_RESTORED_8538_RUNNER_TICKET_$l") } catch (_: Throwable) {}
            return null
        }
        try { PipelineHealthCollector.labelInc("${CandidateAdmission8136.LIVE_UNPROVEN_EDGE_8536}_$l") } catch (_: Throwable) {}
        return CandidateAdmission8136.LIVE_UNPROVEN_EDGE_8536
    }

    /**
     * V5.0.8538 — owner: 5.0.8069–8114 was the profitable range. Its live door admitted on ANY of these positive edges, each
     * read here without side effects: a proven fired setup, the coin's measured edge (proven cell, proven lane trigger, kind,
     * runner cell beating its lane, promoted specialist, expert-wallet copy clearing the round trip), its cell / kind proven
     * by win rate, a confirmed run forming (8113), a runner ticket the coin qualifies for (not issued here), the specialist shadow audit (8113), the
     * chart reader's BUY (7950) or a Cortex STRONG read with earned authority. Returns the first edge's name, else null.
     */
    internal const val SIGNED_DEMAND_9885 = "SIGNED_DEMAND_9885"

    fun edge8114Live8538(ts: TokenState, laneRaw: String, nowMs: Long = System.currentTimeMillis(), ticket: Boolean = true): String? {
        val l = CanonicalLaneIdentity6506.canonical(laneRaw).uppercase().ifBlank { laneRaw.trim().uppercase() }
        // The live meme path needs current evidence on this mint. Never
        // substitute the pooled origin, chart BUY or another coin's label.
        if (com.lifecyclebot.engine.MemeEntrySetups.applies(ts.mint, l)) return when {
            try { com.lifecyclebot.engine.market.BuyerFlow8666.signedBreadth9879(ts.mint, nowMs) == 3 &&
                ChartDirection9607.ownDemandNow9882(ts, nowMs) } catch (_: Throwable) { false } -> SIGNED_DEMAND_9885
            (try { runnerForming8113(ts, nowMs) } catch (_: Throwable) { false }) -> "RUNNER_FORMING"
            ticket && (try { com.lifecyclebot.engine.RunnerTicket8073.wouldAdmit8538(ts, nowMs) } catch (_: Throwable) { false }) -> "RUNNER_TICKET"
            else -> null
        }
        val name = when {
            // V5.0.8692 — a setup (the families + the expert playbook) whose own forward-label cohort is proven positive
            (try { MemeStrategies8546.measuredProven8692(ts.mint, nowMs) } catch (_: Throwable) { null }) != null -> "SETUP_MEASURED_8692"
            (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenSetup8056(ts, l, nowMs) } catch (_: Throwable) { null }) != null -> "PROVEN_SETUP"
            // V5.0.8701 — the coin's origin x pool-depth cohort, proven positive on its own forward record
            (try { MarketCohort8701.measuredProven8701(ts) } catch (_: Throwable) { null }) != null -> "ORIGIN_MEASURED_8701"
            (try { measuredEdge8060(ts, l, nowMs) } catch (_: Throwable) { false }) -> "MEASURED_EDGE"
            (try { cellOrKindProven8094(ts, l, nowMs) } catch (_: Throwable) { false }) -> "CELL_OR_KIND"
            (try { runnerForming8113(ts, nowMs) } catch (_: Throwable) { false }) -> "RUNNER_FORMING"
            ticket && (try { com.lifecyclebot.engine.RunnerTicket8073.wouldAdmit8538(ts, nowMs) } catch (_: Throwable) { false }) -> "RUNNER_TICKET"
            (try { shadowAuditAdmits8113(ts, l) } catch (_: Throwable) { false }) -> "SHADOW_AUDIT"
            (try { chartAdmits7950(ts, l, nowMs) } catch (_: Throwable) { false }) -> "CHART_BUY"
            (try { com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, "LIVE_PROVEN_SETUP_ONLY_8059") } catch (_: Throwable) { false }) -> "CORTEX_STRONG"
            else -> null
        } ?: return null
        try { PipelineHealthCollector.labelInc("LIVE_EDGE_8114_RESTORED_8538_${name}_$l") } catch (_: Throwable) {}
        return name
    }

    /** Pure (V5.0.8536): any one proof suffices; none is a refusal. */
    fun provenLive8536(specificAdmit: Boolean, provenSetup: Boolean, provenCell: Boolean, promotedSpecialist: Boolean): Boolean =
        specificAdmit || provenSetup || provenCell || promotedSpecialist

    /**
     * V5.0.8683 — a shadow-book restriction on a LIVE candidate is counted, never applied (the shadow unlocks, it does not veto).
     * Returns null (no refusal) always; [refusal] is what the shadow would have done.
     */
    internal fun shadowAdvisoryOnLive8683(lane: String, refusal: String?): String? {
        if (refusal.isNullOrBlank()) return null
        try {
            PipelineHealthCollector.labelInc("SHADOW_RESTRICTION_ADVISORY_8683_${refusal.substringBefore(':').take(40)}")
            PipelineHealthCollector.labelInc("SHADOW_RESTRICTION_ADVISORY_8683_LANE_${lane.uppercase()}")
        } catch (_: Throwable) {}
        return null
    }

    const val SOURCE_MIN_N_8536 = 30
    const val LIVE_SOURCE_PROVEN_LOSING_8536 = "LIVE_SOURCE_PROVEN_LOSING_8536"

    /** Pure (V5.0.8536): a discovery source's forward record is a clear loss — 30+ labels and mean + SE below zero. */
    fun sourceProvenLosing8536(n: Int, meanPct: Double, sePct: Double): Boolean =
        n >= SOURCE_MIN_N_8536 && meanPct.isFinite() && sePct.isFinite() && meanPct + sePct < 0.0

    /**
     * V5.0.8536 — owner: stop buying LIVE from discovery sources that are proven losers (8535: new pools -18.7 %, PumpPortal
     * -14 %, Dex trending -14.3 % at 5 minutes). Every source that found the coin is read; the coin is refused only when ALL of
     * its graded sources are proven losing (a coin a non-losing hunter also found keeps that source's standing). Unknown
     * records refuse nothing. Paper keeps buying from every source so the records keep updating.
     */
    private fun sourceRefusal8536(ts: TokenState): String? {
        val sources = (ts.source.split(',') + ts.tokenMap.sourceScanner).map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (sources.isEmpty()) return null
        val stats = sources.map { s -> try { ForwardReturnLabeler7731.sourceStat8292(s) } catch (_: Throwable) { null } }
        if (stats.any { it == null }) return null
        val losing = stats.filterNotNull().all { sourceProvenLosing8536(it.n60, it.meanNet60Pct, it.stderr60Pct) }
        if (!losing) return null
        try { PipelineHealthCollector.labelInc("${LIVE_SOURCE_PROVEN_LOSING_8536}_${ForwardReturnLabeler7731.sourceFamily(sources.first())}") } catch (_: Throwable) {}
        return LIVE_SOURCE_PROVEN_LOSING_8536
    }

    private fun canonicalRefusal8392(
        ts: TokenState, lane: String, paper: Boolean, nowMs: Long, candidateVersion: Long,
        candidateAdmission: CandidateAdmission8136.Decision8136?,
    ): String? {
        var candidateSpecificAdmission8136 = false
        var resolvedAdmission: CandidateAdmission8136.Decision8136? = null
        var genericNative8211 = false   // 8213: read by liveRefusalCore7970 outside the live block; false in paper
        // V5.0.8037 — every edge read below sees the observed liquidity, not a missing tick's 0.
        try { LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) {}
        // V5.0.8038 — a live candidate's pool is read from the chain in the background, ready for the buy door.
        if (!paper) try { OnChainDepth8038.request8038(ts) } catch (_: Throwable) {}
        // V5.0.8048 — a dead launch (empty curve, launch cap) is refused here, before the FDG / sizing / ticket.
        if (!paper) try { OnChainDepth8038.standDownIfTailProven8094(ts, lane, nowMs) } catch (_: Throwable) {}  // V5.0.8094
        if (!paper) (try { OnChainDepth8038.earlyLaunchRefusal8048(ts) } catch (_: Throwable) { null })?.let { observeTail7996(ts, lane, it, nowMs); return it }
        // V5.0.8059 — PROVEN-ONLY LIVE. Owner: "its still losing money!!!" — 5.0.8055: 29 live closes, 2 wins, PF 0.11.
        // The forward labeler grades every coin the bot sees (thousands a day) whether it buys or not, so a live buy
        // teaches nothing the labels don't: it only costs SOL. Live money now goes ONLY into a coin showing a setup
        // its lane has proven pays (LanePlaybook7907.provenSetup8056: 30+ graded labels, mean - SE > 0 net of cost).
        // Everything else is watched and graded; as setups prove themselves they unlock automatically. Every gate
        // after this one (watch first, Cortex, net edge, lane fit, dead launch, buy door) still applies.
        val rehearsal8393 = paper && EvidenceHold8336.heldLane8342(lane) && EvidenceHold8336.enabled8336 && EvidenceHold8336.rehearsal8336
        if (!paper || rehearsal8393) {
            val l8059 = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
            // V5.0.8074 — unmanaged live buys from before a restart are handed to wallet adoption; a blind wallet buys nothing.
            if (!paper) try { LiveBootRecovery8074.tick8074(nowMs) } catch (_: Throwable) {}
            if (!paper) (try { LiveBootRecovery8074.blind8074(nowMs, ts.mint) } catch (_: Throwable) { null })?.let { observeTail7996(ts, lane, it, nowMs); return it }
            // V5.0.8083 §NO_LANE_WIDE_DEADLOCK (replaces the 8064 lane-wide refusal and its 8078 full-authority-only escape).
            // The lane's live book is a bounded NEGATIVE PRIOR: it shapes size and demands this candidate's OWN validated
            // positive evidence below, but never refuses every token, setup and strategy of the lane on its own. Only the
            // candidate's own setup proven losing on live closes refuses (LiveTruth8064.setupRefusal8083).
            // V5.0.8161 — this is the canonical live admission, not a telemetry-only read. Its exact verdict is reused by
            // FDG's generic floor when candidate evidence is unchanged. Specific loss / safety / economics refusals are
            // terminal here; missing inputs remain a bounded data deferral; only a candidate-specific ADMIT clears a
            // generic edge prior. The measured-negative checks below remain binding.
            val admission8136 = admissionForPolicy8871(candidateAdmission, paper, FdgGate8365.shadowOnly8393()) {
                val exactInputs8871 = entryContext8392.get()?.reassess8871
                if (exactInputs8871 != null) exactInputs8871()
                else CandidateAdmission8136.assess8136(ts, l8059, nowMs, candidateVersion)
            }
            entryContext8392.get()?.evaluatedAdmission = admission8136
            resolvedAdmission = admission8136
            genericNative8211 = genericNativeClearsProvenOnly8211(admission8136)
            // V5.0.9746 §A_LIVE_BUY_NEEDS_A_LIVE_YES (R232) — a live meme coin's admission is taken exactly as it was given ([liveNo9746]).
            val liveMeme9746 = !paper && MemePaperTrader8544.memeLane8544(l8059)
            if (liveMeme9746) liveNo9746(admission8136)?.let { no ->
                try { PipelineHealthCollector.labelInc("LIVE_NO_OBEYED_9746_${no.removePrefix("CANDIDATE_ADMISSION_8136_")}") } catch (_: Throwable) {}
                recordAssessment8083(ts, l8059, admission8136?.chosenSetup, if (admission8136 == null) Verdict8083.DEFER else Verdict8083.REFUSE, no, 1.0, nowMs)
                observeTail7996(ts, lane, no, nowMs)
                return no
            }
            when (if (liveMeme9746) admission8136?.terminal else RunnerDefer8297.terminalFor8297(ts, admission8136, nowMs) {   // V5.0.8297 — a confirmed run passes an optional-only data defer
                // V5.0.8399 — so does the candidate's own measured edge or lifecycle runner ticket (P1 precedence)
                measuredEdge8060(ts, l8059, nowMs, candidateVersion, paper) || (try { com.lifecyclebot.engine.RunnerTicket8073.admits8073(ts, nowMs) } catch (_: Throwable) { false })
            }) {
                CandidateAdmission8136.Terminal8136.DEFER_DATA -> {
                    val d = admission8136!!  // V5.0.8297 — terminalFor8297 is null when the decision is null
                    val missing = CandidateAdmission8136.missingOf8144(d)
                    // V5.0.8435 — a falling-hour wait is the coin's OWN known reading (hour < 0, no supported bounce), not a
                    // missing datum: 8434 deferred it 792 times and each pass asked for depth, a mark and a stream that cannot
                    // change it. It waits for the hour to turn (the hour is part of the candidate identity) without a fetch.
                    if (CandidateAdmission8136.conditionWait8435(d.reason)) {
                        try { PipelineHealthCollector.labelInc("FALLING_HOUR_WAIT_NO_FETCH_8435_$l8059") } catch (_: Throwable) {}
                    } else {
                        // V5.0.8180 — first, so the mapped inputs (price / economics / core -> liq / chg / shape / bp) take the per-mint request.
                        try { com.lifecyclebot.engine.DataDeferFetch8180.request8180(ts, missing, nowMs) } catch (_: Throwable) {}
                        try { com.lifecyclebot.engine.cortex.LanePlaybook7907.requestEvidence8153(ts, missing.map { it.replace("liquidity:", "liq:") }, nowMs) } catch (_: Throwable) {}
                        // V5.0.8950 — and every input the wait names is read from the chain now (LIVE)
                        if (!paper) try { ChainConfirm8950.confirm8950(ts, missing + CandidateAdmission8136.deferCauses8700(d.trace), "DECISION", nowMs) } catch (_: Throwable) {}
                    }
                    val waitMode8870 = if (paper) "PAPER" else "LIVE"
                    val budgetOpen8204 = CandidateAdmission8136.deferBudgetForLane8870(ts.mint, l8059, waitMode8870, missing, nowMs)
                    // V5.0.8204 — a deferral that exhausts its budget with the SAME inputs still missing was never answered by
                    // the fetch it requested: that is a provider/queue terminal, not the candidate's, and it is named so and
                    // re-requested once at LIVE priority (near-decision coin first) rather than left to expire quietly.
                    val conditionWait8435 = CandidateAdmission8136.conditionWait8435(d.reason)
                    val unanswered8204 = !budgetOpen8204 && !conditionWait8435 && CandidateAdmission8136.deferUnansweredForLane8870(ts.mint, l8059, waitMode8870, missing, nowMs)
                    if (unanswered8204) try {
                        PipelineHealthCollector.labelInc("DATA_DEFER_FETCH_NEVER_COMPLETED_8204")
                        missing.forEach { PipelineHealthCollector.labelInc("DATA_DEFER_FETCH_NEVER_COMPLETED_8204_" + it.substringBefore(':').take(16).uppercase()) }
                        AuthorityProofPrefetch8136.prefetchIfLive8136(ts.mint)
                    } catch (_: Throwable) {}
                    val reason = if (budgetOpen8204) (d.reason.takeIf { it == CandidateAdmission8136.FALLING_HOUR_DEFER_8418 } ?: "DATA_INCOMPLETE_DEFER_8136")  // V5.0.8418 — named
                        else if (unanswered8204) "DATA_DEFER_FETCH_NEVER_COMPLETED_8204" else "DATA_DEFER_BUDGET_EXHAUSTED_8136"
                    // V5.0.8229 — a spent deferral budget with the data STILL missing is a data condition, not a verdict on
                    // the candidate: the assessment stays DEFER (FDG / sizing / plan read "pending", never "refused") while the
                    // fetch is re-requested above on every pass; the window re-opens on its own reset. Pre-8229 the exhausted
                    // branch recorded REFUSE, so 93% of evaluations lacking complete features (8220 forensic) ended as
                    // refusals of coins nothing had judged.
                    val terminal = Verdict8083.DEFER
                    if (!budgetOpen8204) try { PipelineHealthCollector.labelInc("DATA_DEFER_EXHAUSTED_KEPT_DEFER_8229") } catch (_: Throwable) {}
                    // V5.0.8418 — a spent window ENDS the wait under a named terminal (the assessment stays DEFER: no verdict on the coin).
                    // V5.0.8435 — a condition wait keeps its own name: a spent window is not a data failure of the coin.
                    val reason8418 = if (conditionWait8435) CandidateAdmission8136.FALLING_HOUR_DEFER_8418
                        else CandidateAdmission8136.deferTerminal8418(budgetOpen8204, unanswered8204, missing) ?: reason
                    recordAssessment8083(ts, l8059, d.chosenSetup, terminal, reason8418, 1.0, nowMs)
                    observeTail7996(ts, lane, reason8418, nowMs)
                    return reason8418
                }
                CandidateAdmission8136.Terminal8136.REFUSE -> {
                    val d = admission8136
                    if (d != null && d.specific) {
                        val reason = "CANDIDATE_ADMISSION_8136_${d.reason}"
                        recordAssessment8083(ts, l8059, d.chosenSetup, Verdict8083.REFUSE, reason, 1.0, nowMs)
                        observeTail7996(ts, lane, reason, nowMs)
                        return reason
                    }
                }
                CandidateAdmission8136.Terminal8136.ADMIT -> candidateSpecificAdmission8136 = admission8136?.specific == true
                null -> Unit
            }
            // V5.0.8094 — the setup this candidate trades as (multi-strategy selection), so refusals and assessments are
            // filed under the strategy actually traded.
            val setup8083 = admittedSetup(admission8136) { try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, l8059, nowMs) } catch (_: Throwable) { null } }
            (try { LiveTruth8064.setupRefusal8083(l8059, setup8083, nowMs) } catch (_: Throwable) { null })?.let { r8083 ->
                recordAssessment8083(ts, l8059, setup8083, Verdict8083.REFUSE, r8083, 1.0, nowMs)
                if (candidateSpecificAdmission8136) admittedTerminal8201(ts, lane, r8083, candidateVersion)
                observeTail7996(ts, lane, r8083, nowMs); return r8083
            }
            // V5.0.8094 — timing: the picked setup's record AT THIS POINT OF THE MOVE (pullback / mid / extended / peak) is
            // losing — wait for a band where it pays (graded at the executable price).
            // (a token whose own cell / kind is proven has already paid for its timing: the labels start at the fill latency)
            // V5.0.8201 — a candidate-specific ADMIT already judged the chosen setup's record, timing band, cell and stage
            // (CandidateAdmission8136 precedence: safety > specific negative > specific positive > lane priors). The
            // 8094 setup / timing / tactic re-reads below are lane-prior tier and must not re-veto that judgement
            // (5.0.8200: 200 ADMITs, 0 FDG allows). Live-close setup refusal, dead launch, spike chase and the buy door
            // still apply. Each stand-down is counted.
            // V5.0.8298 — that stand-down (and the chase / shape / watch-cell ones below) is earned only by the lane's mature,
            // positive realised live closes (RegressionRestore8298); until then the 8114 doors bind for an admission too.
            val admittedJudged8201 = candidateSpecificAdmission8136 && RegressionRestore8298.specificStandDownEarned8298(l8059, nowMs)
            if (candidateSpecificAdmission8136 && !admittedJudged8201) RegressionRestore8298.note8298("ADMITTED_8114_DOORS_BIND", l8059)
            // V5.0.8468 — the lane's own brain qualifies this coin and that trigger's record is proven at the lane's horizon
            // (LaneTrigger8468): the shared setup menu's timing / picked-setup reads and the proven-only door stand down for it.
            val trigger8468 = try { LaneTrigger8468.admits8468(ts, l8059) } catch (_: Throwable) { false }
            if (!admittedJudged8201 && !trigger8468 && !cellOrKindProven8094(ts, l8059, nowMs)) (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.timingNegative8094(ts, l8059, nowMs) } catch (_: Throwable) { null })?.let { at ->
                val r8094 = "TIMING_RECORD_NEGATIVE_8094"
                if (!Rehearsal8339.doorBindsNow8342(r8094, l8059)) return@let
                val binding = bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, at) ?: return@let
                try { PipelineHealthCollector.labelInc("${r8094}_${l8059}_$at") } catch (_: Throwable) {}
                recordAssessment8083(ts, l8059, setup8083, Verdict8083.DEFER, binding, 1.0, nowMs)
                observeTail7996(ts, lane, binding, nowMs); return binding
            }
            val prior8083 = try { LiveTruth8064.lanePrior8083(l8059, nowMs) } catch (_: Throwable) { null }
            val proven8059 = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenSetup8056(ts, l8059, nowMs) } catch (_: Throwable) { null }
            // V5.0.8094 — no fired setup is proven and the classified setup's own label record is losing (12+ labels,
            // mean + SE < 0, no runner-tail exemption): refused. A proven fired setup is the strategy instead (multi-strategy).
            if (proven8059 == null && !admittedJudged8201 && !trigger8468 && !cellOrKindProven8094(ts, l8059, nowMs)) (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.pickedSetupNegative8094(ts, l8059, nowMs) } catch (_: Throwable) { null })?.let { neg ->
                val r8094 = "PICKED_SETUP_RECORD_NEGATIVE_8094"
                if (!Rehearsal8339.doorBindsNow8342(r8094, l8059)) return@let
                val binding = bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, neg) ?: return@let
                try { PipelineHealthCollector.labelInc("${r8094}_${l8059}_$neg") } catch (_: Throwable) {}
                recordAssessment8083(ts, l8059, setup8083, Verdict8083.REFUSE, binding, 1.0, nowMs)
                observeTail7996(ts, lane, binding, nowMs); return binding
            }
            // V5.0.8094 — the tactic this coin would trade as has a losing realised record in this lane: only a proven setup
            // (honest labels, mean - SE > 0 on 30+) may still trade it, so the tactic can re-prove itself; nothing else does.
            // (a token whose own cell / kind is proven is not refused on the tactic alone: 8094 missed HULKED +1984%,
            // smol +1862%, MrBeast +972% here.)
            if (admittedJudged8201) try {
                val dup = (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.timingNegative8094(ts, l8059, nowMs) } catch (_: Throwable) { null })?.let { "TIMING" }
                    ?: (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.pickedSetupNegative8094(ts, l8059, nowMs) } catch (_: Throwable) { null })?.let { "PICKED_SETUP" }
                    ?: (try { com.lifecyclebot.engine.learning.TacticSwitcher.losingTacticFor8094(ts, l8059) } catch (_: Throwable) { null })?.let { "TACTIC" }
                if (dup != null) PipelineHealthCollector.labelInc("ADMITTED_SPECIFIC_DUPLICATE_VETO_STOOD_DOWN_8201_${dup}_$l8059")
            } catch (_: Throwable) {}
            if (proven8059 == null && !admittedJudged8201 && !cellOrKindProven8094(ts, l8059, nowMs)) (try { com.lifecyclebot.engine.learning.TacticSwitcher.losingTacticFor8094(ts, l8059, setup8083) } catch (_: Throwable) { null })?.let { t ->
                val r8094 = "TACTIC_RECORD_LOSING_8094"
                if (!Rehearsal8339.doorBindsNow8342(r8094, l8059)) return@let
                val binding = bindingReason9325(ts, l8059, r8094, nowMs, setup8083, paper, t) ?: return@let
                try { PipelineHealthCollector.labelInc("${r8094}_${l8059}_$t") } catch (_: Throwable) {}
                recordAssessment8083(ts, l8059, setup8083, Verdict8083.REFUSE, binding, 1.0, nowMs)
                observeTail7996(ts, lane, binding, nowMs); return binding
            }
            // V5.0.8060 — any MEASURED edge counts, not only a named setup: 5.0.8059 refused 4,879 vs 145 admitted and
            // turned away POKEMON +1,077% and Gemini +708% — runners often fire no named setup. The coin's own cell
            // proven (30+ labels, mean - SE > 0), a lane-beating runner cell, a proven specialist or a tail ticket also
            // carry live money.
            // V5.0.8072 — or a runner ticket: a small capped budget of unproven buys in the best honest-label group
            // (graduated PumpSwap coins at $10k-$100k), held on the lifecycle rules (RunnerTicket8073).
            // The proven-only door (LIVE_PROVEN_SETUP_ONLY_8059) is removed: it refused every coin without a proven-positive
            // record, and with labels lost (35 % priced) "no evidence" read as "proven bad" for every lane. A lane trades from
            // its educated base; the measured-negative doors above (picked setup / timing / tactic record losing) still bind.
            if (candidateSpecificAdmission8136) try { PipelineHealthCollector.labelInc("LIVE_CANDIDATE_ADMISSION_CLEARED_PROVEN_ONLY_8161_$l8059") } catch (_: Throwable) {}
            if (genericNative8211) try { PipelineHealthCollector.labelInc("LIVE_GENERIC_NATIVE_ECONOMIC_ADMIT_8211_$l8059") } catch (_: Throwable) {}
            provenOnlyAdmitted8059.incrementAndGet()
            SelectionDoors8310.admitRefusal8310(ts, l8059, setup8083, nowMs)?.let { r8310 -> recordAssessment8083(ts, l8059, setup8083, Verdict8083.REFUSE, r8310, 1.0, nowMs); observeTail7996(ts, lane, r8310, nowMs); return r8310 }  // V5.0.8310
            // V5.0.8065 — no buying the top of a spike: 5.0.8063 filled at $300-700k caps right after the rip and was
            // stopped out within a minute (FdZRSo -22% in 11 s). A coin up 80%+ off its recent low and still within
            // 12% of its high, or up 100%+ in 5 minutes, waits for its pullback / base.
            val snap8065 = try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts) } catch (_: Throwable) { null }
            // V5.0.8094 — a runner is "up 80% off its low" by definition; where this token's own cell / kind is proven (graded
            // from the fill latency, so the chase is already in the record) the spike rule stands down.
            // V5.0.8243 — a candidate-specific ADMIT rests on a SUPPORTED record graded from the fill latency (the chase is
            // in the record), exactly the cell / kind case above: the spike heuristic stands down for it too (8241: CUyZ
            // +1774% refused CHASING_SPIKE after ADMIT:SPECIFIC_EDGE_PROVEN). The admitted-terminal count is kept.
            // V5.0.8310 D4 — in a lane whose verified live closes lose, a label-only cell / kind proof no longer stands the
            // spike rule down (SelectionDoors8310); a developing runner grab and the rule's own tail audit still do.
            if (snap8065 != null) chaseRefusal8397(ts, l8059, snap8065.runupFromLocalLowPct,
                snap8065.currentVsPeak, nowMs, admittedJudged8201)?.let { reason ->
                if (candidateSpecificAdmission8136) {
                    RegressionRestore8298.note8298("CHASE", l8059)
                    admittedTerminal8201(ts, lane, reason, candidateVersion)
                }
                observeTail7996(ts, lane, reason, nowMs)
                return reason
            }
            // Keep watch-first on the same immutable admission snapshot as the preceding live checks.
            // 8213: the same qualified native admission also clears an UNMEASURED thin-cell wait.
            // A measured-negative band/cell and every other watch refusal still bind in watchFirst7994.
            watchFirst7994(ts, lane, nowMs, candidateVersion, admission8136, paper)?.let {
                if (!Rehearsal8339.doorBindsNow8342(it, l8059)) return@let
                if (candidateSpecificAdmission8136) admittedTerminal8201(ts, lane, it, candidateVersion)
                observeTail7996(ts, lane, it, nowMs); return it
            }
        }
        val why = liveRefusalCore7970(ts, lane, paper, nowMs, candidateSpecificAdmission8136, genericNative8211, resolvedAdmission, candidateVersion)
        if (!paper) observeTail7996(ts, lane, why, nowMs)
        if (!paper && !FdgGate8365.shadowOnly8393() && candidateSpecificAdmission8136) admittedTerminal8201(ts, lane, why ?: "ALLOW", candidateVersion)
        // V5.0.8083 — one immutable assessment per candidate: the verdict FDG / sizing / trade plan read, and the setup
        // this live buy's close is filed under (LiveTruth8064), so refusals stay attributable to token + strategy.
        if (!paper) try {
            val l8083 = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
            // V5.0.8094 — the strategy the trade is admitted and executed as (selected), so the close files under it.
            val setupAt = admittedSetup(resolvedAdmission) { try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, l8083, nowMs) } catch (_: Throwable) { null } }
            val factor = if (why == null) (try { LiveTruth8064.lanePrior8083(l8083, nowMs).sizeFactor } catch (_: Throwable) { 1.0 }) else 1.0
            recordAssessment8083(ts, l8083, setupAt, if (why == null) Verdict8083.ADMIT else Verdict8083.REFUSE, why ?: "ADMIT", factor, nowMs)
            // Real live admission is recorded only after the final hold/niche/timing verdict below.
        } catch (_: Throwable) {}
        // V5.0.7970 — a live admit in a proven runner cell is held like a runner.
        if (why == null && !paper && !FdgGate8365.shadowOnly8393()) try {
            if (com.lifecyclebot.engine.RunnerGrab7967.noteAdmit7970(ts, nowMs)) notePositive7975(ts.mint, nowMs)
        } catch (_: Throwable) {}
        // V5.0.8224 — live pipeline trace: the live edge authority's allow / refusal (reason) stage.
        if (!paper && !FdgGate8365.shadowOnly8393()) try {
            if (why == null) LivePipelineTrace6431.bumpStage(LivePipelineTrace6431.Stage.AUTHORITY_ALLOW) else LivePipelineTrace6431.bumpBlockReason(why)
        } catch (_: Throwable) {}
        return why
    }

    private val measuredEdgeAdmitted8060 = AtomicLong(0)

    /** Pure (V5.0.8060): a cell's record proves it pays — 30+ graded labels, mean - SE > 0 net of cost. */
    fun cellProven8060(n: Int, meanPct: Double, sePct: Double): Boolean =
        n >= 30 && meanPct.isFinite() && sePct.isFinite() && meanPct - sePct > 0.0

    private val kindProven8063 = AtomicLong(0)
    private val chaseRefused8065 = AtomicLong(0)
    private val spikeRecorded9177 = AtomicLong(0)

    /** Pure (V5.0.8065): is a buy here chasing a spike (extended off its low and at its high, or a 5-minute rip)? */
    fun chasing8065(runupPct: Double, currentVsPeak: Double, change5mPct: Double): Boolean =
        (runupPct.isFinite() && runupPct >= 80.0 && currentVsPeak.isFinite() && currentVsPeak >= 0.88) ||
            (change5mPct.isFinite() && change5mPct >= 100.0)

    /**
     * Pure (V5.0.8468 — strategy audit fix 4, entry timing): the tighter chase bound for a RUNNER lane past its launch window.
     * Lifetime live runner-lane book: 16 of 30 buys were LOSS_BOUGHT_TOP, because [chasing8065] only refuses a coin 80 %+ off
     * its low within 12 % of its high (or +100 % in 5 minutes): a coin 40-79 % into its pump, at its high, passed. Now a
     * runner lane also waits for the pullback when the coin is 40 %+ off its low within 8 % of its high, or +60 % in 5 minutes.
     */
    fun chasingRunner8468(runupPct: Double, currentVsPeak: Double, change5mPct: Double): Boolean =
        (runupPct.isFinite() && runupPct >= 40.0 && currentVsPeak.isFinite() && currentVsPeak >= 0.92) ||
            (change5mPct.isFinite() && change5mPct >= 60.0)

    /**
     * Pure (V5.0.8468): does the runner bound apply? A runner lane, unless the coin's PROVEN launch age is inside the launch
     * window (LaunchLifecycle8136.LAUNCH_WINDOW_MS): a launch is bought on its own tape bound (early-buyers bar: +60 % off the
     * first print, within 20 % of the peak) in its first minutes. An unknown age is not a launch (nothing is assumed).
     */
    fun runnerChaseApplies8468(runnerLane: Boolean, launchAgeMs: Long?): Boolean =
        runnerLane && !(launchAgeMs != null && launchAgeMs in 0L..LaunchLifecycle8136.LAUNCH_WINDOW_MS)

    /** Pure (V5.0.8468): a lane that buys on a followed wallet's timing (copy / whale / insider): judged by its own record, not this bound. */
    fun followsWallet8468(lane: String?): Boolean {
        val l = lane?.trim()?.uppercase().orEmpty()
        return listOf("COPY", "WHALE", "INSIDER", "SHARK").any { l.contains(it) }
    }

    /** V5.0.8063 — a 30+ label kind book (lane x venue x cap band, or lane x narrative) for [ts] reads mean - SE > 0. */
    /**
     * V5.0.8094 — this token's own graded cell (source x lane x cap band x age band) or its kind (venue x cap band, narrative)
     * is proven to pay in [lane]: 30+ labels at the executable price, mean - SE above the margin.
     */
    /**
     * Pure (V5.0.8094): a cell proven by its WIN RATE — 30+ labels, the Wilson lower bound of the win rate above 55% and a
     * positive mean. Runner cells' means are carried by a few huge labels whose spread can swamp mean - SE even when three
     * coins in four pay (8094: n65 wr75% +737%); the win count is the robust witness.
     */
    fun cellWinsProven8094(n: Int, winRate: Double, meanPct: Double): Boolean {
        if (n < 30 || !winRate.isFinite() || !meanPct.isFinite() || meanPct <= 0.0) return false
        val z = 1.96; val nn = n.toDouble(); val p = winRate.coerceIn(0.0, 1.0)
        val lb = (p + z * z / (2 * nn) - z * kotlin.math.sqrt(p * (1 - p) / nn + z * z / (4 * nn * nn))) / (1 + z * z / nn)
        return lb > 0.55
    }


    // V5.0.8290 — every "proven" read below is LiveAdmissionProof8290's: not OUTLIER_SUSPECT, and the executable mean past
    // the lane's realised shortfall (0 outside LIVE). The win-rate proof reads the same shifted mean.
    fun cellOrKindProven8094(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        val st = ForwardReturnLabeler7731.cellStatFor(ts, lane, nowMs)
        (st != null && (LiveAdmissionProof8290.cellSurvives8290(st, lane, nowMs) || cellWinsProvenLive8290(st, lane, nowMs))) || kindProven8063(ts, lane)
    } catch (_: Throwable) { false }

    /** V5.0.8290 — [cellWinsProven8094] on a record that is not suspect, its mean read past the lane's realised shortfall. */
    internal fun cellWinsProvenLive8290(st: ForwardReturnLabeler7731.CellStat, lane: String, nowMs: Long): Boolean =
        !st.outlierSuspect8185 && cellWinsProven8094(st.n60, st.winRate60, st.meanNet60Pct - LiveAdmissionProof8290.laneExtra8290(lane, nowMs))

    private fun kindProven8063(ts: TokenState, lane: String): Boolean {
        val ok = try { ForwardReturnLabeler7731.kindStatsFor8063(ts, lane).any { LiveAdmissionProof8290.cellSurvives8290(it, lane) } } catch (_: Throwable) { false }
        if (ok) kindProven8063.incrementAndGet()
        return ok
    }

    /** V5.0.8060 — measured edge other than a named setup: proven cell, runner cell, specialist, tail ticket. */
    /**
     * V5.0.8080 — bounded cold start: the coin's exact setup clears LanePlaybook7907.coldStartSetup8080 on its own exit
     * family, and fewer than [COLD_BUDGET_8080] live entries were admitted this way in the last [COLD_WINDOW_MS_8080].
     * Every later gate (proven-losing setup, Cortex, net edge, lane fit, dead launch, buy door, route, rug) still applies.
     */
    /** V5.0.8092 — CONFIRMED cold-start entries only (mint -> confirmed live fill); failed/deferred attempts release. */
    internal val coldAdmits8080 = ConcurrentHashMap<String, Long>()
    /** V5.0.8092 — admitted but unconfirmed attempts (mint -> admitMs). */
    internal val coldPending8092 = ConcurrentHashMap<String, Long>()
    internal const val COLD_BUDGET_8080 = 3
    internal const val COLD_WINDOW_MS_8080 = 6L * 3_600_000L
    /** V5.0.8092 — an attempt that never filled releases the budget slot after this window. */
    internal const val COLD_PENDING_MS_8092 = 10L * 60_000L

    /** V5.0.8092 — expire stale pending attempts; a failed/deferred buy must not burn the 6h cold budget. */
    internal fun coldPendingSweep8092(nowMs: Long) {
        coldPending8092.entries.removeIf { nowMs - it.value >= COLD_PENDING_MS_8092 }
    }

    /** V5.0.8092 — a confirmed live fill promotes this mint's pending cold-start attempt into the confirmed budget. */
    fun coldStartConfirm8092(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        synchronized(coldAdmits8080) {
            val at = coldPending8092.remove(mint) ?: return
            if (coldAdmits8080.putIfAbsent(mint, at) == null) try {
                PipelineHealthCollector.labelInc("LIVE_COLD_START_CONFIRMED_8092")
                ForensicLogger.lifecycle("LIVE_COLD_START_CONFIRMED_8092", "mint=${mint.take(10)}")
            } catch (_: Throwable) {}
        }
    }

    /**
     * Pure (V5.0.8080): may [mint] be admitted on cold start, given [admits] (mint -> first admission)? A mint already
     * admitted in the window keeps its place (it is re-evaluated every cycle); a new mint needs a free slot of the
     * [COLD_BUDGET_8080] distinct coins per window.
     */
    fun coldBudgetOpen8080(admits: Map<String, Long>, mint: String, nowMs: Long): Boolean {
        val live = admits.filterValues { nowMs - it in 0L until COLD_WINDOW_MS_8080 }
        return mint in live || live.size < COLD_BUDGET_8080
    }

    /** Pure (V5.0.8094): confirmed AND in-flight cold starts share the [COLD_BUDGET_8080]; a mint holding a place keeps it. */
    fun coldBudgetOpen8094(confirmed: Map<String, Long>, pending: Map<String, Long>, mint: String, nowMs: Long): Boolean {
        val live = confirmed.filterValues { nowMs - it in 0L until COLD_WINDOW_MS_8080 }.keys + pending.keys
        return mint in live || live.size < COLD_BUDGET_8080
    }

    /**
     * V5.0.8113 §THE_RUN_IS_THE_PROOF. 5.0.8111: Zeo +1,707% missed on LIVE_PROVEN_SETUP_ONLY_8059. A run the bot confirms
     * live — a RunnerPlay8018 re-entry ticket (+100% over its decision price inside 4 h, chart firming or standing with
     * buyers; 30-minute record n89 +19.9%) or a RunnerGrab7967 grab (forming in a cell proven to run: n20+, mean - SE >=
     * +20%; record n19 +105.7%) — cleared watch-first but died at the proven-only door and the spike-chase rule, both
     * checked first. Those runs are their own evidence, each with its own closed loop that stands it down when its graded
     * record turns negative. Hard safety, Mayhem, dead launch, Cortex, net edge, sizing and the buy door still decide.
     */
    private fun runnerForming8113(ts: TokenState, nowMs: Long): Boolean {
        val ok = (try { com.lifecyclebot.engine.RunnerPlay8018.ticketActive8018(ts.mint, nowMs) } catch (_: Throwable) { false }) ||
            (try { com.lifecyclebot.engine.RunnerGrab7967.grab7967(ts.mint, nowMs) } catch (_: Throwable) { false })
        if (ok) try { PipelineHealthCollector.labelInc("LIVE_PROVEN_RUNNER_FORMING_8113") } catch (_: Throwable) {}
        return ok
    }

    /**
     * V5.0.9257 §THE_FORMING_RUN_PASSES_PAPER_FIRST — owner, 4 Dec 18:51: PROJECT_SNIPER, MOONSHOT and CORE carried the bot live
     * and it hit its own 1,100 % winners; 8113 bought 34fph3 at +1,238 % on its runner ticket, which passed this chase rule
     * (8115 reverted it; 8337 / 8418 removed it under "stop buying tops"). Asked, the owner chose "paper first": in those three
     * lanes a coin the phone grades as a forming run (runnerForming8113: an active RunnerPlay8018 ticket or a RunnerGrab7967
     * grab) passes the chase rule in PAPER, and each lane's first paper pass per full mint is played on its own prints.
     * LIVE takes the pass once that lane's completed trial paid: n >= 100, mean - 2 SE > 0 after the 3 % modeled round trip,
     * with no unresolved matured trial members. Safety, data, current executable costs and holds still bind.
     */
    internal val FORMING_RUN_LANES_9257 = setOf("PROJECT_SNIPER", "MOONSHOT", "CORE")
    private const val FORMING_RUN_PASS_9257 = "FORMING_RUN_PASS_9257"

    /**
     * Pure: does a forming run in a listed lane pass the chase rule? [paper] mode, or LIVE with [coinOwn]: the coin's own
     * buyers arriving in its current wave, not at its own high (V5.0.9845, R304; was a lane's pooled trial record).
     */
    internal fun formingRunPasses9257(laneListed: Boolean, forming: Boolean, paper: Boolean, coinOwn: Boolean): Boolean =
        laneListed && forming && (paper || coinOwn)

    private fun formingRunPass9257(ts: TokenState, lane: String, nowMs: Long): Boolean {
        val l = lane.trim().uppercase()
        if (l !in FORMING_RUN_LANES_9257) return false
        val paper = entryContext8392.get()?.paper ?: (try { com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false })
        val forming = runnerForming8113(ts, nowMs)
        val own = !paper && forming && (try { ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false })
        return formingRunTrial9302(ts.mint, l, nowMs, paper, forming, own)
    }

    /** The same decision seam both enrolls PAPER passes and consumes their completed LIVE proof. */
    /**
     * V5.0.9845 §THE_FORMING_RUN_IS_JUDGED_ON_ITS_OWN_COIN (R304) — owner, 28 Dec 2026: "0 averages should have influence",
     * "the sliding profit locks only run in paper... hundreds of features... sit dormant". LIVE took this pass only once the
     * lane's trial had n >= 100 and mean - 2 SE > 0, a pooled lane record; the 27 to 29 Dec reports held 19 members, 16 never
     * graded, so the door that bought 34fph3 at +1,238 % (8113) never opened live. A live forming coin now passes on its own
     * facts: its run (the RunnerPlay ticket or RunnerGrab, [forming]) and [coinOwn], its buyers arriving in its current wave
     * and not at its own high (ChartDirection9607.runNow9840, R276). The lab's replay (29 Dec): the door bare would have bought
     * RADIUM, TikTok US, FLOWER, Aguri and BIND, which fell 70 to 90 %; it is never opened bare. The stage read (R267), R276
     * at signing, safety, data, costs and holds still bind after it. Every live forming coin, passed or not, joins the trial
     * so it is graded on its own prints; the trial records, it no longer decides.
     */
    internal fun formingRunTrial9302(mint: String, lane: String, nowMs: Long, paper: Boolean, forming: Boolean,
                                     coinOwn: Boolean = false): Boolean {
        if (!forming || lane !in FORMING_RUN_LANES_9257 || nowMs <= 0L || !FormingRunProof9302.fullMint(mint)) return false
        val pass = formingRunPasses9257(lane in FORMING_RUN_LANES_9257, forming, paper, coinOwn)
        if (pass) {
            try { if (paper) PerCoinTruth9256.noteFormingPass9302(mint, lane, nowMs, true) else PerCoinTruth9256.noteFormingShadow9526(mint, lane, nowMs) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("${FORMING_RUN_PASS_9257}_${if (paper) "PAPER" else "LIVE"}_$lane") } catch (_: Throwable) {}
        } else if (!paper) {
            // V5.0.9526 §R13_TRIAL_FILLS_ON_A_LIVE_PHONE — the trial took members only from PAPER passes, and a phone in LIVE mode
            // makes none (22:01 report, build 9511: mode=LIVE, the paper book refused 9,277 times, trial entries 0 of 20,000, CORE /
            // MOONSHOT / PROJECT_SNIPER n=0). Live could never earn the pass it was promised. A forming coin the live chase rule
            // still refuses is now enrolled as a shadow member: not bought, no pass given here, graded on its own prints by the
            // same worker under the same n >= 100 and mean - 2 SE > 0 test. The pass itself is unchanged (`pass` above).
            try { PerCoinTruth9256.noteFormingShadow9526(mint, lane, nowMs) } catch (_: Throwable) {}
        }
        return pass
    }

    /**
     * The canonical chase decision. The 8373 restoration admitted an active, independently
     * guarded RunnerPlay ticket; deleting its compatibility caller in 8392 lost that case.
     * A ticket clears this heuristic only. Data, exact safety, executable costs and holds still bind.
     */
    internal fun chaseRefusal8397(
        ts: TokenState, lane: String, runupFromLowPct: Double, currentVsPeak: Double,
        nowMs: Long, admittedJudged: Boolean = false,
    ): String? {
        // V5.0.8468 — a runner lane past its launch window also refuses the tighter 40 % / 8 % / +60 %-in-5m bound (chasingRunner8468).
        // V5.0.9177 §THE_5_MINUTE_SPIKE_IS_NOT_A_TOP — the arms that refuse on the 5-minute change alone (+100 %, runner +60 %) are
        // recorded, never refused: the owner's bank (READY first per coin, the hour after, 35 % trail, 6.4 % round trip) has the
        // coins they refuse paying more than the ones they pass — chg5m >= 100 n1,692 +7.9 % +- 3.2 vs -0.6 %; >= 60 n2,323 +5.4 %
        // vs -0.6 %, both halves; in the measured READY pocket n86 +43.2 % vs +40.9 %. The run-off-the-low-near-the-high arms bind.
        val runnerApplies9177 = runnerChaseApplies8468(
            (try { com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false }) && !followsWallet8468(lane),
            try { CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) } catch (_: Throwable) { null },
        )
        val spike8065 = chasing8065(runupFromLowPct, currentVsPeak, Double.NaN)
        val runner8468 = !spike8065 && runnerApplies9177 && chasingRunner8468(runupFromLowPct, currentVsPeak, Double.NaN)
        if (!spike8065 && !runner8468) {
            if (chasing8065(runupFromLowPct, currentVsPeak, ts.lastPriceChange5m) ||
                (runnerApplies9177 && chasingRunner8468(runupFromLowPct, currentVsPeak, ts.lastPriceChange5m))) {
                spikeRecorded9177.incrementAndGet()
                try { PipelineHealthCollector.labelInc("CHASE_5M_SPIKE_RECORDED_9177_$lane") } catch (_: Throwable) {}
            }
            return null
        }
        // superseded by V5.0.8418 — an active RunnerPlay8018 re-entry ticket no longer exempts the coin from the chase rule
        // (8373 / 8397 restored the 8114 exemption): DIRECTIVE_LEDGER #10 (owner fix block 8337 FIX 6b) keeps the chase
        // exemption for an EARLY run that is also a grab only. A re-entry ticket is +100% over its decision price by
        // definition; it waits for its pullback (8115: 8113 bought 34fph3 on a ticket at +1,238%). Counted, not exempted.
        if (try { com.lifecyclebot.engine.RunnerPlay8018.ticketActive8018(ts.mint, nowMs) } catch (_: Throwable) { false })
            try { PipelineHealthCollector.labelInc("CHASE_RUNNER_TICKET_NOT_EXEMPT_8418_$lane") } catch (_: Throwable) {}
        // V5.0.9257 — PROJECT_SNIPER / MOONSHOT / CORE: a forming run passes in PAPER; LIVE once its passes paid (formingRunPass9257)
        if (formingRunPass9257(ts, lane, nowMs)) return null
        // V5.0.8516 — the early-run stand-downs buy a run as it develops, never the tick pinned at its high: lifetime live
        // runner admits were LOSS_BOUGHT_TOP 19 / 35 (best excursion < +5 %). A grab still under the 8117 bound is bought
        // once it has come at least [AT_HIGH_VS_PEAK_8516] off the high; pinned at the high the chase rule binds.
        val offHigh8516 = offTheHigh8516(currentVsPeak)
        if (!offHigh8516) try { PipelineHealthCollector.labelInc("CHASE_NOT_STOOD_DOWN_AT_HIGH_8516_$lane") } catch (_: Throwable) {}
        if (offHigh8516 && developingRunGrab8117(ts, runupFromLowPct, nowMs)) return null
        // V5.0.8418 — the grab lane's own admit (RunnerGrabLane8343: full safety, exit-safe venue, forming run, 1.5x at the
        // grab size, the 8329 chase cap) is the 8117 developing run too: still early by the same bound, it is bought on the
        // way up. 8416: 435 live grab-lane admits, 0 buys — a forming run is "up 80% off its low near its high" by definition.
        val grabLane8418 = try { com.lifecyclebot.engine.RunnerGrabLane8343.admitted8343(ts.mint, lane, nowMs) } catch (_: Throwable) { false }
        if (offHigh8516 && grabLaneEarly8418(grabLane8418, runupFromLowPct, ts.lastPriceChange5m)) {
            try { PipelineHealthCollector.labelInc("CHASE_STOOD_DOWN_GRAB_LANE_EARLY_8418_$lane") } catch (_: Throwable) {}
            return null
        }
        // The label-record stand-downs (a proven cell / kind, a candidate-specific admission, the rule's own tail audit) are
        // removed: with 35 % of labels priced, the lost labels are mostly coins that died, so those records read survivors and
        // waved tops through (pipeline report: FDG_ADMIT -29.1 % forward, runnerAdmits LOSS_BOUGHT_TOP=13). Only a run the bot
        // confirms early (the 8117 / 8418 early-run bound) is bought on the way up.
        // V5.0.9455 — the chase rule's no is the coin's entry-timing verdict on this lane (per-coin backtest: admitted coins it refuses
        // n1,320 -20.4 % median -44.3 vs n3,671 -13.9 % median -24.1), held so the admission answers it while the price holds (+-5 %).
        try { VerdictLedger9455.laterNo9455(ts.mint, lane, VerdictLedger9455.Family9455.TIMING,
            if (runner8468) "CHASING_RUNUP_8468" else "CHASING_SPIKE_8065", VerdictLedger9455.metricsOf9455(ts), nowMs) } catch (_: Throwable) {}
        // V5.0.9461 — the chase rule is a learned entry-timing verdict (PerCoinTruth9256.FLUID_TIMING_9461): the coin is filed under
        // it and graded on its own path; it refuses once that record proves the coins it refuses lose.
        if (try { PerCoinTruth9256.asideAt9256("CHASING_SPIKE_8065", ts.mint, lane, nowMs) } catch (_: Throwable) { false }) {
            try { PipelineHealthCollector.labelInc("CHASE_STOOD_ASIDE_9461_$lane") } catch (_: Throwable) {}
            return null
        }
        chaseRefused8065.incrementAndGet()
        // V5.0.8468 — the same chase terminal (FDG class, rehearsal, taxonomy, tail audit read it), counted apart.
        try { PipelineHealthCollector.labelInc(if (runner8468) "CHASING_RUNUP_8468_$lane" else "CHASING_SPIKE_8065_$lane") } catch (_: Throwable) {}
        return "CHASING_SPIKE_8065"
    }

    /**
     * V5.0.8113 — a READY specialist whose lane's own record of being shadowed proves the shadowing refuses winners
     * (veto audit SHADOW_NOT_PRIMARY@<lane>: 8111 SHITCOIN n500 +23.0%, all-lane +12.3%, REFUSING_WINNERS). That is the
     * measured forward return of exactly this population (coins this lane qualified), so it is the candidate's evidence.
     */
    /**
     * V5.0.8117 §BUY_THE_RUN_AS_IT_DEVELOPS. Owner: "we buy runners as they develop, not at their peak". The chase rule
     * refuses a coin up 80%+ off its low and near its high, which is also what a run looks like while it develops; 8115
     * restored it for every confirmed run after 8113 bought 34fph3 at +1,238%. A RunnerGrab7967 grab (forming in a cell
     * proven to run) that is still EARLY — under [EARLY_RUNUP_MAX_PCT_8117]% off its local low and under
     * [EARLY_CHG5M_MAX_PCT_8117]% in 5 minutes — is bought on the way up. Re-entry tickets (+100% already) keep the chase
     * rule and wait for their pullback.
     */
    private fun developingRunGrab8117(ts: TokenState, runupFromLowPct: Double, nowMs: Long): Boolean {
        if (!earlyRun8117(runupFromLowPct, ts.lastPriceChange5m)) return false
        val ok = try { com.lifecyclebot.engine.RunnerGrab7967.grab7967(ts.mint, nowMs) } catch (_: Throwable) { false }
        if (ok) try { PipelineHealthCollector.labelInc("CHASE_STOOD_DOWN_DEVELOPING_RUN_8117") } catch (_: Throwable) {}
        return ok
    }

    /** Pure (V5.0.8418): a grab-lane admit still inside the 8117 early-run bound (the chase rule stands down for it). */
    internal fun grabLaneEarly8418(grabLaneAdmitted: Boolean, runupFromLowPct: Double, chg5mPct: Double): Boolean =
        grabLaneAdmitted && earlyRun8117(runupFromLowPct, chg5mPct)

    /** V5.0.8516 — at or above this fraction of the local high the coin is pinned at its top (the 8468 runner bound: within 8 %). */
    internal const val AT_HIGH_VS_PEAK_8516 = 0.92

    /** Pure (V5.0.8516): has the coin come off its high enough that an early-run stand-down buys a developing run, not the top? Unknown = no. */
    internal fun offTheHigh8516(currentVsPeak: Double): Boolean = currentVsPeak.isFinite() && currentVsPeak > 0.0 && currentVsPeak < AT_HIGH_VS_PEAK_8516

    private const val EARLY_RUNUP_MAX_PCT_8117 = 150.0
    private const val EARLY_CHG5M_MAX_PCT_8117 = 100.0

    /** Pure (V5.0.8117): is a forming run still early enough to buy (not at its peak)? V5.0.8337 — internal: retired compatibility gate reads it. */
    internal fun earlyRun8117(runupFromLowPct: Double, chg5mPct: Double): Boolean =
        runupFromLowPct.isFinite() && runupFromLowPct < EARLY_RUNUP_MAX_PCT_8117 &&
            (!chg5mPct.isFinite() || chg5mPct < EARLY_CHG5M_MAX_PCT_8117)

    private fun shadowAuditAdmits8113(ts: TokenState, lane: String): Boolean {
        val ok = try {
            com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.entry(lane, ts.mint)?.state == com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.State.READY &&
                com.lifecyclebot.engine.SpecialistOwnership7951.shadowRefusesWinners8094(lane)
        } catch (_: Throwable) { false }
        if (ok) try { PipelineHealthCollector.labelInc("LIVE_PROVEN_SHADOW_AUDIT_8113_$lane") } catch (_: Throwable) {}
        return ok
    }

    /**
     * V5.0.9746 §A_LIVE_BUY_NEEDS_A_LIVE_YES (R232) — owner, 27 Dec 2026: "eliminating the bad behaviour it keeps repeating".
     * Three of his live buys carry no live admission at all, and all three lost. HODL (Hh3oTa) was still waiting for its history:
     * LIFE_LOOKUP_9603 is a refusal that is not "specific", this gate obeyed only specific ones, and its own chart read, 0.4 s
     * before the call, said no buyers. 4o8bsh carried a run ticket: for such a coin RunnerDefer8297 turned one unread input into no
     * decision at all, so no check after it was asked. A live meme buy now needs the admission's ADMIT.
     * An admission that could not be read is [LIVE_UNREAD_9746]. Pure: the no the gate gives for [d], null when it may go on
     * (an ADMIT) or when the data wait below answers it.
     */
    internal fun liveNo9746(d: CandidateAdmission8136.Decision8136?): String? = when (d?.terminal) {
        null -> LIVE_UNREAD_9746
        CandidateAdmission8136.Terminal8136.REFUSE -> "CANDIDATE_ADMISSION_8136_${d.reason}"
        else -> null
    }
    internal const val LIVE_UNREAD_9746 = "LIVE_ADMISSION_UNREAD_9746"

    /** The run or measured edge that used to skip the whole admission (8297, 8399) answers only the unread flow / stage. No ticket is issued here. */
    internal fun answersFlow9746(ts: TokenState, lane: String, nowMs: Long): Boolean =
        runnerForming8113(ts, nowMs) || (try { com.lifecyclebot.engine.RunnerTicket8073.wouldAdmit8538(ts, nowMs) } catch (_: Throwable) { false }) ||
            measuredEdge8060(ts, lane, nowMs, paper9320 = false)

    private fun measuredEdge8060(ts: TokenState, lane: String, nowMs: Long,
                                 candidateVersion9320: Long = 0L, paper9320: Boolean? = null): Boolean {
        val st = try { ForwardReturnLabeler7731.cellStatFor(ts, lane, nowMs) } catch (_: Throwable) { null }
        val ok = LiveAdmissionProof8290.cellSurvives8290(st, lane, nowMs) ||   // V5.0.8290
            // V5.0.8468 — the lane's own brain qualifies the coin and that trigger is proven at the lane's horizon (LaneTrigger8468).
            (try { LaneTrigger8468.admits8468(ts, lane) } catch (_: Throwable) { false }) ||
            // V5.0.8063 — or the coin's kind has proven it pays in this lane (venue x cap band, or narrative).
            kindProven8063(ts, lane) ||
            (try { com.lifecyclebot.engine.RunnerGrab7967.cellBeatsLane7970(ts, lane, nowMs) } catch (_: Throwable) { false }) ||
            (try { SpecialistMiner7972.match7972(ts, lane, nowMs, candidateVersion9320,
                if (FdgGate8365.shadowOnly8393()) null else paper9320) } catch (_: Throwable) { null }) != null ||
            // V5.0.8064 — a tail ticket is no longer live money: it is proven on a replayed exit ladder at the peak, the
            // exit live cannot bank (spike tiers fired=0 in 5.0.8063). It still clears watch-first for a proven coin.
            // V5.0.8062 — an expert wallet (owner / top trader) bought it in the last 15 min and the copy book clears
            // this lane's measured round trip.
            (try {
                com.lifecyclebot.engine.ExpertWallets7962.expertEntryLive7962(ts.mint, nowMs) &&
                    SignalSourceProof7291.copyEdgeAtGap8062(NetEdge8030.costPct8030(lane, NetEdge8030.DEFAULT_TICKET_SOL, ts.lastLiquidityUsd) / 100.0)
            } catch (_: Throwable) { false })
        if (ok) measuredEdgeAdmitted8060.incrementAndGet()
        return ok
    }

    // ── V5.0.7994 — WATCH FIRST ──
    //
    // Owner, after a reset: "isn't that pretty slow while risking live capital?" The forward
    // labeler grades every coin the bot looks at (hundreds an hour) whether it buys or not, so a
    // live buy adds almost nothing to learning and costs real SOL. 5.0.7991 bought fresh launches
    // whose cell already read -9.5% (n106) and -5.7% (n74). A live entry now needs its own cell
    // (source | lane | mcap band | age band) to read at least [WATCH_MIN_N_7994] labels with a
    // non-negative 5-minute net mean, or a promoted specialist match. Everything else is watched.
    private const val WATCH_MIN_N_7994 = 10
    private val watched7994 = java.util.concurrent.atomic.AtomicLong(0)
    private val cleared7994 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure. V5.0.7994 — may live money enter a cell with [n] labels and [meanPct] 5-minute net mean? */
    fun cellEarnsLive7994(n: Int, meanPct: Double): Boolean = n >= WATCH_MIN_N_7994 && meanPct.isFinite() && meanPct >= 0.0

    private val bandRefused8019 = AtomicLong(0)
    private val priorsCleared8019 = AtomicLong(0)
    private const val BAND_MIN_N_8019 = 20

    // V5.0.8505 — book-wide label coverage (admitted AND refused aggregates >= MIN_COVERAGE_8474), cached 30 s.
    @Volatile private var bookCoveredAt8505 = 0L
    @Volatile private var bookCoveredVal8505 = true
    fun bookCovered8505(nowMs: Long): Boolean {
        if (nowMs - bookCoveredAt8505 < 30_000L) return bookCoveredVal8505
        // V5.0.8898 — the labeler's pricing NOW (DiagnosisBrief8438.coveredNow8898), as 8505 intended; the lifetime tally held
        // earlier sessions' losses and, before 8898, one loss per lane per coin.
        val v = try {
            com.lifecyclebot.engine.DiagnosisBrief8438.coveredNow8898(true, ForwardReturnLabeler7731.aggregate8438(true)) &&
                com.lifecyclebot.engine.DiagnosisBrief8438.coveredNow8898(false, ForwardReturnLabeler7731.aggregate8438(false))
        } catch (_: Throwable) { true }
        bookCoveredVal8505 = v; bookCoveredAt8505 = nowMs
        return v
    }

    /**
     * Pure (V5.0.8019): a lane x cap band is proven losing on 20+ labels — its upper bound (mean + SE) is below
     * zero. V5.0.8023: was mean - SE < 0, which "proved" every band whose lower bound dipped under zero.


     */
    fun bandLoses8019(n: Int, meanPct: Double, sePct: Double): Boolean =
        n >= BAND_MIN_N_8019 && meanPct.isFinite() && sePct.isFinite() && meanPct + sePct < 0.0

    private fun watchFirst7994(
        ts: TokenState, lane: String, nowMs: Long, candidateVersion: Long = 0L,
        candidateAdmission: CandidateAdmission8136.Decision8136? = null,
        paper9320: Boolean? = null,
    ): String? {
        val st = try { ForwardReturnLabeler7731.cellStatFor(ts, lane, nowMs) } catch (_: Throwable) { null }
        // V5.0.8290 — watch-first clears on a point estimate: never on an outlier-suspect record (its upper bound), and its
        // mean is read past the lane's realised shortfall.
        val watchMean8290 = if (st == null) Double.NaN else st.meanNet60Pct - LiveAdmissionProof8290.laneExtra8290(lane, nowMs)
        val l = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
        val watchEarns9326 = st != null && !st.outlierSuspect8185 && cellEarnsLive7994(st.n60, watchMean8290)
        val band = if (st == null || st.n60 < WATCH_MIN_N_7994) try { ForwardReturnLabeler7731.bandStatFor8019(ts, l) } catch (_: Throwable) { null } else null
        // V5.0.8504 §SURVIVOR_RECORD_IS_NOT_A_VERDICT — a band / cell whose labels mostly went unpriced (resolvedShare below
        // DiagnosisBrief8438.MIN_COVERAGE_8474) holds only the survivors; it is no measured loss. It reads as thin (no evidence
        // either way) so V3/FDG's call stands; a covered negative record still refuses. 8502: 16 BAND_NEGATIVE refusals at 24-37% coverage.
        // V5.0.8505 — 8504 read only the cell's own lifetime share (56-78% on every lane) and never stood down while the
        // labeler's CURRENT pricing was 20-33% (admitted/refused aggregates, the same cohorts the brief judges): 214
        // CELL/BAND_NEGATIVE refusals, 0 stand-downs, 0 buys. The book-wide coverage now gates both verdicts too.
        val bookCovered8505 = bookCovered8505(nowMs)
        val bandMeasured8504 = bookCovered8505 && band != null && band.resolvedShare >= com.lifecyclebot.engine.DiagnosisBrief8438.MIN_COVERAGE_8474
        val cellMeasured8504 = bookCovered8505 && st != null && st.resolvedShare >= com.lifecyclebot.engine.DiagnosisBrief8438.MIN_COVERAGE_8474
        val cellComparable9326 = st != null && !st.outlierSuspect8185 && watchMean8290.isFinite()
        val bandNegative = band != null && bandMeasured8504 && bandLoses8019(band.n60, band.meanNet60Pct, band.stderr60Pct)
        val why = when {
            bandNegative -> "WATCH_FIRST_8019_BAND_NEGATIVE"
            st == null || st.n60 < WATCH_MIN_N_7994 -> "WATCH_FIRST_7994_THIN_CELL"
            !cellMeasured8504 || !cellComparable9326 -> "WATCH_FIRST_7994_THIN_CELL"
            else -> "WATCH_FIRST_7994_CELL_NEGATIVE"
        }
        val cohort9325 = if (why == "WATCH_FIRST_8019_BAND_NEGATIVE") band?.key else st?.key
        // Only a currently applicable negative with a completed compatible durable record outranks the older
        // ticket/specialist/pooled-positive exemptions. Cold, uncovered and positive cells retain their existing paths.
        if (paper9320 != true && !watchEarns9326 && why != "WATCH_FIRST_7994_THIN_CELL" && cohort9325 != null) {
            val qualified9326 = PerCoinTruth9256.contextualDoor9325(why, cohort9325)
            if (qualified9326 != null && PerCoinTruth9256.certified9325(qualified9326, ts.mint, l, nowMs,
                    candidateAdmission?.chosenSetup, "LIVE")) {
                watched7994.incrementAndGet()
                try { PipelineHealthCollector.labelInc(why) } catch (_: Throwable) {}
                return qualified9326
            }
        }
        // V5.0.8072 — a runner ticket is the deliberate unproven buy: it is not watched first.
        if (try { com.lifecyclebot.engine.RunnerTicket8073.isTicket8073(ts.mint, nowMs) } catch (_: Throwable) { false }) {
            // V5.0.8073 — and it is a positive admit: planned at once (no plan wait) and sized up to the route minimum.
            // 5.0.8072: 3 tickets issued, 0 bought — the size resolver refused them sub-routable (288 refusals).
            cleared7994.incrementAndGet(); notePositive7975(ts.mint, nowMs); return null
        }
        if (watchEarns9326 && st != null) {
            cleared7994.incrementAndGet()
            // V5.0.7995 — a cell that pays (+5% or better at 5 minutes) is bought now, not made to wait
            // for a chart setup: NO_PLAN_WAIT_7739 cost the biggest runners (BUM +32,922%, hehe +2,906%,
            // ORA +1,871%, AIA +1,577%) and its refused candidates read +3.9% (n301) / +11.7% (n34).
            if (cellSkipsPlanWait7995(st.n60, watchMean8290)) { notePositive7975(ts.mint, nowMs); planSkips7995.incrementAndGet() }
            return null
        }
        val specialist = try { SpecialistMiner7972.match7972(ts, l, nowMs, candidateVersion,
            if (FdgGate8365.shadowOnly8393()) null else paper9320) } catch (_: Throwable) { null }
        if (specialist != null) { cleared7994.incrementAndGet(); return null }
        // V5.0.8056 — a coin showing a setup this lane has PROVEN pays (30+ labels, mean - SE > 0) is bought now, not
        // watched for its thin cell: runners live in thin cells by nature (5.0.8051: 10 runners 4x+, caught 0). It is
        // planned at once (no plan wait), may be promoted to the route minimum, and a runner setup is held as a runner.
        val proven8056 = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenSetup8056(ts, l, nowMs) } catch (_: Throwable) { null }
        if (proven8056 != null) {
            cleared7994.incrementAndGet(); provenSetupCleared8056.incrementAndGet(); notePositive7975(ts.mint, nowMs)
            if (proven8056.second && !FdgGate8365.shadowOnly8393()) try { com.lifecyclebot.engine.RunnerGrab7967.holdAsRunner7972(ts, nowMs) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("WATCH_FIRST_CLEARED_PROVEN_SETUP_8056_${proven8056.first.take(24)}") } catch (_: Throwable) {}
            return null
        }
        // V5.0.8018 — a confirmed run the bot missed or sold early gets a second entry (RunnerPlay8018).
        if (try { com.lifecyclebot.engine.RunnerPlay8018.ticketActive8018(ts.mint, nowMs) } catch (_: Throwable) { false }) {
            cleared7994.incrementAndGet(); notePositive7975(ts.mint, nowMs)
            return null
        }
        // V5.0.7996 — a tail-proven ticket (its cell / fact pair pays on the 4-hour ladder replay).
        if (try { TailHunter7996.ticket7996(ts, l, nowMs) } catch (_: Throwable) { false }) {
            cleared7994.incrementAndGet(); notePositive7975(ts.mint, nowMs)
            return null
        }
        // V5.0.8019 — a thin cell inside a cap band this lane is PROVEN to lose in (20+ labels across every
        // source and age, mean + SE < 0) is refused on the band's record, not waved through as merely thin:
        // 8018's floor-price launches (filed under $10k once the cap agrees with the price) rode the
        // THIN_CELL stand-down into the bot's worst group (27 live closes, -17.4%).
        if (bandNegative) bandRefused8019.incrementAndGet()
        if (band != null && !bandMeasured8504 && bandLoses8019(band.n60, band.meanNet60Pct, band.stderr60Pct))
            try { PipelineHealthCollector.labelInc("WATCH_FIRST_BAND_UNCOVERED_STOOD_DOWN_8504") } catch (_: Throwable) {}
        if (why == "WATCH_FIRST_7994_THIN_CELL" && st != null && st.n60 >= WATCH_MIN_N_7994 && !cellMeasured8504)
            try { PipelineHealthCollector.labelInc("WATCH_FIRST_CELL_UNCOVERED_STOOD_DOWN_8504") } catch (_: Throwable) {}
        if (st != null && !cellComparable9326)
            try { PipelineHealthCollector.labelInc("WATCH_FIRST_CELL_INVALID_STOOD_DOWN_9326") } catch (_: Throwable) {}
        // A thin cell (too few labels to measure) is no evidence either way: it no longer holds the coin (it was released only
        // by an audited admission). A band or cell MEASURED negative still refuses below.
        if (why == "WATCH_FIRST_7994_THIN_CELL") {
            cleared7994.incrementAndGet()
            // Missing/invalid LIVE cohort evidence abstains; it cannot give TradePlan a positive-evidence receipt.
            // Explicit ticket/proven-cell/specialist/Cortex paths above retain their own positive authority.
            if (paper9320 == true) notePositive7975(ts.mint, nowMs)
            return null
        }
        // V5.0.8153 — the candidate's OWN evidence releases a thin cell (every launch's cell is thin): its strategy valid on
        //    its own record, its kind proven, a run forming in a cell proven to run, a shadow audit, or its admission record's
        //    supported specific edge (StrategyWatch8153). A band / cell measured negative still refuses; the plan still decides.
        specificRelease8153(ts, l, why, nowMs, candidateVersion, candidateAdmission)?.let { basis ->
            cleared7994.incrementAndGet(); watchReleased8153.incrementAndGet()
            try { PipelineHealthCollector.labelInc("WATCH_FIRST_RELEASED_8153_$basis") } catch (_: Throwable) {}
            return null
        }
        // V5.0.8006 — closed loop: watch-first is graded like every other refusal (the veto audit,
        // per lane, on progressively revised labels). When the coins it held back in this lane are
        // proven to win (40+ graded, mean - SE > +2% net of measured cost), it stands down.
        if (try { com.lifecyclebot.engine.cortex.Cortex7885.vetoRefusesWinners8006(why, l) } catch (_: Throwable) { false }) {
            standDown8006.incrementAndGet(); cleared7994.incrementAndGet()
            return null
        }
        // V5.0.8016 — a proven Cortex STRONG read clears watch-first like any other soft refusal. Watch-first
        // returned before the Cortex was ever asked, so in 8014 SHITCOIN's STRONG reads went unbought 31 times
        // at +19.4% (the lane's STRONG bucket +17.9%, authority 0.83) while thin cells held back the runners.
        // A thin cell yields at the Cortex's overrule bar (0.5); a cell measured negative needs full authority.
        if (try { com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, why) } catch (_: Throwable) { false }) {
            cortexCleared8016.incrementAndGet(); cleared7994.incrementAndGet(); notePositive7975(ts.mint, nowMs)
            return null
        }
        val binding = bindingReason9325(ts, l, why, nowMs, candidateAdmission?.chosenSetup,
            paper9320 == true, cohort9325 ?: return null) ?: return null
        watched7994.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(why) } catch (_: Throwable) {}
        return binding
    }

    private val planSkips7995 = java.util.concurrent.atomic.AtomicLong(0)
    private val watchReleased8153 = AtomicLong(0)

    /** V5.0.8153 — the candidate-specific evidence that releases watch-first's THIN cell for [ts] in [lane], or null. */
    private fun specificRelease8153(
        ts: TokenState, lane: String, why: String, nowMs: Long, candidateVersion: Long = 0L,
        candidateAdmission: CandidateAdmission8136.Decision8136? = null,
    ): String? {
        if (why != StrategyWatch8153.THIN_CELL_8153 && why != "WATCH_FIRST_7994_CELL_NEGATIVE") return null
        // V5.0.8256 — the lane cell measured negative is the same lane-wide prior 8240 ranks below the candidate's own
        // supported setup inside the admission; it releases on that record only (not on a thin-cell basis).
        if (why == "WATCH_FIRST_7994_CELL_NEGATIVE") {
            val admission = candidateAdmission ?: try { CandidateAdmission8136.assess8136(ts, lane, nowMs, candidateVersion) } catch (_: Throwable) { null }
            // V5.0.8298 — a measured-negative cell yields only once the lane earned it on realised closes (RegressionRestore8298).
            if (admission != null && admission.admitted && admission.specific && !RegressionRestore8298.specificStandDownEarned8298(lane, nowMs)) {
                RegressionRestore8298.note8298("WATCH_CELL_NEGATIVE", lane)
                return null
            }
            if (admission != null && admission.admitted && admission.specific) {
                try { PipelineHealthCollector.labelInc("WATCH_FIRST_CELL_NEGATIVE_YIELDS_TO_SUPPORTED_SETUP_8256") } catch (_: Throwable) {}
                return "SUPPORTED_SETUP_8256"
            }
            return null
        }
        val tier = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedTier8153(ts, lane, nowMs) } catch (_: Throwable) { null }
        if (StrategyRank8153.evidenced8153(tier)) return StrategyWatch8153.release8153(why, tier, false, false, false, false)
        val kind = try { ForwardReturnLabeler7731.kindStatsFor8063(ts, lane).any { LiveAdmissionProof8290.cellSurvives8290(it, lane, nowMs) } } catch (_: Throwable) { false }
        val admission = if (kind) null else candidateAdmission ?: try { CandidateAdmission8136.assess8136(ts, lane, nowMs, candidateVersion) } catch (_: Throwable) { null }
        return StrategyWatch8153.release8153(why, tier, kind, !kind && runnerForming8113(ts, nowMs), !kind && shadowAuditAdmits8113(ts, lane),
            admission != null && admission.admitted && admission.specific)
    }
    private val standDown8006 = java.util.concurrent.atomic.AtomicLong(0)
    private val cortexCleared8016 = java.util.concurrent.atomic.AtomicLong(0)
    private val provenSetupCleared8056 = java.util.concurrent.atomic.AtomicLong(0)
    private val provenOnlyRefused8059 = java.util.concurrent.atomic.AtomicLong(0)
    private val provenOnlyAdmitted8059 = java.util.concurrent.atomic.AtomicLong(0)

    /** V5.0.7996 — every live decision opens a 4-hour ladder replay (TailHunter7996). */
    private fun observeTail7996(ts: TokenState, lane: String, reason: String?, nowMs: Long) {
        if (entryContext8392.get() != null) return // only the final canonical verdict enters trace/learning
        try { TailHunter7996.observe7996(ts, lane, reason, nowMs) } catch (_: Throwable) {}
        // V5.0.8153 — the live edge gate's verdict is the runner trace's binding gate, with its decision-time evidence.
        try { AdmissionRunnerTrace8144.noteBinding8153(ts, lane, reason, nowMs) } catch (_: Throwable) {}
    }

    /** Pure. V5.0.7995 — a cell whose labels pay +5% net or better is planned at once (no plan wait). */
    fun cellSkipsPlanWait7995(n: Int, meanPct: Double): Boolean = cellEarnsLive7994(n, meanPct) && meanPct >= 5.0

    /** V5.0.8468 — the lanes whose own-trigger record the watch line reports. */
    private val TRIGGER_LANES_8468 = listOf("MOONSHOT", "SHITCOIN", "EXPRESS", "MANIPULATED", "PROJECT_SNIPER", "DIP_HUNTER", "CORE", "CASHGEN", "QUALITY", "BLUECHIP")

    fun watchLine7994(): String = "watched=${watched7994.get()} cleared=${cleared7994.get()} planWaitSkipped7995=${planSkips7995.get()} auditStoodDown8006=${standDown8006.get()} cortexCleared8016=${cortexCleared8016.get()} provenSetupCleared8056=${provenSetupCleared8056.get()} provenOnly8059[admitted=${provenOnlyAdmitted8059.get()} viaMeasuredEdge8060=${measuredEdgeAdmitted8060.get()} kindProven8063=${kindProven8063.get()} bootRecovery8074[${try { LiveBootRecovery8074.statusLine() } catch (_: Throwable) { "-" }}] chaseRefused8065=${chaseRefused8065.get()} chase5mSpikeRecorded9177=${spikeRecorded9177.get()} liveTruth8064[${try { LiveTruth8064.statusLine() } catch (_: Throwable) { "-" }}] refused=${provenOnlyRefused8059.get()}] ${try { LaneTrigger8468.statusLine8468(TRIGGER_LANES_8468) } catch (_: Throwable) { "laneTrigger8468[-]" }} bandRefused8019=${bandRefused8019.get()} priorsCleared8019=${priorsCleared8019.get()} bar=n>=$WATCH_MIN_N_7994,mean>=0"

    private fun liveRefusalCore7970(ts: TokenState, lane: String, paper: Boolean, nowMs: Long,
                                    candidateSpecificAdmission8136: Boolean = false, genericNative8211: Boolean = false,
                                    admission: CandidateAdmission8136.Decision8136? = null, candidateVersion9320: Long = 0L): String? {
        // V5.0.7885 — the Cortex refuses first, in both modes, once its record has
        // earned that authority (bar V1); until then this returns null.
        val cortex7950 = com.lifecyclebot.engine.cortex.Cortex7885.entryRefusal(ts, lane, paper)
        if (paper && !(EvidenceHold8336.heldLane8342(lane) && EvidenceHold8336.enabled8336 && EvidenceHold8336.rehearsal8336)) return cortex7950
        // V5.0.8019 — a coin any lane closed in the last 10 minutes is not reopened (the re-entry ticket excepted).
        if (paper) com.lifecyclebot.engine.RebuyLockout8019.refusal8019(ts.mint, nowMs)?.let { return it }
        // V5.0.8030 — positive EV only: the lane's expected move must be at least 2x the round trip. Hard: no
        // chart read, specialist, ticket or Cortex overrule buys a trade whose cost eats half its move.
        // 8213: both canonical ADMIT paths already priced this lane/mint/size and cleared 1.5x cost.
        // Repricing a generic ADMIT at the *last sealed* (often unrelated) size was a second,
        // contradictory economics verdict. The exact executable size is still re-quoted at FDG seal.
        if (!candidateSpecificAdmission8136 && !genericNative8211) NetEdge8030.entryRefusal8030(ts, lane)?.let { r ->
            if (r.startsWith("NET_EDGE_")) try { VerdictLedger9455.laterNo9455(ts.mint, lane, VerdictLedger9455.Family9455.ECONOMICS, r,
                VerdictLedger9455.metricsOf9455(ts), nowMs) } catch (_: Throwable) {}   // V5.0.9455 — the measured no is held
            return r
        }
        // V5.0.8054 — scalp lanes need a coin that moves (3x cost in its last hour); swing lanes don't buy a finished run.
        NetEdge8030.laneFitRefusal8054(ts, CanonicalLaneIdentity6506.canonical(lane).ifBlank { lane }, admission)?.let { return it }
        // V5.0.8030 — a Cortex refusal that has EARNED authority (proven on its own record) is not bypassed by a
        // chart-reader BUY any more; the chart read still clears every unproven soft prior below.
        cortex7950?.let { if (Rehearsal8339.doorBindsNow8342(it, lane)) return it }
        // V5.0.8079 §NO_SIDE_DOOR_FOR_A_PROVEN_LOSER. The chart reader's BUY and a specialist match returned "admit"
        // above the playbook priors, so a setup this lane has PROVEN loses (MOONSHOT LAUNCH_CONTINUATION -32.7%,
        // EXPRESS -38.0%) still bought. It now yields only to its own setup-scoped veto audit proving the refusal
        // refuses winners, or to full evidence-earned Cortex authority (never partial).
        val l8079 = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
        val boundSetup = admittedSetup(admission) { try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, l8079, nowMs) } catch (_: Throwable) { null } }
        (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenLosingNamedSetupRefusal(l8079, boundSetup) } catch (_: Throwable) { null })?.let { r ->
            val retired = try { com.lifecyclebot.engine.cortex.Cortex7885.vetoRefusesWinners8006(r, l8079) } catch (_: Throwable) { false }
            val full = !retired && (try { com.lifecyclebot.engine.cortex.Cortex7885.fullAuthorityOverrules8078(ts, l8079, r) } catch (_: Throwable) { false })
            val binding = bindingReason9325(ts, l8079, r, nowMs, boundSetup, paper)
            val certified = PerCoinTruth9256.certified9325(binding, ts.mint, l8079, nowMs, boundSetup, if (paper) "PAPER" else "LIVE")
            if (binding != null && (certified || (!retired && !full && Rehearsal8339.doorBindsNow8342(r, l8079)))) {
                try { PipelineHealthCollector.labelInc("LIVE_SETUP_PROVEN_LOSING_NO_SIDE_DOOR_8079_$l8079") } catch (_: Throwable) {}
                return binding
            }
            try { PipelineHealthCollector.labelInc("LIVE_SETUP_PROVEN_LOSING_CLEARED_8079_${if (retired) "AUDIT" else "FULL_CORTEX"}_$l8079") } catch (_: Throwable) {}
        }
        // V5.0.7950 — the chart reader's BUY passes every learned/soft refusal; hard safety
        // (the safety tier's HARD_BLOCK, Mayhem) still refuses inside chartAdmits7950.
        if (chartAdmits7950(ts, lane, nowMs)) return null
        val l = CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }
        // V5.0.7943 — pump.fun Mayhem Mode coins are not bought live.
        com.lifecyclebot.engine.MayhemMode7943.liveRefusal(ts)?.let { return it }
        // V5.0.7972 — a promoted specialist of this lane (a fact combination whose own labels
        // cleared +15% net after 2 SE on 25+ decisions, still holding out of sample) admits.
        // Hard safety (HARD_BLOCK) and Mayhem have already refused above / at the door.
        if (ts.safety.tier != com.lifecyclebot.engine.SafetyTier.HARD_BLOCK) {
            SpecialistMiner7972.match7972(ts, l, nowMs, candidateVersion9320,
                if (FdgGate8365.shadowOnly8393()) null else paper)?.let { sp ->
                if (SpecialistMiner7972.runs7972(sp) && !FdgGate8365.shadowOnly8393()) try { com.lifecyclebot.engine.RunnerGrab7967.holdAsRunner7972(ts, nowMs) } catch (_: Throwable) {}
                notePositive7975(ts.mint, nowMs)
                return null
            }
        }
        // V5.0.7907 — the lane's playbook: a live entry needs one of its setups.
        // V5.0.7928 — the lane's lifecycle stage: buy the stage this lane's play pays in.
        // V5.0.7930 — an unmeasured prior (no setup fired / off the stage sheet) yields to
        // measured evidence: a cell proven above the live margin, or a proven Cortex
        // STRONG read. A proven-losing setup/stage and rug-prone are never overruled.
        val priors7930 = listOfNotNull(   // V5.0.9810 — a group's record among them stands aside below (R271)
            if (candidateSpecificAdmission8136) com.lifecyclebot.engine.cortex.LanePlaybook7907.liveRefusalForSetup(ts, l, boundSetup)
            else com.lifecyclebot.engine.cortex.LanePlaybook7907.liveRefusal(ts, l, nowMs),
            com.lifecyclebot.engine.TokenMetricStageRouter.liveStageRefusal7928(ts, l),
            CostLedger7962.liveRefusal7962(ts, l),   // V5.0.7962 — measured all-in cost above the setup's gross
        )
        // V5.0.7948 — a small-sample read (the playbook's shrunk expectancy) also yields
        // to measured evidence, and any measured refusal yields to a proven cohort on more labels.
        val cohort7948 by lazy { provenCohort7948(ts, nowMs) }
        for (prior in priors7930) {
            // Preserve the qualified record before legacy role/cohort/audit exemptions can erase it.
            val cohort9325 = if (prior.startsWith("STAGE_PROVEN_LOSING_7928_")) prior.removePrefix("STAGE_PROVEN_LOSING_7928_") else null
            val binding9325 = bindingReason9325(ts, l, prior, nowMs, boundSetup, paper, cohort9325) ?: continue
            if (!paper && PerCoinTruth9256.certified9325(binding9325, ts.mint, l, nowMs, boundSetup, "LIVE")) return binding9325
            // V5.0.9810 (R271) — the lane playbook's and the stage sheet's pooled records never refuse a live coin (R194)
            if (PerCoinTruth9256.groupVerdict9727(prior)) continue
            if (stagePriorAlreadyResolved(admission, l, prior)) {
                try { PipelineHealthCollector.labelInc("LIVE_STAGE_PRIOR_RESOLVED_BY_ADMISSION") } catch (_: Throwable) {}
                continue
            }
            // A supported setup/cell record beats only a generic or unproven prior. Keep measured negative records and
            // current all-in-cost refusals binding; they are independent evidence, not a second generic score floor.
            if (candidateSpecificAdmission8136 && !provenNegativeRefusal8136(prior) && !prior.contains("COST", true)) {
                try { PipelineHealthCollector.labelInc("LIVE_EDGE_PRIOR_CLEARED_BY_CANDIDATE_ADMISSION_8161") } catch (_: Throwable) {}
                continue
            }
            // V5.0.7953 — a refusal the veto audit proves is refusing winners stands down.
            // V5.0.8006 — read in this lane (its own record once it has 40 graded refusals).
            if (com.lifecyclebot.engine.cortex.Cortex7885.vetoRefusesWinners8006(prior, l)) continue
            if ((priorOnly7930(prior) || prior.contains("_EXPECTED_NEGATIVE_7948")) && measuredOverrules7930(ts, l, prior, nowMs)) continue
            // V5.0.7970 — "no setup fired" proven losing is a lane-wide aggregate (MOONSHOT n851 -5%).
            // It yields to the narrower cell this token sits in when that cell clears +15% net after
            // one SE (the same lane's PUMP_PORTAL|MC_10K_100K|AGE_LT15M cell: n50 +157%), or to a
            // full-authority Cortex STRONG read (MOONSHOT missed STRONG n48 +24%). A setup proven
            // losing is never overruled here.
            if (prior.startsWith("PLAYBOOK_NO_TRIGGER_PROVEN_LOSING") &&
                com.lifecyclebot.engine.RunnerGrab7967.cellBeatsLane7970(ts, l, nowMs)) { notePositive7975(ts.mint, nowMs); continue }
            // V5.0.8019 — EVERY soft prior (no-trigger, setup expectancy, plan wait) yields to a proven Cortex STRONG
            // read, not only the proven-losing one: 8018 lost QubitCat (+1,840%) and brigitte (+481%) to the plain
            // PLAYBOOK_NO_TRIGGER refusal while SHITCOIN's STRONG reads paid +22% at authority 0.84. Hard safety,
            // Mayhem and a proven-losing record below full authority are still refused inside overrulesEdgeRefusal.
            if (com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, prior)) { priorsCleared8019.incrementAndGet(); notePositive7975(ts.mint, nowMs); continue }
            val sampleN = refusalSampleN7948(ts, l, prior, nowMs)
            if (sampleN != null && cohortOverrulesSmaller7948(cohort7948, sampleN)) {
                try { PipelineHealthCollector.labelInc("LIVE_PRIOR_REFUSAL_OUTWEIGHED_BY_COHORT_7948") } catch (_: Throwable) {}
                continue
            }
            if (Rehearsal8339.doorBindsNow8342(prior, l)) {
                return binding9325
            }
        }
        // V5.0.7883 — a learned shape rule of this lane (tokenomics/timing bin it
        // has proven to lose in) refuses before the cohort read.
        val shape = try { TradeShapeLearner7883.bindingRefusal9325(ts, l, nowMs, boundSetup, if (paper) "PAPER" else "LIVE") } catch (_: Throwable) { null }
        // Shape is an independently measured loss rule and remains binding even for a positive setup/cell elsewhere.
        val shapeCertified9325 = !paper && PerCoinTruth9256.certified9325(shape, ts.mint, l, nowMs, boundSetup, "LIVE")
        if (shape != null && !shapeCertified9325 && com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, shape)) return null
        // V5.0.8256 — 5.0.8255 (433 s): admission8136 ADMIT=244, FDG allow=0; 116 of those admits died here on
        // lane-wide shape bins (AGE_MIN_60-240 n107, PEAK_POS_0.70-0.88, AGE_MIN_3-15). A bin keyed on age / peak
        // position across the whole lane is a generic prior; the admission that reached this line is the candidate's
        // own supported setup (specific == true, its record positive after one SE). The generic bin does not out-rank
        // the specific record: it stands down and is counted. Hard safety, economics, sizing and the proven-negative
        // records (setup / stage / cell) are untouched — they refuse inside the admission itself.
        // V5.0.8298 — only on the lane's earned realised record (RegressionRestore8298); 8114 refused on the shape bin.
        val shapeYields8298 = !shapeCertified9325 && candidateSpecificAdmission8136 && RegressionRestore8298.specificStandDownEarned8298(l, nowMs)
        if (shape != null && candidateSpecificAdmission8136 && !shapeYields8298) RegressionRestore8298.note8298("SHAPE", l)
        if (shape != null && shapeYields8298) {
            try { PipelineHealthCollector.labelInc("LIVE_EDGE_SHAPE_YIELDS_TO_CANDIDATE_ADMISSION_8256") } catch (_: Throwable) {}
            notePositive7975(ts.mint, nowMs)
        } else if (shape != null) {
            if (candidateSpecificAdmission8136) try { PipelineHealthCollector.labelInc("LIVE_EDGE_SHAPE_BINDS_OVER_ADMISSION_8290") } catch (_: Throwable) {}
            TradeShapeLearner7883.noteRefusal(l, shape)
            refused.computeIfAbsent("$l|SHAPE") { AtomicLong(0) }.incrementAndGet()
            return "EDGE_7877_$shape"
        }
        val v = verdictFor(ts, l, nowMs, boundSetup, if (paper) "PAPER" else "LIVE")
        val verdictCertified9325 = !paper && PerCoinTruth9256.certified9325(v.why, ts.mint, l, nowMs, boundSetup, "LIVE")
        if (candidateSpecificAdmission8136 && !v.allow && !verdictCertified9325 && !provenNegativeRefusal8136(v.why)) {
            try { PipelineHealthCollector.labelInc("LIVE_EDGE_PRIOR_CLEARED_BY_CANDIDATE_ADMISSION_8161") } catch (_: Throwable) {}
            notePositive7975(ts.mint, nowMs)
            return null
        }
        if (v.allow) {
            allowed.computeIfAbsent("$l|${v.source.name}") { AtomicLong(0) }.incrementAndGet()
            try { PipelineHealthCollector.labelInc("LIVE_EDGE_ADMIT_7877_${v.source.name}") } catch (_: Throwable) {}
            return null
        }
        // V5.0.7885 — a proven Cortex STRONG read overrules the cohort refusal.
        if (!verdictCertified9325 && com.lifecyclebot.engine.cortex.Cortex7885.overrulesEdgeRefusal(ts, l, v.why)) return null
        refused.computeIfAbsent("$l|${v.why.substringBefore("_PCT").take(28)}") { AtomicLong(0) }.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("LIVE_EDGE_REFUSED_7877")
            PipelineHealthCollector.labelInc("LIVE_EDGE_REFUSED_7877_$l")
            if (com.lifecyclebot.engine.ForensicEmitRateLimiter6356.shouldEmit("LIVE_EDGE_7877", "$l|${ts.mint}")) {
                ForensicLogger.lifecycle(
                    "LIVE_EDGE_REFUSED_7877",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$l why=${v.why} action=live_refused_paper_continues",
                )
            }
        } catch (_: Throwable) {}
        // A qualified key is consumed again at liveRefusal's final composition. Prefixing/suffixing it changes its identity.
        return if (v.why.contains("@CTX9325:")) v.why else "EDGE_7877_${v.why}_$l"
    }

    /** A candidate-specific positive never overrules a measured loss at its own binding layer. */
    private fun provenNegativeRefusal8136(reason: String): Boolean {
        val r = reason.uppercase()
        return listOf("PROVEN_LOSING", "PROVEN_NEGATIVE", "CELL_NEGATIVE", "BAND_NEGATIVE", "TIMING_RECORD_NEGATIVE",
            "PICKED_SETUP_RECORD_NEGATIVE", "TACTIC_RECORD_LOSING", "STRUCTURAL_RISK", "SAFETY_REFUSED", "RUG_PRONE")
            .any { r.contains(it) }
    }

    fun statusLine(): String =
        "bar=cellN>=$CELL_MIN_N&&mean-se>+$LIVE_MARGIN_PCT%|laneProven runner=bestCohort(mean-se>$RUNNER_MARGIN_PCT%) " +
            "admit=[${allowed.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}] " +
            "refuse=[${refused.entries.sortedByDescending { it.value.get() }.take(8).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}]" +
            " watchReleased8153=${watchReleased8153.get()} " +
            RegressionRestore8298.statusLine8298() +  // V5.0.8298
            " " + (try { LiveAdmissionProof8290.statusLine8290() } catch (_: Throwable) { "proof8290[-]" }) +
            " " + (try { SelectionDoors8310.statusLine8310() } catch (_: Throwable) { "selection8310[-]" }) +  // V5.0.8310
            " " + (try { com.lifecyclebot.engine.SafetyProofPriority8310.statusLine8310() } catch (_: Throwable) { "safetyProof8310[-]" })
}
