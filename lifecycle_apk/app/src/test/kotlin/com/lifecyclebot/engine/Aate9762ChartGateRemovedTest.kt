package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.AdmissionBirth8144
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9762 (R237) — owner, 27 Dec: "it no longer trades at all. thete a green chart gate that will never work it needs to be removed." */
class Aate9762ChartGateRemovedTest {
    private val cd = ChartDirection9607
    private val mint = "GATE9762${"1".repeat(32)}pump"
    private val launch = "NEW9762A${"1".repeat(32)}pump"
    private val t = System.currentTimeMillis()

    @Before fun before() = reset()
    @After fun after() = reset()
    private fun reset() { cd.resetForTest9607(); TradeTape8100.resetForTest8100() }

    @Test fun noChartReadingHoldsALiveBuy() {
        // superseded by V5.0.9816 (R276) — a buy needs the coin's own buyers in its current wave: no buyers or no tape, stalled
        // at its high, fresh selling and a fall with nobody reclaiming wait; a dip with buyers arriving and sellers ahead does not.
        for (r in listOf(cd.REASON_9607, cd.SELLERS_REASON_9735, cd.TOP_REASON_9735, cd.SAME_RUN_REASON_9744)) assertNull(r, cd.bindingWait9762(r))
        for (r in listOf(cd.RED_REASON_9607, cd.HIGH_REASON_9607, cd.NO_BUYERS_REASON_9735, cd.TURN_WAIT_9750)) assertEquals(r, r, cd.bindingWait9762(r))
        assertNull("a fall with buyers reclaiming passes", cd.bindingWait9805(cd.RED_REASON_9607, 0.8, reclaim = true))
        assertNull(cd.bindingWait9762(null))
        assertEquals("the owner's launch probation (R233) stays", cd.EARLY_REASON_9751, cd.bindingWait9762(cd.EARLY_REASON_9751))
    }

    @Test fun aRisingCoinWithNoTradesReadIsNotRefused() {
        // 6oC6iD, 27 Dec: up 99.7 % and GREEN on its polled prices while 469 checks refused it for having no trades on the tape.
        val coin = TokenState(mint = mint)
        val note = cd.liveWait9607(coin, "MOONSHOT", t)
        assertEquals("still recorded", cd.NO_BUYERS_REASON_9735, note.reason)
        // superseded by V5.0.9816 (R276): nobody's trades read is no buyers in its wave; its trades are asked for and it waits
        assertEquals("a wait now", cd.NO_BUYERS_REASON_9735, note.wait)
        assertEquals("and at the send", cd.NO_BUYERS_REASON_9735, cd.demandBeforeSigning(coin, t))
        val report = cd.section(t)
        assertTrue(report, "GATE REMOVED (9762, owner)" in report && "signed{NO_BUYERS_9735=1}" in report)
        assertTrue("the row says it waited", "waited=NO_BUYERS_9735" in note.compact)
    }

    @Test fun aLaunchWithoutMoneyStillWaitsInProbationAtApprovalAndAtTheSend() {
        AdmissionBirth8144.noteCreateFrame8144(launch, t - 50_000L)   // the create event: a pool's time is no proof of birth
        val coin = TokenState(mint = launch)
        for (i in 0 until 4) TradeTape8100.note8100(launch, 3e-8 * (1 + i * 0.001), if (i == 0) 5.0 else 0.02, true, t - 50_000L + i * 5_000L)
        assertEquals(cd.EARLY_REASON_9751, cd.liveWait9607(coin, "MOONSHOT", t).wait)
        assertEquals(cd.EARLY_REASON_9751, cd.demandBeforeSigning(coin, t))
        for (i in 0 until 3) TradeTape8100.note8100(launch, 3.1e-8, 1.0, true, t - 5_000L + i * 1_000L)
        assertNull("the money came", cd.liveWait9607(coin, "MOONSHOT", t).wait)
        assertNull(cd.demandBeforeSigning(coin, t))
    }

    @Test fun theOtherChecksStillStand() {
        val adm = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        for (s in listOf("c.safetyRefusal != null", "c.pastPeak9603 != null", "c.structuralRisk != null")) assertTrue(s, adm.contains(s))
        val send = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText().substringAfter("fun preBroadcastStageRefusal8850(")
        assertTrue(send.indexOf("EntryZone9627.beforeSigning(ts, nowMs)?.let { return it }") in 1 until send.indexOf("ChartDirection9607.demandBeforeSigning"))
    }

    @Test fun theStartDoesNotAlsoStudyOldCharts() {
        val b = File("src/main/kotlin/com/lifecyclebot/engine/chart/ChartLibraryBuilder7950.kt").readText()
        assertEquals("the learner and the download", 2, b.split("Thread.sleep(START_AFTER_MS_9762)").size - 1)
        assertTrue(com.lifecyclebot.engine.chart.ChartLibraryBuilder7950.START_AFTER_MS_9762 >= 180_000L)
        assertTrue("held and candidate coins' charts are not delayed",
            File("src/main/kotlin/com/lifecyclebot/engine/chart/ChartSources7955.kt").readText().contains("Thread.sleep(45_000L)"))
    }
}
