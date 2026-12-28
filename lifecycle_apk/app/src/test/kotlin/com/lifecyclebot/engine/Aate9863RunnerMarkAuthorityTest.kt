package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.LaunchpadMigration8911
import com.lifecyclebot.engine.truth.TokenFacts
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Exact trigger authority is not a stop threshold or a new entry gate. */
class Aate9863RunnerMarkAuthorityTest {
    private val now = System.currentTimeMillis()
    private val mint = "Nayantara9863pump"
    private fun state(entry: Long = now - 60_000L) = TokenState(
        mint = mint, position = Position(qtyToken = 100_000.0, entryPrice = 0.000010, entryTime = entry)
    )

    @After fun reset() { LaunchpadMigration8911.resetForTest8911(); ChainFedMarks8418.resetForTest8418() }

    @Test fun rejectedOldCatastropheCannotReplaceNewerGreenProviderMark() {
        val ts = state()
        val green = ts.position.entryPrice * 4.12
        val crash = ts.position.entryPrice * 0.19
        // The prior chain-only precheck did NOT catch a newer provider observation.
        assertTrue(TokenFacts.writePrice(ts, green, "DEXSCREENER", TokenFacts.Rank.PROVIDER, now - 500L, now))
        assertFalse(TokenFacts.writePrice(ts, crash, "PUMP_PORTAL_TRADE_WS_7278", TokenFacts.Rank.CHAIN, now - 1_000L, now))
        assertTrue(RunnerGrab7967.currentAcceptedMark9863(ts, green, now - 500L, now))
        assertFalse(RunnerGrab7967.currentAcceptedMark9863(ts, crash, now - 1_000L, now))
        assertEquals(green, ts.lastPrice, 0.0)
        // A genuinely later accepted collapse must still have the existing hard-stop authority.
        assertTrue(TokenFacts.writePrice(ts, crash, "PUMP_PORTAL_TRADE_WS_7278", TokenFacts.Rank.CHAIN, now, now))
        assertTrue(RunnerGrab7967.currentAcceptedMark9863(ts, crash, now, now))
        assertFalse(RunnerGrab7967.currentAcceptedMark9863(ts, green, now - 500L, now))
    }

    @Test fun staleOrPreEntryPricesAreNotPresentRunnerTriggers() {
        val ts = state(now - 1_000L)
        val price = ts.position.entryPrice * 0.19
        assertTrue(TokenFacts.writePrice(ts, price, "PUMP_PORTAL_TRADE_WS_7278", TokenFacts.Rank.CHAIN, now - 1_001L, now))
        assertFalse(RunnerGrab7967.currentAcceptedMark9863(ts, price, now - 1_001L, now))
        assertTrue(TokenFacts.writePrice(ts, price, "PUMP_PORTAL_TRADE_WS_7278", TokenFacts.Rank.CHAIN, now, now))
        assertTrue(RunnerGrab7967.currentAcceptedMark9863(ts, price, now, now + 5_000L))
        assertFalse(RunnerGrab7967.currentAcceptedMark9863(ts, price, now, now + 5_001L))
        assertFalse(RunnerGrab7967.currentAcceptedMark9863(ts, price, now, now - 1L))
        assertFalse(RunnerGrab7967.currentAcceptedMark9863(ts, null, now, now))
    }

    @Test fun retiredCurveCannotActButNewPoolStillCan() {
        val ts = state()
        val curve = ts.position.entryPrice * 0.19
        assertTrue(TokenFacts.writePrice(ts, curve, "PUMP_PORTAL_TRADE_WS_7278", TokenFacts.Rank.CHAIN, now - 200L, now, "pump.curve"))
        assertTrue(RunnerGrab7967.currentAcceptedMark9863(ts, curve, now - 200L, now))
        LaunchpadMigration8911.markForTest8911(mint)
        assertFalse(RunnerGrab7967.currentAcceptedMark9863(ts, curve, now - 200L, now))
        val newPoolPrice = ts.position.entryPrice * 4.12
        assertTrue(TokenFacts.writePrice(ts, newPoolPrice, "PUMPSWAP_VAULT_WS_8018", TokenFacts.Rank.CHAIN, now, now,
            "DexPool9863aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
        assertTrue(RunnerGrab7967.currentAcceptedMark9863(ts, newPoolPrice, now, now))
    }

    @Test fun delayedTickCannotRegressAcceptedChainHold() {
        ChainFedMarks8418.note8418(mint, now)
        ChainFedMarks8418.note8418(mint, now - 40_000L)
        assertTrue(ChainFedMarks8418.chainFed8418(mint, now + 40_000L))
        assertFalse(ChainFedMarks8418.chainFed8418(mint, now + 60_001L))
    }

    @Test fun bothRunnerCallSitesEnforceCurrentMarkAndPublishBeforeAnyTradeWake() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val mark = bot.substringAfter("private fun applyPumpTradeMark7278(").substringBefore("private fun startCorpusAndChartLibrary7950()")
        val refused = mark.indexOf("if (!acceptedPrice9645) return")
        assertTrue(refused >= 0)
        for (consumer in listOf("ChainFedMarks8418.note8418(mint, now)", "QuoteFreshnessGuard6452.note(",
            "MintSupply8418.capUsd8418", "resolveExecutableFromSourceEvidence6616(", "MarkBars7948.note7948", "RunnerGrab7967.heldExit7967",
            "SpikeCapture7943.onMark", "wakeRapidOnFall8008")) assertTrue("write refusal must precede $consumer", mark.indexOf(consumer) > refused)
        val published = mark.indexOf("resolveExecutableFromSourceEvidence6616(")
        assertTrue(published in 1 until mark.indexOf("if (cross9645 != null)"))
        assertTrue(published in 1 until mark.indexOf("RunnerGrab7967.heldExit7967"))
        assertTrue(mark.indexOf("currentAcceptedMark9863") in 1 until mark.indexOf("RunnerGrab7967.heldExit7967"))
        assertTrue(mark.contains("quoteAgeMs = (System.currentTimeMillis() - now)"))
        assertTrue(mark.contains("dex = if (curveMark8658) \"PUMP_FUN\""))
        val spike = File("src/main/kotlin/com/lifecyclebot/engine/SpikeCapture7943.kt").readText()
        assertTrue(spike.indexOf("if (RunnerGrab7967.currentAcceptedMark9863(ts, px, ts.lastPriceUpdate, nowMs))")
            in 1 until spike.indexOf("RunnerGrab7967.heldExit7967(ts, px, nowMs, sell)"))
        val validator = File("src/main/kotlin/com/lifecyclebot/network/ValidatorMarket8506.kt").readText()
        assertTrue(validator.contains("val accepted9863 = TradeTape8100.note8285("))
        assertTrue(validator.contains("onConfirmed?.invoke(s, accepted9863)"))
        val callback = bot.substringAfter("ValidatorMarket8506.onConfirmed = { event, accepted9863 ->")
            .substringBefore("XMintStream8506.start")
        assertTrue(callback.contains("&& accepted9863"))
        assertTrue(callback.contains("status.tokens[event.mint]?.position?.isOpen != true"))
        assertTrue(callback.contains("observedAtMs9729 = event.atMs"))
    }
}
