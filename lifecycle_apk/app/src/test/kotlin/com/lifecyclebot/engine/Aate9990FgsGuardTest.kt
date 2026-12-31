package com.lifecyclebot.engine

import android.app.ActivityManager.RunningAppProcessInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9990 (R633): a running bot whose process lost its foreground service gets it back, and the loss is written down. */
class Aate9990FgsGuardTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun onlyAProcessPastPerceptibleIsUnheld() {
        assertFalse(FgsGuard9990.unheld9990(RunningAppProcessInfo.IMPORTANCE_FOREGROUND))
        assertFalse(FgsGuard9990.unheld9990(RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE))
        assertFalse(FgsGuard9990.unheld9990(RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE))
        assertTrue(FgsGuard9990.unheld9990(RunningAppProcessInfo.IMPORTANCE_SERVICE))
        assertTrue(FgsGuard9990.unheld9990(RunningAppProcessInfo.IMPORTANCE_CACHED))
    }

    @Test fun theGuardReassertsOnlyARunningBotMeantToRun() {
        val cached = RunningAppProcessInfo.IMPORTANCE_CACHED
        assertTrue(FgsGuard9990.shouldReassert9990(true, true, cached, 60_000L))
        assertFalse(FgsGuard9990.shouldReassert9990(false, true, cached, 60_000L))   // the owner stopped it
        assertFalse(FgsGuard9990.shouldReassert9990(true, false, cached, 60_000L))   // not looping
        assertFalse(FgsGuard9990.shouldReassert9990(true, true, RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE, 60_000L))
        assertFalse(FgsGuard9990.shouldReassert9990(true, true, cached, 5_000L))     // at most every 30 s
    }

    @Test fun theGuardRunsAndEveryForegroundChangeIsWrittenDown() {
        val app = src("AATEApp.kt")
        assertTrue(app.contains("com.lifecyclebot.engine.FgsGuard9990.start9990(this)"))
        val svc = src("engine/BotService.kt")
        assertTrue(svc.contains("FgsGuard9990.note9990(\"START_FOREGROUND_OK\", \"reason=onCreate\")"))
        assertTrue(svc.contains("FgsGuard9990.note9990(\"START_FOREGROUND_FAILED\""))
        assertTrue(svc.contains("FgsGuard9990.note9990(\"STOP_FOREGROUND\", \"site=stopBot source=\$source\")"))
        assertTrue(svc.contains("FgsGuard9990.note9990(\"SERVICE_ON_DESTROY\""))
        // a detached notification is no foreground service: the flag the report prints follows it
        val detach = svc.substringAfter("site=startBot_transient_crash_detach").substringBefore("STOP_FOREGROUND_DETACH")
        assertTrue(detach.contains("serviceForegroundActive6487 = false"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("sb.append(FgsGuard9990.block9990())"))
        assertTrue(src("engine/FgsGuard9990.kt").contains("action = BotService.ACTION_LOOP_HEARTBEAT"))
    }

    @Test fun theEmulatorCopiesThenPutsAnotherAppInFront() {
        val device = File("../../ci/runtime_device_checks_8418.sh").readText()
        assertTrue(device.contains("record background_after_copy"))
        assertTrue(device.contains("am start -W -a android.settings.SETTINGS"))
        assertTrue(device.contains("*CACHED*|*HOME*|*NONEXISTENT*"))
        assertTrue(File("../../.github/workflows/runtime-test.yml").readText().contains("background_after_copy"))
    }
}
