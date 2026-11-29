package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LpStateRecord8725
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9070 — every coin the LP rule refuses is followed for 15 minutes on its pool's on-chain depth and counted by what
 * its deepest read was against its first. The rule is unchanged; nothing is bought.
 */
class Aate9070LpRugFollowTest {
    private val r = LpStateRecord8725
    private val t0 = 1_800_000_000_000L
    private fun follow(vararg reads: Pair<Double, Long>) = LpStateRecord8725.Follow9070(t0).also { f -> reads.forEach { f.read(it.first, it.second) } }

    @Test fun theVerdicts() {
        val end = t0 + LpStateRecord8725.FOLLOW_MS_9070
        assertEquals("UNREAD", r.verdict9070(follow(), end))
        assertEquals("KEPT", r.verdict9070(follow(20_000.0 to t0 + 1_000, 14_000.0 to t0 + 300_000, 18_000.0 to end - 60_000), end))
        assertEquals("PULLED_50", r.verdict9070(follow(20_000.0 to t0 + 1_000, 9_000.0 to end - 60_000), end))
        assertEquals("PULLED_80", r.verdict9070(follow(20_000.0 to t0 + 1_000, 3_000.0 to t0 + 120_000), end))
        // the depth stopped answering after a good first read: not counted as a rug, not as kept
        assertEquals("LOST_READ", r.verdict9070(follow(20_000.0 to t0 + 1_000, 19_000.0 to t0 + 60_000), end))
    }

    @Test fun aReadIsTakenOnceAndOnlyAfterTheRefusal() {
        val f = follow(20_000.0 to t0 - 5_000, 20_000.0 to t0 + 1_000, 1.0 to t0 + 1_000, 0.0 to t0 + 2_000, -5.0 to t0 + 3_000)
        assertEquals(20_000.0, f.first, 1e-9)
        assertEquals("the same read is not taken twice; an empty read is no read", 20_000.0, f.min, 1e-9)
        assertEquals(1, f.reads)
    }

    @Test fun wiredOnTheLpBlockedFiling() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/LpStateRecord8725.kt").readText()
        assertTrue(src.contains("follow9070(ts.mint, nowMs)   // V5.0.9070"))
        assertTrue(src.contains("OnChainDepth8038.requestMint8540(m, 30_000L)"))
        assertTrue(src.contains("\" intakeLpBlocked8937{\${top8732(blocked8937)}} \" + rugLine9070()"))
        assertTrue(r.rugLine9070().startsWith("rug9070{followed="))
    }
}
