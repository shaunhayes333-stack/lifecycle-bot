package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as Events
import com.lifecyclebot.engine.truth.ExecTrace9087.Leg9087
import kotlin.math.abs

/** One read-only index per export. A journal BUY can carry the opening clock and
 * app charge even when its economic event has a different time and fee basis.
 * Do not rewrite either source or turn the difference into an inferred debit. */
internal class JournalBuyEvidence(rows: List<TradeJournal.JournalEntry>, events: List<Events.Event>?, private val asOf: Long) {
    companion object {
        // The upstream journal distinguishes signatures. Never merge distinct signed
        // transactions at export just because their timestamps and sizes coincide.
        fun projectionKey(e: TradeJournal.JournalEntry): String {
            return if (e.economicEventId.isNotBlank()) {
                "EVT|${e.positionId}|${e.economicEventId}"
            } else if (e.signature9278.isNotBlank()) {
                "SIG|${e.mode}|${e.mint}|${e.positionId}|${e.side}|${e.signature9278}"
            } else {
                "RAW|${e.mode}|${e.positionId}|${e.mint}|${e.side}|${e.ts}|${e.soldQtyToken}|" +
                    "${e.grossProceedsSol}|${e.soldCostBasisSol}|${e.reason}|${e.solAmount}|${e.entryRawQty}|${e.canonicalConsumedRaw}"
            }
        }

        val columns = listOf("BUY Journal Clock Relation", "BUY Cash Evidence", "BUY Cash Event At (ms)",
            "BUY Cash Event Minus Confirmation (ms)", "BUY Cash Principal (SOL)", "BUY Cash Recorded Fees (SOL)",
            "BUY Cash Principal Plus Fees (SOL)", "BUY Heard To Confirmation (ms)")
    }

    private val requested = HashSet<String>()
    private val conflicts = HashSet<String>()
    private val matched = HashMap<String, Events.Buy>()
    private val available = events != null

    init {
        for (row in rows) {
            if (!row.mode.equals("live", true) || !row.side.equals("buy", true)) continue
            val sig = row.signature9278
            if (sig.isNotBlank() && !requested.add(sig)) conflicts.add(sig)
        }
        if (requested.isNotEmpty() && events != null) for (event in events) {
            if (event !is Events.Buy || event.mode != "live" || !event.idempotencyKey.startsWith("buy_live_tx_")) continue
            val sig = event.idempotencyKey.removePrefix("buy_live_tx_")
            if (sig in requested && matched.put(sig, event) != null) conflicts.add(sig)
        }
    }

    fun cells(row: TradeJournal.JournalEntry, trace: Leg9087?): List<String> {
        if (!row.mode.equals("live", true) || !row.side.equals("buy", true)) return List(columns.size) { "" }
        val sig = row.signature9278
        val relation = when {
            row.ts <= 0 || row.entryTsMs <= 0 -> "UNKNOWN"
            row.ts == row.entryTsMs -> "EQUALS_ENTRY"
            else -> "DIFFERS_FROM_ENTRY"
        }
        fun missing(state: String) = listOf(relation, state) + List(columns.size - 2) { "" }
        if (sig.isBlank() || sig != sig.trim() || row.proofState != "LIVE_FINALIZED") return missing("NO_FINAL_SIGNATURE")
        if (sig in conflicts) return missing("AMBIGUOUS_SIGNATURE")
        if (!available) return missing("SNAPSHOT_UNAVAILABLE")
        val buy = matched[sig] ?: return missing("NO_RETAINED_EVENT")
        if (row.positionId.isBlank() || buy.positionId != row.positionId || row.mint.isBlank() || buy.mint != row.mint ||
            row.tradingMode.isBlank() || buy.lane != row.tradingMode || row.entryTsMs <= 0L ||
            buy.atMs !in row.entryTsMs..asOf) return missing("IDENTITY_OR_CLOCK_CONFLICT")
        val spend = buy.executedCostSol + buy.entryFeesSol
        if (row.tokenDecimals !in 0..18 || buy.tokenDecimals != row.tokenDecimals || buy.quantityScale != row.tokenDecimals ||
            row.entryRawQty.signum() <= 0 || buy.filledQty != row.entryRawQty ||
            !row.entryCostSol.isFinite() || row.entryCostSol <= 0 || !row.solAmount.isFinite() || row.solAmount <= 0 ||
            !spend.isFinite() || buy.executedCostSol <= 0 || buy.entryFeesSol < 0 ||
            abs(row.entryCostSol - buy.executedCostSol) > 1e-9 || abs(row.solAmount - buy.executedCostSol) > 1e-9)
            return missing("BASIS_CONFLICT")
        val leg = trace?.takeIf { it.side == "BUY" && it.mint == row.mint && it.confirmedSignature9278 == sig &&
            it.matchesJournal(row.positionId, row.entryTsMs) && it.confirmMs in 1L..asOf }
        val heardSpan = leg?.takeIf { it.heardMs in 1L..it.firstDecidedMs && it.firstDecidedMs <= it.decidedMs &&
            it.decidedMs <= it.callMs && it.callMs <= it.confirmMs }?.let { it.confirmMs - it.heardMs }
        return listOf(relation, "MATCHED_RECORDED_EVENT", buy.atMs.toString(),
            leg?.let { (buy.atMs - it.confirmMs).toString() }.orEmpty(), buy.executedCostSol.toString(),
            buy.entryFeesSol.toString(), spend.toString(), heardSpan?.toString().orEmpty())
    }
}
