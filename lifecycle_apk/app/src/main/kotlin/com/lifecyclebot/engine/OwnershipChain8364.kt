package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8364 — ONE CANDIDATE, ONE CHAIN: QUALIFIED -> (evaluated) -> FDG verdict -> OWNER_SELECTED -> BUY_INTENT -> TICKET.
 *
 * 5.0.8341 / 8344 live: every lane ownerSelectedN=0 buyIntentN=0, and the causal funnel did not show the same candidate
 * moving from qualified to its FDG refusal. Reading the code:
 *  - OWNER_SELECTED is stamped in TradeAuthorizer.authorizeLocked7835 after the LaneExecutionCoordinator election, and
 *    authorize() runs only on an FDG allow (SpecialistPreauthSeal7834.refusal refuses anything else). BUY_INTENT is stamped
 *    on entry to authorize(). So with FDG allow=0, owner=0 and intent=0 are not lost hand-offs: they are stages that sit
 *    AFTER the FDG. (The one exception is the 7951 capital-only path, which stamps OWNER+INTENT+FDG_BLOCK on a refused
 *    size.)
 *  - QUALIFIED is keyed "mint:version" (ToolkitSignalSheet causalId6647) while OWNER/INTENT/TICKET are keyed by the
 *    canonical attempt id "gen:MODE:mint:BUY:LANE:version:ticket", so the causal funnel holds two records per candidate,
 *    and an ordinary FDG refusal stamped nothing on either (only the capital-only path did). A qualified candidate
 *    therefore vanished from the per-candidate view with no terminal.
 *
 * This ledger joins every stage by the candidate identity (lane, mint, candidate version — parsed from either id shape,
 * carried to the newest open version of the same lane+mint when the version rolled), records the one terminal each
 * qualified candidate ended in (FDG_<reason>, NOT_EVALUATED_<gate>, NATIVE_REFUSED_AFTER_QUALIFY, AUTH_<...>, TICKET),
 * and counts every candidate that expired with no terminal as OWNER_LOST_NO_TERMINAL_8364_<furthest stage>.
 * Bookkeeping only: it never admits, sizes, elects or executes.
 */
object OwnershipChain8364 {
    // V5.0.8535 §P0-08 — the chain carries every stage the audit names: native_fired -> qualified -> ready_final ->
    // owner_offered -> fdg_seen -> fdg_allow -> ticket -> execution -> close. Ordinal order is causal order.
    enum class Step8364 { NATIVE_FIRED, QUALIFIED, READY_FINAL, OWNER_OFFERED, FDG_SEEN, FDG_ALLOW, FDG_BLOCK, OWNER, INTENT, TICKET, EXEC, CLOSE }

    data class CandidateId8364(val mint: String, val version: Long)

    private const val TTL_MS_8364 = 600_000L
    private const val MAX_RECORDS_8364 = 4_096
    private const val SWEEP_MS_8364 = 15_000L

    private class Cand8364(val lane: String, val mint: String, val version: Long, var touchedMs: Long) {
        val steps = HashSet<Step8364>()
        var provenance = 0
        var terminal = ""
        var softTerminal = ""
    }

    private val lock8364 = Any()
    private val records8364 = LinkedHashMap<String, Cand8364>(256, 0.75f, true)
    private val latestByLaneMint8364 = HashMap<String, String>()
    private val stepCounts8364 = ConcurrentHashMap<String, AtomicLong>()
    // One bit per evidence source per existing record. No additional mint retention.
    private val provenanceCounts = ConcurrentHashMap<String, AtomicLong>()
    private const val DIRECT_VERSION = 1
    private const val OTHER_VERSION = 2
    private const val DESK_ALLOW = 4
    private const val DESK_BLOCK = 8
    private const val BOTH_VERDICTS = 16
    private val terminalCounts8364 = ConcurrentHashMap<String, AtomicLong>()
    private val lostCounts8364 = ConcurrentHashMap<String, AtomicLong>()
    private val lostClosure8528 = ConcurrentHashMap<String, AtomicLong>()
    private val lostExamples8528 = ArrayDeque<Pair<String, String>>() // bounded, full candidate identity
    private val versionCarried8364 = AtomicLong(0L)
    private var lastSweepMs8364 = 0L
    // V5.0.8869 — the lanes that hold records (a cycle exit looks the mint up in each), and the crypto desk's stamps kept off
    private val lanes8869 = HashSet<String>()
    private val cryptoDesk8869 = ConcurrentHashMap<String, AtomicLong>()

    // ── pure ──

    // ── V5.0.8869 §A_CANDIDATE_LOST_BEFORE_A_DECISION_IS_NAMED ──
    // Owner's 5.0.8864 report (19 Nov 15:21, 6.9 h LIVE) counted 8,885 candidates closed with no terminal: QUALITY 2,082,
    // BLUECHIP 2,481, TREASURY 1,888, CYCLIC 1,370, CASHGEN 536, MANIPULATED 76 — lanes whose own brain fired 0 / 0 / 39 /
    // 3 / 291 / 5 times — and MOONSHOT 285, EXPRESS 239, SHITCOIN 112, CORE 100. Every printed example in the first group
    // is a crypto-desk asset key ("solana|<mint>"): ToolkitSignalSheet stamps the crypto desk's hypotheses QUALIFIED under
    // the meme lane names they borrow, and the native assessment the same sheet runs offered them to the meme owners, but
    // the crypto desk decides them on its own books (CryptoStrategyCandidateBooks7803) and no meme verdict ever comes. In
    // the meme lanes the candidate was offered and its token's cycle returned before any lane ran (V3_FATAL_EARLY_RETURN
    // 864, SYMBOL_FAMILY_DEDUP 155 in that session, among others), which named nothing on it. The same report's runner
    // trace reads not_evaluated=0 of 200 runners: no runner was lost this way; the pile hid the losses that were real.
    // A crypto-desk key is now counted on its own and opens no meme record; a cycle that returns before its lanes names its
    // gate on the candidates it stranded; a candidate whose token left the watchlist closes as LEFT_WATCHLIST.

    /** Pure: a crypto-desk asset key ("<chain>|<address>"), never a meme mint. */
    fun cryptoAssetKey8869(mint: String): Boolean = DeskObservation9645.external(mint)
    internal fun noteCryptoObservation9645(stage: String) {
        if (stage == "POOL" || stage == "QUALIFIED") bump8364(cryptoDesk8869, stage)
    }

    /** Pure: the soft terminal a pre-lane cycle exit leaves on a candidate, or null when a better one stands. */
    fun cycleExitTerminal8869(terminal: String, steps: Collection<Step8364>, softTerminal: String, gate: String): String? = when {
        terminal.isNotBlank() || Step8364.FDG_ALLOW in steps || Step8364.FDG_BLOCK in steps -> null
        softTerminal.startsWith("FDG_") -> null   // the FDG's own deferral names more than the cycle that did not reach it
        else -> "NOT_EVALUATED_CYCLE_" + reasonKey8364(gate)
    }

    /** Pure: the closure cause of a record that expired: a token no longer watched left, a watched one idled. */
    fun idleCause8869(watched: Boolean?): String = if (watched == false) "LEFT_WATCHLIST" else "IDLE_TTL"

    /**
     * Pure: the candidate identity of a desk-stage event id. "mint:version" (the qualified / pre-intent shape) and the
     * canonical attempt "gen:MODE:mint:SIDE:LANE:version:ticket" both resolve to the same (mint, version). Null otherwise.
     */
    fun parseCandidate8364(eventId: String): CandidateId8364? {
        if (DeskObservation9645.namespaced(eventId)) {
            val (asset, version) = DeskObservation9645.externalKey(eventId) ?: return null
            return CandidateId8364(asset, version)
        }
        val p = eventId.split(':')
        if (p.size >= 7 && (p[1].equals("PAPER", true) || p[1].equals("LIVE", true))) {
            val v = p[5].toLongOrNull() ?: return null
            return if (p[2].isBlank() || v <= 0L) null else CandidateId8364(p[2], v)
        }
        if (p.size >= 2 && !p[0].equals("PAPER", true) && !p[0].equals("LIVE", true)) {
            val v = p[1].toLongOrNull() ?: return null
            return if (p[0].isBlank() || v <= 0L) null else CandidateId8364(p[0], v)
        }
        return null
    }

    /** Diagnostic exactness only: a legacy carried version or a different attempt lane is not an exact receipt. */
    internal fun exactDeskEvent9326(lane: String, mint: String, version: Long, eventId: String): Boolean {
        val id = parseCandidate8364(eventId) ?: return false
        if (version <= 0L || id.version != version || id.mint != mint) return false
        val p = eventId.split(':')
        return p.size < 7 || !(p[1].equals("PAPER", true) || p[1].equals("LIVE", true)) || lane8364(p[4]) == lane8364(lane)
    }

    /** The furthest step a candidate reached (null = none). */
    private fun furthest8364(steps: Collection<Step8364>): Step8364? = steps.maxByOrNull { it.ordinal }

    /** Pure: a short, countable reason key (head before ':' / '=' , A-Z0-9_ only, 48 chars). */
    fun reasonKey8364(reason: String?): String =
        reason.orEmpty().substringBefore(':').substringBefore('=').trim().uppercase()
            .replace(NON_KEY_9361, "_").take(48).ifBlank { "UNNAMED" }

    /** V5.0.9361 — compiled once (was compiled on every call, on every skipped lane gate). */
    private val NON_KEY_9361 = Regex("[^A-Z0-9_]")

    /**
     * Pure: the name a qualified candidate that expired is counted under. A hard terminal wins; a soft one (it was not
     * let evaluate on its last cycle) is next; with neither it is lost with no terminal at its furthest stage.
     */
    fun closeKey8364(qualified: Boolean, steps: Collection<Step8364>, terminal: String, softTerminal: String): String = when {
        terminal.isNotBlank() -> "T:$terminal"
        Step8364.FDG_BLOCK in steps -> "T:FDG_BLOCK"
        softTerminal.isNotBlank() -> "T:$softTerminal"
        !qualified && steps.isEmpty() -> "T:EMPTY"
        else -> "LOST:" + (furthest8364(steps)?.name ?: "NONE")
    }

    /**
     * Pure: lanes8169 skip key for a non-owner lane with no named gate. NON_OWNER_NOT_RESCUE mixed the lanes that never
     * qualified the token (no READY book, no eligible native opinion — not a loss) with qualified specialists that found
     * no slot (a real pre-FDG loss). [gateKey] is LoadTelemetry8169.laneSkipReason8169's key.
     */
    fun nonOwnerSkipKey8364(gateKey: String, qualified: Boolean): String =
        if (gateKey != "NON_OWNER_NOT_RESCUE") gateKey else if (qualified) "NON_OWNER_QUALIFIED_NO_SLOT_8364" else "NON_OWNER_UNQUALIFIED_8364"

    // ── runtime reads ──

    private fun lane8364(raw: String?): String = try {
        com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(
            raw.orEmpty().uppercase().replace("BLUE_CHIP", "BLUECHIP").replace("SHITCOIN_EXPRESS", "EXPRESS"))
    } catch (_: Throwable) { raw.orEmpty().trim().uppercase() }

    /** The lane's own native opinion on [mint]: true eligible, false refused (authoritative), null unknown. */
    fun nativeEligible8364(mint: String, lane: String): Boolean? = try {
        val op = SpecialistBrainBridge7542.cachedSnapshot7650(mint)?.opinions?.get(lane8364(lane))
        if (op == null || !op.authoritative) null else op.eligible
    } catch (_: Throwable) { null }

    /** [lane] holds independent evidence for [mint]: a READY resident book entry or an eligible native opinion. */
    private fun laneQualified8364(mint: String, lane: String): Boolean = try {
        val l = lane8364(lane)
        com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.entry(l, mint)?.state ==
            com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.State.READY || nativeEligible8364(mint, l) == true
    } catch (_: Throwable) { false }

    /** LoadTelemetry8169: the skip key, with NON_OWNER_NOT_RESCUE split by whether the lane qualified the token. */
    fun skipKey8364(gateKey: String, mint: String, lane: String): String =
        if (gateKey != "NON_OWNER_NOT_RESCUE") gateKey else nonOwnerSkipKey8364(gateKey, laneQualified8364(mint, lane))

    // ── events ──

    private fun bump8364(m: ConcurrentHashMap<String, AtomicLong>, k: String) {
        if (m.size > 512 && !m.containsKey(k)) return
        m.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }

    private fun witness(c: Cand8364, bit: Int, key: String) {
        if ((c.provenance and bit) != 0) return
        c.provenance = c.provenance or bit
        bump8364(provenanceCounts, "${c.lane}|$key")
    }

    private fun addStep8364(c: Cand8364, s: Step8364) {
        if (!c.steps.add(s)) return
        bump8364(stepCounts8364, "${c.lane}|${s.name}")
        if ((s == Step8364.FDG_ALLOW && Step8364.FDG_BLOCK in c.steps) ||
            (s == Step8364.FDG_BLOCK && Step8364.FDG_ALLOW in c.steps))
            witness(c, BOTH_VERDICTS, "both")
    }

    private fun close8364(c: Cand8364, cause: String = "TEST_FLUSH", nowMs: Long = c.touchedMs) {
        val key = closeKey8364(Step8364.QUALIFIED in c.steps, c.steps, c.terminal, c.softTerminal)
        if (key == "T:EMPTY") return
        if (key.startsWith("LOST:")) {
            val stage = key.removePrefix("LOST:")
            // V5.0.8535 §P0-08 — a native-eligible candidate that expired with no terminal ends either as a still-pending
            // receiver task (its deadline on the example) or as a named loss: no silent lost work.
            val task8535 = try { HandoffReceiverTasks8153.taskOf8153(c.mint, nowMs)?.takeIf { it.pending && it.lane == c.lane } } catch (_: Throwable) { null }
            if (task8535 != null) {
                bump8364(terminalCounts8364, "${c.lane}|PENDING_RECEIVER_TASK_8535")
                if (lostExamples8528.size >= 64) lostExamples8528.removeFirst()
                lostExamples8528.addLast(c.lane to "${c.mint}:v${c.version}:$stage:PENDING_TASK_UNTIL=${task8535.validUntilMs}")
                return
            }
            bump8364(lostCounts8364, "${c.lane}|$stage")
            bump8364(lostClosure8528, "${c.lane}|$cause")
            if (lostExamples8528.size >= 64) lostExamples8528.removeFirst()
            lostExamples8528.addLast(c.lane to "${c.mint}:v${c.version}:$stage:$cause:lastSeen=${c.touchedMs}:idleMs=${(nowMs - c.touchedMs).coerceAtLeast(0)}")
            try { PipelineHealthCollector.labelInc("OWNER_LOST_NO_TERMINAL_8364_$stage") } catch (_: Throwable) {}
            if (stage in NATIVE_ELIGIBLE_STAGES_8535) try { PipelineHealthCollector.labelInc("OWNER_LOST_NATIVE_ELIGIBLE_NO_TERMINAL_8535_${c.lane}") } catch (_: Throwable) {}
        } else {
            bump8364(terminalCounts8364, "${c.lane}|${key.removePrefix("T:")}")
        }
    }

    private fun sweep8364(nowMs: Long, force: Boolean = false) {
        if (!force && nowMs - lastSweepMs8364 < SWEEP_MS_8364 && records8364.size <= MAX_RECORDS_8364) return
        lastSweepMs8364 = nowMs
        val it = records8364.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val c = e.value
            val over = records8364.size > MAX_RECORDS_8364
            if (!over && nowMs - c.touchedMs <= TTL_MS_8364) continue
            close8364(c, if (over) "CAPACITY_EVICTION" else idleCause8869(watched8869(c.mint)), nowMs)
            val lm = "${c.lane}|${c.mint}"
            if (latestByLaneMint8364[lm] == e.key) latestByLaneMint8364.remove(lm)
            it.remove()
        }
    }

    /**
     * The candidate record for (lane, mint, version). A stage on a rolled version joins the newest record of the same
     * lane+mint (the candidate version is a clock bucket, not a new candidate) unless it was ticketed; a QUALIFIED stamp
     * opens a new record only when the previous one already ended (FDG verdict / terminal).
     */
    private fun recordFor8364(lane: String, id: CandidateId8364, qualify: Boolean, create: Boolean, nowMs: Long): Cand8364? {
        val key = "$lane|${id.mint}|${id.version}"
        records8364[key]?.let { it.touchedMs = nowMs; return it }
        val lm = "$lane|${id.mint}"
        val latest = latestByLaneMint8364[lm]?.let { records8364[it] }
        if (latest != null && latest.terminal != "TICKET") {
            val episodeOpen = latest.terminal.isBlank() && Step8364.FDG_ALLOW !in latest.steps && Step8364.FDG_BLOCK !in latest.steps
            if (!qualify || episodeOpen) {
                versionCarried8364.incrementAndGet()
                latest.touchedMs = nowMs
                return latest
            }
        }
        if (!create) return null
        lanes8869 += lane
        val c = Cand8364(lane, id.mint, id.version, nowMs)
        records8364[key] = c
        latestByLaneMint8364[lm] = key
        return c
    }

    private val NATIVE_ELIGIBLE_STAGES_8535 = setOf(Step8364.NATIVE_FIRED.name, Step8364.READY_FINAL.name, Step8364.OWNER_OFFERED.name)

    /**
     * V5.0.8535 §P0-08 — a stage stamped by its producer with the candidate identity: NATIVE_FIRED / READY_FINAL /
     * OWNER_OFFERED (SpecialistBrainBridge7542.registerElection8136, the FINAL effective opinion), FDG_SEEN (every FDG
     * verdict including a data deferral), CLOSE. Opens the record for the native stages so a candidate that never
     * qualifies still has a chain to end on.
     */
    fun onStage8535(step: Step8364, laneRaw: String, mint: String, version: Long, nowMs: Long = System.currentTimeMillis()) {
        try {
            val lane = lane8364(laneRaw)
            if (lane.isBlank() || mint.isBlank()) return
            if (cryptoAssetKey8869(mint)) { bump8364(cryptoDesk8869, step.name); return }   // V5.0.8869
            synchronized(lock8364) {
                sweep8364(nowMs)
                val opens = step == Step8364.NATIVE_FIRED || step == Step8364.READY_FINAL || step == Step8364.OWNER_OFFERED
                val c = (if (version > 0L) recordFor8364(lane, CandidateId8364(mint, version), qualify = false, create = opens, nowMs = nowMs) else
                    latestByLaneMint8364["$lane|$mint"]?.let { records8364[it] }) ?: return
                addStep8364(c, step)
                DecisionEpisode8535.noteStage8535(lane, mint, c.version, step.name, nowMs,
                    exactCandidate9326 = version > 0L && c.version == version)   // V5.0.8535 §P2-01
                if (step == Step8364.CLOSE && c.terminal.isBlank()) c.terminal = "CLOSED"
            }
        } catch (_: Throwable) {}
    }

    /** ToolkitSignalSheet.recordDeskStage (after its dedupe): every desk stage of a candidate joins its chain. */
    fun onDeskStage8364(laneRaw: String, stageRaw: String, eventId: String, nowMs: Long = System.currentTimeMillis()) {
        try {
            val st = stageRaw.uppercase()
            val step = when (st) {
                "QUALIFIED" -> Step8364.QUALIFIED
                "FDG_ALLOW" -> Step8364.FDG_ALLOW
                "FDG_BLOCK" -> Step8364.FDG_BLOCK
                "OWNER_SELECTED" -> Step8364.OWNER
                "BUY_INTENT" -> Step8364.INTENT
                "TICKET" -> Step8364.TICKET
                "EXEC" -> Step8364.EXEC
                "AUTH_REJECT", "SUPERSEDED", "STALE" -> null
                else -> return
            }
            val id = parseCandidate8364(eventId) ?: return
            if (cryptoAssetKey8869(id.mint)) { bump8364(cryptoDesk8869, step?.name ?: st); return }   // V5.0.8869
            val lane = lane8364(laneRaw)
            if (lane.isBlank()) return
            synchronized(lock8364) {
                sweep8364(nowMs)
                val c = recordFor8364(lane, id, qualify = step == Step8364.QUALIFIED,
                    create = step == Step8364.QUALIFIED || step == Step8364.OWNER || step == Step8364.INTENT, nowMs = nowMs) ?: return
                if (step == Step8364.FDG_ALLOW) witness(c, DESK_ALLOW, "deskAllow")
                if (step == Step8364.FDG_BLOCK) witness(c, DESK_BLOCK, "deskBlock")
                if (step != null) addStep8364(c, step)
                if (step != null) DecisionEpisode8535.noteStage8535(lane, id.mint, c.version, step.name, nowMs,
                    exactCandidate9326 = exactDeskEvent9326(lane, id.mint, c.version, eventId), eventId9326 = eventId)   // V5.0.8535 §P2-01
                when {
                    step == Step8364.TICKET -> c.terminal = "TICKET"
                    step == null && c.terminal != "TICKET" -> c.terminal = "AUTH_$st"
                }
            }
        } catch (_: Throwable) {}
    }

    /** SpecialistOwnership7951.onFdgVerdict7951: the lane's FDG verdict on this candidate, with its reason. */
    fun onFdgVerdict8364(laneRaw: String, mint: String, version: Long, allow: Boolean, reason: String?, nowMs: Long = System.currentTimeMillis()) {
        try {
            val lane = lane8364(laneRaw)
            if (lane.isBlank() || mint.isBlank()) return
            synchronized(lock8364) {
                sweep8364(nowMs)
                val c = (if (version > 0L) recordFor8364(lane, CandidateId8364(mint, version), qualify = false, create = false, nowMs = nowMs) else
                    latestByLaneMint8364["$lane|$mint"]?.let { records8364[it] }) ?: return
                if (version > 0L && c.version == version) witness(c, DIRECT_VERSION, "directVersion")
                else witness(c, OTHER_VERSION, "carriedOrUnknown")
                addStep8364(c, Step8364.FDG_SEEN)   // V5.0.8535 §P0-08 — the FDG saw this candidate, whatever it answered
                DecisionEpisode8535.noteFdg8535(lane, mint, c.version, allow, reason, nowMs,
                    exactCandidate9326 = version > 0L && c.version == version)   // V5.0.8535 §P2-01
                // V5.0.8535 §P1-16 — the crypto desk's exact FDG refusal by asset (8529: CRYPTO_ALT 245 blocks, no reason by asset).
                if (!allow && lane == "CRYPTO_ALT") try { PipelineHealthCollector.labelInc("CRYPTO_FDG_REJECT_8535_${mint.take(24)}_${reasonKey8364(reason)}") } catch (_: Throwable) {}
                if (FdgReceipt8397.outcome(allow, reason) == FdgReceipt8397.Outcome.DEFER_DATA) {
                    if (c.terminal.isBlank()) c.softTerminal = "FDG_DEFER_DATA_" + reasonKey8364(reason)
                    c.touchedMs = nowMs
                    return
                }
                if (allow) {
                    addStep8364(c, Step8364.FDG_ALLOW)
                    c.softTerminal = ""
                } else {
                    addStep8364(c, Step8364.FDG_BLOCK)
                    if (c.terminal.isBlank()) c.terminal = "FDG_" + reasonKey8364(reason)
                }
            }
        } catch (_: Throwable) {}
    }

    /**
     * SpecialistOwnership7951.noteReadyNotEvaluated7951: the cycle did not let [lane] evaluate [mint] ([why] = the named
     * gate, or NOT_PRIMARY_<p>). A soft terminal: a later cycle that evaluates it replaces it with the FDG verdict.
     */
    fun onNotEvaluated8364(laneRaw: String, mint: String, why: String, nowMs: Long = System.currentTimeMillis()) {
        try {
            val lane = lane8364(laneRaw)
            if (lane.isBlank() || mint.isBlank()) return
            synchronized(lock8364) {
                val c = latestByLaneMint8364["$lane|$mint"]?.let { records8364[it] } ?: return
                if (c.terminal.isNotBlank() || Step8364.FDG_ALLOW in c.steps || Step8364.FDG_BLOCK in c.steps) return
                c.touchedMs = nowMs
                c.softTerminal = "NOT_EVALUATED_" + reasonKey8364(why)
            }
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8869 — BotService.processTokenCycle returned before any lane ran ([gate] names the return): each open record of
     * [mint] with no FDG verdict carries it as a soft terminal. Its idle clock is not refreshed: a token whose cycle keeps
     * returning still closes ten minutes after its last real stage, under the gate that stopped it.
     */
    fun onCycleExit8869(mint: String, gate: String) {
        try {
            if (mint.isBlank()) return
            try { com.lifecyclebot.engine.truth.LaunchSniper8748.noteCycleExit9209(mint, gate) } catch (_: Throwable) {}   // V5.0.9209 — an unjudged armed fire names the gate its pass returned at
            var stranded = false
            synchronized(lock8364) {
                for (lane in lanes8869) {
                    val c = latestByLaneMint8364["$lane|$mint"]?.let { records8364[it] } ?: continue
                    val t = cycleExitTerminal8869(c.terminal, c.steps, c.softTerminal, gate) ?: continue
                    c.softTerminal = t
                    stranded = true
                }
            }
            if (stranded) try { PipelineHealthCollector.labelInc("CANDIDATE_CYCLE_EXIT_8869_${reasonKey8364(gate)}") } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }

    // The bot cycle's universe is the registry watchlist (BotService falls back to the config list only while it is empty,
    // so an empty registry says nothing about where a token went).
    private fun watched8869(mint: String): Boolean? = try {
        if (GlobalTradeRegistry.size() == 0) null else GlobalTradeRegistry.isWatching(mint)
    } catch (_: Throwable) { null }

    /** V5.0.8869 — the crypto desk's stamps the meme chain did not book, by stage. Null when none. */
    fun cryptoDeskLine8869(): String? {
        if (cryptoDesk8869.isEmpty()) return null
        return "chain8869 cryptoDeskNotBooked{" + cryptoDesk8869.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" } +
            "} (crypto-desk asset keys: decided on the crypto desk's own books, never a meme-lane candidate)"
    }

    /** ToolkitSignalSheet: the lane's own native brain refused a candidate it had qualified (READY -> LOST). */
    fun onNativeLost8364(laneRaw: String, mint: String, nowMs: Long = System.currentTimeMillis()) {
        try {
            val lane = lane8364(laneRaw)
            if (lane.isBlank() || mint.isBlank()) return
            synchronized(lock8364) {
                val c = latestByLaneMint8364["$lane|$mint"]?.let { records8364[it] } ?: return
                if (Step8364.QUALIFIED !in c.steps || c.terminal.isNotBlank() || Step8364.FDG_ALLOW in c.steps || Step8364.FDG_BLOCK in c.steps) return
                c.touchedMs = nowMs
                c.terminal = "NATIVE_REFUSED_AFTER_QUALIFY"
            }
        } catch (_: Throwable) {}
    }

    /** The version of [lane]'s newest record for [mint] that carries QUALIFIED (the causal funnel's qualified key), else null. */
    fun qualifiedVersion8364(laneRaw: String, mint: String): Long? = try {
        val lane = lane8364(laneRaw)
        synchronized(lock8364) {
            latestByLaneMint8364["$lane|$mint"]?.let { records8364[it] }?.takeIf { Step8364.QUALIFIED in it.steps }?.version
        }
    } catch (_: Throwable) { null }

    // ── report ──

    private fun laneMap8364(m: ConcurrentHashMap<String, AtomicLong>, lane: String): Map<String, Long> {
        val prefix = "$lane|"
        return m.entries.filter { it.key.startsWith(prefix) }.associate { it.key.removePrefix(prefix) to it.value.get() }
    }

    /** "LANE chain8364[...]" — the same candidates followed stage by stage, with how each one ended. Null when silent. */
    fun reportLine8364(laneRaw: String, nowMs: Long = System.currentTimeMillis()): String? {
        val lane = lane8364(laneRaw)
        val steps = laneMap8364(stepCounts8364, lane)
        val evidence = laneMap8364(provenanceCounts, lane)
        fun n(key: String) = evidence[key] ?: 0L
        if (steps.isEmpty()) return null
        val open = synchronized(lock8364) { sweep8364(nowMs); records8364.values.count { it.lane == lane } }
        fun s(x: Step8364) = steps[x.name] ?: 0L
        val terms = laneMap8364(terminalCounts8364, lane).entries.sortedByDescending { it.value }.take(6)
            .joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" }
        val lost = laneMap8364(lostCounts8364, lane).entries.sortedByDescending { it.value }
            .joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "0" }
        val closure = laneMap8364(lostClosure8528, lane).entries.sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "0" }
        val examples = synchronized(lock8364) { lostExamples8528.filter { it.first == lane }.takeLast(2).joinToString(";") { it.second } }
        return "$lane chain8364[nativeFired=${s(Step8364.NATIVE_FIRED)} qualified=${s(Step8364.QUALIFIED)} readyFinal=${s(Step8364.READY_FINAL)} " +
            "ownerOffered=${s(Step8364.OWNER_OFFERED)} fdgSeen=${s(Step8364.FDG_SEEN)} fdg=${s(Step8364.FDG_ALLOW)}/${s(Step8364.FDG_BLOCK)} " +
            "owner=${s(Step8364.OWNER)} intent=${s(Step8364.INTENT)} ticket=${s(Step8364.TICKET)} exec=${s(Step8364.EXEC)} close=${s(Step8364.CLOSE)} open=$open " +
            "ended{$terms} lostNoTerminal{$lost} missingReceiptClosure{$closure} examples{$examples}] fdgSources{directVersion=${n("directVersion")} carriedOrUnknown=${n("carriedOrUnknown")} " +
            "deskAllow=${n("deskAllow")} deskBlock=${n("deskBlock")} both=${n("both")}} " +
            "(candidate records, not unique tokens. Overlapping counts across modes and generations, both means allow and block, open is current) ${MetricTag8535.CHAIN_8535.line()}\n" +
            "      ${DecisionEpisode8535.reportLine8535(lane)}"   // V5.0.8535 §P2-01
    }

    /** V5.0.8438 — DiagnosisBrief8438: [lane]'s stage counts (QUALIFIED, FDG_ALLOW, FDG_BLOCK, OWNER, INTENT, TICKET, EXEC). */
    fun steps8438(laneRaw: String): Map<String, Long> = laneMap8364(stepCounts8364, lane8364(laneRaw))

    /** Totals across lanes of candidates closed with no terminal (by furthest stage). */
    fun lostNoTerminal8364(): Map<String, Long> =
        lostCounts8364.entries.groupBy({ it.key.substringAfter('|') }, { it.value.get() }).mapValues { it.value.sum() }

    internal fun flushForTests8364(nowMs: Long = Long.MAX_VALUE / 2) {
        synchronized(lock8364) {
            for (c in records8364.values) close8364(c)
            records8364.clear(); latestByLaneMint8364.clear()
        }
    }

    internal fun resetForTests8364() {
        synchronized(lock8364) {
            records8364.clear(); latestByLaneMint8364.clear(); lostExamples8528.clear(); lastSweepMs8364 = 0L
            lanes8869.clear()
        }
        cryptoDesk8869.clear()
        provenanceCounts.clear()
        stepCounts8364.clear(); terminalCounts8364.clear(); lostCounts8364.clear(); lostClosure8528.clear(); versionCarried8364.set(0L)
    }
}
