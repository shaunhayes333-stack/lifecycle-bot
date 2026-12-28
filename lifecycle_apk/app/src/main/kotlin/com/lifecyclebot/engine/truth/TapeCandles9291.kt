package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import com.lifecyclebot.AATEApp
import com.lifecyclebot.data.Candle
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Reconstruct closed venue-specific minute bars from dated tape and observed SOL/USD.
 * A minute without prints needs positive evidence that the exact pool's vault was quiet. */
internal object TapeCandles9291 {
    private const val MIN = 60_000L
    internal data class Bar(val at: Long, val venue: String, val open: Double, val high: Double, val low: Double,
                            val close: Double, val volumeSol: Double, val volumeUsd: Double, val closeSol: Double, val lastSig: String) {
        fun candle(): Candle = CandleCoverage8284.tag8284(
            Candle(at, close, 0.0, 0.0, 0.0, highUsd = high, lowUsd = low, openUsd = open,
                intervalMs8521 = MIN, periodVolumeUsd8521 = volumeUsd),
            CandleCoverage8284.Quality8284.TRADE_AGGREGATED, "sql_tape", venue)
    }

    private val worker by lazy {
        ThreadPoolExecutor(1, 1, 20L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(32),
            { r -> Thread(r, "tape-candles").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } },
            ThreadPoolExecutor.AbortPolicy()).apply { allowCoreThreadTimeOut(true) }
    }
    private val requested = LinkedHashMap<String, Long>(1024, 0.75f, true)
    fun request(mint: String, learner: Boolean = false, crypto9865: Boolean = false, asOf9865: Long = 0L, consume: (List<Bar>) -> Unit) {
        if (mint.length !in 32..44 || AATEApp.appContextOrNull() == null) return
        val key = when { learner -> "learn/$mint"; crypto9865 -> "crypto/$mint"; else -> mint }
        val minute = System.currentTimeMillis() / MIN
        synchronized(requested) {
            if (requested[key] == minute) return
            requested[key] = minute
            if (requested.size > 2048) requested.remove(requested.entries.first().key)
        }
        try {
            worker.execute {
                try {
                    val path = AATEApp.appContextOrNull()?.getDatabasePath("launch_hour_8628.db") ?: return@execute
                    if (!path.exists()) return@execute
                    val bars = SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use {
                        read(it, mint, if (crypto9865 && asOf9865 > 0L) asOf9865 else System.currentTimeMillis(), lookbackMs = if (crypto9865) 12L * MIN else 24 * 60 * MIN)
                    }
                    if (bars.isNotEmpty()) consume(bars)
                } catch (_: Exception) { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SQL_CANDLE_READ_FAILED_9291") }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { synchronized(requested) { requested.remove(key) } }
    }

    // The time/signature/side sort also resolves multiple trades in the same chain second deterministically.
    private const val BARS = """SELECT (t / 60000)*60000 AS bucket, venue,
        min(printf('%016d:%s:%d|%.17g',t,s,side,p)), max(p), min(p),
        max(printf('%016d:%s:%d|%.17g',t,s,side,p)), sum(v)
        FROM trade WHERE m=? AND t>=? AND t<? AND r<=? AND venue IS NOT NULL AND venue<>'' AND v>0 AND p>0
        GROUP BY bucket,venue ORDER BY bucket"""
    internal fun read(db: SQLiteDatabase, mint: String, asOf: Long, lookbackMs: Long = 24 * 60 * MIN): List<Bar> {
        val end = asOf / MIN * MIN
        val start = end - lookbackMs
        val rates = java.util.TreeMap<Long, Double>()
        db.rawQuery("SELECT t,price FROM sol_usd WHERE t BETWEEN ? AND ? ORDER BY t",
            arrayOf((start - 2 * MIN).toString(), end.toString())).use { c ->
            while (c.moveToNext()) rates[c.getLong(0)] = c.getDouble(1)
        }
        if (rates.isEmpty()) return emptyList()
        fun rate(at: Long) = rates.floorEntry(at)?.takeIf { at - it.key <= 2 * MIN }?.value
        val bars = java.util.TreeMap<Long, Bar>()
        val mixed = HashSet<Long>()
        db.rawQuery(BARS, arrayOf(mint, start.toString(), end.toString(), asOf.toString())).use { c ->
            while (c.moveToNext()) {
                val at = c.getLong(0)
                val usd = rate(at) ?: continue
                val last = c.getString(5)
                val close = last.substringAfterLast('|').toDoubleOrNull() ?: continue
                val open = c.getString(2).substringAfterLast('|').toDoubleOrNull() ?: continue
                if (at in bars) { mixed += at; continue }
                bars[at] = Bar(at, c.getString(1), open * usd, c.getDouble(3) * usd, c.getDouble(4) * usd,
                    close * usd, c.getDouble(6), c.getDouble(6) * usd, close, last.substringAfter(':').substringBefore(':'))
            }
        }
        mixed.forEach { bars.remove(it) }
        if (bars.isEmpty()) return emptyList()
        db.rawQuery("SELECT venue,a,b,sig FROM witness WHERE m=? AND b>? AND a<? AND received<=? ORDER BY a",
            arrayOf(mint, start.toString(), end.toString(), asOf.toString())).use { c ->
            while (c.moveToNext()) {
                val venue = c.getString(0)
                val from = c.getLong(1)
                val until = minOf(c.getLong(2), end)
                val seed = bars.floorEntry(from / MIN * MIN)?.value ?: continue
                if (seed.lastSig != c.getString(3) || seed.venue != venue || seed.at != from / MIN * MIN) continue
                var at = seed.at + MIN
                while (at + MIN <= until) {
                    if (at in mixed || at in bars) break
                    val usd = rate(at)
                    if (usd != null && at !in bars) {
                        val price = seed.closeSol * usd
                        bars[at] = Bar(at, venue, price, price, price, price, 0.0, 0.0, seed.closeSol, seed.lastSig)
                    }
                    at += MIN
                }
            }
        }
        return bars.values.toList()
    }
}
