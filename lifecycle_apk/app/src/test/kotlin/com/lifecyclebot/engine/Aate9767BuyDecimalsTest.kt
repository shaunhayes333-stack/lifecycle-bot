package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.MintDecimalsAuthority6392
import com.lifecyclebot.engine.truth.MintSupply8418
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9767 — 2krFa5 and BxTE4r, 28 Dec, 5.0.9763: approved, then ended because the row had no decimals the chain had given. */
class Aate9767BuyDecimalsTest {
    private val mint = "2krFa5c4ReECLVi7dGc5Sahms9BNDtxarxAxoqxKpump"
    private val quote = SwapQuote(raw = JSONObject(), outAmount = 900_000_000_000L, priceImpactPct = 0.4, inputMint = JupiterApi.SOL_MINT, outputMint = mint, inAmount = 62_000_000L)
    private fun coin() = TokenState(mint, symbol = "2krFa5").also { it.lastPrice = 4.2e-6 }

    @Before @After fun tidy() { MintSupply8418.resetForTest8418(); MintDecimalsAuthority6392.clearForTest() }

    private fun chainRead(decimals: Int) = MintSupply8418.noteAccountInfo8418(mint, JSONObject().put("context", JSONObject().put("slot", 5L)).put("value",
        JSONObject().put("owner", "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA").put("data", JSONObject().put("parsed", JSONObject().put("type", "mint")
            .put("info", JSONObject().put("supply", "1000000000000000").put("decimals", decimals).put("isInitialized", true))))))

    @Test fun theChainsDecimalsPriceTheQuote() {
        val ts = coin()
        assertEquals("PRE_BROADCAST_QUOTE_PRICE_UNAVAILABLE", SizingQuoteRecheck8153.preBroadcastQuoteRefusal8167(ts, 0.062, quote, 60.5))
        assertTrue(chainRead(6))
        assertEquals(6, MintSupply8418.decimalsForBuy9767(ts))
        assertNull(SizingQuoteRecheck8153.preBroadcastQuoteRefusal8167(ts, 0.062, quote, 60.5))
    }

    @Test fun nothingIsGuessedWhenTheChainHasNotAnswered() {
        val ts = coin()
        assertNull(MintSupply8418.decimalsForBuy9767(ts)); assertNull(ts.tokenMap.decimals)
        assertEquals("PRE_BROADCAST_QUOTE_PRICE_UNAVAILABLE", SizingQuoteRecheck8153.preBroadcastQuoteRefusal8167(ts, 0.062, quote, 60.5))
        MintDecimalsAuthority6392.resolveAndCache(mint, 9)
        assertEquals(9, MintSupply8418.decimalsForBuy9767(ts)); assertEquals(9, ts.tokenMap.decimals)
    }

    @Test fun aProvidersWrongFigureGivesWayToTheMintAccount() {
        val ts = coin().also { it.tokenMap.decimals = 9 }
        chainRead(6); assertEquals(6, MintSupply8418.decimalsForBuy9767(ts))
    }

    @Test fun everyLiveBuyReadsThemFirstAndAZoneStopNamesItsCoin() {
        val x = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val buy = x.substringAfter("    private fun liveBuy(ts: TokenState").substringBefore("    private fun liveBuyBody9574(")
        assertTrue(buy.indexOf("MintSupply8418.decimalsForBuy9767(ts)") in 1 until buy.indexOf("return liveBuyHeld9627("))
        assertTrue(buy.contains("ExecutionAttemptLease.noteNotOpened9767("))
        assertTrue(x.substringAfter("    private fun liveTopUp(ts: TokenState").take(400).contains("MintSupply8418.decimalsForBuy9767(ts)"))
        ExecutionAttemptLease.noteNotOpened9767(mint, "2krFa5", "MOONSHOT", "ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE")
        assertTrue(ExecutionAttemptLease.buyTerminalsForReport8726().contains("2krFa5c4Re 2krFa5 MOONSHOT ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE"))
    }
}
