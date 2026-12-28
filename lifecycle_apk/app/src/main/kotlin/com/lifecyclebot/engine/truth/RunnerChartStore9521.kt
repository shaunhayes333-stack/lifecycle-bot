package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import com.lifecyclebot.AATEApp
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9521 (rule R146) — keeps every runner's own chart, coin by coin, and prints it.
 *
 * Owner, 14 Dec 2026 23:39 Brisbane: "Start all four" (the first of the four: "save each coin's price, volume and buy/sell
 * path second by second. Today the records keep the path for only 5 of 190 runners").
 *
 * What it reads: only the 48 hour tape the bot already writes (LaunchHour8628, table trade), through a read-only
 * connection, on its own lowest-priority thread. No feed is added, no network call is made, nothing runs on the print or
 * decision path. The tape's writer hands over each row it inserts (V5.0.9824); rows already in the tape at start are read
 * once, by row id. Both keep a small running count per coin (RunnerChart9521.Watch);
 * a coin's chart is folded from its own stored prints when:
 *   - the bot's runner list names it (the coins of report section 9395)            -> BOT_RUNNER (HELD when the bot held it)
 *   - the bot bought it                                                             -> BOUGHT
 *   - its own tape shows a run of the bot's runner bar on bar closes                -> TAPE_RUNNER
 *   - it is one of the hash-picked controls and its first day is complete           -> CONTROL
 * A provisional chart is folded again as the coin ages and once more, finally, when its 24 hours are complete.
 *
 * What it keeps: one JSON line per coin (RunnerChart9521.json) in its own database, past the tape's 48 hours, under a byte
 * budget. "Save" on the report writes them all to one small file; the report prints one row per coin after section 9395.
 *
 * Measurement only. Nothing admits, refuses, sizes or exits from a chart.
 */
object RunnerChartStore9521 {
    private const val NAME = "runner_charts_9521.db"
    private const val DAY = 86_400_000L
    private const val HOUR = 3_600_000L
    /**
     * Tape rows read per query and per pass. Each query answers with one line per coin (count, first, last, low, high), not
     * one line per print: the heap maps read 474 to 503 of 512 MB from half an hour up and the app is restarted several times a
     * day, and every start walks the 48 hour tape again, so the walk must not hand the collector a string for every print.
     */
    private const val SCAN_ROWS = 20_000
    private const val SCAN_QUERIES = 2
    private const val FOLDS_PER_PASS = 10
    private const val BUSY_SLEEP_MS = 3_000L
    private const val IDLE_SLEEP_MS = 60_000L
    private const val START_DELAY_MS = 90_000L
    private const val WATCH_CAP = 8_000
    /** Storage bound for the kept charts. When full the oldest CONTROL-only charts go first, then the oldest of the rest. */
    internal const val BUDGET_BYTES = 64L * 1024L * 1024L
    private const val ROW_KEEP_MS = 26L * HOUR
    private const val MAX_TAPE_ROWS_PRINTED = 60

    private class Stored(val t0: Long, val asOf: Long, val final: Boolean, val prints: Int, val why: String)
    private class Row(val t0: Long, val asOf: Long, val why: String, val runX: Double, val botPeakPct: Double, val text: String)

    private val started = AtomicBoolean(false)
    private val watch = ConcurrentHashMap<String, RunnerChart9521.Watch>()
    /** Coins the bot named whose tape held no print when asked, with the tape row the answer was read at: not asked again until a print of theirs is read. */
    private val noTape = ConcurrentHashMap<String, Long>()
    private val index = ConcurrentHashMap<String, Stored>()
    private val rows = ConcurrentHashMap<String, Row>()
    @Volatile private var db: SQLiteDatabase? = null
    @Volatile private var loaded = false
    @Volatile private var rowid = 0L
    @Volatile private var maxRowid = 0L
    @Volatile private var kept = 0L
    @Volatile private var keptFinal = 0L
    @Volatile private var keptBytes = 0L
    @Volatile private var oldestT0 = 0L
    @Volatile private var lastPassMs = 0L
    @Volatile private var lastPassTookMs = 0L
    @Volatile private var lastTrimMs = 0L
    @Volatile private var lastError = ""
    private val passes = AtomicLong()
    // ── V5.0.9824 §THE_TAPE_HANDS_EACH_ROW_OVER — the 29 Dec 01:16 report: RunnerChartStore9521.read and .scan were 3.9 % of the app's
    //    running stacks and the chart thread 4.6 % of its CPU, on top of SQLite's own work: every 3 s the scan re-read up to 40,000 tape
    //    rows grouped by coin, formatting two text columns per row (printf) to find each stretch's first and last price. The tape's
    //    own writer (LaunchHour8628.drain) now hands each trade row it actually inserted to this recorder, in insert order, and the
    //    scan reads only the rows that were already in the tape when this process began (one catch-up walk after a start). ──
    @Volatile private var liveFrom9824 = -1L
    private const val LIVE_CAP_9824 = 65_536
    private val liveMint9824 = arrayOfNulls<String>(LIVE_CAP_9824)
    private val liveT9824 = LongArray(LIVE_CAP_9824)
    private val liveP9824 = DoubleArray(LIVE_CAP_9824)
    private var liveHead9824 = 0
    private var liveSize9824 = 0
    private val liveLock9824 = Any()
    private val liveRows9824 = AtomicLong()
    private val liveDropped9824 = AtomicLong()

    /** Test and report: the per-coin count (prints, run) the recorder holds for [mint]. */
    internal fun counted9824(mint: String): Pair<Int, Double>? = watch[mint]?.let { synchronized(it) { it.n to it.run } }

    /** LaunchHour8628.drain, before its first insert of this process: rows above [maxRowid] reach this recorder by [onRow9824]. */
    internal fun liveFrom9824(maxRowid: Long) { if (liveFrom9824 < 0L) liveFrom9824 = maxRowid.coerceAtLeast(0L) }

    /** LaunchHour8628.drain: one trade row it inserted (committed), in insert order. Never blocks the writer: past the cap it is counted. */
    internal fun onRow9824(mint: String, t: Long, p: Double) {
        if (mint.isBlank() || t <= 0L || !(p > 0.0) || !p.isFinite()) return
        synchronized(liveLock9824) {
            if (liveSize9824 == LIVE_CAP_9824) { liveDropped9824.incrementAndGet(); return }
            val i = (liveHead9824 + liveSize9824) % LIVE_CAP_9824
            liveMint9824[i] = mint; liveT9824[i] = t; liveP9824[i] = p
            liveSize9824++
        }
    }

    /** Folds the handed-over rows into the per-coin counts, oldest first; only after the catch-up walk is done, so the order holds. */
    internal fun drainLive9824() {
        while (true) {
            var mint: String? = null; var t = 0L; var p = 0.0
            synchronized(liveLock9824) {
                if (liveSize9824 == 0) return
                val i = liveHead9824
                mint = liveMint9824[i]; t = liveT9824[i]; p = liveP9824[i]; liveMint9824[i] = null
                liveHead9824 = (i + 1) % LIVE_CAP_9824; liveSize9824--
            }
            val m = mint ?: continue
            val w = watch[m] ?: RunnerChart9521.Watch(t).also { watch[m] = it; noTape.remove(m) }
            synchronized(w) { w.noteSpan(1, t, t, p, p, p, p) }
            liveRows9824.incrementAndGet()
        }
    }
    private val held9602 = AtomicLong()
    private val folds = AtomicLong()
    private val unkept = AtomicLong()
    private val dropped = AtomicLong()
    private val errors = AtomicLong()

    /** The bot's own runner bar as a price multiple (RunnerCapture8017.RUNNER_PEAK_PCT_8017: 300 % = 4x). Not a second number. */
    internal fun runnerBarX9521(): Double = 1.0 + RunnerCapture8017.RUNNER_PEAK_PCT_8017 / 100.0

    /** Called once by the tape's writer thread when it starts: the recorder only runs in the process that writes the tape. */
    internal fun start9521() {
        if (!started.compareAndSet(false, true)) return
        Thread({ loop() }, "AATE-runner-charts-9521").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun loop() {
        try { Thread.sleep(START_DELAY_MS) } catch (_: InterruptedException) { return }
        while (true) {
            // V5.0.9602 — 79 s of CPU in 620 s (4.5 % of the app's running stacks, SQLite natives 16.7 %) on a phone Android had killed for
            // CPU twice. The chart is measurement only (header). Under LiveFirst pressure the walk waits on the path gap (at most 30 s,
            // so it still covers the 48 h tape); at NORMAL it runs every 3 s as before. Paper and a failed read of the gate run as before.
            val allowed9602 = try { !com.lifecyclebot.engine.RuntimeModeAuthority.isLive() ||
                com.lifecyclebot.engine.LiveFirst9269.mayRunPath9453("runnerCharts9521", BUSY_SLEEP_MS) } catch (_: Throwable) { true }
            if (!allowed9602) {
                held9602.incrementAndGet()
                try { Thread.sleep(BUSY_SLEEP_MS) } catch (_: InterruptedException) { return }
                continue
            }
            val began = System.currentTimeMillis()
            val busy = try { pass(began) } catch (t: Throwable) {
                errors.incrementAndGet(); lastError = t.javaClass.simpleName; false
            }
            lastPassMs = began
            lastPassTookMs = System.currentTimeMillis() - began
            passes.incrementAndGet()
            try { Thread.sleep(if (busy) BUSY_SLEEP_MS else IDLE_SLEEP_MS) } catch (_: InterruptedException) { return }
        }
    }

    private fun own(): SQLiteDatabase? {
        db?.let { return it }
        val ctx = AATEApp.appContextOrNull() ?: return null
        return synchronized(this) {
            db ?: ctx.openOrCreateDatabase(NAME, 0, null).apply {
                enableWriteAheadLogging()
                execSQL("CREATE TABLE IF NOT EXISTS chart(m TEXT NOT NULL,t0 INTEGER NOT NULL,asof INTEGER NOT NULL,final INTEGER NOT NULL," +
                    "why TEXT NOT NULL,runx REAL NOT NULL,n INTEGER NOT NULL,j TEXT NOT NULL,row TEXT NOT NULL,PRIMARY KEY(m,t0))")
                execSQL("CREATE INDEX IF NOT EXISTS chart_t0 ON chart(t0)")
                execSQL("CREATE TABLE IF NOT EXISTS meta(k TEXT PRIMARY KEY,v INTEGER NOT NULL)")
            }.also { db = it }
        }
    }

    private fun load(store: SQLiteDatabase, now: Long) {
        if (loaded) return
        store.rawQuery("SELECT m,t0,asof,final,n,why FROM chart ORDER BY t0", null).use { c ->
            while (c.moveToNext()) index[c.getString(0)] = Stored(c.getLong(1), c.getLong(2), c.getInt(3) == 1, c.getInt(4), c.getString(5))
        }
        store.rawQuery("SELECT m,t0,asof,why,runx,row,j FROM chart WHERE asof >= ?", arrayOf((now - ROW_KEEP_MS).toString())).use { c ->
            while (c.moveToNext()) {
                val peak = RunnerChart9521.parse(c.getString(6))?.notes?.botPeakPct ?: Double.NaN
                rows[c.getString(0)] = Row(c.getLong(1), c.getLong(2), c.getString(3), c.getDouble(4), peak, c.getString(5))
            }
        }
        store.rawQuery("SELECT v FROM meta WHERE k='dropped'", null).use { if (it.moveToFirst()) dropped.set(it.getLong(0)) }
        census(store)
        loaded = true
    }

    private fun census(store: SQLiteDatabase) {
        store.rawQuery("SELECT count(*),coalesce(sum(final),0),coalesce(sum(length(j)),0),coalesce(min(t0),0) FROM chart", null).use {
            if (it.moveToFirst()) { kept = it.getLong(0); keptFinal = it.getLong(1); keptBytes = it.getLong(2); oldestT0 = it.getLong(3) }
        }
    }

    /** One pass: read the new tape rows, fold the coins that are due, keep the store inside its budget. True = more work is waiting. */
    private fun pass(now: Long): Boolean {
        val store = own() ?: return false
        val path = LaunchHour8628.dbFile9521() ?: return false
        if (!path.exists()) return false
        load(store, now)
        var busy = false
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { tape ->
            busy = scan(tape)
            val bar = runnerBarX9521()
            val traces = try { RunnerCapture8017.restorableRuns8169(AdmissionRunnerTrace8144.traces8144(), now) } catch (_: Throwable) { emptyList<AdmissionRunnerTrace8144.Trace8144>() }
            val traceOf = HashMap<String, AdmissionRunnerTrace8144.Trace8144>()
            for (t in traces) if (!traceOf.containsKey(t.mint)) traceOf[t.mint] = t
            val bought = HashMap<String, MutableList<com.lifecyclebot.data.Trade>>()
            try {
                for (t in com.lifecyclebot.engine.TradeHistoryStore.getRecentValidTrades(250)) {
                    if (t.mint.isBlank() || now - t.ts !in 0L..2 * DAY) continue
                    bought.getOrPut(t.mint) { ArrayList() }.add(t)
                }
            } catch (_: Throwable) {}
            val due = LinkedHashMap<String, Long>()   // mint -> first print time to fold from (0 = the coin's first stored print)
            for (t in traces) plan(due, t.mint, now, true, t.detectedAtMs)
            for ((mint, list) in bought) plan(due, mint, now, true, list.maxOf { it.ts })
            for ((mint, w) in watch) {
                if (due.size >= FOLDS_PER_PASS * 4) break
                val control = RunnerChart9521.isControl9521(mint) && w.n >= RunnerChart9521.MIN_PRINTS && now - w.t0 >= DAY && index[mint] == null
                if (w.looksLikeRunner(bar) || control || index[mint]?.final == false) plan(due, mint, now, false, 0L)
            }
            var done = 0
            for ((mint, from) in due) {
                if (done >= FOLDS_PER_PASS) { busy = true; break }
                try { foldOne(tape, store, mint, from, now, bar, traceOf[mint], bought[mint]) } catch (t: Throwable) {
                    errors.incrementAndGet(); lastError = t.javaClass.simpleName
                }
                done++
            }
        }
        if (now - lastTrimMs >= HOUR / 2) { lastTrimMs = now; trim(store, now) }
        return busy
    }

    /**
     * Reads the tape rows written since the last pass, oldest first, into the per-coin running counts: one line per coin and
     * stretch of rows. True = more rows remain. The counts live in memory only, so after a restart the walk begins again at
     * the tape's oldest row; kept charts are in the store and are not read again for this.
     */
    private fun scan(tape: SQLiteDatabase): Boolean {
        var minRowid = 0L
        // Independent boundary seeks within one SQLite statement keep the same snapshot.
        tape.rawQuery("SELECT coalesce((SELECT max(rowid) FROM trade),0),coalesce((SELECT min(rowid) FROM trade),0)", null).use {
            if (it.moveToFirst()) { maxRowid = it.getLong(0); minRowid = it.getLong(1) }
        }
        if (maxRowid < rowid) rowid = 0L   // the table was emptied and its row ids began again
        if (rowid < minRowid - 1L) rowid = minRowid - 1L   // rows the tape has already trimmed
        // V5.0.9824 — the walk covers only the rows that were in the tape when this process began; the writer hands over the rest
        val live = liveFrom9824
        val end = if (live >= 0L) minOf(maxRowid, live) else maxRowid
        if (live >= 0L && rowid >= end) {
            drainLive9824()
            if (watch.size > WATCH_CAP) shrinkWatch(System.currentTimeMillis())
            return false
        }
        var more = false
        for (q in 0 until SCAN_QUERIES) {
            if (rowid >= end) { more = false; break }
            val upTo = minOf(rowid + SCAN_ROWS, end)
            tape.rawQuery(SPAN_SQL, arrayOf(rowid.toString(), upTo.toString())).use { c ->
                while (c.moveToNext()) {
                    val mint = c.getString(0) ?: continue
                    val tFirst = c.getLong(2)
                    val w = watch[mint] ?: RunnerChart9521.Watch(tFirst).also { watch[mint] = it; noTape.remove(mint) }
                    synchronized(w) { w.noteSpan(c.getInt(1), tFirst, c.getLong(3), priceOf(c.getString(6)), priceOf(c.getString(7)), c.getDouble(4), c.getDouble(5)) }
                }
            }
            rowid = upTo
            more = rowid < end || (live >= 0L && liveSize9824 > 0)
        }
        if (watch.size > WATCH_CAP) shrinkWatch(System.currentTimeMillis())
        return more
    }

    /** One line per coin for a stretch of tape rows; the two text columns carry the first and the last print's price by trade time. */
    private const val SPAN_SQL = "SELECT m,count(*),min(t),max(t),min(p),max(p),min(printf('%016d|%.17g',t,p)),max(printf('%016d|%.17g',t,p)) " +
        "FROM trade WHERE rowid > ? AND rowid <= ? AND p > 0 AND t > 0 GROUP BY m"

    private fun priceOf(stamped: String?): Double = stamped?.substringAfter('|', "")?.toDoubleOrNull() ?: Double.NaN

    /**
     * Over the cap: forget coins the tape itself has trimmed and the quiet thin ones, then the stalest coins that do not look
     * like runners, and only then the stalest of all. Nothing stored is lost.
     */
    private fun shrinkWatch(now: Long) {
        val it = watch.entries.iterator()
        while (it.hasNext()) { val w = it.next().value; if (now - w.last > 2 * DAY || (w.n < RunnerChart9521.MIN_PRINTS && now - w.last > 2 * HOUR)) it.remove() }
        if (watch.size <= WATCH_CAP) return
        val bar = runnerBarX9521()
        for (runnersToo in booleanArrayOf(false, true)) {
            val over = watch.size - WATCH_CAP
            if (over <= 0) return
            val stale = watch.entries.filter { runnersToo || !it.value.looksLikeRunner(bar) }.sortedBy { it.value.last }
            for (i in 0 until minOf(over, stale.size)) watch.remove(stale[i].key)
        }
    }

    /**
     * Decides whether [mint] is folded this pass and from which print. A coin with no chart is folded from its first stored
     * print. A provisional chart is folded again from the same first print when RunnerChart9521.refoldDue9521 says so. A final
     * chart starts a new episode after its 24 hours only when something new happened then: the bot named or bought the
     * coin again ([named], [eventMs]) or its tape ran again from fresh lows.
     */
    private fun plan(due: MutableMap<String, Long>, mint: String, now: Long, named: Boolean, eventMs: Long) {
        if (mint.isBlank() || due.containsKey(mint)) return
        val s = index[mint]
        val w = watch[mint]
        if (s == null) {
            if (w == null && noTape.containsKey(mint)) return   // asked already: the tape holds no print of this coin, and none has been read since
            if (w != null && w.foldAt > 0L && w.n < w.foldN + maxOf(1, w.foldN / 2)) return   // folded and not kept: wait for half as many prints again
            due[mint] = 0L
        } else if (!s.final) {
            if (RunnerChart9521.refoldDue9521(now, s.t0, s.asOf, s.prints, w?.n ?: -1)) due[mint] = s.t0
        } else {
            val next = s.t0 + DAY
            val again = if (named) eventMs > next else w != null && w.t0 >= next && w.looksLikeRunner(runnerBarX9521())
            if (again && (w == null || w.foldAt == 0L || w.n >= w.foldN + w.foldN / 2)) due[mint] = next
        }
    }

    private fun foldOne(tape: SQLiteDatabase, store: SQLiteDatabase, mint: String, fromMs: Long, now: Long, bar: Double,
                        trace: AdmissionRunnerTrace8144.Trace8144?, own: List<com.lifecyclebot.data.Trade>?) {
        folds.incrementAndGet()
        val w = watch[mint]
        val chart = read(tape, mint, fromMs, now)
        val prior = index[mint]
        if (chart == null || (prior != null && !prior.final && prior.t0 == chart.t0 && chart.prints < prior.prints)) {
            // The prints have aged out of the tape (the phone was off, or the coin is older than 48 h): keep what was folded and close it.
            if (prior != null && !prior.final) closeStored(store, mint, prior)
            if (chart == null && prior == null && w == null) noTape[mint] = rowid
            w?.let { it.foldN = it.n; it.foldAt = now }
            return
        }
        val before = if (prior != null && prior.t0 == chart.t0) stored(store, mint, prior.t0)?.notes else null
        val why = LinkedHashSet<String>()
        before?.why?.split(',')?.filterTo(why) { it.isNotBlank() }
        if (trace != null) { why.add("BOT_RUNNER"); if (trace.held) why.add("HELD") }
        if (own != null && own.any { it.side.equals("BUY", true) && it.ts >= chart.t0 - 60_000L && it.ts < chart.t0 + DAY }) why.add("BOUGHT")
        if (chart.prints >= RunnerChart9521.MIN_PRINTS && chart.runX >= bar) why.add("TAPE_RUNNER")
        if (why.isEmpty() && chart.final && chart.prints >= RunnerChart9521.MIN_PRINTS && RunnerChart9521.isControl9521(mint)) why.add("CONTROL")
        if (why.isEmpty()) {
            unkept.incrementAndGet()
            w?.let { it.foldN = it.n; it.foldAt = now }
            return
        }
        val full = chart.with(notes(tape, mint, chart, why.joinToString(","), trace, own, before))
        val line = RunnerChart9521.json(full)
        val text = RunnerChart9521.row(full)
        store.execSQL("INSERT OR REPLACE INTO chart(m,t0,asof,final,why,runx,n,j,row) VALUES(?,?,?,?,?,?,?,?,?)",
            arrayOf<Any>(mint, full.t0, now, if (full.final) 1 else 0, full.notes.why, full.runX, full.prints, line, text))
        index[mint] = Stored(full.t0, now, full.final, full.prints, full.notes.why)
        rows[mint] = Row(full.t0, now, full.notes.why, full.runX, full.notes.botPeakPct, text)
        w?.let { synchronized(it) { it.foldN = it.n; it.foldAt = now; if (full.final) it.restart(full.t0 + DAY) } }
    }

    /** Streams [mint]'s stored prints from [fromMs] (0 = its first) for 24 hours into the fold. Read-only. */
    private fun read(tape: SQLiteDatabase, mint: String, fromMs: Long, now: Long): RunnerChart9521.Chart? {
        var first = 0L
        tape.rawQuery("SELECT min(t) FROM trade WHERE m=? AND t >= ?", arrayOf(mint, fromMs.toString())).use { if (it.moveToFirst() && !it.isNull(0)) first = it.getLong(0) }
        if (first <= 0L) return null
        var born = 0L
        try { tape.rawQuery("SELECT min(b) FROM birth WHERE m=?", arrayOf(mint)).use { if (it.moveToFirst() && !it.isNull(0)) born = it.getLong(0) } } catch (_: Exception) {}
        val folder = RunnerChart9521.Folder(mint, born)
        tape.rawQuery("SELECT t,p,side,v,r,w FROM trade WHERE m=? AND t >= ? AND t < ? ORDER BY t,s,side",
            arrayOf(mint, first.toString(), (first - first % 1000L + DAY).toString())).use { c ->
            while (c.moveToNext()) folder.add(c.getLong(0), c.getDouble(1), c.getInt(2) == 1, if (c.isNull(3)) 0.0 else c.getDouble(3),
                if (c.isNull(4)) 0L else c.getLong(4), if (c.isNull(5)) "" else c.getString(5))
        }
        return folder.chart(now)
    }

    /** What the bot knew about the coin, on the chart's clock. A time the bot no longer holds is carried from the chart kept [before]. */
    private fun notes(tape: SQLiteDatabase, mint: String, c: RunnerChart9521.Chart, why: String, trace: AdmissionRunnerTrace8144.Trace8144?,
                      own: List<com.lifecyclebot.data.Trade>?, before: RunnerChart9521.Notes?): RunnerChart9521.Notes {
        fun sec(ms: Long): Int = if (ms > 0L) ((ms - c.t0) / 1000L).toInt() else RunnerChart9521.NONE
        val decisions = ArrayList<RunnerChart9521.Decision>()
        try {
            tape.rawQuery("SELECT t,l,k,a FROM decision WHERE m=? AND t >= ? AND t < ? ORDER BY t LIMIT ${RunnerChart9521.MAX_NOTES}",
                arrayOf(mint, (c.t0 - 60_000L).toString(), (c.t0 + DAY).toString())).use { d ->
                while (d.moveToNext()) decisions.add(RunnerChart9521.Decision(sec(d.getLong(0)), d.getString(1).orEmpty(), d.getString(2).orEmpty(), d.getInt(3) == 1))
            }
        } catch (_: Exception) {}
        var creator = ""
        try { tape.rawQuery("SELECT c FROM creator WHERE m=?", arrayOf(mint)).use { if (it.moveToFirst()) creator = it.getString(0).orEmpty() } } catch (_: Exception) {}
        val trades = own.orEmpty().filter { it.ts >= c.t0 - 60_000L && it.ts < c.t0 + DAY }.sortedBy { it.ts }.take(RunnerChart9521.MAX_NOTES)
            .map { RunnerChart9521.OwnTrade(sec(it.ts), it.side.uppercase(), it.mode.lowercase(), it.sol, it.pnlPct) }
        return RunnerChart9521.Notes(
            symbol = trace?.symbol?.takeIf { it.isNotBlank() } ?: before?.symbol.orEmpty(),
            why = why,
            heardSec = trace?.heardMs9479?.takeIf { it > 0L }?.let { sec(it) } ?: before?.heardSec ?: RunnerChart9521.NONE,
            decisionSec = trace?.decisionMs9479?.takeIf { it > 0L }?.let { sec(it) } ?: before?.decisionSec ?: RunnerChart9521.NONE,
            detectedSec = trace?.detectedAtMs?.takeIf { it > 0L }?.let { sec(it) } ?: before?.detectedSec ?: RunnerChart9521.NONE,
            botPeakPct = trace?.peakPct ?: before?.botPeakPct ?: Double.NaN,
            lane = trace?.lane ?: before?.lane.orEmpty(),
            held = trace?.held ?: (before?.held == true),
            refused = trace?.refusedBy ?: before?.refused.orEmpty(),
            decisions = if (decisions.isNotEmpty()) decisions else before?.decisions.orEmpty(),
            trades = if (trades.isNotEmpty()) trades else before?.trades.orEmpty(),
            creator = creator.ifEmpty { before?.creator.orEmpty() },
        )
    }

    private fun stored(store: SQLiteDatabase, mint: String, t0: Long): RunnerChart9521.Chart? =
        store.rawQuery("SELECT j FROM chart WHERE m=? AND t0=?", arrayOf(mint, t0.toString())).use { c ->
            if (c.moveToFirst()) RunnerChart9521.parse(c.getString(0)) else null
        }

    private fun closeStored(store: SQLiteDatabase, mint: String, prior: Stored) {
        val closed = stored(store, mint, prior.t0)?.finalised() ?: return
        val text = RunnerChart9521.row(closed)
        store.execSQL("UPDATE chart SET final=1,j=?,row=? WHERE m=? AND t0=?", arrayOf<Any>(RunnerChart9521.json(closed), text, mint, prior.t0))
        index[mint] = Stored(prior.t0, prior.asOf, true, prior.prints, prior.why)
        rows[mint]?.let { rows[mint] = Row(it.t0, it.asOf, it.why, it.runX, it.botPeakPct, text) }
        watch[mint]?.let { w -> synchronized(w) { w.restart(prior.t0 + DAY) } }
    }

    private fun trim(store: SQLiteDatabase, now: Long) {
        census(store)
        var guard = 0
        while (keptBytes > BUDGET_BYTES && guard++ < 200) {
            val victims = ArrayList<Pair<String, Long>>()
            store.rawQuery("SELECT m,t0 FROM chart WHERE final=1 ORDER BY (why='CONTROL') DESC,t0 LIMIT 50", null).use { c ->
                while (c.moveToNext()) victims.add(c.getString(0) to c.getLong(1))
            }
            if (victims.isEmpty()) break
            for ((m, t0) in victims) {
                store.execSQL("DELETE FROM chart WHERE m=? AND t0=?", arrayOf<Any>(m, t0))
                if (index[m]?.t0 == t0) index.remove(m)
                dropped.incrementAndGet()
            }
            store.execSQL("INSERT OR REPLACE INTO meta(k,v) VALUES('dropped',?)", arrayOf<Any>(dropped.get()))
            census(store)
        }
        val it = rows.entries.iterator()
        while (it.hasNext()) if (now - it.next().value.asOf > ROW_KEEP_MS) it.remove()
        if (noTape.size > 4_000) noTape.clear()   // asked again, a few a pass, rather than remembered without bound
    }

    // ── read by the report, the Save button and the pattern matcher ──

    private fun statusLine9521(now: Long): String =
        "runnerCharts9521{kept=$kept final=$keptFinal bytes=$keptBytes budgetBytes=$BUDGET_BYTES droppedForBudget=${dropped.get()} oldestT0Ms=$oldestT0 " +
            "tapeRowsRead=$rowid/$maxRowid liveFrom9824=$liveFrom9824 liveRows9824=${liveRows9824.get()} liveDropped9824=${liveDropped9824.get()} coinsCounted=${watch.size} namedWithNoTape=${noTape.size} folds=${folds.get()} foldedNotKept=${unkept.get()} passes=${passes.get()} heldForLiveFirst9602=${held9602.get()} " +
            "lastPassAgoMs=${if (lastPassMs > 0L) now - lastPassMs else -1} lastPassTookMs=$lastPassTookMs errors=${errors.get()}${if (lastError.isNotEmpty()) " lastError=$lastError" else ""}}"

    /**
     * The report's section: one row per recorded coin, read from rows the recorder already folded (no tape read here).
     * Bot runners first, in the order of section 9395 (largest peak first); a bot runner with no chart says why not.
     */
    fun section9521(now: Long = System.currentTimeMillis()): String {
        val sb = StringBuilder(8192)
        sb.append("  ").append(statusLine9521(now)).append('\n')
        sb.append("  HOW TO READ: every price is a multiple (x) of the coin's first print on this phone's tape; times count from that print. ")
            .append("atHeard / atDecision = the chart when the bot first heard the coin and first decided on it. ")
            .append("run = a hindsight move between bar closes, without costs or proof of a fill. runClock compares the low bucket start with first live print receipt plus 5 s. Without a live print the search starts at the first tape print. Older rows without a clock label have unverified timing. ")
            .append("path = bucket end:price:buys/sells:SOL bought/SOL sold in that bucket. The full second-by-second bars are in the Save file aate_runner_charts.\n")
        if (!loaded) { sb.append("  the recorder has not finished its first pass since the app started; rows follow on the next report\n"); return sb.toString() }
        val runners = try { RunnerCapture8017.restorableRuns8169(AdmissionRunnerTrace8144.traces8144(), now) } catch (_: Throwable) { emptyList<AdmissionRunnerTrace8144.Trace8144>() }
            .distinctBy { it.mint }.sortedByDescending { it.peakPct }
        val printed = HashSet<String>()
        var withChart = 0
        val body = StringBuilder()
        for (t in runners) {
            val r = rows[t.mint]
            if (r != null) { body.append(r.text).append('\n'); withChart++ }
            else body.append("  ").append(t.mint).append(' ').append(t.symbol.ifEmpty { "-" }).append(" why=BOT_RUNNER botPeak=+")
                .append(String.format(java.util.Locale.US, "%.0f", t.peakPct)).append("% lane=").append(t.lane)
                .append(if (noTape.containsKey(t.mint)) " NO_TAPE the 48 h tape holds no print of this coin: the bot followed it on quotes, not on witnessed trades"
                        else " CHART_PENDING not folded yet (tape rows read $rowid of $maxRowid)").append('\n')
            printed.add(t.mint)
        }
        sb.append("  BOT RUNNERS (the coins of section 9395): ").append(runners.size).append(" coins, ").append(withChart).append(" with a chart, ")
            .append(runners.size - withChart).append(" without\n").append(body)
        val recent = rows.entries.filter { it.key !in printed && now - it.value.asOf <= ROW_KEEP_MS }
        val boughtRows = recent.filter { it.value.why.contains("BOUGHT") }.sortedByDescending { it.value.t0 }
        sb.append("  BOUGHT BY THE BOT, not on the runner list: ").append(boughtRows.size).append(" coins\n")
        for (e in boughtRows) { sb.append(e.value.text).append('\n'); printed.add(e.key) }
        val tapeRows = recent.filter { it.key !in printed && it.value.why.contains("TAPE_RUNNER") }.sortedByDescending { it.value.runX }
        sb.append("  TAPE RUNNERS the bot's runner list does not name (their own trades ran ").append(String.format(java.util.Locale.US, "%.0f", runnerBarX9521()))
            .append("x or more): ").append(tapeRows.size).append(" coins, ").append(minOf(tapeRows.size, MAX_TAPE_ROWS_PRINTED)).append(" printed, largest run first\n")
        for (e in tapeRows.take(MAX_TAPE_ROWS_PRINTED)) sb.append(e.value.text).append('\n')
        val controls = recent.count { it.value.why == "CONTROL" }
        sb.append("  CONTROLS (coins that did not run, kept to compare against): ").append(controls).append(" folded in the last 26 h; their rows are in the Save file only\n")
        return sb.toString()
    }

    /** Every kept chart as one line each, newest first, after one status line. Null when there is nothing to write. */
    fun export9521(dir: File, now: Long): File? {
        val store = own() ?: return null
        val out = File(dir, "aate_runner_charts_9521.jsonl")
        var lines = 0
        out.bufferedWriter().use { w ->
            w.write("{\"k\":\"RUNNER_CHARTS_STATUS_9521\",\"v\":" + RunnerChart9521.VERSION + ",\"at\":" + now + ",\"status\":" + org.json.JSONObject.quote(statusLine9521(now)) + "}\n")
            store.rawQuery("SELECT j FROM chart ORDER BY t0 DESC", null).use { c ->
                while (c.moveToNext()) { w.write(c.getString(0)); w.write('\n'.code); lines++ }
            }
        }
        if (lines == 0) { out.delete(); return null }
        return out
    }

    /** The kept charts, newest first (for a reader that learns from them). */
    internal fun library9521(limit: Int): List<RunnerChart9521.Chart> {
        val store = own() ?: return emptyList()
        val out = ArrayList<RunnerChart9521.Chart>()
        store.rawQuery("SELECT j FROM chart ORDER BY t0 DESC LIMIT ?", arrayOf(limit.coerceAtLeast(0).toString())).use { c ->
            while (c.moveToNext()) RunnerChart9521.parse(c.getString(0))?.let { out.add(it) }
        }
        return out
    }

    /** The newest kept chart of one coin, or null. */
    internal fun chart9521(mint: String): RunnerChart9521.Chart? {
        val store = own() ?: return null
        return store.rawQuery("SELECT j FROM chart WHERE m=? ORDER BY t0 DESC LIMIT 1", arrayOf(mint)).use { c ->
            if (c.moveToFirst()) RunnerChart9521.parse(c.getString(0)) else null
        }
    }

    /** A coin's own chart so far, folded now from the 48 h tape in the same format as the kept runners. Read-only; null when the tape holds no print. */
    internal fun live9521(mint: String, now: Long): RunnerChart9521.Chart? {
        val path = LaunchHour8628.dbFile9521() ?: return null
        if (!path.exists()) return null
        return SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { tape -> read(tape, mint, 0L, now) }
    }
}
