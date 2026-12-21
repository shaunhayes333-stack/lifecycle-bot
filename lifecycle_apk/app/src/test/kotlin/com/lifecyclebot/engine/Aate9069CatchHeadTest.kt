package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CatchHead9069
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.LaunchSniper8748
import com.lifecyclebot.engine.truth.TreeRanker8737
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9069 — the catch head learns "+25 % before the stop" from the hour research rows joined to their decision's features,
 * is armed only on its held-out coins, and an admitted pick holds on the stop it was graded at.
 */
class Aate9069CatchHeadTest {
    private val h = CatchHead9069
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun keysAndPathsFromTheRowsText() {
        val research = "{\"t\":1795718741421,\"horizonMs\":3600000,\"mint\":\"Dk6vpump\",\"lane\":\"QUALITY\",\"admitted\":false," +
            "\"cost\":2.8,\"net\":80.9,\"gross\":83.7,\"peakPct\":83.7,\"minPct\":-4.0,\"reason\":\"NATIVE_MCAP_TOO_LOW\"," +
            "\"path9013\":{\"dip\":-4.0,\"tPeakS\":600,\"gb5\":null}}"
        assertEquals("Dk6vpump|1795718741421", h.keyOf9069(research))
        assertEquals("Dk6vpump|1795666796526", h.keyOf9069("{\"t\":1795666796526,\"horizonMs\":900000,\"mint\":\"Dk6vpump\",\"lane\":\"QUALITY\"}"))
        assertNull(h.keyOf9069("{\"horizonMs\":900000,\"mint\":\"x\"}"))
        assertTrue(h.hourPathLine9069(research))
        assertFalse(h.hourPathLine9069(research.replace("3600000", "900000")))
        val p = h.pathOf9069(org.json.JSONObject(research))
        assertNotNull(p)
        assertNull("crypto lanes are not meme rows", h.pathOf9069(org.json.JSONObject(research.replace("QUALITY", "CRYPTO_BLUECHIP"))))
        assertNull("a sampled endpoint has no path", h.pathOf9069(org.json.JSONObject(research.replace("NATIVE_MCAP_TOO_LOW", "JUP_8884:x"))))
        // caught: +83.7 % with the low before the peak at -4 %; valued at the target, net of cost
        assertEquals(true, h.caught9069(p!!, 15.0))
        assertEquals(25.0, h.value9069(p, 15.0)!!, 1e-9)
    }

    @Test fun theStopFirstReadsAsStopped() {
        // the runner that dipped -18 % first: a loss under a 15 % stop, a catch under 25 %
        val dipFirst = CatchHead9069.Path9069(peak = 140.0, min = -18.0, dip = -18.0, gross = 90.0, cost = 3.0)
        assertEquals(false, h.caught9069(dipFirst, 15.0))
        assertEquals(-18.0, h.value9069(dipFirst, 15.0)!!, 1e-9)
        assertEquals(true, h.caught9069(dipFirst, 25.0))
        assertEquals(25.0, h.value9069(dipFirst, 25.0)!!, 1e-9)
        // neither: the hour's close, never under the stop
        val flat = CatchHead9069.Path9069(peak = 12.0, min = -8.0, dip = -8.0, gross = 4.0, cost = 3.0)
        assertEquals(false, h.caught9069(flat, 25.0))
        assertEquals(1.0, h.value9069(flat, 25.0)!!, 1e-9)
        val bled = CatchHead9069.Path9069(peak = 12.0, min = -40.0, dip = -2.0, gross = -40.0, cost = 3.0)
        assertEquals(-28.0, h.value9069(bled, 25.0)!!, 1e-9)
    }

    private fun rows(n: Int, t0: Long): List<CatchHead9069.Row9069> {
        val rnd = java.util.Random(9069L)
        return (0 until n).map { i ->
            val signal = rnd.nextDouble()
            val x = DoubleArray(TreeRanker8737.FEATURES.size) { Double.NaN }.also { it[0] = signal; it[1] = rnd.nextDouble() }
            val caught = signal > 0.6 || (signal > 0.3 && rnd.nextDouble() < 0.1)
            val p = if (caught) CatchHead9069.Path9069(60.0, -5.0, -5.0, 30.0, 3.0) else CatchHead9069.Path9069(6.0, -35.0, -35.0, -35.0, 3.0)
            CatchHead9069.Row9069("M$i", t0 + i * 600_000L, x, p)
        }
    }

    @Test fun armedOnlyOnTheHeldOutCoins() {
        val f = h.fit9069(rows(2_000, 1_800_000_000_000L), 1_800_000_000_000L)
        assertNotNull(f)
        assertTrue("the stop is one a position can hold", f!!.stop <= 25.0)
        assertTrue("picks n${f.test.n} caught ${f.test.hitRate}", f.test.n >= CatchHead9069.MIN_TEST_PICKS_9069 && f.test.hitRate > 0.8)
        assertTrue("every coin's first read is the baseline", f.base.hitRate < 0.6)
        assertTrue(f.armed)
        // a head that cannot tell catches from stops is never armed
        val noise = rows(2_000, 1_800_000_000_000L).mapIndexed { i, r ->
            CatchHead9069.Row9069(r.mint, r.t, r.x, if (i % 3 == 0) r.p else CatchHead9069.Path9069(6.0, -35.0, -35.0, -35.0, 3.0)) }
            .map { r -> CatchHead9069.Row9069(r.mint, r.t, r.x.copyOf().also { it[0] = 0.5; it[1] = 0.5 }, r.p) }
        assertFalse(h.fit9069(noise, 1_800_000_000_000L)?.armed ?: false)
        assertNull("too few coins to split", h.fit9069(rows(3, 1_800_000_000_000L), 0L))
    }

    @Test fun theProofBar() {
        val r = CatchHead9069.Record9069()
        repeat(59) { r.add(10.0 + it % 3, true, false) }
        assertFalse("59 picks", h.proves9069(r))
        r.add(12.0, true, true)
        assertTrue(h.proves9069(r))
        assertEquals(1.0 / 60.0, r.runnerRate, 1e-9)
    }

    @Test fun theDatasetJoinReadsOnlyMatchedDecisions() {
        // superseded by V5.0.9071 — the joined coin is not a pump.fun launch (a launch's rows are skipped below)
        val research = sequenceOf(
            "{\"t\":1800000002000,\"horizonMs\":3600000,\"mint\":\"Lpump\",\"lane\":\"SHITCOIN\",\"cost\":3,\"gross\":40,\"peakPct\":60,\"minPct\":-3,\"reason\":\"NATIVE_READY\",\"path9013\":{\"dip\":-3,\"tPeakS\":300,\"gb5\":null}}",
            "{\"t\":1800000000000,\"horizonMs\":3600000,\"mint\":\"Ameteora\",\"lane\":\"SHITCOIN\",\"cost\":3,\"gross\":40,\"peakPct\":60,\"minPct\":-3,\"reason\":\"NATIVE_READY\",\"path9013\":{\"dip\":-3,\"tPeakS\":300,\"gb5\":null}}",
            "{\"t\":1800000001000,\"horizonMs\":900000,\"mint\":\"Bpump\",\"lane\":\"SHITCOIN\",\"cost\":3,\"peakPct\":60,\"minPct\":-3}")
        val dataset = sequenceOf(
            "{\"t\":1800000002000,\"horizonMs\":900000,\"mint\":\"Lpump\",\"lane\":\"SHITCOIN\",\"liq\":5000,\"mcap\":9000,\"age\":1.4,\"cost\":3,\"net\":-12}",
            "{\"t\":1800000000000,\"horizonMs\":900000,\"mint\":\"Ameteora\",\"lane\":\"SHITCOIN\",\"liq\":5000,\"mcap\":9000,\"age\":1.4,\"cost\":3,\"net\":-12}",
            "{\"t\":1800000000000,\"horizonMs\":300000,\"mint\":\"Ameteora\",\"lane\":\"SHITCOIN\",\"liq\":5000,\"mcap\":9000,\"age\":1.4,\"cost\":3,\"net\":-4}",
            "{\"t\":1800000001000,\"horizonMs\":900000,\"mint\":\"Bpump\",\"lane\":\"SHITCOIN\",\"liq\":5000,\"mcap\":9000,\"age\":1.4,\"cost\":3,\"net\":-4}")
        val out = h.rowsOf9069(research, dataset, epochMs = 0L)
        assertEquals("one decision, once; the launch is not the catch head's", 1, out.size)
        assertEquals("Ameteora", out[0].mint)
        assertTrue(h.launchMint9071("Lpump") && !h.launchMint9071("Ameteora"))
        assertEquals(TreeRanker8737.FEATURES.size, out[0].x.size)
        assertEquals(9000.0, out[0].x[TreeRanker8737.FEATURES.indexOf("mcap")], 1e-9)
        assertEquals("the 15-minute label is not the target", true, h.caught9069(out[0].p, 15.0))
        assertTrue(h.stands9069(1_000L, 1_000L + CatchHead9069.FIRE_TTL_MS_9069))
        assertFalse("a later read is not the graded entry", h.stands9069(1_000L, 2_000L + CatchHead9069.FIRE_TTL_MS_9069))
    }

    @Test fun invalidRowDoesNotConsumeMatchingPath9672() {
        val research = sequenceOf(
            "{\"t\":1800000000000,\"horizonMs\":3600000,\"mint\":\"Ameteora\",\"lane\":\"SHITCOIN\",\"cost\":3,\"gross\":40,\"peakPct\":60,\"minPct\":-3,\"reason\":\"NATIVE_READY\",\"path9013\":{\"dip\":-3,\"tPeakS\":300,\"gb5\":null}}"
        )
        val dataset = sequenceOf(
            "{\"t\":1800000000000,\"horizonMs\":900000,\"mint\":\"Ameteora\",\"lane\":\"SHITCOIN\",\"liq\":5000,\"age\":1.4,\"cost\":3,\"net\":-12}",
            "{\"t\":1800000000000,\"horizonMs\":900000,\"mint\":\"Ameteora\",\"lane\":\"SHITCOIN\",\"liq\":5000,\"mcap\":9000,\"age\":1.4,\"cost\":3,\"net\":-12}",
        )
        val out = h.rowsOf9069(research, dataset, epochMs = 0L)
        assertEquals("invalid row missing mcap must not consume the matching research path before a valid row arrives", 1, out.size)
        assertEquals("Ameteora", out[0].mint)
    }

    @Test fun anAdmittedPickHoldsOnItsStop() {
        val f = h.fit9069(rows(2_000, 1_800_000_000_000L), 1_800_000_000_000L)!!
        h.publishForTest9069(f)
        try {
            val now = 1_800_000_000_000L
            h.noteAdmission9069("CatchMint", "SOME_OTHER_KIND", "ADMIT", now)
            assertNull(LaunchSniper8748.ruleStopMag8949("CatchMint", now + 1_000L))
            h.noteAdmission9069("CatchMint", CatchHead9069.KIND_9069, "DEFER", now)
            assertNull(LaunchSniper8748.ruleStopMag8949("CatchMint", now + 1_000L))
            h.noteAdmission9069("CatchMint", CatchHead9069.KIND_9069, "ADMIT", now)
            assertEquals(f.stop, LaunchSniper8748.ruleStopMag8949("CatchMint", now + 1_000L)!!, 1e-9)
            assertEquals(CatchHead9069.KIND_9069, LaunchSniper8748.ruleStopSource9069("CatchMint"))
            assertNull("an entry long after the admission is another trade", LaunchSniper8748.ruleStopMag8949("CatchMint", now + 3_600_000L))
        } finally { h.publishForTest9069(null) }
    }

    @Test fun wiredWhereTheArmedRecordsAre() {
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("CatchHead9069.evidence9069(ts, lane, cost8153, nowMs)"))
        assertTrue(adm.contains("CatchHead9069.noteAdmission9069(ts.mint, k, it.terminal.name, nowMs)"))
        // superseded by V5.0.9073 — the launch-age head follows it in the same set
        assertTrue(adm.contains("CatchHead9069.KIND_9069,   // V5.0.9069"))
        assertTrue(LaneAuthority8577.answersPriors8874(CatchHead9069.KIND_9069))
        assertTrue("catchHead9069" in JobCost8813.GATED_9033)
        assertTrue(src("engine/cortex/StopAuthority7887.kt").contains("LaunchSniper8748.ruleStopSource9069(ts.mint)"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("CatchHead9069.statusLine9069()"))
        // one feature recipe for every learner of the dataset
        assertTrue(src("engine/truth/TreeRanker8737.kt").contains("val x = rowVector9069(o, mint, lane)"))
    }
}
