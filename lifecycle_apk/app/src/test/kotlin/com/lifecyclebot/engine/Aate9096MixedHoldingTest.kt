package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.TxMetaSellFinalizer
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9096MixedHoldingTest {
    private fun settle(post: Long?, poll: Long?, proceeds: Long = 1) = TxMetaSellFinalizer.finalize(
        mint = "shared-mint", signature = "bot-sell", previousRawQty = BigInteger.valueOf(400_000),
        preTokenBalanceRaw = BigInteger.valueOf(1_250_000), postTokenBalanceRaw = post?.let(BigInteger::valueOf),
        walletPollRaw = poll?.let(BigInteger::valueOf), solReceivedLamports = proceeds, txSlot = 30
    )

    @Test fun fullBotSaleLeavesAllManualTokens() {
        val r = settle(850_000, 850_000)
        assertEquals(TxMetaSellFinalizer.FinalState.CLEARED, r.finalState)
        assertEquals(BigInteger.ZERO, r.remainingRaw)
        assertEquals(BigInteger.valueOf(400_000), r.actualConsumedRaw)
    }

    @Test fun partialBotSaleRetainsOnlyUnsoldBotTokens() {
        val r = settle(1_100_000, 1_100_000)
        assertEquals(TxMetaSellFinalizer.FinalState.PARTIAL_SELL, r.finalState)
        assertEquals(BigInteger.valueOf(250_000), r.remainingRaw)
    }

    @Test fun aProvenSmallRemainderStaysOnTheBotLot() {
        val r = settle(850_500, 850_500)
        assertEquals(TxMetaSellFinalizer.FinalState.PARTIAL_SELL, r.finalState)
        assertEquals(BigInteger.valueOf(500), r.remainingRaw)
    }

    @Test fun missingMismatchedAndOversizedReceiptsDoNotSettle() {
        for (r in listOf(settle(null, 850_000), settle(850_000, null), settle(850_000, 900_000),
            settle(850_000, 850_000, 0), settle(800_000, 800_000)))
            assertEquals(TxMetaSellFinalizer.FinalState.INDETERMINATE, r.finalState)
    }
}
