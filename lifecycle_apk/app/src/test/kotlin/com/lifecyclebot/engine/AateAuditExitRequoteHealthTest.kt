package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.ExitProviderHealth as Health
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AateAuditExitRequoteHealthTest {
    @Test fun requotesRespectTheExistingCircuitWithoutCountingLocalOrNoRouteRefusals() {
        Health.recordJupiterSellOk()
        try {
            repeat(3) {
                assertFalse(Health.rotateAfterJupiterRequoteFailure9551("local_lockout 503"))
                assertFalse(Health.rotateAfterJupiterRequoteFailure9551("NO_ROUTES_FOUND"))
            }
            assertFalse("one provider error is not a circuit", Health.rotateAfterJupiterRequoteFailure9551("HTTP 503"))
            assertTrue("second provider error should rotate before build", Health.rotateAfterJupiterRequoteFailure9551("HTTP 504"))
            assertTrue(Health.isJupiterExitDegraded())
            Health.recordJupiterAnyOk()
            assertFalse(Health.isJupiterExitDegraded())
        } finally {
            Health.recordJupiterSellOk()
        }
    }

    @Test fun failedQuoteRotatesBeforeBuildAndKeepsExistingSignedAttemptAdoption() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val ladder = src.substringAfter("val ladderJupiterPlan = recalcSellPlanForProcessor(")
        val untilBuild = ladder.substringBefore("val txResult = buildTxWithRetry(")
        val circuitClose = untilBuild.substringAfter("rotateAfterJupiterRequoteFailure9551(qex.message)) {")
        assertTrue(circuitClose.indexOf("if (sig == null) sig = adoptUnresolvedSignedSell8087") in 0 until circuitClose.indexOf("break"))
        val ray = ladder.indexOf("val rayPlan7311 =")
        val pump = ladder.indexOf("val rescueSlip =")
        assertTrue(ladder.lastIndexOf("if (sig == null) {", ray) in 0 until ray)
        assertTrue(ladder.lastIndexOf("if (sig == null) {", pump) in ray until pump)
        assertTrue(ladder.lastIndexOf("if (sig == null) sig = adoptUnresolvedSignedSell8087") > pump)
        assertTrue(src.substringAfter("private fun liveSellInScope7314(").indexOf("pendingSellSigToReuse8144(ts, wallet)") <
            src.substringAfter("private fun liveSellInScope7314(").indexOf("val ladderJupiterPlan ="))
    }
}
