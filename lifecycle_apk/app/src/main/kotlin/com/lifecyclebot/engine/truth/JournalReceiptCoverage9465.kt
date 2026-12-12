package com.lifecyclebot.engine.truth

import java.math.BigInteger

/** Export-only description of retained signed slices. Quantity coverage is never whole-position economic finality. */
object JournalReceiptCoverage9465 {
    data class Scope(val positionId: String, val mint: String, val mode: String, val entryAtMs: Long)
    data class Slice(val scope: Scope, val atMs: Long, val side: String, val signature: String, val eventId: String,
                     val proof: String, val originalRaw: BigInteger, val consumedRaw: BigInteger, val remainingRaw: BigInteger,
                     val decimals: Int, val soldCostSol: Double, val netSol: Double)
    data class Coverage(val count: Int, val netSol: Double?, val quantityStatus: String)

    private fun scopeValid(scope: Scope): Boolean = scope.positionId.isNotBlank() && scope.mint.isNotBlank() &&
        scope.mode.equals("LIVE", true) && scope.entryAtMs > 0L

    /** Read only this exact position through this row's clock; never borrow a later final, another mode or re-entry. */
    fun through(slices: List<Slice>, scope: Scope, throughMs: Long): Coverage {
        if (!scopeValid(scope) || throughMs < scope.entryAtMs) return Coverage(0, null, "IDENTITY_OR_CLOCK_UNKNOWN")
        val own = slices.filter { it.scope == scope && it.atMs in scope.entryAtMs..throughMs &&
            (it.side.equals("SELL", true) || it.side.equals("PARTIAL_SELL", true)) }
        val signed = own.filter { it.signature.isNotBlank() && it.eventId.isNotBlank() && it.proof == "LIVE_FINALIZED" &&
            it.soldCostSol.isFinite() && it.soldCostSol > 0.0 && it.netSol.isFinite() }
        val bySignature = signed.groupBy { it.signature }
        if (bySignature.values.any { it.distinct().size != 1 } ||
            signed.groupBy { it.eventId }.values.any { it.map { r -> r.signature }.distinct().size != 1 })
            return Coverage(0, null, "CONFLICTING_SIGNED_RECEIPTS")
        val unique = bySignature.values.map { it.first() }.sortedWith(compareBy<Slice> { it.atMs }.thenByDescending { it.remainingRaw })
        if (unique.isEmpty()) return Coverage(0, null, "NO_RETAINED_SIGNED_SLICE")
        val net = unique.sumOf { it.netSol }.takeIf { it.isFinite() }
        if (signed.size != own.size) return Coverage(unique.size, net, "UNPROVEN_OR_MISSING_SLICE")
        val raw = unique.first().originalRaw
        val scale = unique.first().decimals
        if (raw.signum() <= 0 || scale !in 0..18 || unique.any { it.originalRaw != raw || it.decimals != scale ||
                it.consumedRaw.signum() <= 0 || it.remainingRaw.signum() < 0 })
            return Coverage(unique.size, net, "RAW_QUANTITY_UNKNOWN_OR_INCONSISTENT")
        var remaining = raw
        for (slice in unique) {
            if (slice.consumedRaw + slice.remainingRaw != remaining)
                return Coverage(unique.size, net, "RAW_CHAIN_INCOMPLETE")
            remaining = slice.remainingRaw
        }
        val status = if (remaining.signum() == 0 && unique.last().side.equals("SELL", true))
            "RAW_CHAIN_CLOSED_ORIGINAL_ECONOMICS_UNPROVEN" else "RAW_CHAIN_PARTIAL"
        return Coverage(unique.size, net, status)
    }
}
