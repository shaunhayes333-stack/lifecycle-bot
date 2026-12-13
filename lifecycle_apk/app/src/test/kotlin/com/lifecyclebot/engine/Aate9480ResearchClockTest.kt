package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731 as Label
import com.lifecyclebot.engine.truth.ResearchEvidence9043 as Evidence
import com.lifecyclebot.engine.truth.ResearchFollow8884 as Follow
import com.lifecyclebot.engine.truth.ResearchRows8877 as Rows
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9480ResearchClockTest {
    private val at = 1797134378146L
    private val observed = 1797135527798L
    private val hour = 3600000L
    private val runner = 900000L
    private val mint = "R".repeat(44)

    private fun line(horizon: Long, read: Long, reason: String = "NATIVE_NEAR_HIGH") =
        Rows.line8877(at, horizon, mint, "MOONSHOT", false, "PEAK_EXHAUSTION", "FRESH_LAUNCH_MOMENTUM",
            0.0, 28.0, 8984.0, 2887.0, 2.9, 7.1, 10.0, 12.0, 10.0, -1.0, reason,
            observationMs9480 = read, clockBasis9480 = "LABEL_MARK")

    @Test fun runnerWindowCannotPopulateAnHourResult() {
        assertEquals(runner, Label.completionHorizon8851(runner))
        assertEquals(hour, Label.completionHorizon8851(300000L))
        assertEquals(hour, Label.completionHorizon8851(hour))
        val actual = JSONObject(line(runner, observed))
        assertEquals(runner, actual.getLong("horizonMs"))
        assertEquals(observed, actual.getLong("observationMs9480"))
        assertEquals(Evidence.Quality.PRICED, Evidence.read9043(actual).quality)
        val wrong = Evidence.read9043(JSONObject(line(hour, observed)))
        assertEquals(Evidence.Quality.LATE, wrong.quality)
        assertFalse(wrong.cohortEligible)
        assertTrue(wrong.net.isNaN())
    }

    @Test fun everyFollowChecksTheOriginalDeadlineAtReceipt() {
        for (h in listOf(runner, hour, hour * 4, hour * 24)) {
            val last = at + h + Label.graceFor7946(h)
            assertFalse(Follow.inside9480(at, h, at + h - 1))
            assertTrue(Follow.inside9480(at, h, at + h))
            assertTrue(Follow.inside9480(at, h, last))
            assertFalse(Follow.inside9480(at, h, last + 1))
            assertFalse(Follow.inside9480(at, h, at + h + 6 * hour))
            assertFalse(Follow.inside9480(0L, h, h))
        }
    }

    @Test fun aScheduledHourIsSeparateFromALostMarkAndSurvivesRestart() {
        Follow.resetForTest8884()
        try {
            Follow.note8884(at, mint, "MOONSHOT", false, "PEAK_EXHAUSTION", "FRESH_LAUNCH_MOMENTUM",
                0.0, 28.0, 8984.0, 20000.0, 2.9, 0.00001, "NATIVE_NEAR_HIGH", scheduledHour9480 = true)
            val wait = Follow.pendingForTest8884().single()
            val restored = Follow.decode8884(Follow.encode8884(wait))!!
            assertEquals("NATIVE_NEAR_HIGH", restored.reason)
            assertEquals(at, restored.atMs)
            assertEquals(hour, Follow.horizonOf8983(restored))
            val four = restored.copy(hour8983 = false)
            assertEquals(4 * hour, Follow.horizonOf8983(four))
            assertEquals(24 * hour, Follow.horizonOf8983(four.copy(next = 1)))
        } finally { Follow.resetForTest8884() }
    }

    @Test fun aDelayedChainAnswerCannotRewriteAnExpiredWindow() {
        val pending = Follow.carry8993(line(hour, at + hour, "NO_PRICE_JUP_8884:NATIVE_NEAR_HIGH"), 1.0, 2.0, -1.0)
        val valid = JSONObject(Follow.finish8993(pending, 1.1, at + hour + 10L)!!)
        assertEquals(at + hour + 10L, valid.getLong("observationMs9480"))
        assertEquals("CHAIN_READ", valid.getString("clockBasis9480"))
        assertNull(Follow.finish8993(pending, 1.1, at + hour + Label.graceFor7946(hour) + 1))
    }

    @Test fun thePersistedOutcomeClockBeatsThePrintedHourAndDiskTime() {
        val decision = 1796947754823L
        val mark = JSONObject().put("mint", mint).put("observed", decision + 1317525L)
            .put("read", decision + hour)
        val row = JSONObject().put("mint", mint).put("t", decision).put("horizonMs", hour)
            .put("net", -15.7752).put("reason", "NATIVE_CORE_OWN_ENSEMBLE_BELOW")
            .put("followFiledAt9320", decision + hour).put("priceProof9043", JSONObject().put("outcome", mark))
        assertEquals(Evidence.Quality.LATE, Evidence.read9043(row).quality)
        assertFalse(Evidence.read9043(row).cohortEligible)
        assertEquals(-15.7752, row.getDouble("net"), 0.0)
        assertEquals(hour, row.getLong("horizonMs"))
        mark.put("observed", decision + hour)
        assertEquals(Evidence.Quality.PRICED, Evidence.read9043(row).quality)
    }
}
