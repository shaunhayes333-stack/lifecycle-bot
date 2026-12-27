package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.OwnTradeWitness9774
import com.lifecyclebot.engine.sell.OwnTradeWitness9774.Trade9774
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9774 — Bg91dS (Bg91dSnAKfF2hokTMZrChb5APabrzTmLRGpGeEd1zMP2): a -99 % catastrophe mark its own trades denied. */
class Aate9774OwnTradesDenyCrashTest {
    private val w = OwnTradeWitness9774
    private val entry = 1_798_363_910_471L   // Bg91dS's buy, its cash leg's receipt time
    private val sale = 1_798_364_186_873L    // the sale's final leg

    /** Its own tape in SOL per token: x1.31 of first print at the buy, about x1.43 at the sale (scaled; only ratios matter). */
    private val bg91 = listOf(Trade9774(entry - 4_000L, 1.30), Trade9774(entry + 2_000L, 1.31), Trade9774(entry + 9_000L, 1.33),
        Trade9774(sale - 30_000L, 1.40), Trade9774(sale - 3_000L, 1.43))

    @Test fun bg91dsCrashMarkIsDeniedByItsOwnTrades() {
        val own = w.ownMovePct9774(bg91, entry, sale)!!
        assertEquals(9.2, own, 0.1)
        assertTrue(w.disputes9774(-99.0, own))
    }

    @Test fun aRealFallOrAGoneTapeIsNotDisputed() {
        val crash = bg91 + Trade9774(sale - 1_000L, 0.02)
        assertFalse("its own trades fell too", w.disputes9774(-98.0, w.ownMovePct9774(crash, entry, sale)))
        assertNull("no fresh trade: a pulled pool trades nothing", w.ownMovePct9774(bg91.dropLast(1), entry, sale + 60_000L))
        assertNull("no trade near the buy", w.ownMovePct9774(bg91.filter { it.atMs > entry + 20_000L }, entry, sale))
        assertFalse("an ordinary stop is not checked", w.disputes9774(-20.0, 9.0))
        assertFalse(w.disputes9774(-99.0, null))
        assertFalse("the coin itself is down 55 %", w.disputes9774(-99.0, -55.0))
    }

    @Test fun theCatastropheCheckAsksTheCoinsTrades() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val fn = bot.substringAfter("private fun catastropheContradicted7289(").substringBefore("private fun ownTradesDeny9774(")
        assertTrue(fn.contains("ownTradesDeny9774(ts, currentMark.price, now9311)"))
        val witness = bot.substringAfter("private fun ownTradesDeny9774(").substringBefore("private fun dispatchProtectiveExit7176(")
        assertTrue(witness.contains(".filter { !it.priceOnly }"))
        assertTrue(witness.contains("OwnTradeWitness9774.Trade9774(it.atMs, it.priceSol)"))
        assertTrue(witness.contains("w.ownMovePct9774(trades, entryMs, nowMs)"))
    }
}
