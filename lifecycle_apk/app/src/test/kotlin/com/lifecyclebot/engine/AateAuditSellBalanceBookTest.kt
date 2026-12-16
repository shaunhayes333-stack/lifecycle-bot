package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AateAuditSellBalanceBookTest {
    @Test fun anInvalidatedObservationRequiresFreshAccountEvidence() {
        val mint = "audit-observed-invalidation"
        val cache = SellBalanceProof8237
        val quantity = mapOf(mint to CanonicalTokenAmount(BigInteger.valueOf(25L), 6))
        cache.invalidate8237(mint)
        assertNull(cache.accounts8237(mint, "owner-A", 1000L) {
            cache.invalidate8237(mint)
            quantity
        })
        val next = mapOf(mint to CanonicalTokenAmount(BigInteger.valueOf(10L), 6))
        assertEquals(next, cache.accounts8237(mint, "owner-A", 1001L) { next })
        assertEquals(next, cache.accounts8237(mint, "owner-A", 1002L) { error("Fresh evidence should be reusable") })
        cache.invalidate8237(mint)
    }

    @Test fun expirationStillTriggersANewReadAndAnUnavailableReadIsUnknown() {
        val mint = "audit-observed-expiration"
        val cache = SellBalanceProof8237
        val quantity = mapOf(mint to CanonicalTokenAmount(BigInteger.ONE, 6))
        cache.invalidate8237(mint)
        assertEquals(quantity, cache.accounts8237(mint, "owner-A", 1000L) { quantity })
        assertNull(cache.accounts8237(mint, "owner-A", 5001L) { null })
        cache.invalidate8237(mint)
    }

    @Test fun aSecondWalletCannotBorrowAnExactMintProofFromTheFirst() {
        val mint = "audit-same-mint-different-wallet"
        val cache = SellBalanceProof8237
        val a = mapOf(mint to CanonicalTokenAmount(BigInteger.valueOf(25L), 6))
        val b = mapOf(mint to CanonicalTokenAmount(BigInteger.valueOf(10L), 6))
        cache.invalidate8237(mint)
        assertEquals(a, cache.accounts8237(mint, "owner-A", 1000L) { a })
        assertNull(cache.accounts8237(mint, "owner-B", 1001L) { null })
        assertEquals(a, cache.accounts8237(mint, "owner-A", 1002L) { error("same owner proof should be reused") })
        assertEquals(b, cache.accounts8237(mint, "owner-B", 1003L) { b })
        assertEquals(b, cache.accounts8237(mint, "owner-B", 1004L) { error("same owner proof should be reused") })
        assertNull(cache.accounts8237(mint, "", 1005L) { error("unknown owner is not evidence") })
        cache.invalidate8237(mint)
        assertNull(cache.accounts8237(mint, "owner-B", 1006L) { null })
    }
}
