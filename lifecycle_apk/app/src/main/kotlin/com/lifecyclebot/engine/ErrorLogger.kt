package com.lifecyclebot.engine

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * ErrorLogger — In-app error logging with SQLite database
 * ═══════════════════════════════════════════════════════════════════════
 *
 * Captures all errors, crashes, and important events directly in the app.
 * No external tools needed - view errors right from the app UI.
 *
 * FEATURES:
 * - Persistent SQLite storage (survives app restart)
 * - Automatic stack trace capture
 * - Severity levels (DEBUG, INFO, WARN, ERROR, CRASH)
 * - Component tagging (BotService, Wallet, Trade, etc.)
 * - Timestamp and session tracking
 * - Export to text for sharing
 * - Auto-cleanup of old logs (keeps last 500)
 */
object ErrorLogger {

    enum class Level {
        DEBUG, INFO, WARN, ERROR, CRASH
    }

    data class LogEntry(
        val id: Long,
        val timestamp: Long,
        val level: Level,
        val component: String,
        val message: String,
        val stackTrace: String?,
        val sessionId: String,
    ) {
        val timeFormatted: String
            get() = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(timestamp))
        
        val levelIcon: String
            get() = when (level) {
                Level.DEBUG -> "🔍"
                Level.INFO -> "ℹ️"
                Level.WARN -> "⚠️"
                Level.ERROR -> "❌"
                Level.CRASH -> "💥"
            }
    }

    @Volatile private var db: SQLiteDatabase? = null
    private var sessionId: String = UUID.randomUUID().toString().take(8)
    private const val MAX_LOGS = 500

    // V5.9.36: Off-thread DB writes to prevent main-thread ANR when the
    // app is flooded with log lines from parallel trader engines.
    private var ioThread: HandlerThread? = null
    @Volatile private var ioHandler: Handler? = null
    private val pendingWrites = AtomicInteger(0)
    private val droppedUnderPressure = AtomicLong(0L)
    private const val MAX_PENDING_WRITES = 300
    private const val HARD_MAX_PENDING_8821 = 2_000
    private val droppedHard8821 = AtomicLong(0L)
    // V5.0.9644 — crash evidence has reserved capacity beyond ordinary/error pressure, but cannot own an unbounded
    // number of Throwables while the SQLite thread is stalled. Capacity is returned as soon as a batch is drained.
    private const val RESERVED_CRASH_PENDING_9644 = 64
    private val pendingCrash9644 = AtomicInteger(0)
    private val droppedCrash9644 = AtomicLong(0L)
    private val failedRows9645 = AtomicLong()
    private val cancelledRows9645 = AtomicLong()
    private fun releaseRow9645(level: Level) {
        pendingWrites.decrementAndGet()
        if (level == Level.CRASH) pendingCrash9644.decrementAndGet()
    }
    // V5.0.8821 — rows offered per component, so the report names what floods the log (bounded to 256 components).
    private val byComponent8821 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    // A size check followed by computeIfAbsent let many distinct components take the final slot.
    // Only first publication needs a monitor. All keys are retained for the life of this process.
    internal inline fun <T : Any> componentCell(
        cells: java.util.concurrent.ConcurrentHashMap<String, T>, key: String, limit: Int, create: () -> T
    ): T? {
        cells[key]?.let { return it }
        if (cells.size >= limit) return cells[key]
        return synchronized(cells) {
            cells[key] ?: if (cells.size >= limit) null else create().also { cells[key] = it }
        }
    }

    private fun noteComponent8821(component: String) {
        val c = componentCell(byComponent8821, component, 256) { AtomicLong(0L) } ?: return
        c.incrementAndGet()
    }

    // V5.0.9732 (R017) §A_LOG_NOBODY_CAN_READ_IS_NOT_WRITTEN — phone, 25 Dec (5.0.9729): 247,883 rows went through logcat and SQLite in 20
    // minutes into a table that keeps 500 INFO rows, two and a half seconds of them, while blocking GC held 21 % of the clock.
    // Each component writes its first [INFO_PER_SECOND_9732] INFO rows of a second; the rest are counted here. WARN, ERROR and
    // CRASH rows are never held, nor the components the app's own checks read.
    internal const val INFO_PER_SECOND_9732 = 20
    private val NEVER_HELD_9732 = setOf("System", "BotService", "Lifecycle")
    private class Second9732 { var at = 0L; var n = 0 }
    private val seconds9732 = java.util.concurrent.ConcurrentHashMap<String, Second9732>()
    private val infoHeld9732 = AtomicLong(0L)
    internal fun infoRoom9732(component: String, nowMs: Long): Boolean {
        if (component in NEVER_HELD_9732) return true
        val s = componentCell(seconds9732, component, 512) { Second9732() } ?: return true
        val second = nowMs / 1_000L
        val room = synchronized(s) { if (s.at != second) { s.at = second; s.n = 0 }; ++s.n <= INFO_PER_SECOND_9732 }
        if (!room) infoHeld9732.incrementAndGet()
        return room
    }

    // ── Initialize ────────────────────────────────────────────────────

    fun init(context: Context) {
        if (db != null) return
        val helper = ErrorDbHelper(context)
        try { helper.setWriteAheadLoggingEnabled(true) } catch (_: Throwable) {}   // V5.0.8818 — no journal sync per commit
        db = helper.writableDatabase
        sessionId = UUID.randomUUID().toString().take(8)

        // Spin up a dedicated low-priority background thread for log IO.
        if (ioThread == null) {
            val t = HandlerThread("ErrorLoggerIO", Process.THREAD_PRIORITY_BACKGROUND).also { it.start() }
            ioThread = t
            ioHandler = Handler(t.looper)
        }

        // Log session start
        log(Level.INFO, "System", "Session started: $sessionId")

        // Cleanup old logs (already off-thread below via ioHandler)
        cleanup()
    }

    // ── Logging methods ───────────────────────────────────────────────

    fun debug(component: String, message: String) = log(Level.DEBUG, component, message)
    // DEBUG currently has no sink. Keep its component/pressure counters without constructing the text.
    @Suppress("UNUSED_PARAMETER")
    inline fun debug(component: String, message: () -> String) = debug(component, "")
    fun info(component: String, message: String) = log(Level.INFO, component, message)
    fun warn(component: String, message: String) = log(Level.WARN, component, message)
    fun error(component: String, message: String, throwable: Throwable? = null) = 
        log(Level.ERROR, component, message, throwable)
    fun crash(component: String, message: String, throwable: Throwable) = 
        log(Level.CRASH, component, message, throwable)

    fun log(level: Level, component: String, message: String, throwable: Throwable? = null) {
        val database = db ?: return

        // V5.9.1106 — no main-thread logcat/stack/SQLite work. Android Log can
        // block on saturated buffers, and stackTraceToString() showed up in ANR
        // samples under forensic storms. Everything below is fire-and-forget.
        val handler = ioHandler
        if (handler == null) return
        if (pendingWrites.get() > MAX_PENDING_WRITES && level != Level.ERROR && level != Level.CRASH) {
            droppedUnderPressure.incrementAndGet()
            return
        }
        // V5.0.8821 — ERROR / CRASH rows bypass the pressure bound above, so a flood of them (each carrying a Throwable and its
        // stack) could queue without limit: bc4c42e1 crashed with OutOfMemoryError on ErrorLoggerIO after 2.7 h while the log
        // wrote 113,731 rows in 16 min. ERROR has the hard ceiling below; CRASH uses the separate bounded reservation in
        // [reservePending8818], so crash evidence gets priority without retaining Throwables without limit.
        if (pendingWrites.get() > HARD_MAX_PENDING_8821 && level != Level.CRASH) {
            droppedHard8821.incrementAndGet()
            return
        }
        noteComponent8821(component)
        if (level == Level.INFO && !infoRoom9732(component, System.currentTimeMillis())) return

        // V5.9.476 — BATTERY-USE FIX: skip the SQLite write for DEBUG-level
        // logs.
        //
        // Operator: 'users are complaining about very heavy battery use.'
        //
        // Root cause: 700+ ErrorLogger.debug call sites in the codebase,
        // each one queueing a SQLite INSERT into error_logs every loop tick
        // (8s default). At ~50 debug events per cycle that's ~22,000 DB
        // writes/hour just for traces nobody reads — keeps disk active and
        // ioHandler thread spinning, which prevents the CPU from settling
        // into deep sleep states. Plus MAX_LOGS=500 means a DELETE pass
        // every few minutes adding more writes.
        //
        // DEBUG logs are still emitted to logcat (free, only there if a
        // developer is attached) but no longer hit the DB. INFO/WARN/ERROR/
        // CRASH still write — those are the levels the in-app log viewer
        // shows by default and are the meaningful events.
        if (level == Level.DEBUG) return

        val ts = System.currentTimeMillis()
        // V5.0.9644 — the two fast reads above are advisory only: concurrent producers can all observe the same value.
        // Reserve the retained row with CAS before it owns a Throwable/message. CRASH keeps reserved priority beyond the
        // ordinary/error ceilings while remaining bounded; those ceilings otherwise remain exactly 300 / 2,000 rows.
        val queued = reservePending8818(level)
        if (queued == 0) return
        try {
            queue8818.add(Pending8818(ts, level, component, message.take(1000), throwable, sessionId))
        } catch (t: Throwable) {
            releaseRow9645(level)
            throw t
        }
        // V5.0.8818 — one flush runnable drains whatever has queued, in one transaction (see [flush8818]).
        // V5.0.8863 — an ERROR or CRASH row, or [FLUSH_NOW_ROWS_8863] rows waiting, is written at once; otherwise the rows
        // of the next [FLUSH_WAIT_MS_8863] share one transaction (see §8863 below).
        val urgent = level == Level.ERROR || level == Level.CRASH || queued >= FLUSH_NOW_ROWS_8863
        postFlush9645(handler, database, urgent)
    }

    private fun postFlush9645(handler: Handler?, database: SQLiteDatabase, urgent: Boolean) {
        val posted = if (urgent) urgentPosted8863 else flushPosted8818
        if (!posted.compareAndSet(false, true)) return
        val accepted = try {
            when {
                handler == null -> false
                urgent -> handler.post { flush8818(database, posted) }
                else -> handler.postDelayed({ flush8818(database, posted) }, FLUSH_WAIT_MS_8863)
            }
        } catch (_: RuntimeException) { false }
        if (accepted) return
        // A stopped looper will not drain either runnable. Release only rows that
        // we actually removed. An in-flight batch owns its own reservations.
        posted.set(false)
        while (true) {
            val row = queue8818.poll() ?: break
            releaseRow9645(row.level)
            cancelledRows9645.incrementAndGet()
        }
    }

    // ── V5.0.8818 §LOG_ROWS_IN_ONE_TRANSACTION ──
    // 494b46bb (5.0.8817, 65 min): the CPU sampler's largest single frame was ErrorLogger.writeToDb inside SQLite's insert
    // (7.4 % of all CPU stacks, 8 % with its thread), more than any trading code. Each INFO/WARN/ERROR row was its own
    // auto-committed transaction (a journal write and sync per row) into a table trimmed to 500 rows only at app start, so
    // during a session it grew without bound under three indexes. Rows now queue and one runnable on the log thread writes
    // everything queued in a single transaction; the table is trimmed back to [MAX_LOGS] every [TRIM_EVERY_8818] rows by id
    // (ids only grow); the database runs write-ahead logging. Same rows, same columns, same logcat lines.
    private fun reservePending8818(level: Level): Int {
        if (level == Level.CRASH) {
            if (Diagnostics9644.reserve(pendingCrash9644, RESERVED_CRASH_PENDING_9644) == 0) {
                droppedCrash9644.incrementAndGet()
                return 0
            }
            return pendingWrites.incrementAndGet()
        }
        val isError = level == Level.ERROR
        val limit = if (isError) HARD_MAX_PENDING_8821 else MAX_PENDING_WRITES
        val slot = Diagnostics9644.reserve(pendingWrites, limit)
        if (slot == 0) {
            if (isError) droppedHard8821.incrementAndGet() else droppedUnderPressure.incrementAndGet()
        }
        return slot
    }

    private class Pending8818(val ts: Long, val level: Level, val component: String, val msg: String, var throwable: Throwable?, val sid: String) {
        // Only the drain thread owns the row after polling. Do not keep the
        // whole exception graph alive until the SQLite transaction commits.
        var stack: String? = null
    }
    private val failedStacks = AtomicLong()
    private val queue8818 = java.util.concurrent.ConcurrentLinkedQueue<Pending8818>()
    private val flushPosted8818 = java.util.concurrent.atomic.AtomicBoolean(false)
    private const val TRIM_EVERY_8818 = 1_000
    private const val BATCH_MAX_8818 = 500
    private val rowsWritten8818 = AtomicLong(0L)
    private val batches8818 = AtomicLong(0L)
    private val trims8818 = AtomicLong(0L)
    private var sinceTrim8818 = 0   // log thread only

    // ── V5.0.8863 §ONE_COMMIT_FOR_A_QUARTER_SECOND_OF_ROWS ──
    // Owner's phone on 5.0.8856 (19 Nov 05:24, 185 s after start): rows=58,917 in transactions=13,643 — 4.3 rows a
    // transaction, 74 commits a second. The CPU sampler's second-largest frame in the whole app was this flush inside
    // SQLite's commit (ErrorLogger.flush8818 <SQLiteConnection.nativeExecute> 3.3 % of all CPU stacks; the log thread 6.9 %
    // in all), because 8818's flush was posted the moment a row arrived, so it ran with whatever had queued in those
    // microseconds, and re-posted itself at once while rows kept coming. A row now waits at most [FLUSH_WAIT_MS_8863] for
    // the rows behind it; an ERROR or CRASH row, or [FLUSH_NOW_ROWS_8863] rows waiting (under half the 300-row pressure
    // bound, so the wait ends long before a row could be dropped for it), is written at once. Same rows, same columns,
    // same logcat lines.
    private const val FLUSH_WAIT_MS_8863 = 250L
    private const val FLUSH_NOW_ROWS_8863 = 128
    private val urgentPosted8863 = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun flush8818(database: SQLiteDatabase, posted: java.util.concurrent.atomic.AtomicBoolean) {
        // An urgent drain does not cancel the delayed callback (or vice versa).
        // Release only the reservation owned by the callback that actually started.
        posted.set(false)
        val batch = ArrayList<Pending8818>(minOf(BATCH_MAX_8818, 64))
        while (batch.size < BATCH_MAX_8818) batch.add(queue8818.poll() ?: break)
        if (batch.isEmpty() && infoHold9975.isEmpty()) return
        try {
            for (p in batch) {
                // Give both sinks the same bounded stack. Passing a Throwable to logcat
                // would let that sink traverse it again without the SQLite prefix limit.
                try {
                    p.stack = p.throwable?.let(Diagnostics9644::stackPrefix)
                } catch (ex: Exception) {
                    // A custom stack renderer can throw. Preserve its row, flag
                    // the missing trace and keep unrelated rows in this batch.
                    failedStacks.incrementAndGet()
                    p.stack = "[stack unavailable: ${ex.javaClass.name}]".take(2000)
                } finally {
                    p.throwable = null
                }
                val tag = "AATE.${p.component}"
                try {
                    when (p.level) {
                        Level.DEBUG -> android.util.Log.d(tag, p.msg)
                        Level.INFO -> android.util.Log.i(tag, p.msg)
                        Level.WARN -> android.util.Log.w(tag, p.msg)
                        Level.ERROR, Level.CRASH -> {
                            val message = if (p.level == Level.CRASH) "CRASH: ${p.msg}" else p.msg
                            android.util.Log.e(tag, p.stack?.let { "$message\n$it" } ?: message)
                        }
                    }
                } catch (_: Throwable) {}
            }
            // V5.0.9975 — INFO rows wait on this thread up to [INFO_WRITE_MS_9975] and only the newest [MAX_LOGS] of them reach the
            //   table (it keeps no more; logcat above had every one). See [holdInfo9975].
            val now9975 = System.currentTimeMillis()
            val write9975 = holdInfo9975(batch, now9975)
            try {
                database.beginTransaction()
                try {
                    // V5.0.9644 — compile once per transaction. The 9640 device wrote 639,692 rows; constructing a new
                    // ContentValues plus SQLite insert program for every row was measured on ErrorLoggerIO. The same six
                    // columns and bounded stack text now reuse one statement for this at-most-500-row batch.
                    val insert9644 = database.compileStatement(
                        "INSERT INTO error_logs(timestamp,level,component,message,stack_trace,session_id) VALUES(?,?,?,?,?,?)"
                    )
                    try {
                        for (p in write9975) writeToDb9644(insert9644, p.ts, p.level.name, p.component, p.msg,
                            p.stack, p.sid)
                    } finally { insert9644.close() }
                    database.setTransactionSuccessful()
                } finally { database.endTransaction() }
                rowsWritten8818.addAndGet(write9975.size.toLong()); batches8818.incrementAndGet()
                sinceTrim8818 += write9975.size
                if (sinceTrim8818 >= TRIM_EVERY_8818) { sinceTrim8818 = 0; trim8818(database) }
            } catch (e: Exception) {
                failedRows9645.addAndGet(batch.size.toLong())
                android.util.Log.e("ErrorLogger", "Failed to log batch: ${e.message}")
            }
        } finally {
            pendingWrites.addAndGet(-batch.size)
            val crashRows9644 = batch.count { it.level == Level.CRASH }
            if (crashRows9644 > 0) pendingCrash9644.addAndGet(-crashRows9644)
            // more arrived than one batch holds: drain again at once. Rows that arrived while this one was written wait for
            // the rows behind them (V5.0.8863), unless a flush is already due.
            if (queue8818.isNotEmpty()) postFlush9645(ioHandler, database, batch.size >= BATCH_MAX_8818)
            else if (infoHold9975.isNotEmpty()) postInfoWrite9975(database)
        }
    }

    // ── V5.0.9975 §INFO_ROWS_THE_TABLE_WOULD_DROP_ARE_NOT_WRITTEN ──
    // 5.0.9973 (868 s): 164,717 rows went into a table that keeps the newest 500 INFO rows (and, on their own, 500 WARN /
    // ERROR / CRASH rows), so an INFO row lived about 2.6 s before the trim deleted it; ErrorLogger.flush8818 was 1.3 % of the
    // app's running stacks and SQLite inserts a large share of the rest. An INFO row now waits on the log thread with the
    // others for up to [INFO_WRITE_MS_9975], and only the newest [MAX_LOGS] of them are written: exactly the rows the trim
    // would have kept. Every row still reaches logcat at once, WARN / ERROR / CRASH rows and the advisor's tuner rows
    // (AdvisorKeyAuthority8353 reads them back) are written at once, and an ERROR or CRASH writes the waiting INFO rows with it.
    private const val INFO_WRITE_MS_9975 = 10_000L
    private val INFO_NOW_9975 = setOf("LlmTuner")
    private val infoHold9975 = java.util.ArrayDeque<Pending8818>()   // the log thread's own
    private var infoWrittenAt9975 = 0L
    private val infoNotWritten9975 = AtomicLong()
    private val infoWritePosted9975 = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The rows of [batch] to write now, with the waiting INFO rows when they are due; the other INFO rows wait. */
    private fun holdInfo9975(batch: List<Pending8818>, nowMs: Long): List<Pending8818> {
        val now = ArrayList<Pending8818>(batch.size)
        var urgent = false
        for (p in batch) {
            if (p.level == Level.INFO && p.component !in INFO_NOW_9975) {
                if (infoHold9975.size >= MAX_LOGS) { infoHold9975.pollFirst(); infoNotWritten9975.incrementAndGet() }
                infoHold9975.addLast(p)
            } else {
                now.add(p)
                if (p.level == Level.ERROR || p.level == Level.CRASH) urgent = true
            }
        }
        if (infoHold9975.isNotEmpty() && (urgent || nowMs - infoWrittenAt9975 >= INFO_WRITE_MS_9975)) {
            val due = ArrayList<Pending8818>(infoHold9975.size + now.size)
            due.addAll(infoHold9975); infoHold9975.clear(); due.addAll(now)
            infoWrittenAt9975 = nowMs
            return due
        }
        return now
    }

    /** Waiting INFO rows are written when they fall due even if no other row arrives. */
    private fun postInfoWrite9975(database: SQLiteDatabase) {
        val handler = ioHandler ?: return
        if (!infoWritePosted9975.compareAndSet(false, true)) return
        val wait = (INFO_WRITE_MS_9975 - (System.currentTimeMillis() - infoWrittenAt9975)).coerceIn(250L, INFO_WRITE_MS_9975)
        val ok = try { handler.postDelayed({ infoWritePosted9975.set(false); flush8818(database, infoWritePosted9975) }, wait) } catch (_: RuntimeException) { false }
        if (!ok) infoWritePosted9975.set(false)
    }

    /**
     * Keeps the INFO rows among the newest [MAX_LOGS] rows and, counted on their own, the newest [MAX_LOGS] WARN / ERROR /
     * CRASH rows (ids are autoincrement, so the newest are the largest ids).
     *
     * V5.0.8863 §AN_ERROR_OUTLIVES_THE_CHATTER — one cap for every level meant an ERROR left the table as soon as 500 to
     * 1,500 INFO rows had followed it: at the 318 rows a second of the owner's phone (5.0.8856, 19 Nov 05:24) that is
     * between a second and a half and five seconds. The Error Log screen's WARN and ERROR filters and DefectSweep8433
     * (the stored errors behind the report's defect section) read what was left. INFO rows are trimmed as before; a WARN,
     * ERROR or CRASH row leaves only when [MAX_LOGS] newer ones of those levels exist.
     */
    private fun trim8818(database: SQLiteDatabase) {
        try {
            database.execSQL("DELETE FROM error_logs WHERE id <= (SELECT MAX(id) FROM error_logs) - $MAX_LOGS AND level IN ('DEBUG','INFO')")
            database.execSQL(
                "DELETE FROM error_logs WHERE level NOT IN ('DEBUG','INFO') AND id <= COALESCE(" +
                    "(SELECT id FROM error_logs WHERE level NOT IN ('DEBUG','INFO') ORDER BY id DESC LIMIT 1 OFFSET $MAX_LOGS), -1)"
            )
            trims8818.incrementAndGet()
        } catch (e: Exception) {
            android.util.Log.e("ErrorLogger", "Failed to trim: ${e.message}")
        }
    }

    /** Report line: rows written, transactions, trims, rows dropped under pressure, rows waiting. */
    fun statusLine8818(): String =
        "errorLog8818[rows=${rowsWritten8818.get()} transactions=${batches8818.get()} trims=${trims8818.get()} " +
            "infoHeld9732=${infoHeld9732.get()} droppedUnderPressure=${droppedUnderPressure.get()} droppedHard8821=${droppedHard8821.get()} " +
            "failedRows9645=${failedRows9645.get()} failedStacks=${failedStacks.get()} cancelledRows9645=${cancelledRows9645.get()} " +
            "droppedCrash9644=${droppedCrash9644.get()} pending=${pendingWrites.get()} pendingCrash9644=${pendingCrash9644.get()} " +
            "infoNotWritten9975=${infoNotWritten9975.get()} " +
            "top8821=${byComponent8821.entries.map { it.key to it.value.get() }.sortedByDescending { it.second }.take(8).joinToString(",") { "${it.first}:${it.second}" }} " +
            "rule=queued rows written in one transaction (rows wait up to ${FLUSH_WAIT_MS_8863}ms for each other; errors and $FLUSH_NOW_ROWS_8863 waiting rows at once), " +
            "table kept to the newest $MAX_LOGS rows of INFO and, on their own, the newest $MAX_LOGS of WARN/ERROR/CRASH]"

    private fun writeToDb9644(
        statement: android.database.sqlite.SQLiteStatement,
        ts: Long,
        lvlName: String,
        component: String,
        msg: String,
        stack: String?,
        sid: String,
    ) {
        statement.clearBindings()
        statement.bindLong(1, ts)
        statement.bindString(2, lvlName)
        statement.bindString(3, component)
        statement.bindString(4, msg)
        if (stack == null) statement.bindNull(5) else statement.bindString(5, stack)
        statement.bindString(6, sid)
        check(statement.executeInsert() != -1L) { "log row rejected" }
    }

    // ── Query methods ─────────────────────────────────────────────────

    fun getRecentLogs(limit: Int = 100, minLevel: Level = Level.DEBUG): List<LogEntry> {
        val database = db ?: return emptyList()
        val logs = mutableListOf<LogEntry>()
        
        try {
            val levelIndex = Level.values().indexOf(minLevel)
            val validLevels = Level.values().drop(levelIndex).map { "'${it.name}'" }.joinToString(",")
            
            val cursor = database.rawQuery(
                "SELECT * FROM error_logs WHERE level IN ($validLevels) ORDER BY timestamp DESC LIMIT ?",
                arrayOf(limit.toString())
            )
            
            cursor.use {
                while (it.moveToNext()) {
                    logs.add(LogEntry(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        timestamp = it.getLong(it.getColumnIndexOrThrow("timestamp")),
                        level = Level.valueOf(it.getString(it.getColumnIndexOrThrow("level"))),
                        component = it.getString(it.getColumnIndexOrThrow("component")),
                        message = it.getString(it.getColumnIndexOrThrow("message")),
                        stackTrace = it.getString(it.getColumnIndexOrThrow("stack_trace")),
                        sessionId = it.getString(it.getColumnIndexOrThrow("session_id")),
                    ))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ErrorLogger", "Failed to query logs: ${e.message}")
        }
        
        return logs
    }

    fun getLogsByComponent(component: String, limit: Int = 50): List<LogEntry> {
        val database = db ?: return emptyList()
        val logs = mutableListOf<LogEntry>()
        
        try {
            val cursor = database.rawQuery(
                "SELECT * FROM error_logs WHERE component = ? ORDER BY timestamp DESC LIMIT ?",
                arrayOf(component, limit.toString())
            )
            
            cursor.use {
                while (it.moveToNext()) {
                    logs.add(LogEntry(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        timestamp = it.getLong(it.getColumnIndexOrThrow("timestamp")),
                        level = Level.valueOf(it.getString(it.getColumnIndexOrThrow("level"))),
                        component = it.getString(it.getColumnIndexOrThrow("component")),
                        message = it.getString(it.getColumnIndexOrThrow("message")),
                        stackTrace = it.getString(it.getColumnIndexOrThrow("stack_trace")),
                        sessionId = it.getString(it.getColumnIndexOrThrow("session_id")),
                    ))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ErrorLogger", "Failed to query logs: ${e.message}")
        }
        
        return logs
    }

    fun getErrorsAndCrashes(limit: Int = 50): List<LogEntry> {
        return getRecentLogs(limit, Level.ERROR)
    }

    fun getCrashesOnly(limit: Int = 20): List<LogEntry> {
        return getRecentLogs(limit, Level.CRASH)
    }

    fun getCurrentSessionLogs(): List<LogEntry> {
        val database = db ?: return emptyList()
        val logs = mutableListOf<LogEntry>()
        
        try {
            val cursor = database.rawQuery(
                "SELECT * FROM error_logs WHERE session_id = ? ORDER BY timestamp DESC",
                arrayOf(sessionId)
            )
            
            cursor.use {
                while (it.moveToNext()) {
                    logs.add(LogEntry(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        timestamp = it.getLong(it.getColumnIndexOrThrow("timestamp")),
                        level = Level.valueOf(it.getString(it.getColumnIndexOrThrow("level"))),
                        component = it.getString(it.getColumnIndexOrThrow("component")),
                        message = it.getString(it.getColumnIndexOrThrow("message")),
                        stackTrace = it.getString(it.getColumnIndexOrThrow("stack_trace")),
                        sessionId = it.getString(it.getColumnIndexOrThrow("session_id")),
                    ))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ErrorLogger", "Failed to query logs: ${e.message}")
        }
        
        return logs
    }

    // ── Statistics ────────────────────────────────────────────────────

    fun getStats(): Map<String, Any> {
        val database = db ?: return emptyMap()
        
        return try {
            val totalCursor = database.rawQuery("SELECT COUNT(*) FROM error_logs", null)
            val total = if (totalCursor.moveToFirst()) totalCursor.getInt(0) else 0
            totalCursor.close()
            
            val errorsCursor = database.rawQuery(
                "SELECT COUNT(*) FROM error_logs WHERE level IN ('ERROR', 'CRASH')", null)
            val errors = if (errorsCursor.moveToFirst()) errorsCursor.getInt(0) else 0
            errorsCursor.close()
            
            val crashesCursor = database.rawQuery(
                "SELECT COUNT(*) FROM error_logs WHERE level = 'CRASH'", null)
            val crashes = if (crashesCursor.moveToFirst()) crashesCursor.getInt(0) else 0
            crashesCursor.close()
            
            mapOf(
                "total" to total,
                "errors" to errors,
                "crashes" to crashes,
                "sessionId" to sessionId,
            )
        } catch (e: Exception) {
            emptyMap()
        }
    }

    // ── Export ────────────────────────────────────────────────────────

    fun exportToText(limit: Int = 200, completeStacks: Boolean = false): String {
        val logs = getRecentLogs(limit)
        return buildString {
            appendLine("═══════════════════════════════════════════")
            appendLine("LIFECYCLE BOT ERROR LOG EXPORT")
            appendLine("Session: $sessionId")
            appendLine("Exported: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("═══════════════════════════════════════════")
            appendLine()
            
            logs.reversed().forEach { log ->
                appendLine("${log.timeFormatted} [${log.level}] ${log.component}")
                appendLine("  ${log.message}")
                if (!log.stackTrace.isNullOrBlank()) {
                    appendLine("  Stack: ${if (completeStacks) log.stackTrace else log.stackTrace.take(500)}")
                }
                appendLine()
            }
        }
    }

    // V5.0.4088 — COMPACT ERROR-LOG TABLE (operator: "the error log needs to be
    // truncated at the end into a much more condensed table. heaps of good info
    // is cut off"). Drops the verbose 3-line-per-entry format in favour of a
    // single-line table that fits ~40-50 entries in the same ~3.2KB budget the
    // verbose version chewed through with ~12 entries — and prepends a level +
    // component frequency rollup so the operator can spot patterns at a glance.
    fun exportToCompactTable(limit: Int = 80, msgMax: Int = 96): String {
        val logs = getRecentLogs(limit)
        if (logs.isEmpty()) return "(no log entries captured)"
        val levelHist = LinkedHashMap<String, Int>()
        val componentHist = LinkedHashMap<String, Int>()
        for (log in logs) {
            levelHist.merge(log.level.name, 1) { a, b -> a + b }
            componentHist.merge(log.component, 1) { a, b -> a + b }
        }
        return buildString {
            appendLine("Session: $sessionId · entries: ${logs.size} (newest first)")
            val byLevel = levelHist.entries.sortedByDescending { it.value }
                .joinToString(" · ") { "${it.key}=${it.value}" }
            appendLine("By level: $byLevel")
            val byComp = componentHist.entries.sortedByDescending { it.value }
                .take(8)
                .joinToString(" · ") { "${it.key}=${it.value}" }
            appendLine("Top components: $byComp")
            appendLine()
            appendLine("TIME     LVL  COMPONENT          MESSAGE")
            for (log in logs) {
                val time = log.timeFormatted.takeLast(8) // HH:MM:SS
                val lvl = log.level.name.padEnd(4).take(4)
                val comp = log.component.padEnd(18).take(18)
                val msg = log.message.replace('\n', ' ').replace('\r', ' ').trim()
                    .let { if (it.length > msgMax) it.take(msgMax - 1) + "…" else it }
                appendLine("$time $lvl $comp $msg")
            }
        }
    }

    // ── Cleanup ───────────────────────────────────────────────────────

    fun cleanup() {
        val database = db ?: return
        val runner = Runnable {
            // V5.0.8863 — the start-up trim keeps what the running trim keeps (it cut every level to the newest 500 rows,
            // so the last session's errors were gone at the next start).
            trim8818(database)
        }
        // V5.9.36: never block caller thread on the DELETE query
        ioHandler?.post(runner) ?: runner.run()
    }

    fun clearAll() {
        val database = db ?: return
        val runner = Runnable {
            try {
                database.execSQL("DELETE FROM error_logs")
            } catch (e: Exception) {
                android.util.Log.e("ErrorLogger", "Failed to clear: ${e.message}")
            }
        }
        ioHandler?.post(runner) ?: runner.run()
        log(Level.INFO, "System", "Logs cleared")
    }

    // ── Database helper ───────────────────────────────────────────────

    private class ErrorDbHelper(context: Context) : SQLiteOpenHelper(
        context, "error_logs.db", null, 1
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE error_logs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    timestamp INTEGER NOT NULL,
                    level TEXT NOT NULL,
                    component TEXT NOT NULL,
                    message TEXT NOT NULL,
                    stack_trace TEXT,
                    session_id TEXT NOT NULL
                )
            """)
            db.execSQL("CREATE INDEX idx_timestamp ON error_logs(timestamp)")
            db.execSQL("CREATE INDEX idx_level ON error_logs(level)")
            db.execSQL("CREATE INDEX idx_component ON error_logs(component)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS error_logs")
            onCreate(db)
        }
    }
}
