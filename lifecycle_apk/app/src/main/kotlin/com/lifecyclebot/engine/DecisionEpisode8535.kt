package com.lifecyclebot.engine

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8535 §P2-01 — one joined decision episode per (lane, mint, candidate version): the native signed score and the
 * fired strategy, the admission's terminal with its trace hash, the FDG verdict and reason, the chain stages the
 * candidate reached (ticket / exec / close), and the forward-label receipt. The 8528 observability note recorded that
 * no single row joined these, so a report could not say which signed adjustment or gate decided one observed coin.
 *
 * Producers write fields as they happen (OwnershipChain8364 stages and FDG verdicts, SpecialistBrainBridge7542's final
 * opinion, CandidateAdmission8136's decision); nothing is derived. Bounded ring; the brief prints the newest episodes
 * and the count of complete ones (native + admission + FDG present).
 */
object DecisionEpisode8535 {

    const val MAX_8535 = 512
    internal const val MAX_RUNNER_PICKS_9326 = 256
    /** A journal-owner process token, not the runtime generation or a reconstructed time bucket. */
    internal val processIdentity9326: String = java.util.UUID.randomUUID().toString()

    private class RunnerPick9326(val mint: String, val pickAtMs: Long, val identity: Long, val priceUsd: Double,
                                 val mode: String, val generation: Long) {
        val key = "$mint|9234|$pickAtMs|$identity"
        var dispatch = "NOT_OBSERVED"
        var dispatchAtMs = 0L
        var firstDiscoveryPass = ""
        var labelerLane = ""
        var labelerAtMs = 0L
        var labelerVerdict = ""
        var firstNative = ""
        var lastNative = ""
        var firstGrab = ""
        var lastGrab = ""
    }
    private val runnerPicks9326 = LinkedHashMap<String, RunnerPick9326>()
    // Keep only exact admission references for the pick audit. The ordinary decision
    // ring and the evaluator never read from this diagnostic retention window.
    private val retained9499 = LinkedHashMap<String, Episode>()

    @Synchronized internal fun native9499(key: String, version: Long, ownable: String, at: Long) {
        val p = runnerPicks9326[key] ?: return
        if (version <= 0 || at - p.pickAtMs !in 0L..com.lifecyclebot.engine.truth.RunnerHunter9230.FIRE_WINDOW_MS_9230) return
        val text = "v$version/${ownable.take(160).ifBlank { "NONE" }}@$at"
        if (p.firstNative.isEmpty()) p.firstNative = text
        p.lastNative = text
    }

    @Synchronized internal fun grab9499(key: String, host: String, version: Long, why: String, at: Long) {
        val p = runnerPicks9326[key] ?: return
        if (version <= 0 || at - p.pickAtMs !in 0L..com.lifecyclebot.engine.truth.RunnerHunter9230.FIRE_WINDOW_MS_9230) return
        val text = "v$version/$host/${why.take(90).replace(' ', '_')}@$at"
        if (p.firstGrab.isEmpty()) p.firstGrab = text
        p.lastGrab = text
    }

    // The pipeline brief has a character limit. Keep the complete bounded pick set
    // in the full export, distinct from the first labeler gate and from execution.
    @Synchronized internal fun runnerReview9499(): String {
        val byPick = retained9499.values.groupBy { it.runnerPickKey9326 }
        return runnerPicks9326.values.joinToString("\n", "runnerReview9499[picks=${runnerPicks9326.size} retained=${retained9499.size} maxPicks=256 maxEpisodes=256]\n") { p ->
            val rows = byPick[p.key].orEmpty()
            "  event=${p.key} mode=${p.mode} gen=${p.generation} dispatch=${p.dispatch}@${p.dispatchAtMs} " +
                "firstDiscoveryPass=${p.firstDiscoveryPass.ifEmpty { "UNOBSERVED" }} " +
                "firstLabel=${p.labelerLane}/${p.labelerVerdict}@${p.labelerAtMs} firstNative=${p.firstNative} lastNative=${p.lastNative} " +
                "firstGrab=${p.firstGrab} lastGrab=${p.lastGrab} retainedCandidates=${rows.size}" +
                rows.joinToString("") { e ->
                    "\n    candidate=${e.lane}/v${e.version}/${e.mode9302} conflict=${e.runnerPickConflict9326} " +
                        "admission=${e.admission.take(105)}@${e.admissionAtMs9302} " +
                        "fdg=${if (e.fdgExactCandidate9326 && !e.runnerPickConflict9326) e.fdg.take(110) else "NO_EXACT_RECEIPT"} " +
                        "ticketMs=${if (e.ticketExactCandidate9326 && !e.runnerPickConflict9326) e.ticketAtMs9302 else 0L} " +
                        "execCallbackMs=${if (e.execExactCandidate9326 && !e.runnerPickConflict9326) e.execAtMs9302 else 0L}"
                }
        }
    }


    /** Called once when the hunter accepts the original immutable pick; it grants no authority. */
    @Synchronized internal fun noteRunnerPick9326(mint: String, atMs: Long, identity: Long, priceUsd: Double,
                                                 mode: String, generation: Long) {
        if (mint.isBlank() || atMs <= 0L || identity <= 0L) return
        val p = RunnerPick9326(mint, atMs, identity, priceUsd, mode, generation)
        if (runnerPicks9326.containsKey(p.key)) return
        runnerPicks9326[p.key] = p
        while (runnerPicks9326.size > MAX_RUNNER_PICKS_9326) runnerPicks9326.remove(runnerPicks9326.keys.first())
    }

    @Synchronized internal fun noteRunnerDispatch9326(mint: String, atMs: Long, identity: Long, state: String, nowMs: Long) {
        val p = runnerPicks9326["$mint|9234|$atMs|$identity"] ?: return
        if (nowMs < p.pickAtMs || state !in setOf("CALLBACK_INVOKED", "CALLBACK_THROWN", "CALLBACK_ABSENT")) return
        p.dispatch = state; p.dispatchAtMs = nowMs
    }

    /** First worker outcome for this exact dispatch, including unearned picks.
     * A late return remains visible. It cannot extend a fire or link a candidate. */
    @Synchronized internal fun noteDiscoveryPass9885(key: String, mint: String, generation: Long,
                                                     paper: Boolean, result: String, at: Long = System.currentTimeMillis()) {
        val p = runnerPicks9326[key] ?: return
        if (p.mint != mint || p.generation != generation || p.mode != (if (paper) "PAPER" else "LIVE") ||
            p.dispatch != "CALLBACK_INVOKED" || at < p.dispatchAtMs || p.firstDiscoveryPass.isNotEmpty() || result.isBlank()) return
        p.firstDiscoveryPass = "${result.take(120).replace(' ', '_')}@$at"
    }

    /** The labeler's first observation is a separate stage: no candidate version, FDG approval or fill is inferred. */
    @Synchronized internal fun noteRunnerLabeler9326(mint: String, atMs: Long, identity: Long, lane: String,
                                                    admitted: Boolean, reason: String?, nowMs: Long) {
        val p = runnerPicks9326["$mint|9234|$atMs|$identity"] ?: return
        if (nowMs - p.pickAtMs !in 0L..com.lifecyclebot.engine.truth.RunnerHunter9230.FIRE_WINDOW_MS_9230 || p.labelerAtMs > 0L) return
        p.labelerLane = lane.trim().uppercase(); p.labelerAtMs = nowMs
        p.labelerVerdict = "${if (admitted) "ADMITTED" else "REFUSED"}:${reason.orEmpty().take(512)}"
    }

    private class Episode(val lane: String, val mint: String, val version: Long, val openedMs: Long) {
        @Volatile var nativeScore: String = ""
        @Volatile var firedSetup: String = ""
        @Volatile var admission: String = ""
        @Volatile var admissionHash: String = ""
        @Volatile var fdg: String = ""
        @Volatile var stages: String = ""
        @Volatile var label: String = ""
        var labelObservedAtMs9302: Long = 0L
        @Volatile var touchedMs: Long = openedMs
        /** V5.0.8876 — the market-cell evidence kind the candidate carried at admission ("" = none), and what it reached. */
        @Volatile var evidence: String = ""
        // Primitive values already available to admission; no retained trace tree or extra I/O per decision.
        var mode9302: String = "UNKNOWN_NOT_RECORDED_BY_EPISODE"
        var admissionAtMs9302: Long = 0L
        var nativeAtMs9302: Long = 0L
        // The native source time predates assessment work. Receipt is diagnostic only, never an authority clock.
        var nativeObservedAtMs9308: Long = 0L
        var fdgAtMs9302: Long = 0L
        var ticketAtMs9302: Long = 0L
        var execAtMs9302: Long = 0L
        var closeAtMs9302: Long = 0L
        var expectedNetPct9302: Double = Double.NaN
        var costPct9302: Double = Double.NaN
        var costSizeSol9302: Double = Double.NaN
        var costMargin9302: Double = Double.NaN
        var runnerPickKey9326: String = ""
        var runnerPickConflict9326: Boolean = false
        var fdgExactCandidate9326: Boolean = false
        var fdgReason9326: String = ""
        var ticketExactCandidate9326: Boolean = false
        var execExactCandidate9326: Boolean = false
        var closeExactCandidate9326: Boolean = false
        var ticketEventId9326: String = ""
        var execEventId9326: String = ""
        var sourceContext9326: String = ""
        var scannerContext9326: String = ""
        var admissionSetup9326: String = ""
        val reached8876 = HashSet<String>()
        fun complete(): Boolean = nativeScore.isNotBlank() && admission.isNotBlank() && fdg.isNotBlank()
        fun line(): String = "${mint.take(8)}|$lane|v$version native=${nativeScore.ifBlank { "-" }} setup=${firedSetup.ifBlank { "-" }} " +
            "admission=${admission.ifBlank { "-" }}#${admissionHash.ifBlank { "-" }} fdg=${fdg.ifBlank { "-" }} stages=${stages.ifBlank { "-" }} label=${label.ifBlank { "-" }}"
    }

    private val ring = LinkedHashMap<String, Episode>()
    private val written = AtomicLong(0)

    private fun key(lane: String, mint: String, version: Long) = "${lane.uppercase()}|$mint|$version"

    private fun episode(lane: String, mint: String, version: Long, nowMs: Long): Episode? {
        if (lane.isBlank() || mint.isBlank()) return null
        val k = key(lane, mint, version)
        return ring[k] ?: Episode(lane.uppercase(), mint, version, nowMs).also {
            ring[k] = it
            while (ring.size > MAX_8535) ring.remove(ring.keys.first())
        }
    }

    /** Pure: a short stable hash of an admission trace, so two reports can prove they read the same evidence. */
    fun hash8535(trace: List<String>): String = Integer.toHexString(trace.joinToString("\u0001").hashCode())

    /** A score as a whole number, half away from zero as "%.0f" writes it; "?" when unread. */
    private fun whole9728(v: Double): String = if (!v.isFinite()) "?" else (if (v < 0.0) -Math.round(-v) else Math.round(v)).toString()

    @Synchronized fun noteNative8535(lane: String, mint: String, version: Long, rawScore: Double, scaleMax: Double, eligible: Boolean, firedSetup: String?, nowMs: Long = System.currentTimeMillis()) {
        val observedAtMs9308 = System.currentTimeMillis() // callback body entered after acquiring the episode monitor
        val e = episode(lane, mint, version, nowMs) ?: return
        e.nativeScore = "${whole9728(rawScore)}/${whole9728(scaleMax)}:${if (eligible) "Y" else "N"}"
        e.nativeAtMs9302 = nowMs
        e.nativeObservedAtMs9308 = observedAtMs9308
        if (!firedSetup.isNullOrBlank()) e.firedSetup = firedSetup
        e.touchedMs = nowMs; written.incrementAndGet()
    }

    @Synchronized fun noteAdmission8535(lane: String, mint: String, version: Long, terminal: String, reason: String, setup: String?, trace: List<String>, nowMs: Long = System.currentTimeMillis(),
                                       evidence8876: String = "", mode9302: String = "UNKNOWN_NOT_RECORDED_BY_EPISODE",
                                       expectedNetPct9302: Double = Double.NaN, costPct9302: Double = Double.NaN,
                                       costSizeSol9302: Double = Double.NaN, costMargin9302: Double = Double.NaN,
                                       hunterPick9326: com.lifecyclebot.engine.truth.RunnerHunter9230.EntryPick? = null,
                                       sourceContext9326: String = "", scannerContext9326: String = "") {
        try { com.lifecyclebot.engine.truth.PocketFunnel9125.admission9125(mint, terminal, reason) } catch (_: Throwable) {}   // V5.0.9125
        val e = episode(lane, mint, version, nowMs) ?: return
        e.admission = "$terminal:$reason"
        e.mode9302 = mode9302
        e.admissionAtMs9302 = nowMs
        e.expectedNetPct9302 = expectedNetPct9302
        e.costPct9302 = costPct9302
        e.costSizeSol9302 = costSizeSol9302
        e.costMargin9302 = costMargin9302
        e.sourceContext9326 = sourceContext9326.take(512); e.scannerContext9326 = scannerContext9326.take(128)
        e.admissionSetup9326 = setup.orEmpty()
        var capturedPickKey9326 = ""
        // Use only the pick captured by this candidate. A later active pick, same mint, or labeler verdict cannot join it.
        hunterPick9326?.takeIf { it.mint == mint && nowMs - it.atMs in 0L..com.lifecyclebot.engine.truth.RunnerHunter9230.FIRE_WINDOW_MS_9230 &&
            it.identity9326 > 0L }?.let { pick ->
            val pickKey = "$mint|9234|${pick.atMs}|${pick.identity9326}"
            val original = runnerPicks9326[pickKey]
            if (original != null && original.priceUsd.toBits() == pick.priceUsd.toBits()) {
                capturedPickKey9326 = pickKey
                if (e.runnerPickKey9326.isBlank()) e.runnerPickKey9326 = pickKey
                else if (e.runnerPickKey9326 != pickKey) e.runnerPickConflict9326 = true
            }
        }
        if (e.runnerPickKey9326.isNotBlank() && capturedPickKey9326 != e.runnerPickKey9326) e.runnerPickConflict9326 = true
        val receiptKey = key(lane, mint, version)
        val prior = retained9499[receiptKey]
        if (prior != null && prior !== e && prior.runnerPickKey9326 != capturedPickKey9326) {
            prior.runnerPickConflict9326 = true
            e.runnerPickConflict9326 = true
        }
        if (capturedPickKey9326.isNotBlank()) {
            retained9499[receiptKey] = e
            while (retained9499.size > MAX_RUNNER_PICKS_9326) retained9499.remove(retained9499.keys.first())
        }
        if (evidence8876.isNotBlank()) e.evidence = evidence8876.take(32)
        reach8876(e, "COINS")
        reach8876(e, if (terminal == "ADMIT") "ADMIT" else terminal.take(16), if (terminal == "ADMIT") null else reason)
        // V5.0.8895 — a data deferral of an evidence coin names what it waited for (the admission's own defer causes, 8700)
        if (terminal == "DEFER_DATA" && e.evidence.isNotBlank() && e.reached8876.add("DEFER_CAUSES_8895"))
            try { com.lifecyclebot.engine.truth.CandidateAdmission8136.deferCauses8700(trace).forEach { waitCause8895(e.evidence, it) } } catch (_: Throwable) {}
        // V5.0.8943 — a safety refusal of an evidence coin names the hard finding that refused it (the base pocket's 90 of 153
        // on the 13:59 capture were one undivided SAFETY_REFUSED_8136)
        if (reason == "SAFETY_REFUSED_8136" && e.evidence.isNotBlank() && e.reached8876.add("SAFETY_CAUSE_8943"))
            safetyCause8943(trace)?.let { safetyCount8943(e.evidence, it) }
        // V5.0.9081 — every safety refusal keeps the finding with its numbers (the check's inputs) for the runner ledger
        if (reason == "SAFETY_REFUSED_8136") trace.firstOrNull { it.startsWith("safety=") }?.let { noteSafety9081(mint, it.removePrefix("safety="), nowMs) }
        e.admissionHash = hash8535(trace)
        if (!setup.isNullOrBlank() && e.firedSetup.isBlank()) e.firedSetup = setup
        e.touchedMs = nowMs; written.incrementAndGet()
    }

    @Synchronized fun noteFdg8535(lane: String, mint: String, version: Long, allow: Boolean, reason: String?, nowMs: Long = System.currentTimeMillis(),
                                 exactCandidate9326: Boolean = false) {
        try { com.lifecyclebot.engine.truth.PocketFunnel9125.fdg9125(mint, allow, reason) } catch (_: Throwable) {}   // V5.0.9125
        val e = episode(lane, mint, version, nowMs) ?: return
        e.fdg = (if (allow) "ALLOW" else "BLOCK") + (reason?.takeIf { it.isNotBlank() }?.let { ":${it.take(48)}" } ?: "")
        e.fdgAtMs9302 = nowMs
        e.fdgExactCandidate9326 = exactCandidate9326
        e.fdgReason9326 = reason.orEmpty().take(512)
        if (exactCandidate9326) retained9499[key(lane, mint, version)]?.let { old ->
            if (old !== e && !old.runnerPickConflict9326 && nowMs >= old.admissionAtMs9302) {
                old.fdg = e.fdg
                old.fdgAtMs9302 = nowMs
                old.fdgExactCandidate9326 = true
                old.fdgReason9326 = e.fdgReason9326
            }
        }
        reach8876(e, if (allow) "FDG_ALLOW" else "FDG_BLOCK", if (allow) null else reason)
        e.touchedMs = nowMs; written.incrementAndGet()
    }

    @Synchronized fun noteStage8535(lane: String, mint: String, version: Long, stage: String, nowMs: Long = System.currentTimeMillis(),
                                   exactCandidate9326: Boolean = false, eventId9326: String? = null) {
        try { com.lifecyclebot.engine.truth.PocketFunnel9125.stage9125(mint, stage) } catch (_: Throwable) {}   // V5.0.9125
        val e = episode(lane, mint, version, nowMs) ?: return
        when (stage) {
            "TICKET" -> { e.ticketAtMs9302 = nowMs; e.ticketExactCandidate9326 = exactCandidate9326
                e.ticketEventId9326 = eventId9326.orEmpty().take(512) }
            "EXEC" -> { e.execAtMs9302 = nowMs; e.execExactCandidate9326 = exactCandidate9326
                e.execEventId9326 = eventId9326.orEmpty().take(512) }
            "CLOSE" -> { e.closeAtMs9302 = nowMs; e.closeExactCandidate9326 = exactCandidate9326 }
        }
        if (exactCandidate9326) retained9499[key(lane, mint, version)]?.let { old ->
            if (old !== e && !old.runnerPickConflict9326 && nowMs >= old.admissionAtMs9302) {
                if (stage == "TICKET") { old.ticketAtMs9302 = nowMs; old.ticketExactCandidate9326 = true }
                if (stage == "EXEC") { old.execAtMs9302 = nowMs; old.execExactCandidate9326 = true }
            }
        }
        if (!e.stages.split(',').contains(stage)) e.stages = if (e.stages.isBlank()) stage else e.stages + "," + stage
        if (stage in FUNNEL_STAGES_8876) reach8876(e, stage)
        e.touchedMs = nowMs; written.incrementAndGet()
    }

    @Synchronized fun noteLabel8535(lane: String, mint: String, receipt: String, nowMs: Long = System.currentTimeMillis()) {
        // the label arrives by (mint, lane) without a version: it joins the newest episode of that pair
        val e = ring.values.filter { it.lane == lane.uppercase() && it.mint == mint }.maxByOrNull { it.openedMs } ?: return
        e.label = receipt.take(48)
        e.labelObservedAtMs9302 = nowMs
        e.touchedMs = nowMs; written.incrementAndGet()
    }

    @Synchronized fun complete8535(): Int = ring.values.count { it.complete() }

    @Synchronized fun recent8535(n: Int = 6): List<String> = ring.values.sortedByDescending { it.touchedMs }.take(n).map { it.line() }

    /** Full identifiers and the admission's own numerical economics for a bounded diagnostic read. */
    internal data class DiagnosticEpisode9302(
        val mint: String, val lane: String, val version: Long, val openedMs: Long, val touchedMs: Long,
        val setup: String, val nativeScore: String, val admission: String, val admissionHash: String,
        val fdg: String, val stages: String, val label: String,
        val mode: String = "UNKNOWN_NOT_RECORDED_BY_EPISODE", val admissionAtMs: Long = 0L,
        val expectedNetPct: Double = Double.NaN, val costPct: Double = Double.NaN,
        val costSizeSol: Double = Double.NaN, val costMargin: Double = Double.NaN,
        val laterLabelObservedAtMs: Long = 0L,
        val nativeAtMs: Long = 0L, val fdgAtMs: Long = 0L, val ticketAtMs: Long = 0L,
        val execAtMs: Long = 0L, val closeAtMs: Long = 0L,
        val nativeObservedAtMs: Long = 0L,
        val runnerPickKey: String = "", val runnerPickConflict: Boolean = false,
        val fdgExactCandidate: Boolean = false, val fdgReason: String = "",
        val ticketExactCandidate: Boolean = false, val execExactCandidate: Boolean = false,
        val closeExactCandidate: Boolean = false, val ticketEventId: String = "", val execEventId: String = "",
        val evidenceKind: String = "", val sourceContext: String = "", val scannerContext: String = "",
        val admissionSetup: String = "",
    )

    private fun diagnostic9326(e: Episode) =
        DiagnosticEpisode9302(e.mint, e.lane, e.version, e.openedMs, e.touchedMs, e.firedSetup,
            e.nativeScore, e.admission, e.admissionHash, e.fdg, e.stages, e.label,
            e.mode9302, e.admissionAtMs9302, e.expectedNetPct9302, e.costPct9302, e.costSizeSol9302, e.costMargin9302,
            e.labelObservedAtMs9302, e.nativeAtMs9302, e.fdgAtMs9302, e.ticketAtMs9302,
            e.execAtMs9302, e.closeAtMs9302, e.nativeObservedAtMs9308, e.runnerPickKey9326, e.runnerPickConflict9326,
            e.fdgExactCandidate9326, e.fdgReason9326, e.ticketExactCandidate9326, e.execExactCandidate9326,
            e.closeExactCandidate9326, e.ticketEventId9326, e.execEventId9326, e.evidence, e.sourceContext9326, e.scannerContext9326,
            e.admissionSetup9326)

    @Synchronized internal fun diagnostics9302(limit: Int): List<DiagnosticEpisode9302> =
        ring.values.sortedByDescending { it.touchedMs }.take(limit.coerceIn(0, MAX_8535)).map(::diagnostic9326)

    internal data class RunnerPickDiagnostic9326(val processId: String, val mint: String, val key: String,
        val pickAtMs: Long, val priceUsd: Double, val mode: String, val generation: Long,
        val dispatch: String, val dispatchAtMs: Long, val labelerLane: String, val labelerAtMs: Long,
        val labelerVerdict: String, val candidates: List<DiagnosticEpisode9302>)

    @Synchronized internal fun runnerPickDiagnostics9326(limit: Int): List<RunnerPickDiagnostic9326> =
        runnerPicks9326.values.toList().asReversed().take(limit.coerceIn(0, MAX_RUNNER_PICKS_9326)).map { p ->
            RunnerPickDiagnostic9326(processIdentity9326, p.mint, p.key, p.pickAtMs, p.priceUsd, p.mode, p.generation,
                p.dispatch, p.dispatchAtMs, p.labelerLane, p.labelerAtMs, p.labelerVerdict,
                ring.values.filter { it.runnerPickKey9326 == p.key }.map(::diagnostic9326))
        }

    /** Existing pipeline export: full pick identity and exact retained candidate stages, bounded at eight picks. */
    internal fun runnerPickLine9326(): String = runnerPickDiagnostics9326(8).joinToString(" · ",
        prefix = "runnerPickTrace9326[scope=LATEST_8_OF_256_PICKS_EPISODES_512 process=$processIdentity9326 ", postfix = "]") { p ->
        "pick=${p.key} mode=${p.mode} generation=${p.generation} dispatch=${p.dispatch}@${p.dispatchAtMs} " +
            "labelerFirst=${p.labelerLane}:${p.labelerVerdict}@${p.labelerAtMs} candidateRows=${p.candidates.size} " +
            p.candidates.take(32).joinToString(";", "candidates{", "} omitted=${(p.candidates.size - 32).coerceAtLeast(0)}") { e ->
                "${e.lane}|v${e.version}|${e.mode}|admissionSetup=${e.admissionSetup}|admission=${e.admission}@${e.admissionAtMs}" +
                    "|pickConflict=${e.runnerPickConflict}|fdg=${if (e.fdgExactCandidate) e.fdg else "NO_EXACT_VERSION_RECEIPT"}@${e.fdgAtMs}|fdgReason=${e.fdgReason}" +
                    "|ticket=${if (e.ticketExactCandidate) e.ticketAtMs else 0L}|execCallback=${if (e.execExactCandidate) e.execAtMs else 0L}|execIsFill=false"
            }
    }

    @Synchronized fun reportLine8535(lane: String? = null): String {
        val l = lane?.trim()?.uppercase()
        val mine = ring.values.filter { l == null || it.lane == l }
        val recent = mine.sortedByDescending { it.touchedMs }.take(4).map { it.line() }
        return "episodes8535[open=${mine.size} complete=${mine.count { it.complete() }} writes=${written.get()}] " +
            recent.joinToString(" · ").ifBlank { "none" }
    }

    /**
     * V5.0.8876 §WHERE_THE_EVIDENCE_COINS_GO (plan W10) — a coin that carried market-cell evidence (a paying cell, the launch
     * sniper, a proven pattern, the agreement pocket, the LLM's band, ...) is counted at every step it reaches, once per
     * candidate episode: COINS, the admission's terminal (ADMIT / REFUSE / DEFER_DATA ...), FDG_ALLOW / FDG_BLOCK, then the
     * chain's TICKET / EXEC / CLOSE; a refusal's or a block's reason is counted beside it. The report then names where those
     * coins stop instead of anyone guessing. Counted, never acted on.
     */
    private val FUNNEL_STAGES_8876 = setOf("OWNER", "INTENT", "TICKET", "EXEC", "CLOSE")
    private const val MAX_REASONS_8876 = 48
    private class Funnel8876 { val steps = LinkedHashMap<String, Long>(); val why = HashMap<String, Long>(); val wait8895 = HashMap<String, Long>()
        val safety8943 = HashMap<String, Long>() }

    /**
     * Pure (V5.0.8943): the hard safety finding an admission trace names ("safety=HARD_BLOCK:LP only 0% locked — ..."), its
     * numbers folded to N so one rule counts as one ("HARD_BLOCK:LP only N% locked"); null when the trace names none.
     */
    internal fun safetyCause8943(trace: List<String>): String? =
        trace.firstOrNull { it.startsWith("safety=") }?.removePrefix("safety=")?.replace(com.lifecyclebot.engine.Rx9764.of("\\d+"), "N")?.take(44)?.trim()?.ifBlank { null }

    /** V5.0.8943 — under this object's lock: one safety refusal's finding for an evidence coin of [kind]. */
    private fun safetyCount8943(kind: String, cause: String) {
        val f = funnels8876.getOrPut(kind) { Funnel8876() }
        if (f.safety8943.size < MAX_REASONS_8876 || f.safety8943.containsKey(cause)) f.safety8943[cause] = (f.safety8943[cause] ?: 0L) + 1L
    }

    /** V5.0.8895 — under this object's lock: one data-deferral cause of an evidence coin of [kind]. */
    private fun waitCause8895(kind: String, cause: String) {
        val f = funnels8876.getOrPut(kind) { Funnel8876() }
        val k = cause.take(48)
        if (f.wait8895.size < MAX_REASONS_8876 || f.wait8895.containsKey(k)) f.wait8895[k] = (f.wait8895[k] ?: 0L) + 1L
    }
    private val funnels8876 = LinkedHashMap<String, Funnel8876>()

    /** Called under this object's lock: [e] reached [step] (and why, for a refusal or block). Counted once per episode. */
    private fun reach8876(e: Episode, step: String, why: String? = null) {
        val kind = e.evidence
        if (kind.isBlank() || !e.reached8876.add(step)) return
        val f = funnels8876.getOrPut(kind) { Funnel8876() }
        f.steps[step] = (f.steps[step] ?: 0L) + 1L
        if (!why.isNullOrBlank()) {
            val k = "$step:${why.take(40)}"
            if (f.why.size < MAX_REASONS_8876 || f.why.containsKey(k)) f.why[k] = (f.why[k] ?: 0L) + 1L
        }
    }

    /** The brief: per evidence kind, candidate episodes reaching each step and their recorded refusals / blocks. */
    @Synchronized fun funnelLine8876(): String {
        val order = listOf("COINS", "ADMIT", "REFUSE", "DEFER_DATA", "FDG_ALLOW", "FDG_BLOCK", "OWNER", "INTENT", "TICKET", "EXEC", "CLOSE")
        val body = funnels8876.entries.sortedByDescending { it.value.steps["COINS"] ?: 0L }.joinToString(" ") { (kind, f) ->
            val steps = (order.filter { it in f.steps } + f.steps.keys.filter { it !in order }).joinToString(" ") { "$it=${f.steps[it]}" }
            val why = f.why.entries.sortedByDescending { it.value }.take(4).joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" }
            // V5.0.8895 — what its data deferrals waited for (price, move, cost, a buy-door proof, an entry wait ...)
            val wait = f.wait8895.entries.sortedByDescending { it.value }.take(5).joinToString(",") { "${it.key}=${it.value}" }
            // V5.0.8943 — and which hard safety finding its safety refusals were
            val safety = f.safety8943.entries.sortedByDescending { it.value }.take(5).joinToString(",") { "${it.key}=${it.value}" }
            // V5.0.9008 — the final gate's own blocks, apart from the admission's refusals that crowd the top four
            val fdg = f.why.entries.filter { it.key.startsWith("FDG_BLOCK:") }.sortedByDescending { it.value }.take(8)
                .joinToString(",") { "${it.key.removePrefix("FDG_BLOCK:")}=${it.value}" }
            "$kind{$steps why{$why}${if (wait.isBlank()) "" else " wait{$wait}"}${if (safety.isBlank()) "" else " safety8943{$safety}"}" +
                "${if (fdg.isBlank()) "" else " fdg9008{$fdg}"}}"
        }.ifBlank { "-" }
        return "evidenceFunnel8876[$body rule=candidate episodes carrying market-cell evidence, once per recorded step; COINS is the legacy episode key, not unique mints; FDG_ALLOW does not establish a sealed order or fill]"
    }

    /** V5.0.9074 — TradePath9074: every evidence kind's steps summed, and the commonest refusals / blocks across them. */
    @Synchronized fun totals9074(): Pair<Map<String, Long>, List<Pair<String, Long>>> {
        val steps = HashMap<String, Long>(); val why = HashMap<String, Long>()
        for (f in funnels8876.values) {
            for ((k, v) in f.steps) steps[k] = (steps[k] ?: 0L) + v
            for ((k, v) in f.why) why[k] = (why[k] ?: 0L) + v
        }
        return steps to why.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    // ── V5.0.9081 §EVERY_ADMITTED_COIN_SAYS_WHERE_IT_STOPPED — the 15:03 report: evidence coins 512 -> admitted 138 -> final
    //    gate allowed 3 -> bought 1, and the runner ledger's 35 safety refusals read one undivided SAFETY_REFUSED_8136. Each
    //    coin admitted and not bought now names the step it stopped at (its latest episode, settled a minute): no final-gate
    //    read, the gate's block and its reason, or which of owner / intent / ticket / execution never came. And every safety
    //    refusal keeps its finding with the check's own numbers, so a runner it refused is exported with them. ──
    private val safety9081 = LinkedHashMap<String, Pair<String, Long>>()

    /** Under this object's lock: [mint]'s latest safety finding (its inputs as the check wrote them). */
    private fun noteSafety9081(mint: String, finding: String, nowMs: Long) {
        safety9081.remove(mint); safety9081[mint] = finding.take(160) to nowMs
        while (safety9081.size > 5_000) safety9081.remove(safety9081.keys.first())
    }

    /** RunnerCapture8017: the safety finding that refused [mint], with its inputs, or null. */
    @Synchronized fun safetyFinding9081(mint: String): String? = safety9081[mint]?.first

    /** Pure: where an admitted episode stopped ([fdg], the chain [stages] it reached); null when it was bought. */
    internal fun stop9081(fdg: String, stages: Collection<String>): String? = when {
        "EXEC" in stages || "CLOSE" in stages -> null
        fdg.isBlank() -> "NO_FINAL_GATE_READ"
        fdg.startsWith("BLOCK") -> "FDG_BLOCK:" + fdg.removePrefix("BLOCK").removePrefix(":").substringBefore(':').take(40)
        "TICKET" in stages -> "TICKET_NOT_EXECUTED"
        "INTENT" in stages -> "INTENT_NO_TICKET"
        "OWNER" in stages -> "OWNER_NO_INTENT"
        else -> "FDG_ALLOW_NO_OWNER"
    }

    /** Latest admitted episode per mint, settled [settleMs], lacking an EXEC/CLOSE receipt; not canonical unbought inventory. */
    @Synchronized fun stops9081(nowMs: Long, settleMs: Long = 60_000L): Map<String, Int> {
        val latest = HashMap<String, Episode>()
        for (e in ring.values) if (e.admission.startsWith("ADMIT")) {
            val cur = latest[e.mint]
            if (cur == null || e.touchedMs > cur.touchedMs) latest[e.mint] = e
        }
        val out = HashMap<String, Int>()
        for (e in latest.values) {
            if (nowMs - e.touchedMs < settleMs) continue
            val why = stop9081(e.fdg, e.stages.split(',').filter { it.isNotBlank() } + e.reached8876) ?: continue
            out[why] = (out[why] ?: 0) + 1
        }
        return out
    }

    @Synchronized fun clearForTest8535() { ring.clear(); written.set(0); funnels8876.clear(); safety9081.clear(); runnerPicks9326.clear(); retained9499.clear() }
}
