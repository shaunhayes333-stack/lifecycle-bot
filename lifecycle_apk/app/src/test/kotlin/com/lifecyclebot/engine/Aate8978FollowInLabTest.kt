package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ResearchFollow8884
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * V5.0.8978 — the research follow-up runs in the lab process: the waits go over as whole files, the finished rows come back
 * as whole files read once, the trading process follows itself only if the lab never reports, and without an app (these
 * tests) it follows here exactly as before.
 */
class Aate8978FollowInLabTest {
    private val f = ResearchFollow8884

    @Test fun aChannelFileIsWholeOrNotThereAndIsReadOnceInOrder() {
        val dir = Files.createTempDirectory("lab8978").toFile()
        try {
            fun row(id: String) = org.json.JSONObject().put("id", id).toString()
            assertTrue(f.writeAtomic8978(dir, f.OUT_PREFIX_8978, listOf(row("b1"), row("b2")), 1_000L, 2L))
            assertTrue(f.writeAtomic8978(dir, f.OUT_PREFIX_8978, listOf(row("a1")), 1_000L, 1L))
            assertTrue(f.writeAtomic8978(dir, f.OUT_PREFIX_8978, listOf(row("c1")), 2_000L, 10L))
            assertTrue(f.writeAtomic8978(dir, f.IN_PREFIX_8978, listOf("w1"), 1_000L, 3L))
            File(dir, f.OUT_PREFIX_8978 + "999_000000001" + f.ROWS_SUFFIX_8978 + ".tmp").writeText("half\n")   // a file still being written
            val filed = ArrayList<String>()
            val append: (List<com.lifecyclebot.engine.truth.ResearchRows8877.FollowRow9320>, (Boolean) -> Unit) -> Unit = { rows, ack ->
                filed.addAll(rows.map { org.json.JSONObject(it.line).getString("id") }); ack(true)
            }
            assertEquals(3, f.consumeOutputFiles9320(dir, 3_000L, prepare = { line, _, ready -> ready(line, 3_000L) }, append = append))
            assertEquals(listOf("a1", "b1", "b2", "c1"), filed)
            assertEquals(0, f.consumeOutputFiles9320(dir, 3_000L, prepare = { line, _, ready -> ready(line, 3_000L) }, append = append))
            assertTrue("output ACK does not consume an input obligation", dir.listFiles()!!.any { it.name.startsWith(f.IN_PREFIX_8978) && it.readText() == "w1\n" })
            assertTrue("the unfinished file is left alone", dir.listFiles()!!.any { it.name.endsWith(".tmp") })
        } finally { dir.deleteRecursively() }
    }

    @Test fun theTradingProcessTakesTheFollowBackOnlyAfterTheLabIsSilent() {
        val min = 60_000L
        assertFalse(f.fellSilent8978(9 * min, 0L, 0L))
        assertTrue(f.fellSilent8978(11 * min, 0L, 0L))
        assertFalse("a report resets the clock", f.fellSilent8978(11 * min, 0L, 5 * min))
        assertFalse("an old report from a previous run does not count against a fresh ask", f.fellSilent8978(11 * min, 5 * min, 1L))
        assertEquals(10 * min, f.FALLBACK_MS_8978)
    }

    @Test fun withoutTheAppTheFollowStaysHere() {
        f.resetForTest8884()
        f.note8884(1_000L, "So11111111111111111111111111111111111111112", "CORE", true, "S", "SETUP", 1.0, 0.5, 50_000.0, 20_000.0, 3.0, 1.0, "R")
        assertEquals(1, f.pendingForTest8884().size)
        assertTrue(f.statusLine8884().contains("followLab8978[where=here "))
        f.resetForTest8884()
    }

    @Test fun wired() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ResearchFollow8884.kt").readText()
        assertTrue(src.contains("if (labMode8978) { buffer8978(encode8884(w)); return }"))
        // 9320 preserves this test identity while strengthening whole-file handoff to a durable write ACK.
        assertTrue(src.contains("completeBatch9320(done, again, rows9320, nowMs)"))
        assertTrue(src.contains("if (labRole8978 && traderOwns8978()) return"))
        assertTrue(src.contains("dir8978()?.let { consumeOutputFiles9320(it, nowMs) }"))
        assertTrue(src.contains("ResearchRows8877.noteFollowBatch9320(rows, maxOf(nowMs, rows.maxOfOrNull { it.observedAtMs } ?: nowMs), done)"))
        val lab = File("src/main/kotlin/com/lifecyclebot/engine/LabProcess8906.kt").readText()
        assertTrue(lab.contains("if (kind == KIND_FOLLOW_8978) {"))
        assertTrue(lab.contains("if (!com.lifecyclebot.engine.truth.ResearchFollow8884.labFollowing8978()) stopSelf(startId)"))
        assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android:process=\":lab8906\""))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 163. The research follow-up runs in the lab (8978)"))
    }
}
