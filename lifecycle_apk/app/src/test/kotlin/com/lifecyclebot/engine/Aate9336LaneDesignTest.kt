package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.FieldManual7715
import com.lifecyclebot.engine.truth.LanePocket8934
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9336 — each desk trades its own design: its own mandate, its own exits before the shared ladder, its own band. */
class Aate9336LaneDesignTest {
    private fun m(l: String) = FieldManual7715.mandateFor(l)

    @Test fun eachNamedDeskCarriesItsOwnTradersTargetAndStop() {
        assertEquals(25.0, m("SHITCOIN").expectedGrossPct, 0.0); assertEquals(10.0, m("SHITCOIN").invalidationPct, 0.0)
        assertEquals(50.0, m("PROJECT_SNIPER").expectedGrossPct, 0.0); assertEquals(12.0, m("PROJECT_SNIPER").invalidationPct, 0.0)
        assertEquals(20.0, m("MANIPULATED").expectedGrossPct, 0.0); assertEquals(11.0, m("MANIPULATED").invalidationPct, 0.0)
        assertEquals(30.0, m("EXPRESS").expectedGrossPct, 0.0); assertEquals(8.0, m("SHITCOIN_EXPRESS").invalidationPct, 0.0)
        assertEquals(20.0, m("DIP_HUNTER").expectedGrossPct, 0.0); assertEquals(12.0, m("DIP_HUNTER").invalidationPct, 0.0)
        assertEquals(25.0, m("QUALITY").expectedGrossPct, 0.0); assertEquals(8.0, m("BLUECHIP").invalidationPct, 0.0)
        assertEquals(15.0, m("TREASURY").expectedGrossPct, 0.0); assertEquals(8.0, m("CASHGEN").invalidationPct, 0.0)
        assertTrue(m("SHITCOIN").runner && m("MANIPULATED").runner && !m("EXPRESS").runner && !m("QUALITY").runner)
    }

    @Test fun everyDeskRowIsItsTradersOwnContract() {
        val d = com.lifecyclebot.engine.truth.DeskMandate9336
        assertEquals(com.lifecyclebot.v3.scoring.ShitCoinTraderAI.DESK_TARGET_PCT_9336, d.SHITCOIN_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.ShitCoinTraderAI.DESK_STOP_PCT_9336, d.SHITCOIN_STOP, 0.0)
        assertEquals(com.lifecyclebot.v3.scoring.ProjectSniperAI.DESK_TARGET_PCT_9336, d.SNIPER_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.ProjectSniperAI.DESK_STOP_PCT_9336, d.SNIPER_STOP, 0.0)
        assertEquals(com.lifecyclebot.v3.scoring.ManipulatedTraderAI.DESK_TARGET_PCT_9336, d.MANIPULATED_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.ManipulatedTraderAI.DESK_STOP_PCT_9336, d.MANIPULATED_STOP, 0.0)
        assertEquals(com.lifecyclebot.v3.scoring.ShitCoinExpress.DESK_TARGET_PCT_9336, d.EXPRESS_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.ShitCoinExpress.DESK_STOP_PCT_9336, d.EXPRESS_STOP, 0.0)
        assertEquals(com.lifecyclebot.v3.scoring.DipHunterAI.DESK_TARGET_PCT_9336, d.DIP_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.DipHunterAI.DESK_STOP_PCT_9336, d.DIP_STOP, 0.0)
        assertEquals(com.lifecyclebot.v3.scoring.QualityTraderAI.DESK_TARGET_PCT_9336, d.QUALITY_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.QualityTraderAI.DESK_STOP_PCT_9336, d.QUALITY_STOP, 0.0)
        assertEquals(com.lifecyclebot.v3.scoring.BlueChipTraderAI.DESK_TARGET_PCT_9336, d.BLUECHIP_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.BlueChipTraderAI.DESK_STOP_PCT_9336, d.BLUECHIP_STOP, 0.0)
        assertEquals(com.lifecyclebot.v3.scoring.CashGenerationAI.DESK_TARGET_PCT_9336, d.CASH_TARGET, 0.0); assertEquals(com.lifecyclebot.v3.scoring.CashGenerationAI.DESK_STOP_PCT_9336, d.CASH_STOP, 0.0)
    }

    @Test fun moonshotCoreAndCyclicKeepTheirRowsAndSizingIsNotMoved() {
        assertEquals(50.0, m("MOONSHOT").expectedGrossPct, 0.0); assertEquals(15.0, m("MOONSHOT_ORBITAL").invalidationPct, 0.0)
        assertEquals(20.0, m("CORE").expectedGrossPct, 0.0); assertEquals(10.0, m("CORE").invalidationPct, 0.0)
        assertEquals(20.0, m("CYCLIC").expectedGrossPct, 0.0)
        assertEquals(0.09, m("SHITCOIN").riskFraction, 0.0); assertEquals(0.065, m("QUALITY").riskFraction, 0.0); assertEquals(0.04, m("TREASURY").riskFraction, 0.0)
    }

    @Test fun aContractLanesOwnExitActsBeforeTheSharedLadderUntilPromoted() {
        val scalp = RunnerPlan8153.Plan8153.SCALP
        assertTrue(LaneExitContract8468.acts8468("EXPRESS", "EXPRESS_TAKE_PROFIT_30_PARTIAL_20PCT", scalp))
        assertTrue(LaneExitContract8468.acts8468("SHITCOIN", "SHITCOIN_PARTIAL_TAKE_25PCT", scalp))
        assertTrue(LaneExitContract8468.acts8468("MANIPULATED", "MANIPULATED_TIME_EXIT", scalp))
        assertFalse("MOONSHOT is the runner lane: the doctrine owns it", LaneExitContract8468.acts8468("MOONSHOT", "MOONSHOT_TAKE_PROFIT", scalp))
        assertFalse("another lane's or a generic exit is not this lane's design", LaneExitContract8468.acts8468("EXPRESS", "PROFIT_LOCK", scalp))
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("LaneExitContract8468.beforeDoctrine9336(ts, RunnerDoctrine8584.entryLane8630(ts), reason, door != null)"))
        assertTrue("the creator / sniper edge hold still comes first", ex.indexOf("LaunchEdge9275.holds9275(ts, reason, door)") < ex.indexOf("LaneExitContract8468.beforeDoctrine9336("))
    }

    @Test fun aMarketPocketIsCarriedOnlyInsideTheLanesOwnBand() {
        val e = CandidateAdmission8136.Evidence8136("POCKET", "x", 40, 20.0, 5.0)
        assertSame(e, CandidateAdmission8136.marketPocket9336("SHITCOIN", 10_000.0, e))
        assertSame(e, CandidateAdmission8136.marketPocket9336("MOONSHOT", 10_000.0, e))
        assertNull(CandidateAdmission8136.marketPocket9336("QUALITY", 10_000.0, e))
        assertNull(CandidateAdmission8136.marketPocket9336("BLUECHIP", 50_000.0, e))
        assertSame(e, CandidateAdmission8136.marketPocket9336("QUALITY", 200_000.0, e))
        assertSame("an unknown cap removes nothing", e, CandidateAdmission8136.marketPocket9336("QUALITY", Double.NaN, e))
        assertTrue(LanePocket8934.inLaneBand9336("CRYPTO_ALT", 10.0))
    }

    @Test fun theLaunchDoorBindsALaunchDeskOnlyOnItsOwnLosingRecord() {
        assertTrue(CandidateAdmission8136.launchNative9336("PROJECT_SNIPER") && CandidateAdmission8136.launchNative9336("MANIPULATED"))
        assertFalse(CandidateAdmission8136.launchNative9336("MOONSHOT") || CandidateAdmission8136.launchNative9336("QUALITY") || CandidateAdmission8136.launchNative9336("SHITCOIN"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(src.contains("!launchNativePasses9336(c, trace) && doorBinds8393(LIVE_LAUNCH_UNPROVEN_8559)"))
        assertTrue(src.contains("if (!launchNative9336(c.lane) || losing8136(c.stageLoss8169 ?: c.stageRecord)) return false"))
    }

    @Test fun eachLaneMinesItsOwnBuyBandAndOldCellsAreUnchanged() {
        val p = LanePocket8934
        assertEquals("LOW", p.bandThird9337(100_000.0, 75_000.0, 1_000_000.0))
        assertEquals("MID", p.bandThird9337(300_000.0, 75_000.0, 1_000_000.0))
        assertEquals("HIGH", p.bandThird9337(800_000.0, 75_000.0, 1_000_000.0))
        assertNull(p.bandThird9337(10_000.0, 75_000.0, 1_000_000.0)); assertNull(p.bandThird9337(2_000_000.0, 75_000.0, 1_000_000.0))
        assertEquals("an open-ended band is read over two decades", "MID", p.bandThird9337(10_000_000.0, 1_000_000.0, Double.MAX_VALUE))
        assertEquals("HIGH", p.bandThird9337(500_000_000.0, 1_000_000.0, Double.MAX_VALUE))
        assertEquals("band=SWEET", p.laneBandWord9337("QUALITY", 300_000.0))
        assertNull(p.laneBandWord9337("QUALITY", 10_000.0)); assertNull(p.laneBandWord9337("CRYPTO_ALT", 300_000.0)); assertNull(p.laneBandWord9337("", 300_000.0))
        val old = p.features8934("m", "BASE_START", "S", 30.0, 12.0, 25_000.0, 300_000.0)
        val now = p.features8934("m", "BASE_START", "S", 30.0, 12.0, 25_000.0, 300_000.0, lane = "QUALITY")
        assertEquals(old + "band=SWEET", now)
        assertEquals("the same cap is a different place in another desk's band", "band=GRADUATED", p.laneBandWord9337("SHITCOIN", 300_000.0))
        assertEquals("band=LUNAR", p.laneBandWord9337("MOONSHOT", 300_000.0)); assertEquals("band=ORBITAL", p.laneBandWord9337("MOONSHOT", 20_000.0))
        assertEquals("band=PRE_GRAD", p.laneBandWord9337("SHITCOIN", 8_000.0)); assertEquals("band=3-5M", p.laneBandWord9337("BLUECHIP", 4_000_000.0))
        org.junit.Assert.assertNull("above the moonshot entry ceiling", p.laneBandWord9337("MOONSHOT", 900_000.0))
        org.junit.Assert.assertNotNull("a lane without declared zones reads thirds of its own band", p.laneBandWord9337("EXPRESS", 50_000.0))
        val sc = "src/main/kotlin/com/lifecyclebot/v3/scoring/"
        assertTrue(File(sc + "QualityTraderAI.kt").readText().contains("marketCapUsd in 100_000.0..350_000.0 -> 25"))
        assertTrue(File(sc + "MoonshotTraderAI.kt").readText().contains("marketCapUsd >= 100_000.0 -> SpaceMode.LUNAR"))
        assertTrue(File(sc + "ShitCoinTraderAI.kt").readText().contains("GRADUATION_MCAP_THRESHOLD = 30_000.0"))
        assertTrue(File(sc + "BlueChipTraderAI.kt").readText().contains("marketCapUsd >= 2_000_000 -> 12"))
    }

    @Test fun aMomentumDeskEntersAControlledMarkupUnlessItsOwnRecordLoses() {
        val a = CandidateAdmission8136
        assertTrue(a.markupNative9337("MOONSHOT", "CONTROLLED_MARKUP") && a.markupNative9337("EXPRESS", "controlled_markup"))
        assertFalse("the peak binds for every lane", a.markupNative9337("MOONSHOT", "PEAK_EXHAUSTION"))
        assertFalse(a.markupNative9337("QUALITY", "CONTROLLED_MARKUP") || a.markupNative9337("SHITCOIN", "CONTROLLED_MARKUP"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(src.contains("!markupNativePasses9337(c, trace) && doorBinds8393(LIVE_INTO_HIGH_UNPROVEN_8545)"))
        assertTrue(src.contains("if (!markupNative9337(c.lane, c.stage) || losing8136(c.stageLoss8169 ?: c.stageRecord)) return false"))
    }

    @Test fun thePaperBookBanksOnEachDesksOwnLadder() {
        val d = com.lifecyclebot.engine.truth.DeskMandate9336
        val shared = com.lifecyclebot.engine.RunnerGrab7967.TIERS_7967
        assertEquals(listOf(20.0 to 0.25, 50.0 to 0.25) + shared, d.ladder9338("SHITCOIN", shared))
        assertEquals(30.0, d.ladder9338("EXPRESS", shared).first().first, 0.0)
        assertSame("MOONSHOT is not a contract lane: live holds its early takes", shared, d.ladder9338("MOONSHOT", shared))
        assertSame("a lane with no early rungs keeps the shared ladder", shared, d.ladder9338("QUALITY", shared))
        val sc = "src/main/kotlin/com/lifecyclebot/"
        assertTrue(File(sc + "v3/scoring/ShitCoinTraderAI.kt").readText().contains("PARTIAL_TAKE_LADDER_8527 = doubleArrayOf(20.0, 50.0, 100.0"))
        assertTrue(File(sc + "v3/scoring/ShitCoinExpress.kt").readText().contains("val rungs = doubleArrayOf(30.0, 50.0, 100.0"))
        assertTrue(File(sc + "v3/scoring/ManipulatedTraderAI.kt").readText().contains("val rungs = doubleArrayOf(20.0, 50.0, 100.0"))
        val bs = File(sc + "engine/BotService.kt").readText()
        assertTrue(bs.contains("SHITCOIN_PARTIAL_TAKE_25PCT") && bs.contains("MANIP_PARTIAL_TAKE_20PCT") && bs.contains("_PARTIAL_20PCT"))
        assertTrue(File(sc + "engine/truth/MemePaperTrader8544.kt").readText().contains("DeskMandate9336.ladder9338(p.exitLane, com.lifecyclebot.engine.RunnerGrab7967.TIERS_7967)"))
    }

    @Test fun aDoorThatRefusesOneDesksWinnersDoesNotBindThatDesk() {
        val r = com.lifecyclebot.engine.truth.TuningReport8618
        assertTrue("EXPRESS, 8 Dec", r.pays9338(274, 274 * 16.6, 4.556, 4))
        assertFalse("its own live record proves a loss", r.pays9338(274, 274 * 16.6, 4.556, 4, liveProvesLoss = true))
        assertFalse("CASHGEN, 8 Dec", r.pays9338(233, 233 * -4.4, -1.027, 0))
        assertFalse("too few closes", r.pays9338(66, 66 * 7.5, 0.492, 2))
        assertFalse("thin mean", r.pays9338(295, 295 * 4.0, 1.189, 5))
        assertFalse("no record, the door binds", r.refusedPays9338("NO_SUCH_LANE", "EXECUTION_ECONOMICS_8136"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(src.contains("""TuningReport8618.refusedPays9338(c.lane, "EXECUTION_ECONOMICS_8136")"""))
    }

    @Test fun aTighterDeskStopDoesNotBuyABiggerPositionAndThePaperLiftOnlyCounts() {
        val f = com.lifecyclebot.engine.truth.FieldManual7715
        assertEquals(15.0, f.sizingStopPct9338("SHITCOIN", 10.0), 0.0)
        assertEquals(10.0, f.sizingStopPct9338("EXPRESS", 8.0), 0.0)
        assertEquals("a wider desk stop sizes smaller", 12.0, f.sizingStopPct9338("DIP_HUNTER", 12.0), 0.0)
        assertEquals(8.0, f.sizingStopPct9338("CASHGEN", 8.0), 0.0)
        assertEquals(25.0, f.sizingStopPct9338("MOONSHOT", 25.0), 0.0)
        assertFalse(com.lifecyclebot.engine.truth.TuningReport8618.actsLive9338)
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveRiskPolicy7807.kt").readText().contains("var size = sizeFromInvalidation(i.equitySol, baseRisk8489, total, sizeStop9338, cost0)"))
    }
}
