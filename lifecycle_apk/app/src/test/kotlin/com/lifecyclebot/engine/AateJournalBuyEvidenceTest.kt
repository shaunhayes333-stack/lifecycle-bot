package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464.Buy
import com.lifecyclebot.engine.truth.ExecTrace9087.Leg9087
import org.junit.Assert.*
import org.junit.Test

class AateJournalBuyEvidenceTest {
    private val row = TradeJournal.JournalEntry(
        2000L, "TEST", "mint", "BUY", 1.0, 0.0, .03, 0.0, 0.0, "", "live", 0.0, 0.0, "", "MOONSHOT", "",
        .00015, 0.0, proofState = "LIVE_FINALIZED", positionId = "LIVE:mint:1:1", entryTsMs = 2000L,
        entryCostSol = .03, tokenDecimals = 6, entryDecimals = 6, entryRawQty = 900.toBigInteger(), signature9278 = "signature")
    private val cash = Buy(20000L, "live", row.positionId, row.mint, "TEST", "buy_live_tx_signature",
        .03, .000355, row.entryRawQty, 1.0, 6, 6, "MOONSHOT")
    private val leg = Leg9087("BUY", row.mint, "TEST", "MOONSHOT", 1993L, 1.0, 2L, 1900L, 100L).also {
        it.confirmedSignature9278 = row.signature9278
        it.firstDecidedMs = 1200L
        it.confirmMs = 8890L
    }
    private fun read(r: TradeJournal.JournalEntry = row, events: List<Buy>? = listOf(cash)) =
        JournalBuyEvidence(listOf(r), events, 30000L).cells(r, leg)

    @Test fun preservesEntryAndEconomicClocksAndFeeScopes() {
        val c = read()
        assertEquals(JournalBuyEvidence.columns.size, c.size)
        assertEquals(listOf("EQUALS_ENTRY", "MATCHED_RECORDED_EVENT", "20000", "11110"), c.take(4))
        assertEquals(.000355, c[5].toDouble(), 0.0)
        assertEquals(.030355, c[6].toDouble(), 1e-12)
        assertEquals("8790", c[7])
        assertEquals(.00015, row.feeSol, 0.0)
        assertEquals(-6890L, row.ts - leg.confirmMs)
    }
    @Test fun noBorrowingFromAnotherLotModeClockLaneOrUnit() {
        for (wrong in listOf(cash.copy(mode="paper"), cash.copy(mint="other"), cash.copy(positionId="another"),
            cash.copy(lane="EXPRESS"), cash.copy(atMs=1999), cash.copy(atMs=30001), cash.copy(idempotencyKey="buy_live_tx_sig"),
            cash.copy(filledQty=899.toBigInteger()), cash.copy(quantityScale=9), cash.copy(tokenDecimals=8),
            cash.copy(executedCostSol=.029), cash.copy(entryFeesSol=Double.NaN), cash.copy(entryFeesSol=-.0001))) {
            assertTrue(read(events=listOf(wrong)).drop(2).all { it.isEmpty() })
        }
        assertTrue(read(row.copy(mode="paper")).all { it.isEmpty() })
        assertTrue(read(row.copy(side="SELL")).all { it.isEmpty() })
        assertTrue(read(row.copy(proofState="")).drop(2).all { it.isEmpty() })
        assertEquals("SNAPSHOT_UNAVAILABLE", read(events=null)[1])
        assertEquals("NO_RETAINED_EVENT", read(events=emptyList())[1])
        assertEquals("AMBIGUOUS_SIGNATURE", read(events=listOf(cash, cash))[1])
        assertEquals("AMBIGUOUS_SIGNATURE", JournalBuyEvidence(listOf(row,row.copy(positionId="other")),listOf(cash),30000L).cells(row,leg)[1])
    }
    @Test fun gapsAndReversedClocksStayVisible() {
        leg.firstDecidedMs = 1901L
        assertEquals("", read()[7])
        assertEquals("-1", read(events=listOf(cash.copy(atMs=8889L)))[3])
        leg.confirmedSignature9278 = "different"
        assertEquals("", read()[3])
        assertEquals("", read()[7])
    }
    @Test fun equalTimeAndSizeDoNotCollapseSeparateSignedFills() {
        val k = JournalBuyEvidence.Companion::projectionKey
        assertNotEquals(k(row), k(row.copy(signature9278="second")))
        assertEquals(k(row), k(row.copy(ts=2020L)))
        val terminal = row.copy(side="SELL", economicEventId="economic", signature9278="sig")
        assertEquals(k(terminal), k(terminal.copy(signature9278="",ts=3000)))
        assertNotEquals(k(terminal), k(terminal.copy(economicEventId="other")))
    }
}
