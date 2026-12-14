package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaneAuthority8577
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9074 — the 15:03 wiring audit: RugCheck's silence is counted and not self-inflicted, an armed fire's window holds at the
 * final gate, the rug follow sees the paying-cell LP_BLOCKED coins, and the brief opens with the trade path.
 */
class Aate9074WiringAuditTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun rugcheckAnswersAreCountedAndARateLimitBacksOff() {
        val r = RugcheckScore8399
        r.resetForTest9074()
        try {
            assertEquals("TRANSPORT", r.bucket9074(-1, false))
            assertEquals("OK", r.bucket9074(200, true))
            assertEquals("OK_NO_REPORT", r.bucket9074(200, false))
            assertEquals("429", r.bucket9074(429, false))
            assertEquals("AUTH_403", r.bucket9074(403, false))
            assertEquals("5XX", r.bucket9074(503, false))
            assertEquals(0L, r.backoffMs9074(0))
            assertEquals(60_000L, r.backoffMs9074(1))
            assertEquals(120_000L, r.backoffMs9074(2))
            assertEquals("capped", RugcheckScore8399.BACKOFF_MAX_MS_9074, r.backoffMs9074(12))
            val now = 1_800_000_000_000L
            assertTrue("a 429 is not retried now", r.noteCall9074(429, false, now))
            assertTrue(r.backingOff9074(now + 30_000L))
            assertFalse(r.backingOff9074(now + 61_000L))
            assertFalse(r.noteCall9074(200, true, now + 61_000L))
            assertTrue(r.callsLine9074(now + 61_000L).contains("429=1") && r.callsLine9074(now + 61_000L).contains("OK=1"))
            assertTrue(r.silent9074(mapOf("429" to 8L, "TRANSPORT" to 4L)))
            assertFalse(r.silent9074(mapOf("429" to 8L, "OK" to 4L)))
            assertFalse("too few calls to say", r.silent9074(mapOf("TRANSPORT" to 3L)))
        } finally { r.resetForTest9074() }
        val t = src("engine/TokenSafetyChecker.kt")
        assertTrue(t.contains("if (RugcheckScore8399.backingOff9074(startedAt7819)) return null"))
        // superseded by V5.0.9111 — a run of server failures asks the summary instead of returning nothing
        assertTrue(t.contains("if (RugcheckScore8399.noteCall9074(code8471, parsed9074, System.currentTimeMillis(), requestStartedMs))"))
        assertTrue(t.contains("return if (RugcheckScore8399.serverFailure9111(code8471)) fetchRugcheckSummary9111(mint) else null"))
    }

    @Test fun theFireWindowHoldsAtTheFinalGateButNotInADangerStage() {
        val fire = listOf("x", "${LaneAuthority8577.FIRE_TRACE_9025} rec=7.1")
        assertTrue(LaneAuthority8577.fireWindowAnswers9074("NO_PLAN_WAIT_7739:CURRENT_STAGE_PULLBACK", true, fire))
        assertTrue(LaneAuthority8577.fireWindowAnswers9074("CANONICAL_V3_SCORE_FLOOR_7243", true, fire))
        assertFalse("a danger stage binds", LaneAuthority8577.fireWindowAnswers9074("NO_PLAN_WAIT_7739:CURRENT_STAGE_DUMPING", true, fire))
        assertFalse("not admitted", LaneAuthority8577.fireWindowAnswers9074("CANONICAL_V3_SCORE_FLOOR_7243", false, fire))
        assertFalse("no fire in the trace", LaneAuthority8577.fireWindowAnswers9074("CANONICAL_V3_SCORE_FLOOR_7243", true, listOf("x")))
        assertFalse("safety is never advisory", LaneAuthority8577.fireWindowAnswers9074("SAFETY_REFUSED_8136", true, fire))
        val f = src("engine/FinalDecisionGate.kt")
        assertTrue(f.substringAfter("private fun playbookClearsFloor7937(").substringBefore("floorFromAdmission8136(")
            .contains("LaneAuthority8577.fireAnswersAtFinalGate9074(\"CANONICAL_V3_SCORE_FLOOR_7243\", candidateAdmission)) return true"))
        assertTrue(f.contains("?.takeUnless { com.lifecyclebot.engine.truth.LaneAuthority8577.fireAnswersAtFinalGate9074(it, candidateAdmission) }"))
        assertTrue("a launch-age fire is an armed fire", src("engine/truth/LaneAuthority8577.kt")
            .contains("c.marketCell8723?.takeIf { it.kind == LaunchAge9073.KIND_9073 }?.meanPct"))
    }

    @Test fun theTradePathOpensTheBrief() {
        val steps = mapOf("COINS" to 512L, "ADMIT" to 138L, "FDG_ALLOW" to 3L, "TICKET" to 2L, "EXEC" to 1L)
        assertEquals("evidence episodes 512 -> admitted 138 -> FDG result allowed 3 -> ticket receipt 2 -> execution receipt 1 -> close receipt 0", TradePath9074.pathLine9074(steps))
        val why = listOf("DEFER_DATA:DATA_INCOMPLETE_DEFER_8136" to 258L, "OWNER:x" to 200L, "REFUSE:SAFETY_REFUSED_8136" to 62L, "FDG_BLOCK:NO_PLAN_WAIT_7739" to 26L)
        assertEquals("DEFER_DATA:DATA_INCOMPLETE_DEFER_8136=258 · REFUSE:SAFETY_REFUSED_8136=62 · FDG_BLOCK:NO_PLAN_WAIT_7739=26", TradePath9074.stopsLine9074(why))
        assertFalse(TradePath9074.admittedNotBought9074(steps))
        assertTrue(TradePath9074.admittedNotBought9074(mapOf("ADMIT" to 40L)))
        val fixes = ArrayList<DiagnosisBrief8438.Fix8438>()
        // superseded by V5.0.9075 — the owner's acceptance line opens the block; the trade path follows it
        assertTrue(TradePath9074.block9074(fixes, 1_800_000_000_000L).startsWith("  0 ACCEPTANCE "))
        assertTrue(TradePath9074.block9074(fixes, 1_800_000_000_000L).contains("\n  0 TRADE PATH "))
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("try { sb.append(TradePath9074.block9074(fixes, nowMs)) } catch (_: Throwable) {}"))
    }

    @Test fun theRugFollowSeesThePayingCellLpBlockedCoinsAndCountersArePerCoin() {
        val lp = src("engine/truth/LpStateRecord8725.kt")
        assertTrue(lp.contains("if (state == \"LP_BLOCKED\") follow9070(ts.mint, nowMs)"))
        val ch = src("engine/truth/CatchHead9069.kt")
        assertTrue(ch.contains("if (!p.armed) { if (prior == null) shadow.incrementAndGet(); return null }"))
        assertTrue(ch.contains("if (lateCounted.add(ts.mint)) late.incrementAndGet()"))
        assertTrue(ch.contains("kotlin.math.round((1.0 - p.q) * 100).toInt()"))
    }
}
