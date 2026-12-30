package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8017 — runner capture: for every coin the bot saw that ran 4x or more, did the bot hold it,
 * where did it get in compared with where the coin started, and what share of the run did it bank?
 *
 * The forward labeler sees every runner (it follows every coin the bot looks at); this joins those
 * runners to the bot's own positions (open at detection, or closed through the canonical finalized
 * bus) so the diag answers the one question that decides what to fix next: entries, holds or exits.
 *
 *  - start   = the coin's price when the bot first judged it (the forward label's decision mark)
 *  - peak    = the highest price the labeler saw, as % over start
 *  - entry   = the bot's average entry, as % over start (negative = it bought below the start mark)
 *  - banked  = the realised whole-position return; share = banked / (peak over the bot's own entry)
 */
object RunnerCapture8017 {
    const val RUNNER_PEAK_PCT_8017 = 300.0  // 4x ending price is a 300% return
    private const val KEEP_MS = 24L * 3_600_000L
    private const val MAX_RUNS = 300

    class Run(val mint: String, val symbol: String, val lane: String, val startPx: Double, val atMs: Long, @Volatile var refusedBy: String,
              val labelMs9498: Long = 0L, val labelAdmit9498: Boolean? = null,
              val labelSetup9498: String = "", val labelBasisMs9498: Long = 0L) {
        @Volatile var peakPct = 0.0
        @Volatile var held = false
        @Volatile var live = false
        @Volatile var entryPx = 0.0
        @Volatile var bankedPct = Double.NaN
        @Volatile var openNowPct = Double.NaN
        /** V5.0.8237 — when the stored peak was observed, and whether it fell inside the bot's own holding window. */
        @Volatile var peakAtMs = 0L
        @Volatile var peakInHold = true
        /** V5.0.8297 — the close that ended the bot's position in this runner (0 = none yet) and how long it was held. */
        @Volatile var closeAtMs = 0L
        @Volatile var holdMs = 0L

        @Volatile var positionId = ""
            private set
        @Volatile var positionLane9471 = ""
            private set
        @Volatile var positionSetup9471 = ""
            private set
        @Volatile var entryAt9471 = 0L
            private set
        private var eventAtMs = 0L

        // Display the latest LIVE position when present. A paper close on the same mint
        // must never supply that position's return or entry basis.
        private fun selectPosition(id: String, isLive: Boolean, at: Long): Boolean {
            if (id.isBlank() || at <= 0L) return false
            if (live && !isLive || live == isLive && at < eventAtMs) return false
            if (id.isBlank() || positionId != id || live != isLive) {
                positionId = id
                positionLane9471 = ""
                positionSetup9471 = ""
                entryAt9471 = 0L
                entryPx = 0.0
                bankedPct = Double.NaN
                openNowPct = Double.NaN
                closeAtMs = 0L
                holdMs = 0L
                peakInHold = false
            }
            held = true
            live = isLive
            eventAtMs = at
            return true
        }

        @Synchronized
        fun holding(id: String, isLive: Boolean, at: Long, entry: Double, px: Double) {
            if (!selectPosition(id, isLive, at) || closeAtMs > 0L) return
            entryAt9471 = at
            entryPx = entry
            openNowPct = if (px > 0.0) (px / entry - 1.0) * 100.0 else Double.NaN
        }

        @Synchronized
        fun closed(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
            if (env.mint != mint || !env.terminal || !(env.mode.equals("live", true) || env.mode.equals("paper", true))) return false
            // Historical replay can deliver a sale weeks before this runner was detected.
            // Keep genuine early exits within the observation window, without claiming a peak in hold.
            if (env.atMs < atMs - KEEP_MS || env.atMs > atMs + KEEP_MS) return false
            if (!selectPosition(env.positionId, env.mode.equals("live", true), env.atMs)) return false
            positionLane9471 = env.lane
            positionSetup9471 = env.entrySetup
            closeAtMs = env.atMs
            holdMs = env.holdingTimeMs
            if (entryAt9471 == 0L && holdMs in 1L until closeAtMs) entryAt9471 = closeAtMs - holdMs
            if (entryPx <= 0.0) {
                val locked = LockedEntryMetrics6634.read6634(positionId)
                if (locked != null && locked.mint == mint && locked.positionId == positionId &&
                    locked.lockedAtMs in 1L..closeAtMs && locked.entryPriceUsd.isFinite() && locked.entryPriceUsd > 0.0)
                    entryPx = locked.entryPriceUsd
            }
            bankedPct = if (AccountingCorrection9865.isCorrection(env.exitReason, env.economicEventId)) Double.NaN else env.realizedReturnPct
            openNowPct = Double.NaN
            peakInHold = peakInHold8237(peakAtMs, closeAtMs, holdMs)
            return true
        }
    }

    /**
     * Pure (V5.0.8237): a peak % stated over [obsStartPx] re-expressed over this run's own [runStartPx]. The forward
     * labeler keeps one observation per (mint, lane) and each starts at its own decision price; the run keeps the
     * FIRST start. 8236 forensic: YEARN printed +1909% — a later lane's % kept over an earlier lane's start.
     */
    fun rebasedPeakPct8237(peakPct: Double, obsStartPx: Double, runStartPx: Double): Double {
        if (!peakPct.isFinite()) return Double.NaN
        if (!(obsStartPx > 0.0) || !(runStartPx > 0.0) || obsStartPx == runStartPx) return peakPct
        val peakPx = obsStartPx * (1.0 + peakPct / 100.0)
        return (peakPx / runStartPx - 1.0) * 100.0
    }

    /** Pure (V5.0.8237): was the run's peak observed while the bot held the coin (entry..close)? */
    fun peakInHold8237(peakAtMs: Long, closeAtMs: Long, holdingTimeMs: Long): Boolean {
        if (peakAtMs <= 0L || closeAtMs <= 0L || holdingTimeMs <= 0L) return false
        return peakAtMs in (closeAtMs - holdingTimeMs)..closeAtMs
    }

    private val runs = ConcurrentHashMap<String, Run>()
    private val seen = AtomicLong(0)

    // V5.0.8047 — 5.0.8046: DeepSeek +939%, Van Cleef +846%, Gemini +642% read "MISSED(?)": the edge gate ADMITTED
    // them (Field Manual: ENTER Van Cleef) and the buy died downstream (sizing, buy door) without the runner report
    // saying where. The last downstream refusal per mint is kept so a missed admit names what stopped it.
    private val downstream8047 = ConcurrentHashMap<String, String>()

    /** Sizing / the live buy door refused [mint] after the gates admitted it. */
    fun noteDownstream8047(mint: String, reason: String) {
        if (mint.isBlank() || reason.isBlank()) return
        if (downstream8047.size > 3_000) downstream8047.clear()
        downstream8047[mint] = reason.substringBefore(':').trim().take(40)
    }

    /** Pure (V5.0.8055): should [candidate] replace [current] as a missed runner's reason? A gate refusal beats a native lane opinion. */
    fun betterMissReason8055(current: String, candidate: String): Boolean =
        candidate.isNotBlank() && !candidate.startsWith("NATIVE_") && candidate != "SHADOW_NOT_PRIMARY_8029" &&
            (current.isBlank() || current.startsWith("NATIVE_") || current == "SHADOW_NOT_PRIMARY_8029")

    /** Pure: the label a missed runner prints — its gate refusal, else what stopped the admitted buy. */
    fun missedWhy8047(refusedBy: String, downstream: String?): String = when {
        refusedBy.isNotBlank() -> refusedBy
        !downstream.isNullOrBlank() -> "ADMITTED>$downstream"
        else -> "ADMITTED>NO_BUY_ATTEMPT"
    }

    /** Pure: the entry's distance above (+) or below (-) the coin's start mark, in %. */
    fun entryVsStart8017(entryPx: Double, startPx: Double): Double =
        if (entryPx.isFinite() && startPx.isFinite() && entryPx > 0.0 && startPx > 0.0) (entryPx / startPx - 1.0) * 100.0 else Double.NaN

    /** Pure: the share of the run the bot could have had from its own entry that it actually banked. */
    fun bankedShare8017(bankedPct: Double, peakOverStartPct: Double, entryVsStartPct: Double): Double {
        if (!bankedPct.isFinite() || !peakOverStartPct.isFinite()) return Double.NaN
        if (!entryVsStartPct.isFinite() || entryVsStartPct <= -100.0) return Double.NaN
        val e = entryVsStartPct
        val available = ((1.0 + peakOverStartPct / 100.0) / (1.0 + e / 100.0) - 1.0) * 100.0
        return if (available.isFinite() && available > 0.0) bankedPct / available else Double.NaN
    }

    /**
     * V5.0.8169 — AdmissionRunnerTrace8144.restore8169: the runners of the last 24 h, rebuilt from the exported decision
     * traces after a restart (held flag, refusal and downstream stop as recorded). A run already seen this process wins.
     */
    internal fun withObservedPeak9487(t: AdmissionRunnerTrace8144.Trace8144,
                                       run: Run? = runs[t.mint]): AdmissionRunnerTrace8144.Trace8144 {
        val r = run ?: return t
        if (r.mint != t.mint || r.atMs != t.detectedAtMs || r.lane != t.lane ||
            !(t.markPx > 0.0) || !t.markPx.isFinite() || r.startPx != t.markPx) return t
        // Only the label that created this run can describe its start. A later responder cannot backfill it.
        val first = if (t.labelMs9498 == 0L && r.labelMs9498 in 1L..r.atMs && r.labelAdmit9498 != null)
            t.copy(labelMs9498 = r.labelMs9498, labelAdmit9498 = r.labelAdmit9498, labelSetup9498 = r.labelSetup9498,
                labelBasisMs9498 = r.labelBasisMs9498.takeIf { it in 1L..r.atMs } ?: 0L)
        else t
        return synchronized(r) {
            if (r.peakAtMs <= 0L || r.peakAtMs < r.atMs - KEEP_MS || r.peakAtMs > r.atMs + KEEP_MS ||
                !r.peakPct.isFinite() || r.peakPct < t.peakPct || r.peakPct > MAX_PLAUSIBLE_RUN_PCT_8617 ||
                (r.peakPct == t.peakPct && t.peakObservedMs9487 > 0L)) first
            else first.copy(peakPct = r.peakPct, peakObservedMs9487 = r.peakAtMs)
        }
    }

    internal fun restorePeak9487(t: AdmissionRunnerTrace8144.Trace8144, nowMs: Long): Long =
        t.peakObservedMs9487.takeIf { it in 1L..nowMs && it >= t.detectedAtMs - KEEP_MS &&
            it <= t.detectedAtMs + KEEP_MS && t.markPx.isFinite() && t.markPx > 0.0 } ?: 0L

    internal fun restore8169(traces: List<AdmissionRunnerTrace8144.Trace8144>, nowMs: Long) {
        for (t in restorableRuns8169(traces, nowMs)) {
            val r = Run(t.mint, t.symbol, t.lane, t.markPx.takeIf { it.isFinite() } ?: 0.0, t.detectedAtMs, t.refusedBy)
            r.peakPct = t.peakPct
            r.peakAtMs = restorePeak9487(t, nowMs)
            r.held = t.held
            if (runs.putIfAbsent(t.mint, r) == null) {
                restoredRuns8169++
                if (t.downstream.isNotBlank()) downstream8047.putIfAbsent(t.mint, t.downstream)
            }
        }
    }

    @Volatile private var restoredRuns8169 = 0

    /** V5.0.8617 — the largest run a 24 h window can hold before it is read as a bad-basis mark (1,000x). */
    private const val MAX_PLAUSIBLE_RUN_PCT_8617 = 100_000.0

    /** Pure (V5.0.8169): restored traces that are still runners of the last 24 h (finite peak at the bar). */
    fun restorableRuns8169(traces: List<AdmissionRunnerTrace8144.Trace8144>, nowMs: Long): List<AdmissionRunnerTrace8144.Trace8144> =
        traces.filter { it.mint.isNotBlank() && it.peakPct.isFinite() && it.peakPct >= RUNNER_PEAK_PCT_8017 && it.peakPct <= MAX_PLAUSIBLE_RUN_PCT_8617 && nowMs - it.detectedAtMs in 0L..KEEP_MS }
            .take(MAX_RUNS)

    /** ForwardReturnLabeler7731: a followed coin's peak passed (or rose further past) the runner bar. */
    fun onRunnerPeak8017(mint: String, symbol: String, lane: String, startPx: Double, peakPct: Double, refusedBy: String, nowMs: Long = System.currentTimeMillis(), observedAtMs: Long = nowMs,
                         labelMs9498: Long = 0L, labelAdmit9498: Boolean? = null,
                         labelSetup9498: String = "", labelBasisMs9498: Long = 0L) {
        if (nowMs <= 0L || observedAtMs > nowMs || mint.isBlank() || !peakPct.isFinite() || peakPct < RUNNER_PEAK_PCT_8017) return
        // V5.0.8617 — a run over 1,000x in its 24 h window is a mark on the wrong basis, not a runner (03:50: GLITCH
        // +1,413,645,606 %, FugyvQb7hr +964,338 %). It is not counted as a runner, a miss or a capture.
        if (peakPct > MAX_PLAUSIBLE_RUN_PCT_8617) { try { PipelineHealthCollector.labelInc("RUNNER_PEAK_IMPLAUSIBLE_8617") } catch (_: Throwable) {}; return }
        try { AdmissionRunnerTrace8144.restore8169(nowMs) } catch (_: Throwable) {}  // V5.0.8169 — restored runs first, never duplicated
        runs[mint]?.let { previous ->
            if (nowMs - previous.atMs > KEEP_MS && runs.remove(mint, previous)) downstream8047.remove(mint)
        }
        val r = runs.getOrPut(mint) {
            if (runs.size >= MAX_RUNS) runs.entries.removeIf { nowMs - it.value.atMs > KEEP_MS }
            if (runs.size >= MAX_RUNS) runs.entries.minByOrNull { it.value.atMs }?.key?.let { runs.remove(it) }
            seen.incrementAndGet()
            try { PipelineHealthCollector.labelInc("RUNNER_SEEN_8017") } catch (_: Throwable) {}
            Run(mint, symbol, lane, startPx, nowMs, refusedBy,
                labelMs9498, labelAdmit9498, labelSetup9498.take(96), labelBasisMs9498)
        }
        // V5.0.8237 — every observation's % is read over THIS run's start before it can raise the peak.
        val rebased8237 = rebasedPeakPct8237(peakPct, startPx, r.startPx)
        if (rebased8237 != peakPct) try { PipelineHealthCollector.labelInc("RUNNER_PEAK_REBASED_TO_RUN_START_8237") } catch (_: Throwable) {}
        synchronized(r) {
            if (rebased8237.isFinite() && rebased8237 <= MAX_PLAUSIBLE_RUN_PCT_8617 && rebased8237 > r.peakPct) {
                r.peakPct = rebased8237
                r.peakAtMs = observedAtMs
                if (r.closeAtMs > 0L) r.peakInHold = peakInHold8237(observedAtMs, r.closeAtMs, r.holdMs)
            }
        }
        // V5.0.8055 — a lane's native opinion (TREASURY "role floor" on a $30K meme) is not what stopped the buy: the
        // first label of a runner is often a lane that would never own it. A gate refusal (watch first, Cortex, net
        // edge ...) from a later label of the same coin names the real stop.
        if (betterMissReason8055(r.refusedBy, refusedBy)) r.refusedBy = refusedBy
        // Is the bot holding it right now?
        try {
            val ts = com.lifecyclebot.engine.BotService.status.tokens[mint]
            val pos = ts?.position
            if (pos != null && pos.isOpen && pos.entryPrice > 0.0) {
                r.holding(pos.positionId, !pos.isPaperPosition, pos.entryTime, pos.entryPrice, ts.lastPrice)
            }
        } catch (_: Throwable) {}
        // V5.0.8144 — the runner's decision trace is frozen the first time (no-op after); later labels refine it.
        try {
            AdmissionRunnerTrace8144.capture8144(mint, symbol, lane, startPx, peakPct, r.refusedBy, downstream8047[mint], r.held, nowMs)
            AdmissionRunnerTrace8144.update8144(r, downstream8047[mint])
        } catch (_: Throwable) {}
    }

    /** CanonicalFinalizedTradeBus6464: a position closed — if it was a runner, that is what the bot banked. */
    fun onClose8017(env: CanonicalFinalizedTradeBus6464.Envelope) {
        val correction9865 = AccountingCorrection9865.isCorrection(env.exitReason, env.economicEventId)
        try { RunnerFunnel8297.onAnyClose8297(env) } catch (_: Throwable) {}  // V5.0.8297 — runner-admit outcomes / capped wins
        try { EntryReceipt8500.onLiveClose8500(env.mint, env.mode, env.terminal, env.realizedReturnPct, env.mfePct, env.positionId, env.atMs, env.holdingTimeMs, env.lane, env.assetClassTag, correction9865) } catch (_: Throwable) {}  // V5.0.8522
        // V5.0.9011 — the harvest ledger: every live position whose own peak reached +200 %, what it banked and what sold it
        try { com.lifecyclebot.engine.DegenHarvest9011.onClose9011(env.mode, env.terminal, env.positionId, env.exitReason, env.realizedReturnPct, env.mfePct, env.holdingTimeMs, env.tradeId, env.atMs, correction9865) } catch (_: Throwable) {}
        // V5.0.9864 — paper correspondence is now the exact terminal bus's named retry consumer.
        val r = runs[env.mint] ?: return
        if (!r.closed(env)) return
        if (!r.peakInHold) try { PipelineHealthCollector.labelInc("RUNNER_PEAK_OUTSIDE_HOLD_8237") } catch (_: Throwable) {}
        try { AdmissionRunnerTrace8144.update8144(r, downstream8047[env.mint]) } catch (_: Throwable) {}  // V5.0.8144
    }

    /** V5.0.8297 — [r]'s first losing stage, from the run's own record and its frozen decision trace. */
    internal fun attribution8297(r: Run, trace: AdmissionRunnerTrace8144.Trace8144?): RunnerFunnel8297.Attribution8297 {
        if (r.held && (r.positionId.isBlank() || r.closeAtMs > 0L && r.entryAt9471 > r.closeAtMs)) return RunnerFunnel8297.Attribution8297(RunnerFunnel8297.Stage8297.UNVERIFIED)
        // V5.0.9801 §A_MISSED_RUNNER_NAMES_ITS_REFUSAL (R262) — owner, 28 Dec 2026: "the pipeline should show its still missing most
        //    trades completely. thats a regression and a new error". 5.0.9778 filed a runner whose recorded decisions came from more than
        //    one lane as UNVERIFIED/SPLIT_LANES, with no refusal: 35 of the 94 runners in his 18:54 report. A missed runner was missed by
        //    whichever lane got furthest with it, so it keeps the furthest stage (8435) and its gate names that lane ([splitLane9801]).
        val otherLane = if (!r.held && trace != null) splitLane9801(r.lane, AdmissionRunnerTrace8144.evidence8153(trace, "lane"),
            trace.admission, trace.fdgLane) else null
        // Forward-label cohorts can seed the first observation without being a trader.
        // Preserve that observation, its raw safety finding and any later position evidence.
        if (!r.held && RunnerProof9498.researchCohort(r.lane)) {
            return RunnerFunnel8297.Attribution8297(RunnerFunnel8297.Stage8297.UNVERIFIED, "RESEARCH_COHORT")
        }
        val down = downstream8047[r.mint].orEmpty()
        val binding = trace?.let { AdmissionRunnerTrace8144.refusingGate8144(it.copy(refusedBy = r.refusedBy)) } ?: r.refusedBy
        val evaluated = trace != null && (trace.nativeAtMs > 0L || trace.admission.isNotBlank() || trace.fdgVerdict.isNotBlank())
        if (!r.held && evaluated && binding.isBlank() && down.isBlank() && trace != null) {
            RunnerProof9498.missing(trace.admission, trace.fdgVerdict, down)?.let {
                return RunnerFunnel8297.Attribution8297(RunnerFunnel8297.Stage8297.UNVERIFIED, it)
            }
        }
        val got = RunnerFunnel8297.attribute8297(r.held, r.bankedPct, r.peakPct, entryVsStart8017(r.entryPx, r.startPx),
            r.peakAtMs, r.closeAtMs, r.holdMs, evaluated || r.refusedBy.isNotBlank(), binding, down)
        // R262. A separate admission is not the author of an explicit FDG refusal.
        // Keep the selected verdict and its own lane together, including unknowns.
        val split9801 = if (otherLane != null && trace != null && down.isBlank() &&
            trace.binding.isBlank() && r.refusedBy.isBlank() &&
            trace.fdgVerdict.isNotBlank() && !trace.fdgVerdict.startsWith("ALLOW")) {
            trace.fdgLane.takeIf { it.isNotBlank() && it != "-" } ?: "UNKNOWN"
        } else otherLane
        return if (split9801 == null) got else got.copy(gate = laneGate9801(got.gate, split9801))
    }

    /** Pure (V5.0.9801): the lane that decided a runner its own lane did not (FDG first, then admission, then the binding's lane), or null. */
    internal fun splitLane9801(lane: String, bindingLane: String, admission: String, fdgLane: String): String? {
        if (!RunnerProof9498.splitLanes(lane, bindingLane, admission, fdgLane)) return null
        fun other(v: String) = v.takeIf { it.isNotBlank() && it != "-" && !it.equals(lane, ignoreCase = true) }
        return other(fdgLane) ?: other(admission.substringAfterLast('@', "")) ?: other(bindingLane)
    }

    /** Pure (V5.0.9801): a gate decided by another lane carries that lane's name. */
    internal fun laneGate9801(gate: String, decidingLane: String): String = "${gate.ifBlank { "NO_BUY_ATTEMPT" }}@$decidingLane"

    /** Same mint alone is insufficient when the coin was detected twice. */
    internal fun safetyForRun9499(run: Run, trace: AdmissionRunnerTrace8144.Trace8144?): String =
        trace?.takeIf { it.mint == run.mint && it.lane == run.lane &&
            run.atMs > 0L && it.detectedAtMs == run.atMs }?.safety9114?.takeIf { it.isNotBlank() }
            ?: "finding not kept"

    /** V5.0.8297 — the per-stage attribution of every runner of the window, plus the runner-admit outcome ledger. */
    private fun funnelLine8297(recent: List<Run>): String {
        val list = recent.map { attribution8297(it, AdmissionRunnerTrace8144.trace9498(it.mint, it.atMs, it.lane)) }
        // A later mint-level finding may concern a different decision.
        val safety9081 = recent.zip(list).filter { it.second.stage == RunnerFunnel8297.Stage8297.SAFETY }.joinToString(" ; ") { (r, _) ->
            "${r.mint} lane=${r.lane} detectedMs=${r.atMs} +${"%.0f".format(r.peakPct)}%: " +
                safetyForRun9499(r, AdmissionRunnerTrace8144.trace9498(r.mint, r.atMs, r.lane)) +
                (try { HolderRefusal9442.brief(r.mint) } catch (_: Throwable) { "" }).let { if (it.isBlank()) "" else " latestMintContext=[$it]" }
        }
        return "${RunnerFunnel8297.summary8297(list)} runnerSafety9081[$safety9081] ${try { HolderRefusal9442.statusLine() } catch (_: Throwable) { "holderRefusal9442[-]" }} ${try { BigHolderWatch9445.statusLine() } catch (_: Throwable) { "bigHolder9445[-]" }} ${RunnerFunnel8297.outcomesLine8297()} ${RunnerDefer8297.statusLine8297()} ${try { EntryReceipt8500.line8500() } catch (_: Throwable) { "entryReceipts8500[ERR]" }}"
    }

    // ── V5.0.9395 §EVERY_RUNNER_ON_ITS_OWN_LINE — owner, 11 Dec 01:26-01:29: "your reading thing on aggregate data not per coin
    //    again" / "go back and build all of it on per coin data not aggregate data". The report gave the runners of the day as
    //    counts by stage and named eight. The bot already keeps each runner's own record (this object) and its decision trace
    //    (AdmissionRunnerTrace8144): now every runner of the 24 h is written on its own line — the coin, its peak, when it was
    //    first seen and how old it was, its liquidity then, what every lane said, which lanes qualified, the admission and the
    //    final gate, the binding refusal with its evidence, the downstream stop, the safety finding, the route and exit depth
    //    at the window, and for a held one its entry, banked return and where the peak fell. Measurement only. ──
    internal const val MAX_COIN_LINES_9395 = 300

    /** Pure: one runner's line from its record fields and its trace. */
    internal fun coinLine9395(mint: String, symbol: String, peakPct: Double, lane: String, stage: String, gate: String, down: String,
                              heldText: String, t: AdmissionRunnerTrace8144.Trace8144?, nowMs: Long, runAtMs9412: Long = 0L): String {
        fun n(v: Double, d: Int = 0) = if (v.isFinite()) "%.${d}f".format(java.util.Locale.US, v) else "-"
        val head = "  $mint ${symbol.take(12)} +${n(peakPct)}% lane=$lane stage=$stage gate=${gate.ifBlank { "-" }.take(60)} downstream=${down.ifBlank { "-" }.take(40)}$heldText${try { CoinCortex9926.field9926(mint) } catch (_: Throwable) { "" }}"
        if (t == null) return "$head | trace=none"
        // V5.0.9412 — a trace restored without its first-seen time printed seen=29948768minAgo (101 of 196 rows): it now says
        // so, and the run record's own first time stands in, marked (run)
        return head + " | seen=${seen9412(t.firstSeenMs, runAtMs9412, nowMs)} src=${t.source.take(40)} birth=${t.birthKind}/${if (t.birthAgeMs >= 0L) "${t.birthAgeMs / 1000}s" else "-"} " +
            "liq=${if (t.liquidityUsd > 0.0) "$" + n(t.liquidityUsd) else "unread"} read9577=[${t.read9577.ifBlank { "not kept" }}] natives=[${t.natives.take(GateRead9577.NATIVES_PRINT_MAX_9577)}] qualified=[${t.qualified.take(80)}] setup=${t.setup.take(40).ifBlank { "-" }} " +
            "admission=${t.admission.take(70).ifBlank { "-" }} fdg=${t.fdgLane.ifBlank { "-" }}:${t.fdgVerdict.take(60).ifBlank { "-" }} handoff=${t.handoff.take(40).ifBlank { "-" }} " +
            "binding=${t.binding.take(70).ifBlank { "-" }} waitedFor=[${t.waitedFor9773.ifBlank { "-" }}] evidence=[${t.bindingEvidence.take(140)}] identity=${t.identity.take(60).ifBlank { "-" }} " +
            "safety=${t.safety9114.take(GateRead9577.SAFETY_PRINT_MAX_9577).ifBlank { "-" }} route=${t.route.ifBlank { "-" }} exitDepth=$${n(t.exitDepthUsd)} expectedNet=${n(t.expectedNetPct, 1)}% " +
            "hardSafetyPassed=${t.hardSafetyPassed} windowCost=${n(t.windowCostPct, 1)}% " +
            "traceLane=${t.lane} detectedMs=${t.detectedAtMs} nativeMs=${t.nativeAtMs} windowMs=${t.windowAtMs}" +
            " setupLane9479=${t.setupLane9479.ifBlank { "-" }} windowLane9479=${t.windowLane9479.ifBlank { "-" }}" +
            " priceWriteMs9479=${t.priceWriteMs9479} firstHeardMs9479=${t.heardMs9479} firstDecisionMs9479=${t.decisionMs9479}" +
            " labelMs9498=${t.labelMs9498} labelBasisMs9498=${t.labelBasisMs9498} labelAdmit9498=${t.labelAdmit9498 ?: "-"}" +
            " labelSetup9498=${t.labelSetup9498.ifBlank { "-" }} comparison9498=" + RunnerProof9498.comparison(lane, t.setupLane9479, t.windowLane9479, t.nativeAtMs,
                t.windowAtMs, t.priceWriteMs9479, t.detectedAtMs)
    }

    // ── V5.0.9417 §A_HELD_RUNNERS_ENTRY_IS_ITS_FILL — Base44 P0-8: entryVsStart printed "?" on every held runner: the record's
    //    entry is written only while the labeler sees the position open, and a runner is recorded when it reaches 4x — usually
    //    after the bot already sold. Each live buy that lands now leaves its fill price (SOL spent / tokens, in USD at the SOL
    //    price of the moment) for the coin. V9471 keeps mint-only receipts separate from identified entries. Measurement only. ──
    private class Fill9417(val pxUsd: Double, val atMs: Long)
    private val fills9417 = java.util.concurrent.ConcurrentHashMap<String, Fill9417>()

    /** TradeVerifier.verifyBuy (landed): [mint] filled at [solSpent] SOL for [tokens] tokens. */
    fun noteFill9417(mint: String, solSpent: Double, tokens: Double, atMs: Long) {
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val px = fillPxUsd9417(solSpent, tokens, solUsd)
        if (!px.isFinite() || mint.isBlank()) return
        if (atMs <= 0L) return
        if (fills9417.size >= 4_000 && mint !in fills9417.keys) {
            fills9417.entries.removeIf { atMs - it.value.atMs > KEEP_MS }
            if (fills9417.size >= 4_000) return
        }
        fills9417.compute(mint) { _, old -> if (old != null && old.atMs >= atMs) old else Fill9417(px, atMs) }
    }

    /** Pure: a fill's USD price per token, or NaN. */
    internal fun fillPxUsd9417(solSpent: Double, tokens: Double, solUsd: Double): Double =
        if (solSpent > 0.0 && tokens > 0.0 && solUsd > 0.0) solSpent / tokens * solUsd else Double.NaN

    /** The mint-only verifier receipt cannot identify which re-entry was sold. */
    internal fun entryPx9417(r: Run, nowMs: Long): Double =
        r.entryPx.takeIf { r.positionId.isNotBlank() && r.entryAt9471 in 1L..nowMs &&
            r.closeAtMs <= nowMs && it.isFinite() && it > 0.0 } ?: Double.NaN

    internal fun heldText9471(r: Run, nowMs: Long): String = synchronized(r) {
        if (!r.held) return@synchronized ""
        if (r.positionId.isBlank()) return@synchronized " HELD(unknown) positionId=? banked=? peakInHold=?"
        val e = entryVsStart8017(entryPx9417(r, nowMs), r.startPx)
        val mode = if (r.live) "LIVE" else "paper"
        val banked = when {
            r.closeAtMs <= 0L -> "open"
            r.closeAtMs > nowMs || !r.bankedPct.isFinite() -> "?"
            else -> "%+.2f%%".format(java.util.Locale.US, r.bankedPct)
        }
        val inside = if (r.peakAtMs in 1L..nowMs && r.closeAtMs in 1L..nowMs &&
            r.holdMs in 1L until r.closeAtMs) r.peakInHold.toString() else "?"
        " HELD($mode) entryVsStart=${if (e.isFinite()) "%+.2f%%".format(java.util.Locale.US,e) else "?"} " +
            "banked=$banked peakInHold=$inside positionId=${r.positionId} positionLane=${r.positionLane9471.ifBlank { "?" }} " +
            "positionSetup=${r.positionSetup9471.ifBlank { "?" }} entryMs=${r.entryAt9471} peakMs=${r.peakAtMs} closeMs=${r.closeAtMs}"
    }

    /** Pure (V5.0.9412): how long ago the coin was first seen — the trace's time, else the run record's, else unknown. */
    internal fun seen9412(traceFirstSeenMs: Long, runAtMs: Long, nowMs: Long): String = when {
        traceFirstSeenMs in 1L..nowMs -> "${(nowMs - traceFirstSeenMs) / 60_000}minAgo"
        runAtMs in 1L..nowMs -> "${(nowMs - runAtMs) / 60_000}minAgo(run)"
        else -> "unknown"
    }

    /** The report section: every runner of the window, newest peak first by size, one line each. */
    fun coinSection9395(nowMs: Long = System.currentTimeMillis()): String {
        try { AdmissionRunnerTrace8144.restore8169(nowMs) } catch (_: Throwable) {}
        val recent = runs.values.filter { nowMs - it.atMs in 0L..KEEP_MS }.sortedByDescending { it.peakPct }.take(MAX_COIN_LINES_9395)
        // superseded by V5.0.9570 — if (recent.isEmpty()) return "  no runner (4x+) in the last 24 h\n" (the hunter's rows follow either way)
        val sb = StringBuilder()
        if (recent.isEmpty()) sb.append("  no runner (4x+) in the last 24 h\n")
        for (r in recent) {
            val t = AdmissionRunnerTrace8144.trace9498(r.mint, r.atMs, r.lane)
            synchronized(r) {
                val a = try { attribution8297(r, t) } catch (_: Throwable) { null }
                // This receipt has no position key. Retain it separately for investigation only.
                val unbound = fills9417[r.mint]?.takeIf { nowMs - it.atMs in 0L..KEEP_MS }
                val heldText = heldText9471(r, nowMs) + (unbound?.let { " unlinkedBuyMs=${it.atMs} unlinkedBuyUsd=${it.pxUsd}" } ?: "")
                sb.append(coinLine9395(r.mint, r.symbol, r.peakPct, r.lane, a?.stage?.name ?: "?", a?.gate ?: r.refusedBy, downstream8047[r.mint].orEmpty(), heldText, t, nowMs, r.atMs))
                // V5.0.9570 — what the hunter held on this runner: its facts, signals, score and trades on its own bars
                sb.append(try { HunterCoins9570.runnerSegment9570(r.mint) } catch (_: Throwable) { " hunter9570=[ERROR]" }).append('\n')
            }
        }
        // V5.0.9570 — every coin the hunter graded, one row each, runners first (HunterCoins9570)
        sb.append("\n===== HUNTER COINS, ROW BY ROW (§9570) — each graded launch: its 15 s facts, the five candidate signals, the hunter's score, two trades on its own bars =====\n")
        sb.append(try { HunterCoins9570.section9570(nowMs) } catch (t: Throwable) { "  HUNTER ROWS FAILED ${t.javaClass.simpleName}\n" })
        sb.append("\n===== HUNTER PICKS, ONE ROW EACH (§9570) — every pick of 24 h, on time or late, and every shadow fire: full mint, bar close, lag, score, price, what became of it =====\n")
        sb.append(try { HunterCoins9570.pickSection9570(nowMs) } catch (t: Throwable) { "  PICK ROWS FAILED ${t.javaClass.simpleName}\n" })
        return sb.toString()
    }

    fun statusLine(): String {
        val now = System.currentTimeMillis()
        try { AdmissionRunnerTrace8144.restore8169(now) } catch (_: Throwable) {}  // V5.0.8169 — survive the restart
        val recent = runs.values.filter { now - it.atMs in 0L..KEEP_MS }.sortedByDescending { it.peakPct }
        val funnel8331 = try { com.lifecyclebot.engine.RunnerFunnel8331.statusLine8331() } catch (_: Throwable) { "runnerFunnel8331 unavailable" }  // V5.0.8331
        if (recent.isEmpty()) return "runners(4x+,24h)=0 restoredRuns8169=$restoredRuns8169 | $funnel8331 | ${try { AdmissionRunnerTrace8144.statusLine8144() } catch (_: Throwable) { "trace8144 unavailable" }}"
        val flagged = recent.filter { it.held }
        val held = flagged.filter { it.positionId.isNotBlank() }
        val verifiedPeak = held.count { it.peakAtMs in 1L..now && it.closeAtMs in 1L..now &&
            it.holdMs in 1L until it.closeAtMs && peakInHold8237(it.peakAtMs, it.closeAtMs, it.holdMs) }
        val liveHeld = held.count { it.live }
        val rows = recent.take(8).joinToString(" · ") { r ->
            val e = entryVsStart8017(r.entryPx, r.startPx)
            when {
                !r.held -> {
                    val miss = attribution8297(r, AdmissionRunnerTrace8144.trace9498(r.mint, r.atMs, r.lane))
                    "${r.symbol.take(10)} +${r.peakPct.toInt()}% MISSED(${miss.stage.name}:${miss.gate.ifBlank { "-" }})"
                }
                r.positionId.isBlank() -> "${r.symbol.take(10)} HELD_POSITION_UNVERIFIED"
                r.bankedPct.isFinite() && (r.peakAtMs <= 0L || r.closeAtMs <= 0L || r.holdMs <= 0L) -> "${r.symbol.take(10)} PEAK_TIME_UNVERIFIED"
                r.bankedPct.isFinite() && !r.peakInHold -> "${r.symbol.take(10)} +${r.peakPct.toInt()}% PEAK_OUTSIDE_HOLD(${attribution8297(r, null).stage.name}) banked ${"%+.0f".format(r.bankedPct)}%${if (r.live) " LIVE" else " paper"}"
                r.bankedPct.isFinite() -> "${r.symbol.take(10)} ${attribution8297(r,null).stage.name}" + heldText9471(r, now)
                r.closeAtMs > 0L -> "${r.symbol.take(10)} CLOSED_OUTCOME_UNVERIFIED"
                else -> "${r.symbol.take(10)} +${r.peakPct.toInt()}% in@${if (e.isFinite()) "%+.0f%%".format(e) else "?"} HOLDING ${if (r.openNowPct.isFinite()) "%+.0f%%".format(r.openNowPct) else ""}${if (r.live) " LIVE" else " paper"}"
            }
        }
        return "runners(4x+,24h)=${recent.size} held=${held.size} (live ${liveHeld}) missed=${recent.size - flagged.size} heldUnknown=${flagged.size - held.size} confirmedPeakInHold=$verifiedPeak restoredRuns8169=$restoredRuns8169 " +
            "${try { funnelLine8297(recent) } catch (_: Throwable) { "funnel8297 unavailable" }} | $funnel8331 | $rows" +
            " | ${try { AdmissionRunnerTrace8144.statusLine8144() } catch (_: Throwable) { "trace8144 unavailable" }}"  // V5.0.8144
    }
}
