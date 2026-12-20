package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8031 — a reason for every verdict, graded by what the price did next.
 *
 * Owner: "we have to have a reason recorded as to why it refuses, is neutral or allows any trade, so the Cortex and
 * the stack can learn from it. Same as buying, holding and selling."
 *
 * ENTRY — every lane's native scorer verdict ([nativeVerdicts8031], SpecialistBrainBridge7542). A refusal ("MCAP too
 *   low", "NO_CONFIRMED_SCALP_SETUP", "PRICE_NOT_FRESH", ...) was a counter and was gone: no learner could ever ask
 *   whether that refusal turned away winners. It is now a forward label in the lane's own book with reason
 *   NATIVE_<reason>, so the Cortex veto audit grades it like every FDG refusal, and the lane's pre-intent row names
 *   it. READY and REFUSE verdicts both enrol before owner selection; losing the live election must not hide a
 *   specialist's prediction. The labeler's per-token/lane episode deduplication and bounded capacity own admission.
 * HOLD / SELL — every exit the bot holds back (net-profit floor, broken basis, runner hold, missing mark ...) and every
 *   close is booked here ([hold8031], [sell8031]) at the mark of the decision and graded 15 minutes later (60 for a
 *   runner lane): price moves are diagnostic only. They do not prove a fill or a profit. Per gate and reason,
 *   live and paper apart.
 */
object DecisionReasons8031 {
    private val clock9498 = DecisionClock9498()
    internal fun report9498(): String = clock9498.report()

    class Agg { var n = 0; var sum = 0.0; var up = 0
        fun add(v: Double) { n++; sum += v; if (v > 0.0) up++ }
        fun line(k: String) = "$k n$n/${"%+.1f".format(if (n > 0) sum / n else 0.0)}%/up${if (n > 0) up * 100 / n else 0}%" }

    private val book = ConcurrentHashMap<String, Agg>()

    // V5.0.8062 — the graded HOLD / SELL book survives restarts. It lived in memory only, so every install (several a
    // night) wiped what the bot had learned about its own holds and sells (5.0.8059: graded=0 after 17 min).
    // Old mark clocks and mode membership cannot be reconstructed from totals.
    // Keep decision_reasons_book_8062 intact and never blend it with clock-checked observations.
    private const val PERSIST_KEY_8062 = "decision_reasons_book_9498"
    @Volatile private var loaded8062 = false
    private val sinceSave8062 = AtomicLong(0)

    private fun load8062() {
        if (loaded8062) return
        if (!(try { com.lifecyclebot.engine.LearningPersistence.ready() } catch (_: Throwable) { false })) return
        loaded8062 = true
        try {
            com.lifecyclebot.engine.LearningPersistence.load(PERSIST_KEY_8062)?.lineSequence()?.forEach { line ->
                val f = line.split('\t')
                if (f.size == 4) synchronized(book) {
                    book.getOrPut(f[0]) { Agg() }.apply { n += f[1].toIntOrNull() ?: 0; sum += f[2].toDoubleOrNull() ?: 0.0; up += f[3].toIntOrNull() ?: 0 }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun save8062() {
        try {
            val body = synchronized(book) { book.entries.filter { it.value.n > 0 }.joinToString("\n") { (k, a) -> "$k\t${a.n}\t${a.sum}\t${a.up}" } }
            com.lifecyclebot.engine.LearningPersistence.save(PERSIST_KEY_8062, body)
        } catch (_: Throwable) {}
    }
    private val nativeLabelled = AtomicLong(0)
    private val nativeNamed = AtomicLong(0)
    private val nativeReadyOffered8372 = AtomicLong(0)
    private val nativeRefusedOffered8372 = AtomicLong(0)
    private val nativeUngradeable8372 = AtomicLong(0)

    // ── pure ──

    /** The reason's rule: its leading upper-case words (MCAP_TOO_LOW_$2670 -> MCAP_TOO_LOW). */
    fun rule8031(reason: String): String = NativeDecisionEnrollment8372.rule(reason)

    /** The book key of a decision: KIND:GATE:RULE@LANE (mode prefixed). */
    fun key8031(live: Boolean, kind: String, gate: String, reason: String, lane: String): String =
        "${if (live) "LIVE" else "PAPER"}|$kind:$gate:${rule8031(reason)}@${lane.uppercase().ifBlank { "UNKNOWN" }}"

    // ── entry ──

    /** Every gradeable native YES and NO is offered to the same bounded, episode-deduplicated labeler. */
    fun nativeVerdicts8031(ts: com.lifecyclebot.data.TokenState, verdicts: Collection<SpecialistBrainBridge7542.Opinion>) {
        // One token observation time for all lanes; neither ownership nor final live admission is required to learn.
        val nowMs = System.currentTimeMillis()
        val mode9059=if(RuntimeModeAuthority.isPaper())"PAPER" else "LIVE"
        val overlay9492 = NativeDecisionEnrollment8372.isCryptoDesk(ts.lastPriceSource)
        // One synchronous call only. Overlay identities have independent feeds and clocks.
        val pass9492 = if (overlay9492) null else com.lifecyclebot.engine.truth.NativePricePass9492(ts, ts.mint, nowMs, mode9059)
        for (o in verdicts) {
            val observation = NativeDecisionEnrollment8372.observation(o.lane, o.eligible, o.gradeable, o.score, o.reason)
            val reason = observation?.reason ?: "NATIVE_${if (o.eligible) "READY" else rule8031(o.reason)}"
            // V5.0.8549 — a crypto-desk overlay's verdict is not a meme lane's pre-intent (it polluted every meme counter)
            if (!overlay9492) try { SpecialistOwnership7951.notePreIntent7951(o.lane, reason) } catch (_: Throwable) {}
            nativeNamed.incrementAndGet()
            if (observation == null) { nativeUngradeable8372.incrementAndGet(); continue }
            try {
                val zone9059=com.lifecyclebot.engine.cortex.LanePlaybook7907.cachedZoneEvidence9059(ts.mint,o.lane,o.signalAtMs8535)
                val signal9060=if(o.authoritative)com.lifecyclebot.engine.truth.NativeZoneContract9059.signal(
                    if(overlay9492)"OVERLAY" else "PB",
                    o.signalAtMs8535,o.firedSetup8535,zone9059?.second?:emptyList(),zone9059?.first?:"UNOBSERVED",
                    o.rawScore8535.toDouble(),o.scaleMax8535.toDouble(),o.confidence.toDouble(),nowMs) else null
                // V5.0.8372: the 30%-full gate silently removed ALL native observations after warmup. The existing
                // labeler still rejects duplicate episodes, unpriced observations and genuine capacity exhaustion.
                // This is an observation only: no FDG allow, live intent, execution fanout or wallet mutation.
                if (overlay9492) {
                    if (!com.lifecyclebot.engine.cortex.CrossAssetCortex7931.observeNativeLong8372(ts,
                            observation.lane, observation.admitted, observation.reason, nowMs, observation.score,
                            nativeSetup9059=o.firedSetup8535,nativeSignalAt9059=o.signalAtMs8535,observationMode9059=mode9059,zoneSignal9059=signal9060)) continue
                } else com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.observe(ts, observation.lane,
                    observation.admitted, observation.reason, nowMs, observation.score,
                    nativeSetup9059=o.firedSetup8535,nativeSignalAt9059=o.signalAtMs8535,observationMode9059=mode9059,zoneSignal9059=signal9060, nativePass9492=pass9492)
                nativeLabelled.incrementAndGet()
                (if (observation.admitted) nativeReadyOffered8372 else nativeRefusedOffered8372).incrementAndGet()
            } catch (_: Throwable) {}
        }
    }

    // ── hold / sell ──

    private fun mark(ts: com.lifecyclebot.data.TokenState): DecisionClock9498.Mark {
        val at = ts.lastPriceUpdate
        val px = ts.lastPrice
        return DecisionClock9498.Mark(px, if (at == ts.lastPriceUpdate && px == ts.lastPrice) at else 0L)
    }

    private fun runnerLane(lane: String) = try { RunnerExitProfile7277.isRunnerLane(lane) } catch (_: Throwable) { false }

    /** Executor sell door: [gate] held an exit for [reason]. Deduped per position and gate. */
    fun hold8031(ts: com.lifecyclebot.data.TokenState, gate: String, reason: String, nowMs: Long = System.currentTimeMillis()) {
        val pos = ts.position
        val source = mark(ts)
        if (pos !== ts.position) return
        val key = key8031(!pos.isPaperPosition, "HOLD", gate, reason, pos.tradingMode)
        val lot = DecisionClock9498.Lot(!pos.isPaperPosition, ts.mint, pos.positionId, pos.entryTime, key)
        clock9498.offer(lot, nowMs, nowMs, source, true, runnerLane(pos.tradingMode))
    }

    /** CanonicalFinalizedTradeBus6464: a close (live or paper) — graded by the price after it. */
    fun sell8031(env: com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope, nowMs: Long = System.currentTimeMillis()) {
        if (!env.terminal || env.mint.isBlank()) return
        // V5.0.8858 — a close replayed at start (finality replay, repaired closes) is not a sell made now: it was graded as
        // a decision at today's price for a trade that ended days ago. The same fresh-close window ExitRegret7752 keeps.
        if (nowMs - env.atMs !in 0L..com.lifecyclebot.engine.truth.ExitRegret7752.FRESH_CLOSE_MS_7752) return
        val ts = try { BotService.status.tokens[env.mint] } catch (_: Throwable) { null } ?: return
        val live = DecisionClock9498.mode(env.mode) ?: return
        if (ts.mint != env.mint) return
        val key = key8031(live, "SELL", "CLOSE", env.exitReason, env.lane)
        val entry = com.lifecyclebot.engine.truth.ExitObservationClock.entryFor(env)
        val exclusion = when {
            entry == null -> "MISSING_ENTRY"
            !env.learningEligible -> "EXCLUDED"
            com.lifecyclebot.engine.truth.ExitEvidence9483.manual(env.exitReason) -> "MANUAL"
            live && env.proofState != "LIVE_FINALIZED" && env.proofState != "LIVE_RECONCILED" -> "UNVERIFIED"
            else -> null
        }
        val lot = DecisionClock9498.Lot(live, env.mint, env.positionId, entry ?: 0L, key)
        clock9498.offer(lot, env.atMs, nowMs, mark(ts), false, runnerLane(env.lane), exclusion)
    }

    /** Compare at the original due time. The tick's price alone supplies no observation time. */
    fun tick8031(priceFor: (String) -> Double?, nowMs: Long = System.currentTimeMillis()) {
        load8062()
        for (p in clock9498.due(nowMs)) {
            val mint = p.lot.mint
            val px = try { priceFor(mint) } catch (_: Throwable) { null } ?: continue
            val ts = try { BotService.status.tokens[mint] } catch (_: Throwable) { null } ?: continue
            if (ts.mint != mint) continue
            val observed = mark(ts)
            if (observed.px != px || !clock9498.claim(p, observed, nowMs)) continue
            if (com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.basisSuspect7738(p.px, px)) continue
            val change = (px / p.px - 1.0) * 100.0
            if (!change.isFinite()) continue
            synchronized(book) { book.getOrPut(p.lot.reasonKey) { Agg() }.add(change) }
            if (sinceSave8062.incrementAndGet() % 10L == 0L) save8062()
        }
        if (book.size > 2_000) synchronized(book) { book.entries.removeIf { it.value.n < 3 } }
    }

    /** The graded move after a decision (mean %, n), or null. */
    fun gradeFor8031(key: String): Pair<Double, Int>? = book[key]?.let { if (it.n > 0) (it.sum / it.n) to it.n else null }

    fun statusLine(): String {
        val top = synchronized(book) { book.entries.sortedByDescending { it.value.n }.take(10).joinToString(" · ") { it.value.line(it.key) } }
        return "native[named=${nativeNamed.get()} labelsOffered=${nativeLabelled.get()} readyOffered=${nativeReadyOffered8372.get()} refusedOffered=${nativeRefusedOffered8372.get()} ungradeable=${nativeUngradeable8372.get()} capacity=LABELER_OWNED] decisions[${clock9498.counts()} graded=${book.values.sumOf { it.n }}] " +
            "basis=sourceTimed9498 legacy8062=separate read=price change after HOLD or SELL, costs and execution unobserved | ${top.ifBlank { "-" }}"
    }
}
