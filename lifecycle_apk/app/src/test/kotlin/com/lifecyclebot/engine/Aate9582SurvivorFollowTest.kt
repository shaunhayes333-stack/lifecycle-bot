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
        for ((k, cap) in caps.withIndex()) if (SurvivorFollow9582.onMark(dmr, cap, t0 + (k + 1) * 2 * min, t0 + (k + 1) * 2 * min)) looks++
        // 2588 first; 5100 <2x; 9000 >= 2x2588 (look=9000); 20000 (look=20000); 45000; 100000; 250000; 861000
        assertEquals(6, looks)
        assertEquals(6, fired.size)
        assertTrue(fired.first().startsWith("$dmr#$dmr|1"))
        assertEquals("one shadow buy per doubling, never two open at once: 9000, 45000, 250000, 861000", 4L, counts()[5])
        assertEquals("the first three each passed +200 % on the tape", 3L, counts()[7])
    }

    @Test fun noReLookBelowTwoTimesOrWithoutAFreshPrintAndRateLimitsHold() = fresh { fired ->
        assertFalse(SurvivorFollow9582.triggers9582(1.99, 1.0, 0L))
        assertTrue(SurvivorFollow9582.triggers9582(2.0, 1.0, 60_000L))
        assertFalse("print older than 60 s", SurvivorFollow9582.triggers9582(3.0, 1.0, 60_001L))
        SurvivorFollow9582.onPublished("A", "QUALIFIED", t0)
        SurvivorFollow9582.onMark("A", 1.0, t0 + 1, t0 + 1)
        assertFalse("stale print", SurvivorFollow9582.onMark("A", 2.5, t0 + 2, t0 + 2 + 61_000L))
        assertTrue(SurvivorFollow9582.onMark("A", 2.5, t0 + 3 * min, t0 + 3 * min))
        assertFalse("same coin inside 60 s", SurvivorFollow9582.onMark("A", 6.0, t0 + 3 * min + 10_000L, t0 + 3 * min + 10_000L))
        assertEquals(1L, counts()[4])
        // 20 a minute overall
        for (n in 0 until 30) { SurvivorFollow9582.onPublished("M$n", "READY", t0); SurvivorFollow9582.onMark("M$n", 1.0, t0 + 1, t0 + 1) }
        var ok = 0
        for (n in 0 until 30) if (SurvivorFollow9582.onMark("M$n", 2.0, t0 + 10 * min, t0 + 10 * min)) ok++
        assertEquals(20, ok)
        assertEquals(21, fired.size)
    }

    @Test fun onlyQualifiedOrReadyStartsAFollowAndALookResetsTheLastLookPrice() = fresh {
        SurvivorFollow9582.onPublished("W", "WATCHING", t0)
        assertEquals(0L, counts()[1])
        SurvivorFollow9582.onPublished("Q", "QUALIFIED", t0)
        SurvivorFollow9582.onMark("Q", 1.0, t0 + 1, t0 + 1)
        SurvivorFollow9582.onMark("Q", 1.8, t0 + 2, t0 + 2)
        SurvivorFollow9582.onPublished("Q", "WATCHING", t0 + 3)          // the bot looked at 1.8
        assertFalse("2.5 is under 2x the 1.8 look", SurvivorFollow9582.onMark("Q", 2.5, t0 + 4, t0 + 4))
        assertTrue(SurvivorFollow9582.onMark("Q", 3.6, t0 + 5, t0 + 5))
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
        SurvivorFollow9582.onMark("R", 1.0, t0 + 1, t0 + 1)
        assertTrue(SurvivorFollow9582.onMark("R", 2.2, t0 + min, t0 + min))                    // fill 2.2, level 2.0, gap +10 %
        SurvivorFollow9582.onMark("R", 2.2 * 1.54, t0 + 2 * min, t0 + 2 * min)                    // +54 % >= 50 + 3
        assertEquals(1L, counts()[6])
        SurvivorFollow9582.onMark("R", 2.2 * 0.80, t0 + 3 * min, t0 + 3 * min)                    // rest stopped
        val line = SurvivorFollow9582.lastShadowLineForTest()!!
        assertTrue(line, line.contains("result=WON50_REST_STOPPED") && line.contains("net=16.0") && line.contains("fillGapPct=10.0"))
        assertEquals("a first-half win is not counted as a stop", 0L, counts()[8])
    }

    @Test fun adverseControlADoublingThatDumpsIsALossAtTheStop() = fresh {
        SurvivorFollow9582.onPublished("D", "READY", t0)
        SurvivorFollow9582.onMark("D", 1.0, t0 + 1, t0 + 1)
        assertTrue(SurvivorFollow9582.onMark("D", 2.0, t0 + min, t0 + min))
        SurvivorFollow9582.onMark("D", 1.2, t0 + 2 * min, t0 + 2 * min)
        assertEquals(1L, counts()[8])
        assertTrue(SurvivorFollow9582.lastShadowLineForTest()!!.contains("result=STOPPED net=-18.0"))
    }

    @Test fun capacityIsBoundedAndEvictionNeverDropsACoinAboveItsFirstPrice() = fresh {
        for (n in 0 until SurvivorFollow9582.CAP_9582) { SurvivorFollow9582.onPublished("C$n", "QUALIFIED", t0 + n); SurvivorFollow9582.onMark("C$n", 1.0, t0 + n + 1, t0 + n + 1) }
        SurvivorFollow9582.onMark("C0", 1.5, t0 + 5 * min, t0 + 5 * min)     // the oldest is above its first price
        val later = t0 + 40 * min                                             // all quiet for over 30 minutes
        SurvivorFollow9582.onPublished("NEW", "QUALIFIED", later)
        assertEquals(SurvivorFollow9582.CAP_9582.toLong(), counts()[1])
        assertEquals(1L, counts()[10])
        assertTrue("C0 is kept", SurvivorFollow9582.onMark("C0", 3.1, later + 1, later + 1))
        assertFalse("C1, the oldest dead coin at its first price, went", SurvivorFollow9582.onMark("C1", 9.0, later + 2, later + 2))
        // nothing dead to evict: refused, never grown
        SurvivorFollow9582.resetForTest()
        for (n in 0 until SurvivorFollow9582.CAP_9582) SurvivorFollow9582.onPublished("F$n", "QUALIFIED", t0)
        SurvivorFollow9582.onPublished("OVER", "QUALIFIED", t0 + min)
        assertEquals(SurvivorFollow9582.CAP_9582.toLong(), counts()[1]); assertEquals(1L, counts()[11])
    }

    @Test fun followRowsSurviveARestart() = fresh {
        SurvivorFollow9582.onPublished("P", "QUALIFIED", t0)
        SurvivorFollow9582.onMark("P", 1.0, t0 + 1, t0 + 1)
        val text = SurvivorFollow9582.encode()
        SurvivorFollow9582.resetForTest()
        SurvivorFollow9582.restore(text, t0 + min)
        assertEquals(1L, counts()[1])
        assertTrue(SurvivorFollow9582.onMark("P", 2.0, t0 + 2 * min, t0 + 2 * min))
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
}
