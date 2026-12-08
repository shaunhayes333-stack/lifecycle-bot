package com.lifecyclebot.engine.truth

import java.math.BigInteger

/**
 * Reconcile the existing 6405 auxiliary checkpoint with its recorded verified
 * receipts. This never creates a canonical position, wallet balance, proceeds or
 * learner outcome. Missing or conflicting receipts remain unknown.
 */
internal object PortfolioReceiptProjection9325 {
    data class Receipt(
        val wallet: String, val mint: String, val generation: Long, val atMs: Long,
        val kind: String, val raw: BigInteger?, val lamports: BigInteger?, val source: String, val note: String,
    )
    data class Result(val row: PortfolioStore6405.PositionRow, val reason: String) {
        val proved: Boolean get() = reason == "VERIFIED_RECEIPTS"
    }

    private val signature = Regex("(?:^|\\s)sig=([1-9A-HJ-NP-Za-km-z]{16,88})(?:\\s|$)")
    private val sellSources = setOf("SELL_TX_PARSE_OK", "PARTIAL_SELL_TX_PARSE_OK", "FULL_SELL_TX_PARSE_OK")

    fun reconcile(row: PortfolioStore6405.PositionRow, input: List<Receipt>): Result {
        fun unknown(reason: String) = Result(row, reason)
        if (row.isPaper) return unknown("PAPER_UNCHANGED")
        if (row.wallet.isBlank() || row.mint.isBlank() || row.positionGeneration <= 0L ||
            row.entryRaw.signum() <= 0 || row.entryLamports.signum() < 0 ||
            row.soldRaw.signum() < 0 || row.soldRaw > row.entryRaw) return unknown("INVALID_CHECKPOINT")
        val receipts = input.filter { it.wallet == row.wallet && it.mint == row.mint &&
            it.generation == row.positionGeneration && (it.kind == "BUY_VERIFIED" || it.kind == "SELL_VERIFIED") }
        if (receipts.isEmpty()) return unknown("RECEIPTS_MISSING")
        val bySignature = LinkedHashMap<String, Receipt>()
        for (r in receipts) {
            if (r.raw == null || r.raw.signum() <= 0 || r.lamports == null || r.lamports.signum() < 0 || r.atMs <= 0L)
                return unknown("INVALID_RECEIPT")
            if ((r.kind == "BUY_VERIFIED" && r.source != "LIVE_BUY_LANDED") ||
                (r.kind == "SELL_VERIFIED" && r.source !in sellSources)) return unknown("RECEIPT_SOURCE_UNPROVEN")
            val sig = signature.find(r.note)?.groupValues?.get(1) ?: return unknown("RECEIPT_ID_MISSING")
            // Older rows retained only a signature prefix. Never count a replay
            // with the full signature as a second fill; a conflicting prefix is
            // ambiguous and must not alter the checkpoint.
            val prior = bySignature.entries.firstOrNull { it.key.startsWith(sig) || sig.startsWith(it.key) }
            if (prior != null) {
                if (prior.value.kind != r.kind || prior.value.raw != r.raw || prior.value.lamports != r.lamports)
                    return unknown("RECEIPT_ID_CONFLICT")
                continue
            }
            bySignature[sig] = r
        }
        val buy = bySignature.values.filter { it.kind == "BUY_VERIFIED" }.singleOrNull()
            ?: return unknown("BUY_RECEIPT_AMBIGUOUS")
        if (buy.raw != row.entryRaw || buy.lamports != row.entryLamports) return unknown("ENTRY_BASIS_MISMATCH")
        val sales = bySignature.values.filter { it.kind == "SELL_VERIFIED" }
        // ts_ms is this store's callback insertion clock, not chain order. A
        // verified SELL callback can be persisted before a delayed BUY callback;
        // the exact lot and original integer basis establish ownership instead.
        val sold = sales.fold(BigInteger.ZERO) { n, r -> n.add(requireNotNull(r.raw)) }
        if (sold > row.entryRaw) return unknown("RECEIPTS_EXCEED_ENTRY")
        if (sales.isEmpty()) return unknown("NO_VERIFIED_SALE")
        val fullyConsumed = sold == row.entryRaw
        val updated = row.copy(
            soldRaw = row.soldRaw.max(sold),
            terminal = row.terminal ?: if (fullyConsumed) "CLOSED_VERIFIED_RECEIPTS_9325" else null,
            terminalAtMs = row.terminalAtMs ?: if (fullyConsumed) sales.maxOf { it.atMs } else null,
        )
        return Result(updated, "VERIFIED_RECEIPTS")
    }

    /** A late BUY callback for the same lot cannot resurrect its consumed raw. */
    fun merge(previous: PortfolioStore6405.PositionRow?, incoming: PortfolioStore6405.PositionRow): PortfolioStore6405.PositionRow? {
        if (incoming.entryRaw.signum() <= 0 || incoming.soldRaw.signum() < 0 || incoming.soldRaw > incoming.entryRaw) return null
        if (previous == null) return incoming
        if (previous.wallet != incoming.wallet || previous.mint != incoming.mint ||
            previous.positionGeneration != incoming.positionGeneration || previous.entryRaw != incoming.entryRaw ||
            previous.entryLamports != incoming.entryLamports || previous.isPaper != incoming.isPaper) return null
        return incoming.copy(soldRaw = previous.soldRaw.max(incoming.soldRaw),
            terminal = previous.terminal ?: incoming.terminal, terminalAtMs = previous.terminalAtMs ?: incoming.terminalAtMs)
    }
}
