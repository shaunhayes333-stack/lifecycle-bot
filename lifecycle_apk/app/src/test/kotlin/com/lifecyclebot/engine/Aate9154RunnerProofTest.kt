package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AuthorityTable8887
import com.lifecyclebot.engine.truth.LanePocket8934
import com.lifecyclebot.engine.truth.RunnerProof9154
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.9154 — a runner pocket is proven by how often it runs against its lane, not by its mean without its best three. */
class Aate9154RunnerProofTest {
    @Test fun the_rule() {
        // 60 of 400 run (15 %) against a 3 % lane, margin 3.6, both halves positive
        assertTrue(RunnerProof9154.proves9154(60, 400, 0.03, 3.6, 20.0, 12.0))
        assertFalse("a half not positive", RunnerProof9154.proves9154(60, 400, 0.03, 3.6, 20.0, -1.0))
        assertFalse("inside the margin", RunnerProof9154.proves9154(16, 400, 0.03, 3.6, 20.0, 12.0))
        assertFalse("too few", RunnerProof9154.proves9154(10, 19, 0.03, 1.0, 20.0, 12.0))
        assertFalse("no lane base", RunnerProof9154.proves9154(60, 400, Double.NaN, 3.6, 20.0, 12.0))
        assertFalse(RunnerProof9154.proves9154(60, 400, 0.0, 3.6, 20.0, 12.0))
        assertEquals(2, RunnerProof9154.runners9154(listOf(50.0, 600.0, 49.9, Double.NaN, -10.0)))
        assertEquals(0.4, RunnerProof9154.rate9154(listOf(50.0, 600.0, 49.9, Double.NaN, -10.0)), 1e-9)
        assertEquals(50.0, RunnerProof9154.RUNNER_PCT_9154, 0.0)
        assertEquals(20, RunnerProof9154.MIN_N_9154)
    }

    @Test fun a_runner_pocket_fails_ex_top3_but_is_proven_by_its_rate() {
        // lane: 600 coins, 3 % run; the pocket: 60 coins, 12 of them run +300 %, the rest -15 %
        val h = 3_600_000L
        val pocket = (0 until 60).map { i -> if (i % 5 == 0) 300.0 else -15.0 }
        val laneRate = (18 + 12).toDouble() / 600.0
        val c = AuthorityTable8887.grade8887(h, "SHITCOIN", "stage", "BASE_START", pocket, 3.6, 0, laneRate)
        assertTrue("its mean without the best three is still positive here? ${c.exTop3}", c.exTop3.isFinite())
        assertEquals(AuthorityTable8887.Verdict8887.PAYS, c.verdict)
        // without a lane base the old rule alone decides
        val old = AuthorityTable8887.grade8887(h, "SHITCOIN", "stage", "BASE_START", pocket.map { if (it > 0) 60.0 else -15.0 }, 3.6)
        assertEquals(AuthorityTable8887.Verdict8887.UNPROVEN, old.verdict)
    }

    @Test fun the_lane_pocket_miner_uses_it() {
        fun coin(i: Int, net: Double, stage: String, at: Long) =
            LanePocket8934.Coin8934(at, LanePocket8934.features8934("m$i", stage, "NONE", 30.0, 1.0, 25_000.0, 15_000.0), net)
        val coins = ArrayList<LanePocket8934.Coin8934>()
        // 60 BASE_START coins: every fourth runs +200 %, the rest -12 % (positive both halves)
        for (i in 0 until 60) coins += coin(i, if (i % 4 == 0) 200.0 else -12.0, "BASE_START", i * 1_000L)
        // 540 other-stage coins: none run
        for (i in 60 until 600) coins += coin(i, -8.0, "DUMPING", (i - 60) * 110L)
        val cells = LanePocket8934.mine8934(coins, 30_000L)
        assertTrue(cells.any { it.conds == listOf("stage=BASE_START") })
    }
}
