package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase

/**
 * V5.0.9603 / 9909 (R603) — a coin's stored executed trades (LaunchHour8628's `trade` table: price in the coin's own quote per
 * token, chain time) read once to seed its record. Read-only on the WAL database, one coin per call, on CoinLife9603's own
 * thread; never on a decision's thread.
 *
 * Three bounded reads give the exact rows that decide the coin's life: the highest trade of each of its two best 5 s slots,
 * its first trade and its newest trade. Before 9909 the read took the 32 highest prints and, when all of them sat in one
 * burst, invented a second slot 5 s after the top; it then crossed into USD at the current SOL rate. Neither happens now:
 * a coin whose stored trades fill one slot has no corroborated peak, and the record stays in the coin's own unit.
 */
internal object CoinLifeTape9603 {
    /** The highest trade of each 5 s slot, best two slots (SQLite returns the row of MAX(p) for the bare t). */
    internal const val TOP_SLOTS_SQL_9909 =
        "SELECT MAX(p),t FROM trade WHERE m=? AND p>0 AND t>0 GROUP BY t/${CoinRecord9909.SLOT_MS_9909} ORDER BY MAX(p) DESC LIMIT 2"

    fun read(mint: String): CoinLife9603.Seed9909? {
        val path = LaunchHour8628.dbFile9521() ?: return null
        if (!path.exists()) return null
        return SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { tape ->
            val prices = DoubleArray(4)
            val times = LongArray(4)
            var n = 0
            tape.rawQuery(TOP_SLOTS_SQL_9909, arrayOf(mint)).use { c ->
                while (c.moveToNext() && n < 2) { prices[n] = c.getDouble(0); times[n] = c.getLong(1); n++ }
            }
            if (n == 0) return@use CoinLife9603.Seed9909(prices, times, 0)
            for (order in arrayOf("ASC", "DESC")) {
                tape.rawQuery("SELECT p,t FROM trade WHERE m=? AND p>0 AND t>0 ORDER BY t $order LIMIT 1", arrayOf(mint)).use { c ->
                    if (c.moveToFirst()) { prices[n] = c.getDouble(0); times[n] = c.getLong(1); n++ }
                }
            }
            CoinLife9603.Seed9909(prices, times, n)
        }
    }
}
