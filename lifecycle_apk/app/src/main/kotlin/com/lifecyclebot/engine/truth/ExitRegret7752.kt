package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.LearningPersistence
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7752 §DID_THE_EXIT_KEEP_THE_EDGE.
 *
 * 5.0.7749: MOONSHOT's forward labels read +13.8% net at sixty minutes on 219
 * candidates while its twelve live closes averaged -11.3%; the analytics line
 * said losers were held 121.7 min and winners 16.2 min. The labels hold every
 * candidate for an hour; a live position is closed by whichever exit fires
 * first. If the exits are what turns a positive cell into a losing lane, the
 * evidence is the token's own price after we sold.
 *
 * For every live close this records the realised return and the mark at the
 * close, then prices the same token when the position would have turned sixty
 * minutes old (and never sooner than fifteen minutes after the close):
 *
 *   after%  the move from our exit price to that later mark
 *   hold%   what holding from entry to that mark would have returned
 *
 * These hypothetical marks steer the exit multipliers. Only the terminal proceeds move with the
 * later mark. They do not establish that another sale could have filled at that price.
 */
object ExitRegret7752 {
    private const val HOLD_MS_7752 = 60L * 60_000L
    private const val MIN_AFTER_CLOSE_MS_7752 = 15L * 60_000L
    private const val LOST_GRACE_MS_7752 = 20L * 60_000L
    internal const val FRESH_CLOSE_MS_7752 = 10L * 60_000L
    private const val MARK_MAX_AGE_MS_7752 = 2L * 60_000L
    private const val FETCH_GAP_MS_7752 = 20_000L
    // Keep the old unclocked aggregates on disk. Their membership cannot be recovered from totals.
    private const val PERSIST_KEY_7752 = "EXIT_REGRET_9493"

    private class Pending(val positionId: String, val mint: String, val lane: String, val family: String, val realizedPct: Double, val exitPx: Double, val dueMs: Long,
        val reason: String, val holdMin: Int, val setup: String, val closedMs: Long, val realizedSol: Double) {
        fun row9746(id: String): org.json.JSONArray = org.json.JSONArray(listOf(id, positionId, mint, lane, family, realizedPct, exitPx, dueMs,
            reason, holdMin, setup, closedMs, realizedSol))
    }

    // ── V5.0.9746 §A_FOLLOWED_SALE_SURVIVES_A_RESTART ──
    //    Reports of 25, 26 and 27 Dec: operatorSales9648{graded=0}, and booked=0 of 3 followed exits. A sale is graded an hour after the buy
    //    and the list of sales being followed lived in memory only, so every restart (a new build, several a day) dropped all of
    //    them. The list is now kept with the grades, and a sale whose hour passed while the app was down is still lost, as before.
    private const val PENDING_KEY_9746 = "EXIT_REGRET_PENDING_9746"
    private const val PENDING_CAP_9746 = 200
    private fun pendingOf9746(a: org.json.JSONArray): Pair<String, Pending>? {
        if (a.length() != 13) return null
        val p = Pending(a.getString(1), a.getString(2), a.getString(3), a.getString(4), a.getDouble(5), a.getDouble(6), a.getLong(7),
            a.getString(8), a.getInt(9), a.getString(10), a.getLong(11), a.getDouble(12))
        return (a.getString(0) to p).takeIf { it.first.isNotBlank() && p.mint.isNotBlank() && p.exitPx > 0.0 && p.realizedPct.isFinite() && p.realizedSol.isFinite() }
    }
    internal fun encodePending9746(): String = org.json.JSONArray().also { out ->
        pending.entries.sortedByDescending { it.value.closedMs }.take(PENDING_CAP_9746).forEach { out.put(it.value.row9746(it.key)) } }.toString()
    internal fun restorePending9746(text: String?, nowMs: Long): Int {
        val rows = try { org.json.JSONArray(text ?: return 0) } catch (_: Exception) { return 0 }
        var kept = 0
        for (i in 0 until rows.length()) try {
            val (id, p) = pendingOf9746(rows.getJSONArray(i)) ?: continue
            if (nowMs <= p.dueMs + LOST_GRACE_MS_7752 && pending.putIfAbsent(id, p) == null) kept++
        } catch (_: Exception) {}
        return kept
    }
    @Volatile private var pendingDirty9746 = false
    private fun persistPending9746() { pendingDirty9746 = false; try { LearningPersistence.save(PENDING_KEY_9746, encodePending9746()) } catch (_: Throwable) {} }

    // Diagnostic receipts only. No aggregation or disk write on the sale path.
    private val recent9483 = ArrayDeque<String>()
    private fun receipt9483(p: Pending, now: Long, state: String, share: Double? = null,
                            after: Double? = null, hold: Double? = null) {
        val row = "LIVE mint=${p.mint} position=${p.positionId} lane=${p.lane} setup=${p.setup.ifBlank { "UNKNOWN" }} " +
            "exit=${p.reason} closed=${p.closedMs} due=${p.dueMs} checked=$now state=$state " +
            "realizedSol=${p.realizedSol} realizedPct=${p.realizedPct} finalShare=$share afterPct=$after markedHoldPct=$hold"
        synchronized(this) {
            if (recent9483.size == 8) recent9483.removeFirst()
            recent9483.addLast(row)
        }
    }

    private class Agg {
        var n = 0; var sumRealized = 0.0; var sumHold = 0.0; var sumAfter = 0.0; var holdBeat = 0
        fun add(realized: Double, hold: Double, after: Double) {
            n += 1; sumRealized += realized; sumHold += hold; sumAfter += after; if (hold > realized) holdBeat += 1
        }
        fun line(k: String): String =
            "$k[n=$n realized=${"%+.1f".format(sumRealized / n)}% hold=${"%+.1f".format(sumHold / n)}% after=${"%+.1f".format(sumAfter / n)}% holdBeat=$holdBeat]"
        fun encode(): String = "$n,$sumRealized,$sumHold,$sumAfter,$holdBeat"
        fun decode(s: String) {
            val f = s.split(',')
            if (f.size != 5) return
            n = f[0].toIntOrNull() ?: 0; sumRealized = f[1].toDoubleOrNull() ?: 0.0; sumHold = f[2].toDoubleOrNull() ?: 0.0
            sumAfter = f[3].toDoubleOrNull() ?: 0.0; holdBeat = f[4].toIntOrNull() ?: 0
        }
    }

    private val pending = ConcurrentHashMap<String, Pending>()

    // ── V5.0.8379 — after-exit horizons (owner option 3) ──
    // Every live close is priced again 5, 15 and 60 minutes after the exit, by cohort: LAUNCH_HELD (the launch window held
    // at least one of its exits), LAUNCH (bought under 30 min old, never held), OTHER; and by STOP vs other exits. A STOP
    // cohort whose after% stays strongly positive is still selling coins before they run; LAUNCH_HELD vs LAUNCH is the test
    // of LaunchWindow8379.
    val HORIZONS_MIN_8379 = intArrayOf(5, 15, 60)
    private const val PERSIST_KEY_8379 = "EXIT_REGRET_HORIZON_9483"
    private class Horizon8379(val mint: String, val key: String, val exitPx: Double, val closeMs: Long, var next: Int = 0)
    internal class HAgg8379 {
        var n = 0; var sumAfter = 0.0; var up = 0; var ran50 = 0
        fun add(after: Double) { n += 1; sumAfter += after; if (after > 0.0) up += 1; if (after >= 50.0) ran50 += 1 }
        fun encode(): String = "$n,$sumAfter,$up,$ran50"
        fun decode(s: String) { val f = s.split(','); if (f.size != 4) return
            n = f[0].toIntOrNull() ?: 0; sumAfter = f[1].toDoubleOrNull() ?: 0.0; up = f[2].toIntOrNull() ?: 0; ran50 = f[3].toIntOrNull() ?: 0 }
        fun line(): String = if (n == 0) "-" else "n=$n after=${"%+.1f".format(sumAfter / n)}% up=$up run50=$ran50"
    }
    private val horizons8379 = ConcurrentHashMap<String, Horizon8379>()
    private val hAgg8379 = ConcurrentHashMap<String, HAgg8379>()   // "cohort|class|5m"
    private val hLost8379 = AtomicLong(0)

    /** Pure: the horizon cohort of a close. */
    fun cohort8379(entryTokenAgeMs: Long?, heldByWindow: Boolean): String = when {
        heldByWindow -> "LAUNCH_HELD"
        entryTokenAgeMs != null && entryTokenAgeMs in 0L until com.lifecyclebot.engine.LaunchWindow8379.TOKEN_AGE_MS_8379 -> "LAUNCH"
        else -> "OTHER"
    }

    private fun trackHorizons8379(env: CanonicalFinalizedTradeBus6464.Envelope, exitPx: Double) {
        try {
            val hold = env.holdingTimeMs.coerceAtLeast(0L)
            val entryMs = env.atMs - hold
            val birth = try { CanonicalTokenBirthTime7440.resolve(env.mint, env.atMs)?.birthMs } catch (_: Throwable) { null }
            val held = try { com.lifecyclebot.engine.LaunchWindow8379.wasHeld8379(env.mint, env.atMs, hold + 60_000L) } catch (_: Throwable) { false }
            val cls = when (ExitEvidence9483.kind(family(env.exitReason))) {
                ExitEvidence9483.Kind.LOSS_STOP, ExitEvidence9483.Kind.SAFETY -> "STOP"
                else -> "EXIT"
            }
            horizons8379[env.tradeId] = Horizon8379(env.mint, "${cohort8379(birth?.let { entryMs - it }, held)}|$cls", exitPx, env.atMs)
            if (horizons8379.size > 400) horizons8379.entries.removeIf { env.atMs - it.value.closeMs > 3L * 3_600_000L }
        } catch (_: Throwable) {}
    }

    private val horizonTickLock9483 = Any()
    private fun tickHorizons8379(priceFor: (String) -> Double?, nowMs: Long, unpriced: MutableList<String>) {
        var booked = false
        for ((id, h) in horizons8379.entries) {
            // Skip every expired target before reading a price, even if a new mark is available.
            while (h.next < HORIZONS_MIN_8379.size) {
                val due = h.closeMs + HORIZONS_MIN_8379[h.next] * 60_000L
                if (nowMs < due || ExitEvidence9483.inWindow(nowMs, due, 5L * 60_000L)) break
                h.next++
                hLost8379.incrementAndGet()
            }
            if (h.next >= HORIZONS_MIN_8379.size) { horizons8379.remove(id, h); continue }
            val due = h.closeMs + HORIZONS_MIN_8379[h.next] * 60_000L
            if (nowMs < due) continue
            val px = horizonPrice(h.mint, due, nowMs, priceFor)
            if (px == null || ForwardReturnLabeler7731.basisSuspect7738(h.exitPx, px)) {
                if (px != null) { h.next += 1; hLost8379.incrementAndGet() } else unpriced.add(h.mint)
                continue
            }
            val change = (px / h.exitPx - 1.0) * 100.0
            if (!change.isFinite()) { h.next++; hLost8379.incrementAndGet(); continue }
            synchronized(this) { hAgg8379.getOrPut("${h.key}|${HORIZONS_MIN_8379[h.next]}m") { HAgg8379() }.add(change); horizonDirty9695 = true }
            h.next += 1; booked = true
            try { PipelineHealthCollector.labelInc("EXIT_REGRET_HORIZON_BOOKED_8379") } catch (_: Throwable) {}
        }
        if (booked) persist()
    }

    /** One report row per cohort|class: its 5 / 15 / 60 min after-exit read. */
    fun horizonLine8379(): String = synchronized(this) {
        hAgg8379.keys.map { it.substringBeforeLast('|') }.distinct().sorted().joinToString(" · ") { k ->
            "$k[" + HORIZONS_MIN_8379.joinToString(" ") { m -> "${m}m:" + (hAgg8379["$k|${m}m"]?.line() ?: "-") } + "]"
        }.ifBlank { "-" } + " pending=${horizons8379.size} lost=${hLost8379.get()}"
    }
    private val byLane = ConcurrentHashMap<String, Agg>()
    private val byFamily = ConcurrentHashMap<String, Agg>()
    private val offMarks = ConcurrentHashMap<String, Pair<Double, Long>>()
    private val recorded = AtomicLong(0)
    private val unresolvedLegs9483 = AtomicLong(0)
    private val noExitMark = AtomicLong(0)
    private val noEntryClock = AtomicLong(0)
    private val lost = AtomicLong(0)
    private val inFlight = AtomicBoolean(false)
    @Volatile private var lastFetchMs = 0L
    @Volatile private var loaded = false

    /** Pure: the exit family, the reason's leading upper-case words (TICK_PROFIT_LOCK_peak3_now1 -> TICK_PROFIT_LOCK). */
    fun family(reason: String): String =
        // V5.0.9462 — the per-coin exit's own reasons ("COINEXIT_9452_HARD_STOP_R8_-9PCT") read as their kind (HARD_STOP,
        // TAKE_PROFIT, STOP_FLOOR_TRAIL): the leading words stopped at "9452", so every one filed under COINEXIT, which is
        // neither a stop nor a profit family, and the exit that owns every live meme position taught the regret book nothing.
        lead9567(reason.removePrefix("COINEXIT_9452_")).ifBlank {
            // V5.0.9567 — a lower-case or symbol-led reason ("bot_shutdown", "manual", an emoji prefix) filed as UNKNOWN
            // (5.0.9561 capture: byExit UNKNOWN n=2); it now reads as its own words, upper-cased.
            lead9567(reason.trimStart { !it.isLetter() }.uppercase(java.util.Locale.US))
        }.ifBlank { "UNKNOWN" }

    private fun lead9567(reason: String): String =
        reason.split('_').takeWhile { w -> w.isNotEmpty() && w.all { it.isUpperCase() } }.take(4).joinToString("_")

    /** Single-sale compatibility calculation. The exit learner uses markedHold9493 with actual receipts. */
    fun holdPct(realizedPct: Double, exitPx: Double, laterPx: Double): Double =
        ((1.0 + realizedPct / 100.0) * (laterPx / exitPx) - 1.0) * 100.0

    // A nullable price alone cannot prove when it was observed. Both the horizon
    // and the close read their own original time boundaries, even on a delayed tick.
    private fun observedPrice(mint: String, from: Long, through: Long, now: Long, expected: Double? = null): Double? {
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null }
            ?: return null
        val at = ts.lastPriceUpdate
        val px = ts.lastPrice
        if (ts.mint != mint || (expected != null && expected != px) || at != ts.lastPriceUpdate || px != ts.lastPrice)
            return null
        return ExitObservationClock.price(px, at, from, through, now, MARK_MAX_AGE_MS_7752)
    }

    private fun horizonPrice(mint: String, due: Long, now: Long, priceFor: (String) -> Double?): Double? {
        val px = try { priceFor(mint) } catch (_: Throwable) { null }
        return px?.let { observedPrice(mint, due, now, now, it) }
            ?: offMarks[mint]?.let { ExitObservationClock.price(it.first, it.second, due, now, now, MARK_MAX_AGE_MS_7752) }
    }

    /** Called at the canonical publish of a terminal close. */
    fun onClose(env: CanonicalFinalizedTradeBus6464.Envelope, nowMs: Long = System.currentTimeMillis()) {
        if (!env.mode.equals("live", ignoreCase = true) || !env.terminal || !env.learningEligible ||
            env.proofState !in setOf("LIVE_FINALIZED", "LIVE_RECONCILED") ||
            env.positionId.isBlank() || env.tradeId.isBlank() || !env.realizedPnlSol.isFinite()) return
        if (nowMs - env.atMs !in 0L..FRESH_CLOSE_MS_7752) return
        // V5.0.9648 — the operator's sale of a bot-opened position is followed too, in its own books ([OPERATOR_EXIT_9648]).
        val operator9648 = ExitEvidence9483.operatorOutcome9648(env.exitReason, env.entrySource, env.realizedPnlSol, env.realizedReturnPct)
        if (env.mint.isBlank() || (!operator9648 && !ExitEvidence9483.eligibleOutcome(env.exitReason, env.realizedPnlSol, env.realizedReturnPct))) return
        val entryMs = ExitObservationClock.entryFor(env) ?: run { noEntryClock.incrementAndGet(); return }
        val exitPx = observedPrice(env.mint, entryMs, env.atMs, nowMs)
            ?: try {
                CanonicalPriceMarkRegistry6522.get(env.mint)?.let { m ->
                    ExitObservationClock.price(m.priceUsd.value.toDouble(), m.timestampMs, entryMs, env.atMs, nowMs, MARK_MAX_AGE_MS_7752)
                }
            } catch (_: Throwable) { null }
        if (exitPx == null) { noExitMark.incrementAndGet(); return }
        val held = env.atMs - entryMs
        if (operator9648) { /* the automatic exits' horizon cohorts stay the bot's own */ }
        else if (env.holdingTimeMs == held) trackHorizons8379(env, exitPx)
        else trackHorizons8379(env.copy(holdingTimeMs = held), exitPx)
        val due = maxOf(entryMs + HOLD_MS_7752, env.atMs + MIN_AFTER_CLOSE_MS_7752)
        pending[env.tradeId] = Pending(env.positionId, env.mint, CanonicalLaneIdentity6506.canonical(env.lane), if (operator9648) OPERATOR_EXIT_9648 else family(env.exitReason), env.realizedReturnPct, exitPx, due,
            env.exitReason, (held / 60_000L).toInt(), env.entrySetup, env.atMs, env.realizedPnlSol)
        pendingDirty9746 = true   // written by the next tick: no disk work on the sale's own path
        try { PipelineHealthCollector.labelInc("EXIT_REGRET_TRACKED_7752") } catch (_: Throwable) {}
    }

    /** Called from the loop with its fresh-price closure. */
    fun tick(priceFor: (String) -> Double?, nowMs: Long = System.currentTimeMillis()) {
        // V5.0.7897 — the exit cortex grades its hold/sell samples on the same clock.
        try { com.lifecyclebot.engine.cortex.CortexExit7897.tick(priceFor, nowMs) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.DecisionReasons8031.tick8031(priceFor, nowMs) } catch (_: Throwable) {}  // V5.0.8031
        try { com.lifecyclebot.engine.cortex.CortexTiming7900.tick(priceFor, nowMs) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.cortex.CortexInvariants7911.check(nowMs) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.market.LaunchTape7921.tick() } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.RentReclaimer7927.maybeRun() } catch (_: Throwable) {}
        ensureLoaded()
        if (pendingDirty9746) persistPending9746()
        val unpriced = ArrayList<String>()
        synchronized(horizonTickLock9483) { tickHorizons8379(priceFor, nowMs, unpriced) }
        if (pending.isEmpty()) { if (unpriced.isNotEmpty()) fetch(unpriced, nowMs); return }
        var eventSnapshot9678: List<EconomicEventSchema6464.Event>? = null
        var dirty9678 = false
        for ((id, p) in pending.entries) {
            if (nowMs < p.dueMs) continue
            val due = p.dueMs
            if (!ExitEvidence9483.inWindow(nowMs, due, LOST_GRACE_MS_7752)) {
                if (pending.remove(id, p)) {
                    pendingDirty9746 = true; lost.incrementAndGet()
                    receipt9483(p, nowMs, "EXPIRED")
                    try { PipelineHealthCollector.labelInc("EXIT_REGRET_LOST_MARK_7752") } catch (_: Throwable) {}
                }
                continue
            }
            val px = horizonPrice(p.mint, due, nowMs, priceFor)
            if (px == null) { unpriced.add(p.mint); continue }
            if (!pending.remove(id, p)) continue
            pendingDirty9746 = true
            if (ForwardReturnLabeler7731.basisSuspect7738(p.exitPx, px)) {
                lost.incrementAndGet()
                receipt9483(p, nowMs, "BASIS_SUSPECT")
                continue
            }
            val after = (px / p.exitPx - 1.0) * 100.0
            val snap = eventSnapshot9678 ?: try {
                EconomicEventSchema6464.snapshot().also { eventSnapshot9678 = it }
            } catch (_: Exception) { null }
            val cash: ExitEvidence9483.Cash9493? = try {
                if (snap != null) ExitEvidence9483.cash9493(p.positionId, p.mint, snap, operatorTerminal = p.family == OPERATOR_EXIT_9648, requireConfirmedLegs = true) else null
            } catch (_: Exception) { null }
            val share = cash?.finalShare
            val hold = cash?.let { ExitEvidence9483.markedHold9493(it, p.realizedSol, p.realizedPct, after, p.closedMs) }
            if (hold == null) {
                unresolvedLegs9483.incrementAndGet()
                receipt9483(p, nowMs, if (cash == null) "UNRESOLVED_LEGS" else "UNRESOLVED_CLOSE", share, after)
                continue
            }
            receipt9483(p, nowMs, "MARK_ONLY", share, after, hold)
            val kind = ExitEvidence9483.kind(p.family)
            if (p.family == OPERATOR_EXIT_9648) {
                // V5.0.9648 — a demonstration is booked in the operator's books only: it never moves the bot's own lane,
                // family, stop or profit regret, and the sell optimiser is not told an automatic strategy made this sale.
                synchronized(this) {
                    byFamily.getOrPut(OPERATOR_EXIT_9648) { Agg() }.add(p.realizedPct, hold, after)
                    byLane.getOrPut("${p.lane}|$OPERATOR_EXIT_9648") { Agg() }.add(p.realizedPct, hold, after)
                    if (p.realizedPct > 0.0) {
                        byFamily.getOrPut(OPERATOR_GREEN_9648) { Agg() }.add(p.realizedPct, hold, after)
                        byLane.getOrPut("${p.lane}|$OPERATOR_GREEN_9648") { Agg() }.add(p.realizedPct, hold, after)
                    }
                }
                recorded.incrementAndGet()
                try { PipelineHealthCollector.labelInc("OPERATOR_SALE_GRADED_9648") } catch (_: Throwable) {}
                dirty9678 = true; aggDirty9695 = true
                continue
            }
            synchronized(this) {
                byLane.getOrPut(p.lane) { Agg() }.add(p.realizedPct, hold, after)
                byFamily.getOrPut(p.family) { Agg() }.add(p.realizedPct, hold, after)
                if (kind == ExitEvidence9483.Kind.LOSS_STOP)
                    byLane.getOrPut("${p.lane}|$ORDINARY_STOP_7948") { Agg() }.add(p.realizedPct, hold, after)
                if (p.family == "UNDERWATER_TIME_STOP")
                    byLane.getOrPut("${p.lane}|UNDERWATER_TIME_STOP") { Agg() }.add(p.realizedPct, hold, after)
                if (kind == ExitEvidence9483.Kind.PROFIT)
                    byLane.getOrPut("${p.lane}|$PROFIT_8486") { Agg() }.add(p.realizedPct, hold, after)
            }
            recorded.incrementAndGet()
            // V5.0.7884 — the exit-strategy learner gets the measured after-exit truth.
            try {
                com.lifecyclebot.v3.scoring.SellOptimizationAI.recordExitOutcome(
                    strategy = com.lifecyclebot.v3.scoring.SellOptimizationAI.strategyForReason7884(p.reason),
                    exitPnlPct = p.realizedPct, wouldHaveBeen = hold,
                    tokenType = p.lane.ifBlank { "STANDARD" }, holdTimeMinutes = p.holdMin,
                )
            } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("EXIT_REGRET_BOOKED_7752") } catch (_: Throwable) {}
            dirty9678 = true; aggDirty9695 = true
        }
        if (dirty9678) persist()
        if (pendingDirty9746) persistPending9746()
        if (unpriced.isNotEmpty()) fetch(unpriced, nowMs)
    }

    private fun fetch(mints: List<String>, nowMs: Long) {
        if (nowMs - lastFetchMs < FETCH_GAP_MS_7752 || !inFlight.compareAndSet(false, true)) return
        lastFetchMs = nowMs
        try {
            Thread({
                try {
                    // A slow request initiated before another lot's horizon cannot
                    // become that lot's post-horizon observation by completing late.
                    val requestedAt = System.currentTimeMillis()
                    val got = com.lifecyclebot.engine.sell.PriceResolverFallback.jupiterBatchPrices7737(mints.distinct().take(50))
                    val at = System.currentTimeMillis()
                    for ((m, px) in got) offMarks[m] = px to requestedAt
                    offMarks.entries.removeIf { at - it.value.second > MARK_MAX_AGE_MS_7752 }
                } catch (_: Throwable) {
                } finally { inFlight.set(false) }
            }, "exit-regret-7752").apply { isDaemon = true }.start()
        } catch (_: Throwable) { inFlight.set(false) }
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            try {
                val o = org.json.JSONObject(LearningPersistence.load(PERSIST_KEY_7752) ?: "{}")
                o.optJSONObject("lane")?.let { j -> for (k in j.keys()) byLane.getOrPut(k) { Agg() }.decode(j.optString(k)) }
                o.optJSONObject("family")?.let { j -> for (k in j.keys()) byFamily.getOrPut(k) { Agg() }.decode(j.optString(k)) }
            } catch (_: Throwable) {}
            try {
                val h = org.json.JSONObject(LearningPersistence.load(PERSIST_KEY_8379) ?: "{}")
                for (k in h.keys()) hAgg8379.getOrPut(k) { HAgg8379() }.decode(h.optString(k))
            } catch (_: Throwable) {}
            try { restorePending9746(LearningPersistence.load(PENDING_KEY_9746), System.currentTimeMillis()) } catch (_: Throwable) {}
        }
    }

    @Volatile private var aggDirty9695 = true
    @Volatile private var horizonDirty9695 = true

    private fun persist() {
        if (aggDirty9695) {
            try {
                val o = org.json.JSONObject()
                synchronized(this) {
                    o.put("lane", org.json.JSONObject().also { j -> byLane.forEach { (k, a) -> j.put(k, a.encode()) } })
                    o.put("family", org.json.JSONObject().also { j -> byFamily.forEach { (k, a) -> j.put(k, a.encode()) } })
                    aggDirty9695 = false
                }
                LearningPersistence.save(PERSIST_KEY_7752, o.toString())
            } catch (_: Throwable) {}
        }
        if (horizonDirty9695) {
            try {
                val h = org.json.JSONObject()
                synchronized(this) {
                    hAgg8379.forEach { (k, a) -> h.put(k, a.encode()) }
                    horizonDirty9695 = false
                }
                LearningPersistence.save(PERSIST_KEY_8379, h.toString())
            } catch (_: Throwable) {}
        }
    }

    // ── V5.0.7877 §THE_EXITS_LEARN_FROM_WHAT_HAPPENED_AFTER ──
    //
    // Operator: "ensure we are capturing that 60% post sell runs the bot is
    // missing ... the bot is meant to see these things and automatically change
    // itself in real time." 5.0.7876: HARD_STOP n=48 realised -5.2% while
    // holding to sixty minutes would have returned +21.2% (price +24.9% after
    // our exit, hold beat the stop 21/48); MEME n=51 realised -9.2% vs hold
    // +16.2%. This file measured that and changed nothing. It now steers:
    //   * stopMultFor(lane): the stop widens when the stops that fired on this
    //     lane were
    //     followed by the price running; it tightens slightly when they saved
    //     money. Bounded [STOP_MULT_MIN, STOP_MULT_MAX]; every lane hard floor
    //     and catastrophe exit still applies downstream.
    //   * underwaterHoldMs(lane): the 45-minute underwater time stop waits out
    //     the hour when underwater exits were followed by recovery.
    // Both re-read the live aggregates on every call, so each booked label
    // moves them; nothing is fixed at build time.
    private const val REGRET_MIN_N_7877 = 10
    const val STOP_MULT_MIN_7877 = 0.90
    const val STOP_MULT_MAX_7877 = 1.50
    private const val UNDERWATER_EXTENDED_MS_7877 = 120L * 60_000L

    data class Read7877(val n: Int, val meanRealized: Double, val meanHold: Double, val meanAfter: Double, val holdBeatShare: Double)

    private fun read(a: Agg?): Read7877? =
        if (a == null || a.n <= 0) null
        else Read7877(a.n, a.sumRealized / a.n, a.sumHold / a.n, a.sumAfter / a.n, a.holdBeat.toDouble() / a.n)

    /** Pure: the stop multiplier a regret read justifies (1.0 = no evidence either way). */
    fun stopMult7877(r: Read7877?): Double {
        if (r == null || r.n < REGRET_MIN_N_7877) return 1.0
        if (r.holdBeatShare >= 0.40 && r.meanAfter >= 5.0 && r.meanHold > r.meanRealized) {
            return (1.0 + r.meanAfter / 50.0).coerceIn(1.0, STOP_MULT_MAX_7877)
        }
        if (r.meanAfter <= -5.0 && r.holdBeatShare < 0.30) return STOP_MULT_MIN_7877
        return 1.0
    }

    /** Pure: true when exits of this kind were followed by the position recovering. */
    fun holdingPaid7877(r: Read7877?): Boolean =
        r != null && r.n >= REGRET_MIN_N_7877 && r.holdBeatShare >= 0.40 && r.meanHold > r.meanRealized && r.meanAfter > 0.0

    private fun familyRead(vararg families: String): Read7877? {
        ensureLoaded()
        return synchronized(this) {
            val parts = families.mapNotNull { byFamily[it] }.filter { it.n > 0 }
            if (parts.isEmpty()) null else {
                val m = Agg()
                for (p in parts) { m.n += p.n; m.sumRealized += p.sumRealized; m.sumHold += p.sumHold; m.sumAfter += p.sumAfter; m.holdBeat += p.holdBeat }
                read(m)
            }
        }
    }

    // ── V5.0.9648 §THE_OPERATORS_SALES_TEACH_THE_BANK — owner, 21 Dec: "the manual sells must teach the bot".
    //    5.0.9645 report, 7 days: the operator's 7 sales of bot-opened positions that reached +20 % banked a mean +96 % of a
    //    +112 % peak (+0.2018 SOL); the bot's 25 own exits of such runs banked +14 % of +40 % (+0.0518 SOL). Every bot exit
    //    (profit lock, runner trail, runner bank) sells only after a give-back; the operator sells while the coin is up.
    //    This file dropped every manual close (ExitEvidence9483.eligibleOutcome), so none of those sales was ever followed.
    //    A manual sale of a position the bot opened is now followed like any exit, in books of its own: what the coin did
    //    by the hour, and whether holding would have beaten the sale. When at least [OPERATOR_MIN_N_9648] graded sales show
    //    the operator's sale beat holding, RunnerBank9499 banks its quarter of an untouched runner at the level the
    //    operator's green sales of that lane took (all lanes until the lane has [OPERATOR_MIN_TAKES_9648]), bounded to
    //    +25..+100 % net. Tape replay (one hour, 49 launches, current floor and 15 % stop on every arm): banking a quarter
    //    when +25 / +50 / +100 % prints returned +15.7 / +16.8 / +16.3 % a trade against +15.0 % without it.
    //    The operator's books never enter the bot's own regret (lane, family, stop and profit multipliers are unchanged),
    //    and nothing here changes a stop, a floor or the remaining three quarters.
    internal const val OPERATOR_EXIT_9648 = "OPERATOR_EXIT"
    internal const val OPERATOR_GREEN_9648 = "OPERATOR_GREEN"
    const val OPERATOR_MIN_N_9648 = 5
    const val OPERATOR_MIN_TAKES_9648 = 2

    /** Pure: the net % at which the operator's graded sales say to bank into strength, or null while they prove nothing. */
    fun operatorTakePct9648(all: Read7877?, green: Read7877?, laneGreen: Read7877?): Double? {
        if (all == null || all.n < OPERATOR_MIN_N_9648 || green == null || green.n < OPERATOR_MIN_TAKES_9648) return null
        if (!(all.meanHold <= all.meanRealized) || all.holdBeatShare >= 0.5) return null
        val src = if (laneGreen != null && laneGreen.n >= OPERATOR_MIN_TAKES_9648) laneGreen else green
        return src.meanRealized.takeIf { it.isFinite() && it > 0.0 }?.coerceIn(com.lifecyclebot.engine.RunnerBank9499.ARM, 100.0)   // from the bank's own arm to +100 % net
    }

    /** RunnerBank9499: the taught bank level for [lane], or null. */
    fun operatorTakeFor9648(lane: String?): Double? = try {
        ensureLoaded()
        synchronized(this) {
            operatorTakePct9648(read(byFamily[OPERATOR_EXIT_9648]), read(byFamily[OPERATOR_GREEN_9648]),
                read(byLane["${CanonicalLaneIdentity6506.canonical(lane.orEmpty())}|$OPERATOR_GREEN_9648"]))
        }
    } catch (_: Throwable) { null }

    fun operatorLine9648(): String = try {
        ensureLoaded()
        synchronized(this) {
            val a = byFamily[OPERATOR_EXIT_9648]; val g = byFamily[OPERATOR_GREEN_9648]
            "operatorSales9648{" + (if (a == null || a.n == 0) "graded=0" else a.line("all")) + " " + (if (g == null || g.n == 0) "green=0" else g.line("green")) +
                " takeAt=" + (operatorTakePct9648(read(a), read(g), null)?.let { "%+.0f%%".format(it) } ?: "unproven(need ${OPERATOR_MIN_N_9648} graded, sale beating hold)") + "}"
        }
    } catch (_: Throwable) { "operatorSales9648{-}" }

    /** Pure: is this exit family a stop (loss-side) exit? */
    fun isStopFamily7925(f: String): Boolean =
        f.contains("STOP") || f.endsWith("SL") || f.contains("_SL_") || f.contains("FLOOR") || f.startsWith("EARLY_CUT") || f.contains("CATASTROPHE")

    /**
     * Ordinary stops learn from the owning lane. No other lane, safety exit or trail supplies missing evidence.
     */
    fun stopMultFor(lane: String): Double = try {
        ensureLoaded()
        val l = CanonicalLaneIdentity6506.canonical(lane)
        val r = synchronized(this) { read(byLane["$l|$ORDINARY_STOP_7948"]) }
        val m = stopMult7948(r)
        if (m != 1.0) {
            try { PipelineHealthCollector.labelInc(if (m > 1.0) "EXIT_REGRET_STOP_WIDENED_7877" else "EXIT_REGRET_STOP_TIGHTENED_7877") } catch (_: Throwable) {}
        }
        m
    } catch (_: Throwable) { 1.0 }

    // ── V5.0.7948 §MEASURED_ROOM_FOR_ORDINARY_STOPS ──
    //
    // 5.0.7947 live: HARD_STOP n=27 realised -2.2% while the 60-minute hold read
    // -0.1%; MEME stops n=19 realised -2.4% vs hold +1.5%; RUG_DRAIN n=3 -29.7%
    // vs hold -44.8%. The 7877 widening needed the price to run +5% after the
    // stop, so stops that each gave away 2-4 points before a recovery never moved.
    // An ordinary stop whose measured hold beat it (on [REGRET_MIN_N_7877]+ exits,
    // in at least 40% of them, with the price higher after the exit) now gets room
    // in proportion to the measured gap: +10% stop distance per point the hold
    // beat the stop, inside the same [1.0, STOP_MULT_MAX_7877] bound. StopAuthority7887
    // still clamps the result under the catastrophe line, and rug / catastrophe /
    // hard-floor exits stay instant: they are not stop-multiplied and do not steer it.
    private const val ORDINARY_STOP_7948 = "ORDSTOP"
    private const val ROOM_PER_POINT_7948 = 10.0

    /** Pure: a catastrophic exit family (rug, drain, catastrophe, hard floor) — never given room. */
    fun isCatastrophicFamily7948(f: String): Boolean =
        f.contains("CATASTROPH") || f.contains("RUG") || f.contains("DRAIN") || f.contains("HARD_FLOOR")

    /** Pure: the 7877 multiplier, widened by the measured hold-over-stop gap when holding demonstrably paid. */
    fun stopMult7948(r: Read7877?): Double {
        val base = stopMult7877(r)
        if (r == null || r.n < REGRET_MIN_N_7877) return base
        val gap = r.meanHold - r.meanRealized
        if (!gap.isFinite() || gap <= 0.0 || r.holdBeatShare < 0.40 || !(r.meanAfter > 0.0)) return base
        return maxOf(base, (1.0 + gap / ROOM_PER_POINT_7948).coerceIn(1.0, STOP_MULT_MAX_7877))
    }

    // ── V5.0.7888 — the same evidence for PROFIT exits ──
    // The 7877 steering covered stops only. When the trails / profit locks /
    // take-profits that fired were followed by the price running on (the
    // "60% post-sell runs"), the lane's targets widen; when they sold into a
    // drop, they tighten a little. Applied to LaneExitTuner.getTpMult in LIVE,
    // which every specialist lane's target already reads.
    /** Read this lane alone. The combined family read is for the report with no lane requested. */
    fun profitMultFor7888(lane: String? = null): Double = try {
        ensureLoaded()
        val r = synchronized(this) {
            if (lane != null) read(byLane["${CanonicalLaneIdentity6506.canonical(lane)}|$PROFIT_8486"])
            else familyRead(*byFamily.keys.filter { ExitEvidence9483.kind(it) == ExitEvidence9483.Kind.PROFIT }.toTypedArray())
        }
        profitMult8486(r)
    } catch (_: Throwable) { 1.0 }

    private const val PROFIT_8486 = "PROFIT"
    const val PROFIT_MULT_MAX_8486 = 1.8

    /** Pure (V5.0.8486): the target multiplier a profit-exit regret read justifies. */
    fun profitMult8486(r: Read7877?): Double {
        val base = stopMult7877(r)
        if (r == null || r.n < REGRET_MIN_N_7877) return base
        val gap = r.meanHold - r.meanRealized
        if (!gap.isFinite() || gap <= 0.0 || r.holdBeatShare < 0.40 || !(r.meanAfter > 0.0)) return base
        return maxOf(base, (1.0 + gap / ROOM_PER_POINT_7948).coerceIn(1.0, PROFIT_MULT_MAX_8486))
    }

    /** The underwater time-stop horizon for [lane]: extended when underwater exits were followed by recovery. */
    fun underwaterHoldMs(lane: String, defaultMs: Long): Long = try {
        ensureLoaded()
        val l = CanonicalLaneIdentity6506.canonical(lane)
        val r = synchronized(this) { read(byLane["$l|UNDERWATER_TIME_STOP"]) }
        if (holdingPaid7877(r)) {
            try { PipelineHealthCollector.labelInc("EXIT_REGRET_UNDERWATER_EXTENDED_7877") } catch (_: Throwable) {}
            maxOf(defaultMs, UNDERWATER_EXTENDED_MS_7877)
        } else defaultMs
    } catch (_: Throwable) { defaultMs }

    fun statusLine(): String {
        ensureLoaded()
        return synchronized(this) {
            "tracked=${pending.size} booked=${recorded.get()} noExitMark=${noExitMark.get()} noEntryClock=${noEntryClock.get()} lost=${lost.get()} unresolvedLegs9483=${unresolvedLegs9483.get()}\n" +
                "      afterExit8379: ${horizonLine8379()}\n" +
                "      ${try { com.lifecyclebot.engine.LaunchWindow8379.statusLine8379() } catch (_: Throwable) { "launchWindow8379=-" }}\n" +
                "      byExit: ${byFamily.entries.sortedByDescending { it.value.n }.take(8).joinToString(" · ") { it.value.line(it.key) }.ifBlank { "-" }}\n" +
                "      byLane: ${byLane.entries.sortedByDescending { it.value.n }.take(8).joinToString(" · ") { it.value.line(it.key) }.ifBlank { "-" }}\n" +
                "      steering7877: stopMult[HARD_STOP-family]=${"%.2f".format(stopMult7877(familyRead("HARD_STOP", "STRICT_SL", "RAPID_CATASTROPHE_STOP", "STOP_LOSS", "STRUCTURE_STOP")))} underwaterExtended=${holdingPaid7877(familyRead("UNDERWATER_TIME_STOP"))}\n" +
                "      steering7888: targetMult[profit-family]=${"%.2f".format(profitMultFor7888())}\n" +
                "      read: after = later mark change, hold = estimated return moving only final proceeds, no fill assumed" +
                recent9483.joinToString("") { "\n      exitEvidence9483 $it" }
        }
    }
}
