package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8748 §THE_LAUNCH_SNIPER — owner: "we need the bot to see these developing at 10k ... whether it be the latency on
 * decision timing the actual decisions themselves".
 *
 * The bot decides on an 8-second loop over its watchlist; a launch crosses $10k in seconds. This reads EVERY live pump.fun
 * print as it is decoded (HeliusCurveTape8354's program-wide stream, before its care filter, and TradeTape8100's live
 * prints) and fires the moment a coin meets the launch replay's rule: curve cap past the rule's cap with the rule's number
 * of buys in the last 60 s — the same trigger LaunchReplay8744 graded, on the same feed.
 *
 *  - SHADOW (no rule proven): fires on the replay's best tradeable rule are counted and named, nothing else.
 *  - ARMED (LaunchReplay8744.proven8748 names a rule): a fire adds the coin to the watchlist at once and, for
 *    [EVIDENCE_TTL_MS] after it, CandidateAdmission8136 reads [evidence8748] as the coin's market-cell evidence (the replay
 *    rule's ex-top-3 mean and SE, net of cost). That evidence answers the generic data waits exactly as a proven paying
 *    cell does (8723 precedence); it never answers hard safety, rug structure, sellability (BuyRouteSafety8522), the
 *    economics at the quoted size or the lane's realised live losses.
 *  - SIGNALS (V5.0.8828): the owner's signals (SignalTape8828) read on every first-hour coin's prints; the one SignalReplay8828
 *    proved (or watches) fires like a launch rule — armed fires reach the watchlist and admission as evidence.
 *  - ATTENTION (V5.0.8825, LaunchReplay8744.attention8825 names the cumulative family's best graded trigger): a coin meeting
 *    it is put on the watchlist so the decision loop judges and labels the $10k crossers, armed or not. No evidence.
 * Nothing here buys. Nothing here is a hand threshold: the cap, the buys, the ladder and the latency are the replay's.
 */
object LaunchSniper8748 {
    const val KIND_8748 = "LAUNCH_RULE_8748"

    /**
     * V5.0.8949 §BUY_THE_RULES_FIRES_AND_HOLD_THEM — owner, 22 Nov 23:43: "we need to be capturing the handful of runners on
     * pump.fun first ... we now know how to find them correctly it has to buy them and hold them. this is a directive."
     * The replay's proven rule (23:03 capture: cap$5k buys>=3 tp5x stop35% DOCTRINE +20s, n3104, mean +7.1 %, ex-top-3
     * +6.5 % +-2.2, 2x+ 7 %) fired armed 28 times in 31 minutes; its coins reached the admission 50 times and were admitted
     * once. Three things stood between a fire and a held position:
     *  - the fire only put the coin on the watchlist, so the decision waited for the 8.9 s loop's rotation (PUMP_PORTAL_WS
     *    decide p50 34 s) on a rule graded at a 20 s entry: an armed fire now runs the coin's full pipeline at once
     *    ([onArmed8949] -> BotService fast lane; a coin not watched goes through the protected intake first, every gate);
     *  - the lane-wide entry priors (LIVE_STAGE_LOSES_8626 on the LAUNCH stage of every launch, the origin cohort, buys-the-
     *    high, stage unread) refused the rule's narrower proven group (LaneAuthority8577.PRIOR_ANSWERING_KINDS_8874 now
     *    holds [KIND_8748]); hard safety, structure, sellability, economics and the coin's own shapes still refuse;
     *  - a bought fire was stopped on its lane's ordinary stop (SHITCOIN 8 %, EXPRESS 10 %) where the rule was graded at
     *    35 %: its position now holds on the rule's own stop, kept inside the ordinary maximum (25 %; the hard floor 30 %
     *    and the catastrophe line stay below it) ([ruleStopMag8949] -> StopAuthority7887).
     */
    @Volatile var onArmed8949: ((mint: String) -> Unit)? = null
    private const val ENTRY_MATCH_MS_8949 = 10L * 60_000L
    private const val ORDINARY_STOP_MAX_8949 = 25.0
    private val admitted8949 = java.util.concurrent.ConcurrentHashMap<String, Pair<Double, Long>>()   // mint -> (rule stop %, admitted at)
    private val runs8949 = java.util.concurrent.atomic.AtomicLong(0L)
    private val admits8949 = java.util.concurrent.atomic.AtomicLong(0L)
    private val held8949 = java.util.concurrent.atomic.AtomicLong(0L)

    /** CandidateAdmission8136 (LIVE): a coin carrying an armed fire of the proven rule was ADMITTED: its position holds on the rule's stop. */
    fun noteAdmission8949(mint: String, kind: String, terminal: String, nowMs: Long = System.currentTimeMillis()) {
        if (kind != KIND_8748 || terminal != "ADMIT" || mint.isBlank()) return
        val f = fires[mint]?.takeIf { liveFire8959(it, nowMs) } ?: return
        // V5.0.9008 — a proven tape signal's fire holds the stop its record was graded at, as the launch rule's does: until
        // now only the cap-cross rule matched here, so a position bought on a signal took the lane's stop instead
        // 9047: retain the fire's own stop when a latency change selects a different current proof.
        val stop9008 = f.gradedStopPct9047.takeIf { it.isFinite() && it > 0.0 }
            ?: LaunchReplay8744.proven8748()?.rule?.takeIf { it.id == f.ruleId }?.stopPct
            ?: signalStop9008(f.ruleId, SignalReplay8828.proven8828()) ?: return
        if (admitted8949.size > 2_000) admitted8949.entries.removeIf { nowMs - it.value.second > ENTRY_MATCH_MS_8949 }
        admitted8949[mint] = stop9008 to nowMs
        admits8949.incrementAndGet()
    }

    /** Pure: the graded stop of the proven tape signal [rec] when [ruleId] is its fire ("SIGNAL8828:<id> stop<N>%"), else null. */
    internal fun signalStop9008(ruleId: String, rec: SignalReplay8828.Rec?): Double? =
        rec?.takeIf { ruleId == "SIGNAL8828:${it.key}" }?.stopPct

    /** Pure: the ordinary stop magnitude a position entered at [entryMs] holds when its rule (graded at [ruleStopPct]) was admitted at [admittedMs]. */
    internal fun ruleStop8949(ruleStopPct: Double, admittedMs: Long, entryMs: Long): Double? =
        if (!(ruleStopPct.isFinite() && ruleStopPct > 0.0) || entryMs - admittedMs !in -60_000L..ENTRY_MATCH_MS_8949) null
        else ruleStopPct.coerceAtMost(ORDINARY_STOP_MAX_8949)

    /** StopAuthority7887: the rule's stop for the position on [mint] entered at [entryMs], or null when it was not a rule fire. */
    fun ruleStopMag8949(mint: String, entryMs: Long): Double? {
        // V5.0.9069 — a position admitted on the catch head's pick holds on that head's graded stop the same way
        // V5.0.9073 — and a launch-age fire's (a pump.fun launch: never a catch-head pick, 9071)
        val (stop, at) = admitted8949[mint] ?: return try { CatchHead9069.stopMag9069(mint, entryMs) ?: LaunchAge9073.stopMag9073(mint, entryMs) } catch (_: Throwable) { null }
        return ruleStop8949(stop, at, entryMs)?.also { held8949.incrementAndGet() }
    }

    /** V5.0.9069 — StopAuthority7887: which entry's graded stop [ruleStopMag8949] answered for [mint]. */
    fun ruleStopSource9069(mint: String): String = if (admitted8949.containsKey(mint)) "LAUNCH_RULE_8949"
        else if (LaunchAge9073.holds9073(mint)) LaunchAge9073.KIND_9073 else CatchHead9069.KIND_9069

    /** How long a fire stands as admission evidence (the bot's loop must reach the coin within it). */
    private const val EVIDENCE_TTL_MS = 120_000L
    private const val MAX_TRACKED = 30_000
    private const val HOUR = 3_600_000L

    private class St(val bornMs: Long) {
        val buys = ArrayDeque<Long>()
        // V5.0.8824 — the live buys since this coin was first heard (LaunchReplay8744.Rule.totalBuys)
        var totalBuys = 0
        val sigs = ArrayDeque<String>()
        var fired = false
        // V5.0.9212 — how old the coin was when this process first saw a print of it, and whether it has seen it under the rule's cap
        var firstAgeMs9212 = -1L
        var belowCap9212 = false
        var watched = false   // V5.0.8825 — put on the watchlist by the attention trigger
        var lastSeen = 0L
        // V5.0.8754 — the base family's trigger for this coin: the very code BaseFamily8754 graded, fed every print
        var baseTrigger: BaseFamily8754.Trigger? = null
        var base: BaseFamily8754.State? = null
    }
    /** V5.0.8754 — a fire carries its rule's graded record (launch or base family), not one family's result type. */
    data class Fire(val mint: String, val atMs: Long, val ageMs: Long, val capUsd: Double, val ruleId: String, val n: Int,
                    val exTop3: Double, val exTop3Se: Double, val tenX: Double, val armed: Boolean, val triggerEventMs: Long = atMs,
                    val gradedDelayMs8968: Long = 0L, val sourceEventId9043: String = "",
                    val receivedElapsedMs9043: Long? = null, val gradedStopPct9047: Double = Double.NaN,
                    val proofDelayMs9047: Long = gradedDelayMs8968) {
        val opportunityId9043: String get() = "$mint|$ruleId|$triggerEventMs|${sourceEventId9043.ifBlank { atMs.toString() }}"
    }

    /**
     * V5.0.8749 §THE_LATENCY_THE_BOT_ACTUALLY_HAS — the owner's own launch export (968 launch paths, 582 seen from birth):
     * entering a $10-15k launch 10 s after the trigger averaged +26..+50 % (carried by 6-10x runners); entering 30 s after
     * averaged -4..-6 %, and -23 % without the three best. The delay decides the strategy, so the sniper trades only a
     * rule graded at a delay the bot really has:
     *   - the tape's own lag, chain time -> this process, measured on every pump.fun print ([LAG_EDGES_S]);
     *   - plus the bot's decide-and-send time: [DECIDE_SEND_MS_8749] until armed buys land, then the measured lag from the
     *     trigger print's chain time to the buy's on-chain confirmation (p75 of the last [MAX_LANDED_8749]).
     * [requiredDelayMs8749] is that sum (never under LaunchReplay8744's 10 s floor); LaunchReplay8744 arms only rules graded
     * at or beyond it.
     */
    private val LAG_EDGES_S = longArrayOf(1, 2, 3, 5, 8, 12, 15, 20, 30, 60, 120)
    private val lagHist = java.util.concurrent.atomic.AtomicLongArray(LAG_EDGES_S.size + 1)
    private const val DECIDE_SEND_MS_8749 = 8_000L
    private const val MAX_LANDED_8749 = 50
    private val landed = java.util.ArrayDeque<Long>()

    /** Pure: the upper edge (ms) of the bucket holding the [q] quantile of [hist] over [edgesS]; null when empty. */
    fun quantileMs8749(hist: LongArray, edgesS: LongArray, q: Double): Long? {
        val total = hist.sum(); if (total <= 0L) return null
        var acc = 0L
        for (i in hist.indices) { acc += hist[i]; if (acc >= q * total) return if (i < edgesS.size) edgesS[i] * 1_000L else edgesS.last() * 2_000L }
        return edgesS.last() * 2_000L
    }

    private fun lagHistSnapshot(): LongArray = LongArray(lagHist.length()) { lagHist.get(it) }

    /** V5.0.9208 — every bucket of the print lag (chain second -> receive), not three quantile edges: where the 12 s median sits. */
    fun lagHistLine9208(): String {
        val h = lagHistSnapshot()
        return "tapeLagHist9208{" + LAG_EDGES_S.indices.joinToString(" ") { "<${LAG_EDGES_S[it]}s=${h[it]}" } +
            " >=${LAG_EDGES_S.last()}s=${h[LAG_EDGES_S.size]} rule=prints by seconds between their chain time and their receipt here}"
    }

    // V5.0.9515 — a REST backfill print (HeliusSwapCandles7819) never reaches [onPrint8748]: the capture's latePrints=385
    // were its >= 15 s buckets (backfillTaped8307=520). Its lag (chain -> taped here) has its own histogram, same edges.
    private val backfillLagHist9515 = java.util.concurrent.atomic.AtomicLongArray(LAG_EDGES_S.size + 1)

    /** TradeTape8100.launchEvidence8750: one witnessed REST backfill print, chain time [eventMs], taped at [recvMs]. */
    fun noteBackfillLag9515(eventMs: Long, recvMs: Long) {
        val lagS = (recvMs - eventMs).coerceAtLeast(0L) / 1_000L
        backfillLagHist9515.incrementAndGet(LAG_EDGES_S.indexOfFirst { lagS < it }.let { if (it < 0) LAG_EDGES_S.size else it })
    }

    /** Report: the backfill prints' lag, apart from the live tape lag. */
    internal fun backfillLagLine9515(): String = "backfillLag9515{n=${(0 until backfillLagHist9515.length()).sumOf { backfillLagHist9515.get(it) }} " +
        LAG_EDGES_S.indices.filter { backfillLagHist9515.get(it) > 0L }.joinToString(" ") { "<${LAG_EDGES_S[it]}s=${backfillLagHist9515.get(it)}" } +
        " >=${LAG_EDGES_S.last()}s=${backfillLagHist9515.get(LAG_EDGES_S.size)} rule=REST history is never a live print}"

    /** The delay (ms) a rule must be graded at to be traded: tape lag p75 + decide-and-send, or measured trigger->landed p75. */
    fun requiredDelayMs8749(): Long {
        val measured = synchronized(landed) { if (landed.size >= 3) landed.sorted()[(landed.size * 3) / 4] else null }
        val need = measured ?: ((quantileMs8749(lagHistSnapshot(), LAG_EDGES_S, 0.75) ?: 2_000L) + DECIDE_SEND_MS_8749)
        return maxOf(10_000L, need)
    }

    /** Cached proof is authority only at a delay it was actually graded at, including the existing minimum. */
    internal fun latencyFits9047(gradedDelayMs: Long, requiredDelayMs: Long): Boolean =
        gradedDelayMs >= maxOf(LaunchReplay8744.ARM_MIN_DELAY_MS_8748, requiredDelayMs)

    /** Chain truth joins the exact sealed attempt. Mint/time proximity cannot prove which fire a buy captured. */
    fun noteBuyConfirmed8749(mint: String, nowMs: Long, attemptId: String = "", signature: String = "",
                             elapsedMs: Long = System.nanoTime() / 1_000_000L) {
        synchronized(lineageLock9043) {
        val binding = tickets9043[attemptId]
        val c = binding?.let { clocks9025[it.opportunity] }
        if (attemptId.isBlank() || signature.isBlank() || c == null || c.mint != mint) {
            unmatchedLanding9043.incrementAndGet(); return
        }
        synchronized(c) {
            if (c.landMs >= 0L) return
            val ms = c.elapsed(nowMs, elapsedMs)
            if (ms < 0L) { unmatchedLanding9043.incrementAndGet(); return }
            c.landMs = ms; c.signature = signature; landedCount9043.incrementAndGet()
            c.landedOnFire9064 = binding?.fireDependent == true
            if (ms <= c.windowMs) landedInWindow9043.incrementAndGet()
            // A later independent setup on the same asset is a diagnostic join,
            // not measured execution latency for the expired launch strategy.
            if (c.landedOnFire9064) synchronized(landed) { landed.addLast(ms); while (landed.size > MAX_LANDED_8749) landed.removeFirst() }
            trace9043("LAUNCH_FILL_LINKED_9043", "opportunityId=${c.id} mint=$mint attemptId=$attemptId signature=$signature elapsedMs=$ms fireDependent=${c.landedOnFire9064}")
        }
        try { PipelineHealthCollector.labelInc("LAUNCH_SNIPER_BUY_LANDED_8749") } catch (_: Throwable) {}
        }
    }

    private val st = ConcurrentHashMap<String, St>()
    private val fires = ConcurrentHashMap<String, Fire>()
    private val livePrints = AtomicLong(); private val latePrints = AtomicLong(); private val unborn = AtomicLong()

    /*
     * V5.0.9212 §A_LAUNCH_FIRE_IS_A_CROSSING_THIS_PROCESS_SAW — the 3 Dec 03:08 report (5.0.9207, 10 minutes after a restart):
     * four of the six armed fires of "cap $5k, 3 buys in 60 s" were on coins 52-56 minutes old (AYqrdN 3,111 s at $395,927;
     * Gq5eW7 3,201 s at $13,932; AvasxE 3,365 s at $16,395; 8svfEx 3,375 s at $326,006). The tracker starts empty: the first
     * three live buys it sees of any coin inside its first hour met the trigger, though the coin had crossed the cap long
     * before. The rule is the launch reaching its cap; the timing study (docs/DATA_MAP.md section 314) found the result in
     * a launch's first seconds. A fire now needs the crossing to have been seen: a print under the rule's cap seen first, or
     * the coin heard within LaunchReplay8744.LIVE_LAG_MS_8748 of its birth (a launch can open above the cap on its dev's
     * own buy). A trigger without either is spent uncounted as a fire and counted here.
     */
    private val lateFirstSight9212 = AtomicLong()
    /** Pure: did this process see the coin reach the cap ([sawBelowCap]), or hear it from its birth ([firstAgeMs])? */
    internal fun crossingSeen9212(firstAgeMs: Long, sawBelowCap: Boolean): Boolean =
        sawBelowCap || firstAgeMs in 0L..LaunchReplay8744.LIVE_LAG_MS_8748
    internal fun lateFirstSightLine9212(): String = "lateFirstSight9212=${lateFirstSight9212.get()}"
    private val shadowFires = AtomicLong(); private val armedFires = AtomicLong(); private val watchAdds = AtomicLong()
    private val evidenceServed = AtomicLong()
    @Volatile private var lastFire: Fire? = null

    /**
     * Pure: does a coin at [capUsd] with [buys60s] live buys in the last minute and (V5.0.8824) [totalBuys] live buys since
     * it was first heard meet [rule]'s trigger?
     */
    fun triggers8748(rule: LaunchReplay8744.Rule, capUsd: Double, buys60s: Int, totalBuys: Int = 0): Boolean =
        capUsd.isFinite() && capUsd >= rule.capUsd && buys60s >= rule.minBuys && totalBuys >= rule.totalBuys

    /**
     * One decoded print of [mint] (chain time [eventMs], received [recvMs], signature [sig]; V5.0.8828: its SOL size [sol]
     * and the buyer / seller [wallet] when the feed names one). Cheap; never throws.
     */
    fun onPrint8748(mint: String, eventMs: Long, priceSol: Double, isBuy: Boolean, recvMs: Long, sig: String, sol: Double = 0.0, wallet: String = "") {
        val receivedElapsedMs9043 = System.nanoTime() / 1_000_000L
        try {
            if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) || !(priceSol > 0.0) || !priceSol.isFinite()) return
            val lagS = (recvMs - eventMs).coerceAtLeast(0L) / 1_000L
            lagHist.incrementAndGet(LAG_EDGES_S.indexOfFirst { lagS < it }.let { if (it < 0) LAG_EDGES_S.size else it })
            val live = recvMs - eventMs in -5_000L..LaunchReplay8744.LIVE_LAG_MS_8748
            if (live) livePrints.incrementAndGet() else latePrints.incrementAndGet()
            // V5.0.8856 — the floor watch follows every witnessed launch on this feed, whatever the replays have graded
            FloorWatch8856.onPrint8856(mint, eventMs, recvMs, priceSol, isBuy, live)
            // V5.0.8755 — a rule the Lab promoted (StrategyLab8755) is traded when the replays have not proven their own
            val need = requiredDelayMs8749()
            val proven = LaunchReplay8744.proven8748(need)
                ?: com.lifecyclebot.engine.lab.StrategyLab8755.launchProven8755()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
            val result = proven ?: LaunchReplay8744.shadow8748(need)
            val baseProven = BaseFamily8754.proven8754()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
                ?: com.lifecyclebot.engine.lab.StrategyLab8755.baseProven8755()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
            val baseRule = baseProven ?: BaseFamily8754.shadow8754()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
            val attention = LaunchReplay8744.attention8825()?.rule   // V5.0.8825
            val signalProven = SignalReplay8828.proven8828(need)         // V5.0.8828 — the owner's signals, graded
            val signal = signalProven ?: SignalReplay8828.shadow8828()
            if (result == null && baseRule == null && attention == null && signal == null) return
            var s = st[mint]
            if (s == null) {
                val born = CanonicalTokenBirthTime7440.peekBirthMs8418(mint, eventMs)
                if (born == null) { unborn.incrementAndGet(); return }
                if (st.size >= MAX_TRACKED) st.entries.removeIf { recvMs - it.value.lastSeen > 10 * 60_000L || recvMs - it.value.bornMs > HOUR }
                s = st.computeIfAbsent(mint) { St(born) }
            }
            if (eventMs - s.bornMs !in 0L..HOUR) return
            val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
            if (!(solUsd > 0.0)) return
            val cap = priceSol * 1.0e9 * solUsd
            val fires = ArrayList<Fire>(2)
            var watch = false
            synchronized(s) {
                if (sig.isNotBlank()) { if (sig in s.sigs) return; s.sigs.addLast(sig); if (s.sigs.size > 16) s.sigs.removeFirst() }
                s.lastSeen = recvMs
                if (s.firstAgeMs9212 < 0L) s.firstAgeMs9212 = eventMs - s.bornMs   // V5.0.9212
                if (live && result != null && cap < result.rule.capUsd) s.belowCap9212 = true
                // the live buys (window and since first heard) feed both the launch rule and the attention trigger
                if (live && ((result != null && !s.fired) || (attention != null && !s.watched))) {
                    if (isBuy) { s.buys.addLast(eventMs); s.totalBuys++ }
                    while (s.buys.isNotEmpty() && s.buys.first() < eventMs - 60_000L) s.buys.removeFirst()
                }
                // V5.0.8825 — the attention trigger: the coin goes in front of the decision loop, nothing more
                if (live && attention != null && !s.watched && triggers8748(attention, cap, s.buys.size, s.totalBuys)) { s.watched = true; watch = true }
                // the launch family: live prints only, the cap / buys trigger
                if (live && result != null && !s.fired) {
                    if (triggers8748(result.rule, cap, s.buys.size, s.totalBuys)) {
                        s.fired = true
                        // V5.0.9212 — a coin first seen already over the cap, past its first seconds, did not launch in front of us
                        if (!crossingSeen9212(s.firstAgeMs9212, s.belowCap9212)) lateFirstSight9212.incrementAndGet()
                        else fires.add(Fire(mint, recvMs, eventMs - s.bornMs, cap, result.rule.id, result.n, result.exTop3, result.exTop3Se, result.tenX,
                            armed = proven != null, triggerEventMs = eventMs, gradedDelayMs8968 = result.rule.delayMs,
                            sourceEventId9043 = sig, receivedElapsedMs9043 = receivedElapsedMs9043, gradedStopPct9047 = result.rule.stopPct))
                    }
                }
                // the base family: every print shapes its peak and window; only a live one can fire (as in the replay)
                if (baseRule != null) {
                    val tr = baseRule.rule.trigger
                    if (s.baseTrigger != tr) { s.baseTrigger = tr; s.base = BaseFamily8754.State(tr) }
                    val bs = s.base
                    if (bs != null && !bs.fired && bs.onPrint(eventMs - s.bornMs, priceSol, isBuy, live, solUsd) != null)
                        fires.add(Fire(mint, recvMs, eventMs - s.bornMs, cap, baseRule.rule.id, baseRule.n, baseRule.exTop3, baseRule.exTop3Se,
                            baseRule.tenX, armed = baseProven != null, triggerEventMs = eventMs, gradedDelayMs8968 = baseRule.rule.delayMs,
                            sourceEventId9043 = sig, receivedElapsedMs9043 = receivedElapsedMs9043))
                }
            }
            fires.forEach { onFire(it) }
            if (watch) watch8825(mint, cap, recvMs)
            if (signal != null) signalPrint8828(mint, s.bornMs, eventMs, priceSol, isBuy, sol, wallet, live, recvMs, cap, signal, signalProven != null, sig, receivedElapsedMs9043)
        } catch (_: Throwable) {}
    }

    private val attentionFires = AtomicLong(); private val attentionAdds = AtomicLong()

    // ── V5.0.8828 — the owner's signals, live: the same SignalTape8828 the replay graded, one per first-hour coin ──
    private const val MAX_SIGNAL_TAPES_8828 = 1_000
    private class SigTape(val bornMs: Long) { val tape = SignalTape8828(); @Volatile var lastMs = 0L }
    private val sigTapes = ConcurrentHashMap<String, SigTape>()
    private val signalFires = AtomicLong(); private val signalArmed = AtomicLong(); private val signalTapeFull = AtomicLong()

    /** Feeds one print to [mint]'s signal tape; the graded signal turning on is a fire (armed when [armed]). */
    private fun signalPrint8828(mint: String, bornMs: Long, eventMs: Long, priceSol: Double, isBuy: Boolean, sol: Double, wallet: String,
                                live: Boolean, recvMs: Long, cap: Double, rec: SignalReplay8828.Rec, armed: Boolean, sourceEventId: String,
                                receivedElapsedMs: Long) {
        var st = sigTapes[mint]
        if (st == null) {
            if (sigTapes.size >= MAX_SIGNAL_TAPES_8828) sigTapes.entries.removeIf { recvMs - it.value.bornMs > HOUR || recvMs - it.value.lastMs > 10 * 60_000L }
            if (sigTapes.size >= MAX_SIGNAL_TAPES_8828) { signalTapeFull.incrementAndGet(); return }
            st = sigTapes.computeIfAbsent(mint) { SigTape(bornMs) }
        }
        st.lastMs = recvMs
        st.tape.paired9108 = try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint) } catch (_: Throwable) { false }   // V5.0.9108
        val on = synchronized(st) { st.tape.onPrint(eventMs - st.bornMs, priceSol, isBuy, sol, SignalReplay8828.walletKey8828(wallet), live) }
        if (rec.id !in on) return
        signalFires.incrementAndGet(); if (armed) signalArmed.incrementAndGet()
        onFire(Fire(mint, recvMs, eventMs - st.bornMs, cap, "SIGNAL8828:${rec.key}", rec.n, rec.exTop3, rec.exTop3Se, rec.tenX,
            armed = armed, triggerEventMs = eventMs,
            // V5.0.9025 — a first-seconds signal is evidence for the delay it was graded at plus one bar, not for 120 s
            gradedDelayMs8968 = SignalReplay8828.windowFor9025(rec.id, rec.gradedDelayMs9047), sourceEventId9043 = sourceEventId,
            receivedElapsedMs9043 = receivedElapsedMs, gradedStopPct9047 = rec.stopPct, proofDelayMs9047 = rec.gradedDelayMs9047))
    }

    /** V5.0.8825 — a crosser meeting the attention trigger: on the watchlist to be decided on and labelled (no evidence). */
    private fun watch8825(mint: String, capUsd: Double, nowMs: Long) {
        attentionFires.incrementAndGet()
        try { PipelineHealthCollector.labelInc("LAUNCH_SNIPER_ATTENTION_8825") } catch (_: Throwable) {}
        try { com.lifecyclebot.network.HeliusCurveTape8354.ask8354(mint, nowMs) } catch (_: Throwable) {}
        try {
            val added = com.lifecyclebot.engine.GlobalTradeRegistry.addToWatchlist(mint, mint.take(6), "LAUNCH_SNIPER_WATCH_8825",
                initialMcap = capUsd)
            if (added.added) attentionAdds.incrementAndGet()
        } catch (_: Throwable) {}
    }

    // Four bounded waiters, never an extra running evaluation. Other origins retain immediate tryAcquire.
    private val runnerWaiters8958 = java.util.concurrent.Semaphore(4)
    internal suspend fun acquireFast8958(origin: String, permits: java.util.concurrent.Semaphore, valid: () -> Boolean): Boolean {
        if (permits.tryAcquire()) return true
        if (origin != "LAUNCH_RULE_8949" || !runnerWaiters8958.tryAcquire()) return false
        try {
            repeat(6) {
                kotlinx.coroutines.delay(100L)
                if (!valid()) return false
                if (permits.tryAcquire()) return true
            }
            return false
        } finally { runnerWaiters8958.release() }
    }

    private fun onFire(f: Fire) {
        lastFire = f
        try { EarlyDesk9600.onSignal(f.mint, "SIGNAL_TAPE", f.atMs, ownPass = f.armed) } catch (_: Throwable) {}   // V5.0.9600 — the early desk
        if (!f.armed) { shadowFires.incrementAndGet(); try { PipelineHealthCollector.labelInc("LAUNCH_SNIPER_SHADOW_FIRE_8748") } catch (_: Throwable) {}; return }
        armedFires.incrementAndGet()
        if (fires.size > 5_000) fires.entries.removeIf { f.atMs - it.value.atMs > EVIDENCE_TTL_MS }
        fires[f.mint] = f
        try { openClock9025(f) } catch (_: Throwable) {}   // V5.0.9025 — the fire's clock starts at its trigger print
        try { PipelineHealthCollector.labelInc("LAUNCH_SNIPER_ARMED_FIRE_8748") } catch (_: Throwable) {}
        try { com.lifecyclebot.network.HeliusCurveTape8354.ask8354(f.mint, f.atMs) } catch (_: Throwable) {}
        try {
            val added = com.lifecyclebot.engine.GlobalTradeRegistry.addToWatchlist(f.mint, f.mint.take(6), "LAUNCH_SNIPER_8748",
                initialMcap = f.capUsd)
            if (added.added) watchAdds.incrementAndGet()
        } catch (_: Throwable) {}
        // V5.0.8949 — and the coin's full pipeline runs now, not when the loop's rotation reaches it
        try { onArmed8949?.let { it(f.mint); runs8949.incrementAndGet() } } catch (_: Throwable) {}
        // V5.0.8952 — an armed fire earns the coin pump.fun's own per-trade stream (selective, budgeted)
        try { com.lifecyclebot.network.PumpFunWS.deserve8952(f.mint, "LAUNCH_RULE") } catch (_: Throwable) {}
    }

    /**
     * V5.0.8824 — NetEdge8030.preTradeCostPct8329: is [mint] inside an armed fire's evidence window? Such an entry's record is
     * the replay's own net outcome on the same trigger, every dump through the stop included, so the band's average gap
     * (PocketLedger8610.gapCostPct8823) is not charged on top of it a second time. Pure read; counts nothing.
     */
    // Network delay spends the replay trigger's window; receipt must never restart the clock.
    internal fun fireElapsed9043(f: Fire, nowMs: Long, elapsedMs: Long = System.nanoTime() / 1_000_000L): Long =
        f.receivedElapsedMs9043?.let { f.atMs - minOf(f.triggerEventMs, f.atMs) + elapsedMs - it }
            ?: (nowMs - minOf(f.triggerEventMs, f.atMs))

    internal fun liveFire8959(f: Fire, nowMs: Long): Boolean = liveFireAtDelay9047(f, nowMs, requiredDelayMs8749())

    /** V5.0.9220 — is [mint] carrying a live ARMED rule fire at [nowMs] (what [evidence8748] would serve)? A read only: nothing is served or counted. */
    fun firing9220(mint: String, nowMs: Long): Boolean = fires[mint]?.let { it.mint == mint && liveFire8959(it, nowMs) } == true

    /** A slower current runtime cannot reuse a faster grade. Recovery never renews this fire's original deadline. */
    internal fun liveFireAtDelay9047(f: Fire, nowMs: Long, requiredDelayMs: Long): Boolean = f.armed &&
        latencyFits9047(minOf(f.proofDelayMs9047, window8968(f.gradedDelayMs8968)), requiredDelayMs) &&
        (f.receivedElapsedMs9043 != null || nowMs >= f.atMs) && fireElapsed9043(f, nowMs) in 0L..window8968(f.gradedDelayMs8968)

    internal fun deadlineElapsed9043(f: Fire): Long? = f.receivedElapsedMs9043?.let {
        it + window8968(f.gradedDelayMs8968) - (f.atMs - minOf(f.triggerEventMs, f.atMs))
    }

    /**
     * V5.0.8968 §A_RULE_IS_TRADED_AT_THE_DELAY_IT_WAS_PROVEN_AT — live, 22-23 Nov (owner's export, 32 closes): every buy of a
     * pump.fun coin under a $20k cap lost (10 of 10, -0.052 SOL, held 0.4-11 min), bought at $9.8k-$17.9k while the armed rule
     * fires at a $5k cap; the $20k-$1M buys made +0.062 SOL (8 of 18 won). 8749's own finding: entering a launch 10 s after
     * the trigger averaged +26..+50 %, 30 s after -4..-6 % (-23 % without the best three) — the delay IS the strategy — and
     * the replay grades the rule at its own delay (+20 s), yet a fire stayed evidence for 120 s (EVIDENCE_TTL_MS), through
     * every data wait and the 8948 evidence slot, so the coin was admitted at a delay the rule was never proven at. The
     * bot's own decision reads agree (edge_research, 25 h, first decision per coin, pump.fun under $20k: n562 mean -17 %,
     * median -21..-27 %, and still -8..-12 % under the rule's own stop 35 % / take 5x). A launch or base rule's fire is now
     * evidence only for its graded delay; after that the coin is judged on its own record like any other. A signal rule
     * (graded without a delay here) keeps the 120 s. Nothing is switched off: the rule still fires, arms, watches and
     * learns, and a coin reached inside its delay trades exactly as before.
     */
    internal fun window8968(gradedDelayMs: Long): Long =
        if (gradedDelayMs > 0L) minOf(gradedDelayMs, EVIDENCE_TTL_MS) else EVIDENCE_TTL_MS

    fun armedWindow8824(mint: String, nowMs: Long): Boolean =
        mint.isNotBlank() && fires[mint]?.let { liveFire8959(it, nowMs) } == true

    /** CandidateAdmission8136: the armed fire on [mint] as market-cell evidence, or null. */
    fun evidence8748(mint: String, nowMs: Long, capturedFire9043: Fire? = fires[mint]): CandidateAdmission8136.Evidence8136? {
        val f = capturedFire9043?.takeIf { it.mint == mint && liveFire8959(it, nowMs) } ?: return null
        evidenceServed.incrementAndGet()
        return CandidateAdmission8136.Evidence8136(KIND_8748, f.ruleId, f.n, f.exTop3, f.exTop3Se,
            runnerRate = f.tenX, netOfCost = true)
    }

    /**
     * V5.0.9025 §AN_ARMED_FIRE_IS_BOUGHT_IN_THE_SECONDS_IT_WAS_PROVEN_IN — owner, 26 Nov: "runners being missed left and
     * right ... the rest of the runner work completed properly". The 03:49 capture (5.0.9023, 16.5 min): the launch rule
     * was ARMED (cap$5k buys>=3 +20s, forward n5913 +7.7 +-2.2 %), fired armed 12 times, its coins were admitted, and ONE
     * buy landed, 88 s after its trigger. The owner's launch-hour export of the same morning (2,590 pump.fun launches,
     * 48 h, 10-second bars, filled at the next bar's open +3 %, sold -6 %, 35 % stop, the doctrine line from a 2x peak)
     * dates the edge: a launch still printing bought at 0 s +21.3 +-5.3 %, at 10 s +16.0 +-4.6, at 20-30 s +7, at 60 s
     * +3.6 +-4.8, at 120 s -0.3, at 180 s -7.3 +-3.7, at 300 s -10.3, at 900 s -13.9. The runners are bought in their first
     * half minute or not at all; a buy 88 s after the trigger is a buy of the same coins at a loss.
     *  - [fireRecord9025]: the live armed fire's own record, for LaneAuthority8577.fireDecision9025 — inside the fire's
     *    graded window the learned short-term refusals are advisory (the replay graded every fire of the trigger, the
     *    ones those records refuse included); safety, the door's proofs, the high, critical data and sizing bind.
     *  - the clock ([clockLine9025]): every armed fire's seconds from its trigger to its first admission verdict, its
     *    gate verdict and its landed buy, and how each fire ended, so a capture states where the seconds go.
     */
    fun fireRecord9025(mint: String, nowMs: Long): Double? = fireRecord9043(fires[mint], nowMs)

    internal fun fireRecord9043(fire: Fire?, nowMs: Long): Double? =
        fire?.takeIf { liveFire8959(it, nowMs) }?.exTop3?.takeIf { it.isFinite() }

    private const val MAX_CLOCKS_9025 = 300
    private data class Verdict9043(val ms: Long, val value: String, val lane: String, val version: Long)
    private class Clock9025(val id: String, val mint: String, val t0: Long, val receivedMs: Long,
                            val receivedElapsedMs: Long, val ageMs: Long, val capUsd: Double, val windowMs: Long,
                            val legacyClock: Boolean = false) {
        var firstAdm: Verdict9043? = null; var lastAdm: Verdict9043? = null
        var admitMs = -1L
        var firstGate: Verdict9043? = null; var lastGate: Verdict9043? = null; var allowMs = -1L
        var landMs = -1L; var signature = ""; var landedOnFire9064 = false
        // V5.0.9209 — what the fast lane did with this fire, the gate a pass returned at, and the cause under its first refusal
        var slotMs9209 = -1L; var noSlot9209 = false; var passEndMs9209 = -1L; var exit9209 = ""; var why9209 = ""
        fun noteStage9209(stage: String, ms: Long) {
            if (stage == STAGE_SLOT_9209) { if (slotMs9209 < 0L) slotMs9209 = ms }
            else if (stage == STAGE_NO_SLOT_9209) noSlot9209 = true
            else if (stage == STAGE_PASS_END_9209) { if (passEndMs9209 < 0L) passEndMs9209 = ms }
        }
        fun noteExit9209(gate: String, ms: Long) {
            if (firstAdm == null && exit9209.isEmpty() && ms in 0L..600_000L) exit9209 = gate.take(40)
        }
        fun elapsed(nowMs: Long, elapsedMs: Long): Long = if (legacyClock) nowMs - t0
            else receivedMs - t0 + elapsedMs - receivedElapsedMs
        fun ending(): String = when {
            landMs >= 0L -> if (landMs <= windowMs) "LANDED_IN_WINDOW" else "LANDED_LATE"
            allowMs >= 0L -> "GATE_ALLOWED_NOT_LANDED"
            lastGate != null -> "GATE:${lastGate!!.value}"
            admitMs >= 0L -> "ADMITTED_NO_GATE_VERDICT"
            lastAdm != null -> "ADM:${lastAdm!!.value}"
            else -> "NEVER_JUDGED"
        }
        fun row(): String = "${mint.take(6)} id=${id.hashCode().toUInt().toString(16)} age${ageMs / 1000}s \$${"%.0f".format(capUsd)} win${windowMs / 1000}s" +
            (firstAdm?.let { " adm+${it.ms / 1000}s:${it.value.take(44)}@${it.lane}/${it.version}" } ?: " adm-") +
            (if (admitMs >= 0L) " admit+${admitMs / 1000}s" else "") +
            (firstGate?.let { " gate+${it.ms / 1000}s:${it.value.take(44)}@${it.lane}/${it.version}" } ?: "") +
            (lastGate?.takeIf { it != firstGate }?.let { " lastGate+${it.ms / 1000}s:${it.value.take(44)}@${it.lane}/${it.version}" } ?: "") +
            (if (allowMs >= 0L) " allow+${allowMs / 1000}s" else "") +
            (if (landMs >= 0L) " land+${landMs / 1000}s sig=${signature.take(12)} support="+(if(landedOnFire9064)"LAUNCH" else "INDEPENDENT") else "")
    }
    private data class DecisionKey9043(val mint: String, val lane: String, val version: Long)
    private class DecisionLink9043(val opportunity: String) {
        var admitted = false; var gateAllowed = false; var ambiguous = false; var fireDependent = false
    }
    private data class TicketBinding9043(val opportunity: String, val fireDependent: Boolean,
        val deadlineElapsedMs: Long, val deadlineWallMs: Long, val legacyClock: Boolean, val refusal: String? = null)
    private val clocks9025 = ConcurrentHashMap<String, Clock9025>()
    private val decisions9043 = HashMap<DecisionKey9043, DecisionLink9043>()
    private val tickets9043 = ConcurrentHashMap<String, TicketBinding9043>()
    private val lineageLock9043 = Any()
    private val openedCount9043 = AtomicLong(); private val retiredCount9043 = AtomicLong()
    private val admittedInWindow9043 = AtomicLong(); private val allowedInWindow9043 = AtomicLong()
    private val landedCount9043 = AtomicLong(); private val landedInWindow9043 = AtomicLong()
    private val unmatchedAdmission9043 = AtomicLong(); private val unmatchedGate9043 = AtomicLong()
    private val unmatchedTicket9043 = AtomicLong(); private val unmatchedLanding9043 = AtomicLong()
    private val archivedEndings9043 = HashMap<String, Long>()

    private fun trace9043(event: String, detail: String) {
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle(event, detail) } catch (_: Throwable) {}
    }

    internal fun clockWhy9025(reason: String?): String =
        (reason ?: "").removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').trim().take(44).ifBlank { "UNNAMED" }

    /** Snapshot the fire identity while the candidate is built; later callbacks never resolve it by mint alone. */
    fun capturedFire9043(mint: String, nowMs: Long): Fire? = fires[mint]
        ?.takeIf { it.armed && fireElapsed9043(it, nowMs) in 0L..600_000L }

    internal fun opportunity9043(fire: Fire): Pair<String, Long> =
        fire.opportunityId9043 to minOf(fire.triggerEventMs, fire.atMs) + window8968(fire.gradedDelayMs8968)

    private fun openClock9025(f: Fire) = openClock9043(Clock9025(f.opportunityId9043, f.mint,
        minOf(f.triggerEventMs, f.atMs), f.atMs, f.receivedElapsedMs9043 ?: System.nanoTime() / 1_000_000L,
        f.ageMs, f.capUsd, window8968(f.gradedDelayMs8968)))

    private fun openClock9043(clock: Clock9025) {
        synchronized(lineageLock9043) {
            if (clocks9025.containsKey(clock.id)) return
            if (clocks9025.size >= MAX_CLOCKS_9025) {
                // Retiring diagnostics never removes the fire from cumulative denominators; unresolved outcomes are explicit.
                val old = clocks9025.values.minByOrNull { it.receivedElapsedMs }!!
                synchronized(old) {
                    val ending = if (old.landMs >= 0L) old.ending() else "RETIRED_UNRESOLVED:${old.ending()}"
                    archivedEndings9043[ending] = (archivedEndings9043[ending] ?: 0L) + 1L
                }
                clocks9025.remove(old.id); retiredCount9043.incrementAndGet()
                decisions9043.entries.removeIf { it.value.opportunity == old.id }
                // Ticket deadlines survive diagnostic row retirement. Losing a clock cannot authorize a late send.
            }
            clocks9025[clock.id] = clock; openedCount9043.incrementAndGet()
            trace9043("LAUNCH_OPPORTUNITY_OPEN_9043", "opportunityId=${clock.id} mint=${clock.mint} sourceMs=${clock.t0} receivedMs=${clock.receivedMs} receivedElapsedMs=${clock.receivedElapsedMs} windowMs=${clock.windowMs}")
        }
    }

    /** CandidateAdmission (LIVE): identity was captured during construction, before another fire can replace the mint's latest. */
    fun noteAdmission9025(mint: String, terminal: String, reason: String?, nowMs: Long = System.currentTimeMillis(),
                          lane: String = "LEGACY", candidateVersion: Long = 0L, opportunityId: String = "",
                          elapsedMs: Long = System.nanoTime() / 1_000_000L, fireDependent: Boolean = false, detail: String = "") {
        synchronized(lineageLock9043) {
            val c = clocks9025[opportunityId] ?: clocks9025.values.singleOrNull { it.mint == mint && it.legacyClock && lane == "LEGACY" }
            if (c == null || c.mint != mint) { if (opportunityId.isNotBlank()) unmatchedAdmission9043.incrementAndGet(); return }
            val ms = c.elapsed(nowMs, elapsedMs)
            if (ms < 0L) { unmatchedAdmission9043.incrementAndGet(); return }
            val key = DecisionKey9043(mint, lane.trim().uppercase(), candidateVersion)
            val link = decisions9043.getOrPut(key) { DecisionLink9043(c.id) }
            if (link.opportunity != c.id) { link.ambiguous = true; unmatchedAdmission9043.incrementAndGet() }
            link.admitted = terminal == "ADMIT"; link.gateAllowed = false
            // Same version is not a new authorization identity: a later independent claim cannot rewrite its origin.
            link.fireDependent = link.fireDependent || fireDependent
            synchronized(c) {
                val v = Verdict9043(ms, "$terminal:${clockWhy9025(reason)}", key.lane, candidateVersion)
                if (c.firstAdm == null) c.firstAdm = v
                c.lastAdm = v
                if (c.why9209.isEmpty() && terminal != "ADMIT" && detail.isNotBlank()) c.why9209 = "${clockWhy9025(reason)}>${detail.take(48)}"   // V5.0.9209
                if (terminal == "ADMIT" && c.admitMs < 0L) {
                    c.admitMs = ms; if (ms <= c.windowMs) admittedInWindow9043.incrementAndGet()
                }
            }
        }
    }

    /*
     * V5.0.9209 §WHERE_A_FIRE_S_SECONDS_GO_AND_WHAT_REFUSED_IT — owner, 3 Dec: "the bot sees the tokens sees the buys sees the
     * sells sees the potential gains but isnt capitalising". 2 Dec 12:06 (5.0.9181): 128 armed fires, 3 admitted inside their
     * window, none allowed by the gate in time, none landed; first verdict a median 33 s after the trigger's chain time
     * against a 30-40 s window; 34 fires never judged; 31 ended SAFETY_REFUSED_8136 and 14 STRUCTURAL_RISK_8136 with the
     * cause under those names not stated anywhere in the report. The same report's fast lane: 46 armed launch-rule fires
     * ran, 51 found no slot. The clock gave one number for the whole path. This adds, per fire, each leg of it:
     *   heardAt   the trigger print's receipt, seconds after its chain time (the feed's share);
     *   slotAt    the fast lane's slot (FastLane8962.noteFire9209), or that none was free;
     *   passEndAt the first full pass's return (the pipeline's share);
     *   the gate a pass returned at before any lane ran (OwnershipChain8364.onCycleExit8869);
     *   the cause inside the first refusal's own trace (the safety reason, the structural reason).
     * RECORDED ONLY: nothing here admits, refuses or times a trade.
     */
    internal const val STAGE_SLOT_9209 = "SLOT"
    internal const val STAGE_NO_SLOT_9209 = "NO_SLOT"
    internal const val STAGE_PASS_END_9209 = "PASS_END"

    /** Pure: the named cause inside an admission trace (the safety reason, the structural reason), or "". */
    internal fun traceDetail9209(trace: List<String>): String =
        trace.firstOrNull { it.startsWith("safety=") || it.startsWith("structure=") }?.substringAfter('=')?.trim()?.take(48).orEmpty()

    /** Pure: why a fire whose window passed carries no verdict. */
    internal fun neverWhy9209(slot: Boolean, noSlot: Boolean, passEnded: Boolean, exit: String): String = when {
        exit.isNotEmpty() -> "CYCLE_EXIT:$exit"
        slot && passEnded -> "PASS_RAN_NO_CANDIDATE"
        slot -> "PASS_NOT_FINISHED"
        noSlot -> "NO_SLOT"
        else -> "NOT_DISPATCHED"
    }

    /** FastLane8962.noteFire9209 / notePassEnd9209: what the fast lane did with the fire [opportunityId]. */
    fun noteDispatch9209(opportunityId: String, stage: String, nowMs: Long = System.currentTimeMillis(),
                         elapsedMs: Long = System.nanoTime() / 1_000_000L) {
        val c = clocks9025[opportunityId] ?: return
        synchronized(c) { c.noteStage9209(stage, c.elapsed(nowMs, elapsedMs)) }
    }

    /** OwnershipChain8364.onCycleExit8869: a pass of [mint] returned before any lane ran, at [gate]. First one per unjudged fire. */
    fun noteCycleExit9209(mint: String, gate: String, nowMs: Long = System.currentTimeMillis(),
                          elapsedMs: Long = System.nanoTime() / 1_000_000L) {
        if (clocks9025.isEmpty()) return
        for (c in clocks9025.values) {
            if (c.mint != mint) continue
            synchronized(c) { c.noteExit9209(gate, c.elapsed(nowMs, elapsedMs)) }
        }
    }

    fun traceLine9209(nowMs: Long = System.currentTimeMillis(), elapsedMs: Long = System.nanoTime() / 1_000_000L): String {
        val all = clocks9025.values.toList()
        var got = 0; var none = 0; var notAsked = 0
        val never = HashMap<String, Int>(); val why = HashMap<String, Int>()
        val heard = ArrayList<Long>(); val slotAt = ArrayList<Long>(); val passEnd = ArrayList<Long>()
        for (c in all) {
            synchronized(c) {
                if (c.slotMs9209 >= 0L) { got++; slotAt.add(c.slotMs9209) } else if (c.noSlot9209) none++ else notAsked++
                if (c.passEndMs9209 >= 0L) passEnd.add(c.passEndMs9209)
                if (c.why9209.isNotEmpty()) why[c.why9209] = (why[c.why9209] ?: 0) + 1
                val unjudged = c.firstAdm == null && c.landMs < 0L && c.elapsed(nowMs, elapsedMs) > c.windowMs
                val k = if (unjudged) neverWhy9209(c.slotMs9209 >= 0L, c.noSlot9209, c.passEndMs9209 >= 0L, c.exit9209) else ""
                if (k.isNotEmpty()) never[k] = (never[k] ?: 0) + 1
                heard.add(c.receivedMs - c.t0)
            }
        }
        fun q(xs: List<Long>, p: Double): String = if (xs.isEmpty()) "-" else "${"%.1f".format(xs.sorted()[minOf(xs.size - 1, (xs.size * p).toInt())] / 1000.0)}s"
        fun legs(xs: List<Long>): String = "n=${xs.size} p50=${q(xs, 0.5)} p90=${q(xs, 0.9)}"
        fun show(m: Map<String, Int>): String = m.entries.sortedByDescending { it.value }.take(12).joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" }
        return "fireTrace9209[retained=${all.size} heardAt{${legs(heard)}} slot{got=$got none=$none notAsked=$notAsked} slotAt{${legs(slotAt)}} " +
            "passEndAt{${legs(passEnd)}} neverJudged{${show(never)}} refusedWhy{${show(why)}} " +
            "rule=seconds from the trigger print's chain time: heard here, fast-lane slot, first full pass returned; why an unjudged fire " +
            "has no verdict; the cause inside each fire's first refusal; recorded only]"
    }

    /** SpecialistOwnership: exact lane/version join, never whichever fire most recently happened on the same mint. */
    fun noteGate9025(mint: String, allow: Boolean, reason: String?, nowMs: Long = System.currentTimeMillis(),
                     lane: String = "LEGACY", candidateVersion: Long = 0L,
                     elapsedMs: Long = System.nanoTime() / 1_000_000L) {
        synchronized(lineageLock9043) {
            val key = DecisionKey9043(mint, lane.trim().uppercase(), candidateVersion)
            val link = decisions9043[key]
            val c = link?.takeUnless { it.ambiguous }?.let { clocks9025[it.opportunity] }
            if (link == null || c == null) { unmatchedGate9043.incrementAndGet(); return }
            val ms = c.elapsed(nowMs, elapsedMs)
            if (ms < 0L) { unmatchedGate9043.incrementAndGet(); return }
            link.gateAllowed = allow && link.admitted
            synchronized(c) {
                val v = Verdict9043(ms, if (allow) "ALLOW" else clockWhy9025(reason), key.lane, candidateVersion)
                if (c.firstGate == null) c.firstGate = v
                c.lastGate = v
                if (allow && c.allowMs < 0L) { c.allowMs = ms; if (ms <= c.windowMs) allowedInWindow9043.incrementAndGet() }
            }
        }
    }

    /** Executor: bind a validated LIVE sealed ticket once; absent or ambiguous lineage remains explicitly unmatched. */
    fun bindTicket9043(mint: String, lane: String, candidateVersion: Long, attemptId: String): Boolean = synchronized(lineageLock9043) {
        val link = decisions9043[DecisionKey9043(mint, lane.trim().uppercase(), candidateVersion)]
        if (attemptId.isBlank() || candidateVersion <= 0L || link == null || link.ambiguous || !link.admitted || !link.gateAllowed) {
            if (attemptId.isNotBlank() && link?.fireDependent == true) tickets9043.putIfAbsent(attemptId,
                TicketBinding9043(link?.opportunity.orEmpty(), true, 0L, 0L, false, "LAUNCH_LINEAGE_UNMATCHED_9043"))
            unmatchedTicket9043.incrementAndGet(); return@synchronized false
        }
        val c = clocks9025[link.opportunity] ?: return@synchronized false
        val binding = TicketBinding9043(c.id, link.fireDependent, c.receivedElapsedMs + c.windowMs - (c.receivedMs - c.t0),
            c.t0 + c.windowMs, c.legacyClock)
        val previous = tickets9043.putIfAbsent(attemptId, binding)
        if (previous == null) trace9043("LAUNCH_TICKET_BOUND_9043", "opportunityId=${c.id} mint=$mint lane=$lane candidateVersion=$candidateVersion attemptId=$attemptId fireDependent=${binding.fireDependent} deadlineElapsedMs=${binding.deadlineElapsedMs}")
        (previous == null || previous == binding).also { if (!it) unmatchedTicket9043.incrementAndGet() }
    }

    /** SignedTxLedger: last fence immediately before this signature's FIRST broadcast. Never renew on re-quote/rebind. */
    class DispatchRefused9043(val reason: String) : IllegalStateException(reason)

    fun dispatchRefusal9043(attemptId: String, nowMs: Long = System.currentTimeMillis(),
                            elapsedMs: Long = System.nanoTime() / 1_000_000L): String? {
        val b = tickets9043[attemptId] ?: return null // ordinary entry without a launch dependency
        b.refusal?.let { return it }
        if (!b.fireDependent) return null
        return if ((if (b.legacyClock) nowMs > b.deadlineWallMs else elapsedMs > b.deadlineElapsedMs))
            "LAUNCH_OPPORTUNITY_EXPIRED_9043" else null
    }

    /** Cumulative fire denominators include retired/late/unjudged opportunities; detailed rows and latency samples are bounded. */
    fun clockLine9025(nowMs: Long = System.currentTimeMillis(), elapsedMs: Long = System.nanoTime() / 1_000_000L): String = synchronized(lineageLock9043) {
        val all = clocks9025.values.sortedBy { it.t0 }
        val ends = HashMap(archivedEndings9043)
        all.forEach { c -> synchronized(c) {
            if (c.landMs >= 0L || c.elapsed(nowMs, elapsedMs) > c.windowMs) ends[c.ending()] = (ends[c.ending()] ?: 0L) + 1L
        } }
        val endings = ends.entries.sortedByDescending { it.value }.take(10).joinToString(",") { "${it.key}=${it.value}" }
        fun p50(xs: List<Long>) = if (xs.isEmpty()) "-" else "${xs.sorted()[xs.size / 2] / 1000}s"
        "fireClock9025[fires=${openedCount9043.get()} admittedInWindow=${admittedInWindow9043.get()} gateAllowInWindow=${allowedInWindow9043.get()} " +
            "landed=${landedCount9043.get()} landedInWindow=${landedInWindow9043.get()} " +
            "retainedLandingSupport9064{launch=${all.count{it.landMs>=0L && it.landedOnFire9064}} independent=${all.count{it.landMs>=0L && !it.landedOnFire9064}}} " +
            "retained=${all.size} retired=${retiredCount9043.get()} unmatched9043{admission=${unmatchedAdmission9043.get()},gate=${unmatchedGate9043.get()},ticket=${unmatchedTicket9043.get()},landing=${unmatchedLanding9043.get()}} " +
            "retainedFirstVerdict{p50=${p50(all.mapNotNull { it.firstAdm?.ms })}} retainedAdmit{p50=${p50(all.mapNotNull { it.admitMs.takeIf { v -> v >= 0L } })}} " +
            "retainedGate{p50=${p50(all.mapNotNull { it.firstGate?.ms })}} ended{${endings.ifBlank { "-" }}} " +
            "last{${all.takeLast(8).joinToString(" | ") { synchronized(it) { it.row() } }.ifBlank { "-" }}} " +
            "rule=source-event age plus monotonic elapsed time; exact lane/version/attempt/signature joins; window = the delay the rule was proven at]"
    }

    internal fun resetClocksForTest9025() = synchronized(lineageLock9043) {
        clocks9025.clear(); decisions9043.clear(); tickets9043.clear(); archivedEndings9043.clear()
        listOf(openedCount9043, retiredCount9043, admittedInWindow9043, allowedInWindow9043, landedCount9043, landedInWindow9043,
            unmatchedAdmission9043, unmatchedGate9043, unmatchedTicket9043, unmatchedLanding9043).forEach { it.set(0L) }
        synchronized(landed) { landed.clear() }
    }
    internal fun openClockForTest9025(mint: String, t0: Long, windowMs: Long) {
        resetClocksForTest9025()
        openClock9043(Clock9025("legacy:$mint:$t0", mint, t0, t0, t0, 0L, 5_000.0, windowMs, true))
    }
    internal fun openOpportunityForTest9043(id: String, mint: String, t0: Long, receivedMs: Long, elapsedMs: Long, windowMs: Long) {
        openClock9043(Clock9025(id, mint, t0, receivedMs, elapsedMs, 0L, 5_000.0, windowMs))
    }

    fun statusLine8748(): String {
        val need = requiredDelayMs8749()
        val p = LaunchReplay8744.proven8748(need)
            ?: com.lifecyclebot.engine.lab.StrategyLab8755.launchProven8755()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
        val sh = LaunchReplay8744.shadow8748(need)
        val mode = when { p != null -> "ARMED on ${p.rule.id}"; sh != null -> "SHADOW on ${sh.rule.id}"; else -> "IDLE (no replay rule with n>=50 yet)" }
        val bp = BaseFamily8754.proven8754()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
            ?: com.lifecyclebot.engine.lab.StrategyLab8755.baseProven8755()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
        val bsh = BaseFamily8754.shadow8754()?.takeIf { latencyFits9047(it.rule.delayMs, need) }
        val baseMode = when { bp != null -> "ARMED on ${bp.rule.id}"; bsh != null -> "SHADOW on ${bsh.rule.id}"; else -> "IDLE" }
        val lf = lastFire?.let { "${it.mint.take(6)} age=${it.ageMs / 1000}s cap=\$${"%.0f".format(it.capUsd)} ${if (it.armed) "armed" else "shadow"} ${it.ruleId.take(40)}" } ?: "-"
        val h = lagHistSnapshot()
        val lag = "p50=${quantileMs8749(h, LAG_EDGES_S, 0.5)?.div(1000) ?: "-"}s p75=${quantileMs8749(h, LAG_EDGES_S, 0.75)?.div(1000) ?: "-"}s " +
            "p90=${quantileMs8749(h, LAG_EDGES_S, 0.9)?.div(1000) ?: "-"}s"
        val landedLine = synchronized(landed) { if (landed.isEmpty()) "-" else "n${landed.size} p50=${landed.sorted()[landed.size / 2] / 1000}s" }
        return "sniper8748[launch:$mode base:$baseMode needDelay=${need / 1000}s tapeLag{$lag} armedLanded{$landedLine} tracked=${st.size} livePrints=${livePrints.get()} latePrints=${latePrints.get()} noBirth=${unborn.get()} ${lateFirstSightLine9212()} ${backfillLagLine9515()} " +
            "fires{shadow=${shadowFires.get()} armed=${armedFires.get()}} runNow8949=${runs8949.get()} admitted8949=${admits8949.get()} heldOnRuleStop8949=${held8949.get()} watchAdds=${watchAdds.get()} evidenceServed=${evidenceServed.get()} " +
            "attention8825{on=${LaunchReplay8744.attention8825()?.rule?.id ?: "none"} fires=${attentionFires.get()} watchlistAdds=${attentionAdds.get()}} " +
            "signals8828{${SignalReplay8828.proven8828(need)?.let { "ARMED ${it.key}" } ?: SignalReplay8828.shadow8828()?.let { "SHADOW ${it.key}" } ?: "none"} " +
            "tapes=${sigTapes.size}/$MAX_SIGNAL_TAPES_8828 fires=${signalFires.get()} armed=${signalArmed.get()} tapeFull=${signalTapeFull.get()}} " +
            "lastFire=$lf rule=every live pump.fun print checked against the replay's own trigger; buys only through admission + every safety door] " +
            clockLine9025()
    }
}
