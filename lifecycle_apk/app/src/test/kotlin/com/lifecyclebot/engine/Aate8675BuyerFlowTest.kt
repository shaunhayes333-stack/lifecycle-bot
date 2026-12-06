package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate8675BuyerFlowTest {
    private val now = 1_800_000L
    @Before fun reset() = BuyerFlow8666.clearForTest()
    @Test fun multipleProvidersCannotMultiplyOneSignedSwap() {
        repeat(3) { BuyerFlow8666.note("mint", "alice", 2.0, true, now, "same", now) }
        val f = BuyerFlow8666.read("mint", now)!!
        assertEquals(1, f.newBuyers15s)
        assertEquals(1.0, f.txPerMin, 0.0)
        assertEquals(2.0, f.netSol60s, 0.0)
    }
    @Test fun outOfOrderBuyerBelongsToItsOriginalTimeWindow() {
        BuyerFlow8666.note("mint", "alice", 1.0, true, now - 1_000, "newer", now)
        BuyerFlow8666.note("mint", "alice", 1.0, true, now - 25_000, "older", now)
        val f = BuyerFlow8666.read("mint", now)!!
        assertEquals(0, f.newBuyers15s)
        assertEquals(1, f.repeatBuyers60s)
        assertEquals(1, f.buyTxPrev15s)
    }
    @Test fun buyOnlyRunAcrossBothWindowsIsSustainedDemand8681() {
        BuyerFlow8666.note("mint", "bob", 1.0, true, now - 20_000, "b", now)
        BuyerFlow8666.note("mint", "carol", 1.0, true, now - 18_000, "c", now)
        BuyerFlow8666.note("mint", "dave", 1.0, true, now - 5_000, "d", now)
        BuyerFlow8666.note("mint", "erin", 1.0, true, now - 3_000, "e", now)
        assertTrue(BuyerFlow8666.read("mint", now)!!.sustainedDemand)
    }
    @Test fun oneWhaleOrNoBaselineIsNotSustainedDemand8681() {
        BuyerFlow8666.note("mint", "dave", 5.0, true, now - 5_000, "d", now)
        BuyerFlow8666.note("mint", "erin", 0.1, true, now - 3_000, "e", now)
        assertFalse(BuyerFlow8666.read("mint", now)!!.sustainedDemand)
        BuyerFlow8666.clearForTest()
        BuyerFlow8666.note("mint", "bob", 1.0, true, now - 20_000, "b", now)
        BuyerFlow8666.note("mint", "dave", 1.0, true, now - 5_000, "d", now)
        BuyerFlow8666.note("mint", "erin", 1.0, true, now - 3_000, "e", now)
        assertFalse(BuyerFlow8666.read("mint", now)!!.sustainedDemand)
    }
    @Test fun staleAndWalletlessObservationsNeverManufactureBuyersButKeepSignedVolume() {
        BuyerFlow8666.note("mint", "alice", 1.0, true, now - 61_000, "old", now)
        BuyerFlow8666.note("mint", "", 1.0, true, now, "missing", now)
        val walletless = BuyerFlow8666.read("mint", now)!!
        assertEquals(0, walletless.newBuyers15s)
        assertEquals(0, walletless.distinctBuyers60s)
        assertEquals(1.0, walletless.txPerMin, 0.0)
        assertEquals(1.0, walletless.netSol60s, 0.0)
        BuyerFlow8666.note("mint", "alice", 1.0, true, now, "missing", now)
        assertEquals(1, BuyerFlow8666.read("mint", now)!!.newBuyers15s)
        assertEquals(1.0, BuyerFlow8666.read("mint", now)!!.txPerMin, 0.0)
    }

    @Test fun signedWalletlessVolumeCanMeasureAccelerationButNotBuyerIdentity() {
        BuyerFlow8666.note("walletless", "", 1.0, true, now - 25_000, "a", now)
        BuyerFlow8666.note("walletless", "", 1.0, true, now - 20_000, "b", now)
        BuyerFlow8666.note("walletless", "", 3.0, true, now - 3_000, "c", now)
        BuyerFlow8666.note("walletless", "", 3.0, true, now - 1_000, "d", now)
        val view = BuyerFlow8666.read("walletless", now)!!
        assertEquals(0, view.newBuyers15s)
        assertEquals(0, view.distinctBuyers60s)
        assertEquals(4.0, view.txPerMin, 0.0)
        assertEquals(100.0, view.volumeAccelScore, 0.0)
        BuyerFlow8666.note("notSigned", "", 4.0, true, now, "", now)
        assertNull(BuyerFlow8666.read("notSigned", now))
    }

    @Test fun acceptedFlowAndIdentityRepairAdvanceExactRevisionAtTheSameClock9302() {
        assertEquals(0L, BuyerFlow8666.revision9302("mint"))
        BuyerFlow8666.note("mint", "", 1.0, true, now, "same", now)
        val accepted = BuyerFlow8666.revision9302("mint")
        assertTrue(accepted > 0L)
        BuyerFlow8666.note("mint", "alice", 1.0, true, now, "same", now)
        val repaired = BuyerFlow8666.revision9302("mint")
        assertTrue(repaired > accepted)
        assertEquals(1, BuyerFlow8666.read("mint", now)!!.newBuyers15s)
        BuyerFlow8666.note("mint", "alice", 1.0, true, now, "same", now)
        BuyerFlow8666.note("mint", "", 1.0, true, now, "", now)
        BuyerFlow8666.note("mint", "bob", 1.0, true, now - 61_000, "stale", now)
        assertEquals("duplicates and refused observations do not invalidate", repaired, BuyerFlow8666.revision9302("mint"))
        BuyerFlow8666.note("mint", "bob", 2.0, true, now, "second", now)
        assertTrue(BuyerFlow8666.revision9302("mint") > repaired)
    }

    @Test fun aRecreatedWindowCannotReuseAnEvictedRevision9302() {
        BuyerFlow8666.note("mint", "alice", 1.0, true, now, "first", now)
        val first = BuyerFlow8666.revision9302("mint")
        BuyerFlow8666.clearForTest()
        assertEquals(0L, BuyerFlow8666.revision9302("mint"))
        BuyerFlow8666.note("mint", "bob", 2.0, true, now, "second", now)
        assertTrue(BuyerFlow8666.revision9302("mint") > first)
    }

    @Test fun exactReadMemoPreservesThePureCalculationAndDoesNotExtendItsClock9302() {
        val rows = List(256) { i ->
            val at = now - (255 - i) * 200L
            val wallet = if (i % 7 == 0) "" else "buyer-$i"
            val buy = i % 3 != 0
            BuyerFlow8666.note("memo", wallet, i + 1.0, buy, at, "signature-$i", now)
            BuyerFlow8666.Print(at, wallet, i + 1.0, buy, firstSeenBuyer = buy && wallet.isNotBlank())
        }
        val first = BuyerFlow8666.read("memo", now)
        assertEquals(BuyerFlow8666.calculate(rows, now), first)
        assertSame(first, BuyerFlow8666.read("memo", now))
        val later = BuyerFlow8666.read("memo", now + 1L)
        assertEquals(BuyerFlow8666.calculate(rows, now + 1L), later)
        assertNotSame(first, later)
        assertNotNull(BuyerFlow8666.read("memo", now + 20_000L))
        assertNull(BuyerFlow8666.read("memo", now + 20_001L))
    }

    @Test fun anIdentityRepairReplacesTheReadWithoutMutatingPriorViews9302() {
        BuyerFlow8666.note("repair", "", 1.0, true, now, "same", now)
        val anonymous = BuyerFlow8666.read("repair", now)!!
        BuyerFlow8666.note("repair", "alice", 1.0, true, now, "same", now)
        val identified = BuyerFlow8666.read("repair", now)!!
        assertNotSame(anonymous, identified)
        assertEquals(0, anonymous.newBuyers15s); assertEquals(1, identified.newBuyers15s)
        assertEquals(1.0, identified.txPerMin, 0.0)
        BuyerFlow8666.note("repair", "alice", 1.0, true, now, "same", now)
        assertSame(identified, BuyerFlow8666.read("repair", now))
        BuyerFlow8666.note("repair", "bob", 2.0, true, now, "new", now)
        val next = BuyerFlow8666.read("repair", now)!!
        assertNotSame(identified, next); assertEquals(3.0, next.netSol60s, 0.0)
        assertEquals(1.0, identified.netSol60s, 0.0)
    }
}
