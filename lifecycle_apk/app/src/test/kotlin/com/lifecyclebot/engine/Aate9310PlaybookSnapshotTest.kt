package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9310PlaybookSnapshotTest {
    private val at = 10_000_000L

    private fun oldEpisodes(episodes: LaneSetupEpisodes8372): JSONObject = JSONObject()
        .put("pending", episodes.pendingSnapshot()).put("grades", episodes.gradesSnapshot())
        .put("observations", episodes.observationsSnapshot())
        .put("episodeClocks8871", episodes.episodeClocksSnapshot8871(at + 10_000L))

    private fun equalJson(expected: Any?, actual: Any?) {
        when {
            expected is JSONObject && actual is JSONObject -> {
                val keys = expected.keys().asSequence().toSet()
                assertEquals(keys, actual.keys().asSequence().toSet())
                for (key in keys) equalJson(expected.get(key), actual.get(key))
            }
            expected is JSONArray && actual is JSONArray -> {
                assertEquals(expected.length(), actual.length())
                for (i in 0 until expected.length()) equalJson(expected.get(i), actual.get(i))
            }
            expected is Number && actual is Number -> assertEquals(expected.toDouble(), actual.toDouble(), 0.0)
            else -> assertEquals(expected, actual)
        }
    }

    private fun seedEpisodes(): LaneSetupEpisodes8372 = LaneSetupEpisodes8372().also { episodes ->
        val mint = "Mint\\\"\u0000\n\r\t\u2028\u2029😀"
        val id = requireNotNull(LaneSetupEpisodes8372.key(mint, "MOONSHOT", at))
        val proof = LanePlaybookDecision8871(id, false, true, false, true, "POOL\"\\",
            CortexForwardEpoch8521.targetKind("MOONSHOT"), Double.NaN, at - 1L)
        assertTrue(episodes.capture(mint, "MOONSHOT", at, "MOONSHOT", "RUNNER;OTHER#V=8871", null, proof))
        val decision = requireNotNull(episodes.take(mint, "MOONSHOT", at))
        assertTrue(episodes.record(decision, linkedMapOf(
            "RUNNER" to LaneSetupEpisodes8372.Contribution(-0.3, 5688.0, 5691.0, -0.1),
            "OTHER\"\\\u0000" to LaneSetupEpisodes8372.Contribution(0.0, -5.0, Double.NaN, Double.NaN),
        ), at + 5_000L))
        episodes.grade(mint, "MOONSHOT", at)!!.terminal = true
        assertTrue(episodes.capture("pending", "QUALITY", at + 1L, "QUALITY", "DIP#V=1", "EARLY"))
        assertTrue(episodes.capture("leased", "EXPRESS", at + 2L, "EXPRESS", "BASE#V=1", "MID"))
        assertNotNull(episodes.take("leased", "EXPRESS", at + 2L))
        assertTrue(episodes.observe("disposed", "CORE", at + 3L))
        assertTrue(episodes.dispose("disposed", "CORE", at + 3L, "NO_SETUP\"\u0000"))
    }

    @Test fun streamedEpisodesEqualTheOldSchemaAndRestoreEveryRetainedIdentity() {
        val episodes = seedEpisodes()
        val expected = oldEpisodes(episodes)
        val actual = JSONObject(episodes.frozenSnapshot9310(at + 10_000L).jsonText())
        equalJson(expected, actual)
        val restored = LaneSetupEpisodes8372()
        restored.restoreGrades(actual.getJSONArray("grades"), at + 10_000L)
        restored.restorePending(actual.getJSONObject("pending"), at + 10_000L)
        restored.restoreObservations(actual.getJSONArray("observations"), at + 10_000L)
        restored.restoreEpisodeClocks8871(actual.getJSONObject("episodeClocks8871"), at + 10_000L)
        equalJson(expected, oldEpisodes(restored))
        assertEquals(1, restored.gradeCount())
        assertEquals(2, restored.pendingCount())
        assertNotNull(restored.pending("leased", "EXPRESS", at + 2L))
    }

    @Test fun frozenEpisodesDoNotChangeWhenMutableGradesDispositionsAndLeasesChange() {
        val episodes = seedEpisodes()
        val expected = oldEpisodes(episodes)
        val frozen = episodes.frozenSnapshot9310(at + 10_000L)
        val gradeJson = expected.getJSONArray("grades").getJSONObject(0)
        val mint = gradeJson.getString("base").substringBeforeLast('|')
        val grade = requireNotNull(episodes.grade(mint, "MOONSHOT", at))
        grade.terminal = false
        grade.contributions.values.first().net = -99.0
        grade.contributions.values.first().gross = -96.0
        episodes.dispose("pending", "QUALITY", at + 1L, "LATER_DISPOSITION")
        episodes.releaseIndependent8871(requireNotNull(episodes.pending("pending", "QUALITY", at + 1L)))
        assertTrue(episodes.capture("later", "CORE", at + 4L, "CORE", "LATER", null))
        equalJson(expected, JSONObject(frozen.jsonText()))
    }

    @Test fun bookTextPreservesStatsLegacyValuesOrderingCapsAndOptionalNumbers() {
        val stat = CortexLedger7885.Stat().also { it.add(1100.0, true, witnessed = true, shadowNet8404 = true); it.scale(0.8) }
        val books = linkedMapOf("MOONSHOT" to linkedMapOf("RUNNER\u0000\"" to stat))
        val timing = linkedMapOf("MOONSHOT" to linkedMapOf("RUNNER|EARLY" to stat.detached8386()))
        val grades = (0 until 605).map { i -> PlaybookCheckpointImage9310.Grade("m$i|MOONSHOT", "MOONSHOT", at + i,
            if (i == 604) Double.NaN else i.toDouble(), Double.NaN, linkedMapOf("good" to 0.25, "unknown" to Double.NaN)) }
        val outcomes = listOf(PlaybookCheckpointImage9310.Outcome("MOONSHOT|MATCHED", 3.0, 5688.0, -1.0),
            PlaybookCheckpointImage9310.Outcome("bad", 1.0, Double.NaN, 0.0),
            PlaybookCheckpointImage9310.Outcome("empty", 0.0, 0.0, -1.0))
        val pending = listOf("CaseSensitiveMint|MOONSHOT" to ("MOONSHOT" to "RUNNER;OTHER#V=8871"))
        val image = PlaybookCheckpointImage9310(books, grades, timing, outcomes,
            LaneSetupEpisodes8372().frozenSnapshot9310(at), pending)
        val expected = JSONObject()
        books.forEach { (l, stats) -> expected.put(l, JSONObject().also { o -> stats.forEach { (s, v) -> o.put(s, v.encode()) } }) }
        expected.put("_grades8077", JSONArray().also { rows -> grades.sortedByDescending { it.atMs }.take(600).forEach { g ->
            if (g.net.isFinite()) rows.put(JSONObject().put("k", g.key).put("l", g.lane).put("at", g.atMs)
                .put("n", g.net).put("g", JSONObject.NULL).put("s", JSONObject().put("good", 0.25)))
        } })
        expected.put("timing-key", JSONObject().also { root -> timing.forEach { (l, stats) -> root.put(l,
            JSONObject().also { o -> stats.forEach { (s, v) -> o.put(s, v.encode()) } }) } })
        expected.put("_outcomeFwd8085", JSONObject().put("MOONSHOT|MATCHED", "3.0,5688.0,-1.0"))
        val actual = JSONObject(image.booksText("timing-key"))
        equalJson(expected, actual)
        assertEquals(599, actual.getJSONArray("_grades8077").length())
        val restored = CortexLedger7885.Stat().also { it.decode(actual.getJSONObject("MOONSHOT").getString("RUNNER\u0000\"")) }
        assertEquals(stat.encode(), restored.encode())
        equalJson(JSONObject().put(pending[0].first, "MOONSHOT|RUNNER;OTHER#V=8871"), JSONObject(image.pendingText()))
    }

    @Test fun aPausedEncoderLeavesTheLiveMonitorAvailableAndTheOriginalImageUnchanged() {
        val live = Any()
        val episodes = seedEpisodes()
        val stat = CortexLedger7885.Stat().also { it.add(1100.0, true) }
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val saving = executor.submit<String> { SnapshotEncoding9310.encode(live, {
                assertTrue(Thread.holdsLock(live))
                PlaybookCheckpointImage9310(mapOf("MOONSHOT" to mapOf("RUNNER" to stat.detached8386())),
                    emptyList(), emptyMap(), emptyList(), episodes.frozenSnapshot9310(at + 10_000L), emptyList())
            }) { image ->
                assertFalse(Thread.holdsLock(live))
                entered.countDown(); check(release.await(5, TimeUnit.SECONDS))
                image.booksText("timing-key")
            }!! }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            // This future must complete while serialization is held; no sleeps or timing benchmark.
            executor.submit { synchronized(live) { stat.add(-50.0, false) } }.get(2, TimeUnit.SECONDS)
            release.countDown()
            val encoded = JSONObject(saving.get(5, TimeUnit.SECONDS)).getJSONObject("MOONSHOT").getString("RUNNER")
            val restored = CortexLedger7885.Stat().also { it.decode(encoded) }
            assertEquals(1.0, restored.n, 0.0)
            assertEquals(1100.0, restored.sum, 0.0)
            assertEquals(2.0, stat.n, 0.0)
        } finally { release.countDown(); executor.shutdownNow() }
    }

    @Test fun orderedWriterStillSerializesSnapshotsAndExactTerminalReceipts() {
        val ordered = LanePlaybookCheckpoint8372()
        val live = Any()
        val encoding = CountDownLatch(1); val release = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        val durable = java.util.Collections.synchronizedList(ArrayList<String>())
        try {
            val first = executor.submit { ordered.save({ SnapshotEncoding9310.encode(live, { "first" }) {
                encoding.countDown(); check(release.await(5, TimeUnit.SECONDS)); mapOf("book" to it)
            }!! }) { durable.add(it.getValue("book")) } }
            assertTrue(encoding.await(5, TimeUnit.SECONDS))
            val second = executor.submit<Boolean> {
                secondStarted.countDown()
                ordered.terminal("receipt", { LanePlaybookCheckpoint8372.Receipt.MISSING }, { true },
                    { mapOf("book" to "second") }) { receipt, snapshot -> durable.add(snapshot.getValue("book")); durable.add(receipt); true }
            }
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
            assertTrue(durable.isEmpty())
            release.countDown(); first.get(5, TimeUnit.SECONDS); assertTrue(second.get(5, TimeUnit.SECONDS))
            assertEquals(listOf("first", "second", "receipt"), durable.toList())
        } finally { release.countDown(); executor.shutdownNow() }
    }

    @Test fun anEnclosingLiveMonitorCannotAccidentallyReintroduceLockedEncoding() {
        val lock = Any()
        var encoded = false
        try {
            synchronized(lock) { SnapshotEncoding9310.encode(lock, { "data" }) { encoded = true } }
            fail("must refuse an enclosing live lock")
        } catch (_: IllegalStateException) { assertFalse(encoded) }
        assertNull(SnapshotEncoding9310.encode<Any, Any>(lock, { null }) { fail("empty capture encoded"); it })
    }
}
