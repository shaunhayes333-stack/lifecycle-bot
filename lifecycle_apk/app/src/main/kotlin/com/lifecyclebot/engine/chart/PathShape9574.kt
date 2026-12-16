package com.lifecyclebot.engine.chart

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * V5.0.9574 §A_CHART_LIBRARY_READS_A_COIN_FROM_ITS_FIRST_SECONDS — owner, 14 Dec 2026 23:40, on the list of builds that
 * would help the bot find profitable trades: "Start all four"; this is the second: "score each new coin against the shapes
 * of coins that ran, like 6LfDEx and XRPUP, at the moment they were buyable". 23:54, on how it is built: "nithing gets
 * updated in full just passed over".
 *
 * What the chart library did before this build (measured, 5.0.9514 report 14 Dec 23:49): ChartMotif7950 fingerprints 20
 * candles, so a coin has no chart read until it has 21 one-minute candles (21 minutes), or 21 fifteen-second candles
 * (5 minutes, "learning only, never an admit", 7989). The runners in report section 9395 were heard at 2 to 10 seconds old
 * and decided in their first seconds (6LfDEx: heard at 2 s, decided at 7 s). At that age the library returned nothing
 * (ChartReader7950.noteShort7955). Its outcome was also a touch (+2 ATR before -1 ATR within 20 candles) averaged over the
 * 80 nearest windows of any market, with no coin named.
 *
 * So the library gains the read it was missing, in the same package and behind the same objects (ChartLibrary7950 keeps the
 * shelf, ChartReader7950 prints the rows): the shape of a coin's WHOLE path so far, at any age from its first seconds, in
 * the bar grid the runner chart recorder saves (RunnerChart9521 format v1, so a stored runner and a live coin are compared
 * like with like), matched against the same shape of other coins at the same point of their lives, each neighbour a NAMED
 * coin with what that coin's own path did next.
 *
 * Everything here is pure (no Android import): it runs on the phone, in the JVM tests and in a replay.
 *
 * Nothing in this file admits, refuses, sizes or exits a trade. The read is printed, coin by coin, until its forward record
 * is tested and the owner says yes.
 */
object PathShape9574 {
    /** Look-back edges in seconds before "now": a segment is the stretch between two edges, fine near now, coarse far back. */
    internal val EDGES_9574 = intArrayOf(0, 2, 5, 10, 20, 40, 80, 160, 320, 640, 1280, 2560, 5120)
    internal const val SEGS_9574 = 12
    /** Per segment: price move, range walked, buy/sell imbalance by SOL, SOL traded, prints. */
    internal const val PER_SEG_9574 = 5
    /** Path-level: age, price vs first print, vs high so far, vs low so far, time since the high, whole-path imbalance, SOL, prints. */
    internal const val CTX_9574 = 8
    const val DIM_9574 = SEGS_9574 * PER_SEG_9574 + CTX_9574
    /** A value the source does not have (no buy/sell split, or the coin is younger than the segment) is missing, never a made-up number. */
    internal const val MISSING_9574: Byte = Byte.MIN_VALUE
    private const val Q_9574 = 24f

    /**
     * The exits a label is read under: leave when the price falls this share below the best price seen since the buy. None is
     * chosen here: the shelf picks the one its own coins did best under ([Shelf.fit]), so the label follows the coins.
     */
    internal val TRAILS_9574 = doubleArrayOf(0.15, 0.25, 0.35, 0.50, 0.65)

    /**
     * One coin's path in the recorder's grid: bars are sparse (a bar with no print is not written), prices are multiples of
     * the first print. [bornKnown]: the first print is the coin's witnessed birth, so a price multiple is a place on the
     * curve; false for a coin first heard mid-life. [hasSides]: bars carry the buy / sell split and print counts (the
     * bot's own tape does; a provider's minute candles do not: then the whole volume is in [buySol] and split dims are missing).
     */
    class Path(
        val mint: String, val sym: String, val t0Ms: Long, val bornKnown: Boolean, val hasSides: Boolean,
        val sec: IntArray, val dur: IntArray, val o: DoubleArray, val h: DoubleArray, val l: DoubleArray, val c: DoubleArray,
        val buys: IntArray, val sells: IntArray, val buySol: DoubleArray, val sellSol: DoubleArray,
    ) {
        val n: Int get() = sec.size
        val endSec: Int get() = if (n == 0) 0 else sec[n - 1] + dur[n - 1]
        /** Bars wholly finished by [at]: the only ones a read at [at] may see. */
        fun cut(at: Int): Int { var i = 0; while (i < n && sec[i] + dur[i] <= at) i++; return i }
    }

    /** The recorder's bar width at [sec] seconds of a coin's life (RunnerChart9521 format v1). */
    fun barWidth9574(sec: Int): Int = when { sec < 300 -> 1; sec < 3_600 -> 10; sec < 21_600 -> 60; else -> 300 }

    /**
     * Pure: fold one coin's prints ([tMs] ascending, any origin; price SOL per token; buy flag; SOL size) into a [Path] on
     * the recorder's grid. Null with no usable print.
     */
    fun fold9574(mint: String, sym: String, t0Ms: Long, bornKnown: Boolean, tMs: LongArray, p: DoubleArray, buy: BooleanArray?, sol: DoubleArray?, maxSec: Int = 86_400): Path? {
        var first = -1
        for (i in tMs.indices) if (p[i] > 0.0 && p[i].isFinite()) { first = i; break }
        if (first < 0) return null
        val base = tMs[first]; val p0 = p[first]
        // two passes over the prints, so the bars are plain arrays of the exact size: this runs once per stored launch on
        // every replay pass, and boxed lists there would be garbage the phone has to collect
        var n = 0; var prev = -1
        for (i in first until tMs.size) {
            val px = p[i]; if (!(px > 0.0) || !px.isFinite()) continue
            val s = ((tMs[i] - base) / 1000L).toInt(); if (s < 0) continue; if (s >= maxSec) break
            val w = barWidth9574(s); val start = s / w * w
            if (n == 0 || start != prev) { n++; prev = start }
        }
        if (n == 0) return null
        val sec = IntArray(n); val dur = IntArray(n)
        val o = DoubleArray(n); val h = DoubleArray(n); val l = DoubleArray(n); val c = DoubleArray(n)
        val nb = IntArray(n); val ns = IntArray(n); val bs = DoubleArray(n); val ss = DoubleArray(n)
        var cur = -1
        for (i in first until tMs.size) {
            val px = p[i]; if (!(px > 0.0) || !px.isFinite()) continue
            val s = ((tMs[i] - base) / 1000L).toInt(); if (s < 0) continue; if (s >= maxSec) break
            val w = barWidth9574(s); val start = s / w * w
            val x = px / p0
            if (cur < 0 || sec[cur] != start) {
                cur++
                sec[cur] = start; dur[cur] = w; o[cur] = x; h[cur] = x; l[cur] = x; c[cur] = x
            } else {
                if (x > h[cur]) h[cur] = x; if (x < l[cur]) l[cur] = x; c[cur] = x
            }
            val v = if (sol != null && i < sol.size && sol[i].isFinite() && sol[i] > 0.0) sol[i] else 0.0
            if (buy == null || buy[i]) { nb[cur]++; bs[cur] += v } else { ns[cur]++; ss[cur] += v }
        }
        return Path(mint, sym, t0Ms, bornKnown, buy != null, sec, dur, o, h, l, c, nb, ns, bs, ss)
    }

    /**
     * Pure: one line of the recorder's file (RunnerChart9521 format v1: `"bars":[[sec,dur,open,high,low,close,buys,sells,
     * buySol,sellSol],...]`, prices as multiples of the first print) as a [Path]; null when the line is not such a record.
     * Read as text so this file needs no JSON library: only `m`, `sym`, `t0`, `born` and `bars` are taken.
     */
    fun parse9521(line: String): Path? {
        if (!line.contains("\"RUNNER_CHART_9521\"")) return null
        fun str(key: String): String = Regex("\"$key\":\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
        fun num(key: String): Double = Regex("\"$key\":(-?[0-9.eE+-]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val at = line.indexOf("\"bars\":[["); if (at < 0) return null
        val end = line.indexOf("]]", at); if (end < 0) return null
        val rows = line.substring(at + 9, end).split("],[")
        val n = rows.size
        val sec = IntArray(n); val dur = IntArray(n); val o = DoubleArray(n); val h = DoubleArray(n); val l = DoubleArray(n); val c = DoubleArray(n)
        val nb = IntArray(n); val ns = IntArray(n); val bs = DoubleArray(n); val ss = DoubleArray(n)
        var k = 0
        for (r in rows) {
            val f = r.split(','); if (f.size < 10) continue
            val v = DoubleArray(10) { f[it].trim().toDoubleOrNull() ?: Double.NaN }
            if (v.any { !it.isFinite() } || !(v[2] > 0.0) || !(v[4] > 0.0) || !(v[5] > 0.0) || v[1] < 1.0) continue
            sec[k] = v[0].toInt(); dur[k] = v[1].toInt(); o[k] = v[2]; h[k] = max(v[3], max(v[2], v[5])); l[k] = min(v[4], min(v[2], v[5])); c[k] = v[5]
            nb[k] = v[6].toInt(); ns[k] = v[7].toInt(); bs[k] = v[8]; ss[k] = v[9]; k++
        }
        if (k == 0) return null
        // a line written from a provider's minute candles says "sides":0 (no buy / sell split); the recorder's own lines have the split
        return Path(str("m"), str("sym"), num("t0").toLong(), num("born") > 0.0, !line.contains("\"sides\":0"), sec.copyOf(k), dur.copyOf(k), o.copyOf(k), h.copyOf(k), l.copyOf(k),
            c.copyOf(k), nb.copyOf(k), ns.copyOf(k), bs.copyOf(k), ss.copyOf(k))
    }

    /** ln price (multiple of the first print) at second [x], reading only bars below [cut]: inside a bar the price walks open to close, between bars it holds. */
    private fun lnAt(p: Path, cut: Int, x: Double): Double {
        if (cut <= 0) return 0.0
        var lo = 0; var hi = cut - 1
        while (lo < hi) { val mid = (lo + hi + 1) ushr 1; if (p.sec[mid] <= x) lo = mid else hi = mid - 1 }
        if (p.sec[lo] > x) return ln(p.o[0])
        val s = p.sec[lo].toDouble(); val e = s + p.dur[lo]
        if (x >= e) return ln(p.c[lo])
        val a = ln(p.o[lo]); val b = ln(p.c[lo])
        return a + (b - a) * ((x - s) / (e - s))
    }

    /** A value clipped to +/-[lim] and stored as a byte; 5.0 spans +/-120, an imbalance (+/-1) is stored at +/-96. */
    private fun q(x: Double, lim: Double): Byte =
        if (!x.isFinite()) MISSING_9574 else (x.coerceIn(-lim, lim) * (if (lim <= 1.0) 96f else Q_9574)).roundToInt().coerceIn(-127, 127).toByte()

    /**
     * Pure: the shape of [p] as it stood at second [at] of its life (only bars finished by then), or null with fewer than
     * two bars. Scale-free in price (everything is a ratio); time is absolute, because a coin that did in 10 seconds what
     * another did in 10 minutes is not the same coin. A bar wider than a segment gives each segment its share of the bar.
     */
    fun encode9574(p: Path, at: Int): ByteArray? {
        val cut = p.cut(at)
        if (cut < 2 || at <= 0) return null
        val out = ByteArray(DIM_9574)
        val now = lnAt(p, cut, at.toDouble())
        for (j in 0 until SEGS_9574) {
            val b = (at - EDGES_9574[j]).toDouble(); val a = max(0.0, (at - EDGES_9574[j + 1]).toDouble())
            val k = j * PER_SEG_9574
            if (b <= 0.0 || b - a <= 0.0) { for (d in 0 until PER_SEG_9574) out[k + d] = MISSING_9574; continue }
            var walk = 0.0; var bs = 0.0; var ss = 0.0; var cnt = 0.0
            // bars are sorted: start from the first that can reach into [a, b)
            var i: Int
            run { var lo = 0; var hi = cut; while (lo < hi) { val mid = (lo + hi) ushr 1; if (p.sec[mid] + p.dur[mid] <= a) lo = mid + 1 else hi = mid }; i = lo }
            while (i < cut && p.sec[i] < b) {
                val s = p.sec[i].toDouble(); val e = s + p.dur[i]
                val f = ((min(e, b) - max(s, a)) / (e - s)).coerceIn(0.0, 1.0)
                if (f > 0.0) { walk += f * ln(p.h[i] / p.l[i]); bs += f * p.buySol[i]; ss += f * p.sellSol[i]; cnt += f * (p.buys[i] + p.sells[i]) }
                i++
            }
            out[k] = q(lnAt(p, cut, b) - lnAt(p, cut, a), 5.0)
            out[k + 1] = q(walk, 5.0)
            out[k + 2] = if (!p.hasSides) MISSING_9574 else q(if (bs + ss > 0.0) (bs - ss) / (bs + ss) else 0.0, 1.0)
            out[k + 3] = q(ln(1.0 + bs + ss), 5.0)
            out[k + 4] = if (!p.hasSides) MISSING_9574 else q(ln(1.0 + cnt), 5.0)
        }
        var hi = 0.0; var lo = Double.MAX_VALUE; var hiSec = 0; var tb = 0.0; var ts = 0.0; var tn = 0
        for (i in 0 until cut) {
            if (p.h[i] > hi) { hi = p.h[i]; hiSec = p.sec[i] }
            if (p.l[i] < lo) lo = p.l[i]
            tb += p.buySol[i]; ts += p.sellSol[i]; tn += p.buys[i] + p.sells[i]
        }
        val k = SEGS_9574 * PER_SEG_9574
        out[k] = q(ln(1.0 + at) / 2.0, 5.0)
        out[k + 1] = if (p.bornKnown) q(now, 5.0) else MISSING_9574
        out[k + 2] = q(now - ln(hi), 5.0)
        out[k + 3] = q(now - ln(lo), 5.0)
        out[k + 4] = q(ln(1.0 + (at - hiSec).coerceAtLeast(0)) / 2.0, 5.0)
        out[k + 5] = if (!p.hasSides) MISSING_9574 else q(if (tb + ts > 0.0) (tb - ts) / (tb + ts) else 0.0, 1.0)
        out[k + 6] = q(ln(1.0 + tb + ts), 5.0)
        out[k + 7] = if (!p.hasSides) MISSING_9574 else q(ln(1.0 + tn) / 2.0, 5.0)
        return out
    }

    /**
     * What a buy called at second [at] made on the coin's own later path. [bestPct] the most a buyer could have made,
     * [worstPct] the deepest it stood before that best, [heldPct] holding to the end of the record, [netPct] per exit in
     * [TRAILS_9574] after cost. [thin]: the coin's own flow after the buy was under ten times the stake, so the stake could
     * not have been sold into it and no gain is counted.
     */
    class Outcome(val entry: Double, val bestPct: Float, val worstPct: Float, val heldPct: Float, val netPct: FloatArray, val thin: Boolean, val bestSec: Int)

    /**
     * Pure: the outcome of a buy called at [at] that lands [delaySec] later. The fill is the highest price printed while the
     * order was in flight (or the standing price when nothing printed). Each trailing exit is read on bar lows: a bar that
     * opens through the stop fills at its open. [costPct] is the round trip; [stakeSol] the size the label is read at.
     */
    fun outcome9574(p: Path, at: Int, delaySec: Int, costPct: Double, stakeSol: Double): Outcome? {
        val cut = p.cut(at); if (cut < 1) return null
        val landed = at + delaySec
        var entry = p.c[cut - 1]
        var i = cut
        while (i < p.n && p.sec[i] < landed) { if (p.h[i] > entry) entry = p.h[i]; i++ }
        if (!(entry > 0.0)) return null
        val from = i
        var best = entry; var bestSec = landed; var worst = entry; var worstBeforeBest = entry
        for (j in from until p.n) {
            if (p.l[j] < worst) worst = p.l[j]
            if (p.h[j] > best) { best = p.h[j]; bestSec = p.sec[j]; worstBeforeBest = worst }
        }
        val last = if (p.n > from) p.c[p.n - 1] else entry
        var flowAll = 0.0
        for (j in from until p.n) flowAll += p.buySol[j] + p.sellSol[j]
        val nets = FloatArray(TRAILS_9574.size)
        for (t in TRAILS_9574.indices) {
            val give = TRAILS_9574[t]
            var peak = entry; var exit = last; var flow = 0.0
            for (j in from until p.n) {
                val stop = peak * (1.0 - give)
                if (p.l[j] <= stop) { exit = min(stop, p.o[j]); flow += p.buySol[j] + p.sellSol[j]; break }
                if (p.h[j] > peak) peak = p.h[j]
                flow += p.buySol[j] + p.sellSol[j]
            }
            var net = (exit / entry * (1.0 - costPct / 100.0) - 1.0) * 100.0
            if (flow < 10.0 * stakeSol && net > -costPct) net = -costPct
            nets[t] = net.toFloat()
        }
        return Outcome(entry, ((best / entry - 1.0) * 100.0).toFloat(), ((worstBeforeBest / entry - 1.0) * 100.0).toFloat(),
            ((last / entry - 1.0) * 100.0).toFloat(), nets, flowAll < 10.0 * stakeSol, bestSec)
    }

    /**
     * The seconds of a coin's life it is read at: 5, 7, 10, 14, 20 ... (each about 1.4 times the last), snapped to the bar
     * grid, up to [maxSec]. Early and dense where a new coin is decided, sparse later.
     */
    fun anchorSecs9574(maxSec: Int): IntArray {
        val out = ArrayList<Int>(); var x = 5.0
        while (x <= maxSec) {
            val s = x.roundToInt(); val w = barWidth9574(s); val snapped = s / w * w
            if (out.isEmpty() || snapped > out.last()) out.add(snapped)
            x *= 1.41421356
        }
        return out.toIntArray()
    }

    /** Pure: the best low-to-later-high move on bar closes (1.0 when the path never rose): the most a buyer could have made. */
    fun runMultiple9574(p: Path): Double {
        var lo = Double.MAX_VALUE; var best = 1.0
        for (i in 0 until p.n) { if (p.c[i] < lo) lo = p.c[i]; if (lo > 0.0 && p.c[i] / lo > best) best = p.c[i] / lo }
        return best
    }

    /** One neighbour of a read: a named coin at a second of its own life, how far its shape was, and what its path did next. */
    class Neighbour(val mint: String, val sym: String, val atSec: Int, val dist: Float, val bestPct: Float, val worstPct: Float, val netPct: Float, val weight: Float)

    /**
     * A coin's read: its nearest coins by name, and what their own later paths made. [netMean] / [netSe] are over the
     * neighbours under the shelf's exit; [ranShare] the weighted share of neighbours that went on to at least 4 times
     * the price they were read at. No field here is a decision.
     */
    class Read(val atSec: Int, val neighbours: List<Neighbour>, val netMean: Double, val netSe: Double, val ranShare: Double, val distMean: Double, val trail: Double, val coinsSearched: Int)

    /**
     * The shelf: every stored coin's shape at each anchor second of its life, with that coin's own outcome from there.
     * Byte fingerprints, one flat array; a coin is a row range. Built off the hot path (a replay pass), then read.
     */
    class Shelf(private val maxAnchors: Int) {
        private val feats = ByteArray(maxAnchors * DIM_9574)
        private val coinOf = IntArray(maxAnchors)
        private val atSec = IntArray(maxAnchors)
        private val best = FloatArray(maxAnchors); private val worst = FloatArray(maxAnchors)
        private val nets = FloatArray(maxAnchors * TRAILS_9574.size)
        private val mints = ArrayList<String>(); private val syms = ArrayList<String>()
        private val doneMs = ArrayList<Long>(); private val weight = ArrayList<Float>()
        private var size = 0
        private val inv = FloatArray(DIM_9574) { 1f }
        /** Index into [TRAILS_9574] of the exit this shelf's coins did best under. */
        var trail: Int = TRAILS_9574.size / 2; private set
        val anchors: Int get() = size
        val coins: Int get() = mints.size
        fun full(): Boolean = size >= maxAnchors

        /**
         * Add one finished coin. [doneAtMs]: when its record was complete (a read made before that may not use it).
         * [w]: how many coins this one stands for when the shelf keeps only a sample of the plain ones. Returns anchors added.
         */
        fun add(p: Path, doneAtMs: Long, w: Float, maxAnchorSec: Int, delaySec: Int, costPct: Double, stakeSol: Double): Int {
            var added = 0; var lastCut = -1
            val coin = mints.size
            for (at in anchorSecs9574(min(maxAnchorSec, p.endSec))) {
                if (size >= maxAnchors) break
                val cut = p.cut(at); if (cut == lastCut) continue
                val f = encode9574(p, at) ?: continue
                val o = outcome9574(p, at, delaySec, costPct, stakeSol) ?: continue
                lastCut = cut
                System.arraycopy(f, 0, feats, size * DIM_9574, DIM_9574)
                coinOf[size] = coin; atSec[size] = at; best[size] = o.bestPct; worst[size] = o.worstPct
                for (t in TRAILS_9574.indices) nets[size * TRAILS_9574.size + t] = o.netPct[t]
                size++; added++
            }
            if (added > 0) { mints.add(p.mint); syms.add(p.sym); doneMs.add(doneAtMs); weight.add(w) }
            return added
        }

        /**
         * Learn from the shelf's own coins: each dimension's spread (a dimension that barely varies must not be swamped by
         * one that swings), and the exit the coins grew most under (sum of log growth, one vote per anchor, weighted).
         */
        fun fit() {
            for (d in 0 until DIM_9574) {
                var n = 0; var s = 0.0; var s2 = 0.0
                for (i in 0 until size) { val v = feats[i * DIM_9574 + d]; if (v == MISSING_9574) continue; n++; s += v; s2 += v.toDouble() * v }
                val sd = if (n > 1) sqrt(((s2 - s * s / n) / (n - 1)).coerceAtLeast(0.0)) else 0.0
                inv[d] = if (sd > 0.5) (1.0 / sd).toFloat() else 0f
            }
            var bestT = trail; var bestG = Double.NEGATIVE_INFINITY
            for (t in TRAILS_9574.indices) {
                var g = 0.0
                for (i in 0 until size) g += weight[coinOf[i]] * ln((1.0 + nets[i * TRAILS_9574.size + t] / 100.0).coerceAtLeast(0.02))
                if (g > bestG) { bestG = g; bestT = t }
            }
            if (size > 0) trail = bestT
        }

        /**
         * The [k] nearest coins to shape [f] (one anchor per coin: its closest), skipping [skipMint] (a coin is never its own
         * neighbour) and, when [beforeMs] > 0, every coin whose record was not complete by then (a forward read may only
         * use what was known). A dimension missing on one side only counts as a full spread apart; missing on both, nothing.
         */
        fun read(f: ByteArray, at: Int, k: Int, skipMint: String?, beforeMs: Long): Read? {
            if (f.size != DIM_9574) return null
            val nc = mints.size; if (nc == 0 || size == 0) return null
            val bd = FloatArray(nc) { Float.MAX_VALUE }; val ba = IntArray(nc) { -1 }
            var searched = 0
            var prevCoin = -1; var allowed = false
            for (i in 0 until size) {
                val cn = coinOf[i]
                if (cn != prevCoin) {
                    prevCoin = cn
                    allowed = (skipMint == null || mints[cn] != skipMint) && (beforeMs <= 0L || doneMs[cn] <= beforeMs)
                    if (allowed) searched++
                }
                if (!allowed) continue
                val base = i * DIM_9574; var d = 0f; var w = 0f; val lim = bd[cn]
                var j = 0
                while (j < DIM_9574) {
                    val a = f[j]; val b = feats[base + j]; val iv = inv[j]
                    if (iv > 0f) {
                        if (a == MISSING_9574 || b == MISSING_9574) { if (a != b) { d += 1f; w += 1f } }
                        else { val x = (a - b) * iv; d += x * x; w += 1f }
                    }
                    j++
                }
                if (w < 8f) continue
                val dist = d / w
                if (dist < lim) { bd[cn] = dist; ba[cn] = i }
            }
            // k <= 0: the shelf's own rule on the coins this read was allowed to search
            val order = (0 until nc).filter { ba[it] >= 0 }.sortedBy { bd[it] }.take(if (k > 0) k else kFor(searched))
            if (order.isEmpty()) return null
            val nb = ArrayList<Neighbour>(order.size)
            var sw = 0.0; var sn = 0.0; var sr = 0.0; var sd = 0.0
            for (cn in order) {
                val i = ba[cn]; val net = nets[i * TRAILS_9574.size + trail]; val wt = weight[cn]
                nb.add(Neighbour(mints[cn], syms[cn], atSec[i], sqrt(bd[cn]), best[i], worst[i], net, wt))
                sw += wt; sn += wt * net; sd += wt * sqrt(bd[cn]); if (best[i] >= 300f) sr += wt
            }
            val mean = sn / sw
            var v = 0.0
            for (x in nb) v += x.weight * (x.netPct - mean) * (x.netPct - mean)
            val se = if (nb.size > 1) sqrt(v / sw / (nb.size - 1)) else Double.NaN
            return Read(at, nb, mean, se, sr / sw, sd / sw, TRAILS_9574[trail], searched)
        }

        /** How many coins a read looks at: the square root of the coins it may search, never fewer than 5 nor more than 30. */
        fun kFor(coinsAllowed: Int): Int = sqrt(coinsAllowed.toDouble()).roundToInt().coerceIn(5, 30)

        fun bytes(): Long = feats.size.toLong() + maxAnchors * (4L + 4 + 4 + 4 + 4L * TRAILS_9574.size)
    }

    /**
     * Pure: does a read clear the owner's bar (14 Dec 22:25: "the average needs to sit at 25%-200%! no exceptions")? The
     * neighbours' average after costs, less one standard error, at or above [barPct], on at least [minCoins] named coins.
     * Printed beside each row; it starts nothing.
     */
    fun clearsBar9574(r: Read?, barPct: Double = 25.0, minCoins: Int = 8): Boolean =
        r != null && r.neighbours.size >= minCoins && r.netSe.isFinite() && r.netMean - r.netSe >= barPct

    /** One printed row of a read: the three nearest coins by name, then what the neighbours' own paths made. */
    fun row9574(r: Read): String {
        val near = r.neighbours.take(3).joinToString(" ") {
            "${it.sym.ifBlank { it.mint.take(6) }}@${it.atSec}s(d=${"%.2f".format(it.dist)} best=${"%+.0f".format(it.bestPct)}% net=${"%+.0f".format(it.netPct)}%)"
        }
        return "at=${r.atSec}s nearest[$near] coins=${r.neighbours.size}/${r.coinsSearched} ran4x=${"%.0f".format(r.ranShare * 100)}% " +
            "netAfterCost=${"%+.1f".format(r.netMean)}%±${if (r.netSe.isFinite()) "%.1f".format(r.netSe) else "-"} dist=${"%.2f".format(r.distMean)} " +
            "exit=trail${"%.0f".format(r.trail * 100)}% clearsBar=${if (clearsBar9574(r)) "Y" else "N"}"
    }
}
