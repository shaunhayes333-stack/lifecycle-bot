package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FastLaneRetry9054
import com.lifecyclebot.engine.truth.FastLaneWindow9311
import com.lifecyclebot.engine.truth.BaseBreakout8995
import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.Semaphore
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/** Actual bounded waiter with a controlled monotonic clock; no provider work or policy thresholds changed. */
class Aate9311ArmedDispatchWindowTest {
    private fun <T> immediate(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(object : Continuation<T> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(value: Result<T>) { result = value }
        })
        return checkNotNull(result) { "controlled pause must not leave a suspended test" }.getOrThrow()
    }

    @Test fun originalThreeSecondSlotCutoffLosesAStillValidTwentyFiveSecondFire() {
        fun run(keepOriginalWindow: Boolean): Boolean {
            val reserve = Semaphore(0)
            val shared = Semaphore(0)
            var ns = 1_000_000_000L
            val start = ns
            var released = false
            val retry = FastLaneRetry9054(Semaphore(2), reserve, { ns }, { delayMs ->
                ns += delayMs * 1_000_000L
                if (!released && ns - start >= 4_000_000_000L) { reserve.release(); released = true }
            })
            val deadline = FastLaneWindow9311.deadlineNs(start, 25_000L)
            val first = FastLaneWindow9311.firstDeadlineNs(start, deadline, keepOriginalWindow)
            val acquired = immediate { retry.acquire("LAUNCH_RULE_8949", shared, first) { ns < deadline } }
            if (acquired) retry.release("LAUNCH_RULE_8949", shared)
            assertEquals(0, shared.availablePermits())
            assertTrue("every suspended-wait claim is released", retry.line().contains("waiting=0"))
            if (acquired) assertEquals(1, reserve.availablePermits())
            return acquired
        }
        assertFalse("baseline's generic first-slot budget abandoned the fire", run(false))
        assertTrue("the existing reserve becomes available while the original fire is still valid", run(true))
    }

    @Test fun delayedCallbackAndRetryDoNotRenewTheOriginalDeadline() {
        val trigger = 1_000_000L
        val earlyNs = 9_000_000_000L
        val remaining = FastLaneWindow9311.remainingMs(trigger, trigger + 7_000L, 25_000L)
        assertEquals(18_000L, remaining)
        val firstDeadline = FastLaneWindow9311.deadlineNs(earlyNs, remaining)
        val laterRemaining = FastLaneWindow9311.remainingMs(trigger, trigger + 17_000L, 25_000L)
        assertEquals(firstDeadline, FastLaneWindow9311.deadlineNs(earlyNs + 10_000_000_000L, laterRemaining))
        assertEquals(0L, FastLaneWindow9311.remainingMs(trigger, trigger + 25_000L, 25_000L))
        assertEquals(0L, FastLaneWindow9311.remainingMs(trigger, trigger - 1L, 25_000L))
        assertEquals(0L, FastLaneWindow9311.remainingMs(0L, trigger, 25_000L))
    }

    @Test fun noPermitCanBeTakenAfterTheOriginalEvidenceWindowExpires() {
        var ns = 1_000_000_000L
        val reserve = Semaphore(0)
        val shared = Semaphore(0)
        val deadline = FastLaneWindow9311.deadlineNs(ns, 1L)
        val retry = FastLaneRetry9054(Semaphore(2), reserve, { ns }, { ms ->
            ns += ms * 1_000_000L
            reserve.release()
        })
        assertFalse(immediate { retry.acquire("LAUNCH_RULE_8949", shared, deadline) { true } })
        assertEquals("late capacity is never consumed", 1, reserve.availablePermits())
        assertEquals(0, shared.availablePermits())
        assertTrue(retry.line().contains("waiting=0"))
    }

    @Test fun supersededSignalOrRuntimeInvalidationEndsWaitingWithoutTakingCapacity() {
        var ns = 1_000_000_000L
        var valid = true
        val reserve = Semaphore(0)
        val retry = FastLaneRetry9054(Semaphore(2), reserve, { ns }, { ms ->
            ns += ms * 1_000_000L
            valid = false
            reserve.release()
        })
        assertFalse(immediate { retry.acquire("LAUNCH_RULE_8949", Semaphore(0), ns + 25_000_000_000L) { valid } })
        assertEquals(1, reserve.availablePermits())
        assertTrue(retry.line().contains("waiting=0"))
    }

    @Test fun ordinaryEventsRetainTheirExistingFiveAndThreeSecondBudgets() {
        val now = 8_000_000_000L
        val deadline = FastLaneWindow9311.deadlineNs(now, null)
        assertEquals(now + 5_000_000_000L, deadline)
        assertEquals(now + 3_000_000_000L, FastLaneWindow9311.firstDeadlineNs(now, deadline, false))
        assertEquals(deadline, FastLaneWindow9311.firstDeadlineNs(now + 4_000_000_000L, deadline, false))
        assertEquals(now, FastLaneWindow9311.deadlineNs(now, 0L))
    }

    @Test fun delayedRunnerCallbackCannotBorrowAReplacementPicksKeyOrWindow() {
        val hunter = RunnerHunter9230
        val enabled = hunter.enabled9230
        hunter.resetForTest9230(); hunter.enabled9230 = true
        try {
            val mint = "9311-runner-replaced"
            val first = RunnerHunter9230.Pick9230(1_000_000L, .001, 20.0, 1, 150.0)
            val second = RunnerHunter9230.Pick9230(1_010_000L, .002, 30.0, 2, 300.0)
            hunter.pickForTest9230(mint, first)
            val captured = first // This exact object is the producer's delayed callback payload, including its own price.
            hunter.pickForTest9230(mint, second)
            val secondKey = requireNotNull(hunter.activePickKey9311(mint, 1_011_000L))
            assertTrue("the old mint-only callback would resolve the replacement", secondKey.startsWith("$mint|9234|1010000|"))
            assertNull("P1's price cannot reach intake under P2's live key", hunter.dispatchKey9311(mint, captured, 1_011_000L))
            assertEquals(secondKey, hunter.dispatchKey9311(mint, second, 1_011_000L))
            assertEquals(150.0e-9, captured.priceSol9234, 1e-18)
            assertEquals(300.0e-9, second.priceSol9234, 1e-18)
            // Even a replacement with the same millisecond clock is a different producer-owned pick.
            val sameClockReplacement = RunnerHunter9230.Pick9230(second.atMs, .003, 40.0, 3, 450.0)
            hunter.pickForTest9230(mint, sameClockReplacement)
            assertNull(hunter.dispatchKey9311(mint, second, 1_011_000L))
        } finally { hunter.resetForTest9230(); hunter.enabled9230 = enabled }
    }

    @Test fun validRunnerCallbackKeepsItsOwnPriceAndExpiresAtItsOriginalDeadline() {
        val hunter = RunnerHunter9230
        val enabled = hunter.enabled9230
        hunter.resetForTest9230(); hunter.enabled9230 = true
        try {
            val mint = "9311-runner-current"
            val at = 1_000_000L
            val pick = RunnerHunter9230.Pick9230(at, .001, 20.0, 1, 150.0)
            hunter.pickForTest9230(mint, pick)
            val key = requireNotNull(hunter.dispatchKey9311(mint, pick, at))
            assertEquals(key, hunter.dispatchKey9311(mint, pick, at + 7_000L))
            assertEquals(23_000L, hunter.remainingPickMs9311(mint, key, at + 7_000L))
            assertEquals(150.0e-9, pick.priceSol9234, 1e-18)
            assertNull(hunter.dispatchKey9311(mint, pick, at + RunnerHunter9230.FIRE_WINDOW_MS_9230))
            assertNull(hunter.dispatchKey9311(mint, pick, at - 1L))
            assertNull(hunter.dispatchKey9311("other-mint", pick, at + 1L))
        } finally { hunter.resetForTest9230(); hunter.enabled9230 = enabled }
    }

    @Test fun sameTimestampReplacementInvalidatesAnAlreadySuspendedRunnerWait() {
        val hunter = RunnerHunter9230
        val enabled = hunter.enabled9230
        hunter.resetForTest9230(); hunter.enabled9230 = true
        try {
            val mint = "9311-runner-replaced-while-waiting"
            val at = 1_000_000L
            val first = RunnerHunter9230.Pick9230(at, .001, 20.0, 1, 150.0)
            val second = RunnerHunter9230.Pick9230(at, .002, 30.0, 2, 300.0)
            hunter.pickForTest9230(mint, first)
            val firstKey = requireNotNull(hunter.dispatchKey9311(mint, first, at))
            val reserve = Semaphore(0)
            val shared = Semaphore(0)
            val start = 1_000_000_000L
            var ns = start
            fun nowMs() = at + (ns - start) / 1_000_000L
            val deadline = FastLaneWindow9311.deadlineNs(ns, hunter.remainingPickMs9311(mint, firstKey, nowMs()))
            var replaced = false
            val retry = FastLaneRetry9054(Semaphore(2), reserve, { ns }, { ms ->
                ns += ms * 1_000_000L
                check(!replaced)
                hunter.pickForTest9230(mint, second)
                replaced = true
                reserve.release()
            })
            assertFalse(immediate { retry.acquire(RunnerHunter9230.ORIGIN_9234, shared, deadline) {
                hunter.activePickKey9311(mint, nowMs()) == firstKey
            } })
            assertTrue(replaced)
            assertEquals("replacement ends P1's remaining budget", 0L, hunter.remainingPickMs9311(mint, firstKey, nowMs()))
            assertEquals("P1 cannot take the newly available permit", 1, reserve.availablePermits())
            assertEquals(0, shared.availablePermits())
            assertTrue(retry.line().contains("waiting=0"))
            val secondKey = requireNotNull(hunter.dispatchKey9311(mint, second, nowMs()))
            assertNotEquals(firstKey, secondKey)
            assertEquals(29_925L, hunter.remainingPickMs9311(mint, secondKey, nowMs()))
            assertEquals("a new identity never renews the original source clock", deadline,
                FastLaneWindow9311.deadlineNs(ns, hunter.remainingPickMs9311(mint, secondKey, nowMs())))
            assertTrue(immediate { retry.acquire(RunnerHunter9230.ORIGIN_9234, shared, deadline) {
                hunter.activePickKey9311(mint, nowMs()) == secondKey
            } })
            retry.release(RunnerHunter9230.ORIGIN_9234, shared)
            assertEquals(1, reserve.availablePermits())
        } finally { hunter.resetForTest9230(); hunter.enabled9230 = enabled }
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun eachBaseAndAgeFireKeepsItsOriginalIdentityAndClock() {
        val now = 1_000_000L
        val mint = "9311-only-window-regression-mint"
        val baseMap = BaseBreakout8995::class.java.getDeclaredField("armed").apply { isAccessible = true }
            .get(BaseBreakout8995) as MutableMap<String, BaseBreakout8995.Fire8995>
        val ageMap = LaunchAge9073::class.java.getDeclaredField("fires").apply { isAccessible = true }
            .get(LaunchAge9073) as MutableMap<String, LaunchAge9073.Fire9073>
        try {
            baseMap[mint] = BaseBreakout8995.Fire8995(now, "base", 100, 10.0, 1.0)
            ageMap[mint] = LaunchAge9073.Fire9073(now, 20, 25.0, "age-original")
            assertEquals(119_000L, BaseBreakout8995.remainingFireMs9311(mint, "base|$now", now + 1_000L))
            assertEquals(59_000L, LaunchAge9073.remainingFireMs9311(mint, "age-original", now + 1_000L))
            assertEquals(0L, BaseBreakout8995.remainingFireMs9311(mint, "base|${now - 1L}", now + 1_000L))
            ageMap[mint] = LaunchAge9073.Fire9073(now + 500L, 30, 25.0, "age-new")
            assertEquals(0L, LaunchAge9073.remainingFireMs9311(mint, "age-original", now + 1_000L))
            assertEquals(59_500L, LaunchAge9073.remainingFireMs9311(mint, "age-new", now + 1_000L))
        } finally { baseMap.remove(mint); ageMap.remove(mint) }
    }

    @Test fun botUsesOriginalSourceWindowAndExactRunnerPickInExistingSlotOwner() {
        val f = listOf(File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt"),
            File("app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt")) .first { it.exists() }
        val source = f.readText()
        assertTrue(source.contains("FastLaneWindow9311.deadlineNs(nowNs9311, originalRemaining9311)"))
        assertTrue(source.contains("System.nanoTime(), deadline9054, originalRemaining9311 != null"))
        assertTrue(source.contains("LaunchSniper8748.fireElapsed9043(fire, nowMs, nowNs / 1_000_000L)"))
        assertTrue(source.contains("RunnerHunter9230.activePickKey9311(mint, now) == onceKey"))
        assertTrue(source.contains("fireKey9311, pxSolOverride9234 = pick.priceSol9234, runnerPick9311 = pick"))
        val promote = source.substringAfter("private fun promoteHotLaunchNow7921(").substringBefore("private fun catastrophicConfirmed7927(")
        val intake = promote.indexOf("admitProtectedMemeIntake(")
        val schedule = promote.indexOf("fastLaneEvaluate7277(mint, cfg, source8945")
        assertTrue(promote.indexOf("if (!currentRunner9311()) return") in 0 until intake)
        assertTrue(promote.lastIndexOf("if (!currentRunner9311()) return") in (intake + 1) until schedule)
        assertTrue(promote.contains("RunnerHunter9230.dispatchKey9311(mint, runnerPick9311, System.currentTimeMillis()) == onceKey8945"))
    }
}
