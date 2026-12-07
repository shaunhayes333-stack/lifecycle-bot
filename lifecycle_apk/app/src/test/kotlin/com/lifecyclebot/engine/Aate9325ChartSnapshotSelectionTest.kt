package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CandleCoverage8284 as Coverage
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521 as Charts
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521.Frame8521 as Frame
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class Aate9325ChartSnapshotSelectionTest {
    private val now = 1_728_000_000_000L

    private fun bar(at: Long, frame: Frame, price: Double = 10.0,
                    quality: Coverage.Quality8284 = Coverage.Quality8284.VALID_POOL_OHLCV,
                    source: String = "observed", pool: String = "venue-a"): Candle =
        Coverage.tag8284(Candle(at, price, 100.0, 90.0, 900.0, openUsd = price,
            highUsd = price + 1.0, lowUsd = price - 1.0,
            intervalMs8521 = frame.intervalMs, periodVolumeUsd8521 = 0.0), quality, source, pool)

    private fun history(ts: TokenState, frame: Frame) = when (frame) {
        Frame.M1 -> ts.history
        Frame.M5 -> ts.history5m
        Frame.M15 -> ts.history15m
        Frame.H1 -> ts.history1h
        Frame.H4 -> ts.history4h
    }

    /** Frozen selection expression before the allocation repair; compare complete candles and provenance. */
    private fun reference(rows: List<Candle>, frame: Frame, at: Long): List<Candle> {
        val bars = Charts.stamp8521(rows, frame, "observed8521")
            .filter { Charts.valid8521(it, frame, at) }
            .sortedByDescending { Coverage.qualityOf8284(it).rank }
            .distinctBy { it.ts }.sortedBy { it.ts }.takeLast(frame.capacity)
        val close = bars.lastOrNull()?.let { it.ts + frame.intervalMs } ?: return emptyList()
        return if (at - close in 0L..2L * frame.intervalMs) bars else emptyList()
    }

    @Test fun duplicateTimestampKeepsHighestQualityAndFirstEqualQualityWitness() {
        val ts = TokenState("snapshot-ties")
        val at = now - Frame.M5.intervalMs
        val lesser = bar(at, Frame.M5, 20.0, Coverage.Quality8284.TRADE_AGGREGATED)
        val first = bar(at, Frame.M5, 11.0, Coverage.Quality8284.TRADE_OHLCV, "first", "pool-a")
        val later = bar(at, Frame.M5, 12.0, Coverage.Quality8284.TRADE_OHLCV, "later", "pool-b")
        ts.history5m.addAll(listOf(lesser, first, later))
        val result = Charts.snapshot8521(ts, Frame.M5, now)
        assertEquals(1, result.size)
        assertSame(first, result.single())
        assertEquals("first", Coverage.tagOf8284(result.single())!!.source)
        assertEquals("pool-a", Coverage.tagOf8284(result.single())!!.pool)
    }

    @Test fun observedZeroVolumeAndMissingVolumeRemainDistinct() {
        val ts = TokenState("snapshot-volumes")
        val zero = bar(now - Frame.M5.intervalMs, Frame.M5)
        val absent = bar(now - 2 * Frame.M5.intervalMs, Frame.M5).copy(periodVolumeUsd8521 = null)
        Coverage.tag8284(absent, Coverage.Quality8284.TRADE_AGGREGATED, "missing", "pool-a")
        ts.history5m.addAll(listOf(zero, absent))
        val result = Charts.snapshot8521(ts, Frame.M5, now)
        assertEquals(listOf(absent, zero), result)
        assertNull(result.first().periodVolumeUsd8521)
        assertEquals(0.0, result.last().periodVolumeUsd8521!!, 0.0)
    }

    @Test fun onlyNewestCapacityOfDistinctClosedBarsIsReturned() {
        val ts = TokenState("snapshot-capacity")
        val rows = (1..Frame.M5.capacity + 20).map { bar(now - it * Frame.M5.intervalMs, Frame.M5) }
        ts.history5m.addAll((rows + rows.reversed()).shuffled(Random(9325)))
        val before = ts.history5m.toList()
        val result = Charts.snapshot8521(ts, Frame.M5, now)
        assertEquals(Frame.M5.capacity, result.size)
        assertEquals(rows.take(Frame.M5.capacity).reversed(), result)
        assertEquals("selection must not mutate the shared input queue", before, ts.history5m.toList())
        ts.history5m.clear()
        assertEquals(Frame.M5.capacity, result.size)
    }

    @Test fun invalidFutureOpenWrongFrameAndSyntheticRowsCannotDisplaceCurrentEvidence() {
        val ts = TokenState("snapshot-invalid")
        val good = bar(now - Frame.H1.intervalMs, Frame.H1)
        ts.history1h.addAll(listOf(good, good.copy(ts = now), good.copy(ts = now + Frame.H1.intervalMs),
            good.copy(synthetic = true), good.copy(priceUsd = Double.NaN), good.copy(lowUsd = 100.0),
            good.copy(intervalMs8521 = Frame.H4.intervalMs), good.copy(ts = 0L)))
        assertEquals(listOf(good), Charts.snapshot8521(ts, Frame.H1, now))
        ts.history1h.clear()
        ts.history1h.addLast(good)
        assertTrue(Charts.snapshot8521(ts, Frame.H1, now + 3 * Frame.H1.intervalMs).isEmpty())
    }

    @Test fun compatibleMinuteStoreRemainsAvailableToAnActiveHigherTimeframe() {
        val ts = TokenState("snapshot-compatible-9325")
        ts.candleTimeframeMinutes = 240
        val minute = bar(now - Frame.M1.intervalMs, Frame.M1)
        val unrelated = bar(now - Frame.M1.intervalMs, Frame.M1, 90.0)
        ts.history.addLast(unrelated)
        Charts.install8521(ts, Frame.M1, listOf(minute), now, "provider", "venue-a", true)
        assertEquals(listOf(minute), Charts.snapshot8521(ts, Frame.M1, now))
        assertEquals(listOf(unrelated), ts.history.toList())
    }

    @Test fun primaryMinuteWitnessWinsEqualQualityTieAgainstCompatibleStore() {
        val ts = TokenState("snapshot-compatible-tie-9325")
        ts.candleTimeframeMinutes = 240
        val stored = bar(now - Frame.M1.intervalMs, Frame.M1, 20.0)
        Charts.install8521(ts, Frame.M1, listOf(stored), now, "stored", "venue-a", true)
        ts.candleTimeframeMinutes = 1
        val primary = bar(now - Frame.M1.intervalMs, Frame.M1, 10.0)
        ts.history.addLast(primary)
        assertSame(primary, Charts.snapshot8521(ts, Frame.M1, now).single())
    }

    @Test fun seededWholeSnapshotParityCoversEveryTimeframeQualityAndDuplicateOrder() {
        val random = Random(9325)
        val qualities = Coverage.Quality8284.values()
        for (frame in Frame.values()) repeat(80) { sample ->
            val ts = TokenState("snapshot-parity-${frame.name}-$sample")
            val rows = MutableList(random.nextInt(0, frame.capacity * 2 + 1)) {
                val steps = random.nextInt(-1, frame.capacity * 2 + 2)
                val price = random.nextDouble(2.0, 30.0)
                bar(now - steps * frame.intervalMs, frame, price, qualities[random.nextInt(qualities.size)],
                    "source-${random.nextInt(3)}", "pool-${random.nextInt(2)}")
            }
            if (rows.isNotEmpty()) rows += rows.take(random.nextInt(rows.size + 1))
            if (sample % 4 == 0) rows += bar(now - frame.intervalMs, frame)
            rows.shuffle(random)
            history(ts, frame).addAll(rows)
            val expected = reference(rows, frame, now)
            val actual = Charts.snapshot8521(ts, frame, now)
            assertEquals("${frame.name}/$sample values", expected, actual)
            assertEquals("${frame.name}/$sample provenance", expected.map(Coverage::tagOf8284), actual.map(Coverage::tagOf8284))
        }
    }
}
