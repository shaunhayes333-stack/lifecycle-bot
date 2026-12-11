package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.HolderRefusal9442 as H
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9442 — each holder refusal keeps whose wallet, how big, how often, and the first later pass, per coin. */
class Aate9442HolderRefusalKeptTest {
    @Test fun creatorMatch() {
        assertTrue(H.topIsDev9442(12.30, 12.28))
        assertFalse(H.topIsDev9442(12.30, 4.0))
        assertFalse(H.topIsDev9442(12.30, Double.NaN))
        assertFalse(H.topIsDev9442(0.0, 0.0))
    }

    @Test fun perCoinRecord() {
        H.resetForTest()
        H.noteRefused("MintA", "LAUNCH_ONE_WALLET_10", 14.2, 3_500.0, 1_000L, 7_000L)
        H.noteRefused("MintA", "LAUNCH_ONE_WALLET_10", 11.0, 9_000.0, 1_000L, 40_000L)
        H.notePassed("MintA", Double.NaN, 50_000L)   // no reading: not a pass
        assertTrue(H.brief("MintA").contains("cleared=never"))
        H.notePassed("MintA", 8.4, 96_000L)
        H.notePassed("MintA", 6.0, 120_000L)          // the first pass stands
        val b = H.brief("MintA")
        assertTrue(b, b.contains("first{age=6s cap=$3.5k wallet=14.2% arm=LAUNCH_ONE_WALLET_10"))
        assertTrue(b, b.contains("refusals=2 over=33s last=11.0% cleared=89s@8.4%"))
        assertEquals("", H.brief("Other"))
        assertTrue(H.statusLine().contains("coins=1 refusals=2 topIsDev=0 clearedLater=1 clearP50=89s"))
    }

    @Test fun theWiring() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        assertTrue(g.contains("holderRefused9442(ts, \"LAUNCH_ONE_WALLET_10\", launch9219, now)"))
        assertTrue(g.contains("com.lifecyclebot.engine.truth.HolderRefusal9442.notePassed(ts.mint, launch9219 ?: single9019, now)"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/RunnerCapture8017.kt").readText().contains("HolderRefusal9442.brief(r.mint)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9442."))
    }
}
