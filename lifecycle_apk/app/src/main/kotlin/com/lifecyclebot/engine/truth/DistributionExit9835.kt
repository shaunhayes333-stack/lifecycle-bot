package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9835 §SELL_THE_DISTRIBUTION_WINDOW (R291) — owner, 29 Dec 2026 02:44: "fix everything you find along the way"; goal
 * list item 9 (the cheat sheet's tactic 1, which no exit used). After a big run the heaviest window of the coin's life where
 * SOL sold matches SOL bought is the pumpers handing their bags to late buyers. From his 28-29 Dec charts: ORBITCOIN peak x16.9,
 * its 10-20 min bucket 84 SOL bought against 100 sold, x1.48 by 28 min; 2027 peak x9.39, 109 / 111, x0.93; B8yyjbHL x10.4,
 * 109 / 161, x1.07; SPEED x29.5, 8 / 130, x6.22 within 90 s (paper sold it at -78 %); 7wMZFwP3 x17.6, 121 / 126, x3.03.
 *
 * On the coin's own executed trades (TradeTape8100), in 30 s windows: once the coin has run [RUN_X_9835] from its tape low, the
 * first closed window whose volume is the highest the tape holds and whose SOL sold is at least [EVEN_9835] of SOL bought sells
 * half the position ([HALF_9835]); a window where sellers win outright sells all. The rest sells when the next closed window
 * closes below the distribution window's close. Paper and live alike; it is a structural exit no hold keeps (CoinExit9452,
 * LifecycleHold8065 pass it).
 */
object DistributionExit9835 {
    const val PREFIX_9835 = "DISTRIBUTION_SELL_9835"
    internal const val WINDOW_MS_9835 = 30_000L
    internal const val RUN_X_9835 = 3.0
    internal const val EVEN_9835 = 0.90
    internal const val HALF_9835 = 0.5

    /** One closed 30 s window of the coin's executed trades. */
    data class Window9835(val startMs: Long, val buySol: Double, val sellSol: Double, val closePx: Double, val lowPx: Double, val highPx: Double) {
        val volume: Double get() = buySol + sellSol
    }

    private class Seen(val positionId: String, var evaluated: Long = Long.MIN_VALUE, var firedWindow: Long = 0L, var closePx: Double = Double.NaN, var half: Boolean = false, var done: Boolean = false)
    private val seen = ConcurrentHashMap<String, Seen>()
    private val halves = AtomicLong(0)
    private val alls = AtomicLong(0)
    private val rests = AtomicLong(0)

    /** Pure: the closed windows (oldest first) of trades at [at] with sizes [sol], sides [buy] and prices [px], before [nowMs]. */
    fun windows9835(at: LongArray, sol: DoubleArray, buy: BooleanArray, px: DoubleArray, n: Int, nowMs: Long): List<Window9835> {
        val out = ArrayList<Window9835>()
        val open = nowMs / WINDOW_MS_9835
        var key = Long.MIN_VALUE; var b = 0.0; var s = 0.0; var c = Double.NaN; var lo = Double.POSITIVE_INFINITY; var hi = 0.0
        for (i in 0 until n) {
            val k = at[i] / WINDOW_MS_9835
            if (k >= open) break
            if (k != key) {
                if (key != Long.MIN_VALUE) out += Window9835(key * WINDOW_MS_9835, b, s, c, lo, hi)
                key = k; b = 0.0; s = 0.0; c = Double.NaN; lo = Double.POSITIVE_INFINITY; hi = 0.0
            }
            if (sol[i].isFinite() && sol[i] > 0.0) { if (buy[i]) b += sol[i] else s += sol[i] }
            if (px[i].isFinite() && px[i] > 0.0) { c = px[i]; lo = minOf(lo, px[i]); hi = maxOf(hi, px[i]) }
        }
        if (key != Long.MIN_VALUE) out += Window9835(key * WINDOW_MS_9835, b, s, c, lo, hi)
        return out
    }

    /** Pure: is the last of [w] the distribution window? (fraction, why) or null: half when even, all when sellers win. */
    fun distribution9835(w: List<Window9835>): Pair<Double, String>? {
        if (w.size < 2) return null
        val last = w.last()
        if (!(last.volume > 0.0) || !last.closePx.isFinite()) return null
        if (w.dropLast(1).any { it.volume >= last.volume }) return null
        val lowBefore = w.dropLast(1).minOf { it.lowPx }
        val peak = w.maxOf { it.highPx }
        if (!(lowBefore > 0.0) || !lowBefore.isFinite() || peak / lowBefore < RUN_X_9835) return null
        return when {
            last.sellSol > last.buySol -> 1.0 to "ALL_SELLERS_WIN"
            last.sellSol >= EVEN_9835 * last.buySol -> HALF_9835 to "HALF_EVEN"
            else -> null
        }
    }

    /** SpikeCapture7943.rapidMark, every open position, paper and live (~500 ms). */
    fun offer(ts: TokenState, nowMs: Long, sell: (TokenState, Double, String) -> Unit) {
        val pos = ts.position
        if (!pos.isOpen || pos.entryTime <= 0L || pos.positionId.isBlank()) return
        val key = ts.mint
        val st = seen[key]?.takeIf { it.positionId == pos.positionId } ?: Seen(pos.positionId).also {
            if (seen.size > 1_000) seen.clear()
            seen[key] = it
        }
        if (st.done) return
        // once per closed window: the tape is read when a new window has closed, not on every 500 ms mark
        val closed = nowMs / WINDOW_MS_9835
        if (st.evaluated == closed) return
        st.evaluated = closed
        val w = TradeTape8100.onTape9737(ts.mint) { q ->
            val n = q.size
            val at = LongArray(n); val sol = DoubleArray(n); val buy = BooleanArray(n); val px = DoubleArray(n)
            var m = 0
            for (i in 0 until n) {
                if (q.isPriceOnlyAt(i)) continue
                at[m] = q.atMsAt(i); sol[m] = q.solAt(i); buy[m] = q.isBuyAt(i); px[m] = q.priceSolAt(i); m++
            }
            windows9835(at, sol, buy, px, m, nowMs)
        } ?: return
        if (w.isEmpty()) return
        val last = w.last()
        if (st.half) {
            // the rest sells on the first closed window after the distribution window that closes below it
            if (last.startMs > st.firedWindow && last.closePx < st.closePx) {
                st.done = true
                rests.incrementAndGet()
                try { sell(ts, 1.0, "${PREFIX_9835}_REST_BELOW_DISTRIBUTION") } catch (_: Throwable) {}
            }
            return
        }
        if (last.startMs <= st.firedWindow) return
        val (frac, why) = distribution9835(w) ?: return
        st.firedWindow = last.startMs
        st.closePx = last.closePx
        if (frac >= 1.0) { st.done = true; alls.incrementAndGet() } else { st.half = true; halves.incrementAndGet() }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DISTRIBUTION_SELL_9835_$why") } catch (_: Throwable) {}
        try { sell(ts, frac, "${PREFIX_9835}_${why}_B${last.buySol.toInt()}_S${last.sellSol.toInt()}") } catch (_: Throwable) {}
    }

    fun line9835(): String = "distribution9835[half=${halves.get()} all=${alls.get()} rest=${rests.get()} tracked=${seen.size}]"
}
