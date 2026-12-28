package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.*
import java.math.BigInteger
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9865PaperTerminalCommitFaultTest {
    private fun reset() {
        RuntimeModeAuthority.publishRuntimeStart(paperMode = true, autoTrade = false)
        FillLotLedger6504.setTestMemoryMode6641(true)
        PaperAccountLedger6430.resetForTest(); PaperAccountLedger6430.initialize(2.0)
        CanonicalPositionAuthority6441.resetForTest()
        SellQtyBoundaryClamp6427.resetForTest()
        PositionStateLedger6454.resetForTest()
        CanonicalLotQuantity6464.resetForTest()
        EconomicEventSchema6464.resetForTest()
        TerminalSellIdempotency6464.resetForTest()
        TerminalMutationAuthority6466.resetForTest()
        CanonicalEconomicEvent6635.resetForTest()
        PaperEconomicAtomicCommit6632.resetForTest()
        CanonicalPaperTerminalBridge6469.resetForTest()
    }

    private val qty = BigInteger.valueOf(1_000_000L)

    private fun open(suffix: String): CanonicalPositionAuthority6441.Position {
        val pid = "PAPER:9865:$suffix"
        val mint = "TEST9865$suffix"
        assertTrue(CanonicalPaperTransaction6486.open(pid, mint, "T", "TEST", "9865",
            0.10, 0.0, qty, 6).applied)
        return requireNotNull(CanonicalPositionAuthority6441.getPosition(pid))
    }

    private fun sell(p: CanonicalPositionAuthority6441.Position, id: String) =
        CanonicalPaperTerminalBridge6469.finalizeSell(
            positionId = p.positionId, mint = p.mint, symbol = p.symbol,
            generation = p.openedAtMs, sellSig = id, soldQtyRaw = qty,
            preRemainingRaw = qty, preRemainingCostBasisSol = 0.10,
            grossProceedsSol = 0.15, soldCostBasisSol = 0.10, feesSol = 0.0,
            lane = p.lane, exitReason = "FAULT_TEST", terminal = true,
            directPositionMutation6486 = true, suppressLearningFanout6490 = true)

    @Test fun eachForcedStoreFaultNeverProducesAPhantomReceiptOrSecondSale() {
        for (stage in PaperSaleCommitWitness9865.Stage.values()) {
            reset()
            val p = open(stage.name)
            val id = "sale:" + stage.name
            CanonicalPaperTerminalBridge6469.failAtStageForTest9865 = stage
            val fault = sell(p, id)
            CanonicalPaperTerminalBridge6469.failAtStageForTest9865 = null
            assertFalse(stage.name, fault.applied)
            assertFalse(fault.busPublished)
            assertNull(fault.canonicalSlice8527)
            assertEquals(BigInteger.ZERO, fault.canonicalConsumedRaw)
            assertEquals(0.0, fault.grossProceedsSol, 0.0)
            val cashAfter = PaperAccountLedger6430.cashSol()
            if (stage == PaperSaleCommitWitness9865.Stage.BEFORE_POSITION) {
                assertEquals(p, CanonicalPositionAuthority6441.getPosition(p.positionId))
                assertFalse(CanonicalPaperTerminalBridge6469.recoveryPending9865(p.positionId))
                val retry = sell(p, id)
                assertTrue(retry.reason, retry.applied)
                assertNotNull(retry.canonicalSlice8527)
                assertEquals(2.05, PaperAccountLedger6430.cashSol(), 1e-9)
            } else {
                assertTrue(stage.name + ": " + fault.reason,
                    CanonicalPaperTerminalBridge6469.recoveryPending9865(p.positionId))
                assertFalse(sell(p, "new-sale:" + stage.name).applied)
                assertEquals(cashAfter, PaperAccountLedger6430.cashSol(), 0.0)
                assertEquals(BigInteger.ZERO, CanonicalPositionAuthority6441.getPosition(p.positionId)?.remainingQtyRaw)
                if (stage == PaperSaleCommitWitness9865.Stage.TERMINAL_EXEC) {
                    // Test receipt is the real applied position, ledger, fill
                    // and typed terminal. Witness the missing journal store.
                    assertTrue(CanonicalEconomicEvent6635.markCommitted(id,
                        CanonicalEconomicEvent6635.Store.JOURNAL, "test-journal"))
                    assertFalse(CanonicalPaperTerminalBridge6469.recoveryPending9865(p.positionId))
                }
            }
        }
        reset()
    }

    @Test fun callerCannotTreatPinnedCanonicalClosureAsAlreadyClosed() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val paperSell = ex.substringAfter("fun paperSell(ts: TokenState").substringBefore("val tradeId =")
        assertTrue(paperSell.indexOf("recoveryPending9865(") in 0 until
            paperSell.indexOf("PaperStopLifecycle8521.confirmedClosed"))
        val reconcile = ex.substringAfter("private fun reconcileCanonicalClosedPaper7836")
            .substringBefore("private fun paperSellMarkRefusal7858")
        assertTrue(reconcile.indexOf("recoveryPending9865(") in 0 until
            reconcile.indexOf("canonicalClosedNoActive"))
    }
}
