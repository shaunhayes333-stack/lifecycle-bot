package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainConfirm8950
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9326 — a coin parked on unread liquidity is promoted and run when its curve answers, not on a clock. */
class Aate9326ParkedCoinOnAnswerTest {
    private fun main(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test fun aWakeIsOncePerCoinPerGap() {
        assertTrue(ChainConfirm8950.wakeDue9326(null, 1_000L))
        assertFalse(ChainConfirm8950.wakeDue9326(1_000L, 1_000L + ChainConfirm8950.WAKE_GAP_MS_9326 - 1))
        assertTrue(ChainConfirm8950.wakeDue9326(1_000L, 1_000L + ChainConfirm8950.WAKE_GAP_MS_9326))
    }

    @Test fun askToPromotionWaitsAreBucketedByTheirEdges() {
        assertEquals(0, ChainConfirm8950.waitBucket9326(0L))
        assertEquals(0, ChainConfirm8950.waitBucket9326(499L))
        assertEquals(1, ChainConfirm8950.waitBucket9326(500L))
        assertEquals(3, ChainConfirm8950.waitBucket9326(3_000L))
        assertEquals(5, ChainConfirm8950.waitBucket9326(30_000L))
    }

    @Test fun anObservationForACoinNobodyWaitsOnDoesNothing() {
        ChainConfirm8950.resetForTest9326()
        ChainConfirm8950.curveObserved9326("11111111111111111111111111111111pump")
        assertFalse(ChainConfirm8950.isPendingForTest9326("11111111111111111111111111111111pump"))
        assertTrue(ChainConfirm8950.probationLine9326().contains("pending=0 checks=0 wakes=0"))
    }

    @Test fun aWaitingCoinWithNoCurveReadingStaysWaiting() {
        ChainConfirm8950.resetForTest9326()
        val mint = "22222222222222222222222222222222pump"
        ChainConfirm8950.pendingForTest9326(mint, 1L)
        ChainConfirm8950.curveObserved9326(mint)
        val until = System.currentTimeMillis() + 5_000L
        while (!ChainConfirm8950.probationLine9326().contains("checks=1") && System.currentTimeMillis() < until) Thread.sleep(10)
        assertTrue("the check ran on the probation thread", ChainConfirm8950.probationLine9326().contains("checks=1"))
        assertTrue("no reading, no promotion: it still waits", ChainConfirm8950.isPendingForTest9326(mint))
        assertTrue(ChainConfirm8950.probationLine9326().contains("wakes=0"))
        ChainConfirm8950.resetForTest9326()
    }

    @Test fun bothCurveWritersTellTheWaitingCoinAndTheServiceRunsIt() {
        val curve = main("engine/truth/CurveReserves7951.kt")
        assertEquals("the account read and the frame", 3, curve.split("ChainConfirm8950.curveObserved9326(mint.trim())").size)
        val confirm = main("engine/truth/ChainConfirm8950.kt")
        val ask = confirm.indexOf("fun probation8951(")
        val file = confirm.indexOf("pending9326[mint] = nowMs", ask)
        val read = confirm.indexOf("OnChainDepth8038.needCurve8039(mint, nowMs)", ask)
        assertTrue("the wait is filed before the curve is asked", ask in 0 until file && file < read)
        assertTrue("the three clock checks remain as the fallback", confirm.contains("private val PROBATION_CHECKS_MS_8951 = listOf(3_000L, 10_000L, 30_000L)"))
        val svc = main("engine/BotService.kt")
        val wire = svc.indexOf("ChainConfirm8950.promoted9326 = { mint ->")
        val run = svc.indexOf("""promoteHotLaunchNow7921(mint, symbol, tapeName, streamGeneration, "CHAIN_CURVE_READ_8951", "${'$'}mint|8951", pxSolOverride9234 = px)""", wire)
        assertTrue("through the protected intake and the fast lane, priced by the curve", wire > 0 && run > wire)
        assertTrue(main("engine/truth/FastLaneRetry9054.kt").contains("""origin == "CHAIN_CURVE_READ_8951""""))
    }

    @Test fun theLargestShadowCloseIsReadWholeAndDated() {
        val rows = listOf(doubleArrayOf(100.0, 12.0), doubleArrayOf(200.0, 88_000_000.0), doubleArrayOf(300.0, Double.NaN), doubleArrayOf(50.0, 9e12))
        val m = com.lifecyclebot.engine.truth.EvidenceShadow8344.maxClose9326(rows, 100L)
        assertEquals(88_000_000.0, m!!.first, 0.0)
        assertEquals(200L, m.second)
        assertEquals(null, com.lifecyclebot.engine.truth.EvidenceShadow8344.maxClose9326(emptyList(), 0L))
    }
}
