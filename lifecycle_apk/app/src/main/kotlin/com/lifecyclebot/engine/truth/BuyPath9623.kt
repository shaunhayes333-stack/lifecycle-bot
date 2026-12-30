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

    /**
     * V5.0.9906 §R503_A_WATCH_ONLY_COIN_WAITS_FOR_ITS_OWN_TRADES (amends R187) — owner, 31 Dec 05:20 (Brisbane): "it buys and then
     * sells things 30 seconds later a longer probation wait is needed". R187 made the style router's watch-only verdict advisory
     * on an admitted LIVE ticket, so the buy went out at once: 5.0.9902 live, Genie (WATCH_PROBATION, -4.1 % within 35 s), 20267
     * (-6.5 % at 87 s) and PLAY (-2.3 %) were each bought on the verdict and sold within 40 to 140 s. Such a ticket now waits for
     * the coin's own trades from the moment the watch began: it is sent once the coin has traded through [OWN_BARS_9906] of its own
     * 10 s bars since then, the last of them closing at or above the price when the watch began, with more SOL bought than sold
     * across them. A slow coin takes longer, a busy one less: the wait is the coin's own pace, not a clock. Until then the ticket
     * is observed only and the coin's own trades wake its next pass (ChartTurn9727.watchProbation9764). A coin that never shows
     * it is not bought. An un-admitted ticket is observed only as before.
     */
    fun watchReady9906(at: LongArray, px: DoubleArray, sol: DoubleArray, buy: BooleanArray, n: Int, startMs: Long, startPx: Double): Boolean {
        if (!(startPx > 0.0) || startMs <= 0L) return false
        val bars = java.util.TreeMap<Long, Pair<Long, Double>>()
        var bought = 0.0; var sold = 0.0
        for (i in 0 until n) {
            val t = at[i]; val p = px[i]
            if (t < startMs || !p.isFinite() || p <= 0.0) continue
            val b = t / BAR_MS_9906
            val cur = bars[b]
            if (cur == null || t >= cur.first) bars[b] = t to p
            val v = sol[i]
            if (v.isFinite() && v > 0.0) { if (buy[i]) bought += v else sold += v }
        }
        if (bars.size < OWN_BARS_9906) return false
        return bars.lastEntry().value.second >= startPx && bought > sold
    }

    private const val BAR_MS_9906 = 10_000L
    /** Traded bars of the coin's own, as the per-coin exit's first R reads (CoinExit9452 MIN_CLOSES_9452). */
    private const val OWN_BARS_9906 = 3
    private class Watch9906(val startMs: Long, val startPx: Double)
    private val watches9906 = ConcurrentHashMap<String, Watch9906>()
    private val watchWaited9906 = AtomicLong(0); private val watchSent9906 = AtomicLong(0)

    /** Executor.liveBuy, an admitted watch-only ticket: true while it still waits for the coin's own trades. */
    fun watchWaits9906(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (mint.isBlank()) return false
        if (watches9906.size > 2_000) watches9906.entries.removeIf { nowMs - it.value.startMs > WATCH_FORGET_MS_9906 }
        val w = watches9906[mint]?.takeIf { nowMs - it.startMs in 0L..WATCH_FORGET_MS_9906 }
            ?: run {
                // the watch starts at the coin's own last traded price; with none on its tape there is nothing to wait on yet
                val px = TradeTape8100.onTape9737(mint) { q -> q.lastPriceSol() } ?: Double.NaN
                if (!(px > 0.0)) { watchWaited9906.incrementAndGet(); return true }
                Watch9906(nowMs, px).also { watches9906[mint] = it }
            }
        val ready = TradeTape8100.onTape9737(mint) { q ->
            val n = q.size
            val at = LongArray(n); val px = DoubleArray(n); val sol = DoubleArray(n); val buy = BooleanArray(n)
            var m = 0
            for (i in 0 until n) {
                if (q.isPriceOnlyAt(i)) continue
                at[m] = q.atMsAt(i); px[m] = q.priceSolAt(i); sol[m] = q.solAt(i); buy[m] = q.isBuyAt(i); m++
            }
            watchReady9906(at, px, sol, buy, m, w.startMs, w.startPx)
        } ?: false
        if (ready) { watches9906.remove(mint, w); watchSent9906.incrementAndGet(); return false }
        watchWaited9906.incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("WATCH_WAITS_OWN_TRADES_9906") } catch (_: Throwable) {}
        try { ChartTurn9727.watchProbation9764(mint, nowMs) } catch (_: Throwable) {}
        return true
    }
    /** A watch older than the per-coin exit's own memory (360 bars) starts again from the coin's price then. */
    private const val WATCH_FORGET_MS_9906 = 3_600_000L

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

    fun line9623(): String = "buyPath9623[watchOnlySent{${top(watchPassed)}} watchWaits9906{waited=${watchWaited9906.get()} sent=${watchSent9906.get()} watching=${watches9906.size}} costRecordedSent{${top(costRecorded)}} " +
        "recent{${recent.toList().takeLast(8).joinToString(" ; ")}} rule=an admitted LIVE ticket is not re-decided at the send: " +
        "the style router's verdict is advisory and the trip is recorded; the price band, chase cap, slippage, route and wallet still bind]"

    internal fun resetForTest9623() { watchPassed.clear(); costRecorded.clear(); recent.clear() }
}
