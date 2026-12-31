package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9994 (R634) — one read connection to the trade tape (LaunchHour8628's table) for the per-coin reads.
 *
 * 1 Jan 03:20 report (5.0.9973, 868 s): the coin-life reader was 7.5 % of the app's sampled CPU (CoinLife9603's reader thread
 * as the owning job), and every per-coin read of the tape opened the database file anew: 1,490 coin-life seeds and 1,941 trade
 * ring seeds in 15 minutes, plus each coin's minute candles. Each open builds a connection with an empty page cache, reads the
 * schema again, and every query then reads the coin's index pages from the file again. Measured on a desktop copy, the query
 * itself is not the cost (the five-second-slot GROUP BY reads the coin's rows in time order already); the open and the cold
 * cache are. These reads now share one read-only connection, opened when the tape file exists and kept for the process. The
 * tape is in WAL mode (LaunchHour8628), so each query reads the newest committed rows and the writer never waits on it.
 * The same queries, the same rows. Long scans (the launch replays, the corpus sweep, the export) keep their own connection so a
 * per-coin read never waits behind them.
 */
internal object LaunchHourReader9994 {
    @Volatile private var db: SQLiteDatabase? = null
    private val lock = Any()
    private val opens = AtomicLong(0L)
    private val reads = AtomicLong(0L)
    private val dropped = AtomicLong(0L)

    /** Test seam: the tape file, or null where there is no app (a JVM test reads nothing, as before). */
    @Volatile internal var file9994: () -> java.io.File? = { LaunchHour8628.dbFile9521() }

    private fun handle(): SQLiteDatabase? {
        db?.let { if (it.isOpen) return it }
        synchronized(lock) {
            db?.let { if (it.isOpen) return it }
            val f = file9994() ?: return null
            if (!f.exists()) return null
            val opened = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY)
            opens.incrementAndGet()
            db = opened
            return opened
        }
    }

    /**
     * [block] on the shared connection, or null when the tape file does not exist yet. A database error drops the connection
     * (the next read opens a new one) and is thrown to the caller, as a failed open was before.
     */
    fun <T> read(block: (SQLiteDatabase) -> T): T? {
        val h = handle() ?: return null
        reads.incrementAndGet()
        try { return block(h) } catch (e: SQLiteException) {
            synchronized(lock) { if (db === h) { db = null; dropped.incrementAndGet() } }
            throw e
        }
    }

    fun line9994(): String = "tapeReader9994{opens=${opens.get()} reads=${reads.get()} dropped=${dropped.get()}}"
}
