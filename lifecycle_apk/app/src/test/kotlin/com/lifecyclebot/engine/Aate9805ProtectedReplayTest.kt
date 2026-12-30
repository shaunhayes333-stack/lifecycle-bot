package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BuyTape9805
import com.lifecyclebot.engine.truth.ChartDirection9607
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9805 (R265, R266) — the protected replay. Every coin in ci/protected_winners_9805.json is replayed, coin by coin, through
 * the same function the LIVE admission and the send use ([ChartDirection9607.verdict9805]). A winner whose verdict changes, or a
 * locked loser that would be signed again, fails the build.
 */
class Aate9805ProtectedReplayTest {
    private val set = JSONObject(File("../ci/protected_winners_9805.json").readText())

    /**
     * V5.0.9891 (R930): the coin's read as the LIVE admission saw it. A record with no tape prints is the no-trade-ever-heard
     * wave; its trades count as seen unless its polled price moved in its last minute while nothing was heard
     * ([ChartDirection9607.observed9884]). verdict9805 is the live verdict ([ChartDirection9607.Note.wait], the signing door).
     */
    private fun replay(o: JSONObject): String? {
        val r = o.getJSONObject("read")
        val w = r.getJSONObject("wave")
        val noTape = r.optInt("tape", -1) == 0
        val wave = if (noTape) ChartDirection9607.noTape9891
            else ChartDirection9607.Wave9735(w.getInt("buys"), w.getDouble("buySol"), w.getDouble("sellSol"), Double.NaN, Double.NaN)
        val unheard = noTape && kotlin.math.abs(r.optDouble("shortPct", 0.0)) >= ChartDirection9607.MOVE_PCT_9607
        val direction = if (r.isNull("direction")) null else r.getString("direction")
        return ChartDirection9607.verdict9805(null, direction, wave, r.getDouble("share"),
            observed = ChartDirection9607.observed9884(wave, unheard))
    }

    private fun expected(o: JSONObject): String? = if (o.isNull("expected")) null else o.getString("expected")

    @Test fun everyReplayableWinnerKeepsItsVerdict() {
        val winners = set.getJSONArray("winners")
        var replayed = 0
        for (i in 0 until winners.length()) {
            val o = winners.getJSONObject(i)
            if (!o.getBoolean("replayable")) { assertTrue(o.getString("missing").isNotBlank()); continue }
            assertEquals(o.getString("mint"), expected(o), replay(o)); replayed++
        }
        assertTrue(replayed >= 2)
    }

    @Test fun theBlindRunsBigWinnerIsBought() {
        val o = (0 until set.getJSONArray("winners").length()).map { set.getJSONArray("winners").getJSONObject(it) }
            .first { it.getString("mint").startsWith("613w3AVZ") }
        assertNull("613w3AVZ (+33.5 %) must stay a buy", replay(o))
    }

    @Test fun everyReplayedCoinKeepsItsStageVerdict() {
        for (grp in listOf("winners", "losers")) {
            val arr = set.getJSONArray(grp)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (!o.has("stage")) continue
                val phase = if (o.isNull("launchPhase")) null else o.getString("launchPhase")
                assertEquals(o.getString("mint"), o.getBoolean("stageWaits"),
                    com.lifecyclebot.engine.truth.LaneAuthority8577.stageRefuses9806(o.getString("stage"), phase))
            }
        }
        assertFalse("a launch's read launch phase answers for it", com.lifecyclebot.engine.truth.LaneAuthority8577.stageRefuses9806("UNKNOWN", "IGNITION"))
    }

    @Test fun lockedLosersWait() {
        val losers = set.getJSONArray("losers")
        for (i in 0 until losers.length()) {
            val o = losers.getJSONObject(i)
            assertEquals(o.getString("mint"), expected(o), replay(o))
        }
    }

    @Test fun aQuietRefusalHoldsUntilTheCoinsTradesChange() {
        val q = set.getJSONArray("quiet")
        val now = 1_798_461_899_000L
        for (i in 0 until q.length()) {
            val o = q.getJSONObject(i)
            val read = ChartDirection9607.Traded9771(o.getInt("readMinutes"), now - o.getLong("readAgoMs"))
            assertEquals(o.getString("mint"), o.getBoolean("expected"),
                ChartDirection9607.quietHolds9805(read, now, o.getBoolean("firstTenMinutes"), o.getBoolean("tapeTrading")))
        }
        val r = ChartDirection9607.Traded9771(2, now - 81_000L)
        assertFalse("its own tape trading releases it", ChartDirection9607.quietHolds9805(r, now, false, true))
        assertFalse("a newer read that it trades releases it", ChartDirection9607.quietHolds9805(ChartDirection9607.Traded9771(7, now), now, false, false))
        // V5.0.9896 (R950) — the replay above only proves the read; the signing door must return it. 9882 kept quietHolds9805
        // true while the send only counted it, so E9TE8T would have been signed again with this test green.
        val signing = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
            .substringAfter("private fun stageRefusalNow8850(").substringBefore("val moved =")
        assertTrue("the send returns the quiet refusal", signing.contains("ChartDirection9607.quietOf9771(ts, nowMs)?.let { reason ->") &&
            signing.substringAfter("ChartDirection9607.quietOf9771(ts, nowMs)?.let { reason ->").substringBefore("}\n        //").contains("return reason"))
    }

    @Test fun underItsHighNoTopReadBinds() {
        val thin = ChartDirection9607.Wave9735(0, 0.0, 0.0, Double.NaN, Double.NaN)
        // superseded by V5.0.9816 (R276) — no buyers in the coin's wave waits at any height
        assertEquals(ChartDirection9607.NO_BUYERS_REASON_9735, ChartDirection9607.verdict9805(null, null, thin, 0.60))
        assertEquals(ChartDirection9607.NO_BUYERS_REASON_9735, ChartDirection9607.verdict9805(null, null, thin, 0.95))
        assertEquals(ChartDirection9607.EARLY_REASON_9751, ChartDirection9607.verdict9805(ChartDirection9607.EARLY_REASON_9751, null, null, Double.NaN))
        // superseded by V5.0.9816 (R276) — a fall binds unless the coin's own buyers reclaim
        assertEquals(ChartDirection9607.RED_REASON_9607, ChartDirection9607.executionWait9884(ChartDirection9607.RED_REASON_9607, 0.8, true, reclaim = false))
        assertNull(ChartDirection9607.executionWait9884(ChartDirection9607.RED_REASON_9607, 0.8, true, reclaim = true))
        val dipWithBuyers = ChartDirection9607.Wave9735(3, 0.42, 0.91, 0.89, 0.11)
        assertNull("613w3AVZ: a dip with buyers arriving and sellers ahead", ChartDirection9607.verdict9805(null, null, dipWithBuyers, 0.89))
    }

    @Test fun theSetOnlyGrowsAndTheTapeIsKept() {
        val mints = (0 until set.getJSONArray("winners").length()).map { set.getJSONArray("winners").getJSONObject(it).getString("mint").take(8) }
        assertTrue(mints.containsAll(listOf("613w3AVZ", "CM8HcX49", "8LfGm2V7", "CBXQ4kVP")))
        val buy = 1_000_000L
        val prints = listOf(BuyTape9805.Print9805(buy - 700_000L, 1.0, 0.1, true), BuyTape9805.Print9805(buy - 60_000L, 1.1, 0.2, true),
            BuyTape9805.Print9805(buy + 30_000L, 1.2, 0.3, false), BuyTape9805.Print9805(buy + 90_000L, 0.0, 0.1, true))
        val w = BuyTape9805.window9805(prints, buy, buy + 120_000L)
        assertEquals(2, w.size)
        val line = JSONObject(BuyTape9805.encode9805("m", "MOONSHOT", "S", "p", buy, buy + 120_000L, 5.0, Double.NaN, "-", w))
        assertEquals(2, line.getJSONArray("prints").length())
        assertTrue(line.isNull("peakPct"))
    }
}
