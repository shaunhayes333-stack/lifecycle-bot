package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.*
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Original prefix receipts must retain position ownership at the bounded-log restart boundary. */
class Aate9324CarryConsumerRestoreTest {
    private val raw = BigInteger.valueOf(1_000_000_000L)
    private val mint = "PersistedMint00000000000000000000000000000058"

    @Before fun reset() {
        EconomicEventSchema6464.resetForTest()
        CanonicalPositionAuthority6441.resetForTest()
        CanonicalLotQuantity6464.resetForTest()
        PaperAccountLedger6430.resetForTest()
        LegacyReplayIsolation6630.resetForTest()
        LaneAttributionLedger6427.resetForTest()
        PaperRetire9017.resetForTest9017()
    }

    private fun buy(id: String, at: Long = 1L, qty: BigInteger = raw, cost: Double = .001,
                    price: Double = .12, owner: String = "CRYPTO_ALT", asset: String = "CRYPTO_ALT",
                    token: String = mint, decimals: Int = 9, scale: Int = 9) = EconomicEventSchema6464.Buy(
        at, "paper", id, token, "SEED", "buy:$id:$at", cost, .000001, qty, price,
        decimals, scale, owner, asset,
    )

    private fun sell(id: String, at: Long = 2L, sold: BigInteger = raw,
                     remaining: BigInteger = BigInteger.ZERO, basis: Double = .001,
                     remainingBasis: Double = 0.0, token: String = mint) = EconomicEventSchema6464.Sell(
        at, "paper", id, token, "SEED", "sell:$id:$at", remaining.signum() > 0, sold,
        basis, basis * 1.1, .000001, basis * 1.1 - .000001, basis * .1,
        10.0, remaining, remainingBasis, .132, 120.0,
    )

    private fun legacy(qty: BigInteger = raw, cost: Double = .001) = EconomicEventSchema6464.ReplayCarry6489(
        true, -cost, cost, 0.0, 0.0, mapOf(mint to qty), mapOf(mint to cost),
        mapOf(mint to 9), mapOf(mint to 9),
    )

    private fun frame(prefixes: List<List<EconomicEventSchema6464.Event>> = emptyList(),
                      suffix: List<EconomicEventSchema6464.Event> = emptyList(),
                      legacy: EconomicEventSchema6464.ReplayCarry6489 = EconomicEventSchema6464.ReplayCarry6489())
        : EconomicEventSchema6464.ReplayFrame9324 {
        val lots = prefixes.map { requireNotNull(CarryLot9324.fromEvents(it)) }.associateBy { it.positionId }
        val quantities = legacy.perMintQty.toMutableMap()
        val costs = legacy.perMintCostSol.toMutableMap()
        lots.values.forEach {
            quantities[it.mint] = (quantities[it.mint] ?: BigInteger.ZERO) + it.remainingQtyRaw
            costs[it.mint] = (costs[it.mint] ?: 0.0) + it.remainingCostBasisSol
        }
        val total = legacy.copy(established = true, openCostSol = legacy.openCostSol + lots.values.sumOf { it.remainingCostBasisSol },
            perMintQty = quantities, perMintCostSol = costs)
        return EconomicEventSchema6464.ReplayFrame9324(1L, suffix, total, lots, legacy,
            legacy.perMintQty.isEmpty(), if (legacy.perMintQty.isEmpty()) "EXACT_PREFIX" else "LEGACY_UNATTRIBUTED")
    }

    private fun restore(frame: EconomicEventSchema6464.ReplayFrame9324) {
        CanonicalPositionAuthority6441.rebuildPaperFromEvents6486(frame.events, frame)
        CanonicalLotQuantity6464.rebuildPaperFromEvents6486(frame.events, frame)
    }

    private fun position(id: String) = requireNotNull(CanonicalPositionAuthority6441.getPosition(id))

    @Test fun seed58_closed_pair_split_at_prefix_boundary_stays_closed() {
        val id = "persisted-position-58"
        // Exact closed pair from the unchanged 9323 CI seed, including its original receipt clocks and keys.
        val originalBuy = buy(id, 1_777_071_600_116L).copy(symbol = "P58", idempotencyKey = "seed_buy_58")
        val originalSell = sell(id, 1_777_071_600_117L).copy(symbol = "P58", idempotencyKey = "seed_sell_58",
            grossProceedsSol = .0011, netProceedsSol = .001099, realizedPnlSol = .0001)
        restore(frame(listOf(listOf(originalBuy)), listOf(originalSell)))
        assertEquals(CanonicalPositionAuthority6441.Lifecycle.CLOSED, position(id).lifecycle)
        assertEquals(BigInteger.ZERO, position(id).remainingQtyRaw)
        assertEquals(BigInteger.ZERO, CanonicalLotQuantity6464.sellable(id))
        assertTrue(CanonicalPositionAuthority6441.openPositions().isEmpty())
        assertTrue(CanonicalLotQuantity6464.statusLine().contains("invariantViolations=0"))
    }

    @Test fun prefix_partial_then_suffix_partial_keeps_original_quantity_cost_and_fees() {
        val first = sell("A", 2, raw / BigInteger.valueOf(4), raw * BigInteger.valueOf(3) / BigInteger.valueOf(4), .00025, .00075)
        val second = sell("A", 3, raw / BigInteger.valueOf(4), raw / BigInteger.TWO, .00025, .0005)
        restore(frame(listOf(listOf(buy("A"), first)), listOf(second)))
        val p = position("A")
        assertEquals(raw, p.originalQtyRaw)
        assertEquals(raw / BigInteger.TWO, p.remainingQtyRaw)
        assertEquals(p.remainingQtyRaw, CanonicalLotQuantity6464.sellable("A"))
        assertEquals(.001, p.entryCostSol, 1e-12)
        assertEquals(.0005, p.soldCostBasisSol, 1e-12)
        assertEquals(.00005, p.realizedPnlSol, 1e-12)
        assertEquals(.000003, p.feesSol, 1e-12)
    }

    @Test fun additional_fill_after_prefix_partial_preserves_original_open_and_owner() {
        val first = buy("A", 10, owner = "CORE", asset = "SOLANA_TOKEN")
        val partial = sell("A", 11, raw / BigInteger.TWO, raw / BigInteger.TWO, .0005, .0005)
        val extra = buy("A", 12, raw, .002, .24, "OTHER", "CRYPTO_ALT")
        restore(frame(listOf(listOf(first, partial, extra))))
        val p = position("A")
        assertEquals(raw * BigInteger.TWO, p.originalQtyRaw)
        assertEquals(raw * BigInteger.valueOf(3) / BigInteger.TWO, p.remainingQtyRaw)
        assertEquals(p.remainingQtyRaw, CanonicalLotQuantity6464.sellable("A"))
        assertEquals(.003, p.entryCostSol, 1e-12)
        assertEquals(10L, p.openedAtMs)
        assertEquals("CORE", p.lane)
        assertEquals(com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN, p.assetClass)
        assertEquals(.12, p.entryPriceUsd, 0.0)
    }

    @Test fun terminal_then_same_mint_reentry_keeps_new_position_separate() {
        restore(frame(listOf(listOf(buy("A"))), listOf(buy("B", 3, raw * BigInteger.TWO, .002, owner = "MOONSHOT"), sell("A"))))
        val rows = CanonicalPositionAuthority6441.openPositions()
        assertEquals(listOf("B"), rows.map { it.positionId })
        assertEquals(raw * BigInteger.TWO, position("B").remainingQtyRaw)
        assertEquals(.002, position("B").entryCostSol, 1e-12)
        assertEquals("MOONSHOT", position("B").lane)
        assertEquals(BigInteger.ZERO, CanonicalLotQuantity6464.sellable("A"))
        assertEquals(raw * BigInteger.TWO, CanonicalLotQuantity6464.sellable("B"))
    }

    @Test fun two_exact_same_mint_positions_do_not_share_sell_ownership() {
        restore(frame(listOf(listOf(buy("A")), listOf(buy("B", 2, raw * BigInteger.TWO, .002))), listOf(sell("A", 3))))
        assertEquals(BigInteger.ZERO, position("A").remainingQtyRaw)
        assertEquals(raw * BigInteger.TWO, position("B").remainingQtyRaw)
        assertEquals(raw * BigInteger.TWO, CanonicalLotQuantity6464.sellable("B"))
        assertEquals(.002, position("B").entryCostSol, 1e-12)
    }

    @Test fun prefix_storage_boundary_precedes_earlier_clock_suffix() {
        restore(frame(listOf(listOf(buy("A", 20))), listOf(sell("A", 10))))
        assertEquals(CanonicalPositionAuthority6441.Lifecycle.CLOSED, position("A").lifecycle)
        assertEquals(BigInteger.ZERO, CanonicalLotQuantity6464.sellable("A"))
        assertTrue(CanonicalPositionAuthority6441.openPositions().isEmpty())
    }

    @Test fun unknown_price_and_metadata_decimals_remain_unknown() {
        restore(frame(listOf(listOf(buy("A", price = 0.0, decimals = -1, scale = 9)))))
        val p = position("A")
        assertEquals(0.0, p.entryPriceUsd, 0.0)
        assertEquals(-1, p.tokenDecimals)
        assertEquals(9, p.quantityScale)
        assertEquals(raw, p.remainingQtyRaw)
        assertEquals("REPLAY_CARRY_NO_USD_BASIS_6541", p.entryPriceSource)
        assertEquals(CanonicalPositionAuthority6441.Lifecycle.OPEN, p.lifecycle)
    }

    @Test fun original_unit_mismatch_is_quarantined_when_it_moves_to_prefix() {
        val actualMint = "So11111111111111111111111111111111111111112"
        restore(frame(listOf(listOf(buy("A", price = .001, token = actualMint, asset = "SOLANA_TOKEN")))))
        val p = position("A")
        assertEquals(CanonicalPositionAuthority6441.Lifecycle.QUARANTINED, p.lifecycle)
        assertEquals("LEGACY_SOL_PER_TOKEN_QUARANTINED_6630", p.quarantineReason)
        assertEquals(0.0, p.entryPriceUsd, 0.0)
        assertTrue(CanonicalPositionAuthority6441.openPositions().isEmpty())
    }

    @Test fun unmatched_suffix_sell_cannot_consume_legacy_same_mint_exposure() {
        restore(frame(suffix = listOf(sell("unidentified")), legacy = legacy()))
        val p = CanonicalPositionAuthority6441.openPositions().single()
        assertEquals("PAPER:CARRY6492:$mint", p.positionId)
        assertEquals(raw, p.remainingQtyRaw)
        assertEquals(.001, p.entryCostSol, 1e-12)
        assertEquals(raw, CanonicalLotQuantity6464.sellable(p.positionId))
        assertEquals(BigInteger.ZERO, CanonicalLotQuantity6464.sellable("unidentified"))
    }

    @Test fun legacy_exposure_and_exact_same_mint_lot_remain_separate_without_refund() {
        PaperAccountLedger6430.initialize(5.0)
        restore(frame(listOf(listOf(buy("A", owner = "PROJECT_SNIPER"))), legacy = legacy(raw * BigInteger.TWO, .002)))
        val rows = CanonicalPositionAuthority6441.openPositions()
        assertEquals(2, rows.size)
        assertEquals(raw, position("A").remainingQtyRaw)
        val unknown = rows.single { it.positionId != "A" }
        assertEquals(raw * BigInteger.TWO, unknown.remainingQtyRaw)
        assertEquals("UNRESOLVED_OWNER_6741", unknown.lane)
        assertEquals(0.0, unknown.entryPriceUsd, 0.0)
        assertTrue(unknown.entryPriceSource.contains("LEGACY_UNATTRIBUTED_CARRY_9324"))
        assertEquals(.003, rows.sumOf { it.entryCostSol - it.soldCostBasisSol }, 1e-12)
        val before = PaperAccountLedger6430.cashSol()
        val repair = CanonicalPaperTransaction6486.refundDuplicateActiveMintLots6490()
        assertEquals(0, repair.refundedLots)
        assertEquals(0.0, repair.refundedBasisSol, 0.0)
        assertEquals(before, PaperAccountLedger6430.cashSol(), 0.0)
        assertEquals(2, CanonicalPositionAuthority6441.openPositions().size)
        assertEquals(raw, CanonicalLotQuantity6464.sellable("A"))
        assertEquals(raw * BigInteger.TWO, CanonicalLotQuantity6464.sellable(unknown.positionId))
    }

    @Test fun historical_synthetic_id_collision_does_not_overwrite_exact_or_legacy() {
        val historicalId = "PAPER:CARRY6492:$mint"
        restore(frame(listOf(listOf(buy(historicalId))), legacy = legacy(raw * BigInteger.TWO, .002)))
        assertEquals(raw, position(historicalId).remainingQtyRaw)
        val other = CanonicalPositionAuthority6441.openPositions().single { it.positionId != historicalId }
        assertEquals(raw * BigInteger.TWO, other.remainingQtyRaw)
        assertTrue(other.positionId.startsWith("$historicalId:UNATTRIBUTED9324:"))
        assertEquals(raw, CanonicalLotQuantity6464.sellable(historicalId))
        assertEquals(raw * BigInteger.TWO, CanonicalLotQuantity6464.sellable(other.positionId))
    }

    @Test fun repeat_rebuild_is_idempotent_and_disappeared_prefix_lot_is_removed() {
        val open = frame(listOf(listOf(buy("A"))))
        restore(open)
        restore(open)
        assertEquals(raw, position("A").remainingQtyRaw)
        assertEquals(raw, CanonicalLotQuantity6464.sellable("A"))
        restore(frame())
        assertTrue(CanonicalPositionAuthority6441.openPositions().isEmpty())
        assertEquals(BigInteger.ZERO, CanonicalLotQuantity6464.sellable("A"))
    }

    @Test fun retained_whole_pair_and_same_mint_reentry_preserve_existing_suffix_semantics() {
        restore(frame(suffix = listOf(buy("B", 3, raw * BigInteger.TWO, .002), sell("A"), buy("A"))))
        assertEquals(CanonicalPositionAuthority6441.Lifecycle.CLOSED, position("A").lifecycle)
        assertEquals(listOf("B"), CanonicalPositionAuthority6441.openPositions().map { it.positionId })
        assertEquals(raw * BigInteger.TWO, CanonicalLotQuantity6464.sellable("B"))
    }
}
