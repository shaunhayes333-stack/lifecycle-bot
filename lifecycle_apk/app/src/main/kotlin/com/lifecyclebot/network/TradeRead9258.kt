package com.lifecyclebot.network

import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** V5.0.9258 — the hedged trade read's record (SolanaWallet.tradeRead9258): how long each read took and who answered. */
object TradeRead9258 {
    private val n = AtomicLong(0L)
    private val second = AtomicLong(0L)
    private val fallbacks = AtomicLong(0L)
    private val recent = LongArray(200)
    private val idx = AtomicLong(0L)

    /** Pure: a JSON-RPC reply that answers the read (a result, no error object). */
    fun sound9258(json: JSONObject): Boolean = json.has("result") && !json.has("error")

    fun note9258(ms: Long, endpointIndex: Int, fallback: Boolean) {
        n.incrementAndGet()
        if (fallback) fallbacks.incrementAndGet() else if (endpointIndex > 0) second.incrementAndGet()
        recent[(idx.getAndIncrement() % recent.size).toInt()] = ms
    }

    // V5.0.9604 — the full ladder's own time, each run: how many ran, how many ended without an answer, the last and the longest.
    private var ladderRuns = 0L
    private var ladderThrew = 0L
    private var ladderLastMs = 0L
    private var ladderMaxMs = 0L
    @Synchronized fun noteLadder9604(ms: Long) { ladderRuns++; ladderLastMs = ms.coerceAtLeast(0L); if (ladderLastMs > ladderMaxMs) ladderMaxMs = ladderLastMs }
    @Synchronized fun ladderThrew9604() { ladderThrew++ }
    @Synchronized private fun ladderLine9604(): String = "ladder9604{ran=$ladderRuns unanswered=$ladderThrew last=${ladderLastMs}ms longest=${ladderMaxMs}ms}"

    /** Pure: the [q] quantile of [xs] (0 when empty). */
    internal fun quantile9258(xs: List<Long>, q: Double): Long =
        if (xs.isEmpty()) 0L else xs.sorted()[((xs.size - 1) * q).toInt().coerceIn(0, xs.size - 1)]

    fun statusLine9258(): String {
        val k = minOf(idx.get(), recent.size.toLong()).toInt()
        val xs = (0 until k).map { recent[it] }
        return "tradeRead9258{n=${n.get()} p50=${quantile9258(xs, 0.5)}ms p90=${quantile9258(xs, 0.9)}ms answeredByHedge=${second.get()} " +
            "fullLadder=${fallbacks.get()} ${ladderLine9604()} rule=a live trade's account read asks the first RPC at once and the next after 500 ms (three at most); " +
            "first sound answer wins inside 2.5 s, else the full ladder}"
    }
}
