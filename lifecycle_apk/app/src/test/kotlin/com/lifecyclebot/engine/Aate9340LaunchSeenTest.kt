package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchFacts8840
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9340 — owner, 9 Dec: "go much deeper ... lanes actually buying into profitable trade opportunities". Three live runs
 * (9329, 9335, 9339): the launch-edge door (R20: first launch of its creator, snipers under 10 %; +12.75 % on 3,786 paths)
 * passed 0 coins; 1,033 admitted launch decisions in 23 minutes were deferred UNSEEN. The sniper share was unreadable when
 * the create was heard after its first print, when the wallet table filled after the window, when the creator did not buy
 * in the create transaction, and when the 1,500-launch table was full (33,164 prints dropped in 129 minutes).
 */
class Aate9340LaunchSeenTest {
    @Test fun aCreateHeardAfterItsFirstPrintStillAnchorsTheWindow() {
        val f = LaunchFacts8840.Fold8840("", "")
        f.add(100_000, 0.1, 1.0, true, "DEV", "SIGC")          // the create transaction's own buy, heard before the create frame
        f.add(101_000, 1e-8, 1.0, true, "S1", "SIG1")          // 10 % of supply inside 2 s
        assertTrue("no creator yet", f.sniperShare9278("DEV").isNaN())
        assertTrue(f.attach9340("DEV", "SIGC"))
        assertEquals("DEV", f.creator); assertEquals("SIGC", f.createSig)
        assertEquals(10.0, f.sniperShare9278("DEV"), 1e-9)
        assertFalse("another creator is never attached", f.attach9340("OTHER", "SIGX"))
        assertFalse("idempotent", f.attach9340("DEV", "SIGC"))
    }

    @Test fun aTableThatFilledAfterTheWindowStillKnowsItsSnipers() {
        val f = LaunchFacts8840.Fold8840("DEV", "SIGC")
        f.add(100_000, 0.1, 1.0, true, "DEV", "SIGC")
        f.add(101_000, 1e-8, 0.5, true, "S1", "SIG1")          // 5 %
        for (k in 0 until 700) f.add(200_000L + k, 0.1, 0.01, true, "W$k", "T$k")   // overflow two minutes later
        assertEquals(5.0, f.sniperShare9278("DEV"), 1e-9)
        val early = LaunchFacts8840.Fold8840("DEV", "SIGC")
        early.add(100_000, 0.1, 1.0, true, "DEV", "SIGC")
        for (k in 0 until 700) early.add(100_500L, 0.1, 0.01, true, "W$k", "T$k")   // overflow inside the window: unknown
        assertTrue(early.sniperShare9278("DEV").isNaN())
    }

    @Test fun aLiveHeardCreateAnchorsALaunchItsCreatorDidNotBuy() {
        val f = LaunchFacts8840.Fold8840("DEV", "SIGC")
        f.add(130_000, 0.1, 1.0, true, "LATER", "SIG9")        // first print 30 s after the create
        assertTrue("without a live-heard create the window stays unknown", f.sniperShare9278("DEV").isNaN())
        assertEquals(0.0, f.sniperShare9278("DEV", 100_000L), 1e-9)
        assertTrue(LaunchFacts8840.liveAtBirth9340(100_000L, false, 103_000L))
        assertFalse("recovered from chain", LaunchFacts8840.liveAtBirth9340(100_000L, true, 103_000L))
        assertFalse("heard a minute late", LaunchFacts8840.liveAtBirth9340(100_000L, false, 160_000L))
        assertFalse("no chain time", LaunchFacts8840.liveAtBirth9340(0L, false, 103_000L))
    }

    @Test fun wired() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchFacts8840.kt").readText()
        assertTrue(s.contains("if (synchronized(l.fold) { l.fold.attach9340(receipt.creator, receipt.signature) }) { l.prior = receipt.prior; attached9340.incrementAndGet() }"))
        assertTrue(s.contains("if (live.size >= MAX_LIVE) evictDead9340(nowMs)"))
        assertTrue(s.contains("if (nowMs - l.bornMs < 600_000L || l.fold.prints > 3) continue"))
        assertTrue(s.contains("val anchor = if (create != null && create.liveAtBirth9340) create.chainMs else Long.MIN_VALUE"))
        assertTrue("the hour sweep and the early leave retire the same way", s.split("retire9340(m, l, nowMs)").size - 1 == 2)
    }

    @Test fun everyDecisionOnARunnerPickNamesWhatStoppedIt() {
        val a = com.lifecyclebot.engine.truth.CandidateAdmission8136
        assertEquals("ADMIT", a.pickStopKey9341("ADMIT", "SPECIFIC_EDGE_PROVEN_8136", emptyList(), null))
        assertEquals("DEFER_DATA:DATA_INCOMPLETE_DEFER_8136>PRICE_STALE+CRITICAL_ROUTE",
            a.pickStopKey9341("DEFER_DATA", "DATA_INCOMPLETE_DEFER_8136", listOf("PRICE_STALE", "CRITICAL_ROUTE"), null))
        assertEquals("REFUSE:SAFETY_REFUSED_8136>TOP_HOLDER_CONCENTRATION",
            a.pickStopKey9341("REFUSE", "SAFETY_REFUSED_8136", emptyList(), "TOP_HOLDER_CONCENTRATION"))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        assertTrue(s.contains("""if (mode == "LIVE") notePick9341(candidate, d)"""))
        assertTrue(s.contains("pickStops9341{"))
    }

    @Test fun aPickIsNotChargedItsCostTwice() {
        val g = RunnerGrabLane8343
        assertEquals(1.0, g.pickMargin9341(g.EVIDENCE_HUNTER_9240, 1.5), 0.0)
        assertEquals(1.5, g.pickMargin9341("TAPE", 1.5), 0.0)
        assertEquals(1.5, g.pickMargin9341(null, 1.5), 0.0)
        // record +10.4 net -> gross 13.4: at a 9.5 % round trip the old 1.5x test refused, the pick still pays +3.9 % after cost
        assertFalse(com.lifecyclebot.engine.truth.NetEdge8030.entryClears8030(13.4, 9.5, 1.5))
        assertTrue(com.lifecyclebot.engine.truth.NetEdge8030.entryClears8030(13.4, 9.5, g.pickMargin9341(g.EVIDENCE_HUNTER_9240, 1.5)))
        assertFalse("a cost above the whole move still refuses", com.lifecyclebot.engine.truth.NetEdge8030.entryClears8030(13.4, 14.0, 1.0))
    }
}
