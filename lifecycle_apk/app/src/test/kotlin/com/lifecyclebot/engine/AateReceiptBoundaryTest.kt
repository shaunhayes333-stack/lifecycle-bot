package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LandedBuy9742
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.io.File

class AateReceiptBoundaryTest {
    @Test fun reserveAgeCheckedAfterWaiting() {
        val cache = PumpLanding8288
        try {
            for (age in listOf(19_700L, 19_701L, 20_000L)) {
                var t = age + 1000L
                cache.noteBlockhash8337("old", 1000)
                val returned = cache.waitForHash9742({ t }) { t += it; "" }
                assertEquals(if (age == 19_700L) "old" else "", returned)
            }
            var t = 21000L
            cache.noteBlockhash8337("old", 1000)
            assertEquals("new", cache.waitForHash9742({ t }) {
                t += it
                cache.noteBlockhash8337("new", t)
                ""
            })
            assertEquals("", cache.waitForHash9742({ t }) { t--; "new" })
        } finally { cache.resetBlockhashCacheForTest8337() }
    }

    @Test fun noBookedSampleBeforeApplyAndNoDuplicateSampleOnRetry() {
        val read = LandedBuy9742.Read(0L, CompletableFuture.completedFuture(null))
        fun n() = LandedBuy9742.statusLine9742().substringAfter("confirmed->booked n=").substringBefore(' ').toInt()
        val start = n()
        LandedBuy9742.recordApply9742(read, false)
        assertEquals(start, n())
        repeat(2) { LandedBuy9742.recordApply9742(read, true) }
        assertEquals(minOf(200, start + 1), n())
    }

    @Test fun lateRescueReusesVerifiedResultAndUnknownIsNotFailure() {
        val code = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(code.contains("completeVerifiedLiveBuyWithProof(vr, rescueProof,"))
        assertTrue(code.contains("txTruth6486.sig != verifySig || txTruth6486.mint != verifyMint"))
        assertTrue(code.contains("recordApply9742(landedRead9742, canonicalOpen6486)"))
        val block = code.substringAfter("val vr = TradeVerifier.verifyBuy(verifyWallet, verifySig")
            .substringAfter("catch (vfx: Throwable)").substringBefore("PHANTOM DETECTED")
        assertTrue(block.contains("return@launch"))
        assertTrue(block.indexOf("return@launch") < block.indexOf("clearFailedDraft(ts, capturedEntry9508)"))
    }
}
