package com.lifecyclebot.engine

import com.lifecyclebot.network.JupiterObservationAuth9867
import com.lifecyclebot.network.JupiterQuoteHealth8288
import org.junit.Assert.*
import org.junit.Test

class Aate9867JupiterObservationAuthTest {
    private val host = "api.jup.ag"
    private val path = "/swap/v1/quote"
    @Test fun repeatedReal401RestsOnlyExactBackgroundCredentialEndpoint() {
        val guard = JupiterObservationAuth9867()
        var wireCalls = 0
        val t0 = 1_000_000L
        repeat(11985) {
            val now = t0 + it * 1_000_000L
            if (!guard.resting(host, path, "key-a", now)) {
                wireCalls++
                guard.observe(host, path, "key-a", 401, false, now)
            }
        }
        assertEquals(1, wireCalls)
        assertTrue(JupiterQuoteHealth8288.hostFailover8288(JupiterObservationAuth9867.LOCAL_AUTH_REST))
        println("explicit 401 fixture: old=11985 wire calls candidate=$wireCalls within one rest interval")
        assertFalse(guard.resting(host, path, "key-b", t0 + 12_000_000_000L))
        assertFalse(guard.resting(host, "/swap/v2/order", "key-a", t0 + 12_000_000_000L))
        assertFalse(guard.resting("lite-api.jup.ag", path, "", t0 + 12_000_000_000L))
        assertFalse(guard.resting(host, path, "key-a", t0 + 30_000_000_000L))
        guard.observe(host, path, "key-a", 401, false, t0 + 30_000_000_000L)
        guard.observe(host, path, "key-a", 200, false, t0 + 30_001_000_000L)
        assertFalse(guard.resting(host, path, "key-a", t0 + 30_001_000_000L))
    }

    @Test fun missingMintRateLimitAndSyntheticNeverProveCredentialFailure() {
        val guard = JupiterObservationAuth9867()
        for (code in listOf(400, 403, 404, 410, 422, 429, 503, 599)) {
            guard.observe(host, path, "key", code, false, 10L)
            assertFalse(guard.resting(host, path, "key", 11L))
        }
        guard.observe(host, path, "key", 401, true, 10L)
        assertFalse(guard.resting(host, path, "key", 11L))
        assertTrue(JupiterQuoteHealth8288.hostFailover8288(JupiterObservationAuth9867.LOCAL_HOST_FAILURE))
        assertFalse(JupiterQuoteHealth8288.hostFailover8288("Jupiter GET 404: missing mint"))
    }

    @Test fun tradeExitBindingAndBuildAreNeverEligibleForObservationRest() {
        val eligible = JupiterObservationAuth9867.Companion::backgroundUnsigned
        assertTrue(eligible(true, false, host, path, false))
        assertTrue(eligible(true, false, host, "/swap/v2/order", false))
        assertFalse(eligible(false, false, host, path, false))
        assertFalse(eligible(true, true, host, path, false))
        assertFalse(eligible(true, false, host, "/swap/v2/order", true))
        assertFalse(eligible(true, false, host, "/swap/v2/build", false))
        assertFalse(eligible(true, false, host, "/price/v3", false))
        assertFalse(eligible(true, false, "unrelated.example", path, false))
    }

    @Test fun syntheticHostAndRealQuotaActionsAvoidUselessRetries() {
        val plan = JupiterObservationAuth9867.Companion::action
        assertEquals(JupiterObservationAuth9867.Action.BACKGROUND_HOST_MISS, plan(true, 599, true))
        assertEquals(JupiterObservationAuth9867.Action.BACKGROUND_HOST_MISS, plan(true, 429, true))
        assertEquals(JupiterObservationAuth9867.Action.BACKGROUND_QUOTA_PAUSE, plan(true, 429, false))
        assertEquals(JupiterObservationAuth9867.Action.COMPATIBLE, plan(false, 429, false))
        assertEquals(JupiterObservationAuth9867.Action.COMPATIBLE, plan(false, 599, true))
        assertEquals(JupiterObservationAuth9867.Action.COMPATIBLE, plan(true, 404, false))
        // Same fixture host refusal X 3 adaptive params, alternate healthy host.
        // Original class did not recognize "Jupiter GET 599" as host failure.
        assertFalse(JupiterQuoteHealth8288.hostFailover8288("Jupiter GET 599: no body"))
        fun runLadder(candidate: Boolean): Pair<Int, Boolean> {
            var attempts = 0
            hosts@ for (host in listOf("blocked", "healthy")) {
                for (rung in 1..3) {
                    attempts++
                    if (host == "healthy") return attempts to true
                    val msg = if (candidate && plan(true, 599, true) == JupiterObservationAuth9867.Action.BACKGROUND_HOST_MISS)
                        JupiterObservationAuth9867.LOCAL_HOST_FAILURE else "Jupiter GET 599: no body"
                    if (JupiterQuoteHealth8288.hostFailover8288(msg)) continue@hosts
                }
                break@hosts // actual v6 route refusal ladder semantics
            }
            return attempts to false
        }
        assertEquals(3 to false, runLadder(false))
        assertEquals(2 to true, runLadder(true))
        println("local 599 fixture: old=3 local blocked attempts no successful host, new=1 local miss + 1 healthy host")
        fun quotaAttempts(candidate: Boolean, background: Boolean): Int {
            var calls = 0
            repeat(2) {
                calls++
                if (candidate && plan(background, 429, false) == JupiterObservationAuth9867.Action.BACKGROUND_QUOTA_PAUSE)
                    return calls
            }
            return calls
        }
        assertEquals(2, quotaAttempts(false, true))
        assertEquals(1, quotaAttempts(true, true))
        assertEquals(2, quotaAttempts(true, false))
    }
}
