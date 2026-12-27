package com.lifecyclebot.perps

import com.lifecyclebot.perps.crypto.CryptoWrappedAssetMapper
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9771StaticCryptoIdentityTest {
    private val mapper = CryptoWrappedAssetMapper

    @Test fun aBareTickerCannotMakeTheObservedBtcImpostorAStaticBitcoinBuy() {
        val wrong = "C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump"
        assertTrue(mapper.isNativeOnly("BTC"))
        assertNull(mapper.resolveWrappedMint("BTC"))
        assertNull(mapper.resolveWrappedMint(" btc "))
        assertNotEquals(wrong, mapper.resolveWrappedMint("WBTC"))
        assertEquals("3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh", mapper.resolveWrappedMint("WBTC"))
    }

    @Test fun legitimateStaticMintsRetainTheirRouteAndUnverifiedAliasesCannotBorrowIt() {
        assertEquals("KMNo3nJsBXfcpJTVhZcXLW7RmTwTt4GVFE7suUBo9sS", mapper.resolveWrappedMint("kmno"))
        assertEquals("TNSRxcUxoT9xBG3de7PiJyTDYu7kskLqcpddxnEJAS6", mapper.resolveWrappedMint("TNSR"))
        for (symbol in listOf("AAVE", "SHIB", "XMR", "PIXEL", "NO_SUCH_STATIC_ASSET")) {
            assertNull(symbol, mapper.resolveWrappedMint(symbol))
        }
    }

    @Test fun quoteAndOrderCannotChangeStaticAssetsAndDynamicOrdersRemainAddressed() {
        val root = File("src/main/kotlin/com/lifecyclebot/perps")
        val price = root.resolve("PriceAggregator.kt").readText().substringAfter("private fun resolveSolanaMint(")
        assertTrue(price.contains("row.chainId.equals(\"solana\", true) && row.mint == pinned && row.tokenAddress == pinned"))
        assertFalse(root.resolve("crypto/CryptoWrappedAssetMapper.kt").readText().contains("getUniqueExecutableTokenBySymbol6493"))
        val resolver = root.resolve("crypto/CryptoUniverseRouteResolver.kt").readText()
        assertTrue(resolver.indexOf("else if (explicitIdentity6493)") in 0 until
            resolver.indexOf("CryptoWrappedAssetMapper.resolveWrappedMint(sym)"))
        assertTrue(root.resolve("CryptoAltTrader.kt").readText().contains("targetMint6493 = signal.dynMint"))
    }
}
