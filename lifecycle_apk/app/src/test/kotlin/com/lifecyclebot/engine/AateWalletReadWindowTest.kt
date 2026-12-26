package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveRiskPolicy7807
import org.junit.Assert.*
import org.junit.Test

class AateWalletReadWindowTest {
    private val reads = WalletReadWindow()
    private val account = Any()
    private var status = Double.NaN
    private fun accept(request: WalletReadWindow.Read, sol: Double?, connected: Any? = account, atMs: Long = 1_000L) =
        reads.publish(request, connected, sol, atMs) { status = it.sol }

    @Test fun aNewBuyDoesNotLetThePreSpendPollLandBesideTwoOpenPrincipals() {
        // A second fill while the pre-spend wallet observation is still in flight.
        assertTrue(accept(reads.begin(account), 0.2654))
        val slow = reads.begin(account)
        reads.invalidate()
        assertNull(reads.cached(account, 1_100L))
        assertFalse(accept(slow, 0.2654))
        assertNull(reads.cached(account, 1_101L))
        assertTrue(accept(reads.begin(account), 0.211, atMs = 1_200L))
        assertEquals(0.211, status, 0.0)
        assertEquals(0.3191, LiveRiskPolicy7807.reportEquity(status, 0.1089, -0.0008), 1e-10)
    }

    @Test fun aLateBuyOrPartialPollCannotOverwriteTheFinalSale() {
        reads.invalidate()
        val buy = reads.begin(account)
        reads.invalidate()
        val partial = reads.begin(account)
        reads.invalidate()
        val sale = reads.begin(account)
        assertTrue(accept(sale, 0.3381))
        assertFalse(accept(partial, 0.2859))
        assertFalse(accept(buy, 0.2654))
        assertEquals(0.3381, status, 0.0)
        assertEquals(status, LiveRiskPolicy7807.reportEquity(status, 0.0, 0.0), 0.0)
        assertTrue(LiveRiskPolicy7807.reportEquity(null, 0.0, 0.0).isNaN())
        assertTrue(LiveRiskPolicy7807.reportEquity(0.2859, 0.0, null).isNaN())
    }

    @Test fun refreshOrderAccountSwitchAndExpiryProtectTheCurrentWallet() {
        val slow = reads.begin(account)
        val newer = reads.begin(account)
        assertTrue(accept(newer, 0.3))
        assertFalse(accept(slow, 0.7))
        assertEquals(0.3, reads.cached(account, 25_999L)!!.sol, 0.0)
        assertNull(reads.cached(account, 26_000L))
        assertNull(reads.cached(account, 999L))
        assertNull(reads.cached(Any(), 1_000L))
        assertNull(reads.cached(null, 1_000L))
        assertFalse(accept(reads.begin(account), 0.7, Any()))
        assertFalse(accept(reads.begin(account), 0.7, null))
        assertEquals(0.3, status, 0.0)
    }

    @Test fun unavailableReadsCannotPublishAndAnObservedZeroIsValid() {
        assertTrue(accept(reads.begin(account), 0.3))
        reads.invalidate()
        for (v in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, -0.1)) {
            assertFalse(accept(reads.begin(account), v))
            assertEquals(0.3, status, 0.0)
            assertNull(reads.cached(account, 1_001L))
        }
        assertTrue(accept(reads.begin(account), 0.0))
        assertEquals(0.0, status, 0.0)
    }

    @Test fun pendingCashIsAccountScopedAndOnlyAFreshReadCanReleaseIt() {
        assertFalse(reads.pending(account))
        val poll = reads.begin(account)
        val first = reads.afterFill(account)
        val waiting = reads.revision
        val second = reads.afterFill(account)
        assertTrue(reads.revision > waiting)
        val latest = reads.revision
        assertTrue(reads.pending(account))
        assertFalse(reads.pending(Any()))
        assertFalse(accept(poll, 0.3))
        assertFalse(accept(first, 0.25))
        assertFalse(accept(second, null))
        reads.invalidate() // a forced poll must not erase the unresolved fill
        assertTrue(reads.pending(account))
        assertEquals(latest, reads.revision)
        assertTrue(accept(reads.begin(account), 0.2))
        assertTrue(reads.revision > latest)
        assertFalse(reads.pending(account))
        val old = reads.afterFill(account)
        reads.accountChanged()
        assertFalse(reads.pending(account))
        assertFalse(accept(old, 0.1))
    }

    @Test fun onlyProvenLiveJournalLegsInvalidateCash() {
        for (side in listOf("BUY", "PARTIAL_SELL", "SELL")) {
            assertTrue(WalletReadWindow.settled("live", side, "LIVE_FINALIZED", false))
            assertFalse(WalletReadWindow.settled("paper", side, "PAPER_SIMULATED", false))
            assertFalse(WalletReadWindow.settled("live", side, "LIVE_BROADCAST", false))
            assertFalse(WalletReadWindow.settled("live", side, "LIVE_SIG_CONFIRMED", false))
            assertFalse(WalletReadWindow.settled("live", side, "LIVE_FINALIZED", true))
        }
        assertFalse(WalletReadWindow.settled("live", "TRANSFER", "LIVE_FINALIZED", false))
    }
}
