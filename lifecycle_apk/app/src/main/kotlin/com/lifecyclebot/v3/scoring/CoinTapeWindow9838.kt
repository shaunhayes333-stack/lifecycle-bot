package com.lifecyclebot.v3.scoring

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.TradeTape8100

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

    // Scratch is capped at the existing ring's 800 prints. No array references escape to the Window.
    private const val NATIVE_PRINT_CAP_9864 = 800
    // On the host, checked JNI was slower at 32 prints while ordinary JNI won
    // at 128+. Preserve the existing cheap path on small rings.
    private const val NATIVE_MIN_PRINTS_9864 = 128
    private class Scratch9864 {
        val input = LongArray(4 * NATIVE_PRINT_CAP_9864)
        val sizes = DoubleArray(NATIVE_PRINT_CAP_9864)
        val work = DoubleArray(7 * BARS + 2)
    }
    private val scratch9864 = ThreadLocal.withInitial { Scratch9864() }
    private val attempted9864 = AtomicLong()
    private val equivalent9864 = AtomicLong()
    private val disabled9864 = AtomicBoolean(false)
    private val liveNative9864 = AtomicLong()

    // Actual Rust entry point over primitive rows. Negative status is not "missing data"; it
    // means retry the unchanged Kotlin reader. Zero is the oracle's genuine insufficient window.
    private fun packed9864(s: Scratch9864, n: Int, end: Long): NativeWindow9864 {
        if (n !in 0..NATIVE_PRINT_CAP_9864) return NativeWindow9864(false, null)
        val len = NativeCore9765.coinWindow(s.input, n, s.sizes, s.work)
        if (len !in 0..BARS) return NativeWindow9864(false, null)
        if (len == 0) return NativeWindow9864(true, null)
        val w = s.work
        fun col(i: Int) = w.copyOfRange(i * BARS, i * BARS + len)
        return NativeWindow9864(true, Window(end, col(0), col(1), col(2), col(3),
            col(4), col(5), col(6), w[7 * BARS].toInt(), w[7 * BARS + 1]))
    }
    internal data class NativeWindow9864(val valid: Boolean, val window: Window?)

    // Test/host benchmark seam: identical method/serialization. Production takes the
    // primitive ring copy directly, avoiding even the Print8128 list used by this oracle.
    internal fun packedFromPrints9864(prints: List<TradeTape8100.Print8128>, nowMs: Long): NativeWindow9864 {
        val end = nowMs - Math.floorMod(nowMs, BAR_MS)
        val start = end - BARS * BAR_MS
        val s = requireNotNull(scratch9864.get())
        var n = 0
        for (p in prints) {
            if (p.priceOnly || p.atMs !in start until end) continue
            if (n >= NATIVE_PRINT_CAP_9864) return NativeWindow9864(false, null)
            val i = n++ * 4
            s.input[i] = p.atMs - start
            s.input[i + 1] = p.priceSol.toRawBits()
            s.input[i + 2] = p.sol.toRawBits()
            s.input[i + 3] = if (p.isBuy) 1L else 0L
        }
        return packed9864(s, n, end)
    }

    internal fun same9864(a: Window?, b: Window?): Boolean {
        if (a == null || b == null) return a == null && b == null
        return a.endMs == b.endMs && a.tradedBars == b.tradedBars && a.whaleMinSol.toRawBits() == b.whaleMinSol.toRawBits() &&
            a.high.contentEquals(b.high) && a.low.contentEquals(b.low) && a.close.contentEquals(b.close) &&
            a.buySol.contentEquals(b.buySol) && a.sellSol.contentEquals(b.sellSol) &&
            a.whaleBuySol.contentEquals(b.whaleBuySol) && a.whaleSellSol.contentEquals(b.whaleSellSol)
    }

    internal fun line9864(): String = "coinWindow9864{mode=${if (disabled9864.get()) "KOTLIN_AFTER_MISMATCH" else if (equivalent9864.get() < 64L) "PROVING" else "RUST"} checked=${equivalent9864.get()} native=${liveNative9864.get()} attempted=${attempted9864.get()}}"

    private fun build9864(mint: String, end: Long, nowMs: Long): Window? {
        fun kotlin() = of(TradeTape8100.prints8128(mint, end, BARS * BAR_MS), nowMs)
        if (disabled9864.get() || !NativeCore9765.loaded()) return kotlin()
        val attempt = attempted9864.incrementAndGet()
        // Sample a stable tape under a version witness; concurrent new prints must not
        // falsely disable an exact port (and are never used to certify equivalence).
        val check = equivalent9864.get() < 64L || attempt % 64L == 0L
        val before = if (check) TradeTape8100.state9727(mint)?.stamp else null
        val s = requireNotNull(scratch9864.get())
        val v = try { packed9864(s, TradeTape8100.copyCoinWindow9864(mint, end, BARS * BAR_MS, s.input, NATIVE_MIN_PRINTS_9864), end) }
            catch (_: Throwable) { NativeWindow9864(false, null) }
        if (!v.valid) return kotlin()
        if (check) {
            val reference = kotlin()
            val after = TradeTape8100.state9727(mint)?.stamp
            if (before != after) return reference
            if (!same9864(v.window, reference)) disabled9864.set(true)
            else if (reference != null) equivalent9864.incrementAndGet()
            return reference
        }
        if (disabled9864.get()) return kotlin()
        liveNative9864.incrementAndGet()
        return v.window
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
            build9864(mint, end, nowMs)
        } catch (_: Throwable) { null }
        held[mint] = Held(end, w)
        return w
    }

    fun cleanup(nowMs: Long = System.currentTimeMillis()) {
        held.entries.removeIf { nowMs - it.value.endMs > 10 * BAR_MS }
    }
}
