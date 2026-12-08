package com.lifecyclebot.engine.truth

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.6405 §1+§2 — CRASH-SAFE PORTFOLIO PERSISTENCE.
 *
 * OPERATOR DIRECTIVE
 * ───────────────────
 * "Room Database with WAL/transactions" — the SharedPreferences-backed
 *  portfolio has no ACID guarantee. A restart mid-write leaves the
 *  in-app state inconsistent with the wallet.
 *
 * IMPLEMENTATION NOTE
 * ────────────────────
 * We back the crash-safe store with Android's platform SQLite (which
 * is the same engine Room compiles onto). This gives us:
 *   • WAL journal mode (enableWriteAheadLogging)
 *   • Real ACID transactions
 *   • Zero new gradle deps (no KSP/KAPT risk on the CI-only build)
 *
 * A follow-up commit can wrap this store with Room's DAO annotations
 * for compile-time query validation; the on-disk shape stays identical.
 *
 * SCHEMA (v1)
 * ───────────
 *   paper_trade_event  (append-only, immutable)
 *     _id INTEGER PRIMARY KEY AUTOINCREMENT
 *     ts_ms INTEGER NOT NULL
 *     wallet TEXT NOT NULL
 *     mint TEXT NOT NULL
 *     position_generation INTEGER NOT NULL
 *     kind TEXT NOT NULL                -- BUY_INTENT, BUY_VERIFIED, SELL_INTENT, SELL_VERIFIED, TERMINAL
 *     raw_qty TEXT NOT NULL             -- BigInteger.toString()
 *     lamports TEXT NOT NULL            -- BigInteger.toString()
 *     source TEXT
 *     note TEXT
 *
 *   paper_position  (durable checkpoint, one row per wallet+mint+gen)
 *     wallet TEXT NOT NULL
 *     mint TEXT NOT NULL
 *     position_generation INTEGER NOT NULL
 *     entry_raw TEXT NOT NULL
 *     sold_raw TEXT NOT NULL
 *     entry_lamports TEXT NOT NULL
 *     is_paper INTEGER NOT NULL          -- 0 = live, 1 = paper
 *     terminal TEXT                      -- NULL = open
 *     terminal_at_ms INTEGER             -- NULL = open
 *     PRIMARY KEY (wallet, mint, position_generation)
 */
object PortfolioStore6405 {

    private const val DB_NAME = "portfolio6405.db"
    private const val DB_VERSION = 2

    private val helperRef = AtomicReference<Helper?>(null)

    fun attach(context: Context) {
        if (helperRef.get() != null) return
        val h = Helper(context.applicationContext)
        // Enable WAL BEFORE any writable-database access.
        h.setWriteAheadLoggingEnabled(true)
        helperRef.set(h)
        try {
            ForensicLogger.lifecycle(
                "PORTFOLIO_STORE_6405_ATTACHED",
                "db=$DB_NAME version=$DB_VERSION wal=true",
            )
            PipelineHealthCollector.labelInc("PORTFOLIO_STORE_6405_ATTACHED")
        } catch (_: Throwable) {}
    }

    fun isAttached(): Boolean = helperRef.get() != null

    /** Insert a canonical trade event. Append-only; never updates. */
    fun appendEvent(
        wallet: String,
        mint: String,
        positionGeneration: Long,
        kind: String,
        rawQty: BigInteger,
        lamports: BigInteger,
        source: String = "",
        note: String = "",
    ): Long {
        val h = helperRef.get() ?: return -1L
        return try {
            val db = h.writableDatabase
            val cv = ContentValues().apply {
                put("ts_ms", System.currentTimeMillis())
                put("wallet", wallet)
                put("mint", mint)
                put("position_generation", positionGeneration)
                put("kind", kind)
                put("raw_qty", rawQty.toString())
                put("lamports", lamports.toString())
                put("source", source)
                put("note", note)
            }
            // The receipt commits first. Neither the retry marker nor the
            // auxiliary checkpoint may roll back primary verified evidence.
            val id = db.insertOrThrow("paper_trade_event", null, cv)
            try {
                db.beginTransactionNonExclusive()
                try {
                    val pending = ContentValues().apply {
                        put("wallet", wallet); put("mint", mint); put("position_generation", positionGeneration)
                        put("receipt_id", id); put("recorded_at_ms", System.currentTimeMillis())
                    }
                    check(db.insertWithOnConflict("paper_projection_pending_9325", null, pending,
                        SQLiteDatabase.CONFLICT_REPLACE) >= 0L) { "projection retry marker write failed" }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            } catch (t: Throwable) {
                // Ordinary startup folds all open receipt rows even if this
                // secondary marker could not be stored.
                try {
                    PipelineHealthCollector.labelInc("PORTFOLIO_RETRY_MARKER_FAILED_9325")
                    ErrorLogger.warn("PortfolioStore6405", "receipt=$id retained; retry marker unavailable: ${t.message?.take(120)}")
                } catch (_: Throwable) {}
            }
            try {
                db.beginTransactionNonExclusive()
                try {
                    val row = readPosition9325(db, wallet, mint, positionGeneration)
                    if (row != null) {
                        val folded = PortfolioReceiptProjection9325.reconcile(row, readReceipts9325(db, row))
                        if (folded.row != row) writePosition9325(db, folded.row)
                        clearReconciledPending9325(db, folded)
                    }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            } catch (t: Throwable) {
                try {
                    PipelineHealthCollector.labelInc("PORTFOLIO_PROJECTION_PENDING_9325")
                    ForensicLogger.lifecycle("PORTFOLIO_PROJECTION_PENDING_9325",
                        "receipt=$id mint=${mint.take(10)} gen=$positionGeneration source=$source")
                    ErrorLogger.warn("PortfolioStore6405", "verified receipt retained; checkpoint retry pending: ${t.message?.take(120)}")
                } catch (_: Throwable) {}
            }
            id
        } catch (t: Throwable) {
            ErrorLogger.warn(
                "PortfolioStore6405",
                "appendEvent failed: ${t.message?.take(120)}",
            )
            -1L
        }
    }

    data class PositionRow(
        val wallet: String,
        val mint: String,
        val positionGeneration: Long,
        val entryRaw: BigInteger,
        val soldRaw: BigInteger,
        val entryLamports: BigInteger,
        val isPaper: Boolean,
        val terminal: String?,
        val terminalAtMs: Long?,
    ) {
        val remainingRaw: BigInteger get() = entryRaw.subtract(soldRaw).max(BigInteger.ZERO)
    }

    /**
     * Upsert a position row atomically (BEGIN/COMMIT). Used for buy
     * fills, sell fills, and terminal marking — the whole sequence
     * is one transaction so a crash mid-write either leaves the prior
     * value intact or the new value fully committed.
     */
    fun upsertPosition(row: PositionRow): Boolean {
        val h = helperRef.get() ?: return false
        return try {
            val db = h.writableDatabase
            db.beginTransactionNonExclusive()
            try {
                val previous = readPosition9325(db, row.wallet, row.mint, row.positionGeneration)
                val merged = PortfolioReceiptProjection9325.merge(previous, row)
                    ?: throw IllegalArgumentException("existing checkpoint basis conflict")
                val folded = PortfolioReceiptProjection9325.reconcile(merged, readReceipts9325(db, merged))
                writePosition9325(db, folded.row)
                clearReconciledPending9325(db, folded)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            true
        } catch (t: Throwable) {
            ErrorLogger.warn(
                "PortfolioStore6405",
                "upsertPosition failed: ${t.message?.take(120)}",
            )
            false
        }
    }

    fun findPosition(wallet: String, mint: String, positionGeneration: Long): PositionRow? {
        val h = helperRef.get() ?: return null
        return try {
            val db = h.writableDatabase
            db.beginTransactionNonExclusive()
            try {
                val row = readPosition9325(db, wallet, mint, positionGeneration)
                val result = row?.let { PortfolioReceiptProjection9325.reconcile(it, readReceipts9325(db, it)) }
                if (result != null) {
                    if (result.row != row) writePosition9325(db, result.row)
                    clearReconciledPending9325(db, result)
                }
                db.setTransactionSuccessful()
                result?.row
            } finally { db.endTransaction() }
        } catch (_: Throwable) { null }
    }

    /** Reconcile legacy checkpoints before they can seed restart raw-quantity state. */
    fun openPositions(): List<PositionRow> {
        val h = helperRef.get() ?: return emptyList()
        return try {
            val db = h.writableDatabase
            db.beginTransactionNonExclusive()
            try {
                val selection = "terminal IS NULL OR EXISTS (SELECT 1 FROM paper_projection_pending_9325 q " +
                    "WHERE q.wallet=paper_position.wallet AND q.mint=paper_position.mint " +
                    "AND q.position_generation=paper_position.position_generation)"
                val rows = db.query("paper_position", null, selection, null, null, null, null).use { c ->
                    buildList { while (c.moveToNext()) add(readPosition(c)) }
                }
                // One receipt cursor for all open rows, not one SQLite query per historical lot.
                val receipts = HashMap<Triple<String, String, Long>, MutableList<PortfolioReceiptProjection9325.Receipt>>()
                db.rawQuery("""SELECT e.* FROM paper_trade_event e INNER JOIN paper_position p
                    ON e.wallet=p.wallet AND e.mint=p.mint AND e.position_generation=p.position_generation
                    WHERE p.terminal IS NULL OR EXISTS (SELECT 1 FROM paper_projection_pending_9325 q
                    WHERE q.wallet=p.wallet AND q.mint=p.mint AND q.position_generation=p.position_generation)
                    ORDER BY e._id""".trimIndent(), null).use { c ->
                    while (c.moveToNext()) {
                        val r = readReceipt9325(c)
                        receipts.getOrPut(Triple(r.wallet, r.mint, r.generation)) { ArrayList() }.add(r)
                    }
                }
                var changed = 0
                var closed = 0
                var unresolved = 0
                val out = ArrayList<PositionRow>()
                for (row in rows) {
                    val result = PortfolioReceiptProjection9325.reconcile(row,
                        receipts[Triple(row.wallet, row.mint, row.positionGeneration)].orEmpty())
                    val folded = result.row
                    if (folded != row) { writePosition9325(db, folded); changed++ }
                    clearReconciledPending9325(db, result)
                    if (folded.terminal == null) out.add(folded) else closed++
                    if (!result.proved && !row.isPaper) unresolved++
                }
                db.setTransactionSuccessful()
                try {
                    PipelineHealthCollector.labelInc("PORTFOLIO_RECEIPTS_RECONCILED_9325")
                    ForensicLogger.lifecycle("PORTFOLIO_RECEIPTS_RECONCILED_9325",
                        "rows=${rows.size} corrected=$changed closed=$closed unresolved=$unresolved open=${out.size} scope=auxiliary_checkpoint")
                } catch (_: Throwable) {}
                out
            } finally { db.endTransaction() }
        } catch (t: Throwable) {
            ErrorLogger.warn("PortfolioStore6405", "openPositions receipt reconciliation failed: ${t.message?.take(120)}")
            emptyList()
        }
    }

    private fun readPosition9325(db: SQLiteDatabase, wallet: String, mint: String, generation: Long): PositionRow? =
        db.query("paper_position", null, "wallet=? AND mint=? AND position_generation=?",
            arrayOf(wallet, mint, generation.toString()), null, null, null).use { c ->
            if (!c.moveToFirst()) null else readPosition(c)
        }

    private fun writePosition9325(db: SQLiteDatabase, row: PositionRow) {
        val cv = ContentValues().apply {
            put("wallet", row.wallet); put("mint", row.mint); put("position_generation", row.positionGeneration)
            put("entry_raw", row.entryRaw.toString()); put("sold_raw", row.soldRaw.toString())
            put("entry_lamports", row.entryLamports.toString()); put("is_paper", if (row.isPaper) 1 else 0)
            if (row.terminal != null) put("terminal", row.terminal) else putNull("terminal")
            if (row.terminalAtMs != null) put("terminal_at_ms", row.terminalAtMs) else putNull("terminal_at_ms")
        }
        check(db.insertWithOnConflict("paper_position", null, cv, SQLiteDatabase.CONFLICT_REPLACE) >= 0L) {
            "checkpoint write failed"
        }
    }

    private fun clearReconciledPending9325(db: SQLiteDatabase, result: PortfolioReceiptProjection9325.Result) {
        if (result.proved || result.reason == "NO_VERIFIED_SALE" || result.reason == "PAPER_UNCHANGED") {
            val row = result.row
            db.delete("paper_projection_pending_9325", "wallet=? AND mint=? AND position_generation=?",
                arrayOf(row.wallet, row.mint, row.positionGeneration.toString()))
        }
    }

    private fun readReceipts9325(db: SQLiteDatabase, row: PositionRow): List<PortfolioReceiptProjection9325.Receipt> =
        db.query("paper_trade_event", null, "wallet=? AND mint=? AND position_generation=?",
            arrayOf(row.wallet, row.mint, row.positionGeneration.toString()), null, null, "_id").use { c ->
            buildList { while (c.moveToNext()) add(readReceipt9325(c)) }
        }

    private fun readReceipt9325(c: android.database.Cursor): PortfolioReceiptProjection9325.Receipt {
        fun text(name: String): String = c.getString(c.getColumnIndexOrThrow(name)) ?: ""
        return PortfolioReceiptProjection9325.Receipt(text("wallet"), text("mint"),
            c.getLong(c.getColumnIndexOrThrow("position_generation")), c.getLong(c.getColumnIndexOrThrow("ts_ms")),
            text("kind"), text("raw_qty").toBigIntegerOrNull(), text("lamports").toBigIntegerOrNull(), text("source"), text("note"))
    }

    private fun readPosition(c: android.database.Cursor): PositionRow {
        fun col(name: String) = c.getColumnIndexOrThrow(name)
        val terminalIdx = c.getColumnIndex("terminal")
        val terminalAtIdx = c.getColumnIndex("terminal_at_ms")
        return PositionRow(
            wallet = c.getString(col("wallet")),
            mint = c.getString(col("mint")),
            positionGeneration = c.getLong(col("position_generation")),
            entryRaw = BigInteger(c.getString(col("entry_raw"))),
            soldRaw = BigInteger(c.getString(col("sold_raw"))),
            entryLamports = BigInteger(c.getString(col("entry_lamports"))),
            isPaper = c.getInt(col("is_paper")) == 1,
            terminal = if (terminalIdx >= 0 && !c.isNull(terminalIdx)) c.getString(terminalIdx) else null,
            terminalAtMs = if (terminalAtIdx >= 0 && !c.isNull(terminalAtIdx)) c.getLong(terminalAtIdx) else null,
        )
    }

    /** Diagnostics — row counts for the operator dashboard. */
    fun rowCounts(): Pair<Int, Int> {
        val h = helperRef.get() ?: return 0 to 0
        return try {
            val db = h.readableDatabase
            val events = db.query("paper_trade_event", arrayOf("COUNT(*)"), null, null, null, null, null)
                .use { if (it.moveToFirst()) it.getInt(0) else 0 }
            val positions = db.query("paper_position", arrayOf("COUNT(*)"), null, null, null, null, null)
                .use { if (it.moveToFirst()) it.getInt(0) else 0 }
            events to positions
        } catch (_: Throwable) { 0 to 0 }
    }

    /** For tests only — wipes the database. */
    internal fun clearForTest() {
        val h = helperRef.get() ?: return
        try {
            val db = h.writableDatabase
            db.beginTransaction()
            try {
                db.delete("paper_projection_pending_9325", null, null)
                db.delete("paper_trade_event", null, null)
                db.delete("paper_position", null, null)
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        } catch (_: Throwable) {}
    }

    private class Helper(ctx: Context) : SQLiteOpenHelper(ctx, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE paper_trade_event(
                    _id INTEGER PRIMARY KEY AUTOINCREMENT,
                    ts_ms INTEGER NOT NULL,
                    wallet TEXT NOT NULL,
                    mint TEXT NOT NULL,
                    position_generation INTEGER NOT NULL,
                    kind TEXT NOT NULL,
                    raw_qty TEXT NOT NULL,
                    lamports TEXT NOT NULL,
                    source TEXT,
                    note TEXT
                )""".trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX idx_event_mint_gen ON paper_trade_event(mint, position_generation)",
            )
            db.execSQL(
                """CREATE TABLE paper_position(
                    wallet TEXT NOT NULL,
                    mint TEXT NOT NULL,
                    position_generation INTEGER NOT NULL,
                    entry_raw TEXT NOT NULL,
                    sold_raw TEXT NOT NULL,
                    entry_lamports TEXT NOT NULL,
                    is_paper INTEGER NOT NULL,
                    terminal TEXT,
                    terminal_at_ms INTEGER,
                    PRIMARY KEY (wallet, mint, position_generation)
                )""".trimIndent(),
            )
            createPending9325(db)
        }

        private fun createPending9325(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS paper_projection_pending_9325(
                wallet TEXT NOT NULL, mint TEXT NOT NULL, position_generation INTEGER NOT NULL,
                receipt_id INTEGER NOT NULL, recorded_at_ms INTEGER NOT NULL,
                PRIMARY KEY(wallet, mint, position_generation)
            )""".trimIndent())
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createPending9325(db)
        }
    }
}
