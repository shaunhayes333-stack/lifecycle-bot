package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.perps.CryptoAltTrader
import com.lifecyclebot.perps.PerpsDirection
import com.lifecyclebot.perps.PerpsMarket
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class Aate9563CryptoConfirmedBasisTest {
    private val mint = "So11111111111111111111111111111111111111112"
    private val receipt = "confirmed-buy-signature"
    private val canonical = CanonicalPositionAuthority6441.Position(
        "ALT:a23", "live", mint, "A23", "CRYPTO_ALT", receipt, 123L,
        0.22, BigInteger("250"), BigInteger("250"), 0.0, 0.0, 0.0, 0.0, 6,
        lifecycle = CanonicalPositionAuthority6441.Lifecycle.OPEN,
        lastMutationMs = 123L, quarantineReason = "", entryPriceUsd = 110.0, assetClass = AssetClass.CRYPTO_ALT,
    )
    private val draft = CryptoAltTrader.AltPosition(
        id = canonical.positionId, market = PerpsMarket.DYN, dynMint = mint,
        direction = PerpsDirection.LONG, isSpot = true, isPaper = false, canonicalAssetKey = "solana|$mint",
        entryPrice = 100.0, currentPrice = 105.0, sizeSol = 0.2, leverage = 1.0,
        takeProfitPrice = 125.0, stopLossPrice = 95.0, aiScore = 70, aiConfidence = 80,
        reasons = listOf("EXACT_CHART_LEVELS"), openTime = 100L,
    )

    @Test fun confirmedBasisMatchesRestartAndNotTheSignal() {
        val hot = CryptoAltTrader.projectConfirmedOpenA23(draft, canonical, mint, receipt)!!
        // $105 is a loss against the actual $110 buy, not a win against the old $100 signal.
        assertTrue(draft.currentPrice / draft.entryPrice - 1.0 > 0.0)
        assertTrue(hot.currentPrice / hot.entryPrice - 1.0 < 0.0)
        assertEquals(110.0, hot.entryPrice, 0.0)
        assertEquals(0.22, hot.sizeSol, 0.0)
        assertEquals(123L, hot.openTime)
        assertEquals(draft.stopLossPrice, hot.stopLossPrice, 0.0)
        assertEquals(draft.takeProfitPrice, hot.takeProfitPrice, 0.0)
        assertEquals(hot, CryptoAltTrader.restoreCanonicalPosition8521(canonical, hot))
    }

    @Test fun foreignOrUnfundedReceiptDoesNotPublishADraft() {
        for (bad in listOf(null, canonical.copy(positionId = "another"), canonical.copy(mode = "paper"),
            canonical.copy(mint = "another"), canonical.copy(runId = "another"),
            canonical.copy(assetClass = AssetClass.SOLANA_TOKEN), canonical.copy(entryPriceUsd = Double.NaN),
            canonical.copy(remainingQtyRaw = BigInteger.ZERO),
            canonical.copy(lifecycle = CanonicalPositionAuthority6441.Lifecycle.CLOSED))) {
            assertNull(CryptoAltTrader.projectConfirmedOpenA23(draft, bad, mint, receipt))
        }
        assertNull(CryptoAltTrader.projectConfirmedOpenA23(draft.copy(isPaper = true), canonical, mint, receipt))
        assertNull(CryptoAltTrader.projectConfirmedOpenA23(draft, canonical, mint, ""))
    }

    @Test fun realOpenAndScorerUseExactProjectionAndNotSyntheticBuy() {
        val source = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val open = source.substringAfter("val openedA23 =").substringBefore("private sealed class LiveCryptoOpenResult7434")
        assertTrue(open.indexOf("projectConfirmedOpenA23(position") in 0 until open.indexOf("markConfirmed("))
        assertTrue(open.indexOf("projectConfirmedOpenA23(position") in 0 until open.indexOf("positions[position.id]"))
        val entry = open.substringAfter("PerpsUnifiedScorerBridge.registerEntry(").substringBefore("entryLiqUsd")
        assertTrue(entry.contains("entryPrice = position.entryPrice"))
        assertFalse(entry.contains("entryPrice = signal.price"))
    }
}
