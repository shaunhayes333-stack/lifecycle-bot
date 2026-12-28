package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9844 §SELL_WHEN_THE_FUEL_FADES (R305) — owner, 29 Dec 2026 03:19: "honestly just build all that in rust bro"; 28 Dec:
 * "smaller losses bigger wins is the obvious target"; "we have to have setup and stage at time of buy, during hold and at time of
 * sell". The lab's first find (lab/LAB_NOTES.md #1): a held coin is sold when its price makes a new high while its buyers arrive
 * at under half the rate of the window before. The rule runs in Rust (native/aate_core/src/fuel.rs, [NativeCore9765.fuelFade]).
 *
 * It reads the coin's own chart exactly as the lab graded it: the 48 h tape folded by RunnerChartStore9521.live9521 into the
 * report's buckets (RunnerChart9521.CHECKPOINTS: 5 s, 15 s, 30 s, 1 m, 2 m, 5 m, 10 m, 20 m, 30 m, 1 h, 2 h, ...). Each bucket's
 * close is read [GRACE_MS_9844] after it ends. From the first bucket after the buy, with the high starting at the close at the
 * buy: the first bucket whose close is a new high, at least [ARM_X_9844] x that close, with 3+ buys and a buy rate under half
 * the previous bucket's, sells the whole position. Paper and live alike; a structural exit no hold keeps (CoinExit9452,
 * LifecycleHold8065 pass it). It adds a sell; it holds no other exit.
 *
 * On his 27-29 Dec reports (RUNNER CHARTS, AATE's own buys) it fired on 15 trades. On every one AATE's own exit had sold first:
 * CASTRO 6FHoeW paper sold 1.04x and 1.05x where the fade fires 5.00x and 4.91x at the 10 m close, BONNIE CBXQ4kVP live 1.25x
 * against 2.46x at the 4 h close, 6SdCKc4H live 0.94x against 2.10x at 12 h, PERC 2egvfkeD live 1.00x against 1.58x at 4 h,
 * ywrgG12D live 1.08x against 1.83x at 5 m; eCash BWJM5M paper sold 1.72x where the fade would sell 1.34x. So on those trades this
 * exit alone changes nothing: it sells only a position the other exits are still holding when the fade fires.
 *
 * The fuel itself is also read per print, in Rust ([NativeCore9765.fuelRead]): the coin's buy branching ratio (how much each
 * buy sets off more buys, a Hawkes moment estimate over 1 s bins) and its buy rate in the last minute against the minute before,
 * at the buy, at each bucket close of the hold and at the sell. Recorded on the sell reason and the report line only: it is not
 * proven second by second, so it decides nothing.
 */
object FuelFade9844 {
    const val PREFIX_9844 = "FUEL_FADE_SELL_9844"
    private const val ARM_X_9844 = 1.3
    internal const val GRACE_MS_9844 = 2_000L
    internal const val FUEL_WINDOW_MS_9844 = 120_000L

    private class Seen(val positionId: String, val entryMs: Long) {
        @Volatile var t0 = 0L
        @Volatile var entrySec = Int.MIN_VALUE
        @Volatile var entryX = Double.NaN
        @Volatile var nextCp = 0
        @Volatile var inflight = false
        @Volatile var pending: String? = null
        @Volatile var done = false
        @Volatile var atBuy = Double.NaN
        @Volatile var lastFuel = Double.NaN
        @Volatile var retryAt = 0L
    }

    private val seen = ConcurrentHashMap<String, Seen>()
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "fuel-fade-9844").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val reads = AtomicLong(); private val fires = AtomicLong(); private val sold = AtomicLong(); private val noChart = AtomicLong()
    private val nativeAbsent = AtomicLong(); private val beforeChart = AtomicLong()

    /** One bucket of the coin's chart as the lab read it: its end second, close multiple (of the first print) and buys. */
    data class Bucket9844(val endSec: Int, val x: Double, val buys: Int)

    /** Pure: the coin's closed buckets at [nowSec] (seconds after its first print), as RunnerChart9521.row prints its path. */
    fun buckets9844(c: RunnerChart9521.Chart, nowSec: Int): List<Bucket9844> {
        val out = ArrayList<Bucket9844>(RunnerChart9521.CHECKPOINTS.size)
        var from = 0
        for (cp in RunnerChart9521.CHECKPOINTS) {
            if (cp > nowSec || from > c.endSec) break
            out += Bucket9844(cp, c.closeAt(cp - 1), c.flow(from, cp).buys)
            from = cp
        }
        return out
    }

    /** Pure: the close the lab measured a buy at: the last bar closed by [entrySec], or the first bar's close before that. */
    fun entryX9844(c: RunnerChart9521.Chart, entrySec: Int): Double =
        c.closeAt(entrySec).takeIf { it.isFinite() && it > 0.0 } ?: c.close.firstOrNull() ?: Double.NaN

    /** The fade on [b] for a buy at [entrySec] at [entryX] (Rust): the firing bucket, or null; null too without the native core. */
    fun fade9844(b: List<Bucket9844>, entrySec: Int, entryX: Double): Bucket9844? {
        if (b.isEmpty() || !NativeCore9765.loaded()) { if (!NativeCore9765.loaded()) nativeAbsent.incrementAndGet(); return null }
        val a = DoubleArray(3 * b.size)
        for (i in b.indices) { a[3 * i] = b[i].endSec.toDouble(); a[3 * i + 1] = b[i].x; a[3 * i + 2] = b[i].buys.toDouble() }
        val k = try { NativeCore9765.fuelFade(a, b.size, entrySec.toDouble(), entryX, ARM_X_9844) } catch (_: Throwable) { -2 }
        return if (k >= 0) b[k] else null
    }

    /** The coin's fuel now from its in-memory tape (Rust): branching ratio, buys a second in the last minute and the minute before; null without a read. */
    private fun fuel9844(mint: String, nowMs: Long): DoubleArray? {
        if (!NativeCore9765.loaded()) return null
        return try {
            TradeTape8100.onTape9737(mint) { q ->
                val n = q.size
                val at = LongArray(n); val fl = ByteArray(n)
                var m = 0
                for (i in 0 until n) {
                    if (q.isPriceOnlyAt(i)) continue
                    at[m] = q.atMsAt(i); fl[m] = if (q.isBuyAt(i)) 1 else 0; m++
                }
                val out = DoubleArray(4)
                if (NativeCore9765.fuelRead(at, fl, m, nowMs, FUEL_WINDOW_MS_9844, IntArray((FUEL_WINDOW_MS_9844 / 1000L).toInt()), out) == 1) out else null
            }
        } catch (_: Throwable) { null }
    }

    private fun f2(v: Double) = if (v.isFinite()) String.format(java.util.Locale.US, "%.2f", v) else "NA"

    /** SpikeCapture7943.rapidMark, every open position, paper and live (~500 ms). */
    fun offer(ts: TokenState, nowMs: Long, sell: (TokenState, Double, String) -> Unit) {
        val pos = ts.position
        if (!pos.isOpen || pos.entryTime <= 0L || pos.positionId.isBlank()) return
        val st = seen[ts.mint]?.takeIf { it.positionId == pos.positionId } ?: Seen(pos.positionId, pos.entryTime).also {
            if (seen.size > 1_000) seen.entries.removeIf { e -> nowMs - e.value.entryMs > 48L * 3_600_000L }
            seen[ts.mint] = it
            it.atBuy = fuel9844(ts.mint, nowMs)?.get(0) ?: Double.NaN
        }
        if (st.done) return
        st.pending?.let { why ->
            st.done = true
            sold.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FUEL_FADE_SELL_9844") } catch (_: Throwable) {}
            try { sell(ts, 1.0, why) } catch (_: Throwable) {}
            return
        }
        if (st.inflight || nowMs < st.retryAt) return
        // read only once a bucket has closed (and once to find the coin's first print)
        val due = st.t0 <= 0L || run {
            val cp = RunnerChart9521.CHECKPOINTS.getOrNull(st.nextCp) ?: return
            nowMs >= st.t0 + cp * 1000L + GRACE_MS_9844
        }
        if (!due) return
        st.inflight = true
        val mint = ts.mint
        try {
            exec.execute {
                try { evaluate(mint, st, System.currentTimeMillis()) } catch (_: Throwable) {} finally { st.inflight = false }
            }
        } catch (_: Throwable) { st.inflight = false }
    }

    private fun evaluate(mint: String, st: Seen, nowMs: Long) {
        reads.incrementAndGet()
        val c = RunnerChartStore9521.live9521(mint, nowMs) ?: run { noChart.incrementAndGet(); st.retryAt = nowMs + 30_000L; return }   // the tape has not written it yet: look again in 30 s
        st.t0 = c.t0
        val nowSec = ((nowMs - GRACE_MS_9844 - c.t0) / 1000L).toInt()
        if (st.entrySec == Int.MIN_VALUE) {
            st.entrySec = ((st.entryMs - c.t0) / 1000L).toInt()
            if (st.entrySec < 0) beforeChart.incrementAndGet()
            st.entryX = entryX9844(c, st.entrySec)
        }
        st.nextCp = RunnerChart9521.CHECKPOINTS.indexOfFirst { it > nowSec }.let { if (it < 0) RunnerChart9521.CHECKPOINTS.size else it }
        if (!st.entryX.isFinite() || st.entryX <= 0.0) return
        val fuel = fuel9844(mint, nowMs)
        st.lastFuel = fuel?.get(0) ?: Double.NaN
        val hit = fade9844(buckets9844(c, nowSec), st.entrySec, st.entryX) ?: return
        fires.incrementAndGet()
        st.pending = "${PREFIX_9844}_${RunnerChart9521.span(hit.endSec)}_X${f2(hit.x / st.entryX)}_B${hit.buys}" +
            "_N${f2(st.atBuy)}TO${f2(st.lastFuel)}_RATE${f2(fuel?.get(1) ?: Double.NaN)}VS${f2(fuel?.get(2) ?: Double.NaN)}"
    }

    fun line9844(): String = "fuelFade9844[reads=${reads.get()} fires=${fires.get()} sold=${sold.get()} tracked=${seen.size} noChart=${noChart.get()} " +
        "boughtBeforeFirstPrint=${beforeChart.get()} nativeAbsent=${nativeAbsent.get()} rule=new high at 1.3x+ entry with buys/s under half the bucket before]"
}
