package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import com.lifecyclebot.AATEApp
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject

/** Measurement only. The first-hour clock starts at witnessed birth, even when no lane evaluates the mint. */
object LaunchHour8628 {
    private const val HOUR = 3_600_000L
    private const val WINDOW = 60_000L
    private const val RETENTION = 48 * HOUR
    private const val NAME = "launch_hour_8628.db"
    private class Write(val sql: String, val args: Array<out Any>)
    /** V5.0.9824 — the one trade insert, compiled once on the writer's connection; a row it inserts is handed to RunnerChartStore9521. */
    private const val TRADE_SQL_9824 = "INSERT OR IGNORE INTO trade(m,t,s,side,p,v,r,src,w,venue,history_only) VALUES(?,?,?,?,?,?,?,?,?,?,?)"
    private val queue = ArrayBlockingQueue<Write>(8192)
    private val dropped = AtomicLong()
    private val rejectedUnitMismatch8642 = AtomicLong()
    private val worker by lazy {
        Thread({ drain() }, "AATE-launch-hour").apply { isDaemon = true; start() }
    }

    private fun record(sql: String, vararg args: Any) {
        worker
        if (!queue.offer(Write(sql, args))) dropped.incrementAndGet()
    }

    /** A small receipt on the existing database writer. Reserve half the queue for the primary tape. */
    internal fun gap9492(mint: String, at: Long, lane: String, setup: String?, admitted: Boolean,
                         mode: String?, reason: String?, gap: String, score: Int, signal: Long?, basis: LabelMark8386?) {
        try {
            if (queue.remainingCapacity() < 4096) { LabelRecovery9492.offered(false); return }
            val mark = basis?.takeIf { it.mint == mint && it.known() && it.observedAtMs <= at && it.readAtMs <= at }
            worker
            val accepted = queue.offer(Write(LabelRecovery9492.INSERT, arrayOf(
                mint, at, lane, setup?.takeIf { it.isNotBlank() } ?: "UNKNOWN", if (admitted) 1 else 0,
                mode?.takeIf { it.isNotBlank() } ?: "UNKNOWN", reason.orEmpty().take(160), gap, score,
                signal ?: 0L, mark?.usd ?: 0.0, mark?.observedAtMs ?: 0L, mark?.source ?: "UNKNOWN", mark?.venue.orEmpty())))
            LabelRecovery9492.offered(accepted)
        } catch (_: Exception) { LabelRecovery9492.failed(1) }
    }

    internal fun rate9291(price: Double, at: Long) {
        TapeCandles9291.rate9959(at, price)   // V5.0.9959 (R619): the same minute's rate in the candles' own table
        record("INSERT OR IGNORE INTO sol_usd(minute,t,price) VALUES(?,?,?)", at / 60_000L, at, price)
    }

    internal fun quiet9291(mint: String, pool: String, signature: String, from: Long, until: Long) {
        record("INSERT OR IGNORE INTO witness(m,venue,a,b,received,sig) VALUES(?,?,?,?,?,?)", mint, pool, from, until, System.currentTimeMillis(), signature)
    }

    fun birth(mint: String, ms: Long) {
        if (mint.length in 32..44 && System.currentTimeMillis() - ms in 0L..HOUR)
            record("INSERT OR IGNORE INTO birth VALUES(?,?)", mint, ms)
    }

    /**
     * A signed trade's SOL/token quantity must agree with its independently decoded pool/curve price.
     * When one feed uses raw token units rather than UI-decimal tokens, sol/qty can print a phantom 10^6x peak.
     * Do not put that print into the first-hour runner/learning record. The tolerance accommodates steep curves.
     */
    internal fun observedPrice8642(sol: Double, qty: Double, referencePriceSol: Double): Double? {
        if (!sol.isFinite() || sol <= 0 || !qty.isFinite() || qty <= 0 ||
            !referencePriceSol.isFinite() || referencePriceSol <= 0) return null
        val px = sol / qty
        if (!px.isFinite() || px <= 0) return null
        val multiple = px / referencePriceSol
        return px.takeIf { multiple.isFinite() && multiple in (1.0 / 8.0)..8.0 }
    }

    /**
     * V5.0.8748 — [recvMs] is when THIS process received the print and [src] the feed that delivered it. A print received
     * long after its chain time is a backfill (a pool-trades page read because the coin had already moved): the launch
     * replay may not enter on it, because the bot could not have seen it then (LaunchReplay8744.LIVE_LAG_MS_8748).
     */
    fun trade(mint: String, at: Long, sig: String, buy: Boolean, sol: Double, qty: Double, referencePriceSol: Double,
              recvMs: Long = System.currentTimeMillis(), src: String = "", wallet: String = "", venue: String = "", historyOnly: Boolean = false) {
        if (sig.isBlank() || System.currentTimeMillis() - at !in 0L..RETENTION) return
        val px = observedPrice8642(sol, qty, referencePriceSol)
        if (px == null) { rejectedUnitMismatch8642.incrementAndGet(); return }
        // V5.0.9075 — a live print (received within 30 s of its chain time) starts the heard-to-decision clock of a coin not yet heard
        if (!historyOnly && recvMs - at in 0L..30_000L) try { HeardClock9075.heard9075(mint, recvMs, "PRINT") } catch (_: Throwable) {}
        // V5.0.8741 — the SOL size of every print too: a replay of exits needs the flow, not just the price
        // V5.0.8756 — the trader's wallet too (SmartMoney8756 grades every wallet's early buys on these same paths)
        // V5.0.9958 (R618) — the same trade into the coin's run outside the heap, which every per-second reader reads instead of this table
        try { TradeRing9958.add9958(mint, at, px, sol, buy, wallet.trim(), sig, venue) } catch (_: Throwable) {}
        record(TRADE_SQL_9824, mint, at, sig, if (buy) 1 else 0, px, sol,
            recvMs, src.take(24), wallet.trim().take(44), venue.take(64), if (historyOnly) 1 else 0)
    }

    /**
     * V5.0.8840 — who created [mint] (pump.fun's CreateEvent `user`) and in which transaction, with the creator's record as of
     * this birth (LaunchFacts8840.DevHistory8840: launches seen, runners, dumps). Read back by the export's FACTS_8840 rows.
     */
    fun creator8840(mint: String, creator: String, createSig: String, priorLaunches: Int, priorRunners: Int, priorDumps: Int, at: Long) {
        if (mint.length !in 32..44 || creator.isBlank()) return
        record("INSERT OR IGNORE INTO creator(m,c,s,pl,pr,pd,t) VALUES(?,?,?,?,?,?,?)", mint, creator.trim().take(44), createSig.trim().take(100),
            priorLaunches, priorRunners, priorDumps, at)
    }

    /** Existing launch database writer; exact pre-outcome prediction receipt.
     * Stores both outcomes of score >= threshold. No live entry is implied.
     */
    internal fun runnerCross9050(mint: String, bornMs: Long, eventMs: Long, receivedMs: Long,
                                 publishedAtMs: Long, priceSol: Double, score: Double, threshold: Double,
                                 requiredDelayMs: Long, solUsd: Double, features: DoubleArray) {
        if (mint.length !in 32..44 || features.size != RunnerModel8861.FEATURES_8861.size ||
            !solUsd.isFinite() || solUsd <= 0.0 ||
            !RunnerResearchContract9050.validCross(bornMs,eventMs,receivedMs,publishedAtMs,priceSol,score,threshold,requiredDelayMs)) return
        record("INSERT OR IGNORE INTO runner_cross_9050(m,b,t,r,model_at,p,score,threshold,delay,sol_usd,x) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            mint,bornMs,eventMs,receivedMs,publishedAtMs,priceSol,score,threshold,requiredDelayMs,solUsd,
            features.joinToString("|") { it.toString() })
    }

    fun observeDecision(ts: com.lifecyclebot.data.TokenState, lane: String, admit: Boolean, at: Long) {
        try { VenueTruth9250.observe9250(ts, lane, admit, at) } catch (_: Throwable) {}   // V5.0.9250 — coins outside a launch hour: their real path is filed 24 h on
        val born = CanonicalTokenBirthTime7440.peekBirthMs8418(ts.mint, at) ?: return
        if (at - born !in 0L..HOUR) return
        birth(ts.mint, born)
        // V5.0.8882 — the first lane decision's delay, split into birth->watchlist and watchlist->decision (measurement only)
        try { DecisionLatency8882.note8882(ts.mint, ts.source, born, ts.addedToWatchlistAt, at) } catch (_: Throwable) {}
        val snapshot = com.lifecyclebot.engine.cortex.LanePlaybook7907.peekMatched8323(ts.mint, lane, at)
        val setups = snapshot?.let { (matched, chosen) -> (matched + listOfNotNull(chosen)).distinct() }
            ?: listOf("UNATTRIBUTED")
        val cost = FieldManual7715.labelCostPct8534(ForwardReturnLabeler7731.COST_SIZE_USD_7731, ts.lastLiquidityUsd, ts.mint).first
        for (setup in setups.ifEmpty { listOf("NO_MATCH") }) decision(ts.mint, lane, setup, at, admit, cost)
    }

    private fun decision(mint: String, lane: String, setup: String, at: Long, admit: Boolean, cost: Double) {
        if (cost.isFinite() && cost >= 0)
            record("INSERT OR IGNORE INTO decision VALUES(?,?,?,?,?,?)", mint, at, lane, setup, if (admit) 1 else 0, cost)
    }

    /** V5.0.9521 — where the 48 h tape lives, for RunnerChartStore9521's read-only connection (the name stays in one place). */
    internal fun dbFile9521(): File? = AATEApp.appContextOrNull()?.getDatabasePath(NAME)

    private fun drain() {
        // V5.0.9521 — the runner chart recorder runs only where this tape is written, on its own lowest-priority thread
        try { RunnerChartStore9521.start9521() } catch (_: Throwable) {}
        var db: SQLiteDatabase? = null
        var lastTrim = 0L
        var gapTable9492 = false
        var live9824 = false
        var tradeInsert9824: android.database.sqlite.SQLiteStatement? = null
        val handed9824 = ArrayList<Write>(128)
        val batch = ArrayList<Write>(128)
        while (true) {
            batch.clear()
            batch.add(queue.take())
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50)
            while (batch.size < 128) {
                queue.drainTo(batch, 128 - batch.size)
                val left = deadline - System.nanoTime()
                if (batch.size == 128 || left <= 0) break
                batch.add(queue.poll(left, TimeUnit.NANOSECONDS) ?: break)
            }
            var gapRows9492 = 0
            val m9453 = com.lifecyclebot.engine.AllocMeter9261.begin9263()   // V5.0.9453 — each written batch's own allocation (hot frames: drain 8.5 %)
            try {
                val store = db ?: run {
                    val ctx = requireNotNull(AATEApp.appContextOrNull())
                    ctx.openOrCreateDatabase(NAME, 0, null).apply {
                        enableWriteAheadLogging()
                        execSQL("CREATE TABLE IF NOT EXISTS retention_clock (id INTEGER PRIMARY KEY, last_ms INTEGER NOT NULL)")
                        rawQuery("SELECT last_ms FROM retention_clock WHERE id=1", null).use {
                            if (it.moveToFirst()) lastTrim = it.getLong(0)
                        }
                        execSQL("CREATE TABLE IF NOT EXISTS birth(m TEXT,b INTEGER, PRIMARY KEY(m,b))")
                        execSQL("CREATE TABLE IF NOT EXISTS trade(m TEXT,t INTEGER,s TEXT,side INTEGER,p REAL, PRIMARY KEY(m,s,side))")
                        execSQL("CREATE INDEX IF NOT EXISTS trade_time ON trade(m,t)")
                        try { execSQL("ALTER TABLE trade ADD COLUMN v REAL") } catch (_: Exception) {}   // V5.0.8741 (exists after first run)
                        try { execSQL("ALTER TABLE trade ADD COLUMN r INTEGER") } catch (_: Exception) {}   // V5.0.8748 received at
                        try { execSQL("ALTER TABLE trade ADD COLUMN src TEXT") } catch (_: Exception) {}    // V5.0.8748 feed
                        try { execSQL("ALTER TABLE trade ADD COLUMN w TEXT") } catch (_: Exception) {}      // V5.0.8756 trader wallet
                        try { execSQL("ALTER TABLE trade ADD COLUMN venue TEXT") } catch (_: Exception) {}
                        try { execSQL("ALTER TABLE trade ADD COLUMN history_only INTEGER NOT NULL DEFAULT 0") } catch (_: Exception) {}
                        execSQL("CREATE TABLE IF NOT EXISTS sol_usd(minute INTEGER PRIMARY KEY,t INTEGER NOT NULL,price REAL NOT NULL)")
                        execSQL("CREATE TABLE IF NOT EXISTS witness(m TEXT,venue TEXT,a INTEGER,b INTEGER,received INTEGER,sig TEXT NOT NULL,PRIMARY KEY(m,venue,a,b))")
                        execSQL("CREATE TABLE IF NOT EXISTS decision(m TEXT,t INTEGER,l TEXT,k TEXT,a INTEGER,c REAL, PRIMARY KEY(m,t,l,k,a))")
                        // V5.0.8840 — the launch's creator, create transaction and the creator's record at birth
                        execSQL("CREATE TABLE IF NOT EXISTS creator(m TEXT PRIMARY KEY,c TEXT,s TEXT,pl INTEGER,pr INTEGER,pd INTEGER,t INTEGER)")
                        execSQL("CREATE TABLE IF NOT EXISTS runner_cross_9050(m TEXT,b INTEGER,t INTEGER,r INTEGER,model_at INTEGER,p REAL,score REAL,threshold REAL,delay INTEGER,sol_usd REAL,x TEXT,PRIMARY KEY(m,b))")
                    }.also { db = it }
                }
                val now = System.currentTimeMillis()
                val trim = now < lastTrim || now - lastTrim >= HOUR
                if (!gapTable9492) try {
                    store.execSQL(LabelRecovery9492.CREATE)
                    gapTable9492 = true
                } catch (_: Exception) { /* a failed auxiliary migration cannot block the primary tape */ }
                if (!live9824) {
                    // V5.0.9824 — the rows already in the tape are the chart recorder's catch-up walk; every row inserted from here is handed over
                    store.rawQuery("SELECT coalesce(max(rowid),0) FROM trade", null).use { if (it.moveToFirst()) RunnerChartStore9521.liveFrom9824(it.getLong(0)) }
                    live9824 = true
                }
                val ins9824 = tradeInsert9824 ?: store.compileStatement(TRADE_SQL_9824).also { tradeInsert9824 = it }
                handed9824.clear()
                store.beginTransactionNonExclusive()
                try {
                    for (w in batch) {
                        if (w.sql == TRADE_SQL_9824) {
                            ins9824.clearBindings()
                            for ((k, a) in w.args.withIndex()) when (a) {
                                is String -> ins9824.bindString(k + 1, a)
                                is Double -> ins9824.bindDouble(k + 1, a)
                                is Number -> ins9824.bindLong(k + 1, a.toLong())
                                else -> ins9824.bindNull(k + 1)
                            }
                            if (ins9824.executeInsert() > 0L) handed9824.add(w)   // -1: the same trade was already taped (OR IGNORE)
                        }
                        else if (w.sql != LabelRecovery9492.INSERT) store.execSQL(w.sql, w.args)
                        else if (!gapTable9492) LabelRecovery9492.failed(1)
                        else try { store.execSQL(w.sql, w.args); gapRows9492++ }
                        catch (_: Exception) { LabelRecovery9492.failed(1) }
                    }
                    if (trim) {
                        val cutoff = arrayOf<Any>(now - RETENTION - HOUR)
                        store.execSQL("DELETE FROM sol_usd WHERE t < ?", cutoff)
                        store.execSQL("DELETE FROM witness WHERE b < ?", cutoff)
                        store.execSQL("DELETE FROM birth WHERE b < ?", cutoff)
                        store.execSQL("DELETE FROM trade WHERE t < ?", cutoff)
                        store.execSQL("DELETE FROM decision WHERE t < ?", cutoff)
                        if (gapTable9492) try { store.execSQL("DELETE FROM label_gap_9492 WHERE t < ?", cutoff) }
                        catch (_: Exception) { gapTable9492 = false }
                        store.execSQL("DELETE FROM creator WHERE t < ?", cutoff)
                        store.execSQL("DELETE FROM runner_cross_9050 WHERE b < ?", cutoff)
                        store.execSQL("INSERT OR REPLACE INTO retention_clock VALUES (1,?)", arrayOf(now))
                    }
                    store.setTransactionSuccessful()
                } finally { store.endTransaction() }
                for (w in handed9824) try { RunnerChartStore9521.onRow9824(w.args[0] as String, (w.args[1] as Number).toLong(), (w.args[4] as Number).toDouble()) } catch (_: Throwable) {}
                LabelRecovery9492.committed(gapRows9492)
                if (trim) lastTrim = now
            } catch (_: Exception) {
                dropped.addAndGet(batch.size.toLong())
                LabelRecovery9492.failed(batch.count { it.sql == LabelRecovery9492.INSERT })
            }
            com.lifecyclebot.engine.AllocMeter9261.end9263("LAUNCH_HOUR_WRITE_9453", m9453)
        }
    }

    /** V5.0.8749 — launches born in the last 48 h (the replay's coverage denominator). Read-only; -1 when unreadable. */
    internal fun births8749(now: Long): Int {
        val ctx = AATEApp.appContextOrNull() ?: return -1
        val f = ctx.getDatabasePath(NAME); if (!f.exists()) return -1
        return SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(DISTINCT m) FROM birth WHERE b >= ?", arrayOf((now - RETENTION).toString())).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
        }
    }

    /**
     * V5.0.8756 — one stored launch with everything the replays grade: [bornMs] (wall clock), times from birth, prices,
     * sides, live flags, SOL sizes (0 when unrecorded) and trader wallets as ids into [walletNames] (-1 when the feed or an
     * older row named none): one id per distinct wallet, so the paths never hold a string per print.
     */
    internal class Launch8756(val mint: String, val bornMs: Long, val t: LongArray, val p: DoubleArray, val buy: BooleanArray,
                              val live: BooleanArray, val sol: DoubleArray, val wallet: IntArray,
                              val cross9494: RunnerClock9494.Receipt? = null, val rates9494: RunnerClock9494.Rates? = null)

    /**
     * V5.0.8744 — LaunchReplay8744's read: each stored launch born in the retention window with its first-hour prints in time
     * order: times (ms from birth), prices (SOL/token), buy flags, and (V5.0.8748) whether each print reached this process
     * live: received within [liveLagMs] of its chain time (rows from before 8748 carry no receive time and are not live).
     * Read-only.
     *
     * V5.0.8788 — every launch with at least [REPLAY_MIN_PRINTS_8788] prints, not only those that went on to print
     * [PATH_MIN_PRINTS_8741]: a hour-total filter is knowledge of the future. A rule that fired at its 15th buy on a coin
     * that then died at 17 prints was dropped from its own record, so every launch rule (and the base family and smart
     * money, graded on the same paths) was scored on survivors. The export keeps its 20-print floor.
     */
    internal fun forEachLaunch8756(now: Long, maxLaunches: Int, liveLagMs: Long, walletNames: MutableList<String>, cb: (Launch8756) -> Unit) {
        val ids = HashMap<String, Int>()
        walletNames.forEachIndexed { i, w -> ids[w] = i }
        val path = AATEApp.appContextOrNull()?.getDatabasePath(NAME) ?: return
        if (!path.exists()) return
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val hasWallet = db.rawQuery("PRAGMA table_info(trade)", null).use { c ->
                var found = false; while (c.moveToNext()) if (c.getString(1) == "w") found = true; found
            }
            val hasHistory = db.rawQuery("PRAGMA table_info(trade)", null).use { c ->
                var found = false
                while (c.moveToNext()) if (c.getString(1) == "history_only") found = true
                found
            }
            val cols = (if (hasWallet) "t,p,side,r,v,w" else "t,p,side,r,v") + (if (hasHistory) ",history_only" else ",0")
            // One rate index per replay, never per coin. Old databases without receipts still export the primary tape.
            val rates9494 = RunnerClock9494.Rates()
            try {
                db.rawQuery(RunnerClock9494.RATES, arrayOf((now - RETENTION - RunnerClock9494.RATE_AGE).toString(),
                    now.toString())).use { c -> while (c.moveToNext()) rates9494.put(c.getLong(0), c.getDouble(1)) }
            } catch (_: android.database.sqlite.SQLiteException) { /* absent exchange rates remain unknown */ }
            val hasCross9494 = hasHistory && db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='runner_cross_9050'", null
            ).use { it.moveToFirst() }
            // V5.0.9999 (R635) — a launch whose first-hour rows are unchanged since the last run comes from ReplayLaunches9999 (outside
            // the heap); only new or changed launches are read, into primitive buffers. The same prints, flags, sizes and wallet ids.
            val run9999 = ReplayLaunches9999.begin("$cols|$liveLagMs")
            var bt = LongArray(256); var bp = DoubleArray(256); var bf = ByteArray(256); var bv = DoubleArray(256); var bw = IntArray(256); var bl = IntArray(256)
            db.rawQuery(if (hasCross9494) RunnerClock9494.WITH_CROSS else RunnerClock9494.BIRTHS,
                arrayOf((now - RETENTION).toString(), maxLaunches.toString())).use { births ->
                while (births.moveToNext()) {
                    val mint = births.getString(0); val born = births.getLong(1)
                    val cross = if (!hasCross9494 || births.isNull(2)) null else RunnerClock9494.Receipt(
                        births.getInt(2), births.getLong(3), births.getLong(4), births.getLong(5), births.getDouble(6),
                        births.getDouble(7), births.getString(8).orEmpty(), births.getInt(9))
                    val window = arrayOf(mint, born.toString(), (born + HOUR).toString())
                    var count9999 = 0; var max9999 = 0L
                    db.rawQuery(SIGNATURE_SQL_9999, window).use { c -> if (c.moveToFirst()) { count9999 = c.getInt(0); max9999 = if (c.isNull(1)) 0L else c.getLong(1) } }
                    val kept = run9999.kept(mint, born, count9999, max9999, ids, walletNames, cross, rates9494)
                    if (kept != null) { emitReplay9495(kept.t.size, cb) { kept }; continue }
                    var n = 0; var maxRow = 0L
                    val localIds = HashMap<String, Int>(); val localNames = ArrayList<String>()
                    db.rawQuery("SELECT rowid,$cols FROM trade WHERE m=? AND t BETWEEN ? AND ? ORDER BY t,s,side", window).use { c ->
                        while (c.moveToNext()) {
                            if (n == bt.size) { val m = n * 2; bt = bt.copyOf(m); bp = bp.copyOf(m); bf = bf.copyOf(m); bv = bv.copyOf(m); bw = bw.copyOf(m); bl = bl.copyOf(m) }
                            val row = c.getLong(0); if (row > maxRow) maxRow = row
                            val t = c.getLong(1)
                            bt[n] = t - born; bp[n] = c.getDouble(2)
                            val buy = c.getInt(3) == 1
                            val live = c.getInt(if (hasWallet) 7 else 6) == 0 && !c.isNull(4) && c.getLong(4) - t in -5_000L..liveLagMs
                            bf[n] = ((if (buy) 1 else 0) or (if (live) 2 else 0)).toByte()
                            bv[n] = if (c.isNull(5)) 0.0 else c.getDouble(5)
                            val w = if (hasWallet && !c.isNull(6)) c.getString(6) else ""
                            if (w.isBlank()) { bw[n] = -1; bl[n] = -1 } else {
                                bw[n] = ids.getOrPut(w) { walletNames.add(w); walletNames.size - 1 }
                                bl[n] = localIds.getOrPut(w) { localNames.add(w); localNames.size - 1 }
                            }
                            n++
                        }
                    }
                    run9999.keep(mint, born, n, maxRow, n, bt, bp, bf, bv, bl, localNames)
                    emitReplay9495(n, cb) {
                        val buy = BooleanArray(n) { bf[it].toInt() and 1 != 0 }; val live = BooleanArray(n) { bf[it].toInt() and 2 != 0 }
                        Launch8756(mint, born, bt.copyOf(n), bp.copyOf(n), buy, live, bv.copyOf(n), bw.copyOf(n), cross, rates9494)
                    }
                }
            }
            ReplayLaunches9999.end(run9999)
        }
    }

    /** V5.0.9573 — one stored launch for the early-buyer book: its first hour, its wallets by name, and who created it ("" unknown). */
    internal class Stored9573(val launch: Launch8756, val wallets: List<String>, val creator: String)

    /** V5.0.9573 — [mint]'s first-hour prints from [born] with each trader wallet as an id into the returned names. Read-only. */
    private fun firstHour9573(db: SQLiteDatabase, mint: String, born: Long, liveLagMs: Long): Stored9573 {
        val ids = HashMap<String, Int>(); val names = ArrayList<String>()
        val ts = ArrayList<Long>(); val ps = ArrayList<Double>(); val bs = ArrayList<Boolean>(); val ls = ArrayList<Boolean>()
        val vs = ArrayList<Double>(); val ws = ArrayList<Int>()
        db.rawQuery("SELECT t,p,side,r,v,w,history_only FROM trade WHERE m=? AND t BETWEEN ? AND ? ORDER BY t,s,side",
            arrayOf(mint, born.toString(), (born + HOUR).toString())).use { c ->
            while (c.moveToNext()) {
                val t = c.getLong(0)
                ts.add(t - born); ps.add(c.getDouble(1)); bs.add(c.getInt(2) == 1)
                ls.add(c.getInt(6) == 0 && !c.isNull(3) && c.getLong(3) - t in -5_000L..liveLagMs)
                vs.add(if (c.isNull(4)) 0.0 else c.getDouble(4))
                val w = if (c.isNull(5)) "" else c.getString(5)
                ws.add(if (w.isBlank()) -1 else ids.getOrPut(w) { names.add(w); names.size - 1 })
            }
        }
        val creator = try {
            db.rawQuery("SELECT c FROM creator WHERE m=?", arrayOf(mint)).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else "" }
        } catch (_: android.database.sqlite.SQLiteException) { "" }
        return Stored9573(Launch8756(mint, born, ts.toLongArray(), ps.toDoubleArray(), bs.toBooleanArray(), ls.toBooleanArray(),
            vs.toDoubleArray(), ws.toIntArray()), names, creator)
    }

    /** V5.0.9573 — does this database name the trader and the feed of each print (stored from 8756 / 9257)? */
    private fun namesWallets9573(db: SQLiteDatabase): Boolean = db.rawQuery("PRAGMA table_info(trade)", null).use { c ->
        var w = false; var h = false
        while (c.moveToNext()) { val n = c.getString(1); if (n == "w") w = true; if (n == "history_only") h = true }
        w && h
    }

    /**
     * V5.0.9573 — the early-buyer book's read: every stored launch born after ([afterBornMs], [afterMint]) and no later than
     * [upToBornMs], oldest first, at most [maxLaunches], each with its first hour ([firstHour9573]). [cb] returns false to
     * stop. The answer is the birth time and mint of the last launch visited (a launch with too few prints is visited and
     * not handed over), so the next read continues after it; the cursor it was given when nothing was visited. Read-only.
     */
    internal fun forEachLaunchAfter9573(afterBornMs: Long, afterMint: String, upToBornMs: Long, maxLaunches: Int, liveLagMs: Long,
                                        cb: (Stored9573) -> Boolean): Pair<Long, String> {
        var at = afterBornMs to afterMint
        val path = AATEApp.appContextOrNull()?.getDatabasePath(NAME) ?: return at
        if (!path.exists()) return at
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            if (!namesWallets9573(db)) return at
            db.rawQuery("SELECT m,min(b) FROM birth GROUP BY m HAVING (min(b)>CAST(? AS INTEGER) OR (min(b)=CAST(? AS INTEGER) AND m>?)) " +
                "AND min(b)<=CAST(? AS INTEGER) ORDER BY min(b),m LIMIT ?",
                arrayOf(afterBornMs.toString(), afterBornMs.toString(), afterMint, upToBornMs.toString(), maxLaunches.toString())).use { births ->
                while (births.moveToNext()) {
                    val mint = births.getString(0); val born = births.getLong(1)
                    val x = firstHour9573(db, mint, born, liveLagMs)
                    at = born to mint
                    if (x.launch.t.size >= REPLAY_MIN_PRINTS_8788 && !cb(x)) break
                }
            }
        }
        return at
    }

    /** V5.0.9573 — [mint]'s stored first hour when this phone witnessed its birth, else null (the miner then reads the chain). Read-only. */
    internal fun witnessed9573(mint: String, liveLagMs: Long): Stored9573? {
        if (AATEApp.appContextOrNull()?.getDatabasePath(NAME) == null) return null
        return LaunchHourReader9994.read { db ->   // V5.0.9994 (R634) — the shared read connection
            if (!namesWallets9573(db)) return@read null
            val born = db.rawQuery("SELECT min(b) FROM birth WHERE m=?", arrayOf(mint)).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L }
            if (born <= 0L) return@read null
            firstHour9573(db, mint, born, liveLagMs).takeIf { it.launch.t.size >= REPLAY_MIN_PRINTS_8788 }
        }
    }

    /**
     * V5.0.8861 — the prints of [mint] the tape holds AFTER its first hour, up to [toOffsetMs] from birth: times (ms from
     * birth), prices and sides, in time order. The tape keeps every witnessed print for 48 h whatever the coin's age; every
     * reader stopped at the hour, so a hold was always graded as sold at the hour's last print. Read-only.
     */
    internal fun tail8861(mint: String, bornMs: Long, toOffsetMs: Long): Triple<LongArray, DoubleArray, BooleanArray>? {
        val path = AATEApp.appContextOrNull()?.getDatabasePath(NAME) ?: return null
        if (!path.exists() || toOffsetMs <= HOUR) return null
        val ts = ArrayList<Long>(); val ps = ArrayList<Double>(); val bs = ArrayList<Boolean>()
        LaunchHourReader9994.read { db ->   // V5.0.9994 (R634) — the shared read connection
            db.rawQuery("SELECT t,p,side FROM trade WHERE m=? AND t > ? AND t <= ? ORDER BY t,s,side",
                arrayOf(mint, (bornMs + HOUR).toString(), (bornMs + toOffsetMs).toString())).use { c ->
                while (c.moveToNext()) { ts.add(c.getLong(0) - bornMs); ps.add(c.getDouble(1)); bs.add(c.getInt(2) == 1) }
            }
        }
        return Triple(ts.toLongArray(), ps.toDoubleArray(), bs.toBooleanArray())
    }

    /**
     * V5.0.9248 — every print of [mint] the tape holds between [fromMs] and [toMs] (wall clock), in time order: (time, price).
     * EdgeTruth9248 grades a decision on these — the coin's real path, every low and high — not on sampled marks. Read-only.
     */
    internal fun prints9248(mint: String, fromMs: Long, toMs: Long): List<Pair<Long, Double>>? {
        val path = AATEApp.appContextOrNull()?.getDatabasePath(NAME) ?: return null
        if (!path.exists() || toMs <= fromMs) return null
        val out = ArrayList<Pair<Long, Double>>()
        LaunchHourReader9994.read { db ->   // V5.0.9994 (R634) — the shared read connection
            db.rawQuery("SELECT t,p FROM trade WHERE m=? AND t >= ? AND t <= ? ORDER BY t,s,side",
                arrayOf(mint, fromMs.toString(), toMs.toString())).use { c ->
                while (c.moveToNext()) out.add(c.getLong(0) to c.getDouble(1))
            }
        }
        return out
    }

    /** V5.0.9257 — one witnessed print as the tape stored it: chain time, price (SOL per token), side, SOL, receipt, feed, wallet, tx. */
    internal class Hist9257(val t: Long, val price: Double, val buy: Boolean, val sol: Double, val recvMs: Long,
                            val src: String, val wallet: String, val sig: String, val venue: String = "")

    /**
     * V5.0.9257 — the newest [max] witnessed prints of [mint] from [fromMs] (wall clock), oldest first: everything this phone
     * saw the coin do, for the lanes' tape when a lane first looks at it (HeliusCurveTape8354.hydrate9257). Read-only.
     */
    internal fun history9257(mint: String, fromMs: Long, max: Int): List<Hist9257>? {
        val path = AATEApp.appContextOrNull()?.getDatabasePath(NAME) ?: return null
        if (!path.exists() || max <= 0) return null
        val out = ArrayList<Hist9257>()
        LaunchHourReader9994.read { db ->   // V5.0.9994 (R634) — the shared read connection
            db.rawQuery("SELECT t,p,side,v,r,src,w,s,venue FROM trade WHERE m=? AND t >= ? ORDER BY t DESC LIMIT ?",
                arrayOf(mint, fromMs.toString(), max.toString())).use { c ->
                while (c.moveToNext()) out.add(Hist9257(c.getLong(0), c.getDouble(1), c.getInt(2) == 1, c.getDouble(3), c.getLong(4),
                    c.getString(5).orEmpty(), c.getString(6).orEmpty(), c.getString(7).orEmpty(), c.getString(8).orEmpty()))
            }
        }
        out.reverse()
        return out
    }

    /** V5.0.8888 — a lane's first decision on a launch: when (wall clock), admitted or not, and the round trip it was priced at. */
    internal class Decision8888(val lane: String, val atMs: Long, val admitted: Boolean, val costPct: Double)

    /**
     * V5.0.8888 — LaneExitGrade8888's read: each lane's FIRST decision on each launch born in the retention window, by mint
     * (one row per mint x lane, the earliest; the setup rows of one decision collapse). Read-only.
     *
     * V5.0.8894 — the 5.0.8889 and 5.0.8893 CPU census (§8815) put this read at the top of the app: 9.4 % and 8.9 % of every
     * on-CPU stack, the launch-replay thread inside it in about 4 of every 10 samples. It sorted every decision row of 48 h
     * (595,822 in the 20 Nov export) by mint, lane and time and made strings of each row, at start and every 30 minutes, for a
     * grade that reads only the replayed launches. Now each of those launches is read by its own mint on the table's primary
     * key (m,t,...): SQLite keeps the earliest row of each lane (MIN(t); with one min() the other columns come from that row)
     * and returns one row per lane. The same first decisions, for the same launches; nothing else is read.
     * superseded by V5.0.8894 — 8888 "SELECT m,l,t,a,c FROM decision WHERE t >= CAST(? AS INTEGER) ORDER BY m,l,t" over every mint.
     */
    internal fun firstDecisions8888(now: Long, mints: Collection<String>): Map<String, List<Decision8888>> {
        val out = HashMap<String, List<Decision8888>>()
        val want = mints.filter { it.isNotBlank() }.toHashSet()
        if (want.isEmpty()) return out
        val path = AATEApp.appContextOrNull()?.getDatabasePath(NAME) ?: return out
        if (!path.exists()) return out
        val started = System.nanoTime()
        val since = (now - RETENTION).toString()
        var lanes = 0
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            for (mint in want) {
                val list = ArrayList<Decision8888>(4)
                db.rawQuery(FIRST_SQL_8894, arrayOf(mint, since)).use { c ->
                    while (c.moveToNext()) list.add(Decision8888(c.getString(0), c.getLong(1), c.getInt(2) == 1, c.getDouble(3)))
                }
                if (list.isNotEmpty()) { out[mint] = list; lanes += list.size }
            }
        }
        firstRead8894 = "mints=${want.size} withDecisions=${out.size} lanes=$lanes ms=${(System.nanoTime() - started) / 1_000_000L}"
        return out
    }

    /** V5.0.8894 — one launch's first decision per lane, on the primary key (m,t,...): one row per lane, lane order. */
    internal const val FIRST_SQL_8894 =
        "SELECT l,MIN(t),a,c FROM decision WHERE m=? AND t >= CAST(? AS INTEGER) GROUP BY l ORDER BY l"

    /** V5.0.8894 — the last first-decision read: launches asked, launches with decisions, lanes returned, wall ms. */
    @Volatile internal var firstRead8894 = "-"
        private set

    private const val PATH_MIN_PRINTS_8741 = 1  // include failed/sparse launches; do not condition research on survival
    private const val FACT_MIN_PRINTS_9050 = 20  // expensive creator folds retain their previous export budget
    private const val REPLAY_MIN_PRINTS_8788 = 3
    /** V5.0.9999 (R635) — a launch's first-hour rows as the replay reads them: how many, and the newest row id. */
    internal const val SIGNATURE_SQL_9999 = "SELECT count(*),max(rowid) FROM trade WHERE m=? AND t BETWEEN ? AND ?"

    /** Eligibility uses only the observed print count. Read optional evidence lazily, even for a missing receipt. */
    internal inline fun emitReplay9495(printCount: Int, cb: (Launch8756) -> Unit, read: () -> Launch8756) {
        if (printCount >= REPLAY_MIN_PRINTS_8788) cb(read())
    }
    private const val BAR_MS_8741 = 10_000L

    /** One launch's first hour as 10-second bars: [secFromBirth, open, high, low, close, buys, sells, buySol, sellSol]. */
    private fun pathRow8741(db: SQLiteDatabase, mint: String, born: Long, until: Long, maxRow: Long): JSONObject {
        val bars = java.util.TreeMap<Long, DoubleArray>()
        db.rawQuery("SELECT t,p,side,v FROM trade WHERE rowid <= $maxRow AND m=? AND t BETWEEN ? AND ? ORDER BY t,s,side",
            arrayOf(mint, born.toString(), until.toString())).use { c ->
            while (c.moveToNext()) bars8741(bars, c.getLong(0) - born, c.getDouble(1), c.getInt(2) == 1,
                if (c.isNull(3)) Double.NaN else c.getDouble(3))
        }
        val arr = org.json.JSONArray()
        for ((k, b) in bars) arr.put(org.json.JSONArray().put(k * BAR_MS_8741 / 1000L).put(b[0]).put(b[1]).put(b[2]).put(b[3])
            .put(b[4].toLong()).put(b[5].toLong()).put(b[6]).put(b[7]))
        return market9231(JSONObject().put("kind", "PATH_8741").put("mint", mint).put("birthMs", born).put("barSec", BAR_MS_8741 / 1000L).put("bars", arr), mint)
    }

    /**
     * V5.0.9231 §EVERY_LAUNCH_SAYS_ITS_QUOTE — owner, 4 Dec 01:15: "the pump launched coins with a x stock pair … or token
     * pairs. the rest of the pumpfun ecosystem basically". The paths never said which quote asset a launch traded in, so a
     * Custom Pair coin (an xStock, wrapped BTC, another pump.fun coin, USDC) could only be told apart when a lane happened to
     * decide on it (390 coins). Each PATH / FACTS row now carries its market (MarketKey9107) and its quote mint, so the
     * paired market builds its own training set. The bars stay in SOL (the tape converts each print at its quote's rate).
     */
    private fun market9231(o: JSONObject, mint: String): JSONObject {
        val key = try { com.lifecyclebot.network.MarketKey9107.of9107(mint) } catch (_: Throwable) { "" }
        val quote = try { com.lifecyclebot.network.QuoteTruth8952.quoteMintOf9105(mint) } catch (_: Throwable) { null }
        return o.put("mkt9107", key).put("quoteMint", quote ?: "")
    }

    /**
     * V5.0.9241 §THE_RECORD_GOES_PAST_THE_HOUR — owner, 4 Dec 02:15: "the record has to go past an hour in keeping fucking
     * saying this!!!!". The trade table already keeps every witnessed print for 48 h whatever the coin's age, but the export
     * cut each launch's path at birth + 1 h, so a runner's +1,000 % to +10,000 % legs (and every hold / trail / ladder test on
     * them) were invisible: the replay valued anything held past the hour at the hour's last print. Each exported launch now
     * also carries TAIL_9241: its prints from birth + 1 h to birth + 24 h (or now) in 1-minute bars
     * [secFromBirth, open, high, low, close, buys, sells, buySol, sellSol], with its market and quote mint.
     */
    internal const val TAIL_MS_9241 = 24L * HOUR
    private const val TAIL_BAR_MS_9241 = 60_000L

    private fun tailRow9241(db: SQLiteDatabase, mint: String, born: Long, from: Long, until: Long, maxRow: Long): JSONObject? {
        if (until <= from) return null
        val bars = java.util.TreeMap<Long, DoubleArray>()
        db.rawQuery("SELECT t,p,side,v FROM trade WHERE rowid <= $maxRow AND m=? AND t > ? AND t <= ? ORDER BY t,s,side",
            arrayOf(mint, from.toString(), until.toString())).use { c ->
            while (c.moveToNext()) bars8741(bars, c.getLong(0) - born, c.getDouble(1), c.getInt(2) == 1,
                if (c.isNull(3)) Double.NaN else c.getDouble(3), TAIL_BAR_MS_9241)
        }
        if (bars.isEmpty()) return null
        val arr = org.json.JSONArray()
        for ((k, b) in bars) arr.put(org.json.JSONArray().put(k * TAIL_BAR_MS_9241 / 1000L).put(b[0]).put(b[1]).put(b[2]).put(b[3])
            .put(b[4].toLong()).put(b[5].toLong()).put(b[6]).put(b[7]))
        return market9231(JSONObject().put("kind", "TAIL_9241").put("mint", mint).put("birthMs", born).put("fromMs", from).put("untilMs", until)
            .put("barSec", TAIL_BAR_MS_9241 / 1000L).put("bars", arr), mint)
    }

    /** V5.0.8840 — the cut-offs (seconds from birth) at which the export states each launch's facts. */
    internal val FACT_CUTS_8840 = longArrayOf(15, 30, 60, 120, 300, 600, 1_800)

    /**
     * V5.0.8840 — one launch's LaunchFacts8840 at each [FACT_CUTS_8840] second from birth: the same Fold the live columns
     * use, over the stored prints (chain time, price, SOL, side, wallet, signature) in order; a cut-off sees only the prints
     * at or before it. With the creator's record as of its birth.
     */
    private fun factsRow8840(db: SQLiteDatabase, mint: String, born: Long, until: Long, maxRow: Long): JSONObject? {
        val hasCreator = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='creator'", null).use { it.moveToFirst() }
        var creator = ""; var createSig = ""; var pl = 0; var pr = 0; var pd = 0
        if (hasCreator) db.rawQuery("SELECT c,s,pl,pr,pd FROM creator WHERE m=?", arrayOf(mint)).use { c ->
            if (c.moveToFirst()) { creator = c.getString(0) ?: ""; createSig = c.getString(1) ?: ""; pl = c.getInt(2); pr = c.getInt(3); pd = c.getInt(4) }
        }
        val hasWallet = db.rawQuery("PRAGMA table_info(trade)", null).use { c -> var f = false; while (c.moveToNext()) if (c.getString(1) == "w") f = true; f }
        if (!hasWallet) return null
        val fold = LaunchFacts8840.Fold8840(creator, createSig)
        val cuts = org.json.JSONObject()
        var k = 0
        db.rawQuery("SELECT t,p,side,v,w,s FROM trade WHERE rowid <= $maxRow AND m=? AND t BETWEEN ? AND ? ORDER BY t,s,side",
            arrayOf(mint, born.toString(), until.toString())).use { c ->
            while (c.moveToNext()) {
                val t = c.getLong(0)
                while (k < FACT_CUTS_8840.size && t - born > FACT_CUTS_8840[k] * 1000L) { cuts.put(FACT_CUTS_8840[k].toString(), LaunchFacts8840.toJson8840(fold.snapshot())); k++ }
                fold.add(t, c.getDouble(1), if (c.isNull(3)) 0.0 else c.getDouble(3), c.getInt(2) == 1, c.getString(4) ?: "", c.getString(5) ?: "")
            }
        }
        while (k < FACT_CUTS_8840.size && until - born >= FACT_CUTS_8840[k] * 1000L) { cuts.put(FACT_CUTS_8840[k].toString(), LaunchFacts8840.toJson8840(fold.snapshot())); k++ }
        return market9231(JSONObject().put("kind", "FACTS_8840").put("mint", mint).put("birthMs", born).put("creator", creator)
            .put("devPriorLaunches", pl).put("devPriorRunners", pr).put("devPriorDumps", pd).put("cuts", cuts), mint)
    }

    /** Pure: fold one print at [offsetMs] from birth into its 10-second bar (open, high, low, close, buys, sells, buySol, sellSol). */
    internal fun bars8741(bars: java.util.TreeMap<Long, DoubleArray>, offsetMs: Long, px: Double, buy: Boolean, sol: Double,
                          barMs: Long = BAR_MS_8741) {   // V5.0.9241 — the tail's 1-minute bars use the same fold
        if (!px.isFinite() || px <= 0.0 || offsetMs < 0L) return
        val b = bars.getOrPut(offsetMs / barMs) { doubleArrayOf(px, px, px, px, 0.0, 0.0, 0.0, 0.0) }
        b[1] = maxOf(b[1], px); b[2] = minOf(b[2], px); b[3] = px
        if (buy) { b[4] += 1.0; if (sol.isFinite()) b[6] += sol } else { b[5] += 1.0; if (sol.isFinite()) b[7] += sol }
    }

    internal data class Grade(val entry: Pair<Long, Double>?, val last: Pair<Long, Double>?,
                              val peak: Pair<Long, Double>?, val net: Double?)

    internal class ObservedPath(private val prints: List<Pair<Long, Double>>, born: Long) {
        private val end = born + HOUR
        private val peaks = IntArray(prints.size)
        init {
            for (i in prints.indices.reversed()) {
                peaks[i] = if (i == prints.lastIndex || prints[i].second >= prints[peaks[i + 1]].second) i else peaks[i + 1]
            }
        }
        val coveredMinutes = prints.mapTo(HashSet()) { (it.first - born) / WINDOW }.size

        fun grade(at: Long, baseline: Boolean, now: Long, cost: Double): Grade {
            // Timestamps can tie at block-second resolution. A strategy needs a strictly later print.
            val cut = if (baseline) at else at + 1
            var lo = 0
            var hi = prints.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (prints[mid].first < cut) lo = mid + 1 else hi = mid
            }
            val first = prints.getOrNull(lo)?.takeIf { it.first - at <= WINDOW }
            val last = prints.lastOrNull()?.takeIf { now >= end && end - it.first <= WINDOW }
            val peak = if (lo < peaks.size) prints[peaks[lo]] else null
            val net = if (first != null && last != null && last.first > first.first)
                (last.second / first.second - 1.0) * 100.0 - cost else null
            return Grade(first, last, peak, net)
        }
    }

    /** Stream the decision separately from later evidence. One tape read per mint and clock across all lanes. */
    private fun exportGaps9492(db: SQLiteDatabase, out: java.io.BufferedWriter, now: Long, maxRow: Long, maxTrade: Long) {
        if (maxRow <= 0L) return
        var previousMint = ""
        var previousAt = 0L
        var tape: JSONObject? = null
        db.rawQuery(LabelRecovery9492.ROWS, arrayOf(maxRow.toString(), (now - RETENTION).toString(), now.toString())).use { c ->
            while (c.moveToNext()) {
                val mint = c.getString(0)
                val at = c.getLong(1)
                if (tape == null || previousMint != mint || previousAt != at) {
                    previousMint = mint
                    previousAt = at
                    tape = LabelRecovery9492.evidence(at, now) { target ->
                        val until = minOf(now, target + LabelRecovery9492.WINDOW).toString()
                        db.rawQuery(LabelRecovery9492.PRINT, arrayOf(mint, target.toString(), until, maxTrade.toString(), until)).use { p ->
                            if (!p.moveToFirst()) null else LabelRecovery9492.Print(p.getLong(0),p.getLong(1),
                                p.getDouble(2),p.getString(3),p.getString(4),p.getInt(5))
                        }
                    }
                }
                out.appendLine(JSONObject().put("kind","LABEL_GAP_9492").put("mint",mint).put("decisionMs",at)
                    .put("lane",c.getString(2)).put("setup",c.getString(3)).put("admitted",c.getInt(4)==1)
                    .put("mode",c.getString(5)).put("reason",c.getString(6)).put("gap",c.getString(7))
                    .put("score",c.getInt(8).takeIf { it >= 0 } ?: JSONObject.NULL)
                    .put("signalMs",c.getLong(9).takeIf { it > 0L } ?: JSONObject.NULL)
                    .put("decisionUsd",c.getDouble(10).takeIf { it > 0.0 } ?: JSONObject.NULL)
                    .put("observedMs",c.getLong(11).takeIf { it > 0L } ?: JSONObject.NULL)
                    .put("source",c.getString(12)).put("venue",c.getString(13))
                    .put("trainingEligible",false).put("tape",tape).toString())
            }
        }
    }

    /** Stream a consistent snapshot for Save report, including launches with no price or decision. */
    /** V5.0.8906 — this process's count of rows refused for a unit mismatch, handed to the lab process's export. */
    fun unitMismatchRejected8906(): Long = rejectedUnitMismatch8642.get()

    fun export(dir: File, now: Long, unitMismatchRejected8906: Long = rejectedUnitMismatch8642.get()): File? {
        val path = AATEApp.appContextOrNull()?.getDatabasePath(NAME) ?: return null
        if (!path.exists()) return null
        val out = File.createTempFile("launch_hour_", ".jsonl", dir)
        try {
            SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                // Acquire the optional gap boundary first. A pre-migration database has no recovery table.
                val gapMax9492 = try { db.rawQuery("SELECT max(rowid) FROM label_gap_9492", null).use {
                    if (it.moveToFirst()) it.getLong(0) else 0L
                } } catch (_: android.database.sqlite.SQLiteException) { 0L }
                // One read captures all three high-water marks. Later inserts cannot enter this export.
                val limits = db.rawQuery("SELECT (SELECT max(rowid) FROM birth),(SELECT max(rowid) FROM trade),(SELECT max(rowid) FROM decision)", null).use {
                    it.moveToFirst()
                    LongArray(3) { col -> it.getLong(col) }
                }

                val runnerCrossMax9050 = try { db.rawQuery("SELECT max(rowid) FROM runner_cross_9050", null).use { if (it.moveToFirst()) it.getLong(0) else 0L } } catch (_: Exception) { 0L }
                out.bufferedWriter().use { w ->
                    w.appendLine(JSONObject().put("exportMs", now).put("droppedThisProcess", dropped.get())
                        .put("unitMismatchRejected8642", unitMismatchRejected8906).toString())
                    // Single bounded read, including declined scores. No future
                    // print or later model may fill in an absent receipt.
                    if (runnerCrossMax9050 > 0L) db.rawQuery(
                        "SELECT m,b,t,r,model_at,p,score,threshold,delay,sol_usd,x FROM runner_cross_9050 WHERE rowid <= ? AND b >= ? AND r <= ? ORDER BY b,m",
                        arrayOf(runnerCrossMax9050.toString(),(now - RETENTION).toString(),now.toString())).use { c ->
                        while (c.moveToNext()) {
                            val vals = c.getString(10).split('|')
                            if (vals.size != RunnerModel8861.FEATURES_8861.size) continue
                            val x = JSONObject()
                            for (i in vals.indices) vals[i].toDoubleOrNull()?.takeIf { it.isFinite() }?.let { x.put(RunnerModel8861.FEATURES_8861[i],it) }
                            w.appendLine(JSONObject().put("kind","RUNNER_CROSS_9050").put("mint",c.getString(0))
                                .put("birthMs",c.getLong(1)).put("eventMs",c.getLong(2)).put("receivedMs",c.getLong(3))
                                .put("modelPublishedMs",c.getLong(4)).put("priceSol",c.getDouble(5)).put("score",c.getDouble(6))
                                .put("threshold",c.getDouble(7)).put("selected",c.getDouble(6) >= c.getDouble(7))
                                .put("requiredDelayMs",c.getLong(8)).put("solUsdAtCross",c.getDouble(9))
                                .put("features",x).put("liveFill",false).toString())
                        }
                    }
                    db.rawQuery("SELECT m,min(b) FROM birth WHERE rowid <= ${limits[0]} GROUP BY m HAVING min(b)>=CAST(? AS INTEGER) ORDER BY min(b)",
                        arrayOf((now - RETENTION).toString())).use { births ->
                        while (births.moveToNext()) {
                            val mint = births.getString(0)
                            val born = births.getLong(1)
                            val end = born + HOUR
                            val prints = ArrayList<Pair<Long, Double>>()
                            val args = arrayOf(mint, born.toString(), minOf(now, end - 1L).toString())
                            db.rawQuery("SELECT t,p FROM trade WHERE rowid <= ${limits[1]} AND m=? AND t BETWEEN ? AND ? ORDER BY t,s,side", args).use { c ->
                                while (c.moveToNext()) prints.add(c.getLong(0) to c.getDouble(1))
                            }
                            val path = ObservedPath(prints, born)
                            fun row(at: Long, lane: String, setup: String, admitted: Int?, cost: Double) {
                                val (first, last, peak, net) = path.grade(at, admitted == null, now, cost)
                                val j = JSONObject().put("mint", mint).put("birthMs", born).put("decisionMs", at)
                                    .put("lane", lane).put("setup", setup).put("admitted", admitted ?: JSONObject.NULL)
                                    .put("costPct", cost).put("hourElapsed", now >= end).put("hourPrints", prints.size)
                                    .put("minutesWithPrints", path.coveredMinutes).put("windowEndMs", end)
                                    .put("entryMs", first?.first ?: JSONObject.NULL).put("entrySolPerToken", first?.second ?: JSONObject.NULL)
                                    .put("lastMs", last?.first ?: JSONObject.NULL).put("lastSolPerToken", last?.second ?: JSONObject.NULL)
                                    .put("observedPeakSolPerToken", peak?.second ?: JSONObject.NULL).put("peakMs", peak?.first ?: JSONObject.NULL)
                                    .put("hourNetPct", net?.takeIf { it.isFinite() } ?: JSONObject.NULL)
                                w.appendLine(j.toString())
                            }
                            row(born, "ALL_LAUNCHES", "", null, FieldManual7715.BASE_ROUND_TRIP_COST_PCT_7715)
                            // V5.0.8741 — the coin's first-hour PATH for an offline replay of entries and exits (owner: "see these
                            // developing at 10k ... even if it gets out at 40k 50k"): 10-second bars of every observed print.
                            if (prints.size >= PATH_MIN_PRINTS_8741) w.appendLine(pathRow8741(db, mint, born, minOf(now, end - 1L), limits[1]).toString())
                            // V5.0.9241 — and the rest of its record past the first hour, up to 24 h, in 1-minute bars
                            if (prints.size >= PATH_MIN_PRINTS_8741 && now > end) try {
                                tailRow9241(db, mint, born, end, minOf(now, born + TAIL_MS_9241), limits[1])?.let { w.appendLine(it.toString()) }
                            } catch (_: Exception) {}
                            // V5.0.8840 — the launch's chain facts (creator, dev, bundle, snipers, holders) at fixed seconds from birth
                            if (prints.size >= FACT_MIN_PRINTS_9050) try { factsRow8840(db, mint, born, minOf(now, end - 1L), limits[1])?.let { w.appendLine(it.toString()) } } catch (_: Exception) {}
                            db.rawQuery("SELECT t,l,k,a,c FROM decision d WHERE rowid <= ${limits[2]} AND m=? AND t BETWEEN ? AND ? AND (k!='UNATTRIBUTED' OR NOT EXISTS (SELECT 1 FROM decision x WHERE x.rowid <= ${limits[2]} AND x.m=d.m AND x.t=d.t AND x.l=d.l AND x.a=d.a AND x.k!='UNATTRIBUTED')) ORDER BY t", args).use { c ->
                                while (c.moveToNext()) row(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3), c.getDouble(4))
                            }
                        }
                    }
                    // V5.0.9250 — the real paths of the coins outside a launch hour (every venue, every market cap): VENUE_PATH_9250 rows
                    try { VenueTruth9250.appendTo9250(w) } catch (_: Exception) {}
                    try { exportGaps9492(db, w, now, gapMax9492, limits[1]) }
                    catch (_: android.database.sqlite.SQLiteException) {
                        w.appendLine(JSONObject().put("kind","LABEL_GAP_EXPORT_INCOMPLETE_9492")
                            .put("trainingEligible",false).toString())
                    }
                }

            }
            return out
        } catch (e: Exception) { out.delete(); throw e }
    }
}
