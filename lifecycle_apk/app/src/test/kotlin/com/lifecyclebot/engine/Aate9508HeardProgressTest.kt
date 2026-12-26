package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FastLaneClaims9321
import com.lifecyclebot.engine.truth.HeardClock9075
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Scheduling progress through the actual clock/claim owners; no simulated pass counts as a decision. */
@OptIn(ExperimentalCoroutinesApi::class)
class Aate9508HeardProgressTest {
    private val clock = HeardClock9075
    private val t0 = 1_790_000_000_000L
    private val mint = "A".repeat(40)

    @Before fun before() { clock.resetForTest9075() }
    @After fun after() { clock.resetForTest9075() }

    @Test fun aReturnedPreLanePassCanReachItsRealDecisionAtSevenSeconds() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val passes = mutableListOf<Long>()
        var inputsReady = false
        val listener: (HeardClock9075.Nudge9321) -> Unit = { claim ->
            val accepted = owner.launch(scope, dispatcher, "1|HEARD_NUDGE_9079|$mint",
                FastLaneClaims9321.cooldownAfterPass9508(replay = false, heardNudge = true), claim::finish9321) {
                passes += t0 + testScheduler.currentTime
                delay(1_000)
                if (inputsReady) clock.decided9075(claim.mint, t0 + testScheduler.currentTime, 0L)
                completedPass9321()
            }
            if (!accepted) claim.finish9321(false)
        }
        try {
            clock.nudge9079 = listener
            clock.heard9075(mint, t0, "PRINT")
            advanceTimeBy(1_000); clock.pulse9478(listener, t0 + testScheduler.currentTime); runCurrent()
            advanceTimeBy(1_000); runCurrent()
            assertEquals(listOf(t0 + 1_000), passes)
            assertEquals(0L, clock.decidedTotal9075())
            assertNull(clock.timing9087(mint))
            assertEquals("the old sixty-second cooldown cannot swallow the original thirty-second retry", 0, owner.size9321())
            val waiting = clock.waitingDiagnostics9309(1, Long.MAX_VALUE, { t0 + 6_000 }, { 0L }).rows.single()
            assertEquals(t0, waiting.heardAtMs)

            inputsReady = true
            advanceTimeBy(4_000); clock.pulse9478(listener, t0 + testScheduler.currentTime); runCurrent()
            advanceTimeBy(1_000); runCurrent()
            assertEquals(listOf(t0 + 1_000, t0 + 6_000), passes)
            assertEquals(1L, clock.heardTotal9075())
            assertEquals(1L, clock.decidedTotal9075())
            assertArrayEquals(longArrayOf(t0, t0 + 7_000), clock.timing9087(mint))
            clock.pulse9478(listener, t0 + 8_000); runCurrent()
            assertEquals("the actual callback consumes the episode", 2, passes.size)
        } finally { scope.cancel() }
    }

    @Test fun onlyHeardNudgesAndExistingReplaysSkipTheGenericCooldown() {
        assertTrue(FastLaneClaims9321.cooldownAfterPass9508(replay = false, heardNudge = false))
        assertFalse(FastLaneClaims9321.cooldownAfterPass9508(replay = false, heardNudge = true))
        assertFalse(FastLaneClaims9321.cooldownAfterPass9508(replay = true, heardNudge = false))
        assertFalse(FastLaneClaims9321.cooldownAfterPass9508(replay = true, heardNudge = true))
    }

    @Test fun aCompletedPreLanePassCannotMonopoliseFirstAttemptsOrRetryOrder() {
        val mints = listOf("A", "B", "C", "D").map { it.repeat(40) }
        mints.forEachIndexed { index, m -> clock.heard9075(m, t0 - 17_000 + index * 1_000, "PRINT") }
        val calls = mutableListOf<String>()
        clock.nudge9079 = { calls += it.mint; it.finish9321(true) }
        clock.sweep9075(t0, true)
        assertEquals(mints.take(2), calls)
        clock.sweep9075(t0 + 1_000, true)
        assertEquals(mints, calls)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(mints, calls)
        clock.sweep9075(t0 + 3_000, true)
        assertEquals(mints + mints.take(2), calls)
        clock.sweep9075(t0 + 4_000, true)
        assertEquals(mints + mints, calls)
        clock.sweep9075(t0 + 30_000, true)
        assertEquals("each episode has only one fallback", mints + mints, calls)
        assertEquals(4L, clock.heardTotal9075())
        assertEquals(0L, clock.decidedTotal9075())
    }

    @Test fun releasedCompletedPassesKeepTheTwoPerSecondBudget() {
        val calls = mutableListOf<String>()
        val listener: (HeardClock9075.Nudge9321) -> Unit = { calls += it.mint; it.finish9321(true) }
        clock.nudge9079 = listener
        for (index in 0 until 8) clock.heard9075("M".repeat(32) + index, t0, "PRINT")
        clock.pulse9478(listener, t0 + 999)
        assertEquals(0, calls.size)
        clock.pulse9478(listener, t0 + 1_000)
        clock.pulse9478(listener, t0 + 1_250)
        clock.pulse9478(listener, t0 + 1_999)
        assertEquals(2, calls.size)
        clock.pulse9478(listener, t0 + 2_000)
        assertEquals(4, calls.size)
        assertEquals(4, calls.distinct().size)
    }

    @Test fun noDecisionCanRenewTheThirtySecondWindowOrDisappearFromAcceptance() {
        var calls = 0
        clock.nudge9079 = { calls++; it.finish9321(true) }
        clock.heard9075(mint, t0, "CREATE")
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 30_000, true)
        clock.sweep9075(t0 + 30_001, true)
        assertEquals(2, calls)
        assertEquals(1L, clock.heardTotal9075())
        assertEquals(0L, clock.decidedTotal9075())
        assertNull(clock.timing9087(mint))
        val line = clock.line9075(t0 + 30_001)
        assertTrue(line.contains("waitingPast5s=1"))
        assertTrue(line.contains("passed=0 failed=1 lateDecided=0 never=0 waitingPast10s=1"))
        clock.sweep9075(t0 + clock.EXPIRE_MS_9075, true)
        assertTrue(clock.line9075(t0 + clock.EXPIRE_MS_9075).contains(
            "passed=0 failed=1 lateDecided=0 never=1 waitingPast10s=0"))
        assertEquals(2, calls)
    }

    @Test fun completionReleasesOnlyItsOwnClaimAndCannotReplaceAPendingWorker() {
        val claims = mutableListOf<HeardClock9075.Nudge9321>()
        clock.nudge9079 = { claims += it }
        clock.heard9075(mint, t0, "PRINT")
        clock.sweep9075(t0 + 1_000, true)
        val old = claims.single()
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(1, claims.size)
        old.finish9321(true)
        clock.sweep9075(t0 + 5_999, true)
        assertSame("a released pass waits for the original episode's retry rung", old, claims.last())
        clock.sweep9075(t0 + 6_000, true)
        val current = claims.last()
        assertNotSame(old, current)
        old.finish9321(false)
        old.finish9321(true)
        assertTrue(current.current9321(t0 + 6_000))
        clock.sweep9075(t0 + 7_000, true)
        assertEquals(2, claims.size)
        assertEquals(0L, clock.decidedTotal9075())
    }

    @Test fun coalescedWorkStillHasOneOwnerAndRetainsTheChainCapacityLimit() {
        val queue = DecisionCycleQueue9302()
        val key = DecisionCycleQueue9302.Key(mint, 9L, false)
        val active = queue.enter(key, "SUPERVISOR") as DecisionCycleQueue9302.Lease
        assertSame(DecisionCycleQueue9302.Coalesced, queue.enter(key, "CHAIN_ANSWER_8957"))
        assertTrue(queue.retainHeard9479(key))
        assertFalse(queue.retainHeard9479(key.copy(generation = 10L)))
        assertFalse(queue.retainHeard9479(key.copy(paper = true)))
        val wake = requireNotNull(queue.finish(active))
        assertEquals("CHAIN_ANSWER_8957", wake.origin)
        assertTrue(queue.isPending(key, wake.id))
        val replay = queue.enter(key, "COALESCED_CYCLE_9302") as DecisionCycleQueue9302.Lease
        assertTrue(replay.replayed)
        assertFalse(queue.isPending(key, wake.id))
        assertNull(queue.finish(replay))
    }

    @Test fun strictTenSecondsIncludesLateNeverAndEveryWaitingCoin() {
        val actual = clock.figures9508(listOf(0L, 9_999L, 10_000L, 10_500L, clock.NEVER_9075),
            listOf(9_999L, 10_000L, 30_000L))
        assertEquals("n=8 within10s=25% passed=2 failed=5 lateDecided=2 never=1 waitingPast10s=2 pendingUnder10s=1", actual)
        assertEquals("n=0 within10s=- passed=0 failed=0 lateDecided=0 never=0 waitingPast10s=0 pendingUnder10s=0",
            clock.figures9508(emptyList(), emptyList()))
    }

    @Test fun theFiveSecondProjectionAndNeverPolicyRemainUnchanged() {
        assertEquals("n=4 within5s=25% p50=6.0s p90=6.0s never=1 waitingPast5s=1",
            clock.figures9075(listOf(5_000L, 6_000L, clock.NEVER_9075), listOf(4_000L, 6_000L)))
        clock.heard9075(mint, t0, "PRINT")
        clock.decided9075(mint, t0 + 7_000, 0L)
        val line = clock.line9075(t0 + 8_000)
        assertTrue(line.contains("within5s=0% p50=7.0s"))
        assertTrue(line.contains("heardUnder10s9508{n=1 within10s=100% passed=1 failed=0"))
        assertTrue(line.contains("overflowUnknown=0 target=each<10s"))
    }

    @Test fun productionCallerUsesTheTestedPredicateWithoutPublishingADecision() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val method = source.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("private fun sealedEntryScore7688(")
        assertTrue(method.contains("FastLaneClaims9321.cooldownAfterPass9508("))
        assertTrue(method.contains("replayKey9302 != null, heardNudge9321 != null)"))
        assertTrue(method.contains("onFinished = { heardNudge9321?.finish9321(it); curveAnswer9327?.finish(it) }"))
        assertTrue(method.indexOf("if (!completed9302) return@launch") < method.indexOf("completedPass9321()"))
        assertTrue(method.contains("generation9054 != heardNudge9321.generation"))
        assertTrue(method.contains("RuntimeModeAuthority.isPaper() != heardNudge9321.paper"))
        assertFalse(method.contains("decided9075("))
    }

    @Test fun reversedHearingDoesNotEarnEitherBudget() {
        clock.heard9075(mint,t0+50,"CREATE")
        clock.decided9075(mint,t0,0L)
        val line = clock.line9075(t0+500)
        assertTrue(line,line.contains("n=1 within5s=0% p50=- p90=-"))
        assertTrue(line,line.contains("n=1 within10s=0% passed=0 failed=0"))
        assertTrue(line,line.contains("unknownClock=1"))
        assertNull(clock.timingForBuy9496(mint,t0+100,t0+200))
    }

    @Test fun unknownWatchlistTimeCannotCreateAnInstantDecision() {
        clock.decided9075(mint,0L,0L)
        assertFalse(clock.line9075(t0).contains("passed=1"))
        assertNull(clock.timingForBuy9496(mint,t0,t0))
    }

    @Test fun waitingOnlySourceIsIncludedBeforeAnyDecision() {
        clock.heard9075(mint,t0,"OTHER_FEED")
        val line=clock.line9075(t0+10_000L)
        assertTrue(line,line.contains("OTHER_FEED{n=1"))
        assertTrue(line,line.contains("n=1 within10s=0% passed=0 failed=1"))
    }

    @Test fun negativeWaitingAgeIsUnknownNotPending() {
        val line=clock.figures9508(listOf(9_999L,10_000L,-1L),listOf(-2L,4L,10_000L))
        assertTrue(line,line.contains("n=6 within10s=16% passed=1 failed=2"))
        assertTrue(line,line.contains("pendingUnder10s=1 unknownClock=2"))
    }

    @Test fun duplicateFillDoesNotReappearWhenReceiptSetReachesCapacity() {
        clock.heard9075(mint,t0,"PRINT")
        clock.decided9075(mint,t0+1,0L)
        clock.filled9080(mint,t0+2)
        repeat(20_000) { clock.filled9080("X".repeat(35)+it,t0+5) }
        clock.filled9080(mint,t0+10_000)
        val line=clock.fillLine9080()
        assertTrue(line,line.contains("liveFill9080{n=1 "))
        assertTrue(line,line.contains("untimed=20000"))
        assertNull(clock.timingForBuy9496(mint,t0+20_000,t0+21_000))
    }
}
