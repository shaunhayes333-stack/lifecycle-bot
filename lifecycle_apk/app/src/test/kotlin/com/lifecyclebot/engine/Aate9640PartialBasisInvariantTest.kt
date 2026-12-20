package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/** 9639 device receipt: a partial runner was judged on remaining qty / original cost and could never terminally close. */
class Aate9640PartialBasisInvariantTest {
    private val mint = "6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN"

    @After fun reset() = QuantityInvariantAuthority6500.resetForTest()

    private fun capturedPartial9640(soldCostSol: Double) = CanonicalPositionAuthority6441.Position(
        positionId = "PAPER:$mint:6666:45",
        mode = "paper",
        mint = mint,
        symbol = "TRUMP",
        lane = "QUALITY",
        runId = "DEVICE_9639",
        openedAtMs = 1L,
        entryCostSol = 0.107333334,
        remainingQtyRaw = BigInteger.valueOf(471_870L),
        originalQtyRaw = BigInteger.valueOf(8_359_000L),
        soldCostBasisSol = soldCostSol,
        realizedPnlSol = 0.0,
        realizedProceedsSol = 0.0,
        feesSol = 0.0,
        tokenDecimals = 6,
        quantityScale = 6,
        lifecycle = CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED,
        lastMutationMs = 2L,
        quarantineReason = "",
        entryPriceUsd = 0.7725920839557942,
        entryPriceSource = "ECONOMIC_EVENT_REPLAY_6513_USD_VERIFIED_6541",
        assetClass = AssetClass.SOLANA_TOKEN,
    )

    @Test fun remainingQuantityUsesRemainingBasisAfterPartials() {
        val captured = capturedPartial9640(soldCostSol = 0.10127646364518656)
        val remaining = QuantityInvariantAuthority6500.remainingCostBasis9640(captured)
        assertTrue("capture has positive remaining basis", remaining > 0.006 && remaining < 0.0061)
        val verdict = QuantityInvariantAuthority6500.checkCanonical6635(captured)
        assertTrue("remaining qty / remaining basis is physically plausible: ${verdict.reason}", verdict.ok)
        assertFalse("a valid partial must not poison terminal settlement", QuantityInvariantAuthority6500.isQuarantined(mint))
    }

    @Test fun sameSmallQuantityAgainstWholeUnslicedCostStillFailsClosed() {
        val broken = capturedPartial9640(soldCostSol = 0.0)
        val verdict = QuantityInvariantAuthority6500.checkCanonical6635(broken)
        assertFalse("the physical-band safeguard remains enforced", verdict.ok)
        assertTrue("a genuine unit mismatch still quarantines", QuantityInvariantAuthority6500.isQuarantined(mint))
    }

    @Test fun restartAttributionUsesTheSameRemainingBasisAuthority() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val block = src.substringAfter("V5.0.6538 §LEGACY_MINT_ATTRIBUTION_SWEEP")
            .substringBefore("for (ts in status.tokens.values)")
        assertTrue(block.contains("remainingCostBasis9640(canonical)"))
        assertFalse(block.contains("canonical.entryCostSol.coerceAtLeast(1e-18)"))
        assertTrue("audit output must retain original, sold and remaining basis",
            block.contains("soldCostBasisSol=") && block.contains("remainingCostSol="))
    }
}
