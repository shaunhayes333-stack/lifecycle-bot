package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.LaunchReplay8744.Ladder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** V5.0.10009 (R637): the replay's exits and stats without an object per exit, answer for answer the same. */
class Aate10009UnboxedExitsTest {
    @Test fun every_ladder_exits_at_the_same_net_as_before() {
        val rnd = Random(10009); var n = 0
        repeat(3000) {
            val len = rnd.nextInt(2, 120); var tt = 0L; var px = 1e-8
            val t = LongArray(len) { tt += rnd.nextLong(0, 8000); tt }
            val p = DoubleArray(len) { px *= Math.exp(rnd.nextDouble(-0.25, 0.3)); if (rnd.nextInt(60) == 0) 0.0 else if (rnd.nextInt(300) == 0) Double.NaN else px }
            val x = LaunchReplay8744.Path8748(t, p, BooleanArray(len) { true }, BooleanArray(len) { true }, 0)
            for (l in Ladder.values()) for (tx in doubleArrayOf(2.0, 3.0, 5.0)) {
                val e = rnd.nextInt(len); val stop = p[e] * (1 - rnd.nextDouble(0.1, 0.5)); val cost = if (rnd.nextInt(10) == 0) Double.NaN else 3.3
                val a = LaunchReplay8744.exitNet8754Before10009(x, e, l, tx, stop, 600_000L, cost)
                val b = LaunchReplay8744.exitNet8754(x, e, l, tx, stop, 600_000L, cost)
                assertEquals("$l $tx", a?.toRawBits(), b?.toRawBits()); n++
            }
        }
        assertTrue(n > 50_000)
    }

    @Test fun the_stats_are_the_same_on_ties_zeros_and_signs() {
        val rnd = Random(5); val rule = LaunchReplay8744.GRID.first()
        repeat(3000) {
            val v = List(rnd.nextInt(0, 60)) { when (rnd.nextInt(8)) { 0 -> 0.0; 1 -> -0.0; 2 -> 100.0; 3 -> (rnd.nextInt(5) - 2).toDouble(); else -> rnd.nextDouble(-100.0, 5000.0) } }
            assertEquals(LaunchReplay8744.stats8748Before10009(rule, v), LaunchReplay8744.stats8748(rule, v))
        }
    }

    @Test fun the_grid_grades_into_unboxed_arrays() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchReplay8744.kt").readText()
        assertTrue(src.contains("val v = runRaw10009(x, i, rules[ri], costPct)"))
        assertTrue(src.contains("return merged.mapNotNull { (r, v) -> stats10009(r, v) }"))
    }
}
