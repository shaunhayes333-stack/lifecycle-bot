package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.StageRead8950
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9310StageReadLifecycleTest {
    private val mint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"
    private val now = 1_800_000_000_000L

    @Before fun setUp() {
        StageRead8950.resetForTest8950()
        RuntimeModeAuthority.publishRuntimeStart(paperMode = false, autoTrade = true)
        BotRuntimeController.resetForTests()
        start()
    }

    private fun start() {
        BotRuntimeController.publishRunning(BotRuntimeController.beginStart(paperMode = false, enabledTraders = "MEME"))
    }

    @After fun tearDown() {
        StageRead8950.resetForTest8950()
        StageRead8950.direct8950 = null
        BotRuntimeController.resetForTests()
        RuntimeModeAuthority.publishRuntimeStart(paperMode = true, autoTrade = false)
    }

    @Test fun stoppedReadCannotWakeOrGrantNearDecisionPriorityToAReplacementRun() {
        val wakes = mutableListOf<String>()
        StageRead8950.direct8950 = { m, _ -> wakes += m }
        StageRead8950.askForTest8950(mint, now)
        assertTrue(StageRead8950.pending8950(mint, now + 1L))
        BotRuntimeController.publishStopped()
        assertFalse(StageRead8950.pending8950(mint, now + 2L))
        start()
        assertFalse("a new runtime cannot inherit the old read's priority", StageRead8950.pending8950(mint, now + 3L))
        StageRead8950.onMerged8950(mint, now + 4L)
        assertTrue("the retired generation cannot wake a new pipeline", wakes.isEmpty())

        StageRead8950.askForTest8950(mint, now + 5L)
        assertTrue(StageRead8950.pending8950(mint, now + 6L))
        StageRead8950.onMerged8950(mint, now + 7L)
        assertEquals(listOf(mint), wakes)
        assertFalse(StageRead8950.pending8950(mint, now + 8L))
    }

    @Test fun aReadHasOneAnswerAndAnOutOfWindowAnswerDoesNotLeaveAPendingClaim() {
        val wakes = mutableListOf<String>()
        StageRead8950.direct8950 = { m, _ -> wakes += m }
        StageRead8950.askForTest8950(mint, now)
        StageRead8950.onMerged8950(mint, now + 1L)
        StageRead8950.onMerged8950(mint, now + 2L)
        assertEquals(listOf(mint), wakes)

        StageRead8950.askForTest8950(mint, now + 3L)
        StageRead8950.onMerged8950(mint, now + StageRead8950.WINDOW_MS_8950 + 4L)
        assertEquals(listOf(mint), wakes)
        assertFalse(StageRead8950.pending8950(mint, now + 4L))
        StageRead8950.askForTest8950(mint, now + StageRead8950.WINDOW_MS_8950 + 5L)
        assertTrue(StageRead8950.pending8950(mint, now + StageRead8950.WINDOW_MS_8950 + 6L))
    }
}
