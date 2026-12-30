package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9864PaperRunnerBankAndIntentTest {
    // superseded by V5.0.9897 (R279 restored, owner 30 Dec "fix it all"): 9864's paper quarter bank at +25 % is removed.
    // Its offer/valid/quote tests are replaced by the check that no paper bank exists; the 9864 protective-intent
    // tests below are unchanged.
    @Test fun noPaperQuarterBankExists9897() {
        assertFalse(File("src/main/kotlin/com/lifecyclebot/engine/PaperRunnerBank9864.kt").exists())
        val spike = File("src/main/kotlin/com/lifecyclebot/engine/SpikeCapture7943.kt").readText()
        assertFalse(spike.contains("PaperRunnerBank9864.offer("))
        val plan = File("src/main/kotlin/com/lifecyclebot/engine/RunnerPlan8153.kt").readText()
        assertFalse(plan.contains("PaperRunnerBank9864.bank("))
    }

    @Test fun repeatedIntentWaitsStrongerRiskWinsAndUnsignedRefusalRetries() {
        var inFlight = true
        val book = ExitTruthArbiter8144.TicketBook8144(inFlight = { inFlight })
        val m = "bankRisk9864"
        val peak = "RUNNER_PEAK_CAPTURE_7980_350PK_130PCT"
        val stop = "RUNNER_HARD_STOP_7967_-81PCT"
        val rug = "LIQUIDITY_PULLED"
        assertTrue(book.claimProtectiveIntent9864(m, 1L, peak, 0.0, 1000L))
        assertFalse(book.claimProtectiveIntent9864(m, 1L, peak, 0.0, 1001L))
        assertTrue(book.claimProtectiveIntent9864(m, 1L, stop, 0.0, 1002L))
        assertFalse(book.claimProtectiveIntent9864(m, 1L, peak, 0.0, 1003L))
        assertTrue(book.admit8144(m, 1L, stop, 0.0, 1004L)) // same execution reentry
        assertTrue(book.consumeTick8144(m, 1L, 1L, stop, 0.0, 1005L))
        assertFalse(book.consumeTick8144(m, 1L, 2L, stop, 0.0, 1006L))
        assertTrue(book.consumeTick8144(m, 1L, 3L, rug, 0.0, 1007L))
        assertFalse(book.consumeTick8144(m, 1L, 4L, stop, 0.0, 1008L))
        inFlight = false
        assertTrue(book.claimProtectiveIntent9864(m, 1L, rug, 0.0,
            1007L + ExitTruthArbiter8144.CLAIM_GRACE_MS_8144 + 1L))
    }

    @Test fun partialDoorHasNoPaperBankBranchAndKeepsLiveBankRule() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val partial = ex.substringAfter("private fun requestPartialSellWithDelivery8527(")
        assertFalse(partial.contains("PaperRunnerBank9864.valid("))
        assertFalse(partial.contains("PaperRunnerBank9864.validateQuote("))
        assertTrue(partial.contains("if (!bank9499) profitEscalated8189"))
        assertFalse(partial.contains("paperBank9864"))
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("!executor.rapidProfitHeld9864(ts)"))
        assertTrue(ex.contains("runnerDoctrineHolds8584(ts, \"RAPID_INSTANT_PROFIT_CAPTURE_4301\", null)"))
    }
}
