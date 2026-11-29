package com.lifecyclebot.engine

import com.lifecyclebot.network.GradTicks8018
import com.lifecyclebot.network.PoolVirtualQuote8952
import io.github.novacrypto.base58.Base58
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9109 — a held PumpSwap coin is priced on its pool's effective quote (vault + virtual quote reserves), and a pool
 * quoted in another asset is followed in that asset's units at its SOL rate.
 */
class Aate9109HeldPoolEffectiveQuoteTest {
    private val COIN = Base58.base58Encode(ByteArray(32) { (it * 5 + 3).toByte() })
    private val TSLAX = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
    private val POOL = "PoolAcct9109aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun fresh() { PoolVirtualQuote8952.resetForTest8952() }
    @After fun back() { PoolVirtualQuote8952.resetForTest8952() }

    @Test fun theHeldPriceIsTheEffectiveQuotes() {
        // 100 SOL in the vault, 200M coins (6 decimals): the vault ratio says 5e-7 SOL per coin
        assertEquals(5e-7, GradTicks8018.price8018(200_000_000_000_000.0, 100_000_000_000.0, 6), 1e-18)
        // the pool carries -20 SOL of virtual quote: it quotes 80 / 200M = 4e-7, 20 % under the vault ratio
        PoolVirtualQuote8952.note8952(POOL, -20_000_000_000.0, 1L)
        val effective = PoolVirtualQuote8952.effectiveUnits9105(POOL, 100.0, 9)!!
        assertEquals(80.0, effective, 1e-9)
        assertEquals(4e-7, GradTicks8018.effectivePrice9109(200_000_000_000_000.0, 6, effective, 1.0), 1e-18)
        // a TSLAx-quoted pool: 250 TSLAx at 1.6 SOL each against 800M coins
        assertEquals(400.0 / 800_000_000.0, GradTicks8018.effectivePrice9109(800_000_000_000_000.0, 6, 250.0, 1.6), 1e-18)
        assertTrue(GradTicks8018.effectivePrice9109(1.0, 6, 1.0, Double.NaN).isNaN())
    }

    @Test fun aPoolQuotedInAnotherAssetIsFollowed() {
        val data = ByteArray(300)
        Base58.base58Decode(COIN).copyInto(data, 43); Base58.base58Decode(TSLAX).copyInto(data, 75)
        val bv = Base58.base58Encode(ByteArray(32) { (it * 7 + 1).toByte() }); val qv = Base58.base58Encode(ByteArray(32) { (it * 11 + 2).toByte() })
        Base58.base58Decode(bv).copyInto(data, 139); Base58.base58Decode(qv).copyInto(data, 171)
        assertNull("the wSOL reader refuses it", GradTicks8018.vaults8018(data, COIN))
        assertEquals(Triple(bv, qv, TSLAX), GradTicks8018.vaultsAny9109(data, COIN))
        assertNull("another coin's pool", GradTicks8018.vaultsAny9109(data, TSLAX))
    }

    @Test fun wired() {
        val g = src("network/GradTicks8018.kt")
        assertTrue(g.contains("p.owner == PUMP_AMM -> listOf(p.baseVault, p.quoteVault, p.pool)"))
        assertTrue(g.contains("OnChainDepth8038.pumpVirtualQuote8986(bytes8418)?.let {"))
        assertTrue(g.contains("val effective = PoolVirtualQuote8952.effectiveUnits9105(pool.pool, units, pool.quoteDecimals9109) ?: return"))
        assertTrue(g.contains("PumpSwapTape8307.canonicalPair9105(mint)?.first"))
    }
}
