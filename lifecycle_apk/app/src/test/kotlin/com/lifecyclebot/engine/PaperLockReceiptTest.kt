package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PaperLockReceiptTest {
    private val source by lazy { File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText() }

    @Test fun anotherSaleOrResetCannotCreditARefusedPaperLock() {
        for ((reason, mode) in listOf("capital_recovery" to "RECOVERY", "profit_lock" to "LOCK")) {
            val caller = source.substringAfter("val opReason6510 = \"" + reason + "_", "")
                .substringBefore("} else {")
            assertTrue(caller.contains("paperCredit = PaperCredit.$mode"))
            assertFalse(caller.contains("ts.position.qtyToken <"))
            assertFalse(caller.contains("ts.position ="))
        }
    }

    @Test fun onlyAppliedNonterminalPartialCarriesCreditIntoTheRemainingLot() {
        val body = source.substringAfter("private fun executeProfitLockSellPaperOrLive(", "")
            .substringBefore("val paperCostBasis = partial6510.soldCostBasis")
        val applied = body.indexOf("if (!partial6510.applied) return")
        assertTrue(applied > body.indexOf("CanonicalPaperPartialOperation6510.commit("))
        val copy = body.indexOf("if (partial6510.postQty <= java.math.BigInteger.ZERO) Position() else pos.copy(")
        assertTrue(copy > applied && applied > 0)
        for ((field, mode) in listOf("capitalRecoveredSol" to "RECOVERY", "profitLockedSol" to "LOCK"))
            assertTrue(body.indexOf("$field = if (paperCredit == PaperCredit.$mode) partial6510.grossProceeds else pos.$field") > copy)
    }
}
