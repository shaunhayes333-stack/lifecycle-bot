package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPaperReplay6464 as Replay
import com.lifecyclebot.engine.truth.CarryLot9324
import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as Events
import java.io.File
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class Aate9324CanonicalPrefixReplayTest {
    @After fun cleanup() { Replay.resetForTest() }

    private fun raw(n: Long) = BigInteger.valueOf(n)
    private fun buy(id: String, qty: Long, cost: Double, fee: Double = 0.0, mint: String = "same-mint") =
        Events.Buy(1L, "paper", id, mint, "LOT", "buy:$id", cost, fee, raw(qty), 0.12,
            tokenDecimals = 9, quantityScale = 9, lane = "CRYPTO_ALT", assetClassTag = "CRYPTO_ALT")
    private fun sell(id: String, qty: Long, basis: Double, gross: Double, fee: Double = 0.0,
                     remaining: Long = 0, remainingCost: Double = 0.0, key: String = "sell:$id", mint: String = "same-mint") =
        Events.Sell(3L, "paper", id, mint, "LOT", key, remaining > 0, raw(qty), basis, gross, fee,
            gross - fee, gross - basis, (gross - basis) / basis * 100.0, raw(remaining), remainingCost)
    private fun lot(vararg events: Events.Event) = requireNotNull(CarryLot9324.fromEvents(events.toList()))
    private fun carry(cash: Double, open: Double, realized: Double = 0.0, fees: Double = 0.0,
                      qty: Long, cost: Double = open) = Events.ReplayCarry6489(true, cash, open, realized, fees,
        mapOf("same-mint" to raw(qty)), mapOf("same-mint" to cost))
    private fun frame(carry: Events.ReplayCarry6489, lots: List<CarryLot9324>, suffix: List<Events.Event>,
                      legacy: Events.ReplayCarry6489 = Events.ReplayCarry6489(), complete: Boolean = true) =
        Events.ReplayFrame9324(version = 41L, events = suffix.asReversed(), carry = carry,
            exactLots = lots.associateBy { it.positionId }, legacyUnattributed = legacy,
            provenanceComplete = complete, provenanceReason = if (complete) "EXACT" else "LEGACY_UNATTRIBUTED")

    @Test fun aTerminalSuffixClosesOnlyItsExactPrefixLotAmongSameMintPositions() {
        val result = Replay.replayFrame9324(10.0, frame(carry(-3.0, 3.0, qty = 300),
            listOf(lot(buy("first", 100, 1.0)), lot(buy("second", 200, 2.0))),
            listOf(sell("first", 100, 1.0, 1.2, 0.01))))
        assertEquals(8.19, result.cashSol, 1e-9)
        assertEquals(2.0, result.openCostBasisSol, 1e-9)
        assertEquals(0.2, result.realizedPnlSol, 1e-9)
        assertEquals(0.01, result.feesSol, 1e-9)
        assertEquals(raw(200), result.perMintRemainingQty["same-mint"])
        assertEquals(0.0, result.perPositionRemainingCostSol7474["first"]!!, 1e-9)
        assertEquals(2.0, result.perPositionRemainingCostSol7474["second"]!!, 1e-9)
        assertEquals(1, result.fullSells); assertEquals(0, result.invalidRowsQuarantined)
        assertEquals(41L, result.eventVersion); assertTrue(result.provenanceComplete9324)
    }

    @Test fun aPrefixPartialAndSuffixFinalCountAllMoneyAndFeesExactlyOnce() {
        val prefixPartial = sell("first", 40, 0.4, 0.5, 0.005, 60, 0.6, "partial:first")
        val result = Replay.replayFrame9324(10.0, frame(carry(-2.535, 2.6, 0.1, 0.035, 260),
            listOf(lot(buy("first", 100, 1.0, 0.01), prefixPartial), lot(buy("second", 200, 2.0, 0.02))),
            listOf(sell("first", 60, 0.6, 0.7, 0.007))))
        assertEquals(8.158, result.cashSol, 1e-9)
        assertEquals(2.0, result.openCostBasisSol, 1e-9)
        assertEquals(0.2, result.realizedPnlSol, 1e-9)
        assertEquals(0.042, result.feesSol, 1e-9)
        assertEquals(10.0 + result.realizedPnlSol - result.feesSol, result.equityShadowSol, 1e-9)
        assertEquals(raw(200), result.perMintRemainingQty["same-mint"])
        assertTrue(result.provenanceComplete9324)
    }

    @Test fun anUnmatchedLegacySellRetainsItsMoneyAndUnresolvedInventoryWithoutClaimingParity() {
        val legacy = carry(-1.0, 1.0, qty = 100)
        val result = Replay.replayFrame9324(10.0, frame(legacy, emptyList(),
            listOf(sell("unmatched", 100, 1.0, 1.2, 0.01)), legacy, complete = false))
        assertEquals(10.19, result.cashSol, 1e-9)
        assertEquals(0.2, result.realizedPnlSol, 1e-9)
        assertEquals(0.01, result.feesSol, 1e-9)
        assertEquals(0.0, result.openCostBasisSol, 1e-9)
        assertEquals(raw(100), result.perMintRemainingQty["same-mint"])
        assertEquals(1.0, result.perMintRemainingCostSol["same-mint"]!!, 1e-9)
        assertTrue(result.perPositionRemainingCostSol7474.isEmpty())
        assertFalse(result.provenanceComplete9324)
        assertEquals(1, result.unattributedSells9324)
        assertTrue(result.provenanceReason9324.contains("UNATTRIBUTED_SELL:unmatched"))
    }

    @Test fun aSameMintReentryAndAnUnmatchedSellCannotConsumeTheCarriedPosition() {
        val result = Replay.replayFrame9324(10.0, frame(carry(-1.0, 1.0, qty = 100),
            listOf(lot(buy("old", 100, 1.0))), listOf(buy("reentry", 200, 2.0),
                sell("unknown", 100, 1.0, 1.2), sell("reentry", 200, 2.0, 2.2))))
        assertEquals(10.4, result.cashSol, 1e-9)
        assertEquals(raw(100), result.perMintRemainingQty["same-mint"])
        assertEquals(1.0, result.perPositionRemainingCostSol7474["old"]!!, 1e-9)
        assertEquals(0.0, result.perPositionRemainingCostSol7474["reentry"]!!, 1e-9)
        assertFalse(result.provenanceComplete9324); assertEquals(1, result.unattributedSells9324)
    }

    @Test fun partialAndTerminalSuffixesKeepTwoCarriedLotsSeparate() {
        val result = Replay.replayFrame9324(10.0, frame(carry(-3.0, 3.0, qty = 300),
            listOf(lot(buy("first", 100, 1.0)), lot(buy("second", 200, 2.0))),
            listOf(sell("first", 40, 0.4, 0.5, 0.005, 60, 0.6, "partial:first"),
                sell("second", 200, 2.0, 2.2, 0.02))))
        assertEquals(9.675, result.cashSol, 1e-9)
        assertEquals(0.6, result.openCostBasisSol, 1e-9)
        assertEquals(0.3, result.realizedPnlSol, 1e-9)
        assertEquals(0.025, result.feesSol, 1e-9)
        assertEquals(raw(60), result.perMintRemainingQty["same-mint"])
        assertEquals(0.6, result.perPositionRemainingCostSol7474["first"]!!, 1e-9)
        assertEquals(1, result.partialSells); assertEquals(1, result.fullSells)
        assertTrue(result.provenanceComplete9324)
    }

    @Test fun duplicateDeliveryAndWrongMintKeepTheirExistingReceiptGuards() {
        val prefix = carry(-1.0, 1.0, qty = 100)
        val lots = listOf(lot(buy("first", 100, 1.0)))
        val terminal = sell("first", 100, 1.0, 1.2)
        val once = Replay.replayFrame9324(10.0, frame(prefix, lots, listOf(terminal, terminal)))
        assertEquals(10.2, once.cashSol, 1e-9)
        assertEquals(1, once.duplicateDiscarded); assertEquals(1, once.fullSells)
        val mismatch = Replay.replayFrame9324(10.0, frame(prefix, lots, listOf(terminal.copy(mint = "other"))))
        assertEquals(9.0, mismatch.cashSol, 1e-9)
        assertEquals(1, mismatch.invalidRowsQuarantined); assertEquals(raw(100), mismatch.perMintRemainingQty["same-mint"])
    }

    @Test fun theExistingTerminalDustAndOversellBoundariesStillApplyToExactPrefixLots() {
        val prefix = carry(-1.0, 1.0, qty = 100)
        val lots = listOf(lot(buy("first", 100, 1.0)))
        val accepted = Replay.replayFrame9324(10.0, frame(prefix, lots, listOf(sell("first", 98, 1.0, 1.2))))
        assertEquals(10.2, accepted.cashSol, 1e-9); assertEquals(raw(0), accepted.perMintRemainingQty["same-mint"])
        for (qty in listOf(97L, 101L)) {
            val refused = Replay.replayFrame9324(10.0, frame(prefix, lots, listOf(sell("first", qty, 1.0, 1.2))))
            assertEquals(9.0, refused.cashSol, 1e-9); assertEquals(1, refused.invalidRowsQuarantined)
        }
    }

    @Test fun incompleteAttributionCannotSupplyACleanCanonicalProofWithZeroDeltas() {
        @Suppress("UNCHECKED_CAST")
        val parity = Replay::class.java.getDeclaredField("lastParity").apply { isAccessible = true }
            .get(Replay) as AtomicReference<Replay.Parity?>
        val incomplete = Replay.Parity(0.0, 0.0, 0.0, 0, 0, 0,
            provenanceComplete9324 = false, provenanceReason9324 = "LEGACY_UNATTRIBUTED")
        parity.set(incomplete)
        assertSame(incomplete, Replay.lastParity())
        assertFalse(Replay.lastParity()!!.provenanceComplete9324)
        assertTrue(Replay.statusLine().contains("provenanceComplete9324=false"))
        for (name in listOf("ForensicReconciliation6635", "JournalEconomicReplay6619")) {
            val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/$name.kt").readText()
            assertTrue(source.contains("p != null && p.provenanceComplete9324 && !p.revisionRaceObserved &&"))
        }
        parity.set(incomplete.copy(provenanceComplete9324 = true, provenanceReason9324 = "EXACT"))
        assertNotNull(Replay.lastParity())
    }

    @Test fun anUnavailableFrameRemainsExplicitlyIncomplete() {
        val result = Replay.replayFrame9324(10.0, null)
        assertFalse(result.provenanceComplete9324)
        assertEquals("FRAME_UNAVAILABLE", result.provenanceReason9324)
        assertTrue(result.perPositionRemainingCostSol7474.isEmpty())
    }

    @Test fun thePublicReplayCapturesOneFrameAndIncompleteCarryCannotHealOrMigrate() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperReplay6464.kt").readText()
        val public = source.substringAfter("fun replay(startingCashSol: Double)").substringBefore("internal fun replayFrame9324")
        assertEquals(1, Regex("EconomicEventSchema6464\\.replayFrame9324\\(\\)").findAll(public).count())
        assertFalse(public.contains("EconomicEventSchema6464.snapshot()"))
        assertFalse(public.contains("EconomicEventSchema6464.replayCarry6489()"))
        assertFalse(public.contains("EconomicEventSchema6464.version()"))
        assertTrue(source.contains("if (!snap.provenanceComplete9324 || snap.invalidRowsQuarantined"))
        assertTrue(source.contains("if (snap.provenanceComplete9324 && carry.established"))
    }
}
