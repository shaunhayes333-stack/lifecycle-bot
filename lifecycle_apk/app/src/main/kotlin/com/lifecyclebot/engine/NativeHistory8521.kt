package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CandleCoverage8284
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521
import com.lifecyclebot.engine.truth.TradeTape8100

/** Native momentum and bounce read observed prices in event order, never history insertion order. */
object NativeHistory8521 {
    private const val FRESH_MS = 120_000L
    private const val WINDOW_MS = 24L * 3_600_000L
    private const val PRINT_INTERVAL_MS = 15_000L
    private val minute = MultiTimeframeCharts8521.Frame8521.M1

    data class Read(
        val prices: List<Double>, val recentPrices: List<Double>, val high: Double?,
        val volumeRatio: Double?, val bouncePrices: List<Double>,
    ) {
        fun bounce8521(price: Double, buyPressure: Double): Boolean {
            if (bouncePrices.size < 4 || !price.isFinite() || price <= 0.0 ||
                !buyPressure.isFinite() || buyPressure !in 50.0..100.0 ||
                volumeRatio == null || !volumeRatio.isFinite() || volumeRatio < 0.5) return false
            val tail = bouncePrices.takeLast(8)
            val low = tail.minOrNull() ?: return false
            val at = tail.indexOf(low)
            return low > 0.0 && at < tail.lastIndex - 1 && price >= low * 1.02
        }
    }

    private data class Point(val atMs: Long, val price: Double, val high: Double, val shape: Boolean,
                             val pool: String, val quality: Int)
    private val pointOrder9322 = compareBy<Point> { it.atMs }.thenByDescending { it.quality }

    fun read8521(ts: TokenState, nowMs: Long): Read {
        val bars = MultiTimeframeCharts8521.snapshot8521(ts, minute, nowMs)
        val prints = try { TradeTape8100.observedPrints8287(ts.mint, nowMs, 65L * 60_000L).orEmpty() }
            catch (_: Throwable) { emptyList() }
        val pool = ts.lastPricePoolAddr.ifBlank { ts.tokenMap.poolAddress.ifBlank { ts.pairAddress } }
        return prepare8521(bars, prints, SolUsd8418.liveOrNull(nowMs), nowMs, pool)
    }

    internal fun prepare8521(bars: List<Candle>, prints: List<TradeTape8100.Print8128>, solUsd: Double?,
                             nowMs: Long, expectedPool: String = ""): Read {
        val closed = bars.filter { MultiTimeframeCharts8521.valid8521(it, minute, nowMs) }
        val tape = prints.filter { it.atMs > 0L && nowMs - it.atMs in 0L..WINDOW_MS &&
            it.priceSol.isFinite() && it.priceSol > 0.0 }
            .let { t -> if ((1 until t.size).all { t[it - 1].atMs <= t[it].atMs }) t else t.sortedBy { it.atMs } }   // V5.0.9727 — the tape is kept in time order
        val points = closed.map { c -> Point(c.ts + minute.intervalMs, c.priceUsd, c.highUsd, true,
            CandleCoverage8284.tagOf8284(c)?.pool.orEmpty(), CandleCoverage8284.qualityOf8284(c).rank) }.toMutableList()
        if (solUsd != null && solUsd.isFinite() && solUsd > 0.0) tape.forEach { p ->
            val price = p.priceSol * solUsd
            if (price.isFinite() && price > 0.0) points += Point(p.atMs, price, price, !p.priceOnly, p.pool, 6)
        }
        val pool = expectedPool.ifBlank { points.filter { it.pool.isNotBlank() }.maxByOrNull { it.atMs }?.pool.orEmpty() }
        fun sameVenue(venue: String): Boolean = pool.isBlank() || venue.isBlank() || venue == pool
        // The points are private to this read. Filter/sort them in place, then select the first
        // stable source-quality tie once per timestamp without a boxed timestamp set or copies
        // of the whole history. The source window and full price history remain unchanged.
        points.removeAll { nowMs - it.atMs !in 0L..WINDOW_MS || !sameVenue(it.pool) }
        points.sortWith(pointOrder9322)
        if (points.isEmpty() || nowMs - points.last().atMs !in 0L..FRESH_MS)
            return Read(emptyList(), emptyList(), null, null, emptyList())
        val volume = tapeVolume8521(tape.filter { sameVenue(it.pool) }, nowMs)
            ?: barVolume8521(closed.filter { sameVenue(CandleCoverage8284.tagOf8284(it)?.pool.orEmpty()) }, nowMs)
        // V5.0.8539 — the bounce witness reads executed prints / closed candles first; where the bot holds fewer than four of
        // them in five minutes (8538: GeckoTerminal served 26 of 1,868 asks, the PumpPortal tape denied) it reads the venue's
        // observed price points instead — price states shape, never volume (volumeRatio above still needs executed prints).
        // 8538 run: DIP_HUNTER WAIT_FOR_DIP_HISTORY_8535 x3,969, 0 qualified.
        var count = 0
        var recentCount = 0
        var shapeCount = 0
        var lastAt = Long.MIN_VALUE
        var high = 0.0
        for (point in points) {
            if (count > 0 && point.atMs == lastAt) continue
            high = if (count == 0) point.high else maxOf(high, point.high)
            count++
            lastAt = point.atMs
            if (nowMs - point.atMs <= 300_000L) {
                recentCount++
                if (point.shape) shapeCount++
            }
        }
        val prices = ArrayList<Double>(count)
        val recent = ArrayList<Double>(recentCount)
        val useShape = shapeCount >= 4
        val bounce = ArrayList<Double>(if (useShape) shapeCount else recentCount)
        var first = true
        for (point in points) {
            if (!first && point.atMs == lastAt) continue
            first = false
            lastAt = point.atMs
            prices.add(point.price)
            if (nowMs - point.atMs <= 300_000L) {
                recent.add(point.price)
                if (!useShape || point.shape) bounce.add(point.price)
            }
        }
        return Read(prices, recent, high, volume, bounce)
    }

    private fun ratio8521(values: List<Double>): Double? {
        val tail = values.takeLast(8)
        if (tail.size < 4) return null
        val recent = tail.takeLast(3).average()
        val prior = tail.dropLast(3).average()
        return (recent / prior).takeIf { recent.isFinite() && prior.isFinite() && prior > 0.0 && it.isFinite() && it >= 0.0 }
    }

    private fun barVolume8521(bars: List<Candle>, nowMs: Long): Double? = bars
        .filter { it.periodVolumeUsd8521?.let { v -> v.isFinite() && v >= 0.0 } == true }
        .groupBy { CandleCoverage8284.tagOf8284(it)?.let { tag -> tag.source to tag.pool } ?: ("observed" to "") }
        .values.sortedByDescending { group -> group.maxOf { it.ts } }.firstNotNullOfOrNull { group ->
            val ordered = group.distinctBy { it.ts }.sortedBy { it.ts }.takeLast(8)
            if (nowMs - (ordered.last().ts + minute.intervalMs) !in 0L..FRESH_MS) null
            else {
                val afterGap = (1 until ordered.size).lastOrNull {
                    ordered[it].ts - ordered[it - 1].ts != minute.intervalMs
                } ?: 0
                ratio8521(ordered.drop(afterGap).map { it.periodVolumeUsd8521!! })
            }
        }

    /** Equal 15-second periods from executed trades; price-only marks carry no volume.
     * This does not require a completed minute or any higher-timeframe candle.
     */
    private fun tapeVolume8521(prints: List<TradeTape8100.Print8128>, nowMs: Long): Double? {
        // prepare8521 supplies chronological prints. Keep the original group encounter order so
        // equal newest source clocks retain the same priority, without one Pair/list per print.
        val bySource = HashMap<String, MutableMap<String, VolumePeriods9321>>()
        val sources = ArrayList<VolumePeriods9321>()
        for (print in prints) {
            if (print.priceOnly || !print.sol.isFinite() || print.sol <= 0.0) continue
            val pools = bySource.getOrPut(print.source) { HashMap() }
            val periods = pools.getOrPut(print.pool) { VolumePeriods9321().also { sources.add(it) } }
            periods.add9321(print.atMs, print.sol, nowMs)
        }
        for (periods in sources.sortedByDescending { it.newestPrintAtMs }) {
            val ratio = periods.ratio9321(nowMs)
            if (ratio != null) return ratio
        }
        return null
    }

    /** The result already used only eight closed periods. Retain those sums, not whole print lists.
     * This changes no price/bounce history or volume window. Each sum still adds its prints in
     * their original chronological/stable-tie order; finite overflow remains unknown, not capped.
     */
    private class VolumePeriods9321 {
        var newestPrintAtMs: Long = Long.MIN_VALUE
            private set
        private val starts = LongArray(8)
        private val sums = DoubleArray(8)
        private var first = 0
        private var size = 0

        fun add9321(atMs: Long, sol: Double, nowMs: Long) {
            // A valid open-period print still determines its source's priority, as before.
            newestPrintAtMs = maxOf(newestPrintAtMs, atMs)
            val start = atMs / PRINT_INTERVAL_MS * PRINT_INTERVAL_MS
            if (start + PRINT_INTERVAL_MS > nowMs) return
            if (size > 0) {
                val last = (first + size - 1) % 8
                if (starts[last] == start) {
                    sums[last] += sol
                    return
                }
            }
            val at = if (size < 8) {
                val next = (first + size) % 8
                size++
                next
            } else {
                val oldest = first
                first = (first + 1) % 8
                oldest
            }
            starts[at] = start
            sums[at] = 0.0 + sol
        }

        fun ratio9321(nowMs: Long): Double? {
            if (size == 0) return null
            val last = starts[(first + size - 1) % 8]
            if (nowMs - (last + PRINT_INTERVAL_MS) !in 0L..FRESH_MS) return null
            var afterGap = 0
            for (i in 1 until size) {
                if (starts[(first + i) % 8] - starts[(first + i - 1) % 8] != PRINT_INTERVAL_MS) afterGap = i
            }
            // Missing intervals remain missing; use the unchanged ratio arithmetic and guards.
            val values = ArrayList<Double>(size - afterGap)
            for (i in afterGap until size) values.add(sums[(first + i) % 8])
            return ratio8521(values)
        }
    }
}
