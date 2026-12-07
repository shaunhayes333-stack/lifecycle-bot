package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.LearnerAttribution8418
import com.lifecyclebot.engine.truth.SpecialistMiner7972
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/** Fixed targets keep their original learning, while observations no longer retain unused revision arrays. */
class Aate9318FrozenTargetMemoryTest {
    private fun field(target: Any, name: String) = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
    private fun get(target: Any, name: String): Any? = field(target, name).get(target)
    private fun set(target: Any, name: String, value: Any?) = field(target, name).set(target, value)

    @Suppress("UNCHECKED_CAST")
    private fun <T> map(target: Any, name: String) = get(target, name) as MutableMap<String, T>

    /** Keep unrelated tests' loaded books intact; disk writers stay detached throughout the fixture. */
    private fun isolated(action: () -> Unit) {
        val mapOwners = listOf(
            SpecialistMiner7972 to "keys", SpecialistMiner7972 to "promoted", SpecialistMiner7972 to "devs",
            CellAllocator7962 to "nodes", LearnerAttribution8418 to "ledgers", LearnerAttribution8418 to "counts",
        )
        val maps = mapOwners.map { (owner, name) -> Triple(owner, name, HashMap(map<Any>(owner, name))) }
        @Suppress("UNCHECKED_CAST")
        val devs = get(SpecialistMiner7972, "devLabelled") as MutableSet<String>
        val savedDevs = HashSet(devs)
        val owners = listOf(SpecialistMiner7972, CellAllocator7962)
        val counters = owners.flatMap { owner -> owner.javaClass.declaredFields.mapNotNull { f ->
            f.isAccessible = true
            (f.get(owner) as? AtomicLong)?.let { it to it.get() }
        } }
        val scalars = listOf(
            SpecialistMiner7972 to "file", CellAllocator7962 to "prefs", CellAllocator7962 to "lastPersistMs",
            LearnerAttribution8418 to "loaded", LearnerAttribution8418 to "persistEnabled8418",
        ).map { (owner, name) -> Triple(owner, name, get(owner, name)) }
        try {
            maps.forEach { (owner, name, _) -> map<Any>(owner, name).clear() }
            devs.clear(); counters.forEach { it.first.set(0L) }
            set(SpecialistMiner7972, "file", null); set(CellAllocator7962, "prefs", null)
            set(CellAllocator7962, "lastPersistMs", 0L)
            LearnerAttribution8418.resetForTest8418()
            action()
        } finally {
            maps.forEach { (owner, name, saved) -> map<Any>(owner, name).apply { clear(); putAll(saved) } }
            devs.clear(); devs.addAll(savedDevs)
            counters.forEach { (counter, saved) -> counter.set(saved) }
            scalars.forEach { (owner, name, value) -> set(owner, name, value) }
        }
    }

    private fun assertMinerStat(expected: SpecialistMiner7972.Stat, actual: SpecialistMiner7972.Stat) {
        assertEquals(expected.n, actual.n)
        assertEquals(expected.sum, actual.sum, 0.0)
        assertEquals(expected.sumSq, actual.sumSq, 0.0)
        assertEquals(expected.wins, actual.wins)
        assertEquals(expected.runners, actual.runners)
        assertEquals(expected.winCarry8420, actual.winCarry8420, 0.0)
        assertEquals(expected.runnerCarry8420, actual.runnerCarry8420, 0.0)
        assertEquals(expected.logScale8418, actual.logScale8418, 0.0)
        assertEquals(expected.decayed8410, actual.decayed8410)
    }

    private fun allocatorSnapshot(): Map<String, String> = map<CellAllocator7962.Stat7962>(CellAllocator7962, "nodes")
        .mapValues { it.value.encode() }

    @Test fun observationAndLabelProducersHaveNoUnusedRevisionArrayContract() {
        val obs = Class.forName("${ForwardReturnLabeler7731.javaClass.name}\$Obs")
        val retired = setOf("tallyScales8410", "allocScales8410", "minerScales8418")
        assertFalse(obs.declaredFields.any { it.name in retired })
        assertEquals(java.lang.Void.TYPE, SpecialistMiner7972.javaClass.declaredMethods.single { it.name == "onLabel7972" }.returnType)
        assertEquals(java.lang.Void.TYPE, CellAllocator7962.javaClass.declaredMethods.single { it.name == "onLabel7962" }.returnType)
        // The actual fading/revision arithmetic remains available to its independent contracts.
        assertTrue(SpecialistMiner7972.Stat::class.java.declaredMethods.any { it.name == "revise" })
        assertTrue(CellAllocator7962.Stat7962::class.java.declaredMethods.any { it.name == "revise" })
    }

    @Test fun minerStillBooksEveryCombinationAtItsOriginalValueAndDecayWeight() = isolated {
        val facts = listOf("mc=10_30K", "age=LT5M", "bp=GE70", "st=HL2", "hv=GE5", "dev=NEW", "bpm=GE6", "c5=UP", "grad=NEAR", "mh=N", "src=PUMP")
        val expected = SpecialistMiner7972.Stat()
        repeat(340) { i ->
            val net = if (i % 3 == 0) 12.0 else -20.0
            val gross = if (i % 7 == 0) 60.0 else net + 3.0
            expected.add(net, gross)
            SpecialistMiner7972.onLabel7972("MOONSHOT", "stamp-9318-$i", facts, net, gross, 10_000L + i)
        }
        val keys = map<SpecialistMiner7972.Stat>(SpecialistMiner7972, "keys")
        assertEquals(SpecialistMiner7972.combos7972("MOONSHOT", facts).toSet(), keys.keys)
        keys.values.forEach { assertMinerStat(expected, it) }
        assertTrue(expected.decayed8410)
        assertEquals(340L, (get(SpecialistMiner7972, "labels") as AtomicLong).get())
        assertEquals(0L, (get(SpecialistMiner7972, "promotions") as AtomicLong).get())
    }

    @Test fun minerKeepsPromotionAndIndependentHeldOutDemotion() = isolated {
        val facts = listOf("mc=10_30K", "age=LT5M", "bp=GE70")
        val at = System.currentTimeMillis() + 3_600_000L
        repeat(30) { i -> SpecialistMiner7972.onLabel7972("MOONSHOT", "promote-9318-$i", facts, 60.0, 70.0, at + i) }
        val combinations = SpecialistMiner7972.combos7972("MOONSHOT", facts).toSet()
        val promoted = map<SpecialistMiner7972.Spec>(SpecialistMiner7972, "promoted")
        assertEquals(combinations, promoted.keys)
        for (spec in promoted.values) {
            assertEquals(25, spec.disc.n)
            assertEquals(1500.0, spec.disc.sum, 0.0)
            assertEquals(5, spec.live.n)
            assertEquals(300.0, spec.live.sum, 0.0)
        }
        repeat(40) { i -> SpecialistMiner7972.onLabel7972("MOONSHOT", "demote-9318-$i", facts, -40.0, -37.0, at + 100 + i) }
        assertTrue(promoted.isEmpty())
        assertEquals(combinations.size.toLong(), (get(SpecialistMiner7972, "promotions") as AtomicLong).get())
        assertEquals(combinations.size.toLong(), (get(SpecialistMiner7972, "demotions") as AtomicLong).get())
        val keys = map<SpecialistMiner7972.Stat>(SpecialistMiner7972, "keys")
        assertEquals(combinations, keys.keys)
        for (stat in keys.values) {
            assertTrue(stat.n > 0)
            assertEquals(-40.0 * stat.n, stat.sum, 0.0)
            assertEquals(0, stat.wins)
        }
    }

    @Test fun minerDuplicateRestartReplayAndInvalidLabelsCannotBookAgain() = isolated {
        val facts = listOf("mc=10_30K", "age=LT5M", "bp=GE70")
        val identity = "MOONSHOT|once-9318|10000"
        SpecialistMiner7972.onLabel7972("MOONSHOT", "once-9318", facts, 12.0, 15.0, 10_000L)
        SpecialistMiner7972.onLabel7972("MOONSHOT", "once-9318", facts, 90.0, 93.0, 10_000L)
        LearnerAttribution8418.resetForTest8418(mapOf("SpecialistMiner7972" to listOf(identity)))
        SpecialistMiner7972.onLabel7972("MOONSHOT", "once-9318", facts, 150.0, 153.0, 10_000L)
        SpecialistMiner7972.onLabel7972("PLANWAIT_NO_IMPULSE", "plan-9318", facts, 500.0, 503.0, 10_000L)
        SpecialistMiner7972.onLabel7972("MOONSHOT", "thin-9318", facts.take(2), 12.0, 15.0, 10_000L)
        SpecialistMiner7972.onLabel7972("MOONSHOT", "nan-9318", facts, Double.NaN, 15.0, 10_000L)
        SpecialistMiner7972.onLabel7972("MOONSHOT", "corrupt-9318", facts, -150.0, -147.0, 10_000L)
        val expected = SpecialistMiner7972.Stat().apply { add(12.0, 15.0) }
        map<SpecialistMiner7972.Stat>(SpecialistMiner7972, "keys").values.forEach { assertMinerStat(expected, it) }
        assertEquals(1L, (get(SpecialistMiner7972, "labels") as AtomicLong).get())
        assertEquals(1L, (get(SpecialistMiner7972, "corruptRefused8419") as AtomicLong).get())
        assertTrue(LearnerAttribution8418.statusLine8418().contains("replayRefused=1"))
    }

    @Test fun allocatorPreservesEveryNodeWeightHoldClockAndRestartIdempotency() = isolated {
        val cell = "PUMP|MOONSHOT|MC_10K_100K|AGE_LT15M"
        val expected = CellAllocator7962.Stat7962()
        repeat(650) { i ->
            val net = if (i % 4 == 0) 40.0 else -5.0
            expected.add(net, 1.0, 15.0)
            CellAllocator7962.onLabel7962(cell, " moonshot ", " LAUNCH_CONTINUATION ", net, "alloc-9318-$i", 15.0)
        }
        val keys = setOf("L8527|G", "L8527|LANE|MOONSHOT", "L8527|LS|MOONSHOT|LAUNCH_CONTINUATION",
            "L8527|CELL|$cell", "L8527|BAND|PUMP|MC_10K_100K|AGE_LT15M")
        val nodes = map<CellAllocator7962.Stat7962>(CellAllocator7962, "nodes")
        assertEquals(keys, nodes.keys)
        assertTrue(expected.logScale < 0.0)
        nodes.values.forEach { assertEquals(expected.encode(), it.encode()) }
        val before = allocatorSnapshot()
        CellAllocator7962.onLabel7962(cell, "MOONSHOT", "LAUNCH_CONTINUATION", 500.0, "alloc-9318-649", 60.0)
        LearnerAttribution8418.resetForTest8418(mapOf("CellAllocator7962.label" to (0 until 650).map { "alloc-9318-$it" }))
        CellAllocator7962.onLabel7962(cell, "MOONSHOT", "LAUNCH_CONTINUATION", 500.0, "alloc-9318-1", 60.0)
        CellAllocator7962.onLabel7962("", "MOONSHOT", "LAUNCH_CONTINUATION", 40.0, "empty-9318", 15.0)
        CellAllocator7962.onLabel7962(cell, "PLANADMIT_TEST", "LAUNCH_CONTINUATION", 40.0, "plan-9318", 15.0)
        CellAllocator7962.onLabel7962(cell, "MOONSHOT", "LAUNCH_CONTINUATION", Double.NaN, "nan-9318", 15.0)
        assertEquals(before, allocatorSnapshot())
        assertEquals(650L, (get(CellAllocator7962, "labelsIn") as AtomicLong).get())
        // A new decision is still allowed after restoration and still uses the lane's actual fallback horizon.
        val hold = CellAllocator7962.labelHold8521("MOONSHOT")
        expected.add(25.0, 1.0, hold)
        CellAllocator7962.onLabel7962(cell, "MOONSHOT", "LAUNCH_CONTINUATION", 25.0, "new-9318", Double.NaN)
        nodes.values.forEach { assertEquals(expected.encode(), it.encode()) }
        assertEquals(651L, (get(CellAllocator7962, "labelsIn") as AtomicLong).get())
    }
}
