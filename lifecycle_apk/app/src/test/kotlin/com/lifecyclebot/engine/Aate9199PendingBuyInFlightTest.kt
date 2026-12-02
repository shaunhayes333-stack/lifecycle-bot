package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9199 — 5.0.9196's device run failed the execution-spine witness (CASH_DELTA|BASIS_DELTA|REALIZED_DELTA|QUANTITY_DELTA):
 * the reconciler read the paper ledger after CKMnqS's debit (onBuyPending9065) and before its ledger stamp, so neither
 * in-flight check saw the buy and a 456 ms journal lag was published as a divergence. A pending buy is now in flight.
 */
class Aate9199PendingBuyInFlightTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aDebitedUnstampedBuyIsInFlight() {
        val recon = src("engine/truth/ForensicReconciliation6635.kt")
        val snap = recon.indexOf("val ledger8685 = try { PaperAccountLedger6430.snapshotAtomic6643() }")
        val pending = recon.indexOf("val pendingBuy9199 = try { PaperAccountLedger6430.hasPendingBuy9065() }")
        val stamps = recon.indexOf("PaperEconomicAtomicCommit6632.ledgerAheadOfJournal8685(")
        assertTrue("read after the snapshot and before the stamps", snap in 0 until pending && pending < stamps)
        assertTrue(recon.contains("val ledgerAhead8685 = pendingBuy9199 || try {"))
        assertTrue(src("engine/truth/ExecutionSpineAcceptance6647.kt").contains("(try { PaperAccountLedger6430.hasPendingBuy9065() } catch (_: Throwable) { false }))"))
        val ex = src("engine/Executor.kt")
        assertTrue("the debit comes before the stamp", ex.indexOf("PaperAccountLedger6430.onBuyPending9065(actualSol, fee6485, entryFinalityId6497)") <
            ex.indexOf("\"Executor.paperBuy.atomic6485.finalized\""))
    }
}
