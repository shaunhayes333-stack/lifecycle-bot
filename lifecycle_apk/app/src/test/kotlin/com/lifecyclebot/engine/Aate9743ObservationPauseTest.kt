package com.lifecyclebot.engine

import com.lifecyclebot.network.ObservationDeferred9743
import com.lifecyclebot.network.withQuoteFallback9743
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9743ObservationPauseTest {
    @Test fun localPausesNeverAttemptAnotherHostButRealErrorsStillDo() {
        var fallbacks = 0
        repeat(512) {
            val paused = ObservationDeferred9743("Jupiter observation quote yielded after 429 (quota reserved for trades)")
            try {
                withQuoteFallback9743<Int>({ throw paused }) { ++fallbacks }
                fail("A local observation pause must escape the ladder")
            } catch (observed: ObservationDeferred9743) {
                assertSame(paused, observed)
                assertEquals(0, observed.stackTrace.size)
            }
        }
        assertEquals(0, fallbacks)
        for (error in listOf("HTTP 429", "timeout", "no route", "Jupiter observation quote yielded after 429")) {
            val provider = RuntimeException(error)
            assertEquals(7, withQuoteFallback9743({ throw provider }) {
                assertSame(provider, it)
                fallbacks++
                7
            })
        }
        assertEquals(7, withQuoteFallback9743({ 7 }) { ++fallbacks })
        assertEquals(4, fallbacks)
    }

    @Test fun earlyGuardAndInFlightGuardKeepTradeAndExitExemptions() {
        val src = File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText()
        val early = src.substringAfter("private fun getQuoteUntimed8489(").substringBefore("getUltraQuote(")
        assertTrue(early.contains("yieldObservation9743()\n        return withQuoteFallback9743("))
        val guard = src.substringAfter("private fun yieldObservation9743()").substringBefore("private fun getOrThrow")
        assertTrue(guard.contains("observationOnly7397 && !ExitHttpScope7314.active()"))
        assertTrue(guard.contains("throw ObservationDeferred9743("))
        val get = src.substringAfter("private fun getOrThrow(")
        assertTrue(get.substringBefore("val reqBuilder").contains("yieldObservation9743()"))
        assertTrue(get.contains("if (quoteLockedOut && observationOnly7397 && !ExitHttpScope7314.active()) {\n            throw ObservationDeferred9743("))
        val hosts = src.substringAfter("private fun getQuoteV6(").substringBefore("lastErr = e")
        assertTrue(hosts.contains("catch (pause: ObservationDeferred9743) {\n                throw pause"))
    }
}
