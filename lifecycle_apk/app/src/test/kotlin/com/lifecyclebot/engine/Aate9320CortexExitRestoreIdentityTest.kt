package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexExit7897
import com.lifecyclebot.engine.cortex.CortexVoters7885
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9320CortexExitRestoreIdentityTest {
    private val owner get() = CortexExit7897
    private val posIds = listOf("POS_PNL_PCT", "POS_PEAK_PCT", "POS_GIVEBACK_PTS", "POS_HOLD_MIN", "POS_PARTIAL_SOLD_PCT")
    private fun copy(id: String) = String(id.toCharArray())

    @Test fun knownIdsShareRegistryStringsWithoutChangingTheirValues() {
        for (id in posIds + CortexVoters7885.IDS) {
            val decoded = copy(id)
            assertEquals(decoded, owner.canonicalVoterId9320(decoded))
            assertSame(id, owner.canonicalVoterId9320(decoded))
        }
    }

    @Test fun unknownIdsRemainTheOriginalObjectsAndAreNotGloballyInterned() {
        val a = copy("future-voter-full-identity-A")
        val b = copy("future-voter-full-identity-A")
        assertSame(a, owner.canonicalVoterId9320(a))
        assertSame(b, owner.canonicalVoterId9320(b))
        assertNotSame(owner.canonicalVoterId9320(a), owner.canonicalVoterId9320(b))
    }

    @Test fun partialOrderDuplicatesAndUnknownLabelsRemainIdentical() {
        val ids = listOf(copy(posIds[3]), copy(posIds[0]), copy(posIds[3]), copy("future-voter"))
        val retained = owner.reuseVoterIds9320(ids)
        assertEquals(ids, retained)
        assertSame(posIds[3], retained[0]); assertSame(posIds[0], retained[1]); assertSame(posIds[3], retained[2])
        assertSame(ids[3], retained[3])
    }

    @Test fun fullRegistryLayoutsShareTheListAndRejectMutation() {
        val ids = posIds + CortexVoters7885.IDS
        val a = owner.reuseVoterIds9320(ids.map(::copy))
        val b = owner.reuseVoterIds9320(ids.map(::copy))
        assertEquals(ids, a); assertSame(a, b)
        try { (a as MutableList<String>)[0] = "corrupt"; fail("shared registry must be immutable") }
        catch (_: UnsupportedOperationException) {}
    }

    private fun row(key: String, position: String, ids: List<String>, raws: List<Any>) = JSONObject()
        .put("k", key).put("pid", position).put("mint", "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump")
        .put("lane", "MOONSHOT").put("runner", true).put("at", 1_000_000L).put("px", 0.000007)
        .put("bucket", "HOLD_STRONG").put("edge", 12.0).put("mean", 3.0).put("regime", "BULL")
        .put("ids", JSONArray(ids)).put("raws", JSONArray(raws))

    @Suppress("UNCHECKED_CAST")
    private fun withPending(run: (MutableMap<String, CortexExit7897.Read>) -> Unit) {
        val f = owner.javaClass.getDeclaredField("pending").apply { isAccessible = true }
        val pending = f.get(owner) as MutableMap<String, CortexExit7897.Read>
        val prior = pending.toMap()
        try { pending.clear(); run(pending) } finally { pending.clear(); pending.putAll(prior) }
    }
    private fun restore(rows: JSONArray) = owner.javaClass.getDeclaredMethod("decodePending7960", JSONArray::class.java, java.lang.Long.TYPE)
        .apply { isAccessible = true }.invoke(owner, JSONArray(rows.toString()), 1_001_000L)

    @Test fun restartKeepsEveryPositionRawClockAndReturnWhileSharingOnlySchema() = withPending { pending ->
        val ids = posIds + CortexVoters7885.IDS
        val raws = ids.indices.map { if (it == 2) JSONObject.NULL else it.toDouble() }
        restore(JSONArray().put(row("sample-A", "position-A", ids, raws)).put(row("sample-B", "position-B", ids, raws)))
        assertEquals(setOf("sample-A", "sample-B"), pending.keys)
        val a = pending.getValue("sample-A"); val b = pending.getValue("sample-B")
        assertEquals("position-A", a.positionId); assertEquals("position-B", b.positionId)
        assertEquals(1_000_000L, a.atMs); assertEquals(0.000007, a.px, 0.0)
        assertEquals("MOONSHOT", a.lane); assertEquals("BULL", a.regime); assertTrue(a.runner)
        assertEquals(12.0, a.fused.edgePct, 0.0); assertEquals(3.0, a.fused.laneMean, 0.0)
        assertEquals(ids, a.ids); assertSame(a.ids, b.ids); assertSame(a.edges, b.edges)
        assertNotSame(a.raws, b.raws)
        assertTrue(a.raws[2].isNaN()); assertEquals(1.0, a.raws[1], 0.0)
        assertArrayEquals(a.raws, b.raws, 0.0)
    }

    @Test fun partialHistoricalLayoutKeepsOriginalVoterRawAlignment() = withPending { pending ->
        val ids = listOf(posIds[3], posIds[0], posIds[3])
        restore(JSONArray().put(row("partial", "position-partial", ids, listOf(99.0, 12.0, -7.0))))
        val r = pending.getValue("partial")
        assertEquals(ids, r.ids); assertArrayEquals(doubleArrayOf(99.0, 12.0, -7.0), r.raws, 0.0)
        assertSame(posIds[3], r.ids[0]); assertSame(posIds[0], r.ids[1]); assertSame(posIds[3], r.ids[2])
    }
}
