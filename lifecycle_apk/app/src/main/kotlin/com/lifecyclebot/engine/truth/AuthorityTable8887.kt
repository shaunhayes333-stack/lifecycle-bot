package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.JobCost8813
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8887 §THE_HOURLY_AUTHORITY_TABLE (plan W2) — "every hour, replays the last 48 h of decisions ... with no look-ahead
 * and an embargo. It grades each door, score band, setup ... on ex-top-3 mean, median and halves, deflated for the number
 * tried. It publishes one authority table." Owner: "there are 60,000% profit opportunities out there literally every day".
 *
 * The rows are the device's own: every meme decision's research rows (ResearchRows8877, 8884) — the decision's lane,
 * admitted or not, the refusal it met, stage, setup, forecast, V3 score, cap and pool, with its net (after the round trip)
 * read 1 h, 4 h and 24 h after it. Once an hour, for each horizon on its own:
 *  - window: decisions of the last 48 h whose read is in (decided at least one horizon ago: the embargo; a row is written
 *    only when its read lands, and a row whose clock says otherwise is not used). Nothing later than a row's own read
 *    enters it: no look-ahead.
 *  - cells, within each lane: the lane itself; admitted / refused; each refusal door (FdgGate8365.gateKey8392 of the reason,
 *    refused rows only); each stage; each setup; and the quintile of the window's own V3 score, forecast, cap and pool
 *    (cut points from the window itself, published with the table: no hand-set band).
 *  - per cell: n, mean, median, the mean without its three best rows, the standard error, and the means of its earlier and
 *    later halves (in decision order).
 *  - deflation: k = the cells of that horizon holding [MIN_N_8887]+ rows; the margin is CryptoTrend8886.familyZ8886(k) standard
 *    errors (Šidák: the one-SE confidence held across every cell tried).
 *  - verdict: PAYS when the ex-top-3 mean clears the margin and both halves are positive; LOSES when the mean is below zero by
 *    the margin and both halves are negative; otherwise UNPROVEN. A 4 h / 24 h read the price source could not price (8884
 *    NO_PRICE) stays in its cells as unpriced: PAYS is read with it counted as a total loss, LOSES without it, so a dead coin
 *    can flatter neither; a late read (8884 LATE_READ) is not that horizon's read and is left out.
 *
 * Published: the brief (one line per horizon with its graded cells, the margin, and the best and worst), the table file
 * ([FILE_8887], saved with the report), and [verdict8887] / [band8887] for the authority consumers. Measurement and
 * publication only in this build: nothing refuses or admits on it yet.
 */
object AuthorityTable8887 {
    private const val FILE_8887 = "authority_table_8887.json"
    internal const val MIN_N_8887 = 20
    internal const val WINDOW_MS_8887 = 48L * 3_600_000L
    internal val HORIZONS_8887 = longArrayOf(3_600_000L, 4L * 3_600_000L, 24L * 3_600_000L)
    private const val RUN_EVERY_MS_8887 = 3_600_000L
    private const val FIRST_RUN_DELAY_MS_8887 = 10L * 60_000L
    private val BANDED_8887 = listOf("v3", "pred", "mcap", "liq")
    private const val LATE_8887 = "LATE_READ_8884:"
    private const val UNPRICED_8887 = "NO_PRICE_JUP_8884:"
    private const val PRICED_8887 = "JUP_8884:"
    /** A token position's floor: an unpriced read counted as everything lost (the leaderboard's own -100 % clamp). */
    internal const val TOTAL_LOSS_8887 = -100.0

    enum class Verdict8887 { PAYS, LOSES, UNPROVEN }

    /** One decision's read, as the research row carries it. */
    internal data class Row8887(val atMs: Long, val horizonMs: Long, val lane: String, val admitted: Boolean, val stage: String,
                                val setup: String, val pred: Double, val v3: Double, val mcap: Double, val liq: Double,
                                val net: Double, val reason: String, val quarantined9043: Boolean = false, val mint: String = "")

    /** One graded cell. */
    data class Cell8887(val horizonMs: Long, val lane: String, val factor: String, val value: String, val n: Int, val unpriced: Int,
                        val mean: Double, val median: Double, val exTop3: Double, val se: Double, val half1: Double, val half2: Double,
                        val verdict: Verdict8887,
                        // V5.0.9038 §THREE_RECORDS (owner's specification DL-03): the cell carried the priced mean and median beside
                        // the worst-case (unpriced = total loss) ex-top-3, SE and halves, so one row mixed two series, and the LOSES
                        // ranking used the worst-case SE against the priced mean. The priced series now has its own SE and halves,
                        // the worst case its own mean, and the coverage is stated. The verdicts are computed exactly as before.
                        val pricedSe9038: Double = Double.NaN, val pricedHalf1_9038: Double = Double.NaN, val pricedHalf2_9038: Double = Double.NaN,
                        val worstMean9038: Double = Double.NaN, val quarantined9043: Int = 0) {
        /** Share of the cell's reads that were priced, in percent (100 when n is 0). */
        val coveragePct9038: Double get() = if (n > 0) (n - unpriced) * 100.0 / n else 100.0
    }

    // ── pure ──

    private const val HEAD_T_8887 = "{\"t\":"
    private const val HEAD_H_8887 = ",\"horizonMs\":"

    /**
     * Pure: (decision time, horizon) from a research line's head without parsing it; null when it is not a research row.
     * V5.0.9218: read by position (the head is `{"t":<digits>,"horizonMs":<digits>,`); it was a Regex find per line of a
     * ~190 MB file, a matcher, a match and its group list for each (DATA_MAP §324).
     */
    internal fun head8887(line: String): Pair<Long, Long>? {
        if (!line.startsWith(HEAD_T_8887)) return null
        var i = HEAD_T_8887.length
        val t0 = i
        while (i < line.length && line[i] in '0'..'9') i++
        if (i == t0 || !line.startsWith(HEAD_H_8887, i)) return null
        val t = line.substring(t0, i).toLongOrNull() ?: return null
        i += HEAD_H_8887.length
        val h0 = i
        while (i < line.length && line[i] in '0'..'9') i++
        if (i == h0 || i >= line.length || line[i] != ',') return null
        val h = line.substring(h0, i).toLongOrNull() ?: return null
        return t to h
    }

    /**
     * Pure (V5.0.9218): [r] with its four labels taken from [pool], so every row of a pass shares one String per distinct
     * lane, stage, setup and reason. The owner's heap map of 2 Dec 00:38 (5.0.9161) caught a pass on its thread: 11.7 MB
     * of rows and 23 MB of these four labels, a separate copy in every row (DATA_MAP §324).
     */
    internal fun pooled9218(r: Row8887, pool: HashMap<String, String>): Row8887 {
        fun one(s: String) = pool.getOrPut(s) { s }
        return r.copy(mint = if (r.mint.isBlank()) r.mint else one(r.mint), lane = one(r.lane), stage = one(r.stage), setup = one(r.setup), reason = one(r.reason))
    }

    /** Pure: retain priced and explicitly unavailable outcomes in their original cohort; reject late or malformed reads. */
    internal fun row8887(o: JSONObject): Row8887? {
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val lane = o.optString("lane").trim().uppercase()
        val read = ResearchEvidence9043.read9043(o)
        // Missing outcomes keep the ORIGINAL door. A LOSTMARK/read-source wrapper must not create a fully priced
        // survivor cell. Quarantined marks remain unavailable in that cohort, with their own diagnostic count.
        if (lane.isBlank() || !read.cohortEligible) return null
        return Row8887(o.optLong("t", 0L), o.optLong("horizonMs", 0L), lane,
            o.optBoolean("admitted"), o.optString("stage"), o.optString("setup"), d("pred"), d("v3"), d("mcap"), d("liq"),
            read.net, read.originalReason, read.quality == ResearchEvidence9043.Quality.QUARANTINED, ResearchAsset9085.identity(o))
    }

    /** Pure: is [r] inside the window at [nowMs] for its horizon — decided in the last 48 h and read (decided one horizon ago)? */
    internal fun inWindow8887(r: Row8887, nowMs: Long): Boolean =
        r.atMs > 0L && r.atMs >= nowMs - WINDOW_MS_8887 && r.atMs + r.horizonMs <= nowMs

    /** Pure: the four inner quintile cut points of [values] (finite only); null with fewer than five. */
    internal fun cuts8887(values: List<Double>): DoubleArray? {
        val s = values.filter { it.isFinite() }.sorted()
        if (s.size < 5) return null
        return DoubleArray(4) { i -> s[((i + 1) * s.size) / 5] }
    }

    /** Pure: the quintile ("Q1".."Q5") of [v] under [cuts]; null when either is missing. */
    fun band8887(v: Double, cuts: DoubleArray?): String? {
        if (cuts == null || !v.isFinite()) return null
        return "Q" + (1 + cuts.count { v >= it })
    }

    /** Pure: the stats of [nets] in decision order and its verdict under the family margin [z]. */
    /** Pure: (mean, se, earlier-half mean, later-half mean) of [x] in decision order (population variance, as proofOf8546). */
    private fun moments8887(x: List<Double>): DoubleArray {
        val n = x.size
        if (n == 0) return doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN)
        val mean = x.average()
        val variance = (x.sumOf { it * it } / n - mean * mean).coerceAtLeast(0.0)
        val se = if (n > 1) kotlin.math.sqrt(variance / n) else Double.NaN
        val h1 = x.take(n / 2).let { if (it.isEmpty()) Double.NaN else it.average() }
        val h2 = x.drop(n / 2).let { if (it.isEmpty()) Double.NaN else it.average() }
        return doubleArrayOf(mean, se, h1, h2)
    }

    /**
     * Pure: the stats of [nets] in decision order (NaN = a read the price source could not price) and the verdict under the
     * family margin [z]. Each verdict is read where the unpriced reads cannot flatter it: PAYS with every unpriced read
     * counted as a total loss ([TOTAL_LOSS_8887]); LOSES on the priced reads alone. Mean and median are of the priced reads.
     */
    internal fun grade8887(horizonMs: Long, lane: String, factor: String, value: String, nets: List<Double>, z: Double,
                          quarantined9043: Int = 0, laneRunnerRate9154: Double = Double.NaN): Cell8887 {
        val n = nets.size
        val priced = nets.filter { it.isFinite() }
        val worst = nets.map { if (it.isFinite()) it else TOTAL_LOSS_8887 }
        val sortedP = priced.sorted()
        val median = when {
            sortedP.isEmpty() -> Double.NaN
            sortedP.size % 2 == 1 -> sortedP[sortedP.size / 2]
            else -> (sortedP[sortedP.size / 2 - 1] + sortedP[sortedP.size / 2]) / 2.0
        }
        val w = moments8887(worst)
        val exTop3 = if (n > 3) worst.sorted().dropLast(3).average() else Double.NaN
        val p = moments8887(priced)
        val verdict = when {
            n >= MIN_N_8887 && w[1].isFinite() && exTop3.isFinite() && exTop3 - z * w[1] > 0.0 && w[2] > 0.0 && w[3] > 0.0 -> Verdict8887.PAYS
            // V5.0.9154 — or its runner rate beats the lane's by the same margin, both halves positive (unpriced = total loss)
            n >= MIN_N_8887 && factor != "lane" && RunnerProof9154.proves9154(RunnerProof9154.runners9154(worst), n, laneRunnerRate9154, z, w[2], w[3]) -> Verdict8887.PAYS
            priced.size >= MIN_N_8887 && p[1].isFinite() && p[0] + z * p[1] < 0.0 && p[2] < 0.0 && p[3] < 0.0 -> Verdict8887.LOSES
            else -> Verdict8887.UNPROVEN
        }
        return Cell8887(horizonMs, lane, factor, value, n, n - priced.size, p[0], median, exTop3, w[1], w[2], w[3], verdict,
            pricedSe9038 = p[1], pricedHalf1_9038 = p[2], pricedHalf2_9038 = p[3], worstMean9038 = w[0],
            quarantined9043 = quarantined9043)   // V5.0.9038 / 9043
    }

    /** Pure: every cell of one horizon's [rows] (any order), graded; and the cut points used. */
    internal fun table8887(horizonMs: Long, rows: List<Row8887>): Pair<List<Cell8887>, Map<String, DoubleArray>> {
        val byCell = LinkedHashMap<String, ArrayList<Double>>()
        val cellMeta = LinkedHashMap<String, Triple<String, String, String>>()
        val quarantined = HashMap<String, Int>()
        val cutsOut = HashMap<String, DoubleArray>()
        val byLane = LinkedHashMap<String, ArrayList<Row8887>>()
        for (r in rows) {
            if (r.mint.isBlank()) continue
            byLane.getOrPut(r.lane) { ArrayList() }.add(r)
        }
        val keyCache = HashMap<String, HashMap<String, HashMap<String, String>>>(16)
        for ((lane, records) in byLane) {
            records.sortBy { it.atMs }
            val coinIds = HashMap<String, Int>(records.size)
            val first = ArrayList<Row8887>(records.size)
            for (r in records) {
                if (coinIds.putIfAbsent(r.mint, first.size) == null) first.add(r)
            }
            val counted = HashMap<String, java.util.BitSet>()
            val cuts = HashMap<String, DoubleArray>(4)
            for (f in BANDED_8887) {
                val vals = ArrayList<Double>(first.size)
                for (r in first) vals.add(when (f) { "v3" -> r.v3; "pred" -> r.pred; "mcap" -> r.mcap; else -> r.liq })
                val c = cuts8887(vals)
                if (c != null) {
                    cuts[f] = c
                    cutsOut["$lane|$f"] = c
                }
            }
            val laneCache = keyCache.getOrPut(lane) { HashMap(16) }
            var rowIndex9510 = 0
            for (r in records) {
                if ((rowIndex9510++ and 31) == 0) JobCost8813.cooperate9043()
                val coinId = coinIds.getValue(r.mint)
                fun add(factor: String, value: String?) {
                    if (value.isNullOrBlank()) return
                    val fMap = laneCache.getOrPut(factor) { HashMap(16) }
                    val fk = fMap.getOrPut(value) { "$lane\u0000$factor\u0000$value" }
                    val members = counted.getOrPut(fk) { java.util.BitSet() }
                    if (members[coinId]) return
                    members.set(coinId)
                    var list = byCell[fk]
                    if (list == null) {
                        list = ArrayList()
                        byCell[fk] = list
                        cellMeta[fk] = Triple(lane, factor, value)
                    }
                    list.add(r.net)
                    if (r.quarantined9043) quarantined[fk] = (quarantined[fk] ?: 0) + 1
                }
                add("lane", "ALL")
                add("admitted", if (r.admitted) "Y" else "N")
                if (!r.admitted && r.reason.isNotBlank()) add("door", try { FdgGate8365.gateKey8392(r.reason) } catch (_: Throwable) { r.reason })
                add("stage", r.stage)
                add("setup", r.setup)
                add("v3", band8887(r.v3, cuts["v3"]))
                add("pred", band8887(r.pred, cuts["pred"]))
                add("mcap", band8887(r.mcap, cuts["mcap"]))
                add("liq", band8887(r.liq, cuts["liq"]))
            }
        }
        val k = byCell.values.count { it.size >= MIN_N_8887 }
        val z = com.lifecyclebot.perps.CryptoTrend8886.familyZ8886(k)
        // V5.0.9154 — each lane's own runner rate, the base its cells' runner proof is measured against
        val laneRate9154 = HashMap<String, Double>()
        for ((fk, nets) in byCell) {
            val meta = cellMeta.getValue(fk)
            if (meta.second == "lane") {
                val safe = DoubleArray(nets.size) { i -> val v = nets[i]; if (v.isFinite()) v else TOTAL_LOSS_8887 }
                laneRate9154[meta.first] = RunnerProof9154.rate9154(safe.toList())
            }
        }
        var cellIndex9510 = 0
        val out = ArrayList<Cell8887>(byCell.size)
        for ((fk, nets) in byCell) {
            if ((cellIndex9510++ and 31) == 0) JobCost8813.cooperate9043()
            val meta = cellMeta.getValue(fk)
            out.add(grade8887(horizonMs, meta.first, meta.second, meta.third, nets, z,
                quarantined[fk] ?: 0, laneRate9154[meta.first] ?: Double.NaN))
        }
        return out to cutsOut
    }

    // ── state ──

    private class Table(val atMs: Long, val rows: Int, val k: Int, val z: Double, val cells: Map<String, Cell8887>, val cuts: Map<String, DoubleArray>)

    @Volatile private var tables: Map<Long, Table> = emptyMap()
    @Volatile private var status = "not run"
    @Volatile private var lastRunMs = 0L
    private val running = AtomicBoolean(false)
    private val runs = AtomicLong(0L)
    private val failures = AtomicLong(0L)
    @Volatile private var started = false
    private val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "authority-8887").apply { isDaemon = true } }

    private fun key(lane: String, factor: String, value: String) = "${lane.trim().uppercase()}|$factor|$value"

    fun file8887(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_8887) } } catch (_: Throwable) { null }

    /** ResearchRows8877.note8877 and the brief: the hourly pass starts once (first pass ten minutes in, then every hour). */
    @Synchronized fun ensureStarted8887() {
        if (started) return
        started = true
        exec.scheduleWithFixedDelay({ try { run8887(System.currentTimeMillis()) } catch (_: Throwable) { failures.incrementAndGet() } },
            FIRST_RUN_DELAY_MS_8887, RUN_EVERY_MS_8887, TimeUnit.MILLISECONDS)
    }

    private fun publish9699(built: Map<Long, Table>, nowMs: Long, where: String) {
        tables = built
        lastRunMs = nowMs
        runs.incrementAndGet()
        status = "ran where9699=$where"
        save8887(built)
    }

    /** One whole pass over the research file at [nowMs]: the tables, unpublished. The same code in either process. */
    private fun build9699(f: File, nowMs: Long): Map<Long, Table> {
        val byHorizon = HashMap<Long, ArrayList<Row8887>>()
        val pool9218 = HashMap<String, String>()   // V5.0.9218 — one String per distinct label for the pass
        ResearchLineReader9291.forEach(f, nowMs - WINDOW_MS_8887) forEachLine@{ line ->
            val (t, h) = head8887(line) ?: return@forEachLine
            if (h !in HORIZONS_8887 || t < nowMs - WINDOW_MS_8887 || t + h > nowMs) return@forEachLine
            val r = try { row8887(ResearchRow9729.of(line)) } catch (_: Throwable) { null } ?: return@forEachLine
            if (inWindow8887(r, nowMs)) byHorizon.getOrPut(h) { ArrayList() }.add(pooled9218(r, pool9218))
        }
        val built = HashMap<Long, Table>()
        for (h in HORIZONS_8887) {
            JobCost8813.cooperate9043()
            val rows = byHorizon.remove(h).orEmpty()
            val (cells, cuts) = table8887(h, rows)
            val k = cells.count { it.n >= MIN_N_8887 }
            built[h] = Table(nowMs, rows.size, k, com.lifecyclebot.perps.CryptoTrend8886.familyZ8886(k),
                cells.associateBy { key(it.lane, it.factor, it.value) }, cuts)
        }
        return built
    }

    /** In the lab: one pass over [f] at [nowMs], written to [out] bit for bit ([readTables9699] reads it back). */
    internal fun passToFile9699(f: File, nowMs: Long, out: File) = writeTables9699(build9699(f, nowMs), out)

    private fun writeTables9699(built: Map<Long, Table>, out: File) {
        java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(out))).use { o ->
            // a length-prefixed UTF-8 string: writeUTF refuses one over 64 KB
            fun s(v: String) { val b = v.toByteArray(Charsets.UTF_8); o.writeInt(b.size); o.write(b) }
            o.writeInt(built.size)
            for ((h, t) in built) {
                o.writeLong(h); o.writeLong(t.atMs); o.writeInt(t.rows); o.writeInt(t.k); o.writeDouble(t.z)
                o.writeInt(t.cuts.size)
                for ((k, v) in t.cuts) { s(k); o.writeInt(v.size); for (x in v) o.writeDouble(x) }
                o.writeInt(t.cells.size)
                for (c in t.cells.values) {
                    o.writeLong(c.horizonMs); s(c.lane); s(c.factor); s(c.value); o.writeInt(c.n); o.writeInt(c.unpriced)
                    o.writeInt(c.verdict.ordinal); o.writeInt(c.quarantined9043)
                    o.writeDouble(c.mean); o.writeDouble(c.median); o.writeDouble(c.exTop3); o.writeDouble(c.se)
                    o.writeDouble(c.half1); o.writeDouble(c.half2); o.writeDouble(c.pricedSe9038)
                    o.writeDouble(c.pricedHalf1_9038); o.writeDouble(c.pricedHalf2_9038); o.writeDouble(c.worstMean9038)
                }
            }
        }
    }

    private fun readTables9699(f: File): Map<Long, Table> =
        java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(f))).use { i ->
            fun s(): String { val b = ByteArray(i.readInt()); i.readFully(b); return String(b, Charsets.UTF_8) }
            val built = HashMap<Long, Table>()
            repeat(i.readInt()) {
                val h = i.readLong(); val at = i.readLong(); val rows = i.readInt(); val k = i.readInt(); val z = i.readDouble()
                val cuts = HashMap<String, DoubleArray>()
                repeat(i.readInt()) { val name = s(); cuts[name] = DoubleArray(i.readInt()) { i.readDouble() } }
                val cells = LinkedHashMap<String, Cell8887>()
                repeat(i.readInt()) {
                    val ch = i.readLong(); val lane = s(); val factor = s(); val value = s(); val n = i.readInt(); val unpriced = i.readInt()
                    val verdict = Verdict8887.values()[i.readInt()]; val quarantined = i.readInt()
                    val d = DoubleArray(10) { i.readDouble() }
                    cells[key(lane, factor, value)] = Cell8887(ch, lane, factor, value, n, unpriced, d[0], d[1], d[2], d[3], d[4], d[5], verdict,
                        pricedSe9038 = d[6], pricedHalf1_9038 = d[7], pricedHalf2_9038 = d[8], worstMean9038 = d[9], quarantined9043 = quarantined)
                }
                built[h] = Table(at, rows, k, z, cells, cuts)
            }
            built
        }

    /** Tests: a pass in this process and the same pass through the file, both as saved text. */
    internal fun roundTripForTest9699(f: File, nowMs: Long, tmp: File): Pair<String, String> {
        fun text(m: Map<Long, Table>) = m.toSortedMap().entries.joinToString("\n") { (h, t) ->
            "$h ${t.atMs} ${t.rows} ${t.k} ${t.z} " + t.cuts.toSortedMap().entries.joinToString { it.key + it.value.toList() } + t.cells.toSortedMap() }
        val here = build9699(f, nowMs)
        writeTables9699(here, tmp)
        return text(here) to text(readTables9699(tmp))
    }

    private fun run8887(nowMs: Long) {
        if (!running.compareAndSet(false, true)) return
        try {
            val f = ResearchRows8877.file8877()
            if (f == null || !f.exists()) { status = "no research rows yet"; return }
            // V5.0.9699 — the pass reads one file and returns a table, so it runs in the lab process, on the lab's heap. The same
            // code runs here, under the batch turn, when the lab did not answer.
            val lab9699 = try {
                com.lifecyclebot.engine.LabProcess8906.authorityTable9699(nowMs)?.let { out -> try { readTables9699(out) } finally { out.delete() } }
            } catch (_: Throwable) { null }
            if (lab9699 != null) { publish9699(lab9699, nowMs, "lab"); return }
            // Keep retained rows, grading and publication inside the same background memory turn.
            JobCost8813.measureBackground8817("authorityTable8887") {
                publish9699(build9699(f, nowMs), nowMs, "here")
            }
        } catch (t: Throwable) {
            failures.incrementAndGet(); status = "failed:${t.javaClass.simpleName}"
        } finally { running.set(false) }
    }

    /** The table file: every graded cell (n >= MIN_N) of each horizon, with its cut points. */
    private fun appendJsonNum9652(w: java.io.BufferedWriter, v: Double) {
        if (v.isFinite()) w.write(v.toString()) else w.write("null")
    }

    private fun appendJsonStr9652(w: java.io.BufferedWriter, s: String) {
        w.write("\"")
        for (i in 0 until s.length) {
            val ch = s[i]
            when {
                ch == '"' -> w.write("\\\"")
                ch == '\\' -> w.write("\\\\")
                ch == '\n' -> w.write("\\n")
                ch == '\r' -> w.write("\\r")
                ch == '\t' -> w.write("\\t")
                ch < ' ' -> w.write(String.format(java.util.Locale.US, "\\u%04x", ch.code))
                else -> w.write(ch.code)
            }
        }
        w.write("\"")
    }

    private fun save8887(built: Map<Long, Table>) {
        val f = file8887() ?: return
        try {
            val tmp = File(f.parentFile, "$FILE_8887.tmp")
            tmp.bufferedWriter(Charsets.UTF_8, 16_384).use { w ->
                w.write("{")
                var firstH = true
                for ((h, t) in built) {
                    if (!firstH) w.write(",")
                    firstH = false
                    appendJsonStr9652(w, (h / 3_600_000L).toString() + "h")
                    w.write(":{\"atMs\":"); w.write(t.atMs.toString())
                    w.write(",\"rows\":"); w.write(t.rows.toString())
                    w.write(",\"graded\":"); w.write(t.k.toString())
                    w.write(",\"z\":"); appendJsonNum9652(w, t.z)
                    w.write(",\"cuts\":{")
                    var firstCut = true
                    for ((k, v) in t.cuts) {
                        if (!firstCut) w.write(",")
                        firstCut = false
                        appendJsonStr9652(w, k); w.write(":[")
                        for (i in v.indices) {
                            if (i > 0) w.write(",")
                            appendJsonNum9652(w, v[i])
                        }
                        w.write("]")
                    }
                    w.write("},\"cells\":[")
                    val graded = t.cells.values.filter { it.n >= MIN_N_8887 }
                        .sortedWith(compareBy({ it.lane }, { it.factor }, { it.value }))
                    var savedCells9510 = 0
                    for (c in graded) {
                        if ((savedCells9510 and 31) == 0) JobCost8813.cooperate9043()
                        if (savedCells9510 > 0) w.write(",")
                        savedCells9510++
                        w.write("{\"lane\":"); appendJsonStr9652(w, c.lane)
                        w.write(",\"factor\":"); appendJsonStr9652(w, c.factor)
                        w.write(",\"value\":"); appendJsonStr9652(w, c.value)
                        w.write(",\"n\":"); w.write(c.n.toString())
                        w.write(",\"unpriced\":"); w.write(c.unpriced.toString())
                        w.write(",\"mean\":"); appendJsonNum9652(w, c.mean)
                        w.write(",\"median\":"); appendJsonNum9652(w, c.median)
                        w.write(",\"exTop3\":"); appendJsonNum9652(w, c.exTop3)
                        w.write(",\"se\":"); appendJsonNum9652(w, c.se)
                        w.write(",\"half1\":"); appendJsonNum9652(w, c.half1)
                        w.write(",\"half2\":"); appendJsonNum9652(w, c.half2)
                        w.write(",\"verdict\":"); appendJsonStr9652(w, c.verdict.name)
                        // V5.0.9038 — the three records, each from one series
                        w.write(",\"observed9038\":{\"n\":"); w.write((c.n - c.unpriced).toString())
                        w.write(",\"mean\":"); appendJsonNum9652(w, c.mean)
                        w.write(",\"median\":"); appendJsonNum9652(w, c.median)
                        w.write(",\"se\":"); appendJsonNum9652(w, c.pricedSe9038)
                        w.write(",\"half1\":"); appendJsonNum9652(w, c.pricedHalf1_9038)
                        w.write(",\"half2\":"); appendJsonNum9652(w, c.pricedHalf2_9038)
                        w.write("},\"coverage9038\":{\"n\":"); w.write(c.n.toString())
                        w.write(",\"unpriced\":"); w.write(c.unpriced.toString())
                        w.write(",\"quarantined9043\":"); w.write(c.quarantined9043.toString())
                        w.write(",\"pricedPct\":"); appendJsonNum9652(w, c.coveragePct9038)
                        w.write("},\"worstCase9038\":{\"mean\":"); appendJsonNum9652(w, c.worstMean9038)
                        w.write(",\"exTop3\":"); appendJsonNum9652(w, c.exTop3)
                        w.write(",\"se\":"); appendJsonNum9652(w, c.se)
                        w.write(",\"half1\":"); appendJsonNum9652(w, c.half1)
                        w.write(",\"half2\":"); appendJsonNum9652(w, c.half2)
                        w.write("}}")
                    }
                    w.write("]}")
                }
                w.write("}")
            }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (_: Throwable) { failures.incrementAndGet() }
    }

    /** The latest verdict of [lane]'s cell ([factor], [value]) at [horizonMs]; null before the first pass or for an unseen cell. */
    fun verdict8887(horizonMs: Long, lane: String, factor: String, value: String): Cell8887? = tables[horizonMs]?.cells?.get(key(lane, factor, value))

    /** The quintile of [v] for [lane]'s [factor] ("v3" / "pred" / "mcap" / "liq") under the latest pass's cut points at [horizonMs]. */
    fun bandOf8887(horizonMs: Long, lane: String, factor: String, v: Double): String? =
        band8887(v, tables[horizonMs]?.cuts?.get("${lane.trim().uppercase()}|$factor"))

    /** Brief: per horizon, rows, graded cells, the margin, PAYS / LOSES counts and the best and worst graded cells. */
    fun statusLine8887(): String {
        ensureStarted8887()
        val now = System.currentTimeMillis()
        val per = HORIZONS_8887.joinToString(" ") { h ->
            val t = tables[h] ?: return@joinToString "${h / 3_600_000L}h{-}"
            val graded = t.cells.values.filter { it.n >= MIN_N_8887 }
            val pays = graded.filter { it.verdict == Verdict8887.PAYS }.sortedByDescending { it.exTop3 - t.z * it.se }.take(3)
            val loses = graded.filter { it.verdict == Verdict8887.LOSES }.sortedBy { it.mean + t.z * it.pricedSe9038 }.take(3)   // V5.0.9038 — the priced SE with the priced mean
            fun c(x: Cell8887) = "${x.lane}/${x.factor}=${x.value} n${x.n}" + (if (x.unpriced > 0) " unpriced${x.unpriced}" else "") +
                " mean${"%+.1f".format(x.mean)} ex3${"%+.1f".format(x.exTop3)} med${"%+.1f".format(x.median)}" +
                (if (x.unpriced > 0) " priced${"%.0f".format(x.coveragePct9038)}% worstMean${"%+.1f".format(x.worstMean9038)}" else "")   // V5.0.9038
            "${h / 3_600_000L}h{rows=${t.rows} graded=${t.k} z=${"%.2f".format(t.z)} pays=${graded.count { it.verdict == Verdict8887.PAYS }} " +
                "loses=${graded.count { it.verdict == Verdict8887.LOSES }} best[${pays.joinToString("; ") { c(it) }}] worst[${loses.joinToString("; ") { c(it) }}]}"
        }
        val ago = if (lastRunMs > 0L) (now - lastRunMs) / 60_000L else -1L
        return "authority8887[$status runs=${runs.get()} failed=${failures.get()} agoMin=$ago $per rule=48 h of the device's decision reads per horizon, " +
            "embargoed; PAYS = (ex-top-3 mean > z SE, or runner rate (>= +50 %) above the lane's by z binomial SE: 9154) and both halves > 0 with every unpriced read a total loss, LOSES = mean < -z SE and both halves < 0 on the priced reads; z deflated across the cells graded; the export keeps observed, coverage and worst case apart (9038)]"
    }

    internal fun runForTest8887(nowMs: Long) = run8887(nowMs)
}
