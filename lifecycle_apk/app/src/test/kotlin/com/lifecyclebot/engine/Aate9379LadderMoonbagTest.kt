package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HunterShadow9375 as S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9379 — the shadow book scores a ladder (part at +25 %, widening trail, moonbag) beside the whole-position trails. */
class Aate9379LadderMoonbagTest {
    private fun bar(t: Int, px: Double) = doubleArrayOf(t * 10.0, px, px, px, px)
    private fun ex(n: String) = S.EXITS.first { it.name == n }

    @Test fun theGiveBackWidensWithTheMultiple() {
        assertEquals(0.30, S.ladderGive9379(1.5), 0.0); assertEquals(0.40, S.ladderGive9379(4.0), 0.0); assertEquals(0.50, S.ladderGive9379(20.0), 0.0)
    }

    @Test fun aRunnerThatDipsKeepsMoreOnTheLadderThanOnR10() {
        // +40 %, a 20 % dip, then on to 10x and down to 6x by the hour's end
        val p = listOf(1.0, 1.0, 1.4, 1.12, 1.3, 2.0, 4.0, 7.0, 10.0, 8.0, 6.0).mapIndexed { i, x -> bar(i, x) }
        val r10 = S.net9375(1.0, S.exitPx9375(p, 1, S.EXITS[0]))
        val lad = S.ladderNet9379(p, 1, ex("LAD45M15"))
        assertTrue("ladder $lad beats R10 $r10", lad > r10 + 50.0)
    }

    @Test fun aLoserStopsWholeBeforeTheLadderArms() {
        val p = listOf(1.0, 1.0, 1.1, 0.8, 0.7, 0.6).mapIndexed { i, x -> bar(i, x) }
        assertEquals(S.net9375(1.0, 0.7), S.ladderNet9379(p, 1, ex("LAD45M15")), 1e-9)
    }

    @Test fun theWiring() {
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/HunterShadow9375.kt").readText()
            .contains("if (EXITS[e].part > 0.0) ladderNet9379(bars, i0, EXITS[e]) else"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("The shadow book scores the ladder and moonbag (9379)"))
    }
}
