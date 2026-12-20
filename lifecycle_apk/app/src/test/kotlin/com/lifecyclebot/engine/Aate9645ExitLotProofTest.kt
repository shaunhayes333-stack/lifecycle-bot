package com.lifecyclebot.engine

import com.lifecyclebot.engine.sell.ExitLotProof9645
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Authority
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9645ExitLotProofTest {
    private val lot = Authority.Position(
        positionId = "lot-A", mode = "live", mint = "mint", symbol = "X", lane = "EXPRESS",
        runId = "test", openedAtMs = 100L, entryCostSol = 1.0,
        remainingQtyRaw = BigInteger.TEN, originalQtyRaw = BigInteger.TEN,
        soldCostBasisSol = 0.0, realizedPnlSol = 0.0, realizedProceedsSol = 0.0,
        feesSol = 0.0, tokenDecimals = 6, lifecycle = Authority.Lifecycle.OPEN,
        lastMutationMs = 105L, quarantineReason = "",
    )
    @Test fun blankRuntimeNeedsItsOwnClockAndKnownIdCannotBorrowAReentry() {
        val p = ExitLotProof9645
        assertTrue(p.sameLiveLot("mint", "lot-A", 99L, lot))
        assertTrue(p.sameLiveLot("mint", "", 100L, lot))
        assertFalse(p.sameLiveLot("mint", "", 0L, lot))
        assertFalse(p.sameLiveLot("mint", "", 101L, lot))
        assertFalse(p.sameLiveLot("mint", "lot-B", 100L, lot))
        assertFalse(p.sameLiveLot("mint", "lot-A", 100L, lot.copy(mode = "paper")))
        assertFalse(p.sameLiveLot("other", "lot-A", 100L, lot))
    }
    @Test fun finalizationCannotCreditTheSameMintAfterReplacementOrMutation() {
        fun same(actual: Authority.Position?) = ExitLotProof9645.current(lot, "mint", BigInteger.TEN, 6, actual)
        assertTrue(same(lot))
        for (row in listOf(null, lot.copy(positionId = "new"), lot.copy(openedAtMs = 101L),
            lot.copy(entryCostSol = 2.0), lot.copy(mode = "paper"), lot.copy(quantityScale = 9),
            lot.copy(originalQtyRaw = BigInteger.ONE), lot.copy(remainingQtyRaw = BigInteger.ONE),
            lot.copy(lifecycle = Authority.Lifecycle.CLOSED))) assertFalse(same(row))
    }
    @Test fun aLaterWalletMovementCannotBeInventedAsTokenConsumption() {
        fun exact(sold: Long, after: Long, tx: Long) = ExitLotProof9645.matchesDelta(
            BigInteger.TEN, BigInteger.valueOf(sold), BigInteger.valueOf(after), BigInteger.valueOf(tx))
        assertTrue(exact(10, 0, 10))
        assertTrue(exact(3, 7, 3))
        assertFalse(exact(10, 0, 3))
        assertFalse(exact(10, 1, 9))
        assertFalse(exact(3, 8, 3))
    }
    @Test fun allLiveCoordinatorCallsCarryTheLotAndTheRemainderExcludesManualHoldings() {
        val base = File("src/main/kotlin/com/lifecyclebot/engine")
        val ex = base.resolve("Executor.kt").readText()
        val calls = ex.split("com.lifecyclebot.engine.sell.SellFinalizationCoordinator.finalize(").drop(1)
        assertEquals(3, calls.size)
        for (call in calls) assertTrue(call.substringBefore("\n        )").take(1600).contains("expectedLot9645 = "))
        val resume = ex.substringAfter("fun resumeLiveSellFinalization7362(").substringBefore("resumeProcessedSigs7362.add(sig)\n            label7362")
        assertTrue(resume.contains("lot.copy(qtyToken = ui(postRaw)"))
        assertFalse(resume.contains("qtyToken = ui(walletRaw)"))
        assertTrue(resume.contains("val blockTimeMs = v.blockTimeMs9645"))
        assertFalse(resume.contains("w.rpcCall(\"getTransaction\""))
        val coordinator = base.resolve("sell/SellFinalizationCoordinator.kt").readText()
        assertTrue(coordinator.contains("val positionId = expectedLot9645?.positionId"))
        assertTrue(coordinator.contains("if (!stillOwned9645())"))
        val refresh = coordinator.indexOf("val fresh = WalletRefreshAfterSell.forceRefresh")
        val check = coordinator.indexOf("if (!stillOwned9645())",refresh)
        assertTrue(refresh >= 0 && check > refresh)
        assertTrue(check < coordinator.indexOf("SellForensicsWriter.writeSellLanded(",refresh))
        assertTrue(check < coordinator.indexOf("TokenLifecycleTracker.onSellSettled(",refresh))
    }
}
