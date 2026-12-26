package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Trade
import java.util.Collections

/** A shutdown sale can race a delayed paper journal write. Economic IDs and timestamps
 * stay intact. Only the order in this private, timestamp-sorted replay is affected. */
internal object PaperReceiptOrder9751 {
    fun restore(rows: MutableList<Trade>): Set<String> {
        // Reuse the native BUY index for the 6697 legacy projection exclusion.
        val nativeBuys = HashMap<String, Int>()
        for ((i, t) in rows.withIndex()) {
            if (t.mode.equals("paper", true) && t.side.equals("BUY", true) && t.positionId.isNotBlank() &&
                !t.reason.contains("CROSS_ASSET_CANONICAL_OPEN_6659", ignoreCase = true)) {
                nativeBuys[t.positionId] = i
            }
        }
        // Extra counts only on a proved inversion. Never guess which top-up,
        // partial, adjustment or duplicated receipt belongs to the sale.
        var counts: Map<String, Int>? = null
        for (i in rows.indices) {
            val sale = rows[i]
            if (!sale.side.equals("SELL", true) || !sale.mode.equals("paper", true)) continue
            val j = nativeBuys[sale.positionId] ?: continue
            if (j <= i || !sameLot(rows[j], sale)) continue
            val sizes = counts ?: rows.asSequence().filter { it.mode.equals("paper", true) }
                .groupingBy { it.positionId }.eachCount().also { counts = it }
            if (sizes[sale.positionId] == 2) Collections.swap(rows, i, j)
        }
        return nativeBuys.keys
    }

    private fun sameLot(buy: Trade, sale: Trade): Boolean {
        val pid = sale.positionId
        if (buy.mint.isBlank() || buy.mint != sale.mint || !pid.startsWith("PAPER:${buy.mint}:")) return false
        val prefix = "paper_full_${pid}_"
        if (!sale.economicEventId.startsWith(prefix) || buy.economicEventId.isBlank() ||
            buy.economicEventId == sale.economicEventId) return false
        val opened = sale.economicEventId.removePrefix(prefix).toLongOrNull() ?: return false
        if (opened !in 1L..sale.ts || sale.ts > buy.ts) return false
        return buy.entryRawQty.signum() > 0 && buy.entryRawQty == sale.canonicalConsumedRaw &&
            sale.remainingRawQty.signum() == 0 && buy.tokenDecimals in 0..18 &&
            buy.tokenDecimals == sale.tokenDecimals && buy.sol.isFinite() && buy.sol > 0.0 &&
            buy.sol == sale.soldCostBasisSol && buy.feeSol.isFinite() && buy.feeSol >= 0.0
    }
}
