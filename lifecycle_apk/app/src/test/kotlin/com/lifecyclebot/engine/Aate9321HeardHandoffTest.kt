package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FastLaneClaims9321
import com.lifecyclebot.engine.truth.FastLaneRetry9054
import com.lifecyclebot.engine.truth.HeardClock9075
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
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

/** Actual heard and fast-lane owners under refusal, queued cancellation and lifecycle changes. */
@OptIn(ExperimentalCoroutinesApi::class)
class Aate9321HeardHandoffTest {
    private val clock = HeardClock9075
    private val t0 = 1_790_000_000_000L
    private val mint = "A".repeat(40)
    @Before fun before() { clock.resetForTest9075() }
    @After fun after() { clock.resetForTest9075() }

    private fun claim(at: Long = t0 + 1_000): HeardClock9075.Nudge9321 {
        var found: HeardClock9075.Nudge9321? = null
        clock.nudge9079 = { found = it }
        clock.heard9075(mint, t0, "PRINT")
        clock.sweep9075(at, true)
        return requireNotNull(found)
    }

    @Test fun refusalRetriesTheSameHeardEpisodeWithoutInventingAFirstDecision() {
        val claims = mutableListOf<HeardClock9075.Nudge9321>()
        clock.nudge9079 = { claims += it; it.finish9321(false) }
        clock.heard9075(mint, t0, "PRINT")
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(listOf(mint), claims.map { it.mint })
        clock.sweep9075(t0 + 6_000, true)
        assertEquals(listOf(mint, mint), claims.map { it.mint })
        assertNotSame(claims[0], claims[1])
        assertEquals(1L, clock.heardTotal9075())
        assertEquals(0L, clock.decidedTotal9075())
        assertNull(clock.timing9087(mint))
        val row = clock.waitingDiagnostics9309(1, Long.MAX_VALUE, { t0 + 6_000 }, { 0L }).rows.single()
        assertEquals(t0, row.heardAtMs)
        assertTrue("attempt marker remains an attempt, not an acknowledgement", row.nudgeMarkerPresent)
    }

    @Test fun aThrowingListenerReleasesOnlyTheUnperformedAttempt() {
        var attempts = 0
        clock.nudge9079 = { attempts++; throw IllegalStateException("controlled refusal") }
        clock.heard9075(mint, t0, "CREATE")
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(1, attempts)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals(2, attempts)
        assertEquals(0L, clock.decidedTotal9075())
    }

    @Test fun aPendingHandoffCoalescesUntilItsActualPassAcknowledges() {
        val first = claim()
        var repeated = 0
        clock.nudge9079 = { repeated++ }
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(0, repeated)
        assertTrue(first.current9321(t0 + 2_000))
        first.finish9321(true)
        clock.sweep9075(t0 + 3_000, true)
        assertEquals(0, repeated)
        clock.sweep9075(t0 + 6_000, true)
        assertEquals("a returned pre-lane pass leaves the original episode eligible", 1, repeated)
        assertFalse(first.current9321(t0 + 6_000))
        assertEquals(0L, clock.decidedTotal9075())
        assertNull(clock.timing9087(mint))
    }

    @Test fun lateCompletionCannotRetireTheSingleReplacementOrCreateAThirdClaim() {
        val first = claim()
        first.finish9321(false)
        var replacement: HeardClock9075.Nudge9321? = null
        clock.nudge9079 = { replacement = it }
        clock.sweep9075(t0 + 2_000, true)
        assertNull(replacement)
        clock.sweep9075(t0 + 6_000, true)
        val second = requireNotNull(replacement)
        first.finish9321(true)
        first.finish9321(false)
        assertTrue(second.current9321(t0 + 6_000))
        second.finish9321(false)
        replacement = null
        clock.sweep9075(t0 + 30_000, true)
        assertNull("the acknowledged fallback exhausts the clock-owned retry budget", replacement)
    }

    @Test fun theActualFirstLaneCallbackStillOwnsTheDecisionClock() {
        val request = claim()
        clock.decided9075(mint, t0 + 2_000, t0)
        assertFalse(request.current9321(t0 + 2_000))
        request.finish9321(false)
        var later = 0
        clock.nudge9079 = { later++ }
        clock.sweep9075(t0 + 3_000, true)
        assertEquals(0, later)
        assertEquals(1L, clock.decidedTotal9075())
        assertArrayEquals(longArrayOf(t0, t0 + 2_000), clock.timing9087(mint))
    }

    @Test fun expiryRemainsNeverEvenWhenAQueuedClaimAcknowledgesLater() {
        val request = claim()
        clock.sweep9075(t0 + clock.EXPIRE_MS_9075, true)
        request.finish9321(true)
        assertFalse(request.current9321(t0 + clock.EXPIRE_MS_9075))
        assertEquals(0L, clock.decidedTotal9075())
        assertNull(clock.timing9087(mint))
        assertTrue(clock.line9075(t0 + clock.EXPIRE_MS_9075).contains("never=1"))
    }

    @Test fun retriesKeepTheOriginalOneToThirtySecondWindow() {
        var calls = 0
        clock.nudge9079 = { calls++; it.finish9321(false) }
        clock.heard9075(mint, t0, "PRINT")
        clock.sweep9075(t0 + 999, true)
        assertEquals(0, calls)
        clock.sweep9075(t0 + 1_000, true)
        clock.sweep9075(t0 + 30_000, true)
        assertEquals(2, calls)
        clock.sweep9075(t0 + 30_001, true)
        assertEquals(2, calls)
    }

    @Test fun anOutstandingClaimCannotRenewItsHeardDeadline() {
        val request = claim()
        assertFalse(request.current9321(t0 - 1))
        assertFalse(request.current9321(t0 + 999))
        assertTrue(request.current9321(t0 + 1_000))
        assertTrue(request.current9321(t0 + 30_000))
        assertFalse(request.current9321(t0 + 30_001))
    }

    @Test fun refusedDispatchesStillUseOnlyTwoSlotsPerSweepAndTheExistingPriority() {
        val old = "B".repeat(40)
        val next = "C".repeat(40)
        clock.heard9075(old, t0 - 17_000, "PRINT")
        clock.heard9075(next, t0 - 16_000, "PRINT")
        clock.heard9075(mint, t0 - 4_000, "CREATE")
        val calls = mutableListOf<String>()
        clock.nudge9079 = { calls += it.mint; it.finish9321(false) }
        clock.sweep9075(t0, true)
        assertEquals(listOf(mint, old), calls)
        clock.sweep9075(t0 + 1_000, true)
        assertEquals("the unattempted mint retains coverage before a retry is due", listOf(mint, old, next), calls)
        clock.sweep9075(t0 + 3_000, true)
        assertEquals(listOf(mint, old, next, old, mint), calls)
    }

    @Test fun refusedOlderClaimsCannotMonopolizeEligibleFirstAttemptsAndResumeAfterCoverage() {
        val mints = listOf("A", "B", "C", "D").map { it.repeat(40) }
        mints.forEachIndexed { i, m -> clock.heard9075(m, t0 - 17_000 + i * 1_000, "PRINT") }
        val calls = mutableListOf<String>()
        clock.nudge9079 = { calls += it.mint; it.finish9321(false) }
        clock.sweep9075(t0, true)
        assertEquals(mints.take(2), calls)
        clock.sweep9075(t0 + 1_000, true)
        assertEquals(mints, calls)
        clock.sweep9075(t0 + 2_000, true)
        assertEquals(mints, calls)
        clock.sweep9075(t0 + 3_000, true)
        assertEquals(mints + mints.take(2), calls)
        assertEquals(4L, clock.heardTotal9075())
        assertEquals(0L, clock.decidedTotal9075())
    }

    @Test fun listenerRunsOutsideTheMintTransitionLock() {
        val done = CountDownLatch(1)
        var worker: Thread? = null
        clock.heard9075(mint, t0, "PRINT")
        clock.nudge9079 = { request ->
            worker = thread { clock.decided9075(mint, t0 + 1_500, t0); done.countDown() }
            assertTrue(done.await(1, TimeUnit.SECONDS))
            request.finish9321(true)
        }
        clock.sweep9075(t0 + 1_000, true)
        worker?.join(1_000)
        assertEquals(0L, done.count)
        assertEquals(1L, clock.decidedTotal9075())
    }

    @Test fun priorEpisodeCompletionCannotAffectANewClockWithTheSameMint() {
        val old = claim()
        clock.resetForTest9075()
        val fresh = claim()
        old.finish9321(false)
        old.finish9321(true)
        assertTrue(fresh.current9321(t0 + 2_000))
        assertFalse(old.current9321(t0 + 2_000))
    }

    @Test fun aCancelledScopeBeforeBodyEntryReleasesTheClaimAndAcknowledgesNoPass() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val parent = SupervisorJob().also { it.cancel() }
        val owner = FastLaneClaims9321()
        val acks = mutableListOf<Boolean>()
        var ran = 0
        assertTrue(owner.launch(CoroutineScope(parent + dispatcher), dispatcher, "key", true, acks::add) { ran++; completedPass9321() })
        runCurrent()
        assertEquals(0, ran)
        assertEquals(listOf(false), acks)
        assertEquals(0, owner.size9321())
    }

    @Test fun cancellationAfterSchedulingButBeforeDispatchAlsoReleasesItsClaim() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val acks = mutableListOf<Boolean>()
        assertTrue(owner.launch(scope, dispatcher, "key", true, acks::add) { completedPass9321() })
        assertEquals(1, owner.size9321())
        scope.cancel(); runCurrent()
        assertEquals(listOf(false), acks)
        assertEquals(0, owner.size9321())
    }

    @Test fun cancellationWhileWaitingForTheExistingSemaphoreDoesNotConsumeWork() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val shared = Semaphore(0)
        val retry = FastLaneRetry9054(Semaphore(2), monotonicNs = { testScheduler.currentTime * 1_000_000L })
        val acks = mutableListOf<Boolean>()
        try {
            owner.launch(scope, dispatcher, "key", true, acks::add) {
                if (retry.acquire("HEARD_NUDGE_9079", shared, 3_000_000_000L) { true }) {
                    try { completedPass9321() } finally { retry.release("HEARD_NUDGE_9079", shared) }
                }
            }
            runCurrent()
            assertTrue(retry.line().contains("waiting=1"))
            scope.cancel(); runCurrent()
            assertTrue(retry.line().contains("waiting=0"))
            assertEquals(0, shared.availablePermits())
            assertEquals(listOf(false), acks)
            assertEquals(0, owner.size9321())
        } finally { scope.cancel() }
    }

    @Test fun aCoalescedOrRefusedPassDoesNotCreateTheSixtySecondCooldown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val acks = mutableListOf<Boolean>()
        try {
            owner.launch(scope, dispatcher, "key", true, acks::add) { /* existing cycle owner refused this pass */ }
            runCurrent()
            assertEquals(listOf(false), acks)
            assertTrue(owner.launch(scope, dispatcher, "key", true, acks::add) {})
            runCurrent()
            assertEquals(listOf(false, false), acks)
        } finally { scope.cancel() }
    }

    @Test fun anActualReturnedPassRetainsExactlyTheExistingSixtySecondCooldown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val acks = mutableListOf<Boolean>()
        try {
            owner.launch(scope, dispatcher, "key", true, acks::add) { completedPass9321() }
            runCurrent()
            assertEquals(listOf(true), acks)
            assertFalse(owner.launch(scope, dispatcher, "key", true) {})
            advanceTimeBy(59_999); runCurrent()
            assertEquals(1, owner.size9321())
            advanceTimeBy(1); runCurrent()
            assertEquals(0, owner.size9321())
            assertTrue(owner.launch(scope, dispatcher, "key", true) {})
            runCurrent()
        } finally { scope.cancel() }
    }

    @Test fun cancellingTheCooldownChildReleasesTheCompletedClaimOnce() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val acks = mutableListOf<Boolean>()
        owner.launch(scope, dispatcher, "key", true, acks::add) { completedPass9321() }
        runCurrent()
        assertEquals(1, owner.size9321())
        scope.cancel(); runCurrent()
        assertEquals(0, owner.size9321())
        assertEquals(listOf(true), acks)
    }

    @Test fun aCompletedFirstPassSurvivesCancellationOfTheOptionalFollowup() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val acks = mutableListOf<Boolean>()
        owner.launch(scope, dispatcher, "key", true, acks::add) { completedPass9321(); delay(1_500) }
        runCurrent()
        scope.cancel(); runCurrent()
        assertEquals(listOf(true), acks)
        assertEquals(0, owner.size9321())
    }

    @Test fun rejectingADuplicateKeyCannotReleaseOrAcknowledgeTheActiveOwner() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val first = mutableListOf<Boolean>()
        val duplicate = mutableListOf<Boolean>()
        try {
            assertTrue(owner.launch(scope, dispatcher, "generation1|mint", true, first::add) { delay(100) })
            assertFalse(owner.launch(scope, dispatcher, "generation1|mint", true, duplicate::add) { completedPass9321() })
            assertEquals(1, owner.size9321())
            assertTrue(duplicate.isEmpty())
            advanceTimeBy(100); runCurrent()
            assertEquals(listOf(false), first)
            assertEquals(0, owner.size9321())
        } finally { scope.cancel() }
    }

    @Test fun aNewLifecycleCanRetryTheSameHeardEpisodeAfterOldScopeCancellation() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val oldScope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        val old = claim()
        owner.launch(oldScope, dispatcher, "old|$mint", true, old::finish9321) { completedPass9321() }
        oldScope.cancel(); runCurrent()
        assertFalse(old.current9321(t0 + 2_000))
        var fresh: HeardClock9075.Nudge9321? = null
        clock.nudge9079 = { fresh = it }
        clock.sweep9075(t0 + 2_000, true)
        assertNull(fresh)
        clock.sweep9075(t0 + 6_000, true)
        val next = requireNotNull(fresh)
        assertTrue(next.current9321(t0 + 6_000))
        val newScope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            owner.launch(newScope, dispatcher, "new|$mint", true, next::finish9321) {
                clock.decided9075(mint, t0 + 6_000, t0)
                completedPass9321()
            }
            runCurrent()
            assertFalse(next.current9321(t0 + 6_000))
            var duplicates = 0
            clock.nudge9079 = { duplicates++ }
            clock.sweep9075(t0 + 7_000, true)
            assertEquals(0, duplicates)
            assertEquals(1L, clock.decidedTotal9075())
            assertArrayEquals(longArrayOf(t0, t0 + 6_000), clock.timing9087(mint))
        } finally { newScope.cancel() }
    }

    @Test fun replayJobsStillHaveNoCompletedPassCooldown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val owner = FastLaneClaims9321()
        try {
            owner.launch(scope, dispatcher, "replay", false) { completedPass9321() }
            runCurrent()
            assertEquals(0, owner.size9321())
            assertTrue(owner.launch(scope, dispatcher, "replay", false) {})
            runCurrent()
        } finally { scope.cancel() }
    }

    @Test fun theRealFastLaneWiresAckAfterTheActualCycleAndRetainsItsCapacityAndDeadlines() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val method = source.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("private fun sealedEntryScore7688(")
        assertTrue(source.contains("private val fastLaneOnce7277 = com.lifecyclebot.engine.truth.FastLaneClaims9321()"))
        assertTrue(source.contains("private val fastLaneSemaphore7277 = java.util.concurrent.Semaphore(com.lifecyclebot.engine.truth.FastLane8962.SHARED_SLOTS_9350)"))
        assertTrue(method.contains("FastLaneWindow9311.firstDeadlineNs("))
        assertTrue(method.contains("FastLane8962.acquire9054(slotOrigin9302, fastLaneSemaphore7277"))
        assertTrue(method.indexOf("if (!completed9302) return@launch") < method.indexOf("completedPass9321()"))
        assertTrue(method.contains("generation9054 != heardNudge9321.generation"))
        assertTrue(method.contains("RuntimeModeAuthority.isPaper() != heardNudge9321.paper"))
        assertTrue(method.contains("processTokenCycleTraced8869(mint, cycleCfg8779(cfg), wallet"))
        assertTrue(method.contains("onFinished = { heardNudge9321?.finish9321(it); curveAnswer9327?.finish(it) }"))
        val dispatch = source.substringAfter("private fun dispatchHeardNudge9321(").substringBefore("private fun fastLaneEvaluate7277(")
        assertTrue(dispatch.contains("HeardNudgeDispatch9321(claim, generation, RuntimeModeAuthority.isPaper())"))
        assertTrue(dispatch.contains("RuntimeModeAuthority.isPaper() == dispatch.paper"))
        assertFalse("feed callback reads current in-memory mode, not storage", dispatch.contains("ConfigStore.load("))
        assertFalse("stale wiring config cannot own the current claim's mode", method.contains("RuntimeModeAuthority.isPaper() != cfg.paperMode"))
        assertFalse(method.contains("decided9075("))
        assertFalse(method.contains("delay(60_000L)"))
    }
}
