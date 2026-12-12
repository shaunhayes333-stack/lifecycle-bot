package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExitReturnBasis9465 as B
import com.lifecyclebot.engine.truth.PositionExcursion8082 as X
import com.lifecyclebot.engine.truth.StopFill9441 as S
import com.lifecyclebot.engine.truth.ExecTrace9087 as E
import com.lifecyclebot.data.Trade
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** The 13 Dec BTC receipt mixed a +64 SOL-economic peak with a +229.35 raw-price return. */
class Aate9465ExitReturnBasisTest {
    private val pid = "LIVE_RECOVERED_6686:C5xph2yL6gMdxmuL:runtime"
    private val mint = "C5xph2yL6gMdxmuLGxJBkGpmuDFfyi5fqkBNhvL6pump"
    private val t = 1_800_000_000_000L
    @Before fun before() { X.clearForTest(); E.resetForTest9087(); S.resetForTest() }
    @After fun after() { X.clearForTest(); E.resetForTest9087(); S.resetForTest() }

    @Test fun btcFinalUsesItsSignedSliceEconomicsAndKeepsRawPriceReturnAvailable() {
        // The user CSV rounds SOL basis/net to six places: do not invent more precise wallet economics.
        val netPct = B.receiptNetPct(.022954, .014663, "LIVE_FINALIZED", "btc-final")
        val rawPct = B.comparableFill(B.PRICE_RETURN, netPct, .000566962984, .001867302486)
        assertEquals(229.35, rawPct, .01)
        val comparable = B.comparableFill(B.NET_SOL_ON_COST, netPct, .000566962984, .001867302486)
        assertEquals(63.88, comparable, .01)
        val ex = X.Excursion(64.0, 60.8, t, t + 1000, 100, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE")
        assertEquals("0.1", X.holdColumns9397(ex, t - 1000, comparable).last())
        // Controlled matching-unit fixture; the historical CSV did not retain the held denominator witness.
        val unit = .022954 / 1162.767280
        val row = S.row9465(listOf(t to 61.14f), t, t + 3568, ex.returnBasis9465, netPct, .000566962984, .001867302486, unit, unit)
        assertEquals(2.74, row[2], .01)
        assertEquals(3568.0, row[3], 0.0)
    }

    @Test fun partialUsesItsOwnSoldBasisWithoutAWholePositionSubstitute() {
        val netPct = B.receiptNetPct(.007651, .004582, "LIVE_FINALIZED", "btc-partial")
        assertEquals(59.89, netPct, .01)
        assertTrue(B.receiptNetPct(0.0, .004582, "LIVE_FINALIZED", "btc-partial").isNaN())
        assertTrue(B.receiptNetPct(.007651, .004582, "LIVE_UNVERIFIED", "btc-partial").isNaN())
        assertTrue(B.receiptNetPct(.007651, .004582, "LIVE_FINALIZED", "").isNaN())
        assertEquals(0.0, B.receiptNetPct(.01, 0.0, "LIVE_FINALIZED", "flat"), 0.0)
    }

    @Test fun unknownOrMixedBasisLeavesGapUnknownWhileKeepingMeasuredTriggerAndDuration() {
        for (basis in listOf(B.UNKNOWN, B.MIXED, "unrecognised")) {
            val r = S.row9465(listOf(t to -10f), t, t + 1000, basis, -12.0, 1.0, .88)
            assertEquals(-10.0, r[0], 0.0); assertTrue(r[1].isNaN()); assertTrue(r[2].isNaN()); assertEquals(1000.0, r[3], 0.0)
        }
        assertTrue(B.comparableFill(B.NET_SOL_ON_COST, Double.NaN, 1.0, .88).isNaN())
        assertEquals(-12.0, B.comparableFill(B.PRICE_RETURN, 40.0, 1.0, .88), 1e-9)
        assertEquals(900.0, B.comparableFill(B.PRICE_RETURN, 0.0, 1e-15, 1e-14), 1e-9)
    }

    @Test fun declaringOrMixingBasisNeverChangesTheAcceptedPeakLowSamplesOrPath() {
        X.observe(pid, 64.0, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t)
        X.observe(pid, 60.8, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t + 1000)
        assertEquals(B.NET_SOL_ON_COST, X.forClose(pid)!!.returnBasis9465)
        X.observe(pid, 61.14, "VERIFIED_OTHER", t + 2000, B.PRICE_RETURN)
        val ex = X.forClose(pid)!!
        assertEquals(B.MIXED, ex.returnBasis9465)
        assertEquals(64.0, ex.mfePct, 0.0); assertEquals(60.8, ex.maePct, 0.0); assertEquals(3, ex.samples)
        assertEquals(2, X.points9441(pid).size) // change-point threshold unchanged
        assertEquals("VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", ex.source)
        X.release(pid)
        assertEquals(B.MIXED, X.hold9397(pid)!!.returnBasis9465)
    }

    @Test fun actualJournalColumnsAndStatusUseTheSignedReceiptAndDoNotBorrowANearbyLeg() {
        val unit = .022954 / 1162.767280
        X.observe(pid, 61.14, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t, denominator9465 = unit)
        E.sellTrigger9087(mint, "MANUAL", t)
        E.sellStart9087(mint, "BTC", "MANUAL", .0018854366650732043, t, t)
        E.onTx9087(mint, "SELL", "SUBMIT_ATTEMPTED", "JUPITER", t + 1996, "final")
        E.onTx9087(mint, "SELL", "CONFIRMED", "JUPITER", t + 3568, "final")
        val net = B.receiptNetPct(.022954, .014663, "LIVE_FINALIZED", "final")
        val leg = E.journalLeg9278(mint, "SELL", "final")!!
        assertEquals(listOf("61.14", "2.74", "3.6"), S.columns9441(leg, pid, .000566962984, .001867302486, net, unit))
        assertEquals(listOf("61.14", "", "3.6"), S.columns9441(leg, pid, .000566962984, .001867302486))
        S.noteSell(Trade(mint = mint, positionId = pid, ts = t + 3568, sig = "final", entryPriceSnapshot = .000566962984,
            price = .001867302486, sol = .037616740, side = "SELL", mode = "live", soldCostBasisSol = .022954,
            netPnlSol = .014663, soldQtyToken = 1162.767280, proofState = "LIVE_FINALIZED", feeSol = .001)) // nonzero fee is an explicit no-double-charge counterfactual
        assertTrue("recorded net is not fee-charged again", S.statusLine().contains("profitSide{n=1 gapP50=+2.7"))
        S.noteSell(mint, pid, t + 3567, "missing-partial-signature", .000566962984, .001821193356)
        assertTrue(S.statusLine().contains("sales=2 measured=1"))
    }

    @Test fun actualExportOwnersPassReceiptBasisAndPreserveWholePositionFinalityGate() {
        val j = File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        assertTrue(j.contains("receiptNetPct9465(e), e.entryPrice, e.exitPrice"))
        assertTrue(j.contains("columns9441(leg, e.positionId, e.entryPrice, e.exitPrice, receiptNetPct9465(e), receiptUnitSol9465(e))"))
        assertTrue(j.contains("settled.economicEventId != e.economicEventId"))
        assertTrue(j.contains("settled.economicFinality != \"LIVE_FINALIZED\""))
        assertTrue(j.contains("EXACT_DURABLE_TERMINAL_REQUIRED_NO_SLICE_INFERENCE"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText().contains("StopFill9441.noteSell(tradeWithMint)"))
    }

    @Test fun oldTypeOnlyMarksDoNotProveAComparableDenominator() {
        val id = "$pid:legacy-basis-test"
        X.observe(id, 64.0, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t)
        val ex = X.forClose(id)!!
        assertEquals("UNKNOWN_HELD_DENOMINATOR", B.comparisonStatus(ex.returnBasis9465, ex.denominator9465, .00001))
        assertTrue(B.comparableVerified(ex.returnBasis9465, ex.denominator9465, .00001, 63.88, .000566962984, .001867302486).isNaN())
        assertEquals(63.88, B.receiptNetPct(.01, .006388, "LIVE_FINALIZED", "signed"), 1e-9)
    }

    @Test fun sameTypeBasisCorrectionBlanksComparisonsAndPreservesActualPeak() {
        val id = "$pid:basis-correction-test"
        // DL5's reported cost changed .051900 -> .052872; a controlled unchanged quantity makes the revision explicit.
        val initialUnit = .051900 / 1000.0; val correctedUnit = .052872 / 1000.0
        X.observe(id, 25.0, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t, denominator9465 = initialUnit)
        assertEquals("DENOMINATOR_CHANGED", B.comparisonStatus(B.NET_SOL_ON_COST, initialUnit, correctedUnit))
        assertTrue(B.comparableVerified(B.NET_SOL_ON_COST, initialUnit, correctedUnit, 20.0, 1.0, 1.2).isNaN())
        X.observe(id, 20.0, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t + 1000, denominator9465 = correctedUnit)
        val ex = X.forClose(id)!!
        assertEquals(25.0, ex.mfePct, 0.0); assertEquals(20.0, ex.maePct, 0.0); assertEquals(2, ex.samples)
        assertEquals(B.MIXED, ex.returnBasis9465); assertTrue(ex.denominator9465.isNaN())
        X.release(id)
        assertEquals(B.MIXED, X.hold9397(id)!!.returnBasis9465)
    }

    @Test fun aProportionalPartialKeepsItsUnitBasisAndRawQuantityWinsOverDisplayQuantity() {
        val id = "$pid:partial-basis-test"
        val unit = .051900 / 1000.0
        X.observe(id, 25.0, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t, denominator9465 = unit)
        X.observe(id, 20.0, "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE", t + 1000, denominator9465 = .038925 / 750.0)
        val ex = X.forClose(id)!!
        assertEquals(B.NET_SOL_ON_COST, ex.returnBasis9465)
        val receiptUnit = B.receiptUnitCost(.038925, java.math.BigInteger.valueOf(750_000_000L), 6, 999.0)
        assertEquals("MATCHED_UNIT_BASIS", B.comparisonStatus(ex.returnBasis9465, ex.denominator9465, receiptUnit))
        assertEquals(20.0, B.comparableVerified(ex.returnBasis9465, ex.denominator9465, receiptUnit, 20.0, 1.0, 1.9), 0.0)
    }
}
