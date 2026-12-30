package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MicroCapHolders9138
import com.lifecyclebot.engine.truth.MicroCapHolders9138.Verdict9138
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9138 — a LIVE meme buy under $20k needs its top-10 wallets under 19 % and $1k of liquidity. */
class Aate9138MicroCapHoldersTest {
    @Test fun the_live_micro_cap_rugs_are_refused() {
        // Decision-time reads from the edge dataset rows of the 1 Dec live buys.
        assertEquals("CZK6hER6 (-70.7 % live)", Verdict9138.CONCENTRATED, MicroCapHolders9138.verdict9138(14_751.0, 3_676.0, 37.7))
        assertEquals("Gj226gvq (-87.7 % live)", Verdict9138.CONCENTRATED, MicroCapHolders9138.verdict9138(15_473.0, 3_810.0, 37.4))
        assertEquals("CRFUs5J8 (-24.4 % live)", Verdict9138.CONCENTRATED, MicroCapHolders9138.verdict9138(5_375.0, 1_040.0, 22.1))
        assertEquals("B8sHUorL passes the holder rule", Verdict9138.PASS, MicroCapHolders9138.verdict9138(6_398.0, 1_462.0, 17.7))
    }

    @Test fun bounds() {
        assertEquals(Verdict9138.NOT_MICRO, MicroCapHolders9138.verdict9138(MicroCapHolders9138.MAX_MCAP_USD_9138, 500.0, 60.0))
        assertEquals(Verdict9138.NOT_MICRO, MicroCapHolders9138.verdict9138(Double.NaN, 500.0, 60.0))
        assertEquals(Verdict9138.UNREAD, MicroCapHolders9138.verdict9138(9_000.0, 2_000.0, Double.NaN))
        assertEquals(Verdict9138.CONCENTRATED, MicroCapHolders9138.verdict9138(9_000.0, 2_000.0, MicroCapHolders9138.MAX_TOP10_PCT_9138))
        assertEquals(Verdict9138.THIN, MicroCapHolders9138.verdict9138(9_000.0, MicroCapHolders9138.MIN_LIQ_USD_9138 - 1.0, 10.0))
        assertEquals(Verdict9138.PASS, MicroCapHolders9138.verdict9138(9_000.0, MicroCapHolders9138.MIN_LIQ_USD_9138, 0.0))
    }

    @Test fun binds_the_measured_meme_lanes_only() {
        for (l in listOf("SHITCOIN", "EXPRESS", "MOONSHOT", "CORE", "MANIPULATED", "PROJECT_SNIPER")) assertTrue(l, MicroCapHolders9138.binds9138(l))
        assertFalse(MicroCapHolders9138.binds9138("CRYPTO_SPOT"))
        assertFalse(MicroCapHolders9138.binds9138("TREASURY"))
    }

    @Test fun runs_last_in_live_admission_and_reports() {
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        // superseded by V5.0.9275 — LaunchEdge9275.gate9275 runs after it, last before the decision is published
        assertTrue(adm.contains(".let { MicroCapHolders9138.gate9138(ts, candidate, it, nowMs) }   // V5.0.9138"))
        val launch = adm.indexOf(".let { LaunchEdge9275.gate9275(ts, candidate, it, nowMs) }")
        val observation = adm.indexOf("ShortObservation9884.review(ts, nowMs)")
        val publish = adm.indexOf("noteDecision8144(ts.mint, candidate.lane, candidate, it, version")
        assertTrue(launch >= 0 && launch < observation && observation < publish)
        assertTrue(adm.indexOf("MicroCapHolders9138.gate9138(") in 1 until launch)
        assertTrue(adm.indexOf("LiveDiscipline8985.discipline8985(candidate, it, nowMs)") < adm.indexOf("MicroCapHolders9138.gate9138("))
        assertTrue(MicroCapHolders9138.line9138().startsWith("microCapHolders9138[passed="))
        assertEquals("MICRO_CAP_HOLDERS_9138", MicroCapHolders9138.REFUSE_REASON_9138)
        assertEquals("MICRO_CAP_HOLDERS_UNREAD_9138", MicroCapHolders9138.WAIT_REASON_9138)
    }
}
