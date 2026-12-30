package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9612 (R179) — the off-pump pocket buys. Owner's hours export, graded coin by coin on the first decision, one hour on:
 * not a pump.fun mint, cap $10k-$30k, pool $15k-$50k: 69 coins, 43 reached +25 %, 15 +100 %, 3 +800 %, 6 died; every day.
 *
 * V5.0.9726 — withdrawn as an admission. Market candles for 51 such coins drawn at random: 50 have an emptied pool and half stopped
 * trading within 12 minutes, so those gains could not be sold. The band is still recorded; the coin is judged like any other.
 */
class Aate9612OffPumpPocketTest {
    private val offPump = "So11Pocket9612OffPumpMintAAAAAAAAAAAAAAAAAA"
    private fun cand(mint: String = offPump, live: Boolean = true, cap: Double = 18_000.0, liq: Double = 24_000.0,
                     missing: List<String> = emptyList()) = CandidateAdmission8136.Candidate8136(
        mint = mint, lane = "QUALITY", selectedSetup = null, priceAgeMs = 500L, expectedGrossPct = 0.0, costPct = 6.0,
        live = live, stage = "BASE_START", missingInputs = missing, capUsd9612 = cap, liqUsd9612 = liq, uncutGross9612 = 25.0)

    @Test fun theBandIsTheCoinsOwnReadings() {
        val a = CandidateAdmission8136
        assertEquals(10_000.0, a.POCKET_CAP_MIN_9612, 0.0); assertEquals(30_000.0, a.POCKET_CAP_MAX_9612, 0.0)
        assertEquals(15_000.0, a.POCKET_LIQ_MIN_9612, 0.0); assertEquals(50_000.0, a.POCKET_LIQ_MAX_9612, 0.0)
        assertTrue(CandidateAdmission8136.inPocket9612(offPump, 10_000.0, 15_000.0))
        assertTrue(CandidateAdmission8136.inPocket9612(offPump, 29_999.0, 49_999.0))
        assertFalse("a pump.fun mint", CandidateAdmission8136.inPocket9612("AbcPocket9612pump", 18_000.0, 24_000.0))
        assertFalse("cap under", CandidateAdmission8136.inPocket9612(offPump, 9_999.0, 24_000.0))
        assertFalse("cap over", CandidateAdmission8136.inPocket9612(offPump, 30_000.0, 24_000.0))
        assertFalse("pool under", CandidateAdmission8136.inPocket9612(offPump, 18_000.0, 14_999.0))
        assertFalse("pool over", CandidateAdmission8136.inPocket9612(offPump, 18_000.0, 50_000.0))
        assertFalse("unread", CandidateAdmission8136.inPocket9612(offPump, Double.NaN, 24_000.0))
    }

    @Test fun aLiveCoinInThePocketIsRecordedAndJudgedLikeAnyOther() {
        val d = CandidateAdmission8136.decide8136(cand())
        val outside = CandidateAdmission8136.decide8136(cand(cap = 40_000.0))
        assertNotEquals("no move of its own, so not admitted", Terminal8136.ADMIT, d.terminal)
        assertEquals("the same verdict as the same coin outside the band", outside.terminal to outside.reason, d.terminal to d.reason)
        assertEquals("the lane's own move stands", outside.expectedNetPct, d.expectedNetPct, 1e-9)
        assertTrue("still on the record", d.trace.any { it.startsWith("offPumpPocket9612") })
        assertFalse(outside.trace.any { it.startsWith("offPumpPocket9612") })
    }

    @Test fun everythingThatStandsFirstStillDoes() {
        assertNotEquals("paper", CandidateAdmission8136.OFF_PUMP_POCKET_9612, CandidateAdmission8136.decide8136(cand(live = false)).reason)
        assertNotEquals("critical fact unread", CandidateAdmission8136.OFF_PUMP_POCKET_9612,
            CandidateAdmission8136.decide8136(cand(missing = listOf("liquidity"))).reason)
        val c = cand()
        assertEquals(CandidateAdmission8136.offPumpPocket9612(c, true), CandidateAdmission8136.offPumpPocket9612(c.copy(chartWait9607 = com.lifecyclebot.engine.truth.ChartDirection9607.executionWait9884("CHART_NOT_GREEN_9607_RED", 0.8, true)), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(pastPeak9603 = "0.44@225m"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(freshTopFading9606 = "x"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(safetyRefusal = "LP_UNLOCKED"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(structuralRisk = "RUG_PRONE"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c, false))
        val auth = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
        assertFalse("no exemption from the net check", auth.contains("OFF_PUMP_POCKET_9612"))
    }
}
