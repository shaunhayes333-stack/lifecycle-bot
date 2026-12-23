package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9581 — the launch replay starts on the bot's loop. Until this build only opening the report started it: the five
 * saved reports of 14 and 15 Dec each read `launchReplay8744[not-run`.
 */
class Aate9581ReplayStartsItselfTest {
    private val gap = LaunchReplay8744.RUN_EVERY_MS_9581

    @Test fun aPassStartsWhenTheGapIsOverAndMemoryAllows() {
        assertNull("the first cycle of a process is due: nothing has run", LaunchReplay8744.holdReason9581(sinceLastMs = gap, running = false, memoryHard = false))
        assertEquals("not due", LaunchReplay8744.holdReason9581(gap - 1L, running = false, memoryHard = false))
        assertEquals("one pass at a time", "running", LaunchReplay8744.holdReason9581(10L * gap, running = true, memoryHard = false))
        assertEquals("a due pass waits for the heap; it is held, not spent", "memory", LaunchReplay8744.holdReason9581(10L * gap, running = false, memoryHard = true))
    }

    @Test fun aPassWithNoSolPriceIsDueAgainInAMinuteNotInHalfAnHour() {
        val ended = 5_000_000L
        val gapStart = LaunchReplay8744.nextGapStart9357(startedMs = 4_999_000L, endedMs = ended)
        val retry = LaunchReplay8744.retryAfterNoPrice9581(gapStart)
        assertEquals("not due", LaunchReplay8744.holdReason9581(ended + LaunchReplay8744.RETRY_NO_PRICE_MS_9581 - 1L - retry, false, false))
        assertNull(LaunchReplay8744.holdReason9581(ended + LaunchReplay8744.RETRY_NO_PRICE_MS_9581 - retry, false, false))
        assertEquals("a pass that replayed keeps the whole gap", "not due", LaunchReplay8744.holdReason9581(ended + LaunchReplay8744.RETRY_NO_PRICE_MS_9581 - gapStart, false, false))
        assertTrue(LaunchReplay8744.RETRY_NO_PRICE_MS_9581 < gap)
    }

    @Test fun theStatusLineSaysWhoStartedItAndWhereItIs() {
        assertEquals("start9581{byLoop=0 byReport=0 heldForMemory=0 never ended}",
            LaunchReplay8744.startLine9581(nowMs = 9_000L, running = false, startedMs = 0L, endedMs = 0L, loop = 0L, reader = 0L, held = 0L))
        assertEquals("start9581{byLoop=1 byReport=0 heldForMemory=4 running=45s}",
            LaunchReplay8744.startLine9581(100_000L, running = true, startedMs = 55_000L, endedMs = 0L, loop = 1L, reader = 0L, held = 4L))
        assertEquals("start9581{byLoop=3 byReport=1 heldForMemory=0 lastEnded=600s ago}",
            LaunchReplay8744.startLine9581(4_000_000L, running = false, startedMs = 2_000_000L, endedMs = 3_400_000L, loop = 3L, reader = 1L, held = 0L))
    }

    @Test fun theLoopAndTheReportCallTheSameStart() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val replay = File(root, "truth/LaunchReplay8744.kt").readText()
        val loop = File(root, "BotService.kt").readText()
        val loopBody = loop.substringAfter("private suspend fun botLoop()").substringBefore("\n    private ")
        assertTrue("the bot's loop starts the replay", loopBody.contains("com.lifecyclebot.engine.truth.LaunchReplay8744.tick9581()"))
        assertTrue("the report asks through the same start", replay.contains("tick9581(now9581, byReader = true)"))
        assertEquals("one start: the loop's tick is the only caller of a pass", 1, Regex("""\bstart8744\(""").findAll(replay.replace("private fun start8744(", "")).count())
        assertFalse("the old report-only start is gone", replay.contains("maybeRun8744"))
        assertTrue("held by the rule the live learners are held by", replay.contains("com.lifecyclebot.engine.EngineBudget9133.memoryHard9581()"))
        assertTrue(File(root, "EngineBudget9133.kt").readText().contains("val memHard = memoryHard9581()"))
        assertTrue("the gap still runs from the end of a run (9357)", replay.contains("lastRunMs = nextGapStart9357(lastRunMs, System.currentTimeMillis())"))
    }
}
