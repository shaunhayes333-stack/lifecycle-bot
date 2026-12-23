package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9069 §THE_CATCH_HEAD — owner, 29 Nov 12:25 / 12:38: "it should be identifying trades in the green buy zone regularly
 * ... isnt buying at an opportunity signal more so later at peak"; "hundreds have moved within the 25% to 200% gain regular
 * trade zone ... do a deep research and deep learning dive".
 *
 * What the 9068 capture held (29 Nov 12:18): 3,678 pump.fun first reads, 567 of them peaked 25 %+ inside the hour, 288 at
 * 100 %+, 148 at 200 %+; the non-pump coins forecast 20 %+ ran +38.5 % mean on 303 coins out of sample. The bot's own
 * learners could not see them: every dataset target is a 15-minute label under a 5 / 10 / 15 % stop
 * (EdgeModel8537.trainingTarget9043), and 20-24 % of the runners dip 10-13 % before they run, so a runner reads as a loss.
 * The hour research rows already say which came first (ResearchRows8877.pathJson9013: the low before the peak, the peak,
 * the low), and nothing learned from that.
 *
 * This head learns exactly that target from the bot's own rows: for each hour research row of a meme lane, joined on
 * (mint, decision time) to the dataset row that holds the decision's features (TreeRanker8737.rowVector9069, the same
 * vector the tree ranker trains on), did the price reach +[TARGET_PCT_9069] % before a stop of S % touched
 * (ResearchRows8877.stopFirst9013, the cautious side: a target touched, lost and regained reads as stopped)?
 *  - MODEL: TreeRanker8737's boosted trees fitted to "caught" (1 / 0); one coin weighs one in total.
 *  - CHOICE: the stop ([STOPS_9069], never wider than the 25 % a position can hold: LaunchSniper8748.ruleStop8949) and the
 *    share it buys ([QUANTILES_9069]) are chosen the way RunnerModel8861 chooses: fitted on the coins first seen in the
 *    oldest 60 %, chosen on the next 20 % (mean less one SE, [MIN_VALID_PICKS_9069]+ picks), and read on the newest 20 %,
 *    each cut embargoed by the hour the label needs.
 *  - VALUE of a pick, net of its cost: the stop when the stop came first; +[TARGET_PCT_9069] % net when the gross price covered the target and costs
 *    (the runner above it is not credited); else the hour's close, never under the stop. One pick per coin: the first
 *    read the model flags.
 *  - ARMED only on that held-out record: [MIN_TEST_PICKS_9069]+ picks, mean two SE above zero, still positive without
 *    its best pick. Offline on the 9068 capture (in-app features, this split): 137 picks, 73 % caught, +7.5 +/- 1.6 % net
 *    against every coin's first read 44 % / +0.2 %.
 *  - LIVE: the first read a coin's score crosses the cut is the signal; it stands for [FIRE_TTL_MS_9069] (a later read
 *    is not the entry the record graded). Armed, it is market evidence (CandidateAdmission8136), answers the lane priors
 *    (LaneAuthority8577) and an admitted position holds on the chosen stop (LaunchSniper8748.ruleStopMag8949 ->
 *    StopAuthority7887, the sweep floor and the lane hard cap). Hard safety, sellability, the LP rules, balance, the
 *    economics doors and LiveDiscipline8985's own live record of this kind still decide.
 * Nothing is hand-set but the target (the owner's regular trade zone starts at +25 %) and the stop ceiling.
 *
 * V5.0.9071 §NOT_FOR_LAUNCHES — the 9068 launch hours (12,114 launches in 10-second bars) grade "+25 % before -25 %" on
 * pump.fun launches entered at the bot's 10 s delay at -3.4 % for every launch and -1.7 % for a model's best tenth: the
 * moves are there but a launch is past +25 % before a 10 s fill, and its dips run past the stop. The hour research rows
 * this head learns from price the entry at the decision, not the fill. Split, this head's own held-out picks were
 * non-pump 77 picks, 88 % caught, +12.9 +/- 1.4 % and pump.fun 60 picks, 53 %, +0.6 +/- 3.0 %. So it learns, is graded
 * and serves on coins that are not pump.fun launches ([launchMint9071]); launches are the launch-tape models' (wider
 * exits, graded at the bot's own fill delay).
 */
object CatchHead9069 {
    const val KIND_9069 = "CATCH_HEAD_9069"
    private const val TARGET_PCT_9069 = 25.0
    private val STOPS_9069 = listOf(15.0, 25.0)
    private val QUANTILES_9069 = listOf(0.8, 0.9, 0.95)
    private const val HOUR_MS_9069 = 3_600_000L
    internal const val FIRE_TTL_MS_9069 = 90_000L
    private const val MIN_VALID_PICKS_9069 = 30
    internal const val MIN_TEST_PICKS_9069 = 60
    private val MIN_TRAIN_ROWS_9069 = (10 * TreeRanker8737.MIN_LEAF_W).toInt()
    private const val RUN_EVERY_MS = 3L * HOUR_MS_9069
    private const val MAX_ROWS_9069 = 20_000
    private const val TREES_9069 = 120
    private const val MINT_KEY = "\"mint\":\""
    private const val HOUR_KEY = "\"horizonMs\":3600000,"
    private const val PATH_KEY = "\"path9013\":"

    /** One hour research row's path, all % of the decision price: gross peak, gross low, low before the peak, 1 h close. */
    internal class Path9069(val peak: Double, val min: Double, val dip: Double, val gross: Double, val cost: Double)
    internal class Row9069(val mint: String, val t: Long, val x: DoubleArray, val p: Path9069)

    internal class Record9069 {
        var n = 0; var sum = 0.0; var sq = 0.0; var best = Double.NEGATIVE_INFINITY; var hits = 0; var runners = 0
        fun add(v: Double, caught: Boolean, runner: Boolean) {
            n++; sum += v; sq += v * v; if (v > best) best = v; if (caught) hits++; if (runner) runners++
        }
        val mean: Double get() = if (n > 0) sum / n else Double.NaN
        val se: Double get() = if (n > 1) kotlin.math.sqrt(((sq - n * mean * mean) / (n - 1)).coerceAtLeast(0.0) / n) else Double.NaN
        val exBest: Double get() = if (n > 1) (sum - best) / (n - 1) else Double.NaN
        val hitRate: Double get() = if (n > 0) hits.toDouble() / n else Double.NaN
        val runnerRate: Double get() = if (n > 0) runners.toDouble() / n else Double.NaN
        fun line(): String = if (n == 0) "n0" else "n$n/${f1(mean)}±${if (se.isFinite()) "%.1f".format(java.util.Locale.US, se) else "-"}%/" +
            "caught${hits * 100 / n}%/2x+${runners * 100 / n}%"
    }

    internal class Fit9069(val stop: Double, val q: Double, val model: TreeRanker8737.Model, val theta: Double,
                           val test: Record9069, val base: Record9069, val armed: Boolean, val rows: Int, val atMs: Long)

    // ── pure ──

    private fun f1(v: Double): String = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"

    /** Pure: "mint|t" of a dataset or research line, read from its leading text ({"t":N,"horizonMs":N,"mint":"..."), or null. */
    internal fun keyOf9069(line: String): String? {
        if (!line.startsWith("{\"t\":")) return null
        var i = 5; var t = 0L
        while (i < line.length && i < 25 && line[i] in '0'..'9') { t = t * 10L + (line[i] - '0'); i++ }
        if (i == 5 || i >= line.length || line[i] != ',') return null
        val m = line.indexOf(MINT_KEY, i)
        if (m < 0 || m > i + 40) return null
        val s = m + MINT_KEY.length
        val e = line.indexOf('"', s)
        if (e <= s) return null
        return line.substring(s, e) + "|" + t
    }

    /** Pure (V5.0.9071): a pump.fun launch mint, the same test the tree vector's isPump column makes. */
    internal fun launchMint9071(mint: String): Boolean = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint.trim())

    /** Pure: a research line can carry an hour path (cheap text test before any parse). */
    internal fun hourPathLine9069(line: String): Boolean = line.contains(HOUR_KEY) && line.contains(PATH_KEY)

    /** Pure: the hour path of a parsed research row of a meme lane, or null (another horizon or lane, a sampled endpoint, no path). */
    internal fun pathOf9069(o: org.json.JSONObject): Path9069? {
        if (o.optLong("horizonMs", 0L) != HOUR_MS_9069) return null
        if (o.optString("lane", "").trim().uppercase() !in EdgeModel8537.LANES) return null
        if (RunnerResearchContract9050.sampledEndpoint(o.optString("reason", ""), o.optString("pathKind9050", ""))) return null
        val path = o.optJSONObject("path9013") ?: return null
        val peak = o.optDouble("peakPct", Double.NaN); val min = o.optDouble("minPct", Double.NaN); val cost = o.optDouble("cost", Double.NaN)
        if (!peak.isFinite() || !min.isFinite() || !cost.isFinite() || cost < 0.0) return null
        return Path9069(peak, min, path.optDouble("dip", Double.NaN), o.optDouble("gross", Double.NaN), cost)
    }

    /** Pure: did the target come with the stop untouched? null when the row cannot say. */
    internal fun caught9069(p: Path9069, stopPct: Double, targetPct: Double = TARGET_PCT_9069): Boolean? =
        ResearchRows8877.stopFirst9013(p.dip, p.peak, p.min, stopPct, targetPct + p.cost)?.let { stopFirst -> !stopFirst && p.peak >= targetPct + p.cost }

    /** Pure: the pick's value net of cost (%): the stop, the target, or the hour's close never under the stop; null when unknown. */
    internal fun value9069(p: Path9069, stopPct: Double, targetPct: Double = TARGET_PCT_9069): Double? {
        val stopFirst = ResearchRows8877.stopFirst9013(p.dip, p.peak, p.min, stopPct, targetPct + p.cost) ?: return null
        return when {
            stopFirst -> -stopPct - p.cost
            p.peak >= targetPct + p.cost -> targetPct
            else -> (if (p.gross.isFinite()) maxOf(p.gross, -stopPct) else -stopPct) - p.cost
        }
    }

    /** Pure: the first read per coin of [rows] (time order) whose score reaches [theta], valued at [stopPct]. */
    private fun picks9069(rows: List<Row9069>, scores: DoubleArray, theta: Double, stopPct: Double): Record9069 {
        val r = Record9069(); val seen = HashSet<String>()
        for (i in rows.indices) {
            if (!(scores[i] >= theta) || rows[i].mint in seen) continue
            seen.add(rows[i].mint)
            val v = value9069(rows[i].p, stopPct) ?: continue
            r.add(v, caught9069(rows[i].p, stopPct) == true, rows[i].p.peak >= 100.0)
        }
        return r
    }

    /** Pure: the held-out bar — [MIN_TEST_PICKS_9069]+ picks, mean two SE above zero, positive without the best pick. */
    internal fun proves9069(r: Record9069): Boolean = r.n >= MIN_TEST_PICKS_9069 && r.mean.isFinite() && r.se.isFinite() &&
        r.mean - 2.0 * r.se > 0.0 && r.exBest > 0.0

    private fun fit(rows: List<Row9069>, stopPct: Double, atMs: Long): TreeRanker8737.Model? {
        val use = rows.filter { caught9069(it.p, stopPct) != null }
        if (use.size < MIN_TRAIN_ROWS_9069) return null
        val per = use.groupingBy { it.mint }.eachCount()
        return TreeRanker8737.train8737(use.map { it.x }, use.map { if (caught9069(it.p, stopPct) == true) 1.0 else 0.0 },
            use.map { 1.0 / (per[it.mint] ?: 1) }, atMs, trees = TREES_9069, rowFrac = 0.5, colFrac = 0.5)
    }

    private fun scores(m: TreeRanker8737.Model, rows: List<Row9069>): DoubleArray = DoubleArray(rows.size) { m.predict(rows[it].x) }

    /**
     * Pure: the head fitted on [all] (any order): stop and share chosen on the validation coins, the record read on the
     * test coins by a model that saw neither, and the live model refitted on every row. null when the rows cannot split.
     */
    internal fun fit9069(all: List<Row9069>, atMs: Long): Fit9069? {
        val rows = all.sortedBy { it.t }
        val first = HashMap<String, Long>()
        for (r in rows) if (r.mint !in first) first[r.mint] = r.t
        val starts = first.values.sorted()
        if (starts.size < 5) return null
        val validStart = starts[starts.size * 6 / 10]; val testStart = starts[starts.size * 8 / 10]
        fun firstOf(r: Row9069) = first[r.mint] ?: r.t
        val train = rows.filter { firstOf(it) < validStart && it.t + HOUR_MS_9069 <= validStart }
        val valid = rows.filter { firstOf(it) in validStart until testStart && it.t + HOUR_MS_9069 <= testStart }
        val test = rows.filter { firstOf(it) >= testStart }
        val testTrain = rows.filter { firstOf(it) < testStart && it.t + HOUR_MS_9069 <= testStart }
        var best: Pair<Double, Double>? = null; var bestLower = Double.NEGATIVE_INFINITY
        for (stop in STOPS_9069) {
            val m = fit(train, stop, atMs) ?: continue
            val fitted = scores(m, train); val vs = scores(m, valid)
            for (q in QUANTILES_9069) {
                val rec = picks9069(valid, vs, RunnerModel8861.quantile8861(fitted, q), stop)
                if (rec.n < MIN_VALID_PICKS_9069 || !rec.se.isFinite()) continue
                val lower = rec.mean - rec.se
                if (lower > bestLower + 1e-9) { bestLower = lower; best = stop to q }   // a tie keeps the larger share: more trades
            }
        }
        val (stop, q) = best ?: return null
        val mt = fit(testTrain, stop, atMs) ?: return null
        val rec = picks9069(test, scores(mt, test), RunnerModel8861.quantile8861(scores(mt, testTrain), q), stop)
        val base = picks9069(test, DoubleArray(test.size) { 0.0 }, 0.0, stop)
        val m = fit(rows, stop, atMs) ?: return null
        return Fit9069(stop, q, m, RunnerModel8861.quantile8861(scores(m, rows), q), rec, base, proves9069(rec), rows.size, atMs)
    }

    // ── the run (its own worker, one batch turn) ──

    @Volatile private var policy: Fit9069? = null
    /** V5.0.9133 — the head's record reaches a live decision. */
    internal fun armed9133(): Boolean = policy?.armed == true
    @Volatile private var status = "not-run"
    @Volatile private var lastRunMs = 0L
    private val running = AtomicBoolean(false)
    private val exec = com.lifecyclebot.util.AppDispatchers.lowPriorityResearch

    private const val DEFER_RETRY_MS_9652 = 5L * 60_000L

    /** Reads the hour paths, then only the dataset lines that hold their decisions; newest [MAX_ROWS_9069] joined rows. */
    internal fun rowsOf9069(research: Sequence<String>, dataset: Sequence<String>, epochMs: Long): List<Row9069> {
        val paths = HashMap<String, MutableMap<String, Path9069>>()
        val lanePool = HashMap<String, String>(16)
        val keyPool = HashMap<String, String>(2048)
        for (line in research) {
            com.lifecyclebot.engine.JobCost8813.cooperate9043()
            if (!hourPathLine9069(line)) continue
            // Fast pre-filter before full JSONObject DOM parse on 200k+ research lines.
            if (line.contains("SAMPLED_ENDPOINT") || !line.contains("\"peakPct\":") ||
                !line.contains("\"minPct\":") || !line.contains("\"cost\":")) continue
            val rawKey = keyOf9069(line) ?: continue
            if (LearningEpoch8164.preEpoch8164((rawKey.substringAfterLast('|').toLongOrNull() ?: 0L) + HOUR_MS_9069, epochMs)) continue
            val o = try { org.json.JSONObject(line) } catch (_: Throwable) { continue }
            val p = pathOf9069(o) ?: continue
            val rawLane = o.optString("lane")
            val lane = lanePool.getOrPut(rawLane) { rawLane }
            val key = keyPool.getOrPut(rawKey) { rawKey }
            paths.getOrPut(key) { HashMap(4) }[lane] = p
        }
        val out = ArrayList<Row9069>()
        val mintPool = HashMap<String, String>(2048)
        for (line in dataset) {
            com.lifecyclebot.engine.JobCost8813.cooperate9043()
            val key = keyOf9069(line) ?: continue
            val byLane = paths[key] ?: continue
            if (launchMint9071(key.substringBeforeLast('|'))) continue   // V5.0.9071 — not for launches
            val o = try { org.json.JSONObject(line) } catch (_: Throwable) { continue }
            val lane = o.optString("lane", "")
            // V5.0.9672 — validate lane, mcap and venue provenance BEFORE removing (key, lane) from paths (fixes 9652 ordering defect).
            val p = byLane[lane] ?: continue
            if (lane.trim().uppercase() !in EdgeModel8537.LANES || !o.optDouble("mcap", Double.NaN).isFinite()) continue
            val rawMint = ResearchAsset9085.identity(o)
            // the venue-price provenance gate every learner of the dataset applies (EdgeModel8537.venueScopedForLearning8663)
            if (!EdgeModel8537.venueScopedForLearning8663(rawMint, if (o.has("modelEpoch")) o.optInt("modelEpoch") else null)) continue
            byLane.remove(lane)
            if (byLane.isEmpty()) paths.remove(key)
            val mint = mintPool.getOrPut(rawMint) { rawMint }
            out.add(Row9069(mint, o.optLong("t", 0L), TreeRanker8737.rowVector9069(o, mint, lane), p))
        }
        out.sortBy { it.t }
        return if (out.size > MAX_ROWS_9069) out.subList(out.size - MAX_ROWS_9069, out.size).toList() else out
    }

    /** Starts a run on the head's own worker when one is due (cheap when not). */
    private fun maybeRun9069(nowMs: Long) {
        if (nowMs - lastRunMs < RUN_EVERY_MS) return
        // V5.0.9133 — an unarmed head runs only while charging and the loop keeps up (EngineBudget9133)
        if (!com.lifecyclebot.engine.EngineBudget9133.mayRun9133("catchHead9069")) return
        if (!running.compareAndSet(false, true)) return
        lastRunMs = nowMs
        exec.execute {
            try {
                // V5.0.9701 — the run reads two files and returns a fit, so it is made on the lab process's heap; the same code
                // runs here, under the batch turn, when the lab did not answer
                if (!runInLab9701(nowMs)) com.lifecyclebot.engine.JobCost8813.measureBackground8817("catchHead9069") { runOnce9069(nowMs) }
            }
            catch (_: com.lifecyclebot.engine.JobCost8813.BatchDeferred9043) {
                // V5.0.9652 — cool down instead of resetting to 0L (which re-read 190 MB files on every decision).
                lastRunMs = (nowMs - RUN_EVERY_MS + DEFER_RETRY_MS_9652).coerceAtLeast(1L)
                status = "deferred: batch turn"
            }
            catch (t: Throwable) { status = "failed:${t.javaClass.simpleName}" }
            finally { running.set(false) }
        }
    }

    private fun runOnce9069(nowMs: Long) {
        val research = ResearchRows8877.file8877()?.takeIf { it.isFile }
        val dataset = EdgeModel8537.datasetFile9069()?.takeIf { it.isFile }
        if (research == null || dataset == null) { status = if (research == null) "no research file" else "no dataset file"; return }
        publish9701(outcomeOf9701(research, dataset, LearningEpoch8164.epochMs8164(), nowMs), "here")
    }

    /** What a run found: the fit (null when the rows cannot split), and the rows and coins it read. */
    internal class Outcome9701(val fit: Fit9069?, val rows: Int, val coins: Int)

    private fun publish9701(o: Outcome9701, where: String) {
        val f = o.fit
        if (f == null) { status = "unfit rows=${o.rows} coins=${o.coins} where9701=$where"; return }
        policy = f
        status = "ran rows=${f.rows} stop=${f.stop.toInt()}% top${kotlin.math.round((1.0 - f.q) * 100).toInt()}% " + (if (f.armed) "ARMED" else "SHADOW") + " where9701=$where"
    }

    private fun runInLab9701(nowMs: Long): Boolean = try {
        val research = ResearchRows8877.file8877()?.takeIf { it.isFile }
        val dataset = EdgeModel8537.datasetFile9069()?.takeIf { it.isFile }
        if (research == null || dataset == null) false else {
            val out = com.lifecyclebot.engine.LabProcess8906.catchHead9701(research, dataset, LearningEpoch8164.epochMs8164(), nowMs)
            if (out == null) false else { try { publish9701(readOutcome9701(out), "lab") } finally { out.delete() }; true }
        }
    } catch (_: Throwable) { false }

    /** In the lab: one run, written to [out] ([readOutcome9701] reads it back bit for bit). */
    internal fun runToFile9701(research: java.io.File, dataset: java.io.File, epoch: Long, nowMs: Long, out: java.io.File) =
        writeOutcome9701(outcomeOf9701(research, dataset, epoch, nowMs), out)

    internal fun writeOutcome9701(o: Outcome9701, out: java.io.File) {
        java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(out))).use { w ->
            w.writeInt(o.rows); w.writeInt(o.coins)
            val f = o.fit
            w.writeBoolean(f != null)
            if (f == null) return@use
            w.writeDouble(f.stop); w.writeDouble(f.q); w.writeDouble(f.theta); w.writeBoolean(f.armed); w.writeInt(f.rows); w.writeLong(f.atMs)
            for (r in listOf(f.test, f.base)) {
                w.writeInt(r.n); w.writeDouble(r.sum); w.writeDouble(r.sq); w.writeDouble(r.best); w.writeInt(r.hits); w.writeInt(r.runners)
            }
            w.writeInt(f.model.edges.size)
            TreeRanker8737.write8865(w, f.model, EdgeModel8537.MODEL_EPOCH_8642, 0L)
        }
    }

    internal fun readOutcome9701(file: java.io.File): Outcome9701 =
        java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(file))).use { i ->
            val rows = i.readInt(); val coins = i.readInt()
            if (!i.readBoolean()) return@use Outcome9701(null, rows, coins)
            val stop = i.readDouble(); val q = i.readDouble(); val theta = i.readDouble(); val armed = i.readBoolean()
            val fitRows = i.readInt(); val atMs = i.readLong()
            fun record() = Record9069().apply {
                n = i.readInt(); sum = i.readDouble(); sq = i.readDouble(); best = i.readDouble(); hits = i.readInt(); runners = i.readInt()
            }
            val test = record(); val base = record()
            val model = requireNotNull(TreeRanker8737.read8865(i, i.readInt(), EdgeModel8537.MODEL_EPOCH_8642, 0L)) { "catch model unreadable" }
            Outcome9701(Fit9069(stop, q, model, theta, test, base, armed, fitRows, atMs), rows, coins)
        }

    /** One whole run over the two files: the same code in either process. */
    internal fun outcomeOf9701(research: java.io.File, dataset: java.io.File, epoch: Long, nowMs: Long): Outcome9701 {
        val rows = research.inputStream().use { r -> dataset.inputStream().use { d ->
            val earliest = (epoch - HOUR_MS_9069).coerceAtLeast(0L)
            rowsOf9069(ResearchLineReader9291.rows(r, earliest, com.lifecyclebot.engine.JobCost8813::cooperate9043),
                ResearchLineReader9291.rows(d, earliest, com.lifecyclebot.engine.JobCost8813::cooperate9043), epoch)
        } }
        return Outcome9701(fit9069(rows, nowMs), rows.size, HashSet<String>(rows.size).also { s -> for (r in rows) s.add(r.mint) }.size)
    }

    /** Test seam: publish [f] as the live policy without reading files. */
    internal fun publishForTest9069(f: Fit9069?) { policy = f; firstFlag.clear(); admitted.clear() }

    // ── live ──

    private val firstFlag = ConcurrentHashMap<String, Long>()
    private val lateCounted: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val admitted = ConcurrentHashMap<String, Pair<Double, Long>>()   // mint -> (stop %, admitted at)
    private val flagged = AtomicLong(); private val shadow = AtomicLong(); private val late = AtomicLong()
    private val served = AtomicLong(); private val admits = AtomicLong(); private val held = AtomicLong()

    /** Pure: does a flag first raised at [firstMs] still stand at [nowMs]? */
    internal fun stands9069(firstMs: Long, nowMs: Long): Boolean = nowMs - firstMs in 0L..FIRE_TTL_MS_9069

    /** CandidateAdmission8136: the armed head's pick on [ts] in [lane] at [costPct] as market evidence, or null. */
    fun evidence9069(ts: TokenState, lane: String, costPct: Double, nowMs: Long): CandidateAdmission8136.Evidence8136? {
        maybeRun9069(nowMs)
        val p = policy ?: return null
        if (lane.trim().uppercase() !in EdgeModel8537.LANES || !costPct.isFinite() || launchMint9071(ts.mint)) return null
        val score = p.model.predict(TreeRanker8737.vectorOf(EdgeModel8537.rawCosted9069(ts, lane, costPct, nowMs), ts.mint))
        if (!(score >= p.theta)) return null
        if (firstFlag.size > 5_000) { firstFlag.entries.removeIf { nowMs - it.value > 2L * HOUR_MS_9069 }; lateCounted.retainAll(firstFlag.keys) }
        val prior = firstFlag.putIfAbsent(ts.mint, nowMs)
        if (prior == null) flagged.incrementAndGet()
        val first = prior ?: nowMs
        // V5.0.9074 — the live counters are per coin (a flagged coin is read again on every decision while it stands)
        if (!stands9069(first, nowMs)) { if (lateCounted.add(ts.mint)) late.incrementAndGet(); return null }
        if (!p.armed) { if (prior == null) shadow.incrementAndGet(); return null }
        served.incrementAndGet()
        return CandidateAdmission8136.Evidence8136(KIND_9069, "+${TARGET_PCT_9069.toInt()}% before -${p.stop.toInt()}%, top ${kotlin.math.round((1.0 - p.q) * 100).toInt()}%",
            p.test.n, p.test.exBest, p.test.se, runnerRate = p.test.runnerRate, netOfCost = true)
    }

    /** CandidateAdmission8136 (LIVE): a coin admitted on this head's pick holds on the chosen stop once bought. */
    fun noteAdmission9069(mint: String, kind: String, terminal: String, nowMs: Long = System.currentTimeMillis()) {
        if (kind != KIND_9069 || terminal != "ADMIT" || mint.isBlank()) return
        val stop = policy?.stop ?: return
        if (admitted.size > 2_000) admitted.entries.removeIf { nowMs - it.value.second > HOUR_MS_9069 }
        admitted[mint] = stop to nowMs
        admits.incrementAndGet()
    }

    /** LaunchSniper8748.ruleStopMag8949: the chosen stop for the position on [mint] entered at [entryMs], or null. */
    fun stopMag9069(mint: String, entryMs: Long): Double? {
        val (stop, at) = admitted[mint] ?: return null
        return LaunchSniper8748.ruleStop8949(stop, at, entryMs)?.also { held.incrementAndGet() }
    }

    /** V5.0.9074 — TradePath9074's one-line state of this head. */
    fun brief9074(): String {
        val p = policy ?: return "catchHead=${status.substringBefore(' ')}"
        return "catchHead=${if (p.armed) "ARMED" else "SHADOW"} test n${p.test.n}/${f1(p.test.mean)}% (needs n$MIN_TEST_PICKS_9069) served=${served.get()} admitted=${admits.get()} held=${held.get()}"
    }

    fun statusLine9069(): String {
        maybeRun9069(System.currentTimeMillis())
        val p = policy
        return "catchHead9069[$status " + (if (p == null) "" else "test{picks ${p.test.line()} of every coin ${p.base.line()}} cut=${"%.3f".format(java.util.Locale.US, p.theta)} ") +
            "live{flagged=${flagged.get()} shadow=${shadow.get()} lateRead=${late.get()} evidenceServed=${served.get()} admitted=${admits.get()} heldOnStop=${held.get()}} " +
            "rule=non-pump hour research rows joined to their decision's features -> reached +${TARGET_PCT_9069.toInt()}% net before the stop; stop and share chosen on " +
            "the next 20% of coins, armed on the newest 20% only (n>=$MIN_TEST_PICKS_9069, mean-2SE>0, positive without its best); first flagged read per coin]"
    }
}
