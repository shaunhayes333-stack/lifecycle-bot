package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CurveReserves7951
import com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419
import com.lifecyclebot.engine.truth.OnChainDepth8038
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9730 (R003) — a runner held on its bonding curve whose streams go silent for four minutes (GCAT, 25 Dec) keeps a price. */
class Aate9730HeldCurveReadTest {
    @org.junit.Before @org.junit.After fun isolateCurveAndQuoteRegistry() {
        com.lifecyclebot.network.QuoteTruth8952.resetForTest8952()
        CurveReserves7951.resetForTest7951()
    }
    private val t0 = 1_798_168_418_000L
    private val gap = HeldHotMarkAuthority7419.HELD_RESERVE_TOPUP_MS_9512

    @Test fun `four silent minutes are read over and over, one ask at a time`() {
        var seen = t0; var asked = 0L; var asks = 0; var longest = 0L
        var now = t0
        while (now <= t0 + 257_000L) {
            if (OnChainDepth8038.heldCurveDue9730(true, seen, asked, gap, now)) { asked = now; asks++; seen = now + 400L }   // the node answers in 0.4 s
            longest = maxOf(longest, now - seen); now += 500L
        }
        assertTrue("asks=$asks", asks in 100..180)
        assertTrue("longest gap $longest ms", longest <= 2_000L)
    }

    @Test fun `a node that never answers is asked no faster than the limit`() {
        var asked = 0L; var asks = 0; var now = t0
        while (now <= t0 + 60_000L) { if (OnChainDepth8038.heldCurveDue9730(true, 0L, asked, gap, now)) { asked = now; asks++ }; now += 100L }
        assertTrue("asks=$asks", asks <= 60_000L / gap + 1)
    }

    @Test fun `a curve just streamed or a graduated coin is not read`() {
        assertFalse(OnChainDepth8038.heldCurveDue9730(true, t0 - 500L, 0L, gap, t0))
        assertFalse(OnChainDepth8038.heldCurveDue9730(false, 0L, 0L, gap, t0))
    }

    @Test fun `the read reaches the held exit price and goes stale with it`() {
        val mint = "HeldCurve9730TestMint111111111111111111pump"
        CurveReserves7951.noteAccount7951(mint, 60.0, 536_500_000.0, 30.0, t0)
        assertEquals(t0, CurveReserves7951.readingAtMs8173(mint))
        val px = requireNotNull(CurveReserves7951.activeExitObservation(mint, t0 + 1_000L, HeldHotMarkAuthority7419.RESERVE_MARK_MAX_AGE_MS_8198))
        assertEquals(60.0 / 536_500_000.0, px.virtualSol / px.virtualTokens, 1e-15)
        assertNull("silence without a new read is not a price", CurveReserves7951.activeExitObservation(mint, t0 + 60_000L, HeldHotMarkAuthority7419.RESERVE_MARK_MAX_AGE_MS_8198))
    }

    @Test fun `the held read asks for the curve before it can return for want of a pool`() {
        val src = listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/com/lifecyclebot/engine/truth/OnChainDepth8038.kt") }.first { it.isFile }.readText()
        val f = src.substring(src.indexOf("fun requestHeld9512(")).let { it.substring(0, it.indexOf("\n    }\n")) }
        assertTrue(f.indexOf("heldCurveRead9730(m, maxAgeMs)") in 1 until f.indexOf("if (ps.isEmpty())"))
    }
}
