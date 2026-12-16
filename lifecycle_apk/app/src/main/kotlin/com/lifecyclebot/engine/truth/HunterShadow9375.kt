package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9375 §THE_HUNTER_FINISHES_ITS_PAPER_TRADE — owner, 10 Dec 19:56: "the shadow trader actually has to fire into these on the
 * first signal the runner hunter uses as a watch signal. from there it has to learn when the best time to buy and the best time
 * to exit the coin is ... if the shadow trader is holding a fucking banger then the live trader needs a copy trigger"; 20:02: look
 * at the data before building. Measured first (report "Runner hunter and shadow to live", 10 Dec):
 *  - 64 live closes -5.9 % mean; trails armed on 0-3 % peaks sold at a loss (profit exits -1.1 %); coins sold at +9.2 % / +10.7 %
 *    ran to +155 % / +55 % within the hour; buys fill +2.2 % over the decision price, sells -1.9 % under it.
 *  - 2,971 decided coins' first hours: 9.9 % peaked +100 %, 1.6 % +500 %; runners' median dip before the peak 0 %, so a -15 %
 *    stop keeps 88 % of them — the stop is not what loses them.
 *  - The hunter's own fill-delay record: +21.8 % at 10 s, +15.5 % at 20 s, +7.0 % at 30 s, -2.3 % at 70 s.
 *  - RunnerHunter9230.grade9230 already paper-trades every scored moment and keeps only the sums; the bars are dropped.
 *  - MemePaperTrader8544 opens nothing in LIVE; no shadow book listens to the hunter.
 *
 * This is the hunter's shadow book, on the hunter's own 10 s bars (built from tape prints: a true path by construction), graded
 * when the coin's hour ends, before its bars are dropped. Every coin the hunter tracked is shadow-entered at its FIRST closed bar
 * (its first watch, R01's level 0); because a paper position moves no price, every entry arm x exit arm is scored exactly on the
 * same path (full-information replay), at the live trader's measured costs: entry one bar (10 s) after the arm's bar at +2.2 %,
 * exit one bar after the trigger at -1.9 %, and a 1 % venue fee each side (pump.fun's cited fee; not re-checked against the live
 * schedule). Dead and rugged coins stay in at the price their bars reach. Runners stay in every mean; arms are also ranked by
 * median-of-means so one 50x cannot decide alone.
 * The copy record: on the reference arm (first watch, R10 exit) the bar a position first reaches +25 / +50 / +100 / +200 % is
 * a copy moment; a copy bought one bar later at live costs and sold under R10 is graded per threshold x age band. A cell is
 * ARMED only at n >= 60 with mean - 2 SE > 0 (the hunter's own bar). Measurement only: this build changes no trade.
 */
object HunterShadow9375 {
    internal const val BUY_SLIP = 0.022
    internal const val SELL_SLIP = 0.019
    internal const val FEE = 0.01
    private const val RING = 1_000

    /** Entry arms: bar offsets after the first closed bar, then the cap-level crossings, then the pick. */
    internal val ENTRY_NAMES = arrayOf("W+1", "W+2", "W+3", "W+4", "W+7", "L35", "L45", "L60", "L100", "PICK", "RE")   // V5.0.9377 — RE: re-entry
    private val LEVEL_ARM = mapOf(1 to 5, 2 to 6, 3 to 7, 4 to 8)   // THR_SOL_9230 index -> entry arm

    /** Exit arms: stop, trail arm (% peak), give-back fraction, max hold (bars; 0 = to the hour's end). R10 first. */
    internal class Exit(val name: String, val stop: Double, val armPct: Double, val give: Double, val maxBars: Int,
                        /** V5.0.9379 — a ladder exit: [part] sold at +25 %, [moon] held to the hour's end, the rest on a widening trail. */
                        val part: Double = 0.0, val moon: Double = 0.0,
                        /** V5.0.9452 — the live per-coin exit (CoinExit9452): its levels come from the coin's own swings. */
                        val perCoin: Boolean = false)
    internal val EXITS = arrayOf(
        Exit("R10", 0.15, 25.0, 0.15, 0), Exit("A25G25", 0.15, 25.0, 0.25, 0), Exit("A50G30", 0.15, 50.0, 0.30, 0),
        Exit("A100G35", 0.20, 100.0, 0.35, 0), Exit("T10", 0.15, 1e9, 1.0, 60), Exit("T20", 0.15, 1e9, 1.0, 120), Exit("HOLD", 0.15, 1e9, 1.0, 0),
        // V5.0.9379 — owner, 10 Dec 21:44/21:52: "a meme trader capable of taking trades to make 25% wins all the way to 1000x".
        //    Research ("Pump fun coins we ignore"): the 100x+ runners ran over days, so a whole-position trail cannot keep them; the
        //    design a ladder keeps: bank part at +25 %, ride the rest on a give-back that widens with the multiple (30 % of the price
        //    under 2x, 40 % to 10x, 50 % past it), and hold a moonbag. Values to be fitted by this replay, not assumed.
        Exit("LAD45M15", 0.15, 25.0, 0.30, 0, part = 0.45, moon = 0.15), Exit("LAD25M20", 0.15, 25.0, 0.30, 0, part = 0.25, moon = 0.20),
        // V5.0.9381 — the ignored-coin tape (research "Pump fun coins we ignore"): 47 % of the runner decisions were stopped at
        //    -15 % before they touched +25 %, and 64 % traded at or below -15 % on the way; a stop that tight keeps almost none of
        //    them (tape-checked median -7 % against a median peak of +189 %). Wider-stop arms are scored beside it: the same ladder
        //    on a 30 % stop; half at 2x with a quarter trailing and a quarter held, on a 35 % stop; a fixed take-profit at 2x on a
        //    30 % stop (the only exit whose order the research marks could resolve: +79..+88 % kept on 40 runners).
        Exit("LAD45W30", 0.30, 25.0, 0.30, 0, part = 0.45, moon = 0.15), Exit("LAD50X2W35", 0.35, 100.0, 0.30, 0, part = 0.50, moon = 0.25),
        Exit("TP100W30", 0.30, 100.0, 0.0, 0),
        // V5.0.9452 — the live exit since 9452, graded beside R10 on the same coins (appended: earlier arms keep their keys).
        Exit("PC9452", 0.0, 0.0, 0.0, 0, perCoin = true))

    internal val COPY_PCT = doubleArrayOf(25.0, 50.0, 100.0, 200.0)
    internal val AGE_BARS = intArrayOf(12, 30, 90, 360)   // under 2 / 5 / 15 / 60 minutes
    internal val AGE_NAMES = arrayOf("<2m", "<5m", "<15m", "<60m")

    internal class Book { var n = 0; var sum = 0.0; var sq = 0.0; val ring = FloatArray(RING); var r = 0
        @Synchronized fun add(v: Double) { if (!v.isFinite()) return; n++; sum += v; sq += v * v; ring[r % RING] = v.toFloat(); r++ }
        val mean: Double get() = if (n > 0) sum / n else Double.NaN
        val se: Double get() = if (n > 1) kotlin.math.sqrt(((sq - n * mean * mean) / (n - 1)).coerceAtLeast(0.0) / n) else Double.NaN
        @Synchronized fun recent(): DoubleArray = DoubleArray(minOf(r, RING)) { ring[it].toDouble() }
    }
    private val arms = Array(ENTRY_NAMES.size) { Array(EXITS.size) { Book() } }

    // ── V5.0.9383 §THE_SHADOW_BOOK_LEARNS_INSIDE_A_SESSION — owner, 10 Dec 22:06: "everything is meant to be fluid, moving where
    //    its profitable, adjusting and pivoting as needed". The 21:59 report (build 9378, up 25.6 min): graded=0, every book n0.
    //    The hour book grades a coin 61 minutes after its birth from bars held only in memory, and this phone restarts more often
    //    than that (each build install, LOW_MEMORY kills), so it never filled; the sums were also saved only every 25 coins. Now
    //    every tracked coin is also graded at 15 minutes (its first 90 bars; the HOLD / moonbag slice is marked at 15 min) into a
    //    second book of the same arms, saved every 5 coins, and an entry arm with no proven hour cell may be proven from it. ──
    internal const val QUARTER_MS_9383 = 15L * 60_000L
    internal const val QUARTER_BARS_9383 = 90
    private val arms15 = Array(ENTRY_NAMES.size) { Array(EXITS.size) { Book() } }
    private val graded15 = AtomicLong(0L)

    /** RunnerHunter9230.sweep9230: one coin's first 15 minutes, every entry x exit arm, into the 15-minute book. */
    fun grade15m9383(bars: List<DoubleArray>, crossBar: Map<Int, Int>, pickBar: Int?) {
        try {
            val window = RunnerHunter9230.window9470(bars, QUARTER_MS_9383)
            if (window.size < 3 || window.last()[0] * 1000.0 + RunnerHunter9230.BAR_MS_9230 != QUARTER_MS_9383.toDouble()) return
            load9375()
            val r = replay9375(window, crossBar, pickBar)
            for (a in r.indices) for (e in r[a].indices) if (r[a][e].isFinite()) arms15[a][e].add(r[a][e])
            graded15.incrementAndGet()
            persistSoon9375()
        } catch (_: Throwable) {}
    }
    private val copies = Array(COPY_PCT.size) { Array(AGE_NAMES.size) { Book() } }
    private val graded = AtomicLong(0L); private val runners2x = AtomicLong(0L)
    private val peakBarSum = AtomicLong(0L); private val dipBelow15 = AtomicLong(0L)

    /** Pure: the net % of a buy at [buyPx] and a sell at [sellPx] at the live trader's measured costs. */
    internal fun net9375(buyPx: Double, sellPx: Double): Double =
        (sellPx * (1.0 - SELL_SLIP) * (1.0 - FEE) / (buyPx * (1.0 + BUY_SLIP) * (1.0 + FEE)) - 1.0) * 100.0

    /** Pure: the sell price of [x] on [bars] for a position bought at bar [i0]'s close (stop / trail / time, sold one bar late). */
    internal fun exitPx9375(bars: List<DoubleArray>, i0: Int, x: Exit): Double {
        val entry = bars[i0][4]
        var peak = entry
        val deadline = bars[i0][0] + x.maxBars * 10.0
        val last = if (x.maxBars > 0) bars.indexOfLast { it[0] <= deadline } else bars.lastIndex
        for (j in i0 + 1..last) {
            val b = bars[j]
            var trig = b[3] <= entry * (1.0 - x.stop)
            if (!trig) { peak = maxOf(peak, b[2]); trig = (peak / entry - 1.0) * 100.0 >= x.armPct && b[3] <= peak * (1.0 - x.give) }
            if (trig) return bars.getOrNull(j + 1)?.takeIf { it[0] == b[0] + 10.0 }?.get(4) ?: Double.NaN
        }
        if (x.maxBars > 0 && bars[last][0] < deadline && last < bars.lastIndex) return Double.NaN
        return bars[last][4]
    }

    /**
     * Pure (V5.0.9452): the net % of the live per-coin exit (CoinExit9452) on [bars] bought at bar [i0]'s close. The coin's
     * gross at each 10 s close is the mark; R, the stop, the 2R half and the trail are CoinExit9452.decide9452's, each
     * slice sold at the next bar's close at live costs. Unsold slices are marked at the last bar.
     */
    internal fun perCoinNet9452(bars: List<DoubleArray>, i0: Int): Double {
        val entry = bars[i0][4]
        if (!(entry > 0.0)) return Double.NaN
        fun next(j: Int) = bars[minOf(j + 1, bars.size - 1)][4]
        val closes = ArrayList<Double>()
        var peak = 0.0; var r = com.lifecyclebot.engine.CoinExit9452.R_DEFAULT_PCT_9452
        var takePx = Double.NaN
        for (j in i0 + 1 until bars.size) {
            val g = (bars[j][4] / entry - 1.0) * 100.0
            val taken = !takePx.isNaN()
            if (!taken) r = com.lifecyclebot.engine.CoinExit9452.risk9452(com.lifecyclebot.engine.CoinExit9452.medianSwing9452(closes))
            peak = maxOf(peak, g)
            val why = com.lifecyclebot.engine.CoinExit9452.decide9452(g, peak, r, taken)
            closes += g
            if (why == null) continue
            if (why.second < 1.0) { takePx = next(j); continue }
            val f = com.lifecyclebot.engine.CoinExit9452.TAKE_FRAC_9452
            return if (taken) f * net9375(entry, takePx) + (1.0 - f) * net9375(entry, next(j)) else net9375(entry, next(j))
        }
        val last = bars.last()[4]
        val f = com.lifecyclebot.engine.CoinExit9452.TAKE_FRAC_9452
        return if (takePx.isNaN()) net9375(entry, last) else f * net9375(entry, takePx) + (1.0 - f) * net9375(entry, last)
    }

    /** Pure (V5.0.9379): the widening give-back of a ladder's trailing slice at a [peakMult] (peak over entry). */
    internal fun ladderGive9379(peakMult: Double): Double = if (peakMult < 2.0) 0.30 else if (peakMult < 10.0) 0.40 else 0.50

    /**
     * Pure (V5.0.9379): the net % of a ladder exit [x] on [bars] bought at bar [i0]'s close, every slice at live costs and sold one
     * bar after its trigger: before +25 % the whole position stops at [Exit.stop]; at +25 % [Exit.part] is sold; the trailing slice
     * (1 - part - moon) gives back [ladderGive9379] of its peak price; the moonbag [Exit.moon] is held to the last bar.
     */
    internal fun ladderNet9379(bars: List<DoubleArray>, i0: Int, x: Exit): Double {
        val entry = bars[i0][4]
        fun next(j: Int) = bars[minOf(j + 1, bars.size - 1)][4]
        var partPx = Double.NaN; var trailPx = Double.NaN; var peak = entry
        for (j in i0 + 1 until bars.size) {
            val b = bars[j]
            if (partPx.isNaN()) {
                if (b[3] <= entry * (1.0 - x.stop)) { val px = next(j); return net9375(entry, px) }
                if ((b[2] / entry - 1.0) * 100.0 >= x.armPct) partPx = next(j)
            }
            peak = maxOf(peak, b[2])
            if (!partPx.isNaN() && trailPx.isNaN() && b[3] <= peak * (1.0 - ladderGive9379(peak / entry))) trailPx = next(j)
            if (!trailPx.isNaN()) break
        }
        val last = bars.last()[4]
        if (partPx.isNaN()) return net9375(entry, last)
        val rest = 1.0 - x.part - x.moon
        return x.part * net9375(entry, partPx) + rest * net9375(entry, if (trailPx.isNaN()) last else trailPx) + x.moon * net9375(entry, last)
    }

    /** Pure: one coin's arm outcomes ([entry arm][exit arm], NaN where the arm never fired) from its bars, crossings and pick bar. */
    internal fun replay9375(bars: List<DoubleArray>, crossBar: Map<Int, Int>, pickBar: Int?): Array<DoubleArray> {
        val out = Array(ENTRY_NAMES.size) { DoubleArray(EXITS.size) { Double.NaN } }
        fun entryBar(arm: Int): Int? = when (arm) {
            0 -> 1; 1 -> 2; 2 -> 3; 3 -> 4; 4 -> 7
            in 5..8 -> crossBar[LEVEL_ARM.entries.first { it.value == arm }.key]?.plus(1)
            9 -> pickBar?.plus(1)
            else -> reEntryBar9377(bars)
        }
        for (a in ENTRY_NAMES.indices) {
            val i0 = entryBar(a) ?: continue
            if (i0 >= bars.size - 1) continue
            val buy = bars[i0][4]
            if (!(buy > 0.0)) continue
            for (e in EXITS.indices) out[a][e] = if (EXITS[e].perCoin) perCoinNet9452(bars, i0)
                else if (EXITS[e].part > 0.0) ladderNet9379(bars, i0, EXITS[e]) else net9375(buy, exitPx9375(bars, i0, EXITS[e]))
        }
        return out
    }

    /**
     * Pure (V5.0.9377): the re-entry bar — after the reference position (bar 1, R10) is sold, the first bar whose close makes a
     * new high over everything before the exit; bought one bar later. Null when it never re-takes its high.
     */
    internal fun reEntryBar9377(bars: List<DoubleArray>): Int? {
        if (bars.size < 4) return null
        val ref = bars[1][4]; if (!(ref > 0.0)) return null
        var peak = ref; var exit = -1
        for (j in 2 until bars.size) {
            val b = bars[j]
            if (b[3] <= ref * (1.0 - EXITS[0].stop)) { exit = j; break }
            peak = maxOf(peak, b[2])
            if ((peak / ref - 1.0) * 100.0 >= EXITS[0].armPct && b[3] <= peak * (1.0 - EXITS[0].give)) { exit = j; break }
        }
        if (exit < 0) return null
        for (j in exit + 2 until bars.size) if (bars[j][4] > peak) return j + 1
        return null
    }

    /** Use the signal candle's close age, never its index in a sparse list. */
    internal fun copyAge9470(bar: DoubleArray): Int =
        AGE_BARS.indexOfFirst { bar[0] + 10.0 < it * 10.0 }.let { if (it < 0) AGE_BARS.lastIndex else it }

    /** Same first-cross path in replay and live. The reference cannot invite a copy after its exit.
     * A high without a confirming close does not justify buying into a retracement. */
    private inline fun copySignals9470(bars: List<DoubleArray>, signal: (Int, Int) -> Unit) {
        if (bars.size < 3) return
        val ref = bars[1][4]
        if (!ref.isFinite() || ref <= 0.0) return
        var peak = ref
        var fired = 0
        for (j in 2 until bars.size) {
            val b = bars[j]
            if (b[3] <= ref * (1.0 - EXITS[0].stop)) return
            peak = maxOf(peak, b[2])
            if (peak >= ref * (1.0 + EXITS[0].armPct / 100.0) && b[3] <= peak * (1.0 - EXITS[0].give)) return
            for (k in COPY_PCT.indices) {
                val bit = 1 shl k
                if (fired and bit == 0 && b[4] >= ref * (1.0 + COPY_PCT[k] / 100.0)) {
                    fired = fired or bit
                    signal(j, k)
                }
            }
        }
    }

    internal fun freshCopy9470(bars: List<DoubleArray>, prior: Int): Int {
        var chosen = -1
        copySignals9470(bars) { j, k -> if (j == bars.lastIndex && prior and (1 shl k) == 0) chosen = k }
        return chosen
    }

    internal fun copies9375(bars: List<DoubleArray>): Array<Pair<Int, Double>?> {
        val res = arrayOfNulls<Pair<Int, Double>>(COPY_PCT.size)
        copySignals9470(bars) { j, k ->
            val i0 = j + 1
            if (i0 < bars.lastIndex && bars[i0][0] == bars[j][0] + 10.0) {
                val net = net9375(bars[i0][4], exitPx9375(bars, i0, EXITS[0]))
                if (net.isFinite()) res[k] = copyAge9470(bars[j]) to net
            }
        }
        return res
    }

    /** RunnerHunter9230.grade9230: one SOL-quoted coin's hour, before its bars are dropped. Never throws. */
    fun grade9375(bars: List<DoubleArray>, crossBar: Map<Int, Int>, pickBar: Int?, mint: String = "") {
        try {
            if (bars.size < 3) return
            val r = replay9375(bars, crossBar, pickBar)
            // V5.0.9377 — what each refusal cost: the first live refusal of this coin, charged with its reference outcome
            refusalOf9377.remove(mint)?.let { why -> if (r[0][0].isFinite()) (refusalBooks[why] ?: if (refusalBooks.size < 48)
                refusalBooks.computeIfAbsent(why) { Book() } else null)?.add(r[0][0]) }
            for (a in r.indices) for (e in r[a].indices) if (r[a][e].isFinite()) arms[a][e].add(r[a][e])
            val c = copies9375(bars)
            for (k in c.indices) c[k]?.let { (age, net) -> copies[k][age].add(net) }
            graded.incrementAndGet()
            val first = bars[1][4]
            if (first > 0.0) {
                var pk = first; var pkBar = 1; var dipMin = first
                for (j in 2 until bars.size) { if (bars[j][2] > pk) { pk = bars[j][2]; pkBar = j } }
                for (j in 2..pkBar) dipMin = minOf(dipMin, bars[j][3])
                if (pk / first >= 2.0) {
                    runners2x.incrementAndGet(); peakBarSum.addAndGet(pkBar.toLong())
                    if (dipMin <= first * 0.85) dipBelow15.incrementAndGet()
                }
            }
        } catch (_: Throwable) {}
    }

    // ── V5.0.9377 — the proofs live reads, the refusals' bill, the shadow fires ──
    /** A proven cell: its name and record (n, mean, SE, share of outcomes at +100 % or more). */
    class Proof(val cell: String, val n: Int, val mean: Double, val se: Double, val runRate: Double)

    /** Pure: a book proves when armed on its whole record AND its recent ring is not losing by two SE (the regime check). */
    internal fun proves9377(n: Int, mean: Double, se: Double, recent: DoubleArray): Boolean {
        if (!armed9375(n, mean, se)) return false
        // V5.0.9570 R55 amended (owner 14 Dec: "the average needs to sit at 25%-200%! no exceptions"; 13:12 "any locked rules
        //   that no longer make sense modify"): a cell fires live only when its average per trade after live costs is at least
        //   the owner's 25 % floor. The armed W+1 cells averaged +3.1 % to +5.9 % in the 22:01 report and could fire live.
        if (!(mean >= LIVE_FIRE_MIN_AVG_PCT_9570)) return false
        if (recent.size < 60) return true
        val m = recent.average(); val s = kotlin.math.sqrt(recent.sumOf { (it - m) * (it - m) } / (recent.size - 1) / recent.size)
        return !(m + 2.0 * s < 0.0)
    }
    private fun proofOf(cell: String, b: Book): Proof? {
        val rec = b.recent()
        if (!proves9377(b.n, b.mean, b.se, rec)) return null
        return Proof(cell, b.n, b.mean, b.se, if (rec.isEmpty()) 0.0 else rec.count { it >= 100.0 }.toDouble() / rec.size)
    }

    /** The best proven exit for entry arm [arm] (by mean - 2 SE), or null. */
    fun provenEntry9377(arm: Int): Proof? {
        load9375()
        if (arm !in arms.indices) return null
        return arms[arm].indices.mapNotNull { e -> proofOf("${ENTRY_NAMES[arm]}/${EXITS[e].name}", arms[arm][e]) }
            .maxByOrNull { it.mean - 2.0 * it.se }
            ?: arms15[arm].indices.mapNotNull { e -> proofOf("${ENTRY_NAMES[arm]}/${EXITS[e].name}@15m", arms15[arm][e]) }   // V5.0.9383
                .maxByOrNull { it.mean - 2.0 * it.se }
    }

    /** The copy cell [k] x [age], when proven. */
    fun provenCopy9377(k: Int, age: Int): Proof? {
        load9375()
        if (k !in copies.indices || age !in AGE_NAMES.indices) return null
        return proofOf("COPY+${COPY_PCT[k].toInt()}${AGE_NAMES[age]}", copies[k][age])
    }

    private val refusalOf9377 = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val refusalBooks = java.util.concurrent.ConcurrentHashMap<String, Book>()
    /** RunnerHunter9230.onDecision: the first live refusal of a tracked coin (its outcome is booked under it at grading). */
    fun noteRefusal9377(mint: String, reason: String) {
        if (mint.isBlank() || reason.isBlank()) return
        if (refusalOf9377.size > 5_000) refusalOf9377.clear()
        refusalOf9377.putIfAbsent(mint, reason.removePrefix("CANDIDATE_ADMISSION_8136_").substringBefore(':').take(40))
    }

    private val fired9377 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    fun noteFire9377(cell: String) { if (fired9377.size < 64 || fired9377.containsKey(cell)) fired9377.computeIfAbsent(cell) { AtomicLong() }.incrementAndGet() }

    /** Pure: median of [k] group means of [v] (heavy-tail-robust; every value counted, none trimmed). */
    internal fun medianOfMeans(v: DoubleArray, k: Int = 8): Double {
        if (v.isEmpty()) return Double.NaN
        val g = minOf(k, v.size)
        val means = DoubleArray(g) { i -> var s = 0.0; var n = 0; var j = i; while (j < v.size) { s += v[j]; n++; j += g }; s / n }
        means.sort(); return if (g % 2 == 1) means[g / 2] else (means[g / 2 - 1] + means[g / 2]) / 2.0
    }

    // ── V5.0.9451 §WINS_TWICE_THE_LOSSES — owner, 12 Dec: "it needs wins to be double the size of loses"; "go fix it". The 11-12 Dec
    //    live journal: bot-exit wins averaged +7.0 % against losses of -12.0 % (payoff 0.58); 21 of 37 positions never rose past +3 %.
    //    The books carried each arm's mean only, so no arm could be tested against the owner's 2:1. Each arm's recent ring now gives
    //    its average win, average loss and their ratio, on the same full-path replay at live costs. Measurement only. ──
    internal const val PAYOFF_TARGET_9451 = 2.0
    internal const val PAYOFF_MIN_N_9451 = 60

    /** Pure (V5.0.9451): [n, wins, average win %, average loss % (negative), payoff = avg win / |avg loss|] of [v]; a close at 0 or below is a loss. */
    internal fun payoff9451(v: DoubleArray): DoubleArray {
        var w = 0; var sw = 0.0; var l = 0; var sl = 0.0
        for (x in v) { if (!x.isFinite()) continue; if (x > 0.0) { w++; sw += x } else { l++; sl += x } }
        val aw = if (w > 0) sw / w else Double.NaN
        val al = if (l > 0) sl / l else Double.NaN
        val ratio = if (w > 0 && l > 0 && al < 0.0) aw / -al else if (w > 0 && l == 0) Double.POSITIVE_INFINITY else Double.NaN
        return doubleArrayOf((w + l).toDouble(), w.toDouble(), aw, al, ratio)
    }

    /** Pure (V5.0.9451): an arm meets the owner's target — [PAYOFF_MIN_N_9451]+ closes, payoff >= 2 and a positive mean. */
    internal fun meetsTarget9451(p: DoubleArray, mean: Double): Boolean =
        p[0] >= PAYOFF_MIN_N_9451 && p[4] >= PAYOFF_TARGET_9451 && mean.isFinite() && mean > 0.0

    /** Pure: the hunter's own arming bar — n >= 60 and mean - 2 SE > 0. */
    /** V5.0.9570 R55: the owner's floor on a live-firing cell's average per trade after live costs (25 % to 200 %). */
    internal const val LIVE_FIRE_MIN_AVG_PCT_9570 = 25.0
    internal fun armed9375(n: Int, mean: Double, se: Double): Boolean = n >= 60 && mean.isFinite() && se.isFinite() && mean - 2.0 * se > 0.0

    // ── persistence: the books' sums survive a restart (the rings refill from new coins) ──
    private val sinceSave = AtomicLong(0L)
    @Volatile private var loaded = false
    private fun prefs() = try { com.lifecyclebot.AATEApp.appContextOrNull()?.getSharedPreferences("hunter_shadow_9375", 0) } catch (_: Throwable) { null }
    private fun encode(b: Book) = "${b.n},${b.sum},${b.sq}"
    private fun decodeInto(b: Book, s: String?) { val p = s?.split(',') ?: return; if (p.size != 3) return
        synchronized(b) { b.n += p[0].toIntOrNull() ?: 0; b.sum += p[1].toDoubleOrNull() ?: 0.0; b.sq += p[2].toDoubleOrNull() ?: 0.0 } }

    /** Restores the saved sums once. */
    private fun load9375() {
        if (loaded) return
        loaded = true
        val p = prefs() ?: return
        for (a in arms.indices) for (e in arms[a].indices) decodeInto(arms[a][e], p.getString("a$a.$e", null))
        for (k in copies.indices) for (g in copies[k].indices) decodeInto(copies[k][g], p.getString("c9470.$k.$g", null))
        for (a in arms15.indices) for (e in arms15[a].indices) decodeInto(arms15[a][e], p.getString("q9470.$a.$e", null))   // V5.0.9383
        graded.addAndGet(p.getLong("graded", 0L))
        graded15.addAndGet(p.getLong("graded15_9470", 0L))
    }

    internal const val SAVE_EVERY_9383 = 5

    /** Saves the sums every [SAVE_EVERY_9383] graded coins (hour and 15-minute books together). */
    fun persistSoon9375() {
        load9375()
        if (sinceSave.incrementAndGet() < SAVE_EVERY_9383) return   // V5.0.9383 — was 25: a restart lost up to 24 coins
        sinceSave.set(0L)
        try {
            val ed = prefs()?.edit() ?: return
            for (a in arms.indices) for (e in arms[a].indices) ed.putString("a$a.$e", encode(arms[a][e]))
            for (k in copies.indices) for (g in copies[k].indices) ed.putString("c9470.$k.$g", encode(copies[k][g]))
            for (a in arms15.indices) for (e in arms15[a].indices) ed.putString("q9470.$a.$e", encode(arms15[a][e]))
            ed.putLong("graded", graded.get()).putLong("graded15_9470", graded15.get()).apply()
        } catch (_: Throwable) {}
    }

    fun statusLine9375(): String {
        load9375()
        fun f(v: Double) = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"
        val all = ArrayList<Triple<String, Book, Double>>()
        for (a in arms.indices) for (e in arms[a].indices) arms[a][e].let { b -> if (b.n > 0) all += Triple("${ENTRY_NAMES[a]}/${EXITS[e].name}", b, medianOfMeans(b.recent())) }
        val top = all.filter { it.second.n >= 30 }.sortedByDescending { it.second.mean - 2.0 * it.second.se }.take(6).joinToString(" ") { (k, b, mom) ->
            "$k=n${b.n}/${f(b.mean)}±${"%.1f".format(java.util.Locale.US, b.se)}/mom${f(mom)}${if (armed9375(b.n, b.mean, b.se)) "*" else ""}" }.ifBlank { "-" }
        val inc = arms[0][0].let { "W+1/R10=n${it.n}/${f(it.mean)}" }
        val all15 = ArrayList<Pair<String, Book>>()
        for (a in arms15.indices) for (e in arms15[a].indices) arms15[a][e].let { b -> if (b.n >= 30) all15 += "${ENTRY_NAMES[a]}/${EXITS[e].name}" to b }
        val top15 = all15.sortedByDescending { it.second.mean - 2.0 * it.second.se }.take(6).joinToString(" ") { (k, b) ->
            "$k=n${b.n}/${f(b.mean)}±${"%.1f".format(java.util.Locale.US, b.se)}${if (armed9375(b.n, b.mean, b.se)) "*" else ""}" }.ifBlank { "-" }
        val cp = COPY_PCT.indices.joinToString(" ") { k -> "+${COPY_PCT[k].toInt()}{" + AGE_NAMES.indices.joinToString(",") { a ->
            copies[k][a].let { b -> "${AGE_NAMES[a]}:n${b.n}/${f(b.mean)}${if (armed9375(b.n, b.mean, b.se)) "*" else ""}" } } + "}" }
        val rn = runners2x.get()
        val refused = refusalBooks.entries.sortedByDescending { it.value.n }.take(10).joinToString(",") { (k, b) ->
            val rr = b.recent(); "$k:n${b.n}/${f(b.mean)}/2x${if (rr.isEmpty()) 0 else rr.count { it >= 100.0 } * 100 / rr.size}%" }.ifBlank { "-" }
        val fires = fired9377.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        // V5.0.9451 — every exit arm on the first-bar entry (W+1): win% / average win / average loss / payoff; ! = meets 2:1 with a positive mean.
        fun payoffRow9451(book: Array<Book>): String = EXITS.indices.joinToString(" ") { e ->
            val rr = book[e].recent(); val p = payoff9451(rr)
            val mean = if (rr.isEmpty()) Double.NaN else rr.average()
            "${EXITS[e].name}=n${p[0].toInt()}/w${if (p[0] > 0) (p[1] * 100 / p[0]).toInt() else 0}%/${f(p[2])}/${f(p[3])}/x${if (p[4].isFinite()) "%.2f".format(java.util.Locale.US, p[4]) else "-"}${if (meetsTarget9451(p, mean)) "!" else ""}"
        }
        val payoff = payoffRow9451(arms[0]); val payoff15 = payoffRow9451(arms15[0])
        return "hunterShadow9375[graded=${graded.get()} incumbent{$inc} bestArms{$top} payoff9451{$payoff} payoff15m9451{$payoff15} graded15m9383=${graded15.get()} " +
            "incumbent15m{W+1/R10=n${arms15[0][0].n}/${f(arms15[0][0].mean)}} bestArms15m{$top15} copy{$cp} runners2x=$rn " +
            "refusalCost9377{$refused} liveFires9377{$fires} " +
            "meanBarsToPeak=${if (rn > 0) peakBarSum.get() / rn else 0} dippedPast15=${dipBelow15.get()} rule=every coin the runner hunter " +
            "tracks is shadow-entered at its first closed bar; each entry x exit arm is replayed on its own 10 s tape bars at live costs " +
            "(+2.2 % buy, -1.9 % sell, 1 % fee each side, one bar late); copy = buy one bar after the reference position first reaches " +
            "the threshold, sold under R10; * = n>=60 and mean-2SE>0; measurement only]"
    }
}
