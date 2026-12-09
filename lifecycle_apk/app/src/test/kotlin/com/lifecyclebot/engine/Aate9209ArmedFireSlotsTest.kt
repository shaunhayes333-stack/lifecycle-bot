package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FanoutClock9209
import com.lifecyclebot.engine.truth.FastLane8962
import com.lifecyclebot.engine.truth.FastLaneRetry9054
import com.lifecyclebot.engine.truth.LaunchSniper8748
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.Semaphore

/**
 * V5.0.9209 — owner, 3 Dec: "the bot sees the tokens sees the buys sees the sells sees the potential gains but isnt
 * capitalising. we have to do a deep repair". 2 Dec 12:06 (5.0.9181): 128 armed launch fires, none landed; of 97 that asked
 * the fast lane for a slot, 51 found none. An armed fire now has slots no other event can take; each fire states where its
 * seconds went and the cause under its first refusal; each step of a print's path on the reader thread is timed.
 */
class Aate9209ArmedFireSlotsTest {
    private val s = LaunchSniper8748
    private val wall = 1_800_000_000_000L
    private val mono = 50_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun until(ms: Long) = System.nanoTime() + ms * 1_000_000L

    @Before fun before() { s.resetClocksForTest9025(); FanoutClock9209.resetForTest9209() }
    @After fun after() { s.resetClocksForTest9025(); FanoutClock9209.resetForTest9209() }

    @Test fun anArmedFireTakesAReservedSlotWhenEverySharedSlotIsHeld() = runBlocking {
        val chain = Semaphore(2); val shared = Semaphore(0); val reserve = Semaphore(2)
        val r = FastLaneRetry9054(chain, reserve)
        for (origin in listOf("LAUNCH_RULE_8949", "LAUNCH_AGE_9073")) assertTrue(origin, r.acquire(origin, shared, until(1_000L)) { true })
        assertEquals(0, reserve.availablePermits())
        assertTrue(r.line(), r.line().contains("armedReserve9209{inUse=2 taken=2}"))
        assertFalse("a third fire has neither a reserved nor a shared slot", r.acquire("BASE_BREAKOUT_8995", shared, until(200L)) { true })
        r.release("LAUNCH_RULE_8949", shared)
        assertEquals("the permit goes back to the reserve it came from", 1, reserve.availablePermits())
        assertEquals(0, shared.availablePermits())
        assertFalse("no other event takes the reserve", r.acquire("PUMP_PORTAL_WS", shared, until(200L)) { true })
        assertFalse(r.acquire("STAGE_READ_8950", shared, until(200L)) { true })
        assertFalse(r.acquire("CHAIN_ANSWER_8957", shared, until(200L)) { true })
        assertEquals(1, reserve.availablePermits()); assertEquals(2, chain.availablePermits())
        r.release("LAUNCH_AGE_9073", shared)
        assertEquals(2, reserve.availablePermits()); assertEquals(0, shared.availablePermits())
        assertTrue(r.line(), r.line().contains("armedReserve9209{inUse=0 taken=2}"))
    }

    @Test fun theSharedSlotsStayAnArmedFiresSecondChanceAndEveryPermitReturnsHome() = runBlocking {
        val chain = Semaphore(2); val shared = Semaphore(1); val reserve = Semaphore(1)
        val r = FastLaneRetry9054(chain, reserve)
        assertTrue(r.acquire("LAUNCH_RULE_8949", shared, until(1_000L)) { true })
        assertEquals(0, reserve.availablePermits()); assertEquals(1, shared.availablePermits())
        assertTrue(r.acquire("LAUNCH_RULE_8949", shared, until(1_000L)) { true })
        assertEquals(0, shared.availablePermits())
        r.release("LAUNCH_RULE_8949", shared); r.release("LAUNCH_RULE_8949", shared)
        assertEquals(1, reserve.availablePermits()); assertEquals(1, shared.availablePermits())
    }

    @Test fun aFireThatStopsBeingValidGivesItsReservedSlotBack() = runBlocking {
        val chain = Semaphore(2); val shared = Semaphore(0); val reserve = Semaphore(1)
        val r = FastLaneRetry9054(chain, reserve)
        var asked = 0
        assertFalse(r.acquire("LAUNCH_RULE_8949", shared, until(1_000L)) { asked++ == 0 })
        assertEquals(1, reserve.availablePermits()); assertEquals(0, shared.availablePermits())
        assertTrue(r.line(), r.line().contains("armedReserve9209{inUse=0 taken=1}"))
    }

    @Test fun withoutAReserveTheLeaseIsWhatItWas() = runBlocking {
        val chain = Semaphore(2); val shared = Semaphore(0)
        val r = FastLaneRetry9054(chain)
        assertFalse(r.acquire("LAUNCH_RULE_8949", shared, until(200L)) { true })
        assertFalse(r.line().contains("armedReserve9209"))
        assertEquals(3, FastLane8962.ARMED_SLOTS_9209)
        assertTrue(FastLane8962.statusLine8962().contains("3 more slots are an armed fire's alone (9209)"))
        assertTrue(FastLane8962.statusLine8962().contains("armedReserve9209{inUse="))
    }

    private fun open(id: String, mint: String, offset: Long = 0L) =
        s.openOpportunityForTest9043(id, mint, wall + offset, wall + offset + 2_000L, mono + offset, 20_000L)

    @Test fun eachFireStatesWhereItsSecondsWentAndWhatRefusedIt() {
        // heard 2 s after its trigger's chain time, slot 3 s later, refused on safety, pass returned at 11 s
        open("fire-a", "mintA9209")
        s.noteDispatch9209("fire-a", s.STAGE_SLOT_9209, wall + 3_000L, mono + 3_000L)
        s.noteAdmission9025("mintA9209", "REFUSE", "CANDIDATE_ADMISSION_8136_SAFETY_REFUSED_8136", wall + 8_000L, "EXPRESS", 1L, "fire-a", mono + 8_000L,
            detail = s.traceDetail9209(listOf("net=+4.0", "safety=HARD_BLOCK:Top holder 61%", "structure=STAGE_RUG_PRONE")))
        s.noteAdmission9025("mintA9209", "REFUSE", "CANDIDATE_ADMISSION_8136_STRUCTURAL_RISK_8136", wall + 8_500L, "MOONSHOT", 1L, "fire-a", mono + 8_500L,
            detail = "STAGE_RUG_PRONE")
        s.noteDispatch9209("fire-a", s.STAGE_PASS_END_9209, wall + 9_000L, mono + 9_000L)
        open("fire-b", "mintB9209"); s.noteDispatch9209("fire-b", s.STAGE_NO_SLOT_9209, wall + 5_000L, mono + 5_000L)
        open("fire-c", "mintC9209")
        open("fire-d", "mintD9209")
        s.noteDispatch9209("fire-d", s.STAGE_SLOT_9209, wall + 3_000L, mono + 3_000L)
        s.noteDispatch9209("fire-d", s.STAGE_PASS_END_9209, wall + 9_000L, mono + 9_000L)
        open("fire-e", "mintE9209")
        s.noteDispatch9209("fire-e", s.STAGE_SLOT_9209, wall + 3_000L, mono + 3_000L)
        s.noteCycleExit9209("mintE9209", "RETURNED_BEFORE_LANES", wall + 6_000L, mono + 6_000L)
        s.noteCycleExit9209("mintE9209", "A_LATER_GATE", wall + 7_000L, mono + 7_000L)
        s.noteCycleExit9209("mintA9209", "AFTER_ITS_VERDICT", wall + 9_500L, mono + 9_500L)
        s.noteDispatch9209("no-such-fire", s.STAGE_SLOT_9209, wall, mono)
        val line = s.traceLine9209(wall + 400_000L, mono + 400_000L)
        assertTrue(line, line.contains("fireTrace9209[retained=5 heardAt{n=5 p50=2.0s p90=2.0s}"))
        assertTrue(line, line.contains("slot{got=3 none=1 notAsked=1} slotAt{n=3 p50=5.0s p90=5.0s}"))
        assertTrue(line, line.contains("passEndAt{n=2 p50=11.0s p90=11.0s}"))
        for (k in listOf("NO_SLOT=1", "NOT_DISPATCHED=1", "PASS_RAN_NO_CANDIDATE=1", "CYCLE_EXIT:RETURNED_BEFORE_LANES=1"))
            assertTrue("$k in $line", line.contains(k))
        assertFalse("the first return is the one kept; a judged fire takes none", line.contains("A_LATER_GATE") || line.contains("AFTER_ITS_VERDICT"))
        assertTrue("the cause under the FIRST refusal", line.contains("refusedWhy{SAFETY_REFUSED_8136>HARD_BLOCK:Top holder 61%=1}"))
        assertTrue("the fire clock's own endings are unchanged", s.clockLine9025(wall + 400_000L, mono + 400_000L).contains("NEVER_JUDGED=4"))
    }

    @Test fun thePureReadings() {
        assertEquals("", s.traceDetail9209(listOf("net=+1.0", "regimeCold8546")))
        assertEquals("STAGE_RUG_PRONE_why", s.traceDetail9209(listOf("structure=STAGE_RUG_PRONE_why")))
        assertEquals("CYCLE_EXIT:X", s.neverWhy9209(slot = true, noSlot = false, passEnded = true, exit = "X"))
        assertEquals("PASS_RAN_NO_CANDIDATE", s.neverWhy9209(slot = true, noSlot = false, passEnded = true, exit = ""))
        assertEquals("PASS_NOT_FINISHED", s.neverWhy9209(slot = true, noSlot = false, passEnded = false, exit = ""))
        assertEquals("NO_SLOT", s.neverWhy9209(slot = false, noSlot = true, passEnded = false, exit = ""))
        assertEquals("NOT_DISPATCHED", s.neverWhy9209(slot = false, noSlot = false, passEnded = false, exit = ""))
    }

    @Test fun eachStepOfAPrintIsTimedLargestFirst() {
        val c = FanoutClock9209
        c.add(c.SNIPER, 2_000_000L); c.add(c.SNIPER, 4_000_000L)
        c.add(c.LAUNCH_FACTS, 250_000_000L)
        c.add(c.PARSE, 1_000_000L)
        c.add(-1, 5L); c.add(99, 5L); c.add(c.TAPE, -5L)
        val line = c.line()
        assertTrue(line, line.startsWith("tapeFanout9209{totalMs=257 launchFacts=250ms/n1/max250ms/slow1 sniper=6ms/n2/max4ms/slow0 parse=1ms/n1/max1ms/slow0 "))
        assertTrue(line, line.contains("tape=0ms/n0/max0ms/slow0"))
        val t0 = System.nanoTime()
        assertTrue("a lap returns the next step's start", c.lap(c.MARKS, t0) >= t0)
        assertTrue(c.line().contains("marks=") && c.line().contains("/n1/"))
    }

    @Test fun wired() {
        val bot = src("engine/BotService.kt")
        val lane = bot.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("private fun sealedEntryScore7688")
        assertTrue("the shared slots (25 since 9350)", bot.contains("private val fastLaneSemaphore7277 = java.util.concurrent.Semaphore(com.lifecyclebot.engine.truth.FastLane8962.SHARED_SLOTS_9350)"))
        val slot = lane.indexOf("FastLane8962.noteFire9209(origin, onceKey, first)")
        val pass = lane.indexOf("processTokenCycleTraced8869(mint, cycleCfg8779(cfg), wallet, System.currentTimeMillis())")
        val end = lane.indexOf("FastLane8962.notePassEnd9209(origin, onceKey)")
        assertTrue("slot, then the pass, then its return, before the lease is released", slot in 0 until pass && pass < end && end < lane.indexOf("FastLane8962.release9054"))
        val fast = src("engine/truth/FastLane8962.kt")
        assertTrue(fast.contains("FastLaneRetry9054(chainAnswerSlots, Semaphore(ARMED_SLOTS_9209))"))
        assertTrue(src("engine/OwnershipChain8364.kt").contains("LaunchSniper8748.noteCycleExit9209(mint, gate)"))
        assertTrue(src("engine/truth/CandidateAdmission8136.kt").contains("detail = LaunchSniper8748.traceDetail9209(it.trace),"))
        val tape = src("engine/truth/TradeTape8100.kt").substringAfter("fun launchEvidence8750(").substringBefore("fun note8285(")
        assertEquals("every step of the witnessed route has its lap", 10, Regex("FanoutClock9209\\.lap\\(").findAll(tape).count())
        val helius = src("network/HeliusCurveTape8354.kt").substringAfter("fun onTradeEvent8354(").substringBefore("internal const val CREATE_LINE_PREFIX_8840")
        assertEquals(5, Regex("FanoutClock9209\\.lap\\(").findAll(helius).count())
        assertTrue(src("network/HeliusEnhancedWS.kt").contains("FanoutClock9209.add(com.lifecyclebot.engine.truth.FanoutClock9209.PARSE, parsed9209 - t9208)"))
        val brief = src("engine/DiagnosisBrief8438.kt")
        assertTrue(brief.contains("LaunchSniper8748.traceLine9209()") && brief.contains("FanoutClock9209.line()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 315. An armed fire has its own slots; where a fire's seconds and a print's steps go (9209)"))
    }
}
