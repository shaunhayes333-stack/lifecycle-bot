package com.lifecyclebot.v3.scoring

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9838 — one coin's own recent chart, built from the trades the bot decoded for that coin (TradeTape8100), for the
 * three V3 layers that read a chart: VolatilityRegimeAI, OrderFlowImbalanceAI and SmartMoneyDivergenceAI.
 *
 * Before: those layers were fed from five places at once, none of them the coin's trades. V3Adapter passed DexScreener
 * snapshot candles with volume split by the hourly buy/sell COUNT ratio; BotService fed analyze() twice more, once with
 * those candles and once with the hourly buy and sell COUNTS as each candle's "volume"; the sizing bridge fed a fourth
 * copy; and VolatilityRegimeAI's score() read recentHighs / recentLows that nothing ever set, so its V3 vote was always
 * "Insufficient data". Every analyze() call also appended its whole input window to the layer's history again, so the
 * history was the same bars repeated as many times as the layer was called, and the cumulative flow delta grew with call
 * count, not with trading.
 *
 * Now: one window per coin of [BARS] completed bars of [BAR_MS] each, aligned to the clock so every read inside the same
 * bar sees the same bars. Each bar holds the coin's own high, low and close (SOL per token) and the SOL bought and sold,
 * plus the SOL of the coin's own large prints (its "whale" prints: at least [WHALE_MIN_SOL] and in the top tenth of this
 * coin's print sizes in the window). A bar with no trade carries the last close and no volume. Bars before the coin's
 * first trade in the window are not made.
 */
internal object CoinTapeWindow9838 {
    const val BAR_MS = 30_000L
    const val BARS = 30
    const val WHALE_MIN_SOL = 0.5
    /** Fewest completed bars with a trade before a window is used. */
    const val MIN_TRADED_BARS = 5

    class Window(
        val endMs: Long,                  // end of the newest completed bar (aligned to BAR_MS)
        val high: DoubleArray, val low: DoubleArray, val close: DoubleArray,
        val buySol: DoubleArray, val sellSol: DoubleArray,
        val whaleBuySol: DoubleArray, val whaleSellSol: DoubleArray,
        val tradedBars: Int, val whaleMinSol: Double,
    ) {
        val size: Int get() = close.size
    }

    /** Pure: [prints] (any order) folded into the window that ends at the last bar boundary at or before [nowMs]; null with fewer than [MIN_TRADED_BARS] traded bars. */
    fun of(prints: List<com.lifecyclebot.engine.truth.TradeTape8100.Print8128>, nowMs: Long): Window? {
        val end = nowMs - Math.floorMod(nowMs, BAR_MS)
        val start = end - BARS * BAR_MS
        val inWin = prints.filter { !it.priceOnly && it.atMs in start until end && it.priceSol.isFinite() && it.priceSol > 0.0 && it.sol.isFinite() && it.sol >= 0.0 }
            .sortedBy { it.atMs }
        if (inWin.isEmpty()) return null
        val sizes = inWin.map { it.sol }.sorted()
        val p90 = sizes[((sizes.size - 1) * 9) / 10]
        val whaleMin = maxOf(WHALE_MIN_SOL, p90)
        val first = ((inWin.first().atMs - start) / BAR_MS).toInt()
        val n = BARS - first
        val h = DoubleArray(n) { Double.NaN }; val l = DoubleArray(n) { Double.NaN }; val c = DoubleArray(n) { Double.NaN }
        val b = DoubleArray(n); val s = DoubleArray(n); val wb = DoubleArray(n); val ws = DoubleArray(n)
        for (p in inWin) {
            val i = ((p.atMs - start) / BAR_MS).toInt() - first
            val px = p.priceSol
            h[i] = if (h[i].isNaN()) px else maxOf(h[i], px)
            l[i] = if (l[i].isNaN()) px else minOf(l[i], px)
            c[i] = px
            if (p.isBuy) { b[i] += p.sol; if (p.sol >= whaleMin) wb[i] += p.sol } else { s[i] += p.sol; if (p.sol >= whaleMin) ws[i] += p.sol }
        }
        var traded = 0
        for (i in 0 until n) {
            if (c[i].isNaN()) { val prev = c[i - 1]; h[i] = prev; l[i] = prev; c[i] = prev } else traded++
        }
        if (traded < MIN_TRADED_BARS) return null
        return Window(end, h, l, c, b, s, wb, ws, traded, whaleMin)
    }

    private class Held(val endMs: Long, val w: Window?)
    private val held = ConcurrentHashMap<String, Held>()
    /** Per-mint residue for MintResidue8309 (MemoryGuard7977). */
    internal fun residueMap8309(): ConcurrentHashMap<String, *> = held

    /** [mint]'s window at [nowMs], built once per bar; null without enough of its own trades. */
    fun read(mint: String, nowMs: Long = System.currentTimeMillis()): Window? {
        if (mint.isBlank()) return null
        val end = nowMs - Math.floorMod(nowMs, BAR_MS)
        held[mint]?.let { if (it.endMs == end) return it.w }
        val w = try {
            of(com.lifecyclebot.engine.truth.TradeTape8100.prints8128(mint, end, BARS * BAR_MS), nowMs)
        } catch (_: Throwable) { null }
        held[mint] = Held(end, w)
        return w
    }

    fun cleanup(nowMs: Long = System.currentTimeMillis()) {
        held.entries.removeIf { nowMs - it.value.endMs > 10 * BAR_MS }
    }
}
