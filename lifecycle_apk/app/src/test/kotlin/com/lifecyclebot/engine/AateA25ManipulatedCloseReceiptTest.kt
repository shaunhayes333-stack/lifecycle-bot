package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Cpa
import com.lifecyclebot.v3.scoring.ManipulatedCloseReceiptA25 as Receipt
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class AateA25ManipulatedCloseReceiptTest {
    private val settled = Cpa.Position("live:1", "live", "mint", "coin", "MANIPULATED", "run",
        100L, .05, BigInteger.ZERO, BigInteger.TEN, .05, .04, .09, .001, 6,
        lifecycle = Cpa.Lifecycle.CLOSED, lastMutationMs = 120L, quarantineReason = "")

    @Test fun exactTerminalCallbackDoesNotBorrowOrLoseSameMintReceipt() {
        val other = settled.copy(positionId = "live:2", lane = "BLUECHIP", lastMutationMs = 125L)
        assertNull(Receipt.select("mint", false, 105, other.positionId) { other })
        val history = listOf(settled, other).associateBy { it.positionId }
        assertSame(settled, Receipt.select("mint", false, 105, settled.positionId, history::get))
        assertNull(Receipt.select("mint", false, 105, null, history::get))
        assertNull(Receipt.select("mint", false, 105, "wrong") { settled })
    }

    @Test fun confirmedTerminalControlsRejectPendingWrongModeMintAssetOrGeneration() {
        val paper = settled.copy(positionId = "paper:1", mode = "paper")
        assertSame(paper, Receipt.select("mint", true, 105, paper.positionId) { paper })
        assertNull(Receipt.select("mint", false, 105, paper.positionId) { paper })
        assertNull(Receipt.select("other", false, 105, settled.positionId) { settled })
        assertNull(Receipt.select("mint", false, 95, settled.positionId) { settled })
        assertNull(Receipt.select("mint", false, 125, settled.positionId) { settled })
        assertNull(Receipt.select("mint", false, 105, settled.positionId) { settled.copy(assetClass = AssetClass.CRYPTO_ALT) })
        val pending = settled.copy(lifecycle = Cpa.Lifecycle.PARTIALLY_CLOSED, remainingQtyRaw = BigInteger.ONE)
        assertNull(Receipt.select("mint", false, 105, pending.positionId) { pending })
    }
}
