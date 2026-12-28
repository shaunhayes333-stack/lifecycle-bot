package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8144 §EVERY_MISSED_RUNNER_CARRIES_ITS_DECISION_TRACE.
 *
 * 5.0.8142 detected four 4x+ runners (+1,315%, +1,070%, +918%, +591%) and captured none, and the runner report
 * (RunnerCapture8017) could say only the last refusal label. Whether each miss was a correct refusal on what the bot
 * knew at the time, or a refusal the bot's own evidence contradicted, cannot be measured in the repo — the labels live
 * on the device. This is the tooling that measures it there:
 *
 *  (a) Recorder. While the bot judges a mint it keeps a compact early record (first native read of every lane in
 *      scope, birth evidence and liquidity at that read, the setup it would trade as, the first admission and FDG
 *      verdicts, the sniper hand-off state, and the first executable window — priced, with depth and route evidence,
 *      and the round trip charged there, measured or modelled). When the forward labeler reports a mint passing the
 *      4x runner bar, that record is frozen into a [Trace8144], listed on the runner-capture status line and written to
 *      an exportable JSONL file ([FILE_8144] in the app's files dir).
 *  (b) Replay. [classify8144] is pure: given a trace it says whether the miss was CORRECT_AT_DECISION (hard safety, a
 *      real refusal on a real reading, a proven negative edge, no qualified lane), WRONGLY_REFUSED (the decision-time
 *      evidence contradicts the refusing gate: a known birth refused as hydrating, an unread pool refused as low, a
 *      hand-off nobody evaluated while a lane qualified, a generic prior over a qualified specialist, an admitted buy
 *      that never executed), DATA_GAP (the defer was right on missing data; the data path failed), NOT_EVALUATED, or
 *      CAPTURED — always naming the refusing gate.
 * Nothing here changes a decision; it records and classifies.
 */
object AdmissionRunnerTrace8144 {

    enum class Miss8144 { CAPTURED, CORRECT_AT_DECISION, WRONGLY_REFUSED, DATA_GAP, NOT_EVALUATED }

    data class Verdict8144(val miss: Miss8144, val gate: String)

    /** One runner's compact decision trace. Times epoch ms (0 = not observed); "" = not observed; NaN = unknown. */
    data class Trace8144(
        val mint: String,
        val symbol: String,
        val lane: String,
        val peakPct: Double,
        val detectedAtMs: Long,
        val firstSeenMs: Long,
        val source: String,
        /** Birth at the first decision: KNOWN / PROVEN_OLDER_THAN / UNKNOWN, its source, and the (min) age then. */
        val birthKind: String,
        val birthSource: String,
        val birthAgeMs: Long,
        /** Liquidity read at the first decision; 0 = unread. */
        val liquidityUsd: Double,
        val nativeAtMs: Long,
        /** "LANE:Y|N:score:reason" per lane in scope at the first native read; a reason keeps the number it read (GateRead9577). */
        val natives: String,
        /** Lanes natively qualified at the first read (comma separated). */
        val qualified: String,
        val setup: String,
        val admission: String,
        val fdgLane: String,
        val fdgVerdict: String,
        val handoff: String,
        val refusedBy: String,
        val downstream: String,
        val markPx: Double,
        val windowAtMs: Long,
        val windowCostPct: Double,
        val windowCostMeasured: Boolean,
        /** Route evidence at the window: CURVE (live pump curve key) / POOL (real pool address) / "" none observed. */
        val route: String,
        val held: Boolean,
        /** V5.0.8153 — the LAST binding refusal (live edge gate or FDG) as the gate itself named it; "" = last verdict admitted. */
        val binding: String = "",
        /** V5.0.8153 — the decision-time evidence at that refusal: lane, liquidity read, strategy identity / tier, move basis. */
        val bindingEvidence: String = "",
        /** V5.0.8153 — the strategy identity CandidateAdmission8136 last decided, with its evidence basis. */
        val identity: String = "",
        /** V5.0.8331 — decision-time evidence at the first executable window: exit depth (USD, NaN = unread), the expected
         * net move after the window's round trip (pct, NaN = none), and whether hard safety had passed there. */
        val exitDepthUsd: Double = Double.NaN,
        val expectedNetPct: Double = Double.NaN,
        val hardSafetyPassed: Boolean = false,
        /** V5.0.9114 / 9577 — the hard safety finding that refused this coin at admission; "" = none. A holder finding carries
         * the shares read at that moment, their source and age (GateRead9577.safety9577). Kept on the persisted trace so a
         * runner refused before an app restart still names its finding and its numbers. */
        val safety9114: String = "",
        /** V5.0.9577 — the coin's own inputs at the first lane read: price with the age of its write, liquidity, market cap
         * and route, each `unread` when the token state never held one. "" = a trace written before 9577. */
        val read9577: String = "",
        /** V5.0.9773 — the facts the last data wait named ("LANE:fact,fact"), from the admission decision's own missing list; "" = none. */
        val waitedFor9773: String = "",
        val setupLane9479: String = "",
        val windowLane9479: String = "",
        val priceWriteMs9479: Long = 0L,
        val heardMs9479: Long = 0L,
        val decisionMs9479: Long = 0L,
        // Paired observation on the same markPx basis. Detection time is not a peak timestamp.
        val peakObservedMs9487: Long = 0L,
        // Forward label only. Not the native, gate, position or cash record.
        val labelMs9498: Long = 0L,
        val labelAdmit9498: Boolean? = null,
        val labelSetup9498: String = "",
        val labelBasisMs9498: Long = 0L,
    )

    // ── (b) replay: pure ──

    private val SAFETY_8144 = listOf("RUG", "FREEZE", "HONEYPOT", "MINT_AUTH", "HARD_BLOCK", "SAFETY", "TOXIC", "BLACKLIST",
        "SELLAB", "SCAM", "HOSTILE")
    private val PROVEN_NEGATIVE_8144 = listOf("SETUP_RECORD_LOSING", "PROVEN_LOSING", "TACTIC_RECORD_LOSING", "TIMING_ADVERSE",
        "EXECUTION_ECONOMICS", "NET_EDGE", "LOSING")
    private val GENERIC_PRIOR_8144 = listOf("GENERIC_SCORE_FLOOR", "SCORE_FLOOR", "NO_SUPPORTED_EDGE", "LOW_CONFIDENCE")

    private fun has8144(s: String, keys: List<String>): String? = keys.firstOrNull { s.uppercase().contains(it) }

    /**
     * Pure: the gate that stopped the runner — the binding refusal recorded at decision time (V5.0.8153), else the labeler's
     * refusal, else the FDG refusal, else the admission refusal.
     */
    internal fun refusingGate8144(t: Trace8144): String = when {
        t.binding.isNotBlank() -> t.binding
        t.refusedBy.isNotBlank() -> t.refusedBy
        t.fdgVerdict.isNotBlank() && !t.fdgVerdict.startsWith("ALLOW") -> t.fdgVerdict
        t.admission.isNotBlank() && !t.admission.startsWith("ADMIT") -> t.admission
        else -> ""
    }

    /** Pure: was this miss right on what the bot knew at decision time, and which gate decided it. */
    fun classify8144(t: Trace8144): Verdict8144 {
        if (t.held) return Verdict8144(Miss8144.CAPTURED, "")
        val gate = refusingGate8144(t)
        val all = listOf(gate, t.fdgVerdict, t.admission, t.downstream).joinToString(" ")
        has8144(all, SAFETY_8144)?.let { return Verdict8144(Miss8144.CORRECT_AT_DECISION, "SAFETY:$it") }
        if (t.nativeAtMs <= 0L && t.fdgVerdict.isBlank() && t.admission.isBlank() && gate.isBlank()) {
            return Verdict8144(Miss8144.NOT_EVALUATED, "NEVER_EVALUATED")
        }
        val g = gate.uppercase()
        val qualified = t.qualified.isNotBlank()
        if (g.contains("HANDOFF") || g.contains("TOO_OLD")) {
            if (!t.handoff.startsWith(AdmissionHandoff8144.State8144.ARRIVED_EVALUATED.name)) {
                return if (qualified) Verdict8144(Miss8144.WRONGLY_REFUSED, "HANDOFF_NOT_EVALUATED:${t.handoff.ifBlank { "NONE" }.take(60)}")
                else Verdict8144(Miss8144.CORRECT_AT_DECISION, "HANDOFF_NO_QUALIFIED_RECEIVER:$gate")
            }
            // Arrived: the receiver's own verdict is the refusing gate; judge that instead (an FDG allow is an admit).
            val receiverVerdict = t.handoff.substringAfter(':').substringAfter(':').ifBlank { "RECEIVER_REFUSED" }
            return if (receiverVerdict.startsWith("FDG_ALLOW")) classify8144(t.copy(refusedBy = "", fdgVerdict = "ALLOW", admission = "", handoff = "", binding = ""))
            else classify8144(t.copy(refusedBy = receiverVerdict, handoff = "", binding = ""))
        }
        if (g.contains("BIRTH") || g.contains("AGE_UNKNOWN")) {
            return if (t.birthKind == AdmissionBirth8144.Kind8144.KNOWN.name) Verdict8144(Miss8144.WRONGLY_REFUSED, "BIRTH_KNOWN_BUT_REFUSED:$gate")
            else Verdict8144(Miss8144.DATA_GAP, "BIRTH_UNKNOWN:$gate")
        }
        if (g.contains("LIQ")) {
            return when {
                g.contains("UNHYDRATED") || g.contains("DEFER") || g.contains("UNKNOWN") -> Verdict8144(Miss8144.DATA_GAP, "LIQUIDITY_UNREAD:$gate")
                !(t.liquidityUsd > 0.0) || evidence8153(t, "liq") == "UNKNOWN" -> Verdict8144(Miss8144.WRONGLY_REFUSED, "LIQ_UNREAD_REFUSED_AS_LOW:$gate")
                else -> Verdict8144(Miss8144.CORRECT_AT_DECISION, "LIQ_REAL_BELOW_FLOOR:$gate")
            }
        }
        if (g.contains("DATA_INCOMPLETE") || g.startsWith("DEFER")) return Verdict8144(Miss8144.DATA_GAP, "DATA_INCOMPLETE:$gate")
        // V5.0.8153 — "too slow" judged on a sparse range (two candles of a fresh launch) was not a measurement of the move.
        if (g.contains("COIN_TOO_SLOW") && evidence8153(t, "move").startsWith("RANGE_SPARSE")) {
            return Verdict8144(Miss8144.WRONGLY_REFUSED, "TOO_SLOW_ON_SPARSE_RANGE:$gate")
        }
        has8144(g, PROVEN_NEGATIVE_8144)?.let { return Verdict8144(Miss8144.CORRECT_AT_DECISION, "PROVEN_NEGATIVE:$gate") }
        has8144(g, GENERIC_PRIOR_8144)?.let {
            return if (qualified) Verdict8144(Miss8144.WRONGLY_REFUSED, "GENERIC_PRIOR_OVER_QUALIFIED:$gate")
            else Verdict8144(Miss8144.CORRECT_AT_DECISION, "GENERIC_PRIOR_NO_QUALIFIED_LANE:$gate")
        }
        if (gate.isBlank()) {
            RunnerProof9498.missing(t.admission, t.fdgVerdict, t.downstream)?.let {
                return Verdict8144(Miss8144.DATA_GAP, it)
            }
            val d = t.downstream.uppercase()
            return when {
                d.contains("CAPITAL") || d.contains("BALANCE") -> Verdict8144(Miss8144.CORRECT_AT_DECISION, "ADMITTED>NO_CAPITAL:${t.downstream}")
                t.downstream.isNotBlank() -> Verdict8144(Miss8144.WRONGLY_REFUSED, "ADMITTED>${t.downstream}")
                else -> Verdict8144(Miss8144.WRONGLY_REFUSED, "ADMITTED>NO_BUY_ATTEMPT")
            }
        }
        // V5.0.8153 — a thin cell refused while the coin's own strategy was evidenced on its own record (StrategyWatch8153).
        if (g.contains("WATCH_FIRST") && g.contains("THIN_CELL") && StrategyRank8153.evidenced8153(
                StrategyRank8153.Tier8153.values().firstOrNull { it.name == evidence8153(t, "tier") })) {
            return Verdict8144(Miss8144.WRONGLY_REFUSED, "WATCH_FIRST_OVER_SPECIFIC_EVIDENCE:$gate")
        }
        if (g.contains("NOT_PRIMARY") || g.contains("SHADOW")) {
            return if (qualified) Verdict8144(Miss8144.WRONGLY_REFUSED, "ELECTION_SHADOWED:$gate")
            else Verdict8144(Miss8144.CORRECT_AT_DECISION, "SHADOW_NO_QUALIFIED_LANE:$gate")
        }
        return if (qualified) Verdict8144(Miss8144.WRONGLY_REFUSED, "QUALIFIED_LANE_STOPPED:$gate")
        else Verdict8144(Miss8144.CORRECT_AT_DECISION, "NO_LANE_QUALIFIED:$gate")
    }

    /** Pure (V5.0.8153): one "key=value" field of a trace's binding evidence ("" when absent). */
    internal fun evidence8153(t: Trace8144, key: String): String =
        t.bindingEvidence.split(' ').firstOrNull { it.startsWith("$key=") }?.substringAfter('=').orEmpty()

    /** Pure (V5.0.8153): the binding evidence line from its parts (space separated key=value, no spaces in values). */
    fun evidenceLine8153(lane: String, liquidityUsd: Double, identity: String, tier: String, move: String): String =
        listOf("lane=" + lane.ifBlank { "-" },
            "liq=" + (if (StrategyMove8153.liquidityRead8153(liquidityUsd) == "KNOWN") "%.0f".format(liquidityUsd) else "UNKNOWN"),
            "setup=" + identity.ifBlank { "-" }, "tier=" + tier.ifBlank { "-" }, "move=" + move.ifBlank { "-" })
            .joinToString(" ") { it.replace(' ', '_') }

    /** Pure: one summary line over classified traces — counts per class and per refusing gate stem. */
    fun summary8144(traces: List<Trace8144>): String {
        if (traces.isEmpty()) return "runners=0"
        val v = traces.map { classify8144(it) }
        val by = Miss8144.values().joinToString(" ") { m -> "${if (m == Miss8144.CAPTURED) "held_entry" else m.name.lowercase()}=${v.count { it.miss == m }}" }
        // V5.0.8428 — a "qualified lane stopped" / "election shadowed" miss names the gate that stopped it (8422: wrongBy
        // {QUALIFIED_LANE_STOPPED=65} said nothing about WHICH door; the gate stem is the actionable part).
        val wrong = v.filter { it.miss == Miss8144.WRONGLY_REFUSED }.groupingBy { wrongKey8428(it.gate) }.eachCount()
            .entries.sortedByDescending { it.value }.joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" }
        return "runners=${traces.size} $by wrongBy{$wrong} ${RunnerFunnel8535.line8535(traces)}"   // V5.0.8535 §P1-12
    }

    /** Pure (V5.0.8428): the wrongBy key of a verdict gate — the stem, plus the stopping gate for a stopped qualified lane. */
    fun wrongKey8428(gate: String): String {
        val stem = gate.substringBefore(':')
        if (stem != "QUALIFIED_LANE_STOPPED" && stem != "ELECTION_SHADOWED") return stem
        val door = gate.substringAfter(':', "").substringBefore(':').substringBefore('@').substringBefore(' ').take(64)   // 8428 CI: a 55-char door was cut at 48
        return if (door.isBlank()) stem else "$stem:$door"
    }

    // ── JSONL export / import (the device file is the replay input) ──

    fun toJson8144(t: Trace8144): JSONObject = JSONObject()
        .put("mint", t.mint).put("symbol", t.symbol).put("lane", t.lane).put("peakPct", fin8144(t.peakPct))
        .put("detectedAtMs", t.detectedAtMs).put("firstSeenMs", t.firstSeenMs).put("source", t.source)
        .put("birthKind", t.birthKind).put("birthSource", t.birthSource).put("birthAgeMs", t.birthAgeMs)
        .put("liquidityUsd", fin8144(t.liquidityUsd)).put("nativeAtMs", t.nativeAtMs).put("natives", t.natives)
        .put("qualified", t.qualified).put("setup", t.setup).put("admission", t.admission).put("fdgLane", t.fdgLane)
        .put("fdgVerdict", t.fdgVerdict).put("handoff", t.handoff).put("refusedBy", t.refusedBy).put("downstream", t.downstream)
        .put("markPx", fin8144(t.markPx)).put("windowAtMs", t.windowAtMs).put("windowCostPct", fin8144(t.windowCostPct))
        .put("windowCostMeasured", t.windowCostMeasured) // historical lane flag, retained for old readers
        .put("windowCostMeasuredScope", "LANE_DEFAULT_TICKET_HISTORY")
        .put("windowMintCostReceipt", JSONObject.NULL)
        .put("route", t.route).put("held", t.held)
        .put("binding", t.binding).put("bindingEvidence", t.bindingEvidence).put("identity", t.identity)
        .put("exitDepthUsd", fin8144(t.exitDepthUsd)).put("expectedNetPct", fin8144(t.expectedNetPct)).put("hardSafetyPassed", t.hardSafetyPassed)  // V5.0.8331
        .put("safety9114", t.safety9114)  // V5.0.9114
        .put("read9577", t.read9577)  // V5.0.9577
        .put("waitedFor9773", t.waitedFor9773)  // V5.0.9773
        .put("peakObservedMs9487", t.peakObservedMs9487)
        .put("labelMs9498", t.labelMs9498).put("labelAdmit9498", t.labelAdmit9498 ?: JSONObject.NULL)
        .put("labelSetup9498", t.labelSetup9498).put("labelBasisMs9498", t.labelBasisMs9498)
        .put("setupLane9479", t.setupLane9479).put("windowLane9479", t.windowLane9479)
        .put("priceWriteMs9479", t.priceWriteMs9479).put("heardMs9479", t.heardMs9479).put("decisionMs9479", t.decisionMs9479)

    private fun fin8144(v: Double): Any = if (v.isFinite()) v else JSONObject.NULL

    internal fun fromJson8144(o: JSONObject): Trace8144 = Trace8144(
        mint = o.optString("mint", ""), symbol = o.optString("symbol", ""), lane = o.optString("lane", ""),
        peakPct = o.optDouble("peakPct", Double.NaN), detectedAtMs = o.optLong("detectedAtMs", 0L),
        firstSeenMs = o.optLong("firstSeenMs", 0L), source = o.optString("source", ""),
        birthKind = o.optString("birthKind", ""), birthSource = o.optString("birthSource", ""), birthAgeMs = o.optLong("birthAgeMs", 0L),
        liquidityUsd = o.optDouble("liquidityUsd", 0.0), nativeAtMs = o.optLong("nativeAtMs", 0L), natives = o.optString("natives", ""),
        qualified = o.optString("qualified", ""), setup = o.optString("setup", ""), admission = o.optString("admission", ""),
        fdgLane = o.optString("fdgLane", ""), fdgVerdict = o.optString("fdgVerdict", ""), handoff = o.optString("handoff", ""),
        refusedBy = o.optString("refusedBy", ""), downstream = o.optString("downstream", ""), markPx = o.optDouble("markPx", Double.NaN),
        windowAtMs = o.optLong("windowAtMs", 0L), windowCostPct = o.optDouble("windowCostPct", Double.NaN),
        windowCostMeasured = o.optBoolean("windowCostMeasured", false), route = o.optString("route", ""), held = o.optBoolean("held", false),
        binding = o.optString("binding", ""), bindingEvidence = o.optString("bindingEvidence", ""), identity = o.optString("identity", ""),
        exitDepthUsd = o.optDouble("exitDepthUsd", Double.NaN), expectedNetPct = o.optDouble("expectedNetPct", Double.NaN),
        hardSafetyPassed = o.optBoolean("hardSafetyPassed", false),  // V5.0.8331
        safety9114 = o.optString("safety9114", ""),  // V5.0.9114
        read9577 = o.optString("read9577", ""),  // V5.0.9577
        waitedFor9773 = o.optString("waitedFor9773", ""),  // V5.0.9773
        setupLane9479 = o.optString("setupLane9479", ""), windowLane9479 = o.optString("windowLane9479", ""),
        priceWriteMs9479 = o.optLong("priceWriteMs9479", 0L), heardMs9479 = o.optLong("heardMs9479", 0L),
        decisionMs9479 = o.optLong("decisionMs9479", 0L),
        peakObservedMs9487 = o.optLong("peakObservedMs9487", 0L),
        labelMs9498 = o.optLong("labelMs9498", 0L), labelAdmit9498 = o.opt("labelAdmit9498") as? Boolean,
        labelSetup9498 = o.optString("labelSetup9498", ""), labelBasisMs9498 = o.optLong("labelBasisMs9498", 0L),
    )

    /** Pure: an exported JSONL file's traces (malformed lines skipped). */
    fun parseJsonl8144(text: String): List<Trace8144> = text.lineSequence().map { it.trim() }.filter { it.startsWith("{") }
        .mapNotNull { line -> try {
                    fromJson8144(JSONObject(line)).takeIf {
                        it.mint.isNotBlank() && it.detectedAtMs > 0L && it.peakPct.isFinite()
                    }
                } catch (_: Throwable) { null } }.toList()

    // ── (a) recorder: runtime ──

    internal const val FILE_8144 = "admission_runner_traces_8144.jsonl"
    private const val MAX_EARLY_8144 = 4_000
    private const val MAX_TRACES_8144 = 200

    // Research only. First admission, first FDG and latest binding are different
    // observations. Never let a slow evidence lookup label a later gate.
    internal class GateWitness {
        class Read(val lane: String, val verdict: String, val gate: String, val evidence: String)
        private var firstLane = ""
        private var firstVerdict = ""
        private var currentGate = ""
        private var currentEvidence = ""
        private var epoch = 0L

        @Synchronized fun first(lane: String, allow: Boolean, reason: String?) {
            if (firstVerdict.isNotBlank()) return
            firstLane = lane
            firstVerdict = if (allow) "ALLOW" else "REFUSED:${reason.orEmpty().take(60)}"
        }

        @Synchronized fun begin(gate: String?): Long {
            currentGate = if (gate.isNullOrBlank()) "" else gate.take(90)
            currentEvidence = ""
            return ++epoch
        }

        @Synchronized fun complete(ticket: Long, evidence: String) {
            if (epoch == ticket && currentGate.isNotEmpty()) currentEvidence = evidence
        }

        @Synchronized fun snapshot() = Read(firstLane, firstVerdict, currentGate, currentEvidence)
    }

    private class Early8144(val firstAtMs: Long) {
        @Volatile var nativeAtMs = 0L
        @Volatile var setupLane9479 = ""
        @Volatile var windowLane9479 = ""
        @Volatile var priceWriteMs9479 = 0L
        var writingNative9479 = false
        var writingWindow9479 = false
        @Volatile var natives = ""
        @Volatile var qualified = ""
        @Volatile var birthKind = ""
        @Volatile var birthSource = ""
        @Volatile var birthAgeMs = 0L
        @Volatile var liquidityUsd = 0.0
        @Volatile var setup = ""
        @Volatile var admission = ""
        val gates = GateWitness()
        @Volatile var handoff = ""
        @Volatile var windowAtMs = 0L
        @Volatile var windowCostPct = Double.NaN
        @Volatile var windowCostMeasured = false
        @Volatile var route = ""
        @Volatile var identity = ""
        // V5.0.8331 — decision-time evidence at the window (RunnerTraceReclass8331 reads these).
        @Volatile var exitDepthUsd = Double.NaN
        @Volatile var expectedNetPct = Double.NaN
        @Volatile var hardSafetyPassed = false
        @Volatile var safety9114 = ""   // V5.0.9114 — the latest admission safety finding
        @Volatile var read9577 = ""     // V5.0.9577 — the coin's own inputs at the first lane read
        @Volatile var waitedFor9773 = "" // V5.0.9773 — what the last data wait named (lane and facts)
    }

    private val early = ConcurrentHashMap<String, Early8144>()
    private val traces = ConcurrentHashMap<String, Trace8144>()

    private fun earlyFor8144(mint: String, nowMs: Long): Early8144? {
        if (mint.isBlank()) return null
        early[mint]?.let { return it }
        if (early.size >= MAX_EARLY_8144) {
            try { early.entries.sortedBy { it.value.firstAtMs }.take(MAX_EARLY_8144 / 10).forEach { early.remove(it.key) } } catch (_: Throwable) {}
        }
        return early.getOrPut(mint) { Early8144(nowMs) }
    }

    private fun tokenOf8144(mint: String): com.lifecyclebot.data.TokenState? =
        try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null }

    /** V5.0.9577 — the route evidence of [ts] now: a live (not graduated) pump.fun curve key, and a real pool address. */
    private fun routeOf9577(ts: com.lifecyclebot.data.TokenState): Pair<Boolean, Boolean> {
        val m = ts.mint
        val graduated = (try { ts.tokenMap.migratedOrGraduated } catch (_: Throwable) { false }) ||
            (try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(m) } catch (_: Throwable) { false })
        val curve = !graduated && (try { com.lifecyclebot.network.PumpCurveKeys7269.keyFor(m) != null } catch (_: Throwable) { false })
        val pool = try {
            ts.tokenMap.pairAddress.ifBlank { ts.tokenMap.poolAddress }.let { it.isNotBlank() && !it.contains("MINT_ROUTE", ignoreCase = true) }
        } catch (_: Throwable) { false }
        return curve to pool
    }

    internal fun capture9645(ts: com.lifecyclebot.data.TokenState, atMs: Long, price: Double, write: Long, bp: Double?, change: Double?): NativeRead9645 {
        val depth = ts.lastLiquidityUsd
        val cap = ts.lastMcap
        val (curve, pool) = routeOf9577(ts)
        val mode = if (FdgGate8365.shadowOnly8393()) "SHADOW" else com.lifecyclebot.engine.RuntimeModeAuthority.authority().name
        val depthFact = TokenFacts.fact(ts, TokenFacts.Field.LIQUIDITY_USD)
        val capFact = TokenFacts.fact(ts, TokenFacts.Field.MCAP_USD)
        val earlyUntil = if (mode == "LIVE" && price.isFinite() && price > 0.0 &&
            capFact != null && capFact.value == cap && capFact.observedAtMs in 1L..atMs &&
            depthFact != null && depthFact.observedAtMs in 1L..atMs && depthFact.value == depth && bp != null && change != null &&
            bp == ts.lastBuyPressurePct && change == ts.lastPriceChange5m && write == ts.lastPriceUpdate && price == ts.lastPrice)
            com.lifecyclebot.engine.OfferWake9499.priorityUntil(atMs, cap, depth, bp, change, write,
                ts.buyPressureObservedAtMs8084, ts.priceChangeObservedAtMs8084, minOf(depthFact.observedAtMs, capFact.observedAtMs))
        else 0L
        return NativeRead9645(ts.mint, atMs, mode, com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(ts.mint),
            price, write, depth, cap, curve, pool, CurveReserves7951.readingAtMs8173(ts.mint),
            earlyUntil, com.lifecyclebot.engine.BotRuntimeController.currentGeneration())
    }

    private fun coreRead9645(original: Map<String, com.lifecyclebot.engine.SpecialistBrainBridge7542.Opinion>): String {
        val core = original["CORE"] ?: return "notAsked"
        val voters = original.values.filter { it.authoritative && it.eligible && it.lane != "CORE" }
            .sortedByDescending { com.lifecyclebot.engine.NativeCandidateValues8527.coreRank8651(it) }
        fun rank(i: Int) = voters.getOrNull(i)?.let { com.lifecyclebot.engine.NativeCandidateValues8527.coreRank8651(it) } ?: Double.NaN
        val vote = NativeRead9645.ensembleReason(voters.size, rank(0), rank(1))
        val seats = voters.take(4).joinToString(",") { "${it.lane}=${it.rawScore8535}/${it.scaleMax8535}@${it.confidence}" }
        return "$vote($seats) native=${core.eligible}/${core.score}/${core.confidence}"
    }

    /** V5.0.9577 — the coin's own price, liquidity, market cap and route as the token state held them at the first lane read. */
    private fun firstRead9577(ts: com.lifecyclebot.data.TokenState?, atMs: Long): String {
        if (ts == null) return "token state absent"
        val (curve, pool) = routeOf9577(ts)
        return GateRead9577.inputs9577(ts.lastPrice, ts.lastPriceUpdate, ts.lastLiquidityUsd, ts.lastMcap, curve, pool, atMs)
    }

    /** V5.0.9577 — [finding] with the holder shares the safety check held for [mint] at this moment. */
    private fun safetyRead9577(mint: String, finding: String): String {
        if (!GateRead9577.holderFinding9577(finding)) return GateRead9577.safety9577(finding, Double.NaN, "", -1L, Double.NaN)
        val s = try { tokenOf8144(mint)?.safety } catch (_: Throwable) { null }
        val now = System.currentTimeMillis()
        val seen = s?.topHolderObservedAtMs8522 ?: 0L
        // V5.0.9731 (R033) — the door judges the freshest dated reading (holderProof8960), not only the safety report's: L76y8W
        // (HOPE, +623 %) was refused on a share this row then printed as unread. The row now names what the door read.
        if (!((s?.topHolderPct ?: Double.NaN) >= 0.0)) try {
            tokenOf8144(mint)?.let { ts -> com.lifecyclebot.engine.PreTradeHardGate.holderProof8960(ts, ts.safety, now).adversePct }
                ?.takeIf { it.isFinite() && it > 0.0 }?.let { door ->
                    return GateRead9577.safety9577(finding, door, "BUY_DOOR_9731", -1L, com.lifecyclebot.engine.PreTradeHardGate.singleHolderPct9019(mint))
                }
        } catch (_: Throwable) {}
        return GateRead9577.safety9577(finding, s?.topHolderPct ?: Double.NaN, s?.topHolderSource8522.orEmpty(),
            if (seen in 1L..now) now - seen else -1L,
            try { com.lifecyclebot.engine.PreTradeHardGate.singleHolderPct9019(mint) } catch (_: Throwable) { Double.NaN })
    }

    /** AdmissionHandoff8144.onNativeSnapshot8144: every lane's native read; the first read is the decision-time record. */
    fun noteNative8144(mint: String, atMs: Long, reads: Collection<AdmissionHandoff8144.LaneRead8144>,
                       observation: NativeRead9645? = null,
                       original: Map<String, com.lifecyclebot.engine.SpecialistBrainBridge7542.Opinion> = emptyMap()) {
        val frozen = observation?.takeIf { it.matches(mint, atMs) }
        if (reads.isNotEmpty()) EpisodeTrace8395.preSafe8395(mint, EpisodeTrace8395.Stage.NATIVE_SCOPE, "READ",
            reads.joinToString(",") { "${it.lane}:${if (it.eligible) "Y" else "N"}" })
        val e = earlyFor8144(mint, atMs) ?: return
        if (reads.isEmpty() || (e.nativeAtMs != 0L && e.windowAtMs != 0L)) return
        val ts = tokenOf8144(mint)
        val first9479 = synchronized(e) {
            if (e.writingNative9479) return
            (e.nativeAtMs == 0L).also { if (it) e.writingNative9479 = true }
        }
        if (first9479) try {
            e.natives = GateRead9577.natives9577(reads)   // V5.0.9577 — each reason keeps the number it read
            if (frozen != null) {
                e.read9577 = GateRead9577.inputs9577(frozen.price, frozen.written, frozen.liquidity, frozen.cap,
                    frozen.curve, frozen.pool, atMs) + " book=${frozen.mode} v=${frozen.version} reserveAgeMs=${frozen.reserveAgeMs() ?: "?"}" +
                    " core=${coreRead9645(original)}"
                e.liquidityUsd = frozen.liquidity.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            } else {
                e.read9577 = firstRead9577(ts, atMs) + " source=UNBOUND_DIAGNOSTIC"
            }
            val lane = readOwner9479(reads)
            e.setupLane9479 = lane
            val trigger = reads.firstOrNull { it.lane == lane }
            e.setup = NativeRead9645.firedAt(trigger?.firedSetup, trigger?.signalAt ?: 0L, atMs)
            e.qualified = reads.filter { it.eligible && it.lane.uppercase() != "CORE" }.joinToString(",") { it.lane }
            if (ts != null) {
                val canon = try { CanonicalTokenBirthTime7440.resolve(mint, atMs) } catch (_: Throwable) { null }
                if (canon != null) {
                    e.birthKind = AdmissionBirth8144.Kind8144.KNOWN.name; e.birthSource = canon.source.name
                    e.birthAgeMs = (atMs - canon.birthMs).coerceAtLeast(0L)
                } else {
                    val r = AdmissionBirth8144.readFor8144(ts, atMs)
                    e.birthKind = r.kind.name; e.birthSource = r.source; e.birthAgeMs = r.minAgeMs
                }
            }
            e.nativeAtMs = atMs
        } finally { synchronized(e) { e.writingNative9479 = false } }
        if (e.windowAtMs == 0L && ts != null && atMs >= e.nativeAtMs) {
            synchronized(e) {
                if (e.writingWindow9479 || e.windowAtMs != 0L) return
                e.writingWindow9479 = true
            }
            try { noteWindow8144(e, ts, reads, atMs, frozen) }
            finally { synchronized(e) { e.writingWindow9479 = false } }
        }
    }

    internal fun readOwner9479(reads: Collection<AdmissionHandoff8144.LaneRead8144>): String {
        val first = reads.firstOrNull() ?: return ""
        return (reads.firstOrNull { it.eligible && !it.lane.equals("CORE", true) }
            ?: reads.firstOrNull { it.eligible } ?: first).lane
    }

    /** The first executable window: a price, observed depth and route evidence, with the round trip charged there. */
    private fun noteWindow8144(e: Early8144, ts: com.lifecyclebot.data.TokenState, reads: Collection<AdmissionHandoff8144.LaneRead8144>, atMs: Long, frozen: NativeRead9645?) {
        // V5.0.8153 — a live pump curve is depth and route evidence of its own: an unread pool figure does not hide its window.
        val mark9479 = ts.lastPrice
        val written9479 = ts.lastPriceUpdate
        if (!mark9479.isFinite() || mark9479 <= 0.0) return
        val (curve, pool) = routeOf9577(ts)   // V5.0.9577 — one route read for the window and the first-read line
        val route = when { curve -> "CURVE"; pool -> "POOL"; else -> return }
        if (route != "CURVE" && !(ts.lastLiquidityUsd > 0.0)) return
        val lane = readOwner9479(reads)
        if (lane.isBlank()) return
        e.windowLane9479 = lane
        e.route = route
        e.windowCostPct = try { NetEdge8030.entryCostPct8136(ts, lane) } catch (_: Throwable) { Double.NaN }
        e.windowCostMeasured = try { CostLedger7962.measuredCostPct7962(lane, NetEdge8030.DEFAULT_TICKET_SOL) != null } catch (_: Throwable) { false }
        // V5.0.8331 — the evidence a WRONG_REFUSAL verdict needs at the window: exit depth (the curve's own SOL for a curve
        // coin), the expected net move after that round trip, and hard safety at that moment.
        e.exitDepthUsd = try { LiquidityTruth8037.hydrate8037(ts).takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN } catch (_: Throwable) { Double.NaN }
        e.expectedNetPct = try {
            val cost = e.windowCostPct
            // Do not spend an economics pass applying another lane's setup or a later quote
            // to this earlier native read. Route, depth, cost and the clock remain visible.
            if (frozen?.sameWindow(mark9479, written9479, ts.lastLiquidityUsd, curve, pool) != true ||
                e.nativeAtMs != atMs || e.setupLane9479 != lane || !RunnerWindow9479.fresh(written9479, atMs) ||
                e.setup.isBlank()) Double.NaN
            else if (cost.isFinite()) NetEdge8030.expectedGrossFor8153(ts, lane, e.setup.ifBlank { null }, cost) - cost else Double.NaN
        } catch (_: Throwable) { Double.NaN }
        e.hardSafetyPassed = try { ts.safety.tier != com.lifecyclebot.engine.SafetyTier.HARD_BLOCK } catch (_: Throwable) { false }
        if (ts.lastPriceUpdate == written9479 && ts.lastPrice == mark9479) e.priceWriteMs9479 = written9479
        else { e.priceWriteMs9479 = 0L; e.expectedNetPct = Double.NaN }
        e.windowAtMs = atMs // publish after the evidence fields
    }

    /** CandidateAdmission8136.assess8136: the first terminal admission (a later one replaces only a data deferral). */
    fun noteAdmission8144(mint: String, lane: String, terminal: String, reason: String, finding9114: String = "",
                          missing9773: List<String> = emptyList()) {
        EpisodeTrace8395.latestSafe8395(mint, lane, EpisodeTrace8395.Stage.ADMISSION, terminal, reason)
        val e = earlyFor8144(mint, System.currentTimeMillis()) ?: return
        // V5.0.9114 — a safety refusal's finding rides the persisted trace (the 17:08 report: 10 of 10 refused runners
        //    printed "finding not kept" — the in-memory finding did not survive the OOM restart 25 min earlier)
        // V5.0.9577 — a holder finding keeps the shares the check read, their source and age (the 16:29 report, 5.0.9546:
        //    33 runner rows named the holder check and none kept a percentage; the in-memory record had not survived a restart)
        if (finding9114.isNotBlank() && reason == "SAFETY_REFUSED_8136") e.safety9114 = safetyRead9577(mint, finding9114)
        // V5.0.9773 — G7zPcj (+663 %, 28 Dec): the row said DATA_INCOMPLETE_DEFER_8136 and never which fact it waited for.
        if (terminal == CandidateAdmission8136.Terminal8136.DEFER_DATA.name) e.waitedFor9773 = waitedFor9773(lane, reason, missing9773)
        if (e.admission.isBlank() || e.admission.startsWith(CandidateAdmission8136.Terminal8136.DEFER_DATA.name)) {
            e.admission = "$terminal:$reason@$lane".take(90)
        }
    }

    /** Pure (V5.0.9773): a data wait's record — lane, the wait's own name and every fact it named; "unnamed" when it named none. */
    internal fun waitedFor9773(lane: String, reason: String, missing: List<String>): String =
        "${lane.trim().uppercase().ifBlank { "-" }}:${reason.trim().ifBlank { "-" }}:" +
            missing.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(",").ifBlank { "unnamed" }.take(160)

    /** AdmissionHandoff8144.onFdgVerdict8144: the first FinalDecisionGate verdict for this mint. */
    fun noteFdg8144(mint: String, lane: String, allow: Boolean, reason: String?, atMs: Long) {
        try { LaunchEdge9275.noteDownstream9436(mint, if (allow) "FDG_ALLOW" else "FDG", reason, atMs) } catch (_: Throwable) {}   // V5.0.9436
        EpisodeTrace8395.latestSafe8395(mint, lane, EpisodeTrace8395.Stage.FDG, if (allow) "ALLOW" else "REFUSE", reason.orEmpty())
        val e = earlyFor8144(mint, atMs) ?: return
        e.gates.first(lane, allow, reason)
        // V5.0.8153 — the FDG verdict is the last word of a cycle: it is the binding gate (or clears it on an allow).
        noteBindingOf8153(e, tokenOf8144(mint), lane, if (allow) null else reason.orEmpty().ifBlank { "FDG_REFUSED" }, atMs)
    }

    /** V5.0.8153 — LiveEdgeGate7877.observeTail7996: the live edge gate's verdict for [ts] (null [gate] = admitted). */
    fun noteBinding8153(ts: com.lifecyclebot.data.TokenState, lane: String, gate: String?, atMs: Long) {
        if (gate != null) try { LaunchEdge9275.noteDownstream9436(ts.mint, "GATE", gate, atMs) } catch (_: Throwable) {}   // V5.0.9436
        val e = earlyFor8144(ts.mint, atMs) ?: return
        noteBindingOf8153(e, ts, lane, gate, atMs)
    }

    private fun noteBindingOf8153(e: Early8144, ts: com.lifecyclebot.data.TokenState?, lane: String, gate: String?, atMs: Long) {
        val ticket = e.gates.begin(gate)
        if (gate.isNullOrBlank()) return
        val evidence = if (ts == null) "lane=${lane.ifBlank { "-" }}" else evidenceLine8153(
            lane, ts.lastLiquidityUsd, StrategyIdentity8153.basisFor8153(ts.mint, CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }, atMs,
                if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) "PAPER" else "LIVE",
                com.lifecyclebot.engine.LaneExecutionCoordinator.candidateVersionFor(ts.mint)),
            (try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedTier8153(ts, lane, atMs)?.name } catch (_: Throwable) { null }).orEmpty(),
            NetEdge8030.moveBasis8153(ts.mint),
        ).take(240)
        e.gates.complete(ticket, evidence)
    }

    /** V5.0.8153 — CandidateAdmission8136: the strategy identity it decided for [mint] and the evidence it rests on. */
    fun noteIdentity8153(mint: String, setup: String?, basis: String) {
        val e = earlyFor8144(mint, System.currentTimeMillis()) ?: return
        e.identity = "${setup ?: "-"}(${basis.take(60)})"
    }

    /** AdmissionHandoff8144: the sniper hand-off's latest state. */
    fun noteHandoff8144(mint: String, state: String) {
        EpisodeTrace8395.preSafe8395(mint, EpisodeTrace8395.Stage.RECEIVER, "HANDOFF", state)
        val e = earlyFor8144(mint, System.currentTimeMillis()) ?: return
        e.handoff = state.take(90)
    }

    // ── V5.0.8169 §A_RUNNER_RECORD_SURVIVES_A_RESTART ──
    // 5.0.8168 (9 min uptime): "NO_RUNNER_TRACES_CAPTURED" and runners(4x+,24h)=0. The traces were written to [FILE_8144]
    // but never read back, and the 24-hour runner list (RunnerCapture8017) lived only in memory, so every restart (the
    // owner's logs are minutes of uptime) erased the runners — caught and missed alike — and the first new capture
    // rewrote the file with only itself. The file is now restored once, before anything reads or rewrites it, and the
    // runner list is rebuilt from it; a frozen decision-time record is never overwritten by a later one.
    private val checkpoint9498 = RunnerCheckpoint9498()
    private val peakWrite9498 = PeakFlush9498()
    private val peakScope9498 = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
    @Volatile private var restoreDone9498 = false
    @Volatile private var restored8169 = 0

    /** Pure: the traces worth restoring from an exported file — real mints, plausible detection times, newest per mint. */
    fun restorable8169(list: List<Trace8144>, nowMs: Long, max: Int = MAX_TRACES_8144): List<Trace8144> =
        list.filter { it.mint.isNotBlank() && it.detectedAtMs > 0L && it.detectedAtMs <= nowMs + 60_000L }
            .sortedByDescending { it.detectedAtMs }.distinctBy { it.mint }.take(max)

    /** Once per process, as soon as the app context exists: the exported traces back into memory and the runner list. */
    internal fun restore8169(nowMs: Long = System.currentTimeMillis()) {
        if (restoreDone9498) return
        val ctx = try { com.lifecyclebot.AATEApp.appContextOrNull() } catch (_: Throwable) { null } ?: return
        try {
            checkpoint9498.restore(File(ctx.filesDir, FILE_8144), { line ->
                try {
                    fromJson8144(JSONObject(line)).takeIf {
                        it.mint.isNotBlank() && it.detectedAtMs > 0L && it.peakPct.isFinite()
                    }
                } catch (_: Exception) { null }
            }) { recovered ->
                val list = restorable8169(recovered, nowMs)
                var n = 0
                for (t in list) if (traces.putIfAbsent(t.mint, t) == null) n++
                restored8169 = n
                RunnerCapture8017.restore8169(list, nowMs)
                if (n > 0) try { PipelineHealthCollector.labelInc("RUNNER_TRACE_RESTORED_8169") } catch (_: Throwable) {}
            }
            restoreDone9498 = true
        } catch (_: Exception) {
            try { PipelineHealthCollector.labelInc("RUNNER_RESTORE_FAILED_9498") } catch (_: Throwable) {}
        }
    }

    /** Capture the latest immutable row only for the same detection. No substitute from a re-entry. */
    internal fun trace9498(mint: String, detected: Long, lane: String): Trace8144? = traces[mint]?.takeIf {
        detected > 0L && it.detectedAtMs == detected && it.lane == lane
    }

    /** RunnerCapture8017: [mint] passed the 4x runner bar — freeze its decision trace and export it. */
    fun capture8144(mint: String, symbol: String, lane: String, startPx: Double, peakPct: Double, refusedBy: String,
                    downstream: String?, held: Boolean, nowMs: Long = System.currentTimeMillis()) {
        restore8169(nowMs)  // V5.0.8169 — before the export below rewrites the file
        if (mint.isBlank()) return
        val prior = traces[mint]
        if (prior != null && nowMs - prior.detectedAtMs <= 86_400_000L) return
        val e = early[mint]
        val gates = e?.gates?.snapshot()
        val ts = tokenOf8144(mint)
        val hand = AdmissionHandoff8144.handoffOf8144(mint, nowMs)
        val first9479 = HeardClock9075.timing9087(mint)?.takeIf {
            it.size == 2 && it[0] > 0L && it[0] <= it[1] && it[1] <= nowMs
        }
        val t = Trace8144(
            mint = mint, symbol = symbol, lane = lane, peakPct = peakPct, detectedAtMs = nowMs,
            firstSeenMs = HeardClock9075.firstSeen9783(ts?.source.orEmpty(), ts?.addedToWatchlistAt ?: 0L, first9479?.get(0) ?: 0L, ts?.lastPriceSource.orEmpty()),
            source = ts?.source.orEmpty(),
            birthKind = e?.birthKind.orEmpty().ifBlank { AdmissionBirth8144.Kind8144.UNKNOWN.name }, birthSource = e?.birthSource.orEmpty(),
            birthAgeMs = e?.birthAgeMs ?: 0L, liquidityUsd = e?.liquidityUsd ?: 0.0, nativeAtMs = e?.nativeAtMs ?: 0L,
            natives = e?.natives.orEmpty(), qualified = e?.qualified.orEmpty(), setup = e?.setup.orEmpty(),
            admission = e?.admission.orEmpty(), fdgLane = gates?.lane.orEmpty(), fdgVerdict = gates?.verdict.orEmpty(),
            handoff = hand?.let { "${it.state.name}:${it.receiver ?: it.named ?: "-"}:${it.verdict.take(50)}" } ?: e?.handoff.orEmpty(),
            refusedBy = refusedBy, downstream = downstream.orEmpty(), markPx = startPx,
            windowAtMs = e?.windowAtMs ?: 0L, windowCostPct = e?.windowCostPct ?: Double.NaN,
            windowCostMeasured = e?.windowCostMeasured ?: false, route = e?.route.orEmpty(), held = held,
            binding = gates?.gate.orEmpty(), bindingEvidence = gates?.evidence.orEmpty(), identity = e?.identity.orEmpty(),
            exitDepthUsd = e?.exitDepthUsd ?: Double.NaN, expectedNetPct = e?.expectedNetPct ?: Double.NaN,
            hardSafetyPassed = e?.hardSafetyPassed ?: false,  // V5.0.8331
            safety9114 = e?.safety9114.orEmpty(),  // V5.0.9114
            read9577 = e?.read9577.orEmpty(),  // V5.0.9577
            waitedFor9773 = e?.waitedFor9773.orEmpty(),  // V5.0.9773
            setupLane9479 = e?.setupLane9479.orEmpty(), windowLane9479 = e?.windowLane9479.orEmpty(),
            priceWriteMs9479 = e?.priceWriteMs9479 ?: 0L,
            heardMs9479 = first9479?.get(0) ?: 0L, decisionMs9479 = first9479?.get(1) ?: 0L,
        )
        if (prior == null && traces.size >= MAX_TRACES_8144) traces.entries.minByOrNull { it.value.detectedAtMs }?.key?.let { traces.remove(it) }
        val captured = RunnerCapture8017.withObservedPeak9487(t)
        if (prior == null) {
            if (traces.putIfAbsent(mint, captured) != null) return
        } else if (!traces.replace(mint, prior, captured)) return
        try { PipelineHealthCollector.labelInc("RUNNER_TRACE_8144_${classify8144(t).miss.name}") } catch (_: Throwable) {}
        export8144()
    }

    internal fun refine9498(t: Trace8144, refusedBy: String, downstream: String?, held: Boolean): Trace8144 =
        if (t.refusedBy == refusedBy && t.downstream == downstream.orEmpty() && (!held || t.held)) t
        else t.copy(refusedBy = refusedBy, downstream = downstream.orEmpty(), held = t.held || held)

    /** RunnerCapture8017: a later label named a better refusal, a downstream stop, or the bot now holds it. */
    fun update8144(run: RunnerCapture8017.Run, downstream: String?) {
        val mint = run.mint
        restore8169()  // V5.0.8169
        while (true) {
            val t = trace9498(mint, run.atMs, run.lane) ?: return
            val base = refine9498(t, run.refusedBy, downstream, run.held)
            // Check a later peak before short-circuiting an unchanged decision.
            val next = RunnerCapture8017.withObservedPeak9487(base, run)
            if (next === t) return
            if (!traces.replace(mint, t, next)) continue
            if (base === t) schedulePeak9498() else export8144()
            return
        }
    }

    /** Many consecutive highs are one pending flush. A change during I/O requests the next flush. */
    private fun schedulePeak9498() {
        if (!peakWrite9498.request()) return
        peakScope9498.launch {
            do {
                kotlinx.coroutines.delay(2_000L)
                peakWrite9498.starting()
                export8144()
            } while (peakWrite9498.again())
        }
    }

    /** The traces held now, newest first. */
    internal fun traces8144(): List<Trace8144> {
        restore8169()  // V5.0.8169 — the report reads the restored record too
        return traces.values.sortedByDescending { it.detectedAtMs }
    }

    /** Rewrites the exportable JSONL file (one trace per line) and returns it, or null when the app context is absent. */
    internal fun export8144(): File? = try {
        val ctx = com.lifecyclebot.AATEApp.appContextOrNull()
        if (ctx == null) null else {
            val f = File(ctx.filesDir, FILE_8144)
            restore8169()
            checkpoint9498.write(f, { traces.values.sortedByDescending { it.detectedAtMs } }) {
                checkNotNull(toJson8144(it).toString())
            }
        }
    } catch (_: Throwable) { null }

    fun statusLine8144(): String {
        val list = traces8144()
        val rows = list.take(6).joinToString(" · ") { t ->
            val v = classify8144(t)
            "${t.symbol.take(10)} observedPeak=+${t.peakPct.toInt()}% ${if (v.miss == Miss8144.CAPTURED) "HELD_ENTRY" else v.miss.name}${if (v.gate.isNotBlank()) "(${v.gate.take(48)})" else ""}"
        }
        return "trace8144[${summary8144(list)} ${RunnerTraceReclass8331.summary8331(list)} file=$FILE_8144 restored8169=$restored8169 ${checkpoint9498.status()} pendingPeak9498=${peakWrite9498.active}]${if (rows.isNotBlank()) " | $rows" else ""} | " +  // V5.0.8331
            "${AdmissionHandoff8144.statusLine8144()} | ${AdmissionBirth8144.statusLine8144()}"
    }
}
