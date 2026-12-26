package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerHunter9230
import com.lifecyclebot.engine.truth.RunnerLlm9230
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9230 — owner, 3 Dec 22:46: a separate module, trained and wired to find the runners and push them into the buy flow,
 * with the onboard LLM grading tokens, and the buy / hold / stop / sell logic rebuilt where it fails. Trees trained on 46,537
 * launches' first-hour paths; walk-forward picks (filled 20 s after) n683 +15.5 % +/- 4.1 on every day, every first cross +1.9 %.
 */
class Aate9230RunnerHunterTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val model by lazy { RunnerHunter9230.parseModel9230(File("src/main/assets/${RunnerHunter9230.ASSET_9230}").readText()) }
    private val parity by lazy { JSONArray(File("src/test/resources/runner_hunter_9230_parity.json").readText()) }

    private fun factRow(o: JSONObject?): DoubleArray? = o?.let {
        fun d(k: String) = if (it.has(k) && !it.isNull(k)) it.getDouble(k) else Double.NaN
        doubleArrayOf(d("bundlePct"), d("sniperPct"), d("uniqueBuyers"), d("bundleBuyers"), d("sniperBuyers"), d("top1Pct"), d("top5Pct"), d("prints"))
    }

    @Test fun theShippedModelReadsAndScoresAsTrained() {
        assertEquals(150, model.trees)
        assertEquals(45, model.names.size)
        assertTrue(model.cut > 10.0 && model.cut < 20.0)
        for (k in 0 until parity.length()) {
            val o = parity.getJSONObject(k)
            val bars = o.getJSONArray("bars").let { a -> List(a.length()) { r -> a.getJSONArray(r).let { b -> DoubleArray(b.length()) { b.getDouble(it) } } } }
            val dev = if (o.isNull("dev")) null else o.getJSONArray("dev").let { a -> DoubleArray(3) { a.optDouble(it, Double.NaN) } }
            val x = RunnerHunter9230.features9230(bars, o.getInt("i"), o.getInt("thr"), factRow(o.optJSONObject("fact")), dev)
            val want = o.getJSONArray("x")
            assertEquals(want.length(), x.size)
            for (j in x.indices) {
                if (want.isNull(j)) assertTrue("fixture $k column ${model.names[j]} is missing", x[j].isNaN())
                else assertEquals("fixture $k column ${model.names[j]}", want.getDouble(j), x[j], 1e-9 * maxOf(1.0, kotlin.math.abs(want.getDouble(j))))
            }
            assertEquals("fixture $k score", o.getDouble("score"), model.predict(x), 1e-6)
        }
    }

    @Test fun theExitIsTheTrainedOne() {
        fun bar(t: Double, h: Double, l: Double, c: Double) = doubleArrayOf(t, c, h, l, c, 1.0, 0.0, 0.1, 0.0)
        // a run to +60 %, then a 15 % fall from the peak: sold at the next bar's close
        val run = listOf(bar(0.0, 1.0, 1.0, 1.0), bar(10.0, 1.3, 1.2, 1.3), bar(20.0, 1.6, 1.5, 1.6), bar(30.0, 1.6, 1.35, 1.36), bar(40.0, 1.4, 1.3, 1.30))
        assertEquals(30.0, RunnerHunter9230.simExit9230(run, 0, 1.0), 1e-9)
        // the stop: a fall through -15 % before any run, sold a bar later
        val dump = listOf(bar(0.0, 1.0, 1.0, 1.0), bar(10.0, 1.05, 0.80, 0.82), bar(20.0, 0.8, 0.7, 0.70))
        assertEquals(-30.0, RunnerHunter9230.simExit9230(dump, 0, 1.0), 1e-9)
        assertTrue(RunnerHunter9230.trailBreached9230(35.0, 60.0))
        assertFalse(RunnerHunter9230.trailBreached9230(40.0, 60.0))
        assertFalse("not armed under +25 %", RunnerHunter9230.trailBreached9230(5.0, 24.0))
    }

    @Test fun aPickIsAnArmedFireWithItsOwnBandAndHold() {
        RunnerHunter9230.resetForTest9230()
        val mint = "Hunt9230AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
        val now = System.currentTimeMillis()
        assertNull(RunnerHunter9230.fireRecord9230(mint, now))
        assertNull("no pick: the guards decide as before", RunnerHunter9230.bandAnswer9230(null, mint, 1.0, now))
        RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(now, 1.0e-5, 30.0, 1, 120.0))
        assertTrue(RunnerHunter9230.liveFire9230(mint, now))
        assertEquals(now, RunnerHunter9230.activePickAt(mint, now))
        assertNull(RunnerHunter9230.activePickAt(mint, now + RunnerHunter9230.FIRE_WINDOW_MS_9230 + 1))
        // superseded by V5.0.9561 (R155) — the pick carries its own coin's score, not the shipped book's mean
        assertEquals(30.0, RunnerHunter9230.fireRecord9230(mint, now)!!, 1e-9)
        val pick = RunnerHunter9230.evidence9230(mint, now)!!.hunterPick!!
        assertNull(RunnerHunter9230.bandAnswer9230(null, mint, 1.3e-5, now))
        assertEquals(false, RunnerHunter9230.bandAnswer9230(pick.copy(identity9326 = pick.identity9326 + 1L), mint, 1.3e-5, now))
        assertEquals(false, RunnerHunter9230.bandAnswer9230(pick.copy(priceUsd = 1.1e-5), mint, 1.3e-5, now))
        assertEquals(true, RunnerHunter9230.bandAnswer9230(pick, mint, 1.3e-5, now))
        assertEquals(true, RunnerHunter9230.bandAnswer9230(pick, mint, 0.92e-5, now))
        assertEquals(false, RunnerHunter9230.bandAnswer9230(pick, mint, 1.45e-5, now))
        assertEquals(false, RunnerHunter9230.bandAnswer9230(pick, mint, 0.85e-5, now))
        assertFalse("past its window", RunnerHunter9230.liveFire9230(mint, now + RunnerHunter9230.FIRE_WINDOW_MS_9230 + 1))
        assertEquals(false, RunnerHunter9230.bandAnswer9230(pick, "anotherMint", 1.0e-5, now))
        assertEquals(false, RunnerHunter9230.bandAnswer9230(pick, mint, 1.0e-5, now + RunnerHunter9230.FIRE_WINDOW_MS_9230 + 1))
        assertEquals(listOf(mint), RunnerHunter9230.targets9230(listOf("other", mint), now))
        RunnerHunter9230.resetForTest9230()  // process lost discovery state; position retains the sealed exit
        // the trail needs two distinct marks under the line
        assertFalse(RunnerHunter9230.trailDue9230("p1", 35.0, 60.0, now + 60_000L))
        assertTrue(RunnerHunter9230.trailDue9230("p1", 34.0, 60.0, now + 61_000L))
        RunnerHunter9230.resetForTest9230()
    }

    @Test fun itDisarmsOnItsOwnLosingRecord() {
        RunnerHunter9230.resetForTest9230()
        assertTrue(RunnerHunter9230.armed9230())
        repeat(RunnerHunter9230.MIN_FORWARD_N_9230) { RunnerHunter9230.gradeForTest9230(if (it % 5 == 0) 2.0 else -12.0, 0.1) }
        assertFalse("the pooled book still reports its loss", RunnerHunter9230.armed9230())
        val mint = "Hunt9230BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBpump"
        RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(System.currentTimeMillis(), 1.0e-5, 30.0, 1, 120.0))
        // superseded by V5.0.9561 (R155) — was assertNull("a disarmed module fires nothing"): other coins' record switches no pick
        assertEquals("the coin's own score", 30.0, RunnerHunter9230.fireRecord9230(mint)!!, 1e-9)
        RunnerHunter9230.resetForTest9230()
        repeat(RunnerHunter9230.MIN_FORWARD_N_9230) { RunnerHunter9230.gradeForTest9230(if (it % 2 == 0) 40.0 else -15.0, 1.0) }
        RunnerHunter9230.pickForTest9230(mint, RunnerHunter9230.Pick9230(System.currentTimeMillis(), 1.0e-5, 30.0, 1, 120.0))
        // superseded by V5.0.9561 — was 12.5 (the pooled forward mean)
        assertEquals("its own score, not the pooled book", 30.0, RunnerHunter9230.fireRecord9230(mint)!!, 1e-9)
        RunnerHunter9230.resetForTest9230()
    }

    @Test fun theLlmGradeIsReadAndEarnsItsPlace() {
        assertEquals(72, RunnerLlm9230.parse9230("```json\n{\"grade\": 72, \"archetype\": \"cat meme\"}\n```"))
        assertEquals(40, RunnerLlm9230.parse9230("{\"grade\":\"40\",\"why\":\"copycat\"}"))
        assertNull(RunnerLlm9230.parse9230("no idea"))
        assertNull(RunnerLlm9230.parse9230("{\"grade\": 250}"))
        assertTrue(RunnerLlm9230.prompt9230("Cat King", "CATK", null, Triple(3, 1, 2), 45).contains("prior_runners=1"))
        // no edge: not adopted; a clear edge: adopted at the median
        val flat = List(200) { doubleArrayOf((it % 100).toDouble(), if (it % 3 == 0) 20.0 else -10.0) }
        assertNull(RunnerLlm9230.adopt9230(flat))
        val sharp = List(200) { val g = (it % 100).toDouble(); doubleArrayOf(g, if (g >= 50) 25.0 + (it % 7) else -12.0 - (it % 5)) }
        assertEquals(50.0, RunnerLlm9230.adopt9230(sharp)!!, 1e-9)
        assertFalse("never filters before adoption", RunnerLlm9230.filters9230("any"))
    }

    @Test fun wired() {
        assertTrue(src("engine/truth/TradeTape8100.kt").contains("RunnerHunter9230.onPrint9230(mint, eventMs, recvMs, stored, sol, isBuy)"))
        assertTrue(src("network/PumpFunWS.kt").contains("RunnerLlm9230.onCreate9230(mint, name, symbol)"))
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue("the pick is read before every other market record", adm.indexOf("RunnerHunter9230.evidence9230(ts.mint, nowMs)") in 1 until adm.indexOf("yield(ReadyPocket9161.evidence9161("))
        assertTrue(adm.contains("RunnerHunter9230.KIND_9230)"))
        val la = src("engine/truth/LaneAuthority8577.kt")
        // V5.0.9576 — the pick's kind is pinned inside the set of kinds that answer the lane priors, not by the bracket that
        // closed the set while it was the last entry: 5.0.9569 added the deep pool after it, and this line failed unseen
        // because the test sources had stopped compiling one build earlier.
        val answering9576 = la.substringAfter("private val PRIOR_ANSWERING_KINDS_8874: Set<String> = setOf(", "").substringBefore("\n\n")
        assertTrue(la.contains("RunnerHunter9230.fireRecord9230(c.mint)") && answering9576.contains("RunnerHunter9230.KIND_9230"))
        assertTrue(src("engine/HunterWindow8293.kt").contains("runnerPicks9230(all, nowMs) + HandoffPriority8190.windowTargets8190"))
        assertTrue(src("engine/DecisionWindow9145.kt").contains("RunnerHunter9230.bandAnswer9230(pick, mint, execPx, nowMs)"))
        assertTrue(src("engine/truth/EntryEconomics8329.kt").contains("RunnerHunter9230.bandAnswer9230(intent.admissionProof?.hunterPick, ts.mint, px, nowMs)"))
        assertTrue(src("engine/EntryContinuity8418.kt").contains("RunnerHunter9230.bandAnswer9230(approved.admissionProof?.hunterPick, mint, executionPriceUsd)"))
        assertFalse(src("engine/truth/PerTokenRank9144.kt").substringAfter("fun gate9144(").substringBefore("fun passesAtGate9144(").contains("REFUSE_WEAK_9144"))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.indexOf("RunnerHunter9230.trailDue9230(") in 1 until bot.indexOf("val lane = try { RunnerDoctrine8584.entryLane8630(ts) }"))
        assertTrue(src("engine/truth/ForwardReturnLabeler7731.kt").contains("RunnerHunter9230.onDecision9230(ts.mint, admitted, reason, nowMs, lane9326 = l)"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("RunnerHunter9230.statusLine9230()"))
        assertTrue(src("engine/truth/LearningResetSweep7781.kt").contains("RunnerHunter9230.load9230(app)"))
        assertTrue(RunnerHunter9230.statusLine9230().startsWith("runnerHunter9230["))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 335. The runner hunter (9230)"))
    }
}
