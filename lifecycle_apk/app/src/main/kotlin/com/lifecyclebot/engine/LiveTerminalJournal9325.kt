package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441

/**
 * Carries the applied terminal slice into Executor's journal fallback. Settlement already owns
 * the quantity and cost: a mutable native projection, a requested share and a latest-mint BUY
 * cannot reconstruct them after partial sales. This does not book a fee or publish an outcome.
 */
internal object LiveTerminalJournal9325 {
    fun create(
        mint: String,
        position: Position,
        proceedsSol: Double,
        exitPrice: Double,
        atMs: Long,
        reason: String,
        pnlSol: Double,
        pnlPct: Double,
        signature: String,
        feesSol: Double,
        netPnlSol: Double,
        capture: CanonicalPartialReceipt8527.Capture8527,
    ): Trade {
        // Keep the existing unproved fallback when this invocation has no matching applied
        // transition. In particular, never make raw units by multiplying a UI Double.
        val fallback = Trade(
            side = "SELL", mode = "live", sol = proceedsSol, price = exitPrice, ts = atMs,
            reason = reason, pnlSol = pnlSol, pnlPct = pnlPct, sig = signature,
            feeSol = feesSol, netPnlSol = netPnlSol,
            tradingMode = position.tradingMode, tradingModeEmoji = position.tradingModeEmoji,
            mint = mint, positionId = position.positionId, entryTsMs = position.entryTime,
            entryCostSol = position.costSol, entryQtyToken = position.qtyToken,
            soldQtyToken = position.qtyToken, remainingQtyToken = 0.0,
        )
        if (position.isPaperPosition) return fallback
        return project(fallback, capture.receipt, capture.afterPosition) ?: fallback
    }

    internal fun project(
        fallback: Trade,
        receipt: CanonicalPartialReceipt8527?,
        settled: CanonicalPositionAuthority6441.Position?,
    ): Trade? {
        if (receipt == null || settled == null || fallback.side != "SELL" || fallback.mode != "live" ||
            fallback.sig.isBlank() || fallback.positionId.isBlank() || fallback.mint.isBlank() ||
            receipt.mode != "live" || !receipt.terminal || receipt.positionId != fallback.positionId ||
            receipt.mint != fallback.mint || receipt.operationId != "SELL:${fallback.positionId}:${fallback.sig}" ||
            !receipt.belongsToHistory8527(settled) || receipt.quantityScale !in 0..18 ||
            receipt.consumedRaw.signum() <= 0 || receipt.consumedRaw > receipt.originalRaw ||
            !fallback.sol.isFinite() || fallback.sol < 0.0 ||
            !fallback.feeSol.isFinite() || fallback.feeSol < 0.0 ||
            !receipt.grossProceedsSol.isFinite() || receipt.grossProceedsSol < 0.0 ||
            !receipt.feesSol.isFinite() || receipt.feesSol < 0.0 ||
            !sameSol(fallback.sol, receipt.grossProceedsSol) ||
            fallback.feeSol > receipt.feesSol + 1e-12 ||
            !sameSol(receipt.realizedPnlSol, receipt.grossProceedsSol - receipt.soldCostSol - receipt.feesSol)) return null

        val soldQty = receipt.consumedRaw.toBigDecimal().movePointLeft(receipt.quantityScale).toDouble()
        val originalQty = receipt.originalRaw.toBigDecimal().movePointLeft(receipt.quantityScale).toDouble()
        val grossPnl = fallback.sol - receipt.soldCostSol
        return fallback.copy(
            tradingMode = settled.lane,
            proofState = "LIVE_FINALIZED",
            entryTsMs = receipt.openedAtMs,
            entryPriceSnapshot = settled.entryPriceUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
            entryCostSol = receipt.soldCostSol,
            entryQtyToken = originalQty,
            entryDecimals = settled.tokenDecimals,
            soldQtyToken = soldQty,
            remainingQtyToken = 0.0,
            entryRawQty = receipt.originalRaw,
            canonicalConsumedRaw = receipt.consumedRaw,
            remainingRawQty = receipt.remainingRaw,
            tokenDecimals = receipt.quantityScale,
            entryPriceSource = settled.entryPriceSource,
            entryPoolAddress = settled.entryPoolAddress,
            operationId = receipt.operationId,
            preQtyToken = soldQty,
            postQtyToken = 0.0,
            preCostSol = receipt.soldCostSol,
            soldCostBasisSol = receipt.soldCostSol,
            postCostSol = 0.0,
            grossProceedsSol = fallback.sol,
            economicEventId = "CHAIN_SELL_8422|${receipt.mint}|${fallback.sig}",
            pnlSol = grossPnl,
            pnlPct = grossPnl / receipt.soldCostSol * 100.0,
            // recordTrade adds the already assessed performance fee once. The immutable
            // receipt's net includes that fee, so using it here would subtract it twice.
            netPnlSol = grossPnl - fallback.feeSol,
        )
    }

    /** A signed same-position projection must not be overwritten by a later BUY of this mint. */
    internal fun hasAppliedTerminalWitness(trade: Trade): Boolean =
        trade.side == "SELL" && trade.mode == "live" && trade.proofState == "LIVE_FINALIZED" &&
            trade.positionId.isNotBlank() && trade.sig.isNotBlank() &&
            trade.operationId == "SELL:${trade.positionId}:${trade.sig}" &&
            trade.entryRawQty.signum() > 0 && trade.canonicalConsumedRaw.signum() > 0 &&
            trade.canonicalConsumedRaw <= trade.entryRawQty && trade.remainingRawQty.signum() == 0 &&
            trade.tokenDecimals in 0..18 && trade.soldCostBasisSol.isFinite() && trade.soldCostBasisSol > 0.0

    fun legacyMintFill(trade: Trade): CanonicalBuyFillRegistry.CanonicalBuyFill? =
        if (hasAppliedTerminalWitness(trade)) null else CanonicalBuyFillRegistry.get(trade.mint)

    private fun sameSol(a: Double, b: Double): Boolean = a.isFinite() && b.isFinite() &&
        kotlin.math.abs(a - b) <= maxOf(1e-12, maxOf(kotlin.math.abs(a), kotlin.math.abs(b)) * 1e-10)
}
