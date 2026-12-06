package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.market.LaunchBuyerTotals9311
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

/** Equal-evidence regressions: less temporary memory must not change any stage/tape input. */
class Aate9311RuntimeAllocationTest {
    private val now = 1_800_000L
    private val window = 300_000L

    private fun bar(at: Long, price: Double, synthetic: Boolean = false, high: Double = price) =
        Candle(at, price, 50_000.0, 100.0, 1_000.0, highUsd = high, synthetic = synthetic)

    private fun checkStage(history: List<Candle>) {
        val retainedBefore = history.toList()
        val legacy = history.filter { it.priceUsd.isFinite() && it.priceUsd > 0.0 }
        val actual = StageHistory9311.read(history, now, window)
        assertEquals(legacy.size, actual.validCount)
        assertEquals(legacy.count { !it.synthetic && now - it.ts in 0L..window }, actual.recentRealCount)
        val expectedTail = legacy.takeLast(24)
        assertEquals(expectedTail.size, actual.trailing.size)
        expectedTail.indices.forEach { assertSame(expectedTail[it], actual.trailing[it]) }
        assertEquals("The source history is retained", retainedBefore, history)
        assertTrue(actual.trailing.size <= 24)
    }

    @Test fun stageWindowRetainsExactInputsAcrossSparseAndInvalidPriceHistories() {
        for (size in listOf(0, 1, 4, 5, 23, 24, 25, 300, 2_000)) {
            val history = List(size) { i ->
                val price = when (i % 17) { 0 -> Double.NaN; 1 -> 0.0; 2 -> -1.0; 3 -> Double.POSITIVE_INFINITY; else -> i + 1.0 }
                bar(now - i * 2_000L, price, synthetic = i % 3 == 0, high = if (i % 7 == 0) 10_000.0 else price)
            }
            checkStage(history)
        }
    }

    @Test fun realPrintCountIsNotTruncatedToTheTrailingPriceWindow() {
        val history = MutableList(90) { bar(now - 1_000L, 1.0 + it) }
        repeat(40) { history.add(bar(now - 500L, 100.0 + it, synthetic = true)) }
        val read = StageHistory9311.read(history, now, window)
        assertEquals(130, read.validCount)
        assertEquals(90, read.recentRealCount)
        assertEquals(24, read.trailing.size)
        assertTrue(read.trailing.all { it.synthetic })
        checkStage(history)
    }

    @Test fun outOfOrderOldAndFutureRowsCannotHideRealWindowEvidence() {
        val history = mutableListOf(bar(now - window, 1.0), bar(now, 2.0), bar(now + 1L, 3.0))
        repeat(200) { history.add(bar(now - window - 1L, 10.0 + it)) }
        history.add(bar(now - 1L, 8.0))
        assertEquals(3, StageHistory9311.read(history, now, window).recentRealCount)
        checkStage(history)
    }

    @Test fun newestBarAndCorroboratingWicksKeepTheOriginalInsertionOrder() {
        val history = MutableList(50) { bar(now - it * 1_000L, it + 1.0) }
        history[26] = bar(now - 900_000L, 3.0, high = 10_000.0)
        history[49] = bar(now - 950_000L, 2.0, high = 20_000.0)
        val read = StageHistory9311.read(history, now, window)
        assertSame(history[26], read.trailing.first())
        assertSame(history[49], read.trailing.last())
        checkStage(history)
    }

    @Test fun eachStageReadSeesNewEvidenceWithoutAClockBucketOrCache() {
        val history = MutableList(80) { bar(now - 1_000L, it + 1.0) }
        val before = StageHistory9311.read(history, now, window)
        val latest = bar(now, 5_688.0)
        history.add(latest)
        val after = StageHistory9311.read(history, now, window)
        assertEquals(80, before.validCount)
        assertEquals(81, after.validCount)
        assertSame(latest, after.trailing.last())
        assertEquals(80.0, before.trailing.last().priceUsd, 0.0)
        checkStage(history)
    }

    @Test fun randomizedStageInputsMatchTheWholeHistoryReference() {
        val random = Random(9311L)
        repeat(1_000) {
            val history = List(random.nextInt(1_201)) {
                val price = when (random.nextInt(16)) {
                    0 -> Double.NaN; 1 -> Double.POSITIVE_INFINITY; 2 -> -0.0; 3 -> -1.0
                    else -> random.nextDouble() * 1_000.0 + 0.00001
                }
                bar(now + random.nextInt(1_200_001) - 900_000L, price, random.nextBoolean(), random.nextDouble() * 10_000.0)
            }
            checkStage(history)
        }
    }

    private fun checkBuyers(amounts: Collection<Double>) {
        val oldSorted = amounts.sortedDescending()
        val actual = LaunchBuyerTotals9311.read(amounts)
        assertEquals((oldSorted.firstOrNull() ?: 0.0).toBits(), actual.largest.toBits())
        assertEquals(oldSorted.take(3).sum().toBits(), actual.topThree.toBits())
    }

    @Test fun topThreeRetainsDuplicatesAndExactAdditionOrder() {
        for (values in listOf(emptyList(), listOf(4.0), listOf(4.0, 4.0), listOf(4.0, 4.0, 4.0, 3.0),
            listOf(1e16, 1.0, 1.0, 0.1), List(400) { 1.0 })) checkBuyers(values)
    }

    @Test fun topThreeDoesNotInventNewNormalizationForNonfiniteValues() {
        for (values in listOf(listOf(Double.NaN, 1.0, 2.0), listOf(Double.POSITIVE_INFINITY, 2.0, 3.0),
            listOf(Double.NEGATIVE_INFINITY), listOf(-0.0), listOf(-0.0, 0.0, -1.0),
            listOf(Double.MAX_VALUE, Double.MAX_VALUE, 1.0))) checkBuyers(values)
    }

    @Test fun walletOrderCannotChangeLargestOrTopThree() {
        val random = Random(7921L)
        repeat(1_000) {
            val values = MutableList(random.nextInt(401)) { random.nextInt(10_000) / 100.0 }
            checkBuyers(values)
            java.util.Collections.shuffle(values, random)
            checkBuyers(values)
        }
    }

    @Test fun productionOwnersUseBoundedReadersAndWholeHistoryCounts() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine")
        val stage = File(source, "TokenMetricStageRouter.kt").readText()
        assertTrue(stage.contains("StageHistory9311.read(ts.history, now, FlatChart8027.FLAT_WINDOW_MS)"))
        assertTrue(stage.contains("history9311.validCount < 5"))
        assertTrue(stage.contains("chartStage8473(history9311.recentRealCount"))
        assertTrue(stage.contains("history9311.recentRealCount >= CHART_MIN_PRINTS_8473"))
        val tape = File(source, "market/LaunchTape7921.kt").readText()
        assertTrue(tape.contains("LaunchBuyerTotals9311.read(r.buyerSol.values)"))
        assertTrue(tape.contains("ranked.largest / total * 100.0"))
        assertTrue(tape.contains("ranked.topThree / total * 100.0"))
    }
}
