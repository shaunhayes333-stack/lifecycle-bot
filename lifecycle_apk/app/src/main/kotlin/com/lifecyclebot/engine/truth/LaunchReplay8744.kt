package com.lifecyclebot.engine.truth

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8744 §THE_LAUNCH_REPLAY — owner, 14 Nov: "we need the bot to see these developing at 10k. even if it gets out at
 * 40k 50k that's still 5x. but the genuine runners are still caught and held" / "build both now".
 *
 * Every pump.fun trade the market-wide feed decodes is stored with the coin's birth (LaunchHour8628, 48 h). This replays
 * those real first hours against a grid of entry triggers and exit rules, with no look-ahead, before any live rule exists:
 *  - entry: the first LIVE print at which the curve market cap (price x 1e9 supply x SOL/USD) crosses [Rule.capUsd] and at
 *    least [Rule.minBuys] live buys printed in the preceding 60 s; filled at the curve's state [Rule.delayMs] later (the
 *    bot's decision and send latency);
 *  - exit: the [Ladder]'s rungs, a hard stop [Rule.stopPct] % under entry until the first rung, the ladder's trail after it,
 *    out at [TIME_STOP_MS] if it never reached +20 %; anything still held at the hour's last print is sold there. Each sale
 *    fills at the curve's state [SELL_DELAY_MS_8748] after the print that triggered it.
 *  - cost: the round trip at the bot's live size on a fresh curve (FieldManual7715.roundTripCostPct7766).
 *
 * V5.0.8748 §THE_REPLAY_TELLS_THE_TRUTH — 8747's first phone read printed "+7,243,209 % ± 7,111,582 %, win 34 %, 2x+ 20 %,
 * 10x+ 8 %" for $10k / 15 buys. Three faults made that number, and each is closed here:
 *  1. one bad print. A single print thousands of times off its neighbours became a "10x rung" and the whole mean. An
 *     isolated print more than [SPIKE_X_8748] x away from the prints on BOTH sides of it is dropped ([spikes8748]).
 *  2. hindsight. A pool-trades page read because a coin had ALREADY run writes that coin's early prints with their chain
 *     times; the replay then "entered" at $10k on a coin chosen for having reached $60k. Only a print this process
 *     received within [LIVE_LAG_MS_8748] of its chain time can trigger an entry or count as a trigger's buy.
 *  3. perfect fills. Rungs, stops and trails filled at the very print that crossed them; a sale now fills where the curve
 *     stood after the send latency. The entry latency is a grid axis (2 s / 10 s / 30 s): what the delay costs is measured.
 * The report ranks rules by the mean WITHOUT each rule's three best launches (a rule carried by one or two coins is not a
 * strategy) and prints the median, the 2x / 10x / 50x shares beside it. [proven8748] names the rule LaunchSniper8748 may
 * trade: the bot's own exit ladder (DOCTRINE), a latency the bot can meet (>= [ARM_MIN_DELAY_MS_8748]), n >= [PROVEN_MIN_N_8748]
 * and the ex-top-3 mean clear of its own standard error.
 *
 * V5.0.8824 §THE_TEN_K_CROSSERS_THAT_KEEP_GOING — owner: "it has to focus in on the coins moving from 10k up in their market
 * cap looking at grabbing 100-500% profits and getting out". The owner's launch export (2,354 clean launches, 645 of them
 * crossed $10k) says which crossers: bought blind at the cross (next 10 s bar's high, 3.5 % cost) the best exit averaged
 * -1.4 %; only 16 % of crossers went +100 % after entry. The crossers that had printed at least 44 buys since birth
 * (n163) averaged +13.5 % under the bot's own DOCTRINE ladder with a 35 % stop, positive in both halves of the period
 * (+18.2 / +8.9), +16.2 % for the best fixed take, positive in every quarter. The 60-second window the grid had (at most
 * 15 buys) cannot see that: a coin with 44 buys over its life and 4 in the last minute is the one that keeps going. So a
 * rule carries [Rule.totalBuys], the live buys printed since birth before the cross, and the grid grades a focused
 * cumulative family ([TOTAL_FAMILY_8824]) on the same paths. Nothing is assumed from the export: the phone's own launches
 * prove (or refuse) it under the same bar as every launch rule.
 */
object LaunchReplay8744 {
    /**
     * V5.0.8747 — how the position is unwound (owner: "the bot should be able to hit 50x trades"):
     *  HALF_TRAIL  half at [Rule.takeX], the rest trailed 30 % from its peak;
     *  DOCTRINE    the bot's runner ladder today: 25 % at 2x, 18 % at 5x, 67 % of the rest at 10x, the rest trailed 45 %;
     *              V5.0.8873: read from RunnerGrab7967.TIERS_7967 ([doctrineRungs8873]) — a quarter of the rest at 10x, 30x
     *              and 100x, 22 % at 300x;
     *  MOONBAG     half at [Rule.takeX], 30 % at 10x, the last 20 % trailed 60 % from its peak (a 50x keeps a real bag).
     */
    /**
     * V5.0.8756 — SCALE_OUT is the exit the runner literature recommends (sell a quarter at 3x and another at each further
     * doubling, 6x and 12x, the last quarter a moonbag on a 50 % trail). It is graded beside the bot's own DOCTRINE ladder
     * on the same paths so the record, not an opinion, says which one keeps more of a runner; only DOCTRINE (what the live
     * exits run) can be proven for the sniper.
     */
    /**
     * V5.0.8854 §THE_EXIT_THAT_MADE_MONEY — owner: "previously apks have made money. doubled the cash balance and worked fine
     * 5.0.8096". APK 5.0.8096 (cddf86c17, profit factor 2.15, about 2.6x the balance) and 5.0.8114 (379ad2fa0, 32W/47L,
     * 0.195 -> 0.434 SOL) held a MOONSHOT / QUALITY / BLUECHIP / CORE buy for its lifecycle FROM ENTRY (LifecycleHold8065):
     * no tick stops, a -[LifecycleHold8065.FLOOR_PCT] % floor at any time, half at 2x then 30 % of the rest at 5x and at 10x
     * ([LifecycleHold8065.ladder8071]), out on a 45 %-of-peak give-back after a +300 % peak ([LifecycleHold8065.peakGiveback8065]);
     * its base and trend breaks run on 15-minute bars after two hours, beyond a launch hour. Since 8189 the hold needs
     * runner evidence first, so a fresh buy takes the lane stop. LIFECYCLE is that exit, read from the hold's own constants
     * and give-back so it cannot drift from it: its own floor whatever the rule's stop, no trail, no time stop, whatever is
     * still held sold at the hour's last print. It is graded beside DOCTRINE on the same launches (pairedLadders8788), at
     * the latency the bot has (rulesFor8829); it is measured, not traded (provenOf8748 stays DOCTRINE, the exit live runs).
     * Offline (the owner's export, 1,088 $10k crossers with 15 buys, bought 30 s later) it read +7.0 % at the 10 s bar's
     * close and -14 % at the bar's high: the bars cannot price the fill, the phone's prints can.
     */
    /**
     * V5.0.9360 — R10_LINE: DOCTRINE plus the live sub-2x line (RunnerDoctrine8584.lineWithStop8719, armed at +25 %), the
     * exit that closed the phone's live winners at +9..+13 % (8-10 Dec). Graded only in the paired comparison against
     * DOCTRINE, never in the rule grids ([GRID], BaseFamily8754.GRID), so it adds no grid work.
     */
    enum class Ladder { HALF_TRAIL, DOCTRINE, MOONBAG, SCALE_OUT, LIFECYCLE, R10_LINE }
    data class Rule(val capUsd: Double, val minBuys: Int, val takeX: Double, val stopPct: Double, val ladder: Ladder = Ladder.HALF_TRAIL,
                    val delayMs: Long = 2_000L, val totalBuys: Int = 0) {
        val id: String get() = "cap\$${(capUsd / 1000).toInt()}k buys>=$minBuys${if (totalBuys > 0) " total>=$totalBuys" else ""} " +
            "tp${takeX.toInt()}x stop${stopPct.toInt()}% $ladder +${delayMs / 1000}s"
    }
    data class Result(val rule: Rule, val n: Int, val mean: Double, val se: Double, val win: Double, val twoX: Double, val tenX: Double = 0.0,
                      val median: Double = Double.NaN, val exTop3: Double = Double.NaN, val exTop3Se: Double = Double.NaN,
                      val fiftyX: Double = 0.0)

    /** A print received more than this after its chain time is a backfill: it never triggers an entry. */
    const val LIVE_LAG_MS_8748 = 15_000L
    /** The rule LaunchSniper8748 trades must hold at a latency the bot can meet (8 s loop + quote + send). */
    internal const val ARM_MIN_DELAY_MS_8748 = 10_000L
    internal const val PROVEN_MIN_N_8748 = 100
    private const val SELL_DELAY_MS_8748 = 1_500L
    private const val SPIKE_X_8748 = 3.0
    /** The live entry size the cost is charged at (SOL) and a fresh curve's depth (virtual 30 SOL + a few real). */
    private const val SIZE_SOL_8748 = 0.04
    private const val CURVE_SOL_8748 = 35.0
    private const val TRAIL_PCT = 30.0
    private const val TIME_STOP_MS = 10L * 60_000L
    /** V5.0.8828 — SignalReplay8828 unwinds the owner's signals on the same time stop. */
    internal const val TIME_STOP_MS_8828 = TIME_STOP_MS
    private const val MIN_N = 50
    private const val RUN_EVERY_MS = 30L * 60_000L
    internal const val MAX_LAUNCHES = 6_000
    internal const val SUPPLY = 1.0e9

    /** V5.0.8749 — 5 s and 20 s join 2 / 10 / 30 s: the armed rule must match the latency the bot measures (LaunchSniper8748). */
    private val DELAYS_8749 = listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)
    /**
     * V5.0.8824 — the cumulative family: the $10k / $15k cross after 25 / 45 / 80 live buys since birth, still bought in the
     * last minute (1 / 8), at the latencies the bot can meet; DOCTRINE and SCALE_OUT once (their rungs ignore the take),
     * HALF_TRAIL at each take. 2 x 2 x 3 x 3 stops x 5 exits x 2 delays = 360 rules.
     */
    internal val TOTAL_FAMILY_8824: List<Rule> = buildList {
        for (cap in listOf(10_000.0, 15_000.0)) for (b in listOf(1, 8)) for (tot in listOf(25, 45, 80))
            for (st in listOf(20.0, 35.0, 50.0)) for (d in listOf(10_000L, 20_000L)) {
                add(Rule(cap, b, 2.0, st, Ladder.DOCTRINE, d, tot))
                add(Rule(cap, b, 2.0, st, Ladder.SCALE_OUT, d, tot))
                for (tx in listOf(2.0, 3.0, 5.0)) add(Rule(cap, b, tx, st, Ladder.HALF_TRAIL, d, tot))
            }
    }
    /**
     * V5.0.8854 — the 8096 exit on every trigger the grid has: window rules at each latency and the cumulative family at its
     * latencies; it carries its own floor and rungs, so one rule per trigger and latency (3 x 3 x 5 + 2 x 2 x 3 x 2 = 69).
     */
    internal val LIFECYCLE_8854: List<Rule> = buildList {
        val floor = com.lifecyclebot.engine.LifecycleHold8065.FLOOR_PCT
        for (cap in listOf(5_000.0, 10_000.0, 15_000.0)) for (b in listOf(3, 8, 15)) for (d in DELAYS_8749)
            add(Rule(cap, b, 2.0, floor, Ladder.LIFECYCLE, d))
        for (cap in listOf(10_000.0, 15_000.0)) for (b in listOf(1, 8)) for (tot in listOf(25, 45, 80)) for (d in listOf(10_000L, 20_000L))
            add(Rule(cap, b, 2.0, floor, Ladder.LIFECYCLE, d, tot))
    }
    val GRID: List<Rule> = buildList {
        for (cap in listOf(5_000.0, 10_000.0, 15_000.0)) for (b in listOf(3, 8, 15))
            for (tx in listOf(2.0, 3.0, 5.0)) for (st in listOf(20.0, 35.0)) for (l in Ladder.values()) if (l != Ladder.LIFECYCLE && l != Ladder.R10_LINE)
                for (d in DELAYS_8749) add(Rule(cap, b, tx, st, l, d))
        addAll(TOTAL_FAMILY_8824)
        addAll(LIFECYCLE_8854)
    }

    /** Pure: the isolated spikes of a print series (true = drop): more than [SPIKE_X_8748] x off the prints on both sides. */
    // V5.0.9999 (R635) — the same drops without a list per print: up to three neighbours each side, their median read in place
    // (spikes8748Before9999 is the old form, kept for the test that holds the two equal).
    fun spikes8748(p: DoubleArray): BooleanArray {
        val drop = BooleanArray(p.size)
        for (i in p.indices) {
            if (!(p[i] > 0.0) || !p[i].isFinite()) { drop[i] = true; continue }
            val b = sideMedian9999(p, maxOf(0, i - 3), i)
            val a = sideMedian9999(p, i + 1, minOf(p.size - 1, i + 3) + 1)
            if (b.isNaN() || a.isNaN()) continue
            drop[i] = (p[i] > SPIKE_X_8748 * b && p[i] > SPIKE_X_8748 * a) || (p[i] * SPIKE_X_8748 < b && p[i] * SPIKE_X_8748 < a)
        }
        return drop
    }

    /** Pure (V5.0.9999): the median of the positive finite values of p[from until until] (at most three), NaN when none. */
    internal fun sideMedian9999(p: DoubleArray, from: Int, until: Int): Double {
        var n = 0; var x = 0.0; var y = 0.0; var z = 0.0
        for (k in from until until) {
            val v = p[k]
            if (v > 0.0 && v.isFinite()) { when (n) { 0 -> x = v; 1 -> y = v; else -> z = v }; n++ }
        }
        return when (n) {
            0 -> Double.NaN
            1 -> x
            2 -> if (x <= y) (x + y) / 2.0 else (y + x) / 2.0
            else -> maxOf(minOf(x, y), minOf(maxOf(x, y), z))
        }
    }

    /** The form before V5.0.9999, for the test that holds [spikes8748] to it. */
    internal fun spikes8748Before9999(p: DoubleArray): BooleanArray {
        val drop = BooleanArray(p.size)
        fun med(v: List<Double>): Double { val s = v.sorted(); return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0 }
        for (i in p.indices) {
            if (!(p[i] > 0.0) || !p[i].isFinite()) { drop[i] = true; continue }
            val before = (maxOf(0, i - 3) until i).map { p[it] }.filter { it > 0.0 && it.isFinite() }
            val after = (i + 1..minOf(p.size - 1, i + 3)).map { p[it] }.filter { it > 0.0 && it.isFinite() }
            if (before.isEmpty() || after.isEmpty()) continue
            val b = med(before); val a = med(after)
            drop[i] = (p[i] > SPIKE_X_8748 * b && p[i] > SPIKE_X_8748 * a) || (p[i] * SPIKE_X_8748 < b && p[i] * SPIKE_X_8748 < a)
        }
        return drop
    }

    /** One launch's first hour with its spikes removed. */
    /** V5.0.8756 — [sol] / [wallet] (an id, -1 = unnamed) per print (SmartMoney8756), [bornMs] the launch's wall-clock birth. */
    internal class Path8748(val t: LongArray, val p: DoubleArray, val buy: BooleanArray, val live: BooleanArray, val spikes: Int,
                            val sol: DoubleArray? = null, val wallet: IntArray? = null, val bornMs: Long = 0L)

    internal fun clean8748(t: LongArray, p: DoubleArray, buy: BooleanArray, live: BooleanArray?,
                           sol: DoubleArray? = null, wallet: IntArray? = null, bornMs: Long = 0L): Path8748 {
        val drop = spikes8748(p)
        // V5.0.9999 (R635) — the kept indices in an IntArray, not a list of boxed Ints
        var kn = 0; for (d in drop) if (!d) kn++
        val keep = IntArray(kn); var k = 0
        for (i in drop.indices) if (!drop[i]) keep[k++] = i
        return Path8748(LongArray(kn) { t[keep[it]] }, DoubleArray(kn) { p[keep[it]] },
            BooleanArray(kn) { buy[keep[it]] }, BooleanArray(kn) { live?.get(keep[it]) ?: true }, p.size - kn,
            sol?.let { v -> DoubleArray(kn) { v[keep[it]] } }, wallet?.let { w -> IntArray(kn) { w[keep[it]] } }, bornMs)
    }

    /**
     * Pure: the first live print where the cap is reached with [minBuys] live buys in the 60 s before it and (V5.0.8824)
     * [totalBuys] live buys since the first print; -1 when none.
     */
    internal fun trigger8748(x: Path8748, capUsd: Double, minBuys: Int, solUsd: Double, totalBuys: Int = 0): Int {
        var j = 0; var buys = 0; var total = 0
        for (i in x.t.indices) {
            if (x.live[i] && x.buy[i]) { buys++; total++ }
            while (x.t[j] < x.t[i] - 60_000L) { if (x.live[j] && x.buy[j]) buys--; j++ }
            if (x.live[i] && x.p[i] * SUPPLY * solUsd >= capUsd && buys >= minBuys && total >= totalBuys) return i
        }
        return -1
    }

    /** The curve's state at [atMs]: the last print at or before it, from index [from]. */
    private fun stateAt(t: LongArray, from: Int, atMs: Long): Int { var m = from; while (m + 1 < t.size && t[m + 1] <= atMs) m++; return m }

    /** Pure: the net % of [rule] on [x] entered at trigger [trig]. */
    private fun run8748(x: Path8748, trig: Int, rule: Rule, costPct: Double): Double? {
        val e = stateAt(x.t, trig, x.t[trig] + rule.delayMs)
        val entry = x.p[e]
        if (!(entry > 0.0)) return null
        return exitNet8754(x, e, rule.ladder, rule.takeX, entry * (1.0 - rule.stopPct / 100.0), TIME_STOP_MS, costPct)
    }

    /** V5.0.10009 — [run8748] unboxed: NaN where it answers null (the entry print had no price). */
    private fun runRaw10009(x: Path8748, trig: Int, rule: Rule, costPct: Double): Double {
        val e = stateAt(x.t, trig, x.t[trig] + rule.delayMs)
        val entry = x.p[e]
        if (!(entry > 0.0)) return Double.NaN
        return exitNetRaw10009(x, e, rule.ladder, rule.takeX, entry * (1.0 - rule.stopPct / 100.0), TIME_STOP_MS, costPct)
    }

    /** V5.0.8755 — StrategyLab8755: one launch rule (any parameters, not only the grid's) on one path, or null when it never fired. */
    internal fun simulateRule8755(x: Path8748, rule: Rule, solUsd: Double, costPct: Double): Double? {
        if (x.t.isEmpty()) return null
        val trig = trigger8748(x, rule.capUsd, rule.minBuys, solUsd, rule.totalBuys)
        return if (trig < 0) null else run8748(x, trig, rule, costPct)
    }

    /** V5.0.8755 — the last run's launch paths, SOL price and cost, kept so the lab can grade the rules it invents. */
    // V5.0.9729 — the last replay's price paths wait outside the heap for the one reader (StrategyLab8755), which gets its own copy
    @Volatile private var held9729: NativeBytes9729? = null
    init { NativeMemory9729.holder("replayPaths") { held9729?.bytes() ?: 0L } }
    internal var paths8755: List<Path8748>
        get() = held9729?.let { b -> java.io.DataInputStream(b.input().buffered(1 shl 16)).use { i -> List(i.readInt()) { com.lifecyclebot.engine.LabProcess8906.readPath9729(i) } } } ?: emptyList()
        set(set) {
            held9729 = if (set.isEmpty()) null else NativeBytes9729().also { b ->
                java.io.DataOutputStream(b.output().buffered(1 shl 16)).use { o -> o.writeInt(set.size); for (x in set) com.lifecyclebot.engine.LabProcess8906.writePath9729(o, x) }
            }
        }
    @Volatile internal var solUsd8755 = Double.NaN
    @Volatile internal var cost8755 = Double.NaN

    /** V5.0.9573 — the round trip the replays charge at [solUsd]: one definition for this replay and the early-buyer book (EarlyBuyers9573). */
    internal fun costPct9573(solUsd: Double): Double =
        FieldManual7715.roundTripCostPct7766(SIZE_SOL_8748, SIZE_SOL_8748 * solUsd, 2.0 * CURVE_SOL_8748 * solUsd)

    /** V5.0.8754 — the entry print for a trigger at [trig] after [delayMs]: where the curve stood then (BaseFamily8754 too). */
    internal fun entryIndex8754(x: Path8748, trig: Int, delayMs: Long): Int = stateAt(x.t, trig, x.t[trig] + delayMs)

    /**
     * V5.0.8854 — LifecycleHold8065's takes as fractions of the ORIGINAL position: each take there sells a share of what is
     * still held (half at +100 %, then 30 % of the rest at +400 % and at +900 %), so 0.5, 0.15, 0.105 of the original.
     */
    internal val LIFECYCLE_RUNGS_8854: List<Pair<Double, Double>> by lazy {
        var left = 1.0
        com.lifecyclebot.engine.LifecycleHold8065.ladder8071().map { (pct, share) -> val f = left * share; left -= f; (1.0 + pct / 100.0) to f }
    }

    /**
     * Pure: the net % of a position entered at print [e] of [x] and unwound by [ladder] ([takeX] its first rung for HALF_TRAIL
     * and MOONBAG), with a hard stop at [stopPx] until the first rung, out at [timeStopMs] if it never reached +20 %; each sale
     * fills where the curve stood [SELL_DELAY_MS_8748] after the print that triggered it. V5.0.8754: shared by the launch
     * replay (stop = entry less the rule's stop %) and the base family (stop under the base's low).
     */
    /**
     * V5.0.8873 — DOCTRINE is the live runner ladder itself (RunnerGrab7967.TIERS_7967, each rung a share of what remains),
     * as (multiple, fraction of the ORIGINAL position). It was a hand copy (18 % of the original at 5x where live sells 18 %
     * of the remainder, two thirds at 10x) and would not have followed the ladder past 10x.
     */
    internal fun doctrineRungs8873(): List<Pair<Double, Double>> {
        // V5.0.9361 — built once per tier list (it was rebuilt on every DOCTRINE exit, about 1.9 M per run); same values
        val tiers = com.lifecyclebot.engine.RunnerGrab7967.TIERS_7967
        doctrineRungsCache9361?.let { (src, rungs) -> if (src === tiers) return rungs }
        return doctrineRungsOf9361(tiers).also { doctrineRungsCache9361 = tiers to it }
    }
    @Volatile private var doctrineRungsCache9361: Pair<List<Pair<Double, Double>>, List<Pair<Double, Double>>>? = null

    /** Pure (V5.0.9361): the tiers as (multiple, fraction of the ORIGINAL position). */
    internal fun doctrineRungsOf9361(tiers: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        var left = 1.0
        return tiers.map { (pct, f) -> val sell = left * f; left -= sell; (1.0 + pct / 100.0) to sell }
    }

    /** Pure (V5.0.9360): has a position at [pxMult] after a peak of [peakMult] fallen to the live sub-2x line? */
    internal fun r10LineHit9360(peakMult: Double, pxMult: Double, stopPct: Double): Boolean =
        peakMult >= 1.0 + com.lifecyclebot.engine.RunnerDoctrine8584.TRAIL_ARM_PEAK_PCT_8630 / 100.0 &&
            pxMult <= com.lifecyclebot.engine.RunnerDoctrine8584.lineWithStop8719(peakMult, stopPct)

    internal fun exitNet8754(x: Path8748, e: Int, ladder: Ladder, takeX: Double, stopPx: Double, timeStopMs: Long, costPct: Double): Double? =
        exitNetRaw10009(x, e, ladder, takeX, stopPx, timeStopMs, costPct).takeUnless { it.isNaN() && !(x.p[e] > 0.0) }

    /** V5.0.10009 — a ladder's rungs as two unboxed arrays, built once per tier list (DOCTRINE, R10_LINE, LIFECYCLE, SCALE_OUT). */
    private class Rungs10009(val src: Any, val mult: DoubleArray, val frac: DoubleArray)
    @Volatile private var doctrineRungs10009: Rungs10009? = null
    private val scaleOutRungs10009 = Rungs10009(Unit, doubleArrayOf(3.0, 6.0, 12.0), doubleArrayOf(0.25, 0.25, 0.25))
    private val lifecycleRungs10009: Rungs10009 by lazy {
        Rungs10009(LIFECYCLE_RUNGS_8854, DoubleArray(LIFECYCLE_RUNGS_8854.size) { LIFECYCLE_RUNGS_8854[it].first },
            DoubleArray(LIFECYCLE_RUNGS_8854.size) { LIFECYCLE_RUNGS_8854[it].second })
    }
    private fun doctrineArrays10009(): Rungs10009 {
        val rungs = doctrineRungs8873()
        doctrineRungs10009?.let { if (it.src === rungs) return it }
        return Rungs10009(rungs, DoubleArray(rungs.size) { rungs[it].first }, DoubleArray(rungs.size) { rungs[it].second }).also { doctrineRungs10009 = it }
    }

    /**
     * V5.0.10009 (R637) — [exitNet8754] without an object per exit: the same walk, the same arithmetic in the same order, the
     * rungs read from unboxed arrays (HALF_TRAIL and MOONBAG take [takeX] in place), and NaN where the old one answered null.
     * The launch replay grades about 1.7 million exits a run (1 Jan 13:57 report: launchReplay own 749 MB); each built a rung
     * list, its pairs and a boxed result. Kept beside it for the test: [exitNet8754Before10009].
     */
    internal fun exitNetRaw10009(x: Path8748, e: Int, ladder: Ladder, takeX: Double, stopPx: Double, timeStopMs: Long, costPct: Double): Double {
        val t = x.t; val p = x.p
        val entry = p[e]
        if (!(entry > 0.0)) return Double.NaN
        val lifecycle = ladder == Ladder.LIFECYCLE
        val floorPx = if (lifecycle) entry * (1.0 - com.lifecyclebot.engine.LifecycleHold8065.FLOOR_PCT / 100.0) else stopPx
        val table: Rungs10009? = when (ladder) {
            Ladder.DOCTRINE, Ladder.R10_LINE -> doctrineArrays10009()
            Ladder.SCALE_OUT -> scaleOutRungs10009
            Ladder.LIFECYCLE -> lifecycleRungs10009
            Ladder.HALF_TRAIL, Ladder.MOONBAG -> null
        }
        val nRungs = table?.mult?.size ?: if (ladder == Ladder.HALF_TRAIL) 1 else 2
        val trailPct = when (ladder) { Ladder.HALF_TRAIL -> TRAIL_PCT; Ladder.DOCTRINE -> 45.0; Ladder.R10_LINE -> 45.0; Ladder.MOONBAG -> 60.0; Ladder.SCALE_OUT -> 50.0; Ladder.LIFECYCLE -> Double.NaN }
        val r10 = ladder == Ladder.R10_LINE
        val r10Stop = (1.0 - stopPx / entry) * 100.0
        var held = 1.0; var banked = 0.0; var peak = entry; var tookFirst = false
        var nextRung = 0
        for (k in e + 1 until t.size) {
            val px = p[k]
            if (px > peak) peak = px
            while (nextRung < nRungs) {
                val mult = if (table != null) table.mult[nextRung] else if (nextRung == 0) takeX else 10.0
                if (!(px >= entry * mult * (1.0 - 1e-9))) break
                val frac = if (table != null) table.frac[nextRung] else if (nextRung == 0) 0.5 else 0.3
                val sell = minOf(frac, held)
                banked += sell * (p[stateAt(t, k, t[k] + SELL_DELAY_MS_8748)] / entry - 1.0); held -= sell; nextRung++; tookFirst = true
            }
            val stopHit = (lifecycle || !tookFirst) && px <= floorPx
            val trailHit = if (lifecycle) com.lifecyclebot.engine.LifecycleHold8065.peakGiveback8065((peak / entry - 1.0) * 100.0, (px / entry - 1.0) * 100.0)
                else tookFirst && px <= peak * (1.0 - trailPct / 100.0)
            val timeHit = !lifecycle && !tookFirst && t[k] - t[e] >= timeStopMs && peak < entry * 1.2
            val lineHit = r10 && !tookFirst && r10LineHit9360(peak / entry, px / entry, r10Stop)
            if (stopHit || trailHit || timeHit || lineHit || held <= 1e-9) {
                if (held > 1e-9) banked += held * (p[stateAt(t, k, t[k] + SELL_DELAY_MS_8748)] / entry - 1.0)
                held = 0.0; break
            }
        }
        if (held > 0.0) banked += held * (p.last() / entry - 1.0)
        return banked * 100.0 - (if (costPct.isFinite()) costPct else 0.0)
    }

    internal fun exitNet8754Before10009(x: Path8748, e: Int, ladder: Ladder, takeX: Double, stopPx: Double, timeStopMs: Long, costPct: Double): Double? {
        val t = x.t; val p = x.p
        val entry = p[e]
        if (!(entry > 0.0)) return null
        fun fill(k: Int) = p[stateAt(t, k, t[k] + SELL_DELAY_MS_8748)] / entry - 1.0
        var held = 1.0; var banked = 0.0; var peak = entry; var tookFirst = false
        // V5.0.8854 — LIFECYCLE: the hold's own floor at any time, no trail, no time stop, the 45 %-of-peak give-back
        val lifecycle = ladder == Ladder.LIFECYCLE
        val floorPx = if (lifecycle) entry * (1.0 - com.lifecyclebot.engine.LifecycleHold8065.FLOOR_PCT / 100.0) else stopPx
        val rungs = when (ladder) {   // (multiple, fraction of the ORIGINAL position)
            Ladder.HALF_TRAIL -> listOf(takeX to 0.5)
            Ladder.DOCTRINE -> doctrineRungs8873()
            Ladder.R10_LINE -> doctrineRungs8873()   // V5.0.9360
            Ladder.MOONBAG -> listOf(takeX to 0.5, 10.0 to 0.3)
            Ladder.SCALE_OUT -> listOf(3.0 to 0.25, 6.0 to 0.25, 12.0 to 0.25)
            Ladder.LIFECYCLE -> LIFECYCLE_RUNGS_8854
        }
        val trailPct = when (ladder) { Ladder.HALF_TRAIL -> TRAIL_PCT; Ladder.DOCTRINE -> 45.0; Ladder.R10_LINE -> 45.0; Ladder.MOONBAG -> 60.0; Ladder.SCALE_OUT -> 50.0; Ladder.LIFECYCLE -> Double.NaN }
        val r10 = ladder == Ladder.R10_LINE   // V5.0.9360
        val r10Stop = (1.0 - stopPx / entry) * 100.0
        var nextRung = 0
        for (k in e + 1 until t.size) {
            val px = p[k]
            if (px > peak) peak = px
            while (nextRung < rungs.size && px >= entry * rungs[nextRung].first * (1.0 - 1e-9)) {
                val sell = minOf(rungs[nextRung].second, held); banked += sell * fill(k); held -= sell; nextRung++; tookFirst = true
            }
            val stopHit = (lifecycle || !tookFirst) && px <= floorPx
            val trailHit = if (lifecycle) com.lifecyclebot.engine.LifecycleHold8065.peakGiveback8065((peak / entry - 1.0) * 100.0, (px / entry - 1.0) * 100.0)
                else tookFirst && px <= peak * (1.0 - trailPct / 100.0)
            val timeHit = !lifecycle && !tookFirst && t[k] - t[e] >= timeStopMs && peak < entry * 1.2
            val lineHit = r10 && !tookFirst && r10LineHit9360(peak / entry, px / entry, r10Stop)
            if (stopHit || trailHit || timeHit || lineHit || held <= 1e-9) { if (held > 1e-9) banked += held * fill(k); held = 0.0; break }
        }
        if (held > 0.0) banked += held * (p.last() / entry - 1.0)
        return banked * 100.0 - (if (costPct.isFinite()) costPct else 0.0)
    }

    /**
     * Pure: the net % of [rule] on one launch's prints, or null when it never triggered. [live] marks the prints received
     * live (null = all); spikes are removed first.
     */
    fun simulate8744(t: LongArray, p: DoubleArray, buy: BooleanArray, rule: Rule, solUsd: Double, costPct: Double,
                     live: BooleanArray? = null): Double? {
        if (t.isEmpty() || !(solUsd > 0.0)) return null
        val x = clean8748(t, p, buy, live)
        if (x.t.isEmpty()) return null
        val trig = trigger8748(x, rule.capUsd, rule.minBuys, solUsd, rule.totalBuys)
        return if (trig < 0) null else run8748(x, trig, rule, costPct)
    }

    /** Pure: n, mean, SE, median, the mean and SE without the three best, and the win / 2x / 10x / 50x shares. */
    internal fun stats8748(rule: Rule, v: List<Double>): Result? = stats10009(rule, v.toDoubleArray())

    /** V5.0.10009 — [stats8748Before10009] on an unboxed array: the same sort order, sums in the same order, the same shares. */
    internal fun stats10009(rule: Rule, v: DoubleArray): Result? {
        if (v.size < 2) return null
        val s = v.copyOf(); java.util.Arrays.sort(s)
        fun meanSe(n: Int): Pair<Double, Double> {
            if (n < 2) return Double.NaN to Double.NaN
            var sum = 0.0; for (q in 0 until n) sum += s[q]
            val m = sum / n
            var sq = 0.0; for (q in 0 until n) sq += (s[q] - m) * (s[q] - m)
            return m to kotlin.math.sqrt(sq / (n - 1)) / kotlin.math.sqrt(n.toDouble())
        }
        val (m, se) = meanSe(s.size)
        val (m3, se3) = meanSe((s.size - 3).coerceAtLeast(0))
        val med = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
        var win = 0; var two = 0; var ten = 0; var fifty = 0
        for (d in s) { if (d > 0.0) win++; if (d >= 100.0) two++; if (d >= 900.0) ten++; if (d >= 4_900.0) fifty++ }
        val n = s.size.toDouble()
        return Result(rule, s.size, m, se, win / n, two / n, ten / n, med, m3, se3, fifty / n)
    }

    internal fun stats8748Before10009(rule: Rule, v: List<Double>): Result? {
        if (v.size < 2) return null
        val s = v.sorted()
        fun meanSe(x: List<Double>): Pair<Double, Double> {
            if (x.size < 2) return Double.NaN to Double.NaN
            val m = x.average(); val sd = kotlin.math.sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1))
            return m to sd / kotlin.math.sqrt(x.size.toDouble())
        }
        val (m, se) = meanSe(s)
        val (m3, se3) = meanSe(s.dropLast(3))
        val med = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
        fun share(f: (Double) -> Boolean) = s.count(f).toDouble() / s.size
        return Result(rule, s.size, m, se, share { it > 0.0 }, share { it >= 100.0 }, share { it >= 900.0 }, med, m3, se3, share { it >= 4_900.0 })
    }

    /**
     * V5.0.8829 §GRADED_AT_THE_LATENCY_THE_BOT_HAS — 5.0.8820 report: needDelay=38s (tape lag p75 30 s + decide-and-send).
     * Every rule must be graded at or beyond the required latency to be proven or watched (provenOf8748 / shadowOf8748), and
     * the grid's longest delay is 30 s: the sniper sat "IDLE (no replay rule with n>=50 yet)" on 313 graded launches, and
     * the base family the same. Pure: the extra delay to grade at — the required latency rounded up to 5 s (so a rule's id
     * holds between runs), or null when the grid already has it.
     */
    internal fun atLatency8829(gridDelays: Collection<Long>, needMs: Long): Long? {
        if (needMs <= 0L) return null
        val d = ((needMs + 4_999L) / 5_000L) * 5_000L
        return if (d in gridDelays) null else d
    }

    /**
     * V5.0.8829 — the grid plus every DOCTRINE rule (the only ladder that can be proven) at the required latency.
     * V5.0.8854 — and every LIFECYCLE rule: the 8096 exit is read at the latency the bot has, beside the one it trades.
     */
    internal fun rulesFor8829(needMs: Long): List<Rule> {
        val d = atLatency8829(GRID.map { it.delayMs }.toSet(), needMs) ?: return GRID
        return GRID + GRID.filter { it.ladder == Ladder.DOCTRINE || it.ladder == Ladder.LIFECYCLE }.map { it.copy(delayMs = d) }.distinct()
    }

    /** Pure (V5.0.9361): the index of each rule's (cap, buys, total) trigger in [triggers]. */
    internal fun triggerIndex9361(rules: List<Rule>, triggers: List<Triple<Double, Int, Int>>): IntArray {
        val at = HashMap<Triple<Double, Int, Int>, Int>(triggers.size * 2)
        for (j in triggers.indices) at[triggers[j]] = j
        return IntArray(rules.size) { at.getValue(Triple(rules[it].capUsd, rules[it].minBuys, rules[it].totalBuys)) }
    }

    // A negative trigger has no simulation. Keep the per-launch yield and a yield before
    // every simulation, without reading worker clocks and allocation counters for misses.
    internal inline fun forTriggeredRules9764(ruleTrig9361: IntArray, trig: IntArray, visit: (Int, Int) -> Unit) {
        if (trig.none { it >= 0 }) return
        for (ri in ruleTrig9361.indices) {
            val i = trig[ruleTrig9361[ri]]
            if (i >= 0) visit(ri, i)
        }
    }

    /** Each rule's result over the launches, best first: n >= MIN_N, then the ex-top-3 mean less its SE. */
    private fun evaluate8748(launches: List<Path8748>, solUsd: Double, costPct: Double, rules: List<Rule> = GRID): List<Result> {
        // V5.0.10009 (R637) — each rule's values in its own unboxed array, in the order they were graded
        val values = arrayOfNulls<DoubleArray>(rules.size); val counts = IntArray(rules.size); val order = IntArray(rules.size); var seen = 0
        val triggers = rules.map { Triple(it.capUsd, it.minBuys, it.totalBuys) }.distinct()
        // V5.0.9361 — each rule's trigger index once, and one IntArray of trigger results per launch: the same triggers and the
        // same results in the same order, without a Triple and a map entry per launch per rule (about 4.2 M per run on 5.0.9352)
        val ruleTrig9361 = triggerIndex9361(rules, triggers)
        val trig = IntArray(triggers.size)
        for (x in launches) {
            com.lifecyclebot.engine.JobCost8813.cooperate9043()
            for (j in triggers.indices) { val (c, b, tot) = triggers[j]; trig[j] = trigger8748(x, c, b, solUsd, tot) }
            forTriggeredRules9764(ruleTrig9361, trig) { ri, i ->
                com.lifecyclebot.engine.JobCost8813.cooperate9043()
                val v = runRaw10009(x, i, rules[ri], costPct)
                if (!v.isNaN() || x.p[stateAt(x.t, i, x.t[i] + rules[ri].delayMs)] > 0.0) {
                    var a = values[ri]
                    if (a == null) { a = DoubleArray(16); values[ri] = a; order[seen++] = ri }
                    else if (counts[ri] == a.size) { a = a.copyOf(a.size * 2); values[ri] = a }
                    a[counts[ri]++] = v
                }
            }
        }
        // one entry per distinct rule, as the map had (a repeated rule pooled its values under one key)
        val merged = HashMap<Rule, DoubleArray>()   // the same insertion order into the same kind of map: the same iteration order
        for (q in 0 until seen) { val ri = order[q]; val part = values[ri]!!.copyOf(counts[ri]); merged[rules[ri]] = merged[rules[ri]]?.let { it + part } ?: part }
        return merged.mapNotNull { (r, v) -> stats10009(r, v) }
            .sortedWith(compareByDescending<Result> { it.n >= MIN_N }.thenByDescending { (it.exTop3 - it.exTop3Se).takeIf { d -> d.isFinite() } ?: -1e18 })
    }

    /** Pure: the rule the live sniper may trade from [results], or null (see the class note). */
    internal fun provenOf8748(results: List<Result>, minDelayMs: Long = ARM_MIN_DELAY_MS_8748): Result? = results.filter {
        it.rule.ladder == Ladder.DOCTRINE && it.rule.delayMs >= maxOf(ARM_MIN_DELAY_MS_8748, minDelayMs) && it.n >= PROVEN_MIN_N_8748 &&
            it.exTop3.isFinite() && it.exTop3Se.isFinite() && it.exTop3 - it.exTop3Se > 0.0
    }.maxByOrNull { it.exTop3 - it.exTop3Se }

    /**
     * V5.0.8856 §PROOF_THAT_CAN_ACCUMULATE — 5.0.8853: the best rule the phone has graded on real prints (the $10k cross
     * with 3 buys in the last minute, bought 2 s later, half at 2x) read mean +15 %, 40 % winners, 13 % doubling over 130
     * launches; +13 % at 20 s. It can never be proven: the replay re-derives every record from LaunchHour8628's 48 hours
     * (about 130 entries for that rule, however long the bot runs), and the bar strips each rule's three best launches —
     * on a strategy whose profit IS its runners, of a sample that can never grow. And choosing the best of 1,500 rules on
     * 130 launches flatters whichever is chosen, which is what the strip was guarding.
     *
     * The honest test of a chosen rule is what it does AFTER it was chosen. The rule the sniper watches ([shadowOf8748]) is
     * NOMINATED when it is first named; from then on every launch born after the nomination, once its hour is complete, is
     * graded for it exactly once and added to a record that is kept (launch_forward_8856.json) — no window, no re-derivation,
     * nothing chosen with hindsight. A nominee is PROVEN on that record alone ([forwardProves8856]): the live ladder
     * (DOCTRINE), a latency the bot has, [PROVEN_MIN_N_8748]+ entries, the mean two standard errors above zero, and still
     * positive without its single best launch. Up to [MAX_NOMINEES_8856] nominees are followed; a rule named again keeps
     * the record it has. The 48-hour proof ([provenOf8748]) stands beside it unchanged.
     */
    internal class Forward8856(val rule: Rule, val nominatedAtMs: Long) {
        var n = 0; var sum = 0.0; var sq = 0.0; var best = Double.NEGATIVE_INFINITY; var wins = 0; var twoX = 0; var tenX = 0
        var lastBornMs = nominatedAtMs
        fun add(v: Double) { n++; sum += v; sq += v * v; if (v > best) best = v; if (v > 0.0) wins++; if (v >= 100.0) twoX++; if (v >= 900.0) tenX++ }
        val mean: Double get() = if (n > 0) sum / n else Double.NaN
        /** The standard error of the mean (sample variance). */
        val se: Double get() = if (n > 1) kotlin.math.sqrt(((sq - n * mean * mean) / (n - 1)).coerceAtLeast(0.0) / n) else Double.NaN
        val exBest: Double get() = if (n > 1) (sum - best) / (n - 1) else Double.NaN
    }
    private const val MAX_NOMINEES_8856 = 12
    private const val HOUR_MS_8856 = 3_600_000L
    internal const val FORWARD_Z_8856 = 2.0
    private val forward8856 = LinkedHashMap<String, Forward8856>()
    @Volatile private var forwardRestored8856 = false

    /** Pure: is [f]'s forward record proof at the required latency [minDelayMs]? */
    internal fun forwardProves8856(f: Forward8856, minDelayMs: Long = ARM_MIN_DELAY_MS_8748): Boolean =
        f.rule.ladder == Ladder.DOCTRINE && f.rule.delayMs >= maxOf(ARM_MIN_DELAY_MS_8748, minDelayMs) && f.n >= PROVEN_MIN_N_8748 &&
            f.mean.isFinite() && f.se.isFinite() && f.mean - FORWARD_Z_8856 * f.se > 0.0 && f.exBest > 0.0

    /** Names [rule] a nominee at [nowMs] unless it already is one; the nominee with the fewest entries makes room. */
    @Synchronized internal fun nominate8856(rule: Rule, nowMs: Long) {
        if (forward8856.containsKey(rule.id)) return
        if (forward8856.size >= MAX_NOMINEES_8856) forward8856.entries.minByOrNull { it.value.n }?.key?.let { forward8856.remove(it) }
        forward8856[rule.id] = Forward8856(rule, nowMs)
    }

    /**
     * Grades every nominee on the launches of [launches] born after its last graded birth whose first hour is complete at
     * [nowMs] — each launch once per nominee, whether or not the rule fired on it.
     */
    @Synchronized internal fun gradeForward8856(launches: List<Path8748>, solUsd: Double, costPct: Double, nowMs: Long) {
        for (f in forward8856.values) {
            var newest = f.lastBornMs
            for (x in launches) {
                if (x.bornMs <= f.lastBornMs || x.bornMs + HOUR_MS_8856 > nowMs) continue
                if (x.bornMs > newest) newest = x.bornMs
                simulateRule8755(x, f.rule, solUsd, costPct)?.let { f.add(it) }
            }
            f.lastBornMs = newest
        }
    }

    /** The proven nominee with the highest lower bound, as the [Result] the sniper trades (its evidence: the mean without its best launch, and the SE). */
    @Synchronized internal fun forwardProven8856(minDelayMs: Long = ARM_MIN_DELAY_MS_8748): Result? =
        forward8856.values.filter { forwardProves8856(it, minDelayMs) }.maxByOrNull { it.mean - FORWARD_Z_8856 * it.se }?.let { f ->
            Result(f.rule, f.n, f.mean, f.se, f.wins.toDouble() / f.n, f.twoX.toDouble() / f.n, f.tenX.toDouble() / f.n, Double.NaN, f.exBest, f.se)
        }

    private fun forwardFile8856(): java.io.File? = try {
        com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, "launch_forward_8856.json") }
    } catch (_: Throwable) { null }

    @Synchronized internal fun encodeForward8856(): String = org.json.JSONArray().also { a -> forward8856.values.forEach { f ->
        a.put(org.json.JSONObject().put("cap", f.rule.capUsd).put("buys", f.rule.minBuys).put("takeX", f.rule.takeX).put("stop", f.rule.stopPct)
            .put("ladder", f.rule.ladder.name).put("delay", f.rule.delayMs).put("total", f.rule.totalBuys).put("at", f.nominatedAtMs)
            .put("n", f.n).put("sum", f.sum).put("sq", f.sq).put("best", if (f.best.isFinite()) f.best else 0.0).put("wins", f.wins)
            .put("twoX", f.twoX).put("tenX", f.tenX).put("born", f.lastBornMs))
    } }.toString()

    @Synchronized internal fun decodeForward8856(raw: String?) {
        if (raw.isNullOrBlank()) return
        val a = org.json.JSONArray(raw)
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val ladder = try { Ladder.valueOf(o.optString("ladder")) } catch (_: Throwable) { continue }
            val rule = Rule(o.optDouble("cap"), o.optInt("buys"), o.optDouble("takeX"), o.optDouble("stop"), ladder, o.optLong("delay"), o.optInt("total"))
            val n = o.optInt("n"); val sum = o.optDouble("sum"); val sq = o.optDouble("sq")
            if (!(rule.capUsd > 0.0) || n < 0 || !sum.isFinite() || !sq.isFinite() || sq < 0.0 || forward8856.size >= MAX_NOMINEES_8856) continue
            forward8856[rule.id] = Forward8856(rule, o.optLong("at")).also { f ->
                f.n = n; f.sum = sum; f.sq = sq; f.best = if (n > 0) o.optDouble("best") else Double.NEGATIVE_INFINITY
                f.wins = o.optInt("wins").coerceIn(0, n); f.twoX = o.optInt("twoX").coerceIn(0, n); f.tenX = o.optInt("tenX").coerceIn(0, n)
                f.lastBornMs = maxOf(o.optLong("born"), f.nominatedAtMs)
            }
        }
    }

    private fun restoreForward8856() {
        if (forwardRestored8856) return
        val f = forwardFile8856() ?: return
        forwardRestored8856 = true
        try { if (f.exists()) decodeForward8856(f.readText()) } catch (_: Throwable) {}
    }

    private fun saveForward8856() {
        val f = forwardFile8856() ?: return
        try { val tmp = java.io.File(f.parentFile, f.name + ".tmp"); tmp.writeText(encodeForward8856()); if (!tmp.renameTo(f)) tmp.delete() } catch (_: Throwable) {}
    }

    /** The report: every nominee's forward record, most entries first. */
    @Synchronized internal fun forwardLine8856(minDelayMs: Long = LaunchSniper8748.requiredDelayMs8749()): String = "forward8856{" + forward8856.values.sortedByDescending { it.n }.joinToString(" | ") { f ->
        "${f.rule.id} n${f.n} mean${if (f.mean.isFinite()) "%+.1f".format(f.mean) else "-"}±${if (f.se.isFinite()) "%.1f".format(f.se) else "-"}% " +
            "exBest${if (f.exBest.isFinite()) "%+.1f".format(f.exBest) else "-"}% win${if (f.n > 0) f.wins * 100 / f.n else 0}% 2x+${if (f.n > 0) f.twoX * 100 / f.n else 0}% " +
            (if (forwardProves8856(f, minDelayMs)) "PROVEN" else "watching")
    }.ifBlank { "-" } + "}"

    internal fun resetForwardForTest8856() = synchronized(this) { forward8856.clear(); forwardRestored8856 = true }

    /** Pure: the rule the sniper watches in shadow while none is proven: the best one it could trade, by the same order. */
    internal fun shadowOf8748(results: List<Result>, minDelayMs: Long = ARM_MIN_DELAY_MS_8748): Result? = results.firstOrNull {
        it.rule.ladder == Ladder.DOCTRINE && it.rule.delayMs >= maxOf(ARM_MIN_DELAY_MS_8748, minDelayMs) && it.n >= MIN_N
    }

    /**
     * One completed grading pass. Forward records are detached while their owner holds its monitor; no live read
     * consults that mutable book. Every distinct graded delay has its already-selected winner, using the unchanged
     * replay-before-forward policy and each source's original ranking. A changing measured delay only selects among
     * those grades; it neither retrains nor borrows a faster rule's return.
     */
    internal class ProofSet9047(val generation: Long, replayResults: List<Result>, forwardRecords: List<Forward8856>) {
        private val delays: LongArray
        private val proven: Array<Result?>
        private val shadow: Array<Result?>

        init {
            val replay = replayResults.toList()
            val forward = forwardRecords.filter { forwardProves8856(it) }.map { f ->
                Result(f.rule, f.n, f.mean, f.se, f.wins.toDouble() / f.n, f.twoX.toDouble() / f.n,
                    f.tenX.toDouble() / f.n, Double.NaN, f.exBest, f.se)
            }
            delays = (replay.asSequence() + forward.asSequence()).map { it.rule.delayMs }
                .filter { it >= ARM_MIN_DELAY_MS_8748 }.distinct().sorted().toList().toLongArray()
            proven = arrayOfNulls(delays.size)
            shadow = arrayOfNulls(delays.size)
            for (i in delays.indices) {
                val need = delays[i]
                proven[i] = provenOf8748(replay, need) ?: forward.filter { it.rule.delayMs >= need }
                    .maxByOrNull { it.mean - FORWARD_Z_8856 * it.se }
                shadow[i] = shadowOf8748(replay, need)
            }
        }

        /** First graded boundary at or beyond the current need; allocation-free and independent of the worker. */
        private fun indexAt(requiredDelayMs: Long): Int {
            val need = maxOf(ARM_MIN_DELAY_MS_8748, requiredDelayMs)
            var lo = 0
            var hi = delays.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (delays[mid] < need) lo = mid + 1 else hi = mid
            }
            return lo
        }

        fun provenAt(requiredDelayMs: Long): Result? = proven.getOrNull(indexAt(requiredDelayMs))
        fun shadowAt(requiredDelayMs: Long): Result? = shadow.getOrNull(indexAt(requiredDelayMs))
    }

    /**
     * V5.0.8825 §THE_BOT_LOOKS_WHERE_THE_MONEY_IS — the clean-epoch decisions (1,734 coins in 12 h): 973 were under a $5k cap
     * and 24 s old (median), fed by the new-token stream; 157 were $10-30k, and those a median 6 minutes old. The coins the
     * owner trades (crossing $10k with buyers behind them) were barely in front of the decision loop, so no label, cell or
     * learner ever measured them, and the sniper only puts a crosser on the watchlist once a rule is ARMED: before proof,
     * nothing looks; without looking, nothing is proven. [attentionOf8825] names the best graded rule of the cumulative family
     * (n >= MIN_N; the replay's own order); LaunchSniper8748 puts every coin meeting its TRIGGER on the watchlist to be
     * decided on and labelled like any other. No evidence is served for it and it buys nothing by itself.
     */
    internal fun attentionOf8825(results: List<Result>): Result? = results.filter {
        it.rule.totalBuys > 0 && it.n >= MIN_N && it.exTop3.isFinite() && it.exTop3Se.isFinite()
    }.maxByOrNull { it.exTop3 - it.exTop3Se }
    @Volatile private var attention: Result? = null
    /** LaunchSniper8748: the trigger whose crossers are watched (V5.0.8825), or null before the family is graded. */
    fun attention8825(): Result? = attention

    @Volatile private var last: List<Result> = emptyList()
    @Volatile private var publishedProofs9047 = ProofSet9047(0L, emptyList(), emptyList())
    @Volatile private var lastRunMs = 0L
    @Volatile private var status = "not-run"
    private val running = AtomicBoolean(false)
    private val exec = com.lifecyclebot.util.AppDispatchers.lowPriorityResearch

    /** Select from the last completed grades at the latency the bot has now, not only when the replay last ran. */
    fun proven8748(minDelayMs: Long = LaunchSniper8748.requiredDelayMs8749()): Result? = publishedProofs9047.provenAt(minDelayMs)
    /** V5.0.8756 — the last run's graded rules (the Lab's ladder comparison). */
    internal fun results8756(): List<Result> = last
    fun shadow8748(minDelayMs: Long = LaunchSniper8748.requiredDelayMs8749()): Result? = publishedProofs9047.shadowAt(minDelayMs)

    @Synchronized internal fun publishProofs9047(results: List<Result>) {
        publishedProofs9047 = ProofSet9047(publishedProofs9047.generation + 1L, results, forward8856.values.toList())
    }

    /**
     * V5.0.9357 — 5.0.9352, 1,226 s up: `launchReplay last=67251MB/1127409ms/cpu67044ms`. [RUN_EVERY_MS] was counted from the
     * START of a run, so a run that took 18.8 minutes was followed by the next 11 minutes after it ended: the replay held the
     * batch turn for most of every half hour. Pure: the gap is counted from the later of the start and the END of the run.
     * Each run replays the same launches against the same rules and publishes the same proofs as before.
     */
    internal fun nextGapStart9357(startedMs: Long, endedMs: Long): Long = maxOf(startedMs, endedMs)

    /**
     * V5.0.9581 §THE_REPLAY_STARTS_ITSELF — the replay's only start was [statusLine8744], i.e. the operator opening the
     * report. The five saved reports of 14 and 15 Dec (each taken 6 to 13 minutes after the app started) all read
     * `launchReplay8744[not-run` and `runnerModel8861[not-run`: in a process nobody opened a report in, no launch was ever
     * replayed, so everything fed from here (the runner model's rows, the launch-age head, each lane's exit grade, the chart
     * library's path shelf, the proofs the launch sniper reads) learnt only after a report, from that one pass.
     *
     * The bot's loop now calls [tick9581] every cycle (BotService.botLoop), and the report calls the same function: one
     * start, two callers. Between runs it costs the loop two reads. A run is due [RUN_EVERY_MS] after the last one ended
     * (§9357), and is held, not spent, while memory pressure is HARD or CRITICAL (the rule the live learners are held by,
     * EngineBudget9133.memoryHard9581) — the report used to start it whatever the heap. What a run computes and publishes is
     * unchanged. Pure: null = start now, else why not.
     */
    internal fun holdReason9581(sinceLastMs: Long, running: Boolean, memoryHard: Boolean): String? = when {
        running -> "running"
        sinceLastMs < RUN_EVERY_MS -> "not due"
        memoryHard -> "memory"
        else -> null
    }

    /**
     * V5.0.9581 — a pass that found no SOL price replayed nothing, yet spent the whole [RUN_EVERY_MS] gap (the loop's first
     * cycles come before the first price, which the report, opened minutes later, never met). Such a pass is due again
     * [RETRY_NO_PRICE_MS_9581] after it ended; a pass that replayed keeps §9357's gap. Pure: [gapStartMs] is §9357's answer.
     */
    internal fun retryAfterNoPrice9581(gapStartMs: Long): Long = gapStartMs - RUN_EVERY_MS + RETRY_NO_PRICE_MS_9581
    internal const val RUN_EVERY_MS_9581 = RUN_EVERY_MS
    internal const val RETRY_NO_PRICE_MS_9581 = 60_000L

    @Volatile private var startedMs9581 = 0L
    @Volatile private var endedMs9581 = 0L
    private val loopStarts9581 = AtomicLong(); private val readerStarts9581 = AtomicLong(); private val heldForMemory9581 = AtomicLong()

    /**
     * V5.0.9730 — the replay is 48 hours of old launches; nothing a live decision needs waits on it. On 5.0.9729 it ran in the same
     * first three minutes as the loads the lanes do need, while memory was being taken at 7.5-10.6 GB a minute (2.3-4.8 later).
     * Live, its first pass now waits until the bot has been trading for [SETTLE_MS_9730]; later passes keep their schedule. Pure.
     */
    internal fun settles9730(sinceFirstTickMs: Long, live: Boolean): Boolean = live && sinceFirstTickMs < SETTLE_MS_9730
    internal const val SETTLE_MS_9730 = 8L * 60_000L
    @Volatile private var firstTickMs9730 = 0L

    /** Start a pass when one is due; never blocks the caller. [byReader] = the report's status line asked, not the loop. */
    fun tick9581(nowMs: Long = System.currentTimeMillis(), byReader: Boolean = false) {
        if (running.get() || nowMs - lastRunMs < RUN_EVERY_MS) return
        if (firstTickMs9730 == 0L) firstTickMs9730 = nowMs
        val live9730 = try { com.lifecyclebot.engine.RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }
        // V5.0.9954 — the report's ask waits for the settle too: on 5.0.9951 (474 s, LIVE) the report started the replay
        //    (start9581 byReport=1) inside the first eight minutes, while 22.9 GB was allocated and GC took 190 s of the 474.
        if (settles9730(nowMs - firstTickMs9730, live9730)) return
        val hard = try { com.lifecyclebot.engine.EngineBudget9133.memoryHard9581() } catch (_: Throwable) { false }
        if (holdReason9581(nowMs - lastRunMs, false, hard) != null) { heldForMemory9581.incrementAndGet(); return }
        if (start8744(nowMs)) (if (byReader) readerStarts9581 else loopStarts9581).incrementAndGet()
    }

    /** Pure: the start's own words on the status line. */
    internal fun startLine9581(nowMs: Long, running: Boolean, startedMs: Long, endedMs: Long, loop: Long, reader: Long, held: Long): String =
        "start9581{byLoop=$loop byReport=$reader heldForMemory=$held " + when {
            running -> "running=${((nowMs - startedMs) / 1000L).coerceAtLeast(0L)}s"
            endedMs > 0L -> "lastEnded=${((nowMs - endedMs) / 1000L).coerceAtLeast(0L)}s ago"
            else -> "never ended"
        } + "}"

    /** One pass on the replay's own thread. False when one is already running or none is due. */
    private fun start8744(nowMs: Long): Boolean {
        if (nowMs - lastRunMs < RUN_EVERY_MS || !running.compareAndSet(false, true)) return false
        lastRunMs = nowMs
        startedMs9581 = nowMs
        exec.execute {
            var replayed9581 = true
            try {
                val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
                if (!(solUsd > 0.0)) { status = "no SOL price"; replayed9581 = false; return@execute }
                // V5.0.9035 — the 30 s CPU sample taken with the 26 Nov 23:38 report: this thread used 6.6 s of CPU, more than any
                // job the meter knew (it trains the runner model's trees, 3.7 s, and replays 1,750 launches against 1,509 rules),
                // and it was neither measured nor in the batch turn (§9033). It is now both: it runs when no other batch job
                // does, and its cost is on the job-cost line. Its thread was already at the lowest priority.
                com.lifecyclebot.engine.JobCost8813.measureBackground8817("launchReplay") {
                    // V5.0.9133 — the engines this replay feeds run on it only when armed / proven, or while charging and the
                    // loop keeps up (EngineBudget9133); the runner model (armed) and the lane exit grade always run
                    val budget = com.lifecyclebot.engine.EngineBudget9133
                    val ageOn9133 = budget.mayRun9133("launchAge9073"); val shapeOn9133 = budget.mayRun9133("colourShape8807")
                    val set = ArrayList<Path8748>()
                    val mints8888 = ArrayList<String>()   // V5.0.8888 — the launch each path is, for the lane exit grade
                    var spikes = 0L; var liveN = 0
                    val walletNames = ArrayList<String>()
                    // V5.0.9575 — the cost and the delay are read before the launches (they depend on neither), so the chart library's
                    // path shelf labels each launch with them as it passes
                    val cost = costPct9573(solUsd)   // V5.0.9573 — the one definition (the branch's own copy of this expression)
                    val need = try { LaunchSniper8748.requiredDelayMs8749() } catch (_: Throwable) { ARM_MIN_DELAY_MS_8748 }
                    val pathOn9575 = budget.mayRun9133("pathShelf9575")
                    LaunchHour8628.forEachLaunch8756(nowMs, MAX_LAUNCHES, LIVE_LAG_MS_8748, walletNames) { r ->
                        com.lifecyclebot.engine.JobCost8813.cooperate9043()
                        val x = clean8748(r.t, r.p, r.buy, r.live, r.sol, r.wallet, r.bornMs); spikes += x.spikes
                        if (x.live.any { it }) liveN++
                        set.add(x); mints8888.add(r.mint)
                        // V5.0.8861 — a launch that crossed the floor and whose hold window is over becomes one kept row of the runner model
                        try { RunnerModel8861.onLaunch8861(r, solUsd, nowMs) } catch (_: Throwable) {}
                        // V5.0.9073 — and, at each early age of its life, rows of the launch-age head
                        if (ageOn9133) try { LaunchAge9073.onLaunch9073(r, x, nowMs) } catch (_: Throwable) {}
                        // V5.0.8822 — every completed launch hour is also one chart for the colour/shape setup learner
                        if (shapeOn9133) try { com.lifecyclebot.engine.chart.ColourShape8807.learnLaunch8822(r.mint, r.bornMs, x.t, x.p, x.sol, nowMs) } catch (_: Throwable) {}
                        // V5.0.9575 — and one named coin on the chart library's path shelf, read from its first seconds
                        if (pathOn9575) try { com.lifecyclebot.engine.chart.ChartReader7950.learnLaunch9575(r.mint, r.bornMs, x.t, x.p, x.buy, x.sol, cost, need, SIZE_SOL_8748, nowMs) } catch (_: Throwable) {}
                    }
                    if (pathOn9575) try { com.lifecyclebot.engine.chart.ChartReader7950.finishPass9575(cost, need, SIZE_SOL_8748) } catch (_: Throwable) {}
                    val res = evaluate8748(set, solUsd, cost, rulesFor8829(need))   // V5.0.8829 — and at the latency the bot has
                    val watched = shadowOf8748(res, need)
                    last = res; attention = attentionOf8825(res)
                    // V5.0.8856 — the watched rule is graded forward, on launches born after it was named, with no window
                    try {
                        restoreForward8856(); watched?.rule?.let { nominate8856(it, nowMs) }
                        gradeForward8856(set, solUsd, cost, nowMs); saveForward8856()
                        publishProofs9047(res)
                    } catch (_: Throwable) {}
                    // V5.0.8788 — the ladders on the same launches as the rule the sniper watches (or the best graded one)
                    (watched ?: res.firstOrNull { it.n >= MIN_N })?.rule?.let { base ->
                        try { paired = pairedLadders8788(set, base, solUsd, cost); pairedBase = base } catch (_: Throwable) {}
                    }
                    // V5.0.9360 — and on the broadest graded trigger, so the exits are compared on the most launches the run has
                    broadBase9360(res)?.let { base ->
                        try { pairedBroad9360 = pairedLadders8788(set, base, solUsd, cost); pairedBroadBase9360 = base } catch (_: Throwable) {}
                    }
                    if (budget.mayRun9133("baseFamily8754")) try { BaseFamily8754.evaluate8754(set, solUsd, cost, need) } catch (_: Throwable) {}   // V5.0.8754 the base family, same paths
                    if (budget.mayRun9133("smartMoney8756")) try { SmartMoney8756.evaluate8756(set, walletNames, cost, need) } catch (_: Throwable) {}            // V5.0.8756 the wallets, same paths
                    if (budget.mayRun9133("signalReplay8828")) try { SignalReplay8828.evaluate8828(set, solUsd, cost, need) } catch (_: Throwable) {}              // V5.0.8828 the owner's signals, same paths
                    try { RunnerModel8861.evaluate8861(cost, need, nowMs) } catch (_: Throwable) {}                       // V5.0.8861 the runner model, the same launches on their whole tape
                    if (ageOn9133) try { LaunchAge9073.evaluate9073(solUsd, cost, need, nowMs) } catch (_: Throwable) {}                 // V5.0.9073 the launch-age head, same launches at fixed ages
                    try { LaneExitGrade8888.evaluate8888(set, mints8888, LaunchHour8628.firstDecisions8888(nowMs, mints8888), nowMs) } catch (_: Throwable) {}  // V5.0.8888 each doctrine lane's give-back, same launches (8894: read by mint)
                    paths8755 = set; solUsd8755 = solUsd; cost8755 = cost
                    val births = try { LaunchHour8628.births8749(nowMs) } catch (_: Throwable) { -1 }
                    status = "ran births48h=$births launches>=3prints=${set.size} withLivePrints=$liveN needDelay=${need / 1000}s spikesDropped=$spikes solUsd=${"%.0f".format(solUsd)} cost=${"%.1f".format(cost)}%"
                }
            } catch (t: Throwable) { status = "failed:${t.javaClass.simpleName}" } finally {
                lastRunMs = nextGapStart9357(lastRunMs, System.currentTimeMillis())   // V5.0.9357 — the gap runs from the END of a run
                if (!replayed9581) lastRunMs = retryAfterNoPrice9581(lastRunMs)   // V5.0.9581 — a pass with no SOL price replayed nothing
                endedMs9581 = System.currentTimeMillis()
                running.set(false)
            }
        }
        return true
    }

    /** V5.0.8788 — one ladder against DOCTRINE on the same launches: entries, mean per-launch difference (points), its SE. */
    data class Paired8788(val ladder: Ladder, val n: Int, val meanDiff: Double, val se: Double) {
        /** Beats (or loses to) DOCTRINE by more than two SEs of the paired difference, on at least [PROVEN_MIN_N_8748] launches. */
        val verdict: String get() = when {
            n < PROVEN_MIN_N_8748 || !se.isFinite() -> "thin"
            meanDiff - 2.0 * se > 0.0 -> "BEATS_DOCTRINE"
            meanDiff + 2.0 * se < 0.0 -> "WORSE"
            else -> "same"
        }
    }

    /**
     * V5.0.8788 — pure: every ladder run on the SAME launches as [base] (its trigger, take, stop and delay), each compared with
     * DOCTRINE launch by launch. Ranking ladders by their own ex-top-3 means compared different noise: 8757 read DOCTRINE
     * -1.5 ± 5.2 against MOONBAG +9.4 ± 8.6 and could not say which exit keeps more. The paired difference cancels the coin
     * (the 8757 launch export, offline: ladder differences of 0-3 points at ±1-1.5, none past two SEs).
     */
    internal fun pairedLadders8788(launches: List<Path8748>, base: Rule, solUsd: Double, costPct: Double): List<Paired8788> {
        val diffs = Ladder.values().associateWith { ArrayList<Double>() }
        for (x in launches) {
            if (x.t.isEmpty()) continue
            val trig = trigger8748(x, base.capUsd, base.minBuys, solUsd, base.totalBuys)
            if (trig < 0) continue
            val d = run8748(x, trig, base.copy(ladder = Ladder.DOCTRINE), costPct) ?: continue
            for (l in Ladder.values()) if (l != Ladder.DOCTRINE) run8748(x, trig, base.copy(ladder = l), costPct)?.let { diffs.getValue(l).add(it - d) }
        }
        return diffs.filterKeys { it != Ladder.DOCTRINE }.map { (l, v) ->
            if (v.size < 2) Paired8788(l, v.size, Double.NaN, Double.NaN) else {
                val m = v.average(); val sd = kotlin.math.sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1))
                Paired8788(l, v.size, m, sd / kotlin.math.sqrt(v.size.toDouble()))
            }
        }
    }

    @Volatile private var paired: List<Paired8788> = emptyList()
    @Volatile private var pairedBase: Rule? = null

    /** V5.0.8788 — the last run's paired ladder comparison as a report line. */
    internal fun pairedLine8788(): String = "pairedLadders{" + (pairedBase?.let { b ->
        "on ${b.id.substringBefore(" ${b.ladder}")} +${b.delayMs / 1000}s vs DOCTRINE: " + paired.joinToString(" ") {
            "${it.ladder}=${if (it.meanDiff.isFinite()) "%+.1f".format(it.meanDiff) else "-"}±${if (it.se.isFinite()) "%.1f".format(it.se) else "-"}/n${it.n}/${it.verdict}"
        }
    } ?: "-") + "}"

    /**
     * V5.0.9360 — owner, 10 Dec 10:27: "do all 6" (issue 6: the bot trades worse than when it won big). The paired comparison
     * ran on the sniper's watched rule only: 03:42 report `on cap$15k buys>=15 tp5x stop20% +20s vs DOCTRINE: ...
     * LIFECYCLE=-2.3±4.5/n77/thin`, too few launches to separate exits. It also runs on the graded DOCTRINE rule with the
     * most launches, beside it. Pure: that rule (null when none has [MIN_N]).
     */
    internal fun broadBase9360(results: List<Result>): Rule? =
        results.filter { it.rule.ladder == Ladder.DOCTRINE && it.n >= MIN_N }.maxByOrNull { it.n }?.rule

    @Volatile private var pairedBroad9360: List<Paired8788> = emptyList()
    @Volatile private var pairedBroadBase9360: Rule? = null

    /** V5.0.9360 — the broad paired comparison as a report line. */
    internal fun pairedBroadLine9360(): String = "pairedBroad9360{" + (pairedBroadBase9360?.let { b ->
        "on ${b.id.substringBefore(" ${b.ladder}")} +${b.delayMs / 1000}s vs DOCTRINE: " + pairedBroad9360.joinToString(" ") {
            "${it.ladder}=${if (it.meanDiff.isFinite()) "%+.1f".format(it.meanDiff) else "-"}±${if (it.se.isFinite()) "%.1f".format(it.se) else "-"}/n${it.n}/${it.verdict}"
        }
    } ?: "-") + " rule=R10_LINE is DOCTRINE plus the live sub-2x line; a ladder BEATS_DOCTRINE past two SEs on n>=100}"

    /** V5.0.8756 — pure: each exit ladder's best rule (n >= MIN_N, by the ex-top-3 mean less its SE): which exit keeps more of a run. */
    internal fun ladderLine8756(results: List<Result>): String = "ladders{" + Ladder.values().joinToString(" ") { l ->
        val b = results.filter { it.rule.ladder == l && it.n >= MIN_N && it.exTop3.isFinite() && it.exTop3Se.isFinite() }
            .maxByOrNull { it.exTop3 - it.exTop3Se }
        "$l=" + (b?.let { "exTop3${"%+.1f".format(it.exTop3)}±${"%.1f".format(it.exTop3Se)}%/10x+${"%.1f".format(it.tenX * 100)}%/n${it.n}" } ?: "-")
    } + "}"

    /**
     * V5.0.8824 — the cumulative family beside the window-only rules: the best graded rule (n >= MIN_N) of each, ranked by
     * the ex-top-3 mean less its SE, so the report says which way of choosing the crossers holds on this phone's launches.
     */
    internal fun totalLine8824(results: List<Result>): String {
        fun best(cum: Boolean) = results.filter { (it.rule.totalBuys > 0) == cum && it.n >= MIN_N && it.exTop3.isFinite() && it.exTop3Se.isFinite() }
            .maxByOrNull { it.exTop3 - it.exTop3Se }
        fun fmt(r: Result?) = r?.let { "${it.rule.id} n${it.n} mean${"%+.1f".format(it.mean)}% exTop3${"%+.1f".format(it.exTop3)}±${"%.1f".format(it.exTop3Se)}%" } ?: "-"
        return "cumulative8824{best=${fmt(best(true))} vsWindowOnly=${fmt(best(false))}}"
    }

    private fun line(r: Result): String =
        "${r.rule.id} n${r.n} med${"%+.0f".format(r.median)}% mean${"%+.0f".format(r.mean)}% exTop3${"%+.1f".format(r.exTop3)}±${"%.1f".format(r.exTop3Se)}% " +
            "win${(r.win * 100).toInt()}% 2x+${(r.twoX * 100).toInt()}% 10x+${"%.1f".format(r.tenX * 100)}% 50x+${"%.1f".format(r.fiftyX * 100)}%"

    fun statusLine8744(): String {
        val now9581 = System.currentTimeMillis()
        tick9581(now9581, byReader = true)   // V5.0.9581 — the same start the loop calls; the report is no longer the only one
        val start9581 = startLine9581(now9581, running.get(), startedMs9581, endedMs9581, loopStarts9581.get(), readerStarts9581.get(), heldForMemory9581.get())
        val need = LaunchSniper8748.requiredDelayMs8749()
        val proofs = publishedProofs9047
        val proven = proofs.provenAt(need)
        val shadow = proofs.shadowAt(need)
        val top = last.take(5).joinToString(" · ") { line(it) }.ifBlank { "-" }
        return "launchReplay8744[$status rules=${GRID.size} $start9581 ${ReplayLaunches9999.line9999()} proven{${proven?.let { line(it) } ?: "none"}} ${ladderLine8756(last)} ${pairedLine8788()} ${pairedBroadLine9360()} " +
            "${totalLine8824(last)} ${forwardLine8856(need)} " +
            "shadow{${shadow?.let { line(it) } ?: "none"}} best{$top} rule=live prints only, spikes dropped, fills at the curve after " +
            "the latency, ranked by the mean without each rule's 3 best launches; proven = DOCTRINE ladder, >=${ARM_MIN_DELAY_MS_8748 / 1000}s, " +
            "n>=$PROVEN_MIN_N_8748, ex-top-3 mean - SE > 0 on the 48 h window, or the watched rule's forward record " +
            "(launches born after it was named): mean - 2 SE > 0 and positive without its best launch]"
    }
}
