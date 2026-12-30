package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9807 §A_RUNNING_COIN_IS_HELD_WHILE_ITS_BUYERS_ARE_THERE (R270) — owner, 28 Dec 2026 23:22: "wins are still way to fucking
 * small" (his bar: 25 % to 200 % a trade after costs). The 10:47 PM report's green-floor sales, coin by coin, from each coin's own
 * trades: CBXQ4kVP sold at x2.42 (+22.1 %) while the hour after it brought 141 SOL of buys against 117 sold, and it went to x4.78;
 * 4wDAvK sold at +20.6 % while the next minute brought 31.8 SOL of buys against 23.6 sold (x1.37 to x1.68); 7zkB5M sold at +13.3 %
 * with 28.8 against 21.2 still to come (x1.54 to x1.80). Cx6gJ9 sold at x2.39 with sellers already ahead (20.5 against 23.4):
 * held by nothing here, it fell to x1.24.
 *
 * When a green exit is due on a LIVE position in profit — the profit-lock floor (LiveProfitLock9499) or the per-coin trail
 * (CoinExit9452) — the sale waits while the coin's own last minute shows buyers arriving ([arriving9807]: more SOL bought than
 * sold, [MIN_SHARE_9807] % of the trades buys, [MIN_BUYERS_9807]+ distinct buyers, a buy in the last 15 s) and the position is
 * above its own last higher low ([higherLow9807]: the low of the last pullback a new high followed). The first mark that shows
 * either break sells. A position at or under its entry is never held. Stops, safety and hand sales are untouched.
 */
object RunnerHold9807 {
    internal const val MIN_SHARE_9807 = 55.0
    internal const val MIN_BUYERS_9807 = 3
    private val held = AtomicLong(0L)
    private val released = AtomicLong(0L)
    private val blind = AtomicLong(0L)

    /** Pure: the position's own last higher low (gross %): the lowest point of the last pullback that a new high followed; 0 with none. */
    internal fun higherLow9807(path: List<Pair<Long, Float>>, at: Long = Long.MAX_VALUE): Double {
        var high = Double.NEGATIVE_INFINITY
        var dip = Double.POSITIVE_INFINITY
        var higherLow = 0.0
        for ((observed, g) in path) {
            if (observed > at) continue
            val v = g.toDouble()
            if (!v.isFinite()) continue
            if (v > high) {
                if (dip.isFinite() && dip < high) higherLow = maxOf(higherLow, dip)
                high = v; dip = Double.POSITIVE_INFINITY
            } else if (v < dip) dip = v
        }
        return higherLow
    }

    /** Pure: the coin's own last minute shows buyers arriving. */
    internal fun arriving9807(netSol60s: Double, buySharePct: Double, distinctBuyers60s: Int, buyTx15s: Int): Boolean =
        netSol60s.isFinite() && netSol60s > 0.0 && buySharePct.isFinite() && buySharePct >= MIN_SHARE_9807 &&
            distinctBuyers60s >= MIN_BUYERS_9807 && buyTx15s >= 1

    /** Pure: does a due green exit wait? In profit, buyers arriving, above the position's own higher low. */
    internal fun holds9807(grossPct: Double, higherLow: Double, arriving: Boolean): Boolean =
        grossPct.isFinite() && grossPct > 0.0 && arriving && grossPct > higherLow

    /**
     * A green exit is due on [positionId] of [mint] at gross [grossPct]: true when it waits on the coin's own buyers.
     * V5.0.9892 (R921) — the coin's own one-minute flow is read as 5.0.9807 read it (BuyerFlow8666.read: every print the
     * coin's flow holds, its SOL bought share, distinct buyers, a buy in 15 s). 9880 read only signed, timed, live-socket
     * prints and asked a second 55 % share of the trade count: CBXQ4kVP's hour after its +22 % sale (141 SOL bought, 117 sold,
     * on to x4.78) is the case this hold exists for, and paper's provider prints carried no such flags, so paper never held.
     * The position's own path is still cut at [nowMs] (9880): no later point moves its higher low.
     */
    fun holds(mint: String, positionId: String, grossPct: Double, nowMs: Long): Boolean {
        if (!grossPct.isFinite() || grossPct <= 0.0) return false
        val v = try { com.lifecyclebot.engine.market.BuyerFlow8666.read(mint, nowMs) } catch (_: Throwable) { null }
        if (v == null) { blind.incrementAndGet(); return false }
        val path = try { PositionExcursion8082.points9441(positionId) } catch (_: Throwable) { emptyList() }
        val hold = holds9807(grossPct, higherLow9807(path, nowMs), arriving9807(v.netSol60s, v.buySharePct, v.distinctBuyers60s, v.buyTx15s))
        (if (hold) held else released).incrementAndGet()
        return hold
    }

    fun line9807(): String = "runnerHold9807[held=${held.get()} sold=${released.get()} noFlow=${blind.get()}]"
}
