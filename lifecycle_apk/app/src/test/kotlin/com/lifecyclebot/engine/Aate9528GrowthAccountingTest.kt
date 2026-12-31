package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as E
import com.lifecyclebot.engine.truth.EconomicScorecard9037 as Card
import com.lifecyclebot.engine.truth.GrowthAccounting9528 as Accounting
import com.lifecyclebot.engine.truth.GrowthObjective9512 as Growth
import com.lifecyclebot.engine.truth.ExitEvidence9483 as Evidence
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger

class Aate9528GrowthAccountingTest {
    private fun buy(pid: String = "position:1", mint: String = "FullMint111111111111111111111111111111pump") =
        E.Buy(10, "live", pid, mint, "tok", "$pid:buy", .1, .01, BigInteger.valueOf(10), 1.0, lane = "MOONSHOT")
    private fun sell(pid: String = "position:1", mint: String = "FullMint111111111111111111111111111111pump",
        reason: String = "PEAK_CAPTURE_TRAIL") = E.Sell(30, "live", pid, mint, "tok", "$pid:final", false,
        BigInteger.valueOf(10), .1, .16, .01, .15, .06, 60.0, BigInteger.ZERO, 0.0,
        confirmedSignature8422 = "$pid:signature", exitReason8422 = reason)
    private fun row(pid: String = "position:1", mint: String = "FullMint111111111111111111111111111111pump",
        reason: String = "PEAK_CAPTURE_TRAIL") = Card.Row9037(30, .04, 40.0, Double.NaN, "LIVE_FINALIZED", reason, true,
        mint, "MOONSHOT", pid, "$pid:trade", "live", "BREAKOUT", "SCANNER")

    @Test fun recoveredControlRetainsCashButCannotClaimAutomatedPerformance() {
        for (r in listOf("RECOVERED_RECEIPT_8418", " unknown ")) {
            for ((terminal, leg) in listOf(r to "TRAIL", "TRAIL" to r)) {
                val read = Accounting.read(listOf(row(reason=terminal)), listOf(buy(),sell(reason=leg)))
                assertEquals(.04, read.allCloses().single().sol, 1e-12)
                assertEquals("UNRESOLVED", read.rows.single().group)
                assertTrue(read.nonManualCloses().single().pct.isNaN())
            }
        }
        assertEquals("MANUAL", Accounting.read(listOf(row()),listOf(buy(),sell(reason="  User_Close "))).rows.single().group)
    }

    @Test fun aSignatureCannotFundBothSidesOfOnePosition() {
        val b = buy().copy(idempotencyKey="buy_live_tx_" + sell().confirmedSignature8422)
        assertEquals("SHARED_LIVE_SIGNATURE", Accounting.read(listOf(row()),listOf(b,sell())).rows.single().status)
        assertNotNull(Accounting.read(listOf(row()),listOf(b.copy(idempotencyKey="buy_live_tx_other"),sell())).rows.single().cash)
    }

    @Test fun aRecoveredPartialCannotTeachAnAutomaticClose() {
        val b = buy().copy(idempotencyKey="buy_live_tx_original")
        val p = sell().copy(atMs=20,partial=true,idempotencyKey="part",confirmedSignature8422="first",
            soldQty=BigInteger.valueOf(5),remainingQty=BigInteger.valueOf(5),allocatedCostBasisSol=.05,
            remainingCostBasisSol=.05,grossProceedsSol=.08,exitFeesSol=.005,netProceedsSol=.075,realizedPnlSol=.03)
        val end = p.copy(atMs=30,partial=false,idempotencyKey="end",confirmedSignature8422="second",
            remainingQty=BigInteger.ZERO,remainingCostBasisSol=0.0)
        fun credit(first:E.Sell=p, last:E.Sell=end) =
            Evidence.cash9493(b.positionId,b.mint,listOf(last,b,first,first.copy(mode="paper")), requireConfirmedLegs = true)
        assertEquals(.04, credit()!!.net, 1e-12)
        for (r in listOf("RECOVERED_RECEIPT_8418"," User_close"," UNKNOWN ","MANUAL")) {
            assertNull(r,credit(first=p.copy(exitReason8422=r)))
            assertNull(r,credit(last=end.copy(exitReason8422=r)))
            assertFalse(Evidence.eligibleOutcome(r,-.02,-20.0))
        }
        assertNull(credit(first=p.copy(confirmedSignature8422="second")))
        assertNull(credit(first=p.copy(confirmedSignature8422="")))
        assertNull(credit(last=end.copy(exitReason8422="")))
        assertNull(credit(last=end.copy(confirmedSignature8422="original")))
    }

    @Test fun exactCashDenominatorIncludesRecordedEntryFeesOnce() {
        val r = Accounting.read(listOf(row()), listOf(buy(), sell()))
        val c = r.rows.single()
        assertEquals("ELIGIBLE_NON_MANUAL", c.group)
        assertNotNull(c.cash)
        assertEquals(.11, r.nonManualCloses().single().principalSol, 1e-12)
        assertEquals(.04 / .11 * 100, r.nonManualCloses().single().pct, 1e-9)
        assertEquals(.22, r.fractionAt25(50.0), 1e-12)
        val x = Growth.atFraction9512(r.nonManualCloses(), r.fractionAt25(50.0))
        assertEquals(kotlin.math.ln1p(.04 / .5), x.meanLog, 1e-12)
    }

    @Test fun aManualWinnerNeverImprovesTheNonManualGrowthSample() {
        val r = Accounting.read(listOf(row(), row("manual:2", reason = "MANUAL")),
            listOf(buy(), sell(), buy("manual:2"), sell("manual:2", reason = "MANUAL")))
        assertEquals(listOf("ELIGIBLE_NON_MANUAL", "MANUAL"), r.rows.map { it.group })
        assertEquals(2, r.allCloses().size)
        assertEquals(1, r.nonManualCloses().size)
        assertTrue(r.report(.5, 50.0).contains("automaticEntryProven=false"))
    }

    @Test fun aManualPartialMakesTheWholeLotMixedEvenWithAnAutomaticFinalSale() {
        val b = buy()
        val part = sell().copy(atMs = 20, idempotencyKey = "part", partial = true,
            soldQty = BigInteger.valueOf(4), allocatedCostBasisSol = .04, grossProceedsSol = .08,
            exitFeesSol = .005, netProceedsSol = .075, realizedPnlSol = .04, realizedReturnPct = 100.0,
            remainingQty = BigInteger.valueOf(6), remainingCostBasisSol = .06,
            confirmedSignature8422 = "confirmed-part", exitReason8422 = "USER_PARTIAL")
        val last = sell().copy(soldQty = BigInteger.valueOf(6), allocatedCostBasisSol = .06,
            grossProceedsSol = .08, exitFeesSol = .005, netProceedsSol = .075,
            realizedPnlSol = .02, realizedReturnPct = 100.0 / 3.0)
        val r = Accounting.read(listOf(row()), listOf(b, part, last))
        assertEquals("MIXED", r.rows.single().group)
        assertNotNull(r.rows.single().cash)
        assertEquals(1, r.allCloses().size)
        assertTrue(r.nonManualCloses().isEmpty())
    }

    @Test fun unconfirmedCashRemainsUnknownEvenIfExactFinalLotAgrees() {
        val part = sell().copy(atMs = 20, idempotencyKey = "part", partial = true,
            soldQty = BigInteger.valueOf(4), allocatedCostBasisSol = .04, grossProceedsSol = .08,
            exitFeesSol = .005, netProceedsSol = .075, realizedPnlSol = .04, realizedReturnPct = 100.0,
            remainingQty = BigInteger.valueOf(6), remainingCostBasisSol = .06, confirmedSignature8422 = "")
        val last = sell().copy(soldQty = BigInteger.valueOf(6), allocatedCostBasisSol = .06,
            grossProceedsSol = .08, exitFeesSol = .005, netProceedsSol = .075,
            realizedPnlSol = .02, realizedReturnPct = 100.0 / 3.0)
        val unresolved = Accounting.read(listOf(row()), listOf(buy(), part, last))
        assertEquals("UNCONFIRMED_PARTIAL_RECEIPT", unresolved.rows.single().status)
        assertEquals("UNRESOLVED", unresolved.rows.single().group)
        assertTrue(unresolved.nonManualCloses().single().pct.isNaN())
        val known = Accounting.read(listOf(row()), listOf(buy(), part.copy(confirmedSignature8422 = "part-signature"), last))
        assertEquals("ELIGIBLE_NON_MANUAL", known.rows.single().group)
        assertEquals(.04, known.rows.single().cash!!.netAfterCostSol, 1e-12)
    }

    @Test fun foreignMintContaminationIsVisibleInsideThePositionGroup() {
        val r = Accounting.read(listOf(row()), listOf(buy(), sell(mint = "ForeignMint111111111111111111111111111pump")))
        assertEquals("MINT_MISMATCH", r.rows.single().status)
        assertNull(r.rows.single().cash)
        assertTrue(r.nonManualCloses().single().pct.isNaN())
    }

    @Test fun reentriesAndPaperNeverSupplyAMissingLiveBuy() {
        val r = Accounting.read(listOf(row()), listOf(buy("reentry:2"), buy().copy(mode = "paper"), sell()))
        assertNull(r.rows.single().cash)
        assertTrue(r.nonManualCloses().single().pct.isNaN())
    }

    @Test fun unknownAndUntrustedNonManualLotsStayInTheScenarioDenominator() {
        val incomplete = row("missing:2")
        val untrusted = row("untrusted:3").copy(trainable = false)
        val r = Accounting.read(listOf(row(), incomplete, untrusted), listOf(buy(), sell(),
            buy("untrusted:3"), sell("untrusted:3")))
        val x = Growth.atFraction9512(r.nonManualCloses(), .2)
        assertEquals(1, x.n); assertEquals(2, x.missing)
        assertTrue(x.meanLog.isNaN()); assertTrue(x.toGoal.isInfinite())
        assertEquals(3, r.allCloses().size)
    }

    @Test fun duplicateTerminalClaimsCannotCountTheSameCashTwice() {
        val r = Accounting.read(listOf(row(), row().copy(tradeId = "another")), listOf(buy(), sell()))
        assertEquals(2, r.rows.size)
        assertTrue(r.rows.all { it.status == "DUPLICATE_TERMINAL_POSITION" && it.cash == null })
    }

    @Test fun reportsDiscloseIncompleteReceiptsAndFullIdentityWithoutWalletClaims() {
        val r = Accounting.read(listOf(row(), row("missing:2")), listOf(buy(), sell()))
        val report = r.report(.5, 50.0, maxRows = 1)
        assertTrue(report.contains("journalCashMatched=1 unresolvedCash=1"))
        assertTrue(report.contains("omittedLotRows=1"))
        assertTrue(report.contains("walletReconciled=false"))
        assertTrue(report.contains("actualUSDGoalProgress=UNKNOWN"))
        assertTrue(report.contains(row().mint)); assertTrue(report.contains(row().positionId))
        assertTrue(report.contains("RECORDED_JOURNAL_ONLY"))
    }

    @Test fun aSignedSettlementCannotBeCreditedToTwoSeparateLots() {
        val duplicate = sell("reentry").copy(confirmedSignature8422 = sell().confirmedSignature8422)
        val events = listOf(buy(), sell(), buy("reentry"), duplicate)
        val both = Accounting.read(listOf(row(), row("reentry")), events)
        assertTrue(both.rows.all { it.cash == null && it.status == "SHARED_LIVE_SIGNATURE" })
        assertNull(Accounting.read(listOf(row()), events).rows.single().cash)
        assertNotNull(Accounting.read(listOf(row()), events.dropLast(1) + duplicate.copy(mode = "paper")).rows.single().cash)
        val sameBuy = listOf(buy().copy(idempotencyKey = "buy_live_tx_same"), sell(),
            buy("reentry").copy(idempotencyKey = "buy_live_tx_same"), sell("reentry"))
        assertTrue(Accounting.read(listOf(row(), row("reentry")), sameBuy).rows.all { it.cash == null })
    }

    @Test fun fullPrivateExportStreamsEveryLotAndRawLegIncludingIncompleteAndOversizedQuantities() {
        val rows = (1..433).map { row("lot:$it") }
        val events = listOf(buy("lot:1"), sell("lot:1"), sell("lot:2"),
            buy("lot:433").copy(filledQty = BigInteger("9007199254740993")),
            buy("lot:3").copy(mode = "paper"), sell("unrelated"))
        val snapshot = Accounting.read(rows, events)
        val audit = buildString { snapshot.writeAudit(this, events, 40L) }
        assertEquals(433, audit.lineSequence().count { it.startsWith("cashLot ") })
        assertEquals(4, audit.lineSequence().count { it.startsWith("cashLeg ") })
        assertTrue(audit.contains("CASH_AUDIT_END lots=433 legs=4"))
        assertTrue(audit.contains("NO_BUY_RECEIPT"))
        assertTrue(audit.contains("\"raw\":\"9007199254740993\""))
        assertFalse(audit.contains("unrelated"))
        assertTrue(snapshot.report(.5, 50.0).contains("omittedLotRows=417"))
    }

    @Test fun privateCashLegRetainsSignatureAndExplicitUnknownWithoutChangingTheBrief() {
        val events = listOf(buy(), sell(), sell("missing").copy(confirmedSignature8422 = ""))
        val snapshot = Accounting.read(listOf(row(), row("missing")), events)
        val audit = buildString { snapshot.writeAudit(this, events, 40L) }
        val sales = audit.lineSequence().filter { it.startsWith("cashLeg ") }
            .map { org.json.JSONObject(it.removePrefix("cashLeg ")) }.filter { it.getString("side") == "FINAL" }
            .associateBy { it.getString("positionId") }
        assertEquals(sell().confirmedSignature8422, sales.getValue(row().positionId).getString("confirmedSignature"))
        assertTrue(sales.getValue("missing").has("confirmedSignature"))
        assertTrue(sales.getValue("missing").isNull("confirmedSignature"))
        assertFalse(snapshot.report(.5, 50.0).contains(sell().confirmedSignature8422))
    }

    /** V5.0.9980 (R630): one join for the same inputs; a new event list or a changed row is joined again. */
    @Test fun theSameInputsAreJoinedOnceAndTheSameLineIsPrinted() {
        val events = listOf(buy(), sell())
        val first = Accounting.read(listOf(row()), events)
        assertSame(first, Accounting.read(listOf(row()), events))
        assertNotSame(first, Accounting.read(listOf(row()), listOf(buy(), sell())))
        assertNotSame(first, Accounting.read(listOf(row(reason = "MANUAL")), events))
        val a = StringBuilder(); val b = StringBuilder()
        Accounting.read(listOf(row()), events).writeAudit(a, events, 1L)
        Accounting.read(listOf(row()), listOf(buy(), sell())).writeAudit(b, events, 1L)
        assertEquals(a.toString(), b.toString())
    }
}
