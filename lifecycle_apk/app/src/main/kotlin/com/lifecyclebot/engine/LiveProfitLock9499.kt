package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.data.Position
import com.lifecyclebot.data.PositionSlidingLock9565
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078.ProfitReturn9465
import com.lifecyclebot.v3.scoring.FluidLearningAI
import com.lifecyclebot.engine.truth.SellLane9511
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * The per-coin rapid branch returns before RunnerGrab's green floor and can
 * hold ordinary tick/rapid exits. Carry the existing floor through that owner
 * and its single tick arbitrator. No separate sale, raw-price fallback or
 * change to the initial loss stop, rungs, hunter, or lifecycle policy.
 */
internal object LiveProfitLock9499 {
    private const val PREFIX = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_"
    private val book = ProfitFloorBook9499()
    internal val banked = BankedRunnerFloor()
    private val offers = AtomicLong()
    private val waiting = AtomicLong()
    private val waitingWhy9738 = ConcurrentHashMap<String, AtomicLong>()
    private val errors = AtomicLong()
    private val invalidated = AtomicLong()
    private val changes = ExitAudit9497.Events(16)

    // V5.0.9513 §HONEST_FLOOR. SI-01 (22:01 report) sold under the green-floor label for -1.6 %: the floor read its first
    // usable price after 2,173 polls without one, and that price was already red. The sale stands; the label and the
    // blind time are now told. RunCapture9513.RED_9513 follows the epoch, so the trigger and epoch reads are unchanged.
    private const val KEYS_9513 = 2_000
    private const val KEEP_9513 = 200
    private val lastFresh9513 = ConcurrentHashMap<String, Long>()
    private val firstRed9513 = ConcurrentHashMap<String, Long>()
    // V5.0.9925 — each floor sale's own clock, for its sell row (ExecTrace9087): when the coin's first mark under water came, the
    // mark before the trigger, the triggering mark and the sale. UXK6kw (5.0.9902 live): it fell from about +14 % to +4 % gross
    // in 5 s on chain and its sale landed about 15 s later; the row showed the send, not how late the floor saw the fall.
    internal class FloorClock9925(val firstRedMarkMs: Long, val prevMarkMs: Long, val triggerMarkMs: Long, val saleMs: Long) {
        fun line(): String = "floorClock9925{firstRedMark->sale=${if (firstRedMarkMs > 0L) "${saleMs - firstRedMarkMs}ms" else "-"} " +
            "markGap=${if (prevMarkMs > 0L) "${triggerMarkMs - prevMarkMs}ms" else "-"} triggerMarkAge=${saleMs - triggerMarkMs}ms}"
    }
    // V5.0.10001 — the last few floor sales of each coin (was one: a later sale of the same coin dropped the earlier one's clock)
    private val clocks9925 = ConcurrentHashMap<String, ConcurrentLinkedDeque<FloorClock9925>>()
    /** The floor sale clock of [mint] whose sale was nearest [nearMs] (within a minute). */
    internal fun clock9925(mint: String, nearMs: Long): FloorClock9925? =
        clocks9925[mint]?.filter { kotlin.math.abs(it.saleMs - nearMs) <= 60_000L }?.minByOrNull { kotlin.math.abs(it.saleMs - nearMs) }
    private val greenSales9513 = AtomicLong()
    private val redSales9513 = AtomicLong()
    private val blindMs9513 = ConcurrentLinkedDeque<Long>()
    private val redToSaleMs9513 = ConcurrentLinkedDeque<Long>()

    private fun keep9513(q: ConcurrentLinkedDeque<Long>, v: Long) {
        if (v < 0L) return
        q.addLast(v)
        while (q.size > KEEP_9513) q.pollFirst()
    }

    /** Pure: the label tail of a floor sale whose own trigger read [netPct]. */
    internal fun tail9513(netPct: Double): String = if (netPct < 0.0) com.lifecyclebot.engine.truth.RunCapture9513.RED_9513 else ""

    fun failed() { errors.incrementAndGet() }

    fun saved(p: ProfitReturn9465, now: Long): Double? =
        if (p.returnBasis == ExitReturnBasis9465.NET_SOL_ON_COST && ProfitFloorBook9499.markFresh9843(p.markAtMs, now))
            book.saved(p.comparisonKey) else null

    /** Normal position snapshots carry proven style even if a peak has not armed yet. */
    internal fun checkpoint9565(ts: TokenState, lot: Position): PositionSlidingLock9565? {
        if (lot.isPaperPosition || !lot.isOpen || lot.positionId.isBlank() || ts.position !== lot) return null
        val lane = RunnerDoctrine8584.entryLane8630(ts)
        val saved = lot.slidingLock9565?.takeIf { it.matches(ts.mint, lot.positionId, lot.entryTime, lane) }
        val proved = ExitStyle9175.forecastSlideBound9565(lot.positionId, ts.mint, lane, lot.entryTime, saved)
        return saved?.copy(forecastSlide = proved) ?: if (proved)
            PositionSlidingLock9565(ts.mint, lot.positionId, lot.entryTime, lane, true) else null
    }

    /** Keep the existing arm and ratchet. Below the first ratchet, cover the same lot's
     * separately booked entry fee when the peak also clears the runner's existing margin. */
    internal fun runnerFloor(p: ProfitReturn9465): Double {
        val base = GreenFloor8363.floor8370(p.peakPct, 0.0)
        if (!base.isFinite() || p.peakPct >= GreenFloor8363.RULE_3A_PEAK_PCT_8370 ||
            !p.runnerEntryFeePct.isFinite() || p.runnerEntryFeePct <= 0.0) return base
        val covered = GreenFloor8363.floor8370(p.peakPct, p.runnerEntryFeePct)
        return if (covered.isFinite()) maxOf(base, covered) else base
    }

    /**
     * V5.0.10006 §R518_A_PROFIT_LOCK_ARMS_ONLY_WITH_ROOM_FOR_THE_COINS_OWN_MOVE — 5.0.9998 live, 1 Jan 08:12-08:34 (Brisbane): the
     * green floor sold TaPQ4u at -7.4 % (trigger at -0.5 % gross, a failed first send, 8.0 s to confirm), 9BjfPi flat (-0.01 %) and,
     * earlier, AE2i9N at -13.4 %. Under +20 % the floor sat at net break even plus 0.5 (R229), so the sale's own time on chain, one
     * of the coin's own moves, carried it under entry. The floor now sits at least one of the coin's own 10 s moves above break even
     * and arms only once the peak has cleared it by one more of those moves: a coin that never had that room has no profit lock and
     * is sold by its own stop and trail, under their own names. A coin with no moves of its own yet keeps the floor as it was.
     */
    private const val BE_MARGIN_10006 = 0.5

    /** Pure: the floor [candidate] (net %) of a coin at [peak] (net %) with entry fee [feePct] and its own move [move]; NaN = not armed. */
    internal fun roomFloor10006(candidate: Double, peak: Double, feePct: Double, move: Double): Double {
        if (!candidate.isFinite() || !move.isFinite() || move <= 0.0 || !peak.isFinite()) return candidate
        val floor = maxOf(candidate, BE_MARGIN_10006 + (if (feePct.isFinite() && feePct > 0.0) feePct else 0.0) + move)
        return if (peak >= floor + move) floor else Double.NaN
    }

    /** V5.0.10018 — the green floor arms only from a +8.0 % net peak (the 2.50 % round-trip curve fee is cleared with room to spare; was +1 %). */
    const val GREEN_FLOOR_ARM_NET_PCT_10018 = 8.0
    const val MOONBAG_SELL_AT_PCT_10018 = 80.0
    const val MOONBAG_SELL_FRACTION_10018 = 0.5

    /** Pure: the moonbag trail (share of the peak PRICE given back) at net peak [peakPct]; NaN under +10 %. */
    internal fun moonbagTrail10018(peakPct: Double): Double = when {
        !peakPct.isFinite() || peakPct < 10.0 -> Double.NaN
        peakPct < 25.0 -> 0.12
        peakPct < MOONBAG_SELL_AT_PCT_10018 -> 0.18
        else -> 0.25
    }

    /** Pure: the net % floor of that trail at [peakPct]; NaN while it is not armed. */
    internal fun moonbagFloor10018(peakPct: Double): Double {
        val t = moonbagTrail10018(peakPct)
        return if (t.isFinite()) ((1.0 + peakPct / 100.0) * (1.0 - t) - 1.0) * 100.0 else Double.NaN
    }

    /** Pure: the floor candidate [candidate] at [peakPct]: NaN under the +8 % arm, else raised to the moonbag trail floor. */
    internal fun armed10018(candidate: Double, peakPct: Double): Double {
        if (!peakPct.isFinite() || peakPct < GREEN_FLOOR_ARM_NET_PCT_10018) return Double.NaN
        val trail = moonbagFloor10018(peakPct)
        return if (candidate.isFinite() && trail.isFinite()) maxOf(candidate, trail) else candidate
    }

    internal fun aboveEntry9880(pnlPct: Double, entryFeePct: Double): Boolean =
        pnlPct.isFinite() && entryFeePct.isFinite() && pnlPct > maxOf(0.0, entryFeePct)

    private fun noteClock10001(mint: String, c: FloorClock9925) {
        if (clocks9925.size > KEYS_9513 && !clocks9925.containsKey(mint)) clocks9925.clear()
        val q = clocks9925.computeIfAbsent(mint) { ConcurrentLinkedDeque() }
        q.addLast(c)
        while (q.size > 4) q.pollFirst()
    }

    /**
     * V5.0.10001 §R517_THE_FLOOR_READS_THE_BOTS_NEWEST_POOL_READ — Axon (SHITCOIN, 5.0.9986 live, 1 Jan 04:20-04:34): peak +9.7 % at
     * 572 s; its held exit quote showed +6.7 % from 698 s to 827 s and -3.0 % at 840 s, one read every 15 s. The floor (R229, break
     * even under +20 %) fired on the first quote under it, sold at -3.4 %, labelled _RED_9513. Between quotes the coin's own pool
     * or curve is read by the bot itself (HeldHotMarkAuthority7419.venueSpot9727) every few seconds. Like R510 for stops, a newer
     * read of the coin's own venue under the armed floor, net of the coin's own round trip, now sells it at once; the held quote
     * still decides when it is as new. The floor's level and R229 are unchanged.
     */
    private val lastKey10001 = ConcurrentHashMap<String, String>()
    private val venueSent10001 = ConcurrentHashMap<String, Long>()
    private val venueSales10001 = AtomicLong()

    /** Pure: does a venue read at gross [venueGross] %, less the coin's round trip [costPct] %, reach the armed net floor [floorNet] %? */
    internal fun venueBreaks10001(floorNet: Double, venueGross: Double, costPct: Double): Boolean =
        floorNet.isFinite() && venueGross.isFinite() && costPct.isFinite() && costPct >= 0.0 && venueGross - costPct <= floorNet

    private fun venueFloor10001(ts: TokenState, lot: Position, p: ProfitReturn9465?, now: Long,
                                sell: (TokenState, Double, String) -> Unit): Boolean {
        val lotKey = "${ts.mint}|${lot.positionId}|${lot.entryTime}"
        if (p != null && p.comparisonKey.startsWith("$lotKey|")) {
            if (lastKey10001.size > KEYS_9513 && !lastKey10001.containsKey(lotKey)) lastKey10001.clear()
            lastKey10001[lotKey] = p.comparisonKey
        }
        val floor = lastKey10001[lotKey]?.let { book.saved(it) } ?: return false
        if (!(lot.entryPrice > 0.0)) return false
        val (px, at) = (try { com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.venueSpot9727(ts.mint, now) } catch (_: Throwable) { null }) ?: return false
        if (now - at !in 0L..SpikeCapture7943.FRESH_MARK_MS_7944 || at < lot.entryTime) return false
        if (p != null && at <= p.markAtMs) return false   // the held quote is as new: it decides
        val gross = (px / lot.entryPrice - 1.0) * 100.0
        val cost = try { GreenFloor8363.costPct8363(ts, now) } catch (_: Throwable) { Double.NaN }
        if (!venueBreaks10001(floor, gross, cost)) return false
        if (now - (venueSent10001[lotKey] ?: 0L) < CoinExit9452.SELL_RETRY_MS_9452) return true
        if (venueSent10001.size > KEYS_9513) venueSent10001.clear()
        venueSent10001[lotKey] = now
        venueSales10001.incrementAndGet()
        noteClock10001(ts.mint, FloorClock9925(0L, p?.markAtMs ?: 0L, at, now))
        if (ts.position !== lot) return true
        sell(ts, 1.0, "COINEXIT_9452_STOP_FLOOR_GREEN_VENUE_10001_${floor.toInt()}FL_${(gross - cost).toInt()}PCT")
        return true
    }

    fun offer(ts: TokenState, p: ProfitReturn9465?, now: Long, sell: (TokenState, Double, String) -> Unit) {
        val lot = ts.position
        if (lot.isPaperPosition || !lot.isOpen || lot.positionId.isBlank()) return
        if (venueFloor10001(ts, lot, p, now, sell)) return   // V5.0.10001 (R517) — the coin's own newer venue read under the floor
        if (p == null || p.returnBasis != ExitReturnBasis9465.NET_SOL_ON_COST ||
            !ProfitFloorBook9499.markFresh9843(p.markAtMs, now)) {   // V5.0.9847 (R309) — the held quote's own freshness
            waiting.incrementAndGet()
            // V5.0.9738 — which input the floor is waiting on (26 Dec: 533 polls waiting, 0 offers, cause not shown)
            waitingWhy9738.computeIfAbsent(when {
                p == null -> "NO_VERIFIED_RETURN_" + PositionDisplayTruth8078.miss9834(ts.mint)   // V5.0.9834 — the link that failed
                p.returnBasis != ExitReturnBasis9465.NET_SOL_ON_COST -> "NOT_NET_SOL_BASIS"
                else -> ExitAudit9497.rejectedMarkClock(p.markAtMs, now)
            }) { AtomicLong() }.incrementAndGet()
            return
        }
        val key = p.comparisonKey
        if (!key.startsWith("${ts.mint}|${lot.positionId}|${lot.entryTime}|") ||
            !p.pnlPct.isFinite() || !p.peakPct.isFinite() || p.pnlPct > p.peakPct) return
        val newPositiveMark = p.peakPct > 0.0 && !book.seen(key, p.markAtMs)
        val lane = if (newPositiveMark) RunnerDoctrine8584.entryLane8630(ts) else ""
        val checkpoint = lot.slidingLock9565?.takeIf { it.matches(ts.mint, lot.positionId, lot.entryTime, lane) }
        val riding = newPositiveMark && RunnerDoctrine8584.rides8584(lane)
        val sliding = newPositiveMark && ExitStyle9175.slidesLive9499(lot.positionId, ts.mint, lane, lot.entryTime, checkpoint)
        // The runner's upper-tier whole-position floor and the separate bank are unchanged.
        val usesRunnerFloor = (p.peakPct >= RunnerBank9499.ARM && riding) ||
            (!sliding && (riding || RunnerExitProfile7277.runnerExits8468(lane, p.peakPct)))
        // V5.0.9727 (P0-05) — every established floor survives a restart, not only the sliding one: the ordinary floor is a
        // reading of the coin's volatility and age at the time, so rebuilt from the peak alone it could come back lower.
        val restoreFloor = if (newPositiveMark)
            checkpoint?.floorForNewMark(p.markAtMs, p.unitCost9565, p.peakPct) else null
        if (ts.position !== lot) return
        val before = book.saved(key)
        if (lastFresh9513.size > KEYS_9513) { lastFresh9513.clear(); firstRed9513.clear() }
        val prevFresh9513 = lastFresh9513.put(key, p.markAtMs)
        // The sell estimate already includes exit costs. Only an untouched
        // canonical lot can prove the separate entry charge on this basis.
        val fee = p.runnerEntryFeePct.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val afterEntryPct = p.pnlPct - fee
        if (before != null && afterEntryPct < 0.0) firstRed9513.putIfAbsent(key, p.markAtMs)
        if (newPositiveMark && before == null && checkpoint != null && p.markAtMs <= checkpoint.floorMarkAtMs &&
            checkpoint.sameFloorBasis(p.unitCost9565, p.peakPct)) return
        if (restoreFloor != null && (before == null || restoreFloor > before)) book.restoreLevel9565(key, restoreFloor)
        val prior = book.saved(key)
        // Carry the exact observations into the existing bounded private event.
        // Never recompute a learned stop or read volatility a second time.
        var observedVol: Double? = null
        var dynamicLevel = Double.NaN
        var fluidLevel = Double.NaN
        var bankedLevel: Double? = null
        val candidate = if (!newPositiveMark) Double.NaN else {
            if (usesRunnerFloor) {
                val base = runnerFloor(p)
                if (riding && p.pnlPct >= LifecycleHold8065.PROMOTE_PCT && p.pnlPct == p.peakPct) {
                    bankedLevel = banked.level(p, now, com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(lot.positionId))
                }
                maxOf(base, bankedLevel ?: base)
            } else {
                // The dynamic stop starts above +3%, earlier than the explicit
                // profit-floor curve. Use both and keep only positive levels.
                val age = (p.markAtMs - lot.entryTime).coerceAtLeast(0L) / 1000.0
                observedVol = ts.volatility
                val vol = observedVol ?: 50.0
                val dynamic = FluidLearningAI.getDynamicFluidStop(20.0, p.pnlPct, p.peakPct, age, vol, lane)
                val floor = FluidLearningAI.fluidProfitFloor(p.peakPct, vol, age, lane, unclamped9175 = sliding)
                dynamicLevel = dynamic
                fluidLevel = floor
                if (dynamic.isFinite()) maxOf(dynamic, floor) else floor
            }
        }
        if (ts.position !== lot) return
        // Retain the policy return separately from the candidate level.
        val candidate9593 = if (newPositiveMark) LossRecovery9593.floorFor9593(candidate, p.peakPct, lot.costSol) else candidate
        // V5.0.10006 (R518) — the floor arms only with room for the coin's own move
        val candidate10006 = if (newPositiveMark) roomFloor10006(candidate9593, p.peakPct, fee,
            try { CoinExit9452.ownMove10006(ts) } catch (_: Throwable) { null } ?: Double.NaN) else candidate9593
        val candidate10018 = if (newPositiveMark) armed10018(candidate10006, p.peakPct) else candidate10006
        // V5.0.9897 (R229 restored) — the runner floor is the one GreenFloor8363 floor: break-even under +20 %. superseded:
        // 9886's sustained level (fee + 0.65 of a sub-20 % peak after 10 s above it, read by this lock only) sold the protected
        // exits CBXQ4k, 7zkB5M, 4wDAvK at the first pullback before their +20 % tier.
        val trigger = book.observe(key, p.markAtMs, now, p.pnlPct, p.peakPct, candidate10018, CoinExit9452.SELL_RETRY_MS_9452,
            heldQuote = p.heldQuote?.observedAtMs == p.markAtMs)
        val floor = book.saved(key) ?: return
        // Save the unchanged sliding calculation on the normal position checkpoint.
        // No write on cached prints or on the hot path to disk; no saved sell intent.
        if (newPositiveMark && floor != prior && ts.position === lot &&
            p.unitCost9565.isFinite() && p.unitCost9565 > 0.0 && p.markAtMs >= lot.entryTime) {
            val forecastSlide = ExitStyle9175.forecastSlideBound9565(lot.positionId, ts.mint, lane, lot.entryTime, checkpoint)
            lot.slidingLock9565 = PositionSlidingLock9565(ts.mint, lot.positionId, lot.entryTime, lane, forecastSlide,
                floor, p.markAtMs, p.unitCost9565)
        }
        if (before != floor || trigger != null) {
            try {
                changes.add(ExitAudit9497.floorRow(key, p.markAtMs, now, p.pnlPct, p.peakPct, floor,
                    before, restoreFloor, prior, trigger, lane, newPositiveMark, usesRunnerFloor, sliding,
                    observedVol, dynamicLevel, fluidLevel, candidate, candidate9593, p.unitCost9565, p.runnerEntryFeePct, bankedLevel))
            } catch (_: Exception) { errors.incrementAndGet() }
        }
        if (ts.position !== lot) return
        if (trigger == null) {
            RunnerBank9499.offer(ts, p, now, floor, sell)
            return
        }
        // V5.0.9807 (R270) — a running coin whose own buyers are still arriving is held past the floor
        // The sale estimate covers exit costs only. A known entry fee may consume the remaining profit.
        if (aboveEntry9880(p.pnlPct, p.runnerEntryFeePct) &&
            com.lifecyclebot.engine.truth.RunnerHold9807.holds(ts.mint, lot.positionId, p.pnlPct, now)) return book.held9879(key, trigger, now)
        offers.incrementAndGet()
        if (afterEntryPct < 0.0) redSales9513.incrementAndGet() else greenSales9513.incrementAndGet()
        if (prevFresh9513 != null) keep9513(blindMs9513, p.markAtMs - prevFresh9513)
        val firstRed9925 = firstRed9513.remove(key)
        firstRed9925?.let { keep9513(redToSaleMs9513, now - it) }
        noteClock10001(ts.mint, FloorClock9925(firstRed9925 ?: 0L, prevFresh9513 ?: 0L, p.markAtMs, now))
        lastFresh9513.remove(key)
        // Two lots can cross in one millisecond. Bind the dispatch to
        // the process-unique verified cost epoch, as well as the mark.
        if (sent9724.size > KEYS_9513) sent9724.clear()
        sent9724[ts.mint + "|" + trigger + "_" + key.substringAfterLast('|')] = key
        sell(ts, 1.0, PREFIX + trigger + "_" + key.substringAfterLast('|') + tail9513(afterEntryPct))
    }

    // V5.0.9724 §A_LOCK_REFUSED_BEFORE_IT_WAS_SENT_ASKS_AGAIN_AT_ONCE. 23 Dec, 5f8DVe (peak +33.5 %, floor +13.4 %): the bank
    // quarter took the sell lock at +24.7 %; 1.4 s later the coin was at +10.7 % and the whole-position lock was refused in
    // 9 ms because of it. The quarter then cancelled itself (the floor was crossed), but the lock waited out a 3 s offer gap
    // and the lease's route-failure backoff, and sold at +4.6 %. Nothing had been signed. See ProfitFloorBook9499.unsent9724.
    private val sent9724 = ConcurrentHashMap<String, String>()
    private val refusedUnsent9724 = AtomicLong()
    private val fastRetries9724 = AtomicLong()

    /** The lock sale [reason] came back [authorityResult], not applied; [signedOpen] = a sell of the coin is signed and unsettled. */
    fun refused9724(mint: String, reason: String, authorityResult: String, signedOpen: Boolean, now: Long = System.currentTimeMillis()) {
        if (!isLock(reason) || signedOpen || authorityResult !in UNSENT_9724) return
        refusedUnsent9724.incrementAndGet()
        val proof = reason.substringAfter(PREFIX)
        val trigger = proof.substringBefore('_').toLongOrNull() ?: return
        val epoch = proof.substringAfter('_', "").takeWhile { it.isDigit() }
        val key = sent9724[mint + "|" + trigger + "_" + epoch] ?: return
        if (book.unsent9724(key, trigger, now, CoinExit9452.SELL_RETRY_MS_9452)) fastRetries9724.incrementAndGet()
    }
    private val UNSENT_9724 = setOf("FAILED_RETRYABLE", "SIGNAL_INVALIDATED")

    // A queued lock cannot follow a recovery, another buy, an expired price
    // or a different cost window. Independent hard stops and manual exits pass.
    fun isLock(reason: String) = reason.contains(PREFIX)

    fun validRequest(ts: TokenState, reason: String): Boolean {
        if (RunnerBank9499.bank(reason)) return false // a quarter cannot enter the full-sale path
        if (!reason.contains(PREFIX)) return true
        val ok = try {
            val proof = reason.substringAfter(PREFIX)
            val trigger = proof.substringBefore('_').toLongOrNull()
            val epoch = proof.substringAfter('_', "").takeWhile { it.isDigit() }.toLongOrNull()
            val now = System.currentTimeMillis()
            val p = PositionDisplayTruth8078.recheckLock9499(ts, now)
            trigger != null && p != null && epoch != null && epoch == p.comparisonKey.substringAfterLast('|').toLongOrNull() &&
                p.returnBasis == ExitReturnBasis9465.NET_SOL_ON_COST &&
                book.stillDue(p.comparisonKey, trigger, p.markAtMs, now, p.pnlPct,
                    heldQuote = p.heldQuote?.observedAtMs == p.markAtMs)
        } catch (_: Exception) { false }
        if (!ok) invalidated.incrementAndGet()
        return ok
    }

    private fun q9513(q: ConcurrentLinkedDeque<Long>): String {
        val v = q.toList()
        return if (v.isEmpty()) "-" else "p50=${SellLane9511.quantile9511(v, 0.5)} p90=${SellLane9511.quantile9511(v, 0.9)} max=${v.maxOrNull()} n=${v.size}"
    }

    fun report() = "liveFloor9499[waitingPolls=${waiting.get()} waitingOn9738{${waitingWhy9738.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} offers=${offers.get()} " +
        "invalidated=${invalidated.get()} errors=${errors.get()} ${changes.report()}] " +
        "honest9513[greenOffers=${greenSales9513.get()} redOffers=${redSales9513.get()} " +
        "refusedUnsent9724=${refusedUnsent9724.get()} fastRetries9724=${fastRetries9724.get()} venueSales10001=${venueSales10001.get()} " +
        "blindMsBeforeSale{${q9513(blindMs9513)}} firstRedToSaleMs{${q9513(redToSaleMs9513)}}] ${RunnerBank9499.report()}"
}
