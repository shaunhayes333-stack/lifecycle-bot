package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SurvivorFollow9582
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9582 (R165) — a qualified coin is followed; a doubling since the last look asks for one ordinary pass and opens a shadow record. */
class Aate9582SurvivorFollowTest {
    private val dmr = "63hc4n3M1wjJCie9Ri1t78971Ky51uH3MBkr1dYBpump"
    private val t0 = 1_797_400_000_000L
    private val min = 60_000L
    private fun counts() = SurvivorFollow9582.countsForTest()   // followed, active, doublings, reLooks, rateLimited, shadowBuys, won50, over200, stopped, flat, evicted, refusedFull
    private fun mark(m: String, px: Double, at: Long, now: Long, venue: String = "pump.curve") = SurvivorFollow9582.onMark(m, px, at, now, venue)
    private fun fresh(block: (MutableList<String>) -> Unit) {
        SurvivorFollow9582.resetForTest()
        val fired = ArrayList<String>()
        SurvivorFollow9582.onReLook = { m, k -> fired.add("$m#$k") }
        try { block(fired) } finally { SurvivorFollow9582.resetForTest() }
    }

    @Test fun theReferenceCoinIsReLookedAtEachDoublingOfItsLastLook() = fresh { fired ->
        SurvivorFollow9582.onPublished(dmr, "QUALIFIED", t0)
        // caps in USD stand in for price: 2588 -> 5100 -> 4660 -> ... -> 861000
        val caps = listOf(2588.0, 5100.0, 4660.0, 9000.0, 20_000.0, 30_000.0, 45_000.0, 100_000.0, 250_000.0, 861_000.0)
        var looks = 0
        for ((k, cap) in caps.withIndex()) if (mark(dmr, cap, t0 + (k + 1) * 2 * min, t0 + (k + 1) * 2 * min)) looks++
        // 2588 first; 5100 <2x; 9000 >= 2x2588 (look=9000); 20000 (look=20000); 45000; 100000; 250000; 861000
        // 5.0.9589: 5100 (1.97x at 4 min) and 30000 (1.5x at 12 min) are early steps as well; the six doublings are unchanged
        assertEquals(6L, counts()[2])
        assertEquals(8, looks)
        assertEquals(8, fired.size)
        assertTrue(fired.first().startsWith("$dmr#$dmr|1"))
        assertEquals("one shadow buy per doubling, never two open at once: 9000, 45000, 250000, 861000", 4L, counts()[5])
        assertEquals("the first three each passed +200 % on the tape", 3L, counts()[7])
    }

    @Test fun noReLookBelowTwoTimesOrWithoutAFreshPrintAndRateLimitsHold() = fresh { fired ->
        assertFalse(SurvivorFollow9582.triggers9582(1.99, 1.0, 0L))
        assertTrue(SurvivorFollow9582.triggers9582(2.0, 1.0, 60_000L))
        assertFalse("print older than 60 s", SurvivorFollow9582.triggers9582(3.0, 1.0, 60_001L))
        SurvivorFollow9582.onPublished("A", "QUALIFIED", t0)
        mark("A", 1.0, t0 + 1, t0 + 1)
        assertFalse("stale print", mark("A", 2.5, t0 + 2, t0 + 2 + 61_000L))
        assertTrue(mark("A", 2.5, t0 + 3 * min, t0 + 3 * min))
        assertFalse("same coin inside 60 s", mark("A", 6.0, t0 + 3 * min + 10_000L, t0 + 3 * min + 10_000L))
        assertEquals(1L, counts()[4])
        // 20 a minute overall
        for (n in 0 until 30) { SurvivorFollow9582.onPublished("M$n", "READY", t0); mark("M$n", 1.0, t0 + 1, t0 + 1) }
        var ok = 0
        for (n in 0 until 30) if (mark("M$n", 2.0, t0 + 10 * min, t0 + 10 * min)) ok++
        assertEquals(20, ok)
        assertEquals(21, fired.size)
    }

    @Test fun onlyQualifiedOrReadyStartsAFollowAndALookResetsTheLastLookPrice() = fresh {
        SurvivorFollow9582.onPublished("W", "WATCHING", t0)
        assertEquals(0L, counts()[1])
        SurvivorFollow9582.onPublished("Q", "QUALIFIED", t0)
        mark("Q", 1.0, t0 + 1, t0 + 1)
        mark("Q", 1.8, t0 + 2, t0 + 2)
        SurvivorFollow9582.onPublished("Q", "WATCHING", t0 + 3)          // the bot looked at 1.8
        assertFalse("2.5 is under 2x the 1.8 look", mark("Q", 2.5, t0 + 4, t0 + 4))
        assertTrue(mark("Q", 3.6, t0 + 5, t0 + 5))
    }

    @Test fun shadowExitIsHalfAtFiftyHalfAtTwoHundredFifteenStopCostOnEveryLeg() {
        assertEquals(125.0, SurvivorFollow9582.net9582(true, 203.0, 3.0), 1e-9)
        assertEquals(16.0, SurvivorFollow9582.net9582(true, -15.0, 3.0), 1e-9)
        assertEquals(-18.0, SurvivorFollow9582.net9582(false, -40.0, 3.0), 1e-9)
        assertEquals(-8.0, SurvivorFollow9582.net9582(false, -5.0, 3.0), 1e-9)
        assertEquals(0.5 * 50 + 0.5 * (20.0 - 3.0), SurvivorFollow9582.net9582(true, 20.0, 3.0), 1e-9)
    }

    @Test fun aShadowBuyIsGradedOnTheMarksInOrderTargetBeforeStop() = fresh {
        SurvivorFollow9582.onPublished("R", "QUALIFIED", t0)
        mark("R", 1.0, t0 + 1, t0 + 1)
        assertTrue(mark("R", 2.2, t0 + min, t0 + min))                    // fill 2.2, level 2.0, gap +10 %
        mark("R", 2.2 * 1.54, t0 + 2 * min, t0 + 2 * min)                    // +54 % >= 50 + 3
        assertEquals(1L, counts()[6])
        mark("R", 2.2 * 0.80, t0 + 3 * min, t0 + 3 * min)                    // rest stopped
        val line = SurvivorFollow9582.lastShadowLineForTest()!!
        assertTrue(line, line.contains("result=WON50_REST_STOPPED") && line.contains("net=16.0") && line.contains("fillGapPct=10.0"))
        assertEquals("a first-half win is not counted as a stop", 0L, counts()[8])
    }

    @Test fun adverseControlADoublingThatDumpsIsALossAtTheStop() = fresh {
        SurvivorFollow9582.onPublished("D", "READY", t0)
        mark("D", 1.0, t0 + 1, t0 + 1)
        assertTrue(mark("D", 2.0, t0 + min, t0 + min))
        mark("D", 1.2, t0 + 2 * min, t0 + 2 * min)
        assertEquals(1L, counts()[8])
        assertTrue(SurvivorFollow9582.lastShadowLineForTest()!!.contains("result=STOPPED net=-18.0"))
    }

    @Test fun capacityIsBoundedAndEvictionNeverDropsACoinAboveItsFirstPrice() = fresh {
        for (n in 0 until SurvivorFollow9582.CAP_9582) { SurvivorFollow9582.onPublished("C$n", "QUALIFIED", t0 + n); mark("C$n", 1.0, t0 + n + 1, t0 + n + 1) }
        mark("C0", 1.5, t0 + 5 * min, t0 + 5 * min)     // the oldest is above its first price
        val later = t0 + 40 * min                                             // all quiet for over 30 minutes
        SurvivorFollow9582.onPublished("NEW", "QUALIFIED", later)
        assertEquals(SurvivorFollow9582.CAP_9582.toLong(), counts()[1])
        assertEquals(1L, counts()[10])
        assertTrue("C0 is kept", mark("C0", 3.1, later + 1, later + 1))
        assertFalse("C1, the oldest dead coin at its first price, went", mark("C1", 9.0, later + 2, later + 2))
        // nothing dead to evict: refused, never grown
        SurvivorFollow9582.resetForTest()
        for (n in 0 until SurvivorFollow9582.CAP_9582) SurvivorFollow9582.onPublished("F$n", "QUALIFIED", t0)
        SurvivorFollow9582.onPublished("OVER", "QUALIFIED", t0 + min)
        assertEquals(SurvivorFollow9582.CAP_9582.toLong(), counts()[1]); assertEquals(1L, counts()[11])
    }

    @Test fun followRowsSurviveARestart() = fresh {
        SurvivorFollow9582.onPublished("P", "QUALIFIED", t0)
        mark("P", 1.0, t0 + 1, t0 + 1)
        val text = SurvivorFollow9582.encode()
        SurvivorFollow9582.resetForTest()
        SurvivorFollow9582.restore(text, t0 + min)
        assertEquals(1L, counts()[1])
        assertTrue(mark("P", 2.0, t0 + 2 * min, t0 + 2 * min))
        assertNull(SurvivorFollow9582.mintAt(SurvivorFollow9582.CAP_9582))
    }

    @Test fun theModuleHoldsNoOrderAuthorityAndTheReLookIsAnOrdinaryPass() {
        fun src(p: String) = sequenceOf("src/main/kotlin/com/lifecyclebot/$p", "app/src/main/kotlin/com/lifecyclebot/$p").map(::File).first { it.exists() }.readText()
        val own = src("engine/truth/SurvivorFollow9582.kt")
        for (banned in listOf("Executor", "requestBuy", "doBuy", "FinalDecisionGate", "LiveTicket", "TradeAuthorizer", "WalletManager"))
            assertFalse("the follow list never reaches $banned", own.contains(banned))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("dispatchArmed9054(mint, com.lifecyclebot.engine.truth.SurvivorFollow9582.ORIGIN_9582, reLookKey)"))
        assertFalse("the heard clock is not restarted", own.contains("HeardClock"))
        val tick = src("engine/truth/ForwardReturnLabeler7731.kt").substringAfter("SurvivorFollow9582.expire(nowMs)").substringBefore("SURVIVOR_FOLLOW_TICK_FAILED_9582")
        assertTrue("marks come only from evidence already held", tick.contains("NativePriceEvidence9062.markFor(mint9582, nowMs)") && !tick.contains("typedMark8386"))
    }

    // V5.0.9583 — the phone's 17 Dec 02:43 rows: CYygHcUZ 8.0e-9 then 2.9e-6 six seconds later; 7DMvMgPF bought 3.32e-6, "stopped" 0.7 s later at 2.48e-6.
    @Test fun aPriceFromAnotherVenueIsNeitherADoublingNorAStop() = fresh { fired ->
        SurvivorFollow9582.onPublished("V", "QUALIFIED", t0)
        mark("V", 8.0e-9, t0 + 1_000L, t0 + 1_000L, "pump.curve")
        assertFalse("366x on another venue six seconds later is not a doubling", mark("V", 2.9e-6, t0 + 7_000L, t0 + 7_000L, "PoolA11111111111111111111111111111111"))
        assertEquals(0, fired.size); assertEquals(0L, counts()[2]); assertEquals(1L, SurvivorFollow9582.venueCountsForTest()[0])
        assertTrue("its own venue still triggers", mark("V", 1.7e-8, t0 + 20_000L, t0 + 20_000L, "pump.curve"))
        mark("V", 1.2e-8, t0 + 21_000L, t0 + 21_000L, "PoolA11111111111111111111111111111111")     // -29 % on the other venue
        assertEquals("no stop from the other venue", 0L, counts()[8])
        assertTrue(SurvivorFollow9582.section().contains("venue=pump.curve"))
    }

    @Test fun aCoinWhoseVenueWentSilentMovesToTheOneThatPrintsAndStartsANewLook() = fresh { fired ->
        SurvivorFollow9582.onPublished("G", "READY", t0)
        mark("G", 1.0, t0 + 1_000L, t0 + 1_000L, "pump.curve")
        assertTrue(mark("G", 2.0, t0 + 30_000L, t0 + 30_000L, "pump.curve"))                        // shadow buy open at 2.0
        val pool = "PoolB22222222222222222222222222222222"
        assertFalse("the move itself is not a doubling", mark("G", 9.0, t0 + 30_000L + 61_000L, t0 + 30_000L + 61_000L, pool))
        val v = SurvivorFollow9582.venueCountsForTest(); assertEquals(1L, v[1]); assertEquals(1L, v[2])
        val line = SurvivorFollow9582.lastShadowLineForTest()!!
        assertTrue(line, line.contains("result=VENUE_CHANGED net=-3.0"))                              // closed at its last own-venue price, cost only
        assertEquals("no stop, no win booked from the other venue", 0L, counts()[8] + counts()[6])
        // 5.0.9589: 1.89x the new venue's look inside 15 minutes is an early step; it is still not a doubling
        assertTrue("under 2x the new venue's look: an early step only", mark("G", 17.0, t0 + 4 * min, t0 + 4 * min, pool))
        assertEquals("no doubling counted from the early step", 1L, counts()[2])
        assertTrue("2x the look taken on the new venue", mark("G", 18.0, t0 + 6 * min, t0 + 6 * min, pool))
        assertEquals(2L, counts()[2])
        assertEquals(3, fired.size)
    }

    @Test fun theVenueSurvivesARestartAndAnOlderSavedRowStillLoads() = fresh { _ ->
        SurvivorFollow9582.onPublished("S", "QUALIFIED", t0)
        mark("S", 1.0, t0 + 1_000L, t0 + 1_000L, "pump.curve")
        val text = SurvivorFollow9582.encode()
        assertTrue(text, text.trim().endsWith("|pump.curve"))
        SurvivorFollow9582.resetForTest()
        SurvivorFollow9582.restore(text + "OLD|$t0|1.0|1.0|1.0|1.0|${t0 + 1_000L}|0\n", t0 + min)
        assertFalse("another venue inside 60 s of the saved print", mark("S", 5.0, t0 + 30_000L, t0 + 30_000L, "PoolC33333333333333333333333333333333"))
        assertTrue("a 9582 row with no venue takes its first venue", mark("OLD", 2.0, t0 + 2 * min, t0 + 2 * min, "pump.curve"))
    }
}
