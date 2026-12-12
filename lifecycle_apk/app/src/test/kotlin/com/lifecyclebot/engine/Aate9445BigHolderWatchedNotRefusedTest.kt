package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BigHolderWatch9445 as W
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9445 — any wallet but the creator may hold over the line; each big wallet at entry is watched and its selling exits. */
class Aate9445BigHolderWatchedNotRefusedTest {
    @Test fun theCreatorIsJudged() {
        assertEquals(3.2, W.creatorShare9445(true, 3.2, open = true)!!, 0.0)    // a 30 % sniper beside a 3.2 % creator: judged 3.2
        assertEquals(12.0, W.creatorShare9445(true, 12.0, open = true)!!, 0.0)  // creator over the line still refuses (10 % arm)
        assertNull("creator unknown: the largest wallet as before", W.creatorShare9445(false, 3.2, open = true))
        assertNull(W.creatorShare9445(true, Double.NaN, open = true))
        // superseded by V5.0.9457 — on by default again; was: assertNull("V5.0.9446 — off by default", W.creatorShare9445(true, 3.2))
        assertEquals(3.2, W.creatorShare9445(true, 3.2)!!, 0.0)
        assertTrue(PreTradeHardGate.launchHolderBlock9219(W.creatorShare9445(true, 3.2, open = true)!!) == null)
        assertTrue(PreTradeHardGate.launchHolderBlock9219(W.creatorShare9445(true, 12.0, open = true)!!) != null)
    }

    @Test fun sellingIsHalfTheEntryBag() {
        assertNull("a 20 % trim is not selling off", W.soldFrac9445(1.0e8, 0.8e8))
        assertNull(W.soldFrac9445(1.0e8, 0.51e8))
        assertEquals(0.5, W.soldFrac9445(1.0e8, 0.5e8)!!, 1e-9)
        assertEquals(1.0, W.soldFrac9445(1.0e8, 0.0)!!, 0.0)
        assertNull("bought more", W.soldFrac9445(1.0e8, 1.5e8))
        assertNull(W.soldFrac9445(0.0, 0.0))
        assertNull(W.soldFrac9445(1.0e8, Double.NaN))
        val r = W.REASON_9445 + "_SOLD35PCT"
        assertTrue("a rug-class exit, never held", com.lifecyclebot.engine.sell.ProtectiveExitClass7807.acceptsPoorImpact(r))
    }

    @Test fun openedCoinsAreGradedApart() {
        W.resetForTest()
        W.noteSale("M1", 1_000L, 40.0, true)                    // not an opened coin: ignored
        W.noteOpened("M1", 18.0, 2.0, 2_000L)
        W.noteSale("M1", 5_000L, -8.0, false)
        W.noteSale("M1", 5_000L, 60.0, true)
        W.noteOpened("M2", 12.0, 0.0, 200_000L)
        W.noteSale("M2", 1_000L, 90.0, true)                    // bought long before the opening read: not counted
        val s = W.statusLine()
        assertTrue(s, s.contains("coinsOpened=2"))   // V5.0.9457 — open again (was wouldOpen9446=2 while off)
        assertTrue(s, s.contains("openedCoinsSold{n=1 mean=+60.0±- last=[M1-8.0%(part),M1+60.0%]}"))
    }

    @Test fun theWiring() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        assertTrue(g.contains("com.lifecyclebot.engine.truth.BigHolderWatch9445.creatorShare9445(f?.creatorKnown == true, f?.devHeldPct ?: Double.NaN)"))
        assertTrue(g.contains("BigHolderWatch9445.creatorShare9445(f.creatorKnown, f.devHeldPct, open = true)"))
        assertTrue(g.contains("noteOpened9445(ts.mint, launch9219 != null, now)"))
        val b = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(b.contains("bigHolderSellExit9445(ts, wallet, effectiveBalance)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText().contains("BigHolderWatch9445.noteSale("))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9445."))
    }
}
