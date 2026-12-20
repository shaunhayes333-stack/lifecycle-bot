package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade

/** Journal enrichment is observational. Never attach the newest entry just because it shares a mint. */
internal object LiveJournalParent {
    fun isSale(t: Trade) = t.mode.equals("live", true) &&
        (t.side.equals("SELL", true) || t.side.equals("PARTIAL_SELL", true))

    fun matching(sale: Trade, candidate: Trade?): Trade? {
        if (!isSale(sale)) return candidate
        val buy = candidate ?: return null
        if (!buy.side.equals("BUY", true) || !buy.mode.equals("live", true)) return null
        if (sale.positionId.isBlank() || buy.positionId != sale.positionId ||
            sale.mint.isBlank() || buy.mint != sale.mint || buy.ts <= 0L || buy.ts > sale.ts) return null
        if (sale.entryTsMs > 0 && buy.entryTsMs > 0 && sale.entryTsMs != buy.entryTsMs) return null
        if (buy.entryTsMs > sale.ts || sale.entryTsMs > sale.ts) return null
        if (sale.entryRawQty.signum() > 0 && buy.entryRawQty.signum() > 0 && sale.entryRawQty != buy.entryRawQty) return null
        if (sale.tokenDecimals >= 0 && buy.tokenDecimals >= 0 && sale.tokenDecimals != buy.tokenDecimals) return null
        if (sale.entryCostSol > 0.0 && buy.entryCostSol > 0.0 &&
            kotlin.math.abs(sale.entryCostSol - buy.entryCostSol) > 1e-9) return null
        return buy
    }

    /** A terminal after partials may sell only the remainder. Missing quantity stays unknown. */
    fun consumed(t: Trade): Double {
        if (t.canonicalConsumedRaw.signum() <= 0 || t.tokenDecimals !in 0..18) return 0.0
        return t.canonicalConsumedRaw.toBigDecimal().movePointLeft(t.tokenDecimals).toDouble()
            .takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }
}
