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

    @Test fun aLiveCoinInThePocketIsAdmittedPastTheMandateEconomics() {
        val d = CandidateAdmission8136.decide8136(cand())
        assertEquals(Terminal8136.ADMIT, d.terminal)
        assertEquals(CandidateAdmission8136.OFF_PUMP_POCKET_9612, d.reason)
        assertEquals("the send re-checks the uncut lane move, not the cut zero", 19.0, d.expectedNetPct, 1e-9)
    }

    @Test fun everythingThatStandsFirstStillDoes() {
        assertNotEquals("paper", CandidateAdmission8136.OFF_PUMP_POCKET_9612, CandidateAdmission8136.decide8136(cand(live = false)).reason)
        assertNotEquals("critical fact unread", CandidateAdmission8136.OFF_PUMP_POCKET_9612,
            CandidateAdmission8136.decide8136(cand(missing = listOf("liquidity"))).reason)
        val c = cand()
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(chartWait9607 = "CHART_NOT_GREEN_9607_RED"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(pastPeak9603 = "0.44@225m"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(freshTopFading9606 = "x"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(safetyRefusal = "LP_UNLOCKED"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c.copy(structuralRisk = "RUG_PRONE"), true))
        assertFalse(CandidateAdmission8136.offPumpPocket9612(c, false))
        val auth = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneAuthority8577.kt").readText()
        assertTrue(auth.contains("d.expectedNetPct <= 0.0 && d.reason != CandidateAdmission8136.OFF_PUMP_POCKET_9612"))
    }
}
