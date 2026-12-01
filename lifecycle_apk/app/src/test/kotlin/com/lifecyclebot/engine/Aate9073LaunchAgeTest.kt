package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.LaunchHour8628
import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.LaunchSniper8748
import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9073 — the launch-age head: rows at fixed early ages graded under the live ladder at the bot's delay, armed only on
 * its held-out launches, its fire held on the stop it was graded at.
 */
class Aate9073LaunchAgeTest {
    private val h = LaunchAge9073
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    /** A launch printing every 2 s for 30 min, each print [step] times the last, all live buys from new wallets. */
    private fun launch(mint: String, step: Double): Pair<LaunchHour8628.Launch8756, LaunchReplay8744.Path8748> {
        val n = 900
        val t = LongArray(n) { it * 2_000L }; val p = DoubleArray(n); var px = 1.0e-7
        for (i in 0 until n) { p[i] = px; px = if (px < 4.0e-7 || step < 1.0) px * step else px }
        val buy = BooleanArray(n) { true }; val live = BooleanArray(n) { true }; val sol = DoubleArray(n) { 0.5 }; val w = IntArray(n) { it }
        val r = LaunchHour8628.Launch8756(mint, 1_800_000_000_000L, t, p, buy, live, sol, w)
        return r to LaunchReplay8744.clean8748(t, p, buy, live, sol, w, r.bornMs)
    }

    @Test fun rowsAtEachAgeGradedAtTheBotsDelay() {
        val (r, path) = launch("RunnerPump9073", 1.02)
        val rows = h.rowsOf9073(r, path, 80.0, 10_000L, 3.0)
        assertEquals("one row per age", LaunchAge9073.AGES_S_9073.size, rows.size)
        assertEquals(LaunchAge9073.FEATURES_9073.size, rows[0].x.size)
        assertEquals("the age and the cap close the vector", 20.0, rows[0].x[LaunchAge9073.FEATURES_9073.size - 2], 0.0)
        assertTrue("it doubled before either stop", rows[0].doubled.all { it })
        assertTrue(rows[0].net.all { it.isFinite() && it > 0.0 })
        val (d, dpath) = launch("DumpPump9073", 0.98)
        val dump = h.rowsOf9073(d, dpath, 80.0, 10_000L, 3.0)
        assertTrue(dump.isNotEmpty() && dump.all { row -> row.doubled.none { it } && row.net.all { it < 0.0 } })
        assertNull("fewer than 3 live prints by the age", h.featuresAt9073(longArrayOf(0L, 25_000L), doubleArrayOf(1e-7, 1e-7),
            doubleArrayOf(1.0, 1.0), booleanArrayOf(true, true), booleanArrayOf(true, true), intArrayOf(1, 2), 20, 80.0))
        val line = h.encode9073(rows[0])
        val back = h.decode9073(line)!!
        assertEquals(rows[0].mint, back.mint); assertEquals(rows[0].ageS, back.ageS)
        assertTrue(rows[0].x.indices.all { i -> rows[0].x[i].isNaN() && back.x[i].isNaN() || rows[0].x[i] == back.x[i] })
        assertNull(h.decode9073("not\ta\trow"))
    }

    private fun synthetic(n: Int): List<LaunchAge9073.Row9073> {
        val rnd = java.util.Random(9073L)
        return (0 until n).map { i ->
            val sig = rnd.nextDouble()
            val x = DoubleArray(LaunchAge9073.FEATURES_9073.size) { Double.NaN }.also { it[0] = sig; it[1] = rnd.nextDouble() }
            val runs = sig > 0.6 || (sig > 0.3 && rnd.nextDouble() < 0.1)
            LaunchAge9073.Row9073("L$i", 1_800_000_000_000L + i * 120_000L, 20, x, booleanArrayOf(runs, runs),
                if (runs) doubleArrayOf(60.0, 60.0) else doubleArrayOf(-28.0, -33.0))
        }
    }

    @Test fun armedOnlyOnTheHeldOutLaunches() {
        val p = h.fit9073(synthetic(2_000), 1_900_000_000_000L)
        assertNotNull(p)
        assertTrue("held-out picks ${p!!.test.line()}", h.proves9073(p.test))
        assertTrue(p.base.mean < p.test.mean)
        val forward = LaunchAge9073.Rec9073().also { r -> repeat(100) { r.add(-5.0) } }
        assertTrue("a losing forward record disarms", h.forwardLosing9073(forward))
        assertFalse(h.forwardLosing9073(LaunchAge9073.Rec9073().also { r -> repeat(99) { r.add(-5.0) } }))
        assertNull(h.fit9073(synthetic(5), 0L))
    }

    @Test fun anArmedFireIsEvidenceAndHoldsOnItsGradedStop() {
        val p = h.fit9073(synthetic(2_000), 1_900_000_000_000L)!!
        val now = System.currentTimeMillis()
        try {
            h.publishForTest9073(p, isArmed = false)
            h.fireForTest9073("FirePump9073", LaunchAge9073.Fire9073(now, 30, 30.0, "FirePump9073|9073|30"))
            assertNull("shadow: no evidence", h.evidence9073("FirePump9073", now))
            h.publishForTest9073(p, isArmed = true)
            h.fireForTest9073("FirePump9073", LaunchAge9073.Fire9073(now, 30, 30.0, "FirePump9073|9073|30"))
            val e = h.evidence9073("FirePump9073", now)
            assertNotNull(e); assertEquals(LaunchAge9073.KIND_9073, e!!.kind); assertTrue(e.netOfCost)
            assertEquals("FirePump9073|9073|30", h.activeFireId9073("FirePump9073", now))
            assertNull("the fire stands for its window only", h.evidence9073("FirePump9073", now + LaunchAge9073.FIRE_TTL_MS_9073 + 1))
            h.noteAdmission9073("FirePump9073", LaunchAge9073.KIND_9073, "ADMIT", now)
            assertEquals("held at its graded 30 %, past the ordinary 25 % maximum", 30.0, LaunchSniper8748.ruleStopMag8949("FirePump9073", now + 1_000L)!!, 0.0)
            assertEquals(LaunchAge9073.KIND_9073, LaunchSniper8748.ruleStopSource9069("FirePump9073"))
            assertEquals(30.0, h.stopFor9073(45.0, now, now)!!, 0.0)
            assertNull(h.stopFor9073(30.0, now, now + 11L * 60_000L))
        } finally { h.publishForTest9073(null, isArmed = false) }
    }

    @Test fun wiredBesideTheRunnerModel() {
        val replay = src("engine/truth/LaunchReplay8744.kt")
        assertTrue(replay.contains("LaunchAge9073.onLaunch9073(r, x, nowMs)") && replay.contains("LaunchAge9073.evaluate9073(solUsd, cost, need, nowMs)"))
        assertTrue(src("engine/truth/TradeTape8100.kt").contains("LaunchAge9073.onPrint9073(mint, eventMs, recvMs, stored, sol, isBuy, wallet)"))
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("LaunchAge9073.evidence9073(ts.mint, nowMs)") && adm.contains("LaunchAge9073.noteAdmission9073(ts.mint, k, it.terminal.name, nowMs)"))
        // superseded by V5.0.9161: the set continues with ReadyPocket9161.KIND_9161, so this entry now ends in a comma
        assertTrue(adm.contains("LaunchAge9073.KIND_9073,   // V5.0.9073"))
        assertTrue(LaneAuthority8577.answersPriors8874(LaunchAge9073.KIND_9073))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("dispatchArmed9054(mint, \"LAUNCH_AGE_9073\", fireKey)"))
        assertTrue(bot.contains("return com.lifecyclebot.engine.truth.LaunchAge9073.activeFireId9073(mint, now) == onceKey"))
        assertTrue(src("engine/truth/FastLaneRetry9054.kt").contains("origin == \"LAUNCH_AGE_9073\""))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("LaunchAge9073.statusLine9073()"))
    }
}
