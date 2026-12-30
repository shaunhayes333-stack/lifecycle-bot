package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9914 (R605) §ONE_READ_OF_A_COINS_OWN_TRADES — owner, 31 Dec: "we literally have an on board token manager thats supposed to
 * database all that shit"; "we should literally be able to build a full chart from birth on any token that hits aate".
 *
 * Every witnessed executed trade the bot hears or backfills is already filed once in LaunchHour8628's `trade` table, with its
 * chain time, its own price, its SOL, its side and its trader's wallet, for 48 h (the same call that writes the coin's record,
 * CoinRecord9909). This is the one read of those rows for any part of the bot that needs the coin's trades with side, size and
 * wallet: no second store, no copy per reader. The rows land in the caller's [Rows9914] (primitive arrays it reuses), oldest
 * first; when the coin has more than the caller's capacity, the newest that fit are kept.
 *
 * Off the trading thread only (one bounded, indexed read of a WAL database, trade_time on (m, t)). The table is written in
 * batches, so its newest second can lag the live tape by the writer's batch; the coin's record and TradeTape8100 are the live view.
 */
object CoinTrades9914 {
    /** The most rows one read returns, whatever the caller asks: a coin's 48 h never becomes a new memory problem. */
    const val MAX_ROWS_9914 = 20_000

    class Rows9914(capacity: Int) {
        val cap: Int = capacity.coerceIn(1, MAX_ROWS_9914)
        /** chain time (ms), price in the coin's own quote per token, SOL of the trade, buy (true) or sell, the trader's wallet */
        val t = LongArray(cap)
        val p = DoubleArray(cap)
        val sol = DoubleArray(cap)
        val buy = BooleanArray(cap)
        val wallet = arrayOfNulls<String>(cap)
        var n = 0
            internal set

        internal fun clear() { n = 0; java.util.Arrays.fill(wallet, null) }

        /** Pure: rows read newest first, put back oldest first in place. */
        internal fun reverse() {
            var i = 0; var j = n - 1
            while (i < j) {
                val a = t[i]; t[i] = t[j]; t[j] = a
                val b = p[i]; p[i] = p[j]; p[j] = b
                val c = sol[i]; sol[i] = sol[j]; sol[j] = c
                val d = buy[i]; buy[i] = buy[j]; buy[j] = d
                val e = wallet[i]; wallet[i] = wallet[j]; wallet[j] = e
                i++; j--
            }
        }
    }

    internal const val ROWS_SQL_9914 = "SELECT t,p,v,side,w FROM trade WHERE m=? AND t>=? AND p>0 AND t>0 ORDER BY t DESC LIMIT ?"

    private val reads = AtomicLong()
    private val rowsServed = AtomicLong()
    private val failed = AtomicLong()

    /** Where the rows come from. A test replaces it; the app reads LaunchHour8628's table. */
    @Volatile internal var source9914: ((String, Long, Rows9914) -> Int)? = null

    /** [mint]'s stored trades from chain time [fromMs] into [rows], oldest first: the count, or -1 when the store is unreadable. */
    fun read9914(mint: String, fromMs: Long, rows: Rows9914): Int {
        rows.clear()
        if (mint.isBlank()) return 0
        reads.incrementAndGet()
        val n = try { (source9914 ?: ::readStore9914)(mint, fromMs, rows) } catch (_: Throwable) { -1 }
        if (n < 0) { failed.incrementAndGet(); rows.clear(); return -1 }
        rowsServed.addAndGet(n.toLong())
        return n
    }

    private fun readStore9914(mint: String, fromMs: Long, rows: Rows9914): Int {
        val path = LaunchHour8628.dbFile9521() ?: return -1
        if (!path.exists()) return 0
        return SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(ROWS_SQL_9914, arrayOf(mint, fromMs.coerceAtLeast(0L).toString(), rows.cap.toString())).use { c ->
                var i = 0
                while (c.moveToNext() && i < rows.cap) {
                    rows.t[i] = c.getLong(0); rows.p[i] = c.getDouble(1)
                    rows.sol[i] = if (c.isNull(2)) Double.NaN else c.getDouble(2)
                    rows.buy[i] = c.getInt(3) == 1
                    rows.wallet[i] = if (c.isNull(4)) null else c.getString(4)?.takeIf { it.isNotBlank() }
                    i++
                }
                rows.n = i
            }
            rows.reverse()
            rows.n
        }
    }

    fun statusLine9914(): String = "coinTrades9914{reads=${reads.get()} rows=${rowsServed.get()} failed=${failed.get()}}"
}
