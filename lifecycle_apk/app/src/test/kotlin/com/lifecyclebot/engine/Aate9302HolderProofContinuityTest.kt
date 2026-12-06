package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379
import org.junit.Assert.*
import org.junit.Test

class Aate9302HolderProofContinuityTest {
    @Suppress("UNCHECKED_CAST")
    private fun cache(): MutableMap<String, OnChainHolderConcentration7379.Observation8522> {
        val field = OnChainHolderConcentration7379::class.java.getDeclaredField("cache")
        field.isAccessible = true
        return field.get(null) as MutableMap<String, OnChainHolderConcentration7379.Observation8522>
    }

    @Test fun earlyAndFinalHolderDoorsUseTheSameCompleteChainObservation() {
        val mint = "HolderProof9302AbC"
        val cache = cache()
        val old = cache[mint]
        try {
            cache[mint] = OnChainHolderConcentration7379.Observation8522(45.0, System.currentTimeMillis(), 4.0)
            assertEquals(4.0, PreTradeHardGate.singleHolderPct9019(mint), 0.0)
            assertNull("known single-wallet proof allows the existing dispersed 35-50% band", PreTradeHardGate.holderBlockFor9020(45.0, mint))
            assertNull(PreTradeHardGate.holderBlock9019(45.0, PreTradeHardGate.singleHolderPct9019(mint)))
            cache[mint] = OnChainHolderConcentration7379.Observation8522(45.0, System.currentTimeMillis(), 5.0)
            assertEquals("TOP_HOLDER_CONCENTRATION", PreTradeHardGate.holderBlockFor9020(45.0, mint))
        } finally { if (old == null) cache.remove(mint) else cache[mint] = old }
    }

    @Test fun staleOrDifferentMintProofDoesNotLowerTheUnknownSingleThreshold() {
        val mint = "HolderProof9302Case"
        val cache = cache()
        val old = cache[mint]
        try {
            cache[mint] = OnChainHolderConcentration7379.Observation8522(45.0, System.currentTimeMillis() - 600_001L, 4.0)
            assertEquals("TOP_HOLDER_CONCENTRATION", PreTradeHardGate.holderBlockFor9020(45.0, mint))
            cache[mint] = OnChainHolderConcentration7379.Observation8522(45.0, System.currentTimeMillis(), 4.0)
            assertEquals("TOP_HOLDER_CONCENTRATION", PreTradeHardGate.holderBlockFor9020(45.0, mint.lowercase()))
            assertNull(PreTradeHardGate.holderBlockFor9020(34.9, mint.lowercase()))
        } finally { if (old == null) cache.remove(mint) else cache[mint] = old }
    }
}
