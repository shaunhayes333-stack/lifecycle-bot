package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8144 §A_HANDOFF_IS_DONE_WHEN_THE_RECEIVER_HAS_JUDGED.
 *
 * 5.0.8142: PROJECT_SNIPER emitted 737 phase hand-offs (PHASE_HANDOFF_8136_<stage>_TO_<lane>) and qualified zero, and
 * nothing recorded whether any named lane ever looked at those launches. The name in the reason was the whole
 * hand-off: emitting "TO_MOONSHOT" counted as handing it on, even when MOONSHOT was not in the token's native scope,
 * refused it on its own rules, or qualified it and was then never let through to the FinalDecisionGate.
 *
 * Every sniper hand-off is now a record that ends one way only:
 *  - ARRIVED_EVALUATED: the receiving lane completed an evaluation of the token after the hand-off — its own native
 *    refusal (it judged and said no), or a FinalDecisionGate verdict (allow or refuse). The receiver is the named
 *    lane when it qualified natively, else the best other natively qualified lane (never the sender, never CORE).
 *  - NO_QUALIFIED_RECEIVER: lanes were read after the hand-off and none qualified, and the named lane was not read.
 *  - EXPIRED_NOT_EVALUATED: [HANDOFF_TTL_MS_8144] passed with no completed evaluation — named-only, or qualified and
 *    never reaching the FinalDecisionGate. This is the failure the bare name used to hide.
 * The hand-off itself still rides the existing reason-based route (SpecialistOwnership7951.laneFitRefusal8132 reads
 * the PHASE_HANDOFF / TOO_OLD reason; SpecialistElection8136 elects the rescue): this ledger records arrival, it does not
 * route, and no gate reads it.
 *
 * V5.0.8153 — recording was the whole defect (5.0.8151: 899 qualified, 809 expired, 2 at the FDG): a RECEIVER_QUALIFIED
 * hand-off now opens a version-bound evaluation task (engine.HandoffReceiverTasks8153) that the BotService lane gate
 * consumes for that mint + lane. While that task is live the hand-off does not expire on the emission clock; the task's
 * own clock is refreshed only by a fresh valid read and capped, so stale authorisation is never prolonged. A receiver's
 * FIT refusal hands the hand-off on to the next qualified lane ([onNativeTransfer8153]); a launch's next phase is a new
 * hand-off, not swallowed by the previous one's settled hold ([newHandoff8153]).
 */
object AdmissionHandoff8144 {

    enum class State8144 { EMITTED, RECEIVER_QUALIFIED, ARRIVED_EVALUATED, NO_QUALIFIED_RECEIVER, EXPIRED_NOT_EVALUATED }

    data class Handoff8144(
        val mint: String,
        val from: String,
        val named: String?,
        val reason: String,
        val emittedAtMs: Long,
        val receiver: String? = null,
        val state: State8144 = State8144.EMITTED,
        val verdict: String = "",
        val settledAtMs: Long = 0L,
        /** V5.0.8153 — receivers that refused this hand-off on fit (it is not handed back to them). */
        val tried8153: Set<String> = emptySet(),
        /** V5.0.8395 — an unevaluated settlement reopens at most once, on material (newly qualified) evidence. */
        val reopened8395: Boolean = false,
    ) {
        val open: Boolean get() = state == State8144.EMITTED || state == State8144.RECEIVER_QUALIFIED
    }

    /** One lane's native read of the token in one assessment. */
    data class LaneRead8144(val lane: String, val eligible: Boolean, val score: Int, val reason: String,
                            /** V5.0.8395 — the lane's own-scale conviction (SpecialistElection8136.normalised8136); NaN = derive from score. */
                            val conviction: Double = Double.NaN, val firedSetup: String? = null, val signalAt: Long = 0L)

    /** V5.0.8395 — ONE schedulable-receiver policy for the ledger, the receiver tasks and the election. */
    fun schedulable8395(lane: String?): Boolean {
        val l = canon8144(lane)
        return l.isNotBlank() && l !in com.lifecyclebot.engine.SpecialistElection8136.RESCUE_EXCLUDED_8136 &&
            !liveBlocked8565(l, try { com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { true },
                try { com.lifecyclebot.engine.LaneQuarantineController.isQuarantined(l) } catch (_: Throwable) { false })
    }

    /**
     * Pure (V5.0.8565): a lane that cannot enter in this mode is no receiver. LIVE refuses every entry of a quarantined lane
     * (BotService.laneEvaluationAllowed7951, LANE_QUARANTINE_6002), yet hand-offs kept naming it: 8562 LIVE sent the +2,600 %
     * runners SKYE / CHARITY / GN to a quarantined MOONSHOT (NAMED_MOONSHOT_NEVER_EVALUATED=15, LANE_QUARANTINE no-receiver
     * 17). Paper still samples a quarantined lane, so it stays a receiver there.
     */
    fun liveBlocked8565(lane: String, paper: Boolean, quarantined: Boolean): Boolean = !paper && quarantined

    /** Pure: the read's claim on one scale — calibrated conviction when known, else the raw score (0..100). */
    private fun conviction8395(r: LaneRead8144): Double =
        if (r.conviction.isFinite()) r.conviction.coerceIn(0.0, 100.0)
        else com.lifecyclebot.engine.SpecialistElection8136.normalised8136(r.score.toDouble(), Double.NaN, null)

    const val HANDOFF_TTL_MS_8144 = 120_000L
    /** A native read computed in the same assessment as the hand-off is stamped a little before it. */
    internal const val SAME_READ_SLACK_MS_8144 = 5_000L
    /** A settled hand-off is not re-opened by the sender's next identical refusal inside this window. */
    internal const val SETTLED_HOLD_MS_8144 = 10L * 60_000L

    internal fun canon8144(lane: String?): String = lane.orEmpty().trim().uppercase().replace('-', '_').replace(' ', '_')

    // ── pure transitions ──

    /** Pure: the receiving lane — the named lane when natively qualified, else the best other qualified lane, else null. */
    fun receiver8144(named: String?, from: String, reads: Collection<LaneRead8144>): String? {
        val sender = canon8144(from)
        val q = reads.filter { it.eligible && canon8144(it.lane) != sender && schedulable8395(it.lane) }
        val n = canon8144(named)
        if (n.isNotBlank()) q.firstOrNull { canon8144(it.lane) == n }?.let { return n }
        // V5.0.8395 — raw specialist scores are on different scales: rank the fallback on own-lane conviction.
        return q.sortedWith(compareByDescending<LaneRead8144> { conviction8395(it) }.thenBy { canon8144(it.lane) })
            .firstOrNull()?.let { canon8144(it.lane) }
    }

    /** Pure: a new hand-off unless one for this mint is still open, or settled within [SETTLED_HOLD_MS_8144]. */
    fun emit8144(prior: Handoff8144?, mint: String, from: String, named: String?, reason: String, nowMs: Long): Handoff8144 {
        if (prior != null && prior.open && nowMs - prior.emittedAtMs <= HANDOFF_TTL_MS_8144) return prior
        if (prior != null && !prior.open && newHandoff8153(prior, named, reason)) return Handoff8144(mint, canon8144(from), canon8144(named).ifBlank { null }, reason.take(80), nowMs)
        if (prior != null && !prior.open && nowMs - prior.settledAtMs in 0L..SETTLED_HOLD_MS_8144) return prior
        return Handoff8144(mint, canon8144(from), canon8144(named).ifBlank { null }, reason.take(80), nowMs)
    }

    private fun dataPending8167(reason: String): Boolean =
        com.lifecyclebot.engine.HandoffRefusal8190.classify8190(reason, fit = false, binding = false) ==  // V5.0.8190 — the same data words as the task
            com.lifecyclebot.engine.HandoffReceiverTasks8153.Block8153.DATA

    /**
     * V5.0.8650 — the named receiver is in the native scope but cannot yet judge its liquidity.
     * In 8648, 104 MOONSHOT handoffs expired NAMED_MOONSHOT_NEVER_EVALUATED while the lane
     * returned LIQ_UNHYDRATED. Such a pending handoff previously created NO receiver task,
     * so it got none of the task's priority evidence requests. Still not an eligible buy.
     */
    internal fun pendingReceiverLiquidity8650(h: Handoff8144, reads: Collection<LaneRead8144>): Boolean =
        h.open && h.state == State8144.EMITTED && h.named != null && reads.any { r ->
            canon8144(r.lane) == h.named && !r.eligible && dataPending8167(r.reason) &&
                (r.reason.contains("LIQ_UNHYDRATED", true) || r.reason.contains("LIQ_UNKNOWN", true))
        }

    /** Priority changes only the already-existing batched chain-evidence queue; it never admits a token. */
    private fun requestPendingLiquidity8650(mint: String, nowMs: Long) {
        val ts = try { com.lifecyclebot.engine.HandoffRoute8180.tokenFor8180(mint) } catch (_: Throwable) { null } ?: return
        try { OnChainDepth8038.needDepth8047(ts, nowMs) } catch (_: Throwable) {}
        val curveCoin = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) ||
            (try { com.lifecyclebot.network.PumpCurveKeys7269.keyFor(ts.mint) != null } catch (_: Throwable) { false }) ||
            (try { CurveReserves7951.known7951(ts.mint) } catch (_: Throwable) { false })
        val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint) } catch (_: Throwable) { false }
        if (curveCoin && !graduated) try { OnChainDepth8038.needCurve8039(ts.mint, nowMs, approved8385 = true) } catch (_: Throwable) {}
        count8144("PENDING_RECEIVER_LIQ_PRIORITY_8650")
    }

    /** Pure: a native assessment of every lane in scope ([reads], computed at [atMs]) applied to [h]. */
    fun onNative8144(h: Handoff8144, reads: Collection<LaneRead8144>, atMs: Long): Handoff8144 {
        if (!h.open || atMs + SAME_READ_SLACK_MS_8144 < h.emittedAtMs) return h
        if (h.state == State8144.RECEIVER_QUALIFIED) {
            val rr = reads.firstOrNull { canon8144(it.lane) == h.receiver } ?: return h
            return if (rr.eligible || dataPending8167(rr.reason)) h
            else h.copy(state = State8144.ARRIVED_EVALUATED, verdict = "NATIVE_REFUSED:${rr.reason.take(60)}", settledAtMs = atMs)
        }
        receiver8144(h.named, h.from, reads)?.let { r ->
            return h.copy(receiver = r, state = State8144.RECEIVER_QUALIFIED, verdict = if (r == h.named) "NAMED_QUALIFIED" else "OTHER_QUALIFIED")
        }
        val namedRead = h.named?.let { n -> reads.firstOrNull { canon8144(it.lane) == n } }
        if (namedRead != null) {
            if (dataPending8167(namedRead.reason)) return h
            return h.copy(receiver = h.named, state = State8144.ARRIVED_EVALUATED,
                verdict = "NATIVE_REFUSED:${namedRead.reason.take(60)}", settledAtMs = atMs)
        }
        if (reads.any { canon8144(it.lane) != h.from && dataPending8167(it.reason) }) return h
        val others = reads.count { canon8144(it.lane) != h.from && schedulable8395(it.lane) }
        return if (others > 0) h.copy(state = State8144.NO_QUALIFIED_RECEIVER, verdict = "NONE_OF_${others}_QUALIFIED", settledAtMs = atMs)
        else h
    }

    /** Pure: a FinalDecisionGate verdict by [lane] at [atMs]: a completed evaluation when it is the receiver (or none was set yet). */
    fun onFdg8144(h: Handoff8144, lane: String, allow: Boolean, reason: String?, atMs: Long,
                 outcome: com.lifecyclebot.engine.FdgReceipt8397.Outcome = com.lifecyclebot.engine.FdgReceipt8397.outcome(allow, reason)): Handoff8144 {
        if (!h.open || atMs + SAME_READ_SLACK_MS_8144 < h.emittedAtMs) return h
        val l = canon8144(lane)
        if (l.isBlank() || l == h.from) return h
        if (h.receiver != null && l != h.receiver) return h
        if (outcome == com.lifecyclebot.engine.FdgReceipt8397.Outcome.DEFER_DATA)
            return h.copy(receiver = l, state = State8144.RECEIVER_QUALIFIED, verdict = "FDG_DEFER_DATA:${reason.orEmpty().take(60)}")
        return h.copy(receiver = l, state = State8144.ARRIVED_EVALUATED,
            verdict = if (allow) "FDG_ALLOW" else "FDG_REFUSED:${reason.orEmpty().take(60)}", settledAtMs = atMs)
    }

    /** Pure (V5.0.8153): the launch stage a PHASE_HANDOFF_8136_<stage>_TO_<lane> reason names, or null (TOO_OLD, other). */
    internal fun stageOf8153(reason: String?): LaunchLifecycle8136.Stage8136? {
        val r = reason.orEmpty()
        if (!r.startsWith("PHASE_HANDOFF_8136_")) return null
        val stage = r.removePrefix("PHASE_HANDOFF_8136_").substringBefore("_TO_")
        return LaunchLifecycle8136.Stage8136.values().firstOrNull { it.name == stage }
    }

    /**
     * Pure (V5.0.8153): a settled hand-off does not swallow the launch's NEXT phase: a later stage, or the same phase
     * handed to a different named lane (its cap crossed the runner floor), is a new hand-off. 5.0.8151: a BIRTH hand-off
     * that settled NO_QUALIFIED_RECEIVER held the mint for ten minutes, and the EXPANDING hand-off to the runner lane
     * that followed (the RCR shape) was never recorded, so no receiver was ever asked.
     */
    fun newHandoff8153(prior: Handoff8144, named: String?, reason: String): Boolean {
        val now = stageOf8153(reason) ?: return false
        val was = stageOf8153(prior.reason) ?: return true
        val n = canon8144(named)
        return now.ordinal > was.ordinal || (n.isNotBlank() && prior.named != null && n != prior.named)
    }

    /** Pure (V5.0.8161): a transferred receiver remains the same hand-off; no eligible successor is a named terminal. */
    fun retarget8153(h: Handoff8144, from: String, to: String, reason: String, atMs: Long): Handoff8144 {
        val f = canon8144(from)
        if (!h.open || h.state != State8144.RECEIVER_QUALIFIED || h.receiver != f) return h
        val tried = h.tried8153 + f
        val next = canon8144(to)
        return if (next.isNotBlank()) h.copy(
            receiver = next, tried8153 = tried, verdict = "TRANSFERRED_TO_$next:${reason.take(40)}",
        ) else h.copy(
            receiver = null, tried8153 = tried, state = State8144.NO_QUALIFIED_RECEIVER,
            verdict = "FIT_NO_COMPATIBLE_RECEIVER:${reason.take(50)}", settledAtMs = atMs,
        )
    }

    /**
     * Pure (V5.0.8153): [onNative8144], except that a qualified receiver now refusing on FIT ([fit]: cap / age band,
     * phase, role floor) hands the hand-off on to the best other qualified lane it has not refused for; with none left,
     * or on any other refusal (judgement / safety stay binding), the receiver judged it exactly as before.
     */
    fun onNativeTransfer8153(h: Handoff8144, reads: Collection<LaneRead8144>, atMs: Long, fit: (String) -> Boolean): Handoff8144 {
        if (!h.open || h.state != State8144.RECEIVER_QUALIFIED || atMs + SAME_READ_SLACK_MS_8144 < h.emittedAtMs) return onNative8144(h, reads, atMs)
        val receiver = h.receiver ?: return onNative8144(h, reads, atMs)
        val rr = reads.firstOrNull { canon8144(it.lane) == receiver } ?: return h
        if (rr.eligible || !fit(rr.reason)) return onNative8144(h, reads, atMs)
        val tried = h.tried8153 + receiver
        val next = receiver8144(null, h.from, reads.filter { canon8144(it.lane) !in tried }) ?: return onNative8144(h, reads, atMs)
        return h.copy(receiver = next, tried8153 = tried, verdict = "TRANSFERRED_FIT_FROM_${receiver}")
    }

    /** Pure: an open hand-off past [HANDOFF_TTL_MS_8144] ends unevaluated, never as a success. */
    fun expire8144(h: Handoff8144, nowMs: Long): Handoff8144 {
        if (!h.open || nowMs - h.emittedAtMs <= HANDOFF_TTL_MS_8144) return h
        val why = if (h.state == State8144.RECEIVER_QUALIFIED) "QUALIFIED_${h.receiver}_NEVER_REACHED_FDG" else "NAMED_${h.named ?: "-"}_NEVER_EVALUATED"
        return h.copy(state = State8144.EXPIRED_NOT_EVALUATED, verdict = why, settledAtMs = nowMs)
    }

    // ── runtime ledger ──

    private const val MAX_MINTS_8144 = 4_000
    private val ledger = ConcurrentHashMap<String, Handoff8144>()
    private val counts = ConcurrentHashMap<String, AtomicLong>()

    // Observation only. These rows never schedule a receiver, replace a task, or grant an entry.
    // The phase clock is the first lifecycle evidence read (not the chain migration timestamp).
    // A later ledger emission is not a receiver admission, a ticket, or a fill.
    internal data class HeldMigration8144(
        val phaseEvidenceAtMs: Long, val firstSignalAtMs: Long, val predecessorVersion: Long,
        val predecessorCreatedAtMs: Long, val laterEmissionAtMs: Long? = null,
    )
    private val heldMigration8144 = LinkedHashMap<String, HeldMigration8144>()
    private const val MAX_HELD_MIGRATION_OBSERVATIONS = 512

    private fun noteHeldMigration8144(h: Handoff8144, sourceAt: Long?, now: Long) {
        if (sourceAt == null || sourceAt <= 0L || now - sourceAt !in 0L..HANDOFF_TTL_MS_8144 ||
            h.from != "PROJECT_SNIPER" || stageOf8153(h.reason) != LaunchLifecycle8136.Stage8136.EXPANDING) return
        val task = com.lifecyclebot.engine.HandoffReceiverTasks8153.taskOf8153(h.mint, now) ?: return
        if (!task.pending || task.version <= 0L || task.from != h.from || task.lane != "MOONSHOT" ||
            (h.receiver ?: h.named) != task.lane || task.createdAtMs > now || task.createdAtMs + SAME_READ_SLACK_MS_8144 < h.emittedAtMs ||
            stageOf8153(task.reason) != LaunchLifecycle8136.Stage8136.EXPANDING) return
        synchronized(heldMigration8144) {
            val prior = heldMigration8144[h.mint]
            // A repeat cannot overwrite the original clocks, even if its predecessor version rolls.
            if (prior != null && now - prior.phaseEvidenceAtMs <= HANDOFF_TTL_MS_8144) return
            heldMigration8144.remove(h.mint)
            if (heldMigration8144.size >= MAX_HELD_MIGRATION_OBSERVATIONS)
                heldMigration8144.remove(heldMigration8144.keys.first())
            heldMigration8144[h.mint] = HeldMigration8144(sourceAt, now, task.version, task.createdAtMs)
        }
    }

    internal fun heldMigrationOf8144(mint: String, now: Long): HeldMigration8144? = synchronized(heldMigration8144) {
        heldMigration8144[mint]?.takeIf { now >= it.firstSignalAtMs && now - it.phaseEvidenceAtMs in 0L..HANDOFF_TTL_MS_8144 }
    }

    private fun noteLaterMigrationEmission8144(mint: String, sourceAt: Long?, emittedAt: Long) {
        synchronized(heldMigration8144) {
            val held = heldMigration8144[mint] ?: return
            if (sourceAt == held.phaseEvidenceAtMs && emittedAt >= held.firstSignalAtMs &&
                emittedAt - held.phaseEvidenceAtMs in 0L..HANDOFF_TTL_MS_8144 && held.laterEmissionAtMs == null)
                heldMigration8144[mint] = held.copy(laterEmissionAtMs = emittedAt)
        }
    }

    /** A retained older launch-stage task cannot speak for the next phase, even within same-read slack. */
    private fun migrationPredecessor8144(h: Handoff8144, t: com.lifecyclebot.engine.HandoffReceiverTasks8153.Task8153): Boolean {
        val stage = stageOf8153(h.reason)
        val taskStage = stageOf8153(t.reason)
        return stage == LaunchLifecycle8136.Stage8136.MIGRATION && taskStage != null && taskStage.ordinal < stage.ordinal &&
            t.from == h.from
    }

    /**
     * V5.0.8153 — expiry while a receiver task carries the hand-off: a live task keeps it open (its own clock, refreshed
     * only by valid evidence and capped, decides); an evaluated task is the arrival; a task that ended deferred or refused
     * by name ends the hand-off with that name. Without a task, [expire8144] as before.
     */
    private fun expireLive8153(h: Handoff8144, nowMs: Long): Handoff8144 {
        if (!h.open) return h
        val t = try { com.lifecyclebot.engine.HandoffReceiverTasks8153.taskOf8153(h.mint, nowMs) } catch (_: Throwable) { null }
        if (t == null || migrationPredecessor8144(h, t) ||
            t.createdAtMs + SAME_READ_SLACK_MS_8144 < h.emittedAtMs || (h.receiver != null && t.lane != h.receiver))
            return expire8144(h, nowMs)
        return when (t.outcome) {
            com.lifecyclebot.engine.HandoffReceiverTasks8153.Outcome8153.PENDING -> h
            com.lifecyclebot.engine.HandoffReceiverTasks8153.Outcome8153.EVALUATED ->
                h.copy(receiver = t.lane, state = State8144.ARRIVED_EVALUATED, verdict = t.verdict.take(70), settledAtMs = t.settledAtMs)
            else -> h.copy(state = State8144.EXPIRED_NOT_EVALUATED, verdict = "TASK_${t.outcome.name}:${t.verdict.take(50)}", settledAtMs = nowMs)
        }
    }

    /** V5.0.8153 — the receiver task moved [from] -> [to] at the lane gate (a fit refusal there): the ledger follows. */
    fun retarget8153(mint: String, from: String, to: String, reason: String = "", nowMs: Long = System.currentTimeMillis()) {
        val prior = ledger[mint] ?: return
        val next = retarget8153(prior, from, to, reason, nowMs)
        if (next === prior) return
        ledger[mint] = next
        settled8144(prior, next)
    }

    /**
     * V5.0.8153 — after a native read: a qualified receiver opens / refreshes its evaluation task (the ledger follows the
     * lane the candidate's task is for), a fit transfer moves the task, and a receiver that refused ends its task by name.
     */
    private fun followTask8153(before: Handoff8144, after: Handoff8144, reads: Collection<LaneRead8144>, atMs: Long): Handoff8144 {
        try {
            val rt = com.lifecyclebot.engine.HandoffTaskRuntime8153
            val was = before.receiver
            if (before.state == State8144.RECEIVER_QUALIFIED && was != null) {
                if (after.state == State8144.RECEIVER_QUALIFIED && after.receiver != null && after.receiver != was) {
                    rt.onLedgerTransfer8153(after.mint, was, after.receiver, after.verdict, atMs)
                } else if (after.state == State8144.ARRIVED_EVALUATED && after.verdict.startsWith("NATIVE_REFUSED:")) {
                    rt.onReceiverNativeRefused8153(after.mint, was, after.verdict.removePrefix("NATIVE_REFUSED:"), atMs)
                }
            }
            val receiver = after.receiver
            if (after.state != State8144.RECEIVER_QUALIFIED || receiver == null) return after
            val eligible = reads.filter { it.eligible }.map { canon8144(it.lane) }.toSet()
            val lane = rt.onReceiverQualified8153(after.mint, after.from, receiver, after.reason, eligible, after.emittedAtMs, atMs, atMs)
            // V5.0.8395 — no committed matching task: the ledger may not claim a qualified receiver. Retryable, still open.
            if (lane == null) return taskNotCommitted8395(after, receiver)
            if (lane != receiver) return after.copy(receiver = lane, verdict = "TASK_RECEIVER_$lane")
        } catch (_: Throwable) {}
        return after
    }

    /** Pure: a qualification with no committed task returns to a retryable pending state, named. */
    internal fun taskNotCommitted8395(h: Handoff8144, receiver: String): Handoff8144 =
        h.copy(receiver = null, state = State8144.EMITTED, verdict = "TASK_NOT_COMMITTED_8395:$receiver")

    /** Settlements that never reached a lane judgement (data / scheduling / no task), as opposed to a verdict. */
    internal fun unevaluated8395(h: Handoff8144): Boolean = !h.open && (h.state == State8144.EXPIRED_NOT_EVALUATED ||
        (h.state == State8144.NO_QUALIFIED_RECEIVER && !h.verdict.startsWith("FIT_NO_COMPATIBLE_RECEIVER")))

    /**
     * Pure (V5.0.8395): an unevaluated settlement reopens ONCE when a read newer than the settlement newly qualifies a
     * schedulable non-sender lane (material evidence; a timestamp refresh of the same refusal is not). Judged, safety,
     * duplicate and execution terminals never reopen here.
     */
    fun reopenOnMaterial8395(h: Handoff8144, reads: Collection<LaneRead8144>, atMs: Long): Handoff8144 {
        if (!unevaluated8395(h) || h.reopened8395 || atMs <= h.settledAtMs) return h
        if (reads.none { it.eligible && schedulable8395(it.lane) && canon8144(it.lane) != h.from && canon8144(it.lane) !in h.tried8153 }) return h
        return h.copy(state = State8144.EMITTED, receiver = null, emittedAtMs = atMs, settledAtMs = 0L,
            verdict = "REOPENED_MATERIAL_8395:${h.verdict.take(40)}", reopened8395 = true)
    }

    private fun count8144(key: String) {
        counts.computeIfAbsent(key) { AtomicLong(0) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc("SNIPER_HANDOFF_8144_$key") } catch (_: Throwable) {}
    }

    // V5.0.8169 — every settled hand-off's verdict by name (5.0.8168: 120 arrivedNativeRefused / 118 taskDeferred / 116
    // taskRefusedNamed printed as bare totals). Key "<STATE>|<verdict key>" (HandoffReceiverTasks8153.verdictKey8169).
    private val verdicts8169 = ConcurrentHashMap<String, AtomicLong>()

    private fun tally8169(h: Handoff8144) {
        val k = "${h.state.name}|${com.lifecyclebot.engine.HandoffReceiverTasks8153.verdictKey8169(h.verdict)}"
        if (verdicts8169.size >= 512 && !verdicts8169.containsKey(k)) return
        verdicts8169.computeIfAbsent(k) { AtomicLong(0) }.incrementAndGet()
    }

    /** Counts a settle transition once and feeds the runner trace. */
    private fun settled8144(before: Handoff8144?, after: Handoff8144) {
        if (before === after || before?.state == after.state) return
        if (!after.open) try { tally8169(after) } catch (_: Throwable) {}  // V5.0.8169
        when (after.state) {
            State8144.ARRIVED_EVALUATED -> count8144(if (after.verdict.startsWith("FDG_")) "ARRIVED_FDG" else "ARRIVED_NATIVE_REFUSED")
            State8144.NO_QUALIFIED_RECEIVER -> count8144("NO_QUALIFIED_RECEIVER")
            // V5.0.8153 — a task that ended deferred / refused by name is not "never evaluated": counted under its own name.
            State8144.EXPIRED_NOT_EVALUATED -> count8144(when {
                after.verdict.startsWith("TASK_DEFERRED_DATA") -> "TASK_DEFERRED_DATA"
                after.verdict.startsWith("TASK_REFUSED") -> "TASK_REFUSED_NAMED"
                else -> "EXPIRED_NOT_EVALUATED"
            })
            State8144.RECEIVER_QUALIFIED -> count8144("RECEIVER_QUALIFIED")
            State8144.EMITTED -> {}
        }
        if (after.state == State8144.EXPIRED_NOT_EVALUATED && !after.reopened8395 &&
            (after.verdict.startsWith("NAMED_") || after.verdict.startsWith("QUALIFIED_")) &&
            (after.receiver ?: after.named).orEmpty() in EdgeModel8537.LANES &&
            !com.lifecyclebot.engine.HandoffRoute8180.deskIdentity8180(after.mint) &&
            com.lifecyclebot.engine.RuntimeModeAuthority.isLive()) {
            ChartTurn9727.requestRecheck(after.mint, "EXPIRED_MEME_RECEIVER", after.settledAtMs)
        }
        try { AdmissionRunnerTrace8144.noteHandoff8144(after.mint, "${after.state.name}:${after.receiver ?: after.named ?: "-"}:${after.verdict.take(50)}") } catch (_: Throwable) {}
    }

    /** ProjectSniperAI / LaunchLifecycle8136.noteRoute8136: the sniper handed [mint] on to [named] for [reason]. */
    fun emitHandoff8144(mint: String, from: String, named0: String?, reason0: String, nowMs: Long = System.currentTimeMillis(),
                       phaseEvidenceAtMs8136: Long? = null) {
        if (mint.isBlank()) return
        // V5.0.8180 — a crypto-desk identity has no meme TokenState or cycle to receive it (211 DEFERRED_NO_TOKEN_STATE).
        if (com.lifecyclebot.engine.HandoffRoute8180.deskIdentity8180(mint)) { count8144("DESK_IDENTITY_SKIPPED_8180"); return }
        // V5.0.8180 — name the runner lane whose own floors the coin meets now; none yet: withheld (no 10-minute settle).
        val route8180 = com.lifecyclebot.engine.HandoffRoute8180.routeFor8180(mint, named0, reason0)
        if (route8180.withhold) { count8144("WITHHELD_NO_LANE_FITS_8180"); return }
        val named = route8180.named
        val reason = route8180.reason
        val prior = ledger[mint]
        val prev = prior?.let { expireLive8153(it, nowMs) }
        if (prior != null && prev != null && prev !== prior) { ledger[mint] = prev; settled8144(prior, prev) }
        val migration = canon8144(from) == "PROJECT_SNIPER" && canon8144(named) == "EXPRESS" &&
            stageOf8153(reason) == LaunchLifecycle8136.Stage8136.MIGRATION
        if (prev != null && prev.open) {
            // Do not change which owner can act. Preserve the first blocked observation as evidence only.
            if (migration) noteHeldMigration8144(prev, phaseEvidenceAtMs8136, nowMs)
            return
        }
        val next = emit8144(prev, mint, from, named, reason, nowMs)
        if (next === prev) return
        if (ledger.size >= MAX_MINTS_8144) sweep8144(nowMs)
        ledger[mint] = next
        if (migration) noteLaterMigrationEmission8144(mint, phaseEvidenceAtMs8136, next.emittedAtMs)
        count8144("EMITTED")
        count8144(com.lifecyclebot.engine.HandoffStatus8185.routeCounter8185(named0, named))  // V5.0.8185 — receiver by floors vs as named
        try { AdmissionRunnerTrace8144.noteHandoff8144(mint, "EMITTED:${next.named ?: "-"}:${reason.take(50)}") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.HandoffRetention8185.afterEmit8185(mint, nowMs) } catch (_: Throwable) {}  // V5.0.8185
    }

    /** SpecialistBrainBridge7542: a fresh native assessment of every lane in scope for [mint]. */
    fun onNativeSnapshot8144(mint: String, atMs: Long, reads: Collection<LaneRead8144>,
                             frozen: NativeRead9645? = null,
                             original: Map<String, com.lifecyclebot.engine.SpecialistBrainBridge7542.Opinion> = emptyMap()) {
        try { AdmissionRunnerTrace8144.noteNative8144(mint, atMs, reads, frozen, original) } catch (_: Throwable) {}
        val prior = ledger[mint] ?: return
        // V5.0.8153 — a fit refusal by the receiver hands it on; a qualified receiver becomes a task the cycle consumes.
        val live = reopenOnMaterial8395(expireLive8153(prior, atMs), reads, atMs)
        if (pendingReceiverLiquidity8650(live, reads)) requestPendingLiquidity8650(mint, atMs)
        // V5.0.8190 — a lane floor / band (LANE_LIQ_BELOW_FLOOR ...) hands the receiver on here too, as the task does.
        val judged = onNativeTransfer8153(live, reads, atMs) { r -> try { com.lifecyclebot.engine.HandoffTaskRuntime8153.blockOf8153(r) == com.lifecyclebot.engine.HandoffReceiverTasks8153.Block8153.FIT } catch (_: Throwable) { false } }
        val next = followTask8153(live, judged, reads, atMs)
        if (next === prior) return
        ledger[mint] = next
        settled8144(prior, next)
    }

    /** SpecialistOwnership7951.onFdgVerdict7951: the FinalDecisionGate judged [mint] for [lane]. */
    fun onFdgVerdict8144(mint: String, lane: String, allow: Boolean, reason: String?, nowMs: Long = System.currentTimeMillis(),
                         outcome: com.lifecyclebot.engine.FdgReceipt8397.Outcome = com.lifecyclebot.engine.FdgReceipt8397.outcome(allow, reason),
                         candidateVersion: Long = -1L) {
        val task = com.lifecyclebot.engine.HandoffReceiverTasks8153.taskOf8153(mint, nowMs)
        if (candidateVersion > 0L && task != null && task.version > 0L && task.version != candidateVersion) return
        try { AdmissionRunnerTrace8144.noteFdg8144(mint, lane, allow, reason, nowMs) } catch (_: Throwable) {}
        val prior = ledger[mint] ?: return
        if (stageOf8153(prior.reason) == LaunchLifecycle8136.Stage8136.MIGRATION && task != null &&
            (migrationPredecessor8144(prior, task) || canon8144(lane) != task.lane)) return
        val next = onFdg8144(expireLive8153(prior, nowMs), lane, allow, reason, nowMs, outcome)
        if (next === prior) return
        ledger[mint] = next
        settled8144(prior, next)
    }

    /** The current hand-off record for [mint] (expired on read), or null. */
    fun handoffOf8144(mint: String, nowMs: Long = System.currentTimeMillis()): Handoff8144? = ledger[mint]?.let { expireLive8153(it, nowMs) }

    internal fun installForTest8397(h: Handoff8144) { ledger[h.mint] = h }
    internal fun resetForTest8397() {
        ledger.clear(); counts.clear(); verdicts8169.clear()
        synchronized(heldMigration8144) { heldMigration8144.clear() }
    }

    private fun heldMigrationLine8144(now: Long): String = synchronized(heldMigration8144) {
        heldMigration8144.entries.removeIf { now - it.value.phaseEvidenceAtMs > HANDOFF_TTL_MS_8144 }
        heldMigration8144.entries.filter { now >= it.value.firstSignalAtMs }.takeLast(4).joinToString(";", prefix = " migrationHeld[", postfix = "]") { (m, h) ->
            "$m phaseEvidenceMs=${h.phaseEvidenceAtMs} firstSignalMs=${h.firstSignalAtMs} predecessorV=${h.predecessorVersion} " +
                "predecessorCreatedMs=${h.predecessorCreatedAtMs} laterHandoffEmittedMs=${h.laterEmissionAtMs ?: "-"}"
        }
    }

    private fun sweep8144(nowMs: Long) {
        try {
            for ((k, h) in ledger.entries.toList()) {
                val e = expireLive8153(h, nowMs)
                if (e !== h) { ledger[k] = e; settled8144(h, e) }
            }
            ledger.entries.removeIf { !it.value.open && nowMs - it.value.settledAtMs > SETTLED_HOLD_MS_8144 }
            if (ledger.size >= MAX_MINTS_8144) ledger.entries.sortedBy { it.value.emittedAtMs }.take(MAX_MINTS_8144 / 10).forEach { ledger.remove(it.key) }
        } catch (_: Throwable) {}
    }

    fun statusLine8144(): String {
        sweep8144(System.currentTimeMillis())
        val c = { k: String -> counts[k]?.get() ?: 0L }
        return "handoff8144[emitted=${c("EMITTED")} arrivedFdg=${c("ARRIVED_FDG")} arrivedNativeRefused=${c("ARRIVED_NATIVE_REFUSED")} " +
            "qualified=${c("RECEIVER_QUALIFIED")} noReceiver=${c("NO_QUALIFIED_RECEIVER")} expiredUnevaluated=${c("EXPIRED_NOT_EVALUATED")} " +
            "open=${ledger.values.count { it.open }} taskDeferred=${c("TASK_DEFERRED_DATA")} taskRefusedNamed=${c("TASK_REFUSED_NAMED")} " +
            // V5.0.8185 — the 8180 routing (desk identities skipped, receiver chosen by floors) and target retention, counted.
            com.lifecyclebot.engine.HandoffStatus8185.line8185(counts.mapValues { it.value.get() }, com.lifecyclebot.engine.HandoffRetention8185.counts8185()) +
            // V5.0.8169 — each settled hand-off's verdict, by state: who judged it and how (a refusal is named, a loss is visible).
            verdictLine8169() + "]" + heldMigrationLine8144(System.currentTimeMillis())
    }

    /** V5.0.8169 — "arrivedBy8169{..} expiredBy8169{..} noReceiverBy8169{..}". */
    internal fun verdictLine8169(): String {
        val v = verdicts8169.mapValues { it.value.get() }
        val t = com.lifecyclebot.engine.HandoffReceiverTasks8153
        return "arrivedBy8169{${t.topTallies8169(v, "${State8144.ARRIVED_EVALUATED.name}|", 8)}} " +
            "expiredBy8169{${t.topTallies8169(v, "${State8144.EXPIRED_NOT_EVALUATED.name}|", 6)}} " +
            "noReceiverBy8169{${t.topTallies8169(v, "${State8144.NO_QUALIFIED_RECEIVER.name}|", 3)}}"
    }
}
