package com.lifecyclebot.engine

import com.lifecyclebot.network.PumpLocalTx9117
import com.lifecyclebot.network.PumpRoute9118
import io.github.novacrypto.base58.Base58
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/**
 * V5.0.9574 R159 — a migrated pump coin's local route is one chain read: the pool's two vaults (its associated token
 * accounts) are asked in the same read as the curve, mint and pool, and used only when the pool account names exactly
 * those keys. A coin already known to be on its pool skips the build's second read of its curve and mint.
 * 23:49 report (build 9514): TWO and TWENIGHT spent BUY_QUOTE_TRY -> BUY_TX_BUILT 2.3 s over three reads in a row.
 */
class Aate9574OneReadRouteTest {
    private val r = PumpRoute9118
    private val wsol = PumpLocalTx9117.WSOL_9117
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun k(seed: Int) = Base58.base58Encode(ByteArray(32) { (it * 11 + seed).toByte() })
    private val mint = k(5)
    private val poolKey = k(9)
    private fun pool(base: String, quote: String) =
        PumpRoute9118.Pool9118(mint, wsol, base, quote, false, false, BigInteger.ZERO, 0L)
    private fun acct(tag: String) = JSONObject().put("owner", tag)

    @Test fun the_three_candidates_are_the_pools_own_token_accounts() {
        val keys = r.poolVaultKeys9574(poolKey, mint, wsol)
        assertEquals(listOf(
            PumpLocalTx9117.ata9117(poolKey, mint, PumpLocalTx9117.TOKEN_PROGRAM_9117),
            PumpLocalTx9117.ata9117(poolKey, mint, PumpLocalTx9117.TOKEN_2022_9117),
            PumpLocalTx9117.ata9117(poolKey, wsol, PumpLocalTx9117.TOKEN_PROGRAM_9117)), keys)
        assertEquals(3, keys.toSet().size)
    }

    @Test fun vaults_named_by_the_pool_come_from_the_same_read() {
        val keys = r.poolVaultKeys9574(poolKey, mint, wsol)
        val read = listOf(acct("base-legacy"), acct("base-2022"), acct("quote"))
        val legacy = r.poolVaultsInRead9574(pool(keys[0], keys[2]), keys, read)!!
        assertSame(read[0], legacy[0]); assertSame(read[2], legacy[1])
        val t22 = r.poolVaultsInRead9574(pool(keys[1], keys[2]), keys, read)!!
        assertSame(read[1], t22[0]); assertSame(read[2], t22[1])
    }

    @Test fun any_other_vault_or_a_missing_answer_reads_the_vaults_again() {
        val keys = r.poolVaultKeys9574(poolKey, mint, wsol)
        val read = listOf(acct("a"), acct("b"), acct("q"))
        assertNull(r.poolVaultsInRead9574(pool(k(40), keys[2]), keys, read))      // base vault not an associated account
        assertNull(r.poolVaultsInRead9574(pool(keys[0], k(41)), keys, read))      // quote vault not an associated account
        assertNull(r.poolVaultsInRead9574(pool(keys[0], keys[2]), keys, listOf(null, acct("b"), acct("q"))))   // base not answered
        assertNull(r.poolVaultsInRead9574(pool(keys[1], keys[2]), keys, listOf(acct("a"), acct("b"), null)))   // quote not answered
        assertNull(r.poolVaultsInRead9574(pool(keys[0], keys[2]), keys, read.take(2)))                       // short read
        assertNull(r.poolVaultsInRead9574(pool(keys[0], keys[2]), keys.take(2), read))
    }

    @Test fun wired_into_the_route_read_and_the_buy_build() {
        val route = src("network/PumpRoute9118.kt")
        assertTrue(route.contains("solPool) + vaultKeys9574)"))
        assertTrue(route.contains("poolVaultsInRead9574(pool, vaultKeys9574, first.drop(5))"))
        assertTrue(route.contains("?: accounts(wallet, listOf(pool.baseVault, pool.quoteVault))"))   // the old read stays the fallback
        val exec = src("engine/Executor.kt")
        assertTrue(exec.contains("if (!localPumpPool9118(ts.mint)) {"))
        assertTrue(exec.contains("} else com.lifecyclebot.network.PumpLocalProof9117.inc9117(\"poolNoCurveRead9574\")"))
        assertTrue(src("engine/TradePath9074.kt").contains("PumpRoute9118.line9574()"))
    }
}
