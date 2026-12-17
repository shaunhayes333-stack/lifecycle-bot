package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SurvivorFollow9582
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9599 — the 17 Dec 14:57 report: fillGapP50=24.7 %, 1,153 of 1,955 followed coins unmarked. A followed coin's own
 * witnessed curve print marks it at the print's time, so a doubling fires its re-look on that print.
 */
class Aate9599PrintMarksFollowTest {
    private val t0 = 1_797_480_000_000L
    private val coin = "63hc4n3M1wjJCie9Ri1t78971Ky51uH3MBkr1dYBpump"
    private val sol = 54.0

    @Test fun onlyACurvePrintOfAFollowedCoinFeeds() {
        SurvivorFollow9582.resetForTest()
        try {
            assertFalse("not followed", SurvivorFollow9582.follows9599(coin, "pump.curve"))
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            assertTrue(SurvivorFollow9582.follows9599(coin, "pump.curve"))
            assertFalse("a pool print can name its venue two ways", SurvivorFollow9582.follows9599(coin, "pump.amm"))
            assertFalse(SurvivorFollow9582.follows9599(coin, ""))
            assertTrue(SurvivorFollow9582.printUsd9599(1e-7, Double.NaN).isNaN())
            assertTrue(SurvivorFollow9582.printUsd9599(0.0, sol).isNaN())
            assertEquals(5.4e-6, SurvivorFollow9582.printUsd9599(1e-7, sol), 1e-12)
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun theDoublingFiresOnThePrintThatShowsIt() {
        SurvivorFollow9582.resetForTest()
        try {
            var fired = 0
            SurvivorFollow9582.onReLook = { _, _ -> fired++ }
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            assertFalse(SurvivorFollow9582.onPrint9599(coin, t0 + 1_000, 1.00e-7, t0 + 1_200, "pump.curve", sol))   // the first look
            assertFalse("under the 1.25x early step", SurvivorFollow9582.onPrint9599(coin, t0 + 2_000, 1.20e-7, t0 + 2_200, "pump.curve", sol))
            assertTrue("2.02x the look, on its own print", SurvivorFollow9582.onPrint9599(coin, t0 + 3_000, 2.02e-7, t0 + 3_200, "pump.curve", sol))
            assertEquals(1, fired)
            val line = SurvivorFollow9582.line()
            assertTrue(line, line.contains("printMarks9599=3"))
            assertTrue(line, line.contains("printFires9599=1"))
            assertTrue(line, line.contains("shadowBuys=1"))
            assertTrue("the shadow fill is 1 % above the trigger, not 24.7 %", line.contains("fillGapP50=1.0%"))
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun aBadPrintMarksNothing() {
        SurvivorFollow9582.resetForTest()
        try {
            var fired = 0
            SurvivorFollow9582.onReLook = { _, _ -> fired++ }
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            SurvivorFollow9582.onPrint9599(coin, t0 + 1_000, 1.00e-7, t0 + 1_200, "pump.curve", sol)
            assertFalse("no SOL rate", SurvivorFollow9582.onPrint9599(coin, t0 + 2_000, 3e-7, t0 + 2_200, "pump.curve", Double.NaN))
            assertFalse("an event after its receipt", SurvivorFollow9582.onPrint9599(coin, t0 + 9_000, 3e-7, t0 + 2_200, "pump.curve", sol))
            assertFalse("another venue", SurvivorFollow9582.onPrint9599(coin, t0 + 2_000, 3e-7, t0 + 2_200, "pump.amm", sol))
            assertFalse("a 20x single step is not a doubling (9596)", SurvivorFollow9582.onPrint9599(coin, t0 + 3_000, 30e-7, t0 + 3_200, "pump.curve", sol))
            assertEquals(0, fired)
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun aSweepMarkOfAnOlderTradeDoesNotOverwriteANewerPrint() {
        SurvivorFollow9582.resetForTest()
        try {
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            assertFalse(SurvivorFollow9582.onPrint9599(coin, t0 + 1_000, 1.0e-7, t0 + 1_500, "pump.curve", sol))    // the look
            assertFalse(SurvivorFollow9582.onPrint9599(coin, t0 + 2_000, 1.2e-7, t0 + 3_500, "pump.curve", sol))    // trade N
            assertTrue(SurvivorFollow9582.onPrint9599(coin, t0 + 3_000, 2.1e-7, t0 + 4_500, "pump.curve", sol))     // trade M doubles: shadow buy
            // the sweep now finds trade N's row, received before M's print: it is older than the mark that stands
            assertFalse(SurvivorFollow9582.onMark(coin, 1.2e-7 * sol, t0 + 3_500, t0 + 4_700, "pump.curve"))
            val line = SurvivorFollow9582.line()
            assertTrue("the buy is not stopped on the price of the trade before it: $line", line.contains("stopped=0 flat=0 open=1"))
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun aSweepMarkDoesNotShutOutTheNextPrintsAndOneChainSecondIsTakenInArrivalOrder() {
        SurvivorFollow9582.resetForTest()
        try {
            var fired = 0
            SurvivorFollow9582.onReLook = { _, _ -> fired++ }
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            assertFalse(SurvivorFollow9582.onPrint9599(coin, t0 + 1_000, 1.0e-7, t0 + 2_500, "pump.curve", sol))
            // the sweep marks the same price later, on the phone's receipt clock (ahead of the chain's)
            assertFalse(SurvivorFollow9582.onMark(coin, 1.0e-7 * sol, t0 + 2_600, t0 + 2_700, "pump.curve"))
            // the next trade's chain time is BEHIND that receipt time; it is still the newer trade
            assertTrue(SurvivorFollow9582.onPrint9599(coin, t0 + 2_000, 2.5e-7, t0 + 3_500, "pump.curve", sol))
            assertEquals(1, fired)

            val two = "TwoPrintsOneSecond11111111111111111111111pump"
            SurvivorFollow9582.onPublished(two, "QUALIFIED", t0)
            assertFalse(SurvivorFollow9582.onPrint9599(two, t0 + 1_000, 1.0e-7, t0 + 1_400, "pump.curve", sol))
            assertFalse(SurvivorFollow9582.onPrint9599(two, t0 + 3_000, 1.1e-7, t0 + 3_600, "pump.curve", sol))
            assertTrue("the second print of the same chain second", SurvivorFollow9582.onPrint9599(two, t0 + 3_000, 2.5e-7, t0 + 3_650, "pump.curve", sol))
            assertFalse("an older trade arriving late is not a mark", SurvivorFollow9582.onPrint9599(two, t0 + 2_000, 9.0e-7, t0 + 3_700, "pump.curve", sol))
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun aBackFilledHistoryPrintMarksNothing() {
        SurvivorFollow9582.resetForTest()
        try {
            var fired = 0
            SurvivorFollow9582.onReLook = { _, _ -> fired++ }
            SurvivorFollow9582.onPublished(coin, "QUALIFIED", t0)
            // a history page: traded 20 minutes ago, received now. It must not become the coin's look price.
            assertFalse(SurvivorFollow9582.onPrint9599(coin, t0 - 1_200_000, 1.0e-7, t0 + 2_000, "pump.curve", sol))
            assertFalse("the first live print is the look, not a doubling of history", SurvivorFollow9582.onPrint9599(coin, t0 + 2_500, 2.5e-7, t0 + 3_000, "pump.curve", sol))
            assertEquals(0, fired)
            val line = SurvivorFollow9582.line()
            assertTrue(line, line.contains("doublings=0") && line.contains("printMarks9599=1") && line.contains("printStale9599=1"))
            assertTrue(SurvivorFollow9582.PRINT_LIVE_LAG_MS_9599 == 15_000L)
        } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun theTapeFeedsTheFollowListBesideTheSweep() {
        val tape = File("src/main/kotlin/com/lifecyclebot/engine/truth/TradeTape8100.kt").readText()
        assertTrue(tape.contains("SurvivorFollow9582.follows9599(mint, venue)"))
        assertTrue(tape.contains("SurvivorFollow9582.onPrint9599(mint, eventMs, priceSol, recvMs, venue,"))
        val sweep = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue("the sweep still marks coins with no print", sweep.contains("SurvivorFollow9582.onMark(mint9582, mark9582.usd"))
    }
}
