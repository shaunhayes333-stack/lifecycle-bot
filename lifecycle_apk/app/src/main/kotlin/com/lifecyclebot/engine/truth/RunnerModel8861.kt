package com.lifecyclebot.engine.truth

import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.truth.LaunchReplay8744.Ladder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8861 §THE_RUNNER_MODEL — owner: "what can we do to exponentially boost edge and its forward predictive stack?" ...
 * "cool do that"; and "watch them cross a 5k floor price and make a decision earlier"; "runners caught and held".
 *
 * What the phone had at the floor cross was a handful of rules ("3 buys in the last minute"). What separates the launches
 * that run is how the tape is ACCELERATING into the cross: in the owner's 7,617 first looks the top fifth by volume
 * acceleration ran +50 % 13.0 % of the time against a 4.5 % base, run-up from the low 10.8 %, transaction velocity 8.9 %,
 * new-buyer velocity 8.7 % — columns the edge model saw on 4 to 9 % of decisions, because they were read from a tape that
 * only follows watched coins.
 *
 * This model reads them from the launch tape itself (LaunchHour8628: every witnessed pump.fun print), at the one moment
 * FloorWatch8856 already decides on: the live print that takes the curve to $5,000.
 *  - ROWS: for every stored launch that crossed the floor, [features8861] of its live prints up to the cross, and what
 *    buying it returned — entered where the curve stood after the bot's latency, the live DOCTRINE ladder, a
 *    [STOP_PCT_8861] % stop, cost — with [doubled8861]: did it double before that stop. The exit is graded on the WHOLE
 *    tape the phone holds for the coin ([HOLD_MS_8861], LaunchHour8628.tail8861), not cut at the hour. A row is written once
 *    the hold window is complete and is KEPT (runner_rows_8861.bin): the training set outlives the tape's 48 hours and grows
 *    for as long as the bot runs.
 *  - MODEL: TreeRanker8737's boosted trees fitted to "doubled before the stop". The share it buys ([QUANTILES_8861]) is
 *    chosen the way SmartMoney8756 chooses its variant: fitted on the oldest 60 % of rows, chosen on the next 20 %, read on
 *    the newest 20 %.
 *  - PROOF: forward only. Every row that arrives is first scored by the model that was fitted WITHOUT it (and only when the
 *    launch is newer than every launch that model saw); the picks' returns are added to a record that is kept. The model
 *    is ARMED on that record alone (this install's own rows only — V5.0.8862: a row another install graded teaches the model
 *    and never enters the record), by the launch replay's own forward bar: [LaunchReplay8744.PROVEN_MIN_N_8748]+ picks, mean
 *    [LaunchReplay8744.FORWARD_Z_8856] standard errors above zero, still positive without its best pick. All crossers are
 *    recorded beside the picks, so the lift is read against buying every cross.
 *  - LIVE: the same prints reach [onPrint8861] as they are stored (same price, time, size, side, wallet), so the features at
 *    the live cross are the features a row will have; each run compares them ([parity]). Unarmed, a pick is counted in
 *    shadow. Armed, the pick is market evidence for the coin FloorWatch8856 has just seated (CandidateAdmission8136 market
 *    cell): hard safety, sellability, balance and the economics doors still decide.
 * Nothing is hand-set but the floor (the owner's) and the stop (the replay's watched and best-measured rules').
 */
object RunnerModel8861 {
    /** The stop of the rule the replay watches and of the best rule it has measured (cap $10k, 3 buys, half at 2x, stop 20 %). */
    const val STOP_PCT_8861 = 20.0
    /** The hold is graded over the followed clock's next horizon after the hour. */
    internal const val HOLD_MS_8861 = TrajectoryGrades8851.FOUR_HOURS
    private const val HOUR = 3_600_000L
    /** A launch with more live prints than this before its cross is not scored (live and replay cap the same way). */
    internal const val MAX_PRINTS_8861 = 400
    private const val MAX_ROWS = 12_000
    private const val MAX_LIVE_MINTS = 1_500
    private const val EVIDENCE_TTL_MS = 3L * 60_000L
    private const val FILE = "runner_rows_8861.bin"
    private const val MAGIC = 0x52_4D_38_36   // "RM86"
    /** V5.0.8862 — the same file with each row's origin (this install's, or another's). */
    private const val MAGIC_8862 = 0x52_4D_38_37
    private const val UNNAMED = Int.MIN_VALUE
    /** Two trees' worth of leaves on each side of a split: below this TreeRanker8737 cannot grow a depth-2 tree. */
    internal val MIN_TRAIN_ROWS_8861 = (4 * TreeRanker8737.MIN_LEAF_W).toInt()
    private const val MIN_N_VALID = 30
    /** The share of crosses the model may pass on: it buys the scores above this quantile of its fitted scores. */
    internal val QUANTILES_8861 = listOf(0.5, 0.7, 0.8, 0.9)

    val FEATURES_8861: List<String> = listOf(
        "secsSinceFirstPrint", "prints", "printsPerMin", "buyTxShare", "netSolShare", "buySol", "avgBuySol", "uniqueBuyers",
        "largestBuyerShare", "top3BuyerShare", "repeatBuyerShare", "earlyBuyShare3s", "runupFromLow", "fromPeak",
        "ret10s", "ret30s", "ret60s", "buys10s", "buys30s", "buys60s", "txAccel", "volAccel", "newBuyers60s", "sellSolShare60s")

    /** [mine]: graded by this install from its own tape; false for a row another install graded (V5.0.8862, HiveRunnerRows8862). */
    class Row(val mint: String, val bornMs: Long, val x: DoubleArray, val doubled: Boolean, val net: Double, val pastHour: Boolean,
              val mine: Boolean = true)

    internal class Record { var n = 0; var sum = 0.0; var sq = 0.0; var best = Double.NEGATIVE_INFINITY; var wins = 0; var twoX = 0
        fun add(v: Double) { n++; sum += v; sq += v * v; if (v > best) best = v; if (v > 0.0) wins++; if (v >= 100.0) twoX++ }
        val mean: Double get() = if (n > 0) sum / n else Double.NaN
        val se: Double get() = if (n > 1) kotlin.math.sqrt(((sq - n * mean * mean) / (n - 1)).coerceAtLeast(0.0) / n) else Double.NaN
        val exBest: Double get() = if (n > 1) (sum - best) / (n - 1) else Double.NaN
    }

    // ── pure ──

    /** Pure: the first of the first [n] prints at or above [floorPriceSol]; -1 when none. */
    fun cross8861(p: DoubleArray, n: Int, floorPriceSol: Double): Int {
        for (i in 0 until minOf(n, p.size)) if (p[i] >= floorPriceSol) return i
        return -1
    }

    /**
     * Pure: the tape as it stands at the cross — the first [n] prints (live, in time order; print n-1 is the cross): times
     * [t] (ms, any origin), prices [p], SOL sizes [sol], sides [buy] and buyer keys [wallet] ([UNNAMED] = the feed named none).
     * A reading that cannot be made (no print that far back, no buy to divide by) is NaN, never 0.
     */
    fun features8861(t: LongArray, p: DoubleArray, sol: DoubleArray, buy: BooleanArray, wallet: IntArray, n: Int): DoubleArray {
        val c = n - 1
        val tc = t[c]; val t0 = t[0]
        var buys = 0; var buySol = 0.0; var sellSol = 0.0; var early = 0.0
        var low = Double.POSITIVE_INFINITY; var peak = 0.0
        var b10 = 0; var b30 = 0; var b60 = 0; var bPrev30 = 0; var v30 = 0.0; var vPrev30 = 0.0; var sell60 = 0.0; var all60 = 0.0
        val bySol = HashMap<Int, Double>(); val byCount = HashMap<Int, Int>(); val firstBuy = HashMap<Int, Long>()
        for (i in 0..c) {
            val px = p[i]; val v = if (sol[i].isFinite() && sol[i] > 0.0) sol[i] else 0.0
            if (px < low) low = px
            if (px > peak) peak = px
            val back = tc - t[i]
            if (back < 60_000L) all60 += v
            if (buy[i]) {
                buys++; buySol += v
                if (t[i] - t0 < SmartMoney8756.SNIPER_MS_8860) early += v
                if (back < 10_000L) b10++
                if (back < 30_000L) { b30++; v30 += v } else if (back < 60_000L) { bPrev30++; vPrev30 += v }
                if (back < 60_000L) b60++
                val w = wallet[i]
                if (w != UNNAMED) { bySol[w] = (bySol[w] ?: 0.0) + v; byCount[w] = (byCount[w] ?: 0) + 1; if (w !in firstBuy) firstBuy[w] = t[i] }
            } else {
                sellSol += v
                if (back < 60_000L) sell60 += v
            }
        }
        fun ret(ms: Long): Double {
            var j = -1
            for (i in 0..c) if (t[i] <= tc - ms) j = i else break
            return if (j >= 0 && p[j] > 0.0) p[c] / p[j] - 1.0 else Double.NaN
        }
        fun ratio(a: Double, b: Double): Double = if (b > 0.0) a / b else Double.NaN
        val secs = (tc - t0) / 1000.0
        val shares = bySol.values.sortedDescending()
        return doubleArrayOf(
            secs, n.toDouble(), n / maxOf(secs / 60.0, 1.0 / 60.0), buys.toDouble() / n, ratio(buySol - sellSol, buySol + sellSol), buySol,
            ratio(buySol, buys.toDouble()), bySol.size.toDouble(),
            ratio(shares.firstOrNull() ?: Double.NaN, buySol), ratio(if (shares.isEmpty()) Double.NaN else shares.take(3).sum(), buySol),
            ratio(byCount.values.count { it >= 2 }.toDouble(), byCount.size.toDouble()), ratio(early, buySol),
            if (low > 0.0 && low.isFinite()) p[c] / low - 1.0 else Double.NaN, if (peak > 0.0) p[c] / peak - 1.0 else Double.NaN,
            ret(10_000L), ret(30_000L), ret(60_000L), b10.toDouble(), b30.toDouble(), b60.toDouble(),
            ratio(b30.toDouble(), bPrev30.toDouble()), ratio(v30, vPrev30),
            firstBuy.values.count { tc - it < 60_000L }.toDouble(), ratio(sell60, all60))
    }

    /**
     * Pure: from the entry print [e], did the price reach twice the entry before the stop [stopPx], and before the DOCTRINE
     * time stop ([timeStopMs] without ever making +20 %)? The same order LaunchReplay8744.exitNet8754 applies before its first rung.
     */
    fun doubled8861(t: LongArray, p: DoubleArray, e: Int, stopPx: Double, timeStopMs: Long): Boolean {
        val entry = p[e]; var peak = entry
        for (k in e + 1 until t.size) {
            val px = p[k]
            if (px > peak) peak = px
            if (px >= entry * 2.0 * (1.0 - 1e-9)) return true
            if (px <= stopPx) return false
            if (t[k] - t[e] >= timeStopMs && peak < entry * 1.2) return false
        }
        return false
    }

    /** Pure: the [q]-quantile of [scores] (the lowest score the model still buys). */
    fun quantile8861(scores: DoubleArray, q: Double): Double {
        if (scores.isEmpty()) return Double.NaN
        val s = scores.sortedArray()
        return s[((s.size - 1) * q).toInt().coerceIn(0, s.size - 1)]
    }

    /** Pure: is the forward record [r] proof? The launch replay's forward bar (LaunchReplay8744.forwardProves8856). */
    internal fun proves8861(r: Record): Boolean = r.n >= LaunchReplay8744.PROVEN_MIN_N_8748 && r.mean.isFinite() && r.se.isFinite() &&
        r.mean - LaunchReplay8744.FORWARD_Z_8856 * r.se > 0.0 && r.exBest > 0.0

    private fun fit(rows: List<Row>, atMs: Long): TreeRanker8737.Model = fit9167(rows, atMs, Target9167.DOUBLED)

    /**
     * V5.0.9167 §THE_LEARNER_LEARNS_WHAT_A_TRADE_BANKS — owner, 2 Dec 04:03: "the bot is supposed to be doing this itself in
     * real time. from trade 1"; 03:48: "when I say winners over 1000% I mean the returned profits". The trees were fitted to
     * one question — did the coin double before the stop — while the share bought was chosen on what the picks BANKED
     * ([Row.net]: entry after the bot's latency, the live DOCTRINE ladder, the stop, cost). A coin that doubles then gives it
     * back, and a coin that runs 30x, are the same "1" to that target. Replay of the 822 crosses this model selected (launch
     * tape 30 Nov 02:53 - 2 Dec 02:53, buy 5 s after the cross, live exits, 6.4 % cost): -10.4 % average, median -36 %; the
     * crosses it passed: -8.5 %. The 2 Dec 02:50 test line: picks +2.8 % +- 4.8 vs all -0.4 % +- 3.2.
     *
     * Now the device fits BOTH targets on the same time-ordered split and keeps the one whose validation picks banked more
     * (mean less one SE, the existing chooser): DOUBLED as before, or BANKED = the row's own realised net, clipped to
     * [[BANKED_LO_9167], [BANKED_HI_9167]] % so one 100x coin cannot be the whole fit. Nothing hand-set decides: the
     * device's own rows pick the target, every refit, from the first rows it holds; the forward record and arming rules are
     * unchanged and read whichever model is live.
     */
    enum class Target9167 { DOUBLED, BANKED }
    internal const val BANKED_LO_9167 = -100.0
    internal const val BANKED_HI_9167 = 500.0
    @Volatile private var target9167: Target9167 = Target9167.DOUBLED

    /** Pure: the training target of [r] under [t]. */
    internal fun y9167(r: Row, t: Target9167): Double = when (t) {
        Target9167.DOUBLED -> if (r.doubled) 1.0 else 0.0
        Target9167.BANKED -> (if (r.net.isFinite()) r.net else BANKED_LO_9167).coerceIn(BANKED_LO_9167, BANKED_HI_9167) / 100.0
    }

    private fun fit9167(rows: List<Row>, atMs: Long, t: Target9167): TreeRanker8737.Model =
        TreeRanker8737.train8737(rows.map { it.x }, rows.map { y9167(it, t) }, rows.map { 1.0 }, atMs)

    /** Pure: the (share, target) whose validation picks banked the most, mean less one SE; null when none has enough picks. */
    internal fun choose9167(train: List<Row>, valid: List<Row>, atMs: Long): Pair<Double, Target9167>? {
        if (train.size < MIN_TRAIN_ROWS_8861 || valid.isEmpty()) return null
        var best: Pair<Double, Target9167>? = null; var bestLower = Double.NEGATIVE_INFINITY
        for (t in Target9167.values()) {
            val m = fit9167(train, atMs, t)
            val fitted = DoubleArray(train.size) { m.predict(train[it].x) }
            for (q in QUANTILES_8861) {
                val theta = quantile8861(fitted, q)
                val rec = Record(); for (r in valid) if (m.predict(r.x) >= theta) rec.add(r.net)
                if (rec.n < MIN_N_VALID || !rec.se.isFinite()) continue
                val lower = rec.mean - rec.se
                if (lower > bestLower) { bestLower = lower; best = q to t }
            }
        }
        return best
    }

    /**
     * Pure: the quantile to buy above, chosen on [valid] from a model fitted on [train] (time-ordered): the one whose picks'
     * mean less its SE is highest with at least [MIN_N_VALID] picks; null when none has that many.
     */
    internal fun choose8861(train: List<Row>, valid: List<Row>, atMs: Long): Double? {
        if (train.size < MIN_TRAIN_ROWS_8861 || valid.isEmpty()) return null
        val m = fit(train, atMs)
        val fitted = DoubleArray(train.size) { m.predict(train[it].x) }
        var best: Double? = null; var bestLower = Double.NEGATIVE_INFINITY
        for (q in QUANTILES_8861) {
            val theta = quantile8861(fitted, q)
            val rec = Record(); for (r in valid) if (m.predict(r.x) >= theta) rec.add(r.net)
            if (rec.n < MIN_N_VALID || !rec.se.isFinite()) continue
            val lower = rec.mean - rec.se
            if (lower > bestLower) { bestLower = lower; best = q }
        }
        return best
    }

    // ── the replay's run (LaunchReplay8744's worker) ──

    private class Candidate(val r: LaunchHour8628.Launch8756, val crossT: Long, val crossP: Double, val x: DoubleArray)

    // V5.0.9729 — the feature vectors live outside the heap and are put back when a row is read
    private val NO_DOUBLES_9729 = DoubleArray(0)
    private val rows = NativeRowList9729<Row>(numbers = { it.x },
        strip = { Row(it.mint, it.bornMs, NO_DOUBLES_9729, it.doubled, it.net, it.pastHour, it.mine) },
        fill = { r, x -> Row(r.mint, r.bornMs, x, r.doubled, r.net, r.pastHour, r.mine) })
    private val known = HashSet<String>()
    private val picks = Record(); private val everyCross = Record()
    private var loaded = false
    private val candidates = ArrayList<Candidate>()
    @Volatile private var model: TreeRanker8737.Model? = null
    // Publish model, cutoff and actual readiness together; a feed callback
    // must not read a new model with the previous generation's cutoff.
    private data class LivePolicy9050(val model: TreeRanker8737.Model, val threshold: Double, val publishedAtMs: Long)
    @Volatile private var livePolicy9050: LivePolicy9050? = null
    @Volatile private var theta = Double.NaN
    @Volatile private var quantile = Double.NaN
    @Volatile private var armed = false
    @Volatile private var status = "not-run"
    private var lateRows = 0L; private var spikeCross = 0L; private var overflow = 0L; private var pastHourRows = 0L
    private var fromHive = 0L
    private val hiveInbox = ArrayList<Row>()

    /** HiveRunnerRows8862: this install's own rows born after [afterBornMs], oldest first, at most [limit]. */
    @Synchronized
    internal fun ownRowsAfter8862(afterBornMs: Long, limit: Int, afterMint: String? = null): List<Row> {
        load()
        return rows.filter {
            it.mine && (it.bornMs > afterBornMs ||
                (afterMint != null && it.bornMs == afterBornMs && it.mint > afterMint))
        }.sortedWith(compareBy<Row> { it.bornMs }.thenBy { it.mint }).take(limit)
    }

    @Synchronized
    internal fun hiveRoom8862(): Int = (MAX_ROWS - hiveInbox.size).coerceAtLeast(0)

    /** HiveRunnerRows8862: rows another install graded, for launches this install has no row for. Returns how many were taken. */
    @Synchronized
    internal fun offerHive8862(rs: List<Row>): Int {
        load()
        var n = 0
        val pending = hiveInbox.mapTo(HashSet()) { it.mint }
        for (r in rs) {
            if (r.mine || r.x.size != FEATURES_8861.size || !r.net.isFinite() || r.mint in known || !pending.add(r.mint)) continue
            if (hiveInbox.size >= MAX_ROWS) break
            hiveInbox.add(r); n++
        }
        return n
    }
    private val reordered9494 = AtomicLong()
    private var captured9494 = 0L; private var unmatched9494 = 0L; private var noRate9494 = 0L
    private var paritySame = 0L; private var parityDiffer = 0L; private var parityOtherCross = 0L

    /** The live prints of [r] (first hour, time order) up to and including its floor cross as compact arrays, or null when it never crossed. */
    private fun livePrefix(r: LaunchHour8628.Launch8756): Candidate? {
        val frozen = r.cross9494
        if (frozen != null) {
            val cross = RunnerClock9494.match(frozen, r.bornMs, r.t, r.p, r.live, FEATURES_8861.size, MAX_PRINTS_8861,
                LaunchReplay8744.SUPPLY, FloorWatch8856.FLOOR_CAP_USD_8856)
            if (cross == null) { unmatched9494++; return null }
            captured9494++
            return Candidate(r, cross.offset, cross.price, cross.features)
        }
        // Without a receipt an unpriced earlier live print makes the first crossing unknown.
        // Never substitute the current SOL price or silently move to the next priced tick.
        val idx = IntArray(minOf(r.t.size, MAX_PRINTS_8861 + 1)); var n = 0; var cross = -1
        for (i in r.t.indices) {
            if (!r.live[i] || !(r.p[i] > 0.0)) continue
            if (n >= idx.size) { overflow++; return null }
            idx[n++] = i
            val atRate = r.rates9494?.at(r.bornMs + r.t[i])
            if (atRate == null) { noRate9494++; return null }
            if (r.p[i] * LaunchReplay8744.SUPPLY * atRate >= FloorWatch8856.FLOOR_CAP_USD_8856) { cross = i; break }
        }
        if (cross < 0 || n > MAX_PRINTS_8861) return null
        val t = LongArray(n) { r.t[idx[it]] }; val p = DoubleArray(n) { r.p[idx[it]] }; val v = DoubleArray(n) { r.sol[idx[it]] }
        val b = BooleanArray(n) { r.buy[idx[it]] }; val w = IntArray(n) { r.wallet[idx[it]].let { id -> if (id < 0) UNNAMED else id } }
        return Candidate(r, r.t[cross], r.p[cross], features8861(t, p, v, b, w, n))
    }

    /** LaunchReplay8744's read: one stored launch. Kept for this run when it crossed the floor, its hold window is over and it has no row yet. */
    @Synchronized
    internal fun onLaunch8861(r: LaunchHour8628.Launch8756, solUsd: Double, nowMs: Long) {
        load()
        if (!(solUsd > 0.0) || r.bornMs <= 0L || r.bornMs + HOLD_MS_8861 > nowMs || r.mint in known) return
        livePrefix(r)?.let { candidates.add(it) }
    }

    /** Pure-ish: the row of one candidate on its whole stored tape ([tail]: the prints after the first hour), or null when its cross was a dropped spike. */
    internal fun rowOf8861(mint: String, bornMs: Long, x: DoubleArray, t: LongArray, p: DoubleArray, buy: BooleanArray, live: BooleanArray,
                           tail: Triple<LongArray, DoubleArray, BooleanArray>?, crossT: Long, crossP: Double, delayMs: Long, costPct: Double): Row? {
        val n1 = t.size; val n2 = tail?.first?.size ?: 0
        val path = LaunchReplay8744.clean8748(
            LongArray(n1 + n2) { if (it < n1) t[it] else tail!!.first[it - n1] }, DoubleArray(n1 + n2) { if (it < n1) p[it] else tail!!.second[it - n1] },
            BooleanArray(n1 + n2) { if (it < n1) buy[it] else tail!!.third[it - n1] }, BooleanArray(n1 + n2) { it < n1 && live[it] })
        var trig = -1
        for (k in path.t.indices) if (path.t[k] == crossT && path.p[k] == crossP) { trig = k; break }
        if (trig < 0) return null
        val e = LaunchReplay8744.entryIndex8754(path, trig, delayMs)
        val entry = path.p[e]
        if (!(entry > 0.0)) return null
        val stopPx = entry * (1.0 - STOP_PCT_8861 / 100.0)
        val net = LaunchReplay8744.exitNet8754(path, e, Ladder.DOCTRINE, 2.0, stopPx, LaunchReplay8744.TIME_STOP_MS_8828, costPct) ?: return null
        return Row(mint, bornMs, x, doubled8861(path.t, path.p, e, stopPx, LaunchReplay8744.TIME_STOP_MS_8828), net, n2 > 0)
    }

    /** After the read: write this run's rows, score them forward with the model that never saw them, refit, and read the proof. */
    @Synchronized
    internal fun evaluate8861(costPct: Double, needDelayMs: Long, nowMs: Long) {
        load()
        val delay = maxOf(LaunchReplay8744.ARM_MIN_DELAY_MS_8748, needDelayMs)
        val fresh = ArrayList<Row>()
        for (c in candidates.sortedBy { it.r.bornMs }) {
            val tail = try { LaunchHour8628.tail8861(c.r.mint, c.r.bornMs, HOLD_MS_8861) } catch (_: Throwable) { null }
            val row = rowOf8861(c.r.mint, c.r.bornMs, c.x, c.r.t, c.r.p, c.r.buy, c.r.live, tail, c.crossT, c.crossP, delay, costPct)
            if (row == null) { spikeCross++; continue }
            fresh.add(row)
            liveSeen.remove(c.r.mint)?.let { seen ->   // the features the live path computed at this coin's cross
                if (seen.first != c.r.bornMs + c.crossT) parityOtherCross++
                else if (seen.second.indices.all { i -> same(seen.second[i], c.x[i]) }) paritySame++ else parityDiffer++
            }
        }
        candidates.clear()
        // V5.0.8862 — rows other installs graded join here: they teach the model, they never enter the forward record
        for (r in hiveInbox) if (r.mint !in known && fresh.none { it.mint == r.mint }) fresh.add(r)
        hiveInbox.clear()
        fresh.sortBy { it.bornMs }
        // after a restart the model is refitted from the kept rows first: it is the model the last run left, and saw none of [fresh]
        if (model == null) refit(nowMs)
        // forward: a fresh row newer than everything the fitted model saw is a pick the model made without it
        val policy9050 = livePolicy9050
        val m0 = policy9050?.model; val th0 = policy9050?.threshold ?: Double.NaN
        val newestSeen = rows.maxOfOrNull { it.bornMs } ?: 0L
        for (r in fresh) {
            if (!r.mine) fromHive++
            else if (m0 != null && th0.isFinite() && RunnerResearchContract9050.causalForward(policy9050?.publishedAtMs ?: 0L, newestSeen, HOLD_MS_8861, r.bornMs)) { everyCross.add(r.net); val pk9167 = m0.predict(r.x) >= th0; if (pk9167) picks.add(r.net); note9167(delay, r.net, pk9167) }
            else if (m0 != null) lateRows++
            if (r.pastHour) pastHourRows++
            rows.add(r); known.add(r.mint)
        }
        if (rows.size > MAX_ROWS) { rows.sortBy { it.bornMs }; val drop = rows.size - MAX_ROWS; repeat(drop) { known.remove(rows[it].mint) }; rows.subList(0, drop).clear() }
        refit(nowMs)
        armed = proves8861(picks9167)   // V5.0.9167 — armed only on the record graded at one latency, the live one
        if (fresh.isNotEmpty()) { save(); saveRecord9167() }
        status = "ran rows=${rows.size} new=${fresh.size} doubledBeforeStop=${rows.count { it.doubled }} delay=${delay / 1000}s"
    }

    private fun same(a: Double, b: Double): Boolean = (a.isNaN() && b.isNaN()) || a == b || kotlin.math.abs(a - b) <= 1e-9 * maxOf(1.0, kotlin.math.abs(a), kotlin.math.abs(b))

    /** Fit the model the live path scores with (every row), and choose the share it buys on the time-ordered split. */
    private fun refit(nowMs: Long) {
        if (rows.size < MIN_TRAIN_ROWS_8861) { model = null; livePolicy9050 = null; theta = Double.NaN; quantile = Double.NaN; return }
        rows.sortBy { it.bornMs }
        val a = rows.size * 6 / 10; val b = rows.size * 8 / 10
        // The row's 4h outcome must be knowable at the next cohort's birth.
        // Embargo BOTH the training->validation and validation->test cuts.
        val valStart = rows[a].bornMs
        val testStart = rows[b].bornMs
        val train = rows.subList(0, a).filter { RunnerResearchContract9050.maturedBefore(it.bornMs, HOLD_MS_8861, valStart) }
        val valid = rows.subList(a, b).filter { RunnerResearchContract9050.maturedBefore(it.bornMs, HOLD_MS_8861, testStart) }
        val testTrain = rows.subList(0, b).filter { RunnerResearchContract9050.maturedBefore(it.bornMs, HOLD_MS_8861, testStart) }
        val qt = try { choose9167(train, valid, nowMs) } catch (_: Throwable) { null }   // V5.0.9167 — the share AND the target
        val q = qt?.first
        if (qt != null) target9167 = qt.second
        testLine = if (q == null || testTrain.size < MIN_TRAIN_ROWS_8861) "-" else try {
            val mt = fit9167(testTrain, nowMs, target9167)
            val th = quantile8861(DoubleArray(testTrain.size) { mt.predict(testTrain[it].x) }, q)
            val pick = Record(); val all = Record()
            for (r in rows.subList(b, rows.size)) { all.add(r.net); if (mt.predict(r.x) >= th) pick.add(r.net) }
            "picks ${line(pick)} of all ${line(all)}"
        } catch (_: Throwable) { "-" }
        if (q == null) { model = null; livePolicy9050 = null; theta = Double.NaN; quantile = Double.NaN; return }
        val m = fit9167(rows, nowMs, target9167)
        model = m; quantile = q; theta = quantile8861(DoubleArray(rows.size) { m.predict(rows[it].x) }, q)
        livePolicy9050 = LivePolicy9050(m, theta, System.currentTimeMillis())
    }
    @Volatile private var testLine = "-"

    private fun line(r: Record): String = if (r.n == 0) "n0" else
        "n${r.n}/${"%+.1f".format(java.util.Locale.US, r.mean)}±${if (r.se.isFinite()) "%.1f".format(java.util.Locale.US, r.se) else "-"}%/win${r.wins * 100 / r.n}%/2x+${r.twoX * 100 / r.n}%"

    // ── live ──

    private val emptyTimes9494 = LongArray(0)
    private val emptyNumbers9494 = DoubleArray(0)
    private val emptySides9494 = BooleanArray(0)
    private val emptyIds9494 = IntArray(0)

    private class Buf(val bornMs: Long) {
        var t = LongArray(32); var p = DoubleArray(32); var v = DoubleArray(32); var b = BooleanArray(32); var w = IntArray(32)
        var n = 0; var done = false; var lastSeen = 0L
        fun add(tm: Long, px: Double, sol: Double, isBuy: Boolean, key: Int): Int {
            if (n == t.size) { val m = n * 2; t = t.copyOf(m); p = p.copyOf(m); v = v.copyOf(m); b = b.copyOf(m); w = w.copyOf(m) }
            val prefix = RunnerClock9494.insert(t,p,v,b,w,n,tm,px,sol,isBuy,key)
            n++
            return prefix
        }
        // Retain the completed-mint marker so a second print cannot fire it again.
        fun finish9494() {
            done = true
            t = emptyTimes9494; p = emptyNumbers9494; v = emptyNumbers9494
            b = emptySides9494; w = emptyIds9494
        }
    }
    private class Fire(val atMs: Long)

    private val bufs = ConcurrentHashMap<String, Buf>()
    private val fires = ConcurrentHashMap<String, Fire>()
    /** mint -> (wall-clock time of the live cross print, the features computed there), until the replay writes that coin's row. */
    private val liveSeen = ConcurrentHashMap<String, Pair<Long, DoubleArray>>()
    private val liveCrosses = AtomicLong(); private val shadowPicks = AtomicLong(); private val armedPicks = AtomicLong()
    private val liveOverflow = AtomicLong(); private val served = AtomicLong()

    /**
     * TradeTape8100.launchEvidence8750, beside LaunchHour8628.trade: the print exactly as the tape stores it ([priceSol] is
     * the stored price). Live prints of a pump.fun launch in its first hour are kept until its floor cross, where the model scores it.
     */
    fun onPrint8861(mint: String, eventMs: Long, recvMs: Long, priceSol: Double, sol: Double, isBuy: Boolean, wallet: String) {
        try {
            if (!(priceSol > 0.0) || !priceSol.isFinite() || recvMs - eventMs !in -5_000L..LaunchReplay8744.LIVE_LAG_MS_8748) return
            val s: Buf = bufs[mint] ?: run {
                if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) return
                val born = CanonicalTokenBirthTime7440.peekBirthMs8418(mint, eventMs) ?: return
                if (eventMs - born !in 0L..HOUR) return
                if (bufs.size >= MAX_LIVE_MINTS) bufs.entries.removeIf { recvMs - it.value.bornMs > HOUR || recvMs - it.value.lastSeen > 10L * 60_000L }
                if (bufs.size >= MAX_LIVE_MINTS) return
                bufs.computeIfAbsent(mint) { Buf(born) }
            }
            val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
            val scored = synchronized(s) {
                s.lastSeen = maxOf(s.lastSeen, recvMs)
                if (s.done || eventMs - s.bornMs !in 0L..HOUR) return
                if (s.n >= MAX_PRINTS_8861) { s.finish9494(); liveOverflow.incrementAndGet(); return }
                val prefix9494 = s.add(eventMs - s.bornMs, priceSol, sol, isBuy, if (wallet.isBlank()) UNNAMED else wallet.hashCode().let { if (it == UNNAMED) 0 else it })
                if (!(solUsd > 0.0) || priceSol * LaunchReplay8744.SUPPLY * solUsd < FloorWatch8856.FLOOR_CAP_USD_8856) return
                if (prefix9494 < s.n) reordered9494.incrementAndGet()
                try { features8861(s.t, s.p, s.v, s.b, s.w, prefix9494) } finally { s.finish9494() }
            }
            liveCrosses.incrementAndGet()
            if (liveSeen.size < MAX_LIVE_MINTS * 2) liveSeen[mint] = eventMs to scored
            val policy9050 = livePolicy9050 ?: return
            val th = policy9050.threshold; if (!th.isFinite()) return
            val score = policy9050.model.predict(scored)
            // Persist both selected and declined live crosses, using the actual
            // immutable model generation, not the model present at grading.
            val delay9050 = try { LaunchSniper8748.requiredDelayMs8749() } catch (_: Throwable) { 0L }
            if (RunnerResearchContract9050.validCross(s.bornMs, eventMs, recvMs, policy9050.publishedAtMs,
                    priceSol, score, th, delay9050)) {
                LaunchHour8628.runnerCross9050(mint, s.bornMs, eventMs, recvMs, policy9050.publishedAtMs,
                    priceSol, score, th, delay9050, solUsd, scored)
            }
            if (score < th) return
            if (!armed) { shadowPicks.incrementAndGet(); try { PipelineHealthCollector.labelInc("RUNNER_MODEL_SHADOW_PICK_8861") } catch (_: Throwable) {}; return }
            armedPicks.incrementAndGet()
            if (fires.size > 2_000) fires.entries.removeIf { recvMs - it.value.atMs > EVIDENCE_TTL_MS }
            fires[mint] = Fire(recvMs)
            try { PipelineHealthCollector.labelInc("RUNNER_MODEL_ARMED_PICK_8861") } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }

    /** V5.0.9074 — TradePath9074's one-line state of this model. */
    fun brief9074(): String = "runnerModel=${if (armed) "ARMED" else "SHADOW"} armedPicks=${armedPicks.get()} served=${served.get()}"

    /** V5.0.8987 — the evidence kind an armed pick carries (LaneAuthority8577 reads it). */
    const val KIND_8861 = "RUNNER_MODEL_8861"

    /** CandidateAdmission8136: the armed pick on [mint] as market-cell evidence — the forward record without its best pick — or null. */
    fun evidence8861(mint: String, nowMs: Long): CandidateAdmission8136.Evidence8136? {
        fires[mint]?.takeIf { nowMs - it.atMs in 0L..EVIDENCE_TTL_MS } ?: return null
        // V5.0.9167 — the evidence carries the record arming read (one latency), not the mixed-latency one
        val rec = synchronized(this) { if (!armed) return null; Triple(picks9167.n, picks9167.exBest, picks9167.se) to picks9167.twoX.toDouble() / maxOf(1, picks9167.n) }
        served.incrementAndGet()
        return CandidateAdmission8136.Evidence8136(KIND_8861, "floor cross, score in the top ${((1.0 - quantile) * 100).toInt()}%",
            rec.first.first, rec.first.second, rec.first.third, runnerRate = rec.second, netOfCost = true)
    }

    // ── persistence: the rows and the forward record are kept; the model is refitted from the rows ──

    private fun file(): File? = AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE) }

    internal fun write8861(out: DataOutputStream, rs: List<Row>, pick: Record, all: Record) {
        out.writeInt(MAGIC_8862); out.writeInt(FEATURES_8861.size)
        for (r in listOf(pick, all)) { out.writeInt(r.n); out.writeDouble(r.sum); out.writeDouble(r.sq); out.writeDouble(if (r.n > 0) r.best else 0.0); out.writeInt(r.wins); out.writeInt(r.twoX) }
        out.writeInt(rs.size)
        for (r in rs) { out.writeUTF(r.mint); out.writeLong(r.bornMs); for (v in r.x) out.writeDouble(v); out.writeBoolean(r.doubled); out.writeDouble(r.net); out.writeBoolean(r.pastHour)
            out.writeBoolean(r.mine) }
    }

    /** The inverse of [write8861]; null for a file that is not one, or one written with a different feature list (it is then started again). */
    internal fun read8861(inp: DataInputStream): Triple<List<Row>, Record, Record>? = try {
        val magic = inp.readInt()   // V5.0.8862 — a file 8861 wrote carries no origin: every row in it is this install's
        if ((magic != MAGIC && magic != MAGIC_8862) || inp.readInt() != FEATURES_8861.size) null else {
            val recs = List(2) { Record().also { r -> r.n = inp.readInt(); r.sum = inp.readDouble(); r.sq = inp.readDouble()
                r.best = inp.readDouble().let { b -> if (r.n > 0) b else Double.NEGATIVE_INFINITY }; r.wins = inp.readInt(); r.twoX = inp.readInt() } }
            val n = inp.readInt()
            if (n !in 0..MAX_ROWS * 2 || recs.any { it.n < 0 || !it.sum.isFinite() || !it.sq.isFinite() }) null else {
                val out = ArrayList<Row>(n)
                repeat(n) {
                    val mint = inp.readUTF(); val born = inp.readLong(); val x = DoubleArray(FEATURES_8861.size) { inp.readDouble() }
                    val doubled = inp.readBoolean(); val net = inp.readDouble(); val past = inp.readBoolean()
                    val mine = if (magic == MAGIC_8862) inp.readBoolean() else true
                    if (mint.isNotBlank() && net.isFinite()) out.add(Row(mint, born, x, doubled, net, past, mine))
                }
                Triple(out, recs[0], recs[1])
            }
        }
    } catch (_: Throwable) { null }

    private fun load() {
        if (loaded) return
        loaded = true
        try {
            val f = file()?.takeIf { it.isFile } ?: return
            val got = DataInputStream(f.inputStream().buffered()).use { read8861(it) } ?: return
            rows.clear(); rows.addAll(got.first); known.clear(); got.first.forEach { known.add(it.mint) }
            copy(got.second, picks); copy(got.third, everyCross)
            loadRecord9167()
            pastHourRows = rows.count { it.pastHour }.toLong(); fromHive = rows.count { !it.mine }.toLong()
        } catch (_: Throwable) {}
    }

    // ── V5.0.9167 §THE_ARMING_RECORD_IS_GRADED_AT_ONE_LATENCY — the forward record above holds picks graded at every latency
    //    the replay has used ("causal9050=embargoed; historical forward record remains mixed-latency"; 2 Dec 02:50: forward
    //    picks +13.4 % +- 3.8 n3200, while the same picks replayed at a 5 s buy with the live exits lost 10.4 %). Arming now
    //    reads a second record that holds only rows graded at the latency of the current run ([note9167]); a run at another
    //    latency starts it again. It is kept across restarts (LearningPersistence) with its latency. ──
    private val picks9167 = Record(); private val every9167 = Record()
    @Volatile private var delay9167 = -1L
    private const val KEY_9167 = "runner_forward_9167"

    /** A forward row graded at [delayMs]: the record restarts when the latency changes. */
    internal fun note9167(delayMs: Long, net: Double, picked: Boolean) {
        if (!net.isFinite()) return
        if (delayMs != delay9167) { copy(Record(), picks9167); copy(Record(), every9167); delay9167 = delayMs }
        every9167.add(net); if (picked) picks9167.add(net)
    }

    /** Pure: "delay|n,sum,sq,best,wins,twoX|n,sum,sq,best,wins,twoX". */
    internal fun enc9167(delayMs: Long, p: Record, a: Record): String {
        fun e(r: Record) = "${r.n},${r.sum},${r.sq},${r.best},${r.wins},${r.twoX}"
        return "$delayMs|${e(p)}|${e(a)}"
    }

    /** Pure: the latency and both records, or null when malformed. */
    internal fun dec9167(s: String?): Triple<Long, Record, Record>? {
        return try {
            val f = s!!.split('|'); require(f.size == 3)
            Triple(f[0].toLong(), rec9167(f[1]), rec9167(f[2]))
        } catch (_: Throwable) { null }
    }

    private fun rec9167(x: String): Record {
        val v = x.split(','); require(v.size == 6)
        return Record().also { it.n = v[0].toInt(); it.sum = v[1].toDouble(); it.sq = v[2].toDouble(); it.best = v[3].toDouble(); it.wins = v[4].toInt(); it.twoX = v[5].toInt() }
    }

    private fun loadRecord9167() {
        val got = dec9167(try { com.lifecyclebot.engine.LearningPersistence.load(KEY_9167) } catch (_: Throwable) { null }) ?: return
        delay9167 = got.first; copy(got.second, picks9167); copy(got.third, every9167)
    }

    private fun saveRecord9167() {
        try { com.lifecyclebot.engine.LearningPersistence.save(KEY_9167, enc9167(delay9167, picks9167, every9167)) } catch (_: Throwable) {}
    }

    internal fun forwardLine9167(): String = "forward9167{at ${if (delay9167 >= 0) "${delay9167 / 1000}s" else "-"} picks ${line(picks9167)} of every cross ${line(every9167)} arms on this record only}"

    private fun copy(from: Record, to: Record) { to.n = from.n; to.sum = from.sum; to.sq = from.sq; to.best = from.best; to.wins = from.wins; to.twoX = from.twoX }

    private fun save() {
        try {
            val f = file() ?: return
            val tmp = File(f.path + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { write8861(it, rows, picks, everyCross) }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8865 — pure: what a model that is not fitted waits for at [rowsN] rows. 5.0.8862 printed "waiting rows=252/160":
     * the 160 is the bar for the TRAINING rows, the oldest six tenths ([refit]), which were 151. Past that bar the share to
     * buy is chosen on the next fifth, where a share needs [MIN_N_VALID] picks ([choose8861]).
     */
    internal fun waitingFor8865(rowsN: Int): String {
        val train = rowsN * 6 / 10
        return if (train < MIN_TRAIN_ROWS_8861) "trainRows=$train/$MIN_TRAIN_ROWS_8861 (the oldest 60% of rows=$rowsN)"
        else "picks<$MIN_N_VALID at every share on the validation fifth (${rowsN * 8 / 10 - train} of rows=$rowsN)"
    }

    fun statusLine8861(): String {
        val (pl, al, rowsN) = synchronized(this) { Triple(line(picks), line(everyCross), rows.size) }
        return "runnerModel8861[$status ${if (armed) "ARMED" else "SHADOW"} model=${if (model != null) "fitted target=$target9167 buys top ${((1.0 - quantile) * 100).toInt()}%" else "waiting ${waitingFor8865(rowsN)}"} " +
            "newestFifth{$testLine} forward{picks $pl of every cross $al} ${forwardLine9167()} rowsGradedPastTheHour=$pastHourRows rowsFromOtherInstalls8862=$fromHive " +
            "live{crosses=${liveCrosses.get()} shadowPicks=${shadowPicks.get()} armedPicks=${armedPicks.get()} overflow=${liveOverflow.get()} evidenceServed=${served.get()}} " +
            "runnerClock9494[receipt=$captured9494 ambiguousOrInvalid=$unmatched9494 noHistoricalRate=$noRate9494 outOfOrderCross=${reordered9494.get()}] " +
            "parity{same=$paritySame differ=$parityDiffer otherCrossPrint=$parityOtherCross} skipped{crossWasSpike=$spikeCross overflow=$overflow lateRows=$lateRows} " +
            "rule=tape features at the \$${FloorWatch8856.FLOOR_CAP_USD_8856.toInt()} cross -> doubled before a ${STOP_PCT_8861.toInt()}% stop; armed on the forward record only " +
            "(n>=${LaunchReplay8744.PROVEN_MIN_N_8748}, mean-${LaunchReplay8744.FORWARD_Z_8856.toInt()}SE>0, positive without its best)] causal9050=embargoed; historical forward record remains mixed-latency; receipt features only, selection still requires the separate forward proof"
    }

    @Synchronized
    internal fun resetForTest8861() {
        rows.clear(); known.clear(); candidates.clear(); copy(Record(), picks); copy(Record(), everyCross); loaded = true
        copy(Record(), picks9167); copy(Record(), every9167); delay9167 = -1L
        model = null; livePolicy9050 = null; theta = Double.NaN; quantile = Double.NaN; armed = false; status = "not-run"; testLine = "-"
        bufs.clear(); fires.clear(); liveSeen.clear()
        lateRows = 0; spikeCross = 0; overflow = 0; pastHourRows = 0; paritySame = 0; parityDiffer = 0; parityOtherCross = 0
        reordered9494.set(0)
        captured9494 = 0; unmatched9494 = 0; noRate9494 = 0
        fromHive = 0; hiveInbox.clear()
        listOf(liveCrosses, shadowPicks, armedPicks, liveOverflow, served).forEach { it.set(0) }
    }

    /** Test seam: the rows and the forward record as the next run will find them. */
    @Synchronized
    internal fun seedForTest8861(rs: List<Row>, pick: List<Double>, all: List<Double>, nowMs: Long) {
        rows.clear(); rows.addAll(rs); known.clear(); rs.forEach { known.add(it.mint) }
        copy(Record(), picks); copy(Record(), everyCross); pick.forEach(picks::add); all.forEach(everyCross::add)
        copy(Record(), picks9167); copy(Record(), every9167); pick.forEach(picks9167::add); all.forEach(every9167::add)
        refit(nowMs); armed = proves8861(picks9167)
    }
}
