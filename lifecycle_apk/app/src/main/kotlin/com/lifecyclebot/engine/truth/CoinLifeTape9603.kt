package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import kotlin.math.abs

/**
 * V5.0.9603 — a coin's life read from the 48 h executed tape (LaunchHour8628's `trade` table, price in SOL per token).
 * Read-only on the WAL database, one coin per call, on CoinLife9603's own thread; never on a decision's thread.
 * Two bounded reads: the highest prints and the latest print.
 */
internal object CoinLifeTape9603 {
    private const val TOP_ROWS = 32

    fun read(mint: String, nowMs: Long): CoinLife9603.TapeLife9603? {
        val path = LaunchHour8628.dbFile9521() ?: return null
        if (!path.exists()) return null
        val solUsd = try { com.lifecyclebot.engine.WalletManager.freshSolPrice8163(nowMs) } catch (_: Throwable) { 0.0 }
        return SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use { tape ->
            val prices = ArrayList<Double>(TOP_ROWS)
            val times = ArrayList<Long>(TOP_ROWS)
            tape.rawQuery("SELECT p,t FROM trade WHERE m=? AND p>0 AND t>0 ORDER BY p DESC LIMIT $TOP_ROWS", arrayOf(mint)).use { c ->
                while (c.moveToNext()) { prices.add(c.getDouble(0)); times.add(c.getLong(1)) }
            }
            if (prices.isEmpty()) return@use null
            var lastSol = 0.0
            var lastAt = 0L
            tape.rawQuery("SELECT p,t FROM trade WHERE m=? AND p>0 AND t>0 ORDER BY t DESC LIMIT 1", arrayOf(mint)).use { c ->
                if (c.moveToFirst()) { lastSol = c.getDouble(0); lastAt = c.getLong(1) }
            }
            fold(prices, times, lastSol, lastAt, solUsd)
        }
    }

    /**
     * The tape's corroborated peak from its highest prints (sorted high to low): the top print, and the highest print at
     * least [CoinLife9603.CORROBORATE_MS_9603] away from it. When every one of the highest prints sits inside one burst,
     * the lowest of them stands in: a level that many executed prints reached.
     */
    fun fold(prices: List<Double>, times: List<Long>, lastSol: Double, lastAt: Long, solUsd: Double): CoinLife9603.TapeLife9603? {
        if (prices.isEmpty() || prices.size != times.size) return null
        val topSol = prices[0]
        val topAt = times[0]
        var runSol = 0.0
        var runAt = 0L
        for (i in 1 until prices.size) {
            if (abs(times[i] - topAt) >= CoinLife9603.CORROBORATE_MS_9603) { runSol = prices[i]; runAt = times[i]; break }
        }
        if (runSol <= 0.0) {
            if (prices.size < 2) return null
            runSol = prices.last()
            runAt = topAt + CoinLife9603.CORROBORATE_MS_9603
        }
        return CoinLife9603.TapeLife9603(topSol, topAt, runSol, runAt, lastSol, lastAt, solUsd)
    }
}
