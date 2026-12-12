package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9214 — owner, 3 Dec 05:10: "fluid stop loss, dynamic profit locks, sliding profit locks still aren't running on live
 * trades". The requesters asked the exit style (5.0.9175); the sell door did not, and held each of them: 3 Dec 04:51, one
 * live position styled SLIDE, 73 of its exits held by the runner doctrine in 3.4 minutes, sold by hand at +23.37 %.
 */
class Aate9214SlidingPositionSellsAtTheDoorTest {
    // V5.0.9465 supersedes the raw-current/economic-peak source pin; actual same-basis arbitration is covered by Aate9465LiveReturnBasisTest.
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val slide = "SlideDoorMint9214aaaaaaaaaaaaaaaaaaaaaaaapump"
    private val rider = "RiderDoorMint9214aaaaaaaaaaaaaaaaaaaaaaaapump"

    @Before fun reset() { ExitStyle9175.resetForTests9175(); RunnerDoctrine8584.enabled8584 = true }
    @After fun clean() { ExitStyle9175.resetForTests9175() }

    @Test fun theDoctrineHoldDoesNotStandForAPositionThatSlides() {
        ExitStyle9175.noteAdmit9175(slide, "SHITCOIN", -3.5, 1_000L)
        ExitStyle9175.noteAdmit9175(rider, "SHITCOIN", 22.0, 1_000L)
        assertTrue(ExitStyle9175.slides9175(slide)); assertFalse(ExitStyle9175.slides9175(rider))
        // profit exits the doctrine holds above its line (Aate8584), at +55 % under a +60 % peak
        for (r in listOf("TRAILING_STOP", "TAKE_PROFIT", "RAPID_DRAWDOWN_FROM_PEAK", "RAPID_INSTANT_PROFIT_CAPTURE_4301", "partial_25pct")) {
            val held = RunnerDoctrine8584.holds8584("MOONSHOT", r, 55.0, 60.0)
            assertTrue("the doctrine holds $r above its line", held)
            assertFalse("sliding: $r sells", RunnerDoctrine8584.holdStands9214(held, ExitStyle9175.slides9175(slide), "FULL", "MOONSHOT", r))
            assertTrue("riding the doctrine: $r is still held", RunnerDoctrine8584.holdStands9214(held, ExitStyle9175.slides9175(rider), "FULL", "MOONSHOT", r))
        }
        // the reasons the 04:51 report shows held on the one live position: a hold on them does not stand either
        for (r in listOf("RAPID_TRAILING_STOP", "TICK_PROFIT_LOCK_peak30_now23", "PEAK_CAPTURE_TRAIL_6394_peak30_now23", "FALLBACK_SHITCOIN_PARTIAL_TAKE"))
            assertFalse(r, RunnerDoctrine8584.holdStands9214(true, ExitStyle9175.slides9175(slide), "PARTIAL", "SHITCOIN", r))
    }

    @Test fun nothingTheDoctrineNeverHeldChanges() {
        for (slides in listOf(true, false)) for (door in listOf("FULL", "PARTIAL", null))
            assertFalse(RunnerDoctrine8584.holdStands9214(false, slides, door, "MOONSHOT", "RAPID_CATASTROPHE_STOP"))
        assertFalse("a stop was never held", RunnerDoctrine8584.holds8584("SHITCOIN", "RAPID_CATASTROPHE_STOP", -26.0, 4.0, stopPct = 25.0))
        assertTrue("unknown forecast keeps the runner contract", RunnerDoctrine8584.holdStands9214(true, ExitStyle9175.slides9175("neverAdmitted"), "FULL", "MOONSHOT", "TAKE_PROFIT"))
    }

    @Test fun thePassIsCountedPerDoorAndShownInTheBrief() {
        val before = RunnerDoctrine8584.slidePassedCount9214()
        repeat(40) { RunnerDoctrine8584.holdStands9214(true, true, "FULL", "shitcoin", "RAPID_TRAILING_STOP") }   // the line shows the six most frequent
        RunnerDoctrine8584.holdStands9214(true, true, "PARTIAL", "SHITCOIN", "FALLBACK_SHITCOIN_PARTIAL_TAKE")
        RunnerDoctrine8584.holdStands9214(true, true, null, "SHITCOIN", "RAPID_TRAILING_STOP")   // the paper would-act read
        assertEquals(before + 41L, RunnerDoctrine8584.slidePassedCount9214())
        val line = RunnerDoctrine8584.statusLine8584()
        assertTrue(line, line.contains("slidePassed9214=") && line.contains("FULL:SHITCOIN:RAPID="))
        assertTrue(line.startsWith("runnerDoctrine8584[on="))
    }

    @Test fun theSellDoorTheMoonbagGateAndBothModesAreWired() {
        val ex = src("engine/Executor.kt")
        val door = ex.substringAfter("private fun runnerDoctrineHolds8584(").substringBefore("private fun moonbagWouldAct7349(")
        val stands = door.indexOf("val stands9214 = RunnerDoctrine8584.holdStands9214(held, ExitStyle9175.slides9175(ts.mint), door, lane8630, reason)")
        assertTrue(stands > door.indexOf("val held = RunnerDoctrine8584.holds8584(lane8630, reason, pnl, peak9465, rider8941 = rider8941,"))
        assertTrue(stands < door.indexOf("if (stands9214 && door != null) {"))
        assertTrue(door.contains("        stands9214\n    } catch (_: Throwable) { false }"))
        val gate = ex.substringAfter("private fun moonbagGate7322(").substringBefore("\n    }\n")
        val slides = gate.indexOf("if (ExitStyle9175.slides9175(ts.mint)) return null   // V5.0.9214")
        assertTrue(slides > gate.indexOf("ProtectiveExitClass7807.bypassesHolds(requestReason, ts.position.tradingMode)"))
        assertTrue(slides < gate.indexOf("val mbKey7322 = "))
        assertTrue("the funded tail bag is untouched", gate.indexOf("tailBagGate8034(ts, requestReason, wallet, walletSol)") in 0 until slides)
        // paper exits by the style live would: the forecast is filed in either mode and locked at the paper buy
        val ca = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(ca.contains("if (it.admitted) com.lifecyclebot.engine.ExitStyle9175.noteAdmit9175(ts.mint, candidate.lane, candidate.edge8537?.predPct ?: Double.NaN, nowMs)"))
        assertFalse(ca.contains("if (mode == \"LIVE\" && it.admitted) com.lifecyclebot.engine.ExitStyle9175.noteAdmit9175("))
        val paper = ex.substringAfter("try { PipelineHealthCollector.labelInc(\"PAPER_BUY_OPENED\") } catch (_: Throwable) {}").take(260)
        assertTrue(paper.contains("ExitStyle9175.lockAtBuy9175(ts.mint, System.currentTimeMillis())"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 320. A sliding position sells at the door (9214)"))
    }
}
