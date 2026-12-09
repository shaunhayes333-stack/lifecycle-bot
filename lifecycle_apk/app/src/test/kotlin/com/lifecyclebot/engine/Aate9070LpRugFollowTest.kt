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

    @org.junit.Test fun anLpWaitIsCountedByCoinKindAndFollowed9355() {
        val r = com.lifecyclebot.engine.truth.LpStateRecord8725
        org.junit.Assert.assertEquals("NOT_PUMP_POOL", r.waitKind9355(false, false, true))
        org.junit.Assert.assertEquals("PUMP_MAYHEM_CURVE", r.waitKind9355(true, true, false))
        org.junit.Assert.assertEquals("PUMP_UNATTESTED_POOL", r.waitKind9355(true, false, true))
        org.junit.Assert.assertEquals("SELECTED_POOL_HAS_NO_COMPLETE_OWNERSHIP", r.waitWhy9355("selected pool has no complete ownership proof; pool=AbC123"))
        org.junit.Assert.assertEquals("RISK_REPORT_STALE_OR_MISSING", r.waitWhy9355("risk report stale or missing; ageMs=99"))
        org.junit.Assert.assertTrue(r.lpWaitLine9355().startsWith("lpWait9355{coins{"))
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        org.junit.Assert.assertTrue("the wait is still a wait", gate.contains("LiquidityOwnership8522.Status.PENDING -> { pendingProofs.add(\"\${ownership8522.reason}:\${ownership8522.detail}\")"))
    }
}
