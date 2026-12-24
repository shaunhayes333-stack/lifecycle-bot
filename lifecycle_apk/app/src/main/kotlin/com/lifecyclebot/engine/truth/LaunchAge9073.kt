package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.truth.LaunchReplay8744.Ladder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9073 §THE_LAUNCH_AGE_HEAD — owner, 29 Nov 13:23: "what else is in the data set?"; 12:38: "multiple pumpfun coins
 * have run over 10,000% gains today ... hundreds have moved within the 25% to 200% gain regular trade zone".
 *
 * The 9068 launch hours (12,114 pump.fun launches in 10-second bars, 48 h) say where the launch money is and when:
 *  - 22 % of launches doubled inside the hour from a 3 s entry, 1.4 % reached 10x; a 2-10x launch peaks 36 s after birth
 *    (median), a 10x+ one at 3 min; the bot's first decision on a launch came at 0.8 min, half-way up the move.
 *  - entered at the bot's 10 s delay, "+25 % before -25 %" loses on every launch (-3.4 %) and on a fitted model's best
 *    tenth (-1.7 %); "+100 % before -30 %" pays on the best tenth (+11.5 +/- 2.7 %, +9.1 with 5 points of stop slip,
 *    both halves of the test positive) and "+200 % before -35 %" more (+15.8 .. +20.6 %). The picks sit at 20-60 s old.
 *  - RunnerModel8861 decides only at the $5,000 cross; on the same capture its selected crosses doubled before a 30 %
 *    stop 15 % of the time against 19 % for those it passed on.
 *
 * This head decides at fixed ages instead ([AGES_S_9073]), on the same tape features RunnerModel8861 computes
 * (features8861, live prints only, so a live score and its replay row read the same prints) plus the age and the cap:
 *  - ROWS: every stored launch whose hour is complete, at each age it had 3+ live prints by: the entry is where the curve
 *    stood the bot's measured delay after that moment (LaunchReplay8744.entryIndex8754), unwound by the live runner
 *    ladder with the sell delay (exitNet8754, DOCTRINE) under each stop of [STOPS_9073] (never wider than the hard floor,
 *    [STOP_MAX_9073]), and "doubled before the stop" (RunnerModel8861.doubled8861). Rows are kept (launch_age_rows_9073.tsv)
 *    so the set outgrows the tape's 48 hours.
 *  - MODEL: TreeRanker8737's trees on "doubled before the stop". Stop and share ([QUANTILES_9073]) are chosen on the
 *    launches born in the 60-80 % slice from a model fitted on the oldest 60 %; the record is read on the newest 20 % by a
 *    model fitted without them; every cut is embargoed by the hour. One pick per launch: its first flagged age.
 *  - ARMED on that held-out record ([MIN_TEST_PICKS_9073]+ picks, mean two SE above zero, positive without its best) and
 *    kept armed only while its forward record (each new launch scored by the model fitted before it was born) is not
 *    losing on [LaunchReplay8744.PROVEN_MIN_N_8748]+ picks.
 *  - LIVE: [onPrint9073] beside RunnerModel8861.onPrint8861 keeps a launch's live prints for its first [MAX_AGE_MS_9073];
 *    the first age at which the score crosses the cut is the fire. Armed, it runs the coin's pipeline at once (the fast
 *    lane, [onArmed9073]), is market evidence for [FIRE_TTL_MS_9073], answers the lane and cell priors, and a bought fire
 *    holds on the stop its record was graded at ([stopMag9073] through LaunchSniper8748.ruleStopMag8949). Hard safety,
 *    sellability, balance, the economics doors and LiveDiscipline8985's live record of this kind still decide.
 */
object LaunchAge9073 {
    const val KIND_9073 = "LAUNCH_AGE_9073"
    internal val AGES_S_9073 = intArrayOf(20, 30, 60, 90, 120)
    internal val STOPS_9073 = doubleArrayOf(25.0, 30.0)
    /** The executor's hard floor: a wider graded stop would be sold there first. */
    internal const val STOP_MAX_9073 = 30.0
    private val QUANTILES_9073 = listOf(0.8, 0.9, 0.95)
    private const val HOUR = 3_600_000L
    internal const val MAX_AGE_MS_9073 = 125_000L
    internal const val FIRE_TTL_MS_9073 = 60_000L
    private const val ENTRY_MATCH_MS_9073 = 10L * 60_000L
    internal const val MIN_TEST_PICKS_9073 = 60
    private const val MIN_VALID_PICKS = 30
    private const val MIN_LIVE_PRINTS = 3
    private const val MAX_ROWS = 40_000
    private const val MAX_LIVE_MINTS = 1_500
    private const val TREES_9073 = 100
    private const val FILE = "launch_age_rows_9073.tsv"
    private const val UNNAMED = Int.MIN_VALUE
    private val MIN_TRAIN_ROWS_9073 = (10 * TreeRanker8737.MIN_LEAF_W).toInt()

    val FEATURES_9073: List<String> = RunnerModel8861.FEATURES_8861 + listOf("ageS", "capUsd")

    /** One launch at one age: per stop of [STOPS_9073], doubled before it and the ladder's net (NaN when the path could not say). */
    internal class Row9073(val mint: String, val bornMs: Long, val ageS: Int, val x: DoubleArray, val doubled: BooleanArray, val net: DoubleArray)

    internal class Rec9073 {
        var n = 0; var sum = 0.0; var sq = 0.0; var best = Double.NEGATIVE_INFINITY; var wins = 0; var twoX = 0
        fun add(v: Double) { n++; sum += v; sq += v * v; if (v > best) best = v; if (v > 0.0) wins++; if (v >= 100.0) twoX++ }
        val mean: Double get() = if (n > 0) sum / n else Double.NaN
        val se: Double get() = if (n > 1) kotlin.math.sqrt(((sq - n * mean * mean) / (n - 1)).coerceAtLeast(0.0) / n) else Double.NaN
        val exBest: Double get() = if (n > 1) (sum - best) / (n - 1) else Double.NaN
        fun line(): String = if (n == 0) "n0" else "n$n/${"%+.1f".format(java.util.Locale.US, mean)}±" +
            "${if (se.isFinite()) "%.1f".format(java.util.Locale.US, se) else "-"}%/win${wins * 100 / n}%/2x+${twoX * 100 / n}%"
        fun encode(): String = listOf(n, sum, sq, best, wins, twoX).joinToString(",")
        companion object {
            fun decode(s: String?): Rec9073 = Rec9073().also { r ->
                val v = s?.split(',') ?: return@also
                if (v.size != 6) return@also
                r.n = v[0].toIntOrNull() ?: 0; r.sum = v[1].toDoubleOrNull() ?: 0.0; r.sq = v[2].toDoubleOrNull() ?: 0.0
                r.best = v[3].toDoubleOrNull() ?: Double.NEGATIVE_INFINITY; r.wins = v[4].toIntOrNull() ?: 0; r.twoX = v[5].toIntOrNull() ?: 0
            }
        }
    }

    internal class Policy9073(val model: TreeRanker8737.Model, val theta: Double, val stopIdx: Int, val q: Double,
                              val test: Rec9073, val base: Rec9073, val atMs: Long, val newestBornMs: Long)

    // ── pure ──

    /**
     * Pure: the live prints of a launch up to [ageS] (first hour, time order, ms from birth) as feature arrays, with the
     * index of the last print (any) at or before that age in [path]; null when fewer than [MIN_LIVE_PRINTS] live prints.
     */
    internal fun featuresAt9073(t: LongArray, p: DoubleArray, sol: DoubleArray, buy: BooleanArray, live: BooleanArray, wallet: IntArray,
                                ageS: Int, solUsd: Double): DoubleArray? {
        val cut = ageS * 1000L
        val idx = ArrayList<Int>()
        for (i in t.indices) { if (t[i] > cut) break; if (live[i] && p[i] > 0.0) idx.add(i) }
        if (idx.size < MIN_LIVE_PRINTS || idx.size > RunnerModel8861.MAX_PRINTS_8861) return null
        val n = idx.size
        val f = RunnerModel8861.features8861(LongArray(n) { t[idx[it]] }, DoubleArray(n) { p[idx[it]] }, DoubleArray(n) { sol[idx[it]] },
            BooleanArray(n) { buy[idx[it]] }, IntArray(n) { wallet[idx[it]].let { w -> if (w < 0) UNNAMED else w } }, n)
        return f + doubleArrayOf(ageS.toDouble(), p[idx[n - 1]] * LaunchReplay8744.SUPPLY * solUsd)
    }

    /** Pure: the cleaned path's last print at or before [ageS], or -1. */
    internal fun trigAt9073(path: LaunchReplay8744.Path8748, ageS: Int): Int {
        var k = -1
        for (i in path.t.indices) if (path.t[i] <= ageS * 1000L) k = i else break
        return k
    }

    /** Pure: the rows of one launch whose first hour is stored ([r] raw, [path] cleaned). */
    internal fun rowsOf9073(r: LaunchHour8628.Launch8756, path: LaunchReplay8744.Path8748, solUsd: Double, delayMs: Long, costPct: Double): List<Row9073> {
        val out = ArrayList<Row9073>()
        for (age in AGES_S_9073) {
            val x = featuresAt9073(r.t, r.p, r.sol, r.buy, r.live, r.wallet, age, solUsd) ?: continue
            val trig = trigAt9073(path, age)
            if (trig < 0) continue
            val e = LaunchReplay8744.entryIndex8754(path, trig, delayMs)
            val entry = path.p[e]
            if (!(entry > 0.0) || e >= path.t.size - 1) continue
            val doubled = BooleanArray(STOPS_9073.size); val net = DoubleArray(STOPS_9073.size)
            for (s in STOPS_9073.indices) {
                val stopPx = entry * (1.0 - STOPS_9073[s] / 100.0)
                doubled[s] = RunnerModel8861.doubled8861(path.t, path.p, e, stopPx, LaunchReplay8744.TIME_STOP_MS_8828)
                net[s] = LaunchReplay8744.exitNet8754(path, e, Ladder.DOCTRINE, 2.0, stopPx, LaunchReplay8744.TIME_STOP_MS_8828, costPct) ?: Double.NaN
            }
            out.add(Row9073(r.mint, r.bornMs, age, x, doubled, net))
        }
        return out
    }

    /** Pure: the first row per launch (rows in born, age order) whose score reaches [theta], valued under stop [s]. */
    internal fun picks9073(rows: List<Row9073>, scores: DoubleArray, theta: Double, s: Int): Rec9073 {
        val rec = Rec9073(); val seen = HashSet<String>()
        for (i in rows.indices) {
            if (!(scores[i] >= theta) || rows[i].mint in seen || !rows[i].net[s].isFinite()) continue
            seen.add(rows[i].mint); rec.add(rows[i].net[s])
        }
        return rec
    }

    /** Pure: the held-out bar. */
    internal fun proves9073(r: Rec9073): Boolean = r.n >= MIN_TEST_PICKS_9073 && r.mean.isFinite() && r.se.isFinite() &&
        r.mean - 2.0 * r.se > 0.0 && r.exBest > 0.0

    /** Pure: is the forward record losing on enough picks to disarm? */
    internal fun forwardLosing9073(r: Rec9073): Boolean = r.n >= LaunchReplay8744.PROVEN_MIN_N_8748 && r.mean.isFinite() && r.mean <= 0.0

    /**
     * V5.0.9172 — as RunnerModel8861 (9166): the trees may learn "doubled before the stop" or what the row BANKED (its net
     * under the live ladder at that stop, clipped to [RunnerModel8861.BANKED_LO_9167] .. [RunnerModel8861.BANKED_HI_9167] %);
     * the validation launches choose the target with the stop and the share, by what the picks banked (mean less one SE).
     */
    @Volatile internal var target9172: RunnerModel8861.Target9167 = RunnerModel8861.Target9167.DOUBLED

    /** Pure: the training target of [r] at stop [s] under [t]. */
    internal fun y9172(r: Row9073, s: Int, t: RunnerModel8861.Target9167): Double = when (t) {
        RunnerModel8861.Target9167.DOUBLED -> if (r.doubled[s]) 1.0 else 0.0
        RunnerModel8861.Target9167.BANKED -> (r.net[s].takeIf { it.isFinite() } ?: RunnerModel8861.BANKED_LO_9167)
            .coerceIn(RunnerModel8861.BANKED_LO_9167, RunnerModel8861.BANKED_HI_9167) / 100.0
    }

    private fun fit(rows: List<Row9073>, s: Int, atMs: Long, t: RunnerModel8861.Target9167 = RunnerModel8861.Target9167.DOUBLED): TreeRanker8737.Model? {
        if (rows.size < MIN_TRAIN_ROWS_9073) return null
        val per = rows.groupingBy { it.mint }.eachCount()
        return TreeRanker8737.train8737(rows.map { it.x }, rows.map { y9172(it, s, t) }, rows.map { 1.0 / (per[it.mint] ?: 1) },
            atMs, trees = TREES_9073, rowFrac = 0.5, colFrac = 0.5)
    }

    private fun scores(m: TreeRanker8737.Model, rows: List<Row9073>) = DoubleArray(rows.size) { m.predict(rows[it].x) }

    /** Pure: the policy fitted on [all]: stop and share chosen on the validation launches, read on the test launches, refitted on all. */
    internal fun fit9073(all: List<Row9073>, atMs: Long): Policy9073? {
        val rows = all.sortedWith(compareBy<Row9073> { it.bornMs }.thenBy { it.ageS })
        val births = rows.map { it.bornMs }.distinct()
        if (births.size < 10) return null
        val validStart = births[births.size * 6 / 10]; val testStart = births[births.size * 8 / 10]
        val train = rows.filter { RunnerResearchContract9050.maturedBefore(it.bornMs, HOUR, validStart) }
        val valid = rows.filter { it.bornMs >= validStart && RunnerResearchContract9050.maturedBefore(it.bornMs, HOUR, testStart) }
        val test = rows.filter { it.bornMs >= testStart }
        val testTrain = rows.filter { RunnerResearchContract9050.maturedBefore(it.bornMs, HOUR, testStart) }
        var best: Triple<Int, Double, RunnerModel8861.Target9167>? = null; var bestLower = Double.NEGATIVE_INFINITY
        for (tg in RunnerModel8861.Target9167.values()) for (s in STOPS_9073.indices) {   // V5.0.9172 — the target is chosen too
            val m = fit(train, s, atMs, tg) ?: continue
            val fitted = scores(m, train); val vs = scores(m, valid)
            for (q in QUANTILES_9073) {
                val rec = picks9073(valid, vs, RunnerModel8861.quantile8861(fitted, q), s)
                if (rec.n < MIN_VALID_PICKS || !rec.se.isFinite()) continue
                val lower = rec.mean - rec.se
                if (lower > bestLower + 1e-9) { bestLower = lower; best = Triple(s, q, tg) }   // a tie keeps the larger share
            }
        }
        val (s, q, tg) = best ?: return null
        target9172 = tg
        val mt = fit(testTrain, s, atMs, tg) ?: return null
        val rec = picks9073(test, scores(mt, test), RunnerModel8861.quantile8861(scores(mt, testTrain), q), s)
        val base = picks9073(test, DoubleArray(test.size) { 0.0 }, 0.0, s)
        val m = fit(rows, s, atMs, tg) ?: return null
        return Policy9073(m, RunnerModel8861.quantile8861(scores(m, rows), q), s, q, rec, base, atMs, rows.last().bornMs)
    }

    /** Pure: the graded stop a position entered at [entryMs] holds when its fire was admitted at [admittedMs]. */
    internal fun stopFor9073(stopPct: Double, admittedMs: Long, entryMs: Long): Double? =
        if (!(stopPct.isFinite() && stopPct > 0.0) || entryMs - admittedMs !in -60_000L..ENTRY_MATCH_MS_9073) null
        else stopPct.coerceAtMost(STOP_MAX_9073)

    // ── the replay's run (LaunchReplay8744's worker) ──

    private class Cand(val r: LaunchHour8628.Launch8756, val path: LaunchReplay8744.Path8748)
    private var rows = ArrayList<Row9073>()
    @Volatile private var idle9473: LaunchPages9473? = null

    @Volatile private var packDeferred9482 = false

    private fun expand9473() {
        val packed = idle9473 ?: return
        rows = packed.restore()
        idle9473 = null
    }

    /** Pure: the free heap a pack of [n] rows asks for before it starts. */
    internal fun packReserve9720(n: Int): Long = n * 4L * (FEATURES_9073.size + STOPS_9073.size) + 4L * 1024 * 1024

    private fun compact9473() {
        packDeferred9482 = false
        if (idle9473 != null || rows.size < 1024) return
        val rt = Runtime.getRuntime()
        // Leave space for the temporary encoded copy. Never drop rows on a failed attempt.
        // superseded by V5.0.9720 — the reserve was the rows' full raw size + 16 MB (34 MB for 40,000 rows), so the pack was put
        // off exactly when the heap was full: 24 Dec (5.0.9719, heap 483 / 512 MB) packDeferred=true and 13.5 MB of rows stayed.
        // LaunchPages9473 writes one 256-row page at a time and gives up when its pages reach the raw size, so its need is the
        // pages alone; half the raw size + 4 MB, and an attempt that still runs out leaves the rows as they are.
        if (rt.maxMemory() - rt.totalMemory() + rt.freeMemory() < packReserve9720(rows.size)) {
            packDeferred9482 = true
            return
        }
        val packed = try { LaunchPages9473.pack(rows) } catch (_: Exception) { null }
            catch (_: OutOfMemoryError) { packDeferred9482 = true; null } ?: return
        idle9473 = packed
        rows = ArrayList()
    }
    private val known = HashSet<String>()
    private val cands = ArrayList<Cand>()
    @Volatile private var forward = Rec9073(); @Volatile private var forwardAll = Rec9073()
    private var loaded = false
    @Volatile private var policy: Policy9073? = null
    @Volatile private var armed = false
    /** V5.0.9133 — the head is armed (its fires reach a live decision). */
    internal fun armed9133(): Boolean = armed
    @Volatile private var status = "not-run"

    /** LaunchReplay8744's read: one stored launch, kept for this run when its hour is complete and it has no rows yet. */
    @Synchronized
    internal fun onLaunch9073(r: LaunchHour8628.Launch8756, path: LaunchReplay8744.Path8748, nowMs: Long) {
        load()
        if (r.bornMs <= 0L || r.bornMs + HOUR > nowMs || r.mint in known) return
        if (cands.size < LaunchReplay8744.MAX_LAUNCHES) cands.add(Cand(r, path))
    }

    /** After the read: the new launches' rows, scored forward by the model fitted before them; refit; arm on the record. */
    @Synchronized
    internal fun evaluate9073(solUsd: Double, costPct: Double, needDelayMs: Long, nowMs: Long) {
        load()
        expand9473()
        val delay = maxOf(LaunchReplay8744.ARM_MIN_DELAY_MS_8748, needDelayMs)
        val fresh = ArrayList<Row9073>()
        for (c in cands) { com.lifecyclebot.engine.JobCost8813.cooperate9043(); fresh.addAll(rowsOf9073(c.r, c.path, solUsd, delay, costPct)); known.add(c.r.mint) }
        cands.clear()
        fresh.sortWith(compareBy<Row9073> { it.bornMs }.thenBy { it.ageS })
        val p0 = policy
        if (p0 != null) {
            val scored = fresh.filter { RunnerResearchContract9050.causalForward(p0.atMs, p0.newestBornMs, HOUR, it.bornMs) }
            if (scored.isNotEmpty()) {
                val sc = scores(p0.model, scored)
                val pk = picks9073(scored, sc, p0.theta, p0.stopIdx)
                val all = picks9073(scored, DoubleArray(scored.size) { 0.0 }, 0.0, p0.stopIdx)
                forward = merge(forward, pk); forwardAll = merge(forwardAll, all)
            }
        }
        rows.addAll(fresh)
        if (rows.size > MAX_ROWS) {
            rows.sortBy { it.bornMs }
            val drop = rows.subList(0, rows.size - MAX_ROWS)
            drop.forEach { known.remove(it.mint) }
            drop.clear()
            // An age cut can straddle one launch. Its retained ages still belong to this mint.
            rows.forEach { known.add(it.mint) }
        }
        val p = try { fit9073(rows, nowMs) } catch (_: Throwable) { null }
        policy = p
        armed = p != null && proves9073(p.test) && !forwardLosing9073(forward)
        val unsaved9215 = p != null && storedSpec9215 == null   // V5.0.9215 — the policy goes into the store with its rows
        if (p != null) { storedSpec9215 = Spec9215(p.stopIdx, p.q, target9172, p.atMs); storedTest9215 = p.test; storedBase9215 = p.base }
        if (fresh.isNotEmpty() || unsaved9215) save()
        status = if (p == null) "unfit rows=${rows.size} launches=${rows.map { it.mint }.toSet().size}"
            else "ran rows=${rows.size} new=${fresh.size} stop=${STOPS_9073[p.stopIdx].toInt()}% top${kotlin.math.round((1.0 - p.q) * 100).toInt()}% delay=${delay / 1000}s " +
                (if (armed) "ARMED" else "SHADOW")
        compact9473()
    }

    private fun merge(a: Rec9073, b: Rec9073): Rec9073 = Rec9073().also { r ->
        r.n = a.n + b.n; r.sum = a.sum + b.sum; r.sq = a.sq + b.sq; r.best = maxOf(a.best, b.best); r.wins = a.wins + b.wins; r.twoX = a.twoX + b.twoX
    }

    // ── persistence: the rows and the forward record ──

    private fun file(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE) } } catch (_: Throwable) { null }

    /** Pure: one row as a line (tab-separated; x comma-separated, NaN as "NaN"). */
    internal fun encode9073(r: Row9073): String = listOf(r.mint, r.bornMs.toString(), r.ageS.toString(),
        r.doubled.joinToString(",") { if (it) "1" else "0" }, r.net.joinToString(","), r.x.joinToString(",")).joinToString("\t")

    /** Pure: the row of a line, or null when it is not one this build writes. */
    internal fun decode9073(line: String): Row9073? {
        val v = line.split('\t')
        if (v.size != 6) return null
        val flags = v[3].split(',')
        if (flags.size != STOPS_9073.size) return null
        val n = LaunchNumbers9482.read(v[4], STOPS_9073.size) ?: return null
        val x = LaunchNumbers9482.read(v[5], FEATURES_9073.size) ?: return null
        return Row9073(v[0], v[1].toLongOrNull() ?: return null, v[2].toIntOrNull() ?: return null,
            x, BooleanArray(flags.size) { flags[it] == "1" }, n)
    }

    private fun load() {
        if (loaded) return
        loaded = true
        try {
            val f = file()?.takeIf { it.isFile } ?: return
            // V5.0.9720 — a launch has up to five rows, each parsed with its own copy of the mint: one String per launch.
            val mints9720 = HashMap<String, String>()
            f.bufferedReader().useLines { ls ->
                for ((i, line) in ls.withIndex()) {
                    if (i == 0 && line.startsWith("#")) {
                        val parts = line.removePrefix("#").split('|')
                        forward = Rec9073.decode(parts.getOrNull(0)); forwardAll = Rec9073.decode(parts.getOrNull(1))
                        storedSpec9215 = decodeSpec9215(parts.getOrNull(2))   // V5.0.9215 — the last run's policy
                        storedTest9215 = Rec9073.decode(parts.getOrNull(3)); storedBase9215 = Rec9073.decode(parts.getOrNull(4)); continue
                    }
                    decode9073(line)?.let { r0 ->
                        val m = mints9720.getOrPut(r0.mint) { r0.mint }
                        val r = if (m === r0.mint) r0 else Row9073(m, r0.bornMs, r0.ageS, r0.x, r0.doubled, r0.net)
                        rows.add(r); known.add(m)
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun save() {
        try {
            val f = file() ?: return
            val tmp = File(f.parentFile, "$FILE.tmp")
            tmp.bufferedWriter().use { w ->
                w.write("#${forward.encode()}|${forwardAll.encode()}${headerSpec9215()}\n")
                for (r in rows) { w.write(encode9073(r)); w.write("\n") }
            }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (_: Throwable) {}
    }

    // ── V5.0.9215 the last run's policy is the head's policy from the first print of a restart ──

    /**
     * V5.0.9215 §A_RESTART_DOES_NOT_DISARM_THE_HEAD. The fitted policy lived only in memory: [load] restored the rows and the
     * forward record, and [policy] stayed null until LaunchReplay8744's first run after the restart reached [evaluate9073].
     * That run is one of the boot batch jobs (3 Dec 04:51, 5.0.9212: datasetSeed 94 s, launchReplay 96 s, catchHead 60 s, one at
     * a time, yielding to the decision loop), and while [policy] is null every age a launch passes is skipped unscored.
     * Measured on the head's own counter, live{scored}: 455 in 5,490 s (5.0.9181) and 257 in 2,901 s (5.0.9194), then 7 in
     * 206 s (5.0.9202), 2 in 626 s (5.0.9207) and 0 in 554 s (5.0.9212) while 596 launches were on the tape and 261 of them
     * printed three times in 30 s. Every install restarts the process, so the one pump.fun head with a held-out record
     * (3 Dec: picks n150 +66.0 %, win 41 %, of every launch n1,665 +18.0 %) was blind for most of each short session.
     *
     * The store's header now carries the policy's choices (stop, share, target, fit time) and its held-out records. On the
     * first live print of a process, one background fit on the stored rows rebuilds the same trees (the trainer is seeded,
     * the rows are the rows that run fitted on) and the head is armed on the record that run proved. The next replay run
     * replaces it as before.
     */
    internal class Spec9215(val stopIdx: Int, val q: Double, val target: RunnerModel8861.Target9167, val atMs: Long)
    @Volatile private var storedSpec9215: Spec9215? = null
    @Volatile private var storedTest9215 = Rec9073(); @Volatile private var storedBase9215 = Rec9073()
    private val warmTryMs9215 = AtomicLong(0L)
    @Volatile private var warmMs9215 = 0L
    private const val WARM_RETRY_MS_9215 = 60_000L

    internal fun encodeSpec9215(x: Spec9215): String = "${x.stopIdx},${x.q},${x.target.name},${x.atMs}"

    /** Pure: the header's policy part, or null when it is absent (a store written before 5.0.9215) or unreadable. */
    internal fun decodeSpec9215(s: String?): Spec9215? {
        val v = s?.split(',') ?: return null
        if (v.size != 4) return null
        val stop = v[0].toIntOrNull()?.takeIf { it in STOPS_9073.indices } ?: return null
        val q = v[1].toDoubleOrNull()?.takeIf { it > 0.0 && it < 1.0 } ?: return null
        val target = RunnerModel8861.Target9167.values().firstOrNull { it.name == v[2] } ?: return null
        val at = v[3].toLongOrNull()?.takeIf { it > 0L } ?: return null
        return Spec9215(stop, q, target, at)
    }

    private fun headerSpec9215(): String {
        val x = storedSpec9215 ?: return ""
        return "|${encodeSpec9215(x)}|${storedTest9215.encode()}|${storedBase9215.encode()}"
    }

    /** Pure: the policy a run published, rebuilt from the rows it fitted on and its recorded choices (one fit, not the search). */
    internal fun restore9215(all: List<Row9073>, spec: Spec9215, test: Rec9073, base: Rec9073): Policy9073? {
        if (all.isEmpty()) return null
        val rows = all.sortedWith(compareBy<Row9073> { it.bornMs }.thenBy { it.ageS })
        val m = fit(rows, spec.stopIdx, spec.atMs, spec.target) ?: return null
        return Policy9073(m, RunnerModel8861.quantile8861(scores(m, rows), spec.q), spec.stopIdx, spec.q, test, base, spec.atMs, rows.last().bornMs)
    }

    /** The first live prints of a process: start the restore once (retried a minute later while there is nothing to restore). */
    private fun warm9215(nowMs: Long) {
        val last = warmTryMs9215.get()
        if (nowMs - last < WARM_RETRY_MS_9215 || !warmTryMs9215.compareAndSet(last, nowMs)) return
        try {
            Thread({ try { warmNow9215() } catch (_: Throwable) {} }, "launch-age-warm-9215").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        } catch (_: Throwable) {}
    }

    @Synchronized
    internal fun warmNow9215() {
        load()
        // A warm policy may have missed its one packing opportunity during GC
        // pressure. Retry on the existing background throttle without refitting.
        if (policy != null && packDeferred9482) compact9473()
        if (policy != null) return
        val spec = storedSpec9215 ?: run { compact9473(); return }
        expand9473()
        val t0 = System.currentTimeMillis()
        val p = restore9215(rows, spec, storedTest9215, storedBase9215) ?: run { compact9473(); return }
        target9172 = spec.target
        policy = p
        armed = proves9073(p.test) && !forwardLosing9073(forward)
        warmMs9215 = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        status = "restored rows=${rows.size} stop=${STOPS_9073[p.stopIdx].toInt()}% top${kotlin.math.round((1.0 - p.q) * 100).toInt()}% " + (if (armed) "ARMED" else "SHADOW")
        compact9473()
    }

    // why an age a launch passed was not scored (the live{} part of the status line)
    private val noPolicy9215 = AtomicLong(); private val thin9215 = AtomicLong(); private val noBirth9215 = AtomicLong()

    /** Counted: may the age just passed be scored? (a SOL price, and 3 to the model's cap of live prints so far) */
    private fun scorable9215(solUsd: Double, prints: Int): Boolean {
        if (prints < MIN_LIVE_PRINTS) { thin9215.incrementAndGet(); return false }
        return solUsd > 0.0 && prints <= RunnerModel8861.MAX_PRINTS_8861
    }

    // ── live ──

    private class Buf(val bornMs: Long) {
        var t = LongArray(32); var p = DoubleArray(32); var v = DoubleArray(32); var b = BooleanArray(32); var w = IntArray(32)
        var n = 0; var next = 0; var done = false; var lastSeen = 0L
        fun add(tm: Long, px: Double, sol: Double, isBuy: Boolean, key: Int) {
            if (n == t.size) { val m = n * 2; t = t.copyOf(m); p = p.copyOf(m); v = v.copyOf(m); b = b.copyOf(m); w = w.copyOf(m) }
            t[n] = tm; p[n] = px; v[n] = sol; b[n] = isBuy; w[n] = key; n++
        }
    }
    internal class Fire9073(val atMs: Long, val ageS: Int, val stopPct: Double, val fireKey: String)

    private val bufs = ConcurrentHashMap<String, Buf>()
    private val fires = ConcurrentHashMap<String, Fire9073>()
    private val admitted = ConcurrentHashMap<String, Pair<Double, Long>>()
    private val scoredLive = AtomicLong(); private val shadowFires = AtomicLong(); private val armedFires = AtomicLong()
    private val served = AtomicLong(); private val admits = AtomicLong(); private val held = AtomicLong()
    private val overflow9320 = AtomicLong()
    /** BotService: an armed fire runs the coin's full pipeline at once (mint, fire key). */
    @Volatile var onArmed9073: ((mint: String, fireKey: String) -> Unit)? = null

    /**
     * TradeTape8100, beside RunnerModel8861.onPrint8861: the print exactly as the tape stores it. A pump.fun launch's live
     * prints are kept for its first [MAX_AGE_MS_9073]; each age of [AGES_S_9073] the launch passes is scored on the prints
     * before it, until the first one over the cut.
     */
    fun onPrint9073(mint: String, eventMs: Long, recvMs: Long, priceSol: Double, sol: Double, isBuy: Boolean, wallet: String) {
        try {
            if (!(priceSol > 0.0) || !priceSol.isFinite() || recvMs - eventMs !in -5_000L..LaunchReplay8744.LIVE_LAG_MS_8748) return
            if (policy == null) warm9215(recvMs)   // V5.0.9215 — a restart does not disarm the head
            else if (packDeferred9482) warm9215(recvMs)
            val s: Buf = bufs[mint] ?: run {
                if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) return
                val born = CanonicalTokenBirthTime7440.peekBirthMs8418(mint, eventMs)
                if (born == null) { noBirth9215.incrementAndGet(); return }
                if (eventMs - born !in 0L..MAX_AGE_MS_9073) return
                if (bufs.size >= MAX_LIVE_MINTS) bufs.entries.removeIf { recvMs - it.value.bornMs > HOUR || recvMs - it.value.lastSeen > 5L * 60_000L }
                if (bufs.size >= MAX_LIVE_MINTS) return
                bufs.computeIfAbsent(mint) { Buf(born) }
            }
            val p = policy
            val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
            val hit: Fire9073? = synchronized(s) {
                s.lastSeen = recvMs
                val age = eventMs - s.bornMs
                if (s.done || age < 0L) return
                var fire: Fire9073? = null
                while (s.next < AGES_S_9073.size && age > AGES_S_9073[s.next] * 1000L) {
                    val a = AGES_S_9073[s.next]; s.next++
                    if (p == null) { noPolicy9215.incrementAndGet(); continue }   // V5.0.9215 — counted, and see warm9215
                    if (!scorable9215(solUsd, s.n)) continue
                    val x = RunnerModel8861.features8861(s.t, s.p, s.v, s.b, s.w, s.n) + doubleArrayOf(a.toDouble(), s.p[s.n - 1] * LaunchReplay8744.SUPPLY * solUsd)
                    scoredLive.incrementAndGet()
                    if (p.model.predict(x) >= p.theta) { s.done = true; fire = Fire9073(recvMs, a, STOPS_9073[p.stopIdx], "$mint|9073|$a"); break }
                }
                if (s.next >= AGES_S_9073.size) s.done = true
                if (!s.done) {
                    // Evaluate due ages above with all 400 permitted prints before retiring an
                    // excess print. The old 401st print made every later age unscorable, yet
                    // kept growing all five arrays. Freezing n at 400 without done would instead
                    // invent later eligible scores from an obsolete prefix.
                    if (s.n < RunnerModel8861.MAX_PRINTS_8861) {
                        s.add(age, priceSol, sol, isBuy, if (wallet.isBlank()) UNNAMED else wallet.hashCode().let { if (it == UNNAMED) 0 else it })
                    } else {
                        s.done = true
                        overflow9320.incrementAndGet()
                    }
                }
                fire
            }
            hit ?: return
            if (!armed) { shadowFires.incrementAndGet(); try { PipelineHealthCollector.labelInc("LAUNCH_AGE_SHADOW_FIRE_9073") } catch (_: Throwable) {}; return }
            armedFires.incrementAndGet()
            if (fires.size > 2_000) fires.entries.removeIf { recvMs - it.value.atMs > FIRE_TTL_MS_9073 }
            fires[mint] = hit
            try { PipelineHealthCollector.labelInc("LAUNCH_AGE_ARMED_FIRE_9073") } catch (_: Throwable) {}
            try { onArmed9073?.invoke(mint, hit.fireKey) } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }

    /** BotService's fast lane: the key of [mint]'s standing fire, or null. */
    fun activeFireId9073(mint: String, nowMs: Long): String? = fires[mint]?.takeIf { nowMs - it.atMs in 0L..FIRE_TTL_MS_9073 }?.fireKey

    internal fun remainingFireMs9311(mint: String, key: String, nowMs: Long): Long {
        val fire = fires[mint] ?: return 0L
        if (fire.fireKey != key) return 0L
        return FastLaneWindow9311.remainingMs(fire.atMs, nowMs, FIRE_TTL_MS_9073)
    }

    /** CandidateAdmission8136: the armed fire on [mint] as market evidence (the held-out record), or null. */
    fun evidence9073(mint: String, nowMs: Long): CandidateAdmission8136.Evidence8136? {
        val f = fires[mint]?.takeIf { nowMs - it.atMs in 0L..FIRE_TTL_MS_9073 } ?: return null
        val p = policy ?: return null
        if (!armed) return null
        served.incrementAndGet()
        val r = p.test
        return CandidateAdmission8136.Evidence8136(KIND_9073, "age ${f.ageS}s, top ${kotlin.math.round((1.0 - p.q) * 100).toInt()}%, stop ${f.stopPct.toInt()}%",
            r.n, r.exBest, r.se, runnerRate = if (r.n > 0) r.twoX.toDouble() / r.n else Double.NaN, netOfCost = true)
    }

    /** V5.0.9219 — is [mint] inside an ARMED fire's served window at [nowMs]? A read only: nothing is counted or served. */
    fun firing9219(mint: String, nowMs: Long): Boolean =
        armed && policy != null && (fires[mint]?.let { nowMs - it.atMs in 0L..FIRE_TTL_MS_9073 } == true)

    /** CandidateAdmission8136 (LIVE): a coin admitted on this head's fire holds on the fire's graded stop once bought. */
    fun noteAdmission9073(mint: String, kind: String, terminal: String, nowMs: Long = System.currentTimeMillis()) {
        if (kind != KIND_9073 || terminal != "ADMIT" || mint.isBlank()) return
        val f = fires[mint] ?: return
        if (admitted.size > 2_000) admitted.entries.removeIf { nowMs - it.value.second > HOUR }
        admitted[mint] = f.stopPct to nowMs
        admits.incrementAndGet()
    }

    /** LaunchSniper8748.ruleStopMag8949: the graded stop for the position on [mint] entered at [entryMs], or null. */
    fun stopMag9073(mint: String, entryMs: Long): Double? {
        val (stop, at) = admitted[mint] ?: return null
        return stopFor9073(stop, at, entryMs)?.also { held.incrementAndGet() }
    }

    /** True when [mint]'s held stop is this head's (StopAuthority7887's source name). */
    fun holds9073(mint: String): Boolean = admitted.containsKey(mint)

    /** Test seam: publish a policy and its arming without the replay. */
    internal fun publishForTest9073(p: Policy9073?, isArmed: Boolean) { policy = p; armed = isArmed; fires.clear(); admitted.clear(); bufs.clear() }
    internal fun fireForTest9073(mint: String, f: Fire9073) { fires[mint] = f }

    /** V5.0.9074 — TradePath9074's one-line state of this head. */
    fun brief9074(): String {
        val p = policy ?: return "launchAge=${status.substringBefore(' ')} rows=${idle9473?.size ?: rows.size}"
        val m = if (p.test.mean.isFinite()) "%+.1f".format(java.util.Locale.US, p.test.mean) else "-"
        return "launchAge=${if (armed) "ARMED" else "SHADOW"} test n${p.test.n}/$m% (needs n$MIN_TEST_PICKS_9073) fires=${armedFires.get()} served=${served.get()} admitted=${admits.get()} held=${held.get()}"
    }

    fun statusLine9073(): String {
        val p = policy
        return "launchAge9073[$status " + (if (p == null) "" else "test{picks ${p.test.line()} of every launch ${p.base.line()}} ") +
            "forward{picks ${forward.line()} of every launch ${forwardAll.line()}} overflow9320=${overflow9320.get()} packedRows9473=${idle9473?.size ?: 0} packedBytes9473=${idle9473?.bytes ?: 0} packDeferred9482=$packDeferred9482 " +
            "live{scored=${scoredLive.get()} notScored9215{noPolicy=${noPolicy9215.get()} under3prints=${thin9215.get()} noBirthPrints=${noBirth9215.get()}} restoredMs9215=$warmMs9215 shadowFires=${shadowFires.get()} armedFires=${armedFires.get()} evidenceServed=${served.get()} admitted=${admits.get()} heldOnStop=${held.get()}} " +
            "target9172=$target9172 rule=tape features at ${AGES_S_9073.joinToString("/")} s of a launch's life -> doubled before the stop (or the banked net, 9172) under the live ladder at the bot's delay; " +
            "stop and share chosen on the next 20% of launches, armed on the newest 20% (n>=$MIN_TEST_PICKS_9073, mean-2SE>0, positive without its best) while the forward record is not losing]"
    }
}
