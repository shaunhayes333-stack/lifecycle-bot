package com.lifecyclebot.engine

import com.lifecyclebot.network.PriorityFee8009
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9839 (R296) — an urgent sale pays at least its own coin's accounts' high fee level; it never pays less than before. */
class Aate9839CoinSellFeeTest {
    @Test fun neverLowerRaisedToTheCoin() {
        assertEquals(100_000L, PriorityFee8009.sellMicro9837(100_000L, 0L))
        assertEquals(100_000L, PriorityFee8009.sellMicro9837(100_000L, 50_000L))
        assertEquals(400_000L, PriorityFee8009.sellMicro9837(100_000L, 400_000L))
        assertEquals(PriorityFee8009.CAP_MICRO_LAMPORTS, PriorityFee8009.sellMicro9837(100_000L, 99_000_000L))
    }

    @Test fun wired() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("else try { com.lifecyclebot.network.PriorityFee8009.sellPumpSol9837(ts.mint, priorityFeeSol) }"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText().contains("PriorityFee8009.sellJupiterMicro9837("))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/SpikeCapture7943.kt").readText().contains("PriorityFee8009.primeCoin9837(ts.mint, ts.lastPricePoolAddr)"))
    }
}
