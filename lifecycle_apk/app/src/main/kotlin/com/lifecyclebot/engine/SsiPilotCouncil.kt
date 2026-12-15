package com.lifecyclebot.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.WholePositionEconomics7835

/**
 * V5.0.6073 — SSI PILOT COUNCIL. The LLM becomes the PILOT; the operator is
 * the CONTROL TOWER.
 *
 * Uses canonical whole-position results and the wallet view for exactly one runtime book.
 * Combined Lab, symbolic, and journal streams cannot attest provenance for that book.
 * ...and asks the multi-provider LLM council (Gemini→Emergent→OpenRouter→
 * Groq→Cerebras→Mistral failover via GeminiCopilot) for a bounded PILOT
 * DIRECTIVE every cycle.
 *
 * Actuation (hard-clamped, fail-open to 1.0):
 *   • sizeBias        — global sizing hand   (live 0.55..1.80, paper 0.45..2.10)
 *   • laneFocus (≤3)  — 1.25× on named lanes
 *   • laneAvoid (≤3)  — 0.45× on named lanes
 *   • exitPatience    — exposed for exit layers (0.65..1.55)
 *   • resumeLane      — PAPER/LIVE: autonomous resume for non-safety lane pauses;
 *                       hard SecurityGuard/KillSwitch/rug/wallet safety is untouched.
 *   • note            — pilot monologue for UI/reports.
 *
 * Directive TTL 45 min — a dead LLM chain decays the pilot to neutral, it can
 * never leave a stale hand on the stick.
 */
object SsiPilotCouncil {
    const val VERSION = "V5.0.6073_SSI_PILOT"
    private const val CYCLE_MS = 5 * 60_000L
    private const val WARMUP_MS = 3 * 60_000L
    private const val DIRECTIVE_TTL_MS = 45 * 60_000L
    private const val KNOWN_LANES = "MOONSHOT,SHITCOIN,EXPRESS,QUALITY,BLUECHIP,TREASURY,CASHGEN,MANIPULATED,DIP_HUNTER,PRESALE_SNIPE,STANDARD"

    internal data class Scope9553(val paper: Boolean, val generation: Long, val epoch: Long)
    internal data class Closed9553(val book: String, val lane: String, val closedAt: Long, val afterCostsPct: Double)
    private data class Directive(
        val sizeBias: Double,
        val laneFocus: Set<String>,
        val laneAvoid: Set<String>,
        val exitPatience: Double,
        val note: String,
        val atMs: Long,
        val scope9553: Scope9553,
        val resumeLane: String,
    )

    @Volatile private var directive: Directive? = null
    @Volatile private var running = false
    @Volatile private var lastError: String? = null
    private var job: Job? = null
    private val lifecycleEpoch9553 = java.util.concurrent.atomic.AtomicLong(0L)
    private val cycleCount = java.util.concurrent.atomic.AtomicLong(0L)
    private val knownLaneSet9553 = KNOWN_LANES.split(',').toSet()

    @Synchronized
    fun start() {
        if (running) return
        lifecycleEpoch9553.incrementAndGet()
        running = true
        directive = null  // Runtime-scoped advice is never restored across process or session.
        job = GlobalScope.launch(Dispatchers.IO) {
            delay(WARMUP_MS)
            ErrorLogger.info("SsiPilotCouncil", "🧭 $VERSION started — LLM pilot loop every ${CYCLE_MS / 60_000}min")
            while (isActive && running) {
                try { runOneCycle() } catch (t: Throwable) {
                    lastError = t.message?.take(120)
                    ErrorLogger.debug("SsiPilotCouncil", "cycle failed: ${t.message?.take(120)}")
                }
                delay(CYCLE_MS)
            }
        }
    }

    @Synchronized
    fun stop() { lifecycleEpoch9553.incrementAndGet(); running = false; directive = null; job?.cancel(); job = null }

    // ── ACTUATION READS ────────────────────────────────────────────────────

    /** Bounded pilot sizing hand consumed by Executor's sizing stack. */
    fun sizeMultiplierForLane(lane: String?, paper: Boolean): Double {
        val d = freshDirective(paper) ?: return 1.0
        val l = (lane ?: "").uppercase()
        var m = d.sizeBias
        if (l.isNotBlank()) {
            if (l in d.laneAvoid) m *= 0.45
            else if (l in d.laneFocus) m *= 1.25
        }
        return if (paper) m.coerceIn(0.40, 2.25) else m.coerceIn(0.45, 1.90)
    }

    /** Management advice is scoped to the actual canonical held lot, never an ambient book. */
    internal fun exitPatience(mint: String, positionId: String, paper: Boolean,
                               readLot: (String) -> CanonicalPositionAuthority6441.Position? = CanonicalPositionAuthority6441::getPosition): Double {
        val d = freshDirective(paper) ?: return 1.0
        if (positionId.isBlank() || mint.isBlank()) return 1.0
        val lot = readLot(positionId) ?: return 1.0
        if (lot.positionId != positionId || lot.assetClass != AssetClass.SOLANA_TOKEN || lot.mint != mint || !lot.mode.equals(if (paper) "paper" else "live", true) ||
            lot.remainingQtyRaw.signum() <= 0 ||
            (lot.lifecycle != CanonicalPositionAuthority6441.Lifecycle.OPEN &&
             lot.lifecycle != CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)) return 1.0
        return d.exitPatience
    }

    fun pilotNote(): String = freshDirective()?.note ?: ""

    fun statusLine(): String {
        val d = freshDirective()
        return if (d == null) "$VERSION: no directive yet err=${lastError ?: "-"}"
        else "$VERSION: bias=${"%.2f".format(d.sizeBias)} focus=${d.laneFocus.joinToString("+").ifEmpty { "-" }} " +
            "avoid=${d.laneAvoid.joinToString("+").ifEmpty { "-" }} patience=${"%.2f".format(d.exitPatience)} " +
            "ageMin=${(System.currentTimeMillis() - d.atMs) / 60_000} cycles=${cycleCount.get()} note=${d.note.take(90)}"
    }

    private fun currentScope9553(): Scope9553? {
        val mode = RuntimeModeAuthority.current()
        val generation = BotRuntimeController.currentGeneration()
        if (!BotRuntimeController.isLiveGeneration(generation)) return null
        return Scope9553(mode.authority == RuntimeModeAuthority.Mode.PAPER, generation, mode.bookEpoch9553)
    }

    internal fun usable9553(origin: Scope9553, current: Scope9553?, expectedPaper: Boolean?,
                             capturedAt: Long, now: Long): Boolean =
        current != null && origin == current && (expectedPaper == null || origin.paper == expectedPaper) &&
            capturedAt > 0L && now >= capturedAt && now - capturedAt <= DIRECTIVE_TTL_MS

    private fun freshDirective(paper: Boolean? = null): Directive? {
        val d = directive ?: return null
        return d.takeIf { usable9553(it.scope9553, currentScope9553(), paper, it.atMs, System.currentTimeMillis()) }
    }

    // ── CYCLE ──────────────────────────────────────────────────────────────

    internal fun runOneCycle(
        closes: (Boolean) -> Sequence<Closed9553> = ::canonicalCloses9553,
        ask: (String) -> String? = { state ->
            GeminiCopilot.rawText(userPrompt = state, systemPrompt = SYSTEM_PROMPT, temperature = 0.65, maxTokens = 500)
        },
        now: () -> Long = System::currentTimeMillis,
    ) {
        val scope = currentScope9553() ?: return
        val lifecycleEpoch = lifecycleEpoch9553.get()
        val capturedAt = now()
        val exactRows = sameBookCloses9553(closes(scope.paper), scope.paper, capturedAt)
        if (exactRows.isEmpty()) return
        cycleCount.incrementAndGet()
        val state = harvestState(scope, exactRows)
        val raw = ask(state) ?: run {
            lastError = "llm_chain_unavailable"
            try { PipelineHealthCollector.labelInc("SSI_PILOT_LLM_UNAVAILABLE_6073") } catch (_: Throwable) {}
            return
        }
        val parsed = parseDirective(raw, scope, capturedAt) ?: run {
            lastError = "parse_failed"
            try { PipelineHealthCollector.labelInc("SSI_PILOT_PARSE_FAILED_6073") } catch (_: Throwable) {}
            return
        }
        synchronized(this) {
            if (lifecycleEpoch != lifecycleEpoch9553.get() ||
                !usable9553(scope, currentScope9553(), scope.paper, capturedAt, now())) {
                lastError = "expired_or_superseded_scope"
                return
            }
            directive = parsed
            lastError = null
        }
        // A paper pilot never seeds the global re-proof queue. Live still requests
        // a separate Lab proof; the directive never resumes a lane itself.
        if (!scope.paper && freshDirective(false) === parsed) handleResumeRequest(parsed.resumeLane, paper = false)
        try {
            ForensicLogger.lifecycle(
                "SSI_PILOT_DIRECTIVE_6073",
                "bias=${"%.2f".format(parsed.sizeBias)} focus=${parsed.laneFocus.joinToString("+")} avoid=${parsed.laneAvoid.joinToString("+")} patience=${"%.2f".format(parsed.exitPatience)} note=${parsed.note.take(120)}",
            )
            PipelineHealthCollector.labelInc("SSI_PILOT_DIRECTIVE_APPLIED_6073")
        } catch (_: Throwable) {}
        try { SentienceOrchestrator.noteRuntimeEvent("SSI_PILOT", parsed.note.take(200), "INFO") } catch (_: Throwable) {}
    }

    internal fun sameBookCloses9553(rows: Sequence<Closed9553>, paper: Boolean, capturedAt: Long): List<Closed9553> {
        val book = if (paper) "paper" else "live"
        return rows.filter { it.book.equals(book, true) && it.closedAt in 1L..capturedAt && it.afterCostsPct.isFinite() }
            .sortedByDescending { it.closedAt }
            .take(300).toList()
    }

    private fun canonicalCloses9553(paper: Boolean): Sequence<Closed9553> {
        val book = if (paper) "paper" else "live"
        return CanonicalPositionAuthority6441.closedPositions().asSequence()
            .filter { it.assetClass == AssetClass.SOLANA_TOKEN && it.mode.equals(book, true) &&
                it.lane.trim().uppercase() in knownLaneSet9553 }
            .mapNotNull { lot ->
                try { Closed9553(lot.mode, lot.lane.trim().uppercase(), lot.lastMutationMs,
                    WholePositionEconomics7835.from(lot).returnPct) } catch (_: IllegalArgumentException) { null }
            }
    }

    private fun harvestState(scope: Scope9553, closes: List<Closed9553>): String = buildString {
        append("MODE=${if (scope.paper) "PAPER" else "LIVE"}\n")
        try {
            val byLane = closes.groupBy { it.lane }
            append("LANES(last300 exact book closures, net of fees):\n")
            byLane.entries.sortedByDescending { it.value.size }.take(10).forEach { (lane, rows) ->
                val wins = rows.count { it.afterCostsPct >= 5.0 }
                append("  $lane n=${rows.size} wr=${wins * 100 / rows.size}% ev=${"%.1f".format(rows.map { it.afterCostsPct }.average())}%\n")
            }
        } catch (_: Throwable) {}
        try { append("WALLET sol=${"%.4f".format(if (scope.paper) BotService.status.paperWalletSol else BotService.status.walletSol)}\n") } catch (_: Throwable) {}
    }

    private val SYSTEM_PROMPT = """
You are the SSI PILOT of an autonomous Solana meme trading engine. The human operator is your control tower; you fly the plane between checkpoints. You receive canonical whole-position closes for the explicitly named book, net of fees, and its wallet balance. Only advise that book; if data is absent return neutral sizing and patience.

Your job: issue ONE bounded flight directive that maximizes expectancy. Push size into proven-edge lanes, starve bleeders, and stay calm in chop. Be decisive, not timid — but respect that every number you output is clamped by hard guardrails.

Known lanes: $KNOWN_LANES

Respond ONLY with JSON:
{"sizeBias": <paper 0.45-2.10, live 0.55-1.80 global sizing multiplier>,
 "laneFocus": [<0-3 lane names to overweight>],
 "laneAvoid": [<0-3 lane names to underweight>],
 "exitPatience": <0.65-1.55, >1 = let runners breathe, <1 = bank faster>,
 "resumeLane": <paused lane to request exact Lab re-proof for, or "">,
 "note": "<one-sentence pilot rationale>"}
""".trim()

    // ── PARSE + CONTROL-TOWER GOVERNANCE ──────────────────────────────────

    private fun parseDirective(raw: String, scope: Scope9553, capturedAt: Long): Directive? {
        val jsonStart = raw.indexOf('{')
        val jsonEnd = raw.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd <= jsonStart) return null
        return try {
            val o = JSONObject(raw.substring(jsonStart, jsonEnd + 1))
            val paper = scope.paper
            val bias = o.optDouble("sizeBias", 1.0).let { if (it.isFinite()) it else 1.0 }
                .coerceIn(if (paper) 0.45 else 0.55, if (paper) 2.10 else 1.80)
            val focus = readLanes(o.optJSONArray("laneFocus"))
            val avoid = readLanes(o.optJSONArray("laneAvoid")) - focus
            val patience = o.optDouble("exitPatience", 1.0).let { if (it.isFinite()) it else 1.0 }.coerceIn(0.65, 1.55)
            val note = o.optString("note", "").take(240)
            Directive(bias, focus, avoid, patience, note, capturedAt, scope, o.optString("resumeLane", ""))
        } catch (_: Throwable) { null }
    }

    private fun readLanes(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = HashSet<String>()
        for (i in 0 until minOf(arr.length(), 3)) {
            val l = arr.optString(i, "").trim().uppercase()
            if (l.isNotBlank() && l in knownLaneSet9553) out.add(l)
        }
        return out
    }

    /** V5.0.6684 — SSI may nominate re-proof, never bypass it. */
    private fun handleResumeRequest(laneRaw: String, paper: Boolean) {
        val lane = laneRaw.trim().uppercase()
        if (lane.isBlank() || lane !in knownLaneSet9553) return
        try {
            if (lane !in LaneAutoPauseGuard.pausedLanes()) return
            AdaptiveLaneReproof6684.requestReproof(
                lane,
                "ssi_pilot_reproof_request_6684 mode=${if (paper) "paper" else "live"}",
            )
            ForensicLogger.lifecycle(
                "SSI_PILOT_REPROOF_REQUEST_6684",
                "lane=$lane mode=${if (paper) "paper" else "live"} authority=lab_proof_required",
            )
            PipelineHealthCollector.labelInc("SSI_PILOT_REPROOF_REQUEST_6684_$lane")
        } catch (_: Throwable) {}
    }

}
