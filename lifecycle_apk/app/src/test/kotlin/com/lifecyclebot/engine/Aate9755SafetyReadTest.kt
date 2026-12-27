package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9755SafetyReadTest {
    private val result = SafetyReport(checkedAt = 10_500L, evaluatedForPaper8522 = false, evaluatedPool8522 = "curve")

    @Test fun completionBeforeTheFollowerStartsWaitingRemainsObservable() {
        val request = TokenSafetyChecker.PendingSafety9755()
        request.publish(result)
        request.finish()
        repeat(5) { assertSame(result, request.await(0L)) }
    }

    @Test fun failureAndTimeoutCannotInventEvidenceOrConsumeALateResult() {
        val request = TokenSafetyChecker.PendingSafety9755()
        assertNull(request.await(0L))
        request.publish(result)
        assertSame(result, request.await(0L))
        val failed = TokenSafetyChecker.PendingSafety9755()
        failed.finish()
        assertNull(failed.await(0L))
    }

    @Test fun poolAndModeIsolationSurviveACacheOverwriteAndFreshnessRemainsMandatory() {
        fun choose(cached: SafetyReport?, owner: SafetyReport?) =
            TokenSafetyChecker.newerSafety9755(cached, owner, false, "curve", 11_000L)
        val other = result.copy(evaluatedPool8522 = "pool")
        val paper = result.copy(evaluatedForPaper8522 = true)
        assertNull(choose(other, paper))
        assertSame(result, choose(other, result))
        assertSame(result, choose(paper, result))
        assertSame(result, choose(result.copy(checkedAt = 8_000L), result))
        val refusal = result.copy(checkedAt = 10_600L, tier = SafetyTier.HARD_BLOCK)
        assertSame(refusal, choose(refusal, result))
        assertSame(refusal, choose(result, refusal))
        assertFalse(TokenSafetyChecker.completedRefreshUsable8522(result, result, 10_000L, false, "curve", 11_000L))
        assertFalse(TokenSafetyChecker.completedRefreshUsable8522(result, other, 10_600L, false, "curve", 11_000L))
        assertTrue(TokenSafetyChecker.completedRefreshUsable8522(result, other, 10_000L, false, "curve", 11_000L))
    }

    @Test fun aDelayedCacheHitCannotUndoANewerSafetyBlock() {
        val blocked = result.copy(checkedAt = 10_550L, tier = SafetyTier.HARD_BLOCK)
        assertTrue(TokenSafetyChecker.superseded9755(blocked, result, 11_000L))
        assertFalse(TokenSafetyChecker.superseded9755(result, blocked, 11_000L))
        assertFalse(TokenSafetyChecker.superseded9755(blocked, result.copy(evaluatedPool8522 = "pool"), 11_000L))
        assertFalse(TokenSafetyChecker.superseded9755(blocked, result.copy(evaluatedForPaper8522 = true), 11_000L))
        assertFalse(TokenSafetyChecker.superseded9755(blocked, result, 150_000L))
        assertFalse(TokenSafetyChecker.superseded9755(blocked, result, 10_501L))
    }

    @Test fun everyFollowerSeesTheSameDecision() {
        val pool = Executors.newFixedThreadPool(3)
        val request = TokenSafetyChecker.PendingSafety9755()
        val waiting = CountDownLatch(3)
        try {
            val reads = List(3) { pool.submit<SafetyReport?> { waiting.countDown(); request.await(2_000L) } }
            assertTrue(waiting.await(2L, TimeUnit.SECONDS))
            request.publish(result)
            for (r in reads) assertSame(result, r.get(2L, TimeUnit.SECONDS))
        } finally { pool.shutdownNow() }
    }
}
