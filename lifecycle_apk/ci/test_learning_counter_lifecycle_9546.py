#!/usr/bin/env python3
"""V5.0.9546 LearningCounter HandlerThread lifecycle source contract."""

from pathlib import Path
import unittest


SOURCE = (
    Path(__file__).resolve().parents[1]
    / "app/src/main/kotlin/com/lifecyclebot/ui/LearningCounterActivity.kt"
).read_text()


class LearningCounterLifecycle9546Test(unittest.TestCase):
    def test_running_pass_revalidates_generation_before_repost(self):
        prewarm = SOURCE.split("private val backgroundPrewarm", 1)[1].split(
            "private val refreshRunnable", 1
        )[0]
        self.assertIn("val generation = prewarmGeneration9546", prewarm)
        self.assertIn("if (!refreshing || destroyed9546) return", prewarm)
        guard = prewarm.rsplit("ioHandler.postDelayed(this, 2_000L)", 1)[0].rsplit("if (", 1)[1]
        self.assertIn("refreshing", guard)
        self.assertIn("!destroyed9546", guard)
        self.assertIn("generation == prewarmGeneration9546", guard)
        self.assertIn("ioThread.isAlive", guard)

    def test_pause_and_destroy_invalidate_before_quit(self):
        pause = SOURCE.split("override fun onPause()", 1)[1].split("override fun onDestroy()", 1)[0]
        self.assertLess(pause.index("refreshing = false"), pause.index("prewarmGeneration9546 += 1L"))
        self.assertLess(
            pause.index("prewarmGeneration9546 += 1L"),
            pause.index("ioHandler.removeCallbacks(backgroundPrewarm)"),
        )
        destroy = SOURCE.split("override fun onDestroy()", 1)[1].split("private fun renderAll()", 1)[0]
        self.assertLess(destroy.index("destroyed9546 = true"), destroy.index("ioThread.quitSafely()"))
        self.assertLess(
            destroy.index("prewarmGeneration9546 += 1L"),
            destroy.index("ioHandler.removeCallbacks(backgroundPrewarm)"),
        )
        self.assertLess(
            destroy.index("ioHandler.removeCallbacks(backgroundPrewarm)"),
            destroy.index("ioThread.quitSafely()"),
        )


if __name__ == "__main__":
    unittest.main()
