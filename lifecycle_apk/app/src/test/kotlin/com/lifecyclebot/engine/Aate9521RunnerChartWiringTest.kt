package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Source wiring for 5.0.9521 (R146): the recorder reads the tape the bot already writes, off the print path, and is printed and saved. */
class Aate9521RunnerChartWiringTest {
    private fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test
    fun the_recorder_starts_with_the_tape_writer_and_reads_the_tape_read_only() {
        val hour = src("engine/truth/LaunchHour8628.kt")
        assertTrue(hour.substringAfter("private fun drain() {").substringBefore("while (true)").contains("RunnerChartStore9521.start9521()"))
        assertTrue(hour.contains("internal fun dbFile9521(): File? = AATEApp.appContextOrNull()?.getDatabasePath(NAME)"))
        val store = src("engine/truth/RunnerChartStore9521.kt")
        assertTrue(store.contains("priority = Thread.MIN_PRIORITY"))
        assertTrue(store.contains("SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY)"))
        assertTrue("the tape walk reads one line per coin and stretch of rows", store.contains("FROM trade WHERE rowid > ? AND rowid <= ? AND p > 0 AND t > 0 GROUP BY m"))
        assertFalse("no query hands back one row per stored print for the walk", store.contains("SELECT rowid,m,t,p FROM trade"))
        assertTrue(store.contains("SELECT t,p,side,v,r,w FROM trade WHERE m=? AND t >= ? AND t < ? ORDER BY t,s,side"))
        // the bot's own runner bar, not a second number
        assertTrue(store.contains("1.0 + RunnerCapture8017.RUNNER_PEAK_PCT_8017 / 100.0"))
        assertTrue(store.contains("RunnerCapture8017.restorableRuns8169(AdmissionRunnerTrace8144.traces8144(), now)"))
    }

    @Test
    fun the_recorder_adds_no_feed_no_network_call_and_nothing_on_the_print_path() {
        val store = src("engine/truth/RunnerChartStore9521.kt")
        val chart = src("engine/truth/RunnerChart9521.kt")
        for (banned in listOf("okhttp", "HttpURLConnection", "Helius", "Jupiter", "GeckoTerminal", "Birdeye", "DexScreener", "WebSocket"))
            assertFalse("$banned in the recorder", store.contains(banned, ignoreCase = true) || chart.contains(banned, ignoreCase = true))
        assertFalse("the pure fold must stay free of Android", chart.contains("import android"))
        assertFalse(src("engine/truth/TradeTape8100.kt").contains("9521"))
        // it never writes to the tape's own database
        assertFalse(store.contains("INSERT OR IGNORE INTO trade")); assertFalse(store.contains("DELETE FROM trade"))
    }

    @Test
    fun the_recorder_decides_nothing() {
        val store = src("engine/truth/RunnerChartStore9521.kt")
        for (banned in listOf("FinalDecisionGate", "Executor", "CandidateAdmission", "liveBuy", "liveSell", "LaneExitEngine", "SmartSizer"))
            assertFalse("$banned in the recorder", store.contains(banned))
        val callers = File("src/main/kotlin/com/lifecyclebot").walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }
            .filter { it.readText().contains("RunnerChartStore9521.") }.map { it.name }.toSortedSet()
        // V5.0.9856 — R146 amended: the recorder still decides nothing; FuelFade9844 (R305) reads a held coin's chart fold off its own thread to sell
        assertTrue("callers were $callers", callers == sortedSetOf("FuelFade9844.kt", "LaunchHour8628.kt", "PipelineHealthCollector.kt", "ReportCopyDialog8198.kt", "RunnerChartStore9521.kt") ||
            callers == sortedSetOf("FuelFade9844.kt", "LaunchHour8628.kt", "PipelineHealthCollector.kt", "ReportCopyDialog8198.kt"))
        assertFalse("the recorder never reads the exit", store.contains("FuelFade"))
    }

    @Test
    fun the_report_prints_the_charts_after_the_runner_rows_and_save_writes_one_small_file() {
        val report = src("engine/PipelineHealthCollector.kt")
        val after = report.substringAfter("RunnerCapture8017.coinSection9395()")
        assertTrue(after.substringBefore("HEAP LOG").contains("com.lifecyclebot.engine.truth.RunnerChartStore9521.section9521()"))
        val save = src("ui/ReportCopyDialog8198.kt")
        assertTrue(save.contains("com.lifecyclebot.engine.truth.RunnerChartStore9521.export9521(app.cacheDir, System.currentTimeMillis())"))
        assertTrue(save.contains("\"aate_runner_charts_\${System.currentTimeMillis()}.jsonl\""))
    }
}
