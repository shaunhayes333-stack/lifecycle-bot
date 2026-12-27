package com.lifecyclebot.perps

import com.lifecyclebot.perps.crypto.CryptoUniverseRouteResolver
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9773StaticQueueTest {
    private val src = File("src/main/kotlin/com/lifecyclebot")
    private val trader by lazy { src.resolve("perps/CryptoAltTrader.kt").readText() }

    @Test fun retainedStaticOrderStillRequiresTheFinalRouteGate() {
        val queue = "BTC AAVE FIL SHIB ZEC SNX HBAR RUNE AVAX SUI DASH ZEN COMP LTC LDO ICP UNI BCH ENA PENDLE STRK TAO SC OSMO PERP PIXEL CELO METIS ZK ENJ WBTC VET".split(" ")
        assertEquals(listOf("LDO", "UNI", "WBTC"), queue.filterNot(CryptoUniverseRouteResolver::staticPaperOnly9773))
        val pass = trader.substringAfter("for ((signal, verdict) in v3Filtered)").substringBefore("private suspend fun analyzeAlt(")
        val check = pass.indexOf("CryptoUniverseRouteResolver.staticPaperOnly9773(")
        assertTrue(check in 0 until pass.indexOf("evictWeakestForReplacement(signal.score, pass)"))
        assertTrue(pass.substring(0, check).contains("if (scanPaper7803 && !LEVERAGE_VENUE_AVAILABLE_7183"))
        assertTrue(pass.substring(0, check).contains("signal.dynChainId.isNullOrBlank()"))
        assertTrue(trader.contains("val routeReal7005 = route?.route?.isRealTradeable7005() == true"))
    }

    @Test fun proposalNeverRegistersCapitalAndHeatFollowsOneConfirmedLot() {
        val scan = trader.substringAfter("private suspend fun runScanCycle()").substringBefore("private suspend fun analyzeAlt(")
        assertFalse(scan.contains("PortfolioHeatAI.addPosition"))
        assertFalse(scan.contains("refreshCryptoHeat9773("))
        assertTrue(trader.contains("sizeSol = pos.sizeSol, leverage = pos.leverage"))
        assertTrue(trader.contains("val key = \"ALT_LOT_\$id\""))
        val open = trader.indexOf("positions[position.id]         = position")
        assertTrue(open in 0 until trader.indexOf("refreshCryptoHeat9773(position.id)"))
        val close = trader.substringAfter("val closedOutcome9320 = CryptoCloseOutcome9320.consume(")
        assertTrue(close.indexOf("refreshCryptoHeat9773(positionId)") in 0 until close.indexOf("val pnlSolFast ="))
        assertTrue(trader.contains("refreshCryptoHeat9773(projected.id)"))
        assertTrue(trader.contains("if (!partial9320) return\n        refreshCryptoHeat9773(positionId)"))
        assertTrue(trader.contains("refreshCryptoHeat9773(pos.id)"))
    }

    @Test fun staticBehaviourReadsTheCapturedBook() {
        assertTrue(trader.contains("analyzeAlt(market, data, scanPaper7803)"))
        assertTrue(trader.contains("CryptoBrain.scoreAdjustment(paperStatic8832)"))
        assertTrue(trader.contains("CryptoBrain.confidenceModifier(paperStatic8832)"))
    }

    @Test fun reentryMemoryBelongsToOneMintAndBook() {
        val mint = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"
        fun key(a: String, paper: Boolean = true) = CryptoMintOccupancy9769.cooldownKey9773(a, paper)
        assertEquals(key(mint), key("solana|$mint"))
        assertNotEquals(key(mint), key(mint, false))
        assertNotEquals(key(mint), key(mint.lowercase()))
        assertNotEquals(key(mint), key("eth|$mint"))
        assertEquals("", key("  "))
        assertTrue(trader.contains("cooldownKey9773(it, paper7803)"))
        assertTrue(trader.contains("cooldownKey9773(it, pos.isPaper)"))
    }

    @Test fun adoptionMatchesOnlyTheSameAddressDespiteSharedTicker() {
        val wbtc = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"
        fun matches(key: String) = DynamicAltTokenRegistry.sameAsset8866(key, wbtc)
        assertTrue(matches("solana|$wbtc"))
        assertFalse(matches(wbtc.lowercase()))
        assertFalse(matches("eth|$wbtc"))
        assertFalse(matches("C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump"))
        val recovery = src.resolve("engine/truth/CanonicalAssetEntryContract6551.kt").readText()
            .substringAfter("fun confirmRecoveredCryptoOpen7803(").substringBefore("val intent = matches.single()")
        assertTrue(recovery.contains("sameAsset8866(intent.mint, assetId)"))
        assertFalse(recovery.contains("intent.symbol"))
        assertTrue(recovery.contains("if (matches.size != 1)"))
    }
}
