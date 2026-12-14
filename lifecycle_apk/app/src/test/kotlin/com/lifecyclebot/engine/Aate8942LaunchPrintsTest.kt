package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchPrints8942
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.8942 — a pump.fun launch is run through the full pipeline again at its 20th, 40th and 80th print, within 15 min. */
class Aate8942LaunchPrintsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val pump = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmpump"

    @Before fun setUp() = LaunchPrints8942.resetForTest8942()
    @After fun tearDown() = LaunchPrints8942.resetForTest8942()

    @Test fun theListenerRunsAtTheMilestonesOnlyAndOnlyInsideTheWindow() {
        val calls = ArrayList<Pair<String, Int>>()
        LaunchPrints8942.listener8942 = { m, n -> calls += m to n }
        for (i in 1..85) LaunchPrints8942.onPrint8942(pump, 1_000_000L + i * 1_000L)
        // superseded by V5.0.9079 — the 3rd print inside 30 s is read first (LaunchPrints8942.early9079)
        assertEquals(listOf(pump to 3, pump to 20, pump to 40, pump to 80), calls)
        calls.clear()
        // another launch whose 20th print comes after 15 minutes: not re-read
        val slow = "So1owLaunchMint1111111111111111111111111pump"
        for (i in 1..20) LaunchPrints8942.onPrint8942(slow, 1_000_000L + i * 60_000L)
        assertTrue(calls.isEmpty())
        assertTrue(LaunchPrints8942.statusLine8942().contains("late=1"))
        // a non-pump mint is not counted
        for (i in 1..25) LaunchPrints8942.onPrint8942("7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr", 1_000_000L + i)
        assertTrue(calls.isEmpty())
        assertTrue(LaunchPrints8942.milestone8942(20) && !LaunchPrints8942.milestone8942(21))
        assertFalse(LaunchPrints8942.inWindow8942(0L, 15L * 60_000L + 1L))
    }

    @Test fun theMilestoneRunsTheSamePipelineUnderItsOwnKey() {
        assertTrue(src("engine/truth/TradeTape8100.kt").contains("LaunchPrints8942.onPrint8942(mint, eventMs)"))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("fastLaneEvaluate7277(mint, ConfigStore.load(applicationContext), \"LAUNCH_PRINTS_8942_\$n\", onceKey = \"\$mint|8942|\$n\")"))
        val worker = bot.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("private fun sealedEntryScore7688")
        assertTrue(bot.contains("private val fastLaneOnce7277 = com.lifecyclebot.engine.truth.FastLaneClaims9321()"))
        assertTrue(worker.indexOf("if (!valid9054())") in 0 until worker.indexOf("fastLaneOnce7277.launch("))
        assertTrue(worker.contains("cooldownAfterPass = com.lifecyclebot.engine.truth.FastLaneClaims9321.cooldownAfterPass9508("))
        assertTrue(worker.contains("replayKey9302 != null, heardNudge9321 != null"))
        assertTrue("ordinary print milestones keep their existing cooldown",
            com.lifecyclebot.engine.truth.FastLaneClaims9321.cooldownAfterPass9508(replay = false, heardNudge = false))
        assertFalse(com.lifecyclebot.engine.truth.FastLaneClaims9321.cooldownAfterPass9508(replay = true, heardNudge = false))
        assertFalse(com.lifecyclebot.engine.truth.FastLaneClaims9321.cooldownAfterPass9508(replay = false, heardNudge = true))
        assertTrue(worker.contains("val key9054 = \"\$generation9054|\$origin|\$onceKey\""))
        assertTrue("the existing shared capacity still owns the real pipeline pass", bot.contains("private val fastLaneSemaphore7277 = java.util.concurrent.Semaphore(com.lifecyclebot.engine.truth.FastLane8962.SHARED_SLOTS_9350)"))
        assertTrue(worker.contains("FastLaneWindow9311.deadlineNs(nowNs9311, originalRemaining9311)"))
        assertTrue(worker.contains("FastLane8962.acquire9054(slotOrigin9302, fastLaneSemaphore7277, firstDeadline, ::valid9054)"))
        val returned = worker.indexOf("if (!completed9302) return@launch")
        assertTrue("only an actual returned ordinary pass starts the existing cooldown", returned >= 0 && returned < worker.indexOf("completedPass9321()"))
        val claims = src("engine/truth/FastLaneClaims9321.kt")
        assertTrue(claims.contains("if (active.putIfAbsent(key, claim) != null) return false"))
        val completion = claims.substringAfter("job.invokeOnCompletion {")
        assertTrue(completion.contains("val completed = claim.didComplete9321()"))
        assertTrue(completion.contains("if (completed && cooldownAfterPass)"))
        assertTrue(completion.contains("val cleanup = scope.launch(context) { delay(60_000L) }"))
        assertTrue("completion releases its own claim even when a canceled body never enters", completion.contains("cleanup.invokeOnCompletion { active.remove(key, claim) }"))
        assertTrue(completion.contains("} else active.remove(key, claim)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 130. The launch is read at its twentieth print (8942)"))
    }
}
