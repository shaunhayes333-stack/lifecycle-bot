package com.lifecyclebot.engine

import com.lifecyclebot.perps.CryptoAltTrader
import com.lifecyclebot.perps.PerpsDirection
import com.lifecyclebot.perps.PerpsMarket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.6654 regression coverage for DYN sentinel price/accounting corruption. */
class Aate6654CryptoDynMarkIdentityTest {

    private fun position(
        canonicalKey: String,
        markKey: String,
        entry: Double,
        current: Double,
        markAt: Long = System.currentTimeMillis(),
    ) = CryptoAltTrader.AltPosition(
        id = "ALT:test",
        market = PerpsMarket.DYN,
        dynSymbol = "REAL",
        dynName = "Real asset",
        dynMint = "real-mint",
        direction = PerpsDirection.LONG,
        isSpot = false,
        isPaper = true,
        canonicalAssetKey = canonicalKey,
        markAssetKey = markKey,
        markUpdatedAtMs = markAt,
        entryPrice = entry,
        currentPrice = current,
        sizeSol = 0.1,
        leverage = 3.0,
        takeProfitPrice = entry * 1.1,
        stopLossPrice = entry * 0.95,
        aiScore = 80,
        aiConfidence = 80,
        reasons = listOf("test"),
    )

    @Test
    fun `DYN mark from another asset cannot produce pnl`() {
        val poisoned = position(
            canonicalKey = "solana:asset-a",
            markKey = "solana:asset-b",
            entry = 0.0036,
            current = 25.14,
        )
        assertFalse(poisoned.hasTrustedMark())
        assertEquals(0.0, poisoned.getPnlPct(), 0.0)
        assertEquals(0.0, poisoned.getPnlSol(), 0.0)
    }

    @Test
    fun `fresh exact identity mark drives leverage pnl`() {
        val exact = position(
            canonicalKey = "solana:asset-a",
            markKey = "solana:asset-a",
            entry = 1.0,
            current = 2.0,
        )
        assertTrue(exact.hasTrustedMark())
        assertEquals(300.0, exact.getPnlPct(), 1e-9)
    }

    @Test
    fun `case-distinct Solana mint and another chain cannot drive held PnL`() {
        val mint = "A".repeat(32)
        val key = "solana|$mint"
        fun marked(mark: String) = position(canonicalKey = key, markKey = mark, entry = 1.0, current = 2.0)
        assertTrue(marked(key).hasTrustedMark())
        assertTrue("bare mint and chain-qualified exact mint remain equivalent", marked(mint).hasTrustedMark())
        val other = marked("solana|" + "a".repeat(32))
        assertFalse(other.hasTrustedMark())
        assertEquals(0.0, other.getPnlPct(), 0.0)
        assertFalse(marked("base|$mint").hasTrustedMark())
        assertFalse(marked("").hasTrustedMark())
        val evm = "0x" + "1".repeat(40)
        assertTrue(position(canonicalKey = "base|$evm", markKey = "base|$evm", entry = 1.0, current = 2.0).hasTrustedMark())
        assertFalse(position(canonicalKey = "base|$evm", markKey = "arbitrum|$evm", entry = 1.0, current = 2.0).hasTrustedMark())
    }

    @Test
    fun `stale exact identity mark is economically neutral`() {
        val stale = position(
            canonicalKey = "solana:asset-a",
            markKey = "solana:asset-a",
            entry = 1.0,
            current = 2.0,
            markAt = System.currentTimeMillis() - 11L * 60L * 1000L,
        )
        assertFalse(stale.hasTrustedMark())
        assertEquals(0.0, stale.getPnlPct(), 0.0)
    }

    @Test
    fun `monitor and UI are bound to exact position identity`() {
        val trader = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val ui = File("src/main/kotlin/com/lifecyclebot/ui/CryptoAltActivity.kt").readText()
        val registry = File("src/main/kotlin/com/lifecyclebot/perps/DynamicAltTokenRegistry.kt").readText()
        assertTrue(trader.contains("CRYPTO_DYN_MARK_IDENTITY_REJECTED_6654"))
        assertTrue(trader.contains("markAssetKey = validatedMarkKey"))
        assertTrue(trader.contains("sameAsset8866(canonicalAssetKey, markAssetKey)"))
        assertTrue(trader.contains("sameAsset8866(resolved.canonicalIdentity6544, positionKey)"))
        assertTrue(trader.contains("sameAsset8866(heldMark7251.canonicalIdentity, positionKey)"))
        assertTrue(trader.contains("sameAsset8866(held.canonicalIdentity, key)"))
        assertFalse(trader.contains("heldMark7251.canonicalIdentity.equals(positionKey, true)"))
        assertFalse(trader.contains("resolved.tokenAddress.equals(positionKey, true)"))
        assertFalse(trader.contains("held.canonicalIdentity.equals(key, true)"))
        assertTrue(trader.contains("val updated = CryptoCloseOutcome9320.update(positions, id,"))
        assertTrue(trader.contains("it.canonicalAssetKey == position.canonicalAssetKey"))
        assertTrue(trader.contains("publishSecondary = { if (it.isSpot) spotPositions[id] = it else leveragePositions[id] = it }"))
        assertTrue(registry.contains("forceRefresh: Boolean = false"))
        assertTrue(ui.contains("val curStr   = fmtPrice(pos.currentPrice)"))
        assertFalse(ui.contains("tv(pos.market.symbol"))
    }
}
