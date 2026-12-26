package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

class SetupScorePassTest {
    @Test fun singlePassAndBriefAreWiredThroughToReasons() {
        val body = File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
            .substringAfter("val brief = try {").substringBefore("regime=${'$'}{regime?.regime")
        assertEquals(1, body.split("InternetEdgeDesk.snapshot()").size - 1)
        assertEquals(1, body.split("InternetEdgeDesk.setupScoreBias(").size - 1)
        assertTrue(body.contains("c.setup.name, brief, biasAtMs"))
        assertTrue(body.contains("val best = scores.winner"))
        assertTrue(body.contains("val boundedConf = scores.confidence"))
        assertTrue(body.contains("scores.internet.toInt()"))
        assertFalse(body.contains("maxByOrNull { causalScore"))
    }

    @Test fun oneClockAndOriginalCaps() {
        val b = InternetEdgeDesk.Brief(atMs = 100, setupBias = mapOf("A" to 15.0, "B" to -20.0))
        assertEquals(8.0, InternetEdgeDesk.setupScoreBias("a", b, 1200100), 0.0)
        assertEquals(-8.0, InternetEdgeDesk.setupScoreBias("B", b, 1200100), 0.0)
        assertEquals(0.0, InternetEdgeDesk.setupScoreBias("A", b, 1200101), 0.0)
        assertEquals(0.0, InternetEdgeDesk.setupScoreBias("A", null, 0), 0.0)
    }

    @Test fun rankBeforeClippingAndPreserveFirstTie() {
        val s = SetupScorePass<String>()
        assertNull(s.winner)
        s.offer("a", 99.0, 4.0, 0.0, 0.0)
        s.offer("b", 99.0, 8.0, 1.0, -2.0)
        s.offer("c", 100.0, 6.0, 0.0, 0.0)
        assertEquals("b", s.winner)
        assertEquals(8.0, s.internet, 0.0)
        assertEquals(100.0, s.confidence, 0.0)
    }

    @Test fun wholeBallotStableAndOnlyFourContribute() {
        val p = NativeCandidateValues8527
        val rng = Random(8535)
        repeat(4096) { k ->
            val n = k % 13
            val voters = ArrayList(List(n) { i ->
                val v = rng.nextInt(-10, 170)
                SpecialistBrainBridge7542.Opinion("desk$i", true, v.coerceIn(0,100),
                    rng.nextInt(-10,120), 0.0, "ready", "", "", "",
                    tools = linkedSetOf("t$i","shared"), rawScore8535 = v,
                    scaleMax8535 = if (i == 0) 150 else 100, selectionPriority8522 = 100.0 - i)
            })
            val expected = voters.sortedByDescending { p.coreRank8651(it) }
            var calls = 0
            val ranks = p.sortCoreVoters(voters) { calls++; p.coreRank8651(it) }
            assertEquals(if (n < 2) 0 else n, calls)
            assertEquals(expected, voters)
            if (n < 2) assertNull(ranks)
            else assertArrayEquals(expected.map(p::coreRank8651).toDoubleArray(), ranks!!, 0.0)
            val first = expected.take(4)
            val mean = if (n == 0) 29 to 51 else
                first.map(p::coreScorePct8651).average().toInt().coerceIn(0,100) to
                    first.map { it.confidence }.average().toInt().coerceIn(0,100)
            assertEquals(mean, p.coreEnsemble8527(voters, 29, 51))
            assertEquals((first.flatMap { it.tools }.toSet() + "CORE_ENSEMBLE").toList(),
                p.coreTools(voters).toList())
        }
    }
}
