package com.lifecyclebot.engine.truth

import kotlin.math.abs

/** Export-local bridge between a chain receipt and the finalizer's generation-specific terminal.
 * Never computes whole P&L. Only the separate durable LIVE_FINALIZED record can supply that number. */
internal class JournalTerminal9496(events: List<EconomicEventSchema6464.Event>, requested: Set<String>) {
    private val signed = HashMap<String, EconomicEventSchema6464.Sell?>()
    private val terminals = HashSet<String>()
    private val ambiguous = HashSet<String>()

    init {
        for (sale in events) {
            if (sale !is EconomicEventSchema6464.Sell || sale.mode != "live") continue
            if (!sale.partial && !terminals.add(sale.positionId)) ambiguous.add(sale.positionId)
            val sig = sale.confirmedSignature8422
            if (sig.isNotBlank() && sig in requested) signed[sig] = if (signed.containsKey(sig)) null else sale
        }
    }

    fun matches(row: JournalReceiptCoverage9465.Slice, gross: Double, durableKey: String): Boolean {
        val scope = row.scope
        val sale = signed[row.signature] ?: return false
        if (row.side != "SELL" || row.proof != "LIVE_FINALIZED" || scope.mode != "LIVE" ||
            scope.mint.isBlank() || scope.positionId.isBlank() || scope.positionId in ambiguous ||
            scope.entryAtMs <= 0L || row.atMs < scope.entryAtMs || sale.atMs < scope.entryAtMs ||
            sale.mint != scope.mint || sale.positionId != scope.positionId || sale.partial || sale.basisDerived8418 ||
            sale.idempotencyKey != durableKey || durableKey != "live|${scope.positionId}|${scope.entryAtMs}|FULL_CLOSE" ||
            row.eventId != "CHAIN_SELL_8422|${scope.mint}|${row.signature}") return false
        return row.decimals in 0..18 && row.consumedRaw.signum() > 0 && row.originalRaw >= row.consumedRaw &&
            row.remainingRaw.signum() == 0 && sale.remainingQty.signum() == 0 && sale.soldQty == row.consumedRaw &&
            sale.remainingCostBasisSol == 0.0 && row.netSol.isFinite() && gross.isFinite() && gross >= 0.0 &&
            row.soldCostSol.isFinite() && row.soldCostSol > 0.0 && sale.allocatedCostBasisSol > 0.0 &&
            sale.grossProceedsSol >= 0.0 && abs(gross - sale.grossProceedsSol) <= 1e-12 &&
            abs(row.soldCostSol - sale.allocatedCostBasisSol) <= 1e-12
    }
}
