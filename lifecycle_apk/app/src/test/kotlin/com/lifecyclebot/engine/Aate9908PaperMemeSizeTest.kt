package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9908 (R405) — a meme buy's size in the decision gate is not scaled by the wallet's drawdown. 5.0.9880 put
 * DrawdownCircuitAgg (a figure over every coin the wallet traded) on every meme buy, 0.2x to 1.0x. A live buy is R200's
 * balance stake and LiveRiskPolicy7807 replaces this size, so only paper was cut, and paper no longer sized as live does.
 */
class Aate9908PaperMemeSizeTest {
    private val fdg = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()

    @Test fun aMemeBuyIsNotCutByTheWalletsDrawdown() {
        val f = fdg.substringAfter("private fun symbolicSizeForEntry(").substringBefore("} catch")
        assertTrue(f.contains("if (memeOnly) 1.0"))
        assertFalse(f.contains("DrawdownCircuitAgg"))
        assertFalse(f.contains("getSignal("))
    }

    @Test fun theLiveBuyIsStillTheBalanceStake() {
        val policy = File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveRiskPolicy7807.kt").readText()
        assertTrue(policy.contains("if (balance9725) { size = i.balanceStakeSol9725; labels += BalanceStake9725.LABEL_9725 }"))
        assertTrue(fdg.contains("val symSizeAdj = symbolicSizeForEntry(symCtx, memeOnly)"))
    }
}
