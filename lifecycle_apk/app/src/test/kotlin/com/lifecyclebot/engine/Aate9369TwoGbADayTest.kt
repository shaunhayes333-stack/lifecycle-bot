package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369
import com.lifecyclebot.network.SharedHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9369 — owner, 10 Dec 18:22: "max 2 gig a day. stop streaming rubbish". */
class Aate9369TwoGbADayTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun theDayIsCountedAcrossARestartAndAReboot() {
        assertEquals(150L, DataBudget9369.advance9369(100L, 1_000L, 1_050L))
        assertEquals(130L, DataBudget9369.advance9369(100L, 1_000L, 30L))   // the phone restarted: its counter began at 0
        assertEquals(100L, DataBudget9369.advance9369(100L, -1L, 30L))
        assertEquals(100L, DataBudget9369.advance9369(100L, 1_000L, -1L))
    }

    @Test fun thePaceAndTheCap() {
        assertEquals(150_000_000L, DataBudget9369.pace9369(0.0))
        assertEquals(1_150_000_000L, DataBudget9369.pace9369(0.5))
        assertEquals(2_000_000_000L, DataBudget9369.pace9369(1.0))
        assertEquals(2_000_000_000L, DataBudget9369.DAY_BUDGET_BYTES_9369)
        assertFalse("the firehoses never stream", DataBudget9369.firehoseAllowed9369())
    }

    @Test fun pastTheBudgetOnlyExecutionGoesOut() {
        assertTrue(DataBudget9369.execution9369("quote-api.jup.ag", "/v6/swap", emptyList()))
        assertTrue(DataBudget9369.execution9369("pumpportal.fun", "/api/trade-local", emptyList()))
        assertTrue(DataBudget9369.execution9369("mainnet.helius-rpc.com", "/", listOf("sendTransaction")))
        assertTrue(DataBudget9369.execution9369("mainnet.helius-rpc.com", "/", listOf("getLatestBlockhash", "getBalance")))
        assertFalse(DataBudget9369.execution9369("mainnet.helius-rpc.com", "/", listOf("getSignaturesForAddress")))
        assertFalse(DataBudget9369.execution9369("api.dexscreener.com", "/latest/dex/tokens/x", emptyList()))
        assertFalse(DataBudget9369.execution9369("pumpportal.fun", "/api/data", emptyList()))
    }

    @Test fun theWiring() {
        assertTrue(SharedHttpClient.base.interceptors.contains(DataBudget9369.Gate))
        assertTrue(src("network/HeliusCurveTape8354.kt").contains("val held9369 = tr0 != Transport8354.NONE && !DataBudget9369.firehoseAllowed9369()"))
        assertTrue(src("network/HeliusEnhancedWS.kt").contains("if (!DataBudget9369.firehoseAllowed9369()) return"))
        assertTrue(src("network/HeliusEnhancedWS.kt").contains("val next = if (!DataBudget9369.perMintTapeAllowed9369(nowMs)) emptyList()"))
        assertTrue(src("network/HeliusWebSocket.kt").contains("if (DataBudget9369.spent9369()) return"))
        assertTrue(src("engine/TradePath9074.kt").contains("com.lifecyclebot.network.DataBudget9369.statusLine9369()"))
        assertEquals("BundleDetector", LoadTelemetry8169.callerOf8169(listOf("com.lifecyclebot.network.HeliusRateInterceptor8191",
            "com.lifecyclebot.network.DataBudget9369\$Gate", "com.lifecyclebot.engine.BundleDetector"), "t"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("Two gigabytes a day, and no firehose (9369)"))
    }
}
