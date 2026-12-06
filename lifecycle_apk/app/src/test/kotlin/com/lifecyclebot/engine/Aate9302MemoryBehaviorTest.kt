package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.truth.ShadowCohortBook8397
import com.lifecyclebot.engine.truth.ExploreShadow8347
import com.lifecyclebot.engine.truth.LearningEpoch8164
import com.lifecyclebot.engine.truth.ShadowPersist8355
import com.lifecyclebot.engine.truth.LabelWindowRead9302
import com.lifecyclebot.engine.cortex.CortexLabelFeed8291
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Regression risks of removing duplicate work: sparse real volume, invalid provenance,
 * new evidence at the same clock, bounded pure reads, cold-book revisions and concurrent readers. */
class Aate9302MemoryBehaviorTest {
    private fun candle(i: Int, synthetic: Boolean = false, price: Double = i + 1.0, vol: Double = i + 2.0) =
        Candle(i * 1_000L, price, 10_000.0, vol, vol, synthetic = synthetic)

    @Test fun boundedHistoryMatchesTheOriginalPriceAndIndependentVolumeWindows() {
        val cases = listOf(emptyList(), List(3) { candle(it) }, List(900) { candle(it) },
            List(900) { candle(it, synthetic = it > 40 || it % 2 == 0) },
            List(900) { candle(it, synthetic = it % 4 == 0,
                price = when (it % 11) { 0 -> Double.NaN; 1 -> 0.0; 2 -> Double.POSITIVE_INFINITY; else -> it + 1.0 },
                vol = when (it % 13) { 0 -> Double.NaN; 1 -> 0.0; 2 -> -1.0; else -> it + 2.0 }) })
        for (history in cases) {
            val old = history.toList().filter { it.priceUsd.isFinite() && it.priceUsd > 0.0 }
            val actual = SignalHistory9302.read(history, 16, 9)
            assertEquals(old.takeLast(16), actual.candles)
            assertEquals(old.filter { !it.synthetic }.map { it.vol }.filter { it.isFinite() && it > 0.0 }.takeLast(9), actual.volumes)
            assertEquals(history.takeLast(64), SignalHistory9302.tail(history, 64))
        }
    }

    @Test fun aDenseHistoryReadsOnlyTheConsumedTail() {
        val data = List(10_000) { candle(it) }
        var reads = 0
        val counted = object : AbstractList<Candle>() {
            override val size: Int get() = data.size
            override fun get(index: Int): Candle { reads++; return data[index] }
        }
        assertEquals(data.takeLast(16), SignalHistory9302.read(counted, 16, 9).candles)
        assertEquals(16, reads)
    }

    @Test fun scalarWindowScanMatchesBothOriginalDeadlineReadersAtEveryBoundary() {
        val horizons = longArrayOf(60_000L, 300_000L, 900_000L, 3_600_000L, 15_000L, 30_000L, 60_000L)
        val graces = longArrayOf(60_000L, 150_000L, 150_000L, 150_000L, 5_000L, 10_000L, 20_000L)
        val ages = (listOf(-1L, 0L, 60_000L) + horizons.indices.flatMap { i ->
            listOf(horizons[i] - 30_001L, horizons[i] - 30_000L, horizons[i] - 1L, horizons[i],
                horizons[i] + graces[i], horizons[i] + graces[i] + 1L)
        }).distinct()
        for (mask in 0 until (1 shl horizons.size)) for (first in listOf(false, true)) for (age in ages) {
            val open = LongArray(horizons.size) { if (mask and (1 shl it) != 0) -1L else horizons[it] }
            val read = LabelWindowRead9302(1_000_000L, age, first, 60_000L, 30_000L)
            open.indices.forEach { read.add(open[it], graces[it]) }
            assertEquals(CortexLabelFeed8291.windowEnd8418(1_000_000L, age, first, 60_000L, open, graces, 30_000L), read.windowEndMs)
            assertEquals(CortexLabelFeed8291.requiredObservationAt8521(1_000_000L, 1_000_000L + age, open, graces), read.requiredAfterMs)
        }
    }

    @Test fun shapeValidationRetainsInvalidPointsAndDuplicateTimesInItsRawTail() {
        val now = 100_000L
        val history = List(300) { candle(it).copy(ts = now - (299 - it) * 3_000L) }.toMutableList()
        for (newest in listOf(candle(1, price = Double.NaN).copy(ts = now),
            history[298].copy(priceUsd = 999.0), history.last())) {
            history[299] = newest
            assertEquals(LanePlaybook7907.shapeObs8084(history.toList(), now),
                LanePlaybook7907.shapeObs8084(SignalHistory9302.tail(history, 64), now))
        }
    }

    @Test fun framesReuseOnlyTheExactClockAndEvidenceAndStayBounded() {
        val frames = DecisionSnapshot9302<Int>(2)
        var revision = 1L
        var builds = 0
        fun read(id: String = "mint", at: Long = 100L) = frames.read(id, at, { revision }) { ++builds }
        assertEquals(1, read()); assertEquals(1, read())
        assertEquals(2, read(at = 101L))
        revision++
        assertEquals(3, read(at = 101L))
        read("second"); read("third")
        assertEquals(2, frames.size())
        assertEquals(6, read(at = 101L))
    }

    @Test fun aFrameSpanningAnEvidenceUpdateIsNotPublishedUnderTheNewRevision() {
        val frames = DecisionSnapshot9302<Int>()
        var revision = 1L
        var builds = 0
        assertEquals(1, frames.read("mint", 100L, { revision }) { builds++; revision++; builds })
        assertEquals(2, frames.read("mint", 100L, { revision }) { ++builds })
        assertEquals(2, frames.read("mint", 100L, { revision }) { ++builds })
    }

    @Test fun anUnreadableRevisionUsesTheOriginalReadWithoutCaching() {
        val frames = DecisionSnapshot9302<Int>()
        var builds = 0
        repeat(2) { assertEquals(it + 1, frames.read("mint", 100L, { error("history trim") }) { ++builds }) }
        assertEquals(0, frames.size())
    }

    @Test fun concurrentReadersBuildOneFrame() {
        val frames = DecisionSnapshot9302<Int>()
        val builds = AtomicInteger()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val results = List(8) { pool.submit<Int> { start.await(); frames.read("mint", 100L, { 1L }) { builds.incrementAndGet() } } }
            start.countDown()
            results.forEach { assertEquals(1, it.get(5, TimeUnit.SECONDS)) }
            assertEquals(1, builds.get())
        } finally { pool.shutdownNow() }
    }

    @Test fun scalarProofMemoKeepsBothCutoffsAndInvalidatesOnlyChangedCohorts() {
        val book = ShadowCohortBook8397(4, hotCapacity = 8)
        book.append(listOf("a", "b"), doubleArrayOf(100.0, 6.0, 8394.0, 1.0), "first")
        var builds = 0
        fun read(key: String, cutoff: Long = 0L): Int = book.project9302(key, cutoff, Int::class.javaObjectType) { rows ->
            builds++; rows.count { it[0] >= cutoff }
        }
        assertEquals(1, read("a")); assertEquals(0, read("a", 101L))
        assertEquals(1, read("a")); assertEquals(0, read("a", 101L))
        assertEquals(2, builds)
        book.append(listOf("b"), doubleArrayOf(200.0, 8.0, 8394.0, 1.0), "second")
        assertEquals(1, read("a")); assertEquals(2, builds)
        book.append(listOf("a"), doubleArrayOf(200.0, 8.0, 8394.0, 1.0), "third")
        assertEquals(2, read("a")); assertEquals(1, read("a", 101L))
        assertEquals(4, builds)
        book.append(listOf("a"), doubleArrayOf(300.0, 99.0, 8394.0, 1.0), "third")
        assertEquals(2, read("a")); assertEquals(4, builds)
        book.clear()
        assertEquals(0, read("a")); assertEquals(5, builds)
    }

    @Test fun anAppendDuringProjectionCannotPublishOldRows() {
        val book = ShadowCohortBook8397(4)
        book.append(listOf("a"), doubleArrayOf(100.0, 6.0, 8394.0, 1.0), "first")
        var builds = 0
        val value = book.project9302("a", 0L, Int::class.javaObjectType) { rows ->
            if (++builds == 1) book.append(listOf("a"), doubleArrayOf(200.0, 8.0, 8394.0, 1.0), "second")
            rows.size
        }
        assertEquals(2, value); assertEquals(2, builds)
        assertEquals(2, book.project9302("a", 0L, Int::class.javaObjectType) { error("should reuse current proof") })
    }

    @Test fun unrelatedWritesDuringProjectionDoNotRetryOrMakeTheReadUnavailable() {
        val book = ShadowCohortBook8397(4)
        book.append(listOf("a", "b"), doubleArrayOf(100.0, 6.0, 8394.0, 1.0), "first")
        var builds = 0
        val value = book.project9302("a", 0L, Int::class.javaObjectType) { rows ->
            builds++
            book.append(listOf("b"), doubleArrayOf(200.0 + builds, 8.0, 8394.0, 1.0), "unrelated-$builds")
            rows.size
        }
        assertEquals(1, value)
        assertEquals(1, builds)
        assertEquals(2, book["b"]!!.size)
        assertEquals(1, book.project9302("a", 0L, Int::class.javaObjectType) { error("unchanged rows stay current") })
    }

    @Test fun aClearDuringProjectionChangesTheSourceEvenWithoutAKeyRevision() {
        val book = ShadowCohortBook8397(4)
        var builds = 0
        val value = book.project9302("absent", 0L, Int::class.javaObjectType) {
            if (++builds == 1) book.clear()
            builds
        }
        assertEquals(2, value)
        assertEquals(2, builds)
    }

    @Test fun proofSummaryKeepsExactOriginalEligibilityAndRunnerReturns() {
        val start = maxOf(1_000L, LearningEpoch8164.epochMs8164() + 1_000L)
        val rows = List(300) { i -> doubleArrayOf((start + i * 2_000L).toDouble(),
            when (i % 8) { 0 -> 600.0; 1 -> 1_100.0; 2 -> 4_000.0; 3 -> -70.0; else -> 8.0 },
            if (i % 11 == 0) 8336.0 else 8394.0, (start + i * 1_000L).toDouble()) }
        for (cutoff in listOf(0L, start, start + 100_000L, start + 600_000L)) {
            val original = rows.filter { it[0] >= cutoff && ShadowPersist8355.proofEligible8394(it.getOrNull(2), it.getOrNull(3), cutoff) }.map { it[1] }
            val summary = ExploreShadow8347.bookProof9302(rows, cutoff)
            assertEquals(ExploreShadow8347.variantProof8347(original), summary.variant)
            assertEquals(ExploreShadow8347.cohortProof8351(original), summary.cohort)
            assertEquals(original.size, summary.count)
            assertEquals(original.sum(), summary.sum, 0.0)
            assertEquals(start, summary.ringStart)
            val metadata = ExploreShadow8347.bookMetadata9302(rows, cutoff)
            assertEquals(summary.count, metadata.count)
            assertEquals(summary.sum, metadata.sum, 0.0)
            assertEquals(summary.ringStart, metadata.ringStart)
        }
        val summary = ExploreShadow8347.bookProof9302(rows, start)
        assertTrue("large winners remain in the raw sum and profit factor", summary.sum > 100_000.0)
        for (shortRows in listOf(emptyList(), rows.take(1), rows.take(299))) {
            val expected = ExploreShadow8347.bookProof9302(shortRows, start)
            val metadata = ExploreShadow8347.bookMetadata9302(shortRows, start)
            assertEquals(expected.count, metadata.count)
            assertEquals(expected.sum, metadata.sum, 0.0)
            assertEquals(0L, metadata.ringStart)
        }
    }

    @Test fun anExternalEpochChangeCannotReuseAPriorProof() {
        val book = ShadowCohortBook8397(4)
        var builds = 0
        assertEquals(1, book.project9302("a", 0L, Int::class.javaObjectType, 10L) { ++builds })
        assertEquals(2, book.project9302("a", 0L, Int::class.javaObjectType, 11L) { ++builds })
        assertEquals(1, book.project9302("a", 0L, Int::class.javaObjectType, 10L) { ++builds })
    }

    @Test fun scalarCacheBoundCoversAllCutoffsAndItsInvalidationIndex() {
        val book = ShadowCohortBook8397(4)
        var builds = 0
        for (cutoff in 0L..8_192L) book.project9302("a", cutoff, Int::class.javaObjectType) { ++builds }
        assertTrue(book.stats8398(), book.stats8398().contains("retainedProofs9302=8192"))
        book.project9302("a", 0L, Int::class.javaObjectType) { ++builds }
        assertEquals(8_194, builds)
        book.append(listOf("a"), doubleArrayOf(100.0, 6.0, 8394.0, 1.0), "first")
        assertTrue(book.stats8398(), book.stats8398().contains("retainedProofs9302=0"))
    }

    @Test fun concurrentReadersDeriveOneCohortProof() {
        val book = ShadowCohortBook8397(4)
        book.append(listOf("a"), doubleArrayOf(100.0, 6.0, 8394.0, 1.0), "first")
        val builds = AtomicInteger()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val results = List(8) { pool.submit<Int> { start.await();
                book.project9302("a", 0L, Int::class.javaObjectType) { builds.incrementAndGet(); it.size }
            } }
            start.countDown()
            results.forEach { assertEquals(1, it.get(5, TimeUnit.SECONDS)) }
            assertEquals(1, builds.get())
        } finally { pool.shutdownNow() }
    }
}
