package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9510WhaleFlowTest {
    private val now = 1_000_000L
    private fun trade(age: Long, wallet: String, sol: Double = 1.0, buy: Boolean = true) =
        WhaleDetector.LaunchTrade(now - age, wallet, sol, buy)

    @Test fun windowsKeepTheirInclusiveEdgesAndExcludeFutureOrUndatedPrints() {
        val rows = listOf(trade(0, "a"), trade(15_000, "b"), trade(15_001, "c"),
            trade(30_000, "d"), trade(30_001, "e"), trade(60_000, "f"),
            trade(60_001, "g"), trade(-1, "h"), WhaleDetector.LaunchTrade(0, "i", 1.0, true))
        val f = WhaleDetector.launchFlowRows9510(rows, null, now)
        assertEquals(6, f.buyTx60s)
        assertEquals(2, f.buyTx15s)
        assertEquals(2, f.buyTxPrev15s)
        assertFalse(f.accelerationRising)
        assertTrue(f.countsObserved9047(now))
        assertTrue(f.countsObserved9047(now + 60_000L))
        assertFalse(f.countsObserved9047(now + 60_001L))
        assertFalse(f.countsObserved9047(now - 1L))
    }

    @Test fun creatorAndWalletlessTradesKeepVolumeButDoNotBecomeCrowdIdentities() {
        val rows = listOf(trade(10_000, "creator", 20.0), trade(9_000, "creator", 3.0, false),
            trade(8_000, "", 2.0), trade(7_000, " \t", 4.0),
            trade(6_000, "alice", 2.0), trade(5_000, "alice", 3.0),
            trade(4_000, "bob", 2.0), trade(3_000, "bob", 1.0, false))
        val f = WhaleDetector.launchFlowRows9510(rows, "creator", now)
        assertEquals(6, f.buyTx60s)
        assertEquals(2, f.sellTx60s)
        assertEquals(33.0, f.buySol60s, 0.0)
        assertEquals(4.0, f.sellSol60s, 0.0)
        assertEquals(2, f.distinctBuyers60s)
        assertEquals(1, f.devBuyTx60s)
        assertEquals(1, f.devSellTx60s)
        assertEquals(1, f.repeatBuyerWallets60s)
        assertEquals(5.0 / 7.0 * 100.0, f.largestBuyerSharePct60s, 0.0)
        assertEquals(100.0, f.top3BuyerSharePct60s, 0.0)
        assertEquals(33.0 / 37.0 * 100.0, f.buySharePct, 0.0)
    }

    @Test fun topThreeUsesWalletTotalsAndNotTheThreeLargestTrades() {
        val rows = listOf(trade(10_000, "a", 2.0), trade(9_000, "b", 3.0),
            trade(8_000, "c", 2.0), trade(7_000, "d", 1.0), trade(6_000, "a", 2.0))
        val f = WhaleDetector.launchFlowRows9510(rows, null, now)
        assertEquals(4, f.distinctBuyers60s)
        assertEquals(40.0, f.largestBuyerSharePct60s, 0.0)
        assertEquals(90.0, f.top3BuyerSharePct60s, 0.0)
        assertEquals(1, f.repeatBuyerWallets60s)
        assertTrue(f.accelerationRising)
    }

    @Test fun emptyAndSellsOnlyAreDifferentObservedStates() {
        val empty = WhaleDetector.launchFlowRows9510(emptyList(), null, now)
        assertEquals(50.0, empty.buySharePct, 0.0)
        assertFalse(empty.countsObserved9047(now))
        val sold = WhaleDetector.launchFlowRows9510(listOf(trade(1, "seller", 2.0, false)), null, now)
        assertEquals(0, sold.buyTx60s)
        assertEquals(1, sold.sellTx60s)
        assertEquals(0.0, sold.buySharePct, 0.0)
        assertEquals(0, sold.distinctBuyers60s)
        assertTrue(sold.countsObserved9047(now))
    }

    @Test fun publicReadsSeeNewPrintsCreatorChangesAndWindowExpiryImmediately() {
        val mint = "aate9510-fresh-flow"
        WhaleDetector.clearToken(mint)
        try {
            WhaleDetector.recordLaunchOnly8190(mint, "a", 1.0, true, now - 10_000L)
            val first = WhaleDetector.launchFlow7401(mint, "other", now)
            assertEquals(1, first.distinctBuyers60s)
            WhaleDetector.recordLaunchOnly8190(mint, "b", 3.0, true, now - 1L)
            val second = WhaleDetector.launchFlow7401(mint, "other", now)
            assertEquals(2, second.distinctBuyers60s)
            assertEquals(75.0, second.largestBuyerSharePct60s, 0.0)
            val repairedCreator = WhaleDetector.launchFlow7401(mint, "b", now)
            assertEquals(1, repairedCreator.distinctBuyers60s)
            assertEquals(1, repairedCreator.devBuyTx60s)
            assertEquals(100.0, repairedCreator.largestBuyerSharePct60s, 0.0)
            assertEquals(1, WhaleDetector.launchFlow7401(mint, "other", now + 50_001L).buyTx60s)
            assertEquals(0, WhaleDetector.launchFlow7401(mint, "other", now + 60_000L).buyTx60s)
            assertEquals(1, first.distinctBuyers60s) // earlier immutable result is unchanged
        } finally { WhaleDetector.clearToken(mint) }
    }

    @Test fun publicTapeRetainsTheSameNewest512Prints() {
        val mint = "aate9510-flow-cap"
        WhaleDetector.clearToken(mint)
        try {
            repeat(520) { WhaleDetector.recordLaunchOnly8190(mint, "w$it", 1.0, true, now - 520 + it) }
            val f = WhaleDetector.launchFlow7401(mint, "creator", now)
            assertEquals(512, f.buyTx60s)
            assertEquals(512, f.distinctBuyers60s)
            assertEquals(512.0, f.buySol60s, 0.0)
            assertEquals(0, f.repeatBuyerWallets60s)
        } finally { WhaleDetector.clearToken(mint) }
    }
}
