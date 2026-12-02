package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PaperQuote9189
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9197 — 2 Dec 17:57 (5.0.9194, PAPER): QUALITY bought 7wvvpZ 17:55:10, RAPID_CATASTROPHE_STOP -18 % at 17:55:47 and
 * bought it again 4 s later, sold -6 % and bought again 13 s later: paper was never cooled, live is. 59 of 90 paper fills had
 * no Jupiter quote (network DEGRADED) and were model-priced; a live buy with no quote is never sent.
 */
class Aate9197PaperLikeLiveTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aPaperCloseCoolsOnlyThePaperBook() {
        val mint = "7wvvpZ25wmTest9197xxxxxxxxxxxxxxxxxxxxxxxxx"
        MintReEntryCooldown.clear(mint, "test")
        MintReEntryCooldown.clear(MintReEntryCooldown.paperKey9197(mint), "test")
        MintReEntryCooldown.onFinalisedClose(mint, "RAPID_CATASTROPHE_STOP", -18.0, paper = true)
        assertNotNull("paper is held", MintReEntryCooldown.shouldBlockReEntry(mint, paper = true))
        assertNull("a paper close never holds a live buy", MintReEntryCooldown.shouldBlockReEntry(mint))
        val why = MintReEntryCooldown.shouldBlockReEntry(mint, paper = true)!!
        val secs = Regex("(?:remaining|wait) (\\d+)s").find(why)!!.groupValues[1].toLong()
        assertTrue("RAPID_CATASTROPHE_STOP is catastrophic: the 600 s wait ($why)", secs >= 590L)
        MintReEntryCooldown.clear(MintReEntryCooldown.paperKey9197(mint), "test")
        assertNull(MintReEntryCooldown.shouldBlockReEntry(mint, paper = true))
        assertEquals("PAPER9197:$mint", MintReEntryCooldown.paperKey9197(mint))
        assertTrue(MintReEntryCooldown.activeLine9197().contains("paperHeld9197="))
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("if (proofStateForJournal4502.equals(\"PAPER_SIMULATED\", true) && tradeWithMint.side.equals(\"SELL\", true)) {"))
        assertTrue(ex.contains("MintReEntryCooldown.shouldBlockReEntry(ts.mint, paper = true)"))
        assertTrue(ex.contains("markPaperBuyNotOpened(com.lifecyclebot.engine.truth.PaperQuote9189.NO_QUOTE_9197)"))
        assertTrue(src("engine/TicketRetry8327.kt").contains("MintReEntryCooldown.shouldBlockReEntry(mint, paper)"))
        assertEquals("PAPER_NO_QUOTE_9197", PaperQuote9189.NO_QUOTE_9197)
        assertTrue(PaperQuote9189.line9189().contains("buysNotBought9197="))
        val dns = src("network/CachedDns9157.kt")
        assertTrue("a cold host is resolved once at a time", dns.indexOf("synchronized(missLock9197(hostname)) {") < dns.indexOf("misses.incrementAndGet()"))
        assertTrue(com.lifecyclebot.network.CachedDns9157.line9157().contains("joinedMiss9197="))
    }
}
