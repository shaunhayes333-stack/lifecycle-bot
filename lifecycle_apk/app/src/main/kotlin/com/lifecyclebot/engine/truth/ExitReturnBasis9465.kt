package com.lifecyclebot.engine.truth

/** Measurement only. A held SOL return and a raw token-price return have different denominators. */
object ExitReturnBasis9465 {
    const val NET_SOL_ON_COST = "NET_SOL_ON_COST"
    const val PRICE_RETURN = "TOKEN_PRICE_RETURN"
    const val UNKNOWN = "UNKNOWN"
    const val MIXED = "MIXED_UNKNOWN"

    /** Only legacy sources whose owner defines the denominator can recover a basis. */
    fun fromSource(source: String): String = when {
        source == "VERIFIED_HELD_QUANTITY_EXIT_ESTIMATE" -> NET_SOL_ON_COST
        source.startsWith("PAPER_MARK_") -> PRICE_RETURN
        else -> UNKNOWN
    }

    fun known(basis: String): Boolean = basis == NET_SOL_ON_COST || basis == PRICE_RETURN
    fun combine(previous: String, next: String): String = if (previous == next) previous else MIXED
    fun unitCost(cost: Double, quantity: Double): Double = if (cost.isFinite() && cost > 0.0 && quantity.isFinite() && quantity > 0.0)
        (cost / quantity).takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN else Double.NaN
    fun receiptUnitCost(cost: Double, consumedRaw: java.math.BigInteger, decimals: Int, soldQuantity: Double): Double {
        val quantity = if (consumedRaw.signum() > 0 && decimals in 0..18)
            consumedRaw.toBigDecimal().movePointLeft(decimals).toDouble() else soldQuantity
        return unitCost(cost, quantity)
    }

    /** Floating arithmetic tolerance only; a partial preserves unit basis, a recovered/corrected basis may not. */
    fun sameDenominator(a: Double, b: Double): Boolean = a.isFinite() && b.isFinite() && a > 0.0 && b > 0.0 &&
        kotlin.math.abs(a - b) <= maxOf(a, b) * 1e-9

    fun comparisonStatus(basis: String, heldDenominator: Double, receiptDenominator: Double): String = when {
        !known(basis) -> "UNKNOWN_OR_MIXED_RETURN_BASIS"
        !heldDenominator.isFinite() || heldDenominator <= 0.0 -> "UNKNOWN_HELD_DENOMINATOR"
        !receiptDenominator.isFinite() || receiptDenominator <= 0.0 -> "UNKNOWN_RECEIPT_DENOMINATOR"
        !sameDenominator(heldDenominator, receiptDenominator) -> "DENOMINATOR_CHANGED"
        else -> "MATCHED_UNIT_BASIS"
    }

    fun comparableVerified(basis: String, heldDenominator: Double, receiptDenominator: Double,
                           receiptNetPct: Double, entryPx: Double, fillPx: Double): Double =
        if (comparisonStatus(basis, heldDenominator, receiptDenominator) == "MATCHED_UNIT_BASIS")
            comparableFill(basis, receiptNetPct, entryPx, fillPx) else Double.NaN

    /** Read the immutable signed slice's recorded net. Fees already reflected in that net are not subtracted again. */
    fun receiptNetPct(soldCostSol: Double, recordedNetSol: Double, proofState: String, signature: String): Double =
        if (proofState == "LIVE_FINALIZED" && signature.isNotBlank() && soldCostSol.isFinite() && soldCostSol > 0.0 && recordedNetSol.isFinite())
            (recordedNetSol / soldCostSol * 100.0).takeIf { it.isFinite() } ?: Double.NaN else Double.NaN

    /** [receiptNetPct] must be the row's recorded net return on its sold SOL basis, never a price-derived substitute. */
    fun comparableFill(basis: String, receiptNetPct: Double, entryPx: Double, fillPx: Double): Double = when (basis) {
        NET_SOL_ON_COST -> receiptNetPct.takeIf { it.isFinite() } ?: Double.NaN
        PRICE_RETURN -> if (entryPx.isFinite() && entryPx > 0.0 && fillPx.isFinite() && fillPx > 0.0)
            ((fillPx / entryPx - 1.0) * 100.0).takeIf { it.isFinite() } ?: Double.NaN else Double.NaN
        else -> Double.NaN
    }
}
