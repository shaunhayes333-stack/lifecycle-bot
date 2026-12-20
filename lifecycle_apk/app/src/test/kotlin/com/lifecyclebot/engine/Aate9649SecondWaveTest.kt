package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchPrints8942
import org.junit.Assert.*
import org.junit.Test

/** V5.0.9649 — a coin past its launch window is looked at again when it starts trading again. */
class Aate9649SecondWaveTest {
    private val pump = "HtZLTV8JLWd51VrCDkA8Qe4ARFvc4z8UNmyxvs9rpump"   // SI: two prints at launch, silent ten minutes, x4.81 at twenty

    @Test fun aWaveAfterTheLaunchWindowWakesTheCoinOncePerTenMinutes() {
        LaunchPrints8942.resetForTest8942()
        val got = ArrayList<Int>()
        LaunchPrints8942.listener8942 = { _, n -> got.add(n) }
        try {
            val t0 = 1_800_000_000_000L
            LaunchPrints8942.onPrint8942(pump, t0); LaunchPrints8942.onPrint8942(pump, t0 + 2_000L)
            assertTrue("two launch prints wake nothing", got.isEmpty())
            val w1 = t0 + 20L * 60_000L
            for (i in 0 until 19) LaunchPrints8942.onPrint8942(pump, w1 + i * 2_000L)
            assertTrue("19 prints are not a wave", got.isEmpty())
            LaunchPrints8942.onPrint8942(pump, w1 + 40_000L)
            assertEquals(listOf(LaunchPrints8942.WAVE_CODE_9649 + 1), got)
            for (i in 0 until 60) LaunchPrints8942.onPrint8942(pump, w1 + 61_000L + i * 1_000L)
            assertEquals("the same wave does not wake it again", 1, got.size)
            val w2 = w1 + 11L * 60_000L
            for (i in 0 until 20) LaunchPrints8942.onPrint8942(pump, w2 + i * 1_000L)
            assertEquals(listOf(LaunchPrints8942.WAVE_CODE_9649 + 1, LaunchPrints8942.WAVE_CODE_9649 + 2), got)
        } finally { LaunchPrints8942.listener8942 = null; LaunchPrints8942.resetForTest8942() }
    }

    @Test fun aSlowTrickleIsNotAWaveAndTheLaunchMilestonesAreUnchanged() {
        LaunchPrints8942.resetForTest8942()
        val got = ArrayList<Int>()
        LaunchPrints8942.listener8942 = { _, n -> got.add(n) }
        try {
            val t0 = 1_800_000_000_000L
            for (i in 1..85) LaunchPrints8942.onPrint8942(pump, t0 + i * 1_000L)
            assertEquals("inside the launch window only 3 / 20 / 40 / 80 fire", listOf(3, 20, 40, 80), got)
            got.clear()
            for (i in 1..40) LaunchPrints8942.onPrint8942(pump, t0 + 16L * 60_000L + i * 30_000L)
            assertTrue("a print every 30 s never makes 20 in a minute", got.isEmpty())
            assertTrue(LaunchPrints8942.wave9649(20, 600_000L)); assertFalse(LaunchPrints8942.wave9649(21, 600_000L)); assertFalse(LaunchPrints8942.wave9649(20, 599_999L))
            assertTrue(LaunchPrints8942.statusLine8942().contains("waves9649{read=0"))
        } finally { LaunchPrints8942.listener8942 = null; LaunchPrints8942.resetForTest8942() }
    }

    @Test fun theWakeUsesTheMilestonesOwnPath() {
        val svc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(svc.contains("""fastLaneEvaluate7277(mint, ConfigStore.load(applicationContext), "LAUNCH_PRINTS_8942_${'$'}n", onceKey = "${'$'}mint|8942|${'$'}n")"""))
        assertTrue(svc.contains("""promoteHotLaunchNow7921(mint, sym8945, name8945, streamGeneration, source8945 = "LAUNCH_PRINTS_8942", onceKey8945 = "${'$'}mint|8942|${'$'}n")"""))
    }
}
