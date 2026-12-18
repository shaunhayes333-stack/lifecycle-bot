package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EarlyDesk9600
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9600 — the early desk: engines meet coin by coin, two different engines ask for one full pass, coins are counted by target. */
class Aate9600EarlyDeskTest {
    private val t0 = 1_797_500_000_000L
    private val coin = "EarlyDeskCoin1111111111111111111111111111pump"

    private fun fresh(): MutableList<String> {
        EarlyDesk9600.resetForTest9600()
        val asked = mutableListOf<String>()
        EarlyDesk9600.onConfluence = { mint, key -> asked += "$mint|$key" }
        return asked
    }

    @Test fun oneEngineAloneAsksForNothing() {
        val asked = fresh()
        try {
            assertFalse(EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0))
            // the run tape's two detectors are one engine, and so are the follow list's two triggers
            assertFalse(EarlyDesk9600.onSignal(coin, "BASE_BREAK", t0 + 5_000))
            assertFalse(EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0 + 9_000))
            assertTrue(asked.isEmpty())
            assertFalse("an unknown engine is not a signal", EarlyDesk9600.onSignal(coin, "SOMETHING_ELSE", t0 + 10_000))
            assertTrue(EarlyDesk9600.tracks9600(coin))
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun twoDifferentEnginesInsideTheWindowAskOnce() {
        val asked = fresh()
        try {
            assertFalse(EarlyDesk9600.onSignal(coin, "RUNNER_HUNTER", t0))
            assertTrue(EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0 + 60_000))
            assertFalse("one pass a coin", EarlyDesk9600.onSignal(coin, "FOLLOW_STEP", t0 + 70_000))
            assertEquals(1, asked.size)
            // an engine that is running its own full pass completes the confluence without a second pass
            val own = "EarlyDeskCoin4444444444444444444444444444pump"
            assertFalse(EarlyDesk9600.onSignal(own, "RUN_TAPE", t0))
            assertFalse(EarlyDesk9600.onSignal(own, "DOUBLED", t0 + 20_000, ownPass = true))
            assertEquals(1, asked.size)
            assertTrue(EarlyDesk9600.coinForTest9600(own)!!.confMs > 0L)
            assertTrue(EarlyDesk9600.line(t0 + 21_000).contains("confluence=2 fullPassAsked=1 engineRanItsOwnPass=1 "))
            assertTrue(asked[0].startsWith("$coin|$coin|9600|"))
            val late = "EarlyDeskCoin2222222222222222222222222222pump"
            assertFalse(EarlyDesk9600.onSignal(late, "RUNNER_HUNTER", t0))
            assertFalse("outside the window the two never met", EarlyDesk9600.onSignal(late, "RUN_TAPE", t0 + EarlyDesk9600.CONFLUENCE_MS_9600 + 1))
            assertEquals(1, asked.size)
            // engines stamp their signals on different clocks: the later-arriving signal may carry the earlier time
            val back = "EarlyDeskCoin5555555555555555555555555555pump"
            assertFalse(EarlyDesk9600.onSignal(back, "RUNNER_HUNTER", t0 + 50_000))
            assertTrue(EarlyDesk9600.onSignal(back, "RUN_TAPE", t0 + 20_000))
            assertEquals(2, asked.size)
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun theEarlyBuyerBookIsRecordedAndGradedAndAsksForNoPass() {
        val asked = fresh()
        try {
            // R148: the early-buyer book is shadow until the owner says yes
            assertFalse(EarlyDesk9600.onSignal(coin, "EARLY_BUYER", t0))
            assertFalse(EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0 + 30_000))
            assertTrue(asked.isEmpty())
            val c = EarlyDesk9600.coinForTest9600(coin)!!
            assertTrue("the pair is on the ledger", c.confMs > 0L && c.askedMs == 0L)
            assertTrue(EarlyDesk9600.line(t0 + 31_000).contains("confluence=1 fullPassAsked=0 engineRanItsOwnPass=0 earlyBuyerOnlyNoPassR148=1 "))
            // a second engine that may ask still gets the coin its pass
            assertTrue(EarlyDesk9600.onSignal(coin, "RUNNER_HUNTER", t0 + 40_000))
            assertEquals(1, asked.size)
            assertFalse(EarlyDesk9600.onSignal(coin, "EARLY_BUYER", t0 + 45_000))
            assertEquals(1, asked.size)
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun aFullMinuteLeavesTheCoinFreeToAskOnItsNextSignal() {
        val asked = fresh()
        try {
            for (i in 0 until 10) {
                assertFalse(EarlyDesk9600.onSignal("m$i", "RUNNER_HUNTER", t0 + i))
                assertTrue(EarlyDesk9600.onSignal("m$i", "RUN_TAPE", t0 + 100 + i))
            }
            assertFalse(EarlyDesk9600.onSignal(coin, "RUNNER_HUNTER", t0 + 500))
            assertFalse("the minute is full", EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0 + 600))
            assertEquals(10, asked.size)
            assertTrue("its next signal, a minute on, asks", EarlyDesk9600.onSignal(coin, "BASE_BREAK", t0 + 61_000))
            assertEquals(11, asked.size)
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun historyPagesAndPricesFromBeforeTheSignalAreNotTheEntryAndTheGradeEndsAtFourHours() {
        fresh()
        try {
            EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0)
            val c = EarlyDesk9600.coinForTest9600(coin)!!
            EarlyDesk9600.onPrint9600(coin, t0 - 900_000, 5.0e-8, t0 + 2_000, "pump.curve")   // a history page, 15 minutes old
            EarlyDesk9600.onPrint9600(coin, t0 - 5_000, 6.0e-8, t0 + 2_500, "pump.curve")     // live, but it traded before the signal
            assertEquals(0.0, c.first.entryPx, 0.0)
            EarlyDesk9600.onPrint9600(coin, t0 + 3_000, 1.0e-7, t0 + 3_400, "pump.curve")
            assertEquals(1.0e-7, c.first.entryPx, 1e-18)
            EarlyDesk9600.onPrint9600(coin, t0 + 2_000, 3.0e-7, t0 + 3_500, "pump.curve")     // older than the last print applied
            EarlyDesk9600.onPrint9600(coin, t0 - 300_000, 1.0e-8, t0 + 5_000, "pump.curve")   // history again: not a stop
            assertEquals("OPEN", EarlyDesk9600.outcome9600(c.first, t0 + 6_000))
            assertTrue(EarlyDesk9600.line(t0 + 6_000).contains("historyPrintsIgnored=3 "))
            // four hours on with no target and no stop: FLAT_4H, and it stays FLAT_4H
            val late = t0 + 4L * 3_600_000L + 60_000L
            EarlyDesk9600.onPrint9600(coin, late, 9.0e-7, late + 300, "pump.curve")
            assertEquals("FLAT_4H", EarlyDesk9600.outcome9600(c.first, late + 1_000))

            val drop = "EarlyDeskCoin6666666666666666666666666666pump"
            EarlyDesk9600.onSignal(drop, "RUN_TAPE", t0)
            EarlyDesk9600.onPrint9600(drop, t0 + 900, 1.0e-7, t0 + 1_000, "pump.curve")
            EarlyDesk9600.onPrint9600(drop, t0 + 2_000, 1.0e-9, t0 + 2_100, "pump.curve")     // a 99 % collapse is a price
            // V5.0.9619: no fixed stop ends the record; the dip is stamped and the coin is still followed for its four hours
            val dropLeg = EarlyDesk9600.coinForTest9600(drop)!!.first
            assertEquals("OPEN", EarlyDesk9600.outcome9600(dropLeg, t0 + 3_000))
            assertTrue(dropLeg.dipMs > 0L && dropLeg.lowPct <= -99.0)
            assertEquals("DIPPED", EarlyDesk9600.outcome9600(dropLeg, t0 + 4L * 3_600_000L + 2_000))
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun theEntryIsTheFirstPrintAfterTheSignalAndADipDoesNotEndTheRecord() {
        fresh()
        try {
            EarlyDesk9600.onPrint9600(coin, t0 - 500, 1.0e-7, t0 - 400, "pump.curve")   // not held yet: ignored
            EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0)
            EarlyDesk9600.onPrint9600(coin, t0 - 50, 9.0e-8, t0, "pump.curve")           // received at the signal, not after it
            val c = EarlyDesk9600.coinForTest9600(coin); assertNotNull(c)
            assertEquals(0.0, c!!.first.entryPx, 0.0)
            EarlyDesk9600.onPrint9600(coin, t0 + 900, 1.0e-7, t0 + 1_000, "pump.curve")
            assertEquals(1.0e-7, c.first.entryPx, 1e-18)
            assertEquals("OPEN", EarlyDesk9600.outcome9600(c.first, t0 + 2_000))
            EarlyDesk9600.onPrint9600(coin, t0 + 5_000, 1.30e-7, t0 + 5_100, "pump.curve")
            assertEquals("T25", EarlyDesk9600.outcome9600(c.first, t0 + 6_000))
            EarlyDesk9600.onPrint9600(coin, t0 + 9_000, 1.80e-7, t0 + 9_100, "pump.curve")
            assertEquals("T75", EarlyDesk9600.outcome9600(c.first, t0 + 10_000))
            EarlyDesk9600.onPrint9600(coin, t0 + 12_000, 0.80e-7, t0 + 12_100, "pump.curve") // 20 % under the entry
            EarlyDesk9600.onPrint9600(coin, t0 + 15_000, 9.5e-7, t0 + 15_100, "pump.curve")  // +850 % after the dip
            // V5.0.9619 — owner: "alot of coins drop more than 15% then run": the run after the dip is the coin's own record
            assertEquals("T800", EarlyDesk9600.outcome9600(c.first, t0 + 16_000))
            assertTrue(c.first.dipMs > 0L && c.first.dipMs < c.first.hitMs[2])

            val bad = "EarlyDeskCoin3333333333333333333333333333pump"
            EarlyDesk9600.onSignal(bad, "EARLY_BUYER", t0)
            EarlyDesk9600.onPrint9600(bad, t0 + 900, 1.0e-7, t0 + 1_000, "pump.curve")
            EarlyDesk9600.onPrint9600(bad, t0 + 2_000, 0.84e-7, t0 + 2_100, "pump.curve")
            EarlyDesk9600.onPrint9600(bad, t0 + 3_000, 3.0e-7, t0 + 3_100, "pump.curve")
            assertEquals("dipped 16 % then ran +200 %", "T75", EarlyDesk9600.outcome9600(EarlyDesk9600.coinForTest9600(bad)!!.first, t0 + 4_000))
            val line = EarlyDesk9600.line(t0 + 20_000)
            assertTrue(line, line.contains("firstSignal{coins=2 reached+25=2 reached+75=2 reached+800=1 DIPPED=0 "))
            assertFalse("no mean on the line", line.contains("mean=") || line.contains("avg"))
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun theConfluenceHasItsOwnEntryAndAnotherVenueOrAPriceJumpIsNotAMove() {
        fresh()
        try {
            EarlyDesk9600.onSignal(coin, "RUNNER_HUNTER", t0)
            EarlyDesk9600.onPrint9600(coin, t0 + 900, 1.0e-7, t0 + 1_000, "pump.curve")
            EarlyDesk9600.onPrint9600(coin, t0 + 20_000, 1.5e-7, t0 + 20_100, "pump.curve")
            assertTrue(EarlyDesk9600.onSignal(coin, "RUN_TAPE", t0 + 30_000))
            val c = EarlyDesk9600.coinForTest9600(coin)!!
            assertEquals(0.0, c.conf.entryPx, 0.0)
            EarlyDesk9600.onPrint9600(coin, t0 + 31_000, 9.9e-6, t0 + 31_100, "pump.amm")    // another venue: ignored
            assertEquals(0.0, c.conf.entryPx, 0.0)
            EarlyDesk9600.onPrint9600(coin, t0 + 32_000, 1.6e-7, t0 + 32_100, "pump.curve")
            assertEquals(1.6e-7, c.conf.entryPx, 1e-18)
            EarlyDesk9600.onPrint9600(coin, t0 + 40_000, 1.6e-5, t0 + 40_100, "pump.curve")  // 100x in one print: a unit, not a run
            assertEquals("PRICE_JUMP", EarlyDesk9600.outcome9600(c.conf, t0 + 41_000))
            assertEquals("the first leg had already reached +25 % on its own prints", "T25", EarlyDesk9600.outcome9600(c.first, t0 + 41_000))
            val s = EarlyDesk9600.section(t0 + 41_000)
            assertTrue(s, s.contains("EARLY_DESK_9600 mint=$coin") && s.contains("engines=RUN_TAPE+RUNNER_HUNTER"))
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun aFullDeskLetsItsOldestCoinGoAndKeepsItsCount() {
        fresh()
        try {
            EarlyDesk9600.onSignal("old", "RUN_TAPE", t0)
            EarlyDesk9600.onPrint9600("old", t0 + 100, 1.0e-7, t0 + 200, "pump.curve")
            EarlyDesk9600.onPrint9600("old", t0 + 300, 1.3e-7, t0 + 400, "pump.curve")
            for (i in 1 until EarlyDesk9600.CAP_9600) EarlyDesk9600.onSignal("m$i", "RUN_TAPE", t0 + 1_000 + i)
            assertEquals(EarlyDesk9600.CAP_9600, EarlyDesk9600.heldForTest9600())
            EarlyDesk9600.onSignal("newest", "RUN_TAPE", t0 + 9_000_000)
            assertFalse(EarlyDesk9600.tracks9600("old"))
            assertTrue(EarlyDesk9600.line(t0 + 9_000_001).contains("reached+25=1 "))
        } finally { EarlyDesk9600.resetForTest9600() }
    }

    @Test fun everyEngineSpeaksToTheDeskAndTheTapeFeedsIt() {
        fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
        assertTrue(src("engine/RunTape8293.kt").contains("EarlyDesk9600.onSignal(mint, if (run.kind == KIND_BREAK_8729) \"BASE_BREAK\" else \"RUN_TAPE\", nowMs)"))
        assertTrue(src("engine/truth/EarlyBuyers9573.kt").contains("EarlyDesk9600.onSignal(mint, \"EARLY_BUYER\", recvMs)"))
        assertTrue(src("engine/truth/RunnerHunter9230.kt").contains("EarlyDesk9600.onSignal(mint, \"RUNNER_HUNTER\", System.currentTimeMillis(), ownPass = dispatch9234 != null)"))
        assertTrue(src("engine/truth/SurvivorFollow9582.kt").contains("EarlyDesk9600.onSignal(mint, if (doubled9600) \"DOUBLED\" else \"FOLLOW_STEP\", nowMs, ownPass = true)"))
        assertTrue(src("engine/truth/LaunchSniper8748.kt").contains("EarlyDesk9600.onSignal(f.mint, \"SIGNAL_TAPE\", f.atMs, ownPass = f.armed)"))
        assertTrue(src("engine/truth/TradeTape8100.kt").contains("if (EarlyDesk9600.tracks9600(mint)) EarlyDesk9600.onPrint9600(mint, eventMs, priceSol, recvMs, venue)"))
        val svc = src("engine/BotService.kt")
        assertTrue(svc.contains("EarlyDesk9600.onConfluence = { mint, key9600 ->") && svc.contains("EarlyDesk9600.ORIGIN_9600, key9600)"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("EarlyDesk9600.section()"))
    }
}
