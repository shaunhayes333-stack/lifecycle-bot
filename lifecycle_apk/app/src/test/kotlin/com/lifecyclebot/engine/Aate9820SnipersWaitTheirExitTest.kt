package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchEdge9275
import com.lifecyclebot.engine.truth.TradeTape8100.TapeBuf9652
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9823 (R281) — a sniper-heavy launch waits for its snipers' exit bucket, then buys when buyers win with the price held. */
class Aate9820SnipersWaitTheirExitTest {
    private val born = 1_798_462_000_000L
    private fun TapeBuf9652.trade(sec: Int, price: Double, sol: Double, buy: Boolean) {
        val at = born + sec * 1_000L
        insertOrdered(at, price, sol, buy, false, 0, 1, at, sol / price, false, true)
    }
    /** NORA's shape (research §7): snipers buy the first 15 s, sell out in one bucket, price holds, buyers win the next. */
    private fun nora(dumpBelowExitLow: Boolean, buyersAfter: Boolean) = TapeBuf9652().apply {
        trade(1, 1.0, 5.0, true); trade(3, 1.2, 4.0, true); trade(6, 1.4, 3.0, true)          // snipers in
        trade(16, 1.3, 2.0, false); trade(18, 1.15, 2.5, false); trade(21, 1.1, 3.0, false); trade(24, 1.12, 0.3, true)   // exit bucket, low 1.10
        if (dumpBelowExitLow) trade(33, 0.9, 1.0, false)
        if (buyersAfter) { trade(36, 1.2, 1.5, true); trade(39, 1.3, 1.2, true); trade(42, 1.32, 0.2, false) }
    }

    @Test fun theSnipersLeaveThenBuyersWinWithThePriceHeld() {
        assertTrue(LaunchEdge9275.snipersLeft9820(nora(false, true), born, born + 45_000L))
    }

    @Test fun noExitNoBuyersOrABrokenLowKeepsItWaiting() {
        assertFalse("exit seen, buyers not yet", LaunchEdge9275.snipersLeft9820(nora(false, false), born, born + 45_000L))
        assertFalse("the price broke under the exit low", LaunchEdge9275.snipersLeft9820(nora(true, true), born, born + 45_000L))
        val noExit = TapeBuf9652().apply { trade(1, 1.0, 5.0, true); trade(20, 1.2, 2.0, true); trade(35, 1.3, 1.0, true) }
        assertFalse("snipers still in", LaunchEdge9275.snipersLeft9820(noExit, born, born + 45_000L))
        assertFalse("before the exit happened", LaunchEdge9275.snipersLeft9820(nora(false, true), born, born + 14_000L))
    }

    @Test fun theGateWaitsInsteadOfRefusing() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchEdge9275.kt").readText()
        assertTrue(s.contains("Verdict9275.SNIPERS -> {"))
        assertTrue(s.contains("if (snipersLeftNow9820(ts.mint, nowMs)) {"))
        assertTrue(s.contains("terminal = CandidateAdmission8136.Terminal8136.DEFER_DATA, reason = REASON_SNIPERS_WAIT_9820"))
        assertFalse(s.contains("\"LAUNCH_SNIPERS_9275\""))
    }
}
