package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.ExpertTraderKnowledge7813.Feature
import com.lifecyclebot.engine.ExpertTraderKnowledge7813.Snapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class Aate9333ExpertSnapshotMemoryTest {
    private val core = ExpertTraderKnowledge7813

    private fun compact(values: Map<Feature, Double>): Map<Feature, Double> =
        ExpertSnapshotValues9333.Builder().also { b -> values.forEach { (k, v) -> b[k] = v } }.freeze()

    private fun snapshot(values: Map<Feature, Double>, lane: String = "MOONSHOT") =
        Snapshot("memory9333-full-mint", lane, "PAPER", "CONTROL", "CHOP", 72, 0.5, values, System.currentTimeMillis())

    private fun prior(s: Snapshot): ExpertTraderKnowledge7813.Prior =
        core.javaClass.getDeclaredMethod("priorFor", Snapshot::class.java).apply { isAccessible = true }
            .invoke(core, s) as ExpertTraderKnowledge7813.Prior

    private fun shape(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().toList().sorted().associateWith { shape(value.get(it)) }
        is JSONArray -> (0 until value.length()).map { shape(value.get(it)) }
        else -> value
    }

    /** These tests neither register another bus subscriber nor leave a learned book/counter behind. */
    private fun isolated(block: () -> Unit) {
        val maps = listOf("stats", "forwardStats8527", "legacyMixed8527", "pending", "byPosition").map { name ->
            @Suppress("UNCHECKED_CAST")
            val target = core.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(core) as MutableMap<Any, Any>
            Triple(target, LinkedHashMap(target), name)
        }
        @Suppress("UNCHECKED_CAST")
        val settled = core.javaClass.getDeclaredField("settled").apply { isAccessible = true }.get(core) as MutableSet<Any>
        val settledBefore = settled.toSet()
        val counters = listOf("captures", "binds", "terminalGrades", "forwardGrades").map { name ->
            val value = core.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(core) as AtomicLong
            value to value.get()
        }
        val subscribed = core.javaClass.getDeclaredField("subscribed").apply { isAccessible = true }.get(core) as AtomicBoolean
        val subscribedBefore = subscribed.getAndSet(true)
        try {
            core.reset()
            block()
        } finally {
            for ((target, before, _) in maps) { target.clear(); target.putAll(before) }
            settled.clear(); settled.addAll(settledBefore)
            counters.forEach { (counter, before) -> counter.set(before) }
            subscribed.set(subscribedBefore)
        }
    }

    @Test fun liveFrozenSnapshotUsesPrimitiveStorageAndKeepsFeatureInsertionOrder() {
        val ts = TokenState("memory9333-live-token", source = "CONTROL").apply {
            lastLiquidityUsd = 10_000.0; lastMcap = 25_000.0; lastBuyPressurePct = 62.5; topHolderPct = 12.0
        }
        val s = core.freezeForLabel(ts, "MOONSHOT", 73, 1_234L)
        assertTrue(s.values is ExpertSnapshotValues9333)
        assertEquals(16, s.values.size)
        assertEquals(listOf(Feature.DISTRIBUTION, Feature.EXHAUSTION, Feature.CHASE_RISK, Feature.REGIME_FIT), s.values.keys.toList().takeLast(4))
        assertEquals(1_234L, s.atMs)
        assertEquals("memory9333-live-token", s.mint)
        assertEquals(73, s.score)
        assertEquals(0.5, s.values[Feature.BUY_PRESSURE]!!, 0.0)
    }

    @Test fun replacingAFeatureKeepsItsPositionAndSealingRejectsFurtherWrites() {
        val builder = ExpertSnapshotValues9333.Builder()
        builder[Feature.EXHAUSTION] = -1.0; builder[Feature.IGNITION] = 0.5; builder[Feature.EXHAUSTION] = -0.75
        val result = builder.freeze()
        assertEquals(listOf(Feature.EXHAUSTION, Feature.IGNITION), result.keys.toList())
        assertEquals(-0.75, result[Feature.EXHAUSTION]!!, 0.0)
        try { builder[Feature.IGNITION] = 1.0; fail("A published snapshot must be immutable") } catch (_: IllegalStateException) {}
        try { builder.freeze(); fail("Array ownership can transfer only once") } catch (_: IllegalStateException) {}
        assertEquals(0.5, result[Feature.IGNITION]!!, 0.0)
    }

    @Test fun genericMapViewsEqualityAndRawDoubleBitsArePreserved() {
        val nan = java.lang.Double.longBitsToDouble(0x7ff8000000000015L)
        val expected = linkedMapOf(Feature.REGIME_FIT to -0.0, Feature.RECLAIM to nan,
            Feature.EXITABILITY to Double.POSITIVE_INFINITY, Feature.EXHAUSTION to Double.NEGATIVE_INFINITY,
            Feature.IGNITION to Double.MIN_VALUE, Feature.BUY_PRESSURE to 0.0)
        val actual = compact(expected)
        assertEquals(expected, actual); assertEquals(actual, expected); assertEquals(expected.hashCode(), actual.hashCode())
        assertEquals(expected.keys.toList(), actual.keys.toList())
        assertEquals(expected.entries.toList(), actual.entries.toList())
        assertEquals(expected.values.toList(), actual.values.toList())
        expected.forEach { (k, v) -> assertEquals(java.lang.Double.doubleToRawLongBits(v), java.lang.Double.doubleToRawLongBits(actual[k]!!)) }
        assertFalse(actual.containsKey(Feature.ROUTE_QUALITY)); assertNull(actual[Feature.ROUTE_QUALITY])
        assertEquals(expected.toString(), actual.toString())
    }

    @Test fun emptyAndPartialSnapshotsKeepTheirMapContract() {
        assertTrue(ExpertSnapshotValues9333.Builder().freeze().isEmpty())
        val values = compact(linkedMapOf(Feature.IGNITION to 0.75))
        assertEquals(1, values.size)
        val iterator = values.entries.iterator()
        assertTrue(iterator.hasNext()); assertEquals(Feature.IGNITION, iterator.next().key); assertFalse(iterator.hasNext())
        try { iterator.next(); fail("Exhausted iterator must reject") } catch (_: NoSuchElementException) {}
        assertEquals(ExpertTraderKnowledge7813.Prior.NEUTRAL, prior(snapshot(emptyMap())))
    }

    @Test fun mutableInputAndTokenChangesCannotRewriteFrozenValues() {
        val original = linkedMapOf(Feature.IGNITION to 0.75, Feature.BUY_PRESSURE to -0.5)
        val frozen = compact(original)
        original[Feature.IGNITION] = -1.0; original.clear()
        assertEquals(0.75, frozen[Feature.IGNITION]!!, 0.0)
        val ts = TokenState("memory9333-later-token").apply { lastBuyPressurePct = 65.0 }
        val a = core.freezeForLabel(ts, "CORE", 61, 1L)
        ts.lastBuyPressurePct = 10.0
        val b = core.freezeForLabel(ts, "CORE", 61, 2L)
        assertEquals(0.6, a.values[Feature.BUY_PRESSURE]!!, 0.0)
        assertEquals(-1.0, b.values[Feature.BUY_PRESSURE]!!, 0.0)
    }

    @Test fun publishedMapAndEntriesRejectMutation() {
        val values = compact(linkedMapOf(Feature.IGNITION to 0.75))
        @Suppress("UNCHECKED_CAST", "PLATFORM_CLASS_MAPPED_TO_KOTLIN")
        val javaMap = values as java.util.Map<Feature, Double>
        try { javaMap.put(Feature.IGNITION, -1.0); fail("Map must be immutable") } catch (_: UnsupportedOperationException) {}
        @Suppress("UNCHECKED_CAST")
        val entry = values.entries.first() as MutableMap.MutableEntry<Feature, Double>
        try { entry.setValue(-1.0); fail("Entry must be immutable") } catch (_: UnsupportedOperationException) {}
        assertEquals(0.75, values[Feature.IGNITION]!!, 0.0)
    }

    @Test fun jsonRestoreUsesPrimitiveValuesAndKeepsTheDecoderKeyOrder() {
        val features = JSONObject().put("REGIME_FIT", -0.0).put("IGNITION", 0.75)
            .put("UNKNOWN_FUTURE_FEATURE", 9.0).put("DISTRIBUTION", -0.5)
        val encoded = JSONObject().put("mint", "memory9333-restored").put("lane", "CORE").put("mode", "PAPER")
            .put("source", "CONTROL").put("regime", "CHOP").put("score", 67).put("confidence", 0.4).put("at", 123L).put("v", features)
        val expected = linkedMapOf<Feature, Double>()
        val keys = features.keys()
        while (keys.hasNext()) { val key = keys.next(); if (key != "UNKNOWN_FUTURE_FEATURE") expected[Feature.valueOf(key)] = features.optDouble(key, 0.0) }
        val restored = requireNotNull(core.snapshotFromJson(encoded))
        assertTrue(restored.values is ExpertSnapshotValues9333)
        assertEquals(expected.keys.toList(), restored.values.keys.toList())
        assertEquals(expected, restored.values); assertEquals(123L, restored.atMs); assertEquals("CORE", restored.lane)
        assertEquals(0.4, restored.confidence, 0.0)
    }

    @Test fun serializationMatchesOrdinaryMapsIncludingOmittedNonfiniteValues() {
        val ordinary = snapshot(linkedMapOf(Feature.EXHAUSTION to -0.0, Feature.IGNITION to 0.7,
            Feature.RECLAIM to Double.NaN, Feature.EXITABILITY to Double.POSITIVE_INFINITY))
        val packed = ordinary.copy(values = compact(ordinary.values))
        assertEquals(core.snapshotJson(ordinary).toString(), core.snapshotJson(packed).toString())
        val decoded = requireNotNull(core.snapshotFromJson(core.snapshotJson(packed)))
        assertEquals(listOf(Feature.EXHAUSTION, Feature.IGNITION).toSet(), decoded.values.keys)
        assertEquals(java.lang.Double.doubleToRawLongBits(-0.0), java.lang.Double.doubleToRawLongBits(decoded.values[Feature.EXHAUSTION]!!))
        assertNull(core.snapshotFromJson(JSONObject().put("lane", "CORE")))
        assertNull(core.snapshotFromJson(JSONObject().put("mint", "memory9333-missing-lane")))
    }

    @Test fun ordinaryAndCompactMapsHaveIdenticalPriorsBeforeAndAfterLearning() = isolated {
        val values = linkedMapOf(Feature.EXHAUSTION to -0.55, Feature.IGNITION to 1.0, Feature.BUY_PRESSURE to 0.119999999999,
            Feature.RECLAIM to Double.NaN, Feature.CONTINUATION to 0.12, Feature.REGIME_FIT to -0.25, Feature.RELATIVE_STRENGTH to 0.7)
        for (lane in listOf("CORE", "MOONSHOT", "EXPRESS", "PROJECT_SNIPER", "DIP_HUNTER", "QUALITY", "TREASURY", "CYCLIC")) {
            val ordinary = snapshot(values, lane)
            val packed = ordinary.copy(values = compact(values))
            assertEquals(prior(ordinary), prior(packed))
            repeat(16) { core.recordFrozenForward(packed, if (it % 3 == 0) -25.0 else 125.0, it % 2 == 0) }
            assertEquals(prior(ordinary), prior(packed))
            assertEquals(prior(ordinary.copy(mode = "LIVE")), prior(packed.copy(mode = "LIVE")))
        }
    }

    @Test fun completedForwardGradesKeepExactStatisticsAndAdmittedRefusedSemantics() = isolated {
        val s = snapshot(linkedMapOf(Feature.BUY_PRESSURE to -0.75, Feature.IGNITION to 0.8,
            Feature.RECLAIM to 0.119999999, Feature.CONTINUATION to 0.12))
        val returns = doubleArrayOf(-200.0, -12.25, 0.0, 25.0, 250.0, Double.NaN)
        returns.forEachIndexed { i, ret -> core.recordFrozenForward(s, ret, i % 2 == 0) }
        val expected = JSONObject(core.exportState())
        core.reset()
        returns.forEachIndexed { i, ret -> core.recordFrozenForward(s.copy(values = compact(s.values)), ret, i % 2 == 0) }
        assertEquals(shape(expected), shape(JSONObject(core.exportState())))
        assertTrue(core.statusLine().contains("forward=5"))
    }

    @Test fun pendingAndPositionSnapshotsSurviveTheActualExportImportOwner() = isolated {
        val s = snapshot(linkedMapOf(Feature.IGNITION to 0.8, Feature.BUY_PRESSURE to -0.4))
        val root = JSONObject().put("version", 8527).put("pending", JSONArray().put(core.snapshotJson(s)))
            .put("bound", JSONObject().put("memory9333-position", core.snapshotJson(s)))
        core.importState(root.toString())
        val exported = JSONObject(core.exportState())
        assertEquals(1, exported.getJSONArray("pending").length())
        assertEquals(s.mint, exported.getJSONObject("bound").getJSONObject("memory9333-position").getString("mint"))
        for (name in listOf("pending", "byPosition")) {
            @Suppress("UNCHECKED_CAST")
            val book = core.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(core) as Map<String, Snapshot>
            assertEquals(1, book.size)
            assertTrue(book.values.single().values is ExpertSnapshotValues9333)
        }
        val before = core.exportState()
        core.reset(); core.importState(before)
        assertEquals(shape(JSONObject(before)), shape(JSONObject(core.exportState())))
    }
}
