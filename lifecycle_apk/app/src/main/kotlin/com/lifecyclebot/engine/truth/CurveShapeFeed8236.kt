package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector

/**
 * V5.0.8236 §SHAPE_FROM_CURVE_READS — a fresh pump coin's price shape comes from its bonding curve, not from
 * waiting on scanner polls.
 *
 * The setup classifier needs three time-separated price points (shapeObs8084); ts.history only grows one candle per
 * DexScreener poll, and a pre-graduation coin has no provider OHLCV, so MOONSHOT / SHITCOIN / EXPRESS candidates sat in
 * DATA_INCOMPLETE_DEFER (8233: 1,328 FDG deferrals, `shape` the dominant gap). The curve account IS the price: Helius
 * accountSubscribe (CurveTicks7968, free, already wired for HELD curves) delivers the reserves on every trade, and the
 * fan-out's curve RPC read (PUMP_CURVE_RPC) states the same price every hydration.
 *
 * Both are ONE pricing function of one account (8094 withdrew mixed-source ticks; this never mixes): they feed
 * TradeTape8100 as curve price-only prints, where the same minute-bar / 15-second young-shape readers that serve
 * executed prints state run-up / peak / drawdown. Never overrides a provider reading (LanePlaybook7907 fills shape
 * from the tape only when the history cannot state it).
 */
object CurveShapeFeed8236 {
    // V5.0.8252 — 32 -> 48: 5.0.8251 sat at the cap (held=33 subs=33) while 235 evaluated mints had no tape; a curve
    // accountSubscribe streams one small frame per trade of one account (not the mention-filtered log flood of 8094).
    // V5.0.9374 — 48 -> 120: owner, 10 Dec 19:32/19:56: build our own stream and chart every coin the bot watches. A curve
    //    account frame is ~0.45 KB a trade (5.0.9370: CURVE_TICKS 2 MB / 4,582 frames) against 1.4 KB a logs frame (51 % failed)
    //    and ~27 KB a parsed transaction (HELIUS_TAPE_8307 74 MB / 2,739); the day's budget (DataBudget9369) still bounds it.
    private const val MAX_CANDIDATE_SUBS_8236 = 120
    private const val CANDIDATE_MAX_AGE_MS_8236 = 90L * 60_000L

    /**
     * Pure: the curve-tick subscription set — every held curve mint first, then the freshest pump candidates on an
     * active (not graduated) curve the bot is currently watching, newest watchlist entries first, bounded.
     * V5.0.8252 — a candidate whose setup asked for its missing inputs (near a decision) ranks before the merely fresh.
     */
    fun subscriptionSet8236(
        held: Set<String>,
        candidates: Collection<TokenState>,
        nowMs: Long,
        hasCurveKey: (String) -> Boolean,
        graduated: (String) -> Boolean,
        maxCandidates: Int = MAX_CANDIDATE_SUBS_8236,
        nearDecision: (String) -> Boolean = { false },
        runnerWatch: (String) -> Boolean = { false },   // V5.0.9374 — the runner hunter's watched coins first
    ): Set<String> {
        val out = LinkedHashSet<String>(held.filter { it.isNotBlank() })
        val fresh = candidates.asSequence()
            .filter { it.mint.isNotBlank() && it.mint !in out }
            .filter { nowMs - it.addedToWatchlistAt in 0L..CANDIDATE_MAX_AGE_MS_8236 }
            .filter { hasCurveKey(it.mint) && !graduated(it.mint) }
            .sortedWith(compareByDescending<TokenState> { runnerWatch(it.mint) }.thenByDescending { nearDecision(it.mint) }.thenByDescending { it.addedToWatchlistAt })
            .take(maxCandidates)
        for (ts in fresh) out += ts.mint
        return out
    }

    /** Pure (V5.0.8808): the wallet's held mints, then the paper book's open positions (newest first), at most [BOOK_MAX_8808] of those. */
    fun heldWithBook8808(held: Set<String>, book: List<String>): Set<String> {
        val out = LinkedHashSet<String>(held.filter { it.isNotBlank() })
        var added = 0
        for (m in book) { if (added >= BOOK_MAX_8808) break; if (m.isNotBlank() && out.add(m)) added++ }
        return out
    }
    private const val BOOK_MAX_8808 = 40

    /** BotService open-position tick: the live subscription set for CurveTicks7968. */
    fun subscriptionSetNow8236(held: Set<String>, candidates: Collection<TokenState>, nowMs: Long): Set<String> {
        val set = subscriptionSet8236(
            held, candidates, nowMs,
            hasCurveKey = { m -> try { com.lifecyclebot.network.PumpCurveKeys7269.canonicalCurveKey7392(m) != null } catch (_: Throwable) { false } },
            graduated = { m -> try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(m) } catch (_: Throwable) { false } },
            nearDecision = { m -> try { com.lifecyclebot.engine.DataPipeline8191.nearDecision8191(m, nowMs) } catch (_: Throwable) { false } },
            runnerWatch = { m -> try { RunnerHunter9230.watching9374(m, nowMs) } catch (_: Throwable) { false } },
        )
        if (set.size > held.size) try { PipelineHealthCollector.labelInc("CURVE_CANDIDATE_SUBSCRIBED_8236") } catch (_: Throwable) {}
        return set
    }

    /** ParallelMarkFanout7088: one curve RPC read (SOL per token) of an active curve reaches the tape as a curve print. */
    fun onCurveRead8236(mint: String, priceSol: Double, atMs: Long) {
        if (mint.isBlank() || !priceSol.isFinite() || priceSol <= 0.0) return
        try { TradeTape8100.notePrice8169(mint, priceSol, TradeTape8100.SRC_CURVE_8169, atMs) } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("CURVE_READ_TO_TAPE_8236") } catch (_: Throwable) {}
    }
}
