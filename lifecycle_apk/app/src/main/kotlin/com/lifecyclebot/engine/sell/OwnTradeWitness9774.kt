package com.lifecyclebot.engine.sell

/**
 * V5.0.9774 §A_CRASH_MARK_THE_COINS_OWN_TRADES_DENY — owner standard: "you can't guess here it has to be exact"; exact rows only.
 *
 * Bg91dS (Bg91dSnAKfF2hokTMZrChb5APabrzTmLRGpGeEd1zMP2, MOONSHOT, live, 27 Dec 19:36 phone time) was bought +84 s after its
 * first print at x1.31 of it and sold +6 min later on TICK_CATASTROPHIC_CONFIRMED_-99PCT: a -99 % mark. The sale itself
 * landed at +7.15 % of the cash spent, and the coin's own tape had it near x1.4 then. The tick loop's "confirmed" catastrophe
 * checks that the executable price agrees with the raw tick, and one wrong price identity feeds both; the chain-state mark
 * skipped the provider fan-out (StopFeed8327), so nothing on file disputed it.
 *
 * The coin's own executed trades are a third, independent witness, in its own unit (SOL per token): its trades around the buy
 * against its newest trade. When the newest trade is fresh and the move they show is far above the mark's, the catastrophe
 * mark is contradicted and the sale waits for a mark that agrees (the latch is kept and asked again). No fresh trade, no
 * trade around the buy, or trades that agree with the fall: no dispute, the sale goes as before. A rug that pulls the pool
 * leaves no fresh trade, so it is never disputed. Pure.
 */
object OwnTradeWitness9774 {
    /** The coin's trades this close to the buy set its own entry level. */
    const val ENTRY_SPAN_MS_9774 = 15_000L
    /** The newest trade must be this fresh to speak for the coin now. */
    private const val FRESH_MS_9774 = 10_000L
    /** Only a catastrophe-sized fall (this deep or worse) is checked. */
    const val CATASTROPHE_PCT_9774 = -50.0
    /** The coin's own move must be at least this many points above the mark's to dispute it. */
    private const val GAP_POINTS_9774 = 40.0

    /** One executed trade: price in SOL per token and its own time. */
    data class Trade9774(val atMs: Long, val priceSol: Double)

    /** The coin's own move since its buy (%), or null when its trades cannot say. */
    fun ownMovePct9774(trades: List<Trade9774>, entryMs: Long, nowMs: Long): Double? {
        if (entryMs <= 0L) return null
        val good = trades.filter { it.priceSol.isFinite() && it.priceSol > 0.0 && it.atMs in 1L..nowMs }
        val around = good.filter { kotlin.math.abs(it.atMs - entryMs) <= ENTRY_SPAN_MS_9774 }.map { it.priceSol }.sorted()
        if (around.isEmpty()) return null
        val entryPx = around[around.size / 2]
        val newest = good.maxByOrNull { it.atMs } ?: return null
        if (nowMs - newest.atMs !in 0L..FRESH_MS_9774 || newest.atMs <= entryMs) return null
        return (newest.priceSol / entryPx - 1.0) * 100.0
    }

    /** Pure: does the coin's own trading deny a catastrophe mark of [markPnlPct]? */
    fun disputes9774(markPnlPct: Double, ownMovePct: Double?): Boolean =
        markPnlPct.isFinite() && markPnlPct <= CATASTROPHE_PCT_9774 && ownMovePct != null && ownMovePct.isFinite() &&
            ownMovePct > CATASTROPHE_PCT_9774 && ownMovePct - markPnlPct >= GAP_POINTS_9774
}
