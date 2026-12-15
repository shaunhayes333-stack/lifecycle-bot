package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.CloseLease
import com.lifecyclebot.engine.sell.ProtectiveExitClass7807
import com.lifecyclebot.engine.sell.SellSafetyPolicy
import com.lifecyclebot.engine.truth.LaunchEdge9275
import com.lifecyclebot.engine.truth.RunnerHunter9230
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9542 — a fired runner/positive fluid floor is time-critical profit protection, but never an emergency promotion.
 *
 * Device counterexample: WAHA / 7upa3ZgctPL7QNaXfaZ3F73JJjekbHQo9xnSarPopump /
 * LIVE:7upa3ZgctPL7QNaXfaZ3F73JJjekbHQo9xnSarPopump:17893:1. The automatic doctrine trail triggered at +15.14 %
 * after a +37.8 % peak; two sends later its exact terminal receipt retained +0.391089 %. This regression locks the
 * shared execution classification only. It does not claim the candidate would have achieved the trigger price.
 * RETURN / DdLy7G... / LIVE:...:66691:3 supplies the independent positive-fluid-floor case: peak +10.8%,
 * exact terminal +3.817058%, decision-to-confirmation 15.407s. RAPID_FLUID_STOP remains a negative control.
 */
class Aate9542RunnerTrailLandingTest {
    private val reasons = listOf(
        RunnerDoctrine8584.TRAIL_REASON_8630,
        RunnerHunter9230.TRAIL_REASON_9230,
        LaunchEdge9275.TRAIL_REASON_9278,
        "RAPID_TRAILING_STOP",
    )

    @Test fun everyExactRunnerFloorUsesTheExistingFastLandingClass() {
        reasons.forEach { reason ->
            assertTrue(reason, CloseLease.urgentProfitCapture7965(reason))
            assertEquals(reason, ProtectiveExitClass7807.Priority.PROFIT_PROTECTION, ProtectiveExitClass7807.of(reason))
            assertFalse("$reason is not an emergency", ProtectiveExitClass7807.isEmergency(reason))
        }
    }

    @Test fun timingRepairDoesNotRaiseSlippageOrBroadenOrdinaryTrails() {
        reasons.forEach { reason ->
            assertEquals(reason, SellSafetyPolicy.HARD_MAX_SELL_SLIPPAGE_BPS, SellSafetyPolicy.maxSlippageBps(reason))
            assertTrue(reason, SellSafetyPolicy.ladder(reason).all { it <= SellSafetyPolicy.HARD_MAX_SELL_SLIPPAGE_BPS })
        }
        assertFalse(CloseLease.urgentProfitCapture7965("RAPID_FLUID_STOP"))
        assertFalse(CloseLease.urgentProfitCapture7965("STALE_FLAT_CULL_7353"))
        assertFalse(CloseLease.urgentProfitCapture7965("MANUAL"))
    }

    @Test fun everyExecutionConsumerReadsTheSharedClassAndTheOffLoopClockMatches() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val executor = File(root, "Executor.kt").readText()
        val bot = File(root, "BotService.kt").readText()
        val lease = File(root, "sell/CloseLease.kt").readText()

        assertTrue(executor.contains("val fast = drain || com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965(reason)"))
        assertTrue(executor.contains("val fastLand7980 = isDrainExit || com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965(reason)"))
        assertTrue(lease.contains("ProtectiveExitClass7807.isEmergency(rawReason) || urgentProfitCapture7965(rawReason)"))
        assertTrue(bot.contains("com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965(reason) ->"))
        assertTrue(bot.contains("com.lifecyclebot.engine.sell.ProtectiveExitClass7807.emergencyRetryDelayMs(1)"))
    }
}
