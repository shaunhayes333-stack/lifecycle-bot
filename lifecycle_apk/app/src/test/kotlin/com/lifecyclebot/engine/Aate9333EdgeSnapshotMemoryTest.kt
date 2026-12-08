package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.EdgeModel8537
import com.lifecyclebot.engine.truth.FrozenEdgeTarget9043
import com.lifecyclebot.engine.truth.FrozenFeatureVector9333
import com.lifecyclebot.engine.truth.Mind8746
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Pending vectors retain their original decision bits without retaining a dense zero-filled array. */
class Aate9333EdgeSnapshotMemoryTest {
    private val at = 1_800_000_000_000L
    private var restoreMind: (() -> Unit)? = null
    private fun raw(i: Int = 0) = EdgeModel8537.Raw(
        "SHITCOIN", "PUMP_PORTAL", 20_000.0 + i, 80_000.0, 12.0, 30.0, 0.8,
        10.0, 60.0, 3.0, 20.0, 60.0, 15.0, "IGNITION", 40.0 + i, 5.0,
        flags = i and 127, sustainedDemand = i % 2 == 0, marketReclaim = i % 3 == 0,
    )
    private fun snap(i: Int = 0, vector: DoubleArray = EdgeModel8537.vectorOf(raw(i))) = EdgeModel8537.Snap(
        raw(i), vector, 3.25, "GLOBAL", at + i, "edge9333_${i}pump", true, 900_000L,
        targetStopPct9043 = 15.0, targetRecipe9043 = FrozenEdgeTarget9043.RECIPE,
        targetStopBasis9043 = "LANE_POLICY",
    )
    private fun storage(s: EdgeModel8537.Snap): Any = s.javaClass.getDeclaredField("vector9333")
        .apply { isAccessible = true }.get(s)
    private fun bits(expected: DoubleArray, actual: DoubleArray) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) assertEquals("value $i", expected[i].toRawBits(), actual[i].toRawBits())
    }

    private fun drain() { repeat(2) { EdgeModel8537.ioForTest9329 {}.get(5, TimeUnit.SECONDS) } }
    private fun mindField(name: String) = Mind8746::class.java.getDeclaredField(name).apply { isAccessible = true }

    /** Preserve the real predictor, including a prior warm model and unrelated pending voters. */
    private fun isolateMind(): () -> Unit {
        val n = mindField("n").getLong(Mind8746); val weights = mindField("w").get(Mind8746)
        val restored = mindField("restored8749").get(Mind8746) as AtomicBoolean; val wasRestored = restored.get()
        @Suppress("UNCHECKED_CAST") val xtx = mindField("xtx").get(Mind8746) as Array<DoubleArray>
        val oldXtx = xtx.map { it.copyOf() }
        val arrays = listOf("xty", "agree", "disagree", "llm").associateWith { mindField(it).get(Mind8746) as DoubleArray }
        val oldArrays = arrays.mapValues { it.value.copyOf() }; val median = mindField("spreadMedian").getDouble(Mind8746)
        @Suppress("UNCHECKED_CAST") val frozen = mindField("frozen").get(Mind8746) as MutableMap<String, Any>
        @Suppress("UNCHECKED_CAST") val last = mindField("last").get(Mind8746) as MutableMap<String, Any>
        // Full map copies also preserve prior entries if a populated fixture reaches an eviction boundary.
        val oldFrozen = HashMap(frozen); val oldLast = HashMap(last)
        restored.set(true); mindField("n").setLong(Mind8746, 0L); mindField("w").set(Mind8746, null)
        listOf("factory9333pump|SHITCOIN|$at", "||$at", "||${at + 1L}").forEach { frozen.remove(it) }
        return {
            mindField("n").setLong(Mind8746, n); mindField("w").set(Mind8746, weights); restored.set(wasRestored)
            oldXtx.forEachIndexed { i, row -> row.copyInto(xtx[i]) }
            arrays.forEach { (name, array) -> oldArrays.getValue(name).copyInto(array) }
            mindField("spreadMedian").setDouble(Mind8746, median)
            frozen.clear(); frozen.putAll(oldFrozen); last.clear(); last.putAll(oldLast)
        }
    }

    @Before fun reset() {
        drain()
        restoreMind = isolateMind()
        EdgeModel8537.resetForTest8537()
    }
    @After fun cleanup() {
        try { drain() } finally {
            try { EdgeModel8537.resetForTest8537() } finally { restoreMind?.invoke(); restoreMind = null }
        }
    }

    /** Exercise the real global Edge update without submitting this storage fixture to unrelated live ledgers. */
    private fun learnerSnap(i: Int = 0, vector: DoubleArray) = EdgeModel8537.Snap(
        raw(i).copy(lane = ""), vector, 3.25, "GLOBAL", at + i, "", false, 0L,
        targetStopPct9043 = 15.0, targetRecipe9043 = FrozenEdgeTarget9043.RECIPE,
        targetStopBasis9043 = "LANE_POLICY",
    )

    private fun assertGlobalLearnedBias(value: Double) {
        val field = EdgeModel8537::class.java.getDeclaredField("global").apply { isAccessible = true }
        val model = field.get(EdgeModel8537)
        fun modelField(name: String) = model.javaClass.getDeclaredField(name).apply { isAccessible = true }
        assertEquals("the actual global learner must consume the label", 1L, modelField("count").getLong(model))
        val xtx = modelField("xtx").get(model) as DoubleArray
        val gain = modelField("gain").getDouble(model)
        assertEquals("the stored sufficient statistic must reflect the supplied bias", value * value, xtx[0] * gain, 1e-12)
    }

    @Test fun publicConstructorKeepsCallerArrayAndMutations() {
        val original = EdgeModel8537.vectorOf(raw())
        val s = snap(vector = original)
        assertSame(original, s.x)
        original[0] = -0.0
        assertEquals((-0.0).toRawBits(), s.x[0].toRawBits())
        s.x[1] = 7.125
        assertEquals(7.125, original[1], 0.0)
        assertSame(original, storage(s))
    }

    @Test fun compactStoragePreservesEveryBitAndClearsReusedScratch() {
        val original = DoubleArray(256)
        original[0] = 1.0
        original[3] = -0.0
        original[7] = Double.fromBits(0x7ff8000000000042L)
        original[15] = Double.POSITIVE_INFINITY
        original[23] = Double.NEGATIVE_INFINITY
        original[45] = Double.MIN_VALUE
        original[127] = -Double.MAX_VALUE
        val compact = FrozenFeatureVector9333.compactOrNull(original)!!
        val scratch = DoubleArray(original.size) { 99.0 }
        assertSame(scratch, compact.copyInto(scratch))
        bits(original, scratch)
        original.fill(10.0)
        bits(scratch, compact.materialize())
        assertNull(FrozenFeatureVector9333.compactOrNull(DoubleArray(8)))
        assertNull(FrozenFeatureVector9333.compactOrNull(DoubleArray(256) { 1.0 }))
    }

    @Test fun ownerSnapshotAndRestoreAreCompactWithoutChangingCheckpointFields() {
        val token = TokenState(mint = "factory9333pump", symbol = "MEM", source = "PUMP_PORTAL",
            lastLiquidityUsd = 20_000.0, lastMcap = 80_000.0)
        val produced = EdgeModel8537.snapshot(token, "SHITCOIN", 5.0, true, at)!!
        assertTrue(storage(produced) is FrozenFeatureVector9333)
        val encoded = EdgeModel8537.encodeSnap8571(produced)
        assertTrue("checkpoint must not expand pending features", storage(produced) is FrozenFeatureVector9333)
        val restored = EdgeModel8537.decodeSnap8571(encoded)!!
        assertTrue(storage(restored) is FrozenFeatureVector9333)
        assertEquals(encoded.toString(), EdgeModel8537.encodeSnap8571(restored).toString())
        bits(EdgeModel8537.vectorOf(produced.raw), restored.x)
        assertEquals(produced.pred.toRawBits(), restored.pred.toRawBits())
        assertEquals(produced.atMs, restored.atMs)
        assertEquals(produced.mint, restored.mint)
        assertEquals(produced.horizonMs, restored.horizonMs)
        assertEquals(produced.targetRecipe9043, restored.targetRecipe9043)
    }

    @Test fun firstPublicReadPublishesOneStableMutableArrayAcrossReaders() {
        val s = snap().compactBeforePublication9333()
        val expected = EdgeModel8537.vectorOf(s.raw)
        val ready = CountDownLatch(8)
        val start = CountDownLatch(1)
        val results = CopyOnWriteArrayList<DoubleArray>()
        val failures = CopyOnWriteArrayList<Throwable>()
        val workers = List(8) {
            Thread {
                ready.countDown()
                try { check(start.await(5, TimeUnit.SECONDS)); results += s.x }
                catch (failure: Throwable) { failures += failure }
            }.apply { start() }
        }
        try {
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            workers.forEach { it.join(5_000L); assertFalse(it.isAlive) }
            assertTrue(failures.toString(), failures.isEmpty())
            assertEquals(8, results.size)
            results.forEach { assertSame(results[0], it); bits(expected, it) }
            s.x[0] = -17.25
            assertEquals(-17.25, results[0][0], 0.0)
            assertSame(results[0], s.x)
        } finally {
            start.countDown()
            workers.forEach { it.join(5_000L) }
        }
    }

    @Test fun learningConsumesExactFrozenVectorWithoutExpandingThePendingOwner() {
        val original = EdgeModel8537.vectorOf(raw())
        original[0] = 2.75 // A supplied frozen vector must not be recomputed from raw.
        val s = learnerSnap(vector = original).compactBeforePublication9333()
        val scratch = DoubleArray(EdgeModel8537.DIM) { -99.0 }
        bits(original, s.trainingVector9333(scratch))
        assertSame(scratch, s.trainingVector9333(scratch))
        assertTrue(storage(s) is FrozenFeatureVector9333)
        EdgeModel8537.learn(s, 31.25, true)
        assertTrue("the learner must not retain a dense pending vector", storage(s) is FrozenFeatureVector9333)
        assertTrue(EdgeModel8537.statusLine().contains("learned=1"))
        assertGlobalLearnedBias(original[0])
        bits(original, s.x)
    }

    @Test fun denseAndWrongWidthInputsKeepTheirOriginalFallbackContract() {
        val dense = DoubleArray(EdgeModel8537.DIM) { it + 0.125 }
        val s = snap(vector = dense).compactBeforePublication9333()
        assertSame(dense, s.x)
        assertSame(dense, s.trainingVector9333(DoubleArray(EdgeModel8537.DIM)))
        val short = doubleArrayOf(7.0)
        val wrongWidth = learnerSnap(1, short)
        EdgeModel8537.learn(wrongWidth, 23.125, true)
        assertSame(short, wrongWidth.x)
        assertTrue(EdgeModel8537.statusLine().contains("learned=1"))
        assertGlobalLearnedBias(EdgeModel8537.vectorOf(wrongWidth.raw)[0])
    }
}
