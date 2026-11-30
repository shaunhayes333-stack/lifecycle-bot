package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9128 — an off-pump.fun coin is not bought live under the measured $8.7k liquidity line, and the local Meteora DBC
 * buy proves its sell before it is signed (30 Nov: four off-pump buys never closed, 0.1735 SOL).
 */
class Aate9128OffPumpThinLiquidityTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun anOffPumpCoinUnderTheMeasuredLiquidityLineIsNotBoughtLive() {
        val g = PreTradeHardGate
        assertEquals(8_700.0, g.OFF_PUMP_MIN_LIQ_USD_9127, 0.0)
        assertTrue("ZEECASH at \$542", g.offPumpThinLiq9127(false, 542.0) != null)
        assertTrue("9fHHaQEX at \$1,070", g.offPumpThinLiq9127(false, 1_070.0) != null)
        assertEquals("at the line it may buy", null, g.offPumpThinLiq9127(false, 8_700.0))
        assertEquals("pump.fun coins keep their own rules", null, g.offPumpThinLiq9127(true, 542.0))
        assertEquals("an unread liquidity is left to the proof rules", null, g.offPumpThinLiq9127(false, -1.0))
        val gate = src("engine/PreTradeHardGate.kt")
        assertTrue(gate.contains("?.let { return block(ts, OFF_PUMP_THIN_LIQ_9127, it) }"))
        val ex = src("engine/Executor.kt")
        val allowed = ex.indexOf("listOf(custody.pool), \"METEORA_DBC_LOCAL_9119\"), \"METEORA_DBC_FINAL_SIGN\")")
        val sellable = ex.indexOf("{ raw -> jupiter.getQuote(ts.mint, JupiterApi.SOL_MINT, raw, 1_500) }, \"METEORA_DBC_FINAL_SIGN\")")
        val send = ex.indexOf("wallet.signSendAndConfirm(env?.txBase64 ?: fresh, false, 0L, senderCompatible = env != null)")
        assertTrue("the DBC buy proves its sell before it is signed", allowed in 0 until sellable && sellable < send)
    }

}
