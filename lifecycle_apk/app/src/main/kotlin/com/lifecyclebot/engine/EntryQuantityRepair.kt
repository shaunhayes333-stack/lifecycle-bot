package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.FillLot6386

/** A closing slice can prompt an audit. Only the opening fill supplies entry units. */
internal object EntryQuantityRepair {
    fun terminal(sale: Trade): Boolean =
        sale.mode.equals("live", true) && sale.side.equals("SELL", true) &&
            sale.mint.isNotBlank() && sale.positionId.isNotBlank() && sale.sig.isNotBlank() &&
            sale.entryTsMs > 0 && sale.ts >= sale.entryTsMs

    fun eligible(sale: Trade, buy: Trade): Boolean =
        terminal(sale) && buy.mode.equals("live", true) && buy.side.equals("BUY", true) &&
            buy.mint == sale.mint && buy.positionId == sale.positionId && buy.sig.isNotBlank() &&
            buy.sig != sale.sig && buy.entryTsMs == sale.entryTsMs &&
            buy.entryQtyToken.isFinite() && buy.entryQtyToken > 0.0

    fun verifiedQuantity(sale: Trade, buy: Trade, lot: FillLot6386): Double? {
        if (!eligible(sale, buy) || lot.mintAddress != buy.mint || lot.timestamp != buy.entryTsMs ||
            lot.confirmedBuySignature != buy.sig || lot.decimals.proofSignature != buy.sig ||
            lot.walletAddress != "AATE_PRIMARY_WALLET") return null
        val quantity = lot.entryRawQuantity.value.toBigDecimal().movePointLeft(lot.decimals.count).toDouble()
        if (!quantity.isFinite() || quantity <= 0.0) return null
        val ratio = maxOf(quantity, buy.entryQtyToken) / minOf(quantity, buy.entryQtyToken)
        return quantity.takeIf { ratio > 10.0 }
    }
}
