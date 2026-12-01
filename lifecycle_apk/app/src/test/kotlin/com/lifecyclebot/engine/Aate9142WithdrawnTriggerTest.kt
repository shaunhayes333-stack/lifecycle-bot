package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9142 — a held (withdrawn) sell trigger is not the decision of the sell that runs later. */
class Aate9142WithdrawnTriggerTest {
    private val x = ExecTrace9087
    private val t0 = 1_800_000_000_000L

    @Test fun the_later_sell_carries_its_own_decision() {
        x.resetForTest9087()
        try {
            x.sellTrigger9087("MintW", "FALLBACK_SHITCOIN_TRAILING_STOP", t0)
            x.withdrawTrigger9142("MintW")   // held, then withdrawn by the stamper
            x.sellTrigger9087("MintW", "DEEP_CATASTROPHE_NET", t0 + 186_000L)
            x.sellStart9087("MintW", "SYM", "DEEP_CATASTROPHE_NET", 1.0, t0 + 186_000L, t0 + 187_000L)
            x.onTx9087("MintW", "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t0 + 188_000L)
            x.onTx9087("MintW", "SELL", "CONFIRMED", "JUPITER", t0 + 189_000L)
            val leg = x.legFor9087("MintW", "SELL", t0 + 189_500L)!!
            assertEquals("DEEP_CATASTROPHE_NET", leg.reason)
            assertEquals("decided->call is the catastrophe's own 1 s, not the held trail's 187 s", "1000", x.columns9087(leg, 1.0)[3])
        } finally { x.resetForTest9087() }
    }

    @Test fun the_stamper_withdraws_it() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ExitTelemetryStamper6732.kt").readText()
        assertTrue(s.contains("if (mint.isNotBlank() && !emergencyKept7809) ExecTrace9087.withdrawTrigger9142(mint)"))
        assertTrue(s.contains("try { ExecTrace9087.withdrawTrigger9142(mint) } catch (_: Throwable) {}"))
    }
}
