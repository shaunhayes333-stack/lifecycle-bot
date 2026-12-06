package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Static definitions may be shared; the current coin's features and old learned-bin identities may not change. */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class Aate9309PlaybookMenuTest {
    private val playbook = LanePlaybook7907
    private val menuMethod = playbook.javaClass.getDeclaredMethod("menuOf7962", String::class.java).apply { isAccessible = true }
    private val priorMethod = playbook.javaClass.getDeclaredMethod("priorOf", String::class.java, String::class.java).apply { isAccessible = true }
    private val baseline by lazy {
        JSONObject(javaClass.getResourceAsStream("/aate9309/lane_menu_baseline.json")!!.bufferedReader().use { it.readText() })
    }

    @Suppress("UNCHECKED_CAST")
    private fun menu(lane: String): List<LanePlaybook7907.Setup>? = menuMethod.invoke(playbook, lane) as List<LanePlaybook7907.Setup>?

    @Suppress("UNCHECKED_CAST")
    private fun delegate(): Lazy<Map<String, List<LanePlaybook7907.Setup>>> =
        playbook.javaClass.getDeclaredField("menus9309\$delegate").apply { isAccessible = true }.get(playbook) as Lazy<Map<String, List<LanePlaybook7907.Setup>>>

    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
    private fun lanes(): List<String> = baseline.getJSONArray("lanes").let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).getString("lane") } }

    @Test fun a00UnknownLookupDoesNotInitializeDefinitions() {
        // In an isolated JVM this is the first lookup; in the historical suite preserve any already-initialized state.
        val lazy = delegate()
        val wasInitialized = lazy.isInitialized()
        for (unknown in listOf("", "UNKNOWN", "moonshot", "MOON_SHOT", " CORE ")) {
            assertNull(menu(unknown))
            assertNull(playbook.matches(unknown, frames().first().second))
            assertNull(playbook.matchDetailed8084(unknown, frames().first().second))
        }
        assertEquals(wasInitialized, lazy.isInitialized())
    }

    @Test fun a01ConcurrentReadersSeeOneCompleteImmutablePublication() {
        val known = lanes()
        val ready = CountDownLatch(16)
        val start = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(16)
        try {
            val reads = (0 until 16).map {
                workers.submit(Callable {
                    ready.countDown()
                    check(start.await(10, TimeUnit.SECONDS))
                    known.map { lane -> checkNotNull(menu(lane)) }
                })
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS))
            start.countDown()
            val results = reads.map { it.get(10, TimeUnit.SECONDS) }
            for (reader in results) for (index in known.indices) {
                assertSame(known[index], results.first()[index], reader[index])
                assertEquals(baseline.getJSONArray("lanes").getJSONObject(index).getJSONArray("setups").length(), reader[index].size)
            }
            assertEquals(known.toSet(), delegate().value.keys)
            assertEquals(12, delegate().value.size)
        } finally {
            start.countDown()
            workers.shutdownNow()
        }
    }

    @Test fun a02EveryOriginalOrderedSetupPriorAndBinSurvives() {
        assertEquals("d053ce3ae419ff88a47e47915630fcf15a24c1b7", baseline.getString("sourceCommit"))
        val rows = baseline.getJSONArray("lanes")
        var compared = 0
        for (laneIndex in 0 until rows.length()) {
            val row = rows.getJSONObject(laneIndex)
            val lane = row.getString("lane")
            val expected = row.getJSONArray("setups")
            val actual = checkNotNull(menu(lane))
            assertEquals(lane, expected.length(), actual.size)
            assertEquals(lane, (0 until expected.length()).map { expected.getJSONObject(it).getString("id") }, playbook.menuIds(lane))
            for (index in actual.indices) {
                val old = expected.getJSONObject(index)
                val setup = actual[index]
                assertEquals("$lane/$index", old.getString("id"), setup.id)
                assertEquals("$lane/${setup.id}", old.getDouble("prior"), setup.prior, 0.0)
                assertEquals("$lane/${setup.id}", old.getDouble("prior"), priorMethod.invoke(playbook, lane, setup.id) as Double, 0.0)
                assertEquals("$lane/${setup.id}", old.getDouble("bin"), playbook.setupIndexFor8076(lane, setup.id), 0.0)
                compared++
            }
            assertEquals(lane, row.getDouble("noTriggerBin"), playbook.setupIndexFor8076(lane, LanePlaybook7907.NO_TRIGGER), 0.0)
        }
        assertEquals(739, compared)
        val edges = baseline.getJSONArray("binEdges")
        assertArrayEquals(DoubleArray(edges.length()) { edges.getDouble(it) }, playbook.setupBinEdges8076(), 0.0)
    }

    @Test fun a03CurrentFeatureCasesKeepTheOriginalPredicatesAndOrder() {
        val cases = baseline.getJSONArray("featureCases")
        for ((caseName, frame) in frames()) {
            val expected = (0 until cases.length()).map { cases.getJSONObject(it) }.single { it.getString("case") == caseName }.getJSONObject("matches")
            for (lane in lanes()) {
                val ids = expected.getJSONArray(lane).strings()
                assertEquals("$caseName/$lane", ids, playbook.matches(lane, frame)!!.map { it.id })
                val detailed = checkNotNull(playbook.matchDetailed8084(lane, frame))
                assertEquals("$caseName/$lane", ids, detailed.first)
                assertTrue("$caseName/$lane: ${detailed.second}", detailed.second.isEmpty())
            }
        }
    }

    @Test fun a04MutableSpecialistEvidenceIsReadAgainForTheSameFrame() {
        val frame = frames().first().second
        val definitions = checkNotNull(menu("MOONSHOT"))
        val specialist = definitions.single { it.id == "SPECIALIST_EDGE" }
        assertFalse(specialist.fires(frame))
        assertFalse(playbook.matches("MOONSHOT", frame)!!.any { it.id == specialist.id })
        frame.specialistEdge7978 = true
        assertTrue(specialist.fires(frame))
        assertTrue(playbook.matches("MOONSHOT", frame)!!.any { it.id == specialist.id })
        frame.specialistEdge7978 = false
        assertFalse(specialist.fires(frame))
        assertFalse(playbook.matches("MOONSHOT", frame)!!.any { it.id == specialist.id })
        assertSame(definitions, menu("MOONSHOT"))
    }

    @Test fun a05NewNumericAndUnknownFramesNeverReuseEarlierMatchResults() {
        val current = frames().toMap()
        val definitions = menu("MOONSHOT")
        val fresh = checkNotNull(playbook.matches("MOONSHOT", current.getValue("fresh_deep_pool"))).map { it.id }
        assertTrue("FRESH_DEEP_POOL_8720" in fresh)
        assertTrue(checkNotNull(playbook.matches("MOONSHOT", current.getValue("unknown"))).isEmpty())
        val reclaim = checkNotNull(playbook.matches("MOONSHOT", current.getValue("current_reclaim"))).map { it.id }
        assertTrue("MARKET_SECOND_WAVE_RECLAIM" in reclaim)
        assertFalse("FRESH_DEEP_POOL_8720" in reclaim)
        assertEquals(fresh, playbook.matches("MOONSHOT", current.getValue("fresh_deep_pool"))!!.map { it.id })
        assertSame(definitions, menu("MOONSHOT"))
    }

    @Test fun a06PublishedDefinitionsCannotBeMutatedThroughAliases() {
        val map = delegate().value
        val definitions = checkNotNull(menu("MOONSHOT"))
        val first = definitions.first()
        try {
            @Suppress("UNCHECKED_CAST")
            (definitions as MutableList<LanePlaybook7907.Setup>).clear()
            fail("published menu accepted a mutation")
        } catch (_: UnsupportedOperationException) { }
        try {
            @Suppress("UNCHECKED_CAST")
            (map as MutableMap<String, List<LanePlaybook7907.Setup>>).remove("MOONSHOT")
            fail("published map accepted a mutation")
        } catch (_: UnsupportedOperationException) { }
        assertSame(first, menu("MOONSHOT")!!.first())
        val ids = playbook.menuIds("MOONSHOT") as MutableList<String>
        ids.clear()
        val fired = playbook.matches("MOONSHOT", frames()[1].second) as MutableList<LanePlaybook7907.Setup>
        fired.clear()
        assertSame(definitions, menu("MOONSHOT"))
        assertFalse(playbook.menuIds("MOONSHOT").isEmpty())
        assertTrue(playbook.matches("MOONSHOT", frames()[1].second)!!.any { it.id == "FRESH_DEEP_POOL_8720" })
    }

    @Test fun a07EarlierLearnedBinsRemainTheOriginalIndependentFixture() {
        val rows = javaClass.getResourceAsStream("/setup8383_bins.tsv")!!.bufferedReader().use { it.readLines() }
        assertEquals(433, rows.size)
        for (line in rows) {
            val (lane, id, bin) = line.split('\t')
            assertEquals("$lane/$id", bin.toDouble(), playbook.setupIndexFor8076(lane, id), 0.0)
        }
    }

    @Test fun a08UnknownLaneTrafficCannotGrowOrNormalizeTheDefinitionCache() {
        val before = delegate().value
        repeat(1000) { assertNull(menu("UNKNOWN_$it")) }
        for (alias in listOf("MOON_SHOT", "moonshot", " CORE ")) assertNull(menu(alias))
        assertSame(before, delegate().value)
        assertEquals(lanes().toSet(), delegate().value.keys)
        assertEquals(12, delegate().value.size)
    }

    private fun frames(): List<Pair<String, LanePlaybook7907.F>> {
        fun f(age: Double = Double.NaN, bp: Double = Double.NaN, liq: Double = Double.NaN,
              mcap: Double = Double.NaN, top: Double = Double.NaN, chg: Double = Double.NaN,
              dd: Double = Double.NaN, px: Double = Double.NaN, phase: String = "", plan: String = "",
              specialist: Boolean = false, reclaim: Boolean = false) = LanePlaybook7907.F(
            age = age, runup = if (age.isFinite()) 30.0 else Double.NaN, pxPeak = px, dd = dd, bp = bp,
            liq = liq, mcap = mcap, top = top, chg5m = chg, chg1h = chg, holderGrowth = Double.NaN,
            volAccel = Double.NaN, planSetup = plan, launchPhase = phase, specialistEdge7978 = specialist,
            marketReclaim = reclaim,
        )
        return listOf(
            "unknown" to f(),
            "fresh_deep_pool" to f(age = 2.0, bp = 62.0, liq = 20_000.0, mcap = 40_000.0, top = 10.0, chg = 8.0, dd = 0.0, px = 1.0, phase = "IGNITION"),
            "retest" to f(age = 20.0, bp = 60.0, liq = 20_000.0, mcap = 100_000.0, top = 12.0, chg = 2.0, dd = 20.0, px = 0.8, phase = "EXPANDING", plan = "PULLBACK_RECLAIM"),
            "mature_range" to f(age = 5000.0, bp = 45.0, liq = 200_000.0, mcap = 500_000.0, top = 18.0, chg = -8.0, dd = 45.0, px = 0.55, plan = "SWEEP_RECLAIM"),
            "current_specialist" to f(specialist = true),
            "current_reclaim" to f(reclaim = true),
        )
    }
}
