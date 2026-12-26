package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigInteger

class AatePreBuySnapshotTest {
    private val cache = WalletAccountCache
    private val at = System.currentTimeMillis() - 100L
    private val positive = CanonicalTokenAmount(BigInteger.valueOf(100_000L), 3)
    @Before @After fun clear() = cache.bustNow()

    private fun publish(tokens: Map<String, CanonicalTokenAmount> = emptyMap(), complete: Boolean = true,
                        excluded: Set<String>? = emptySet()) =
        cache.publish(tokens, at, complete, "owner", cache.readGeneration(), excluded)!!.tokens

    @Test fun anActualCompleteEmptyResponseAndItsCacheHitProveZero() {
        val tokens = publish()
        assertEquals(0.0, cache.observedTokenQuantity("owner", "new", tokens, at), 0.0)
        assertSame(tokens, cache.snapshot(owner = "owner"))
        assertEquals(0.0, cache.observedTokenQuantity("owner", "new", tokens, at + 4_999L), 0.0)
        assertTrue(cache.observedTokenQuantity("owner", "new", tokens, at + 5_000L).isNaN())
        assertTrue(cache.observedTokenQuantity("owner", "new", tokens, at - 1L).isNaN())
        assertTrue(cache.observedTokenQuantity("other", "new", tokens, at).isNaN())
    }

    @Test fun identicalContentsDoNotTransferCompletenessAcrossResponses() {
        val first = publish()
        val second = publish()
        assertNotSame(first, second)
        assertTrue(cache.observedTokenQuantity("owner", "new", first, at).isNaN())
        assertTrue(cache.observedTokenQuantity("owner", "new", emptyMap(), at).isNaN())
        assertTrue(cache.observedTokenQuantity("owner", "new", publish(complete = false), at).isNaN())
        assertTrue(cache.observedTokenQuantity("owner", "new", publish(excluded = null), at).isNaN())
        val tokens = publish(mapOf("other" to positive))
        assertTrue(cache.observedTokenQuantity("owner", "new", tokens.toMap(), at).isNaN())
        assertEquals(0.0, cache.observedTokenQuantity("owner", "new", tokens, at), 0.0)
        cache.bustNow()
        assertTrue(cache.observedTokenQuantity("owner", "new", tokens, at).isNaN())
    }

    @Test fun aPartialPositiveIsStillUsefulButAnOmissionCannotClaimTheWholeHolding() {
        val partial = publish(mapOf("held" to positive), complete = false)
        assertEquals(10.0, 110.0 - cache.observedTokenQuantity("owner", "held", partial, at), 0.0)
        assertFalse(110.0 - cache.observedTokenQuantity("owner", "missing", partial, at) > 0.0)
        val excluded = publish(excluded = setOf("frozen"))
        assertTrue(cache.observedTokenQuantity("owner", "frozen", excluded, at).isNaN())
        assertEquals(0.0, cache.observedTokenQuantity("owner", "new", excluded, at), 0.0)
    }
}
