package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9514 — a funded second buy, and a parked coin priced by its own prints. */
class Aate9514BuysFillTest {

    @Test fun aSecondBuyFitsOnlyWhenTheBalanceCoversEverythingInFlight() {
        // 0.20 SOL wallet, 0.05 in flight: a 0.05 buy needs 0.05 + 0.05 + max(0.01, 0.05) = 0.15 -> fits
        assertTrue(WalletSpend9514.fits9514(0.20, 0.05, 0.05))
        // 0.12 SOL wallet: the same buy would leave nothing for fees -> deferred as before
        assertFalse(WalletSpend9514.fits9514(0.12, 0.05, 0.05))
        // a small stake still keeps the 0.01 SOL floor buffer
        assertTrue(WalletSpend9514.fits9514(0.05, 0.02, 0.015))
        assertFalse(WalletSpend9514.fits9514(0.044, 0.02, 0.015))
        // unread numbers never fit
        assertFalse(WalletSpend9514.fits9514(Double.NaN, 0.0, 0.05))
        assertFalse(WalletSpend9514.fits9514(0.0, 0.0, 0.05))
    }

    @Test fun oneSecondSlotOnlyAndItComesBack() {
        val first = WalletSpend9514.onPrimary9514("MintA", 0.05, 1.0)
        assertTrue(first > 0L)
        val second = WalletSpend9514.tryConcurrent9514(0.05, 1.0)
        assertTrue(second > 0L)
        assertEquals(0L, WalletSpend9514.tryConcurrent9514(0.05, 1.0))   // only one extra slot
        WalletSpend9514.release9514(second, true)
        val again = WalletSpend9514.tryConcurrent9514(0.05, 1.0)
        assertTrue(again > 0L)
        WalletSpend9514.release9514(again, true)
        WalletSpend9514.release9514(first, false)
        assertTrue(WalletSpend9514.line9514().contains("inFlight=0 "))
    }

    @Test fun aSecondBuyIsRefusedWhenUnfunded() {
        val first = WalletSpend9514.onPrimary9514("MintB", 0.05, 0.12)
        assertTrue(first > 0L)
        assertEquals(0L, WalletSpend9514.tryConcurrent9514(0.05, 0.12))
        WalletSpend9514.release9514(first, false)
    }

    @Test fun aPrintIsPricedInUsd() {
        assertEquals(0.0002, com.lifecyclebot.engine.truth.ProbationPrice9514.usd9514(0.000001, 200.0), 1e-12)
        assertTrue(com.lifecyclebot.engine.truth.ProbationPrice9514.usd9514(0.000001, 0.0).isNaN())
        assertTrue(com.lifecyclebot.engine.truth.ProbationPrice9514.usd9514(-1.0, 200.0).isNaN())
    }

    private fun src(rel: String): String {
        val roots = listOf("src/main/kotlin/com/lifecyclebot/engine/", "app/src/main/kotlin/com/lifecyclebot/engine/")
        return roots.map { File(it + rel) }.first { it.exists() }.readText()
    }

    @Test fun theWalletBoundaryAndThePrintFeedAreWired() {
        val exec = src("Executor.kt")
        assertTrue(exec.contains("spend9514 = acquireWalletSpend9514(ts, effectiveSol)"))
        assertTrue(exec.contains("WalletSpend9514.tryConcurrent9514(sizeSol, balance)"))
        assertTrue(exec.contains("releaseBuyMutex8330(liveBuyMutexAcquired, spend9514)"))
        val tape = src("truth/TradeTape8100.kt")
        assertTrue(tape.contains("ProbationPrice9514.onPrint9514(mint, eventMs, priceSol)"))
        val path = src("TradePath9074.kt")
        assertTrue(path.contains("WalletSpend9514.line9514()"))
        assertTrue(path.contains("ProbationPrice9514.line9514()"))
    }
}
