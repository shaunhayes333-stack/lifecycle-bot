package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9623 (R187) §ASKED_ONCE — owner, 18 Dec 18:45: "it needs a trading pathway clean up. tools much stacked on tokens to
 * get to a buy"; asked which part to rebuild first: "All four in one build"; older tests that pin a veto: "Yes, with a replay".
 *
 * A LIVE coin CandidateAdmission8136 admitted (its proof, [AdmissionEdge8180.Proof8198], rides the sealed ticket) has had
 * safety, its life and chart, its cost and its data asked. After that ticket is sealed the send may still refuse it for what
 * the price did, the route, the slippage cap and the wallet; it no longer re-decides the coin. Two re-asks at the send did:
 *
 *  1. The style router (LiveStylePivotRouter / MoonshotPivotArbiter, V5.0.4151 / 7403) turned admitted tickets into
 *     "observed only". 18 Dec 18:29 (5.0.9621, up 48 min): LIVE_ENTRY_OBSERVED_ONLY 131; MOONSHOT 39 tickets, 1 sent, 35
 *     dropped MOONSHOT_MINT_WATCH_ONLY. The arbiter reads the lane's leaderboard win rate and a score band's loss rate
 *     (pooled records, the owner's "no aggregate data") and re-asks depth >= $5k, buy pressure and launch phase. For an
 *     admitted ticket its verdict is now the router's existing ADVISORY_SHAPE (counted, traced, full size); a coin without
 *     an admission proof is observed only exactly as before.
 *  2. The send's move check refused on cost alone: 2FW6N6 QUALITY x2 and one SHITCOIN coin, "move=0.00% expected=8.28%
 *     cost=14.80%" (EDGE_CONSUMED with no move). For an admitted ticket the send now judges the move ([sendMove9623]): the
 *     chase cap and an exhausted rally refuse; so does a run since the decision that used the whole expected move. The
 *     trip is recorded, never a veto by itself (S11).
 */
object BuyPath9623 {
    private val watchPassed = ConcurrentHashMap<String, AtomicLong>()
    private val costRecorded = ConcurrentHashMap<String, AtomicLong>()
    private val recent = ConcurrentLinkedDeque<String>()
    private const val RECENT_MAX_9623 = 24

    /** Pure: is [proof] a LIVE CandidateAdmission8136 admission (only an ADMIT writes one)? */
    fun admittedLive9623(proof: AdmissionEdge8180.Proof8198?): Boolean = proof != null && proof.mode.equals("LIVE", ignoreCase = true)

    /**
     * Pure: the send's verdict for an admitted LIVE ticket, from the move since its decision ([movePct], %), the chase cap
     * ([capPct], %; not finite = no cap read) and the admitted expected move ([expectedGrossPct], %). No cost term.
     */
    fun sendMove9623(movePct: Double, capPct: Double, expectedGrossPct: Double): String? {
        if (!movePct.isFinite()) return "ECONOMICS_UNAVAILABLE"
        if (movePct > 0.0 && !capPct.isFinite()) return "EXHAUSTED_RALLY"
        if (movePct > capPct) return "OVER_CAP"
        if (movePct > 0.0 && expectedGrossPct.isFinite() && expectedGrossPct - movePct <= 0.0) return "EDGE_CONSUMED"
        return null
    }

    /** Executor.liveBuy: an admitted ticket the style router would have observed only; counted and kept per coin. */
    fun noteWatchOnlyPassed9623(mint: String, symbol: String, lane: String, reasons: List<String>, priceUsd: Double, nowMs: Long = System.currentTimeMillis()) {
        val l = lane.trim().uppercase()
        watchPassed.computeIfAbsent(l) { AtomicLong() }.incrementAndGet()
        remember("WATCH ${mint.take(8)} $symbol $l px=$priceUsd why=${reasons.take(3).joinToString("|").take(120)} at=$nowMs")
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("WATCH_ONLY_ADVISORY_ADMITTED_9623_$l") } catch (_: Throwable) {}
    }

    /** EntryEconomics8329: an admitted ticket the old cost-and-move rule would have refused, sent; counted and kept per coin. */
    fun noteCostRecorded9623(mint: String, lane: String, oldWhy: String, movePct: Double, expectedPct: Double, costPct: Double, nowMs: Long = System.currentTimeMillis()) {
        val l = lane.trim().uppercase()
        costRecorded.computeIfAbsent(l) { AtomicLong() }.incrementAndGet()
        remember("COST ${mint.take(8)} $l old=$oldWhy move=${"%.2f".format(movePct)} expected=${"%.2f".format(expectedPct)} cost=${"%.2f".format(costPct)} at=$nowMs")
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SEND_COST_RECORDED_NOT_VETO_9623_$l") } catch (_: Throwable) {}
    }

    private fun remember(row: String) {
        recent.addLast(row)
        while (recent.size > RECENT_MAX_9623) recent.pollFirst()
    }

    private fun top(m: ConcurrentHashMap<String, AtomicLong>) =
        m.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }

    fun line9623(): String = "buyPath9623[watchOnlySent{${top(watchPassed)}} costRecordedSent{${top(costRecorded)}} " +
        "recent{${recent.toList().takeLast(8).joinToString(" ; ")}} rule=an admitted LIVE ticket is not re-decided at the send: " +
        "the style router's verdict is advisory and the trip is recorded; the price band, chase cap, slippage, route and wallet still bind]"

    internal fun resetForTest9623() { watchPassed.clear(); costRecorded.clear(); recent.clear() }
}
