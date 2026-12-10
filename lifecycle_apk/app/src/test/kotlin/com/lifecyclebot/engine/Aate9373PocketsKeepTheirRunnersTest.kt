package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LanePocket8934
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9373 — owner, 10 Dec 19:48: pockets keep their runners, read holders and venue, and re-mine every 20 minutes. */
class Aate9373PocketsKeepTheirRunnersTest {
    @Test fun aRunnerPocketProvesOnItsWholeMean() {
        // 40 coins: every fifth runs +250 %, the rest -15 %: mean +38 %, mean without the best three far lower
        val v = (0 until 40).map { if (it % 5 == 0) 250.0 else -15.0 }.sorted()
        val mean = v.average(); val se = kotlin.math.sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size / v.size)
        assertTrue(LanePocket8934.runnersCounted9373(true, mean, se, 2.0, v))
        assertFalse("both halves must pay", LanePocket8934.runnersCounted9373(false, mean, se, 2.0, v))
        val one = (List(39) { -5.0 } + 2_000.0).sorted()
        val m1 = one.average(); val s1 = kotlin.math.sqrt(one.sumOf { (it - m1) * (it - m1) } / one.size / one.size)
        assertFalse("one coin alone is not a pocket", LanePocket8934.runnersCounted9373(true, m1, s1, 0.5, one))
        assertFalse("thin", LanePocket8934.runnersCounted9373(true, mean, se, 2.0, v.take(20)))
    }

    @Test fun holdersAndVenueAreFeatures() {
        assertEquals(listOf("top10=<20", "venue=PUMPSWAP"), LanePocket8934.holderVenue9373(12.0, 1.0))
        assertEquals(listOf("top10=60+", "venue=CURVE"), LanePocket8934.holderVenue9373(70.0, 0.0))
        assertTrue(LanePocket8934.holderVenue9373(Double.NaN, Double.NaN).isEmpty())
        val f = LanePocket8934.features8934("MINTpump", "BASE_START", "S", 20.0, 1.0, 9_000.0, 15_000.0, top10 = 15.0, venue = 4.0)
        assertTrue(f.contains("top10=<20") && f.contains("venue=METEORA"))
        val row = JSONObject().put("t", 5L).put("mint", "M1").put("lane", "CORE")
            .put("precursor9049", JSONObject().put("v", 1).put("assetId", "M1").put("lane", "CORE").put("atMs", 5L).put("top", 18.5).put("venue", 1.0))
        assertEquals(18.5 to 1.0, LanePocket8934.rowHolderVenue9373(row))
    }

    @Test fun theWiring() {
        val p = File("src/main/kotlin/com/lifecyclebot/engine/truth/LanePocket8934.kt").readText()
        assertTrue(p.contains("if (runnersCounted9373(halvesOk, mean, se, z, sorted)) { out += c9012; continue }"))
        assertTrue(p.contains("private const val MINE_EVERY_MS_8934 = 20L * 60_000L"))
        assertTrue(p.contains("raw.top, LearnerColumns8798.valueOf8873(raw.ext, \"venue\")).toSet()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("Pockets keep their runners, read holders and venue, and slide (9373)"))
    }
}
