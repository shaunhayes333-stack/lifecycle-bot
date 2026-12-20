package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PostPartialProfitLockFreshness9643
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9643PostPartialFloorFreshnessTest {
    @Test fun noahMixedEpochWaitsThenANewerExecutableMarkMayTrigger() {
        val partialMutationAt = 1_797_741_428_630L
        assertFalse(PostPartialProfitLockFreshness9643.ready9643(
            partialSoldPct = 88.0,
            soldCostBasisSol = 0.09445333392000001,
            markObservedAtMs = partialMutationAt - 371L,
            canonicalMutationAtMs = partialMutationAt,
        ))
        assertTrue(PostPartialProfitLockFreshness9643.ready9643(
            partialSoldPct = 88.0,
            soldCostBasisSol = 0.09445333392000001,
            markObservedAtMs = partialMutationAt + 1L,
            canonicalMutationAtMs = partialMutationAt,
        ))
    }

    @Test fun unpartialedLotsDoNotAcquireANewDelay() {
        assertTrue(PostPartialProfitLockFreshness9643.ready9643(
            partialSoldPct = 0.0,
            soldCostBasisSol = 0.0,
            markObservedAtMs = 0L,
            canonicalMutationAtMs = Long.MAX_VALUE,
        ))
    }

    @Test fun guardIsBelowHardStopsAndOwnsOnlyProfitLockBranches() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val hardStop = bot.indexOf("TICK_HARD_FLOOR")
        val freshness = bot.indexOf("PostPartialProfitLockFreshness9643.ready(ts)")
        assertTrue(hardStop >= 0 && freshness > hardStop)
        assertTrue(bot.contains("!phantomRead && postPartialMarkFresh9643"))
        assertTrue(bot.contains("!runnerLockDeferred7277 && postPartialMarkFresh9643"))
    }
}
