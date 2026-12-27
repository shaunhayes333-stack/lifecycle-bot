package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FlatSeat9764 as flat
import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** V5.0.9764 (R239) — owner, 27 Dec 2026: "the watchlist needs to be bigger obviously same as probation. shit coins flat etc get dropped faster". */
class Aate9764FlatSeatTest {
    private val t = System.currentTimeMillis()
    private val coin = "FlatSeatCoin" + "x".repeat(28) + "pump"
    private val other = "FlatSeatOther" + "z".repeat(27) + "pump"

    @Before @After fun reset() { flat.resetForTest(); TradeTape8100.resetForTest8100() }

    /** Trades of other coins every five seconds from [from] to now: the feed is alive. */
    private fun feed(from: Long) { var a = from; while (a <= t) { flat.heard(a); a += 5_000L } }
    private fun trade(mint: String, ago: Long, px: Double) = TradeTape8100.note8100(mint, px, 0.3, true, t - ago)
    private fun of(mint: String = coin, since: Long = t - 3_600_000L, live: Boolean = true) = flat.of(mint, since, t, live)

    @Test fun aCoinNobodyTradesGivesUpItsSeatAndLaterLeavesProbation() {
        feed(t - 3_600_000L)
        trade(coin, 80_000L, 4e-8)
        assertNull("80 s without a trade is not quiet yet", of())
        TradeTape8100.resetForTest8100()
        trade(coin, 95_000L, 4e-8)
        assertEquals("QUIET_9764", of())
        assertNull("a coin seated for under a minute keeps its seat", of(since = t - 50_000L))
        TradeTape8100.resetForTest8100()
        trade(coin, 31 * 60_000L, 4e-8)
        assertEquals("DEAD_9764", of())
    }

    @Test fun aCoinTradingInsideThreePercentIsFlatAndOneThatMovesIsNot() {
        feed(t - 3_600_000L)
        for (k in 20 downTo 1) trade(coin, k * 15_000L, 4e-8 * (1 + 0.01 * (k % 2)))
        assertEquals("FLAT_9764", of())
        trade(coin, 2_000L, 4.3e-8)
        assertNull("the trade that moves it keeps it", of())
        for (k in 6 downTo 1) trade(other, k * 15_000L, 4e-8)
        assertNull("90 s of history cannot call a coin flat", of(other))
    }

    @Test fun whatCannotBeReadIsNeverFlat() {
        trade(coin, 600_000L, 4e-8)
        assertNull("no feed heard", of())
        flat.heard(t - 60_000L); flat.heard(t)
        assertNull("the feed was away until now: the silence was not heard", of())
        flat.resetForTest(); feed(t - 3_600_000L)
        assertEquals("QUIET_9764", of())
        assertNull("no trade of its own on the tape", of(other))
        assertNull("not a pump.fun coin", of("So11111111111111111111111111111111111111112"))
        assertNull("paper is not touched", of(live = false))
    }

    @Test fun theTimerNoLongerSeatsAFlatCoinAndAWokenCoinGetsItsSeat() {
        val reg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        val hold = reg.indexOf("if (flatParked9764(mint, entry, now)) continue")
        assertTrue(hold > 0 && hold < reg.indexOf("promoteFromProbation(mint, \"TIMEOUT_AUTO_PROMOTE\")"))
        assertTrue("a full list drops a flat coin before it turns one away",
            reg.indexOf("MAX_WATCHLIST_SIZE) flatSeat9764(mint") in 1 until reg.indexOf("WATCHLIST_OVER_CAP_ROUTED_TO_PROBATION_7735"))
        assertTrue("a held coin is never dropped", reg.contains("?.takeIf { !isMintHeldAnywhere(mint)"))
        val svc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(svc.contains("GlobalTradeRegistry.promoteFromProbation(mint, \"OWN_TRIGGER_9764\")"))
        assertTrue(svc.contains("GlobalTradeRegistry.dropFlat9764(mint, \"LIST\", nowMs)"))
    }
}
