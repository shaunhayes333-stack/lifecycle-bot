package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent
import com.lifecyclebot.engine.DecisionWindow9145
import com.lifecyclebot.engine.WalletManager
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8329 §ENTRY_ECONOMICS_BIND_INSIDE_8114_MODE — the owner keeps retired compatibility mode ON; the few candidate-specific,
 * blockchain-provable reads now bind inside it. 5.0.8326 live (8114 mode): 1W/7L, PF 0.08; decision-to-fill chase MOONSHOT
 * +13.5 % (3 s), EXPRESS +10.7 %, CASHGEN +6.1 %; measured round trip MOONSHOT 14.8 % / QUALITY 19.1 % / CASHGEN 8.4 %
 * against a 3.7 % modelled breakeven; ROUTE_MIN_PROMOTED_KELLY_BELOW_MIN = 34 on a Kelly of ~0; MOONSHOT four consecutive
 * losing live closes while "lane realised losing" was bypassed 20 times as if it were a label.
 *
 *  1. [laneRealisedRefusal8329] — the lane's OWN live closes (3+, mean < 0: LaneRealisedGovernor8295.tailRefuted8295) are
 *     realised money, not a label: they refuse in mode ([LANE_REALISED_BINDS_8329]_<lane>). A shut lane re-opens on
 *     provable evidence only: its next live close after the shut is a win, or the mean of its last [REOPEN_LAST_N_8329]
 *     closes is >= 0; after a re-open it re-arms only on a NEW losing close. The label-based refusals (lane labels not
 *     positive, proven-setup-only, cheat sheet) stay bypassed per the owner's choice.
 *  2. [preBroadcastRefusal8329] — immediately before the live buy is sent: the fresh executable quote (the Jupiter quote the
 *     buy is built from; the curve mark on the PumpPortal route, which has no quote) against the decision price and time
 *     sealed in the execution intent. move % net of the quote's own impact must sit under the tactic's cap
 *     ([chaseCapPct8329]: launch / breakout 8 %, pullback / reaccumulation 2.5 %, momentum 5 %, an exhausted rally none)
 *     and the move left (expected gross - move) must still clear the owner's 1.5x round trip at this size
 *     (NetEdge8030.entryClears8030 on [NetEdge8030.preTradeCostPct8329]). Otherwise the buy is not sent
 *     ([CHASE_CONSUMED_8329]_<lane>), a "missed" forward label is filed under CHASEMISS_<lane> so the refusal is graded
 *     against what happened next, and a later structural re-entry (higher-low reclaim) re-arms the coin. EntryChase7961's
 *     eight-fill learned penalty is untouched. Binds in 8114 mode: this is economics at fill time, not selection.
 *  3. [promotionReasonRefusal8329] — a sub-minimum Kelly stake is promoted to the route minimum only for one named
 *     candidate-level reason: the selected setup's own record positive on 12+ labels, an early runner (LAUNCH_EARLY plan
 *     inside the launch window; the 8320 curve exit-safety rule still binds in PreTradeHardGate), or Kelly >= 25 % of the
 *     minimum. Otherwise [PROMOTION_UNSUPPORTED_8329]_<lane>. The viable route minimum itself is unchanged.
 *  4. Cost truth lives in [NetEdge8030.preTradeCostPct8329] (max of the model and the lane's measured median once 2+ live
 *     round trips exist) and in CostLedger7962.measuredMedianPct8329. Wins are never capped.
 */
object EntryEconomics8329 {

    private fun labelInc(key: String) { try { PipelineHealthCollector.labelInc(key) } catch (_: Throwable) {} }

    // ── 1. the lane's realised closes bind in mode ──

    const val LANE_REALISED_BINDS_8329 = "ENTRY8114_LANE_REALISED_LOSING_BINDS_8329"
    const val REOPEN_LAST_N_8329 = 5

    private class Shut8329(val sinceMs: Long, val closes: Int, val meanPct: Double)
    private val shut8329 = ConcurrentHashMap<String, Shut8329>()
    private val reopenedAt8329 = ConcurrentHashMap<String, Long>()
    private val realisedBinds8329 = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: the lane's own live closes shut it (3+, mean < 0 — the LaneRealisedGovernor8295 rule). */
    fun laneShut8329(closes: Double, meanPct: Double): Boolean =
        com.lifecyclebot.engine.cortex.LaneRealisedGovernor8295.tailRefuted8295(doubleArrayOf(closes, meanPct))

    /**
     * Pure: a lane shut at [shutSinceMs] re-opens when a live close after the shut won (realised SOL > 0), or when the mean
     * realised return of its last [REOPEN_LAST_N_8329] closes is >= 0. [closes] = (atMs, realizedPnlSol, realizedReturnPct).
     */
    fun reopens8329(shutSinceMs: Long, closes: List<Triple<Long, Double, Double>>): Boolean {
        if (closes.any { it.first > shutSinceMs && it.second > 0.0 }) return true
        val last = closes.sortedByDescending { it.first }.take(REOPEN_LAST_N_8329).map { it.third }.filter { it.isFinite() }
        return last.isNotEmpty() && last.average() >= 0.0
    }

    /** Pure: after a re-open at [reopenedAtMs] the shut rule re-arms only on a NEW losing close. */
    fun rearms8329(reopenedAtMs: Long, latestCloseAtMs: Long, latestClosePnlSol: Double): Boolean =
        latestCloseAtMs > reopenedAtMs && latestClosePnlSol < 0.0

    // V5.0.9718 §A_LANES_CLOSES_ARE_LISTED_ONCE_PER_CLOSE — owner's CPU trace, 24 Dec (31.8 s): this list was the largest app cost
    // of a coin's pass (12 % of it, 13 separate samples), rebuilt for every candidate and gate: every live close's lane name
    // trimmed, upper-cased and re-mapped, then a Triple per match. terminalEnvelopes7863 hands back the SAME list object until a
    // trade is finalized (9026), so the split by lane is kept with the list it was made from. Same rows, same order.
    private class LaneCloses9718(val source: List<*>, val byLane: Map<String, List<Triple<Long, Double, Double>>>)
    @Volatile private var laneCloses9718: LaneCloses9718? = null

    /** Pure: [source] split by desk lane, each lane's rows in source order. */
    internal fun splitByLane9718(source: List<CanonicalFinalizedTradeBus6464.Envelope>): Map<String, List<Triple<Long, Double, Double>>> {
        val out = HashMap<String, ArrayList<Triple<Long, Double, Double>>>()
        for (e in source) out.getOrPut(CanonicalLaneIdentity6506.desk8392(e.lane)) { ArrayList() }
            .add(Triple(e.atMs, e.realizedPnlSol, e.realizedReturnPct))
        return out
    }

    private fun laneCloses8329(lane: String): List<Triple<Long, Double, Double>> = try {
        val source = CanonicalFinalizedTradeBus6464.terminalEnvelopes7863("live")
        val kept = laneCloses9718?.takeIf { it.source === source }
            ?: LaneCloses9718(source, splitByLane9718(source)).also { laneCloses9718 = it }
        kept.byLane[lane] ?: emptyList()
    } catch (_: Throwable) { emptyList() }

    /**
     * LiveEdgeGate7877.liveRefusal: the realised-lane refusal for [lane] now (binds in mode), else null.
     * V5.0.8424 — a shut lane is not halted: it PROBES (LaneRealisedProbe8424: one small-stake live position at a time; a
     * proven-losing lane once per two hours). [mint] names the candidate so its probe claim survives the FDG's re-asks;
     * blank = read-only (no claim).
     */
    fun laneRealisedRefusal8329(lane: String, nowMs: Long = System.currentTimeMillis(), mint: String = "", ageMin: Double = Double.NaN): String? {
        val l = CanonicalLaneIdentity6506.desk8392(lane)
        val r = try { com.lifecyclebot.engine.cortex.Cortex7885.laneRealised8295(l) } catch (_: Throwable) { null }
        if (r == null || r.size < 2 || !laneShut8329(r[0], r[1])) { shut8329.remove(l); return null }
        // V5.0.9004 — the lane's record is read at the coin's own age (EntryReceipt8500.ownAgeOpen9004)
        if (try { EntryReceipt8500.ownAgeRecordOpen9004(l, ageMin) } catch (_: Throwable) { false }) {
            labelInc("LANE_SHUT_NOT_AT_THIS_AGE_9004_$l")
            return null
        }
        val closes = laneCloses8329(l)
        val reopened = reopenedAt8329[l]
        if (reopened != null) {
            val latest = closes.maxByOrNull { it.first }
            if (latest == null || !rearms8329(reopened, latest.first, latest.second)) return null
            reopenedAt8329.remove(l)
        }
        val s = shut8329[l] ?: Shut8329(nowMs, r[0].toInt(), r[1]).also { shut8329[l] = it }
        if (reopens8329(s.sinceMs, closes)) {
            shut8329.remove(l)
            reopenedAt8329[l] = nowMs
            labelInc("ENTRY8114_LANE_REOPENED_8329_$l")
            return null
        }
        // V5.0.8424 §A_LOSING_LANE_SIZES_DOWN_IT_DOES_NOT_HALT — the shut lane probes; only an occupied slot or a proven
        // lane's probe gap refuses. superseded: `return "${LANE_REALISED_BINDS_8329}_$l"` for every candidate while shut
        // (8422: MOONSHOT shut on n3/-21.3% with nothing able to enter and so nothing able to re-open it).
        val probe8424 = LaneRealisedProbe8424.probe8424(l, mint, closes, s.sinceMs, nowMs) ?: return null
        realisedBinds8329.computeIfAbsent(l) { AtomicLong(0) }.incrementAndGet()
        labelInc("${LANE_REALISED_BINDS_8329}_$l")
        // V5.0.9707 §A_LANES_RECORD_IS_NOT_A_TOKENS_VETO — owner, 23 Dec 2026 (MASTER LOCKED ENGINEERING EXECUTION DIRECTIVE
        // rules 3 and 4): "Never reject an individual token because other tokens performed poorly. Never use lane ... profitability
        // as independent entry rejection authority." The shut lane refused every token in it but one probe at a time on the
        // average of OTHER tokens' closes. superseded: handing the probe's answer back as the refusal. The lane's would-be refusal is counted by name (the
        // research record stays), the token is judged on its own evidence by the doors that read it, and the lane's size stays
        // governed where size is decided. A null here also leaves [Candidate8136.laneProbe8424] true, so the live local guard
        // (LIVE_LANE_REALISED_LOSING_8325) cannot refuse on the lane's record either.
        labelInc("LANE_REALISED_RECORD_ONLY_9707_${l}_${probe8424.take(48)}")
        return null
    }

    // ── 2. pre-broadcast re-quote and chase check ──

    const val CHASE_CONSUMED_8329 = "ENTRY_CHASE_CONSUMED_8329"
    const val MISSED_LANE_PREFIX_8329 = "CHASEMISS_"

    /**
     * A nullable admission proof is not necessarily a usable gross forecast: an
     * earlier unpriced observation may have sealed NaN. Kotlin's `?:` does not
     * replace NaN. Re-evaluate the SAME selected setup at the fresh executable
     * quote/cost only when the bound forecast is non-finite. An unpriced fresh
     * result remains non-finite and the existing execution refusal still wins.
     */
    internal fun expectedGrossAtExecution8653(bound: Double?, fresh: () -> Double): Double =
        bound?.takeIf { it.isFinite() } ?: try { fresh() } catch (_: Exception) { Double.NaN }
    const val CAP_LAUNCH_PCT_8329 = 8.0
    const val CAP_MOMENTUM_PCT_8329 = 5.0
    const val CAP_DEFAULT_PCT_8329 = 4.0
    const val CAP_PULLBACK_PCT_8329 = 2.5
    private const val DECISION_MAX_AGE_MS_8329 = 10L * 60_000L
    private const val MOVES_RING_8329 = 60

    /**
     * Pure: the most the executable quote may sit above the decision price for this plan setup / tactic.
     * NaN = an exhausted rally (chasing a spike at fill): no move up is bought.
     */
    fun chaseCapPct8329(setup: TradePlan7739.Setup?, tactic: com.lifecyclebot.engine.learning.TacticSwitcher.Tactic?, exhaustedRally: Boolean): Double {
        if (exhaustedRally) return Double.NaN
        return when (setup) {
            TradePlan7739.Setup.LAUNCH_EARLY, TradePlan7739.Setup.BASE_BREAKOUT -> CAP_LAUNCH_PCT_8329
            TradePlan7739.Setup.PULLBACK_RECLAIM, TradePlan7739.Setup.SWEEP_RECLAIM -> CAP_PULLBACK_PCT_8329
            else -> when (tactic) {
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.BREAKOUT -> CAP_LAUNCH_PCT_8329
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.PULLBACK -> CAP_PULLBACK_PCT_8329
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.REACCUMULATION -> CAP_PULLBACK_PCT_8329
                com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.MOMENTUM -> CAP_MOMENTUM_PCT_8329
                else -> CAP_DEFAULT_PCT_8329
            }
        }
    }

    /**
     * V5.0.8723 §THE_CHASE_CAP_IS_A_DOOR_LIKE_ANY_OTHER — owner: "there isnt meant to be anything fixed". The caps above
     * (8 / 5 / 4 / 2.5 % by setup) are hand numbers; 8720 live: all three EXPRESS tickets died on this check. The economic
     * test in [consumed8329] is not a hand number: the move that is left after paying up must still clear the round trip
     * at its margin, and an exhausted rally buys no move up. The fixed cap now binds a lane only once that lane's own
     * chase-miss record (the coins this check turned away, graded forward under [MISSED_LANE_PREFIX_8329]) proves they
     * lose, on the bar every learned door earns its right to bind (GateOutcome8418.protects8715: 40+ graded, mean + SE
     * below zero). Until then the economics and the exhaustion test decide.
     */
    fun chaseCapBinds8723(n: Int, meanPct: Double, sePct: Double): Boolean =
        n >= 40 && meanPct.isFinite() && sePct.isFinite() && meanPct + sePct < 0.0
    /** The cap handed to [consumed8329] when the fixed one has not earned its right to bind. */
    const val UNCAPPED_8723 = 1.0e9

    /**
     * Pure: why the edge is consumed at the quote, else null. [movePct] = quote vs decision price (positive = dearer),
     * [capPct] from [chaseCapPct8329], [expectedGrossPct] the move the entry was admitted on, [costPct] the round trip at
     * this size. A cheaper or unchanged quote never refuses.
     */
    fun consumed8329(movePct: Double, capPct: Double, expectedGrossPct: Double, costPct: Double, margin: Double = NetEdge8030.EDGE_MULT): String? {
        // RunnerGrab also calls this during scouting, before an admitted mark can exist.
        // preBroadcastRefusal8329 separately requires a comparable quote at the live send boundary.
        if (!movePct.isFinite()) return null
        if (movePct > 0.0 && !capPct.isFinite()) return "EXHAUSTED_RALLY"
        if (movePct > capPct) return "OVER_CAP"
        if (!expectedGrossPct.isFinite() || !costPct.isFinite()) return "ECONOMICS_UNAVAILABLE"
        val chase = movePct.coerceAtLeast(0.0)
        val remainingPct = (expectedGrossPct - chase) / (1.0 + chase / 100.0)
        if (NetEdge8030.entryClears8030(remainingPct, costPct, margin)) return null
        // V5.0.8918 §THE_SEND_JUDGES_THE_MOVE — when the expected move would not clear the margin even unmoved, it was not the
        // move that consumed it: the admission approved these economics on its own proof (EXECUTION_ECONOMICS_8136 decided
        // them). The send then binds what the move did: what remains must still beat the round trip. 21 Nov 23:01 (5.0.8917):
        // MAYA CASHGEN expected 5.68 % cost 3.03 % refused EDGE_CONSUMED on a 1.59 % move.
        if (!NetEdge8030.entryClears8030(expectedGrossPct, costPct, margin)) {
            if (remainingPct > costPct) { admissionStood8918.incrementAndGet(); return null }
        }
        return "EDGE_CONSUMED"
    }

    /**
     * The sealed LIVE buy already passed admission. A real adverse move can spend
     * its remaining edge; a fresh recheck must not apply a higher hurdle just
     * because the sealed forecast started out stronger. Order/price/route guards
     * are checked independently; this helper never authorizes a submission.
     */
    internal fun sealedMoveRefusal9563(
        movePct: Double, capPct: Double, expectedGrossPct: Double, costPct: Double,
    ): String? {
        if (!movePct.isFinite()) return "ECONOMICS_UNAVAILABLE"
        if (movePct > 0.0 && !capPct.isFinite()) return "EXHAUSTED_RALLY"
        if (movePct > capPct) return "OVER_CAP"
        if (!expectedGrossPct.isFinite() || !costPct.isFinite() || costPct < 0.0) return "ECONOMICS_UNAVAILABLE"
        val chase = movePct.coerceAtLeast(0.0)
        val remainingPct = (expectedGrossPct - chase) / (1.0 + chase / 100.0)
        return if (remainingPct > costPct) null else "EDGE_CONSUMED"
    }

    /** Pure (V5.0.9619): an early-desk admit's send check: the price guards of [sealedMoveRefusal9563], without the cost. */
    internal fun deskChase9619(movePct: Double, capPct: Double): String? {
        if (!movePct.isFinite()) return "ECONOMICS_UNAVAILABLE"
        if (movePct > 0.0 && !capPct.isFinite()) return "EXHAUSTED_RALLY"
        if (movePct > capPct) return "OVER_CAP"
        return null
    }

    /** Pure: the USD price one UI token costs at a quote of [outRaw] raw tokens for [inSol] SOL; NaN when unknown. */
    fun quotePxUsd8329(inSol: Double, outRaw: Long, decimals: Int?, solUsd: Double): Double {
        if (decimals == null || decimals < 0 || decimals > 18 || outRaw <= 0L || !(inSol > 0.0) || !(solUsd > 0.0)) return Double.NaN
        val ui = outRaw.toDouble() / Math.pow(10.0, decimals.toDouble())
        return if (ui > 0.0) inSol * solUsd / ui else Double.NaN
    }

    /** Pure: the market move since the decision, net of the quote's own [impactPct] (already charged by the cost model). */
    fun quoteMovePct8329(decisionPx: Double, quotePx: Double, impactPct: Double): Double? {
        val raw = EntryChase7961.chasePct7961(decisionPx, quotePx) ?: return null
        val impact = if (impactPct.isFinite() && impactPct > 0.0) impactPct else 0.0
        return raw - impact
    }

    private val lastChase8726 = ConcurrentHashMap<String, String>()
    /** The numbers the last chase refusal of [mint] was made on, or null. */
    fun lastChaseDetail8726(mint: String): String? = lastChase8726[mint]

    private class ChaseBook8329 { val checked = AtomicLong(0); val consumed = AtomicLong(0); val moves = ArrayDeque<Double>() }

    /** V5.0.8918 — how long past a LIVE ticket's expiry the send may still go when the re-quote passes (ticket 45 s + 75 s). */
    internal const val LATE_SEND_GRACE_MS_8918 = 75_000L
    private val lateSent8918 = AtomicLong(0)
    private val admissionStood8918 = AtomicLong(0)

    // V5.0.8919 §WHERE_THE_SECONDS_GO — owner, 22 Nov 00:05: "fix it!!!" (the 11-20 s from decision to send). The chase detail
    // measured only mark -> send. Each send now files the two parts: the decision's mark age when the ticket was sealed
    // (mark -> seal: a decision made on an old price) and seal -> send (the ticket waiting for the executor), median and p90
    // over the last [TIMING_RING_8919] sends, so the fix is aimed at the part that is slow.
    private const val TIMING_RING_8919 = 64
    private val markToSeal8919 = ArrayDeque<Long>()
    private val sealToSend8919 = ArrayDeque<Long>()

    private fun noteTiming8919(markAtMs: Long, sealedAtMs: Long, nowMs: Long) {
        if (markAtMs <= 0L || sealedAtMs <= 0L) return
        synchronized(markToSeal8919) {
            markToSeal8919.addLast((sealedAtMs - markAtMs).coerceAtLeast(0L)); sealToSend8919.addLast((nowMs - sealedAtMs).coerceAtLeast(0L))
            while (markToSeal8919.size > TIMING_RING_8919) markToSeal8919.removeFirst()
            while (sealToSend8919.size > TIMING_RING_8919) sealToSend8919.removeFirst()
        }
    }

    /** Pure (V5.0.8919): "p50/p90" seconds of [xs] (ms), or "-". */
    fun quantiles8919(xs: List<Long>): String {
        if (xs.isEmpty()) return "-"
        val s = xs.sorted()
        fun q(p: Double) = s[((s.size - 1) * p).toInt()] / 1000.0
        return "%.1f/%.1fs".format(q(0.5), q(0.9))
    }

    /** Pure (V5.0.8918): may a ticket that expired at [expiresAtMs] still be sent at [nowMs] (re-quote pending)? */
    fun lateSendAllowed8918(expiresAtMs: Long, nowMs: Long): Boolean = nowMs - expiresAtMs in 0L..LATE_SEND_GRACE_MS_8918

    /** Brief: late sends and admissions whose static economics stood at the send. */
    fun line8918(): String = "sendBoundary8918[lateSent=${lateSent8918.get()} admissionEconomicsStood=${admissionStood8918.get()} " +
        synchronized(markToSeal8919) { "markToSeal8919=${quantiles8919(markToSeal8919.toList())} sealToSend8919=${quantiles8919(sealToSend8919.toList())} n=${markToSeal8919.size} " } +
        "rule=an expired ticket is sent within ${LATE_SEND_GRACE_MS_8918 / 1000}s more when the re-quote passes; the send refuses a move that consumed the edge, " +
        "not an admission's own economics (it still refuses a remaining move at or under cost)] " + staleLine9019()   // V5.0.9019
    private val chase8329 = ConcurrentHashMap<String, ChaseBook8329>()
    private val consumedAt8329 = ConcurrentHashMap<String, Long>()

    /**
     * Executor, immediately before the live buy is sent: null = send; else the refusal (the buy is not sent). [quotePxUsd]
     * is the route quote's implied price (or the validated Pump mark), [impactPct] its own
     * impact, [source] the route for the log.
     */
    fun preBroadcastRefusal8329(
        ts: TokenState, intent: ExecutionIntent, sizeSol: Double, quotePxUsd: Double, impactPct: Double, source: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val lane = CanonicalLaneIdentity6506.desk8392(intent.canonicalLane)
        val book = chase8329.computeIfAbsent(lane) { ChaseBook8329() }
        // V5.0.9019 — the decision's own price reference: the ticket's mark, else (a ticket may be sealed without one, 7096)
        // the price its admission read; a stamp seen after this clock was read is fresh, never "stale" (PriceAge8549).
        val ref9019 = decisionRef9019(intent.executableMarkPriceUsd6613, intent.executableMarkTimestampMs6613, boundAdmissionPrice9067(intent), nowMs,
            (intent.sealPriceUsd9127 to intent.sealPriceAtMs9127).takeIf { intent.sealPriceAtMs9127 > 0L })   // V5.0.9127
        val decisionPx = ref9019?.first ?: intent.executableMarkPriceUsd6613
        val observedAt = ref9019?.second ?: intent.executableMarkTimestampMs6613
        if (ref9019 != null && !(intent.executableMarkPriceUsd6613 > 0.0 && intent.executableMarkTimestampMs6613 > 0L)) admissionPriceUsed9019.incrementAndGet()
        if (ref9019 != null && intent.executableMarkTimestampMs6613 > 0L && intent.sealPriceAtMs9127 > intent.executableMarkTimestampMs6613) sealNewerUsed9182.incrementAndGet()
        staleCause9019(intent.mint != ts.mint, observedAt, intent.expiresAtMs6613, nowMs)?.let { cause ->
            staleByCause9019.computeIfAbsent(cause) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
            labelInc("ENTRY_CHASE_DECISION_STALE_9019_${cause}_$lane")
        }
        // V5.0.8918 — a ticket past its 45 s life is still sent inside [LATE_SEND_GRACE_MS_8918] when the decision's own mark is
        // fresh: the re-quote below measures the move since the decision against the fresh executable price, which is what
        // "stale" protects. 21 Nov 22:49-22:53 (5.0.8917): DPRK refused DECISION_STALE three times with its price 1-5 s old.
        if (intent.mint != ts.mint || nowMs - observedAt !in 0L..DECISION_MAX_AGE_MS_8329 ||
            (nowMs >= intent.expiresAtMs6613 && !lateSendAllowed8918(intent.expiresAtMs6613, nowMs))) return "ENTRY_CHASE_DECISION_STALE_$lane"
        if (nowMs >= intent.expiresAtMs6613) { lateSent8918.incrementAndGet(); labelInc("ENTRY_CHASE_LATE_SEND_8918_$lane") }
        noteTiming8919(observedAt, intent.createdAt, nowMs)
        val px = quotePxUsd
        // V5.0.9228 — an incomparable price files its own numbers (21:33: the local builds stopped twice here, numbers unread)
        val move = quoteMovePct8329(decisionPx, px, impactPct) ?: run {
            incomparable9228.incrementAndGet()
            lastIncomparable9228 = "${ts.mint.take(8)}:$source decisionPx=$decisionPx quotePx=$px ratio=${if (decisionPx > 0.0) "%.3f".format(java.util.Locale.US, px / decisionPx) else "-"} " +
                "decimals=${ts.tokenMap.decimals ?: "-"} mark=${ts.lastPrice} sealPx=${intent.sealPriceUsd9127} markPx=${intent.executableMarkPriceUsd6613}"
            return "ENTRY_CHASE_PRICE_INCOMPARABLE_$lane"
        }
        if (source != "PUMPPORTAL") {
            val approvedPrice = approvedPrice9067(intent) ?: Double.NaN
            ExecTrace9087.noteSealedBuyQuote9190(intent, px, approvedPrice, nowMs)
            DecisionWindow9145.check9145(ts.mint, intent.createdAt, nowMs, px, approvedPrice,
                impactPct, intent.admissionProof?.hunterPick)?.let { reason ->
                if (lastChase8726.size > 400) lastChase8726.clear()
                lastChase8726[ts.mint] = "$source $reason approved=$approvedPrice routePrice=$px setup=${intent.admissionProof?.chosenSetup}"
                // V5.0.9708 — a sealed ticket dropped by the price band is filed under that drop and graded on its own path
                // (decision price kept above in lastChase8726): the record that says whether the band cost a coin its run.
                try { ForwardReturnLabeler7731.noteOverriddenDoor8715(ts.mint, lane, "TICKET_DROPPED_$reason", nowMs) } catch (_: Throwable) {}
                if (reason == com.lifecyclebot.engine.DecisionWindow9145.MOVED_9145) RefusalAnchor9131.noteRanAway9731(ts.mint, approvedPrice, px, nowMs)   // V5.0.9731
                return com.lifecyclebot.engine.EntryContinuity8418.PREFIX + reason
            }
        }
        if (consumedAt8329.containsKey(ts.mint) &&
            (try { com.lifecyclebot.engine.chart.StructureTracker7962.hlReclaim7962(ts.mint, nowMs) } catch (_: Throwable) { false })) {
            consumedAt8329.remove(ts.mint)
            labelInc("ENTRY_CHASE_REARMED_HL_RECLAIM_8329_$lane")
        }
        val setup = try { TradePlan7739.freshPlan7783(ts.mint, nowMs)?.setup } catch (_: Throwable) { null }
        val sel = intent.admissionProof?.chosenSetup
            ?: try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedSetup8094(ts, lane, nowMs) } catch (_: Throwable) { null }
        val tactic = try { com.lifecyclebot.engine.learning.TacticSwitcher.seedTactic8049(lane, sel) } catch (_: Throwable) { null }
        val snap = try { com.lifecyclebot.engine.TokenMetricStageRouter.snapshot(ts) } catch (_: Throwable) { null }
        // V5.0.9182 — read without the 5-minute arm, as the live gate does since 9177 (LiveEdgeGate7877.chaseRefusal8397): a
        //    5-minute spike alone is recorded there, not refused; near the high after a big run from the low still caps here.
        val exhausted = snap != null &&
            (try { LiveEdgeGate7877.chasing8065(snap.runupFromLocalLowPct, snap.currentVsPeak, Double.NaN) } catch (_: Throwable) { false })
        val liq = try { LiquidityTruth8037.hydrate8037(ts) } catch (_: Throwable) { ts.lastLiquidityUsd }
        val cost = try { NetEdge8030.preTradeCostPct8329(lane, sizeSol, liq, ts.mint, ts.lastMcap) } catch (_: Throwable) { Double.NaN }
        val expected = expectedGrossAtExecution8653(intent.admissionProof?.expectedGrossPct) {
            NetEdge8030.expectedGrossFor8153(ts, lane, sel, cost)
        }
        val desk9619 = intent.admissionProof?.reason == CandidateAdmission8136.EARLY_DESK_FIRST_9619
        // V5.0.9623 (R187) — an admitted LIVE ticket: its move is judged here, its trip is recorded (BuyPath9623.sendMove9623)
        val admitted9623 = intent.mode == "LIVE" && BuyPath9623.admittedLive9623(intent.admissionProof)
        if (!desk9619 && !admitted9623 && (!expected.isFinite() || !cost.isFinite())) return "ENTRY_CHASE_ECONOMICS_UNAVAILABLE_$lane"
        val setupCap = chaseCapPct8329(setup, tactic, exhausted)
        val missed8723 = try { ForwardReturnLabeler7731.laneStatFor7737("$MISSED_LANE_PREFIX_8329$lane") } catch (_: Throwable) { null }
        val cap = if (!setupCap.isFinite() || chaseCapBinds8723(missed8723?.n60 ?: 0, missed8723?.meanNet60Pct ?: Double.NaN, missed8723?.stderr60Pct ?: Double.NaN)) setupCap
            else UNCAPPED_8723.also { labelInc("ENTRY_CHASE_CAP_UNPROVEN_8723_$lane") }
        val hunterBand = RunnerHunter9230.bandAnswer9230(intent.admissionProof?.hunterPick, ts.mint, px, nowMs)
        val quoteCap9563 = if (hunterBand == true) UNCAPPED_8723 else cap
        val sealedGross9563 = intent.admissionProof?.expectedGrossPct
        val why = when {
            hunterBand == false -> "RUNNER_PICK_OUTSIDE_BAND"
            // V5.0.9619 (R184) — an early-desk admit keeps every price guard (the 2 % band above, the chase cap here) and no
            // cost-only refusal: its move was unreadable at its age and its trip is recorded, never a veto by itself (S11)
            desk9619 -> deskChase9619(move, quoteCap9563)
            admitted9623 -> BuyPath9623.sendMove9623(move, quoteCap9563,
                sealedGross9563?.takeIf { it.isFinite() } ?: expected).also { why9623 ->
                // what the 9563 / 8329 rule would have said, so the next report shows each coin this sent on its own move
                val old9623 = if (intent.fdgAllowed && intent.fdgVerdict == "BUY" && intent.hardNoReasons.isEmpty() &&
                    sealedGross9563 != null && sealedGross9563.isFinite() && sealedGross9563 > 0.0)
                    sealedMoveRefusal9563(move, quoteCap9563, sealedGross9563, cost)
                else if (expected.isFinite() && cost.isFinite()) consumed8329(move, quoteCap9563, expected, cost, NetEdge8030.margin8391(lane, sizeSol, cost))
                else "ECONOMICS_UNAVAILABLE"
                if (why9623 == null && old9623 != null) BuyPath9623.noteCostRecorded9623(ts.mint, lane, old9623, move,
                    sealedGross9563?.takeIf { it.isFinite() } ?: expected, cost, nowMs)
            }
            intent.mode == "LIVE" && intent.fdgAllowed && intent.fdgVerdict == "BUY" &&
                intent.hardNoReasons.isEmpty() && sealedGross9563 != null && sealedGross9563.isFinite() && sealedGross9563 > 0.0 ->
                sealedMoveRefusal9563(move, quoteCap9563, sealedGross9563, cost)
            else -> consumed8329(move, quoteCap9563, expected, cost, NetEdge8030.margin8391(lane, sizeSol, cost))
        }
        synchronized(book) {
            book.checked.incrementAndGet()
            book.moves.addLast(move)
            while (book.moves.size > MOVES_RING_8329) book.moves.removeFirst()
        }
        if (why == null) return null
        book.consumed.incrementAndGet()
        consumedAt8329[ts.mint] = nowMs
        val label = "${CHASE_CONSUMED_8329}_$lane"
        // V5.0.8726 — the numbers this refusal was made on, kept for the failed-buy record (ExecutionAttemptLease).
        if (lastChase8726.size > 400) lastChase8726.clear()
        lastChase8726[ts.mint] = "why=$why move=${"%.2f".format(move)}% cap=${if (cap.isFinite() && cap < UNCAPPED_8723) "%.1f".format(cap) else "none"}% " +
            "expected=${"%.2f".format(expected)}% cost=${"%.2f".format(cost)}% setup=${setup?.name ?: sel ?: "-"} latencyMs=${nowMs - observedAt} decisionToQuoteMs=${(nowMs - intent.createdAt).takeIf { intent.createdAt > 0L && it >= 0L } ?: "-"} source=$source"
        labelInc(label)
        labelInc("${label}_$why")
        try {
            ForensicLogger.lifecycle(CHASE_CONSUMED_8329,
                "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$lane why=$why move=${"%.2f".format(move)}% cap=${if (cap.isFinite() && cap < UNCAPPED_8723) "%.1f".format(cap) else "none"}% " +
                    "expected=${"%.2f".format(expected)}% cost=${"%.2f".format(cost)}% setup=${setup?.name ?: "-"} tactic=${tactic?.name ?: "-"} source=$source " +
                    "decisionPx=$decisionPx quotePx=$px latencyMs=${nowMs - observedAt} action=do_not_buy_wait_for_structural_reentry")
            // Graded against what happened next: a refused forward label in the lane's chase-miss pond.
            ForwardReturnLabeler7731.observe(ts, "$MISSED_LANE_PREFIX_8329$lane", false, label, nowMs)
        } catch (_: Throwable) {}
        return label
    }

    /** Executor.prepareJupiterBuy8090: the Jupiter quote the buy is built from, against the decision price. */
    fun jupiterQuoteRefusal8329(ts: TokenState, intent: ExecutionIntent, sizeSol: Double, quote: com.lifecyclebot.network.SwapQuote): String? {
        val px = quotePxUsd8329(quote.inAmount / 1_000_000_000.0, quote.outAmount, ts.tokenMap.decimals, WalletManager.freshSolPrice8163())
        return preBroadcastRefusal8329(ts, intent, sizeSol, px, quote.priceImpactPct, "JUPITER")?.let { "BUY_TERMINAL_$it" }
    }

    // ── V5.0.9019 — the decision's reference at the send (see PriceAge8549.ageMs9019) ──
    private val staleByCause9019 = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val admissionPriceUsed9019 = java.util.concurrent.atomic.AtomicLong()
    private val sealNewerUsed9182 = java.util.concurrent.atomic.AtomicLong()

    /** The immutable entry basis shared by continuity and the executable net floor on every route. */
    internal fun approvedPrice9067(intent: ExecutionIntent): Double? = approvedReference9311(intent)?.priceUsd

    /** The same approved value with its own observation, never a later TokenState mark or the ticket's receipt clock. */
    data class ApprovedReference9311(val priceUsd: Double, val observedAtMs: Long, val source: String,
                                     val venue: String, val basis: String)

    internal fun approvedReference9311(intent: ExecutionIntent): ApprovedReference9311? {
        fun seal(basis: String) = ApprovedReference9311(intent.sealPriceUsd9127, intent.sealPriceAtMs9127,
            intent.sealPriceSource9311, "", basis) // The seal's legacy price fact has no bound venue.
        if (sealNewer9182(intent.sealPriceUsd9127, intent.sealPriceAtMs9127, intent.executableMarkTimestampMs6613) != null)
            return seal("NEWER_SEAL")
        if (TokenFacts.isReading(intent.executableMarkPriceUsd6613))
            return ApprovedReference9311(intent.executableMarkPriceUsd6613, intent.executableMarkTimestampMs6613,
                intent.executableMarkSource6613, intent.executableMarkVenue9311, "SEALED_MARK")
        val admission = boundAdmissionPrice9067(intent)
        if (admission != null) return ApprovedReference9311(admission.first, admission.second,
            intent.admissionProof?.admissionPrice9067?.source.orEmpty(), "", "BOUND_ADMISSION")
        return if (intent.sealPriceAtMs9127 > 0L && TokenFacts.isReading(intent.sealPriceUsd9127)) seal("SEAL_FALLBACK") else null
    }

    /**
     * V5.0.9182 §THE_DECISION_PRICE_IS_THE_NEWEST_ONE_AT_THE_SEAL — owner, 2 Dec 11:32 on 5.0.9181: "choked to absolute shit no
     * buys getting thru". 11:26 report (52 min): 17 live tickets, 1 bought; 7 ended at the send's price checks
     * (ENTRY_CONTINUITY_8418 PRICE 3, PRICE_OUTSIDE_2PCT_9145 2, DECISION_OLDER_THAN_30S_9158 2). The mark a ticket carried was
     * already 36.5 s old at its seal (markToSeal8919 p50; p90 84.0 s, n11), so the 2 % band (DecisionWindow9145) and the 15 %
     * bound (EntryContinuity8418) measured the coin's move BEFORE the decision as a move since it. The coin's own price read at
     * the seal (sealRef9127, at most 60 s old) is now kept beside the mark when it is newer, and is then the decision's price;
     * the band, the bound and the age rule are unchanged. Pure: the seal price, or null when it is not newer than the mark.
     */
    internal fun sealNewer9182(sealPx: Double, sealAtMs: Long, markAtMs: Long): Double? =
        sealPx.takeIf { markAtMs > 0L && sealAtMs > markAtMs && TokenFacts.isReading(it) }

    /** A decision price qualifies only on the original LIVE candidate's own sealed proof. */
    fun boundAdmissionPrice9067(intent: ExecutionIntent): Pair<Double, Long>? {
        val proof = intent.admissionProof ?: return null
        val price = proof.admissionPrice9067 ?: return null
        if (intent.mode != "LIVE" || proof.mode != intent.mode || proof.mint != intent.mint ||
            proof.candidateVersion <= 0L || proof.candidateVersion != intent.candidateVersion ||
            CanonicalLaneIdentity6506.canonical(proof.lane) != CanonicalLaneIdentity6506.canonical(intent.canonicalLane) ||
            price.rank != TokenFacts.Rank.CHAIN || !ChainPrice8963.isAccountPrice9067(price.source) || !TokenFacts.isReading(price.value) ||
            price.observedAtMs <= 0L || proof.atMs - price.observedAtMs !in 0L..5_000L ||
            intent.createdAt - proof.atMs !in 0L..AdmissionEdge8180.TTL_MS_8180) return null
        return price.value to price.observedAtMs
    }

    /**
     * Pure: the (price, observed-at) a ticket's send is measured against. The ticket's own mark when it carries one; a
     * ticket sealed without a mark takes the price its admission read ([admission]); none when neither exists. A stamp
     * seen after [nowMs] was read counts as observed now.
     */
    internal fun decisionRef9019(markPx: Double, markAtMs: Long, admission: Pair<Double, Long>?, nowMs: Long,
                                 seal9127: Pair<Double, Long>? = null): Pair<Double, Long>? {
        fun at(t: Long) = if (t > nowMs && t - nowMs <= PriceAge8549.AHEAD_MAX_MS_9019) nowMs else t
        if (markPx.isFinite() && markPx > 0.0 && markAtMs > 0L) {
            // V5.0.9182 — the coin's own price read at the seal, when newer than the mark, is the decision's price (sealNewer9182)
            if (seal9127 != null && sealNewer9182(seal9127.first, seal9127.second, markAtMs) != null) return seal9127.first to at(seal9127.second)
            return markPx to at(markAtMs)
        }
        if (admission != null && admission.first.isFinite() && admission.first > 0.0 && admission.second > 0L)
            return admission.first to at(admission.second)
        // V5.0.9127 — neither: the coin's own price the decision saw when its ticket was sealed (sealRef9127)
        if (seal9127 != null && seal9127.first.isFinite() && seal9127.first > 0.0 && seal9127.second > 0L)
            return seal9127.first to at(seal9127.second)
        return null
    }

    /** V5.0.9127 — the coin's own price at a ticket's seal ([priceUsd] 0 when not taken). */
    internal class SealRef9127(val priceUsd: Double, val atMs: Long, val source: String = "")

    /** Only a witnessed fill on this SOL curve can refresh a stale seal. Never rebase a ticket after election. */
    internal fun curveSeal9885(t: TradeTape8100.Trade?, solUsd: Double, nowMs: Long, priorAtMs: Long): SealRef9127? {
        if (priorAtMs <= 0L || nowMs - priorAtMs <= 5_000L || t == null || t.atMs <= priorAtMs ||
            !TradeTape8100.freshExecutedMark(t, nowMs) || t.recvMs !in t.atMs..nowMs || t.inferred ||
            !t.sourceTimeKnown8386 || t.source.isBlank() || !t.liveSigned9885 ||
            t.pool != TradeTape8100.VENUE_CURVE_8285 || !t.sol.isFinite() || !t.tokenQty.isFinite()) return null
        val price = FirePrice9217.usd9217(t.priceSol, solUsd, t.atMs, nowMs) ?: return null
        return if (TokenFacts.isReading(price)) SealRef9127(price, t.atMs, t.source) else null
    }

    internal const val SEAL_PRICE_MAX_AGE_MS_9127 = 60_000L

    /**
     * V5.0.9127 §A_TICKET_WITHOUT_A_MARK_KEEPS_THE_PRICE_ITS_DECISION_SAW — 30 Nov 21:49 report (5.0.9126, 8.5 min): 5 tickets,
     * 0 bought; 2 of them (SHITCOIN, EXPRESS) ended BUY_TERMINAL_ENTRY_CHASE_DECISION_STALE with decisionStale9019
     * NO_DECISION_PRICE=2: sealed without a registry mark (CanonicalPriceMarkRegistry6522 had none) and with no chain-ranked
     * admission price, so the send had nothing to measure the move against and ended the ticket. The final gate decided on
     * the coin's own price; when no mark is sealed, that price (its own observed time, at most [SEAL_PRICE_MAX_AGE_MS_9127]
     * old at the seal) is kept on the ticket and is the reference the send measures the move against — the move rule itself
     * is unchanged. A ticket with a mark is sealed exactly as before.
     */
    internal fun sealRef9127(mint: String, hasMark: Boolean, nowMs: Long = System.currentTimeMillis(),
                             markAtMs9182: Long = Long.MAX_VALUE): SealRef9127 {
        // V5.0.9182 — with a mark, the coin's own price is kept only when it is newer than the mark (sealNewer9182)
        if (hasMark && markAtMs9182 == Long.MAX_VALUE) return SealRef9127(0.0, 0L)
        val ts = try { com.lifecyclebot.engine.HandoffRoute8180.tokenFor8180(mint) } catch (_: Throwable) { null } ?: return SealRef9127(0.0, 0L)
        val px = ts.lastPrice; val at = ts.lastPriceUpdate
        val priorAt = maxOf(if (TokenFacts.isReading(px)) at else 0L, if (hasMark) markAtMs9182 else 0L)
        if (priorAt > 0L && nowMs - priorAt > 5_000L && !ts.tokenMap.migratedOrGraduated &&
            com.lifecyclebot.network.PumpCurveKeys7269.keyFor(mint) != null &&
            !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) &&
            com.lifecyclebot.network.QuoteTruth8952.solCurveKnown9865(mint)) {
            curveSeal9885(TradeTape8100.lastWitnessedTrade9058(mint), WalletManager.freshSolPrice8163(nowMs),
                nowMs, priorAt)?.let { return it }
        }
        // Only the immutable fact matching this selected value AND clock can supply its source. TokenState's pool field
        // can survive a later source change, so it is deliberately not promoted to this observation's venue.
        val source = TokenFacts.priceFact(ts)?.takeIf { it.value == px && it.observedAtMs == at }?.source.orEmpty()
        return if (px.isFinite() && px > 0.0 && at > 0L && nowMs - at in 0L..SEAL_PRICE_MAX_AGE_MS_9127 && (!hasMark || at > markAtMs9182))
            SealRef9127(px, at, source) else SealRef9127(0.0, 0L)
    }

    /** Pure: why a send is refused as a stale decision, or null when it is not: the one refusal had four causes and no name. */
    internal fun staleCause9019(mintMismatch: Boolean, observedAtMs: Long, expiresAtMs: Long, nowMs: Long): String? = when {
        mintMismatch -> "MINT_MISMATCH"
        observedAtMs <= 0L -> "NO_DECISION_PRICE"
        observedAtMs > nowMs -> "PRICE_STAMPED_FAR_AHEAD"
        nowMs - observedAtMs > DECISION_MAX_AGE_MS_8329 -> "DECISION_PRICE_OLD"
        nowMs >= expiresAtMs && !lateSendAllowed8918(expiresAtMs, nowMs) -> "TICKET_EXPIRED"
        else -> null
    }

    private val incomparable9228 = AtomicLong(0)
    @Volatile private var lastIncomparable9228 = "-"

    fun staleLine9019(): String = "decisionStale9019[byCause{" +
        staleByCause9019.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        "} admissionPriceUsed=${admissionPriceUsed9019.get()} sealNewer9182=${sealNewerUsed9182.get()} priceIncomparable9228=${incomparable9228.get()} last9228[$lastIncomparable9228] rule=a price seen after the clock was read is 0 s old; a ticket sealed without a mark is measured against the price its admission read]"

    /** The unquoted Pump route needs a current mark for its comparison. */
    fun markRefusal8329(ts: TokenState, intent: ExecutionIntent, sizeSol: Double): String? {
        val now = System.currentTimeMillis()
        // V5.0.9019 — a price stamped just after this clock was read is current, not stale
        if (ts.lastPriceUpdate < intent.executableMarkTimestampMs6613 || ts.lastPriceUpdate - now > PriceAge8549.AHEAD_MAX_MS_9019)
            return "BUY_TERMINAL_ENTRY_CHASE_PUMP_MARK_STALE"
        return preBroadcastRefusal8329(ts, intent, sizeSol, ts.lastPrice, 0.0, "PUMPPORTAL", now)?.let { "BUY_TERMINAL_$it" }
    }

    /** V5.0.8521 — outAmount is an estimate; the transaction can legally land at its minimum output.
     * Keep that executable floor separate from the old chase calculation: buy impact/fees/slip are
     * already paid in this price, and must not be charged again as a complete modelled round trip.
     */
    fun jupiterFloorRefusal8521(ts: TokenState, intent: ExecutionIntent, sizeSol: Double,
                               quote: com.lifecyclebot.network.SwapQuote, builtSlippageBps: Int,
                               plannedBuyFixedSol: Double, nowMs: Long = System.currentTimeMillis(),
                               builtSimulatedOutRaw8521: Long? = null): String? {
        if (!com.lifecyclebot.engine.ExecutableEntryFloor8521.fresh8521(quote.receivedAtMs8521, nowMs))
            return "ENTRY_EXECUTABLE_QUOTE_STALE_8521"
        val minimum = if (quote.raw.has("otherAmountThreshold")) quote.raw.optString("otherAmountThreshold").toLongOrNull() else null
        if (quote.raw.has("otherAmountThreshold") && minimum == null && builtSlippageBps < 0)
            return "ENTRY_EXECUTABLE_MIN_OUT_INVALID_8521"
        val quoteBps = if (quote.raw.has("slippageBps")) quote.raw.optInt("slippageBps", -1) else null
        val floor = (if (builtSlippageBps >= 0) com.lifecyclebot.engine.ExecutableEntryFloor8521.dynamicBound8521(
            quote.outAmount, minimum, quoteBps, builtSlippageBps, builtSimulatedOutRaw8521)
            else com.lifecyclebot.engine.ExecutableEntryFloor8521.minimumOut8521(quote.outAmount, minimum, quoteBps, null))
            ?: return "ENTRY_EXECUTABLE_MIN_OUT_UNOBSERVED_8521"
        val px = quotePxUsd8329(quote.inAmount / 1_000_000_000.0, floor, ts.tokenMap.decimals, WalletManager.freshSolPrice8163())
        return executableNetRefusal8521(ts, intent, sizeSol, px, plannedBuyFixedSol,
            if (builtSlippageBps >= 0) "JUPITER_DYNAMIC_CONSERVATIVE_BOUND" else "JUPITER_QUOTE_MIN_OUT")
    }

    /** V5.0.8521 — recheck AFTER PumpPortal's build/simulation/envelope, immediately before signing.
     * A cached headline mark is not a sized curve fill. Missing/stale reserves abandon only this
     * unquoted route; the caller falls through to Jupiter's fresh quoted route for the same ticket.
     */
    fun pumpFinalRefusal8521(ts: TokenState, intent: ExecutionIntent, sizeSol: Double, slippagePct: Int,
                            plannedBuyFixedSol: Double, nowMs: Long = System.currentTimeMillis()): String? {
        val curve = CurveReserves7951.activeExitObservation(ts.mint, nowMs,
            com.lifecyclebot.engine.ExecutableEntryFloor8521.MAX_MARK_AGE_MS)
            ?: return "ENTRY_EXECUTABLE_CURVE_UNOBSERVED_8521"
        if (!com.lifecyclebot.engine.ExecutableEntryFloor8521.fresh8521(curve.observedAtMs, nowMs))
            return "ENTRY_EXECUTABLE_CURVE_STALE_8521"
        val solUsd = WalletManager.freshSolPrice8163()
        val venue = PaperVenueCost7287.venueFeePct(ts.mint, curve.realSol * solUsd, ts.lastMcap)
        val floorPx = com.lifecyclebot.engine.ExecutableEntryFloor8521.curvePrice8521(
            curve.virtualSol, curve.virtualTokens, sizeSol, solUsd,
            venue + com.lifecyclebot.engine.CostTrim8151.PUMPPORTAL_FEE_PCT_PER_SIDE_8151, slippagePct.toDouble())
            ?: return "ENTRY_EXECUTABLE_CURVE_PRICE_UNAVAILABLE_8521"
        val sizedPrice = floorPx * (1.0 - slippagePct / 100.0)
        preBroadcastRefusal8329(ts, intent, sizeSol, sizedPrice, 0.0, "PUMP_FINAL_CURVE", nowMs)?.let { return it }
        return executableNetRefusal8521(ts, intent, sizeSol, floorPx, plannedBuyFixedSol, "PUMP_CURVE_SIZED_MODEL")
    }

    /**
     * V5.0.9210 §A_BUY_BUILT_HERE_IS_PRICED_ON_WHAT_IT_READ — the final check of a locally built buy. [pumpFinalRefusal8521]
     * reads the bonding curve's stored reserves (CurveReserves7951.activeExitObservation: null for a graduated coin, so a
     * buy built on a PumpSwap pool could never pass it) and charges PumpPortal's fee, which a local build does not pay.
     * 3 Dec 03:04 (5.0.9207): AYqrdN, a graduated pump.fun coin an armed launch fire had been admitted and allowed on, was
     * built here and simulated clean (localPump9117 built=1 simClean=1), was not sent, and the quoted route's quote was then
     * refused PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153. A local build's guaranteed minimum out ([minOutRaw], from the
     * reserves it read at "processed" a moment before, its venue's fee inside it) is its executable floor on any venue. The
     * same chase rule and the same net rule judge it.
     */
    fun localFinalRefusal9210(ts: TokenState, intent: ExecutionIntent, sizeSol: Double, minOutRaw: Long, slippagePct: Int,
                              plannedBuyFixedSol: Double, nowMs: Long = System.currentTimeMillis()): String? {
        val solUsd = WalletManager.freshSolPrice8163()
        val floorPx = quotePxUsd8329(sizeSol, minOutRaw, ts.tokenMap.decimals ?: com.lifecyclebot.network.PumpLocalTx9117.TOKEN_DECIMALS_9210, solUsd)
        if (!floorPx.isFinite() || floorPx <= 0.0) return "ENTRY_EXECUTABLE_LOCAL_PRICE_UNAVAILABLE_9210"
        preBroadcastRefusal8329(ts, intent, sizeSol, floorPx * localSpotShare9210(slippagePct), 0.0, "LOCAL_BUILD_9210", nowMs)?.let { return it }
        return executableNetRefusal8521(ts, intent, sizeSol, floorPx, plannedBuyFixedSol, "LOCAL_BUILD_MIN_OUT_9210")
    }

    /** Pure: the expected price as a share of the floor price — the local builds set the minimum out at (100 - slip) % of the expected out. */
    internal fun localSpotShare9210(slippagePct: Int): Double = (100 - slippagePct.coerceIn(1, 99)) / 100.0

    /**
     * V5.0.9201 §THE_PUMP_ROUTE_IS_PRICED_BEFORE_IT_IS_BUILT — live buys 1-2 Dec (owner's 12:49 export, 37 LIVE BUY exec paths):
     * 12 PumpPortal-first legs ran BUY_QUOTE_TRY -> BUY_TX_BUILT (p50 2.0 s, max 7.0 s) and then BUY_FAILED, and the quoted
     * Jupiter route started only after (6dsryDSx +9.0 s -> +16.0 s, 8JDn5TSG +9.4 s -> +14.6 s, CyDgGBPa +8.2 s -> +14.1 s);
     * 12:06 report: ENTRY_EXECUTABLE_NET_8521 6. [pumpFinalRefusal8521]'s curve-sized net needs nothing the build makes:
     * the curve, the size and the slippage PumpPortal is asked for are known before the build, and the fixed cost is at
     * least [minFixedSol] (net only falls as the fixed cost rises: ExecutableEntryFloor8521.netWithFixedLegs8521 charges
     * the larger of the model's and the planned). A NONPOSITIVE net at that lowest cost is the final check's verdict too,
     * so the route is not built. An unobserved, stale or unpriced curve is left to the final check after the build.
     */
    fun pumpPreBuildRefusal9201(ts: TokenState, intent: ExecutionIntent, sizeSol: Double, slippagePct: Int,
                                minFixedSol: Double, nowMs: Long = System.currentTimeMillis()): String? {
        val curve = CurveReserves7951.activeExitObservation(ts.mint, nowMs,
            com.lifecyclebot.engine.ExecutableEntryFloor8521.MAX_MARK_AGE_MS) ?: return null
        if (!com.lifecyclebot.engine.ExecutableEntryFloor8521.fresh8521(curve.observedAtMs, nowMs)) return null
        val solUsd = WalletManager.freshSolPrice8163()
        val venue = PaperVenueCost7287.venueFeePct(ts.mint, curve.realSol * solUsd, ts.lastMcap)
        val floorPx = com.lifecyclebot.engine.ExecutableEntryFloor8521.curvePrice8521(
            curve.virtualSol, curve.virtualTokens, sizeSol, solUsd,
            venue + com.lifecyclebot.engine.CostTrim8151.PUMPPORTAL_FEE_PCT_PER_SIDE_8151, slippagePct.coerceIn(1, 99).toDouble())
            ?: return null
        val why = executableNetRefusal8521(ts, intent, sizeSol, floorPx, minFixedSol, "PUMP_CURVE_PRE_BUILD_9201")
        return if (why == "ENTRY_EXECUTABLE_NET_NONPOSITIVE_8521") why.also { pumpPreBuildRefused9201.incrementAndGet() } else null
    }
    private val pumpPreBuildRefused9201 = AtomicLong(0L)
    fun line9201(): String = "pumpPreBuild9201[refusedBeforeBuild=${pumpPreBuildRefused9201.get()} rule=a PumpPortal buy whose curve-sized net is " +
        "not positive at the lowest fixed cost is not built; the quoted route takes the ticket at once]"

    internal fun executableNetRefusal8521(ts: TokenState, intent: ExecutionIntent, sizeSol: Double,
                                         floorPx: Double, plannedBuyFixedSol: Double, source: String): String? {
        val lane = CanonicalLaneIdentity6506.desk8392(intent.canonicalLane)
        val liquidity = LiquidityTruth8037.hydrate8037(ts)
        val cost = NetEdge8030.preTradeCostPct8329(lane, sizeSol, liquidity, ts.mint, ts.lastMcap)
        val modelFixed = NetEdge8030.fixedRoundTripForCurrentCost8521()
        val expected = expectedGrossAtExecution8653(intent.admissionProof?.expectedGrossPct) {
            NetEdge8030.expectedGrossFor8153(ts, lane, intent.admissionProof?.chosenSetup, cost)
        }
        val fixed = com.lifecyclebot.engine.CostMeter8151.fixedLegs8521()
        val roundTripFixed = fixed.roundTripFixedSol
        val sellFixed = fixed.sellFixedSol
        // The round-trip percentage contains the average fixed leg; remove that average from
        // the same model observation, then charge one coherent set of asymmetric fixed estimates.
        val sellVariable = (com.lifecyclebot.engine.CostTrim8151.sellLegPct8418(cost) -
            (modelFixed ?: roundTripFixed) / 2.0 / sizeSol * 100.0).coerceAtLeast(0.0)
        val decisionPx = approvedPrice9067(intent) ?: Double.NaN
        val net = com.lifecyclebot.engine.ExecutableEntryFloor8521.netWithFixedLegs8521(
            decisionPx, floorPx, expected, sizeSol, sellVariable, roundTripFixed,
            sellFixed, com.lifecyclebot.engine.CostTrim8151.BUY_APP_FEE_PCT_8418, plannedBuyFixedSol)
        val refusal = if (net == null) "ENTRY_EXECUTABLE_NET_UNAVAILABLE_8521"
            else if (net <= 0.0) "ENTRY_EXECUTABLE_NET_NONPOSITIVE_8521" else null
        try {
            PipelineHealthCollector.labelInc(refusal ?: "ENTRY_EXECUTABLE_NET_OK_8521")
            ForensicLogger.lifecycle("ENTRY_EXECUTABLE_NET_8521", "mint=${ts.mint.take(10)} lane=$lane source=$source " +
                "decisionPx=$decisionPx floorPx=$floorPx expectedGross=$expected netAtFloor=$net " +
                "sizeSol=$sizeSol sellVariable=$sellVariable sellFixed=$sellFixed buyFixed=$plannedBuyFixedSol verdict=${refusal ?: "ALLOW"}")
        } catch (_: Throwable) {}
        return refusal
    }

    // ── 3. route-minimum promotion needs a reason ──

    const val PROMOTION_UNSUPPORTED_8329 = "ROUTE_MIN_PROMOTION_UNSUPPORTED_8329"
    const val SETUP_RECORD_MIN_N_8329 = 12
    const val KELLY_SHARE_OF_MIN_8329 = 0.25
    private val promoReasons8329 = ConcurrentHashMap<String, AtomicLong>()

    /**
     * Pure: the one candidate-level reason that supports promoting [requestedSol] (the Kelly stake) to [promotedSol] (the
     * route minimum), else null: the selected setup's own record positive on [SETUP_RECORD_MIN_N_8329]+ labels, an early
     * runner entry, or a stake of at least [KELLY_SHARE_OF_MIN_8329] of the minimum.
     */
    fun promotionReason8329(requestedSol: Double, promotedSol: Double, setupN: Double, setupMeanPct: Double, earlyRunner: Boolean): String? = when {
        setupN >= SETUP_RECORD_MIN_N_8329 && setupMeanPct.isFinite() && setupMeanPct > 0.0 -> "SETUP_RECORD_POSITIVE"
        earlyRunner -> "EARLY_RUNNER"
        requestedSol.isFinite() && promotedSol.isFinite() && promotedSol > 0.0 && requestedSol >= KELLY_SHARE_OF_MIN_8329 * promotedSol -> "KELLY_GE_25PCT_OF_MIN"
        else -> null
    }

    /** A LAUNCH_EARLY plan inside the launch window (the 8320 curve exit-safety rule still binds in PreTradeHardGate). */
    fun earlyRunner8329(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Boolean {
        val plan = try { TradePlan7739.freshPlan7783(ts.mint, nowMs) } catch (_: Throwable) { null } ?: return false
        if (plan.setup != TradePlan7739.Setup.LAUNCH_EARLY) return false
        val age = try { CanonicalTokenBirthTime7440.resolvedAgeMinutes(ts, nowMs) } catch (_: Throwable) { null }
        return StrategyMove8153.fresh8153(age)
    }

    /**
     * MinPromotion8188.runtimeRefusal8188 / LiveRiskPolicy7807.decide: the refusal when no candidate-level reason supports
     * promoting [requestedSol] to [promotedSol] in [laneRaw], else null (the reason is counted).
     */
    fun promotionReasonRefusal8329(mint: String, laneRaw: String, requestedSol: Double, promotedSol: Double, nowMs: Long = System.currentTimeMillis()): String? {
        if (!(promotedSol > 0.0) || !(requestedSol < promotedSol)) return null
        val lane = CanonicalLaneIdentity6506.desk8392(laneRaw)
        val ts = if (mint.isNotBlank()) try { com.lifecyclebot.engine.BotService.status.tokens[mint] } catch (_: Throwable) { null } else null
        val rec = if (ts != null) try { com.lifecyclebot.engine.cortex.LanePlaybook7907.selectedRecord8153(ts, lane, null, nowMs) } catch (_: Throwable) { null } else null
        // V5.0.8343 — a grab-lane admit (RunnerGrabLane8343: forming runner on its own evidence) is the early runner at the route minimum.
        val early = ts != null && (earlyRunner8329(ts, nowMs) || com.lifecyclebot.engine.RunnerGrabLane8343.admitted8343(mint, lane, nowMs))
        // The 8316 exploration slot (owner directive) is itself an explicit reason: a lane with no record yet earns its first
        // labels through that one bounded order, so the promotion is not refused while the slot is free.
        val reason = promotionReason8329(requestedSol, promotedSol, rec?.getOrNull(0) ?: 0.0, rec?.getOrNull(1) ?: Double.NaN, early)
            ?: (if (MinPromotion8188.explorationSlotFree8316(lane)) "EXPLORATION_SLOT_8316" else null)
        promoReasons8329.computeIfAbsent(reason ?: "UNSUPPORTED") { AtomicLong(0) }.incrementAndGet()
        if (reason != null) {
            labelInc("ROUTE_MIN_PROMOTION_REASON_8329_$reason")
            return null
        }
        val r = "${PROMOTION_UNSUPPORTED_8329}_$lane"
        labelInc(r)
        try {
            ForensicLogger.lifecycle(PROMOTION_UNSUPPORTED_8329,
                "mint=${mint.take(10)} lane=$lane requested=${"%.5f".format(requestedSol)} promoted=${"%.5f".format(promotedSol)} " +
                    "setupN=${rec?.getOrNull(0)?.toInt() ?: 0} setupMean=${rec?.getOrNull(1)?.let { "%.1f".format(it) } ?: "-"}% earlyRunner=$early action=refuse_not_promote")
        } catch (_: Throwable) {}
        return r
    }

    /**
     * V5.0.8365 — LiveRiskPolicy7807.decide's promotion verdict on the Kelly stake. [refusal8329] is
     * [promotionReasonRefusal8329] for the same stake: a stake below [Kelly8365.ROUTE_SHARE_8365] of the route minimum with
     * no named candidate-level reason (setup record positive, early runner, exploration slot) is refused as
     * [Kelly8365.KELLY_TOO_SMALL_8365] — the minimum no longer replaces a Kelly stake far below it. A stake at or above that
     * share is promoted (the route minimum still binds); a stake above the minimum is never promoted (decide uses it).
     */
    fun kellyRefusal8365(stakeSol: Double, routeMinSol: Double, refusal8329: String?): String? {
        if (refusal8329 == null) return null
        if (Kelly8365.stakeNearRoute8365(stakeSol, routeMinSol)) return null
        labelInc(Kelly8365.KELLY_TOO_SMALL_8365)
        return Kelly8365.KELLY_TOO_SMALL_8365
    }

    // ── report ──

    fun statusLine8329(nowMs: Long = System.currentTimeMillis()): String {
        val chase = chase8329.entries.sortedBy { it.key }.joinToString(",") { (l, b) ->
            val med = synchronized(b) { CostLedger7962.median7962(b.moves.toList()) }
            "$l: ${b.checked.get()}/${b.consumed.get()}/${if (med.isFinite()) "%+.1f".format(med) else "-"}%"
        }.ifBlank { "-" }
        val promo = promoReasons8329.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val shut = shut8329.entries.sortedBy { it.key }.joinToString(",") { (l, s) ->
            "$l: since=${(nowMs - s.sinceMs) / 60_000L}m closes=${s.closes} mean=${"%+.1f".format(s.meanPct)}% binds=${realisedBinds8329[l]?.get() ?: 0L}"
        }.ifBlank { "-" }
        return "chase8329[$chase] promo8329[$promo] laneShut8329[$shut] " + LaneRealisedProbe8424.statusLine8424(nowMs)
    }

    internal fun resetForTests8329() { shut8329.clear(); reopenedAt8329.clear(); realisedBinds8329.clear(); chase8329.clear(); consumedAt8329.clear(); promoReasons8329.clear(); LaneRealisedProbe8424.resetForTests8424() }
}
