package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144
import com.lifecyclebot.engine.truth.HoursSlim9597
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9719 — the uploaded hours file also names the step that stopped each runner, and carries the kept price paths. */
class Aate9719HoursRunnerRecordsTest {
    @Test fun aRunnersTraceComesBackWholeAfterTheHoursRows() {
        val dir = File(System.getProperty("java.io.tmpdir"), "hours9719_" + System.nanoTime()).apply { mkdirs() }
        try {
            val mint = "63hc4n3M1wjJCie9Ri1t78971Ky51uH3MBkr1dYBpump"
            val trace = AdmissionRunnerTrace8144.fromJson8144(org.json.JSONObject().put("mint", mint).put("peakPct", 855.0)
                .put("detectedAtMs", 1797372553000L).put("natives", "SHITCOIN:Y:61:FLOW").put("fdgVerdict", "ALLOW").put("downstream", "LIVE_BUY_ABORTED"))
            val hours = File(dir, "hours.jsonl").apply { writeText("{\"mint\":\"$mint\",\"t\":1}\n") }
            val src = File(dir, "traces.jsonl").apply { writeText(AdmissionRunnerTrace8144.toJson8144(trace).toString() + "\nnot json\n") }
            assertEquals(1, HoursSlim9597.append9719(hours, HoursSlim9597.RUNNER_TRACE_9719, src))
            val lines = hours.readLines()
            assertEquals("the hours rows stay as they were", "{\"mint\":\"$mint\",\"t\":1}", lines[0])
            assertEquals(2, lines.size)
            val o = org.json.JSONObject(lines[1])
            assertEquals("RUNNER_TRACE_8144", o.getString("kind9719"))
            assertEquals(trace, AdmissionRunnerTrace8144.fromJson8144(o.getJSONObject("row")))
            assertNull("a runner line is not read as an hours row", HoursSlim9597.slimLine9597(lines[1]))
        } finally { dir.deleteRecursively() }
    }

    @Test fun aMissingRecordAddsNothing() {
        val f = File.createTempFile("hours9719", ".jsonl")
        try {
            f.writeText("a\n")
            assertEquals(0, HoursSlim9597.append9719(f, HoursSlim9597.RUNNER_CHART_9719, null))
            assertEquals(0, HoursSlim9597.append9719(f, HoursSlim9597.RUNNER_CHART_9719, File(f.path + ".none")))
            assertEquals("a\n", f.readText())
        } finally { f.delete() }
    }

    @Test fun theSavePutsBothRecordsInBeforeItIsCompressed() {
        val d = File("src/main/kotlin/com/lifecyclebot/ui/ReportCopyDialog8198.kt").readText()
        val add = d.indexOf("withRunnerRecords9719(app, f)")
        assertTrue(add in 1 until d.indexOf("\"aate_hours_9597_"))
        assertTrue(d.contains("RUNNER_TRACE_9719, com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144.export8144()"))
        assertTrue(d.contains("append9719(hours, slim.RUNNER_CHART_9719, c)"))
    }
}
