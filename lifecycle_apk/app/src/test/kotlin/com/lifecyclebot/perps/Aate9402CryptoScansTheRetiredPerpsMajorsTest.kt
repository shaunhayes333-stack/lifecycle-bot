package com.lifecyclebot.perps

import com.lifecyclebot.perps.crypto.CryptoUniverseFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9402 — symbols the retired SOL perps engine "covered" are scanned by the crypto trader; BONK, WIF, FARTCOIN are its majors. */
class Aate9402CryptoScansTheRetiredPerpsMajorsTest {
    @Test fun theOwnersMajorsAreAdmitted() {
        for (s in listOf("BONK", "WIF", "FARTCOIN", "RAY", "JTO", "JUP", "PYTH", "ORCA", "W"))
            assertTrue(s, CryptoUniverseFilter.isAdmittedToCryptoUniverse(s, isSolanaNative = false))
        assertFalse("a launch meme stays the meme trader's", CryptoUniverseFilter.isAdmittedToCryptoUniverse("MEW", isSolanaNative = false))
    }

    @Test fun theWiring() {
        val t = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        assertTrue(t.contains("if (!m.isCrypto || perpsCovers9402(m.symbol) || m.symbol == \"SOL\") return@filter false"))
        assertTrue(t.contains("SOL_PERPS_SYMBOLS.contains(symbol) && (try { PerpsTraderAI.isEnabled() } catch (_: Throwable) { false })"))
        assertTrue(t.contains("!perpsCovers9402(market.symbol) || market.symbol == \"SOL\""))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9402."))
    }
}
