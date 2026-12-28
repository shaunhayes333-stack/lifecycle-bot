package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HeliusCreditEconomy7881
import com.lifecyclebot.network.DataBudget9369
import com.lifecyclebot.network.HeliusRateGate8191
import com.lifecyclebot.network.HeliusSender
import com.lifecyclebot.network.SenderRoute9477
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9477SenderMigrationTest {
    @Test fun keyedRouteUsesOneEncodedProjectKeyWithoutChangingTheCostTier() {
        val key = "fixture+key&swqos_only=false"
        val route = requireNotNull(HeliusSender.endpoint9477(key))
        assertEquals("https", route.scheme)
        assertEquals("beta.helius-rpc.com", route.host)
        assertEquals("/fast", route.encodedPath)
        assertEquals(listOf("true"), route.queryParameterValues("swqos_only"))
        assertEquals(listOf(key), route.queryParameterValues("api-key"))
        assertEquals(listOf("true"), route.queryParameterValues("mev-protect"))   // V5.0.9830 (R287)
        assertEquals(3, route.querySize)
        assertTrue(SenderRoute9477.matches(route.host, route.encodedPath))
        assertEquals(5_000L, HeliusSender.minTipLamports8169())
    }

    @Test fun missingKeyNeverBuildsAnAnonymousRequest() {
        assertNull(HeliusSender.endpoint9477(null))
        assertNull(HeliusSender.endpoint9477("  "))
    }

    @Test fun onlyTheRelayPathUsesSenderMetering() {
        val host = "beta.helius-rpc.com"
        assertNull(HeliusRateGate8191.bucketFor8191(host, "/fast"))
        assertNotNull(HeliusRateGate8191.bucketFor8191(host, "/"))
        assertFalse(SenderRoute9477.matches(host, "/fast/other"))
        assertFalse(SenderRoute9477.matches(host + ".invalid", "/fast"))
        assertFalse(SenderRoute9477.matches("mainnet.helius-rpc.com", "/fast"))
        assertTrue(DataBudget9369.execution9369(host, "/fast", emptyList()))
        assertEquals(HeliusCreditEconomy7881.Tier.EXECUTION, HeliusCreditEconomy7881.tierFor(host, "/fast", emptyList()))
        assertEquals(0.0, HeliusCreditEconomy7881.creditsFor(host, "/fast", listOf("sendTransaction")), 0.0)
        assertTrue(HeliusCreditEconomy7881.creditsFor(host, "/", listOf("getBalance")) > 0.0)
    }

    @Test fun noLegacyPingOrBlindRedirectAndNoRelayAnswerMutatesTheRpcLatch() {
        val root = File("src/main/kotlin/com/lifecyclebot/network")
        val sender = File(root, "HeliusSender.kt").readText()
        assertFalse(sender.contains("sender.helius-rpc.com/fast"))
        assertFalse(sender.contains("mainnet.helius-rpc.com/fast"))
        assertFalse(File(root, "ExecWarm8009.kt").readText().contains("sender.helius-rpc.com/ping"))
        assertTrue(sender.contains(".followRedirects(false)"))
        assertTrue(sender.contains(".followSslRedirects(false)"))
        val meter = File(root, "HeliusCreditMeterInterceptor7881.kt").readText()
        val guard = meter.indexOf("if (SenderRoute9477.matches(host, req.url.encodedPath)) return resp")
        assertTrue(guard in 0 until meter.indexOf("noteExhaustionAnswer8191"))
        assertTrue(guard in 0 until meter.indexOf("clearExhaustionOnProof8196"))
    }
}
