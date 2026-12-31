package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneGrade9077
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9077 — each lane is graded on its own target, stop, trail and hold over the coin's witnessed chain path, checked
 * against hand-worked paths; the lane pocket reads that grade, and the report sets each lane's admitted against its refused.
 */
class Aate9077LaneGradeTest {
    private val g = LaneGrade9077
    private val t0 = 1_800_000_000_000L
    private val gap = 180_000L
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    /** Points every 30 s from the decision at the given gross % (entry 1.0 USD). */
    private fun path(vararg pct: Double) = pct.mapIndexed { i, p -> t0 + i * 30_000L to 1.0 + p / 100.0 }
    private fun d(lane: String) = LaneGrade9077.DESIGNS_9077.getValue(lane)

    @Test fun theStopComesFirst() {
        // SHITCOIN tp 25 / sl 10: -12 % at 60 s, then +40 % — a stop, at the observed price
        val r = g.grade9077(d("SHITCOIN"), path(0.0, 5.0, -12.0, 40.0), t0, t0 + 3_600_000L, 3.0, gap)!!
        assertEquals("SL", r.kind); assertEquals(-15.0, r.net, 1e-9); assertEquals(60L, r.heldS)
    }

    @Test fun theTargetFillsAtTheTarget() {
        val r = g.grade9077(d("SHITCOIN"), path(0.0, 10.0, 31.0), t0, t0 + 3_600_000L, 3.0, gap)!!
        assertEquals("TP", r.kind); assertEquals(22.0, r.net, 1e-9)
    }

    @Test fun aPriceBeforeDecisionCannotCreateAProfitableEntry() {
        val pts = listOf(t0 - 1000L to 1.0, t0 + 1000L to 10.0, t0 + 2000L to 8.0)
        val result = g.grade9077(d("SHITCOIN"), pts, t0, t0 + 3000L, 3.0, gap)!!
        assertEquals("SL", result.kind)
        assertEquals(-23.0, result.net, 1e-6)
        assertNull(g.grade9077(d("SHITCOIN"), pts, t0, t0 + 1500L, 3.0, gap))
        assertNull(g.grade9077(d("SHITCOIN"), pts, t0, t0 + 3000L, Double.NaN, gap))
    }

    @Test fun theHoldEndsTheTrade() {
        // MANIPULATED: 4 min force exit; flat +5 % for 6 minutes — out at the first point at 4 min
        val pts = path(*DoubleArray(13) { if (it == 0) 0.0 else 5.0 })
        val r = g.grade9077(d("MANIPULATED"), pts, t0, t0 + 3_600_000L, 3.0, gap)!!
        assertEquals("TIME", r.kind); assertEquals(240L, r.heldS); assertEquals(2.0, r.net, 1e-6)
    }

    @Test fun theTrailLocksTheRun() {
        // MOONSHOT: trail 12 from +10; up to +50 then -> +30 (line at 1.5 x 0.88 = +32 %): out at +30
        val r = g.grade9077(d("MOONSHOT"), path(0.0, 20.0, 50.0, 40.0, 30.0), t0, t0 + 3_600_000L, 3.0, gap)!!
        assertEquals("TRAIL", r.kind); assertEquals(27.0, r.net, 1e-6)
        // and a coin still under -6 % at 20 min is dead
        val dead = path(*DoubleArray(45) { if (it == 0) 0.0 else -8.0 })
        assertEquals("DEAD", g.grade9077(d("MOONSHOT"), dead, t0, t0 + 3_600_000L, 3.0, gap)!!.kind)
    }

    @Test fun aLongHoldOnAnHourRowIsOpenAndAHoleIsNoGrade() {
        val flat = path(*DoubleArray(121) { 3.0 })
        assertEquals("OPEN_AT_HORIZON", g.grade9077(d("BLUECHIP"), flat, t0, t0 + 3_600_000L, 3.0, gap)!!.kind)
        assertNull("no entry point", g.grade9077(d("SHITCOIN"), flat, t0 - 300_000L, t0 + 3_600_000L, 3.0, gap))
        val holed = flat.filterIndexed { i, _ -> i !in 3..12 }
        assertNull("a gap over the limit", g.grade9077(d("SHITCOIN"), holed, t0, t0 + 3_600_000L, 3.0, gap))
        assertEquals(3_600_000L, g.recordHorizonMs9077(8L * 60_000L))
        assertEquals(24L * 3_600_000L, g.recordHorizonMs9077(8L * 3_600_000L))
    }

    @Test fun theRowCarriesTheGradeAndTheRecordSplitsAdmittedFromRefused() {
        g.resetForTest9077()
        try {
            val row = "{\"t\":$t0,\"horizonMs\":3600000,\"mint\":\"GradeMint\",\"lane\":\"SHITCOIN\",\"admitted\":true,\"cost\":3,\"net\":10,\"reason\":\"NATIVE_READY\"}"
            val out = g.stamp9077(row) { path(0.0, 10.0, 31.0) }
            val e = JSONObject(out).getJSONObject("laneExit9077")
            assertEquals("TP", e.getString("kind")); assertEquals(22.0, e.getDouble("net"), 1e-9)
            assertEquals("tp25/sl10/8m", e.getString("design"))
            assertEquals("once", out, g.stamp9077(out) { path(0.0, -20.0) })
            g.stamp9077(row.replace("\"admitted\":true", "\"admitted\":false")) { path(0.0, -12.0) }
            g.stamp9077(row.replace("GradeMint", "OtherMint").replace("\"admitted\":true", "\"admitted\":false")) { path(0.0, 30.0) }
            val line = g.statusLine9077()
            assertTrue(line, line.contains("SHITCOIN[tp25/sl10/8m]{admitted n1 +22.0±0.0 med+22.0 win100% | refused n2 +3.5±18.5 med+3.5 win50% | launch<60s"))
            assertEquals("a lane with no design is left as it was", row.replace("SHITCOIN", "LPSTATE8725_PENDING"),
                g.stamp9077(row.replace("SHITCOIN", "LPSTATE8725_PENDING")) { path(0.0, 30.0) })
            assertTrue(g.statusLine9077().contains("rowsGraded=3"))
        } finally { g.resetForTest9077() }
    }

    @Test fun wired() {
        val rows = src("engine/truth/ResearchRows8877.kt")
        assertTrue(rows.contains("val stamped9075 = try { LaneGrade9077.stamp9077(stamp9075(safeLine)) }"))
        assertTrue(rows.contains("FilterLedger9078.learn9078(stamped9075)"))   // V5.0.9955 (R955): the lane pocket is no longer fed
        // superseded by V5.0.9308: missing managed proof cannot fall through to endpoint/peak-based labels.
        val pocket = src("engine/truth/LanePocket8934.kt")
        assertTrue(pocket.contains("val lane9077 = if (managed9308) CoinGrades9286.modeledNet9290(o) else null"))
        assertTrue(pocket.contains("val graded = LanePocketBasis9308.outcome(lane, h8991, hold9308, net, lane9077)"))
        assertFalse(pocket.contains("val graded = lane9077 ?:"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("LaneGrade9077.statusLine9077()"))
    }
}
