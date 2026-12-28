package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AateLocalSellFallbackTest {
    private val source = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

    @Test fun everyLocalSellBuildHasTheSameBoundIncludingThePortalFallback() {
        val calls = source.lineSequence().filter { "localSellBuild9206(" in it && "fun localSellBuild9206(" !in it }.toList()
        assertEquals(2, calls.size)
        for (call in calls) assertTrue(call, call.contains("localSellBuildBounded9625 { localSellBuild9206("))
        val body = source.substringAfter("private fun localPumpSell9118(").substringBefore("\n    }")
        assertTrue(body.indexOf("sellEligible9206(ts.mint)") in 0 until body.indexOf("localSellBuildBounded9625"))
        assertTrue(body.contains("localSellBuild9206(ts, wallet, raw, slipPct, priorityFeeSol, null) }?.built"))
        assertFalse(body.contains("signSend"))
    }

    @Test fun theUnsignedResultKeepsTheRequestedRawAmountAndFallsBackOnce() {
        val sell = source.substringAfter("private fun tryPumpPortalSell(").substringBefore("\n    private fun ")
        val local = sell.indexOf("localPumpSell9118(ts, wallet, tokenUnits, slipPct, fee9837)")   // V5.0.9839 — the urgent sale's own fee level
        val portal = sell.indexOf("val built = localSell9118 ?: com.lifecyclebot.network.PumpFunDirectApi.buildSellTx(")
        assertTrue(sell.indexOf("ProfitExitTruth8163.preflight(") in 0 until local)
        assertTrue(local in 0 until portal)
        assertTrue(sell.indexOf("tokenAmount     = tokenUnits", portal) in portal until sell.indexOf("Phase.SELL_TX_BUILT", portal))
    }
}
