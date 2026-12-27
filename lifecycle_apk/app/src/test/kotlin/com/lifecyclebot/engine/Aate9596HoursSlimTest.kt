package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HoursSlim9597
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9596 — the hours export keeps every row and the fields a per-coin replay over hours reads, and nothing bulky. */
class Aate9596HoursSlimTest {
    private val mint = "63hc4n3M1wjJCie9Ri1t78971Ky51uH3MBkr1dYBpump"
    private val row = "{\"t\":1797372553000,\"horizonMs\":3600000,\"mint\":\"$mint\",\"lane\":\"SHITCOIN\",\"admitted\":false," +
        "\"stage\":\"ADMISSION\",\"setup\":\"IGNITION_5M\",\"pred\":1.5,\"v3\":22.0,\"mcap\":2588.0,\"liq\":1200.0,\"cost\":5.8,\"net\":120.5," +
        "\"gross\":126.3,\"peakPct\":27265.0,\"heldPeakPct\":null,\"minPct\":-4.0,\"reason\":\"REFUSE:LIVE_STAGE_UNREAD_8711\"," +
        "\"quality9043\":\"PRICED\",\"verdict9075\":\"REFUSE:LIVE_STAGE_UNREAD_8711@SHITCOIN\",\"mkt9107\":\"PUMP_CURVE\"," +
        "\"diag8891\":{\"big\":\"" + "x".repeat(4000) + "\"},\"flow8924\":{\"a\":[1,2,3]},\"priceProof9043\":{\"p\":1}," +
        "\"path9013\":{\"dip\":-3.1,\"tPeakS\":25000,\"gb5\":40.0}}"

    @Test fun aRowKeepsItsCoinItsHourNumbersAndItsVerdict() {
        val o = org.json.JSONObject(HoursSlim9597.slimLine9597(row)!!)
        assertEquals("the full mint, case kept", mint, o.getString("mint"))
        assertEquals(1797372553000L, o.getLong("t"))
        assertEquals(3600000L, o.getLong("horizonMs"))
        assertEquals(27265.0, o.getDouble("peakPct"), 0.0)
        assertEquals(-4.0, o.getDouble("minPct"), 0.0)
        assertEquals(126.3, o.getDouble("gross"), 0.0)
        assertEquals(2588.0, o.getDouble("mcap"), 0.0)
        assertEquals(5.8, o.getDouble("cost"), 0.0)
        assertFalse(o.getBoolean("admitted"))
        assertEquals("REFUSE:LIVE_STAGE_UNREAD_8711@SHITCOIN", o.getString("verdict9075"))
        assertEquals("PRICED", o.getString("quality9043"))
        assertEquals(25000, o.getJSONObject("path9013").getInt("tPeakS"))
        assertFalse("an unread value stays absent, never zero", o.has("heldPeakPct"))
    }

    @Test fun equalObservationTimesStillKeepTheirDistinctSourcesAndRecipeOrigins() {
        for (source in listOf("CHAIN_READ", "JUP_RECEIPT", "FOLLOW_CHECK", "LABEL_MARK")) {
            val input = org.json.JSONObject(row).put("observationMs9480", 1797376153000L)
                .put("clockBasis9480", source).put("labelRecipeOrigin9043", "DECISION_FROZEN")
            val result = org.json.JSONObject(HoursSlim9597.slimLine9597(input.toString())!!)
            assertEquals(1797376153000L, result.getLong("observationMs9480"))
            assertEquals(source, result.getString("clockBasis9480"))
            assertEquals("DECISION_FROZEN", result.getString("labelRecipeOrigin9043"))
            assertFalse(result.has("priceProof9043"))
        }
    }

    @Test fun missingAndInvalidFactsDoNotTurnIntoRefusalsOrTextLabels() {
        for (v in listOf(org.json.JSONObject.NULL, "unknown", 3)) {
            val input = org.json.JSONObject(row).put("admitted", v)
                .put("clockBasis9480", org.json.JSONObject.NULL).put("mode9347", org.json.JSONObject.NULL)
            val result = org.json.JSONObject(HoursSlim9597.slimLine9597(input.toString())!!)
            for (key in listOf("admitted", "mode9347", "observationMs9480", "clockBasis9480", "labelRecipeOrigin9043")) {
                assertFalse(key, result.has(key))
            }
        }
        for (v in listOf(true, false, "true", "false")) {
            val input = org.json.JSONObject(row).put("admitted", v)
            assertEquals(v.toString().toBoolean(), org.json.JSONObject(HoursSlim9597.slimLine9597(input.toString())!!).getBoolean("admitted"))
        }
    }

    @Test fun theBulkyDetailIsLeftOut() {
        val slim = HoursSlim9597.slimLine9597(row)!!
        assertFalse(slim.contains("diag8891")); assertFalse(slim.contains("flow8924")); assertFalse(slim.contains("priceProof9043"))
        assertTrue("several times smaller", slim.length * 5 < row.length)
    }

    @Test fun aLineThatIsNotARowIsSkippedNotInvented() {
        assertNull(HoursSlim9597.slimLine9597("not json"))
        assertNull("no coin", HoursSlim9597.slimLine9597("{\"t\":1,\"peakPct\":5}"))
        assertNull("no time", HoursSlim9597.slimLine9597("{\"mint\":\"$mint\",\"peakPct\":5}"))
    }

    @Test fun theFileHasOneLinePerRowInOrder() {
        val dir = File(System.getProperty("java.io.tmpdir"), "hours9596_" + System.nanoTime()).apply { mkdirs() }
        try {
            val src = File(dir, "src.jsonl")
            src.writeText(row + "\n" + "garbage\n" + row.replace("3600000", "14400000") + "\n")
            val out = HoursSlim9597.export9597(src, dir)!!
            val lines = out.readLines()
            assertEquals(2, lines.size)
            assertEquals(3600000L, org.json.JSONObject(lines[0]).getLong("horizonMs"))
            assertEquals(14400000L, org.json.JSONObject(lines[1]).getLong("horizonMs"))
            assertNull("no rows, no file", HoursSlim9597.export9597(File(dir, "missing.jsonl"), dir))
        } finally { dir.deleteRecursively() }
    }

    @Test fun theReportSaveWritesItCompressedBesideTheOtherFiles() {
        val d = File("src/main/kotlin/com/lifecyclebot/ui/ReportCopyDialog8198.kt").readText()
        assertTrue(d.contains("HoursSlim9597.export9597(src, app.cacheDir)"))
        assertTrue(d.contains("saveGzip8985(app, f, \"aate_hours_9597_\${System.currentTimeMillis()}.jsonl\")"))
        assertTrue("the full research file is still saved", d.contains("saveDataset(app, it, \"aate_edge_research_8877_\${System.currentTimeMillis()}.jsonl\")"))
    }
}
