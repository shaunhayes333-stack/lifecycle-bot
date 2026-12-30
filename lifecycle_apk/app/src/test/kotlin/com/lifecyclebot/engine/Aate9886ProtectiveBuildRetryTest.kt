package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.ProtectiveBuildRetry9886 as Retry
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class Aate9886ProtectiveBuildRetryTest {
    private val stop = "COINEXIT_9452_HARD_STOP_R1.4834346635806184_-3PCT"
    private val timeout = RuntimeException("Jupiter POST timeout (build budget 3500ms)")

    @Test fun firstUnsentProtectiveBuildCanRotateWithoutRepeatingTheLease() {
        assertTrue(Retry.canRotate(stop, 1, false, timeout))
        for (message in listOf("Jupiter POST 503: unavailable", "Jupiter POST 429: busy",
                "Jupiter POST network error: reset", "Cannot resolve Jupiter host", "Empty Jupiter POST response"))
            assertTrue(message, Retry.canRotate(stop, 1, false, RuntimeException(message)))
        assertFalse(Retry.canRotate(stop, 2, false, timeout))
        assertFalse(Retry.canRotate(stop, 1, true, timeout))
        assertFalse(Retry.canRotate("COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR", 1, false, timeout))
        assertFalse(Retry.canRotate("MANUAL", 1, false, timeout))
    }

    @Test fun cancellationInvalidQuoteAndSlippageStayOnTheirExistingPaths() {
        for (failure in listOf(CancellationException(timeout.message), InterruptedException(timeout.message),
                RuntimeException(timeout.message, CancellationException()), RuntimeException("Jupiter POST network error: Canceled"),
                RuntimeException("Jupiter POST LOCAL_LOCKOUT (503)"), RuntimeException("Jupiter POST 503: quote invalidated"),
                RuntimeException("Jupiter POST 400: slippage"), RuntimeException("Jupiter POST 502: SlippageToleranceExceeded"),
                RuntimeException("Jupiter POST 5030: invalid"), RuntimeException("signature failed: Jupiter POST timeout")))
            assertFalse(failure.toString(), Retry.canRotate(stop, 1, false, failure))
    }

    @Test fun onlyOneSendWhenTheFirstRescueBecomesAmbiguous() {
        var sends = 0
        var signed: String? = null
        for (builder in listOf("Raydium", "PumpPortal")) {
            val adopted = Retry.signatureBeforeRescue(signed, null) { true }
            if (adopted != null) { assertEquals("Raydium", adopted); break }
            sends++
            signed = builder
        }
        assertEquals(1, sends)
        assertEquals("pending", Retry.signatureBeforeRescue(null, "pending") { error("do not redispatch") })
        assertTrue(runCatching { Retry.signatureBeforeRescue(null, null) { false } }.isFailure)
        assertTrue(runCatching { Retry.signatureBeforeRescue("", null) { true } }.isFailure)
    }

    @Test fun rotationIsRestrictedToTheUnsignedBuildAndRechecksBeforeEachRescue() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val full = src.substringAfter("private fun liveSellInScope7314(")
        val build = full.substringAfter("val txResult = try {").substringBefore("} catch (build: Exception)")
        assertTrue(build.contains("buildTxWithRetry("))
        assertFalse(build.contains("sellSend8085("))
        val rotate = full.substringAfter("} catch (build: Exception)").substringBefore("signDelayFor7948(reason)")
        assertTrue(rotate.contains("!directRouteViable8144(ts.mint)) throw build"))
        assertTrue(rotate.contains("sig = pendingBeforeRescue9886("))
        assertTrue(rotate.contains("quote = null"))
        assertTrue(rotate.contains("break"))
        assertFalse(rotate.contains("sleep("))
        val ray = full.indexOf("val rayPlan7311 =")
        val pump = full.indexOf("val rescueSlip =")
        assertTrue(full.indexOf("if (sig == null && rotatedBuild9886) sig = pendingBeforeRescue9886(") in ray until pump)
        assertTrue(full.lastIndexOf("if (sig == null) {", pump) in ray until pump)
    }
}
