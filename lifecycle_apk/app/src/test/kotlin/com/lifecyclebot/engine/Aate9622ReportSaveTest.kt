package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9622 (R186) — 18 Dec 18:29 report (5.0.9621, up 48 min): the complete-report save thread held 1,052 s of CPU and
 * 51.6 s of every minute for the 16 min before the report (CoinGrades9286.export 20.9 % of every running stack) while the
 * bot traded at the same priority. The save now runs one at a time at background priority, and the report shows it.
 */
class Aate9622ReportSaveTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun oneSaveAtATimeAtBackgroundPriority() {
        val s = src("ui/ReportCopyDialog8198.kt")
        val save = s.substringAfter("private fun saveToDownloads8381(").substringBefore("\"AATE-ReportSave-8381\").start()")
        assertTrue(save.contains("if (!saving9622.compareAndSet(false, true))"))
        assertTrue(save.indexOf("saving9622.compareAndSet(false, true)") < save.indexOf("Thread({"))
        assertTrue(save.contains("android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)"))
        assertTrue(save.indexOf("THREAD_PRIORITY_BACKGROUND") < save.indexOf("val where = try {"))
        assertTrue(save.contains("} finally { saving9622.set(false) }"))
        // Every export still runs: the save keeps all its files.
        for (f in listOf("CoinGrades9286.export(app)", "TruePathLabel9264.export9266", "launchHourExport8906", "RunnerStudy8852.export", "RunnerChartStore9521.export9521"))
            assertTrue(f, save.contains(f))
    }

    @Test fun theReportShowsIt() {
        assertTrue(src("engine/HeapLog8618.kt").contains("ReportCopyDialog8198.saveLine9622()"))
        assertTrue(src("ui/ReportCopyDialog8198.kt").contains("reportSave9622[running="))
    }
}
