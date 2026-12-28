package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9553ForecastCreditTest {
    private val live = ForecastEntryCredit9553.Stamp("mint", "MOONSHOT", "LIVE", 7L, 100L, 60, "NORMAL", "A", "BUILDING", 0.72, 42.0)
    private val paper = live.copy(mode = "PAPER", version = 8L, at = 200L, phase = "LATE")
    private val exact = ForecastEntryCredit9553.Bound("live-lot", "live-sealed-attempt", 110L, live)

    @Test fun immutableLotRejectsLaterCandidatePaperOtherLaneOrEarlyClose() {
        val paperLot = ForecastEntryCredit9553.Bound("paper-lot", "paper-sealed-attempt", 210L, paper)
        assertTrue(paperLot.matches("paper-lot", "mint", "MOONSHOT", "PAPER", 8L, 300L))
        assertFalse(exact.matches("live-lot", "mint", "MOONSHOT", "PAPER", 7L, 300L))
        assertFalse(exact.matches("live-lot", "mint", "MOONSHOT", "LIVE", 8L, 300L))
        assertFalse(exact.matches("live-lot", "mint", "QUALITY", "LIVE", 7L, 300L))
        assertFalse(exact.matches("live-lot", "mint", "MOONSHOT", "LIVE", 7L, 109L))
        assertFalse(exact.matches("paper-lot", "mint", "MOONSHOT", "LIVE", 7L, 300L))
        assertTrue(exact.matches("live-lot", "mint", "MOONSHOT", "LIVE", 7L, 300L))
    }

    @Test fun snapshotCodecRetainsExactAttemptAndAbsentLegacyIsNotSynthesized() {
        assertEquals(exact, ForecastEntryCredit9553.decode(ForecastEntryCredit9553.encode(exact)))
        assertNull(ForecastEntryCredit9553.decode(null))
        assertFalse(ForecastEntryCredit9553.decode(org.json.JSONObject())!!
            .matches("live-lot", "mint", "MOONSHOT", "LIVE", 7L, 300L))
    }
    @Test fun exactPolicyVectorSurvivesBoundCodecAndLegacyIsMissing() {
        val x = PolicyVector9866.from(doubleArrayOf(.1,.2,.3,.4,.5,.6))!!
        val b = exact.copy(stamp = live.copy(policySignals9866 = x))
        val decoded = ForecastEntryCredit9553.decode(ForecastEntryCredit9553.encode(b))!!
        assertEquals(x, decoded.stamp.policySignals9866)
        assertNull(ForecastEntryCredit9553.decode(ForecastEntryCredit9553.encode(exact))!!.stamp.policySignals9866)
        assertFalse(decoded.matches("live-lot", "mint", "MOONSHOT", "LIVE", 8L, 300L))
        assertFalse(decoded.matches("live-lot", "mint", "MOONSHOT", "PAPER", 7L, 300L))
        assertFalse(decoded.matches("live-lot", "mint", "MOONSHOT", "LIVE", 7L, 99L))
    }
}
