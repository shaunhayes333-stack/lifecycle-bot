package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveDiscipline8985
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

class Aate9320LiveDisciplineMagnitudeTest {
    private val owner get() = LiveDiscipline8985
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val at = 1_796_581_725_599L
    private val coarse = "MOONSHOT|SPECIFIC_EDGE_PROVEN_8136"
    private val fine = "$coarse|NATIVE"
    private fun field(name: String) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") private fun map(name: String) = field(name).get(owner) as MutableMap<String, Any>
    private var priorLoaded = false
    @Before fun before() { priorLoaded = field("loaded").getBoolean(owner); clear(); field("loaded").setBoolean(owner, false) }
    @After fun after() { clear(); field("loaded").setBoolean(owner, priorLoaded) }
    private fun clear() { map("books").clear(); map("held").clear(); map("pending").clear() }
    private fun hold(position: String = "paperless-live-position") {
        map("held")["pid:$position"] = "$fine\u0001$coarse\u0001${at - 60_000L}\u0001$mint"
    }
    private fun net(key: String = fine) = JSONObject(owner.encode8985()).getJSONObject("books").getJSONArray(key).getJSONArray(0).getDouble(1)

    @Test fun authenticRunnerRetainsItsWholeReturnInBothDoorBooks() {
        hold(); owner.onLiveClose8985(mint, 15_688.25, at, "paperless-live-position")
        assertEquals(15_688.25, net(), 0.0); assertEquals(15_688.25, net(coarse), 0.0)
    }
    @Test fun feeInclusiveLossBelowMinusOneHundredIsNotRewritten() {
        hold(); owner.onLiveClose8985(mint, -123.75, at, "paperless-live-position")
        assertEquals(-123.75, net(), 0.0)
    }
    @Test fun positiveAndNegativeTailsSurviveTheActualBookRoundTrip() {
        for ((i, value) in listOf(200.0, 5_688.0, 15_688.25, -123.75).withIndex()) {
            val id = "live-$i"; hold(id); owner.onLiveClose8985(mint, value, at + i, id)
        }
        val raw = owner.encode8985(); clear(); owner.decode8985(raw)
        val rows = JSONObject(owner.encode8985()).getJSONObject("books").getJSONArray(fine)
        assertEquals(4, rows.length())
        listOf(200.0, 5_688.0, 15_688.25, -123.75).forEachIndexed { i, value -> assertEquals(value, rows.getJSONArray(i).getDouble(1), 0.0) }
    }
    @Test fun nonFiniteOutcomeDoesNotConsumeTheExactHeldReceipt() {
        hold()
        for (net in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY))
            owner.onLiveClose8985(mint, net, at, "paperless-live-position")
        assertTrue(map("books").isEmpty()); assertEquals(1, map("held").size)
        owner.onLiveClose8985(mint, 5_688.0, at, "paperless-live-position")
        assertEquals(5_688.0, net(), 0.0); assertTrue(map("held").isEmpty())
    }
    @Test fun anotherMintOrPositionCannotSpendTheReceipt() {
        hold()
        owner.onLiveClose8985("other-full-mint", 15_000.0, at, "paperless-live-position")
        owner.onLiveClose8985(mint, 15_000.0, at, "another-position")
        assertEquals(1, map("held").size); assertTrue(map("books").isEmpty())
        owner.onLiveClose8985(mint, 15_000.0, at, "paperless-live-position")
        assertEquals(15_000.0, net(), 0.0)
    }
    @Test fun duplicateCloseCannotMultiplyTheTail() {
        hold(); repeat(2) { owner.onLiveClose8985(mint, 15_000.0, at, "paperless-live-position") }
        assertEquals(1, JSONObject(owner.encode8985()).getJSONObject("books").getJSONArray(fine).length())
    }
    @Test fun unrepresentableMomentsAbstainWithoutCappingFiniteRawTruth() {
        hold(); owner.onLiveClose8985(mint, 1.0e200, at, "paperless-live-position")
        assertEquals(1.0e200, net(), 0.0)
        val extreme = listOf(1.0e200, -1.0e200, 1.0e200, -1.0e200, 1.0e200, -1.0e200)
        assertFalse(owner.provenLosing8985(extreme)); assertFalse(owner.provenPaying8985(extreme))
    }
}
