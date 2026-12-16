package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.sell.SellRouteFinality8144.Balance8144
import com.lifecyclebot.engine.sell.SellRouteFinality8144.BalanceVerdict8144
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class OwnerMintVerdictCacheTest {
    private val held = BalanceVerdict8144(Balance8144.HELD, BigInteger.TEN, 6, 2, 0, 0)
    private val absent = BalanceVerdict8144(Balance8144.CONFIRMED_ABSENT, BigInteger.ZERO, 6, 0, 2, 0)

    @Test fun preservesHeldAndAbsentOnlyForTheObservedWalletAndMint() {
        val c = OwnerMintVerdictCache(15_000)
        c.put("a", "mint", held, 100, 500)
        assertNull(c.get("b", "mint", 500))
        assertNull(c.get("a", "other", 500))
        c.put("b", "mint", absent, 200, 600)
        assertEquals(held to 100L, c.get("a", "mint", 600))
        assertEquals(absent to 200L, c.get("b", "mint", 600))
        assertNull(c.get("", "mint", 600))
    }

    @Test fun slowerOlderReadCannotOverwriteNewerObservation() {
        val c = OwnerMintVerdictCache(15_000)
        c.put("a", "mint", absent, 200, 300)
        c.put("a", "mint", held, 100, 400)
        assertEquals(absent to 200L, c.get("a", "mint", 400))
    }

    @Test fun usesReadStartForExpiryAndRejectsFutureReads() {
        val c = OwnerMintVerdictCache(15_000)
        c.put("a", "mint", held, 100, 2_500)
        assertEquals(held to 100L, c.get("a", "mint", 15_100))
        assertNull(c.get("a", "mint", 15_101))
        assertNull(c.get("a", "mint", 99))
        c.put("a", "mint", held, 20000, 10000)
        assertNull(c.get("a", "mint", 20000))
    }
}
