package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import com.lifecyclebot.engine.truth.LaunchFacts8840
import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.NetEdge8030
import com.lifecyclebot.engine.truth.ShadowPersist8355
import com.lifecyclebot.network.PumpLocalProof9117
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** V5.0.9729 — what was moved, packed or skipped to save memory gives back exactly what it was given. */
class Aate9729KeptExactTest {
    private fun src(rel: String): String =
        listOf("src/main/kotlin/com/lifecyclebot/$rel", "app/src/main/kotlin/com/lifecyclebot/$rel").map(::File).first { it.exists() }.readText()

    @Test fun anUnansweredSellHoldsTheDirectRouteTwoSecondsAndARealMissStillHoldsItLonger() {
        val now = 1_000_000L
        PumpLocalProof9117.noteSellUnanswered9729("Unanswered9729pump", now)
        assertFalse(PumpLocalProof9117.sellEligible9206("Unanswered9729pump", now + 1_999L))
        assertTrue(PumpLocalProof9117.sellEligible9206("Unanswered9729pump", now + 2_000L))
        PumpLocalProof9117.noteSellMiss9206("Missed9729pump", noRoute = false, nowMs = now)
        PumpLocalProof9117.noteSellUnanswered9729("Missed9729pump", now)
        assertFalse("a no-answer never shortens a real miss", PumpLocalProof9117.sellEligible9206("Missed9729pump", now + 2_000L))
    }

    @Test fun aFullPairBookDropsItsOldestPairs() {
        val b = QuoteTruth8952.PairBook9729()
        assertNull(b.put("base1", "quoteA")); assertNull(b.put("base2", "quoteB")); assertNull(b.put("base3", "quoteA"))
        assertEquals("quoteA", b.put("base1", "quoteB"))   // written again: now the newest
        assertEquals("quoteB", b.putIfAbsent("base2", "quoteA"))
        b.dropOldest(1)
        assertNull("base2 was the oldest", b["base2"])
        assertEquals(mapOf("base1" to "quoteB", "base3" to "quoteA"), b.rows().toMap())
        b.dropOldest(9); assertEquals(0, b.size)
    }

    @Test fun aCreatorsThreeCountsComeBackAsGiven() {
        val d = LaunchFacts8840.DevHistory8840
        for (t in listOf(Triple(0, 0, 0), Triple(1, 0, 1), Triple(913, 12, 700), Triple(2_097_151, 2_097_151, 2_097_151)))
            assertEquals(t, d.unpack9729(d.pack9729(t.first, t.second, t.third)))
        assertEquals("a count past the field stops at it and never spills into the next", Triple(5, 2_097_151, 3), d.unpack9729(d.pack9729(5, 9_999_999, 3)))
    }

    @Test fun aReplayPathIsWrittenAndReadBitForBit() {
        val x = LaunchReplay8744.Path8748(longArrayOf(0L, 7L, 900L), doubleArrayOf(2.8e-8, Double.NaN, 1.0 / 3.0),
            booleanArrayOf(true, false, true), booleanArrayOf(false, true, true), 2, doubleArrayOf(0.1, 0.2, 0.3), intArrayOf(4, -1, 9), 1_798_000_000_000L)
        val bare = LaunchReplay8744.Path8748(longArrayOf(), doubleArrayOf(), booleanArrayOf(), booleanArrayOf(), 0)
        val out = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(out).use { LabProcess8906.writePath9729(it, x); LabProcess8906.writePath9729(it, bare) }
        val i = java.io.DataInputStream(java.io.ByteArrayInputStream(out.toByteArray()))
        val a = LabProcess8906.readPath9729(i); val b = LabProcess8906.readPath9729(i)
        assertArrayEquals(x.t, a.t)
        assertArrayEquals(x.p.map { it.toRawBits() }.toLongArray(), a.p.map { it.toRawBits() }.toLongArray())
        assertTrue(x.buy.contentEquals(a.buy) && x.live.contentEquals(a.live))
        assertTrue(x.sol!!.contentEquals(a.sol!!)); assertArrayEquals(x.wallet, a.wallet)
        assertEquals(x.spikes, a.spikes); assertEquals(x.bornMs, a.bornMs)
        assertEquals(0, b.t.size); assertNull(b.sol); assertNull(b.wallet); assertEquals(-1, i.read())
    }

    @Test fun onlyAFinishedPositionsEntryLeavesMemory() {
        val day = EntryStrategySnapshot6450.ABSENT_AGE_MS_9729; val now = 10L * day; val e = EntryStrategySnapshot6450
        assertTrue(e.over9729(Lifecycle.CLOSED, true, false, now, now))
        assertFalse("an open one stays however old", e.over9729(Lifecycle.OPEN, true, false, 1L, now))
        assertTrue(e.over9729(null, true, false, now - day, now))
        assertFalse("the mint is still held", e.over9729(null, true, true, now - day, now))
        assertFalse("the book has not loaded", e.over9729(null, false, false, now - day, now))
        assertFalse("entered today", e.over9729(null, true, false, now - day + 1L, now))
        assertFalse("no entry time", e.over9729(null, true, false, 0L, now))
    }

    @Test fun theShortNumberPrinterAgreesWithTheExactOne() {
        val r = java.util.Random(9729L)
        repeat(20_000) {
            val v = (r.nextDouble() - 0.5) * Math.pow(10.0, r.nextInt(9).toDouble() - 3.0); val places = r.nextInt(5)
            assertEquals("$v/$places", java.math.BigDecimal.valueOf(v).setScale(places, java.math.RoundingMode.HALF_UP).toPlainString(), NetEdge8030.fixed8949(v, places))
        }
        assertEquals("0.0", NetEdge8030.fixed8949(-0.04, 1)); assertEquals("-0.0", NetEdge8030.fixedSigned9729(-0.04, 1))
        assertEquals("0.3", NetEdge8030.fixed8949(0.25, 1)); assertEquals("NaN", NetEdge8030.fixed8949(Double.NaN, 1))
    }

    @Test fun timeNobodyLookedIsNotALostPrice() {
        val lost = 10 * 60_000L; val at = 50_000_000L
        assertFalse(ShadowPersist8355.unwatched9729(at, at + 30_000L, lost))
        assertTrue(ShadowPersist8355.unwatched9729(at, at + lost / 2, lost))
        // held ten minutes, then looked at: the window starts again there, exactly as after a restart
        val now = at + lost
        assertTrue("without the look rule it was lost at once", ShadowPersist8355.lostMark8418(at, 0L, now, lost))
        assertFalse(ShadowPersist8355.lostMark8418(at, now, now, lost))
        // looked at every 30 s and still no price for the whole window: lost, as before
        assertTrue(ShadowPersist8355.lostMark8418(at, at, at + lost, lost))
        // the job that follows an open pick's price is held 30 s at most, whatever the memory pressure
        assertEquals(30_000L, LiveFirst9269.pathGapMs9453("CRITICAL", 5_000L))
        val bs = src("engine/BotService.kt")
        assertTrue(bs.contains("LiveFirst9269.mayRunPath9453(\"SHADOW_PATH_9729\", 5_000L)) dispatchShadowEvidenceTicks8372(tokenStatesCopy, pathOnly9729 = true)"))
        assertTrue("a path run opens nothing", bs.contains("if (!pathOnly9729) try { com.lifecyclebot.engine.truth.MemeStrategies8546.tick8546("))
    }

    @Test fun aBuyIsBoundToTheOpinionItsLaneWasActingOnAndNeverToALaterOne() {
        val c = com.lifecyclebot.engine.cortex.Cortex7885
        assertTrue(c.hotRead9729(100_000L, 100_000L)); assertTrue(c.hotRead9729(100_000L, 130_000L))
        assertFalse("too old to be this buy's read", c.hotRead9729(100_000L, 130_001L))
        assertFalse("a read from after the decision", c.hotRead9729(100_001L, 100_000L))
        assertFalse("a read finished after the fill still teaches nothing", c.readBindable8187(5_001L, 5_000L))
    }
}
