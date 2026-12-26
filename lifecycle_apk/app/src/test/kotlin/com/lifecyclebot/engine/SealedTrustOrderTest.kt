package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.*
import com.lifecyclebot.v3.scoring.*
import org.junit.*
import org.junit.Assert.*

class SealedTrustOrderTest {
    private val book = SealedLayerTrust
    private val now = System.currentTimeMillis()
    @Before fun before() = book.clear()
    @After fun after() = book.clear()

    private fun add(id: Int, t: Long, paper: Boolean = false, lane: String = "QUALITY"): Boolean {
        val mode = if (paper) "paper" else "live"
        val state = if (paper) "PAPER_SIMULATED" else "LIVE_FINALIZED"
        val e = CanonicalFinalizedTradeBus6464.Envelope("T$id", t, .01, 25.0, "M$id", lane, "P$id", mode,
            state, exitReason="TAKE", economicEventId="E$id")
        val seal = EntryStrategySnapshot6450.Snapshot("P$id", "M$id", lane, "", "", "", "", "SCAN", 40,
            1.0, 50000.0, now-20000, "", mode8090=mode, educationScores8491="""{"momentum":10}""")
        return book.learn(e, seal)
    }
    private fun restore() {
        val archive = book.exportState()
        book.clear()
        book.importState(archive)
    }
    @Test fun paperPressureCannotAgeOutLiveCloses() {
        for (i in 1..4097) assertTrue(add(i, now-5000+i, true))
        restore()
        assertTrue(add(17, now-6000))
        assertFalse(add(17, now-6000))
    }
    @Test fun outOfOrderRotationCannotRetrainTheNewestClose() {
        for (i in 1..4096) assertTrue(add(i, now-5000+i))
        assertTrue(add(4097, now-4000))
        restore()
        assertFalse(add(4096, now-904))
        assertFalse(add(1, now-4999))
        assertTrue(add(5000, now-3000))
    }
    @Test fun simultaneousClosuresRemainIdempotentAfterRestart() {
        for (i in 1..4097) assertTrue(add(i, now))
        restore()
        assertFalse(add(1, now))
        assertFalse(add(4097, now))
        assertTrue(add(4098, now+1))
    }
    @Test fun pressureOnOneLaneDoesNotAgeOutAnother() {
        for (i in 1..4097) assertTrue(add(i, now-5000+i))
        restore()
        assertTrue(add(9000, now-6000, lane="MOONSHOT"))
    }
    @Test fun weightIsPooledWithinTheLaneButDoesNotFlipTheSign() {
        for (i in 1..50) assertTrue(add(i, now-100+i))
        val other = ScoreComponent("volume", 10, "independent")
        val view = book.view("LIVE","QUALITY")!!
        assertEquals(other, view.vote(other, false))
        assertEquals(-14, view.vote(ScoreComponent("momentum",-10,"opposed"), false).value)
        assertEquals(14, view.vote(ScoreComponent("momentum",10,"same"), false).value)
    }

    @Test fun legacyIdentitiesSurviveRotationAndCorruptRestoreIsAtomic() {
        assertTrue(add(0, now-10000))
        val old = org.json.JSONObject(book.exportState())
        for (key in listOf("legacySize","stamps","originalThrough","retired")) old.remove(key)
        book.clear()
        book.importState(old.toString())
        for (i in 1..4097) assertTrue(add(i, now-5000+i))
        restore()
        assertFalse(add(0, now))
        val invalid = org.json.JSONObject(book.exportState())
        invalid.getJSONArray("stamps").getJSONArray(0).put(0, "PAPER:QUALITY")
        try {
            book.importState(invalid.toString())
            fail("mode mismatch")
        } catch (_: IllegalArgumentException) {}
        assertFalse(add(4097, now))
        assertEquals(14, book.view("LIVE","QUALITY")!!.vote(ScoreComponent("momentum",10,"test"),false).value)
    }
    @Test fun retiredClocksStayNumericAndIndependentAcrossModes() {
        for (i in 1..4097) {
            assertTrue(add(i, now - 5000))
            assertTrue(add(i, now - 4000, paper = true))
        }
        val state = org.json.JSONObject(book.exportState())
        val floors = state.getJSONObject("retired")
        assertEquals(2, floors.length())
        for (mode in listOf("LIVE", "PAPER")) {
            val scope = floors.keys().asSequence().single { it.startsWith("$mode:") }
            assertTrue(floors.get(scope) is Number)
            assertEquals(now - (if (mode == "LIVE") 5000L else 4000L), floors.getLong(scope))
        }
        restore()
        assertTrue(add(5000, now - 4500))
        assertFalse(add(5000, now - 4500, paper = true))
        assertTrue(add(5000, now - 3500, paper = true))
    }
}
