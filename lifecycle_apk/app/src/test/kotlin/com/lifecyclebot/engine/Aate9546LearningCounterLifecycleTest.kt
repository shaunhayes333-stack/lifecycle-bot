package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9546 — a running LearningCounter prewarm cannot revive a paused/destroyed HandlerThread. */
class Aate9546LearningCounterLifecycleTest {
    private val source = File(
        "src/main/kotlin/com/lifecyclebot/ui/LearningCounterActivity.kt",
    ).readText()

    @Test fun runningPrewarmCapturesGenerationAndRevalidatesBeforeRepost() {
        val prewarm = source.substringAfter("private val backgroundPrewarm")
            .substringBefore("private val refreshRunnable")
        assertTrue(prewarm.contains("val generation = prewarmGeneration9546"))
        assertTrue(prewarm.contains("if (!refreshing || destroyed9546) return"))
        val finalGuard = prewarm.substringBeforeLast("ioHandler.postDelayed(this, 2_000L)")
            .substringAfterLast("if (")
        assertTrue(finalGuard.contains("refreshing"))
        assertTrue(finalGuard.contains("!destroyed9546"))
        assertTrue(finalGuard.contains("generation == prewarmGeneration9546"))
        assertTrue(finalGuard.contains("ioThread.isAlive"))
    }

    @Test fun pauseAndDestroyInvalidateRunningAndQueuedWorkBeforeThreadQuit() {
        val pause = source.substringAfter("override fun onPause()")
            .substringBefore("override fun onDestroy()")
        assertTrue(pause.indexOf("refreshing = false") < pause.indexOf("prewarmGeneration9546 += 1L"))
        assertTrue(pause.indexOf("prewarmGeneration9546 += 1L") < pause.indexOf("ioHandler.removeCallbacks(backgroundPrewarm)"))

        val destroy = source.substringAfter("override fun onDestroy()")
            .substringBefore("private fun renderAll()")
        assertTrue(destroy.indexOf("destroyed9546 = true") < destroy.indexOf("ioThread.quitSafely()"))
        assertTrue(destroy.indexOf("prewarmGeneration9546 += 1L") < destroy.indexOf("ioHandler.removeCallbacks(backgroundPrewarm)"))
        assertTrue(destroy.indexOf("ioHandler.removeCallbacks(backgroundPrewarm)") < destroy.indexOf("ioThread.quitSafely()"))
    }
}
