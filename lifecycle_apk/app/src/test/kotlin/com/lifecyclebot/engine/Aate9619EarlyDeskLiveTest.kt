package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EarlyDesk9600
import com.lifecyclebot.engine.truth.EntryEconomics8329
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9619 (R184) — owner, 18 Dec: "you have to fucking fix this!!!"; "no aggregate data thats a hard chat rule"; "I made the
 * 15% stop fluid". A LIVE coin an early engine named in the last 30 s, lane-qualified and too young for a move read, is decided
 * on its own readings: every safety, life, fresh-top and chart guard first, then admitted with its trip recorded, never refused
 * by the trip alone (S11). No pooled record and no fixed stop decides it.
 */
class Aate9619EarlyDeskLiveTest {
    private val t0 = 1_797_600_000_000L
    private val coin = "DeskLiveCoin111111111111111111111111111111pump"

    @Test fun placeholdersAreNotEntryEvents() {
        for (id in listOf("", "NONE", "no_trigger", " NO_SETUP ", "UNKNOWN"))
            assertFalse(com.lifecyclebot.engine.cortex.SetupAuthority8535.executable8535(id, null))
        assertTrue(com.lifecyclebot.engine.cortex.SetupAuthority8535.namedEvent("BREAKOUT"))
    }
    @Test fun aCoinIsFreshForThirtySecondsAfterAnEngineNamedIt() {
        EarlyDesk9600.resetForTest9600()
        try {
            assertFalse(EarlyDesk9600.freshFirst9619(coin, t0))
            EarlyDesk9600.onSignal(coin, "EARLY_BUYER", t0)
            assertTrue(EarlyDesk9600.freshFirst9619(coin, t0))
            assertTrue(EarlyDesk9600.freshFirst9619(coin, t0 + EarlyDesk9600.FRESH_MS_9619))
            assertFalse(EarlyDesk9600.freshFirst9619(coin, t0 + EarlyDesk9600.FRESH_MS_9619 + 1))
            assertFalse("a later engine does not restart the coin's first clock",
                EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0 + 40_000) && EarlyDesk9600.freshFirst9619(coin, t0 + 41_000))
            EarlyDesk9600.noteAdmit9619()
            assertTrue(EarlyDesk9600.line(t0 + 41_000).contains("deskAdmits9619=1 "))
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun theSendKeepsEveryPriceGuardAndHasNoCostRefusal() {
        assertNull(EntryEconomics8329.deskChase9619(0.0, 8.0))
        assertNull("a cheaper quote never refuses", EntryEconomics8329.deskChase9619(-3.0, 8.0))
        assertEquals("OVER_CAP", EntryEconomics8329.deskChase9619(9.0, 8.0))
        assertEquals("EXHAUSTED_RALLY", EntryEconomics8329.deskChase9619(1.0, Double.NaN))
        assertEquals("ECONOMICS_UNAVAILABLE", EntryEconomics8329.deskChase9619(Double.NaN, 8.0))
    }

    @Test fun theAdmissionReadsTheCoinsOwnGuardsAndNoPooledRecord() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()
        val adm = src("truth/CandidateAdmission8136.kt")
        val desk = adm.indexOf("if (earlyDesk9619(c, criticalMissing8170.isEmpty() && !stale)) {")
        val pocket = adm.indexOf("if (offPumpPocket9612(c, criticalMissing8170.isEmpty() && !stale)) {")
        val econ = adm.indexOf("return done(Terminal8136.REFUSE, \"EXECUTION_ECONOMICS_8136\", true, chosen)")
        assertTrue(desk > 0 && pocket in 1 until desk && desk < econ)
        val rule = adm.substring(adm.indexOf("fun earlyDesk9619("), adm.indexOf("fun specialistQualified8539("))
        assertTrue(rule.contains("ChartDirection9607.executionChartWait9882(c.chartWait9607) != null || c.pastPeak9603 != null || c.freshTopFading9606 != null"))
        assertTrue(rule.contains("c.safetyRefusal != null || c.structuralRisk != null || !c.nativeQualified8213"))
        assertTrue(rule.contains("if (!(c.hotLaunch || c.historyUnavailable8283.isNotEmpty())) return false"))
        assertFalse("no pooled record decides a coin", rule.contains("deskMove") || rule.contains("ledger") || rule.contains("mean"))
        assertTrue(src("truth/LaneAuthority8577.kt").contains("d.reason != CandidateAdmission8136.EARLY_DESK_FIRST_9619"))
        assertTrue(src("FinalDecisionGate.kt").contains(
            "if (admission.reason == com.lifecyclebot.engine.truth.CandidateAdmission8136.EARLY_DESK_FIRST_9619) return CLEAR_8395"))
        val send = src("truth/EntryEconomics8329.kt")
        assertTrue(send.contains("desk9619 -> deskChase9619(move, quoteCap9563)"))
        assertTrue("the 2 % decision band runs before it", send.indexOf("DecisionWindow9145.check9145(") < send.indexOf("desk9619 -> deskChase9619"))
    }

    @Test fun theDeskFollowsACoinThroughA15PercentDip() {
        EarlyDesk9600.resetForTest9600()
        try {
            EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0)
            EarlyDesk9600.onPrint9600(coin, t0 + 900, 1.0e-7, t0 + 1_000, "pump.curve")
            EarlyDesk9600.onPrint9600(coin, t0 + 5_000, 0.7e-7, t0 + 5_100, "pump.curve")   // -30 %
            EarlyDesk9600.onPrint9600(coin, t0 + 60_000, 4.0e-7, t0 + 60_100, "pump.curve") // +300 % after the dip
            val leg = EarlyDesk9600.coinForTest9600(coin)!!.first
            assertEquals("T75", EarlyDesk9600.outcome9600(leg, t0 + 61_000))
            assertEquals(-30.0, leg.lowPct, 1e-6)
            assertEquals(300.0, leg.hiPct, 1e-6)
            assertTrue(EarlyDesk9600.section(t0 + 61_000).contains("dip15At=4s"))
        } finally { EarlyDesk9600.resetForTest9600() }
    }
}
