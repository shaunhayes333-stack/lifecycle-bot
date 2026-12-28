package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PaperPartialQuoteLot9863
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger

class Aate9863PaperPartialQuoteLotTest {
    @Test fun prorataSliceUsesRawRoundingAndExactBasis() {
        val p = listOf("1001", "3", "959404073848")
        for (q in p) {
            val raw = BigInteger(q)
            val slice = requireNotNull(PaperPartialQuoteLot9863.slice(raw, 6, 0.107333, 0.25))
            val expected = raw.toBigDecimal().multiply(java.math.BigDecimal("0.25"))
                .setScale(0, java.math.RoundingMode.HALF_UP).toBigInteger().coerceAtLeast(BigInteger.ONE)
            assertEquals(expected, slice.raw)
            assertEquals(0.107333 * expected.toDouble() / raw.toDouble(), slice.basisSol, 1e-12)
        }
        assertNull(PaperPartialQuoteLot9863.slice(BigInteger.ONE, 6, 0.1, 0.0))
        assertNull(PaperPartialQuoteLot9863.slice(BigInteger.ONE, 6, 0.1, Double.NaN))
        assertNull(PaperPartialQuoteLot9863.slice(BigInteger.ZERO, 6, 0.1, 0.5))
    }
    @Test fun changedSolUsdCannotFabricateProfitOrRefuseRealSlice() {
        val slice = requireNotNull(PaperPartialQuoteLot9863.slice(BigInteger("100000000"), 6, 1.0, 0.25))
        assertEquals(0.25, slice.basisSol, 1e-12)
        // Entry: 100 tokens at $1 with SOL=$100. Exit price doubled, but SOL doubled too.
        assertEquals(0.25, requireNotNull(PaperPartialQuoteLot9863.modelProceeds(slice, 2.0, 200.0)), 1e-12)
        // Actual profit and catastrophic market move still price as witnessed.
        assertEquals(1.0, requireNotNull(PaperPartialQuoteLot9863.modelProceeds(slice, 4.0, 100.0)), 1e-12)
        assertEquals(0.025, requireNotNull(PaperPartialQuoteLot9863.modelProceeds(slice, 0.1, 100.0)), 1e-12)
        assertNull(PaperPartialQuoteLot9863.modelProceeds(slice, 4.0, 0.0))
    }
    @Test fun exactQuoteRequestAndCommitAreBoundToTheSameCanonicalRemainder() {
        val executor = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val bridge = File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperPartialOperation6510.kt").readText()
        assertTrue(executor.contains("""positionId = pos.positionId, mint = ts.mint, expectedMode = "paper" """.trim()))
        assertTrue(executor.contains("ts.mint, slice.raw, lot.quantityScale, solUsd"))
        assertTrue(executor.contains("it.outAmountRaw / 1e9"))
        assertTrue(executor.contains("expectedPreRaw9863 = pricing9863.preRaw"))
        val guard = bridge.indexOf("pre.remainingQtyRaw != expectedPreRaw9863")
        assertTrue(guard >= 0 && guard < bridge.indexOf("tierStates6613.putIfAbsent"))
        assertTrue(bridge.contains("pre.remainingQtyRaw,"))
    }
}
