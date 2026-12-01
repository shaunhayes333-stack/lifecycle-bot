package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450
import com.lifecyclebot.engine.truth.LiveDiscipline8985
import com.lifecyclebot.engine.truth.PerTokenRank9144
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9162PositionProofTest {
    private val discipline = LiveDiscipline8985
    private fun terminal(id: String) = CanonicalTradeFinalizedBus6450.Event(
        positionId = id, mint = "mint", outcome = CanonicalTradeFinalizedBus6450.Outcome.WIN,
        netRealizedPnlSol = 0.01, grossRealizedPnlSol = 0.01, returnFraction = 0.1, netReturnPct = 10.0,
        feesSol = 0.0, entryLane = "EXPRESS", entryStrategyPid = "S", entryTactic = "", exitReason = "TP",
        holdingTimeMs = 100, dataQuality = "OK", priceIntegrity = "OK", mode = "live", settledAtMs = 1100L,
        producedByVersion7103 = "5.0.9162", economicFinality = "LIVE_FINALIZED")

    @Test fun finalityIsScopedToTheLandedPositionAndTheReceiptLane() {
        discipline.resetForTest8985()
        try {
            discipline.onLiveBuy8985("mint", "EXPRESS", "EDGE", 1000, "first", "READY_POCKET_9161")
            discipline.onLiveBuy8985("mint", "MOONSHOT", "EDGE", 1100, "second", "LANE_POCKET")
            val persisted = discipline.encode8985()
            discipline.resetForTest8985()
            discipline.decode8985(persisted)
            repeat(2) { discipline.recoverHeld9162({ _, _ -> null }, { if (it == "first") terminal(it) else null }) }
            val entries = JSONObject(discipline.encode8985())
            assertTrue(entries.getJSONObject("held").has("pid:second"))
            assertFalse(entries.getJSONObject("held").has("pid:first"))
            assertEquals(1, entries.getJSONObject("books").getJSONArray("EXPRESS|EDGE|READY_POCKET_9161").length())
            assertFalse(entries.getJSONObject("books").has("MOONSHOT|EDGE"))
        } finally { discipline.resetForTest8985() }
    }

    @Test fun legacyOccupancyRequiresPositiveTerminalProofAndDoesNotTeachAnUnverifiedLane() {
        discipline.resetForTest8985()
        try {
            val old = JSONObject().put("held", JSONObject().put("mint", "MOONSHOT|EDGE|NATIVE\u0001MOONSHOT|EDGE\u00011000"))
            discipline.decode8985(old.toString())
            discipline.recoverHeld9162({ _, _ -> null }, { terminal(it) })
            assertTrue(JSONObject(discipline.encode8985()).getJSONObject("held").has("mint"))
            discipline.recoverHeld9162({ _, _ -> "first" }, { terminal(it) })
            val final = JSONObject(discipline.encode8985())
            assertEquals(0, final.getJSONObject("held").length())
            assertEquals(0, final.getJSONObject("books").length())
        } finally { discipline.resetForTest8985() }
    }

    @Test fun aPartialGradeSurvivesJsonAndTheFirstSecondsHaveNoInventedAgePenalty() {
        val grade = PerTokenRank9144.encodeGrade9162(doubleArrayOf(Double.NaN, 58.0, 27.5, Double.NaN))
        val roundTrip = org.json.JSONArray(grade.toString())
        assertTrue(roundTrip.isNull(0))
        assertEquals(27.5, roundTrip.getDouble(2), 0.0)
        assertTrue(roundTrip.isNull(3))
        assertEquals(1.0, PerTokenRank9144.rankUnder9144(PerTokenRank9144.Scorer9144.BLEND_AGE, 1.0, 1.0, 0.2), 0.0)
    }
}
