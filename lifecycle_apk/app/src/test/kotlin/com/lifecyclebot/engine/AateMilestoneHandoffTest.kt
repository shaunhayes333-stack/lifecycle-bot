package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.FastLaneClaims9321
import com.lifecyclebot.engine.truth.TradeTape8100
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class AateMilestoneHandoffTest {
    @Test fun aCancelledProbationWorkerKeepsItsOriginalKeyAndDoesNotConsumeThePrintMilestone() {
        val t = 1_798_345_000_000L
        val m = "Milestone" + "x".repeat(30) + "pump"
        val turns = ChartTurn9727
        val tape = TradeTape8100
        val claims = FastLaneClaims9321()
        val parent = Job()
        val running = CoroutineScope(parent)
        val cancelled = CoroutineScope(Job().also { it.cancel() })
        val keys = mutableListOf<String>()
        val calls = mutableListOf<String>()
        turns.resetForTest()
        tape.resetForTest8100()
        try {
            turns.dispatchGreen = { mint, wake ->
                check(wake.claimProbation(parked = keys.isEmpty()))
                val key = "1|${turns.ORIGIN}|${wake.key}"
                keys += key
                val owner = if (keys.size == 1) cancelled else running
                check(claims.launch(owner, Dispatchers.Unconfined, key,
                    cooldownAfterPass = true, onNotStarted9645 = wake::retry) {
                    started9645()
                    calls += mint
                    wake.taken()
                    completedPass9321()
                })
            }
            tape.note8100(m, 1.0, 10.0, true, t - 10_000)
            turns.refused(m, ChartDirection9607.EARLY_REASON_9751, t - 2_000)
            tape.note8100(m, 1.05, 1.75, true, t - 1_000)
            tape.note8100(m, 1.1, 0.25, true, t)
            assertFalse(turns.onTrade(m, t))
            assertEquals(0, claims.size9321())
            assertTrue(calls.isEmpty())
            assertFalse(turns.onTrade(m, t + 499))
            val print = "1|LAUNCH_PRINTS_8942|$m|8942|20"
            fun milestone() = claims.launch(running, Dispatchers.Unconfined, print, cooldownAfterPass = true) {
                started9645()
                calls += "print20"
                completedPass9321()
            }
            assertTrue(milestone())
            assertFalse(milestone())
            tape.note8100(m, 1.12, 0.30, true, t + 500)
            assertTrue(turns.onTrade(m, t + 500))
            assertEquals(2, keys.size)
            assertEquals(keys.first(), keys.last())
            assertEquals(listOf("print20", m), calls)
            assertFalse(turns.onTrade(m, t + 2_000))
            assertEquals(2, claims.size9321())
            assertTrue(turns.line().contains("wokenOnGreen=1 capped=0"))
        } finally {
            parent.cancel()
            turns.resetForTest()
            tape.resetForTest8100()
        }
    }
}
