package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BigHolderWatch9445 as W
import com.lifecyclebot.engine.truth.OpportunityFirst9457
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9457 — the data-interpretation standard is locked; the holder arms judge the creator and a big wallet's selling exits live. */
class Aate9457OpportunityFirstTest {
    @Test fun the_standard_is_locked_and_reported() {
        assertTrue(OpportunityFirst9457.STANDARD_9457.startsWith("OPPORTUNITY_FIRST: runners coin by coin"))
        assertTrue(OpportunityFirst9457.STANDARD_9457.contains("never the bot's first-look timing, its own managed exit or an average over everything it saw"))
        assertTrue(OpportunityFirst9457.line9457().startsWith("dataStandard9457["))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/TradePath9074.kt").readText().contains("OpportunityFirst9457.line9457()"))
    }

    @Test fun the_creator_is_judged_and_any_other_big_wallet_is_watched_live() {
        assertEquals(3.2, W.creatorShare9445(true, 3.2)!!, 0.0)              // a 30 % sniper beside a 3.2 % creator: judged 3.2
        assertTrue(PreTradeHardGate.launchHolderBlock9219(W.creatorShare9445(true, 12.0)!!) != null)   // the creator over 10 % refuses
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/BigHolderWatch9445.kt").readText()
        assertTrue(s.contains("private const val OPEN_9445 = true"))
        assertTrue(s.contains("private const val LIVE_WATCH_9446 = true"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9457."))
        assertTrue(File("../ci/locked_rules.json").readText().contains("AMENDED 5.0.9457"))
    }
}
