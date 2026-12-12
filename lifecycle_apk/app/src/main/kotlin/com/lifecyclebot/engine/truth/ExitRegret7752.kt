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
 * Grouped by lane and by exit family. A family whose mean after% is strongly
 * positive cuts winners; one whose after% is strongly negative saved money.
 * Field Manual §8: "Cut losers quickly and let winners run" — this is how the
 * bot checks which of its exits do which. Read only; it changes no exit.
 */
object ExitRegret7752 {
    private const val HOLD_MS_7752 = 60L * 60_000L
    private const val MIN_AFTER_CLOSE_MS_7752 = 15L * 60_000L
    private const val LOST_GRACE_MS_7752 = 20L * 60_000L
    internal const val FRESH_CLOSE_MS_7752 = 10L * 60_000L
    private const val MARK_MAX_AGE_MS_7752 = 2L * 60_000L
    private const val FETCH_GAP_MS_7752 = 20_000L
    private const val PERSIST_KEY_7752 = "EXIT_REGRET_7752"

    private class Pending(val mint: String, val lane: String, val family: String, val realizedPct: Double, val exitPx: Double, val dueMs: Long,
        val reason: String = "", val holdMin: Int = 0)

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
    private const val PERSIST_KEY_8379 = "EXIT_REGRET_HORIZON_8379"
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
            val cls = if (isStopFamily7925(family(env.exitReason))) "STOP" else "EXIT"
            horizons8379[env.tradeId] = Horizon8379(env.mint, "${cohort8379(birth?.let { entryMs - it }, held)}|$cls", exitPx, env.atMs)
            if (horizons8379.size > 400) horizons8379.entries.removeIf { env.atMs - it.value.closeMs > 3L * 3_600_000L }
        } catch (_: Throwable) {}
    }

    private fun tickHorizons8379(priceFor: (String) -> Double?, nowMs: Long, unpriced: MutableList<String>) {
        var booked = false
        for ((id, h) in horizons8379.entries.toList()) {
            if (h.next >= HORIZONS_MIN_8379.size) { horizons8379.remove(id); continue }
            val due = h.closeMs + HORIZONS_MIN_8379[h.next] * 60_000L
            if (nowMs < due) continue
            val px = (try { priceFor(h.mint) } catch (_: Throwable) { null })?.takeIf { it.isFinite() && it > 0.0 }
                ?: offMarks[h.mint]?.takeIf { nowMs - it.second <= MARK_MAX_AGE_MS_7752 }?.first
            if (px == null || ForwardReturnLabeler7731.basisSuspect7738(h.exitPx, px)) {
                if (px != null || nowMs - due > 5L * 60_000L) { h.next += 1; hLost8379.incrementAndGet() } else unpriced.add(h.mint)
                continue
            }
            synchronized(this) { hAgg8379.getOrPut("${h.key}|${HORIZONS_MIN_8379[h.next]}m") { HAgg8379() }.add((px / h.exitPx - 1.0) * 100.0) }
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
    private val noExitMark = AtomicLong(0)
    private val lost = AtomicLong(0)
    private val inFlight = AtomicBoolean(false)
    @Volatile private var lastFetchMs = 0L
    @Volatile private var loaded = false

    /** Pure: the exit family, the reason's leading upper-case words (TICK_PROFIT_LOCK_peak3_now1 -> TICK_PROFIT_LOCK). */
    fun family(reason: String): String =
        // V5.0.9462 — the per-coin exit's own reasons ("COINEXIT_9452_HARD_STOP_R8_-9PCT") read as their kind (HARD_STOP,
        // TAKE_PROFIT, STOP_FLOOR_TRAIL): the leading words stopped at "9452", so every one filed under COINEXIT, which is
        // neither a stop nor a profit family, and the exit that owns every live meme position taught the regret book nothing.
        reason.removePrefix("COINEXIT_9452_").split('_').takeWhile { w -> w.isNotEmpty() && w.all { it.isUpperCase() } }.take(4).joinToString("_").ifBlank { "UNKNOWN" }

    /** Pure: what holding from entry to [laterPx] would have returned, given the realised return at [exitPx]. */
    fun holdPct(realizedPct: Double, exitPx: Double, laterPx: Double): Double =
        ((1.0 + realizedPct / 100.0) * (laterPx / exitPx) - 1.0) * 100.0

    /** Called at the canonical publish of a terminal close. */
    fun onClose(env: CanonicalFinalizedTradeBus6464.Envelope, nowMs: Long = System.currentTimeMillis()) {
        if (!env.mode.equals("live", ignoreCase = true)) return
        if (nowMs - env.atMs !in 0L..FRESH_CLOSE_MS_7752) return
        if (!env.realizedReturnPct.isFinite() || env.mint.isBlank()) return
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[env.mint] } catch (_: Throwable) { null }
        val exitPx = ts?.takeIf { it.lastPrice.isFinite() && it.lastPrice > 0.0 && nowMs - it.lastPriceUpdate <= MARK_MAX_AGE_MS_7752 }?.lastPrice
            ?: try {
                val m = CanonicalPriceMarkRegistry6522.get(env.mint)
                if (m == null || nowMs - m.timestampMs > MARK_MAX_AGE_MS_7752) null else m.priceUsd.value.toDouble().takeIf { it.isFinite() && it > 0.0 }
            } catch (_: Throwable) { null }
        if (exitPx == null) { noExitMark.incrementAndGet(); return }
        trackHorizons8379(env, exitPx)   // V5.0.8379
        val entryMs = env.atMs - env.holdingTimeMs.coerceAtLeast(0L)
        val due = maxOf(entryMs + HOLD_MS_7752, env.atMs + MIN_AFTER_CLOSE_MS_7752)
        pending[env.tradeId] = Pending(env.mint, CanonicalLaneIdentity6506.canonical(env.lane), family(env.exitReason), env.realizedReturnPct, exitPx, due,
            env.exitReason, (env.holdingTimeMs.coerceAtLeast(0L) / 60_000L).toInt())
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
        val unpriced = ArrayList<String>()
        tickHorizons8379(priceFor, nowMs, unpriced)   // V5.0.8379
        if (pending.isEmpty()) { if (unpriced.isNotEmpty()) fetch(unpriced, nowMs); return }
        for ((id, p) in pending.entries.toList()) {
            if (nowMs < p.dueMs) continue
            val px = (try { priceFor(p.mint) } catch (_: Throwable) { null })?.takeIf { it.isFinite() && it > 0.0 }
                ?: offMarks[p.mint]?.takeIf { nowMs - it.second <= MARK_MAX_AGE_MS_7752 }?.first
            if (px == null) {
                if (nowMs - p.dueMs > LOST_GRACE_MS_7752) {
                    pending.remove(id); lost.incrementAndGet()
                    try { PipelineHealthCollector.labelInc("EXIT_REGRET_LOST_MARK_7752") } catch (_: Throwable) {}
                } else unpriced.add(p.mint)
                continue
            }
            if (ForwardReturnLabeler7731.basisSuspect7738(p.exitPx, px)) { pending.remove(id); continue }
            val after = (px / p.exitPx - 1.0) * 100.0
            val hold = holdPct(p.realizedPct, p.exitPx, px)
            synchronized(this) {
                byLane.getOrPut(p.lane) { Agg() }.add(p.realizedPct, hold, after)
                byFamily.getOrPut(p.family) { Agg() }.add(p.realizedPct, hold, after)
                // V5.0.7925 — the lane's STOP exits on their own: the stop multiplier reads these.
                if (isStopFamily7925(p.family)) byLane.getOrPut("${p.lane}|STOP") { Agg() }.add(p.realizedPct, hold, after)
                // V5.0.7948 — the lane's ordinary (non-catastrophic) stops on their own: their room is learned apart from rug exits.
                if (isStopFamily7925(p.family) && !isCatastrophicFamily7948(p.family)) byLane.getOrPut("${p.lane}|$ORDINARY_STOP_7948") { Agg() }.add(p.realizedPct, hold, after)
                // V5.0.8486 — the lane's PROFIT exits on their own: each lane's targets learn from its own sells.
                if (isProfitFamily7888(p.family)) byLane.getOrPut("${p.lane}|$PROFIT_8486") { Agg() }.add(p.realizedPct, hold, after)
            }
            pending.remove(id)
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
            persist()
        }
        if (unpriced.isNotEmpty()) fetch(unpriced, nowMs)
    }

    private fun fetch(mints: List<String>, nowMs: Long) {
        if (nowMs - lastFetchMs < FETCH_GAP_MS_7752 || !inFlight.compareAndSet(false, true)) return
        lastFetchMs = nowMs
        try {
            Thread({
                try {
                    val got = com.lifecyclebot.engine.sell.PriceResolverFallback.jupiterBatchPrices7737(mints.distinct().take(50))
                    val at = System.currentTimeMillis()
                    for ((m, px) in got) offMarks[m] = px to at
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
                val o = org.json.JSONObject(LearningPersistence.load(PERSIST_KEY_7752) ?: return)
                o.optJSONObject("lane")?.let { j -> for (k in j.keys()) byLane.getOrPut(k) { Agg() }.decode(j.optString(k)) }
                o.optJSONObject("family")?.let { j -> for (k in j.keys()) byFamily.getOrPut(k) { Agg() }.decode(j.optString(k)) }
            } catch (_: Throwable) {}
            try {
                val h = org.json.JSONObject(LearningPersistence.load(PERSIST_KEY_8379) ?: "{}")
                for (k in h.keys()) hAgg8379.getOrPut(k) { HAgg8379() }.decode(h.optString(k))
            } catch (_: Throwable) {}
        }
    }

    private fun persist() {
        try {
            val o = org.json.JSONObject()
            synchronized(this) {
                o.put("lane", org.json.JSONObject().also { j -> byLane.forEach { (k, a) -> j.put(k, a.encode()) } })
                o.put("family", org.json.JSONObject().also { j -> byFamily.forEach { (k, a) -> j.put(k, a.encode()) } })
            }
            LearningPersistence.save(PERSIST_KEY_7752, o.toString())
        } catch (_: Throwable) {}
        try {
            val h = org.json.JSONObject()
            synchronized(this) { hAgg8379.forEach { (k, a) -> h.put(k, a.encode()) } }
            LearningPersistence.save(PERSIST_KEY_8379, h.toString())
        } catch (_: Throwable) {}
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
    //     lane (or, while the lane is thin, stop-family exits overall) were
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

    private fun laneRead(lane: String): Read7877? {
        ensureLoaded()
        val l = CanonicalLaneIdentity6506.canonical(lane)
        return synchronized(this) { read(byLane[l]) }
    }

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

    /** Pure: is this exit family a stop (loss-side) exit? */
    fun isStopFamily7925(f: String): Boolean =
        f.contains("STOP") || f.endsWith("SL") || f.contains("_SL_") || f.contains("FLOOR") || f.startsWith("EARLY_CUT") || f.contains("CATASTROPHE")

    /**
     * LIVE stop multiplier for [lane]: the lane's own STOP exits' regret when it has
     * enough of them, else stop-family regret across lanes. V5.0.7925: the own-lane
     * read used to aggregate every exit (trails, profit locks, TPs, time stops), so a
     * lane whose profit trails sold early widened its STOPS.
     */
    fun stopMultFor(lane: String): Double = try {
        val (ordinary, own) = run {
            ensureLoaded()
            val l = CanonicalLaneIdentity6506.canonical(lane)
            synchronized(this) { read(byLane["$l|$ORDINARY_STOP_7948"]) to read(byLane["$l|STOP"]) }
        }
        // V5.0.7948 — the lane's ordinary stops first, then all its stops, then the ordinary
        // stop families across lanes; catastrophe exits do not steer ordinary room.
        val r = when {
            ordinary != null && ordinary.n >= REGRET_MIN_N_7877 -> ordinary
            own != null && own.n >= REGRET_MIN_N_7877 -> own
            else -> familyRead(*ORDINARY_STOP_FAMILIES_7948)
        }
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
    private val ORDINARY_STOP_FAMILIES_7948 = arrayOf("HARD_STOP", "STRICT_SL", "STOP_LOSS", "STRUCTURE_STOP")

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
    private fun isProfitFamily7888(f: String): Boolean =
        f.contains("PROFIT") || f.contains("TRAIL") || f.contains("TAKE") || f.startsWith("TP") ||
            f.contains("PEAK") || f.contains("BANK") || f.contains("GIVEBACK") || f.contains("TARGET")

    /**
     * LIVE target multiplier from profit-exit regret (1.0 = no evidence either way).
     * V5.0.8486 — per lane and in proportion: [lane]'s own profit exits once it has [REGRET_MIN_N_7877] of them (else all
     * lanes'), and targets widen by the measured gap the hold beat the sale (+10 % target per point, up to
     * [PROFIT_MULT_MAX_8486]) — as the 7948 stop room does — instead of the 7877 step that needed the price +5 % after the
     * sale and stopped at 1.5x. Sales into a drop still tighten (0.9x). Every target stays a learned, moving number.
     */
    fun profitMultFor7888(lane: String? = null): Double = try {
        ensureLoaded()
        val r = synchronized(this) {
            val own = lane?.let { read(byLane["${CanonicalLaneIdentity6506.canonical(it)}|$PROFIT_8486"]) }
            if (own != null && own.n >= REGRET_MIN_N_7877) own else {
                val parts = byFamily.entries.filter { isProfitFamily7888(it.key) && it.value.n > 0 }.map { it.value }
                if (parts.isEmpty()) null else {
                    val m = Agg()
                    for (p in parts) { m.n += p.n; m.sumRealized += p.sumRealized; m.sumHold += p.sumHold; m.sumAfter += p.sumAfter; m.holdBeat += p.holdBeat }
                    read(m)
                }
            }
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
        val own = laneRead(lane)
        val r = if (own != null && own.n >= REGRET_MIN_N_7877) own else familyRead("UNDERWATER_TIME_STOP")
        if (holdingPaid7877(r)) {
            try { PipelineHealthCollector.labelInc("EXIT_REGRET_UNDERWATER_EXTENDED_7877") } catch (_: Throwable) {}
            maxOf(defaultMs, UNDERWATER_EXTENDED_MS_7877)
        } else defaultMs
    } catch (_: Throwable) { defaultMs }

    fun statusLine(): String {
        ensureLoaded()
        return synchronized(this) {
            "tracked=${pending.size} booked=${recorded.get()} noExitMark=${noExitMark.get()} lost=${lost.get()}\n" +
                "      afterExit8379: ${horizonLine8379()}\n" +
                "      ${try { com.lifecyclebot.engine.LaunchWindow8379.statusLine8379() } catch (_: Throwable) { "launchWindow8379=-" }}\n" +
                "      byExit: ${byFamily.entries.sortedByDescending { it.value.n }.take(8).joinToString(" · ") { it.value.line(it.key) }.ifBlank { "-" }}\n" +
                "      byLane: ${byLane.entries.sortedByDescending { it.value.n }.take(8).joinToString(" · ") { it.value.line(it.key) }.ifBlank { "-" }}\n" +
                "      steering7877: stopMult[HARD_STOP-family]=${"%.2f".format(stopMult7877(familyRead("HARD_STOP", "STRICT_SL", "RAPID_CATASTROPHE_STOP", "STOP_LOSS", "STRUCTURE_STOP")))} underwaterExtended=${holdingPaid7877(familyRead("UNDERWATER_TIME_STOP"))}\n" +
                "      steering7888: targetMult[profit-family]=${"%.2f".format(profitMultFor7888())}\n" +
                "      read: after>0 = the price kept rising after we sold (exit cut a winner); hold>realized = holding to 60m would have paid more"
        }
    }
}
