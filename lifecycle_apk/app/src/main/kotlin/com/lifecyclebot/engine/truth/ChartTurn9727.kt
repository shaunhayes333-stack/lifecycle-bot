package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9727 §A_COIN_THAT_TURNS_IS_JUDGED_THEN — repair order of 24 Dec, P1-02 "re-evaluate when market structure changes" and
 * P1-03 "identify recovery, reclaim". A LIVE coin refused on its own chart (falling, flat at its high, dumping, past its top, its
 * move spent) waited for its next scheduled pass, a median 45 s and often minutes later, so a coin that turned up was bought late
 * or not at all. Now the trade that turns its own tape GREEN (ChartDirection9607's one definition) runs its full pass at once.
 * Nothing is bought here and no refusal is lifted: the pass reads the coin afresh and every gate stands. Each refusal buys one
 * wake, at most [MAX_WAKES] per coin inside [WINDOW_MS], and a refusal older than the window has lapsed.
 */
object ChartTurn9727 {
    const val ORIGIN = "CHART_TURN_9727"
    internal const val WINDOW_MS = 30 * 60_000L
    internal const val MAX_WAKES = 6
    /** A tape is read again at most this often per waiting coin; a print stream is far denser. */
    internal const val READ_GAP_MS = 500L
    /** The coin's own refusal is this old before a print may wake it: the pass that refused it already saw this chart. */
    internal const val SETTLE_MS = 1_000L
    private const val CAP = 2_048

    /** History completion has its own once key. It does not consume a green-turn reservation. */
    @Volatile internal var rerun: ((String, String) -> Unit)? = null
    /** The dispatcher owns a reservation until rejection, a returned pass or a retained replay. */
    @Volatile internal var dispatchGreen: ((String, Wake) -> Unit)? = null

    internal class Wait(@Volatile var atMs: Long, @Volatile var armed: Boolean, val windowAtMs: Long, @Volatile var wakes: Int) {
        @Volatile var readAtMs = 0L
        var pending: Wake? = null
        var needsBuyers = false
        /** V5.0.9901 (R931): a wait at the coin's own top (thin buyers, no pullback, stalled): its own wave clearing wakes it. */
        var needsTopClear = false
        var recheckAfter = 0L
        var needsLaunchProof = false
        var recovery = false
        var marketReview = false
        var nativePressure = false
        var needsObservation = false
        /** V5.0.9751 — an early launch in probation: the trade that completes its money trigger wakes it. */
        var needsMoney = false
        // The registry can remove the probation row before protected intake seats the coin.
        var returningFromProbation = false
    }

    /** Only the exact reservation can spend a wake or put it back. Never reinsert a removed wait. */
    internal class Wake(private val mint: String, private val wait: Wait, val key: String) {
        @Volatile internal var rejected = false
            private set
        fun current(): Boolean = synchronized(wait) { wait.pending === this && waits[mint] === wait }
        fun ownsReturn(candidate: String): Boolean = synchronized(wait) {
            candidate == mint && wait.returningFromProbation && current()
        }
        /** Only a real probation row or this same interrupted return may enter protected intake. */
        fun claimProbation(parked: Boolean): Boolean = synchronized(wait) {
            if (!current() || (!parked && !wait.returningFromProbation)) return false
            wait.returningFromProbation = true
            true
        }

        /** Protected intake answered but left no token row. Keep the same cap and require money again.
         * A stale coroutine cannot recreate a removed wait or replace a new refusal. */
        fun unseated(nowMs: Long) = synchronized(wait) {
            if (!current() || !wait.returningFromProbation) return@synchronized
            val refusedAgain = wait.armed
            taken()
            unseatedAttempts.incrementAndGet()
            if (!refusedAgain && wait.wakes < MAX_WAKES) {
                wait.atMs = nowMs
                wait.recheckAfter = 0L
                wait.needsMoney = !wait.needsObservation
                wait.needsBuyers = false
                wait.needsLaunchProof = false
                wait.recovery = false
                wait.marketReview = false
                wait.nativePressure = false
                wait.returningFromProbation = true
                wait.armed = true
            }
        }

        /** The held supervisor may have removed the row when it refused promotion.
         * That refusal cannot authorize another intake after the registry has forgotten it. */
        fun rejectedByProbation() = synchronized(wait) {
            if (wait.pending !== this) return@synchronized
            wait.returningFromProbation = false
            retry()
        }

        fun retry() = synchronized(wait) {
            if (wait.pending !== this) return@synchronized
            wait.pending = null
            rejected = true
            wait.armed = true
        }
        fun taken() = synchronized(wait) {
            if (wait.pending !== this) return@synchronized
            wait.pending = null
            wait.returningFromProbation = false
            if (++wait.wakes == MAX_WAKES) capped.incrementAndGet()
            woken.incrementAndGet()
            // A fresh refusal issued inside the cycle owns its own arm and settle time.
        }
    }
    private val waits = ConcurrentHashMap<String, Wait>()
    private val parked = AtomicLong(0L)
    private val woken = AtomicLong(0L)
    private val capped = AtomicLong(0L)
    private val unseatedAttempts = AtomicLong(0L)

    /** V5.0.9773 — a launch waiting at signing for its distinct buyers (EntryZone9627.launchWait) is woken by them, not by the next pass. */
    internal fun launchBreadthNow(mint: String, now: Long): Int? {
        // Only a timestamp from the chain can date the opener. A delayed discovery
        // or a replay must never move the start of the coin's launch forward.
        val frame = AdmissionBirth8144.createFrameRead9465(mint)
        val after = if (frame != null && frame.chainTime && frame.birthMs in 1L..now)
            frame.birthMs + ChartDirection9607.OPENER_MS_9751 - 1L else Long.MIN_VALUE
        return com.lifecyclebot.engine.market.BuyerFlow8666.signedBreadth9879(mint, now, after)
    }

    private val LAUNCH_BUYER_REASONS_9773 = listOf("ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE", "ENTRY_ZONE_WAIT_FOR_DISTINCT_BUYERS")
    private val OWN_CHART_REASONS = listOf(ChartDirection9607.REASON_9607, CoinLife9603.REASON_9603, "LIVE_DUMPING_UNPROVEN_9678",
        "MANDATE_MOVE_SPENT_9526", "EXECUTION_ECONOMICS_8136", "NO_PLAN_WAIT_7739:CURRENT_STAGE_") + LAUNCH_BUYER_REASONS_9773

    // Only a previously eligible native lane waiting for its buyer evidence.
    // A score refusal, missing volume or a safety decision is not this deferral.
    internal const val NATIVE_PRESSURE =
        com.lifecyclebot.engine.LaneInputTruth8236.ELIGIBLE_UNOBSERVED_DEFER_8535 + ":BUY_PRESSURE"

    internal fun pressureAvailable(mint: String, nowMs: Long): Boolean {
        val tape = try { TradeTape8100.read8100(mint, nowMs) } catch (_: Throwable) { null } ?: return false
        return tape.executedBp != null && com.lifecyclebot.engine.LaneInputTruth8236.fresh8491(tape.flowAtMs, nowMs)
    }

    /** Pure: is [reason] a refusal the coin's own chart can answer by turning? */
    fun answerable(reason: String?): Boolean = reason == ShortObservation9884.REASON || reason == NATIVE_PRESSURE || !reason.isNullOrBlank() && reason.uppercase().let { r -> OWN_CHART_REASONS.any { it in r } }

    // A handoff timeout or score wait is never evidence for a buy. A new signed
    // buyer after the wait plus recovered demand may schedule ordinary evaluation.
    internal fun requestRecheck(mint: String, reason: String, atMs: Long) {
        if (mint.isBlank() || atMs <= 0L) return
        when (reason) {
            "CANONICAL_V3_SCORE_FLOOR_7243", "CANONICAL_WAIT_PROMOTION_REFUSED_7243", "GENERIC_SCORE_FLOOR_8136",
            "NATIVE_SCORE_REVIEW", "EXPIRED_MEME_RECEIVER" -> Unit
            else -> return
        }
        if (waits.size >= CAP && !waits.containsKey(mint)) {
            waits.entries.removeIf { atMs - it.value.windowAtMs > 2 * WINDOW_MS }
            if (waits.size >= CAP) return
        }
        waits.compute(mint) { _, old ->
            if (old == null || synchronized(old) { atMs - old.windowAtMs > window(old) && old.pending == null })
                Wait(atMs, true, atMs, 0).also { it.recheckAfter = atMs }
            else synchronized(old) {
                // The pass itself can fail scoring before BotService calls Wake.taken().
                // Preserve its reservation. due() still blocks a second dispatch until that handoff finishes.
                if (!old.armed && (old.pending == null || old.recheckAfter > 0L) &&
                    !old.needsMoney && old.wakes < MAX_WAKES && atMs > old.atMs) {
                    old.armed = true
                    old.atMs = atMs
                    old.recheckAfter = atMs
                }
                old
            }
        }
    }

    /** A LIVE admission refused [mint] for [reason]: it waits for its chart to turn. */
    fun refused(mint: String, reason: String?, nowMs: Long) {
        if (mint.isBlank() || reason == null || !answerable(reason)) return
        val nativePressure = reason == NATIVE_PRESSURE
        val observation = reason == ShortObservation9884.REASON
        val launchProof = LAUNCH_BUYER_REASONS_9773.any { reason.contains(it, ignoreCase = true) }
        val recovery = reason.contains(ChartDirection9607.RED_REASON_9607, ignoreCase = true) ||
            reason.contains(CoinLife9603.REASON_9603, ignoreCase = true)
        val marketReview = reason.contains("EXECUTION_ECONOMICS_8136", true) ||
            reason.contains("MANDATE_MOVE_SPENT_9526", true) ||
            reason.contains("NO_PLAN_WAIT_7739:CURRENT_STAGE_", true)
        val needsBuyers = nativePressure || reason.contains(ChartDirection9607.NO_BUYERS_REASON_9735, ignoreCase = true) ||
            reason.contains(ChartDirection9607.SELLERS_REASON_9735, ignoreCase = true) ||
            launchProof
        val needsMoney = reason.contains(ChartDirection9607.EARLY_REASON_9751, ignoreCase = true)
        val topClear = TOP_WAITS_9901.any { reason.contains(it, ignoreCase = true) }
        waits.compute(mint) { _, old ->
            // V5.0.9751 — the launch hour is one wait; the refusal after the money came starts the coin's own window and wakes.
            if (old == null || nowMs - old.windowAtMs !in 0L..window(old) || old.needsMoney && !needsMoney) {
                parked.incrementAndGet()
                Wait(nowMs, true, nowMs, 0).also { it.needsBuyers = needsBuyers; it.needsTopClear = topClear; it.needsLaunchProof = launchProof; it.recovery = recovery; it.marketReview = marketReview; it.nativePressure = nativePressure; it.needsMoney = needsMoney; it.needsObservation = observation }
            } else old.also { synchronized(it) {
                // A native deferral must not narrow a pending chart review.
                if (nativePressure && it.armed && !it.nativePressure) return@synchronized
                if (it.needsObservation && it.armed && !observation && ShortObservation9884.parked(mint, nowMs)) return@synchronized
                if (!it.armed || it.nativePressure && nowMs - it.atMs > InputLanded9411.MEMORY_MS_9411) {
                    it.atMs = nowMs
                    it.armed = true
                }
                it.recheckAfter = 0L
                it.needsBuyers = needsBuyers
                it.needsTopClear = topClear
                it.needsLaunchProof = launchProof
                it.recovery = recovery
                it.marketReview = marketReview
                it.nativePressure = nativePressure
                it.needsMoney = needsMoney
                it.needsObservation = observation
                if (!needsMoney && !observation) it.returningFromProbation = false
            } }
        }
        if (waits.size > CAP) waits.entries.removeIf { nowMs - it.value.windowAtMs !in 0L..window(it.value) }
        if (waits.size > CAP) waits.entries.minByOrNull { it.value.atMs }?.let { waits.remove(it.key, it.value) }
    }

    /**
     * V5.0.9764 §A_PROBATION_COIN_IS_CHECKED_WHEN_ITS_OWN_TRADES_MOVE — owner, 27 Dec: "a probation coin gets checked when the
     * metrics trigger a move". A new or rotated-out coin sat in probation with nothing listening to its trades: only a pass that had
     * already refused it left a wait here, so its later prints met the intake dedupe and it stayed unjudged until a timer, a 5 %
     * poll or a second scanner (phone, 27 Dec: 306 of 505 hand-offs; JCiMtZ, FTeCMt and 3zBSm8 had their money and no decision).
     * A [launch] is woken by its own money (R233), other coins by a turn or recovered demand. An existing wait
     * keeps its own reason and its wakes. The wake is the ordinary full pass; nothing is bought and no gate is lifted here. LIVE only,
     * as the wake is; called from the one place a probation row is made (GlobalTradeRegistry.addToProbation).
     */
    fun watchProbation9764(mint: String, nowMs: Long, live: Boolean = com.lifecyclebot.engine.RuntimeModeAuthority.isLive()) {
        if (mint.isBlank() || !live) return
        val old = waits[mint]
        if (old != null && nowMs - old.windowAtMs in 0L..window(old)) {
            synchronized(old) {
                // An admitted score wait retains its budget, but is no longer listening.
                // A real return to probation must reconnect it without another six wakes.
                if (waits[mint] === old && old.pending == null &&
                    !old.armed && old.wakes < MAX_WAKES && nowMs > old.atMs) {
                    old.atMs = nowMs
                    if (old.recheckAfter > 0L) old.recheckAfter = nowMs
                    old.armed = true
                }
            }
            return
        }
        val launch = ChartDirection9607.launchHourOf9764(mint, nowMs)
        val fresh = Wait(nowMs, true, nowMs, 0).also { it.needsMoney = launch; it.needsBuyers = !launch }
        if (if (old == null) waits.putIfAbsent(mint, fresh) == null else waits.replace(mint, old, fresh)) probationWatched9764.incrementAndGet()
        if (waits.size > CAP) waits.entries.removeIf { nowMs - it.value.windowAtMs !in 0L..window(it.value) }
        if (waits.size > CAP) waits.entries.minByOrNull { it.value.atMs }?.let { waits.remove(it.key, it.value) }
    }
    private val probationWatched9764 = AtomicLong(0L)

    /** Membership alone does not establish a trade listener. Snapshot the existing
     * wait only, without reading the tape, arming a wait, or claiming a wake. The
     * watched label says nothing about demand, qualification or dispatch success. */
    internal fun observedFate(mint: String, reason: String, nowMs: Long,
                              live: Boolean = com.lifecyclebot.engine.RuntimeModeAuthority.isLive()): String {
        if (reason != "PROBATION_WATCHED_9764") return reason
        if (!live) return "PROBATION_PAPER"
        val w = waits[mint] ?: return "PROBATION_NO_WAIT"
        return synchronized(w) {
            when {
                waits[mint] !== w -> "PROBATION_WAIT_CHANGED"
                w.pending != null -> "PROBATION_PENDING"
                w.wakes >= MAX_WAKES -> "PROBATION_CAPPED"
                !w.armed -> "PROBATION_UNARMED"
                nowMs < w.atMs -> "PROBATION_CLOCK_UNKNOWN"
                nowMs - w.atMs > (if (w.nativePressure) InputLanded9411.MEMORY_MS_9411 else window(w)) -> "PROBATION_EXPIRED"
                dispatchGreen == null -> "PROBATION_NO_DISPATCHER"
                else -> reason
            }
        }
    }

    /** An admitted coin waits for nothing. */
    fun admitted(mint: String) {
        waits.computeIfPresent(mint) { _, w ->
            synchronized(w) {
                // Admission precedes FDG: disarm the in-flight review, but retain its
                // bounded wake budget so a later refusal does not start from zero.
                // The score review can still be inside its reserved pass. Its
                // subsequent FDG refusal must retain that exact reservation.
                if (w.recheckAfter <= 0L) w.pending?.taken()
                w.armed = false
                w.returningFromProbation = false
                w
            }
        }
    }

    private fun window(w: Wait): Long = if (w.needsMoney) 2 * WINDOW_MS else WINDOW_MS

    /** The first real trade after a launch was parked can itself finish R233.
     * Keep the normal settle time for chart reads and re-arming after an intake refusal. */
    internal fun due(w: Wait, nowMs: Long): Boolean {
        if (!w.armed || w.pending != null || w.wakes >= MAX_WAKES) return false
        // A score retry already requires a signed purchase strictly after the decision.
        val settle = if (w.recheckAfter > 0L || (w.needsMoney || w.needsLaunchProof) && w.wakes == 0) 0L else SETTLE_MS
        return nowMs - w.atMs in settle..(if (w.nativePressure) InputLanded9411.MEMORY_MS_9411 else window(w)) &&
            nowMs - w.readAtMs >= READ_GAP_MS
    }

    // The price may already be green throughout a demand refusal. Six passes on
    // unchanged flow would spend every wake before buyers arrive. Skip only when
    // neither age window could clear the same binding check. No birth lookup on
    // the feed thread. The full pass still selects the actual window and gates.
    private fun buyersPossible(mint: String, nowMs: Long): Boolean = TradeTape8100.onTape9737(mint) { q ->
        with(ChartDirection9607) {
            liveDemandWait(waveOf9735(q, nowMs, LAUNCH_FLOW_MS_9735, Double.NaN, flowOnly = true)) == null ||
                liveDemandWait(waveOf9735(q, nowMs, OLDER_FLOW_MS_9735, Double.NaN, flowOnly = true)) == null
        }
    } == true

    // Admission can reconsider a dip on reclaimed demand. A green-only wake misses that
    // decision. Require fresh wallet breadth and this minute's own executed pressure.
    // This schedules the normal guarded review only, never a trade.
    private fun demandRecovered9878(mint: String, nowMs: Long): Boolean {
        val flow = com.lifecyclebot.engine.market.BuyerFlow8666.read(mint, nowMs) ?: return false
        if (flow.distinctBuyers60s < 3 || nowMs - flow.atMs !in 0L..60_000L) return false
        val wave = TradeTape8100.onTape9737(mint) { q ->
            ChartDirection9607.waveOf9735(q, nowMs, 60_000L, Double.NaN, flowOnly = true)
        } ?: return false
        return ChartDirection9607.liveDemandWait(ChartDirection9607.ownBuyers9826(wave, mint, nowMs)) == null
    }

    // V5.0.9901 §A_TOP_WAIT_WAKES_WHEN_ITS_OWN_WAVE_CLEARS (R931) — owner, 27 Dec: "thete a green chart gate that will never
    //    work it needs to be removed"; 30 Dec 15:16 UTC: "stack and fix the last one to fail". On 5.0.9891 (report 01:44, 31 Dec
    //    Brisbane) ELONGATE (GJhEFG, +1528 %) was re-looked once, refused THIN_BUYERS_AT_TOP_9852 at 1.59e-5 and never judged
    //    again while it went to 3.05e-5; FpC2Ng (+457 %) the same at 4.93e-6 (it was then refused on its holders, which stands).
    //    A top wait only woke on a turn to GREEN, and a coin already green at its own top never turns: the wait became a refusal.
    //    Now the print that clears the coin's own top read (its wave buys at its own pace and balance, buyers lead, a pullback or
    //    a new base) wakes the ordinary full pass. Nothing is bought here and no gate is lifted: the pass reads the coin afresh.
    private val TOP_WAITS_9901 = listOf(ChartDirection9607.THIN_AT_TOP_REASON_9852, ChartDirection9607.TOP_REASON_9735,
        ChartDirection9607.HIGH_REASON_9607)

    /** Pure (R931): the coin's own wave no longer reads a top wait: buyers lead and it is neither thin nor unpulled at its high. */
    internal fun topClear9901(wave: ChartDirection9607.Wave9735, lifeShare: Double): Boolean =
        ChartDirection9607.liveDemandWait(wave) == null && ChartDirection9607.waveWait9735(wave, lifeShare) == null

    private fun topCleared9901(mint: String, nowMs: Long): Boolean {
        val share = try { CoinLife9603.position9603(mint, nowMs).share } catch (_: Throwable) { Double.NaN }
        // The tape lock covers the walk only; the wallet cap reads the buyer book outside it, as demandRecovered9878 does.
        val waves = TradeTape8100.onTape9737(mint) { q ->
            listOf(ChartDirection9607.LAUNCH_FLOW_MS_9735, ChartDirection9607.OLDER_FLOW_MS_9735)
                .map { ms -> ChartDirection9607.waveOf9735(q, nowMs, ms, share) }
        } ?: return false
        return waves.any { topClear9901(ChartDirection9607.ownBuyers9826(it, mint, nowMs), share) }
    }

    @Volatile internal var moneyCame: (String, Long) -> Boolean = ChartDirection9607::moneyCame9751

    // A second decoder can finish the buyer proof for an existing signed swap.
    // Never publish another price or volume, or wake a price-only wait from that repair.
    internal fun onBuyerIdentified(mint: String, nowMs: Long): Boolean {
        val w = waits[mint] ?: return false
        synchronized(w) {
            if (!due(w, nowMs) || !(w.needsObservation || w.needsLaunchProof || w.recheckAfter > 0L || w.needsBuyers || w.recovery || w.marketReview)) return false
        }
        if (synchronized(w) { w.needsLaunchProof } && launchBreadthNow(mint, nowMs) != 3) return false
        return onTrade(mint, nowMs)
    }

    /** Every executed print passes here; a coin that is not waiting costs one map lookup. */
    fun onTrade(mint: String, nowMs: Long, greenNow: (String, Long) -> Boolean = ChartDirection9607::turnedOnTape9727): Boolean {
        FlatSeat9764.heard(nowMs)
        val w = waits[mint] ?: return false
        val f = dispatchGreen ?: return false
        val wake = synchronized(w) {
            if (waits[mint] !== w || !due(w, nowMs)) return false
            // An incomplete sample cannot consume the chart read interval.
            // The very next executed print may be the sixth and last one.
            if (w.nativePressure && !pressureAvailable(mint, nowMs)) return false
            // An incomplete launch trigger must not silence the next buy, even in the same millisecond.
            // A dispatched attempt (including a refused slot) still pays the normal retry interval.
            val ready = try {
                if (w.needsObservation) {
                    ShortObservation9884.ready(mint, nowMs)
                } else if (w.recheckAfter > 0L) {
                    if (!com.lifecyclebot.engine.market.BuyerFlow8666.followThroughAfter(mint, w.recheckAfter, nowMs)) return false
                    demandRecovered9878(mint, nowMs)
                } else if (w.needsMoney) moneyCame(mint, nowMs) && buyersPossible(mint, nowMs)
                else if (w.nativePressure) {
                    // Six sized trades establish that pressure is readable,
                    // not that demand recovered. Do not spend the bounded wake
                    // on a seller-led sample; require actual executed demand,
                    // independently of chart direction or proximity to the high.
                    if (!buyersPossible(mint, nowMs)) return false
                    w.readAtMs = nowMs
                    true
                } else if (w.needsLaunchProof) {
                    if (launchBreadthNow(mint, nowMs) != 3) return false
                    w.readAtMs = nowMs
                    true
                } else {
                    // An incomplete demand sample cannot spend the direction read. The next
                    // execution may be the third buy or the last print to overtake selling.
                    // Do not spend a bounded launch wake on anonymous prints or a
                    // backfill. The third signed live buyer can wake this same mint.
                    if (w.needsBuyers && !buyersPossible(mint, nowMs)) return false
                    // A buyer repair or recovered demand can change the actual decision even on a flat
                    // chart. An unchanged pre-refusal tape cannot spend a new economics review.
                    w.readAtMs = nowMs
                    val recovered = (w.needsBuyers || w.recovery ||
                        (w.marketReview && com.lifecyclebot.engine.market.BuyerFlow8666.followThroughAfter(mint, w.atMs, nowMs))) &&
                        demandRecovered9878(mint, nowMs)
                    recovered || greenNow(mint, nowMs) || (w.needsTopClear && topCleared9901(mint, nowMs))
                }
            } catch (_: Throwable) { false }
            if (!ready) return false
            reserve(mint, w, nowMs)
        }
        return deliver(f, mint, wake)
    }

    /** A new accepted price can change current economics on an existing market wait. This cannot
     * create a wait, fulfill buyer/launch proof, grant an entry, or restart the first-heard clock. */
    internal fun onPriceAdvanced(mint: String, observedAt: Long, nowMs: Long): Boolean {
        if (observedAt <= 0L || nowMs - observedAt !in 0L..5_000L) return false
        val w = waits[mint] ?: return false
        val f = dispatchGreen ?: return false
        val wake = synchronized(w) {
            if (waits[mint] !== w || !w.marketReview || w.needsBuyers || w.needsMoney || w.needsObservation ||
                w.recheckAfter > 0L || observedAt <= w.atMs || observedAt <= w.readAtMs || !due(w, nowMs)) return false
            reserve(mint, w, nowMs)
        }
        return deliver(f, mint, wake)
    }

    private fun reserve(mint: String, w: Wait, nowMs: Long): Wake {
        w.readAtMs = nowMs
        w.armed = false
        return Wake(mint, w, "$mint|9727|${w.windowAtMs}|${w.wakes + 1}").also { w.pending = it }
    }

    private fun deliver(f: (String, Wake) -> Unit, mint: String, wake: Wake): Boolean {
        try { f(mint, wake) } catch (_: Throwable) { wake.retry(); return false }
        return !wake.rejected
    }

    fun line(): String = "chartTurn9727{waiting=${waits.values.count { it.armed }} parked=${parked.get()} wokenOnGreen=${woken.get()} capped=${capped.get()} ofWhichUnseated=${unseatedAttempts.get()} watchedFromProbation9764=${probationWatched9764.get()}}"

    internal fun resetForTest() { waits.clear(); parked.set(0L); woken.set(0L); capped.set(0L); unseatedAttempts.set(0L); probationWatched9764.set(0L); rerun = null; dispatchGreen = null }
}
