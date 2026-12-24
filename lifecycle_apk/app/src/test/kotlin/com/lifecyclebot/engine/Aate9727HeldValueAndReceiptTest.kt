package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AccountingIntegrity7948
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.CurveReserves7951
import com.lifecyclebot.engine.truth.EconomicEventSchema6464
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigInteger

/** V5.0.9727 — P0-05 (a held coin's sell value, the stop's distance) and P0-06 / P1-12 (every live buy has its receipt). */
class Aate9727HeldValueAndReceiptTest {
    private val solBefore = WalletManager.lastKnownSolPrice
    private val raw = BigInteger.valueOf(1_000_000_000_000L)   // 1,000,000 tokens at 6 decimals

    @Before fun clean() {
        CanonicalPositionAuthority6441.resetForTest(); EconomicEventSchema6464.resetForTest()
        CurveReserves7951.resetForTest7951(); AccountingIntegrity7948.resetForTest7948()
        WalletManager.lastKnownSolPrice = 200.0
    }
    @After fun restore() {
        WalletManager.lastKnownSolPrice = solBefore
        CanonicalPositionAuthority6441.resetForTest(); EconomicEventSchema6464.resetForTest()
        CurveReserves7951.resetForTest7951(); AccountingIntegrity7948.resetForTest7948()
    }

    private fun open(id: String, mint: String, cost: Double = 0.05) = assertEquals(
        CanonicalPositionAuthority6441.MutateResult.APPLIED,
        CanonicalPositionAuthority6441.openPosition(idempotencyKey = "BUY:$id", positionId = id, mint = mint, symbol = "T9727",
            lane = "SHITCOIN", runId = "t9727", entryCostSol = cost, openedQtyRaw = raw, tokenDecimals = 6, feesSol = 0.0,
            paperMode = false, entryPriceUsd = 0.00001, entryPriceSource = "TEST_9727"))

    @Test fun aHeldCoinIsPricedFromItsOwnCurveInTheCallThatAsks() {
        val mint = "Held9727aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
        open("LIVE:$mint:t:1", mint)
        val t = System.currentTimeMillis()
        CurveReserves7951.noteAccount7951(mint, 40.0, 804_750_000.0, 10.0, t)
        val first = HeldExitQuote8189.take8189(mint, raw, 6, t)
        assertNotNull("no queue and no Jupiter answer needed", first)
        assertEquals(t, first!!.observedAtMs)
        // The coin falls: the very next read is the very next value, inside the 400 ms Jupiter debounce.
        CurveReserves7951.noteAccount7951(mint, 34.0, 946_764_705.0, 4.0, t + 100L)
        val second = HeldExitQuote8189.take8189(mint, raw, 6, t + 100L)!!
        assertEquals(t + 100L, second.observedAtMs)
        assertTrue(second.proceedsSol!! < first.proceedsSol!!)
        // No newer read, no new value: the time of the read is kept, never restamped.
        assertEquals(t + 100L, HeldExitQuote8189.take8189(mint, raw, 6, t + 900L)!!.observedAtMs)
    }

    @Test fun aCoinWithNoLiveLotIsNotPricedHere() {
        val mint = "Free9727aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
        val t = System.currentTimeMillis()
        CurveReserves7951.noteAccount7951(mint, 40.0, 804_750_000.0, 10.0, t)
        assertNull(HeldExitQuote8189.take8189(mint, raw, 6, t))
    }

    @Test fun aStopNeverMovesAwayFromACoinUnderItsEntry() {
        assertEquals(15.0, CoinExit9452.keepStop9727(15.0, 25.0, -6.0, first = false), 0.0)
        assertEquals(12.0, CoinExit9452.keepStop9727(15.0, 12.0, -6.0, first = false), 0.0)   // closer is allowed
        assertEquals(25.0, CoinExit9452.keepStop9727(15.0, 25.0, 4.0, first = false), 0.0)    // its own swing, while it holds up
        assertEquals(25.0, CoinExit9452.keepStop9727(8.0, 25.0, -1.0, first = true), 0.0)     // the coin's first own measure
    }

    @Test fun aBuyTheWalletProvedGetsItsReceiptAtItsOwnFillTime() {
        val id = "LIVE:MintR9727:t:1"
        open(id, "MintR9727")
        val opened = CanonicalPositionAuthority6441.getPosition(id)!!.openedAtMs
        AccountingIntegrity7948.onLiveLotOpened9727(id, opened)
        assertEquals("not before the receipt path has had its time", 0, AccountingIntegrity7948.sweepMissingReceipts9727(opened + 1_000L) { "SIG9727" })
        val late = opened + AccountingIntegrity7948.GRACE_MS_7948
        assertEquals(1, AccountingIntegrity7948.sweepMissingReceipts9727(late) { "SIG9727" })
        val buy = EconomicEventSchema6464.creditLegs(id).single() as EconomicEventSchema6464.Buy
        assertEquals("buy_live_tx_SIG9727", buy.idempotencyKey)
        assertEquals(opened, buy.atMs); assertEquals(raw, buy.filledQty); assertEquals("SHITCOIN", buy.lane)
        assertEquals(0.05, buy.executedCostSol, 0.0)
        // A late receipt for the same signature is the same buy.
        assertFalse(EconomicEventSchema6464.recordBuy("live", id, "MintR9727", "T", "buy_live_tx_SIG9727", 0.05, raw, 0.00001))
        AccountingIntegrity7948.onLiveLotOpened9727(id, opened)
        assertEquals(0, AccountingIntegrity7948.sweepMissingReceipts9727(late) { "OTHER" })
        assertEquals(1, EconomicEventSchema6464.creditLegs(id).size)
    }

    @Test fun noConfirmedSignatureMeansNoReceipt() {
        val id = "LIVE:MintN9727:t:1"
        open(id, "MintN9727")
        AccountingIntegrity7948.onLiveLotOpened9727(id, 1L)
        assertEquals(0, AccountingIntegrity7948.sweepMissingReceipts9727(1L + AccountingIntegrity7948.GRACE_MS_7948) { "" })
        assertTrue(EconomicEventSchema6464.creditLegs(id).isEmpty())
    }

    @Test fun theWalletRecoveryNeverReplacesAReceiptsCost() {
        val id = "LIVE:MintB9727:t:1"
        open(id, "MintB9727", cost = 0.017815883)
        assertEquals(CanonicalPositionAuthority6441.MutateResult.DUPLICATE, CanonicalPositionAuthority6441.promotePendingToOpen(
            positionId = id, actualQtyRaw = raw, actualEntryCostSol = 0.018788233, actualFeesSol = 0.0, tokenDecimals = 6,
            paperMode = false, walletRecovery8527 = true))
        assertEquals(0.017815883, CanonicalPositionAuthority6441.getPosition(id)!!.entryCostSol, 0.0)
    }

    @Test fun aRestartKeepsTheLotsOwnIdSoItsSaleFindsItsBuy() {
        val id = "LIVE:MintI9727:t:1"
        assertEquals(id, LiveCanonicalRecovery6686.savedLotId9727("DURABLE_LIVE_BUY_EVENT_7931", id))
        assertNull(LiveCanonicalRecovery6686.savedLotId9727("CANONICAL_BUY_FILL_RECOVERY_6686", id))
        open(id, "MintI9727")
        assertNull("an id already on the book is not reused", LiveCanonicalRecovery6686.savedLotId9727("DURABLE_LIVE_BUY_EVENT_7931", id))
    }

    @Test fun aStaleListedPriceIsReplacedByTheCoinsOwnVenueReadOnly() {
        val now = 1_798_000_000_000L; val fresh = SpikeCapture7943.FRESH_MARK_MS_7944
        assertTrue(CoinExit9452.venueServes9727(now - 100L, now - 60_000L, now - 90_000L, now))
        assertFalse("an older read never replaces a newer price", CoinExit9452.venueServes9727(now - 100L, now - 50L, now - 90_000L, now))
        assertFalse("not from before this buy", CoinExit9452.venueServes9727(now - 100L, 0L, now - 50L, now))
        assertFalse("not itself stale", CoinExit9452.venueServes9727(now - fresh - 1L, now - 60_000L, now - 90_000L, now))
        val mint = "Spot9727aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
        assertNull("no read, no price", com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.venueSpot9727(mint, now))
        CurveReserves7951.noteAccount7951(mint, 40.0, 800_000_000.0, 10.0, now)
        val spot = com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.venueSpot9727(mint, now)!!
        assertEquals(40.0 / 800_000_000.0 * 200.0, spot.first, 1e-15); assertEquals(now, spot.second)
    }

    @Test fun aRestartKeepsTheHighTheLotReached() {
        val w = com.lifecyclebot.data.PositionProfitWitness9465("MintP", "LIVE:P", 1_000L, "NET_SOL_ON_COST", 1e-8, 95.0, 2_000L, 0.00001, 0.00002)
        val pos = com.lifecyclebot.data.Position(qtyToken = 1.0, entryPrice = 0.00001, entryTime = 1_000L, costSol = 0.05, positionId = "LIVE:P")
            .also { it.profitWitness9465 = w }
        assertEquals(100.0, CoinExit9452.savedPeak9727(pos, "MintP", 4.0), 1e-9)
        assertEquals(120.0, CoinExit9452.savedPeak9727(pos, "MintP", 120.0), 1e-9)
        assertEquals("another coin's record is not this one's", 4.0, CoinExit9452.savedPeak9727(pos, "Other", 4.0), 0.0)
    }
}
