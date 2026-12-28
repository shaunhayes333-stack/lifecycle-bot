package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONObject

/**
 * V5.0.9521 (rule R146) — one coin's own chart: its price, volume and buy/sell path from the first print this phone
 * witnessed, second by second at the start and coarser as the coin ages.
 *
 * Owner, 14 Dec 2026 23:39 Brisbane, to the offer "save each coin's price, volume and buy/sell path second by second.
 * Today the records keep the path for only 5 of 190 runners, so the bot can't learn the shapes you read by eye":
 * "Start all four".
 *
 * Measured in code at 5.0.9511 before this was written: the tape already stores every witnessed print of every coin for
 * 48 hours (LaunchHour8628, table trade). The path was missing from the records for three reasons, none of them the feed:
 * the text report printed no path, the full export of it was too large to send, and nothing lasted past 48 hours. So this
 * file adds no feed and no call. It is the pure fold of a coin's own stored prints into one compact record, the JSON line
 * that record is saved as, and the report row that prints it. RunnerChartStore9521 does the reading and the keeping.
 *
 * Pure Kotlin, no Android import: the same fold runs on the phone, in the JVM tests and in a replay.
 * Measurement only. Nothing admits, refuses, sizes or exits from a chart.
 *
 * The saved format is described field by field in docs/DATA_MAP.md (5.0.9521).
 */
object RunnerChart9521 {
    const val KIND = "RUNNER_CHART_9521"
    const val VERSION = 1
    /** A record covers the coin's first 24 hours on this phone's tape, the same span the launch tail keeps (LaunchHour8628.TAIL_MS_9241). */
    const val SPAN_SEC = 86_400
    /** A print received within this many ms of its chain time was heard live; later ones are backfill (LaunchHour8628.trade, 5.0.9075). */
    const val LIVE_LAG_MS = 30_000L
    /** The bot cannot buy before it hears a coin; a buy lands some seconds later (R133 decision-to-landing). The run search starts here. */
    const val RUN_AFTER_HEARD_SEC = 5
    const val MAX_BUYERS = 20
    const val MAX_NOTES = 12

    /** Bar width in seconds at [sec] after the first print: 1 s to 5 min, 10 s to 1 h, 60 s to 6 h, 300 s to 24 h. */
    fun barWidth9521(sec: Int): Int = when {
        sec < 300 -> 1
        sec < 3_600 -> 10
        sec < 21_600 -> 60
        else -> 300
    }

    /** The start second of the bar that holds [sec]. */
    fun barStart9521(sec: Int): Int = sec - sec % barWidth9521(sec)

    /** The first buy of one wallet: seconds after the first print, the wallet, its SOL. */
    class Buyer(val sec: Int, val wallet: String, val sol: Double)

    /** One first-hour lane decision on the coin: seconds after the first print, lane, setup, admitted. */
    class Decision(val sec: Int, val lane: String, val setup: String, val admitted: Boolean)

    /** One of the bot's own trades on the coin: seconds after the first print, BUY or SELL, paper or live, SOL, result %. */
    class OwnTrade(val sec: Int, val side: String, val mode: String, val sol: Double, val pnlPct: Double)

    /** What the bot itself knew about the coin, placed on the chart's clock. A time the bot does not have is [NONE]. */
    class Notes(
        val symbol: String = "",
        val why: String = "",
        val heardSec: Int = NONE,
        val decisionSec: Int = NONE,
        val detectedSec: Int = NONE,
        val botPeakPct: Double = Double.NaN,
        val lane: String = "",
        val held: Boolean = false,
        val refused: String = "",
        val decisions: List<Decision> = emptyList(),
        val trades: List<OwnTrade> = emptyList(),
        val creator: String = "",
    )

    const val NONE = Int.MIN_VALUE

    /** Buys, sells, SOL bought and SOL sold in a window of the chart. */
    class Flow(val buys: Int, val sells: Int, val buySol: Double, val sellSol: Double)

    class Chart internal constructor(
        val mint: String,
        /** Chain time (ms, whole second) of the first print; every second below counts from here. */
        val t0: Long,
        /** Witnessed birth (ms) or 0. */
        val born: Long,
        /** Earliest live receipt (ms) of a print of this coin, or 0. */
        val heard: Long,
        /** Price of the first print, SOL per token. Every price in the bars is a multiple of it. */
        val p0: Double,
        val asOf: Long,
        val final: Boolean,
        val sec: IntArray, val dur: IntArray,
        val open: DoubleArray, val high: DoubleArray, val low: DoubleArray, val close: DoubleArray,
        val buys: IntArray, val sells: IntArray, val buySol: DoubleArray, val sellSol: DoubleArray,
        val buyers: List<Buyer>,
        val notes: Notes,
    ) {
        val bars: Int get() = sec.size
        val prints: Int
        val buyCount: Int
        val sellCount: Int
        val buySolTotal: Double
        val sellSolTotal: Double
        /** Highest bar close and when. */
        val peakSec: Int
        val peakX: Double
        /** Highest single print and the bar it was in. */
        val wickSec: Int
        val wickX: Double
        /** Lowest bar close up to the peak. */
        val lowSec: Int
        val lowX: Double
        /** The second the run search starts: [RUN_AFTER_HEARD_SEC] after first heard, or 0 when not heard live. */
        val runFrom: Int
        /** Best low-to-later-high move on bar closes with the low at or after [runFrom]; 0.0 when no bar is that late. */
        val runX: Double
        val runLowSec: Int
        val runLowX: Double
        val runHighSec: Int
        val runHighX: Double
        val endSec: Int
        val endX: Double

        init {
            var nb = 0; var ns = 0; var bs = 0.0; var ss = 0.0
            var pk = -1; var wk = -1
            for (i in sec.indices) {
                nb += buys[i]; ns += sells[i]; bs += buySol[i]; ss += sellSol[i]
                if (pk < 0 || close[i] > close[pk]) pk = i
                if (wk < 0 || high[i] > high[wk]) wk = i
            }
            buyCount = nb; sellCount = ns; prints = nb + ns; buySolTotal = bs; sellSolTotal = ss
            peakSec = if (pk < 0) 0 else sec[pk]; peakX = if (pk < 0) 0.0 else close[pk]
            wickSec = if (wk < 0) 0 else sec[wk]; wickX = if (wk < 0) 0.0 else high[wk]
            var lw = -1
            for (i in 0..pk) if (lw < 0 || close[i] < close[lw]) lw = i
            lowSec = if (lw < 0) 0 else sec[lw]; lowX = if (lw < 0) 0.0 else close[lw]
            runFrom = if (heard > 0L) (((heard - t0) / 1000L).toInt() + RUN_AFTER_HEARD_SEC).coerceAtLeast(0) else 0
            var best = 0.0; var bl = -1; var bh = -1; var curLow = -1
            for (i in sec.indices) {
                if (sec[i] < runFrom) continue
                if (curLow < 0) { curLow = i; if (best == 0.0) { best = 1.0; bl = i; bh = i }; continue }
                val x = close[i] / close[curLow]
                if (x > best) { best = x; bl = curLow; bh = i }
                if (close[i] < close[curLow]) curLow = i
            }
            runX = best
            runLowSec = if (bl < 0) 0 else sec[bl]; runLowX = if (bl < 0) 0.0 else close[bl]
            runHighSec = if (bh < 0) 0 else sec[bh]; runHighX = if (bh < 0) 0.0 else close[bh]
            endSec = if (sec.isEmpty()) 0 else sec[sec.size - 1]
            endX = if (sec.isEmpty()) 0.0 else close[sec.size - 1]
        }

        /** The same chart marked complete: its prints have aged out of the 48 h tape, so it can never be folded again. */
        fun finalised(): Chart = Chart(mint, t0, born, heard, p0, asOf, true, sec, dur, open, high, low, close,
            buys, sells, buySol, sellSol, buyers, notes)

        /** The same chart carrying what the bot knew about the coin. The bars are shared, not copied. */
        fun with(notes: Notes): Chart = Chart(mint, t0, born, heard, p0, asOf, final, sec, dur, open, high, low, close,
            buys, sells, buySol, sellSol, buyers, notes)

        /**
         * The price multiple a reader standing at [atSec] could have seen: the close of the last bar that had fully ended by
         * then. NaN before the first bar ends. A bar still open at [atSec] is not read, so nothing from the future leaks in.
         */
        fun closeAt(atSec: Int): Double {
            var lo = 0; var hi = sec.size - 1; var hit = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (sec[mid] + dur[mid] - 1 <= atSec) { hit = mid; lo = mid + 1 } else hi = mid - 1
            }
            return if (hit < 0) Double.NaN else close[hit]
        }

        /** Buys, sells and SOL each way in bars starting in [fromSec, toSec). */
        fun flow(fromSec: Int, toSec: Int): Flow {
            var nb = 0; var ns = 0; var bs = 0.0; var ss = 0.0
            for (i in sec.indices) {
                if (sec[i] < fromSec) continue
                if (sec[i] >= toSec) break
                nb += buys[i]; ns += sells[i]; bs += buySol[i]; ss += sellSol[i]
            }
            return Flow(nb, ns, bs, ss)
        }
    }

    /**
     * Folds a coin's prints, fed oldest first, into its chart. The first valid print sets the clock and the price unit; a
     * print before it, at or past 24 hours after it, or with no real price is not folded. Streams: nothing is kept per print.
     */
    class Folder(private val mint: String, private val born: Long) {
        private var t0 = 0L
        private var p0 = 0.0
        private var heard = 0L
        private var n = 0
        private var size = 0
        private var sec = IntArray(64); private var dur = IntArray(64)
        private var o = DoubleArray(64); private var h = DoubleArray(64); private var l = DoubleArray(64); private var c = DoubleArray(64)
        private var nb = IntArray(64); private var ns = IntArray(64); private var bs = DoubleArray(64); private var ss = DoubleArray(64)
        private val buyers = LinkedHashMap<String, Buyer>()

        val count: Int get() = n

        fun add(t: Long, price: Double, buy: Boolean, sol: Double, recvMs: Long, wallet: String) {
            if (!price.isFinite() || price <= 0.0 || t <= 0L) return
            if (n == 0) { t0 = t - t % 1000L; p0 = price }
            val off = t - t0
            if (off < 0L || off >= SPAN_SEC * 1000L) return
            val s = (off / 1000L).toInt()
            val start = barStart9521(s)
            val x = price / p0
            if (size == 0 || sec[size - 1] != start) {
                if (size > 0 && start < sec[size - 1]) return   // out of order after sorting by chain time cannot happen; never rewrite a closed bar
                if (size == sec.size) grow()
                sec[size] = start; dur[size] = barWidth9521(s)
                o[size] = x; h[size] = x; l[size] = x; c[size] = x
                nb[size] = 0; ns[size] = 0; bs[size] = 0.0; ss[size] = 0.0
                size++
            }
            val i = size - 1
            if (x > h[i]) h[i] = x
            if (x < l[i]) l[i] = x
            c[i] = x
            val v = if (sol.isFinite() && sol > 0.0) sol else 0.0
            if (buy) { nb[i]++; bs[i] += v } else { ns[i]++; ss[i] += v }
            n++
            if (recvMs > 0L && recvMs - t in 0L..LIVE_LAG_MS && (heard == 0L || recvMs < heard)) heard = recvMs
            if (buy && buyers.size < MAX_BUYERS) {
                val w = wallet.trim()
                if (w.isNotEmpty() && !buyers.containsKey(w)) buyers[w] = Buyer(s, w, v)
            }
        }

        private fun grow() {
            val k = sec.size * 2
            sec = sec.copyOf(k); dur = dur.copyOf(k); o = o.copyOf(k); h = h.copyOf(k); l = l.copyOf(k); c = c.copyOf(k)
            nb = nb.copyOf(k); ns = ns.copyOf(k); bs = bs.copyOf(k); ss = ss.copyOf(k)
        }

        /** The chart so far, or null when no print was folded. Final once the 24 hours are complete at [nowMs]. */
        fun chart(nowMs: Long, notes: Notes = Notes()): Chart? {
            if (n == 0) return null
            return Chart(mint, t0, born, heard, p0, nowMs, nowMs - t0 >= SPAN_SEC * 1000L,
                sec.copyOf(size), dur.copyOf(size), o.copyOf(size), h.copyOf(size), l.copyOf(size), c.copyOf(size),
                nb.copyOf(size), ns.copyOf(size), bs.copyOf(size), ss.copyOf(size), buyers.values.toList(), notes)
        }
    }

    /** One witnessed print: chain time ms, price SOL per token, side, SOL size, when this phone received it, the trader. */
    class Print(val t: Long, val price: Double, val buy: Boolean, val sol: Double, val recvMs: Long = 0L, val wallet: String = "")

    /** Pure: [prints] in any order -> the coin's chart, or null when there is no valid print. */
    fun fold(mint: String, prints: List<Print>, born: Long, nowMs: Long, notes: Notes = Notes()): Chart? {
        val f = Folder(mint, born)
        for (p in prints.sortedBy { it.t }) f.add(p.t, p.price, p.buy, p.sol, p.recvMs, p.wallet)
        return f.chart(nowMs, notes)
    }

    // ── which coins are worth a fold, and when (pure, so the tests can hold it) ──

    /** Fewest prints a coin needs before its own tape can name it a runner or a control (the launch facts' floor, LaunchHour8628 FACT_MIN_PRINTS_9050). */
    const val MIN_PRINTS = 20
    /** Storage sample only: about one coin in this many that did not run is kept as a control to compare runners against. */
    const val CONTROL_ONE_IN = 16

    /**
     * The recorder's cheap running read of one coin as stretches of its tape are read: first print, count, lowest price so far
     * and the largest price-over-earlier-low seen. It only says "fold this coin's chart now"; the fold from the stored prints is the truth.
     */
    class Watch(var t0: Long) {
        var n = 0
        var low = Double.MAX_VALUE
        var run = 1.0
        var last = 0L
        /** Prints counted when this coin was last folded without being kept, and when: the next look waits for half as many again. */
        var foldN = 0
        var foldAt = 0L

        /**
         * [count] prints of one stretch of the tape read as one line: first and last print times and prices, lowest and
         * highest price. The order of the prints inside the stretch is not known, so the run only counts what must have
         * happened in order: the high over a low of an earlier stretch, the high over the stretch's first price, and the
         * stretch's last price over its low.
         */
        fun noteSpan(count: Int, tFirst: Long, tLast: Long, first: Double, last: Double, lo: Double, hi: Double) {
            if (count <= 0 || !lo.isFinite() || !hi.isFinite() || lo <= 0.0 || hi < lo) return
            if (n == 0 || tFirst < t0) t0 = tFirst
            if (tLast > this.last) this.last = tLast
            if (low != Double.MAX_VALUE && hi / low > run) run = hi / low
            if (first.isFinite() && first > 0.0 && hi / first > run) run = hi / first
            if (last.isFinite() && last > 0.0 && last / lo > run) run = last / lo
            if (lo < low) low = lo
            n += count
        }

        /** Starts a new episode at [fromMs]: the next run is measured from fresh lows. */
        fun restart(fromMs: Long) { t0 = fromMs; n = 0; low = Double.MAX_VALUE; run = 1.0; foldN = 0; foldAt = 0L }

        /** True when the coin's own tape shows a run of at least [barX] on enough prints and it has grown since the last unkept fold. */
        fun looksLikeRunner(barX: Double): Boolean = n >= MIN_PRINTS && run >= barX && n >= foldN + foldN / 2
    }

    /** Unbiased by anything the bot thinks of the coin: a hash of the mint picks the controls. */
    fun isControl9521(mint: String): Boolean = (mint.hashCode() and 0x7fffffff) % CONTROL_ONE_IN == 0

    /** How long a provisional chart waits before it is folded again: often while the coin is young, rarely when old. */
    fun refreshEveryMs9521(ageMs: Long): Long = when {
        ageMs < 3_600_000L -> 600_000L
        ageMs < 21_600_000L -> 1_800_000L
        else -> 7_200_000L
    }

    /**
     * Whether a coin that already has a provisional chart is due another fold: always once its 24 hours are complete (that
     * fold is the final one), otherwise after [refreshEveryMs9521] and only when the tape has more prints than the chart holds.
     * [watchN] is -1 when the recorder no longer counts the coin.
     */
    fun refoldDue9521(nowMs: Long, t0: Long, asOf: Long, storedPrints: Int, watchN: Int): Boolean {
        if (nowMs - t0 >= SPAN_SEC * 1000L) return true
        if (nowMs - asOf < refreshEveryMs9521(nowMs - t0)) return false
        return watchN < 0 || watchN > storedPrints
    }

    // ── the saved line ──

    /** A price multiple at 5 significant digits, plain notation. */
    internal fun x5(v: Double): String {
        if (!v.isFinite()) return "0"
        if (v == 0.0) return "0"
        return java.math.BigDecimal(v).round(java.math.MathContext(5)).stripTrailingZeros().toPlainString()
    }

    /** SOL at 4 decimals, trailing zeros dropped. */
    internal fun sol4(v: Double): String {
        if (!v.isFinite() || v == 0.0) return "0"
        val r = Math.round(v * 10_000.0)
        if (r == 0L) return "0"
        val whole = r / 10_000L
        val frac = (r % 10_000L).toInt()
        if (frac == 0) return whole.toString()
        return whole.toString() + "." + frac.toString().padStart(4, '0').trimEnd('0')
    }

    private fun q(s: String): String = JSONObject.quote(s)

    /** The chart as one line of JSON (format v1). */
    fun json(c: Chart): String {
        val n = c.notes
        val sb = StringBuilder(256 + c.bars * 44)
        sb.append("{\"k\":\"").append(KIND).append("\",\"v\":").append(VERSION)
            .append(",\"m\":").append(q(c.mint)).append(",\"sym\":").append(q(n.symbol)).append(",\"why\":").append(q(n.why))
            .append(",\"final\":").append(if (c.final) 1 else 0).append(",\"asOf\":").append(c.asOf)
            .append(",\"t0\":").append(c.t0).append(",\"born\":").append(c.born).append(",\"heard\":").append(c.heard)
            .append(",\"p0\":").append(c.p0)
            .append(",\"n\":").append(c.prints).append(",\"nb\":").append(c.buyCount).append(",\"ns\":").append(c.sellCount)
            .append(",\"bs\":").append(sol4(c.buySolTotal)).append(",\"ss\":").append(sol4(c.sellSolTotal))
            .append(",\"peak\":[").append(c.peakSec).append(',').append(x5(c.peakX)).append(']')
            .append(",\"wick\":[").append(c.wickSec).append(',').append(x5(c.wickX)).append(']')
            .append(",\"low\":[").append(c.lowSec).append(',').append(x5(c.lowX)).append(']')
            .append(",\"run\":[").append(c.runLowSec).append(',').append(x5(c.runLowX)).append(',').append(c.runHighSec).append(',')
            .append(x5(c.runHighX)).append(',').append(x5(c.runX)).append(']')
            .append(",\"runFrom\":").append(c.runFrom)
            .append(",\"end\":[").append(c.endSec).append(',').append(x5(c.endX)).append(']')
        sb.append(",\"marks\":{")
        var first = true
        fun mark(key: String, value: String) { if (!first) sb.append(','); first = false; sb.append('"').append(key).append("\":").append(value) }
        if (n.heardSec != NONE) mark("heard", n.heardSec.toString())
        if (n.decisionSec != NONE) mark("dec", n.decisionSec.toString())
        if (n.detectedSec != NONE) mark("det", n.detectedSec.toString())
        if (n.botPeakPct.isFinite()) mark("botPeakPct", x5(n.botPeakPct))
        if (n.lane.isNotEmpty()) mark("lane", q(n.lane))
        if (n.why.contains("BOT_RUNNER")) mark("held", if (n.held) "1" else "0")
        if (n.refused.isNotEmpty()) mark("refused", q(n.refused))
        sb.append('}')
        sb.append(",\"dec\":[")
        for ((i, d) in n.decisions.withIndex()) {
            if (i > 0) sb.append(',')
            sb.append('[').append(d.sec).append(',').append(q(d.lane)).append(',').append(q(d.setup)).append(',').append(if (d.admitted) 1 else 0).append(']')
        }
        sb.append("],\"tr\":[")
        for ((i, t) in n.trades.withIndex()) {
            if (i > 0) sb.append(',')
            sb.append('[').append(t.sec).append(',').append(q(t.side)).append(',').append(q(t.mode)).append(',').append(sol4(t.sol)).append(',')
                .append(if (t.pnlPct.isFinite()) x5(t.pnlPct) else "0").append(']')
        }
        sb.append("],\"bars\":[")
        for (i in 0 until c.bars) {
            if (i > 0) sb.append(',')
            sb.append('[').append(c.sec[i]).append(',').append(c.dur[i]).append(',').append(x5(c.open[i])).append(',').append(x5(c.high[i])).append(',')
                .append(x5(c.low[i])).append(',').append(x5(c.close[i])).append(',').append(c.buys[i]).append(',').append(c.sells[i]).append(',')
                .append(sol4(c.buySol[i])).append(',').append(sol4(c.sellSol[i])).append(']')
        }
        sb.append("],\"buyers\":[")
        for ((i, b) in c.buyers.withIndex()) {
            if (i > 0) sb.append(',')
            sb.append('[').append(b.sec).append(',').append(q(b.wallet)).append(',').append(sol4(b.sol)).append(']')
        }
        sb.append("],\"creator\":").append(q(n.creator)).append('}')
        return sb.toString()
    }

    /** One saved line back into a chart; null when the line is not a v1 chart record. */
    fun parse(line: String): Chart? = try {
        val o = JSONObject(line)
        if (o.optString("k") != KIND || o.optInt("v") != VERSION) null else {
            val bars = o.optJSONArray("bars") ?: JSONArray()
            val k = bars.length()
            val sec = IntArray(k); val dur = IntArray(k)
            val op = DoubleArray(k); val hi = DoubleArray(k); val lo = DoubleArray(k); val cl = DoubleArray(k)
            val nb = IntArray(k); val ns = IntArray(k); val bs = DoubleArray(k); val ss = DoubleArray(k)
            for (i in 0 until k) {
                val b = bars.getJSONArray(i)
                sec[i] = b.getInt(0); dur[i] = b.getInt(1)
                op[i] = b.getDouble(2); hi[i] = b.getDouble(3); lo[i] = b.getDouble(4); cl[i] = b.getDouble(5)
                nb[i] = b.getInt(6); ns[i] = b.getInt(7); bs[i] = b.getDouble(8); ss[i] = b.getDouble(9)
            }
            val buyers = ArrayList<Buyer>()
            o.optJSONArray("buyers")?.let { a -> for (i in 0 until a.length()) a.getJSONArray(i).let { buyers.add(Buyer(it.getInt(0), it.getString(1), it.getDouble(2))) } }
            val decisions = ArrayList<Decision>()
            o.optJSONArray("dec")?.let { a -> for (i in 0 until a.length()) a.getJSONArray(i).let { decisions.add(Decision(it.getInt(0), it.getString(1), it.getString(2), it.getInt(3) == 1)) } }
            val trades = ArrayList<OwnTrade>()
            o.optJSONArray("tr")?.let { a -> for (i in 0 until a.length()) a.getJSONArray(i).let { trades.add(OwnTrade(it.getInt(0), it.getString(1), it.getString(2), it.getDouble(3), it.getDouble(4))) } }
            val m = o.optJSONObject("marks") ?: JSONObject()
            val notes = Notes(o.optString("sym"), o.optString("why"), m.optInt("heard", NONE), m.optInt("dec", NONE), m.optInt("det", NONE),
                m.optDouble("botPeakPct", Double.NaN), m.optString("lane"), m.optInt("held", 0) == 1, m.optString("refused"),
                decisions, trades, o.optString("creator"))
            Chart(o.getString("m"), o.getLong("t0"), o.optLong("born"), o.optLong("heard"), o.getDouble("p0"), o.optLong("asOf"),
                o.optInt("final") == 1, sec, dur, op, hi, lo, cl, nb, ns, bs, ss, buyers, notes)
        }
    } catch (_: Exception) { null }

    // ── the report row ──

    /** Where the report reads the path: seconds after the first print. */
    internal val CHECKPOINTS = intArrayOf(5, 15, 30, 60, 120, 300, 600, 1_200, 1_800, 3_600, 7_200, 14_400, 28_800, 43_200, 86_400)

    internal fun span(sec: Int): String = when {
        sec < 120 -> "${sec}s"
        sec < 7_200 -> if (sec % 60 == 0) "${sec / 60}m" else "${sec / 60}m${sec % 60}s"
        else -> if (sec % 3_600 == 0) "${sec / 3_600}h" else "${sec / 3_600}h${(sec % 3_600) / 60}m"
    }

    private fun x2(v: Double): String = if (!v.isFinite()) "-" else "x" + String.format(java.util.Locale.US, if (v >= 100.0) "%.0f" else if (v >= 10.0) "%.1f" else "%.2f", v)
    private fun s2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

    private fun state(c: Chart, atSec: Int): String {
        val f = c.flow(0, atSec + 1)
        return x2(c.closeAt(atSec)) + " buys=" + f.buys + " sells=" + f.sells + " buySol=" + s2(f.buySol) + " sellSol=" + s2(f.sellSol)
    }

    /**
     * One coin on one report line: why it was recorded, what the bot knew, the tape's size, the state at first heard and at
     * the first decision, the peak, the best run a buyer could have had after the bot heard it, and the path bucket by bucket.
     */
    fun row(c: Chart): String {
        val n = c.notes
        val sb = StringBuilder(640)
        sb.append("  ").append(c.mint).append(' ').append(n.symbol.ifEmpty { "-" }).append(" why=").append(n.why.ifEmpty { "-" })
            .append(" final=").append(if (c.final) 1 else 0)
        if (n.botPeakPct.isFinite()) sb.append(" botPeak=+").append(String.format(java.util.Locale.US, "%.0f", n.botPeakPct)).append('%')
        if (n.lane.isNotEmpty()) sb.append(" lane=").append(n.lane)
        if (n.why.contains("BOT_RUNNER")) sb.append(" held=").append(if (n.held) 1 else 0)
        if (n.refused.isNotEmpty()) sb.append(" refused=").append(n.refused.take(64))
        sb.append(" | tape prints=").append(c.prints).append(" buys=").append(c.buyCount).append(" sells=").append(c.sellCount)
            .append(" buySol=").append(s2(c.buySolTotal)).append(" sellSol=").append(s2(c.sellSolTotal))
            .append(" t0Ms=").append(c.t0).append(" born=").append(if (c.born > 0L) "+" + ((c.t0 - c.born) / 1000L) + "s before first print" else "UNKNOWN")
        if (n.heardSec != NONE) sb.append(" heard=+").append(n.heardSec).append('s')
        else if (c.heard > 0L) sb.append(" heardLive=+").append((c.heard - c.t0) / 1000L).append('s')
        else sb.append(" heard=NOT_LIVE")
        if (n.decisionSec != NONE) sb.append(" firstDecision=+").append(n.decisionSec).append('s')
        if (n.detectedSec != NONE) sb.append(" detected=+").append(n.detectedSec).append('s')
        if (n.heardSec != NONE && n.heardSec >= 0) sb.append(" | atHeard ").append(state(c, n.heardSec))
        if (n.decisionSec != NONE && n.decisionSec >= 0) sb.append(" | atDecision ").append(state(c, n.decisionSec))
        sb.append(" | peak ").append(x2(c.peakX)).append('@').append(span(c.peakSec)).append(" wick ").append(x2(c.wickX)).append('@').append(span(c.wickSec))
            .append(" lowBeforePeak ").append(x2(c.lowX)).append('@').append(span(c.lowSec))
        if (c.runX > 0.0) sb.append(" | run ").append(x2(c.runX)).append(" from ").append(x2(c.runLowX)).append('@').append(span(c.runLowSec))
            .append(" to ").append(x2(c.runHighX)).append('@').append(span(c.runHighSec)).append(" (low taken from +").append(span(c.runFrom)).append(')')
        else sb.append(" | run NO_BAR_AFTER_+").append(span(c.runFrom))
        // Preserve the historical tape fold. Its first eligible second is rounded
        // down and the tape can be wholly backfilled, including on a named runner.
        val runClock = when {
            c.heard <= 0L -> "NO_LIVE_PRINT"
            c.runX <= 0.0 -> "NO_BAR"
            c.runHighSec <= c.runLowSec -> "NO_RISE"
            c.t0 + c.runLowSec * 1000L < c.heard + RUN_AFTER_HEARD_SEC * 1000L -> "OVERLAPS_5S_BOUNDARY"
            else -> "AFTER_OR_AT_5S"
        }
        sb.append(" runClock=").append(runClock)
        sb.append(" | end ").append(x2(c.endX)).append('@').append(span(c.endSec))
        for (t in n.trades) sb.append(" | own ").append(t.side).append(' ').append(t.mode).append(" +").append(span(t.sec.coerceAtLeast(0)))
            .append(' ').append(x2(c.closeAt(t.sec))).append(' ').append(sol4(t.sol)).append("SOL")
            .append(if (t.side == "SELL" && t.pnlPct.isFinite()) String.format(java.util.Locale.US, " %+.1f%%", t.pnlPct) else "")
        sb.append(" | path")
        var from = 0
        for (cp in CHECKPOINTS) {
            if (from > c.endSec) break
            val f = c.flow(from, cp)
            sb.append(' ').append(span(cp)).append(':').append(x2(c.closeAt(cp - 1))).append(':').append(f.buys).append("b/").append(f.sells).append("s:")
                .append(s2(f.buySol)).append('/').append(s2(f.sellSol))
            from = cp
        }
        return sb.toString()
    }
}
