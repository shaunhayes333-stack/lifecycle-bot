package com.lifecyclebot.engine.truth

import android.database.sqlite.SQLiteDatabase
import com.lifecyclebot.AATEApp
import com.lifecyclebot.data.Candle
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Reconstruct closed venue-specific minute bars from dated tape and observed SOL/USD.
 * A minute without prints needs positive evidence that the exact pool's vault was quiet.
 *
 * V5.0.9959 (R619) — owner, 31 Dec: "I fucking told you to flip the processes to newer smarter fsster better code type". The
 * last crash was this thread out of memory (5.0.9862, TapeCandles9291.read): every coin, once a minute, read 24 h of SOL/USD into
 * a TreeMap of boxed entries and grouped its trades in SQLite with a formatted string per trade. Now the bars are built in Rust
 * from the coin's run in TradeRing9958 (outside the heap), the SOL/USD rate is one primitive table by minute that the rate's own
 * writer fills, and only the witness rows (quiet minutes) still come from the table. The table read stays for what the ring cannot
 * answer: a past moment (the crypto lane's asOf), no Rust, or a coin that has dropped trades older than the window. */
internal object TapeCandles9291 {
    private const val MIN = 60_000L
    internal data class Bar(val at: Long, val venue: String, val open: Double, val high: Double, val low: Double,
                            val close: Double, val volumeSol: Double, val volumeUsd: Double, val closeSol: Double, val lastSig: String,
                            val lastKey9959: Long = 0L) {
        /** Was this bar's last trade in the transaction [sig]? (the ring keeps a signature's hash, the table the signature) */
        fun lastIn9959(sig: String): Boolean = if (lastKey9959 != 0L) TradeRing9958.sameTx9959(lastKey9959, sig) else lastSig == sig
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
                        read(it, mint, if (crypto9865 && asOf9865 > 0L) asOf9865 else System.currentTimeMillis(), lookbackMs = if (crypto9865) 12L * MIN else 24 * 60 * MIN,
                            ring9959 = !(crypto9865 && asOf9865 > 0L))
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
    // V5.0.9959 (R619) — SOL/USD by minute, first rate of each minute (as sol_usd's primary key keeps it), 26 h, no boxing
    private const val RATE_SLOTS_9959 = 26 * 60
    private val rateT = LongArray(RATE_SLOTS_9959); private val rateP = DoubleArray(RATE_SLOTS_9959)
    @Volatile private var ratesFrom9959 = Long.MAX_VALUE   // the oldest moment the table is whole from
    private val rateLock = Any()

    /** LaunchHour8628.rate9291: one observed SOL/USD rate at [at]. */
    internal fun rate9959(at: Long, price: Double) {
        if (at <= 0L || !(price > 0.0) || !price.isFinite()) return
        val m = at / MIN; val i = (m % RATE_SLOTS_9959).toInt()
        synchronized(rateLock) { if (rateT[i] / MIN != m || rateT[i] <= 0L) { rateT[i] = at; rateP[i] = price } }
    }

    /** Pure over the table: the latest rate at or before [at] and no older than 2 min, or null. */
    internal fun rateAt9959(at: Long): Double? = synchronized(rateLock) {
        var bestT = Long.MIN_VALUE; var best = Double.NaN
        for (back in 0..2) {
            val m = at / MIN - back; if (m < 0) continue
            val i = (m % RATE_SLOTS_9959).toInt()
            val t = rateT[i]
            if (t > 0L && t / MIN == m && t <= at && t > bestT) { bestT = t; best = rateP[i] }
        }
        if (bestT != Long.MIN_VALUE && at - bestT <= 2 * MIN) best else null
    }

    /** The table filled from sol_usd once a run, for the minutes before this run's own rates. */
    private fun seedRates9959(db: SQLiteDatabase, now: Long) {
        if (ratesFrom9959 != Long.MAX_VALUE) return
        val from = now - (RATE_SLOTS_9959 - 2) * MIN
        db.rawQuery("SELECT t,price FROM sol_usd WHERE t >= ? ORDER BY t", arrayOf(from.toString())).use { c ->
            while (c.moveToNext()) rate9959(c.getLong(0), c.getDouble(1))
        }
        ratesFrom9959 = from
    }

    private val ringOut9959 by lazy { LongArray((24 * 60 + 2) * 8) }
    private val ringScratch9959 by lazy { TradeRing9958.Scratch9958() }

    internal fun read(db: SQLiteDatabase, mint: String, asOf: Long, lookbackMs: Long = 24 * 60 * MIN, ring9959: Boolean = false): List<Bar> {
        val end = asOf / MIN * MIN
        val start = end - lookbackMs
        seedRates9959(db, System.currentTimeMillis())
        val local: java.util.TreeMap<Long, Double>? = if (start - 2 * MIN >= ratesFrom9959) null else java.util.TreeMap<Long, Double>().also { r ->
            db.rawQuery("SELECT t,price FROM sol_usd WHERE t BETWEEN ? AND ? ORDER BY t",
                arrayOf((start - 2 * MIN).toString(), end.toString())).use { c -> while (c.moveToNext()) r[c.getLong(0)] = c.getDouble(1) }
        }
        fun rate(at: Long): Double? = if (local == null) rateAt9959(at) else local.floorEntry(at)?.takeIf { at - it.key <= 2 * MIN }?.value
        val bars = java.util.TreeMap<Long, Bar>()
        val mixed = HashSet<Long>()
        val fromRing = if (ring9959 && end + MIN > System.currentTimeMillis() / MIN * MIN)
            TradeRing9958.bars9959(mint, start, end, ringScratch9959, ringOut9959) else null
        if (fromRing != null) {
            for (b: TradeRing9958.Bar9959 in fromRing) {
                if (b.venue.isEmpty()) { mixed += b.at; continue }
                val usd = rate(b.at) ?: continue
                bars[b.at] = Bar(b.at, b.venue, b.open * usd, b.high * usd, b.low * usd, b.close * usd, b.volumeSol, b.volumeSol * usd,
                    b.close, "", b.lastKey)
            }
            ringBuilt.incrementAndGet()
        } else {
            tableBuilt.incrementAndGet()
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
                if (!seed.lastIn9959(c.getString(3)) || seed.venue != venue || seed.at != from / MIN * MIN) continue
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

    private val ringBuilt = java.util.concurrent.atomic.AtomicLong(); private val tableBuilt = java.util.concurrent.atomic.AtomicLong()
    fun statusLine9959(): String = "tapeCandles9959{fromRing=${ringBuilt.get()} fromTable=${tableBuilt.get()}}"
}
