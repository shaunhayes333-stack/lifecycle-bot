package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class Aate9322LatestBuyPromotionTest {
    private class Fixture {
        val revision = AtomicLong(1L)
        var now = 100L
        var rows: Map<String, Int?> = emptyMap()
        var duringCompute: (() -> Unit)? = null
        val cache = LatestBuySnapshot9306<Int?>(revision::get, { 2.0 }, { _, _ ->
            val answer = LatestBuySnapshot9306.Computed(revision.get(), rows)
            duringCompute?.invoke()
            answer
        }, { now })
        fun promote(mint: String, value: Int?, at: Long = revision.get()) =
            cache.promote(mint, value, at, cache.generation())
    }

    @Test fun fourThousandDistinctBuysAreImmediatelyVisibleInTheirOriginalOrder() {
        val f = Fixture()
        repeat(4_096) { i ->
            f.promote("mint-$i", i)
            assertEquals(i + 1, f.cache.cached().byMint.size)
            assertEquals(i, f.cache.cached().byMint["mint-$i"])
            assertNull(f.cache.cached().key)
        }
        val result = f.cache.cached().byMint
        assertEquals(List(4_096) { "mint-$it" }, result.keys.toList())
        assertEquals(List(4_096) { it }, result.values.toList())
    }

    @Test fun replacementsNullValuesAndMissingKeysKeepOrdinaryMapSemantics() {
        val f = Fixture()
        val expected = linkedMapOf<String, Int?>()
        repeat(320) { i ->
            val key = "mint-${i % 37}"
            val value = if (i % 11 == 0) null else i
            expected[key] = value
            f.promote(key, value)
        }
        val result = f.cache.cached().byMint
        assertEquals(expected, result)
        assertEquals(result, expected)
        assertEquals(expected.hashCode(), result.hashCode())
        assertEquals(expected.keys.toList(), result.keys.toList())
        assertEquals(expected.values.toList(), result.values.toList())
        assertFalse(result.containsKey("missing"))
        assertNull(result["missing"])
        val nullKey = expected.entries.first { it.value == null }.key
        assertTrue(result.containsKey(nullKey))
        assertNull(result[nullKey])
    }

    @Test fun capturedLazyFramesRemainUnchangedAcrossManyCompactionsAndReplacements() {
        val f = Fixture()
        val captured = ArrayList<Pair<Map<String, Int?>, Map<String, Int?>>>()
        val expected = linkedMapOf<String, Int?>()
        repeat(640) { i ->
            val key = "mint-${i % 127}"
            expected[key] = i
            f.promote(key, i)
            if (i in listOf(0, 62, 63, 64, 126, 127, 128, 255, 511)) {
                // Leave the captured production map uniterated until subsequent compactions finish.
                captured += f.cache.cached().byMint to LinkedHashMap(expected)
            }
        }
        for ((map, copy) in captured) {
            assertEquals(copy, map)
            assertEquals(copy.keys.toList(), map.keys.toList())
            for ((key, value) in copy) assertEquals(value, map[key])
        }
        assertEquals(expected, f.cache.cached().byMint)
    }

    @Test fun theFirstPromotionDetachesAnExternallyOwnedComputedMap() {
        val f = Fixture()
        val external = linkedMapOf<String, Int?>("old" to 1, "nullable" to null)
        f.rows = external
        f.cache.read(100)
        f.promote("new", 2)
        val promoted = f.cache.cached().byMint
        external["old"] = 999
        external.remove("nullable")
        external["foreign"] = 88
        assertEquals(linkedMapOf("old" to 1, "nullable" to null, "new" to 2), promoted)
        repeat(128) { f.promote("added-$it", it) }
        assertEquals(listOf("old", "nullable", "new"), promoted.keys.toList())
        assertEquals(1, f.cache.cached().byMint["old"])
        assertTrue(f.cache.cached().byMint.containsKey("nullable"))
        assertFalse(f.cache.cached().byMint.containsKey("foreign"))
    }

    @Test fun concurrentSameRevisionPromotionsDoNotLoseAnyMint() {
        val f = Fixture()
        f.promote("seed", -1)
        val old = f.cache.cached().byMint
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val futures = List(8) { worker -> pool.submit {
                check(start.await(5, TimeUnit.SECONDS))
                repeat(128) { i -> f.promote("$worker:$i", worker * 128 + i) }
            } }
            start.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            val result = f.cache.cached().byMint
            assertEquals(1_025, result.size)
            repeat(8) { worker -> repeat(128) { i -> assertEquals(worker * 128 + i, result["$worker:$i"]) } }
            assertEquals(mapOf("seed" to -1), old)
            assertEquals("seed", result.keys.first())
        } finally { start.countDown(); pool.shutdownNow() }
    }

    @Test fun anOlderConcurrentReadCannotOverwriteAnImmediatePromotion() {
        val f = Fixture()
        f.rows = linkedMapOf("old" to 1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        f.duringCompute = { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val reading = pool.submit<Map<String, Int?>> { f.cache.read(100) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            f.promote("new", 2)
            val published = f.cache.cached()
            release.countDown()
            assertEquals(mapOf("old" to 1), reading.get(5, TimeUnit.SECONDS))
            assertSame(published, f.cache.cached())
            assertEquals(mapOf("new" to 2), f.cache.cached().byMint)
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun staleRevisionsAndInvalidationRetainTheNewestValuesAndResetStillFencesThem() {
        val f = Fixture()
        repeat(130) { f.promote("mint-$it", it, 10L) }
        val before = f.cache.cached()
        f.promote("mint-0", 999, 9L)
        assertEquals(before.byMint, f.cache.cached().byMint)
        assertEquals(0L, f.cache.cached().atMs)
        f.cache.invalidate()
        assertNull(f.cache.cached().key)
        assertEquals(130, f.cache.cached().byMint.size)
        val oldGeneration = f.cache.generation()
        f.cache.clear()
        f.cache.promote("delayed", 500, 11L, oldGeneration)
        assertTrue(f.cache.cached().byMint.isEmpty())
        f.promote("fresh", 1, 1L)
        assertEquals(mapOf("fresh" to 1), f.cache.cached().byMint)
        assertEquals(130, before.byMint.size)
        assertEquals(0, before.byMint["mint-0"])
    }

    @Test fun aValidatedReadReplacesPromotionsWithoutChangingCapturedFrames() {
        val f = Fixture()
        repeat(90) { f.promote("mint-$it", it) }
        val promoted = f.cache.cached().byMint
        f.rows = linkedMapOf("canonical" to 777)
        f.revision.incrementAndGet()
        val canonical = f.cache.read(500)
        assertEquals(mapOf("canonical" to 777), canonical)
        assertSame(canonical, f.cache.read(500))
        assertEquals(90, promoted.size)
        f.promote("following", 778)
        assertEquals(listOf("canonical", "following"), f.cache.cached().byMint.keys.toList())
        assertEquals(mapOf("canonical" to 777), canonical)
        assertEquals(List(90) { "mint-$it" }, promoted.keys.toList())
    }

    @Test fun concurrentFirstIterationOfCapturedFramesHasStableValuesAndOrder() {
        val f = Fixture()
        repeat(192) { f.promote("mint-$it", it) }
        val captured = f.cache.cached().byMint
        val expected = List(192) { "mint-$it" to it }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val readers = List(8) { pool.submit<List<Pair<String, Int?>>> {
                check(start.await(5, TimeUnit.SECONDS))
                captured.entries.map { it.key to it.value }
            } }
            start.countDown()
            repeat(192) { f.promote("mint-$it", -it) }
            readers.forEach { assertEquals(expected, it.get(5, TimeUnit.SECONDS)) }
            assertEquals(expected, captured.entries.map { it.key to it.value })
        } finally { start.countDown(); pool.shutdownNow() }
    }
}
