package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MintSupply8418
import com.lifecyclebot.engine.truth.PoolLock8895
import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigInteger
import java.util.Base64

/** Synthetic account fixtures test custody proof, not the profitability or observed LP state of any live coin. */
class Aate9302PairedPoolLockTest {
    private val mint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"
    private val quote = "9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFin"
    private val other = "So11111111111111111111111111111111111111112"
    private val pool = "HLnpSz9h2S4hiLQ43rnSD9XkcUThA7B8hQMKmDaiTLcC"
    private val lpMint = PoolLock8895.pumpSwapLpMint9302(pool)!!
    private val pumpAmm = "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA"
    private val spl = MintSupply8418.SPL_TOKEN_PROGRAM_8418
    private val token2022 = MintSupply8418.TOKEN_2022_PROGRAM_8418

    private fun key(b: ByteArray, off: Int, value: String) = Base58.base58Decode(value).copyInto(b, off)
    private fun number(b: ByteArray, off: Int, value: Long) {
        val n = BigInteger.valueOf(value)
        for (i in 0 until 8) b[off + i] = n.shiftRight(i * 8).toInt().toByte()
    }
    private fun poolData(total: Long = 1_000L, base: String = mint, counter: String = quote) = ByteArray(300).also {
        for (i in 0 until 8) it[i] = PoolLock8895.DAMM_V2_POOL_DISC_8895[i].toByte()
        key(it, 43, base); key(it, 75, counter); key(it, 107, lpMint); number(it, 203, total)
    }
    private fun lpData(supply: Long = 100L, extended: Boolean = false) = ByteArray(if (extended) 234 else 82).also {
        number(it, 36, supply); it[45] = 1
        if (extended) it[165] = 1 // Token-2022 AccountType::Mint, not AccountType::Account.
    }
    private fun proof(p: ByteArray? = poolData(), lp: ByteArray? = lpData(), requestedMint: String = mint,
                      poolOwner: String = pumpAmm, lpOwner: String = spl, requestedLp: String = lpMint,
                      requestedPool: String = pool) =
        PoolLock8895.pumpSwapBurnedPct9302(requestedMint, requestedPool, requestedLp, poolOwner, p, lpOwner, lp)

    @Test fun pairedPumpCoinsUseTheirOwnSupplyProofInEitherOrder() {
        assertEquals(90.0, proof()!!, 0.0)
        assertEquals(90.0, proof(requestedMint = quote)!!, 0.0)
        assertEquals(90.0, proof(p = poolData(base = quote, counter = mint))!!, 0.0)
        assertEquals(90.0, proof(p = poolData(counter = other))!!, 0.0) // Existing SOL-pair path.
        assertNull(proof(requestedMint = other))
        assertNull(proof(p = poolData(counter = mint)))
        assertNull(proof(p = poolData(counter = "11111111111111111111111111111111")))
    }

    @Test fun publicPumpDocumentationLpMintDerivationMatches() {
        // PUMP_SWAP_README.md's published Pool example; this checks the real PDA relationship independently of fixtures.
        assertEquals("6dpnPD6UWDw5hbJEuPQwnCCMba1JYwHANKuL6GQ6otAH",
            PoolLock8895.pumpSwapLpMint9302("GseMAnNDvntR5uFePZ51yZBXzNSn7GdFPkfHwfr6d77J"))
        assertNull(PoolLock8895.pumpSwapLpMint9302("not-a-pool"))
    }

    @Test fun programAndLpIdentityCannotBeBorrowedFromAnotherAccount() {
        assertNull(proof(poolOwner = spl))
        assertNull(proof(lpOwner = pumpAmm))
        assertNull(proof(requestedLp = other))
        assertNull(proof(requestedPool = other))
        assertNull(proof(p = poolData().also { key(it, 107, other) }))
        assertNull(proof(p = poolData().also { it[0] = 0 }))
        assertNull(proof(p = poolData().copyOf(210)))
        assertNull(proof(p = null))
        assertNull(proof(lp = null))
    }

    @Test fun zeroSupplyOnlyProvesBurnAfterInitializedMintValidation() {
        assertEquals(100.0, proof(lp = lpData(0))!!, 0.0)
        assertEquals(100.0, proof(lp = lpData(0, extended = true), lpOwner = token2022)!!, 0.0)
        assertNull(proof(lp = ByteArray(82)))
        assertNull(proof(lp = lpData(0).also { it[45] = 2 }))
        assertNull(proof(lp = lpData().copyOf(81)))
        assertNull(proof(lp = lpData().copyOf(165)))
        assertNull(proof(lp = lpData(0, extended = true).also { it[165] = 2 }, lpOwner = token2022))
        assertNull(proof(lp = lpData(0, extended = true).also { it[165] = 0 }, lpOwner = token2022))
        assertNull(proof(lp = lpData().also { it[0] = 2 }))
        assertNull(proof(lp = lpData().also { it[47] = 1 }))
        assertNotNull(proof(lp = lpData(extended = true), lpOwner = token2022))
    }

    @Test fun anUnburnedOrMalformedSupplyDoesNotBecomeASeventyPercentLock() {
        assertEquals(0.0, proof(lp = lpData(1_000))!!, 0.0)
        assertNull(proof(p = poolData(total = 0), lp = lpData(0)))
        assertNull(proof(lp = lpData(1_001)))
        assertNull(PoolLock8895.cpmmLockedPct8925(BigInteger.TEN, BigInteger.valueOf(-1), BigInteger.ZERO))
        val pct = proof(lp = lpData(301))!!
        assertEquals(69.9, pct, 0.0)
        assertFalse(PoolLock8895.proves8895(PoolLock8895.Lock8895(mint, pool, "PUMPSWAP", pct, 1_000, "fixture"), mint, pool, 1_000))
        assertEquals(70.0, proof(lp = lpData(300))!!, 0.0)
    }

    @Test fun withdrawalUsesBothUpdatedSuppliesRatherThanMixingObservations() {
        // From 1000 circulating LP, a withdrawal burns 900 AND reduces Pool.lp_supply by 900. It locks nothing.
        fun account(owner: String, bytes: ByteArray) = JSONObject().put("owner", owner)
            .put("data", JSONArray().put(Base64.getEncoder().encodeToString(bytes)).put("base64"))
        val values = JSONArray().put(account(pumpAmm, poolData(total = 100))).put(account(spl, lpData(100)))
        val result = JSONObject().put("context", JSONObject().put("slot", 123L)).put("value", values)
        val lock = PoolLock8895.pumpSwapLockFromResult9302(mint, pool, lpMint, result, 1_000)!!
        assertEquals(0.0, lock.lockedPct, 0.0)
        assertEquals(mint, lock.mint)
        assertEquals(pool, lock.pool)
        assertEquals("burned/lp_supply slot=123 lpMint=$lpMint lpSupply=100 mintSupply=100", lock.detail)
        assertNull(PoolLock8895.pumpSwapLockFromResult9302(mint, pool, lpMint, JSONObject().put("value", values), 1_000))
        result.put("value", JSONArray().put(values.getJSONObject(0)))
        assertNull(PoolLock8895.pumpSwapLockFromResult9302(mint, pool, lpMint, result, 1_000))
        result.put("value", JSONArray().put(values.getJSONObject(1)).put(values.getJSONObject(0)))
        assertNull(PoolLock8895.pumpSwapLockFromResult9302(mint, pool, lpMint, result, 1_000))
    }
}
