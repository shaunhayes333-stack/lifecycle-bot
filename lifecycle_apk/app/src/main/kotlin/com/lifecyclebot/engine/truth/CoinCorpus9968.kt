package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import io.github.novacrypto.base58.Base58
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9968 (R627) §OUR_OWN_PUMP_FUN_CORPUS — owner, 31 Dec: "just make our own rust versions" (of two public Hugging Face
 * datasets: a pump.fun trade corpus, every trade of ~798k launches with wallet, side, SOL and price; and a daily launch file,
 * one row per launch with its graduation and first 10 minutes of buyers and sellers).
 *
 * Built from what the phone already hears. Every coin whose trades this run holds (TradeRing9958: every trade
 * LaunchHour8628.trade files, live, backfilled or gap-read) is written once it has been quiet for [IDLE_MS], from
 * LaunchHour8628's own table (full wallets, 48 h): its whole tape as one compact record encoded in Rust (corpus.rs: chain
 * time, side, SOL, tokens, wallet for every trade, about ten bytes a trade), and one launch line (creator, birth, when this
 * phone first heard it, graduated or not and when, its peak against its first trade, its first 10 minutes of buyers and
 * sellers, and what AATE did with it: when it first heard it and its first decisions, lane, buy or refuse and the reason, read
 * from CoinGrades9286's own permanent_coin_grades.db). A coin that trades again later gets another record of the trades
 * after the last one written.
 *
 * Kept beyond the table's 48 h, within [BUDGET_BYTES] on the phone: past it the oldest day of coins that never ran (under
 * [RUNNER_X] times their first trade and not graduated) goes first, then the oldest day of runners. The files sit in the
 * app's files/corpus_9968/ and leave the phone with the data export (BankExport9174); tools/corpus_9968_decode.py turns the
 * records into JSON lines. Data supply only: nothing here is read by any decision.
 */
object CoinCorpus9968 {
    private const val IDLE_MS = 30L * 60_000L
    private const val SWEEP_MS = 120_000L
    private const val PER_SWEEP = 300
    private const val MAX_TRADES = 20_000
    internal const val BUDGET_BYTES = 512L shl 20
    internal const val RUNNER_X = 3.0
    private const val DIR = "corpus_9968"
    private const val MAX_DECISIONS = 6

    private val until = ConcurrentHashMap<String, Long>()   // mint -> chain ms of the last trade written
    private val records = AtomicLong(); private val trades = AtomicLong(); private val bytes = AtomicLong()
    private val failed = AtomicLong(); private val pruned = AtomicLong()
    @Volatile private var started = false
    @Volatile private var backlogDone = false
    private val backlog9970 = ArrayDeque<String>()   // the writer thread's own

    /** TradeRing9958 on its first trade: the writer starts (once, its own lowest-priority thread). */
    fun start9968() {
        if (started || com.lifecyclebot.AATEApp.appContextOrNull() == null) return
        synchronized(this) {
            if (started) return
            started = true
            Thread({
                loadIndex()
                while (true) {
                    try { Thread.sleep(SWEEP_MS) } catch (_: InterruptedException) { return@Thread }
                    try { sweep9968(System.currentTimeMillis()) } catch (_: Throwable) { failed.incrementAndGet() }
                }
            }, "coin-corpus-9968").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        }
    }

    private fun dir(): File? = com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, DIR) }?.also { it.mkdirs() }

    private fun loadIndex() {
        val f = File(dir() ?: return, "written_9968.idx")
        if (!f.exists()) return
        try { f.forEachLine { l -> val sp = l.indexOf(' '); if (sp > 0) l.substring(sp + 1).toLongOrNull()?.let { until[l.substring(0, sp)] = it } } } catch (_: Throwable) {}
    }

    /** Every quiet coin this run holds, and once a run the table's quiet coins, written; then the budget kept. */
    internal fun sweep9968(nowMs: Long) {
        val path = LaunchHour8628.dbFile9521() ?: return
        if (!path.exists()) return
        val out = dir() ?: return
        val grades = com.lifecyclebot.AATEApp.appContextOrNull()?.getDatabasePath("permanent_coin_grades.db")?.takeIf { it.exists() }
            ?.let { try { SQLiteDatabase.openDatabase(it.path, null, SQLiteDatabase.OPEN_READONLY) } catch (_: Throwable) { null } }
        try { SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val coins = LinkedHashMap<String, Long>()
            for ((m, first) in TradeRing9958.idle9968(nowMs, IDLE_MS, PER_SWEEP)) coins[m] = first
            // V5.0.9970 — the table's quiet coins are read once a run and written [PER_SWEEP] a sweep, after this run's own coins
            //   (9969 wrote 6,000 in its first sweep: the writer thread was 2.6 % of the app's CPU stacks in that report).
            if (!backlogDone) {
                db.rawQuery("SELECT m, MAX(t) FROM trade GROUP BY m HAVING MAX(t) < ?", arrayOf((nowMs - IDLE_MS).toString())).use { c ->
                    while (c.moveToNext()) if (c.getLong(1) > (until[c.getString(0)] ?: 0L)) backlog9970.add(c.getString(0))
                }
                backlogDone = true
            }
            while (coins.size < PER_SWEEP && backlog9970.isNotEmpty()) coins.putIfAbsent(backlog9970.removeFirst(), 0L)
            for ((mint, firstSeen) in coins) try { write(db, grades, out, mint, firstSeen) } catch (_: Throwable) { failed.incrementAndGet() }
        } } finally { try { grades?.close() } catch (_: Throwable) {} }
        keepBudget9968(out)
    }

    private val t = LongArray(MAX_TRADES); private val sol = DoubleArray(MAX_TRADES); private val tok = DoubleArray(MAX_TRADES)
    private val buy = ByteArray(MAX_TRADES); private val wid = IntArray(MAX_TRADES); private val stats = DoubleArray(11)

    /** What AATE did with [mint] in its own words: first HEARD time and its first [MAX_DECISIONS] decisions (CoinGrades9286). */
    private fun aate(grades: SQLiteDatabase?, mint: String): Pair<Long, String> {
        if (grades == null) return 0L to "[]"
        var heard = 0L
        val ds = org.json.JSONArray()
        // V5.0.9970 — two narrow reads in place of every HEARD and DECISION row of the coin sorted together
        grades.rawQuery("SELECT MIN(at_ms) FROM coin_events WHERE mint=? AND kind='HEARD'", arrayOf(mint)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) heard = c.getLong(0)
        }
        grades.rawQuery("SELECT at_ms, lane, mode, payload FROM coin_events WHERE mint=? AND kind='DECISION' ORDER BY at_ms LIMIT $MAX_DECISIONS",
            arrayOf(mint)).use { c ->
            while (c.moveToNext()) {
                val d = try { org.json.JSONObject(c.getString(3)) } catch (_: Throwable) { org.json.JSONObject() }
                ds.put(org.json.JSONObject().put("atMs", c.getLong(0)).put("lane", c.getString(1)).put("mode", c.getString(2))
                    .put("terminal", d.optString("terminal")).put("reason", d.optString("reason")))
            }
        }
        return heard to ds.toString()
    }

    private fun write(db: SQLiteDatabase, grades: SQLiteDatabase?, out: File, mint: String, ringFirst: Long) {
        val from = until[mint] ?: 0L
        val wallets = LinkedHashMap<String, Int>()
        var n = 0
        db.rawQuery("SELECT t,p,v,side,w FROM trade WHERE m=? AND t>? AND p>0 ORDER BY t LIMIT ?", arrayOf(mint, from.toString(), MAX_TRADES.toString())).use { c ->
            while (c.moveToNext() && n < MAX_TRADES) {
                val p = c.getDouble(1); val v = if (c.isNull(2)) Double.NaN else c.getDouble(2)
                t[n] = c.getLong(0); sol[n] = v; tok[n] = if (v.isFinite() && v > 0.0 && p > 0.0) v / p else Double.NaN
                buy[n] = if (c.getInt(3) == 1) 1 else 0
                val w = if (c.isNull(4)) "" else c.getString(4).orEmpty()
                wid[n] = if (w.length in 32..44) wallets.getOrPut(w) { wallets.size } else -1
                n++
            }
        }
        if (n == 0) { until[mint] = maxOf(from, 1L); return }
        val ids = ByteArray((2 + wallets.size) * 32)
        key32(mint)?.copyInto(ids, 0)
        LaunchFacts8840.creatorOf9930(mint)?.let { key32(it) }?.copyInto(ids, 32)
        var i = 2; for (w in wallets.keys) { key32(w)?.copyInto(ids, i * 32); i++ }
        val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, t[0]) } catch (_: Throwable) { null } ?: 0L
        val grad = try { com.lifecyclebot.network.PumpCurveKeys7269.graduatedAtMs8546(mint) } catch (_: Throwable) { null } ?: 0L
        val (heard, decisions) = try { aate(grades, mint) } catch (_: Throwable) { 0L to "[]" }
        val firstSeen = if (heard > 0L) heard else ringFirst
        val head = longArrayOf(born, firstSeen, grad, if (grad > 0L) 2L else 0L)
        val buf = ByteArray(128 + ids.size + n * 24)
        val len = NativeCore9765.corpusEncode(head, ids, t, sol, tok, buy, wid, n, ByteArray(wallets.size * 2), buf, stats)
        if (len <= 0) { failed.incrementAndGet(); return }
        val runner = grad > 0L || (stats[9] > 0.0 && stats[7] / stats[9] >= RUNNER_X)
        if (runner) buf[9] = (buf[9].toInt() or 1).toByte()   // the flags byte: 1 runner, 2 graduated
        val day = dayOf(if (born > 0L) born else t[0])
        File(out, (if (runner) "runner_" else "other_") + day + ".bin").appendBytes(buf.copyOf(len))
        File(out, "launches_$day.jsonl").appendText(line(mint, born, firstSeen, grad, runner, from, n, wallets.size, decisions) + "\n")
        until[mint] = t[n - 1]
        File(out, "written_9968.idx").appendText("$mint ${t[n - 1]}\n")
        records.incrementAndGet(); trades.addAndGet(n.toLong()); bytes.addAndGet(len.toLong())
    }

    private fun line(mint: String, born: Long, firstSeen: Long, grad: Long, runner: Boolean, from: Long, n: Int, wallets: Int, decisions: String): String {
        fun d(x: Double): String = if (x.isFinite()) x.toString() else "null"
        return "{\"mint\":\"$mint\",\"creator\":\"${LaunchFacts8840.creatorOf9930(mint).orEmpty()}\",\"birthMs\":$born,\"firstSeenMs\":$firstSeen," +
            "\"graduatedMs\":$grad,\"runner\":$runner,\"continues\":${from > 0L},\"trades\":$n,\"wallets\":$wallets," +
            "\"first10m\":{\"buys\":${stats[1].toLong()},\"sells\":${stats[2].toLong()},\"buyers\":${stats[3].toLong()},\"sellers\":${stats[4].toLong()}," +
            "\"buySol\":${d(stats[5])},\"sellSol\":${d(stats[6])}},\"firstPx\":${d(stats[9])},\"peakPx\":${d(stats[7])},\"peakMs\":${stats[8].toLong()}," +
            "\"lastPx\":${d(stats[10])},\"peakX\":${d(if (stats[9] > 0.0) stats[7] / stats[9] else Double.NaN)},\"aate\":$decisions}"
    }

    private fun key32(b58: String): ByteArray? = try { Base58.base58Decode(b58.trim()).takeIf { it.size == 32 } } catch (_: Throwable) { null }

    /** Pure: the UTC day (yyyyMMdd) of [ms]. */
    internal fun dayOf(ms: Long): String {
        val days = Math.floorDiv(ms, 86_400_000L)
        val z = days + 719_468; val era = Math.floorDiv(z, 146_097L); val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100); val mp = (5 * doy + 2) / 153
        val dd = doy - (153 * mp + 2) / 5 + 1; val mm = if (mp < 10) mp + 3 else mp - 9
        val yy = yoe + era * 400 + if (mm <= 2) 1 else 0
        return "%04d%02d%02d".format(yy, mm, dd)
    }

    /**
     * Pure order of what goes past the budget: the oldest day of coins that never ran first, then the oldest day of runners; a
     * day's launch lines leave with the last of that day's records. [files] are names; returns the names to delete.
     */
    internal fun overBudget9968(files: List<Pair<String, Long>>, budget: Long): List<String> {
        var total = files.sumOf { it.second }
        if (total <= budget) return emptyList()
        val order = files.filter { it.first.startsWith("other_") }.sortedBy { it.first } + files.filter { it.first.startsWith("runner_") }.sortedBy { it.first }
        val out = ArrayList<String>()
        for ((name, size) in order) { if (total <= budget) break; out.add(name); total -= size }
        val kept = files.map { it.first }.toSet() - out.toSet()
        for ((name, size) in files.filter { it.first.startsWith("launches_") }) {
            val day = name.removePrefix("launches_").removeSuffix(".jsonl")
            if (kept.none { it.endsWith("_$day.bin") }) { out.add(name); total -= size }
        }
        return out
    }

    private fun keepBudget9968(out: File) {
        val files = out.listFiles()?.filter { it.isFile && it.name != "written_9968.idx" }?.map { it.name to it.length() } ?: return
        for (name in overBudget9968(files, BUDGET_BYTES)) if (File(out, name).delete()) pruned.incrementAndGet()
    }

    fun statusLine9968(): String = "coinCorpus9968{records=${records.get()} trades=${trades.get()} KB=${bytes.get() / 1024} failed=${failed.get()} " +
        "prunedFiles=${pruned.get()} budgetMB=${BUDGET_BYTES shr 20}}"
}
