package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AndroidSaleBoundary9741Test {
    private val engine = File("src/main/kotlin/com/lifecyclebot/engine")
    @Test fun routingAndSettlementRetainTheirOwnCaseRules() {
        val body = File(engine,"Executor.kt").readText()
            .substringAfter("private fun executeProfitLockSell(").substringBefore("\n    }\n")
        val route = body.indexOf("""val isRecoveryRoute = reason.contains("capital_recovery", ignoreCase = true)""")
        val settled = body.indexOf("""val isCapitalRecovery = reason.contains("capital_recovery")""")
        assertTrue(route >= 0 && settled > route)
        assertTrue(body.substring(route, settled).contains("isRecoveryRoute -> com.lifecyclebot.engine.sell.SellSafetyPolicy.maxSlippageBps(reason)"))
        assertTrue(body.substring(settled).contains("realizedCapitalRecovery4585 = isCapitalRecovery && pos.costSol > 0.0"))
        assertTrue(body.substring(settled).contains("realizedProfitLock4585 = !isCapitalRecovery && netPnl > 0.0"))
    }

    @Test fun partialPaperCheckStaysInsidePaperBeforeEconomicBooking() {
        val src = File(engine,"Executor.kt").readText()
        val body = src.substringAfter("private fun requestPartialSellWithDelivery8527(").substringBefore("\n    }\n")
        val paper = body.indexOf("if (isPaper) {\n            val pos = ts.position")
        val guard = body.indexOf("if (!paperPartialHasLedgerPosition(ts, pos, pct)) return")
        assertTrue(paper >= 0 && guard > paper && body.indexOf("if (economicPnlPct7029 == null) {",guard) > guard)
        assertTrue(body.contains("""return rejectPartial9539(receipt6566, "PAPER_PARTIAL_CLOSE_REJECTED_NO_LEDGER_POSITION")"""))
        assertTrue(body.contains("""return rejectPartial9539(receipt6566, "PAPER_PARTIAL_DECLINED_UNPRICEABLE_BASIS_7029")"""))
        assertEquals(1, body.split("paperPartialHasLedgerPosition(").size - 1)
        val helper = src.substringAfter("private fun paperPartialHasLedgerPosition(").substringBefore("\n    }\n")
        assertTrue(helper.contains("if (pos.qtyToken <= 1e-12 || pos.costSol <= 0.0)"))
        assertFalse(helper.contains("SellExecutionLocks"))
    }
}
