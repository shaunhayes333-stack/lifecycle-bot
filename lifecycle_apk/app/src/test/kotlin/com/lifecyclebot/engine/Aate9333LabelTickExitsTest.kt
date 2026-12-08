package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9333 — every way an observation leaves the label tick before the step guard is counted and reported. */
class Aate9333LabelTickExitsTest {
    @Test fun theTickLineNamesEveryExitAndItsRunTime() {
        val line = ForwardReturnLabeler7731.tickLine9333()
        for (k in listOf("runs=", "avgMs=", "maxMs=", "noMark=", "cacheRead=", "copy=", "expired=", "accepted="))
            assertTrue(k, line.contains(k))
    }

    @Test fun eachSilentExitIsCountedAtItsOwnLine() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        for (k in listOf("TW_NO_MARK_9333", "TW_CACHE_9333", "TW_COPY_9333", "TW_EXPIRED_9333", "TW_ACCEPTED_9333"))
            assertTrue(k, src.split("tickWhy9333[$k].incrementAndGet()").size == 2)
        assertTrue(src.contains("lostMark=\${lostMark.get()} \${tickLine9333()} vanished7944["))
    }

    @Test fun theSecondTradeBuildIsNotBehindAFixedSleep() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val body = ex.substring(ex.indexOf("private fun buildTxWithRetry("), ex.indexOf("private fun tokenScale("))
        assertTrue(!body.contains("Thread.sleep("))
        assertTrue(body.contains("BUILD_RETRY_IMMEDIATE_9333"))
        assertTrue("a transient failure still goes straight to the venue pivot", body.contains("if (JupiterApi.isTransientPostFailure8089(e.message)) throw e"))
    }

    @Test fun anIntakeParkedCoinIsNotRunAgainOnTheNextCurveFrame() {
        var now = 1_000L
        val claims = com.lifecyclebot.engine.truth.CurveAnswerClaims9327(8, 60_000L, 30_000L) { now }
        val ask = claims.offer("M", now, 1L)!!.ask
        assertTrue(claims.markPromoted(ask))
        val first = claims.dispatch(ask)!!
        first.intakeParked()
        assertTrue("the ask is spent", claims.get("M") == null)
        assertTrue(claims.parkedByIntake() == 1L)
        first.finish(false)   // the caller's finally: a no-op once parked
        now += 17L
        val again = claims.offer("M", now, 1L)!!.ask
        assertTrue(claims.markPromoted(again))
        assertTrue("inside the wake gap the coin is not dispatched", claims.dispatch(again) == null)
        now += 60_000L
        assertTrue("after the gap a new ask runs", claims.dispatch(again) != null)
    }

    @Test fun aDeclinedDispatchStillDoesNotSpendTheGap() {
        val claims = com.lifecyclebot.engine.truth.CurveAnswerClaims9327(8, 60_000L, 30_000L) { 5_000L }
        val ask = claims.offer("M", 5_000L, 1L)!!.ask
        claims.markPromoted(ask)
        claims.dispatch(ask)!!.finish(false)
        assertTrue(claims.dispatch(ask) != null)
        assertTrue(claims.parkedByIntake() == 0L)
    }

    @Test fun theServiceReportsTheIntakeAnswerAtTheNoRowBranch() {
        val svc = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val at = svc.indexOf("_NO_WATCH_ROW_8958\")")
        assertTrue(at > 0 && svc.indexOf("curveAnswer9327?.intakeParked()", at) in at until at + 200)
    }
}
